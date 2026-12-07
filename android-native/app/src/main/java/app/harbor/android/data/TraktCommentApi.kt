package app.harbor.android.data

import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

internal object TraktCommentApi {
    private val jsonType = "application/json".toMediaType()
    private val imdbPattern = Regex("tt[0-9]+")
    private val words = Regex("\\S+")
    private val errorPrefix = Regex("^\\w+\\s*-\\s*")
    private const val REVIEW_WORDS = 200
    const val MIN_WORDS = 5

    data class Title(val movie: Boolean, val imdb: String?, val tmdb: Int?) {
        val kind get() = if (movie) "movie" else "show"
        val ids get() = buildJsonObject {
            imdb?.let { put("imdb", it) }
            tmdb?.let { put("tmdb", it) }
        }
    }

    fun title(meta: Meta, imdb: String?, tmdb: Int?): Title? {
        if (meta.type != "movie" && meta.type != "series") return null
        val imdbId = (imdb ?: meta.id.substringBefore(':')).takeIf(imdbPattern::matches)
        val tmdbId = tmdb?.takeIf { it > 0 } ?: Scrobble.of(meta.id, meta.type, meta.id, null, null)?.tmdb
        if (imdbId == null && tmdbId == null) return null
        return Title(meta.type == "movie", imdbId, tmdbId)
    }

    fun wordCount(text: String): Int = words.findAll(text).count()

    fun postBody(kind: String, ids: JsonObject, text: String, spoiler: Boolean): JsonObject {
        require(kind in setOf("movie", "show", "episode") && ids.isNotEmpty())
        return buildJsonObject {
            put("comment", validatedText(text))
            put("spoiler", spoiler)
            put("review", false) // Trakt marks comments of at least 200 words as reviews.
            put("share", false)
            put(kind, buildJsonObject { put("ids", ids) })
        }
    }

    fun replyBody(text: String, spoiler: Boolean): JsonObject = buildJsonObject {
        put("comment", validatedText(text))
        put("spoiler", spoiler)
    }

    private fun validatedText(text: String): String {
        require(wordCount(text) >= MIN_WORDS) { "Comments must be at least 5 words." }
        return text.trim()
    }

    fun isReview(text: String) = wordCount(text) >= REVIEW_WORDS

    fun parseComment(row: JsonObject): TraktComment? {
        val id = (row["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return null
        val text = row.text("comment")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val user = row["user"] as? JsonObject
        val username = user?.text("username")?.takeIf { it.isNotBlank() }
        return TraktComment(
            id = id,
            text = text,
            spoiler = (row["spoiler"] as? JsonPrimitive)?.booleanOrNull == true,
            review = (row["review"] as? JsonPrimitive)?.booleanOrNull == true,
            likes = (row["likes"] as? JsonPrimitive)?.intOrNull ?: 0,
            replies = (row["replies"] as? JsonPrimitive)?.intOrNull ?: 0,
            date = row.text("created_at")?.take(10),
            createdAt = row.text("created_at"),
            rating = ((row["user_stats"] as? JsonObject)?.get("rating") as? JsonPrimitive)?.intOrNull
                ?: (row["user_rating"] as? JsonPrimitive)?.intOrNull,
            user = user?.text("name")?.takeIf { it.isNotBlank() } ?: username ?: "Trakt user",
            avatar = (((user?.get("images") as? JsonObject)?.get("avatar")) as? JsonObject)?.text("full"),
            username = username,
        )
    }

    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull

    fun parseComments(body: JsonArray) = body.mapNotNull { (it as? JsonObject)?.let(::parseComment) }

    fun likedIds(body: JsonArray): List<Long> = body.mapNotNull { item ->
        val comment = (item as? JsonObject)?.get("comment") as? JsonObject
        (comment?.get("id") as? JsonPrimitive)?.longOrNull
    }

    fun errorMessage(error: Exception, fallback: String): String = when (error) {
        is Net.HttpError -> apiError(error.code, error.body)
        is IOException -> "Network error"
        is IllegalStateException -> error.message ?: fallback
        else -> fallback
    }

    fun apiError(status: Int, body: String): String {
        val response = runCatching { Net.json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        if (response == null) return "HTTP $status: " + body.take(100).ifBlank { "(empty body)" }
        val errors = response["errors"] as? JsonObject
        val first = errors?.values?.firstNotNullOfOrNull { value ->
            val entry = if (value is JsonArray) value.firstOrNull() else value
            (entry as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }
        return (first ?: response.text("error_description") ?: response.text("error") ?: "HTTP $status")
            .replaceFirst(errorPrefix, "")
    }

    suspend fun episodeIds(auth: TrackerAuth, imdb: String, season: Int, episode: Int): JsonObject {
        require(imdbPattern.matches(imdb) && season >= 0 && episode > 0)
        val path = "/shows/$imdb/seasons/$season/episodes/$episode"
        val body = Net.parseObject(traktCall(Trakt.request(auth, path).build()))
        return checkNotNull(episodeSubjectIds(body, season, episode)) { "Trakt identity unavailable." }
    }

    fun episodeSubjectIds(body: JsonObject, season: Int, episode: Int): JsonObject? {
        if ((body["season"] as? JsonPrimitive)?.intOrNull != season ||
            (body["number"] as? JsonPrimitive)?.intOrNull != episode) return null
        val ids = body["ids"] as? JsonObject ?: return null
        return buildJsonObject {
            (ids["trakt"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }?.let { put("trakt", it) }
            (ids["tmdb"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }?.let { put("tmdb", it) }
            ids.text("imdb")?.takeIf(imdbPattern::matches)?.let { put("imdb", it) }
        }.takeIf { it.isNotEmpty() }
    }

    suspend fun username(auth: TrackerAuth): String? {
        val response = Net.parseObject(traktCall(Trakt.request(auth, "/users/settings").build()))
        return (response["user"] as? JsonObject)?.text("username")
    }

    suspend fun likedComments(auth: TrackerAuth): Set<Long> = buildSet {
        var page = 1
        do {
            val path = "/users/likes/comments?page=$page&limit=100"
            val rows = Net.parseElement(traktCall(Trakt.request(auth, path).build())) as JsonArray
            val ids = withContext(Net.parseDispatcher) { likedIds(rows) }
            addAll(ids)
            page++
        } while (rows.size == 100)
    }

    suspend fun replies(auth: TrackerAuth, id: Long): List<TraktComment> {
        val path = "/comments/$id/replies?extended=images"
        val body = Net.parseElement(traktCall(Trakt.request(auth, path).build())) as JsonArray
        return withContext(Net.parseDispatcher) { parseComments(body) }
    }

    suspend fun post(auth: TrackerAuth, body: JsonObject, parent: Long? = null): TraktComment {
        val path = if (parent == null) "/comments?extended=images" else "/comments/$parent/replies?extended=images"
        val request = Trakt.request(auth, path).post(body.toString().toRequestBody(jsonType)).build()
        return checkNotNull(parseComment(Net.parseObject(traktCall(request)))) { "Could not read the posted comment." }
    }

    suspend fun setLiked(auth: TrackerAuth, id: Long, like: Boolean) {
        val request = Trakt.request(auth, "/comments/$id/like")
        if (like) request.post(ByteArray(0).toRequestBody()) else request.delete()
        traktCall(request.build())
    }

    suspend fun delete(auth: TrackerAuth, id: Long) {
        traktCall(Trakt.request(auth, "/comments/$id").delete().build())
    }
}
