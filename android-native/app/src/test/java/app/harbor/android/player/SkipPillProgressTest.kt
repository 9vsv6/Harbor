package app.harbor.android.player

import app.harbor.android.data.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipPillProgressTest {
    @Test fun startsAtAppearanceAndEndsAtGuard() {
        assertEquals(0f, SkipPillProgress.segment(0, 20_750, 10_000, 10_000))
        assertEquals(0.5f, SkipPillProgress.segment(0, 20_750, 10_000, 15_000))
        assertEquals(1f, SkipPillProgress.segment(0, 20_750, 10_000, 21_000))
    }

    @Test fun windowIsCappedByRemainingSegment() {
        assertEquals(10_000L, SkipPillProgress.window(0, 20_750, 0, 10))
        assertEquals(5_000L, SkipPillProgress.window(0, 20_750, 15_000, 10))
        assertEquals(0L, SkipPillProgress.window(0, 20_750, 0, 0))
    }

    @Test fun creditsThatRunToTheEndLeadToTheNextEpisode() {
        val outro = SkipSegment(SkipSegment.Kind.Outro, 1_300_000, 1_437_000)
        assertTrue(SkipPillProgress.outroLeadsToNext(outro, 1_440_000, hasNext = true))
        // Unknown length counts as the end, as on PC.
        assertTrue(SkipPillProgress.outroLeadsToNext(outro, 0, hasNext = true))
    }

    @Test fun creditsFollowedByAScenePlayOn() {
        val outro = SkipSegment(SkipSegment.Kind.Outro, 1_300_000, 1_380_000)
        assertFalse(SkipPillProgress.outroLeadsToNext(outro, 1_440_000, hasNext = true))
        assertFalse(SkipPillProgress.outroLeadsToNext(SkipSegment(SkipSegment.Kind.Outro, 1_300_000, 1_437_000), 1_440_000, hasNext = false))
        assertFalse(SkipPillProgress.outroLeadsToNext(SkipSegment(SkipSegment.Kind.Intro, 0, 90_000), 90_000, hasNext = true))
        assertFalse(SkipPillProgress.outroLeadsToNext(null, 1_440_000, hasNext = true))
    }
}
