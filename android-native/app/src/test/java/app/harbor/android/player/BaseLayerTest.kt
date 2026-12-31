package app.harbor.android.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseLayerTest {
    @Test fun onlyBlurayDolbyVisionFallsBackToItsHdr10Picture() {
        assertTrue(BaseLayer.profile7("dvhe.07.06"))
        assertTrue(BaseLayer.profile7("dvh1.07.06"))
        assertFalse(BaseLayer.profile7("dvhe.05.06"))
        assertFalse(BaseLayer.profile7("dvhe.08.06"))
        assertFalse(BaseLayer.profile7("hvc1.2.4.L153"))
        assertFalse(BaseLayer.profile7(null))
    }

    @Test fun onlyRealteksDolbyDecodersAreLeftAlone() {
        assertTrue(BaseLayer.hangsWithoutDolbyScreen("OMX.realtek.video.dvhe.stn.decoder"))
        assertTrue(BaseLayer.hangsWithoutDolbyScreen("OMX.realtek.video.dvav.se.decoder"))
        assertFalse(BaseLayer.hangsWithoutDolbyScreen("OMX.realtek.video.decoder"))
        assertFalse(BaseLayer.hangsWithoutDolbyScreen("OMX.MTK.VIDEO.DECODER.DVHE.STN"))
    }
}
