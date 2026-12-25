package app.harbor.android.ui.ebook

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.*
import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.MangaSourceKind
import app.harbor.android.ui.manga.BrowseDropdownTrigger
import app.harbor.android.ui.manga.SourcePickerSheet
import app.harbor.android.ui.manga.cloudflare.CloudflareButton
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.keepTallest
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Phone/tablet port of PC src/views/ebook.tsx. TV never registers or composes this destination. */
@Composable
fun EbookScreen(
    repository: Repository,
    onBack: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit = {},
) {
    if (Perf.isTv) return
    val owner = repository.activeProfile.collectAsState().value?.id ?: return
    // The page has no Surface around it: text and icons without a colour of their own came out black.
    androidx.compose.runtime.CompositionLocalProvider(LocalContentColor provides HarborColors.Ink) {
        key(owner) { EbookProfileScreen(repository, owner, onBack, onFullscreenChange) }
    }
}

@Composable
private fun EbookProfileScreen(
    repository: Repository,
    owner: String,
    onBack: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val client = remember(repository, owner) { EbookClient(context.applicationContext, repository, owner) }
    val state by repository.ebooks.collectAsState()
    val settings by repository.settings.collectAsState()
    val prefs = settings.ebookReader
    val pendingChallenge by EbookChallengeManager.pending.collectAsState()

    var selectedId by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var reading by rememberSaveable(owner) { mutableStateOf(false) }
    var subScreen by rememberSaveable(owner) { mutableStateOf("browse") } // "browse" | "collections" | "shelf"
    var sourcesOpen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var nytSnapshot by remember { mutableStateOf<EbookNytSnapshot?>(null) }
    val offered by EbookExtensions.stores.stores.collectAsState()
    LaunchedEffect(state.repoUrls) { EbookExtensions.stores.load(EbookExtensions.repositories(state)) }
    val pluginUpdates = remember(state.sources, state.repoUrls, offered) { EbookExtensions.updatesIn(state, offered) }
    // Cloudflare's banner shows here too: an eBook source may ask for the check.
    DisposableEffect(Unit) {
        app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open++
        onDispose { app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open-- }
    }
    val scope = rememberCoroutineScope()
    val catalog = rememberSaveable(owner, saver = CatalogMemory.Saver) { CatalogMemory() }
    val browseList = androidx.compose.foundation.lazy.rememberLazyListState()
    val collectionsList = androidx.compose.foundation.lazy.rememberLazyListState()
    val shelfList = androidx.compose.foundation.lazy.rememberLazyListState()

    // Hide left rail, top search bar, and phone tab bar while reader is open (mirrors PC setChromeHidden)
    LaunchedEffect(reading) {
        onFullscreenChange(reading)
    }
    DisposableEffect(Unit) {
        onDispose { onFullscreenChange(false) }
    }

    fun work(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = failure.message ?: "Could not load eBook"
            } finally {
                busy = false
            }
        }
    }

    fun open(book: Ebook) {
        work { client.remember(book); selectedId = book.id }
    }

    fun read(book: Ebook) {
        if (book.localFile == null && book.downloadUrl == null && !book.hasReadingSource) {
            open(book)
            return
        }
        work {
            client.remember(book)
            val saved = repository.ebooks.value.books.firstOrNull { it.id == book.id } ?: book
            if (!saved.hasReadingSource) client.prepare(saved)
            selectedId = book.id
            reading = true
        }
    }

    val selected = state.books.firstOrNull { it.id == selectedId }
    BackHandler(selectedId != null || subScreen != "browse") {
        when {
            reading -> reading = false
            selectedId != null -> selectedId = null
            subScreen != "browse" -> subScreen = "browse"
        }
    }

    // Flush AniList tracking + load NYT bestsellers + automatic 24h repository update check
    LaunchedEffect(owner, prefs.nytApiKey, prefs.autoCheckRepos) {
        try {
            client.flushTracking()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            /* Durable pending queue retried on next visit. */
        }
        nytSnapshot = runCatching { EbookMetadata.loadNytBestsellers(context, prefs.nytApiKey) }.getOrNull()
    }

    LaunchedEffect(owner, prefs.autoCheckRepos, state.repoUrls, state.sources.filter { it.kind == "plugin" }.map { it.location }) {
        if (!prefs.autoCheckRepos) return@LaunchedEffect
        while (true) {
            if (EbookExtensions.shouldAutoCheck(repository.ebooks.value, prefs)) {
                try {
                    EbookExtensions.stores.refresh(EbookExtensions.repositories(repository.ebooks.value))
                    client.change { it.copy(lastRepoCheckAt = System.currentTimeMillis()) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    /* Retry on the next interval. */
                }
            }
            delay(60_000)
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) work {
            for (uri in uris) {
                val parsed = EbookFiles.import(context, uri)
                client.remember(parsed.book)
                client.change { it.copy(library = it.library + parsed.book.id) }
            }
            // The page looks the same after an import: say where the book went.
            app.harbor.android.i18n.I18n.toast(context, app.harbor.android.i18n.I18n.tr(if (uris.size == 1) "Book added to your shelf" else "Books added to your shelf"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) work {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            client.scanFolder(uri, "Local eBooks")
        }
    }

    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (reading && selected != null) {
        // PC ebook-reader.tsx is a full-window layer (rail/top bar hidden via onFullscreenChange).
        EbookReader(repository, client, selected, onClose = { reading = false })
    } else pages.SaveableStateProvider("pages") {
        Column(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = HarborColors.Accent)
            // Animated nav page transition mirroring PC's 280ms slide/fade page navigation
            AnimatedContent(
                targetState = selectedId to subScreen,
                transitionSpec = {
                    val forward = targetState.first != null && initialState.first == null
                    (fadeIn(tween(260)) + slideInHorizontally(tween(280)) { if (forward) it / 8 else -it / 8 })
                        .togetherWith(fadeOut(tween(200)) + slideOutHorizontally(tween(220)) { if (forward) -it / 10 else it / 10 })
                },
                label = "ebook-page",
                modifier = Modifier.weight(1f),
            ) { (id, activeScreen) ->
                val detail = state.books.firstOrNull { it.id == id }
                if (detail != null) {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                            EbookBackPill("Back") { selectedId = null }
                        }
                        Box(Modifier.weight(1f)) {
                            EbookDetail(
                                book = detail,
                                state = state,
                                client = client,
                                googleBooksApiKey = prefs.googleBooksApiKey,
                                nytSnapshot = nytSnapshot,
                                titleLanguage = prefs.titleLanguage,
                                busy = busy,
                                onRead = {
                                    work {
                                        if (!detail.hasReadingSource) client.prepare(detail)
                                        reading = true
                                    }
                                },
                                onDownload = { work { client.download(detail) } },
                                onAction = { list -> work { client.toggle(detail, list) } },
                                onTrack = { status, chapters, volumes -> work { client.track(detail, status, chapters, volumes) } },
                                onOpen = ::open,
                                onError = { error = it },
                            )
                        }
                    }
                } else {
                    EbookCatalog(
                        memory = catalog,
                        list = if (activeScreen == "collections") collectionsList else if (activeScreen == "shelf") shelfList else browseList,
                        subScreen = activeScreen,
                        onSubScreen = { subScreen = it },
                        state = state,
                        client = client,
                        nytSnapshot = nytSnapshot,
                        pluginUpdatesCount = pluginUpdates.size,
                        titleLanguage = prefs.titleLanguage,
                        onTitleLanguageChange = { lang -> repository.updateSettings { it.copy(ebookReader = it.ebookReader.copy(titleLanguage = lang)) } },
                        onOpen = ::open,
                        onResume = ::read,
                        onImport = { importer.launch(EbookFiles.importMimeTypes) },
                        onSources = { sourcesOpen = true },
                    )
                }
            }
        }
    }

    if (sourcesOpen) {
        EbookSources(
            repository = repository,
            state = state,
            updates = pluginUpdates,
            busy = busy,
            onClose = { sourcesOpen = false },
            onAdd = { source ->
                work {
                    client.change { it.copy(sources = it.sources.filterNot { old -> old.id == source.id } + source) }
                }
            },
            onRemove = { source -> work { client.change { it.copy(sources = it.sources.filterNot { old -> old.id == source.id }) } } },
            onSaveRepo = { url -> work { client.change { it.copy(repoUrls = (it.repoUrls + url).distinct()) } } },
            onRemoveRepo = { url -> work { client.change { it.copy(repoUrls = it.repoUrls.filterNot { r -> r == url }) } } },
            onCheckUpdates = {
                work {
                    EbookExtensions.stores.refresh(EbookExtensions.repositories(repository.ebooks.value))
                    client.change { it.copy(lastRepoCheckAt = System.currentTimeMillis()) }
                }
            },
            onOpen = { source -> catalog.sourceId = source.id; catalog.page = 1; subScreen = "browse"; sourcesOpen = false },
            onImport = { importer.launch(EbookFiles.importMimeTypes) },
            onFolder = { folder.launch(null) },
            onRefresh = { source -> work { client.scanFolder(Uri.parse(source.location), source.name) } },
        )
    }

    if (!reading) pendingChallenge?.let { req -> EbookChallengeDialog(req) }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("eBooks") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun EbookBackPill(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(HarborColors.Canvas.copy(alpha = 0.5f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        Text(label, color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

/** An eBook source as the source button and its list show one. */
private fun sourceCard(source: EbookSource): MangaSource {
    val config = configOf(source)
    return MangaSource(
        source.id, source.name,
        baseUrl = when (source.kind) { "plugin" -> EbookExtensions.siteOf(config).orEmpty(); "html" -> config.str("baseUrl"); else -> "" },
        kind = when (source.kind) { "plugin" -> MangaSourceKind.PLUGIN; "html" -> MangaSourceKind.HTML; else -> MangaSourceKind.LOCAL },
        lang = config.str("lang").ifBlank { "all" },
        iconUrl = when (source.kind) {
            "gutendex" -> "file:///android_asset/ebook/gutenberg.png"
            "openlibrary", "anilist" -> "file:///android_asset/ebook/${source.kind}.png"
            else -> config.str("icon").ifBlank { null }
        },
    )
}

private fun blockedBySite(error: String?) = error != null && (error.contains("cloudflare", true) || Regex("""\b(403|503)\b""").containsMatchIn(error))

/** What the catalog shows and where you are in it. Kept outside its pages, so coming back from a book finds it as you left it. */
private class CatalogMemory(saved: List<String> = emptyList()) {
    var shelfTab by mutableStateOf(saved.getOrElse(0) { "Shelf" })
    var query by mutableStateOf(saved.getOrElse(1) { "" })
    var sourceId by mutableStateOf(saved.getOrElse(2) { "" })
    var categoryGroup by mutableStateOf(saved.getOrElse(3) { "All" })
    var category by mutableStateOf(saved.getOrElse(4) { "" })
    var statusFilter by mutableStateOf(saved.getOrElse(5) { "any" })
    var language by mutableStateOf(saved.getOrElse(6) { "any" })
    var sort by mutableStateOf(saved.getOrElse(7) { "popular" })
    var activeSubject by mutableStateOf(saved.getOrElse(8) { "" })
    var page by mutableIntStateOf(1)
    var books by mutableStateOf<List<Ebook>>(emptyList())
    var hasMore by mutableStateOf(true)
    /** The source, search, filters and page [books] answers, so the same question isn't asked again. */
    var loaded: List<Any?>? = null
    var subjectBooks by mutableStateOf<List<Ebook>>(emptyList())
    var subjectLoaded = ""

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<CatalogMemory, String>(
            save = { listOf(it.shelfTab, it.query, it.sourceId, it.categoryGroup, it.category, it.statusFilter, it.language, it.sort, it.activeSubject) },
            restore = { CatalogMemory(it) },
        )
    }
}

/** Mirrors PC src/views/ebook.tsx browse / collections / shelf screens. */
@Composable
private fun EbookCatalog(
    memory: CatalogMemory,
    list: androidx.compose.foundation.lazy.LazyListState,
    subScreen: String,
    onSubScreen: (String) -> Unit,
    state: EbookState,
    client: EbookClient,
    nytSnapshot: EbookNytSnapshot?,
    pluginUpdatesCount: Int,
    titleLanguage: String,
    onTitleLanguageChange: (String) -> Unit,
    onOpen: (Ebook) -> Unit,
    onResume: (Ebook) -> Unit,
    onImport: () -> Unit,
    onSources: () -> Unit,
) {
    var shelfTab by memory::shelfTab
    var query by memory::query
    var sourceId by memory::sourceId
    var categoryGroup by memory::categoryGroup
    var category by memory::category
    var statusFilter by memory::statusFilter
    var language by memory::language
    var sort by memory::sort
    var page by memory::page
    var books by memory::books
    var subjectBooks by memory::subjectBooks
    var activeSubject by memory::activeSubject
    var hasMore by memory::hasMore
    var subjectLoading by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var showingSaved by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var actionBook by remember { mutableStateOf<Ebook?>(null) }
    val actionScope = rememberCoroutineScope()
    var retry by remember { mutableIntStateOf(0) }
    val sources = state.sources.filter { it.enabled }
    val source = sources.firstOrNull { it.id == sourceId } ?: sources.firstOrNull()
    val barInset = LocalBarInset.current

    LaunchedEffect(query, source, category, language, statusFilter, sort, subScreen, shelfTab, retry, page) {
        if (subScreen == "shelf" && shelfTab == "AniList") {
            loading = true
            try {
                client.syncReadingList()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = failure.message
            } finally {
                loading = false
            }
            return@LaunchedEffect
        }
        if (subScreen != "browse") return@LaunchedEffect
        if (source == null) {
            books = emptyList()
            memory.loaded = null
            return@LaunchedEffect
        }
        val asked = listOf(query, source, category, language, statusFilter, sort, page)
        if (memory.loaded == asked) return@LaunchedEffect
        val frontPage = page == 1 && query.isBlank() && category.isBlank() && language == "any" && statusFilter == "any" && sort == "popular"
        error = null
        showingSaved = false
        loading = true
        try {
            if (frontPage) client.savedCatalog(source).takeIf { it.isNotEmpty() }?.let { books = it; showingSaved = true }
            delay(if (query.isNotBlank()) app.harbor.android.ui.TYPING_PAUSE else 0)
            val langArg = when (language) { "any" -> ""; "chinese" -> "zh"; "korean" -> "ko"; "japanese" -> "ja"; else -> language }
            // Gutendex and other public catalogs answer 5xx when busy: retry twice before showing an error.
            var attempt = 0
            var fetched = runCatching { client.catalog(source, query, page, category, langArg, if (page == 1) 0 else books.size, if (statusFilter != "any") "status:$statusFilter" else "sort:$sort") }
            while (fetched.isFailure) {
                val failure = fetched.exceptionOrNull()!!
                if (failure is CancellationException) throw failure
                val busy = failure is java.io.IOException || Regex("""HTTP 5\d\d""").containsMatchIn(failure.message.orEmpty())
                if (!busy || attempt >= 2) throw if (busy) Exception("${source.name} is busy right now. Try again in a moment.", failure) else failure
                attempt++
                delay(1500L * attempt)
                fetched = runCatching { client.catalog(source, query, page, category, langArg, if (page == 1) 0 else books.size, if (statusFilter != "any") "status:$statusFilter" else "sort:$sort") }
            }
            val result = fetched.getOrThrow()
            books = if (page == 1) result.distinctBy { it.id } else (books + result).distinctBy { it.id }
            hasMore = result.isNotEmpty()
            memory.loaded = asked
            if (frontPage && result.isNotEmpty() && source.kind != "local") client.saveCatalog(source, books)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            // A busy source still has the books it showed last time.
            if (!showingSaved) {
                if (page == 1) books = emptyList()
                error = failure.message ?: "Could not load eBooks"
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(activeSubject) {
        if (activeSubject.isBlank()) {
            subjectBooks = emptyList()
            memory.subjectLoaded = ""
            return@LaunchedEffect
        }
        if (memory.subjectLoaded == activeSubject) return@LaunchedEffect
        subjectLoading = true
        subjectBooks = emptyList()
        subjectBooks = runCatching { EbookMetadata.browseSubject(activeSubject) }.getOrDefault(emptyList())
        if (subjectBooks.isNotEmpty()) memory.subjectLoaded = activeSubject
        subjectLoading = false
    }

    val nytPrimary = remember(nytSnapshot) { EbookMetadata.nytList(nytSnapshot) }
    val nytItems = remember(nytPrimary, state.books, books) { EbookMetadata.nytRailItems(nytPrimary, state.books + books) }
    val awardCollections = remember(state.books, books) { EbookMetadata.buildAwardCollections((state.books + books).distinctBy { it.id }) }
    val savedShelf = remember(state.books, state.library) { state.books.filter { it.id in state.library } }
    val favoriteBooks = remember(state.books, state.favorites) { state.books.filter { it.id in state.favorites } }
    val resumeBooks = remember(state.books, state.positions) {
        state.books.filter { state.positions[it.id]?.let { p -> !p.finished && p.updatedAt > 0 } == true }
            .sortedByDescending { state.positions[it.id]?.updatedAt }
    }

    val availableCategories = remember(categoryGroup) {
        listOf("") + when (categoryGroup) {
            "Fiction" -> (EbookMetadata.CATEGORIES["Fiction"].orEmpty() + EbookMetadata.FILTER_GENRES).distinct()
            "Non-fiction" -> EbookMetadata.CATEGORIES["Non-fiction"].orEmpty()
            else -> (EbookMetadata.CATEGORIES.values.flatten() + EbookMetadata.FILTER_GENRES).distinct()
        }
    }

    // ---- Collections Sub-Screen (mirrors PC src/views/ebook.tsx screen === "collections") ----
    if (subScreen == "collections") {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(), list,
            contentPadding = PaddingValues(top = 12.dp, bottom = barInset + 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    EbookBackPill("Back") { onSubScreen("browse") }
                    Text("Collections", color = HarborColors.Ink, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // Author Universes
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Author universes", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(EbookMetadata.UNIVERSES, key = { it.id }) { universe ->
                            Box(
                                Modifier
                                    .width(176.dp)
                                    .height(82.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.linearGradient(listOf(HarborColors.Elevated, HarborColors.Surface)))
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                                    .clickable {
                                        val hit = EbookMetadata.findUniverseMatch(universe, state.books + books)
                                        if (hit != null) onOpen(hit)
                                        else {
                                            query = universe.query
                                            onSubScreen("browse")
                                            page = 1
                                        }
                                    },
                            ) {
                                if (!universe.backdrop.isNullOrBlank()) {
                                    AsyncImage(universe.backdrop, universe.name, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.35f)
                                }
                                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))))
                                NameText(
                                    universe.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = HarborColors.Ink,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                                )
                            }
                        }
                    }
                }
            }
            // Subject Collections
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Subject collections", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val subjects = listOf("Fantasy", "Science fiction", "Mystery", "History", "Philosophy", "Biography", "Psychology", "Horror", "Romance")
                        items(subjects) { subj ->
                            val selected = activeSubject == subj
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) HarborColors.Ink else HarborColors.Elevated.copy(alpha = 0.42f))
                                    .border(1.dp, if (selected) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(50))
                                    .clickable { activeSubject = if (activeSubject == subj) "" else subj }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(subj, color = if (selected) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (subjectBooks.isNotEmpty()) {
                        BookRail(activeSubject, "Open Library subject collection", subjectBooks, state, titleLanguage, onLongPress = { actionBook = it }, onClick = onOpen)
                    } else if (activeSubject.isNotBlank()) {
                        // Open Library takes a few seconds per subject; without feedback a tapped chip looked broken.
                        Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                            if (subjectLoading) androidx.compose.material3.CircularProgressIndicator(color = HarborColors.Accent, modifier = Modifier.size(28.dp))
                            else Text("No books found for $activeSubject.", color = HarborColors.InkSubtle, fontSize = 14.sp)
                        }
                    }
                }
            }
            // Award Winners
            if (awardCollections.isNotEmpty()) {
                item {
                    Text("Award Winners", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp))
                }
                awardCollections.forEach { collection ->
                    item(key = collection.id) {
                        BookRail(collection.name, collection.subtitle, collection.books, state, titleLanguage, onLongPress = { actionBook = it }, onClick = onOpen)
                    }
                }
            }
        }
        return
    }

    // ---- Shelf Sub-Screen (mirrors PC src/views/ebook.tsx screen === "shelf") ----
    if (subScreen == "shelf") {
        val shelfItems = when (shelfTab) {
            "Shelf" -> savedShelf
            "Favorites" -> favoriteBooks
            "Read later" -> state.books.filter { it.id in state.readLater }
            "Downloads" -> state.books.filter { it.localFile != null }
            "AniList" -> state.books.filter { it.id in state.tracking }
            else -> savedShelf
        }
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
            val cols = (maxWidth.value / 156).toInt().coerceIn(2, 6)
            LazyColumn(
                Modifier.fillMaxSize(), list,
                contentPadding = PaddingValues(top = 12.dp, bottom = barInset + 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item {
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        EbookBackPill("Back") { onSubScreen("browse") }
                        Text("Shelf", color = HarborColors.Ink, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (savedShelf.size == 1) "1 book saved to your shelf"
                            else if (savedShelf.isNotEmpty()) "${savedShelf.size} books saved to your shelf"
                            else "Books you add to your shelf will appear here.",
                            color = HarborColors.InkMuted,
                            fontSize = 13.5.sp,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf("Shelf", "Favorites", "Read later", "Downloads", "AniList")) { tabName ->
                                val selected = shelfTab == tabName
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (selected) HarborColors.Accent else HarborColors.Elevated.copy(alpha = 0.42f))
                                        .border(1.dp, if (selected) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(50))
                                        .clickable { shelfTab = tabName }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                ) {
                                    Text(tabName, color = if (selected) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                if (shelfItems.isEmpty()) {
                    item {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .height(260.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(HarborColors.Elevated.copy(alpha = 0.22f))
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(22.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(HarborColors.Elevated)
                                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.LocalLibrary, null, tint = HarborColors.Accent, modifier = Modifier.size(26.dp))
                                }
                                Text("Your shelf is waiting", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Long-press any eBook to open the wheel menu and choose Add to Shelf.",
                                    color = HarborColors.InkMuted,
                                    fontSize = 13.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(shelfItems.chunked(cols)) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            row.forEach { book ->
                                BookCard(book, state, titleLanguage, Modifier.weight(1f), onLongPress = { actionBook = book }) { onOpen(book) }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        return
    }

    // ---- Main Browse / Home Screen (mirrors PC src/views/ebook.tsx) ----
    val filters = EbookBrowseFilters(statusFilter, language, sort, categoryGroup, category, titleLanguage)
    val visible = remember(books, filters) { EbookMetadata.applyBrowseFilters(books, filters) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 620.dp
        val columns = (maxWidth.value / 156).toInt().coerceIn(2, 8)
        val rows = remember(visible, columns) { visible.chunked(columns) }
        LazyColumn(
            Modifier.fillMaxSize(), list,
            contentPadding = PaddingValues(bottom = barInset + 36.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            // 1. Full-bleed eBook Showcase Hero (mirrors PC EBookLibraryHero)
            if (query.isBlank()) {
                item {
                    val heroPool = nytItems.filter { it.cover != null }.take(5).ifEmpty { books.take(5) }
                    EbookHeroShowcase(heroPool, nytSnapshot, titleLanguage, onOpen, onSources)
                }

                // 2. Favorites rail (mirrors PC ebook.tsx)
                if (favoriteBooks.isNotEmpty()) {
                    item {
                        BookRail("Favorites", "Stories you love", favoriteBooks, state, titleLanguage, onLongPress = { actionBook = it }, onClick = onOpen)
                    }
                }

                // 3. Continue your bookmarks rail (mirrors PC ebook.tsx)
                if (resumeBooks.isNotEmpty()) {
                    item {
                        BookRail("Continue your bookmarks", "Resume from your saved reading position", resumeBooks, state, titleLanguage, onLongPress = { actionBook = it }, onClick = onResume)
                    }
                }

                // 4. New York Times Bestsellers rail (mirrors PC ebook.tsx)
                if (nytItems.isNotEmpty()) {
                    item {
                        BookRail(
                            title = nytPrimary?.displayName ?: "New York Times Bestsellers",
                            subtitle = EbookMetadata.NYT_ATTRIBUTION,
                            books = nytItems,
                            state = state,
                            titleLanguage = titleLanguage,
                            onLongPress = { actionBook = it },
                            onClick = onOpen,
                        )
                    }
                }

                // 5. Popular eBooks rail (mirrors PC ebook.tsx)
                if (books.isNotEmpty()) {
                    item {
                        BookRail(
                            title = "Popular eBooks",
                            subtitle = "Popular titles from the installed source",
                            books = books.take(20),
                            state = state,
                            titleLanguage = titleLanguage,
                            onLongPress = { actionBook = it },
                            onClick = onOpen,
                        )
                    }
                }

                // 6. Collections & Shelf CTA cards (mirrors PC src/views/ebook.tsx)
                item {
                    val colCovers = remember(awardCollections, books) {
                        (awardCollections.flatMap { it.books } + books).mapNotNull { it.cover }.distinct().take(3)
                    }
                    val shelfCovers = remember(savedShelf) { savedShelf.mapNotNull { it.cover }.take(4) }
                    if (wide) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            EbookCollectionsCta(colCovers, Modifier.weight(1f)) { onSubScreen("collections") }
                            EbookShelfCta(shelfCovers, savedShelf.size, Modifier.weight(1f)) { onSubScreen("shelf") }
                        }
                    } else {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            EbookCollectionsCta(colCovers, Modifier.fillMaxWidth()) { onSubScreen("collections") }
                            EbookShelfCta(shelfCovers, savedShelf.size, Modifier.fillMaxWidth()) { onSubScreen("shelf") }
                        }
                    }
                }
            }

            // 7. Browse eBooks header + search + source chips + filters + toolbar (mirrors PC src/views/ebook.tsx)
            // Keyed: the rails above it leave while searching, and the box being typed in has to stay put.
            item(key = "browse") {
                // First on the page while searching: clear of the clock and the app's own search button.
                val top = if (query.isBlank()) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = top), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Browse eBooks", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (pluginUpdatesCount > 0) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(HarborColors.Accent.copy(alpha = 0.18f))
                                        .border(1.dp, HarborColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                                        .clickable(onClick = onSources)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text("$pluginUpdatesCount update${if (pluginUpdatesCount == 1) "" else "s"}", color = HarborColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            EbookToolButton(Icons.Rounded.FileUpload, "Import eBook", onImport)
                            EbookToolButton(Icons.Rounded.Settings, "Manage sources", onSources)
                        }
                    }

                    // Search bar
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(HarborColors.Elevated.copy(alpha = 0.45f))
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("Search eBooks", color = HarborColors.InkSubtle, fontSize = 14.sp, maxLines = 1)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = {
                                    if (query.isBlank() && it.isNotBlank()) actionScope.launch { list.scrollToItem(0) }
                                    query = it; page = 1
                                },
                                singleLine = true,
                                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp),
                                cursorBrush = SolidColor(HarborColors.Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = HarborColors.InkMuted,
                                modifier = Modifier.size(18.dp).clickable { query = ""; page = 1 },
                            )
                        }
                    }

                    // The source and its site's check, as on Manga (the user's pick)
                    if (source != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // A site can come from the saved stores, read a moment after the app starts.
                        val stores by EbookExtensions.stores.stores.collectAsState()
                        val cards = remember(sources, stores) { sources.map(::sourceCard) }
                        val chosen = cards.first { it.id == source.id }
                        var picking by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f)) {
                            BrowseDropdownTrigger(Icons.Rounded.Public, chosen.name, chosen, fill = true) { picking = true }
                            if (picking) SourcePickerSheet("Sources", null, Icons.Rounded.Public, cards, chosen.id, onClose = { picking = false }) { id -> if (id != null) { sourceId = id; page = 1 } }
                        }
                        val context = LocalContext.current
                        CloudflareButton(chosen, cards, blocked = { error != null && blockedBySite(error) }, onPassed = { memory.loaded = null; page = 1; retry++ }) { ebookSite(context, source, it.baseUrl) }
                    }

                    // Browse filter dropdowns (Type, Genre, Status, Language, Sort, Titles)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Choice("Type", categoryGroup, listOf("All", "Fiction", "Non-fiction")) { categoryGroup = it; category = ""; page = 1 } }
                        item { Choice("Genre", category, availableCategories) { category = it; page = 1 } }
                        item { Choice("Status", statusFilter, listOf("any", "ongoing", "completed", "hiatus")) { statusFilter = it; page = 1 } }
                        item { Choice("Language", language, listOf("any", "chinese", "korean", "japanese", "en", "ar", "fr", "de", "es", "it", "pt", "ja", "zh")) { language = it; page = 1 } }
                        item { Choice("Sort", sort, listOf("popular", "trending", "rating", "chapters", "name")) { sort = it; page = 1 } }
                        item { Choice("Titles", titleLanguage, listOf("auto", "en", "ar", "original")) { onTitleLanguageChange(it) } }
                    }

                    if (source == null) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(HarborColors.Surface)
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Add a source to start reading.", color = HarborColors.InkMuted, fontSize = 14.sp)
                            Button(
                                onClick = onSources,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Accent, contentColor = Color(0xFF1A1206)),
                            ) { Text("Set up eBooks", fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }

            if (loading && page == 1 && !showingSaved) item { Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent) } }
            error?.let { message ->
                item {
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        Text(message, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { retry++ }) { Text("Retry") }
                    }
                }
            }
            if (!loading && error == null && visible.isEmpty() && source != null) item { Text("No eBooks found.", modifier = Modifier.padding(24.dp), color = HarborColors.InkMuted) }

            items(rows, key = { "row:" + it.first().id }, contentType = { "books" }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { book ->
                        BookCard(book, state, titleLanguage, Modifier.weight(1f), onLongPress = { actionBook = book }) { onOpen(book) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            if (hasMore && books.isNotEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { page++ }, enabled = !loading) { Text(if (loading) "Loading…" else "Load more", color = HarborColors.Accent) }
                    }
                }
            }
        }
    }

    actionBook?.let { book ->
        EbookWheel(
            book,
            state,
            onClose = { actionBook = null },
            onRead = { actionBook = null; onResume(book) },
            onDetails = { actionBook = null; onOpen(book) },
            onAction = { action ->
                actionScope.launch {
                    try {
                        if (action == "download") client.download(book) else client.toggle(book, action)
                        actionBook = null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        error = failure.message
                        actionBook = null
                    }
                }
            },
        )
    }
}

@Composable
private fun EbookToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
    }
}

/** Mirrors PC src/views/ebook.tsx Collections CTA card */
@Composable
private fun EbookCollectionsCta(covers: List<String>, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 80.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(56.dp).height(44.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(26.dp).height(38.dp)
                    .offset(x = (-10).dp)
                    .graphicsLayer { rotationZ = -18f }
                    .clip(RoundedCornerShape(5.dp))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp)),
            ) {
                covers.getOrNull(1)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Box(
                Modifier
                    .width(26.dp).height(38.dp)
                    .offset(x = 10.dp)
                    .graphicsLayer { rotationZ = 18f }
                    .clip(RoundedCornerShape(5.dp))
                    .background(HarborColors.Raised)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp)),
            ) {
                covers.getOrNull(2)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Box(
                Modifier
                    .width(26.dp).height(38.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Brush.linearGradient(listOf(HarborColors.Accent, HarborColors.Accent.copy(alpha = 0.6f))))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(5.dp)),
            ) {
                covers.getOrNull(0)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Collections", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("Shelves built from your installed source catalog", color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}

/** Mirrors PC src/views/ebook.tsx Shelf CTA card (4 spines standing on an accent shelf bar) */
@Composable
private fun EbookShelfCta(covers: List<String>, savedCount: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 80.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(56.dp).height(44.dp)) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                (0..3).forEach { i ->
                    Box(
                        Modifier
                            .width(if (i % 2 == 1) 11.dp else 13.dp)
                            .height(if (i % 2 == 1) 32.dp else 36.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(HarborColors.Raised)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(3.dp)),
                    ) {
                        covers.getOrNull(i)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(HarborColors.Accent),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Shelf", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                if (savedCount == 1) "1 book saved" else if (savedCount > 0) "$savedCount books saved" else "Books you save will appear here",
                color = HarborColors.InkMuted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun BookRail(
    title: String,
    subtitle: String?,
    books: List<Ebook>,
    state: EbookState,
    titleLanguage: String,
    onLongPress: (Ebook) -> Unit,
    onClick: (Ebook) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 12.sp, color = HarborColors.InkSubtle)
        }
        LazyRow(Modifier.keepTallest(), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(books.distinctBy { it.id }, key = { it.id }) { book ->
                BookCard(book, state, titleLanguage, Modifier.width(136.dp), onLongPress = { onLongPress(book) }) { onClick(book) }
            }
        }
    }
}

@Composable
internal fun Cover(book: Ebook, modifier: Modifier = Modifier) {
    Book3DCard(book = book, modifier = modifier)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BookCard(
    book: Ebook,
    state: EbookState,
    titleLanguage: String,
    modifier: Modifier,
    onLongPress: () -> Unit,
    onOpen: () -> Unit,
) {
    val displayTitle = EbookMetadata.ebookTitleForLanguage(book, titleLanguage)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(modifier.combinedClickable(interactionSource = interaction, indication = null, onClick = onOpen, onLongClick = onLongPress), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Book3DCard(book = book, titleLanguage = titleLanguage, interactionSource = interaction)
        NameText(displayTitle, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.authors.isNotEmpty()) {
            Text(book.authors.joinToString(", "), fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (book.id in state.favorites) Icon(Icons.Rounded.Favorite, "Favorite", Modifier.size(14.dp), tint = HarborColors.Accent)
        state.positions[book.id]?.let { position ->
            if (position.finished) Text("Read", fontSize = 11.sp, color = HarborColors.Accent)
            else Text("Chapter ${position.chapter + 1} · ${(position.progress * 100).toInt()}%", fontSize = 11.sp, color = HarborColors.InkSubtle)
        }
    }
}

/** True inside the phone's reading-settings sheet, where a choice shows as a list instead of a dropdown. */
internal val LocalChoiceList = androidx.compose.runtime.compositionLocalOf { false }

/** True in the wide reading-settings panel, where the choices are side by side. */
internal val LocalChoiceButtons = androidx.compose.runtime.compositionLocalOf { false }

@Composable
internal fun Choice(label: String, value: String, options: List<String>, pictures: Boolean = false, onSelect: (String) -> Unit) {
    if (LocalChoiceButtons.current && options.size <= 8) return ChoiceButtons(label, value, options, pictures, onSelect)
    if (LocalChoiceList.current) {
        // In the phone sheet: the choices in sight as a list, a check on the current one.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Elevated.copy(alpha = 0.45f)).border(1.dp, HarborColors.EdgeSoft, shape)) {
                options.forEach { option ->
                    val selected = option == value
                    Row(
                        Modifier.fillMaxWidth().height(48.dp)
                            .background(if (selected) HarborColors.Accent.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onSelect(option) }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (pictures) Box(Modifier.width(46.dp)) { ChoicePicture(option) }
                        Text(choiceLabel(option), color = if (selected) HarborColors.Accent else HarborColors.Ink, fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (selected) Icon(androidx.compose.material.icons.Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HarborColors.Elevated.copy(alpha = 0.42f))
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("${app.harbor.android.i18n.I18n.tr(label)}: ${app.harbor.android.i18n.I18n.tr(choiceLabel(value))}", color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Icon(Icons.Rounded.ExpandMore, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded, { expanded = false }, containerColor = HarborColors.Raised) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(choiceLabel(option), color = HarborColors.Ink) },
                    onClick = { expanded = false; onSelect(option) },
                )
            }
        }
    }
}

internal fun choiceLabel(value: String): String = when (value) {
    "", "any" -> "Any"
    "harbor" -> "Harbor Reader"
    "book" -> "Book View"
    "literary" -> "Literary"
    "arabic" -> "Arabic"
    "classic" -> "Classic"
    "system" -> "System"
    "custom" -> "Custom"
    "dark" -> "Dark"
    "dim" -> "Dim"
    "light" -> app.harbor.android.i18n.I18n.sense("Light", "colour")
    "auto" -> "Auto"
    "ltr" -> "LTR"
    "rtl" -> "RTL"
    "en" -> "English"
    "ar" -> "Arabic"
    "original" -> "Original"
    "page" -> "Fit page"
    "width" -> "Fit width"
    "popular" -> "Popular"
    "trending" -> "Trending"
    "rating" -> "Rating"
    "chapters" -> "Chapters"
    "name" -> "Name"
    "ongoing" -> "Ongoing"
    "completed" -> "Completed"
    "hiatus" -> "Hiatus"
    "chinese" -> "Chinese"
    "korean" -> "Korean"
    "japanese" -> "Japanese"
    "PLANNING" -> "Plan to read"
    "CURRENT" -> "Reading"
    "COMPLETED" -> "Completed"
    "REPEATING" -> "Rereading"
    "PAUSED" -> "On hold"
    "DROPPED" -> "Dropped"
    else -> value
}
