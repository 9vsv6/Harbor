package app.harbor.android.data.manga.suwayomi

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class SuwayomiServer(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String? = null,
)

@Serializable
data class SuwayomiSource(
    val id: String,
    val name: String,
    val lang: String = "en",
    val iconUrl: String? = null,
    val supportsLatest: Boolean = false,
    val isNsfw: Boolean = false,
    val isLocal: Boolean = false,
)

@Serializable
data class SuwayomiExtension(
    val pkgName: String,
    val apkName: String? = null,
    val name: String,
    val lang: String = "en",
    val iconUrl: String? = null,
    val versionName: String? = null,
    val installed: Boolean = false,
    val hasUpdate: Boolean = false,
    val obsolete: Boolean = false,
    val isNsfw: Boolean = false,
    val repo: String? = null,
)

@Serializable
data class ExtensionRepo(
    val name: String,
    val indexUrl: String,
    val isLegacy: Boolean = false,
)

data class RawChapter(
    val key: String,
    val chapterNumber: Double? = null,
    val name: String? = null,
    val scanlator: String? = null,
    val uploadDate: String? = null,
    val pageCount: Int = 0,
    val downloaded: Boolean = false,
    val isRead: Boolean = false,
    val lastPageRead: Int? = null,
)

/** A chapter as it stands in the server's history, with its manga. [readAt] is in milliseconds. */
data class RawRead(val chapter: RawChapter, val manga: JsonObject, val readAt: Long)

data class RawPage(
    val items: List<JsonObject>,
    val hasNextPage: Boolean,
)

enum class ProbeReason {
    Auth,
    NotFound,
    Unreachable,
    Unsupported,
}

data class ProbeResult(
    val ok: Boolean,
    val name: String? = null,
    val version: String? = null,
    val reason: ProbeReason? = null,
)

enum class BrowseKind(
    internal val restSegment: String,
    internal val gqlEnum: String,
) {
    Popular("popular", "POPULAR"),
    Latest("latest", "LATEST"),
    Search("search", "SEARCH"),
}

data class DecodedMangaId(
    val sourceId: String,
    val mangaId: String,
)

data class DecodedChapterId(
    val sourceId: String,
    val mangaId: String,
    val key: String,
)

object SuwayomiIds {
    private const val DELIM = "~"
    private val API_SUFFIXES = listOf("/api/v1", "/api/graphql", "/graphql", "/api")
    private val INDEX_FILE_RE = Regex("\\.(?:json|pb)$", RegexOption.IGNORE_CASE)
    private val GIT_SUFFIX_RE = Regex("\\.git$", RegexOption.IGNORE_CASE)
    private val BARE_HOST_RE = Regex("^(?:[\\w-]+\\.)+[a-z][\\w-]*(?::\\d+)?/.", RegexOption.IGNORE_CASE)
    private val GQL_EXCEPTION_PREFIX = Regex("^Exception while fetching data \\([^)]*\\)\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val STACK_FRAME_TAIL = Regex("\\s+at\\s+[\\w.$<>/]+\\(.*$", RegexOption.IGNORE_CASE)
    private val ISO_MILLIS_UTC: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    fun isDigits(value: String): Boolean = value.isNotEmpty() && value.all { it in '0'..'9' }

    fun basicAuthHeader(username: String, password: String): String =
        Credentials.basic(username, password, Charsets.UTF_8)

    /** Normalizes a Suwayomi base URL without embedded credentials; see [splitCredentials] to extract them. */
    fun normalizeBase(raw: String): String? = splitCredentials(raw).first

    fun splitCredentials(raw: String): Triple<String?, String?, String?> {
        val trimmed = raw.trim().trimEnd('/')
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return Triple(null, null, null)
        }
        val url = trimmed.toHttpUrlOrNull() ?: return Triple(null, null, null)
        val path = stripApiSuffixes(url.encodedPath)
        val hostPart = if (url.host.contains(':')) "[${url.host}]" else url.host
        val portPart = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
        val base = "${url.scheme}://$hostPart$portPart$path"
        val user = url.username.ifEmpty { null }
        val pass = url.password.ifEmpty { null }
        return Triple(base, user, pass)
    }

    private fun stripApiSuffixes(path: String): String {
        var out = path.trimEnd('/')
        var changed = true
        while (changed) {
            changed = false
            val lower = out.lowercase(Locale.ROOT)
            for (suffix in API_SUFFIXES) {
                if (lower.endsWith(suffix)) {
                    out = out.substring(0, out.length - suffix.length).trimEnd('/')
                    changed = true
                    break
                }
            }
        }
        return out
    }

    /** The index files an address typed by the user can mean, best guess first; empty if invalid. */
    fun extensionRepoUrls(raw: String): List<String> {
        val typed = raw.trim()
        if (typed.isEmpty()) return emptyList()
        val bare = BARE_HOST_RE.containsMatchIn(typed)
        val candidate = if (bare) "https://$typed" else typed
        if (!candidate.startsWith("http://", ignoreCase = true) && !candidate.startsWith("https://", ignoreCase = true)) {
            return emptyList()
        }
        val url = candidate.toHttpUrlOrNull() ?: return emptyList()
        val host = url.host.lowercase(Locale.ROOT)
        // "https://https://..." parses as a host named "https".
        if (host == "http" || host == "https") return emptyList()
        if (host == "github.com" || host == "www.github.com") return githubRepoUrls(url)
        var path = url.encodedPath
        while (path.endsWith("/")) path = path.dropLast(1)
        val files = if (INDEX_FILE_RE.containsMatchIn(path)) {
            listOf(path)
        } else {
            listOf("$path/index.pb", "$path/index.min.json")
        }
        return files.map { file ->
            url.newBuilder().fragment(null).encodedPath(file).build().toString()
        }
    }

    private fun githubRepoUrls(url: HttpUrl): List<String> {
        val segments = url.encodedPath.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return emptyList()
        val owner = segments[0]
        val name = segments[1].replace(GIT_SUFFIX_RE, "")
        if (name.isEmpty()) return emptyList()
        val repo = "$owner/$name"
        val view = segments.getOrNull(2)
        val inside = if (segments.size > 3) segments.drop(3).joinToString("/") else ""
        val search = url.encodedQuery?.let { "?$it" }.orEmpty()
        val rawPrefix = "https://github.com/$repo/raw"
        if (INDEX_FILE_RE.containsMatchIn(inside)) {
            if (view == "releases") return listOf("https://github.com/$repo/releases/$inside$search")
            return listOf("$rawPrefix/$inside${if (view == "raw") search else ""}")
        }
        val branch = if (view == "tree" && inside.isNotEmpty()) inside else "repo"
        return listOf(
            "$rawPrefix/$branch/index.pb",
            "https://raw.githubusercontent.com/$repo/$branch/index.min.json",
        )
    }

    fun serverId(base: String): String {
        val canonical = normalizeBase(base) ?: base.trim().trimEnd('/')
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "suwayomi_$hex"
    }

    fun encodeMangaId(sourceId: String, mangaId: String): String = "$sourceId$DELIM$mangaId"

    fun decodeMangaId(id: String): DecodedMangaId? {
        val at = id.indexOf(DELIM)
        if (at < 0) return null
        val sourceId = id.substring(0, at)
        val mangaId = id.substring(at + 1)
        if (mangaId.isEmpty()) return null
        return DecodedMangaId(sourceId, mangaId)
    }

    fun encodeChapterId(sourceId: String, mangaId: String, key: String): String =
        "$sourceId$DELIM$mangaId$DELIM$key"

    fun decodeChapterId(id: String): DecodedChapterId? {
        val parts = id.split(DELIM)
        if (parts.size < 3) return null
        val sourceId = parts[0]
        val mangaId = parts[1]
        val key = parts.subList(2, parts.size).joinToString(DELIM)
        if (mangaId.isEmpty() || key.isEmpty()) return null
        return DecodedChapterId(sourceId, mangaId, key)
    }

    fun toDateIso(value: Any?): String? {
        if (value == null || value is JsonNull) return null
        if (value is JsonPrimitive) {
            if (!value.isString) {
                val ms = value.longOrNull ?: value.doubleOrNull?.takeIf { it.isFinite() }?.toLong() ?: return null
                return formatEpochMillis(ms)
            }
            return toDateIsoString(value.content)
        }
        if (value is Number) {
            val d = value.toDouble()
            if (!d.isFinite()) return null
            return formatEpochMillis(d.toLong())
        }
        return toDateIsoString(value.toString())
    }

    private fun toDateIsoString(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        if (isDigits(raw)) {
            val n = raw.toLongOrNull() ?: return null
            return if (n > 0L) formatEpochMillis(n) else null
        }
        val instant = runCatching { Instant.parse(raw) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
            ?: runCatching { LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant() }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
            ?: return null
        return runCatching { ISO_MILLIS_UTC.format(instant) }.getOrNull()
    }

    private fun formatEpochMillis(ms: Long): String? =
        runCatching { ISO_MILLIS_UTC.format(Instant.ofEpochMilli(ms)) }.getOrNull()

    /** Keeps the first meaningful sentence from a Suwayomi GraphQL stack-trace error. */
    fun cleanServerMessage(raw: String): String {
        val line = raw.trim().lineSequence().firstOrNull()?.trim().orEmpty()
        return line
            .replace(GQL_EXCEPTION_PREFIX, "")
            .replace(STACK_FRAME_TAIL, "")
            .trim()
    }
}

internal fun jsonString(el: JsonElement?): String? {
    val p = el as? JsonPrimitive ?: return null
    return if (p is JsonNull) null else p.contentOrNull
}

internal fun jsonStrictString(el: JsonElement?): String? {
    val p = el as? JsonPrimitive ?: return null
    return if (p.isString) p.content else null
}

internal fun jsonBool(el: JsonElement?): Boolean = (el as? JsonPrimitive)?.booleanOrNull == true

internal fun jsonDouble(el: JsonElement?): Double? = (el as? JsonPrimitive)?.doubleOrNull

internal fun jsonInt(el: JsonElement?): Int? {
    val p = el as? JsonPrimitive ?: return null
    return p.intOrNull ?: p.doubleOrNull?.takeIf { it.isFinite() }?.toInt()
}
