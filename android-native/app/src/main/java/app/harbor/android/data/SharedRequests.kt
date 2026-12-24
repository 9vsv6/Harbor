package app.harbor.android.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore

/**
 * Shares one request between everyone asking for the same thing at once, and keeps its answer for
 * [ttlMs] (at most [max] answers, the least recently used dropped first). A failed or empty answer
 * (null) isn't kept, so the next ask tries again. In-flight requests are tracked separately, so an
 * expired or evicted answer cannot cause a duplicate load. Callers share one request until it
 * finishes, or until the last caller leaves when [cancelWhenUnused] is enabled.
 */
class SharedRequests<K : Any, V : Any>(
    private val max: Int,
    private val ttlMs: Long,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures),
    private val cancelWhenUnused: Boolean = false,
) {
    private class Entry<V>(val at: Long, val value: V)
    private class Flight<V> {
        var waiters = 0
        lateinit var result: Deferred<V?>
    }

    private val lock = Any()
    private val entries = LinkedHashMap<K, Entry<V>>(16, 0.75f, true)
    private val flights = mutableMapOf<K, Flight<V>>()

    fun cached(key: K): V? = synchronized(lock) {
        val entry = entries[key] ?: return@synchronized null
        if (clock() - entry.at < ttlMs) entry.value else {
            entries.remove(key)
            null
        }
    }

    suspend fun get(key: K, load: suspend () -> V?): V? {
        val flight = synchronized(lock) {
            cached(key)?.let { return it }
            (flights[key] ?: startFlight(key, load)).also { it.waiters++ }
        }
        try {
            return flight.result.await()
        } finally {
            val cancel = synchronized(lock) {
                flight.waiters--
                (cancelWhenUnused && flight.waiters == 0 && flights[key] === flight).also {
                    if (it) flights.remove(key)
                }
            }
            if (cancel) flight.result.cancel()
        }
    }

    private fun startFlight(key: K, load: suspend () -> V?): Flight<V> {
        val flight = Flight<V>()
        flights[key] = flight
        flight.result = scope.async(start = CoroutineStart.LAZY) {
            val value = try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (value != null) synchronized(lock) {
                if (flights[key] === flight) {
                    entries[key] = Entry(clock(), value)
                    while (entries.size > max) entries.remove(entries.keys.first())
                }
            }
            value
        }
        flight.result.invokeOnCompletion {
            synchronized(lock) { if (flights[key] === flight) flights.remove(key) }
        }
        return flight
    }

    /** How many cached answers are held; for tests. */
    internal val size: Int get() = synchronized(lock) { entries.size }
}

/**
 * Leave most of the shared HTTP dispatcher's capacity available to visible artwork, but answer a
 * screenful of cards quickly: each waits for its lookup before it loads a poster.
 */
internal val posterEnrichmentSlots by lazy {
    Semaphore(if (app.harbor.android.perf.Perf.tier == app.harbor.android.perf.DeviceTier.LOW) 4 else 8)
}

/**
 * Card scores and award labels (IMDb, TMDB, Cinemeta, awards): their own queue, so a page of cards
 * asking for three or four scores each never holds up the lookups a poster waits on.
 */
internal val cardScoreSlots = Semaphore(4)
