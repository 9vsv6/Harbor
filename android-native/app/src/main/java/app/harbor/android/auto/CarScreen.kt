package app.harbor.android.auto

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle

/** Whether Harbor is on a car's screen through Android Auto, which runs parked apps on a display of its own. */
object CarScreen {
    private const val CAR_LAUNCHER = "android.intent.category.CAR_LAUNCHER"

    /** The display the car's launcher opened Harbor on. */
    var launchedOn by mutableStateOf<Int?>(null)
        private set

    fun opened(activity: Activity, intent: Intent?) {
        if (intent?.hasCategory(CAR_LAUNCHER) == true) launchedOn = displayOf(activity)
    }

    fun shows(activity: Activity): Boolean {
        val mode = activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return isCar(displayOf(activity), launchedOn, mode == Configuration.UI_MODE_TYPE_CAR)
    }

    /** Android Auto covers a parked app when the car moves: nothing may start the film again behind it. */
    fun covered(activity: ComponentActivity): Boolean =
        shows(activity) && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** The car build (-PharborCar) has an APK of its own, so the usual one must not update over it. */
    fun carBuild(context: Context): Boolean = context.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(CAR_LAUNCHER).setPackage(context.packageName), 0).isNotEmpty()

    /** Never the phone's own screen, so the margin goes when Harbor comes back to it. */
    internal fun isCar(display: Int, launchedOn: Int?, carMode: Boolean): Boolean =
        display != Display.DEFAULT_DISPLAY && (carMode || display == launchedOn)

    private fun displayOf(activity: Activity): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) activity.display?.displayId ?: Display.DEFAULT_DISPLAY else Display.DEFAULT_DISPLAY
}
