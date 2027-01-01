package app.harbor.android.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlin.math.roundToInt

/** What the reader's bar shows and does; null where a button has no place. */
internal class ReaderBarState(
    val page: Int,
    val pages: Int,
    val onPage: (Int) -> Unit,
    val onJump: () -> Unit,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
    val autoScrolling: Boolean,
    val onAutoScroll: (() -> Unit)?,
    val onSave: (() -> Unit)?,
)

/** Along the bottom, for the ways to read that move sideways. */
@Composable
internal fun ReaderBottomBar(state: ReaderBarState, modifier: Modifier = Modifier) {
    val mirrored = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 180f else 0f
    Row(
        modifier.padding(horizontal = 14.dp).widthIn(max = 680.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        BarButton("Previous chapter", Icons.Rounded.SkipPrevious, turn = mirrored, onClick = state.onPrevious)
        if (state.pages > 1) {
            Row(Modifier.weight(1f).height(BAR).floating(), verticalAlignment = Alignment.CenterVertically) {
                PageNumber(state.page + 1, HarborColors.Ink, Modifier.fillMaxHeight().width(50.dp), state.onJump)
                PageSlider(state, vertical = false, Modifier.weight(1f).fillMaxHeight())
                PageNumber(state.pages, HarborColors.InkMuted, Modifier.fillMaxHeight().width(50.dp), state.onJump)
            }
        }
        BarButton("Next chapter", Icons.Rounded.SkipNext, turn = mirrored, onClick = state.onNext)
        MoreButtons(state)
    }
}

/** Down the side, as in Mihon, for a strip that is read downwards. */
@Composable
internal fun ReaderSideBar(state: ReaderBarState, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BarButton("Previous chapter", Icons.Rounded.SkipPrevious, turn = 90f, onClick = state.onPrevious)
        if (state.pages > 1) {
            // No taller than the room there is.
            Column(Modifier.weight(1f, fill = false).height(400.dp).width(BAR).floating(), horizontalAlignment = Alignment.CenterHorizontally) {
                PageNumber(state.page + 1, HarborColors.Ink, Modifier.fillMaxWidth().height(46.dp), state.onJump)
                PageSlider(state, vertical = true, Modifier.weight(1f).fillMaxWidth())
                PageNumber(state.pages, HarborColors.InkMuted, Modifier.fillMaxWidth().height(46.dp), state.onJump)
            }
        }
        BarButton("Next chapter", Icons.Rounded.SkipNext, turn = 90f, onClick = state.onNext)
        if (state.onAutoScroll != null || state.onSave != null) Spacer(Modifier.height(4.dp))
        MoreButtons(state)
    }
}

/** A screen lower than this has no room for the side bar. */
internal const val SIDE_BAR_FROM_DP = 560

@Composable
private fun MoreButtons(state: ReaderBarState) {
    state.onAutoScroll?.let {
        BarButton(
            if (state.autoScrolling) "Stop scrolling" else "Scroll by itself",
            if (state.autoScrolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            tint = if (state.autoScrolling) HarborColors.Accent else HarborColors.Ink,
            onClick = it,
        )
    }
    state.onSave?.let { BarButton("Save page", Icons.Rounded.Download, onClick = it) }
}

@Composable
private fun BarButton(label: String, icon: ImageVector, tint: Color = HarborColors.Ink, turn: Float = 0f, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(BAR).floating().clickable(enabled = onClick != null) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (onClick != null) tint else HarborColors.InkSubtle.copy(alpha = 0.5f), modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn })
    }
}

@Composable
private fun PageNumber(number: Int, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text("$number", color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun PageSlider(state: ReaderBarState, vertical: Boolean, modifier: Modifier) {
    val last = state.pages - 1
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val now by rememberUpdatedState(state)
    // The thumb stays under the finger; the page shown may take a moment.
    var held by remember { mutableStateOf<Float?>(null) }
    val at = held ?: (state.page.toFloat() / last).coerceIn(0f, 1f)
    val accent = HarborColors.Accent
    val track = HarborColors.Ink.copy(alpha = 0.18f)
    val thumb = HarborColors.Ink
    Box(
        modifier
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(state.page.toFloat(), 0f..last.toFloat(), maxOf(0, last - 1))
                setProgress { to -> state.onPage(to.roundToInt().coerceIn(0, last)); true }
            }
            .pointerInput(vertical, rtl) {
                val inset = THUMB.toPx()
                fun along(where: Offset): Float {
                    val length = (if (vertical) size.height else size.width) - inset * 2
                    val part = ((if (vertical) where.y else where.x) - inset) / length.coerceAtLeast(1f)
                    return (if (rtl && !vertical) 1f - part else part).coerceIn(0f, 1f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var shown = now.page
                    fun to(where: Offset) {
                        val part = along(where)
                        held = part
                        val page = (part * (now.pages - 1)).roundToInt()
                        if (page != shown) {
                            shown = page
                            now.onPage(page)
                        }
                    }
                    down.consume()
                    to(down.position)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            to(change.position)
                        }
                    } finally {
                        held = null
                    }
                }
            }
            .drawBehind {
                val inset = THUMB.toPx()
                val part = if (rtl && !vertical) 1f - at else at
                val from = if (vertical) Offset(size.width / 2, inset) else Offset(inset, size.height / 2)
                val to = if (vertical) Offset(size.width / 2, size.height - inset) else Offset(size.width - inset, size.height / 2)
                val spot = from + (to - from) * part
                drawLine(track, from, to, 5.dp.toPx(), StrokeCap.Round)
                drawLine(accent, if (rtl && !vertical) to else from, spot, 5.dp.toPx(), StrokeCap.Round)
                drawCircle(thumb, (if (held != null) THUMB + 2.dp else THUMB).toPx(), spot)
            },
    )
}

@Composable
private fun Modifier.floating(): Modifier {
    val shape = RoundedCornerShape(50)
    return shadow(10.dp, shape)
        .clip(shape)
        .background(HarborColors.Rail.copy(alpha = 0.97f))
        .border(1.dp, HarborColors.EdgeSoft, shape)
        // A tap on it isn't one on the page behind.
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
}

private val BAR = 52.dp
private val THUMB = 9.dp
