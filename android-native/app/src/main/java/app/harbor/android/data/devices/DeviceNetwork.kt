package app.harbor.android.data.devices

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import app.harbor.android.HarborActivity
import app.harbor.android.MainActivity
import app.harbor.android.data.Accounts
import app.harbor.android.data.profilesync.ProfileSyncManager
import app.harbor.android.data.profilesync.SectionAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What a connected device said it lets this one do. */
data class DeviceAbilities(
    /** Its remote can be used. */
    val remote: Boolean = false,
    /** Opens its P2P engine; it ends with the connection. */
    val ticket: String? = null,
    /** Adjusts video for this device. */
    val processor: Boolean = false,
    /** Lets this device change its settings. */
    val manage: Boolean = false,
    /** Its processor can switch between the file's audio tracks. */
    val audioTracks: Boolean = false,
    /** Its processor takes a buffer size. */
    val bufferSize: Boolean = false,
)

data class DeviceConnection(val link: DeviceLink, val abilities: DeviceAbilities)

sealed interface P2pEngine {
    data object Local : P2pEngine
    data class Device(val url: String) : P2pEngine
    data class Away(val name: String) : P2pEngine
    /** A Stremio streaming server; without [only] this device takes over when it can't be reached. */
    data class Server(val url: String, val only: Boolean) : P2pEngine
}

/** One card of the Your Devices page (PC lib/devices/device-cards.ts). */
data class DeviceCard(
    /** Empty for this device. */
    val id: String,
    val name: String,
    val platform: String,
    val connected: Boolean = false,
    /** The other device forgot this one. */
    val unpaired: Boolean = false,
    val remote: Boolean = false,
    val showP2p: Boolean = false,
    val p2p: Boolean = false,
    /** Paired, but this device was told not to connect by itself. */
    val canConnect: Boolean = false,
    /** This device opens the connection, so it works with "Connect with other devices" off. */
    val dials: Boolean = false,
    /** When the Harbor account paired it, unless it was paired by hand. */
    val syncedAt: Long? = null,
    /** An external streaming server: no remote, no settings. */
    val external: Boolean = false,
    val showProcessing: Boolean = false,
    val processing: Boolean = false,
    /** Its settings can be changed from here. */
    val manage: Boolean = false,
)

/**
 * Your Devices: pairs this app with the other Harbors of the account or the network and keeps an
 * encrypted connection to each while the app is open (PC lib/devices/network.ts).
 */
class DeviceNetwork private constructor(
    private val app: Application,
    private val scope: CoroutineScope,
    private val accounts: Accounts,
    private val sync: ProfileSyncManager,
    version: String,
    /** False until the accounts kept on this device are loaded. */
    private val ready: StateFlow<Boolean>,
) {
    private val prefs = app.getSharedPreferences("harbor-devices", Context.MODE_PRIVATE)
    val self = DeviceIdentity(
        id = prefs.getString("id", null) ?: DeviceCrypto.randomHex(16).also { prefs.edit().putString("id", it).commit() },
        name = AccountDevices.label(android.os.Build.MODEL, 80).ifEmpty { "Harbor" },
        platform = "android",
        version = version,
    )
    private val key: DeviceCrypto.Pair by lazy {
        val saved = prefs.getString("key", null)?.decodeBase64()?.toByteArray()
        val public = prefs.getString("pub", null)
        if (saved != null && DeviceCrypto.isPublicKey(public)) DeviceCrypto.Pair(saved, public!!)
        else DeviceCrypto.newPair().also {
            prefs.edit().putString("key", it.privateKey.toByteString().base64()).putString("pub", it.publicKey).commit()
        }
    }
    private val book = DeviceBook({ prefs.getString("records", null) }, { prefs.edit().putString("records", it).commit() })
    val records: StateFlow<DeviceRecords> = book.records

    private val lan = LanDevices(app)
    private val _links = MutableStateFlow<List<DeviceConnection>>(emptyList())
    val links: StateFlow<List<DeviceConnection>> = _links.asStateFlow()
    /** Devices that answered that they do not know this one any more. */
    private val refused = MutableStateFlow<Set<String>>(emptySet())
    private val _pairedByAccount = MutableSharedFlow<List<String>>(extraBufferCapacity = 4)
    /** Names of devices the account just paired, since nobody typed a code for them. */
    val pairedByAccount: SharedFlow<List<String>> = _pairedByAccount
    private val _serverBusy = MutableStateFlow(false)
    /** Another app on this device holds Harbor's port, so others can't reach this one. */
    val serverBusy: StateFlow<Boolean> = _serverBusy.asStateFlow()

    val pairing = HostPairing { peer, token, at ->
        book.update { it.trust(TrustedDevice(peer.id, DeviceCrypto.sha256(token), peer.name, peer.platform, peer.version, at)) }
        contentChanged()
    }

    // ---- This device's page ----

    /** What this device's own card shows; the others only know Android. */
    private val shape = when {
        app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK) -> "tv"
        app.resources.configuration.smallestScreenWidthDp >= 600 -> "tablet"
        else -> self.platform
    }

    val cards = combine(records, links, refused) { records, links, refused -> cards(self.copy(platform = shape), records, links.map { Triple(it.link.id, it.link.host, it.abilities) }, refused) }

    fun setOptions(change: (DeviceOptions) -> DeviceOptions) {
        val before = book.now.options
        val after = book.update { it.copy(options = change(it.options).settled()) }.options
        if (before.syncPairings != after.syncPairings) { contentChanged(); refreshAccount() }
        if (before.remote != after.remote || before.manage != after.manage) scope.launch { links.value.forEach { ping(it.link) } }
        reconnect()
    }

    /** PC setDeviceRole: the last device chosen comes first. */
    fun useForP2p(id: String, on: Boolean) = if (id in book.now.options.processingPeers) Unit else setOptions { it.copy(p2pPeers = if (on) listOf(id) + (it.p2pPeers - id) else it.p2pPeers - id) }

    fun useForProcessing(id: String, on: Boolean) = setOptions {
        val peers = if (on) listOf(id) + (it.processingPeers - id) else it.processingPeers - id
        it.copy(processingPeers = peers, process = peers.isNotEmpty())
    }

    /** The connected computer that adjusts video now, first choice first. */
    fun processor(): DeviceConnection? = book.now.options.let { options ->
        if (!options.process) null
        else options.processingPeers.firstNotNullOfOrNull { id -> links.value.firstOrNull { it.link.id == id && it.link.host.isNotEmpty() && it.abilities.processor } }
    }

    /** Whether [address], given by [device]'s own P2P engine, may still be opened by it. */
    fun canProcess(device: DeviceConnection, address: String): Boolean {
        val path = runCatching { java.net.URI(address).path }.getOrNull().orEmpty()
        return !path.startsWith("/paired-engine/") || device.abilities.ticket?.let { path.startsWith("/paired-engine/$it/") } == true
    }

    val prefersTouchpad: Boolean get() = prefs.getBoolean("touchpad", false)
    fun rememberTouchpad(on: Boolean) = prefs.edit().putBoolean("touchpad", on).apply()

    /** The connection that may change the other device's settings. */
    fun manager(id: String): DeviceLink? = links.value.firstOrNull { it.link.id == id && it.link.host.isNotEmpty() && it.abilities.manage }?.link

    fun connect(id: String) {
        book.update { it.connectTo(listOf(id)) }
        reconnect()
    }

    fun forget(id: String, everywhere: Boolean) {
        book.update { it.forget(id, everywhere, System.currentTimeMillis()) }
        links.value.filter { it.link.id == id }.forEach { it.link.close() }
        reconnect()
        contentChanged()
    }

    suspend fun nearby(): List<NearbyDevice> = withContext(Dispatchers.IO) {
        val found = lan.find(self.id)
        reconnectMoved(found)
        val known = book.now
        found.filter { known.paired(it.id) == null }
    }

    fun pairWith(host: String, id: String, external: Boolean = false) = PairSession(self, host, id, external = external)

    fun paired(device: PairedDevice) {
        links.value.filter { it.link.id == device.peerId }.forEach { it.link.close() }
        book.update { it.remember(device).connectTo(listOf(device.peerId)) }
        refused.update { it - device.peerId }
        contentChanged()
        reconnect()
    }

    /** Another Harbor for Android; the PC app takes "openSearch" but does nothing with it. */
    fun opensSearch(id: String): Boolean = book.now.let { it.paired(id)?.platform ?: it.trusted(id)?.platform } == self.platform

    fun link(id: String): DeviceLink? = links.value.firstOrNull { it.link.id == id && it.abilities.remote }?.link

    /** Sends a remote command; false when that device didn't take it. */
    suspend fun command(id: String, action: String, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): Boolean {
        val target = link(id) ?: return false
        return attempt { target.request("remote", buildJsonObject { put("action", action); build() }) } != null
    }

    suspend fun nowPlaying(id: String): RemoteNow? = link(id)?.let { target -> attempt { RemoteNow.read(target.request("remote", JsonNull, 4_000)) } }

    /** Which P2P engine plays a torrent (PC selectEngine and stremio-server.ts). */
    fun engine(localAllowed: Boolean): P2pEngine = engine(
        book.now, links.value.mapNotNull { (link, can) -> can.ticket?.takeIf { link.host.isNotEmpty() }?.let { link.id to "http://${link.host}:${LanDevices.PORT}/paired-engine/$it" } }.toMap(), localAllowed,
    )

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // ---- The Harbor account ----

    private var knownAccount: String? = null
    private var knownItems = JsonObject(emptyMap())
    private var checkedIn = 0L
    private val applying = Mutex()

    private fun account(): String? = accounts.harbor.value?.user?.id?.ifEmpty { null }

    private fun sharing() = sync.enabled.value && book.now.options.syncPairings && account() != null

    /** The account's devices as last synced, so another account never starts from a stale list. */
    @Synchronized
    private fun accountItems(): JsonObject {
        val account = account()
        if (knownAccount != account) {
            knownAccount = account
            knownItems = AccountDevices.items(sync.accountBase("devices"))
            checkedIn = 0
        }
        return knownItems
    }

    @Synchronized
    private fun readSection(): JsonElement? {
        val now = System.currentTimeMillis()
        val known = accountItems()
        val others = AccountDevices.current(known, now) - self.id
        val own = if (sharing()) AccountDevices.own(self, key.publicKey, book.now, known, checkedIn, now).also { checkedIn = it.at } else null
        if (own == null && known.isEmpty()) return null
        return AccountDevices.document(if (own == null) others else others + (self.id to AccountDevices.encode(own)))
    }

    private val section = SectionAdapter(
        read = { readSection() },
        write = { _, value ->
            if ((value as? JsonObject)?.get("items") !is JsonObject) false
            else {
                synchronized(this) { knownAccount = account(); knownItems = AccountDevices.items(value) }
                refreshAccount()
                true
            }
        },
        merge = { local, incoming, _ -> AccountDevices.merge(self.id, local, incoming, System.currentTimeMillis()) },
    )

    private fun contentChanged() = sync.markSectionDirty("devices")

    /** Re-applies after sign-in, sign-out or a change of the switches. Runs one at a time. */
    private fun refreshAccount() {
        scope.launch(Dispatchers.IO) {
            applying.withLock {
                val known = accountItems()
                var names = emptyList<String>()
                val on = sharing()
                book.update { records ->
                    if (!on) AccountDevices.withoutAccount(records)
                    else AccountDevices.apply(self.id, records, known, System.currentTimeMillis()) { id, pub -> DeviceCrypto.accountToken(key.privateKey, self.id, id, pub) }
                        .also { names = it.pairedNames }.records
                }
                if (names.isNotEmpty()) _pairedByAccount.tryEmit(names)
            }
            closeStrangers()
            reconnect()
        }
    }

    // ---- Connections ----

    private class Outgoing(val token: String, val address: String) {
        @Volatile var socket: WebSocket? = null
        @Volatile var link: DeviceLink? = null
    }

    private val outgoing = ConcurrentHashMap<String, Outgoing>()
    private val incoming = ConcurrentHashMap<Int, DeviceLink>()
    private val challenges = ConcurrentHashMap<Int, String>()
    private val open = MutableStateFlow(false)
    /** TV setup answers on the same port while its page is open. */
    private val portLent = MutableStateFlow(false)

    fun lendPort(on: Boolean) {
        portLent.value = on
        // The setup page binds right after this returns.
        if (on) server.stop()
    }

    private fun closeStrangers() {
        val now = book.now
        links.value.forEach { (link) -> if (now.paired(link.id) == null && now.trusted(link.id) == null) link.close() }
    }

    private fun link(
        id: String, name: String, host: String, hash: String, context: String,
        send: (JsonObject) -> Unit, cleanup: () -> Unit, proven: () -> Unit = {},
    ): DeviceLink {
        lateinit var link: DeviceLink
        fun valid(): Boolean = book.now.let { now ->
            if (host.isNotEmpty()) now.paired(id)?.let { DeviceCrypto.sha256(it.token) == hash } == true && id in now.options.peers
            else now.trusted(id)?.tokenHash == hash
        }
        link = DeviceLink(
            id, name, host, hash, context, isHost = host.isEmpty(), scope = scope, send = send,
            handle = { command, body ->
                if (link.closed || !valid()) throw DeviceError("denied")
                // A streaming server only answers this device; it can ask for nothing here.
                if (command != "ping" && book.now.paired(id)?.streamingOnly == true && host.isNotEmpty()) throw DeviceError("denied")
                when (command) {
                    "ping" -> buildJsonObject {
                        put("remote", book.now.options.remote)
                        put("manage", book.now.options.manage && DeviceSettings.host != null)
                        for (other in listOf("processor", "audioTracks", "mse", "bufferSize")) put(other, false)
                    }
                    "preferences" -> if (book.now.options.manage) DeviceSettings.read() else throw DeviceError("denied")
                    "set" -> if (book.now.options.manage) DeviceSettings.set(body) else throw DeviceError("denied")
                    "remote" -> if (book.now.options.remote) RemoteControl.handle(body) else throw DeviceError("denied")
                    else -> throw DeviceError("denied")
                }
            },
            onClose = {
                _links.update { all -> all.filterNot { it.link === link } }
                cleanup()
            },
        )
        scope.launch {
            while (!link.closed) {
                if (!valid() || !ping(link)) { link.close(); break }
                proven()
                delay(PING_MS)
            }
        }
        return link
    }

    private suspend fun ping(link: DeviceLink): Boolean {
        // Naming the video it is adjusting keeps it running there.
        val busy = JsonArray(VideoProcessing.sessions(link).map(::JsonPrimitive))
        val reply = attempt { link.request("ping", busy) } as? JsonObject ?: return false
        // Discovery is a hint. A changed address is kept only after an authenticated answer from it.
        if (link.host.isNotEmpty()) book.update { records ->
            val paired = records.paired(link.id)
            if (paired == null || paired.host == link.host) records else records.copy(paired = records.paired.map { if (it.peerId == link.id) it.copy(host = link.host) else it })
        }
        fun can(name: String) = (reply[name] as? JsonPrimitive)?.booleanOrNull == true
        val external = link.host.isNotEmpty() && book.now.paired(link.id)?.streamingOnly == true
        val abilities = DeviceAbilities(
            remote = !external && can("remote"), manage = !external && can("manage"),
            processor = can("processor"), audioTracks = can("audioTracks"), bufferSize = can("bufferSize"),
            ticket = reply.text("ticket")?.takeIf { link.host.isNotEmpty() && DeviceCrypto.validChallenge(it) },
        )
        _links.update { all ->
            when {
                link.closed -> all.filterNot { it.link === link }
                all.any { it.link === link } -> all.map { if (it.link === link && it.abilities != abilities) DeviceConnection(link, abilities) else it }
                else -> all + DeviceConnection(link, abilities)
            }
        }
        return true
    }

    private fun wire(vararg fields: Pair<String, JsonElement>) = JsonObject(linkedMapOf<String, JsonElement>("t" to JsonPrimitive("device")).apply { putAll(fields) }).toString()

    private fun dial(id: String, candidate: String? = null) {
        val peer = book.now.paired(id) ?: return
        val address = candidate ?: peer.host
        if (!LanDevices.lanAddress(address)) return
        val attempt = Outgoing(peer.token, address)
        if (outgoing.putIfAbsent(id, attempt) != null) return
        val mine = DeviceCrypto.randomHex(16)
        val hash = DeviceCrypto.sha256(peer.token)
        fun finish() {
            outgoing.remove(id, attempt)
            attempt.link?.close()
            attempt.socket?.cancel()
        }
        val timeout = scope.launch { delay(8_000); if (attempt.link == null) finish() }
        val listener: WebSocketListener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(wire("from" to JsonPrimitive(self.id), "to" to JsonPrimitive(id), "challenge" to JsonPrimitive(mine)))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > MAX_WIRE) return finish()
                val frame = DeviceSockets.parse(text) ?: return
                if (frame.text("t") != "ack" || (frame["device"] as? JsonPrimitive)?.intOrNull != 1) return
                val link = attempt.link
                if (link != null) {
                    (frame["packet"] as? JsonObject)?.let(link::receive)
                    return
                }
                if ((frame["unknown"] as? JsonPrimitive)?.booleanOrNull == true) {
                    // An address can pass to another device, which says nothing about the one looked for.
                    if ((frame["other"] as? JsonPrimitive)?.booleanOrNull != true) refused.update { it + id }
                    return finish()
                }
                val theirs = frame.text("challenge")?.takeIf(DeviceCrypto::validChallenge) ?: return
                timeout.cancel()
                refused.update { it - id }
                attempt.link = link(id, peer.name, address, hash, mine + theirs, { packet -> webSocket.send(wire("packet" to packet)) }, { finish() })
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); finish() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = finish()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = finish()
        }
        attempt.socket = runCatching { DeviceSockets.open(address, LanDevices.PORT, listener) }.getOrNull()
        if (attempt.socket == null) finish()
    }

    /** Tries a paired device where it was just seen, also while an older address is still being tried. */
    private fun dialAt(id: String, address: String) {
        val now = book.now
        if (!open.value || id !in now.options.peers || now.paired(id) == null) return
        outgoing[id]?.let { attempt ->
            if (attempt.link != null || attempt.address == address) return
            outgoing.remove(id, attempt)
            attempt.socket?.cancel()
        }
        dial(id, address)
    }

    /** A paired device that answers at another address than before is tried there. */
    private fun reconnectMoved(found: List<NearbyDevice>) {
        if (!open.value) return
        val now = book.now
        for (device in found) {
            val saved = now.paired(device.id) ?: continue
            if (saved.host != device.host) dialAt(device.id, device.host)
        }
    }

    private fun reconnect() {
        if (!open.value) return
        val now = book.now
        // Pairing again changes the token, and the other side refuses everything on the old connection.
        for ((id, attempt) in outgoing) if (id !in now.options.peers || now.paired(id)?.token != attempt.token) {
            outgoing.remove(id, attempt)
            attempt.link?.close()
            attempt.socket?.cancel()
        }
        now.options.peers.forEach { if (!outgoing.containsKey(it)) dial(it) }
    }

    // ---- Devices that connect here ----

    private val server: LanSocketServer = LanSocketServer(
        LanDevices.PORT,
        object : LanSocketServer.Listener {
            override fun onOpen(client: Int) = greet(client)
            override fun onText(client: Int, text: String) = receive(client, text)
            override fun maxMessage(client: Int) = if (incoming.containsKey(client)) MAX_WIRE else 64 * 1024
            override fun onClose(client: Int) {
                challenges.remove(client)
                incoming.remove(client)?.close()
                pairing.release(client)
            }
        },
    )

    private fun reply(client: Int, frame: JsonObject) { server.send(client, frame.toString()) }

    private fun greet(client: Int) = reply(
        client,
        buildJsonObject {
            put("t", "hello"); put("proto", 1); put("server", "harbor-remote"); put("trust", "1")
            put("challenge", challenges.getOrPut(client) { DeviceCrypto.randomHex(16) })
        },
    )

    private fun receive(client: Int, text: String) {
        val frame = DeviceSockets.parse(text) ?: return
        when (frame.text("t")) {
            "hello" -> greet(client)
            "device" -> device(client, frame)
            "pair" -> pair(client, frame)
            "cmd" -> command(client, frame)
        }
    }

    private fun answerDevice(client: Int, vararg fields: Pair<String, JsonElement>) = reply(
        client,
        JsonObject(linkedMapOf<String, JsonElement>("t" to JsonPrimitive("ack"), "ok" to JsonPrimitive(true), "id" to JsonPrimitive("device"), "device" to JsonPrimitive(1)).apply { putAll(fields) }),
    )

    private fun device(client: Int, frame: JsonObject) {
        (frame["packet"] as? JsonObject)?.let { incoming[client]?.receive(it); return }
        val from = frame.text("from") ?: return
        val theirs = frame.text("challenge")?.takeIf(DeviceCrypto::validChallenge) ?: return
        val peer = book.now.trusted(from)
        if (peer == null) {
            val other = frame.text("to")?.let { it != self.id } == true
            if (other) answerDevice(client, "unknown" to JsonPrimitive(true), "other" to JsonPrimitive(true))
            else answerDevice(client, "unknown" to JsonPrimitive(true))
            return
        }
        incoming.remove(client)?.close()
        val mine = DeviceCrypto.randomHex(16)
        answerDevice(client, "challenge" to JsonPrimitive(mine))
        var opened: DeviceLink? = null
        val link = link(
            peer.peerId, peer.name, "", peer.tokenHash, theirs + mine, { packet -> answerDevice(client, "packet" to packet) },
            cleanup = { opened?.let { if (incoming.remove(client, it)) server.close(client) } },
            // A computer offers its P2P engine and video processing only on a connection made to it.
            proven = { server.address(client)?.let { dialAt(peer.peerId, it) } },
        )
        opened = link
        incoming[client] = link
        if (link.closed && incoming.remove(client, link)) server.close(client)
    }

    private fun pair(client: Int, frame: JsonObject) {
        val id = frame.text("id")?.take(64) ?: return
        fun no(code: String) = reply(client, buildJsonObject { put("t", "ack"); put("id", id); put("ok", false); put("code", code) })
        when (frame.text("step")) {
            "begin" -> {
                // "External" devices only stream through a computer; there is nothing here for them to use.
                if ((frame["streamingOnly"] as? JsonPrimitive)?.booleanOrNull == true) return no("refused")
                when (val begun = pairing.begin(client, readIdentity(frame["peer"] as? JsonObject), frame.text("pub"))) {
                    is HostPairing.Begin.No -> no(begun.code)
                    is HostPairing.Begin.Ok -> reply(
                        client,
                        buildJsonObject {
                            put("t", "ack"); put("id", id); put("ok", true); put("expiresAt", begun.expiresAt); put("len", DeviceCrypto.CODE_LENGTH)
                            begun.publicKey?.let { put("pub", it) }
                        },
                    )
                }
            }
            "code" -> when (val done = pairing.submit(client, frame.text("code"), frame.text("token"), frame.text("proof"))) {
                is HostPairing.Answer.No -> no(done.code)
                is HostPairing.Answer.Ok -> reply(
                    client,
                    buildJsonObject {
                        put("t", "ack"); put("id", id); put("ok", true)
                        if (done.token == null) put("adopted", true) else put("token", done.token)
                        put("peer", identityJson(self))
                    },
                )
            }
            else -> no("refused")
        }
    }

    /** "Play on" from a paired Harbor (PC lib/remote/play-on-route.ts): one proven title, nothing else. */
    private fun command(client: Int, frame: JsonObject) {
        val command = frame["command"] as? JsonObject ?: return
        val action = command.text("action")
        if (action == "ping") return reply(client, buildJsonObject { put("t", "pong"); put("at", System.currentTimeMillis()) })
        val id = frame.text("id")?.ifEmpty { null } ?: return
        if (action !in setOf("playMeta", "queueMeta", "setConfig", "setTheme")) return
        fun ack(code: String?) = reply(client, buildJsonObject { put("t", "ack"); put("id", id.take(64)); put("ok", code == null); code?.let { put("code", it) } })
        // Each challenge is good for one command.
        val challenge = challenges.remove(client)
        val peer = command.text("fromInstance")?.let { book.now.trusted(it) }
        val proof = frame.text("proof")
        val token = frame.text("token")
        if (proof.isNullOrEmpty() && token.isNullOrEmpty()) return ack("not-paired")
        val proven = when {
            peer == null -> false
            !proof.isNullOrEmpty() -> challenge != null && DeviceCrypto.sameSecret(proof, DeviceCrypto.playOnProof(peer.tokenHash, challenge, id, command.toString()))
            // Only releases without proofs send a token, and those never pair through the account.
            else -> !peer.synced && DeviceCrypto.sameSecret(DeviceCrypto.sha256(token!!), peer.tokenHash)
        }
        if (!proven) return ack("untrusted")
        if (!book.now.options.remote || action != "playMeta") return ack("refused")
        scope.launch { ack(if (RemoteControl.playOn(command)) null else "refused") }
    }

    // ---- While the app is open ----

    private fun closeAll() {
        for ((id, attempt) in outgoing) {
            outgoing.remove(id, attempt)
            attempt.link?.close()
            attempt.socket?.cancel()
        }
        incoming.values.forEach { it.close() }
        links.value.forEach { it.link.close() }
    }

    private fun run() {
        sync.sections.registerSection("devices", section)
        val visible = AtomicInteger(0)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var leaving: Job? = null
            override fun onActivityStarted(activity: Activity) {
                visible.incrementAndGet()
                leaving?.cancel()
                open.value = true
            }

            override fun onActivityStopped(activity: Activity) {
                if (visible.decrementAndGet() > 0) return
                // A moment for switching apps; then nothing stays connected in the background.
                leaving = scope.launch {
                    delay(BACKGROUND_MS)
                    // A video may still play in the background, from another device's P2P engine.
                    while (RemoteControl.player != null) delay(BACKGROUND_MS)
                    open.value = false
                }
            }

            override fun onActivityResumed(activity: Activity) {
                front = java.lang.ref.WeakReference(activity)
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        RemoteControl.version = self.version
        RemoteControl.press = { code -> front?.get()?.let { press(it, code) } }
        RemoteControl.showPages = {
            front?.get()?.let { activity ->
                if (activity !is MainActivity) activity.startActivity(
                    android.content.Intent(activity, HarborActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
        // Others can find and reach this device only while that is switched on.
        scope.launch(Dispatchers.IO) {
            combine(open, portLent, records.map { it.options.connect }) { open, lent, connect -> open && connect && !lent }.distinctUntilChanged().collectLatest { on ->
                if (!on) {
                    lan.stopAnnouncing()
                    server.stop()
                    pairing.cancel()
                    _serverBusy.value = false
                    return@collectLatest
                }
                while (!server.start()) { _serverBusy.value = true; delay(10_000) }
                _serverBusy.value = false
                lan.announce(self, LanDevices.PORT)
            }
        }
        scope.launch(Dispatchers.IO) {
            open.collectLatest { on ->
                if (!on) return@collectLatest closeAll()
                var searches = 0
                var retryAt = 0L
                while (isActive) {
                    val now = book.now
                    val away = now.options.peers.any { now.paired(it) != null && outgoing[it]?.link == null }
                    val time = android.os.SystemClock.elapsedRealtime()
                    if (!away) searches = 0
                    else if (time >= retryAt) {
                        // Often at first, then rarely: looking around keeps the Wi-Fi radio awake.
                        retryAt = time + if (searches++ < 4) 30_000 else 180_000
                        reconnectMoved(lan.find(self.id))
                    }
                    reconnect()
                    delay(6_000)
                }
            }
        }
        scope.launch {
            // Before that nobody seems signed in, which would end the account's pairings.
            ready.first { it }
            launch { accounts.harbor.map { it?.user?.id }.distinctUntilChanged().collect { refreshAccount() } }
            launch { sync.enabled.collect { refreshAccount() } }
        }
        // An unanswered code goes away by itself.
        scope.launch { pairing.pending.collectLatest { it?.let { p -> delay((p.expiresAt - System.currentTimeMillis()).coerceAtLeast(0) + 50); pairing.current() } } }
    }

    @Volatile private var front: java.lang.ref.WeakReference<Activity>? = null

    private fun press(activity: Activity, code: Int) {
        if (activity.isFinishing) return
        val page = activity.window?.decorView ?: return
        // A dialog is a window of its own, and takes the keys while it's open.
        val dialog = if (android.os.Build.VERSION.SDK_INT < 29) null
        else android.view.inspector.WindowInspector.getGlobalWindowViews().lastOrNull { it !== page && it.isAttachedToWindow && it.hasWindowFocus() }
        if (code == android.view.KeyEvent.KEYCODE_BACK && dialog == null) {
            (activity as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
            return
        }
        val window = dialog ?: page
        // Nothing can be focused after a touch, so a remote's arrows would do nothing.
        if (window.isInTouchMode) window.requestFocusFromTouch()
        val at = android.os.SystemClock.uptimeMillis()
        for (action in intArrayOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
            val event = android.view.KeyEvent(
                at, at, action, code, 0, 0, android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                android.view.InputDevice.SOURCE_DPAD,
            )
            if (!window.isAttachedToWindow) return
            window.dispatchKeyEvent(event)
        }
    }

    companion object {
        private const val PING_MS = 12_000L
        private const val BACKGROUND_MS = 60_000L
        private const val MAX_WIRE = 2_300_000

        @Volatile var instance: DeviceNetwork? = null
            private set

        fun start(app: Application, scope: CoroutineScope, accounts: Accounts, sync: ProfileSyncManager, version: String, ready: StateFlow<Boolean>) {
            if (instance == null) instance = DeviceNetwork(app, scope, accounts, sync, version, ready).also { it.run() }
        }

        /** [engines] are the connected devices' addresses by id. */
        internal fun engine(records: DeviceRecords, engines: Map<String, String>, localAllowed: Boolean): P2pEngine {
            val options = records.options
            val processing = options.process && options.processingPeers.isNotEmpty()
            val order = (if (processing) options.processingPeers else options.p2pPeers).filter { it in options.peers }
            val server = options.serverUrl.takeIf { options.useServer && it.isNotEmpty() && !options.serverPinned }
            if (order.isEmpty() || (options.engine == "auto" && localAllowed && !processing)) return server?.let { P2pEngine.Server(it, options.serverOnly || !localAllowed) } ?: P2pEngine.Local
            order.firstNotNullOfOrNull(engines::get)?.let { return P2pEngine.Device(it) }
            // A device was picked for P2P: this one doesn't quietly take over while that one is away.
            return if (options.engine == "auto" && !processing) server?.let { P2pEngine.Server(it, options.serverOnly || !localAllowed) } ?: P2pEngine.Local else P2pEngine.Away(records.paired(order.first())?.name.orEmpty().ifEmpty { "Harbor" })
        }

        /** Everything the page lists, with this device first. [links] are id, host and what it allows. */
        internal fun cards(self: DeviceIdentity, records: DeviceRecords, links: List<Triple<String, String, DeviceAbilities>>, refused: Set<String>): List<DeviceCard> {
            val known = LinkedHashMap<String, Pair<String, String>>()
            for (device in records.trusted.sortedByDescending { it.pairedAt }) known[device.peerId] = device.name to device.platform
            for (device in records.paired.sortedByDescending { it.pairedAt }) known[device.peerId] = device.name to device.platform
            known.remove(self.id)
            return listOf(DeviceCard("", self.name, self.platform)) + known.map { (id, about) ->
                val paired = records.paired(id)
                val connects = paired != null && id in records.options.peers
                val p2p = id in records.options.p2pPeers
                val open = links.filter { it.first == id }
                val processing = id in records.options.processingPeers
                DeviceCard(
                    id = id, name = about.first.ifEmpty { "Harbor" }, platform = about.second,
                    connected = open.isNotEmpty(), unpaired = connects && id in refused, remote = open.any { it.third.remote },
                    external = paired?.streamingOnly == true, processing = processing,
                    showProcessing = connects && (processing || open.any { it.second.isNotEmpty() && it.third.processor }),
                    manage = open.any { it.second.isNotEmpty() && it.third.manage },
                    showP2p = connects && (p2p || open.any { it.second.isNotEmpty() && it.third.ticket != null }), p2p = p2p,
                    canConnect = paired != null && !connects, dials = connects,
                    syncedAt = (paired?.takeIf { it.synced }?.pairedAt) ?: records.trusted(id)?.takeIf { it.synced }?.pairedAt,
                )
            }
        }
    }
}
