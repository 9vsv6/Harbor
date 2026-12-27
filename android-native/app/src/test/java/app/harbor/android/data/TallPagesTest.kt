package app.harbor.android.data

import app.harbor.android.data.manga.TallPages
import org.junit.Assert.assertEquals
import org.junit.Test

class TallPagesTest {
    @Test fun `slices cover every row once`() {
        val cuts = TallPages.cuts(8694)
        assertEquals((0 until 8694).toList(), cuts.flatten())
        assertEquals(listOf(2048, 2048, 2048, 2048, 502), cuts.map { it.count() })
        assertEquals(listOf(0 until 2048), TallPages.cuts(2048))
    }

    @Test fun `a page is shrunk only while it stays as wide as the screen`() {
        assertEquals(1, TallPages.sampleFor(800, 1080))
        assertEquals(1, TallPages.sampleFor(1600, 1080))
        assertEquals(2, TallPages.sampleFor(2160, 1080))
        assertEquals(4, TallPages.sampleFor(5000, 1080))
        assertEquals(1, TallPages.sampleFor(5000, 0))
    }
}
