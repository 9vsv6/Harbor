package app.harbor.android.data.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginHistoryTest {
    private fun ep(season: Int?, episode: Int?, data: String) = PluginBrowse.Episode(season, episode, null, null, null, data)
    private val item = PluginBrowse.Item("p|api|/show", "p", "api", "/show", "Show", "poster", mapOf("Referer" to "site"), true)
    private fun title(vararg e: PluginBrowse.Episode, movie: String? = null) =
        PluginBrowse.Title(item, "The Show", 2020, null, null, "back", emptyList(), movie, e.toList())

    @Test fun `the next episode crosses into the next season`() {
        val list = listOf(ep(1, 1, "a"), ep(1, 2, "b"), ep(2, 1, "c"))
        assertEquals("b", PluginHistory.next(list, "a", 1, 1)?.data)
        assertEquals("c", PluginHistory.next(list, "b", 1, 2)?.data)
        assertNull(PluginHistory.next(list, "c", 2, 1))
    }

    @Test fun `a dub is followed by a dub`() {
        val list = listOf(ep(null, 1, "s1"), ep(null, 1, "d1"), ep(null, 2, "s2"), ep(null, 2, "d2"), ep(null, 3, "s3"))
        assertEquals("d2", PluginHistory.next(list, "d1", null, 1)?.data)
        assertEquals("s2", PluginHistory.next(list, "s1", null, 1)?.data)
        assertEquals("s3", PluginHistory.next(list, "d2", null, 2)?.data)
    }

    @Test fun `an episode whose link changed is found by its number, one without a number by its place`() {
        assertEquals("b", PluginHistory.next(listOf(ep(1, 1, "a"), ep(1, 2, "b")), "old", 1, 1)?.data)
        assertEquals("y", PluginHistory.next(listOf(ep(null, null, "x"), ep(null, null, "y")), "x", null, null)?.data)
        assertNull(PluginHistory.next(listOf(ep(1, 1, "a")), "old", null, null))
    }

    @Test fun `an entry takes its episode from the opened page and keeps it after a restart`() {
        val first = PluginHistory.entry(item.key, "b", 60_000, 600_000, null, item, title(ep(1, 1, "a"), ep(1, 2, "b")), 5)!!
        assertEquals("The Show", first.name); assertEquals(2, first.episode); assertTrue(first.series)
        assertEquals("poster", first.poster); assertEquals("back", first.background)
        val later = PluginHistory.entry(item.key, "b", 90_000, 600_000, first, item, null, 9)!!
        assertEquals(2, later.episode); assertEquals("The Show", later.name); assertEquals(90_000L, later.positionMs)
        assertNull(PluginHistory.entry("x", "b", 1, 2, null, null, null, 9))
    }

    @Test fun `a film stays a film though its plugin called it a series`() {
        assertEquals("movie", PluginHistory.card(PluginHistory.entry(item.key, "m", 60_000, 600_000, null, item, title(movie = "m"), 5)!!).meta.type)
    }

    @Test fun `labels read as the title pages write them`() {
        val e = PluginHistory.entry(item.key, "b", 60_000, 600_000, null, item, title(ep(null, 2, "b")), 5)!!
        assertEquals("E2", PluginHistory.label(PluginHistory.card(e)))
        assertEquals("S1E2", PluginHistory.label(PluginHistory.card(e.copy(season = 1))))
        assertNull(PluginHistory.label(PluginHistory.card(e.copy(episode = null))))
    }
}
