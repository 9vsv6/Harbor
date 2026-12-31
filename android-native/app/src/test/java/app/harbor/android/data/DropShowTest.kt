package app.harbor.android.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.*
import org.junit.Test

class DropShowTest {
    private fun obj(raw: String) = Net.json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
    private fun rows(raw: String) = Net.json.parseToJsonElement(raw) as JsonArray

    @Test fun onlyShowsCanBeDropped() {
        assertTrue(DropShow.droppable(Meta(id = "tt1", type = "series", name = "A")))
        assertTrue(DropShow.droppable(Meta(id = "kitsu:1", type = "anime", name = "A")))
        assertFalse(DropShow.droppable(Meta(id = "tt2", type = "movie", name = "A")))
        assertFalse(DropShow.droppable(Meta(id = "x", type = "tv", name = "A")))
    }

    /** One tracker saying yes is enough: the others may be slow, hang or fail. */
    @Test fun oneYesIsEnoughAndAFailureIsNot() = runBlocking {
        withTimeout(5_000) {
            assertTrue(DropShow.anyTrue(listOf({ error("down") }, { awaitCancellation() }, { true })))
            assertFalse(DropShow.anyTrue(listOf({ error("down") }, { false })))
            assertFalse(DropShow.anyTrue(emptyList()))
        }
    }

    @Test fun traktRowsMatchByImdbOrTmdbOnly() {
        val list = rows("""[{"show":{"ids":{"imdb":"tt123","tmdb":55,"tvdb":9}}},{"movie":{"ids":{"imdb":"tt777"}}},{}]""")
        assertTrue(DropShow.listsShow(list, obj("""{"imdb":"tt123"}""")))
        assertTrue(DropShow.listsShow(list, obj("""{"tmdb":55}""")))
        assertFalse(DropShow.listsShow(list, obj("""{"imdb":"tt12"}""")))
        assertFalse(DropShow.listsShow(list, obj("""{"imdb":"tt777"}""")))
    }

    @Test fun traktMustConfirmTheDrop() {
        DropShow.confirmTrakt(obj("""{"added":{"shows":1},"not_found":{"shows":[]}}"""))
        // Already dropped: Trakt adds none, and that is fine.
        DropShow.confirmTrakt(obj("""{"added":{"shows":0},"not_found":{"shows":[]}}"""))
        assertThrows(IllegalStateException::class.java) { DropShow.confirmTrakt(obj("""{"added":{"shows":0},"not_found":{"shows":[{"ids":{"imdb":"tt1"}}]}}""")) }
        assertThrows(IllegalStateException::class.java) { DropShow.confirmTrakt(obj("{}")) }
    }
}
