package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamNotesTest {
    private val stream = Stream(url = "https://a.example/v.mkv", name = "[TB+] Addon\n4K", title = "Show.2024.2160p.WEB-DL.DV.HDR10.DDP5.1.HEVC-GROUP\n💾 12.5 GB Eng Ita")

    @Test fun textIsReadOnceForAStream() = assertSame(Ranking.traits(stream), Ranking.traits(stream))

    @Test fun aChangedCopyIsReadAgain() {
        assertEquals(2160, Ranking.traits(stream).resolution)
        assertEquals(720, Ranking.traits(stream.copy(name = "720p", title = null)).resolution)
    }

    @Test fun whatWasReadIsNotPartOfTheStream() {
        val fresh = stream.copy()
        Ranking.traits(stream)
        assertEquals(fresh, stream)
        assertNull(fresh.notes.traits)
        assertFalse("notes" in Net.json.encodeToString(Stream.serializer(), stream))
    }

    @Test fun readsTheUsualFacts() {
        val t = Ranking.traits(stream)
        assertTrue(t.cached && t.dolbyVision && t.hdr && t.hevc && t.web)
        assertFalse(t.uncached || t.cam || t.remux || t.bluray || t.av1 || t.tenBitH264)
        assertTrue(Ranking.traits(Stream(title = "Film 2024 TS")).cam)
        assertTrue(Ranking.traits(Stream(title = "⏳ Film 1080p")).uncached)
        assertTrue(Ranking.traits(Stream(name = "[RD download] 1080p")).uncached)
        assertTrue(Ranking.traits(Stream(title = "Show Hi10P")).tenBitH264)
    }

    @Test fun rememberedReleaseIsTheSameAsBefore() {
        val ref = Playback.sourceRef(stream, "addon")
        assertEquals(listOf("en", "it"), ref.languages)
        assertEquals(64, ref.urlFingerprint!!.length)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Playback.fingerprint("abc"))
    }

    @Test fun playedSourceStillComesFirst() {
        val addon = Addon("https://a.example/manifest.json", Manifest("addon", "Addon"))
        val other = RankedStream(addon, Stream(url = "https://a.example/other.mkv", title = "Show 1080p"))
        val played = RankedStream(addon, stream)
        val list = listOf(other, played)
        assertSame(played, Playback.preferRemembered(list, Playback.sourceRef(stream, "addon"), debrid = true).first())
    }
}
