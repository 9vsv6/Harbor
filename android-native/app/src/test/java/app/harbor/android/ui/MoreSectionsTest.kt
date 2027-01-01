package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreSectionsTest {
    @Test fun `five stand in one row, more in even ones`() {
        assertEquals(listOf(2, 5, 3, 4, 4, 5, 5, 5), listOf(2, 5, 6, 7, 8, 9, 10, 12).map(::moreColumns))
    }

    @Test fun `everyone is in at the end, and the nearer ones come first`() {
        for (count in 1..14) {
            for (place in 0 until count) {
                assertEquals(0f, moreItem(0f, place, count), 0f)
                assertEquals(1f, moreItem(1f, place, count), 0.001f)
            }
            if (count > 1) assertTrue(moreItem(0.3f, 0, count) > moreItem(0.3f, count - 1, count))
        }
    }
}
