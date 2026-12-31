package app.harbor.android.data

import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.time.YearMonth

internal object TraktCalendarLists {
    private const val PAGE_SIZE = 100

    data class PersonalList(val id: Long, val name: String)
    data class EpisodeScope(val show: Long, val season: Int? = null, val number: Int? = null)
    data class Selection(val movies: List<JsonObject>, val series: Set<EpisodeScope>) {
        fun includes(show: Long, season: Int, number: Int): Boolean =
            EpisodeScope(show) in series || EpisodeScope(show, season) in series || EpisodeScope(show, season, number) in series
    }

    fun parseLists(rows: JsonArray): List<PersonalList> = rows.mapNotNull { row ->
        val list = row as? JsonObject ?: return@mapNotNull null
        val id = traktId(list) ?: return@mapNotNull null
        val name = (list["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        PersonalList(id, name)
    }.distinctBy { it.id }

    private fun traktId(item: JsonObject): Long? =
        ((item["ids"] as? JsonObject)?.get("trakt") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }

    private fun episodeScope(row: JsonObject, type: String): EpisodeScope? {
        val show = (row["show"] as? JsonObject)?.let(::traktId) ?: return null
        if (type == "show") return EpisodeScope(show)
        val item = row[type] as? JsonObject ?: return null
        if (type == "season") {
            val season = (item["number"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 } ?: return null
            return EpisodeScope(show, season)
        }
        val season = (item["season"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 } ?: return null
        val number = (item["number"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return null
        return EpisodeScope(show, season, number)
    }

    fun parseItems(rows: JsonArray): Selection {
        val movies = linkedMapOf<Long, JsonObject>()
        val series = mutableSetOf<EpisodeScope>()
        for (item in rows) {
            val row = item as? JsonObject ?: continue
            when (val type = (row["type"] as? JsonPrimitive)?.contentOrNull) {
                "movie" -> {
                    val movie = row["movie"] as? JsonObject ?: continue
                    val id = traktId(movie) ?: continue
                    movies.putIfAbsent(id, movie)
                }
                "show", "season", "episode" -> episodeScope(row, type)?.let(series::add)
            }
        }
        return Selection(movies.values.toList(), series)
    }

    fun Selection.plus(other: Selection): Selection =
        Selection((movies + other.movies).distinctBy(::traktId), series + other.series)

    suspend fun lists(auth: TrackerAuth): List<PersonalList> {
        val body = rows(auth, "/users/me/lists")
        return withContext(Net.parseDispatcher) { parseLists(body) }
    }

    suspend fun select(auth: TrackerAuth, ids: Set<Long>): Selection {
        var selection = Selection(emptyList(), emptySet())
        for (id in ids) {
            require(id > 0)
            var page = 1
            do {
                val items = rows(auth, "/users/me/lists/$id/items?extended=full&page=$page&limit=$PAGE_SIZE")
                selection = withContext(Net.parseDispatcher) { selection.plus(parseItems(items)) }
                page++
            } while (items.size == PAGE_SIZE)
        }
        return selection
    }

    fun airingsPath(month: YearMonth): String =
        "/calendars/all/shows/${month.atDay(1).minusDays(1)}/${month.lengthOfMonth() + 2}"

    suspend fun airings(auth: TrackerAuth, month: YearMonth): JsonArray = rows(auth, airingsPath(month))

    private suspend fun rows(auth: TrackerAuth, path: String): JsonArray =
        Net.parseElement(traktCall(Trakt.request(auth, path).build())) as JsonArray
}
