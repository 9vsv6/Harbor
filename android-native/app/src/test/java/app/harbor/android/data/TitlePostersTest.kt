package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlePostersTest {
    @Test fun normalizesTitleIdsAcrossNamespacesAndEpisodes() {
        assertEquals("tt0137523", TitlePosters.normalizeTitleId("tt0137523:1:2"))
        assertEquals("tmdb:series:1399", TitlePosters.normalizeTitleId("tmdb:tv:1399"))
        assertEquals("tmdb:series:1399", TitlePosters.normalizeTitleId("tmdb:series:1399:2:4"))
        assertEquals("tmdb:movie:550", TitlePosters.normalizeTitleId("tmdb:movie:550"))
        assertEquals("kitsu:123", TitlePosters.normalizeTitleId("kitsu:123:5"))
        assertEquals("mal:21", TitlePosters.normalizeTitleId("mal:21:1"))
        assertEquals("anilist:21", TitlePosters.normalizeTitleId("anilist:21"))
        assertEquals("anidb:69", TitlePosters.normalizeTitleId("anidb:69:3"))
        assertEquals("custom:abc", TitlePosters.normalizeTitleId("custom:abc"))
    }

    @Test fun validatesPathsAndBuildsTmdbUrls() {
        assertTrue(TitlePosters.isValidPath("/abc_123-X.jpg"))
        assertTrue(TitlePosters.isValidPath("/poster.PNG"))
        assertFalse(TitlePosters.isValidPath("https://evil.example/a.jpg"))
        assertFalse(TitlePosters.isValidPath("/../secret.jpg"))
        assertFalse(TitlePosters.isValidPath("/abc.jpg?api_key=1"))
        assertFalse(TitlePosters.isValidPath(""))
        assertEquals("https://image.tmdb.org/t/p/w342/abc.jpg", TitlePosters.urlFor("/abc.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w780/abc.jpg", TitlePosters.urlFor("/abc.jpg", "w780"))
        assertNull(TitlePosters.urlFor("invalid"))
    }

    @Test fun languagePriorityFollowsUserOriginalEnglishTextlessWithoutDuplicates() {
        assertEquals(
            listOf("ar", "ja", "en", null),
            TitlePosters.languagePriority(AppSettings(imageLanguage = "ar-SA"), "ja", "en"),
        )
        assertEquals(
            listOf("en", "ja", null),
            TitlePosters.languagePriority(AppSettings(imageLanguage = "", appLanguage = "en"), "ja", "en"),
        )
        assertEquals(
            listOf("en", null),
            TitlePosters.languagePriority(AppSettings(imageLanguage = "en"), "en", "en"),
        )
        assertEquals(
            listOf(null, "ja", "en"),
            TitlePosters.languagePriority(AppSettings(imageLanguage = "null"), "ja", "en"),
        )
        assertEquals(
            listOf("fr", "en", null),
            TitlePosters.languagePriority(AppSettings(imageLanguage = "original"), "fr", "en"),
        )
        assertEquals("ar,ja,en,null", TitlePosters.includeImageLanguageParam(listOf("ar", "ja", "en", null)))
    }

    @Test fun ranksDeduplicatesFiltersAndCapsPosters() {
        val order = listOf("ar", "ja", "en", null)
        val raw = listOf(
            TitlePosters.RawPoster("/textless.jpg", null, 9.0, 10),
            TitlePosters.RawPoster("/en-low.jpg", "en", 5.0, 10),
            TitlePosters.RawPoster("/en-high.jpg", "en", 8.5, 20),
            TitlePosters.RawPoster("/ja.jpg", "ja", 7.0, 5),
            TitlePosters.RawPoster("/ar.jpg", "ar", 6.0, 1),
            TitlePosters.RawPoster("/ar.jpg", "en", 9.9, 100), // duplicate path keeps better language rank
            TitlePosters.RawPoster("/de.jpg", "de", 10.0, 50), // excluded language
            TitlePosters.RawPoster("not-a-path", "en", 10.0, 50), // invalid path
        )
        val ranked = TitlePosters.rankPosters(raw, order)
        assertEquals(
            listOf("/ar.jpg", "/ja.jpg", "/en-high.jpg", "/en-low.jpg", "/textless.jpg"),
            ranked.map { it.filePath },
        )
    }

    @Test fun rankPostersCapsAtSixtyAndRetainsCurrentChoice() {
        val order = listOf("en", null)
        val raw = (1..80).map { i ->
            TitlePosters.RawPoster("/p$i.jpg", "en", voteAverage = (100 - i).toDouble(), voteCount = i)
        }
        val capped = TitlePosters.rankPosters(raw, order, currentPath = "/p75.jpg")
        assertEquals(TitlePosters.MAX_PICKER_POSTERS, capped.size)
        assertTrue(capped.any { it.filePath == "/p75.jpg" })
        assertEquals(capped.size, capped.map { it.filePath }.distinct().size)
    }

    @Test fun storeCapsAtFiveHundredEvictsOldestAndHandlesAliases() {
        var store = emptyMap<String, String>()
        for (i in 1..505) {
            store = TitlePosters.update(store, "tt$i", "/p$i.jpg")
        }
        assertEquals(TitlePosters.MAX_ENTRIES, store.size)
        assertNull(TitlePosters.resolvePath(store, "tt1"))
        assertNull(TitlePosters.resolvePath(store, "tt5"))
        assertEquals("/p6.jpg", TitlePosters.resolvePath(store, "tt6"))
        assertEquals("/p505.jpg", TitlePosters.resolvePath(store, "tt505"))

        // Non-anime titles sync IMDb and TMDB aliases and clear both together.
        val paired = TitlePosters.update(emptyMap(), "tt0137523", "/fight.jpg", aliases = listOf("tmdb:movie:550"))
        assertEquals("/fight.jpg", TitlePosters.resolvePath(paired, "tt0137523"))
        assertEquals("/fight.jpg", TitlePosters.resolvePath(paired, "tmdb:movie:550"))
        val cleared = TitlePosters.update(paired, "tt0137523", null, aliases = listOf("tmdb:movie:550"))
        assertTrue(cleared.isEmpty())

        // Anime ids stay scoped to their own entry without overwriting shared TMDB/IMDb ids.
        val anime = TitlePosters.update(emptyMap(), "kitsu:123", "/anime.jpg", aliases = listOf("tmdb:series:999", "tt999"))
        assertEquals("/anime.jpg", TitlePosters.resolvePath(anime, "kitsu:123"))
        assertNull(TitlePosters.resolvePath(anime, "tmdb:series:999"))
        assertNull(TitlePosters.resolvePath(anime, "tt999"))
    }

    @Test fun encodeAndDecodeRoundTripDropsInvalidEntries() {
        val encoded = TitlePosters.encode(mapOf("tt1" to "/ok.jpg", "bad" to "https://evil/x.jpg"))
        val decoded = TitlePosters.decode(encoded)
        assertEquals(mapOf("tt1" to "/ok.jpg"), decoded)
        assertTrue(TitlePosters.decode("not json").isEmpty())
    }
}
