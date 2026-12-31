package app.harbor.android.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktCommentApiTest {
    @Test fun postUsesPcFieldsForMoviesAndShows() {
        val movie = TraktCommentApi.title(Meta("tt1234567", "movie", "A Film"), "tt1234567", 12)!!
        val show = TraktCommentApi.title(Meta("tmdb:tv:22", "series", "A Show"), null, null)!!
        assertEquals(json("""{"comment":"One two three four five.","spoiler":true,"review":false,"share":false,"movie":{"ids":{"imdb":"tt1234567","tmdb":12}}}"""),
            TraktCommentApi.postBody(movie.kind, movie.ids, "  One two three four five.  ", true))
        assertEquals(json("""{"comment":"One two three four five.","spoiler":false,"review":false,"share":false,"show":{"ids":{"tmdb":22}}}"""),
            TraktCommentApi.postBody(show.kind, show.ids, "One two three four five.", false))
    }

    @Test fun episodePostUsesVerifiedEpisodeIds() {
        val details = json("""{"season":2,"number":5,"ids":{"trakt":123456,"imdb":"tt2345678","tmdb":42,"tvdb":5}}""")
        val ids = TraktCommentApi.episodeSubjectIds(details, 2, 5)!!
        val body = TraktCommentApi.postBody("episode", ids, "One two three four five.", false)
        assertEquals(json("""{"ids":{"trakt":123456,"tmdb":42,"imdb":"tt2345678"}}"""), body["episode"])
        assertNull(TraktCommentApi.episodeSubjectIds(details, 3, 5))
        assertNull(TraktCommentApi.episodeSubjectIds(json("""{"season":2,"number":5,"ids":{"trakt":0}}"""), 2, 5))
    }

    @Test fun repliesContainOnlyTextAndSpoilerAndCheckWordMinimum() {
        assertEquals(json("""{"comment":"One two\nthree four five.","spoiler":true}"""),
            TraktCommentApi.replyBody(" One  two\nthree four five. ".replace("  ", " "), true))
        assertEquals(4, TraktCommentApi.wordCount("   one   two\nthree\tfour   "))
        assertThrows(IllegalArgumentException::class.java) { TraktCommentApi.replyBody("one two three four", false) }
    }

    @Test fun reviewThresholdIsTwoHundredWordsAndTraktClassifiesIt() {
        val words = List(200) { "word" }
        assertFalse(TraktCommentApi.isReview(words.dropLast(1).joinToString(" ")))
        assertTrue(TraktCommentApi.isReview(words.joinToString(" ")))
        val body = TraktCommentApi.postBody("show", json("""{"imdb":"tt1234567"}"""), words.joinToString(" "), false)
        assertEquals("false", body["review"].toString())
    }

    @Test fun parsesCommentAndLikeResponseWithoutConfusingDisplayNameWithUsername() {
        val response = Net.json.parseToJsonElement("""
            [{"id":3000000000,"comment":" A review with spoilers here. ","spoiler":true,"review":true,"likes":2,"replies":1,
                "created_at":"2026-11-04T00:00:00.000Z","user_stats":{"rating":8},
                "user":{"username":"sky","name":"Sky Person","images":{"avatar":{"full":"https://example.com/avatar"}}}},
             {"id":2,"comment":null}]
        """.trimIndent()) as JsonArray
        val comment = TraktCommentApi.parseComments(response).single()
        assertEquals(TraktComment(3000000000L, "A review with spoilers here.", true, true, 2, 1,
            "2026-11-04", 8, "Sky Person", "https://example.com/avatar", "sky", createdAt = "2026-11-04T00:00:00.000Z"), comment)
        val likes = Net.json.parseToJsonElement("""[{"type":"comment","comment":{"id":3000000000}},{"type":"list","list":{"id":5}}]""") as JsonArray
        assertEquals(listOf(3000000000L), TraktCommentApi.likedIds(likes))
    }

    @Test fun extractsTraktValidationAndHttpMessages() {
        assertEquals("must be at least 5 words", TraktCommentApi.apiError(422, """{"errors":{"comment":["Comment - must be at least 5 words"]}}"""))
        assertEquals("Your account is restricted", TraktCommentApi.apiError(403, """{"error_description":"Your account is restricted","error":"forbidden"}"""))
        assertEquals("forbidden", TraktCommentApi.apiError(403, """{"error":"forbidden"}"""))
        assertEquals("HTTP 500: (empty body)", TraktCommentApi.apiError(500, ""))
        assertEquals("HTTP 503: unavailable", TraktCommentApi.apiError(503, "unavailable"))
    }

    private fun json(text: String): JsonObject = Net.json.parseToJsonElement(text).jsonObject
}
