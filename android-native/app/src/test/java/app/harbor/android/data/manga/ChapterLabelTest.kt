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
