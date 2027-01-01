package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.harbor.android.data.AppSettings
import app.harbor.android.data.TrackerSyncEvent
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** PC anilist-sync-toast.tsx, mal-sync-toast.tsx, manga-sync-toast.tsx and sync-toast-position.ts. */
@Composable
fun TrackerSyncNotifications(events: Flow<TrackerSyncEvent>, settings: AppSettings) {
    val shown = remember(events) { mutableStateMapOf<String, TrackerSyncEvent>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(events, lifecycle) {
        // Only the visible activity consumes events; navigation never replays an old toast.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val timers = mutableMapOf<String, Job>()
            try {
                events.collect { event ->
                    timers.remove(event.service)?.cancel()
                    if (event.kind == TrackerSyncEvent.Kind.Idle) {
                        shown.remove(event.service)
                    } else {
                        shown[event.service] = event
                        if (event.kind != TrackerSyncEvent.Kind.Syncing) {
                            timers[event.service] = launch {
                                delay(4_200)
                                shown.remove(event.service)
                            }
                        }
                    }
                }
            } finally {
                timers.values.forEach { it.cancel() }
                shown.clear()
            }
        }
    }
    val alignment = when (settings.syncIndicatorPosition) {
        "top-left" -> Alignment.TopStart
        "bottom-left" -> Alignment.BottomStart
        "bottom-right" -> Alignment.BottomEnd
        "bottom-center" -> Alignment.BottomCenter
        else -> Alignment.TopEnd
    }
    val top = alignment == Alignment.TopStart || alignment == Alignment.TopEnd
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = if (top) 64.dp else 96.dp)) {
        Column(
            Modifier.align(alignment),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = when (alignment) {
                Alignment.TopStart, Alignment.BottomStart -> Alignment.Start
                Alignment.BottomCenter -> Alignment.CenterHorizontally
                else -> Alignment.End
            },
        ) {
            shown.values.forEach { event ->
                val enabled = when {
                    event.profileSync -> settings.profileSyncIndicator
                    event.service == "AniList" -> settings.anilistSyncIndicator
                    event.service == "MyAnimeList" -> settings.malSyncIndicator
                    else -> settings.syncIndicator
                }
                if (enabled) key(event.service) { TrackerSyncPill(event) }
            }
        }
    }
}

@Composable
private fun TrackerSyncPill(event: TrackerSyncEvent) {
    val entrance = remember { Animatable(0f) }
    val offset = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(220, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))) }
    val good = event.kind == TrackerSyncEvent.Kind.Ok || event.kind == TrackerSyncEvent.Kind.Watching
    val syncing = event.kind == TrackerSyncEvent.Kind.Syncing
    val tint = if (good) Color(0xFF6EE7B7) else if (syncing) HarborColors.InkMuted else Color(0xFFFCD34D)
    val badgeBackground = if (good) Color(0xFF34D399).copy(alpha = 0.15f) else if (syncing) Color.Transparent else Color(0xFFFBBF24).copy(alpha = 0.15f)
    Row(
        Modifier.graphicsLayer {
            alpha = entrance.value
            scaleX = 0.96f + entrance.value * 0.04f
            scaleY = scaleX
            translationY = -offset * (1f - entrance.value)
            transformOrigin = TransformOrigin(1f, 0f)
            shape = CircleShape
            shadowElevation = 24.dp.toPx()
        }.glassWindow(CircleShape, HarborColors.SurfaceSolid.copy(alpha = 0.98f))
            .border(1.dp, HarborColors.EdgeSoft, CircleShape)
            .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(24.dp).background(badgeBackground, CircleShape), contentAlignment = Alignment.Center) {
            if (syncing || good) SyncPillIcon(syncing, tint)
            else Text("!", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f, fill = false).widthIn(max = 300.dp)) {
            Text(
                I18n.tr(event.heading).uppercase(Locale.ROOT), color = HarborColors.InkSubtle,
                fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 1.6.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(event.detail, color = HarborColors.Ink, fontSize = 12.5.sp, lineHeight = 18.75.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** lucide Check (stroke 2.6) and Loader2 paths, in the PC's 13px icon box. */
@Composable
private fun SyncPillIcon(spinning: Boolean, tint: Color) {
    val rotation = if (spinning) {
        val transition = rememberInfiniteTransition(label = "tracker sync")
        val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1_000, easing = LinearEasing), RepeatMode.Restart), label = "loader rotation")
        angle
    } else 0f
    Canvas(Modifier.size(13.dp).graphicsLayer { rotationZ = rotation }) {
        val unit = size.width / 24f
        if (spinning) {
            drawArc(tint, -90f, -270f, false, Offset(3f * unit, 3f * unit), Size(18f * unit, 18f * unit), style = Stroke(2f * unit, cap = StrokeCap.Round))
        } else {
            val check = Path().apply { moveTo(20f * unit, 6f * unit); lineTo(9f * unit, 17f * unit); lineTo(4f * unit, 12f * unit) }
            drawPath(check, tint, style = Stroke(2.6f * unit, cap = StrokeCap.Round))
        }
    }
}
