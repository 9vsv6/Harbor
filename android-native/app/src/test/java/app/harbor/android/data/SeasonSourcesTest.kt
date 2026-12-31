package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonSourcesTest {
    private fun ref(addon: String, group: String?, resolution: Int = 1080, binge: String? = null) =
        Playback.SourceRef(addon, resolution, group, emptyList(), streamKey = "$addon $group", bingeGroup = binge)

    @Test fun seasonsAreToldApart() {
        assertEquals("s2", SeasonSources.seasonOf("tt1:2:5"))
        assertEquals("all", SeasonSources.seasonOf("kitsu:44:5"))
        assertNull(SeasonSources.seasonOf("tt1"))
        assertNull(SeasonSources.seasonOf("kitsu:44"))
    }

    @Test fun oneReleaseIsRecognised() {
        assertTrue(SeasonSources.same(ref("a", "ntb"), ref("a", "ntb")))
        assertFalse(SeasonSources.same(ref("a", "ntb"), ref("a", "flux")))
        assertFalse(SeasonSources.same(ref("a", "ntb"), ref("a", "ntb", 2160)))
        assertTrue(SeasonSources.same(ref("a", "ntb", binge = "x"), ref("b", null, binge = "x")))
    }

    @Test fun oneMissingEpisodeKeepsTheSourceAndASecondLetsItGo() {
        val picked = ref("a", "ntb"); val other = ref("b", "flux")
        val first = SeasonSources.afterStart(null, "tt1:1:1", picked, 1)!!
        val missed = SeasonSources.afterStart(first, "tt1:1:2", other, 2)!!
        assertEquals(picked, missed.ref)
        assertEquals("the same episode again is not a second loss", picked, SeasonSources.afterStart(missed, "tt1:1:2", other, 3)!!.ref)
        assertEquals(picked, SeasonSources.afterStart(missed, "tt1:1:3", picked, 3)!!.ref)
        assertEquals(other, SeasonSources.afterStart(missed, "tt1:1:4", other, 4)!!.ref)
    }
}
