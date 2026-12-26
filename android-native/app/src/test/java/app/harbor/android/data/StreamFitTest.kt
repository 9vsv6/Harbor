package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamFitTest {
    // As AIOStreams writes them (the sources seen on a Realtek TV for The Odyssey).
    private val remux4k = Stream(name = "4K UHD", title = "4K UHD REMUX HEVC HDR10\n92.67 GB | 2h:52m:35s\nThe Odyssey 2026 2160p UHD BluRay REMUX")
    private val remux1080 = Stream(name = "1080p", title = "1080p REMUX AVC\n48.24 GB | 2h:52m:35s")
    private val bluray1080 = Stream(name = "1080p", title = "1080p BluRay x264 DDP5.1\n13.76 GB | 2h:52m:35s")
    private val unsized = Stream(name = "1080p", title = "1080p WEB-DL")

    @Test fun bitrateFromSizeAndRunningTime() {
        val bps = StreamFit.bitrate(remux4k, "movie")
        assertNotNull(bps)
        assertEquals(77.0, bps!! / 1e6, 2.0) // 92.67 GiB over 2 h 52 m: about 77 Mbit/s
        assertEquals(11.4, StreamFit.bitrate(bluray1080, "movie")!! / 1e6, 1.0)
        assertNull(StreamFit.bitrate(unsized, "movie"))
    }

    @Test fun aFullHdTvOverWifiPrefersWhatItCanPlay() {
        StreamFit.setForTest(screen = 1080, bps = 29_000_000)
        assertFalse(StreamFit.fits(remux4k, "movie"))   // taller than the screen
        assertFalse(StreamFit.fits(remux1080, "movie")) // ~37 Mbit/s over a 29 Mbit/s link
        assertTrue(StreamFit.fits(bluray1080, "movie"))
        assertTrue(StreamFit.fits(unsized, "movie"))    // unknown counts as fitting
        assertNotNull(StreamFit.heavyReason(remux4k, "movie"))
        assertNull(StreamFit.heavyReason(bluray1080, "movie"))
    }

    @Test fun nothingMeasuredYetOnlyTheScreenDecides() {
        StreamFit.setForTest(screen = 2160, bps = 0)
        assertTrue(StreamFit.fits(remux4k, "movie"))
        assertTrue(StreamFit.fits(remux1080, "movie"))
        assertNull(StreamFit.heavyReason(remux4k, "movie"))
    }

    @Test fun aWeakTvStops4kAndHdrButNot1080p() {
        StreamFit.setForTest(screen = 1080, bps = 0, constrained = true)
        try {
            assertNotNull(StreamFit.tooHeavy(remux4k))
            assertNull(StreamFit.tooHeavy(remux1080))
            assertNull(StreamFit.tooHeavy(bluray1080))
            assertNotNull(StreamFit.tooHeavy(Stream(name = "1080p", title = "1080p WEB-DL DV HEVC")))
            // "Best quality" in Settings: you asked for it, so nothing is stopped.
            StreamFit.allowHeavy = true
            assertNull(StreamFit.tooHeavy(remux4k))
        } finally {
            StreamFit.allowHeavy = false
            StreamFit.setForTest(screen = 0, bps = 0)
        }
    }

    @Test fun aTvWithoutAnAv1DecoderLeavesAv1Aside() {
        val av1 = Stream(name = "1080p", title = "[Trix] Spy x Family S01 (BD 1080p AV1)")
        assertTrue(StreamFit.decodes(av1))
        StreamFit.setForTest(screen = 1080, bps = 0, constrained = true, softwareAv1 = true)
        try {
            assertFalse(StreamFit.decodes(av1))
            assertTrue(StreamFit.decodes(bluray1080))
            assertTrue(StreamFit.decodes(Stream(name = "1080p", title = "Show 03 1080p HEVC 10bit")))
            assertFalse(StreamFit.decodes(Stream(name = "1080p", title = "Show 03 1080p Hi10P")))
            assertNotNull(StreamFit.tooHeavy(av1))
            // At 720p the processor keeps up; an unlabelled one may be anything.
            assertTrue(StreamFit.decodes(Stream(name = "720p", title = "Show 03 720p AV1")))
            assertTrue(StreamFit.decodes(Stream(name = "720p", title = "Show 03 720p Hi10P")))
            assertNull(StreamFit.tooHeavy(Stream(name = "720p", title = "Show 03 720p Hi10P")))
            assertFalse(StreamFit.decodes(Stream(name = "Show 03", title = "Hi10P")))
        } finally { StreamFit.setForTest(screen = 0, bps = 0) }
    }

    @Test fun switchingByItselfTriesWhatTheTvPlaysFirst() {
        val sources = listOf(remux4k, bluray1080, unsized)
        assertEquals(sources, StreamFit.comfortableFirst(sources) { it })
        StreamFit.setForTest(screen = 1080, bps = 0, constrained = true)
        try { assertEquals(listOf(bluray1080, unsized, remux4k), StreamFit.comfortableFirst(sources) { it }) }
        finally { StreamFit.setForTest(screen = 0, bps = 0) }
    }

    @Test fun aStrongDeviceIsNeverStopped() {
        StreamFit.setForTest(screen = 1080, bps = 0, constrained = false)
        assertNull(StreamFit.tooHeavy(remux4k))
    }
}
