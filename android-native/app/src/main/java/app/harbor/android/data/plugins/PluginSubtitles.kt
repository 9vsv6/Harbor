package app.harbor.android.data.plugins

import app.harbor.android.data.Subtitle
import com.lagradost.cloudstream3.SubtitleFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Subtitles CloudStream plugins hand over with their links, kept by the episode's video id (a
 * Stremio id like "tt123:1:2", or "plugin:<data>" on the Plugins page) so the player can list
 * them beside the addons' subtitles.
 */
object PluginSubtitles {
    private val byVideo = ConcurrentHashMap<String, List<Subtitle>>()

    fun add(videoId: String, file: SubtitleFile, from: String) {
        if (file.url.isBlank()) return
        val sub = Subtitle(url = file.url, lang = lang(file.lang), label = file.lang, from = from)
        byVideo.merge(videoId, listOf(sub)) { old, new -> (old + new).distinctBy { it.url } }
        android.util.Log.i("HarborPlugins", "$from subtitle ${file.lang} -> ${sub.lang} for $videoId")
    }

    fun get(videoId: String): List<Subtitle> = byVideo[videoId].orEmpty()

    /** CloudStream plugins name a language ("Arabic", "English", "ar"); Harbor lists by ISO 639 code. */
    private fun lang(name: String): String {
        val clean = name.trim().substringBefore(' ').substringBefore('(').substringBefore('-').lowercase(Locale.ROOT)
        if (clean.length in 2..3 && clean.all { it.isLetter() }) return clean
        val match = Locale.getAvailableLocales().firstOrNull {
            it.getDisplayLanguage(Locale.ENGLISH).equals(clean, true) || it.getDisplayLanguage(it).equals(clean, true)
        }
        return match?.language?.takeIf { it.isNotBlank() } ?: "und"
    }
}
