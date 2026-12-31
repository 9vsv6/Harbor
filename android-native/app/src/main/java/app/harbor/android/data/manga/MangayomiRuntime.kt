package app.harbor.android.data.manga

import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.QuickJsSession
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Runs Mangayomi's JavaScript extensions with the same host script as Harbor PC (assets/manga/mangayomi.js).
 */
object MangayomiRuntime {
    private const val CALL_TIMEOUT_MS = 60_000L
    private const val MAX_BODY = 8L * 1024 * 1024

    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** What the extension's [method] answers to [args] (a JSON array), or throws what went wrong. */
    suspend fun call(source: InstalledMangayomiSource, method: String, args: String): JsonElement {
        val client = TachiyomiLoader.client ?: Net.client
        return QuickJsSession.run({ url, options, answer -> send(client, url, options, answer) }) {
            start(appContext, source.source, meta(source))
            call(method, args, CALL_TIMEOUT_MS)
        }
    }

    /** Loads the host scripts and an extension into this session. */
    internal fun QuickJsSession.start(context: Context, script: String, meta: String) {
        asset(context, "scripts/host.js")
        asset(context, "manga/mangayomi.js")
        // One script, as on PC: the extension's class is in scope only here.
        evaluate(
            script + "\n;__hyStart(typeof DefaultExtension !== 'undefined' ? DefaultExtension : typeof MangayomiExtension !== 'undefined' ? MangayomiExtension : null, $meta);",
            "extension.js",
        )
    }

    private fun send(client: OkHttpClient, url: String, options: JsonObject, answer: (String) -> Unit): () -> Unit {
        fun fail(message: String?) = answer(buildJsonObject { put("error", message ?: "Network error") }.toString())
        val request = try {
            build(url, options)
        } catch (e: Exception) {
            fail(e.message)
            return {}
        }
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = fail(e.message)

            override fun onResponse(call: Call, response: Response) {
                val text = try {
                    response.use(::read)
                } catch (e: Exception) {
                    return fail(e.message)
                }
                answer(text)
            }
        })
        return call::cancel
    }

    private fun read(response: Response): String {
        val source = response.body.source()
        source.request(MAX_BODY)
        val charset = response.body.contentType()?.charset() ?: Charsets.UTF_8
        val body = source.buffer.readString(minOf(source.buffer.size, MAX_BODY), charset)
        return buildJsonObject {
            put("status", response.code)
            put("ok", response.isSuccessful)
            put("url", response.request.url.toString())
            putJsonObject("headers") { for ((k, v) in response.headers) put(k.lowercase(), v) }
            put("body", body)
        }.toString()
    }

    internal fun build(url: String, opts: JsonObject): Request {
        val method = opts["method"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "GET"
        val builder = Request.Builder().url(url)
        (opts["headers"] as? JsonObject)?.forEach { (name, value) ->
            // OkHttp asks for gzip and unpacks it only when the script doesn't name an encoding.
            if (name.equals("accept-encoding", ignoreCase = true)) return@forEach
            (value as? JsonPrimitive)?.contentOrNull?.let { builder.header(name, it) }
        }
        val body = opts["body"]?.jsonPrimitive?.contentOrNull
        if (method == "GET" || method == "HEAD") return builder.method(method, null).build()
        val request = builder.method(method, body.orEmpty().toByteArray().toRequestBody(null)).build()
        return if (body == null || request.header("Content-Type") != null) request
        else request.newBuilder().header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8").build()
    }

    private fun meta(source: InstalledMangayomiSource): String = buildJsonObject {
        put("id", source.id)
        put("name", source.name)
        put("lang", source.lang)
        put("baseUrl", ExtensionNet.moved(source.baseUrl))
        put("apiUrl", source.apiUrl)
        put("iconUrl", source.iconUrl)
        put("version", source.version)
        put("isNsfw", source.isNsfw)
        put("pageSize", MangayomiJsProvider.PAGE)
        put("settings", source.settings)
        put("userAgent", ExtensionNet.userAgent.value)
    }.toString()
}
