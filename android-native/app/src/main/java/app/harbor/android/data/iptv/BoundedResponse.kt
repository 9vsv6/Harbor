// Mirrors PC src/lib/iptv/bounded-response.ts with streaming gzip support.
package app.harbor.android.data.iptv

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.roundToLong

internal class BoundedTimeoutException(message: String) : IOException(message)

internal interface BoundedChunkSource {
    val contentLength: Long?
    suspend fun readChunk(): ByteArray?
    fun cancel()
}

internal object BoundedResponse {
    const val DEFAULT_MAX_BYTES: Long = 80L * 1024 * 1024
    const val EPG_MAX_BYTES: Long = 200L * 1024 * 1024
    const val DEFAULT_IDLE_MS: Long = 45_000L
    const val DEFAULT_TOTAL_MS: Long = 5L * 60_000L

    fun tooLargeMessage(maxBytes: Long): String =
        "Playlist response exceeds the ${(maxBytes.toDouble() / 1024.0 / 1024.0).roundToLong()} MB limit."

    private class ChunkBox(val bytes: ByteArray?)

    /**
     * Reads chunks from [openSource] enforcing [maxBytes], [idleMs], [totalMs], and coroutine cancellation.
     * Always cancels the underlying source on limit breach, timeout, or cancellation.
     */
    suspend fun readBoundedText(
        openSource: suspend () -> BoundedChunkSource,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        idleMs: Long = DEFAULT_IDLE_MS,
        totalMs: Long = DEFAULT_TOTAL_MS,
        sizeError: (Long) -> String = ::tooLargeMessage,
    ): String {
        currentCoroutineContext().ensureActive()
        var source: BoundedChunkSource? = null
        try {
            return withTimeout(totalMs) {
                val opened = withTimeoutOrNull(idleMs) { openSource() }
                    ?: throw BoundedTimeoutException("Playlist download stopped responding. Please retry.")
                source = opened
                val declared = opened.contentLength
                if (declared != null && declared > maxBytes) {
                    opened.cancel()
                    throw IOException(sizeError(maxBytes))
                }
                val buf = ByteArrayOutputStream()
                var bytes = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val boxed = withTimeoutOrNull(idleMs) { ChunkBox(opened.readChunk()) }
                        ?: run {
                            opened.cancel()
                            throw BoundedTimeoutException("Playlist download stopped responding. Please retry.")
                        }
                    val chunk = boxed.bytes ?: break
                    bytes += chunk.size
                    if (bytes > maxBytes) {
                        opened.cancel()
                        throw IOException(sizeError(maxBytes))
                    }
                    buf.write(chunk)
                }
                buf.toString(Charsets.UTF_8.name())
            }
        } catch (e: TimeoutCancellationException) {
            source?.cancel()
            throw BoundedTimeoutException("Playlist download took too long. Please retry.")
        } catch (e: CancellationException) {
            source?.cancel()
            throw e
        } catch (t: Throwable) {
            source?.cancel()
            throw t
        }
    }

    /**
     * Wraps [input] to enforce [maxBytes] and [totalMs] deadline on raw bytes read, and transparently
     * inflates gzip payloads (detected by magic bytes 0x1F 0x8B even without Content-Encoding).
     */
    fun wrapStream(
        input: InputStream,
        maxBytes: Long,
        totalMs: Long = DEFAULT_TOTAL_MS,
        sizeError: (Long) -> String = ::tooLargeMessage,
        onAbort: () -> Unit = {},
    ): InputStream {
        val limited = LimitedInputStream(input, maxBytes, System.currentTimeMillis() + totalMs, sizeError, onAbort)
        val pushback = PushbackInputStream(limited, 2)
        val b0 = pushback.read()
        if (b0 == -1) return pushback
        val b1 = pushback.read()
        if (b1 == -1) {
            pushback.unread(b0)
            return pushback
        }
        pushback.unread(b1)
        pushback.unread(b0)
        return if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(pushback) else pushback
    }

    suspend fun <T> fetchStream(
        url: String,
        userAgent: String,
        accept: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        idleMs: Long = DEFAULT_IDLE_MS,
        totalMs: Long = DEFAULT_TOTAL_MS,
        httpError: (Int, String) -> String = { code, msg -> "HTTP $code $msg" },
        sizeError: (Long) -> String = ::tooLargeMessage,
        block: (InputStream, () -> Unit) -> T,
    ): T = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val client = Net.client.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(idleMs, TimeUnit.MILLISECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", accept)
            .build()
        val call = client.newCall(req)
        val checkCancelled: () -> Unit = {
            if (call.isCanceled()) throw CancellationException("Request cancelled")
        }
        try {
            withTimeout(totalMs) {
                call.await { response: Response ->
                    if (!response.isSuccessful) {
                        throw IOException(httpError(response.code, response.message))
                    }
                    val body = response.body ?: throw IOException("Playlist server returned an empty body")
                    val declared = body.contentLength()
                    if (declared > maxBytes) {
                        throw IOException(sizeError(maxBytes))
                    }
                    val stream = wrapStream(
                        input = body.byteStream(),
                        maxBytes = maxBytes,
                        totalMs = totalMs,
                        sizeError = sizeError,
                        onAbort = { call.cancel() },
                    )
                    stream.use { block(it, checkCancelled) }
                }
            }
        } catch (e: TimeoutCancellationException) {
            call.cancel()
            throw BoundedTimeoutException("Playlist download took too long. Please retry.")
        } catch (e: CancellationException) {
            call.cancel()
            throw e
        }
    }

    private class LimitedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long,
        private val deadlineMs: Long,
        private val sizeError: (Long) -> String,
        private val onAbort: () -> Unit,
    ) : InputStream() {
        private var readBytes = 0L

        private fun checkLimits(added: Int) {
            if (added > 0) {
                readBytes += added
                if (readBytes > maxBytes) {
                    onAbort()
                    throw IOException(sizeError(maxBytes))
                }
            }
            if (System.currentTimeMillis() > deadlineMs) {
                onAbort()
                throw BoundedTimeoutException("Playlist download took too long. Please retry.")
            }
        }

        override fun read(): Int {
            checkLimits(0)
            val b = delegate.read()
            if (b != -1) checkLimits(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            checkLimits(0)
            val n = delegate.read(b, off, len)
            if (n > 0) checkLimits(n)
            return n
        }

        override fun close() {
            delegate.close()
        }
    }
}
