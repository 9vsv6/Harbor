// Mirrors PC src/views/manga.tsx: top-level state machine for Harbor's Manga section.
// Phones and tablets ONLY (never shown on Android TV / Perf.isTv).
package app.harbor.android.ui.manga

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
import androidx.compose.runtime.mutableStateOf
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
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.isConfidentTitleMatch
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.data.manga.mangaCompletionContext
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import app.harbor.android.ui.PhoneTopBar
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch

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
        val returnToDetailId: String?,
        val completionContext: MangaCompletionContext? = null,
    ) : MangaScreenMode
}

@Composable
fun MangaRootScreen(
    repository: Repository,
    wide: Boolean,
    onFullscreenChange: (Boolean) -> Unit = {},
) {
    // Hard guard: Manga is strictly phones & tablets only.
    if (app.harbor.android.perf.Perf.isTv) return
    // Cloudflare's banner only shows while you're in Manga (the user's pick).
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open++
        onDispose { app.harbor.android.ui.manga.cloudflare.CloudflareBannerGate.open-- }
    }

    val scope = rememberCoroutineScope()
    val trackers by repository.trackers.collectAsState()
    val progressList by MangaState.progress.collectAsState()
    val activeSourceId by MangaSources.activeSourceId.collectAsState()
    val sourcesRevision by MangaSources.revision.collectAsState()
    val syncToast by MangaState.syncToast.collectAsState()

    var mode by remember { mutableStateOf<MangaScreenMode>(MangaScreenMode.Browse) }
    var query by remember { mutableStateOf("") }
    var extensionFilterId by remember { mutableStateOf("") }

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

    val effectiveSourceId = extensionFilterId.ifEmpty { activeSourceId }

    // Another source starts again at what's popular, without the last one's filters.
    var listing by remember(effectiveSourceId) { mutableStateOf("popular") }
    var statusFilter by remember(effectiveSourceId) { mutableStateOf("all") }
    // The sheet's filters (null until they're there) and the ones the list was asked for with.
    var filters by remember(effectiveSourceId, sourcesRevision) { mutableStateOf<FilterList?>(null) }
    var applied by remember(effectiveSourceId, sourcesRevision) { mutableStateOf<FilterList?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    var filtersOpen by remember { mutableStateOf(false) }
    val hasLatest = remember(effectiveSourceId, sourcesRevision) { MangaApi.hasLatest(effectiveSourceId) }
    LaunchedEffect(filtersOpen, filters, effectiveSourceId) { if (filtersOpen && filters == null) filters = MangaApi.filters(effectiveSourceId) }

    LaunchedEffect(effectiveSourceId, query, sourcesRevision, listing, applied, asked) {
        if (!MangaSources.hasAnySource()) {
            items = emptyList()
            popularItems = emptyList()
            searchGroups = emptyList()
            return@LaunchedEffect
        }
        val q = query.trim()
        // Debounce typing: a search per keystroke hammers every source and races the text field.
        if (q.isNotEmpty()) delay(400)
        loading = true
        listRequest++
        pagesLoaded = 1
        hasMore = false
        loadingMore = false
        if (q.isNotEmpty() && effectiveSourceId == MangaSources.ALL_SOURCE_ID) {
            searchGroups = MangaApi.searchGrouped(q)
            items = searchGroups.flatMap { it.items }
        } else {
            searchGroups = emptyList()
            val chosen = applied
            val loaded = when {
                chosen != null -> MangaApi.filtered(effectiveSourceId, q, chosen)
                q.isNotEmpty() -> MangaApi.search(effectiveSourceId, q, 0)
                listing == "latest" -> MangaApi.latest(effectiveSourceId, 0)
                else -> MangaApi.popular(effectiveSourceId, 0)
            }
            items = loaded
            hasMore = loaded.isNotEmpty()
            if (q.isEmpty() && chosen == null && listing == "popular" && extensionFilterId.isEmpty()) {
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
        loadingMore = true
        scope.launch {
            val next = runCatching {
                when {
                    chosen != null -> MangaApi.filtered(effectiveSourceId, q, chosen, offset)
                    q.isNotEmpty() -> MangaApi.search(effectiveSourceId, q, offset)
                    listing == "latest" -> MangaApi.latest(effectiveSourceId, offset)
                    else -> MangaApi.popular(effectiveSourceId, offset)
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

    val displayItems = remember(items, statusFilter) {
        when (statusFilter) {
            "ongoing" -> items.filter { it.status?.contains("ongoing", ignoreCase = true) == true || it.status?.contains("publishing", ignoreCase = true) == true }
            "completed" -> items.filter { it.status?.contains("complete", ignoreCase = true) == true || it.status?.contains("finish", ignoreCase = true) == true }
            else -> items
        }
    }

    // Mirrors PC src/views/manga.tsx openMangaByTitle (for AniList / MAL manga list entries)
    fun openMangaByTitle(summary: MangaSummary) {
        scope.launch {
            val hits = runCatching { MangaApi.search(MangaSources.ALL_SOURCE_ID, summary.title, 0) }.getOrDefault(emptyList())
            val match = hits.firstOrNull { h ->
                isConfidentTitleMatch(summary.title, h.title, listOfNotNull(h.altTitle, summary.altTitle))
            } ?: hits.firstOrNull()
            mode = MangaScreenMode.Detail(match?.id ?: makePortableMangaId(summary.title))
        }
    }

    BackHandler(enabled = mode !is MangaScreenMode.Browse) {
        val current = mode
        mode = when (current) {
            is MangaScreenMode.Reader -> current.returnToDetailId?.let { MangaScreenMode.Detail(it) } ?: MangaScreenMode.Browse
            else -> MangaScreenMode.Browse
        }
    }

    Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        when (val m = mode) {
            is MangaScreenMode.Reader -> {
                MangaReaderScreen(
                    manga = m.manga,
                    chapters = m.chapters,
                    initialIndex = m.index,
                    initialPage = m.startPage,
                    trackers = trackers,
                    completionContext = m.completionContext,
                    onClose = {
                        mode = m.returnToDetailId?.let { MangaScreenMode.Detail(it) } ?: MangaScreenMode.Browse
                    },
                )
            }
            is MangaScreenMode.Detail -> {
                MangaDetailScreen(
                    mangaId = m.mangaId,
                    repository = repository,
                    trackers = trackers,
                    onBack = { mode = MangaScreenMode.Browse },
                    onOpenManga = { id -> mode = MangaScreenMode.Detail(id) },
                    onRead = { summary, chapters, idx, startPage, completionContext ->
                        mode = MangaScreenMode.Reader(summary, chapters, idx, startPage ?: 0, m.mangaId, completionContext)
                    },
                    onOpenDownloads = { mode = MangaScreenMode.Downloads },
                    onManageSources = { mode = MangaScreenMode.Sources },
                )
            }
            MangaScreenMode.Library -> {
                MangaLibraryScreen(
                    onBack = { mode = MangaScreenMode.Browse },
                    onOpenManga = { id -> mode = MangaScreenMode.Detail(id) },
                )
            }
            MangaScreenMode.Collections -> {
                MangaCollectionsScreen(
                    onBack = { mode = MangaScreenMode.Browse },
                    onOpenManga = { id -> mode = MangaScreenMode.Detail(id) },
                )
            }
            MangaScreenMode.Universes -> {
                MangaUniversesScreen(
                    onBack = { mode = MangaScreenMode.Browse },
                    onOpenManga = { id -> mode = MangaScreenMode.Detail(id) },
                )
            }
            MangaScreenMode.Downloads -> {
                MangaDownloadsScreen(
                    onBack = { mode = MangaScreenMode.Browse },
                    onOpenDownloaded = { dl ->
                        val ch = MangaChapter(
                            id = dl.chapterId,
                            chapter = dl.chapterNumber,
                            title = dl.chapterLabel,
                            pages = dl.totalPages,
                            downloaded = true,
                        )
                        val summary = MangaSummary(dl.mangaId, dl.mangaTitle, cover = dl.mangaCover)
                        mode = MangaScreenMode.Reader(summary, listOf(ch), 0, 0, null)
                    },
                )
            }
            MangaScreenMode.Sources -> {
                MangaSourcesScreen(
                    onBack = { mode = MangaScreenMode.Browse },
                    onBrowseSource = { sid ->
                        MangaSources.setActiveSource(sid)
                        extensionFilterId = ""
                        mode = MangaScreenMode.Browse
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
                                        onOpen = { id -> mode = MangaScreenMode.Detail(id) },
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
                                        onOpenCollections = { mode = MangaScreenMode.Collections },
                                        onOpenUniverses = { mode = MangaScreenMode.Universes },
                                        onOpenLibrary = { mode = MangaScreenMode.Library },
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
                                                mode = MangaScreenMode.Detail(entry.id)
                                                return@MangaContinueRail
                                            }
                                            scope.launch {
                                                val chs = MangaApi.chapters(entry.id)
                                                val idx = chs.indexOfFirst { it.id == entry.chapterId }
                                                if (idx >= 0) {
                                                    val loadedDetail = runCatching { MangaApi.detail(entry.id) }.getOrNull()
                                                    val summary = loadedDetail ?: MangaSummary(entry.id, entry.title, cover = entry.cover, sourceId = entry.sourceId)
                                                    val ctx = mangaCompletionContext(chs, chs[idx].language, summary)
                                                    val startPage = if (entry.upNext) 0 else (entry.page - 1).coerceAtLeast(0)
                                                    mode = MangaScreenMode.Reader(summary, chs, idx, startPage, entry.id, ctx)
                                                } else {
                                                    mode = MangaScreenMode.Detail(entry.id)
                                                }
                                            }
                                        },
                                        onOpenDetail = { id -> mode = MangaScreenMode.Detail(id) },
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
                                        onOpen = { id -> mode = MangaScreenMode.Detail(id) },
                                    )
                                }
                            }
                        }

                        // 5. "Browse manga" header, search, dropdowns, chips (mirrors pc-manga-browse.webp)
                        item(key = "browse-header") {
                            Box(Modifier.padding(horizontal = hPad)) {
                                MangaBrowseHeader(
                                    query = query,
                                    onQueryChange = { query = it },
                                    activeSourceId = activeSourceId,
                                    onSelectSource = {
                                        MangaSources.setActiveSource(it)
                                        extensionFilterId = ""
                                    },
                                    extensionFilterId = extensionFilterId,
                                    onSelectExtension = { extensionFilterId = it },
                                    listing = listing,
                                    onListing = { listing = it; applied = null; filters = null; statusFilter = "all"; query = "" },
                                    hasLatest = hasLatest,
                                    filtering = applied != null || statusFilter != "all" || query.isNotBlank(),
                                    onFilter = { filtersOpen = true },
                                    onManageSources = { mode = MangaScreenMode.Sources },
                                    onOpenDownloads = { mode = MangaScreenMode.Downloads },
                                    onOpenLibrary = { mode = MangaScreenMode.Library },
                                )
                            }
                        }

                        when {
                            !hasSources -> {
                                item {
                                    Box(Modifier.padding(horizontal = hPad)) {
                                        MangaEmptySourcesCard(onManageSources = { mode = MangaScreenMode.Sources })
                                    }
                                }
                            }
                            loading -> {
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
                                                    onOpen = { id -> mode = MangaScreenMode.Detail(id) },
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
                                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                        Text("No manga found.", color = HarborColors.InkSubtle, fontSize = 14.sp)
                                    }
                                }
                            }
                            else -> {
                                // PC's browse grid fills the row with ~150px cards; a fixed 6 columns crushed titles
                                // in tablet portrait ("Otherworl / dly"), so size columns to the space available.
                                val cols = if (wide) ((screenWidthDp - 136) / 150).coerceIn(4, 8) else 3
                                items(displayItems.chunked(cols)) { rowItems ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = hPad),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        rowItems.forEach { m ->
                                            MangaPosterCard(
                                                manga = m,
                                                onOpen = { id -> mode = MangaScreenMode.Detail(id) },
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
        }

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
                    .clip(RoundedCornerShape(50))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(syncToast.orEmpty(), color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Sources count their pages in steps of 24 (TachiyomiLoader.pageFromOffset). */
private const val PAGE_STEP = 24
