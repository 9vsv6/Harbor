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
}
