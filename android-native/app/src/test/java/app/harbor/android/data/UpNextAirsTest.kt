package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpNextAirsTest {
    private val now = 1_000_000L

    @Test fun `an old show without a schedule uses the episode list's date`() =
        assertEquals(500_000L, upNextAirs(null, 500_000L, timer = false, now = now))

    @Test fun `the schedule comes before the list`() =
        assertEquals(900_000L, upNextAirs(900, 500_000L, timer = false, now = now))

    @Test fun `an episode still to air waits, unless the countdown is on`() {
        assertNull(upNextAirs(null, 2_000_000L, timer = false, now = now))
        assertNull(upNextAirs(2_000, 500_000L, timer = false, now = now))
        assertEquals(2_000_000L, upNextAirs(null, 2_000_000L, timer = true, now = now))
    }

    @Test fun `an episode nobody lists stays away`() =
        assertNull(upNextAirs(null, null, timer = true, now = now))
}
