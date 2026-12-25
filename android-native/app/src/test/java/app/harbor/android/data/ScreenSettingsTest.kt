package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSettingsTest {
    @Test fun defaultsKeepPreviousArtworkBehaviour() {
        val settings = AppSettings()
        assertTrue(settings.screensaver)
        assertEquals(5, settings.screensaverDelayMin)
        assertEquals("ambient", settings.screensaverStyle)
        assertTrue(settings.screensaverPictures.isEmpty())
        assertEquals(20, settings.screensaverPictureSec)
        assertFalse(settings.screensaverShuffle)
    }

    @Test fun legacyJsonLoadsWithDefaults() {
        val loaded = savedSettings("""{"screensaver":true,"screensaverDelayMin":10}""")
        assertTrue(loaded.screensaver)
        assertEquals(10, loaded.screensaverDelayMin)
        assertEquals("ambient", loaded.screensaverStyle)
        assertTrue(loaded.screensaverPictures.isEmpty())
        assertEquals(20, loaded.screensaverPictureSec)
        assertFalse(loaded.screensaverShuffle)
    }

    @Test fun newScreensaverFieldsRoundTripFlat() {
        val original = AppSettings(
            screenGroup = ScreenSettings(
                screensaver = true,
                screensaverDelayMin = 3,
                screensaverStyle = "custom",
                screensaverPictures = listOf("https://example.com/a.jpg", "http://example.com/b.png"),
                screensaverPictureSec = 30,
                screensaverShuffle = true,
            ),
        )
        val json = encodeSettings(original)
        assertTrue(json.contains("\"screensaverStyle\":\"custom\""))
        assertFalse(json.contains("\"screenGroup\""))

        val decoded = savedSettings(json)
        assertEquals(original.screenGroup, decoded.screenGroup)
        assertEquals("custom", decoded.screensaverStyle)
        assertEquals(listOf("https://example.com/a.jpg", "http://example.com/b.png"), decoded.screensaverPictures)
        assertEquals(30, decoded.screensaverPictureSec)
        assertTrue(decoded.screensaverShuffle)
    }
}
