package app.harbor.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNewsTest {
    @Test
    fun whatWasSeenIsNoLongerNew() {
        assertEquals(SettingsNews.items, SettingsNews.unseen(emptySet()))
        assertTrue("bar-order" !in SettingsNews.unseen(setOf("bar-order")).map { it.id })
        assertTrue(SettingsNews.unseen(SettingsNews.items.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun everyItemHasItsOwnIdAndARealPage() {
        assertEquals(SettingsNews.items.size, SettingsNews.items.map { it.id }.toSet().size)
        val pages = Class.forName("app.harbor.android.ui.Section").enumConstants!!.map { (it as Enum<*>).name }
        SettingsNews.items.forEach { assertTrue(it.page, it.page in pages) }
    }
}
