package app.harbor.android.player

import app.harbor.android.data.LanguageCodes
import app.harbor.android.data.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

class SubtitleRankSpeedTest {
    private object OldReleaseMatch {
        private val sources = mapOf(
            "webdl" to "web", "web" to "web", "webrip" to "webrip", "bluray" to "bluray", "bdrip" to "bluray", "brrip" to "bluray",
            "remux" to "remux", "hdtv" to "hdtv", "dvdrip" to "dvd", "hdrip" to "hdrip",
        )
        private val services = setOf("amzn", "nf", "dsnp", "hmax", "max", "atvp", "hulu", "pcok", "pmtp", "skst", "itunes", "it", "stan", "crav")
        private val resolutions = setOf("2160p", "1080p", "720p", "480p")
        private val noise = setOf("mkv", "mp4", "srt", "avi", "x264", "x265", "h264", "h265", "hevc", "avc", "ddp5", "dd5", "aac", "atmos", "10bit", "hdr", "dv", "ar", "en", "ara", "eng")

        private fun words(name: String) = name.lowercase()
            .replace("web-dl", "webdl").replace("web dl", "webdl").replace("blu-ray", "bluray")
            .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

        private fun group(name: String): String? =
            Regex("""-([A-Za-z0-9]{2,20})(?:\.[a-z]{2,3})?(?:\.(?:srt|ass|ssa|vtt|sub|mkv|mp4|avi))?\s*$""", RegexOption.IGNORE_CASE)
                .find(name.trim())?.groupValues?.get(1)?.lowercase()?.takeIf { it !in noise }

        fun score(subtitle: String, video: String): Int {
            if (subtitle.isBlank() || video.isBlank()) return 0
            val s = words(subtitle).toSet()
            val v = words(video).toSet()
            var score = 0
            val g = group(video)
            if (g != null && (g in s || group(subtitle) == g)) score += 3
            val vs = v.mapNotNull { sources[it] }.toSet()
            if (vs.isNotEmpty() && s.mapNotNull { sources[it] }.any { it in vs }) score += 1
            if ((v intersect services).isNotEmpty() && (s intersect services intersect v).isNotEmpty()) score += 1
            if ((v intersect resolutions).isNotEmpty() && (s intersect resolutions intersect v).isNotEmpty()) score += 1
            return score
        }

        fun matches(subtitle: String, video: String) = score(subtitle, video) >= 3
    }

    private object OldSubtitlePicker {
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

        enum class Confidence(val rank: Int) { Incompatible(0), Low(1), Medium(2), High(3) }
        data class Match(val confidence: Confidence, val score: Int, val sourceRank: Int)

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

        private fun langScore(lang: String, langs: List<String>): Int {
            val i = langs.map(::langKey).indexOf(langKey(lang))
            return if (i < 0) 0 else langs.size - i
        }

        private fun sourceKey(sub: Subtitle) = (sub.from ?: "").lowercase()

        private fun isOnDemand(sub: Subtitle) = sourceKey(sub) in onDemand

        fun order(all: List<Subtitle>, langs: List<String>, video: String): List<Subtitle> {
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

        fun usable(all: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> {
            val videoTags = tags(video)
            return order(all.distinctBy { it.url }.filterNot { incompatible(it, videoTags, season, episode) }, langs, video)
        }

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
            return pool.filter { it in picked }
        }

        fun more(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): List<Subtitle> {
            val listed = shown.map { it.url }.toSet()
            return spread(usable(all, langs, video, season, episode).filter { it.url !in listed }, MORE)
        }

        fun remaining(all: List<Subtitle>, shown: List<Subtitle>, langs: List<String>, video: String, season: Int?, episode: Int?): Int {
            val listed = shown.map { it.url }.toSet()
            return usable(all, langs, video, season, episode).count { it.url !in listed }
        }
    }

    private val allKnownGroups = listOf(
        "EVO", "RARBG", "YTS", "YIFY", "FGT", "PSA", "TBS", "GALAXYRG", "GALAXYTV", "MEGUSTA", "ION10", "EZTV", "NTB", "FLUX",
        "TEPES", "KOGI", "SMURF", "RZEROX", "D3G", "TGX", "SPARKS", "AMIABLE", "GECKOS", "DRONES", "CMRG", "PAHE", "QXR", "TIGOLE",
        "JOY", "FRAMESTOR", "HDMANIACS", "WIKI", "DON", "EBP", "BLURANIUM", "3L", "BMF", "TRUFFLE", "SICFOI", "PMTP", "KINGS",
        "CAKES", "SUCCESSFULCRAB", "ELITE", "TOMMY", "MZABI", "PLAYWEB", "XEBEC", "SEV", "NOSIVID", "TVSMASH", "MINX", "EDITH", "TEAMHD",
    )

    private data class VideoCase(val name: String, val season: Int?, val episode: Int?)

    private val videos = listOf(
        VideoCase("Interstellar.2014.2160p.UHD.BluRay.REMUX.DV.HDR10+.HEVC.TrueHD.7.1.Atmos-FraMeSToR", null, null),
        VideoCase("MobLand.S01E02.Jigsaw.Puzzle.1080p.NF.WEB-DL.DDP5.1.H.264-SUGOI.mkv", 1, 2),
        VideoCase("Show.Title.S02E05.Extended.PROPER.REPACK.1080p.AMZN.WEB-DL.HDR-NTb.mkv", 2, 5),
        VideoCase("Classic.Film.1x04.Director's.Cut.DVDRip.480p-EVO.avi", null, null),
        VideoCase("Été.2024_Blu-Ray_720p_HDTV_Final_Cut-web-dl.srt", null, null),
        VideoCase("   ", null, null),
        VideoCase("", 1, 1),
    )

    private val languageLists = listOf(
        listOf("ar", "en"),
        listOf("English", "pt-BR", "en-US", "fr"),
        listOf("ja", "es", "de", "Arabic"),
        emptyList(),
        listOf("", "und", "en"),
    )

    private fun buildSubtitles(): List<Subtitle> {
        val rng = Random(20270101L)
        val out = ArrayList<Subtitle>(2600)
        var seq = 0

        fun addSub(
            release: String?,
            label: String?,
            id: String?,
            lang: String,
            from: String?,
            downloads: Int = 0,
            hi: Boolean = false,
            url: String = "https://subs.example/s/${seq++}.srt",
        ) {
            out.add(Subtitle(id = id, url = url, lang = lang, label = label, release = release, from = from, downloads = downloads, hearingImpaired = hi))
        }

        // Cover every known release group, boundary conditions, priority ties, unicode and odd separators.
        val langs = listOf("en", "eng", "en-US", "English", "ar", "ara", "Arabic", "pt-BR", "Portuguese (Brazil)", "fr", "es", "de", "ja", "", "und", "zz-custom")
        val sourcesFrom = listOf("OpenSubtitles v3", "AIOStreams", "SubSense", "SubDL", "subsource", "Podnapisi", "Gestdown", null, "")

        for ((idx, grp) in allKnownGroups.withIndex()) {
            val other = allKnownGroups[(idx + 7) % allKnownGroups.size]
            addSub("Show.S01E02.1080p.WEB-DL-$grp.srt", null, "g-$idx-a", langs[idx % langs.size], sourcesFrom[idx % sourcesFrom.size], downloads = idx % 5)
            addSub("foo_${grp.lowercase()}_bar", "é${grp}🎬", "g-$idx-b", langs[(idx + 1) % langs.size], sourcesFrom[(idx + 1) % sourcesFrom.size])
            addSub("A${grp}9.1080p.BluRay", null, "g-$idx-c", langs[(idx + 2) % langs.size], sourcesFrom[(idx + 2) % sourcesFrom.size])
            addSub("$other.2024.$grp", null, "g-$idx-d", langs[(idx + 3) % langs.size], sourcesFrom[(idx + 3) % sourcesFrom.size])
            addSub(grp, "", "", langs[(idx + 4) % langs.size], sourcesFrom[(idx + 4) % sourcesFrom.size])
        }

        val edgeReleases = listOf(
            "", "   ", "foo-web-dl.srt", "foo-blu-ray.srt", "foo-1080p.mkv", "foo-MyGroup.SRT", "foo-MyGroup.ar.srt",
            "foo-AB.srt", "foo-Web.mkv", "web-web-rip", "dvd-r-web", "dvd-remux", "blu-ray-remux", "4K.1080p",
            "4\u212A", "d\u017Fr", "HDR10", "HDR10+", "HDR10plusXYZ", "Dolby_Vision", "DoVi", "HLG",
            "director's_cut", "final-cut extended", "foo_remux_bar", "foo.proper.repack", "ßEVO", "ﬁ.EVO",
            "İ.1080p.WEB-DL-SUGOI", "EVO\nRARBG", "RARBG\n", "😀FLUX😀", "TEAMHD.2024.EVO", "DON_WIKI",
            "MobLand.S01E02.1080p.NF.WEB-DL-SUGOI.ar.srt", "Interstellar.2014.4K.UHD.BluRay.REMUX.DV.HDR10+-FraMeSToR",
        )
        for ((idx, rel) in edgeReleases.withIndex()) {
            addSub(rel, if (idx % 3 == 0) "" else null, if (idx % 2 == 0) null else "edge-$idx", langs[idx % langs.size], sourcesFrom[idx % sourcesFrom.size], downloads = idx % 4, hi = idx % 5 == 0)
        }
        // Empty/null combinations and duplicate URLs.
        addSub(null, null, null, "en", "OpenSubtitles v3")
        addSub("", "", "", "", null)
        addSub("Show.S01E02.1080p.WEB-DL-FLUX", null, "dup-1", "en", "SubDL", url = "https://subs.example/dup/0.srt")
        addSub("Show.S01E02.DVDRip-EVO", null, "dup-2", "ar", "AIOStreams", url = "https://subs.example/dup/0.srt")

        val titles = listOf(
            "Interstellar.2014", "MobLand", "Show.Title", "Classic.Film", "Été.2024", "الفيلم.2025",
            "アニメ・シリーズ", "Кино.Фильм", "Straße.des.Lichts", "İyi.Film", "", "   ",
        )
        val episodes = listOf(
            "", "S01E02", "s01e01-e03", "S02E05", "S02.E05-E06", "1x04", "1x03-05", "S01E09", "S03E01", "2x08",
        )
        val resTokens = listOf("", "2160p", "1080p", "720p", "576p", "480p", "4K", "UHD", "4\u212A", "4K.1080p")
        val srcTokens = listOf(
            "", "REMUX", "BluRay", "Blu-Ray", "BDRip", "BRRip", "BD25", "BD50", "BDMV",
            "WEBRip", "WEB-Rip", "WEB-DL", "WEB DL", "WEB", "AMZN", "NF", "DSNP", "HMAX", "ATVP", "NFLX", "PCOK", "iTunes",
            "HDTV", "PDTV", "DSR", "d\u017Fr", "DVDRip", "DVD-R", "DVD5", "DVD9", "DVDScr",
            "HDCAM", "HDTS", "Telesync", "Telecine", "Screener", "CamRip",
        )
        val edTokens = listOf(
            "", "", "", "", "Extended", "Director's Cut", "Directors.Cut", "DC",
            "Uncut", "Unrated", "Theatrical", "IMAX", "Criterion", "Final Cut", "Final_Cut",
        )
        val hdrTokens = listOf("", "", "", "DV", "DoVi", "Dolby.Vision", "HDR10+", "HDR10plus", "HDR", "HDR10", "HLG")
        val flags = listOf("", "", "", "PROPER", "REPACK", "PROPER.REPACK")
        val customGroups = listOf("SUGOI", "YELLO", "CustomGrp", "MKV", "1080P", "X264", "WEB", "AB", "web-dl", "blu-ray")
        val seps = listOf(".", "-", "_", " ", "/", "·", "  ", "—", "\t")
        val exts = listOf("", ".srt", ".ar.srt", ".en.ass", ".SRT", ".mkv", ".vtt", "  ")

        while (out.size < 2500) {
            val sep = seps[rng.nextInt(seps.size)]
            val parts = ArrayList<String>(8)
            val title = titles[rng.nextInt(titles.size)]
            if (title.isNotEmpty()) parts.add(title)
            val ep = episodes[rng.nextInt(episodes.size)]
            if (ep.isNotEmpty()) parts.add(ep)
            val res = resTokens[rng.nextInt(resTokens.size)]
            if (res.isNotEmpty()) parts.add(res)
            val src = srcTokens[rng.nextInt(srcTokens.size)]
            if (src.isNotEmpty()) parts.add(src)
            if (rng.nextInt(5) == 0) {
                val src2 = srcTokens[rng.nextInt(srcTokens.size)]
                if (src2.isNotEmpty()) parts.add(src2)
            }
            val ed = edTokens[rng.nextInt(edTokens.size)]
            if (ed.isNotEmpty()) parts.add(ed)
            val hdr = hdrTokens[rng.nextInt(hdrTokens.size)]
            if (hdr.isNotEmpty()) parts.add(hdr)
            val flag = flags[rng.nextInt(flags.size)]
            if (flag.isNotEmpty()) parts.add(flag)

            val base = parts.joinToString(sep)
            val groupSuffix = when (rng.nextInt(5)) {
                0 -> "-" + allKnownGroups[rng.nextInt(allKnownGroups.size)].let { if (rng.nextBoolean()) it.lowercase() else it }
                1 -> "-" + allKnownGroups[rng.nextInt(allKnownGroups.size)] + "." + allKnownGroups[rng.nextInt(allKnownGroups.size)]
                2 -> "-" + customGroups[rng.nextInt(customGroups.size)]
                3 -> "." + customGroups[rng.nextInt(customGroups.size)]
                else -> ""
            }
            val release = if (rng.nextInt(25) == 0) null else base + groupSuffix + exts[rng.nextInt(exts.size)]
            val label = when (rng.nextInt(6)) {
                0 -> null
                1 -> ""
                2 -> "Addon · [SRT] · ${release.orEmpty()}"
                else -> customGroups[rng.nextInt(customGroups.size)]
            }
            val id = when (rng.nextInt(4)) {
                0 -> null
                1 -> ""
                else -> "id-${out.size}-${allKnownGroups[rng.nextInt(allKnownGroups.size)]}"
            }
            val url = if (rng.nextInt(100) == 0 && out.isNotEmpty()) out[rng.nextInt(out.size)].url else "https://subs.example/r/${seq++}.srt"
            val downloads = if (rng.nextInt(3) == 0) 0 else rng.nextInt(500)
            addSub(
                release = release,
                label = label,
                id = id,
                lang = langs[rng.nextInt(langs.size)],
                from = sourcesFrom[rng.nextInt(sourcesFrom.size)],
                downloads = downloads,
                hi = rng.nextInt(6) == 0,
                url = url,
            )
        }
        return out
    }

    @Test fun releaseMatchScoreMatchesOldAlgorithm() {
        val subs = buildSubtitles()
        for (video in videos) {
            val prepared = ReleaseMatch.prepare(video.name)
            for (sub in subs) {
                val text = listOfNotNull(sub.label, sub.release, sub.id).joinToString(" ")
                val expectedScore = OldReleaseMatch.score(text, video.name)
                assertEquals("score(String) for video='${video.name}' text='$text'", expectedScore, ReleaseMatch.score(text, video.name))
                assertEquals("score(Prepared) for video='${video.name}' text='$text'", expectedScore, ReleaseMatch.score(text, prepared))
                val expectedMatch = OldReleaseMatch.matches(text, video.name)
                assertEquals(expectedMatch, ReleaseMatch.matches(text, video.name))
                assertEquals(expectedMatch, ReleaseMatch.matches(text, prepared))
            }
        }
    }

    @Test fun subtitlePickerTagsMatchOldAlgorithm() {
        val subs = buildSubtitles()
        val samples = videos.map { it.name } + subs.map { listOfNotNull(it.release, it.label, it.id, it.url).joinToString(" ") }
        for (sample in samples) {
            val old = OldSubtitlePicker.tags(sample)
            val cur = SubtitlePicker.tags(sample)
            assertEquals("source for '$sample'", old.source, cur.source)
            assertEquals("editions for '$sample'", old.editions, cur.editions)
            assertEquals("season for '$sample'", old.season, cur.season)
            assertEquals("episode for '$sample'", old.episode, cur.episode)
            assertEquals("episodeEnd for '$sample'", old.episodeEnd, cur.episodeEnd)
            assertEquals("group for '$sample'", old.group, cur.group)
            assertEquals("resolution for '$sample'", old.resolution, cur.resolution)
            assertEquals("hdr for '$sample'", old.hdr, cur.hdr)
            assertEquals("proper for '$sample'", old.proper, cur.proper)
            assertEquals("repack for '$sample'", old.repack, cur.repack)
        }
    }

    @Test fun subtitlePickerUsablePickAndMoreMatchOldAlgorithm() {
        val subs = buildSubtitles()
        for ((i, video) in videos.withIndex()) {
            val langs = languageLists[i % languageLists.size]
            val prepared = SubtitlePicker.tags(video.name)

            val oldUsable = OldSubtitlePicker.usable(subs, langs, video.name, video.season, video.episode)
            assertEquals("usable(String) for '${video.name}'", oldUsable, SubtitlePicker.usable(subs, langs, video.name, video.season, video.episode))
            assertEquals("usable(Tags) for '${video.name}'", oldUsable, SubtitlePicker.usable(subs, langs, prepared, video.season, video.episode))

            val oldPick = OldSubtitlePicker.pick(subs, langs, video.name, video.season, video.episode)
            assertEquals("pick(String) for '${video.name}'", oldPick, SubtitlePicker.pick(subs, langs, video.name, video.season, video.episode))
            assertEquals("pick(Tags) for '${video.name}'", oldPick, SubtitlePicker.pick(subs, langs, prepared, video.season, video.episode))

            val oldMore1 = OldSubtitlePicker.more(subs, oldPick, langs, video.name, video.season, video.episode)
            assertEquals("more1(String) for '${video.name}'", oldMore1, SubtitlePicker.more(subs, oldPick, langs, video.name, video.season, video.episode))
            assertEquals("more1(Tags) for '${video.name}'", oldMore1, SubtitlePicker.more(subs, oldPick, langs, prepared, video.season, video.episode))

            val shown2 = oldPick + oldMore1
            val oldMore2 = OldSubtitlePicker.more(subs, shown2, langs, video.name, video.season, video.episode)
            assertEquals("more2(String) for '${video.name}'", oldMore2, SubtitlePicker.more(subs, shown2, langs, video.name, video.season, video.episode))

            val oldRem = OldSubtitlePicker.remaining(subs, shown2, langs, video.name, video.season, video.episode)
            assertEquals("remaining(String) for '${video.name}'", oldRem, SubtitlePicker.remaining(subs, shown2, langs, video.name, video.season, video.episode))
            assertEquals("remaining(Tags) for '${video.name}'", oldRem, SubtitlePicker.remaining(subs, shown2, langs, prepared, video.season, video.episode))
        }

        // Also check every language list on a representative slice with duplicate URLs.
        val slice = subs.take(350)
        for (langs in languageLists) {
            val v = videos[1]
            assertEquals(OldSubtitlePicker.order(slice, langs, v.name), SubtitlePicker.order(slice, langs, v.name))
            assertEquals(OldSubtitlePicker.usable(slice, langs, v.name, v.season, v.episode), SubtitlePicker.usable(slice, langs, v.name, v.season, v.episode))
            assertEquals(OldSubtitlePicker.pick(slice, langs, v.name, v.season, v.episode), SubtitlePicker.pick(slice, langs, v.name, v.season, v.episode))
        }
    }
}
