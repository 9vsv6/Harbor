package app.harbor.android.data

import java.io.IOException
import java.io.InputStream
import okio.buffer
import okio.source

/** Reads at most [maxBytes] of decompressed data, independent of any reported size. */
internal fun InputStream.readBoundedText(maxBytes: Long, error: String): String {
    val source = source().buffer()
    if (source.request(maxBytes + 1)) throw IOException(error)
    return source.readUtf8()
}

/** Limits parser work while ignoring punctuation and escaped quotes inside strings. */
internal fun requireJsonLimits(text: String, maxDepth: Int = 64, maxSeparators: Int = 200_000) {
    var depth = 0
    var separators = 0
    var quoted = false
    var escaped = false
    for (char in text) {
        if (quoted) {
            if (escaped) escaped = false
            else if (char == '\\') escaped = true
            else if (char == '"') quoted = false
        } else {
            when (char) {
                '"' -> quoted = true
                '{', '[' -> require(++depth <= maxDepth) { "JSON is nested too deeply" }
                '}', ']' -> require(--depth >= 0) { "Invalid JSON" }
                ',', ':' -> require(++separators <= maxSeparators) { "JSON contains too many entries" }
            }
        }
    }
}
