package app.harbor.android.data.iptv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Mirrors PC tests/iptv-bounded-response.test.ts. */
class IptvBoundedResponseTest {

    @Test
    fun boundedReaderPreservesUtf8AcrossSingleByteChunks() = runBlocking {
        val data = "#EXTM3U\nSão Paulo · 日本\n".toByteArray(Charsets.UTF_8)
        var idx = 0
        val source = object : BoundedChunkSource {
            override val contentLength: Long? = null
            override suspend fun readChunk(): ByteArray? =
                if (idx < data.size) byteArrayOf(data[idx++]) else null
            override fun cancel() {}
        }
        val text = BoundedResponse.readBoundedText({ source })
        assertEquals("#EXTM3U\nSão Paulo · 日本\n", text)
    }

    @Test
    fun declaredAndStreamedOversizedBodiesAreCancelledBeforeBuffering() = runBlocking {
        for (declared in listOf(true, false)) {
            var cancelled = false
            var sent = false
            val source = object : BoundedChunkSource {
                override val contentLength: Long? = if (declared) 32L else null
                override suspend fun readChunk(): ByteArray? {
                    if (sent) return null
                    sent = true
                    return ByteArray(32)
                }
                override fun cancel() {
                    cancelled = true
                }
            }
            try {
                BoundedResponse.readBoundedText({ source }, maxBytes = 16L)
                fail("Expected size limit failure (declared=$declared)")
            } catch (e: IOException) {
                assertTrue("Expected 'exceeds' in message: ${e.message}", e.message?.contains("exceeds") == true)
            }
            assertTrue("Expected underlying stream to be cancelled (declared=$declared)", cancelled)
        }
    }

    @Test
    fun connectedSilentBodyExpiresAndCancelsStream() = runBlocking {
        var cancelled = false
        val never = CompletableDeferred<ByteArray?>()
        val source = object : BoundedChunkSource {
            override val contentLength: Long? = null
            override suspend fun readChunk(): ByteArray? = never.await()
            override fun cancel() {
                cancelled = true
            }
        }
        try {
            BoundedResponse.readBoundedText({ source }, idleMs = 80L, totalMs = 2000L)
            fail("Expected idle timeout")
        } catch (e: BoundedTimeoutException) {
            assertTrue(e.message?.contains("stopped responding") == true)
        }
        assertTrue(cancelled)
    }

    @Test
    fun continuedSmallPacketsResetIdleButCannotExceedTotalDeadline() = runBlocking {
        var cancelled = false
        val source = object : BoundedChunkSource {
            override val contentLength: Long? = null
            override suspend fun readChunk(): ByteArray {
                delay(40L)
                return byteArrayOf(65)
            }
            override fun cancel() {
                cancelled = true
            }
        }
        try {
            BoundedResponse.readBoundedText({ source }, idleMs = 120L, totalMs = 180L)
            fail("Expected total deadline timeout")
        } catch (e: BoundedTimeoutException) {
            assertTrue("Expected 'took too long', got: ${e.message}", e.message?.contains("took too long") == true)
        }
        assertTrue(cancelled)
    }

    @Test
    fun coroutineCancellationCancelsUnderlyingSource() = runBlocking {
        var cancelled = false
        val gate = CompletableDeferred<Unit>()
        val never = CompletableDeferred<ByteArray?>()
        val source = object : BoundedChunkSource {
            override val contentLength: Long? = null
            override suspend fun readChunk(): ByteArray? {
                gate.complete(Unit)
                return never.await()
            }
            override fun cancel() {
                cancelled = true
            }
        }
        var caughtCancel = false
        val job = launch {
            try {
                BoundedResponse.readBoundedText({ source }, idleMs = 5000L, totalMs = 10_000L)
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        gate.await()
        job.cancel()
        job.join()
        assertTrue(caughtCancel)
        assertTrue(cancelled)
    }
}
