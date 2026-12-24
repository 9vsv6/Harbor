@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.ebook

import kotlin.math.roundToInt
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.CompositionLocalProvider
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
import app.harbor.android.i18n.NameText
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

    // As on PC, a book's chapters are listed as soon as its page opens, not once it has been read.
    var chaptersWait by remember(book.id) { mutableStateOf(ChaptersWait.Loading) }
    var chaptersAsked by remember(book.id) { mutableIntStateOf(0) }
    val readable = book.localFile != null || book.hasReadingSource || book.downloadUrl != null
    LaunchedEffect(book.id, book.localFile, chaptersAsked) {
        if (readable) {
            chaptersWait = ChaptersWait.Loading
            try {
                chapters = client.listedChapters(book, anySize = chaptersAsked > 0)
                chaptersWait = ChaptersWait.Done
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: EbookTooLargeToPreview) {
                chaptersWait = ChaptersWait.Ask
            } catch (_: Exception) {
                chaptersWait = ChaptersWait.Failed
            }
        }
    }

    // Adaptations & Recommendations
    LaunchedEffect(enriched.id, enriched.wikidataId, enriched.anilistId) {
        adaptations = runCatching { EbookMetadata.fetchAdaptations(enriched) }.getOrDefault(EbookAdaptations())
    }
    LaunchedEffect(enriched.id, enriched.anilistId, enriched.genres.firstOrNull()) {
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
        authorBooks = withContext(Dispatchers.Default) { EbookMetadata.booksBySameAuthor(enriched, found + state.books) }
    }
    val sameAuthor = authorBooks
    val nytBadge = remember(enriched.id, nytSnapshot) { EbookMetadata.nytBestsellerFor(nytSnapshot, enriched) }
    val displayTitle = EbookMetadata.ebookTitleForLanguage(enriched, titleLanguage)

    val listing = remember(book.id) { ChapterListing() }
    val shownChapters = remember(chapters, listing.query, listing.lastFirst) { listing.shown(chapters) }
    // Looking for a chapter brings its box to the top, clear of the keyboard, with what's found under it.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val finding = listing.query.isNotEmpty()
    LaunchedEffect(finding) { if (finding) list.animateScrollToItem(1) }
    // A web novel has thousands of chapters: only the ones in sight are drawn.
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize().imePadding(), list,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 48.dp + app.harbor.android.ui.LocalBarInset.current),
    ) {
    item(key = "about") { Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        BoxWithConstraints {
            val wide = maxWidth > 600.dp
            Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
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
                    NameText(displayTitle, color = HarborColors.Ink, fontSize = if (wide) 34.sp else 24.sp, fontWeight = FontWeight.SemiBold)
                    if (enriched.authors.isNotEmpty()) Text(enriched.authors.joinToString(", "), color = HarborColors.InkMuted)
                    val meta = buildList {
                        enriched.year?.let { add(it.toString()) }
                        enriched.pages?.let { add("$it pages") }
                        enriched.editionCount?.let { add("$it editions") }
                        enriched.readerRating?.takeIf { it > 0 }?.let { add("★ %.1f".format(it)) }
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
                    if (wide) BookActions(enriched, state, busy, onRead, onDownload, onAction, Modifier.padding(top = 8.dp).widthIn(max = 460.dp))
                }
            }
            if (!wide) BookActions(enriched, state, busy, onRead, onDownload, onAction)
            }
        }

        val subjects = remember(enriched.genres) { EbookMetadata.subjectLabels(enriched.genres) }
        if (subjects.isNotEmpty()) BookSubjects(subjects)
        val about = remember(enriched.description) { EbookFiles.plainHtml(enriched.description) }
        if (about.isNotBlank()) Text(about, fontSize = 15.sp, lineHeight = 24.sp, color = HarborColors.InkMuted)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (enriched.localFile != null) BookPill("Export ${enriched.format.uppercase()}", Icons.Rounded.FileUpload) { exporter.launch("${enriched.title.replace(Regex("[\\/:*?\"<>|]"), "_")}.${enriched.format}") }
            if (enriched.providerId.startsWith("local")) BookPill("Edit book details", Icons.Rounded.Edit) { title = enriched.title; author = enriched.authors.joinToString(", "); description = enriched.description; edit = true }
            if (!enriched.openLibraryId.isNullOrBlank()) BookPill("Open Library", Icons.AutoMirrored.Rounded.OpenInNew) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openlibrary.org/works/${enriched.openLibraryId}"))) }
            if (!enriched.wikidataId.isNullOrBlank()) BookPill("Wikidata", Icons.AutoMirrored.Rounded.OpenInNew) { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.wikidata.org/wiki/${enriched.wikidataId}"))) }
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
                            // Under the poster, so one that's missing still says what it is.
                            NameText(item.title, Modifier.align(Alignment.Center).padding(8.dp), fontSize = 11.sp, color = HarborColors.InkMuted, maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            if (!item.poster.isNullOrBlank()) AsyncImage(item.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Text(
                                when (item.kind) { "anime" -> "ANIME"; "manga" -> "MANGA"; else -> "SCREEN" },
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = HarborColors.Canvas,
                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Accent).padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                        app.harbor.android.ui.TitleAndLine(
                            gap = 2.dp,
                            title = { NameText(item.title, fontSize = 12.sp, fontWeight = FontWeight.Medium, minLines = it, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            line = { Text(item.year?.toString().orEmpty(), fontSize = 11.sp, color = HarborColors.InkSubtle) },
                        )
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
                        NameText(EbookMetadata.ebookTitleForLanguage(other, titleLanguage), fontSize = 12.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                        NameText(EbookMetadata.ebookTitleForLanguage(rec, titleLanguage), fontSize = 12.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

    } }
        if (chapters.isNotEmpty()) {
            val position = state.positions[enriched.id]
            val current = position?.let { p -> chapters.indexOfFirst { p.chapterId.isNotEmpty() && it.id == p.chapterId }.takeIf { it >= 0 } ?: p.chapter } ?: -1
            item(key = "chapters") { ChapterHeader(listing, chapters.size, Modifier.padding(top = 28.dp, bottom = 12.dp)) }
            chapterRows(shownChapters, current, position?.progress ?: 0f, position?.finished == true) { index ->
                scope.launch {
                    // The chapter you're in opens where you left it.
                    try { client.position(enriched, index, if (index == current) position?.progress ?: 0f else 0f, chapters.size, chapters[index].id); onRead() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { onError(failure.message ?: "Could not save reading progress") }
                }
            }
        } else if (readable && chaptersWait != ChaptersWait.Done) {
            item(key = "chapters-wait") { ChaptersPending(chaptersWait, Modifier.padding(top = 28.dp)) { chaptersAsked++ } }
        }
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
    repository: app.harbor.android.data.Repository,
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

    // Laid out like Manga's Sources & Extensions page (the user's pick): a full page with a back
    // button, tabs, and each source as a row with its icon and one button.
    var tab by remember { mutableStateOf(0) }
    // Drawn over the eBooks page like the source settings page, not in a window of its own: a
    // full-screen dialog window took taps a row lower than it drew them.
    androidx.activity.compose.BackHandler(onBack = onClose)
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.harbor.android.ui.manga.MangaChrome.ownHeader++
        onDispose { app.harbor.android.ui.manga.MangaChrome.ownHeader-- }
    }
    run {
        Column(Modifier.fillMaxSize().background(HarborColors.Canvas).clickable(indication = null, interactionSource = null) {}.statusBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink, modifier = Modifier.size(18.dp)) }
                Column(Modifier.weight(1f)) {
                    Text("eBook Sources & Extensions", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Libraries, metadata & translation, extensions", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (busy || extensionBusy) CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
            // PC's section names, each with the same line under it as PC's contents rail.
            app.harbor.android.ui.manga.SegmentedTabs(
                listOf(
                    "Library" to "${state.sources.size} connected",
                    "Metadata & translation" to null,
                    "Extensions" to if (updates.isEmpty()) "${state.repoUrls.size} repositories" else "${updates.size} updates",
                ),
                tab, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            ) { tab = it }
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + app.harbor.android.ui.LocalBarInset.current),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                error?.let { Text(it, color = Color(0xFFEF4444), fontSize = 12.5.sp) }
                when (tab) {
                    0 -> {
                        SourcesHeader("Free libraries")
                        listOf(
                            // Each library's own logo, shipped with Harbor.
                            Triple(EbookSource("gutenberg", "Project Gutenberg", "gutendex", "https://gutendex.com"), "file:///android_asset/ebook/gutenberg.png", "75,000 free public-domain books"),
                            Triple(EbookSource("openlibrary", "Open Library", "openlibrary", "https://openlibrary.org"), "file:///android_asset/ebook/openlibrary.png", "Books from the Internet Archive"),
                            Triple(EbookSource("anilist", "Light novels", "anilist", "https://anilist.co"), "file:///android_asset/ebook/anilist.png", "Light novel listings from AniList"),
                        ).forEach { (source, logo, detail) ->
                            val installed = state.sources.any { it.id == source.id }
                            SourceRow(Icons.AutoMirrored.Rounded.MenuBook, source.name, detail, if (installed) "Remove" else "Add", !busy, outlined = installed, logo = logo, onButton = {
                                if (installed) onRemove(source) else onAdd(source)
                            })
                        }
                        SourcesHeader("Local files")
                        SourceRow(Icons.Rounded.UploadFile, "Import local eBook", "EPUB, PDF and more from this device", "Import", !busy, onButton = onImport)
                        SourceRow(Icons.Rounded.Folder, "Add local folder", "Every book in a folder, kept in sync", "Add", !busy, onButton = onFolder)
                        state.sources.filter { it.kind == "local" }.forEach { source ->
                            SourceRow(Icons.Rounded.Folder, source.name, "Local folder", null, !busy) {
                                IconButton(onClick = { onRefresh(source) }, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Rescan folder", tint = HarborColors.InkMuted) }
                                IconButton(onClick = { onRemove(source) }, enabled = !busy) { Icon(Icons.Rounded.DeleteOutline, "Remove source", tint = HarborColors.InkMuted) }
                            }
                        }
                        SourcesHeader("Custom HTML sources")
                        state.sources.filter { it.kind == "html" }.forEach { source ->
                            SourceRow(Icons.Rounded.Code, source.name, "HTML source", null, !busy) {
                                IconButton(onClick = { onRemove(source) }, enabled = !busy) { Icon(Icons.Rounded.DeleteOutline, "Remove source", tint = HarborColors.InkMuted) }
                            }
                        }
                        OutlinedTextField(config, { config = it; error = null }, label = { Text("Paste source config JSON") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                        SourcesPill("Add source", config.isNotBlank() && !busy) {
                            runCatching { EbookHtmlSource.parse(config) }.onSuccess { onAdd(it); config = "" }.onFailure { error = it.message }
                        }
                    }
                    1 -> EbookMetadataAndTranslation(repository)
                    else -> {
                        if (updates.isNotEmpty()) {
                            SourcesHeader("Updates available")
                            updates.forEach { upd ->
                                SourceRow(Icons.Rounded.Extension, upd.name, "${upd.currentVersion} → ${upd.newVersion}", "Update", !extensionBusy, onButton = {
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
                                })
                            }
                        }
                        val plugins = state.sources.filter { it.kind == "plugin" }
                        SourcesHeader("Installed", if (state.repoUrls.isEmpty()) null else "Check updates", enabled = !extensionBusy && !busy, onAction = onCheckUpdates)
                        if (plugins.isEmpty()) Text("No extensions yet. Add a repository below and install from it.", color = HarborColors.InkMuted, fontSize = 13.sp)
                        plugins.forEach { source ->
                            SourceRow(Icons.Rounded.Extension, source.name, if (source.enabled) "On" else "Off", null, !busy, logo = pluginIcon(source.config)) {
                                IconButton(onClick = { settingsPlugin = source }, enabled = !busy) { Icon(Icons.Rounded.Tune, "Plugin settings", tint = HarborColors.InkMuted) }
                                Switch(source.enabled, { onAdd(source.copy(enabled = it)) })
                                IconButton(onClick = { onRemove(source) }, enabled = !busy) { Icon(Icons.Rounded.DeleteOutline, "Remove source", tint = HarborColors.InkMuted) }
                            }
                        }
                        SourcesHeader("Repositories")
                        state.repoUrls.forEach { repo ->
                            SourceRow(Icons.Rounded.Storefront, repositoryName(repo), repo, null, !extensionBusy) {
                                IconButton(onClick = { repositoryUrl = repo }, enabled = !extensionBusy) { Icon(Icons.Rounded.Search, "Browse repo", tint = HarborColors.InkMuted) }
                                IconButton(onClick = { onRemoveRepo(repo) }, enabled = !extensionBusy) { Icon(Icons.Rounded.DeleteOutline, "Remove repo", tint = HarborColors.InkMuted) }
                            }
                        }
                        OutlinedTextField(repositoryUrl, { repositoryUrl = it; manifests = emptyList() }, label = { Text("Repository URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        SourcesPill(if (extensionBusy) "Loading…" else "Browse repository", repositoryUrl.isNotBlank() && !extensionBusy) {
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
                        }
                        Text("Works with Harbor, Mangayomi and LNReader repositories.", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                        fun installed(manifest: JsonObject) = state.sources.firstOrNull { it.id == "plugin:${(manifest["id"] as? JsonPrimitive)?.content}" }
                        ExtensionList(manifests, { installed(it) != null }) { _, manifest ->
                            val name = (manifest["name"] as? JsonPrimitive)?.content.orEmpty()
                            val present = installed(manifest)
                            SourceRow(Icons.Rounded.Extension, name, extensionLine(manifest), if (present == null) "Install" else "Remove", !extensionBusy, logo = pluginIcon(manifest), onButton = {
                                if (present != null) onRemove(present) else extensionScope.launch {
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
                            })
                        }
                    }
                }
            }
        }
    }

    settingsPlugin?.let { plugin ->
        PluginSettingsDialog(
            source = plugin,
            onClose = { settingsPlugin = null },
            onSave = { updated -> onAdd(updated) },
        )
    }
}

@Composable
private fun SourcesHeader(title: String, action: String? = null, enabled: Boolean = true, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        action?.let { SourcesPill(it, enabled, onAction) }
    }
}

@Composable
private fun SourcesPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(label, color = Color(0xFF1A1206), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.alpha(if (enabled) 1f else 0.45f).clip(RoundedCornerShape(50)).background(HarborColors.Accent)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp))
}

/** An extension's own icon from its manifest (PC ebook.tsx shows it the same way); web addresses only. */
private fun pluginIcon(manifest: JsonObject): String? =
    (manifest["icon"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

private fun pluginIcon(config: String): String? =
    runCatching { pluginIcon(app.harbor.android.data.Net.json.parseToJsonElement(config).jsonObject) }.getOrNull()

/** One source as Manga's Sources page lists an extension: icon, name, a line under it, and its button. */
@Composable
private fun SourceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String,
    detail: String,
    button: String?,
    enabled: Boolean,
    outlined: Boolean = true,
    /** The source's own picture; the icon shows until it loads, or if it can't. */
    logo: String? = null,
    onButton: () -> Unit = {},
    trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            var loaded by remember(logo) { mutableStateOf(false) }
            if (!loaded) Icon(icon, null, tint = HarborColors.Accent, modifier = Modifier.size(22.dp))
            if (logo != null) coil.compose.AsyncImage(
                logo, null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                onSuccess = { loaded = true }, onError = { loaded = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f)) {
            NameText(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
        button?.let {
            val shape = RoundedCornerShape(8.dp)
            Text(it, color = if (outlined) HarborColors.Accent else Color(0xFF1A1206), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.alpha(if (enabled) 1f else 0.45f).clip(shape)
                    .then(if (outlined) Modifier.border(1.dp, HarborColors.Accent.copy(alpha = 0.6f), shape) else Modifier.background(HarborColors.Accent))
                    .clickable(enabled = enabled, onClick = onButton).padding(horizontal = 14.dp, vertical = 7.dp))
        }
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

    // On a phone held upright the settings slide up from the bottom in tabs, like the manga reader's
    // (the user's pick); elsewhere they are the manga reader's panel.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val phone = config.screenWidthDp < 600 && config.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var tab by remember { mutableStateOf(EbookSettingsTab.TEXT) }
    val body: @Composable () -> Unit = {
        val show = { t: EbookSettingsTab -> tab == t }
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (show(EbookSettingsTab.TEXT)) {
                Choice("Reader", prefs.mode, listOf("harbor", "book"), pictures = true) { value -> update { it.copy(mode = value) } }
                Choice("Font", prefs.font, listOf("literary", "arabic", "classic", "system") + if (state.customFonts.isNotEmpty() || prefs.font == "custom") listOf("custom") else emptyList(), pictures = true) { value -> update { it.copy(font = value) } }
                SettingsButton("Upload font", Icons.Rounded.UploadFile, "TTF, OTF, WOFF, WOFF2") { fontPicker.launch(EbookFonts.mimeTypes) }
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
                SettingsPart("Layout")
                ReaderSlider("Font size", prefs.fontSize.toFloat(), 12f..36f) { value -> update { it.copy(fontSize = value.toInt()) } }
                ReaderSlider("Line height", prefs.lineHeight, 1.2f..2.4f) { value -> update { it.copy(lineHeight = value) } }
                // Each only does something in its own reader.
                if (prefs.mode != "book") ReaderSlider("Reading width", prefs.width.toFloat(), 320f..1200f, step = 16f) { value -> update { it.copy(width = value.toInt()) } }
                if (prefs.mode == "book") ReaderSlider("Double-page gap", prefs.doubleGap.toFloat(), 0f..64f) { value -> update { it.copy(doubleGap = value.toInt()) } }
                ReaderSlider("Margins", prefs.margin.toFloat(), 8f..80f) { value -> update { it.copy(margin = value.toInt()) } }
                }
                if (show(EbookSettingsTab.PAGE)) {
                Choice("Theme", prefs.background, listOf("dark", "dim", "light"), pictures = true) { value -> update { it.copy(background = value) } }
                Choice("Direction", prefs.direction, listOf("auto", "ltr", "rtl")) { value -> update { it.copy(direction = value) } }
                Choice("Title language", prefs.titleLanguage, listOf("auto", "en", "ar", "original")) { value -> update { it.copy(titleLanguage = value) } }
                ReaderSlider("Brightness", prefs.brightness.toFloat(), 10f..100f, step = 5f, percent = true) { value -> update { it.copy(brightness = value.toInt()) } }
                ReaderToggle("Focus mode", prefs.focusMode) { value -> update { it.copy(focusMode = value) } }
                ReaderToggle("Page-turn sound", prefs.pageTurnSound) { value -> update { it.copy(pageTurnSound = value) } }
                SettingsPart("Background image")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsButton(if (prefs.backgroundImage.isBlank()) "Choose image" else "Change image", Icons.Rounded.Image) { image.launch(arrayOf("image/*")) }
                    if (prefs.backgroundImage.isNotBlank()) SettingsButton("Remove", Icons.Rounded.DeleteOutline) { update { it.copy(backgroundImage = "") } }
                }
                if (prefs.backgroundImage.isNotBlank()) {
                    ReaderSlider("Background opacity", prefs.backgroundOpacity, 0f..1f, percent = true) { value -> update { it.copy(backgroundOpacity = value) } }
                    ReaderSlider("Background blur", prefs.backgroundBlur.toFloat(), 0f..24f) { value -> update { it.copy(backgroundBlur = value.toInt()) } }
                }
                SettingsPart("PDF")
                ReaderToggle("Continuous PDF", prefs.pdfContinuous) { value -> update { it.copy(pdfContinuous = value) } }
                Choice("PDF fit", prefs.pdfFitMode, listOf("page", "width")) { value -> update { it.copy(pdfFitMode = value) } }
                }
                if (show(EbookSettingsTab.LISTEN)) {
                if (voices.isNotEmpty()) Choice("Voice", prefs.narrationVoice, voices) { value -> update { it.copy(narrationVoice = value) } }
                ReaderSlider("Narration speed", prefs.narrationRate, .5f..2f) { value -> update { it.copy(narrationRate = value) } }
                }

                if (show(EbookSettingsTab.SOURCES)) {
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
                }

                if (show(EbookSettingsTab.TRANSLATE)) {
                ReaderToggle("Automatically translate chapters", prefs.translationEnabled) { value -> update { it.copy(translationEnabled = value) } }
                OutlinedTextField(prefs.translationApiKey, { value -> update { it.copy(translationApiKey = value) } }, label = { Text("DeepSeek API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(prefs.translationModel, { value -> update { it.copy(translationModel = value) } }, label = { Text("Model") }, singleLine = true)
                Choice("Translation language", prefs.translationLanguage, listOf("en", "ar", "fr", "de", "es", "it", "pt", "ja", "zh", "ko", "hi", "ru", "tr")) { value -> update { it.copy(translationLanguage = value) } }
                }

                notice?.let { Text(it, color = HarborColors.Accent, fontSize = 12.sp) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
    }
    if (phone) {
        EbookSettingsSheet(tab, { tab = it }, onClose) {
            CompositionLocalProvider(LocalChoiceList provides true) { body() }
        }
        return
    }
    EbookSettingsPanel(tab, { tab = it }, onClose) { CompositionLocalProvider(LocalChoiceButtons provides true) { body() } }
}

internal enum class EbookSettingsTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    TEXT("Text", Icons.Rounded.TextFields),
    PAGE("Page", Icons.Rounded.Palette),
    LISTEN("Listen", Icons.Rounded.Headphones),
    TRANSLATE("Translate", Icons.Rounded.Translate),
    SOURCES("Sources", Icons.Rounded.Extension),
}

/** The phone's reading settings: a bottom sheet with the tabs fixed on top and the options scrolling under them. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EbookSettingsSheet(tab: EbookSettingsTab, onTab: (EbookSettingsTab) -> Unit, onClose: () -> Unit, content: @Composable () -> Unit) {
    val maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).roundToInt().coerceAtLeast(320).dp
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HarborColors.Raised,
        scrimColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.2f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).size(width = 36.dp, height = 4.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(HarborColors.EdgeSoft))
        },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EbookSettingsTab.entries.forEach { item ->
                    val active = item == tab
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier.clip(shape)
                            .background(if (active) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Elevated.copy(alpha = 0.55f))
                            .border(1.dp, if (active) HarborColors.Accent.copy(alpha = 0.55f) else HarborColors.EdgeSoft, shape)
                            .clickable { onTab(item) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(item.icon, null, tint = if (active) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(17.dp))
                        Text(item.label, color = if (active) HarborColors.Accent else HarborColors.InkMuted, fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft.copy(alpha = 0.6f)))
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)) {
                content()
            }
        }
    }
}

/** Read and Download side by side, and under them the four marks a book can carry. */
@Composable
private fun BookActions(book: Ebook, state: EbookState, busy: Boolean, onRead: () -> Unit, onDownload: () -> Unit, onAction: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (book.localFile != null || book.downloadUrl != null || book.hasReadingSource) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).height(50.dp).alpha(if (busy) 0.5f else 1f).clip(shape).background(HarborColors.Accent).clickable(enabled = !busy, onClick = onRead),
                horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                Text(if (state.positions.containsKey(book.id)) "Continue reading" else "Read now", color = MaterialTheme.colorScheme.onPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            val here = book.localFile != null
            // Once it's on this device, a check stands in the Download button's place.
            Box(Modifier.size(50.dp).clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape)
                .then(if (here) Modifier.semantics { contentDescription = app.harbor.android.i18n.I18n.tr("Downloaded") } else Modifier.clickable(enabled = !busy, onClick = onDownload)), contentAlignment = Alignment.Center) {
                Icon(if (here) Icons.Rounded.DownloadDone else Icons.Rounded.Download, if (here) null else "Download", tint = if (here) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(22.dp))
            }
        }
        val finished = state.positions[book.id]?.finished == true
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BookMark("Library", Icons.Rounded.Bookmark, Icons.Rounded.BookmarkBorder, book.id in state.library) { onAction("library") }
            BookMark("Favorite", Icons.Rounded.Favorite, Icons.Rounded.FavoriteBorder, book.id in state.favorites) { onAction("favorites") }
            BookMark("Read later", Icons.Rounded.WatchLater, Icons.Rounded.Schedule, book.id in state.readLater) { onAction("later") }
            BookMark(if (finished) "Read" else "Mark as read", Icons.Rounded.CheckCircle, Icons.Rounded.CheckCircleOutline, finished) { onAction("read") }
        }
    }
}

@Composable
private fun RowScope.BookMark(label: String, filled: androidx.compose.ui.graphics.vector.ImageVector, outline: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(HarborColors.Surface).border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.6f) else HarborColors.EdgeSoft, shape)
        .toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { onClick() }.padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(if (on) filled else outline, null, tint = if (on) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(22.dp))
        Text(label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** What the book is about: a library catalogue can list dozens, so the first few until asked for more. */
@Composable
private fun BookSubjects(subjects: List<String>) {
    var all by remember(subjects) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (if (all || subjects.size <= 6) subjects else subjects.take(5)).forEach { BookPill(it) }
        if (subjects.size > 6) BookPill(if (all) "Show less" else "+${subjects.size - 5}", accent = true) { all = !all }
    }
}

@Composable
private fun BookPill(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, accent: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(Modifier.clip(CircleShape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CircleShape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (icon != null) Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
        Text(label, color = if (accent) HarborColors.Accent else HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
