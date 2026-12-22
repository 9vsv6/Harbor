package app.harbor.android.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileSocialIconsTest {
    @Test fun arcFlagsWrittenTogetherAreSpacedApart() {
        assertEquals("M20.317 4.3698a19.7913 19.7913 0 0 0 -4.8851 -1.5152.0741.0741 0 0 0 -.0785.0371c-.211.3753".replace(".0741.0741 0", " .0741 .0741 0").replace("-.0785.0371c", "-.0785 .0371c"),
            ProfileSocialIcons.spacedArcs("M20.317 4.3698a19.7913 19.7913 0 00-4.8851-1.5152.0741.0741 0 00-.0785.0371c-.211.3753"))
    }

    @Test fun arcsAlreadySpacedKeepTheirNumbers() {
        assertEquals("M1 2A3 4 0 1 0 5 6L7 8z", ProfileSocialIcons.spacedArcs("M1 2A3,4 0 1,0 5,6L7 8z"))
    }
}
