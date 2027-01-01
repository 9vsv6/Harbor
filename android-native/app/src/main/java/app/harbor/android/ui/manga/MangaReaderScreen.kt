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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.graphics.luminance
import app.harbor.android.data.manga.PageProgress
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

    fun opened(idx: Int, page: Int? = null): ReaderChapter {
        val ch = chapters.getOrNull(idx)
        return ReaderChapter(ch, page ?: ch?.openAt(MangaState.readChapters.value[manga.id].orEmpty(), MangaState.progressFor(manga.id)) ?: 0)
    }
    // The chapter being read, and in a strip the ones around it that were scrolled into or are about to be.
    var reading by remember(initialIndex) { mutableStateOf(opened(initialIndex.coerceIn(0, maxOf(0, chapters.lastIndex)), initialPage)) }
    var strip by remember(initialIndex) { mutableStateOf(listOf(reading)) }
    val active = reading
    val currentChapter = active.chapter
    val chapterIdx = chapters.indexOfFirst { it.id == currentChapter?.id }.coerceAtLeast(0)
    val pages by active::pages
    val loading by active::loading
    val error by active::error
    var currentPage by active::page
    val attempts = active.attempts
    val widePages = active.widePages
    // Asks the strip to show the page being read: after opening a chapter, or coming from another way to read.
    var placeAsks by remember { mutableIntStateOf(0) }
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

    // Book 3D page flip animatable (-1f..1f)
    val bookTurnAnim = remember { Animatable(0f) }

    // Adaptive preload & prepared-chapters cache (mirrors PC adaptive-preload.ts + prepared-chapters.ts)
    val readingPace = remember { app.harbor.android.data.manga.upscale.ReadingPace() }
    val preparedChapters = remember { app.harbor.android.data.manga.upscale.PreparedChapters<List<MangaPage>>() }
    val deviceMemGiB = remember { app.harbor.android.data.manga.upscale.AdaptivePreload.deviceMemoryGiB(context) }
    val appSettings = app.harbor.android.ui.HarborDisplay.settings

    val longListState = rememberLazyListState()
    val horizListState = rememberLazyListState()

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

    // Chapters run on into each other in a strip.
    val flows = stripMode && prefs.autoNextChapter
    val stripState = if (prefs.readerMode == ReaderMode.LONG_H) horizListState else longListState
    fun around(of: ReaderChapter?, step: Int): MangaChapter? {
        val at = chapters.indexOfFirst { it.id == of?.chapter?.id }
        if (at < 0) return null
        return chapters.getOrNull(if (newestFirst) at - step else at + step)?.takeIf { near -> strip.none { it.chapter?.id == near.id } }
    }
    val stripShown = remember(strip, flows, chapters, prefs.readerMode, prefs.hideChapterEndHint) {
        derivedStateOf {
            stripItems(
                strip,
                previous = if (flows) around(strip.first(), -1) else null,
                next = if (flows) around(strip.last(), 1) else null,
                footer = prefs.readerMode == ReaderMode.LONG && !prefs.hideChapterEndHint,
            )
        }
    }
    fun stripIndex(of: ReaderChapter, page: Int) =
        stripShown.value.indexOfFirst { it is StripItem.Page && it.of === of && it.index == page }.coerceAtLeast(0)
    fun openChapter(idx: Int, page: Int? = null) {
        val there = strip.firstOrNull { it.chapter?.id == chapters[idx].id && it.pages.isNotEmpty() }?.takeIf { flows }
        if (there != null) {
            there.page = (page ?: opened(idx).page).coerceIn(0, there.pages.lastIndex)
            reading = there
        } else {
            reading = opened(idx, page)
            strip = listOf(reading)
        }
        placeAsks++
    }

    BackHandler {
        when {
            settingsOpen -> settingsOpen = false
            bookmarksOpen -> bookmarksOpen = false
            pageJumpOpen -> pageJumpOpen = false
            else -> onClose()
        }
    }

    // Load chapter pages (checking PreparedChapters first for instant chapter transitions)
    LaunchedEffect(active, active.tries) {
        val ch = currentChapter ?: return@LaunchedEffect
        readingPace.reset()
        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.activateChapter("${manga.id}:${ch.id}")
        // Scrolled into: it came with the strip.
        if (active.pages.isNotEmpty()) return@LaunchedEffect
        active.loading = true
        active.error = null
        val loaded = preparedChapters.take(ch.id) ?: MangaApi.pageUrls(ch.id, refresh = active.tries > 0)
        if (loaded.isEmpty()) {
            active.error = "Could not load pages for ${chapterLabel(ch)}."
        } else {
            active.pages = loaded
            active.page = active.page.coerceIn(0, loaded.lastIndex)
            placeAsks++
        }
        active.loading = false
    }

    // Until the strip shows the page asked for, what it shows says nothing about the page being read.
    var placed by remember { mutableStateOf<Pair<ReaderMode, Int>?>(null) }
    LaunchedEffect(prefs.readerMode, placeAsks) {
        if (!stripMode || reading.pages.isEmpty()) return@LaunchedEffect
        stripState.scrollToItem(stripIndex(reading, reading.page))
        placed = prefs.readerMode to placeAsks
    }

    fun reload(of: ReaderChapter, idx: Int) {
        val ch = of.chapter ?: return
        val page = of.pages.getOrNull(idx) ?: return
        scope.launch {
            MangaPageLoads.forget(context, page)
            // Still not there after one more try: its address may have run out, so the list is asked for again.
            if ((of.attempts[idx] ?: 0) > 0) {
                val fresh = MangaApi.pageUrls(ch.id, refresh = true)
                if (fresh.size == of.pages.size) of.pages = fresh
            }
            of.attempts[idx] = (of.attempts[idx] ?: 0) + 1
        }
    }
    fun openOnWeb(ch: MangaChapter?, page: MangaPage?, again: () -> Unit) {
        if (ch == null) return
        scope.launch {
            val url = MangaApi.chapterUrl(ch.id, page)
            if (url == null) app.harbor.android.i18n.I18n.toast(context, "This chapter has no page on the web.", Toast.LENGTH_SHORT).show()
            else app.harbor.android.ui.manga.cloudflare.openMangaSourceInWebView(url, again)
        }
    }
    fun helpFor(of: ReaderChapter, idx: Int?): PageHelp {
        val again: () -> Unit = { if (idx == null) of.tries++ else reload(of, idx) }
        return PageHelp(onRetry = again, onWeb = { openOnWeb(of.chapter, idx?.let(of.pages::getOrNull), again) })
    }

    val view = androidx.compose.ui.platform.LocalView.current
    val screen = androidx.compose.ui.unit.IntSize(view.width, view.height)
    // Asked for already in this chapter: turning a page must not start the same downloads again.
    val askedAhead = remember(pages) { mutableSetOf<Pair<Int, MangaPageLoads.Use>>() }
    val loadsAhead = remember(pages) { mutableMapOf<Pair<Int, MangaPageLoads.Use>, coil.request.Disposable>() }
    androidx.compose.runtime.DisposableEffect(pages) { onDispose { loadsAhead.values.forEach { it.dispose() } } }
    // When each chapter was made ready, and the ones still on their way.
    val preparedAt = remember { mutableMapOf<String, Long>() }
    val preparing = remember { mutableStateMapOf<String, Boolean>() }

    // Chapters that were to run on in the strip and didn't come.
    val flowFailed = remember { mutableStateMapOf<String, Boolean>() }
    fun prepareNext(next: MangaChapter) {
        if (next.id in preparing) return
        val now = android.os.SystemClock.elapsedRealtime()
        val before = preparedAt[next.id]
        val inStrip = strip.any { it.chapter?.id == next.id }
        // A list kept long is asked for again: some sites' addresses run out.
        val old = before != null && now - before > PREPARED_FOR_MS
        if (before != null && !old && (!flows || inStrip)) return
        val from = reading
        preparing[next.id] = true
        flowFailed.remove(next.id)
        scope.launch {
            try {
                // The page on screen has only just been asked for; the list itself is no load on the line.
                if (before == null) delay(NEXT_CHAPTER_AFTER_MS)
                val nextPages = MangaApi.pageUrls(next.id, refresh = old)
                if (nextPages.isEmpty()) {
                    if (!inStrip) flowFailed[next.id] = true
                    return@launch
                }
                preparedAt[next.id] = android.os.SystemClock.elapsedRealtime()
                val there = strip.firstOrNull { it.chapter?.id == next.id }
                when {
                    !flows -> preparedChapters.put(next.id, nextPages)
                    there == null -> if (strip.last() === from) strip = strip + ReaderChapter(next, pages = nextPages)
                    // Not under the reader's eyes.
                    there !== reading && stripState.layoutInfo.visibleItemsInfo.none { (it.key as? String)?.startsWith("page:${next.id}:") == true } -> there.pages = nextPages
                }
                // Where it will open: that page ready to draw, the ones after it as files.
                val start = if (flows) 0 else opened(chapters.indexOf(next)).page.coerceIn(0, nextPages.lastIndex)
                nextPages.drop(start).take(NEXT_CHAPTER_PAGES).forEachIndexed { at, page ->
                    val use = if (at == 0) MangaPageLoads.Use.NEXT else MangaPageLoads.Use.AHEAD
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context).mangaPage(page, use)
                            .apply { if (at == 0) drawnAs(prefs.readerMode, prefs.readerFit, screen) }.build(),
                    )
                }
            } finally {
                preparing.remove(next.id)
            }
        }
    }

    /** The chapter before, put above the strip once it's scrolled up to. */
    fun bringPrevious(previous: MangaChapter) {
        if (previous.id in preparing) return
        val above = strip.first()
        preparing[previous.id] = true
        flowFailed.remove(previous.id)
        scope.launch {
            try {
                val got = MangaApi.pageUrls(previous.id)
                if (got.isEmpty()) {
                    flowFailed[previous.id] = true
                    return@launch
                }
                // Under a moving finger the strip would jump.
                snapshotFlow { stripState.isScrollInProgress }.first { !it }
                if (strip.first() !== above || !flows) return@launch
                val items = stripShown.value.size
                val at = stripState.firstVisibleItemIndex
                val offset = stripState.firstVisibleItemScrollOffset
                strip = listOf(ReaderChapter(previous, got.lastIndex, got)) + strip
                stripState.requestScrollToItem(at + stripShown.value.size - items, offset)
                // The one on screen next ready to draw.
                got.takeLast(2).reversed().forEachIndexed { near, page ->
                    val use = if (near == 0) MangaPageLoads.Use.NEXT else MangaPageLoads.Use.AHEAD
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context).mangaPage(page, use)
                            .apply { if (near == 0) drawnAs(prefs.readerMode, prefs.readerFit, screen) }.build(),
                    )
                }
            } finally {
                preparing.remove(previous.id)
            }
        }
    }

    // Adaptive page preloading + foreground ONNX upscaling + next-chapter preparation
    val latestPage by androidx.compose.runtime.rememberUpdatedState(currentPage)
    LaunchedEffect(currentPage, pages, flows, appSettings.mangaUpscaleEnabled, appSettings.mangaUpscaleQuality) {
        val ch = currentChapter ?: return@LaunchedEffect
        if (pages.isEmpty()) return@LaunchedEffect
        // Moved elsewhere with the slider: the pages asked for on the way no longer stand before the ones wanted now.
        loadsAhead.keys.filter { it.first !in currentPage - 1..currentPage + PAGES_KEPT_AHEAD }.forEach { loadsAhead.remove(it)?.dispose() }
        delay(SETTLE_MS)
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
            loadsAhead[idx to use] = loader.enqueue(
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
        // Prepare the next chapter from halfway on, or nearer the end of a long one.
        if (currentPage >= minOf(pages.size / 2, pages.size - maxOf(plan.leadPages, MIHON_LEAD))) {
            nextChapterIndex()?.let { prepareNext(chapters[it]) }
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

    // Sync the strip's scroll position -> the chapter and page being read.
    val stripAt by remember(stripState, stripShown) { derivedStateOf { stripPlace(stripState, stripShown.value, reading) } }
    LaunchedEffect(stripAt, placed, prefs.readerMode, placeAsks) {
        val (of, page) = stripAt ?: return@LaunchedEffect
        if (!stripMode || placed != prefs.readerMode to placeAsks) return@LaunchedEffect
        reading = of
        of.page = page
    }
    // Scrolled up past the first page: the chapter before comes in above.
    val topGap by remember(stripState, stripShown) {
        derivedStateOf {
            (stripShown.value.firstOrNull() as? StripItem.Gap)?.takeIf { gap -> stripState.layoutInfo.visibleItemsInfo.any { it.key == gap.key && it.size > 0 } }?.before
        }
    }
    LaunchedEffect(topGap?.id, placed) {
        if (placed != null) topGap?.takeIf { it.id !in flowFailed }?.let(::bringPrevious)
    }

    // Auto-scroll loop for Long Strip
    LaunchedEffect(autoScrollOn, autoScrollSpeed, prefs.readerMode) {
        while (autoScrollOn && prefs.readerMode == ReaderMode.LONG) {
            longListState.scrollBy(autoScrollSpeed * 4f)
            delay(16L)
        }
    }

    val spreads = remember(active, pages.size, widePages.size, prefs.singleCover, prefs.smartSpreads) {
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
                nextChapterIndex()?.let { openChapter(it) }
            } else if (delta < 0) {
                prevChapterIndex()?.let { openChapter(it) }
            }
        } else {
            val target = currentPage + delta
            if (target in pages.indices) {
                currentPage = target
                if (mode == ReaderMode.LONG) scope.launch { longListState.animateScrollToItem(stripIndex(active, target)) }
                else if (mode == ReaderMode.LONG_H) scope.launch { horizListState.animateScrollToItem(stripIndex(active, target)) }
            } else if (delta > 0 && prefs.autoNextChapter) {
                nextChapterIndex()?.let { openChapter(it) }
            } else if (delta < 0) {
                prevChapterIndex()?.let { openChapter(it) }
            }
        }
    }

    fun stepLogical(forward: Boolean) = goPage(if (forward) 1 else -1)

    val bgColor = Color(prefs.readerBg.hex)
    val onPaper = if (bgColor.luminance() > 0.5f) Color.Black else Color.White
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

        val gap: @Composable (StripItem.Gap) -> Unit = { item ->
            val missing = if (item.above == null) item.before else item.after
            val again = { if (item.above == null) bringPrevious(missing) else prepareNext(missing) }
            ChapterGap(
                item,
                failed = missing.id in flowFailed,
                hint = !prefs.hideChapterEndHint,
                help = PageHelp(onRetry = again, onWeb = { openOnWeb(missing, null, again) }),
                onPaper = onPaper,
            )
        }

        // Main reading surface, inside the pinch/double-tap zoom (ReaderZoom.kt)
        Box(Modifier.fillMaxSize().readerZoomGestures(zoom, panVertical = prefs.readerMode != ReaderMode.LONG && prefs.readerMode != ReaderMode.LONG_H)) {
        Box(Modifier.fillMaxSize().readerZoomLayer(zoom), contentAlignment = Alignment.Center) {
        when {
            loading -> {
                androidx.compose.runtime.key(active.tries) {
                    ReaderPageStatus(failed = null, progress = null, help = helpFor(active, null), modifier = Modifier.fillMaxSize(), onPaper = onPaper)
                }
            }
            error != null -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    ReaderPageStatus(failed = error, progress = null, help = helpFor(active, null), onPaper = onPaper)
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
                    items(stripShown.value, key = { it.key }, contentType = { it::class }) { item ->
                        when (item) {
                            is StripItem.Page -> ReaderPageBitmap(
                                nightFilter = nightFilter,
                                page = item.of.pages[item.index],
                                pageKey = "${manga.id}:${item.of.chapter?.id}:${item.index}",
                                attempt = item.of.attempts[item.index] ?: 0,
                                help = helpFor(item.of, item.index),
                                onPaper = onPaper,
                                cropBorders = prefs.cropBorders,
                                fit = prefs.readerFit,
                                zoom = prefs.zoom,
                                onMeasured = { w, h -> if (w > h) item.of.widePages[item.index] = true; item.of.pageRatios[item.index] = w.toFloat() / h },
                                modifier = Modifier.fillMaxWidth(),
                                waiting = item.of.pageRatios[item.index]?.let { Modifier.fillMaxWidth().aspectRatio(it) } ?: Modifier.fillMaxWidth().fillParentMaxHeight(),
                            )
                            is StripItem.Gap -> gap(item)
                            StripItem.End -> ChapterEndFooter(
                                nextChapter = nextIdxForCurrent?.let { chapters[it] },
                                titleCompleted = titleCompleted,
                                gettingReady = nextIdxForCurrent?.let { chapters[it].id in preparing } == true,
                                onNext = { nextIdxForCurrent?.let { openChapter(it) } },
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
                    items(stripShown.value, key = { it.key }, contentType = { it::class }) { item ->
                        when (item) {
                            is StripItem.Page -> ReaderPageBitmap(
                                nightFilter = nightFilter,
                                page = item.of.pages[item.index],
                                pageKey = "${manga.id}:${item.of.chapter?.id}:${item.index}",
                                attempt = item.of.attempts[item.index] ?: 0,
                                help = helpFor(item.of, item.index),
                                onPaper = onPaper,
                                cropBorders = prefs.cropBorders,
                                fit = ReaderFit.HEIGHT,
                                zoom = prefs.zoom,
                                onMeasured = { w, h -> if (w > h) item.of.widePages[item.index] = true; item.of.pageRatios[item.index] = w.toFloat() / h },
                                modifier = Modifier.fillParentMaxHeight(),
                                waiting = Modifier.fillParentMaxHeight().then(
                                    item.of.pageRatios[item.index]?.let { Modifier.aspectRatio(it, matchHeightConstraintsFirst = true) } ?: Modifier.fillParentMaxWidth(),
                                ),
                            )
                            is StripItem.Gap -> gap(item)
                            StripItem.End -> Unit
                        }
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
                            attempt = attempts[currentPage] ?: 0,
                            help = helpFor(active, currentPage),
                            onPaper = onPaper,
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
                                attempt = attempts[pIdx] ?: 0,
                                help = helpFor(active, pIdx),
                                onPaper = onPaper,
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
            visible = atChapterEnd && prefs.readerMode != ReaderMode.LONG && !(flows && nextIdxForCurrent != null) && !prefs.hideChapterEndHint && !hudVisible,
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
                            .clickable { nextIdxForCurrent?.let { openChapter(it) } }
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
                Box {
                    var more by remember { mutableStateOf(false) }
                    Box(Modifier.size(38.dp).clip(CircleShape).clickable { more = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MoreVert, "More", tint = HarborColors.Ink)
                    }
                    DropdownMenu(more, onDismissRequest = { more = false }, containerColor = HarborColors.Elevated) {
                        DropdownMenuItem(
                            text = { Text("Reload page", color = HarborColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkMuted) },
                            onClick = { more = false; if (pages.isEmpty()) active.tries++ else reload(active, currentPage) },
                        )
                        DropdownMenuItem(
                            text = { Text("Open in WebView", color = HarborColors.Ink) },
                            leadingIcon = { Icon(Icons.Rounded.Public, null, tint = HarborColors.InkMuted) },
                            onClick = { more = false; helpFor(active, if (pages.isEmpty()) null else currentPage).onWeb() },
                        )
                    }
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
                                if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(stripIndex(active, idx)) }
                                else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(stripIndex(active, idx)) }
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
                            if (prevIdx != null) openChapter(prevIdx)
                        }
                        HudPill("Next ch", enabled = nextIdx != null, icon = Icons.Rounded.SkipNext) {
                            if (nextIdx != null) openChapter(nextIdx)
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
                                                if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(stripIndex(active, clamped)) }
                                                else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(stripIndex(active, clamped)) }
                                            } else {
                                                openChapter(idx, target)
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
                    if (prefs.readerMode == ReaderMode.LONG) scope.launch { longListState.scrollToItem(stripIndex(active, target)) }
                    else if (prefs.readerMode == ReaderMode.LONG_H) scope.launch { horizListState.scrollToItem(stripIndex(active, target)) }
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
    gettingReady: Boolean,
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
                if (gettingReady) CircularProgressIndicator(color = HarborColors.OnAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.OnAccent, modifier = Modifier.size(18.dp))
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

/** Mihon starts on the next chapter with this many pages left. */
private const val MIHON_LEAD = 5
private const val NEXT_CHAPTER_PAGES = 4
private const val PREPARED_FOR_MS = 4 * 60_000L

/** Loads for pages further than this from the one being read are dropped. */
private const val PAGES_KEPT_AHEAD = 13

/** Long enough for a slider to pass a page by, too short to notice when turning one. */
private const val SETTLE_MS = 120L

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
    /** How often it was loaded again by hand. */
    attempt: Int = 0,
    help: PageHelp,
    onPaper: Color,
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
    // A page loaded again shows as it came: the copy was made of the one that came out wrong.
    var enhancedFile by remember(pageKey, appSettings.mangaUpscaleEnabled, preferredQuality, attempt) {
        mutableStateOf(
            if (appSettings.mangaUpscaleEnabled && attempt == 0) {
                app.harbor.android.data.manga.upscale.MangaUpscaleEngine.cachedPageFile(pageKey, preferredQuality)
            } else null,
        )
    }
    LaunchedEffect(pageKey, appSettings.mangaUpscaleEnabled, preferredQuality, attempt) {
        if (!appSettings.mangaUpscaleEnabled || attempt > 0) {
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
    var loaded by remember(pageKey, attempt) { mutableStateOf(false) }
    var failed by remember(displayModel, attempt) { mutableStateOf(false) }
    var shownKey by remember(pageKey, attempt) { mutableStateOf<coil.memory.MemoryCache.Key?>(null) }
    var cropped by remember(displayModel, cropBorders, attempt) { mutableStateOf<Painter?>(null) }

    LaunchedEffect(displayModel, cropBorders, attempt) {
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
        val request = remember(displayModel, displayHeaders, attempt) {
            ImageRequest.Builder(context)
                .data(displayModel)
                .apply { displayHeaders?.forEach { (k, v) -> setHeader(k, v) } }
                .forManga(MangaPageLoads.Use.SHOWN)
                .placeholderMemoryCacheKey(shownKey)
                // Makes it another request, or the one that failed would be taken for this one.
                .setParameter("harbor-attempt", attempt, memoryCacheKey = null)
                .listener(onError = { _, _ -> failed = true }, onSuccess = { _, result ->
                    loaded = true
                    shownKey = result.memoryCacheKey
                    val d = result.drawable
                    if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        onMeasured(d.intrinsicWidth, d.intrinsicHeight)
                    }
                })
                .build()
        }
        Box(zoomMod, propagateMinConstraints = true) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = scale,
                colorFilter = nightFilter,
            )
            if (!loaded) {
                val progress by remember(page.url, attempt) { PageProgress.watch(page.url) }.collectAsState()
                androidx.compose.runtime.DisposableEffect(page.url, attempt) { onDispose { PageProgress.forget(page.url) } }
                // In a strip the room kept for a page can be many screens tall: the circle is on the first.
                val oneScreen = with(androidx.compose.ui.platform.LocalDensity.current) { view.height.toDp() }
                // Loading it again starts from the circle alone.
                androidx.compose.runtime.key(attempt) {
                    ReaderPageStatus(
                        failed = if (failed) "Couldn't load this page." else null,
                        progress = progress,
                        help = help,
                        modifier = Modifier.wrapContentHeight(Alignment.Top).heightIn(max = oneScreen).fillMaxHeight(),
                        onPaper = onPaper,
                    )
                }
            }
        }
    }
}

