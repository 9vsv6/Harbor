package app.harbor.android.ui.tv

import app.harbor.android.data.Addon
import app.harbor.android.data.Manifest
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SourceRowsTest {
    @Test
    fun `a row is found by its key`() {
        val addon = Addon("https://addon.example/manifest.json", Manifest("a", "A"))
        val items = List(3) { RankedStream(addon, Stream(name = "S$it", url = "https://host.example/$it")) }
        val rows = SourceRows(items)
        assertEquals(3, rows.at.size)
        items.forEachIndexed { i, item -> assertSame(item, rows.items[rows.at.getValue(rows.keys[i])]) }
    }
}
