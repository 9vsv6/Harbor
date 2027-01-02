package app.harbor.android.player

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.mediarouter.media.MediaRouter
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.delay
import app.harbor.android.ui.theme.solid

/** A Chromecast, or speaker, on this network. */
private data class CastDevice(val id: String, val name: String, val detail: String?, val speaker: Boolean, val connecting: Boolean, val connected: Boolean)

/** How long an empty search runs before it says nothing was found. */
private const val SCAN_MS = 12_000L
private val Tile get() = PlayerMenuColors.raised(HarborColors.Raised)
private val Faint get() = HarborColors.Tint.copy(alpha = 0.451f)

/**
 * PC cast-menu.tsx: the devices on your network in Harbor's own popover, in place of the system's
 * Cast dialog. Picking one starts the Cast session; the screen's own listener takes it from there.
 */
@Composable
internal fun ColumnScope.CastPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val cast = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    val router = remember { MediaRouter.getInstance(context.applicationContext) }
    var devices by remember { mutableStateOf<List<CastDevice>>(emptyList()) }
    var scan by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(true) }

    DisposableEffect(cast, scan) {
        val selector = cast?.mergedSelector ?: return@DisposableEffect onDispose { }
        fun refresh() {
            devices = router.routes.filter { it.isEnabled && !it.isDefaultOrBluetooth && it.matchesSelector(selector) }.map { route ->
                CastDevice(
                    route.id, route.name, route.description?.takeIf { it.isNotBlank() && it != route.name },
                    speaker = route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER || route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_REMOTE_SPEAKER,
                    connecting = route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
                    connected = route.isSelected && route.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTED,
                )
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
        val callback = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
            override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
        }
        router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refresh()
        onDispose { router.removeCallback(callback) }
    }
    LaunchedEffect(scan) { scanning = true; delay(SCAN_MS); scanning = false }

    // With a remote or keyboard, the panel opens on its first device.
    val first = remember { FocusRequester() }
    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(devices.firstOrNull()?.id, scanning) { if (keys) runCatching { first.requestFocus() } }

    PopoverFrame("Cast to TV or speaker", devices.size.takeIf { it > 0 }, onClose = onClose, actions = {
        if (scanning) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
        } else if (devices.isNotEmpty()) Box(Modifier.size(32.dp).clip(CircleShape).clickable { scan++ }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Refresh, "Scan again", tint = HarborColors.Tint.copy(alpha = 0.6f), modifier = Modifier.size(17.dp))
        }
    }) {
        when {
            devices.isNotEmpty() -> LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(devices, key = { it.id }) { device ->
                    DeviceRow(
                        device,
                        if (device.id == devices.first().id) Modifier.focusRequester(first) else Modifier,
                        onStop = { cast?.sessionManager?.endCurrentSession(true) },
                    ) { router.routes.firstOrNull { it.id == device.id }?.select() }
                }
            }
            scanning -> Searching()
            else -> NothingFound(Modifier.focusRequester(first)) { scan++ }
        }
    }
}

@Composable
private fun DeviceRow(device: CastDevice, modifier: Modifier, onStop: () -> Unit, onPick: () -> Unit) {
    val active = device.connected || device.connecting
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(if (active) HarborColors.Accent.copy(alpha = 0.10f) else Color.Transparent)
            .then(if (active) Modifier.border(1.dp, HarborColors.Accent.copy(alpha = 0.35f), shape) else Modifier)
            .clickable(enabled = !active, onClick = onPick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Tile), contentAlignment = Alignment.Center) {
            Icon(
                when { device.connected -> Icons.Rounded.CastConnected; device.speaker -> Icons.Rounded.Speaker; else -> Icons.Rounded.Tv },
                null, tint = if (active) HarborColors.Accent else HarborColors.Tint.copy(alpha = 0.851f), modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // The owner's own name for it: never translated.
            Text(AnnotatedString(device.name), color = HarborColors.Tint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                device.connecting -> Text("Connecting…", color = HarborColors.Accent, fontSize = 11.5.sp, maxLines = 1)
                device.connected -> Text("Connected", color = HarborColors.Accent, fontSize = 11.5.sp, maxLines = 1)
                device.detail != null -> Text(AnnotatedString(device.detail), color = Faint, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (device.connecting) CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.padding(end = 6.dp).size(16.dp))
        if (device.connected) Text(
            "Stop", color = HarborColors.Tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Tile).clickable(onClick = onStop).padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** While nothing has answered yet: the shape of the rows to come. */
@Composable
private fun Searching() {
    val pulse by rememberInfiniteTransition(label = "cast search").animateFloat(0.45f, 1f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "cast search")
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Scanning your network…", color = HarborColors.Tint.copy(alpha = 0.6f), fontSize = 12.5.sp)
        listOf(0.62f, 0.46f).forEach { width ->
            Row(Modifier.graphicsLayer { alpha = pulse }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Tile))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.fillMaxWidth(width).height(10.dp).clip(CircleShape).background(Tile))
                    Box(Modifier.fillMaxWidth(width / 2).height(8.dp).clip(CircleShape).background(Tile))
                }
            }
        }
    }
}

@Composable
private fun NothingFound(modifier: Modifier, onScan: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Tile), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Cast, null, tint = Faint, modifier = Modifier.size(20.dp))
            }
            Text(
                "No Chromecast devices found. Make sure your TV is on, woken up, and on the same Wi-Fi.",
                color = HarborColors.Tint.copy(alpha = 0.6f), fontSize = 12.5.sp, lineHeight = 17.5.sp, modifier = Modifier.weight(1f),
            )
        }
        Text(
            "Scan again", color = HarborColors.OnSolid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = modifier.solid(RoundedCornerShape(50), HarborColors.Solid).clickable(onClick = onScan).padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}
