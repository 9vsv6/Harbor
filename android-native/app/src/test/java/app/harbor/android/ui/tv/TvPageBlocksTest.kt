package app.harbor.android.ui.tv

import android.view.KeyEvent
import app.harbor.android.data.PageBlock
import app.harbor.android.data.PageLayout
import app.harbor.android.data.PageRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPageBlocksTest {
    private val sampleBlocks = listOf(
        PageBlock(PageRows.HERO, "Featured"),
        PageBlock("cw", "Continue watching"),
        PageBlock("tmdb:Trending", "Trending"),
        PageBlock("tmdb:Popular", "Popular"),
        PageBlock("tmdb:Top Rated", "Top Rated"),
    )

    @Test fun tvPageTabsOmitsAnimeWhenHidden() {
        assertEquals(
            listOf("home", "movies", "shows", "anime"),
            tvPageTabs(hideAnime = false).map { it.id },
        )
        assertEquals(
            listOf("home", "movies", "shows"),
            tvPageTabs(hideAnime = true).map { it.id },
        )
        assertEquals("home", resolveSelectedPage("anime", tvPageTabs(hideAnime = true)))
        assertEquals("shows", resolveSelectedPage("shows", tvPageTabs(hideAnime = true)))
    }

    @Test fun tvVisibleBlocksExcludesHeroAndRespectsUserOrder() {
        val defaultVisible = tvVisibleBlocks(sampleBlocks, PageLayout())
        assertEquals(listOf("cw", "tmdb:Trending", "tmdb:Popular", "tmdb:Top Rated"), defaultVisible.map { it.id })

        val custom = PageLayout(order = listOf("tmdb:Popular", "cw", "tmdb:Trending", "tmdb:Top Rated"))
        assertEquals(
            listOf("tmdb:Popular", "cw", "tmdb:Trending", "tmdb:Top Rated"),
            tvVisibleBlocks(sampleBlocks, custom).map { it.id },
        )

        assertTrue(tvVisibleBlocks(listOf(PageBlock(PageRows.HERO, "Featured")), PageLayout()).isEmpty())
        assertTrue(tvVisibleBlocks(emptyList(), PageLayout()).isEmpty())
    }

    @Test fun moveBlockStepMovesOnePlaceAndClampsAtEdges() {
        val start = PageLayout()
        // Cannot move first item further up.
        assertEquals(start, moveBlockStep(start, sampleBlocks, "cw", -1))

        // Move Trending up to index 0.
        val movedUp = moveBlockStep(start, sampleBlocks, "tmdb:Trending", -1)
        assertEquals(
            listOf("tmdb:Trending", "cw", "tmdb:Popular", "tmdb:Top Rated"),
            tvVisibleBlocks(sampleBlocks, movedUp).map { it.id },
        )
        assertTrue(movedUp.changed)

        // Move Trending back down to its original place: order resets to empty.
        val backToDefault = moveBlockStep(movedUp, sampleBlocks, "tmdb:Trending", +1)
        assertEquals(emptyList<String>(), backToDefault.order)
        assertFalse(backToDefault.changed)

        // Cannot move last item further down.
        assertEquals(start, moveBlockStep(start, sampleBlocks, "tmdb:Top Rated", +1))

        // Hero or unknown block ids are safely ignored.
        assertEquals(start, moveBlockStep(start, sampleBlocks, PageRows.HERO, +1))
        assertEquals(start, moveBlockStep(start, sampleBlocks, "missing", +1))
    }

    @Test fun moveBlockStepPreservesHiddenAndAbsentOrderEntries() {
        val layout = PageLayout(
            order = listOf("cw", "absent-row", "tmdb:Trending", "tmdb:Popular", "tmdb:Top Rated"),
            hidden = listOf("tmdb:Popular"),
        )
        val moved = moveBlockStep(layout, sampleBlocks, "tmdb:Popular", -1)
        assertEquals(listOf("tmdb:Popular"), moved.hidden)
        assertEquals(
            listOf("cw", "tmdb:Popular", "tmdb:Trending", "tmdb:Top Rated"),
            tvVisibleBlocks(sampleBlocks, moved).map { it.id },
        )
        assertTrue("absent-row" in moved.order)
    }

    @Test fun toggleBlockHiddenAddsAndRemoves() {
        val hidden = toggleBlockHidden(PageLayout(), "tmdb:Trending")
        assertEquals(listOf("tmdb:Trending"), hidden.hidden)
        assertTrue(hidden.changed)

        val shown = toggleBlockHidden(hidden, "tmdb:Trending")
        assertEquals(emptyList<String>(), shown.hidden)
        assertFalse(shown.changed)
    }

    @Test fun backHandlingNeverClosesPaneDuringChoicesOrMoving() {
        assertNull(handleBlockEditBack(BlockEditState.Idle))

        val fromChoices = handleBlockEditBack(BlockEditState.Choices("cw"))
        assertEquals(BlockEditState.Idle to "cw", fromChoices)

        val fromMoving = handleBlockEditBack(BlockEditState.Moving("cw"))
        assertEquals(BlockEditState.Idle to "cw", fromMoving)
    }

    @Test fun moveRepeatGateAllowsFreshPressesAndThrottlesHeldRepeats() {
        val gate = MoveRepeatGate(minIntervalMs = 110L, maxEventAgeMs = 120L)

        // Fresh press always accepted.
        assertTrue(gate.shouldAccept(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = 0, downTime = 1000L, eventTime = 1000L, nowMs = 1000L))
        // Rapid repeat before minIntervalMs rejected.
        assertFalse(gate.shouldAccept(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = 1, downTime = 1000L, eventTime = 1050L, nowMs = 1050L))
        // Repeat after minIntervalMs accepted.
        assertTrue(gate.shouldAccept(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = 2, downTime = 1000L, eventTime = 1120L, nowMs = 1120L))
        // Stale queued repeat dropped.
        assertFalse(gate.shouldAccept(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = 3, downTime = 1000L, eventTime = 1120L, nowMs = 1300L))
        // Fresh tap accepted immediately regardless of lastAcceptedAt.
        assertTrue(gate.shouldAccept(KeyEvent.KEYCODE_DPAD_UP, repeatCount = 0, downTime = 1150L, eventTime = 1150L, nowMs = 1150L))
    }

    @Test fun scrollDeltaKeepsMovedItemInsideMarginBand() {
        // Inside safe band [70, 430].
        assertEquals(0f, scrollDeltaForVisibleItem(itemOffset = 180, itemSize = 50, viewportStart = 0, viewportEnd = 500, margin = 70), 0.01f)
        // Too close to top edge.
        assertEquals(-40f, scrollDeltaForVisibleItem(itemOffset = 30, itemSize = 50, viewportStart = 0, viewportEnd = 500, margin = 70), 0.01f)
        // Too close to bottom edge.
        assertEquals(30f, scrollDeltaForVisibleItem(itemOffset = 410, itemSize = 50, viewportStart = 0, viewportEnd = 500, margin = 70), 0.01f)
        // Tiny viewport clamps margin so topBound never exceeds bottomBound.
        assertEquals(0f, scrollDeltaForVisibleItem(itemOffset = 20, itemSize = 60, viewportStart = 0, viewportEnd = 100, margin = 70), 0.01f)
    }
}
