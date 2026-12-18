package app.harbor.android.data.iptv

import app.harbor.android.data.Trailers
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Channels whose address is a web page and not a stream. Free playlists list many of these. A YouTube one
 * is played from the live video its page points at; Twitch gives out no stream to play.
 */
internal object WebChannels {
    sealed interface Found {
        data class Stream(val url: String) : Found
        /** Nothing to play, with a [message] fit to show. */
        data class Nothing(val message: String) : Found
    }

    private const val KEEP_MS = 10 * 60_000L
    private val VIDEO = Regex("(?:[?&]v=|youtu\\.be/|/embed/|/live/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")
    private val streams = ConcurrentHashMap<String, Pair<Long, String>>()

    private fun host(url: String): String =
        runCatching { URI(url.trim()).host }.getOrNull().orEmpty().lowercase(Locale.ROOT).removePrefix("www.").removePrefix("m.")

    private fun youtube(url: String) = host(url).let { it == "youtube.com" || it == "youtu.be" }
    private fun twitch(url: String) = host(url) == "twitch.tv"

    fun isPage(url: String): Boolean = youtube(url) || twitch(url)

    /** The video an address names by itself; a channel's own page has to be read first. */
    fun videoId(url: String): String? = VIDEO.find(url)?.groupValues?.get(1)

    /** [again] asks YouTube anew, after a stream it gave stopped working. */
    suspend fun find(url: String, again: Boolean = false): Found {
        if (!youtube(url)) return Found.Nothing("This channel only plays on Twitch.")
        if (again) streams.remove(url)
        streams[url]?.takeIf { System.currentTimeMillis() - it.first < KEEP_MS }?.let { return Found.Stream(it.second) }
        val stream = try {
            Trailers.liveStream(url, videoId(url))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            return Found.Nothing("YouTube didn't give a stream for this channel. Try again in a while.")
        }
        if (stream == null) return Found.Nothing("This channel isn't live on YouTube right now.")
        streams[url] = System.currentTimeMillis() to stream
        return Found.Stream(stream)
    }
}
