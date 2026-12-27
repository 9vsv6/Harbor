package app.harbor.android.data.plugins

import app.harbor.android.data.Stream
import java.util.concurrent.ConcurrentHashMap

/**
 * The servers behind a plugin's links. A link's address is new each time the plugin is asked, so what
 * worked and what didn't is kept by server.
 */
object PluginServers {
    private const val FAILED_MS = 10 * 60 * 1_000L
    private val failed = ConcurrentHashMap<String, Long>()

    /** The plugin's source and the server's name, whatever the quality: each server offers several. */
    fun of(stream: Stream): String = listOf(stream.name?.substringBefore('\n'), stream.title, stream.description).joinToString("|") { it.orEmpty().trim() }

    fun fail(stream: Stream, now: Long = System.currentTimeMillis()) { failed[of(stream)] = now + FAILED_MS }

    fun worked(stream: Stream) { failed.remove(of(stream)) }

    fun failed(stream: Stream, now: Long = System.currentTimeMillis()): Boolean = (failed[of(stream)] ?: 0L) > now

    /** Whether to start now: the server that played this title last is worth a short wait, unless it has failed since. */
    fun <T> pick(links: List<T>, last: String?, waited: Boolean, stream: (T) -> Stream): T? {
        val sorted = inOrder(links, last, stream)
        val first = sorted.firstOrNull() ?: return null
        return first.takeIf { waited || !failed(stream(it)) && (last == null || of(stream(it)) == last) }
    }

    /** The server that played it last, then the others as they came, and those that just failed at the end. */
    fun <T> inOrder(links: List<T>, last: String?, stream: (T) -> Stream): List<T> =
        links.sortedBy { val s = stream(it); if (failed(s)) 2 else if (last != null && of(s) == last) 0 else 1 }

    internal fun clear() = failed.clear()
}
