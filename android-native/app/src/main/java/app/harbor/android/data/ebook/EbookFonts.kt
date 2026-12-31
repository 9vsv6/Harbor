package app.harbor.android.data.ebook

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Mirrors PC src/lib/custom-fonts.ts and src/lib/font-storage.ts.
 * Supports TTF, OTF, WOFF, and WOFF2 up to 32 MB for the eBook reader WebView (@font-face),
 * where Android's Chromium engine natively decodes all four web font formats.
 */
@androidx.annotation.Keep
private class FontValidationBridge(val result: (Boolean) -> Unit) {
    @JavascriptInterface fun complete(valid: Boolean) = result(valid)
}

object EbookFonts {
    private const val MAX_BYTES = 32L * 1024 * 1024

    val mimeTypes = arrayOf(
        "font/ttf",
        "font/otf",
        "font/woff",
        "font/woff2",
        "application/x-font-ttf",
        "application/x-font-opentype",
        "application/font-woff",
        "application/font-woff2",
        "application/octet-stream",
    )

    private val extFormat = mapOf(
        "ttf" to "truetype",
        "otf" to "opentype",
        "woff" to "woff",
        "woff2" to "woff2",
    )

    fun mimeForFormat(format: String): String = when (format) {
        "opentype" -> "font/otf"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        else -> "font/ttf"
    }

    fun formatForPath(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return extFormat[ext] ?: "truetype"
    }

    suspend fun importFont(context: Context, uri: Uri): EbookCustomFont = withContext(Dispatchers.IO) {
        val rawName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }.orEmpty()
        val ext = rawName.substringAfterLast('.', "").lowercase()
        val format = extFormat[ext] ?: error("Use a TTF, OTF, WOFF or WOFF2 file.")

        val dir = File(context.filesDir, "ebooks/fonts").apply { mkdirs() }
        val id = UUID.randomUUID().toString().take(8)
        val target = File(dir, "$id.$ext")
        try {
            var total = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_BYTES) { "That font is over 32 MB. Try a lighter file." }
                        output.write(buf, 0, n)
                    }
                }
            } ?: error("Cannot read the selected font file.")
            require(total > 16) { "That file is not a valid font." }
            validateMagicBytes(target, ext)
            validateDecodedFont(context, target, format)
            EbookCustomFont(id = id, name = prettyName(rawName), path = target.absolutePath, format = format)
        } catch (failure: Exception) {
            target.delete()
            throw failure
        }
    }

    suspend fun deleteFont(font: EbookCustomFont) = withContext(Dispatchers.IO) {
        check(!File(font.path).exists() || File(font.path).delete()) { "Could not delete font" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun validateDecodedFont(context: Context, file: File, format: String) {
        val data = android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP)
        withTimeout(15_000) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    val main = android.os.Handler(android.os.Looper.getMainLooper())
                    val view = WebView(context)
                    var closed = false
                    fun dispose() {
                        if (closed) return
                        closed = true
                        view.removeJavascriptInterface("FontValidation")
                        view.stopLoading()
                        view.destroy()
                    }
                    continuation.invokeOnCancellation { main.post { dispose() } }
                    view.settings.apply {
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = true
                    }
                    view.addJavascriptInterface(FontValidationBridge { valid -> main.post {
                        if (continuation.isActive) {
                            if (valid) continuation.resume(Unit)
                            else continuation.resumeWithException(IllegalArgumentException("That file is not a valid font."))
                        }
                        dispose()
                    } }, "FontValidation")
                    val html = """<html><script>new FontFace('Check', 'url(data:${mimeForFormat(format)};base64,$data)').load().then(()=>FontValidation.complete(true),()=>FontValidation.complete(false));</script></html>"""
                    view.loadDataWithBaseURL("https://harbor-font.invalid/", html, "text/html", "UTF-8", null)
                }
            }
        }
    }

    private fun validateMagicBytes(file: File, ext: String) {
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        val sig = String(header, Charsets.US_ASCII)
        val valid = when (ext) {
            "woff" -> sig == "wOFF"
            "woff2" -> sig == "wOF2"
            "otf" -> sig == "OTTO" || (header[0] == 0.toByte() && header[1] == 1.toByte())
            "ttf" -> (header[0] == 0.toByte() && header[1] == 1.toByte()) || sig == "true" || sig == "ttcf"
            else -> false
        }
        require(valid) { "That file is not a valid $ext font." }
    }

    private fun prettyName(filename: String): String {
        val base = filename
            .replace(Regex("\\.[^.]+$"), "")
            .replace(Regex("[-_]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (base.isNotEmpty()) base.take(36) else "Custom font"
    }
}
