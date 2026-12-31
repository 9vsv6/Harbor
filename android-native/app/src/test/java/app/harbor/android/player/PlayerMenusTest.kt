package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerMenusTest {
    private fun sub(key: String, language: String?, source: String, embedded: Boolean = false, sdh: Boolean = false, forced: Boolean = false) =
        MenuSub(key, key, language, source, "SRT", embedded, sdh, forced, null, SubChoice.Off)

    private val rows = listOf(
        sub("a", "ara", "Embedded", embedded = true), sub("b", "ar", "OpenSubtitles"),
        sub("c", "en", "OpenSubtitles", sdh = true), sub("d", "eng", "SubDL", forced = true), sub("e", null, "OpenSubtitles"),
    )

    private fun keys(embedded: Boolean? = null, language: String? = null, hi: Boolean = true, forced: Boolean = false) =
        shownSubs(rows, embedded, language, hi, forced).map { it.key }

    @Test fun subtitlesFollowTheTabLanguageAndSwitches() {
        assertEquals(listOf("a", "b", "c", "d", "e"), keys())
        assertEquals(listOf("a"), keys(embedded = true))
        assertEquals(listOf("b", "c", "d", "e"), keys(embedded = false))
        // "ara" and "ar" are one language.
        assertEquals(listOf("a", "b"), keys(language = languageKey("ar")))
        assertEquals(listOf("e"), keys(language = languageKey("und")))
        assertEquals(listOf("a", "b", "d", "e"), keys(hi = false))
        assertEquals(listOf("d"), keys(forced = true))
    }

    @Test fun subtitlesGroupByWhereTheyCameFrom() {
        assertEquals(listOf("Embedded" to 1, "OpenSubtitles" to 3, "SubDL" to 1), subsBySource(rows).map { it.first to it.second.size })
    }

    @Test fun aPickedFilesNameTellsItsLanguage() {
        assertEquals("ar", LocalSubtitle.languageIn("Film.2020.1080p.ar.srt"))
        assertEquals("en", LocalSubtitle.languageIn("Film_eng.srt"))
        assertNull(LocalSubtitle.languageIn("Film.2020.1080p.srt"))
        assertNull(LocalSubtitle.languageIn("en.srt"))
    }

    @Test fun speedMovesByATwentiethAndStops() {
        assertEquals(1.05f, steppedSpeed(1f, 1))
        assertEquals(0.95f, steppedSpeed(1f, -1))
        assertEquals(4f, steppedSpeed(4f, 1))
        assertEquals(0.25f, steppedSpeed(0.25f, -1))
    }

    @Test fun theSyncPanelTellsWhatChanged() {
        assertEquals("+1.2s", correctionText(1_240, 1.0))
        assertEquals("-0.5s", correctionText(-500, 1.0))
        assertEquals("", correctionText(20, 1.0))
        assertEquals("0s · +4.271% drift", correctionText(0, 25.0 / 23.976))
    }
}
