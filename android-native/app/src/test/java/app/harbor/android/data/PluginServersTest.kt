package app.harbor.android.data

import app.harbor.android.data.plugins.PluginServers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginServersTest {
    private fun link(server: String, quality: String, url: String) = Stream(url = url, name = "Source\n$quality", title = server, description = server)
    private val earn = link("Earn", "720p", "https://a/1")
    private val dood = link("Dood", "720p", "https://b/1")
    private fun pick(last: Stream?, waited: Boolean, vararg links: Stream) = PluginServers.pick(links.toList(), last?.let(PluginServers::of), waited) { it }

    @After fun reset() = PluginServers.clear()

    @Test fun `a title played before waits for the server that played it`() {
        assertEquals(earn, pick(null, false, earn, dood))
        assertNull(pick(dood, false, earn))
        assertEquals(dood, pick(dood, false, earn, dood))
        assertEquals(earn, pick(dood, true, earn))
    }

    @Test fun `a server that failed is known by its next address and quality, and comes last`() {
        PluginServers.fail(earn)
        val again = link("Earn", "400p", "https://a/2")
        assertTrue(PluginServers.failed(again))
        assertEquals(listOf(dood, again), PluginServers.inOrder(listOf(again, dood), PluginServers.of(earn)) { it })
        assertNull(pick(null, false, again))
        assertEquals(again, pick(null, true, again))
        PluginServers.worked(again)
        assertFalse(PluginServers.failed(earn))
    }

    @Test fun `a failure is forgotten after a while`() {
        PluginServers.fail(earn, now = 0)
        assertTrue(PluginServers.failed(earn, now = 60_000))
        assertFalse(PluginServers.failed(earn, now = 11 * 60_000))
    }
}
