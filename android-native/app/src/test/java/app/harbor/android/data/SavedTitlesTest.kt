package app.harbor.android.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedTitlesTest {
    private val now = "2026-12-26T20:00:00.000Z"
    private val film = Meta(id = "tt32897959", type = "movie", name = "A film", poster = "https://x/p.jpg")
    private fun item(removed: Boolean, temp: Boolean) =
        Net.json.parseToJsonElement("""{"_id":"tt32897959","type":"movie","name":"A film","removed":$removed,"temp":$temp,"extra":"kept","state":{"timeOffset":500,"timesWatched":1}}""").jsonObject
    private fun JsonObject.item() = Net.json.decodeFromJsonElement(LibraryItem.serializer(), this)

    @Test fun savedOnAnotherDeviceIsSavedHere() {
        assertTrue(SavedTitles.bookmarked(item(removed = false, temp = false).item()))
        val shown = SavedTitles.merge(emptyList(), listOf(item(removed = false, temp = false).item()), emptyList())
        assertTrue(SavedTitles.has(SavedTitles.allIds(shown), film))
    }

    /** What Harbor PC leaves behind when a title is taken off the library. */
    @Test fun removedOnPcIsGoneHere() {
        assertFalse(SavedTitles.bookmarked(item(removed = true, temp = true).item()))
        assertFalse(SavedTitles.bookmarked(item(removed = false, temp = true).item()))
        assertEquals(emptyList<Meta>(), SavedTitles.merge(emptyList(), listOf(item(removed = true, temp = true).item()), emptyList()))
    }

    @Test fun removingKeepsWhatYouWatched() {
        val off = SavedTitles.change(item(removed = false, temp = false), "tt32897959", film, adding = false, now = now)!!
        assertTrue(off.item().removed && off.item().temp)
        assertEquals(500L, off.item().state?.timeOffset)
        assertEquals("kept", off.string("extra"))
        assertEquals(now, off.string("_mtime"))
        assertNull(SavedTitles.change(off, "tt32897959", film, adding = false, now = now))
        assertNull(SavedTitles.change(null, "tt32897959", film, adding = false, now = now))
        val on = SavedTitles.change(off, "tt32897959", film, adding = true, now = now)!!
        assertTrue(SavedTitles.bookmarked(on.item()))
        assertEquals(1, on.item().state?.timesWatched)
        assertNull(SavedTitles.change(on, "tt32897959", film, adding = true, now = now))
    }

    @Test fun aNewTitleGetsAWholeRecord() {
        val on = SavedTitles.change(null, "tt32897959", film, adding = true, now = now)!!
        assertTrue(SavedTitles.bookmarked(on.item()))
        assertEquals("movie", on.string("type"))
        assertEquals(setOf("lastWatched", "timeWatched", "timeOffset", "overallTimeWatched", "timesWatched", "flaggedWatched", "duration", "video_id", "watched", "lastVidReleased", "noNotif"), on["state"]!!.jsonObject.keys)
        assertEquals("series", SavedTitles.change(null, "tt1", film.copy(type = "series"), adding = true, now = now)!!.string("type"))
    }

    @Test fun stremioIds() {
        assertEquals("tt1", SavedTitles.cloudId("tt1:1:2", null))
        assertEquals("tt1", SavedTitles.cloudId("tmdb:movie:5", "tt1"))
        assertEquals("tmdb:movie:5", SavedTitles.cloudId("tmdb:movie:5", null))
        assertNull(SavedTitles.cloudId("kitsu:5", "tt1"))
        assertNull(SavedTitles.cloudId("plugin:5", null))
    }

    @Test fun `only a title Stremio had and marks removed was taken off elsewhere`() {
        fun item(id: String, removed: Boolean, temp: Boolean) = Net.json.decodeFromString(LibraryItem.serializer(), """{"_id":"$id","type":"movie","name":"x","removed":$removed,"temp":$temp}""")
        val items = listOf(item("tt1", true, true), item("tt2", false, false), item("tt3", true, true))
        assertEquals(setOf("tt1"), SavedTitles.takenOff(setOf("tt1", "tt2", "tt4"), items))
    }
}
