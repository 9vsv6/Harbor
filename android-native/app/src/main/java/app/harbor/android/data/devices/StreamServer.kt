package app.harbor.android.data.devices

import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.TimeUnit

/** A Stremio streaming server on another machine (PC remote-server-section.tsx and lib/stremio-server.ts). */
object StreamServer {
    data class Result(val ok: Boolean, val message: String)

    private const val PROBE_MS = 1_500L
    private val client by lazy { Net.client.newBuilder().callTimeout(PROBE_MS, TimeUnit.MILLISECONDS).build() }

    /** "192.168.1.50:11470" becomes "http://192.168.1.50:11470". */
    fun normalize(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.isEmpty() || Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) trimmed else "http://$trimmed"
    }

    fun valid(raw: String): Boolean {
        val address = raw.trim()
        if (address.isEmpty() || address.any { it.isWhitespace() } || address.startsWith("/")) return false
        if (Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE).containsMatchIn(address) && !Regex("^https?://[^/]", RegexOption.IGNORE_CASE).containsMatchIn(address)) return false
        val uri = runCatching { java.net.URI(normalize(address)) }.getOrNull() ?: return false
        return !uri.host.isNullOrEmpty() && uri.userInfo == null
    }

    /** The name shown for it: its host and port. */
    fun host(url: String): String = runCatching { java.net.URI(url).authority }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "Stremio"

    suspend fun probe(url: String): Boolean = test(url).ok

    suspend fun test(url: String): Result = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        try {
            client.newCall(okhttp3.Request.Builder().url("$url/settings").build()).execute().use { response ->
                val answer = if (!response.isSuccessful) null else response.peekBody(256 * 1024).string()
                val version = answer?.let { runCatching { (Net.json.parseToJsonElement(it) as? JsonObject)?.get("values") as? JsonObject }.getOrNull() }?.text("serverVersion")
                if (version == null) Result(false, "The server answered with status ${response.code}. Is that a streaming server?")
                else Result(true, "The server responded in ${((System.nanoTime() - started) / 1_000_000).coerceAtLeast(1)} ms.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result(false, "Could not reach the server within 1.5 seconds. Check the address and that the server machine is online.")
        }
    }
}
