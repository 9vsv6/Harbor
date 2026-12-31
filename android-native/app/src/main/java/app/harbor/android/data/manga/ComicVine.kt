// Comic Vine (comicvine.gamespot.com): what a comic's issues are called, when they came out and their covers.
// Its API only reads, so what you finish is marked on Metron.
package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** A Comic Vine API key, from the account's own page there. */
@Serializable
data class ComicVineAuth(val key: String)

data class ComicVolume(
    val id: Int, val name: String, val year: Int?, val issues: Int, val publisher: String?, val cover: String?, val about: String?, val page: String?,
)

data class ComicIssue(val id: Int, val number: String, val name: String?, val date: String?, val cover: String?, val page: String?)

object ComicVine {
    const val KEY = "comicvine"
    const val SITE = "https://comicvine.gamespot.com"
    const val KEYS = "$SITE/api/"
    private const val VOLUME_FIELDS = "id,name,start_year,count_of_issues,publisher,image,deck,description,site_detail_url"
    private const val ISSUE_FIELDS = "id,issue_number,name,cover_date,store_date,image,site_detail_url"
    private const val PAGE = 100
    private const val KEEP = 6 * 3_600_000L

    // The key is part of the address, so it may only ever go to Comic Vine.
    private val client by lazy { Net.client.newBuilder().followRedirects(false).followSslRedirects(false).build() }

    /** When a part of the API answers again: each takes 200 requests an hour. */
    private val restUntil = ConcurrentHashMap<String, Long>()

    private class Kept<T>(val value: T, val at: Long = System.currentTimeMillis()) { val fresh get() = System.currentTimeMillis() - at < KEEP }
    private val searches = ConcurrentHashMap<String, Kept<List<ComicVolume>>>()
    private val volumes = ConcurrentHashMap<Int, Kept<ComicVolume>>()
    private val issues = ConcurrentHashMap<Int, Kept<List<ComicIssue>>>()

    suspend fun verify(key: String): ComicVineAuth {
        restUntil.clear()
        return ComicVineAuth(key.trim()).also { get(it, "volumes/", "limit" to "1", "field_list" to "id") }
    }

    /** Series called something like [typed]. The nearest names come first. */
    suspend fun search(auth: ComicVineAuth, typed: String): List<ComicVolume> {
        val (name, year) = Metron.splitYear(stripColorTag(typed))
        val words = Metron.searchWords(name)
        if (words.isEmpty()) return emptyList()
        val found = searches[words.lowercase()]?.takeIf { it.fresh }?.value
            ?: list(get(auth, "search/", "resources" to "volume", "query" to words, "limit" to "$PAGE", "field_list" to VOLUME_FIELDS)).mapNotNull(::volume)
                .also { searches[words.lowercase()] = Kept(it) }
        return found.distinctBy { it.id }.sortedByDescending { v ->
            (if (isConfidentTitleMatch(name, v.name)) 4 else if (v.name.startsWith(name, ignoreCase = true)) 1 else 0) + (if (year != null && v.year == year) 2 else 0)
        }
    }

    /** The series picked by hand for [title], else with [guess] the only one it can be, else null. */
    suspend fun find(auth: ComicVineAuth, title: String, guess: Boolean): ComicVolume? = when (val saved = MangaState.trackerMatch(KEY, title)) {
        MangaTrackerMatches.NONE -> null
        null -> if (guess) pick(title, search(auth, title)) else null
        else -> byId(auth, saved)
    }

    private suspend fun byId(auth: ComicVineAuth, id: Int): ComicVolume? {
        volumes[id]?.takeIf { it.fresh }?.let { return it.value }
        // 4050 is what Comic Vine numbers volumes under.
        return (get(auth, "volume/4050-$id/", "field_list" to VOLUME_FIELDS)["results"] as? JsonObject)?.let(::volume)?.also { volumes[id] = Kept(it) }
    }

    /** Reprints in other countries share the name and often the year, so with a year the clearly longest run is taken. */
    internal fun pick(title: String, hits: List<ComicVolume>): ComicVolume? {
        val (name, year) = Metron.splitYear(stripColorTag(title))
        val same = hits.filter { isConfidentTitleMatch(name, it.name) && (year == null || it.year == year) }
        if (year == null || same.size < 2) return same.singleOrNull()
        val (first, second) = same.sortedByDescending { it.issues }
        return first.takeIf { it.issues >= second.issues * 2 }
    }

    suspend fun issues(auth: ComicVineAuth, volume: Int): List<ComicIssue> {
        issues[volume]?.takeIf { it.fresh }?.let { return it.value }
        val out = mutableListOf<ComicIssue>()
        for (page in 0 until 15) {
            val json = get(auth, "issues/", "filter" to "volume:$volume", "limit" to "$PAGE", "offset" to "${page * PAGE}", "field_list" to ISSUE_FIELDS)
            val rows = list(json)
            out += rows.mapNotNull(::issue)
            if (rows.isEmpty() || (page + 1) * PAGE >= (json.int("number_of_total_results") ?: 0)) break
        }
        return out.distinctBy { it.id }.sortedWith(compareBy({ it.number.toDoubleOrNull() ?: Double.MAX_VALUE }, { it.number })).also { issues[volume] = Kept(it) }
    }

    internal fun volume(m: JsonObject): ComicVolume? {
        return ComicVolume(
            m.int("id") ?: return null, m.text("name")?.trim() ?: return null, m.text("start_year")?.let { Regex("(?:18|19|20)\\d{2}").find(it) }?.value?.toInt(),
            m.int("count_of_issues") ?: 0, (m["publisher"] as? JsonObject)?.text("name"), cover(m),
            (m.text("deck") ?: m.text("description"))?.let(::plain)?.ifEmpty { null }, page(m),
        )
    }

    internal fun issue(m: JsonObject): ComicIssue? {
        return ComicIssue(
            m.int("id") ?: return null, m.text("issue_number")?.trim() ?: return null, m.text("name")?.trim(),
            m.text("store_date") ?: m.text("cover_date"), cover(m), page(m),
        )
    }

    /** Titles without a picture get one that says so, which is worse than none. */
    private fun cover(m: JsonObject): String? = (m["image"] as? JsonObject)?.let { it.text("small_url") ?: it.text("medium_url") }
        ?.takeIf { it.startsWith("https://") && "img_broken" !in it && "blank.png" !in it }

    private fun page(m: JsonObject): String? = m.text("site_detail_url")?.takeIf { it.startsWith("$SITE/") }

    /** A description without its markup, and without the lists of collected editions after its first paragraphs. */
    internal fun plain(html: String): String {
        val text = html.substringBefore("<h2").substringBefore("<h3").substringBefore("<h4").substringBefore("<table").ifBlank { html }
        return text.replace(Regex("<br\\s*/?>|</p>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n").take(1_200)
    }

    private fun list(json: JsonObject): List<JsonObject> = (json["results"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private suspend fun get(auth: ComicVineAuth, path: String, vararg query: Pair<String, String>): JsonObject = withContext(Dispatchers.IO) {
        val part = path.substringBefore('/')
        val rest = (restUntil[part] ?: 0L) - System.currentTimeMillis()
        if (rest > 0) throw TrackerBusy((rest / 1000).toInt() + 1)
        val url = (KEYS + path).toHttpUrl().newBuilder().addQueryParameter("api_key", auth.key).addQueryParameter("format", "json")
            .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }.build()
        val (code, text) = client.newCall(Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", "Harbor").build())
            .await { it.code to it.body?.string().orEmpty() }
        val json: JsonElement? = runCatching { Net.json.parseToJsonElement(text) }.getOrNull()
        val status = (json as? JsonObject)?.int("status_code")
        when {
            code == 401 || status == 100 -> throw TrackerSignedOut()
            code == 420 || code == 429 || status == 107 -> {
                restUntil[part] = System.currentTimeMillis() + BUSY * 1000L
                throw TrackerBusy(BUSY)
            }
            code !in 200..299 || status != 1 -> throw IOException("Comic Vine answered $code/$status")
        }
        json!!.jsonObject
    }

    private const val BUSY = 600

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(name: String): Int? = (this[name] as? JsonPrimitive)?.intOrNull
}
