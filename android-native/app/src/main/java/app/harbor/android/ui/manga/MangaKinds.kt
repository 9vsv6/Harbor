package app.harbor.android.ui.manga

import app.harbor.android.ui.HButton
import androidx.compose.material3.AlertDialog
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HGhostButton
import app.harbor.android.i18n.NameText
import app.harbor.android.ui.HarborColors
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.harbor.android.data.extensions.MihonSettings
import app.harbor.android.data.manga.MangaCatalogs
import app.harbor.android.data.manga.MangaPluginStore
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.isNewerVersion
import app.harbor.android.data.manga.newestById
import app.harbor.android.data.manga.suwayomi.SuwayomiServer
import app.harbor.android.data.manga.suwayomi.SuwayomiServers
import app.harbor.android.data.manga.tachiyomi.TachiyomiInstaller
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import app.harbor.android.i18n.I18n
import app.harbor.android.ui.SourceSet
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A source was picked on another page: Manga opens at what it lists. */
internal val MangaSourceJump = MutableStateFlow(false)

private const val KEPT = "Its extensions stay installed; you just won't see its others or their updates."

/** Manga's kinds of source: your servers, folders and sites, then Mihon, Harbor's own, Mangayomi, and what your servers have. [onOpen] lists one's manga. */
@Composable
internal fun mangaSources(onOpen: (String) -> Unit, onEditServer: (SuwayomiServer) -> Unit): List<SourceSet> {
    val servers by SuwayomiServers.servers.collectAsState()
    val theirs = servers.map { androidx.compose.runtime.key(it.id) { it to serverSources(it, servers.size == 1, onOpen) } }
    return listOf(ownSources(theirs.associate { (server, own) -> server.id to own.trouble }, onOpen, onEditServer), mihonSources(onOpen), harborSources(onOpen), mangayomiSources(onOpen)) + theirs.map { it.second.set }
}

@Composable
private fun mihonSources(onOpen: (String) -> Unit): SourceSet {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repos by TachiyomiRepoManager.repos.collectAsState()
    val offered by TachiyomiRepoManager.available.collectAsState()
    val loading by TachiyomiRepoManager.loading.collectAsState()
    val missed by TachiyomiRepoManager.error.collectAsState()
    val have by TachiyomiLoader.installed.collectAsState()
    val active by TachiyomiInstaller.active.collectAsState()

    // Android's own installer may have added or removed one while Harbor was behind it.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) TachiyomiLoader.reloadSoon(context) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(repos.size) { if (repos.isNotEmpty()) TachiyomiRepoManager.refreshIfOld(MangaCatalogs.HOUR) }

    val byPkg = remember(offered) { offered.associateBy { it.ext.pkg } }
    val haveByPkg = remember(have) { have.associateBy { it.pkgName } }
    val names = remember(repos) { repos.associate { it.url.substringBeforeLast('/') to it.name } }
    val installed = remember(have, byPkg) {
        have.map { e ->
            val store = byPkg[e.pkgName]
            GItem(
                e.pkgName, e.name, normLang(if (e.sources.distinctBy { it.lang }.size > 1) "all" else e.lang), e.versionName, e.isNsfw || store?.ext?.nsfw == 1, store?.iconUrl,
                newVersion = store?.takeIf { it.ext.code > e.versionCode }?.ext?.version, error = e.error, pkg = e.pkgName,
            )
        }
    }
    val available = remember(offered, names) {
        offered.map { GItem(it.ext.pkg, it.ext.name.removePrefix("Tachiyomi: "), normLang(it.ext.lang), it.ext.version, it.ext.nsfw == 1, it.iconUrl, store = names[it.repoBaseUrl].takeIf { names.size > 1 }) }
    }
    val stores = remember(repos, offered, haveByPkg) {
        val lists = offered.groupBy { it.repoBaseUrl }
        repos.map { repo ->
            val list = lists[repo.url.substringBeforeLast('/')].orEmpty()
            StoreInfo(repo.url, repo.name, list.size, list.any { it.ext.nsfw == 1 }, list.count { it.ext.pkg in haveByPkg }, removeNote = KEPT, kind = "Mihon")
        }
    }
    var otherStore by remember { mutableStateOf(emptyList<GItem>()) }
    suspend fun install(item: GItem, replace: Boolean = false) {
        TachiyomiInstaller.downloadAndInstall(context, byPkg[item.key] ?: return, replace).onFailure {
            if (it is TachiyomiInstaller.OtherSigner) otherStore = otherStore.filterNot { o -> o.key == item.key } + item
            else if (it !is TachiyomiInstaller.Declined) I18n.toast(context, "${item.name}: ${it.message ?: "Install failed"}", Toast.LENGTH_LONG).show()
        }
    }
    otherStore.firstOrNull()?.let { item ->
        ReplaceExtensionDialog(item.name, onDismiss = { otherStore = otherStore - item }) {
            otherStore = otherStore - item
            scope.launch { install(item, replace = true) }
        }
    }
    fun open(item: GItem) { haveByPkg[item.key]?.sources?.firstOrNull()?.let { onOpen("tachi_${it.id}") } }
    return SourceSet(
        "mihon", "Mihon", installed, available, active.keys,
        progress = active.mapNotNull { (pkg, state) -> (state as? TachiyomiInstaller.InstallState.Downloading)?.progress?.let { pkg to it } }.toMap(),
        loading = loading, missed = listOfNotNull(missed), stores = stores,
        install = { install(it) }, refresh = { TachiyomiRepoManager.refreshAvailable() }, open = ::open,
        remove = { TachiyomiInstaller.uninstall(context, it.key) },
        details = { item ->
            val ext = haveByPkg.getValue(item.key)
            val icon = runCatching { context.packageManager.getApplicationIcon(item.key) }.getOrNull()
            ExtensionDetails(
                name = item.name, icon = icon ?: item.iconUrl, version = item.version, lang = item.lang, nsfw = item.nsfw, error = item.error,
                store = byPkg[item.key]?.let { names[it.repoBaseUrl] }, newVersion = item.newVersion, onSiteChanged = ::siteChanged,
                sources = ext.sources.map { src ->
                    SourceLine(src.name, src.lang, { onOpen("tachi_${src.id}") }, (src as? ConfigurableSource)?.let { own ->
                        SettingsSource({ at -> MihonSettings(at, own).let { SettingsRows(it::rows) } }) { TachiyomiLoader.reopen(context, item.key); siteChanged() }
                    }, (src as? HttpSource)?.let { runCatching { it.baseUrl }.getOrNull() })
                },
                onUpdate = { scope.launch { install(item) } },
                onUninstall = { TachiyomiInstaller.uninstall(context, item.key) },
            )
        },
        removeStore = { TachiyomiRepoManager.removeRepo(it) },
    )
}

@Composable
private fun ReplaceExtensionDialog(name: String, onDismiss: () -> Unit, onReplace: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, containerColor = HarborColors.Raised,
    title = { NameText("Replace $name?", color = HarborColors.Ink) },
    text = {
        Text(
            "Your copy came from another store, so Android can't update it. Harbor can remove it and install this store's version. Android asks you about both. Your library and reading progress stay.",
            color = HarborColors.InkMuted,
        )
    },
    confirmButton = { HButton(onClick = onReplace) { Text("Replace") } },
    dismissButton = { HGhostButton(onClick = onDismiss) { Text("Cancel") } },
)

/** The sheet of an extension that is one source with one site. */
internal fun oneSourceDetails(e: GItem, settings: SettingsSource?, onOpen: () -> Unit, onUpdate: () -> Unit, onToggle: () -> Unit, onUninstall: () -> Unit, onSiteChanged: () -> Unit = {}) = ExtensionDetails(
    name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, store = e.store, error = e.error, newVersion = e.newVersion,
    enabled = e.enabled, site = e.site, settings = settings, onOpen = onOpen, onUpdate = onUpdate, onToggle = onToggle, onUninstall = onUninstall, onSiteChanged = onSiteChanged,
)

@Composable
private fun harborSources(onOpen: (String) -> Unit): SourceSet {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val urls by MangaPluginStore.pluginRepos.collectAsState()
    val have by MangaPluginStore.plugins.collectAsState()
    val cat by MangaCatalogs.harbor.stores.collectAsState()
    val loading by MangaCatalogs.harbor.loading.collectAsState()
    val missed by MangaCatalogs.harbor.missed.collectAsState()
    var busy by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(urls) { MangaCatalogs.harbor.refresh(urls, MangaCatalogs.HOUR) }
    val byId = remember(cat, urls) {
        val live = urls.toSet()
        newestById(cat.values.filter { it.url in live }.flatMap { repo -> repo.plugins.map { it to repo.url } }, { it.first.id }, { it.first.version }).associateBy { it.first.id }
    }
    val installed = remember(have, byId, cat) {
        have.map { p ->
            val newer = byId[p.id]?.first?.version?.takeIf { isNewerVersion(it, p.version) }
            GItem(p.id, p.name, normLang(p.lang), p.version, p.nsfw, p.icon, newer, p.enabled, store = cat[p.repoUrl]?.name ?: storeName(p.repoUrl), site = p.baseUrl)
        }
    }
    val available = remember(byId) { byId.values.map { (m, _) -> GItem(m.id, m.name, normLang(m.lang), m.version, m.nsfw, m.icon) } }
    val stores = remember(urls, cat, have) {
        urls.map { url ->
            val repo = cat[url]
            StoreInfo(url, repo?.name ?: storeName(url), repo?.plugins?.size ?: 0, repo?.plugins?.any { it.nsfw } == true, have.count { it.repoUrl == url }, removeNote = "Its plugins are removed too.", kind = "Harbor")
        }
    }
    suspend fun install(item: GItem) {
        val (manifest, repoUrl) = byId[item.key] ?: return
        busy = busy + item.key
        try {
            MangaPluginStore.installPlugin(manifest, repoUrl).onSuccess { MangaSources.bump() }
                .onFailure { I18n.toast(context, "${item.name}: ${it.message ?: "install failed"}", Toast.LENGTH_LONG).show() }
        } finally { busy = busy - item.key }
    }
    fun toggle(item: GItem) { MangaPluginStore.togglePlugin(item.key, !item.enabled); MangaSources.bump() }
    fun remove(item: GItem) { MangaPluginStore.uninstallPlugin(item.key); MangaSources.bump() }
    return SourceSet(
        "harbor", "Harbor", installed, available, busy, loading = loading, missed = missed.map(::storeName), stores = stores,
        install = ::install, refresh = { MangaCatalogs.harbor.refresh(MangaPluginStore.pluginRepos.value) },
        open = { onOpen(it.key) }, toggle = ::toggle, remove = ::remove,
        details = { e -> oneSourceDetails(e, null, { onOpen(e.key) }, { scope.launch { install(e) } }, { toggle(e) }, { remove(e) }, ::siteChanged) },
        removeStore = { url -> MangaPluginStore.removePluginRepo(url); MangaCatalogs.harbor.remove(url); MangaSources.bump() },
    )
}

@Composable
private fun mangayomiSources(onOpen: (String) -> Unit): SourceSet {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val urls by MangaPluginStore.mangayomiRepos.collectAsState()
    val have by MangaPluginStore.mangayomiSources.collectAsState()
    val cat by MangaCatalogs.mangayomi.stores.collectAsState()
    val loading by MangaCatalogs.mangayomi.loading.collectAsState()
    val missed by MangaCatalogs.mangayomi.missed.collectAsState()
    var busy by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(urls) { MangaCatalogs.mangayomi.refresh(urls, MangaCatalogs.HOUR) }
    val byId = remember(cat, urls) {
        val live = urls.toSet()
        newestById(cat.filterKeys { it in live }.flatMap { (url, list) -> list.map { it to url } }, { it.first.id }, { it.first.version }).associateBy { it.first.id }
    }
    val installed = remember(have, byId) {
        have.map { s ->
            val newer = byId[s.id]?.first?.version?.takeIf { isNewerVersion(it, s.version) }
            GItem(s.id, s.name, normLang(s.lang), s.version, s.isNsfw, s.iconUrl, newer, s.enabled, store = storeName(s.repoUrl), site = s.baseUrl)
        }
    }
    val available = remember(byId) { byId.values.map { (e, _) -> GItem(e.id, e.name, normLang(e.lang), e.version, e.isNsfw, e.iconUrl) } }
    val stores = remember(urls, cat, have) {
        urls.map { url ->
            val list = cat[url].orEmpty()
            StoreInfo(url, storeName(url), list.size, list.any { it.isNsfw }, have.count { it.repoUrl == url }, removeNote = KEPT, kind = "Mangayomi")
        }
    }
    suspend fun install(item: GItem) {
        val (entry, repoUrl) = byId[item.key] ?: return
        busy = busy + item.key
        try {
            MangaPluginStore.installMangayomi(entry, repoUrl).onSuccess { MangaSources.bump() }
                .onFailure { I18n.toast(context, "${item.name}: ${it.message ?: "install failed"}", Toast.LENGTH_LONG).show() }
        } finally { busy = busy - item.key }
    }
    fun toggle(item: GItem) { MangaPluginStore.toggleMangayomi(item.key, !item.enabled); MangaSources.bump() }
    fun remove(item: GItem) { MangaPluginStore.removeMangayomi(item.key); MangaSources.bump() }
    return SourceSet(
        "mangayomi", "Mangayomi", installed, available, busy, loading = loading, missed = missed.map(::storeName), stores = stores,
        install = ::install, refresh = { MangaCatalogs.mangayomi.refresh(MangaPluginStore.mangayomiRepos.value) },
        open = { onOpen(it.key) }, toggle = ::toggle, remove = ::remove,
        details = { e -> oneSourceDetails(e, mangayomiSettings(e.key), { onOpen(e.key) }, { scope.launch { install(e) } }, { toggle(e) }, { remove(e) }, ::siteChanged) },
        removeStore = { url -> MangaPluginStore.removeMangayomiRepo(url); MangaCatalogs.mangayomi.remove(url) },
    )
}

/** Your servers, folders on this device, and sites you described yourself. */
@Composable
private fun ownSources(troubles: Map<String, String?>, onOpen: (String) -> Unit, onEditServer: (SuwayomiServer) -> Unit): SourceSet {
    val folders by MangaSources.localConfigs.collectAsState()
    val sites by MangaSources.htmlConfigs.collectAsState()
    val servers by SuwayomiServers.servers.collectAsState()
    val items = remember(folders, sites, servers, troubles) {
        servers.map { s -> GItem(s.id, s.name, "", "", false, null, kind = "Suwayomi server", glyph = Icons.Rounded.Dns, about = s.baseUrl.substringAfter("://").takeIf { it != s.name }, error = troubles[s.id]) } +
        folders.map { GItem(it.id, it.name, "", "", false, null, kind = "Local folder", glyph = Icons.Rounded.Folder) } +
            sites.map { GItem(it.id, it.name, "", "", false, null, kind = "HTML source", glyph = Icons.Rounded.Code, about = it.baseUrl.substringAfter("://")) }
    }
    return SourceSet(
        "own", "Local", items, emptyList(), open = { onOpen(it.key) },
        edit = { item -> servers.firstOrNull { it.id == item.key }?.let { { onEditServer(it) } } },
        kept = "Your servers, folders and sites", keptIcon = Icons.Rounded.Dns,
        remove = { item -> if (servers.any { it.id == item.key }) SuwayomiServers.remove(item.key) else if (folders.any { it.id == item.key }) MangaSources.removeLocalSource(item.key) else MangaSources.removeHtmlSource(item.key) },
    )
}

/** Adds the manga store at [link]: [mangayomi], or Harbor's own kind. */
internal suspend fun addMangaStore(link: String, mangayomi: Boolean): Result<String> =
    if (mangayomi) MangaPluginStore.addMangayomiRepo(link).map { list -> MangaCatalogs.mangayomi.put(link, list); storeName(link) }
    else MangaPluginStore.addPluginRepo(link).map { repo -> MangaCatalogs.harbor.put(repo.url, repo); repo.name }
