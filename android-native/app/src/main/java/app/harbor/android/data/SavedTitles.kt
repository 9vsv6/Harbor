package app.harbor.android.data

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What counts as "in your library", as Harbor PC has it (lib/watchlist.ts, watchlist-sync.tsx,
 * lib/stremio-bookmark.ts): your list on this device, what you saved in Stremio, and the Trakt
 * watchlist. A title you only watched stays in Stremio's library as "temp": that is history.
 */
object SavedTitles {
    private val anime = Regex("^(kitsu|mal|anilist|anidb):")
    private val tmdb = Regex("^tmdb:(movie|tv|series):[1-9][0-9]*$")

    /**
     * What another device took off: saved in Stremio when this one last looked ([known]), and marked removed there now.
     * A title Stremio never had, or doesn't mention, was not taken off.
     */
    fun takenOff(known: Set<String>, items: List<LibraryItem>): Set<String> =
        items.filter { it.id in known && !bookmarked(it) }.mapTo(HashSet()) { it.id }

    fun bookmarked(item: LibraryItem): Boolean = !item.removed && !item.temp

    /** What the Library tab lists; with [savedOnly] off, also what Stremio added when you pressed play (watchlist-tab.tsx filterLibrary). */
    fun listed(item: LibraryItem, savedOnly: Boolean): Boolean = !item.removed && (!savedOnly || !item.temp)

    /** The ids PC keeps of a Simkl title. An anime only known by other ids has none. */
    internal fun ids(entry: SimklListEntry): Set<String> =
        setOfNotNull(entry.ids.imdb, entry.ids.tmdb?.let { "tmdb:${if (entry.movie) "movie" else "tv"}:$it" })

    /** The ids a title is known by: its own and, once known, its IMDb one. */
    fun ids(meta: Meta, imdb: String? = CardIds.knownImdb(meta)): Set<String> = setOfNotNull(meta.id, imdb)

    fun has(saved: Set<String>, meta: Meta): Boolean = ids(meta).any { it in saved }

    fun merge(list: List<Meta>, library: List<LibraryItem>, trakt: List<Meta>): List<Meta> =
        (library.filter(::bookmarked).map { it.toMeta() } + trakt + list).distinctBy { CardIds.knownImdb(it) ?: it.id }

    /** Every id [titles] answer to, also of the ones [merge] shows once. */
    fun allIds(titles: List<Meta>): Set<String> = titles.flatMapTo(hashSetOf()) { ids(it) }

    /** stremio.ts cloudWriteId: what Stremio saves a title under, null when it can't hold it. */
    fun cloudId(id: String, imdb: String?): String? = when {
        id.startsWith("tt") -> id.substringBefore(':')
        anime.containsMatchIn(id) -> null
        imdb?.startsWith("tt") == true -> imdb
        else -> id.takeIf(tmdb::matches)
    }

    /** The library item saved or taken off, null when it already is. What you watched is kept either way. */
    fun change(live: JsonObject?, id: String, meta: Meta, adding: Boolean, now: String): JsonObject? {
        fun flag(key: String) = (live?.get(key) as? JsonPrimitive)?.booleanOrNull == true
        val state = mapOf("removed" to JsonPrimitive(!adding), "temp" to JsonPrimitive(!adding), "_mtime" to JsonPrimitive(now))
        if (!adding) return if (live == null || flag("removed")) null else JsonObject(live + state)
        if (live != null) return if (!flag("removed") && !flag("temp")) null else JsonObject(live + state)
        return buildJsonObject {
            put("_id", id)
            put("name", meta.name)
            put("type", if (meta.type == "movie") "movie" else "series")
            put("poster", meta.poster)
            put("posterShape", "poster")
            put("removed", false)
            put("temp", false)
            put("_ctime", now)
            put("_mtime", now)
            put("state", buildJsonObject {
                put("lastWatched", JsonNull)
                listOf("timeWatched", "timeOffset", "overallTimeWatched", "timesWatched", "flaggedWatched", "duration").forEach { put(it, 0) }
                put("video_id", JsonNull)
                put("watched", JsonNull)
                put("lastVidReleased", JsonNull)
                put("noNotif", false)
            })
            put("behaviorHints", buildJsonObject {
                put("defaultVideoId", JsonNull)
                put("featuredVideoId", JsonNull)
                put("hasScheduledVideos", false)
            })
        }
    }
}
