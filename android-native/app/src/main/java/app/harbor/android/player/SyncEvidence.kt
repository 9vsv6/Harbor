package app.harbor.android.player

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Verify a proposed transform against the shape of speech in independent scenes. */
internal object SyncEvidence {
    private const val HZ = 10
    private const val SEARCH = 60
    private const val AGREEMENT = 6
    private const val MIN_SCORE = 0.30
    private const val MIN_COVERAGE = 0.40

    data class Window(val start: Float, val end: Float, val speech: FloatArray) {
        val center get() = (start + end) / 2

        fun hasDialogue(): Boolean {
            val length = end - start
            if (length < 8f || speech.size < 6) return false
            var seconds = 0f
            for (i in speech.indices step 2) seconds += speech[i + 1] - speech[i]
            return seconds >= 1.3f && seconds / length in 0.07f..0.82f
        }
    }

    /**
     * An offset can explain one scene by chance. Require the same affine transform across the
     * timeline, including at least one window the solver did not use. Grossly different local
     * offsets can indicate a different edit, for which a global correction would make things worse.
     */
    fun verify(
        candidate: AudioSync.Result,
        cues: FloatArray,
        fit: List<Window>,
        validation: List<Window>,
        total: Float,
    ): AudioSync.Result? {
        if (cues.size < 6) return null
        val projected = FloatArray(cues.size) { (cues[it] / candidate.timeScale + candidate.offsetMs / 1000.0).toFloat() }
        var lastCue = projected[1]
        for (i in 3 until projected.size step 2) lastCue = maxOf(lastCue, projected[i])
        val heldOut = validation.filter { window -> fit.none { it.start < window.end && window.start < it.end } }
        val checked = mutableListOf<Pair<Window, Double>>()
        var informative = 0
        for (window in fit + heldOut) {
            if (!window.hasDialogue()) continue
            // A partial subtitle does not make any timing claim outside its extent.
            if (window.end <= projected.first() || window.start >= lastCue) continue
            informative++
            val local = compare(window, projected) ?: continue
            if (abs(local.shift) > 12 && local.score >= 0.48 && local.score - local.expected >= 0.20) return null
            if (abs(local.shift) <= AGREEMENT) checked += window to local.score
        }
        if (checked.size < maxOf(2, (informative * 2 + 2) / 3)) return null
        if (checked.none { it.first in fit } || checked.none { it.first in heldOut }) return null
        val span = checked.maxOf { it.first.center } - checked.minOf { it.first.center }
        if (span < (total * 0.14f).coerceIn(20f, 120f)) return null
        val confidence = checked.map { it.second }.average().toFloat()
        return candidate.copy(confidence = minOf(candidate.confidence, confidence))
    }

    private data class LocalMatch(val shift: Int, val score: Double, val expected: Double)

    private fun compare(window: Window, cues: FloatArray): LocalMatch? {
        val size = ((window.end - window.start) * HZ).roundToInt()
        val speech = mask(window.speech, window.start, size)
        val subtitle = mask(cues, window.start - SEARCH.toFloat() / HZ, size + 2 * SEARCH)
        val onsetCount = (1 until size).count { !speech[it - 1] && speech[it] }
        if (onsetCount < 2) return null
        val spoken = speech.count { it }
        val scores = DoubleArray(2 * SEARCH + 1)
        for (shift in -SEARCH..SEARCH) {
            val begin = SEARCH - shift
            var captioned = 0
            var overlap = 0
            for (i in speech.indices) {
                if (subtitle[begin + i]) {
                    captioned++
                    if (speech[i]) overlap++
                }
            }
            if (captioned < 12 || overlap < MIN_COVERAGE * maxOf(captioned, spoken)) continue
            val baseline = spoken.toDouble() * captioned / size
            val variance = (spoken - spoken.toDouble() * spoken / size) *
                (captioned - captioned.toDouble() * captioned / size)
            if (variance > 0) scores[shift + SEARCH] = (overlap - baseline) / sqrt(variance)
        }
        val best = scores.indices.maxBy { scores[it] }
        val score = scores[best]
        val expected = (SEARCH - AGREEMENT..SEARCH + AGREEMENT).maxOf { scores[it] }
        val competing = scores.indices.filter { abs(it - best) >= 16 }.maxOf { scores[it] }
        if (score < MIN_SCORE || score - competing < 0.08) return null
        return LocalMatch(best - SEARCH, score, expected)
    }

    private fun mask(intervals: FloatArray, origin: Float, size: Int): BooleanArray {
        val result = BooleanArray(size)
        for (i in intervals.indices step 2) {
            val start = ((intervals[i] - origin) * HZ).roundToInt().coerceIn(0, size)
            val end = ((intervals[i + 1] - origin) * HZ).roundToInt().coerceIn(0, size)
            if (end > start) result.fill(true, start, end)
        }
        return result
    }
}
