package app.harbor.android.ui.ebook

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
import app.harbor.android.data.ebook.EbookExtensions
import app.harbor.android.data.ebook.EbookSource
import app.harbor.android.data.ebook.EbookState
import app.harbor.android.data.ebook.str
import app.harbor.android.data.manga.MangaCatalogs
import app.harbor.android.i18n.I18n
import app.harbor.android.ui.LocalBarInset
import app.harbor.android.ui.manga.ExtensionStoresScreen
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.GenericExtensionsList
import app.harbor.android.ui.manga.SettingsSource
import app.harbor.android.ui.manga.StoreInfo
import app.harbor.android.ui.manga.StoreTrouble
import app.harbor.android.ui.manga.normLang
import app.harbor.android.ui.manga.scriptRows
import app.harbor.android.ui.manga.siteNow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** An eBook extension's own settings; [source] is asked each time, so a change isn't written over an older copy. */
private fun ebookSettings(source: () -> EbookSource?, onSave: (EbookSource) -> Unit) = SettingsSource({ at ->
    val now = source() ?: error("Not installed")
    scriptRows(EbookExtensions.settingsSchema(at, now), EbookExtensions.readPluginSettings(now)) { values -> source()?.let { onSave(EbookExtensions.writePluginSettings(it, values)) } }
}) {}

/** Where [source]'s site is now, to open it. */
internal suspend fun ebookSite(context: android.content.Context, source: EbookSource, site: String): String =
    siteNow(context, site, if (source.kind == "plugin") ebookSettings({ source }) {} else null)

/** eBook extensions, listed and set up as Manga's are: installed ones first, then what the stores offer. */
@Composable
internal fun EbookExtensionsList(state: EbookState, search: String, current: () -> EbookState, onSave: (EbookSource) -> Unit, onRemove: (EbookSource) -> Unit, onOpen: (EbookSource) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stores by EbookExtensions.stores.stores.collectAsState()
    val loading by EbookExtensions.stores.loading.collectAsState()
    val missed by EbookExtensions.stores.missed.collectAsState()
    var busy by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(state.repoUrls) { EbookExtensions.stores.refresh(EbookExtensions.repositories(state), MangaCatalogs.HOUR) }

    val offered = remember(stores, state.repoUrls) {
        state.repoUrls.flatMap { repo -> stores[repo].orEmpty().mapNotNull { it as? JsonObject }.map { "plugin:${it.str("id")}" to (repo to it) } }
            .distinctBy { it.first }.toMap()
    }
    val updates = remember(state.sources, state.repoUrls, stores) { EbookExtensions.updatesIn(state, stores).associateBy { "plugin:${it.pluginId}" } }
    val installed = remember(state.sources, updates, stores) {
        state.sources.filter { it.kind == "plugin" }.map { source ->
            val config = configOf(source)
            GItem(
                source.id, source.name, normLang(config.str("lang")), config.str("version").ifBlank { "1" }, false, config.str("icon").ifBlank { null },
                updates[source.id]?.newVersion, source.enabled, store = repositoryName(source.location), site = EbookExtensions.siteOf(config),
            )
        }
    }
    val available = remember(offered) {
        offered.map { (key, found) -> found.second.let { GItem(key, it.str("name"), normLang(it.str("lang")), it.str("version").ifBlank { "1" }, false, it.str("icon").ifBlank { null }) } }
    }
    fun source(key: String) = current().sources.firstOrNull { it.id == key }
    suspend fun install(item: GItem) {
        val update = updates[item.key]
        val (repo, manifest) = update?.let { it.repoUrl to it.manifest } ?: offered[item.key] ?: return
        busy = busy + item.key
        try {
            val before = source(item.key)
            onSave(EbookExtensions.install(context, manifest, repo, before?.let { JsonObject(EbookExtensions.readPluginSettings(it)) }).copy(enabled = before?.enabled ?: true))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            I18n.toast(context, "${item.name}: ${failure.message ?: "Install failed"}", Toast.LENGTH_LONG).show()
        } finally {
            busy = busy - item.key
        }
    }
    GenericExtensionsList(
        LocalBarInset.current, search, hasStores = state.repoUrls.isNotEmpty(), loading = loading, installed = installed, available = available, busyKeys = busy,
        onInstall = { scope.launch { install(it) } },
        onUpdateAll = { list -> scope.launch { list.forEach { install(it) } } },
        onOpen = { item -> source(item.key)?.let(onOpen) },
        onToggle = { item -> source(item.key)?.let { onSave(it.copy(enabled = !it.enabled)) } },
        onUninstall = { item -> source(item.key)?.let(onRemove) },
        startLang = "any",
        settings = { item ->
            ebookSettings({ source(item.key) }, onSave)
        },
        top = { if (missed.isNotEmpty()) item(key = "missed") { StoreTrouble(missed.joinToString(", ") { repositoryName(it) }) } },
    )
}

@Composable
internal fun EbookStores(state: EbookState, onSaveRepo: (String) -> Unit, onRemoveRepo: (String) -> Unit, onBack: () -> Unit) {
    val stores by EbookExtensions.stores.stores.collectAsState()
    ExtensionStoresScreen(
        LocalBarInset.current,
        state.repoUrls.map { url -> StoreInfo(url, repositoryName(url), stores[url]?.size ?: 0, false, state.sources.count { it.kind == "plugin" && it.location == url }) },
        removeNote = "Its extensions stay installed, but won't get updates from it.",
        onAdd = { link ->
            val url = link.trim()
            try {
                EbookExtensions.stores.put(url, kotlinx.serialization.json.JsonArray(EbookExtensions.browse(url)))
                onSaveRepo(url)
                Result.success(repositoryName(url))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        },
        onRemove = { url -> onRemoveRepo(url); EbookExtensions.stores.remove(url) },
        onBack = onBack,
    )
}
