package app.harbor.android.perf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvCompileTest {
    private fun due(tv: Boolean = true, sdk: Int = 28, done: Long = 0, tried: Long = 0, tries: Int = 0, running: Long = 60_000) =
        TvCompile.due(tv, sdk, stamp = 5, done = done, tried = tried, tries = tries, runningMs = running)

    @Test fun onceForEachInstall() {
        assertTrue(due())
        assertFalse(due(done = 5))
        assertTrue(due(done = 4, tried = 4, tries = 3))
    }

    @Test fun givesUpAfterThreeTries() {
        assertTrue(due(tried = 5, tries = 2))
        assertFalse(due(tried = 5, tries = 3))
    }

    @Test fun onlyOnTvsThatAllowItAndAfterTheProfileIsIn() {
        assertFalse(due(tv = false))
        assertFalse(due(sdk = 34))
        assertFalse(due(running = 10_000))
    }
}
