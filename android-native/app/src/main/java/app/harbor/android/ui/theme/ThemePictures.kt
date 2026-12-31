package app.harbor.android.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** A picture you pick for a theme (image-utils.ts): copied into the app, made small enough to draw. */
class PicturePicker internal constructor(val busy: Boolean, val pick: () -> Unit)

/** [name] keeps one picture of each kind; [opaque] ones are saved as JPEG. */
@Composable
fun rememberPicturePicker(name: String, longest: Int, opaque: Boolean, onDone: (String) -> Unit): PicturePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val path = withContext(Dispatchers.IO) { runCatching { importPicture(context, uri, name, longest, opaque) }.getOrNull() }
            busy = false
            if (path != null) onDone(path)
            else app.harbor.android.i18n.I18n.toast(context, app.harbor.android.i18n.I18n.tr("Couldn't read that image. Try a different file."), android.widget.Toast.LENGTH_LONG).show()
        }
    }
    return PicturePicker(busy) { runCatching { launcher.launch("image/*") } }
}

private fun importPicture(context: Context, uri: Uri, name: String, longest: Int, opaque: Boolean): String? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
    if (size.outWidth <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((max(size.outWidth, size.outHeight) / longest).coerceAtLeast(1)) }
    val read = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    val turned = turn(context, uri, read)
    val scale = longest.toFloat() / max(turned.width, turned.height)
    val fitted = if (scale < 1f) Bitmap.createScaledBitmap(turned, (turned.width * scale).toInt().coerceAtLeast(1), (turned.height * scale).toInt().coerceAtLeast(1), true) else turned
    val dir = File(context.filesDir, "theme").apply { mkdirs() }
    // A new name each time, so what shows the old one notices.
    val file = File(dir, "$name-${System.currentTimeMillis()}.${if (opaque) "jpg" else "png"}")
    file.outputStream().use { fitted.compress(if (opaque) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 88, it) }
    return file.absolutePath
}

/** Phone photos lie on their side in the file; the EXIF note says how to stand them up. */
private fun turn(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
    val degrees = runCatching {
        context.contentResolver.openInputStream(uri)?.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }
    }.getOrNull().let { when (it) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f } }
    if (degrees == 0f) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
}
