package app.harbor.android.data.manga

import app.harbor.android.data.manga.upscale.MangaPageTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC tests/manga-page-color.test.ts and manga-upscale-tone.test.ts, the parts that don't need a canvas. */
class MangaPageToneTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test fun grayPagesHaveNoChroma() {
        assertFalse(MangaPageTone.hasPageChroma(IntArray(128 * 128) { rgb(it % 256, it % 256, it % 256) }))
    }

    @Test fun faintColorStillCounts() {
        val px = IntArray(128 * 128) { rgb(200, 200, 200) }
        for (i in 0 until 40) px[i] = rgb(220, 150, 150)
        assertTrue(MangaPageTone.hasPageChroma(px))
    }

    @Test fun smoothGradientIsSmooth() {
        val size = MangaPageTone.TILE * MangaPageTone.GRID
        val px = IntArray(size * size) { val v = 60 + (it % size) * 120 / size; rgb(v, v, v) }
        assertTrue(MangaPageTone.hasSmoothMonochromeShading(px, size, size))
    }

    @Test fun screentoneIsNotSmooth() {
        val size = MangaPageTone.TILE * MangaPageTone.GRID
        val px = IntArray(size * size) { val x = it % size; val y = it / size; if ((x + y) % 2 == 0) rgb(40, 40, 40) else rgb(210, 210, 210) }
        assertFalse(MangaPageTone.hasSmoothMonochromeShading(px, size, size))
    }

    @Test fun darkenedMidtonesAreBroughtBack() {
        val w = 32; val h = 32
        val source = IntArray(w * h) { rgb(128, 128, 128) }
        val enhanced = IntArray(w * h * 4) { rgb(100, 100, 100) }
        MangaPageTone.preserveBestTone(source, enhanced, w, h)
        val v = (enhanced[w * 2 * h + w] shr 16) and 0xFF
        assertEquals(128.0, v.toDouble(), 3.0)
    }

    @Test fun whitePaperStaysWhite() {
        val w = 32; val h = 32
        val source = IntArray(w * h) { rgb(240, 240, 240) }
        val enhanced = IntArray(w * h * 4) { rgb(255, 255, 255) }
        MangaPageTone.preserveBestTone(source, enhanced, w, h)
        assertEquals(255, (enhanced[100] shr 16) and 0xFF)
    }
}
