package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BellShowsTest {
    /** How the bell picked its shows before, reading the dates again for every comparison. */
    private fun old(library: List<LibraryItem>) = library
        .filter { it.type == "series" && it.id.startsWith("tt") && !it.removed && !it.temp && CwResurface.parseTime(it.state?.lastWatched ?: it.mtime) > 0 }
        .sortedByDescending { CwResurface.parseTime(it.state?.lastWatched ?: it.mtime) }.take(CwResurface.BELL_SHOWS)
        .map { it to CwResurface.parseTime(it.state?.lastWatched ?: it.mtime) }

    private val oddDates = listOf(
        null, "", " ", "yesterday", "2026-02-30T00:00:00Z", "2026-01-01", "1970-01-01T00:00:00Z", "1969-12-31T23:59:59Z",
        "+1000000000-12-31T23:59:59Z", "2026-01-01T00:00:00Z", "2026-01-01T00:00:00.000Z", "2026-01-01T00:00:00.0004Z",
    )

    private fun date(random: Random, spread: Long): String? =
        if (random.nextInt(4) == 0) oddDates.random(random)
        else java.time.Instant.ofEpochMilli(1_760_000_000_000 + random.nextLong(spread)).toString()

    private fun library(random: Random, size: Int, spread: Long) = List(size) { i ->
        LibraryItem(
            id = if (random.nextInt(8) == 0) "kitsu:$i" else "tt$i", type = if (random.nextInt(5) == 0) "movie" else "series", name = "Show $i",
            removed = random.nextInt(10) == 0, temp = random.nextInt(10) == 0, mtime = date(random, spread),
            state = if (random.nextInt(4) == 0) null else LibraryState(lastWatched = date(random, spread)),
        )
    }

    @Test fun sameShowsInTheSameOrderAsBefore() {
        val random = Random(1)
        repeat(600) { round ->
            // A spread of 5 ms makes most dates equal: shows watched together keep the library's order.
            val library = library(random, random.nextInt(400), if (round % 2 == 0) 5 else 100_000_000_000)
            assertEquals(old(library), CwResurface.bellShows(library))
        }
        val big = library(random, 20_000, 1_000_000)
        assertEquals(old(big), CwResurface.bellShows(big))
    }

    @Test fun nothingToLookAt() {
        assertTrue(CwResurface.bellShows(emptyList()).isEmpty())
        assertTrue(CwResurface.bellShows(oddDates.take(9).mapIndexed { i, d -> LibraryItem("tt$i", "series", mtime = d) }).isEmpty())
    }

    @Test fun anUnreadableWatchDateDoesNotFallBackToTheEditDate() {
        val item = LibraryItem("tt1", "series", mtime = "2026-01-01T00:00:00Z", state = LibraryState(lastWatched = "soon"))
        assertTrue(CwResurface.bellShows(listOf(item)).isEmpty())
        assertEquals(1, CwResurface.bellShows(listOf(item.copy(state = LibraryState()))).size)
    }
}
