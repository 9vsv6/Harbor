package app.harbor.android.data

import app.harbor.android.data.profilesync.ProfileSyncPrefs
import app.harbor.android.data.profilesync.SyncPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRowsTest {
    private val page = listOf(PageRows.HERO, "cw", "a", "b", "c")

    @Test fun anUntouchedPageKeepsItsOwnOrder() {
        val rows = listOf("a", "b", "a2")
        assertEquals(rows, PageRows.show(rows, PageLayout()) { it.take(1) })
        assertFalse(PageLayout().changed)
    }

    @Test fun blocksMoveAndTheBannerDoesNot() {
        val moved = PageRows.move(PageLayout(), page, "c", 0)
        assertEquals(listOf("c", "cw", "a", "b"), moved.order)
        assertEquals(moved, PageRows.move(moved, page, PageRows.HERO, 2))
        assertEquals(moved, PageRows.move(moved, page, "c", 9))
        assertTrue(PageRows.move(moved, page, "c", 3).order.isEmpty())
    }

    @Test fun aNewRowGoesAfterTheOneItFollows() {
        val layout = PageLayout(order = listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "new", "b"), PageRows.arranged(listOf("a", "new", "b", "c"), layout))
    }

    @Test fun aBlockThatIsAwayKeepsItsPlace() {
        val layout = PageLayout(order = listOf("a", "cw", "b", "c"))
        // Nothing is being watched today.
        val moved = PageRows.move(layout, listOf("a", "b", "c"), "c", 0)
        assertEquals(listOf("c", "a", "cw", "b"), moved.order)
    }

    @Test fun hiddenBlocksGoAndComeBack() {
        val hidden = PageRows.toggle(PageLayout(), "a")
        assertEquals(listOf("b", "c"), PageRows.show(listOf("a", "b", "a", "c"), hidden) { it })
        assertFalse(PageRows.toggle(hidden, "a").changed)
    }

    @Test fun theDaysRowsShareAnId() {
        val moods = HarborRows.moods()
        assertEquals(6, moods.size)
        moods.forEach { (title, _) -> assertEquals(PageRows.MOODS, PageRows.id("tmdb/discover/movie", title)) }
        assertEquals(PageRows.SERVICE_PICK, PageRows.id("x", "On Netflix, picked for you"))
        (HarborRows.home() + HarborRows.shows()).forEach { assertEquals("tmdb:${it.title}", PageRows.id("x", it.title)) }
        assertEquals("mal-watching", PageRows.id("mal-watching", null))
    }

    @Test fun arrangementsAreSavedAndTravel() {
        val mine = AppSettings().withPageLayout("home", PageLayout(listOf("b", "a"), listOf("cw")))
        assertEquals(mine.pageLayout("home"), savedSettings(encodeSettings(mine)).pageLayout("home"))
        assertEquals(AppSettings(), mine.withPageLayout("home", PageLayout()))
        fun prefs(s: AppSettings) = SyncPrefs(s, PlayerPrefs(), false)
        val doc = ProfileSyncPrefs.read(prefs(mine), false, null)
        assertEquals(mine.pageLayout("home"), ProfileSyncPrefs.apply(prefs(AppSettings()), doc, false).settings.pageLayout("home"))
        // Back to Harbor's own order travels too.
        val reset = ProfileSyncPrefs.read(prefs(AppSettings()), false, doc)
        assertFalse(ProfileSyncPrefs.apply(prefs(mine), reset, false).settings.pageLayout("home").changed)
    }
}
