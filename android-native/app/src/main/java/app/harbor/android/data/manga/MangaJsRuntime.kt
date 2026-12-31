// Mirrors PC src/lib/manga/plugins/* (Harbor manga plugins) and src/lib/manga/sources/mangayomi/*
// (Mangayomi JS extensions). Executes both safely on Android via Mozilla Rhino with an OkHttp + Jsoup bridge.
package app.harbor.android.data.manga

import android.content.Context
import android.util.Base64
import android.util.Log
import app.harbor.android.data.Net
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.manga.tachiyomi.ExtensionPages
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---- Harbor Manga Plugins (mirrors src/lib/manga/plugins/types.ts, repo.ts, repos.ts, store.ts) ----

@Serializable
data class HarborPluginManifest(
    val id: String,
    val name: String,
    val version: String = "0",
    val lang: String = "en",
    val nsfw: Boolean = false,
    val icon: String? = null,
    val entry: String,
)

@Serializable
data class HarborPluginRepo(
    val name: String,
    val url: String,
    val plugins: List<HarborPluginManifest> = emptyList(),
)

@Serializable
data class InstalledHarborPlugin(
    val id: String,
    val name: String,
    val version: String = "0",
    val lang: String = "en",
    val nsfw: Boolean = false,
    val icon: String? = null,
    val repoUrl: String,
    val baseUrl: String = "",
    val source: String,
    val hash: String,
    val enabled: Boolean = true,
)

// ---- Mangayomi JS Extensions (mirrors src/lib/manga/sources/mangayomi/types.ts, repo.ts, store.ts) ----

@Serializable
data class MangayomiIndexEntry(
    val id: String = "",
    val name: String,
    val lang: String = "en",
    val baseUrl: String,
    val apiUrl: String = "",
    val iconUrl: String? = null,
    val version: String = "0",
    val sourceCodeUrl: String,
    val isNsfw: Boolean = false,
)

@Serializable
data class InstalledMangayomiSource(
    val id: String,
    val name: String,
    val lang: String = "en",
    val baseUrl: String,
    val apiUrl: String = "",
    val iconUrl: String? = null,
    val version: String = "0",
    val isNsfw: Boolean = false,
    val repoUrl: String,
    val sourceCodeUrl: String,
    val source: String,
    val hash: String,
    val enabled: Boolean = true,
    /** What you chose in the extension's own settings. */
    val settings: JsonObject = JsonObject(emptyMap()),
)

private fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

// ---- Host bridge exposed to Rhino JS ----

class JsHostBridge {
    fun http(url: String, method: String?, headersJson: String?, body: String?, responseType: String?): String {
        val m = (method ?: "GET").uppercase()
        val builder = Request.Builder().url(url).header("User-Agent", ExtensionNet.browserAgent())
        if (!headersJson.isNullOrBlank()) {
            runCatching {
                val obj = Net.json.parseToJsonElement(headersJson).jsonObject
                for ((k, v) in obj) {
                    v.jsonPrimitive.contentOrNull?.let { builder.header(k, it) }
                }
            }
        }
        if (m != "GET" && m != "HEAD") {
            val contentType = "application/x-www-form-urlencoded; charset=utf-8".toMediaTypeOrNull()
            builder.method(m, (body ?: "").toRequestBody(contentType))
        }
        return runCatching {
            (app.harbor.android.data.manga.tachiyomi.TachiyomiLoader.client ?: Net.client).newCall(builder.build()).execute().use { resp ->
                val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                val bodyStr = if (responseType == "base64") {
                    Base64.encodeToString(rawBytes, Base64.NO_WRAP)
                } else {
                    String(rawBytes, Charsets.UTF_8)
                }
                val hdrs = buildString {
                    append("{")
                    for (i in 0 until resp.headers.size) {
                        if (i > 0) append(",")
                        append(JsonPrimitive(resp.headers.name(i).lowercase()).toString())
                        append(":")
                        append(JsonPrimitive(resp.headers.value(i)).toString())
                    }
                    append("}")
                }
                """{"status":${resp.code},"ok":${resp.isSuccessful},"url":${JsonPrimitive(resp.request.url.toString())},"headers":$hdrs,"body":${JsonPrimitive(bodyStr)}}"""
            }
        }.getOrElse { e ->
            """{"status":0,"ok":false,"url":${JsonPrimitive(url)},"headers":{},"body":"","error":${JsonPrimitive(e.message ?: "Network error")}}"""
        }
    }

    fun selectHtml(html: String, css: String, baseUrl: String?): String {
        val doc = Jsoup.parse(html, baseUrl ?: "")
        val els = doc.select(css)
        val arr = els.map { el -> elementToJson(el) }
        return "[" + arr.joinToString(",") + "]"
    }

    private fun elementToJson(el: Element): String {
        val attrs = el.attributes().asList().joinToString(",") { a ->
            "${JsonPrimitive(a.key)}:${JsonPrimitive(a.value)}"
        }
        return """{"tag":${JsonPrimitive(el.tagName())},"text":${JsonPrimitive(el.text())},"ownText":${JsonPrimitive(el.ownText())},"html":${JsonPrimitive(el.html())},"outerHtml":${JsonPrimitive(el.outerHtml())},"attrs":{$attrs}}"""
    }
}

private const val HARBOR_PLUGIN_SHIM = """
var __harborProvider = null;
var harbor = {
  register: function(p) { __harborProvider = p; },
  http: function(url, opts) {
    opts = opts || {};
    var hdrs = opts.headers ? JSON.stringify(opts.headers) : "";
    var raw = __bridge.http(String(url), opts.method || "GET", hdrs, opts.body || null, opts.responseType || "text");
    var res = JSON.parse(raw);
    if (opts.responseType === "json") {
      try { return JSON.parse(res.body); } catch (e) { return null; }
    }
    return res;
  },
  parseHtml: function(html, baseUrl) {
    return {
      select: function(css) {
        var list = JSON.parse(__bridge.selectHtml(String(html), String(css), baseUrl || ""));
        return list.map(function(n) {
          return {
            text: n.text, ownText: n.ownText, html: n.html, outerHtml: n.outerHtml,
            attr: function(k) { return (n.attrs && n.attrs[k]) || ""; },
            select: function(sub) { return harbor.parseHtml(n.outerHtml, baseUrl).select(sub); },
            selectFirst: function(sub) { var a = harbor.parseHtml(n.outerHtml, baseUrl).select(sub); return a.length ? a[0] : null; }
          };
        });
      },
      selectFirst: function(css) {
        var a = this.select(css);
        return a.length ? a[0] : null;
      }
    };
  },
  log: function() {}
};
var module = { exports: {} };
var exports = module.exports;
"""

private fun runRhinoCall(
    preamble: String,
    sourceCode: String,
    invokeJs: String,
): String? {
    val cx = RhinoContext.enter()
    return try {
        cx.optimizationLevel = -1 // Interpreted mode required on Android ART
        cx.languageVersion = RhinoContext.VERSION_ES6
        val scope = cx.initStandardObjects()
        ScriptableObject.putProperty(scope, "__bridge", RhinoContext.javaToJS(JsHostBridge(), scope))
        cx.evaluateString(scope, preamble, "preamble.js", 1, null)
        cx.evaluateString(scope, sourceCode, "plugin.js", 1, null)
        val result = cx.evaluateString(scope, invokeJs, "invoke.js", 1, null)
        if (result == null || result === org.mozilla.javascript.Undefined.instance) null
        else RhinoContext.toString(result)
    } catch (t: Throwable) {
        Log.w("MangaJsRuntime", "JS execution failed: ${t.message}")
        null
    } finally {
        RhinoContext.exit()
    }
}

/** A source whose script answers in the shape of Harbor PC's manga plugins (plugins/types.ts). */
abstract class ScriptMangaProvider : MangaProvider {
    protected abstract suspend fun invokeJson(method: String, argsJson: String): JsonElement?

    /** When a chapter came out, as the chapter list shows it. */
    protected open fun published(raw: String?): String? = raw

    protected open fun page(url: String, headers: Map<String, String>?): MangaPage = MangaPage(url = url, headers = headers)

    /** The cover's address, once it can be loaded with the [headers] its script gave. */
    protected open fun cover(url: String?, headers: Map<String, String>?): String? = url

    private fun coverOf(o: JsonObject): String? = cover(o["cover"]?.jsonPrimitive?.contentOrNull, headersOf(o))

    private fun headersOf(o: JsonObject): Map<String, String>? =
        (o["headers"] as? JsonObject)?.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }?.toMap()

    protected fun parseSummaries(el: JsonElement?): List<MangaSummary> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val mid = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MangaSummary(
                id = mid,
                title = title,
                altTitle = o["altTitle"]?.jsonPrimitive?.contentOrNull,
                cover = coverOf(o),
                year = o["year"]?.jsonPrimitive?.intOrNull,
                status = o["status"]?.jsonPrimitive?.contentOrNull,
                description = o["description"]?.jsonPrimitive?.contentOrNull,
                author = o["author"]?.jsonPrimitive?.contentOrNull,
                sourceId = id,
            )
        }
    }

    override suspend fun popular(offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        parseSummaries(invokeJson("popular", "[$offset, ${tagId?.let { JsonPrimitive(it) } ?: "null"}]"))
    }

    override suspend fun search(query: String, offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        parseSummaries(invokeJson("search", "[${JsonPrimitive(query)}, $offset, ${tagId?.let { JsonPrimitive(it) } ?: "null"}]"))
    }

    override suspend fun detail(id: String): MangaSummary? = withContext(Dispatchers.IO) {
        val o = invokeJson("detail", "[${JsonPrimitive(id)}]") as? JsonObject ?: return@withContext null
        val mid = o["id"]?.jsonPrimitive?.contentOrNull ?: id
        val title = o["title"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        MangaSummary(
            id = mid,
            title = title,
            altTitle = o["altTitle"]?.jsonPrimitive?.contentOrNull,
            cover = coverOf(o),
            year = o["year"]?.jsonPrimitive?.intOrNull,
            status = o["status"]?.jsonPrimitive?.contentOrNull,
            description = o["description"]?.jsonPrimitive?.contentOrNull,
            author = o["author"]?.jsonPrimitive?.contentOrNull,
            sourceId = this@ScriptMangaProvider.id,
        )
    }

    override suspend fun chapters(id: String, refresh: Boolean): List<MangaChapter> = withContext(Dispatchers.IO) {
        val arr = invokeJson("chapters", "[${JsonPrimitive(id)}]") as? JsonArray ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val cid = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MangaChapter(
                id = cid,
                chapter = o["chapter"]?.jsonPrimitive?.contentOrNull,
                title = o["title"]?.jsonPrimitive?.contentOrNull,
                volume = o["volume"]?.jsonPrimitive?.contentOrNull,
                pages = o["pages"]?.jsonPrimitive?.intOrNull ?: 0,
                language = o["language"]?.jsonPrimitive?.contentOrNull ?: lang,
                group = o["group"]?.jsonPrimitive?.contentOrNull,
                publishAt = published(o["publishAt"]?.jsonPrimitive?.contentOrNull),
            )
        }
    }

    override suspend fun pageUrls(chapterId: String): List<MangaPage> = withContext(Dispatchers.IO) {
        val arr = invokeJson("pages", "[${JsonPrimitive(chapterId)}]") as? JsonArray
            ?: invokeJson("pageUrls", "[${JsonPrimitive(chapterId)}]") as? JsonArray
            ?: return@withContext emptyList()
        arr.mapNotNull { item ->
            when (item) {
                is JsonPrimitive -> item.contentOrNull?.takeIf { it.startsWith("http") }?.let { page(it, null) }
                is JsonObject -> {
                    val u = (item["url"] ?: item["imageUrl"] ?: item["src"])?.jsonPrimitive?.contentOrNull
                    u?.takeIf { it.startsWith("http") }?.let { page(it, headersOf(item)) }
                }
                else -> null
            }
        }
    }
}

class HarborPluginProvider(val plugin: InstalledHarborPlugin) : ScriptMangaProvider() {
    override val id: String = plugin.id
    override val name: String = plugin.name
    override val lang: String = plugin.lang
    override val nsfw: Boolean = plugin.nsfw
    override val baseUrl: String = plugin.baseUrl
    override val iconUrl: String? = plugin.icon

    override suspend fun invokeJson(method: String, argsJson: String): JsonElement? {
        val js = """
            (function() {
              var p = __harborProvider || (module && module.exports && (module.exports.default || module.exports));
              if (!p || typeof p["$method"] !== "function") return null;
              var args = $argsJson;
              var r = p["$method"].apply(p, args);
              return JSON.stringify(r);
            })();
        """.trimIndent()
        val raw = runRhinoCall(HARBOR_PLUGIN_SHIM, plugin.source, js) ?: return null
        return runCatching { Net.json.parseToJsonElement(raw) }.getOrNull()
    }
}

class MangayomiJsProvider(val record: InstalledMangayomiSource) : ScriptMangaProvider() {
    override val id: String = record.id
    override val name: String = record.name
    override val lang: String = record.lang
    override val nsfw: Boolean = record.isNsfw
    override val baseUrl: String = record.baseUrl
    override val iconUrl: String? = record.iconUrl

    override suspend fun invokeJson(method: String, argsJson: String): JsonElement? = try {
        MangayomiRuntime.call(record, method, argsJson)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("MangaJsRuntime", "$method failed in ${record.name} ${record.version}: ${e.message?.replace(ADDRESS, "<address>") ?: e.javaClass.simpleName}")
        throw e
    }

    override val hasLatest: Boolean get() = true

    override suspend fun latest(offset: Int): List<MangaSummary> = parseSummaries(invokeJson("latest", "[$offset]")).ifEmpty { popular(offset, null) }

    /** Mangayomi gives milliseconds. */
    override fun published(raw: String?): String? {
        val ms = raw?.toDoubleOrNull()?.toLong() ?: return raw
        return if (ms <= 0) null else SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    }

    /** Through the client that holds the site's cookies, as the scripts' own requests go. */
    override fun page(url: String, headers: Map<String, String>?): MangaPage {
        remember(url, headers)
        return super.page(url, headers)
    }

    override fun cover(url: String?, headers: Map<String, String>?): String? {
        if (url?.startsWith("http") == true) remember(url, headers)
        return url
    }

    private fun remember(url: String, headers: Map<String, String>?) {
        TachiyomiLoader.client?.let { client ->
            runCatching {
                val request = Request.Builder().url(url).apply { headers?.forEach { (k, v) -> header(k, v) } }.build()
                ExtensionPages.remember(request.url.toString(), client, request)
            }
        }
    }

    companion object {
        /** How many titles Harbor counts as one page of a source. */
        const val PAGE = 24

        /** Kept out of the log: an address can carry a key. */
        private val ADDRESS = Regex("""\w+://\S+""")
    }
}

// ---- Stores for Harbor Plugins & Mangayomi JS Extensions ----

object MangaPluginStore {
    private lateinit var dir: File

    private val _pluginRepos = MutableStateFlow<List<String>>(emptyList())
    val pluginRepos: StateFlow<List<String>> = _pluginRepos.asStateFlow()

    private val _plugins = MutableStateFlow<List<InstalledHarborPlugin>>(emptyList())
    val plugins: StateFlow<List<InstalledHarborPlugin>> = _plugins.asStateFlow()

    private val _mangayomiSources = MutableStateFlow<List<InstalledMangayomiSource>>(emptyList())
    val mangayomiSources: StateFlow<List<InstalledMangayomiSource>> = _mangayomiSources.asStateFlow()

    /** Mangayomi stores you've added, kept so their sources (and updates) show again next time. */
    private val _mangayomiRepos = MutableStateFlow<List<String>>(emptyList())
    val mangayomiRepos: StateFlow<List<String>> = _mangayomiRepos.asStateFlow()

    fun init(context: Context) {
        MangayomiRuntime.init(context)
        MangaCatalogs.init(context)
        dir = File(context.filesDir, "manga_plugins").apply { mkdirs() }
        _pluginRepos.value = readJson("plugin_repos.json", ListSerializer(String.serializer()))
        _plugins.value = readJson("plugins.json", ListSerializer(InstalledHarborPlugin.serializer()))
        _mangayomiSources.value = readJson("mangayomi.json", ListSerializer(InstalledMangayomiSource.serializer()))
        // Before stores were kept, the only record of one is the sources installed from it.
        _mangayomiRepos.value = readJson("mangayomi_repos.json", ListSerializer(String.serializer()))
            .ifEmpty { _mangayomiSources.value.map { it.repoUrl }.distinct() }
    }

    suspend fun addMangayomiRepo(url: String): Result<List<MangayomiIndexEntry>> = fetchMangayomiIndex(url).mapCatching { list ->
        require(list.isNotEmpty()) { "That store has no manga sources Harbor can run." }
        val next = _mangayomiRepos.value.filterNot { it == url.trim() } + url.trim()
        _mangayomiRepos.value = next
        writeJson("mangayomi_repos.json", ListSerializer(String.serializer()), next)
        list
    }

    fun removeMangayomiRepo(url: String) {
        val next = _mangayomiRepos.value.filterNot { it == url }
        _mangayomiRepos.value = next
        writeJson("mangayomi_repos.json", ListSerializer(String.serializer()), next)
    }

    private fun <T> readJson(name: String, ser: kotlinx.serialization.KSerializer<List<T>>): List<T> = runCatching {
        val f = File(dir, name)
        if (!f.exists()) emptyList() else Net.json.decodeFromString(ser, f.readText())
    }.getOrDefault(emptyList())

    private fun <T> writeJson(name: String, ser: kotlinx.serialization.KSerializer<List<T>>, list: List<T>) {
        runCatching { File(dir, name).writeText(Net.json.encodeToString(ser, list)) }
    }

    suspend fun fetchPluginRepo(url: String): Result<HarborPluginRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = Net.get(url.trim(), maxBytes = 4L * 1024 * 1024)
            val obj = Net.json.parseToJsonElement(raw).jsonObject
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Repository"
            val plugins = (obj["plugins"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val pname = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val entry = o["entry"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                HarborPluginManifest(
                    id = id,
                    name = pname,
                    version = o["version"]?.jsonPrimitive?.contentOrNull ?: "0",
                    lang = o["lang"]?.jsonPrimitive?.contentOrNull ?: "en",
                    nsfw = o["nsfw"]?.jsonPrimitive?.booleanOrNull == true,
                    icon = o["icon"]?.jsonPrimitive?.contentOrNull,
                    entry = entry,
                )
            }
            HarborPluginRepo(name = name, url = url.trim(), plugins = plugins)
        }
    }

    suspend fun addPluginRepo(url: String): Result<HarborPluginRepo> = fetchPluginRepo(url).onSuccess { repo ->
        val next = (_pluginRepos.value.filterNot { it == repo.url } + repo.url)
        _pluginRepos.value = next
        writeJson("plugin_repos.json", ListSerializer(String.serializer()), next)
    }

    fun removePluginRepo(url: String) {
        val next = _pluginRepos.value.filterNot { it == url }
        _pluginRepos.value = next
        writeJson("plugin_repos.json", ListSerializer(String.serializer()), next)
        val remaining = _plugins.value.filterNot { it.repoUrl == url }
        _plugins.value = remaining
        writeJson("plugins.json", ListSerializer(InstalledHarborPlugin.serializer()), remaining)
    }

    suspend fun installPlugin(manifest: HarborPluginManifest, repoUrl: String): Result<InstalledHarborPlugin> =
        withContext(Dispatchers.IO) {
            runCatching {
                val entryUrl = URI(repoUrl).resolve(manifest.entry).toString()
                val source = Net.get(entryUrl, maxBytes = 2L * 1024 * 1024)
                val installed = InstalledHarborPlugin(
                    id = manifest.id,
                    name = manifest.name,
                    version = manifest.version,
                    lang = manifest.lang,
                    nsfw = manifest.nsfw,
                    icon = manifest.icon,
                    repoUrl = repoUrl,
                    source = source,
                    hash = sha256Hex(source),
                    // An update leaves one you turned off as it was.
                    enabled = _plugins.value.firstOrNull { it.id == manifest.id }?.enabled ?: true,
                )
                val next = _plugins.value.filterNot { it.id == installed.id } + installed
                _plugins.value = next
                writeJson("plugins.json", ListSerializer(InstalledHarborPlugin.serializer()), next)
                installed
            }
        }

    fun uninstallPlugin(id: String) {
        val next = _plugins.value.filterNot { it.id == id }
        _plugins.value = next
        writeJson("plugins.json", ListSerializer(InstalledHarborPlugin.serializer()), next)
    }

    fun togglePlugin(id: String, enabled: Boolean) {
        val next = _plugins.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        _plugins.value = next
        writeJson("plugins.json", ListSerializer(InstalledHarborPlugin.serializer()), next)
    }

    suspend fun fetchMangayomiIndex(url: String): Result<List<MangayomiIndexEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = Net.get(url.trim(), maxBytes = 8L * 1024 * 1024)
            val el = Net.json.parseToJsonElement(raw)
            val arr = when (el) {
                is JsonArray -> el
                is JsonObject -> (el["sources"] as? JsonArray) ?: (el["mangayomiSources"] as? JsonArray) ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val name = o["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val baseUrl = o["baseUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val codeUrl = (o["sourceCodeUrl"] ?: o["pkgPath"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val itemType = o["itemType"]?.jsonPrimitive?.intOrNull ?: 0
                if (itemType != 0) return@mapNotNull null // Manga only
                val scl = o["sourceCodeLanguage"]?.jsonPrimitive?.contentOrNull?.lowercase()
                if (scl == "0" || scl == "dart" || codeUrl.endsWith(".dart", ignoreCase = true)) return@mapNotNull null
                val lang = o["lang"]?.jsonPrimitive?.contentOrNull ?: "en"
                val id = "my_${(url + name + lang).hashCode().toUInt().toString(16)}"
                MangayomiIndexEntry(
                    id = id,
                    name = name,
                    lang = lang,
                    baseUrl = baseUrl.trimEnd('/'),
                    apiUrl = o["apiUrl"]?.jsonPrimitive?.contentOrNull.orEmpty().trimEnd('/'),
                    iconUrl = o["iconUrl"]?.jsonPrimitive?.contentOrNull,
                    version = o["version"]?.jsonPrimitive?.contentOrNull ?: "0",
                    sourceCodeUrl = codeUrl,
                    isNsfw = o["isNsfw"]?.jsonPrimitive?.booleanOrNull == true,
                )
            }
        }
    }

    suspend fun installMangayomi(entry: MangayomiIndexEntry, repoUrl: String): Result<InstalledMangayomiSource> =
        withContext(Dispatchers.IO) {
            runCatching {
                val target = URI(repoUrl).resolve(entry.sourceCodeUrl).toString()
                val source = Net.get(target, maxBytes = 2L * 1024 * 1024)
                val before = _mangayomiSources.value.firstOrNull { it.id == entry.id }
                val rec = InstalledMangayomiSource(
                    id = entry.id,
                    name = entry.name,
                    lang = entry.lang,
                    baseUrl = entry.baseUrl,
                    apiUrl = entry.apiUrl,
                    iconUrl = entry.iconUrl,
                    version = entry.version,
                    isNsfw = entry.isNsfw,
                    repoUrl = repoUrl,
                    sourceCodeUrl = target,
                    source = source,
                    hash = sha256Hex(source),
                    enabled = before?.enabled ?: true,
                    settings = before?.settings ?: JsonObject(emptyMap()),
                )
                val next = _mangayomiSources.value.filterNot { it.id == rec.id } + rec
                _mangayomiSources.value = next
                writeJson("mangayomi.json", ListSerializer(InstalledMangayomiSource.serializer()), next)
                rec
            }
        }

    fun removeMangayomi(id: String) {
        val next = _mangayomiSources.value.filterNot { it.id == id }
        _mangayomiSources.value = next
        writeJson("mangayomi.json", ListSerializer(InstalledMangayomiSource.serializer()), next)
    }

    fun toggleMangayomi(id: String, enabled: Boolean) = changeMangayomi(id) { it.copy(enabled = enabled) }

    fun setMangayomiSettings(id: String, settings: JsonObject) = changeMangayomi(id) { it.copy(settings = settings) }

    private fun changeMangayomi(id: String, change: (InstalledMangayomiSource) -> InstalledMangayomiSource) {
        val next = _mangayomiSources.value.map { if (it.id == id) change(it) else it }
        _mangayomiSources.value = next
        writeJson("mangayomi.json", ListSerializer(InstalledMangayomiSource.serializer()), next)
    }
}
