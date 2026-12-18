package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PrimaryProfileTest {
    private fun profile(id: String, kid: KidConfig? = null) = Profile(id, id, 0L, kid = kid)

    @Test fun `the stored primary stays while it exists`() =
        assertEquals("b", primaryAmong("b", listOf(profile("a"), profile("b"))))

    @Test fun `an only profile is primary when the stored one is gone`() =
        assertEquals("p_1", primaryAmong(MAIN_PROFILE, listOf(profile("p_1"))))

    @Test fun `a child's profile doesn't take over from a missing primary`() =
        assertEquals("b", primaryAmong(MAIN_PROFILE, listOf(profile("a", KidConfig()), profile("b"))))
}
