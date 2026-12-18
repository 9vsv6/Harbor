package app.harbor.android.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors PC tests/iptv-url-credentials.test.ts and VOD/live classification. */
class IptvCredentialsAndClassificationTest {

    @Test
    fun userinfoCredentialsAreDetectedAndReplacedPartByPart() {
        assertEquals("***", IptvLogic.URL_SECRET_PLACEHOLDER)
        assertTrue(IptvLogic.hasUrlSecrets("http://alice:pa:ss@host.example:81/list.m3u"))
        assertEquals(
            "http://***:***@host.example:81/list.m3u",
            IptvLogic.redact("http://alice:pa:ss@host.example:81/list.m3u"),
        )
        assertEquals("https://***@host.example/x", IptvLogic.redact("https://alice@host.example/x"))
        assertEquals("https://:***@host.example/x", IptvLogic.redact("https://:only-pass@host.example/x"))
        assertFalse(IptvLogic.hasUrlSecrets("http://host.example/a@b.m3u"))
        assertFalse(IptvLogic.hasUrlSecrets("http://host.example/x?next=a@b"))
    }

    @Test
    fun credentialQueryParamsAreMatchedCaseInsensitivelyAndOnlyValuesChange() {
        val url = "http://h.example/get.php?UserName=bob&PassWord=s%26cret&type=m3u_plus&output=ts#frag"
        assertTrue(IptvLogic.hasUrlSecrets(url))
        assertEquals(
            "http://h.example/get.php?UserName=***&PassWord=***&type=m3u_plus&output=ts#frag",
            IptvLogic.redact(url),
        )
        assertEquals(
            "http://h.example/e.xml?user=***&pass=***&TOKEN=***&Key=***&api_key=***&apikey=***&pwd=***",
            IptvLogic.redact("http://h.example/e.xml?user=a&pass=b&TOKEN=c&Key=d&api_key=e&apikey=f&pwd=g"),
        )
        assertEquals(
            "http://h.example/p?access_token=***&auth_token=***&passwd=***",
            IptvLogic.redact("http://h.example/p?access_token=x&auth_token=y&passwd=z"),
        )
    }

    @Test
    fun unrelatedParamsEmptyValuesAndPlaceholdersAreNotSecrets() {
        val cases = listOf(
            "http://h.example/get.php?type=m3u_plus&output=ts",
            "http://h.example/list.m3u?keyword=news&user_agent=vlc&monkey=1&passport=2",
            "http://h.example/list.m3u?username=&password=",
            "http://h.example/list.m3u?username=***&password=***",
            "http://***:***@h.example/list.m3u",
            "http://h.example/list.m3u#token=abc",
            "not a url",
            "",
        )
        for (url in cases) {
            assertFalse(url, IptvLogic.hasUrlSecrets(url))
            assertEquals(url, url, IptvLogic.redact(url))
        }
    }

    @Test
    fun redactsEmbeddedUrlsInsideErrorMessages() {
        val msg = "Failed to load http://alice:secret@tv.example.com/get.php?username=u&password=p"
        assertEquals(
            "Failed to load http://***:***@tv.example.com/get.php?username=***&password=***",
            IptvLogic.redact(msg),
        )
    }

    @Test
    fun vodLiveClassificationExcludesDeclaredAndPathBasedMoviesAndSeries() {
        val live = IptvChannel("1", name = "News HD", url = "https://tv.example.com/live/u/p/100.ts")
        val movieUrl = IptvChannel("2", name = "Film", url = "https://tv.example.com/movie/u/p/200.mp4")
        val seriesUrl = IptvChannel("3", name = "Show S01E01", url = "https://tv.example.com/series/u/p/300.mkv")
        val declaredMovie = IptvChannel("4", name = "Cinema", url = "https://tv.example.com/4.ts", attrs = mapOf("tvg-type" to "movie"))
        val declaredSeries = IptvChannel("5", name = "Drama", url = "https://tv.example.com/5.ts", attrs = mapOf("type" to "series"))

        assertTrue(IptvLogic.isLive(live))
        assertFalse(IptvLogic.isLive(movieUrl))
        assertFalse(IptvLogic.isLive(seriesUrl))
        assertFalse(IptvLogic.isLive(declaredMovie))
        assertFalse(IptvLogic.isLive(declaredSeries))
    }
}
