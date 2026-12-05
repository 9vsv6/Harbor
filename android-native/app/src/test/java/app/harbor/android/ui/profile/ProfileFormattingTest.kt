package app.harbor.android.ui.profile

import app.harbor.android.data.HarborProfile
import org.junit.Assert.*
import org.junit.Test

class ProfileFormattingTest {
    @Test
    fun watchTimeMatchesDesktopTrackingAndEstimation() {
        assertEquals("M 01  D 01  H 02", watchTime(HarborProfile.Counts(hoursWatched = 746)))
        assertEquals("Y 01  M 00  D 00", watchTime(HarborProfile.Counts(hoursWatched = 8640)))
        assertEquals("M 00  D 00  H 02", watchTime(HarborProfile.Counts(moviesWatched = 1)))
        assertEquals("M 00  D 00  H 03", watchTime(HarborProfile.Counts(hoursWatched = 3, minutesWatched = 1)))
    }

    @Test
    fun socialsUseDesktopNormalizationAndFixedHttpsHosts() {
        assertEquals("captain#1234", ProfileSocialServices.normalize("discord", " @captain#1234 "))
        assertEquals("https://youtube.com/@captain", ProfileSocialServices.url("youtube", "@captain"))
        assertNull(ProfileSocialServices.url("discord", "captain"))
        assertNull(ProfileSocialServices.url("unknown", "https://example.com"))
    }

    @Test
    fun aboutRendersTextAndStylesWithoutExecutingEmbeds() {
        val about = profileBbcode("[b]Hello[/b] [i]Harbor[/i] [url=javascript:alert(1)]link[/url]")
        assertEquals("Hello Harbor link", about.text)
        assertEquals(2, about.spanStyles.size)
        assertTrue(about.getStringAnnotations(0, about.length).isEmpty())
    }
}
