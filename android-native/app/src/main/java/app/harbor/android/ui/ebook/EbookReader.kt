package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.AlertDialog
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.*
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

internal data class ReaderSelection(val text: String, val start: Int, val end: Int)

/**
 * Mirrors PC src/views/ebook/{ebook-reader,harbor-reader,pdf-continuous-view,pdf-view-toolbar}.tsx.
 * Integrates Compose Canvas page-curl (FlipbookCurlHost), pdfbox-android PDF text overlay,
 * PDF highlights, PDF read-aloud on all Android versions, and interactive Cloudflare solver.
 */
@Composable
internal fun EbookReader(repository: Repository, client: EbookClient, book: Ebook, onClose: () -> Unit) {
    val state by repository.ebooks.collectAsState()
    val settings by repository.settings.collectAsState()
    val prefs = settings.ebookReader
    val pendingChallenge by EbookChallengeManager.pending.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    var chapters by remember(book.id) { mutableStateOf<List<EbookChapter>>(emptyList()) }
    var chapter by remember(book.id) { mutableIntStateOf(state.positions[book.id]?.chapter ?: 0) }
    var progress by remember(book.id) { mutableFloatStateOf(state.positions[book.id]?.progress ?: 0f) }
    var content by remember(book.id) { mutableStateOf<EbookContent?>(null) }
    var translated by remember(book.id) { mutableStateOf<String?>(null) }
    var showOriginal by remember(book.id) { mutableStateOf(true) }
    var translating by remember { mutableStateOf(false) }
    var manualTranslation by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var narrationPage by remember { mutableIntStateOf(chapter) }
    var narrationStart by remember(chapter) { mutableIntStateOf(0) }
    var pdfSeek by remember { mutableStateOf<Pair<Int, Float>?>(chapter to progress) }
    var seekOffset by remember { mutableIntStateOf(-1) }
    var pdfSearchRects by remember { mutableStateOf<List<EbookPdfRect>>(emptyList()) }
    var pdfScale by remember { mutableFloatStateOf(1f) }
    var pdfSelectMode by remember { mutableStateOf(false) }
    var pdfSelectionPage by remember { mutableIntStateOf(-1) }
    var pdfSelectionRects by remember { mutableStateOf<List<EbookPdfRect>>(emptyList()) }
    var curlTrigger by remember { mutableIntStateOf(0) }
    var curlDir by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }
    var panel by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<ReaderSelection?>(null) }
    var editing by remember { mutableStateOf<EbookPassage?>(null) }
    var search by remember { mutableStateOf("") }
    var web by remember { mutableStateOf<WebView?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }

    val narrator = remember(book.id) { EbookNarrator(context) }
    val speaking by narrator.speaking.collectAsState()
    val ttsReady by narrator.ready.collectAsState()
    val voices by narrator.voices.collectAsState()
    val speechOffset by narrator.offset.collectAsState()
    val currentPosition by rememberUpdatedState(EbookPosition(chapter, progress))
    val currentCount by rememberUpdatedState(chapters.size)
    val currentChapterId by rememberUpdatedState(chapters.getOrNull(chapter)?.id.orEmpty())

    fun updatePrefs(block: (EbookReaderSettings) -> EbookReaderSettings) {
        repository.updateSettings { it.copy(ebookReader = block(it.ebookReader)) }
    }

    fun close() {
        narrator.stop()
        scope.launch {
            try {
                if (chapters.isNotEmpty()) client.position(book, chapter, progress, chapters.size, chapters.getOrNull(chapter)?.id.orEmpty())
                onClose()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = "Could not save reading progress: ${failure.message}"
            }
        }
    }

    fun jump(index: Int, fraction: Float = -1f, offset: Int = -1) {
        narrator.stop()
        seekOffset = offset
        pdfSearchRects = emptyList()
        val previousChapter = chapter
        chapter = index.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        progress = if (fraction >= 0f) fraction else state.chapterPositions["${book.id}:${chapters.getOrNull(chapter)?.id ?: chapter}"] ?: 0f
        pdfSeek = chapter to progress
        selection = null
        pdfSelectionRects = emptyList()
        panel = null
        if (chapter == previousChapter) web?.evaluateJavascript(if (offset >= 0) "window.harborFind?.($offset)" else "window.harborSeek?.($progress)", null)
    }

    fun turnPage(delta: Int) {
        if (book.format == "pdf" && (showOriginal || translated == null)) {
            if (chapter + delta in chapters.indices) {
                curlDir = delta
                curlTrigger++
                if (prefs.pdfContinuous || pdfSelectMode || prefs.pdfZoom > 1.05f || pdfScale > 1.05f) jump(chapter + delta)
            }
        } else {
            if (prefs.mode == "book") {
                curlDir = delta
                curlTrigger++
            }
            else web?.evaluateJavascript("window.harborTurn?.($delta)", null)
        }
    }

    BackHandler { if (panel != null) panel = null else close() }

    DisposableEffect(narrator, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                narrator.stop()
                if (currentCount > 0) scope.launch {
                    try { client.position(book, currentPosition.chapter, currentPosition.progress, currentCount, currentChapterId) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { error = failure.message }
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); narrator.close() }
    }

    LaunchedEffect(book.id, retry) {
        busy = true
        try {
            chapters = client.chapters(book)
            val resumeId = state.positions[book.id]?.chapterId.orEmpty()
            val stable = chapters.indexOfFirst { it.id == resumeId }
            chapter = if (stable >= 0) stable else chapter.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load chapters"
        } finally {
            busy = false
        }
    }

    LaunchedEffect(chapter, chapters, retry) {
        manualTranslation?.cancel()
        manualTranslation = null
        narrator.stop()
        content = null
        translated = null
        showOriginal = true
        narrationStart = 0
        selection = null
        pdfSelectionRects = emptyList()
        val item = chapters.getOrNull(chapter) ?: return@LaunchedEffect
        busy = true
        try {
            // pdfbox-android extracts PDF text on all Android versions (API 26+), enabling PDF TTS & search.
            val loaded = if (book.format == "pdf" && book.localFile != null) {
                EbookContent(EbookPdf.extractPageText(context, File(book.localFile), chapter).fullText)
            } else {
                client.content(book, item)
            }
            content = loaded
            if (loaded.text.isNotBlank() && prefs.translationEnabled && prefs.translationApiKey.isNotBlank()) {
                translating = true
                translated = EbookTranslation.translate(context, client.owner, loaded.text, item.title, prefs)
                showOriginal = false
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.message ?: "This chapter could not be loaded."
        } finally {
            busy = false
            translating = false
        }
    }

    LaunchedEffect(chapter, progress) {
        if (chapters.isEmpty()) return@LaunchedEffect
        delay(300)
        try {
            client.position(book, chapter, progress, chapters.size, chapters.getOrNull(chapter)?.id.orEmpty())
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = "Could not save reading progress: ${failure.message}"
        }
    }

    LaunchedEffect(showOriginal) { narrator.stop(); narrationStart = 0 }

    LaunchedEffect(speechOffset) {
        if (speaking) {
            narrationStart = speechOffset
            web?.evaluateJavascript("window.harborNarrate?.($speechOffset)", null)
        }
    }

    val shownContent = if (!showOriginal && translated != null) content?.copy(text = translated!!) else content
    val colors = readerColors(prefs.background)
    val bookPassages = remember(state.passages, book.id, chapter, pdfSearchRects) {
        state.passages.filter { it.bookId == book.id && !it.bookmark } +
            if (pdfSearchRects.isEmpty()) emptyList() else listOf(EbookPassage("search", book.id, chapter, progress, "", pdfPage = chapter, pdfRects = pdfSearchRects))
    }

    Box(Modifier.fillMaxSize().background(colors.first).statusBarsPadding().navigationBarsPadding()) {
        if (prefs.backgroundImage.isNotBlank()) {
            AsyncImage(
                remember(prefs.backgroundImage, prefs.backgroundBlur) {
                    coil.request.ImageRequest.Builder(context).data(prefs.backgroundImage).allowHardware(false).apply {
                        if (android.os.Build.VERSION.SDK_INT < 31 && prefs.backgroundBlur > 0) transformations(EbookBackgroundBlur(context, prefs.backgroundBlur))
                    }.build()
                },
                null,
                Modifier.fillMaxSize().blur(prefs.backgroundBlur.dp).graphicsLayer { alpha = prefs.backgroundOpacity },
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
        // A phone held sideways: the four rows of controls left a third of the screen for the words, so they share two.
        val short = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
        val marks: @Composable () -> Unit = {
            TextButton(onClick = { panel = "Bookmarks" }) { Text("Bookmarks", color = colors.third, fontSize = 12.sp) }
            TextButton(onClick = { panel = "Notes & highlights" }) { Text("Notes & highlights", color = colors.third, fontSize = 12.sp) }
            TextButton(onClick = {
                val passage = EbookPassage(
                    UUID.randomUUID().toString(),
                    book.id,
                    chapter,
                    progress,
                    content?.text?.take(160) ?: chapters.getOrNull(chapter)?.title.orEmpty(),
                    bookmark = true,
                    chapterId = chapters.getOrNull(chapter)?.id.orEmpty(),
                )
                scope.launch {
                    try { client.change { it.copy(passages = (listOf(passage) + it.passages).take(1300)) } }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (failure: Exception) { error = failure.message }
                }
            }) { Text("Bookmark", color = colors.third, fontSize = 12.sp) }
        }
        val translateButton: @Composable () -> Unit = {
            TextButton(enabled = !translating && !shownContent?.text.isNullOrBlank(), onClick = {
                if (translated != null) showOriginal = !showOriginal
                else {
                    val requestedChapter = chapters.getOrNull(chapter)?.id
                    val requestedContent = content
                    manualTranslation = scope.launch {
                    translating = true
                    try {
                        val result = EbookTranslation.translate(context, client.owner, requestedContent?.text.orEmpty(), chapters.getOrNull(chapter)?.title.orEmpty(), prefs)
                        if (chapters.getOrNull(chapter)?.id == requestedChapter && content == requestedContent) { translated = result; showOriginal = false }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        error = failure.message
                    } finally {
                        translating = false
                    }
                    }
                }
            }) {
                Text(
                    if (translating) "Translating…" else if (translated == null) "Translate chapter" else if (showOriginal) "Show translation" else "Show original",
                    fontSize = 11.sp,
                    color = colors.third,
                )
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(if (short) 48.dp else 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ReaderIcon(Icons.Rounded.Close, "Close reader", colors.third) { close() }
                ReaderIcon(Icons.AutoMirrored.Rounded.List, "Chapters", colors.third) { panel = "Chapters" }
                Text(chapters.getOrNull(chapter)?.title ?: book.title, color = colors.third, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                if (short && !prefs.focusMode) marks()
                ReaderIcon(Icons.Rounded.Search, "Search chapter", colors.third) { panel = "Search chapter" }
                ReaderIcon(Icons.Rounded.Settings, "Reading settings", colors.third) { panel = "settings" }
            }
            if (!prefs.focusMode && !short) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { marks() }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = prefs.brightness / 100f }) {
                val isWideSpread = maxWidth >= 900.dp && prefs.mode == "book"
                if (book.format == "pdf" && (showOriginal || translated == null) && book.localFile != null && chapters.isNotEmpty()) {
                    val pdfFile = File(book.localFile)
                    if (prefs.pdfContinuous) {
                        PdfContinuousViewer(
                            file = pdfFile,
                            count = chapters.size,
                            initial = chapter,
                            seek = pdfSeek,
                            fitMode = prefs.pdfFitMode,
                            zoom = prefs.pdfZoom,
                            selectMode = pdfSelectMode,
                            allHighlights = bookPassages,
                            speakingPage = narrationPage,
                            speakingOffset = speechOffset,
                            speaking = speaking,
                            onPosition = { index, fraction -> chapter = index; progress = fraction },
                            onSelection = { pageIdx, sel, rects ->
                                pdfSelectionPage = pageIdx
                                selection = sel
                                pdfSelectionRects = rects
                            },
                        )
                    } else {
                        val pageHighlights = remember(bookPassages, chapter) {
                            bookPassages.filter { (it.pdfPage == chapter || (it.pdfPage < 0 && it.chapter == chapter)) && it.pdfRects.isNotEmpty() }
                        }
                        FlipbookCurlHost(
                            enabled = !pdfSelectMode && prefs.pdfZoom <= 1.05f && pdfScale <= 1.05f,
                            paperColor = colors.second,
                            isSpread = false,
                            soundEnabled = prefs.pageTurnSound,
                            turnTrigger = curlTrigger,
                            turnDirection = curlDir,
                            onTurnCommitted = { dir -> if (chapter + dir in chapters.indices) jump(chapter + dir) },
                        ) {
                            PdfInteractivePage(
                                file = pdfFile,
                                pageIndex = chapter,
                                fitMode = prefs.pdfFitMode,
                                zoom = prefs.pdfZoom,
                                selectMode = pdfSelectMode,
                                seekFraction = progress,
                                onScaleChanged = { pdfScale = it },
                                highlights = pageHighlights,
                                speakingOffset = speechOffset,
                                speaking = speaking && narrationPage == chapter,
                                onSelection = { sel, rects ->
                                    pdfSelectionPage = chapter
                                    selection = sel
                                    pdfSelectionRects = rects
                                },
                            )
                        }
                    }
                    // PC PdfViewToolbar floating pill
                    if (!prefs.focusMode) {
                        PdfViewToolbar(
                            fitMode = prefs.pdfFitMode,
                            zoom = prefs.pdfZoom,
                            continuous = prefs.pdfContinuous,
                            selectMode = pdfSelectMode,
                            onFitMode = { mode -> updatePrefs { it.copy(pdfFitMode = mode) } },
                            onZoom = { z -> updatePrefs { it.copy(pdfZoom = z) } },
                            onContinuous = { cont -> updatePrefs { it.copy(pdfContinuous = cont) } },
                            onSelectMode = { sel -> pdfSelectMode = sel; if (!sel) { selection = null; pdfSelectionRects = emptyList() } },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                        )
                    }
                } else {
                    shownContent?.let { body ->
                        val chapterPassages = bookPassages.filter {
                            if (it.chapterId.isNotBlank()) it.chapterId == chapters.getOrNull(chapter)?.id else it.chapter == chapter
                        }
                        FlipbookCurlHost(
                            enabled = prefs.mode == "book",
                            paperColor = colors.second,
                            isSpread = isWideSpread,
                            soundEnabled = false,
                            turnTrigger = curlTrigger,
                            turnDirection = curlDir,
                            onTurnCommitted = { dir -> web?.evaluateJavascript("window.harborTurn?.($dir)", null) },
                        ) {
                            ReaderText(
                                body,
                                prefs,
                                progress,
                                chapterPassages,
                                seekOffset = seekOffset,
                                onWeb = { web = it },
                                onProgress = { progress = it },
                                onSelection = { selection = it; pdfSelectionRects = emptyList() },
                                onBoundary = { delta -> if (chapter + delta in chapters.indices) jump(chapter + delta) },
                            )
                        }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
                if (!busy && chapters.isEmpty()) Text("No readable chapters found.", color = colors.third, modifier = Modifier.align(Alignment.Center))
            }
            if (shownContent != null && !prefs.focusMode && (!short || speaking || narrationStart > 0)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (!short) translateButton()
                    if (speaking || narrationStart > 0) {
                        Slider(
                            narrationStart.toFloat().coerceIn(0f, shownContent.text.length.coerceAtLeast(1).toFloat()),
                            { value -> narrationStart = value.toInt(); narrator.stop() },
                            modifier = Modifier.weight(1f),
                            valueRange = 0f..shownContent.text.length.coerceAtLeast(1).toFloat(),
                        )
                    }
                }
            }
            selection?.takeIf { it.text.isNotBlank() }?.let { selected ->
                val targetPage = if (book.format == "pdf" && (showOriginal || translated == null)) (if (pdfSelectionPage >= 0) pdfSelectionPage else chapter) else -1
                Row(Modifier.fillMaxWidth().background(HarborColors.ElevatedSolid), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = {
                        editing = EbookPassage(
                            UUID.randomUUID().toString(),
                            book.id,
                            if (targetPage >= 0) targetPage else chapter,
                            progress,
                            selected.text,
                            start = selected.start,
                            end = selected.end,
                            chapterId = chapters.getOrNull(if (targetPage >= 0) targetPage else chapter)?.id.orEmpty(),
                            pdfPage = targetPage,
                            pdfRects = pdfSelectionRects,
                        )
                    }) { Text("Highlight / Note") }
                    TextButton(onClick = {
                        editing = EbookPassage(
                            UUID.randomUUID().toString(),
                            book.id,
                            if (targetPage >= 0) targetPage else chapter,
                            progress,
                            selected.text,
                            start = selected.start,
                            end = selected.end,
                            chapterId = chapters.getOrNull(if (targetPage >= 0) targetPage else chapter)?.id.orEmpty(),
                            reference = true,
                            pdfPage = targetPage,
                            pdfRects = pdfSelectionRects,
                        )
                    }) { Text("Reference") }
                    TextButton(enabled = ttsReady, onClick = {
                        scope.launch {
                            try {
                                val fullText = if (targetPage >= 0 && book.localFile != null) EbookPdf.extractPageText(context, File(book.localFile), targetPage).fullText else shownContent?.text.orEmpty()
                                narrationPage = if (targetPage >= 0) targetPage else chapter
                                if (selected.start in fullText.indices && selected.end in (selected.start + 1)..fullText.length) narrator.play(fullText.substring(0, selected.end), prefs, book.language, selected.start)
                                else narrator.play(selected.text, prefs, book.language)
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (failure: Exception) { error = failure.message }
                        }
                    }) { Text("Listen") }
                }
            }
            Row(Modifier.fillMaxWidth().height(if (short) 48.dp else 58.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (chapter > 0) jump(chapter - 1) }, enabled = chapter > 0) { Icon(Icons.Rounded.SkipPrevious, "Previous chapter", tint = colors.third) }
                IconButton(onClick = { turnPage(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous page", tint = colors.third) }
                Text("${chapter + 1} / ${chapters.size} · ${(progress * 100).toInt()}%", color = colors.third, fontSize = 11.sp, modifier = Modifier.weight(1f))
                if (short && shownContent != null && !prefs.focusMode) translateButton()
                IconButton(
                    enabled = ttsReady && !shownContent?.text.isNullOrBlank(),
                    onClick = {
                        if (speaking) narrator.stop()
                        else shownContent?.let { narrationPage = chapter; narrator.play(it.text, prefs, book.language, narrationStart.coerceIn(0, it.text.length)) }
                    },
                ) { Icon(if (speaking) Icons.Rounded.Pause else Icons.Rounded.Headphones, if (speaking) "Pause narration" else "Read aloud", tint = colors.third) }
                IconButton(onClick = { turnPage(1) }) { Icon(Icons.Rounded.ChevronRight, "Next page", tint = colors.third) }
                IconButton(onClick = { if (chapter < chapters.lastIndex) jump(chapter + 1) }, enabled = chapter < chapters.lastIndex) { Icon(Icons.Rounded.SkipNext, "Next chapter", tint = colors.third) }
            }
        }
    }

    if (panel == "settings") {
        EbookSettings(repository, client, state, voices) { panel = null }
    } else if (panel == "Chapters") {
        ChapterSheet(chapters, chapter, progress, { panel = null }) { index -> if (index == chapter) panel = null else jump(index) }
    } else panel?.let { name ->
        AlertDialog(
            onDismissRequest = { panel = null },
            title = { NameText(name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (name) {
                        "Search chapter" -> {
                            OutlinedTextField(search, { search = it }, label = { Text("Find a word or passage") })
                            if (search.isNotBlank()) {
                                content?.text?.split("\n\n")?.filter { it.contains(search, true) }?.take(100)?.forEach { passage ->
                                    TextButton(onClick = {
                                        val offset = content?.text?.indexOf(passage)?.coerceAtLeast(0) ?: 0
                                        if (book.format == "pdf" && book.localFile != null) scope.launch {
                                            val pageText = EbookPdf.extractPageText(context, File(book.localFile), chapter)
                                            val match = pageText.fullText.indexOf(search, offset, ignoreCase = true)
                                            val runs = pageText.runs.filter { it.end > match && it.start < match + search.length }
                                            if (runs.isNotEmpty()) {
                                                progress = runs.first().rect.top
                                                pdfSeek = chapter to progress
                                                pdfSearchRects = runs.map { it.rect }
                                            }
                                            panel = null
                                        } else {
                                            seekOffset = offset
                                            web?.evaluateJavascript("window.harborFind?.($offset)", null)
                                            panel = null
                                        }
                                    }) { Text(passage.take(180)) }
                                }
                            }
                        }
                        else -> {
                            val passages = state.passages.filter { it.bookId == book.id && it.bookmark == (name == "Bookmarks") }
                            if (passages.isEmpty()) Text("No saved passages yet.")
                            passages.forEach { passage ->
                                Column {
                                    TextButton(onClick = {
                                        if (passage.bookmark) jump(chapters.indexOfFirst { it.id == passage.chapterId }.takeIf { it >= 0 } ?: passage.chapter, passage.progress, passage.start)
                                        else editing = passage
                                    }) {
                                        Text("${passage.title.ifBlank { passage.text.take(100) }}\n${chapters.getOrNull(passage.chapter)?.title.orEmpty()}")
                                    }
                                    Row {
                                        TextButton(onClick = { jump(chapters.indexOfFirst { it.id == passage.chapterId }.takeIf { it >= 0 } ?: passage.chapter, passage.progress, passage.start) }) { Text("Go to passage") }
                                        TextButton(onClick = { scope.launch {
                                            try { client.change { it.copy(passages = it.passages.filterNot { saved -> saved.id == passage.id }) } }
                                            catch (cancel: CancellationException) { throw cancel }
                                            catch (failure: Exception) { error = failure.message }
                                        } }) { Text("Delete") }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { panel = null }) { Text("Close") } },
        )
    }

    editing?.let { passage ->
        PassageEditor(
            passage,
            onClose = { editing = null },
            onSave = { updated ->
                scope.launch {
                    try {
                        client.change { it.copy(passages = (listOf(updated) + it.passages.filterNot { old -> old.id == updated.id }).take(1300)) }
                        editing = null
                        selection = null
                        pdfSelectionRects = emptyList()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        error = failure.message
                    }
                }
            },
        )
    }

    pendingChallenge?.let { req -> EbookChallengeDialog(req) }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Reader") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null; retry++ }) { Text("Retry") } },
            dismissButton = { TextButton(onClick = { error = null; close() }) { Text("Close reader") } },
        )
    }
}

@Composable
private fun ReaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, ink: Color, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = ink, modifier = Modifier.size(20.dp)) }
}

private fun readerColors(theme: String): Triple<Color, Color, Color> = when (theme) {
    "light" -> Triple(Color(0xFFC8C0B3), Color(0xFFF4EDDF), Color(0xFF29251F))
    "dim" -> Triple(Color(0xFF17130F), Color(0xFF2D261E), Color(0xFFEADBC5))
    else -> Triple(Color(0xFF090A0C), Color(0xFF17181B), Color(0xFFE9E3D8))
}

@Composable
private fun PassageEditor(passage: EbookPassage, onClose: () -> Unit, onSave: (EbookPassage) -> Unit) {
    var value by remember(passage.id) { mutableStateOf(passage) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (value.reference) "Reference passage" else "Highlighted passage") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(value.text.take(1000), color = HarborColors.InkMuted)
                OutlinedTextField(value.title, { value = value.copy(title = it) }, label = { Text("Title (optional)") })
                OutlinedTextField(value.body, { value = value.copy(body = it) }, label = { Text("Write here… nothing will interrupt you.") }, minLines = 4)
                Choice("Ink colour", value.color, listOf("#f2c867", "#efa862", "#e89991", "#d184a5", "#bba4d9", "#9fc8dd", "#8fc9c2", "#b4cfa2")) { value = value.copy(color = it) }
                ReaderSlider("Ink density", value.density, .08f..1f) { value = value.copy(density = it) }
                OutlinedTextField(value.tags, { value = value.copy(tags = it) }, label = { Text("Tags: study, character, quote") })
                ReaderToggle("Reference", value.reference) { value = value.copy(reference = it) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
