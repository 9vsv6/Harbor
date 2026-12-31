package app.harbor.android.data.manga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class MihonBackupTest {
    /** Writes the fields as Mihon does: anything at its default is left out by the test itself. */
    private class Proto {
        val out = ByteArrayOutputStream()
        private fun varint(value: Long) { var v = value; while (v and 0x7f.inv().toLong() != 0L) { out.write((v.toInt() and 0x7f) or 0x80); v = v ushr 7 }; out.write(v.toInt()) }
        fun num(field: Int, value: Long) = apply { varint(field.toLong() shl 3); varint(value) }
        fun bytes(field: Int, value: ByteArray) = apply { varint((field.toLong() shl 3) or 2); varint(value.size.toLong()); out.write(value) }
        fun text(field: Int, value: String) = bytes(field, value.toByteArray())
        fun float(field: Int, value: Float) = apply { varint((field.toLong() shl 3) or 5); val b = value.toRawBits(); repeat(4) { out.write(b ushr (8 * it)) } }
        fun msg(field: Int, build: Proto.() -> Unit) = bytes(field, Proto().apply(build).out.toByteArray())
        fun packed(field: Int, vararg values: Long) = bytes(field, Proto().apply { values.forEach { varint(it) } }.out.toByteArray())
    }

    private fun Proto.chapter(n: Int, read: Boolean = false, page: Long = 0, bookmark: Boolean = false) = msg(16) {
        text(1, "/c/$n"); text(2, "Chapter $n")
        if (read) num(4, 1)
        if (bookmark) num(5, 1)
        if (page > 0) num(6, page)
        float(9, n.toFloat()); num(10, (10 - n).toLong())
    }

    private val negativeSource = -5_000_000_000L
    private val backup = Proto().apply {
        msg(1) {
            num(1, 77); text(2, "/m/one"); text(3, "One"); text(9, "https://x/one.jpg"); num(13, 1000)
            chapter(3); chapter(2, read = true, bookmark = true); chapter(1, read = true)
            num(17, 0); num(17, 4)
            msg(18) { num(1, 2); num(100, 30013) }
            msg(18) { num(1, 1); num(3, 13) }
            msg(104) { text(1, "/c/1"); num(2, 5000) }
            msg(104) { text(1, "/c/2"); num(2, 6000) }
            text(999, "from a newer Mihon")
        }
        msg(1) {
            num(1, negativeSource); text(2, "/m/two"); text(3, "Two"); num(100, 0)
            chapter(1, page = 6)
            msg(104) { text(1, "/c/1"); num(2, 7000) }
        }
        msg(1) { num(1, 0); text(2, "folder"); text(3, "On the device") }
        msg(2) { text(1, "Reading") }
        msg(2) { text(1, "Later"); num(2, 4); num(3, 9) }
        msg(101) { text(1, "Source A"); num(2, 77) }
        msg(101) { text(1, "Source B"); num(2, negativeSource) }
    }.out.toByteArray()

    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun data() = MihonRestore.convert(MihonBackupReader.read(gzip(backup).inputStream()), now = 10_000)
    private fun reason(b: ByteArray) = try { MihonBackupReader.read(b.inputStream()); null } catch (e: MihonBackupException) { e.reason }

    @Test fun titlesKeepHarborsIds() {
        val d = data()
        assertEquals(listOf("tachi_77::/m/one"), d.favorites.map { it.id })
        assertEquals(1000L, d.favorites[0].addedAt)
        assertEquals(setOf("tachi_77::/c/1", "tachi_77::/c/2"), d.readChapters["tachi_77::/m/one"])
        assertEquals(listOf("Reading", "Later"), d.lists.map { it.name })
        assertTrue(d.lists.all { it.items.single().id == "tachi_77::/m/one" })
        assertEquals("tachi_77::/c/2", d.bookmarks.single().chapterId)
        assertEquals(30013, d.trackerMatches[MangaTrackerMatches.key(MangaTracker.ANILIST, "One")])
        assertEquals(13, d.trackerMatches[MangaTrackerMatches.key(MangaTracker.MAL, "One")])
    }

    @Test fun continuesWhereMihonWould() {
        val (one, two) = data().progress.associateBy { it.title }.let { it.getValue("One") to it.getValue("Two") }
        assertEquals("tachi_77::/c/3", one.chapterId)
        assertTrue(one.upNext)
        assertEquals(6000L, one.updatedAt)
        assertEquals("tachi_$negativeSource::/c/1", two.chapterId)
        assertEquals(7, two.page)
        assertFalse(two.upNext)
    }

    @Test fun packedCategoriesReadTheSame() {
        val b = Proto().msg(1) { num(1, 7); text(2, "/a"); packed(17, 1, 300) }.out.toByteArray()
        assertEquals(listOf(1L, 300L), MihonBackupReader.read(b.inputStream()).manga.single().categories)
    }

    @Test fun savedTitlesWithoutACategoryGetTheirOwnList() {
        val saved = Proto().apply {
            msg(1) { num(1, 7); text(2, "/a"); text(3, "A") }
            msg(1) { num(1, 7); text(2, "/b"); text(3, "B"); num(17, 0) }
            msg(1) { num(1, 7); text(2, "/c"); text(3, "Only read"); num(100, 0) }
        }
        val plain = MihonBackupReader.read(saved.out.toByteArray().inputStream())
        assertEquals(emptyList<String>(), MihonRestore.convert(plain, 10).lists.map { it.name })
        val lists = MihonRestore.convert(plain.copy(categories = listOf(MihonCategory("Reading", 0))), 10).lists
        assertEquals(listOf("Default" to listOf("A"), "Reading" to listOf("B")), lists.map { l -> l.name to l.items.map { it.title } })
    }

    @Test fun missingSourcesAreNamed() {
        val b = MihonBackupReader.read(backup.inputStream())
        assertEquals(listOf("Source B"), MihonRestore.missingSources(b, setOf("tachi_77")))
        assertEquals(listOf("Source A", ""), MihonRestore.missingSources(b.copy(sourceNames = mapOf(77L to "Source A")), emptySet()))
    }

    @Test fun wrongFilesSaySo() {
        assertEquals(MihonBackupException.Reason.TooOld, reason("{\"version\":2}".toByteArray()))
        assertEquals(MihonBackupException.Reason.NotABackup, reason(ByteArray(0)))
        assertEquals(MihonBackupException.Reason.NotABackup, reason("PK\u0003\u0004 a zip".toByteArray()))
        assertEquals(MihonBackupException.Reason.NotABackup, reason(gzip("hello there".toByteArray())))
        assertEquals(MihonBackupException.Reason.Damaged, reason(gzip(backup).copyOf(gzip(backup).size / 2)) ?: fail("read half a file"))
        assertNull(reason(backup))
    }

    @Test fun mergeOnlyAdds() {
        val here = MangaProgressEntry("tachi_77::/m/one", "One", chapterId = "tachi_77::/c/9", chapterNumber = "9", chapterLabel = "Ch. 9", page = 2, totalPages = 20, updatedAt = 1)
        val current = MangaLibraryData(
            favorites = listOf(MangaFavorite("mine", "Mine", addedAt = 5)),
            lists = listOf(MangaCustomList("l", "reading", listOf(MangaCustomListItem("mine", "Mine", null, 5)), 5)),
            readChapters = mapOf("tachi_77::/m/one" to setOf("tachi_77::/c/9")),
            progress = listOf(here),
            trackerMatches = mapOf(MangaTrackerMatches.key(MangaTracker.MAL, "One") to 99),
        )
        val once = MihonRestore.merge(current, data())
        assertEquals(setOf("mine", "tachi_77::/m/one"), once.favorites.map { it.id }.toSet())
        assertEquals(listOf("reading", "Later"), once.lists.map { it.name })
        assertEquals(2, once.lists[0].items.size)
        assertEquals(3, once.readChapters.getValue("tachi_77::/m/one").size)
        assertEquals(here, once.progress.first { it.id == here.id })
        assertEquals(99, once.trackerMatches[MangaTrackerMatches.key(MangaTracker.MAL, "One")])
        assertEquals(once, MihonRestore.merge(once, data()))
    }

    @Test fun aFullContinueReadingKeepsHarborsTitles() {
        val mine = (1..MihonRestore.MAX_PROGRESS).map { MangaProgressEntry("h$it", "H$it", chapterId = "c", chapterLabel = "Ch. 1", page = 1, totalPages = 2, updatedAt = it.toLong()) }
        assertEquals(mine.map { it.id }.toSet(), MihonRestore.merge(MangaLibraryData(progress = mine), data()).progress.map { it.id }.toSet())
    }
}
