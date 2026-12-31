package app.harbor.android.data.ebook

import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.QuickJsSession
import app.harbor.android.data.manga.MangayomiRuntime.start
import app.harbor.android.data.manga.tachiyomi.ExtensionPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Novel extensions made for other apps: LNReader's plugins and Mangayomi's JavaScript novel sources.
 * They install, update and answer as Harbor's own eBook extensions do; EbookPluginWorker sends them here.
 */
internal object EbookScripts {
    const val LNREADER = "lnreader"
    const val MANGAYOMI = "mangayomi"

    private const val CALL_TIMEOUT_MS = 180_000L
    private const val NOVEL_KEPT_MS = 60_000L
    private const val MOST_PAGES = 1000
    private val NUMBER = Regex("\\d+(\\.\\d+)?")

    /** LNReader names a language in the language itself. */
    private val LANGUAGES = mapOf(
        "English" to "en", "Русский" to "ru", "Español" to "es", "العربية" to "ar", "Français" to "fr", "Türkçe" to "tr",
        "Bahasa Indonesia" to "id", "中文, 汉语, 漢語" to "zh", "Português" to "pt", "Tiếng Việt" to "vi", "ไทย" to "th",
        "日本語" to "ja", "조선말, 한국어" to "ko", "Українська" to "uk", "বাংলা" to "bn", "Polski" to "pl", "Deutsch" to "de",
        "Italiano" to "it", "हिन्दी" to "hi", "Multi" to "multi",
    )

    fun isScript(source: EbookSource): Boolean = source.kind == "plugin" && formatOf(source).isNotEmpty()
    private fun formatOf(source: EbookSource) =
        runCatching { Net.json.parseToJsonElement(source.config).jsonObject.str("format") }.getOrDefault("")

    /** An LNReader or Mangayomi store as Harbor extension manifests. Dart sources need Mangayomi itself. */
    fun manifests(store: JsonArray): List<JsonObject> = store.mapNotNull { it as? JsonObject }.mapNotNull { item ->
        val id = item.str("id")
        when {
            id.isBlank() || item.str("name").isBlank() -> null
            item.str("sourceCodeUrl").isNotBlank() ->
                if (item.str("itemType") != "2" || item.str("sourceCodeLanguage") != "1") null
                else manifest(item, MANGAYOMI, item.str("sourceCodeUrl"), item.str("lang")) {
                    put("baseUrl", item.str("baseUrl")); put("apiUrl", item.str("apiUrl"))
                }
            item.str("site").isNotBlank() && item.str("url").isNotBlank() -> {
                val lang = item.str("lang").filterNot { it == '\u200e' || it == '\u200f' }.trim()
                manifest(item, LNREADER, item.str("url"), LANGUAGES[lang] ?: lang) { put("baseUrl", item.str("site")) }
            }
            else -> null
        }
    }

    /** Mangayomi keeps manga, anime and novels in lists side by side: the novels beside the one that was given. */
    fun novelStoreBeside(url: String, store: JsonArray): String? =
        if (store.any { (it as? JsonObject)?.str("sourceCodeUrl")?.isNotBlank() == true } && Regex("""/(anime_)?index\.json$""").containsMatchIn(url))
            url.substringBeforeLast('/') + "/novel_index.json" else null

    private fun manifest(item: JsonObject, format: String, entry: String, lang: String, more: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("id", "$format-${item.str("id")}")
        put("name", item.str("name"))
        put("version", item.str("version"))
        put("lang", lang)
        put("format", format)
        put("entry", address(entry))
        item.str("iconUrl").takeIf(String::isNotBlank)?.let { put("icon", address(it)) }
        more()
    }

    /** File names there hold brackets, spaces and letters that an address must escape. */
    internal fun address(url: String): String = buildString {
        for (byte in url.toByteArray()) {
            val c = byte.toInt() and 0xff
            if (c <= 32 || c >= 127 || c.toChar() in "[]\"<>\\^`{|}") append("%%%02X".format(c)) else append(c.toChar())
        }
    }

    suspend fun call(context: Context, source: EbookSource, config: JsonObject, code: String, method: String, arguments: JsonArray): JsonElement {
        val app = context.applicationContext
        val script = Script(app, source, config, code)
        return when (method) {
            "meta" -> buildJsonObject {
                check(config.str("format") != MANGAYOMI || "parseEpub(" !in code) { "This extension only runs in Mangayomi" }
                put("settings", script.ask("settings"))
                putJsonArray("methods") { listOf("popular", "search", "detail", "chapters", "content").forEach { add(it) } }
            }
            "settings" -> script.ask("settings")
            "popular", "search" -> JsonArray((script.ask(method, paged(arguments, config)) as? JsonArray).orEmpty().mapNotNull { book(it, config) })
            "detail" -> script.novel(arguments.first().jsonPrimitive.content).let { book(it["detail"], config) ?: JsonNull }
            "chapters" -> script.chapters(arguments.first().jsonPrimitive.content, arguments.drop(1).map { it.jsonPrimitive.content })
            "content" -> {
                val page = script.ask("content", arguments).jsonObject
                val read = readable(page.str("html"), page.str("base"))
                check(read.text.isNotBlank() || read.images.isNotEmpty()) { "This chapter has no text on its site" }
                buildJsonObject {
                    put("text", read.text)
                    putJsonArray("images") { read.images.forEach { add(it) } }
                    put("imageHeaders", page["headers"] ?: JsonObject(emptyMap()))
                }
            }
            else -> throw IllegalStateException("no method: $method")
        }
    }

    /** Mangayomi's host counts from 0, by titles seen: told that a page holds one, that is the pages before this. */
    private fun paged(arguments: JsonArray, config: JsonObject): JsonArray =
        if (config.str("format") != MANGAYOMI) arguments
        else JsonArray(arguments.dropLast(1) + JsonPrimitive(arguments.last().jsonPrimitive.int - 1))

    private class Script(val context: Context, val source: EbookSource, val config: JsonObject, val code: String) {
        suspend fun ask(method: String, arguments: JsonArray = JsonArray(emptyList())): JsonElement = coroutineScope {
            val requests = this
            val http = QuickJsSession.Http { url, options, answer ->
                val request = requests.launch {
                    val result = try {
                        EbookExtensions.request(url, options)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        buildJsonObject { put("error", failure.message ?: "Extension request failed") }
                    }
                    answer(result.toString())
                }
                return@Http { request.cancel() }
            }
            try {
                QuickJsSession.run(http) {
                    if (config.str("format") == LNREADER) startPlugin() else start(context, code, meta())
                    call(method, arguments.toString(), CALL_TIMEOUT_MS).also {
                        if (config.str("format") == LNREADER) keep(context, source.id, evaluate("__lnKept()", "kept.js") as String)
                    }
                }
            } finally {
                requests.coroutineContext.job.children.forEach { it.cancel() }
            }
        }

        private fun QuickJsSession.startPlugin() {
            asset(context, "scripts/host.js")
            asset(context, "ebook/lnreader.js")
            evaluate("__lnStart(${JsonPrimitive(code)}, ${settings()}, ${keptFor(context, source.id)}, ${JsonPrimitive(EbookExtensions.siteOf(config)?.let(ExtensionNet::linkFor).orEmpty())});", "plugin.js")
        }

        private fun settings() = config["settings"] as? JsonObject ?: JsonObject(emptyMap())

        private fun meta() = buildJsonObject {
            put("id", config.str("id").removePrefix("$MANGAYOMI-"))
            for (key in listOf("name", "lang", "baseUrl", "apiUrl", "version")) put(key, config.str(key))
            put("baseUrl", ExtensionNet.moved(config.str("baseUrl")))
            put("userAgent", ExtensionNet.userAgent.value)
            put("iconUrl", config.str("icon"))
            put("pageSize", 1)
            put("settings", settings())
        }.toString()

        /** A novel's page holds its details and its chapters: opening a book asks for both, and loads it once. */
        suspend fun novel(id: String): JsonObject {
            val key = "${source.id}|${config.str("hash")}|${settings()}|${ExtensionNet.links.value.hashCode()}|$id"
            return novelLocks.getOrPut(source.id) { Mutex() }.withLock {
                val now = System.currentTimeMillis()
                novels.entries.removeAll { now - it.value.first > NOVEL_KEPT_MS }
                novels[key]?.second ?: ask("novel", buildJsonArray { add(id) }).jsonObject.also { novels[key] = System.currentTimeMillis() to it }
            }
        }
    }

    /**
     * A novel's chapters. Thousands of them come on hundreds of pages, too many for every visit: when the
     * [known] ones still start the same, only what follows them is asked for, and "keep" says how many stay.
     */
    private suspend fun Script.chapters(id: String, known: List<String>): JsonObject {
        val novel = novel(id)
        fun listed(value: JsonElement?) = (value as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun answer(keep: Int, chapters: List<JsonObject>) = buildJsonObject { put("keep", keep); put("chapters", JsonArray(chapters)) }
        suspend fun pages(from: Int, to: Int) =
            if (from > to) emptyList() else listed(ask("pages", buildJsonArray { add(id); add(from); add(to) }))
        val total = (novel["totalPages"] as? JsonPrimitive)?.intOrNull?.coerceAtMost(MOST_PAGES) ?: 0
        var first = listed(novel["chapters"])
        if (total == 0) return answer(0, oldestFirst(first, config.str("format")))
        if (first.isEmpty()) first = pages(1, 1)
        val size = first.size
        val from = if (size > 0 && known.size > size && known.take(size) == first.map { it.str("id") }) known.size / size + 1 else 2
        return if (from == 2) answer(0, first + pages(2, total)) else answer((from - 1) * size, pages(from, total))
    }

    /** What each LNReader plugin stored (a sign-in, a chosen server): on the device, as LNReader keeps it. */
    private val kept = ConcurrentHashMap<String, String>()
    private const val MOST_KEPT = 512 * 1024

    private fun keptFile(context: Context, id: String) = File(context.filesDir, "ebooks/storage/${java.util.UUID.nameUUIDFromBytes(id.toByteArray())}.json")

    private fun keptFor(context: Context, id: String): String = kept.getOrPut(id) {
        runCatching { keptFile(context, id).readText().also { Net.json.parseToJsonElement(it).jsonObject } }.getOrDefault("{}")
    }

    private fun keep(context: Context, id: String, value: String) {
        if (kept.put(id, value) == value || value.length > MOST_KEPT) return
        runCatching { keptFile(context, id).apply { parentFile?.mkdirs() }.writeText(value) }
    }
    private val novels = ConcurrentHashMap<String, Pair<Long, JsonObject>>()
    private val novelLocks = ConcurrentHashMap<String, Mutex>()

    private val pictures by lazy { Net.client.newBuilder().apply { interceptors().remove(ExtensionPages) }.build() }

    /** Covers load with the headers their site asks for. */
    private fun book(raw: JsonElement?, config: JsonObject): JsonObject? {
        val item = raw as? JsonObject ?: return null
        val cover = item.str("cover")
        val headers = item["headers"] as? JsonObject
        if (cover.startsWith("http") && !headers.isNullOrEmpty()) runCatching {
            val request = Request.Builder().url(cover).header("User-Agent", ExtensionNet.browserAgent())
            headers.forEach { (k, v) -> request.header(k, v.jsonPrimitive.content) }
            request.build().let { ExtensionPages.remember(it.url.toString(), pictures, it) }
        }
        val lang = config.str("lang")
        return JsonObject(item - "headers" + if (lang.isBlank() || lang in setOf("multi", "all")) emptyMap() else mapOf("language" to JsonPrimitive(lang)))
    }

    /** Harbor reads from the first chapter on. Mangayomi's sources mostly list the newest first, but not all do. */
    internal fun oldestFirst(chapters: List<JsonObject>, format: String): List<JsonObject> {
        if (format != MANGAYOMI) return chapters
        fun newestFirst(values: List<Double>): Boolean? {
            val steps = values.zipWithNext { a, b -> b.compareTo(a) }
            val down = steps.count { it < 0 }
            val up = steps.count { it > 0 }
            return if (down == up) null else down > up
        }
        val reversed = newestFirst(chapters.mapNotNull { it.str("chapter").toDoubleOrNull() })
            ?: newestFirst(chapters.mapNotNull { it.str("publishAt").toDoubleOrNull() })
            ?: newestFirst(chapters.mapNotNull { NUMBER.find(it.str("title"))?.value?.toDoubleOrNull() })
            ?: true
        return if (reversed) chapters.reversed() else chapters
    }

    private val BLOCKS = setOf(
        "p", "div", "section", "article", "blockquote", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "table", "tr", "hr", "pre", "figure", "center",
    )

    /** A chapter's HTML as the reader's text: a blank line between paragraphs, and its pictures. */
    internal fun readable(html: String, base: String): EbookContent {
        val body = Jsoup.parse(html, runCatching { URI(address(base)).toString() }.getOrDefault("")).body()
        body.select("script,style,noscript,template,iframe,object,embed,svg,button,input,select,[hidden],[style~=(?i)display\\s*:\\s*none]").remove()
        val images = body.select("img").mapNotNull { img ->
            listOf("data-src", "data-lazy-src", "src").map { if (img.attr(it).startsWith("data:")) img.attr(it) else img.absUrl(it) }
                .firstOrNull { it.startsWith("http") || (it.startsWith("data:image/") && !it.startsWith("data:image/svg")) }
        }.distinct()
        val out = StringBuilder()
        fun walk(node: Node) {
            when {
                node is TextNode -> out.append(node.wholeText.replace(Regex("[ \\t\\r\\n]+"), " "))
                node !is Element -> Unit
                node.normalName() == "br" -> out.append('\n')
                else -> {
                    val block = node.normalName() in BLOCKS
                    if (block) out.append("\n\n")
                    node.childNodes().forEach(::walk)
                    if (block) out.append("\n\n") else if (node.normalName() == "td") out.append(' ')
                }
            }
        }
        walk(body)
        val text = out.lines().joinToString("\n") { it.trim { c -> c.isWhitespace() || c == '\u00a0' || c == '\u200b' } }.trim()
        // Some sites separate paragraphs with single line breaks only.
        val spaced = if ("\n\n" in text) text else text.replace("\n", "\n\n")
        return EbookContent(spaced.replace(Regex("\n{3,}"), "\n\n"), images)
    }
}
