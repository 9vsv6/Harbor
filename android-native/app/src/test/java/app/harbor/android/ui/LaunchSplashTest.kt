package app.harbor.android.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchSplashTest {
    private val layout = SplashLayout(markW = 96f, gap = 4.8f, wordW = 200f)

    @Test
    fun paceAdvancesLinearlyAndStopsAtArrivalEnd() {
        val pace = SplashPace(arrivalEndMs = 1000f)
        assertEquals(0f, pace.progressAt(0f), 0.01f)
        assertEquals(250f, pace.progressAt(250f), 0.01f)
        assertFalse(pace.isArrived(999f))
        assertTrue(pace.isArrived(1000f))
        assertEquals(1000f, pace.progressAt(2500f), 0.01f)
    }

    @Test
    fun readyFoldFinishesRemainderWithin300ms() {
        val pace = SplashPace(arrivalEndMs = SPLASH_ARRIVAL_END_MS)
        pace.fold(nowMs = 200f, targetMs = SPLASH_READY_FOLD_MS)
        assertEquals(SPLASH_READY_FOLD_MS, pace.remainingRealMs(200f), 0.1f)
        assertFalse(pace.isArrived(490f))
        assertTrue(pace.isArrived(500.5f))
    }

    @Test
    fun skipFoldFinishesRemainderWithin150msAndAcceleratesReadyFold() {
        val pace = SplashPace(arrivalEndMs = SPLASH_ARRIVAL_END_MS)
        // Home ready at 200ms starts a 300ms fold (due at 500ms).
        pace.fold(nowMs = 200f, targetMs = SPLASH_READY_FOLD_MS)
        // User tap/key at 230ms (270ms left) accelerates to 150ms (due at 380ms).
        pace.fold(nowMs = 230f, targetMs = SPLASH_FOLD_MS)
        assertEquals(SPLASH_FOLD_MS, pace.remainingRealMs(230f), 0.1f)
        assertFalse(pace.isArrived(370f))
        assertTrue(pace.isArrived(380.5f))
    }

    @Test
    fun slowerFoldNeverSlowsDownEarlierSkip() {
        val pace = SplashPace(arrivalEndMs = SPLASH_ARRIVAL_END_MS)
        pace.fold(nowMs = 100f, targetMs = SPLASH_FOLD_MS)
        val rateAfterSkip = pace.rate
        // Home ready 50ms later only has 100ms left, so 300ms ready-fold must keep the faster pace.
        pace.fold(nowMs = 150f, targetMs = SPLASH_READY_FOLD_MS)
        assertEquals(rateAfterSkip, pace.rate, 0.0001f)
        assertTrue(pace.isArrived(250.5f))
    }

    @Test
    fun splashPoseStartsOffsetAndSettlesCleanlyWithoutTrails() {
        val start = splashPose(0f, layout)
        assertTrue(start.marks.first().x > 0f)
        assertTrue(start.marks.first().scale > 1.5f)
        assertTrue(start.edge > 0f)
        assertTrue(start.words.last().x < 0f)
        assertEquals(0f, start.words.last().opacity, 0.001f)

        val end = splashPose(SPLASH_ARRIVAL_END_MS, layout)
        val inkBoat = end.marks.last()
        val inkWord = end.words.last()
        assertEquals(0f, inkBoat.x, 0.01f)
        assertEquals(0f, inkBoat.y, 0.01f)
        assertEquals(1f, inkBoat.scale, 0.01f)
        assertEquals(1f, inkBoat.opacity, 0.01f)
        assertEquals(0f, end.edge, 0.01f)
        assertEquals(0f, inkWord.x, 0.01f)
        assertEquals(1f, inkWord.opacity, 0.01f)
        // All chromatic trails have faded out by ARRIVAL_END_MS.
        end.marks.dropLast(1).forEach { assertEquals(0f, it.opacity, 0.001f) }
        end.words.dropLast(1).forEach { assertEquals(0f, it.opacity, 0.001f) }
    }

    @Test
    fun rockOscillatesBetweenRestAndGentleTilt() {
        assertEquals(0f, rockRotationDeg(0f), 0.001f)
        assertEquals(0f, rockOffsetYPx(0f, 96f), 0.001f)
        assertEquals(-3f, rockRotationDeg(SPLASH_ROCK_CYCLE_MS / 2f), 0.01f)
        assertTrue(rockOffsetYPx(SPLASH_ROCK_CYCLE_MS / 2f, 96f) > 0f)
        assertEquals(0f, rockRotationDeg(SPLASH_ROCK_CYCLE_MS), 0.01f)
    }

    @Test
    fun skipKeyFilterAcceptsRealPressesAndIgnoresModifiersMediaAndRepeats() {
        assertTrue(isSplashSkipKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0))
        assertTrue(isSplashSkipKey(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_DOWN, 0))
        assertTrue(isSplashSkipKey(KeyEvent.KEYCODE_SPACE, KeyEvent.ACTION_DOWN, 0))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP, 0))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 1))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.ACTION_DOWN, 0))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.ACTION_DOWN, 0))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0))
        assertFalse(isSplashSkipKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, 0))
    }
}
