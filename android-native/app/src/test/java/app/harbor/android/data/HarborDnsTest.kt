package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test
import java.net.UnknownHostException

class HarborDnsTest {
    @Test fun onlyHarborDomainsUseTheFallback() {
        listOf("harborcommunity.site", "HarborCommunity.Site", "harborcommunity.site.", "sync.harborcommunity.site", "bugs.harborcommunity.site").forEach {
            assertTrue(it, HarborDns.covered(it))
        }
        listOf("api.trakt.tv", "evilharborcommunity.site", "harborcommunity.site.example", "example.com", "localhost").forEach {
            assertFalse(it, HarborDns.covered(it))
        }
    }

    @Test fun readsPublicARecordsWithTheirTtl() {
        val body = """{"Status":0,"Answer":[
            {"name":"harborcommunity.site.","type":1,"TTL":300,"data":"104.21.49.36"},
            {"name":"harborcommunity.site.","type":1,"TTL":120,"data":"172.67.141.11"}]}"""
        val (addresses, ttl) = HarborDns.parseAnswer(body)!!
        assertEquals(listOf("104.21.49.36", "172.67.141.11"), addresses.map { it.hostAddress })
        assertEquals(120L, ttl)
    }

    @Test fun ttlIsKeptBetweenOneMinuteAndOneHour() {
        fun ttl(seconds: Int) = HarborDns.parseAnswer("""{"Status":0,"Answer":[{"type":1,"TTL":$seconds,"data":"104.21.49.36"}]}""")!!.second
        assertEquals(60L, ttl(5))
        assertEquals(3_600L, ttl(86_400))
    }

    @Test fun skipsCnamesAndBlockedOrBrokenAnswers() {
        val withCname = """{"Status":0,"Answer":[{"type":5,"TTL":300,"data":"edge.example."},{"type":1,"TTL":300,"data":"104.21.49.36"}]}"""
        assertEquals(listOf("104.21.49.36"), HarborDns.parseAnswer(withCname)!!.first.map { it.hostAddress })
        listOf(
            """{"Status":3}""",
            """{"Status":0,"Answer":[{"type":1,"TTL":300,"data":"0.0.0.0"}]}""",
            """{"Status":0,"Answer":[{"type":1,"TTL":300,"data":"192.168.1.1"}]}""",
            """{"Status":0,"Answer":[{"type":5,"TTL":300,"data":"edge.example."}]}""",
            """{"Status":0}""",
            "<html>blocked</html>",
        ).forEach { assertNull(it, HarborDns.parseAnswer(it)) }
    }

    @Test fun ipv4LiteralsOnly() {
        assertEquals("1.2.3.4", HarborDns.ipv4("1.2.3.4")?.hostAddress)
        listOf(null, "", "1.2.3", "1.2.3.4.5", "256.1.1.1", "1.2.3.-4", "a.b.c.d", "harborcommunity.site", "2606:4700::1111", "1.2.3.0004").forEach {
            assertNull(it, HarborDns.ipv4(it))
        }
    }

    @Test fun traktSignInNamesHarborsServerOnLookupFailures() {
        val viaHarbor = TrackerPolicy.traktPollNetworkMessage(UnknownHostException("harborcommunity.site"), viaHarbor = true)
        assertTrue(viaHarbor.contains("harborcommunity.site"))
        assertTrue(viaHarbor.contains("Private DNS"))
        val ownApp = TrackerPolicy.traktPollNetworkMessage(java.net.SocketTimeoutException(), viaHarbor = false)
        assertEquals("Harbor couldn't reach Trakt. Check your connection and try again.", ownApp)
    }
}
