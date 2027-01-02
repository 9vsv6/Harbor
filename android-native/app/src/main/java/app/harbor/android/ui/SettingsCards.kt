package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import app.harbor.android.i18n.Icon
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.drawGlassVeil

/*
 * Settings on phones and tablets: whatever sits between two headings is one rounded card, with
 * hairlines between its rows. TV keeps Harbor PC's flat rows, and so does anything outside a
 * SettingsFlow (the player's and the reader's panels).
 */

/** True inside a SettingsFlow: the kit draws its card look. */
internal val LocalSettingsCards = compositionLocalOf { false }

internal enum class FlowKind {
    /** Spans the card and pads itself. */
    Row,

    /** A row's text, with its control as the next child. */
    Start,

    /** A plain rule: the flow draws its own line in its place. */
    Rule,

    /** Closes the card above it. */
    Heading,

    /** Stands outside the cards, such as a nested section. */
    Block,
}

/** What a child tells the SettingsFlow around it, and what the flow tells it back. */
internal class FlowSlot(val kind: FlowKind) : ParentDataModifier {
    /** Set before measuring by the flow this is a direct child of. */
    var direct = false
    var first by mutableStateOf(false)
    var last by mutableStateOf(false)

    override fun Density.modifyParentData(parentData: Any?): Any = this@FlowSlot
}

@Composable
internal fun rememberFlowSlot(kind: FlowKind): FlowSlot = remember { FlowSlot(kind) }

private val CardCorner = 18.dp
private val CardInset = 16.dp
private val CardLine get() = HarborColors.Tint.copy(alpha = 0.06f)

private class CardShape(val top: Int, val bottom: Int, val lines: List<Int>)

@Composable
internal fun SettingsFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var cards by remember { mutableStateOf(emptyList<CardShape>()) }
    val surface = HarborColors.Surface
    val edge = HarborColors.EdgeSoft
    CompositionLocalProvider(LocalSettingsCards provides true) {
        Layout(
            content,
            modifier.fillMaxWidth().drawBehind {
                val radius = CornerRadius(CardCorner.toPx())
                val stroke = 1.dp.toPx()
                cards.forEach { c ->
                    val size = Size(size.width, (c.bottom - c.top).toFloat())
                    if (HarborGlass.on) drawGlassVeil(Outline.Rounded(RoundRect(Rect(Offset(0f, c.top.toFloat()), size), radius)))
                    else {
                        drawRoundRect(surface, Offset(0f, c.top.toFloat()), size, radius)
                        drawRoundRect(edge, Offset(stroke / 2, c.top + stroke / 2), Size(size.width - stroke, size.height - stroke), radius, Stroke(stroke))
                    }
                    c.lines.forEach { y -> drawLine(CardLine, Offset(CardInset.toPx(), y.toFloat()), Offset(size.width - CardInset.toPx(), y.toFloat()), stroke) }
                }
            },
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val inset = CardInset.roundToPx()
            val inner = Constraints(maxWidth = (width - inset * 2).coerceAtLeast(0))
            val full = Constraints(minWidth = width, maxWidth = width)
            val placed = ArrayList<Triple<Placeable, Int, Int>>(measurables.size)
            val shapes = ArrayList<CardShape>()
            var y = 0
            // The open card.
            var top = -1
            var lines = ArrayList<Int>()
            var endsPadded = false
            var ruled = false
            var lastSlot: FlowSlot? = null
            var before: FlowKind? = null

            fun close() {
                if (top >= 0) {
                    if (!endsPadded) y += 16.dp.roundToPx()
                    shapes += CardShape(top, y, lines)
                    lastSlot?.last = true
                    before = FlowKind.Row
                }
                top = -1
                lines = ArrayList()
                endsPadded = false
                ruled = false
                lastSlot = null
            }

            measurables.forEach { m ->
                val slot = m.parentData as? FlowSlot
                slot?.direct = true
                when (val kind = slot?.kind) {
                    FlowKind.Rule -> { ruled = true; return@forEach }
                    FlowKind.Heading, FlowKind.Block -> {
                        val p = m.measure(full)
                        if (p.height == 0) return@forEach
                        close()
                        y += when {
                            before == null -> 0
                            before == FlowKind.Heading -> 12.dp.roundToPx()
                            else -> 26.dp.roundToPx()
                        }
                        placed += Triple(p, 0, y)
                        y += p.height
                        before = kind
                    }
                    else -> {
                        val row = kind == FlowKind.Row
                        val p = m.measure(if (row) full else inner)
                        if (p.height == 0) return@forEach
                        val opens = top < 0
                        if (opens) {
                            y += when (before) { null -> 0; FlowKind.Heading -> 12.dp.roundToPx(); else -> 20.dp.roundToPx() }
                            top = y
                        }
                        // A rule, or a new row, draws a line above itself unless it opens the card.
                        if (!opens && (ruled || row || kind == FlowKind.Start)) {
                            if (!endsPadded) y += 14.dp.roundToPx()
                            lines += y
                            if (kind == FlowKind.Start) y += 14.dp.roundToPx()
                        } else if (!row && !(ruled && kind == null)) {
                            y += when {
                                opens -> 16.dp.roundToPx()
                                endsPadded -> 2.dp.roundToPx()
                                else -> 10.dp.roundToPx()
                            }
                        }
                        if (row) slot?.first = opens
                        placed += Triple(p, if (row) 0 else inset, y)
                        y += p.height
                        // A plain row behind a rule brings its own padding.
                        endsPadded = row || (ruled && kind == null)
                        lastSlot?.last = false
                        lastSlot = if (row) slot else null
                        ruled = false
                    }
                }
            }
            close()
            cards = shapes
            layout(width, y) { placed.forEach { (p, x, top) -> p.placeRelative(x, top) } }
        }
    }
}

/** A heading outside the cards, set in a little from their edge; inside a card's own column it isn't. */
@Composable
internal fun Modifier.flowHeading(kind: FlowKind = FlowKind.Heading): Modifier {
    val slot = rememberFlowSlot(kind)
    return then(slot).layout { measurable, constraints ->
        val inset = if (slot.direct) 4.dp.roundToPx() else 0
        val w = (constraints.maxWidth - inset * 2).coerceAtLeast(0)
        val p = measurable.measure(constraints.copy(minWidth = 0, maxWidth = w))
        // As wide as asked: a narrower answer would be centred in the space.
        layout((p.width + inset * 2).coerceAtLeast(constraints.minWidth), p.height) { p.placeRelative(inset, 0) }
    }
}

/** A line of text about the page, outside the cards. */
@Composable
internal fun FlowNote(text: String) =
    app.harbor.android.i18n.Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.flowHeading(FlowKind.Block))

/** A card row's frame: rounded with the card at its ends, the ripple edge to edge, its content inset. */
@Composable
internal fun Modifier.cardRow(onClick: (() -> Unit)? = null): Modifier {
    val slot = rememberFlowSlot(FlowKind.Row)
    return then(slot).fillMaxWidth()
        .graphicsLayer {
            val r = CardCorner
            shape = RoundedCornerShape(if (slot.first) r else 0.dp, if (slot.first) r else 0.dp, if (slot.last) r else 0.dp, if (slot.last) r else 0.dp)
            clip = slot.first || slot.last
        }
        .drawBehind { if (!slot.direct) drawLine(CardLine, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .layout { measurable, constraints ->
            val inset = if (slot.direct) CardInset.roundToPx() else 0
            val w = (constraints.maxWidth - inset * 2).coerceAtLeast(0)
            val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
            layout(constraints.maxWidth, p.height) { p.placeRelative(inset, 0) }
        }
}

/** A settings row: part of its card in a SettingsFlow, else flat under a rule as Harbor PC draws it. */
@Composable
internal fun CardRow(
    onClick: (() -> Unit)? = null,
    vertical: Dp = 14.dp,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalSettingsCards.current) {
        Row(Modifier.cardRow(onClick).heightIn(min = 62.dp).padding(vertical = 13.dp), arrangement, Alignment.CenterVertically, content)
    } else {
        RowRule()
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = vertical),
            arrangement, Alignment.CenterVertically, content,
        )
    }
}

/** An icon on its rounded tile; a service's logo keeps its own colours. */
@Composable
internal fun SettingsIconTile(icon: Painter, logo: Boolean = false, size: Dp = 40.dp) {
    Box(Modifier.size(size).glass(RoundedCornerShape(size * 0.3f), HarborColors.Elevated), contentAlignment = Alignment.Center) {
        if (logo) androidx.compose.foundation.Image(icon, null, Modifier.size(size * 0.6f).clip(RoundedCornerShape(6.dp)))
        else Icon(icon, null, tint = HarborColors.Ink, modifier = Modifier.size(size * 0.5f))
    }
}

/** The mark on a list of choices: a ring, filled with the accent and ticked on the chosen one. */
@Composable
internal fun ChoiceMark(on: Boolean) {
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(if (on) HarborColors.Accent else Color.Transparent)
            .then(if (on) Modifier else Modifier.border(1.5.dp, HarborColors.InkSubtle.copy(alpha = 0.6f), CircleShape)),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.OnAccent, modifier = Modifier.size(16.dp)) }
}

/** The accent when on inside a card; Harbor PC's ink switch elsewhere. */
@Composable
internal fun settingsSwitchColors() = if (LocalSettingsCards.current) SwitchDefaults.colors(
    checkedTrackColor = HarborColors.Accent, checkedThumbColor = Color.White, checkedBorderColor = HarborColors.Accent,
    uncheckedTrackColor = HarborColors.Raised, uncheckedThumbColor = HarborColors.InkMuted, uncheckedBorderColor = Color.Transparent,
) else SwitchDefaults.colors(
    checkedTrackColor = HarborColors.SwitchOn, checkedThumbColor = HarborColors.SwitchKnob,
    uncheckedTrackColor = HarborColors.Raised, uncheckedThumbColor = HarborColors.InkSubtle, uncheckedBorderColor = Color.Transparent,
)
