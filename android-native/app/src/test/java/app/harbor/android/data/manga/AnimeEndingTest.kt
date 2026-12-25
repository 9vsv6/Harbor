package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimeEndingTest {
    private fun chapters(vararg numbers: String) = numbers.map { MangaChapter(id = it, title = "Chapter $it", chapter = it) }

    @Test fun theLatestSeasonWins() {
        val ending = MangaUpdatesApi.animeEnding("Vol 8, Chap 63 (S1) / Vol 14, Chap 120 (S2) / Vol 21, Chap 181 Page 14 (S3)")!!
        assertEquals("181", ending.label)
        assertEquals("the anime stopped inside 181", 1, ending.resumeIndex(chapters("180", "181", "182")))
    }

    @Test fun aFinishedChapterStartsAtTheNext() {
        val ending = MangaUpdatesApi.animeEnding("Vol 8, Chap 63.5")!!
        assertEquals("63.5", ending.label)
        assertEquals("newest first lists work too", 1, ending.resumeIndex(chapters("65", "64", "63.5", "63")))
        assertNull(ending.resumeIndex(chapters("1", "2")))
    }

    @Test fun rangesUseTheirEndAndOtherTextIsIgnored() {
        assertEquals("90", MangaUpdatesApi.animeEnding("Chapters 1-90")!!.label)
        assertNull(MangaUpdatesApi.animeEnding("Volume 3"))
        assertNull(MangaUpdatesApi.animeEnding(null))
    }
}
