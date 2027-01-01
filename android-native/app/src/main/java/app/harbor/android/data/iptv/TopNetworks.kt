// Mirrors PC src/lib/iptv/top-networks.ts.
package app.harbor.android.data.iptv

import java.util.Locale

internal data class NetworkDef(
    val id: String,
    val displayName: String,
    val match: Regex,
    val exclude: Regex? = null,
) {
    /** One of these is in every text [match] finds; "" when that can't be told. */
    val hints: List<String> by lazy { hintsOf(match.pattern) }
}

private val ESCAPE_RE = Regex("\\\\.")
private val CLASS_RE = Regex("\\[[^\\]]*\\]")
private val PLAIN_GROUP_RE = Regex("\\(\\?:[^()]*\\)")
private val LITERAL_RE = Regex("[a-z0-9!\\&]+(?![a-z0-9!\\&\\?\\*\\{])")

/** The longest literal of each alternative in [pattern]. Anything it can't read, such as other kinds of group, gives "". */
internal fun hintsOf(pattern: String): List<String> {
    val plain = pattern.replace(ESCAPE_RE, " ").replace(CLASS_RE, " ").replace(PLAIN_GROUP_RE, " ")
    if ('(' in plain || ')' in plain) return listOf("")
    return plain.split('|').map { alt -> LITERAL_RE.findAll(alt).maxByOrNull { it.value.length }?.value ?: "" }.distinct()
}

/** Characters outside ASCII that a regex ignoring case can take for ASCII letters, on the JVM's engine or Android's. */
internal const val FOLDS_TO_ASCII =
    "\u00DF\u0130\u0131\u0149\u017F\u01F0\u1E96\u1E97\u1E98\u1E99\u1E9A\u1E9E\u212A\uFB00\uFB01\uFB02\uFB03\uFB04\uFB05\uFB06"

internal data class NetworkRow(
    val id: String,
    val title: String,
    val networks: List<NetworkDef>,
)

internal object TopNetworks {
    private fun word(s: String): Regex =
        Regex("(?:^|[^a-z0-9])$s(?:$|[^a-z0-9])", RegexOption.IGNORE_CASE)

    private fun re(pattern: String): Regex = Regex(pattern, RegexOption.IGNORE_CASE)

    val US_NETWORK_ROWS: List<NetworkRow> = listOf(
        NetworkRow(
            id = "us-broadcast",
            title = "Broadcast networks",
            networks = listOf(
                NetworkDef("abc", "ABC", word("abc"), re("family|news\\s|abcn\\b|spark")),
                NetworkDef("cbs", "CBS", word("cbs"), re("sports|news\\s|cbsn\\b|justice")),
                NetworkDef("nbc", "NBC", word("nbc"), re("msnbc|cnbc|sports|news\\s")),
                NetworkDef("fox", "FOX", word("fox"), re("fox\\s+news|fox\\s+sports|fox\\s+business|news\\s")),
                NetworkDef("cw", "The CW", re("\\bcw\\b"), re("cwseed|news\\s")),
                NetworkDef("pbs", "PBS", re("\\bpbs\\b"), re("kids|news\\s")),
                NetworkDef("my-network", "MyNetwork", re("mynetwork")),
                NetworkDef("telemundo", "Telemundo", re("telemundo")),
                NetworkDef("univision", "Univision", re("univision"), re("tudn")),
                NetworkDef("estrella", "Estrella TV", re("estrella")),
            ),
        ),
        NetworkRow(
            id = "us-news",
            title = "News",
            networks = listOf(
                NetworkDef("cnn", "CNN", re("\\bcnn\\b"), re("cnn\\s+espanol")),
                NetworkDef("fox-news", "FOX News", re("fox\\s+news")),
                NetworkDef("msnbc", "MSNBC", re("msnbc")),
                NetworkDef("cnbc", "CNBC", re("\\bcnbc\\b"), re("world")),
                NetworkDef("fox-business", "FOX Business", re("fox\\s+business")),
                NetworkDef("newsmax", "Newsmax", re("newsmax")),
                NetworkDef("oan", "OAN", re("\\boan\\b|one\\s+america\\s+news")),
                NetworkDef("newsnation", "NewsNation", re("newsnation")),
                NetworkDef("bbc-america", "BBC America", re("bbc\\s+america")),
                NetworkDef("bbc-world", "BBC World", re("bbc\\s+world")),
                NetworkDef("bloomberg", "Bloomberg", re("bloomberg")),
                NetworkDef("weather", "Weather Channel", re("weather\\s+channel")),
                NetworkDef("c-span", "C-SPAN", re("\\bc[\\s-]?span\\b")),
            ),
        ),
        NetworkRow(
            id = "us-sports",
            title = "Sports",
            networks = listOf(
                NetworkDef("espn", "ESPN", re("\\bespn\\b"), re("espn2|espnu|espn\\s+news|espn\\s+deportes|espn\\+|espn\\s+plus")),
                NetworkDef("espn2", "ESPN2", re("\\bespn2\\b")),
                NetworkDef("espn-u", "ESPNU", re("\\bespnu\\b")),
                NetworkDef("espn-news", "ESPN News", re("espn\\s+news")),
                NetworkDef("espn-deportes", "ESPN Deportes", re("espn\\s+deportes")),
                NetworkDef("espn-plus", "ESPN+", re("espn\\+|espn\\s+plus")),
                NetworkDef("fs1", "FOX Sports 1", re("fox\\s+sports\\s+1|\\bfs1\\b")),
                NetworkDef("fs2", "FOX Sports 2", re("fox\\s+sports\\s+2|\\bfs2\\b")),
                NetworkDef("nbc-sports", "NBC Sports", re("nbc\\s+sports")),
                NetworkDef("cbs-sports", "CBS Sports", re("cbs\\s+sports")),
                NetworkDef("nfl-network", "NFL Network", re("\\bnfl\\s+network\\b")),
                NetworkDef("nfl-redzone", "NFL RedZone", re("redzone")),
                NetworkDef("nba-tv", "NBA TV", re("\\bnba\\s+tv\\b")),
                NetworkDef("mlb", "MLB Network", re("\\bmlb\\s+network\\b")),
                NetworkDef("nhl", "NHL Network", re("\\bnhl\\s+network\\b")),
                NetworkDef("tennis", "Tennis Channel", re("tennis\\s+channel")),
                NetworkDef("golf", "Golf Channel", re("golf\\s+channel")),
                NetworkDef("btn", "Big Ten Network", re("big\\s+ten\\s+network|\\bbtn\\+?\\b")),
                NetworkDef("sec", "SEC Network", re("sec\\s+network")),
                NetworkDef("acc", "ACC Network", re("acc\\s+network")),
                NetworkDef("olympic", "Olympic Channel", re("olympic\\s+channel")),
                NetworkDef("tudn", "TUDN", re("\\btudn\\b")),
            ),
        ),
        NetworkRow(
            id = "us-premium",
            title = "Premium movies",
            networks = listOf(
                NetworkDef("hbo", "HBO", re("\\bhbo\\b"), re("max|latino|hits")),
                NetworkDef("max", "Max", re("hbo\\s+max|\\bmax\\b"), re("cinemax|maxim")),
                NetworkDef("showtime", "Showtime", re("showtime")),
                NetworkDef("starz", "Starz", re("starz"), re("encore")),
                NetworkDef("cinemax", "Cinemax", re("cinemax")),
                NetworkDef("epix", "MGM+", re("\\bepix\\b|mgm\\+|mgm\\s+plus")),
                NetworkDef("paramount-plus", "Paramount+", re("paramount\\+|paramount\\s+plus")),
                NetworkDef("peacock", "Peacock", re("peacock")),
                NetworkDef("apple-tv-plus", "Apple TV+", re("apple\\s+tv\\+|apple\\s+tv\\s+plus")),
                NetworkDef("disney-plus", "Disney+", re("disney\\+|disney\\s+plus"), re("channel|jr|xd")),
                NetworkDef("netflix", "Netflix", re("netflix")),
                NetworkDef("tcm", "Turner Classic Movies", re("turner\\s+classic|\\btcm\\b")),
            ),
        ),
        NetworkRow(
            id = "us-entertainment",
            title = "Entertainment",
            networks = listOf(
                NetworkDef("amc", "AMC", re("\\bamc\\b"), re("\\+|plus")),
                NetworkDef("fx", "FX", re("\\bfx\\b"), re("fxx|fxm|fox")),
                NetworkDef("fxx", "FXX", re("\\bfxx\\b")),
                NetworkDef("fxm", "FXM", re("\\bfxm\\b")),
                NetworkDef("usa", "USA Network", re("usa\\s+network")),
                NetworkDef("tnt", "TNT", re("\\btnt\\b"), re("sports")),
                NetworkDef("tbs", "TBS", re("\\btbs\\b")),
                NetworkDef("bravo", "Bravo", re("\\bbravo\\b")),
                NetworkDef("e", "E!", re("\\be!\\s|^e!$|\\be!\\stv")),
                NetworkDef("syfy", "SyFy", re("sy[\\s-]?fy")),
                NetworkDef("comedy-central", "Comedy Central", re("comedy\\s+central")),
                NetworkDef("paramount-network", "Paramount Network", re("paramount\\s+network")),
                NetworkDef("ifc", "IFC", re("\\bifc\\b")),
                NetworkDef("sundance", "Sundance", re("sundance")),
                NetworkDef("pop-tv", "Pop TV", re("\\bpop\\s+tv\\b")),
                NetworkDef("we-tv", "WE tv", re("\\bwe\\s+tv\\b")),
                NetworkDef("ovation", "Ovation", re("ovation")),
                NetworkDef("reelz", "Reelz", re("reelz")),
            ),
        ),
        NetworkRow(
            id = "us-lifestyle",
            title = "Lifestyle & Reality",
            networks = listOf(
                NetworkDef("hgtv", "HGTV", re("\\bhgtv\\b")),
                NetworkDef("food", "Food Network", re("food\\s+network")),
                NetworkDef("tlc", "TLC", re("\\btlc\\b")),
                NetworkDef("lifetime", "Lifetime", re("\\blifetime\\b"), re("movies")),
                NetworkDef("lifetime-movies", "Lifetime Movies", re("lifetime\\s+movies")),
                NetworkDef("own", "OWN", re("\\bown\\b")),
                NetworkDef("ae", "A&E", re("\\ba[\\s&]+e\\b|a\\s*&\\s*e")),
                NetworkDef("investigation", "Investigation Discovery", re("investigation\\s+discovery|\\bid\\b\\s+channel")),
                NetworkDef("hallmark", "Hallmark", re("hallmark"), re("movies|drama")),
                NetworkDef("hallmark-movies", "Hallmark Movies", re("hallmark\\s+movies")),
                NetworkDef("diy", "DIY", re("\\bdiy\\b")),
                NetworkDef("magnolia", "Magnolia", re("magnolia")),
                NetworkDef("fyi", "FYI", re("\\bfyi\\b")),
            ),
        ),
        NetworkRow(
            id = "us-documentary",
            title = "Documentary & Discovery",
            networks = listOf(
                NetworkDef("discovery", "Discovery", re("discovery"), re("science|family|investigation|history")),
                NetworkDef("history", "History", re("\\bhistory\\b"), re("military|vault")),
                NetworkDef("history2", "History 2", re("history\\s+2|h2\\b")),
                NetworkDef("natgeo", "Nat Geo", re("nat\\s*geo|national\\s+geographic"), re("wild|mundo")),
                NetworkDef("natgeo-wild", "Nat Geo Wild", re("nat\\s*geo\\s+wild")),
                NetworkDef("smithsonian", "Smithsonian", re("smithsonian")),
                NetworkDef("science", "Science Channel", re("science\\s+channel")),
                NetworkDef("animal-planet", "Animal Planet", re("animal\\s+planet")),
                NetworkDef("travel", "Travel Channel", re("travel\\s+channel")),
                NetworkDef("destination", "Destination America", re("destination\\s+america")),
                NetworkDef("motortrend", "MotorTrend", re("motor\\s*trend")),
            ),
        ),
        NetworkRow(
            id = "us-kids",
            title = "Kids & Family",
            networks = listOf(
                NetworkDef("disney", "Disney Channel", re("disney\\s+channel")),
                NetworkDef("disney-jr", "Disney Jr", re("disney\\s+jr")),
                NetworkDef("disney-xd", "Disney XD", re("disney\\s+xd")),
                NetworkDef("nickelodeon", "Nickelodeon", re("nickelodeon"), re("jr|nicktoons")),
                NetworkDef("nick-jr", "Nick Jr", re("nick\\s+jr")),
                NetworkDef("nicktoons", "Nicktoons", re("nicktoons")),
                NetworkDef("cartoon-network", "Cartoon Network", re("cartoon\\s+network")),
                NetworkDef("boomerang", "Boomerang", re("boomerang")),
                NetworkDef("pbs-kids", "PBS Kids", re("pbs\\s+kids")),
                NetworkDef("universal-kids", "Universal Kids", re("universal\\s+kids")),
                NetworkDef("cartoonito", "Cartoonito", re("cartoonito")),
                NetworkDef("baby-tv", "Baby TV", re("baby\\s*tv")),
            ),
        ),
        NetworkRow(
            id = "us-music",
            title = "Music",
            networks = listOf(
                NetworkDef("mtv", "MTV", re("\\bmtv\\b"), re("mtv2|live|classic")),
                NetworkDef("mtv2", "MTV2", re("\\bmtv2\\b")),
                NetworkDef("mtv-classic", "MTV Classic", re("mtv\\s+classic")),
                NetworkDef("mtv-live", "MTV Live", re("mtv\\s+live")),
                NetworkDef("vh1", "VH1", re("\\bvh1\\b")),
                NetworkDef("bet", "BET", re("\\bbet\\b"), re("her")),
                NetworkDef("bet-her", "BET Her", re("bet\\s+her")),
                NetworkDef("cmt", "CMT", re("\\bcmt\\b")),
                NetworkDef("revolt", "Revolt", re("revolt")),
                NetworkDef("axs", "AXS TV", re("\\baxs\\s+tv\\b")),
            ),
        ),
    )

    val BR_NETWORK_ROWS: List<NetworkRow> = listOf(
        NetworkRow(
            id = "br-broadcast",
            title = "Rede aberta",
            networks = listOf(
                NetworkDef("globo", "Globo", re("\\bglobo\\b"), re("news|esporte")),
                NetworkDef("globonews", "GloboNews", re("globo\\s*news")),
                NetworkDef("sbt", "SBT", re("\\bsbt\\b")),
                NetworkDef("record", "Record", re("\\brecord\\b"), re("news")),
                NetworkDef("record-news", "Record News", re("record\\s+news")),
                NetworkDef("band", "Band", re("\\bband\\b"), re("sports|news")),
                NetworkDef("redetv", "RedeTV!", re("redetv")),
                NetworkDef("cnn-brasil", "CNN Brasil", re("cnn\\s+brasil")),
            ),
        ),
        NetworkRow(
            id = "br-sports",
            title = "Esportes",
            networks = listOf(
                NetworkDef("sportv", "SporTV", re("sportv")),
                NetworkDef("espn-br", "ESPN Brasil", re("espn\\s+brasil")),
                NetworkDef("premiere", "Premiere", re("premiere")),
                NetworkDef("combate", "Combate", re("combate")),
                NetworkDef("esporte-interativo", "Esporte Interativo", re("esporte\\s+interativo")),
            ),
        ),
    )

    val UK_NETWORK_ROWS: List<NetworkRow> = listOf(
        NetworkRow(
            id = "uk-broadcast",
            title = "Broadcast",
            networks = listOf(
                NetworkDef("bbc-one", "BBC One", re("bbc\\s+one")),
                NetworkDef("bbc-two", "BBC Two", re("bbc\\s+two")),
                NetworkDef("bbc-three", "BBC Three", re("bbc\\s+three")),
                NetworkDef("bbc-four", "BBC Four", re("bbc\\s+four")),
                NetworkDef("itv", "ITV", re("\\bitv\\b")),
                NetworkDef("channel-4", "Channel 4", re("channel\\s+4")),
                NetworkDef("channel-5", "Channel 5", re("channel\\s+5")),
                NetworkDef("sky-news", "Sky News", re("sky\\s+news")),
            ),
        ),
        NetworkRow(
            id = "uk-sports",
            title = "Sports",
            networks = listOf(
                NetworkDef("sky-sports", "Sky Sports", re("sky\\s+sports")),
                NetworkDef("bt-sport", "BT Sport", re("\\bbt\\s+sport\\b")),
                NetworkDef("tnt-sports-uk", "TNT Sports", re("tnt\\s+sports")),
                NetworkDef("eurosport", "Eurosport", re("eurosport")),
            ),
        ),
    )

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

    fun rowsForRegion(region: String): List<NetworkRow> = when (region.uppercase(Locale.ROOT)) {
        "US", "USA" -> US_NETWORK_ROWS
        "BR", "BRA" -> BR_NETWORK_ROWS
        "GB", "UK" -> UK_NETWORK_ROWS
        else -> emptyList()
    }

    fun filterChannelsByRegion(channels: List<IptvChannel>, region: String): List<IptvChannel> {
        val tokenRes = REGION_GROUP_TOKENS[region.uppercase(Locale.ROOT)] ?: return channels
        val inRegion = HashMap<String, Boolean>()
        return channels.filter { ch ->
            inRegion.getOrPut(ch.group ?: "") {
                val group = (ch.group ?: "").uppercase(Locale.ROOT)
                group.isNotEmpty() && tokenRes.any { it.containsMatchIn(group) }
            }
        }
    }

    private class Candidate(val channel: IptvChannel, val haystack: String) {
        val nameScore: Double by lazy(LazyThreadSafetyMode.NONE) { scoreName(channel.name) }
    }

    /** For each of [defs], the channels that hold one of its hints, in order: every channel it can match is among them. */
    private fun candidates(channels: List<IptvChannel>, defs: List<NetworkDef>): List<List<Candidate>> {
        val out = defs.map { ArrayList<Candidate>() }
        val byFirst = arrayOfNulls<ArrayList<Pair<String, Int>>>(128)
        val always = ArrayList<Int>()
        defs.forEachIndexed { d, def ->
            for (hint in def.hints) {
                if (hint.isEmpty()) always.add(d)
                else (byFirst[hint[0].code] ?: ArrayList<Pair<String, Int>>().also { byFirst[hint[0].code] = it }).add(hint to d)
            }
        }
        val seenBy = IntArray(defs.size) { -1 }
        channels.forEachIndexed { n, ch ->
            val haystack = "${ch.name} ${ch.group ?: ""}"
            var candidate: Candidate? = null
            fun add(d: Int) {
                if (seenBy[d] == n) return
                seenBy[d] = n
                out[d].add(candidate ?: Candidate(ch, haystack).also { candidate = it })
            }
            if (haystack.any { it.code >= 128 && it in FOLDS_TO_ASCII }) {
                for (d in defs.indices) add(d)
            } else {
                for (d in always) add(d)
                val lower = haystack.lowercase(Locale.ROOT)
                for (i in lower.indices) {
                    val first = lower[i].code
                    val hints = (if (first < 128) byFirst[first] else null) ?: continue
                    for ((hint, d) in hints) if (lower.startsWith(hint, i)) add(d)
                }
            }
        }
        return out
    }

    fun resolveNetworks(channels: List<IptvChannel>, defs: List<NetworkDef>): List<NetworkTile> =
        resolve(defs, candidates(channels, defs))

    private fun resolve(defs: List<NetworkDef>, candidates: List<List<Candidate>>): List<NetworkTile> {
        val out = ArrayList<NetworkTile>()
        val claimed = HashSet<String>()
        defs.forEachIndexed { d, def ->
            var bestChannel: IptvChannel? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (c in candidates[d]) {
                if (c.channel.id in claimed) continue
                if (!def.match.containsMatchIn(c.haystack)) continue
                if (def.exclude != null && def.exclude.containsMatchIn(c.haystack)) continue
                val score = scoreChannel(c, def)
                if (score > bestScore) {
                    bestScore = score
                    bestChannel = c.channel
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
        val found = candidates(regional, rows.flatMap { it.networks })
        val out = ArrayList<NetworkRail>(rows.size)
        var at = 0
        for (row in rows) {
            val tiles = resolve(row.networks, found.subList(at, at + row.networks.size))
            at += row.networks.size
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

    private fun scoreChannel(c: Candidate, def: NetworkDef): Double {
        val name = c.channel.name
        var score = c.nameScore
        if (def.match.containsMatchIn(name)) score += 30.0
        score -= name.length * 0.05
        return score
    }

    /** The part of a channel's score that is the same for every network. */
    private fun scoreName(name: String): Double {
        var score = 100.0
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
        return score
    }
}
