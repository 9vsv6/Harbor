package app.harbor.android.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.plugins.CloudstreamHost
import app.harbor.android.data.plugins.FORMAT_ANDROID
import app.harbor.android.data.plugins.InstalledPlugin
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.manga.ExtensionSearchBar
import app.harbor.android.ui.manga.ExtensionStoresScreen
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.GenericExtensionsList
import app.harbor.android.ui.manga.HeaderIcon
import app.harbor.android.ui.manga.MangaChrome
import app.harbor.android.ui.manga.SegmentedTabs
import app.harbor.android.ui.manga.SiteLinkDialog
import app.harbor.android.ui.manga.StoreInfo
import app.harbor.android.ui.manga.normLang
import app.harbor.android.ui.manga.ringClickable
import kotlinx.coroutines.launch

/** A plugin in several languages sits under Multi, as Manga's extensions do. */
private fun oneLang(codes: List<String>) = normLang(codes.singleOrNull())

/**
 * Plugin settings, laid out as Manga's Extensions page: one list of installed
 * and available plugins with search, the repositories on their own Stores page, and how
 * plugins are used on a second tab. Phones and tablets have cards instead (PluginManager.kt), with what's
 * installed and what the stores offer on tabs of their own. In [pane] it is a page beside Settings' sidebar,
 * with that much room at its sides.
 */
@Composable
internal fun PluginExtensionsScreen(onBack: () -> Unit, onOpenPlugins: () -> Unit, pane: androidx.compose.ui.unit.Dp? = null, startOnStores: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Plugins.state.collectAsState()
    val progress by Plugins.progress.collectAsState()
    val barInset = LocalBarInset.current
    // With nothing installed yet, a phone or tablet starts on what there is to install.
    var tab by rememberSaveable { mutableIntStateOf(if (!Perf.isTv && Plugins.state.value.installed.isEmpty()) 1 else 0) }
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var storesOpen by rememberSaveable { mutableStateOf(startOnStores) }
    var busy by remember { mutableStateOf(emptySet<String>()) }
    var checked by remember { mutableStateOf<InstalledPlugin?>(null) }
    // A tablet's floating search bar steps aside: this page has its own buttons in that corner.
    DisposableEffect(Unit) {
        MangaChrome.ownHeader++
        onDispose { MangaChrome.ownHeader-- }
    }

    if (storesOpen) {
        BackHandler { storesOpen = false }
        ExtensionStoresScreen(
            barInset,
            state.repos.map { repo ->
                StoreInfo(
                    repo.url, repo.name, repo.entries.size, repo.entries.any { it.nsfw }, state.installed.count { it.repoUrl == repo.url },
                    note = progress[repo.url] ?: when {
                        repo.error != null -> "Could not reach this repository. Installed plugins keep working."
                        repo.format != FORMAT_ANDROID -> "JavaScript plugins aren't supported on Android yet."
                        else -> null
                    },
                )
            },
            title = "Plugin stores", items = "plugins",
            removeNote = "Its plugins are removed too.",
            onAdd = { link ->
                val before = Plugins.state.value.repos.map { it.url }.toSet()
                val errors = Plugins.addRepos(link)
                val added = Plugins.state.value.repos.filter { it.url !in before }
                if (errors.isNotEmpty()) Result.failure(IllegalStateException(errors.joinToString("\n")))
                else Result.success(added.joinToString(", ") { it.name }.ifEmpty { "store" })
            },
            onRemove = { Plugins.removeRepo(it) },
            more = { store ->
                val repo = state.repos.firstOrNull { it.url == store.url }
                if (repo == null || progress[repo.url] != null) emptyList()
                else buildList {
                    add("Refresh" to { scope.launch { Plugins.refresh(repo.url) }; Unit })
                    if (repo.entries.any { e -> Plugins.supported(e) && e.enabled && state.installed.none { it.id == Plugins.idFor(repo.url, e.id) } }) add("Install all" to { Plugins.installAll(repo); Unit })
                    if (store.installed > 0) add("Uninstall all" to { scope.launch { Plugins.removeAll(repo.url) }; Unit })
                }
            },
        ) { storesOpen = false }
        return
    }
    BackHandler(enabled = searching) { searching = false; search = "" }
    // A remote starts on the list, or on the store button while there is nothing to list.
    val listFocus = remember { FocusRequester() }
    val storeFocus = remember { FocusRequester() }
    LaunchedEffect(searching, state.installed.size) {
        if (!Perf.isTv || searching || tab != 0) return@LaunchedEffect
        withFrameNanos { }; withFrameNanos { }
        runCatching { (if (state.repos.isEmpty() && state.installed.isEmpty()) storeFocus else listFocus).requestFocus() }
    }

    val entries = remember(state.repos) {
        state.repos.flatMap { repo -> repo.entries.filter(Plugins::supported).map { Plugins.idFor(repo.url, it.id) to (repo to it) } }.toMap()
    }
    // Known once a plugin has loaded: its providers say which sites they read.
    var sites by remember { mutableStateOf(emptyMap<String, List<Triple<String, String, String>>>()) }
    LaunchedEffect(state.installed) {
        sites = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            state.installed.filter { it.enabled }.associate { p ->
                p.id to CloudstreamHost.load(context, p).getOrDefault(emptyList()).mapNotNull { api ->
                    CloudstreamHost.ownSite(api).takeIf { it.startsWith("http") }?.let { Triple(api.name, normLang(api.lang), it) }
                }.distinctBy { it.third }
            }
        }
    }
    var moving by remember { mutableStateOf<Pair<String, String>?>(null) }
    moving?.let { (name, site) -> SiteLinkDialog(name, site, { moving = null }) {} }
    val installed = remember(state.installed, entries, sites) {
        state.installed.map { p ->
            val newer = entries[p.id]?.second?.takeIf { it.enabled && it.version != p.version }?.version
            GItem(p.id, p.name, oneLang(p.lang), p.version, p.nsfw, p.icon, newVersion = newer, enabled = p.enabled, error = p.error, store = state.repos.firstOrNull { it.url == p.repoUrl }?.name, sites = sites[p.id].orEmpty())
        }
    }
    val available = remember(entries) {
        entries.map { (id, found) -> found.second.let { GItem(id, it.name, oneLang(it.lang), it.version, it.nsfw, it.icon, installable = it.enabled, store = found.first.name, about = it.description) } }
    }
    fun plugin(id: String): InstalledPlugin? = Plugins.state.value.installed.firstOrNull { it.id == id }
    suspend fun retry() {
        val ids = Plugins.state.value.installed.filter { it.error != null }.map { it.id }.toSet()
        busy = busy + ids
        val back = Plugins.retryFailed()
        busy = busy - ids
        app.harbor.android.i18n.I18n.toast(context, if (back == 0) "None came back yet." else "$back came back.", Toast.LENGTH_SHORT).show()
    }
    suspend fun install(item: GItem) {
        val (repo, entry) = entries[item.key] ?: return
        busy = busy + item.key
        Plugins.install(repo, entry).onFailure { app.harbor.android.i18n.I18n.toast(context, "${item.name}: ${it.message ?: "Install failed"}", Toast.LENGTH_LONG).show() }
        busy = busy - item.key
    }

    if (!Perf.isTv) {
        val side = pane ?: if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) 24.dp else 16.dp
        val failed = state.installed.count { it.error != null }
        val working: List<@Composable () -> Unit> = progress.values.map { line -> { Notice(line, null) {} } }
        fun openPlugin(id: String) {
            PluginArrangement(context.getSharedPreferences("plugins-page", Context.MODE_PRIVATE)).pick(id)
            onOpenPlugins()
        }
        Column(Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = side, end = side, top = if (pane != null) 18.dp else 12.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (pane == null) HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (pane != null) "Plugins" else "Plugin settings", color = HarborColors.Ink, fontSize = if (pane == null) 22.sp else if (pane < 40.dp) 28.sp else 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, maxLines = 1)
                    Text("${state.installed.size} installed · ${state.repos.size} ${if (state.repos.size == 1) "store" else "stores"}", color = HarborColors.InkMuted, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SegmentedTabs(listOf("Installed" to null, "Browse" to null, "Settings" to null), tab, Modifier.padding(horizontal = side)) { tab = it }
            when (tab) {
                0 -> InstalledPlugins(
                    side, installed, busy,
                    buildList {
                        if (!state.prefs.enabled) add { Notice("Plugins are paused.", "Resume") { Plugins.setPrefs { it.copy(enabled = true) } } }
                        if (failed > 0 && state.prefs.enabled) add { Notice("$failed couldn't load.", "Try again") { scope.launch { retry() } } }
                        addAll(working)
                    },
                    onUpdate = { list -> scope.launch { list.forEach { install(it) } } },
                    onOpen = { openPlugin(it.key) },
                    onToggle = { item -> scope.launch { Plugins.setEnabled(item.key, !item.enabled) } },
                    onUninstall = { item -> scope.launch { Plugins.uninstall(item.key) } },
                    onCheck = { checked = plugin(it.key) },
                    onBrowse = { tab = 1 },
                )
                1 -> BrowsePlugins(
                    side, state.repos.map { it.name }, available, installed.map { it.key }.toSet(), busy,
                    if (state.repos.isNotEmpty() && installed.isEmpty() && available.isEmpty()) working + { Notice("Your stores have no plugins that run on Android.", null) {} } else working,
                    onInstall = { scope.launch { install(it) } },
                    onStores = { storesOpen = true },
                )
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = side, end = side, top = 14.dp, bottom = barInset + 28.dp)) {
                    SettingsFlow {
                        PluginUseSettings(state.prefs)
                        SettingsLabel("Updates")
                        PluginAutoCheck(state.prefs)
                    }
                }
            }
        }
        checked?.let { PluginCheckSheet(it) { checked = null } }
        return
    }

    Column(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        if (searching) ExtensionSearchBar(search, { search = it }, hint = "Search plugins...") { searching = false; search = "" }
        else Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
            Column(Modifier.weight(1f)) {
                Text("Plugin settings", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("${state.installed.size} installed · ${state.repos.size} ${if (state.repos.size == 1) "store" else "stores"}", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tab == 0) {
                HeaderIcon(Icons.Rounded.Search, "Search plugins") { searching = true }
                Box(Modifier.focusRequester(storeFocus).focusGroup()) { HeaderIcon(Icons.Rounded.Storefront, "Plugin stores") { storesOpen = true } }
            }
        }
        if (!searching) SegmentedTabs(listOf("Plugins" to null, "Settings" to null), tab, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { tab = it }
        if (tab == 0) Box(Modifier.focusRequester(listFocus).focusGroup()) { GenericExtensionsList(
            barInset, search, hasStores = state.repos.isNotEmpty(), loading = false, installed = installed, available = available, busyKeys = busy,
            onInstall = { scope.launch { install(it) } },
            onUpdateAll = { list -> scope.launch { list.forEach { install(it) } } },
            onOpen = { item ->
                PluginArrangement(context.getSharedPreferences("plugins-page", Context.MODE_PRIVATE)).pick(item.key)
                onOpenPlugins()
            },
            onToggle = { item -> scope.launch { Plugins.setEnabled(item.key, !item.enabled) } },
            onUninstall = { item -> scope.launch { Plugins.uninstall(item.key) } },
            filters = false,
            moreMenu = { item ->
                listOf("Check it works" to {
                    checked = plugin(item.key)
                }) + (if (Perf.isTv) item.sites else emptyList()).let { all ->
                    all.map { (name, _, site) -> (if (all.size == 1) "Source link" else name) to { moving = name to site } }
                }
            },
            top = {
                if (!state.prefs.enabled) item(key = "paused") { Notice("Plugins are paused.", "Resume") { Plugins.setPrefs { it.copy(enabled = true) } } }
                if (state.repos.isNotEmpty() && installed.isEmpty() && available.isEmpty()) item(key = "nothing") {
                    Notice("Your stores have no plugins that run on Android.", null) {}
                }
                val failed = state.installed.count { it.error != null }
                if (failed > 0 && state.prefs.enabled) item(key = "failed") {
                    Notice("$failed couldn't load.", "Try again") {
                        scope.launch { retry() }
                    }
                }
                progress.forEach { (url, line) -> item(key = "progress_$url") { Notice(line, null) {} } }
            },
        ) }
        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = barInset + 28.dp)) {
            PluginUseSettings(state.prefs)
            PluginAutoCheck(state.prefs)
            // TV has plugins only, and its Settings has no page for this; elsewhere it's with Sources, for every kind of extension.
            if (Perf.isTv) {
                Text("Default user agent", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                UserAgentSettings()
            }
        }
    }
    checked?.let { PluginCheckSheet(it) { checked = null } }
}

/** A line about the whole list, with what to do about it. */
@Composable
private fun Notice(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text, color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (action != null) Text(
            action, color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).ringClickable(RoundedCornerShape(8.dp), onAction).padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
