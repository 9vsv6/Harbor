package app.harbor.android.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackerEntryDetailsTest {
    @Test fun aniListAcceptsBothCustomListFormatsAndKeepsConfiguredOrder() {
        val json = """["Favourites","",1,"Weekend","  ",null]"""
        val expected = listOf("Favourites", "Weekend")
        assertEquals(expected, HeroTrackerActions.aniListListNames(Net.json.parseToJsonElement(json)))
        assertEquals(expected, HeroTrackerActions.aniListListNames(JsonPrimitive(json)))
        assertEquals(emptyList<String>(), HeroTrackerActions.aniListListNames(JsonPrimitive("broken")))
    }

    @Test fun traktChecksEpisodeCoordinatesBeforeSelectingItsTmdbId() {
        val data = Net.json.parseToJsonElement("""{"season":2,"number":4,"ids":{"tmdb":205}}""").jsonObject
        assertEquals(205, TrackerRatings.traktEpisodeTmdbId(data, 2, 4))
        assertNull(TrackerRatings.traktEpisodeTmdbId(data, 2, 5))
        assertNull(TrackerRatings.traktEpisodeTmdbId(data, 1, 4))
    }

    @Test fun simklReadsAnimeStatusFromTheShowNode() {
        val data = Net.json.parseToJsonElement("""{"anime":[{"status":"watching","show":{"ids":{"mal":"123"}}}]}""").jsonObject
        val ids = JsonObject(mapOf("mal" to JsonPrimitive(123)))
        assertEquals("watching", HeroTrackerActions.simklState(data, ids, "anime").status)
    }
}
