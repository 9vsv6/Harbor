package app.harbor.android.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvScreensaverTest {
    @Test fun styleFromIdDefaultsToArtwork() {
        assertEquals(ScreensaverStyle.Artwork, ScreensaverStyle.fromId("ambient"))
        assertEquals(ScreensaverStyle.DarkClock, ScreensaverStyle.fromId("dark"))
        assertEquals(ScreensaverStyle.MyPictures, ScreensaverStyle.fromId("custom"))
        assertEquals(ScreensaverStyle.Artwork, ScreensaverStyle.fromId(null))
        assertEquals(ScreensaverStyle.Artwork, ScreensaverStyle.fromId("unknown"))
    }

    @Test fun normalizePictureUrlAcceptsHttpAndHttpsOnly() {
        assertEquals("https://example.com/a.jpg", normalizePictureUrl("  https://example.com/a.jpg  "))
        assertEquals("http://192.168.1.5:8080/Pic.PNG?v=1", normalizePictureUrl("HTTP://192.168.1.5:8080/Pic.PNG?v=1"))
        assertEquals("https://Example.COM/Path/Photo.webp", normalizePictureUrl("HTTPS://Example.COM/Path/Photo.webp"))
        assertNull(normalizePictureUrl(""))
        assertNull(normalizePictureUrl("   "))
        assertNull(normalizePictureUrl("example.com/a.jpg"))
        assertNull(normalizePictureUrl("ftp://example.com/a.jpg"))
        assertNull(normalizePictureUrl("file:///sdcard/a.jpg"))
        assertNull(normalizePictureUrl("javascript:alert(1)"))
        assertNull(normalizePictureUrl("https://"))
        assertNull(normalizePictureUrl("https:///path.jpg"))
        assertNull(normalizePictureUrl("https://user:pass@example.com/a.jpg"))
        assertNull(normalizePictureUrl("https://example.com/a b.jpg"))
        assertNull(normalizePictureUrl("https://example.com/a.jpg\nhttps://b.com/b.jpg"))
    }

    @Test fun addAndRemovePictureUrlsDeduplicateAndValidate() {
        val added = addPictureUrl(emptyList(), "HTTPS://example.com/1.jpg")
        assertEquals(listOf("https://example.com/1.jpg"), added)
        assertEquals(added, addPictureUrl(added, "https://example.com/1.jpg"))
        assertEquals(added, addPictureUrl(added, "not-a-url"))
        val two = addPictureUrl(added, "http://example.com/2.png")
        assertEquals(listOf("https://example.com/1.jpg", "http://example.com/2.png"), two)
        assertEquals(listOf("http://example.com/2.png"), removePictureUrl(two, "https://example.com/1.jpg"))
    }

    @Test fun resolveModeHandlesDarkClockAndFallbackToArtwork() {
        val pics = listOf("https://example.com/1.jpg", "https://example.com/2.jpg")
        // Dark clock works even with no artwork or pictures.
        assertEquals(ScreensaverStyle.DarkClock, resolveScreensaverMode(ScreensaverStyle.DarkClock, emptyList(), emptySet(), hasArtwork = false))
        assertTrue(canShowScreensaver(ScreensaverStyle.DarkClock, emptyList(), emptySet(), hasArtwork = false))

        // My pictures works with playable pictures even if artwork is empty.
        assertEquals(ScreensaverStyle.MyPictures, resolveScreensaverMode(ScreensaverStyle.MyPictures, pics, emptySet(), hasArtwork = false))
        assertEquals(ScreensaverStyle.MyPictures, resolveScreensaverMode(ScreensaverStyle.MyPictures, pics, setOf(pics[0]), hasArtwork = false))

        // When all pictures fail (or list is empty), My pictures falls back to Artwork.
        assertEquals(ScreensaverStyle.Artwork, resolveScreensaverMode(ScreensaverStyle.MyPictures, pics, pics.toSet(), hasArtwork = true))
        assertEquals(ScreensaverStyle.Artwork, resolveScreensaverMode(ScreensaverStyle.MyPictures, emptyList(), emptySet(), hasArtwork = true))

        // When neither pictures nor artwork are available, nothing can show.
        assertNull(resolveScreensaverMode(ScreensaverStyle.MyPictures, pics, pics.toSet(), hasArtwork = false))
        assertNull(resolveScreensaverMode(ScreensaverStyle.Artwork, pics, emptySet(), hasArtwork = false))
        assertFalse(canShowScreensaver(ScreensaverStyle.Artwork, pics, emptySet(), hasArtwork = false))
    }

    @Test fun pictureIndexingSequentialAndShuffleNeverRepeats() {
        assertEquals(0, initialPictureIndex(5, shuffle = false))
        assertEquals(3, initialPictureIndex(5, shuffle = true) { 3 })
        assertEquals(0, initialPictureIndex(1, shuffle = true) { 0 })

        assertEquals(1, nextPictureIndex(0, 3, shuffle = false))
        assertEquals(2, nextPictureIndex(1, 3, shuffle = false))
        assertEquals(0, nextPictureIndex(2, 3, shuffle = false))
        assertEquals(0, nextPictureIndex(0, 1, shuffle = true))

        for (current in 0 until 4) {
            for (pick in 0 until 3) {
                val next = nextPictureIndex(current, 4, shuffle = true) { pick }
                assertTrue("shuffle must advance to a different index", next != current)
                assertTrue(next in 0 until 4)
            }
        }
    }

    @Test fun darkClockAnchorsMirrorInRtlAndClampToBounds() {
        val ltrBottomEnd = darkClockAnchorPosition(0, 1920f, 1080f, 300f, 120f, 48f, rtl = false)
        assertEquals(1920f - 300f - 48f, ltrBottomEnd.first, 0.01f)
        assertEquals(1080f - 120f - 48f, ltrBottomEnd.second, 0.01f)

        val ltrTopStart = darkClockAnchorPosition(2, 1920f, 1080f, 300f, 120f, 48f, rtl = false)
        assertEquals(48f, ltrTopStart.first, 0.01f)
        assertEquals(48f, ltrTopStart.second, 0.01f)

        // In RTL, End is physical left and Start is physical right.
        val rtlBottomEnd = darkClockAnchorPosition(0, 1920f, 1080f, 300f, 120f, 48f, rtl = true)
        assertEquals(48f, rtlBottomEnd.first, 0.01f)
        assertEquals(1080f - 120f - 48f, rtlBottomEnd.second, 0.01f)

        val rtlTopStart = darkClockAnchorPosition(2, 1920f, 1080f, 300f, 120f, 48f, rtl = true)
        assertEquals(1920f - 300f - 48f, rtlTopStart.first, 0.01f)
        assertEquals(48f, rtlTopStart.second, 0.01f)

        // Clamps safely when clock is wider than container.
        val clamped = darkClockAnchorPosition(0, 200f, 100f, 300f, 120f, 48f, rtl = false)
        assertEquals(0f, clamped.first, 0.01f)
        assertEquals(0f, clamped.second, 0.01f)

        val (dx, dy) = darkClockOrbitOffset(1, density = 2f)
        assertEquals(-16f, dx, 0.01f)
        assertEquals(10f, dy, 0.01f)
    }
}
