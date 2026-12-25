package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerLinksTest {
    @Test fun malStateSurvivesTheReturnPage() {
        assertTrue(Mal.fromThisAttempt("harbor://mal?code=abc&state=a%7Eb.c-d_e", "a~b.c-d_e"))
        assertTrue(Mal.fromThisAttempt("harbor://mal?code=abc&state=a~b", "a~b"))
        assertFalse(Mal.fromThisAttempt("harbor://mal?code=abc&state=other", "a~b"))
        assertFalse(Mal.fromThisAttempt("harbor://mal?code=abc&state=other", null))
        assertTrue("a code pasted alone", Mal.fromThisAttempt("def50200abc", "a~b"))
        repeat(50) { assertTrue(Regex("[A-Za-z0-9]{64}").matches(Mal.newVerifier())) }
    }

    @Test fun oldStremboxdSignInIsForgotten() {
        val old = """{"mal":{"clientId":"c","accessToken":"m"},"letterboxd":{"userToken":"t","userId":"u1","username":"dave"}}"""
        assertTrue(TrackerCopies.holdsStremboxd(old))
        val kept = TrackerCopies.write(TrackerCopies.read(old))
        assertFalse(TrackerCopies.holdsStremboxd(kept) || "u1" in kept)
        assertEquals("m", TrackerCopies.read(kept).mal?.accessToken)
    }

    @Test fun letterboxdSettingsKeepOnlyTheUsername() {
        val old = """{"enabled":true,"mode":"full","username":"dave","selectedCatalogs":["letterboxd-watchlist"],"listRefs":[{"id":"a","name":"b"}]}"""
        assertEquals(LetterboxdSettings(true, "dave"), Net.json.decodeFromString(LetterboxdSettings.serializer(), old))
    }

    @Test fun friendsReviewsAddress() {
        val film = "https://letterboxd.com/film/klaus/"
        assertEquals("https://letterboxd.com/dave_v/friends/film/klaus/reviews/", Reviews.letterboxdFriendsUrl(" @dave_v ", film))
        listOf("", "a/b", "../x", "dave?x").forEach { assertNull(it, Reviews.letterboxdFriendsUrl(it, film)) }
        assertNull(Reviews.letterboxdFriendsUrl("dave", "https://letterboxd.com/imdb/tt1/"))
    }
}
