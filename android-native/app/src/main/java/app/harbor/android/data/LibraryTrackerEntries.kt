package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import java.time.Instant

/** Dates retained for library/trakt-tab.tsx and shared.tsx; Home's title-only rails stay unchanged. */
internal data class TrackerLibraryEntry(val meta: Meta, val at: Instant?)

internal suspend fun Trakt.libraryEntries(auth: TrackerAuth, history: Boolean): List<TrackerLibraryEntry> {
    val path = if (history) "/sync/history?limit=200" else "/sync/watchlist?sort_by=added&sort_how=desc"
    val rows = Net.parseElement(traktCall(request(auth, path).build())) as? JsonArray
        ?: error("Couldn't reach Trakt. Try refreshing.")
    return rows.mapNotNull { element ->
        val row = element.objectOrNull ?: return@mapNotNull null
        val movie = row.string("type") == "movie"
        val node = row[if (movie) "movie" else "show"].objectOrNull ?: return@mapNotNull null
        val ids = node["ids"].objectOrNull ?: return@mapNotNull null
        val imdb = ids.string("imdb")?.takeIf { it.matches(Regex("tt[0-9]+")) }
        val tmdb = ids.string("tmdb")?.toIntOrNull()?.takeIf { it > 0 }
        val type = if (movie) "movie" else "series"
        // PC history collapses episodes to their show's IMDb id; watchlist prefers TMDB.
        val id = if (history) imdb else tmdb?.let { "tmdb:${if (movie) "movie" else "tv"}:$it" } ?: imdb
        if (id == null) return@mapNotNull null
        val meta = if (id.startsWith("tt")) metahubMeta(id, type, node.string("title").orEmpty())
            else Meta(id, type, node.string("title").orEmpty(), poster = imdb?.let { metahubMeta(it, type, "").poster })
        TrackerLibraryEntry(meta.copy(releaseInfo = node.string("year")),
            row.string(if (history) "watched_at" else "listed_at")?.let { runCatching { Instant.parse(it) }.getOrNull() })
    }.distinctBy { it.meta.id }
}
