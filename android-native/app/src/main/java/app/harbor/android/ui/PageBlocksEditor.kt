package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.harbor.android.data.AppSettings
import app.harbor.android.data.PageBlock
import app.harbor.android.data.PageLayout
import app.harbor.android.data.PageRows
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import kotlin.math.abs

private val RowHeight = 54.dp

internal object PageBlocksChoices {
    private val all = listOf("home" to "Home", "movies" to "Movies", "shows" to "Shows", "anime" to "Anime")

    fun pages(hideAnime: Boolean): List<Pair<String, String>> =
        if (hideAnime) all.filterNot { it.first == "anime" } else all

    fun resolvePage(page: String, hideAnime: Boolean): String {
        val available = pages(hideAnime)
        return if (available.any { it.first == page }) page else available.first().first
    }
}

/** One page's blocks as drawn: the banner stays first, movable rows follow in the user's order, and hidden rows stay in place. */
internal data class BlockOrderState(
    val blocks: List<PageBlock>,
    val layout: PageLayout,
) {
    private val unique: List<PageBlock> = blocks.distinctBy { it.id }
    private val byId: Map<String, PageBlock> = unique.associateBy { it.id }
    private val available: List<String> = unique.map { it.id }

    val hero: PageBlock? = unique.firstOrNull { it.id == PageRows.HERO }
    val movable: List<PageBlock> =
        PageRows.arranged(available.filter { it != PageRows.HERO }, layout).mapNotNull { byId[it] }
    val rows: List<PageBlock> = if (hero != null) listOf(hero) + movable else movable

    fun isHidden(id: String): Boolean = id in layout.hidden

    /** One step up (-1) or down (1) among movable rows, or null when [id] is the banner or at an edge. */
    fun moved(id: String, by: Int): BlockOrderState? {
        if (id == PageRows.HERO) return null
        val from = movable.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in movable.indices || to == from) return null
        return copy(layout = PageRows.move(layout, available, id, to))
    }

    fun toggled(id: String): BlockOrderState = copy(layout = PageRows.toggle(layout, id))
}

@Composable
internal fun PageBlocksEditor(
    settings: AppSettings,
    known: Map<String, List<PageBlock>>,
    startPage: String = "home",
    onChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    val pages = PageBlocksChoices.pages(settings.hideAnime)
    var selectedPage by rememberSaveable(startPage) { mutableStateOf(startPage) }
    val activePage = PageBlocksChoices.resolvePage(selectedPage, settings.hideAnime)
    val saved = BlockOrderState(known[activePage].orEmpty(), settings.pageLayout(activePage))
    var now by remember(activePage, saved) { mutableStateOf(saved) }
    val latest = rememberUpdatedState(now)
    var dragged by remember(activePage) { mutableStateOf<String?>(null) }
    var offset by remember(activePage) { mutableFloatStateOf(0f) }
    val save by rememberUpdatedState(onChange)
    val change by rememberUpdatedState { next: BlockOrderState -> now = next }
    val commitOrder by rememberUpdatedState { next: BlockOrderState ->
        save { s -> s.withPageLayout(activePage, s.pageLayout(activePage).copy(order = next.layout.order)) }
    }
    fun toggleBlock(id: String) {
        now = now.toggled(id)
        save { s -> s.withPageLayout(activePage, PageRows.toggle(s.pageLayout(activePage), id)) }
    }
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PillChoice(pages, activePage) { selectedPage = it }
        if (now.rows.isEmpty()) {
            Text(
                "Open this page once and its rows appear here.",
                color = HarborColors.InkMuted,
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
            )
        } else {
            Column(
                Modifier.fillMaxWidth().glass(shape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.35f), HarborColors.EdgeSoft).padding(vertical = 6.dp),
            ) {
                now.hero?.let { hero ->
                    key(PageRows.HERO) {
                        val name = I18n.tr(hero.title)
                        val hidden = now.isHidden(hero.id)
                        Row(
                            Modifier.fillMaxWidth().height(RowHeight)
                                .padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                hero.title,
                                color = if (hidden) HarborColors.InkSubtle.copy(alpha = 0.6f) else HarborColors.Ink,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            Eye(name, !hidden, true) { toggleBlock(hero.id) }
                            // Aligns the banner's eye with the movable rows' eye column (two 40dp arrows + 44dp handle).
                            Spacer(Modifier.width(124.dp))
                        }
                    }
                }
                now.movable.forEachIndexed { index, block ->
                    key(block.id) {
                        val name = I18n.tr(block.title)
                        val held = dragged == block.id
                        val hidden = now.isHidden(block.id)
                        val canUp = index > 0
                        val canDown = index < now.movable.lastIndex
                        Row(
                            Modifier.fillMaxWidth().height(RowHeight)
                                .zIndex(if (held) 1f else 0f)
                                .graphicsLayer { translationY = if (dragged == block.id) offset * density else 0f }
                                .padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (held) HarborColors.Elevated else Color.Transparent)
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                block.title,
                                color = if (hidden) HarborColors.InkSubtle.copy(alpha = 0.6f) else HarborColors.Ink,
                                fontSize = 15.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            Eye(name, !hidden, true) { toggleBlock(block.id) }
                            Arrow(Icons.Rounded.KeyboardArrowUp, I18n.tr("Move up") + ", $name", canUp) {
                                now.moved(block.id, -1)?.let { now = it; commitOrder(it) }
                            }
                            Arrow(Icons.Rounded.KeyboardArrowDown, I18n.tr("Move down") + ", $name", canDown) {
                                now.moved(block.id, 1)?.let { now = it; commitOrder(it) }
                            }
                            Box(
                                Modifier.size(44.dp).pointerInput(activePage, block.id) {
                                    // The arrangement as this drag has it: several steps can come before the next recomposition.
                                    var at = latest.value
                                    var startOrder = at.layout.order
                                    fun drop() {
                                        dragged = null
                                        offset = 0f
                                        if (at.layout.order != startOrder) commitOrder(at)
                                    }
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            at = latest.value
                                            startOrder = at.layout.order
                                            dragged = block.id
                                            offset = 0f
                                        },
                                        onDragEnd = ::drop,
                                        onDragCancel = ::drop,
                                    ) { input, amount ->
                                        input.consume()
                                        offset += amount.toDp().value
                                        while (true) {
                                            val by = if (offset > 0) 1 else -1
                                            val next = at.moved(block.id, by)
                                            if (next == null) {
                                                offset = if (by > 0) offset.coerceAtMost(0f) else offset.coerceAtLeast(0f)
                                                break
                                            }
                                            val travel = by * RowHeight.value
                                            if (abs(offset) <= RowHeight.value / 2f) break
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
        if (now.layout.changed) Text(
            "Reset this page",
            color = HarborColors.InkMuted,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(50))
                .clickable {
                    now = now.copy(layout = PageLayout())
                    save { s -> s.withPageLayout(activePage, PageLayout()) }
                }
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}
