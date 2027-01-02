// Mirrors PC src/views/manga/manga-detail.tsx, manga-detail/chapter-list.tsx,
// manga-detail/add-to-list-button.tsx, mangaupdates-info.tsx, anime-coverage.tsx, and collection-badge.tsx.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.PageFade
import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import app.harbor.android.data.manga.MangaAdaptation
import app.harbor.android.data.manga.openAt
import app.harbor.android.data.manga.serverResume
import app.harbor.android.data.manga.MangaRelations
import app.harbor.android.data.manga.MangaSources
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.DoneAll
import app.harbor.android.data.manga.readThroughPlan
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.OutlinedTextField
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.TrackerSettings
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.Metron
import app.harbor.android.data.manga.MangaCompletionContext
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.MangaUpdatesApi
import app.harbor.android.data.manga.MangaUpdatesInfo
import app.harbor.android.data.manga.badgeAssetForCollection
import app.harbor.android.data.manga.chapterLabel
import app.harbor.android.data.manga.chapterLanguages
import app.harbor.android.data.manga.collectionsForTitle
import app.harbor.android.data.manga.isConfidentTitleMatch
import app.harbor.android.data.manga.languageFlag
import app.harbor.android.data.manga.languageName
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.data.manga.mangaCompletionContext
import app.harbor.android.data.manga.reconcileTitleProgress
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.launch

private class KeptDetail(val chapters: List<MangaChapter>, val info: MangaUpdatesInfo?)

/** What the manga opened last had loaded, there at once when its page comes back from the reader. */
private val keptDetails = app.harbor.android.ui.Recent<KeptDetail>()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaDetailScreen(
    mangaId: String,
    trackers: TrackerSettings = TrackerSettings(),
    onBack: () -> Unit,
    onOpenManga: (String) -> Unit,
    onRead: (MangaSummary, List<MangaChapter>, Int, Int?, MangaCompletionContext?) -> Unit,
    onOpenDownloads: () -> Unit,
    onManageSources: () -> Unit = {},
    onOpenTitle: (app.harbor.android.data.Meta) -> Unit = {},
    repository: app.harbor.android.data.Repository? = null,
) {
    val scope = rememberCoroutineScope()
    var detail by remember(mangaId) { mutableStateOf(MangaApi.seedFor(mangaId)) }
    var showRateDialog by remember(mangaId) { mutableStateOf(false) }
    var chapters by remember(mangaId) { mutableStateOf(keptDetails[mangaId]?.chapters.orEmpty()) }
    var muInfo by remember(mangaId) { mutableStateOf(keptDetails[mangaId]?.info) }
    var loading by remember(mangaId) { mutableStateOf(true) }
    var chaptersLoading by remember(mangaId) { mutableStateOf(chapters.isEmpty()) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var selectedLang by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var ascending by rememberSaveable { mutableStateOf(false) }
    var scanlator by rememberSaveable(mangaId) { mutableStateOf<String?>(null) }
    var chapterQuery by rememberSaveable(mangaId) { mutableStateOf("") }
    var searchingChapters by rememberSaveable(mangaId) { mutableStateOf(false) }
    var searchOpened by remember(mangaId) { mutableStateOf(false) }
    var expandedDesc by rememberSaveable { mutableStateOf(false) }
    var showListDialog by remember { mutableStateOf(false) }
    val tracking = rememberMangaTracking(detail?.title, trackers)
    var trackerOpen by remember(mangaId) { mutableStateOf<TrackerLink?>(null) }
    val metron = rememberMetron(detail?.title, trackers.metron)
    var metronOpen by remember(mangaId) { mutableStateOf(false) }
    // Whether MangaUpdates, which only has manga, knows the title; null until it has answered.
    var isManga by remember(mangaId) { mutableStateOf<Boolean?>(null) }
    val comicVine = rememberComicVine(detail?.title, trackers.comicVine, isManga)
    var comicVineOpen by remember(mangaId) { mutableStateOf(false) }

    val favorites by MangaState.favorites.collectAsState()
    val readMap by MangaState.readChapters.collectAsState()
    val progressList by MangaState.progress.collectAsState()
    val downloads by MangaState.downloads.collectAsState()
    val activeDownloads by MangaState.activeDownloads.collectAsState()
    val customLists by MangaState.lists.collectAsState()
    val prefs by MangaState.prefs.collectAsState()

    val effectiveId = detail?.id ?: mangaId
    val isFav = favorites.any { it.id == effectiveId }
    val readSet = readMap[effectiveId].orEmpty()
    val progress = progressList.firstOrNull { it.id == effectiveId }
    val titleStatus = progress?.titleStatus
    val canResume = !progress?.chapterId.isNullOrBlank() &&
        progress?.completed != true &&
        titleStatus != MangaTitleStatus.COMPLETED &&
        titleStatus != MangaTitleStatus.CAUGHT_UP

    fun openReader(list: List<MangaChapter>, idx: Int, startPage: Int? = null) {
        val d = detail ?: return
        val ch = list.getOrNull(idx)
        val context = if (!chaptersLoading && ch != null) {
            mangaCompletionContext(chapters, ch.language, d, muInfo?.completed)
        } else null
        onRead(d, list, idx, startPage ?: ch?.openAt(readSet, progress), context)
    }

    LaunchedEffect(prefs.privateReading, chaptersLoading, loading, detail, progress, chapters, muInfo?.completed) {
        if (prefs.privateReading || chaptersLoading || loading) return@LaunchedEffect
        val d = detail ?: return@LaunchedEffect
        val p = progress ?: return@LaunchedEffect
        if (chapters.isEmpty()) return@LaunchedEffect
        val next = reconcileTitleProgress(
            entry = p,
            chapters = chapters,
            metadata = d,
            metadataComplete = muInfo?.completed,
        )
        if (next != null) MangaState.updateTitleProgress(next)
    }

    LaunchedEffect(mangaId, refreshTick) {
        loading = detail == null
        chaptersLoading = chapters.isEmpty() || refreshTick > 0
        val loadedDetail = MangaApi.detail(mangaId)
        if (loadedDetail != null) detail = loadedDetail
        loading = false
        val loadedChapters = MangaApi.chapters(mangaId, refresh = refreshTick > 0)
        chapters = loadedChapters
        chaptersLoading = false
        val titleForMu = (loadedDetail ?: detail)?.title
        if (!titleForMu.isNullOrBlank()) {
            muInfo = MangaUpdatesApi.lookup(titleForMu) ?: muInfo
            isManga = muInfo?.let { isConfidentTitleMatch(titleForMu, it.title, it.altTitles) } == true
        }
    }
    // MangaUpdates has no comics, so for one it answers with some manga's picture and story.
    LaunchedEffect(metron?.series, comicVine?.volume, muInfo) {
        val info = muInfo ?: return@LaunchedEffect
        val title = detail?.title ?: return@LaunchedEffect
        if ((metron?.series != null || comicVine?.volume != null) && !isConfidentTitleMatch(title, info.title, info.altTitles)) muInfo = null
    }
    LaunchedEffect(mangaId, chapters, muInfo) {
        if (chapters.isNotEmpty()) keptDetails[mangaId] = KeptDetail(chapters, muInfo)
    }

    // The numbers of the comic issues read in Harbor.
    val finishedIssues = remember(chapters, readSet, detail?.title) {
        val title = detail?.title.orEmpty()
        chapters.filter { it.id in readSet }.mapNotNull { Metron.issueNumber(title, it) }.toSet()
    }
    val langs = remember(chapters) { chapterLanguages(chapters) }
    // Who translated them, when more than one group did.
    val groups = remember(chapters, selectedLang) {
        chapters.filter { selectedLang == null || it.language == selectedLang }.mapNotNull { it.group?.trim()?.takeIf(String::isNotEmpty) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
    val filteredChapters = remember(chapters, selectedLang, scanlator, ascending) {
        val base = chapters.filter { (selectedLang == null || it.language == selectedLang) && (scanlator == null || it.group?.trim() == scanlator) }
        if (ascending) base.reversed() else base
    }
    // Looked up once per change, not once per row: a long manga has thousands of chapters.
    val downloadedIds = remember(downloads) { downloads.mapTo(HashSet()) { it.chapterId } }
    val animeEnding = remember(muInfo) { MangaUpdatesApi.animeEnding(muInfo?.animeEnd) }
    val afterAnime = remember(animeEnding, filteredChapters) { animeEnding?.resumeIndex(filteredChapters) }
    val badges = remember(detail?.title) { detail?.title?.let(::collectionsForTitle).orEmpty() }
    val barInset = LocalBarInset.current
    var related by remember(detail?.title) { mutableStateOf(MangaRelations.known(detail?.title)) }
    LaunchedEffect(detail?.title) { detail?.title?.let { title -> MangaRelations.of(title)?.let { related = it } } }
    var topManga by remember { mutableStateOf(false) }
    var findSource by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val sourceName = remember(detail?.id, mangaId) { MangaSources.routeById(detail?.id ?: mangaId)?.first?.name }
    val batches by MangaState.batches.collectAsState()
    // The last chapter the anime adapts.
    val animeEndId = remember(animeEnding, filteredChapters) {
        animeEnding?.let { end -> filteredChapters.mapNotNull { c -> c.chapter?.trim()?.toDoubleOrNull()?.let { c.id to it } }.filter { it.second <= end.chapter }.maxByOrNull { it.second }?.first }
    }
    val shownChapters = remember(filteredChapters, chapterQuery) {
        val q = chapterQuery.trim()
        if (q.isEmpty()) filteredChapters else filteredChapters.filter { chapterLabel(it).contains(q, ignoreCase = true) || it.title?.contains(q, ignoreCase = true) == true }
    }
    val resumeIdx = remember(filteredChapters, canResume, progress?.chapterId) {
        if (canResume) filteredChapters.indexOfFirst { it.id == progress?.chapterId }.takeIf { it >= 0 } else null
    }
    // Read on your server and not here yet: on from there.
    val serverIdx = remember(filteredChapters, ascending, progress) {
        if (progress != null) null else serverResume(if (ascending) filteredChapters else filteredChapters.asReversed())?.let { if (ascending) it else filteredChapters.lastIndex - it }
    }
    fun readOn() {
        if (resumeIdx != null) openReader(filteredChapters, resumeIdx, if (progress?.upNext != true) ((progress?.page ?: 1) - 1).coerceAtLeast(0) else 0)
        else if (serverIdx != null) openReader(filteredChapters, serverIdx)
        else openReader(filteredChapters, if (ascending) 0 else filteredChapters.lastIndex, 0)
    }

    // The keyboard covers the lower half: the search moves above it.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val keyboard = with(density) { androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density).toDp() }
    LaunchedEffect(searchOpened) {
        if (!searchOpened) return@LaunchedEffect
        list.animateScrollToItem(if (related?.similar.isNullOrEmpty()) 1 else 2, -with(density) { 32.dp.roundToPx() })
        searchOpened = false
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .harborPage(),
        state = list,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = maxOf(barInset, keyboard) + 32.dp),
    ) {
        // Hero header
        item {
            Box(Modifier.fillMaxWidth()) {
                MangaCoverImage(
                    url = detail?.cover ?: muInfo?.image,
                    contentDescription = null,
                    headers = detail?.headers,
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to HarborColors.Canvas.copy(alpha = 0.5f),
                                0.5f to HarborColors.Canvas.copy(alpha = 0.78f),
                                1f to HarborColors.Canvas,
                            ),
                        ),
                )
                PageFade(Modifier.fillMaxWidth().height(300.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(HarborColors.Canvas.copy(alpha = 0.65f))
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                                .clickable(onClick = onBack)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                            Text("Back", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        }
                        // Downloads sits with the other actions below (PC manga-detail.tsx); up here the
                        // app's search bar covered it.
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                        MangaCoverImage(
                            url = detail?.cover ?: muInfo?.image,
                            contentDescription = detail?.title,
                            headers = detail?.headers,
                            modifier = Modifier
                                .width(126.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp)),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                detail?.title ?: if (loading) "Loading…" else mangaId,
                                color = HarborColors.Ink,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val metaLine = listOfNotNull(
                                detail?.author ?: muInfo?.authors?.firstOrNull()?.name,
                                (detail?.status ?: muInfo?.status)?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.let { app.harbor.android.i18n.I18n.tr(it) },
                                detail?.year?.toString() ?: muInfo?.year,
                                sourceName,
                            ).joinToString(" · ")
                            if (metaLine.isNotEmpty()) {
                                Text(metaLine, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2)
                            }
                            if (muInfo?.rating != null || muInfo?.rankYear != null) FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                muInfo?.rating?.let { rating ->
                                    Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                        Text(
                                            String.format("%.2f", rating),
                                            color = HarborColors.Ink,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                muInfo?.rankYear?.let { rank ->
                                    Text(
                                        "#$rank", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.align(Alignment.CenterVertically).clip(CircleShape).background(HarborColors.Elevated)
                                            .border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable { topManga = true }.padding(horizontal = 11.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            // The switch itself is in the ⋯ menu; while it is on, it shows here too.
                            if (prefs.privateReading) Row(
                                Modifier.clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                    .clickable { MangaState.setPrivateReading(false) }.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                                Text("Private reading", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Icon(Icons.Rounded.Close, "Turn off", tint = HarborColors.InkMuted, modifier = Modifier.size(13.dp))
                            }
                            if (progress != null) {
                                val statusLabel = when (titleStatus) {
                                    MangaTitleStatus.COMPLETED -> "Completed"
                                    MangaTitleStatus.CAUGHT_UP -> "Caught up"
                                    else -> "Reading"
                                }
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(HarborColors.Accent.copy(alpha = 0.15f))
                                        .border(1.dp, HarborColors.Accent.copy(alpha = 0.3f), RoundedCornerShape(50))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        "${app.harbor.android.i18n.I18n.tr("Reading status")}: ${app.harbor.android.i18n.I18n.tr(statusLabel)}",
                                        color = HarborColors.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }

                    // Collection / Award badges (mirrors PC src/views/manga/collection-badge.tsx)
                    if (badges.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            badges.forEach { b ->
                                val asset = badgeAssetForCollection(b.id)
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(HarborColors.Accent.copy(alpha = 0.14f))
                                        .border(1.dp, HarborColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(50))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (asset != null) {
                                        coil.compose.AsyncImage(
                                            model = asset,
                                            contentDescription = b.badge,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    } else if (b.award) {
                                        Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                                    }
                                    Text(b.badge, color = HarborColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // One button to read, a short row, and the rest behind ⋯.
                    val canRead = filteredChapters.isNotEmpty() && detail != null
                    val places = tracking.map { link -> link.place { trackerOpen = link } } +
                        listOfNotNull(metron?.place { metronOpen = true }, comicVine?.place(finishedIssues.size) { comicVineOpen = true })
                    val readButton: @Composable (Modifier) -> Unit = { modifier ->
                        val readLabel = when {
                            resumeIdx != null -> "${app.harbor.android.i18n.I18n.tr("Resume")} ${progress?.chapterLabel ?: ""}"
                            serverIdx != null -> "${app.harbor.android.i18n.I18n.tr("Resume")} ${chapterLabel(filteredChapters[serverIdx])}"
                            filteredChapters.isNotEmpty() -> "Start from beginning"
                            else -> "No chapters"
                        }
                        Row(
                            modifier.height(MANGA_ACTION).clip(CircleShape).background(if (canRead) HarborColors.Ink else HarborColors.Elevated)
                                .clickable(enabled = canRead) { readOn() }.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        ) {
                            val ink = if (canRead) HarborColors.Canvas else HarborColors.InkSubtle
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = ink, modifier = Modifier.size(19.dp))
                            Text(readLabel, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val shortRow: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                        if (places.isNotEmpty()) TrackersButton(places, Modifier.weight(1f))
                        else Row(
                            Modifier.weight(1f).height(MANGA_ACTION).clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(enabled = detail != null) { showListDialog = true }.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, null, tint = HarborColors.Ink, modifier = Modifier.size(19.dp))
                            Text("Add to list", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        MangaRoundButton(
                            androidx.compose.ui.res.painterResource(if (isFav) app.harbor.android.R.drawable.ui_unfavorite else app.harbor.android.R.drawable.ui_favorite),
                            if (isFav) "Remove favorite" else "Add favorite", on = isFav,
                        ) { detail?.let { MangaState.toggleFavorite(it) } }
                        if (repository != null) {
                            val myRating = repository.shelves.collectAsState().value.ratings[mangaId]
                            MangaRoundButton(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.ui_rate), "Rate this", text = myRating?.toString()) { if (detail != null) showRateDialog = true }
                            if (showRateDialog) detail?.let { d ->
                                app.harbor.android.ui.RatingDialog(d.title, d.cover, myRating, onClose = { showRateDialog = false }) { value ->
                                    repository.rate(app.harbor.android.data.Meta(id = mangaId, type = "manga", name = d.title, poster = d.cover), value)
                                    showRateDialog = false
                                }
                            }
                        }
                        val isCompleted = titleStatus == MangaTitleStatus.COMPLETED
                        MangaMoreButton(detail?.title.orEmpty(), listOfNotNull(
                            MangaAction(Icons.AutoMirrored.Rounded.MenuBook, "Read latest") { openReader(filteredChapters, if (ascending) filteredChapters.lastIndex else 0, 0) }.takeIf { canRead },
                            MangaAction(Icons.Rounded.BookmarkAdd, "Add to list") { showListDialog = true }.takeIf { places.isNotEmpty() && detail != null },
                            // Reading status by hand, and reading without a trace (PC manga-detail.tsx).
                            detail?.let { d ->
                                MangaAction(Icons.Rounded.CheckCircle, if (isCompleted) "Mark as reading" else "Mark as completed", on = isCompleted, enabled = !prefs.privateReading) {
                                    MangaState.setTitleStatus(manga = d, status = if (isCompleted) MangaTitleStatus.READING else MangaTitleStatus.COMPLETED)
                                }
                            },
                            MangaAction(Icons.Rounded.VerifiedUser, if (prefs.privateReading) "Private reading" else "Read privately", on = prefs.privateReading, enabled = prefs.privateReading || canRead) {
                                if (prefs.privateReading) MangaState.setPrivateReading(false)
                                else { MangaState.setPrivateReading(true); readOn() }
                            },
                            MangaAction(Icons.Rounded.Repeat, "Find on your sources") { findSource = true }.takeIf { detail != null },
                            MangaAction(Icons.AutoMirrored.Rounded.Send, "Send to a friend") { sharing = true }.takeIf { detail != null && repository != null },
                            MangaAction(Icons.Rounded.Download, "Downloads", run = onOpenDownloads),
                        ))
                    }
                    androidx.compose.foundation.layout.BoxWithConstraints {
                        // Side by side where there is room: tablets and phones on their side.
                        if (maxWidth >= 560.dp) Row(Modifier.widthIn(max = 720.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { readButton(Modifier.weight(1f)); shortRow() }
                        else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            readButton(Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), content = shortRow)
                        }
                    }

                    // Description
                    val desc = detail?.description ?: muInfo?.description
                    if (!desc.isNullOrBlank()) {
                        Column {
                            Text(
                                desc,
                                color = HarborColors.InkMuted,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                maxLines = if (expandedDesc) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (desc.length > 220) {
                                Text(
                                    if (expandedDesc) "Show less" else "Show more",
                                    color = HarborColors.Accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(top = 4.dp).clickable { expandedDesc = !expandedDesc },
                                )
                            }
                        }
                    }

                    val animeStart = muInfo?.animeStart?.trim()?.takeIf { it.isNotEmpty() }
                    val animeEnd = muInfo?.animeEnd?.trim()?.takeIf { it.isNotEmpty() }
                    MangaAdaptationCard(
                        related?.anime, animeStart, animeEnd, upTo = animeEnding?.label,
                        nextLabel = animeEnding?.let { end ->
                            afterAnime?.let { filteredChapters[it].chapter } ?: if (end.partway) end.label else (kotlin.math.floor(end.chapter).toInt() + 1).toString()
                        },
                        onWatch = { a -> scope.launch { onOpenTitle(animeTitle(a)) } },
                        onReadNext = afterAnime?.takeIf { detail != null }?.let { at -> { openReader(filteredChapters, at, 0) } },
                    )
                    muInfo?.let { MangaAboutCard(it, detail?.title, detail?.altTitle, onOpenManga) }
                }
            }
        }

        related?.similar?.takeIf { it.isNotEmpty() }?.let { list -> item(key = "similar") { MangaSimilarRail(list, onOpenManga) } }

        // Chapters header & language filter
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${app.harbor.android.i18n.I18n.tr("Chapters")} (${filteredChapters.size})",
                        color = HarborColors.Ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val batch = batches[effectiveId]
                        if (filteredChapters.isNotEmpty() && detail != null) {
                            ChapterTool(Icons.Rounded.Search, "Search chapters", on = searchingChapters) { searchingChapters = !searchingChapters; searchOpened = searchingChapters; chapterQuery = "" }
                            ChapterTool(if (batch != null) Icons.Rounded.Pause else Icons.Rounded.Download, if (batch != null) "Pause downloads" else "Download all", on = batch != null) {
                                if (batch != null) MangaState.pauseBatch(effectiveId)
                                else MangaState.downloadAll(effectiveId, detail!!.title, detail?.cover, if (ascending) filteredChapters else filteredChapters.reversed())
                            }
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Surface)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable { ascending = !ascending },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.SwapVert, "Sort", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Surface)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable { refreshTick++ },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, "Refresh", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                batches[effectiveId]?.let { Text("Downloading ${it.done + 1} of ${it.total}", color = HarborColors.InkMuted, fontSize = 12.5.sp) }
                if (searchingChapters) app.harbor.android.ui.profile.ProfileTextField(
                    chapterQuery, { chapterQuery = it }, Modifier.fillMaxWidth(), placeholder = "Search chapters...", singleLine = true, leading = Icons.Rounded.Search,
                    startEditing = searchOpened,
                )
                if (langs.size > 1) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterPill("All (${chapters.size})", active = selectedLang == null) { selectedLang = null; scanlator = null }
                        langs.forEach { l ->
                            FilterPill("${languageFlag(l.code)} ${languageName(l.code)} (${l.count})", active = selectedLang == l.code) {
                                selectedLang = l.code
                                scanlator = null
                            }
                        }
                    }
                }
                if (groups.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterPill("All scanlators", active = scanlator == null) { scanlator = null }
                    groups.take(20).forEach { (name, count) -> FilterPill("$name ($count)", active = scanlator == name) { scanlator = name } }
                }
            }
        }

        if (chaptersLoading) {
            item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = HarborColors.Accent, modifier = Modifier.size(28.dp))
                }
            }
        } else if (filteredChapters.isEmpty()) {
            item {
                // A title from a backup can be here before its extension is; a universe, before any source.
                val noExtension = mangaId.startsWith("tachi_") && app.harbor.android.data.manga.MangaSources.routeById(mangaId) == null
                val noSource = !app.harbor.android.data.manga.MangaSources.hasAnySource()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        if (noExtension) "Install this manga's extension to read it."
                        else if (noSource) "Add a manga source to read this."
                        else "No chapters available from this source.",
                        color = HarborColors.InkSubtle,
                        fontSize = 14.sp,
                    )
                    if (noExtension || noSource) app.harbor.android.ui.HButton(onClick = onManageSources) { Text("Manage Sources & Extensions") }
                }
            }
        } else {
            if (shownChapters.isEmpty()) item { Text("No chapter matches your search.", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) }
            itemsIndexed(shownChapters, key = { idx, c -> "${c.id}_$idx" }) { idx, ch ->
                val isRead = ch.id in readSet || ch.serverRead
                val isDownloaded = ch.id in downloadedIds
                val activeDl = activeDownloads[ch.id]
                var chapterMenu by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        // Long-press: PC's chapter menu (use-manga-chapter-context.tsx).
                        .combinedClickable(
                            onClick = { openReader(filteredChapters, if (shownChapters === filteredChapters) idx else filteredChapters.indexOf(ch)) },
                            onLongClick = { chapterMenu = true },
                        )
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Only while it's open: working out "read up to here" walks the whole chapter list.
                    if (chapterMenu) ChapterMenu(
                        expanded = true,
                        isRead = isRead,
                        // The source's own chapter order, not the sorted view, so "up to here" means earlier chapters.
                        readThrough = remember(chapters, ch) { detail?.takeIf { (readThroughPlan(chapters, ch)?.ids?.size ?: 0) > 1 } },
                        onDismiss = { chapterMenu = false },
                        onToggleRead = {
                            if (isRead) MangaState.markChapterUnread(effectiveId, ch.id) else MangaState.markChapterRead(effectiveId, ch.id)
                        },
                        onReadThrough = { manga -> MangaState.markReadThrough(manga.copy(id = effectiveId), chapters, ch) },
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (ch.id == animeEndId) AnimeEndsTag()
                        Text(
                            chapterLabel(ch),
                            color = if (isRead) HarborColors.InkSubtle else HarborColors.Ink,
                            fontSize = 14.5.sp,
                            fontWeight = if (isRead) FontWeight.Normal else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = remember(ch) {
                            listOfNotNull(
                                ch.group?.takeIf { it.isNotBlank() },
                                ch.publishAt?.takeIf { it.isNotBlank() },
                                "${languageFlag(ch.language)} ${ch.language.uppercase()}",
                            ).joinToString(" · ")
                        }
                        Text(sub, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Mark read/unread toggle
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = if (isRead) "Mark unread" else "Mark read",
                        tint = if (isRead) HarborColors.Accent else HarborColors.InkSubtle.copy(alpha = 0.4f),
                        modifier = Modifier
                            .size(22.dp)
                            .clickable {
                                if (isRead) MangaState.markChapterUnread(effectiveId, ch.id)
                                else MangaState.markChapterRead(effectiveId, ch.id)
                            },
                    )
                    // Download button
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = activeDl == null && detail != null) {
                                if (isDownloaded) {
                                    MangaState.deleteDownloadedChapter(ch.id)
                                } else {
                                    MangaState.startChapterDownload(effectiveId, detail!!.title, detail?.cover, ch)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            activeDl != null -> CircularProgressIndicator(
                                progress = { if (activeDl.total > 0) activeDl.done.toFloat() / activeDl.total else 0f },
                                color = HarborColors.Accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            isDownloaded -> Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                            else -> Icon(Icons.Rounded.Download, "Download", tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(HarborColors.EdgeSoft.copy(alpha = 0.45f)))
            }
        }
    }

    if (metronOpen) metron?.let { link ->
        val title = detail?.title ?: return@let
        MetronSheet(link, title, listOfNotNull(title, detail?.altTitle), finishedIssues) { metronOpen = false }
    }

    if (comicVineOpen) comicVine?.let { link ->
        val title = detail?.title ?: return@let
        val listed = remember(filteredChapters) { filteredChapters.mapNotNull { Metron.issueNumber(title, it) }.toSet() }
        ComicVineSheet(link, title, listOfNotNull(title, detail?.altTitle), finishedIssues, listed, onRead = { number ->
            comicVineOpen = false
            filteredChapters.indexOfFirst { ch -> Metron.issueNumber(title, ch)?.let { Metron.sameNumber(it, number) } == true }
                .takeIf { it >= 0 }?.let { openReader(filteredChapters, it) }
        }) { comicVineOpen = false }
    }

    trackerOpen?.let { link ->
        val title = detail?.title ?: return@let
        // MangaUpdates answers with its nearest title, which can be another manga.
        val others = muInfo?.takeIf { isConfidentTitleMatch(title, it.title, it.altTitles) }?.let { listOf(it.title) + it.altTitles }.orEmpty()
        TrackerSheet(link, title, listOfNotNull(title, detail?.altTitle) + others) { trackerOpen = null }
    }

    if (topManga) TopMangaSheet(onOpenManga = { topManga = false; onOpenManga(it) }) { topManga = false }
    if (findSource) detail?.let { d -> FindOnSourcesSheet(d.title, onPick = { findSource = false; if (it != mangaId) onOpenManga(it) }) { findSource = false } }
    if (sharing && repository != null) detail?.let { d ->
        app.harbor.android.ui.HeroShareDialog(repository, app.harbor.android.data.Meta(id = mangaId, type = "manga", name = d.title, poster = d.cover)) { sharing = false }
    }

    if (showListDialog && detail != null) {
        AddToListSheet(detail!!, customLists) { showListDialog = false }
    }
}

/** The anime's own page, by the id the addons know best. */
private suspend fun animeTitle(a: MangaAdaptation): app.harbor.android.data.Meta {
    val own = "anilist:${a.anilistId}"
    val ids = runCatching { app.harbor.android.data.AnimeInfo.ids(own) }.getOrNull()
    return app.harbor.android.data.Meta(id = ids?.kitsu?.let { "kitsu:$it" } ?: own, type = if (a.format == "MOVIE") "movie" else "series", name = a.title, poster = a.cover, background = a.banner)
}

@Composable
private fun ChapterTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(36.dp).clip(CircleShape).background(if (on) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Surface)
        .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (on) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(18.dp)) }

/** Your manga lists, ticked where this title is in them, and a place to start another. */
@Composable
private fun AddToListSheet(manga: MangaSummary, lists: List<app.harbor.android.data.manga.MangaCustomList>, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    fun create() {
        if (name.isBlank()) return
        MangaState.toggleInList(MangaState.createList(name).id, manga)
        name = ""
    }
    app.harbor.android.ui.profile.ProfileModal("Add to Manga List", onClose) {
        if (lists.isEmpty()) app.harbor.android.ui.profile.ProfileModalEmpty(Icons.AutoMirrored.Rounded.PlaylistAdd, "No lists yet", "Name your first list and this manga goes straight in.")
        else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            lists.forEach { list ->
                val on = list.items.any { it.id == manga.id }
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(HarborColors.Elevated).border(1.dp, if (on) HarborColors.Accent else Color.Transparent, shape)
                        .clickable { MangaState.toggleInList(list.id, manga) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(34.dp, 50.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Raised)) {
                        list.items.firstOrNull()?.let { MangaCoverImage(it.cover, it.title, Modifier.fillMaxSize()) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(list.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (list.items.size == 1) "1 title" else "${list.items.size} titles", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                    }
                    Box(Modifier.size(24.dp).clip(CircleShape).background(if (on) HarborColors.Accent else Color.Transparent)
                        .border(1.5.dp, if (on) Color.Transparent else HarborColors.InkSubtle, CircleShape), contentAlignment = Alignment.Center) {
                        if (on) Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            app.harbor.android.ui.profile.ProfileTextField(name, { name = it }, Modifier.weight(1f), placeholder = "New list name", singleLine = true)
            val can = name.isNotBlank()
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (can) HarborColors.Ink else HarborColors.Elevated).clickable(enabled = can) { create() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, "Create list", tint = if (can) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
            }
        }
        app.harbor.android.ui.profile.ProfileModalButton("Done") { create(); onClose() }
    }
}

/** A chapter's long-press menu: read / unread, and "Mark read up to here" (PC b4905f026). */
@Composable
private fun ChapterMenu(
    expanded: Boolean,
    isRead: Boolean,
    readThrough: MangaSummary?,
    onDismiss: () -> Unit,
    onToggleRead: () -> Unit,
    onReadThrough: (MangaSummary) -> Boolean,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.DropdownMenu(expanded, onDismiss, containerColor = HarborColors.Elevated) {
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(if (isRead) "Mark as unread" else "Mark as read", color = HarborColors.Ink) },
            leadingIcon = { Icon(Icons.Rounded.CheckCircle, null, tint = HarborColors.InkMuted) },
            onClick = { onDismiss(); onToggleRead() },
        )
        readThrough?.let { manga ->
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("Mark read up to here", color = HarborColors.Ink) },
                leadingIcon = { Icon(Icons.Rounded.DoneAll, null, tint = HarborColors.InkMuted) },
                onClick = {
                    onDismiss()
                    if (!onReadThrough(manga)) {
                        app.harbor.android.i18n.I18n.toast(context, "Could not save the change. Private reading may be on.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }
}
