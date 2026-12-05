package app.harbor.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class HarborReviewsTest {
    private fun rating(handle: String, at: String, score: Double = 7.5, text: String? = null, likes: Int = 0, comments: Int = 0) =
        HarborReviews.Rating("r-$handle", HarborSocial.Author(handle, handle, null, false), score, text, false, at, likes, false, comments)

    @Test fun hubReadsHalfScoresAndAuthoritativeEngagement() {
        val row = Json.parseToJsonElement("""{"id":"r1","score":8.5,"review":"  Hello  ","spoiler":true,"updatedAt":"2026-12-01T10:00:00Z","author":{"handle":"sam","displayName":"Sam","verified":true},"reactions":{"count":4,"viewerReacted":true},"comments":{"count":3},"match":{"score":92.5,"count":14}}""").jsonObject
        val result = checkNotNull(HarborReviews.parseHub(row))
        assertEquals(8.5, result.score, 0.0)
        assertEquals("Hello", result.text)
        assertTrue(result.spoiler && result.liked && result.author.verified)
        assertEquals(4, result.likes)
        assertEquals(3, result.comments)
        assertEquals(92.5, result.match!!, 0.0)
        assertNull(HarborReviews.parseHub(Json.parseToJsonElement("""{"score":7,"author":null}""").jsonObject))
    }

    @Test fun aliasesDeduplicateAuthorsAndExcludeViewerUsingParsedTimes() {
        val old = rating("SAM", "2026-12-01T12:00:00+04:00")
        val new = rating("sam", "2026-12-01T10:00:00Z", 9.0)
        val self = rating("ME", "2026-12-02T10:00:00Z")
        assertEquals(listOf(new), HarborReviews.merge(listOf(old, self, new), "me"))
    }

    @Test fun allFiveSortsUseRealCountersAndWrittenFilterKeepsTotalsSeparate() {
        val older = rating("a", "2026-12-01T10:00:00Z", 9.0, "Review", likes = 4)
        val newer = rating("b", "2026-12-02T10:00:00Z", 6.5, comments = 3)
        val list = listOf(older, newer)
        assertEquals(newer, HarborReviews.sorted(list, HarborReviews.Sort.RECENT, false).first())
        assertEquals(older, HarborReviews.sorted(list, HarborReviews.Sort.LIKED, false).first())
        assertEquals(newer, HarborReviews.sorted(list, HarborReviews.Sort.COMMENTED, false).first())
        assertEquals(older, HarborReviews.sorted(list, HarborReviews.Sort.HIGHEST, false).first())
        assertEquals(newer, HarborReviews.sorted(list, HarborReviews.Sort.LOWEST, false).first())
        assertEquals(listOf(older), HarborReviews.sorted(list, HarborReviews.Sort.RECENT, true))
        assertEquals(2, list.size)
    }

    @Test fun titleAliasesKeepMovieSeriesAndAnimeIdentitiesSeparate() {
        val movie = HarborReviews.target(Meta("tt123", "movie", "Film"), "tt123", 42)
        assertEquals(listOf("tt123", "tmdb:movie:42"), movie.aliases)
        val series = HarborReviews.target(Meta("tmdb:tv:42", "series", "Show"), "tt456", 42)
        assertEquals(listOf("tmdb:tv:42", "tt456"), series.aliases)
        val anime = HarborReviews.target(Meta("kitsu:42", "series", "Anime"), "tt123", 42)
        assertEquals("anime", anime.mediaType)
        assertEquals(listOf("kitsu:42"), anime.aliases)
    }
}
