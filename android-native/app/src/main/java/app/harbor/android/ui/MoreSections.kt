package app.harbor.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf

/** How the sections behind "More" come out: what holds them springs open, and they follow one after the other. */
internal class MoreMotion(private val grow: State<Float>, private val along: State<Float>, private val outState: State<Boolean>) {
    /** 0 closed, 1 open, a little over on the way. */
    val grown: Float get() = grow.value

    /** Anything of it on screen. */
    val out: Boolean get() = outState.value

    /** How far the section that comes [place]th of [count] is in, 0 to 1. */
    fun item(place: Int, count: Int): Float = moreItem(along.value, place, count)
}

/** Each comes a moment after the one before it; with many of them the moments are shorter, so the last is never late. */
internal fun moreItem(along: Float, place: Int, count: Int): Float {
    val wait = if (count > 1) minOf(0.13f, 0.52f / (count - 1)) else 0f
    val p = ((along - wait * place) / 0.48f).coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

@Composable
internal fun rememberMoreMotion(open: Boolean): MoreMotion {
    val to = if (open) 1f else 0f
    val grow = animateFloatAsState(to, if (!Perf.motion) snap() else if (open) spring(0.62f, 555f) else tween(200), label = "more")
    val along = animateFloatAsState(to, if (!Perf.motion) snap() else tween(if (open) 480 else 140, easing = LinearEasing), label = "moreItems")
    val out = remember(open) { derivedStateOf { open || grow.value > 0.004f } }
    return remember(grow, along, out) { MoreMotion(grow, along, out) }
}

/** Places in a row of the grown bar: five at most, and more than five in even rows. */
internal fun moreColumns(count: Int): Int = if (count <= 5) count.coerceAtLeast(1) else ((count + 1) / 2).coerceAtMost(5)

/**
 * The phone's section bar. Opened, the whole bar grows ([up], or down from the top bar) and the other sections
 * stand in it, over or under the [chips]. It always takes the height of the closed bar, so the page never moves.
 */
@Composable
internal fun GrowingBar(
    motion: MoreMotion, height: Dp, up: Boolean, big: Boolean, sections: List<PhoneSection>, current: PhoneSection?,
    onPick: (PhoneSection) -> Unit, chips: @Composable RowScope.() -> Unit,
) {
    val columns = moreColumns(sections.size)
    val rows = sections.chunked(columns)
    val rowHeight = if (big) 80.dp else 72.dp
    val edge = if (big) 6.dp else 4.dp
    val more = rowHeight * rows.size + edge
    val shape = RoundedCornerShape(height / 2)
    Box(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val bar = height.roundToPx()
            val extra = (more.toPx() * motion.grown).toInt().coerceAtLeast(0)
            val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, bar + extra))
            // In its window of its own ([up] false) it takes the room it grows into.
            layout(placed.width, if (up) bar else bar + extra) { placed.place(0, if (up) -extra else 0) }
        }.then(if (up) Modifier.glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft, floats = true) else Modifier.glassWindow(shape, HarborColors.Elevated, HarborColors.EdgeSoft))
            // A tap between the sections isn't one on the page under them.
            .then(if (motion.out) Modifier.clickable(remember { MutableInteractionSource() }, null) {} else Modifier),
    ) {
        if (motion.out) Column(
            // Kept at the chips' side at its full height; the bar's edge uncovers it.
            Modifier.align(if (up) Alignment.BottomCenter else Alignment.TopCenter).fillMaxWidth()
                .layout { measurable, constraints ->
                    val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(placed.width, 0) { placed.place(0, if (up) -placed.height - height.roundToPx() else height.roundToPx()) }
                }.padding(start = 8.dp, end = 8.dp, top = if (up) edge else 0.dp, bottom = if (up) 0.dp else edge),
        ) {
            rows.forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().height(rowHeight)) {
                    row.forEachIndexed { c, section ->
                        // The ones nearest the dots come first.
                        val place = (if (up) rows.size - 1 - r else r) + (columns - 1 - c)
                        val tint = if (section == current) HarborColors.Accent else HarborColors.Ink
                        Column(
                            Modifier.weight(1f).height(rowHeight).graphicsLayer {
                                val p = motion.item(place, columns + rows.size - 1)
                                alpha = p
                                translationY = (1f - p) * 14.dp.toPx() * if (up) 1 else -1
                                scaleX = 0.7f + 0.3f * p
                                scaleY = scaleX
                            }.clip(RoundedCornerShape(18.dp)).clickable { onPick(section) }.padding(top = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(if (big) 6.dp else 5.dp),
                        ) {
                            Icon(painterResource(section.glyph), null, tint = tint, modifier = Modifier.size(if (big) 25.dp else 22.dp))
                            Text(section.label, color = tint, fontSize = if (big) 13.sp else 11.5.sp, lineHeight = if (big) 14.sp else 12.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Row(
            Modifier.align(if (up) Alignment.BottomCenter else Alignment.TopCenter).fillMaxWidth().height(height).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, content = chips,
        )
    }
}

/** Over the whole screen from a place at its foot, taking no room there: a tap on it, or Back, is [onAway]. */
@Composable
internal fun TapAway(modifier: Modifier, onAway: () -> Unit) {
    BackHandler(onBack = onAway)
    // The system bars may not be counted in: a little more than the screen is as good.
    val tall = LocalConfiguration.current.screenHeightDp.dp + 200.dp
    Box(
        modifier.fillMaxWidth().layout { measurable, constraints ->
            val placed = measurable.measure(Constraints.fixed(constraints.maxWidth, tall.roundToPx()))
            layout(placed.width, 0) { placed.place(0, -placed.height) }
        }.clickable(remember { MutableInteractionSource() }, null, onClick = onAway),
    )
}
