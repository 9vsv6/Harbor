// Mirrors PC src/lib/iptv/m3u.ts and src/lib/iptv/divider-filter.ts with streaming support.
package app.harbor.android.data.iptv

import java.io.BufferedReader
import java.io.StringReader
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

internal data class M3uStreamResult(
    val isM3u: Boolean,
    val headerEpgUrls: List<String>,
    val channels: List<IptvChannel>,
    val headPreview: String,
)

internal object M3u {
    private const val EXTINF = "#EXTINF:"
    private const val EXTGRP = "#EXTGRP:"
    private const val EXTVLCOPT = "#EXTVLCOPT:"
    private const val KODIPROP = "#KODIPROP:"
    private val EPG_HEADER_ATTRS = listOf("url-tvg", "x-tvg-url", "tvg-url")
    private val EXTM3U_HEADER_RE = Regex("^#EXTM3U(?:\\s|$)", RegexOption.IGNORE_CASE)
    private val CATCHUP_HTTP_RE = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val CATCHUP_QUERY_RE = Regex("^[?&]")
    private val DECORATIVE_ONLY_RE = Regex("^[#=─━▓█▀▄░♦◆■▼▲★☆\\-_*+~|·•:.\\s]+$")
    private val ALNUM_UNICODE_RE = Regex("[\\p{L}\\p{N}]")
    private val WS_RE = Regex("\\s+")
    private val OWN_FIELDS = setOf("tvg-id", "tvg-name", "tvg-logo", "logo", "group-title", "group", "catchup-source")
    private val EDGE_QUOTES_RE = Regex("^\"|\"$")

    private val DIVIDER_PATTERNS = listOf(
        Regex("^[#=\\-~*_+]{3,}\\s*\\S.*?\\S\\s*[#=\\-~*_+]{3,}$"),
        Regex("^[<>]{2,}.+?[<>]{2,}$"),
        Regex("^[▶◀▸◂►◄]+.+?[▶◀▸◂►◄]+$"),
        Regex("^[─━═]{3,}.+?[─━═]{3,}$"),
        Regex("^\\.{3,}.+?\\.{3,}$"),
        Regex("^[#=\\-~*_+.]{4,}$"),
    )
    private val SYMBOL_RE = Regex("[^\\p{L}\\p{M}\\p{N}\\s]")

    private class PendingEntry(
        val durationSec: Double?,
        val title: String,
        val attrs: MutableMap<String, String>,
    )

    fun parseM3u(text: String, baseId: String): List<IptvChannel> =
        parseM3uStream(BufferedReader(StringReader(text)), baseId).channels

    fun parseM3uStream(
        reader: BufferedReader,
        baseId: String,
        baseUrl: String? = null,
        onProgress: (List<IptvChannel>) -> Unit = {},
        checkCancelled: () -> Unit = {},
    ): M3uStreamResult {
        var pending: PendingEntry? = null
        var stickyGroup: String? = null
        var autoIndex = 0
        var firstNonEmptySeen = false
        var firstLineSeen = false
        var isM3u = false
        var headerEpgUrls: List<String> = emptyList()
        val headPreview = StringBuilder(128)
        val out = ArrayList<IptvChannel>()
        var lastPublishedMs = 0L
        // A big list repeats a few hundred group names tens of thousands of times: keep one of each.
        val names = HashMap<String, String>()

        while (true) {
            if (autoIndex and 511 == 0) checkCancelled()
            val rawLine = reader.readLine() ?: break
            if (headPreview.length < 120) {
                if (headPreview.isNotEmpty()) headPreview.append(' ')
                val remaining = 120 - headPreview.length
                headPreview.append(rawLine.take(remaining))
            }
            val cleanedFirst = if (!firstLineSeen) {
                firstLineSeen = true
                rawLine.removePrefix("\uFEFF")
            } else rawLine
            val line = cleanedFirst.trim()
            if (line.isEmpty()) continue
            if (!firstNonEmptySeen) {
                firstNonEmptySeen = true
                if (line.startsWith("#EXTM3U")) {
                    isM3u = true
                    headerEpgUrls = readM3uHeaderEpgUrls(cleanedFirst, baseUrl)
                }
            }
            if (line.startsWith("#EXTM3U")) continue
            if (line.startsWith(EXTINF)) {
                pending = parseExtinf(line.substring(EXTINF.length))
                continue
            }
            if (line.startsWith(EXTGRP)) {
                val g = line.substring(EXTGRP.length).trim()
                stickyGroup = g.ifEmpty { null }
                pending?.let { it.attrs["group-title"] = g }
                continue
            }
            if (line.startsWith(EXTVLCOPT)) {
                pending?.let { captureVlcOpt(line.substring(EXTVLCOPT.length), it.attrs) }
                continue
            }
            if (line.startsWith(KODIPROP)) {
                pending?.let { captureKodiProp(line.substring(KODIPROP.length), it.attrs) }
                continue
            }
            if (line.startsWith("#")) continue

            val pipe = line.indexOf('|')
            val url = if (pipe >= 0) line.substring(0, pipe) else line
            val cur = pending ?: PendingEntry(null, url, LinkedHashMap())
            if (pipe >= 0) capturePipeOpts(line.substring(pipe + 1), cur.attrs)
            val displayName = cur.attrs["tvg-name"]?.takeIf { it.isNotEmpty() }
                ?: cur.title.takeIf { it.isNotEmpty() }
                ?: "Channel $autoIndex"
            if (isDecorativeRow(displayName)) {
                pending = null
                continue
            }
            val tvgId = cur.attrs["tvg-id"]?.takeIf { it.isNotEmpty() }
                ?: cur.attrs["tvg-chno"]?.takeIf { it.isNotEmpty() }
            val keyPart = tvgId
                ?: cur.attrs["tvg-name"]?.takeIf { it.isNotEmpty() }
                ?: cur.title.takeIf { it.isNotEmpty() }
                ?: "ch-$autoIndex"
            val id = "$baseId::$keyPart::$autoIndex"
            autoIndex += 1
            out.add(
                IptvChannel(
                    id = id,
                    tvgId = tvgId,
                    name = displayName,
                    logo = cur.attrs["tvg-logo"]?.takeIf { it.isNotEmpty() }
                        ?: cur.attrs["logo"]?.takeIf { it.isNotEmpty() },
                    group = (cur.attrs["group-title"]?.takeIf { it.isNotEmpty() }
                        ?: cur.attrs["group"]?.takeIf { it.isNotEmpty() }
                        ?: stickyGroup)?.let { g -> names.getOrPut(g) { g } },
                    url = url,
                    catchupSource = cur.attrs["catchup-source"]?.takeIf { it.isNotEmpty() }
                        ?: catchupTemplate(cur.attrs["catchup"]),
                    durationSec = cur.durationSec,
                    attrs = kept(cur.attrs),
                ),
            )
            pending = null

            if (out.size % 512 == 0) {
                checkCancelled()
                val now = System.currentTimeMillis()
                if (lastPublishedMs == 0L || now - lastPublishedMs >= 750L) {
                    lastPublishedMs = now
                    onProgress(ArrayList(out))
                }
            }
        }
        checkCancelled()
        return M3uStreamResult(
            isM3u = isM3u,
            headerEpgUrls = headerEpgUrls,
            channels = out,
            headPreview = headPreview.toString().replace(WS_RE, " ").trim(),
        )
    }

    /** Without what the channel's own fields already hold. */
    private fun kept(attrs: Map<String, String>): Map<String, String> =
        attrs.filterKeys { it !in OWN_FIELDS }.let { if (it.isEmpty()) emptyMap() else it }

    private fun catchupTemplate(value: String?): String? {
        if (value.isNullOrEmpty()) return null
        return if (CATCHUP_HTTP_RE.containsMatchIn(value) || CATCHUP_QUERY_RE.containsMatchIn(value) || value.contains('{')) {
            value
        } else null
    }

    private fun isDecorativeRow(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        if (DECORATIVE_ONLY_RE.matches(trimmed)) return true
        if (!ALNUM_UNICODE_RE.containsMatchIn(trimmed)) return true
        return false
    }

    fun isDividerChannel(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return true
        for (re in DIVIDER_PATTERNS) {
            if (re.matches(trimmed)) return true
        }
        val symbolCount = SYMBOL_RE.findAll(trimmed).count()
        val symbolRatio = symbolCount.toDouble() / trimmed.length.toDouble()
        if (symbolRatio > 0.55 && trimmed.length >= 5) return true
        return false
    }

    fun filterChannelsForDisplay(channels: List<IptvChannel>): List<IptvChannel> =
        channels.filter { !isDividerChannel(it.name) }

    private fun parseExtinf(rest: String): PendingEntry {
        val commaIdx = attrTitleSplit(rest)
        val attrsPart = if (commaIdx >= 0) rest.substring(0, commaIdx) else rest
        val titlePart = if (commaIdx >= 0) rest.substring(commaIdx + 1).trim() else ""
        val tokens = attrsPart.trim().split(WS_RE)
        var durationSec: Double? = null
        val attrs = LinkedHashMap<String, String>()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.isEmpty()) {
                i += 1
                continue
            }
            val eq = tok.indexOf('=')
            if (eq < 0) {
                if (i == 0) {
                    val n = tok.toDoubleOrNull()
                    if (n != null && !n.isNaN() && n > 0.0) durationSec = n
                }
                i += 1
                continue
            }
            val key = tok.substring(0, eq).lowercase(Locale.ROOT)
            var value = tok.substring(eq + 1)
            if (value.startsWith("\"")) {
                val combined = StringBuilder(value)
                while (!isClosedQuoted(combined.toString()) && i + 1 < tokens.size) {
                    i += 1
                    combined.append(' ').append(tokens[i])
                }
                value = combined.toString().replace(EDGE_QUOTES_RE, "")
            }
            attrs[key] = value
            i += 1
        }
        return PendingEntry(durationSec, titlePart, attrs)
    }

    private fun isClosedQuoted(s: String): Boolean {
        if (s.length < 2) return false
        if (!s.startsWith("\"")) return true
        return s.endsWith("\"") && s.count { it == '"' } % 2 == 0
    }

    private fun attrTitleSplit(s: String): Int {
        val first = firstUnquotedComma(s, 0)
        if (first >= 0) return first
        var inQuote = false
        var lastQuoteClose = -1
        for (i in s.indices) {
            if (s[i] != '"') continue
            if (inQuote) lastQuoteClose = i
            inQuote = !inQuote
        }
        return firstUnquotedComma(s, if (lastQuoteClose >= 0) lastQuoteClose + 1 else 0)
    }

    private fun firstUnquotedComma(s: String, start: Int): Int {
        var inQuote = false
        for (i in start until s.length) {
            val c = s[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ',' && !inQuote) return i
        }
        return -1
    }

    private fun captureVlcOpt(rest: String, attrs: MutableMap<String, String>) {
        val eq = rest.indexOf('=')
        if (eq < 0) return
        val key = rest.substring(0, eq).trim().lowercase(Locale.ROOT)
        val value = rest.substring(eq + 1).trim().replace(EDGE_QUOTES_RE, "")
        if (value.isEmpty()) return
        when (key) {
            "http-user-agent" -> attrs["vlcopt-user-agent"] = value
            "http-referrer" -> attrs["vlcopt-referrer"] = value
        }
    }

    private fun safeDecode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Throwable) {
        s
    }

    private fun capturePipeOpts(rest: String, attrs: MutableMap<String, String>) {
        for (pair in rest.split('&')) {
            val eq = pair.indexOf('=')
            if (eq < 0) continue
            val key = pair.substring(0, eq).trim().lowercase(Locale.ROOT)
            val value = safeDecode(pair.substring(eq + 1).trim())
            if (value.isEmpty()) continue
            when {
                key == "user-agent" && !attrs.containsKey("vlcopt-user-agent") -> attrs["vlcopt-user-agent"] = value
                (key == "referer" || key == "referrer") && !attrs.containsKey("vlcopt-referrer") -> attrs["vlcopt-referrer"] = value
                key == "cookie" && !attrs.containsKey("vlcopt-cookie") -> attrs["vlcopt-cookie"] = value
            }
        }
    }

    private fun captureKodiProp(rest: String, attrs: MutableMap<String, String>) {
        val eq = rest.indexOf('=')
        if (eq < 0) return
        val key = rest.substring(0, eq).trim().lowercase(Locale.ROOT)
        val value = rest.substring(eq + 1).trim()
        if (value.isEmpty()) return
        when (key) {
            "inputstream.adaptive.license_type" -> attrs["kodiprop-license-type"] = value
            "inputstream.adaptive.license_key" -> attrs["kodiprop-license-key"] = value
        }
    }

    fun readM3uHeaderEpgUrls(text: String, baseUrl: String? = null): List<String> {
        val stripped = text.removePrefix("\uFEFF")
        val nl = stripped.indexOfAny(charArrayOf('\r', '\n'))
        val header = (if (nl >= 0) stripped.substring(0, nl) else stripped).trim()
        if (!EXTM3U_HEADER_RE.containsMatchIn(header)) return emptyList()
        val urls = ArrayList<String>()
        for (name in EPG_HEADER_ATTRS) {
            val re = Regex("(?:^|\\s)$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
            for (m in re.findAll(header)) {
                val rawList = m.groupValues[1].ifEmpty { m.groupValues[2] }
                for (raw in rawList.split(',')) {
                    val url = resolveHttpUrl(raw.trim(), baseUrl)
                    if (url != null && url !in urls) urls.add(url)
                }
            }
        }
        return urls
    }

    private fun resolveHttpUrl(value: String, baseUrl: String?): String? {
        if (value.isEmpty()) return null
        return try {
            val resolved = if (!baseUrl.isNullOrBlank()) {
                URL(URL(baseUrl), value)
            } else {
                URL(value)
            }
            val proto = resolved.protocol.lowercase(Locale.ROOT)
            if (proto == "http" || proto == "https") resolved.toString() else null
        } catch (_: Throwable) {
            null
        }
    }

    fun deriveEpgFromGetPhp(playlistUrl: String): String? = deriveEpgUrls(playlistUrl).firstOrNull()

    fun deriveEpgUrls(playlistUrl: String): List<String> {
        return try {
            val uri = URI(playlistUrl)
            val path = uri.path ?: return emptyList()
            val isXtream = path.endsWith("get.php", ignoreCase = true) || path.endsWith("player_api.php", ignoreCase = true)
            if (!isXtream) return emptyList()
            val params = parseQueryParams(uri.rawQuery)
            val username = params["username"]?.takeIf { it.isNotEmpty() } ?: return emptyList()
            val password = params["password"]?.takeIf { it.isNotEmpty() } ?: return emptyList()
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            val base = "${uri.scheme}://${uri.host}$portPart"
            val u = URLEncoder.encode(username, "UTF-8")
            val p = URLEncoder.encode(password, "UTF-8")
            listOf(
                "$base/xmltv.php?username=$u&password=$p",
                "$base/get.php?username=$u&password=$p&type=epg",
            )
        } catch (_: Throwable) {
            emptyList()
        }
    }

    internal fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            if (eq < 0) continue
            val k = safeDecode(pair.substring(0, eq))
            val v = safeDecode(pair.substring(eq + 1))
            if (!out.containsKey(k)) out[k] = v
        }
        return out
    }
}
