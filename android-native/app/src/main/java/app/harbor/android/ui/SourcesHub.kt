package app.harbor.android.ui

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
import androidx.compose.ui.graphics.Color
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
import app.harbor.android.ui.manga.LocalAndHtmlTab
import app.harbor.android.ui.manga.MangaChrome
import app.harbor.android.ui.manga.MangaSourceJump
import app.harbor.android.ui.manga.RefreshIcon
import app.harbor.android.ui.manga.SegmentedTabs
import app.harbor.android.ui.manga.StoreTrouble
import app.harbor.android.ui.manga.mangaSources
import app.harbor.android.ui.manga.tabSelectable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/** The parts of the Addons & sources page. */
enum class HubTab(val label: String, @DrawableRes val icon: Int, /** On its narrow tile. */ val short: String = label) {
    Video("Stremio addons", R.drawable.nav_movies),
    Plugins("Plugins", R.drawable.set_puzzle),
    Live("Live TV", R.drawable.nav_live, "Live"),
    Manga("Manga", R.drawable.nav_manga),
    Books("eBooks", R.drawable.nav_ebook);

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

/** The tab a kind of link is added under. */
internal val SourceKind.tab get() = when (this) {
    SourceKind.Addon -> HubTab.Video
    SourceKind.Plugins -> HubTab.Plugins
    SourceKind.LiveTv -> HubTab.Live
    SourceKind.Mihon, SourceKind.HarborManga, SourceKind.MangayomiManga -> HubTab.Manga
    SourceKind.Novels -> HubTab.Books
}

private const val STORES = "stores"
private const val OPTIONS = "options"
private const val OWN = "own"

/**
 * Everything that brings Harbor content, on phones and tablets: Stremio addons, CloudStream plugins, Live TV
 * playlists, and manga and eBook extensions, a tab each and all laid out alike, with one Add for any link. In [pane] it is a page
 * beside Settings' sidebar, with that much room at its sides. TV has AddonsScreen and PluginExtensionsScreen.
 */
@Composable
internal fun SourcesHub(
    repository: Repository,
    start: HubTab = HubTab.Video,
    onBack: () -> Unit,
    pane: Dp? = null,
    startOnStores: Boolean = false,
    /** Takes the stremio:// links that open Harbor: only the page they are sent to does. */
    takesLinks: Boolean = false,
    /** Lists a manga source; by default on the Manga page. */
    onOpenManga: ((String) -> Unit)? = null,
    onOpenBook: ((String) -> Unit)? = null,
) {
    val tabs = HubTab.shown()
    var tabName by rememberSaveable { mutableStateOf(start.name) }
    val tab = tabs.firstOrNull { it.name == tabName } ?: HubTab.Video
    // The page open over a tab ("" for none), and whether an addon's own page is.
    var sub by rememberSaveable { mutableStateOf(if (startOnStores) STORES else "") }
    var addonOpen by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var installAddon by remember { mutableStateOf<String?>(null) }
    val pages = rememberSaveableStateHolder()
    val openPage = LocalOpenPage.current
    val books = rememberEbookEditor(repository)
    fun go(to: HubTab) { sub = ""; addonOpen = false; tabName = to.name }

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

    BoxWithConstraints(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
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
                        "Addons & sources", color = HarborColors.Ink, fontSize = if (pane == null) 22.sp else if (pane < 40.dp) 28.sp else 36.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    AddButton { adding = "" }
                }
                // Beside its icon, a label needs this much not to break in two.
                HubTabs(tabs, tab, this@BoxWithConstraints.maxWidth - side * 2 >= 800.dp, Modifier.padding(horizontal = side), ::go)
            }
            pages.SaveableStateProvider(tab.name) {
                when (tab) {
                    HubTab.Video -> AddonsScreen(
                        repository, onBack,
                        AddonsInHub(side, wide, installAddon, onInstallTaken = { installAddon = null }, onPage = { addonOpen = it }),
                    )
                    HubTab.Plugins -> {
                        var checked by remember { mutableStateOf<InstalledPlugin?>(null) }
                        val set = pluginSources({ openPage("plugins") }) { checked = it }
                        ExtensionsTab(
                            listOf(set), side, wide, sub, { sub = it }, { adding = "" }, hint = "Search plugins...", notices = pluginNotices(set),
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
                        ExtensionsTab(
                            mangaSources(open), side, wide, sub, { sub = it }, { adding = "" }, startLang = "all",
                            ownTitle = "Your folders and sites", ownAbout = "Manga on this device, or a site you describe", own = { LocalAndHtmlTab(side, LocalBarInset.current, open) },
                        )
                    }
                    HubTab.Books -> {
                        var busy by remember { mutableStateOf(false) }
                        val editor = rememberEbookEditor(repository) { busy = it }
                        ExtensionsTab(
                            ebookSources(editor, onOpenBook ?: { id -> EbookSourceJump.value = id; openPage("ebooks") }), side, wide, sub, { sub = it }, { adding = "" },
                            ownTitle = "Your files and sites", ownAbout = "EPUB, PDF and more from this device, or a site you describe", own = { EbookOwnSources(editor, busy, side) },
                            optionsTitle = "Metadata & translation", options = { EbookMetadataAndTranslation(repository) },
                        )
                    }
                }
            }
        }
    }
    adding?.let { link ->
        AddSourceSheet(
            link, tabs, onClose = { adding = null },
            onAddon = { url -> adding = null; go(HubTab.Video); installAddon = url },
            onAdded = { kind -> adding = null; go(kind.tab) },
            addNovels = books::addStore,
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

private val OnAccent = Color(0xFF1A1206)

/** The tabs: icon over label on a phone, beside it where there's room. */
@Composable
private fun HubTabs(tabs: List<HubTab>, current: HubTab, wide: Boolean, modifier: Modifier, onPick: (HubTab) -> Unit) = Row(
    modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    tabs.forEach { t ->
        val on = t == current
        val shape = RoundedCornerShape(14.dp)
        val ink = if (on) HarborColors.Accent else HarborColors.InkMuted
        val tile = Modifier.weight(1f).fillMaxHeight().clip(shape).background(if (on) HarborColors.Accent.copy(alpha = 0.13f) else HarborColors.Surface)
            .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.7f) else HarborColors.EdgeSoft, shape).tabSelectable(on) { onPick(t) }
        val icon = @Composable { Icon(painterResource(t.icon), null, tint = ink, modifier = Modifier.size(21.dp)) }
        val label = @Composable { size: Int -> Text(if (wide) t.label else t.short, color = ink, fontSize = size.sp, lineHeight = (size + 3).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        if (wide) Row(tile.padding(horizontal = 10.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally)) { icon(); label(14) }
        else Column(tile.padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) { icon(); label(12) }
    }
}

/** Installed or Browse, the search, and a tab's own buttons: one row where there's room. */
@Composable
internal fun HubBar(side: Dp, wide: Boolean, browsing: Boolean, installed: Int, onBrowsing: (Boolean) -> Unit, query: String, onQuery: (String) -> Unit, hint: String, buttons: @Composable RowScope.() -> Unit = {}) {
    val segments = @Composable { modifier: Modifier -> SegmentedTabs(listOf("${I18n.tr("Installed")} · $installed" to null, "Browse" to null), if (browsing) 1 else 0, modifier) { onBrowsing(it == 1) } }
    val search = @Composable { modifier: Modifier -> PluginSearchBox(query, onQuery, modifier, onSubmit = {}, onClear = { onQuery("") }, hint = hint) }
    Column(Modifier.fillMaxWidth().padding(start = side, end = side, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (wide) { segments(Modifier.width(300.dp)); search(Modifier.weight(1f)) } else segments(Modifier.weight(1f))
            buttons()
        }
        if (!wide) search(Modifier)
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

/** A tab of extensions: what you have, what your stores offer, and its own pages ([sub] is the one that's open). */
@Composable
private fun ExtensionsTab(
    sets: List<SourceSet>, side: Dp, wide: Boolean, sub: String, onSub: (String) -> Unit, onAdd: () -> Unit,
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
            HubBar(side, wide, browsing, installed, { browsing = it }, query, { query = it }, hint) {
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
private fun SubHeader(title: String, side: Dp, onBack: () -> Unit) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = side, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
    Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
}
