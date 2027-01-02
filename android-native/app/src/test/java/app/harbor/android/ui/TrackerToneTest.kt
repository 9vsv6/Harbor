package app.harbor.android.ui

import app.harbor.android.data.HeroTrackerActions
import app.harbor.android.data.MalLibrary
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackerToneTest {
    /** One status has one colour, whatever each tracker calls it. */
    @Test fun everyTrackersStatusesShareTheirColours() {
        val tones = (HeroTrackerActions.simklStatuses + HeroTrackerActions.anilistStatuses + MalLibrary.statuses)
            .groupBy({ it.second.lowercase() }, { trackerTone(it.first) })
        tones.forEach { (name, colours) -> assertEquals(name, 1, colours.toSet().size) }
        assertEquals(4, listOf("watching", "completed", "plantowatch", "dropped").map(::trackerTone).toSet().size)
    }
}
