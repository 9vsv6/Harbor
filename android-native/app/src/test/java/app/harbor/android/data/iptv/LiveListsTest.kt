package app.harbor.android.data.iptv

import java.text.Collator
import java.util.Locale
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Live TV lists must come out exactly as the plain way of building them, kept below word for word, builds them. */
class LiveListsTest {
    private val groups = listOf(
        null, "", " ", "|", "US | News", "US| Sports", "USA Entertainment", "us kids", "AMERICAN", "UK: Sports", "GB Movies", "BRASIL", "BR - Abertos",
        "General", "GENERAL", "general", "Documentary", "News", "Sports", "FR France", "DE", "\uD83C\uDDE9\uD83C\uDDEA Deutschland",
        "\uD83C\uDDFA\uD83C\uDDF8 ABC", "\u0001", "General\u0001", "Gen\u0001eral", "E\u0301t\u00E9", "\u00C9te\u0301", "\u0627\u0644\u0639\u0631\u0628\u064A\u0629", "AR | General",
        "U\u017FA", "US Stra\u00DFe", "US \uFB01lm", "US Bu\u0130ness", "123", "US | 24/7", "MOVIES", "EX-YU", "Latino", "Discovery US", "co-op", "coop",
    )
    private val words = listOf(
        "HD", "FHD", "4K", "(East)", "West", "24/7", "New York", "NYC", "National", "LA", "live now", "backup", "raw", "alt", "stream 2", "s3", "test",
        "TX ", " CA ", "news", "sports", "channel", "network", "plus", "+", "tv", "movies", "family", "world", "e!", "a & e", "a&e", "a e", "id channel",
        "sy-fy", "c span", "c-span", "espn2", "espnu", "fxx", "h2", "nat geo", "natgeo wild", "NBC\u017FPORTS", "s\u0131nemax", "C\u0131nemax", "\u212AIDS", "pb\u017F", "\u0130TV", "\u00E9", "\u0644",
    )
    private val names = (TopNetworks.US_NETWORK_ROWS + TopNetworks.UK_NETWORK_ROWS + TopNetworks.BR_NETWORK_ROWS).flatMap { it.networks }.map { it.displayName }
    private val urls = listOf(
        "http://h/live/u/p/1.ts", "http://h/movie/u/p/1.mkv", "http://h/SERIES/u/p/1", "http://h/Movie", "http://h/movies/1", "/movie/", "//movie/", "http://movie/x",
        "http://series/", "", "/", "http://h/ser\u0131es/1", "http://h/\u017Feries/1", "http://h/mov\u0130e/1", "http://h/s/m/abcd/ab/", "movie/", "http://h/a/movie", "http://h//series//",
    )
    private val countries = listOf(null, "", "FR;DE", " US", "uk", "XX,US", "BR", "u.s.a", "AR")

    private fun playlist(r: Random, size: Int): List<IptvChannel> = List(size) { i ->
        val name = buildString {
            repeat(r.nextInt(4)) { append(if (r.nextInt(3) == 0) names[r.nextInt(names.size)] else words[r.nextInt(words.size)]).append(if (r.nextInt(5) == 0) "" else " ") }
            if (r.nextInt(3) > 0) append(names[r.nextInt(names.size)])
        }.let { if (r.nextInt(4) == 0) it.lowercase(Locale.ROOT) else if (r.nextInt(4) == 0) it.uppercase(Locale.ROOT) else it }
        val attrs = HashMap<String, String>()
        countries[r.nextInt(countries.size)]?.let { attrs["tvg-country"] = it }
        if (r.nextInt(12) == 0) attrs["tvg-type"] = listOf("movie", "SERIES", "live")[r.nextInt(3)]
        // Some playlists give two channels the same id.
        IptvChannel(id = "c${if (r.nextInt(8) == 0) r.nextInt(size) else i}", name = name, logo = "l$i", group = groups[r.nextInt(groups.size)], url = urls[if (r.nextInt(3) == 0) r.nextInt(urls.size) else 0], attrs = attrs)
    }

    private fun playlists() = (0 until 400L).asSequence().map { seed -> Random(seed).let { r -> r to playlist(r, listOf(0, 1, 2, 30, 300)[r.nextInt(5)]) } } +
        sequenceOf(Random(1).let { it to playlist(it, 8_000) })

    private fun assertSameChannels(old: List<IptvChannel>, new: List<IptvChannel>) {
        assertEquals(old.size, new.size)
        for (i in old.indices) assertSame("channel $i", old[i], new[i])
    }

    @Test
    fun networksAreUnchanged() {
        for ((_, channels) in playlists()) for (region in listOf("US", "gb", "BR", "FR", "")) {
            assertSameChannels(Old.filterChannelsByRegion(channels, region), TopNetworks.filterChannelsByRegion(channels, region))
            assertSameChannels(Old.promoteTopNetworks(channels, region), IptvLogic.promoteTopNetworks(channels, region))
            assertEquals(Old.topNetworks(channels, region), IptvLogic.topNetworks(channels, region))
            // Every channel, whatever its group, and the same network twice.
            val defs = TopNetworks.rowsForRegion(region).flatMap { it.networks }.let { it + it.take(3) }
            assertEquals(Old.resolveNetworks(channels, defs), TopNetworks.resolveNetworks(channels, defs))
        }
    }

    @Test
    fun countriesAreUnchanged() {
        for ((_, channels) in playlists()) {
            val (oldMap, oldCounts) = Old.byCountry(channels)
            val (newMap, newCounts) = IptvLogic.byCountry(channels)
            assertEquals(oldCounts, newCounts)
            assertEquals(oldMap.keys.toList(), newMap.keys.toList())
            for ((code, list) in oldMap) assertSameChannels(list, newMap.getValue(code))
            for (ch in channels) assertEquals(Old.countryOf(ch), IptvLogic.countryOf(ch))
        }
    }

    @Test
    fun orderAndGroupsAreUnchanged() {
        for ((r, channels) in playlists()) for (region in listOf("US", "gb", "XX")) {
            val languages = listOf(listOf("english"), emptyList(), listOf("French", "arabic", "x"), List(14) { "x" } + "german" + "french")[r.nextInt(4)]
            val pins = List(r.nextInt(3)) { "c${r.nextInt(300)}" }
            val stats = List(r.nextInt(5)) { "c${r.nextInt(300)}" }.associateWith { ChannelStat(it, "s", "", url = "", count = r.nextInt(6)) }
            val prefs = GroupPrefs(List(r.nextInt(3)) { groups[r.nextInt(groups.size)].orEmpty() }, List(r.nextInt(3)) { groups[r.nextInt(groups.size)] ?: IptvLogic.UNCATEGORIZED })
            assertSameChannels(Old.ordered(channels, region, languages, pins, stats, prefs), IptvLogic.ordered(channels, region, languages, pins, stats, prefs))
            assertEquals(Old.groups(channels, region, languages, prefs), IptvLogic.groups(channels, region, languages, prefs))
        }
    }

    @Test
    fun groupsTheCollatorCannotTellApartStayMixed() {
        val channels = List(6) { IptvChannel(id = "$it", name = "n", group = if (it % 2 == 0) "General" else "General\u0001", url = "") }
        assertEquals(0, Collator.getInstance(Locale.ROOT).compare("General", "General\u0001"))
        assertSameChannels(channels, IptvLogic.ordered(channels, "US", emptyList(), emptyList(), emptyMap(), GroupPrefs()))
    }

    @Test
    fun liveCheckIsUnchanged() {
        val r = Random(3)
        val bits = listOf("/", "m", "M", "movie", "series", "SERIES", "\u0131", "\u017F", "\u0130", "s", "e", "x", ":", "ov", "ie")
        repeat(100_000) {
            val ch = IptvChannel(id = "", name = "", url = buildString { repeat(r.nextInt(9)) { append(bits[r.nextInt(bits.size)]) } })
            assertEquals(ch.url, Old.isLive(ch), IptvLogic.isLive(ch))
        }
        for (url in urls) IptvChannel(id = "", name = "", url = url).let { assertEquals(url, Old.isLive(it), IptvLogic.isLive(it)) }
    }

    @Test
    fun hintsAreInEverythingAPatternFinds() {
        assertEquals(listOf("abc"), hintsOf("(?:^|[^a-z0-9])abc(?:$|[^a-z0-9])"))
        assertEquals(listOf("sports", "fs1"), hintsOf("fox\\s+sports\\s+1|\\bfs1\\b"))
        assertEquals(listOf("btn"), hintsOf("\\bbtn\\+?\\b"))
        assertEquals(listOf(""), hintsOf("(abc|d)?x"))
        assertEquals(listOf(""), hintsOf("(?!abc)"))
        assertEquals(listOf(""), hintsOf("a?\\d"))
        assertEquals(listOf("def"), hintsOf("abc?def"))
        for (row in TopNetworks.US_NETWORK_ROWS + TopNetworks.UK_NETWORK_ROWS + TopNetworks.BR_NETWORK_ROWS) for (def in row.networks) {
            assertTrue(def.id, def.hints.isNotEmpty() && "" !in def.hints)
            // Taking a pattern's hints out of a text must leave nothing for it to find.
            val r = Random(def.id.hashCode().toLong())
            val bits = def.match.pattern.lowercase(Locale.ROOT).split(Regex("[^a-z0-9!&+]+|\\\\[a-z]")).filter { it.isNotEmpty() } + listOf(" ", " ", "  ", "-", "+", "1", "2", "a", "e", "!", "&", " tv", def.displayName.lowercase(Locale.ROOT))
            repeat(3_000) {
                val text = buildString { repeat(1 + r.nextInt(6)) { append(bits[r.nextInt(bits.size)]) } }
                if (def.match.containsMatchIn(text)) assertTrue("${def.id}: $text", def.hints.any { it in text })
            }
        }
    }

    @Test
    fun everyLetterThatFoldsToAsciiIsListed() {
        val found = (0x80..0xFFFF).map { it.toChar() }.filter { c ->
            !c.isSurrogate() && listOf(c.toString().uppercase(Locale.ROOT), c.toString().lowercase(Locale.ROOT), c.toString().lowercase(Locale.ROOT).uppercase(Locale.ROOT))
                .any { s -> s.any { it in 'a'..'z' || it in 'A'..'Z' } }
        }
        assertEquals(found.joinToString("") { "%04x".format(it.code) }, FOLDS_TO_ASCII.toList().joinToString("") { "%04x".format(it.code) })
        val folding = (0x80..0xFFFF).map { it.toChar() }.filter { c -> ('a'..'z').any { Regex("$it", RegexOption.IGNORE_CASE).matches("$c") } }
        assertTrue(folding.isNotEmpty() && folding.all { it in FOLDS_TO_ASCII })
    }

    @Test
    fun aLineupKeepsItsListForOneRegion() {
        val channels = playlist(Random(5), 300)
        val lineup = LiveLineup("s", channels, emptyList(), emptyMap(), emptyMap(), emptyMap())
        val us = lineup.networksFirst("US")
        assertSameChannels(Old.promoteTopNetworks(channels, "US"), us)
        assertSame(us, lineup.networksFirst("US"))
        assertSameChannels(Old.promoteTopNetworks(channels, "GB"), lineup.networksFirst("GB"))
        assertSameChannels(us, lineup.networksFirst("US"))
        assertFalse(us === channels)
        assertSame(channels, lineup.networksFirst("FR"))
    }

    /** The lists as they were built before, one channel and one comparison at a time. */
    internal object Old {
        private const val UNCATEGORIZED = IptvLogic.UNCATEGORIZED
        private const val MOST_WATCHED_MIN = IptvLogic.MOST_WATCHED_MIN
        private fun scoreGroupForUser(group: String, region: String, preferredLanguages: List<String>) = IptvLogic.scoreGroupForUser(group, region, preferredLanguages)
        private fun re(pattern: String): Regex = Regex(pattern, RegexOption.IGNORE_CASE)

        @Suppress("UNCHECKED_CAST")
        private fun table(name: String) = CountryDetect::class.java.getDeclaredField(name).apply { isAccessible = true }.get(CountryDetect) as Map<String, String>
        private val ALIAS = table("ALIAS")
        private val NAME = table("NAME")
        private val SHORT = table("SHORT")

        private val REGION_GROUP_TOKENS: Map<String, List<Regex>> = mapOf(
            "US" to listOf("US", "USA", "AMERICAN").map { Regex("\\b$it\\b") },
            "USA" to listOf("US", "USA", "AMERICAN").map { Regex("\\b$it\\b") },
            "BR" to listOf("BR", "BRA", "BRASIL", "BRAZIL").map { Regex("\\b$it\\b") },
            "BRA" to listOf("BR", "BRA", "BRASIL", "BRAZIL").map { Regex("\\b$it\\b") },
            "GB" to listOf("UK", "GB", "BRITAIN", "BRITISH", "ENGLAND").map { Regex("\\b$it\\b") },
            "UK" to listOf("UK", "GB", "BRITAIN", "BRITISH", "ENGLAND").map { Regex("\\b$it\\b") },
        )

        private val PAREN_RE = Regex("\\(")
        private val STATE_CODE_RE = Regex("\\s[A-Z]{2}\\s")
        private val QUALITY_RE = re("\\b(HD|FHD|UHD|4K)\\b")
        private val COAST_RE = re("east\\s+coast|west\\s+coast|east|west")
        private val ALL_DAY_RE = re("24/7")
        private val NYC_RE = re("\\b(NEW YORK|NYC)\\b")
        private val NATIONAL_RE = re("\\bNATIONAL\\b")
        private val LA_RE = re("\\b(LOS ANGELES|LA)\\b")
        private val LIVE_NOW_RE = re("\\blive\\s+now\\b")
        private val BACKUP_RE = re("\\b(raw|backup|feed|mirror|secondary)\\b")
        private val ALT_RE = re("\\balt\\b|\\baltern")
        private val STREAM_NUM_RE = re("\\bstream\\s*\\d+\\b|\\bs\\d+\\b")
        private val TEST_RE = re("\\b(test|tmp|temp)\\b")

        fun rowsForRegion(region: String) = TopNetworks.rowsForRegion(region)

        fun filterChannelsByRegion(channels: List<IptvChannel>, region: String): List<IptvChannel> {
            val tokenRes = REGION_GROUP_TOKENS[region.uppercase(Locale.ROOT)] ?: return channels
            return channels.filter { ch ->
                val group = (ch.group ?: "").uppercase(Locale.ROOT)
                group.isNotEmpty() && tokenRes.any { it.containsMatchIn(group) }
            }
        }

        fun resolveNetworks(channels: List<IptvChannel>, defs: List<NetworkDef>): List<NetworkTile> {
            val out = ArrayList<NetworkTile>()
            val claimed = HashSet<String>()
            for (def in defs) {
                var bestChannel: IptvChannel? = null
                var bestScore = Double.NEGATIVE_INFINITY
                for (ch in channels) {
                    if (ch.id in claimed) continue
                    val haystack = "${ch.name} ${ch.group ?: ""}"
                    if (def.exclude != null && def.exclude.containsMatchIn(haystack)) continue
                    if (!def.match.containsMatchIn(haystack)) continue
                    val score = scoreChannel(ch, def)
                    if (score > bestScore) {
                        bestScore = score
                        bestChannel = ch
                    }
                }
                if (bestChannel != null) {
                    claimed.add(bestChannel.id)
                    out.add(NetworkTile(def.displayName, bestChannel.logo, bestChannel))
                }
            }
            return out
        }

        fun topNetworks(channels: List<IptvChannel>, region: String): List<NetworkRail> {
            val rows = rowsForRegion(region)
            if (rows.isEmpty()) return emptyList()
            val regional = filterChannelsByRegion(channels, region)
            val out = ArrayList<NetworkRail>(rows.size)
            for (row in rows) {
                val tiles = resolveNetworks(regional, row.networks)
                if (tiles.isNotEmpty()) {
                    out.add(NetworkRail(row.id, row.title, tiles))
                }
            }
            return out
        }

        fun promoteTopNetworks(channels: List<IptvChannel>, region: String): List<IptvChannel> {
            val rows = rowsForRegion(region)
            if (rows.isEmpty()) return channels
            val candidates = filterChannelsByRegion(channels, region)
            val allDefs = rows.flatMap { it.networks }
            val resolved = resolveNetworks(candidates, allDefs)
            if (resolved.isEmpty()) return channels
            val promotedIds = resolved.mapTo(HashSet()) { it.channel.id }
            val rest = channels.filter { it.id !in promotedIds }
            return resolved.map { it.channel } + rest
        }

        private fun scoreChannel(ch: IptvChannel, def: NetworkDef): Double {
            val name = ch.name
            var score = 100.0
            if (def.match.containsMatchIn(name)) score += 30.0
            if (PAREN_RE.containsMatchIn(name)) score -= 25.0
            if (STATE_CODE_RE.containsMatchIn(name)) score -= 12.0
            if (QUALITY_RE.containsMatchIn(name)) score += 5.0
            if (COAST_RE.containsMatchIn(name)) score += 3.0
            if (ALL_DAY_RE.containsMatchIn(name)) score -= 8.0
            if (NYC_RE.containsMatchIn(name)) score += 22.0
            if (NATIONAL_RE.containsMatchIn(name)) score += 30.0
            if (LA_RE.containsMatchIn(name)) score += 12.0
            if (LIVE_NOW_RE.containsMatchIn(name)) score -= 30.0
            if (BACKUP_RE.containsMatchIn(name)) score -= 25.0
            if (ALT_RE.containsMatchIn(name)) score -= 20.0
            if (STREAM_NUM_RE.containsMatchIn(name)) score -= 15.0
            if (TEST_RE.containsMatchIn(name)) score -= 30.0
            score -= name.length * 0.05
            return score
        }

        private val SEP = Regex("[|/:►▶▷»>\\[\\]\\{\\}()]+")
        private val NON_ALNUM = Regex("[^A-Z0-9]")
        private val ISO_2 = Regex("^[A-Z]{2}$")
        private val STRIP_REST_PREFIX = Regex("^[\\s|/:►▶▷»>\\-–—]+")
        private val FIRST_WORD_REST = Regex("^(\\S+)\\s+(.+)$")

        private fun lookup(raw: String): String? {
            val k = raw.uppercase(Locale.ROOT).replace(NON_ALNUM, "")
            if (k.isEmpty()) return null
            return ALIAS[k]
        }

        private fun flagToCode(s: String): String? {
            val letters = StringBuilder(2)
            var i = 0
            var seen = 0
            while (i < s.length && seen < 4) {
                val cp = s.codePointAt(i)
                i += Character.charCount(cp)
                seen += 1
                if (cp in 0x1F1E6..0x1F1FF && letters.length < 2) {
                    letters.append(('A'.code + (cp - 0x1F1E6)).toChar())
                }
            }
            return if (letters.length == 2) ALIAS[letters.toString()] else null
        }

        private fun mk(code: String): Country = Country(
            code = code,
            name = NAME[code] ?: code,
            short = SHORT[code] ?: code,
        )

        fun countryOfGroup(group: String?): Country? {
            if (group.isNullOrEmpty()) return null
            flagToCode(group)?.let { return mk(it) }
            val segs = group.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }
            val cands = ArrayList<String>(3)
            if (segs.isNotEmpty()) {
                cands.add(segs[0])
                segs[0].split(Regex("\\s+")).firstOrNull()?.let { cands.add(it) }
            }
            group.trim().split(Regex("\\s+")).firstOrNull()?.let { cands.add(it) }
            for (c in cands) {
                lookup(c)?.let { return mk(it) }
            }
            return null
        }

        fun countryOf(channel: IptvChannel): Country? {
            countryOfGroup(channel.group)?.let { return it }
            val tvg = channel.attrs["tvg-country"]
            if (!tvg.isNullOrEmpty()) {
                val first = tvg.split(Regex("[;,\\s]")).firstOrNull().orEmpty()
                lookup(first)?.let { return mk(it) }
            }
            return null
        }

        fun byCountry(channels: List<IptvChannel>): Pair<Map<String, List<IptvChannel>>, List<CountryCount>> {
            val groupCache = HashMap<String, Country?>()
            val channelsByCountry = LinkedHashMap<String, MutableList<IptvChannel>>()
            val meta = HashMap<String, Country>()
            for (ch in channels) {
                val gk = ch.group ?: ""
                var c = if (groupCache.containsKey(gk)) groupCache[gk] else {
                    countryOfGroup(ch.group).also { groupCache[gk] = it }
                }
                if (c == null) c = countryOf(ch)
                if (c == null) continue
                meta[c.code] = c
                channelsByCountry.getOrPut(c.code) { mutableListOf() }.add(ch)
            }
            val countries = channelsByCountry.entries
                .map { (code, list) -> CountryCount(meta.getValue(code), list.size) }
                .sortedByDescending { it.count }
            return channelsByCountry to countries
        }

        private val LIVE_PATH_REJECT_RE = Regex("/(movie|series)/", RegexOption.IGNORE_CASE)

        /** vod-classify.ts isLiveChannel */
        fun isLive(channel: IptvChannel): Boolean {
            val declared = (channel.attrs["tvg-type"] ?: channel.attrs["type"] ?: "").lowercase(Locale.ROOT)
            if (declared == "movie" || declared == "series") return false
            return !LIVE_PATH_REJECT_RE.containsMatchIn(channel.url)
        }

        private fun sortChannelsByGroupRelevance(
            channels: List<IptvChannel>,
            region: String,
            languages: List<String>,
        ): List<IptvChannel> {
            val scoreCache = HashMap<String, Int>()
            fun scoreOf(group: String?): Int {
                if (group.isNullOrEmpty()) return -1
                return scoreCache.getOrPut(group) { scoreGroupForUser(group, region, languages) }
            }
            val collator = Collator.getInstance(Locale.ROOT)
            return channels.sortedWith { a, b ->
                val sa = scoreOf(a.group)
                val sb = scoreOf(b.group)
                if (sa != sb) return@sortedWith sb.compareTo(sa)
                val ga = a.group ?: ""
                val gb = b.group ?: ""
                if (ga != gb) collator.compare(ga, gb) else 0
            }
        }

        private fun applyUserChannelOrder(
            channels: List<IptvChannel>,
            pins: List<String>,
            stats: Map<String, ChannelStat>,
        ): List<IptvChannel> {
            if (channels.isEmpty()) return channels
            val pinRank = HashMap<String, Int>(pins.size)
            pins.forEachIndexed { idx, id -> pinRank[id] = idx }
            val pinned = ArrayList<IptvChannel>()
            val watched = ArrayList<Pair<IptvChannel, Int>>()
            val rest = ArrayList<IptvChannel>()
            for (ch in channels) {
                if (pinRank.containsKey(ch.id)) {
                    pinned.add(ch)
                    continue
                }
                val n = stats[ch.id]?.count ?: 0
                if (n >= MOST_WATCHED_MIN) {
                    watched.add(ch to n)
                    continue
                }
                rest.add(ch)
            }
            if (pinned.isEmpty() && watched.isEmpty()) return channels
            pinned.sortBy { pinRank[it.id] ?: 0 }
            watched.sortByDescending { it.second }
            val out = ArrayList<IptvChannel>(channels.size)
            out.addAll(pinned)
            for ((ch, _) in watched) out.add(ch)
            out.addAll(rest)
            return out
        }

        /** use-channel-pipeline.ts: live only, by group relevance, then the user's pins and play counts, hidden groups out. */
        fun ordered(
            channels: List<IptvChannel>, region: String, languages: List<String>,
            pins: List<String>, stats: Map<String, ChannelStat>, prefs: GroupPrefs,
        ): List<IptvChannel> {
            val live = channels.filter(::isLive)
            val sorted = sortChannelsByGroupRelevance(live, region, languages)
            val userOrdered = applyUserChannelOrder(sorted, pins, stats)
            if (prefs.hidden.isEmpty()) return userOrdered
            val hidden = prefs.hidden.toHashSet()
            return userOrdered.filter { (it.group ?: UNCATEGORIZED) !in hidden }
        }

        /** group-relevance.ts sortGroupsByRelevance then channel-order.ts applyUserGroupOrder */
        fun groups(channels: List<IptvChannel>, region: String, languages: List<String>, prefs: GroupPrefs): List<String> {
            val liveGroups = LinkedHashSet<String>()
            for (ch in channels) {
                if (!isLive(ch)) continue
                val g = ch.group
                if (!g.isNullOrEmpty()) liveGroups.add(g)
            }
            val collator = Collator.getInstance(Locale.ROOT)
            val sorted = liveGroups.sortedWith { a, b ->
                val sa = scoreGroupForUser(a, region, languages)
                val sb = scoreGroupForUser(b, region, languages)
                if (sa != sb) sb.compareTo(sa) else collator.compare(a, b)
            }
            if (prefs.pinned.isEmpty() && prefs.hidden.isEmpty()) return sorted
            val hidden = prefs.hidden.toHashSet()
            val pinRank = HashMap<String, Int>(prefs.pinned.size)
            prefs.pinned.forEachIndexed { idx, g -> pinRank[g] = idx }
            val pinned = ArrayList<String>()
            val rest = ArrayList<String>()
            for (g in sorted) {
                if (g in hidden) continue
                if (pinRank.containsKey(g)) pinned.add(g) else rest.add(g)
            }
            pinned.sortBy { pinRank[it] ?: 0 }
            return pinned + rest
        }
    }
}
