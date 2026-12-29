package app.harbor.android.data.together

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.min
import kotlin.random.Random

enum class RoomConnection { Off, Connecting, Joined, Reconnecting, Failed }

/** Why a room couldn't be reached; the screen words it. */
enum class RoomFailure { DailyLimit, Refused, Http, Unreachable }

data class RoomSnapshot(
    val connection: RoomConnection = RoomConnection.Off,
    val relayUrl: String = "",
    val room: String? = null,
    val participants: List<Participant> = emptyList(),
    val hostId: String? = null,
    val hostAway: Boolean = false,
    /** Playback has begun for the room; until then everyone waits in the lobby. */
    val started: Boolean = false,
    val state: SyncState? = null,
    /** Who is loading: true while a guest's video isn't ready to play on. */
    val loading: Map<String, Boolean> = emptyMap(),
    val offsets: Map<String, Double> = emptyMap(),
    val relayVersion: Int? = null,
    val failure: RoomFailure? = null,
    /** The status the relay answered with, for [RoomFailure.Http]. */
    val failureCode: Int? = null,
) {
    val inRoom: Boolean get() = room != null
    val joined: Boolean get() = connection == RoomConnection.Joined
    fun name(id: String?): String? = participants.firstOrNull { it.id == id }?.name
}

sealed interface RoomEvent {
    data class State(val state: SyncState) : RoomEvent
    data class Command(val from: String, val command: RoomCommand) : RoomEvent
    data class Chat(val from: String, val name: String, val text: String, val at: Long) : RoomEvent
    data class Reaction(val from: String, val name: String, val emoji: String) : RoomEvent
    data class Invite(val from: String, val name: String, val invite: PlayInvite) : RoomEvent
    data class HostLeaving(val name: String) : RoomEvent
    data class Left(val name: String) : RoomEvent
}

/**
 * One connection to one room on a relay (PC src/lib/together/client.ts). Everything here runs on
 * [scope], which must run one thing at a time; the socket's own threads only hand messages over.
 */
class RoomClient(
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    val clientId: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _snapshot = MutableStateFlow(RoomSnapshot())
    val snapshot: StateFlow<RoomSnapshot> = _snapshot.asStateFlow()
    private val _events = MutableSharedFlow<RoomEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<RoomEvent> = _events.asSharedFlow()

    private var name = "Guest"
    private var originalName = name
    private var color: String? = null
    private var renames = 0

    private var socket: WebSocket? = null
    private var open = false
    private var generation = 0
    private var claimedHost = false
    private var lastInvite: PlayInvite? = null
    private var everJoined = false
    private var failStreak = 0
    private var attempt = 0
    private var pending = ArrayDeque<Pair<String, JsonObject>>()
    private var pendingCommand: Pair<RoomCommand, Long>? = null

    private var pingJob: Job? = null
    private var watchdog: Job? = null
    private var retryJob: Job? = null
    private var pingSentAt = 0L
    private var lastInboundAt = 0L
    /** Relay time minus this device's time; null until the relay has said its time. */
    private var clockOffset: Long? = null
    private var clockMeasured = false

    /** What plays here now: an invite for it must never pull the viewer out of the player. */
    var playingKey: String? = null
        set(value) {
            val changed = (field == null) != (value == null)
            field = value
            // While something plays the connection is checked more often.
            if (changed && pingJob != null) startPing()
        }

    val isHost: Boolean get() = _snapshot.value.hostId == clientId

    fun setProfile(name: String, color: String?) {
        val clean = name.trim().take(MAX_NAME).ifEmpty { "Guest" }
        if (clean == originalName && color == this.color) return
        this.name = clean
        originalName = clean
        renames = 0
        this.color = color
        if (_snapshot.value.joined) sendProfile()
    }

    fun join(relayUrl: String, room: String) {
        if (_snapshot.value.inRoom) leave()
        everJoined = false
        failStreak = 0
        attempt = 0
        claimedHost = false
        _snapshot.value = RoomSnapshot(RoomConnection.Connecting, relayUrl, room)
        connect()
    }

    fun leave() {
        if (open) sendNow(message("leave"))
        disconnect()
        pending.clear()
        pendingCommand = null
        lastInvite = null
        claimedHost = false
        name = originalName
        renames = 0
        _snapshot.value = RoomSnapshot()
    }

    fun retry() {
        if (!_snapshot.value.inRoom) return
        disconnect()
        failStreak = 0
        attempt = 0
        everJoined = false
        update { it.copy(connection = RoomConnection.Connecting, failure = null) }
        connect()
    }

    // ---- What the app sends ----

    fun publish(state: SyncState) {
        val offset = clockOffset
        // Relay time on the wire; without a known clock the times would mislead everyone.
        val wire = state.copy(sampledAt = offset?.let { o -> state.sampledAt?.plus(o) }, playAt = offset?.let { o -> state.playAt?.plus(o) })
        send(message("state") { put("state", wire.json()) })
        update { it.copy(state = state) }
    }

    fun command(command: RoomCommand) {
        if (!_snapshot.value.inRoom) return
        // Only the newest request matters, and only if the room is back soon.
        if (open) sendNow(message("cmd") { put("command", command.json()) }) else pendingCommand = command to now()
    }

    fun status(ready: Boolean, offset: Double?) {
        if (open) sendNow(message("status") { put("phase", if (ready) "ready" else "buffering"); offset?.let { put("offset", it) } })
    }

    fun react(emoji: String) { if (open && emoji in ROOM_REACTIONS) sendNow(message("react") { put("emoji", emoji) }) }

    fun chat(text: String) { text.trim().take(MAX_CHAT).takeIf { it.isNotEmpty() }?.let { t -> send(message("chat") { put("text", t) }) } }

    fun invite(invite: PlayInvite) {
        if (!_snapshot.value.inRoom) return
        lastInvite = invite
        send(message("invite") { put("invite", invite.json()) })
    }

    fun clearInvite() { lastInvite = null }
    fun ready(ready: Boolean) = send(message("ready") { put("ready", ready) })
    fun start() = send(message("start"))

    /** [fresh]: a new title, so the room waits in the lobby again. */
    fun claimHost(fresh: Boolean) {
        if (!_snapshot.value.inRoom) return
        claimedHost = true
        send(message("claim-host") { put("fresh", fresh) })
    }

    fun hostLeaving() { if (isHost) send(message("host-leaving")) }

    // ---- The connection ----

    private fun message(type: String, body: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put("t", type)
        put("room", _snapshot.value.room)
        put("clientId", clientId)
        body()
    }

    private fun sendNow(message: JsonObject) { socket?.send(message.toString()) }

    private fun send(message: JsonObject) {
        if (!_snapshot.value.inRoom) return
        if (open) return sendNow(message)
        val type = message.text("t").orEmpty()
        // The first messages of a new connection say these again by themselves.
        if (type in setOf("claim-host", "invite", "leave", "host-leaving")) return
        // Of the timeline and of being ready only the newest counts.
        if (type == "state" || type == "ready") pending.removeAll { it.first == type }
        pending.addLast(type to message)
        while (pending.size > 50) pending.removeFirst()
    }

    private fun sendProfile() = sendNow(message("profile") { put("name", name); put("avatar", JsonNull); put("color", color) })
    private fun sendInvite(invite: PlayInvite) = sendNow(message("invite") { put("invite", invite.json()) })

    private fun connect() {
        val snap = _snapshot.value
        val mine = ++generation
        val request = runCatching { Request.Builder().url(Relay.httpBase(snap.relayUrl) + "/r/" + snap.room).build() }.getOrNull()
        if (request == null) return update { it.copy(connection = RoomConnection.Failed, failure = RoomFailure.Unreachable) }
        fun here(block: () -> Unit) { scope.launch { if (mine == generation) block() } }
        watchdog = scope.launch { delay(CONNECT_TIMEOUT_MS); if (mine == generation && !_snapshot.value.joined) lost() }
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = here(::opened)
            override fun onMessage(webSocket: WebSocket, text: String) = here {
                lastInboundAt = now()
                val message = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                if (message != null) receive(message)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = here(::lost)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = here(::lost)
        })
    }

    private fun opened() {
        open = true
        lastInboundAt = now()
        // First: the relay ignores everything from someone who hasn't introduced themselves.
        sendNow(message("hello") { put("name", name); put("avatar", JsonNull); put("color", color) })
        ping()
        val queued = pending.toList()
        pending.clear()
        if (claimedHost) sendNow(message("claim-host") { put("fresh", false) })
        lastInvite?.let(::sendInvite)
        queued.forEach { sendNow(it.second) }
        pendingCommand?.let { (command, at) -> if (now() - at < COMMAND_KEEP_MS) command(command) }
        pendingCommand = null
        startPing()
    }

    /** Ends the current socket, if any; what it still says is ignored. */
    private fun disconnect() {
        generation++
        pingJob?.cancel(); pingJob = null
        watchdog?.cancel(); watchdog = null
        retryJob?.cancel(); retryJob = null
        val old = socket
        socket = null
        // close() lets a last "leave" go out; a socket still connecting has nothing to say.
        if (old != null && (!open || !old.close(1000, null))) old.cancel()
        open = false
        clockOffset = null
        clockMeasured = false
    }

    private fun lost() {
        disconnect()
        if (!_snapshot.value.inRoom) return
        failStreak++
        if (failStreak >= if (everJoined) FAIL_LIMIT_JOINED else FAIL_LIMIT) return fail()
        update { it.copy(connection = if (everJoined) RoomConnection.Reconnecting else RoomConnection.Connecting) }
        val wait = min(MAX_BACKOFF_MS, 1000L shl min(attempt++, 5))
        retryJob = scope.launch { delay(wait + (wait * 0.3 * Random.nextDouble()).toLong()); connect() }
    }

    private fun fail() {
        update { it.copy(connection = RoomConnection.Failed, failure = RoomFailure.Unreachable) }
        val mine = generation
        val url = _snapshot.value.relayUrl
        scope.launch {
            val health = RelayHealth.check(http, url, now)
            val failure = when (health) {
                is RelayHealth.Ok -> RoomFailure.Refused
                is RelayHealth.Http -> if (health.code == 429) RoomFailure.DailyLimit else RoomFailure.Http
                RelayHealth.Unreachable -> RoomFailure.Unreachable
            }
            if (mine == generation) update { it.copy(failure = failure, failureCode = (health as? RelayHealth.Http)?.code) }
        }
    }

    private fun startPing() {
        pingJob?.cancel()
        val every = if (playingKey != null) 5_000L else 25_000L
        val silence = if (playingKey != null) 12_000L else 40_000L
        pingJob = scope.launch {
            while (isActive) {
                delay(every)
                // Half-open connections stay "open" for minutes: silence is the only sign.
                if (now() - lastInboundAt > silence) { scope.launch { lost() }; return@launch }
                ping()
            }
        }
    }

    private fun ping() {
        pingSentAt = now()
        sendNow(message("ping"))
    }

    private fun update(change: (RoomSnapshot) -> RoomSnapshot) { _snapshot.value = change(_snapshot.value) }
    private fun emit(event: RoomEvent) { _events.tryEmit(event) }

    // ---- What the relay says ----

    private fun receive(m: JsonObject) {
        val snap = _snapshot.value
        when (m.text("t")) {
            "joined" -> joined(m)
            "pong" -> pong(m)
            "host" -> {
                val host = m.text("hostClientId")
                update { it.copy(hostId = host, hostAway = false) }
                if (host != null) claimedHost = host == clientId
            }
            "started" -> update { it.copy(started = m.flag("started") == true) }
            "state" -> {
                val state = SyncState.read(m["state"])?.let { onThisClock(it, m) } ?: return
                update { it.copy(state = state) }
                emit(RoomEvent.State(state))
            }
            "participant-joined" -> {
                val p = Participant.read(m["participant"]) ?: return
                val people = snap.participants.filter { it.id != p.id } + p
                if (p.id != clientId && p.name == name && clientId > p.id && renamed(people)) return
                update {
                    it.copy(participants = people, loading = it.loading - p.id, offsets = it.offsets - p.id, hostAway = it.hostAway && p.id != it.hostId)
                }
                if (p.id == clientId) return
                sendProfile()
                if (isHost) lastInvite?.let(::sendInvite)
            }
            "participant-left" -> {
                val id = m.text("clientId") ?: return
                (m.text("name") ?: snap.name(id))?.takeIf { id != clientId }?.let { emit(RoomEvent.Left(it)) }
                update { it.copy(participants = it.participants.filter { p -> p.id != id }, loading = it.loading - id, offsets = it.offsets - id) }
            }
            "participant-ready" -> person(m.text("clientId")) { it.copy(ready = m.flag("ready") == true) }
            "participant-profile" -> Participant.read(m["participant"])?.let { new -> person(new.id) { it.copy(name = new.name, avatar = new.avatar, color = new.color) } }
            "participant-away" -> {
                val id = m.text("clientId") ?: return
                person(id) { it.copy(away = true, ready = false) }
                if (id == snap.hostId) update { it.copy(hostAway = true) }
            }
            "host-away" -> if (m.text("clientId") == snap.hostId) update { it.copy(hostAway = true) }
            "participant-status" -> {
                val id = m.text("clientId") ?: return
                val phase = m.text("phase")?.takeIf { it == "ready" || it == "buffering" } ?: return
                val offset = m.number("offset")
                update { it.copy(loading = it.loading + (id to (phase == "buffering")), offsets = if (offset != null) it.offsets + (id to offset) else it.offsets - id) }
            }
            "cmd" -> RoomCommand.read(m["command"])?.let { emit(RoomEvent.Command(m.text("from") ?: return, it)) }
            "chat" -> emit(RoomEvent.Chat(m.text("from").orEmpty(), m.text("name").orEmpty(), m.text("text") ?: return, m.number("at")?.toLong() ?: now()))
            "reaction" -> if (m.text("from") != clientId && m.text("emoji") in ROOM_REACTIONS) emit(RoomEvent.Reaction(m.text("from").orEmpty(), m.text("name").orEmpty(), m.text("emoji")!!))
            "invite" -> {
                val from = m.text("from")?.takeIf { it != clientId } ?: return
                val invite = PlayInvite.read(m["invite"]) ?: return
                // Hosts repeat their invite whenever someone joins.
                if (invite.mediaKey != playingKey) emit(RoomEvent.Invite(from, m.text("name").orEmpty(), invite))
            }
            "host-leaving" -> if (m.text("from") != clientId) emit(RoomEvent.HostLeaving(m.text("name").orEmpty()))
        }
    }

    private fun joined(m: JsonObject) {
        val people = m.list("participants").mapNotNull(Participant::read)
        if (renamed(people)) return
        renames = 0
        everJoined = true
        failStreak = 0
        attempt = 0
        watchdog?.cancel()
        if (clockOffset == null) m.number("srvAt")?.let { clockOffset = it.toLong() - now() }
        val state = SyncState.read(m["state"])?.let { onThisClock(it, m) }
        val host = m.text("hostClientId")
        update {
            it.copy(
                connection = RoomConnection.Joined, participants = people, state = state, hostId = host,
                started = m.flag("started") == true, relayVersion = m.int("relayVersion"), hostAway = m.flag("hostAway") == true, failure = null,
                loading = (m["statuses"] as? JsonObject).orEmpty().mapValues { (_, v) -> v.toString().trim('"') == "buffering" },
                offsets = (m["offsets"] as? JsonObject)?.let { o -> o.keys.mapNotNull { k -> o.number(k)?.let { k to it } }.toMap() }.orEmpty(),
            )
        }
        if (host != null) claimedHost = host == clientId
        state ?: return
        emit(RoomEvent.State(state))
        val author = people.firstOrNull { it.id == state.updatedBy && it.id != clientId } ?: return
        if (state.mediaKey != playingKey) PlayInvite.of(state)?.let { emit(RoomEvent.Invite(author.id, author.name, it)) }
    }

    private fun person(id: String?, change: (Participant) -> Participant) =
        update { it.copy(participants = it.participants.map { p -> if (p.id == id) change(p) else p }) }

    /** Two people with one name can't be told apart: the newcomer becomes "Name (2)" and comes in again. */
    private fun renamed(people: List<Participant>): Boolean {
        val taken = people.filter { it.id != clientId }.map { it.name }.toSet()
        if (name !in taken || renames >= MAX_RENAMES) return false
        renames++
        name = (2..99).firstNotNullOf { n -> " ($n)".let { originalName.take(MAX_NAME - it.length) + it }.takeIf { it !in taken } }
        sendNow(message("leave"))
        disconnect()
        retryJob = scope.launch { delay(60); connect() }
        return true
    }

    private fun pong(m: JsonObject) {
        val server = m.number("srvAt")?.toLong() ?: return
        val trip = now() - pingSentAt
        if (pingSentAt == 0L || trip !in 0..10_000) return
        val sample = server - (pingSentAt + trip / 2)
        val old = clockOffset
        clockOffset = if (old == null || !clockMeasured) sample else (old * 0.7 + sample * 0.3).toLong()
        clockMeasured = true
    }

    /** Relay times become this device's: the two clocks can be minutes apart. */
    private fun onThisClock(state: SyncState, m: JsonObject): SyncState {
        val server = m.number("srvAt")?.toLong()
        val offset = clockOffset
        if (server == null || offset == null) return state.copy(updatedAt = now(), sampledAt = null, playAt = null)
        val updated = min(server, m.number("observedAt")?.toLong() ?: server) - offset
        return state.copy(
            updatedAt = updated,
            sampledAt = state.sampledAt?.minus(offset)?.takeIf { it in updated - 10_000..updated + 1000 },
            playAt = state.playAt?.minus(offset),
        )
    }

    companion object {
        const val MAX_NAME = 32
        const val MAX_CHAT = 500
        private const val MAX_RENAMES = 8
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val FAIL_LIMIT = 4
        private const val FAIL_LIMIT_JOINED = 12
        private const val COMMAND_KEEP_MS = 5_000L
    }
}
