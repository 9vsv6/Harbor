package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MidwinterTest {
    @Test
    fun inSeasonCoversAllOfDecemberOnly() {
        assertFalse(Midwinter.inSeason(LocalDate.of(2026, 11, 30)))
        assertTrue(Midwinter.inSeason(LocalDate.of(2026, 12, 1)))
        assertTrue(Midwinter.inSeason(LocalDate.of(2026, 12, 24)))
        assertTrue(Midwinter.inSeason(LocalDate.of(2026, 12, 31)))
        assertFalse(Midwinter.inSeason(LocalDate.of(2027, 1, 1)))
        assertFalse(Midwinter.inSeason(LocalDate.of(2026, 10, 31)))
    }

    @Test
    fun adventDoorsOpenTracksDecemberDayUpTo24() {
        assertEquals(0, Midwinter.adventDoorsOpen(24, LocalDate.of(2026, 11, 30)))
        assertEquals(1, Midwinter.adventDoorsOpen(24, LocalDate.of(2026, 12, 1)))
        assertEquals(17, Midwinter.adventDoorsOpen(24, LocalDate.of(2026, 12, 17)))
        assertEquals(24, Midwinter.adventDoorsOpen(24, LocalDate.of(2026, 12, 24)))
        assertEquals(24, Midwinter.adventDoorsOpen(24, LocalDate.of(2026, 12, 29)))
    }

    @Test
    fun todayPickUsesAdventDoorThenAfterChristmas() {
        val advent = (1..24).map { Meta(id = "ttA$it", type = "movie", name = "Advent $it") }
        val after = (1..7).map { Meta(id = "ttB$it", type = "movie", name = "After $it") }
        val data = MidwinterData(advent = advent, afterChristmas = after)
        assertEquals("ttA1", Midwinter.todayPick(data, LocalDate.of(2026, 12, 1))?.id)
        assertEquals("ttA24", Midwinter.todayPick(data, LocalDate.of(2026, 12, 24))?.id)
        assertEquals("ttB1", Midwinter.todayPick(data, LocalDate.of(2026, 12, 25))?.id)
        assertEquals("ttB7", Midwinter.todayPick(data, LocalDate.of(2026, 12, 31))?.id)
    }

    @Test
    fun runtimeMinutesParsesMinutesAndHours() {
        assertEquals(103, Midwinter.runtimeMinutes(Meta(id = "1", type = "movie", runtime = "103 min")))
        assertEquals(95, Midwinter.runtimeMinutes(Meta(id = "2", type = "movie", runtime = "1h 35m")))
        assertEquals(0, Midwinter.runtimeMinutes(Meta(id = "3", type = "movie", runtime = null)))
    }

    @Test
    fun nightPlansRespectTimeBudgetAndFilmCount() {
        val films = listOf(
            Meta(id = "tt1", type = "movie", name = "One", runtime = "90 min"),
            Meta(id = "tt2", type = "movie", name = "Two", runtime = "100 min"),
            Meta(id = "tt3", type = "movie", name = "Three", runtime = "110 min"),
            Meta(id = "tt4", type = "movie", name = "Four", runtime = "85 min"),
        )
        val doubleFeature = Midwinter.planNight(films, maxMinutes = 240, count = 2)
        assertEquals(2, doubleFeature.size)
        assertTrue(doubleFeature.sumOf { Midwinter.runtimeMinutes(it) } <= 240)

        val marathon = Midwinter.planNight(films, maxMinutes = 360, count = 3)
        assertEquals(3, marathon.size)
        assertTrue(marathon.sumOf { Midwinter.runtimeMinutes(it) } <= 360)

        val single = Midwinter.planNight(films, maxMinutes = 120, count = 1)
        assertEquals(1, single.size)
    }

    @Test
    fun daysToChristmasCountsDownToZeroOnThe25thThenNull() {
        assertNull(Midwinter.daysToChristmas(LocalDate.of(2026, 11, 30)))
        assertEquals(24, Midwinter.daysToChristmas(LocalDate.of(2026, 12, 1)))
        assertEquals(1, Midwinter.daysToChristmas(LocalDate.of(2026, 12, 24)))
        assertEquals(0, Midwinter.daysToChristmas(LocalDate.of(2026, 12, 25)))
        assertNull(Midwinter.daysToChristmas(LocalDate.of(2026, 12, 26)))
        assertNull(Midwinter.daysToChristmas(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun todaysDoorCoversDec1Through24Only() {
        assertEquals(0, Midwinter.todaysDoor(24, LocalDate.of(2026, 11, 30)))
        assertEquals(1, Midwinter.todaysDoor(24, LocalDate.of(2026, 12, 1)))
        assertEquals(15, Midwinter.todaysDoor(24, LocalDate.of(2026, 12, 15)))
        assertEquals(24, Midwinter.todaysDoor(24, LocalDate.of(2026, 12, 24)))
        assertEquals(0, Midwinter.todaysDoor(24, LocalDate.of(2026, 12, 25)))
        assertEquals(0, Midwinter.todaysDoor(24, LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun countdownPartsSplitsAroundNumberPreservingSpacesAndOrder() {
        assertEquals("" to " days to Christmas", Midwinter.countdownParts("15 days to Christmas", 15))
        assertEquals("Noch " to " Tage bis Weihnachten", Midwinter.countdownParts("Noch 15 Tage bis Weihnachten", 15))
        assertEquals("クリスマスまであと" to "日", Midwinter.countdownParts("クリスマスまであと15日", 15))
        assertNull(Midwinter.countdownParts("150 days", 15))
        assertNull(Midwinter.countdownParts("Merry Christmas", 15))
    }

    @Test
    fun adventGiftDelayWavesEarlierDoorsAndPausesBeforeToday() {
        assertEquals(0, Midwinter.adventGiftDelayMs(0, isToday = false))
        assertEquals(60, Midwinter.adventGiftDelayMs(1, isToday = false))
        assertEquals(600, Midwinter.adventGiftDelayMs(20, isToday = false))
        assertEquals(900, Midwinter.adventGiftDelayMs(20, isToday = true))
        assertTrue(Midwinter.adventGiftDelayMs(14, isToday = true) > Midwinter.adventGiftDelayMs(13, isToday = false))
    }

    @Test
    fun giftWrapFrameUnwrapsFromClosedToHidden() {
        val wrapped = Midwinter.giftWrapFrame(elapsedMs = 0f, delayMs = 120)
        assertTrue(wrapped.visible)
        assertEquals(0f, wrapped.paperSplit, 0.001f)
        assertEquals(1f, wrapped.bowAlpha, 0.001f)
        assertEquals(1f, wrapped.horizontalRibbonAlpha, 0.001f)

        val mid = Midwinter.giftWrapFrame(elapsedMs = 620f, delayMs = 120)
        assertTrue(mid.visible)
        assertTrue(mid.paperSplit > 0f && mid.paperSplit < 1f)
        assertEquals(0f, mid.bowAlpha, 0.001f)

        val done = Midwinter.giftWrapFrame(elapsedMs = 1200f, delayMs = 120)
        assertFalse(done.visible)
    }
}
