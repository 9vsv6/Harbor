package app.harbor.android.player

/** Choose cue-rich scenes in separate parts of the video. */
internal object SyncWindows {
    fun pick(
        cues: List<SubtitleFile.Cue>,
        total: Float,
        count: Int,
        length: Float,
        exclude: List<Pair<Float, Float>> = emptyList(),
        estimate: AudioSync.Result? = null,
    ): List<Pair<Float, Float>> {
        val margin = (total * 0.04f).coerceIn(10f, 240f)
        val slot = (total - 2 * margin) / count
        val len = minOf(length, slot)
        if (len <= 0f) return emptyList()
        val scale = estimate?.timeScale ?: 1.0
        val offset = estimate?.offsetMs ?: 0L
        val times = cues.map {
            val start = ((it.startMs / scale + offset) / 1000).toFloat()
            val end = ((it.endMs / scale + offset) / 1000).toFloat()
            start to minOf(end, start + 6f)
        }
        return (0 until count).mapNotNull { i ->
            val low = margin + i * slot
            val high = maxOf(low, margin + (i + 1) * slot - len)
            val center = (low + high) / 2
            var bestStart: Float? = null
            var bestScore = -1f
            val candidates = generateSequence(low) { it + 2f }.takeWhile { it < high } + sequenceOf(center, high)
            for (start in candidates) {
                val end = start + len
                if (exclude.any { (from, size) -> start < from + size - 0.001f && end > from + 0.001f }) continue
                var hits = 0
                var covered = 0f
                var lastOnset = Float.NEGATIVE_INFINITY
                var coveredEnd = start
                val first = times.binarySearchBy(start - 6f) { it.first }.let { if (it < 0) -it - 1 else it }
                for (index in first until times.size) {
                    val (from, to) = times[index]
                    if (from >= end) break
                    val overlap = minOf(to, end) - maxOf(from, start)
                    if (overlap < 0.3f) continue
                    if (from - lastOnset >= 0.5f) {
                        hits++
                        lastOnset = from
                    }
                    covered += (minOf(to, end) - maxOf(from, coveredEnd)).coerceAtLeast(0f)
                    coveredEnd = maxOf(coveredEnd, to)
                }
                // Continuous sign/lyric timing is less informative than many distinct onsets.
                val score = hits + minOf(covered, len * 0.55f) / len
                if (score > bestScore || (score == bestScore && bestStart != null &&
                        kotlin.math.abs(start - center) < kotlin.math.abs(bestStart - center))) {
                    bestScore = score
                    bestStart = start
                }
            }
            bestStart?.let { it to len }
        }
    }

    /** Give recognition early and late evidence before spending time on intermediate clips. */
    fun outsideIn(windows: List<Pair<Float, Float>>): List<Pair<Float, Float>> =
        windows.indices.map { if (it % 2 == 0) windows[it / 2] else windows[windows.lastIndex - it / 2] }
}
