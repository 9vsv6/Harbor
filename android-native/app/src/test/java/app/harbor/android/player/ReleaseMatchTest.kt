package app.harbor.android.player

import app.harbor.android.data.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

class ReleaseMatchTest {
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
}
