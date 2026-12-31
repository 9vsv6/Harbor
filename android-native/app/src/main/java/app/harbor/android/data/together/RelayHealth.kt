package app.harbor.android.data.together

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** What a relay's /health says: whether it's there, and how new it is. */
sealed interface RelayHealth {
    data class Ok(val version: Int?, val tripMs: Long) : RelayHealth
    data class Http(val code: Int) : RelayHealth
    data object Unreachable : RelayHealth

    companion object {
        suspend fun check(http: OkHttpClient, relayUrl: String, now: () -> Long = System::currentTimeMillis): RelayHealth = try {
            val request = Request.Builder().url(Relay.httpBase(relayUrl) + "/health").header("Cache-Control", "no-cache").build()
            val call = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build().newCall(request)
            val started = now()
            runInterruptible(Dispatchers.IO) {
                call.execute().use { response ->
                    val body = response.peekBody(4096).string()
                    val answer = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                    when {
                        !response.isSuccessful -> Http(response.code)
                        // Any other site answers too; only a relay says ok.
                        answer?.flag("ok") != true -> Unreachable
                        else -> Ok(answer.int("version"), now() - started)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Unreachable
        }
    }
}
