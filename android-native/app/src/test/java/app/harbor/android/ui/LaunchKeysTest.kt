package app.harbor.android.ui

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchKeysTest {
    @Test fun `a press during the launch never reaches the page below`() {
        LaunchGate.openProfile("keys") // A launch screen of its own, whichever test ran first.
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0))
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, 0))
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0))
        // Held past the end of the launch, its repeats and release still belong to it.
        LaunchGate.markDismissed()
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 1))
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP, 0))
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0))
    }

    @Test fun `each profile gets the launch screen once`() {
        LaunchGate.openProfile("first")
        LaunchGate.markDismissed()
        LaunchGate.openProfile("first")
        assertTrue(LaunchGate.dismissed)
        LaunchGate.openProfile("second")
        assertFalse(LaunchGate.dismissed)
        assertFalse(LaunchGate.ready)
        LaunchGate.open()
        LaunchGate.markDismissed()
    }
}
