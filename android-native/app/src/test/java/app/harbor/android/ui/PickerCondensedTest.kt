package app.harbor.android.ui

import app.harbor.android.data.Addon
import app.harbor.android.data.Manifest
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PickerCondensedTest {
    private val addon = Addon("https://addon.invalid/manifest.json", Manifest(id = "sample", name = "Sample"))
    private fun direct(text: String) = Stream(url = "https://files.invalid/a.mkv", title = text)
    private fun torrent(text: String) = Stream(infoHash = "a".repeat(40), title = text)
    private fun rank(stream: Stream) = RankedStream(addon, stream)

    @Test fun opensOnTheFirstSourceThatPlaysHere() {
        val list = listOf(rank(torrent("Film 2160p")), rank(direct("Film 1080p")), rank(direct("Film 2160p")))
        val picks = condensedPicks(list) { it.direct }!!
        assertSame(list[1], picks.best)
        assertSame(list[2], picks.byTier["4K"])
        assertEquals(listOf("4K", "1080p"), picks.byTier.keys.toList())
    }

    @Test fun prefersOneThatStartsAtOnceUnlessYouPlayedAnother() {
        val list = listOf(rank(direct("⏳ Film 2160p")), rank(direct("Film 2160p")))
        assertSame(list[1], condensedPicks(list) { true }!!.best)
        assertSame(list[1], condensedPicks(list) { true }!!.byTier["4K"])
        assertSame(list[0], condensedPicks(list, last = list[0]) { true }!!.best)
    }

    @Test fun keepsASourceNothingCanPlay() {
        val list = listOf(rank(torrent("Film 720p")))
        val picks = condensedPicks(list) { false }!!
        assertSame(list[0], picks.best)
        assertSame(list[0], picks.byTier["720p"])
        assertNull(condensedPicks(emptyList()) { true })
    }

    @Test fun aQualityThatLeftFallsBackToTheBest() {
        val list = listOf(rank(direct("Film 1080p")))
        val picks = condensedPicks(list) { true }!!
        assertSame(list[0], picks.pick("4K"))
        assertSame(list[0], picks.pick(null))
    }

    @Test fun sourcesWithoutAQualityHaveNoTier() {
        val list = listOf(rank(direct("Server 1")))
        val picks = condensedPicks(list) { true }!!
        assertSame(list[0], picks.best)
        assertEquals(emptySet<String>(), picks.byTier.keys)
    }

    @Test fun saysHowSoonItStarts() {
        assertEquals("Instant", availabilityLabel(direct("Film 1080p"), hasDebrid = false))
        assertEquals("Not cached yet", availabilityLabel(direct("⏳ Film 1080p"), hasDebrid = true))
        assertEquals("P2P", availabilityLabel(torrent("Film 1080p"), hasDebrid = false))
        assertEquals("Not cached yet", availabilityLabel(torrent("Film 1080p"), hasDebrid = true))
        assertNull(availabilityLabel(Stream(ytId = "abc"), hasDebrid = true))
    }

    @Test fun factsNameOnlyWhatTheSourceSays() {
        assertEquals(listOf("WEB-DL", "HEVC", "10-bit", "HDR10"), pictureFacts(direct("Film.2160p.WEB-DL.HDR10.10bit.HEVC")))
        assertEquals(listOf("WEB-DL"), pictureFacts(direct("Film.1080p.WEB-DL")))
        assertEquals(emptyList<String>(), pictureFacts(direct("Server 1")))
    }

    @Test fun soundWithItsChannels() {
        assertEquals("AAC 5.1", soundLabel(direct("Film 1080p AAC 5.1")))
        assertEquals("Dolby Atmos 5.1", soundLabel(direct("Film.2160p.DDP5.1.Atmos.mkv")))
        assertEquals("AAC 5.1", soundLabel(direct("Film.2160p.AAC.5.1.mkv")))
        assertEquals("DD+ 5.1", soundLabel(direct("Film.1080p.DDP5.1.H.264")))
        assertNull(soundLabel(direct("Film 1080p 5.1 GB")))
    }

    @Test fun flagsOnce() {
        assertEquals(listOf("🇬🇧", "🇫🇷"), flagsIn(direct("🇬🇧 🇫🇷 / 🇬🇧")))
    }

    @Test fun aSourceWithOneFactGoesByItsName() {
        assertEquals("Film.2160p.10bit.mkv" to listOf("10-bit"), rowHeading(direct("Film/Film.2160p.10bit.mkv"), "Sample"))
        assertEquals(emptyList<String>(), rowHeading(direct("Film.2160p.WEB-DL.HEVC"), "Sample").second)
    }

    @Test fun aLateAnswerDoesNotMoveTheRowsYouAreOn() {
        assertEquals(listOf("a", "b", "c", "new"), steadyOrder(listOf("a", "b", "c"), listOf("new", "c", "a", "b"), "b") { it })
        // The row under the ring stays though the new list dropped it; the others it dropped go.
        assertEquals(listOf("b", "new"), steadyOrder(listOf("a", "b"), listOf("new"), "b") { it })
    }
}
