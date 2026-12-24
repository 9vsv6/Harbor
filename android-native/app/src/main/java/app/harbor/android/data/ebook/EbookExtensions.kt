package app.harbor.android.data.ebook

import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest

data class EbookPluginUpdate(
    val pluginId: String,
    val name: String,
    val currentVersion: String,
    val newVersion: String,
    val repoUrl: String,
    val manifest: JsonObject,
)

data class PluginSettingField(
    val key: String,
    val type: String, // "header" | "info" | "toggle" | "select" | "text"
    val label: String,
    val description: String = "",
    val placeholder: String = "",
    val isPassword: Boolean = false,
    val defaultBool: Boolean = false,
    val defaultString: String = "",
    val options: List<Pair<String, String>> = emptyList(),
)

/**
 * Mirrors PC src/lib/ebook/extensions.ts, src/lib/manga/plugins/host-http.ts,
 * and src/lib/plugins/auto-check.ts.
 * Installs source code as a file; supports Cloudflare WebView challenge retry,
 * plugin settings schema/storage, and automatic 24h repository update checks.
 */
object EbookExtensions {
    const val AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    suspend fun safeUrl(value: String): String = withContext(Dispatchers.IO) {
        val uri = URI(value)
        require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Use a public HTTP or HTTPS URL"
        }
        val addresses = InetAddress.getAllByName(uri.host)
        require(addresses.isNotEmpty() && addresses.none { isPrivateAddress(it) }) {
            "Extension requests cannot access private network addresses"
        }
        value
    }

    internal fun isPrivateAddress(address: InetAddress): Boolean =
        address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress ||
            (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)

    suspend fun browse(url: String): List<JsonObject> {
        val result = request(url).jsonObject
        require(result.str("ok") == "true") { "Repository HTTP ${result.str("status")}" }
        val store = Net.json.parseToJsonElement(result.str("body"))
        if (store is JsonArray) return EbookScripts.manifests(store).ifEmpty { EbookScripts.novelStoreBeside(url, store)?.let { browse(it) }.orEmpty() }
        val body = store.jsonObject
        val ebookRepo = body.str("type") in setOf("ebook", "novel") || body.str("mediaType") in setOf("ebook", "novel")
        return (body["plugins"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter {
            (ebookRepo || it.str("type") in setOf("ebook", "novel") || it.str("mediaType") in setOf("ebook", "novel")) &&
                listOf("id", "name", "entry").all { key -> it.str(key).isNotBlank() }
        }
    }

    suspend fun install(context: Context, manifest: JsonObject, repository: String, existingSettings: JsonObject? = null): EbookSource {
        val entry = URI(repository).resolve(manifest.str("entry")).toString()
        val response = request(entry).jsonObject
        require(response.str("ok") == "true") { "Extension HTTP ${response.str("status")}" }
        val text = response.str("body")
        require(text.length <= 2 * 1024 * 1024) { "Extension is too large" }
        val hash = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, "ebooks/extensions").apply { mkdirs() }
            File(directory, "$hash.js").apply { writeText(text) }
        }
        val extra = mutableMapOf<String, JsonElement>(
            "sourceFile" to JsonPrimitive(file.absolutePath),
            "hash" to JsonPrimitive(hash),
        )
        if (existingSettings != null) extra["settings"] = existingSettings
        val config = JsonObject(manifest + extra)
        val source = EbookSource("plugin:${manifest.str("id")}", manifest.str("name"), "plugin", repository, config.toString())
        val meta = EbookPluginWorker.call(context, source, "meta", JsonArray(emptyList())).jsonObject
        val methods = meta.strings("methods")
        require(listOf("popular", "search", "detail", "chapters").all { it in methods } && ("content" in methods || "pageUrls" in methods)) {
            "Extension is missing required eBook methods"
        }
        val mergedMeta = if (meta["settings"] != null) {
            JsonObject(config + mapOf("settingsSchema" to meta["settings"]!!))
        } else config
        return source.copy(config = mergedMeta.toString())
    }

    // ---- Automatic repository-update lifecycle (PC src/lib/plugins/auto-check.ts) ----

    fun shouldAutoCheck(state: EbookState, settings: EbookReaderSettings): Boolean {
        if (!settings.autoCheckRepos) return false
        val repos = (state.repoUrls + state.sources.filter { it.kind == "plugin" }.map { it.location }).filter(String::isNotBlank).distinct()
        if (repos.isEmpty()) return false
        return System.currentTimeMillis() - state.lastRepoCheckAt >= AUTO_CHECK_INTERVAL_MS
    }

    suspend fun checkRepoUpdates(state: EbookState): List<EbookPluginUpdate> {
        val installed = state.sources.filter { it.kind == "plugin" }.associateBy { it.id.removePrefix("plugin:") }
        val repos = (state.repoUrls + installed.values.map { it.location }).filter(String::isNotBlank).distinct()
        val updates = mutableListOf<EbookPluginUpdate>()
        for (repoUrl in repos) {
            val manifests = try { browse(repoUrl) } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel } catch (_: Exception) { emptyList() }
            for (manifest in manifests) {
                val id = manifest.str("id")
                val current = installed[id] ?: continue
                val currentConfig = runCatching { Net.json.parseToJsonElement(current.config).jsonObject }.getOrNull()
                val currentVer = currentConfig?.str("version").orEmpty()
                val newVer = manifest.str("version")
                if (isNewerVersion(newVer, currentVer)) {
                    updates.add(EbookPluginUpdate(id, manifest.str("name").ifBlank { current.name }, currentVer.ifBlank { "0" }, newVer, repoUrl, manifest))
                }
            }
        }
        return updates
    }

    internal fun isNewerVersion(candidate: String, current: String): Boolean {
        fun parts(value: String) = value.removePrefix("v").substringBefore('+').split('-', limit = 2)
        val next = parts(candidate)
        val old = parts(current)
        val a = next[0].split('.').map { it.toIntOrNull() }
        val b = old[0].split('.').map { it.toIntOrNull() }
        if (a.any { it == null } || b.any { it == null }) return candidate.isNotBlank() && candidate != current
        for (index in 0 until maxOf(a.size, b.size)) {
            val compared = (a.getOrNull(index) ?: 0).compareTo(b.getOrNull(index) ?: 0)
            if (compared != 0) return compared > 0
        }
        if (next.size != old.size) return next.size == 1
        if (next.size == 1) return false
        val preA = next[1].split('.')
        val preB = old[1].split('.')
        for (index in 0 until minOf(preA.size, preB.size)) {
            val x = preA[index]
            val y = preB[index]
            val n = x.toIntOrNull()
            val m = y.toIntOrNull()
            val compared = when {
                n != null && m != null -> n.compareTo(m)
                n != null -> -1
                m != null -> 1
                else -> x.compareTo(y)
            }
            if (compared != 0) return compared > 0
        }
        return preA.size > preB.size
    }

    // ---- Plugin settings schema & persistence (PC plugin-settings-modal.tsx) ----

    fun readPluginSettings(source: EbookSource): Map<String, JsonPrimitive> {
        val cfg = runCatching { Net.json.parseToJsonElement(source.config).jsonObject }.getOrNull() ?: return emptyMap()
        val obj = cfg["settings"] as? JsonObject ?: return emptyMap()
        return obj.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it } }.toMap()
    }

    fun writePluginSettings(source: EbookSource, values: Map<String, JsonPrimitive>): EbookSource {
        val cfg = runCatching { Net.json.parseToJsonElement(source.config).jsonObject }.getOrElse { JsonObject(emptyMap()) }
        val next = JsonObject(cfg + mapOf("settings" to JsonObject(values)))
        return source.copy(config = next.toString())
    }

    suspend fun loadSettingsFields(context: Context, source: EbookSource): List<PluginSettingField> {
        val cfg = runCatching { Net.json.parseToJsonElement(source.config).jsonObject }.getOrNull()
        val schemaEl = (cfg?.get("settingsSchema") as? JsonArray) ?: try {
            EbookPluginWorker.call(context, source, "settings", JsonArray(emptyList())) as? JsonArray
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (failure: IllegalStateException) {
            if (!failure.message.orEmpty().startsWith("no method: settings")) throw failure
            null
        } ?: return emptyList()
        return schemaEl.mapNotNull { raw ->
            val obj = raw as? JsonObject ?: return@mapNotNull null
            val type = obj.str("type").ifBlank { "text" }
            val key = obj.str("key").ifBlank { obj.str("label") }
            val label = obj.str("label").ifBlank { key }
            val options = (obj["options"] as? JsonArray).orEmpty().mapNotNull { opt ->
                val o = opt as? JsonObject ?: return@mapNotNull null
                val v = o.str("value")
                val l = o.str("label").ifBlank { v }
                v to l
            }
            PluginSettingField(
                key = key,
                type = type,
                label = label,
                description = obj.str("description"),
                placeholder = obj.str("placeholder"),
                isPassword = obj.str("isPassword") == "true" || type == "password",
                defaultBool = obj.str("defaultValue") == "true",
                defaultString = obj.str("defaultValue"),
                options = options,
            )
        }
    }

    /** PC host-http.ts: bounded responses, redirect validation, and interactive Cloudflare WebView solve retry. */
    suspend fun request(url: String, options: JsonObject = JsonObject(emptyMap())): JsonElement {
        val first = executeRequest(url, options, allowCachedClearance = true)
        val isBinary = options.str("responseType") == "base64"
        if (isBinary) return first
        val status = first.str("status").toIntOrNull() ?: 0
        val headersMap = (first["headers"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
        val body = first.str("body")
        if (!EbookChallengeManager.isChallengeResponse(status, headersMap, body)) return first
        // Challenge detected: invalidate stale clearance, ask user to complete verification in WebView, retry once.
        EbookChallengeManager.invalidate(url)
        val solved = EbookChallengeManager.requestSolve(first.str("url").ifBlank { url }) ?: return first
        return executeRequest(url, options, allowCachedClearance = solved.cookie.isNotBlank())
    }

    private suspend fun executeRequest(url: String, options: JsonObject, allowCachedClearance: Boolean): JsonObject = withContext(Dispatchers.IO) {
        // Browsers escape the spaces and letters a script leaves in an address; so must Harbor.
        var current = EbookScripts.address(url)
        val original = URI(current)
        val largest = options.str("maxMb").toIntOrNull() ?: 8
        var method = options.str("method").ifBlank { "GET" }.uppercase()
        val timeout = (options.str("timeoutMs").toLongOrNull() ?: 20_000L).coerceIn(1_000L, 120_000L)
        val client = Net.client.newBuilder().callTimeout(timeout, java.util.concurrent.TimeUnit.MILLISECONDS).readTimeout(timeout, java.util.concurrent.TimeUnit.MILLISECONDS).followRedirects(false).followSslRedirects(false).dns { host ->
            InetAddress.getAllByName(host).toList().also { addresses ->
                require(addresses.isNotEmpty() && addresses.none { isPrivateAddress(it) }) {
                    "Extension requests cannot access private network addresses"
                }
            }
        }.build()
        repeat(6) {
            safeUrl(current)
            val clearance = if (allowCachedClearance) EbookChallengeManager.clearanceFor(current) else null
            val request = Request.Builder().url(current)
                .header("User-Agent", clearance?.userAgent?.takeIf(String::isNotBlank) ?: Net.USER_AGENT)
            if (clearance != null && clearance.cookie.isNotBlank()) {
                request.header("Cookie", clearance.cookie)
            }
            (options["headers"] as? JsonObject)?.forEach { (key, value) ->
                // OkHttp asks for gzip and unpacks it only when nothing here names an encoding.
                if (key.equals("accept-encoding", ignoreCase = true)) return@forEach
                if (URI(current).host == original.host || key.lowercase() !in setOf("authorization", "cookie", "referer")) {
                    request.header(key, value.jsonPrimitive.content)
                }
            }
            if (clearance != null) {
                val cookies = linkedMapOf<String, String>()
                for (part in (request.build().header("Cookie").orEmpty() + ";" + clearance.cookie).split(';')) {
                    val key = part.substringBefore('=').trim()
                    if (key.isNotBlank() && '=' in part) cookies[key] = part.substringAfter('=').trim()
                }
                request.header("Cookie", cookies.entries.joinToString("; ") { it.key + "=" + it.value })
                if (clearance.userAgent.isNotBlank()) request.header("User-Agent", clearance.userAgent)
            }
            val payload = options.str("body")
            if (method !in setOf("GET", "HEAD")) {
                val binary = options.str("bodyBase64")
                request.method(method, if (binary.isEmpty()) payload.toRequestBody(null) else android.util.Base64.decode(binary, android.util.Base64.DEFAULT).toRequestBody(null))
            } else request.method(method, null)
            val result = client.newCall(request.build()).await { response ->
                val data = response.body?.byteStream()?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= largest * 1024 * 1024) { "Extension response exceeds $largest MB" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: ByteArray(0)
                val responseBody = if (options.str("responseType") == "base64") {
                    android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP)
                } else data.toString(options.str("charset").takeIf(String::isNotBlank)?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8)
                buildJsonObject {
                    put("status", response.code)
                    put("ok", response.isSuccessful)
                    put("url", current)
                    put("location", response.header("Location"))
                    put("body", responseBody)
                    // Not text: a script that reads bytes needs them as they came.
                    if (options.str("bytes") == "true" && '\uFFFD' in responseBody) put("bytes", android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP))
                    put("headers", buildJsonObject {
                        response.headers.names().forEach { name -> put(name.lowercase(), response.header(name).orEmpty()) }
                    })
                }
            }
            val code = result.str("status").toIntOrNull() ?: 0
            val location = result.str("location")
            if (code in 300..399 && location.isNotBlank() && options.str("redirect") != "manual") {
                require(options.str("redirect") != "error") { "Extension request redirected" }
                if (code == 303 || (code in setOf(301, 302) && method == "POST")) method = "GET"
                current = URI(current).resolve(EbookScripts.address(location)).toString()
            } else return@withContext result
        }
        error("Too many extension redirects")
    }
}
