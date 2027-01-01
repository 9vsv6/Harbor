// Mirrors PC src/views/manga.tsx: top-level state machine for Harbor's Manga section.
// Phones and tablets ONLY (never shown on Android TV / Perf.isTv).
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glass
import androidx.lifecycle.repeatOnLifecycle
import app.harbor.android.ui.theme.harborPage
import androidx.compose.runtime.mutableIntStateOf
import eu.kanade.tachiyomi.source.model.FilterList
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Repository
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaCompletionContext
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.suwayomi.SuwayomiProvider
import app.harbor.android.data.manga.suwayomi.SuwayomiServers
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.isConfidentTitleMatch
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.data.manga.mangaCompletionContext
import app.harbor.android.ui.follow
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import app.harbor.android.ui.PhoneTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface MangaScreenMode {
    data object Browse : MangaScreenMode
    data object Library : MangaScreenMode
    data object Collections : MangaScreenMode
    data object Universes : MangaScreenMode
    data object Sources : MangaScreenMode
    data object Downloads : MangaScreenMode
    data class Detail(val mangaId: String) : MangaScreenMode
    data class Reader(
        val manga: MangaSummary,
        val chapters: List<MangaChapter>,
        val index: Int,
        val startPage: Int,
        val completionContext: MangaCompletionContext? = null,
    ) : MangaScreenMode
}

@Composable
fun MangaRootScreen(
    repository: Repository,
    wide: Boolean,
    onFullscreenChange: (Boolean) -> Unit = {},
    onOpenTitle: (app.harbor.android.data.Meta) -> Unit = {},
) {
    // Hard guard: Manga is strictly phones & tablets only.
    if (app.harbor.android.perf.Perf.isTv) return
    // Cloudflare's banner only shows while you're in Manga (the user's pick).
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open++
        onDispose { app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open-- }
    }

    // Once a day at most, quietly: the Extensions button then says how many have a newer version.
    LaunchedEffect(Unit) { app.harbor.android.data.manga.MangaCatalogs.lookForUpdates() }
    val problems by MangaApi.problems.collectAsState()

    val scope = rememberCoroutineScope()
    val trackers by repository.trackers.collectAsState()
    // Issues finished offline go out now.
    LaunchedEffect(trackers.metron?.token) { trackers.metron?.let(app.harbor.android.data.manga.MetronSync::send) }
    val progressList by MangaState.progress.collectAsState()
    // A Suwayomi server and, after it, the one of its sources that's listed, or its library.
    val picked by MangaSources.activeSourceId.collectAsState()
    val activeSourceId = picked.substringBefore(SuwayomiServers.SHELF)
    val shelf = picked.substringAfter(SuwayomiServers.SHELF, "").ifEmpty { null }
    val sourcesRevision by MangaSources.revision.collectAsState()
    val syncToast by MangaState.syncToast.collectAsState()

    // The pages opened, the one showing last. Each keeps its place, so going back finds it as it was left.
    // Leaving for a manga's anime keeps the mangas opened, so Back returns to the one you came from.
    var leftAt by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    val trail = remember {
        mutableStateListOf<MangaScreenMode>(MangaScreenMode.Browse).apply { leftAt?.forEach { add(MangaScreenMode.Detail(it)) } }
    }
    LaunchedEffect(Unit) { leftAt = null }
    val mode = trail.last()
    val pages = rememberSaveableStateHolder()
    val browseList = rememberLazyListState()
    fun pageKey(at: Int) = "$at:" + when (val page = trail[at]) {
        is MangaScreenMode.Detail -> page.mangaId
        else -> page::class.java.simpleName
    }
    // A second tap on the same thing opens it once.
    fun go(page: MangaScreenMode) { if (trail.last() != page) trail.add(page) }
    fun back() {
        if (trail.size == 1) return
        pages.removeState(pageKey(trail.lastIndex))
        trail.removeAt(trail.lastIndex)
    }
    var query by remember { mutableStateOf("") }
    // The rows above the search box go away while searching: the list is told where to stay, or the box would leave the screen.
    val beforeSearch = remember { intArrayOf(0, 0) }
    fun type(text: String) {
        if (query.isBlank() && text.isNotBlank()) {
            beforeSearch[0] = browseList.firstVisibleItemIndex
            beforeSearch[1] = browseList.firstVisibleItemScrollOffset
            browseList.requestScrollToItem(0)
        } else if (query.isNotBlank() && text.isBlank()) {
            browseList.requestScrollToItem(beforeSearch[0], beforeSearch[1])
        }
        query = text
    }

    var items by remember { mutableStateOf<List<MangaSummary>>(emptyList()) }
    var popularItems by remember { mutableStateOf<List<MangaSummary>>(emptyList()) }
    var searchGroups by remember { mutableStateOf<List<MangaApi.SearchGroup>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    // Further pages, as Mihon loads them: one more each time the end of the grid comes into view.
    var pagesLoaded by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var listRequest by remember { mutableIntStateOf(0) }

    val hasSources = remember(sourcesRevision) { MangaSources.hasAnySource() }

    // Hide left rail, top search bar, and phone tab bar while reader is open (mirrors PC setChromeHidden)
    LaunchedEffect(mode) {
        onFullscreenChange(mode is MangaScreenMode.Reader)
    }
    DisposableEffect(Unit) {
        onDispose { onFullscreenChange(false) }
    }

    LaunchedEffect(syncToast) {
        if (syncToast != null) {
            delay(3200)
            MangaState.emitToast(null)
        }
    }

    // Another source starts again at what's popular, without the last one's filters.
    var listing by remember(picked) { mutableStateOf("popular") }
    var statusFilter by remember(picked) { mutableStateOf("all") }
    // The sheet's filters (null until they're there) and the ones the list was asked for with.
    var filters by remember(activeSourceId, sourcesRevision) { mutableStateOf<FilterList?>(null) }
    var applied by remember(picked, sourcesRevision) { mutableStateOf<FilterList?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    var filtersOpen by remember { mutableStateOf(false) }
    // A whole Suwayomi server, opened from its card: its library and extensions on a row each.
    var shelves by remember(activeSourceId) { mutableStateOf<SuwayomiProvider.Shelves?>(null) }
    var readingShelves by remember(activeSourceId) { mutableStateOf(false) }
    val libraryChanges by SuwayomiServers.libraryChanges.collectAsState()
    val serverSources by SuwayomiServers.sources.collectAsState()
    LaunchedEffect(sourcesRevision, asked) { withContext(Dispatchers.IO) { SuwayomiServers.readSources() } }
    // What you read on a server in another app, each time Harbor comes back to the front too.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(sourcesRevision, asked, owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { withContext(Dispatchers.IO) { SuwayomiServers.readHistory() } }
    }
    // The extension picked was removed on its server.
    LaunchedEffect(picked, serverSources) {
        val its = serverSources[activeSourceId].orEmpty()
        if (shelf != null && shelf != LIBRARY_SHELF && its.isNotEmpty() && its.none { it.id == shelf }) MangaSources.setActiveSource(MangaSources.ALL_SOURCE_ID)
    }
    LaunchedEffect(activeSourceId, shelf == null || shelf == LIBRARY_SHELF, sourcesRevision, asked, libraryChanges) {
        if (shelf != null && shelf != LIBRARY_SHELF) return@LaunchedEffect
        readingShelves = true
        MangaApi.shelves(activeSourceId)?.let { shelves = it }
        readingShelves = false
    }
    val favorites by MangaState.favorites.collectAsState()
    val serverLibrary = remember(shelves, favorites) {
        shelves?.let { s -> (s.library + favorites.filter { it.sourceId == activeSourceId }.mapNotNull { MangaState.savedSummary(it.id) }).distinctBy { it.id } }.orEmpty()
    }
    val hasLatest = remember(picked, sourcesRevision, serverSources) {
        MangaApi.hasLatest(activeSourceId) && (shelf == null || serverSources[activeSourceId]?.firstOrNull { it.id == shelf }?.supportsLatest == true)
    }
    val shelfRows = remember(activeSourceId, sourcesRevision, listing, asked) { mutableStateMapOf<String, List<MangaSummary>?>() }
    LaunchedEffect(filtersOpen, filters, activeSourceId) { if (filtersOpen && filters == null) filters = MangaApi.filters(activeSourceId) }

    LaunchedEffect(activeSourceId, query, sourcesRevision, listing, applied, asked, shelf) {
        if (!MangaSources.hasAnySource()) {
            items = emptyList()
            popularItems = emptyList()
            searchGroups = emptyList()
            return@LaunchedEffect
        }
        val q = query.trim()
        // Debounce typing: a search per keystroke hammers every source and races the text field.
        if (q.isNotEmpty()) delay(app.harbor.android.ui.TYPING_PAUSE)
        loading = true
        listRequest++
        pagesLoaded = 1
        hasMore = false
        loadingMore = false
        val at = shelf
        if (at == LIBRARY_SHELF) {
            // Listed from what's already here.
            searchGroups = emptyList()
            items = emptyList()
        } else if (q.isNotEmpty() && activeSourceId == MangaSources.ALL_SOURCE_ID) {
            searchGroups = MangaApi.searchGrouped(q)
            items = searchGroups.flatMap { it.items }
        } else {
            searchGroups = emptyList()
            val chosen = applied
            val loaded = when {
                at != null && q.isNotEmpty() -> MangaApi.search(activeSourceId, q, 0, at)
                at != null && listing == "latest" -> MangaApi.latestIn(activeSourceId, 0, at)
                at != null -> MangaApi.popular(activeSourceId, 0, at)
                chosen != null -> MangaApi.filtered(activeSourceId, q, chosen)
                q.isNotEmpty() -> MangaApi.search(activeSourceId, q, 0)
                listing == "latest" -> MangaApi.latest(activeSourceId, 0)
                else -> MangaApi.popular(activeSourceId, 0)
            }
            items = loaded
            hasMore = loaded.isNotEmpty()
            if (q.isEmpty() && chosen == null && listing == "popular") {
                popularItems = loaded
            }
        }
        loading = false
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        val request = listRequest
        val q = query.trim()
        val chosen = applied
        val offset = pagesLoaded * PAGE_STEP
        val at = shelf
        loadingMore = true
        scope.launch {
            val next = runCatching {
                when {
                    at != null && q.isNotEmpty() -> MangaApi.search(activeSourceId, q, offset, at)
                    at != null && listing == "latest" -> MangaApi.latestIn(activeSourceId, offset, at)
                    at != null -> MangaApi.popular(activeSourceId, offset, at)
                    chosen != null -> MangaApi.filtered(activeSourceId, q, chosen, offset)
                    q.isNotEmpty() -> MangaApi.search(activeSourceId, q, offset)
                    listing == "latest" -> MangaApi.latest(activeSourceId, offset)
                    else -> MangaApi.popular(activeSourceId, offset)
                }
            }.getOrDefault(emptyList())
            // A newer list (another source, search or filter) replaced this one while it loaded.
            if (request != listRequest) return@launch
            val seen = items.mapTo(HashSet()) { it.id }
            val fresh = next.filter { seen.add(it.id) }
            items = items + fresh
            pagesLoaded++
            hasMore = fresh.isNotEmpty()
            loadingMore = false
        }
    }

    val displayItems = remember(items, statusFilter, shelf, if (shelf == LIBRARY_SHELF) serverLibrary to query else null) {
        // Its rows are told apart by their first title.
        val items = if (shelf == LIBRARY_SHELF) serverLibrary.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) } else items.distinctBy { it.id }
        when (statusFilter) {
            "ongoing" -> items.filter { it.status?.contains("ongoing", ignoreCase = true) == true || it.status?.contains("publishing", ignoreCase = true) == true }
            "completed" -> items.filter { it.status?.contains("complete", ignoreCase = true) == true || it.status?.contains("finish", ignoreCase = true) == true }
            else -> items
        }
    }

    // Mirrors PC src/views/manga.tsx openMangaByTitle (for AniList / MAL manga list entries)
    fun openMangaByTitle(summary: MangaSummary) {
        val from = mode
        scope.launch {
            val hits = runCatching { MangaApi.search(MangaSources.ALL_SOURCE_ID, summary.title, 0) }.getOrDefault(emptyList())
            val match = hits.firstOrNull { h ->
                isConfidentTitleMatch(summary.title, h.title, listOfNotNull(h.altTitle, summary.altTitle))
            } ?: hits.firstOrNull()
            if (trail.last() === from) go(MangaScreenMode.Detail(match?.id ?: makePortableMangaId(summary.title)))
        }
    }

    BackHandler(enabled = trail.size > 1) { back() }

    val jump by MangaSourceJump.collectAsState()
    val reading = progressList.any { it.titleStatus != MangaTitleStatus.COMPLETED && it.chapterId.isNotBlank() }
    // The banner, the three cards, and the rows that are there come before the source's own list.
    val rowsBefore by androidx.compose.runtime.rememberUpdatedState(
        2 + (if (popularItems.isNotEmpty()) 2 else 0) + (if (reading) 1 else 0) + (if (trackers.anilist?.accessToken != null || trackers.mal?.accessToken != null) 1 else 0),
    )
    val barRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 84.dp.roundToPx() }
    LaunchedEffect(jump) {
        if (!jump) return@LaunchedEffect
        while (trail.size > 1) back()
        if (query.isNotBlank()) type("")
        try { browseList.follow { rowsBefore to (if (wide && popularItems.isNotEmpty()) -barRoom else 0) } } finally { MangaSourceJump.value = false }
    }

    Box(Modifier.fillMaxSize().harborPage()) {
        pages.SaveableStateProvider(pageKey(trail.lastIndex)) { when (val m = mode) {
            is MangaScreenMode.Reader -> {
                // Its bars are glass over the pages, which it keeps a picture of.
                androidx.compose.runtime.CompositionLocalProvider(app.harbor.android.ui.theme.LocalGlassSource provides remember { app.harbor.android.ui.theme.GlassSource() }) {
                MangaReaderScreen(
                    manga = m.manga,
                    chapters = m.chapters,
                    initialIndex = m.index,
                    initialPage = m.startPage,
                    trackers = trackers,
                    completionContext = m.completionContext,
                    onClose = ::back,
                )
                }
            }
            is MangaScreenMode.Detail -> {
                MangaDetailScreen(
                    mangaId = m.mangaId,
                    repository = repository,
                    trackers = trackers,
                    onBack = ::back,
                    onOpenManga = { id -> go(MangaScreenMode.Detail(id)) },
                    onRead = { summary, chapters, idx, startPage, completionContext ->
                        go(MangaScreenMode.Reader(summary, chapters, idx, startPage ?: 0, completionContext))
                    },
                    onOpenDownloads = { go(MangaScreenMode.Downloads) },
                    onManageSources = { go(MangaScreenMode.Sources) },
                    onOpenTitle = { title ->
                        leftAt = ArrayList(trail.filterIsInstance<MangaScreenMode.Detail>().map { it.mangaId })
                        onOpenTitle(title)
                    },
                )
            }
            MangaScreenMode.Library -> {
                MangaLibraryScreen(
                    onBack = ::back,
                    onOpenManga = { id -> go(MangaScreenMode.Detail(id)) },
                )
            }
            MangaScreenMode.Collections -> {
                MangaCollectionsScreen(
                    onBack = ::back,
                    onOpenManga = { id -> go(MangaScreenMode.Detail(id)) },
                )
            }
            MangaScreenMode.Universes -> {
                MangaUniversesScreen(
                    onBack = ::back,
                    onOpenManga = { id -> go(MangaScreenMode.Detail(id)) },
                )
            }
            MangaScreenMode.Downloads -> {
                MangaDownloadsScreen(
                    onBack = ::back,
                    onOpenDownloaded = { dl ->
                        val ch = MangaChapter(
                            id = dl.chapterId,
                            chapter = dl.chapterNumber,
                            title = dl.chapterLabel,
                            pages = dl.totalPages,
                            downloaded = true,
                        )
                        val summary = MangaSummary(dl.mangaId, dl.mangaTitle, cover = dl.mangaCover)
                        go(MangaScreenMode.Reader(summary, listOf(ch), 0, 0))
                    },
                )
            }
            MangaScreenMode.Sources -> {
                app.harbor.android.ui.SourcesHub(
                    repository, tab = app.harbor.android.ui.HubTab.Manga,
                    onBack = ::back,
                    onOpenManga = { sid ->
                        MangaSources.setActiveSource(sid)
                        MangaSourceJump.value = true
                    },
                )
            }
            MangaScreenMode.Browse -> {
                val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
                val barInset = LocalBarInset.current
                val hPad = if (wide) 32.dp else 16.dp
                Box(Modifier.fillMaxSize()) {
                    // Sideways on a tablet the banner runs under the search bar; without one the cards start below the bar.
                    val topRoom = if (wide) (if (query.isBlank() && popularItems.isNotEmpty()) 0.dp else 84.dp) else androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + app.harbor.android.ui.PhoneSectionBarHeight
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = browseList,
                        contentPadding = PaddingValues(top = topRoom, bottom = barInset + 32.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                    ) {
                        item(key = "banner") {
                            Box(Modifier.padding(horizontal = hPad, vertical = 2.dp)) {
                                PrivateReadingBanner()
                            }
                        }

                        // 1. Featured Manga Hero (mirrors pc-manga-hero.webp & manga-hero.tsx)
                        if (query.isBlank() && popularItems.isNotEmpty()) {
                            item(key = "hero") {
                                Box(Modifier.padding(horizontal = if (wide) 0.dp else 16.dp)) {
                                    MangaHeroBanner(
                                        featured = popularItems.take(8),
                                        onOpen = { id -> go(MangaScreenMode.Detail(id)) },
                                        wide = wide,
                                    )
                                }
                            }
                        }

                        // 2. Three CTA cards: Collections, Universes, Library (mirrors pc-manga-hero.webp)
                        if (query.isBlank()) {
                            item(key = "ctas") {
                                Box(Modifier.padding(horizontal = hPad)) {
                                    MangaQuickCtas(
                                        featured = popularItems,
                                        wide = wide,
                                        onOpenCollections = { go(MangaScreenMode.Collections) },
                                        onOpenUniverses = { go(MangaScreenMode.Universes) },
                                        onOpenLibrary = { go(MangaScreenMode.Library) },
                                    )
                                }
                            }
                        }

                        // Continue Reading (mirrors PC MangaContinue, shown when active progress exists)
                        val continueEntries = progressList.filter {
                            it.titleStatus != MangaTitleStatus.COMPLETED && it.chapterId.isNotBlank()
                        }
                        if (query.isBlank() && continueEntries.isNotEmpty()) {
                            item(key = "continue") {
                                Box(Modifier.padding(horizontal = hPad)) {
                                    MangaContinueRail(
                                        entries = continueEntries,
                                        onResume = { entry ->
                                            if (
                                                entry.completed ||
                                                entry.titleStatus == MangaTitleStatus.COMPLETED ||
                                                entry.titleStatus == MangaTitleStatus.CAUGHT_UP ||
                                                entry.chapterId.isBlank()
                                            ) {
                                                go(MangaScreenMode.Detail(entry.id))
                                                return@MangaContinueRail
                                            }
                                            scope.launch {
                                                val chs = MangaApi.chapters(entry.id)
                                                if (trail.last() !== m) return@launch
                                                val idx = chs.indexOfFirst { it.id == entry.chapterId }
                                                if (idx >= 0) {
                                                    val loadedDetail = runCatching { MangaApi.detail(entry.id) }.getOrNull()
                                                    if (trail.last() !== m) return@launch
                                                    val summary = loadedDetail ?: MangaSummary(entry.id, entry.title, cover = entry.cover, sourceId = entry.sourceId)
                                                    val ctx = mangaCompletionContext(chs, chs[idx].language, summary)
                                                    val startPage = if (entry.upNext) 0 else (entry.page - 1).coerceAtLeast(0)
                                                    // Closing the reader shows its manga.
                                                    go(MangaScreenMode.Detail(entry.id))
                                                    go(MangaScreenMode.Reader(summary, chs, idx, startPage, ctx))
                                                } else {
                                                    go(MangaScreenMode.Detail(entry.id))
                                                }
                                            }
                                        },
                                        onOpenDetail = { id -> go(MangaScreenMode.Detail(id)) },
                                    )
                                }
                            }
                        }

                        // 3. "Your AniList" (+ "Your MyAnimeList") collapsible section (mirrors pc-manga-anilist-popular.webp)
                        if (query.isBlank() && (trackers.anilist?.accessToken != null || trackers.mal?.accessToken != null)) {
                            item(key = "trackers") {
                                Column(
                                    Modifier.padding(horizontal = hPad),
                                    verticalArrangement = Arrangement.spacedBy(22.dp),
                                ) {
                                    TrackerMangaListsSection(
                                        anilistAuth = trackers.anilist,
                                        malAuth = trackers.mal,
                                        onOpenByTitle = ::openMangaByTitle,
                                    )
                                }
                            }
                        }

                        // 4. "Popular Manga - Most read right now" collapsible row (mirrors pc-manga-anilist-popular.webp)
                        if (query.isBlank() && popularItems.isNotEmpty()) {
                            item(key = "popular") {
                                Box(Modifier.padding(horizontal = hPad)) {
                                    PopularMangaSection(
                                        items = popularItems,
                                        onOpen = { id -> go(MangaScreenMode.Detail(id)) },
                                    )
                                }
                            }
                        }

                        // 5. "Browse manga" header, search, dropdowns, chips (mirrors pc-manga-browse.webp)
                        item(key = "browse-header") {
                            Box(Modifier.padding(horizontal = hPad)) {
                                MangaBrowseHeader(
                                    query = query,
                                    onQueryChange = ::type,
                                    activeSourceId = picked,
                                    onSelectSource = {
                                        MangaSources.setActiveSource(it)
                                    },
                                    problems = problems,
                                    listing = listing,
                                    onListing = { listing = it; applied = null; filters = null; statusFilter = "all"; type("") },
                                    hasLatest = hasLatest,
                                    filtering = applied != null || statusFilter != "all" || query.isNotBlank(),
                                    onFilter = { filtersOpen = true },
                                    onManageSources = { go(MangaScreenMode.Sources) },
                                    onOpenDownloads = { go(MangaScreenMode.Downloads) },
                                )
                            }
                        }

                        when {
                            !hasSources -> {
                                item {
                                    Box(Modifier.padding(horizontal = hPad)) {
                                        MangaEmptySourcesCard(onManageSources = { go(MangaScreenMode.Sources) })
                                    }
                                }
                            }
                            shelves?.sources?.isNotEmpty() == true && shelf == null && query.isBlank() && applied == null && statusFilter == "all" -> {
                                if (serverLibrary.isNotEmpty()) item(key = "shelf-library") { LibraryShelfRow(serverLibrary, hPad, onAll = { MangaSources.setActiveSource(activeSourceId + SuwayomiServers.SHELF + LIBRARY_SHELF) }) { id -> go(MangaScreenMode.Detail(id)) } }
                                items(shelves?.sources.orEmpty().filter { listing != "latest" || it.supportsLatest }, key = { "shelf-${it.id}" }) { source ->
                                    ShelfRow(activeSourceId, source, listing == "latest", shelfRows, hPad, onAll = { MangaSources.setActiveSource(activeSourceId + SuwayomiServers.SHELF + source.id) }) { id -> go(MangaScreenMode.Detail(id)) }
                                }
                            }
                            if (shelf == LIBRARY_SHELF) readingShelves && shelves == null else loading -> {
                                item {
                                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = HarborColors.Accent)
                                    }
                                }
                            }
                            searchGroups.isNotEmpty() -> {
                                items(searchGroups, key = { it.sourceId }) { group ->
                                    Column(
                                        Modifier.padding(horizontal = hPad),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(group.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(group.items, key = { it.id }) { m ->
                                                MangaPosterCard(
                                                    manga = m,
                                                    onOpen = { id -> go(MangaScreenMode.Detail(id)) },
                                                    modifier = Modifier.width(128.dp),
                                                    showStar = true,
                                                    inRow = true,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            displayItems.isEmpty() -> {
                                item {
                                    val failed = remember(problems, sourcesRevision, activeSourceId) {
                                        MangaSources.allProviders().filter { it.id in problems && (activeSourceId.isNullOrEmpty() || it.id == activeSourceId) }.take(3).map { it to problems.getValue(it.id) }
                                    }.ifEmpty {
                                        // Its own list, nothing typed or filtered: an answer with no titles in it means the extension no longer reads the site.
                                        val asIs = items.isEmpty() && query.isBlank() && applied == null && shelf == null
                                        MangaSources.allProviders().filter { asIs && it.id == activeSourceId && it.id != MangaSources.ALL_SOURCE_ID }
                                            .map { it to "Its site answered, but the extension found no manga there. The site may have changed: look for an update to the extension." }
                                    }
                                    if (failed.isEmpty()) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                        Text("No manga found.", color = HarborColors.InkSubtle, fontSize = 14.sp)
                                    }
                                    else SourceTrouble(failed, Modifier.padding(horizontal = hPad), onRetry = { MangaApi.clearCache(); asked++ }, onExtensions = { go(MangaScreenMode.Sources) })
                                }
                            }
                            else -> {
                                // PC's browse grid fills the row with ~150px cards; a fixed 6 columns crushed titles
                                // in tablet portrait ("Otherworl / dly"), so size columns to the space available.
                                val cols = if (wide) ((screenWidthDp - 136) / 150).coerceIn(4, 8) else 3
                                items(displayItems.chunked(cols), key = { row -> "row-${row.first().id}" }) { rowItems ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = hPad),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        rowItems.forEach { m ->
                                            MangaPosterCard(
                                                manga = m,
                                                onOpen = { id -> go(MangaScreenMode.Detail(id)) },
                                                modifier = Modifier.weight(1f),
                                                showStar = true,
                                            )
                                        }
                                        repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                if (hasMore) item(key = "more-$listRequest-$pagesLoaded") {
                                    LaunchedEffect(Unit) { loadMore() }
                                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                                    }
                                }
                            }
                        }
                    }
                    // Search and your picture float over the page, as on Home: no bar behind them (the user's pick).
                    if (!wide) PhoneTopBar(solid = false)
                }
            }
        } }

        if (filtersOpen) SourceFilterSheet(
            filters, statusFilter, { statusFilter = it; filtersOpen = false },
            onReset = { filters = null; statusFilter = "all" },
            onApply = { applied = filters; asked++; filtersOpen = false },
            onClose = { filtersOpen = false },
        )

        // Sync Toast (mirrors PC src/components/manga/manga-sync-toast.tsx)
        AnimatedVisibility(
            visible = syncToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp),
        ) {
            Box(
                Modifier
                    .glass(RoundedCornerShape(50), HarborColors.Elevated, HarborColors.Accent.copy(alpha = 0.5f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(syncToast.orEmpty(), color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** In place of an empty list: which sources failed, why, and what can be done about it. */
@Composable
private fun SourceTrouble(failed: List<Pair<app.harbor.android.data.manga.MangaProvider, String>>, modifier: Modifier, onRetry: () -> Unit, onExtensions: () -> Unit) = Column(
    modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp), HarborColors.Surface, HarborColors.EdgeSoft).padding(18.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    failed.forEach { (source, why) ->
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            app.harbor.android.i18n.NameText(source.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(why, color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Try again", true, onRetry)
        Pill("Extensions", false, onExtensions)
    }
}

/** Sources count their pages in steps of 24 (TachiyomiLoader.pageFromOffset). */
private const val PAGE_STEP = 24
