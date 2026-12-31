@file:Suppress("DEPRECATION")

package app.harbor.android.data.ebook

import android.content.Context
import android.graphics.Bitmap
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsicBlur
import coil.size.Size
import coil.transform.Transformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Compose's blur needs API 31; older readers blur the decoded background off the UI thread. */
internal class EbookBackgroundBlur(context: Context, private val radius: Int) : Transformation {
    private val context = context.applicationContext
    override val cacheKey = "ebook-background-blur:$radius"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = withContext(Dispatchers.IO) {
        val scale = minOf(1f, 720f / maxOf(input.width, input.height))
        val width = (input.width * scale).toInt().coerceAtLeast(1)
        val height = (input.height * scale).toInt().coerceAtLeast(1)
        val sampled = Bitmap.createScaledBitmap(input, width, height, true)
        val source = requireNotNull(sampled.copy(Bitmap.Config.ARGB_8888, false))
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val rs = RenderScript.create(context)
        try {
            val from = Allocation.createFromBitmap(rs, source)
            try {
                val to = Allocation.createFromBitmap(rs, output)
                try {
                    val blur = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs))
                    try {
                        blur.setRadius((radius * scale).coerceIn(0.1f, 25f))
                        blur.setInput(from)
                        blur.forEach(to)
                        to.copyTo(output)
                    } finally { blur.destroy() }
                } finally { to.destroy() }
            } finally { from.destroy() }
        } finally {
            rs.destroy()
            source.recycle()
            if (sampled !== input) sampled.recycle()
        }
        output
    }
}
