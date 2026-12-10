package app.harbor.android.ui.profile

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay

internal val profileCardLabels = linkedMapOf("about" to "About", "ratings" to "Ratings", "canvas" to "Custom", "showcase" to "Showcase",
    "lists" to "Lists", "favgames" to "Games", "favbooks" to "Books", "favmusic" to "Music", "badges" to "Badges", "activity" to "Recent activity", "comments" to "Comments")

/** PC profile-card-controls.tsx in profile.tsx; touch drag complements the PC arrow controls. */
@Composable
internal fun ProfileArrangeCard(card: String, order: List<String>, hidden: Boolean, arranging: Boolean, busy: Boolean,
    bounds: MutableMap<String, Rect>, scroll: ScrollState?, onMove: (String, Int) -> Unit, onHide: () -> Unit, content: @Composable () -> Unit) {
    if (!arranging) { content(); return }
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var startCenter by remember { mutableFloatStateOf(0f) }
    var startScroll by remember { mutableIntStateOf(0) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val height = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val edge = with(density) { 80.dp.toPx() }
    val step = with(density) { 12.dp.toPx() }
    LaunchedEffect(dragging) {
        while (dragging && scroll != null) {
            val speed = when { pointerY < edge -> -step; pointerY > height - edge -> step; else -> 0f }
            if (speed != 0f) offset += scroll.scrollBy(speed)
            delay(16)
        }
    }
    val move by rememberUpdatedState(onMove)
    val currentOrder by rememberUpdatedState(order)
    val alpha by animateFloatAsState(if (hidden) .4f else 1f, label = "Hidden card")
    Column(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f).animateContentSize().onGloballyPositioned { bounds[card] = it.boundsInRoot() }
        .graphicsLayer { translationY = offset }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().background(HarborColors.Elevated, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DragIndicator, "Hold to drag ${profileCardLabels[card]}", tint = HarborColors.InkSubtle,
                modifier = Modifier.size(28.dp).pointerInput(card, busy) {
                    if (!busy) detectDragGesturesAfterLongPress(onDragStart = {
                        startCenter = bounds[card]?.center?.y ?: 0f
                        startScroll = scroll?.value ?: 0
                        pointerY = (bounds[card]?.top ?: 0f) + it.y
                        dragDistance = 0f; dragging = true
                    }, onDragCancel = { offset = 0f; dragging = false }, onDragEnd = {
                        val center = startCenter + dragDistance
                        if (dragging) {
                            val target = currentOrder.filter { bounds[it] != null }.minByOrNull { key ->
                                val cardCenter = if (key == card) startCenter - ((scroll?.value ?: 0) - startScroll) else bounds.getValue(key).center.y
                                kotlin.math.abs(cardCenter - center)
                            }
                            if (target != null && offset != 0f) {
                                val targetIndex = currentOrder.indexOf(target)
                                move(card, targetIndex)
                            }
                        }
                        offset = 0f; dragging = false
                    }) { change, amount -> change.consume(); offset += amount.y; dragDistance += amount.y; pointerY += amount.y }
                })
            Text(profileCardLabels[card].orEmpty().uppercase(), Modifier.weight(1f), color = HarborColors.InkSubtle, fontSize = 11.5.sp)
            val index = order.indexOf(card)
            IconButton(enabled = !busy && index > 0, onClick = { onMove(card, index - 1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.ArrowUpward, "Move up", tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
            }
            IconButton(enabled = !busy && index < order.lastIndex, onClick = { onMove(card, index + 1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.ArrowDownward, "Move down", tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
            }
            IconButton(enabled = !busy, onClick = onHide, modifier = Modifier.size(28.dp)) {
                Icon(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (hidden) "Show card" else "Hide card",
                    tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
            }
        }
        Column(Modifier.fillMaxWidth().graphicsLayer { this.alpha = alpha }) { content() }
    }
}
