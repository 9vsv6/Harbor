package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.math.roundToInt

internal enum class RatingImportSource(val label: String, val description: String) {
    Trakt("Trakt", "Movies and shows you rated on Trakt"),
    Simkl("Simkl", "Movies, shows and anime you rated on Simkl"),
    AniList("AniList", "Anime and manga scores from your AniList"),
    Mal("MyAnimeList", "Anime and manga scores from your list"),
    Letterboxd("Letterboxd", "Films, from your Letterboxd export"),
    Imdb("IMDb", "Movies and shows, from your ratings.csv"),
    Tmdb("TMDB", "Movies and shows, needs your TMDB credentials"),
    MdbList("MDBList", "Movies and shows, needs your MDBList key");

    val fromFile get() = this == Letterboxd || this == Imdb
    val fromSession get() = ordinal <= Mal.ordinal

    fun blocked(trackers: TrackerSettings, tmdbKey: String?): String? {
        val auth = when (this) {
            Trakt -> trackers.trakt
            Simkl -> trackers.simkl
            AniList -> trackers.anilist
            Mal -> trackers.mal
            else -> null
        }
        return when {
            fromSession && auth?.accessToken.isNullOrBlank() -> "Connect $label in Settings first"
            this == Letterboxd && tmdbKey.isNullOrBlank() -> "Add your TMDB key in Settings first"
            else -> null
        }
    }
}

internal data class RatingIds(
    val imdb: String? = null,
    val tmdb: Int? = null,
    val kitsu: Int? = null,
    val mal: Int? = null,
    val anilist: Int? = null,
    val anidb: Int? = null,
)

internal data class ImportRating(
    val title: String,
    val type: String,
    val score: Int,
    val ids: RatingIds = RatingIds(),
    val year: Int? = null,
    val poster: String? = null,
    val review: String? = null,
)

internal data class RatingRows(val ratings: List<ImportRating>, val scanned: Int)
internal data class MatchedRating(
    val key: String,
    val rating: ImportRating,
    val aliases: Set<String> = setOf(key),
    val localKey: String = key,
) {
    fun wire() = buildJsonObject {
        put("itemKey", key)
        put("mediaType", rating.type)
        put("score", rating.score)
        put("title", rating.title.replace(Regex("\\s+"), " ").trim().take(300))
        rating.poster?.trim()?.takeIf { it.length <= 600 && HTTPS_POSTER.matches(it) }?.let { put("poster", it) }
        rating.review?.trim()?.take(4000)?.takeIf(String::isNotEmpty)?.let { put("review", it) }
    }
}

private val HTTPS_POSTER = Regex("""https://[^\s<>"']+""", RegexOption.IGNORE_CASE)
private val ANIME_RATING_ID = Regex("(?:kitsu|mal|anilist|anidb):[0-9]+")
private val IMDB_TITLE_ID = Regex("tt[0-9]+")
internal fun imdbTitleId(value: String?): String? = value?.trim()?.takeIf { IMDB_TITLE_ID.matches(it) }

internal fun importScore(raw: Double?, factor: Double = 1.0): Int? =
    raw?.takeIf { it.isFinite() && it > 0 }?.let { (it * factor).coerceIn(1.0, 10.0).roundToInt() }

internal fun matchRating(row: ImportRating, kitsu: Int? = null): MatchedRating? {
    if (row.type == "manga") return null
    val ids = row.ids
    val imdb = imdbTitleId(ids.imdb)
    val tmdb = ids.tmdb?.takeIf { it > 0 }?.let { "tmdb:${if (row.type == "movie") "movie" else "tv"}:$it" }
    val animeIds = if (row.type == "anime") listOfNotNull(
        (ids.kitsu?.takeIf { it > 0 } ?: kitsu?.takeIf { it > 0 })?.let { "kitsu:$it" },
        ids.mal?.takeIf { it > 0 }?.let { "mal:$it" },
        ids.anilist?.takeIf { it > 0 }?.let { "anilist:$it" },
        ids.anidb?.takeIf { it > 0 }?.let { "anidb:$it" },
    ) else emptyList()
    val seriesId = tmdb?.takeIf { it.startsWith("tmdb:tv:") }?.replace("tmdb:tv:", "tmdb:series:")
    val keys = (animeIds + listOfNotNull(imdb, tmdb, seriesId)).toSet()
    val key = keys.firstOrNull() ?: return null
    val type = if (ANIME_RATING_ID.matches(key)) "anime" else row.type
    return MatchedRating(key, row.copy(type = type), keys, if (key == tmdb) seriesId ?: key else key)
}

internal data class RatingPreview(
    val scanned: Int,
    val skipped: Int,
    val unmatched: Int,
    val manga: Int,
    val unmatchedTitles: List<String>,
    val items: List<MatchedRating>,
    val conflicts: Map<String, Int>,
    /** Titles you already rated with the same score: nothing to write. */
    val unchanged: Set<String> = emptySet(),
) {
    val additions get() = items.size - conflicts.size - unchanged.size
    fun selected(replace: Boolean) = items.filterNot { it.key in unchanged || (!replace && it.key in conflicts) }
}

internal fun ratingPreview(
    rows: RatingRows,
    matches: List<MatchedRating?>,
    existing: Map<String, Int>,
    remote: Map<String, Int> = emptyMap(),
): RatingPreview {
    val unique = matches.filterNotNull().map { item ->
        val remoteKey = item.aliases.firstOrNull { it in remote }
        if (remoteKey == null) item else item.copy(key = remoteKey)
    }.associateBy { it.key }.values.toList()
    val missing = rows.ratings.indices.filter { matches[it] == null }
    val current = unique.mapNotNull { item -> (remote[item.key] ?: item.aliases.firstNotNullOfOrNull { existing[it] })?.let { item to it } }
    return RatingPreview(
        rows.scanned,
        (rows.scanned - rows.ratings.size).coerceAtLeast(0) + matches.size - missing.size - unique.size,
        missing.size,
        missing.count { rows.ratings[it].type == "manga" },
        missing.take(8).map { rows.ratings[it].title },
        unique,
        current.filter { (item, score) -> score != item.rating.score }.associate { (item, score) -> item.key to score },
        current.filter { (item, score) -> score == item.rating.score }.mapTo(hashSetOf()) { it.first.key },
    )
}

internal suspend fun resolveImportRatings(
    rows: List<ImportRating>,
    tmdbKey: String?,
    tmdbCredentials: TmdbImportCredentials?,
    progress: (matched: Int, processed: Int) -> Unit,
): List<MatchedRating?> {
    val matches = ArrayList<MatchedRating?>(rows.size)
    var matched = 0
    var enriched = false
    for (batch in rows.chunked(60)) {
        val anime = batch.filter { it.type == "anime" && it.ids.kitsu == null }
        val offline = withContext(Net.parseDispatcher) {
            anime.associateWith { row ->
                listOfNotNull(row.ids.mal?.let { "mal:$it" }, row.ids.anilist?.let { "anilist:$it" }, row.ids.anidb?.let { "anidb:$it" })
                    .firstNotNullOfOrNull { AnimeIdentity.idOn(it, "kitsu")?.toIntOrNull() }
            }
        }
        val malIds = anime.filter { offline[it] == null }.mapNotNull { it.ids.mal }.distinct()
        val mal = if (malIds.isEmpty()) emptyMap() else Jikan.kitsuIds(malIds)
        currentCoroutineContext().ensureActive()
        val aniList = AnimeInfo.kitsuFor(anime.filter { offline[it] == null && mal[it.ids.mal] == null }.mapNotNull { it.ids.anilist }.distinct())
        for (group in batch.chunked(6)) {
            if (tmdbCredentials != null && enriched) delay(60)
            enriched = true
            val found = coroutineScope {
                group.map { row ->
                    async {
                        val kitsu = if (row.type == "anime" && row.ids.kitsu == null) {
                            offline[row] ?: mal[row.ids.mal] ?: aniList[row.ids.anilist] ?: importKitsu(row.ids)
                        } else null
                        val canonicalRow = if (row.ids.imdb == null && row.ids.tmdb != null) {
                            val kind = if (row.type == "movie") "movie" else "tv"
                            val imdb = Tmdb.cachedImportImdb("tmdb:$kind:${row.ids.tmdb}", if (kind == "tv") "series" else "movie")
                                ?: tmdbCredentials?.let { optionalImportRead { tmdbImportImdb(it, row) } }
                            row.copy(ids = row.ids.copy(imdb = imdb))
                        } else row
                        matchRating(canonicalRow, kitsu) ?: if (row.type != "manga" && !tmdbKey.isNullOrBlank()) {
                            val hit = optionalImportRead { Tmdb.searchImportTitle(tmdbKey, row.type, row.title, row.year) }
                            val imdb = hit?.let { optionalImportRead { Tmdb.posterAltId(tmdbKey, it) } }
                            matchRating(row.copy(ids = row.ids.copy(imdb = imdb, tmdb = hit?.id?.substringAfterLast(':')?.toIntOrNull())))
                        } else null
                    }
                }.awaitAll()
            }
            matches += found
            matched += found.count { it != null }
        }
        progress(matched, matches.size)
    }
    return matches
}

private suspend fun importKitsu(ids: RatingIds): Int? {
    val probes = listOfNotNull(
        ids.mal?.let { "mal_id" to it.toString() },
        ids.anilist?.let { "anilist_id" to it.toString() },
        ids.anidb?.let { "anidb_id" to it.toString() },
        imdbTitleId(ids.imdb)?.let { "imdb_id" to it },
        ids.tmdb?.let { "themoviedb_id" to it.toString() },
    )
    for ((kind, id) in probes) {
        val url = "https://api.ani.zip/mappings".toHttpUrl().newBuilder().addQueryParameter(kind, id).build()
        val kitsu = optionalImportRead { Net.parseObject(Net.get(url.toString(), maxBytes = 2_000_000)).transferObject("mappings")?.transferInt("kitsu_id") }
        if (kitsu != null && kitsu > 0) return kitsu
    }
    return null
}

internal suspend fun <T> optionalImportRead(read: suspend () -> T): T? = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
