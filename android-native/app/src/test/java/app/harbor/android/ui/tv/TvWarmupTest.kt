package app.harbor.android.ui.tv

import app.harbor.android.data.Meta
import app.harbor.android.data.CwItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TvWarmupTest {
    private fun meta(id: String) = Meta(id = id, type = "movie", name = id)
    private fun watching(id: String) = CwItem(meta(id), id, 1, 2, null, null, 0)
    private fun row(key: String, n: Int) = TvRow(key, key, metas = (1..n).map { meta("$key$it") })

    @Test fun `the posters are the first cards of the first rows, each once`() {
        val rows = listOf(row("a", 20), TvRow("none", "none"), TvRow("b", "b", metas = listOf(meta("a1"), meta("b1"))), row("c", 3))
        assertEquals(listOf("a1", "a2", "a3", "b1"), TvWarmup.posters(rows, 2, 3).map { it.id })
    }

    @Test fun `the spotlight's first titles are Continue watching's when there is one`() {
        val cw = TvRow("cw", "cw", cw = listOf(watching("w1"), watching("w2")))
        assertEquals(listOf("w1"), TvWarmup.spotlights(listOf(cw, row("a", 5)), 1).map { it.id })
        assertEquals(listOf("a1", "a2"), TvWarmup.spotlights(listOf(row("a", 5)), 2).map { it.id })
        assertTrue(TvWarmup.spotlights(emptyList(), 2).isEmpty())
    }

    @Test fun `a failing job counts as done and only so many run at once`() = runBlocking {
        val running = AtomicInteger(); val most = AtomicInteger(); val seen = AtomicInteger()
        val jobs = List(12) { i ->
            suspend {
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                try { delay(5); if (i == 3) error("no picture") } finally { running.decrementAndGet() }
                Unit
            }
        }
        TvWarmup.all(jobs, 3) { seen.incrementAndGet() }
        assertEquals(12, seen.get())
        assertTrue(most.get() <= 3)
    }
}
