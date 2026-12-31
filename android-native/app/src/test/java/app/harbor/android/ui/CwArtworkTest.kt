package app.harbor.android.ui

import app.harbor.android.data.Meta
import app.harbor.android.data.Tmdb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class CwArtworkTest {
    @Test fun persistedArtworkFillsBlankFieldsWithoutChangingIdentityOrKnownArtwork() {
        val stored = CwArtwork("poster", "background", "logo", 123)
        val restored = Json.decodeFromString(CwArtwork.serializer(), Json.encodeToString(CwArtwork.serializer(), stored))
        val out = restored.merge(Meta("tt1475582", "series", "Sherlock", poster = "new-poster", background = ""))
        assertEquals("tt1475582", out.id)
        assertEquals("Sherlock", out.name)
        assertEquals("new-poster", out.poster)
        assertEquals("background", out.background)
        assertEquals("logo", out.logo)
    }
    @Test fun emptyArtworkDoesNotReplaceMissingFieldsWithBlankUrls() {
        val meta = Meta("test", "movie", poster = "", background = " ")
        val out = CwArtwork.from(meta).merge(meta)
        assertNull(out.poster)
        assertNull(out.background)
    }
    @Test fun aPictureWithoutTextComesFirstAndTheUsualOneWaitsForThatAnswer() {
        val meta = Meta("tt1", "movie", poster = "poster", background = "titled")
        assertNull(cwCardImage(null, looking = true, meta, emptySet()))
        assertEquals("clean", cwCardImage("clean", looking = false, meta, emptySet()))
        // None exists, or TMDB didn't answer in time: the usual picture.
        assertEquals("titled", cwCardImage("", looking = false, meta, emptySet()))
        assertEquals("titled", cwCardImage(null, looking = false, meta, emptySet()))
        assertEquals("titled", cwCardImage("clean", looking = false, meta, setOf("clean")))
        assertEquals("poster", cwCardImage("clean", looking = false, meta, setOf("clean", "titled")))
    }
    @Test fun artworkSavedByAnOlderVersionStillReads() {
        assertNull(Json.decodeFromString(CwArtwork.serializer(), """{"poster":"p","savedAt":5}""").clean)
    }
    @Test fun onlyPicturesWithNoLanguageCountAsTextFree() {
        val images = Json.parseToJsonElement(
            """{"backdrops":[{"file_path":"/en.jpg","iso_639_1":"en","vote_average":9},{"file_path":"/low.jpg","iso_639_1":null,"vote_average":4},{"file_path":"/best.jpg","iso_639_1":null,"vote_average":6}]}""",
        ).jsonObject
        assertEquals("/best.jpg", Tmdb.pickTextless(images, "backdrops"))
        assertNull(Tmdb.pickTextless(images, "posters"))
    }
}
