package app.harbor.android.data

import app.harbor.android.perf.Perf
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shows' episode lists, kept in memory with when they were fetched. [load] gives a show's videos, or
 * null when the lookup failed. Callers asking for the same show at once share one lookup, which stops
 * when the last of them leaves.
 */
internal class CwEpisodeLists(
    private val timeoutMs: Long = 8_000L,
    /** As many as the rows fetch: two bodies are parsed at a time, and a weak TV can't hold four long shows' at once. */
    private val slots: () -> Int = { Perf.rowConcurrency },
    private val clock: () -> Long = System::currentTimeMillis,
    private val load: suspend (String) -> List<Video>?,
) {
    private val kept = ConcurrentHashMap<String, Pair<Long, List<Video>>>()
    // Only shares lookups under way: the lists themselves are in [kept], a failed lookup's old one too.
    private val lookups = SharedRequests<String, List<Video>>(max = 0, ttlMs = 0, cancelWhenUnused = true)

    private fun fresh(id: String): List<Video>? = kept[id]?.let { (at, list) ->
        list.takeIf { clock() - at < if (list.isEmpty()) CwResurface.NEGATIVE_TTL_MS else CwResurface.TTL_MS }
    }

    /** The show's numbered episodes. A failed lookup gives the last list known, or none, and is tried again next time. */
    suspend fun get(id: String): List<Video> = fresh(id) ?: lookups.get(id) {
        fresh(id) ?: run {
            val now = clock()
            withTimeoutOrNull(timeoutMs) { load(id) }
                ?.filter { (it.season ?: 0) >= 1 && it.episode != null }
                ?.also { kept[id] = now to it }
        }
    } ?: kept[id]?.second.orEmpty()

    /** The lists of several shows, a few at a time; each show is asked for once, even when that fails. */
    suspend fun all(ids: List<String>): Map<String, List<Video>> = coroutineScope {
        val gate = Semaphore(slots())
        ids.distinct().map { id -> async { id to gate.withPermit { get(id) } } }.awaitAll().toMap()
    }
}
