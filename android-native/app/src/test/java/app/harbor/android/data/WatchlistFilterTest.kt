package app.harbor.android.data

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

/** The Watchlist tab as LibraryScreen worked it out before [WatchlistFilter]. */
internal object OldWatchlist {
    fun candidates(library: List<LibraryItem>, others: List<Meta>, marked: Set<String>): List<Meta> =
        (library.filter { !it.removed || it.temp }.map { it.toMeta() } + others).distinctBy { it.id }
            .filter { it.type in setOf("series", "anime") && (it.id in marked ||
                marked.any { watched -> watched.startsWith(it.id + ":") } ||
                library.firstOrNull { entry -> entry.id == it.id }?.state?.let { state -> !state.watched.isNullOrEmpty() } == true) }

    fun finished(library: List<LibraryItem>, others: List<Meta>, marked: Set<String>, load: (Meta) -> Meta?): Set<String> {
        val finished = mutableSetOf<String>()
        for (meta in candidates(library, others, marked)) {
            if (meta.id in marked) { finished += meta.id; continue }
            val remote = library.firstOrNull { it.id == meta.id }?.state?.watched
            val full = load(meta) ?: continue
            val videos = full.videos.orEmpty()
            val watched = marked + LibraryProgress.watched(remote, videos)
            if (LibraryProgress.seriesFinished(videos, watched)) finished += meta.id
        }
        return finished
    }

    fun rows(all: List<Meta>, library: List<LibraryItem>, saved: Set<String>?, watchedIds: Set<String>, marked: Set<String>, finished: Set<String>): List<Meta> =
        all.filter { meta ->
            (saved == null || SavedTitles.has(saved, meta)) &&
                if (meta.type == "movie") meta.id !in watchedIds && !LibraryProgress.movieFinished(library.firstOrNull { it.id == meta.id })
                else meta.id !in marked && meta.id !in finished
        }
}

class WatchlistFilterTest {
    private val ids = listOf("", "tt1", "tt10", "tt1:2", "kitsu", "kitsu:1", "kitsu:12", "kitsu:1:2", "tmdb:tv:5", "tmdb:5", "a:", "a::b", ":")
    private val types = listOf("series", "series", "anime", "movie", "other")
    private fun item(id: String, type: String = "series", removed: Boolean = false, temp: Boolean = false, watched: String? = null) =
        LibraryItem(id, type, removed = removed, temp = temp, state = LibraryState(watched = watched))
    private fun videos(id: String, count: Int) = (1..count).map { Video("$id:1:$it", season = 1, episode = it, released = "2020-01-0$it") }
    private fun field(id: String, length: Int, bits: Int): String {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(byteArrayOf(bits.toByte())) }
        return "$id:1:$length:$length:${Base64.getEncoder().encodeToString(out.toByteArray())}"
    }

    @Test fun startedMeansAnEpisodeIdUnderTheTitles() {
        val random = Random(1)
        repeat(500) {
            val marked = List(random.nextInt(6)) { ids.random(random) + listOf("", ":", ":1", ":1:1", "1").random(random) }.toSet()
            val prefixes = WatchlistFilter.prefixes(marked)
            ids.forEach { id -> assertEquals("$id in $marked", marked.any { it.startsWith("$id:") }, id in prefixes) }
        }
    }

    @Test fun sameRowsAsBefore() = runBlocking {
        val random = Random(7)
        var shown = 0; var hidden = 0; var skipped = 0
        repeat(3_000) { round ->
            val full = ids.associateWith { id -> if (random.nextInt(8) == 0) null else Meta(id, "series", videos = videos(id, random.nextInt(4))) }
            fun metas(max: Int) = List(random.nextInt(max)) { Meta(ids.random(random), types.random(random), name = "$it") }
            val library = List(random.nextInt(14)) {
                val id = ids.random(random)
                LibraryItem(id, types.random(random), name = "$it", removed = random.nextBoolean(), temp = random.nextBoolean(), state = if (random.nextInt(4) == 0) null else LibraryState(
                    watched = listOf(null, "", "junk", field(id, 1, 1), field(id, 2, 3), field(id, 3, random.nextInt(8))).random(random),
                    timeOffset = random.nextLong(11), duration = 10, flaggedWatched = random.nextInt(4) / 3, timesWatched = random.nextInt(4) / 3))
            }
            val myList = metas(5); val nuvio = metas(4); val trakt = metas(4)
            val marked = List(random.nextInt(8)) { ids.random(random) + listOf("", ":1:1", ":1:2", ":1:3", ":").random(random) }.toSet()
            val watchedIds = marked + List(random.nextInt(3)) { ids.random(random) }
            val saved = List(random.nextInt(8)) { ids.random(random) }.toSet()
            val others = myList + nuvio + trakt
            val withHistory = random.nextBoolean()

            val before = OldWatchlist.finished(library, others, marked) { full[it.id] }
            val asked = ConcurrentHashMap<String, WatchlistFilter.Started>()
            val after = WatchlistFilter.finished(library, others, marked, withHistory) { asked[it.meta.id] = it; full[it.meta.id] }

            val candidates = OldWatchlist.candidates(library, others, marked).filter { it.id !in marked }
            val listed = (library.filter { !it.removed }.map { it.id } + others.map { it.id }).toSet()
            val expected = if (withHistory) candidates else candidates.filter { it.id in listed }
            skipped += candidates.size - expected.size
            assertEquals(expected, WatchlistFilter.started(library, others, marked, withHistory).map { it.meta })
            assertEquals(expected.toSet(), asked.values.map { it.meta }.toSet())
            asked.values.forEach { show -> assertEquals(library.firstOrNull { it.id == show.meta.id }?.state?.watched, show.remote) }

            for (savedOnly in listOf(true, false)) for (nuvioMode in listOf(true, false)) {
                val all = (library.filter { !nuvioMode && SavedTitles.listed(it, savedOnly) }.map { it.toMeta() } + (if (nuvioMode) nuvio else myList) + trakt)
                    .distinctBy { CardIds.knownImdb(it) ?: it.id }
                val gate = saved.takeIf { !savedOnly }
                val old = OldWatchlist.rows(all, library, gate, watchedIds, marked, before)
                assertEquals("round $round", old, WatchlistFilter.unwatched(all, { it }, library, gate, watchedIds, marked, after))
                // And before the lookups are in.
                assertEquals(OldWatchlist.rows(all, library, gate, watchedIds, marked, emptySet()), WatchlistFilter.unwatched(all, { it }, library, gate, watchedIds, marked, emptySet()))
                shown += old.size; hidden += all.size - old.size
            }
        }
        assertTrue("$shown $hidden $skipped", shown > 1_000 && hidden > 1_000 && skipped > 100)
    }

    private val shows = (1..12).map { item("tt$it") }
    private val marked = (1..12).map { "tt$it:1:1" }.toSet()
    private fun meta(show: WatchlistFilter.Started) = Meta(show.meta.id, "series", videos = videos(show.meta.id, 1))

    @Test fun aFailingOrHungLookupOnlyCostsItsOwnTitle() = runBlocking {
        val finished = withTimeout(20_000) {
            WatchlistFilter.finished(shows, emptyList(), marked, false, timeoutMs = 1_000) { show ->
                when (show.meta.id) {
                    "tt1" -> awaitCancellation()
                    "tt2" -> throw java.io.IOException("down")
                    "tt3" -> null
                    else -> meta(show)
                }
            }
        }
        assertEquals((4..12).map { "tt$it" }.toSet(), finished)
    }

    @Test fun everyLookupHungStillEnds() = runBlocking {
        val finished = withTimeout(20_000) { WatchlistFilter.finished(shows, emptyList(), marked, false, timeoutMs = 50) { awaitCancellation() } }
        assertEquals(emptySet<String>(), finished)
    }

    @Test fun fourAtATime() = runBlocking {
        val now = AtomicInteger(); val most = AtomicInteger()
        WatchlistFilter.finished(shows, emptyList(), marked, false) { show ->
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            delay(30)
            now.decrementAndGet()
            meta(show)
        }
        assertEquals(4, most.get())
    }

    @Test fun leavingStopsTheLookups() = runBlocking {
        val asked = AtomicInteger(); val stopped = AtomicInteger(); val busy = CompletableDeferred<Unit>()
        var published = false
        val job = launch(Dispatchers.Default) {
            WatchlistFilter.finished(shows, emptyList(), marked, false) {
                if (asked.incrementAndGet() == 4) busy.complete(Unit)
                try { awaitCancellation() } finally { stopped.incrementAndGet() }
            }
            published = true
        }
        withTimeout(20_000) { busy.await(); job.cancelAndJoin() }
        assertTrue(job.isCancelled)
        assertFalse(published)
        assertEquals(4, asked.get())
        assertEquals(4, stopped.get())
    }

    @Test fun aCancelledLookupIsNotAnAnswer() {
        assertThrows(CancellationException::class.java) {
            runBlocking { WatchlistFilter.finished(shows, emptyList(), marked, false) { throw CancellationException("gone") } }
        }
    }
}
