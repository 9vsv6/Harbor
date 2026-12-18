package app.harbor.android.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.GZIPOutputStream

/** Mirrors PC tests/iptv-catchup-xmltv-time.test.ts and iptv-m3u-epg-header.test.ts, plus M3U & gzip XMLTV tests. */
class IptvM3uAndXmltvTest {

    private fun one(extinf: String): IptvChannel =
        M3u.parseM3u("#EXTM3U\n#EXTINF:-1 $extinf\nhttps://cdn.example.com/one.ts", "p").first()

    private fun utcMs(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int = 0): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, day, hour, min, sec)
        }
        return cal.timeInMillis
    }

    // ---- iptv-catchup-xmltv-time.test.ts ----

    @Test
    fun catchupTypeIsNotUsedAsCatchupSource() {
        assertNull(one("""tvg-id="a" catchup="shift",One""").catchupSource)
        assertNull(one("""tvg-id="a" catchup="default",One""").catchupSource)
    }

    @Test
    fun catchupUrlOrQueryTemplateIsKeptAsCatchupSource() {
        assertEquals("?utc={utc}&lutc={lutc}", one("""catchup="?utc={utc}&lutc={lutc}",One""").catchupSource)
        assertEquals(
            "https://cdn.example.com/arc/{utc}",
            one("""catchup-source="https://cdn.example.com/arc/{utc}" catchup="shift",One""").catchupSource,
        )
    }

    @Test
    fun titleWithQuotedWordBeforeCommaSplitsAtFirstUnquotedComma() {
        assertEquals(
            """Show "Live", Now""",
            one("""tvg-id="a" group-title="News",Show "Live", Now""").name,
        )
    }

    @Test
    fun xmltvTimesWithAndWithoutSecondsParse() {
        assertEquals(utcMs(2026, 11, 27, 19, 30, 0), Xmltv.parseXmltvTime("202611271930 +0000"))
        assertEquals(utcMs(2026, 11, 27, 19, 30, 45), Xmltv.parseXmltvTime("20261127193045 +0000"))
        assertEquals(utcMs(2026, 11, 27, 17, 30, 0), Xmltv.parseXmltvTime("202611271930 +0200"))
    }

    // ---- iptv-m3u-epg-header.test.ts ----

    @Test
    fun readsUrlTvgFromExtm3uHeader() {
        val text =
            "#EXTM3U url-tvg=\"https://cdn.example.com/guide.xml.gz\"\n" +
                "#EXTINF:-1 tvg-id=\"one\" group-title=\"News\",One\nhttps://cdn.example.com/one.ts"
        assertEquals(
            listOf("https://cdn.example.com/guide.xml.gz"),
            M3u.readM3uHeaderEpgUrls(text, "https://cdn.example.com/playlist.m3u"),
        )
    }

    @Test
    fun readsXTvgUrlAndTvgUrlWithSingleOrDoubleQuotes() {
        val x = "#EXTM3U x-tvg-url='https://guide.example.com/a.xml'\n"
        val tvg = "#EXTM3U tvg-url=\"https://guide.example.com/b.xml\"\n"
        assertEquals(listOf("https://guide.example.com/a.xml"), M3u.readM3uHeaderEpgUrls(x))
        assertEquals(listOf("https://guide.example.com/b.xml"), M3u.readM3uHeaderEpgUrls(tvg))
    }

    @Test
    fun splitsCommaSeparatedGuideUrlsAndDedupes() {
        val text =
            "#EXTM3U url-tvg=\"https://a.example.com/one.xml, https://b.example.com/two.xml\" " +
                "x-tvg-url=\"https://a.example.com/one.xml\"\n"
        assertEquals(
            listOf("https://a.example.com/one.xml", "https://b.example.com/two.xml"),
            M3u.readM3uHeaderEpgUrls(text),
        )
    }

    @Test
    fun resolvesRelativeGuideUrlsAgainstPlaylistUrl() {
        val text = "#EXTM3U url-tvg=\"guides/epg.xml\"\n"
        assertEquals(
            listOf("https://host.example.com/live/guides/epg.xml"),
            M3u.readM3uHeaderEpgUrls(text, "https://host.example.com/live/playlist.m3u"),
        )
    }

    @Test
    fun handlesBomBeforeHeader() {
        val text = "\uFEFF#EXTM3U url-tvg=\"https://cdn.example.com/epg.xml\"\n"
        assertEquals(listOf("https://cdn.example.com/epg.xml"), M3u.readM3uHeaderEpgUrls(text))
    }

    @Test
    fun ignoresMissingHeadersNonHttpUrlsAndLateHeaders() {
        assertEquals(emptyList<String>(), M3u.readM3uHeaderEpgUrls("#EXTINF:-1,One\nhttps://example.com/1.ts"))
        assertEquals(emptyList<String>(), M3u.readM3uHeaderEpgUrls("#EXTM3U url-tvg=\"file:///tmp/epg.xml\""))
        assertEquals(
            emptyList<String>(),
            M3u.readM3uHeaderEpgUrls("#EXTINF:-1,One\n#EXTM3U url-tvg=\"https://example.com/epg.xml\""),
        )
    }

    // ---- M3U parsing, headers, dividers, catchup ----

    @Test
    fun parsesM3uChannelsWithHeadersGroupsAndFiltersDecorativeAndDividers() {
        val m3u = """
            #EXTM3U url-tvg="https://epg.example.com/guide.xml"
            #EXTGRP:US | News
            #EXTINF:-1 tvg-id="cnn.us" tvg-logo="https://img.example.com/cnn.png",CNN HD
            #EXTVLCOPT:http-user-agent=CustomUA/1.0
            #EXTVLCOPT:http-referrer=https://ref.example.com/
            https://stream.example.com/cnn.m3u8|cookie=sid%3D42
            #EXTINF:-1,##### SPORTS #####
            https://stream.example.com/div.ts
            #EXTINF:-1,========
            https://stream.example.com/dec.ts
            #EXTINF:120 group-title="UK | Sports" catchup="flussonic",Sky Sports
            https://stream.example.com/sky/index.m3u8
        """.trimIndent()

        val parsed = M3u.parseM3u(m3u, "src1")
        assertEquals(3, parsed.size) // decorative "========" dropped during parse
        val cleaned = M3u.filterChannelsForDisplay(parsed)
        assertEquals(2, cleaned.size) // divider "##### SPORTS #####" dropped for display

        val cnn = cleaned[0]
        assertEquals("cnn.us", cnn.tvgId)
        assertEquals("CNN HD", cnn.name)
        assertEquals("US | News", cnn.group)
        assertEquals("https://stream.example.com/cnn.m3u8", cnn.url)
        val hdrs = IptvLogic.headers(cnn)
        assertEquals("CustomUA/1.0", hdrs["User-Agent"])
        assertEquals("https://ref.example.com/", hdrs["Referer"])
        assertEquals("sid=42", hdrs["Cookie"])

        val sky = cleaned[1]
        assertEquals(120.0, sky.durationSec)
        assertTrue(IptvLogic.hasCatchup(sky))
        val start = utcMs(2026, 12, 18, 10, 0, 0)
        val end = utcMs(2026, 12, 18, 11, 0, 0)
        assertEquals(
            "https://stream.example.com/sky/index-${start / 1000}-3600.m3u8",
            IptvLogic.catchupUrl(sky, start, end),
        )
    }

    // ---- Gzip XMLTV + window filtering + DTD disabled ----

    @Test
    fun parsesGzipXmltvAndFiltersTo12hPast36hFutureWindow() {
        val nowMs = utcMs(2026, 12, 18, 12, 0, 0)
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="ch1.example">
                <display-name>Example News</display-name>
                <icon src="https://img.example.com/ch1.png" />
              </channel>
              <programme start="20261217100000 +0000" stop="20261217110000 +0000" channel="ch1.example">
                <title>Too Old</title>
              </programme>
              <programme start="20261218113000 +0000" stop="20261218123000 +0000" channel="ch1.example">
                <title>Midday Report &amp; More</title>
                <desc>Live coverage</desc>
                <category>News</category>
              </programme>
              <programme start="20261221120000 +0000" stop="20261221130000 +0000" channel="ch1.example">
                <title>Too Far Ahead</title>
              </programme>
            </tv>
        """.trimIndent()

        val gzBytes = ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
            bos.toByteArray()
        }

        val result = Xmltv.parseStream(ByteArrayInputStream(gzBytes), windowNowMs = nowMs)
        assertEquals(1, result.channelMeta.size)
        assertEquals("Example News", result.channelMeta["ch1.example"]?.displayName)
        assertEquals("https://img.example.com/ch1.png", result.channelMeta["ch1.example"]?.icon)
        assertEquals(1, result.programs.size)
        val prog = result.programs.first()
        assertEquals("Midday Report & More", prog.title)
        assertEquals("Live coverage", prog.description)
        assertEquals("News", prog.category)

        val nowNext = IptvLogic.nowNext(result.programs, nowMs)
        assertNotNull(nowNext.current)
        assertEquals("Midday Report & More", nowNext.current?.title)
        assertEquals(0.5f, nowNext.progress ?: 0f, 0.001f)
    }

    @Test
    fun xmltvRejectsDoctypeAndExternalEntities() {
        val xxe = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE tv [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <tv>
              <programme start="20261218113000 +0000" stop="20261218123000 +0000" channel="c1">
                <title>&xxe;</title>
              </programme>
            </tv>
        """.trimIndent()
        try {
            Xmltv.parseXmltv(xxe)
            fail("Expected DOCTYPE/XXE to be rejected")
        } catch (_: Throwable) {
            // Expected: disallow-doctype-decl rejects the payload.
        }
    }
}
