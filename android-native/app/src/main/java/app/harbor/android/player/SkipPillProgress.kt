package app.harbor.android.player

internal object SkipPillProgress {
    const val END_GUARD_MS = 750L

    /**
     * PC skip-pill-container.tsx OUTRO_END_TOLERANCE_SEC: credits that stop more than this before the
     * file does are followed by something (an after-credits scene, an epilogue, a preview), so they
     * are not the end of the episode.
     */
    const val OUTRO_END_TOLERANCE_MS = 5_000L

    /** Whether skipping these credits may go straight to the next episode (PC outroReachesEnd). */
    fun outroLeadsToNext(segment: app.harbor.android.data.SkipSegment?, durationMs: Long, hasNext: Boolean): Boolean =
        hasNext && segment != null && segment.kind == app.harbor.android.data.SkipSegment.Kind.Outro &&
            (durationMs <= 0 || segment.endMs >= durationMs - OUTRO_END_TOLERANCE_MS)

    fun segment(startMs: Long, endMs: Long, appearedAtMs: Long, positionMs: Long): Float {
        val start = maxOf(startMs, appearedAtMs)
        val span = endMs - END_GUARD_MS - start
        return if (span <= 0) 1f else ((positionMs - start).toFloat() / span).coerceIn(0f, 1f)
    }

    fun window(startMs: Long, endMs: Long, appearedAtMs: Long, hideSec: Int): Long =
        if (hideSec <= 0) 0 else minOf(hideSec * 1_000L, (endMs - END_GUARD_MS - maxOf(startMs, appearedAtMs)).coerceAtLeast(0))
}
