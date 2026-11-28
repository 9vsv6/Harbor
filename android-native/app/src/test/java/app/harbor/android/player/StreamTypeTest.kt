package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamTypeTest {
    @Test fun recognizesOnlyKnownFilenameExtensions() {
        assertEquals(StreamType.DEFAULT, streamTypeFromFilename("episode.MKV"))
        assertEquals(StreamType.HLS, streamTypeFromFilename("index.M3U8"))
        assertEquals(StreamType.DASH, streamTypeFromFilename("manifest.mpd"))
        assertNull(streamTypeFromFilename("filename"))
        assertNull(streamTypeFromFilename("filename.txt"))
        assertNull(streamTypeFromFilename(null))
    }

    @Test fun recognizesManifestsFromResponseHeaderOrBody() {
        assertEquals(StreamType.HLS, streamTypeFromProbe("application/vnd.apple.MPEGURL", ""))
        assertEquals(StreamType.HLS, streamTypeFromProbe("application/octet-stream", "  #EXTM3U"))
        assertEquals(StreamType.DASH, streamTypeFromProbe("application/dash+xml; charset=utf-8", ""))
        assertEquals(StreamType.DASH, streamTypeFromProbe(null, "<?xml version='1.0'?><MPD>"))
    }

    @Test fun distinguishesProgressiveStreamsFromAnEmptyProbe() {
        assertEquals(StreamType.DEFAULT, streamTypeFromProbe("application/octet-stream", "....ftyp"))
        assertNull(streamTypeFromProbe("application/octet-stream", ""))
    }

    @Test fun cacheKeepsRecentTypesAndSeparatesRequestVariants() {
        val first = StreamProbeKey("https://example.test/stream", emptyMap())
        val variant = first.copy(headers = mapOf("Accept" to "application/dash+xml"))
        val third = first.copy(url = "https://example.test/other")
        val cache = StreamTypeCache(capacity = 2)
        assertNull(cache[first])
        cache[first] = StreamType.DEFAULT
        cache[variant] = StreamType.DASH
        assertEquals(StreamType.DEFAULT, cache[first])
        cache[third] = StreamType.HLS
        assertNull(cache[variant])
        assertEquals(StreamType.DEFAULT, cache[first])
        assertEquals(StreamType.HLS, cache[third])
    }
}
