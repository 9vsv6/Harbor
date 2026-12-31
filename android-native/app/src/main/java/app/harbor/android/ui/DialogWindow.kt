package app.harbor.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Call first inside a full-screen Dialog. A dialog's window stays out of the camera cutout by
 * default: held sideways on a phone the cutout is on the left edge, so the window moved right by
 * its width while staying full width, and the page ran off the right of the screen (the profile's
 * "Add background" cut in half). Covering the cutout keeps the window on the screen; the page then
 * keeps its content out of the cutout itself (displayCutoutPadding, or decorFitsSystemWindows).
 */
@Composable
fun FillDialogWindow(underSystemBars: Boolean = false) {
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { w ->
            if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply {
                layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            // A full page (decorFitsSystemWindows = false) also runs under the status bar, its own
            // background there instead of the page beneath showing through.
            if (underSystemBars) {
                if (android.os.Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply { fitInsetsTypes = 0 }
                else w.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            }
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
}
