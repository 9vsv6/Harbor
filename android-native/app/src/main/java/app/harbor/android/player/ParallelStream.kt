package app.harbor.android.player

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Where a [ParallelStream] keeps its pieces: numbered places of [pieceBytes] each. */
internal interface PieceStore : Closeable {
    val places: Int
    val pieceBytes: Int
    fun write(place: Int, at: Int, from: ByteArray, count: Int)
    fun read(place: Int, at: Int, into: ByteArray, offset: Int, count: Int)
}

/** Pieces in memory from [allocate], given back through [free] once nobody is copying. */
internal class MemoryPieces(
    override val places: Int,
    override val pieceBytes: Int,
    private val allocate: (Int) -> ByteBuffer = ByteBuffer::allocate,
    private val free: (ByteBuffer) -> Unit = {},
) : PieceStore {
    private val held = arrayOfNulls<ByteBuffer>(places)
    private val use = java.util.concurrent.locks.ReentrantReadWriteLock()
    private var closed = false

    override fun write(place: Int, at: Int, from: ByteArray, count: Int) = use.read {
        if (closed) throw IOException("closed")
        val piece = synchronized(held) { held[place] ?: allocate(pieceBytes).also { held[place] = it } }.duplicate()
        piece.position(at)
        piece.put(from, 0, count)
        Unit
    }
    override fun read(place: Int, at: Int, into: ByteArray, offset: Int, count: Int) = use.read {
        val piece = synchronized(held) { held[place] }?.duplicate() ?: throw IOException("piece is gone")
        piece.position(at)
        piece.get(into, offset, count)
        Unit
    }
    override fun close() = use.write {
        closed = true
        held.forEach { if (it != null) free(it) }
        held.fill(null)
    }
}

/**
 * Pieces in one file. Its name is removed as soon as it's open, so Android frees the space when
 * the player closes, and also when the app is killed or crashes: nothing is ever left behind.
 */
internal class DiskPieces(file: File, override val places: Int, override val pieceBytes: Int) : PieceStore {
    private val data = RandomAccessFile(file, "rw")
    private val channel = data.channel
    init { file.delete() }

    override fun write(place: Int, at: Int, from: ByteArray, count: Int) {
        val bytes = ByteBuffer.wrap(from, 0, count)
        var position = place.toLong() * pieceBytes + at
        while (bytes.hasRemaining()) position += channel.write(bytes, position)
    }
    override fun read(place: Int, at: Int, into: ByteArray, offset: Int, count: Int) {
        val bytes = ByteBuffer.wrap(into, offset, count)
        var position = place.toLong() * pieceBytes + at
        while (bytes.hasRemaining()) {
            val n = channel.read(bytes, position)
            if (n < 0) throw IOException("piece is gone")
            position += n
        }
    }
    override fun close() = data.close()
}

/**
 * One video file fetched in pieces over several connections, ahead of where the player reads.
 * A debrid server often limits each connection, so a 4K remux that stalls over one can play over a few.
 *
 * The first request finds out whether the server can do it ([prepare]); a small file, a playlist or a
 * server without ranges is left to the player.
 *
 * Servers also count requests, so a connection asks for a run of pieces at once: short runs right after
 * a jump, when every connection should help with what's needed now, longer ones after that. When the
 * server refuses, no connection asks again until a wait, longer each time, is over.
 */
internal class ParallelStream(
    client: OkHttpClient,
    val url: String,
    private val headers: Map<String, String>,
    private val connections: Int,
    private val store: PieceStore,
    private val smallest: Long = 64L * 1024 * 1024,
    /** Hears what happens to the connections; never an address. */
    private val report: (String) -> Unit = {},
) : Closeable {
    // HTTP/2 would put every request on one connection, which is what this is here to avoid.
    private val client = client.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private class Piece(val index: Long, val place: Int) {
        var filled = 0
        var busy = false
        var gone = false
        var call: Call? = null
    }

    inner class Reader internal constructor(internal var position: Long) : Closeable {
        /** Waits for the next bytes; -1 at the end of the file. */
        fun read(into: ByteArray): Int = readAt(this, into)
        override fun close() = synchronized(lock) { readers.remove(this); front = front(); lock.notifyAll() }
    }

    private enum class State { New, Ready, Refused }

    private val preparing = Any()
    @Volatile private var state = State.New
    // Everything below is guarded by [lock].
    private val lock = Object()
    private val pieces = HashMap<Long, Piece>()
    private val freePlaces = ArrayDeque((0 until store.places).toList())
    private val readers = ArrayList<Reader>()
    private var front = 0L
    private var closed = false
    private var broken = false
    private var allowed = connections
    private var allowedSince = 0L
    /** Refusals and errors in a row, and until when nothing is asked because of them. */
    private var failures = 0
    private var quietUntil = 0L
    /** Runs asked for since the last jump. */
    private var runs = 0
    private var resolved: HttpUrl? = null
    private val original = url.toHttpUrlOrNull()

    /**
     * Bytes a second the video takes to play. More connections than one open only when one isn't
     * bringing twice that; until it's known, all of them may.
     */
    @Volatile var needed = 0L
    /** What one connection brings, in bytes a second; 0 until measured. */
    private var each = 0L

    var size = -1L; private set
    var type: String? = null; private set

    private val pieceBytes = store.pieceBytes.toLong()
    /** A quarter stays for what was just watched, so a short jump back is instant. */
    private val ahead = (store.places * 3 / 4).coerceAtLeast(1)
    private val longestRun = (ahead / (connections + 1)).coerceIn(1, 16)

    private fun now() = System.nanoTime() / 1_000_000

    /** Whether this file can be served in pieces; asks the server once, keeping what it sends. */
    fun prepare(at: Long): Boolean {
        synchronized(preparing) {
            if (state == State.New) state = runCatching { ask(at) }.getOrDefault(State.Refused)
        }
        return state == State.Ready && synchronized(lock) { !broken && !closed }
    }

    private fun ask(at: Long): State {
        val index = at / pieceBytes
        val response = client.newCall(request(original ?: return State.Refused, index * pieceBytes, (index + 1) * pieceBytes - 1)).execute()
        val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
        val kind = response.header("Content-Type")?.lowercase().orEmpty()
        if (response.code != 206 || total < smallest || "mpegurl" in kind || "dash+xml" in kind || index * pieceBytes >= total) {
            response.close()
            return State.Refused
        }
        val piece = synchronized(lock) {
            if (closed) { response.close(); return State.Refused }
            size = total
            type = response.header("Content-Type")
            resolved = response.request.url
            front = index
            Piece(index, freePlaces.removeFirst()).also { it.busy = true; pieces[index] = it }
        }
        // What it's already sending is the first piece; the other workers start beside it.
        repeat(connections) { n ->
            Thread({ if (n == 0) finish(listOf(piece)) { response.use { fill(listOf(piece), it) } }; work(n) }, "harbor-stream-$n").apply { isDaemon = true }.start()
        }
        return State.Ready
    }

    private fun request(to: HttpUrl, from: Long, until: Long) = Request.Builder().url(to).apply {
        // As a redirect would: your sign-in for one server isn't sent to another.
        val sameHost = to.host == original?.host
        for ((name, value) in headers) if (sameHost || !name.equals("Authorization", true)) header(name, value)
        header("Range", "bytes=$from-$until")
        header("Accept-Encoding", "identity")
    }.build()

    fun reader(at: Long): Reader = synchronized(lock) {
        Reader(at).also {
            readers.add(it)
            front = front()
            report("reader at ${at / pieceBytes}, readers ${readers.size}, busy ${pieces.values.filter { p -> p.busy }.map { p -> p.index }}")
            // A jump: connections busy with pieces nobody needs now are freed for the new place. What they got stays.
            if (pieces[front]?.let { p -> p.filled == length(p.index) } != true) runs = 0
            pieces.values.filter { p -> p.busy && p.call != null }.groupBy { p -> p.call!! }
                .forEach { (call, run) -> if (run.none { p -> wanted(p.index) }) call.cancel() }
            lock.notifyAll()
        }
    }

    /** The newest reader leads: a seek opens a new one. */
    private fun front(): Long = readers.lastOrNull()?.let { it.position / pieceBytes } ?: front
    private fun wanted(index: Long) = index in front..(front + ahead) || readers.any { it.position / pieceBytes == index }
    private fun length(index: Long) = minOf(pieceBytes, size - index * pieceBytes).toInt()

    /** How far into the file the pieces from where the player reads reach without a gap; -1 before it starts. */
    fun loadedUntil(): Long = synchronized(lock) {
        if (size <= 0) return -1
        var index = front
        while (index * pieceBytes < size) {
            val piece = pieces[index] ?: break
            if (piece.filled < length(index)) return index * pieceBytes + piece.filled
            index++
        }
        minOf(index * pieceBytes, size)
    }

    private fun readAt(reader: Reader, into: ByteArray): Int {
        while (true) {
            var count = 0
            var offset = 0
            val piece = synchronized(lock) {
                var found: Piece?
                while (true) {
                    if (closed || broken) throw IOException("stream closed")
                    if (reader.position >= size) return -1
                    val index = reader.position / pieceBytes
                    offset = (reader.position % pieceBytes).toInt()
                    found = pieces[index]
                    if (found != null && found.filled > offset) break
                    lock.wait(1_000)
                }
                count = minOf(into.size, found!!.filled - offset)
                found
            }
            store.read(piece.place, offset, into, 0, count)
            synchronized(lock) {
                // Its place may have been given away while it was read.
                if (!piece.gone) {
                    val before = reader.position / pieceBytes
                    reader.position += count
                    if (reader.position / pieceBytes != before) { front = front(); lock.notifyAll() }
                    return count
                }
            }
        }
    }

    // ---- Fetching ----

    private fun work(number: Int) {
        while (true) {
            val run = synchronized(lock) {
                var next: Piece? = null
                while (!closed && !broken) {
                    if (allowed < connections && now() - allowedSince > 60_000) { allowed++; allowedSince = now() }
                    next = if (number < minOf(allowed, useful()) && now() >= quietUntil) next() else null
                    if (next != null) break
                    lock.wait(500)
                }
                run(next ?: return)
            }
            finish(run) { fetch(run) }
        }
    }

    /** How many connections this video can use. Holds [lock]. */
    private fun useful(): Int = when {
        needed <= 0 -> connections
        each <= 0 -> if (needed > HEAVY) connections else 1
        else -> ((2 * needed + each - 1) / each).coerceIn(1, connections.toLong()).toInt()
    }

    /** The next piece to fetch, nearest to a waiting player first; null when there's nothing to do. Holds [lock]. */
    private fun next(): Piece? {
        for (reader in readers.asReversed()) available(reader.position / pieceBytes)?.let { return it }
        for (index in front..(front + ahead - 1)) {
            if (index * pieceBytes >= size) return null
            // Nearly everything is loaded: wait for room for a whole run rather than ask for piece after piece.
            if (index > front + ahead / 2 && front + ahead - index < longestRun && (size - 1) / pieceBytes >= front + ahead) return null
            available(index)?.let { return it }
        }
        return null
    }

    /** [first] and the empty pieces right after it that one request can bring along. Holds [lock]. */
    private fun run(first: Piece): List<Piece> {
        val most = minOf(longestRun, 1 shl (runs++ / connections).coerceAtMost(4))
        val run = arrayListOf(first.also { it.busy = true })
        while (run.size < most) {
            val index = run.last().index + 1
            if (index !in front..(front + ahead - 1)) break
            run += (available(index)?.takeIf { it.filled == 0 } ?: break).also { it.busy = true }
        }
        return run
    }

    private fun available(index: Long): Piece? {
        if (index * pieceBytes >= size) return null
        pieces[index]?.let { return it.takeIf { !it.busy && it.filled < length(index) } }
        val place = freePlaces.removeFirstOrNull() ?: makeRoom() ?: return null
        return Piece(index, place).also { pieces[index] = it }
    }

    /** The place of the piece furthest from being needed. */
    private fun makeRoom(): Int? {
        val drop = pieces.values.filter { !it.busy && !wanted(it.index) }.maxByOrNull { kotlin.math.abs(it.index - front) } ?: return null
        drop.gone = true
        pieces.remove(drop.index)
        return drop.place
    }

    private class Busy(val waitMs: Long) : IOException("too many connections")
    private class NoRoom(cause: IOException) : IOException(cause)

    private fun finish(run: List<Piece>, fetch: () -> Unit) {
        val asked = now()
        val failure = runCatching(fetch).exceptionOrNull()
        synchronized(lock) {
            val cancelled = run.any { it.call?.isCanceled() == true }
            val stopped = run.firstOrNull { it.filled < length(it.index) }
            run.forEach { it.busy = false; it.call = null }
            when {
                failure == null || cancelled || closed -> {}
                failure is NoRoom -> {
                    // The storage filled up: go on with the places there are, unless that's too few to play from.
                    for (piece in run) if (piece === stopped || piece.filled == 0) { pieces.remove(piece.index); piece.gone = true }
                    if (pieces.size < 4) broken = true
                }
                else -> {
                    // Connections asked before the wait began fail with it: they count once.
                    if (asked >= quietUntil) {
                        failures++
                        quietUntil = now() + maxOf((failure as? Busy)?.waitMs ?: 0, minOf(15_000L, 500L shl (failures - 1).coerceAtMost(5)))
                        if ((failure is Busy || failures >= 3) && allowed > 1) { allowed--; allowedSince = now() }
                        report("${if (failure is Busy) "refused" else "failed"} ${failures}x, waiting ${quietUntil - now()} ms, connections $allowed")
                        // After about a minute of this with the player out of data, it opens the file itself.
                        if (failures >= 8 && readers.any { reader -> run.any { it.index == reader.position / pieceBytes } }) broken = true
                    }
                }
            }
            lock.notifyAll()
        }
    }

    private fun fetch(run: List<Piece>) {
        val from = run.first().let { it.index * pieceBytes + it.filled }
        val until = run.last().let { it.index * pieceBytes + length(it.index) - 1 }
        val known = synchronized(lock) { resolved } ?: original!!
        val first = open(run, known, from, until)
        // A debrid link runs out after a while: the source's own address gives a new one.
        val response = if (first.code in EXPIRED && known != original) {
            first.close()
            open(run, original!!, from, until)
        } else first
        response.use {
            // A fresh address refused too: some servers say "too many connections" that way.
            if (it.code == 429 || it.code == 503 || it.code == 509 || it.code in EXPIRED) {
                throw Busy((it.header("Retry-After")?.toLongOrNull() ?: 1L).coerceIn(1, 60) * 1000)
            }
            val range = it.header("Content-Range").orEmpty()
            if (it.code != 206 || !range.startsWith("bytes $from-") || range.substringAfterLast('/').toLongOrNull()?.let { total -> total != size } == true) {
                throw IOException("unexpected answer ${it.code}")
            }
            synchronized(lock) { resolved = it.request.url }
            fill(run, it)
        }
    }

    private fun open(run: List<Piece>, to: HttpUrl, from: Long, until: Long): Response {
        val call = client.newCall(request(to, from, until))
        synchronized(lock) { if (closed) throw IOException("closed"); run.forEach { it.call = call } }
        val asked = now()
        return call.execute().also { report("pieces ${run.first().index}-${run.last().index}: ${it.code} after ${now() - asked} ms") }
    }

    private fun fill(run: List<Piece>, response: Response) {
        val buffer = ByteArray(64 * 1024)
        val input = response.body.byteStream()
        var since = now()
        var got = 0L
        for (piece in run) while (piece.filled < length(piece.index)) {
            val length = length(piece.index)
            val n = input.read(buffer, 0, minOf(buffer.size, length - piece.filled))
            if (n < 0) throw IOException("ended early")
            try { store.write(piece.place, piece.filled, buffer, n) } catch (e: IOException) { throw NoRoom(e) }
            synchronized(lock) {
                if (closed) return
                piece.filled += n
                failures = 0
                got += n
                val took = now() - since
                if (took >= 1_000) {
                    val rate = got * 1000 / took
                    each = if (each == 0L) rate else (each + rate) / 2
                    since += took
                    got = 0
                }
                lock.notifyAll()
            }
        }
    }

    override fun close() {
        val calls = synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
            pieces.values.mapNotNull { it.call }
        }
        calls.forEach { it.cancel() }
        runCatching { store.close() }
    }

    private companion object {
        /** 20 Mbit/s: a video this heavy starts on every connection, before one has been measured. */
        const val HEAVY = 2_500_000L
        val EXPIRED = setOf(401, 403, 404, 410)
    }
}
