package app.harbor.android.data.ebook

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import app.harbor.android.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import java.net.URI
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Mirrors PC providers.ts htmlProvider. Android's DOM implements CSS selectors without an HTML dependency. */
object EbookHtmlSource {
    fun parse(value: String): EbookSource {
        val config = Net.json.parseToJsonElement(value).jsonObject
        val base = config.str("baseUrl")
        require(URI(base).scheme in setOf("http", "https")) { "The source URL must use HTTP or HTTPS" }
        for (key in listOf("name", "popularPath", "searchPath")) require(config.str(key).isNotBlank()) { "Missing $key" }
        for ((section, keys) in mapOf("list" to listOf("item", "title", "link"), "chapters" to listOf("item", "link"), "content" to listOf("body"))) {
            val fields = config[section] as? JsonObject ?: error("Missing $section")
            for (key in keys) require(fields.str(key).isNotBlank()) { "Missing $section.$key" }
        }
        return EbookSource("html:$base", config.str("name"), "html", base, value)
    }

    private fun target(source: EbookSource, path: String): String = URI(source.location.trimEnd('/') + "/").resolve(path).toString().also {
        require(URI(it).scheme in setOf("http", "https")) { "Invalid source link" }
    }

    private suspend fun document(context: Context, source: EbookSource, path: String, expression: String): JsonElement {
        val config = Net.json.parseToJsonElement(source.config).jsonObject
        val response = EbookExtensions.request(target(source, path), buildJsonObject {
            put("headers", config["headers"] as? JsonObject ?: JsonObject(emptyMap()))
        }).jsonObject
        check(response.str("ok") == "true") { "Source HTTP "+response.str("status") }
        val html = response.str("body")
        return evaluate(context, html, """
            (() => {
              const c = $config;
              function pick(root, spec) {
                if (!spec) return '';
                for (const option of spec.split('|')) {
                  const [selector, attribute] = option.split('@');
                  const e = selector.trim() ? root.querySelector(selector.trim()) : root;
                  const value = attribute ? e?.getAttribute(attribute.trim()) : e?.textContent;
                  if (value?.trim()) return value.replace(/\s+/g, ' ').trim();
                }
                return '';
              }
              return $expression;
            })()
        """.trimIndent())
    }

    suspend fun catalog(context: Context, source: EbookSource, query: String, page: Int): List<Ebook> {
        val config = Net.json.parseToJsonElement(source.config).jsonObject
        val path = config.str(if (query.isBlank()) "popularPath" else "searchPath")
            .replace("{query}", android.net.Uri.encode(query)).replace("{page}", "$page")
        val values = document(context, source, path, "Array.from(document.querySelectorAll(c.list.item)).map(e => ({title:pick(e,c.list.title),link:pick(e,c.list.link),cover:pick(e,c.list.cover)}))").jsonArray
        return values.mapNotNull { raw ->
            val item = raw.jsonObject
            val link = item.str("link").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Ebook("${source.id}:$link", item.str("title").ifBlank { link },
                cover = item.str("cover").takeIf { it.isNotBlank() }?.let { target(source, it) },
                providerId = source.id, sourceItemId = link)
        }
    }

    suspend fun detail(context: Context, source: EbookSource, book: Ebook): Ebook {
        val item = document(context, source, book.sourceItemId, "({title:pick(document,c.detail?.title),cover:pick(document,c.detail?.cover),description:pick(document,c.detail?.description),author:pick(document,c.detail?.author),status:pick(document,c.detail?.status)})").jsonObject
        return book.copy(title = item.str("title").ifBlank { book.title },
            description = item.str("description").ifBlank { book.description }, authors = listOfNotNull(item.str("author").takeIf { it.isNotBlank() }).ifEmpty { book.authors },
            status = item.str("status").takeIf(String::isNotBlank) ?: book.status,
            cover = item.str("cover").takeIf { it.isNotBlank() }?.let { target(source, it) } ?: book.cover)
    }

    suspend fun chapters(context: Context, source: EbookSource, id: String): List<EbookChapter> =
        document(context, source, id, "Array.from(document.querySelectorAll(c.chapters.item)).map(e => ({link:pick(e,c.chapters.link),title:pick(e,c.chapters.title)||pick(e,c.chapters.link)}))")
            .jsonArray.mapNotNull { raw -> raw.jsonObject.let { item -> item.str("link").takeIf { it.isNotBlank() }?.let { EbookChapter(it, item.str("title")) } } }

    suspend fun content(context: Context, source: EbookSource, id: String): EbookContent {
        val result = document(context, source, id, "Array.from(document.querySelectorAll(c.content.body)).map(e => e.innerText || e.textContent).join('\\n\\n')")
        return EbookContent(result.jsonPrimitive.content)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun evaluate(context: Context, html: String, expression: String): JsonElement = withTimeout(20_000) {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                val view = WebView(context)
                fun dispose() { view.stopLoading(); view.destroy() }
                continuation.invokeOnCancellation { view.post { dispose() } }
                view.settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    loadsImagesAutomatically = false
                    domStorageEnabled = false
                }
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(webView: WebView, url: String?) {
                        if (!continuation.isActive) return
                        // The source page loaded with scripting disabled. Only our selector expression runs.
                        webView.settings.javaScriptEnabled = true
                        webView.evaluateJavascript(expression) { raw ->
                            if (continuation.isActive) {
                                runCatching { Net.json.parseToJsonElement(raw) }.fold(continuation::resume, continuation::resumeWithException)
                            }
                            dispose()
                        }
                    }
                }
                view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            }
        }
    }
}
