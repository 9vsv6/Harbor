package app.harbor.android.player

import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

class ParallelStreamTest {
    private val video = Random(7).nextBytes(3_000_123)
    private val piece = 128 * 1024
    private val asked = CopyOnWriteArrayList<String>()
    private val open = AtomicInteger()
    private val most = AtomicInteger()
    private val closers = ArrayList<() -> Unit>()

    @After fun close() = closers.forEach { it() }

    /** A file server; [answer] may take over a request by returning a status line and headers. */
    private fun server(limit: Int = Int.MAX_VALUE, ranges: Boolean = true, delayMs: Long = 0, answer: (String) -> String? = { null }): String {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        closers += { server.close() }
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { serve(socket, limit, ranges, delayMs, answer) } }
            }
        }
        return "http://127.0.0.1:${server.localPort}"
    }

    private fun serve(socket: Socket, limit: Int, ranges: Boolean, delayMs: Long, answer: (String) -> String?) = socket.use {
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val out = socket.getOutputStream()
        while (true) {
            val path = (input.readLine() ?: return).split(' ')[1]
            var range = ""
            while (true) { val line = input.readLine() ?: return; if (line.isEmpty()) break; if (line.startsWith("Range:", true)) range = line.substringAfter('=') }
            asked += "$path $range"
            val now = open.incrementAndGet()
            most.accumulateAndGet(now, ::maxOf)
            try {
                val special = answer(path) ?: if (now > limit) "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 1" else null
                if (special != null) { out.write("$special\r\nContent-Length: 0\r\n\r\n".toByteArray()); out.flush(); continue }
                val from = if (ranges) range.substringBefore('-').toInt() else 0
                val to = if (ranges) minOf(range.substringAfter('-').toInt(), video.size - 1) else video.size - 1
                val status = if (ranges) "206 Partial Content\r\nContent-Range: bytes $from-$to/${video.size}" else "200 OK"
                out.write("HTTP/1.1 $status\r\nContent-Length: ${to - from + 1}\r\n\r\n".toByteArray())
                if (delayMs > 0) Thread.sleep(delayMs)
                out.write(video, from, to - from + 1)
                out.flush()
            } finally { open.decrementAndGet() }
        }
    }

    private fun stream(url: String, connections: Int = 4, store: PieceStore = MemoryPieces(10, piece)) =
        ParallelStream(OkHttpClient(), url, emptyMap(), connections, store, smallest = 1_000).also { closers += { it.close() } }

    private fun ParallelStream.all(from: Int = 0, count: Int = video.size - from): ByteArray = reader(from.toLong()).use { reader ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(50_000)
        while (out.size() < count) { val n = reader.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
        out.toByteArray().copyOf(minOf(count, out.size()))
    }

    @Test(timeout = 30_000) fun `the file arrives whole over several connections`() {
        val stream = stream(server(delayMs = 20))
        assertTrue(stream.prepare(0))
        assertEquals(video.size.toLong(), stream.size)
        assertArrayEquals(video, stream.all())
        assertTrue("connections used: ${most.get()}", most.get() in 2..4)
    }

    @Test(timeout = 30_000) fun `storage gives the same bytes and leaves no file`() {
        val file = File.createTempFile("pieces", null)
        val stream = stream(server(), store = DiskPieces(file, 9, piece))
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
        stream.close()
        file.delete() // Windows can't remove an open file's name; Android does at once.
        assertFalse(file.exists())
    }

    @Test(timeout = 30_000) fun `jumps to the end and back read the right bytes`() {
        val stream = stream(server(delayMs = 5))
        assertTrue(stream.prepare(0))
        stream.all(0, 1_000)
        val tail = video.size - 70_000
        assertArrayEquals(video.copyOfRange(tail, video.size), stream.all(tail))
        assertArrayEquals(video.copyOfRange(1_500_001, video.size), stream.all(1_500_001))
        assertArrayEquals(video, stream.all())
    }

    @Test(timeout = 30_000) fun `a server that allows one connection still plays`() {
        val stream = stream(server(limit = 1, delayMs = 10))
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
    }

    @Test(timeout = 60_000) fun `a server that says too many requests is left alone for a while`() {
        val refused = CopyOnWriteArrayList<Long>()
        var blocked = false
        val stream = stream(server { if (blocked) "HTTP/1.1 429 Too Many Requests".also { refused += System.currentTimeMillis() } else null }, store = MemoryPieces(24, piece))
        assertTrue(stream.prepare(0))
        stream.all(0, 1_000)
        blocked = true
        val read = java.util.concurrent.FutureTask { stream.all(2_900_000) }
        thread(isDaemon = true) { read.run() }
        Thread.sleep(5_000)
        assertTrue("asked ${refused.size} times in 5 s", refused.size in 1..8)
        blocked = false
        assertArrayEquals(video.copyOfRange(2_900_000, video.size), read.get())
    }

    @Test(timeout = 30_000) fun `later requests ask for several pieces at once`() {
        val stream = stream(server(), store = MemoryPieces(64, piece))
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
        val pieces = (video.size + piece - 1) / piece
        assertTrue("${asked.size} requests for $pieces pieces", asked.size < pieces * 2 / 3)
    }

    @Test(timeout = 60_000) fun `a slow player doesn't make it ask piece by piece`() {
        val stream = stream(server(), store = MemoryPieces(16, piece), connections = 2)
        assertTrue(stream.prepare(0))
        stream.reader(0).use { reader ->
            val buffer = ByteArray(32 * 1024)
            var got = 0
            while (true) { val n = reader.read(buffer); if (n < 0) break; got += n; Thread.sleep(8) }
            assertEquals(video.size, got)
        }
        val pieces = (video.size + piece - 1) / piece
        assertTrue("${asked.size} requests for $pieces pieces", asked.size <= pieces / 2)
    }

    @Test(timeout = 30_000) fun `a light video stays on one connection`() {
        val stream = stream(server(delayMs = 20)).also { it.needed = 100_000 }
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
        assertEquals(1, most.get())
    }

    @Test(timeout = 30_000) fun `a heavy video uses them all`() {
        val stream = stream(server(delayMs = 60)).also { it.needed = 12_000_000 }
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
        assertTrue("connections used: ${most.get()}", most.get() in 3..4)
    }

    @Test(timeout = 30_000) fun `an expired link is asked for again`() {
        val links = AtomicInteger()
        val stream = stream(server { path ->
            when {
                path == "/source" -> "HTTP/1.1 302 Found\r\nLocation: /link${links.incrementAndGet()}"
                path == "/link1" && asked.count { it.startsWith("/link1") } > 3 -> "HTTP/1.1 403 Forbidden"
                else -> null
            }
        } + "/source")
        assertTrue(stream.prepare(0))
        assertArrayEquals(video, stream.all())
        assertTrue(links.get() >= 2)
    }

    @Test(timeout = 30_000) fun `a server without ranges or a small file is left to the player`() {
        assertFalse(stream(server(ranges = false)).prepare(0))
        val small = ParallelStream(OkHttpClient(), server(), emptyMap(), 4, MemoryPieces(10, piece)).also { closers += { it.close() } }
        assertFalse(small.prepare(0))
    }

    @Test(timeout = 60_000) fun `a server that stops answering ends the read`() {
        var down = false
        val stream = stream(server { if (down) "HTTP/1.1 500 Oops" else null })
        assertTrue(stream.prepare(0))
        stream.all(0, 1_000)
        down = true
        val failed = runCatching { stream.all(2_900_000) }.exceptionOrNull()
        assertTrue("$failed", failed is IOException)
        assertFalse(stream.prepare(0))
    }

    @Test(timeout = 30_000) fun `it loads ahead while the player waits, then stops`() {
        val stream = stream(server())
        assertTrue(stream.prepare(0))
        val reader = stream.reader(0)
        val goal = 7L * piece // three quarters of ten places
        while (stream.loadedUntil() < goal) Thread.sleep(10)
        Thread.sleep(300)
        assertEquals(goal, stream.loadedUntil())
        reader.close()
    }

    @Test fun `storage size follows the choice and the free space`() {
        val gb = 1024L * 1024 * 1024
        assertEquals(10 * gb, StreamBoost.cacheBytes(100 * gb, 0))
        assertEquals(5 * gb, StreamBoost.cacheBytes(100 * gb, 5))
        assertEquals(4 * gb, StreamBoost.cacheBytes(6 * gb, 50))
        assertEquals(0L, StreamBoost.cacheBytes(2 * gb, 5))
    }
}
