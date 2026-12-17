package app.harbor.android.data.manga

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC tests/manga-night-reading.test.ts. */
class NightReadingTest {
    @Test fun normalizesBadValues() {
        val n = NightReading(mode = "x", brightness = 5, warmth = 300, start = "25:00", end = "7:00").normalized()
        assertEquals("off", n.mode); assertEquals(20, n.brightness); assertEquals(100, n.warmth)
        assertEquals("21:00", n.start); assertEquals("07:00", n.end)
    }

    @Test fun overnightScheduleSpansMidnight() {
        val n = NightReading(mode = "scheduled", start = "21:00", end = "07:00")
        assertTrue(n.activeAt(22 * 60)); assertTrue(n.activeAt(3 * 60)); assertFalse(n.activeAt(12 * 60)); assertFalse(n.activeAt(7 * 60))
    }

    @Test fun equalTimesNeverApply() {
        assertFalse(NightReading(mode = "scheduled", start = "08:00", end = "08:00").activeAt(8 * 60))
    }

    @Test fun nothingToChangeHasNoMatrix() {
        assertNull(NightReading(brightness = 100).matrix())
    }

    @Test fun invertThenDim() {
        val m = NightReading(brightness = 50, inverted = true).matrix()!!
        // White (255) inverts to 0 and stays 0; black inverts to 255 and dims to 127.5.
        assertEquals(-0.5f, m[0], 1e-4f); assertEquals(127.5f, m[4], 1e-4f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f, 0f), m.copyOfRange(15, 20), 1e-6f)
    }
}
