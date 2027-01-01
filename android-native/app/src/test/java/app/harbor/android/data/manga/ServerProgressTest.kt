package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerProgressTest {
    private fun chapter(n: Int, read: Boolean = false, page: Int? = 0) = MangaChapter(id = "s::$n", chapter = "$n", serverRead = read, serverPage = page)
    private fun at(id: String, page: Int) = MangaProgressEntry(id = "m", title = "M", chapterId = id, chapterLabel = "", page = page, totalPages = 9)

    @Test fun opensWhereTheServerSays() {
        assertEquals(4, chapter(1, page = 4).openAt(emptySet(), null))
        assertEquals(0, chapter(1, read = true, page = 8).openAt(emptySet(), null))
        assertEquals(0, chapter(1, page = 4).openAt(setOf("s::1"), null))
        assertEquals(6, chapter(1, page = 4).openAt(emptySet(), at("s::1", 7)))
        assertEquals(4, chapter(1, page = 4).openAt(emptySet(), at("s::2", 7)))
        assertNull(chapter(1, page = null).openAt(emptySet(), at("s::1", 7)))
    }

    @Test fun readsOnFromTheLastOneReadOnTheServer() {
        assertNull(serverResume(listOf(chapter(1), chapter(2))))
        assertEquals(1, serverResume(listOf(chapter(1, read = true), chapter(2), chapter(3))))
        assertEquals(1, serverResume(listOf(chapter(1, read = true), chapter(2, page = 3), chapter(3))))
        assertNull(serverResume(listOf(chapter(1, read = true), chapter(2, read = true))))
    }
}
