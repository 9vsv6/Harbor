package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AddonLogosTest {
    @Test fun torboxStreamsFindTheTorboxMark() {
        assertEquals("TorBox", debridServiceIn("[TB⚡️☁️]\nFHD🚀1080p [StremThru Torz]"))
        assertEquals("file:///android_asset/addon-logos/torbox.png", AddonLogos.bundled("", "TorBox"))
        assertEquals("file:///android_asset/addon-logos/aiostreams.png", AddonLogos.bundled("com.aiostreams.viren070", "AIOStreams"))
        assertEquals("file:///android_asset/addon-logos/torbox.png", AddonLogos.bundled("tb-library", "TorBox Library"))
    }
}
