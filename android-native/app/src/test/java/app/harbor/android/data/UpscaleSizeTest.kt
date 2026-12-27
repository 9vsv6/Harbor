package app.harbor.android.data

import app.harbor.android.data.manga.upscale.UpscaleEligibility.fitsWhenDoubled
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpscaleSizeTest {
    @Test fun `ordinary pages are upscaled, ones too big to draw twice the size are not`() {
        assertTrue(fitsWhenDoubled(800, 1200))
        assertTrue(fitsWhenDoubled(1600, 2400))
        assertTrue(fitsWhenDoubled(700, 8800))
        assertFalse(fitsWhenDoubled(800, 8000))
        assertFalse(fitsWhenDoubled(3000, 3000))
    }
}
