package app.harbor.android.data.together

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val state = SyncState("tt1", positionSeconds = 100.0, playing = true, speed = 1.5, updatedAt = 10_000, sampledAt = 9_000, updatedBy = "h")

    @Test fun `the position grows with time and speed`() {
        val a = Timeline.anchor(state)
        assertEquals(103.0, Timeline.expected(a, 11_000), 1e-9)
        // A host not heard from for long isn't followed forever.
        assertEquals(100 + 30 * 1.5, Timeline.expected(a, 1_000_000), 1e-9)
        assertEquals(101.75, Timeline.expected(a, 1_000_000, 102.0), 1e-9)
        assertEquals(100.0, Timeline.expected(Timeline.anchor(state.copy(playing = false)), 50_000), 1e-9)
        assertEquals(100.0, Timeline.expected(Timeline.anchor(state.copy(buffering = true)), 50_000), 1e-9)
    }

    @Test fun `a planned start waits for its moment`() {
        val a = Timeline.anchor(state.copy(playAt = 12_000))
        assertEquals(100.0, Timeline.expected(a, 11_000), 1e-9)
        assertEquals(101.5, Timeline.expected(a, 13_000), 1e-9)
    }

    @Test fun `small gaps change the speed and large ones jump`() {
        fun c(gap: Double, nudging: Boolean = false, can: Boolean = true) = Timeline.correction(gap, nudging, can)
        assertEquals(Timeline.Correction.None, c(0.1))
        assertEquals(1.05, (c(0.1, nudging = true) as Timeline.Correction.Nudge).factor, 1e-9)
        assertEquals(Timeline.Correction.None, c(0.03, nudging = true))
        assertEquals(0.95, (c(-1.0) as Timeline.Correction.Nudge).factor, 1e-9)
        assertEquals(Timeline.Correction.Seek, c(-3.0))
        assertEquals(Timeline.Correction.Seek, c(0.6, can = false))
        assertEquals(Timeline.Correction.None, c(0.4, can = false))
    }

    @Test fun `only what changed is announced at once`() {
        val a = Timeline.anchor(state)
        assertEquals(Timeline.Change.State, Timeline.change(null, a, 9_000))
        assertEquals(Timeline.Change.None, Timeline.change(a, a.copy(positionSeconds = 103.2, startedAt = 11_000), 11_000))
        assertEquals(Timeline.Change.Position, Timeline.change(a, a.copy(positionSeconds = 110.0, startedAt = 11_000), 11_000))
        assertEquals(Timeline.Change.State, Timeline.change(a, a.copy(playing = false), 9_000))
        assertTrue(Timeline.reportedOffset(-0.9) == 0.0 && Timeline.reportedOffset(-2.2) == -2.0)
    }
}
