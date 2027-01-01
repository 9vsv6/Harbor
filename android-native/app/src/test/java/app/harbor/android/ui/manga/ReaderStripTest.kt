package app.harbor.android.ui.manga

import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ReaderStripTest {
    private val chapters = (1..4).map { MangaChapter("c$it", chapter = "$it") }
    private fun open(number: Int, pages: Int) = ReaderChapter(chapters[number - 1], pages = List(pages) { MangaPage("https://pages.test/$number/$it") })
    private fun keys(items: List<StripItem>) = items.map { it.key }

    @Test fun chaptersRunIntoEachOther() {
        val two = open(2, 2)
        val three = open(3, 1)
        val items = stripItems(listOf(two, three), previous = chapters[0], next = chapters[3], footer = true)
        assertEquals(listOf("gap:c2", "page:c2:0", "page:c2:1", "gap:c3", "page:c3:0", "gap:c4"), keys(items))
        val between = items[3] as StripItem.Gap
        assertSame(two, between.above)
        assertSame(three, between.below)
        assertNull((items.first() as StripItem.Gap).above)
        assertNull((items.last() as StripItem.Gap).below)
    }

    @Test fun whatIsThereKeepsItsKeyWhenChaptersCome() {
        val before = keys(stripItems(listOf(open(2, 2)), chapters[0], chapters[2], footer = true))
        val after = keys(stripItems(listOf(open(1, 3), open(2, 2), open(3, 2)), null, chapters[3], footer = true))
        assertEquals(before, after.subList(3, 3 + before.size))
        assertEquals(after.size, after.toSet().size)
    }

    @Test fun endsWithTheFooterWhereNothingRunsOn() {
        assertEquals(listOf("page:c4:0", "end"), keys(stripItems(listOf(open(4, 1)), null, null, footer = true)))
        assertEquals(listOf("page:c4:0"), keys(stripItems(listOf(open(4, 1)), null, null, footer = false)))
    }

    @Test fun aChapterWithItsPagesIsNotLoading() {
        assertEquals(false, open(1, 1).loading)
        assertEquals(true, ReaderChapter(chapters[0], page = -2).loading)
        assertEquals(0, ReaderChapter(chapters[0], page = -2).page)
    }
}
