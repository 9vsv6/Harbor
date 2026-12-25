package app.harbor.android.player

/**
 * A stream that is still being made (a transcode, a debrid file being fetched) reports the length so
 * far, so two minutes in it looks almost finished and the episode was marked watched. While the length
 * keeps growing, progress is measured against the title's runtime instead, or against a length that
 * can't read as finished when none is known. Mirrors PC src/lib/player/growing-duration.ts.
 */
internal class GrowingDuration {
    private var longest = 0L
    private var grewAt = 0L

    fun reset() { longest = 0; grewAt = 0 }

    /** The length to measure progress against for a reported [durationMs]; call it as playback goes on. */
    fun of(durationMs: Long, runtimeMs: Long, ended: Boolean, now: Long): Long {
        if (durationMs <= 0) return durationMs
        if (longest > 0 && durationMs > longest + GROWTH_MS) grewAt = now
        longest = maxOf(longest, durationMs)
        if (grewAt == 0L) return durationMs
        val complete = durationMs >= if (runtimeMs > 0) runtimeMs * 6 / 10 else REAL_END_MS
        if (complete && (ended || now - grewAt >= STABLE_MS)) return durationMs
        return maxOf(durationMs, if (runtimeMs > 0) runtimeMs else durationMs * 2)
    }

    private companion object {
        const val REAL_END_MS = 600_000L
        const val STABLE_MS = 60_000L
        const val GROWTH_MS = 5_000L
    }
}
