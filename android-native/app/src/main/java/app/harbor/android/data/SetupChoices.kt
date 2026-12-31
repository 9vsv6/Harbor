package app.harbor.android.data

data class SetupChoices(
    val library: Boolean = false,
    val tmdb: Boolean = false,
    val streaming: Boolean = false,
    val subtitles: Boolean = false,
)

/** Big Picture's setup (bp-onboard-steps.ts), in its order. */
internal object TvSetupStep {
    const val LANGUAGE = 0
    const val PHONE = 1
    const val HARBOR = 2
    const val STREMIO = 3
    const val TMDB = 4
    const val LAYOUT = 5
    const val STREAMING = 6
    const val SUBTITLES = 7
    const val TASTE = 8
    const val DONE = 9
}

internal object SetupSteps {
    /** How many steps a phone (or tablet) and a TV each have. */
    fun count(tv: Boolean): Int = if (tv) TvSetupStep.DONE + 1 else 8

    fun covered(step: Int, tv: Boolean, choices: SetupChoices): Boolean = if (tv) when (step) {
        TvSetupStep.STREMIO -> choices.library
        TvSetupStep.TMDB -> choices.tmdb
        TvSetupStep.STREAMING -> choices.streaming
        TvSetupStep.SUBTITLES -> choices.subtitles
        else -> false
    } else when (step) {
        2 -> choices.tmdb
        3 -> choices.library
        4 -> choices.streaming
        6 -> choices.subtitles
        else -> false
    }

    fun visible(tv: Boolean, choices: SetupChoices): List<Int> =
        (0 until count(tv)).filterNot { covered(it, tv, choices) }

    fun next(step: Int, tv: Boolean, choices: SetupChoices): Int {
        var candidate = (step + 1).coerceAtLeast(0)
        while (candidate < count(tv) && covered(candidate, tv, choices)) candidate++
        return if (candidate >= count(tv)) SetupProgress.COMPLETE else candidate
    }

    fun previous(step: Int, tv: Boolean, choices: SetupChoices): Int {
        var candidate = (step - 1).coerceAtMost(count(tv) - 1)
        while (candidate > 0 && covered(candidate, tv, choices)) candidate--
        return candidate.coerceAtLeast(0)
    }
}
