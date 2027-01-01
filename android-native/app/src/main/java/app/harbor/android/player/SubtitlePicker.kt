package app.harbor.android.player

import app.harbor.android.data.LanguageCodes
import app.harbor.android.data.Subtitle

/**
 * Which found subtitles the menu lists, as Harbor PC does it (subtitles/fetch-into-player.ts,
 * search.ts, release-match.ts):
 *
 * - subtitles made for another episode, another kind of release (a DVD or cam rip under a Blu-ray
 *   remux, say) or another cut are left out, since their timing won't fit;
 * - your languages come first, then the closest matches to the playing file;
 * - each language lists up to [PER_LANGUAGE], taken in turns from each source so one big addon
 *   can't fill the list, and the sites searched on demand (SubDL, Subsource) give one each at first;
 * - "Find more subtitles" adds the next [MORE] of what was left out by the limits.
 */
internal object SubtitlePicker {
    const val PER_LANGUAGE = 15
    const val MORE = 15
    private const val ON_DEMAND_EAGER = 1
    private val onDemand = setOf("subdl", "subsource", "podnapisi", "gestdown")

    data class Tags(
        val source: String?,
        val editions: Set<String>,
        val season: Int?,
        val episode: Int?,
        val episodeEnd: Int?,
        val group: String? = null,
        val resolution: String? = null,
        val hdr: Set<String> = emptySet(),
        val proper: Boolean = false,
        val repack: Boolean = false,
    )

    /** How well a subtitle fits the playing file (release-match.ts releaseAffinity). */
    enum class Confidence(val rank: Int) { Incompatible(0), Low(1), Medium(2), High(3) }
    data class Match(val confidence: Confidence, val score: Int, val sourceRank: Int) {
        /** PC's compatibility percent (releaseCompatibilityPercent), shown beside each subtitle. */
        val percent: Int get() {
            val evidence = maxOf(0, score).toDouble()
            fun band(base: Double, span: Double, cap: Double, lo: Int, hi: Int) =
                Math.round(base + minOf(evidence, cap) / cap * span).toInt().coerceIn(lo, hi)
            return when (confidence) {
                Confidence.High -> band(75.0, 24.0, 240.0, 75, 99)
                Confidence.Medium -> band(50.0, 24.0, 120.0, 50, 74)
                Confidence.Low -> band(20.0, 29.0, 100.0, 20, 49)
                Confidence.Incompatible -> band(0.0, 19.0, 100.0, 0, 19)
            }
        }
    }

    private val knownGroupNames = arrayOf(
        "EVO", "RARBG", "YTS", "YIFY", "FGT", "PSA", "TBS", "GALAXYRG", "GALAXYTV", "MEGUSTA", "ION10", "EZTV", "NTB", "FLUX",
        "TEPES", "KOGI", "SMURF", "RZEROX", "D3G", "TGX", "SPARKS", "AMIABLE", "GECKOS", "DRONES", "CMRG", "PAHE", "QXR", "TIGOLE",
        "JOY", "FRAMESTOR", "HDMANIACS", "WIKI", "DON", "EBP", "BLURANIUM", "3L", "BMF", "TRUFFLE", "SICFOI", "PMTP", "KINGS",
        "CAKES", "SUCCESSFULCRAB", "ELITE", "TOMMY", "MZABI", "PLAYWEB", "XEBEC", "SEV", "NOSIVID", "TVSMASH", "MINX", "EDITH", "TEAMHD",
    )
    private val knownGroupRank = HashMap<String, Int>(knownGroupNames.size * 2).apply {
        for (i in knownGroupNames.indices) put(knownGroupNames[i], i)
    }
    private val minKnownGroupLen = knownGroupNames.minOf { it.length }
    private val maxKnownGroupLen = knownGroupNames.maxOf { it.length }
    private val notGroups = setOf(
        "MKV", "MP4", "AVI", "SRT", "ASS", "SSA", "VTT", "1080P", "720P", "2160P",
        "X264", "X265", "H264", "H265", "HEVC", "AAC", "DTS", "DDP5", "WEB",
    )
    private val hdrPatterns = listOf(
        "dv" to Regex("""\b(dv|dovi|dolby[. _-]?vision)\b""", RegexOption.IGNORE_CASE),
        "hdr10plus" to Regex("""\b(hdr10\+|hdr10plus)""", RegexOption.IGNORE_CASE),
        "hdr" to Regex("""\bhdr(?!10)\b""", RegexOption.IGNORE_CASE),
        "hlg" to Regex("""\bhlg\b""", RegexOption.IGNORE_CASE),
    )
    private val anyHdr = Regex(
        """\b(?:(?:dv|dovi|dolby[. _-]?vision|hdr(?!10)|hlg)\b|hdr10\+|hdr10plus)""",
        RegexOption.IGNORE_CASE,
    ).toPattern()
    private val trailingGroup = Regex("""[-.]([A-Za-z0-9]{3,20})(?:\.[a-z0-9]{2,4})?\s*$""").toPattern()
    private val resolutionOrFourK = Regex(
        """\b(?:(2160p|1080p|720p|576p|480p)|(4k|uhd))\b""",
        RegexOption.IGNORE_CASE,
    ).toPattern()
    private val properOrRepack = Regex("""\b(?:(proper)|(repack))\b""", RegexOption.IGNORE_CASE).toPattern()

    // Scans maximal [A-Z0-9]+ tokens in one pass and keeps the lowest index in knownGroupNames.
    private fun group(text: String): String? {
        val upper = text.uppercase()
        var best = Int.MAX_VALUE
        var i = 0
        val n = upper.length
        while (i < n) {
            val c = upper[i]
            if (c in 'A'..'Z' || c in '0'..'9') {
                val start = i
                i++
                while (i < n) {
                    val ch = upper[i]
                    if (ch in 'A'..'Z' || ch in '0'..'9') i++ else break
                }
                val len = i - start
                if (len in minKnownGroupLen..maxKnownGroupLen) {
                    val rank = knownGroupRank[upper.substring(start, i)]
                    if (rank != null && rank < best) {
                        best = rank
                        if (rank == 0) return knownGroupNames[0]
                    }
                }
            } else {
                i++
            }
        }
        if (best != Int.MAX_VALUE) return knownGroupNames[best]
        val m = trailingGroup.matcher(text)
        val trailing = if (m.find()) m.group(1)?.uppercase() else null
        return trailing?.takeUnless { it in notGroups }
    }

    private val sourceNames = arrayOf("remux", "bluray", "webrip", "webdl", "hdtv", "dvd", "cam")
    private val sourcePattern = Regex(
        """\b(?:(remux)|(blu-?ray|bd-?rip|br-?rip|bd(?:25|50)|bdmv)|(web-?rip)|(web-?dl|webdl|web|amzn|dsnp|hmax|atvp|nflx|pcok|itunes)|(hdtv|pdtv|dsr)|(dvd-?rip|dvd-?r|dvd5|dvd9|dvd-?scr)|(hd-?cam|hd-?ts|telesync|telecine|screener|camrip))\b""",
        RegexOption.IGNORE_CASE,
    ).toPattern()
    private val editionPatterns = listOf(
        "extended" to Regex("""\bextended\b""", RegexOption.IGNORE_CASE),
        "directors" to Regex("""\b(director'?s?[. _-]?cut|dc)\b""", RegexOption.IGNORE_CASE),
        "uncut" to Regex("""\buncut\b""", RegexOption.IGNORE_CASE),
        "unrated" to Regex("""\bunrated\b""", RegexOption.IGNORE_CASE),
        "theatrical" to Regex("""\btheatrical\b""", RegexOption.IGNORE_CASE),
        "imax" to Regex("""\bimax\b""", RegexOption.IGNORE_CASE),
        "criterion" to Regex("""\bcriterion\b""", RegexOption.IGNORE_CASE),
        "finalcut" to Regex("""\bfinal[. _-]?cut\b""", RegexOption.IGNORE_CASE),
    )
    private val anyEdition = Regex(
        """\b(?:extended|director'?s?[. _-]?cut|dc|uncut|unrated|theatrical|imax|criterion|final[. _-]?cut)\b""",
        RegexOption.IGNORE_CASE,
    ).toPattern()
    /** How well one kind of release's timing fits another (release-match.ts COMPAT). */
    private val compat = mapOf(
        "remux" to mapOf("bluray" to 0.85, "webdl" to 0.25),
        "bluray" to mapOf("remux" to 0.85, "webdl" to 0.25),
        "webdl" to mapOf("webrip" to 0.75, "bluray" to 0.25, "remux" to 0.25),
        "webrip" to mapOf("webdl" to 0.75),
    )
    private val episodeStandard = Regex("""(?:^|[^a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,3})(?:(?:[ ._-]*-?[ ._-]*e?)(\d{1,3}))?(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE).toPattern()
    private val episodeAlternate = Regex("""(?:^|[^a-z0-9])(\d{1,2})x(\d{1,3})(?:[ ._-]*-?[ ._-]*(\d{1,3}))?(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE).toPattern()

    private fun findSource(text: String): String? {
        var best = Int.MAX_VALUE
        val m = sourcePattern.matcher(text)
        while (m.find()) {
            for (i in 1..sourceNames.size) {
                if (m.start(i) >= 0) {
                    val rank = i - 1
                    if (rank < best) {
                        best = rank
                        if (best == 0) return sourceNames[0]
                    }
                    break
                }
            }
        }
        return if (best < sourceNames.size) sourceNames[best] else null
    }

    private fun findResolution(text: String): String? {
        var sawFourK = false
        val m = resolutionOrFourK.matcher(text)
        while (m.find()) {
            if (m.start(1) >= 0) return m.group(1).lowercase()
            sawFourK = true
        }
        return if (sawFourK) "2160p" else null
    }

    fun tags(text: String): Tags {
        val m = episodeStandard.matcher(text).takeIf { it.find() }
            ?: episodeAlternate.matcher(text).takeIf { it.find() }
        val season = m?.group(1)?.toIntOrNull()
        val episode = m?.group(2)?.toIntOrNull()
        val end = m?.group(3)?.toIntOrNull()
        val editions = if (!anyEdition.matcher(text).find()) emptySet<String>()
        else buildSet {
            for ((name, rx) in editionPatterns) if (rx.containsMatchIn(text)) add(name)
        }
        val hdr = if (!anyHdr.matcher(text).find()) emptySet<String>()
        else buildSet {
            for ((name, rx) in hdrPatterns) if (rx.containsMatchIn(text)) add(name)
        }
        var proper = false
        var repack = false
        val pm = properOrRepack.matcher(text)
        while (pm.find()) {
            if (pm.start(1) >= 0) proper = true else repack = true
            if (proper && repack) break
        }
        return Tags(
            source = findSource(text),
            editions = editions,
            season = season,
            episode = episode,
            episodeEnd = if (episode != null) maxOf(episode, end ?: episode) else null,
            group = group(text),
            resolution = findResolution(text),
            hdr = hdr,
            proper = proper,
            repack = repack,
        )
    }

    fun affinity(want: String?, got: String?): Double = when {
        want == null || got == null -> 0.0
        want == got -> 1.0
        else -> compat[want]?.get(got) ?: 0.0
    }

    private fun text(sub: Subtitle): String {
        val sb = StringBuilder()
        var first = true
        fun add(s: String?) {
            if (s != null) {
                if (!first) sb.append(' ')
                first = false
                sb.append(s)
            }
        }
        add(sub.release); add(sub.label); add(sub.id); add(sub.url)
        return sb.toString()
    }

    private fun sourceRank(want: String?, got: String?): Int {
        if (want == null || got == null) return 1
        val a = affinity(want, got)
        return if (a >= 1.0) 3 else if (a >= 0.75) 2 else 1
    }

    /** PC's releaseAffinity: a score from the release details both share, and how sure it is. */
    fun match(sub: Subtitle, video: Tags, season: Int? = null, episode: Int? = null): Match =
        match(sub, tags(text(sub)), video, season, episode)

    private fun match(sub: Subtitle, t: Tags, video: Tags, season: Int? = null, episode: Int? = null): Match {
        var score = 0
        var incompatible = false
        var episodeMatch = false
        var editionMatch = false
        val wantSeason = season ?: video.season
        val wantEpisode = episode ?: video.episode
        if (wantSeason != null && wantEpisode != null && t.season != null && t.episode != null) {
            val end = t.episodeEnd ?: t.episode
            if (t.season == wantSeason && wantEpisode >= t.episode && wantEpisode <= end) { score += 80; episodeMatch = true }
            else { score -= 300; incompatible = true }
        }
        val groupMatch = video.group != null && video.group == t.group
        if (groupMatch) score += 120
        if (video.source != null && t.source != null) {
            val aff = affinity(video.source, t.source)
            when {
                aff >= 1.0 -> score += 45
                aff >= 0.75 -> score += Math.round(45 * aff).toInt()
                else -> { score -= 30; incompatible = true }
            }
        } else if (video.source != null) score += 2
        if (video.resolution != null && t.resolution != null) score += if (video.resolution == t.resolution) 8 else -4
        if (video.hdr.isNotEmpty() && t.hdr.any { it in video.hdr }) score += 10
        val veHas = video.editions.any { it != "remastered" }
        val seHas = t.editions.any { it != "remastered" }
        when {
            veHas && seHas -> if (t.editions.any { it != "remastered" && it in video.editions }) { score += 25; editionMatch = true } else { score -= 25; incompatible = true }
            veHas -> score -= 10
            seHas -> score -= 15
        }
        if (video.proper && t.proper) score += 6 else if (video.proper != t.proper) score -= 3
        if (video.repack && t.repack) score += 4
        if (sub.hearingImpaired) score -= 25
        val rank = sourceRank(video.source, t.source)
        val confidence = when {
            incompatible -> Confidence.Incompatible
            groupMatch || (rank == 3 && (episodeMatch || editionMatch)) -> Confidence.High
            rank >= 2 -> Confidence.Medium
            else -> Confidence.Low
        }
        return Match(confidence, score, rank)
    }

    /** The percent shown beside a subtitle for the playing file. */
    fun percent(sub: Subtitle, video: String, season: Int?, episode: Int?): Int = match(sub, tags(video), season, episode).percent

    /** PC's "incompatible": another episode, a kind of release whose timing doesn't fit, or another cut. */
    fun incompatible(sub: Subtitle, video: Tags, season: Int?, episode: Int?): Boolean =
        incompatible(tags(text(sub)), video, season, episode)

    private fun incompatible(t: Tags, video: Tags, season: Int?, episode: Int?): Boolean {
        val wantSeason = season ?: video.season
        val wantEpisode = episode ?: video.episode
        if (wantSeason != null && wantEpisode != null && t.season != null && t.episode != null) {
            val end = t.episodeEnd ?: t.episode
            if (t.season != wantSeason || wantEpisode < t.episode || wantEpisode > end) return true
        }
        if (video.source != null && t.source != null && affinity(video.source, t.source) < 0.75) return true
        if (video.editions.isNotEmpty() && t.editions.isNotEmpty() && t.editions.none { it in video.editions }) return true
        return false
    }

    private fun langKey(lang: String) = LanguageCodes.code(lang).substringBefore('-').ifEmpty { "und" }

    private fun langKey(lang: String, cache: HashMap<String, String>): String =
        cache.getOrPut(lang) { langKey(lang) }

    /** First occurrence of each language key wins, matching indexOf on langs. */
    private fun langRanks(langs: List<String>, cache: HashMap<String, String>): Map<String, Int> {
        if (langs.isEmpty()) return emptyMap()
        val ranks = HashMap<String, Int>(langs.size * 2)
        for (i in langs.indices) {
            ranks.putIfAbsent(langKey(langs[i], cache), langs.size - i)
        }
        return ranks
    }

    private fun sourceKey(sub: Subtitle) = (sub.from ?: "").lowercase()

    private fun isOnDemand(sub: Subtitle) = sourceKey(sub) in onDemand

    private class Ranked(
        val sub: Subtitle,
        val langScore: Int,
        val confidenceRank: Int,
        val sourceRank: Int,
        val score: Int,
        val downloads: Int,
        val index: Int,
    )

    private val rankedComparator = Comparator<Ranked> { a, b ->
        var c = b.langScore.compareTo(a.langScore)
        if (c != 0) return@Comparator c
        c = b.confidenceRank.compareTo(a.confidenceRank)
        if (c != 0) return@Comparator c
        c = b.sourceRank.compareTo(a.sourceRank)
        if (c != 0) return@Comparator c
        c = b.score.compareTo(a.score)
        if (c != 0) return@Comparator c
        c = b.downloads.compareTo(a.downloads)
        if (c != 0) return@Comparator c
        a.index.compareTo(b.index)
    }

    private fun sortRanked(entries: Array<Ranked>): List<Subtitle> {
        if (entries.isEmpty()) return emptyList()
        java.util.Arrays.sort(entries, rankedComparator)
        val out = ArrayList<Subtitle>(entries.size)
        for (entry in entries) out.add(entry.sub)
        return out
    }

    /**
     * The order everything is considered in: your languages first, then (within a language) the
     * closest match to the playing file, keeping each source's own order otherwise.
     */
    fun order(all: List<Subtitle>, langs: List<String>, video: String): List<Subtitle> =
        order(all, langs, tags(video))

    fun order(all: List<Subtitle>, langs: List<String>, video: Tags): List<Subtitle> {
        if (all.isEmpty()) return emptyList()
        val langKeys = HashMap<String, String>()
        val ranks = langRanks(langs, langKeys)
        // PC's compareSubtitleMatch: how sure, then the kind of release, then the score, then downloads.
        val matches = HashMap<String, Match>(all.size * 2)
        for (sub in all) {
            matches[sub.url] = match(sub, tags(text(sub)), video)
        }
        val entries = Array(all.size) { i ->
            val sub = all[i]
            val m = matches.getValue(sub.url)
            Ranked(sub, ranks[langKey(sub.lang, langKeys)] ?: 0, m.confidence.rank, m.sourceRank, m.score, sub.downloads, i)
        }
        return sortRanked(entries)
    }

    /** Round-robin across sources: each source's best, then each one's second, until [limit]. */
    private fun spread(list: List<Subtitle>, limit: Int): List<Subtitle> {
        if (limit <= 0) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<Subtitle>>()
        list.forEach { buckets.getOrPut(sourceKey(it)) { mutableListOf() }.add(it) }
        val out = mutableListOf<Subtitle>()
        var depth = 0
        while (out.size < limit) {
            var progressed = false
            for (bucket in buckets.values) {
                val item = bucket.getOrNull(depth) ?: continue
                progressed = true
                out += item
                if (out.size >= limit) break
            }
            if (!progressed) break
            depth++
        }
        return out
    }

    private fun usableInternal(
        all: List<Subtitle>,
        langs: List<String>,
        video: Tags,
        season: Int?,
        episode: Int?,
        langKeys: HashMap<String, String>,
        excludeUrls: Set<String>? = null,
    ): List<Subtitle> {
        if (all.isEmpty()) return emptyList()
        val ranks = langRanks(langs, langKeys)
        val seen = HashSet<String>(all.size * 2)
        val kept = ArrayList<Ranked>(all.size)
        for (sub in all) {
            if (excludeUrls != null && sub.url in excludeUrls) continue
            if (!seen.add(sub.url)) continue
            val t = tags(text(sub))
            if (incompatible(t, video, season, episode)) continue
            val m = match(sub, t, video)
            kept.add(Ranked(sub, ranks[langKey(sub.lang, langKeys)] ?: 0, m.confidence.rank, m.sourceRank, m.score, sub.downloads, kept.size))
        }
        return sortRanked(kept.toTypedArray())
    }

    /** What can be listed at all: not for another episode, release kind or cut. */
    fun usable(all: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> =
        usable(all, langs, tags(video), season, episode)

    fun usable(all: List<Subtitle>, langs: List<String>, video: Tags, season: Int?, episode: Int?): List<Subtitle> =
        usableInternal(all, langs, video, season, episode, HashMap())

    /** The first list: up to [PER_LANGUAGE] per language, spread across sources. */
    fun pick(all: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> =
        pick(all, langs, tags(video), season, episode)

    fun pick(all: List<Subtitle>, langs: List<String>, video: Tags, season: Int?, episode: Int?): List<Subtitle> {
        val langKeys = HashMap<String, String>()
        val pool = usableInternal(all, langs, video, season, episode, langKeys)
        val eagerCounts = HashMap<String, Int>()
        val byLanguage = LinkedHashMap<String, MutableList<Subtitle>>()
        for (sub in pool) {
            val lk = langKey(sub.lang, langKeys)
            if (isOnDemand(sub)) {
                val key = sourceKey(sub) + ":" + lk
                val n = eagerCounts.getOrDefault(key, 0)
                if (n >= ON_DEMAND_EAGER) continue
                eagerCounts[key] = n + 1
            }
            byLanguage.getOrPut(lk) { mutableListOf() }.add(sub)
        }
        val picked = HashSet<Subtitle>()
        for (bucket in byLanguage.values) picked.addAll(spread(bucket, PER_LANGUAGE))
        // Keep the considered order (your languages and best matches first).
        return pool.filter { it in picked }
    }

    /** "Find more subtitles": the next [MORE] not listed yet, spread across sources. */
    fun more(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> =
        more(all, shown, langs, tags(video), season, episode)

    fun more(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: Tags, season: Int?, episode: Int?): List<Subtitle> {
        val listed = shown.mapTo(HashSet(shown.size * 2)) { it.url }
        return spread(usableInternal(all, langs, video, season, episode, HashMap(), excludeUrls = listed), MORE)
    }

    /** How many more "Find more subtitles" could add. */
    fun remaining(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): Int =
        remaining(all, shown, langs, tags(video), season, episode)

    fun remaining(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: Tags, season: Int?, episode: Int?): Int {
        val listed = shown.mapTo(HashSet(shown.size * 2)) { it.url }
        val seen = HashSet<String>(all.size * 2)
        var count = 0
        for (sub in all) {
            if (sub.url in listed || !seen.add(sub.url)) continue
            if (!incompatible(tags(text(sub)), video, season, episode)) count++
        }
        return count
    }
}
