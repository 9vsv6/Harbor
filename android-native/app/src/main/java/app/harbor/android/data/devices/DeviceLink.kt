package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

class DeviceError(message: String) : Exception(message)

/**
 * The encrypted channel between two paired devices (PC lib/devices/channel.ts). The pairing secret
 * authenticates both directions, and each socket gets fresh challenges from both ends, so captured
 * packets can't be replayed.
 */
class DeviceLink(
    val id: String,
    val name: String,
    /** Where the other device answers; empty when it connected here. */
    val host: String,
    secretHash: String,
    private val context: String,
    private val isHost: Boolean,
    private val scope: CoroutineScope,
    private val send: (JsonObject) -> Unit,
    private val handle: suspend (command: String, body: JsonElement?) -> JsonElement?,
    private val onClose: () -> Unit,
) {
    private val key = DeviceCrypto.unhex(secretHash)
    private val writing = Any()
    private val reading = Any()
    private val closing = Any()
    private var tx = 0L
    private var rx = 0L
    @Volatile var closed = false
        private set
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonElement?>>()

    private fun aad(host: Boolean, n: Long) = "harbor-device-v1/$context/${if (host) "host" else "client"}/$n"

    private fun write(frame: JsonObject) {
        try {
            synchronized(writing) {
                if (closed) return
                val n = ++tx
                val (iv, data) = DeviceCrypto.seal(key, frame.toString().toByteArray(), aad(isHost, n))
                send(buildJsonObject { put("sequence", n); put("iv", iv); put("data", data) })
            }
        } catch (_: Exception) {
            close()
        }
    }

    fun receive(packet: JsonObject) {
        val frame = try {
            synchronized(reading) {
                if (closed) return
                val n = (packet["sequence"] as? JsonPrimitive)?.longOrNull
                val iv = packet.text("iv")
                val data = packet.text("data")
                if (n != ++rx || iv == null || data == null || data.length > MAX_DATA) error("frame")
                Net.json.parseToJsonElement(String(DeviceCrypto.open(key, iv, data, aad(!isHost, n)))) as JsonObject
            }
        } catch (_: Exception) {
            return close()
        }
        val id = frame.text("id")?.takeIf { it.length <= 80 } ?: return close()
        val command = frame.text("command")
        if (command == null) {
            val waiting = pending.remove(id) ?: return
            val error = frame.text("error")
            if (error != null) waiting.completeExceptionally(DeviceError(error)) else waiting.complete(frame["body"])
            return
        }
        scope.launch {
            val reply = runCatching { handle(command, frame["body"]) }
            write(
                buildJsonObject {
                    put("id", id)
                    val failure = reply.exceptionOrNull()
                    // Only this app's own short codes leave the device, never the text of an exception.
                    if (failure != null) put("error", (failure as? DeviceError)?.message ?: "failed")
                    else reply.getOrNull()?.let { put("body", it) }
                },
            )
        }
    }

    suspend fun request(command: String, body: JsonElement? = null, timeoutMs: Long = 6_000): JsonElement? {
        val id = DeviceCrypto.randomHex(12)
        val waiting = CompletableDeferred<JsonElement?>()
        pending[id] = waiting
        try {
            if (closed) throw DeviceError("offline")
            write(buildJsonObject { put("id", id); put("command", command); body?.let { put("body", it) } })
            return withTimeout(timeoutMs) { waiting.await() }
        } finally {
            pending.remove(id)
        }
    }

    fun close() {
        synchronized(closing) {
            if (closed) return
            closed = true
        }
        pending.values.forEach { it.completeExceptionally(DeviceError("offline")) }
        pending.clear()
        onClose()
    }

    companion object {
        const val MAX_DATA = 2_200_000
    }
}
