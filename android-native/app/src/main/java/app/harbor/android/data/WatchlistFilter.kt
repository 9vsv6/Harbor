package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What the Library's Watchlist tab leaves out: films you have watched and shows you have finished. */
internal object WatchlistFilter {
    /** A show you have started; [remote] is Stremio's own record of its episodes, if it has one. */
    data class Started(val meta: Meta, val remote: String?)

    private const val LOOKUPS = 4
    private const val LOOKUP_TIMEOUT_MS = 10_000L

    /** As `library.firstOrNull { it.id == id }` for every id. */
    private fun byId(library: List<LibraryItem>): Map<String, LibraryItem> =
        HashMap<String, LibraryItem>(library.size * 2).also { map -> library.forEach { if (it.id !in map) map[it.id] = it } }

    /** Every part of [ids] that ends before a ':', so `id in` it is the same as any of them starting with "id:". */
    internal fun prefixes(ids: Set<String>): Set<String> = ids.flatMapTo(HashSet()) { id ->
        id.indices.filter { id[it] == ':' }.map { id.substring(0, it) }
    }

    /**
     * The shows whose episode list has to be looked up. Not the ones marked watched as a whole, which are
     * left out already, nor those only Stremio's history has (removed there, in none of [others]): no
     * setting lists them. With [withHistory] those too, for when [others] may still grow.
     */
    fun started(library: List<LibraryItem>, others: List<Meta>, marked: Set<String>, withHistory: Boolean): List<Started> {
        val items = byId(library)
        val begun = prefixes(marked)
        val listed = HashSet<String>()
        library.forEach { if (withHistory || !it.removed) listed += it.id }
        others.forEach { listed += it.id }
        return (library.asSequence().filter { !it.removed || it.temp }.map { it.toMeta() } + others).distinctBy { it.id }
            .filter { (it.type == "series" || it.type == "anime") && it.id in listed && it.id !in marked }
            .mapNotNull { meta ->
                val remote = items[meta.id]?.state?.watched
                Started(meta, remote).takeIf { meta.id in begun || !remote.isNullOrEmpty() }
            }.toList()
    }

    /** The ids of the [started] shows with every released episode watched, a few looked up at a time. One that can't be read stays unfinished. */
    suspend fun finished(
        library: List<LibraryItem>, others: List<Meta>, marked: Set<String>, withHistory: Boolean,
        timeoutMs: Long = LOOKUP_TIMEOUT_MS, load: suspend (Started) -> Meta?,
    ): Set<String> = withContext(Dispatchers.Default) {
        val shows = started(library, others, marked, withHistory)
        val finished = ConcurrentHashMap.newKeySet<String>()
        val next = AtomicInteger()
        coroutineScope {
            List(minOf(LOOKUPS, shows.size)) {
                async {
                    while (true) {
                        val show = shows.getOrNull(next.getAndIncrement()) ?: break
                        val full = try {
                            withTimeoutOrNull(timeoutMs) { load(show) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        } ?: continue
                        val videos = full.videos.orEmpty()
                        if (LibraryProgress.seriesFinished(videos, marked, alsoWatched = LibraryProgress.watched(show.remote, videos))) finished += show.meta.id
                    }
                }
            }.awaitAll()
        }
        finished.toSet()
    }

    /** The [entries] still to watch. With [saved], only those you saved. */
    fun <T> unwatched(
        entries: List<T>, meta: (T) -> Meta, library: List<LibraryItem>, saved: Set<String>?,
        watchedIds: Set<String>, marked: Set<String>, finished: Set<String>,
    ): List<T> {
        val items = byId(library)
        return entries.filter { entry ->
            val title = meta(entry)
            (saved == null || SavedTitles.has(saved, title)) &&
                if (title.type == "movie") title.id !in watchedIds && !LibraryProgress.movieFinished(items[title.id])
                else title.id !in marked && title.id !in finished
        }
    }
}
