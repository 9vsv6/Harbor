package app.harbor.android.data.ebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class PdfTextRun(
    val text: String,
    val start: Int,
    val end: Int,
    val rect: EbookPdfRect,
)

data class PdfPageText(
    val fullText: String,
    val runs: List<PdfTextRun>,
)

/**
 * Mirrors PC src/lib/ebook/{pdf,pdf-render,pdf-cache,pdf-view-settings}.ts.
 * Uses pdfbox-android so text extraction, word bounding boxes (selectable overlay & highlights),
 * and PDF read-aloud work on every supported Android version (API 26+), not just API 35+.
 */
object EbookPdf {
    private val initialized = AtomicBoolean(false)
    private val textCache = LruCache<String, PdfPageText>(24)
    private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Synchronized
    fun ensureInit(context: Context) {
        if (!initialized.get()) {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialized.set(true)
        }
    }

    fun zoomPdf(current: Float, delta: Float): Float =
        (((current + delta) * 100f).roundToInt() / 100f).coerceIn(0.5f, 3.0f)

    suspend fun extractPageText(context: Context, file: File, pageIndex: Int): PdfPageText = withContext(Dispatchers.IO) {
        val key = "${file.absolutePath}:${file.lastModified()}:$pageIndex"
        textCache.get(key)?.let { return@withContext it }
        ensureInit(context)
        val extracted = runCatching {
            PDDocument.load(file).use { doc ->
                val total = doc.numberOfPages
                if (total <= 0) return@use PdfPageText("", emptyList())
                val clamped = pageIndex.coerceIn(0, total - 1)
                val page = doc.getPage(clamped)
                val box = page.cropBox ?: page.mediaBox
                val rotated = page.rotation % 180 != 0
                val pageW = (if (rotated) box.height else box.width).coerceAtLeast(1f)
                val pageH = (if (rotated) box.width else box.height).coerceAtLeast(1f)
                val runs = mutableListOf<PdfTextRun>()
                val builder = StringBuilder()

                val stripper = object : PDFTextStripper() {
                    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                        if (text.isBlank() || textPositions.isEmpty()) {
                            super.writeString(text, textPositions)
                            return
                        }
                        // PDFBox can insert spaces that have no TextPosition, and a ligature can
                        // contain several characters. Map glyph spans before grouping words.
                        var cursor = 0
                        val glyphs = textPositions.map { position ->
                            val glyph = position.unicode.orEmpty()
                            val at = text.indexOf(glyph, cursor).takeIf { it >= cursor } ?: cursor
                            val end = (at + glyph.length.coerceAtLeast(1)).coerceAtMost(text.length)
                            cursor = end
                            Triple(at, end, position)
                        }
                        for (match in Regex("\\S+").findAll(text)) {
                            val slice = glyphs.filter { it.first <= match.range.last && it.second > match.range.first }.map { it.third }
                            if (slice.isEmpty()) continue
                            if (builder.isNotEmpty() && !builder.last().isWhitespace()) builder.append(' ')
                            val startOffset = builder.length
                            builder.append(match.value)
                            runs.add(PdfTextRun(match.value, startOffset, builder.length, EbookPdfRect(
                                left = (slice.minOf { it.xDirAdj } / pageW).coerceIn(0f, 1f),
                                top = (slice.minOf { it.yDirAdj - it.heightDir } / pageH).coerceIn(0f, 1f),
                                right = (slice.maxOf { it.xDirAdj + it.widthDirAdj } / pageW).coerceIn(0f, 1f),
                                bottom = (slice.maxOf { it.yDirAdj + it.heightDir * 0.25f } / pageH).coerceIn(0f, 1f),
                            )))
                        }
                        if (builder.isNotEmpty() && !builder.last().isWhitespace()) builder.append(' ')
                        super.writeString(text, textPositions)
                    }

                    override fun writeLineSeparator() {
                        if (builder.isNotEmpty() && builder.last() != '\n') builder.append('\n')
                        super.writeLineSeparator()
                    }
                }
                stripper.sortByPosition = true
                stripper.startPage = clamped + 1
                stripper.endPage = clamped + 1
                val fallbackText = stripper.getText(doc).trim()
                val finalText = builder.toString().trim().ifBlank { fallbackText }
                PdfPageText(finalText, runs)
            }
        }.getOrElse { PdfPageText("", emptyList()) }
        textCache.put(key, extracted)
        extracted
    }

    suspend fun renderPage(file: File, pageIndex: Int, width: Int): Bitmap = withContext(Dispatchers.IO) {
        val targetW = width.coerceIn(320, 2000)
        val key = "${file.absolutePath}:${file.lastModified()}:$pageIndex:$targetW"
        bitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        val bmp = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(pageIndex.coerceIn(0, renderer.pageCount - 1)).use { source ->
                    val h = (targetW.toFloat() / source.width * source.height).toInt().coerceIn(1, 4000)
                    Bitmap.createBitmap(targetW, h, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(Color.WHITE)
                        source.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
        bitmapCache.put(key, bmp)
        bmp
    }
}
