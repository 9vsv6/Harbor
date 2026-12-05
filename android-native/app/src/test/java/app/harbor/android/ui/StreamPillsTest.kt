package app.harbor.android.ui

import app.harbor.android.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamPillsTest {
    private fun stream(description: String) = Stream(name = "[TB] 4K UHD", description = description)

    @Test fun dualWhenEnglishAndJapanese() {
        assertEquals(DubSub.Dual, streamDubSub(stream("DD | AAC | FLAC | 5.1 | 2.0 | RU / GB / JP"), anime = true))
        assertEquals(DubSub.Dual, streamDubSub(stream("Audio 🇯🇵 🇺🇸"), anime = true))
    }

    @Test fun subWhenOnlyJapanese() {
        assertEquals(DubSub.Sub, streamDubSub(stream("DTS-HD MA | FLAC | 2.0 | 5.1 | JP"), anime = true))
    }

    @Test fun dubWhenOnlyEnglish() {
        assertEquals(DubSub.Dub, streamDubSub(stream("English dub 1080p"), anime = true))
    }

    @Test fun noPillOutsideAnimeOrWithoutLanguages() {
        assertNull(streamDubSub(stream("RU / GB / JP"), anime = false))
        assertNull(streamDubSub(stream("BLURAY HEVC 10bit"), anime = true))
    }

    @Test fun imaxEditionAndBadge() {
        val s = stream("INTERSTELLAR 2014 2160P PROPER IMAX REMUX DV HDR10+ TRUEHD 7 1 ATMOS")
        assertEquals("IMAX", streamEdition(s))
        assertTrue(BadgeKind.Imax in streamBadgeKinds(s))
    }

    @Test fun directorsCut() {
        assertEquals("DIRECTORS CUT", streamEdition(stream("Movie.2001.Directors.Cut.1080p")))
    }
}
