package app.harbor.android.data

/**
 * Harbor PC's Continue watching advancer for series (lib/cw-resurface.ts, with its default settings):
 * a show whose current episode is finished comes back as its next episode, when
 *
 * - it was watched in the last 45 days;
 * - the next episode has aired (a known air date, today or earlier; no date counts as not aired);
 * - episodes you've already watched are passed over, to the first unwatched one that has aired.
 *
 * No aired episode left: no card (PC's "hide" end mode, its default).
 */
object CwResurface {
    const val RECENT_MS = 45L * 24 * 60 * 60_000
    /** Episode lists are kept this long when they gave a next episode, and briefly when they didn't. */
    const val TTL_MS = 6L * 3600_000
    const val NEGATIVE_TTL_MS = 3L * 60_000

    fun parseTime(value: String?): Long =
        value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0

    fun aired(video: Video, now: Long): Boolean {
        val at = parseTime(video.released)
        return at in 1..now
    }

    /**
     * The episode to resume with after [season]/[episode], or null when there's none to show.
     * [episodes] are the show's numbered episodes (season 1 and up); [watched] says whether one has been seen.
     */
    fun target(episodes: List<Video>, season: Int, episode: Int, watched: (Video) -> Boolean, now: Long): Video? {
        val ordered = episodes.filter { (it.season ?: 0) >= 1 && it.episode != null }
            .sortedWith(compareBy<Video>({ it.season }, { it.episode }))
        val at = ordered.indexOfFirst { it.season == season && it.episode == episode }
        if (at < 0) return null
        val next = ordered.getOrNull(at + 1) ?: return null
        if (!aired(next, now)) return null
        if (!watched(next)) return next
        // Already seen: the first one after it that you haven't, and that has aired.
        return ordered.drop(at + 1).firstOrNull { !watched(it) }?.takeIf { aired(it, now) }
    }
}
