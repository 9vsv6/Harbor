package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAutoSyncTest {
    private val cues = listOf(
        SubtitleFile.Cue(1_000, 3_000, "Hello"),
        SubtitleFile.Cue(5_000, 6_000, "Goodbye"),
    )

    @Test fun keyIncludesTheEpisodeSourceAudioAndOriginalCueContent() {
        fun key(episode: String = "s:1:1", source: String = "source", audio: Int = 0, lines: List<SubtitleFile.Cue> = cues) =
            SubtitleAutoSync.key("s", episode, source, audio, lines)

        val original = key()
        assertEquals(original, key(lines = cues.toList()))
        assertEquals(64, original.length)
        assertNotEquals(original, key(episode = "s:1:2"))
        assertNotEquals(original, key(source = "other"))
        assertNotEquals(original, key(audio = 1))
        assertNotEquals(original, key(lines = listOf(cues.first().copy(startMs = 900), cues.last())))
        assertNotEquals(original, key(lines = listOf(cues.first().copy(endMs = 2_900), cues.last())))
        assertNotEquals(original, key(lines = listOf(cues.first().copy(text = "Howdy"), cues.last())))
        assertNotEquals(original, key(lines = cues.reversed()))
    }

    @Test fun torrentFileDoesNotDependOnTheTemporaryPlaybackUrl() {
        val first = SubtitleAutoSync.sourceKey("url-1", "AaBb", 3)
        assertEquals(first, SubtitleAutoSync.sourceKey("url-2", "aabb", 3))
        assertNotEquals(first, SubtitleAutoSync.sourceKey("url-1", "aabb", 2))
        assertNotEquals(first, SubtitleAutoSync.sourceKey("file:///offline-release.mkv", "aabb", 3))
        assertNotEquals(SubtitleAutoSync.sourceKey("url-1", null, null), SubtitleAutoSync.sourceKey("url-2", null, null))
    }

    @Test fun automaticRunNeedsOptInAndOnlyAttemptsEachPairOnce() {
        assertTrue(SubtitleAutoSync.shouldAnalyze(automatic = true, enabled = true, alreadyAttempted = false, hasSavedTiming = false))
        assertFalse(SubtitleAutoSync.shouldAnalyze(automatic = true, enabled = true, alreadyAttempted = true, hasSavedTiming = false))
        assertFalse(SubtitleAutoSync.shouldAnalyze(automatic = true, enabled = false, alreadyAttempted = false, hasSavedTiming = false))
        assertTrue(SubtitleAutoSync.shouldAnalyze(automatic = false, enabled = true, alreadyAttempted = true, hasSavedTiming = false))
        assertFalse(SubtitleAutoSync.shouldAnalyze(automatic = false, enabled = true, alreadyAttempted = false, hasSavedTiming = true))
    }

    @Test fun exactWordsCanApplyWhileAudioEstimatesRequireOptIn() {
        val audio = AudioSync.Result(700, 1.0, 0.95f)
        val words = audio.copy(method = "speech recognition")
        assertEquals(SubtitleAutoSync.Decision.Review, decide(audio))
        assertEquals(SubtitleAutoSync.Decision.Apply, decide(audio, apply = true))
        assertEquals(SubtitleAutoSync.Decision.Review, decide(audio.copy(confidence = 0.79f), apply = true))
        assertEquals(SubtitleAutoSync.Decision.Apply, decide(words))
        assertEquals(SubtitleAutoSync.Decision.Review, decide(words, apply = true, reference = true))
    }

    @Test fun invalidTimingAndImperceptibleChangesDoNotCreateAnOffer() {
        val audio = AudioSync.Result(100, 1.0, 0.9f)
        assertEquals(SubtitleAutoSync.Decision.Unchanged, decide(audio))
        assertEquals(SubtitleAutoSync.Decision.Review, decide(audio.copy(timeScale = 1.01)))
        assertEquals(SubtitleAutoSync.Decision.Unreliable, decide(audio.copy(offsetMs = Long.MAX_VALUE)))
        assertEquals(SubtitleAutoSync.Decision.Unreliable, decide(audio.copy(timeScale = Double.NaN)))
    }

    private fun decide(result: AudioSync.Result, apply: Boolean = false, reference: Boolean = false) =
        SubtitleAutoSync.decide(result, reference, apply, 0, 1.0, 120_000)
}
