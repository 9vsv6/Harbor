package app.harbor.android.data.radio

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioDirectoryTest {
    private val popular = RadioTopic("popular", "Popular")
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test fun shelfAndFiltersGoTogether() = assertEquals(
        listOf(mapOf("tag" to "jazz", "countrycode" to "JP", "language" to "japanese")),
        RadioDirectory.searches(RadioTopic("tag:jazz", "Jazz", tag = "jazz", place = "JP", language = "japanese"), " "),
    )

    @Test fun typedWordsAreANameThenAGenre() = assertEquals(
        listOf(mapOf("name" to "Jazz", "countrycode" to "FR"), mapOf("tag" to "jazz", "countrycode" to "FR")),
        RadioDirectory.searches(popular.copy(place = "FR"), "Jazz"),
    )

    @Test fun typedCountryFindsItsStations() = assertEquals(
        listOf(mapOf("name" to "japan"), mapOf("countrycode" to "JP")), RadioDirectory.searches(popular, "japan"),
    )

    @Test fun shortWordsAreOnlyAName() = assertEquals(listOf(mapOf("name" to "BB")), RadioDirectory.searches(popular, "BB"))

    /** The shelf that's open doesn't narrow a search by name, as before. */
    @Test fun openShelfDoesntNarrowASearch() = assertEquals(mapOf("name" to "pier"), RadioDirectory.searches(RadioTopic("country", "France", country = "FR"), "pier").first())

    @Test fun genreFromTheLongListKeepsItsShelf() {
        val topics = RadioDirectory.topics("US")
        assertEquals("k-pop", RadioDirectory.topic("tag:k-pop", topics).tag)
        assertEquals("Hip-hop", RadioDirectory.topic("tag:hiphop", topics).label)
        assertEquals("popular", RadioDirectory.topic("mine", topics).key)
    }

    @Test fun yourCountryLeads() {
        val found = RadioDirectory.countries(json("""[{"name":"France","iso_3166_1":"FR","stationcount":9},{"name":"X","iso_3166_1":"","stationcount":8},{"name":"Oman","iso_3166_1":"OM","stationcount":2}]"""), "OM")
        assertEquals(listOf("OM", "FR"), found.map { it.value })
    }

    @Test fun genresLeaveOutPlacesAndFormats() {
        val found = RadioDirectory.genres(json("""[{"name":"pop","stationcount":9},{"name":"germany","stationcount":8},{"name":"mp3","stationcount":7},{"name":"de","stationcount":6},{"name":"south-america","stationcount":5},{"name":"80s","stationcount":4}]"""))
        assertEquals(listOf("pop", "80s"), found.map { it.value })
    }

    private val result = json("""{"results":[
        {"artistName":"A Tribute Band","trackName":"Get Lucky","artworkUrl100":"https://a.example/1/100x100bb.jpg"},
        {"artistName":"Daft Punk, Pharrell Williams & Nile Rodgers","trackName":"Get Lucky (feat. Pharrell Williams)","artworkUrl100":"https://a.example/2/100x100bb.jpg"}]}""")

    private fun cover(song: String) = RadioCovers.parts(song)?.let { (a, b) -> RadioCovers.pick(result, a, b) }

    @Test fun coverOfTheRightSong() {
        assertEquals("https://a.example/2/600x600bb.jpg", cover("DAFT PUNK ft. Pharrell - Get Lucky (Radio Edit)"))
        assertEquals("https://a.example/2/600x600bb.jpg", cover("Get Lucky - Daft Punk"))
        assertEquals("https://a.example/2/600x600bb.jpg", cover("Daft Punk - Get Lucky - Remastered 2013"))
        assertNull(cover("Daft Punk - One More Time"))
        assertNull(cover("Daft - Get Lucky Again Tonight"))
    }

    @Test fun talkHasNoCover() {
        assertNull(RadioCovers.parts("The Morning Show"))
        assertNull(RadioCovers.parts("Pier FM - "))
    }

    @Test fun onlyPicturesAreCovers() {
        assertEquals("https://a.example/c.jpg?x=1", RadioCovers.sent(" https://a.example/c.jpg?x=1"))
        assertNull(RadioCovers.sent("https://a.example/"))
        assertNull(RadioCovers.sent(null))
    }
}
