package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class CwResurfaceTest {
    private val now = CwResurface.parseTime("2026-06-01T00:00:00.000Z")
    private fun ep(s: Int, e: Int, released: String? = "2026-01-0${e}T00:00:00.000Z") = Video("tt1:$s:$e", season = s, episode = e, released = released)
    private val season = (1..6).map { ep(1, it) }

    @Test fun nextAiredEpisode() {
        assertEquals(4, CwResurface.target(season, 1, 3, { false }, now)?.episode)
    }

    @Test fun skipsWatchedEpisodes() {
        val seen = setOf("tt1:1:4", "tt1:1:5")
        assertEquals(6, CwResurface.target(season, 1, 3, { it.id in seen }, now)?.episode)
    }

    @Test fun nothingWhenEverythingAfterIsWatched() {
        assertNull(CwResurface.target(season, 1, 3, { it.episode!! > 3 }, now))
    }

    @Test fun anUnairedOrUndatedNextEpisodeGivesNoCard() {
        val list = season.take(3) + ep(1, 4, released = "2026-12-01T00:00:00.000Z")
        assertNull(CwResurface.target(list, 1, 3, { false }, now))
        assertNull(CwResurface.target(season.take(3) + ep(1, 4, released = null), 1, 3, { false }, now))
    }

    @Test fun lastEpisodeGivesNoCard() {
        assertNull(CwResurface.target(season, 1, 6, { false }, now))
    }

    private val timer = CwResurface.Mode(timer = true, hideCaughtUp = true)
    private val timerKeep = CwResurface.Mode(timer = true, hideCaughtUp = false)

    @Test fun timerCountsDownToAnUpcomingEpisode() {
        val list = season.take(3) + ep(1, 4, released = "2026-12-01T00:00:00.000Z")
        val r = CwResurface.resolve(list, 1, 3, { false }, now, timer) as CwResurface.Target.Episode
        assertEquals(4, r.video.episode)
        assertTrue(r.waiting)
        assertEquals(CwResurface.parseTime("2026-12-01T00:00:00.000Z"), r.airsAt)
        assertNull(CwResurface.resolve(list, 1, 3, { false }, now))
    }

    @Test fun caughtUpOnlyWithTheTimerAndKeepingCaughtUpShows() {
        assertEquals(CwResurface.Target.CaughtUp, CwResurface.resolve(season, 1, 6, { false }, now, timerKeep))
        assertNull(CwResurface.resolve(season, 1, 6, { false }, now, timer))
        assertNull(CwResurface.resolve(season, 1, 6, { false }, now))
        assertEquals(CwResurface.Target.CaughtUp, CwResurface.resolve(season, 1, 3, { it.episode!! > 3 }, now, timerKeep))
    }

    @Test fun anUndatedFutureSeasonIsNoCountdown() {
        val list = season + ep(2, 1, released = null)
        assertNull(CwResurface.resolve(list, 1, 6, { false }, now, timer))
    }

    @Test fun watchedPredicateFollowsPc() {
        fun v(s: Int, e: Int) = Video("tt1:$s:$e", season = s, episode = e)
        val seen = CwResurface.watchedPredicate(1, 4, currentFinished = true, showWatched = false, simklCompleted = false) { it.episode == 7 }
        assertTrue(seen(v(1, 4)))
        assertTrue(seen(v(1, 7)))
        assertFalse(seen(v(1, 5)))
        val completed = CwResurface.watchedPredicate(1, 4, currentFinished = false, showWatched = false, simklCompleted = true) { false }
        assertTrue(completed(v(1, 2)))
        assertFalse(completed(v(1, 4)))
        val marked = CwResurface.watchedPredicate(1, 4, currentFinished = false, showWatched = true, simklCompleted = false) { false }
        // As PC: the current episode counts as watched only when it's finished; earlier ones by the mark.
        assertFalse(marked(v(1, 4)))
        assertTrue(marked(v(1, 3)))
        assertFalse(marked(v(1, 5)))
    }
}
