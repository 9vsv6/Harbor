package app.harbor.android.data

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAutoSyncSettingsTest {
    @Test fun autoSyncIsOnByDefault() {
        assertTrue(AppSettings().subtitleAutoSync)
        assertTrue(migrateSubtitleAutoSync(JsonObject(emptyMap())))
    }

    @Test fun olderSettingsAreTurnedOnOnce() {
        for (saved in listOf("{}", """{"subtitleAutoSync":false}""", """{"autoSyncExperimental":false}""", """{"subtitleAutoSync":{}}"""))
            assertTrue(saved, savedSettings(saved).subtitleAutoSync)
    }

    @Test fun turningItOffAfterwardsLasts() {
        val off = savedSettings("{}").copy(subtitleAutoSync = false)
        assertFalse(savedSettings(encodeSettings(off)).subtitleAutoSync)
        assertTrue(savedSettings(encodeSettings(off.copy(subtitleAutoSync = true))).subtitleAutoSync)
    }

    @Test fun adultContentStaysAsItWasForOlderSettingsAndIsHiddenForNewOnes() {
        assertEquals(AdultContent.HIDE, AppSettings().adultContent)
        assertEquals(AdultContent.HIDE, savedSettings(encodeSettings(AppSettings())).adultContent)
        val older = savedSettings("""{"heroAutoRotate":false}""")
        assertEquals(AdultContent.BEFORE, older.adultContent)
        assertEquals(AdultContent.BEFORE, savedSettings(encodeSettings(older)).adultContent)
        val shown = older.copy(policyGroup = older.policyGroup.copy(adultContent = AdultContent.SHOW))
        assertEquals(AdultContent.SHOW, savedSettings(encodeSettings(shown)).adultContent)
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
