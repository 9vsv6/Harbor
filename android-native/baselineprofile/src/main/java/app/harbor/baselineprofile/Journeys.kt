package app.harbor.baselineprofile

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** Harbor's application id (release, and the nonMinifiedRelease/benchmarkRelease builds these tests install). */
const val PACKAGE = "app.harbor.android"

/** The device runs the tests as a TV (Big Picture), as Harbor decides it in ui/TvFocus.kt. */
val isTv: Boolean by lazy {
    val context = InstrumentationRegistry.getInstrumentation().context
    val ui = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    ui == Configuration.UI_MODE_TYPE_TELEVISION || context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

/**
 * A fresh install opens on first-launch setup, not Home. Skips it the first time (its close button on
 * phones, "Skip setup" on TV), and lets Android's notification question through without a dialog.
 * Expects the device in English.
 */
fun MacrobenchmarkScope.skipSetupIfShown() {
    device.executeShellCommand("pm grant $PACKAGE android.permission.POST_NOTIFICATIONS")
    repeat(3) {
        val skip = device.findObject(By.desc("Skip setup")) ?: device.findObject(By.text("Skip setup"))
        if (skip != null) {
            skip.click()
            device.wait(Until.gone(By.text("Skip setup")), 5_000)
            return
        }
        // The welcome page may only offer "Get started"; the next page has the skip.
        val start = device.findObject(By.text("Get started")) ?: return
        start.click()
        Thread.sleep(1_000)
    }
}

/** Home's first rows (from the network on a fresh install). */
fun MacrobenchmarkScope.waitForHome() {
    device.wait(Until.hasObject(By.textContains("Top 10")), 30_000)
}

/** Home's rows by touch, then a title page and back. */
fun MacrobenchmarkScope.phoneJourney() {
    val w = device.displayWidth
    val h = device.displayHeight
    // Swipes by screen position: Compose rebuilds its nodes as the list scrolls.
    repeat(3) { device.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 12); device.waitForIdle() }
    repeat(2) { device.swipe(w * 4 / 5, h / 2, w / 5, h / 2, 10); device.waitForIdle() }
    repeat(3) { device.swipe(w / 2, h / 4, w / 2, h * 3 / 4, 12); device.waitForIdle() }
    // A title page: the first poster under the first row's header.
    device.findObject(By.textContains("Top 10"))?.visibleBounds?.let { header ->
        device.click(header.left + w / 8, header.bottom + h / 8)
        device.wait(Until.hasObject(By.text("Back")), 10_000)
        Thread.sleep(3_000)
        device.swipe(w / 2, h * 3 / 4, w / 2, h / 4, 12)
        device.waitForIdle()
        device.pressBack()
    }
    device.waitForIdle()
}

/**
 * Home with the remote: down the rows, along one, a title page and back. Key presses only, so it
 * keeps working however Home moves focus. Short pauses rather than waitForIdle, which Home's moving
 * hero can hold up.
 */
fun MacrobenchmarkScope.tvJourney() {
    fun press(times: Int, key: () -> Boolean) = repeat(times) { key(); Thread.sleep(350) }
    press(4) { device.pressDPadDown() }
    press(8) { device.pressDPadRight() }
    press(6) { device.pressDPadLeft() }
    press(3) { device.pressDPadUp() }
    press(2) { device.pressDPadDown() }
    // The focused poster's title page.
    device.pressDPadCenter()
    Thread.sleep(3_000)
    press(4) { device.pressDPadDown() }
    press(4) { device.pressDPadUp() }
    device.pressBack()
    Thread.sleep(1_500)
}
