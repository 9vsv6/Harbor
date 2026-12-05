package app.harbor.android.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Bound decoding before cropping: camera photos must not exhaust the UI process. */
internal suspend fun profileWebp(context: Context, uri: Uri, banner: Boolean): ByteArray = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    fun stream() = resolver.openInputStream(uri) ?: error("That image could not be read.")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, bounds) }
    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "That image could not be read." }
    val options = BitmapFactory.Options()
    options.inSampleSize = 1
    while (bounds.outWidth / options.inSampleSize > 4096 || bounds.outHeight / options.inSampleSize > 4096) options.inSampleSize *= 2
    val decoded = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: error("That image could not be read.")
    var image = decoded
    try {
        val orientation = runCatching { stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply { when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        } }
        if (!matrix.isIdentity) image = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        val width = if (banner) 1500 else 512
        val height = if (banner) 500 else 512
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val scale = maxOf(width.toFloat() / image.width, height.toFloat() / image.height)
            val w = image.width * scale
            val h = image.height * scale
            Canvas(output).drawBitmap(image, null, RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            ByteArrayOutputStream().use { bytes ->
                @Suppress("DEPRECATION")
                val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                check(output.compress(format, 90, bytes)) { "Could not process image." }
                bytes.toByteArray()
            }
        } finally { output.recycle() }
    } finally {
        if (image !== decoded) image.recycle()
        decoded.recycle()
    }
}
