package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.YearMonth

/** Simkl's rolling and archived feeds join an airing to shared metadata by Simkl ID. */
internal object SimklSchedule {
    private val catalogs = listOf("tv", "anime", "movie_release")
    private val identityFields = listOf("simkl", "imdb", "tmdb", "mal", "kitsu")

    data class Title(val meta: Meta, val ids: Set<String>, val anime: Boolean)
    data class Airing(val date: LocalDate, val title: Title, val season: Int?, val episode: Int?, val rating: Double)

    private fun title(node: JsonObject, ids: JsonObject, movie: Boolean, anime: Boolean, simklId: String?): Title? {
        val name = node.string("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val imdb = ids.string("imdb")?.takeIf { it.matches(Regex("tt[0-9]+")) }
        val tmdb = ids.string("tmdb")?.toIntOrNull()?.takeIf { it > 0 }
        val kitsu = ids.string("kitsu")?.toIntOrNull()?.takeIf { it > 0 }
        val mal = ids.string("mal")?.toIntOrNull()?.takeIf { it > 0 }
        val type = if (movie) "movie" else "series"
        val tmdbKey = if (movie) "movie" else "tv"
        val id = imdb ?: kitsu?.let { "kitsu:$it" } ?: tmdb?.let { "tmdb:$tmdbKey:$it" }
            ?: mal?.let { "mal:$it" } ?: simklId?.let { "simkl:$it" } ?: return null
        val poster = node.string("poster")?.let { "https://wsrv.nl/?url=https://simkl.in/posters/${it}_m.webp&q=90" }
            ?: imdb?.let { "https://images.metahub.space/poster/medium/$it/img" }
        val byField = mapOf(
            "simkl" to simklId, "imdb" to imdb, "tmdb" to tmdb?.let { "$tmdbKey:$it" },
            "mal" to mal?.toString(), "kitsu" to kitsu?.toString(),
        )
        val keys = identityFields.mapNotNull { field -> byField[field]?.let { "$field:$it" } }.toSet()
        return Title(Meta(id = id, type = type, name = name, poster = poster, releaseInfo = node.string("year")), keys, anime)
    }

    fun readTracked(data: JsonObject, requestedStatus: String? = null): List<Title> = buildList {
        for ((bucket, kind) in listOf("shows" to "show", "anime" to "show", "movies" to "movie")) {
            (data[bucket] as? JsonArray)?.forEach { value ->
                val item = value.objectOrNull ?: return@forEach
                val status = item.string("status") ?: requestedStatus
                if (status != "watching" && status != "plantowatch") return@forEach
                val node = (item[kind] ?: item["anime"]).objectOrNull ?: return@forEach
                val ids = node["ids"].objectOrNull ?: return@forEach
                val movie = kind == "movie" || node.string("anime_type") == "movie"
                title(node, ids, movie, bucket == "anime", ids.string("simkl"))?.let(::add)
            }
        }
    }

    fun readAirings(data: JsonObject, catalog: String): List<Airing> {
        val metadata = data["metadata"].objectOrNull ?: return emptyList()
        return (data["calendar"] as? JsonArray)?.mapNotNull { value ->
            val item = value.objectOrNull ?: return@mapNotNull null
            val simklId = item["simkl_id"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.toString() ?: return@mapNotNull null
            val node = metadata[simklId].objectOrNull ?: return@mapNotNull null
            val ids = node["ids"].objectOrNull ?: JsonObject(emptyMap())
            val date = runCatching { LocalDate.parse(item.string("date")?.take(10)) }.getOrNull() ?: return@mapNotNull null
            val movie = catalog == "movie_release"
            val show = title(node, ids, movie, catalog == "anime", simklId) ?: return@mapNotNull null
            val ep = item["episode"].objectOrNull
            val rating = node["ratings"].objectOrNull?.get("simkl").objectOrNull?.get("rating")?.jsonPrimitive?.doubleOrNull ?: 0.0
            Airing(date, show, ep?.get("season")?.jsonPrimitive?.intOrNull, ep?.get("episode")?.jsonPrimitive?.intOrNull, rating)
        }.orEmpty()
    }

    fun upcomingTitles(tracked: List<Title>, airings: List<Airing>, today: LocalDate, hideAnime: Boolean): List<Meta> {
        val index = buildMap {
            tracked.filter { it.meta.type != "movie" && (!hideAnime || !it.anime) }.forEach { title ->
                title.ids.forEach { key -> putIfAbsent(key, title) }
            }
        }
        val dates = today..today.plusDays(30)
        return airings.asSequence()
            .filter { it.date in dates && (!hideAnime || !it.title.anime) }
            .sortedBy { it.date }
            .mapNotNull { airing -> airing.title.ids.firstNotNullOfOrNull(index::get)?.let { saved ->
                if (saved.meta.id.startsWith("simkl:")) {
                    airing.title.meta.takeUnless { it.id.startsWith("simkl:") }?.copy(name = saved.meta.name)
                } else saved.meta.copy(poster = saved.meta.poster ?: airing.title.meta.poster)
            } }
            .distinctBy { it.id }
            .take(40)
            .toList()
    }

    suspend fun tracked(auth: TrackerAuth): List<Title> = coroutineScope {
        listOf("plantowatch", "watching").map { status ->
            async {
                val response = Simkl.send(Simkl.request(auth, "/sync/all-items/all/$status?extended=full").build())
                val data = Net.parseObject(response)
                withContext(Net.parseDispatcher) { readTracked(data, status) }
            }
        }.awaitAll().flatten()
    }

    private suspend fun loadCatalog(catalog: String, month: YearMonth? = null): List<Airing> {
        val archive = month?.let { "${it.year}/${it.monthValue}/" }.orEmpty()
        val version = Simkl.appVersion
        val url = "https://data.simkl.in/calendar/v2/$archive$catalog.json?client_id=${Simkl.PUBLIC_CLIENT}&app-name=harbor&app-version=$version"
        return try {
            val data = Net.parseObject(Net.get(url))
            withContext(Net.parseDispatcher) { readAirings(data, catalog) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
    }

    suspend fun upNext(auth: TrackerAuth, hideAnime: Boolean): List<Meta> = coroutineScope {
        val titles = async { tracked(auth) }
        val airings = catalogs.take(if (hideAnime) 1 else 2).map { async { loadCatalog(it) } }.awaitAll().flatten()
        withContext(Net.parseDispatcher) { upcomingTitles(titles.await(), airings, LocalDate.now(), hideAnime) }
    }

    suspend fun premieres(month: YearMonth): List<CalendarItem> = coroutineScope {
        catalogs.map { async { loadCatalog(it, month) } }.awaitAll().flatten().mapNotNull { airing ->
            if (YearMonth.from(airing.date) != month) return@mapNotNull null
            val (meta, _, anime) = airing.title
            val season = airing.season
            val episode = airing.episode
            val label = if (season != null && episode != null) {
                "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
            } else if (meta.type == "movie") "Release" else "Premiere"
            val kind = if (anime) "anime" else if (meta.type == "movie") "movie" else "series"
            CalendarItem(airing.date, meta, label, kind, rating = airing.rating)
        }
    }
}
