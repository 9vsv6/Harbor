package app.harbor.android.data

import android.text.Html
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

@kotlinx.serialization.Serializable
data class TraktComment(
    val id: Long,
    val text: String,
    val spoiler: Boolean,
    val review: Boolean,
    val likes: Int,
    val replies: Int,
    val date: String?,
    val rating: Int?,
    val user: String,
    val avatar: String?,
    val username: String? = null,
    val createdAt: String? = null,
)

data class LetterboxdReview(
    val author: String,
    val avatar: String?,
    val rating: String?,
    val text: String,
    val spoiler: Boolean,
    val likes: Int,
    val date: String?,
    val url: String,
)

data class LetterboxdFilm(val url: String, val average: String?, val reviews: List<LetterboxdReview>)

/**
 * Harbor's community sections on title pages: Trakt comments (lib/trakt/comments.ts) and
 * Letterboxd's popular reviews (lib/letterboxd/reviews.ts, read off the film page).
 */
object Reviews {
    /** Harbor's own Trakt app, used read-only when you haven't connected Trakt with yours. */
    private const val HARBOR_TRAKT_CLIENT = "71ef7ea86333eab031c8830f8200df1f2f16ef9a3335a67470be4950ac80b925"

    private val traktCache = mutableMapOf<String, List<TraktComment>>()

    suspend fun trakt(imdb: String, movie: Boolean, clientId: String?): List<TraktComment> {
        val key = "$imdb:$movie"
        traktCache[key]?.let { return it }
        val kind = if (movie) "movies" else "shows"
        fun load(sort: String) = Request.Builder()
            .url("https://api.trakt.tv/$kind/$imdb/comments/$sort?extended=images&page=1&limit=20")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId?.takeIf { it.isNotBlank() } ?: HARBOR_TRAKT_CLIENT)
            .build()
        // Trakt sometimes answers "likes" with an empty page; newest still has them.
        val list = parse(runCatching { Net.call(load("likes")) }.getOrNull())
            .ifEmpty { parse(runCatching { Net.call(load("newest")) }.getOrNull()) }
        traktCache[key] = list
        return list
    }

    suspend fun episode(imdb: String, season: Int, episode: Int, clientId: String?, page: Int, sort: String): List<TraktComment> {
        require(imdb.matches(Regex("tt\\d+")) && season >= 0 && episode > 0 && page > 0)
        return parse(Net.call(Request.Builder().url("https://api.trakt.tv/shows/$imdb/seasons/$season/episodes/$episode/comments/$sort?extended=images&page=$page&limit=25")
            .header("trakt-api-version", "2").header("trakt-api-key", clientId?.takeIf { it.isNotBlank() } ?: HARBOR_TRAKT_CLIENT).build()))
    }

    internal fun publicTrakt(clientId: String?) =
        TrackerAuth(clientId?.takeIf { it.isNotBlank() } ?: HARBOR_TRAKT_CLIENT)

    internal suspend fun traktTitle(auth: TrackerAuth, target: TraktCommentApi.Title, sort: String? = null, page: Int = 1): List<TraktComment> {
        require(page > 0 && (sort == null || sort in setOf("likes", "newest", "oldest")))
        val kind = target.kind
        val id = target.imdb ?: run {
            val path = "/search/tmdb/${target.tmdb}?type=$kind"
            val matches = Net.parseElement(traktCall(Trakt.request(auth, path).build())) as JsonArray
            matches.firstNotNullOfOrNull { row ->
                (row as? JsonObject)?.get(kind)?.objectOrNull()?.get("ids")?.objectOrNull()
                    ?.get("trakt")?.jsonPrimitive?.longOrNull?.takeIf { it > 0 }
            }?.toString() ?: return emptyList()
        }
        suspend fun load(selectedSort: String): List<TraktComment> {
            val path = "/${kind}s/$id/comments/$selectedSort?extended=images&page=$page&limit=20"
            val rows = Net.parseElement(traktCall(Trakt.request(auth, path).build())) as JsonArray
            return TraktCommentApi.parseComments(rows)
        }
        // PC lib/trakt/comments.ts: explicit sorting and twenty comments per page.
        return if (sort != null) load(sort) else load("likes").ifEmpty { load("newest") }
    }

    private fun parse(body: String?): List<TraktComment> {
        val array = body?.let { runCatching { Net.json.parseToJsonElement(it) as? JsonArray }.getOrNull() } ?: return emptyList()
        return TraktCommentApi.parseComments(array)
    }


    private val letterboxdCache = mutableMapOf<String, LetterboxdFilm>()

    private val articleSplit = Regex("""<article class="production-viewing""")
    private val author = Regex("""class="displayname">([^<]+)<""")
    private val avatar = Regex("""<a class="avatar[^"]*"[^>]*>\s*<img src="([^"]+)"""")
    private val rating = Regex("""inline-rating">\s*<svg[^>]*aria-label="([^"]+)"""")
    private val body = Regex("""js-review-body[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val likes = Regex("""data-count="(\d+)"""")
    private val date = Regex("""<time[^>]*datetime="([^"]+)"""")
    private val link = Regex("""href="(/[^"]+/film/[^"]+/)" class="context"""")
    private val average = Regex("""name="twitter:data2" content="([\d.]+) out of 5"""")
    private val slug = Regex("""letterboxd\.com/film/([^/"'?\s#]+)""")

    /** A page of letterboxd.com, or null when the site doesn't hand it over. */
    private suspend fun letterboxdPage(url: String): String? = runCatching {
        Net.call(
            Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                .build(),
        )
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.takeUnless { "Just a moment..." in it || "__cf_chl_opt" in it }

    private fun letterboxdReviews(page: String, pageUrl: String) = page.split(articleSplit).drop(1).mapNotNull { art ->
        val raw = body.find(art)?.groupValues?.get(1) ?: return@mapNotNull null
        val text = Html.fromHtml(raw.replace(Regex("</p>\\s*<p>"), "<br><br>"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
        if (text.isEmpty()) return@mapNotNull null
        LetterboxdReview(
            author = author.find(art)?.groupValues?.get(1)?.trim().orEmpty(),
            avatar = avatar.find(art)?.groupValues?.get(1),
            rating = rating.find(art)?.groupValues?.get(1),
            text = text,
            spoiler = "This review may contain spoilers" in art,
            likes = likes.find(art)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            date = date.find(art)?.groupValues?.get(1)?.take(10),
            url = link.find(art)?.groupValues?.get(1)?.let { "https://letterboxd.com$it" } ?: pageUrl,
        )
    }

    /** The film page by IMDb id: its average and the popular reviews it shows. */
    suspend fun letterboxd(imdb: String): LetterboxdFilm? {
        letterboxdCache[imdb]?.let { return it }
        val page = letterboxdPage("https://letterboxd.com/imdb/$imdb/") ?: return null
        val filmUrl = slug.find(page)?.groupValues?.get(1)?.let { "https://letterboxd.com/film/$it/" } ?: "https://letterboxd.com/imdb/$imdb/"
        return LetterboxdFilm(filmUrl, average.find(page)?.groupValues?.get(1), letterboxdReviews(page, filmUrl)).also { letterboxdCache[imdb] = it }
    }

    /** Where the reviews by people [username] follows are, for a film page; null when either isn't usable. */
    internal fun letterboxdFriendsUrl(username: String, filmUrl: String): String? {
        val name = username.trim().removePrefix("@").takeIf { Regex("[A-Za-z0-9_]{2,15}").matches(it) } ?: return null
        return slug.find(filmUrl)?.groupValues?.get(1)?.let { "https://letterboxd.com/$name/friends/film/$it/reviews/" }
    }

    /** reviews.ts fetchLetterboxdFriendsReviews; null when Letterboxd couldn't be read. */
    suspend fun letterboxdFriends(username: String, filmUrl: String): List<LetterboxdReview>? {
        val url = letterboxdFriendsUrl(username, filmUrl) ?: return null
        return letterboxdPage(url)?.let { letterboxdReviews(it, url) }
    }
}
