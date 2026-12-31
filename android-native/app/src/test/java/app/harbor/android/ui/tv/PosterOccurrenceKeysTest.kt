package app.harbor.android.ui.tv

import app.harbor.android.data.Meta
import org.junit.Assert.assertEquals
import org.junit.Test

class PosterOccurrenceKeysTest {
    private val first = Meta(id = "tt1", type = "movie")
    private val second = Meta(id = "kitsu:2", type = "series")

    @Test
    fun duplicateTitlesReceiveUniqueKeys() {
        val keys = posterOccurrenceKeys(listOf(first, second, first, first.copy(name = "Alternate title")))
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun unrelatedInsertionsAndReorderingPreserveKeys() {
        val original = posterOccurrenceKeys(listOf(first, second, first))
        val inserted = Meta(id = "tt3", type = "movie")
        val updated = posterOccurrenceKeys(listOf(second, first, inserted, first))
        assertEquals(original, listOf(updated[1], updated[0], updated[3]))
    }

    @Test
    fun storedFocusFollowsAReorderedPosterAndFallsBackIfItDisappears() {
        val original = posterOccurrenceKeys(listOf(first, second, first))
        val reordered = posterOccurrenceKeys(listOf(first, first, second))
        assertEquals(1, posterFocusIndex(reordered, original[2], previousIndex = 2))
        assertEquals(2, posterFocusIndex(reordered, original[1], previousIndex = 1))
        assertEquals(1, posterFocusIndex(listOf(original[0], original[2]), original[1], previousIndex = 1))
        assertEquals(0, posterFocusIndex(reordered, null, previousIndex = 0))
    }
}
