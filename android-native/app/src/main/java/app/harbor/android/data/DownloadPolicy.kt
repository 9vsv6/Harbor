package app.harbor.android.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.InetAddress
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object DownloadPolicy {
    const val MAX_BYTES = 128L * 1024 * 1024 * 1024
    const val DISK_RESERVE = 64L * 1024 * 1024
    private val rangePattern = Regex("""bytes (\d+)-(\d+)/(\d+)""")
    private val extensionPattern = Regex("[a-zA-Z0-9]{2,4}")
    private val badFilenameChars = Regex("""[^\p{L}\p{N} ._()\-]+""")
    private val blockedHeaders = setOf(
        "host", "range", "if-range", "accept-encoding", "content-length", "connection",
        "transfer-encoding", "expect", "upgrade", "proxy-authorization",
    )

    fun url(raw: String, previous: HttpUrl? = null): HttpUrl? {
        val url = raw.toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val path = url.pathSegments.last().lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".mpd")) return null
        if (!url.isHttps && (!lanAddress(url.host) || previous != null && !sameOrigin(previous, url))) return null
        return url.newBuilder().fragment(null).build()
    }

    private fun lanAddress(host: String): Boolean {
        if (host == "localhost" || host == "::1" || host.endsWith(".local")) return true
        val parts = host.split('.').mapNotNull(String::toIntOrNull)
        if (parts.size != 4 || parts.joinToString(".") != host || parts.any { it !in 0..255 }) return false
        return parts[0] == 10 || parts[0] == 127 ||
            parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31
    }

    fun lanAddress(address: InetAddress): Boolean =
        address.isLoopbackAddress || address.isSiteLocalAddress

    private fun sameOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port

    fun headers(original: HttpUrl, current: HttpUrl, headers: Map<String, String>): Map<String, String> {
        if (!sameOrigin(original, current)) return emptyMap()
        return headers.filterKeys {
            val name = it.lowercase()
            name !in blockedHeaders && (current.isHttps || lanAddress(current.host) || name in setOf("user-agent", "accept"))
        }
    }

    fun filename(title: String, url: HttpUrl, id: Long): String {
        val stem = badFilenameChars.replace(title.take(256), " ").take(48).trim(' ', '.', '_')
            .ifEmpty { "Video" }
        val extension = url.pathSegments.last().substringAfterLast('.', "")
            .takeIf(extensionPattern::matches)?.lowercase() ?: "mkv"
        return "$stem-${id.toULong().toString(16)}.$extension"
    }

    fun child(dir: File, path: String): File? {
        val file = File(path)
        return file.takeIf {
            it.isAbsolute && it.parentFile == dir.absoluteFile && it.name !in setOf(".", "..") &&
                it.canonicalFile == dir.canonicalFile.resolve(it.name)
        }
    }

    fun mediaType(type: String?): Boolean {
        val mime = type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return !mime.startsWith("text/") && "mpegurl" !in mime &&
            mime !in setOf("application/dash+xml", "application/json", "application/xml", "application/xhtml+xml")
    }

    fun validator(etag: String?, modified: String?, date: String?): String? {
        etag?.takeIf { it.length in 2..1024 && it.startsWith('"') && it.endsWith('"') }?.let { return it }
        if (modified == null || date == null) return null
        return runCatching {
            val sent = ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
            val changed = ZonedDateTime.parse(modified, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
            modified.takeIf { sent - changed >= 60 }
        }.getOrNull()
    }

    fun resumeOffset(checkpoint: DownloadCheckpoint?, resource: String, partialBytes: Long): Long =
        partialBytes.takeIf { checkpoint?.resource == resource && checkpoint.validator != null && it in 1 until checkpoint.total } ?: 0L

    data class Segment(val start: Long, val end: Long, val total: Long)

    fun segment(header: String?, offset: Long, expectedTotal: Long, contentLength: Long): Segment? {
        val match = rangePattern.matchEntire(header.orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start != offset || end < start || end >= total || total > MAX_BYTES || total != expectedTotal) return null
        if (contentLength >= 0 && contentLength != end - start + 1) return null
        return Segment(start, end, total)
    }

    fun complete(bytes: Long, expected: Long, framed: Boolean): Boolean =
        bytes in 1..MAX_BYTES && if (expected >= 0) bytes == expected else framed
}
