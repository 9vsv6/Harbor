package app.harbor.android.data.manga

import app.harbor.android.data.Net
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors PC tests/manga-title-completion.test.ts. */
class TitleCompletionTest {

    private fun chapter(n: Int, id: String = "source::ch$n", language: String = "en") = MangaChapter(
        id = id,
        chapter = n.toString(),
        pages = 10,
        language = language,
    )

    private val first = chapter(1)
    private val last = chapter(2)
    private val entry = MangaProgressEntry(
        id = "source::m",
        title = "Fixture",
        chapterId = last.id,
        chapterNumber = "2",
        chapterLabel = "Chapter 2",
        page = 10,
        totalPages = 10,
        completed = true,
        updatedAt = 1L,
    )

    @Test
    fun onlyKnownFinishedPublicationReachingRealFinalChapterBecomesCompleted() {
        val list = listOf(first, last, chapter(2, "alternate::ch2"), chapter(30, "other-language", "ja"))
        val context = mangaCompletionContext(list, "en", status = "completed", lastChapter = "2")
        assertNull(finishedTitleStatus(first, context))
        assertEquals(MangaTitleStatus.COMPLETED, finishedTitleStatus(last, context))
        assertEquals(
            MangaTitleStatus.CAUGHT_UP,
            finishedTitleStatus(last, mangaCompletionContext(list, "en", status = "ongoing")),
        )
        assertEquals(
            MangaTitleStatus.CAUGHT_UP,
            finishedTitleStatus(last, mangaCompletionContext(list, "en")),
        )
        assertEquals(
            MangaTitleStatus.CAUGHT_UP,
            finishedTitleStatus(
                last,
                mangaCompletionContext(list, "en", status = "completed", lastChapter = "3"),
            ),
        )
        assertNull(finishedTitleStatus(last, null))
    }

    @Test
    fun legacyFinalChapterRecordsBecomeCompletedOrCaughtUpWithoutInventingRead() {
        assertEquals(
            MangaTitleStatus.COMPLETED,
            reconcileTitleProgress(entry, listOf(first, last), status = "completed")?.titleStatus,
        )
        assertEquals(
            MangaTitleStatus.CAUGHT_UP,
            reconcileTitleProgress(entry, listOf(first, last), status = "ongoing")?.titleStatus,
        )
        assertNull(
            reconcileTitleProgress(entry.copy(completed = false), listOf(first, last), status = "completed"),
        )
        assertNull(
            reconcileTitleProgress(
                entry,
                listOf(first, chapter(2, "different-edition")),
                status = "completed",
            ),
        )
        assertNull(
            reconcileTitleProgress(
                entry.copy(titleStatus = MangaTitleStatus.COMPLETED, manualTitleStatus = true),
                listOf(first, last, chapter(3)),
                status = "ongoing",
            ),
        )
        val next = reconcileTitleProgress(
            entry.copy(titleStatus = MangaTitleStatus.CAUGHT_UP),
            listOf(first, last, chapter(3)),
            status = "ongoing",
        )
        assertNotNull(next)
        assertEquals("source::ch3", next?.chapterId)
        assertEquals(true, next?.upNext)
        assertEquals(false, next?.completed)
        assertNull(next?.titleStatus)
    }

    @Test
    fun manualTitleStatusPersistsWithoutMarkingChaptersReadAndReopeningAllowsProgress() {
        val readChapters = mutableSetOf<String>()
        var stored: MangaProgressEntry? = null

        fun setStatus(status: String) {
            stored = applyManualTitleStatus(
                previous = stored,
                id = entry.id,
                title = entry.title,
                status = status,
                now = 10L,
            )
        }

        fun record(incoming: MangaProgressEntry) {
            val merged = mergeRecordedProgress(stored, incoming)
            stored = merged
            if (merged.completed && merged.chapterId.isNotBlank()) {
                readChapters.add(merged.chapterId)
            }
        }

        setStatus(MangaTitleStatus.COMPLETED)
        assertEquals(MangaTitleStatus.COMPLETED, stored?.titleStatus)
        assertTrue(readChapters.isEmpty())
        assertEquals("", stored?.chapterId)

        record(entry.copy(chapterId = first.id, page = 2, completed = false))
        assertEquals(MangaTitleStatus.COMPLETED, stored?.titleStatus)

        setStatus(MangaTitleStatus.READING)
        assertEquals(MangaTitleStatus.READING, stored?.titleStatus)
        assertEquals(2, stored?.page)

        record(entry.copy(titleStatus = MangaTitleStatus.COMPLETED))
        assertEquals(MangaTitleStatus.COMPLETED, stored?.titleStatus)

        record(entry.copy(page = 8, completed = false))
        assertEquals(MangaTitleStatus.COMPLETED, stored?.titleStatus)
        assertEquals(10, stored?.page)

        setStatus(MangaTitleStatus.READING)
        assertEquals(false, stored?.completed)
        assertEquals(1, stored?.page)
        assertTrue(last.id in readChapters)
    }

    @Test
    fun legacyProgressJsonLoadsWithDefaultTitleStatusFields() {
        val legacyJson = """
            [
              {
                "id": "source::m",
                "title": "Legacy Manga",
                "chapterId": "source::ch2",
                "chapterNumber": "2",
                "chapterLabel": "Ch. 2",
                "page": 10,
                "totalPages": 10,
                "fraction": 1.0,
                "updatedAt": 12345,
                "completed": true
              }
            ]
        """.trimIndent()
        val decoded = Net.json.decodeFromString(ListSerializer(MangaProgressEntry.serializer()), legacyJson)
        assertEquals(1, decoded.size)
        val item = decoded.first()
        assertEquals("source::m", item.id)
        assertTrue(item.completed)
        assertFalse(item.upNext)
        assertNull(item.titleStatus)
        assertFalse(item.manualTitleStatus)
    }
}
