package app.harbor.android

import app.harbor.android.ui.pluginShortcuts
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginShortcutsTest {
    private val ids = listOf("a", "b", "c", "d", "e")

    @Test fun theLastUsedInYourOwnOrder() = assertEquals(listOf("b", "e"), pluginShortcuts(ids, listOf("a", "e", "b", "c"), "a", 2))

    @Test fun oneYouNeverOpenedFillsAFreePlace() = assertEquals(listOf("b", "c", "e"), pluginShortcuts(ids, listOf("e"), "a", 3))

    @Test fun noRoomShowsNone() = assertEquals(emptyList<String>(), pluginShortcuts(ids, listOf("b"), "a", -1))

    @Test fun oneRemovedSinceIsLeftOut() = assertEquals(listOf("b"), pluginShortcuts(listOf("a", "b"), listOf("gone", "b"), "a", 4))
}
