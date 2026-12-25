package app.harbor.android.ui

import app.harbor.android.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamPillsTest {
    private fun stream(description: String) = Stream(name = "[TB] 4K UHD", description = description)

    // Answers taken from Harbor PC's parser-sound.ts.
    @Test fun dualWhenTheSourceSaysSo() {
        assertEquals(DubSub.Dual, streamDubSub(stream("Show S01E05 1080p Dual Audio"), anime = true))
        assertEquals(DubSub.Dual, streamDubSub(stream("Show S01E05 1080p ENG.ITA.JAP"), anime = true))
    }

    @Test fun subForManySubtitles() {
        assertEquals(DubSub.Sub, streamDubSub(stream("Show S01E05 1080p Multi-Subs"), anime = true))
    }

    @Test fun dubWhenOnlyEnglish() {
        assertEquals(DubSub.Dub, streamDubSub(stream("1080p English dub"), anime = true))
    }

    /** Words before the quality or episode number belong to the title, and bare country lists say nothing of the sound. */
    @Test fun noGuessFromTitleOrCountries() {
        assertNull(streamDubSub(stream("English dub 1080p"), anime = true))
        assertNull(streamDubSub(stream("DD | AAC | FLAC | 5.1 | 2.0 | RU / GB / JP"), anime = true))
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
