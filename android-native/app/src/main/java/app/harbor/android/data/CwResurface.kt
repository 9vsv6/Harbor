package app.harbor.android.data

/**
 * Harbor PC's Continue watching advancer (lib/cw-resurface.ts and views/home/hooks/use-cw-advance.ts):
 * a show whose current episode is finished comes back as its next episode, when
 *
 * - it was watched in the last 45 days;
 * - the next episode has aired (a known air date, today or earlier; no date counts as not aired);
 * - episodes you've already watched are passed over, to the first unwatched one.
 *
 * With nothing aired to move to, Settings decide, as on PC ("When the latest episode ends" and
 * "Remove shows once you're caught up"): Hide (the default) drops the card; Timer shows a countdown to
 * the next episode's air date, and keeps a "Caught up" card when the show is caught up and that is off.
 */
object CwResurface {
    const val RECENT_MS = 45L * 24 * 60 * 60_000
    /** Episode lists are kept this long when they gave a next episode, and briefly when they didn't. */
    const val TTL_MS = 6L * 3600_000
    const val NEGATIVE_TTL_MS = 3L * 60_000

    /** The season and episode of a finished series card (90%), the ones the advancer moves on; null for any other card. */
    fun finishedEpisode(item: CwItem): Pair<Int, Int>? {
        if (item.upNext || ContinueWatching.kind(item) != "series") return null
        val season = item.season ?: return null
        val episode = item.episode ?: return null
        if (season < 1 || !item.meta.id.startsWith("tt")) return null
        val done = item.fraction?.toDouble() ?: if (item.durationMs > 0) item.positionMs.toDouble() / item.durationMs else 0.0
        return if (done < LibraryProgress.FINISHED) null else season to episode
    }

    fun tooOld(item: CwItem, now: Long): Boolean = item.updatedAt > 0 && now - item.updatedAt > RECENT_MS

    /** What the card becomes. */
    sealed class Target {
        /** Play this episode (or count down to it when [waiting]). */
        data class Episode(val video: Video, val waiting: Boolean = false, val airsAt: Long? = null) : Target()
        /** Every aired episode is watched: a "Caught up" card on the current one. */
        data object CaughtUp : Target()
    }

    /** PC's settings for the end of a show. */
    data class Mode(val timer: Boolean = false, val hideCaughtUp: Boolean = true) {
        val keepCaughtUp: Boolean get() = timer && !hideCaughtUp
    }

    fun parseTime(value: String?): Long =
        value?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0

    fun aired(video: Video, now: Long): Boolean {
        val at = parseTime(video.released)
        return at in 1..now
    }

    private fun ordered(episodes: List<Video>) = episodes.filter { (it.season ?: 0) >= 1 && it.episode != null }
        .sortedWith(compareBy<Video>({ it.season }, { it.episode }))

    /** The card after [season]/[episode] (PC's resurfaceCandidates for one show), or null for none. */
    fun resolve(
        episodes: List<Video>, season: Int, episode: Int, watched: (Video) -> Boolean, now: Long,
        mode: Mode = Mode(), anime: Boolean = false,
    ): Target? {
        val list = ordered(episodes)
        val at = list.indexOfFirst { it.season == season && it.episode == episode }
        if (at < 0) return null
        val caughtUp = if (mode.keepCaughtUp) Target.CaughtUp else null
        fun decide(next: Video): Target? {
            val airsAt = parseTime(next.released).takeIf { it > 0 }
            return when {
                aired(next, now) -> Target.Episode(next, airsAt = airsAt)
                // A future season's placeholder episode is not a countdown target.
                !anime && airsAt == null && (next.season ?: 0) > season -> null
                mode.timer && airsAt != null -> Target.Episode(next, waiting = true, airsAt = airsAt)
                else -> caughtUp
            }
        }
        val next = list.getOrNull(at + 1) ?: return caughtUp
        val first = decide(next)
        if (first !is Target.Episode || first.waiting || !watched(first.video)) return first
        // Already seen: the first one after the current that you haven't (nextUnwatchedAfter).
        val unwatched = list.drop(at + 1).firstOrNull { !watched(it) } ?: return caughtUp
        if (!anime && (unwatched.season ?: 0) > season && parseTime(unwatched.released) <= 0) return null
        return decide(unwatched)
    }

    /** The episode to resume with, when the card is one (the default settings' answer). */
    fun target(episodes: List<Video>, season: Int, episode: Int, watched: (Video) -> Boolean, now: Long): Video? =
        (resolve(episodes, season, episode, watched, now) as? Target.Episode)?.takeIf { !it.waiting }?.video

    /**
     * PC's watchedPredicate: an episode counts as watched when you marked it, a tracker has it, the show
     * is marked watched up to the current episode, or Simkl has the show as completed (earlier ones).
     */
    fun watchedPredicate(
        season: Int, episode: Int, currentFinished: Boolean, showWatched: Boolean, simklCompleted: Boolean,
        seen: (Video) -> Boolean,
    ): (Video) -> Boolean = { v ->
        val s = v.season ?: 0
        val e = v.episode ?: 0
        val before = s < season || (s == season && e < episode)
        val upToCurrent = s < season || (s == season && e <= episode)
        when {
            seen(v) -> true
            s == season && e == episode -> currentFinished
            simklCompleted && before -> true
            showWatched && upToCurrent -> true
            else -> false
        }
    }

    const val BELL_SHOWS = 60
    const val BELL_EPISODES = 60

    /** The shows the bell looks at, last watched first, each with when that was. */
    fun bellShows(library: List<LibraryItem>): List<Pair<LibraryItem, Long>> = library
        .filter { it.type == "series" && it.id.startsWith("tt") && !it.removed && !it.temp }
        .map { it to parseTime(it.state?.lastWatched ?: it.mtime) }
        .filter { (_, at) -> at > 0 }
        .sortedByDescending { (_, at) -> at }.take(BELL_SHOWS)

    /** The bell's new episodes: out after [lastWatched], within the last 45 days, and not watched. */
    fun since(episodes: List<Video>, lastWatched: Long, now: Long, watched: (Video) -> Boolean): List<Pair<Video, Long>> = episodes.mapNotNull { v ->
        val at = parseTime(v.released)
        if (at > lastWatched && at <= now && now - at < RECENT_MS && (v.season ?: 0) >= 1 && !watched(v)) v to at else null
    }
}
