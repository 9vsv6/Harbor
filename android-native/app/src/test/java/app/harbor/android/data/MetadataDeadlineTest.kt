package app.harbor.android.data

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataDeadlineTest {
    @Test
    fun earlierAddonWinsWhenItAnswersWithinItsLimit() = runBlocking {
        val attempted = mutableListOf<String>()
        val result = firstMetadata(listOf("preferred", "fallback"), 2_000, 4_000) {
            attempted += it
            if (it == "preferred") delay(10)
            it
        }
        assertEquals("preferred", result)
        assertEquals(listOf("preferred"), attempted)
    }

    @Test
    fun timedOutAndEmptyAddonsGiveWayToTheNextAnswer() = runBlocking {
        val attempted = mutableListOf<String>()
        var cancelled = false
        val result = firstMetadata(listOf("slow", "empty", "fallback"), 80, 3_000) {
            attempted += it
            when (it) {
                "slow" -> try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
                "empty" -> null
                else -> it
            }
        }
        assertEquals("fallback", result)
        assertEquals(listOf("slow", "empty", "fallback"), attempted)
        assertTrue(cancelled)
    }

    @Test
    fun overallDeadlineCancelsTheCurrentAddonBeforeItsOwnLimit() = runBlocking {
        val attempted = mutableListOf<String>()
        var cancelled = false
        val result = firstMetadata(listOf("slow", "fallback"), 3_000, 100) {
            attempted += it
            if (it == "fallback") it else try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        assertNull(result)
        assertEquals(listOf("slow"), attempted)
        assertTrue(cancelled)
    }
}
