package app.harbor.android.data.iptv

import java.net.URLDecoder
import java.text.Collator
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

/** Pure functions the Live TV screens call. No Android imports and no I/O, so they can be unit tested. */
object IptvLogic {
    const val UNCATEGORIZED = "Uncategorized"
    internal const val MOST_WATCHED_MIN = 3
    internal const val URL_SECRET_PLACEHOLDER = "***"

    private val LIVE_PATH_REJECT_RE = Regex("/(movie|series)/", RegexOption.IGNORE_CASE)

    /** vod-classify.ts isLiveChannel */
    fun isLive(channel: IptvChannel): Boolean {
        val declared = (channel.attrs["tvg-type"] ?: channel.attrs["type"] ?: "").lowercase(Locale.ROOT)
        if (declared == "movie" || declared == "series") return false
        return !mayBeVod(channel.url) || !LIVE_PATH_REJECT_RE.containsMatchIn(channel.url)
    }

    /** False only when [url] can't hold what [LIVE_PATH_REJECT_RE] looks for: two slashes as far apart as around those words. */
    private fun mayBeVod(url: String): Boolean {
        var i = url.indexOf('/')
        while (i >= 0) {
            val next = url.getOrNull(i + 1) ?: return false
            if ((next in "mMsS" || next.code >= 128) && (url.getOrNull(i + 6) == '/' || url.getOrNull(i + 7) == '/')) return true
            i = url.indexOf('/', i + 1)
        }
        return false
    }

    /** epg-resolver.ts computeTvgIdCounts */
    fun tvgCounts(channels: List<IptvChannel>): Map<String, Int> = EpgResolver.tvgCounts(channels)

    /** epg-resolver.ts epgProgramsForChannel; [overrides] is IptvStore.epgOverrides. */
    fun programs(channel: IptvChannel, epg: EpgIndex?, counts: Map<String, Int>, overrides: Map<String, String>): List<EpgProgram> =
        EpgResolver.programs(channel, epg, counts, overrides)

    /** xmltv.ts findCurrent plus use-live-home.ts buildNowItem's progress */
    fun nowNext(programs: List<EpgProgram>, nowMs: Long): NowNext = EpgResolver.nowNext(programs, nowMs)

    // ---- group-relevance.ts & channel-order.ts & use-channel-pipeline.ts ----

    private val REGION_TO_TOKENS: Map<String, List<String>> = mapOf(
        "US" to listOf("US", "USA", "UNITED STATES", "AMERICA", "AMERICAN"),
        "CA" to listOf("CA", "CAN", "CANADA", "CANADIAN"),
        "GB" to listOf("UK", "GB", "BRITAIN", "BRITISH", "ENGLAND", "ENGLISH"),
        "AU" to listOf("AU", "AUS", "AUSTRALIA", "AUSTRALIAN"),
        "NZ" to listOf("NZ", "NEW ZEALAND"),
        "IE" to listOf("IE", "IRELAND", "IRISH"),
        "IN" to listOf("IN", "INDIA", "INDIAN"),
        "FR" to listOf("FR", "FRANCE", "FRENCH"),
        "DE" to listOf("DE", "GERMANY", "DEUTSCH", "GERMAN"),
        "IT" to listOf("IT", "ITALY", "ITALIAN"),
        "ES" to listOf("ES", "SPAIN", "SPANISH"),
        "PT" to listOf("PT", "PORTUGAL", "PORTUGUESE"),
        "BR" to listOf("BR", "BRAZIL", "BRASIL"),
        "MX" to listOf("MX", "MEXICO", "MEXICAN"),
        "NL" to listOf("NL", "NETHERLANDS", "DUTCH"),
        "SE" to listOf("SE", "SWEDEN", "SWEDISH"),
        "NO" to listOf("NO", "NORWAY", "NORWEGIAN"),
        "DK" to listOf("DK", "DENMARK", "DANISH"),
        "FI" to listOf("FI", "FINLAND", "FINNISH"),
        "PL" to listOf("PL", "POLAND", "POLISH"),
        "RU" to listOf("RU", "RUSSIA", "RUSSIAN"),
        "TR" to listOf("TR", "TURKEY", "TURKISH"),
        "JP" to listOf("JP", "JAPAN", "JAPANESE"),
        "KR" to listOf("KR", "KOREA", "KOREAN"),
        "CN" to listOf("CN", "CHINA", "CHINESE"),
    )

    private val LANG_TO_TOKENS: Map<String, List<String>> = mapOf(
        "english" to listOf("EN", "ENG", "ENGLISH", "US", "UK", "CA", "AU"),
        "spanish" to listOf("ES", "ESP", "SPANISH", "ESPANOL", "LATINO"),
        "french" to listOf("FR", "FRA", "FRENCH", "FRANCAIS"),
        "german" to listOf("DE", "GER", "GERMAN", "DEUTSCH"),
        "italian" to listOf("IT", "ITA", "ITALIAN", "ITALIANO"),
        "portuguese" to listOf("PT", "POR", "PORTUGUESE", "BR", "BRAZIL"),
        "dutch" to listOf("NL", "DUTCH", "NEDERLANDS"),
        "russian" to listOf("RU", "RUS", "RUSSIAN"),
        "arabic" to listOf("AR", "ARA", "ARABIC", "ARAB"),
        "turkish" to listOf("TR", "TUR", "TURKISH"),
        "hindi" to listOf("HI", "HIN", "HINDI", "INDIAN"),
        "japanese" to listOf("JA", "JPN", "JAPANESE"),
        "korean" to listOf("KO", "KOR", "KOREAN"),
        "chinese" to listOf("ZH", "CHI", "CHINESE", "MANDARIN"),
        "polish" to listOf("PL", "POL", "POLISH"),
        "swedish" to listOf("SV", "SWE", "SWEDISH"),
        "norwegian" to listOf("NO", "NOR", "NORWEGIAN"),
        "danish" to listOf("DA", "DAN", "DANISH"),
        "finnish" to listOf("FI", "FIN", "FINNISH"),
    )

    private val NEUTRAL_PRIORITY_BUMP = setOf(
        "ENTERTAINMENT", "NEWS", "SPORTS", "MOVIES", "KIDS", "DOCUMENTARY",
    )

    private val GROUP_SPLIT_RE = Regex("[\\s|/_\\-:]+")
    private val NON_UPPER_ALPHA = Regex("[^A-Z]")

    private fun tokenizeGroup(group: String): List<String> =
        group.uppercase(Locale.ROOT)
            .split(GROUP_SPLIT_RE)
            .map { it.replace(NON_UPPER_ALPHA, "") }
            .filter { it.isNotEmpty() }

    internal fun scoreGroupForUser(group: String, region: String, preferredLanguages: List<String>): Int {
        val tokens = tokenizeGroup(group)
        if (tokens.isEmpty()) return 0
        val head = tokens[0]
        val regionTokens = REGION_TO_TOKENS[region.uppercase(Locale.ROOT)].orEmpty()
        if (head in regionTokens) return 100
        if (regionTokens.any { it in tokens }) return 80
        for (i in preferredLanguages.indices) {
            val lang = preferredLanguages[i].lowercase(Locale.ROOT)
            val langTokens = LANG_TO_TOKENS[lang] ?: continue
            if (head in langTokens) return 60 - i * 5
            if (langTokens.any { it in tokens }) return 45 - i * 5
        }
        if (head in NEUTRAL_PRIORITY_BUMP) return 5
        return 0
    }

    private fun sortChannelsByGroupRelevance(
        channels: List<IptvChannel>,
        region: String,
        languages: List<String>,
    ): List<IptvChannel> {
        val ranks = HashMap<String, Int>()
        var rank = -1
        var last: RankedGroup? = null
        val byRelevance = groupRelevance()
        for (group in rankGroups(channels.mapTo(LinkedHashSet()) { it.group ?: "" }, region, languages, byRelevance)) {
            // Names the collator can't tell apart share a rank, so their channels stay mixed as the playlist has them.
            if (last == null || byRelevance.compare(last, group) != 0) rank++
            ranks[group.name] = rank
            last = group
        }
        val byRank = List(rank + 1) { ArrayList<IptvChannel>() }
        for (ch in channels) byRank[ranks.getValue(ch.group ?: "")].add(ch)
        return byRank.flatten()
    }

    private class RankedGroup(val name: String, val score: Int)

    private fun groupRelevance(): Comparator<RankedGroup> {
        val collator = Collator.getInstance(Locale.ROOT)
        return Comparator { a, b -> if (a.score != b.score) b.score.compareTo(a.score) else collator.compare(a.name, b.name) }
    }

    private fun rankGroups(
        groups: Collection<String>, region: String, languages: List<String>, order: Comparator<RankedGroup>,
    ): List<RankedGroup> =
        groups.map { RankedGroup(it, if (it.isEmpty()) -1 else scoreGroupForUser(it, region, languages)) }.sortedWith(order)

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
        val sorted = rankGroups(liveGroups, region, languages, groupRelevance()).map { it.name }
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

    /** use-channel-filter.ts with rtl.ts arabicAwareMatch */
    fun search(channels: List<IptvChannel>, query: String): List<IptvChannel> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return channels
        return channels.filter { ch ->
            Rtl.arabicAwareMatch("${ch.name} ${ch.group ?: ""}", q)
        }
    }

    /** top-networks.ts: rowsForRegion, filterChannelsByRegion and resolveNetworks */
    fun topNetworks(channels: List<IptvChannel>, region: String): List<NetworkRail> =
        TopNetworks.topNetworks(channels, region)

    /** top-networks.ts promoteTopChannelsToFront */
    fun promoteTopNetworks(channels: List<IptvChannel>, region: String): List<IptvChannel> =
        TopNetworks.promoteTopNetworks(channels, region)

    /** country-detect.ts */
    fun countryOfGroup(group: String?): Country? = CountryDetect.countryOfGroup(group)
    fun countryOf(channel: IptvChannel): Country? = CountryDetect.countryOf(channel)
    fun stripCountryPrefix(group: String): String = CountryDetect.stripCountryPrefix(group)
    fun byCountry(channels: List<IptvChannel>): Pair<Map<String, List<IptvChannel>>, List<CountryCount>> =
        CountryDetect.byCountry(channels)
    fun flagUrl(code: String): String? = CountryDetect.flagUrl(code)

    /** channel-headers.ts */
    fun headers(channel: IptvChannel): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val ua = channel.attrs["vlcopt-user-agent"]?.takeIf { it.isNotEmpty() }
            ?: channel.attrs["http-user-agent"]?.takeIf { it.isNotEmpty() }
        val ref = channel.attrs["vlcopt-referrer"]?.takeIf { it.isNotEmpty() }
            ?: channel.attrs["http-referrer"]?.takeIf { it.isNotEmpty() }
        val cookie = channel.attrs["vlcopt-cookie"]?.takeIf { it.isNotEmpty() }
        if (ua != null) out["User-Agent"] = ua
        if (ref != null) out["Referer"] = ref
        if (cookie != null) out["Cookie"] = cookie
        return out
    }

    // ---- catchup.ts ----

    private val XTREAM_LIVE_RX = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\\d+)\\.(\\w+)(?:\\?|$)", RegexOption.IGNORE_CASE)
    private val FLUSSONIC_PATH_RX = Regex("^(.*)/([^/]+)\\.(m3u8|ts|mpd)$", RegexOption.IGNORE_CASE)
    private val HTTP_SCHEME_RX = Regex("^https?://", RegexOption.IGNORE_CASE)
    // Android's regex engine, unlike the desktop JVM's, wants every closing brace escaped.
    private val TPL_FMT_DOLLAR_RX = Regex("\\$\\{(start|utc):([^}]+)\\}", RegexOption.IGNORE_CASE)
    private val TPL_FMT_BRACE_RX = Regex("\\{(?:utc|start):([^}]+)\\}", RegexOption.IGNORE_CASE)
    private val TPL_VAR_DOLLAR_RX = Regex("\\$\\{(\\w[\\w-]*)\\}", RegexOption.IGNORE_CASE)
    private val TPL_VAR_BRACE_RX = Regex("\\{(\\w[\\w-]*)\\}", RegexOption.IGNORE_CASE)
    private val LEADING_QUERY_SEP = Regex("^[?&]")
    private val TRAILING_SLASHES = Regex("/+$")

    private fun nonEmptyAttr(ch: IptvChannel, key: String): String? =
        ch.attrs[key]?.takeIf { it.isNotEmpty() }

    private fun detectCatchupType(ch: IptvChannel): String? {
        val raw = (nonEmptyAttr(ch, "catchup") ?: nonEmptyAttr(ch, "catchup-type") ?: "")
            .lowercase(Locale.ROOT).trim()
        return when {
            raw == "flussonic" || raw == "fs" -> "flussonic"
            raw == "xc" || raw == "xtream" -> "xtream"
            raw == "append" -> "append"
            raw == "shift" || raw == "timeshift" -> "shift"
            raw == "default" || !ch.catchupSource.isNullOrEmpty() -> "default"
            XTREAM_LIVE_RX.containsMatchIn(ch.url) -> "xtream"
            else -> null
        }
    }

    /** catchup.ts */
    fun hasCatchup(channel: IptvChannel): Boolean = detectCatchupType(channel) != null

    private fun strftimeUtc(fmt: String, epochSec: Long): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochSec * 1000L
        }
        val y = cal.get(Calendar.YEAR).toString()
        val mo = (cal.get(Calendar.MONTH) + 1).toString().padStart(2, '0')
        val d = cal.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
        val h = cal.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val mi = cal.get(Calendar.MINUTE).toString().padStart(2, '0')
        val s = cal.get(Calendar.SECOND).toString().padStart(2, '0')
        return fmt
            .replace("Y", y)
            .replace("m", mo)
            .replace("d", d)
            .replace("H", h)
            .replace("M", mi)
            .replace("S", s)
    }

    private fun fillCatchupTemplate(
        tpl: String,
        start: Long,
        end: Long,
        now: Long,
        duration: Long,
    ): String {
        val offset = maxOf(0L, now - start)
        var out = TPL_FMT_DOLLAR_RX.replace(tpl) { strftimeUtc(it.groupValues[2], start) }
        out = TPL_FMT_BRACE_RX.replace(out) { strftimeUtc(it.groupValues[1], start) }
        val vars = mapOf(
            "start" to start.toString(),
            "utc" to start.toString(),
            "timestamp" to start.toString(),
            "end" to end.toString(),
            "utcend" to end.toString(),
            "now" to now.toString(),
            "lutc" to now.toString(),
            "timenow" to now.toString(),
            "duration" to duration.toString(),
            "dur" to duration.toString(),
            "offset" to offset.toString(),
            "duration-minutes" to ceil(duration / 60.0).toLong().toString(),
        )
        out = TPL_VAR_DOLLAR_RX.replace(out) { vars[it.groupValues[1].lowercase(Locale.ROOT)] ?: it.value }
        out = TPL_VAR_BRACE_RX.replace(out) { vars[it.groupValues[1].lowercase(Locale.ROOT)] ?: it.value }
        return out
    }

    private fun flussonicUrl(base: String, start: Long, duration: Long): String {
        val q = base.indexOf('?')
        val path = if (q >= 0) base.substring(0, q) else base
        val query = if (q >= 0) base.substring(q) else ""
        val m = FLUSSONIC_PATH_RX.matchEntire(path)
        if (m != null) {
            val dir = m.groupValues[1]
            val file = m.groupValues[2]
            val ext = m.groupValues[3]
            val stem = if (file == "mpegts" || file == "mono") "index" else file
            return "$dir/$stem-$start-$duration.$ext$query"
        }
        val trimmed = path.replace(TRAILING_SLASHES, "")
        return "$trimmed/archive-$start-$duration.ts$query"
    }

    /** catchup.ts */
    fun catchupUrl(channel: IptvChannel, startMs: Long, endMs: Long): String? =
        catchupUrl(channel, startMs, endMs, System.currentTimeMillis())

    internal fun catchupUrl(channel: IptvChannel, startMs: Long, endMs: Long, nowMs: Long): String? {
        val type = detectCatchupType(channel) ?: return null
        val start = Math.floorDiv(startMs, 1000L)
        val end = Math.floorDiv(endMs, 1000L)
        val now = Math.floorDiv(nowMs, 1000L)
        val duration = maxOf(60L, end - start)

        if (type == "flussonic") return flussonicUrl(channel.url, start, duration)

        if (type == "xtream") {
            val m = XTREAM_LIVE_RX.find(channel.url) ?: return null
            val host = m.groupValues[1]
            val user = m.groupValues[2]
            val pass = m.groupValues[3]
            val id = m.groupValues[4]
            val mins = ceil(duration / 60.0).toLong()
            val stamp = strftimeUtc("Y-m-d:H-M", start)
            return "$host/timeshift/$user/$pass/$mins/$stamp/$id.ts"
        }

        val src = channel.catchupSource
        if (!src.isNullOrEmpty()) {
            if (HTTP_SCHEME_RX.containsMatchIn(src)) {
                return fillCatchupTemplate(src, start, end, now, duration)
            }
            val sep = if (channel.url.contains('?')) "&" else "?"
            val prefix = if (src.startsWith("?") || src.startsWith("&")) "" else sep
            return channel.url + prefix + fillCatchupTemplate(src.replace(LEADING_QUERY_SEP, ""), start, end, now, duration)
        }

        val sep = if (channel.url.contains('?')) "&" else "?"
        return "${channel.url}${sep}utc=$start&lutc=$now"
    }

    // ---- channel-title.ts & channel-hydration.ts ----

    private val TITLE_COUNTRY_PREFIXES = listOf(
        "US", "USA", "UK", "GB", "CA", "AU", "NZ", "IE", "FR", "DE", "IT", "ES", "PT",
        "BR", "MX", "NL", "SE", "NO", "DK", "FI", "PL", "RU", "TR", "JP", "KR", "CN",
        "IN", "AR", "EN", "AM", "EU", "LATAM", "LATINO",
    ).map { Regex("^$it\\s*[:\\-|]\\s*", RegexOption.IGNORE_CASE) }

    private val TITLE_QUALITY_RES = listOf(
        "HD", "FHD", "UHD", "4K", "SD", "HEVC", "265", "264", "1080", "720",
    ).map { Regex("\\b$it\\b", RegexOption.IGNORE_CASE) }

    private val TITLE_NOISE_WORDS = setOf(
        "TV", "NETWORK", "CHANNEL", "STREAM", "LIVE", "PPV", "VIP", "BACKUP",
        "PRIMARY", "MAIN", "ALT", "GOLD", "PLUS", "PREMIUM", "FREE",
    )

    private val SKIP_HYDRATION_TOKENS = listOf(
        "NEWS", "SPORT", "SPORTS", "WEATHER", "RADIO", "MUSIC", "EVENT", "EVENTS", "MATCH", "GAME", "LIVE",
    )

    private val SEASON_EP_RE = Regex("\\bS\\d{1,3}E\\d{1,3}\\b", RegexOption.IGNORE_CASE)
    private val SEASON_ONLY_RE = Regex("\\bS\\d{1,3}\\b", RegexOption.IGNORE_CASE)
    private val RES_P_RE = Regex("\\b(\\d{2,4}p)\\b", RegexOption.IGNORE_CASE)
    private val ALL_DAY_TITLE_RE = Regex("\\b24/7\\b", RegexOption.IGNORE_CASE)
    private val JUNK_CHARS_RE = Regex("[#*_~`<>]+")
    private val YEAR_RE = Regex("\\b(19\\d{2}|20\\d{2})\\b")
    private val PAREN_YEAR_RE = Regex("\\(\\s*(?:19\\d{2}|20\\d{2})\\s*\\)")
    private val WS_RE = Regex("\\s+")

    /** channel-title.ts: the film or show a channel name carries, for artwork lookups */
    fun titleFromName(name: String): Pair<String, Int?>? {
        val raw = name.trim()
        val year = YEAR_RE.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1900..2099 }
        var working = raw
        val lastPipe = working.lastIndexOf('|')
        if (lastPipe > 0 && lastPipe < working.length - 1) {
            working = working.substring(lastPipe + 1).trim()
        }
        val lastDash = working.lastIndexOf(" - ")
        if (lastDash > 0 && lastDash < working.length - 3) {
            val after = working.substring(lastDash + 3).trim()
            if (after.length >= 3) working = after
        }
        working = working.replace(SEASON_EP_RE, "").trim()
        working = working.replace(SEASON_ONLY_RE, "").trim()
        working = working.replace(RES_P_RE, "").trim()
        working = working.replace(ALL_DAY_TITLE_RE, "").trim()
        if (year != null) {
            working = working.replace(PAREN_YEAR_RE, " ").replace(YEAR_RE, " ").trim()
        }
        for (q in TITLE_QUALITY_RES) working = working.replace(q, "").trim()
        for (prefix in TITLE_COUNTRY_PREFIXES) working = working.replace(prefix, "").trim()
        working = working.replace(JUNK_CHARS_RE, " ").trim()
        working = working.replace(WS_RE, " ").trim()
        val meaningful = working.lowercase(Locale.ROOT)
            .split(WS_RE)
            .filter { it.isNotEmpty() && it.uppercase(Locale.ROOT) !in TITLE_NOISE_WORDS }
        val cleaned = meaningful.joinToString(" ").trim()
        if (cleaned.length < 3) return null
        val upper = raw.uppercase(Locale.ROOT)
        for (skip in SKIP_HYDRATION_TOKENS) {
            if (upper.contains(skip)) return null
        }
        return cleaned to year
    }

    private val NON_HYDRATABLE_RES = listOf(
        Regex("\\bNEWS\\b"),
        Regex("\\bSPORTS?\\b"),
        Regex("\\bTALK\\b"),
        Regex("\\bRADIO\\b"),
        Regex("\\bMUSIC\\b"),
        Regex("\\bEVENTS?\\b"),
        Regex("\\bWEATHER\\b"),
        Regex("\\bDEPORTES?\\b"),
    )

    /** channel-hydration.ts isHydratableChannel */
    fun canHydrate(channel: IptvChannel): Boolean {
        val hay = "${(channel.group ?: "").uppercase(Locale.ROOT)} ${channel.name.uppercase(Locale.ROOT)}"
        return NON_HYDRATABLE_RES.none { it.containsMatchIn(hay) }
    }

    // ---- url-credentials.ts ----

    private val SECRET_PARAMS = setOf(
        "user", "username", "pass", "password", "passwd", "pwd",
        "token", "access_token", "auth_token", "key", "apikey", "api_key",
    )

    private val AUTHORITY_RE = Regex("^([a-z][a-z0-9+.-]*://)([^/?#]*)", RegexOption.IGNORE_CASE)
    private val EMBEDDED_URL_RE = Regex("https?://[^\\s\"'<>()]+", RegexOption.IGNORE_CASE)

    private fun secretPart(value: String): Boolean = value.isNotEmpty() && value != URL_SECRET_PLACEHOLDER
    private fun mask(value: String): String = if (secretPart(value)) URL_SECRET_PLACEHOLDER else value

    private fun paramName(raw: String): String = try {
        URLDecoder.decode(raw, "UTF-8").lowercase(Locale.ROOT)
    } catch (_: Throwable) {
        raw.lowercase(Locale.ROOT)
    }

    private fun redactAuthority(head: String): String {
        val m = AUTHORITY_RE.find(head) ?: return head
        val scheme = m.groupValues[1]
        val authority = m.groupValues[2]
        val at = authority.lastIndexOf('@')
        if (at < 0) return head
        val userinfo = authority.substring(0, at)
        val colon = userinfo.indexOf(':')
        val masked = if (colon < 0) {
            mask(userinfo)
        } else {
            "${mask(userinfo.substring(0, colon))}:${mask(userinfo.substring(colon + 1))}"
        }
        return "$scheme$masked${authority.substring(at)}${head.substring(m.value.length)}"
    }

    private fun redactQuery(query: String): String =
        query.split('&').joinToString("&") { pair ->
            val eq = pair.indexOf('=')
            if (eq < 0) return@joinToString pair
            val value = pair.substring(eq + 1)
            if (paramName(pair.substring(0, eq)) !in SECRET_PARAMS || !secretPart(value)) {
                pair
            } else {
                "${pair.substring(0, eq + 1)}$URL_SECRET_PLACEHOLDER"
            }
        }

    internal fun redactUrl(url: String): String {
        val hash = url.indexOf('#')
        val beforeHash = if (hash < 0) url else url.substring(0, hash)
        val fragment = if (hash < 0) "" else url.substring(hash)
        val question = beforeHash.indexOf('?')
        val head = if (question < 0) beforeHash else beforeHash.substring(0, question)
        val query = if (question < 0) null else beforeHash.substring(question + 1)
        val redactedQuery = if (query == null) "" else "?${redactQuery(query)}"
        return "${redactAuthority(head)}$redactedQuery$fragment"
    }

    internal fun hasUrlSecrets(url: String): Boolean = redactUrl(url) != url

    /** url-credentials.ts redactUrl: for anything shown or logged */
    fun redact(text: String): String {
        if (text.isEmpty()) return text
        if (AUTHORITY_RE.containsMatchIn(text) && !text.any { it.isWhitespace() }) {
            return redactUrl(text)
        }
        return EMBEDDED_URL_RE.replace(text) { redactUrl(it.value) }
    }
}
