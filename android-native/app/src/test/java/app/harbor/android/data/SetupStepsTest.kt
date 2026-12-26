package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

class SetupStepsTest {
    private val none = SetupChoices()
    private val all = SetupChoices(library = true, tmdb = true, streaming = true, subtitles = true)

    @Test fun nothingCoveredShowsAllSteps() {
        val expected = (0 until SetupProgress.COMPLETE).toList()
        assertEquals(expected, SetupSteps.visible(tv = false, none))
        assertEquals(expected, SetupSteps.visible(tv = true, none))
    }

    @Test fun phoneAndTvMapLibraryAndTmdbInTheirOwnOrder() {
        val onlyTmdb = SetupChoices(tmdb = true)
        assertTrue(SetupSteps.covered(2, tv = false, onlyTmdb))
        assertFalse(SetupSteps.covered(3, tv = false, onlyTmdb))
        assertFalse(SetupSteps.covered(2, tv = true, onlyTmdb))
        assertTrue(SetupSteps.covered(3, tv = true, onlyTmdb))

        val onlyLibrary = SetupChoices(library = true)
        assertFalse(SetupSteps.covered(2, tv = false, onlyLibrary))
        assertTrue(SetupSteps.covered(3, tv = false, onlyLibrary))
        assertTrue(SetupSteps.covered(2, tv = true, onlyLibrary))
        assertFalse(SetupSteps.covered(3, tv = true, onlyLibrary))
    }

    @Test fun streamingAndSubtitlesMapToSameNumbersOnPhoneAndTv() {
        val onlyStreaming = SetupChoices(streaming = true)
        assertTrue(SetupSteps.covered(4, tv = false, onlyStreaming))
        assertTrue(SetupSteps.covered(4, tv = true, onlyStreaming))

        val onlySubtitles = SetupChoices(subtitles = true)
        assertTrue(SetupSteps.covered(6, tv = false, onlySubtitles))
        assertTrue(SetupSteps.covered(6, tv = true, onlySubtitles))
    }

    @Test fun welcomeLanguagePlaybackAndDoneAreNeverCovered() {
        for (tv in listOf(false, true)) {
            for (step in listOf(0, 1, 5, 7)) {
                assertFalse("step $step tv=$tv", SetupSteps.covered(step, tv, all))
            }
            assertEquals(listOf(0, 1, 5, 7), SetupSteps.visible(tv, all))
        }
    }

    @Test fun nextAndPreviousSkipCoveredStepsInDirectionOfTravel() {
        for (tv in listOf(false, true)) {
            assertEquals(1, SetupSteps.next(0, tv, all))
            assertEquals(5, SetupSteps.next(1, tv, all))
            assertEquals(7, SetupSteps.next(5, tv, all))
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(7, tv, all))

            assertEquals(5, SetupSteps.previous(7, tv, all))
            assertEquals(1, SetupSteps.previous(5, tv, all))
            assertEquals(0, SetupSteps.previous(1, tv, all))
        }
    }

    @Test fun standingOnNewlyCoveredStepStillSkipsRemainingCoveredSteps() {
        val choices = SetupChoices(tmdb = true, library = true)
        // Phone: 2 is TMDB, 3 is Library, 4 is Streaming.
        assertEquals(4, SetupSteps.next(2, tv = false, choices))
        assertEquals(1, SetupSteps.previous(3, tv = false, choices))
        // TV: 2 is Library, 3 is TMDB, 4 is Sources.
        assertEquals(4, SetupSteps.next(2, tv = true, choices))
        assertEquals(1, SetupSteps.previous(3, tv = true, choices))
    }

    @Test fun nextNeverGoesPastCompleteAndPreviousNeverBelowZero() {
        for (tv in listOf(false, true)) {
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(7, tv, none))
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(SetupProgress.COMPLETE, tv, all))
            assertEquals(SetupProgress.COMPLETE, SetupSteps.next(99, tv, all))
            assertEquals(0, SetupSteps.next(-5, tv, all))

            assertEquals(0, SetupSteps.previous(0, tv, none))
            assertEquals(0, SetupSteps.previous(0, tv, all))
            assertEquals(0, SetupSteps.previous(-5, tv, all))
            assertEquals(7, SetupSteps.previous(SetupProgress.COMPLETE, tv, all))
            assertEquals(7, SetupSteps.previous(20, tv, all))
        }
    }
}
