package app.harbor.android.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionDropTest {
    private var now = 1_000L
    private val drop = ConnectionDrop { now }

    @Test fun aWorkingConnectionNeverWaits() {
        drop.back() // Android reports the network once on registering.
        assertFalse(drop.waiting)
    }

    @Test fun aShortDropWaitsAndGetsTimeToReconnect() {
        drop.lost()
        now += 3_000
        assertTrue(drop.waiting)
        drop.back()
        now += ConnectionDrop.SETTLE_MS - 1
        assertTrue(drop.waiting)
        now += 1
        assertFalse(drop.waiting)
    }

    @Test fun aLongOutageStopsWaiting() {
        drop.lost()
        now += ConnectionDrop.MAX_OFFLINE_MS - 1
        drop.lost() // A second report doesn't start the time again.
        assertTrue(drop.waiting)
        now += 1
        assertFalse(drop.waiting)
    }
}
