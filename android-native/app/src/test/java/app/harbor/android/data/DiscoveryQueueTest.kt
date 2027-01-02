package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

class DiscoveryQueueTest {
    private fun title(id: String, vararg genres: String, year: String = "2015") = Meta(id = id, type = "movie", name = id, poster = "p", genres = genres.toList(), releaseInfo = year)
    private val pool = listOf(title("a", "Drama"), title("b", "Horror"), title("c", "Comedy", year = "1994")).map { QueueEntry(it, "Trending") }
    private fun ids(book: TasteBook, now: Long = 0) = DiscoveryQueue.line(pool, book, now).map { it.meta.id }

    @Test fun withoutTasteTheDaysOrderStays() { assertEquals(listOf("a", "b", "c"), ids(TasteBook())) }

    @Test fun titlesLikeTheOnesYouPickedComeFirst() {
        assertEquals("b", ids(TasteBook().toggleLike(title("x", "Horror", year = "1970"))).first())
        assertEquals("c", ids(TasteBook().toggleLike(title("x", "Western", year = "1991"))).first())
    }

    @Test fun skippedTitlesComeBackAfterTwoWeeksAndBlockedOnesNever() {
        val book = TasteBook().snooze("a", now = 1000).block("b")
        assertEquals(listOf("c"), ids(book, now = 2000))
        assertEquals(listOf("a", "c"), ids(book, now = 1000 + TasteBook.SNOOZE_MS))
    }

    @Test fun likingTwiceTakesItBack() {
        val once = TasteBook().toggleLike(pool[0].meta)
        assertEquals(listOf("b", "c"), ids(once))
        assertTrue(once.toggleLike(pool[0].meta).liked.isEmpty())
    }

    @Test fun setupTitlesAreDealtFromEachListInTurn() {
        val mixed = TasteTitles.mix(listOf(listOf(title("a"), title("b")), listOf(title("c"), title("a")), emptyList()), cap = 3)
        assertEquals(listOf("a", "c", "b"), mixed.map { it.id })
    }
}
