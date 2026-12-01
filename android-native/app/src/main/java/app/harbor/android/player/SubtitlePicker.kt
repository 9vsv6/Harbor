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

    private val knownGroups = listOf(
        "EVO", "RARBG", "YTS", "YIFY", "FGT", "PSA", "TBS", "GALAXYRG", "GALAXYTV", "MEGUSTA", "ION10", "EZTV", "NTB", "FLUX",
        "TEPES", "KOGI", "SMURF", "RZEROX", "D3G", "TGX", "SPARKS", "AMIABLE", "GECKOS", "DRONES", "CMRG", "PAHE", "QXR", "TIGOLE",
        "JOY", "FRAMESTOR", "HDMANIACS", "WIKI", "DON", "EBP", "BLURANIUM", "3L", "BMF", "TRUFFLE", "SICFOI", "PMTP", "KINGS",
        "CAKES", "SUCCESSFULCRAB", "ELITE", "TOMMY", "MZABI", "PLAYWEB", "XEBEC", "SEV", "NOSIVID", "TVSMASH", "MINX", "EDITH", "TEAMHD",
    ).map { it to Regex("(^|[^A-Z0-9])$it([^A-Z0-9]|$)") }
    private val notGroups = Regex("^(MKV|MP4|AVI|SRT|ASS|SSA|VTT|1080P|720P|2160P|X264|X265|H264|H265|HEVC|AAC|DTS|DDP5|WEB)$")
    private val hdrPatterns = listOf(
        "dv" to Regex("""\b(dv|dovi|dolby[. _-]?vision)\b""", RegexOption.IGNORE_CASE),
        "hdr10plus" to Regex("""\b(hdr10\+|hdr10plus)""", RegexOption.IGNORE_CASE),
        "hdr" to Regex("""\bhdr(?!10)\b""", RegexOption.IGNORE_CASE),
        "hlg" to Regex("""\bhlg\b""", RegexOption.IGNORE_CASE),
    )
    private val trailingGroup = Regex("""[-.]([A-Za-z0-9]{3,20})(?:\.[a-z0-9]{2,4})?\s*$""")
    private val resolutionPattern = Regex("""\b(2160p|1080p|720p|576p|480p)\b""", RegexOption.IGNORE_CASE)
    private val fourK = Regex("""\b(4k|uhd)\b""", RegexOption.IGNORE_CASE)
    private val properPattern = Regex("""\bproper\b""", RegexOption.IGNORE_CASE)
    private val repackPattern = Regex("""\brepack\b""", RegexOption.IGNORE_CASE)

    private fun group(text: String): String? {
        val upper = text.uppercase()
        knownGroups.firstOrNull { it.second.containsMatchIn(upper) }?.let { return it.first }
        val trailing = trailingGroup.find(text)?.groupValues?.get(1)?.uppercase()
        return trailing?.takeUnless { notGroups.matches(it) }
    }

    private val sourcePatterns = listOf(
        "remux" to Regex("""\bremux\b""", RegexOption.IGNORE_CASE),
        "bluray" to Regex("""\b(blu-?ray|bd-?rip|br-?rip|bd(?:25|50)|bdmv)\b""", RegexOption.IGNORE_CASE),
        "webrip" to Regex("""\bweb-?rip\b""", RegexOption.IGNORE_CASE),
        "webdl" to Regex("""\b(web-?dl|webdl|web|amzn|dsnp|hmax|atvp|nflx|pcok|itunes)\b""", RegexOption.IGNORE_CASE),
        "hdtv" to Regex("""\b(hdtv|pdtv|dsr)\b""", RegexOption.IGNORE_CASE),
        "dvd" to Regex("""\b(dvd-?rip|dvd-?r|dvd5|dvd9|dvd-?scr)\b""", RegexOption.IGNORE_CASE),
        "cam" to Regex("""\b(hd-?cam|hd-?ts|telesync|telecine|screener|camrip)\b""", RegexOption.IGNORE_CASE),
    )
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
    /** How well one kind of release's timing fits another (release-match.ts COMPAT). */
    private val compat = mapOf(
        "remux" to mapOf("bluray" to 0.85, "webdl" to 0.25),
        "bluray" to mapOf("remux" to 0.85, "webdl" to 0.25),
        "webdl" to mapOf("webrip" to 0.75, "bluray" to 0.25, "remux" to 0.25),
        "webrip" to mapOf("webdl" to 0.75),
    )
    private val episodeStandard = Regex("""(?:^|[^a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,3})(?:(?:[ ._-]*-?[ ._-]*e?)(\d{1,3}))?(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE)
    private val episodeAlternate = Regex("""(?:^|[^a-z0-9])(\d{1,2})x(\d{1,3})(?:[ ._-]*-?[ ._-]*(\d{1,3}))?(?:[^a-z0-9]|$)""", RegexOption.IGNORE_CASE)

    fun tags(text: String): Tags {
        val m = episodeStandard.find(text) ?: episodeAlternate.find(text)
        val season = m?.groupValues?.get(1)?.toIntOrNull()
        val episode = m?.groupValues?.get(2)?.toIntOrNull()
        val end = m?.groupValues?.get(3)?.toIntOrNull()
        return Tags(
            source = sourcePatterns.firstOrNull { it.second.containsMatchIn(text) }?.first,
            editions = editionPatterns.filter { it.second.containsMatchIn(text) }.map { it.first }.toSet(),
            season = season,
            episode = episode,
            episodeEnd = if (episode != null) maxOf(episode, end ?: episode) else null,
            group = group(text),
            resolution = resolutionPattern.find(text)?.groupValues?.get(1)?.lowercase() ?: "2160p".takeIf { fourK.containsMatchIn(text) },
            hdr = hdrPatterns.filter { it.second.containsMatchIn(text) }.map { it.first }.toSet(),
            proper = properPattern.containsMatchIn(text),
            repack = repackPattern.containsMatchIn(text),
        )
    }

    fun affinity(want: String?, got: String?): Double = when {
        want == null || got == null -> 0.0
        want == got -> 1.0
        else -> compat[want]?.get(got) ?: 0.0
    }

    private fun text(sub: Subtitle) = listOfNotNull(sub.release, sub.label, sub.id, sub.url).joinToString(" ")

    private fun sourceRank(want: String?, got: String?): Int {
        if (want == null || got == null) return 1
        val a = affinity(want, got)
        return if (a >= 1.0) 3 else if (a >= 0.75) 2 else 1
    }

    /** PC's releaseAffinity: a score from the release details both share, and how sure it is. */
    fun match(sub: Subtitle, video: Tags, season: Int? = null, episode: Int? = null): Match {
        val t = tags(text(sub))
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
        if (video.hdr.isNotEmpty() && (t.hdr intersect video.hdr).isNotEmpty()) score += 10
        val ve = video.editions - "remastered"
        val se = t.editions - "remastered"
        when {
            ve.isNotEmpty() && se.isNotEmpty() -> if ((ve intersect se).isNotEmpty()) { score += 25; editionMatch = true } else { score -= 25; incompatible = true }
            ve.isNotEmpty() -> score -= 10
            se.isNotEmpty() -> score -= 15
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
    fun incompatible(sub: Subtitle, video: Tags, season: Int?, episode: Int?): Boolean {
        val t = tags(text(sub))
        val wantSeason = season ?: video.season
        val wantEpisode = episode ?: video.episode
        if (wantSeason != null && wantEpisode != null && t.season != null && t.episode != null) {
            val end = t.episodeEnd ?: t.episode
            if (t.season != wantSeason || wantEpisode < t.episode || wantEpisode > end) return true
        }
        if (video.source != null && t.source != null && affinity(video.source, t.source) < 0.75) return true
        if (video.editions.isNotEmpty() && t.editions.isNotEmpty() && (video.editions intersect t.editions).isEmpty()) return true
        return false
    }

    private fun langKey(lang: String) = LanguageCodes.code(lang).substringBefore('-').ifEmpty { "und" }

    /** How much you want this language: your first one highest, others 0. */
    private fun langScore(lang: String, langs: List<String>): Int {
        val i = langs.map(::langKey).indexOf(langKey(lang))
        return if (i < 0) 0 else langs.size - i
    }

    private fun sourceKey(sub: Subtitle) = (sub.from ?: "").lowercase()

    private fun isOnDemand(sub: Subtitle) = sourceKey(sub) in onDemand

    /**
     * The order everything is considered in: your languages first, then (within a language) the
     * closest match to the playing file, keeping each source's own order otherwise.
     */
    fun order(all: List<Subtitle>, langs: List<String>, video: String): List<Subtitle> {
        // PC's compareSubtitleMatch: how sure, then the kind of release, then the score, then downloads.
        val videoTags = tags(video)
        val matches = all.associate { it.url to match(it, videoTags) }
        return all.withIndex().sortedWith(
            compareByDescending<IndexedValue<Subtitle>> { langScore(it.value.lang, langs) }
                .thenByDescending { matches.getValue(it.value.url).confidence.rank }
                .thenByDescending { matches.getValue(it.value.url).sourceRank }
                .thenByDescending { matches.getValue(it.value.url).score }
                .thenByDescending { it.value.downloads }
                .thenBy { it.index },
        ).map { it.value }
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

    /** What can be listed at all: not for another episode, release kind or cut. */
    fun usable(all: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> {
        val videoTags = tags(video)
        return order(all.distinctBy { it.url }.filterNot { incompatible(it, videoTags, season, episode) }, langs, video)
    }

    /** The first list: up to [PER_LANGUAGE] per language, spread across sources. */
    fun pick(all: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> {
        val pool = usable(all, langs, video, season, episode)
        val eagerCounts = HashMap<String, Int>()
        val eager = pool.filter { sub ->
            if (!isOnDemand(sub)) return@filter true
            val key = sourceKey(sub) + ":" + langKey(sub.lang)
            val n = eagerCounts.getOrDefault(key, 0)
            if (n >= ON_DEMAND_EAGER) false else { eagerCounts[key] = n + 1; true }
        }
        val byLanguage = LinkedHashMap<String, MutableList<Subtitle>>()
        eager.forEach { byLanguage.getOrPut(langKey(it.lang)) { mutableListOf() }.add(it) }
        val picked = byLanguage.values.flatMap { spread(it, PER_LANGUAGE) }.toSet()
        // Keep the considered order (your languages and best matches first).
        return pool.filter { it in picked }
    }

    /** "Find more subtitles": the next [MORE] not listed yet, spread across sources. */
    fun more(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> {
        val listed = shown.map { it.url }.toSet()
        return spread(usable(all, langs, video, season, episode).filter { it.url !in listed }, MORE)
    }

    /** How many more "Find more subtitles" could add. */
    fun remaining(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): Int {
        val listed = shown.map { it.url }.toSet()
        return usable(all, langs, video, season, episode).count { it.url !in listed }
    }
}
