package app.harbor.android.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.media3.common.C
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Whether the device itself has just lost its connection. Media3 gives a stream up after three quick
 * retries, about 3 s: a TV whose Wi-Fi drops and rejoins ended on "This source didn't play" with the
 * connection already back. Only the device's own drops count, so a dead server still fails as fast as before.
 */
internal class ConnectionDrop(private val clock: () -> Long = android.os.SystemClock::elapsedRealtime) {
    @Volatile private var lostAt = 0L
    @Volatile private var backAt = 0L

    fun lost() { if (lostAt == 0L) lostAt = clock() }
    fun back() { if (lostAt != 0L) { lostAt = 0L; backAt = clock() } }

    /** Offline for up to [MAX_OFFLINE_MS], or back so recently that the stream may still be reconnecting. */
    val waiting: Boolean get() {
        val now = clock()
        val lost = lostAt
        if (lost != 0L) return now - lost < MAX_OFFLINE_MS
        val back = backAt
        return back != 0L && now - back < SETTLE_MS
    }

    companion object {
        const val MAX_OFFLINE_MS = 90_000L
        const val SETTLE_MS = 15_000L
    }
}

/** Feeds a [ConnectionDrop] from Android until [close]. */
internal class ConnectionWatch(context: Context, private val drop: ConnectionDrop) : ConnectivityManager.NetworkCallback() {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val registered = runCatching { connectivity.registerDefaultNetworkCallback(this) }.isSuccess

    override fun onAvailable(network: Network) = drop.back()
    override fun onLost(network: Network) = drop.lost()
    fun close() { if (registered) runCatching { connectivity.unregisterNetworkCallback(this) } }
}

/** Media3's own retries, except that a load goes on trying every second while the device's connection is away. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DropTolerantLoads(private val drop: ConnectionDrop) : DefaultLoadErrorHandlingPolicy() {
    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (drop.waiting) Int.MAX_VALUE else super.getMinimumLoadableRetryCount(dataType)

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val delay = super.getRetryDelayMsFor(loadErrorInfo)
        return if (delay != C.TIME_UNSET && drop.waiting) minOf(delay, 1_000L) else delay
    }
}
