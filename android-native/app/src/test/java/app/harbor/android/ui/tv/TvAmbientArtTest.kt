package app.harbor.android.ui.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class TvAmbientArtTest {
    @Test fun `a wide backdrop is cut at its sides`() = assertArrayEquals(intArrayOf(153, 1126, 720), coverCut(1280, 720, 1459, 1080))
    @Test fun `a tall picture keeps its top`() = assertArrayEquals(intArrayOf(0, 500, 370), coverCut(500, 750, 1459, 1080))
    @Test fun `one of the same shape is kept whole`() = assertArrayEquals(intArrayOf(0, 960, 540), coverCut(960, 540, 1920, 1080))
}
