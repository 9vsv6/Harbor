package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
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
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.harbor.android.R
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.theme.solid

/**
 * Your sections (Settings > Customize navigation, and setup's last page): which ones show, and their one order. Upright, the
 * first ones sit in the bottom bar and the last ones in your picture's menu; a tablet's side rail has the first ones and the rest behind its "More".
 */
internal object BarSections {
    /** Places in the bar before "More". */
    const val PLACES = 4

    /** In a saved order, the ids after this are in your picture's menu. Orders from before it only name the bar's. */
    private const val MENU = "menu"

    /** In your picture's menu until you move them into the bar. */
    private val menuFirst = listOf(PhoneSection.Library, PhoneSection.Calendar, PhoneSection.Collections, PhoneSection.Downloads, PhoneSection.Devices)

    /** The bar's sections and the menu's, hidden ones too; one the order doesn't name keeps its usual place, after those it does. */
    fun arranged(order: List<String>): Pair<List<PhoneSection>, List<PhoneSection>> {
        fun named(ids: List<String>) = ids.mapNotNull { id -> PhoneSection.entries.firstOrNull { it.id == id } }.distinct()
        val bar = named(order.takeWhile { it != MENU })
        // Home always has a place in the bar.
        val menu = named(order.dropWhile { it != MENU }) - bar.toSet() - PhoneSection.Home
        val rest = PhoneSection.entries - bar.toSet() - menu.toSet()
        return (bar + rest.filter { it !in menuFirst }) to (menu + rest.filter { it in menuFirst })
    }

    /** The order to save; empty is Harbor's own. */
    fun save(bar: List<PhoneSection>, menu: List<PhoneSection>): List<String> =
        if (bar to menu == arranged(emptyList())) emptyList() else bar.map { it.id } + MENU + menu.map { it.id }

    /** Home can't be hidden: it's where Harbor opens. */
    fun canHide(section: PhoneSection) = section != PhoneSection.Home

    fun visible(settings: AppSettings, section: PhoneSection): Boolean = when (section) {
        PhoneSection.Home -> true
        PhoneSection.Anime -> !settings.hideAnime
        PhoneSection.Manga -> settings.mangaEnabled
        PhoneSection.Ebooks -> settings.ebooksEnabled
        else -> settings.navShown(section.id)
    }

    fun show(settings: AppSettings, section: PhoneSection, on: Boolean): AppSettings = when (section) {
        PhoneSection.Home -> settings
        PhoneSection.Anime -> settings.copy(hideAnime = !on)
        PhoneSection.Manga -> settings.copy(mangaGroup = settings.mangaGroup.copy(mangaEnabled = on))
        PhoneSection.Ebooks -> settings.copy(mangaGroup = settings.mangaGroup.copy(ebooksEnabled = on))
        else -> settings.copy(mangaGroup = settings.mangaGroup.copy(navHidden = if (on) settings.navHidden - section.id else (settings.navHidden + section.id).distinct()))
    }

    /** The bar's sections that show, in order. */
    fun shown(settings: AppSettings): List<PhoneSection> = arranged(settings.navOrder).first.filter { visible(settings, it) }

    /** The ones in your picture's menu that show, in order. */
    fun menu(settings: AppSettings): List<PhoneSection> = arranged(settings.navOrder).second.filter { visible(settings, it) }

    /** What sits in the bar and what is behind "More"; a single one left over gets a place of its own. */
    fun <T> split(shown: List<T>, places: Int = PLACES): Pair<List<T>, List<T>> =
        if (shown.size <= places + 1) shown to emptyList() else shown.take(places) to shown.drop(places)

    /** Places in the side rail before its "More", on a screen [height] dp high. */
    fun railPlaces(height: Int): Int = ((height - 300) / 58).coerceIn(PLACES, 7)

    /** The side rail's [items] that show, in the very order Settings > Customize navigation lists them. */
    fun <T> rail(items: List<T>, settings: AppSettings, id: (T) -> String): List<T> =
        arranged(settings.navOrder).let { (bar, menu) -> bar + menu }.filter { visible(settings, it) }.mapNotNull { s -> items.firstOrNull { id(it) == s.id } }
}

private val RowHeight = 54.dp
private val GroupHeight = 34.dp

private enum class Heading(val label: String) { Bar("Bottom bar"), More("More menu (•••)"), Menu("Profile menu"), Side("Side bar") }

/**
 * Where the sections are: in the bar (and behind "More") or in your picture's menu. The [hidden] ones keep their places.
 * [side]: a side bar shows them all as one list, so a step always passes a neighbour.
 */
internal data class Placing(val bar: List<PhoneSection>, val menu: List<PhoneSection>, val hidden: Set<PhoneSection>, val side: Boolean = false, val places: Int = BarSections.PLACES) {
    val split = BarSections.split((if (side) bar + menu else bar) - hidden, places)

    /** The list as drawn: headings and sections, top to bottom. */
    val rows: List<Any> = if (side) buildList {
        add(Heading.Side)
        (bar + menu).forEach { if (it == split.second.firstOrNull()) add(Heading.More); add(it) }
    } else buildList {
        add(Heading.Bar)
        bar.forEach { if (it == split.second.firstOrNull()) add(Heading.More); add(it) }
        add(Heading.Menu)
        addAll(menu)
    }

    /** One step up (-1) or down (1), or null where [section] can't go. */
    fun moved(section: PhoneSection, by: Int): Placing? {
        fun List<PhoneSection>.step(from: Int) = toMutableList().apply { add(from + by, removeAt(from)) }
        val inBar = bar.indexOf(section)
        val inMenu = menu.indexOf(section)
        return when {
            inBar >= 0 && inBar + by in bar.indices -> copy(bar = bar.step(inBar))
            side && inBar >= 0 -> menu.firstOrNull()?.takeIf { by > 0 }?.let { next ->
                // Home stays in the bar: the one below it comes up instead.
                if (section == PhoneSection.Home) copy(bar = bar.dropLast(1) + next + section, menu = menu - next)
                else copy(bar = bar - section, menu = listOf(next, section) + (menu - next))
            }
            inBar >= 0 -> if (by > 0 && section != PhoneSection.Home) copy(bar = bar - section, menu = listOf(section) + menu) else null
            inMenu + by in menu.indices -> copy(menu = menu.step(inMenu))
            side -> if (by < 0) copy(bar = bar.dropLast(1) + section + bar.last(), menu = menu - section) else null
            else -> if (by < 0) copy(bar = bar + section, menu = menu - section) else null
        }
    }

    /** How far down the list [section] sits, in dp; [mangaBox] is the height of what shows under Manga. */
    fun top(section: PhoneSection, mangaBox: Float = 0f): Float = rows.takeWhile { it != section }.fold(0f) { sum, row ->
        sum + (if (row is Heading) GroupHeight else RowHeight).value + if (row == PhoneSection.Manga) mangaBox else 0f
    }
}

/** The bottom bar as it will look (upright), then every section: an eye to hide it, and arrows or a handle to move it. [underManga] shows under Manga while it's on. */
@Composable
internal fun BarOrder(settings: AppSettings, modifier: Modifier = Modifier, underManga: (@Composable () -> Unit)? = null, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val side = sideRailLayout()
    val places = if (side) BarSections.railPlaces(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp) else BarSections.PLACES
    val saved = BarSections.arranged(settings.navOrder).let { (bar, menu) ->
        Placing(bar, menu, PhoneSection.entries.filterNot { BarSections.visible(settings, it) }.toSet(), side, places)
    }
    var now by remember(saved) { mutableStateOf(saved) }
    val latest = rememberUpdatedState(now)
    var dragged by remember { mutableStateOf<PhoneSection?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var mangaBox by remember { mutableFloatStateOf(0f) }
    val save by rememberUpdatedState(onChange)
    val change by rememberUpdatedState { next: Placing -> now = next }
    fun commit(it: Placing) = save { s -> s.copy(mangaGroup = s.mangaGroup.copy(navOrder = BarSections.save(it.bar, it.menu))) }
    val (bar, more) = now.split
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!side) Row(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 400.dp).fillMaxWidth().height(54.dp).glass(RoundedCornerShape(50), HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            bar.forEachIndexed { i, s ->
                Row(
                    Modifier.height(40.dp).solid(RoundedCornerShape(50), if (i == 0) HarborColors.Solid else HarborColors.Elevated).padding(horizontal = if (i == 0) 15.dp else 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(painterResource(s.glyph), null, tint = if (i == 0) HarborColors.OnSolid else HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
                    if (i == 0) Text(s.label, color = HarborColors.OnSolid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (more.isNotEmpty()) Icon(Icons.Rounded.MoreHoriz, null, tint = HarborColors.InkSubtle, modifier = Modifier.padding(horizontal = 11.dp).size(24.dp))
        }
        Column(Modifier.fillMaxWidth().glass(shape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.35f), HarborColors.EdgeSoft).padding(vertical = 6.dp)) {
            // One list for the headings and the sections, so a section keeps its drag while it passes a heading.
            now.rows.forEach { row ->
                key(row) {
                    if (row is Heading) Group(row.label)
                    if (row is PhoneSection) {
                        val name = I18n.tr(row.label)
                        val held = dragged == row
                        val hidden = row in now.hidden
                        val up = now.moved(row, -1)
                        val down = now.moved(row, 1)
                        Column(
                            Modifier.zIndex(if (held) 1f else 0f).graphicsLayer { translationY = if (dragged == row) offset * density else 0f },
                        ) {
                        Row(
                            Modifier.fillMaxWidth().height(RowHeight)
                                .padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (held) HarborColors.Elevated else Color.Transparent)
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(row.glyph), null, tint = (if (side || row in bar) HarborColors.Ink else HarborColors.InkMuted).copy(alpha = if (hidden) 0.4f else 1f), modifier = Modifier.size(22.dp))
                            Text(row.label, color = if (hidden) HarborColors.InkSubtle.copy(alpha = 0.6f) else HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 14.dp))
                            Eye(name, !hidden, BarSections.canHide(row)) { save { s -> BarSections.show(s, row, hidden) } }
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
                                            val travel = next.top(row, mangaBox) - at.top(row, mangaBox)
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
                        if (row == PhoneSection.Manga && underManga != null) {
                            val density = androidx.compose.ui.platform.LocalDensity.current.density
                            Box(Modifier.onSizeChanged { mangaBox = it.height / density }) {
                                androidx.compose.animation.AnimatedVisibility(!hidden) {
                                    Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) { underManga() }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
        if (settings.navOrder.isNotEmpty()) Text(
            "Reset order", color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(50)).clickable { onChange { s -> s.copy(mangaGroup = s.mangaGroup.copy(navOrder = emptyList())) } }.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun Group(label: String) = Box(Modifier.height(GroupHeight).padding(start = 18.dp), contentAlignment = Alignment.CenterStart) {
    Text(label, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** Open while the section shows, crossed out while it's hidden. */
@Composable
internal fun Eye(name: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center,
) {
    Icon(
        painterResource(if (on) R.drawable.set_eye else R.drawable.set_eye_off), I18n.tr(if (on) "Hide" else "Show") + ", $name",
        tint = if (!enabled) HarborColors.InkMuted.copy(alpha = 0.25f) else if (on) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(20.dp),
    )
}

@Composable
internal fun Arrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (enabled) HarborColors.InkMuted else HarborColors.InkMuted.copy(alpha = 0.25f), modifier = Modifier.size(22.dp)) }
