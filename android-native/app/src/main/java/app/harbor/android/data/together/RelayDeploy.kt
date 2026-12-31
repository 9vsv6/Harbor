package app.harbor.android.data.together

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

data class CloudflareAccount(val id: String, val name: String)

/** What Cloudflare answered instead of doing it. The token is never part of the message. */
class CloudflareError(val code: Int, message: String, private val http: Int = 0) : IOException(message) {
    /** The token isn't valid, or isn't allowed to do this. */
    val refused: Boolean get() = http == 401 || http == 403 || code in setOf(6003, 9106, 9109, 10000) || message.orEmpty().startsWith("No access")
}

/**
 * Puts Harbor's relay on the user's own Cloudflare account and takes it off again, with their API
 * token (PC src-tauri/src/cf_relay.rs). The worker is the official app's own, bundled as is.
 */
class RelayDeploy(
    http: OkHttpClient,
    private val token: String,
    private val api: String = "https://api.cloudflare.com/client/v4",
    private val backoffs: List<Long> = listOf(1500, 2500, 4000, 6000, 8000, 10_000),
) {
    // No redirects: the token goes to Cloudflare's own address and nowhere else.
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun accounts(): List<CloudflareAccount> = call("GET", "/accounts?per_page=50").list("result").mapNotNull { raw ->
        val o = raw as? JsonObject ?: return@mapNotNull null
        CloudflareAccount(o.text("id") ?: return@mapNotNull null, o.text("name").orEmpty())
    }

    /** Uploads the relay (again, if it's already there) and returns its wss:// address. */
    suspend fun deploy(accountId: String, worker: String): String {
        val subdomain = try {
            (call("GET", "/accounts/$accountId/workers/subdomain")["result"] as? JsonObject)?.text("subdomain")
        } catch (e: CloudflareError) { if (e.code == NO_SUBDOMAIN || e.code == 404) null else throw e }
        if (subdomain.isNullOrEmpty()) throw NoSubdomain()
        upload(accountId, worker, isNew = !exists(accountId))
        call("POST", "/accounts/$accountId/workers/scripts/$SCRIPT/subdomain", """{"enabled":true}""".toRequestBody(JSON))
        return "wss://$SCRIPT.$subdomain.workers.dev"
    }

    suspend fun delete(accountId: String) {
        try { call("DELETE", "/accounts/$accountId/workers/scripts/$SCRIPT?force=true") } catch (e: CloudflareError) {
            if (e.code != 404 && e.code != NO_SCRIPT) throw e
        }
    }

    private suspend fun exists(accountId: String): Boolean =
        call("GET", "/accounts/$accountId/workers/scripts").list("result").any { (it as? JsonObject)?.text("id") == SCRIPT }

    private suspend fun upload(accountId: String, worker: String, isNew: Boolean) {
        var migrate = isNew
        var switched = false
        var wait = 0
        while (true) {
            try {
                call("PUT", "/accounts/$accountId/workers/scripts/$SCRIPT", bundle(worker, migrate))
                return
            } catch (e: CloudflareError) {
                val text = e.message.orEmpty()
                // The rooms' class exists already (or not yet), whatever the script list said.
                val otherWay = e.code == 10074 || "already depend" in text || "missing_migration" in text
                when {
                    otherWay && !switched -> { switched = true; migrate = !migrate }
                    // Just deleted: Cloudflare frees the rooms' namespace a little later.
                    (e.code == 10065 || "already in use" in text) && wait < backoffs.size -> delay(backoffs[wait++])
                    else -> throw e
                }
            }
        }
    }

    private fun bundle(worker: String, migrate: Boolean): RequestBody {
        val metadata = buildJsonObject {
            put("main_module", "worker.js")
            put("compatibility_date", "2026-05-01")
            put("bindings", buildJsonArray { add(buildJsonObject { put("type", "durable_object_namespace"); put("name", "ROOM"); put("class_name", "Room") }) })
            if (migrate) putJsonObject("migrations") { put("tag", "v1"); putJsonArray("new_sqlite_classes") { add("Room") } }
        }
        fun part(disposition: String, body: RequestBody) = MultipartBody.Part.create(Headers.headersOf("Content-Disposition", disposition), body)
        return MultipartBody.Builder().setType(MultipartBody.FORM)
            .addPart(part("form-data; name=\"metadata\"", metadata.toString().toByteArray().toRequestBody("application/json".toMediaType())))
            .addPart(part("form-data; name=\"worker.js\"; filename=\"worker.js\"", worker.toByteArray().toRequestBody("application/javascript+module".toMediaType())))
            .build()
    }

    private suspend fun call(method: String, path: String, body: RequestBody? = null): JsonObject {
        val request = Request.Builder().url(api + path).header("Authorization", "Bearer $token").method(method, body).build()
        val (code, text) = try {
            runInterruptible(Dispatchers.IO) { http.newCall(request).execute().use { it.code to it.body.string() } }
        } catch (cancelled: CancellationException) { throw cancelled }
        val answer = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        if (code in 200..299 && answer?.flag("success") != false) return answer ?: JsonObject(emptyMap())
        val error = answer?.list("errors")?.firstOrNull() as? JsonObject
        throw CloudflareError(error?.int("code") ?: code, error?.text("message") ?: "HTTP $code", code)
    }

    /** The account never opened Workers, so it has no workers.dev address to put the relay on. */
    class NoSubdomain : IOException("No workers.dev subdomain")

    companion object {
        const val SCRIPT = "harbor-together-relay"
        private const val NO_SUBDOMAIN = 10063
        private const val NO_SCRIPT = 10007
        private val JSON = "application/json".toMediaType()

        /** A token goes in a header: anything but plain characters there would crash or be refused. */
        fun cleanToken(input: String): String = input.trim().removePrefix("Bearer ").trim()
        fun validToken(token: String): Boolean = token.length in 20..200 && token.all { it in '!'..'~' }
    }
}
