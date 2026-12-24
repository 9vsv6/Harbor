package app.harbor.android.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** What a secondary profile may do in Account & sync (settings/defaults.ts SecondaryProfilePrivileges). */
@Serializable
data class SecondaryPrivileges(
    val canAddProfiles: Boolean = false,
    val canManageStartup: Boolean = false,
    val canViewAccountProvider: Boolean = false,
    val canViewHarborAccount: Boolean = false,
    val canViewProviderAccount: Boolean = false,
    val canSignOutRoot: Boolean = false,
)

/**
 * The primary profile's id: [stored] while that profile is still here, else the first adult one. Profile
 * sync can replace a deleted profile with one under a new id, and someone always has to be primary.
 */
internal fun primaryAmong(stored: String, profiles: List<Profile>): String = when {
    profiles.isEmpty() || profiles.any { it.id == stored } -> stored
    else -> (profiles.firstOrNull { it.kid == null } ?: profiles.first()).id
}

/** Device-wide account choices: the account provider and what secondary profiles may change. */
@Serializable
data class AccountsShared(
    /** "stremio" or "nuvio" (Harbor's accountProvider). */
    val provider: String = "stremio",
    val privileges: SecondaryPrivileges = SecondaryPrivileges(),
    val nuvioPrivileges: SecondaryPrivileges = SecondaryPrivileges(),
    // PC: account/startup-defaults.tsx and picker-background.tsx. Device-wide, before profile load.
    val profilePromptInterval: String? = null,
    val lastProfileSelectedAt: Long = 0,
    val defaultProfileId: String = "",
    val nuvioDefaultProfileId: String = "",
    val pickerBackground: String? = null,
    val pickerDim: Int = 55,
    val primaryProfileId: String = MAIN_PROFILE,
    val nuvioLockedTabs: Map<String, Set<String>> = emptyMap(),
    /** PC: harbor.nuvio.kid.<slot> and parent PIN hash for kids profiles. */
    val nuvioKids: Map<String, KidConfig> = emptyMap(),
    val kidParentPinHash: String? = null,
    /** The stable id Nuvio's sync RPCs ask for (getOrCreateSyncClientId). */
    val nuvioClientId: String = "harbor-android-" + java.util.UUID.randomUUID().toString().replace("-", ""),
)

/**
 * Harbor's account system beside Stremio: the Harbor account, the account provider (Stremio
 * or Nuvio Cloud) with Nuvio's sign-in and cloud profiles, and PublicMetaDB. The Harbor
 * account, PMDB and the Nuvio profile slot belong to the active profile; the rest is the device's.
 */
class Accounts(private val repository: Repository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)

    private val _shared = MutableStateFlow(AccountsShared())
    val shared: StateFlow<AccountsShared> = _shared.asStateFlow()

    private val _nuvio = MutableStateFlow(NuvioState())
    val nuvio: StateFlow<NuvioState> = _nuvio.asStateFlow()

    private val _nuvioSlot = MutableStateFlow(1)
    /** Which of the six Nuvio cloud profiles this Harbor profile syncs with. */
    val nuvioSlot: StateFlow<Int> = _nuvioSlot.asStateFlow()

    private val _harbor = MutableStateFlow<HarborSession?>(null)
    val harbor: StateFlow<HarborSession?> = _harbor.asStateFlow()

    private val _pmdb = MutableStateFlow<PmdbSession?>(null)
    val pmdb: StateFlow<PmdbSession?> = _pmdb.asStateFlow()

    private val _pmdbListId = MutableStateFlow<String?>(null)
    /** The PMDB list Library and title pages add to; null is the account's watchlist. */
    val pmdbListId: StateFlow<String?> = _pmdbListId.asStateFlow()

    private val _pmdbWatched = MutableStateFlow<Set<String>>(emptySet())
    /** PMDB's watch history as Harbor ids, for Home's hide-watched and the cards' check. */
    val pmdbWatched: StateFlow<Set<String>> = _pmdbWatched.asStateFlow()

    private val _pmdbCw = MutableStateFlow<List<CwItem>>(emptyList())
    private val _nuvioCw = MutableStateFlow<List<CwItem>>(emptyList())
    /** Continue watching from PMDB ("Paused on PublicMetaDB") and the Nuvio profile's progress. */
    val externalCw: StateFlow<List<CwItem>> = combine(_pmdbCw, _nuvioCw) { a, b -> a + b }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _nuvioLibrary = MutableStateFlow<List<Meta>>(emptyList())
    /** The Nuvio profile's library, when Nuvio is the account provider. */
    val nuvioLibrary: StateFlow<List<Meta>> = _nuvioLibrary.asStateFlow()

    /** Nuvio is the provider and signed in: addons, progress and library come from it. */
    val nuvioActive: Boolean get() = _shared.value.provider == "nuvio" && _nuvio.value.session != null

    private val keyShared = stringPreferencesKey("accounts")
    private val keyNuvio = stringPreferencesKey("nuvio")
    private val keyHarbor get() = stringPreferencesKey(repository.profileKey("harborAccount"))
    private val keyPmdb get() = stringPreferencesKey(repository.profileKey("pmdb"))
    private val keyPmdbList get() = stringPreferencesKey(repository.profileKey("pmdbList"))
    private val keySlot get() = stringPreferencesKey(repository.profileKey("nuvioSlot"))

    private fun <T> decode(prefs: Preferences, key: Preferences.Key<String>, serializer: KSerializer<T>): T? =
        prefs[key]?.let { runCatching { Net.json.decodeFromString(serializer, it) }.getOrNull() }

    /**
     * Names a primary among [profiles] when the stored one is gone, and hands it that one's Harbor
     * sign-in, which would otherwise be left behind under an id nothing opens. Runs before a profile loads.
     */
    internal fun repairPrimary(prefs: androidx.datastore.preferences.core.MutablePreferences, profiles: List<Profile>) {
        val shared = decode(prefs, keyShared, AccountsShared.serializer()) ?: AccountsShared()
        val primary = primaryAmong(shared.primaryProfileId, profiles)
        if (primary == shared.primaryProfileId) return
        prefs[keyShared] = Net.json.encodeToString(AccountsShared.serializer(), shared.copy(primaryProfileId = primary))
        val from = stringPreferencesKey(repository.profileKeyFor(shared.primaryProfileId, "harborAccount"))
        val to = stringPreferencesKey(repository.profileKeyFor(primary, "harborAccount"))
        prefs[from]?.let { session ->
            if (prefs[to] == null) prefs[to] = session
            prefs.remove(from)
        }
    }

    /** Called with the store whenever a profile loads. */
    fun load(prefs: Preferences) {
        _shared.value = decode(prefs, keyShared, AccountsShared.serializer()) ?: AccountsShared().also { s ->
            scope.launch { repository.editStore { it[keyShared] = Net.json.encodeToString(AccountsShared.serializer(), s) } }
        }
        _nuvio.value = decode(prefs, keyNuvio, NuvioState.serializer()) ?: NuvioState()
        _harbor.value = decode(prefs, keyHarbor, HarborSession.serializer())
        _pmdb.value = decode(prefs, keyPmdb, PmdbSession.serializer())
        _pmdbListId.value = prefs[keyPmdbList]?.takeIf { it.isNotEmpty() }
        _nuvioSlot.value = prefs[keySlot]?.toIntOrNull()?.takeIf { it in 1..6 } ?: 1
        _pmdbWatched.value = emptySet()
        _pmdbCw.value = emptyList()
        _nuvioCw.value = emptyList()
        _nuvioLibrary.value = emptyList()
        scope.launch { refreshPmdb() }
        scope.launch {
            refreshNuvio()
            if (_nuvio.value.session != null) syncNuvioAddons()
        }
        // An expired token is renewed now, not left until a Harbor feature fails (PC 1.0.4's session recovery).
        scope.launch {
            val profile = repository.loadedProfileId
            val s = _harbor.value ?: return@launch
            val user = HarborAccount.me(s)
            if (user != null) saveHarborIfCurrent(profile, s, s.copy(user = user))
            else renewHarbor(s, profile)?.let { fresh -> HarborAccount.me(fresh)?.let { saveHarborIfCurrent(profile, fresh, fresh.copy(user = it)) } }
        }
    }

    private fun <T> save(key: Preferences.Key<String>, serializer: KSerializer<T>, value: T?) {
        scope.launch { repository.editStore { if (value == null) it.remove(key) else it[key] = Net.json.encodeToString(serializer, value) } }
    }

    fun updateShared(change: (AccountsShared) -> AccountsShared) {
        val before = _shared.value
        val next = change(before)
        _shared.value = next
        scope.launch { repository.editStore { it[keyShared] = Net.json.encodeToString(AccountsShared.serializer(), _shared.value) } }
        repository.syncKidsFilter()
        if (before.provider != next.provider) scope.launch {
            runCatching { repository.refresh() }
            refreshNuvio()
        }
    }

    /** What secondary profiles may do under the current provider. */
    fun privileges(): SecondaryPrivileges = _shared.value.let { if (it.provider == "nuvio") it.nuvioPrivileges else it.privileges }

    fun isPrimary(): Boolean = if (_shared.value.provider == "nuvio") _nuvioSlot.value == 1
        else repository.activeProfile.value?.id == _shared.value.primaryProfileId

    fun canSignOutRoot(): Boolean = isPrimary() || privileges().canSignOutRoot

    // ---- Harbor account ----

    fun saveHarbor(session: HarborSession?) {
        val prevId = _harbor.value?.user?.id
        val prevRefresh = _harbor.value?.refresh
        _harbor.value = session
        save(keyHarbor, HarborSession.serializer(), session)
        // The account's picture on this profile, as Harbor PC shows it.
        session?.user?.avatar?.let { url -> scope.launch { repository.useAccountAvatar(url) } }
        if (prevId != session?.user?.id || prevRefresh != session?.refresh) {
            repository.onHarborAccountChanged()
        }
    }

    suspend fun harborSignOut() {
        check(app.harbor.android.perf.Perf.isTv || canSignOutRoot()) { "Only the primary profile can sign out of the root account." }
        val s = _harbor.value ?: return
        saveHarbor(null)
        HarborAccount.logout(s)
    }

    /** Runs a Harbor account call, renewing the token once when it has expired. */
    suspend fun <T> withHarbor(renewOn: (Exception) -> Boolean = { true }, block: suspend (HarborSession) -> T): T {
        val profile = repository.loadedProfileId
        val s = _harbor.value ?: error("Sign in first.")
        return try {
            block(s)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || !renewOn(e)) throw e
            val fresh = renewHarbor(s, profile) ?: throw e
            block(fresh)
        }
    }

    /** Saves [next] only while [profile] is still loaded with the session [was] (no switch or sign-out since). */
    private fun saveHarborIfCurrent(profile: String, was: HarborSession, next: HarborSession) {
        if (repository.loadedProfileId == profile && _harbor.value?.token == was.token) saveHarbor(next)
    }

    private val harborRenewal = kotlinx.coroutines.sync.Mutex()

    /**
     * One renewal at a time: a refresh token works once, so two calls renewing together could
     * spend it twice and lose the session. A token another call already renewed is just used.
     * A failed renewal (offline, say) keeps the saved session for next time.
     */
    private suspend fun renewHarbor(stale: HarborSession, profile: String): HarborSession? = harborRenewal.withLock {
        // The call began under another profile: never hand it this profile's session.
        if (repository.loadedProfileId != profile) return@withLock null
        val current = _harbor.value ?: return@withLock null
        // Renewed by another call for the same account: use it. Another account signed in since: give up.
        if (current.token != stale.token) return@withLock current.takeIf { it.user.id == stale.user.id }
        val fresh = HarborAccount.refresh(current) ?: return@withLock null
        when {
            repository.loadedProfileId == profile ->
                // Signed out or into another account while renewing: that session stays, this one is dropped.
                if (_harbor.value?.token == current.token) saveHarbor(fresh) else return@withLock null
            else -> {
                // The profile changed while renewing: the spent refresh token is replaced in the profile it belongs to only.
                val key = stringPreferencesKey(repository.profileKeyFor(profile, "harborAccount"))
                repository.editStore { prefs ->
                    if (decode(prefs, key, HarborSession.serializer())?.token == current.token)
                        prefs[key] = Net.json.encodeToString(HarborSession.serializer(), fresh)
                }
            }
        }
        fresh
    }

    // ---- Nuvio ----

    private fun saveNuvio(state: NuvioState) {
        _nuvio.value = state
        save(keyNuvio, NuvioState.serializer(), state)
    }

    /** Keeps the token fresh; a refused refresh token signs out. */
    private val nuvioRefresh = kotlinx.coroutines.sync.Mutex()

    private suspend fun nuvioSession(): NuvioSession? = nuvioRefresh.withLock {
        // One refresh at a time: Nuvio rotates the refresh token, so a second one racing it would be refused.
        val s = _nuvio.value.session ?: return@withLock null
        if (!Nuvio.expiring(s)) return@withLock s
        val fresh = try {
            Nuvio.refresh(s)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline or Nuvio is down: keep the session and try again next time.
            return@withLock s
        }
        saveNuvio(_nuvio.value.copy(session = fresh))
        if (fresh == null && _shared.value.provider == "nuvio") updateShared { it.copy(provider = "stremio") }
        fresh
    }

    suspend fun nuvioSignedIn(session: NuvioSession) {
        unlockedNuvioSlots.clear()
        saveNuvio(NuvioState(session = session))
        refreshNuvioProfiles()
    }

    suspend fun refreshNuvioProfiles() {
        val s = nuvioSession() ?: return
        val profiles = runCatching { Nuvio.profiles(s) }.getOrNull() ?: return
        if (_nuvio.value.session?.userId != s.userId) return
        saveNuvio(_nuvio.value.copy(profiles = profiles, lastSyncedAt = System.currentTimeMillis()))
    }

    /** Signing out of Nuvio puts Stremio back as the provider (signOutNuvio). */
    suspend fun nuvioSignOut() {
        check(app.harbor.android.perf.Perf.isTv || canSignOutRoot()) { "Only the primary profile can sign out of the root account." }
        val s = _nuvio.value.session
        unlockedNuvioSlots.clear()
        saveNuvio(NuvioState())
        _nuvioCw.value = emptyList()
        _nuvioLibrary.value = emptyList()
        if (_shared.value.provider == "nuvio") updateShared { it.copy(provider = "stremio") }
        s?.let { Nuvio.signOut(it) }
    }

    fun setNuvioSlot(slot: Int) {
        if (!app.harbor.android.perf.Perf.isTv && _nuvio.value.profiles.any { it.profileIndex == slot && it.pinEnabled } && slot !in unlockedNuvioSlots) return
        if (_nuvioSlot.value != slot) {
            _nuvioCw.value = emptyList()
            _nuvioLibrary.value = emptyList()
        }
        _nuvioSlot.value = slot.coerceIn(1, 6)
        repository.syncKidsFilter()
        val key = keySlot
        scope.launch {
            repository.editStore { it[key] = slot.toString() }
            if (nuvioActive) {
                runCatching { repository.refresh() }
                refreshNuvio()
            }
        }
    }

    private val unlockedNuvioSlots = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    fun isNuvioSlotUnlocked(slot: Int): Boolean = _nuvio.value.profiles.none { it.profileIndex == slot && it.pinEnabled } || slot in unlockedNuvioSlots
    private val profileMutation = kotlinx.coroutines.sync.Mutex()

    /** PC: lib/nuvio/nuvio-profiles.ts. Serialize roster writes and reject stale account responses. */
    suspend fun saveNuvioProfile(profile: NuvioProfile) = profileMutation.withLock {
        val existing = _nuvio.value.profiles
        val creating = existing.none { it.profileIndex == profile.profileIndex }
        check(isPrimary() || (creating && privileges().canAddProfiles) || (!creating && _nuvioSlot.value == profile.profileIndex)) { "Only the primary profile can edit other profiles." }
        require(profile.profileIndex in 1..6 && profile.name.isNotBlank())
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        val next = existing.filterNot { it.profileIndex == profile.profileIndex } + profile
        Nuvio.pushProfiles(s, next.sortedBy { it.profileIndex }, _shared.value.nuvioClientId)
        check(_nuvio.value.session?.userId == s.userId) { "Account changed. Reopen the editor." }
        saveNuvio(_nuvio.value.copy(profiles = next.sortedBy { it.profileIndex }))
        refreshNuvioProfiles()
        if (nuvioActive) repository.refresh()
    }

    suspend fun deleteNuvioProfile(slot: Int) = profileMutation.withLock {
        check(isPrimary()) { "Only the primary profile can delete profiles." }
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        Nuvio.deleteProfile(s, slot, _shared.value.nuvioClientId)
        val next = _nuvio.value.profiles.filterNot { it.profileIndex == slot }
        Nuvio.pushProfiles(s, next, _shared.value.nuvioClientId)
        check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
        unlockedNuvioSlots.remove(slot)
        saveNuvio(_nuvio.value.copy(profiles = next))
        val key = "${s.userId}:$slot"
        updateShared { it.copy(nuvioKids = it.nuvioKids - key, nuvioLockedTabs = it.nuvioLockedTabs - key,
            nuvioDefaultProfileId = it.nuvioDefaultProfileId.takeUnless { id -> id == slot.toString() }.orEmpty()) }
        if (_nuvioSlot.value == slot) {
            // The primary may itself require a PIN. Keep the picker open until it is verified.
            repository.showProfilePicker()
        }
    }

    suspend fun verifyNuvioPin(slot: Int, pin: String) {
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        ProfilePinAttempts.verify("nuvio:${s.userId}:$slot") { Nuvio.verifyPin(s, slot, pin) }
        check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
        unlockedNuvioSlots.add(slot)
    }

    suspend fun setNuvioPin(slot: Int, pin: String?, current: String?) {
        check(isPrimary() || _nuvioSlot.value == slot) { "Only the primary profile can edit other profiles." }
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        Nuvio.setPin(s, slot, pin, current)
        check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
        unlockedNuvioSlots.remove(slot)
        refreshNuvioProfiles()
    }

    suspend fun uploadNuvioAvatar(slot: Int, bytes: ByteArray, mime: String): String {
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        return Nuvio.uploadAvatar(s, slot, bytes, mime).also {
            check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
        }
    }

    /** PC: lib/nuvio/nuvio-profiles.ts transferPrimaryNuvioProfile. Swaps slot 1 <-> targetSlot on server. */
    suspend fun transferPrimaryNuvioProfile(targetSlot: Int, sourcePin: String?, targetPin: String?) = profileMutation.withLock {
        check(isPrimary()) { "Only the primary profile can transfer this role." }
        require(targetSlot in 2..6) { "Select a secondary profile to transfer primary to." }
        val s = nuvioSession() ?: error("Sign in to Nuvio first.")
        val targetKidKey = "${s.userId}:$targetSlot"
        check(_shared.value.nuvioKids[targetKidKey] == null) { "A kids profile cannot become the primary profile." }
        val profiles = _nuvio.value.profiles
        val slot1 = profiles.firstOrNull { it.profileIndex == 1 } ?: error("Primary profile not found.")
        val target = profiles.firstOrNull { it.profileIndex == targetSlot } ?: error("Target profile not found.")
        check(!target.isKids) { "A kids profile cannot become the primary profile." }
        repository.identitySync.requireNoPendingNuvioTransfer(s.userId, targetSlot)
        val srcPin = sourcePin?.trim()?.takeIf { it.isNotEmpty() }
        val dstPin = targetPin?.trim()?.takeIf { it.isNotEmpty() }
        if (slot1.pinEnabled) {
            require(!srcPin.isNullOrEmpty()) { "Enter the primary profile PIN." }
            ProfilePinAttempts.verify("nuvio:${s.userId}:1") { Nuvio.verifyPin(s, 1, srcPin) }
        }
        if (target.pinEnabled) {
            require(!dstPin.isNullOrEmpty()) { "Enter the target profile PIN." }
            ProfilePinAttempts.verify("nuvio:${s.userId}:$targetSlot") { Nuvio.verifyPin(s, targetSlot, dstPin) }
        }
        val swapped = profiles.map { p ->
            when (p.profileIndex) {
                1 -> target.copy(profileIndex = 1, usesPrimaryAddons = false)
                targetSlot -> slot1.copy(profileIndex = targetSlot, usesPrimaryAddons = slot1.usesPrimaryAddons)
                else -> p
            }
        }.sortedBy { it.profileIndex }
        val clientId = _shared.value.nuvioClientId
        var restoreCloud: (suspend () -> Unit)? = null
        var pinAt1 = srcPin.takeIf { slot1.pinEnabled }
        var pinAtTarget = dstPin.takeIf { target.pinEnabled }
        var rosterAttempted = false
        try {
            check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
            restoreCloud = Nuvio.swapProfileCloudData(s, 1, targetSlot, clientId)
            if (slot1.pinEnabled || target.pinEnabled) {
                Nuvio.setPin(s, 1, dstPin.takeIf { target.pinEnabled }, pinAt1)
                pinAt1 = dstPin.takeIf { target.pinEnabled }
                Nuvio.setPin(s, targetSlot, srcPin.takeIf { slot1.pinEnabled }, pinAtTarget)
                pinAtTarget = srcPin.takeIf { slot1.pinEnabled }
            }
            rosterAttempted = true
            Nuvio.pushProfiles(s, swapped, clientId)
            check(_nuvio.value.session?.userId == s.userId) { "Account changed." }
        } catch (e: Exception) {
            var rollbackFailed = false
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                suspend fun recover(block: suspend () -> Unit) { try { block() } catch (_: Exception) { rollbackFailed = true } }
                if (rosterAttempted) recover { Nuvio.pushProfiles(s, profiles, clientId) }
                if (pinAt1 != srcPin.takeIf { slot1.pinEnabled }) recover { Nuvio.setPin(s, 1, srcPin.takeIf { slot1.pinEnabled }, pinAt1) }
                if (pinAtTarget != dstPin.takeIf { target.pinEnabled }) recover { Nuvio.setPin(s, targetSlot, dstPin.takeIf { target.pinEnabled }, pinAtTarget) }
                restoreCloud?.let { recover(it) }
            }
            if (rollbackFailed) error("Transfer failed and recovery is incomplete. Check both cloud profiles before retrying.")
            throw e
        }
        unlockedNuvioSlots.clear()
        val k1 = "${s.userId}:1"
        val kt = "${s.userId}:$targetSlot"
        updateShared { sh ->
            val l1 = sh.nuvioLockedTabs[k1]; val lt = sh.nuvioLockedTabs[kt]
            val nextLocks = sh.nuvioLockedTabs.toMutableMap().apply {
                remove(k1); remove(kt)
                if (lt != null) put(k1, lt)
                if (l1 != null) put(kt, l1)
            }
            sh.copy(nuvioLockedTabs = nextLocks)
        }
        saveNuvio(_nuvio.value.copy(profiles = swapped))
        refreshNuvioProfiles()
        if (slot1.pinEnabled) unlockedNuvioSlots.add(targetSlot)
        setNuvioSlot(targetSlot)
    }

    /** The slot whose addons this profile uses: slot 1 when its cloud profile uses the primary's. */
    private fun addonSlot(): Int {
        val slot = _nuvioSlot.value
        return if (_nuvio.value.profiles.firstOrNull { it.profileIndex == slot }?.usesPrimaryAddons == true) 1 else slot
    }

    suspend fun nuvioAddons(): List<NuvioAddon>? {
        val s = nuvioSession() ?: return null
        return runCatching { Nuvio.addons(s, addonSlot()) }.getOrNull()
    }

    /** Progress and library from the Nuvio profile, when Nuvio is the provider. */
    suspend fun refreshNuvio() {
        if (!nuvioActive) {
            _nuvioCw.value = emptyList()
            _nuvioLibrary.value = emptyList()
            return
        }
        val s = nuvioSession() ?: return
        val slot = _nuvioSlot.value
        if (_nuvio.value.profiles.isEmpty()) refreshNuvioProfiles()
        runCatching { Nuvio.progress(s, slot) }.getOrNull()?.let { list ->
            if (_nuvio.value.session?.userId == s.userId && _nuvioSlot.value == slot) _nuvioCw.value = list.filter { it.durationMs <= 0 || it.positionMs < it.durationMs * 0.95 }
        }
        runCatching { Nuvio.library(s, slot) }.getOrNull()?.let {
            if (_nuvio.value.session?.userId == s.userId && _nuvioSlot.value == slot) _nuvioLibrary.value = it
        }
    }

    internal suspend fun addTransferredNuvioWatchlist(
        userId: String,
        slot: Int,
        items: List<Meta>,
        guard: () -> Unit,
    ) {
        guard()
        val session = nuvioSession()?.takeIf { it.userId == userId } ?: error("Sign in to Nuvio first.")
        guard()
        Nuvio.addToLibrary(session, slot, _shared.value.nuvioClientId, items)
        guard()
        val ids = items.mapTo(hashSetOf()) { it.id }
        _nuvioLibrary.value = items + _nuvioLibrary.value.filterNot { it.id in ids }
    }

    internal suspend fun readTransferNuvioWatchlist(userId: String, slot: Int, guard: () -> Unit): List<Meta> {
        guard()
        val session = nuvioSession()?.takeIf { it.userId == userId } ?: error("Sign in to Nuvio first.")
        guard()
        return Nuvio.library(session, slot)
    }

    fun inNuvioLibrary(id: String) = _nuvioLibrary.value.any { it.id == id }

    /** My List in Nuvio mode: the Nuvio profile's library. */
    fun toggleNuvioLibrary(meta: Meta) {
        val on = !inNuvioLibrary(meta.id)
        _nuvioLibrary.value = if (on) listOf(meta) + _nuvioLibrary.value else _nuvioLibrary.value.filterNot { it.id == meta.id }
        scope.launch {
            val s = nuvioSession() ?: return@launch
            val client = _shared.value.nuvioClientId
            runCatching { if (on) Nuvio.addToLibrary(s, _nuvioSlot.value, client, meta) else Nuvio.removeFromLibrary(s, _nuvioSlot.value, client, meta) }
        }
    }

    // ---- Addon origins (nuvio-addon-registry.ts): which account each addon came from ----

    private val _origins = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Normalized addon URL → "stremio", "nuvio" or "both", for the Addons page's badges. */
    val origins: StateFlow<Map<String, String>> = _origins.asStateFlow()

    fun normalizeAddonUrl(url: String): String = runCatching {
        val u = parseAddonUri(url)
        "${u.scheme}://${u.host}${if (u.port > 0) ":${u.port}" else ""}${u.path.replace(Regex("/manifest\\.json$", RegexOption.IGNORE_CASE), "").trimEnd('/')}"
    }.getOrDefault(url.trim().lowercase())

    /** Pulls the Nuvio profile's addons and compares them with the Stremio account's. */
    suspend fun syncNuvioAddons(): List<NuvioAddon>? {
        val nuvio = nuvioAddons() ?: return null
        val stremio = repository.account.value?.let { runCatching { StremioApi.addonsRaw(it.authKey) }.getOrNull() }.orEmpty()
            .mapNotNull { (it["transportUrl"] as? kotlinx.serialization.json.JsonPrimitive)?.content }
        val s = stremio.map(::normalizeAddonUrl).toSet()
        val n = nuvio.map { normalizeAddonUrl(it.url) }.toSet()
        _origins.value = (s + n).associateWith { if (it in s && it in n) "both" else if (it in s) "stremio" else "nuvio" }
        return nuvio
    }

    // ---- PublicMetaDB ----

    /** Checks the key with PMDB first; false when it's refused. */
    suspend fun pmdbConnect(apiKey: String, username: String?): Boolean {
        val key = apiKey.trim()
        if (!PublicMetaDb.verify(key)) return false
        val session = PmdbSession(key, username?.trim()?.takeIf { it.isNotEmpty() } ?: _pmdb.value?.takeIf { it.apiKey == key }?.username, System.currentTimeMillis())
        _pmdb.value = session
        save(keyPmdb, PmdbSession.serializer(), session)
        refreshPmdb()
        return true
    }

    fun pmdbUsername(username: String) {
        val s = _pmdb.value ?: return
        val next = s.copy(username = username.trim().ifEmpty { null })
        _pmdb.value = next
        save(keyPmdb, PmdbSession.serializer(), next)
    }

    init {
        // PublicMetaDB refusing the key (401) ends the connection, as PC's client does; a key has no renewal.
        PublicMetaDb.onUnauthorized = { refused -> if (_pmdb.value?.apiKey == refused.apiKey) pmdbDisconnect() }
    }

    fun pmdbDisconnect() {
        _pmdb.value = null
        save(keyPmdb, PmdbSession.serializer(), null)
        setPmdbList(null)
        _pmdbWatched.value = emptySet()
        _pmdbCw.value = emptyList()
    }

    fun setPmdbList(id: String?) {
        _pmdbListId.value = id
        scope.launch { repository.editStore { if (id == null) it.remove(keyPmdbList) else it[keyPmdbList] = id } }
    }

    /** Watch history and resume points from PMDB. */
    suspend fun refreshPmdb() {
        val s = _pmdb.value ?: return
        runCatching { PublicMetaDb.watchedIds(s) }.getOrNull()?.let { if (_pmdb.value == s) _pmdbWatched.value = it }
        val cw = if (repository.settings.value.pmdbInContinueWatching) runCatching { PublicMetaDb.continueWatching(s) }.getOrDefault(emptyList()) else emptyList()
        // Disconnected (or another account) meanwhile: this answer is stale.
        if (_pmdb.value == s) _pmdbCw.value = cw
    }

    /**
     * Finishes confirmed by PMDB or Nuvio in this viewing, per profile and provider, and the ones
     * still being sent. A finish is marked only once it went through, so one that failed offline
     * is sent again by the next save; going back below 90% re-arms it.
     */
    private val finishSent = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val finishInFlight = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val lastPush = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Sends one provider's finish unless it was confirmed already or is on its way. */
    private fun sendFinish(key: String, send: suspend () -> Unit) {
        if (key in finishSent || !finishInFlight.add(key)) return
        scope.launch {
            try {
                runCatching { send() }.onSuccess { finishSent += key }
            } finally {
                finishInFlight -= key
            }
        }
    }

    /**
     * A resume point saved on this device: sent on to PMDB (when scrobbling is on) and to the
     * Nuvio profile (in Nuvio mode). Pauses close together are sent once a minute at most. At 90%
     * the title is complete: PMDB marks it watched and drops its resume point (scrobble.ts).
     */
    fun playbackSaved(videoId: String, positionMs: Long, durationMs: Long, meta: Meta?, video: Video?) {
        val now = System.currentTimeMillis()
        val finished = TrackerPolicy.pmdbComplete(positionMs, durationMs)
        val owner = repository.profileKey("playback")
        val metaId = meta?.id ?: videoId.substringBefore(':')
        val type = meta?.type ?: if (video?.season != null) "series" else "movie"
        val season = video?.season
        val episode = video?.episode
        if (!finished) {
            finishSent.removeAll(setOf("$owner|pmdb|$videoId", "$owner|nuvio|$videoId"))
            if (now - (lastPush["$owner|$videoId"] ?: 0) < 60_000) return
            lastPush["$owner|$videoId"] = now
        }
        _pmdb.value?.takeIf { repository.settings.value.pmdbScrobble && TrackerPolicy.pmdbSaves(positionMs, durationMs) }?.let { s ->
            if (finished) sendFinish("$owner|pmdb|$videoId") {
                val target = PublicMetaDb.target(s, metaId, type, season, episode) ?: return@sendFinish
                PublicMetaDb.complete(s, target)
                refreshPmdb()
            } else scope.launch {
                val target = PublicMetaDb.target(s, metaId, type, season, episode) ?: return@launch
                runCatching { PublicMetaDb.saveResume(s, target, positionMs, durationMs) }
            }
        }
        if (nuvioActive) {
            val push: suspend () -> Unit = {
                val s = nuvioSession() ?: error("Nuvio is signed out.")
                Nuvio.pushProgress(s, _nuvioSlot.value, _shared.value.nuvioClientId, metaId, season, episode, positionMs, durationMs)
            }
            if (finished) sendFinish("$owner|nuvio|$videoId", push) else scope.launch { runCatching { push() } }
        }
    }

    /** "Mark as watched" on episodes, mirrored to PMDB's history one episode at a time (use-mark-season.ts). */
    fun markEpisodesWatched(meta: Meta, episodes: List<Pair<Int, Int>>, on: Boolean) {
        val s = _pmdb.value ?: return
        scope.launch {
            for ((season, episode) in episodes) {
                val target = PublicMetaDb.target(s, meta.id, "series", season, episode) ?: return@launch
                runCatching { if (on) PublicMetaDb.markWatched(s, target) else PublicMetaDb.unmarkWatched(s, target) }
                if (_pmdb.value != s) return@launch
            }
            runCatching { PublicMetaDb.watchedIds(s) }.getOrNull()?.let { if (_pmdb.value == s) _pmdbWatched.value = it }
        }
    }

    /** "Mark watched" on a title page, mirrored to PMDB's history. */
    fun markWatched(meta: Meta, on: Boolean) {
        val s = _pmdb.value ?: return
        scope.launch {
            val target = PublicMetaDb.target(s, meta.id, meta.type) ?: return@launch
            runCatching { if (on) PublicMetaDb.markWatched(s, target) else PublicMetaDb.unmarkWatched(s, target) }
            runCatching { PublicMetaDb.watchedIds(s) }.getOrNull()?.let { _pmdbWatched.value = it }
        }
    }
}
