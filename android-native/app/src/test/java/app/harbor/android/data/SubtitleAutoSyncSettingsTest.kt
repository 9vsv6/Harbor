package app.harbor.android.data

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAutoSyncSettingsTest {
    @Test fun autoSyncDefaultsToOff() {
        assertFalse(AppSettings().subtitleAutoSync)
        assertFalse(savedSettings("{}").subtitleAutoSync)
    }

    @Test fun legacyAutoSyncPreferenceMigrates() {
        assertTrue(savedSettings("""{"autoSyncExperimental":true}""").subtitleAutoSync)
        assertFalse(savedSettings("""{"autoSyncExperimental":false}""").subtitleAutoSync)
    }

    @Test fun explicitCurrentChoiceWinsOverLegacyValue() {
        assertFalse(savedSettings("""{"subtitleAutoSync":false,"autoSyncExperimental":true}""").subtitleAutoSync)
        assertTrue(savedSettings("""{"subtitleAutoSync":true,"autoSyncExperimental":false}""").subtitleAutoSync)
    }

    @Test fun invalidCurrentValueFallsBackToLegacyValue() {
        assertTrue(savedSettings("""{"subtitleAutoSync":{},"autoSyncExperimental":true}""").subtitleAutoSync)
        assertFalse(migrateSubtitleAutoSync(JsonObject(emptyMap())))
    }

    @Test fun moonshineCrc32cMatchesTheStandardVectorAcrossChunks() {
        val crc = MoonshineCrc32c(0xe3069283.toInt())
        crc.update("1234".toByteArray(), 4)
        crc.update("56789!".toByteArray(), 5)
        assertTrue(crc.matches())

        val corrupt = MoonshineCrc32c(0xe3069283.toInt())
        corrupt.update("123456780".toByteArray(), 9)
        assertFalse(corrupt.matches())
    }
}
