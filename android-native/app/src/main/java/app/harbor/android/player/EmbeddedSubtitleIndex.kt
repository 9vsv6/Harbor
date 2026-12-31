package app.harbor.android.player

import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * When each line of a subtitle track inside the video starts, read from a Matroska file's Cues
 * index with a few HTTP range requests, without playing or downloading the film. Matroska muxers
 * (mkvmerge by default) index every subtitle frame there, so a remux carries the exact timing of
 * its own subtitles: the best reference there is to line an add-on subtitle up with this video.
 * The index has no text, only times, which is all the timing match needs.
 *
 * Best effort: anything that isn't a seekable Matroska file with indexed subtitles gives null.
 */
internal object EmbeddedSubtitleIndex {
    data class Track(
        val number: Long,
        val codec: String,
        val language: String,
        val name: String,
        val forced: Boolean,
        /** Each indexed line: start, and end when the index records a duration (else a guess). */
        val cues: List<SubtitleFile.Cue>,
    ) {
        val text get() = codec.startsWith("S_TEXT")
    }

    private const val PROBE_BYTES = 512L * 1024
    private const val MAX_CUES_BYTES = 48L * 1024 * 1024
    private const val MIN_LINES = 40
    /** Commentary tracks talk over the whole film: they never time the dialogue. */
    private val commentary = Regex("comment", RegexOption.IGNORE_CASE)

    // Matroska element IDs (marker bits kept).
    private const val EBML = 0x1A45DFA3L
    private const val SEGMENT = 0x18538067L
    private const val SEEK_HEAD = 0x114D9B74L
    private const val SEEK = 0x4DBBL
    private const val SEEK_ID = 0x53ABL
    private const val SEEK_POSITION = 0x53ACL
    private const val INFO = 0x1549A966L
    private const val TIMESTAMP_SCALE = 0x2AD7B1L
    private const val TRACKS = 0x1654AE6BL
    private const val TRACK_ENTRY = 0xAEL
    private const val TRACK_NUMBER = 0xD7L
    private const val TRACK_TYPE = 0x83L
    private const val CODEC_ID = 0x86L
    private const val LANGUAGE = 0x22B59CL
    private const val LANGUAGE_BCP47 = 0x22B59DL
    private const val NAME = 0x536EL
    private const val FLAG_FORCED = 0x55AAL
    private const val CUES = 0x1C53BB6BL
    private const val CUE_POINT = 0xBBL
    private const val CUE_TIME = 0xB3L
    private const val CUE_TRACK_POSITIONS = 0xB7L
    private const val CUE_TRACK = 0xF7L
    private const val CUE_DURATION = 0xB2L
    private const val CLUSTER = 0x1F43B675L
    private const val SUBTITLE_TYPE = 0x11L

    /** By stream URL: the tracks found, or an empty list when the file has none to offer. */
    private val cache = ConcurrentHashMap<String, List<Track>>()

    class Unsupported(message: String) : Exception(message)

    /** The subtitle tracks of [url] with indexed lines, or an empty list. */
    suspend fun tracks(url: String, headers: Map<String, String>): List<Track> {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return emptyList()
        cache[url]?.let { return it }
        val found = withContext(Dispatchers.IO) {
            try {
                read(Reader(url, headers))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.i("HarborSync", "embedded index: ${e.message}")
                emptyList()
            }
        }
        cache[url] = found
        return found
    }

    /**
     * The tracks worth timing against, best first: the subtitle's own language, then English (the
     * most common full-dialogue track), then the rest; text before image tracks, fuller first.
     * Forced tracks (signs, foreign lines) are left out.
     */
    fun ranked(tracks: List<Track>, language: String, targetLines: Int): List<Track> {
        val usable = tracks.filter {
            !it.forced && it.cues.size >= maxOf(MIN_LINES, targetLines / 3) && !commentary.containsMatchIn(it.name)
        }
        fun same(t: Track, code: String) = code.isNotEmpty() && app.harbor.android.data.AudioChoices.sameLanguage(t.language, code)
        return usable.sortedWith(
            compareByDescending<Track> { same(it, language) }.thenByDescending { same(it, "en") }
                .thenByDescending { it.text }.thenByDescending { it.cues.size },
        )
    }

    /**
     * One timing from what the video's tracks say. A muxed track can itself be timed for another
     * release (a fan ASS track a second late beside the disc's own subtitles), so when the tracks
     * disagree the larger group that agrees (within 0.3 s, same frame rate) wins, and a tie or a
     * lone dissenter against nothing settles nothing. Within the group, the confidence-weighted
     * median shift.
     */
    fun consensus(results: List<AudioSync.Result>): AudioSync.Result? {
        if (results.isEmpty()) return null
        val groups = results.map { r ->
            results.filter { kotlin.math.abs(it.offsetMs - r.offsetMs) <= 300 && kotlin.math.abs(it.timeScale - r.timeScale) < 1e-6 }
        }.distinctBy { g -> g.map { it.offsetMs }.sorted() }.sortedByDescending { it.size }
        val best = groups.first()
        if (groups.size > 1 && groups[1].size == best.size) return null
        if (best.size == 1 && results.size > 1) return null
        val sorted = best.sortedBy { it.offsetMs }
        val half = sorted.sumOf { it.confidence.toDouble() } / 2
        var seen = 0.0
        val median = sorted.first { seen += it.confidence; seen >= half }
        // Tracks made separately (a disc's subtitles, a fan subtitle) landing on the same timing is
        // strong evidence on its own, whatever each match's share of lines.
        val agreement = if (best.size >= 2) minOf(0.9f, 0.55f + 0.15f * best.size) else 0f
        return median.copy(confidence = maxOf(best.maxOf { it.confidence }, agreement))
    }

    private class Reader(val url: String, val headers: Map<String, String>) {
        var length = -1L

        /** Bytes [start, start+count) of the file; fewer only at its end. */
        suspend fun range(start: Long, count: Long): ByteArray {
            val builder = Request.Builder().url(url).header("Range", "bytes=$start-${start + count - 1}")
            headers.forEach { (k, v) -> if (!k.equals("Range", true)) builder.header(k, v) }
            return Net.client.newCall(builder.build()).await { response ->
                if (response.code != 206) throw Unsupported("no range requests (HTTP ${response.code})")
                response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()?.let { length = it }
                val body = response.body ?: throw Unsupported("empty body")
                val out = java.io.ByteArrayOutputStream(count.coerceAtMost(4L * 1024 * 1024).toInt())
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    var total = 0L
                    while (total < count) {
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), count - total).toInt())
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        total += n
                    }
                }
                out.toByteArray()
            }
        }
    }

    /** A cursor over EBML bytes that were read starting at file offset [base]. */
    private class Ebml(val bytes: ByteArray, val base: Long) {
        fun id(at: Int): Pair<Long, Int>? {
            if (at >= bytes.size) return null
            val first = bytes[at].toInt() and 0xFF
            val len = Integer.numberOfLeadingZeros(first) - 23
            if (len !in 1..4 || at + len > bytes.size) return null
            var v = 0L
            for (i in 0 until len) v = (v shl 8) or (bytes[at + i].toLong() and 0xFF)
            return v to len
        }

        /** Size and its length; size -1 means unknown. */
        fun size(at: Int): Pair<Long, Int>? {
            if (at >= bytes.size) return null
            val first = bytes[at].toInt() and 0xFF
            val len = Integer.numberOfLeadingZeros(first) - 23
            if (len !in 1..8 || at + len > bytes.size) return null
            var v = (first and (0xFF shr len)).toLong()
            var allOnes = v == (0xFF shr len).toLong()
            for (i in 1 until len) {
                val b = bytes[at + i].toLong() and 0xFF
                if (b != 0xFFL) allOnes = false
                v = (v shl 8) or b
            }
            return (if (allOnes) -1L else v) to len
        }

        data class Element(val id: Long, val dataAt: Int, val size: Long)

        /** The element starting at [at]: its id, where its data starts and its size. */
        fun element(at: Int): Element? {
            val (id, idLen) = id(at) ?: return null
            val (size, sizeLen) = size(at + idLen) ?: return null
            return Element(id, at + idLen + sizeLen, size)
        }

        /** Children of the data in [from, to). */
        fun children(from: Int, to: Int): Sequence<Element> = sequence {
            var at = from
            while (at < to) {
                val e = element(at) ?: break
                yield(e)
                if (e.size < 0) break
                at = (e.dataAt + e.size).let { if (it > Int.MAX_VALUE) return@sequence else it.toInt() }
            }
        }

        fun uint(e: Element): Long {
            var v = 0L
            for (i in 0 until e.size.toInt().coerceAtMost(8)) v = (v shl 8) or (bytes[e.dataAt + i].toLong() and 0xFF)
            return v
        }

        fun string(e: Element): String =
            String(bytes, e.dataAt, e.size.toInt().coerceAtMost(bytes.size - e.dataAt), Charsets.UTF_8).trimEnd('\u0000')

        fun end(e: Element): Int = (e.dataAt + e.size).coerceAtMost(bytes.size.toLong()).toInt()
    }

    private suspend fun read(reader: Reader): List<Track> {
        val head = Ebml(reader.range(0, PROBE_BYTES), 0)
        val ebml = head.element(0)?.takeIf { it.id == EBML } ?: throw Unsupported("not Matroska")
        val segment = head.element(head.end(ebml))?.takeIf { it.id == SEGMENT } ?: throw Unsupported("no Segment")
        val segmentStart = segment.dataAt.toLong()
        // Where Info, Tracks and Cues are: from the SeekHead(s), else in the first bytes.
        val positions = HashMap<Long, Long>()
        suspend fun seekHead(buffer: Ebml, e: Ebml.Element) {
            for (seek in buffer.children(e.dataAt, buffer.end(e)).filter { it.id == SEEK }) {
                var target = 0L
                var position = -1L
                for (f in buffer.children(seek.dataAt, buffer.end(seek))) when (f.id) {
                    SEEK_ID -> target = buffer.uint(f)
                    SEEK_POSITION -> position = buffer.uint(f)
                }
                if (position >= 0) positions.putIfAbsent(target, segmentStart + position)
            }
        }
        val inHead = HashMap<Long, Ebml.Element>()
        for (e in head.children(segment.dataAt, head.bytes.size)) {
            if (e.id == CLUSTER) break
            if (head.end(e).toLong() == e.dataAt + e.size) inHead.putIfAbsent(e.id, e)
            if (e.id == SEEK_HEAD && head.end(e).toLong() == e.dataAt + e.size) seekHead(head, e)
        }
        // A second SeekHead (often at the end) that the first one points to.
        positions[SEEK_HEAD]?.let { at ->
            if (at > head.bytes.size) element(reader, at, 1L * 1024 * 1024)?.let { (buffer, e) -> seekHead(buffer, e) }
        }
        suspend fun load(id: Long, limit: Long): Pair<Ebml, Ebml.Element>? =
            inHead[id]?.let { head to it } ?: positions[id]?.let { element(reader, it, limit) }?.takeIf { it.second.id == id }

        var scale = 1_000_000L
        load(INFO, 1L * 1024 * 1024)?.let { (buffer, info) ->
            buffer.children(info.dataAt, buffer.end(info)).firstOrNull { it.id == TIMESTAMP_SCALE }?.let { scale = buffer.uint(it) }
        }
        val (trackBuffer, tracks) = load(TRACKS, 2L * 1024 * 1024) ?: throw Unsupported("no Tracks")
        data class Meta(val codec: String, val language: String, val name: String, val forced: Boolean)
        val subtitles = HashMap<Long, Meta>()
        for (entry in trackBuffer.children(tracks.dataAt, trackBuffer.end(tracks)).filter { it.id == TRACK_ENTRY }) {
            var number = 0L
            var type = 0L
            var codec = ""
            var language = "eng"
            var bcp47 = ""
            var name = ""
            var forced = false
            for (f in trackBuffer.children(entry.dataAt, trackBuffer.end(entry))) when (f.id) {
                TRACK_NUMBER -> number = trackBuffer.uint(f)
                TRACK_TYPE -> type = trackBuffer.uint(f)
                CODEC_ID -> codec = trackBuffer.string(f)
                LANGUAGE -> language = trackBuffer.string(f)
                LANGUAGE_BCP47 -> bcp47 = trackBuffer.string(f)
                NAME -> name = trackBuffer.string(f)
                FLAG_FORCED -> forced = trackBuffer.uint(f) != 0L
            }
            val forcedByName = Regex("\\bforced\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)
            if (type == SUBTITLE_TYPE && number > 0) subtitles[number] = Meta(codec, bcp47.ifBlank { language }, name, forced || forcedByName)
        }
        if (subtitles.isEmpty()) throw Unsupported("no subtitle tracks")
        val (cueBuffer, cues) = load(CUES, MAX_CUES_BYTES) ?: throw Unsupported("no Cues index")
        val times = HashMap<Long, MutableList<LongArray>>()
        var firstCue = Long.MAX_VALUE
        for (point in cueBuffer.children(cues.dataAt, cueBuffer.end(cues))) {
            if (point.id != CUE_POINT) continue
            var time = -1L
            val positionsHere = mutableListOf<Pair<Long, Long>>()
            for (f in cueBuffer.children(point.dataAt, cueBuffer.end(point))) when (f.id) {
                CUE_TIME -> time = cueBuffer.uint(f)
                CUE_TRACK_POSITIONS -> {
                    var track = 0L
                    var duration = -1L
                    for (g in cueBuffer.children(f.dataAt, cueBuffer.end(f))) when (g.id) {
                        CUE_TRACK -> track = cueBuffer.uint(g)
                        CUE_DURATION -> duration = cueBuffer.uint(g)
                    }
                    if (track in subtitles) positionsHere += track to duration
                }
            }
            if (time < 0) continue
            firstCue = minOf(firstCue, time * scale / 1_000_000)
            for ((track, duration) in positionsHere) {
                times.getOrPut(track) { mutableListOf() } += longArrayOf(time * scale / 1_000_000, if (duration > 0) duration * scale / 1_000_000 else -1)
            }
        }
        return subtitles.mapNotNull { (number, meta) ->
            val events = times[number]?.sortedBy { it[0] }?.distinctBy { it[0] } ?: return@mapNotNull null
            val cuesOut = toCues(events, meta.codec)
            if (cuesOut.size < MIN_LINES) null
            else Track(number, meta.codec, meta.language, meta.name, meta.forced, cuesOut)
        }.also { found ->
            android.util.Log.i("HarborSync", "embedded index (first cue ${firstCue} ms): " + found.joinToString { "#${it.number} ${it.codec} ${it.language} ${it.cues.size} lines" })
        }
    }

    /**
     * Indexed events as lines. Text tracks index each line; image tracks (PGS) index a display and
     * then a clear, so without durations every second event ends the line before it.
     */
    private fun toCues(events: List<LongArray>, codec: String): List<SubtitleFile.Cue> {
        val image = !codec.startsWith("S_TEXT")
        val withDuration = events.count { it[1] in 300..12_000 } >= events.size * 0.6
        if (image && !withDuration) {
            val out = mutableListOf<SubtitleFile.Cue>()
            var i = 0
            while (i + 1 < events.size) {
                val start = events[i][0]
                val next = events[i + 1][0]
                if (next - start in 300..12_000) {
                    out += SubtitleFile.Cue(start, next, "line")
                    i += 2
                } else i++
            }
            return out
        }
        return events.mapIndexed { i, e ->
            val next = events.getOrNull(i + 1)?.get(0)
            val end = when {
                e[1] > 0 -> e[0] + e[1]
                next != null -> minOf(next - 40, e[0] + 4_000)
                else -> e[0] + 2_000
            }
            SubtitleFile.Cue(e[0], maxOf(end, e[0] + 200), "line")
        }
    }

    /** The whole element at file offset [at], read with as few requests as it needs. */
    private suspend fun element(reader: Reader, at: Long, limit: Long): Pair<Ebml, Ebml.Element>? {
        val first = Ebml(reader.range(at, 64 * 1024), at)
        val e = first.element(0) ?: return null
        if (e.size < 0 || e.size > limit) return null
        val total = e.dataAt + e.size
        if (total <= first.bytes.size) return first to e
        val rest = reader.range(at + first.bytes.size, total - first.bytes.size)
        val whole = Ebml(first.bytes + rest, at)
        return whole to (whole.element(0) ?: return null)
    }
}
