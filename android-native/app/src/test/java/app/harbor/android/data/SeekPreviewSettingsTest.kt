package app.harbor.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekPreviewSettingsTest {
    @Test
    fun `previews are off until asked for`() {
        assertFalse(AppSettings().seekPreviews)
        assertFalse(savedSettings("{}").seekPreviews)
    }

    @Test
    fun `a Seekr key keeps them on until they are turned off`() {
        val withKey = savedSettings("""{"seekrApiKey":"example"}""")
        assertTrue(withKey.seekPreviews)
        assertFalse(savedSettings(encodeSettings(withKey.copy(seekPreviews = false))).seekPreviews)
    }

    @Test
    fun `turning them on lasts`() = assertTrue(savedSettings(encodeSettings(AppSettings(seekPreviews = true))).seekPreviews)
}
