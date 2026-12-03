package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StremioSyncIdTest {
    @Test fun animeIsSavedUnderItsKitsuId() {
        assertEquals("kitsu:46474", StremioSync.cloudId("kitsu:46474"))
        assertEquals("tt0903747", StremioSync.cloudId("tt0903747"))
        assertEquals("tt0903747", StremioSync.cloudId("tt0903747:1:2"))
        assertEquals("tmdb:tv:1396", StremioSync.cloudId("tmdb:tv:1396"))
    }

    @Test fun idsStremioCantOpenStayLocal() {
        assertNull(StremioSync.cloudId("mal:52991"))
        assertNull(StremioSync.cloudId("anilist:154587"))
        assertNull(StremioSync.cloudId("kitsu:0"))
        assertNull(StremioSync.cloudId("kitsu:46474:3"))
    }
}
