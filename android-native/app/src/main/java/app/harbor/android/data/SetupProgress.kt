package app.harbor.android.data

internal object SetupProgress {
    const val COMPLETE = 10

    // Saved from 200 up since the TV got Harbor's own ten steps. From 100 it was the eight-step setup both
    // shared, and below that the older seven-step one, whose 7 meant finished: read as a step, it would send
    // everyone back to the last page.
    private const val SAVED = 200
    private const val EIGHT = 100
    private const val EIGHT_COMPLETE = 8
    private const val OLD_COMPLETE = 7
    private const val OLD_SUBTITLES = 5

    fun save(step: Int): Int = SAVED + step

    /** Where setup was left. A TV's older steps were other pages in another order: it starts over from the first. */
    fun restore(saved: Int?, existingInstall: Boolean, tv: Boolean = false): Int {
        val step = when {
            saved == null -> return if (existingInstall) COMPLETE else 0
            saved >= SAVED -> return (saved - SAVED).coerceAtMost(COMPLETE)
            saved >= EIGHT -> (saved - EIGHT).let { if (it >= EIGHT_COMPLETE) COMPLETE else it }
            saved >= OLD_COMPLETE -> COMPLETE
            saved >= OLD_SUBTITLES -> saved + 1
            else -> saved.coerceAtLeast(0)
        }
        return if (tv && step < COMPLETE) 0 else step
    }
}
