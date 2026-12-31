package app.harbor.android.data.manga

import app.harbor.android.data.Net
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MangaTrackerMatchesTest {
    private fun aniList(json: String) = MangaTrackerMatches.aniListHit(Net.json.parseToJsonElement(json).jsonObject)!!
    private fun mal(json: String) = MangaTrackerMatches.malHit(Net.json.parseToJsonElement(json).jsonObject)!!

    @Test
    fun aniListEntryNotOnTheListHasNoStatus() {
        val hit = aniList("""{"id":7,"chapters":null,"format":"MANGA","countryOfOrigin":"CN","synonyms":["Monster Paradise"],"startDate":{"year":2021},"title":{"english":null,"romaji":"Guaishou Leyuan","native":"怪兽乐园"},"coverImage":{"large":"c"},"mediaListEntry":null}""")
        assertEquals("", hit.item.status)
        assertEquals("Manhua", hit.format)
        assertNull(hit.item.totalChapters)
        assertEquals("Guaishou Leyuan", hit.item.title)
    }

    @Test
    fun anotherNameIsEnoughToMatch() {
        val other = mal("""{"id":1,"title":"Paradise"}""")
        val right = mal("""{"id":2,"title":"Guaishou Leyuan","num_chapters":0,"alternative_titles":{"synonyms":["Monster Paradise"],"en":"","ja":"怪兽乐园"},"my_list_status":{"status":"reading","num_chapters_read":4}}""")
        val hit = MangaTrackerMatches.pick("monster paradise", listOf(other, right))
        assertEquals(2, hit?.item?.mediaId)
        assertEquals(4, hit?.item?.progress)
        assertNull(hit?.item?.totalChapters)
    }

    @Test
    fun novelOfTheSameNameIsNotTheManga() {
        val novel = aniList("""{"id":1,"format":"NOVEL","title":{"english":"Solo Leveling"}}""")
        val comic = aniList("""{"id":2,"format":"MANGA","countryOfOrigin":"KR","title":{"english":"Solo Leveling"}}""")
        assertNull(MangaTrackerMatches.pick("Solo Leveling", listOf(novel)))
        assertEquals(2, MangaTrackerMatches.pick("Solo Leveling", listOf(novel, comic))?.item?.mediaId)
    }

    @Test
    fun titlesInOtherAlphabetsDoNotShareAKey() {
        assertNotEquals(MangaTrackerMatches.key(MangaTracker.ANILIST, "جنة الوحوش"), MangaTrackerMatches.key(MangaTracker.ANILIST, "البداية بعد النهاية"))
        assertEquals(MangaTrackerMatches.key(MangaTracker.MAL, "Monster Paradise "), MangaTrackerMatches.key(MangaTracker.MAL, "monster paradise"))
    }

    @Test
    fun aNameWithPunctuationIsAskedForAgain() = kotlinx.coroutines.runBlocking {
        val asked = mutableListOf<String>()
        val other = mal("""{"id":1,"title":"Paradise"}""")
        val right = mal("""{"id":2,"title":"Hell's Paradise Jigokuraku"}""")
        val name = "Hell\u2019s Paradise, Jigokuraku"
        val hits = MangaTrackerMatches.searchTwice(MangaTracker.MAL, name, name) { q -> asked += q; if (asked.size == 1) listOf(other) else listOf(other, right) }
        assertEquals(listOf(name, "Hell's Paradise Jigokuraku"), asked)
        assertEquals(listOf(1, 2), hits.map { it.item.mediaId })
        // Found the first time, or nothing to simplify: asked once.
        asked.clear()
        MangaTrackerMatches.searchTwice(MangaTracker.MAL, "Paradise,", "Paradise,") { q -> asked += q; listOf(other) }
        MangaTrackerMatches.searchTwice(MangaTracker.MAL, "Berserk", "Berserk") { q -> asked += q; emptyList() }
        assertEquals(listOf("Paradise,", "Berserk"), asked)
        // The second ask failing keeps what the first found.
        var first = true
        val kept = MangaTrackerMatches.searchTwice(MangaTracker.ANILIST, name, name) { if (first) { first = false; listOf(other) } else throw java.io.IOException("busy") }
        assertEquals(listOf(1), kept.map { it.item.mediaId })
    }

    @Test
    fun refusalsSayWhatWentWrong() {
        assertEquals(37, (MangaTrackerMatches.failure(429, "", "37") as TrackerBusy).waitSeconds)
        assertEquals(60, (MangaTrackerMatches.failure(429, "", null) as TrackerBusy).waitSeconds)
        assertEquals(true, MangaTrackerMatches.failure(400, """{"errors":[{"message":"Invalid token","status":400}]}""", null) is TrackerSignedOut)
        assertEquals(true, MangaTrackerMatches.failure(401, "", null) is TrackerSignedOut)
        assertEquals(false, MangaTrackerMatches.failure(400, """{"errors":[{"message":"Syntax error"}]}""", null) is TrackerSignedOut)
        assertEquals(false, MangaTrackerMatches.failure(500, "", null) is TrackerBusy)
    }
}
