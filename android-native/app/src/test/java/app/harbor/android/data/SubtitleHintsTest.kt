package app.harbor.android.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleHintsTest {
    @Test fun onlyRealVideoNamesAreSent() {
        assertEquals("Show.S01E02.1080p.WEB-DL-NTb.mkv", SubtitleHints.fileName("Season 1/Show.S01E02.1080p.WEB-DL-NTb.mkv"))
        assertNull("a link can carry a key", SubtitleHints.fileName("https://host/abc/Show.mkv"))
        assertNull("a long token is not a name", SubtitleHints.fileName("a8f5f167f44f4964e6c998dee827110c.mkv"))
        assertNull(SubtitleHints.fileName("Show S01E02"))
        assertNull(SubtitleHints.fileName(null))
    }

    @Test fun aHashNeedsItsOwnSize() {
        fun stream(hash: String?, size: Long?) = Stream(url = "https://h/v.mkv", behaviorHints = StreamHints(videoHash = hash, videoSize = size, filename = "A.Film.2020.mkv"))
        assertEquals("8e245d9679d31e12", SubtitleHints.of(stream("8e245d9679d31e12", 100)).hash)
        assertNull(SubtitleHints.of(stream("8e245d9679d31e12", null)).hash)
        assertNull(SubtitleHints.of(stream("nothex", 100)).hash)
        assertEquals(mapOf("videoSize" to "100", "filename" to "A.Film.2020.mkv"), SubtitleHints.of(stream(null, 100)).extra())
        assertTrue(SubtitleHints.of(null).empty)
    }

    @Test fun theHashIsOpenSubtitlesOwn() {
        assertEquals("0000000000020000", MovieHash.fromEnds(131_072, ByteArray(65_536), ByteArray(65_536)))
        val head = ByteArray(65_536).also { it[0] = 1; it[8] = 2 }
        val tail = ByteArray(65_536) { 0 }.also { for (i in 0 until 8) it[i] = -1 }
        assertEquals("numbers are little-endian and wrap around", "0000000000020002", MovieHash.fromEnds(131_072, head, tail))
    }

    @Test fun aGoodFirstAnswerSkipsThePlainList() = runBlocking {
        var asked = false
        assertEquals(listOf("mine"), hintedThenPlain({ listOf("mine") }, { asked = true; listOf("other") }, { it.isNotEmpty() }))
        assertFalse(asked)
    }

    @Test fun thePlainListFollowsAPoorOrSlowAnswer() = runBlocking {
        assertEquals(listOf("wrong", "other"), hintedThenPlain({ listOf("wrong") }, { listOf("other") }, { false }))
        assertEquals(listOf("other"), hintedThenPlain({ awaitCancellation() }, { listOf("other") }, { true }, startPlainAfterMs = 20, graceMs = 20))
        assertEquals("nothing else came: the slow one is waited for", listOf("late"), hintedThenPlain({ delay(80); listOf("late") }, { emptyList<String>() }, { true }, startPlainAfterMs = 20, graceMs = 20))
    }
}
