package app.harbor.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.Text
import kotlinx.coroutines.launch

/** PC views/settings/sync-indicator-setting.tsx; shown in each connected anime tracker's panel. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SyncIndicatorSetting(tracker: Tracker, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val enabled = if (tracker == Tracker.AniList) settings.anilistSyncIndicator else settings.malSyncIndicator
    SettingsSection("Sync indicator", "The badge that appears over the player when an episode syncs to your tracker.") {
        ToggleRow("Show sync indicator", "Turn off to hide the sync badge during playback.", enabled) { on ->
            set { if (tracker == Tracker.AniList) it.copy(anilistSyncIndicator = on) else it.copy(malSyncIndicator = on) }
        }
        if (enabled) {
            RowText("Sync badge position", "Corners keep it clear of subtitles along the bottom.")
            SyncPositionChoices(settings.syncIndicatorPosition) { value -> set { it.copy(syncIndicatorPosition = value) } }
        }
    }
}

/** shared.tsx Segmented's stretching thumb: 420ms across a row, 320ms between wrapped rows. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SyncPositionChoices(selectedPosition: String, onSelect: (String) -> Unit) {
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    val x = remember { Animatable(0f) }
    val y = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    val height = remember { Animatable(0f) }
    val target = bounds[selectedPosition]
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (width.value == 0f) {
            x.snapTo(target.left); y.snapTo(target.top)
            width.snapTo(target.width); height.snapTo(target.height)
        } else {
            val sameRow = kotlin.math.abs(y.value - target.top) < 1f
            val duration = if (sameRow) 420 else 320
            val ease = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
            val fromX = x.value
            val fromWidth = width.value
            val edge = minOf(fromX, target.left)
            val stretched = maxOf(fromX + fromWidth, target.right) - edge
            launch {
                if (sameRow) x.animateTo(target.left, keyframes {
                    durationMillis = 420
                    fromX at 0 using ease
                    edge at 210 using ease
                    target.left at 420
                }) else x.animateTo(target.left, tween(duration, easing = ease))
            }
            launch {
                if (sameRow) width.animateTo(target.width, keyframes {
                    durationMillis = 420
                    fromWidth at 0 using ease
                    stretched at 210 using ease
                    target.width at 420
                }) else width.animateTo(target.width, tween(duration, easing = ease))
            }
            launch { y.animateTo(target.top, tween(duration, easing = ease)) }
            launch { height.animateTo(target.height, tween(duration, easing = ease)) }
        }
    }
    androidx.compose.foundation.layout.Box(Modifier.clip(RoundedCornerShape(10.dp)).background(HarborColors.Canvas).padding(4.dp)) {
        // shared.tsx Segmented: 44dp buttons, 2dp gaps, 4dp canvas inset; wraps on phones.
        FlowRow(
            Modifier.drawBehind {
                drawRoundRect(HarborColors.Ink, Offset(x.value, y.value), Size(width.value, height.value), CornerRadius(6.dp.toPx()))
            },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf("top-left" to "Top left", "top-right" to "Top right", "bottom-left" to "Bottom left", "bottom-right" to "Bottom right", "bottom-center" to "Bottom center").forEach { (value, label) ->
                val selected = selectedPosition == value
                val color by animateColorAsState(if (selected) HarborColors.Canvas else HarborColors.InkSubtle, tween(200), label = "sync position text")
                androidx.compose.foundation.layout.Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(6.dp))
                        .onGloballyPositioned { bounds[value] = it.boundsInParent() }
                        .selectable(selected, role = Role.RadioButton) { onSelect(value) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.15.sp)
                }
            }
        }
    }
}
