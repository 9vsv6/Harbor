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

    private val hour = 3_600_000L
    private fun read(id: String, chapter: String, page: Int, at: Long, done: Boolean = false) =
        MangaProgressEntry(id = id, title = id, chapterId = chapter, chapterLabel = "", page = page, totalPages = 20, updatedAt = at, completed = done)
    private fun merge(here: List<MangaProgressEntry>, reads: List<MangaProgressEntry>, read: Map<String, Set<String>> = emptyMap(), removed: Map<String, Long> = emptyMap()) =
        withServerHistory(here, reads, read, removed, now = 100 * hour)

    @Test fun whatWasReadOnTheServerTakesItsPlaceByTime() {
        val here = listOf(read("a", "a1", 3, 9 * hour), read("b", "b1", 3, 5 * hour))
        assertEquals(listOf("a", "c", "b"), merge(here, listOf(read("c", "c1", 2, 7 * hour))).map { it.id })
        // Read on there: that is where you are now.
        val on = merge(here, listOf(read("b", "b2", 8, 10 * hour)))
        assertEquals(listOf("b" to "b2", "a" to "a1"), on.map { it.id to it.chapterId })
        assertEquals(here, merge(here, listOf(read("a", "a7", 8, 2 * hour))))
    }

    @Test fun whatHarborToldTheServerChangesNothing() {
        val here = listOf(read("a", "a2", 0, 9 * hour))
        // A page sent a moment ago, and the chapter finished here before the next one came up.
        assertEquals(here, merge(here, listOf(read("a", "a1", 4, 9 * hour + 2_000))))
        assertEquals(here, merge(here, listOf(read("a", "a1", 20, 12 * hour, done = true)), read = mapOf("a" to setOf("a1"))))
        assertEquals(here, merge(here, listOf(read("a", "a2", 0, 12 * hour))))
    }

    @Test fun aTitleTakenOutStaysOutUntilItIsReadAgain() {
        val removed = mapOf("a" to 9 * hour)
        assertEquals(emptyList<String>(), merge(emptyList(), listOf(read("a", "a1", 4, 8 * hour)), removed = removed).map { it.id })
        assertEquals(listOf("a"), merge(emptyList(), listOf(read("a", "a1", 5, 10 * hour)), removed = removed).map { it.id })
    }

    @Test fun aClockAheadDoesNotKeepATitleOnTop() {
        assertEquals(100 * hour, merge(emptyList(), listOf(read("a", "a1", 4, 500 * hour))).single().updatedAt)
    }

    @Test fun aTitleMarkedCompletedByHandStaysCompleted() {
        val here = listOf(read("a", "a9", 20, hour).copy(titleStatus = MangaTitleStatus.COMPLETED, manualTitleStatus = true))
        assertEquals(MangaTitleStatus.COMPLETED, merge(here, listOf(read("a", "a1", 4, 8 * hour))).single().titleStatus)
    }
}
