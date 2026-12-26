@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.harbor.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AddonCatalog
import app.harbor.android.data.CatalogAddon
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.manga.LanguagePanel
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/*
 * Browse, for Stremio addons on phones and tablets (AddonsScreen.kt has the TV's): two buttons that pick a
 * category and an order, a few addons with their artwork, then the charts, three to a column. A category, a chart or a search is one list.
 */

/** Where you are on Browse and what's loaded: kept while an addon's own page is open over it. */
@Stable
internal class AddonBrowseState {
    var category by mutableStateOf<String?>(null)
    /** The chart opened with See all, or the order of a category's list; null on the front page. */
    var sort by mutableStateOf<AddonCatalog.Sort?>(null)

    val charts = AddonCatalog.Sort.entries.associateWith { mutableStateOf<List<CatalogAddon>?>(null) }
    var chartsFailed by mutableStateOf(false)

    /** What [items] answers, so coming back doesn't ask again. */
    var asked by mutableStateOf<Any?>(null)
    var items by mutableStateOf<List<CatalogAddon>>(emptyList())
    var page by mutableIntStateOf(1)
    var more by mutableStateOf(false)
    var failed by mutableStateOf(false)

    val front = LazyGridState()
    val list = LazyGridState()

    fun home() { category = null; sort = null }
}

private suspend fun ask(sort: AddonCatalog.Sort, category: String? = null, query: String? = null, page: Int = 1): List<CatalogAddon>? =
    try { AddonCatalog.list(sort, category, query, page) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

@Composable
internal fun AddonBrowse(
    state: AddonBrowseState, query: String, side: Dp,
    isInstalled: (CatalogAddon) -> Boolean, onOpen: (CatalogAddon) -> Unit, onInstall: (CatalogAddon) -> Unit,
    onClearSearch: () -> Unit,
) {
    val text = query.trim()
    val front = text.isEmpty() && state.category == null && state.sort == null
    BackHandler(enabled = !front) { if (text.isNotEmpty()) onClearSearch() else state.home() }
    if (front) Front(state, side, isInstalled, onOpen, onInstall) else Listing(state, text, side, isInstalled, onOpen, onInstall)
}

@Composable
private fun BrowseGrid(grid: LazyGridState, side: Dp, content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(330.dp), Modifier.fillMaxSize(), grid,
    contentPadding = PaddingValues(start = side, end = side, bottom = LocalBarInset.current + LocalRadioRoom.current + 28.dp),
    horizontalArrangement = Arrangement.spacedBy(20.dp), content = content,
)

private fun LazyGridScope.across(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) { content() }

/** Lets a row that scrolls sideways run to the screen's edges inside the grid's padding. */
private fun Modifier.toEdges(side: Dp) = layout { measurable, constraints ->
    val extra = side.roundToPx()
    val wide = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

// ---------------- Category and order ----------------

@Composable
private fun categoryIcon(slug: String?): Painter = when (slug) {
    "anime" -> painterResource(R.drawable.nav_anime)
    "movies" -> painterResource(R.drawable.nav_movies)
    "tv+shows" -> painterResource(R.drawable.nav_tv)
    "live+tv" -> painterResource(R.drawable.nav_live)
    else -> rememberVectorPainter(
        when (slug) {
            null -> Icons.Rounded.Apps
            "torrents" -> Icons.Rounded.Hub
            "debrid+support" -> Icons.Rounded.Bolt
            "http+streams" -> Icons.Rounded.Language
            "usenet" -> Icons.Rounded.Newspaper
            "subtitles" -> Icons.Rounded.Subtitles
            "metadata" -> Icons.Rounded.Info
            "tracking" -> Icons.Rounded.TrackChanges
            "nsfw" -> Icons.Rounded.Explicit
            "asian+drama" -> Icons.Rounded.TheaterComedy
            "bollywood" -> Icons.Rounded.LocalMovies
            "music" -> Icons.Rounded.MusicNote
            "radios" -> Icons.Rounded.Radio
            else -> Icons.Rounded.Category
        },
    )
}

private const val ALL = "all"
/** Its full name is too long for the button in some languages. */
private const val LIVE_TV = "live+tv"

/** Two buttons, each with its list: the category, and the order. [sort] is null on the front page, which has every chart. */
@Composable
private fun Filters(state: AddonBrowseState, orders: List<AddonCatalog.Sort>, sort: AddonCatalog.Sort?, side: Dp) = BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 14.dp)) {
    val each = Modifier.width(minOf((maxWidth - 10.dp) / 2, 260.dp))
    val categories = AddonCatalog.categories
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Filter(
            if (state.category == LIVE_TV) "Live" else categories.firstOrNull { it.first == state.category }?.second ?: "Categories", state.category != null, each,
            listOf(ALL to "All") + categories, state.category ?: ALL,
            mark = { Icon(categoryIcon(it.takeIf { slug -> slug != ALL }), null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) },
            icon = categoryIcon(state.category),
        ) { slug ->
            if (slug == ALL) state.home() else { state.category = slug; if (state.sort != AddonCatalog.Sort.New) state.sort = AddonCatalog.Sort.Top }
        }
        // With no category or search, All is the front page again.
        val front = if (AddonCatalog.Sort.Rising in orders) listOf(ALL to "All") else emptyList()
        Filter(
            sort?.label ?: "Sort by", sort != null, each, front + orders.map { it.name to it.label }, sort?.name ?: ALL,
            mark = { Icon(orderIcon(it), null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) }, icon = orderIcon(sort?.name),
        ) { name -> state.sort = AddonCatalog.Sort.entries.firstOrNull { it.name == name } }
    }
}

@Composable
private fun orderIcon(name: String?): Painter = rememberVectorPainter(
    when (name) {
        AddonCatalog.Sort.Top.name -> Icons.Rounded.Star
        AddonCatalog.Sort.Rising.name -> Icons.AutoMirrored.Rounded.TrendingUp
        AddonCatalog.Sort.New.name -> Icons.Rounded.Schedule
        ALL -> Icons.Rounded.Apps
        else -> Icons.Rounded.SwapVert
    },
)

@Composable
private fun Filter(
    label: String, on: Boolean, modifier: Modifier, choices: List<Pair<String, String>>, chosen: String,
    mark: @Composable (String) -> Unit, icon: Painter, onPick: (String) -> Unit,
) = Box(modifier) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val ink = if (on) HarborColors.Accent else HarborColors.Ink
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(shape).background(if (on) HarborColors.Accent.copy(alpha = 0.13f) else HarborColors.Surface)
            .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.7f) else HarborColors.EdgeSoft, shape).clickable { open = true }.padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = ink, modifier = Modifier.size(20.dp))
    }
    if (open) LanguagePanel(choices, setOf(chosen), { open = false }, search = false, mark = mark) { open = false; onPick(it) }
}

// ---------------- Front page ----------------

@Composable
private fun Front(state: AddonBrowseState, side: Dp, isInstalled: (CatalogAddon) -> Boolean, onOpen: (CatalogAddon) -> Unit, onInstall: (CatalogAddon) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        state.chartsFailed = false
        state.charts.forEach { (sort, chart) -> if (chart.value.isNullOrEmpty()) chart.value = ask(sort) ?: emptyList() }
        state.chartsFailed = state.charts.values.all { it.value.isNullOrEmpty() }
    }
    val top = state.charts.getValue(AddonCatalog.Sort.Top).value
    val featured = remember(top) { top.orEmpty().filter { !it.background.isNullOrBlank() }.take(5) }
    BrowseGrid(state.front, side) {
        across("filters") { Filters(state, AddonCatalog.Sort.entries, null, side) }
        if (state.chartsFailed) across("failed") { Unreachable { attempt++ } }
        else if (top == null) across("loading") { Waiting() }
        if (featured.isNotEmpty()) across("featured") { Featured(featured, side, isInstalled, onOpen, onInstall) }
        state.charts.forEach { (sort, chart) ->
            val list = chart.value
            if (!list.isNullOrEmpty()) across("chart_${sort.name}") {
                Chart(sort.label, list.take(15), side, ranked = sort == AddonCatalog.Sort.Top, isInstalled, onOpen, onInstall) { state.sort = sort }
            }
        }
    }
}

@Composable
private fun Featured(addons: List<CatalogAddon>, side: Dp, isInstalled: (CatalogAddon) -> Boolean, onOpen: (CatalogAddon) -> Unit, onInstall: (CatalogAddon) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    // The next one shows at the edge, so it's plain there are more.
    val width = minOf(maxWidth - if (addons.size > 1) 26.dp else 0.dp, 400.dp)
    val row = rememberLazyListState()
    LazyRow(Modifier.toEdges(side), row, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = rememberSnapFlingBehavior(row)) {
        items(addons, key = { it.manifestUrl }) { addon ->
            val shape = RoundedCornerShape(20.dp)
            Box(Modifier.width(width).height(178.dp).clip(shape).background(HarborColors.Surface).clickable { onOpen(addon) }) {
                AsyncImage(addon.background, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x1F000000), 0.4f to Color(0x59000000), 1f to Color(0xF2000000))))
                Box(Modifier.fillMaxSize().border(1.dp, Color(0x1FFFFFFF), shape))
                Row(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AddonLogo(addon.manifest, 46)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        NameText(addon.manifest.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        addon.manifest.description?.takeIf { it.isNotBlank() }?.let { Text(it.oneLine(), color = Color(0xCCFFFFFF), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    GetButton(isInstalled(addon), onArt = true) { onInstall(addon) }
                }
            }
        }
    }
}

/** A chart in columns of three that slide sideways: more names on screen than a card each. */
@Composable
private fun Chart(
    title: String, addons: List<CatalogAddon>, side: Dp, ranked: Boolean,
    isInstalled: (CatalogAddon) -> Boolean, onOpen: (CatalogAddon) -> Unit, onInstall: (CatalogAddon) -> Unit, onAll: () -> Unit,
) = Column(Modifier.padding(top = 22.dp)) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onAll).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text("See all", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = remember(addons) { addons.chunked(3) }
        val width = minOf(maxWidth - if (columns.size > 1) 26.dp else 0.dp, 380.dp)
        val row = rememberLazyListState()
        LazyRow(Modifier.toEdges(side), row, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(16.dp), flingBehavior = rememberSnapFlingBehavior(row)) {
            itemsIndexed(columns, key = { _, column -> column.first().manifestUrl }) { c, column ->
                Column(Modifier.width(width)) {
                    column.forEachIndexed { i, addon ->
                        AddonRow(addon, isInstalled(addon), rank = if (ranked) c * 3 + i + 1 else null, line = i < column.lastIndex, lines = 1, { onOpen(addon) }) { onInstall(addon) }
                    }
                }
            }
        }
    }
}

// ---------------- A category, a chart, or a search ----------------

@Composable
private fun Listing(state: AddonBrowseState, query: String, side: Dp, isInstalled: (CatalogAddon) -> Boolean, onOpen: (CatalogAddon) -> Unit, onInstall: (CatalogAddon) -> Unit) {
    // Rising is one list of its own: a category or a search has no such order.
    val orders = if (query.isEmpty() && state.category == null) AddonCatalog.Sort.entries else listOf(AddonCatalog.Sort.Top, AddonCatalog.Sort.New)
    val sort = state.sort?.takeIf { it in orders } ?: AddonCatalog.Sort.Top
    var attempt by remember { mutableIntStateOf(0) }
    val wanted = listOf(query, state.category, sort)
    val ready = state.asked == wanted
    LaunchedEffect(wanted, attempt) {
        if (state.asked == wanted && !state.failed) return@LaunchedEffect
        if (query.isNotEmpty()) delay(TYPING_PAUSE)
        state.failed = false
        val first = ask(sort, state.category, query)
        state.items = first.orEmpty().distinctBy { it.manifestUrl }
        state.page = 1
        state.more = sort != AddonCatalog.Sort.Rising && first.orEmpty().size >= PAGE
        state.failed = first == null
        state.asked = wanted
        state.list.scrollToItem(0)
    }
    // The next page is asked for as the end comes near.
    val nearEnd by remember { derivedStateOf { state.list.layoutInfo.let { info -> (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 8 } } }
    LaunchedEffect(nearEnd, state.page, state.asked, ready) {
        if (!nearEnd || !ready || !state.more) return@LaunchedEffect
        val next = ask(sort, state.category, query, state.page + 1)
        val known = state.items.mapTo(HashSet()) { it.manifestUrl }
        state.more = next.orEmpty().size >= PAGE
        state.items = state.items + next.orEmpty().filter { known.add(it.manifestUrl) }
        state.page++
    }
    BrowseGrid(state.list, side) {
        across("filters") { Filters(state, orders, sort, side) }
        when {
            !ready -> across("loading") { Waiting() }
            state.failed -> across("failed") { Unreachable { attempt++ } }
            state.items.isEmpty() -> across("none") { EmptyState("No addons found", if (query.isNotEmpty()) "Nothing matches \"$query\"." else "Nothing in this category yet.") }
            else -> {
                items(state.items, key = { it.manifestUrl }, contentType = { "addon" }) { addon ->
                    AddonRow(addon, isInstalled(addon), rank = null, line = true, lines = 2, { onOpen(addon) }) { onInstall(addon) }
                }
                if (state.more) across("more") { Waiting() }
            }
        }
    }
}

// ---------------- Pieces ----------------

private const val PAGE = 30

private fun String.oneLine() = replace(Regex("\\s+"), " ").trim()

@Composable
private fun AddonRow(addon: CatalogAddon, installed: Boolean, rank: Int?, line: Boolean, lines: Int, onOpen: () -> Unit, onInstall: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen),
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (rank != null) NameText("$rank", color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.widthIn(min = 20.dp))
        AddonLogo(addon.manifest, 50)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(addon.manifest.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            addon.manifest.description?.takeIf { it.isNotBlank() }?.let { Text(it.oneLine(), color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = lines, overflow = TextOverflow.Ellipsis) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stars(addon.stars)
                Text(resourceSummary(addon.manifest), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        GetButton(installed) { onInstall() }
    }
    if (line) Box(Modifier.fillMaxWidth().padding(start = if (rank != null) 94.dp else 62.dp).height(1.dp).background(HarborColors.EdgeSoft))
}

/** Install, or a check for one you have: its own page has the rest. */
@Composable
private fun GetButton(installed: Boolean, onArt: Boolean = false, onInstall: () -> Unit) {
    if (installed) {
        Icon(Icons.Rounded.Check, "Installed", tint = if (onArt) Color.White else HarborColors.Accent, modifier = Modifier.size(34.dp).clip(CircleShape).background(if (onArt) Color(0x33FFFFFF) else HarborColors.Accent.copy(alpha = 0.13f)).padding(8.dp))
        return
    }
    Text(
        "Install", color = if (onArt) Color.Black else HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(if (onArt) Color.White else HarborColors.Raised).clickable(onClick = onInstall).padding(horizontal = 15.dp, vertical = 9.dp),
    )
}

@Composable
private fun Waiting() = Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(30.dp), color = HarborColors.Accent, strokeWidth = 3.dp) }

@Composable
private fun Unreachable(onRetry: () -> Unit) = PluginsEmpty("Couldn't reach the addon directory", "stremio-addons.net didn't answer. You can still add an addon by its link with Add.", "Try again", onRetry)
