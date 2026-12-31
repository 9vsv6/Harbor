// Reads the backups Mihon (and Tachiyomi before it) makes: gzipped protobuf, see Mihon's data/backup/models.
package app.harbor.android.data.manga

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

data class MihonChapter(
    val url: String,
    val name: String,
    val read: Boolean,
    val bookmark: Boolean,
    /** Counted from 0. */
    val lastPage: Int,
    /** Below 0 when Mihon couldn't tell. */
    val number: Float,
    /** Where the source lists it: 0 is the top, usually the newest. */
    val sourceOrder: Long,
)

data class MihonManga(
    val source: Long,
    val url: String,
    val title: String,
    val cover: String?,
    val addedAt: Long,
    /** In Mihon's library; a title that was only read is in the backup too. */
    val inLibrary: Boolean,
    /** By [MihonCategory.order]. */
    val categories: List<Long>,
    val chapters: List<MihonChapter>,
    /** When each chapter was last read, by its address. */
    val history: Map<String, Long>,
    val aniListId: Int?,
    val malId: Int?,
)

data class MihonCategory(val name: String, val order: Long)

data class MihonBackup(val manga: List<MihonManga>, val categories: List<MihonCategory>, val sourceNames: Map<Long, String>)

class MihonBackupException(val reason: Reason, cause: Throwable? = null) : IOException(reason.name, cause) {
    enum class Reason { NotABackup, TooOld, Damaged }
}

object MihonBackupReader {
    private const val MANGA = 1
    private const val CATEGORY = 2
    private const val SOURCE = 101
    private val PARTS = setOf(MANGA, CATEGORY) + (100..120)
    private const val MAX_ENTRY = 64 * 1024 * 1024
    private const val MAL = 1L
    private const val ANILIST = 2L

    fun read(input: InputStream): MihonBackup {
        val raw = BufferedInputStream(input)
        raw.mark(2)
        val first = raw.read()
        val second = raw.read()
        raw.reset()
        if (first == '{'.code) throw MihonBackupException(MihonBackupException.Reason.TooOld)
        val gzipped = first == 0x1f && second == 0x8b
        var parts = 0
        var recognised = false
        try {
            val stream = if (gzipped) BufferedInputStream(GZIPInputStream(raw)) else raw
            val manga = mutableListOf<MihonManga>()
            val categories = mutableListOf<MihonCategory>()
            val sources = mutableMapOf<Long, String>()
            // One entry at a time: a big library is far larger than what is kept of it.
            while (true) {
                val tag = stream.varint() ?: break
                val field = (tag ushr 3).toInt()
                // Every part of a backup is a nested message with a known number; anything else is another kind of file.
                if (parts == 0 && ((tag and 7) != 2L || field !in PARTS)) throw MihonBackupException(MihonBackupException.Reason.NotABackup)
                recognised = true
                when ((tag and 7).toInt()) {
                    0 -> stream.varint() ?: throw EOFException()
                    1 -> stream.take(8)
                    5 -> stream.take(4)
                    2 -> {
                        val size = stream.varint() ?: throw EOFException()
                        if (size !in 0..MAX_ENTRY) throw IOException("Entry of $size bytes")
                        val entry = ProtoMessage(stream.take(size.toInt()))
                        when (field) {
                            MANGA -> manga += manga(entry)
                            CATEGORY -> categories += MihonCategory(entry.text(1).orEmpty(), entry.long(2) ?: 0)
                            SOURCE -> entry.long(2)?.let { sources[it] = entry.text(1).orEmpty() }
                        }
                    }
                    else -> throw IOException("Wire type ${tag and 7}")
                }
                parts++
            }
            if (parts == 0) throw MihonBackupException(MihonBackupException.Reason.NotABackup)
            return MihonBackup(manga, categories.filter { it.name.isNotBlank() }.sortedBy { it.order }, sources)
        } catch (known: MihonBackupException) {
            throw known
        } catch (failure: Exception) {
            throw MihonBackupException(if (recognised) MihonBackupException.Reason.Damaged else MihonBackupException.Reason.NotABackup, failure)
        }
    }

    private fun manga(m: ProtoMessage): MihonManga {
        val url = m.text(2) ?: throw IOException("Manga without an address")
        val trackers = m.messages(18).mapNotNull { t ->
            val id = t.long(100)?.takeIf { it > 0 } ?: t.long(3) ?: 0
            if (id in 1..Int.MAX_VALUE) t.long(1) to id.toInt() else null
        }.toMap()
        return MihonManga(
            source = m.long(1) ?: 0,
            url = url,
            title = m.text(3)?.takeIf { it.isNotBlank() } ?: url,
            cover = m.text(9)?.takeIf { it.isNotBlank() },
            addedAt = m.long(13) ?: 0,
            inLibrary = m.long(100) != 0L, // left out when true
            categories = m.longs(17),
            chapters = m.messages(16).mapNotNull { c ->
                MihonChapter(
                    url = c.text(1) ?: return@mapNotNull null,
                    name = c.text(2).orEmpty(),
                    read = c.long(4) == 1L,
                    bookmark = c.long(5) == 1L,
                    lastPage = (c.long(6) ?: 0).coerceIn(0, 100_000).toInt(),
                    number = c.float(9) ?: 0f,
                    sourceOrder = c.long(10) ?: 0,
                )
            },
            history = m.messages(104).mapNotNull { h -> (h.text(1) ?: return@mapNotNull null) to (h.long(2) ?: 0) }.filter { it.second > 0 }.toMap(),
            aniListId = trackers[ANILIST],
            malId = trackers[MAL],
        )
    }

    /** Null at the end of the stream. */
    private fun InputStream.varint(): Long? {
        var value = 0L
        var shift = 0
        while (true) {
            val b = read()
            if (b < 0) { if (shift == 0) return null else throw EOFException() }
            value = value or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return value
            shift += 7
            if (shift > 63) throw IOException("Number too long")
        }
    }

    private fun InputStream.take(size: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(size, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var left = size
        while (left > 0) {
            val n = read(buffer, 0, minOf(left, buffer.size))
            if (n < 0) throw EOFException()
            out.write(buffer, 0, n)
            left -= n
        }
        return out.toByteArray()
    }
}

/** A protobuf message's fields by number. What Harbor doesn't know is passed over, so newer backups still read. */
private class ProtoMessage(private val data: ByteArray, private var at: Int = 0, private val end: Int = data.size) {
    private val numbers = HashMap<Int, MutableList<Long>>()
    private val spans = HashMap<Int, MutableList<IntRange>>()

    init {
        while (at < end) {
            val tag = varint()
            val field = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> numbers.getOrPut(field) { mutableListOf() } += varint()
                1 -> skip(8)
                5 -> {
                    val from = skip(4)
                    val bits = (0..3).fold(0) { acc, i -> acc or ((data[from + i].toInt() and 0xff) shl (8 * i)) }
                    numbers.getOrPut(field) { mutableListOf() } += bits.toLong()
                }
                2 -> {
                    val size = varint()
                    if (size !in 0..(end - at)) throw EOFException()
                    val from = skip(size.toInt())
                    spans.getOrPut(field) { mutableListOf() } += from until at
                }
                else -> throw IOException("Wire type ${tag and 7}")
            }
        }
    }

    private fun skip(size: Int): Int {
        if (size > end - at) throw EOFException()
        return at.also { at += size }
    }

    private fun varint(): Long {
        var value = 0L
        var shift = 0
        while (true) {
            if (at >= end) throw EOFException()
            val b = data[at++].toInt()
            value = value or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return value
            shift += 7
            if (shift > 63) throw IOException("Number too long")
        }
    }

    fun long(field: Int): Long? = numbers[field]?.last()
    fun float(field: Int): Float? = long(field)?.let { Float.fromBits(it.toInt()) }
    fun text(field: Int): String? = spans[field]?.last()?.let { String(data, it.first, it.last - it.first + 1, Charsets.UTF_8) }
    fun messages(field: Int): List<ProtoMessage> = spans[field].orEmpty().map { ProtoMessage(data, it.first, it.last + 1) }

    /** A list of numbers, one by one or packed together. */
    fun longs(field: Int): List<Long> = numbers[field].orEmpty() + spans[field].orEmpty().flatMap { span ->
        val packed = mutableListOf<Long>()
        var i = span.first
        while (i <= span.last) {
            var value = 0L
            var shift = 0
            while (true) {
                if (i > span.last || shift > 63) throw EOFException()
                val b = data[i++].toInt()
                value = value or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) break
                shift += 7
            }
            packed += value
        }
        packed
    }
}
