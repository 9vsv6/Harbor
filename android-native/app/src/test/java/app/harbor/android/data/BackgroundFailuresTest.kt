package app.harbor.android.data

import java.net.UnknownHostException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundFailuresTest {
    /** What reached the crash handler, as a launched task's failure would on the device. */
    private fun crashes(failure: Exception): List<Throwable> {
        val seen = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> seen += e }
        try {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
            runBlocking { scope.launch { throw failure }.join() }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        return seen
    }

    @Test
    fun aLostConnectionDoesNotCloseTheApp() {
        assertTrue(crashes(UnknownHostException("offline")).isEmpty())
        assertTrue(crashes(Net.HttpError(503, "")).isEmpty())
    }

    @Test
    fun aBugStillCrashes() {
        assertEquals(1, crashes(IllegalStateException("bug")).size)
    }
}
