package app.harbor.android.ui

import app.harbor.android.data.Meta
import app.harbor.android.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchKindsTest {
    private val film = Meta("tt1", "movie", "Dune")
    private val show = Meta("tt2", "series", "Dune: Prophecy")
    private val anime = Meta("kitsu:1", "series", "Dune the Animation")
    private val channel = Meta("ch1", "channel", "Dune TV")
    private val person = Tmdb.PersonHit(1, "Timothée Chalamet", "photo", "Dune")

    @Test fun countsEachKindFoundAndPutsAllFirst() {
        val kinds = searchKinds(SearchFound(listOf(film, show, anime, channel, film.copy(id = "tt3")), listOf(person)))
        assertEquals(
            listOf(SearchKind.All to 6, SearchKind.Movies to 2, SearchKind.Shows to 1, SearchKind.Anime to 1, SearchKind.People to 1),
            kinds,
        )
        assertNull(searchKind(channel))
    }

    @Test fun nothingFoundOffersNoKinds() = assertTrue(searchKinds(SearchFound(emptyList(), emptyList())).isEmpty())

    @Test fun namesMatchWithoutAccentsOrCase() {
        assertTrue(sameName("Timothée Chalamet", " timothee chalamet "))
        assertFalse(sameName("Timothée Chalamet", "timothee"))
        assertFalse(sameName("!!", "?"))
    }
}
