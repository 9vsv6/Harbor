package app.harbor.android.data

internal object SetupProgress {
    const val COMPLETE = 8

    // Saved from 100 up since the Playback step came in. Below that is the older seven-step setup, whose
    // 7 meant finished: read as a step, it would send everyone back to the last page.
    private const val SAVED = 100
    private const val OLD_COMPLETE = 7
    private const val OLD_SUBTITLES = 5

    fun save(step: Int): Int = SAVED + step

    fun restore(saved: Int?, existingInstall: Boolean): Int = when {
        saved == null -> if (existingInstall) COMPLETE else 0
        saved >= SAVED -> (saved - SAVED).coerceAtMost(COMPLETE)
        saved >= OLD_COMPLETE -> COMPLETE
        saved >= OLD_SUBTITLES -> saved + 1
        else -> saved.coerceAtLeast(0)
    }
}
