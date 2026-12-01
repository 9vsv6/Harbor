package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackerRatingsTest {
    private fun obj(json: String) = Net.json.parseToJsonElement(json).jsonObject
    private fun array(json: String) = Net.json.parseToJsonElement(json) as JsonArray

    @Test fun ratingWritesUseTheServiceBucketAndOmitScoreWhenClearing() {
        val movie = obj("""{"imdb":"tt123"}""")
        val anime = obj("""{"mal":42}""")
        val episode = obj("""{"tmdb":55}""")
        assertEquals("/sync/ratings", TrackerRatings.syncPath(7))
        assertEquals(obj("""{"movies":[{"ids":{"imdb":"tt123"},"rating":7}]}"""),
            TrackerRatings.syncPayload("movies", movie, 7))
        assertEquals(obj("""{"shows":[{"ids":{"mal":42},"rating":5}]}"""),
            TrackerRatings.syncPayload("shows", anime, 5))
        assertEquals("/sync/ratings/remove", TrackerRatings.syncPath(null))
        assertEquals(obj("""{"episodes":[{"ids":{"tmdb":55}}]}"""),
            TrackerRatings.syncPayload("episodes", episode, null))
    }

    @Test fun simklReadsExistingRatingsEvenForAnimeReturnedUnderAnotherBucket() {
        val ratings = obj("""{
          "movies": [{"rating":9,"movie":{"ids":{"imdb":"tt00123"}}}],
          "shows": [{"rating":2,"show":{"ids":{"mal":18}}}],
          "anime": [{"rating":7,"show":{"ids":{"mal":"42"}}},{"rating":5,"anime":{"ids":{"mal":43}}}]
        }""")
        assertEquals(9, TrackerRatings.simklScore(ratings, "movies", obj("""{"imdb":"tt00123"}""")))
        assertEquals(7, TrackerRatings.simklScore(ratings, "shows", obj("""{"mal":42}""")))
        assertEquals(5, TrackerRatings.simklScore(ratings, "shows", obj("""{"mal":43}""")))
        assertNull(TrackerRatings.simklScore(ratings, "shows", obj("""{"mal":99}""")))
    }

    @Test fun traktRequiresTheRequestedIdentityEvenIfItsResultsAreNotFiltered() {
        val ratings = array("""[
          {"rating":10,"movie":{"ids":{"tmdb":500}}},
          {"rating":7,"movie":{"ids":{"tmdb":55}}}
        ]""")
        assertEquals(7, TrackerRatings.traktScore(ratings, "movies", 55))
        assertNull(TrackerRatings.traktScore(ratings, "movies", 56))
        assertEquals(3, TrackerRatings.traktScore(
            array("""[{"rating":3,"episode":{"ids":{"tmdb":77}},"show":{"ids":{"tmdb":55}}}]"""), "episodes", 77,
        ))
        val results = array("""[
          {"movie":{"ids":{"tmdb":500,"imdb":"tt444"}}},
          {"movie":{"ids":{"tmdb":55,"imdb":"tt555"}}}
        ]""")
        assertEquals(55, TrackerRatings.traktTmdbId(results, "movie", "tt555"))
        assertNull(TrackerRatings.traktTmdbId(results, "show", "tt555"))
    }

    @Test fun aniListReadsRawPrecisionAndClearsWithoutDeletingTheEntry() {
        assertEquals(7.3, TrackerRatings.aniListScore(obj("""{"score":73}"""))!!, 0.001)
        assertNull(TrackerRatings.aniListScore(obj("""{"score":0}""")))
        assertEquals(obj("""{"id":42,"score":70}"""), TrackerRatings.aniListScoreVariables(42, 7))
        assertEquals(obj("""{"id":42,"score":0}"""), TrackerRatings.aniListScoreVariables(42, null))
    }

    @Test fun malChangesOnlyTheScoreAndUsesZeroToClearIt() {
        assertEquals(7.0, TrackerRatings.malScore(obj("""{"score":7,"num_episodes_watched":12}"""))!!, 0.001)
        assertNull(TrackerRatings.malScore(obj("""{"score":0}""")))
        assertNull(TrackerRatings.malScore(null))
        val set = TrackerRatings.malScoreForm(7)
        val clear = TrackerRatings.malScoreForm(null)
        assertEquals(1, set.size)
        assertEquals("score", set.name(0))
        assertEquals("7", set.value(0))
        assertEquals("0", clear.value(0))
    }
}
