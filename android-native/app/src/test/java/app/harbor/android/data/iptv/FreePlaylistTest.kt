package app.harbor.android.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What free public playlists do that a provider's doesn't: a guide for each country, and web pages for channels. */
class FreePlaylistTest {
    private fun ch(name: String, group: String, tvgId: String? = null) = IptvChannel(name, tvgId, name, null, group, "http://x/$name")
    private fun url(code: String) = "https://guides.test/epg_ripper_$code.xml.gz"

    @Test fun countryFromGuideName() {
        assertEquals("IT", GuidePicker.countryOf(url("IT1")))
        assertEquals("GB", GuidePicker.countryOf(url("UK1")))
        assertNull(GuidePicker.countryOf(url("ALL_SOURCES1")))
        assertNull(GuidePicker.countryOf(url("US_SPORTS1")))
    }

    @Test fun picksChosenThenOwnThenBiggest() {
        val channels = List(9) { ch("i$it", "Italy") } + List(5) { ch("p$it", "Poland") } + List(3) { ch("s$it", "Spain") } + ch("u", "USA")
        val guides = listOf("AL1", "ALL_SOURCES1", "ES1", "IT1", "IT2", "PL1", "US2").map(::url)
        assertEquals(listOf("ES1", "US2", "IT1", "PL1").map(::url), GuidePicker.pick(guides, channels, listOf("ES"), "US", 4))
        assertEquals(listOf("IT1", "PL1", "ES1").map(::url), GuidePicker.pick(guides, channels, emptyList(), "JP", 3))
        assertEquals(guides.take(2), GuidePicker.pick(guides.take(2), channels, emptyList(), "JP", 3))
    }

    @Test fun idsWrittenDifferentlyMatch() {
        val show = EpgProgram("Sky.News.HD.uk", "News", startMs = 0, endMs = 10)
        val epg = EpgIndex(byChannel = mapOf("Sky.News.HD.uk" to listOf(show)))
        assertEquals(listOf(show), EpgResolver.programs(ch("Something", "UK", "SkyNews.uk"), epg, emptyMap(), emptyMap()))
        assertTrue(EpgResolver.programs(ch("Something", "UK", "SkySport.uk"), epg, emptyMap(), emptyMap()).isEmpty())
        assertNull(EpgResolver.idKey("12345"))
    }

    @Test fun keepsOnlyThePlaylistsProgrammes() {
        val xml = """<tv><channel id="A.One.it"><display-name>A One</display-name></channel><channel id="b.it"><display-name>Other</display-name></channel>
            <programme channel="A.One.it" start="20260101000000 +0000" stop="20260101010000 +0000"><title>x</title></programme>
            <programme channel="b.it" start="20260101000000 +0000" stop="20260101010000 +0000"><title>y</title></programme></tv>"""
        val wanted = EpgResolver.wanted(listOf(ch("a one", "Italy")), emptyList())
        val read = Xmltv.parseStream(xml.byteInputStream(), windowNowMs = null, wanted = wanted)
        assertEquals(listOf("x"), read.programs.map { it.title })
        assertEquals(2, read.channelMeta.size)
        assertTrue(EpgResolver.wanted(emptyList(), listOf("b.it"))("b.it", null))
    }

    @Test fun webPages() {
        assertTrue(WebChannels.isPage("https://www.youtube.com/@name/live"))
        assertTrue(WebChannels.isPage("https://www.twitch.tv/name"))
        assertFalse(WebChannels.isPage("https://cdn.test/youtube.com/live.m3u8"))
        assertEquals("Q8WQLBl9nUA", WebChannels.videoId("https://www.youtube.com/watch?v=Q8WQLBl9nUA&t=1"))
        assertNull(WebChannels.videoId("https://www.youtube.com/@name/live"))
    }

    @Test fun guideTimes() {
        assertEquals(0L, Xmltv.parseXmltvTime("19700101000000 +0000"))
        assertEquals(java.time.Instant.parse("2028-02-29T21:30:05Z").toEpochMilli(), Xmltv.parseXmltvTime("20280229233005 +0200"))
        assertEquals(java.time.Instant.parse("2026-03-01T05:30:00Z").toEpochMilli(), Xmltv.parseXmltvTime("20260228233000 -0600"))
        assertEquals(java.time.Instant.parse("2025-12-31T23:59:00Z").toEpochMilli(), Xmltv.parseXmltvTime("202512312359"))
        assertNull(Xmltv.parseXmltvTime("soon"))
    }
}
