package app.harbor.android.data

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.random.Random

/** The library read over HTTP from a small Stremio of its own. */
class LibraryCopyTest {
    private class Title(val id: String, var mtime: Long, var json: String)

    private val titles: MutableMap<String, MutableList<Title>> = Collections.synchronizedMap(HashMap())
    private val asked = CopyOnWriteArrayList<String>()
    private var clock = 1_700_000_000_000
    private lateinit var server: ServerSocket
    private val real = StremioApi.api

    /** Takes over the answer to a request for some titles: a body, or null for the usual one. */
    @Volatile private var partial: (List<String>) -> String? = { null }
    @Volatile private var cut = false
    @Volatile private var slowMs = 0L
    @Volatile private var fullOrder: (List<Title>) -> List<Title> = { it }

    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
        StremioApi.api = "http://127.0.0.1:${server.localPort}/api/"
    }

    @After fun stop() { StremioApi.api = real; server.close() }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line(): String? {
            val out = StringBuilder()
            while (true) { val c = input.read(); if (c < 0) return null; if (c == '\n'.code) return out.trimEnd('\r').toString(); out.append(c.toChar()) }
        }
        while (true) {
            val method = (line() ?: return).split(' ')[1].substringAfterLast('/')
            var length = 0
            while (true) { val l = line() ?: return; if (l.isEmpty()) break; if (l.startsWith("Content-Length:", true)) length = l.substringAfter(':').trim().toInt() }
            val body = Net.json.parseToJsonElement(String(input.readNBytes(length))).jsonObject
            val mine = titles[body.string("authKey")].orEmpty().toList()
            val some = method == "datastoreGet" && !body.getValue("all").jsonPrimitive.boolean
            val text = if (method == "datastoreMeta") result(mine.joinToString(",") { "[\"${it.id}\",${it.mtime}]" }) else {
                val ids = body.getValue("ids").jsonArray.map { it.jsonPrimitive.content }
                asked += if (some) "some $ids" else "all"
                // Asked for some, the answer comes in an order of its own.
                if (some) partial(ids) ?: result(mine.filter { it.id in ids }.asReversed().joinToString(",") { it.json })
                else result(fullOrder(mine).joinToString(",") { it.json })
            }
            val status = if (text.startsWith("HTTP")) text else "HTTP/1.1 200 OK"
            val bytes = if (text.startsWith("HTTP")) ByteArray(0) else text.toByteArray()
            if (some && slowMs > 0) Thread.sleep(slowMs)
            val out = socket.getOutputStream()
            out.write("$status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
            if (some && cut) { out.write(bytes, 0, bytes.size / 2); out.flush(); return }
            out.write(bytes)
            out.flush()
        }
    }

    private fun result(rows: String) = "{\"result\":[$rows]}"

    private fun title(id: String, at: Long = clock++, broken: Boolean = false) = Title(id, at, json(id, at, broken))
    private fun json(id: String, at: Long, broken: Boolean = false) =
        if (broken) "{\"_id\":\"$id\",\"name\":\"no type\"}"
        else "{\"_id\":\"$id\",\"type\":\"series\",\"name\":\"Title $id\",\"poster\":\"https://images.metahub.space/poster/medium/$id/img\",\"removed\":false,\"temp\":${at % 3 == 0L},\"_mtime\":\"$at\",\"state\":{\"timeOffset\":$at,\"duration\":3600000,\"video_id\":\"$id:1:2\",\"watched\":\"$id:1:2:5:eJz7DwAB\"}}"
    private fun Title.play() { mtime = clock++; json = json(id, mtime) }

    private fun library(count: Int, key: String = "a") = Collections.synchronizedList(MutableList(count) { title("tt${1_000_000 + it}") }).also { titles[key] = it }

    /** What the library was read with before: everything, each time. */
    private suspend fun full(key: String = "a") = StremioApi.library(key, strict = true)

    private suspend fun LibraryCopy.items(key: String = "a") = read(key, null).second!!

    private fun check(expected: List<String>, change: (MutableList<Title>) -> Unit) = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        copy.items()
        change(all)
        asked.clear()
        val got = copy.items()
        assertEquals(expected, asked.toList())
        assertEquals(full(), got)
        // What came out is a good copy itself.
        asked.clear()
        assertEquals(got, copy.items())
        assertTrue(asked.isEmpty())
    }

    @Test fun onePlayedInTenThousand() = runBlocking {
        val copy = LibraryCopy()
        val all = library(10_000)
        val before = copy.items()
        all[7_000].play()
        asked.clear()
        val after = copy.items()
        assertEquals(listOf("some [${all[7_000].id}]"), asked.toList())
        assertEquals(full(), after)
        // The rest are the same objects, so the copy costs no second library.
        after.indices.filter { it != 7_000 }.forEach { assertSame(before[it], after[it]) }
    }

    @Test fun takenAway() = check(emptyList()) { it.removeAt(40) }
    @Test fun added() = check(listOf("some [tt5]")) { it += title("tt5") }
    @Test fun addedInTheMiddle() = check(listOf("some [tt5]")) { it.add(30, title("tt5")) }
    @Test fun movedAround() = check(emptyList()) { it.shuffle(Random(3)) }
    @Test fun playedAndMovedToTheFront() = check(listOf("some [tt1000050]")) { val t = it.removeAt(50); t.play(); it.add(0, t) }
    @Test fun mostChanged() = check(listOf("all")) { all -> all.take(51).forEach { it.play() } }
    @Test fun halfChanged() = check(listOf("some ${(0 until 50).map { "tt${1_000_000 + it}" }}")) { all -> all.take(50).forEach { it.play() } }
    @Test fun emptied() = check(emptyList()) { it.clear() }
    @Test fun idTwiceInTheMark() = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        copy.items()
        all += Title(all[3].id, clock++, all[3].json)
        asked.clear()
        assertEquals(full(), copy.items())
        assertEquals(listOf("all", "all"), asked.toList())
    }

    @Test fun anUnreadableTitleStaysOutWithoutDownloadingAll() = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        all[10] = title(all[10].id, broken = true)
        assertEquals(99, copy.items().size)
        asked.clear()
        all[20].play()
        assertEquals(full(), copy.items())
        all[30] = title(all[30].id, broken = true)
        assertEquals(98, copy.items().size)
        all[10].play()
        assertEquals(full(), copy.items())
        assertEquals(listOf("some [${all[20].id}]", "some [${all[30].id}]", "some [${all[10].id}]"), asked.filter { it != "all" })
        assertEquals(2, asked.count { it == "all" })
    }

    @Test fun anotherAnswerThanAskedForDownloadsAll() = runBlocking {
        val answers = listOf<(List<String>) -> String?>(
            { result("") },
            { ids -> result(json(ids[0], 1)) },
            { ids -> result(ids.joinToString(",") { json(it, 1) } + "," + json("tt9", 1)) },
            { ids -> result((listOf(ids[0]) + ids.drop(1).map { ids[0] }).joinToString(",") { json(it, 1) }) },
            { ids -> result("null,null," + json(ids[0], 1)) },
            { "{\"result\":null}" },
            { "{\"error\":{\"message\":\"no\"}}" },
            { "not json {" },
            { "HTTP/1.1 503 Service Unavailable" },
        )
        for ((i, answer) in answers.withIndex()) {
            val copy = LibraryCopy()
            val all = library(100)
            copy.items()
            all[1].play(); all[2].play()
            partial = answer
            asked.clear()
            val got = copy.items()
            assertEquals("answer $i", listOf("some [${all[1].id}, ${all[2].id}]", "all"), asked.toList())
            assertEquals("answer $i", full(), got)
        }
    }

    @Test fun anOrderThatIsNotTheMarksDownloadsAll() = runBlocking {
        fullOrder = { all -> all.sortedByDescending { it.mtime } }
        val copy = LibraryCopy()
        val all = library(100)
        copy.items()
        repeat(3) {
            all[it + 4].play()
            asked.clear()
            val got = copy.items()
            assertEquals(listOf("all"), asked.toList())
            assertEquals(full(), got)
        }
    }

    @Test fun twoAccountsNeverMix() = runBlocking {
        val copy = LibraryCopy()
        library(50)
        titles["b"] = MutableList(60) { title("tt${1_000_000 + it}") }
        val a = copy.items("a")
        asked.clear()
        assertEquals(full("b"), copy.items("b"))
        assertEquals(a, copy.items("a"))
        assertEquals(listOf("all", "all", "all"), asked.toList())
        asked.clear()
        copy.clear()
        copy.items("a")
        assertEquals(listOf("all"), asked.toList())
    }

    @Test fun aDroppedConnectionFailsAndTheNextTryIsSmall() = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        copy.items()
        all[5].play()
        cut = true
        asked.clear()
        assertTrue(runCatching { copy.items() }.exceptionOrNull() is java.io.IOException)
        assertTrue("all" !in asked)
        cut = false
        asked.clear()
        assertEquals(full(), copy.items())
        assertEquals(1, asked.count { it.startsWith("some") })
    }

    @Test fun aSlowAnswerCanBeCancelled() = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        copy.items()
        all[5].play()
        slowMs = 400
        asked.clear()
        val read = async { copy.items() }
        while (asked.isEmpty()) delay(5)
        // Played again while the answer is on its way: the next read has it.
        all[6].play()
        read.cancelAndJoin()
        assertTrue(read.isCancelled && "all" !in asked)
        assertEquals(full(), copy.items())
    }

    /** Repository.loadLibrary's loop: a change made here during the read asks again, and stays out of the copy. */
    @Test fun aLocalEditDuringTheRead() = runBlocking {
        val copy = LibraryCopy()
        val all = library(100)
        var edits = 0
        var mark: JsonElement? = null
        var shown = emptyList<LibraryItem>()
        val leaving = HashSet<String>()
        suspend fun load(): Boolean {
            repeat(3) {
                val at = edits
                val (next, items) = copy.read("a", mark)
                if (at == edits) {
                    if (items != null) shown = items.map { if (it.id in leaving) it.copy(removed = true, temp = true) else it }
                    mark = next
                    return true
                }
            }
            return false
        }
        assertTrue(load())
        all[5].play()
        slowMs = 200
        asked.clear()
        val read = async { load() }
        while (asked.isEmpty()) delay(5)
        leaving += all[9].id
        edits++
        assertTrue(read.await())
        assertEquals(listOf("some [${all[5].id}]"), asked.toList())
        assertEquals(full().map { if (it.id in leaving) it.copy(removed = true, temp = true) else it }, shown)
        // Refused by Stremio: the next change brings the title back as it is there.
        leaving.clear()
        all[6].play()
        assertTrue(load())
        assertEquals(full(), shown)
        assertNull(copy.read("a", mark).second)
    }

    @Test fun manyRandomChanges() = runBlocking {
        for (seed in 0 until 15) {
            val random = Random(seed)
            val copy = LibraryCopy()
            val all = library(random.nextInt(0, 60))
            var next = 0
            repeat(20) {
                repeat(random.nextInt(0, 6)) {
                    val at = if (all.isEmpty()) 0 else random.nextInt(all.size)
                    when (random.nextInt(if (all.isEmpty()) 1 else 6)) {
                        0 -> all.add(at, title("kitsu:${next++}", broken = random.nextInt(5) == 0))
                        1 -> all.removeAt(at)
                        2 -> all.add(0, all.removeAt(at))
                        3 -> { val t = title(all[at].id, broken = true); all[at] = t }
                        else -> all[at].play()
                    }
                }
                assertEquals("seed $seed", full(), copy.items())
            }
        }
        assertTrue(asked.count { it.startsWith("some") } > 100)
    }

    @Test fun marksThatCannotBeFollowed() {
        fun mark(text: String) = Net.json.parseToJsonElement(text)
        val good = mark("[[\"a\",1],[\"b\",2],[\"c\",3]]")
        val item = { id: String -> LibraryItem(id = id, type = "movie") }
        val held = StremioLibrary(good, listOf(item("a"), item("c")))
        assertEquals(listOf("c"), held.changedIn(mark("[[\"c\",4],[\"a\",1],[\"b\",2]]")))
        for (bad in listOf("null", "{}", "[1]", "[[]]", "[[\"a\"]]", "[[\"a\",null]]", "[[\"a\",[1]]]", "[[\"a\",1],[\"a\",1]]")) {
            assertNull(bad, held.changedIn(mark(bad)))
            assertNull(bad, StremioLibrary(mark(bad), emptyList()).changedIn(good))
        }
        // Titles the mark doesn't have, twice, or in another order.
        for (ids in listOf("x", "aa", "ca", "abcd")) assertNull(ids, StremioLibrary(good, ids.map { item("$it") }).changedIn(good))
        assertNull(held.with(good, listOf("a"), listOf(JsonObject(mapOf("_id" to JsonPrimitive("b"))))))
    }
}
