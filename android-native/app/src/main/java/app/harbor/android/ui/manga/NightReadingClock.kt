package app.harbor.android.ui.manga

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.harbor.android.data.manga.NightReading
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * PC use-night-reading.ts: whether night reading applies now. A schedule follows the local clock, rechecked
 * at each minute boundary and whenever the app comes back to the foreground (a phone that slept past the
 * start or end time changes at once).
 */
@Composable
internal fun rememberNightActive(night: NightReading): Boolean {
    var minute by remember { mutableIntStateOf(minuteOfDay()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) minute = minuteOfDay() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(night.mode) {
        minute = minuteOfDay()
        while (night.mode == "scheduled") {
            val now = Calendar.getInstance()
            delay((60 - now.get(Calendar.SECOND)) * 1000L - now.get(Calendar.MILLISECOND) + 50L)
            minute = minuteOfDay()
        }
    }
    return night.activeAt(minute)
}

private fun minuteOfDay(): Int = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
