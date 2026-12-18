// Mirrors PC src/views/manga/manga-detail.tsx, manga-detail/chapter-list.tsx,
// manga-detail/add-to-list-button.tsx, mangaupdates-info.tsx, anime-coverage.tsx, and collection-badge.tsx.
@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.harbor.android.ui.manga

import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.DoneAll
import app.harbor.android.data.manga.readThroughPlan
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
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import app.harbor.android.data.manga.AniListMangaLists
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaCompletionContext
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.MangaTrackerListItem
import app.harbor.android.data.manga.MangaUpdatesApi
import app.harbor.android.data.manga.MangaUpdatesInfo
import app.harbor.android.data.manga.badgeAssetForCollection
import app.harbor.android.data.manga.chapterLabel
import app.harbor.android.data.manga.chapterLanguages
import app.harbor.android.data.manga.collectionsForTitle
import app.harbor.android.data.manga.languageFlag
import app.harbor.android.data.manga.languageName
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.data.manga.mangaCompletionContext
import app.harbor.android.data.manga.reconcileTitleProgress
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaDetailScreen(
    mangaId: String,
    trackers: TrackerSettings = TrackerSettings(),
    onBack: () -> Unit,
    onOpenManga: (String) -> Unit,
    onRead: (MangaSummary, List<MangaChapter>, Int, Int?, MangaCompletionContext?) -> Unit,
    onOpenDownloads: () -> Unit,
    repository: app.harbor.android.data.Repository? = null,
) {
    val scope = rememberCoroutineScope()
    var detail by remember(mangaId) { mutableStateOf(MangaApi.seedFor(mangaId)) }
    var showRateDialog by remember(mangaId) { mutableStateOf(false) }
    var chapters by remember(mangaId) { mutableStateOf<List<MangaChapter>>(emptyList()) }
    var muInfo by remember(mangaId) { mutableStateOf<MangaUpdatesInfo?>(null) }
    var loading by remember(mangaId) { mutableStateOf(true) }
    var chaptersLoading by remember(mangaId) { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var selectedLang by remember(mangaId) { mutableStateOf<String?>(null) }
    var ascending by remember { mutableStateOf(false) }
    var expandedDesc by remember { mutableStateOf(false) }
    var showListDialog by remember { mutableStateOf(false) }
    var anilistEntry by remember(mangaId) { mutableStateOf<MangaTrackerListItem?>(null) }
    var showTrackerDialog by remember { mutableStateOf(false) }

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
        chaptersLoading = true
        val loadedDetail = MangaApi.detail(mangaId)
        if (loadedDetail != null) detail = loadedDetail
        loading = false
        val loadedChapters = MangaApi.chapters(mangaId, refresh = refreshTick > 0)
        chapters = loadedChapters
        chaptersLoading = false
        val titleForMu = (loadedDetail ?: detail)?.title
        if (!titleForMu.isNullOrBlank()) {
            muInfo = MangaUpdatesApi.lookup(titleForMu)
            val aniAuth = trackers.anilist
            if (aniAuth?.accessToken != null) {
                anilistEntry = AniListMangaLists.findByTitle(aniAuth, titleForMu)
            }
        }
    }

    val langs = remember(chapters) { chapterLanguages(chapters) }
    val filteredChapters = remember(chapters, selectedLang, ascending) {
        val base = if (selectedLang == null) chapters else chapters.filter { it.language == selectedLang }
        if (ascending) base.reversed() else base
    }
    val animeEndCh = remember(muInfo) { MangaUpdatesApi.animeEndChapter(muInfo) }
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
                                detail?.status ?: muInfo?.status,
                                detail?.year?.toString() ?: muInfo?.year,
                            ).joinToString(" · ")
                            if (metaLine.isNotEmpty()) {
                                Text(metaLine, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2)
                            }
                            muInfo?.rating?.let { rating ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                    Text(
                                        String.format("%.2f", rating) + (muInfo?.rankYear?.let { " · #$it" } ?: ""),
                                        color = HarborColors.Ink,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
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
                                        "Reading status: $statusLabel",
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
                            resumeIdx != null -> "Resume ${progress?.chapterLabel ?: ""}"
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

                    // AniList manga status & progress pill (mirrors PC manga-detail tracker controls)
                    if (trackers.anilist?.accessToken != null && anilistEntry != null) {
                        val entry = anilistEntry!!
                        val statusText = AniListMangaLists.STATUS_OPTIONS.firstOrNull { it.first == entry.status }?.second ?: "Add to AniList"
                        val progressText = if (entry.status.isNotBlank()) {
                            " · Ch. ${entry.progress}" + (entry.totalChapters?.let { "/$it" } ?: "")
                        } else ""
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (entry.status.isNotBlank()) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Elevated)
                                .border(1.dp, if (entry.status.isNotBlank()) HarborColors.Accent.copy(alpha = 0.5f) else HarborColors.EdgeSoft, RoundedCornerShape(50))
                                .clickable { showTrackerDialog = true }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            coil.compose.AsyncImage(
                                model = "file:///android_asset/anilist.png",
                                contentDescription = "AniList",
                                modifier = Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)),
                            )
                            Text(
                                "$statusText$progressText",
                                color = if (entry.status.isNotBlank()) HarborColors.Accent else HarborColors.Ink,
                                fontSize = 12.5.sp,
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
                    if (animeEndCh != null && filteredChapters.isNotEmpty() && detail != null) {
                        val nextChIdx = filteredChapters.indexOfFirst {
                            (it.chapter?.toDoubleOrNull()?.toInt() ?: -1) == animeEndCh + 1
                        }.takeIf { it >= 0 }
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
                                    "Anime adapts up to Ch. $animeEndCh" + (if (nextChIdx != null) " · Tap to start Ch. ${animeEndCh + 1}" else ""),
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
                                            Text(rec.title, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 1)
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
                        "Chapters (${filteredChapters.size})",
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
                Text(
                    "No chapters available from this source.",
                    color = HarborColors.InkSubtle,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            }
        } else {
            itemsIndexed(filteredChapters, key = { idx, c -> "${c.id}_$idx" }) { idx, ch ->
                val isRead = ch.id in readSet
                val isDownloaded = downloads.any { it.chapterId == ch.id }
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
                    ChapterMenu(
                        expanded = chapterMenu,
                        isRead = isRead,
                        // The source's own chapter order, not the sorted view, so "up to here" means earlier chapters.
                        readThrough = detail?.takeIf { (readThroughPlan(chapters, ch)?.ids?.size ?: 0) > 1 },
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
                        val sub = listOfNotNull(
                            ch.group?.takeIf { it.isNotBlank() },
                            ch.publishAt?.takeIf { it.isNotBlank() },
                            "${languageFlag(ch.language)} ${ch.language.uppercase()}",
                        ).joinToString(" · ")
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

    if (showTrackerDialog && anilistEntry != null && trackers.anilist != null) {
        val entry = anilistEntry!!
        val auth = trackers.anilist!!
        var pickedStatus by remember(entry) { mutableStateOf(entry.status.ifBlank { "CURRENT" }) }
        var pickedProgress by remember(entry) { mutableIntStateOf(entry.progress) }
        AlertDialog(
            onDismissRequest = { showTrackerDialog = false },
            containerColor = HarborColors.Elevated,
            title = { Text("AniList Manga Status", color = HarborColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AniListMangaLists.STATUS_OPTIONS.forEach { (code, label) ->
                            val selected = pickedStatus == code
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) HarborColors.Accent else HarborColors.Surface)
                                    .border(1.dp, if (selected) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(50))
                                    .clickable { pickedStatus = code }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(label, color = if (selected) HarborColors.Canvas else HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Chapters read", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "−",
                                color = HarborColors.Ink,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(HarborColors.Surface)
                                    .clickable { if (pickedProgress > 0) pickedProgress-- }
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                            Text(
                                "$pickedProgress" + (entry.totalChapters?.let { " / $it" } ?: ""),
                                color = HarborColors.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "+",
                                color = HarborColors.Ink,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(HarborColors.Surface)
                                    .clickable {
                                        val cap = entry.totalChapters
                                        if (cap == null || pickedProgress < cap) pickedProgress++
                                    }
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val targetStatus = pickedStatus
                    val targetProg = pickedProgress
                    showTrackerDialog = false
                    scope.launch {
                        val ok = AniListMangaLists.saveEntry(auth, entry.mediaId, status = targetStatus, progress = targetProg)
                        if (ok) {
                            anilistEntry = entry.copy(status = targetStatus, progress = targetProg)
                            MangaState.emitToast("Updated AniList: ${AniListMangaLists.STATUS_OPTIONS.firstOrNull { it.first == targetStatus }?.second ?: targetStatus} · Ch. $targetProg")
                        }
                    }
                }) { Text("Save", color = HarborColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { showTrackerDialog = false }) { Text("Cancel", color = HarborColors.InkMuted) }
            },
        )
    }

    if (showListDialog && detail != null) {
        var newListName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showListDialog = false },
            containerColor = HarborColors.Elevated,
            title = { Text("Add to Manga List", color = HarborColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    customLists.forEach { list ->
                        val present = list.items.any { it.id == detail!!.id }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(HarborColors.Surface)
                                .clickable { MangaState.toggleInList(list.id, detail!!) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(list.name, color = HarborColors.Ink, fontSize = 14.sp)
                            if (present) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newListName,
                            onValueChange = { newListName = it },
                            placeholder = { Text("New list name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Accent)
                                .clickable {
                                    if (newListName.isNotBlank()) {
                                        val created = MangaState.createList(newListName)
                                        MangaState.toggleInList(created.id, detail!!)
                                        newListName = ""
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Add, "Create list", tint = Color(0xFF1A1206))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showListDialog = false }) { Text("Done", color = HarborColors.Accent) } },
        )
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
                        android.widget.Toast.makeText(context, "Could not save the change. Private reading may be on.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }
}
