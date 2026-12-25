package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CwDismissalsTest {
    private fun card(id: String, episode: Int, at: Long, alt: Set<String> = emptySet()) =
        CwItem(Meta(id = id, type = "series", name = "Show"), "$id:1:$episode", 0, 0, 1, episode, at, altIds = alt)

    @Test fun aRemovedShowStaysAwayUntilWatchedAgain() {
        val saved = CwDismissals.add(emptySet(), card("tt1", 3, 100), now = 1_000)
        assertTrue(CwDismissals(saved).hides(card("tt1", 3, 100)))
        assertTrue("its next episode too", CwDismissals(saved).hides(card("tt1", 4, 900)))
        assertFalse("watched after the removal", CwDismissals(saved).hides(card("tt1", 4, 1_001)))
        assertFalse(CwDismissals(saved).hides(card("tt2", 1, 5)))
    }

    @Test fun anotherServicesCopyIsCovered() {
        val saved = CwDismissals.add(emptySet(), card("tt1", 3, 100, alt = setOf("kitsu:9")), now = 1_000)
        assertTrue(CwDismissals(saved).hides(card("kitsu:9", 3, 500)))
    }

    @Test fun olderEntriesStillHideOneEpisode() {
        val old = CwDismissals(setOf("tt1@tt1:1:3"))
        assertTrue(old.hides(card("tt1", 3, 5_000)))
        assertFalse(old.hides(card("tt1", 4, 5_000)))
    }

    @Test fun removingAgainReplacesTheEarlierTime() {
        val once = CwDismissals.add(emptySet(), card("tt1", 3, 100), now = 1_000)
        val twice = CwDismissals.add(once, card("tt1", 5, 2_000), now = 3_000)
        assertEquals(1, twice.size)
        assertTrue(CwDismissals(twice).hides(card("tt1", 6, 2_500)))
    }

    @Test fun newEpisodesAreThoseOutSinceYouWatched() {
        val day = 86_400_000L; val now = 100 * day
        fun video(n: Int, at: Long, season: Int = 1) = Video(id = "tt1:$season:$n", title = "E$n", season = season, episode = n, released = java.time.Instant.ofEpochMilli(at).toString())
        val list = listOf(video(1, now - 60 * day), video(2, now - 20 * day), video(3, now - 5 * day), video(4, now - day), video(5, now + day), video(9, now - day, season = 0))
        assertEquals(listOf(3), CwResurface.since(list, now - 10 * day, now) { it.episode == 4 }.map { it.first.episode })
        assertEquals("nothing older than 45 days", listOf(2, 3, 4), CwResurface.since(list, 1, now) { false }.map { it.first.episode })
    }
}
