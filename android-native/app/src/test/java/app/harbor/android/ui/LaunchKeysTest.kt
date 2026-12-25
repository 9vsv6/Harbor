package app.harbor.android.ui

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchKeysTest {
    @Test fun `a press during the launch never reaches the page below`() {
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0))
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, 0))
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0))
        // Held past the end of the launch, its repeats and release still belong to it.
        LaunchGate.markDismissed()
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 1))
        assertTrue(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_UP, 0))
        assertFalse(LaunchGate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 0))
    }
}
