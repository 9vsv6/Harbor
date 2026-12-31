package app.harbor.android.player

import app.harbor.android.data.AppSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerToolsTest {
    @Test fun toolsStandWhereYouPutThem() {
        val settings = AppSettings()
        assertEquals(ToolPlace.Top, ToolLayout.placeOf(PlayerTool.Screenshot, settings))
        val moved = ToolLayout.moved(PlayerTool.Screenshot, ToolPlace.More, settings)
        assertTrue(PlayerTool.Screenshot in ToolLayout.at(ToolPlace.More, moved))
        assertFalse(PlayerTool.Screenshot in ToolLayout.at(ToolPlace.Top, moved))
        assertEquals(settings, ToolLayout.reset(moved))
        // A place this version doesn't know leaves the button where it usually is.
        val odd = settings.withPlayerTools { it.copy(playerToolPlaces = mapOf("screenshot" to "left")) }
        assertEquals(ToolPlace.Top, ToolLayout.placeOf(PlayerTool.Screenshot, odd))
    }

    @Test fun everyToolIsSomewhereOnce() {
        val placed = ToolPlace.entries.flatMap { ToolLayout.at(it, AppSettings()) }
        assertEquals(PlayerTool.entries.toSet(), placed.toSet())
        assertEquals(PlayerTool.entries.size, placed.size)
        assertEquals(PlayerTool.entries.size, PlayerTool.entries.map { it.id }.toSet().size)
    }

    @Test fun theUsualPlacesAreTheReleases() {
        val settings = AppSettings()
        assertEquals(listOf("edit-layout", "stats", "screenshot", "gif-record", "clip-record", "pip"), ToolLayout.at(ToolPlace.Top, settings).map { it.id })
        assertEquals(listOf("volume", "pick-another", "audio", "subtitles", "speed", "skip-toggle", "cast", "shader-menu", "processing"), ToolLayout.at(ToolPlace.Bottom, settings).map { it.id })
    }

    @Test fun theOlderSwitchesStillCount() {
        val old = AppSettings(screenLock = true, chapterMenu = true)
        assertEquals(ToolPlace.Top, ToolLayout.placeOf(PlayerTool.Lock, old))
        assertEquals(ToolPlace.Bottom, ToolLayout.placeOf(PlayerTool.Chapters, old))
        val moved = ToolLayout.moved(PlayerTool.Lock, ToolPlace.More, old)
        assertEquals(ToolPlace.More, ToolLayout.placeOf(PlayerTool.Lock, moved))
        assertEquals(ToolPlace.Top, ToolLayout.placeOf(PlayerTool.Lock, ToolLayout.unmoved(PlayerTool.Lock, moved)))
    }

    @Test fun aLoopGoesBackFromItsEnd() {
        val start = AbLoop().from(10_000)
        assertFalse(start.active)
        assertEquals(start, start.to(9_000, 60_000))
        val loop = start.to(20_000, 60_000)
        assertNull(loop.backFrom(15_000))
        assertEquals(10_000L, loop.backFrom(20_000))
        // An end at the file's last moment would let the video finish first.
        assertEquals(59_250L, start.to(60_000, 60_000).b)
        assertEquals(AbLoop(30_000), loop.from(30_000))
        assertEquals(AbLoop(), AbLoop().to(20_000, 60_000))
    }

    @Test fun thePictureSaysItsQuality() {
        assertEquals("4K", resolutionLabel(3840, 1600))
        assertEquals("1080p", resolutionLabel(1920, 800))
        assertEquals("1080p", resolutionLabel(1440, 1080))
        assertEquals("480p", resolutionLabel(720, 480))
        assertEquals("SD", resolutionLabel(320, 240))
        assertNull(resolutionLabel(0, 0))
        assertEquals("HDR", hdrLabel("pq", "Film 2160p"))
        assertEquals("DV", hdrLabel("pq", "Film.2160p.DV.HDR"))
        assertEquals("HDR10+", hdrLabel(null, "Film HDR10+"))
        // The picture itself is ordinary, whatever the name says.
        assertNull(hdrLabel("bt.1886", "Film 2160p HDR"))
        assertNull(hdrLabel(null, "Film HDRip"))
        assertEquals("12.5 Mbps", bitrateLabel(12_500_000.0))
        assertEquals("640 kbps", bitrateLabel(640_000.0))
    }

    @Test fun jumpsStayInsideTheVideo() {
        assertEquals(emptyList<Pair<Int, Long>>(), jumpTargets(0))
        val jumps = jumpTargets(100_000)
        assertEquals(11, jumps.size)
        assertEquals(50 to 50_000L, jumps[5])
        assertEquals(100 to 90_000L, jumps.last())
        assertEquals(0L, jumpTargets(5_000).last().second)
    }

    @Test fun theVolumeRestsAtFull() {
        assertEquals(1f, snappedVolume(1.03f), 0f)
        assertEquals(1.2f, snappedVolume(1.2f), 0f)
    }

    @Test fun capturesHaveSafeNames() {
        val title = CaptureNames.title("What If...? / AC:DC", "S1 E2")
        assertEquals("What If..._ _ AC_DC S1 E2", title)
        assertEquals("Harbor", CaptureNames.title("  ", null))
        assertEquals("Dune - 20261229_101500 - 12m05s.png", CaptureNames.file("Dune", "20261229_101500", 725_000, "png"))
        assertEquals("Dune - 20261229_101500.gif", CaptureNames.file("Dune", "20261229_101500", null, "gif"))
    }

    @Test fun onlyThePictureIsCaptured() {
        // A film on a taller screen: the bars above and below stay out.
        assertArrayEquals(intArrayOf(0, 140, 1920, 940), pictureIn(1920, 1080, 2.4f))
        assertArrayEquals(intArrayOf(240, 0, 1680, 1080), pictureIn(1920, 1080, 4f / 3))
    }
}
