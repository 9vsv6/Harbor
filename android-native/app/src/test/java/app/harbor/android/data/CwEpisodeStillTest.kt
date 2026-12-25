package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CwEpisodeStillTest {
    private fun card(id: String, video: String, type: String = "series", season: Int? = 1, episode: Int? = 3) =
        CwItem(Meta(id = id, type = type, name = "x"), video, 60_000, 600_000, season, episode, 0)

    @Test fun onlyAnEpisodeYouAreIn() {
        val card = card("tt1", "tt1:1:3")
        assertNotNull(CwEpisodeStill.key(card))
        assertNull(CwEpisodeStill.key(card.copy(upNext = true)))
        assertNull(CwEpisodeStill.key(card.copy(upNext = true, caughtUp = true)))
        assertNull(CwEpisodeStill.key(card("tt2", "tt2", "movie", null, null)))
    }

    @Test fun animeByItsVideoOrItsOwnId() {
        assertEquals("48293" to 15, CwEpisodeStill.kitsu(card("kitsu:48293", "kitsu:48293:15", episode = 15)))
        assertEquals("48293" to 15, CwEpisodeStill.kitsu(card("tt9", "kitsu:48293:15", episode = 2)))
        assertEquals("7" to 3, CwEpisodeStill.kitsu(card("kitsu:7", "other")))
        assertNull(CwEpisodeStill.kitsu(card("tt1", "tt1:1:3")))
    }

    @Test fun offUntilChosenAndKept() {
        assertEquals(false, AppSettings().cwPreferEpisodeStill)
        val on = AppSettings().let { it.copy(homeGroup = it.homeGroup.copy(cwPreferEpisodeStill = true)) }
        assertEquals(true, savedSettings(encodeSettings(on)).cwPreferEpisodeStill)
        // As PC names it, beside the other settings.
        assertEquals(true, savedSettings("""{"cwPreferEpisodeStill":true}""").cwPreferEpisodeStill)
    }
}
