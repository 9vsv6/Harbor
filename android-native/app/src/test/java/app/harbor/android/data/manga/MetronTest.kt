package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.TrackerCopies
import app.harbor.android.data.TrackerSettings
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetronTest {
    private fun json(text: String) = Net.json.parseToJsonElement(text).jsonObject
    private fun series(id: Int, name: String, year: Int = 2016, type: String = "Ongoing Series") = MetronSeries(id, name, year, 10, "DC Comics", type)
    private fun number(chapter: String?, name: String? = null, title: String = "Batman (2016)") =
        Metron.issueNumber(title, MangaChapter(id = "c", chapter = chapter, title = name))

    @Test
    fun yearComesOffTheTitle() {
        assertEquals("Batman" to 2016, Metron.splitYear("Batman (2016)"))
        assertEquals("Batman" to 2016, Metron.splitYear("Batman (2016-2020)"))
        assertEquals("Saga" to 2012, Metron.splitYear("Saga (2012 – Present)"))
        assertEquals("Blade Runner 2019" to null, Metron.splitYear("Blade Runner 2019"))
        assertEquals("Batman (New 52)" to null, Metron.splitYear("Batman (New 52)"))
    }

    @Test
    fun searchKeepsWordsAndDropsMarks() {
        assertEquals("Spider-Man Blue", Metron.searchWords("Spider-Man: Blue"))
        assertEquals("Rogue's Gallery", Metron.searchWords("Rogue’s Gallery!"))
        assertEquals("", Metron.searchWords(" - "))
    }

    @Test
    fun onlyAClearMatchIsPicked() {
        val now = series(1, "Batman")
        assertEquals(1, Metron.pick("Batman", listOf(series(2, "Batman Beyond"), now, series(3, "Batman", type = "Annual"), series(4, "Batman", type = "Trade Paperback")))?.id)
        assertNull(Metron.pick("Batman", listOf(now, series(5, "Batman", 2011))))
        assertNull(Metron.pick("Superman", listOf(now)))
    }

    @Test
    fun issueNumbersStayWhole() {
        assertEquals("0", number("0"))
        assertEquals("1.5", number("1.5"))
        assertEquals("12", number("12.0", "Issue #12"))
        assertNull(number(null, "Cover gallery"))
    }

    @Test
    fun annualsAreNotTheSeriesOwnIssues() {
        assertNull(number("2", "Annual #2"))
        assertNull(number("1", "TPB 1"))
        assertEquals("2", number("2", "Batman Annual #2", title = "Batman Annual (2016)"))
        assertEquals("3", number("3", "Specialist #3"))
    }

    @Test
    fun numbersMatchHoweverWritten() {
        assertTrue(Metron.sameNumber("1", "1.0"))
        assertTrue(Metron.sameNumber("1.MU", "1.mu"))
        assertFalse(Metron.sameNumber("1", "10"))
    }

    @Test
    fun answersAreRead() {
        val listed = Metron.series(json("""{"id":9,"series":"Saga TPB (2012)","year_began":2012,"issue_count":11,"publisher":{"id":1,"name":"Image Comics"},"series_type":{"id":10,"name":"Trade Paperback"}}"""))!!
        assertEquals(MetronSeries(9, "Saga TPB", 2012, 11, "Image Comics", "Trade Paperback"), listed)
        assertTrue(listed.isCollection)
        assertEquals("Saga", Metron.series(json("""{"id":9,"name":"Saga","year_began":2012}"""))?.name)
        val read = Metron.read(json("""{"id":789,"issue":{"id":12345,"series":{"id":9,"name":"Saga"},"number":"3"},"is_read":true,"rating":null}"""))
        assertEquals(MetronRead(789, 12345, "3", null), read)
        assertNull(Metron.read(json("""{"id":789}""")))
    }

    @Test
    fun signInIsKeptAndComesBack() {
        val saved = TrackerSettings(metron = MetronAuth("abc", "me"))
        assertEquals(saved, TrackerCopies.read(TrackerCopies.write(saved)))
        assertEquals(saved.metron, TrackerCopies.merge(saved, TrackerSettings()).metron)
        assertFalse(saved.metron!!.account.contains("abc"))
    }

    @Test
    fun aSeriesShowsItsFirstCover() {
        fun issue(id: Int, series: Int, number: String, image: String?) = Metron.issue(json("""{"id":$id,"series":{"id":$series,"name":"Saga","year_began":2012},"number":"$number","image":${image?.let { "\"$it\"" }}}"""))!!
        val covers = Metron.firstCovers(listOf(
            issue(1, 7, "2", "https://static.metron.cloud/two.jpg"), issue(2, 7, "1", "https://static.metron.cloud/one.jpg"),
            issue(3, 8, "1", null), issue(4, 9, "1", "http://elsewhere/plain.jpg"),
        ))
        assertEquals(mapOf(7 to "https://static.metron.cloud/one.jpg"), covers)
    }
}
