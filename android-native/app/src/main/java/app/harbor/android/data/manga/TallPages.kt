package app.harbor.android.data.manga

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import coil.ImageLoader
import coil.decode.BitmapFactoryDecoder
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.decode.ImageSource
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.pxOrElse
import kotlinx.coroutines.runInterruptible
import okio.BufferedSource

/**
 * Strip pages can be taller than a phone's graphics chip can draw in one piece (8192 pixels on many),
 * and then nothing shows at all. Like Mihon, a tall page is kept and drawn in slices.
 */
object TallPages {
    /** Taller than this is sliced: every supported phone can draw pictures of this height. */
    const val WHOLE_UP_TO = 4096
    const val SLICE = 2048

    /** Where a picture [height] tall is cut, top and bottom of each slice. */
    fun cuts(height: Int, slice: Int = SLICE): List<IntRange> =
        (0 until height step slice).map { top -> top until minOf(top + slice, height) }

    /** The powers of two that shrink a page [width] wide while it stays at least [wanted] wide. */
    fun sampleFor(width: Int, wanted: Int): Int {
        var sample = 1
        while (wanted > 0 && width / (sample * 2) >= wanted) sample *= 2
        return sample
    }

    /** [bitmap] in slices, when it is too tall to be drawn in one piece. */
    fun of(bitmap: Bitmap): Drawable? {
        if (bitmap.height <= WHOLE_UP_TO) return null
        return SlicedPage(bitmap.width, bitmap.height, cuts(bitmap.height).map { Bitmap.createBitmap(bitmap, 0, it.first, bitmap.width, it.count()) })
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val use = MangaPageLoads.useOf(options) ?: return null
            val (width, height) = sizeOf(result.source.source())
            if (width <= 0 || height <= WHOLE_UP_TO) return null
            // Slices aren't kept in memory, so there is nothing to make ready before the page shows.
            if (use != MangaPageLoads.Use.SHOWN) return Decoder { DecodeResult(ColorDrawable(), isSampled = false) }
            return Sliced(result.source, options, width, height)
        }

        private fun sizeOf(source: BufferedSource): Pair<Int, Int> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(source.peek().inputStream(), null, bounds)
            return bounds.outWidth to bounds.outHeight
        }
    }

    private class Sliced(
        private val source: ImageSource,
        private val options: Options,
        private val width: Int,
        private val height: Int,
    ) : Decoder {
        override suspend fun decode(): DecodeResult? = runInterruptible { slices() } ?: BitmapFactoryDecoder(source, options).decode()

        private fun slices(): DecodeResult? {
            val sample = sampleFor(width, options.size.width.pxOrElse { 0 })
            @Suppress("DEPRECATION")
            val region = runCatching { BitmapRegionDecoder.newInstance(source.file().toFile().path, false) }.getOrNull() ?: return null
            try {
                val how = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = options.config }
                val parts = cuts(height, SLICE * sample).map { rows ->
                    region.decodeRegion(Rect(0, rows.first, width, rows.last + 1), how) ?: return null
                }
                return DecodeResult(SlicedPage(width / sample, height / sample, parts), isSampled = sample > 1)
            } finally {
                region.recycle()
            }
        }
    }

    private class SlicedPage(private val width: Int, private val height: Int, private val parts: List<Bitmap>) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val total = parts.sumOf { it.height }

        override fun getIntrinsicWidth() = width
        override fun getIntrinsicHeight() = height

        override fun draw(canvas: Canvas) {
            val area = bounds
            var row = 0
            for (part in parts) {
                // Whole pixels, shared by both neighbours: no line shows where two slices meet.
                val top = area.top + (area.height().toLong() * row / total).toInt()
                row += part.height
                val bottom = area.top + (area.height().toLong() * row / total).toInt()
                val place = Rect(area.left, top, area.right, bottom)
                if (!canvas.quickReject(place.left.toFloat(), top.toFloat(), place.right.toFloat(), bottom.toFloat(), Canvas.EdgeType.BW)) {
                    canvas.drawBitmap(part, null, place, paint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
