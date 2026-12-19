package app.harbor.android.data.profilesync

import android.content.Context
import app.harbor.android.data.Accounts
import app.harbor.android.data.Net
import app.harbor.android.data.TrackerSyncEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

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
) {
    companion object {
        private const val DEBOUNCE_MS = 2_500L
        private const val PUSH_FLOOR_MS = 5_000L
        private const val PULL_INTERVAL_MS = 15 * 60_000L
        private const val FOREGROUND_STALE_MS = 5 * 60_000L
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
        accounts = accounts,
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

    val adapters = ProfileSyncAdapters(storage, sections) { host }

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
                    val map = readWatchedByMap()
                    if (map.isEmpty()) null
                    else Net.json.encodeToJsonElement(watchedBySerializer, map)
                },
                write = { _, value ->
                    replaceWatchedByMap(WatchedByMerge.normalize(value))
                    true
                },
                merge = { local, incoming ->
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
        started = true
        registerBuiltInSections()
        engine.refreshQueueStatus()
        schedulePull(0L)
    }

    fun stop() {
        if (!started) return
        started = false
        flushJob?.cancel()
        pullJob?.cancel()
        flushJob = null
        pullJob = null
    }

    /** Mirrors PC `visibilitychange` (visible): pull if foreground stale (> 5 min) or recovering queued/errored sync. */
    fun onForeground() {
        if (!started) return
        val stale = System.currentTimeMillis() - revs.lastPullAt() > FOREGROUND_STALE_MS
        if (stale || queue.queueSize() > 0 || status.value.lastError != null) {
            schedulePull(0L)
        }
    }

    /** Mirrors PC `visibilitychange` (hidden) / `pagehide`: flush pending writes now. */
    fun onBackground() {
        if (!started) return
        flushSyncNow()
    }

    /** Mirrors PC `harbor:active-profile-changed` listener in `scheduler.ts`. */
    fun onProfileChanged() {
        if (!started) return
        schedulePull(0L)
    }

    /** Mirrors PC `subscribeAuthor` listener in `scheduler.ts`. */
    fun onAccountChanged() {
        if (!started) return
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

    private fun schedulePull(delayMs: Long, notify: Boolean = false) {
        if (!started) return
        pullJob?.cancel()
        pullJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            pull(notify = notify)
        }
    }

    private suspend fun pull(notify: Boolean) {
        if (!opMutex.tryLock()) {
            schedulePull(2_000L, notify = notify)
            return
        }
        val outcome = try {
            if (notify) emitNotification(TrackerSyncEvent.Kind.Syncing, "Checking your Harbor account…")
            engine.runPull()
        } finally {
            opMutex.unlock()
        }
        when (outcome) {
            is ProfileSyncEngine.PullOutcome.Ok -> {
                pullFailures = 0
                outageAnnounced = false
                if (notify) {
                    emitNotification(TrackerSyncEvent.Kind.Ok, "Synced with your Harbor account.")
                }
                // A6 reconnect order: pull first, then push only what still differs.
                if (queue.queueSize() > 0) scheduleFlush(0L)
                schedulePull(PULL_INTERVAL_MS)
            }
            is ProfileSyncEngine.PullOutcome.Failed -> {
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

    fun allParked(): List<ParkedWrite> = parked.allParked()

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
