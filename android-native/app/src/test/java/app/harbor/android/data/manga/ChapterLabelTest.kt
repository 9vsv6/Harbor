package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterLabelTest {
    private fun label(number: String?, title: String?) = chapterLabel(MangaChapter("id", chapter = number, title = title))

    @Test fun theNumberIsSaidOnce() {
        assertEquals("Ch. 55", label("55", "55"))
        assertEquals("Ch. 29", label("29", "الفصل 29"))
        assertEquals("Ch. 29", label("29", "الفصل 29 \u200f"))
        assertEquals("Ch. 29", label("29.0", "Chapter 29").replace(".0", ""))
        assertEquals("Ch. 252 · عزم", label("252", "الفصل 252 - عزم"))
        assertEquals("Ch. 3 · The Door", label("3", "Ch.3: The Door"))
    }

    @Test fun savedLabelsAreTidied() {
        assertEquals("Ch. 55", tidyChapterLabel("55", "Ch. 55 · 55"))
        assertEquals("Ch. 7 · 7th Heaven", tidyChapterLabel("7", "Ch. 7 · 7th Heaven"))
        assertEquals("Ch. 9", tidyChapterLabel("9", "Ch. 9"))
        assertEquals("Prologue", tidyChapterLabel(null, "Prologue"))
    }

    @Test fun labelsAreNotNames() {
        assertEquals("Ch. 11", label("11", "Vol.01 Ch.011"))
        assertEquals("Ch. 11", label("11", "Volume 1 Chapter 11"))
        assertEquals("Ch. 11 · The Door", label("11", "Vol. 1, Ch. 11 - The Door"))
        assertEquals("Ch. 11", label("11", "Vol. 1"))
        assertEquals("Ch. 11.5", label("11.5", "Vol.2 Ch.11.5"))
        assertEquals("Ch. 11 · Vol. 1 Extras", label("11", "Vol. 1 Extras"))
        assertEquals("Ch. 11 · Vol.1 Ch.12", label("11", "Vol.1 Ch.12"))
        assertEquals("Ch. 11 · Volume Up", label("11", "Volume Up"))
        assertEquals("Vol.01 Ch.011", label(null, "Vol.01 Ch.011"))
    }

    @Test fun realTitlesStay() {
        assertEquals("Ch. 7 · 7th Heaven", label("7", "7th Heaven"))
        assertEquals("Ch. 3 · 3 Years Later", label("3", "3 Years Later"))
        assertEquals("Ch. 3 · Years Later", label("3", "3 - Years Later"))
        assertEquals("Ch. 5 · 100 Days", label("5", "100 Days"))
        assertEquals("Ch. 1 · 1.5 Years Later", label("1", "1.5 Years Later"))
        assertEquals("Ch. 2 · Extra 2", label("2", "Extra 2"))
        assertEquals("Prologue", label(null, "Prologue"))
        assertEquals("Chapter", label(null, null))
    }
}
