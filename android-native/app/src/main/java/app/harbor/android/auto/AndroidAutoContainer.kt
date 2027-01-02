package app.harbor.android.auto

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Some head units draw a rail over the left edge of parked apps without always reporting it as an inset:
 * on the car's screen the content keeps at least 64 dp from the left. The usual builds draw it untouched.
 */
@Composable
fun AndroidAutoContainer(activity: Activity, content: @Composable () -> Unit) {
    if (!remember { CarScreen.carBuild(activity) }) {
        content()
        return
    }
    // Read again when the activity moves to another screen, which changes its configuration.
    val configuration = LocalConfiguration.current
    val launched = CarScreen.launchedOn
    val car = remember(configuration, launched) { CarScreen.shows(activity) }
    val reported = with(LocalDensity.current) { WindowInsets.safeDrawing.getLeft(this, LocalLayoutDirection.current).toDp() }
    // The same box on both screens, so moving between the phone and the car keeps the page you were on.
    Box(
        if (!car) Modifier else Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            // The car's rail is on the left in every language.
            .absolutePadding(left = (64.dp - reported).coerceAtLeast(0.dp)),
        propagateMinConstraints = true,
    ) { content() }
}
