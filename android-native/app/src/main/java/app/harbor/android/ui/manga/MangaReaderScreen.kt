// Mirrors PC src/views/manga/manga-reader.tsx, src/views/manga/manga-reader/*,
// and src/components/reader-background/*.
package app.harbor.android.ui.manga

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.geometry.Size
import coil.size.Dimension
import coil.size.Precision
import coil.size.Scale
import app.harbor.android.data.manga.MangaPageLoads
import app.harbor.android.data.manga.openAt
import app.harbor.android.data.manga.MangaPageLoads.forManga
import app.harbor.android.data.manga.MangaPageLoads.mangaPage
import app.harbor.android.data.manga.TallPages
import kotlin.math.roundToInt
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.TrackerSettings
import app.harbor.android.data.manga.BookPhysics
import app.harbor.android.data.manga.BorderCrop
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaCompletionContext
import app.harbor.android.data.manga.MangaPage
import app.harbor.android.data.manga.MangaProgressEntry
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.MangaTrackerSync
import app.harbor.android.data.manga.MetronSync
import app.harbor.android.data.manga.ReaderBg
import app.harbor.android.data.manga.ReaderFit
import app.harbor.android.data.manga.ReaderMode
import app.harbor.android.data.manga.SpreadLayout
import app.harbor.android.data.manga.chapterLabel
import app.harbor.android.data.manga.finishedTitleStatus
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MangaReaderScreen(
    manga: MangaSummary,
    chapters: List<MangaChapter>,
    initialIndex: Int,
    initialPage: Int = 0,
    trackers: TrackerSettings,
    completionContext: MangaCompletionContext? = null,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by MangaState.prefs.collectAsState()
    val bookmarks by MangaState.bookmarks.collectAsState()

    // PC use-night-reading.ts: saved prefs are normalized before use, so a bad value falls back.
    val night = remember(prefs.night) { prefs.night.normalized() }
    val nightActive = rememberNightActive(night)
    val nightFilter = remember(night, nightActive) {
        if (nightActive) night.matrix()?.let { ColorFilter.colorMatrix(ColorMatrix(it)) } else null
    }

    var chapterIdx by remember(initialIndex) { mutableIntStateOf(initialIndex.coerceIn(0, maxOf(0, chapters.lastIndex))) }
    val currentChapter = chapters.getOrNull(chapterIdx)

    var pages by remember(chapterIdx) { mutableStateOf<List<MangaPage>>(emptyList()) }
    var loading by remember(chapterIdx) { mutableStateOf(true) }
    var error by remember(chapterIdx) { mutableStateOf<String?>(null) }

    var currentPage by remember(chapterIdx) { mutableIntStateOf(if (chapterIdx == initialIndex) initialPage.coerceAtLeast(0) else chapters.getOrNull(chapterIdx)?.openAt(MangaState.readChapters.value[manga.id].orEmpty(), MangaState.progressFor(manga.id)) ?: 0) }
    var pendingJumpPage by remember { mutableStateOf<Int?>(null) }
    val readerFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { readerFocus.requestFocus() } }
    var hudVisible by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var bookmarksOpen by remember { mutableStateOf(false) }
    var pageJumpOpen by remember { mutableStateOf(false) }

    // Pinch / double-tap zoom over every reading mode (ReaderZoom.kt)
    val zoom = remember { ReaderZoomState() }
    val stripMode = prefs.readerMode == ReaderMode.LONG || prefs.readerMode == ReaderMode.LONG_H
    zoom.minScale = if (stripMode) ReaderZoomState.STRIP_MIN_SCALE else 1f
    // Turning a page starts it unzoomed; scrolling a strip keeps the zoom.
    LaunchedEffect(currentPage) { if (prefs.readerMode != ReaderMode.LONG && prefs.readerMode != ReaderMode.LONG_H) zoom.reset() }
    // Auto-scroll state (Long strip mode)
    var autoScrollOn by remember { mutableStateOf(false) }
    var autoScrollSpeed by remember { mutableFloatStateOf(1.2f) }

    // Track wide pages for Smart Spreads
    val widePages = remember(chapterIdx) { mutableStateMapOf<Int, Boolean>() }
    // Width / height of the strip pages seen so far, so one scrolled back to keeps its place while it loads again.
    val pageRatios = remember(chapterIdx) { mutableStateMapOf<Int, Float>() }
    // Book 3D page flip animatable (-1f..1f)
    val bookTurnAnim = remember { Animatable(0f) }

    // Adaptive preload & prepared-chapters cache (mirrors PC adaptive-preload.ts + prepared-chapters.ts)
    val readingPace = remember { app.harbor.android.data.manga.upscale.ReadingPace() }
    val preparedChapters = remember { app.harbor.android.data.manga.upscale.PreparedChapters<List<MangaPage>>() }
    val deviceMemGiB = remember { app.harbor.android.data.manga.upscale.AdaptivePreload.deviceMemoryGiB(context) }
    val appSettings = app.harbor.android.ui.HarborDisplay.settings

    val longListState = rememberLazyListState()
    val horizListState = rememberLazyListState()

    BackHandler {
        when {
            settingsOpen -> settingsOpen = false
            bookmarksOpen -> bookmarksOpen = false
            pageJumpOpen -> pageJumpOpen = false
            else -> onClose()
        }
    }

    // Load chapter pages (checking PreparedChapters first for instant chapter transitions)
    LaunchedEffect(currentChapter?.id) {
        val ch = currentChapter ?: return@LaunchedEffect
        readingPace.reset()
        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.activateChapter("${manga.id}:${ch.id}")
        loading = true
        error = null
        pages = emptyList()
        val loaded = preparedChapters.take(ch.id) ?: MangaApi.pageUrls(ch.id)
        if (loaded.isEmpty()) {
            error = "Could not load pages for ${chapterLabel(ch)}."
        } else {
            pages = loaded
            val targetPage = pendingJumpPage?.also { pendingJumpPage = null } ?: currentPage
            currentPage = targetPage.coerceIn(0, loaded.lastIndex)
            // The strip lists are only composed once loading is off, and scrollToItem waits for their
            // first layout: clear loading first, or the reader spins forever in the long-strip modes.
            loading = false
            if (prefs.readerMode == ReaderMode.LONG) {
                longListState.scrollToItem(currentPage)
            } else if (prefs.readerMode == ReaderMode.LONG_H) {
                horizListState.scrollToItem(currentPage)
            }
        }
        loading = false
    }

    val view = androidx.compose.ui.platform.LocalView.current
    val screen = androidx.compose.ui.unit.IntSize(view.width, view.height)
    // Asked for already in this chapter: turning a page must not start the same downloads again.
    val askedAhead = remember(pages) { mutableSetOf<Pair<Int, MangaPageLoads.Use>>() }
    val loadsAhead = remember(pages) { mutableListOf<coil.request.Disposable>() }
    androidx.compose.runtime.DisposableEffect(pages) { onDispose { loadsAhead.forEach { it.dispose() } } }
    val preparing = remember { mutableSetOf<String>() }

    // Adaptive page preloading + foreground ONNX upscaling + next-chapter preparation
    val latestPage by androidx.compose.runtime.rememberUpdatedState(currentPage)
    LaunchedEffect(currentPage, pages, appSettings.mangaUpscaleEnabled, appSettings.mangaUpscaleQuality) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pages.isEmpty()) return@LaunchedEffect
        val paceSec = readingPace.sample(currentPage)
        val plan = app.harbor.android.data.manga.upscale.AdaptivePreload.plan(
            app.harbor.android.data.manga.upscale.PreloadSignals(
                secondsPerPage = paceSec,
                secondsPerFetch = 1.5,
                deviceMemoryGiB = deviceMemGiB,
            ),
        )
        val loader = context.imageLoader
        fun load(idx: Int, use: MangaPageLoads.Use) {
            val p = pages.getOrNull(idx) ?: return
            if (!askedAhead.add(idx to use)) return
            loadsAhead += loader.enqueue(
                ImageRequest.Builder(context)
                    .mangaPage(p, use)
                    .apply { if (use == MangaPageLoads.Use.NEXT) drawnAs(prefs.readerMode, prefs.readerFit, screen) }
                    .listener(
                        onCancel = { askedAhead.remove(idx to use) },
                        onError = { _, _ -> askedAhead.remove(idx to use) },
                    )
                    .build(),
            )
        }
        // The next one ready to draw (two in a spread), the ones after it as files.
        val ready = if (prefs.readerMode == ReaderMode.DOUBLE || prefs.readerMode == ReaderMode.BOOK) 3 else 1
        for (offset in 1..maxOf(plan.pages, MIN_PAGES_AHEAD)) {
            load(currentPage + offset, if (offset <= ready) MangaPageLoads.Use.NEXT else MangaPageLoads.Use.AHEAD)
        }
        // Prepare next chapter when nearing the end of the current chapter
        if (currentPage >= (pages.size - plan.leadPages).coerceAtLeast(0)) {
            val nextIdx = (if (chapters.size < 2 || (chapters.first().chapter?.toDoubleOrNull() ?: 0.0) >= (chapters.last().chapter?.toDoubleOrNull() ?: 0.0)) chapterIdx - 1 else chapterIdx + 1)
                .takeIf { it in chapters.indices }
            val nextCh = nextIdx?.let { chapters[it] }
            if (nextCh != null && preparing.add(nextCh.id)) {
                scope.launch {
                    // The page on screen has only just been asked for.
                    delay(NEXT_CHAPTER_AFTER_MS)
                    MangaPageLoads.afterShown()
                    val nextPages = MangaApi.pageUrls(nextCh.id)
                    if (nextPages.isNotEmpty()) {
                        preparedChapters.put(nextCh.id, nextPages)
                        loader.enqueue(ImageRequest.Builder(context).mangaPage(nextPages.first(), MangaPageLoads.Use.AHEAD).build())
                    } else {
                        preparing.remove(nextCh.id)
                    }
                }
            }
        }
        // Foreground ONNX upscaling of current page + next 2 pages (background WorkManager yields while active)
        if (appSettings.mangaUpscaleEnabled) {
            val reqQuality = if (appSettings.mangaUpscaleQuality == "best") {
                app.harbor.android.data.manga.upscale.RequestedUpscaleQuality.BEST
            } else {
                app.harbor.android.data.manga.upscale.RequestedUpscaleQuality.FAST
            }
            app.harbor.android.data.manga.upscale.MangaUpscaleEngine.whileReading {
                for (offset in 0..2) {
                    val idx = currentPage + offset
                    if (idx !in pages.indices) break
                    val p = pages[idx]
                    val key = "${manga.id}:${ch.id}:$idx"
                    runCatching {
                        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.enhancePage(
                            key = key,
                            url = p.url,
                            headers = p.headers,
                            quality = reqQuality,
                            autoDownload = appSettings.mangaUpscaleAutoDownload,
                            // Once the reader has moved on, the page being worked on makes room for the one on screen.
                            isValid = { idx in latestPage..latestPage + 2 },
                        )
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                }
            }
        }
    }

    // Chapters are typically newest-first in chapter list, so "next chapter" is chapterIdx - 1 (higher number)
    // unless chapters are ascending. Detect direction from first/last chapter numbers.
    val newestFirst = remember(chapters) {
        if (chapters.size < 2) true
        else {
            val first = chapters.first().chapter?.toDoubleOrNull() ?: 0.0
            val last = chapters.last().chapter?.toDoubleOrNull() ?: 0.0
            first >= last
        }
    }
    fun nextChapterIndex(): Int? = (if (newestFirst) chapterIdx - 1 else chapterIdx + 1).takeIf { it in chapters.indices }
    fun prevChapterIndex(): Int? = (if (newestFirst) chapterIdx + 1 else chapterIdx - 1).takeIf { it in chapters.indices }

    val nextIdxForCurrent = nextChapterIndex()
    val atLastChapter = nextIdxForCurrent == null
    val titleCompleted = atLastChapter &&
        currentChapter?.let { finishedTitleStatus(it, completionContext) } == MangaTitleStatus.COMPLETED

    // Record progress & sync trackers at chapter end
    LaunchedEffect(currentPage, pages.size, currentChapter?.id, completionContext) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pages.isEmpty()) return@LaunchedEffect
        val completed = currentPage >= pages.lastIndex
        val titleStatus = if (completed && nextChapterIndex() == null) {
            finishedTitleStatus(ch, completionContext)
        } else null
        MangaState.recordProgress(
            MangaProgressEntry(
                id = manga.id,
                title = manga.title,
                cover = manga.cover,
                sourceId = manga.sourceId,
                chapterId = ch.id,
                chapterNumber = ch.chapter,
                chapterLabel = chapterLabel(ch),
                page = currentPage + 1,
                totalPages = pages.size,
                fraction = (currentPage + 1).toFloat() / pages.size.toFloat(),
                completed = completed,
                titleStatus = titleStatus,
            ),
        )
        if (completed) {
            MetronSync.finished(trackers.metron, manga.title, ch)
            val chNum = ch.chapter?.toDoubleOrNull()?.toInt()
            if (chNum != null && chNum > 0) {
                scope.launch { MangaTrackerSync.syncChapter(trackers, manga.title, chNum) }
            }
        }
    }

    // Sync Long-strip scroll position -> currentPage. A last page shorter than the screen never becomes the
    // first one showing, so once it's all in view it's the page you're on.
    fun stripPage(list: LazyListState): Int {
        val last = pages.lastIndex
        val end = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == last }
        val finished = end != null && pageRatios[last] != null && end.offset + end.size <= list.layoutInfo.viewportEndOffset + 1
        return if (finished) last else list.firstVisibleItemIndex.coerceIn(0, maxOf(0, last))
    }
    val longPage by remember(chapterIdx) { derivedStateOf { stripPage(longListState) } }
    LaunchedEffect(longPage, prefs.readerMode) {
        if (prefs.readerMode == ReaderMode.LONG && pages.isNotEmpty()) currentPage = longPage
    }

    val horizPage by remember(chapterIdx) { derivedStateOf { stripPage(horizListState) } }
    LaunchedEffect(horizPage, prefs.readerMode) {
        if (prefs.readerMode == ReaderMode.LONG_H && pages.isNotEmpty()) currentPage = horizPage
    }

    // Auto-scroll loop for Long Strip
    LaunchedEffect(autoScrollOn, autoScrollSpeed, prefs.readerMode) {
        while (autoScrollOn && prefs.readerMode == ReaderMode.LONG) {
            longListState.scrollBy(autoScrollSpeed * 4f)
            delay(16L)
        }
    }

    val spreads = remember(pages.size, widePages.size, prefs.singleCover, prefs.smartSpreads) {
        SpreadLayout.buildSpreads(
            pageCount = pages.size,
            widePages = widePages.filterValues { it }.keys,
            singleCover = prefs.singleCover,
            smartSpreads = prefs.smartSpreads,
        )
    }

    fun goPage(delta: Int) {
        if (pages.isEmpty()) return
        val mode = prefs.readerMode
        if (mode == ReaderMode.DOUBLE || mode == ReaderMode.BOOK) {
            val curSpread = SpreadLayout.spreadIndexForPage(spreads, currentPage)
            val targetSpread = curSpread + delta
            if (targetSpread in spreads.indices) {
                if (mode == ReaderMode.BOOK) {
                    scope.launch {
                        bookTurnAnim.snapTo(if (delta > 0) 1f else -1f)
                        currentPage = spreads[targetSpread].first()
                        bookTurnAnim.animateTo(0f, tween(340))
                    }
                } else {
                    currentPage = spreads[targetSpread].first()
                }
            } else if (delta > 0 && prefs.autoNextChapter) {
                nextChapterIndex()?.let { chapterIdx = it; currentPage = 0 }
            } else if (delta < 0) {
                prevChapterIndex()?.let { chapterIdx = it; currentPage = 0 }
            }
        } else {
            val target = currentPage + delta
            if (target in pages.indices) {
                currentPage = target
                if (mode == ReaderMode.LONG) scope.launch { longListState.animateScrollToItem(target) }
                else if (mode == ReaderMode.LONG_H) scope.launch { horizListState.animateScrollToItem(target) }
            } else if (delta > 0 && prefs.autoNextChapter) {
                nextChapterIndex()?.let { chapterIdx = it; currentPage = 0 }
            } else if (delta < 0) {
                prevChapterIndex()?.let { chapterIdx = it; currentPage = 0 }
            }
        }
    }

    fun stepLogical(forward: Boolean) = goPage(if (forward) 1 else -1)

    val bgColor = Color(prefs.readerBg.hex)
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch { MangaState.saveCustomBackground(uri) }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(bgColor)
            .focusRequester(readerFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionRight, Key.VolumeDown -> {
                        stepLogical(!prefs.rtl)
                        true
                    }
                    Key.DirectionLeft, Key.VolumeUp -> {
                        stepLogical(prefs.rtl)
                        true
                    }
                    Key.Spacebar -> {
                        stepLogical(true)
                        true
                    }
                    else -> false
                }
            },
    ) {
        // Custom reader background image (mirrors src/components/reader-background/*)
        prefs.customBgPath?.let { path ->
            val f = File(path)
            if (f.exists()) {
                AsyncImage(
                    model = f,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    alpha = 0.35f,
                )
            }
        }

        // Main reading surface, inside the pinch/double-tap zoom (ReaderZoom.kt)
        Box(Modifier.fillMaxSize().readerZoomGestures(zoom, panVertical = prefs.readerMode != ReaderMode.LONG && prefs.readerMode != ReaderMode.LONG_H)) {
        Box(Modifier.fillMaxSize().readerZoomLayer(zoom), contentAlignment = Alignment.Center) {
        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = HarborColors.Accent)
                }
            }
            error != null -> {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(error!!, color = HarborColors.InkMuted, fontSize = 15.sp)
                    Spacer(Modifier.height(14.dp))
                    TextButton(onClick = onClose) { Text("Back", color = HarborColors.Accent) }
                }
            }
            prefs.readerMode == ReaderMode.LONG -> {
                LazyColumn(
                    state = longListState,
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(zoom.widthFraction)
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { zoom.toggle(it) }, onTap = { hudVisible = !hudVisible })
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    itemsIndexed(pages, key = { idx, p -> "${p.url}_$idx" }) { idx, page ->
                        ReaderPageBitmap(
                            nightFilter = nightFilter,
                            page = page,
                            pageKey = "${manga.id}:${currentChapter?.id}:$idx",
                            cropBorders = prefs.cropBorders,
                            fit = prefs.readerFit,
                            zoom = prefs.zoom,
                            onMeasured = { w, h -> if (w > h) widePages[idx] = true; pageRatios[idx] = w.toFloat() / h },
                            modifier = Modifier.fillMaxWidth(),
                            waiting = pageRatios[idx]?.let { Modifier.fillMaxWidth().aspectRatio(it) } ?: Modifier.fillMaxWidth().fillParentMaxHeight(),
                        )
                    }
                    if (!prefs.hideChapterEndHint) {
                        item {
                            ChapterEndFooter(
                                nextChapter = nextIdxForCurrent?.let { chapters[it] },
                                titleCompleted = titleCompleted,
                                onNext = { nextIdxForCurrent?.let { chapterIdx = it; currentPage = 0 } },
                                onExit = onClose,
                            )
                        }
                    }
                }
            }
            prefs.readerMode == ReaderMode.LONG_H -> {
                LazyRow(
                    state = horizListState,
                    reverseLayout = prefs.rtl,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(zoom.widthFraction)
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { zoom.toggle(it) }, onTap = { hudVisible = !hudVisible })
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(pages, key = { idx, p -> "${p.url}_$idx" }) { idx, page ->
                        ReaderPageBitmap(
                            nightFilter = nightFilter,
                            page = page,
                            pageKey = "${manga.id}:${currentChapter?.id}:$idx",
                            cropBorders = prefs.cropBorders,
                            fit = ReaderFit.HEIGHT,
                            zoom = prefs.zoom,
                            onMeasured = { w, h -> if (w > h) widePages[idx] = true; pageRatios[idx] = w.toFloat() / h },
                            modifier = Modifier.fillParentMaxHeight(),
                            waiting = Modifier.fillParentMaxHeight().then(
                                pageRatios[idx]?.let { Modifier.aspectRatio(it, matchHeightConstraintsFirst = true) } ?: Modifier.fillParentMaxWidth(),
                            ),
                        )
                    }
                }
            }
            prefs.readerMode == ReaderMode.PAGED -> {
                val page = pages.getOrNull(currentPage)
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(prefs.rtl, currentPage, pages.size) {
                            detectTapGestures(
                                onDoubleTap = { zoom.toggle(it) },
                                onTap = { offset ->
                                    val third = size.width / 3f
                                    when {
                                        offset.x < third -> stepLogical(prefs.rtl)
                                        offset.x > third * 2f -> stepLogical(!prefs.rtl)
                                        else -> hudVisible = !hudVisible
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (page != null) {
                        ReaderPageBitmap(
                            nightFilter = nightFilter,
                            page = page,
                            pageKey = "${manga.id}:${currentChapter?.id}:$currentPage",
                            cropBorders = prefs.cropBorders,
                            fit = prefs.readerFit,
                            zoom = prefs.zoom,
                            onMeasured = { w, h -> if (w > h) widePages[currentPage] = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            else -> {
                // DOUBLE or BOOK mode (with 3D page-turn curl physics + spine shadow in BOOK mode)
                val spreadIdx = SpreadLayout.spreadIndexForPage(spreads, currentPage)
                val group = spreads.getOrNull(spreadIdx).orEmpty()
                val ordered = if (prefs.rtl && group.size == 2) listOf(group[1], group[0]) else group
                val isBook = prefs.readerMode == ReaderMode.BOOK
                val turnFrac = BookPhysics.paperReturnProgress(kotlin.math.abs(bookTurnAnim.value)) *
                    if (bookTurnAnim.value >= 0f) 1f else -1f

                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(prefs.rtl, spreadIdx, spreads.size) {
                            detectTapGestures(
                                onDoubleTap = { zoom.toggle(it) },
                                onTap = { offset ->
                                    val third = size.width / 3f
                                    when {
                                        offset.x < third -> stepLogical(prefs.rtl)
                                        offset.x > third * 2f -> stepLogical(!prefs.rtl)
                                        else -> hudVisible = !hudVisible
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp)
                            .graphicsLayer {
                                if (isBook && turnFrac != 0f) {
                                    rotationY = turnFrac * 26f
                                    cameraDistance = 18f * density
                                }
                            },
                        horizontalArrangement = Arrangement.spacedBy(if (isBook) 0.dp else prefs.doubleGap.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ordered.forEach { pIdx ->
                            val pg = pages.getOrNull(pIdx) ?: return@forEach
                            ReaderPageBitmap(
                                nightFilter = nightFilter,
                                page = pg,
                                pageKey = "${manga.id}:${currentChapter?.id}:$pIdx",
                                cropBorders = prefs.cropBorders,
                                fit = ReaderFit.HEIGHT,
                                zoom = prefs.zoom,
                                onMeasured = { w, h -> if (w > h) widePages[pIdx] = true },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    // Book center spine shadow
                    if (isBook && ordered.size == 2) {
                        Box(
                            Modifier
                                .width(22.dp)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(
                                        0f to Color.Transparent,
                                        0.5f to Color(0x75000000),
                                        1f to Color.Transparent,
                                    ),
                                ),
                        )
                    }
                }
            }
        }
        }
        }

        // Floating end-of-chapter hint for non-vertical-strip modes (mirrors PC EndOfChapterHint)
        val atChapterEnd = !loading && error == null && pages.isNotEmpty() && currentPage >= pages.lastIndex
        AnimatedVisibility(
            visible = atChapterEnd && prefs.readerMode != ReaderMode.LONG && !prefs.hideChapterEndHint && !hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            val nextChapter = nextIdxForCurrent?.let { chapters[it] }
            val hintTitle = when {
                titleCompleted -> "COMPLETED"
                atLastChapter -> "ALL CAUGHT UP"
                else -> "CHAPTER FINISHED"
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(HarborColors.Canvas.copy(alpha = 0.9f))
                    .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column {
                    Text(
                        hintTitle,
                        color = if (titleCompleted) HarborColors.Accent else HarborColors.InkSubtle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                    )
                    if (nextChapter != null) {
                        Text(
                            chapterLabel(nextChapter),
                            color = HarborColors.InkMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (nextChapter != null) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(HarborColors.Accent)
                            .clickable { nextIdxForCurrent?.let { chapterIdx = it; currentPage = 0 } }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Next", color = HarborColors.OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.OnAccent, modifier = Modifier.size(16.dp))
                    }
                } else {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(HarborColors.Elevated)
                            .clickable(onClick = onClose)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Back", color = HarborColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Top HUD bar
        AnimatedVisibility(
            visible = hudVisible && !prefs.focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(HarborColors.Rail.copy(alpha = 0.851f))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close", tint = HarborColors.Ink)
                }
                Column(Modifier.weight(1f)) {
                    NameText(manga.title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        currentChapter?.let(::chapterLabel).orEmpty() + if (pages.isNotEmpty()) " · ${currentPage + 1}/${pages.size}" else "",
                        color = HarborColors.InkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .background(if (nightActive) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable { MangaState.updatePrefs { it.copy(night = it.night.copy(mode = if (nightActive) "off" else "on")) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.DarkMode, "Night reading", tint = if (nightActive) HarborColors.Accent else HarborColors.Ink)
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { bookmarksOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Bookmark, "Bookmarks", tint = HarborColors.Ink)
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { settingsOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Settings, "Reader settings", tint = HarborColors.Ink)
                }
            }
        }

        // Bottom HUD bar
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(HarborColors.Rail.copy(alpha = 0.851f))
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (pages.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${currentPage + 1}",
                            color = HarborColors.Ink,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { pageJumpOpen = true },
                        )
                        Slider(
                            value = currentPage.toFloat(),
                            onValueChange = { v ->
                                val idx = v.toInt().coerceIn(0, pages.lastIndex)
                                currentPage = idx
                                if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(idx) }
                                else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(idx) }
                            },
                            valueRange = 0f..pages.lastIndex.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = HarborColors.Accent, activeTrackColor = HarborColors.Accent),
                            modifier = Modifier.weight(1f),
                        )
                        Text("${pages.size}", color = HarborColors.InkMuted, fontSize = 12.5.sp)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val prevIdx = prevChapterIndex()
                        val nextIdx = nextChapterIndex()
                        HudPill("Prev ch", enabled = prevIdx != null, icon = Icons.Rounded.SkipPrevious) {
                            if (prevIdx != null) { chapterIdx = prevIdx; currentPage = 0 }
                        }
                        HudPill("Next ch", enabled = nextIdx != null, icon = Icons.Rounded.SkipNext) {
                            if (nextIdx != null) { chapterIdx = nextIdx; currentPage = 0 }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (prefs.readerMode == ReaderMode.LONG) {
                            HudPill(
                                if (autoScrollOn) "Stop" else "Auto",
                                enabled = true,
                                icon = if (autoScrollOn) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            ) { autoScrollOn = !autoScrollOn }
                        }
                        if (prefs.enablePageDownload && pages.getOrNull(currentPage) != null && currentChapter != null) {
                            HudPill("Save", enabled = true, icon = Icons.Rounded.Download) {
                                scope.launch {
                                    MangaState.saveIndividualPage(
                                        manga.id, manga.title, chapterLabel(currentChapter), currentPage + 1, pages[currentPage],
                                    ).onSuccess {
                                        app.harbor.android.i18n.I18n.toast(context, "Saved page ${currentPage + 1}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Bookmarks Dialog
    if (bookmarksOpen && currentChapter != null) {
        val mangaBookmarks = bookmarks.filter { it.mangaId == manga.id }
        AlertDialog(
            onDismissRequest = { bookmarksOpen = false },
            containerColor = HarborColors.Elevated,
            title = { Text("Bookmarks", color = HarborColors.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Accent)
                            .clickable {
                                MangaState.addBookmark(
                                    manga.id, manga.title, manga.cover,
                                    currentChapter.id, currentChapter.chapter, chapterLabel(currentChapter),
                                    currentPage + 1, pages.size,
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, null, tint = HarborColors.OnAccent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bookmark Page ${currentPage + 1}", color = HarborColors.OnAccent, fontWeight = FontWeight.SemiBold)
                    }
                    if (mangaBookmarks.isEmpty()) {
                        Text("No bookmarks for this manga yet.", color = HarborColors.InkSubtle, fontSize = 13.sp)
                    } else {
                        mangaBookmarks.take(12).forEach { bm ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(HarborColors.Surface)
                                    .clickable {
                                        val idx = chapters.indexOfFirst { it.id == bm.chapterId }
                                        if (idx >= 0) {
                                            val target = (bm.page - 1).coerceAtLeast(0)
                                            if (idx == chapterIdx) {
                                                val clamped = target.coerceIn(0, maxOf(0, pages.lastIndex))
                                                currentPage = clamped
                                                if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(clamped) }
                                                else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(clamped) }
                                            } else {
                                                pendingJumpPage = target
                                                chapterIdx = idx
                                            }
                                        }
                                        bookmarksOpen = false
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                NameText(bm.name, color = HarborColors.Ink, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                                Icon(
                                    Icons.Rounded.Delete,
                                    "Delete",
                                    tint = HarborColors.InkSubtle,
                                    modifier = Modifier.size(18.dp).clickable { MangaState.removeBookmark(bm.id) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bookmarksOpen = false }) { Text("Close", color = HarborColors.Accent) } },
        )
    }

    // Reader Settings Dialog (mirrors PC reader-settings.tsx)
    if (settingsOpen) {
        MangaReaderSettingsDialog(
            prefs = prefs,
            onPickBackground = { bgPicker.launch("image/*") },
            onDismiss = { settingsOpen = false },
        )
    }

    // Page Jump Dialog (mirrors PC reader-page-jump.tsx)
    if (pageJumpOpen && pages.isNotEmpty()) {
        var input by remember { mutableStateOf((currentPage + 1).toString()) }
        AlertDialog(
            onDismissRequest = { pageJumpOpen = false },
            containerColor = HarborColors.Elevated,
            title = { Text("Jump to Page (1–${pages.size})", color = HarborColors.Ink) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = input,
                    onValueChange = { s -> input = s.filter { it.isDigit() } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = (input.toIntOrNull()?.minus(1) ?: currentPage).coerceIn(0, pages.lastIndex)
                    currentPage = target
                    if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(target) }
                    else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(target) }
                    pageJumpOpen = false
                }) { Text("Go", color = HarborColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { pageJumpOpen = false }) { Text("Cancel", color = HarborColors.InkMuted) }
            },
        )
    }
}

@Composable
private fun ReaderToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = HarborColors.Ink, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = HarborColors.Accent, checkedThumbColor = HarborColors.OnAccent),
        )
    }
}

@Composable
private fun HudPill(
    label: String,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) HarborColors.Elevated else HarborColors.Surface.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = if (enabled) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
        Text(label, color = if (enabled) HarborColors.Ink else HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChapterEndFooter(
    nextChapter: MangaChapter?,
    titleCompleted: Boolean,
    onNext: () -> Unit,
    onExit: () -> Unit,
) {
    val heading = when {
        nextChapter != null -> "CHAPTER COMPLETE"
        titleCompleted -> "COMPLETED"
        else -> "ALL CAUGHT UP"
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            heading,
            color = if (titleCompleted) HarborColors.Accent else HarborColors.InkSubtle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        )
        if (nextChapter != null) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(HarborColors.Accent)
                    .clickable(onClick = onNext)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Next: ${chapterLabel(nextChapter)}", color = HarborColors.OnAccent, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.OnAccent, modifier = Modifier.size(18.dp))
            }
        } else {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                    .clickable(onClick = onExit)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Back", color = HarborColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            }
        }
    }
}

/** As Mihon keeps ahead of the page being read. */
private const val MIN_PAGES_AHEAD = 4

private const val NEXT_CHAPTER_AFTER_MS = 500L

/** Decoded the way the reader is about to draw it, so the copy in memory is the one it uses. */
private fun ImageRequest.Builder.drawnAs(mode: ReaderMode, fit: ReaderFit, screen: androidx.compose.ui.unit.IntSize) = apply {
    if (screen.width <= 0 || screen.height <= 0) return@apply
    when (mode) {
        ReaderMode.LONG -> size(Dimension(screen.width), Dimension.Undefined)
        ReaderMode.LONG_H -> size(Dimension.Undefined, Dimension(screen.height))
        else -> size(screen.width, screen.height)
    }
    val fills = fit == ReaderFit.WIDTH && (mode == ReaderMode.LONG || mode == ReaderMode.PAGED)
    scale(if (fills) Scale.FILL else Scale.FIT)
    precision(Precision.INEXACT)
}

/** Draws a cropped page that is too tall for one bitmap. */
private class SlicedPainter(private val page: android.graphics.drawable.Drawable) : Painter() {
    override val intrinsicSize = Size(page.intrinsicWidth.toFloat(), page.intrinsicHeight.toFloat())

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        page.colorFilter = colorFilter?.asAndroidColorFilter()
        return true
    }

    override fun DrawScope.onDraw() {
        page.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { page.draw(it.nativeCanvas) }
    }
}

@Composable
private fun ReaderPageBitmap(
    nightFilter: ColorFilter?,
    page: MangaPage,
    pageKey: String,
    cropBorders: Boolean,
    fit: ReaderFit,
    zoom: Float,
    onMeasured: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * The room the page takes until its image is there. In a strip an empty page has no height of its own:
     * all of them would fit on the screen at once, and opening one in the middle would end up at the last.
     */
    waiting: Modifier = modifier,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    val context = LocalContext.current
    val appSettings = app.harbor.android.ui.HarborDisplay.settings
    val preferredQuality = if (appSettings.mangaUpscaleQuality == "best") {
        app.harbor.android.data.manga.upscale.UpscaleQuality.BEST
    } else {
        app.harbor.android.data.manga.upscale.UpscaleQuality.FAST
    }

    // Live-upgrade to enhanced cached file as soon as foreground or WorkManager upscaling finishes.
    var enhancedFile by remember(pageKey, appSettings.mangaUpscaleEnabled, preferredQuality) {
        mutableStateOf(
            if (appSettings.mangaUpscaleEnabled) {
                app.harbor.android.data.manga.upscale.MangaUpscaleEngine.cachedPageFile(pageKey, preferredQuality)
            } else null,
        )
    }
    LaunchedEffect(pageKey, appSettings.mangaUpscaleEnabled, preferredQuality) {
        if (!appSettings.mangaUpscaleEnabled) {
            enhancedFile = null
            return@LaunchedEffect
        }
        enhancedFile = app.harbor.android.data.manga.upscale.MangaUpscaleEngine.cachedPageFile(pageKey, preferredQuality)
        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.pageCached.collect { cachedKey ->
            if (cachedKey == pageKey) {
                enhancedFile = app.harbor.android.data.manga.upscale.MangaUpscaleEngine.cachedPageFile(pageKey, preferredQuality)
            }
        }
    }

    val displayModel: Any = enhancedFile ?: page.url
    val displayHeaders: Map<String, String>? = if (enhancedFile != null) null else page.headers

    // Kept from the original to its upscaled copy, which takes its place without a blank moment.
    var loaded by remember(pageKey) { mutableStateOf(false) }
    var shownKey by remember(pageKey) { mutableStateOf<coil.memory.MemoryCache.Key?>(null) }
    var cropped by remember(displayModel, cropBorders) { mutableStateOf<Painter?>(null) }

    LaunchedEffect(displayModel, cropBorders) {
        if (!cropBorders) {
            cropped = null
            return@LaunchedEffect
        }
        // A software copy to look for borders in; the page shows uncropped meanwhile, from the same file.
        val req = ImageRequest.Builder(context)
            .data(displayModel)
            .allowHardware(false)
            // As wide as it is drawn; fitted to the screen, a tall page would be a blur.
            .size(Dimension(view.width.coerceAtLeast(1)), Dimension.Undefined)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .apply { displayHeaders?.forEach { (k, v) -> setHeader(k, v) } }
            .build()
        snapshotFlow { loaded }.first { it }
        val res = context.imageLoader.execute(req)
        val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        onMeasured(bmp.width, bmp.height)
        val result = withContext(Dispatchers.Default) {
            val rect = BorderCrop.detect(bmp)
            val page = if (rect != null) BorderCrop.applyCrop(bmp, rect) else bmp
            TallPages.of(page)?.let(::SlicedPainter) ?: BitmapPainter(page.asImageBitmap())
        }
        cropped = result
    }

    val scale = when (fit) {
        ReaderFit.WIDTH -> ContentScale.FillWidth
        ReaderFit.HEIGHT -> ContentScale.Fit
        ReaderFit.ORIGINAL -> ContentScale.Inside
    }

    val room = if (loaded || cropped != null) modifier else waiting
    val zoomMod = if (zoom != 1f) room.graphicsLayer(scaleX = zoom, scaleY = zoom) else room

    if (cropBorders && cropped != null) {
        Image(
            painter = cropped!!,
            contentDescription = null,
            contentScale = scale,
            modifier = zoomMod,
            colorFilter = nightFilter,
        )
    } else {
        val request = remember(displayModel, displayHeaders) {
            ImageRequest.Builder(context)
                .data(displayModel)
                .apply { displayHeaders?.forEach { (k, v) -> setHeader(k, v) } }
                .forManga(MangaPageLoads.Use.SHOWN)
                .placeholderMemoryCacheKey(shownKey)
                .listener(onSuccess = { _, result ->
                    loaded = true
                    shownKey = result.memoryCacheKey
                    val d = result.drawable
                    if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        onMeasured(d.intrinsicWidth, d.intrinsicHeight)
                    }
                })
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = scale,
            modifier = zoomMod,
            colorFilter = nightFilter,
        )
    }
}

