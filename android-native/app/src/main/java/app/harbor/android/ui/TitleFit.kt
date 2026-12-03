package app.harbor.android.ui

/**
 * A title's display size, scaled down for long names on phones and tablets: an anime's full
 * romaji title ("Tsuihou Sareta Cheat Fuyo Majutsushi wa…", over 150 letters) filled a whole
 * tablet screen at the headline size. Short names keep [full]; long ones shrink, never below
 * [floor], and the caller caps the lines.
 */
internal fun fitTitleSize(name: String, full: Float, floor: Float = 22f): Float {
    val n = name.length
    val factor = when {
        n <= 18 -> 1f
        n <= 30 -> 0.82f
        n <= 48 -> 0.66f
        n <= 80 -> 0.54f
        else -> 0.46f
    }
    return maxOf(floor, full * factor)
}
