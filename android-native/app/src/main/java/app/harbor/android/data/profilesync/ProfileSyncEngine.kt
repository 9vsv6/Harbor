package app.harbor.android.data.profilesync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement

/**
 * Mirrors Harbor PC `src/lib/profile-sync/status.ts`, `engine.ts`.
 */
class ProfileSyncEngine(
    private val storage: ProfileSyncStorage,
    private val sections: ProfileSyncSections,
    private val revs: ProfileSyncRevs,
    private val queue: ProfileSyncQueue,
    private val parked: ProfileSyncParked,
    private val idMap: ProfileSyncIdMap,
    private val rosterSection: ProfileSyncRosterSection,
    private val client: SyncRemote,
) {
    companion object {
        const val QUEUE_STALE_MS = 60_000L
        private const val RATE_LIMIT_BACKOFF_MS = 60_000L
        private const val REJECT_BACKOFF_MS = 60_000L

        /** Mirrors PC `isQueueStale` (`status.ts`): shown only when stuck for over a minute. */
        fun isQueueStale(status: SyncStatus, now: Long = System.currentTimeMillis()): Boolean =
            status.queuedSince != null && now - status.queuedSince > QUEUE_STALE_MS

        /** Mirrors PC `rosterWritable` (`status.ts`): read-only until first pull lands or fails. */
        fun rosterWritable(status: SyncStatus): Boolean {
            if (!status.armed) return true
            if (status.everPulled) return true
            return status.phase == SyncPhase.FirstPullFailed
        }
    }

    sealed interface PullOutcome {
        data class Ok(val firstPull: Boolean, val appliedCount: Int) : PullOutcome
        data class Failed(val reason: SyncErrorKind) : PullOutcome
    }

    sealed interface PushOutcome {
        data class Ok(val accepted: Int, val rejected: Int) : PushOutcome
        data class Failed(val reason: SyncErrorKind) : PushOutcome
    }

    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    @Volatile
    private var rateLimitedUntil = 0L

    fun rateLimitRemaining(now: Long = System.currentTimeMillis()): Long =
        (rateLimitedUntil - now).coerceAtLeast(0L)

    /** The account state the last full answer held: a quick check only asks whether anything is newer. */
    @Volatile
    private var seen: Pair<String, Long>? = null

    /** What was too large or was refused, so the same bytes aren't offered again and again. */
    private val withheld = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun syncAccountId(): String = client.accountId()

    fun patchStatus(change: (SyncStatus) -> SyncStatus) {
        _status.update(change)
    }

    fun refreshQueueStatus() {
        patchStatus { it.copy(queued = queue.queueSize(), queuedSince = queue.queuedSince()) }
    }

    fun resetSyncState() {
        revs.clearRevState()
        queue.clearQueue()
        parked.clearAllParked()
        storage.clearBases()
        withheld.clear()
        seen = null
        rosterSection.clearRosterSectionState()
        storage.removeKey(ProfileSyncStorage.ACCOUNT_KEY)
        patchStatus {
            it.copy(
                everPulled = false,
                queued = 0,
                queuedSince = null,
                lastPullAt = 0L,
                lastPushAt = 0L,
                lastError = null,
                lastErrorCode = 0,
            )
        }
    }

    private fun serialize(value: JsonElement?): String = ProfileSyncMerge.canonical(value)

    private fun resolveProfileId(scope: String, section: String): String? {
        if (sections.isAccountSection(section)) {
            return if (scope == ProfileSyncTypes.ACCOUNT_SCOPE) "" else null
        }
        return idMap.localIdFor(scope)
    }

    private fun rankOf(key: String): Int {
        val parsed = sections.parseDocKey(key) ?: return Int.MAX_VALUE
        return sections.applyRank(parsed.section)
    }

    private fun classify(e: Throwable): SyncErrorKind = when {
        ProfileSyncClient.isRateLimited(e) -> SyncErrorKind.RateLimited
        ProfileSyncClient.isAuthFailure(e) -> SyncErrorKind.Auth
        ProfileSyncClient.isRejection(e) -> SyncErrorKind.Server
        else -> SyncErrorKind.Network
    }

    private fun safeRead(adapter: SectionAdapter, profileId: String): JsonElement? =
        runCatching { adapter.read(profileId) }.getOrNull()

    /**
     * Mirrors PC `applyDocs` (`engine.ts`): applies in `APPLY_ORDER`, protects local dirty
     * edits at the same rev, and parks overwritten non-empty local sections on adoption.
     */
    private fun applyDocs(docs: List<SyncDoc>, adopting: Boolean): Set<String> {
        val applied = mutableSetOf<String>()
        val sorted = docs.sortedBy { rankOf(it.key) }
        for (doc in sorted) {
            val parsed = sections.parseDocKey(doc.key) ?: continue
            val adapter = sections.sectionAdapter(parsed.section) ?: continue
            val profileId = resolveProfileId(parsed.scope, parsed.section) ?: continue
            val mine = if (adapter.merge != null) null else safeRead(adapter, profileId)
            if (
                mine != null &&
                revs.revOf(doc.key) > 0L &&
                revs.revOf(doc.key) == doc.rev &&
                !sections.isStructurallyEmpty(mine) &&
                !revs.matchesSent(doc.key, serialize(mine))
            ) {
                revs.markHydrated(doc.key)
                continue
            }
            val base = storage.readBase(doc.key)
            val before = when {
                adapter.merge == null -> if (adopting) mine else null
                adapter.replaced != null && base == null -> safeRead(adapter, profileId)
                else -> null
            }
            val next = if (adapter.merge != null) adapter.merge.invoke(safeRead(adapter, profileId), doc.value, base) else doc.value
            val ok = runCatching { adapter.write(profileId, next) }.getOrDefault(false)
            if (!ok) continue
            if (
                before != null &&
                !sections.isStructurallyEmpty(before) &&
                (adapter.replaced?.invoke(before, next ?: before) ?: (serialize(before) != serialize(doc.value)))
            ) {
                parked.park(doc.key, before, doc.rev)
            }
            revs.setRev(doc.key, doc.rev)
            // Stamped with the SERVER value so replace sections match and merge sections re-push.
            revs.markSent(doc.key, serialize(doc.value))
            if (adapter.merge != null) storage.saveBase(doc.key, doc.value)
            // Empty here and empty there: a queued edit has nothing left to say.
            if (sections.isStructurallyEmpty(doc.value) && sections.isStructurallyEmpty(safeRead(adapter, profileId))) queue.dropFromQueue(doc.key)
            applied += doc.key
        }
        return applied
    }

    private fun markHydrationAfterPull(docs: List<SyncDoc>, applied: Set<String>) {
        val seen = docs.map { it.key }.toSet()
        for (key in applied) revs.markHydrated(key)
        for (section in sections.registeredAccountSections()) {
            val key = sections.docKey(section, ProfileSyncTypes.ACCOUNT_SCOPE)
            if (key !in seen) revs.markHydrated(key)
        }
        for (section in sections.registeredProfileSections()) {
            for (syncId in idMap.knownSyncIds()) {
                val key = sections.docKey(section, syncId)
                if (key !in seen) revs.markHydrated(key)
            }
        }
    }

    private fun settleRoster(docs: List<SyncDoc>) {
        if (sections.sectionAdapter("profiles") == null) return
        val key = sections.docKey("profiles", ProfileSyncTypes.ACCOUNT_SCOPE)
        if (docs.none { it.key == key }) {
            rosterSection.seedRosterFromLocal()
            queue.enqueueDirty(key)
            return
        }
        if (rosterSection.rosterWired()) queue.enqueueDirty(key)
    }

    /**
     * [quick] only asks whether anything is new. A full pull also retries documents that could not be
     * applied before, so it still has to run now and then.
     */
    suspend fun runPull(quick: Boolean = false): PullOutcome {
        val arm = client.arm()
        if (arm != ProfileSyncClient.SyncArm.Ok) {
            patchStatus {
                it.copy(
                    armed = false,
                    phase = if (arm == ProfileSyncClient.SyncArm.SignedOut) SyncPhase.SignedOut else SyncPhase.NoRefresh,
                )
            }
            return PullOutcome.Failed(SyncErrorKind.Auth)
        }
        val account = syncAccountId()
        if (account.isEmpty()) {
            patchStatus { it.copy(armed = false, phase = SyncPhase.SignedOut) }
            return PullOutcome.Failed(SyncErrorKind.Auth)
        }
        val bound = revs.boundAccount()
        val firstPull = bound != account
        patchStatus {
            it.copy(
                armed = true,
                rosterWired = rosterSection.rosterWired(),
                phase = if (firstPull) SyncPhase.FirstPull else if (quick) it.phase else SyncPhase.Pulling,
            )
        }

        val state = try {
            client.fetchSyncState(seen?.takeIf { quick && !firstPull && it.first == account }?.second)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = classify(e)
            if (reason == SyncErrorKind.RateLimited) {
                rateLimitedUntil = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
            }
            patchStatus {
                it.copy(
                    phase = if (firstPull) SyncPhase.FirstPullFailed else SyncPhase.Idle,
                    lastError = reason,
                    lastErrorCode = ProfileSyncClient.httpStatusOf(e),
                )
            }
            return PullOutcome.Failed(reason)
        }

        if (state.unchanged) {
            revs.markPulledNow()
            patchStatus { it.copy(phase = SyncPhase.Idle, everPulled = true, lastPullAt = System.currentTimeMillis(), lastError = null, lastErrorCode = 0) }
            return PullOutcome.Ok(firstPull = false, appliedCount = 0)
        }

        // Only reset AFTER a successful fetch: an account switch discards prior account work,
        // while binding for the first time keeps this user's own unsent offline edits.
        if (firstPull) {
            if (bound.isNotEmpty()) resetSyncState() else revs.clearRevState()
            rosterSection.setRosterFirstPull(true)
        }

        val applied = applyDocs(state.docs, firstPull)
        settleRoster(state.docs)
        markHydrationAfterPull(state.docs, applied)
        // Edits of a profile that is gone can never be sent.
        queue.queueEntries().map { it.key }.filter { key ->
            sections.parseDocKey(key)?.let { resolveProfileId(it.scope, it.section) == null } == true
        }.forEach(queue::dropFromQueue)
        revs.bindAccount(account)
        seen = account to state.rev
        revs.markPulledNow()
        if (firstPull) rosterSection.setRosterFirstPull(false)
        patchStatus {
            it.copy(
                phase = SyncPhase.Idle,
                everPulled = true,
                rosterWired = rosterSection.rosterWired(),
                lastPullAt = System.currentTimeMillis(),
                lastError = null,
                lastErrorCode = 0,
            )
        }
        refreshQueueStatus()
        return PullOutcome.Ok(firstPull = firstPull, appliedCount = applied.size)
    }

    /** Queues everything whose value here is no longer the one last sent or received. */
    fun queueChangedSections(): Boolean {
        var changed = false
        fun check(section: String, scope: String) {
            val key = sections.docKey(section, scope)
            if (!revs.isHydrated(key)) return
            val adapter = sections.sectionAdapter(section) ?: return
            val profileId = resolveProfileId(scope, section) ?: return
            if (!adapter.canPush(profileId)) return
            val value = safeRead(adapter, profileId)
            if (sections.isStructurallyEmpty(value)) return
            val serialized = serialize(value)
            if (revs.matchesSent(key, serialized) || withheld[key] == serialized) return
            queue.enqueueDirty(key)
            changed = true
        }
        sections.registeredAccountSections().forEach { check(it, ProfileSyncTypes.ACCOUNT_SCOPE) }
        for (scope in idMap.knownSyncIds()) sections.registeredProfileSections().forEach { check(it, scope) }
        if (changed) refreshQueueStatus()
        return changed
    }

    private data class Prepared(
        val write: PushWrite,
        val serialized: String,
        val section: String,
        val profileId: String,
        val bytes: Int = 0,
    )

    private fun prepareWrites(): List<Prepared> {
        val out = mutableListOf<Prepared>()
        for (entry in queue.queueEntries()) {
            val key = entry.key
            val parsed = sections.parseDocKey(key)
            if (parsed == null) {
                queue.dropFromQueue(key)
                continue
            }
            // A section an earlier version of the app sent and this one doesn't.
            val adapter = sections.sectionAdapter(parsed.section)
            if (adapter == null) {
                queue.dropFromQueue(key)
                continue
            }
            // THE HYDRATION GATE. No push for a section this process has not pulled.
            if (!revs.isHydrated(key)) continue
            val profileId = resolveProfileId(parsed.scope, parsed.section) ?: continue
            val baseRev = revs.revOf(key)
            if (!adapter.canPush(profileId)) {
                queue.dropFromQueue(key)
                continue
            }
            if (entry.clear) {
                out += Prepared(
                    write = PushWrite.Clear(key = key, baseRev = baseRev),
                    serialized = "",
                    section = parsed.section,
                    profileId = profileId,
                )
                continue
            }
            val value = try {
                adapter.read(profileId)
            } catch (_: Exception) {
                queue.dropFromQueue(key)
                continue
            }
            // Hold structurally empty reads rather than dropping or pushing an empty wipe. But where the
            // account has nothing either, there is nothing to save: changing a Library group that isn't
            // pinned to Home queued "pinned" and "collrows", both empty, and they stayed "2 pending" for good.
            if (value == null || sections.isStructurallyEmpty(value)) {
                if (baseRev == 0L) queue.dropFromQueue(key)
                continue
            }
            val serialized = serialize(value)
            if (revs.matchesSent(key, serialized)) {
                queue.dropFromQueue(key)
                continue
            }
            if (withheld[key] == serialized) {
                queue.dropFromQueue(key)
                continue
            }
            val bytes = ProfileSyncLimits.byteLength(value.toString())
            if (bytes > ProfileSyncLimits.sectionLimit(parsed.section)) {
                if (withheld.put(key, serialized) == null) parked.park(key, value, revs.revOf(key))
                queue.dropFromQueue(key)
                continue
            }
            withheld.remove(key)
            out += Prepared(
                write = PushWrite.SetValue(key = key, baseRev = baseRev, value = value),
                serialized = serialized,
                section = parsed.section,
                profileId = profileId,
                bytes = bytes,
            )
        }
        return capPush(out)
    }

    private fun capPush(all: List<Prepared>): List<Prepared> {
        val out = mutableListOf<Prepared>()
        var bytes = 0
        for (entry in all) {
            if (out.size >= ProfileSyncLimits.MAX_WRITES_PER_PUSH) break
            val next = bytes + entry.bytes
            if (out.isNotEmpty() && next > ProfileSyncLimits.MAX_PUSH_BYTES) break
            out += entry
            bytes = next
        }
        return out
    }

    private fun onRejected(prepared: Prepared, current: SyncDoc) {
        val adapter = sections.sectionAdapter(prepared.section) ?: return
        val key = prepared.write.key
        val mine = (prepared.write as? PushWrite.SetValue)?.value
        val next = if (adapter.merge != null) adapter.merge.invoke(safeRead(adapter, prepared.profileId), current.value, storage.readBase(key)) else current.value
        val ok = runCatching { adapter.write(prepared.profileId, next) }.getOrDefault(false)
        if (!ok) {
            queue.dropFromQueue(key)
            return
        }
        revs.setRev(key, current.rev)
        revs.markSent(key, serialize(current.value))
        if (adapter.merge != null) storage.saveBase(key, current.value)
        queue.dropFromQueue(key)
        if (prepared.section == "profiles" || adapter.merge != null) {
            queue.enqueueDirty(key)
            return
        }
        if (mine == null) return
        parked.park(key, mine, current.rev)
    }

    suspend fun runPush(): PushOutcome {
        val arm = client.arm()
        if (arm != ProfileSyncClient.SyncArm.Ok) {
            patchStatus {
                it.copy(
                    armed = false,
                    phase = if (arm == ProfileSyncClient.SyncArm.SignedOut) SyncPhase.SignedOut else SyncPhase.NoRefresh,
                )
            }
            return PushOutcome.Failed(SyncErrorKind.Auth)
        }
        // What waits belongs to the account that was pulled last, until the pull of another one is through.
        val account = syncAccountId()
        if (account.isEmpty()) return PushOutcome.Failed(SyncErrorKind.Auth)
        if (account != revs.boundAccount()) return PushOutcome.Failed(SyncErrorKind.Network)
        if (System.currentTimeMillis() < rateLimitedUntil) {
            return PushOutcome.Failed(SyncErrorKind.RateLimited)
        }

        val prepared = prepareWrites()
        refreshQueueStatus()
        if (prepared.isEmpty()) return PushOutcome.Ok(accepted = 0, rejected = 0)

        patchStatus { it.copy(phase = SyncPhase.Pushing) }
        val response = try {
            client.pushSyncWrites(prepared.map { it.write })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = classify(e)
            if (reason == SyncErrorKind.RateLimited) {
                rateLimitedUntil = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
            }
            if (reason == SyncErrorKind.Server) {
                val named = ProfileSyncClient.rejectedKeyOf(e)
                val victim = prepared.firstOrNull { it.write.key == named }
                    ?: prepared.maxByOrNull { it.bytes }
                if (victim != null) {
                    val mine = (victim.write as? PushWrite.SetValue)?.value
                    if (victim.serialized.isNotEmpty()) withheld[victim.write.key] = victim.serialized
                    if (mine != null) parked.park(victim.write.key, mine, revs.revOf(victim.write.key))
                    queue.dropFromQueue(victim.write.key)
                    refreshQueueStatus()
                }
                rateLimitedUntil = System.currentTimeMillis() + REJECT_BACKOFF_MS
            }
            patchStatus { it.copy(phase = SyncPhase.Idle, lastError = reason, lastErrorCode = ProfileSyncClient.httpStatusOf(e)) }
            return PushOutcome.Failed(reason)
        }

        val byKey = prepared.associateBy { it.write.key }
        var accepted = 0
        var rejected = 0
        for ((index, result) in response.results.withIndex()) {
            val entry = byKey[ProfileSyncClient.resultKey(result)] ?: prepared.getOrNull(index) ?: continue
            val key = entry.write.key
            when (result) {
                is PushResult.Accepted -> {
                    revs.setRev(key, result.rev)
                    if (entry.serialized.isNotEmpty()) revs.markSent(key, entry.serialized)
                    val adapter = sections.sectionAdapter(entry.section)
                    if (adapter?.merge != null) (entry.write as? PushWrite.SetValue)?.let { storage.saveBase(key, it.value) }
                    // The settings a device had before joining stay restorable until used or dismissed.
                    if (adapter?.replaced == null) parked.clearParked(key)
                    queue.dropFromQueue(key)
                    accepted += 1
                }
                is PushResult.Rejected -> {
                    rejected += 1
                    onRejected(entry, result.current)
                }
            }
        }
        patchStatus { it.copy(phase = SyncPhase.Idle, lastPushAt = System.currentTimeMillis(), lastError = null, lastErrorCode = 0) }
        refreshQueueStatus()
        return PushOutcome.Ok(accepted = accepted, rejected = rejected)
    }
}
