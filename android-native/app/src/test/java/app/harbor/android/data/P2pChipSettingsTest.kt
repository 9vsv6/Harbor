package app.harbor.android.data

import app.harbor.android.data.profilesync.ProfileSyncPrefs
import app.harbor.android.data.profilesync.SyncPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pChipSettingsTest {
    private fun AppSettings.chip(on: Boolean) = copy(torrentGroup = torrentGroup.copy(playerP2pChip = on))

    @Test fun offForNewAndOlderSettings() {
        assertFalse(AppSettings().playerP2pChip)
        for (saved in listOf("{}", """{"playerP2pChip":true}""", """{"torrentGroup":{"playerP2pChip":true}}"""))
            assertFalse(saved, savedSettings(saved).playerP2pChip)
        // Only the chip: the other torrent choices stay.
        assertEquals(50, savedSettings("""{"playerP2pChip":true,"streamCacheMaxGb":50}""").streamCacheMaxGb)
    }

    @Test fun turningItOnAfterwardsLasts() {
        val on = savedSettings("""{"playerP2pChip":true}""").chip(true)
        assertTrue(savedSettings(encodeSettings(on)).playerP2pChip)
        assertFalse(savedSettings(encodeSettings(on.chip(false))).playerP2pChip)
    }

    @Test fun anAccountThatStillHasItOnDoesNotTurnItBackOn() {
        fun prefs(s: AppSettings) = SyncPrefs(s, PlayerPrefs(), true)
        val account = ProfileSyncPrefs.read(prefs(AppSettings().chip(true)), shared = false, base = null)
        val mine = prefs(savedSettings("""{"playerP2pChip":true}"""))
        val merged = ProfileSyncPrefs.merge(ProfileSyncPrefs.read(mine, false, account), account, account)
        assertFalse(ProfileSyncPrefs.apply(mine, merged, shared = false).settings.playerP2pChip)
    }
}
