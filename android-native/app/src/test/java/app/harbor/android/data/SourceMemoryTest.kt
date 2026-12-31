package app.harbor.android.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceMemoryTest {
    private val addon = Addon("https://a.example/manifest.json", Manifest(id = "a", name = "A"))
    private val other = Addon("https://b.example/manifest.json", Manifest(id = "b", name = "B"))
    private fun sources(n: Int) = List(n) { RankedStream(addon, Stream(name = "s$it", url = "https://a.example/$it")) }

    @After fun clean() = SourceMemory.clear()

    @Test fun aFoundListIsThereForTheSameTitleAndAddons() {
        SourceMemory.keep("movie", "tt1", listOf(addon), emptyList(), sources(3), complete = true)
        assertEquals(3, SourceMemory.of("movie", "tt1", listOf(addon), emptyList())?.list?.size)
        assertNull(SourceMemory.of("movie", "tt2", listOf(addon), emptyList()))
        // Another addon finds other sources.
        assertNull(SourceMemory.of("movie", "tt1", listOf(addon, other), emptyList()))
    }

    @Test fun halfASearchDoesNotReplaceAWholeOne() {
        fun keep(n: Int, complete: Boolean) = SourceMemory.keep("movie", "tt1", listOf(addon), emptyList(), sources(n), complete)
        fun now() = SourceMemory.of("movie", "tt1", listOf(addon), emptyList())!!
        keep(1, false)
        assertFalse(now().complete)
        keep(5, true)
        keep(2, false)
        assertTrue(now().complete)
        assertEquals(5, now().list.size)
        keep(4, true)
        assertEquals(4, now().list.size)
        // Nothing found leaves what was there.
        keep(0, true)
        assertEquals(4, now().list.size)
    }
}
