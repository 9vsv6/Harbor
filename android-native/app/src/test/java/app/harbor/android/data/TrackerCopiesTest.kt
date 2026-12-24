package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrackerCopiesTest {
    private fun auth(token: String, key: String? = null, user: String = "me") = TrackerAuth("app", null, token, key, 1, user)
    private val phone = TrackerSettings(trakt = auth("t1", "tk1"), simkl = auth("s1"), anilist = auth("a1"), mal = auth("m1", "mk1"))

    @Test fun anotherDeviceNeverGetsAOneTimeKey() {
        val sent = TrackerCopies.forAnother(phone)
        assertNull(sent.trakt)
        assertEquals("m1", sent.mal?.accessToken)
        assertNull(sent.mal?.refreshToken)
        assertEquals(phone.simkl, sent.simkl)
        assertEquals(phone.anilist, sent.anilist)
    }

    @Test fun aTvKeepsItsOwnSignInsWhenThePhoneHasNone() {
        val tv = TrackerSettings(trakt = auth("t2", "tk2"), simkl = auth("s2"), anilist = auth("a2"))
        assertEquals(tv, TrackerCopies.merge(tv, TrackerSettings()))
        assertEquals(tv.trakt, TrackerCopies.merge(tv, TrackerCopies.forAnother(phone)).trakt)
    }

    @Test fun anOldBackupDoesNotBringBackASpentKey() {
        val now = phone.copy(trakt = auth("t9", "tk9"), mal = auth("m9", "mk9"))
        val merged = TrackerCopies.merge(now, phone)
        assertEquals("tk9", merged.trakt?.refreshToken)
        assertEquals("mk9", merged.mal?.refreshToken)
        // Another account in the backup is what you asked to restore.
        assertEquals("tk5", TrackerCopies.merge(now, TrackerSettings(trakt = auth("t5", "tk5", "other"))).trakt?.refreshToken)
        // A new phone has nothing of its own: the backup's sign-ins come whole.
        assertEquals(phone, TrackerCopies.merge(TrackerSettings(), phone))
    }

    @Test fun oneUnreadableTrackerKeepsTheOthers() {
        assertEquals(phone, TrackerCopies.read(TrackerCopies.write(phone)))
        val read = TrackerCopies.read("""{"trakt":{"accessToken":"x"},"simkl":{"clientId":"c","accessToken":"s"},"letterboxd":{"username":"u"}}""")
        assertNull(read.trakt)
        assertNull(read.letterboxd)
        assertNotNull(read.simkl)
        assertEquals(TrackerSettings(), TrackerCopies.read("broken"))
    }

    @Test fun onlyTrackerKeysAreTouched() {
        assertEquals(listOf(true, true, false), listOf("trackers", "trackers@kid", "trackersPage").map(TrackerCopies::isKey))
    }
}
