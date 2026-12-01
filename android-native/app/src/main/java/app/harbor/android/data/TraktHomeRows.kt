package app.harbor.android.data

import kotlinx.serialization.json.JsonArray

/** Trakt recommendations and calendar rows share the same movie/show title shape. */
internal fun traktRailTitles(data: JsonArray, kind: String, wrapped: Boolean): List<Meta> {
    return data.mapNotNull { element ->
        val root = element.objectOrNull ?: return@mapNotNull null
        val nodeKind = root.string("type") ?: kind
        if (nodeKind != "show" && nodeKind != "movie") return@mapNotNull null
        val node = if (wrapped) root[nodeKind].objectOrNull ?: return@mapNotNull null else root
        val ids = node["ids"].objectOrNull ?: return@mapNotNull null
        val title = node.string("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val type = if (nodeKind == "movie") "movie" else "series"
        val year = node.string("year")
        val imdb = ids.string("imdb")?.takeIf { it.matches(Regex("tt[0-9]+")) }
        val tmdb = ids.string("tmdb")?.toIntOrNull()?.takeIf { it > 0 }
        if (imdb != null) Trakt.metahubMeta(imdb, type, title).copy(releaseInfo = year)
        else tmdb?.let { Meta(id = "tmdb:${if (type == "movie") "movie" else "tv"}:$it", type = type, name = title, releaseInfo = year) }
    }.distinctBy { it.id }
}

internal suspend fun Trakt.homeRail(auth: TrackerAuth, path: String, kind: String, wrapped: Boolean): List<Meta> {
    val response = traktCall(request(auth, path).build())
    return traktRailTitles(Net.parseElement(response) as JsonArray, kind, wrapped)
}
