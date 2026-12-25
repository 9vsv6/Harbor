package app.harbor.android.data

import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultContentTest {
    private fun plain(id: String, name: String) = Manifest(id = id, name = name, types = listOf("movie"), resources = listOf(JsonPrimitive("stream")))

    @After fun reset() { AdultContent.choice = AdultContent.HIDE }

    @Test fun ordinaryAddonsAreNotAdult() {
        for ((id, name) in listOf("com.linvo.cinemeta" to "Cinemeta", "community.anime.kitsu" to "Anime Kitsu", "org.essex.tv" to "Essex TV", "com.cockpit" to "Cockpit", "a.b" to "Analytics"))
            assertFalse(name, AdultContent.addon(plain(id, name)))
    }

    @Test fun adultAddonsAreFoundByFlagTypeAndName() {
        assertTrue(AdultContent.addon(plain("org.stremio.porntube", "Tube")))
        assertTrue(AdultContent.addon(plain("a.b", "XXX Movies")))
        assertTrue(AdultContent.addon(plain("a.nsfw.b", "Films")))
        assertTrue(AdultContent.addon(Manifest(id = "a", types = listOf("adult"))))
        assertTrue(AdultContent.addon(Net.json.decodeFromString(Manifest.serializer(), """{"id":"a","behaviorHints":{"adult":true}}""")))
    }

    @Test fun hiddenAddonsAnswerNothing() {
        val adult = plain("a.b", "XXX Movies")
        assertFalse(adult.supports("stream", "movie", "tt1"))
        AdultContent.choice = AdultContent.BEFORE
        assertTrue(adult.supports("stream", "movie", "tt1"))
        assertFalse(AdultContent.listed)
        AdultContent.choice = AdultContent.SHOW
        assertTrue(adult.supports("stream", "movie", "tt1"))
        assertTrue(AdultContent.listed)
    }
}
