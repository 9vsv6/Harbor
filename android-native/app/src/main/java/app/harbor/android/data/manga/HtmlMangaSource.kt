// Mirrors PC src/lib/manga/sources/html.ts (custom CSS-selector HTML manga sources).
package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder

@Serializable
data class HtmlSelectorSet(
    val item: String,
    val title: String? = null,
    val link: String,
    val cover: String? = null,
)

@Serializable
data class HtmlDetailSelectors(
    val title: String? = null,
    val cover: String? = null,
    val description: String? = null,
    val author: String? = null,
    val status: String? = null,
)

@Serializable
data class HtmlChapterListUrlRewrite(
    val match: String,
    val replace: String,
)

@Serializable
data class HtmlChapterSelectors(
    val item: String,
    val link: String,
    val number: String? = null,
    val title: String? = null,
    val date: String? = null,
    val listUrl: HtmlChapterListUrlRewrite? = null,
)

@Serializable
data class HtmlPageSelectors(
    val image: String,
    val pathSuffix: String? = null,
)

@Serializable
data class HtmlSourceConfig(
    val id: String = "",
    val name: String,
    val iconUrl: String? = null,
    val baseUrl: String,
    val popularPath: String,
    val searchPath: String = "",
    val pageStart: Int = 1,
    val itemsPerPage: Int = 24,
    val list: HtmlSelectorSet,
    val detail: HtmlDetailSelectors? = null,
    val chapters: HtmlChapterSelectors,
    val pages: HtmlPageSelectors,
    val headers: Map<String, String>? = null,
)

fun parseHtmlSourceConfig(raw: String): HtmlSourceConfig? = runCatching {
    val cfg = Net.json.decodeFromString(HtmlSourceConfig.serializer(), raw)
    if (!cfg.baseUrl.startsWith("http://") && !cfg.baseUrl.startsWith("https://")) return null
    if (cfg.popularPath.isBlank() || cfg.list.item.isBlank() || cfg.list.link.isBlank()) return null
    if (cfg.chapters.item.isBlank() || cfg.chapters.link.isBlank() || cfg.pages.image.isBlank()) return null
    val id = cfg.id.ifBlank { "html_${cfg.baseUrl.hashCode().toUInt().toString(16)}" }
    cfg.copy(id = id, baseUrl = cfg.baseUrl.trimEnd('/'))
}.getOrNull()

class HtmlMangaProvider(val config: HtmlSourceConfig) : MangaProvider {
    override val id: String = config.id
    override val name: String = config.name
    override val lang: String = "en"
    override val baseUrl: String = config.baseUrl
    override val iconUrl: String? = config.iconUrl

    private suspend fun fetchHtml(url: String): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).header("User-Agent", app.harbor.android.data.extensions.ExtensionNet.browserAgent())
        config.headers?.forEach { (k, v) -> builder.header(k, v) }
        Net.client.newCall(builder.build()).await { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }
    }

    private fun resolveUrl(href: String): String = runCatching {
        URI(config.baseUrl + "/").resolve(href.trim()).toString()
    }.getOrDefault(href)

    private fun extractImage(el: Element?): String? {
        if (el == null) return null
        val attrs = listOf("data-src", "data-lazy-src", "data-original", "src")
        for (a in attrs) {
            val v = el.attr(a).trim()
            if (v.isNotEmpty() && !v.startsWith("data:")) return resolveUrl(v)
        }
        return null
    }

    private fun parseList(html: String, pageUrl: String): List<MangaSummary> {
        val doc = Jsoup.parse(html, pageUrl)
        return doc.select(config.list.item).mapNotNull { el ->
            val linkEl = el.selectFirst(config.list.link) ?: return@mapNotNull null
            val href = linkEl.attr("href").trim().ifEmpty { return@mapNotNull null }
            val fullUrl = resolveUrl(href)
            val title = (config.list.title?.let { el.selectFirst(it)?.text() } ?: linkEl.attr("title").ifEmpty { linkEl.text() }).trim()
            if (title.isEmpty()) return@mapNotNull null
            val cover = config.list.cover?.let { extractImage(el.selectFirst(it)) } ?: extractImage(el.selectFirst("img"))
            MangaSummary(
                id = fullUrl,
                title = title,
                cover = cover,
                sourceId = id,
                headers = config.headers,
            )
        }
    }

    override suspend fun popular(offset: Int, tagId: String?): List<MangaSummary> {
        val page = config.pageStart + (offset / maxOf(1, config.itemsPerPage))
        val path = config.popularPath.replace("{page}", page.toString())
        val url = resolveUrl(path)
        return parseList(fetchHtml(url), url)
    }

    override suspend fun search(query: String, offset: Int, tagId: String?): List<MangaSummary> {
        if (config.searchPath.isBlank()) return emptyList()
        val page = config.pageStart + (offset / maxOf(1, config.itemsPerPage))
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val path = config.searchPath.replace("{query}", encoded).replace("{page}", page.toString())
        val url = resolveUrl(path)
        return parseList(fetchHtml(url), url)
    }

    override suspend fun detail(id: String): MangaSummary? {
        val url = resolveUrl(id)
        val doc = Jsoup.parse(fetchHtml(url), url)
        val d = config.detail
        val title = d?.title?.let { doc.selectFirst(it)?.text()?.trim() }?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().trim()
        val cover = d?.cover?.let { extractImage(doc.selectFirst(it)) }
        val desc = d?.description?.let { doc.select(it).text().trim() }?.takeIf { it.isNotEmpty() }
        val author = d?.author?.let { doc.selectFirst(it)?.text()?.trim() }?.takeIf { it.isNotEmpty() }
        val status = d?.status?.let { doc.selectFirst(it)?.text()?.trim() }?.takeIf { it.isNotEmpty() }
        return MangaSummary(
            id = url,
            title = title.ifBlank { url },
            cover = cover,
            description = desc,
            author = author,
            status = status,
            sourceId = this.id,
            headers = config.headers,
        )
    }

    override suspend fun chapters(id: String, refresh: Boolean): List<MangaChapter> {
        var url = resolveUrl(id)
        config.chapters.listUrl?.let { rw ->
            url = runCatching { Regex(rw.match).replace(url, rw.replace) }.getOrDefault(url)
        }
        val doc = Jsoup.parse(fetchHtml(url), url)
        return doc.select(config.chapters.item).mapNotNull { el ->
            val linkEl = el.selectFirst(config.chapters.link) ?: return@mapNotNull null
            val href = linkEl.attr("href").trim().ifEmpty { return@mapNotNull null }
            val fullUrl = resolveUrl(href)
            val title = (config.chapters.title?.let { el.selectFirst(it)?.text() } ?: linkEl.text()).trim()
            val numStr = config.chapters.number?.let { el.selectFirst(it)?.text()?.trim() }
                ?: Regex("(\\d+(?:\\.\\d+)?)").find(title)?.value
            val date = config.chapters.date?.let { el.selectFirst(it)?.text()?.trim() }
            MangaChapter(
                id = fullUrl,
                chapter = numStr,
                title = title.ifBlank { null },
                language = lang,
                publishAt = date,
            )
        }
    }

    override suspend fun chapterUrl(chapterId: String): String? = resolveUrl(chapterId)

    override suspend fun pageUrls(chapterId: String): List<MangaPage> {
        val base = resolveUrl(chapterId)
        val url = config.pages.pathSuffix?.let { base.trimEnd('/') + it } ?: base
        val doc = Jsoup.parse(fetchHtml(url), url)
        val hdrs = (config.headers.orEmpty() + ("Referer" to "${config.baseUrl}/"))
        return doc.select(config.pages.image).mapNotNull { el ->
            extractImage(el)?.let { MangaPage(url = it, headers = hdrs) }
        }
    }
}
