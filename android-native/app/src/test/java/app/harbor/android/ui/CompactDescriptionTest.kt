package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CompactDescriptionTest {
    @Test fun shortFactsFlowTogether() {
        val aio = "🎬 Frieren S01E02\n💎 WEB-DL | HEVC\n🎧 AAC | 2.0\n📦 1.4 GB | Erai-raws"
        assertEquals("🎬 Frieren S01E02  ·  💎 WEB-DL | HEVC  ·  🎧 AAC | 2.0  ·  📦 1.4 GB | Erai-raws", compactDescription(aio))
    }

    @Test fun longLinesKeepTheirOwnLine() {
        val text = "Short one\nAnother short\n[Erai-raws] Sousou no Frieren - 02 [1080p CR WEB-DL AVC AAC][MultiSub].mkv\nTail"
        assertEquals("Short one  ·  Another short\n[Erai-raws] Sousou no Frieren - 02 [1080p CR WEB-DL AVC AAC][MultiSub].mkv\nTail", compactDescription(text))
    }

    @Test fun twoLinesStayAsTheyAre() {
        assertEquals("a\nb", compactDescription("a\nb"))
    }

    @Test fun longTitlesShrink() {
        assertEquals(60f, fitTitleSize("Dune", 60f))
        assertEquals(27.6f, fitTitleSize("Tsuihou Sareta Cheat Fuyo Majutsushi wa Kimama na Second Life wo Ouka Suru.: Ore wa Buki dake ja Naku", 60f), 0.01f)
        assertEquals(22f, fitTitleSize("Tsuihou Sareta Cheat Fuyo Majutsushi wa Kimama na Second Life wo Ouka Suru.: Ore wa Buki dake ja Naku", 42f), 0.01f)
    }

    @Test fun unfilledTemplatesAreDropped() {
        val text = "📦 1.52 GB\n{stream.filename::exists[\"📄 ▶️THE LAID OFF CHEAT 2026 S01E02 MKV\"||\"\"]\n🎧 DD+ | 2.0"
        assertEquals("📦 1.52 GB\n🎧 DD+ | 2.0", compactDescription(text))
    }
}
