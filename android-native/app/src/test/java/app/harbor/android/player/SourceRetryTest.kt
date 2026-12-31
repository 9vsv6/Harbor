package app.harbor.android.player

import app.harbor.android.data.Stream
import app.harbor.android.player.SourceRetry.Step
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceRetryTest {
    @After fun reset() = DeadSources.clear()

    private fun step(sec: Int, auto: Boolean = true, attempt: Int = 0, skip: Boolean = false, wait: Int = 10, p2p: Boolean = false, moving: Boolean = false) =
        SourceRetry.step(sec * 1_000L, auto, attempt, skip, wait, p2p, moving)

    @Test fun `autoplay's pick gives way after 18 seconds, your own only says so after 45`() {
        assertEquals(Step.Wait, step(17))
        assertEquals(Step.Next, step(18))
        assertEquals(Step.Wait, step(44, auto = false))
        assertEquals(Step.Tell, step(45, auto = false))
    }

    @Test fun `skipping stalled streams is only for what autoplay picked, and not for the last try`() {
        assertEquals(Step.Next, step(10, skip = true))
        assertEquals(Step.Wait, step(10, skip = true, auto = false))
        assertEquals(Step.Wait, step(10, skip = true, attempt = SourceRetry.MAX_ATTEMPTS))
        assertEquals(Step.Wait, step(4, skip = true, wait = 1))
    }

    @Test fun `a torrent gets longer, and as long as it needs while it downloads`() {
        assertEquals(Step.Wait, step(60, p2p = true))
        assertEquals(Step.Next, step(75, p2p = true))
        assertEquals(Step.Wait, step(300, p2p = true, moving = true))
        assertEquals(Step.Wait, step(300, p2p = true, auto = false))
        assertEquals(Step.Next, step(10, p2p = true, skip = true))
    }

    @Test fun `messages are PC's`() {
        assertEquals("This source didn't respond", SourceRetry.describe(0).title)
        assertEquals("Harbor couldn't play this source", SourceRetry.describe(0, opened = true).title)
        assertEquals("This link no longer works", SourceRetry.describe(404, brokeOff = true).title)
        assertEquals("The stream broke off", SourceRetry.describe(503, brokeOff = true).title)
        assertEquals("This source rejected the stream", SourceRetry.describe(403).title)
        assertEquals("This source is down", SourceRetry.describe(502).title)
        assertEquals("Harbor couldn't start any source", SourceRetry.describe(403, exhausted = true).title)
    }

    @Test fun `a failed source is avoided for a while, a refused one for hours`() {
        val busy = Stream(url = "https://a.test/1")
        val refused = Stream(infoHash = "ABC", fileIdx = 2)
        DeadSources.mark(busy, 429, now = 0)
        DeadSources.mark(refused, 403, now = 0)
        val quarter = 15 * 60 * 1_000L
        assertTrue(DeadSources.has(busy, 1_000))
        assertFalse(DeadSources.has(busy, quarter))
        assertTrue(DeadSources.has(Stream(infoHash = "abc", fileIdx = 2), quarter))
        assertFalse(DeadSources.has(Stream(infoHash = "abc", fileIdx = 3), quarter))
        assertFalse(DeadSources.has(Stream(name = "no address"), 1_000))
    }
}
