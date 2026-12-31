package app.harbor.android.data

import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal object TrackerRatings {
    private val jsonType = "application/json".toMediaType()

    fun syncPath(score: Int?) = if (score == null) "/sync/ratings/remove" else "/sync/ratings"

    fun syncPayload(bucket: String, ids: JsonObject, score: Int?): JsonObject {
        require(score == null || score in 1..10)
        return buildJsonObject {
            putJsonArray(bucket) {
                add(buildJsonObject {
                    put("ids", ids)
                    score?.let { put("rating", it) }
                })
            }
        }
    }

    private fun score(entry: JsonObject?, key: String, max: Int): Int? =
        entry?.get(key)?.jsonPrimitive?.intOrNull?.takeIf { it in 1..max }

    private fun sameIds(entry: JsonObject?, target: JsonObject): Boolean =
        target.any { (key, value) -> entry?.string(key) == value.jsonPrimitive.content }

    fun simklScore(data: JsonObject, bucket: String, ids: JsonObject): Int? {
        fun inBucket(key: String, vararg nodes: String): Int? =
            (data[key] as? JsonArray)?.firstNotNullOfOrNull { element ->
                val entry = element.objectOrNull ?: return@firstNotNullOfOrNull null
                val node = nodes.firstNotNullOfOrNull { entry[it].objectOrNull }
                if (sameIds(node?.get("ids").objectOrNull, ids)) score(entry, "rating", 10) else null
            }

        val primary = if (bucket == "movies") inBucket("movies", "movie") else inBucket("shows", "show")
        return primary ?: inBucket("anime", "anime", "show", "movie")
    }

    suspend fun readSimkl(auth: TrackerAuth, bucket: String, ids: JsonObject): Double? {
        val response = Simkl.send(Simkl.request(auth, "/sync/ratings").build())
        val data = Net.parseObject(response)
        return withContext(Net.parseDispatcher) { simklScore(data, bucket, ids)?.toDouble() }
    }

    suspend fun writeSimkl(auth: TrackerAuth, bucket: String, ids: JsonObject, score: Int?) {
        val body = syncPayload(bucket, ids, score).toString().toRequestBody(jsonType)
        val response = Simkl.send(Simkl.request(auth, syncPath(score)).post(body).build())
        if (response.isNotBlank()) checkMatched(Net.parseObject(response))
    }

    private fun checkMatched(response: JsonObject) {
        val missing = response["not_found"] ?: return
        check(missing is JsonObject && missing.values.all { it is JsonArray && it.isEmpty() }) {
            "Provider could not identify the requested content."
        }
    }

    fun traktTmdbId(results: JsonArray, kind: String, imdbId: String): Int? =
        results.firstNotNullOfOrNull { result ->
            val ids = result.objectOrNull?.get(kind).objectOrNull?.get("ids").objectOrNull
            if (ids?.string("imdb") != imdbId) null else ids["tmdb"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        }

    suspend fun resolveTrakt(auth: TrackerAuth, meta: Meta, imdbId: String?, knownTmdbId: Int?): Int? {
        val kind = if (meta.type == "movie") "movie" else "show"
        knownTmdbId?.takeIf { it > 0 }?.let { return it }
        val prefix = if (kind == "movie") "tmdb:movie:" else "tmdb:tv:"
        meta.id.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        val imdb = imdbId?.takeIf { it.matches(Regex("tt[0-9]+")) } ?: return null
        val response = traktCall(Trakt.request(auth, "/search/imdb/$imdb?type=$kind").build())
        return traktTmdbId(Net.parseElement(response) as JsonArray, kind, imdb)
    }

    suspend fun resolveTraktEpisode(auth: TrackerAuth, imdbId: String, season: Int, episode: Int): Int? {
        require(imdbId.matches(Regex("tt[0-9]+")) && season >= 0 && episode > 0)
        val path = "/shows/$imdbId/seasons/$season/episodes/$episode?extended=full"
        return traktEpisodeTmdbId(Net.parseObject(traktCall(Trakt.request(auth, path).build())), season, episode)
    }

    fun traktEpisodeTmdbId(data: JsonObject, season: Int, episode: Int): Int? {
        if (data["season"]?.jsonPrimitive?.intOrNull != season || data["number"]?.jsonPrimitive?.intOrNull != episode) return null
        return data["ids"].objectOrNull?.get("tmdb")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
    }

    fun traktScore(data: JsonArray, bucket: String, tmdbId: Int): Int? {
        val node = when (bucket) {
            "movies" -> "movie"
            "episodes" -> "episode"
            else -> "show"
        }
        return data.firstNotNullOfOrNull { element ->
            val entry = element.objectOrNull ?: return@firstNotNullOfOrNull null
            val ids = entry[node].objectOrNull?.get("ids").objectOrNull
            if (ids?.get("tmdb")?.jsonPrimitive?.intOrNull == tmdbId) score(entry, "rating", 10) else null
        }
    }

    suspend fun readTrakt(auth: TrackerAuth, bucket: String, tmdbId: Int): Double? {
        val response = traktCall(Trakt.request(auth, "/sync/ratings/$bucket?tmdb=$tmdbId").build())
        return traktScore(Net.parseElement(response) as JsonArray, bucket, tmdbId)?.toDouble()
    }

    suspend fun writeTrakt(auth: TrackerAuth, bucket: String, tmdbId: Int, score: Int?) {
        val ids = buildJsonObject { put("tmdb", tmdbId) }
        val body = syncPayload(bucket, ids, score).toString().toRequestBody(jsonType)
        val response = traktCall(Trakt.request(auth, syncPath(score)).post(body).build())
        if (response.isNotBlank()) checkMatched(Net.parseObject(response))
    }

    fun aniListScore(entry: JsonObject?): Double? =
        entry?.get("score")?.jsonPrimitive?.doubleOrNull?.takeIf { it in 1.0..100.0 }?.div(10.0)

    fun aniListScoreVariables(mediaId: Int, rating: Int?): JsonObject {
        require(rating == null || rating in 1..10)
        return buildJsonObject {
            put("id", mediaId)
            put("score", (rating ?: 0) * 10)
        }
    }

    suspend fun writeAniList(auth: TrackerAuth, mediaId: Int, rating: Int?) {
        val data = HeroTrackerActions.anilist(
            auth,
            "mutation(\$id:Int!,\$score:Int!){SaveMediaListEntry(mediaId:\$id,scoreRaw:\$score){id score(format:POINT_100)}}",
            aniListScoreVariables(mediaId, rating),
        )
        val entry = data["SaveMediaListEntry"].objectOrNull
        check(entry?.get("score")?.jsonPrimitive?.doubleOrNull == (rating ?: 0) * 10.0) {
            "The action could not be completed."
        }
    }

    fun malScore(entry: JsonObject?): Double? = score(entry, "score", 10)?.toDouble()

    fun malScoreForm(rating: Int?): FormBody {
        require(rating == null || rating in 1..10)
        return FormBody.Builder().add("score", (rating ?: 0).toString()).build()
    }

    suspend fun writeMal(auth: TrackerAuth, mediaId: Int, rating: Int?) {
        val response = Net.call(Request.Builder().url("https://api.myanimelist.net/v2/anime/$mediaId/my_list_status")
            .header("Authorization", "Bearer ${auth.accessToken}")
            .patch(malScoreForm(rating)).build())
        check(Net.parseObject(response)["score"]?.jsonPrimitive?.intOrNull == (rating ?: 0)) {
            "The action could not be completed."
        }
    }
}
