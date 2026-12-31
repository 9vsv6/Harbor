package app.harbor.android.data.radio

import app.harbor.android.data.iptv.IptvChannel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioTest {
    @Test fun plsMirrorsAreOneStation() {
        val found = Radio.parseList("[playlist]\nNumberOfEntries=2\nFile1=http://a.example/1\nTitle1=(#1 - 3/100) Pier Radio\nFile2=http://b.example/2\nTitle2=(#2 - 5/100) Pier Radio\n")
        assertEquals(listOf("Pier Radio"), found.map { it.name })
        assertEquals("http://a.example/1", found[0].url)
    }

    @Test fun plsWithDifferentStationsKeepsThemAll() {
        val found = Radio.parseList("[Playlist]\r\nFile2=http://a.example/2\r\nTitle2=Two\r\nFile1=http://a.example/1\r\nTitle1=One\r\n")
        assertEquals(listOf("One", "Two"), found.map { it.name })
    }

    @Test fun m3uWithoutNamesIsOneStation() {
        val found = Radio.parseList("http://a.example/1\nhttp://b.example/2\n")
        assertEquals(1, found.size)
        assertEquals("", found[0].name)
    }

    @Test fun m3uWithNamesKeepsThemAll() {
        val found = Radio.parseList("#EXTM3U\n#EXTINF:-1 tvg-logo=\"http://a.example/l.png\",One\nhttp://a.example/1\n#EXTINF:-1,Two\nhttp://a.example/2\n")
        assertEquals(listOf("One", "Two"), found.map { it.name })
        assertEquals("http://a.example/l.png", found[0].logo)
        assertEquals(2, found.map { it.id }.distinct().size)
    }

    @Test fun mixedListKeepsOnlyRadio() {
        val found = Radio.parseList("#EXTM3U\n#EXTINF:-1,A TV channel\nhttp://a.example/tv\n#EXTINF:-1 radio=\"true\",FM\nhttp://a.example/fm\n")
        assertEquals(listOf("FM"), found.map { it.name })
    }

    @Test fun webPageHasNoStations() = assertTrue(Radio.parseList("<html><body>hello</body></html>").isEmpty())

    @Test fun playlistStations() {
        fun ch(name: String, group: String?, url: String = "http://a.example/$name", attrs: Map<String, String> = emptyMap()) = IptvChannel(name, name = name, group = group, url = url, attrs = attrs)
        val found = Radio.inPlaylist(listOf(ch("tv", "NEWS"), ch("a", "UK| RADIO"), ch("b", "MUSIC", attrs = mapOf("radio" to "true")), ch("c", null, "http://a.example/x.mp3?k=1"), ch("d", "Radiology")))
        assertEquals(listOf("a", "b", "c"), found.map { it.id })
        assertFalse(Radio.isRadio(ch("a", "UK| RADIO")))
    }

    @Test fun addresses() {
        assertTrue(Radio.validAddress(" https://a.example/stream "))
        assertFalse(Radio.validAddress("a.example/stream"))
        assertFalse(Radio.validAddress("https://a b"))
    }

    @Test fun mp3AddressesDontHideTheRest() {
        val found = Radio.parseList("#EXTM3U\n#EXTINF:-1,One\nhttp://a.example/1.mp3\n#EXTINF:-1,Two\nhttp://a.example/stream/2\n")
        assertEquals(listOf("One", "Two"), found.map { it.name })
    }

    @Test fun oneStationsServersAreOneStation() {
        val pls = Radio.parseList("[playlist]\nFile1=http://a.example/1\nTitle1=Pier (#1): Calm\nFile2=http://b.example/2\nTitle2=Pier (#2): Calm\n")
        assertEquals(listOf("Pier: Calm"), pls.map { it.name })
        val m3u = Radio.parseList("#EXTM3U\n#EXTINF:-1,Pier\nhttp://a.example/1\n#EXTINF:-1,Pier\nhttp://b.example/2\n")
        assertEquals(listOf("http://a.example/1"), m3u.map { it.url })
    }
}
