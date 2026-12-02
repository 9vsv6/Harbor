package app.harbor.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistTransferTest {
    @Test fun exportUsesTraktAliasesAndLeavesAnimeAndUnknownIdsOut() {
        val source = listOf(
            Meta("tt10", "movie", "Existing"),
            Meta("tmdb:tv:20", "series", "Existing show"),
            Meta("tmdb:movie:20", "movie", "New movie"),
            Meta("kitsu:4", "series", "An anime"),
            Meta("addon:5", "series", "Unknown"),
        ).map { it.transferTitle() }
        val destination = listOf(TransferTitle("Same movie", "movie", "tt10", 10), TransferTitle("Same show", "series", "tt20", 20))
        val preview = watchlistPreview(WatchlistDirection.Export, source, destination)
        assertEquals(listOf("New movie"), preview.additions.map { it.name })
        assertEquals(listOf("Existing", "Existing show"), preview.existing)
        assertEquals(listOf("An anime", "Unknown"), preview.skipped)
        assertEquals(1, preview.skippedAnime)
        assertEquals(row("""{"ids":{"tmdb":20}}"""), preview.additions.single().traktWire())
    }

    @Test fun importUsesImdbThenTmdbAndDetectsExistingAndDuplicateTitles() {
        val source = listOf(
            parseTraktTransferTitle(row("""{"type":"show","show":{"title":"An old show","ids":{"imdb":"tt12","tmdb":12}}}""")),
            parseTraktTransferTitle(row("""{"type":"show","show":{"title":"New Show","ids":{"tmdb":13}}}""")),
            TransferTitle("Duplicate", "series", tmdb = 13),
            parseTraktTransferTitle(row("""{"type":"movie","movie":{"title":"New Movie","ids":{"imdb":"tt13","tmdb":13}}}""")),
            parseTraktTransferTitle(row("""{"type":"episode","episode":{"title":"No title ID","ids":{"imdb":"tt14"}}}""")),
        )
        val destination = listOf(Meta("tmdb:series:12", "tv", "Old show").transferTitle())
        val preview = watchlistPreview(WatchlistDirection.Import, source, destination)
        assertEquals(listOf("tmdb:tv:13", "tt13"), preview.additions.map { it.toMeta().id })
        assertEquals(listOf("An old show"), preview.existing)
        assertEquals(listOf("Duplicate", "No title ID"), preview.skipped)
    }

    @Test fun stremioBookmarkRestoresMembershipAndPreservesHistoryAndUnknownFields() {
        val previous = row("""{"_id":"tt42","removed":true,"temp":true,"_ctime":"old","state":{"timeOffset":125,"video_id":"tt42:1:2"},"extra":true}""")
        val bookmark = stremioBookmark(Meta("tt42", "series", "Restored"), previous, "now")
        assertFalse(bookmark.transferFlag("removed")!!)
        assertFalse(bookmark.transferFlag("temp")!!)
        assertTrue(bookmark.transferFlag("extra")!!)
        assertEquals(previous["state"], bookmark["state"])
        assertEquals("old", bookmark.string("_ctime"))
        assertEquals("now", bookmark.string("_mtime"))
        val new = stremioBookmark(Meta("tt99", "movie", "New"), null, "now")
        assertEquals(0, new.transferObject("state")?.transferInt("timeOffset"))
        assertEquals("tt99", new.string("_id"))
    }

    @Test fun traktCountsAddedAndExistingSeparatelyFromUnmatched() {
        val response = row("""{"added":{"movies":2},"existing":{"movies":1},"not_found":{"movies":[{"imdb":"tt05"}]}}""")
        val result = traktWatchlistResult(response, "movies", 4)
        assertEquals(2, result.added)
        assertEquals(1, result.existing)
        assertEquals(1, result.unmatched)
        assertEquals(4, result.processed)
    }

    private fun row(json: String) = Json.parseToJsonElement(json).jsonObject
}
