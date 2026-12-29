package app.harbor.android.data.together

import android.annotation.SuppressLint
import android.content.Context
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.Playback
import app.harbor.android.data.Stream
import app.harbor.android.data.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

data class ChatLine(val from: String, val name: String, val text: String, val at: Long)

/** The host opened something: shown for a moment, then joined on its own (unless guests pick their source). */
data class IncomingInvite(val name: String, val invite: PlayInvite, val at: Long)

/**
 * Watch Together for the whole app (PC src/lib/together/provider.tsx): the one room this device is
 * in, its chat and invites, and the relay it uses. Everything here is the main thread's.
 */
@SuppressLint("StaticFieldLeak") // Only the application's own context.
object Together {
    private const val REJOIN_MS = 15 * 60_000L
    private const val INVITED_MS = 60_000L
    private const val KEEP_CHAT = 200
    /** How long joining waits to hear which file the host plays. */
    private const val SOURCE_WAIT_MS = 6_000L

    private lateinit var context: Context
    private lateinit var store: TogetherStore
    lateinit var client: RoomClient
        private set
    private val scope = MainScope()

    /**
     * A connection of its own: a room stays open for hours, and neither rooms nor Cloudflare's API
     * may pass through what Harbor adds for extension websites.
     */
    val http by lazy {
        Net.client.newBuilder().apply { interceptors().clear(); networkInterceptors().clear() }
            .eventListener(okhttp3.EventListener.NONE).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    }

    private val _settings = MutableStateFlow(TogetherSettings())
    val settings: StateFlow<TogetherSettings> = _settings.asStateFlow()
    private val _chat = MutableStateFlow<List<ChatLine>>(emptyList())
    val chat: StateFlow<List<ChatLine>> = _chat.asStateFlow()
    private val _incoming = MutableStateFlow<IncomingInvite?>(null)
    val incoming: StateFlow<IncomingInvite?> = _incoming.asStateFlow()

    /** Someone wrote since the chat was last on screen. */
    val unread = MutableStateFlow(false)
    /** Your own reactions: the relay tells only the others. */
    val reacted = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 16)

    fun react(emoji: String) {
        client.react(emoji)
        reacted.tryEmit(emoji)
    }

    /** An invite that was accepted, for MainActivity to open. */
    val opening = MutableStateFlow<PlayInvite?>(null)
    /** The Watch Together sheet is up. */
    val sheet = MutableStateFlow(false)
    /** An opened invite link waits for its yes. */
    val link = MutableStateFlow<RoomInvite?>(null)

    val guestName: String get() = store.guestName
    val inRoom: Boolean get() = client.snapshot.value.inRoom

    fun init(context: Context) {
        this.context = context.applicationContext
        store = TogetherStore(this.context)
        _settings.value = store.read()
        client = RoomClient(http, scope, store.clientId)
        scope.launch {
            client.events.collect { event ->
                when (event) {
                    is RoomEvent.Chat -> {
                        _chat.value = (_chat.value + ChatLine(event.from, event.name, event.text, event.at)).takeLast(KEEP_CHAT)
                        if (event.from != client.clientId && !sheet.value) unread.value = true
                    }
                    is RoomEvent.Invite -> IncomingInvite(event.name, event.invite, System.currentTimeMillis()).let { latest.value = it; _incoming.value = it }
                    else -> {}
                }
            }
        }
        scope.launch {
            client.snapshot.collect { snap ->
                if (snap.joined) store.room = SavedRoom(snap.relayUrl, snap.room.orEmpty(), System.currentTimeMillis())
                if (!snap.inRoom) { _chat.value = emptyList(); unread.value = false; _incoming.value = null; latest.value = null; accepted = null }
            }
        }
        // The saved room stays fresh for as long as this device is in it.
        scope.launch {
            while (true) {
                client.snapshot.first { it.joined }
                val snap = client.snapshot.value
                store.room = SavedRoom(snap.relayUrl, snap.room.orEmpty(), System.currentTimeMillis())
                delay(60_000)
            }
        }
    }

    // ---- Settings ----

    fun update(change: (TogetherSettings) -> TogetherSettings) {
        val next = change(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        store.write(next)
        introduce()
    }

    private var profileName: String? = null
    private var color: String? = null

    /** Who this device is in a room: the name typed for rooms, else the profile's. */
    fun identity(name: String?, argb: Long?) {
        profileName = name?.trim()?.takeIf { it.isNotEmpty() }
        color = argb?.let { "#%06x".format(java.util.Locale.ROOT, it and 0xFFFFFF) }
        introduce()
    }

    val shownName: String get() = _settings.value.name.ifBlank { profileName ?: store.guestName }

    private fun introduce() = client.setProfile(shownName, color)

    fun useRelay(url: String) = update { it.copy(relayUrl = Relay.migrated(url)) }

    // ---- Rooms ----

    fun create() {
        val relay = _settings.value.relayUrl.ifEmpty { return }
        enter(relay, RoomCodes.generate())
    }

    fun join(code: String) {
        val room = RoomCodes.normalize(code).takeIf { it.length == RoomCodes.LENGTH } ?: return
        enter(_settings.value.relayUrl.ifEmpty { return }, room)
    }

    /** A friend's link names their relay: it becomes this device's too, as on PC. */
    fun join(invite: RoomInvite) {
        useRelay(invite.relayUrl)
        enter(invite.relayUrl, invite.room)
    }

    private fun enter(relay: String, room: String) {
        introduce()
        _chat.value = emptyList()
        _incoming.value = null
        accepted = null
        client.join(relay, room)
    }

    /** The room from a few minutes ago, if Harbor closed while in it. */
    fun rejoinable(): SavedRoom? = store.room?.takeIf { !inRoom && System.currentTimeMillis() - it.at < REJOIN_MS && it.relayUrl.isNotEmpty() }
    fun rejoin() { rejoinable()?.let { enter(it.relayUrl, it.room) } }

    fun leave() {
        client.leave()
        store.room = null
        opening.value = null
    }

    fun roomInvite(): RoomInvite? = client.snapshot.value.let { s -> s.room?.let { RoomInvite(s.relayUrl, it) } }

    // ---- What the room watches ----

    /** An accepted invite, and the ids it plays under here (an addon may name the title differently). */
    private class Accepted(val invite: PlayInvite, val at: Long, var metaId: String = invite.mediaId, var videoId: String? = null)
    private var accepted: Accepted? = null

    /** What the host opened last, to join it after all. */
    val latest = MutableStateFlow<IncomingInvite?>(null)
    /** Shows a dismissed invite again; joining it is then up to the viewer. */
    fun offerAgain() { _incoming.value = latest.value?.copy(at = 0) }

    fun dismissInvite() { _incoming.value = null }

    fun accept(): PlayInvite? = _incoming.value?.invite?.also {
        _incoming.value = null
        accepted = Accepted(it, System.currentTimeMillis())
    }

    /** What an accepted invite turned out to be here. */
    fun opensAs(metaId: String, videoId: String) { accepted?.let { it.metaId = metaId; it.videoId = videoId } }

    private fun acceptedFor(metaId: String, videoId: String) = accepted?.takeIf { inRoom && it.metaId == metaId && it.videoId == videoId }

    /** Joining a host starts the best source by itself, unless the host has everyone pick. */
    fun autoPlays(metaId: String, videoId: String): Boolean =
        acceptedFor(metaId, videoId)?.let { !it.invite.guestPick && System.currentTimeMillis() - it.at < 120_000 } == true

    /** The host's own file, to look for the same one first. The host may still be choosing it: waits a moment. */
    suspend fun hostSource(metaId: String, videoId: String): Playback.SourceRef? = withContext(Dispatchers.Main.immediate) {
        val invite = acceptedFor(metaId, videoId)?.invite?.takeIf { !it.guestPick } ?: return@withContext null
        val source = invite.source ?: withTimeoutOrNull(SOURCE_WAIT_MS) {
            client.snapshot.first { it.state?.mediaKey == invite.mediaKey && it.state.source != null || !it.inRoom }.state?.source
        } ?: return@withContext null
        Playback.SourceRef(
            addonId = null,
            resolution = source.resolution?.let { r -> if (r.contains("4k", true)) 2160 else r.filter(Char::isDigit).toIntOrNull() } ?: 0,
            releaseGroup = source.title?.let { Playback.sourceRef(Stream(name = it, title = it), "", null).releaseGroup },
            languages = emptyList(),
            infoHash = source.infoHash?.lowercase(),
            fileIdx = source.fileIdx,
            videoId = null,
        )
    }

    /**
     * What plays here in the room's words, or null for what can't be shared (a channel, a plugin's
     * page) or isn't known yet (an episode whose show is still loading).
     */
    fun media(type: String, metaId: String, videoId: String, meta: Meta?, episode: Video?, title: String, stream: Stream?, height: Int, durationSec: Double?): RoomMedia? {
        if (metaId.isBlank() || "://" in metaId || metaId.startsWith("plugin:") || type in setOf("tv", "channel", "events", "live")) return null
        val source = stream?.let {
            SourceDescriptor(
                title = (it.behaviorHints?.filename ?: it.behaviorHints?.fileName ?: it.title ?: it.name)?.take(300),
                resolution = when { height >= 1500 -> "2160p"; height >= 1000 -> "1080p"; height >= 700 -> "720p"; height > 0 -> "480p"; else -> null },
                sizeBytes = it.behaviorHints?.videoSize ?: it.size,
                infoHash = it.infoHash?.lowercase(),
                fileIdx = it.fileIdx,
                durationSec = durationSec,
            )
        }
        acceptedFor(metaId, videoId)?.invite?.let { return RoomMedia(it.mediaId, it.mediaTitle, it.episode, it.posterUrl, source) }
        if (title.isBlank() && meta == null) return null
        val named = meta?.name?.takeIf { it.isNotBlank() } ?: title
        if (type == "movie" || videoId == metaId && meta != null && meta.videos.isNullOrEmpty()) return RoomMedia(metaId, named, null, meta?.poster, source)
        val parts = videoId.split(':')
        val number = episode?.episode ?: parts.lastOrNull()?.toIntOrNull()?.takeIf { parts.size >= 3 } ?: return null
        val season = episode?.season ?: parts.getOrNull(parts.size - 2)?.toIntOrNull()?.takeIf { videoId.startsWith("tt") } ?: 1
        val ref = EpisodeRef(season, number, episode?.title ?: episode?.name, videoId.takeIf { it.startsWith("kitsu:") }, episode?.absoluteEpisode)
        return RoomMedia(metaId, named, ref, meta?.poster, source)
    }

    /**
     * The player opened [media]. In a room without another host this device hosts it, and everyone is
     * invited (PC use-room-invite.ts). A guest's own detour stays their own.
     */
    fun started(media: RoomMedia, meta: Meta?) {
        client.playingKey = media.key
        if (_incoming.value?.invite?.mediaKey == media.key) _incoming.value = null
        val snap = client.snapshot.value
        if (!snap.inRoom || snap.hostId != null && snap.hostId != client.clientId) return
        if (accepted?.let { it.invite.mediaKey == media.key && System.currentTimeMillis() - it.at < INVITED_MS } == true) return
        client.claimHost(true)
        client.invite(
            PlayInvite(
                media.id, media.episode != null, media.title, meta?.releaseInfo, media.posterUrl, meta?.background, meta?.logo,
                media.episode, _settings.value.options.guestsPick, media.source,
            ),
        )
    }

    /** The player closed. A host's room is told, so that nobody waits for a picture that won't come. */
    fun stopped() {
        client.playingKey = null
        val snap = client.snapshot.value
        if (!snap.inRoom || !client.isHost || snap.state?.mediaId == null) return
        client.publish(SyncState(null, updatedAt = System.currentTimeMillis(), updatedBy = client.clientId))
        client.hostLeaving()
        client.clearInvite()
    }

    // ---- The user's own relay on Cloudflare ----

    val canRedeploy: Boolean get() = store.account != null && store.token() != null

    private fun worker() = context.assets.open("together/worker.js").bufferedReader().use { it.readText() }

    suspend fun accounts(token: String): List<CloudflareAccount> = RelayDeploy(http, token).accounts()

    /** Puts the relay on [accountId], saves its address and uses it. */
    suspend fun deploy(token: String, accountId: String): String {
        val url = RelayDeploy(http, token).deploy(accountId, withContext(Dispatchers.IO) { worker() })
        withContext(Dispatchers.IO) { store.saveAccount(accountId, token) }
        update { it.copy(relayUrl = url, deployedUrl = url) }
        return url
    }

    /** The relay again with the token and account kept from the first time: how it gets a new version. */
    suspend fun redeploy(): String {
        val token = withContext(Dispatchers.IO) { store.token() }
        return deploy(checkNotNull(token), checkNotNull(store.account))
    }

    /** Takes the relay off the user's Cloudflare account and forgets the token. */
    suspend fun stopRelay() {
        val token = withContext(Dispatchers.IO) { store.token() }
        RelayDeploy(http, checkNotNull(token)).delete(checkNotNull(store.account))
        forgetDeployed()
    }

    fun forgetDeployed() {
        store.forgetAccount()
        update { it.copy(relayUrl = if (it.relayUrl == it.deployedUrl) "" else it.relayUrl, deployedUrl = "") }
    }
}

/** The show in [videos] an invite means: by the addon's own id, its season and number, or its number in the whole show. */
fun invitedEpisode(videos: List<Video>, episode: EpisodeRef): Video? =
    episode.kitsuStreamId?.let { id -> videos.firstOrNull { it.id == id } }
        ?: videos.firstOrNull { (it.season ?: 1) == episode.season && it.episode == episode.episode }
        ?: episode.absoluteNumber?.let { n -> videos.firstOrNull { it.absoluteEpisode == n } }
