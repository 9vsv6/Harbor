package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetaLeanTest {
    private fun read(extra: String) = Net.json.decodeFromString(Meta.serializer(), """{"id":"tt1","type":"series","name":"A"$extra}""")

    @Test fun `only the links to an anime's other cours are kept`() {
        val meta = read(""","links":[{"name":"9.1","category":"imdb","url":"https://imdb.com/title/tt1"},{"name":"Sequel: B","category":"Franchise","url":"stremio:///detail/series/kitsu%3A42"}]""")
        assertEquals(1, (meta.links as kotlinx.serialization.json.JsonArray).size)
        assertEquals("kitsu:42", AnimeCours.linked(meta, "Sequel:"))
    }

    @Test fun `only the trailer that plays is kept`() {
        val meta = read(""","trailers":[{"source":"clip","type":"Clip"},{"source":"one","type":"Trailer"},{"source":"two","type":"Trailer"}]""")
        assertEquals("one", meta.trailerYouTube)
        assertEquals(1, (meta.trailers as kotlinx.serialization.json.JsonArray).size)
    }

    @Test fun `titles without them, or with another shape, still read`() {
        for (extra in listOf("", ""","links":null,"trailers":null""", ""","links":{"a":1},"trailers":"x"""", ""","trailers":[{"source":"c","type":"Clip"}]""")) {
            assertNull(read(extra).trailerYouTube)
            assertNull(AnimeCours.linked(read(extra), "Sequel"))
        }
    }

    @Test fun `a saved title reads the same again`() {
        val meta = read(""","trailers":[{"source":"one"}],"links":[{"name":"Prequel B","category":"franchise","url":"u"}]""")
        assertEquals(meta, Net.json.decodeFromString(Meta.serializer(), Net.json.encodeToString(Meta.serializer(), meta)))
    }
}
