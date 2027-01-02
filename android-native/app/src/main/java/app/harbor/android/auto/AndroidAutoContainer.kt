package app.harbor.android.auto

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * Isolated layout safeguard for Android Auto parked app mode.
 *
 * Some head units render a left system rail or crop the left edge of parked apps
 * without always reporting it as a safe-drawing inset. Applying horizontal safe-drawing
 * insets (and a minimum start inset when none is reported) keeps content visible on the
 * car screen without affecting phone or Android TV layouts.
 */
@Composable
fun AndroidAutoContainer(
    activity: Activity,
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val isCarMode = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_CAR
    val launchedForCar = activity.intent?.hasCategory("android.intent.category.CAR_LAUNCHER") == true

    if (!isCarMode && !launchedForCar) {
        content()
        return
    }

    val safeStart = WindowInsets.safeDrawing.asPaddingValues().calculateLeftPadding(
        androidx.compose.ui.platform.LocalLayoutDirection.current,
    )
    val extraStart = if (safeStart < 64.dp) 64.dp - safeStart else 0.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = extraStart),
    ) {
        content()
    }
}
