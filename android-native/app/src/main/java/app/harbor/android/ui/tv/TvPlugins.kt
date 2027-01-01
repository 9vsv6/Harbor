package app.harbor.android.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import app.harbor.android.data.Meta
import app.harbor.android.data.plugins.FORMAT_ANDROID
import app.harbor.android.data.plugins.PluginBrowse
import app.harbor.android.data.plugins.PluginBrowse.withoutRepeats
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.GridSource
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.PluginArrangeSheet
import app.harbor.android.ui.PluginArrangement
import app.harbor.android.ui.PluginImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// The Plugins page for a television. PC's Big Picture has none, so it's drawn as its Discover is: the
// plugins and their tools as the first band, then each of the plugin's rows.

/** What the page showed last, for coming back to it from a title. */
private object TvPluginsMemory {
    var asked: String? = null
    var found: List<PluginBrowse.SearchGroup>? = null
    var grid: GridSource? = null
    var gridItems: List<PluginBrowse.Item> = emptyList()
    var gridPage = 1
}

private class Tool(val label: String, val icon: ImageVector, val run: () -> Unit)

@Composable
fun TvPlugins(repository: app.harbor.android.data.Repository, onOpen: (PluginBrowse.Item) -> Unit, onResume: (app.harbor.android.data.CwItem) -> Unit, onSettings: () -> Unit) = withUnit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Plugins.state.collectAsState()
    val byPlugin by PluginBrowse.byPlugin.collectAsState()
    val loadingIds by PluginBrowse.loadingIds.collectAsState()
    val arrangement = remember { PluginArrangement(context.getSharedPreferences("plugins-page", android.content.Context.MODE_PRIVATE)) }
    val installed = arrangement.sortPlugins(state.installed.filter { it.enabled && it.format == FORMAT_ANDROID }) { it.id }
    val current = installed.firstOrNull { it.id == arrangement.selected } ?: installed.firstOrNull()
    LaunchedEffect(current?.id) { current?.let { PluginBrowse.loadPlugin(context, it.id) } }
    // Without a connection a plugin has no rows, and that empty answer was kept once it came back.
    val offline = app.harbor.android.ui.rememberOffline()
    var wasOffline by remember { mutableStateOf(false) }
    LaunchedEffect(offline) {
        if (offline) wasOffline = true
        else if (wasOffline) {
            wasOffline = false
            current?.takeIf { byPlugin[it.id].isNullOrEmpty() }?.let { PluginBrowse.loadPlugin(context, it.id, force = true) }
        }
    }

    if (current == null || !state.prefs.enabled) {
        PluginsEmpty(paused = current != null, onSettings)
        return@withUnit
    }

    val watching = app.harbor.android.ui.rememberPluginCards(repository)
    val loading = current.id in loadingIds
    val rows = arrangement.sortRows(current.id, byPlugin[current.id].orEmpty()).withoutRepeats()
    val shownRows = rows.filterNot { it.pluginId + "|" + it.key in arrangement.hidden }

    var asked by rememberSaveable { mutableStateOf("") }
    var run by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var typing by rememberSaveable { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(TvPluginsMemory.found.takeIf { TvPluginsMemory.asked == "$asked|$run" }) }
    LaunchedEffect(asked, run) {
        if (asked.isBlank()) { found = null; return@LaunchedEffect }
        val ask = "$asked|$run"
        if (TvPluginsMemory.asked == ask) { found = TvPluginsMemory.found; return@LaunchedEffect }
        found = null
        searching = true
        found = PluginBrowse.search(context, asked) { partial -> found = partial }
        searching = false
        TvPluginsMemory.asked = ask
        TvPluginsMemory.found = found
    }
    var grid by remember { mutableStateOf(TvPluginsMemory.grid) }
    var arranging by remember { mutableStateOf(false) }
    fun openGrid(source: GridSource) {
        TvPluginsMemory.grid = source
        TvPluginsMemory.gridItems = source.first.distinctBy { it.key }
        TvPluginsMemory.gridPage = 1
        grid = source
    }
    fun clearSearch() { asked = ""; query = "" }

    // The rows keep their place while View all or the keyboard is over them.
    val pages = rememberSaveableStateHolder()
    val source = grid
    when {
        source != null -> pages.SaveableStateProvider("grid") { PluginGridPage(source, current.name, onOpen) }
        typing -> PluginTyping(query, { query = it }, onDone = {
            typing = false
            asked = query.trim()
            run++
        })
        else -> pages.SaveableStateProvider("rows") {
            val tools = buildList {
                if (asked.isNotBlank()) add(Tool("Clear search", Icons.Rounded.Close, ::clearSearch))
                add(Tool("Search", Icons.Rounded.Search) { typing = true })
                add(Tool("Arrange", Icons.AutoMirrored.Rounded.Sort) { arranging = true })
                add(Tool("Refresh", Icons.Rounded.Refresh) { if (!loading) scope.launch { PluginBrowse.loadPlugin(context, current.id, force = true) } })
                add(Tool("Manage", Icons.Rounded.Settings, onSettings))
            }
            val groups = found.orEmpty()
            val about = when {
                asked.isNotBlank() && searching && groups.isEmpty() -> "Asking your plugins..."
                asked.isNotBlank() -> "${groups.sumOf { g -> g.providers.sumOf { it.second.size } }} results from ${groups.size} ${if (groups.size == 1) "plugin" else "plugins"}"
                loading && shownRows.isEmpty() -> "Loading its rows..."
                else -> "${shownRows.size} rows"
            }
            TvBandPage(buildList {
                add(
                    TvBand(
                        "tools", "Plugins", if (asked.isBlank()) current.name else "Results for “$asked”", about,
                        installed.map { "p:${it.id}" } + tools.map { "t:${it.label}" }, spacing = 6f,
                        start = installed.indexOfFirst { it.id == current.id }.coerceAtLeast(0),
                    ) { i, focus, onFocused ->
                        Box(Modifier.onFocusChanged { if (it.hasFocus) onFocused() }) {
                            val plugin = installed.getOrNull(i)
                            if (plugin != null) TvPill(plugin.name, asked.isBlank() && plugin.id == current.id, focus = focus) { arrangement.pick(plugin.id); clearSearch() }
                            else tools.getOrNull(i - installed.size)?.let { TvPill(it.label, false, icon = it.icon, focus = focus, onClick = it.run) }
                        }
                    },
                )
                if (asked.isNotBlank()) {
                    groups.forEach { group ->
                        group.providers.forEach { (api, list) ->
                            add(pluginBand("s:${group.pluginId}:$api", group.pluginName, api, "${list.size} results", list, onOpen) {
                                openGrid(GridSource(api, list) { page -> PluginBrowse.searchPage(context, group.pluginId, api, asked, page) })
                            })
                        }
                    }
                    if (groups.isEmpty()) add(noteBand(if (searching || found == null) null else "No plugin has anything for that title."))
                } else {
            
                    if (watching.isNotEmpty()) add(TvBand(
                        "watching", "Plugins", "Continue watching", null, watching.map { it.meta.id }, spacing = 23f,
                    ) { i, focus, onFocused -> watching.getOrNull(i)?.let { card -> CwTile(card, focus, onFocused) { onResume(card) } } })
                    shownRows.forEach { row ->
                        add(pluginBand("r:${row.pluginId}:${row.key}", current.name, row.title, row.apiName.takeIf { it != current.name }, row.items, onOpen) {
                            openGrid(GridSource(row.title, row.items) { page -> PluginBrowse.page(context, row, page) })
                        })
                    }
                    if (shownRows.isEmpty()) add(
                        noteBand(
                            when {
                                loading -> null
                                rows.isEmpty() && offline -> app.harbor.android.i18n.I18n.tr(app.harbor.android.ui.OFFLINE_TITLE) + ". " + app.harbor.android.i18n.I18n.tr(app.harbor.android.ui.OFFLINE_TEXT)
                                rows.isEmpty() -> app.harbor.android.i18n.I18n.tr("{name} didn't return any rows. Its site may be down: try Refresh.").replace("{name}", current.name)
                                else -> "Every row is hidden. Use Arrange to bring one back."
                            },
                        ),
                    )
                }
            })
        }
    }
    BackHandler(enabled = grid != null || typing || asked.isNotBlank()) {
        when {
            grid != null -> {
                grid = null
                TvPluginsMemory.grid = null
                pages.removeState("grid")
            }
            typing -> typing = false
            else -> clearSearch()
        }
    }
    if (arranging) PluginArrangeSheet(arrangement, installed.map { it.id to it.name }, current.id, current.name, rows, onClose = { arranging = false })
}

@Composable
private fun PluginsEmpty(paused: Boolean, onSettings: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        TvWash(null)
        Column(Modifier.padding(top = tvPageTop())) {
            TvHeading(
                "Plugins", if (paused) "Plugins are paused" else "No plugins yet",
                if (paused) "Turn on Use plugins to run them." else "Add a repository, then install the providers you want. What they offer shows here, a row at a time.",
            )
            Box(Modifier.padding(start = TvInsets.Gutter, top = u(14f))) { TvPill("Manage plugins", true, icon = Icons.Rounded.Extension, focus = focus, onClick = onSettings) }
        }
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** A line in place of the rows; none at all is still loading. */
private fun noteBand(text: String?) = TvBand("note", "Plugins", "", null, listOf("note")) { _, _, _ ->
    Box(Modifier.padding(top = u(40f))) {
        if (text != null) Text(text, color = HarborColors.InkMuted, fontSize = s(11f))
        else CircularProgressIndicator(Modifier.size(u(20f)), color = HarborColors.Ink, strokeWidth = u(2f))
    }
}

private fun pluginBand(key: String, plugin: String, title: String, blurb: String?, items: List<PluginBrowse.Item>, onOpen: (PluginBrowse.Item) -> Unit, onAll: () -> Unit): TvBand {
    val shown = items.distinctBy { it.key }
    return TvBand(key, plugin, title, blurb ?: "${shown.size} titles", shown.map { it.key } + "lead", spacing = 21f) { i, focus, onFocused ->
        val item = shown.getOrNull(i)
        if (item == null) TvLeadTile("View all", title, u(121f), 2f / 3f, focus, null, onFocused, onAll)
        else PluginTile(item, u(121f), focus, onFocused) { onOpen(item) }
    }
}

/** A plugin's poster as Big Picture draws one: the name over a fade while it holds the ring. */
@Composable
private fun PluginTile(item: PluginBrowse.Item, width: Dp, focus: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    TvTileBox(width, 2f / 3f, u(5f), focus, onFocused, onClick) { ring ->
        val focused by ring
        PluginImage(item.poster, item.posterHeaders, Modifier.fillMaxSize())
        val prefs = Plugins.prefs
        val badges = listOfNotNull(item.quality?.takeIf { prefs.posterQuality }, item.language?.takeIf { prefs.posterLanguages })
        if (badges.isNotEmpty()) Row(Modifier.align(Alignment.TopStart).padding(u(5f)), horizontalArrangement = Arrangement.spacedBy(u(3f))) {
            badges.forEach {
                Text(
                    it, color = Color.White, fontSize = s(7f), fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(u(3f))).background(Color(0xCC000000)).padding(horizontal = u(4f), vertical = u(1.5f)),
                )
            }
        }
        if (focused || item.poster.isNullOrBlank()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Void)))
            Text(
                item.name, color = HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = u(6f), vertical = u(5f)),
            )
        }
    }
}

/** View all: the row's posters in a grid, reading more pages as you near the end. */
@Composable
private fun PluginGridPage(source: GridSource, plugin: String, onOpen: (PluginBrowse.Item) -> Unit) {
    var items by remember(source) { mutableStateOf(TvPluginsMemory.gridItems) }
    var busy by remember(source) { mutableStateOf(false) }
    val state = rememberLazyGridState()
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 12 } }
    LaunchedEffect(source) {
        while (true) {
            snapshotFlow { nearEnd }.first { it }
            busy = true
            val page = TvPluginsMemory.gridPage + 1
            val next = try { source.fetch(page) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            busy = false
            val known = items.mapTo(HashSet()) { it.key }
            val fresh = next.filter { known.add(it.key) }
            if (fresh.isEmpty()) break
            items = items + fresh
            TvPluginsMemory.gridItems = items
            TvPluginsMemory.gridPage = page
        }
    }
    TvGridPage(plugin, source.title, if (busy) "Loading more..." else "${items.size} titles", items.map { it.key }, state, empty = {}) { i, width, focus, onFocused ->
        PluginTile(items[i], width, focus, onFocused) { onOpen(items[i]) }
    }
}

@Composable
private fun PluginTyping(query: String, onQuery: (String) -> Unit, onDone: () -> Unit) {
    val field = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        TvWash(null)
        Column(Modifier.padding(top = tvPageTop(), start = TvInsets.Gutter, end = TvInsets.Gutter)) {
            SearchField(query, true, field, "Search the plugins for a title") {}
            Text("Type a title, then press Search.", color = HarborColors.InkSubtle, fontSize = s(9f), modifier = Modifier.padding(top = u(8f)))
        }
        val type = rememberTyped(query, onQuery)
        TvKeyboard(
            Modifier.align(Alignment.BottomCenter).padding(start = TvInsets.Gutter, end = TvInsets.Gutter, bottom = u(34f)),
            onKey = { key -> type { it + key } }, onBackspace = { type { it.dropLast(1) } }, onClear = { type { "" } }, onDone = onDone,
        )
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Type", "Back" to "Back"))
    }
}

// ---------------- A plugin's title ----------------

/** A plugin title's page: its artwork behind its name and story, then Play, or its seasons and episodes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvPluginTitle(key: String, onLinks: (label: String, data: String) -> Unit) = withUnit {
    val context = LocalContext.current
    val item = remember(key) { PluginBrowse.item(key) }
    var title by remember(key) { mutableStateOf<PluginBrowse.Title?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var season by rememberSaveable(key) { mutableStateOf<Int?>(null) }
    var last by rememberSaveable(key) { mutableIntStateOf(0) }
    LaunchedEffect(key) {
        if (item == null) { error = "This title is no longer available"; return@LaunchedEffect }
        PluginBrowse.title(context, item).onSuccess { t ->
            val seasons = t.episodes.mapNotNull { e -> e.season }
            if (season !in seasons) season = seasons.minOrNull()
            title = t
        }.onFailure { e -> error = e.message ?: "Couldn't open it" }
    }
    val shown = title
    val name = shown?.name ?: item?.name.orEmpty()
    // Kept between focus moves: each episode the ring lands on used to sort and filter them all again.
    val seasons = remember(shown) { shown?.episodes.orEmpty().mapNotNull { it.season }.distinct().sorted() }
    val episodes = remember(shown, seasons, season) { shown?.episodes.orEmpty().let { all -> if (seasons.size > 1) all.filter { it.season == season } else all } }
    val art = remember(shown) { Meta(id = "plugin:$key", type = "movie", name = name, background = shown?.background ?: shown?.poster ?: item?.poster) }
    val first = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        TvAmbient(art, headers = item?.posterHeaders.orEmpty())
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.height(u(if (episodes.isEmpty()) 330f else 262f)).padding(horizontal = TvInsets.Gutter),
                verticalArrangement = Arrangement.spacedBy(u(8f), Alignment.Bottom),
            ) {
                NameText(
                    name, color = HarborColors.Ink, fontSize = s(30f), lineHeight = s(34f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontFamily = HarborFonts.display(HarborDisplay.fontPair), modifier = Modifier.widthIn(max = u(480f)),
                )
                val facts = listOfNotNull(shown?.year?.toString(), item?.quality, item?.apiName).plus(shown?.tags.orEmpty().take(3)).joinToString("  ·  ")
                Text(facts, color = HarborColors.InkSubtle, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                shown?.plot?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it, color = HarborColors.InkMuted, fontSize = s(11f), lineHeight = s(16f), maxLines = if (episodes.isEmpty()) 5 else 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = u(440f)),
                    )
                }
                error?.let { Text(it, color = Color(0xFFE5484D), fontSize = s(11f)) }
            }
            Spacer(Modifier.height(u(14f)))
            val movie = shown?.movieData
            when {
                shown == null -> if (error == null) CircularProgressIndicator(Modifier.padding(start = TvInsets.Gutter).size(u(20f)), color = HarborColors.Ink, strokeWidth = u(2f))
                episodes.isEmpty() && movie != null ->
                    Box(Modifier.padding(start = TvInsets.Gutter)) { TvPill("Play", true, icon = Icons.Rounded.PlayArrow, focus = first) { onLinks(name, movie) } }
                episodes.isEmpty() ->
                    Text("This plugin has nothing to play for it.", color = HarborColors.InkMuted, fontSize = s(11f), modifier = Modifier.padding(start = TvInsets.Gutter))
                else -> {
                    if (seasons.size > 1) LazyRow(
                        contentPadding = PaddingValues(horizontal = TvInsets.Gutter), horizontalArrangement = Arrangement.spacedBy(u(5f)), modifier = Modifier.padding(bottom = u(6f)),
                    ) {
                        itemsIndexed(seasons, key = { _, n -> n }) { _, n -> TvPill("Season $n", n == season) { season = n; last = 0 } }
                    }
                    // Starts at the episode you left when you come back from its sources.
                    // Where it starts is read once, inside remember: read as an argument, every focus move built the page again.
                    val row = rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
                        androidx.compose.foundation.lazy.LazyListState(last.coerceAtMost(episodes.lastIndex).coerceAtLeast(0))
                    }
                    LaunchedEffect(season) { if (last == 0) row.scrollToItem(0) }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides remember { startAligned(0f) }) {
                        LazyRow(state = row, contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(6f)), horizontalArrangement = Arrangement.spacedBy(u(12f))) {
                            itemsIndexed(episodes, key = { _, e -> e.data }) { i, e ->
                                EpisodeCell(e, item?.posterHeaders.orEmpty(), if (i == last) first else null, { last = i }) {
                                    onLinks("$name · ${episodeLabel(e).replace(" ", "").ifEmpty { e.name ?: "Episode" }}", e.data)
                                }
                            }
                        }
                    }
                    // Read in its own scope: moving along the episodes changes this line, not the whole page.
                    EpisodeBlurb { episodes.getOrNull(last)?.description }
                }
            }
        }
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Play", "Back" to "Back"))
    }
    LaunchedEffect(shown != null) {
        if (shown == null) return@LaunchedEffect
        for (attempt in 0 until 20) {
            if (runCatching { first.requestFocus() }.isSuccess) break
            delay(16)
        }
    }
}

@Composable
private fun EpisodeBlurb(description: () -> String?) {
    description()?.takeIf { it.isNotBlank() }?.let {
        Text(
            it, color = HarborColors.InkMuted, fontSize = s(9.5f), lineHeight = s(13.5f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = TvInsets.Gutter, top = u(4f)).widthIn(max = u(520f)),
        )
    }
}

private fun episodeLabel(e: PluginBrowse.Episode) = listOfNotNull(e.season?.let { "S$it" }, e.episode?.let { "E$it" }).joinToString(" ")

@Composable
private fun EpisodeCell(e: PluginBrowse.Episode, headers: Map<String, String>, focus: FocusRequester?, onFocused: () -> Unit, onClick: () -> Unit) {
    TvTileBox(u(180f), 16f / 9f, u(5f), focus, onFocused, onClick) { _ ->
        PluginImage(e.poster, headers, Modifier.fillMaxSize())
        if (e.poster == null) Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.InkSubtle, modifier = Modifier.align(Alignment.Center).size(u(26f)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Void.copy(alpha = 0.92f))))
        Column(Modifier.align(Alignment.BottomStart).padding(u(8f))) {
            episodeLabel(e).takeIf { it.isNotEmpty() }?.let { Text(it, color = HarborColors.InkMuted, fontSize = s(8f), fontWeight = FontWeight.Bold) }
            Text(e.name ?: "Episode ${e.episode ?: ""}", color = HarborColors.Ink, fontSize = s(10f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
