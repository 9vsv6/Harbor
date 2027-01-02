package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoToneTest {
    @Test fun `a TV logo is read as large as its largest place`() {
        // A 1080p page is 960 units wide at two dots each; the title page gives a logo 240 x 90 of them, the queue 300 across.
        val (width, height) = tvLogoSize(1920)
        assertEquals(600, width)
        assertTrue(height in 180..220)
    }
    @Test fun `a 4K page reads it twice as large`() = assertEquals(1200 to 426, tvLogoSize(3840))
}
