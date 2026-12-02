package app.harbor.android.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** True while the device has no internet connection; updates as the connection comes and goes. */
@Composable
fun rememberOffline(): Boolean {
    val context = LocalContext.current
    val connectivity = remember { context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager }
    var offline by remember { mutableStateOf(isOffline(connectivity)) }
    DisposableEffect(connectivity) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { offline = isOffline(connectivity) }
            override fun onLost(network: Network) { offline = isOffline(connectivity) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { offline = isOffline(connectivity) }
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { connectivity?.unregisterNetworkCallback(callback) } }
    }
    return offline
}

private fun isOffline(connectivity: ConnectivityManager?): Boolean {
    if (connectivity == null) return false
    val caps = runCatching { connectivity.getNetworkCapabilities(connectivity.activeNetwork) }.getOrNull() ?: return true
    return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

const val OFFLINE_TITLE = "You're offline"
const val OFFLINE_TEXT = "Check your connection and try again."
