package app.harbor.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What people do first and most, recorded on a device: ./gradlew :app:generateBaselineProfile.
 *
 * startup() is only launch to Home's first rows; it alone feeds the startup profile, which puts that
 * code first in the APK (dexLayoutOptimization in app/). The journeys feed the baseline profile only.
 * Run it with a phone emulator and an Android TV emulator connected at once: each journey runs on its
 * kind of device and the plugin merges both into one profile.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startup() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        skipSetupIfShown()
        waitForHome()
    }

    @Test
    fun phone() {
        assumeFalse("Phones and tablets only", isTv)
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            pressHome()
            startActivityAndWait()
            skipSetupIfShown()
            waitForHome()
            phoneJourney()
        }
    }

    @Test
    fun tv() {
        assumeTrue("Android TV only", isTv)
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            pressHome()
            startActivityAndWait()
            skipSetupIfShown()
            waitForHome()
            tvJourney()
        }
    }
}
