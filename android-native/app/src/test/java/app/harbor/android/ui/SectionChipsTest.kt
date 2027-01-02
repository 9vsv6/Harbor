package app.harbor.android.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SectionChipsTest {
    private val lefts = floatArrayOf(0f, 100f, 200f)
    private val widths = listOf(80, 90, 120)

    @Test fun `the capsule stands on the open place`() = assertEquals(200f to 120f, capsule(openPlaces(2, 3), lefts, widths))
    @Test fun `half way it is between the two`() = assertEquals(100f to 100f, capsule(floatArrayOf(0.5f, 0f, 0.5f), lefts, widths))
    @Test fun `with none open there is none`() = assertEquals(0f to 0f, capsule(openPlaces(-1, 3), lefts, widths))
    @Test fun `no place is open for a page outside the bar`() = assertArrayEquals(floatArrayOf(0f, 0f), openPlaces(-1, 2), 0f)
}
