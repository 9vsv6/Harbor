package app.harbor.android.ui.ebook

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import app.harbor.android.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.*
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Mirrors PC src/views/ebook.tsx detail view, ebook-showcase.css,
 * Google Books + Wikidata enrichment, adaptations, author books, recommendations, and tracking.
 */
@Composable
internal fun EbookDetail(
    book: Ebook,
    state: EbookState,
    client: EbookClient,
    googleBooksApiKey: String,
    nytSnapshot: EbookNytSnapshot?,
    titleLanguage: String,
    busy: Boolean,
    onRead: () -> Unit,
    onDownload: () -> Unit,
    onAction: (String) -> Unit,
    onTrack: (String, Int, Int) -> Unit,
    onOpen: (Ebook) -> Unit,
    onError: (String) -> Unit,
) {
    var enriched by remember(book.id) { mutableStateOf(book) }
    var chapters by remember(book.id) { mutableStateOf<List<EbookChapter>>(emptyList()) }
    var matches by remember(book.id) { mutableStateOf<List<Ebook>>(emptyList()) }
    var adaptations by remember(book.id) { mutableStateOf<EbookAdaptations?>(null) }
    var authorBooks by remember(book.id) { mutableStateOf<List<Ebook>>(emptyList()) }
    var recommendations by remember(book.id) { mutableStateOf<List<Ebook>>(emptyList()) }
    var loading by remember(book.id) { mutableStateOf(false) }
    var edit by remember(book.id) { mutableStateOf(false) }
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.authors.joinToString(", ")) }
    var description by remember(book.id) { mutableStateOf(book.description) }
    var trackStatus by remember(book.id) { mutableStateOf(state.tracking[book.id]?.status ?: "PLANNING") }
    var trackProgress by remember(book.id) { mutableStateOf((state.tracking[book.id]?.progress ?: 0).toString()) }
    var trackVolumes by remember(book.id) { mutableStateOf((state.tracking[book.id]?.progressVolumes ?: 0).toString()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            when (book.format) {
                "pdf" -> "application/pdf"
                "epub" -> "application/epub+zip"
                "html", "htm" -> "text/html"
                "xhtml" -> "application/xhtml+xml"
                "md", "markdown" -> "text/markdown"
                else -> "text/plain"
            },
        ),
    ) { uri ->
        if (uri != null && book.localFile != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        java.io.File(book.localFile).inputStream().use { it.copyTo(output) }
                    } ?: error("Could not write the exported book")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                onError(failure.message ?: "Export failed")
            }
        }
    }

    LaunchedEffect(book.localFile, book.format) {
        enriched = enriched.copy(localFile = book.localFile, format = book.format)
    }

    // Source detail + Google Books / Wikidata / Open Library verified metadata enrichment
    LaunchedEffect(book.id, googleBooksApiKey) {
        var current = book
        if (book.hasReadingSource && book.localFile == null) {
            try {
                current = client.detail(book)
                client.remember(current)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                onError(failure.message ?: "Could not load book details")
            }
        }
        enriched = current
        runCatching { EbookMetadata.enrich(current, googleBooksApiKey) }.onSuccess { merged ->
            enriched = merged
            if (merged != current) client.remember(merged)
        }
    }

    LaunchedEffect(book.id, book.localFile) {
        if (book.localFile != null || book.hasReadingSource) {
            try {
                chapters = client.chapters(book)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                onError(failure.message ?: "Could not load chapters")
            }
        }
    }

    // Adaptations & Recommendations
    LaunchedEffect(enriched.id, enriched.wikidataId, enriched.anilistId) {
        adaptations = runCatching { EbookMetadata.fetchAdaptations(enriched) }.getOrDefault(EbookAdaptations())
        recommendations = runCatching { EbookMetadata.recommendedBooks(enriched, state.books) }.getOrDefault(emptyList())
    }

    LaunchedEffect(enriched.id, enriched.authors) {
        val found = mutableListOf<Ebook>()
        for (author in enriched.authors.take(2)) {
            for (source in state.sources.filter { it.enabled && it.kind in setOf("gutendex", "html", "plugin", "local") }) {
                try { found += client.catalog(source, author, 1) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { }
            }
            if (found.isEmpty()) found += EbookMetadata.searchByAuthor(author)
        }
        authorBooks = EbookMetadata.booksBySameAuthor(enriched, found + state.books)
    }
    val sameAuthor = authorBooks
    val nytBadge = remember(enriched.id, nytSnapshot) { EbookMetadata.nytBestsellerFor(nytSnapshot, enriched) }
    val displayTitle = EbookMetadata.ebookTitleForLanguage(enriched, titleLanguage)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        BoxWithConstraints {
            val wide = maxWidth > 600.dp
            Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 40.dp else 22.dp)) {
                DetailBook3DCover(enriched, Modifier.width(if (wide) 210.dp else 118.dp), titleLanguage = titleLanguage)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    nytBadge?.let { (nytBook, nytList) ->
                        val move = EbookMetadata.nytRankMove(nytBook)
                        val moveBadge = when (move) { "new" -> " · NEW"; "up" -> " · ↑"; "down" -> " · ↓"; else -> "" }
                        Text(
                            "NYT #${nytBook.rank} · ${nytList.displayName}$moveBadge",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = HarborColors.Accent,
                        )
                    }
                    Text(displayTitle, fontSize = if (wide) 34.sp else 24.sp, fontWeight = FontWeight.SemiBold)
                    if (enriched.authors.isNotEmpty()) Text(enriched.authors.joinToString(", "), color = HarborColors.InkMuted)
                    val meta = buildList {
                        enriched.year?.let { add(it.toString()) }
                        enriched.pages?.let { add("$it pages") }
                        enriched.editionCount?.let { add("$it editions") }
                        enriched.readerRating?.let { add("★ %.1f".format(it)) }
                        enriched.isbn?.let { add("ISBN $it") }
                    }
                    if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 12.sp, color = HarborColors.InkSubtle)
                    Text(
                        when {
                            enriched.localFile != null -> "Downloaded · ${enriched.format.uppercase()}"
                            enriched.hasReadingSource -> "Reading source"
                            enriched.downloadUrl != null -> "Project Gutenberg"
                            else -> "Book metadata"
                        },
                        fontSize = 12.sp,
                        color = HarborColors.InkSubtle,
                    )
                    if (enriched.localFile != null || enriched.downloadUrl != null || enriched.hasReadingSource) {
                        Button(onClick = onRead, enabled = !busy) {
                            Text(if (state.positions.containsKey(enriched.id)) "Continue reading" else "Read now")
                        }
                        if (enriched.localFile == null && (enriched.downloadUrl != null || enriched.hasReadingSource)) {
                            OutlinedButton(onClick = onDownload, enabled = !busy) {
                                Icon(Icons.Rounded.Download, null)
                                Spacer(Modifier.width(6.dp))
                                Text("Download")
                            }
                        }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(enriched.id in state.library, { onAction("library") }, label = { Text("Library") }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null, Modifier.size(16.dp)) })
            FilterChip(enriched.id in state.favorites, { onAction("favorites") }, label = { Text("Favorite") }, leadingIcon = { Icon(Icons.Rounded.FavoriteBorder, null, Modifier.size(16.dp)) })
            FilterChip(enriched.id in state.readLater, { onAction("later") }, label = { Text("Read later") })
        }
        FilterChip(
            state.positions[enriched.id]?.finished == true,
            { onAction("read") },
            label = { Text(if (state.positions[enriched.id]?.finished == true) "Read" else "Mark as read") },
            leadingIcon = { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) },
        )

        if (enriched.genres.isNotEmpty()) Text(enriched.genres.joinToString(" · "), fontSize = 13.sp, color = HarborColors.Accent)
        if (enriched.description.isNotBlank()) Text(EbookFiles.plainHtml(enriched.description), fontSize = 15.sp, lineHeight = 24.sp, color = HarborColors.InkMuted)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (enriched.localFile != null) {
                OutlinedButton(onClick = { exporter.launch("${enriched.title.replace(Regex("[\\/:*?\"<>|]"), "_")}.${enriched.format}") }) {
                    Text("Export ${enriched.format.uppercase()}")
                }
            }
            if (enriched.providerId.startsWith("local")) {
                TextButton(onClick = { title = enriched.title; author = enriched.authors.joinToString(", "); description = enriched.description; edit = true }) { Icon(Icons.Rounded.Edit, null); Spacer(Modifier.width(4.dp)); Text("Edit book details") }
            }
            if (!enriched.openLibraryId.isNullOrBlank()) {
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openlibrary.org/works/${enriched.openLibraryId}"))) }) { Text("Open Library") }
            }
            if (!enriched.wikidataId.isNullOrBlank()) {
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.wikidata.org/wiki/${enriched.wikidataId}"))) }) { Text("Wikidata") }
            }
        }

        if (enriched.anilistId != null) {
            Text("Reading status", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Choice("Status", trackStatus, listOf("PLANNING", "CURRENT", "COMPLETED", "PAUSED", "DROPPED", "REPEATING")) { trackStatus = it }
            OutlinedTextField(trackProgress, { trackProgress = it.filter(Char::isDigit).take(7) }, label = { Text("Chapters read") }, singleLine = true)
            OutlinedTextField(trackVolumes, { trackVolumes = it.filter(Char::isDigit).take(7) }, label = { Text("Volumes read") }, singleLine = true)
            Button(onClick = { onTrack(trackStatus, trackProgress.toIntOrNull() ?: 0, trackVolumes.toIntOrNull() ?: 0) }) { Text("Save reading status") }
            if (state.tracking[enriched.id]?.pending == true) Text("Pending AniList sync", fontSize = 12.sp, color = HarborColors.InkMuted)
        }

        if (enriched.localFile == null && enriched.downloadUrl == null && !enriched.hasReadingSource) {
            Text("Available sources", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Button(enabled = !loading, onClick = {
                scope.launch {
                    loading = true
                    try {
                        val found = mutableListOf<Ebook>()
                        for (source in state.sources.filter { it.enabled && it.kind in setOf("gutendex", "html", "local", "plugin") }) {
                            found += client.catalog(source, enriched.title, 1)
                        }
                        matches = found.distinctBy { it.id }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        onError(failure.message ?: "Source search failed")
                    } finally {
                        loading = false
                    }
                }
            }) { Text(if (loading) "Searching sources…" else "Find in reading sources") }
            matches.forEach { item ->
                TextButton(onClick = { onOpen(if (enriched.anilistId != null) item.copy(anilistId = enriched.anilistId) else item) }) {
                    Text("${item.title} · ${item.authors.joinToString()}")
                }
            }
        }

        // Adaptations rail (PC ebook.tsx: Anime, Manga, Live-Action)
        val adaptList = adaptations?.all.orEmpty()
        if (adaptList.isNotEmpty()) {
            Text("Adaptations", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(adaptList, key = { it.id }) { item ->
                    Column(
                        Modifier
                            .width(116.dp)
                            .clickable(enabled = !item.siteUrl.isNullOrBlank()) {
                                item.siteUrl?.let { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated)) {
                            if (!item.poster.isNullOrBlank()) {
                                AsyncImage(item.poster, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            } else {
                                Text(item.title, Modifier.align(Alignment.Center).padding(8.dp), fontSize = 11.sp, color = HarborColors.InkMuted, maxLines = 3)
                            }
                            Text(
                                when (item.kind) { "anime" -> "ANIME"; "manga" -> "MANGA"; else -> "SCREEN" },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = HarborColors.Canvas,
                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Accent).padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                        Text(item.title, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        item.year?.let { Text(it.toString(), fontSize = 11.sp, color = HarborColors.InkSubtle) }
                    }
                }
            }
        }

        // More by this author rail
        if (sameAuthor.isNotEmpty()) {
            Text("More by ${enriched.authors.firstOrNull().orEmpty()}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(sameAuthor, key = { it.id }) { other ->
                    Column(Modifier.width(114.dp).clickable { onOpen(other) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Book3DCard(other, titleLanguage = titleLanguage)
                        Text(EbookMetadata.ebookTitleForLanguage(other, titleLanguage), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Recommended books rail
        if (recommendations.isNotEmpty()) {
            Text("Recommended", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(recommendations, key = { it.id }) { rec ->
                    Column(Modifier.width(114.dp).clickable { onOpen(rec) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Book3DCard(rec, titleLanguage = titleLanguage)
                        Text(EbookMetadata.ebookTitleForLanguage(rec, titleLanguage), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (chapters.isNotEmpty()) {
            Text("Chapters", fontSize = 22.sp, fontWeight = FontWeight.Medium)
            chapters.forEachIndexed { index, chapter ->
                TextButton(onClick = { scope.launch {
                    try { client.position(enriched, index, 0f, chapters.size, chapter.id); onRead() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { onError(failure.message ?: "Could not save reading progress") }
                } }, modifier = Modifier.fillMaxWidth()) {
                    Text("${index + 1}. ${chapter.title}", Modifier.weight(1f))
                    if ((state.positions[enriched.id]?.chapter ?: -1) == index) Icon(Icons.Rounded.Bookmark, "Current chapter", Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (edit) {
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("Edit book details") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") })
                    OutlinedTextField(author, { author = it }, label = { Text("Authors") })
                    OutlinedTextField(description, { description = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val updated = enriched.copy(title = title, authors = author.split(',').map(String::trim).filter(String::isNotBlank), description = description)
                            client.remember(updated)
                            enriched = updated
                            edit = false
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { onError(failure.message ?: "Could not save book details") }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Mirrors PC src/views/ebook/ebook-sources-panel.tsx + plugins-panel:
 * explicit setup, local files/trees, PC HTML configs, saved plugin repositories,
 * repository update checking, and per-plugin settings modal.
 */
@Composable
internal fun EbookSources(
    state: EbookState,
    updates: List<EbookPluginUpdate>,
    busy: Boolean,
    onClose: () -> Unit,
    onAdd: (EbookSource) -> Unit,
    onRemove: (EbookSource) -> Unit,
    onSaveRepo: (String) -> Unit,
    onRemoveRepo: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onImport: () -> Unit,
    onFolder: () -> Unit,
    onRefresh: (EbookSource) -> Unit,
) {
    var config by remember { mutableStateOf("") }
    var repositoryUrl by remember { mutableStateOf("") }
    var manifests by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var extensionBusy by remember { mutableStateOf(false) }
    var settingsPlugin by remember { mutableStateOf<EbookSource?>(null) }
    val extensionScope = rememberCoroutineScope()
    val extensionContext = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("eBook sources") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Add the places you read from.", color = HarborColors.InkMuted)
                listOf(
                    EbookSource("gutenberg", "Project Gutenberg", "gutendex", "https://gutendex.com"),
                    EbookSource("openlibrary", "Open Library", "openlibrary", "https://openlibrary.org"),
                    EbookSource("anilist", "Light novels", "anilist", "https://anilist.co"),
                ).forEach { source ->
                    val installed = state.sources.any { it.id == source.id }
                    OutlinedButton(onClick = { if (installed) onRemove(source) else onAdd(source) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(source.name, Modifier.weight(1f))
                        Icon(if (installed) Icons.Rounded.Check else Icons.Rounded.Add, if (installed) "Remove source" else "Add source")
                    }
                }
                OutlinedButton(onClick = onImport, enabled = !busy) { Text("Import local eBook") }
                OutlinedButton(onClick = onFolder, enabled = !busy) { Text("Add local folder") }

                state.sources.filter { it.kind in setOf("html", "local", "plugin") }.forEach { source ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(source.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (source.kind == "plugin") {
                            IconButton(onClick = { settingsPlugin = source }, enabled = !busy) {
                                Icon(Icons.Rounded.Tune, "Plugin settings")
                            }
                            Switch(source.enabled, { onAdd(source.copy(enabled = it)) })
                        }
                        if (source.kind == "local") {
                            IconButton(onClick = { onRefresh(source) }, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Rescan folder") }
                        }
                        IconButton(onClick = { onRemove(source) }, enabled = !busy) { Icon(Icons.Rounded.DeleteOutline, "Remove source") }
                    }
                }

                // Plugin Updates section
                if (updates.isNotEmpty()) {
                    Text("Updates available (${updates.size})", fontWeight = FontWeight.SemiBold, color = HarborColors.Accent)
                    updates.forEach { upd ->
                        OutlinedButton(
                            enabled = !extensionBusy,
                            onClick = {
                                extensionScope.launch {
                                    extensionBusy = true
                                    try {
                                        val existing = state.sources.firstOrNull { it.id == "plugin:${upd.pluginId}" }
                                        val preservedSettings = existing?.let {
                                            runCatching { app.harbor.android.data.Net.json.parseToJsonElement(it.config).jsonObject["settings"] as? JsonObject }.getOrNull()
                                        }
                                        onAdd(EbookExtensions.install(extensionContext, upd.manifest, upd.repoUrl, preservedSettings).copy(enabled = existing?.enabled ?: true))
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (failure: Exception) {
                                        error = failure.message
                                    } finally {
                                        extensionBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Update ${upd.name} (${upd.currentVersion} → ${upd.newVersion})")
                        }
                    }
                }

                // Saved repositories & auto-update check
                Text("Extension repositories", fontWeight = FontWeight.SemiBold)
                state.repoUrls.forEach { repo ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(repo, Modifier.weight(1f), fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { repositoryUrl = repo }, enabled = !extensionBusy) { Icon(Icons.Rounded.Search, "Browse repo") }
                        IconButton(onClick = { onRemoveRepo(repo) }, enabled = !extensionBusy) { Icon(Icons.Rounded.DeleteOutline, "Remove repo") }
                    }
                }
                OutlinedTextField(repositoryUrl, { repositoryUrl = it; manifests = emptyList() }, label = { Text("Repository URL") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        enabled = repositoryUrl.isNotBlank() && !extensionBusy,
                        onClick = {
                            extensionScope.launch {
                                extensionBusy = true
                                error = null
                                try {
                                    val trimmed = repositoryUrl.trim()
                                    manifests = EbookExtensions.browse(trimmed)
                                    onSaveRepo(trimmed)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (failure: Exception) {
                                    error = failure.message
                                } finally {
                                    extensionBusy = false
                                }
                            }
                        },
                    ) { Text(if (extensionBusy) "Loading…" else "Browse repository") }
                    TextButton(enabled = !extensionBusy && !busy, onClick = onCheckUpdates) { Text("Check updates") }
                }
                manifests.forEach { manifest ->
                    val name = (manifest["name"] as? JsonPrimitive)?.content.orEmpty()
                    OutlinedButton(
                        enabled = !extensionBusy,
                        onClick = {
                            extensionScope.launch {
                                extensionBusy = true
                                try {
                                    onAdd(EbookExtensions.install(extensionContext, manifest, repositoryUrl.trim()))
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (failure: Exception) {
                                    error = failure.message
                                } finally {
                                    extensionBusy = false
                                }
                            }
                        },
                    ) { Text("Install $name") }
                }

                Text("Custom HTML source", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(config, { config = it; error = null }, label = { Text("Paste source config JSON") }, minLines = 4)
                TextButton(
                    onClick = { runCatching { EbookHtmlSource.parse(config) }.onSuccess { onAdd(it); config = "" }.onFailure { error = it.message } },
                    enabled = config.isNotBlank() && !busy,
                ) { Text("Add source") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )

    settingsPlugin?.let { plugin ->
        PluginSettingsDialog(
            source = plugin,
            onClose = { settingsPlugin = null },
            onSave = { updated -> onAdd(updated) },
        )
    }
}

/**
 * Mirrors PC reader-state.ts, harbor-reader.tsx settings, custom-fonts.ts (TTF/OTF/WOFF/WOFF2),
 * Google Books / NYT API keys, title language, and repository auto-check toggle.
 */
@Composable
internal fun EbookSettings(
    repository: Repository,
    client: EbookClient,
    state: EbookState,
    voices: List<String> = emptyList(),
    onClose: () -> Unit,
) {
    val settings by repository.settings.collectAsState()
    val prefs = settings.ebookReader
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun update(block: (EbookReaderSettings) -> EbookReaderSettings) {
        repository.updateSettings { it.copy(ebookReader = block(it.ebookReader)) }
    }

    val image = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                update { it.copy(backgroundImage = uri.toString()) }
            } catch (failure: Exception) {
                error = failure.message
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            error = null
            try {
                val imported = EbookFonts.importFont(context, uri)
                client.change { s -> s.copy(customFonts = s.customFonts.filterNot { it.id == imported.id } + imported) }
                update { it.copy(customFont = imported.path, font = "custom") }
                notice = "Added ${imported.name} (${imported.format})"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = failure.message ?: "Use a TTF, OTF, WOFF or WOFF2 file."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Reading settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Reader", prefs.mode, listOf("harbor", "book")) { value -> update { it.copy(mode = value) } }
                Choice("Font", prefs.font, listOf("literary", "arabic", "classic", "system", "custom")) { value -> update { it.copy(font = value) } }
                TextButton(onClick = { fontPicker.launch(EbookFonts.mimeTypes) }) { Text("Upload font (TTF, OTF, WOFF, WOFF2)") }
                if (state.customFonts.isNotEmpty()) {
                    state.customFonts.forEach { cf ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(
                                selected = prefs.font == "custom" && prefs.customFont == cf.path,
                                onClick = { update { it.copy(font = "custom", customFont = cf.path) } },
                                label = { Text("${cf.name} (${cf.format})") },
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = {
                                scope.launch {
                                    try {
                                        EbookFonts.deleteFont(cf)
                                        client.change { s -> s.copy(customFonts = s.customFonts.filterNot { it.id == cf.id }) }
                                        if (prefs.customFont == cf.path) update { it.copy(customFont = "", font = "literary") }
                                    } catch (cancel: CancellationException) { throw cancel }
                                    catch (failure: Exception) { error = failure.message }
                                }
                            }) { Icon(Icons.Rounded.DeleteOutline, "Delete font") }
                        }
                    }
                }
                ReaderSlider("Font size", prefs.fontSize.toFloat(), 12f..36f) { value -> update { it.copy(fontSize = value.toInt()) } }
                ReaderSlider("Line height", prefs.lineHeight, 1.2f..2.4f) { value -> update { it.copy(lineHeight = value) } }
                ReaderSlider("Reading width", prefs.width.toFloat(), 320f..1200f) { value -> update { it.copy(width = value.toInt()) } }
                ReaderSlider("Double-page gap", prefs.doubleGap.toFloat(), 0f..64f) { value -> update { it.copy(doubleGap = value.toInt()) } }
                ReaderSlider("Margins", prefs.margin.toFloat(), 8f..80f) { value -> update { it.copy(margin = value.toInt()) } }
                Choice("Theme", prefs.background, listOf("dark", "dim", "light")) { value -> update { it.copy(background = value) } }
                Choice("Direction", prefs.direction, listOf("auto", "ltr", "rtl")) { value -> update { it.copy(direction = value) } }
                Choice("Title language", prefs.titleLanguage, listOf("auto", "en", "ar", "original")) { value -> update { it.copy(titleLanguage = value) } }
                ReaderSlider("Brightness", prefs.brightness.toFloat(), 10f..100f) { value -> update { it.copy(brightness = value.toInt()) } }
                ReaderToggle("Focus mode", prefs.focusMode) { value -> update { it.copy(focusMode = value) } }
                ReaderToggle("Continuous PDF", prefs.pdfContinuous) { value -> update { it.copy(pdfContinuous = value) } }
                Choice("PDF fit", prefs.pdfFitMode, listOf("page", "width")) { value -> update { it.copy(pdfFitMode = value) } }
                ReaderToggle("Page-turn sound", prefs.pageTurnSound) { value -> update { it.copy(pageTurnSound = value) } }
                TextButton(onClick = { image.launch(arrayOf("image/*")) }) { Text("Background image") }
                if (prefs.backgroundImage.isNotBlank()) TextButton(onClick = { update { it.copy(backgroundImage = "") } }) { Text("Remove background") }
                ReaderSlider("Background opacity", prefs.backgroundOpacity, 0f..1f) { value -> update { it.copy(backgroundOpacity = value) } }
                ReaderSlider("Background blur", prefs.backgroundBlur.toFloat(), 0f..24f) { value -> update { it.copy(backgroundBlur = value.toInt()) } }
                if (voices.isNotEmpty()) Choice("Voice", prefs.narrationVoice, voices) { value -> update { it.copy(narrationVoice = value) } }
                ReaderSlider("Narration speed", prefs.narrationRate, .5f..2f) { value -> update { it.copy(narrationRate = value) } }

                Text("Metadata & Extensions", fontWeight = FontWeight.SemiBold)
                ReaderToggle("Auto-check plugin repositories (24h)", prefs.autoCheckRepos) { value -> update { it.copy(autoCheckRepos = value) } }
                OutlinedTextField(
                    prefs.googleBooksApiKey,
                    { value -> update { it.copy(googleBooksApiKey = value) } },
                    label = { Text("Google Books API key (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (prefs.googleBooksApiKey.isNotBlank()) {
                    TextButton(onClick = {
                        scope.launch {
                            error = null; notice = null
                            try {
                                EbookMetadata.validateGoogleBooksApiKey(prefs.googleBooksApiKey)
                                notice = "Google Books API key verified."
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (failure: Exception) {
                                error = failure.message ?: "Google Books rejected this API key."
                            }
                        }
                    }) { Text("Verify Google Books key") }
                }
                OutlinedTextField(
                    prefs.nytApiKey,
                    { value -> update { it.copy(nytApiKey = value) } },
                    label = { Text("NYT Books API key (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )

                Text("Chapter translation · DeepSeek", fontWeight = FontWeight.SemiBold)
                ReaderToggle("Automatically translate chapters", prefs.translationEnabled) { value -> update { it.copy(translationEnabled = value) } }
                OutlinedTextField(prefs.translationApiKey, { value -> update { it.copy(translationApiKey = value) } }, label = { Text("DeepSeek API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(prefs.translationModel, { value -> update { it.copy(translationModel = value) } }, label = { Text("Model") }, singleLine = true)
                Choice("Translation language", prefs.translationLanguage, listOf("en", "ar", "fr", "de", "es", "it", "pt", "ja", "zh", "ko", "hi", "ru", "tr")) { value -> update { it.copy(translationLanguage = value) } }

                notice?.let { Text(it, color = HarborColors.Accent, fontSize = 12.sp) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

@Composable
internal fun ReaderSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column { Text("$label · ${"%.2f".format(value)}", fontSize = 13.sp); Slider(value.coerceIn(range), onChange, valueRange = range) }
}

@Composable
internal fun ReaderToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(checked, onChange) }
}
