package app.harbor.android.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NextEpisodeEarlyTest {
    private val addons = listOf("chosen", "other", "hung").map { Addon("https://$it.example/manifest.json", Manifest(it)) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val video = "show:1:2"
    private val ref = Playback.sourceRef(source("chosen", "playing").stream, "chosen", "show:1:1")

    @After fun stop() = scope.cancel()

    private fun source(addon: String, hash: String, group: String = "Group", quality: String = "1080p", language: String = "English", binge: String? = null) =
        RankedStream(addons.firstOrNull { it.manifest.id == addon } ?: Addon("https://$addon.example/manifest.json", Manifest(addon)),
            Stream(infoHash = hash, name = quality, title = "Show.S01E02.$quality.WEB-DL.$language-$group.mkv", behaviorHints = binge?.let { StreamHints(bingeGroup = it) }))

    private fun settled(list: List<RankedStream>, to: Playback.SourceRef = ref, from: List<Addon> = addons, id: String = video, accepted: Boolean = true) =
        runBlocking { Playback.settledSource(list, to, from, "series", id, true, AppSettings()) { accepted } }

    /** What Next picked before, from everything. */
    private fun picked(list: List<RankedStream>, to: Playback.SourceRef = ref) = Playback.preferSource(list, to, true).first()

    @Test fun `what starts early is always what the whole list gives, in any order`() {
        val random = Random(11)
        var early = 0
        repeat(5_000) {
            fun any(addon: String, n: Int) = List(n) { i ->
                source(addon, "$addon$i", listOf("Group", "Else", "NTb").random(random), listOf("1080p", "2160p", "720p").random(random),
                    listOf("English", "Japanese", "").random(random), listOf(null, "b1", "b2").random(random))
            }
            val to = Playback.sourceRef(any("chosen", 1).first().stream, listOf("chosen", "other").random(random), "show:1:1")
            val own = any(to.addonId!!, random.nextInt(4))
            val sure = settled(own.shuffled(random), to) ?: return@repeat
            early++
            val rest = any(if (to.addonId == "chosen") "other" else "chosen", random.nextInt(4)) + any("hung", random.nextInt(4)) + any("plugin", random.nextInt(3))
            repeat(4) { assertSame(sure, picked((own + rest).shuffled(random), to)) }
        }
        assertTrue("$early", early > 500)
    }

    @Test fun `waits when the pick can still change`() {
        val match = source("chosen", "a")
        assertSame(match, settled(listOf(source("other", "x"), match)))
        assertNull("the core refuses it", settled(listOf(match), accepted = false))
        assertNull("own addon still out", settled(listOf(source("other", "x"))))
        assertNull("own addon has another release", settled(listOf(source("chosen", "a", "Else"))))
        assertNull("own addon has another quality", settled(listOf(source("chosen", "a", quality = "2160p"))))
        assertNull("two match equally", settled(listOf(match, source("chosen", "b"))))
        assertNull("nothing remembered", settled(listOf(match), ref.copy(addonId = null)))
        assertNull("two addons share the id", settled(listOf(match), from = addons + Addon("https://second.example/manifest.json", Manifest("chosen"))))
        assertNull("the addon is gone", settled(listOf(match), from = addons.drop(1)))
        assertNull("its number in the show is not known yet", settled(listOf(match), id = "tt987654:2:3"))
        assertNull(settled(emptyList()))
    }

    @Test fun `a source that failed a moment ago is not started`() {
        val match = source("chosen", "dead")
        app.harbor.android.player.DeadSources.mark(match.stream)
        try { assertNull(settled(listOf(match))) } finally { app.harbor.android.player.DeadSources.clear() }
    }

    private fun ready(item: RankedStream) = Ready(item.stream, "https://files.example/${item.stream.infoHash}", item.addon.manifest.id)

    /** Addons answering after (ms, list), the way ranked() hands the list so far over. */
    private fun search(vararg answers: Pair<Long, List<RankedStream>>): suspend (suspend (List<RankedStream>) -> Unit) -> List<RankedStream> = { partial ->
        val so = ArrayList<RankedStream>()
        var at = 0L
        for ((ms, list) in answers.sortedBy { it.first }) { delay(ms - at); at = ms; so += list; if (list.isNotEmpty()) partial(so.toList()) }
        so
    }

    @Test fun `a hung addon no longer holds the next episode back`() = runBlocking {
        val match = source("chosen", "a")
        val started = System.nanoTime()
        val got = Playback.startEarly(scope, search(50L to listOf(match), 30_000L to emptyList()), { settled(it) }, { ready(it) }, { error("waited") })
        assertEquals(ready(match), got)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
        withTimeout(2_000) { while (scope.coroutineContext[Job]!!.children.any { it.isActive }) delay(5) }
    }

    @Test fun `a source that does not open falls back to the whole list`() = runBlocking {
        val match = source("chosen", "a"); val other = source("other", "b")
        for (open in listOf<suspend (RankedStream) -> Ready?>({ null }, { error("refused") })) {
            var whole: List<RankedStream>? = null
            val got = Playback.startEarly(scope, search(10L to listOf(match), 120L to listOf(other)), { settled(it) }, open, { whole = it; ready(it.last()) })
            assertEquals(listOf(match, other), whole)
            assertEquals(ready(other), got)
        }
    }

    @Test fun `nothing settled gives the whole list, a failed search its error`() = runBlocking {
        val other = source("other", "b")
        assertEquals(ready(other), Playback.startEarly(scope, search(10L to listOf(other), 50L to emptyList()), { settled(it) }, { error("opened") }, { ready(it.single()) }))
        assertNull(Playback.startEarly(scope, search(), { settled(it) }, { error("opened") }, { null }))
        val failure = runCatching { Playback.startEarly(scope, { throw java.io.IOException("no network") }, { settled(it) }, { error("opened") }, { error("finished") }) }.exceptionOrNull()
        assertTrue("$failure", failure is java.io.IOException && failure.message == "no network")
        assertTrue(scope.coroutineContext[Job]!!.isActive)
    }

    @Test fun `leaving stops the search`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val next = launch(Dispatchers.Default) {
            Playback.startEarly(scope, { asked.complete(Unit); try { awaitCancellation() } finally { stopped.complete(Unit) } }, { settled(it) }, { ready(it) }, { null })
        }
        asked.await()
        next.cancelAndJoin()
        withTimeout(2_000) { stopped.await() }
    }

    @Test fun `a search that can not be stopped does not hold it back`() = runBlocking {
        val match = source("chosen", "a")
        val started = System.nanoTime()
        val got = async(Dispatchers.Default) {
            Playback.startEarly(scope, { partial -> partial(listOf(match)); Thread.sleep(1_500); listOf(match) }, { settled(it) }, { ready(it) }, { null })
        }.await()
        assertEquals(ready(match), got)
        assertFalse((System.nanoTime() - started) / 1_000_000 > 1_200)
    }
}
