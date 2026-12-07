package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncIndicatorSettingsTest {
    @Test fun indicatorsDefaultToOnAtTopRight() {
        val settings = savedSettings("{}")
        assertTrue(settings.anilistSyncIndicator)
        assertTrue(settings.malSyncIndicator)
        assertEquals("top-right", settings.syncIndicatorPosition)
    }

    @Test fun legacySwitchMigratesWithoutOverridingTrackerChoice() {
        val legacy = savedSettings("""{"syncIndicator":false}""")
        assertFalse(legacy.anilistSyncIndicator)
        assertFalse(legacy.malSyncIndicator)
        val split = savedSettings("""{"syncIndicator":false,"anilistSyncIndicator":true}""")
        assertTrue(split.anilistSyncIndicator)
        assertFalse(split.malSyncIndicator)
    }

    @Test fun enablingTrackerSurvivesSavingWithLegacySwitchOff() {
        val settings = savedSettings("""{"syncIndicator":false}""").copy(anilistSyncIndicator = true)
        val restored = savedSettings(Net.json.encodeToString(AppSettings.serializer(), settings))
        assertTrue(restored.anilistSyncIndicator)
        assertFalse(restored.malSyncIndicator)
        assertFalse(restored.syncIndicator)
    }
}
