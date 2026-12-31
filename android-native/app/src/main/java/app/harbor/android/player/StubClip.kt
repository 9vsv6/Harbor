package app.harbor.android.player

/**
 * A debrid service's stand-in clip: when a source isn't in the service's cache yet, some (StremThru's
 * "Downloading to Store", Real-Debrid and TorBox status videos) answer with a short video instead of
 * the film or episode. Played as if it were the real thing, it showed Skip recap, ran to the end, was
 * saved as watched, and started the next episode.
 *
 * A video this short for a title that runs much longer (or, with no runtime known, under 90 seconds)
 * is treated as one: no progress, no "watched", no next episode, and the source picker opens.
 */
internal object StubClip {
    private const val MAX_STUB_MS = 3 * 60_000L
    private const val UNKNOWN_RUNTIME_MAX_MS = 90_000L
    private const val MIN_REAL_RUNTIME_MIN = 10
    // Read four times a second while a video plays.
    private val hoursIn = Regex("""(\d+)\s*h""")
    private val minutesIn = Regex("""(\d+)\s*m""")
    private val onlyNumber = Regex("""^(\d+)$""")

    /** "47 min", "1h 30min", "2h", "90" → minutes; null when it can't be read. */
    fun runtimeMinutes(runtime: String?): Int? {
        val text = runtime?.lowercase()?.trim().orEmpty()
        if (text.isEmpty()) return null
        val hours = hoursIn.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = minutesIn.find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (hours == 0) onlyNumber.find(text)?.groupValues?.get(1)?.toIntOrNull() else null
        val total = hours * 60 + (minutes ?: 0)
        return total.takeIf { it > 0 }
    }

    fun isStub(durationMs: Long, runtime: String?): Boolean {
        if (durationMs <= 0 || durationMs > MAX_STUB_MS) return false
        val expected = runtimeMinutes(runtime)
        return if (expected != null) expected >= MIN_REAL_RUNTIME_MIN else durationMs <= UNKNOWN_RUNTIME_MAX_MS
    }
}
