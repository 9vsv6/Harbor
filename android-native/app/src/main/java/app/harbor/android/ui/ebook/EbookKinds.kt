package app.harbor.android.ui.ebook

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.EbookClient
import app.harbor.android.data.ebook.EbookExtensions
import app.harbor.android.data.ebook.EbookFiles
import app.harbor.android.data.ebook.EbookSource
import app.harbor.android.data.ebook.str
import app.harbor.android.data.manga.MangaCatalogs
import app.harbor.android.i18n.I18n
import app.harbor.android.ui.SourceSet
import app.harbor.android.ui.manga.GItem
import app.harbor.android.ui.manga.SettingsSource
import app.harbor.android.ui.manga.StoreInfo
import app.harbor.android.ui.manga.normLang
import app.harbor.android.ui.manga.oneSourceDetails
import app.harbor.android.ui.manga.scriptRows
import app.harbor.android.ui.manga.siteNow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** A source picked on another page, for eBooks to open at. */
internal val EbookSourceJump = MutableStateFlow<String?>(null)

/** An eBook extension's own settings; [source] is asked each time, so a change isn't written over an older copy. */
private fun ebookSettings(source: () -> EbookSource?, onSave: (EbookSource) -> Unit) = SettingsSource({ at ->
    val now = source() ?: error("Not installed")
    scriptRows(EbookExtensions.settingsSchema(at, now), EbookExtensions.readPluginSettings(now)) { values -> source()?.let { onSave(EbookExtensions.writePluginSettings(it, values)) } }
}) {}

/** Where [source]'s site is now, to open it. */
internal suspend fun ebookSite(context: Context, source: EbookSource, site: String): String =
    siteNow(context, site, if (source.kind == "plugin") ebookSettings({ source }) {} else null)

/** Changes to the eBook sources of the profile that's open, from any page. */
internal class EbookSourceEditor(val context: Context, val repository: Repository, private val scope: CoroutineScope, private val onBusy: (Boolean) -> Unit) {
    private fun client() = repository.activeProfile.value?.id?.let { EbookClient(context.applicationContext, repository, it) }

    /** [block] may take a while; what goes wrong is said. */
    fun work(block: suspend (EbookClient) -> Unit) {
        val client = client() ?: return
        scope.launch {
            onBusy(true)
            try {
                block(client)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                I18n.toast(context, failure.message ?: "Could not load eBook", Toast.LENGTH_LONG).show()
            } finally {
                onBusy(false)
            }
        }
    }

    fun source(key: String) = repository.ebooks.value.sources.firstOrNull { it.id == key }
    suspend fun put(source: EbookSource) {
        client()?.change { state ->
            // One that's there keeps its place in the list.
            state.copy(sources = if (state.sources.any { it.id == source.id }) state.sources.map { if (it.id == source.id) source else it } else state.sources + source)
        }
    }
    fun save(source: EbookSource) { scope.launch { put(source) } }
    fun remove(key: String) = work { client -> client.change { it.copy(sources = it.sources.filterNot { old -> old.id == key }) } }
    suspend fun repos(change: (List<String>) -> List<String>) { client()?.change { it.copy(repoUrls = change(it.repoUrls)) } }

    suspend fun addStore(link: String): Result<String> = try {
        EbookExtensions.stores.put(link, JsonArray(EbookExtensions.browse(link)))
        repos { (it + link).distinct() }
        Result.success(repositoryName(link))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        Result.failure(failure)
    }
}

@Composable
internal fun rememberEbookEditor(repository: Repository, onBusy: (Boolean) -> Unit = {}): EbookSourceEditor {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(repository) { EbookSourceEditor(context, repository, scope, onBusy) }
}

/** eBooks' kinds of source: extensions (LNReader, Mangayomi, Harbor), then the free libraries, folders and sites. */
@Composable
internal fun ebookSources(editor: EbookSourceEditor, onOpen: (String) -> Unit): List<SourceSet> = listOf(novelSources(editor, onOpen), librarySources(editor, onOpen))

/** Whose extension it is, from the format its store gave. */
private fun formatName(format: String) = when (format) { "lnreader" -> "LNReader"; "mangayomi" -> "Mangayomi"; else -> "Harbor" }

@Composable
private fun novelSources(editor: EbookSourceEditor, onOpen: (String) -> Unit): SourceSet {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by editor.repository.ebooks.collectAsState()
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
                updates[source.id]?.newVersion, source.enabled, store = repositoryName(source.location), site = EbookExtensions.siteOf(config), kind = formatName(config.str("format")),
            )
        }
    }
    val available = remember(offered) {
        offered.map { (key, found) -> found.second.let { GItem(key, it.str("name"), normLang(it.str("lang")), it.str("version").ifBlank { "1" }, false, it.str("icon").ifBlank { null }, kind = formatName(it.str("format"))) } }
    }
    val listed = remember(state.repoUrls, state.sources, stores) {
        state.repoUrls.map { url ->
            StoreInfo(
                url, repositoryName(url), stores[url]?.size ?: 0, false, state.sources.count { it.kind == "plugin" && it.location == url },
                removeNote = "Its extensions stay installed, but won't get updates from it.",
                kind = (stores[url]?.firstOrNull() as? JsonObject)?.let { formatName(it.str("format")) },
            )
        }
    }
    suspend fun install(item: GItem) {
        val (repo, manifest) = updates[item.key]?.let { it.repoUrl to it.manifest } ?: offered[item.key] ?: return
        busy = busy + item.key
        try {
            val before = editor.source(item.key)
            editor.put(EbookExtensions.install(context, manifest, repo, before?.let { JsonObject(EbookExtensions.readPluginSettings(it)) }).copy(enabled = before?.enabled ?: true))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            I18n.toast(context, "${item.name}: ${failure.message ?: "Install failed"}", Toast.LENGTH_LONG).show()
        } finally {
            busy = busy - item.key
        }
    }
    fun toggle(item: GItem) { editor.source(item.key)?.let { editor.save(it.copy(enabled = !it.enabled)) } }
    return SourceSet(
        "novels", "Extensions", installed, available, busy, loading = loading, missed = missed.map(::repositoryName), stores = listed,
        install = ::install,
        refresh = {
            EbookExtensions.stores.refresh(EbookExtensions.repositories(editor.repository.ebooks.value))
            editor.work { client -> client.change { it.copy(lastRepoCheckAt = System.currentTimeMillis()) } }
        },
        open = { onOpen(it.key) }, toggle = ::toggle, remove = { editor.remove(it.key) },
        details = { e -> oneSourceDetails(e, ebookSettings({ editor.source(e.key) }, editor::save), { onOpen(e.key) }, { scope.launch { install(e) } }, { toggle(e) }, { editor.remove(e.key) }) },
        removeStore = { url -> editor.repos { list -> list.filterNot { it == url } }; EbookExtensions.stores.remove(url) },
    )
}

private class Library(val source: EbookSource, val logo: String, val about: String)

// Each library's own logo, shipped with Harbor.
private val LIBRARIES = listOf(
    Library(EbookSource("gutenberg", "Project Gutenberg", "gutendex", "https://gutendex.com"), "file:///android_asset/ebook/gutenberg.png", "75,000 free public-domain books"),
    Library(EbookSource("openlibrary", "Open Library", "openlibrary", "https://openlibrary.org"), "file:///android_asset/ebook/openlibrary.png", "Books from the Internet Archive"),
    Library(EbookSource("anilist", "Light novels", "anilist", "https://anilist.co"), "file:///android_asset/ebook/anilist.png", "Light novel listings from AniList"),
)

@Composable
private fun librarySources(editor: EbookSourceEditor, onOpen: (String) -> Unit): SourceSet {
    val state by editor.repository.ebooks.collectAsState()
    val libraries = remember { LIBRARIES.associate { it.source.id to GItem(it.source.id, it.source.name, "all", "", false, it.logo, about = it.about, kind = "Free library") } }
    val installed = remember(state.sources) {
        state.sources.filter { it.kind != "plugin" }.map { source ->
            libraries[source.id] ?: if (source.kind == "local") GItem(source.id, source.name, "", "", false, null, kind = "Local folder", glyph = Icons.Rounded.Folder)
            else GItem(source.id, source.name, "", "", false, null, kind = "HTML source", glyph = Icons.Rounded.Code)
        }
    }
    return SourceSet(
        "libraries", "Libraries", installed, libraries.values.toList(), addLabel = "Add",
        install = { item -> LIBRARIES.first { it.source.id == item.key }.let { editor.put(it.source) } },
        open = { onOpen(it.key) }, remove = { editor.remove(it.key) },
        reread = { item -> editor.source(item.key)?.takeIf { it.kind == "local" }?.let { source -> { editor.work { it.scanFolder(Uri.parse(source.location), source.name) } } } },
    )
}

/** Opens Android's file picker, and puts the books you pick on your shelf. */
@Composable
internal fun rememberBookImport(editor: EbookSourceEditor): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) editor.work { client ->
            for (uri in uris) {
                val parsed = EbookFiles.import(editor.context, uri)
                client.remember(parsed.book)
                client.change { it.copy(library = it.library + parsed.book.id) }
            }
            // The page looks the same after an import: say where the book went.
            I18n.toast(editor.context, I18n.tr(if (uris.size == 1) "Book added to your shelf" else "Books added to your shelf"), Toast.LENGTH_SHORT).show()
        }
    }
    return { launcher.launch(EbookFiles.importMimeTypes) }
}

/** Picks a folder of books to keep in sync. */
@Composable
internal fun rememberBookFolder(editor: EbookSourceEditor): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) editor.work { client ->
            editor.context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            client.scanFolder(uri, "Local eBooks")
        }
    }
    return { launcher.launch(null) }
}
