package app.harbor.android.data

import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CwEpisodeListsTest {
    private val now = CwResurface.parseTime("2026-06-01T00:00:00.000Z")
    private fun show(id: String, count: Int = 6) =
        (1..count).map { Video("$id:1:$it", season = 1, episode = it, released = "2026-01-01T00:00:00.000Z") }

    private fun lists(timeout: Long = 8_000, slots: Int = 4, clock: () -> Long = { now }, load: suspend (String) -> List<Video>?) =
        CwEpisodeLists(timeout, { slots }, clock, load)

    /** cwEpisodeList and advanceFinished as they were: one show at a time. */
    private class Before(val now: Long, val timeout: Long, val load: suspend (String) -> List<Video>?) {
        val cwEpisodes = HashMap<String, Pair<Long, List<Video>>>()

        suspend fun cwEpisodeList(metaId: String): List<Video> {
            cwEpisodes[metaId]?.let { (at, list) ->
                val ttl = if (list.isEmpty()) CwResurface.NEGATIVE_TTL_MS else CwResurface.TTL_MS
                if (now - at < ttl) return list
            }
            val videos = try {
                withTimeoutOrNull(timeout) { load(metaId) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                null
            } ?: return cwEpisodes[metaId]?.second.orEmpty()
            val list: List<Video> = videos.filter { v: Video -> (v.season ?: 0) >= 1 && v.episode != null }
            cwEpisodes[metaId] = now to list
            return list
        }

        suspend fun advanceFinished(item: CwItem): CwItem? {
            if (item.upNext || ContinueWatching.kind(item) != "series") return item
            val season = item.season ?: return item
            val episode = item.episode ?: return item
            if (season < 1 || !item.meta.id.startsWith("tt")) return item
            val done = item.fraction?.toDouble() ?: if (item.durationMs > 0) item.positionMs.toDouble() / item.durationMs else 0.0
            if (done < LibraryProgress.FINISHED) return item
            if (item.updatedAt > 0 && now - item.updatedAt > CwResurface.RECENT_MS) return null
            val episodes = cwEpisodeList(item.meta.id)
            if (episodes.isEmpty()) return item
            return card(item, episodes, season, episode, now)
        }
    }

    /** Repository.advanceFinished's order of work, with nothing watched. */
    private suspend fun after(items: List<CwItem>, lists: CwEpisodeLists): List<CwItem> {
        val found = lists.all(items.filter { CwResurface.finishedEpisode(it) != null && !CwResurface.tooOld(it, now) }.map { it.meta.id })
        return items.mapNotNull { item ->
            val (season, episode) = CwResurface.finishedEpisode(item) ?: return@mapNotNull item
            if (CwResurface.tooOld(item, now)) return@mapNotNull null
            val episodes = found[item.meta.id].orEmpty().ifEmpty { return@mapNotNull item }
            card(item, episodes, season, episode, now)
        }
    }

    @Test fun sameCardsInTheSameOrderAsOneByOne() = runBlocking {
        val random = Random(7)
        repeat(300) { round ->
            val items = List(random.nextInt(0, 30)) {
                val id = (if (random.nextInt(8) == 0) "kitsu:" else "tt") + random.nextInt(15)
                CwItem(
                    Meta(id = id, type = listOf("series", "series", "series", "anime", "movie").random(random), name = id), "$id:1:1",
                    listOf(0L, 50L, 89L, 90L, 100L, 120L).random(random), listOf(0L, 100L, 100L, 100L).random(random),
                    listOf(null, 0, 1, 1, 1, 1).random(random), listOf(null, 1, 2, 6, 9).random(random),
                    listOf(0L, now, now - CwResurface.RECENT_MS, now - CwResurface.RECENT_MS - 1).random(random),
                    fraction = listOf(null, null, 0.5f, 0.95f).random(random), upNext = random.nextInt(8) == 0,
                )
            }
            fun loader(asked: MutableCollection<String>): suspend (String) -> List<Video>? = { id ->
                asked += id
                when ((id.hashCode() + round).mod(5)) {
                    0 -> null
                    1 -> error("offline")
                    2 -> emptyList()
                    // Specials and unnumbered videos don't count.
                    3 -> listOf(Video("$id:0:1", season = 0, episode = 1), Video("$id:x", season = 1)) + show(id, 2)
                    else -> show(id)
                }
            }
            val askedBefore = mutableListOf<String>()
            val askedAfter = Collections.synchronizedList(mutableListOf<String>())
            val before = Before(now, 8_000, loader(askedBefore))
            assertEquals(items.mapNotNull { before.advanceFinished(it) }, after(items, lists(load = loader(askedAfter))))
            assertEquals(askedBefore.toSet(), askedAfter.toSet())
            assertEquals("asked once each", askedAfter.toSet().size, askedAfter.size)
        }
    }

    @Test fun onlyAFewLookupsRunAtOnce() = runBlocking {
        for (slots in listOf(2, 4)) {
            val running = AtomicInteger()
            val most = AtomicInteger()
            val ids = List(200) { "tt$it" }
            val found = lists(slots = slots) { id ->
                most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                delay(1)
                running.decrementAndGet()
                show(id, 1)
            }.all(ids)
            assertEquals(ids, found.keys.toList())
            assertEquals(slots, most.get())
        }
    }

    @Test fun aHungShowHoldsUpNoOtherAndIsAskedOnce() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val found = lists(timeout = 300) { id -> asked += id; if (id == "tt0") awaitCancellation() else show(id) }
            .all(listOf("tt0", "tt1", "tt0", "tt2", "tt0"))
        assertEquals(emptyList<Video>(), found["tt0"])
        assertEquals(6, found["tt2"]?.size)
        assertEquals(1, asked.count { it == "tt0" })
    }

    @Test fun theBellAndTheRowShareALookup() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val lists = lists { calls.incrementAndGet(); gate.await(); show(it) }
        val bell = async(start = CoroutineStart.UNDISPATCHED) { lists.get("tt1") }
        val row = async(start = CoroutineStart.UNDISPATCHED) { lists.all(listOf("tt1")) }
        delay(50)
        // One of them leaving doesn't stop it for the other.
        bell.cancelAndJoin()
        gate.complete(Unit)
        assertEquals(6, row.await()["tt1"]?.size)
        assertEquals(1, calls.get())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun aNewRowStopsTheOldOnesLookups() = runBlocking {
        val started = AtomicInteger()
        val stopped = AtomicInteger()
        val ready = CompletableDeferred<Unit>()
        val lists = lists { id ->
            if (!id.startsWith("ttold")) show(id) else {
                if (started.incrementAndGet() == 4) ready.complete(Unit)
                try { awaitCancellation() } finally { stopped.incrementAndGet() }
            }
        }
        val rows = MutableStateFlow(List(20) { "ttold$it" })
        val result = async { rows.transformLatest { emit(lists.all(it)) }.first() }
        withTimeout(3_000) { ready.await() }
        rows.value = listOf("ttnew")
        assertEquals(setOf("ttnew"), withTimeout(3_000) { result.await() }.keys)
        withTimeout(3_000) { while (stopped.get() < 4) delay(5) }
        assertEquals(4, started.get())
    }

    @Test fun listsAreKeptAndAFailureGivesTheLastOne() = runBlocking {
        var clock = now
        var answer: List<Video>? = show("tt1")
        var calls = 0
        val lists = lists(clock = { clock }) { calls++; answer }
        assertEquals(6, lists.get("tt1").size)
        answer = null
        clock += CwResurface.TTL_MS - 1
        assertEquals(6, lists.get("tt1").size)
        assertEquals(1, calls)
        clock += 1
        assertEquals(6, lists.get("tt1").size)
        assertEquals(6, lists.get("tt1").size)
        assertEquals("a failure is tried again", 3, calls)
        answer = emptyList()
        assertEquals(0, lists.get("tt1").size)
        clock += CwResurface.NEGATIVE_TTL_MS - 1
        assertEquals(0, lists.get("tt1").size)
        assertEquals(4, calls)
        clock += 1
        lists.get("tt1")
        assertEquals(5, calls)
    }
}

private fun card(item: CwItem, episodes: List<Video>, season: Int, episode: Int, now: Long): CwItem? =
    (CwResurface.resolve(episodes, season, episode, { false }, now) as? CwResurface.Target.Episode)?.let {
        item.copy(videoId = it.video.id, season = it.video.season, episode = it.video.episode, upNext = true)
    }
