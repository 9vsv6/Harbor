package app.harbor.android.data.notifications

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.HarborSession
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.Net
import app.harbor.android.data.Repository
import app.harbor.android.ui.discovery.DiscoveryProfileCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class BellState(
    /** The Harbor account it belongs to; null is no bell (signed out, or a kids profile). */
    val account: String? = null,
    val loaded: Boolean = false,
    val items: List<BellItem> = emptyList(),
    val pending: List<HarborPeople.Pending> = emptyList(),
    val dismissed: Set<String> = emptySet(),
    val preferences: Map<String, Boolean> = emptyMap(),
    val syncFailed: Boolean = false,
    /** Unread direct messages. */
    val messages: Int = 0,
    /** New episodes of your shows. Found on this device, so the server's read mark isn't theirs. */
    val episodes: List<BellItem> = emptyList(),
) {
    /** Newest first. Friend requests come from the pending list, which can be answered. */
    val visible: List<BellItem> = (items + episodes)
        .filter { it.id !in dismissed && it.kind != "friend-request" && BellCategories.enabled(it, preferences) }
        .sortedByDescending { it.at }
    val requests: List<HarborPeople.Pending> = if (BellCategories.on("friend_requests", preferences)) pending else emptyList()
    val unread: Int = visible.count { !it.read } + requests.size
    /** The number on your picture. */
    val waiting: Int = unread + messages
}

/** A failed call as a Result, letting cancellation through. */
internal inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/** A Harbor call that renews the session only when the server refused it, not when the network failed. */
internal suspend fun <T> Repository.harborCall(block: suspend (HarborSession) -> T): T =
    accounts.withHarbor(renewOn = { (it as? HarborSocial.ApiError)?.status == 401 }, block = block)

/** What the bell remembers on this device, per Harbor account. */
internal class BellStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("harbor_notifications", Context.MODE_PRIVATE)

    fun dismissed(account: String): Set<String> = prefs.getString("dismissed.$account", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    fun saveDismissed(account: String, ids: Set<String>) = prefs.edit().putString("dismissed.$account", ids.joinToString("\n")).apply()

    fun preferences(account: String): Map<String, Boolean> =
        prefs.getString("preferences.$account", null)?.let { runCatching { BellCategories.parse(Net.json.parseToJsonElement(it)) }.getOrNull() }.orEmpty()
    fun savePreferences(account: String, value: Map<String, Boolean>, dirty: Boolean) =
        prefs.edit().putString("preferences.$account", BellCategories.encode(value).toString()).putBoolean("dirty.$account", dirty).apply()

    fun seenEpisodes(profile: String): Set<String> = prefs.getString("episodes.$profile", null)?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    fun saveSeenEpisodes(profile: String, ids: Collection<String>) = prefs.edit().putString("episodes.$profile", ids.toList().takeLast(300).joinToString("\n")).apply()

    /** Changed here and not yet saved to the account. */
    fun dirty(account: String) = prefs.getBoolean("dirty.$account", false)
}

/** The bell's state, shared by the button, its panel and Settings (PC use-notification-center.ts). */
internal object NotificationCenter {
    /** A [BellItem.kind] of this device's own. */
    const val EPISODE = "new-episode"
    private const val POLL_MS = 60_000L
    private const val EPISODES_MS = 30 * 60_000L
    private const val MAX_DISMISSED = 500

    private val _state = MutableStateFlow(BellState())
    val state: StateFlow<BellState> = _state.asStateFlow()

    /** The panel is up. */
    var open by mutableStateOf(false)

    private var store: BellStore? = null
    private val saving = Mutex()

    /** Changes the state only while [account] is still the one signed in. */
    private fun change(account: String, block: (BellState) -> BellState) = _state.update { if (it.account == account) block(it) else it }

    /** Shows [account]'s bell and keeps it fresh until cancelled; null puts the bell away. */
    suspend fun follow(repository: Repository, context: Context, account: String?) {
        val saved = store ?: BellStore(context).also { store = it }
        if (account == null) {
            _state.value = BellState()
            open = false
            return
        }
        if (_state.value.account != account) {
            _state.value = BellState(account, dismissed = saved.dismissed(account), preferences = saved.preferences(account))
        }
        syncPreferences(repository, account)
        coroutineScope {
            launch { followEpisodes(repository, account) }
            while (true) {
                refresh(repository, account)
                delay(POLL_MS)
            }
        }
    }

    /** Looks for new episodes as the library changes, and every half hour. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private suspend fun followEpisodes(repository: Repository, account: String) {
        combine(repository.library, repository.activeProfile, repository.addons) { library, _, addons -> library.isNotEmpty() && addons.isNotEmpty() }
            .debounce(3_000).collectLatest { ready ->
                val profile = repository.loadedProfileId
                while (true) {
                    val found = if (ready) attempt { repository.newEpisodes() }.getOrNull() else emptyList()
                    if (repository.loadedProfileId != profile) return@collectLatest
                    val seen = store?.seenEpisodes(profile).orEmpty()
                    if (found != null) change(account) { s -> s.copy(episodes = found.map { episodeItem(it, seen) }) }
                    delay(EPISODES_MS)
                }
            }
    }

    private fun episodeItem(new: Repository.NewEpisode, seen: Set<String>): BellItem {
        val id = "e:${new.show.id}:${new.video.season}:${new.video.episode}"
        return BellItem(
            id, theme = false, kind = EPISODE, title = new.show.name,
            body = listOfNotNull("S${new.video.season} E${new.video.episode}", new.video.title?.takeIf { it.isNotBlank() }).joinToString(" · "),
            cover = new.show.poster ?: new.video.thumbnail, entityType = null, targetId = new.show.id, data = null, at = new.at, read = id in seen,
        )
    }

    private suspend fun refresh(repository: Repository, account: String) = coroutineScope {
        val theme = async { attempt { repository.harborCall { HarborNotifications.theme(it.token) } }.getOrNull() }
        val social = async { attempt { repository.harborCall { HarborNotifications.social(it.token) } }.getOrNull() }
        val pending = async { attempt { repository.harborCall { HarborPeople.pending(it.token) } }.getOrNull() }
        val inbox = async { attempt { repository.harborCall { HarborPeople.inbox(it.token) } }.getOrNull() }
        val themes = theme.await()
        val people = social.await()
        val requests = pending.await()
        val unreadMessages = inbox.await()?.unread
        if (repository.accounts.harbor.value?.user?.id != account) return@coroutineScope
        // A feed that didn't load keeps what it had.
        change(account) { s ->
            s.copy(
                loaded = true,
                items = (themes ?: s.items.filter { it.theme }) + (people ?: s.items.filter { !it.theme }),
                pending = requests ?: s.pending,
                messages = unreadMessages ?: s.messages,
            )
        }
    }

    /** Community looked at the inbox: the number on your picture follows at once. */
    fun messagesUnread(count: Int) = _state.update { if (it.account != null) it.copy(messages = count) else it }

    fun refreshNow(repository: Repository) {
        val account = _state.value.account ?: return
        repository.appScope.launch { refresh(repository, account) }
    }

    fun markAllRead(repository: Repository) {
        val s = _state.value
        val account = s.account ?: return
        val newEpisodes = s.episodes.filter { !it.read }.map { it.id }
        if (newEpisodes.isNotEmpty()) {
            val profile = repository.loadedProfileId
            store?.run { saveSeenEpisodes(profile, seenEpisodes(profile) + newEpisodes) }
            change(account) { it.copy(episodes = it.episodes.map { item -> item.copy(read = true) }) }
        }
        val unread = s.items.filter { !it.read }
        if (unread.isEmpty()) return
        change(account) { it.copy(items = it.items.map { item -> item.copy(read = true) }) }
        repository.appScope.launch {
            if (repository.accounts.harbor.value?.user?.id != account) return@launch
            if (unread.any { it.theme }) attempt { repository.harborCall { HarborNotifications.markThemeRead(it.token) } }
            if (unread.any { !it.theme }) attempt { repository.harborCall { HarborNotifications.markSocialRead(it.token) } }
        }
    }

    fun dismiss(ids: Collection<String>) {
        val account = _state.value.account ?: return
        change(account) { it.copy(dismissed = (it.dismissed + ids).toList().takeLast(MAX_DISMISSED).toSet()) }
        store?.saveDismissed(account, _state.value.dismissed)
    }

    fun clearAll(repository: Repository) {
        val ids = _state.value.visible.map { it.id }
        markAllRead(repository)
        dismiss(ids)
    }

    /** Accepts or declines a friend request; it leaves the list at once and returns if the server refused. */
    fun answer(repository: Repository, request: HarborPeople.Pending, accept: Boolean, onFailed: (String?) -> Unit) {
        val account = _state.value.account ?: return
        change(account) { it.copy(pending = it.pending.filter { p -> p.edgeId != request.edgeId }) }
        repository.appScope.launch {
            if (repository.accounts.harbor.value?.user?.id != account) return@launch
            attempt {
                repository.harborCall { if (accept) HarborPeople.accept(request.edgeId, it.token) else HarborPeople.decline(request.edgeId, it.token) }
                DiscoveryProfileCache.publishFriendStatus(account, request.handle, if (accept) "friends" else "none")
            }.onFailure { onFailed(it.message) }
            refresh(repository, account)
        }
    }

    fun setPreference(repository: Repository, category: String, on: Boolean) {
        val account = _state.value.account ?: return
        change(account) { it.copy(preferences = it.preferences + (category to on)) }
        store?.savePreferences(account, _state.value.preferences, dirty = true)
        repository.appScope.launch { syncPreferences(repository, account) }
    }

    /** Sends choices the account doesn't have yet; otherwise takes the account's. */
    private suspend fun syncPreferences(repository: Repository, account: String) = saving.withLock {
        val saved = store ?: return@withLock
        val now = _state.value
        if (now.account != account || repository.accounts.harbor.value?.user?.id != account) return@withLock
        if (saved.dirty(account)) {
            val sent = now.preferences
            val failure = attempt { repository.harborCall { HarborNotifications.savePreferences(sent, it.token) } }.exceptionOrNull()
            // A server without this setting keeps the choice on the device, as PC does.
            val failed = failure != null && (failure as? HarborSocial.ApiError)?.status !in listOf(404, 405)
            if (!failed && _state.value.account == account && _state.value.preferences == sent) saved.savePreferences(account, sent, dirty = false)
            change(account) { it.copy(syncFailed = failed) }
        } else {
            val theirs = attempt { repository.harborCall { HarborNotifications.preferences(it.token) } }.getOrNull() ?: return@withLock
            // Changed while loading: that choice wins and is sent next.
            if (saved.dirty(account) || theirs.isEmpty()) return@withLock
            change(account) { it.copy(preferences = theirs) }
            saved.savePreferences(account, theirs, dirty = false)
        }
    }
}
