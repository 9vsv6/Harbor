package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exact port of PC tests/picker-batch-files.test.ts and anime-episode-not-batch.test.ts. */
class StreamBatchTest {
    private fun squashed(name: String): String = name.replace(Regex("[, ]+"), " ")

    private fun torrentio(lines: List<String>, filename: String? = null): Boolean {
        val head = squashed(lines.first())
        val rest = lines.drop(1)
        return StreamBatch.fromBatch(
            Stream(
                name = "Torrentio\n1080p",
                title = (listOf(head) + rest + "👤 35 💾 1.41 GB ⚙️ NyaaSi").joinToString("\n"),
                behaviorHints = filename?.let { StreamHints(filename = it) },
            ),
        )
    }

    private fun noFileLine(
        name: String,
        filename: String,
        fileIdx: Int? = null,
        debrid: Boolean = false,
    ): Boolean = StreamBatch.fromBatch(
        Stream(
            name = if (debrid) "[RD+] Torrentio\n1080p" else "Torrentio\n1080p",
            url = if (debrid) "https://example.invalid/resolve/a.mkv" else null,
            fileIdx = fileIdx,
            title = "$name\n👤 18 💾 192.14 MB ⚙️ TorrentGalaxy",
            behaviorHints = StreamHints(filename = filename),
        ),
    )

    companion object {
        private val HASH = "a".repeat(40)

        private val FILES_FROM_A_BATCH: List<Pair<String, String>> = listOf(
            "[Judas] Jujutsu Kaisen (Season 03) [1080p][HEVC x265 10bit][Dual-Audio][Multi-Subs] (Batch)" to
                "[Judas] JUJUTSU KAISEN - S03E05v2.mkv",
            "[Purple] Jujutsu Kaisen (2020) - S03 - The Culling Game Part 1 (BD 1080p HEVC x265 Opus 2.0) [Dual-Audio] | Jujutsu Kaisen: Shimetsu Kaiyuu Zenpen | 呪術廻戦 死滅回游 前編" to
                "[Purple] JUJUTSU KAISEN - S03E05 (BD 1080p HEVC Opus 2.0).mkv",
            "[SubsPlease] Jujutsu Kaisen (48-59) (1080p) [Batch]" to
                "[SubsPlease] Jujutsu Kaisen - 52v2 (1080p) [BD72D14B].mkv",
            "[SonicMaster] Jujutsu Kaisen Season 3 (BD 1080p HEVC) [Multi-Audio] [Multi-Sub]" to
                "[SonicMaster] JUJUTSU KAISEN - S03E05 (BD 1080p HEVC Multi-Language).mkv",
            "[Feibanyama] Jujutsu Kaisen S03E01-E12 [2160p][HEVC x265 10bit][Opus][Multi-Subs]" to
                "[Feibanyama] Jujutsu Kaisen S03E05 [IQIYI WebRip 2160p HEVC OPUS Multi-Subs].mkv",
            "Jujutsu Kaisen - S03 - Complete - 2160p HDR Ai 2.0 DualDub + MultiSubs MKV -Mesc" to
                "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc/Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc.mkv",
            "Магическая битва / Jujutsu Kaisen [03x01-08 из 12] (2026) WEBRip 1080p | AniPlague" to
                "[AniPlague] Jujutsu Kaisen Shimetsu Kaiyuu Zenpen - 05.mkv",
            "Магическая битва: Смертельная миграция / Jujutsu Kaisen: Shimetsu Kaiyuu - Zenpen / Sorcery Fight: The Culling Game / JJK 3rd Season (ТВ-3 часть 1) [TV] [12 из 12] [RUS(ext) JAP+Sub] [2026 WEB-DL] [1080p]" to
                "[BudLightSubs] Jujutsu Kaisen S3 - 05 [1080p].mkv",
            "Jujutsu Kaisen 2020 S01E48-E59" to
                "Jujutsu Kaisen 2020 S01E52-[1080p][BDRIP][AV1.OPUS].mkv",
            "Jujutsu Kaisen (2020) [tmdbid-95479]" to
                "Season 01/Jujutsu Kaisen - S01E52 - Pasión - [WEB-DL-1080p][Dolby Digital Plus 2.0][x264] - [spa, eng, jpn] - LasCositas.mkv",
            "[Anime Time] Jujutsu Kaisen (Season 1 2 3 & Fixed S03E05 S03E06 + Movie) [BD] [Dual Audio][1080p][HEVC 10bit x265][OPUS][Eng Sub] [Batch]" to
                "Season 3/Jujutsu Kaisen - S03E05 - Passion.mkv",
            "[Anime Time] Jujutsu Kaisen (Episodes 3 4 5 (Fixed) 12) [BD] [Dual Audio][1080p][HEVC 10bit x265][OPUS][Eng Sub] [Batch]" to
                "Jujutsu Kaisen - S03E05 - Passion.mkv",
            "[Xspitfire911] Jujutsu Kaisen S01 >S03+FILM BDRIP 1080p X265 10b…" to
                "Jujutsu Kaisen S03/[Xspitfire911] Jujutsu Kaisen S03E05 BDRIP 1080p X265 10bit VOSTFR.mkv",
            "[SonicMaster] Jujutsu Kaisen (2026) S3 Vol. 2 [BD Remux 1080p AVC FLAC 2.0]" to
                "[SonicMaster] Jujutsu Kaisen - S03E05 (BD Remux 1080p AVC FLAC).mkv",
            "[NanakoRaws] Jujutsu Kaisen S3 01-12 (TV 1080p HEVC AAC)" to
                "[NanakoRaws] Jujutsu Kaisen S3 - 05 (TBS TV 1080p HEVC AAC).mkv",
            "05-1080P-.MKV.Chainsaw Man S01E01-05 WEB-DL 1080p DUAL 2.0" to
                "Chainsaw Man S01E05 WEB-DL 1080p DUAL 2.0.mkv",
            "[Almighty] Chainsaw Man Vol.2 [BD 1920x1080 x264 10bit FLAC][Multi Subs]" to
                "[Almighty] Chainsaw Man - 05 [BD 1920x1080p x264 10bit FLAC].mkv",
            "[Majasato]MyHeroAcademia_S1_Vol1[German+Japanese_Dual_Audio][EP_1-5][DVD]" to
                "01_Izuku Midoriya-Origin.mkv",
            "[AntBnecn] My Hero Academia S00E16-E19 (Memories OVA) [1080p WEB]" to
                "[AntBnecn] My Hero Academia Memories - 01 [1080p WEB] [5E94E069].mkv",
            "Breaking.Bad S01E01-S05E16" to "Breaking.Bad-S03E07-One.Minute.mp4",
            "Breaking Bad" to "Season 3/Breaking.Bad.S03E07.HDTV.XviD-LOL.avi",
            "[Modders Bay 4K] Chainsaw Man [UHD 2160P] 01 - 08" to
                "[Modders Bay 4K] Chainsaw Man [UHD 2160P]  Episode 05.mp4",
            "Breaking Bad Seasons 1 - 2 - 3 - 4 - 5 [NVEnc H265 1080p] [AAC 6Ch]" to
                "Breaking Bad Season 3 [NVEnc H265 1080p] [AAC 6Ch]/[S03.E07] Breaking Bad - One Minute.mp4",
            "Breaking Bad S03e01-13 [1080p Ita Eng Spa h265 10bit SubS][MirCrewRelease] byMe7alh" to
                "Breaking.Bed.S03e07.Ita.Eng.Spa.1080p.h265.SubS-Me7alh.mkv",
            "A Show E01-E12 1080p WEB-DL" to "A.Show.E05.1080p.mkv",
            "[Group] A Show - 12 episodes [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 26 [Complete] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show S03 Episode 1 thru 13 1080p" to "A.Show.S03E05.1080p.mkv",
            "[Group] A Show - 01 ~ 12 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show Episodes 1 to 12 1080p" to "A.Show.E05.1080p.mkv",
            "A Show S01E01 S01E02 S01E03 1080p" to "A.Show.S01E02.1080p.mkv",
            "[Group] A Show - 2024 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 3 [1080p]" to "[Group] A Show - 05 [1080p].ts",
            "[Group] A Show Season 3 [1080p]" to "[Group] A Show - 05 [1080p].m2ts",
            "[Group] A Show Season 3 [1080p]" to "[Group] A Show - 05 [1080p].mpg",
            "A Show S03E01 thru E13 1080p" to "A.Show.S03E05.1080p.mkv",
            "A Show S01 E01~E12 1080p" to "A.Show.S01E05.1080p.mkv",
            "[Group] A Show 100 - 01 ~ 12 [1080p]" to "[Group] A Show 100 - 05 [1080p].mkv",
            "A Show E01~E12 1080p" to "A.Show.E05.1080p.mkv",
            "A Show E01 to E12 1080p" to "A.Show.E05.1080p.mkv",
            "A Show Episode 1072 ~ 1075 1080p" to "A.Show.E1073.1080p.mkv",
            "A Show S01E01E02E03 1080p" to "A.Show.S01E02.1080p.mkv",
            "A Show Season 1 720x480 DVDRip" to "A.Show.S01E05.DVDRip.mkv",
            "[Group] A Show - 01 through 12 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 – 12 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show – 01 – 12 [1080p]" to "[Group] A Show – 05 [1080p].mkv",
            "A Show S01E01+E02+E03 1080p" to "A.Show.S01E02.1080p.mkv",
            "[Group] A Show - 01 + 02 [1080p]" to "[Group] A Show - 02 [1080p].mkv",
            "A Show S01E01 – E12 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E01-12 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E01 to E12 WEB-DL" to "A.Show.S01E05.1080p.mkv",
            "A Show S03E01 through E13 1080p" to "A.Show.S03E05.1080p.mkv",
            "A Show S01E01 ~ 12 WEB-DL" to "A.Show.S01E05.1080p.mkv",
            "[Group] A Show - 01 + 02 + 03 [1080p]" to "[Group] A Show - 02 [1080p].mkv",
            "[Group] A Show - 11 + 12 END [1080p]" to "[Group] A Show - 12 END [1080p].mkv",
            "[Group] A Show - 01 - 12" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show 01 – 12 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show 1 - 12 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show Ep 01 - 12 [1080p]" to "A Show Ep 05 [1080p].mkv",
            "A Show Season 1 Ep 1 - Ep 12" to "A Show Ep 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 1080p" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 (1080p)" to "[Group] A Show - 05 (1080p).mkv",
            "[Group] A Show (Ep 01 - 12) [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show E05 - 06 [1080p]" to "A.Show.E05.1080p.mkv",
            "[Group] A Show - 2nd Season [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 END [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group][A Show][01-12][1080p]" to "[Group][A Show][05][1080p].mkv",
            "[Group][A Show][2020][1080p]" to "[Group][A Show][05][1080p].mkv",
            "[Group] A Show - 26 [Batch] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show OVAs [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA 1-3 [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show Season 1 + OVA [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 1 & OVA [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "My Hero Academia S1-S4 Japanese and English Dub Dual Audio with EXTRAS and OVA" to
                "S1/[AniDL].My.Hero.Academia.Ep.01.[BD.480p].[Dual].[GHOST].[5FB39B72].mkv",
            "[Sokudo] Boku no Hero Academia [S1-S7+Movie 1-4 1080p BD AV1 Dual Audio]+[OVA 1080p BD/WEB AV1] | My Hero Academia" to
                "Season 01/[Sokudo] Boku no Hero Academia S01E01 [1080p BD][AV1][dual audio].mkv",
            "Моя геройская академия / Boku no Hero Academia / My Hero Academia [OVA] [2 из 2] [JAP+Sub] [2016 DVDRip]" to
                "Boku no Hero Academia - OVA1.mkv",
            "Shingeki no Kyojin Season 3 - 01 ~ 12 [1080p]" to "Shingeki no Kyojin S3 - 05 [1080p].mkv",
            "[Group] Kaiju No 8 - 01-12 (1080p)" to "[Group] Kaiju No 8 - 09 (1080p).mkv",
            "[Group] A Show 2019-2024 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "The Wire Season 1 - 5 1080p BluRay" to "The.Wire.S03E05.1080p.BluRay.mkv",
            "Coupling Season 1 - 4 Complete DVDRip - x264 - MKV by RiddlerA" to
                "Coupling S02E05 DVDRip x264.mkv",
            "[Group] A Show Season 1 - 3 [1080p]" to "[Group] A Show S02E05 [1080p].mkv",
            "A Show Part 1 - 2 [BD 1080p]" to "A Show Part 2 [BD 1080p].mkv",
            "A Show Vol. 1 - 6 [DVD]" to "A Show - 05 [DVD].mkv",
            "[Group] A Show Season 1 - 3 [v2] [1080p]" to "[Group] A Show S02E05 [1080p].mkv",
            "[Group] A Show Movie 1 - 3 [1080p]" to "[Group] A Show Movie 2 [1080p].mkv",
            "[Group] A Show 01 - 12v2 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Valérie] Vanitas no Carte - 01 - 12v2 Fin VOSTFR [1080p].7z" to
                "[Valérie] Vanitas no Carte - 05 VOSTFR [1080p].mkv",
            "[Animax.mn] Attack On Titan - 01 - 25+OAD" to "[Animax.mn] Attack On Titan - 05.mkv",
            "[Hatsuyuki-Kaitou]_Fairy_Tail_2_-_16-20_[720p][10bit]" to
                "[Hatsuyuki-Kaitou]_Fairy_Tail_2_-_17_[720p][10bit].mkv",
            "Quan Zhi Fa Shi S6 - 1-12 - Full-Time Magister V2 (ep11 replaced)" to
                "Quan Zhi Fa Shi S6 - 05.mkv",
            "Quan Zhi Fa Shi S6 - 1–12 - Full-Time Magister V2 (ep11 replaced)" to
                "Quan Zhi Fa Shi S6 - 05.mkv",
            "Quan Zhi Fa Shi S6 - 1~12 - Full-Time Magister V2 (ep11 replaced)" to
                "Quan Zhi Fa Shi S6 - 05.mkv",
            "[Group]_A_Show_-_01_-_12_[720p]" to "[Group]_A_Show_-_05_[720p].mkv",
            "[Group] A Show (Season 1) - 10-bit [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 1 (with OVA) [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 1 [OVA included] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show TV, OVA [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show OVA, Movies [1080p]" to "[Group] A Show - OVA [1080p].mkv",
            "[Group] A Show OVA, Films [1080p]" to "[Group] A Show - OVA [1080p].mkv",
            "[Group] A Show OVA, Specials [1080p]" to "[Group] A Show - OVA [1080p].mkv",
            "[Group] A Show OVA 1, 2 [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA 11, 12 [1080p]" to "[Group] A Show - OVA 12 [1080p].mkv",
            "Dragon.Ball.Z.OAV.Integrale.VOSTFR.DVDRip.XviD.[ARF]" to "Dragon.Ball.Z.OAV.01.VOSTFR.avi",
            "[Tsundere-Raws] Saiyuuki Gaiden (OAV) - Intégral VOSTFR [WEB 1080p x264 AAC]" to
                "[Tsundere-Raws] Saiyuuki Gaiden OAV 2 VOSTFR [WEB 1080p].mkv",
            "[DVD_ISO] Ranma ½ - OAV Series DVD Box Set (US, 2006)" to "[DVD_ISO] Ranma ½ - OAV 05.mkv",
            "Baka to Test to Shoukanjuu S01 + Matsuri OAV VOSTFR [BD 1080p HEVC 10bits AAC]" to
                "Baka to Test to Shoukanjuu - 05 VOSTFR [BD 1080p].mkv",
            "Noragami OAV - VOSTFR FANSUB DVD 576p x264 AC3 -Fuceo (S1 + S2)" to
                "Noragami OAV 1 - VOSTFR DVD 576p.mkv",
            "[Group] A Show S01,S02,OAV [1080p]" to "[Group] A Show S02E05 [1080p].mkv",
            "[Group] A Show OVA Complete [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA Batch [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA Box Set [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA BoxSet [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA Box.Set [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA Box_Set [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OVA Box-Set [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show (OVA) Collection [1080p]" to "[Group] A Show - OVA 2 [1080p].mkv",
            "[Group] A Show OAV (Intégrale) VOSTFR" to "[Group] A Show OAV 2 VOSTFR.mkv",
            "[Group] A Show OVA Completa [Sub Español]" to "[Group] A Show OVA 2 [Sub Español].mkv",
            "[Group] A Show S01 & Matsuri OAV [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 1 (OVA) & Movie [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show OVA & Movie [1080p]" to "[Group] A Show - OVA [1080p].mkv",
            "[Group] A Show OVA and Movie [1080p]" to "[Group] A Show - OVA [1080p].mkv",
            "[IssouCorp] Vanitas no Carte - 01 - 12 VOSTFR [1080p]" to
                "[IssouCorp] Vanitas no Carte - 05 VOSTFR [1080p].mkv",
            "[Valérie] Mieruko-chan - 01 - 12 FIN VOSTFR [1080p]" to
                "[Valérie] Mieruko-chan - 05 VOSTFR [1080p].mkv",
            "Violet Evergarden - 01 - 13 MULTI [VOSTFR+VF][720p]" to
                "Violet Evergarden - 05 MULTI [VOSTFR+VF][720p].mkv",
            "Mob Psycho 100 - 01 - 12 + OAV VOSTFR [720p]" to "Mob Psycho 100 - 05 VOSTFR [720p].mkv",
            "[Group] A Show - 1 - 12 VOSTFR [1080p]" to "[Group] A Show - 5 VOSTFR [1080p].mkv",
            "[Group] A Show - 13 - 24 VOSTFR [1080p]" to "[Group] A Show - 15 VOSTFR [1080p].mkv",
            "[Group] A Show - 001 - 220 BDRip" to "[Group] A Show - 005 BDRip.mkv",
            "A Show Ep 01 - 12 VOSTFR [1080p]" to "A Show Ep 05 VOSTFR [1080p].mkv",
            "[Group] A Show – 01 – 12 VOSTFR [1080p]" to "[Group] A Show – 05 VOSTFR [1080p].mkv",
            "[Group] A Show - 01 - 12 & OAV [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show Ep 9 - Ep 12 [1080p]" to "A Show Ep 10 [1080p].mkv",
            "[Group] A Show - 7 - 12 [1080p]" to "[Group] A Show - 9 [1080p].mkv",
            "[Group] A Show - 01 - 12 VOSTFR Night Edition" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show - 01 - 13 Daybreak Arc [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 Yearbook Edition" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 Seconde Saison VOSTFR" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show - 01 - 12 Anniversary Box [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12 Oreshura Box [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "Hunter x Hunter (1999) OVA1 Japanese DVD Release (Episodes 63-70)" to
                "Hunter x Hunter - 65 [DVD].mkv",
            "Hellsing Ultimate OVA 2006-2012 BDREMUX" to "Hellsing Ultimate OVA 05 BDREMUX.mkv",
            "[Sosuke] Kaleido Star OVA's [1080p]" to "[Sosuke] Kaleido Star OVA 2 [1080p].mkv",
            "[Group] A Show OVA’s [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA (01-06) [1080p]" to "[Group] A Show OVA 05 [1080p].mkv",
            "[Group] A Show OVA [01–06] [1080p]" to "[Group] A Show OVA 05 [1080p].mkv",
            "[Group] A Show OVA (1-6) [1080p]" to "[Group] A Show OVA 5 [1080p].mkv",
            "[Group] A Show OVA (01 - 06) [1080p]" to "[Group] A Show OVA 05 [1080p].mkv",
            "[Group] A Show - 01 (01-12) [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "A Show Ep 01 [1080p] (01~12)" to "A Show Ep 05 [1080p].mkv",
            "[Group][A Show][01][01-12][1080p]" to "[Group][A Show][05][1080p].mkv",
            "[Group] A Show OVA Collection [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA Collections [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "A.Show.OVA.Collection.1080p.BluRay.x264" to "A.Show.OVA.2.1080p.BluRay.x264.mkv",
            "[Group] A Show OVA_Collection [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA - Collection [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA – Collection [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA (1-12) [1080p]" to "[Group] A Show OVA 5 [1080p].mkv",
            "[Group] A Show - 05 (Complete Season)" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 26 [Complete Series] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show OVA [1080p] + Movie" to "[Group] A Show OVA [1080p].mkv",
            "[Group] A Show OVA (BD 1080p) & Specials" to "[Group] A Show OVA (BD 1080p).mkv",
            "[Group] A Show OVA [BD][1080p] + Movie" to "[Group] A Show OVA [BD][1080p].mkv",
            "[Group] A Show Saison 1 + OAV VOSTFR [1080p]" to "[Group] A Show - 05 VOSTFR [1080p].mkv",
            "[Group] A Show OAVs VOSTFR [1080p]" to "[Group] A Show OAV 2 VOSTFR [1080p].mkv",
            "A Show [OAV] [2 sur 2] [VOSTFR]" to "A Show - OAV1.mkv",
            "[Group] A Show Saison 1 et OAV VOSTFR" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show Saison 1 avec OAV VOSTFR" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show Saison 1 + 2 OAV VOSTFR" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show Saison 1 + 13 OAV VOSTFR" to "[Group] A Show - 05 VOSTFR.mkv",
            "[Group] A Show OAV 1 et 2 VOSTFR" to "[Group] A Show OAV 2 VOSTFR.mkv",
            "[Group] A Show OAV 1 à 3 VOSTFR" to "[Group] A Show OAV 2 VOSTFR.mkv",
            "[Group] A Show - Les OAV VOSTFR [1080p]" to "[Group] A Show OAV 2 VOSTFR [1080p].mkv",
            "[Group] A Show - Les 3 OAV VOSTFR [1080p]" to "[Group] A Show OAV 2 VOSTFR [1080p].mkv",
            "[Group] A Show - Les 12 OAV VOSTFR [1080p]" to "[Group] A Show OAV 2 VOSTFR [1080p].mkv",
            "[Group] A Show - Intégrale des OAV [1080p]" to "[Group] A Show OAV 2 [1080p].mkv",
            "[Group] A Show OAV (2 épisodes) VOSTFR" to "[Group] A Show OAV 2 VOSTFR.mkv",
            "[Group] A Show - 01 à 12 VOSTFR [1080p]" to "[Group] A Show - 05 VOSTFR [1080p].mkv",
            "[Group] A Show Stagione 1 e OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "[Group] A Show Stagione e OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "A Show 1ª Temporada e OVA [Legendado]" to "A Show - 05 [Legendado].mkv",
            "A Show 1ª e OVA [Legendado]" to "A Show - 05 [Legendado].mkv",
            "A Show 1ª e 2ª Temporadas e OVA [Legendado]" to "A Show - 05 [Legendado].mkv",
            "[Group] A Show Serie TV e OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "[Group] A Show Serie e OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "[Group] A Show - Tutte le Stagioni e OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "A Show Série e OVA [Legendado]" to "A Show - 05 [Legendado].mkv",
            "[Group] A Show Stagione 1 con OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "[Group] A Show OAV e Film [SUB ITA]" to "[Group] A Show OAV [SUB ITA].mkv",
            "[Group] A Show - Tutti gli OAV [SUB ITA]" to "[Group] A Show OAV 2 [SUB ITA].mkv",
            "[Group] A Show OAV (3 episodi) [SUB ITA]" to "[Group] A Show OAV 2 [SUB ITA].mkv",
            "[Group] A Show Temporada 1 y OVA [Sub Español]" to "[Group] A Show - 05 [Sub Español].mkv",
            "[Group] A Show OVA 1 y 2 [Sub Español]" to "[Group] A Show OVA 2 [Sub Español].mkv",
            "[Group] A Show OVA (3 episodios) [Sub Español]" to "[Group] A Show OVA 2 [Sub Español].mkv",
            "[Group] A Show Staffel 1 und OVA [GerSub]" to "[Group] A Show - 05 [GerSub].mkv",
            "[Group] A Show Staffel 1 mit OVA [GerSub]" to "[Group] A Show - 05 [GerSub].mkv",
            "[Group] A Show OVA 1 und 2 [GerSub]" to "[Group] A Show OVA 2 [GerSub].mkv",
            "[Group] A Show OVA (3 Folgen) [GerSub]" to "[Group] A Show OVA 2 [GerSub].mkv",
            "[Group] A Show Temporada 1 com OVA [Legendado]" to "[Group] A Show - 05 [Legendado].mkv",
            "[Group] A Show OVA (3 episódios) [Legendado]" to "[Group] A Show OVA 2 [Legendado].mkv",
            "[Group] A Show OVA 1 e 2 [SUB ITA]" to "[Group] A Show OVA 2 [SUB ITA].mkv",
            "[Group] A Show OAV 1 e 2 [Legendado]" to "[Group] A Show OAV 2 [Legendado].mkv",
            "[Group] A Show Stagione 1 e 2 [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "[Group] A Show Temporadas 1 e 2 [Legendado]" to "[Group] A Show - 05 [Legendado].mkv",
            "[Group] A Show Stagione 1 e 2 + OAV [SUB ITA]" to "[Group] A Show - 05 [SUB ITA].mkv",
            "A Show 1ª e 2ª Temporada Completa 720p Dublado" to "A.Show.S02E05.720p.Dublado.mkv",
            "[Group]_A_Show_Stagione_1_e_2_[ITA]" to "[Group]_A_Show_-_05_[ITA].mkv",
        )

        private val ONE_EPISODE_TORRENTS: List<Pair<String, String>> = listOf(
            "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai U2.0 Multi MKV Ver2 -Mesc" to
                "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc.mkv",
            "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale 2.0 Multi MKV -Mesc" to
                "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc.mkv",
            "[Group] A Show - 52 [1080p]" to "[Group] A Show - 52 [1080p] [70834558].mkv",
            "[Group] A Show - 1090v2 (1080p)" to "[Group] A Show - 1090v2 (1080p) [70834558].mkv",
            "A Show Episode 5 1080p WEB-DL" to "a.show.e05.1080p.mkv",
            "A.Show.E05.1080p.WEB-DL" to "a.show.e05.1080p.mkv",
            "Episode 05 [1080p]" to "Episode 05 [1080p].mkv",
            "A Show 3x05 1080p WEB-DL" to "a.show.3x05.1080p.mkv",
            "A Show S00E16 (OVA) [1080p WEB]" to "A Show - OVA [1080p WEB].mkv",
            "A Show S03E05 (52) [1080p]" to "A Show - 52 [1080p].mkv",
            "[Group] A Show 100 - 05 [1080p]" to "[Group] A Show 100 - 05 [1080p] [70834558].mkv",
            "A Show S01E05 1-800-Missing 1080p" to "A.Show.S01E05.1080p.mkv",
            "A.Show.S01E05.1080p.WEB-DL.DTS-HD.MA.5.1-7.1" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 (2010-2013) 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - Part 1-2 1080p" to "A.Show.S01E05.1080p.mkv",
            "Jujutsu Kaisen - S03E05 - 1080p WEB 2.0 x265" to "Jujutsu Kaisen - S03E05.mkv",
            "Boku no Hero Academia - Memories - S01E01 - 1080p WEB x264 -NanDesuKa" to
                "Boku no Hero Academia - Memories - S01E01 - 1080p WEB x264 -NanDesuKa.mkv",
            "[Group] A Show - 05 - 720p [AAC]" to "[Group] A Show - 05 [720p].mkv",
            "A Show E05 - 4K HDR" to "A.Show.E05.4K.mkv",
            "A Show S01E05 - 1080i HDTV" to "A.Show.S01E05.1080i.mkv",
            "Shingeki no Kyojin Season 3 - 05 [1080p]" to "Shingeki no Kyojin S3 - 05 [1080p].mkv",
            "Shingeki no Kyojin Season 3 - 02 [1080p]" to "Shingeki no Kyojin S3 - 02 [1080p].mkv",
            "[SubsPlease] Kaiju No 8 - 09 (1080p)" to "[SubsPlease] Kaiju No 8 - 09 (1080p) [A1B2C3D4].mkv",
            "[Group] A Show 2019-2024 - 05 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Part 2 - 05 [1080p]" to "[Group] A Show Part 2 - 05 [1080p].mkv",
            "[Group] A Show Vol 2 - 05 [1080p]" to "[Group] A Show Vol 2 - 05 [1080p].mkv",
            "[Group] A Show S1 - 05 [1080p]" to "[Group] A Show S1 - 05 [1080p].mkv",
            "[Group] A Show S01 - 05 [1080p]" to "[Group] A Show S01 - 05 [1080p].mkv",
            "[Group] A Show Saison 1 - 05 VOSTFR" to "[Group] A Show Saison 1 - 05 VOSTFR.mkv",
            "[Group] A Show Temporada 1 - 05 [1080p]" to "[Group] A Show Temporada 1 - 05 [1080p].mkv",
            "[Group] A Show Stagione 1 - 05 [SUB ITA]" to "[Group] A Show Stagione 1 - 05 [SUB ITA].mkv",
            "[Group] A Show Staffel 1 - 05 [GerSub]" to "[Group] A Show Staffel 1 - 05 [GerSub].mkv",
            "[Group] A Show Partie 1 - 05 VOSTFR" to "[Group] A Show Partie 1 - 05 VOSTFR.mkv",
            "[Group] A Show Parte 1 - 05 [1080p]" to "[Group] A Show Parte 1 - 05 [1080p].mkv",
            "[Group] A Show Teil 1 - 05 [GerSub]" to "[Group] A Show Teil 1 - 05 [GerSub].mkv",
            "Mob Psycho 100 III - 05 [1080p]" to "Mob Psycho 100 III - 05 [1080p].mkv",
            "Re Zero - 2nd Season - 30 [1080p]" to "Re Zero - 2nd Season - 30 [1080p].mkv",
            "Doctor Who S08E05 - 12th Doctor 1080p" to "Doctor.Who.S08E05.1080p.mkv",
            "A Show S01E05 - 10bit 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 24 Hours 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 3 Days Later - 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 1st Contact 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 2.0 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 5.1 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 1080 WEB" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 03 [1080p]" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - S01E05 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 - 7.1 1080p" to "A.Show.S01E05.1080p.mkv",
            "[Group] A Show - 05 - 7.1 1080p" to "[Group] A Show - 05 [1080p].mkv",
            "A Show E05-05 [1080p]" to "A.Show.E05.1080p.mkv",
            "A Show E05-03 [1080p]" to "A.Show.E05.1080p.mkv",
            "[SubsPlease] Kaiju No 8 - 12 (1080p)" to "[SubsPlease] Kaiju No 8 - 12 (1080p) [A1B2C3D4].mkv",
            "[Group] A Show Part 2 - 10 [1080p]" to "[Group] A Show Part 2 - 10 [1080p].mkv",
            "[Group] A Show Vol. 2 - 10 [1080p]" to "[Group] A Show Vol. 2 - 10 [1080p].mkv",
            "[Group] A Show Vol. 1 - 05 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show OVA – 02 [1080p]" to "[Group] A Show OVA 02 [1080p].mkv",
            "[Erai-raws] Shingeki no Kyojin - The Final Season Part 1 - 05 [1080p]" to
                "[Erai-raws] Shingeki no Kyojin - The Final Season Part 1 - 05 [1080p].mkv",
            "[Group] A Show Vol 1 - 05 [1080p]" to "[Group] A Show Vol 1 - 05 [1080p].mkv",
            "[Group] A Show Cour 1 - 05 [1080p]" to "[Group] A Show Cour 1 - 05 [1080p].mkv",
            "[Group] A Show Book 1 - 05 [1080p]" to "[Group] A Show Book 1 - 05 [1080p].mkv",
            "[Group] A Show Movie 1 - 05 [1080p]" to "[Group] A Show Movie 1 - 05 [1080p].mkv",
            "[SubsPlease] Kidou Senshi Gundam 00 - 05 (1080p)" to
                "[SubsPlease] Kidou Senshi Gundam 00 - 05 (1080p).mkv",
            "[Group] A Show - 12 END [1080p]" to "[Group] A Show - 12 END [1080p].mkv",
            "A Show 2 Episode 5 [1080p]" to "A Show 2 Episode 5 [1080p].mkv",
            "A Show S01E05-1080p WEB" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05-12th Doctor" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 to 10bit" to "A.Show.S01E05.1080p.mkv",
            "A Show E05 - 12 Hours" to "A.Show.E05.1080p.mkv",
            "A Show E05 to E12x" to "A.Show.E05.1080p.mkv",
            "A Show S02E05 - 17 [1080p]" to "A.Show.S02E05.1080p.mkv",
            "A Show S02E05 – 17" to "A.Show.S02E05.1080p.mkv",
            "[Group] A Show 2 - 05 [1080p]" to "[Group] A Show 2 - 05 [1080p].mkv",
            "[Group] A Show 05 - 05 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Season 3 - 12 [1080p]" to "[Group] A Show S3 - 12 [1080p].mkv",
            "[Group] A Show Season 3 - 2 [1080p]" to "[Group] A Show Season 3 - 2 [1080p].mkv",
            "[Group] A Show Season 2 - 2 [1080p]" to "[Group] A Show Season 2 - 2 [1080p].mkv",
            "[Group] A Show Season 01 - 05 [1080p]" to "[Group] A Show Season 01 - 05 [1080p].mkv",
            "[Group] A Show Season 1 - 3v2 [1080p]" to "[Group] A Show Season 1 - 3v2 [1080p].mkv",
            "[Group] A Show Season 1 - 3V2 [1080p]" to "[Group] A Show Season 1 - 3V2 [1080p].mkv",
            "[Group] A Show S3 – 12 [1080p]" to "[Group] A Show S3 – 12 [1080p].mkv",
            "[Group] A Show 86 - 05 [1080p]" to "[Group] A Show 86 - 05 [1080p].mkv",
            "[Group] A Show OVA [1080p]" to "[Group] A Show OVA [1080p] [70834558].mkv",
            "[Group] A Show - OVA 2 [1080p]" to "[Group] A Show - OVA 2 [1080p] [70834558].mkv",
            "[Group] A Show OAD [1080p]" to "[Group] A Show OAD [1080p] [70834558].mkv",
            "[HorribleSubs] Shingeki no Kyojin OVA - 04 [1080p]" to
                "[HorribleSubs] Shingeki no Kyojin OVA - 04 [1080p].mkv",
            "[Erai-raws] Tensei Shitara Slime Datta Ken OAD - 01 [1080p]" to
                "[Erai-raws] Tensei Shitara Slime Datta Ken OAD - 01 [1080p].mkv",
            "[SubsPlease] Bungou Stray Dogs 5 - 10 (1080p)" to
                "[SubsPlease] Bungou Stray Dogs 5 - 10 (1080p) [A1B2C3D4].mkv",
            "[SubsPlease] Kono Subarashii Sekai ni Shukufuku wo! 3 - 11 (1080p)" to
                "[SubsPlease] Kono Subarashii Sekai ni Shukufuku wo! 3 - 11 (1080p).mkv",
            "[Nekomoe kissaten][Sousou no Frieren][05][1080p][JPSC]" to
                "[Nekomoe kissaten][Sousou no Frieren][05][1080p][JPSC].mp4",
            "[Sakurato] Sousou no Frieren [05][AVC-8bit 1080p AAC][CHS]" to
                "[Sakurato] Sousou no Frieren [05][AVC-8bit 1080p AAC][CHS].mp4",
            "[Group] Sousou no Frieren [05v2][1080p]" to "[Group] Sousou no Frieren [05v2][1080p].mkv",
            "[Hi10]_A_Show_-_05_(BD_1080p)" to "[Hi10]_A_Show_-_05_(BD_1080p).mkv",
            "[Hi10]_A_Show_Season_1_-_12_(BD_1080p)" to "[Hi10]_A_Show_Season_1_-_12_(BD_1080p).mkv",
            "[Judas] Vinland Saga S2 - 05" to "[Judas] Vinland Saga S2 - 05.mkv",
            "A Show E05a [1080p]" to "A.Show.E05a.1080p.mkv",
            "[Group] A Show S3 – 05 [1080p]" to "[Group] A Show S3 – 05 [1080p] [70834558].mkv",
            "[Group] A Show – 05 [1080p]" to "[Group] A Show – 05 [1080p] [70834558].mkv",
            "[Group] A Show - 05V2 [1080p]" to "[Group] A Show - 05V2 [1080p].mkv",
            "[Group] A Show [05V2][1080p]" to "[Group] A Show [05V2][1080p].mkv",
            "A Show E05v2 1080p WEB-DL" to "A.Show.E05v2.1080p.mkv",
            "A Show Ep05v2 [1080p]" to "A Show Ep05v2 [1080p].mkv",
            "A Show Ep. 5 [1080p]" to "A Show Ep. 5 [1080p].mkv",
            "A Show E12.5 [1080p]" to "A Show E12.5 [1080p].mkv",
            "A Show E.05 [1080p]" to "A Show E.05 [1080p].mkv",
            "A Show E. 05 [1080p]" to "A Show E. 05 [1080p].mkv",
            "A Show T03 E07 720p" to "A Show T03 E07 720p.mkv",
            "A Show S01E05 Mission Complete 1080p WEB-DL" to "A.Show.S01E05.1080p.mkv",
            "A Show S01E05 1080p [Complete Subs]" to "A.Show.S01E05.1080p.mkv",
            "A Show S01 E05 Mission Complete 1080p" to "A.Show.S01E05.1080p.mkv",
            "A Show S05E12 + 10 Minute Preview 1080p" to "A.Show.S05E12.1080p.mkv",
            "[Group] A Show - 05.mkv" to "[Group] A Show - 05 [1080p] [70834558].mkv",
            "[Group] A Show - 05(1080p)" to "[Group] A Show - 05 [1080p] [70834558].mkv",
            "[Group] A Show - 05[1080p]" to "[Group] A Show - 05 [1080p] [70834558].mkv",
            "[DigiMaza] A Show Ep.05 720p" to "[Group] A Show - 05 [1080p] [70834558].mkv",
            "[Group]_A_Show_Ep_05_[720p]" to "[Group] A Show - 05 [1080p] [70834558].mkv",
            "[Group] A Show - 05 [Complete Subs] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show Ep 05 [Batch Fix] [1080p]" to "[Group] A Show Ep 05 [1080p].mkv",
            "[Group] A Show - 05 - 24 Hours [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 30 Seconds [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 10 Minutes Left [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12 Days Later [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 10 Nights [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 52 Weeks [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12 Months [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 10 Years After [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 24 hour ramen [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12th Doctor [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 10bit [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 100 Girlfriends [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 100 Girlfriends [1080p]" to "[Group] A Show - 01 [1080p].mkv",
            "[Group] A Show - 5 - 12 Angry Men [1080p]" to "[Group] A Show - 5 [1080p].mkv",
            "[Group] A Show - 5 - 12 Endless Summer [1080p]" to "[Group] A Show - 5 [1080p].mkv",
            "[Group] A Show - 05 - 1st Contact [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12.5 Special [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 7 Deadly Sins [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [2024-01-15] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [DTS-HD MA 5.1-7.1]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [AAC 2.0-5.1] [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [720-1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [08-10bit]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 (1-800-Missing) [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [x264-10bit] [8-1080]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [1080p] [05-05]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [1080p] [12-05]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 [1080p] [E-AC3-5]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] Show S2 - 05 (S1 recap) [1080p]" to "[Group] Show S2 - 05 [1080p].mkv",
            "Show Name S2 Ep06 DVD-RIP x264-S4L" to "Show Name S2 Ep06 DVD-RIP x264-S4L.mkv",
            "[Group] Go-toubun - 05 - 5-toubun no Hanayome [1080p]" to "[Group] Go-toubun - 05 [1080p].mkv",
            "[Group] A Show - 05 - 18+ [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12a3 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 05 - 12vs13 [1080p]" to "[Group] A Show - 05 [1080p].mkv",
            "[Group] A Show - 01 - 12v Fin [1080p]" to "[Group] A Show - 01 [1080p].mkv",
            "[Group] A Show OVA [1080p] [Dual Audio]" to "[Group] A Show OVA [1080p].mkv",
            "[Group] A Show OVA (BD 1080p) [FLAC]" to "[Group] A Show OVA (BD 1080p).mkv",
            "[Group] A Show OVA Collector's Cut [1080p]" to "[Group] A Show OVA [1080p].mkv",
            "[Group] A Show OVA - The Sun and the Moon [1080p]" to "[Group] A Show OVA [1080p].mkv",
            "[Group] A Show OVA [BD 1080p, FLAC] [Dual Audio]" to "[Group] A Show OVA [BD 1080p].mkv",
            "[Group] A Show OAV [1080p]" to "[Group] A Show OAV [1080p].mkv",
            "Steins.Gate.0.OAV01.VOSTFR.1080p" to "Steins.Gate.0.OAV01.VOSTFR.1080p.mkv",
            "[Group] A Show - OAV 2 VOSTFR [1080p]" to "[Group] A Show - OAV 2 VOSTFR [1080p].mkv",
            "[Group] A Show OVA E-Sub [1080p]" to "[Group] A Show OVA E-Sub [1080p].mkv",
            "[Group] A Show OVA Yuri Edition [1080p]" to "[Group] A Show OVA Yuri Edition [1080p].mkv",
            "[Group] A Show Anime OVA [1080p]" to "[Group] A Show Anime OVA [1080p].mkv",
            "[Group] A Show OAV Etoile VOSTFR" to "[Group] A Show OAV Etoile VOSTFR.mkv",
            "[Group] A Show OAV (épisode 2) VOSTFR" to "[Group] A Show OAV (épisode 2) VOSTFR.mkv",
            "[Group] A Show OVA (1 episodio) [Sub Español]" to "[Group] A Show OVA [Sub Español].mkv",
            "Dirty Pair OAV" to "Dirty Pair OAV.mkv",
            "[Group] A Show OVA 2019 [1080p]" to "[Group] A Show OVA 2019 [1080p].mkv",
            "[Group] A Show OVA 2 5.1 [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA 2 10-bit [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA 2 10bit [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "[Group] A Show OVA 2 60 fps [1080p]" to "[Group] A Show OVA 2 [1080p].mkv",
            "A Show OVA 9 1080p WEB-DL" to "A Show OVA 9 1080p WEB-DL.mkv",
            "A Show OVA 1 2.0 AAC [1080p]" to "A Show OVA 1 [1080p].mkv",
            "A Show OVA 1 2K HDR" to "A Show OVA 1 2K HDR.mkv",
            "[Group] Hellsing Ultimate OVA (2006) 05 [1080p]" to "[Group] Hellsing Ultimate OVA 05.mkv",
            "[Group] A Shows1 + Matsuri OAV [1080p]" to "[Group] A Show Matsuri OAV [1080p].mkv",
            "[Group] A Show Matsuri OAV [S2 + extras] [1080p]" to "[Group] A Show Matsuri OAV.mkv",
            "[Group] Show S2 OVA [BS11 1080p]" to "[Group] Show S2 OVA [BS11 1080p].mkv",
            "[Group] Show S02 OVA (S2 BD) [1080p]" to "[Group] Show S02 OVA [1080p].mkv",
            "[Group] A Show HDTV OVA [720p]" to "[Group] A Show HDTV OVA [720p].mkv",
            "[Group] Hunter x Hunter TV OVA 01 [1080p]" to "[Group] Hunter x Hunter OVA 01 [1080p].mkv",
            "[Group] A Show OVA Moviestar Edition [1080p]" to "[Group] A Show OVA [1080p].mkv",
            "[Group] Youkoso Jitsuryoku Shijou Shugi no Kyoushitsu e OVA [1080p]" to
                "[Group] Youkoso Jitsuryoku Shijou Shugi no Kyoushitsu e OVA [1080p].mkv",
            "A Show Lastagione e OAV [ITA]" to "A Show Lastagione e OAV [ITA].mkv",
        )
    }

    @Test
    fun filesUnderATorrentOfSeveralEpisodesAreFromABatch() {
        for ((torrent, file) in FILES_FROM_A_BATCH) {
            assertTrue(torrent, torrentio(listOf(torrent, file), file.substringAfterLast('/')))
        }
    }

    @Test
    fun filesUnderATorrentOfOneEpisodeAreNotFromABatch() {
        for ((torrent, file) in ONE_EPISODE_TORRENTS) {
            assertFalse(torrent, torrentio(listOf(torrent, file), file))
        }
    }

    @Test
    fun aTitleCanStartWithACountOfTimeInTheLanguagesTheNamesAreWrittenIn() {
        val words = listOf(
            "Second Minute Hour Day Night Week Month Year Hrs Mins Secs Min Sec AM PM O'Clock O’Clock",
            "Jikan",
            "secondes heures jours nuits semaines mois ans années",
            "segundos minutos horas días dias noches noites semanas meses años anos",
            "Sekunden Minuten Stunden Tage Nächte Wochen Monate Jahre",
            "secondi minuti ore giorni notti settimane mesi anni",
        ).flatMap { it.split(' ') }
        val file = "[Group] A Show - 05 [1080p].mkv"
        for (word in words) {
            for (title in listOf("24 $word", "24 ${word.uppercase()} [1080p]", "24 $word, Part 2")) {
                assertFalse(title, torrentio(listOf("[Group] A Show - 05 - $title", file), file))
            }
        }
    }

    @Test
    fun aSourceWithNoFileLineUnderItsNameIsNotFromABatch() {
        val cases = listOf(
            "[SubsPlease] Jujutsu Kaisen - 52 (1080p) [70834558].mkv" to
                "[SubsPlease] Jujutsu Kaisen - 52 (1080p) [70834558].mkv",
            "[EMBER] Jujutsu Kaisen S03E05 [1080p] [Dual Audio HEVC WEBRip DDP] (Jujutsu Kaisen: Shimetsu Kaiyuu Zenpen | The Culling Game Part 1)" to
                "[EMBER] Jujutsu Kaisen S3 - 05.mkv",
            "Jujutsu Kaisen - 52 UHDRip" to "video.mkv",
        )
        for ((name, filename) in cases) {
            assertFalse(name, torrentio(listOf(name), filename))
        }
    }

    @Test
    fun withNoFileLineAFileWhoseNameHoldsTheTorrentsIsFromABatch() {
        val cases = listOf(
            "Chainsaw Man S01" to "Chainsaw Man S01E05.mkv",
            "Chainsaw Man S01" to "Chainsaw Man S01E01.mkv",
            "Breaking Bad" to "Breaking Bad 3x07 - One Minute.mp4",
            "A Show Season 1" to "A Show, Season 1 - 05.mkv",
        )
        for ((name, filename) in cases) {
            assertTrue("at a file index past 0: $filename", noFileLine(name, filename, fileIdx = 4))
            assertTrue("the first file: $filename", noFileLine(name, filename, fileIdx = 0))
            assertTrue("no file index: $filename", noFileLine(name, filename))
            assertTrue("a debrid row: $filename", noFileLine(name, filename, debrid = true))
        }
    }

    @Test
    fun withNoFileLineAFileWhoseNameDoesNotHoldTheTorrentsIsNearlyAllOfIt() {
        for (fileIdx in listOf(0, 2, null)) {
            assertFalse(
                "one episode after a small file, at $fileIdx",
                noFileLine("A Show - Temporada 1 [HDTV 720p][Cap.105]", "A Show 1x05 [HDTV 720p].mkv", fileIdx = fileIdx),
            )
        }
        assertFalse(noFileLine("Chainsaw Man S01", "chainsaw.man.s01e05.mkv", debrid = true))
    }

    @Test
    fun withNoFileLineATorrentOfOneEpisodeOrAFilmIsNotFromABatch() {
        assertFalse(
            "one episode",
            noFileLine("[Group] A Show - S03E05 [1080p]", "[Group] A Show - S03E05 [1080p].mkv", fileIdx = 1),
        )
        assertFalse(
            "a film after its sample",
            noFileLine("Dune Part Two 2024 1080p WEB-DL", "Dune Part Two 2024 1080p WEB-DL.mkv", fileIdx = 1),
        )
        assertFalse(
            "a file that names no episode",
            noFileLine("Chainsaw Man S01", "Chainsaw Man S01 Extras.mkv", fileIdx = 4),
        )
        val cut = "[SubsPlease] Tensei Shitara Slime Datta Ken Season 3 Kanketsu He"
        assertEquals(64, cut.length)
        assertFalse(
            "a name cut at 64 characters",
            noFileLine(cut, "$cut - 05 (1080p) [A1B2C3D4].mkv", fileIdx = 0),
        )
    }

    @Test
    fun withNoFileLineANameLongerOrShorterThanASiteCutsAtIsWhole() {
        val cases = listOf(
            70 to "Tensei Shitara Slime Datta Ken 3rd Season [BD 1080p HEVC] [Dual-Audio]",
            65 to "Tensei Shitara Slime Datta Ken 3rd Season [BD 1080p] [Dual-Audio]",
            62 to "Tensei Shitara Slime Datta Ken 3rd Season [1080p] [Dual-Audio]",
        )
        for ((length, pack) in cases) {
            assertEquals(length, pack.length)
            assertTrue("$length characters", noFileLine(pack, "$pack - 05.mkv"))
        }
    }

    @Test
    fun withNoFileLineANameCutBeforeASpaceComesOneCharacterShorter() {
        val whole =
            "[Erai-raws] Otome Game no Hametsu Flag shika Nai Akuyaku Reijou ni Tensei shiteshimatta - 05 [1080p]"
        val cut = whole.substring(0, 64).trim()
        assertEquals(63, cut.length)
        assertFalse(noFileLine(cut, "$whole.mkv", fileIdx = 0))
    }

    @Test
    fun aFileLineIsFoundHoweverTheLinesAreWritten() {
        fun read(title: String? = null, description: String? = null) = StreamBatch.fromBatch(
            Stream(name = "Other\n1080p", infoHash = HASH, title = title, description = description),
        )
        val torrent = "[Group] A Show Season 3 [1080p]"
        val file = "[Group] A Show - S03E05 [1080p].mkv"
        assertTrue("Windows line ends", read(title = "$torrent\r\n$file\r\n👤 35 💾 1.41 GB ⚙️ NyaaSi"))
        assertTrue("spaces around", read(title = "  $torrent  \n  $file  "))
        assertTrue("a blank line between", read(title = "$torrent\n\n$file"))
        assertTrue("an empty title", read(title = "", description = "$torrent\n$file"))
        assertFalse("no video file", read(title = "$torrent\n$file.part"))
    }

    @Test
    fun everyKindOfVideoFileTorrentioListsIsAFileLine() {
        for (kind in listOf("ogm", "flv", "mpeg", "mts", "3gp", "3g2", "mpe", "mpv", "MKV")) {
            val file = "[Group] A Show - 05 [DVD].$kind"
            assertTrue(kind, torrentio(listOf("[Group] A Show Season 1 [DVD]", file), file))
        }
        for (kind in listOf("srt", "ass", "nfo", "jpg", "txt")) {
            val file = "[Group] A Show - 05 [DVD].$kind"
            assertFalse(kind, torrentio(listOf("[Group] A Show Season 1 [DVD]", file)))
        }
    }

    @Test
    fun aWholePackWithNoFileNamedIsNotAFileFromABatch() {
        assertFalse(torrentio(listOf("[Group] Jujutsu Kaisen S3 [1080p]")))
    }

    @Test
    fun aSecondLineThatIsNotAFileNameDoesNotMakeABatch() {
        assertFalse(
            StreamBatch.fromBatch(
                Stream(
                    name = "Torrentio\n1080p",
                    title = "[Group] A Show Season 3 [1080p]\nDubbed / Dual Audio\n👤 35 💾 1.41 GB ⚙️ NyaaSi",
                ),
            ),
        )
    }

    @Test
    fun linesThatAnAddonLabelsWithAPictureAreNotReadAsTorrentAndFile() {
        assertFalse(
            StreamBatch.fromBatch(
                Stream(
                    name = "Other\n1080p",
                    description = "🎬 A Show (2020)\n📄 A.Show.S03E05.1080p.WEB-DL.mkv\n💾 1.41 GB",
                    infoHash = HASH,
                ),
            ),
        )
    }

    @Test
    fun aPictureOnEitherLineMeansTheLinesAreNotTorrentAndFile() {
        fun read(description: String, filename: String? = null) = StreamBatch.fromBatch(
            Stream(
                name = "Other\n1080p",
                description = description,
                infoHash = HASH,
                behaviorHints = filename?.let { StreamHints(filename = it) },
            ),
        )
        assertFalse("first", read("🎬 A Show S03\nA.Show.S03E05.1080p.WEB-DL.mkv\n💾 1.41 GB"))
        assertFalse("second", read("A Show S03\n📄 A.Show.S03E05.1080p.WEB-DL.mkv\n💾 1.41 GB"))
        assertTrue("neither", read("A Show S03\nA.Show.S03E05.1080p.WEB-DL.mkv\n💾 1.41 GB"))
        assertFalse(
            "second, with a file name",
            read("A Show S03\n📄 A.Show.S03E05.1080p.WEB-DL.mkv\n💾 1.41 GB", "A Show S03E05.mkv"),
        )
    }

    @Test
    fun twoSuchLinesOfASourceThatIsNotATorrentDoNotMakeABatch() {
        assertFalse(
            StreamBatch.fromBatch(
                Stream(
                    name = "Other\n1080p",
                    description = "A Show\nA.Show.S03E05.1080p.WEB-DL.mkv\n1.41 GB",
                ),
            ),
        )
    }

    @Test
    fun anAddonThatWritesTheTwoLinesInItsDescriptionIsReadTheSameWay() {
        assertTrue(
            StreamBatch.fromBatch(
                Stream(
                    name = "Other\n1080p",
                    description = "[Group] A Show Season 3 [1080p]\n[Group] A Show - S03E05 [1080p].mkv\n💾 1.41 GB",
                    infoHash = HASH,
                ),
            ),
        )
    }

    @Test
    fun aSeasonsCodeBesideAnOvaBringsItAlongOnlyWhenJoinedToItOrToAnother() {
        fun fromBatch(name: String) = torrentio(listOf(name, "[Group] A Show - OVA.mkv"))
        assertFalse(fromBatch("[Group] A Show S01 OVA [1080p]"))
        assertFalse(fromBatch("[Group] A Show S2 OVA (S2) [1080p]"))
        assertTrue(fromBatch("[Group] A Show S01 & OVA [1080p]"))
        assertTrue(fromBatch("[Group] A Show OVA (S1 S2) [1080p]"))
    }

    @Test
    fun anAddonThatKeepsTheCommasInATorrentsNameIsReadByThemToo() {
        fun read(name: String, file: String) = StreamBatch.fromBatch(
            Stream(
                name = "Other\n1080p",
                description = "$name\n$file\n💾 1.41 GB",
                infoHash = HASH,
            ),
        )
        assertTrue(read("[Group] A Show TV, OVA [1080p]", "[Group] A Show - 05 [1080p].mkv"))
        assertTrue(read("[Group] A Show OVA, Movies [1080p]", "[Group] A Show - OVA.mkv"))
        assertTrue(read("[Group] A Show OVA 1, 2 [1080p]", "[Group] A Show - OVA 2.mkv"))
        assertTrue(read("A Show 1ª  e OVA [Legendado]", "A Show - 05 [Legendado].mkv"))
        assertFalse(read("[Group] A Show - 05 - 12, The Return [1080p]", "[Group] A Show - 05 [1080p].mkv"))
        assertTrue(torrentio(listOf("[Group] A Show - 05 - 12, The Return [1080p]", "[Group] A Show - 05.mkv")))
    }

    @Test
    fun bothFilenameHintsIdentifyAnEpisodeInsideASeasonTorrent() {
        assertTrue(
            "filename",
            StreamBatch.fromBatch(
                Stream(
                    title = "Chainsaw Man S01",
                    infoHash = HASH,
                    behaviorHints = StreamHints(filename = "Chainsaw Man S01E05.mkv"),
                ),
            ),
        )
        assertTrue(
            "fileName",
            StreamBatch.fromBatch(
                Stream(
                    title = "Chainsaw Man S01",
                    infoHash = HASH,
                    behaviorHints = StreamHints(fileName = "Chainsaw Man S01E05.mkv"),
                ),
            ),
        )
    }

    @Test
    fun animeEpisodeNotBatchCases() {
        val singleEpisodes = listOf(
            "[BudLightSubs] Jujutsu Kaisen S3 - 01 [1080p].mkv",
            "Jujutsu Kaisen S3 - 01 [1080p].rus.mkv",
            "[FortunaTV] Jujutsu Kaisen S3 - 01 (WEB-DL 1920×1080 ×264 AAC Rus + Jap).mkv",
            "jujutsu Kaisen S3 - 1 [1080p] [Latino - Castellano -Japones] [PrimerLatino].mkv",
            "[Group] Show S2 - 07v2 [720p].mkv",
        )
        for (filename in singleEpisodes) {
            assertFalse(filename, torrentio(listOf(filename), filename))
            assertFalse("$filename with file line", torrentio(listOf(filename, filename), filename))
        }

        val seasonPacks = listOf(
            "[Group] Jujutsu Kaisen S3 [1080p]",
            "[Group] Jujutsu Kaisen S3 - 01 ~ 12 [1080p]",
            "[Group] Jujutsu Kaisen S3 - 01 to 12 [1080p]",
            "[Group] Jujutsu Kaisen S3 - 1080p WEB-DL",
            "Jujutsu.Kaisen.S03.COMPLETE.1080p.WEB-DL",
        )
        val epFile = "[Group] Jujutsu Kaisen S3 - 01 [1080p].mkv"
        for (pack in seasonPacks) {
            assertFalse("$pack alone", torrentio(listOf(pack)))
            assertTrue("$pack with episode file", torrentio(listOf(pack, epFile), epFile))
        }
    }
}
