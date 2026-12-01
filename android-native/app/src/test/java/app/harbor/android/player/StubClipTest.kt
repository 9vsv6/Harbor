package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StubClipTest {
    @Test fun readsRuntimes() {
        assertEquals(47, StubClip.runtimeMinutes("47 min"))
        assertEquals(90, StubClip.runtimeMinutes("1h 30min"))
        assertEquals(120, StubClip.runtimeMinutes("2h"))
        assertEquals(24, StubClip.runtimeMinutes("24"))
        assertNull(StubClip.runtimeMinutes(""))
        assertNull(StubClip.runtimeMinutes(null))
    }

    @Test fun aThirtySecondClipForAnEpisodeIsAStub() {
        assertTrue(StubClip.isStub(30_000, "47 min"))
        assertTrue(StubClip.isStub(30_000, null))
        assertTrue(StubClip.isStub(150_000, "1h 30min"))
    }

    @Test fun realVideosAreNot() {
        assertFalse(StubClip.isStub(47 * 60_000L, "47 min"))
        assertFalse(StubClip.isStub(0, "47 min"))
        // A short with no runtime, over 90 s, and a short film whose runtime says it's short.
        assertFalse(StubClip.isStub(120_000, null))
        assertFalse(StubClip.isStub(150_000, "3 min"))
    }
}
