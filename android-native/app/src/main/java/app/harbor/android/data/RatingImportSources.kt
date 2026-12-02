package app.harbor.android.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal fun JsonObject.transferObject(key: String) = this[key] as? JsonObject
internal fun JsonObject.transferInt(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
private fun JsonObject.decimal(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.transferFlag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.transferArray(key: String) = (this[key] as? JsonArray).orEmpty()
private fun JsonObject.positive(key: String) = transferInt(key)?.takeIf { it > 0 }
private val mediaKinds = listOf("movie", "show")
private val animeKinds = listOf("anime", "manga")

private fun JsonObject.ratingIds() = RatingIds(
    imdb = imdbTitleId(text("imdb")), tmdb = positive("tmdb"), kitsu = positive("kitsu"),
    mal = positive("mal"), anilist = positive("anilist"), anidb = positive("anidb"),
)

internal fun parseTrackerRating(source: RatingImportSource, row: JsonObject, kind: String, factor: Double = 1.0): ImportRating? {
    val node = when (source) {
        RatingImportSource.Trakt -> row.transferObject(kind)
        RatingImportSource.Simkl -> row.transferObject("movie") ?: row.transferObject("show") ?: row.transferObject("anime")
        RatingImportSource.AniList -> row.transferObject("media")
        RatingImportSource.Mal -> row.transferObject("node")
        RatingImportSource.MdbList -> row.transferObject(kind) ?: row
        RatingImportSource.Tmdb -> row
        else -> null
    } ?: return null

    val title = when (source) {
        RatingImportSource.AniList -> node.transferObject("title")?.let { names ->
            listOf("english", "userPreferred", "romaji", "native").firstNotNullOfOrNull { names.text(it)?.takeIf(String::isNotEmpty) }
        }
        RatingImportSource.Tmdb -> {
            val (main, fallback) = if (kind == "movie") "title" to "original_title" else "name" to "original_name"
            node.text(main)?.takeIf(String::isNotEmpty) ?: node.text(fallback)
        }
        else -> node.text("title")
    }?.take(300)?.takeIf(String::isNotEmpty) ?: return null

    val raw = when (source) {
        RatingImportSource.Simkl -> row.decimal("user_rating")
        RatingImportSource.AniList -> row.decimal("score")
        RatingImportSource.Mal -> (row.transferObject("list_status") ?: node.transferObject("my_list_status"))?.let(TrackerRatings::malScore)
        RatingImportSource.Tmdb -> row.decimal("rating") ?: row.decimal("account_rating")
        else -> row.decimal("rating")
    }
    val score = importScore(raw, factor) ?: return null
    val ids = when (source) {
        RatingImportSource.AniList -> RatingIds(anilist = node.positive("id"), mal = node.positive("idMal"))
            .takeIf { it.anilist != null || it.mal != null } ?: return null
        RatingImportSource.Mal -> RatingIds(mal = node.positive("id") ?: return null)
        RatingImportSource.Tmdb -> RatingIds(tmdb = node.positive("id") ?: return null)
        else -> node.transferObject("ids")?.ratingIds() ?: RatingIds()
    }
    val animeGenre = source == RatingImportSource.Trakt && "anime" in names(node["genres"]).map { it.trim().lowercase() }
    val type = when {
        kind in animeKinds -> kind
        animeGenre || (source == RatingImportSource.MdbList && (ids.mal != null || ids.kitsu != null)) -> "anime"
        kind == "movie" -> kind
        else -> "series"
    }
    val year = when (source) {
        RatingImportSource.AniList -> node.positive("seasonYear") ?: node.transferObject("startDate")?.positive("year")
        RatingImportSource.Mal -> node.transferObject("start_season")?.positive("year") ?: node.text("start_date")?.take(4)?.toIntOrNull()
        RatingImportSource.Tmdb -> node.text(if (kind == "movie") "release_date" else "first_air_date")?.take(4)?.toIntOrNull()
        else -> node.positive("year")
    }?.takeIf { it in 1800..2200 }
    val poster = when (source) {
        RatingImportSource.Simkl -> node.text("poster")?.takeIf(SIMKL_POSTER::matches)?.let { "https://simkl.in/posters/${it}_m.jpg" }
        RatingImportSource.AniList -> node.transferObject("coverImage")?.let { it.text("extraLarge") ?: it.text("large") }
        RatingImportSource.Mal -> node.transferObject("main_picture")?.let { it.text("large") ?: it.text("medium") }
        RatingImportSource.Tmdb -> node.text("poster_path")?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w500$it" }
        else -> null
    }
    return ImportRating(title, type, score, ids, year, poster)
}

private val SIMKL_POSTER = Regex("[A-Za-z0-9/_-]{1,120}")
internal fun aniListImportScale(format: String?): Pair<String, Double> = when (format?.trim()?.uppercase()) {
    "POINT_10" -> "POINT_10" to 1.0
    "POINT_10_DECIMAL" -> "POINT_10_DECIMAL" to 1.0
    "POINT_5" -> "POINT_5" to 2.0
    "POINT_3" -> "POINT_3" to (10.0 / 3)
    else -> "POINT_100" to 0.1
}

private class RatingCollector(val source: RatingImportSource, val progress: (Int) -> Unit) {
    val out = mutableListOf<ImportRating>()
    private val seen = hashSetOf<Any>()
    var scanned = 0
        private set

    suspend fun page(rows: List<JsonElement>, kind: String, factor: Double = 1.0, rowId: (JsonObject) -> Any? = { null }): Int {
        val parsed = withContext(Net.parseDispatcher) {
            var fresh = 0
            for (entry in rows) {
                val row = entry as? JsonObject ?: continue
                val id = rowId(row)
                if (id != null && !seen.add(kind to id)) continue
                fresh++
                parseTrackerRating(source, row, kind, factor)?.let(out::add)
            }
            fresh
        }
        scanned += parsed
        progress(scanned)
        return parsed
    }
}

internal suspend fun fetchRatingRows(
    source: RatingImportSource,
    repository: Repository,
    apiKey: String,
    tmdb: TmdbImportCredentials?,
    guard: () -> Unit,
    progress: (Int) -> Unit,
): RatingRows {
    val collector = RatingCollector(source, progress)
    when (source) {
        RatingImportSource.Trakt -> collector.trakt(repository, guard)
        RatingImportSource.Simkl -> collector.simkl(repository, guard)
        RatingImportSource.Mal -> collector.mal(repository, guard)
        RatingImportSource.AniList -> collector.aniList(repository, guard)
        RatingImportSource.MdbList -> collector.mdbList(apiKey.trim(), guard)
        RatingImportSource.Tmdb -> collector.tmdb(checkNotNull(tmdb), guard)
        else -> error("This source requires a file.")
    }
    return RatingRows(collector.out, collector.scanned)
}

private suspend fun RatingCollector.trakt(repository: Repository, guard: () -> Unit) {
    for (kind in mediaKinds) {
        for (pageNumber in 1..200) {
            if (pageNumber > 1) delay(250)
            guard()
            val path = "/sync/ratings/${kind}s?extended=full&page=$pageNumber&limit=250"
            val rows = repository.withTrakt {
                guard()
                Net.parseElement(traktCall(Trakt.request(it, path).build())) as JsonArray
            }
            if (page(rows, kind) { it.transferObject(kind)?.transferObject("ids")?.positive("trakt") ?: it.hashCode().toString() } == 0) break
        }
    }
}

private suspend fun RatingCollector.simkl(repository: Repository, guard: () -> Unit) {
    for ((index, kind) in listOf("movie", "show", "anime").withIndex()) {
        if (index > 0) delay(250)
        guard()
        val bucket = if (kind == "anime") kind else "${kind}s"
        val data = repository.withSimkl {
            guard()
            Net.parseObject(Simkl.send(Simkl.request(it, "/sync/ratings/$bucket/1,2,3,4,5,6,7,8,9,10").build()))
        }
        page(data.transferArray(bucket), kind)
    }
}

private suspend fun RatingCollector.mal(repository: Repository, guard: () -> Unit) {
    for (kind in animeKinds) {
        var offset = 0
        val fields = if (kind == "anime") "list_status,start_season,start_date" else "list_status,start_date"
        val end = "https://api.myanimelist.net/v2/users/@me/${kind}list"
        for (pageNumber in 1..500) {
            if (pageNumber > 1 || kind == "manga") delay(700)
            val query = "$end?fields=$fields&nsfw=true&limit=1000&offset=$offset"
            val data = retryImportRead(2000, exponential = true) {
                guard()
                repository.withMal {
                    guard()
                    val request = Request.Builder().url(query).header("Authorization", "Bearer ${it.accessToken}")
                    Net.parseObject(Net.call(request.build()))
                }
            }
            val rows = data.transferArray("data")
            page(rows, kind) { it.transferObject("node")?.positive("id") }
            if (rows.isEmpty() || data.transferObject("paging")?.text("next").isNullOrBlank()) break
            if (pageNumber == 500) throw RatingImportProblem("MyAnimeList kept paging past 500 pages of your $kind list. Import stopped.")
            offset += rows.size
        }
    }
}

private const val ANI_VIEWER = "{Viewer{id mediaListOptions{scoreFormat} statistics{anime{count} manga{count}}}}"
private const val ANI_COLLECTION = "query(\$id:Int!,\$type:MediaType!,\$chunk:Int!,\$format:ScoreFormat){" +
    "MediaListCollection(userId:\$id,type:\$type,chunk:\$chunk,perChunk:500){hasNextChunk lists{entries{score(format:\$format)" +
    " media{id idMal title{english userPreferred romaji native} coverImage{extraLarge large} seasonYear startDate{year}}}}}}"

private suspend fun RatingCollector.aniList(repository: Repository, guard: () -> Unit) {
    val auth = repository.trackers.value.anilist?.takeIf { it.accessToken != null }
        ?: throw RatingImportProblem("AniList is not connected. Connect your AniList account in Settings.")
    guard()
    val viewer = HeroTrackerActions.anilist(auth, ANI_VIEWER, buildJsonObject {}).transferObject("Viewer")
    val id = viewer?.positive("id") ?: throw RatingImportProblem("AniList rejected your session. Reconnect your AniList account in Settings.")
    val (format, factor) = aniListImportScale(viewer.transferObject("mediaListOptions")?.text("scoreFormat"))
    for (kind in animeKinds) {
        if (viewer.transferObject("statistics")?.transferObject(kind)?.transferInt("count") == 0) continue
        for (chunk in 1..40) {
            if (chunk > 1 || kind == "manga") delay(2000)
            guard()
            check(repository.trackers.value.anilist?.accessToken == auth.accessToken)
            val data = HeroTrackerActions.anilist(auth, ANI_COLLECTION, buildJsonObject {
                put("id", id)
                put("type", kind.uppercase())
                put("chunk", chunk)
                put("format", format)
            }).transferObject("MediaListCollection") ?: break
            val rows = data.transferArray("lists").flatMap { (it as? JsonObject)?.transferArray("entries").orEmpty() }
            page(rows, kind, factor) { it.transferObject("media")?.positive("id") }
            if (data.transferFlag("hasNextChunk") != true) break
            if (chunk == 40) throw RatingImportProblem("AniList kept paging past 40 chunks of your $kind list. Import stopped.")
        }
    }
}

private suspend fun RatingCollector.mdbList(apiKey: String, guard: () -> Unit) {
    var offset = 0
    for (pageNumber in 1..60) {
        if (pageNumber > 1) delay(250)
        guard()
        val url = "https://api.mdblist.com/sync/ratings".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", apiKey).addQueryParameter("offset", offset.toString()).addQueryParameter("limit", "1000").build()
        val data = try {
            Net.parseObject(Net.call(Request.Builder().url(url).build()))
        } catch (error: Net.HttpError) {
            throw RatingImportProblem(when (error.code) {
                401, 403 -> "MDBList rejected your API key. Copy a fresh key from mdblist.com/preferences and try again."
                429 -> "MDBList daily API limit reached. Wait for your quota to reset, then run the import again."
                404 -> "MDBList ratings sync is unavailable."
                else -> "MDBList request failed with status ${error.code}."
            })
        }
        if (!data.text("error").isNullOrBlank()) throw RatingImportProblem("MDBList returned an error. Check your API key and try again.")
        val pagination = data.transferObject("pagination")
        if (pagination?.transferInt("offset")?.let { it != offset } == true) break
        var gained = 0
        for (kind in mediaKinds) {
            gained += page(data.transferArray("${kind}s"), kind) { entry ->
                val node = entry.transferObject(kind) ?: entry
                node.transferObject("ids")?.let { ids -> listOf("imdb", "tmdb", "tvdb", "trakt", "kitsu", "mal", "mdblist").map(ids::text) }
                    ?.takeIf { values -> values.any { !it.isNullOrBlank() } } ?: (node.text("title") to node.text("year"))
            }
        }
        val rows = listOf("movies", "shows", "seasons", "episodes").sumOf { data.transferArray(it).size }
        if (rows == 0 || !(pagination?.transferFlag("has_more") ?: (rows >= 1000 && gained > 0))) break
        offset += minOf(rows, 1000)
    }
}

internal class TmdbImportCredentials(val apiKey: String?, val bearer: String?, val sessionId: String?) {
    companion object {
        private val token = Regex("[A-Za-z0-9._-]{20,}")
        private val api = Regex("[0-9a-f]{32}", RegexOption.IGNORE_CASE)
        private val session = Regex("[0-9a-f]{40}", RegexOption.IGNORE_CASE)
        private val jwt = Regex("ey[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}")

        fun parse(first: String, second: String): TmdbImportCredentials {
            val tokens = token.findAll("$first $second").map { it.value }.toList()
            val credentials = TmdbImportCredentials(tokens.firstOrNull(api::matches), tokens.firstOrNull(jwt::matches), tokens.firstOrNull(session::matches))
            if (credentials.bearer == null && (credentials.apiKey == null || credentials.sessionId == null)) {
                throw RatingImportProblem("Paste your TMDB API key and session ID, or a v4 access token you approved from your own account.")
            }
            return credentials
        }
    }
}

private suspend fun TmdbImportCredentials.request(path: String, body: JsonObject? = null, query: HttpUrl.Builder.() -> Unit = {}): JsonObject {
    val url = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder().apply {
        apiKey?.let { addQueryParameter("api_key", it) }
        query()
    }.build()
    val request = Request.Builder().url(url).header("Accept", "application/json").apply {
        bearer?.let { header("Authorization", "Bearer $it") }
        body?.let { post(it.toString().toRequestBody("application/json".toMediaType())) }
    }.build()
    return try {
        retryImportRead(800) { Net.parseObject(Net.call(request)) }
    } catch (error: Net.HttpError) {
        if (error.code in listOf(401, 403)) throw RatingImportProblem("TMDB rejected these credentials. Generate a fresh session ID or approve a new v4 access token.")
        throw RatingImportProblem("TMDB request failed (HTTP ${error.code}). Try again in a minute.")
    }
}

private suspend fun RatingCollector.tmdb(credentials: TmdbImportCredentials, guard: () -> Unit) {
    guard()
    val session = credentials.sessionId ?: credentials.request(
        "authentication/session/convert/4",
        buildJsonObject { put("access_token", credentials.bearer) },
    ).text("session_id") ?: throw RatingImportProblem("TMDB rejected these credentials.")
    guard()
    val account = credentials.request("account") { addQueryParameter("session_id", session) }.positive("id")
        ?: throw RatingImportProblem("TMDB rejected these credentials.")
    for (kind in mediaKinds) {
        val category = if (kind == "movie") "movies" else "tv"
        for (pageNumber in 1..500) {
            if (pageNumber > 1) delay(60)
            guard()
            val data = credentials.request("account/$account/rated/$category") {
                addQueryParameter("session_id", session)
                addQueryParameter("page", pageNumber.toString())
                addQueryParameter("sort_by", "created_at.asc")
            }
            val rows = data.transferArray("results")
            page(rows, kind) { it.positive("id") }
            if (rows.isEmpty() || pageNumber >= (data.positive("total_pages") ?: 1)) break
        }
    }
}

internal suspend fun tmdbImportImdb(credentials: TmdbImportCredentials, row: ImportRating): String? {
    val kind = if (row.type == "movie") "movie" else "tv"
    return imdbTitleId(credentials.request("$kind/${row.ids.tmdb}/external_ids").text("imdb_id"))
}

private suspend fun <T> retryImportRead(base: Long, exponential: Boolean = false, read: suspend () -> T): T {
    for (attempt in 1..3) {
        try {
            return read()
        } catch (error: Net.HttpError) {
            if (attempt == 3 || (error.code != 429 && error.code !in 500..599)) throw error
            delay(base * if (exponential) (1 shl (attempt - 1)) else attempt)
        }
    }
    error("Retry loop ended without a response.")
}
