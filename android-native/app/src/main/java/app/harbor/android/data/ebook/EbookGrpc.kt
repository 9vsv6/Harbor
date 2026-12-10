package app.harbor.android.data.ebook

import android.util.Base64
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * Mirrors PC src/lib/manga/plugins/host-http.ts runPluginGrpc + parseGrpcFrames.
 * Implements binary gRPC (HTTP/2 + trailers) and gRPC-Web (0x80 trailer frame) directly over
 * OkHttp's native HTTP/2 transport with private-network DNS checks and 8 MB response cap.
 */
object EbookGrpc {
    private const val MAX_BYTES = 8 * 1024 * 1024

    suspend fun call(url: String, requestBase64: String, options: JsonObject = JsonObject(emptyMap())): JsonObject = withContext(Dispatchers.IO) {
        EbookExtensions.safeUrl(url)
        val rawPayload = Base64.decode(requestBase64, Base64.DEFAULT)
        require(rawPayload.size <= MAX_BYTES) { "gRPC request exceeds 8 MB" }
        val frame = ByteArray(rawPayload.size + 5)
        frame[0] = 0 // uncompressed
        ByteBuffer.wrap(frame, 1, 4).order(ByteOrder.BIG_ENDIAN).putInt(rawPayload.size)
        System.arraycopy(rawPayload, 0, frame, 5, rawPayload.size)

        val mode = if (options.str("mode") == "grpc-web") "grpc-web" else "grpc"
        val contentType = if (mode == "grpc-web") "application/grpc-web+proto" else "application/grpc"
        val timeoutMs = (options.str("timeoutMs").toLongOrNull() ?: 20_000L).coerceIn(1_000L, 120_000L)

        val client = Net.client.newBuilder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .dns { host ->
                InetAddress.getAllByName(host).toList().also { addresses ->
                    require(addresses.isNotEmpty() && addresses.none { EbookExtensions.isPrivateAddress(it) }) {
                        "Extension gRPC cannot access private network addresses"
                    }
                }
            }
            .build()

        val reqBuilder = Request.Builder()
            .url(url)
            .post(frame.toRequestBody(contentType.toMediaType()))
            .header("Content-Type", contentType)
            .header("Accept", contentType)
            .header("grpc-accept-encoding", "identity")
            .header("grpc-timeout", "${timeoutMs}m")

        if (mode == "grpc") reqBuilder.header("TE", "trailers")
        else reqBuilder.header("x-grpc-web", "1")

        (options["headers"] as? JsonObject)?.forEach { (key, value) ->
            val low = key.lowercase()
            if (low !in setOf("host", "content-length", "connection", "accept-encoding") && !low.startsWith("x-harbor")) {
                reqBuilder.header(key, value.jsonPrimitive.content)
            }
        }

        client.newCall(reqBuilder.build()).await { response ->
            val bytes = response.body?.byteStream()?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val count = input.read(buf)
                    if (count < 0) break
                    require(out.size() + count <= MAX_BYTES) { "gRPC response exceeds 8 MB" }
                    out.write(buf, 0, count)
                }
                out.toByteArray()
            } ?: ByteArray(0)

            val parsed = parseFrames(bytes)
            val responseHeaders = mutableMapOf<String, String>()
            response.headers.names().forEach { name ->
                responseHeaders[name.lowercase()] = response.header(name).orEmpty()
            }
            val http2Trailers = runCatching { response.trailers() }.getOrNull()
            val trailers = parsed.second.toMutableMap()
            http2Trailers?.names()?.forEach { name ->
                trailers[name.lowercase()] = http2Trailers[name].orEmpty()
            }

            val statusRaw = trailers["grpc-status"] ?: responseHeaders["grpc-status"]
            val grpcStatus = statusRaw?.toIntOrNull()
            val encodedMsg = trailers["grpc-message"] ?: responseHeaders["grpc-message"]
            val grpcMessage = encodedMsg?.let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
            val messages = parsed.first
            val ok = response.isSuccessful && (if (grpcStatus == null) messages.isNotEmpty() else grpcStatus == 0)

            buildJsonObject {
                put("status", response.code)
                put("ok", ok)
                put("headers", buildJsonObject { responseHeaders.forEach { (k, v) -> put(k, v) } })
                put("body", messages.firstOrNull().orEmpty())
                put("messages", buildJsonArray { messages.forEach { add(JsonPrimitive(it)) } })
                put("trailers", buildJsonObject { trailers.forEach { (k, v) -> put(k, v) } })
                if (grpcStatus != null) put("grpcStatus", grpcStatus)
                if (grpcMessage != null) put("grpcMessage", grpcMessage)
            }
        }
    }

    private fun parseFrames(bytes: ByteArray): Pair<List<String>, Map<String, String>> {
        val messages = mutableListOf<String>()
        val trailers = mutableMapOf<String, String>()
        var offset = 0
        while (offset < bytes.size) {
            require(offset + 5 <= bytes.size) { "Truncated gRPC frame header" }
            val flags = bytes[offset].toInt() and 0xFF
            val len = ByteBuffer.wrap(bytes, offset + 1, 4).order(ByteOrder.BIG_ENDIAN).int
            offset += 5
            require(len >= 0 && len <= bytes.size - offset) { "Truncated gRPC frame payload" }
            val payload = bytes.copyOfRange(offset, offset + len)
            offset += len
            if ((flags and 0x80) != 0) {
                require(flags == 0x80) { "Invalid gRPC trailer frame flags" }
                // gRPC-Web trailer frame
                val text = payload.toString(Charsets.UTF_8)
                for (line in text.split("\r\n", "\n")) {
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        trailers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }
            } else {
                require(flags <= 1) { "Invalid gRPC message frame flags" }
                require((flags and 1) == 0) { "Compressed gRPC responses are not supported" }
                messages.add(Base64.encodeToString(payload, Base64.NO_WRAP))
            }
        }
        return messages to trailers
    }
}
