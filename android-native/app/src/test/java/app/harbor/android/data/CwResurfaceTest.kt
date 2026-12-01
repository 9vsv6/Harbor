package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
