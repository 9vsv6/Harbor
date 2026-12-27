package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal object DeviceSockets {
    /** Straight to the device: no proxy, no private DNS, and nothing cached. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    }

    fun open(host: String, port: Int, listener: WebSocketListener): WebSocket =
        client.newWebSocket(Request.Builder().url("ws://$host:$port${LanSocketServer.PATH}").build(), listener)

    fun parse(text: String): JsonObject? = runCatching { Net.json.parseToJsonElement(text) as? JsonObject }.getOrNull()
}

internal fun identityJson(self: DeviceIdentity) = buildJsonObject {
    put("id", self.id); put("name", self.name); put("platform", self.platform); put("version", self.version)
}

internal fun readIdentity(raw: JsonObject?): DeviceIdentity? {
    val id = raw?.text("id")?.trim()?.take(128)?.ifEmpty { null } ?: return null
    return DeviceIdentity(id, AccountDevices.label(raw.text("name"), 80), AccountDevices.label(raw.text("platform"), 24), AccountDevices.label(raw.text("version"), 32))
}

/** The side that types the code another Harbor shows (PC lib/lan-trust.ts LanPairSession). Throws [DeviceError] with its short reason. */
class PairSession(private val self: DeviceIdentity, private val host: String, private val expectedId: String, private val port: Int = LanDevices.PORT, private val external: Boolean = false) {
    private val hello = CompletableDeferred<JsonObject>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    private var socket: WebSocket? = null
    private var secret: String? = null
    @Volatile private var dead = false

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send("""{"t":"hello","client":"harbor-remote","proto":1}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = DeviceSockets.parse(text) ?: return
            when (frame.text("t")) {
                "hello" -> hello.complete(frame)
                "ack" -> frame.text("id")?.let(waiting::remove)?.complete(frame)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); end("gone") }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end("gone")
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = end(if (hello.isCompleted) "gone" else "unreachable")
    }

    private fun end(reason: String) {
        dead = true
        hello.completeExceptionally(DeviceError(reason))
        waiting.values.forEach { it.completeExceptionally(DeviceError(reason)) }
        waiting.clear()
    }

    fun close() {
        end("gone")
        socket?.cancel()
        socket = null
    }

    private suspend fun ask(frame: JsonObject, millis: Long): JsonObject {
        val id = "p" + DeviceCrypto.randomHex(8)
        val answer = CompletableDeferred<JsonObject>()
        waiting[id] = answer
        if (dead || socket?.send(JsonObject(frame + ("id" to JsonPrimitive(id))).toString()) != true) throw DeviceError("gone")
        val reply = within(millis) { answer.await() }
        if ((reply["ok"] as? JsonPrimitive)?.booleanOrNull != true) throw DeviceError(reply.text("code") ?: "refused")
        return reply
    }

    private suspend fun <T> within(millis: Long, block: suspend () -> T): T = try {
        withTimeout(millis) { block() }
    } catch (_: TimeoutCancellationException) {
        throw DeviceError("no-response")
    }

    /** Asks the other device to show a code. */
    suspend fun open() {
        socket = DeviceSockets.open(host, port, listener)
        val greeting = within(6_000) { hello.await() }
        if (greeting.text("trust").isNullOrEmpty()) throw DeviceError("too-old")
        val own = DeviceCrypto.newPair()
        val reply = ask(
            buildJsonObject { put("t", "pair"); put("proto", 1); put("step", "begin"); if (external) put("streamingOnly", true); put("peer", identityJson(self)); put("pub", own.publicKey) },
            6_000,
        )
        // An older Harbor would pair fully, which is more than was asked for.
        if (external && (reply["streamingOnly"] as? JsonPrimitive)?.booleanOrNull != true) throw DeviceError("refused")
        secret = DeviceCrypto.agree(own.privateKey, reply.text("pub"), DeviceCrypto.PAIR_CODE)
    }

    suspend fun submit(typed: String, now: Long): PairedDevice {
        val code = DeviceCrypto.normalizeCode(typed)
        if (code.isEmpty()) throw DeviceError("badCode")
        val shared = secret
        val proposed = if (shared != null) DeviceCrypto.codeToken(shared, code) else DeviceCrypto.randomHex(24)
        val reply = ask(
            buildJsonObject {
                put("t", "pair"); put("proto", 1); put("step", "code"); put("peer", identityJson(self))
                if (shared != null) put("proof", DeviceCrypto.codeProof(shared, code))
                else { put("code", code); put("token", proposed) }
            },
            8_000,
        )
        val peer = readIdentity(reply["peer"] as? JsonObject)
        if (if (expectedId.isEmpty()) peer == null else peer != null && peer.id != expectedId) throw DeviceError("mismatch")
        val adopted = (reply["adopted"] as? JsonPrimitive)?.booleanOrNull == true
        val token = reply.text("token")?.ifEmpty { null } ?: proposed.takeIf { adopted }
        if (!DeviceCrypto.validToken(token)) throw DeviceError("refused")
        val greeting = hello.await()
        return PairedDevice(
            peerId = expectedId.ifEmpty { peer!!.id }, token = token!!, name = peer?.name.orEmpty(), platform = peer?.platform.orEmpty(),
            version = peer?.version.orEmpty(), host = host, pairedAt = now, proofs = DeviceCrypto.validChallenge(greeting.text("challenge")), streamingOnly = external,
        )
    }

    companion object {
        /** PC's words for each reason. */
        fun explain(reason: String?): String = when (reason) {
            "badCode" -> "That code did not match. Check it and try again."
            "expired" -> "That code has expired. Start again for a new one."
            "alreadyPaired" -> "That Harbor already trusts this device. Forget it there, then pair again."
            "busy" -> "That Harbor is already pairing with something else. Try again in a few minutes."
            "gone" -> "The connection to that Harbor was lost. Keep both awake and on the same network."
            "no-response" -> "That Harbor did not answer."
            "unreachable" -> "Could not reach that Harbor. Check the address and that both are on the same network."
            "too-old" -> "Update Harbor on the other device first."
            "mismatch" -> "A different Harbor answered. Scan again before pairing."
            "off" -> "Pairing is switched off on that Harbor."
            else -> "That Harbor refused to pair."
        }
    }
}
