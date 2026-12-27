package app.harbor.android.data.manga

import app.harbor.android.data.Net
import app.harbor.android.data.TrackerCopies
import app.harbor.android.data.TrackerSettings
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicVineTest {
    private fun json(text: String) = Net.json.parseToJsonElement(text).jsonObject
    private fun volume(id: Int, name: String, year: Int?, issues: Int) = ComicVolume(id, name, year, issues, null, null, null, null)

    @Test
    fun readsAVolume() {
        val v = ComicVine.volume(json("""{"id":91273,"name":"Batman","start_year":"2016","count_of_issues":151,"publisher":{"id":10,"name":"DC Comics"},
            "image":{"small_url":"https://comicvine.gamespot.com/a/uploads/scale_small/1/2/3.jpg"},"deck":null,
            "description":"<p>The <b>third</b> volume &amp; more.</p><h2>Collected Editions</h2><ul><li>I Am Gotham</li></ul>",
            "site_detail_url":"https://comicvine.gamespot.com/batman/4050-91273/"}"""))!!
        assertEquals("Batman 2016 151 DC Comics", "${v.name} ${v.year} ${v.issues} ${v.publisher}")
        assertEquals("The third volume & more.", v.about)
        assertEquals("https://comicvine.gamespot.com/batman/4050-91273/", v.page)
    }

    @Test
    fun missingFieldsAndForeignLinksAreLeftOut() {
        val v = ComicVine.volume(json("""{"id":1,"name":"Saga","start_year":null,"publisher":null,"image":{"small_url":"https://comicvine.gamespot.com/a/img_broken.png"},"site_detail_url":"https://example.com/"}"""))!!
        assertNull(v.year); assertNull(v.publisher); assertNull(v.cover); assertNull(v.page); assertNull(v.about)
        assertNull(ComicVine.volume(json("""{"id":1}""")))
    }

    @Test
    fun readsAnIssue() {
        val i = ComicVine.issue(json("""{"id":5,"issue_number":"1.5","name":"","cover_date":"2016-08-31","store_date":"2016-06-15","image":null,"site_detail_url":null}"""))!!
        assertEquals("1.5", i.number); assertNull(i.name); assertEquals("2016-06-15", i.date); assertNull(i.cover)
    }

    @Test
    fun onlyAClearMatchIsPicked() {
        val dc = volume(1, "Batman", 2016, 151)
        assertEquals(1, ComicVine.pick("Batman (2016)", listOf(volume(2, "Batman", 2016, 40), dc, volume(3, "Batman", 2011, 200), volume(4, "Batman Beyond", 2016, 300)))?.id)
        assertNull(ComicVine.pick("Batman (2016)", listOf(dc, volume(2, "Batman", 2016, 140))))
        assertNull(ComicVine.pick("Batman", listOf(dc, volume(3, "Batman", 2011, 52))))
        assertEquals(1, ComicVine.pick("Batman", listOf(dc))?.id)
    }

    @Test
    fun theKeyIsKeptWithTheOtherTrackers() {
        val own = TrackerSettings(comicVine = ComicVineAuth("a"), metron = MetronAuth("m"))
        assertEquals(own, TrackerCopies.read(TrackerCopies.write(own)))
        assertEquals("a", TrackerCopies.merge(own, TrackerSettings()).comicVine?.key)
        assertEquals("b", TrackerCopies.merge(own, TrackerSettings(comicVine = ComicVineAuth("b"))).comicVine?.key)
    }
}
