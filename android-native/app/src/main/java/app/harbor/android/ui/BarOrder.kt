package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text

/** The order of the bottom bar's sections (Settings > Sections, and setup's last page). */
internal object BarSections {
    /** Places in the bar before "More". */
    const val PLACES = 4

    /** Library is in your picture's menu until you move it into the bar, which is when the order names it. */
    fun libraryInBar(settings: AppSettings): Boolean = PhoneSection.Library.id in settings.navOrder

    /** The bar's sections in the chosen order; one the order doesn't name keeps its usual place, after those it does. */
    fun ordered(order: List<String>): List<PhoneSection> {
        val named = order.mapNotNull { id -> PhoneSection.entries.firstOrNull { it.id == id } }.distinct()
        return named + (PhoneSection.entries - named.toSet() - PhoneSection.Library)
    }

    /** The bar's sections that are on, in order. */
    fun shown(settings: AppSettings): List<PhoneSection> = ordered(settings.navOrder).filter { s ->
        when (s) {
            PhoneSection.Anime -> !settings.hideAnime
            PhoneSection.Manga -> settings.mangaEnabled
            PhoneSection.Ebooks -> settings.ebooksEnabled
            PhoneSection.Plugins, PhoneSection.Live -> settings.navShown(s.id)
            PhoneSection.Home, PhoneSection.Discover, PhoneSection.Movies, PhoneSection.Shows, PhoneSection.Library -> true
        }
    }

    /** What sits in the bar and what is behind "More"; a single one left over gets a place of its own. */
    fun split(shown: List<PhoneSection>): Pair<List<PhoneSection>, List<PhoneSection>> =
        if (shown.size <= PLACES + 1) shown to emptyList() else shown.take(PLACES) to shown.drop(PLACES)

    /** The order to save once the bar's sections that are on were put in [arranged]: the hidden ones keep their places. */
    fun save(order: List<String>, arranged: List<PhoneSection>): List<String> {
        val next = arranged.iterator()
        val out = ordered(order).mapNotNull { if (it !in arranged && it != PhoneSection.Library) it else if (next.hasNext()) next.next() else null }.toMutableList()
        next.forEachRemaining { out += it }
        return if (out == ordered(emptyList())) emptyList() else out.map { it.id }
    }

    /** The side rail's [items] in the chosen order; pages the bar doesn't have (Calendar, Collections, Downloads, Library in the menu) keep their places. */
    fun <T> rail(items: List<T>, order: List<String>, id: (T) -> String): List<T> {
        if (order.isEmpty()) return items
        val rank = ordered(order).map { it.id }
        val sorted = items.filter { id(it) in rank }.sortedBy { rank.indexOf(id(it)) }.iterator()
        return items.map { if (id(it) in rank) sorted.next() else it }
    }
}

private val RowHeight = 54.dp
private val GroupHeight = 34.dp

private enum class Heading(val label: String) { Bar("In the bar"), More("Behind the ••• button"), Menu("In your picture's menu") }

/** Where the sections are: in the bar (and behind "More"), or, for Library only, in your picture's menu. */
private data class Placing(val bar: List<PhoneSection>, val libraryInMenu: Boolean) {
    /** The list as drawn: headings and sections, top to bottom. */
    val rows: List<Any> = BarSections.split(bar).let { (first, more) ->
        listOf(Heading.Bar) + first + (if (more.isEmpty()) emptyList() else listOf(Heading.More) + more) +
            Heading.Menu + (if (libraryInMenu) listOf(PhoneSection.Library) else emptyList())
    }

    /** One step up (-1) or down (1), or null where [section] can't go. */
    fun moved(section: PhoneSection, by: Int): Placing? {
        val from = bar.indexOf(section)
        return when {
            from < 0 -> if (by < 0) Placing(bar + section, false) else null
            from + by in bar.indices -> copy(bar = bar.toMutableList().apply { add(from + by, removeAt(from)) })
            by > 0 && section == PhoneSection.Library -> Placing(bar - section, true)
            else -> null
        }
    }

    /** How far down the list [section] sits, in dp. */
    fun top(section: PhoneSection): Float =
        rows.takeWhile { it != section }.fold(0f) { sum, row -> sum + (if (row is Heading) GroupHeight else RowHeight).value }
}

/** The bar as it will look, then its sections to drag (or move with the arrows) into place. */
@Composable
internal fun BarOrder(settings: AppSettings, modifier: Modifier = Modifier, onOrder: (List<String>) -> Unit) {
    val saved = Placing(BarSections.shown(settings), !BarSections.libraryInBar(settings))
    var now by remember(saved) { mutableStateOf(saved) }
    val latest = rememberUpdatedState(now)
    var dragged by remember { mutableStateOf<PhoneSection?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val currentSettings by rememberUpdatedState(settings)
    val save by rememberUpdatedState(onOrder)
    val change by rememberUpdatedState { next: Placing -> now = next }
    fun commit(it: Placing) = save(BarSections.save(currentSettings.navOrder, it.bar))
    val (bar, more) = BarSections.split(now.bar)
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 400.dp).fillMaxWidth().height(54.dp).clip(RoundedCornerShape(50))
                .background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            bar.forEachIndexed { i, s ->
                Row(
                    Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (i == 0) HarborColors.Ink else HarborColors.Elevated).padding(horizontal = if (i == 0) 15.dp else 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(painterResource(s.glyph), null, tint = if (i == 0) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
                    if (i == 0) Text(s.label, color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (more.isNotEmpty()) Icon(Icons.Rounded.MoreHoriz, null, tint = HarborColors.InkSubtle, modifier = Modifier.padding(horizontal = 11.dp).size(24.dp))
        }
        Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Canvas.copy(alpha = 0.35f)).border(1.dp, HarborColors.EdgeSoft, shape).padding(vertical = 6.dp)) {
            // One list for the headings and the sections, so a section keeps its drag while it passes a heading.
            now.rows.forEach { row ->
                key(row) {
                    if (row is Heading) Group(row.label)
                    if (row is PhoneSection) {
                        val name = I18n.tr(row.label)
                        val held = dragged == row
                        val up = now.moved(row, -1)
                        val down = now.moved(row, 1)
                        Row(
                            Modifier.fillMaxWidth().height(RowHeight).zIndex(if (held) 1f else 0f)
                                .graphicsLayer { translationY = if (dragged == row) offset * density else 0f }
                                .padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (held) HarborColors.Elevated else Color.Transparent)
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(row.glyph), null, tint = if (row in bar) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(22.dp))
                            Text(row.label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 14.dp))
                            Arrow(Icons.Rounded.KeyboardArrowUp, I18n.tr("Move up") + ", $name", up != null) { up?.let { now = it; commit(it) } }
                            Arrow(Icons.Rounded.KeyboardArrowDown, I18n.tr("Move down") + ", $name", down != null) { down?.let { now = it; commit(it) } }
                            Box(
                                Modifier.size(44.dp).pointerInput(row) {
                                    // The arrangement as this drag has it: several steps can come before the next recomposition.
                                    var at = latest.value
                                    fun drop() { dragged = null; offset = 0f; commit(at) }
                                    detectVerticalDragGestures(
                                        onDragStart = { at = latest.value; dragged = row; offset = 0f },
                                        onDragEnd = ::drop,
                                        onDragCancel = ::drop,
                                    ) { input, amount ->
                                        input.consume()
                                        offset += amount.toDp().value
                                        while (true) {
                                            val by = if (offset > 0) 1 else -1
                                            val next = at.moved(row, by) ?: break
                                            val travel = next.top(row) - at.top(row)
                                            if (kotlin.math.abs(offset) <= maxOf(kotlin.math.abs(travel) / 2, 10f)) break
                                            at = next
                                            change(next)
                                            offset -= travel
                                        }
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.DragHandle, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp)) }
                        }
                    }
                }
            }
        }
        if (settings.navOrder.isNotEmpty()) Text(
            "Reset order", color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(50)).clickable { onOrder(emptyList()) }.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun Group(label: String) = Box(Modifier.height(GroupHeight).padding(start = 18.dp), contentAlignment = Alignment.CenterStart) {
    Text(label, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
private fun Arrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (enabled) HarborColors.InkMuted else HarborColors.InkMuted.copy(alpha = 0.25f), modifier = Modifier.size(22.dp)) }
