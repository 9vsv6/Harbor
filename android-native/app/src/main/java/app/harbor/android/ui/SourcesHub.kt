package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.KidsFilter
import app.harbor.android.data.Repository
import app.harbor.android.data.extensions.SourceKind
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.plugins.InstalledPlugin
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.ebook.EbookMetadataAndTranslation
import app.harbor.android.ui.ebook.EbookOwnSources
import app.harbor.android.ui.ebook.EbookSourceJump
import app.harbor.android.ui.ebook.ebookSources
import app.harbor.android.ui.ebook.rememberEbookEditor
import app.harbor.android.ui.live.LivePlaylists
import app.harbor.android.ui.manga.ExtensionStoresScreen
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.HeaderIcon
import app.harbor.android.ui.manga.MangaChrome
import app.harbor.android.ui.manga.MangaSourceJump
import app.harbor.android.ui.manga.RefreshIcon
import app.harbor.android.ui.manga.StoreTrouble
import app.harbor.android.ui.manga.mangaSources
import app.harbor.android.ui.manga.tabSelectable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** What brings Harbor content, a page each. [add] says what link its Add takes; null when the page adds its own. */
enum class HubTab(val label: String, @DrawableRes val icon: Int, val add: String?) {
    Video("Addons", R.drawable.nav_movies, "Paste an addon's manifest link (…/manifest.json, or a stremio:// link)."),
    Plugins("Plugins", R.drawable.set_puzzle, "Paste a CloudStream repository's link."),
    Live("Live TV playlists", R.drawable.nav_live, null),
    Manga("Manga sources", R.drawable.nav_manga, "Paste a Mihon, Harbor or Mangayomi store's link."),
    Books("eBook sources", R.drawable.nav_ebook, "Paste a novel store's link.");

    companion object {
        /** The ones for the sections that are on. */
        fun shown(): List<HubTab> {
            val kid = KidsFilter.activeKid != null
            val s = HarborDisplay.settings
            return entries.filter {
                when (it) {
                    Video, Plugins -> true
                    Live -> !kid && s.navShown("live")
                    Manga -> !kid && s.mangaEnabled
                    Books -> !kid && s.ebooksEnabled
                }
            }
        }
    }
}

/** The page a kind of link is added on. */
internal val SourceKind.tab get() = when (this) {
    SourceKind.Addon -> HubTab.Video
    SourceKind.Plugins -> HubTab.Plugins
    SourceKind.LiveTv -> HubTab.Live
    SourceKind.Mihon, SourceKind.HarborManga, SourceKind.MangayomiManga -> HubTab.Manga
    SourceKind.Novels -> HubTab.Books
}

internal const val STORES = "stores"
private const val OPTIONS = "options"
private const val OWN = "own"
private const val ServerForm = "server"
private const val SiteForm = "site"

/**
 * One kind of source on phones and tablets, all laid out alike: Stremio addons, CloudStream plugins, Live TV
 * playlists, or manga or eBook extensions. In [pane] it is a page beside Settings' sidebar, with that much
 * room at its sides. TV has AddonsScreen and PluginExtensionsScreen.
 */
@Composable
internal fun SourcesHub(
    repository: Repository,
    tab: HubTab = HubTab.Video,
    onBack: () -> Unit,
    pane: Dp? = null,
    startOnStores: Boolean = false,
    /** Takes the stremio:// links that open Harbor: only the page they are sent to does. */
    takesLinks: Boolean = false,
    /** Lists a manga source; by default on the Manga page. */
    onOpenManga: ((String) -> Unit)? = null,
    onOpenBook: ((String) -> Unit)? = null,
) {
    // The page open over this one ("" for none), and whether an addon's own page is.
    var sub by rememberSaveable { mutableStateOf(if (startOnStores) STORES else "") }
    // Settings' own page of stores: Back leaves it, not to the plugins.
    val showSub = { page: String -> if (page.isEmpty() && startOnStores && pane == null) onBack() else sub = page }
    var addonOpen by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var form by remember { mutableStateOf("") }
    var server by remember { mutableStateOf<app.harbor.android.data.manga.suwayomi.SuwayomiServer?>(null) }
    var installAddon by remember { mutableStateOf<String?>(null) }
    val openPage = LocalOpenPage.current
    val books = rememberEbookEditor(repository)

    // A tablet's floating search bar steps aside: this page has its own buttons in that corner.
    DisposableEffect(Unit) {
        MangaChrome.ownHeader++
        onDispose { MangaChrome.ownHeader-- }
    }
    // A stremio:// link from a configure page lands here to be installed.
    val pending by repository.pendingInstall.collectAsState()
    LaunchedEffect(pending) {
        if (takesLinks) pending?.let { adding = it; repository.pendingInstall.value = null }
    }

    BoxWithConstraints(Modifier.fillMaxSize().harborPage()) {
        val wide = maxWidth >= 600.dp
        val side = pane ?: if (wide) 24.dp else 16.dp
        val covered = sub.isNotEmpty() || (tab == HubTab.Video && addonOpen)
        Column(Modifier.fillMaxSize().then(if (covered) Modifier else Modifier.statusBarsPadding())) {
            if (!covered) {
                Row(
                    Modifier.fillMaxWidth().padding(start = side, end = side, top = if (pane != null) 18.dp else 12.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (pane == null) HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                    Text(
                        tab.label, color = HarborColors.Ink, fontSize = if (pane == null) 22.sp else if (pane < 40.dp) 28.sp else 36.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (tab.add != null) AddButton { adding = "" }
                }
            }
            when (tab) {
                HubTab.Video -> AddonsScreen(
                    repository, onBack,
                    AddonsInHub(side, installAddon, onInstallTaken = { installAddon = null }, onPage = { addonOpen = it }),
                )
                HubTab.Plugins -> {
                    var checked by remember { mutableStateOf<InstalledPlugin?>(null) }
                    val set = pluginSources({ openPage("plugins") }) { checked = it }
                    ExtensionsTab(
                        listOf(set), side, sub, showSub, { adding = "" }, hint = "Search plugins...", notices = pluginNotices(set),
                        optionsTitle = "Plugin settings", options = {
                            val prefs = Plugins.state.collectAsState().value.prefs
                            SettingsFlow {
                                PluginUseSettings(prefs)
                                SettingsLabel("Updates")
                                PluginAutoCheck(prefs)
                            }
                        },
                    )
                    checked?.let { PluginCheckSheet(it) { checked = null } }
                }
                HubTab.Live -> LivePlaylists(side) { openPage("live") }
                HubTab.Manga -> {
                    val open = onOpenManga ?: { id -> MangaSources.setActiveSource(id); MangaSourceJump.value = true; openPage("manga") }
                    // Multi first, as Mihon does (the user's pick); a search looks through every language.
                    ExtensionsTab(mangaSources(open) { server = it; form = ServerForm }, side, sub, showSub, { adding = "" }, startLang = "all")
                }
                HubTab.Books -> {
                    var busy by remember { mutableStateOf(false) }
                    val editor = rememberEbookEditor(repository) { busy = it }
                    ExtensionsTab(
                        ebookSources(editor, onOpenBook ?: { id -> EbookSourceJump.value = id; openPage("ebooks") }), side, sub, showSub, { adding = "" },
                        ownTitle = "Your files and sites", ownAbout = "EPUB, PDF and more from this device, or a site you describe", own = { EbookOwnSources(editor, busy, side) },
                        optionsTitle = "Metadata & translation", options = { EbookMetadataAndTranslation(repository) },
                    )
                }
            }
        }
    }
    // What else the manga page's Add takes, each with a form of its own.
    val addFolder = if (tab == HubTab.Manga) app.harbor.android.ui.manga.rememberFolderAdder { adding = null } else null
    when (form) {
        ServerForm -> app.harbor.android.ui.manga.ServerSheet(server) { form = ""; server = null }
        SiteForm -> app.harbor.android.ui.manga.SiteSheet { form = "" }
    }
    val servers by app.harbor.android.data.manga.suwayomi.SuwayomiServers.servers.collectAsState()
    adding?.let { link ->
        AddSourceSheet(
            link, tab, onClose = { adding = null },
            onAddon = { url -> adding = null; installAddon = url },
            onAdded = { adding = null; if (!startOnStores) sub = "" },
            addNovels = books::addStore,
            more = if (addFolder == null) emptyList() else listOf(
                SourceWay(Icons.Rounded.Dns, "Suwayomi server", "Your self-hosted library: its extensions, chapters and reading progress.") { adding = null; form = ServerForm },
                SourceWay(Icons.Rounded.FolderOpen, "Folder on this device", "A subfolder for each manga, or .cbz and .zip files.", addFolder),
                SourceWay(Icons.Rounded.Code, "Your own site", "For a site with no extension.") { adding = null; form = SiteForm },
            ),
            servers = if (tab == HubTab.Manga) servers.map { it.id to it.name } else emptyList(),
        )
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) = Row(
    Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(HarborColors.Accent).clickable(onClick = onClick).padding(start = 14.dp, end = 17.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
) {
    Icon(Icons.Rounded.Link, null, tint = OnAccent, modifier = Modifier.size(18.dp))
    Text("Add", color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

private val OnAccent get() = HarborColors.OnAccent

/** As the Addons page: the search, then Browse and Installed with the page's own buttons beside them. */
@Composable
private fun HubBar(side: Dp, browsing: Boolean, installed: Int, onBrowsing: (Boolean) -> Unit, query: String, onQuery: (String) -> Unit, hint: String, buttons: @Composable RowScope.() -> Unit = {}) {
    // The search keeps 16 dp at its sides itself.
    Column(Modifier.fillMaxWidth().padding(horizontal = (side - 16.dp).coerceAtLeast(0.dp))) {
        SearchField(query, hint, onQuery)
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Segment("Browse", browsing) { onBrowsing(true) }
            Segment("Installed · $installed", !browsing) { onBrowsing(false) }
            Spacer(Modifier.weight(1f))
            buttons()
        }
    }
}

/** What's worth saying about the plugins as a whole. */
@Composable
private fun pluginNotices(set: SourceSet): List<@Composable () -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Plugins.state.collectAsState()
    val progress by Plugins.progress.collectAsState()
    var retrying by remember { mutableStateOf(false) }
    val failed = state.installed.count { it.error != null }
    return buildList {
        if (!state.prefs.enabled) add { Notice("Plugins are paused.", "Resume") { Plugins.setPrefs { it.copy(enabled = true) } } }
        if (failed > 0 && state.prefs.enabled) add {
            Notice("$failed couldn't load.", if (retrying) null else "Try again") {
                scope.launch {
                    retrying = true
                    val back = Plugins.retryFailed()
                    retrying = false
                    I18n.toast(context, if (back == 0) "None came back yet." else "$back came back.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (state.repos.isNotEmpty() && set.installed.isEmpty() && set.available.isEmpty()) add { Notice("Your stores have no plugins that run on Android.", null) {} }
        progress.values.forEach { line -> add { Notice(line, null) {} } }
    }
}

/** A page of extensions: what you have, what your stores offer, and its own pages ([sub] is the one that's open). */
@Composable
internal fun ExtensionsTab(
    sets: List<SourceSet>, side: Dp, sub: String, onSub: (String) -> Unit, onAdd: () -> Unit,
    hint: String = "Search extensions…", startLang: String = "any", notices: List<@Composable () -> Unit> = emptyList(),
    ownTitle: String = "", ownAbout: String = "", own: (@Composable () -> Unit)? = null,
    optionsTitle: String = "", options: (@Composable () -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val installed = sets.sumOf { it.installed.size }
    // With nothing installed yet it starts on what there is to install.
    var browsing by rememberSaveable { mutableStateOf(installed == 0) }
    var query by rememberSaveable { mutableStateOf("") }
    val lists = rememberSaveableStateHolder()
    if (sub.isNotEmpty()) BackHandler { onSub("") }
    when {
        sub == STORES -> {
            val stores = sets.flatMap { set -> set.stores.map { it to set } }
            ExtensionStoresScreen(
                LocalBarInset.current, stores.map { it.first },
                onRemove = { store -> stores.firstOrNull { it.first === store }?.second?.removeStore?.invoke(store.url) }, onAddPressed = onAdd, side = side,
                more = { store -> stores.firstOrNull { it.first === store }?.second?.storeMenu?.invoke(store).orEmpty() },
            ) { onSub("") }
        }
        sub == OPTIONS && options != null -> Column(Modifier.fillMaxSize()) {
            SubHeader(optionsTitle, side) { onSub("") }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = side, end = side, bottom = LocalBarInset.current + 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { options() }
        }
        sub == OWN && own != null -> Column(Modifier.fillMaxSize()) {
            SubHeader(ownTitle, side) { onSub("") }
            own()
        }
        else -> Column(Modifier.fillMaxSize()) {
            HubBar(side, browsing, installed, { browsing = it }, query, { query = it }, hint) {
                RefreshIcon(sets.any { it.loading }) { scope.launch { sets.map { set -> async { set.refresh() } }.awaitAll() } }
                if (options != null) HeaderIcon(Icons.Rounded.Settings, optionsTitle) { onSub(OPTIONS) }
            }
            val missed = sets.flatMap { it.missed }
            val said = notices + if (missed.isEmpty()) emptyList() else listOf<@Composable () -> Unit>({ StoreTrouble(missed.joinToString(", ")) })
            fun update(list: List<Pair<SourceSet, GItem>>) { scope.launch { list.forEach { (set, item) -> set.install(item) } } }
            lists.SaveableStateProvider(if (browsing) "browse" else "installed") {
                if (browsing) BrowseSources(
                    side, sets, query, said, if (own == null) emptyList() else listOf(SourceWay(Icons.Rounded.FolderOpen, ownTitle, ownAbout) { onSub(OWN) }),
                    startLang, onInstall = { set, item -> update(listOf(set to item)) }, onStores = { onSub(STORES) }, onAdd = onAdd,
                ) else InstalledSources(side, sets, query, said, ::update) { browsing = true }
            }
        }
    }
}

@Composable
internal fun SubHeader(title: String, side: Dp, onBack: () -> Unit) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = side, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
    Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
}
