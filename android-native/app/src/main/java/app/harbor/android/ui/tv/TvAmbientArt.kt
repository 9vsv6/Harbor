package app.harbor.android.ui.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.harbor.android.ui.HarborColors
import coil.transform.Transformation
import kotlin.math.roundToInt

/** How much of the page's width the backdrop takes, from its far side. */
internal const val ART_SHARE = 0.76f

/**
 * The backdrop's shading for a page of [page]'s size: the art fading in from its left edge, scrim-side, the page
 * fade at the bottom, the top fade and the void behind the copy. Painted once into a small picture, and into
 * each backdrop as it is read: the TV then draws the art and its shading in one pass instead of two.
 */
internal class AmbientShade(val page: Size, private val rtl: Boolean, density: Density) {
    private val colours = listOf(HarborColors.Canvas, Void)
    val picture: ImageBitmap = smallPicture("ambient", page, if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, density) {
        val artLeft = size.width * (1f - ART_SHARE)
        // The art and the words swap sides in Arabic, so the shading between them does too.
        scale(if (rtl) -1f else 1f, 1f) {
            drawRect(
                Brush.horizontalGradient(
                    0f to HarborColors.Canvas, 0.17f to HarborColors.Canvas.copy(alpha = 0.5f), 0.38f to Color.Transparent,
                    startX = artLeft, endX = size.width,
                ),
                topLeft = Offset(artLeft, 0f), size = Size(size.width - artLeft, size.height),
            )
            drawRect(Brush.horizontalGradient(
                0f to Void.copy(alpha = 0.82f), 0.3f to Void.copy(alpha = 0.52f), 0.52f to Void.copy(alpha = 0.16f), 0.7f to Color.Transparent,
                endX = size.width,
            ))
            drawRect(Brush.radialGradient(
                0f to Void, 0.38f to Void.copy(alpha = 0.55f), 0.7f to Color.Transparent,
                center = Offset(size.width * 0.08f, size.height * 0.38f), radius = size.width * 0.75f,
            ))
        }
        drawRect(Brush.verticalGradient(
            0.42f to Color.Transparent, 0.62f to HarborColors.Canvas.copy(alpha = 0.55f), 0.8f to HarborColors.Canvas.copy(alpha = 0.92f), 1f to HarborColors.Canvas,
            endY = size.height,
        ))
        drawRect(Brush.verticalGradient(0f to Void.copy(alpha = 0.8f), 0.26f to Color.Transparent, endY = size.height))
    }

    /** Where the art lies on the page, from its left edge. */
    val artWidth = (page.width * ART_SHARE).roundToInt()
    val artLeft = if (rtl) 0 else page.width.roundToInt() - artWidth

    /** Cuts a backdrop to what the page shows of it and lays the shading over it. */
    val onto = object : Transformation {
        override val cacheKey = "ambient:$page:$rtl:$colours"

        override suspend fun transform(input: Bitmap, size: coil.size.Size): Bitmap {
            val cut = coverCut(input.width, input.height, artWidth, page.height.roundToInt())
            // No larger than the art's own dots, nor than the page's.
            val width = minOf(cut[1] - cut[0], artWidth).coerceAtLeast(1)
            val height = minOf(cut[2], page.height.roundToInt()).coerceAtLeast(1)
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val canvas = Canvas(out)
            canvas.drawBitmap(input, Rect(cut[0], 0, cut[1], cut[2]), Rect(0, 0, width, height), smooth)
            // Read for this alone and nearly 4 MB: left to the garbage collector, a few stops along a row can hold tens of MB.
            input.recycle()
            canvas.scale(width / artWidth.toFloat(), height / page.height)
            canvas.translate(-artLeft.toFloat(), 0f)
            canvas.drawBitmap(picture.asAndroidBitmap(), null, RectF(0f, 0f, page.width, page.height), smooth)
            // The canvas holds the picture's memory too, recycled or not, until it is collected itself.
            canvas.setBitmap(null)
            // Handed to the GPU here rather than on the frame that first shows it.
            return out.copy(Bitmap.Config.HARDWARE, false)?.also { out.recycle() } ?: out
        }
    }

    companion object {
        /** The page on screen's, for the backdrops read ahead of it. */
        @Volatile var last: AmbientShade? = null
    }
}

/** The part of a picture that fills a [boxWidth] x [boxHeight] box, from its top and its middle: left, right, bottom. */
internal fun coverCut(width: Int, height: Int, boxWidth: Int, boxHeight: Int): IntArray {
    val scale = maxOf(boxWidth / width.toFloat(), boxHeight / height.toFloat())
    val w = (boxWidth / scale).roundToInt().coerceIn(1, width)
    val h = (boxHeight / scale).roundToInt().coerceIn(1, height)
    val left = (width - w) / 2
    return intArrayOf(left, left + w, h)
}
