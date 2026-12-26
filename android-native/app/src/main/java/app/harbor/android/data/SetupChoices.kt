package app.harbor.android.data

data class SetupChoices(
    val library: Boolean = false,
    val tmdb: Boolean = false,
    val streaming: Boolean = false,
    val subtitles: Boolean = false,
)

internal object SetupSteps {
    fun covered(step: Int, tv: Boolean, choices: SetupChoices): Boolean = when (step) {
        2 -> if (tv) choices.library else choices.tmdb
        3 -> if (tv) choices.tmdb else choices.library
        4 -> choices.streaming
        6 -> choices.subtitles
        else -> false
    }

    fun visible(tv: Boolean, choices: SetupChoices): List<Int> =
        (0 until SetupProgress.COMPLETE).filterNot { covered(it, tv, choices) }

    fun next(step: Int, tv: Boolean, choices: SetupChoices): Int {
        var candidate = (step + 1).coerceAtLeast(0)
        while (candidate < SetupProgress.COMPLETE && covered(candidate, tv, choices)) {
            candidate++
        }
        return candidate.coerceAtMost(SetupProgress.COMPLETE)
    }

    fun previous(step: Int, tv: Boolean, choices: SetupChoices): Int {
        var candidate = (step - 1).coerceAtMost(SetupProgress.COMPLETE - 1)
        while (candidate > 0 && covered(candidate, tv, choices)) {
            candidate--
        }
        return candidate.coerceAtLeast(0)
    }
}
