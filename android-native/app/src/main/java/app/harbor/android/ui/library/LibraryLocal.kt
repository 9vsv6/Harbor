@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Storage
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import app.harbor.android.data.Net
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** local-tab/scan.ts and show-group.tsx, with Android document URIs in place of desktop paths. */
@Serializable
internal data class LocalLibraryFile(
    val uri: String, val folder: String, val filename: String, val meta: Meta,
    val added: Long = System.currentTimeMillis(), val season: Int? = null, val episode: Int? = null,
    val resolution: String? = null, val review: Boolean = false,
    val parent: String = "",
    val tmdbEpisodeId: String? = null, val imdbEpisodeId: String? = null,
)

internal data class LocalDocument(val uri: Uri, val name: String, val parent: Uri, val nfo: Uri? = null, val poster: Uri? = null)
private fun localResolution(value: String?): Int = if (value.equals("4k", true)) 2160 else value?.removeSuffix("p")?.toIntOrNull() ?: 0
private fun videoDocuments(context: Context, tree: Uri): List<LocalDocument> {
    val resolver = context.contentResolver
    val result = mutableListOf<LocalDocument>()
    val visited = mutableSetOf<String>()
    fun visit(id: String) {
        if (!visited.add(id)) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val nodes = mutableListOf<Triple<String, String, String>>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                nodes += Triple(cursor.getString(0), cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty())
            }
        }
        fun sibling(vararg names: String): Uri? = names.firstNotNullOfOrNull { wanted -> nodes.firstOrNull { it.second.equals(wanted, true) }?.first?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) } }
        nodes.forEach { (child, name, mime) ->
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) visit(child)
            else if (mime.startsWith("video/") || name.substringAfterLast('.').lowercase() in setOf("mkv", "mp4", "avi", "mov", "webm", "m4v", "ts", "wmv")) {
                val stem = name.substringBeforeLast('.')
                result += LocalDocument(DocumentsContract.buildDocumentUriUsingTree(tree, child), name, DocumentsContract.buildDocumentUriUsingTree(tree, id),
                    sibling("$stem.nfo", "movie.nfo", "tvshow.nfo"), sibling("$stem-poster.jpg", "$stem-poster.png", "poster.jpg", "poster.png", "folder.jpg"))
            }
        }
    }
    visit(DocumentsContract.getTreeDocumentId(tree))
    return result
}

private suspend fun identifyLocal(context: Context, file: LocalDocument, folder: String, tmdbKey: String?, nfoMode: Boolean): LocalLibraryFile {
    val stem = file.name.substringBeforeLast('.').replace('.', ' ').replace('_', ' ')
    val episode = Regex("(?i)\\bS(\\d{1,2})[ ._-]*E(\\d{1,3})").find(stem)
        ?: Regex("(?i)\\b(\\d{1,2})x(\\d{1,3})").find(stem)
    val year = Regex("\\b(?:19|20)\\d{2}\\b").findAll(stem).firstOrNull { stem.take(it.range.first).any(Char::isLetterOrDigit) }
    val quality = Regex("(?i)\\b(?:2160p|1080p|720p|480p|4k|bluray|brrip|webrip|web-dl|hdtv|x264|x265|h264|h265)\\b").find(stem)
    val end = listOfNotNull(episode?.range?.first, year?.range?.first, quality?.range?.first).minOrNull() ?: stem.length
    val title = stem.take(end).trim(' ', '-', '(', ')', '[', ']').ifEmpty { stem }
    var type = if (episode == null) "movie" else "series"
    val sidecar = if (nfoMode) withContext(Dispatchers.IO) { runCatching { readLibraryNfo(context, file, type) }.getOrNull() } else null
    val nfo = sidecar?.meta
    if (nfo != null) type = nfo.type
    val match = if (nfo != null && !nfo.id.startsWith("local:") || tmdbKey == null) nfo else try { Tmdb.searchImportTitle(tmdbKey, type, nfo?.name ?: title, nfo?.year?.toIntOrNull() ?: year?.value?.toIntOrNull()) }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    val confidence = match != null && title.lowercase().split(' ').filter { it.length > 1 }.any { match.name.contains(it, true) } &&
        (year == null || match.year == null || kotlin.math.abs(year.value.toInt() - (match.year?.toIntOrNull() ?: year.value.toInt())) <= 1)
    val found = match ?: nfo ?: Meta("local:${file.uri}", type, title, releaseInfo = year?.value)
    val details = if (tmdbKey != null && !found.id.startsWith("local:")) try { Tmdb.details(tmdbKey, found.id, type) }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null } else null
    val meta = found.copy(name = nfo?.name ?: found.name, genres = nfo?.genres ?: found.genres ?: details?.genres,
        runtime = nfo?.runtime ?: found.runtime ?: details?.runtimeMinutes?.let { "$it min" },
        imdbRating = nfo?.imdbRating ?: found.imdbRating ?: details?.voteAverage?.takeIf { it > 0 }?.toString(),
        background = found.background ?: details?.backdrop, logo = found.logo ?: details?.logo).let {
            if (nfo == null && !confidence) it.copy(name = title, releaseInfo = year?.value ?: it.releaseInfo) else it
        }
    return LocalLibraryFile(file.uri.toString(), folder, file.name,
        if (nfoMode && file.poster != null) meta.copy(poster = file.poster.toString()) else meta,
        season = sidecar?.season ?: episode?.groupValues?.get(1)?.toIntOrNull(), episode = sidecar?.episode ?: episode?.groupValues?.get(2)?.toIntOrNull(),
        resolution = quality?.value?.takeIf { it.lowercase().endsWith('p') || it.equals("4k", true) }, review = tmdbKey != null && !confidence && nfo == null,
        parent = file.parent.toString(), tmdbEpisodeId = sidecar?.tmdbEpisodeId, imdbEpisodeId = sidecar?.imdbEpisodeId)
}

/** local-tab.tsx: scan folders, group versions/episodes, identify, filter and remove without deleting files. */
@Composable
internal fun LibraryLocalTab(repository: Repository, onPlayFile: (String, String, Meta) -> Unit, onOpen: (Meta) -> Unit) {
    fun play(file: LocalLibraryFile) {
        val id = "local:${file.uri}"
        val video = app.harbor.android.data.Video(id, title = file.filename, season = file.season, episode = file.episode)
        onPlayFile(file.uri, id, file.meta.copy(id = id, videos = listOf(video)))
    }
    val context = LocalContext.current
    val prefs = libraryPreferences(repository)
    val tmdbKey by repository.tmdbKey.collectAsState()
    val continuing by repository.continueWatching.collectAsState()
    val serializer = remember { ListSerializer(LocalLibraryFile.serializer()) }
    var files by remember(prefs) { mutableStateOf<List<LocalLibraryFile>>(emptyList()) }
    var ready by remember(prefs) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<Uri, List<LocalDocument>>?>(null) }
    var foldersOpen by remember { mutableStateOf(false) }
    var select by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var removing by remember { mutableStateOf<List<LocalLibraryFile>?>(null) }
    var choosing by remember { mutableStateOf<List<LocalLibraryFile>?>(null) }
    var identifying by remember { mutableStateOf<List<LocalLibraryFile>?>(null) }
    var type by remember(prefs) { mutableStateOf(prefs.getString("local.type", "all") ?: "all") }
    var query by remember { mutableStateOf("") }
    var sort by remember(prefs) { mutableStateOf(prefs.getString("local.sort", "added") ?: "added") }
    var ascending by remember(prefs) { mutableStateOf(prefs.getBoolean("local.ascending", false)) }
    var genres by remember(prefs) { mutableStateOf(prefs.getStringSet("local.genres", emptySet()).orEmpty().toSet()) }
    var dismissedReviews by remember(prefs) { mutableIntStateOf(prefs.getInt("local.reviewDismissedCount", 0)) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(prefs) {
        files = withContext(Dispatchers.IO) { runCatching { Net.json.decodeFromString(serializer, prefs.getString("local.entries", "[]") ?: "[]") }.getOrDefault(emptyList()) }
        ready = true
    }
    fun save(next: List<LocalLibraryFile>) {
        files = next
        prefs.edit().putString("local.entries", Net.json.encodeToString(serializer, next)).apply()
    }
    LaunchedEffect(ready, prefs) {
        if (!ready || !prefs.getBoolean("local.autoScan", true) || files.isEmpty()) return@LaunchedEffect
        busy = true
        try {
            val known = files.map { it.uri }.toSet() + prefs.getStringSet("local.removed", emptySet()).orEmpty()
            val fresh = mutableListOf<LocalLibraryFile>()
            for (folder in files.map { it.folder }.distinct()) {
                val documents = withContext(Dispatchers.IO) { runCatching { videoDocuments(context, Uri.parse(folder)) }.getOrDefault(emptyList()) }
                for (document in documents.filter { it.uri.toString() !in known }) {
                    progress = "Scanning"
                    fresh += identifyLocal(context, document, folder, tmdbKey, prefs.getString("local.scanMode", "tmdb") == "nfo")
                }
            }
            if (fresh.isNotEmpty()) save((files + fresh).distinctBy { it.uri })
        } finally { busy = false; progress = "" }
    }
    fun scan(tree: Uri) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                val discovered = withContext(Dispatchers.IO) { videoDocuments(context, tree) }
                if (discovered.isEmpty()) error = "No video files found in that folder."
                else pending = tree to discovered
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn't scan that folder. Choose it again to restore access." }
            finally { busy = false; progress = "" }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                catch (_: SecurityException) { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                scan(uri)
            }
            catch (_: SecurityException) { error = "Couldn't access that folder. Choose it again." }
        }
    }
    val pendingScan = pending
    if (pendingScan != null) Dialog(onDismissRequest = { pending = null }) {
        Column(Modifier.glassWindow(RoundedCornerShape(24.dp), HarborColors.Elevated).padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("How should we import this folder?", color = HarborColors.Ink, fontSize = 19.sp)
            val nfoCount = pendingScan.second.count { it.nfo != null }
            Text(if (nfoCount > 0) "Found $nfoCount .nfo files in this folder." else "No .nfo files detected. TMDB matching is recommended.", color = HarborColors.InkMuted, fontSize = 12.5.sp)
            fun begin(nfo: Boolean) {
                pending = null
                prefs.edit().putString("local.scanMode", if (nfo) "nfo" else "tmdb").apply()
                busy = true
                scope.launch {
                    try {
                        val previous = files.associateBy { it.uri }
                        val scanned = mutableListOf<LocalLibraryFile>()
                        for ((index, document) in pendingScan.second.withIndex()) {
                            progress = "${index + 1} / ${pendingScan.second.size}"
                            val identified = identifyLocal(context, document, pendingScan.first.toString(), tmdbKey, nfo)
                            scanned += identified.copy(added = previous[document.uri.toString()]?.added ?: identified.added)
                        }
                        // use-local-scan.ts: a rescan refreshes old metadata as well as adding files.
                        val refreshed = scanned.associateBy { it.uri }
                        save(files.map { refreshed[it.uri] ?: it } + scanned.filter { it.uri !in previous })
                        prefs.edit().putStringSet("local.removed", prefs.getStringSet("local.removed", emptySet()).orEmpty() - scanned.map { it.uri }.toSet()).apply()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "Couldn't import that folder. Try again." }
                    finally { busy = false; progress = "" }
                }
            }
            GroupButton("Match with TMDB") { begin(false) }
            Text("Identify every file by its name and pull fresh titles and artwork from TMDB.", color = HarborColors.InkMuted, fontSize = 12.sp)
            GroupButton("Import from .nfo files", enabled = nfoCount > 0) { begin(true) }
            Text("Read titles, ids, and any poster already saved next to your files.", color = HarborColors.InkMuted, fontSize = 12.sp)
            GroupButton("Cancel") { pending = null }
        }
    }
    fun export(targets: List<LocalLibraryFile>) {
        if (busy) return
        if (targets.none { !it.meta.id.startsWith("local:") }) { error = "Select identified titles to export."; return }
        busy = true
        error = ""
        scope.launch {
            try { withContext(Dispatchers.IO) { exportLibraryLocal(context, targets) }; error = "Saved .nfo and artwork" }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not export. Choose the folder again and grant write access." }
            finally { busy = false }
        }
    }
    LaunchedEffect(type, sort, ascending, genres) { prefs.edit().putString("local.type", type).putString("local.sort", sort).putBoolean("local.ascending", ascending).putStringSet("local.genres", genres).apply() }
    BackHandler(enabled = select) { select = false; selected = emptySet() }
    // local-tab/show-group.tsx: pick the best movie version and an episode with artwork.
    val allGroups = files.groupBy { "${it.meta.type}:${it.meta.id.takeUnless { id -> id.startsWith("local:") } ?: "${it.meta.name.lowercase()}:${it.meta.year.orEmpty()}"}" }
        .mapValues { (_, group) -> if (group.first().meta.type == "movie") group.sortedByDescending { localResolution(it.resolution) }
            else group.sortedWith(compareBy<LocalLibraryFile>({ it.meta.poster == null }, { it.season ?: 0 }, { it.episode ?: 0 })) }
    val filtered = allGroups.values.filter { group ->
        val meta = group.first().meta
        (type == "all" || if (type == "movie") meta.type == "movie" else meta.type != "movie") && meta.name.contains(query.trim(), true) && (genres.isEmpty() || meta.genres.orEmpty().any { it in genres })
    }.let { groups ->
        // local-tab/toolbar.tsx: unknown values stay last in either direction; shows precede
        // movies for Duration because a show's runtime is not the size of its local collection.
        groups.sortedWith { a, b ->
            val direction = if (ascending) 1 else -1
            if (sort == "title") direction * a.first().meta.name.compareTo(b.first().meta.name, ignoreCase = true)
            else if (sort == "runtime" && (a.first().meta.type == "movie") != (b.first().meta.type == "movie")) {
                if (a.first().meta.type == "movie") 1 else -1
            } else {
                fun value(group: List<LocalLibraryFile>): Double? = when (sort) {
                    "year" -> group.first().meta.year?.toDoubleOrNull()
                    "rating" -> group.first().meta.imdbRating?.toDoubleOrNull()
                    "runtime" -> group.first().meta.runtime?.substringBefore(' ')?.toDoubleOrNull()
                    else -> group.maxOf { it.added }.toDouble()
                }
                val av = value(a)
                val bv = value(b)
                when { av == null && bv == null -> 0; av == null -> 1; bv == null -> -1; else -> direction * av.compareTo(bv) }
            }
        }
    }
    ReportLibraryFeatured(filtered.map { it.first().meta }.filterNot { it.id.startsWith("local:") })
    val toRemove = removing
    if (toRemove != null) Dialog(onDismissRequest = { removing = null }) {
        Column(Modifier.glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Remove ${toRemove.size} items from your library? Files on your device are not deleted.", color = HarborColors.Ink, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GroupButton("Cancel") { removing = null }
                GroupButton("Remove") {
                    val ids = toRemove.map { it.uri }.toSet()
                    prefs.edit().putStringSet("local.removed", prefs.getStringSet("local.removed", emptySet()).orEmpty() + ids).apply()
                    save(files.filterNot { it.uri in ids }); selected -= ids; removing = null
                }
            }
        }
    }
    val choice = choosing
    if (choice != null) Dialog(onDismissRequest = { choosing = null }) {
        Column(Modifier.glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(if (choice.first().meta.type == "movie") "Choose version" else "Choose episode", color = HarborColors.Ink, fontSize = 19.sp)
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(choice.sortedWith(compareBy({ it.season }, { it.episode }, { it.filename })), key = { it.uri }) { file ->
                    Text((file.season?.let { "S$it E${file.episode} · " } ?: "") + file.filename, color = HarborColors.InkMuted, fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().clickable { choosing = null; play(file) }.padding(vertical = 12.dp))
                }
            }
        }
    }
    val target = identifying
    if (target != null) LocalIdentify(repository, target.first(), { identifying = null }) { meta ->
        val ids = target.map { it.uri }.toSet()
        save(files.map { if (it.uri in ids) it.copy(meta = meta, review = false) else it })
        identifying = null
    }
    if (foldersOpen) Dialog(onDismissRequest = { foldersOpen = false }) {
        Column(Modifier.glassWindow(RoundedCornerShape(24.dp), HarborColors.Elevated).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Your folders", color = HarborColors.Ink, fontSize = 19.sp)
            Text("Folders Harbor imported your movies and shows from. Rescan to pick up new files.", color = HarborColors.InkMuted, fontSize = 12.5.sp)
            var autoScan by remember(prefs) { mutableStateOf(prefs.getBoolean("local.autoScan", true)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Scan for new files when opening Local", color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(autoScan, { autoScan = it; prefs.edit().putBoolean("local.autoScan", it).apply() })
            }
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(files.groupBy { it.folder }.toList(), key = { it.first }) { (folder, entries) ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(Uri.decode(folder.substringAfterLast('/')), color = HarborColors.Ink, fontSize = 13.5.sp, maxLines = 2)
                        Text("${entries.size} files", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GroupButton("Rescan", enabled = !busy) { foldersOpen = false; scan(Uri.parse(folder)) }
                            GroupButton("Remove folder", enabled = !busy) { foldersOpen = false; removing = entries }
                        }
                    }
                }
            }
            GroupButton("Add folder", enabled = !busy, icon = Icons.Rounded.Add) { foldersOpen = false; picker.launch(null) }
            GroupButton("Close") { foldersOpen = false }
        }
    }
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = libraryColumns(), contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (!ready) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        else if (files.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LibraryEmpty("Add files from your device", "Point Harbor at a folder. We scan it for movies and shows, parse titles from filenames, and enrich them with TMDB so they look the same as everything else here. We just remember the path; nothing is copied or moved.", Icons.Rounded.Storage) {
                    GroupButton(if (busy) progress.ifEmpty { "Scanning" } else "Choose folder", enabled = !busy, icon = Icons.Rounded.FolderOpen) { picker.launch(null) }
                }
                if (error.isNotEmpty()) Text(error, color = HarborColors.InkMuted, fontSize = 13.sp)
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LibraryFilterBar(allGroups.values.map { it.first().meta }, type, { type = it }, query, { query = it })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        var sortMenu by remember { mutableStateOf(false) }
                        Box {
                            GroupButton(listOf("added" to "Date added", "title" to "Title", "year" to "Year", "rating" to "Rating", "runtime" to "Duration").firstOrNull { it.first == sort }?.second ?: "Date added") { sortMenu = true }
                            DropdownMenu(sortMenu, { sortMenu = false }, containerColor = HarborColors.Elevated) {
                                listOf("added" to "Date added", "title" to "Title", "year" to "Year", "rating" to "Rating", "runtime" to "Duration").forEach { (id, title) ->
                                    DropdownMenuItem(text = { Text(title) }, onClick = { sort = id; sortMenu = false })
                                }
                            }
                        }
                        GroupButton(if (ascending) "↑" else "↓") { ascending = !ascending }
                        val genreCounts = files.flatMap { it.meta.genres.orEmpty() }.groupingBy { it }.eachCount()
                        val availableGenres = genreCounts.keys.sortedWith(compareByDescending<String> { genreCounts[it] }.thenBy { it })
                        if (availableGenres.isNotEmpty()) {
                            var genreMenu by remember { mutableStateOf(false) }
                            Box {
                                GroupButton(if (genres.isEmpty()) "Genre" else "${genres.size} genres") { genreMenu = true }
                                DropdownMenu(genreMenu, { genreMenu = false }, containerColor = HarborColors.Elevated) {
                                    if (genres.isNotEmpty()) DropdownMenuItem(text = { Text("Clear genres") }, onClick = { genres = emptySet() })
                                    availableGenres.forEach { genre -> DropdownMenuItem(text = { Text("$genre  ${genreCounts[genre]}") }, trailingIcon = if (genre in genres) ({ Icon(Icons.Rounded.Check, null) }) else null, onClick = { genres = if (genre in genres) genres - genre else genres + genre }) }
                                }
                            }
                        }
                        GroupButton("Folders", icon = Icons.Rounded.FolderOpen) { foldersOpen = true }
                        GroupButton(if (select) "Done" else "Select") { select = !select; selected = emptySet() }
                        GroupButton(if (busy) progress.ifEmpty { "Scanning" } else "Add folder", enabled = !busy, icon = Icons.Rounded.Add) { picker.launch(null) }
                    }
                    if (select) {
                        val visible = filtered.flatten().map { it.uri }.toSet()
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${selected.size} selected", color = HarborColors.Ink, fontSize = 12.5.sp)
                            GroupButton(if (selected.containsAll(visible)) "Deselect all" else "Select all") { selected = if (selected.containsAll(visible)) selected - visible else selected + visible }
                            GroupButton("Invert") { selected = (selected - visible) + (visible - selected) }
                            GroupButton("Remove", enabled = selected.isNotEmpty()) { removing = files.filter { it.uri in selected } }
                            GroupButton("Export", enabled = selected.isNotEmpty() && !busy) { export(files.filter { it.uri in selected }) }
                            GroupButton("Cancel") { select = false; selected = emptySet() }
                        }
                    }
                    val review = allGroups.values.filter { group -> group.any { it.review } }
                    if (!select && review.size > dismissedReviews) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color(0x1FF59E0B)).border(1.dp, androidx.compose.ui.graphics.Color(0x4DF59E0B), RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (review.size == 1) "1 title needs review — help us identify it." else "${review.size} titles need review — help us identify them.",
                            color = HarborColors.Ink, fontSize = 12.5.sp, modifier = Modifier.weight(1f).clickable { identifying = review.first() })
                        GroupButton("Review") { identifying = review.first() }
                        Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Dismiss", tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(24.dp).clickable { dismissedReviews = review.size; prefs.edit().putInt("local.reviewDismissedCount", review.size).apply() }.padding(5.dp))
                    }
                    Text("${filtered.sumOf { it.size }} of ${files.size} files from your device", color = HarborColors.InkMuted, fontSize = 12.sp)
                    if (!select) {
                        val localCw = continuing.filter { item -> files.any { "local:${it.uri}" == item.meta.id } }
                        if (localCw.isNotEmpty()) ContinueWatchingRow(localCw, onOpen = { item ->
                            files.firstOrNull { "local:${it.uri}" == item.meta.id }?.let { play(it) }
                        }, onDismiss = repository::dismissContinueWatching, title = "Continue Watching")
                    }
                    if (error.isNotEmpty()) Text(error, color = HarborColors.InkMuted, fontSize = 13.sp)
                    if (filtered.isEmpty()) LibraryNoMatches(if (genres.isEmpty()) null else "Genres are only recorded for files scanned after this feature was added — re-add a folder to pick them up.")
                }
            }
            items(filtered, key = { it.first().uri }) { group ->
                val first = group.first()
                LibraryLocalCard(group, select, group.all { it.uri in selected }, busy,
                    onActivate = {
                        if (select) { val ids = group.map { it.uri }.toSet(); selected = if (selected.containsAll(ids)) selected - ids else selected + ids }
                        else if (group.size > 1 || first.meta.type != "movie") choosing = group
                        else play(first)
                    },
                    onDetails = { onOpen(first.meta) }, onFix = { identifying = group },
                    onExport = { export(group) }, onRemove = { removing = group })
            }
        }
    }
}

/** local-tab/identify-modal.tsx: search with a 300 ms debounce, then apply a match to the group. */
@Composable
private fun LocalIdentify(repository: Repository, initial: LocalLibraryFile, onClose: () -> Unit, onPick: (Meta) -> Unit) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    var kind by remember(initial.uri) { mutableStateOf(if (initial.meta.type == "movie") "movie" else "series") }
    var query by remember(initial.uri) { mutableStateOf(initial.meta.name.replace(Regex("(?i)\\b(?:s\\d{1,2}[ ._-]*e\\d{1,3}|\\d{1,2}x\\d{1,3}|season[ ._-]*\\d).*"), "").trim()) }
    var results by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(query, kind, tmdbKey) {
        results = emptyList()
        error = ""
        if (query.isBlank() || tmdbKey == null) { loading = false; return@LaunchedEffect }
        loading = true
        delay(app.harbor.android.ui.TYPING_PAUSE)
        try { results = Tmdb.searchLibraryTitles(checkNotNull(tmdbKey), query.trim(), kind).take(20) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Could not search. Try again." }
        finally { loading = false }
    }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.glassWindow(RoundedCornerShape(24.dp), HarborColors.Elevated).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("What is this title?", color = HarborColors.Ink, fontSize = 18.sp)
            Text(initial.filename, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
            LibrarySegments(listOf("movie" to "Movie", "series" to app.harbor.android.i18n.I18n.sense("Series", "one")), kind) { kind = it }
            LibrarySearch(query, { query = it }, placeholder = "Search TMDB…")
            if (tmdbKey == null) Text("Add a TMDB key in Settings → Library to search.", color = HarborColors.InkMuted, fontSize = 12.sp)
            if (loading) Text("Searching…", color = HarborColors.InkMuted, fontSize = 13.sp)
            if (error.isNotEmpty()) Text(error, color = HarborColors.InkMuted, fontSize = 13.sp)
            if (tmdbKey != null && !loading && error.isEmpty() && query.isNotBlank() && results.isEmpty()) Text("No matches. Try a different search.", color = HarborColors.InkMuted, fontSize = 13.sp)
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(results, key = { "${it.type}:${it.id}" }) { meta ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(meta) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        coil.compose.AsyncImage(meta.poster, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.width(48.dp).height(72.dp).clip(RoundedCornerShape(8.dp)))
                        Column { NameText(meta.name, color = HarborColors.Ink, fontSize = 13.5.sp); Text(meta.year.orEmpty(), color = HarborColors.InkSubtle, fontSize = 12.sp) }
                    }
                }
            }
            GroupButton("Cancel", onClick = onClose)
        }
    }
}
