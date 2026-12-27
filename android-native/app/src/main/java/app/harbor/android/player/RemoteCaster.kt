package app.harbor.android.player

import android.content.Context
import androidx.mediarouter.media.MediaRouter
import app.harbor.android.data.devices.RemoteCasting
import app.harbor.android.data.devices.RemoteNow
import com.google.android.gms.cast.framework.CastContext

/** Lets a paired device's remote pick the Chromecast this one plays on. Nothing starts until it asks. */
class RemoteCaster(private val context: Context) : RemoteCasting {
    private val cast by lazy { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    private val router by lazy { MediaRouter.getInstance(context) }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val callback = object : MediaRouter.Callback() {}
    private var asked = false
    override var searching = false
        private set
    private val stop = Runnable { searching = false; router.removeCallback(callback) }

    override fun search() {
        asked = true
        val selector = cast?.mergedSelector ?: return
        router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        searching = true
        main.removeCallbacks(stop)
        main.postDelayed(stop, 12_000)
    }

    private fun routes(): List<MediaRouter.RouteInfo> {
        val selector = (if (asked) cast?.mergedSelector else null) ?: return emptyList()
        return router.routes.filter { it.isEnabled && !it.isDefaultOrBluetooth && it.matchesSelector(selector) }
    }

    private fun describe(route: MediaRouter.RouteInfo) = RemoteNow.Cast(
        route.id, route.name, "chromecast", route.description?.takeIf { it.isNotBlank() && it != route.name },
        audioOnly = route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER || route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_REMOTE_SPEAKER,
    )

    override fun found(): List<RemoteNow.Cast> = routes().map(::describe)
    override fun current(): RemoteNow.Cast? = routes().firstOrNull { it.isSelected }?.let(::describe)

    override fun choose(id: String?) {
        if (id == null) { if (asked) cast?.sessionManager?.endCurrentSession(true) }
        else routes().firstOrNull { it.id == id }?.select()
    }
}
