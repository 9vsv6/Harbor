package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import app.harbor.android.ui.theme.ModalBottomSheet
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Stream
import app.harbor.android.data.plugins.PluginBrowse
import app.harbor.android.data.plugins.PluginBrowse.withoutRepeats
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import app.harbor.android.ui.theme.solid

/*
 * Harbor's Plugins page (the puzzle in the sidebar): each installed plugin's own home rows, and
 * a plugin title's page with its episodes and links.
 */

/** What you arranged on the Plugins page (PC's section-order.ts): plugin order, row order, hidden rows. */
internal class PluginArrangement(private val prefs: android.content.SharedPreferences) {
    var plugins by mutableStateOf(list("plugins"))
    var hidden by mutableStateOf(list("hidden").toSet())
    private val rowOrders = androidx.compose.runtime.mutableStateMapOf<String, List<String>>()
    var selected: String? by mutableStateOf(prefs.getString("selected", null))

    private fun list(key: String) = prefs.getString(key, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    private fun put(key: String, value: Collection<String>) = prefs.edit().putString(key, value.joinToString("\n")).apply()

    /** The ones you opened last, newest first. */
    var recent by mutableStateOf(list("recent"))

    fun pick(id: String) {
        selected = id; prefs.edit().putString("selected", id).apply()
        recent = (listOf(id) + (recent - id)).take(12); put("recent", recent)
    }

    /** Installed plugins, the ones you moved first in your order, the rest as installed. */
    fun <T> sortPlugins(list: List<T>, id: (T) -> String): List<T> =
        list.sortedBy { plugins.indexOf(id(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }

    fun rowOrder(pluginId: String) = rowOrders.getOrPut(pluginId) { list("rows:$pluginId") }

    fun sortRows(pluginId: String, rows: List<PluginBrowse.Row>): List<PluginBrowse.Row> {
        val order = rowOrder(pluginId)
        return rows.withIndex().sortedWith(compareBy({ order.indexOf(it.value.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.index })).map { it.value }
    }

    fun movePlugin(all: List<String>, id: String, by: Int) {
        val next = all.toMutableList(); val i = next.indexOf(id); val j = i + by
        if (i < 0 || j !in next.indices) return
        next.add(j, next.removeAt(i)); plugins = next; put("plugins", next)
    }

    fun moveRow(pluginId: String, all: List<String>, key: String, by: Int) {
        val next = all.toMutableList(); val i = next.indexOf(key); val j = i + by
        if (i < 0 || j !in next.indices) return
        next.add(j, next.removeAt(i)); rowOrders[pluginId] = next; put("rows:$pluginId", next)
    }

    fun toggle(key: String) { hidden = if (key in hidden) hidden - key else hidden + key; put("hidden", hidden) }

    fun reset(pluginId: String?) {
        if (pluginId == null) { plugins = emptyList(); put("plugins", emptyList()); return }
        rowOrders[pluginId] = emptyList(); put("rows:$pluginId", emptyList())
    }
}

/** The active profile's Continue watching cards from plugins. */
@Composable
internal fun rememberPluginCards(repository: app.harbor.android.data.Repository): List<app.harbor.android.data.CwItem> {
    val history = app.harbor.android.data.plugins.PluginHistory
    val profile by repository.activeProfile.collectAsState()
    val all by history.state.collectAsState()
    val plugins by app.harbor.android.data.plugins.Plugins.state.collectAsState()
    val mine = all[profile?.id ?: app.harbor.android.data.MAIN_PROFILE].orEmpty()
    return remember(mine, plugins, profile) { history.cards(mine, plugins) }
}

/** The X on a Continue watching card, whichever list it comes from. */
internal fun dismissCard(repository: app.harbor.android.data.Repository, item: app.harbor.android.data.CwItem) {
    val history = app.harbor.android.data.plugins.PluginHistory
    if (history.isPlugin(item)) history.remove(repository.activeProfile.value?.id ?: app.harbor.android.data.MAIN_PROFILE, item.meta.id.removePrefix(history.PREFIX))
    else repository.dismissContinueWatching(item)
}

/** Where View all reads its pages from: a row's later pages, or one provider's search answers. */
internal class GridSource(val title: String, val first: List<PluginBrowse.Item>, val fetch: suspend (Int) -> List<PluginBrowse.Item>)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PluginsScreen(repository: app.harbor.android.data.Repository, onResume: (app.harbor.android.data.CwItem) -> Unit, onBack: (() -> Unit)?, onOpen: (PluginBrowse.Item) -> Unit, onSettings: () -> Unit, topInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by app.harbor.android.data.plugins.Plugins.state.collectAsState()
    val byPlugin by PluginBrowse.byPlugin.collectAsState()
    val loadingIds by PluginBrowse.loadingIds.collectAsState()
    val arrangement = remember { PluginArrangement(context.getSharedPreferences("plugins-page", android.content.Context.MODE_PRIVATE)) }
    val installed = arrangement.sortPlugins(state.installed.filter { it.runs && it.format == app.harbor.android.data.plugins.FORMAT_ANDROID }) { it.id }
    // The plugin you were last on, or the first: only that one is asked for its rows.
    val current = installed.firstOrNull { it.id == arrangement.selected } ?: installed.firstOrNull()
    LaunchedEffect(current?.id) { current?.let { PluginBrowse.loadPlugin(context, it.id) } }
    // Without a connection a plugin has no rows, and that empty answer was kept once it came back.
    val offline = rememberOffline()
    var wasOffline by remember { mutableStateOf(false) }
    LaunchedEffect(offline) {
        if (offline) wasOffline = true
        else if (wasOffline) {
            wasOffline = false
            current?.takeIf { byPlugin[it.id].isNullOrEmpty() }?.let { PluginBrowse.loadPlugin(context, it.id, force = true) }
        }
    }
    val loading = current?.id in loadingIds
    val rows = current?.let { arrangement.sortRows(it.id, byPlugin[it.id].orEmpty()).withoutRepeats() }.orEmpty()
    val shownRows = rows.filterNot { it.pluginId + "|" + it.key in arrangement.hidden }

    var query by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    var askRun by remember { mutableStateOf(0) }
    var results by remember { mutableStateOf<List<PluginBrowse.SearchGroup>?>(null) }
    LaunchedEffect(asked, askRun) {
        results = null
        if (asked.isBlank()) return@LaunchedEffect
        results = PluginBrowse.search(context, asked) { partial -> results = partial }
    }
    val watching = rememberPluginCards(repository)
    var grid by remember { mutableStateOf<GridSource?>(null) }
    var arranging by remember { mutableStateOf(false) }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val side = if (wide) 24.dp else 16.dp

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // A phone's Search and picture float where the plugins stay as the page scrolls: those end before them then.
    val beside by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 } }
    LazyColumn(Modifier.fillMaxSize().harborPage().statusBarsPadding(), state = list, contentPadding = PaddingValues(top = topInset, bottom = 32.dp + LocalBarInset.current)) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onBack != null) app.harbor.android.ui.manga.HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Text("Plugins", color = HarborColors.Ink, fontSize = if (wide) 32.sp else 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp, modifier = Modifier.weight(1f))
                if (installed.isNotEmpty()) {
                    app.harbor.android.ui.manga.HeaderIcon(Icons.AutoMirrored.Rounded.Sort, "Arrange") { arranging = true }
                    app.harbor.android.ui.manga.RefreshIcon(loading) { current?.let { c -> scope.launch { PluginBrowse.loadPlugin(context, c.id, force = true) } } }
                }
                app.harbor.android.ui.manga.HeaderIcon(Icons.Rounded.Settings, "Plugin settings", onSettings)
            }
        }
        if (installed.isEmpty()) {
            item(key = "empty") {
                PluginsEmpty("No plugins yet", "Add a store, then install the providers you want.", "Add plugins", onSettings)
            }
            return@LazyColumn
        }
        if (!state.prefs.enabled) {
            item(key = "paused") { Note("Plugins are paused. Turn on Use plugins in Settings → Plugins to run them.", side) }
            return@LazyColumn
        }
        item(key = "search") {
            PluginSearchBox(query, { query = it }, Modifier.padding(start = side, end = side, bottom = 6.dp),
                onSubmit = { asked = query.trim(); askRun++ }, onClear = { query = ""; asked = "" })
        }
        // From every plugin, so above the switcher that picks one.
        if (asked.isBlank() && watching.isNotEmpty()) item(key = "watching") {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp)) {
                ContinueWatchingRow(watching, onResume, { dismissCard(repository, it) }, side = side, onPluginPage = { card ->
                    PluginBrowse.item(card.meta.id.removePrefix("plugin:"))?.let(onOpen)
                })
            }
        }
        // Kept in view as the page scrolls: the plugin whose rows these are, and the way to the others.
        stickyHeader(key = "tabs") {
            if (current != null) PluginSwitcher(
                installed, current, arrangement.recent, loadingIds, showing = asked.isBlank(),
                Modifier.harborPage().padding(start = side, end = if (beside && topInset > 0.dp) 112.dp else side, top = 8.dp, bottom = 8.dp),
            ) { arrangement.pick(it); asked = ""; query = "" }
        }
        if (asked.isBlank() && shownRows.isNotEmpty()) item(key = "hero:${current?.id}") {
            PluginHero(shownRows, Modifier.padding(start = side, end = side, top = 6.dp, bottom = 10.dp), wide, onOpen)
        }
        if (asked.isNotBlank()) {
            val found = results
            when {
                found == null -> item(key = "searching") { ShelfSkeleton(side, "Results for $asked") }
                found.isEmpty() -> item(key = "nothing") { Note("No plugin has anything for that title.", side) }
                else -> found.forEach { group ->
                    item(key = "sg:${group.pluginId}") { GroupHeader(group.pluginIcon, group.pluginName, "${group.providers.sumOf { it.second.size }} results", side) }
                    group.providers.forEach { (api, list) ->
                        item(key = "sp:${group.pluginId}:$api") {
                            Shelf(api, "${list.size} results", list, side, onOpen) {
                                grid = GridSource("${group.pluginName} · $api", list) { page -> PluginBrowse.searchPage(context, group.pluginId, api, asked, page) }
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }
        when {
            rows.isEmpty() && loading -> item(key = "skeleton") { ShelfSkeleton(side, null) }
            rows.isEmpty() && offline -> item(key = "offline") { EmptyState(OFFLINE_TITLE, OFFLINE_TEXT) }
            rows.isEmpty() -> item(key = "none") { Note(app.harbor.android.i18n.I18n.tr("{name} didn't return any rows. Its site may be down: try Refresh.").replace("{name}", current?.name.orEmpty()), side) }
            shownRows.isEmpty() -> item(key = "hidden") { Note("Every row is hidden. Use Arrange to bring one back.", side) }
        }
        // One provider's name under every row says nothing; several are told apart by it.
        val several = shownRows.distinctBy { it.apiName }.size > 1
        items(shownRows, key = { "r:${it.pluginId}:${it.key}" }) { row ->
            Shelf(row.title, row.apiName.takeIf { several }, row.items, side, onOpen) {
                grid = GridSource(row.title, row.items) { page -> PluginBrowse.page(context, row, page) }
            }
        }
    }
    grid?.let { g -> PluginGrid(g, onOpen = { grid = null; onOpen(it) }, onClose = { grid = null }) }
    if (arranging && current != null) PluginArrangeSheet(
        arrangement, installed.map { it.id to it.name }, current.id, current.name, rows,
        onClose = { arranging = false },
    )
}

@Composable
internal fun PluginIcon(url: String?, name: String, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).glass(RoundedCornerShape(size * 0.26f), HarborColors.Raised), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = HarborColors.InkSubtle, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold)
        if (url != null) AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun GroupHeader(icon: String?, name: String, count: String, side: androidx.compose.ui.unit.Dp) {
    Row(Modifier.padding(start = side, end = side, top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PluginIcon(icon, name, 26.dp)
        Text(name, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(count, color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

@Composable
private fun Note(text: String, side: androidx.compose.ui.unit.Dp) {
    Text(
        text, color = HarborColors.InkMuted, fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = side, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 40.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** One row: its title, a line under it, View all, and its posters. */
@Composable
internal fun Shelf(title: String, kicker: String?, items: List<PluginBrowse.Item>, side: androidx.compose.ui.unit.Dp, onOpen: (PluginBrowse.Item) -> Unit, onAll: () -> Unit) {
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                kicker?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1) }
            }
            Row(Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onAll).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("View all", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.key }) { item ->
                PluginPoster(item, Modifier.width(124.dp * HarborDisplay.settings.posterScale), inRow = true) { onOpen(item) }
            }
        }
    }
}

@Composable
internal fun ShelfSkeleton(side: androidx.compose.ui.unit.Dp, title: String?) {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(0.25f, 0.5f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(800), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
    Column(Modifier.padding(horizontal = side, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        title?.let { Text(it, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
        repeat(if (title == null) 3 else 1) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (title == null) Box(Modifier.width(130.dp).height(16.dp).graphicsLayer { this.alpha = if (HarborGlass.on) alpha * 2f else 1f }.glass(RoundedCornerShape(50), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = alpha)))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(7) { Box(Modifier.width(124.dp).aspectRatio(2f / 3f).graphicsLayer { this.alpha = if (HarborGlass.on) alpha * 2f else 1f }.glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = alpha))) }
                }
            }
        }
    }
}

@Composable
internal fun PluginSearchBox(query: String, onChange: (String) -> Unit, modifier: Modifier, onSubmit: () -> Unit, onClear: () -> Unit, hint: String = "Search the plugins for a title") {
    Row(
        modifier.fillMaxWidth().height(48.dp).glass(RoundedCornerShape(14.dp), HarborColors.Surface, HarborColors.EdgeSoft).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(hint, color = HarborColors.InkSubtle, fontSize = 14.sp, maxLines = 1)
            androidx.compose.foundation.text.BasicTextField(
                query, onChange, singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(HarborColors.Accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp)) }
    }
}

/**
 * PC's plugin hero (plugin-hero.tsx): a few items from the plugin's rows, taken at random, each
 * opened for its artwork and story; the ones with a backdrop of their own lead.
 */
@Composable
private fun PluginHero(rows: List<PluginBrowse.Row>, modifier: Modifier, wide: Boolean, onOpen: (PluginBrowse.Item) -> Unit) {
    val context = LocalContext.current
    val key = rows.take(6).joinToString("|") { it.key }
    var slides by remember(rows.firstOrNull()?.pluginId) { mutableStateOf<List<PluginBrowse.Title>>(emptyList()) }
    var settled by remember(rows.firstOrNull()?.pluginId) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (slides.isNotEmpty()) return@LaunchedEffect
        val pool = rows.take(6).flatMap { r -> r.items.filter { it.poster != null }.shuffled().take(2) }.distinctBy { it.url }.shuffled().take(4)
        val loaded = kotlinx.coroutines.coroutineScope {
            pool.map { item -> async { PluginBrowse.title(context, item).getOrNull() } }.awaitAll().filterNotNull()
        }
        val withArt = loaded.filter { it.background != null }
        slides = if (withArt.size > 1) withArt else loaded
        settled = true
    }
    val height = if (wide) 380.dp else 300.dp
    if (slides.isEmpty()) {
        // Nothing came back: no hero, rather than an empty frame that never fills.
        if (settled) return
        Box(modifier.fillMaxWidth().height(height).glass(RoundedCornerShape(20.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.25f), HarborColors.EdgeSoft), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
        }
        return
    }
    val pager = androidx.compose.foundation.pager.rememberPagerState { slides.size }
    LaunchedEffect(pager, slides.size) {
        while (slides.size > 1) {
            kotlinx.coroutines.delay(8_000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % slides.size)
        }
    }
    Box(modifier.fillMaxWidth().height(height).glass(RoundedCornerShape(20.dp), HarborColors.Elevated)) {
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val t = slides[page]
            Box(Modifier.fillMaxSize().clickable { onOpen(t.item) }) {
                PluginImage(t.background ?: t.poster, t.item.posterHeaders, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0x33000000), 1f to Color(0xEE0B0C0E))))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xAA0B0C0E), 0.6f to Color.Transparent)))
                // On a tablet its poster stands beside the story, when the picture behind is another one.
                if (wide && t.background != null) (t.poster ?: t.item.poster)?.takeIf { it != t.background }?.let { art ->
                    PluginImage(art, t.item.posterHeaders, Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 48.dp).width(170.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(HarborDisplay.settings.posterRadius.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(HarborDisplay.settings.posterRadius.dp)))
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (wide) 0.6f else 1f).padding(if (wide) 28.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t.name, color = Color.White, fontSize = if (wide) 32.sp else 24.sp, fontWeight = FontWeight.Bold, lineHeight = if (wide) 36.sp else 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    // Which plugin it comes from is the lit one above; here only what the title is.
                    val line = listOfNotNull(t.year?.toString(), t.item.quality).plus(t.tags.take(3)).joinToString("  ·  ")
                    if (line.isNotBlank()) Text(line, color = Color(0xCCFFFFFF), fontSize = 13.sp, maxLines = 1)
                    t.plot?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (wide) 3 else 2, overflow = TextOverflow.Ellipsis) }
                    Row(
                        Modifier.padding(top = 4.dp).solid(RoundedCornerShape(50), if (HarborGlass.on) HarborColors.Solid else Color.White).clickable { onOpen(t.item) }.padding(horizontal = 22.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = if (HarborGlass.on) HarborColors.OnSolid else Color.Black, modifier = Modifier.size(20.dp))
                        Text(if (t.movieData != null) "Play" else "Episodes", color = if (HarborGlass.on) HarborColors.OnSolid else Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (slides.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(slides.size) { i ->
                Box(Modifier.height(6.dp).width(if (i == pager.currentPage) 22.dp else 6.dp).clip(RoundedCornerShape(50)).background(if (i == pager.currentPage) HarborColors.Accent else Color(0x66FFFFFF)))
            }
        }
    }
}

/** View all: the row's posters in a grid, reading more pages as you near the end. */
@Composable
internal fun PluginGrid(source: GridSource, onOpen: (PluginBrowse.Item) -> Unit, onClose: () -> Unit) {
    var items by remember(source) { mutableStateOf(source.first) }
    var page by remember(source) { mutableStateOf(1) }
    var busy by remember(source) { mutableStateOf(false) }
    var done by remember(source) { mutableStateOf(false) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val nearEnd by remember { androidx.compose.runtime.derivedStateOf { (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= gridState.layoutInfo.totalItemsCount - 8 } }
    // One loop per grid: a page that still leaves you near the end asks for the next at once, and
    // scrolling while a page loads doesn't cancel it (which used to end the grid early).
    LaunchedEffect(source) {
        while (!done) {
            androidx.compose.runtime.snapshotFlow { nearEnd }.first { it }
            busy = true
            val next = try { source.fetch(page + 1) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            // Unique within the page too: a repeated title would be a duplicate key in the grid.
            val fresh = next.distinctBy { it.key }.filter { n -> items.none { it.key == n.key } }
            if (fresh.isEmpty()) done = true else { items = items + fresh; page++ }
            busy = false
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        app.harbor.android.ui.FillDialogWindow()
        Column(Modifier.fillMaxSize().harborPage().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                Text(source.title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (busy) CircularProgressIndicator(Modifier.padding(end = 14.dp).size(18.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
            }
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                androidx.compose.foundation.lazy.grid.GridCells.Adaptive(112.dp * HarborDisplay.settings.posterScale), state = gridState,
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(items.size, key = { items[it].key }) { i -> PluginPoster(items[i], Modifier.fillMaxWidth()) { onOpen(items[i]) } }
            }
        }
    }
}

/** PC's Arrange (plugin-arrange.tsx): the order of your plugins, and this plugin's rows to move or hide. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun PluginArrangeSheet(
    arrangement: PluginArrangement,
    plugins: List<Pair<String, String>>,
    pluginId: String,
    pluginName: String,
    rows: List<PluginBrowse.Row>,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Elevated) {
        LazyColumn(Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Plugins", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("Reset", color = HarborColors.InkSubtle, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { arrangement.reset(null) }.padding(8.dp))
                }
            }
            val ids = plugins.map { it.first }
            items(plugins, key = { "p:" + it.first }) { (id, name) ->
                ArrangeRow(name, null, ids.indexOf(id), ids.size, { arrangement.movePlugin(ids, id, -1) }, { arrangement.movePlugin(ids, id, 1) }, null)
            }
            item {
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rows in $pluginName", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("Reset", color = HarborColors.InkSubtle, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { arrangement.reset(pluginId) }.padding(8.dp))
                }
            }
            if (rows.isEmpty()) item { Text("Its rows haven't loaded yet.", color = HarborColors.InkMuted, fontSize = 14.sp) }
            val keys = rows.map { it.key }
            items(rows, key = { "r:" + it.key }) { row ->
                val hiddenKey = pluginId + "|" + row.key
                ArrangeRow(row.title, row.apiName, keys.indexOf(row.key), keys.size,
                    { arrangement.moveRow(pluginId, keys, row.key, -1) }, { arrangement.moveRow(pluginId, keys, row.key, 1) },
                    (hiddenKey !in arrangement.hidden) to { arrangement.toggle(hiddenKey) })
            }
        }
    }
}

@Composable
private fun ArrangeRow(title: String, kicker: String?, index: Int, count: Int, up: () -> Unit, down: () -> Unit, shown: Pair<Boolean, () -> Unit>?) {
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(10.dp), HarborColors.Surface).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (shown?.first == false) HarborColors.InkSubtle else HarborColors.Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            kicker?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1) }
        }
        shown?.let { (on, toggle) ->
            IconButton(onClick = toggle) { Icon(if (on) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, if (on) "Hide" else "Show", tint = if (on) HarborColors.Ink else HarborColors.InkSubtle) }
        }
        IconButton(onClick = up, enabled = index > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up", tint = if (index > 0) HarborColors.Ink else HarborColors.EdgeSoft) }
        IconButton(onClick = down, enabled = index < count - 1) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down", tint = if (index < count - 1) HarborColors.Ink else HarborColors.EdgeSoft) }
    }
}

@Composable
private fun PluginPoster(item: PluginBrowse.Item, modifier: Modifier, inRow: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(RoundedCornerShape(HarborDisplay.settings.posterRadius.dp), HarborColors.Elevated)) {
            PluginImage(item.poster, item.posterHeaders, Modifier.fillMaxSize())
            // What the provider says of the file, as PC's listing badges (each behind its setting).
            val prefs = app.harbor.android.data.plugins.Plugins.prefs
            val badges = listOfNotNull(item.quality?.takeIf { prefs.posterQuality }, item.language?.takeIf { prefs.posterLanguages })
            if (badges.isNotEmpty()) Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                badges.forEach {
                    Text(it, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
        NameText(item.name, color = HarborColors.InkMuted, fontSize = 13.sp, minLines = if (inRow) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Plugin artwork often needs the site's own headers (a Referer) to load. */
@Composable
internal fun PluginImage(url: String?, headers: Map<String, String>, modifier: Modifier) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current
    val request = remember(url, headers) {
        ImageRequest.Builder(context).data(url).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.crossfade(true).build()
    }
    AsyncImage(request, null, contentScale = ContentScale.Crop, modifier = modifier)
}

/** A plugin title's page (extension/detail.ts): artwork, story, then Play or its episodes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PluginTitleScreen(key: String, onBack: () -> Unit, onLinks: (label: String, data: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val item = remember(key) { PluginBrowse.item(key) }
    var title by remember(key) { mutableStateOf<PluginBrowse.Title?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var season by rememberSaveable(key) { mutableStateOf<Int?>(null) }
    LaunchedEffect(key) {
        val it = item ?: run { error = "This title is no longer available"; return@LaunchedEffect }
        PluginBrowse.title(context, it).onSuccess { t -> title = t; season = t.episodes.mapNotNull { e -> e.season }.minOrNull() }.onFailure { e -> error = e.message ?: "Couldn't open it" }
    }
    // Harbor PC: a plugin's film or episode opens the same sources page as everything else.
    fun play(label: String, data: String) {
        if (item == null) return
        onLinks(label, data)
    }
    LazyColumn(Modifier.fillMaxSize().harborPage(), contentPadding = PaddingValues(bottom = 40.dp + LocalRadioRoom.current)) {
        item(key = "hero") {
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                PluginImage(title?.background ?: title?.poster ?: item?.poster, item?.posterHeaders.orEmpty(), Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Canvas))))
                IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(8.dp).glass(RoundedCornerShape(50), Color(0x99000000))) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }
            }
        }
        item(key = "info") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title?.name ?: item?.name.orEmpty(), color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
                val line = listOfNotNull(title?.year?.toString(), item?.apiName).plus(title?.tags.orEmpty().take(3)).joinToString("  ·  ")
                if (line.isNotBlank()) Text(line, color = HarborColors.InkMuted, fontSize = 14.sp)
                error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 14.sp) }
                if (title == null && error == null) CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                title?.movieData?.let { data ->
                    Row(
                        Modifier.solid(RoundedCornerShape(50), HarborColors.Solid).clickable { play(title?.name.orEmpty(), data) }.padding(horizontal = 26.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.OnSolid)
                        Text("Play", color = HarborColors.OnSolid, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                title?.plot?.takeIf { it.isNotBlank() }?.let { Text(it, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 22.sp) }
            }
        }
        val episodes = title?.episodes.orEmpty()
        if (episodes.isNotEmpty()) {
            val seasons = episodes.mapNotNull { it.season }.distinct().sorted()
            item(key = "eps-head") {
                Column(Modifier.padding(top = 18.dp)) {
                    Text("Episodes", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
                    if (seasons.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { s ->
                            val on = s == season
                            Text(
                                "Season $s", color = if (on) HarborColors.OnSolid else HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.then(
                                    if (on) Modifier.solid(RoundedCornerShape(50), HarborColors.Solid)
                                    else Modifier.glass(RoundedCornerShape(50), HarborColors.Elevated),
                                ).clickable { season = s }.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            val shown = if (seasons.size > 1) episodes.filter { it.season == season } else episodes
            items(shown, key = { it.data }) { e ->
                val label = listOfNotNull(e.season?.let { "S$it" }, e.episode?.let { "E$it" }).joinToString("") .ifBlank { null }
                Row(
                    Modifier.fillMaxWidth().clickable { play(listOfNotNull(title?.name, label ?: e.name).joinToString(" · "), e.data) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.width(120.dp).aspectRatio(16f / 9f).glass(RoundedCornerShape(8.dp), HarborColors.Elevated), contentAlignment = Alignment.Center) {
                        if (e.poster != null) PluginImage(e.poster, item?.posterHeaders.orEmpty(), Modifier.fillMaxSize())
                        else Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.InkSubtle)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        label?.let { Text(it, color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        Text(e.name ?: "Episode ${e.episode ?: ""}", color = HarborColors.Ink, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        e.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}
