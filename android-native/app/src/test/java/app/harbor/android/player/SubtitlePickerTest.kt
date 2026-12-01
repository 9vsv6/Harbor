package app.harbor.android.player

import app.harbor.android.data.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlePickerTest {
    private val video = "Interstellar.2014.2160p.UHD.BluRay.REMUX.DV.HDR10+.HEVC.TrueHD.7.1.Atmos-FraMeSToR"
    private fun sub(n: Int, from: String, release: String = "Interstellar 2014 BluRay", lang: String = "ar") =
        Subtitle(id = "$from-$n", url = "https://subs.example/$from/$n.srt", lang = lang, release = release, from = from)

    @Test fun dropsOtherReleaseKindsAndCuts() {
        val tags = SubtitlePicker.tags(video)
        assertTrue(SubtitlePicker.incompatible(sub(1, "a", "Interstellar 2014 DVDScr XVID AC3"), tags, null, null))
        assertTrue(SubtitlePicker.incompatible(sub(2, "a", "Interstellar 2014 HDCAM"), tags, null, null))
        assertFalse(SubtitlePicker.incompatible(sub(3, "a", "Interstellar 2014 1080p BluRay x264"), tags, null, null))
        assertFalse(SubtitlePicker.incompatible(sub(4, "a", "Interstellar 2014"), tags, null, null))
        val extended = SubtitlePicker.tags("Film.2010.Extended.1080p.BluRay")
        assertTrue(SubtitlePicker.incompatible(sub(5, "a", "Film 2010 Theatrical BluRay"), extended, null, null))
    }

    @Test fun dropsOtherEpisodes() {
        val tags = SubtitlePicker.tags("Show.S01E02.1080p.WEB-DL")
        assertTrue(SubtitlePicker.incompatible(sub(1, "a", "Show.S01E03.WEB-DL"), tags, 1, 2))
        assertFalse(SubtitlePicker.incompatible(sub(2, "a", "Show.S01E02.WEBRip"), tags, 1, 2))
        assertFalse(SubtitlePicker.incompatible(sub(3, "a", "Show.S01E01-E03.WEB-DL"), tags, 1, 2))
    }

    @Test fun capsEachLanguageAndSharesItAcrossSources() {
        val big = (1..80).map { sub(it, "AIOStreams") }
        val small = (1..5).map { sub(it, "SubSense") }
        val picked = SubtitlePicker.pick(big + small, listOf("ar"), video, null, null)
        assertEquals(SubtitlePicker.PER_LANGUAGE, picked.size)
        assertEquals(5, picked.count { it.from == "SubSense" })
        val more = SubtitlePicker.more(big + small, picked, listOf("ar"), video, null, null)
        assertEquals(SubtitlePicker.MORE, more.size)
        assertTrue(more.none { it in picked })
        assertEquals(85 - 15, SubtitlePicker.remaining(big + small, picked, listOf("ar"), video, null, null))
    }

    @Test fun onDemandSitesGiveOneAtFirst() {
        val subdl = (1..6).map { sub(it, "SubDL") }
        val addon = (1..3).map { sub(it, "OpenSubtitles v3") }
        val picked = SubtitlePicker.pick(subdl + addon, listOf("ar"), video, null, null)
        assertEquals(1, picked.count { it.from == "SubDL" })
        assertEquals(3, picked.count { it.from == "OpenSubtitles v3" })
    }

    @Test fun yourLanguagesComeFirst() {
        val list = listOf(sub(1, "a", lang = "en"), sub(2, "a", lang = "ar"), sub(3, "b", lang = "fr"))
        val picked = SubtitlePicker.pick(list, listOf("ar", "en"), video, null, null)
        assertEquals(listOf("ar", "en", "fr"), picked.map { it.lang })
    }

    @Test fun matchPercentFollowsPc() {
        val tags = SubtitlePicker.tags(video)
        val sameGroup = SubtitlePicker.match(sub(1, "a", "Interstellar.2014.2160p.UHD.BluRay.REMUX-FraMeSToR"), tags)
        assertEquals(SubtitlePicker.Confidence.High, sameGroup.confidence)
        assertTrue(sameGroup.percent in 75..99)
        val bluray = SubtitlePicker.match(sub(2, "a", "Interstellar 2014 1080p BluRay"), tags)
        assertEquals(SubtitlePicker.Confidence.Medium, bluray.confidence)
        assertTrue(bluray.percent in 50..74)
        val bare = SubtitlePicker.match(sub(3, "a", "Interstellar"), tags)
        assertEquals(SubtitlePicker.Confidence.Low, bare.confidence)
        assertTrue(bare.percent in 20..49)
        val dvd = SubtitlePicker.match(sub(4, "a", "Interstellar DVDScr"), tags)
        assertEquals(SubtitlePicker.Confidence.Incompatible, dvd.confidence)
        assertTrue(dvd.percent in 0..19)
    }

    @Test fun closestMatchComesFirst() {
        val list = listOf(sub(1, "a", "Interstellar"), sub(2, "b", "Interstellar 1080p BluRay"), sub(3, "c", "Interstellar REMUX-FraMeSToR"))
        assertEquals(listOf(3, 2, 1), SubtitlePicker.order(list, listOf("ar"), video).map { it.id!!.substringAfter('-').toInt() })
    }

    @Test fun searchLabelRoundTrips() {
        assertEquals("Show S01E02", subtitleSearchLabel("Show", 1, 2))
        assertEquals(Triple("Show", 1, 2), parseSubtitleQuery("Show S01E02"))
        assertEquals(Triple("Interstellar", null, null), parseSubtitleQuery("Interstellar"))
    }
}
