package app.harbor.android.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.harbor.android.data.plugins.CloudstreamHost
import app.harbor.android.data.plugins.FORMAT_ANDROID
import app.harbor.android.data.plugins.InstalledPlugin
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.I18n
import app.harbor.android.ui.manga.ExtensionDetails
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.SourceLine
import app.harbor.android.ui.manga.StoreInfo
import app.harbor.android.ui.manga.normLang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A plugin in several languages sits under Multi, as Manga's extensions do. */
private fun oneLang(codes: List<String>) = normLang(codes.singleOrNull())

/** CloudStream's plugins and their repositories. [onOpen] shows the Plugins page, on the one that was picked. */
@Composable
internal fun pluginSources(onOpen: () -> Unit, onCheck: (InstalledPlugin) -> Unit): SourceSet {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Plugins.state.collectAsState()
    val progress by Plugins.progress.collectAsState()
    var busy by remember { mutableStateOf(emptySet<String>()) }
    var loading by remember { mutableStateOf(false) }
    val entries = remember(state.repos) {
        state.repos.flatMap { repo -> repo.entries.filter(Plugins::supported).map { Plugins.idFor(repo.url, it.id) to (repo to it) } }.toMap()
    }
    // Known once a plugin has loaded: its providers say which sites they read.
    var sites by remember { mutableStateOf(emptyMap<String, List<Triple<String, String, String>>>()) }
    LaunchedEffect(state.installed) {
        sites = withContext(Dispatchers.IO) {
            state.installed.filter { it.enabled }.associate { p ->
                p.id to CloudstreamHost.load(context, p).getOrDefault(emptyList()).mapNotNull { api ->
                    CloudstreamHost.ownSite(api).takeIf { it.startsWith("http") }?.let { Triple(api.name, normLang(api.lang), it) }
                }.distinctBy { it.third }
            }
        }
    }
    val installed = remember(state.installed, entries, sites) {
        state.installed.map { p ->
            val newer = entries[p.id]?.second?.takeIf { it.enabled && it.version != p.version }?.version
            GItem(p.id, p.name, oneLang(p.lang), p.version, p.nsfw, p.icon, newVersion = newer, enabled = p.enabled, error = p.error, store = state.repos.firstOrNull { it.url == p.repoUrl }?.name, sites = sites[p.id].orEmpty())
        }
    }
    val available = remember(entries) {
        entries.map { (id, found) -> found.second.let { GItem(id, it.name, oneLang(it.lang), it.version, it.nsfw, it.icon, installable = it.enabled, store = found.first.name, about = it.description) } }
    }
    val stores = state.repos.map { repo ->
        StoreInfo(
            repo.url, repo.name, repo.entries.size, repo.entries.any { it.nsfw }, state.installed.count { it.repoUrl == repo.url },
            note = progress[repo.url] ?: when {
                repo.error != null -> "Could not reach this repository. Installed plugins keep working."
                repo.format != FORMAT_ANDROID -> "JavaScript plugins aren't supported on Android yet."
                else -> null
            },
            removeNote = "Its plugins are removed too.",
        )
    }
    suspend fun install(item: GItem) {
        val (repo, entry) = entries[item.key] ?: return
        busy = busy + item.key
        try {
            Plugins.install(repo, entry).onFailure { I18n.toast(context, "${item.name}: ${it.message ?: "Install failed"}", Toast.LENGTH_LONG).show() }
        } finally { busy = busy - item.key }
    }
    fun open(item: GItem) {
        PluginArrangement(context.getSharedPreferences("plugins-page", Context.MODE_PRIVATE)).pick(item.key)
        onOpen()
    }
    fun toggle(item: GItem) { scope.launch { Plugins.setEnabled(item.key, !item.enabled) } }
    fun remove(item: GItem) { scope.launch { Plugins.uninstall(item.key) } }
    return SourceSet(
        "cloudstream", "CloudStream", installed, available, busy, loading = loading, stores = stores, adultFilter = false,
        install = ::install,
        refresh = { loading = true; try { state.repos.forEach { Plugins.refresh(it.url) } } finally { loading = false } },
        open = ::open, toggle = ::toggle, remove = ::remove,
        details = { e ->
            ExtensionDetails(
                name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, store = e.store, error = e.error, newVersion = e.newVersion,
                enabled = e.enabled, onOpen = { open(e) }, onUpdate = { scope.launch { install(e) } }, onToggle = { toggle(e) },
                more = listOf("Check it works" to { Plugins.state.value.installed.firstOrNull { it.id == e.key }?.let(onCheck); Unit }), onUninstall = { remove(e) },
                sources = e.sites.map { (name, lang, site) -> SourceLine(name, lang, { open(e) }, null, site) },
            )
        },
        removeStore = { Plugins.removeRepo(it) },
        storeMenu = { store ->
            val repo = state.repos.firstOrNull { it.url == store.url }
            if (repo == null || progress[repo.url] != null) emptyList()
            else buildList {
                add("Refresh" to { scope.launch { Plugins.refresh(repo.url) }; Unit })
                if (repo.entries.any { e -> Plugins.supported(e) && e.enabled && state.installed.none { it.id == Plugins.idFor(repo.url, e.id) } }) add("Install all" to { Plugins.installAll(repo); Unit })
                if (store.installed > 0) add("Uninstall all" to { scope.launch { Plugins.removeAll(repo.url) }; Unit })
            }
        },
    )
}

/** Adds the plugin repositories in [link]; the names of the new ones. */
internal suspend fun addPluginStores(link: String): Result<String> {
    val before = Plugins.state.value.repos.map { it.url }.toSet()
    val errors = Plugins.addRepos(link)
    val added = Plugins.state.value.repos.filter { it.url !in before }
    return if (errors.isNotEmpty()) Result.failure(IllegalStateException(errors.joinToString("\n")))
    else Result.success(added.joinToString(", ") { it.name }.ifEmpty { "store" })
}
