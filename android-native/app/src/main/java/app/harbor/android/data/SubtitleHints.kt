package app.harbor.android.data

import app.harbor.android.data.Net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What a subtitle addon is told about the playing file (PC src/lib/subtitles/file-hints.ts): its
 * OpenSubtitles hash, size and real name, so it can answer with subtitles made for that very file.
 */
data class SubtitleHints(val hash: String? = null, val size: Long? = null, val filename: String? = null) {
    val empty: Boolean get() = hash == null && size == null && filename == null

    fun extra(): Map<String, String> = buildMap {
        hash?.let { put("videoHash", it) }
        // The map being built has a size of its own.
        this@SubtitleHints.size?.let { put("videoSize", it.toString()) }
        filename?.let { put("filename", it) }
    }

    companion object {
        private val HASH = Regex("^[0-9a-f]{16}$", RegexOption.IGNORE_CASE)
        private val VIDEO = Regex("""\.(mkv|mp4|m4v|avi|ts|m2ts|mov|wmv|webm|mpg|mpeg|flv|ogm)$""", RegexOption.IGNORE_CASE)

        /** The source's own details. A hash is kept only with its own size, when the resolved file has that size too. */
        fun of(stream: Stream?): SubtitleHints {
            val hints = stream?.behaviorHints
            val declared = hints?.videoSize?.takeIf { it > 0 }
            val resolved = stream?.fileIdentity?.sizeBytes?.takeIf { it > 0 }
            val hash = hints?.videoHash?.takeIf { HASH.matches(it) && declared != null && (resolved == null || resolved == declared) }
            return SubtitleHints(hash, resolved ?: declared, fileName(stream?.fileIdentity?.name) ?: fileName(hints?.filename))
        }

        /** Only a video file's own name: never a link, a folder, or a long token that could be someone's key. */
        fun fileName(raw: String?): String? {
            val name = raw?.trim()?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
            if (raw.contains("://") || name.length !in 6..250 || !VIDEO.containsMatchIn(name)) return null
            val base = name.replace(VIDEO, "")
            if (base.length >= 24 && base.none { it in " ._-[]()" }) return null
            return name.takeIf { base.any(Char::isLetter) }
        }
    }
}

/** OpenSubtitles' file hash: the size plus the first and last 64 KB added up as 64-bit numbers. */
object MovieHash {
    private const val CHUNK = 65_536

    fun fromEnds(size: Long, head: ByteArray, tail: ByteArray): String = "%016x".format(size + sum(head) + sum(tail))

    private fun sum(bytes: ByteArray): Long {
        val numbers = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
        var total = 0L
        while (numbers.hasRemaining()) total += numbers.get()
        return total
    }

    /** Reads both ends of the file behind [url]; null when the server can't serve parts or the size is unknown. */
    suspend fun of(url: String, headers: Map<String, String>, sizeHint: Long?): SubtitleHints? {
        if (url.toHttpUrlOrNull() == null) return null
        return try {
            withTimeoutOrNull(12_000) {
                val (head, total) = part(url, headers, "bytes=0-${CHUNK - 1}") ?: return@withTimeoutOrNull null
                val size = total ?: sizeHint ?: return@withTimeoutOrNull null
                if (size < CHUNK * 2) return@withTimeoutOrNull null
                val (tail, _) = part(url, headers, "bytes=${size - CHUNK}-${size - 1}") ?: return@withTimeoutOrNull null
                SubtitleHints(fromEnds(size, head, tail), size)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun part(url: String, headers: Map<String, String>, range: String): Pair<ByteArray, Long?>? {
        val request = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).apply { headers.forEach { (k, v) -> header(k, v) } }
            .header("Range", range).header("Accept-Encoding", "identity").build()
        return Net.client.newCall(request).await { response ->
            if (response.code != 206) return@await null
            val source = response.body?.source() ?: return@await null
            if (!source.request(CHUNK.toLong())) return@await null
            source.readByteArray(CHUNK.toLong()) to response.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
        }
    }
}

/**
 * Asks for the file's own subtitles beside the plain list. Addons answer a hash or a name with
 * anything from a perfect match to nothing, so the plain request follows when the first answer has
 * none in the user's languages or is slow, and never waits long for it.
 */
internal suspend fun <T> hintedThenPlain(
    hinted: suspend () -> List<T>,
    plain: suspend () -> List<T>,
    enough: (List<T>) -> Boolean,
    startPlainAfterMs: Long = 2_500,
    graceMs: Long = 3_000,
): List<T> = coroutineScope {
    val matched = async { hinted() }
    val early = withTimeoutOrNull(startPlainAfterMs) { matched.await() }
    if (early != null && enough(early)) return@coroutineScope early
    val rest = async { plain() }.await()
    val first = when {
        early != null -> early
        rest.isEmpty() -> matched.await()
        else -> withTimeoutOrNull(graceMs) { matched.await() }.orEmpty()
    }
    matched.cancel()
    first + rest
}
