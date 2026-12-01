package app.harbor.android.player

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Word anchors and robust linear timing, following the PC's ASR matcher and Theil–Sen fit. */
object SpeechAlignment {
    data class Window(val id: Int, val words: List<WhisperNative.Word>)
    private data class Token(val text: String, val time: Double, val onset: Double?, val group: Int)
    private data class Anchor(val cue: Double, val audio: Double, val window: Int, val phrase: String, val onset: Boolean)
    private val scriptsWithoutSpaces = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL)
    private val marks = Regex("\\p{M}+")
    private val wordPattern = Regex("[\\p{L}\\p{N}]+")
    private fun tokens(text: String): List<String> {
        val clean = Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .replace(marks, "").replace('ى', 'ي').replace("ـ", "")
        return wordPattern.findAll(clean).flatMap { match ->
            val points = match.value.codePoints().toArray()
            if (points.any { Character.UnicodeScript.of(it) in scriptsWithoutSpaces })
                points.map { String(Character.toChars(it)) }.asSequence()
            else sequenceOf(match.value)
        }.toList()
    }
    private fun timed(text: String, start: Long, end: Long, group: Int, onset: Boolean = true): List<Token> {
        val words = tokens(text)
        return words.mapIndexed { index, word ->
            Token(word, start + (end - start) * (index + 0.5) / words.size,
                start.toDouble().takeIf { index == 0 && onset }, group)
        }
    }

    private fun phrases(tokens: List<Token>, size: Int, action: (Int, List<Token>, String) -> Unit) {
        for (i in 0..tokens.size - size) {
            if (tokens[i].group != tokens[i + size - 1].group) continue
            val phrase = tokens.subList(i, i + size)
            action(i, phrase, phrase.joinToString(" ") { it.text })
        }
    }

    private fun median(values: List<Double>): Double = values.sorted().let { sorted ->
        if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
    }

    fun solve(cues: List<SubtitleFile.Cue>, windows: List<Window>): AudioSync.Result? {
        var scene = 0
        var previousEnd = Long.MIN_VALUE / 2
        val subtitle = cues.flatMap { cue ->
            if (cue.startMs - previousEnd > 1_500) scene++
            previousEnd = cue.endMs
            timed(cue.text, cue.startMs, cue.endMs, scene)
        }
        if (subtitle.size < 12) return null
        val indexes = (2..4).associateWith { size ->
            buildMap {
                phrases(subtitle, size) { i, _, text -> put(text, if (containsKey(text)) -1 else i) }
            }
        }
        val anchors = mutableListOf<Anchor>()
        for (window in windows.distinctBy { it.id }) {
            var phraseGroup = 0
            var lastEnd = Long.MIN_VALUE / 2
            val words = window.words.sortedBy { it.startMs }.flatMap { word ->
                // An unreliable word breaks the phrase; skipping it would invent adjacency.
                if (word.probability !in 0.35..1.0 || word.startMs < 0 ||
                    word.endMs < word.startMs || word.endMs - word.startMs > 15_000 ||
                    word.text.any { it == '\u266a' || it == '\u266b' }) {
                    phraseGroup++
                    emptyList()
                } else {
                    if (word.startMs - lastEnd > 1_500) phraseGroup++
                    lastEnd = word.endMs
                    timed(word.text, word.startMs, word.endMs, phraseGroup)
                }
            }
            val used = BooleanArray(words.size)
            for (size in 4 downTo 2) {
                phrases(words, size) { index, group, phrase ->
                    if ((index until index + size).any { used[it] }) return@phrases
                    val at = indexes.getValue(size)[phrase]?.takeIf { it >= 0 } ?: return@phrases
                    val onset = subtitle[at].onset != null && group.first().onset != null
                    val cue = if (onset) subtitle[at].onset!! else subtitle[at].time
                    val audio = if (onset) group.first().onset!! else group.first().time
                    if (abs(audio - cue) > 180_000 + cue * 0.06) return@phrases
                    anchors += Anchor(cue, audio, window.id, phrase, onset)
                    for (i in index until index + size) used[i] = true
                }
            }
        }
        val onsets = anchors.filter { it.onset }.distinctBy { (it.cue / 10).toLong() }
        val useOnsets = onsets.size >= 6 && onsets.map { it.window }.distinct().size >= 2
        val unique = (if (useOnsets) onsets else anchors).distinctBy { (it.cue / 10).toLong() }.sortedBy { it.cue }
        val minimum = if (useOnsets) 6 else 10
        if (unique.size < minimum || unique.map { it.window }.distinct().size < 2) return null
        // Each window gets comparable weight, even when one scene has much more dialogue.
        val byWindow = unique.groupBy { it.window }
        val sample = byWindow.values.flatMap { group ->
            if (group.size <= 24) group else (0 until 24).map { group[it * (group.size - 1) / 23] }
        }.sortedBy { it.cue }
        val span = sample.last().cue - sample.first().cue
        if (span < 30_000) return null
        val slopes = mutableListOf<Double>()
        if (span >= 90_000) for (i in sample.indices) for (j in i + 1 until sample.size) {
            val a = sample[i]
            val b = sample[j]
            val dx = b.cue - a.cue
            if (a.window != b.window && dx >= 30_000) slopes += (b.audio - a.audio) / dx
        }
        val fittedRatio = if (slopes.isEmpty()) 1.0 else median(slopes)
        val constantOffset = median(sample.map { it.audio - it.cue })
        val constantResidual = median(sample.map { abs(it.audio - it.cue - constantOffset) })
        // Keep an offset when timestamp noise is larger than any observed drift.
        val ratio = if (abs(fittedRatio - 1.0) * span < 1_100 ||
            (abs(fittedRatio - 1.0) * span < 1_500 && constantResidual <= 650)) 1.0 else fittedRatio
        if (!ratio.isFinite() || ratio !in 0.94..1.06) return null
        val offset = median(sample.map { it.audio - ratio * it.cue })
        if (abs(offset) > 180_000) return null
        fun error(anchor: Anchor) = abs(anchor.audio - (ratio * anchor.cue + offset))
        val inliers = unique.filter { error(it) <= 1_200 }
        if (inliers.size < minimum || inliers.size < unique.size * 0.7) return null
        val supported = byWindow.values.filter { group -> group.count { error(it) <= 1_200 } >= 2 &&
            median(group.map(::error)) <= 1_200 }
        if (supported.size < 2 || supported.size * 3 < byWindow.size * 2) return null
        if (byWindow.values.any { it.size >= 2 && median(it.map(::error)) > 1_800 }) return null
        if (supported.flatten().let { group -> group.maxOf { it.cue } - group.minOf { it.cue } } < 30_000) return null
        if (inliers.flatMap { it.phrase.split(' ') }.distinct().size < 8) return null
        val residual = median(inliers.map { abs(it.audio - (ratio * it.cue + offset)) })
        if (residual > if (useOnsets) 650 else 900) return null
        return AudioSync.Result(offset.toLong(), 1.0 / ratio,
            (inliers.size.toDouble() / unique.size * (1.0 - residual / 5_000)).coerceAtMost(if (useOnsets) 0.98 else 0.79).toFloat(), "speech recognition")
    }
}
