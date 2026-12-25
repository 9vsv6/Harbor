// Mirrors PC src/views/manga/manga-detail.tsx, manga-detail/chapter-list.tsx,
// manga-detail/add-to-list-button.tsx, mangaupdates-info.tsx, anime-coverage.tsx, and collection-badge.tsx.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.harbor.android.ui.manga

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
    var expandedDesc by rememberSaveable { mutableStateOf(false) }
    var showListDialog by remember { mutableStateOf(false) }
    val tracking = rememberMangaTracking(detail?.title, trackers)
    var trackerOpen by remember(mangaId) { mutableStateOf<TrackerLink?>(null) }
    val metron = rememberMetron(detail?.title, trackers.metron)
    var metronOpen by remember(mangaId) { mutableStateOf(false) }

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
        onRead(d, list, idx, startPage, context)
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
        }
    }
    // MangaUpdates has no comics, so for one it answers with some manga's picture and story.
    LaunchedEffect(metron?.series, muInfo) {
        val info = muInfo ?: return@LaunchedEffect
        val title = detail?.title ?: return@LaunchedEffect
        if (metron?.series != null && !isConfidentTitleMatch(title, info.title, info.altTitles)) muInfo = null
    }
    LaunchedEffect(mangaId, chapters, muInfo) {
        if (chapters.isNotEmpty()) keptDetails[mangaId] = KeptDetail(chapters, muInfo)
    }

    val langs = remember(chapters) { chapterLanguages(chapters) }
    val filteredChapters = remember(chapters, selectedLang, ascending) {
        val base = if (selectedLang == null) chapters else chapters.filter { it.language == selectedLang }
        if (ascending) base.reversed() else base
    }
    // Looked up once per change, not once per row: a long manga has thousands of chapters.
    val downloadedIds = remember(downloads) { downloads.mapTo(HashSet()) { it.chapterId } }
    val animeEnding = remember(muInfo) { MangaUpdatesApi.animeEnding(muInfo?.animeEnd) }
    val afterAnime = remember(animeEnding, filteredChapters) { animeEnding?.resumeIndex(filteredChapters) }
    val badges = remember(detail?.title) { detail?.title?.let(::collectionsForTitle).orEmpty() }
    val barInset = LocalBarInset.current

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(HarborColors.Canvas),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = barInset + 32.dp),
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
                            ).joinToString(" · ")
                            if (metaLine.isNotEmpty()) {
                                Text(metaLine, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2)
                            }
                            if (muInfo?.rating != null || tracking.isNotEmpty() || metron != null) FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                muInfo?.rating?.let { rating ->
                                    Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                        Text(
                                            String.format("%.2f", rating) + (muInfo?.rankYear?.let { " · #$it" } ?: ""),
                                            color = HarborColors.Ink,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                                tracking.forEach { link -> TrackerPill(link) { trackerOpen = link } }
                                metron?.let { MetronPill(it) { metronOpen = true } }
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

                    // Action buttons: Read / Resume, Favorite, Add to List
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val resumeIdx = if (canResume) {
                            progress?.let { p -> filteredChapters.indexOfFirst { it.id == p.chapterId }.takeIf { it >= 0 } }
                        } else null
                        val readLabel = when {
                            resumeIdx != null -> "${app.harbor.android.i18n.I18n.tr("Resume")} ${progress?.chapterLabel ?: ""}"
                            filteredChapters.isNotEmpty() -> "Start reading"
                            else -> "No chapters"
                        }
                        Row(
                            Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (filteredChapters.isNotEmpty()) HarborColors.Ink else HarborColors.Elevated)
                                .clickable(enabled = filteredChapters.isNotEmpty() && detail != null) {
                                    val idx = resumeIdx ?: if (ascending) 0 else filteredChapters.lastIndex
                                    val startPage = if (resumeIdx != null && progress?.upNext != true) {
                                        ((progress?.page ?: 1) - 1).coerceAtLeast(0)
                                    } else 0
                                    openReader(filteredChapters, idx, startPage)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.MenuBook,
                                null,
                                tint = if (filteredChapters.isNotEmpty()) HarborColors.Canvas else HarborColors.InkSubtle,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                readLabel,
                                color = if (filteredChapters.isNotEmpty()) HarborColors.Canvas else HarborColors.InkSubtle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // PC's row: Favorite (heart), Rate, Add to list, Downloads.
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(if (isFav) HarborColors.Accent.copy(alpha = 0.2f) else HarborColors.Elevated)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(enabled = detail != null) { detail?.let { MangaState.toggleFavorite(it) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                androidx.compose.ui.res.painterResource(if (isFav) app.harbor.android.R.drawable.ui_unfavorite else app.harbor.android.R.drawable.ui_favorite),
                                if (isFav) "Remove favorite" else "Add favorite",
                                tint = if (isFav) HarborColors.Accent else HarborColors.Ink,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        if (repository != null) {
                            val myRating = repository.shelves.collectAsState().value.ratings[mangaId]
                            Box(
                                Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (myRating != null) HarborColors.Ink.copy(alpha = 0.15f) else HarborColors.Elevated)
                                    .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                    .clickable(enabled = detail != null) { showRateDialog = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (myRating != null) Text("$myRating", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                else Icon(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.ui_rate), "Rate this", tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
                            }
                            if (showRateDialog && detail != null) {
                                val d = detail!!
                                app.harbor.android.ui.RatingDialog(d.title, d.cover, myRating, onClose = { showRateDialog = false }) { value ->
                                    repository.rate(app.harbor.android.data.Meta(id = mangaId, type = "manga", name = d.title, poster = d.cover), value)
                                    showRateDialog = false
                                }
                            }
                        }

                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Elevated)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(enabled = detail != null) { showListDialog = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, "Add to list", tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
                        }

                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Elevated)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(onClick = onOpenDownloads),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Download, "Downloads", tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
                        }
                    }

                    // Manual reading-status toggle (mirrors PC manga-detail.tsx)
                    if (detail != null) {
                        val isCompleted = titleStatus == MangaTitleStatus.COMPLETED
                        val toggleEnabled = !prefs.privateReading
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (isCompleted) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Elevated)
                                .border(
                                    1.dp,
                                    if (isCompleted) HarborColors.Accent.copy(alpha = 0.4f) else HarborColors.EdgeSoft,
                                    RoundedCornerShape(50),
                                )
                                .clickable(enabled = toggleEnabled) {
                                    MangaState.setTitleStatus(
                                        manga = detail!!,
                                        status = if (isCompleted) MangaTitleStatus.READING else MangaTitleStatus.COMPLETED,
                                    )
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = when {
                                    !toggleEnabled -> HarborColors.InkSubtle
                                    isCompleted -> HarborColors.Accent
                                    else -> HarborColors.Ink
                                },
                                modifier = Modifier.size(17.dp),
                            )
                            Text(
                                if (isCompleted) "Mark as reading" else "Mark as completed",
                                color = when {
                                    !toggleEnabled -> HarborColors.InkSubtle
                                    isCompleted -> HarborColors.Accent
                                    else -> HarborColors.Ink
                                },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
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

                    // Anime adaptation coverage card (mirrors PC anime-coverage.tsx)
                    if (animeEnding != null && filteredChapters.isNotEmpty() && detail != null) {
                        val nextChIdx = afterAnime
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(HarborColors.Elevated.copy(alpha = 0.65f))
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                                .clickable(enabled = nextChIdx != null) {
                                    if (nextChIdx != null) openReader(filteredChapters, nextChIdx, 0)
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.Tv, null, tint = HarborColors.Accent, modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Continue from Anime", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Anime adapts up to Ch. ${animeEnding.label}" + (if (nextChIdx != null) " · Tap to start Ch. ${filteredChapters[nextChIdx].chapter}" else ""),
                                    color = HarborColors.InkMuted,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }

                    // MangaUpdates genres & related
                    muInfo?.let { mu ->
                        if (mu.genres.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                mu.genres.take(10).forEach { g ->
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(HarborColors.Surface)
                                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                    ) {
                                        Text(g, color = HarborColors.InkMuted, fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                        if (mu.recommendations.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Related & Recommended", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    mu.recommendations.take(10).forEach { rec ->
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(HarborColors.Elevated)
                                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                                                .clickable { onOpenManga(makePortableMangaId(rec.title)) }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            NameText(rec.title, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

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
                if (langs.size > 1) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterPill("All (${chapters.size})", active = selectedLang == null) { selectedLang = null }
                        langs.forEach { l ->
                            FilterPill("${languageFlag(l.code)} ${languageName(l.code)} (${l.count})", active = selectedLang == l.code) {
                                selectedLang = l.code
                            }
                        }
                    }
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
            itemsIndexed(filteredChapters, key = { idx, c -> "${c.id}_$idx" }) { idx, ch ->
                val isRead = ch.id in readSet
                val isDownloaded = ch.id in downloadedIds
                val activeDl = activeDownloads[ch.id]
                var chapterMenu by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        // Long-press: PC's chapter menu (use-manga-chapter-context.tsx).
                        .combinedClickable(
                            onClick = { openReader(filteredChapters, idx, 0) },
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
        val finished = remember(chapters, readSet) { chapters.filter { it.id in readSet }.mapNotNull { Metron.issueNumber(title, it) }.toSet() }
        MetronSheet(link, title, listOfNotNull(title, detail?.altTitle), finished) { metronOpen = false }
    }

    trackerOpen?.let { link ->
        val title = detail?.title ?: return@let
        // MangaUpdates answers with its nearest title, which can be another manga.
        val others = muInfo?.takeIf { isConfidentTitleMatch(title, it.title, it.altTitles) }?.let { listOf(it.title) + it.altTitles }.orEmpty()
        TrackerSheet(link, title, listOfNotNull(title, detail?.altTitle) + others) { trackerOpen = null }
    }

    if (showListDialog && detail != null) {
        AddToListSheet(detail!!, customLists) { showListDialog = false }
    }
}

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
