package app.harbor.android.player

import org.junit.Assert.assertEquals
import org.junit.Test

class GrowingDurationTest {
    private val minute = 60_000L

    @Test fun anOrdinaryFileIsLeftAlone() {
        val length = GrowingDuration()
        for (t in 0L..10L) assertEquals(24 * minute, length.of(24 * minute, 0, false, t * 1000))
    }

    @Test fun aLengthStillGrowingIsMeasuredAgainstTheRuntime() {
        val length = GrowingDuration()
        length.of(2 * minute, 24 * minute, false, 0)
        assertEquals(24 * minute, length.of(3 * minute, 24 * minute, false, 1_000))
        assertEquals("no runtime known: it can't read as finished", 8 * minute, GrowingDuration().run { of(2 * minute, 0, false, 0); of(4 * minute, 0, false, 1_000) })
    }

    @Test fun onceItStopsGrowingTheRealLengthCounts() {
        val length = GrowingDuration()
        length.of(2 * minute, 24 * minute, false, 0)
        length.of(23 * minute, 24 * minute, false, 1_000)
        assertEquals(23 * minute, length.of(23 * minute, 24 * minute, false, 70_000))
        length.reset()
        assertEquals(5 * minute, length.of(5 * minute, 24 * minute, false, 71_000))
    }
}
