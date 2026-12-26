package app.harbor.android.ui

import app.harbor.android.data.PageBlock
import app.harbor.android.data.PageLayout
import app.harbor.android.data.PageRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageBlocksEditorTest {
    private val hero = PageBlock(PageRows.HERO, "Featured banner")
    private val cw = PageBlock("cw", "Continue watching")
    private val trending = PageBlock("tmdb:Trending", "Trending")
    private val popular = PageBlock("tmdb:Popular", "Popular")

    @Test
    fun pageChoicesHideAnimeWhenSettingIsOn() {
        assertEquals(listOf("home", "movies", "shows", "anime"), PageBlocksChoices.pages(hideAnime = false).map { it.first })
        assertEquals(listOf("home", "movies", "shows"), PageBlocksChoices.pages(hideAnime = true).map { it.first })
        assertEquals("anime", PageBlocksChoices.resolvePage("anime", hideAnime = false))
        assertEquals("home", PageBlocksChoices.resolvePage("anime", hideAnime = true))
        assertEquals("movies", PageBlocksChoices.resolvePage("movies", hideAnime = true))
        assertEquals("home", PageBlocksChoices.resolvePage("unknown", hideAnime = false))
    }

    @Test
    fun heroStaysFirstAndCannotMove() {
        val state = BlockOrderState(
            blocks = listOf(cw, hero, trending, popular),
            layout = PageLayout(order = listOf(popular.id, PageRows.HERO, cw.id, trending.id)),
        )
        assertEquals(hero, state.hero)
        assertEquals(listOf(hero, popular, cw, trending), state.rows)
        assertEquals(listOf(popular, cw, trending), state.movable)
        assertNull(state.moved(PageRows.HERO, 1))
        assertNull(state.moved(PageRows.HERO, -1))
    }

    @Test
    fun movingRowsStopsAtEdgesAndClearsOrderWhenBackToDefault() {
        val start = BlockOrderState(listOf(hero, cw, trending, popular), PageLayout())
        assertNull(start.moved(cw.id, -1))
        assertNull(start.moved(popular.id, 1))

        val down = start.moved(cw.id, 1)!!
        assertEquals(listOf(hero, trending, cw, popular), down.rows)
        assertTrue(down.layout.changed)

        val downAgain = down.moved(cw.id, 1)!!
        assertEquals(listOf(hero, trending, popular, cw), downAgain.rows)
        assertNull(downAgain.moved(cw.id, 1))

        val back = downAgain.moved(cw.id, -1)!!.moved(cw.id, -1)!!
        assertEquals(listOf(hero, cw, trending, popular), back.rows)
        assertEquals(emptyList<String>(), back.layout.order)
        assertFalse(back.layout.changed)
    }

    @Test
    fun hiddenBlocksStayInPlaceAndCanBeToggledBack() {
        val start = BlockOrderState(listOf(hero, cw, trending), PageLayout())
        val hidHero = start.toggled(PageRows.HERO)
        assertTrue(hidHero.isHidden(PageRows.HERO))
        assertEquals(listOf(hero, cw, trending), hidHero.rows)
        assertTrue(hidHero.layout.changed)

        val hidCw = hidHero.toggled(cw.id)
        assertTrue(hidCw.isHidden(cw.id))
        assertEquals(listOf(hero, cw, trending), hidCw.rows)

        val moved = hidCw.moved(cw.id, 1)!!
        assertEquals(listOf(hero, trending, cw), moved.rows)
        assertTrue(moved.isHidden(cw.id))
        assertTrue(moved.isHidden(PageRows.HERO))

        val shownAgain = hidCw.toggled(PageRows.HERO).toggled(cw.id)
        assertFalse(shownAgain.isHidden(PageRows.HERO))
        assertFalse(shownAgain.isHidden(cw.id))
        assertFalse(shownAgain.layout.changed)
    }

    @Test
    fun emptyAndDuplicateBlocksAreHandled() {
        val empty = BlockOrderState(emptyList(), PageLayout())
        assertNull(empty.hero)
        assertEquals(emptyList<PageBlock>(), empty.rows)

        val dupes = BlockOrderState(listOf(hero, cw, cw, trending), PageLayout())
        assertEquals(listOf(hero, cw, trending), dupes.rows)
    }

    @Test
    fun movingPreservesAbsentBlocksInSavedOrder() {
        val state = BlockOrderState(
            blocks = listOf(hero, trending, popular),
            layout = PageLayout(order = listOf(trending.id, cw.id, popular.id)),
        )
        val moved = state.moved(popular.id, -1)!!
        assertEquals(listOf(popular, trending), moved.movable)
        assertTrue(cw.id in moved.layout.order)
    }
}
