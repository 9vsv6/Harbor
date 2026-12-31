package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

class SetupProgressTest {
    @Test fun freshInstallStartsSetup() { assertEquals(0, SetupProgress.restore(null, false)) }
    @Test fun upgradingAnExistingInstallKeepsItsSetup() { assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(null, true)) }
    @Test fun interruptedSetupResumesEvenAfterPreferencesWereSaved() {
        for (step in 0 until SetupProgress.COMPLETE) assertEquals(step, SetupProgress.restore(SetupProgress.save(step), true))
    }
    @Test fun finishedOrSkippedSetupStaysFinished() {
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(SetupProgress.save(SetupProgress.COMPLETE), true))
    }
    @Test fun setupFinishedBeforeTheStepWasAddedStaysFinished() {
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(7, true))
    }
    @Test fun setupLeftHalfwayInTheOlderVersionResumesOnTheSamePage() {
        assertEquals(listOf(0, 1, 2, 3, 4, 6, 7), (0..6).map { SetupProgress.restore(it, true) })
    }
    @Test fun eightStepSetupKeepsAPhonesPlaceAndStartsATvOver() {
        for (step in 0..7) {
            assertEquals(step, SetupProgress.restore(100 + step, true))
            assertEquals(0, SetupProgress.restore(100 + step, true, tv = true))
        }
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(108, true))
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(108, true, tv = true))
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(7, true, tv = true))
    }
    @Test fun invalidProgressCannotIndexOutsideTheWalkthrough() {
        assertEquals(0, SetupProgress.restore(-9, true))
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(50, false))
        assertEquals(SetupProgress.COMPLETE, SetupProgress.restore(900, false))
    }
}
