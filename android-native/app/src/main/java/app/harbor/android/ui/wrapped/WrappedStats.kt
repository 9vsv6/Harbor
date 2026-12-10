package app.harbor.android.ui.wrapped

import app.harbor.android.data.AddonClient
import app.harbor.android.data.AnimeDetect
import app.harbor.android.data.Net
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.traktCall
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

/** Mirrors PC `src/lib/wrapped/types.ts`, `archetype.ts`, `aggregate.ts`, `collect.ts`, `enrich.ts`. */

enum class WatchType(val metaType: String) {
    Movie("movie"),
    Series("series"),
    Anime("series"),
}

data class WatchEvent(
    val id: String,
    val title: String,
    val type: WatchType,
    val watchedAt: Long,
    val imdb: String? = null,
)

data class TopTitle(
    val title: String,
    val count: Int,
    val imdb: String? = null,
    val id: String,
    val type: WatchType,
)

data class HeatCell(val date: String, val count: Int)

enum class WrappedSource { Trakt, Local, Empty }

data class WrappedArchetype(val id: String, val label: String, val blurb: String)
data class GenreStat(val genre: String, val count: Int)
data class ActorStat(val name: String, val count: Int, val photo: String? = null)
data class SplitStat(val movies: Int, val series: Int, val anime: Int)
data class BingeStat(val date: String, val count: Int)

data class WrappedStats(
    val source: WrappedSource,
    val year: Int?,
    val totalTitles: Int,
    val totalPlays: Int,
    val estimatedHours: Int,
    val heatmap: List<HeatCell>,
    val topTitles: List<TopTitle>,
    val topGenres: List<GenreStat>,
    val topActors: List<ActorStat>,
    val posters: Map<String, String>,
    val split: SplitStat,
    val firstPlay: WatchEvent?,
    val lastPlay: WatchEvent?,
    val longestBinge: BingeStat,
    val archetype: WrappedArchetype,
)

data class WrappedEnrichment(
    val genres: List<GenreStat>,
    val posters: Map<String, String>,
    val actors: List<ActorStat>,
)

object WrappedEngine {
    private const val MOVIE_MIN = 115.0
    private const val EPISODE_MIN = 42.0
    private val animePrefixes = setOf("kitsu", "mal", "anilist", "anidb", "simkl")
    private val dayFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun isAnimePrefix(id: String): Boolean = id.substringBefore(':') in animePrefixes

    private fun isAnime(id: String, imdb: String? = null): Boolean =
        isAnimePrefix(id) || AnimeDetect.isAnimeId(id) || (imdb != null && AnimeDetect.isAnimeId(imdb))

    private fun dayKey(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(dayFormatter)

    private fun yearOf(ms: Long): Int =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).year

    private fun parseIso(raw: String?): Long =
        raw?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    fun deriveArchetype(split: SplitStat, longestBinge: BingeStat, totalTitles: Int): WrappedArchetype {
        val total = (split.movies + split.series + split.anime).coerceAtLeast(1).toDouble()
        return when {
            split.anime / total >= 0.5 -> WrappedArchetype(
                id = "weeb",
                label = "The Anime Devotee",
                blurb = "Over half your year was anime. Respect the grind.",
            )
            longestBinge.count >= 8 -> WrappedArchetype(
                id = "binger",
                label = "The Binger",
                blurb = "You once tore through ${longestBinge.count} in a single day.",
            )
            split.movies / total >= 0.6 -> WrappedArchetype(
                id = "cinephile",
                label = "The Film Buff",
                blurb = "Movies are your natural habitat.",
            )
            split.series / total >= 0.6 -> WrappedArchetype(
                id = "serialist",
                label = "The Series Slayer",
                blurb = "You live one episode at a time.",
            )
            totalTitles >= 60 -> WrappedArchetype(
                id = "explorer",
                label = "The Explorer",
                blurb = "You cast a wide net across everything.",
            )
            else -> WrappedArchetype(
                id = "balanced",
                label = "The Well-Rounded",
                blurb = "A little of everything, all year long.",
            )
        }
    }

    fun aggregate(events: List<WatchEvent>, source: WrappedSource, year: Int?): WrappedStats {
        val filtered = if (year != null) events.filter { yearOf(it.watchedAt) == year } else events
        val sorted = filtered.sortedBy { it.watchedAt }

        val byId = LinkedHashMap<String, TopTitle>()
        val byDay = LinkedHashMap<String, Int>()
        var movies = 0
        var series = 0
        var anime = 0
        var hours = 0.0

        for (e in sorted) {
            val prev = byId[e.id]
            byId[e.id] = if (prev != null) {
                prev.copy(count = prev.count + 1)
            } else {
                TopTitle(title = e.title, count = 1, imdb = e.imdb, id = e.id, type = e.type)
            }
            val dk = dayKey(e.watchedAt)
            byDay[dk] = (byDay[dk] ?: 0) + 1
            when (e.type) {
                WatchType.Movie -> {
                    movies += 1
                    hours += MOVIE_MIN / 60.0
                }
                WatchType.Anime -> {
                    anime += 1
                    hours += EPISODE_MIN / 60.0
                }
                WatchType.Series -> {
                    series += 1
                    hours += EPISODE_MIN / 60.0
                }
            }
        }

        val split = SplitStat(movies = movies, series = series, anime = anime)
        val heatmap = byDay.entries.map { (date, count) -> HeatCell(date, count) }
        var longestBinge = BingeStat("", 0)
        for ((date, count) in byDay) {
            if (count > longestBinge.count) longestBinge = BingeStat(date, count)
        }
        val topTitles = byId.values.sortedByDescending { it.count }.take(20)

        return WrappedStats(
            source = source,
            year = year,
            totalTitles = byId.size,
            totalPlays = sorted.size,
            estimatedHours = hours.roundToInt(),
            heatmap = heatmap,
            topTitles = topTitles,
            topGenres = emptyList(),
            topActors = emptyList(),
            posters = emptyMap(),
            split = split,
            firstPlay = sorted.firstOrNull(),
            lastPlay = sorted.lastOrNull(),
            longestBinge = longestBinge,
            archetype = deriveArchetype(split, longestBinge, byId.size),
        )
    }

    private fun localEvents(repository: Repository, onlyAnime: Boolean, exclude: Set<String> = emptySet()): List<WatchEvent> {
        val out = mutableListOf<WatchEvent>()
        val seen = HashSet<String>(exclude)

        fun push(id: String, title: String, metaType: String?, ts: Long) {
            if (id.isBlank() || title.isBlank() || ts <= 0L) return
            val anime = isAnime(id)
            if (onlyAnime && !anime) return
            val key = "$id:$ts"
            if (!seen.add(key)) return
            val type = when {
                anime -> WatchType.Anime
                metaType == "movie" -> WatchType.Movie
                else -> WatchType.Series
            }
            out += WatchEvent(
                id = id,
                title = title,
                type = type,
                watchedAt = ts,
                imdb = id.takeIf { it.startsWith("tt") },
            )
        }

        for (item in repository.library.value) {
            if (item.removed && !item.temp) continue
            val state = item.state ?: continue
            val watched = state.flaggedWatched > 0 || state.timesWatched > 0 || state.timeOffset > 0
            if (!watched) continue
            val ts = parseIso(state.lastWatched ?: item.mtime)
            push(item.id, item.name.ifBlank { item.id }, item.type, ts)
        }

        for (resume in repository.deviceHistory.value.values) {
            val id = resume.metaId ?: continue
            push(id, resume.name.orEmpty().ifBlank { id }, resume.type, resume.updatedAt)
        }

        return out
    }

    private suspend fun fetchTraktHistory(auth: TrackerAuth, maxItems: Int = 2000): List<WatchEvent> {
        val out = mutableListOf<WatchEvent>()
        val pageSize = 100
        var page = 1
        while (out.size < maxItems) {
            val request = Request.Builder()
                .url("https://api.trakt.tv/sync/history?limit=$pageSize&page=$page")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", auth.clientId)
                .header("Authorization", "Bearer ${auth.accessToken}")
                .build()
            val rows = Net.parseElement(traktCall(request)) as? JsonArray ?: break
            if (rows.isEmpty()) break
            for (element in rows) {
                val row = element as? JsonObject ?: continue
                val movie = row["type"]?.jsonPrimitive?.contentOrNull == "movie"
                val node = row[if (movie) "movie" else "show"] as? JsonObject ?: continue
                val ids = node["ids"] as? JsonObject
                val imdb = ids?.get("imdb")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val tmdb = ids?.get("tmdb")?.jsonPrimitive?.intOrNull
                val rowId = row["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val id = imdb ?: if (tmdb != null) "tmdb:${if (movie) "movie" else "tv"}:$tmdb" else rowId
                val title = node["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val watchedAt = parseIso(row["watched_at"]?.jsonPrimitive?.contentOrNull)
                if (id.isBlank() || title.isBlank() || watchedAt <= 0L) continue
                val type = when {
                    isAnime(id, imdb) -> WatchType.Anime
                    movie -> WatchType.Movie
                    else -> WatchType.Series
                }
                out += WatchEvent(id = id, title = title, type = type, watchedAt = watchedAt, imdb = imdb)
            }
            if (rows.size < pageSize) break
            page += 1
        }
        return out
    }

    suspend fun collectWatchEvents(repository: Repository): Pair<List<WatchEvent>, WrappedSource> {
        val hasTrakt = repository.trackers.value.trakt?.accessToken != null
        if (hasTrakt) {
            try {
                val traktEvents = repository.withTrakt { auth -> fetchTraktHistory(auth, 2000) }
                if (traktEvents.isNotEmpty()) {
                    val seen = traktEvents.map { "${it.id}:${it.watchedAt}" }.toSet()
                    val animeExtras = localEvents(repository, onlyAnime = true, exclude = seen)
                    return (traktEvents + animeExtras) to WrappedSource.Trakt
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fall through to local history.
            }
        }
        val local = localEvents(repository, onlyAnime = false)
        return if (local.isNotEmpty()) local to WrappedSource.Local else emptyList<WatchEvent>() to WrappedSource.Empty
    }

    suspend fun enrichTopTitles(repository: Repository, titles: List<TopTitle>): WrappedEnrichment {
        val targets = titles.take(20)
        if (targets.isEmpty()) return WrappedEnrichment(emptyList(), emptyMap(), emptyList())
        val tmdbKey = repository.tmdbKey.value
        val addons = repository.metaAddons()
        val genreCounts = LinkedHashMap<String, Int>()
        val castCounts = LinkedHashMap<String, Int>()
        val castPhotos = LinkedHashMap<String, String>()
        val posters = LinkedHashMap<String, String>()

        coroutineScope {
            targets.chunked(5).forEach { batch ->
                batch.map { target ->
                    async {
                        try {
                            val metaType = target.type.metaType
                            val addonMeta = withTimeoutOrNull(8_000) {
                                AddonClient.meta(addons, metaType, target.id)
                            }
                            var poster = addonMeta?.poster
                            val genres = addonMeta?.genres.orEmpty().toMutableList()
                            val cast = mutableListOf<Pair<String, String?>>()
                            addonMeta?.castNames?.take(8)?.forEach { cast += it to null }

                            if (tmdbKey != null && (target.id.startsWith("tt") || target.id.startsWith("tmdb:")) && (poster == null || cast.isEmpty() || genres.isEmpty())) {
                                val details = withTimeoutOrNull(8_000) {
                                    Tmdb.details(tmdbKey, target.id, metaType)
                                }
                                if (details != null) {
                                    if (poster == null) poster = details.posters.firstOrNull()
                                    if (genres.isEmpty()) genres.addAll(details.genres)
                                    if (details.cast.isNotEmpty()) {
                                        cast.clear()
                                        details.cast.take(8).forEach { cast += it.name to it.photo }
                                    }
                                }
                            }

                            synchronized(posters) {
                                if (!poster.isNullOrBlank()) posters[target.id] = poster
                                for (g in genres) {
                                    if (g.isNotBlank()) genreCounts[g] = (genreCounts[g] ?: 0) + target.count
                                }
                                for ((rawName, photo) in cast) {
                                    val name = rawName.trim()
                                    if (name.isNotBlank()) {
                                        castCounts[name] = (castCounts[name] ?: 0) + 1
                                        if (!photo.isNullOrBlank() && name !in castPhotos) castPhotos[name] = photo
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Skip failed enrichment item.
                        }
                    }
                }.awaitAll()
            }
        }

        val genres = genreCounts.entries
            .map { GenreStat(it.key, it.value) }
            .sortedByDescending { it.count }
            .take(8)
        val actors = castCounts.entries
            .filter { it.value >= 2 }
            .map { ActorStat(it.key, it.value, castPhotos[it.key]) }
            .sortedByDescending { it.count }
            .take(9)
        return WrappedEnrichment(genres = genres, posters = posters, actors = actors)
    }
}
