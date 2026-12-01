package app.harbor.android.data

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.FileOutputStream
import java.io.IOException
import java.net.Proxy
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
internal data class DownloadCheckpoint(val resource: String, val validator: String?, val total: Long)

internal class DownloadFailure(val reason: String, val refresh: Boolean = false, val retry: Boolean = false) : IOException(reason)

internal class DownloadTransfer {
    private var call: Call? = null
    private var refreshing: Job? = null
    @Volatile var cancelled = false
        private set

    @Synchronized
    fun cancel() {
        cancelled = true
        call?.cancel()
        refreshing?.cancel()
    }

    suspend fun <T> refresh(action: suspend () -> T?): T? = coroutineScope {
        val task = async(start = CoroutineStart.LAZY) { action() }
        synchronized(this@DownloadTransfer) {
            if (cancelled) task.cancel() else refreshing = task
        }
        try {
            task.await()
        } catch (_: CancellationException) {
            coroutineContext.ensureActive()
            null
        } finally {
            synchronized(this@DownloadTransfer) { refreshing = null }
        }
    }

    @Synchronized
    private fun connect(request: Request): Call {
        if (cancelled) throw IOException("Download cancelled")
        return (if (request.url.isHttps) client else lanClient).newCall(request).also { call = it }
    }

    /** Runs on IO. The caller owns the destination and checks it is still current on each file change. */
    fun fetch(
        url: String,
        headers: Map<String, String>,
        checkpoint: () -> Pair<DownloadCheckpoint?, Long>,
        open: (DownloadCheckpoint, Boolean) -> FileOutputStream,
        available: (Boolean) -> Long,
        progress: (Long, Long) -> Unit,
        publish: (Long) -> Unit,
    ) {
        val origin = DownloadPolicy.url(url) ?: throw DownloadFailure("Source requires HTTPS")
        var restart = false
        var segments = 0
        while (true) {
            val (previous, length) = checkpoint()
            var current = origin
            var redirects = 0
            while (true) {
                val resource = fingerprint(current)
                val offset = if (restart) 0 else DownloadPolicy.resumeOffset(previous, resource, length)
                val request = Request.Builder().url(current).apply {
                    header("User-Agent", Net.USER_AGENT)
                    DownloadPolicy.headers(origin, current, headers).forEach { (name, value) -> header(name, value) }
                    header("Accept-Encoding", "identity")
                    if (offset > 0) {
                        header("Range", "bytes=$offset-")
                        header("If-Range", checkNotNull(previous?.validator))
                    }
                }.build()
                val result = connect(request).execute().use { response ->
                    when (val code = response.code) {
                        301, 302, 303, 307, 308 -> {
                            if (++redirects > 8) throw DownloadFailure("Too many redirects")
                            current = response.header("Location")?.let(current::resolve)
                                ?.let { DownloadPolicy.url(it.toString(), current) }
                                ?: throw DownloadFailure("Unsafe download redirect")
                            Step.Redirect
                        }
                        401, 403, 404, 410 -> throw DownloadFailure("Source link expired or unavailable (HTTP $code)", refresh = true)
                        408, 425, 429, in 500..599 -> throw DownloadFailure("Source temporarily unavailable (HTTP $code)", retry = true)
                        416 -> if (offset > 0) Step.Restart else throw DownloadFailure("Source rejected the download range")
                        200, 206 -> read(response, resource, if (offset > 0) previous else null, offset, open, available, progress, publish)
                        else -> throw DownloadFailure("Source rejected the download (HTTP $code)")
                    }
                }
                when (result) {
                    Step.Finished -> return
                    Step.Redirect -> continue
                    Step.Restart -> restart = true
                    Step.More -> {
                        if (++segments >= 64) throw DownloadFailure("Too many partial responses from this source", retry = true)
                        restart = false
                    }
                }
                break
            }
        }
    }

    private fun read(
        response: Response,
        resource: String,
        previous: DownloadCheckpoint?,
        offset: Long,
        open: (DownloadCheckpoint, Boolean) -> FileOutputStream,
        available: (Boolean) -> Long,
        progress: (Long, Long) -> Unit,
        publish: (Long) -> Unit,
    ): Step {
        val contentEncoding = response.header("Content-Encoding")
        if (!DownloadPolicy.mediaType(response.header("Content-Type")) ||
            contentEncoding != null && !contentEncoding.equals("identity", ignoreCase = true)) {
            throw DownloadFailure("Source did not return a video file")
        }
        val body = response.body ?: throw DownloadFailure("Source returned an empty response")
        val length = body.contentLength()
        val validator = DownloadPolicy.validator(response.header("ETag"), response.header("Last-Modified"), response.header("Date"))
        val segment = if (response.code == 206) {
            if (previous == null) throw DownloadFailure("Source returned an unsolicited partial file")
            if (response.header("ETag") != null && previous.validator?.startsWith('"') == true &&
                response.header("ETag") != previous.validator ||
                response.header("Last-Modified") != null && previous.validator?.startsWith('"') == false &&
                response.header("Last-Modified") != previous.validator) return Step.Restart
            DownloadPolicy.segment(response.header("Content-Range"), offset, previous.total, length) ?: return Step.Restart
        } else null
        val start = segment?.start ?: 0L
        val end = segment?.let { it.end + 1 } ?: length
        val total = segment?.total ?: length
        val framed = length >= 0 || response.header("Transfer-Encoding").equals("chunked", ignoreCase = true) ||
            response.protocol !in setOf(Protocol.HTTP_1_0, Protocol.HTTP_1_1)
        if (!framed) throw DownloadFailure("Source did not provide a verifiable download length")
        if (total == 0L || total > DownloadPolicy.MAX_BYTES) throw DownloadFailure("Video size is unsupported")
        val budget = (available(start == 0L) - DownloadPolicy.DISK_RESERVE).coerceAtLeast(0)
        if (budget == 0L || total >= 0 && total - start > budget) throw DownloadFailure("Not enough storage")
        val buffer = ByteArray(64 * 1024)
        val input = body.source()
        if (start == 0L) {
            input.request(64L)
            val prefix = input.peek().readUtf8(minOf(64L, input.buffer.size)).trimStart('\uFEFF', ' ', '\r', '\n', '\t').lowercase()
            if (prefix.startsWith("#extm3u") || prefix.startsWith("<!doctype html") ||
                prefix.startsWith("<html") || prefix.startsWith("<mpd") || prefix.startsWith("<?xml")) {
                throw DownloadFailure("Source did not return a video file")
            }
        }
        var written = start
        val state = if (segment != null) checkNotNull(previous) else DownloadCheckpoint(resource, validator, total)
        val output = disk { open(state, segment != null) }
        try {
            progress(start, total)
            var notified = SystemClock.elapsedRealtime()
            while (true) {
                if (cancelled || Thread.currentThread().isInterrupted) throw IOException("Download cancelled")
                val count = input.read(buffer)
                if (count < 0) break
                written += count
                if (written > DownloadPolicy.MAX_BYTES || end >= 0 && written > end) {
                    throw DownloadFailure("Source exceeded the expected video size")
                }
                if (written - start > budget) throw DownloadFailure("Not enough storage")
                disk { output.write(buffer, 0, count) }
                val now = SystemClock.elapsedRealtime()
                if (now - notified >= 2_000) {
                    progress(written, total)
                    notified = now
                }
            }
            if (!DownloadPolicy.complete(written, end, framed)) throw IOException("Incomplete video response")
            disk { output.fd.sync() }
        } finally {
            disk { output.close() }
        }
        if (total >= 0 && written < total) return Step.More
        disk { publish(written) }
        return Step.Finished
    }

    private inline fun <T> disk(action: () -> T): T = try {
        action()
    } catch (error: DownloadFailure) {
        throw error
    } catch (_: IOException) {
        throw DownloadFailure("Couldn't write the download. Check available storage")
    }

    private enum class Step { Redirect, Restart, More, Finished }

    private companion object {
        val client by lazy {
            Net.client.newBuilder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).callTimeout(24, TimeUnit.HOURS).build()
        }

        val lanClient by lazy {
            client.newBuilder().proxy(Proxy.NO_PROXY).dns { host ->
                Dns.SYSTEM.lookup(host).filter(DownloadPolicy::lanAddress).ifEmpty {
                    throw UnknownHostException("LAN download resolved outside the local network")
                }
            }.build()
        }

        fun fingerprint(url: HttpUrl): String =
            MessageDigest.getInstance("SHA-256").digest(url.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
