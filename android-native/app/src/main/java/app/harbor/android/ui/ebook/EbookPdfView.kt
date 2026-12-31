package app.harbor.android.ui.ebook

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.ebook.EbookPassage
import app.harbor.android.data.ebook.EbookPdf
import app.harbor.android.data.ebook.EbookPdfRect
import app.harbor.android.data.ebook.PdfPageText
import app.harbor.android.data.ebook.PdfTextRun
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File
import kotlin.math.roundToInt

/**
 * Mirrors PC src/views/ebook/pdf-view-toolbar.tsx:
 * Floating pill toolbar with Fit page, Fit width, zoom out/reset/in, continuous mode,
 * and text-selection mode toggle.
 */
@Composable
internal fun PdfViewToolbar(
    fitMode: String,
    zoom: Float,
    continuous: Boolean,
    selectMode: Boolean,
    onFitMode: (String) -> Unit,
    onZoom: (Float) -> Unit,
    onContinuous: (Boolean) -> Unit,
    onSelectMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .widthIn(max = LocalConfiguration.current.screenWidthDp.dp - 16.dp)
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.74f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PdfToolbarPill("Fit page", active = fitMode == "page") { onFitMode("page"); onZoom(1f) }
        PdfToolbarPill("Fit width", active = fitMode == "width") { onFitMode("width"); onZoom(1f) }
        Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(16.dp).background(Color.White.copy(alpha = 0.25f)))
        IconButton(
            onClick = { onZoom(EbookPdf.zoomPdf(zoom, -0.15f)) },
            enabled = zoom > 0.5f,
            modifier = Modifier.size(30.dp),
        ) {
            Icon(Icons.Rounded.ZoomOut, "Zoom out PDF", tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onZoom(1f) }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Text("${(zoom * 100f).roundToInt()}%", color = Color.White, fontSize = 11.sp)
        }
        IconButton(
            onClick = { onZoom(EbookPdf.zoomPdf(zoom, 0.15f)) },
            enabled = zoom < 3.0f,
            modifier = Modifier.size(30.dp),
        ) {
            Icon(Icons.Rounded.ZoomIn, "Zoom in PDF", tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(16.dp).background(Color.White.copy(alpha = 0.25f)))
        IconButton(
            onClick = { onSelectMode(!selectMode) },
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (selectMode) Color.White.copy(alpha = 0.28f) else Color.Transparent),
        ) {
            Icon(Icons.Rounded.BorderColor, "Select PDF text", tint = Color.White, modifier = Modifier.size(16.dp))
        }
        IconButton(
            onClick = { onContinuous(!continuous) },
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (continuous) Color.White.copy(alpha = 0.28f) else Color.Transparent),
        ) {
            Icon(Icons.Rounded.ViewAgenda, "Continuous scroll", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PdfToolbarPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) Color.White.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}

/**
 * Renders a single PDF page with Fit Page / Fit Width / Zoom, saved PDF highlight rectangles,
 * live TTS speech-offset highlight, and a drag-to-select text overlay powered by pdfbox-android.
 */
@Composable
internal fun PdfInteractivePage(
    file: File,
    pageIndex: Int,
    fitMode: String,
    zoom: Float,
    selectMode: Boolean,
    highlights: List<EbookPassage>,
    speakingOffset: Int,
    speaking: Boolean,
    onSelection: (ReaderSelection?, List<EbookPdfRect>) -> Unit,
    modifier: Modifier = Modifier,
    continuous: Boolean = false,
    seekFraction: Float = 0f,
    onScaleChanged: (Float) -> Unit = {},
) {
    val context = LocalContext.current
    val scroll = rememberScrollState()
    LaunchedEffect(file, pageIndex, seekFraction, scroll.maxValue) {
        if (!continuous) scroll.scrollTo((seekFraction.coerceIn(0f, 1f) * scroll.maxValue).toInt())
    }
    var bitmap by remember(file, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var pageText by remember(file, pageIndex) { mutableStateOf<PdfPageText?>(null) }
    var error by remember(file, pageIndex) { mutableStateOf<String?>(null) }
    var pinchScale by remember(file, pageIndex, zoom) { mutableFloatStateOf(1f) }
    var panX by remember(file, pageIndex, zoom) { mutableFloatStateOf(0f) }
    var panY by remember(file, pageIndex, zoom) { mutableFloatStateOf(0f) }
    var selectedRuns by remember(file, pageIndex) { mutableStateOf<List<PdfTextRun>>(emptyList()) }

    LaunchedEffect(file, pageIndex) {
        error = null
        try {
            bitmap = EbookPdf.renderPage(file, pageIndex, 1500)
            pageText = EbookPdf.extractPageText(context, file, pageIndex)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.message ?: "Cannot render PDF page"
        }
    }

    val effectiveScale = (zoom * pinchScale).coerceIn(0.5f, 3f)
    val scaleCallback by rememberUpdatedState(onScaleChanged)
    LaunchedEffect(effectiveScale) { scaleCallback(effectiveScale) }
    val latestScale by rememberUpdatedState(effectiveScale)
    val selectionCallback by rememberUpdatedState(onSelection)
    LaunchedEffect(selectMode) { if (!selectMode) selectedRuns = emptyList() }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    BoxWithConstraints(if (continuous) modifier.fillMaxWidth() else modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            val ratio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
            val availableHeight = if (continuous) screenHeight * 0.7f else maxHeight
            val pageWidth = if (fitMode == "page") minOf(maxWidth, availableHeight * ratio) else maxWidth
            val canvasModifier = Modifier.requiredSize(pageWidth * effectiveScale, pageWidth / ratio * effectiveScale).let { base ->
                if (selectMode) {
                    base.pointerInput(pageText) {
                        var dragStart = Offset.Zero
                        var dragCurrent = Offset.Zero
                        detectDragGestures(
                            onDragStart = { start ->
                                dragStart = start
                                dragCurrent = start
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                dragCurrent = change.position
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val selLeft = minOf(dragStart.x, dragCurrent.x) / w
                                val selRight = maxOf(dragStart.x, dragCurrent.x) / w
                                val selTop = minOf(dragStart.y, dragCurrent.y) / h
                                val selBottom = maxOf(dragStart.y, dragCurrent.y) / h
                                val hits = pageText?.runs.orEmpty().filter { r ->
                                    r.rect.right >= selLeft && r.rect.left <= selRight &&
                                        r.rect.bottom >= selTop && r.rect.top <= selBottom
                                }
                                selectedRuns = if (hits.isEmpty()) emptyList() else pageText?.runs.orEmpty().filter { it.start >= hits.first().start && it.end <= hits.last().end }
                            },
                            onDragEnd = {
                                if (selectedRuns.isNotEmpty()) {
                                    val start = selectedRuns.first().start
                                    val end = selectedRuns.last().end
                                    val joined = pageText?.fullText?.substring(start, end).orEmpty()
                                    selectionCallback(ReaderSelection(joined, start, end), selectedRuns.map { it.rect })
                                } else {
                                    selectionCallback(null, emptyList())
                                }
                            },
                            onDragCancel = {
                                selectedRuns = emptyList()
                                selectionCallback(null, emptyList())
                            },
                        )
                    }
                } else {
                    base.pointerInput(zoom) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            pinchScale = (pinchScale * gestureZoom).coerceIn(0.5f / zoom, 3f / zoom)
                            if (latestScale <= 1.01f) {
                                panX = 0f
                                panY = 0f
                            } else {
                                panX += pan.x
                                panY += pan.y
                            }
                        }
                    }
                }
            }.graphicsLayer {
                translationX = panX
                translationY = panY
            }

            Box(if (continuous) Modifier.fillMaxWidth() else Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.Center) {
            Box(canvasModifier) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = app.harbor.android.i18n.I18n.tr("Page ${pageIndex + 1}"),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
                // Overlay saved PDF highlights, active narration word, and live drag selection.
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // Saved PDF highlights
                    for (passage in highlights) {
                        val baseColor = parseHexColor(passage.color)
                        val fill = baseColor.copy(alpha = passage.density.coerceIn(0.12f, 0.85f))
                        for (r in passage.pdfRects) {
                            drawRoundRect(
                                color = fill,
                                topLeft = Offset(r.left * w, r.top * h),
                                size = Size((r.right - r.left).coerceAtLeast(0.01f) * w, (r.bottom - r.top).coerceAtLeast(0.01f) * h),
                                cornerRadius = CornerRadius(4f, 4f),
                            )
                        }
                    }

                    // Active TTS narration word highlight
                    if (speaking && speakingOffset >= 0) {
                        val spoken = pageText?.runs?.firstOrNull { speakingOffset in it.start..it.end }
                        if (spoken != null) {
                            drawRoundRect(
                                color = Color(0x664DA6FF),
                                topLeft = Offset(spoken.rect.left * w, spoken.rect.top * h),
                                size = Size((spoken.rect.right - spoken.rect.left).coerceAtLeast(0.01f) * w, (spoken.rect.bottom - spoken.rect.top).coerceAtLeast(0.01f) * h),
                                cornerRadius = CornerRadius(4f, 4f),
                            )
                        }
                    }

                    // Live text-selection overlay
                    for (run in selectedRuns) {
                        drawRoundRect(
                            color = Color(0x66FF9F4D),
                            topLeft = Offset(run.rect.left * w, run.rect.top * h),
                            size = Size((run.rect.right - run.rect.left).coerceAtLeast(0.01f) * w, (run.rect.bottom - run.rect.top).coerceAtLeast(0.01f) * h),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                    }
                }
            }
            }
        } else if (error == null) {
            CircularProgressIndicator()
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

/** Mirrors PC pdf-continuous-view.tsx with highlights, selectable text overlay, and fit/zoom controls. */
@Composable
internal fun PdfContinuousViewer(
    file: File,
    count: Int,
    initial: Int,
    seek: Pair<Int, Float>?,
    fitMode: String,
    zoom: Float,
    selectMode: Boolean,
    allHighlights: List<EbookPassage>,
    speakingPage: Int,
    speakingOffset: Int,
    speaking: Boolean,
    onPosition: (Int, Float) -> Unit,
    onSelection: (Int, ReaderSelection?, List<EbookPdfRect>) -> Unit,
) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    val callback by rememberUpdatedState(onPosition)
    LaunchedEffect(seek) {
        seek?.let { (index, fraction) ->
            list.scrollToItem(index.coerceIn(0, (count - 1).coerceAtLeast(0)))
            withFrameNanos { }
            val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
            if (height > 0) list.scrollToItem(index, (fraction * height).toInt())
        }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 1
                callback(index, (offset.toFloat() / height.coerceAtLeast(1)).coerceIn(0f, 1f))
            }
    }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        items(count) { index ->
            val pageHighlights = remember(allHighlights, index) {
                allHighlights.filter { (it.pdfPage == index || (it.pdfPage < 0 && it.chapter == index)) && it.pdfRects.isNotEmpty() }
            }
            PdfInteractivePage(
                file = file,
                pageIndex = index,
                fitMode = fitMode,
                zoom = zoom,
                selectMode = selectMode,
                highlights = pageHighlights,
                speakingOffset = if (speakingPage == index) speakingOffset else -1,
                speaking = speaking && speakingPage == index,
                onSelection = { sel, rects -> onSelection(index, sel, rects) },
                modifier = Modifier.fillMaxWidth(),
                continuous = true,
            )
        }
    }
}

private fun parseHexColor(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(Color(0xFFF2C867))
