package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

class SetupStepsTest {
    private val none = SetupChoices()
    private val all = SetupChoices(library = true, tmdb = true, streaming = true, subtitles = true)

    @Test fun nothingCoveredShowsAllSteps() {
        assertEquals((0..7).toList(), SetupSteps.visible(tv = false, none))
        assertEquals((0..9).toList(), SetupSteps.visible(tv = true, none))
        assertEquals(SetupProgress.COMPLETE, SetupSteps.count(tv = true))
    }

    @Test fun eachChoiceCoversItsOwnStep() {
        val steps = listOf(
            Triple(SetupChoices(tmdb = true), 2, TvSetupStep.TMDB),
            Triple(SetupChoices(library = true), 3, TvSetupStep.STREMIO),
            Triple(SetupChoices(streaming = true), 4, TvSetupStep.STREAMING),
            Triple(SetupChoices(subtitles = true), 6, TvSetupStep.SUBTITLES),
        )
        for ((choices, phone, tv) in steps) {
            assertEquals((0..7) - phone, SetupSteps.visible(tv = false, choices))
            assertEquals((0..9) - tv, SetupSteps.visible(tv = true, choices))
        }
    }

    @Test fun nextAndPreviousSkipCoveredStepsInDirectionOfTravel() {
        for ((tv, left) in listOf(false to listOf(0, 1, 5, 7), true to listOf(0, 1, 2, 5, 8, 9))) {
            assertEquals(left, SetupSteps.visible(tv, all))
            left.zipWithNext { a, b ->
                assertEquals(b, SetupSteps.next(a, tv, all))
                assertEquals(a, SetupSteps.previous(b, tv, all))
            }
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(left.last(), tv, all))
        }
    }

    @Test fun standingOnNewlyCoveredStepStillSkipsRemainingCoveredSteps() {
        val choices = SetupChoices(tmdb = true, library = true)
        assertEquals(4, SetupSteps.next(2, tv = false, choices))
        assertEquals(1, SetupSteps.previous(3, tv = false, choices))
        assertEquals(TvSetupStep.LAYOUT, SetupSteps.next(TvSetupStep.STREMIO, tv = true, choices))
        assertEquals(TvSetupStep.HARBOR, SetupSteps.previous(TvSetupStep.TMDB, tv = true, choices))
    }

    @Test fun nextNeverGoesPastCompleteAndPreviousNeverBelowZero() {
        for ((tv, last) in listOf(false to 7, true to 9)) {
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(last, tv, none))
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(99, tv, all))
            assertEquals(0, SetupSteps.next(-5, tv, all))
            assertEquals(0, SetupSteps.previous(0, tv, all))
            assertEquals(0, SetupSteps.previous(-5, tv, all))
            assertEquals(last, SetupSteps.previous(20, tv, all))
        }
    }
}
