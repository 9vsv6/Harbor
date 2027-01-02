package app.harbor.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.theme.HarborGlass
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * How open each place of the phone's section bar is. One capsule is shared among them: on its way to another
 * place it leaves the old one as much as it has come to the new, so it slides between the two.
 */
class SectionSlide internal constructor(private val scope: CoroutineScope) {
    private val way = Animatable(1f)
    private var from = FloatArray(0)
    private var to by mutableStateOf(FloatArray(0))

    /** How open the place [i] is now: 0 an icon, 1 the capsule with its name. */
    fun open(i: Int): Float = to.getOrElse(i) { 0f }.let { end -> from.getOrElse(i) { end }.let { it + (end - it) * way.value } }

    /** The open place is now [index] of [count] (-1: none of them). */
    internal fun go(index: Int, count: Int) {
        val next = openPlaces(index, count)
        if (next.contentEquals(to)) return
        if (to.size != count) { from = next; to = next; return }
        val now = FloatArray(count) { open(it) }
        scope.launch {
            way.snapTo(0f)
            from = now
            to = next
            way.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 320f))
        }
    }
}

internal fun openPlaces(index: Int, count: Int) = FloatArray(count) { if (it == index) 1f else 0f }

@Composable
fun rememberSectionSlide(): SectionSlide {
    val scope = rememberCoroutineScope()
    return remember { SectionSlide(scope) }
}

/** One place in the phone's section bar; without a [glyph], the three dots of "More". */
class SectionChip(val glyph: Int?, val label: String, val opensMenu: Boolean = false, val onClick: () -> Unit)

/** The places of the phone's section bar: icons, and a white capsule with its name for the one that is [open] (-1: none). */
@Composable
internal fun SectionChips(slide: SectionSlide, chips: List<SectionChip>, open: Int, height: Dp, big: Boolean, menuOut: Boolean, modifier: Modifier = Modifier) {
    SideEffect { slide.go(open, chips.size) }
    // While the bar is grown, the dots stand up in a soft circle.
    val turn by animateFloatAsState(if (menuOut) 90f else 0f, tween(260), label = "dots")
    val covers = remember(chips.size) { List(chips.size) { mutableFloatStateOf(if (it == open) 1f else 0f) } }
    // Where the capsule begins and ends, seen from each name: a name shows only on it.
    val begins = remember(chips.size) { List(chips.size) { mutableFloatStateOf(0f) } }
    val ends = remember(chips.size) { List(chips.size) { mutableFloatStateOf(Float.MAX_VALUE) } }
    val idle = if (HarborGlass.on) HarborColors.Ink else HarborColors.InkSubtle
    val dots = rememberVectorPainter(Icons.Rounded.MoreHoriz)
    val round = RoundedCornerShape(50)
    Layout(
        content = {
            Box(Modifier.graphicsLayer { alpha = chips.indices.sumOf { slide.open(it).toDouble() }.toFloat().coerceIn(0f, 1f) }.background(HarborColors.Ink, round))
            chips.forEachIndexed { i, chip ->
                val last = i == chips.lastIndex
                val name = I18n.tr(chip.label)
                Box(
                    Modifier.clip(round).drawBehind { if (last && turn > 0f && chip.glyph == null) drawRect(HarborColors.Ink.copy(alpha = 0.13f * turn / 90f)) }
                        .clickable(onClickLabel = name, onClick = chip.onClick)
                        .semantics { contentDescription = name; selected = i == open; role = Role.Tab },
                )
                val picture: Painter = chip.glyph?.let { painterResource(it) } ?: dots
                Box(Modifier.size(glyphSize(chip, big)).drawBehind {
                    val cover = covers[i].floatValue
                    val tint = lerp(if (last && turn > 0f) HarborColors.Ink else idle, HarborColors.Canvas, cover)
                    rotate(if (chip.glyph == null) turn else 0f) { with(picture) { draw(size, colorFilter = ColorFilter.tint(tint)) } }
                })
                // Its name, as last shown: the dots have none, and it has still to close after them.
                var named by remember { mutableStateOf(chip) }
                if (chip.glyph != null && named !== chip) SideEffect { named = chip }
                val shown = if (chip.glyph != null) chip else named
                Box(Modifier.clipToBounds().drawWithContent {
                    val a = begins[i].floatValue.coerceIn(0f, size.width)
                    val b = ends[i].floatValue.coerceIn(a, size.width)
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    clipRect(left = if (rtl) size.width - b else a, right = if (rtl) size.width - a else b) { this@drawWithContent.drawContent() }
                }.graphicsLayer { alpha = ((slide.open(i) - 0.35f) / 0.65f).coerceIn(0f, 1f) }) {
                    if (shown.glyph != null) Row(
                        // At its full length whatever room there is: the capsule uncovers it.
                        Modifier.layout { m, c ->
                            val placed = m.measure(Constraints(maxWidth = Constraints.Infinity, maxHeight = c.maxHeight))
                            layout(c.maxWidth.takeIf { c.hasBoundedWidth } ?: placed.width, placed.height) { placed.placeRelative(0, 0) }
                        },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(shown.label, color = HarborColors.Canvas, fontSize = if (big) 15.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (shown.opensMenu) Icon(Icons.Rounded.UnfoldMore, null, tint = HarborColors.Canvas.copy(alpha = 0.6f), modifier = Modifier.size(15.dp))
                    }
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { parts, room ->
        val tall = height.roundToPx()
        val gap = 7.dp.roundToPx()
        val shutPad = (if (big) 14.dp else 12.dp).roundToPx()
        val openPad = (if (big) 19.dp else 16.dp).roundToPx()
        val loose = Constraints()
        val glyphs = chips.indices.map { parts[2 + it * 3].measure(loose) }
        val shutWidths = glyphs.map { it.width + shutPad * 2 }
        // A long name takes what the other icons leave.
        val longest = (room.maxWidth - shutWidths.sum() - gap - (openPad - shutPad) * 2).coerceAtLeast(0)
        val names = chips.indices.map { parts[3 + it * 3].maxIntrinsicWidth(tall).coerceAtMost(longest) }
        val p = chips.indices.map { slide.open(it).coerceIn(0f, 1f) }
        val openWidths = chips.indices.map { glyphs[it].width + openPad * 2 + if (names[it] > 0) gap + names[it] else 0 }
        val widths = chips.indices.map { (shutWidths[it] + (openWidths[it] - shutWidths[it]) * p[it]).roundToInt() }
        val between = if (chips.size < 2) 0f else ((room.maxWidth - widths.sum()) / (chips.size - 1f)).coerceAtLeast(0f)
        val lefts = FloatArray(chips.size)
        for (i in 1 until chips.size) lefts[i] = lefts[i - 1] + widths[i - 1] + between
        val (left, width) = capsule(FloatArray(chips.size) { slide.open(it) }, lefts, openWidths)
        val capsule = parts[0].measure(Constraints.fixed(width.roundToInt().coerceAtLeast(0), tall))
        val targets = chips.indices.map { parts[1 + it * 3].measure(Constraints.fixed(widths[it], tall)) }
        val inner = chips.indices.map { i -> shutPad + (openPad - shutPad) * p[i] }
        val labels = chips.indices.map { i ->
            parts[3 + i * 3].measure(Constraints(minWidth = 0, maxWidth = (widths[i] - inner[i] * 2 - glyphs[i].width - gap).roundToInt().coerceIn(0, names[i]), maxHeight = tall))
        }
        layout(room.maxWidth, room.maxHeight) {
            val top = (room.maxHeight - tall) / 2
            capsule.placeRelative(left.roundToInt(), top)
            chips.indices.forEach { i ->
                val x = lefts[i] + inner[i]
                // How much of the icon the capsule lies under, for its colour.
                val covered = minOf(left + width, x + glyphs[i].width) - maxOf(left, x)
                covers[i].floatValue = if (slide.open(i) <= 0f && p.all { it == 0f }) 0f else (covered / glyphs[i].width).coerceIn(0f, 1f)
                val name = x + glyphs[i].width + gap
                begins[i].floatValue = left - name
                ends[i].floatValue = left + width - name
                targets[i].placeRelative(lefts[i].roundToInt(), top)
                glyphs[i].placeRelative(x.roundToInt(), (room.maxHeight - glyphs[i].height) / 2)
                labels[i].placeRelative(name.roundToInt(), (room.maxHeight - labels[i].height) / 2)
            }
        }
    }
}

private fun glyphSize(chip: SectionChip, big: Boolean) = if (chip.glyph == null) (if (big) 28.dp else 24.dp) else if (big) 25.dp else 21.dp

/** Where the capsule is and how wide, between the places as [open] as they are: its left edge and its width. */
internal fun capsule(open: FloatArray, lefts: FloatArray, widths: List<Int>): Pair<Float, Float> {
    val sum = open.sum()
    if (sum <= 0.001f) return 0f to 0f
    var left = 0f
    var width = 0f
    for (i in open.indices) { left += open[i] * lefts[i]; width += open[i] * widths[i] }
    return left / sum to width / sum
}
