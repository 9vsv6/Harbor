package app.harbor.android.data.profilesync

import android.content.Context
import app.harbor.android.data.Accounts
import app.harbor.android.data.Net
import app.harbor.android.data.SetupChoices
import app.harbor.android.data.TrackerSyncEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Mirrors Harbor PC `src/lib/profile-sync/scheduler.ts`, `sync-runner.tsx`,
 * `src/lib/layout-sync/`, and `src/lib/watched-by.ts`.
 *
 * Coordinates pull/push scheduling, debounce, backoff, foreground/background lifecycle,
 * section registration, and notification emission through the existing sync-pill host.
 */
class ProfileSyncManager(
    context: Context,
    private val scope: CoroutineScope,
    private val accounts: Accounts,
    private val activeProfileId: () -> String,
    private val notifications: MutableSharedFlow<TrackerSyncEvent>,
    isTv: Boolean = false,
) {
    companion object {
        private const val DEBOUNCE_MS = 2_500L
        private const val PUSH_FLOOR_MS = 5_000L
        private const val PULL_INTERVAL_MS = 15 * 60_000L
        /** Between full pulls the account is only asked whether anything is newer. */
        private const val RESTORING_LIMIT_MS = 20_000L
        private const val CHECK_INTERVAL_MS = 2 * 60_000L
        private const val FOREGROUND_STALE_MS = 60_000L
        private val PULL_BACKOFF_MS = longArrayOf(8_000L, 30_000L, 120_000L, 600_000L)
        const val SERVICE_NAME = "Harbor"
    }

    private val storage = ProfileSyncStorage(context.getSharedPreferences("harbor-profile-sync", Context.MODE_PRIVATE))
    val sections = ProfileSyncSections()
    private val revs = ProfileSyncRevs(storage)
    private val queue = ProfileSyncQueue(storage)
    val parked = ProfileSyncParked(storage, sections)
    val idMap = ProfileSyncIdMap(storage)
    val rosterSection = ProfileSyncRosterSection(storage, idMap, sections)
    private val client = ProfileSyncClient(accounts)
    val engine = ProfileSyncEngine(
        storage = storage,
        sections = sections,
        revs = revs,
        queue = queue,
        parked = parked,
        idMap = idMap,
        rosterSection = rosterSection,
        client = client,
    )

    val status: StateFlow<SyncStatus> get() = engine.status

    private val watchedBySerializer = MapSerializer(String.serializer(), WatchedByEntry.serializer())
    private val opMutex = Mutex()

    @Volatile private var started = false
    @Volatile private var lastPushAt = 0L
    @Volatile private var pullFailures = 0
    /** A background failure was already told; the next one is told only after a sync has worked again. */
    @Volatile private var outageAnnounced = false
    @Volatile private var flushJob: Job? = null
    @Volatile private var pullJob: Job? = null

    @Volatile
    private var host: ProfileSyncHost? = null

    private val keys = ProfileSyncKeys(storage) { host }

    val adapters = ProfileSyncAdapters(
        sections = sections,
        platform = if (isTv) ProfileSyncPrefs.TV else ProfileSyncPrefs.PHONE,
        baseOf = { section, profileId -> idMap.syncIdFor(profileId)?.let { storage.readBase(sections.docKey(section, it)) } },
        keys = keys,
        hostProvider = { host },
    )

    @Volatile private var secretHost: SecretHost? = null

    /** The Stremio and tracker sign-ins and the paid keys, which have a store of their own in the account. */
    val secrets = SecretSync(
        storage = storage,
        remote = client,
        enabled = { started },
        boundAccount = revs::boundAccount,
        syncIdFor = idMap::syncIdFor,
        removedProfiles = { rosterSection.tombstones().mapTo(hashSetOf()) { it.syncId } },
        hostProvider = { secretHost },
        requestRun = { scheduleSecrets(500L) },
    )
    @Volatile private var secretsJob: Job? = null
    @Volatile private var secretFailures = 0

    private val _restoring = MutableStateFlow(false)
    /** From signing in to Harbor until its settings and sign-ins are here, or couldn't be had. */
    val restoring: StateFlow<Boolean> = _restoring.asStateFlow()

    private val _setupChoices = MutableStateFlow(SetupChoices())
    /** What the account had already answered of the first-launch setup. */
    val setupChoices: StateFlow<SetupChoices> = _setupChoices.asStateFlow()
    @Volatile private var choicesFor = ""
    @Volatile private var restoringJob: Job? = null
    @Volatile private var lastAccount = ""

    private val _syncKeys = MutableStateFlow(keys.on)
    /** "Sync API keys": the lookup keys travel with the shared settings. */
    val syncKeys: StateFlow<Boolean> = _syncKeys.asStateFlow()

    fun setSyncKeys(on: Boolean) {
        keys.on = on
        _syncKeys.value = on
        markKeysDirty()
    }

    /** An account section as it last came from the account that is signed in now. */
    fun accountBase(section: String): JsonElement? =
        if (client.accountId().let { it.isNotEmpty() && it == revs.boundAccount() }) storage.readBase(sections.docKey(section, ProfileSyncTypes.ACCOUNT_SCOPE)) else null

    /** A lookup key was typed or removed here. */
    fun keyEdited(name: String, emptied: Boolean) {
        keys.noteEdit(name, emptied)
        markKeysDirty()
    }

    private fun markKeysDirty() {
        host?.primaryId()?.let { markSectionDirty(ProfileSyncPrefs.SHARED, it) }
    }

    fun configureSecretHost(next: SecretHost?) {
        secretHost = next
        app.harbor.android.data.Trakt.renewal = { was, exchange -> secrets.renew(SignInService.Trakt, was, exchange) }
        app.harbor.android.data.Mal.renewal = { was, exchange -> secrets.renew(SignInService.Mal, was, exchange) }
    }

    private fun scheduleSecrets(delayMs: Long) {
        if (!started) return
        secretsJob?.cancel()
        secretsJob = scope.launch {
            delay(delayMs)
            val done = secrets.run()
            _setupChoices.update { it.copy(library = secrets.stremioRestored()) }
            if (idMap.syncIdFor(activeProfileId()) != null) _restoring.value = false
            if (done) secretFailures = 0
            else scheduleSecrets(minOf(600_000L, 8_000L shl minOf(7, secretFailures++)))
        }
    }

    /** Read from the first pull, before this device sends its own defaults (PC onboarding-steps.ts receivedChoices). */
    private fun readChoices() {
        // The account's own profile may be opened only after its list arrived.
        val syncId = idMap.syncIdFor(activeProfileId()) ?: return
        if (revs.boundAccount().isEmpty() || syncId == choicesFor) return
        choicesFor = syncId
        val base = storage.readBase(sections.docKey(ProfileSyncPrefs.SHARED, syncId))
        val fields = ProfileSyncPrefs.fields(base).orEmpty()
        fun JsonElement?.filled() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.isNotBlank() == true
        _setupChoices.update {
            it.copy(
                tmdb = fields["tmdbKey"].filled() && host?.readKeys()?.get("tmdbKey").isNullOrBlank().not(),
                streaming = (fields["streaming"] as? JsonObject)?.values?.any { on -> (on as? JsonPrimitive)?.booleanOrNull == true } == true,
                subtitles = (fields["preferredSubLangs"] as? JsonArray)?.any { lang -> lang.filled() } == true,
            )
        }
    }

    @Volatile private var foreground = true
    @Volatile private var lastFullPull = 0L

    private val _enabled = MutableStateFlow(storage.getString(ProfileSyncStorage.OFF_KEY) != "1")

    /** Whether this device syncs with the Harbor account. On unless it was switched off here (PC preference.ts). */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        if (_enabled.value == on) return
        _enabled.value = on
        if (on) {
            storage.removeKey(ProfileSyncStorage.OFF_KEY)
            start()
        } else {
            storage.putString(ProfileSyncStorage.OFF_KEY, "1")
            stop()
            engine.patchStatus { it.copy(phase = SyncPhase.Off, armed = false) }
        }
    }

    fun configureRosterStore(store: RosterStore?) {
        rosterSection.configureRosterStore(store)
        engine.patchStatus { it.copy(rosterWired = rosterSection.rosterWired()) }
    }

    fun configureHost(next: ProfileSyncHost?) {
        host = next
    }

    /** Registers built-in Android adapters (`profiles`, `watchedby`, and all supported profile sections). */
    private fun registerBuiltInSections() {
        rosterSection.registerRosterSection()
        adapters.registerAll()
        sections.registerSection(
            "watchedby",
            SectionAdapter(
                read = {
                    // Profile ids differ on every device, so one the account doesn't know yet waits here.
                    val own = rosterSection.readLocalRoster().mapTo(hashSetOf()) { it.id }
                    val map = readWatchedByMap().mapNotNull { (id, entry) ->
                        val p = idMap.syncIdFor(entry.p) ?: entry.p.takeIf { it !in own } ?: return@mapNotNull null
                        id to entry.copy(p = p)
                    }.toMap()
                    if (map.isEmpty()) null
                    else Net.json.encodeToJsonElement(watchedBySerializer, map)
                },
                write = { _, value ->
                    val own = rosterSection.readLocalRoster().mapTo(hashSetOf()) { it.id }
                    val unsent = readWatchedByMap().filterValues { it.p in own && idMap.syncIdFor(it.p) == null }
                    replaceWatchedByMap(unsent + WatchedByMerge.normalize(value))
                    true
                },
                merge = { local, incoming, _ ->
                    val merged = WatchedByMerge.merge(local, incoming)
                    Net.json.encodeToJsonElement(watchedBySerializer, merged)
                },
            ),
        )
    }

    /** Mirrors PC `src/lib/watched-by.ts`. */
    fun readWatchedByMap(): Map<String, WatchedByEntry> =
        storage.readJson(ProfileSyncStorage.WATCHED_BY_KEY, watchedBySerializer, emptyMap())

    private fun replaceWatchedByMap(map: Map<String, WatchedByEntry>) {
        if (map.isEmpty()) storage.removeKey(ProfileSyncStorage.WATCHED_BY_KEY)
        else storage.writeJson(ProfileSyncStorage.WATCHED_BY_KEY, watchedBySerializer, map)
    }

    /** Records that the active profile watched [mediaId] and queues `watchedby` for sync. */
    fun markWatchedBy(mediaId: String, profileId: String = activeProfileId()) {
        if (mediaId.isBlank() || profileId.isBlank()) return
        val syncId = idMap.syncIdFor(profileId) ?: profileId
        val next = readWatchedByMap().toMutableMap()
        next[mediaId] = WatchedByEntry(p = syncId, t = System.currentTimeMillis())
        replaceWatchedByMap(WatchedByMerge.cap(next, WatchedByMerge.WATCHED_BY_MAX))
        markSectionDirty("watchedby")
    }

    fun start() {
        if (started) return
        if (!enabled.value) {
            engine.patchStatus { it.copy(phase = SyncPhase.Off, armed = false) }
            return
        }
        started = true
        lastAccount = client.accountId()
        registerBuiltInSections()
        engine.refreshQueueStatus()
        schedulePull(0L)
    }

    fun stop() {
        if (!started) return
        started = false
        flushJob?.cancel()
        pullJob?.cancel()
        secretsJob?.cancel()
        secrets.accountChanged()
        _restoring.value = false
        flushJob = null
        pullJob = null
    }

    /** Mirrors PC `visibilitychange` (visible): pull if foreground stale (> 1 min) or recovering queued/errored sync. */
    fun onForeground() {
        foreground = true
        if (!started) return
        val stale = System.currentTimeMillis() - revs.lastPullAt() > FOREGROUND_STALE_MS
        if (stale || queue.queueSize() > 0 || status.value.lastError != null) {
            schedulePull(0L, quick = status.value.lastError == null)
        }
    }

    /** Mirrors PC `visibilitychange` (hidden) / `pagehide`: flush pending writes now. */
    fun onBackground() {
        foreground = false
        if (!started) return
        flushJob?.cancel()
        if (engine.rateLimitRemaining() > 0L) return
        flushJob = scope.launch {
            opMutex.withLock { engine.queueChangedSections() }
            flush(notify = false)
        }
    }

    /** Something this device keeps in the account may have changed: what did is sent without waiting for the next pull. */
    fun contentChanged() {
        if (!started || queueJob?.isActive == true) return
        queueJob = scope.launch {
            opMutex.withLock { engine.queueChangedSections() }
            if (queue.queueSize() > 0) scheduleFlush()
        }
    }
    @Volatile private var queueJob: Job? = null

    /** Mirrors PC `harbor:active-profile-changed` listener in `scheduler.ts`. */
    fun onProfileChanged() {
        if (!started) return
        schedulePull(0L)
    }

    /** Mirrors PC `subscribeAuthor` listener in `scheduler.ts`. */
    fun onAccountChanged() {
        val account = client.accountId()
        // Also called when the same account's session was renewed.
        if (account == lastAccount) {
            if (started) schedulePull(0L)
            return
        }
        lastAccount = account
        choicesFor = ""
        _setupChoices.value = SetupChoices()
        secrets.accountChanged()
        if (!started) return
        lastFullPull = 0L
        restoringJob?.cancel()
        _restoring.value = client.syncArm() == ProfileSyncClient.SyncArm.Ok
        if (_restoring.value) restoringJob = scope.launch {
            delay(RESTORING_LIMIT_MS)
            _restoring.value = false
        }
        outageAnnounced = false
        schedulePull(0L)
    }

    fun requestSyncPull(notify: Boolean = false) {
        if (!started) return
        schedulePull(0L, notify = notify)
    }

    fun flushSyncNow(notify: Boolean = false) {
        flushJob?.cancel()
        if (engine.rateLimitRemaining() > 0L) return
        flushJob = scope.launch { flush(notify = notify) }
    }

    private fun scheduleFlush(delayMs: Long = DEBOUNCE_MS) {
        if (!started) return
        val now = System.currentTimeMillis()
        val floor = (lastPushAt + PUSH_FLOOR_MS - now).coerceAtLeast(0L)
        val wait = maxOf(delayMs, floor, engine.rateLimitRemaining(now))
        flushJob?.cancel()
        flushJob = scope.launch {
            if (wait > 0L) delay(wait)
            flush(notify = false)
        }
    }

    private suspend fun flush(notify: Boolean) {
        if (!opMutex.tryLock()) {
            scheduleFlush(1_000L)
            return
        }
        val outcome = try {
            if (notify) emitNotification(TrackerSyncEvent.Kind.Syncing, "Syncing profile changes…")
            engine.runPush()
        } finally {
            opMutex.unlock()
            engine.refreshQueueStatus()
        }
        when (outcome) {
            is ProfileSyncEngine.PushOutcome.Ok -> {
                lastPushAt = System.currentTimeMillis()
                outageAnnounced = false
                // PC shows no toast for background saves (only a status dot when something is unsaved);
                // a toast only answers "Sync now", or a conflict worth knowing about.
                if (notify || outcome.rejected > 0) {
                    val detail = when {
                        outcome.rejected > 0 -> "Synced with conflict; previous version kept locally."
                        outcome.accepted > 0 -> "Changes saved to your Harbor account."
                        else -> "Everything is up to date."
                    }
                    emitNotification(TrackerSyncEvent.Kind.Ok, detail)
                }
            }
            is ProfileSyncEngine.PushOutcome.Failed -> {
                if (outcome.reason == SyncErrorKind.Network) scheduleFlush(30_000L)
                tellFailure(outcome.reason, notify)
            }
        }
    }

    private fun schedulePull(delayMs: Long, notify: Boolean = false, quick: Boolean = false) {
        if (!started) return
        pullJob?.cancel()
        pullJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            pull(notify = notify, quick = quick)
        }
    }

    private suspend fun pull(notify: Boolean, quick: Boolean) {
        val full = !quick || System.currentTimeMillis() - lastFullPull >= PULL_INTERVAL_MS
        if (quick && !foreground) {
            schedulePull(CHECK_INTERVAL_MS, quick = true)
            return
        }
        if (!opMutex.tryLock()) {
            schedulePull(2_000L, notify = notify, quick = quick)
            return
        }
        val outcome = try {
            if (notify) emitNotification(TrackerSyncEvent.Kind.Syncing, "Checking your Harbor account…")
            engine.runPull(quick = !full)
        } finally {
            opMutex.unlock()
        }
        when (outcome) {
            is ProfileSyncEngine.PullOutcome.Ok -> {
                pullFailures = 0
                outageAnnounced = false
                if (full) lastFullPull = System.currentTimeMillis()
                _syncKeys.value = keys.on
                readChoices()
                if (full) scheduleSecrets(0L)
                if (notify) {
                    emitNotification(TrackerSyncEvent.Kind.Ok, "Synced with your Harbor account.")
                }
                // A6 reconnect order: pull first, then push only what still differs.
                engine.queueChangedSections()
                if (queue.queueSize() > 0) scheduleFlush(0L)
                schedulePull(CHECK_INTERVAL_MS, quick = true)
            }
            is ProfileSyncEngine.PullOutcome.Failed -> {
                _restoring.value = false
                tellFailure(outcome.reason, notify)
                if (outcome.reason == SyncErrorKind.Auth) {
                    schedulePull(PULL_INTERVAL_MS)
                    return
                }
                val step = pullFailures.coerceAtMost(PULL_BACKOFF_MS.lastIndex)
                pullFailures += 1
                schedulePull(PULL_BACKOFF_MS[step])
            }
        }
    }

    private fun scopeFor(section: String, profileId: String?): String? {
        if (sections.isAccountSection(section)) return ProfileSyncTypes.ACCOUNT_SCOPE
        val local = profileId?.takeIf { it.isNotEmpty() } ?: activeProfileId()
        if (local.isEmpty() || local == "default") return null
        return idMap.syncIdFor(local)
    }

    fun markSectionDirty(section: String, profileId: String? = null) {
        val scopeKey = scopeFor(section, profileId) ?: return
        queue.enqueueDirty(sections.docKey(section, scopeKey))
        engine.refreshQueueStatus()
        scheduleFlush()
    }

    fun markSectionCleared(section: String, profileId: String? = null) {
        val scopeKey = scopeFor(section, profileId) ?: return
        queue.enqueueClear(sections.docKey(section, scopeKey))
        engine.refreshQueueStatus()
        scheduleFlush()
    }

    fun noteProfileCreated(localId: String) {
        rosterSection.ensureProfileSyncId(localId)
    }

    fun noteProfileDeleted(localId: String) {
        rosterSection.noteProfileDeleted(localId)
        markSectionDirty("profiles")
    }

    /** Restores a parked write by its exact doc key (works for both active and non-active profiles). */
    fun restoreParkedKey(key: String): Boolean {
        val parsed = sections.parseDocKey(key) ?: return false
        val targetProfile = if (sections.isAccountSection(parsed.section)) {
            ""
        } else {
            idMap.localIdFor(parsed.scope) ?: return false
        }
        val entry = parked.readParked(key) ?: return false
        val adapter = sections.sectionAdapter(parsed.section) ?: return false
        val ok = runCatching { adapter.write(targetProfile, entry.value) }.getOrDefault(false)
        if (!ok) return false
        parked.clearParked(key)
        queue.enqueueDirty(key)
        engine.refreshQueueStatus()
        scheduleFlush(0L)
        return true
    }

    /**
     * Mirrors PC A3 step 3 (`restoreParkedSection` in `scheduler.ts`): writes parked value back
     * locally so the screen changes immediately, then queues it at the fresh baseRev.
     */
    fun restoreParkedSection(section: String, profileId: String? = null): Boolean {
        val scopeKey = scopeFor(section, profileId) ?: return false
        val key = sections.docKey(section, scopeKey)
        val entry = parked.readParked(key) ?: return false
        val adapter = sections.sectionAdapter(section) ?: return false
        val targetProfile = profileId?.takeIf { it.isNotEmpty() } ?: activeProfileId()
        val ok = runCatching { adapter.write(targetProfile, entry.value) }.getOrDefault(false)
        if (!ok) return false
        parked.clearParked(key)
        queue.enqueueDirty(key)
        engine.refreshQueueStatus()
        scheduleFlush(0L)
        return true
    }

    /** Copies kept by an earlier version, of sections it no longer syncs, can't be put back. */
    fun allParked(): List<ParkedWrite> = parked.allParked().filter { !started || sections.sectionAdapter(it.section) != null }

    fun dismissParked(key: String) {
        parked.clearParked(key)
    }

    private fun emitNotification(kind: TrackerSyncEvent.Kind, detail: String) {
        notifications.tryEmit(
            TrackerSyncEvent(
                service = SERVICE_NAME,
                kind = kind,
                title = detail,
                profileSync = true,
            ),
        )
    }

    /** "Sync now" always gets an answer; background sync tells an outage once. */
    private fun tellFailure(reason: SyncErrorKind, notify: Boolean) {
        if (!notify) {
            if (!shouldAnnounceOutage(reason)) return
            outageAnnounced = true
        }
        emitErrorNotification(reason)
    }

    /** A profile that isn't signed in to Harbor has nothing to sync: that's no failure. */
    private fun shouldAnnounceOutage(reason: SyncErrorKind): Boolean = !outageAnnounced && when (reason) {
        SyncErrorKind.Auth -> client.syncArm() == ProfileSyncClient.SyncArm.Ok
        SyncErrorKind.Server -> true
        SyncErrorKind.Network, SyncErrorKind.RateLimited -> false
    }

    private fun emitErrorNotification(reason: SyncErrorKind) {
        val error = when (reason) {
            SyncErrorKind.Auth -> TrackerSyncEvent.Error.UpdateNotConfirmed
            else -> TrackerSyncEvent.Error.Unreachable
        }
        val detail = when (reason) {
            SyncErrorKind.Auth -> "Sign in again to resume cloud sync."
            SyncErrorKind.RateLimited -> "Cloud sync is rate-limited. Retrying soon."
            SyncErrorKind.Server -> "Cloud sync rejected a change. Kept locally."
            SyncErrorKind.Network -> "Couldn't reach Harbor cloud sync."
        }
        notifications.tryEmit(
            TrackerSyncEvent(
                service = SERVICE_NAME,
                kind = TrackerSyncEvent.Kind.Error,
                title = detail,
                error = error,
                profileSync = true,
            ),
        )
    }
}
