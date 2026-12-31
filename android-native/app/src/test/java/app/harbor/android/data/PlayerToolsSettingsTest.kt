package app.harbor.android.data

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerToolsSettingsTest {
    @Test fun thePlayerLayoutIsSavedFlatAndReadBack() {
        val settings = AppSettings().withPlayerTools { it.copy(playerToolPlaces = mapOf("screenshot" to "more"), playerClock = true, playerQualityBadge = false) }
        val saved = Net.json.parseToJsonElement(encodeSettings(settings)) as JsonObject
        assertFalse("playerToolsGroup" in saved)
        assertTrue("playerToolPlaces" in saved)
        val read = Net.json.decodeFromJsonElement(AppSettings.serializer(), nestSettingsGroups(saved))
        assertEquals(settings.playerToolsGroup, read.playerToolsGroup)
    }

    @Test fun settingsSavedBeforeKeepTheUsualLayout() {
        val read = Net.json.decodeFromJsonElement(AppSettings.serializer(), nestSettingsGroups(JsonObject(emptyMap())))
        assertEquals(PlayerToolsSettings(), read.playerToolsGroup)
    }
}
