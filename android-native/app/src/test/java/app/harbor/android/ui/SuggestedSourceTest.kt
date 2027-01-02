package app.harbor.android.ui

import app.harbor.android.data.Addon
import app.harbor.android.data.Manifest
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Stream
import app.harbor.android.data.StreamSelection
import app.harbor.android.data.VideoPower
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SuggestedSourceTest {
    private val addon = Addon("https://addon.invalid/manifest.json", Manifest("sample", "Sample"))
    private var n = 0
    private fun link(text: String, name: String = "[TB⚡]", series: Boolean = false) =
        RankedStream(addon, Stream(url = "https://files.invalid/${n++}.mkv", name = name, title = text), StreamSelection(series = series))

    private val remux4k = link("Film.2160p.BluRay.REMUX.HEVC.HDR10.mkv\n💾 65.2 GB")
    private val web4k = link("Film.2160p.WEB-DL.HEVC.HDR10.mkv\n💾 15.8 GB")
    private val av1 = link("Film.2160p.WEB-DL.AV1.mkv\n💾 9.0 GB")
    private val web1080 = link("Film.1080p.WEB-DL.H264.mkv\n💾 6.1 GB")
    private val web720 = link("Film.720p.WEB-DL.H264.mkv\n💾 2.0 GB")
    private val all = listOf(remux4k, web4k, av1, web1080, web720)

    private fun power(
        screen: Int = 2160, hdr: Boolean = true, dv: Boolean = false, weak: Boolean = false, bps: Long = 0, limited: Boolean = false,
        decodes: (VideoPower.Codec, Int) -> Boolean? = { codec, _ -> codec != VideoPower.Codec.Av1 },
    ) = TvPower(screen, hdr, dv, weak, bps, limited, decodes)

    private fun pick(shown: List<RankedStream>, power: TvPower = power(), failed: RankedStream? = null, playable: (Stream) -> Boolean = { true }) =
        suggestedSource(shown, power, failed = { it === failed?.stream }, playable = playable)

    @Test fun `a 4K TV gets the 4K source its connection carries`() {
        // Nothing measured: a 78 Mbit-a-second remux is too much to promise.
        assertSame(web4k, pick(all)?.item)
        assertEquals(listOf("4K", "Ready to play", "Fits your TV"), pick(all)?.why)
        assertSame(remux4k, pick(all, power(bps = 200_000_000))?.item)
        assertEquals("Fits your TV and connection", pick(all, power(bps = 200_000_000))?.why?.last())
    }

    @Test fun `a weaker TV, a smaller screen or a slow chip gets less`() {
        assertSame(web1080, pick(all, power(weak = true))?.item)
        assertSame(web1080, pick(all, power(screen = 1080, hdr = false))?.item)
        assertSame(web1080, pick(all, power { _, height -> height <= 1080 })?.item)
        // Filtered to 4K on a Full HD screen: it plays, but isn't said to fit.
        assertEquals("Your TV can play it", pick(listOf(web4k), power(screen = 1080))?.why?.last())
        // Android named no chip at all: only the screen and the connection decide.
        assertSame(web4k, pick(all, power { _, _ -> null })?.item)
    }

    @Test fun `a connection that stalled sets the limit, one that was only asked for little doesn't`() {
        assertSame(web1080, pick(all, power(bps = 10_000_000, limited = true))?.item)
        assertSame(web4k, pick(all, power(bps = 10_000_000))?.item)
        // Nothing is light enough: the lightest, and it says so.
        val slow = pick(all, power(bps = 2_000_000, limited = true))
        assertSame(web720, slow?.item)
        assertEquals("The lightest for your connection", slow?.why?.last())
    }

    @Test fun `what waits, fails or can't play here is passed over`() {
        val waiting = link("Film.2160p.WEB-DL.HEVC.mkv\n💾 12.0 GB", "[TB download] ⏳")
        assertSame(web1080, pick(listOf(waiting, web1080, web720))?.item)
        assertSame(web720, pick(listOf(waiting, web1080, web720), failed = web1080)?.item)
        assertEquals("Not cached yet", pick(listOf(waiting))?.why?.get(1))
        assertNull(pick(all) { false })
        assertNull(pick(listOf(remux4k, web4k), power(weak = true)))
        assertNull(pick(listOf(link("Film.2026.1080p.HDCAM.mkv"))))
        assertNull(pick(emptyList()))
    }

    @Test fun `Dolby Vision alone isn't for a screen without it`() {
        val dolby = link("Film.2160p.WEB-DL.DV.HEVC.mkv\n💾 15.0 GB")
        val plain = link("Film.2160p.WEB-DL.HEVC.mkv\n💾 15.0 GB")
        assertSame(plain, pick(listOf(dolby, plain))?.item)
        assertSame(dolby, pick(listOf(dolby, plain), power(dv = true))?.item)
    }

    @Test fun `an episode's size counts for its length`() {
        val heavy = link("Show.S01E02.2160p.WEB-DL.HEVC.mkv\n💾 14.0 GB", series = true)
        val light = link("Show.S01E02.1080p.WEB-DL.H264.mkv\n💾 3.0 GB", series = true)
        assertSame(light, pick(listOf(heavy, light))?.item)
    }

    @Test fun `it goes first and the rest keep their order`() {
        assertEquals(listOf(web1080, remux4k, web4k, av1, web720), all.leading(SuggestedSource(web1080, emptyList())))
        assertSame(all, all.leading(null))
        assertSame(all, all.leading(SuggestedSource(link("Other.1080p.mkv"), emptyList())))
    }

    @Test fun `Condensed opens on it, and it stands for its quality`() {
        val picks = condensedPicks(all) { true }!!
        assertSame(remux4k, picks.best)
        val opened = picks.opening(web4k)
        assertSame(web4k, opened.pick(null))
        assertSame(web4k, opened.pick("4K"))
        assertSame(web1080, opened.pick("1080p"))
    }
}
