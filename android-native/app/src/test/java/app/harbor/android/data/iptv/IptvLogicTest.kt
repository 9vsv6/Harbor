package app.harbor.android.data.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for country detection, channel ordering, top networks, search, and EPG resolution. */
class IptvLogicTest {

    private fun ch(
        id: String,
        name: String,
        group: String? = null,
        url: String = "https://stream.example.com/$id.ts",
        tvgId: String? = null,
        attrs: Map<String, String> = emptyMap(),
    ) = IptvChannel(id = id, tvgId = tvgId, name = name, group = group, url = url, attrs = attrs)

    @Test
    fun countryDetectionHandlesPrefixesFlagsAndTvgCountry() {
        assertEquals("US", IptvLogic.countryOfGroup("US | News")?.code)
        assertEquals("GB", IptvLogic.countryOfGroup("UK: Sports")?.code)
        assertEquals("UK", IptvLogic.countryOfGroup("UK: Sports")?.short)
        assertEquals("DE", IptvLogic.countryOfGroup("\uD83C\uDDE9\uD83C\uDDEA Deutschland")?.code)
        assertEquals("ARABIC", IptvLogic.countryOfGroup("AR | General")?.code)
        assertNull(IptvLogic.countryOfGroup("Documentary"))

        assertEquals("News", IptvLogic.stripCountryPrefix("US | News"))
        assertEquals("Sports", IptvLogic.stripCountryPrefix("UK Sports"))
        assertEquals("https://flagcdn.com/w40/us.png", IptvLogic.flagUrl("US"))
        assertNull(IptvLogic.flagUrl("ARABIC"))

        val fallbackCh = ch("1", "Channel 1", group = "General", attrs = mapOf("tvg-country" to "FR;DE"))
        assertEquals("FR", IptvLogic.countryOf(fallbackCh)?.code)

        val (byCode, counts) = IptvLogic.byCountry(
            listOf(
                ch("a", "A", "US | News"),
                ch("b", "B", "US | Sports"),
                ch("c", "C", "UK | Sports"),
            ),
        )
        assertEquals(2, byCode["US"]?.size)
        assertEquals(1, byCode["GB"]?.size)
        assertEquals(listOf("US", "GB"), counts.map { it.country.code })
        assertEquals(listOf(2, 1), counts.map { it.count })
    }

    @Test
    fun channelOrderingAppliesLiveFilterRelevancePinsStatsAndHiddenGroups() {
        val channels = listOf(
            ch("vod", "A Movie", "US | Movies", url = "https://stream.example.com/movie/u/p/1.mp4"),
            ch("fr", "TF1", "FR | General"),
            ch("us1", "ABC", "US | Broadcast"),
            ch("us2", "CBS", "US | Broadcast"),
            ch("hid", "Hidden Ch", "Hidden Group"),
            ch("uk", "BBC One", "UK | Broadcast"),
        )
        val stats = mapOf(
            "uk" to ChannelStat("uk", "s", "BBC One", null, "UK | Broadcast", "https://stream.example.com/uk.ts", count = 5, lastAt = 100L),
        )
        val ordered = IptvLogic.ordered(
            channels = channels,
            region = "US",
            languages = listOf("english"),
            pins = listOf("fr"),
            stats = stats,
            prefs = GroupPrefs(hidden = listOf("Hidden Group")),
        )
        // Pinned ("fr") first, then most-watched ("uk", count>=3), then US group by relevance ("us1", "us2"); vod & hidden excluded.
        assertEquals(listOf("fr", "uk", "us1", "us2"), ordered.map { it.id })

        val groups = IptvLogic.groups(
            channels = channels,
            region = "US",
            languages = listOf("english"),
            prefs = GroupPrefs(pinned = listOf("FR | General"), hidden = listOf("Hidden Group")),
        )
        assertEquals(listOf("FR | General", "US | Broadcast", "UK | Broadcast"), groups)
    }

    @Test
    fun topNetworksResolvesAndPromotesRegionChannels() {
        val channels = listOf(
            ch("1", "Random Local", "FR | General"),
            ch("2", "CNN Backup", "US | News"),
            ch("3", "CNN HD", "US | News"),
            ch("4", "ESPN National HD", "US | Sports"),
        )
        val rails = IptvLogic.topNetworks(channels, "US")
        val newsRail = rails.firstOrNull { it.key == "us-news" }
        assertNotNull(newsRail)
        assertEquals("3", newsRail?.networks?.firstOrNull()?.channel?.id)

        val promoted = IptvLogic.promoteTopNetworks(channels, "US")
        assertEquals("3", promoted[0].id)
        assertEquals("4", promoted[1].id)
    }

    @Test
    fun searchSupportsArabicNormalizationAndCaseInsensitiveEnglish() {
        val channels = listOf(
            ch("1", "الأخبار المباشرة", "AR | News"),
            ch("2", "Sports One", "US | Sports"),
        )
        assertEquals(listOf("1"), IptvLogic.search(channels, "الاخبار").map { it.id })
        assertEquals(listOf("2"), IptvLogic.search(channels, "sports").map { it.id })
    }

    @Test
    fun epgResolverHandlesOverridesDuplicateTvgIdsAndNameFallback() {
        val p1 = EpgProgram("cnn.us", "Breaking News", null, 1000L, 2000L)
        val p2 = EpgProgram("bbc.uk", "World News", null, 1000L, 2000L)
        val epg = EpgIndex(
            byChannel = mapOf("cnn.us" to listOf(p1), "bbc.uk" to listOf(p2)),
            channelMeta = mapOf("bbc.uk" to EpgChannelMeta("BBC World", null)),
            fetchedAt = 1000L,
        )
        val chCnn = ch("c1", "CNN HD", tvgId = "cnn.us")
        val chFake = ch("c2", "Random Cooking", tvgId = "cnn.us")
        val chByName = ch("c3", "BBC World", tvgId = null)
        val counts = IptvLogic.tvgCounts(listOf(chCnn, chFake, chByName))

        assertEquals(1, IptvLogic.programs(chCnn, epg, counts, emptyMap()).size)
        assertEquals(0, IptvLogic.programs(chFake, epg, counts, emptyMap()).size)
        assertEquals(1, IptvLogic.programs(chByName, epg, counts, emptyMap()).size)
        assertEquals(
            "World News",
            IptvLogic.programs(chFake, epg, counts, mapOf("c2" to "bbc.uk")).first().title,
        )
    }

    @Test
    fun titleFromNameAndCanHydrateFilterNewsAndSports() {
        assertEquals("inception" to 2010, IptvLogic.titleFromName("US | Inception 2010 FHD"))
        assertNull(IptvLogic.titleFromName("US | Breaking News HD"))
        assertTrue(IptvLogic.canHydrate(ch("1", "Cinema Classics", "Movies")))
        assertFalse(IptvLogic.canHydrate(ch("2", "ESPN", "US | Sports")))
    }
}
