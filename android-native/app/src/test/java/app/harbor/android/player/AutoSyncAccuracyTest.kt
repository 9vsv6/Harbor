package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AutoSyncAccuracyTest {
    private val total = 1_040f
    private val scenes = listOf(100f, 320f, 580f, 850f)

    private fun cues(seed: Int = 37): List<SubtitleFile.Cue> {
        val random = Random(seed)
        return scenes.flatMapIndexed { scene, start ->
            var time = (start * 1000).toLong() - 600
            List(10) { line ->
                time += random.nextLong(1_300, 2_800)
                val end = time + random.nextLong(650, 1_200)
                SubtitleFile.Cue(time, end, "dialogue${scene}line${line} unique${scene}marker${line} ordinary words")
            }
        }
    }

    private fun observed(
        cues: List<SubtitleFile.Cue>,
        offset: Long,
        ratio: Double = 1.0,
        extraShift: (Int) -> Long = { 0 },
    ) = scenes.mapIndexed { scene, from ->
        val lines = cues.filter { it.startMs in (from * 1000).toLong()..((from + 30) * 1000).toLong() }
        val shift = offset + extraShift(scene)
        val start = (from * ratio + offset / 1000.0 - 0.5).toFloat()
        val intervals = FloatArray(lines.size * 2) { i ->
            val line = lines[i / 2]
            (((if (i % 2 == 0) line.startMs else line.endMs) * ratio + shift) / 1000).toFloat()
        }
        SyncEvidence.Window(start, start + 30 * ratio.toFloat() + 1, intervals)
    }

    private fun estimate(offset: Long, ratio: Double = 1.0) =
        AudioSync.timingResult(floatArrayOf(offset / 1000f, ratio.toFloat(), 0.8f))!!

    private fun verify(
        offset: Long,
        cues: List<SubtitleFile.Cue>,
        windows: List<SyncEvidence.Window>,
        ratio: Double = 1.0,
    ) = SyncEvidence.verify(estimate(offset, ratio), SpeechTiming.cueIntervals(cues),
        listOf(windows.first(), windows.last()), windows.drop(1).dropLast(1), total)

    @Test fun shiftedSpeechIsConfirmedOnHeldOutDialogue() {
        val cues = cues()
        val speech = observed(cues, 7_300)
        val result = verify(7_300, cues, speech)
        assertNotNull(result)
        assertEquals(7_300L, result!!.offsetMs)
        assertNull(SyncEvidence.verify(estimate(7_300), SpeechTiming.cueIntervals(cues), speech, emptyList(), total))
    }

    @Test fun frameRateCorrectionAgreesAcrossTheFilm() {
        val cues = cues()
        val ratio = 25.0 / 23.976
        val speech = observed(cues, -4_500, ratio)
        val result = verify(-4_500, cues, speech, ratio)
        assertNotNull(result)
        assertEquals(1.0 / ratio, result!!.timeScale, 1e-6)
        assertNull(verify(-4_500, cues, speech))
    }

    @Test fun partialSubtitleCanBeConfirmedInsideItsCoverage() {
        val cues = cues()
        val speech = observed(cues, -2_100)
        val partial = cues.subList(10, 30)
        assertNotNull(SyncEvidence.verify(estimate(-2_100), SpeechTiming.cueIntervals(partial),
            speech.take(2), speech.drop(2), total))
    }

    @Test fun silenceAndContinuousMusicNeitherVoteNorVeto() {
        val cues = cues()
        val speech = observed(cues, 2_000).toMutableList()
        speech[0] = speech[0].copy(speech = floatArrayOf(speech[0].start, speech[0].end))
        speech[2] = speech[2].copy(speech = floatArrayOf())
        assertNotNull(verify(2_000, cues, speech))
        speech[1] = speech[1].copy(speech = floatArrayOf())
        assertNull(verify(2_000, cues, speech))
    }

    @Test fun wrongSubtitleCannotRideOneExactScene() {
        val cues = cues()
        val wrong = cues.take(10) + cues(seed = 91).drop(10)
        val speech = observed(cues, 4_000)
        assertNull(verify(4_000, wrong, speech))
    }

    @Test fun aLocalCutCannotBecomeAGlobalCorrection() {
        val cues = cues()
        val speech = observed(cues, 3_000, extraShift = { if (it == 2) 3_400 else 0 })
        assertNull(verify(3_000, cues, speech))
    }

    @Test fun windowSelectionAvoidsCreditsAndRetriesInFreshScenes() {
        val total = 1_000f
        val dialogue = (0 until 4).flatMap { section ->
            (0 until 10).map { i ->
                val at = 110_000L + 230_000 * section + i * 1_800
                SubtitleFile.Cue(at, at + 1_200, "A spoken line")
            }
        }
        val music = (0 until 4).flatMap { section ->
            (0 until 100).map { i ->
                val at = 50_000L + 230_000 * section + i * 400
                SubtitleFile.Cue(at, at + 400, "♪ Theme song ♪")
            }
        }
        val initial = AudioSync.pickWindows(dialogue + music, total, count = 4, length = 30f)
        assertTrue(initial.all { (from, size) -> dialogue.count { it.startMs / 1000f in from..(from + size) } >= 7 })
        val extra = SyncWindows.pick(dialogue, total, count = 2, length = 24f, exclude = initial)
        assertEquals(2, extra.size)
        assertTrue(extra.none { (start, length) -> initial.any { (from, size) ->
            start < from + size - 0.001f && start + length > from + 0.001f
        } })
    }

    @Test fun referenceRejectsAmbiguousPeriodicTiming() {
        val reference = List(150) { SubtitleFile.Cue(40_000L + it * 3_000, 41_000L + it * 3_000, "line number ${it}") }
        val target = reference.map { it.copy(startMs = it.startMs + 700, endMs = it.endMs + 700, text = "Different text") }
        assertNull(ReferenceSync.solve(target, reference))
    }

    @Test fun distinctiveReferenceDialogueResolvesPeriodicTiming() {
        val reference = List(150) { SubtitleFile.Cue(40_000L + it * 3_000, 41_000L + it * 3_000,
            "Dialogue number ${it} extra${it} words${it}") }
        val target = reference.map { it.copy(startMs = it.startMs + 700, endMs = it.endMs + 700) }
        val result = ReferenceSync.solve(target, reference)
        assertNotNull(result)
        assertEquals(-700L, result!!.offsetMs)
    }

    @Test fun whisperTimestampsStayWithinDecodedAudio() {
        val bytes = "9200\t10300\t0.9\tlast word\n10200\t10300\t0.9\tpadded output\n8000\t10600\t0.9\ttoo late".toByteArray()
        val words = WhisperNative.words(bytes, originMs = 50_000, durationMs = 10_000)
        assertEquals(listOf(WhisperNative.Word(59_200, 60_000, 0.9, "last word")), words)
    }

    @Test fun referenceFindsSmallFrameRateDrift() {
        var last = 80_000L
        val random = Random(76)
        val reference = List(320) {
            last += random.nextLong(7_000, 20_000)
            SubtitleFile.Cue(last, last + 1_100, "line number ${it}")
        }
        val ratio = 24.0 / 23.976
        val target = reference.map { it.copy(startMs = (it.startMs / ratio).toLong() + 1_100,
            endMs = (it.endMs / ratio).toLong() + 1_100) }
        val result = ReferenceSync.solve(target, reference)
        assertNotNull(result)
        assertEquals(1.0 / ratio, result!!.timeScale, 1e-6)
        assertEquals(-1_100.0, result.offsetMs.toDouble(), 5.0)
    }

    @Test fun lexicalFitCanFollowSmallDriftBeyondThreeMinutesOfLocalShift() {
        val ratio = 25.0 / 23.976
        val offset = 25_000
        val cues = cues().take(10) + cues().takeLast(10).map {
            it.copy(startMs = it.startMs + 3_300_000, endMs = it.endMs + 3_300_000)
        }
        val clips = cues.chunked(10).mapIndexed { id, clip ->
            SpeechAlignment.Window(id, clip.map {
                WhisperNative.Word((it.startMs * ratio).toLong() + offset, (it.endMs * ratio).toLong() + offset, 0.95, it.text)
            })
        }
        val result = SpeechAlignment.solve(cues, clips)
        assertNotNull(result)
        assertEquals(1.0 / ratio, result!!.timeScale, 1e-5)
        assertEquals(offset.toDouble(), result.offsetMs.toDouble(), 5.0)
    }
}
