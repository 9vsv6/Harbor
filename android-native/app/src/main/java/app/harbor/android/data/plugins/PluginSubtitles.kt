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

    /** Which plugin each of its streams (URL or torrent hash) came from. */
    private val streamPlugin = ConcurrentHashMap<String, String>()

    fun stream(key: String, plugin: String) { streamPlugin[key] = plugin }

    /**
     * The episode's subtitles from the plugin that [streamKeys] (the playing stream's URL or hash)
     * came from; none for any other source: they're timed to that plugin's own video.
     */
    fun get(videoId: String, streamKeys: List<String?>): List<Subtitle> {
        val plugin = streamKeys.firstNotNullOfOrNull { it?.let(streamPlugin::get) } ?: return emptyList()
        return byVideo[videoId].orEmpty().filter { it.from == plugin }
    }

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
