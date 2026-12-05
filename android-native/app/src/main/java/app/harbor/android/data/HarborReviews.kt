package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.Locale

/** PC's title review hub and rating contract, sharing the Harbor account transport. */
object HarborReviews {
    const val REVIEW_MAX = 4000
    const val COMMENT_MAX = 280

    data class Target(val itemKey: String, val mediaType: String, val title: String, val poster: String?, val aliases: List<String>)
    data class Rating(
        val id: String?, val author: HarborSocial.Author, val score: Double, val text: String?,
        val spoiler: Boolean, val at: String, val likes: Int, val liked: Boolean, val comments: Int,
        val match: Double? = null,
    )
    data class Snapshot(val ratings: List<Rating>, val complete: Boolean = true)
    data class OwnRating(val itemKey: String, val score: Double, val review: String, val spoiler: Boolean)
    enum class Sort(val label: String) {
        RECENT("Most recent"), LIKED("Most liked"), COMMENTED("Most comments"), HIGHEST("Highest rated"), LOWEST("Lowest rated")
    }

    fun target(meta: Meta, imdb: String? = null, tmdb: Int? = null): Target {
        val type = when {
            meta.type in setOf("anime", "manga") -> meta.type
            AnimeDetect.isAnime(meta) -> "anime"
            meta.type == "movie" -> "movie"
            else -> "series"
        }
        // Only verified aliases of movies/shows belong in the same rating pool.
        val aliases = buildList {
            add(meta.id)
            if (type == "movie" || type == "series") {
                imdb?.takeIf { it.matches(Regex("tt\\d+")) }?.let(::add)
                tmdb?.takeIf { it > 0 }?.let { add("tmdb:${if (type == "movie") "movie" else "tv"}:$it") }
            }
        }.distinct()
        return Target(meta.id, type, meta.name.take(300), meta.poster, aliases)
    }

    suspend fun resolveTarget(repository: Repository, target: Target): Target {
        if (target.mediaType !in setOf("movie", "series") || target.aliases.size > 1) return target
        val key = repository.tmdbKey.value ?: return target
        val alias = attempt { Tmdb.posterAltId(key, Meta(target.itemKey, target.mediaType, target.title)) }.getOrNull()
        return if (alias == null) target else target.copy(aliases = (target.aliases + alias).distinct())
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.obj(key: String) = this[key] as? JsonObject
    private fun JsonObject.rows(key: String) = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    internal fun parseHub(row: JsonObject): Rating? {
        val author = HarborSocial.author(row.obj("author")) ?: return null
        val score = row.num("score")?.takeIf { it.isFinite() && it in 0.5..10.0 } ?: return null
        return Rating(row.str("id"), author, score, row.str("review")?.trim()?.takeIf { it.isNotEmpty() },
            row.bool("spoiler"), row.str("updatedAt") ?: row.str("createdAt").orEmpty(),
            row.obj("reactions")?.num("count")?.toInt() ?: 0, row.obj("reactions")?.let { it.bool("viewerReacted") || it.bool("mine") } == true,
            row.obj("comments")?.num("count")?.toInt() ?: 0, row.obj("match")?.num("score"))
    }

    internal fun timestamp(value: String): Long = runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0)

    internal fun merge(ratings: List<Rating>, self: String?): List<Rating> = ratings
        .filterNot { it.author.handle.equals(self, ignoreCase = true) }
        .sortedByDescending { timestamp(it.at) }.distinctBy { it.author.handle.lowercase(Locale.ROOT) }

    fun sorted(ratings: List<Rating>, sort: Sort, withReview: Boolean): List<Rating> {
        val recent = compareByDescending<Rating> { timestamp(it.at) }
        val order = when (sort) {
            Sort.RECENT -> recent
            Sort.LIKED -> compareByDescending<Rating> { it.likes }.then(recent)
            Sort.COMMENTED -> compareByDescending<Rating> { it.comments }.then(recent)
            Sort.HIGHEST -> compareByDescending<Rating> { it.score }.then(recent)
            Sort.LOWEST -> compareBy<Rating> { it.score }.then(recent)
        }
        return ratings.filter { !withReview || !it.text.isNullOrBlank() }.sortedWith(order)
    }

    /** Guard responses as well as writes when the active app profile or Harbor account changes. */
    suspend fun <T> session(repository: Repository, block: suspend (String?) -> T): T {
        val profile = repository.loadedProfileId
        val account = repository.accounts.harbor.value?.user?.id
        fun guard() {
            check(profile == repository.loadedProfileId && account == repository.accounts.harbor.value?.user?.id) { "Account changed. Reopen reviews." }
        }
        val result = if (account == null) block(null) else repository.accounts.withHarbor(
            renewOn = { (it as? HarborSocial.ApiError)?.status == 401 },
        ) { s -> guard(); block(s.token) }
        guard()
        return result
    }

    private suspend fun request(repository: Repository, method: String, path: String, body: JsonObject? = null): JsonObject =
        session(repository) { token -> HarborSocial.call(method, path, token, body) as? JsonObject ?: error("Harbor sent an unreadable response.") }

    suspend fun load(repository: Repository, target: Target, friends: Boolean): Snapshot {
        val self = repository.accounts.harbor.value?.user?.handle
        if (friends && repository.accounts.harbor.value == null) return Snapshot(emptyList())
        try {
            val ratings = mutableListOf<Rating>()
            for (id in target.aliases) {
                var cursor: String? = null
                val seen = mutableSetOf<String>()
                do {
                    val path = buildString {
                        append("/social/reviews?contentType=${HarborSocial.enc(target.mediaType)}&contentId=${HarborSocial.enc(id)}")
                        append("&scope=${if (friends) "friends" else "all"}&sort=newest&limit=50")
                        if (repository.accounts.harbor.value != null) append("&includeMatch=1")
                        cursor?.let { append("&cursor=${HarborSocial.enc(it)}") }
                    }
                    val page = request(repository, "GET", path)
                    ratings += page.rows("items").filter { it.str("contentType") == target.mediaType && it.str("contentId") in target.aliases }.mapNotNull(::parseHub)
                    cursor = page.str("nextCursor")?.takeIf { it.isNotBlank() }
                    check(cursor == null || seen.add(cursor)) { "Harbor repeated a reviews page. Try again." }
                } while (cursor != null)
            }
            return Snapshot(merge(ratings, self))
        } catch (e: HarborSocial.ApiError) {
            if (e.status != 404 && e.status != 405) throw e
        }
        return legacy(repository, target, friends, self)
    }

    /** Older servers expose ratings only through public profile histories, as on PC. */
    private suspend fun legacy(repository: Repository, target: Target, friendsOnly: Boolean, self: String?): Snapshot {
        val authors = linkedMapOf<String, HarborSocial.Author>()
        if (repository.accounts.harbor.value != null) session(repository) { token ->
            HarborPeople.friends(checkNotNull(token)).forEach { f -> authors[f.handle.lowercase(Locale.ROOT)] = HarborSocial.Author(f.handle, f.name, f.avatar, false) }
        }
        if (!friendsOnly) session(repository) { token ->
            HarborPeople.discover("", "newest", token).people.forEach { p -> authors.putIfAbsent(p.handle.lowercase(Locale.ROOT), HarborSocial.Author(p.handle, p.name, p.avatar, p.verified)) }
        }
        val ratings = mutableListOf<Rating>()
        for (group in authors.values.take(40).chunked(4)) coroutineScope {
            ratings += group.map { author -> async {
                val found = mutableListOf<Rating>()
                var cursor: String? = null
                repeat(3) {
                    val page = try {
                        request(repository, "GET", "/social/u/${HarborSocial.enc(author.handle)}/ratings?type=${HarborSocial.enc(target.mediaType)}" +
                            (cursor?.let { "&cursor=${HarborSocial.enc(it)}" } ?: ""))
                    } catch (e: HarborSocial.ApiError) {
                        if (e.status == 403 || e.status == 404) return@async found else throw e
                    }
                    page.rows("items").filter { it.str("itemKey") in target.aliases && it.str("mediaType") == target.mediaType }.forEach { row ->
                        parseHub(JsonObject(row + mapOf("author" to buildJsonObject {
                            put("handle", author.handle); put("displayName", author.name); author.avatar?.let { put("avatarUrl", it) }; put("verified", author.verified)
                        }, "createdAt" to JsonPrimitive(row.str("at").orEmpty()))))?.let { found += it.copy(id = row.str("reviewId") ?: row.str("id")) }
                    }
                    val next = page.str("nextCursor")
                    if (next == null || next == cursor) return@async found
                    cursor = next
                }
                found
            } }.awaitAll().flatten()
        }
        return Snapshot(merge(ratings, self), complete = false)
    }

    suspend fun own(repository: Repository, target: Target): OwnRating? {
        val response = request(repository, "GET", "/social/ratings/me")
        check(response["ratings"] is JsonArray) { "Harbor sent an unreadable ratings list." }
        val rows = response.rows("ratings")
        val row = rows.filter { it.str("itemKey") in target.aliases && it.str("mediaType") == target.mediaType }
            .maxByOrNull { timestamp(it.str("at").orEmpty()) } ?: return null
        return OwnRating(row.str("itemKey") ?: target.itemKey, row.num("score") ?: return null, row.str("review").orEmpty(), row.bool("spoiler"))
    }

    suspend fun save(repository: Repository, target: Target, key: String, score: Double, review: String, spoiler: Boolean) {
        require(score in 0.5..10.0 && score * 2 == (score * 2).toInt().toDouble())
        require(review.length <= REVIEW_MAX)
        request(repository, "POST", "/social/ratings", buildJsonObject {
            put("itemKey", key); put("mediaType", target.mediaType); put("score", score)
            put("review", review.trim()); put("spoiler", spoiler); put("title", target.title); target.poster?.let { put("poster", it) }
        })
    }

    suspend fun remove(repository: Repository, key: String) {
        request(repository, "POST", "/social/ratings/delete", buildJsonObject { put("itemKey", key) })
    }

    suspend fun <T> attempt(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    fun error(error: Throwable): String = when {
        error is HarborSocial.ApiError && error.code == "blocked_text" -> "Your text contains language that is not allowed."
        error is HarborSocial.ApiError && error.status == 401 -> "Sign in to your Harbor account and try again."
        error is HarborSocial.ApiError && error.status == 429 -> "Please wait a moment and try again."
        else -> "Could not reach Harbor. Please try again."
    }
}
