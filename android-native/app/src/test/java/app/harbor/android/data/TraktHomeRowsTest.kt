package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Test

class TraktHomeRowsTest {
    @Test fun homeRailsReadDirectRecommendationsAndDeduplicateWrappedAirings() {
        val watching = Net.json.parseToJsonElement("""[
          {"show":{"title":"First","ids":{"imdb":"tt123","tmdb":55}}},
          {"show":{"title":"First","ids":{"imdb":"tt123","tmdb":55}}},
          {"show":{"title":"Second","year":2020,"ids":{"tmdb":66}}},
          {"show":{"title":"No ID","ids":{"trakt":77}}}
        ]""") as JsonArray
        assertEquals(listOf("tt123", "tmdb:tv:66"), traktRailTitles(watching, "show", wrapped = true).map { it.id })
        val recs = Net.json.parseToJsonElement("""[{"title":"A movie","year":2025,"ids":{"tmdb":88}}]""") as JsonArray
        val movie = traktRailTitles(recs, "movie", wrapped = false).single()
        assertEquals("tmdb:movie:88", movie.id)
        assertEquals("2025", movie.releaseInfo)
    }
}
