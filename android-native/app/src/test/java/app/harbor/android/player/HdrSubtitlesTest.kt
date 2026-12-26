package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

class HdrSubtitlesTest {
    @Test fun ordinaryVideoLeavesSubtitlesAlone() {
        assertEquals(1f, HdrSubtitles.boost(1f))
        assertEquals(1f, HdrSubtitles.boost(0.5f))
        assertEquals(1f, HdrSubtitles.boost(Float.NaN))
        assertEquals(1f, HdrSubtitles.encoded(1f))
    }

    @Test fun hdrLiftsThemButNotToThePeak() {
        assertEquals(1.8f, HdrSubtitles.boost(1.8f))
        assertEquals(2.5f, HdrSubtitles.boost(8f))
    }
}
