package app.harbor.android.data

import app.harbor.android.data.StreamSound.Mark
import app.harbor.android.data.StreamSound.Sound
import app.harbor.android.ui.DubSub
import app.harbor.android.ui.streamDubSub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Exact port of PC tests/stream-sound-languages.test.ts and streamDubSub checks from picker-dub-mark.test.tsx. */
class StreamSoundTest {
    private data class Row(
        val title: String,
        val filename: String? = null,
        val mark: Mark?,
        val spoken: List<String>,
    )

    private fun torrentio(title: String, filename: String? = null): Sound =
        StreamSound.read(
            Stream(
                name = "Torrentio\n1080p",
                title = title,
                behaviorHints = filename?.let { StreamHints(filename = it) },
            ),
        )

    private fun read(
        name: String? = null,
        title: String? = null,
        description: String? = null,
        filename: String? = null,
        fileName: String? = null,
    ): Sound = StreamSound.read(
        Stream(
            name = name,
            title = title,
            description = description,
            behaviorHints = if (filename != null || fileName != null) {
                StreamHints(filename = filename, fileName = fileName)
            } else {
                null
            },
        ),
    )

    private fun sound(title: String, filename: String? = null): Sound = torrentio(title, filename)

    companion object {
        private const val STATS = "\n👤 4 💾 700 MB ⚙️ NyaaSi"
        private const val FORTUNA =
            "Магическая битва / Jujutsu Kaisen [S03] (2026) WEB-DL 1080p от FortunaTV | D | Force Media\n[FortunaTV] Jujutsu Kaisen S3 - 05 (WEB-DL 1920x1080 x264 AAC Rus + Jap).mkv\n👤 22 💾 1.4 GB ⚙️ Rutracker\n🇷🇺"
        private const val SUBTITLES =
            "Arabic, English, French, German, Italian, Portuguese (Portuguese - Brazilian), Russian, Spanish (- Spanish[ESP]), Spanish (- Spanish[LAT])"
    }

    private fun pengu(lists: String, countries: String, kind: String): Sound = read(
        name = "🚀 FHD",
        description = listOf(
            "1080pHLS1080phls|^|.pad-Anikoto",
            "🎬 Black Clover - Episode 10 • S02E10",
            "🎞 1080p • HLS | 🔗 WEB",
            lists,
            countries,
            "💻 Web Link 🔍 Anikoto · $kind",
        ).joinToString("\n"),
    )

    @Test
    fun whatASourceSaysOfItsSoundRowsAndWritten() {
        val rows = listOf(
            // Jujutsu Kaisen S3E05
            Row(
                title = "Jujutsu Kaisen - S03 - Complete - 2160p HDR Ai 2.0 DualDub + MultiSubs MKV -Mesc\nJujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc/Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc.mkv\n👤 83 💾 1.38 GB ⚙️ ThePirateBay\nMulti Subs / 🇬🇧 / 🇷🇺 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇨🇳 / 🇫🇷 / 🇩🇪 / 🇸🇦 / 🇻🇳 / 🇮🇩 / 🇲🇾 / 🇹🇭",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai U2.0 Multi MKV Ver2 -Mesc\nJujutsu Kaisen - S03E05 - Passion - 2160p HDR Ai Upscale -Mesc.mkv\n👤 7 💾 1.38 GB ⚙️ ThePirateBay\nDubbed / Multi Audio",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu Kaisen - 52 UHDRip\n👤 0 💾 1.36 GB ⚙️ NyaaSi",
                filename = "video.mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "[Feibanyama] JUJUTSU KAISEN S03E05 [IQIYI WebRip 2160p HEVC OPUS Multi-Subs]\n👤 29 💾 698.89 MB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇷🇺 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇲🇽 / 🇨🇳 / 🇫🇷 / 🇩🇪 / 🇸🇦 / 🇻🇳 / 🇮🇩 / 🇲🇾 / 🇹🇭",
                filename = "[Feibanyama] JUJUTSU KAISEN S3 - 05 [IQIYI WebRip 2160p HEVC OPUS Multi-Subs].mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "[Earendur] Jujutsu Kaisen - S03E05 - Passion (2160p Upscaled HEVC Dual-Audio) [Multi-Subs].mkv\n👤 8 💾 2.05 GB ⚙️ TokyoTosho\nDubbed / Multi Subs / Dual Audio / 🇬🇧 / 🇷🇺 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇲🇽 / 🇨🇳 / 🇫🇷 / 🇩🇪 / 🇸🇦 / 🇮🇩 / 🇲🇾 / 🇹🇭",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu.Kaisen.S03E05.Passion.2160p.WEB-DL.Dual.AUDIO.x265.Eng.Subs-AniMeitantei\n👤 0 💾 744.48 MB ⚙️ nekoBT\nDubbed / Dual Audio / 🇬🇧 / 🇷🇺 / 🇫🇷 / 🇩🇪",
                filename = "Jujutsu.Kaisen.S03E05.Passion.2160p.WEB-DL.Dual.AUDIO.x265.Eng.Subs.AniMeitantei.mkv",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[ToonsHub] Jujutsu Kaisen S03E05 1080p NF WEB-DL AAC2.0 H.264 (Multi-Subs)\n👤 400 💾 1005.37 MB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇰🇷 / 🇨🇳 / 🇻🇳 / 🇮🇩 / 🇲🇾 / 🇹🇭",
                filename = "Jujutsu.Kaisen.S03E05.Fever.1080p.NF.WEB-DL.JPN.AAC2.0.H.264.MSubs-ToonsHub.mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[SubsPlease] Jujutsu Kaisen - 52 (1080p) [70834558].mkv\n👤 313 💾 1.36 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "[Purple] Jujutsu Kaisen (2020) - S03 - The Culling Game Part 1 (BD 1080p HEVC x265 Opus 2.0) [Dual-Audio] | Jujutsu Kaisen: Shimetsu Kaiyuu Zenpen | 呪術廻戦 死滅回游 前編\n[Purple] JUJUTSU KAISEN - S03E05 (BD 1080p HEVC Opus 2.0).mkv\n👤 146 💾 4.13 GB ⚙️ NyaaSi\nDubbed / Dual Audio",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Магическая битва: Смертельная миграция / Jujutsu Kaisen: Shimetsu Kaiyuu - Zenpen / Sorcery Fight: The Culling Game / JJK 3rd Season (ТВ-3 часть 1) [TV] [12 из 12] [RUS(ext) JAP+Sub] [2026 WEB-DL] [1080p]\n[BudLightSubs] Jujutsu Kaisen S3 - 05 [1080p].mkv\n👤 114 💾 1.37 GB ⚙️ Rutracker\n🇷🇺",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[Xspitfire911] Jujutsu Kaisen S01 >S03+FILM BDRIP 1080p X265 10b…\nJujutsu Kaisen S03/[Xspitfire911] Jujutsu Kaisen S03E05 BDRIP 1080p X265 10bit VOSTFR.mkv\n👤 111 💾 618.13 MB ⚙️ TorrentGalaxy\n🇫🇷",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "JUJUTSU.KAISEN.S03E05.Passion.1080p.CR.WEB-DL.ENG.ITA.JAP.H264-kARiDo\n👤 95 💾 1.47 GB ⚙️ ilCorSaRoNeRo\n🇬🇧 / 🇮🇹",
                filename = "JUJUTSU.KAISEN.S03E05.Passion.1080p.CR.WEB-DL.ENG.ITA.JAP.H264-kARiDo.mkv",
                mark = Mark.Dual,
                spoken = listOf("English", "Italian", "Japanese"),
            ),
            Row(
                title = "[Anime Time] Jujutsu Kaisen (Episodes 3 4 5 (Fixed) 12) [BD] [Dual Audio][1080p][HEVC 10bit x265][OPUS][Eng Sub] [Batch]\nJujutsu Kaisen - S03E05 - Passion.mkv\n👤 67 💾 697.52 MB ⚙️ NyaaSi\nDubbed / Dual Audio / 🇬🇧",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[Yameii] Jujutsu Kaisen - S03E05 [English Dub] [CR WEB-DL 1080p H264 AAC] [DB29B3C5] (Jujutsu Kaisen: Shimetsu Kaiyuu Zenpen | The Culling Game Part 1 | Season 3 | S3)\n👤 38 💾 1.36 GB ⚙️ NyaaSi\nDubbed / 🇬🇧",
                filename = "[Yameii] Jujutsu Kaisen - S03E05 [English Dub] [CR WEB-DL 1080p H264 AAC] [DB29B3C5].mkv",
                mark = Mark.Dub,
                spoken = listOf("English"),
            ),
            Row(
                title = "[SonicMaster] Jujutsu Kaisen Season 3 (BD 1080p HEVC) [Multi-Audio] [Multi-Sub]\n[SonicMaster] JUJUTSU KAISEN - S03E05 (BD 1080p HEVC Multi-Language).mkv\n👤 35 💾 5.95 GB ⚙️ NyaaSi\nDubbed / Multi Audio / Multi Subs / 🇬🇧 / 🇷🇺 / 🇵🇹 / 🇪🇸 / 🇲🇽 / 🇨🇳 / 🇹🇼 / 🇫🇷 / 🇩🇪 / 🇵🇱",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu Kaisen S03 2026 WEB-DL 1080p x265 DUAL 2.0\nJujutsu Kaisen S03E05 WEB-DL 1080p x265 DUAL 2.0.mkv\n👤 29 💾 765.64 MB ⚙️ BluDV\nDubbed / Dual Audio / 🇵🇹",
                mark = Mark.Dual,
                spoken = listOf("Portuguese"),
            ),
            Row(
                title = "Магическая битва: Смертельная миграция / Jujutsu Kaisen: Shimetsu Kaiyuu - Zenpen / Sorcery Fight: The Culling Game / JJK 3rd Season (ТВ-3 часть 1) [TV] [12 из 12] [RUS(int) ENG JAP+Sub] [2026 BDRemux] [1080p]\n[SonicMaster] Jujutsu Kaisen S3EP05 (BDRemux 1920x1080 AVC).mkv\n👤 27 💾 6.35 GB ⚙️ Rutracker\n🇬🇧 / 🇷🇺",
                mark = Mark.Dual,
                spoken = listOf("Russian", "English", "Japanese"),
            ),
            Row(
                title = "Магическая битва / Jujutsu Kaisen [S03] (2026) WEB-DL 1080p от FortunaTV | D | Force Media\n[FortunaTV] Jujutsu Kaisen S3 - 05 (WEB-DL 1920x1080 x264 AAC Rus + Jap).mkv\n👤 24 💾 1.4 GB ⚙️ Rutor\n🇷🇺",
                mark = Mark.Dual,
                spoken = listOf("Russian", "Japanese"),
            ),
            Row(
                title = "[Z-A] Jujutsu Kaisen - S03E05 (WEB 1080p AAC)\n👤 19 💾 1.46 GB ⚙️ nekoBT\n🇲🇽",
                filename = "[Z-A] Jujutsu Kaisen - S03E05 (WEB 1080p AAC) [87EA246F].mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "[ToonsHub] Jujutsu Kaisen S03E05 1080p AMZN WEB-DL DDP2.0 H.264 (English-Sub)\n👤 13 💾 724.2 MB ⚙️ NyaaSi",
                filename = "Jujutsu.Kaisen.S03E05.1080p.AMZN.WEB-DL.JPN.DDP2.0.H.264.ESub-ToonsHub.mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "JUJUTSU KAISEN S03E05 VOSTFR 1080p WEB x264 AAC -Tsundere-Raws (CR).mkv\n👤 11 💾 1.35 GB ⚙️ Torrent9\n🇫🇷",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu.Kaisen.S03E05.MULTi.1080p.WEB.x264-AMB3R\n👤 10 💾 1.4 GB ⚙️ EXT\nDubbed / Multi Audio",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[Breeze] JUJUTSU KAISEN S03E05 [1080p AV1] (weekly)\n👤 9 💾 608.22 MB ⚙️ NyaaSi\n🇬🇧 / 🇷🇺 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇲🇽 / 🇨🇳 / 🇫🇷 / 🇩🇪 / 🇸🇦 / 🇮🇩 / 🇲🇾 / 🇹🇭",
                filename = "JUJUTSU.KAISEN.S03E05.1080p.CR.WEBRip.AAC2.0.AV1-Breeze.mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Магическая битва / Jujutsu Kaisen [S03] (2026) WEBRip 1080p | AniPlague\n[AniPlague] Jujutsu Kaisen Shimetsu Kaiyuu Zenpen - 05.mkv\n👤 8 💾 1.41 GB ⚙️ Rutor\n🇷🇺",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "JUJUTSU KAISEN S03E52 DUBBED 1080p WEB H264-SKYANiME\n👤 3 💾 1.37 GB ⚙️ EZTV\nDubbed / 🇬🇧",
                filename = "jujutsu.kaisen.s03e52.dubbed.1080p.web.h264-skyanime[EZTVx.to].mkv",
                mark = Mark.Dub,
                spoken = listOf("English"),
            ),
            Row(
                title = "Jujutsu Kaisen (2020) [tmdbid-95479]\nSeason 01/Jujutsu Kaisen - S01E52 - Pasión - [WEB-DL-1080p][Dolby Digital Plus 2.0][x264] - [spa, eng, jpn] - LasCositas.mkv\n👤 2 💾 1.53 GB ⚙️ EXT\n🇬🇧 / 🇪🇸",
                mark = Mark.Dual,
                spoken = listOf("Spanish", "English", "Japanese"),
            ),
            Row(
                title = "JUJUTSU.KAISEN.S03E05.SUBFRENCH.1080p.CR.WEB.x264.AAC-Tsundere-Raws\n👤 2 💾 1.35 GB ⚙️ EXT\n🇫🇷",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "JUJUTSU.KAISEN.S03E52.DUBBED.1080p.WEB.H264-SKYANiME\n👤 1 💾 1.37 GB ⚙️ ThePirateBay\nDubbed",
                filename = "jujutsu.kaisen.s03e52.dubbed.1080p.web.h264-skyanime.mkv",
                mark = Mark.Dub,
                spoken = emptyList(),
            ),
            Row(
                title = "[SonicMaster] Jujutsu Kaisen S03E01-E12 [Cantonese Dub] (WEB-DL 1080p VP9 Opus)\n[SonicMaster] Jujutsu Kaisen - S03E05 (WEB-DL 1080p VP9 Opus).mkv\n👤 0 💾 117.78 MB ⚙️ EXT\nDubbed",
                mark = Mark.Dub,
                spoken = listOf("Chinese"),
            ),
            Row(
                title = "[Kaizen] Jujutsu Kaisen S3 52 (WEB)\n👤 2 💾 1.5 GB ⚙️ NyaaSi",
                filename = "[Kaizen] Jujutsu Kaisen S3 52 (WEB).mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujustsu Kaisen (Serie Anime) 03x05 Lat\n👤 2 💾 127.22 MB ⚙️ Cinecalidad\n🇲🇽",
                mark = Mark.Dub,
                spoken = listOf("Spanish (Latin America)"),
            ),
            // Chainsaw Man S1E05
            Row(
                title = "[SubsPlease] Chainsaw Man - 05 (1080p) [16CC6267].mkv\n👤 35 💾 1.36 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "ChainsawMan.S01E01-11.JAP.SUB-ITA.MaDCReW-STrEaM.MaDTiA91\nChainsawMan.S01E05.JAP.SUB-ITA.MaDCReW.@MaDTiA91.mp4\n👤 0 💾 241.38 MB ⚙️ 1337x\n🇮🇹",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "Chainsaw Man S01 COMPLETE 1080p 10Bit BluRay MULTI AUDIO Hindi ENG JAP x265 HEVC MSub [ProtonMovies]\nChainsaw Man S01E05 [Bluray 1080p x265 10bit] [Multi Audio] ESub.mkv\n👤 46 💾 426.03 MB ⚙️ 1337x\nDubbed / Multi Audio / Multi Subs / 🇬🇧 / 🇮🇳",
                mark = Mark.Dual,
                spoken = listOf("Hindi", "English", "Japanese"),
            ),
            Row(
                title = "[MΔD MΔX] Chainsaw Man S01 (2022) HYBRID 1080p 10BITS JPN BDRip AV1 MULTi [ Japanese + GBR BD English + Org Unt. CR Hindi ] ESUBS\nChainsaw Man S01EP05 - Gun Devil HYD 1080p 10BITS SDR JPN BDRip AV1 MULTi [ Japanese + GBR BD English + Org Unt. CR Hindi ] ESUBS — MΔD MΔX.mkv\n👤 1 💾 480.56 MB ⚙️ nekoBT\nDubbed / Multi Audio / 🇬🇧 / 🇮🇳",
                mark = Mark.Dual,
                spoken = listOf("Japanese", "English", "Hindi"),
            ),
            Row(
                title = "[Salieri] Chainsaw Man S1 - BD (1080p) (HDR) [Dual Audio]\n[Salieri] Chainsaw Man - 05 (1080p) (HDR) [Dual Audio].mkv\n👤 31 💾 1.84 GB ⚙️ NyaaSi\nDubbed / Dual Audio",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            // My Hero Academia S1E01
            Row(
                title = "[Majasato]MyHeroAcademia_S1_Vol1[German+Japanese_Dual_Audio][EP_1-5][DVD]\n01_Izuku Midoriya-Origin.mkv\n👤 0 💾 746.16 MB ⚙️ TorrentGalaxy\nDubbed / Dual Audio / 🇩🇪",
                mark = Mark.Dual,
                spoken = listOf("German", "Japanese"),
            ),
            // Breaking Bad S3E07
            Row(
                title = "Breaking Bad S03e01-13 [1080p Ita Eng Spa h265 10bit SubS][MirCrewRelease] 2ndREPACK byMe7alh\nBreaking.Bad.S03e07.Ita.Eng.Spa.1080p.h265.SubS-Me7alh.mkv\n👤 17 💾 931.62 MB ⚙️ TorrentGalaxy\n🇬🇧 / 🇮🇹 / 🇪🇸",
                mark = Mark.Dual,
                spoken = listOf("Italian", "English", "Spanish"),
            ),
            Row(
                title = "Breaking Bad Saison 3 FRENCH - VOSTFR HDlight 1080p HDTV\nBreaking Bad - S03E07 [1080p] MULTi Bluray x264-PopHD.mkv\n👤 2 💾 1.19 GB ⚙️ Torrent9\nMulti Audio / 🇫🇷",
                mark = Mark.Dual,
                spoken = listOf("French"),
            ),
            Row(
                title = "Breaking.Bad.1.2.3.4.5.Temporada.2008a2012.720p.Dublado\nBreaking.Bad.3.Temporada.2010.720p.Dub-FLIXFILMESONLINE.COM/7 - One Minute.mp4\n👤 2 💾 484.76 MB ⚙️ MagnetDL\n🇵🇹",
                mark = Mark.Dub,
                spoken = listOf("Portuguese"),
            ),
            // Dune: Part Two
            Row(
                title = "Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR.H.265-FLUX[TGx]\n👤 609 💾 29.26 GB ⚙️ TorrentGalaxy",
                filename = "Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR.H.265-FLUX.mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Дюна: Часть вторая / Dune: Part Two [2024 UHD BDRemux 2160p HDR10 Dolby Vision] 4x Dub (Bravo Records Georgia RHS Jaskier HDrezka) + 3x MVO + AVO (Юрий Сербин) + VO + Dub Ukr + Sub Rus Ukr Eng Multi 4 + Original Eng\n👤 463 💾 69.35 GB ⚙️ Rutracker\nMulti Audio / 🇬🇧 / 🇷🇺 / 🇺🇦",
                filename = "Dune.Part.Two.2024.2160p.UHD.BDREMUX.HDR.DV.HEVC-Нечипорук.mkv",
                mark = Mark.Dual,
                spoken = listOf("Ukrainian", "English"),
            ),
            Row(
                title = "Дюна: Часть вторая / Dune: Part Two [2024 WEB-DL 2160p HDR10+ Dolby Vision] Dub (Bravo Records Georgia RHS Jaskier HDrezka) + MVO (LostFilm 5.1 TVShows Jaskier) + AVO (Сербин Яроцкий) + (Ukr) + Original (Eng) + Sub (Rus Eng Ukr)\n👤 425 💾 34.82 GB ⚙️ Rutracker\n🇬🇧 / 🇷🇺 / 🇺🇦",
                filename = "Dune.Part.Two.2024.2160p.WEB-DL.DV.HDR.H.265.DDP5.1.Atmos.Rus.Dub.5.1.Gavrilla.mkv",
                mark = Mark.Dual,
                spoken = listOf("Ukrainian", "English", "Russian"),
            ),
            Row(
                title = "Dune.Part.Two.2024.MULTI.VFF.2160p.4KLight.DV.HDR10Plus.WEBRip.DDP.5.1.Atmos.x265-ESPER\n👤 58 💾 7.26 GB ⚙️ Torrent9\nMulti Audio / 🇫🇷",
                filename = "[ Torrent911.pm ] Dune.Part.Two.2024.MULTI.VFF.2160p.4KLight.DV.HDR10Plus.WEBRip.DDP.5.1.Atmos.x265-ESPER.mkv",
                mark = Mark.Dual,
                spoken = listOf("French"),
            ),
            Row(
                title = "Dune.Part.Two.2024.2160p.BluRay.REMUX.DV.HDR.ENG.LATINO.DDP5.1.H265.MP4-BEN.THE.MEN\n👤 26 💾 61.26 GB ⚙️ TorrentGalaxy\n🇬🇧 / 🇲🇽",
                filename = "Dune.Part.Two.2024.2160p.BluRay.REMUX.DV.HDR.ENG.LATINO.DDP5.1.H265.MP4-BEN.THE.MEN.mp4",
                mark = Mark.Dual,
                spoken = listOf("English", "Spanish (Latin America)"),
            ),
            Row(
                title = "Dune Parte Due (2024) iTA-ENG.Bluray.2160p.HEVC.HDR.x265.mkv\n👤 15 💾 23.41 GB ⚙️ ilCorSaRoNeRo\n🇬🇧 / 🇮🇹",
                mark = Mark.Dual,
                spoken = listOf("Italian", "English"),
            ),
            Row(
                title = "Dune - Parte Due (2024) 2160p H265 HDR10 DV ITA TrueHD DA 7.1 ENG ITA AC3 5.1 Sub Ita Eng NUIta NUEng - Raffyone iDN_CreW\n👤 14 💾 11.52 GB ⚙️ ilCorSaRoNeRo\n🇬🇧 / 🇮🇹",
                filename = "Dune - Parte Due (2024) 2160p H265 HDR10 DV ITA TrueHD DA 7.1 ENG ITA AC3 5.1 Sub Ita Eng NUIta NUEng - Raffyone iDN_CreW.mkv",
                mark = Mark.Dual,
                spoken = listOf("Italian", "English"),
            ),
            Row(
                title = "Dune- Part Two (2024) 2160p 4K UHD HDR10 DV Blu-ray REMUX Dual Audio [Hindi English] ESub ~ RemuxDoc.mkv\n👤 4 💾 62.34 GB ⚙️ 1337x\nDual Audio / 🇬🇧 / 🇮🇳",
                filename = "Dune- Part Two (2024) 2160p 4K UHD HDR10 DV Blu-ray REMUX Dual Audio [Hindi + English] ESub ~ RemuxDoc.mkv",
                mark = Mark.Dual,
                spoken = listOf("Hindi", "English"),
            ),
            Row(
                title = "Dune Part Two (2024) 2160p UHD iT WEB-DL DV HDR Hindi 5.1 English DDPA.5.1x 265 MSub~FLUX - [ProTonMovies]\n👤 2 💾 30.01 GB ⚙️ 1337x\nMulti Subs / 🇬🇧 / 🇮🇳",
                filename = "Dune.Part.Two.2024.2160p.WEB-DL.DV.HDR.[Hindi.DDP5.1_English.DDPA5.1].H.265_(FLUX -Ionicboy).mkv",
                mark = Mark.Dual,
                spoken = listOf("Hindi", "English"),
            ),
            Row(
                title = "Dune: Part Two 2024 2160p WEBRip\n👤 330 💾 7.4 GB ⚙️ YTS",
                filename = "Dune.Part.Two.2024.2160p.4K.WEB.x265.10bit.AAC5.1-[YTS.MX].mkv",
                mark = null,
                spoken = emptyList(),
            ),
            // Words met on those lists that the first reading missed.
            Row(
                title = "[FrixySubs] Jujutsu Kaisen - S03E05 (52) [1080p CR WEB-DL H.264 AAC] [Napisy PL].mkv\n👤 2 💾 1.38 GB ⚙️ nekoBT\n🇵🇱",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Chainsaw Man (2022) S01 [1080p x265 10bit BD ENG AAC + SUBS]\nSeason 01/Chainsaw Man - S01E05 - GUN DEVIL.mkv\n👤 3 💾 616.95 MB ⚙️ TorrentGalaxy",
                mark = Mark.Dub,
                spoken = listOf("English"),
            ),
            Row(
                title = "Во все тяжкие / Breaking Bad / Сезон: 3 / Серии: 1-13 из 13 [2010 WEB-DL 2160p 4k] MVO (LostFilm FoxCrime) + DVO (Кубик в Кубе) + AVO (Юрий Сербин) + Original + Sub (Rus Eng)\nBreaking.Bad.S03E07.One.Minute.REPACK.2160p.AMZN.WEB-DL.DTS-HD.MA.5.1.SDR.HEVC.mkv\n👤 42 💾 9.46 GB ⚙️ Rutracker\n🇬🇧 / 🇷🇺",
                mark = Mark.Dub,
                spoken = emptyList(),
            ),
            Row(
                title = "듄 파트2 Dune Part Two 2024.1080p.KORSUB.WEBRip.H264.AAC\n👤 5 💾 3.58 GB ⚙️ TorrentGalaxy\n🇰🇷",
                filename = "듄 파트2 Dune Part Two,2024.1080p.KORSUB.WEBRip.H264.AAC.mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Chainsaw Man - S01E05 [1080p x264 AAC][English Subtitles]\n👤 0 💾 251.98 MB ⚙️ TorrentGalaxy",
                filename = "Chainsaw Man - S01E05 [1080p x264 AAC][English Subtitles].mp4",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Chainsaw Man S01 JAPANESE 1080p WEBRip AAC2 0 x264-MIXED\nchainsaw.man.s01e05.1080p.web.h264-senpai[eztv.re].mkv\n👤 15 💾 1.35 GB ⚙️ ThePirateBay",
                filename = "chainsaw.man.s01e05.1080p.web.h264-senpai[eztv.re].mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[Trix] Chainsaw Man - Season 1 (COMPLETE) [Dual Audio] [Multi Subs] (BD 720p AV1) - VOSTFR\n[Trix] Chainsaw Man S01E05 (BD 720p AV1) [8DEA92B3].mkv\n👤 21 💾 209.99 MB ⚙️ NyaaSi\nDubbed / Multi Subs / Dual Audio / 🇫🇷",
                filename = "[Trix] Chainsaw Man S01E05 (BD 720p AV1) [8DEA92B3].mkv",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            // Rows a second reader found misread (8 Dec)
            Row(
                title = "[Erai-raws] Chainsaw Man - 05 [1080p][Multiple Subtitle] [ENG][POR-BR][SPA-LA][SPA][ARA][FRE][GER][ITA][RUS]\n👤 7 💾 1.36 GB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇷🇺 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇲🇽 / 🇫🇷 / 🇩🇪 / 🇸🇦",
                filename = "[Erai-raws] Chainsaw Man - 05 [1080p][Multiple Subtitle][B21B9133].mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Chainsaw Man (2022) S01 FULL [JP-Dub] [Multi-Sub] [1080p WebDL H.265 AAC] [.mkv] caaboh\n[S01 E05] Chainsaw Man Season 1 Episode 05 GUN DEVIL.mkv\n👤 1 💾 614.29 MB ⚙️ TorrentGalaxy\nDubbed / Multi Subs",
                filename = "[S01 E05] Chainsaw Man Season 1 Episode 05 GUN DEVIL.mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[CameEsp] Chainsaw Man - 05 [1080p][ESP-LAT-ENG][mkv].mkv\n👤 2 💾 1.35 GB ⚙️ NyaaSi\n🇬🇧 / 🇪🇸 / 🇲🇽",
                filename = "[CameEsp] Chainsaw Man - 05 [1080p][ESP-LAT-ENG][mkv].mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Chainsaw Man Saison 1 FRENCH 1080p HDTV\nChainsaw Man - S01E05 - Le démon-flingues x265-Amen.mkv\n👤 6 💾 340.09 MB ⚙️ Torrent9\n🇫🇷",
                filename = "Chainsaw Man - S01E05 - Le démon-flingues x265-Amen.mkv",
                mark = Mark.Dub,
                spoken = listOf("French"),
            ),
            Row(
                title = "Chainsaw.Man.S01.COMPLETE.SPANiSH.1080p.CR.WEB-DL.x264-dem3nt3\nChainsaw.Man.S01E05.SPANiSH.1080p.CR.WEB-DL.x264-dem3nt3.mkv\n👤 4 💾 1.38 GB ⚙️ TorrentGalaxy\n🇪🇸",
                filename = "Chainsaw.Man.S01E05.SPANiSH.1080p.CR.WEB-DL.x264-dem3nt3.mkv",
                mark = Mark.Dub,
                spoken = listOf("Spanish"),
            ),
            Row(
                title = "[qiko] Chainsaw Man (WEB 1080p HEVC x265 10 bit) [EAC-3 2.0]\nSeason 01/Chainsaw Man (2022) - S01E05 - 005 - GUN DEVIL [HDTV-1080p][10bit][x265][EAC3 2.0][JA]-qiko.mkv\n👤 0 💾 680.7 MB ⚙️ NyaaSi",
                filename = "Chainsaw Man (2022) - S01E05 - 005 - GUN DEVIL [HDTV-1080p][10bit][x265][EAC3 2.0][JA]-qiko.mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "Chainsaw Man (2022) [S01-E05] [JP] [1080p] [H264] [MP4] Crunchyroll Anime\n👤 0 💾 1.35 GB ⚙️ TorrentGalaxy",
                filename = "[S01 E05] Chainsaw Man Season 1 Episode 05 GUN DEVIL.mp4",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[zza] Boku no Hero Academia V2 (S1-S4) [1080p.x265][multisubs:eng fre por spa][Vostfr]\nBoku no Hero Academia - S01/[zza] Boku no Hero Academia - S01 - 01 [1080p.x265].mkv\n👤 2 💾 270.43 MB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇵🇹 / 🇪🇸 / 🇫🇷",
                filename = "[zza] Boku no Hero Academia - S01 - 01 [1080p.x265].mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "[Rikudou] Boku no Hero Academia Season 1 [PT-BR+ENG+SPA] 1080p BD\nBoku no Hero Academia - 01.mkv\n👤 0 💾 1.16 GB ⚙️ NyaaSi\n🇬🇧 / 🇵🇹 / 🇪🇸",
                filename = "Boku no Hero Academia - 01.mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "[PuyaSubs!] Boku no Hero Academia S1 [Batch][1080p]\n[PuyaSubs!] Boku no Hero Academia - 01 [1080p][E004EAAE].mkv\n👤 0 💾 559.24 MB ⚙️ NyaaSi\n🇪🇸",
                filename = "[PuyaSubs!] Boku no Hero Academia - 01 [1080p][E004EAAE].mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "My Hero Academia Stagione 01 (2016) 1080p.H265.Flac.Ita.Jap.Sub.Ita.Eng.v2 [17.5GB] [stress]\nMy Hero Academia - 1x01 - Midoriya Izuku le origini - v2 by stress & sacchan.mkv\n👤 6 💾 1.35 GB ⚙️ ilCorSaRoNeRo\n🇬🇧 / 🇮🇹",
                filename = "My Hero Academia - 1x01 - Midoriya Izuku le origini - v2 by stress & sacchan.mkv",
                mark = Mark.Dual,
                spoken = listOf("Italian", "Japanese"),
            ),
            Row(
                title = "My Hero Academia Season 1 Complete (EngDub) 720p Download\n[DigiMaza] My Hero Academia Ep.01.mkv\n👤 11 💾 193.9 MB ⚙️ ThePirateBay",
                filename = "[DigiMaza] My Hero Academia Ep.01.mkv",
                mark = Mark.Dub,
                spoken = listOf("English"),
            ),
            Row(
                title = "My Hero Academia Integrale TRUEFRENCH HDTV 1080p 2016-2025\nMy.Hero.Academia.S01.FRENCH.1080p.WEBRip.CR.x265.10bits.AAC-Amen/My Hero Academia - S01E01 - Izuku Midoriya  Les origines x265-Amen.mkv\n👤 3 💾 350.55 MB ⚙️ Torrent9\n🇫🇷",
                filename = "My Hero Academia - S01E01 - Izuku Midoriya  Les origines x265-Amen.mkv",
                mark = Mark.Dub,
                spoken = listOf("French"),
            ),
            Row(
                title = "Моя геройская академия / Boku no Hero Academia / My Hero Academia (ТВ-1) [TV] [13 из 13] [RUS(ext) JAP+Sub] [2016 BDRip] [720p]\n[W] Boku no Hero Academia 01 [BDrip 1280x720 x264 Vorbis].mkv\n👤 9 💾 813.29 MB ⚙️ Rutracker\n🇷🇺 / 🇹🇷",
                filename = "[W] Boku no Hero Academia 01 [BDrip 1280x720 x264 Vorbis].mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "Jujutsu Kaisen S03E05 2026 1080p Viu WEB-DL H 264 AAC-ADWeb\n👤 4 💾 340.99 MB ⚙️ ThePirateBay\n🇨🇳",
                filename = "Jujutsu Kaisen S03E05 2026 1080p Viu WEB-DL H 264 AAC-ADWeb.mkv",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Dune.Part.Two.2024.PLSUB.HDR.2160p.WEB.DL.AC3-ChrisVPS.mkv\n👤 1 💾 23.71 GB ⚙️ BestTorrents\n🇬🇧 / 🇵🇱",
                filename = "Dune.Part.Two.2024.PLSUB.HDR.2160p.WEB.DL.AC3-ChrisVPS.mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Dune Part Two (2024) [3D.1080p.HOU.BDRip.AC3TrueHD.Atmos.x264] [Dubbing & Lektor & Napisy PL] by d666.mkv\n👤 2 💾 45.23 GB ⚙️ BestTorrents\n🇬🇧 / 🇵🇱",
                filename = "Diuna 2 - Dune Part Two (2024) [3D.1080p.HOU.BDRip.AC3TrueHD.Atmos.x264] [Dubbing & Lektor & Napisy PL] by d666.mkv",
                mark = Mark.Dub,
                spoken = listOf("Polish"),
            ),
            Row(
                title = "Dune.Part.Two.2024.FRENCH.FANSUB.1080p.WEBRip.x265.10bit.AAC-NBDY.mkv\n👤 1 💾 2.47 GB ⚙️ ThePirateBay\n🇫🇷",
                filename = "Dune.Part.Two.2024.FRENCH.FANSUB.1080p.WEBRip.x265.10bit.AAC-NBDY.mkv",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Breaking Bad PT-BR Legendado 720p\n3 Temporada/Breaking Bad S3 E7.avi\n👤 0 💾 349.69 MB ⚙️ MagnetDL\n🇵🇹",
                filename = "Breaking Bad S3 E7.avi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Breaking Bad.S03E07.Subtitulado.Esp.SC.avi\n👤 0 💾 272.23 MB ⚙️ ThePirateBay\n🇪🇸",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Breaking Bad (Complete Series 1-5 / PS3 Ready / No Subs)\ns3/Breaking.Bad.S03E07.mp4\n👤 0 💾 118.55 MB ⚙️ MagnetDL",
                filename = "Breaking.Bad.S03E07.mp4",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "Во все тяжкие / Breaking Bad [S03] (2010) BDRip-HEVC 1080p | D P P2\n07. Одна минута.mkv\n👤 16 💾 1.78 GB ⚙️ Rutor\n🇬🇧 / 🇷🇺",
                filename = "07. Одна минута.mkv",
                mark = Mark.Dub,
                spoken = listOf("English", "Russian"),
            ),
        )

        val written = listOf(
            Row(
                title = "Jujutsu Kaisen S03E05 1080p Dual Subs ENG JPN\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "Jujutsu Kaisen S03E05 1080p [Dual-Sub]\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "DAN DA DAN S01E05 1080p NF WEB-DL AAC2.0 H.264 (Multi-Subs)\n👤 9 💾 1 GB ⚙️ NyaaSi\nMulti Subs",
                filename = "DAN.DA.DAN.S01E05.1080p.NF.WEB-DL.JPN.AAC2.0.H.264.MSubs-ToonsHub.mkv",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[Anime Time] Jujutsu Kaisen (Episodes 3 4 5 12) [BD] [Dual Audio…\nJujutsu Kaisen - S03E05 - Passion.mkv\n👤 16 💾 691.94 MB ⚙️ TorrentGalaxy\nDubbed / Dual Audio",
                filename = "Jujutsu Kaisen - S03E05 - Passion.mkv",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[IceBlue] Boku no Hero Academia 01 - (Season 1) [Multi-Dub][Multi-Sub][Dublado] 1080p BD\n👤 0 💾 1.11 GB ⚙️ NyaaSi\nDubbed / Multi Audio / Multi Subs / 🇵🇹",
                filename = "Boku no Hero Academia S1 - 01.mkv",
                mark = Mark.Dual,
                spoken = listOf("Portuguese"),
            ),
            Row(
                title = "Breaking Bad (Integrale) VOSTFR + FRENCH 720p HDTV\nBreaking.Bad.S03.MULTi.VOSTFR+FRENCH.720p.BluRay.x264.mHD-GHoST/Breaking.Bad.S03E07.MULTi.VOSTFR+FRENCH.720p.BluRay.x264.mHD-GHoST.mkv\n👤 4 💾 673.47 MB ⚙️ Torrent9\nMulti Audio / 🇫🇷",
                filename = "Breaking.Bad.S03E07.MULTi.VOSTFR+FRENCH.720p.BluRay.x264.mHD-GHoST.mkv",
                mark = Mark.Dual,
                spoken = listOf("French"),
            ),
            Row(
                title = "Show S01E05 1080p WEB Dual Audio [Mul…\n👤 9 💾 1 GB ⚙️ NyaaSi\nDual Audio / Multi Subs / 🇬🇧",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Show S01E05 1080p [ENG-SPA-POR] Dubbed\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Dual,
                spoken = listOf("English", "Spanish", "Portuguese"),
            ),
            Row(
                title = "Show - 05 [1080p]\n👤 9 💾 1 GB ⚙️ NyaaSi",
                filename = "Show_-_05_[1080p]_[Dual_Audio].mkv",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "Breaking.Bad.S03E07.2010.1080P-Dual-Lat\n👤 9 💾 1 GB ⚙️ Cinecalidad\nDual Audio / 🇲🇽",
                mark = Mark.Dual,
                spoken = listOf("Spanish (Latin America)"),
            ),
            Row(
                title = "[1080p] The Italian Job (2003) BluRay\n👤 9 💾 1 GB ⚙️ YTS",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "05-1080P-.MKV.Chainsaw Man S01E01-05 WEB-DL 1080p DUAL 2.0\n👤 9 💾 1 GB ⚙️ TheRARBG\nDubbed / Dual Audio",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[Group] Dan Da Dan S01 - 05 [1080p] Fin\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "[Group] A Show - 05 [1080p] MAN DUB\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Dub,
                spoken = listOf("Chinese"),
            ),
            Row(
                title = "[Erai-raws] Chi - Chikyuu no Undou ni Tsuite - 05 [1080p][JPN]\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[Group] Dual! Parallel Trouble Adventure - 05 [480p]\n👤 9 💾 300 MB ⚙️ NyaaSi",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "[Group] A Show - 05 (JAP DUB) (ENG SUB) [1080p]\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = listOf("Japanese"),
            ),
            Row(
                title = "[Group] A Show - 05 [RAW] [No Subs] [1080p]\n👤 9 💾 1 GB ⚙️ NyaaSi",
                mark = null,
                spoken = emptyList(),
            ),
            Row(
                title = "A.Show.S01E05.1080p.WEB-DL.AAC.softsubs.eng\n👤 9 💾 1 GB ⚙️ ThePirateBay",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "A Show S01E05 1080p [Subs: ENG | ITA]\n👤 9 💾 1 GB ⚙️ ThePirateBay",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
            Row(
                title = "[Group] A Show - 05 [1080p][Dual Audio]\n👤 4 💾 700 MB ⚙️ NyaaSi\nDual Audio / 🇬🇧 / 🇫🇷 / 🇩🇪",
                mark = Mark.Dual,
                spoken = emptyList(),
            ),
            Row(
                title = "[Group] A Show - 05 [1080p][Dual Audio]\n👤 4 💾 700 MB ⚙️ NyaaSi\nDual Audio / 🇬🇧 / 🇫🇷",
                mark = Mark.Dual,
                spoken = listOf("English", "French"),
            ),
            Row(
                title = "[Group] A Show - 05 (1080p) [Dual Subs]\n👤 4 💾 700 MB ⚙️ NyaaSi",
                mark = Mark.Sub,
                spoken = emptyList(),
            ),
        )

        for (row in rows + written) {
            val label = row.title.substringBefore('\n').take(90)
            val result = torrentio(row.title, row.filename)
            assertEquals(label, Sound(row.mark, row.spoken), result)
        }
    }

    @Test
    fun otherAddonsNamesDescriptionsAndFileNamesAreReadToo() {
        assertEquals(
            Sound(Mark.Dual, listOf("Italian", "English")),
            read(name = "Addon\n1080p", description = "Show.S01E05.1080p.ITA.ENG.WEB-DL.mkv"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("English")),
            read(name = "Show S01E05 1080p Dual Audio", description = "🇬🇧"),
        )
        assertEquals(
            Sound(Mark.Dub, listOf("German")),
            read(name = "Addon", title = "Show S01 1080p", fileName = "Show.S01E05.1080p.GERMAN.WEB.mkv"),
        )
    }

    @Test
    fun wordsOfDubbingAndSubtitlesInOtherTonguesAndShapes() {
        fun of(title: String) = read(name = "Addon", title = title)
        assertEquals(Sound(Mark.Dub, listOf("Portuguese")), of("Show S01E05 1080p Dublado"))
        assertEquals(Sound(Mark.Dub, listOf("Spanish")), of("Show 1x05 1080p Doblado"))
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("Show S01E05 1080p WEB-DL JPN MSubs"))
        assertEquals(
            Sound(Mark.Sub, emptyList()),
            of("[Erai-raws] Show - 05 [1080p][Multiple Subtitle][ENG][POR-BR][SPA-LA]"),
        )
        assertEquals(
            Sound(Mark.Sub, emptyList()),
            of("[Erai-raws] Show - 05 [1080p][Multiple Subtitle] [ENG][POR-BR]"),
        )
        assertEquals(
            Sound(Mark.Sub, emptyList()),
            of("Show - 05 [1080p] (Multi-Subs) (ENG, SPA)"),
        )
        assertEquals(Sound(Mark.Dub, listOf("Hindi")), of("Show S01E05 1080p Hindi ESub"))
        assertEquals(Sound(Mark.Sub, emptyList()), of("Show S01E05 1080p WEB-DL Sub ENG SPA ITA"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("A.Show.S01E05.1080p.WEB.DualLanguages-GRP"))
    }

    @Test
    fun aDubsOwnWordNamesItsLanguageWhereNoOtherIsNamed() {
        fun of(title: String) = read(name = "Addon", title = title)
        fun dub(vararg langs: String) = Sound(Mark.Dub, langs.toList())
        assertEquals(dub("Spanish"), of("A Show - 05 [1080p] Doblado"))
        assertEquals(dub("Polish"), of("A Show - 05 [1080p] Lektor PL"))
        assertEquals(dub("Polish"), of("A.Show.S01E05.1080p.WEB-DL.LEKTOR-GRP"))
        assertEquals(dub("Spanish"), of("[Doblado] A Show - 05 [1080p]"))
        assertEquals(dub("Spanish (Latin America)"), of("Show 1x05 1080p Doblado Latino"))
        assertEquals(dub("Spanish"), of("Show 1x05 1080p Doblado Castellano"))
        assertEquals(dub("English"), of("A Show - 05 [1080p] Lektor ENG"))
        assertEquals(dub(), of("A Show - 05 [1080p] MVO"))
        assertEquals(dub(), of("El Doblado - 05 [1080p] Dubbed"))
        assertEquals(dub(), of("A Show - 05 - Lektorium [1080p] Dubbed"))
        assertEquals(dub(), of("A Show - 05 - Redoblado [1080p] Dubbed"))
        for (none in listOf("No Lektor", "No Doblado", "No-Lektor", "No.Doblado")) {
            assertEquals(none, Sound(null, emptyList()), of("A Show - 05 [1080p] $none"))
        }
        assertEquals(dub(), of("A Show - 05 [1080p] No Lektor [Dubbed]"))
        assertEquals("no 'No'", dub("Polish"), of("A Show - 05 - Inferno Lektor [1080p]"))
        assertEquals(
            dub("Polish"),
            of("A Show - 05 [1080p]\n🎧 Audio: Lektor | 📄 Subtitles: English"),
        )
    }

    @Test
    fun aDubsOwnWordNamesItsLanguageBesideJapanese() {
        fun of(title: String) = read(name = "Addon", title = title)
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "Spanish")), of("A Show - 05 [JPN] Doblado [1080p]"))
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "Polish")), of("A Show - 05 [1080p] Japanese + Lektor"))
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "English")), of("A Show - 05 [JPN][ENG] Lektor [1080p]"))
    }

    @Test
    fun besideADubsOwnWordAddonFlagsOnlySayWhichKindOfItsLanguage() {
        fun of(line: String) = read(
            name = "Torrentio\n1080p",
            title = "A Show S01E05 1080p Doblado\n👤 4 💾 700 MB\n$line",
        )
        fun dub(vararg langs: String) = Sound(Mark.Dub, langs.toList())
        assertEquals(dub("Spanish (Latin America)"), of("Dubbed / 🇲🇽"))
        assertEquals(dub("Spanish (Latin America)"), of("Dubbed / Multi Subs / 🇲🇽"))
        assertEquals(dub("Spanish", "Spanish (Latin America)"), of("Dubbed / 🇪🇸 / 🇲🇽"))
        assertEquals(dub("Spanish (Latin America)", "Spanish"), of("Dubbed / 🇲🇽 / 🇪🇸"))
        assertEquals(dub("Spanish"), of("Dubbed / 🇬🇧"))
        assertEquals(dub("Spanish"), of("Dubbed / 🇧🇷"))
        assertEquals(dub("Spanish (Latin America)"), of("Dubbed / 🇬🇧 / 🇲🇽"))
        assertEquals(dub("Spanish"), of("Dubbed / Multi Subs / 🇬🇧 / 🇲🇽"))
        assertEquals(
            dub("Polish"),
            read(
                name = "Torrentio\n720p",
                title = "Dune Part Two 2024 [720p.WEB-DL.XviD.AC3-azjatycki] [Lektor PL]\n👤 0 💾 3.72 GB ⚙️ BestTorrents\n🇬🇧 / 🇵🇱",
            ),
        )
    }

    @Test
    fun aFlagOfNoKnownLanguageAddsNothing() {
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            read(name = "Addon", title = "Show S01E05 DUBBED 1080p\n🇦🇶 / 🇬🇧"),
        )
    }

    @Test
    fun streamDubSubUsesStreamSoundForAnimeAndNullOtherwise() {
        val russian = Stream(name = "Torrentio\n1080p", title = FORTUNA)
        assertEquals(DubSub.Dual, streamDubSub(russian, anime = true))
        assertNull(streamDubSub(russian, anime = false))

        val plain = Stream(
            name = "Torrentio\n1080p",
            title = "Jujutsu Kaisen - 52 UHDRip 2160p x265\n👤 31 💾 1.36 GB ⚙️ NyaaSi",
        )
        assertNull("a size is no language", streamDubSub(plain, anime = true))

        val multiSub = Stream(
            name = "Torrentio\n1080p",
            title = "Chainsaw Man S01E05 1080p\n👤 12 💾 1.4 GB ⚙️ NyaaSi\nMulti Subs / 🇬🇧 / 🇮🇹 / 🇪🇸",
        )
        assertEquals(DubSub.Sub, streamDubSub(multiSub, anime = true))
        assertNull(streamDubSub(multiSub, anime = false))

        val dub = Stream(
            name = "Torrentio\n1080p",
            title = "[Yameii] Jujutsu Kaisen - S03E05 [English Dub] [1080p]",
        )
        assertEquals(DubSub.Dub, streamDubSub(dub, anime = true))
        assertNull(streamDubSub(dub, anime = false))

        val film = Stream(
            name = "Torrentio\n1080p",
            title = "A.Film.2020.1080p.BluRay.DUAL.ENG.JPN-GRP\n👤 12 💾 8.4 GB ⚙️ 1337x",
        )
        assertNull(streamDubSub(film, anime = false))
    }

    @Test
    fun aBareEpisodeNumberEndsTheShowsNameToo() {
        assertEquals(Sound(Mark.Dual, emptyList()), sound("[Group] A Show 05 Dual Audio 1080p$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("English")), sound("A Show Ep05 English Dub 1080p$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("Italian", "Japanese")), sound("A Show #05 ITA JPN$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Italian")), sound("[Group] A Show - 5 ITA$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("Italian", "Japanese")), sound("[Group] A Show 4K ITA JPN$STATS"))
        assertEquals(Sound(null, emptyList()), sound("[Group] Kaiju No 8 5.1 x264$STATS"))
        assertEquals(Sound(null, emptyList()), sound("[Group] A Show Part 1.5 Polish Edition - 05 [1080p]$STATS"))
        assertEquals(Sound(Mark.Dual, emptyList()), sound("[Group] A Show Seasons 1-3 Dual Audio$STATS"))
    }

    @Test
    fun torrentiosOwnWordsOfSoundCountWhereNamesSayNone() {
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            sound("A Show Dual Audio$STATS\nDual Audio / 🇬🇧 / 🇯🇵"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            sound("A Show$STATS\nDubbed / Multi Audio / 🇬🇧 / 🇯🇵"),
        )
        assertEquals(Sound(Mark.Dub, listOf("English")), sound("A Show$STATS\nDubbed / 🇬🇧"))
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), sound("A Show S01 [JP-Dub] 1080p$STATS\nDubbed / 🇬🇧"))
    }

    @Test
    fun aBracketOfTheShowsNameIsNoSound() {
        assertEquals(
            Sound(Mark.Sub, emptyList()),
            sound("[SubsPlease] Tokidoki Bosotto Russia-go de Dereru Tonari no Alya-san (Alya Sometimes Hides Her Feelings in Russian) - 05 (1080p)$STATS"),
        )
        assertEquals(Sound(null, emptyList()), sound("A Show (Polish Edition) S01E05 1080p$STATS"))
        assertEquals(Sound(Mark.Dual, emptyList()), sound("[Group] A Show [Dual Audio] - 05 [1080p]$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Italian")), sound("[Group] A Show (ITA) - 05 [1080p]$STATS"))
        assertEquals(
            Sound(Mark.Dub, listOf("Russian")),
            sound("My Hero Academia (ТВ-1) [TV] [13 из 13] [RUS(int)] [2016 HDTVRip] [720p]$STATS"),
        )
    }

    @Test
    fun aLineOfATitleOrFileUnderAPictureIsReadFromItsEpisodeOn() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(Sound(null, emptyList()), of("🎬 The Polish Spy S01E05 1080p"))
        assertEquals(Sound(null, emptyList()), of("📄 The.Polish.Spy.S01E05.1080p.WEB-DL.mkv"))
        assertEquals(Sound(Mark.Dual, listOf("Italian", "English")), of("📄 A.Show.S01E05.1080p.ITA.ENG.WEB-DL.mkv"))
    }

    @Test
    fun dualSubtitlesAreSubtitles() {
        for (words in listOf("Dual Subtitles", "Dual-Subbed", "CHS&ENG Dual-Subtitle")) {
            assertEquals(words, Sound(Mark.Sub, emptyList()), sound("A Show S01E05 1080p $words$STATS"))
        }
    }

    @Test
    fun subtitlesInManyLanguagesAreSubtitles() {
        fun of(words: String) = sound("A Show S01E05 1080p $words$STATS")
        for (words in listOf(
            "[Multi-Language Subs]",
            "[Dual Language Subs]",
            "Multi-Lang.Subs",
            "Multi Languages-Subbed",
            "Multi-Language Subtitles",
            "Multi-Language Subs: ENG, GER",
            "Subs: ENG, Dual Language Subs",
            "Multi-Language Subs (ENG, GER)",
            "[Dual Language Subs ENG+JPN]",
            "Multi-Languages.Subs.ENG.GER-GRP",
            "Subs: ENG Multi-Language Subs GER",
            "ENG Dual Language Subs",
        )) {
            assertEquals(words, Sound(Mark.Sub, emptyList()), of(words))
        }
        for (words in listOf("English Multi-Language Subs (GER, FRE)", "English Multi-Language Subs")) {
            assertEquals(words, Sound(Mark.Dub, listOf("English")), of(words))
        }
        assertEquals(Sound(Mark.Dub, listOf("English")), of("[Multi-Language Subs][ENG Dub]"))
        for (words in listOf(
            "Dual Audio Subs",
            "Multi Dub Subs",
            "Multi-Language ESubs",
            "Dual Language, Subs",
            "[Multi-Language] [Subs]",
            "[Multi-Language] [Subs ENG]",
            "Multi-LangSubs",
        )) {
            assertEquals(words, Sound(Mark.Dual, emptyList()), of(words))
        }
        for (words in listOf(
            "Dual Language Sub/Dub",
            "Dual-Language Sub & Dub",
            "Multi-Language Subbed & Dubbed",
            "Dual Sub/Dub",
        )) {
            assertEquals(words, Sound(Mark.Dual, emptyList()), of(words))
        }
    }

    @Test
    fun shortCodesThatAreWordsCountOnlyInCapitalsOrBesideAnotherLanguage() {
        assertEquals(Sound(null, emptyList()), sound("A Show S01E05 Por Favor 1080p$STATS"))
        assertEquals(Sound(null, emptyList()), sound("A Show S01E05 Fra Martino 1080p$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Portuguese")), sound("A Show S01E05 1080p POR$STATS"))
        assertEquals(Sound(null, emptyList()), sound("[Group] A Show - 12 FIN [1080p]$STATS"))
        assertEquals(Sound(null, emptyList()), sound("A Show S01E05 1080p WEB x264-MAN$STATS"))
        assertEquals(Sound(null, emptyList()), sound("A Show S01E05 1080p HUN$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("Hungarian", "English")), sound("A Show S01E05 1080p HUN ENG$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("Hungarian", "English")), sound("A Show S01E05 1080p HUN+ENG$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("English", "Hungarian")), sound("A Show S01E05 1080p ENG HUN$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Hungarian")), sound("A Show S01E05 1080p HUN DUB$STATS"))
    }

    @Test
    fun aReleaseThatSaysItHasNoSubtitlesOrNoDub() {
        assertEquals(Sound(null, listOf("Japanese")), sound("[Group] A Show - 05 [JPN][NoSubs]$STATS"))
        assertEquals(Sound(null, listOf("Japanese")), sound("[Group] A Show - 05 [JPN] [RAW]$STATS"))
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), sound("A Show - 05 No Dub JPN 1080p$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("English")), sound("A Show S01E05 1080p No Subs ENG$STATS"))
    }

    @Test
    fun aGroupOfSubtitlesMarksItsReleaseFromTheFilesLineToo() {
        fun pack(group: String) = "A Show S01 [1080p]\n$group A Show - 05 (1080p).mkv$STATS"
        assertEquals(Sound(Mark.Sub, emptyList()), sound(pack("[SubsPlease]")))
        assertEquals(Sound(null, emptyList()), sound(pack("[Judas]")))
    }

    @Test
    fun bracketsOfLanguagesSideBySideAreOneList() {
        val apart = sound("[Group] A Show - 05 [1080p][ESP][LAT][ENG]$STATS")
        assertEquals(sound("[Group] A Show - 05 [1080p][ESP-LAT-ENG]$STATS"), apart)
        assertEquals(Sound(null, emptyList()), apart)
        assertEquals(Sound(null, emptyList()), sound("[Group] A Show - 05 [1080p][ENG][POR-BR][SPA-LA]$STATS"))
        assertEquals(
            Sound(Mark.Dual, listOf("Italian", "English", "Spanish")),
            sound("[Group] A Show - 05 [ITA-ENG-SPA] Dual Audio$STATS"),
        )
    }

    @Test
    fun aSubtitleWordStopsAtItsBracket() {
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), sound("[Group] A Show - 05 [ENG-SUB] [JAP-DUB] [1080p]$STATS"))
    }

    @Test
    fun frenchWordsOfADub() {
        for (word in listOf("TRUEFRENCH", "VF")) {
            assertEquals(word, Sound(Mark.Dub, listOf("French")), sound("A Show S01E05 $word 1080p$STATS"))
        }
    }

    @Test
    fun eachNameOfAFilesPathIsReadOnItsOwn() {
        assertEquals(
            Sound(null, emptyList()),
            sound("DAN DA DAN Season 1 1080p\nDAN.DA.DAN.S01.1080p.NF.WEB-DL-ToonsHub/DAN DA DAN - S01E05.mkv$STATS"),
        )
    }

    @Test
    fun theTrackersLettersOfSound() {
        for (letters in listOf("A", "L", "P1", "D P A")) {
            assertEquals(
                letters,
                Mark.Dub,
                sound("A Show [S03] (2026) WEB-DL 1080p | $letters | Force Media$STATS").mark,
            )
        }
    }

    @Test
    fun aDubsFlagsCountUpToThree() {
        assertEquals(
            listOf("English", "Spanish", "Italian"),
            sound("A Show S01E05 DUBBED 1080p$STATS\n🇬🇧 / 🇪🇸 / 🇮🇹").languages,
        )
        assertEquals(
            emptyList<String>(),
            sound("A Show S01E05 DUBBED 1080p$STATS\n🇬🇧 / 🇪🇸 / 🇮🇹 / 🇫🇷").languages,
        )
    }

    @Test
    fun oneFlagBesideADubIsItsLanguageWhenSubtitlesAreOnlySaidToBeMany() {
        val german = Sound(Mark.Dub, listOf("German"))
        val unnamed = Sound(Mark.Dub, emptyList())
        val line = "\nDubbed / Multi Subs / 🇩🇪"
        assertEquals(german, sound("A Show - 05 [1080p]$STATS$line"))
        assertEquals(german, sound("A Show - 05 [1080p][Dubbed][Multi-Subs]$STATS$line"))
        for (many in listOf(
            "MSubs",
            "MultiSubs",
            "Multi.Subs",
            "Multi-Subs",
            "Multiple.Subtitle",
            "Multi-Language.Subs",
            "Multiple.Languages.Subtitle",
        )) {
            assertEquals(many, german, sound("A.Show.S01E05.DUBBED.1080p.WEB.$many-GRP$STATS$line"))
        }
        assertEquals(german, sound("A.Show.S01E05.DUBBED.1080p.BluRay.Multi-Subs-FraMeSToR$STATS$line"))
        assertEquals(unnamed, sound("A Show - 05 [1080p]$STATS$line / 🇫🇷"))
        assertEquals(
            unnamed,
            sound("[Trix] A Show - 05 [Dubbed] [Multi Subs] (BD 720p AV1) - VOSTFR$STATS\nDubbed / Multi Subs / 🇫🇷"),
        )
        assertEquals(unnamed, sound("A Show - 05 [Dubbed][Multi-Subs: GER][1080p]$STATS$line"))
        assertEquals(unnamed, sound("A Show - 05 [Dubbed][Multi-Subs - GER][1080p]$STATS$line"))
        assertEquals(unnamed, sound("A Show - 05 [Dubbed][Multi-Language Subs GER][1080p]$STATS$line"))
        assertEquals(unnamed, sound("A Show - 05 [1080p] Dubbed Ger Sub$STATS$line"))
        assertEquals(unnamed, sound("A.Show.S01E05.DUBBED.1080p.WEB.RomSubs-GRP$STATS$line"))
        assertEquals(unnamed, sound("A.Show.S01E05.DUBBED.1080p.WEB.ESub-GRP$STATS$line"))
        assertEquals(unnamed, sound("A Show - 05 [1080p][Dubbed][Dual-Subs]$STATS$line"))
        assertEquals(unnamed, sound("[PuyaSubs!] A Show - 05 [1080p][Dubbed]$STATS$line"))
        assertEquals(
            unnamed,
            sound("A Show S01 [1080p][Dubbed]\n[PuyaSubs!] A Show - 05 [1080p].mkv$STATS$line"),
        )
        assertEquals(german, sound("A Show - 05 [1080p][Dubbed][No Subs]$STATS$line"))
        assertEquals(unnamed, sound("[PuyaSubs!] A Show - 05 [1080p][Dubbed][RAW]$STATS$line"))
        assertEquals(
            Sound(Mark.Dub, listOf("French")),
            sound("Show MSubs VFF - 05 [1080p]$STATS\nDubbed / Multi Subs / 🇫🇷"),
        )
        assertEquals(
            Sound(Mark.Dual, emptyList()),
            sound("[ToonsHub] My Hero Academia S01E01 1080p NF WEB-DL DDP5.1 H.264 (Boku no Hero Academia Dual-Audio Multi-Subs)$STATS\nDubbed / Multi Subs / Dual Audio / 🇬🇧"),
        )
    }

    @Test
    fun moreEndsOfAShowsName() {
        for (title in listOf(
            "A Show E05 Dual Audio",
            "A Show 05v2 Dual Audio",
            "A.Show.05.Dual.Audio.WEB",
            "A.Show.05v2.Dual.Audio.1080p",
        )) {
            assertEquals(title, Sound(Mark.Dual, emptyList()), sound("$title$STATS"))
        }
    }

    @Test
    fun twoLanguagesJoinedByADashAreTwoARegionIsNot() {
        assertEquals(Sound(Mark.Dual, listOf("English", "Japanese")), sound("[Group] A Show - 05 [ENG-JP]$STATS"))
        assertEquals(Sound(Mark.Dual, listOf("Italian", "Japanese")), sound("[Group] A Show - 05 [ITA-JP] 1080p$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Portuguese")), sound("[Group] A Show - 05 [POR-BR] 1080p$STATS"))
    }

    @Test
    fun aLocaleTagIsOneLanguageAndALatinAmericanOneIsLatino() {
        val cases = listOf(
            Triple("[EN-GB][JA]", Mark.Dual, listOf("English", "Japanese")),
            Triple("[Dual Audio][EN-US][JA-JP]", Mark.Dual, listOf("English", "Japanese")),
            Triple("[FR-CA]", Mark.Dub, listOf("French")),
            Triple("[ZH-TW]", Mark.Dub, listOf("Chinese")),
            Triple("[ES-AR]", Mark.Dub, listOf("Spanish (Latin America)")),
            Triple("[ES-MX]", Mark.Dub, listOf("Spanish (Latin America)")),
            Triple("[SPA-LA]", Mark.Dub, listOf("Spanish (Latin America)")),
            Triple("[ES-419]", Mark.Dub, listOf("Spanish (Latin America)")),
            Triple("[ES-ES]", Mark.Dub, listOf("Spanish")),
        )
        for ((tag, mark, langs) in cases) {
            assertEquals(tag, Sound(mark, langs), sound("[Group] A Show - 05 $tag 1080p$STATS"))
        }
    }

    @Test
    fun anyLineUnderAPictureIsReadLikeANameWhenItHasAnEpisode() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(Sound(null, emptyList()), of("🎞️ DAN DA DAN S01E05 1080p WEB"))
        assertEquals(Sound(Mark.Dual, listOf("Italian", "English")), of("🔊 ITA ENG"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("🎬 A Show [Multi Audio] - 05"))
    }

    @Test
    fun aPicturesLineThatIsNoTitleIsReadWholeNumbersAndAll() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(Sound(Mark.Dual, listOf("English", "Japanese")), of("🌐 English | Japanese 📦 1.2 GB 👥 34"))
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "English")), of("🌐 Japanese + English • 4K"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("🔊 Dual Audio 📺 1080p"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("🗣️ Dual Audio · 2 tracks"))
    }

    @Test
    fun anAddonsListOfSubtitlesIsNoSound() {
        for (countries in listOf(
            "📄 SA / GB / FR / DE / IT / PT / RU / ES / Unknown",
            "📄 🇸🇦 / 🇬🇧 / 🇫🇷 / 🇩🇪 / 🇮🇹 / 🇵🇹 / 🇷🇺 / 🇪🇸 / Unknown",
        )) {
            assertEquals(
                countries,
                Sound(Mark.Sub, emptyList()),
                pengu("| 📄 Subtitles: $SUBTITLES, Unknown", countries, "Sub"),
            )
        }
    }

    @Test
    fun anAddonsListOfAudioIsTheSoundAndSubtitlesAfterItAreNot() {
        for (countries in listOf(
            "🗣 GB 📄 SA / GB / FR / DE / IT / PT / RU / ES",
            "🗣 🇬🇧 📄 🇸🇦 / 🇬🇧 / 🇫🇷 / 🇩🇪 / 🇮🇹 / 🇵🇹 / 🇷🇺 / 🇪🇸",
        )) {
            assertEquals(
                countries,
                Sound(Mark.Dub, listOf("English")),
                pengu("🎧 Audio: English | 📄 Subtitles: $SUBTITLES, English", countries, "Dub"),
            )
        }
    }

    @Test
    fun aLabelledListIsReadWhereverItStandsUnderAPictureOrNot() {
        fun of(description: String) = read(name = "Addon", description = description)
        val dub = Sound(Mark.Dub, listOf("English"))
        assertEquals(dub, of("Audio: English | Subtitles: $SUBTITLES"))
        assertEquals(dub, of("🎧 Audio: English\n📄 Subtitles: $SUBTITLES"))
        assertEquals(dub, of("📄 Subtitles: $SUBTITLES | 🎧 Audio: English"))
        assertEquals(Sound(Mark.Dub, listOf("Italian")), of("A.Show.S01E05.1080p.WEB-DL.mkv\nAudio: Italian"))
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "English")),
            of("Audio: Japanese, English | Subtitles: English, Spanish"),
        )
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("🎧 Audio: Japanese | 📄 Subtitles: English, Spanish"),
        )
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "English")), of("Audio:Japanese\nAudio:English"))
        assertEquals(
            Sound(Mark.Dub, listOf("Japanese")),
            of("🎬 A Show S01E05\n🔊 Audio:Japanese\n🔊 Audio:Dub"),
        )
    }

    @Test
    fun theLabelOfAListOfSubtitlesInItsOtherSpellings() {
        fun of(description: String) = read(name = "Addon", description = description)
        for (label in listOf("Subtitle", "Subs", "Sub", "SUBTITLES", "MultiSubs")) {
            assertEquals(label, Sound(Mark.Sub, emptyList()), of("$label: $SUBTITLES"))
        }
        assertEquals(Sound(Mark.Dub, listOf("English")), of("AUDIO: English | subs: $SUBTITLES"))
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("Audio: Japanese | Softsubs: English, Arabic (Egypt), Spanish"),
        )
    }

    @Test
    fun aLabelTakesTheWordBeforeItThatSaysHowMany() {
        fun of(description: String) = read(name = "Addon", description = description)
        for (label in listOf(
            "Multi-Subs",
            "Multi Subs",
            "Multi.Subs",
            "MultiSubs",
            "Dual-Subs",
            "Dual Subtitles",
            "Multi-Language Subs",
            "Dual Language Subtitles",
        )) {
            assertEquals(
                label,
                Sound(Mark.Sub, listOf("Japanese")),
                of("Audio: Japanese | $label: English, Spanish"),
            )
        }
        assertEquals(Sound(Mark.Dual, emptyList()), of("📝 Subtitles: English | Dual Audio: Yes"))
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            of("MultiAudio: English, Japanese | Subs: Spanish"),
        )
    }

    @Test
    fun aLabelCanStandApartFromItsColon() {
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            read(name = "Addon", description = "Audio : English | Subtitles : $SUBTITLES"),
        )
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            read(name = "Addon", description = "Audio    : Japanese\nSubtitles: English, French"),
        )
    }

    @Test
    fun aLabelCanEndWithTheSOfOneOrMore() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("Audio: Japanese | Subtitle(s): English, Spanish"))
        assertEquals(Sound(Mark.Dub, listOf("English")), of("🎧 Audio(s): English | 📄 Subtitle(s): Arabic, Spanish"))
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            read(name = "Addon", title = "[JPN] A Show - 05 [1080p] Audio(s): English"),
        )
    }

    @Test
    fun whereAListOfAudioNamesTheSoundNoOtherWordOfTheSourceDoes() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            of("🎬 A Show • S01E05 French Kiss\n🎧 Audio: English | 📄 Subtitles: Spanish"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("Italian", "English")),
            of("A.Show.S01E05.1080p.ITA.ENG.WEB-DL.mkv\n🔊 Audio: EAC3 5.1 | Subtitles: German"),
        )
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            of("[Group] A Show - 05 [JPN][1080p]\n🎧 Audio: English Dub | 📄 Subtitles: Spanish"),
        )
    }

    @Test
    fun aListOfSubtitlesInABracketEndsWithItsBracket() {
        fun of(title: String) = read(name = "Addon", title = title)
        assertEquals(Sound(Mark.Dual, emptyList()), of("[Group] A Show - 05 [1080p][Subs: Eng (SDH), Spa][Dual Audio]"))
        assertEquals(Sound(Mark.Dub, listOf("German")), of("[Group] A Show - 05 [1080p][Subs: Eng (SDH), Spa][German Dub]"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("A Show - 05 (Subs: Eng [SDH], Spa) Dual Audio [1080p]"))
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "English")),
            of("[Group] A Show - 05 [1080p][Audio: JPN, ENG][Subs: ENG, SPA]"),
        )
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("[Group] A Show - 05 [Subs: ENG] [1080p] [JPN]"))
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "German")),
            of("[Group] A Show - 05 [1080p][Subs: ENG, SPA][BD][JPN+GER]"),
        )
        assertEquals(Sound(Mark.Dub, emptyList()), of("[Subs: ENG] A Show - 05 [1080p] Dubbed"))
    }

    @Test
    fun aLabelOfAudioInABracketOfANameIsOneMoreBracketOfSound() {
        fun of(title: String) = read(name = "Addon", title = title)
        val dual = Sound(Mark.Dual, listOf("Japanese", "English"))
        assertEquals(dual, of("A Show - 05 [JPN] [Audio: AAC 2.0] [ENG]"))
        assertEquals(dual, of("[Group] A Show - 05 [JPN][Audio: AAC][ENG Dub]"))
        assertEquals(dual, of("[Group] A Show - 05 [1080p][Audio: JPN][ENG Dub]"))
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            of("[Group] A Show - 05 [1080p][ENG Dub][Audio: JPN]"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "German")),
            of("A Show - 05 (Audio: JPN, Subs: ENG) [German Dub]"),
        )
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("[Group] A Show - 05 [1080p][Audio: JPN][Multi-Subs: ENG, SPA, POR]"),
        )
        assertEquals(dual, of("[Audio: JPN, ENG] A Show - 05 [1080p]"))
        assertEquals(dual, of("[Group] A Show (Audio: JPN, ENG) - 05 [1080p]"))
        assertEquals(dual, of("[Group] A Show [Audio: Japanese 2.0, English 5.1] - 05 [1080p]"))
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("[AUDIO : JPN] A Show - 05 [1080p]"))
    }

    @Test
    fun aListOfSubtitlesEndsAtAWordOfSound() {
        fun of(title: String) = read(name = "Addon", title = title)
        val dual = Sound(Mark.Dual, emptyList())
        assertEquals(dual, of("A Show - 05 Subs: Eng Dual Audio 1080p"))
        assertEquals(dual, of("A Show - 05 [1080p] multisubs:eng fre por spa Dual Audio"))
        assertEquals(dual, of("[Group] A Show - 05 [1080p] Subs: ENG [Dual Audio]"))
        assertEquals(dual, of("[Group] A Show - 05 [1080p] Subtitles: ENG (Multi-Audio)"))
        assertEquals(dual, of("A Show - 05 Subs: Eng Dual Dub 1080p"))
        assertEquals(dual, of("A Show - 05 Subs: Eng Dual.Audio 1080p"))
        assertEquals(dual, of("[Group] A Show - 05 [1080p][Subs: Eng, Dual Audio]"))
        for (several in listOf(
            "Multi-Lang",
            "Multi-Language",
            "Multi Langs",
            "Dual Language",
            "Dual Audios",
            "MultiAudio",
            "DualDub",
        )) {
            assertEquals(several, dual, of("A Show - 05 [1080p] Subs: ENG $several"))
        }
        assertEquals(Sound(Mark.Sub, emptyList()), of("A Show - 05 [1080p] Subs: Eng, Individual Audio Commentary"))
        assertEquals(Sound(Mark.Dub, listOf("English")), of("A Show - 05 [1080p] Sub: Spanish English Dub"))
        assertEquals(Sound(Mark.Dub, emptyList()), of("A Show - 05 [1080p] Subs: Eng (SDH), Spa | Dubbed"))
        for (subtitles in listOf("Subs: Multi", "Subtitles: Dual", "Subs: Eng, Spa No Dub")) {
            assertEquals(subtitles, Sound(Mark.Sub, emptyList()), of("A Show - 05 [1080p] $subtitles"))
        }
    }

    @Test
    fun manyLanguagesRightAfterTheLabelAreHowManyTheSubtitlesAre() {
        fun of(title: String) = read(name = "Addon", title = title)
        for (subtitles in listOf(
            "Subs: Multi-Language",
            "Subtitles: Dual Language",
            "[Subs:MultiLang]",
            "Subs: (Multi-Language)",
            "Subs: Multi.Langs",
            "Multi-Subs: Multi-Language",
            "Subtitles: Multi-Language, English",
        )) {
            assertEquals(subtitles, Sound(Mark.Sub, emptyList()), of("A Show - 05 [1080p] $subtitles"))
        }
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            read(name = "Addon", description = "🎧 Audio: Japanese | 📄 Subtitles: Multi-Language, English"),
        )
        assertEquals(Sound(Mark.Dual, emptyList()), of("A Show - 05 [1080p] Subs: Multi-Language Dual Audio"))
        assertEquals(Sound(Mark.Dub, listOf("German")), of("A Show - 05 [1080p] Subs: Multi-Language German Dub"))
        for (snd in listOf(
            "Subs: Multi Audio",
            "Subs: Dual Dub",
            "Subs: Multi-Language Audio",
            "Subs: Multi-Languages Audio",
            "Subs: Multi-Lang.Dub",
            "Subs: Dual-Language-Dubbed",
            "Audio: Multi-Language | Subs: English",
        )) {
            assertEquals(snd, Sound(Mark.Dual, emptyList()), of("A Show - 05 [1080p] $snd"))
        }
        assertEquals(
            Sound(Mark.Dual, listOf("English")),
            of("A Show - 05 [1080p] Subs: Multi-Language Audio: English"),
        )
    }

    @Test
    fun aListEndsAtTheNextPictureWhereAnAddonStartsAnotherField() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "English")),
            of("📝 Subtitles: English · 🗣️ Languages: Japanese, English"),
        )
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("📝 Subtitles: English, Spanish · 🗣️ Languages: Japanese"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("Japanese", "English")),
            of("[Group] A Show - 05 [JPN][1080p]\n🔊 Audio: AAC 2.0 · 🌐 English"),
        )
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("🎧 Audio: Japanese 📄 English, Spanish"))
        assertEquals(Sound(Mark.Sub, emptyList()), of("📝 Subtitles: 🇬🇧 English, 🇪🇸 Spanish"))
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("🎧 Audio: Japanese 🌐 English, Spanish 💾 1.2 GB"),
        )
    }

    @Test
    fun aSignEndsAListOnlyWhereItIsDrawnAsAPicture() {
        fun of(description: String) = read(name = "Addon", description = description)
        for (picture in listOf("\u2B50", "\u2699\uFE0F", "\uD83D\uDDE3")) {
            assertEquals(
                picture,
                Sound(Mark.Sub, listOf("Japanese")),
                of("🎧 Audio: Japanese $picture English, Spanish"),
            )
        }
        val dual = Sound(Mark.Dual, listOf("English", "Japanese"))
        assertEquals(dual, of("🎧 Audio: English (Dolby®), Japanese | 📄 Subtitles: Spanish"))
        assertEquals(dual, of("🎧 Audio: English (DTS-HD MA™), Japanese | 📄 Subtitles: Spanish"))
        assertEquals(dual, of("🎧 Audio: English \u25B6 Japanese | 📄 Subtitles: Spanish"))
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            of("🎧 Audio: English \u25B6\uFE0F Japanese | 📄 Subtitles: Spanish"),
        )
    }

    @Test
    fun aLabelInsideAListIsPartOfThatList() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(
            Sound(Mark.Sub, emptyList()),
            of("📄 Subtitles: English (Subs: Signs), Spanish (- Spanish[LAT])"),
        )
        assertEquals(
            Sound(Mark.Dub, listOf("English")),
            of("🎧 Audio: English (Audio: Stereo) | 📄 Subtitles: Spanish"),
        )
    }

    @Test
    fun aMexicanOrArgentineFlagOnADubIsLatino() {
        for (flag in listOf("🇲🇽", "🇦🇷")) {
            assertEquals(
                flag,
                Sound(Mark.Dub, listOf("Spanish (Latin America)")),
                sound("A Show S01E05 Dubbed 1080p$STATS\n$flag"),
            )
        }
        assertEquals(
            Sound(Mark.Dub, listOf("Spanish")),
            sound("A Show S01E05 Dubbed 1080p$STATS\n🇪🇸"),
        )
    }

    @Test
    fun flagsOnlyFillInASoundTheWordsNameNoLanguageFor() {
        assertEquals(
            Sound(Mark.Dub, listOf("German")),
            sound("A Show S01E05 GERMAN Dubbed 1080p$STATS\n🇬🇧 / 🇩🇪"),
        )
    }

    @Test
    fun aNoteOrSpeechBubbleWithNoLabelOpensAListOfSubtitles() {
        fun of(description: String) = read(name = "Addon", description = description)
        val sub = Sound(Mark.Sub, listOf("Japanese"))
        assertEquals(sub, of("[Erai-raws] A Show - 05 [1080p]\n🌎 Japanese📝 English | Spanish"))
        assertEquals(sub, of("🌎 Japanese 📝️ English | Spanish"))
        assertEquals(sub, of("A Show S01E05 1080p\n🌐 jpn\n💬 eng,spa"))
        assertEquals(sub, of("🌐 jpn 💬 eng,spa"))
        assertEquals(Sound(Mark.Dub, listOf("English")), of("🌐 eng 💬 eng,spa 💾 1.2 GB"))
        assertEquals(Sound(Mark.Dual, listOf("Japanese", "English")), of("📝 Audio: Japanese, English"))
        assertEquals(Sound(Mark.Dual, emptyList()), of("A Show - 05 [1080p] 💬 eng Dual Audio"))
        assertEquals(Sound(Mark.Sub, emptyList()), of("📝 English | Spanish"))
        assertEquals(Sound(null, emptyList()), of("A Show - 05 [1080p] 💬 12"))
    }

    @Test
    fun aListOfAudioEndsAtTheNextFieldOfTheLine() {
        fun of(description: String) = read(name = "Addon", description = description)
        assertEquals(
            Sound(Mark.Sub, listOf("Japanese")),
            of("Audio: Japanese | Subtitle Languages: English, Spanish"),
        )
        for (label in listOf(
            "CC",
            "Captions",
            "Subtitles (2)",
            "Subtitle Tracks",
            "Untertitel",
            "Sous-titres",
        )) {
            assertEquals(
                label,
                Sound(Mark.Dub, listOf("English")),
                of("Audio: English | $label: English, Spanish"),
            )
        }
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            of("Audio: English | Japanese | Subs: Spanish"),
        )
        assertEquals(
            Sound(Mark.Dual, listOf("English", "Japanese")),
            of("Audio: English, Japanese (DTS: 5.1) | Subs: Spanish"),
        )
        val dual = Sound(Mark.Dual, listOf("Japanese", "English"))
        assertEquals(dual, of("Audio: AAC 2.0 | Languages: Japanese, English"))
        assertEquals(dual, of("Audio: Japanese | Dub: English"))
        assertEquals(Sound(Mark.Sub, listOf("Japanese")), of("Audio: Japanese | Encoder: Spanish"))
        assertEquals(Sound(Mark.Dual, listOf("English", "Japanese")), of("Audio: English | Japanese: 5.1"))
    }

    @Test
    fun anEnglishSubAndDubIsAnEnglishDub() {
        val english = Sound(Mark.Dub, listOf("English"))
        for (words in listOf(
            "English Sub & Dub",
            "Eng Sub+Dub",
            "English Sub/Dub",
            "English Subbed & Dubbed",
            "English Sub - Dub",
            "English Dub & Sub",
            "English Sub and Dub",
        )) {
            assertEquals(words, english, sound("[Group] A Show - 05 $words [1080p]$STATS"))
        }
        assertEquals(
            english,
            sound(
                "Cowboy Bebop Episode 5 English Sub-Dub\n👤 4 💾 700 MB ⚙️ ThePirateBay\nDubbed / 🇬🇧",
                "Cowboy Bebop Episode 5 English Sub-Dub.mp4",
            ),
        )
        val sub = Sound(Mark.Sub, emptyList())
        assertEquals(sub, sound("[Group] A Show - 05 English Sub [1080p]$STATS"))
        assertEquals(sub, sound("[Group] A Show - 05 English Subbed [1080p]$STATS"))
        assertEquals(Sound(Mark.Dual, emptyList()), sound("[Group] A Show - 05 Eng Subs Dual Audio [1080p]$STATS"))
        assertEquals(Sound(Mark.Dub, listOf("Italian")), sound("[Group] A Show - 05 Eng Sub - Dub Ita [1080p]$STATS"))
        assertEquals(
            Sound(Mark.Dub, listOf("Portuguese")),
            sound("[Group] A Show - 05 ENG SUB / DUBLADO [1080p]\n👤 4 💾 700 MB ⚙️ X\nDubbed / 🇧🇷"),
        )
        assertEquals(
            Sound(Mark.Dub, listOf("Italian")),
            sound("[Group] Naruto - 05 English Sub & Dub in Italian [1080p]$STATS"),
        )
        assertEquals(english, sound("[Group] Naruto - 05 English Sub & Dub Itachi Arc [1080p]$STATS"))
        assertEquals(sub, sound("English Sub - Dublin Murders S01E05 1080p$STATS"))
    }

    @Test
    fun explicitAudioCodesAreSeparateFromAdjacentSubtitleLists() {
        val cases = listOf(
            "Audio: JA / EN" to listOf("Japanese", "English"),
            "Audio: EN / ES | Subs: JA / FR" to listOf("English", "Spanish"),
            "Subs: ES Audio: JA / EN Subtitles: FR" to listOf("Japanese", "English"),
        )
        for ((title, expected) in cases) {
            val result = torrentio(title)
            assertEquals(title, Sound(Mark.Dual, expected), result)
        }
    }
}
