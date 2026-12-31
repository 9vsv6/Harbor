package app.harbor.android.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.harbor.android.data.Subtitle
import java.io.File
import java.io.IOException
import java.util.Locale

/** A subtitle file picked on this device ("Load file" in the subtitle menu). */
internal object LocalSubtitle {
    private const val MAX_BYTES = 20L * 1024 * 1024
    private val twoLetter: Set<String> by lazy { Locale.getISOLanguages().toSet() }

    /** Its own copy in the cache, named as you had it; [usual] is your subtitle language. */
    fun copy(context: Context, uri: Uri, usual: String): Subtitle {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty().ifBlank { "subtitle.srt" }
        val folder = File(context.cacheDir, "picked-subtitles").apply { mkdirs() }
        val file = File(folder, "${System.currentTimeMillis()}-${name.replace(Regex("""[^\p{L}\p{N}._-]+"""), "_").takeLast(80)}")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file didn't open")
            input.use { from ->
                file.outputStream().use { to ->
                    val buffer = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val read = from.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) throw IOException("Subtitle file is too large")
                        to.write(buffer, 0, read)
                    }
                }
            }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        // Only the newest few stay: the rest belonged to videos watched before.
        folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(10)?.forEach { it.delete() }
        return Subtitle(
            id = "local", url = file.toURI().toString(), lang = languageIn(name) ?: usual.ifEmpty { "und" },
            label = name, release = name.substringBeforeLast('.'), format = name.substringAfterLast('.', ""), from = "Imported",
        )
    }

    /** "Film.2020.ar.srt" is Arabic. */
    fun languageIn(name: String): String? {
        val parts = name.substringBeforeLast('.').split('.', '_')
        return parts.drop(1).lastOrNull()?.lowercase()?.let(::languageKey)?.takeIf { it in twoLetter }
    }
}
