// Mirrors PC src/lib/iptv/xtream.ts, xtream-batches.ts, xtream-short-epg.ts,
// playlist-entry.ts, ingest/detect.ts, ingest/xtream-creds.ts, and ingest/load.ts.
package app.harbor.android.data.iptv

import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

internal data class XtreamCreds(
    val base: String,
    val username: String,
    val password: String,
)

internal data class XtreamServerCaps(
    val allowedFormats: List<String>,
    val streamBase: String,
)

internal class XtreamAuthError(message: String) : IOException(message)
internal class XtreamEmptyError(message: String) : IOException(message)

internal data class BatchProgress(val processed: Int, val total: Int)

internal sealed interface ProviderShape {
    data class Xtream(val creds: XtreamCreds) : ProviderShape
    data class M3uShape(val url: String, val middleware: Boolean) : ProviderShape
    data class Epg(val url: String) : ProviderShape
    data class Invalid(val reason: String) : ProviderShape
}

internal object Xtream {
    private const val XTREAM_UA = "IPTVSmartersPro/3.1.5"
    private const val M3U_UA = "VLC/3.0.20 LibVLC/3.0.20"
    private const val M3U_ACCEPT = "audio/x-mpegurl, application/x-mpegURL, application/octet-stream, */*"
    private const val CONNECT_TIMEOUT_S = 30
    private const val SHORT_EPG_MAX_CHANNELS = 120

    private val XTREAM_PATH_RE = Regex("get\\.php$|player_api\\.php$", RegexOption.IGNORE_CASE)
    private val HTTP_SCHEME_RE = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val TRAILING_SLASHES_RE = Regex("/+$")
    private val BASE64_RE = Regex("^[A-Za-z0-9+/]+={0,2}$")
    private val STREAM_ID_RE = Regex("::xt::(\\d+)$")
    private val MIDDLEWARE_PATH_RE = Regex("/(iptv|m3u|playlist|xmltv|threadfin|xteve)\\b", RegexOption.IGNORE_CASE)
    private val RAW_M3U_RE = Regex("\\.m3u8?(\\?|$)", RegexOption.IGNORE_CASE)
    private val MIDDLEWARE_CANDIDATES = listOf("/iptv/m3u", "/m3u", "/playlist.m3u", "/get.php?type=m3u_plus")

    private val BASE64_DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (c in 'A'..'Z') this[c.code] = c - 'A'
        for (c in 'a'..'z') this[c.code] = c - 'a' + 26
        for (c in '0'..'9') this[c.code] = c - '0' + 52
        this['+'.code] = 62
        this['/'.code] = 63
    }

    fun decodeBase64(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val raw = s.trim()
        if (raw.length % 4 != 0 || !BASE64_RE.matches(raw)) return raw
        val bytes = decodeBase64Bytes(raw) ?: return raw
        val decoded = try {
            val dec = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            dec.decode(ByteBuffer.wrap(bytes)).toString().trim()
        } catch (_: Throwable) {
            return raw
        }
        if (decoded.isEmpty() || hasControlChars(decoded)) return raw
        return decoded
    }

    private fun decodeBase64Bytes(raw: String): ByteArray? {
        val len = raw.length
        if (len == 0) return ByteArray(0)
        val pad = when {
            raw.endsWith("==") -> 2
            raw.endsWith("=") -> 1
            else -> 0
        }
        val outLen = (len / 4) * 3 - pad
        if (outLen <= 0) return null
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < len) {
            val c0 = raw[i].code
            val c1 = raw[i + 1].code
            val c2 = raw[i + 2].code
            val c3 = raw[i + 3].code
            val v0 = if (c0 < 128) BASE64_DECODE_TABLE[c0] else -1
            val v1 = if (c1 < 128) BASE64_DECODE_TABLE[c1] else -1
            val v2 = if (c2 == '='.code) 0 else if (c2 < 128) BASE64_DECODE_TABLE[c2] else -1
            val v3 = if (c3 == '='.code) 0 else if (c3 < 128) BASE64_DECODE_TABLE[c3] else -1
            if (v0 < 0 || v1 < 0 || v2 < 0 || v3 < 0) return null
            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out[outIdx++] = ((triple shr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple shr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun hasControlChars(s: String): Boolean {
        for (ch in s) {
            val c = ch.code
            if (c < 0x20 && c != 0x09 && c != 0x0a && c != 0x0d) return true
        }
        return false
    }

    /** Mirrors PC src/lib/iptv/xtream-batches.ts */
    suspend fun <T, R> processInBatches(
        values: List<T>,
        batchSize: Int,
        map: (T, Int) -> R?,
        onBatch: ((List<R>, BatchProgress) -> Boolean)? = null,
        yieldControl: suspend () -> Unit = { yield() },
    ): List<R> {
        val size = maxOf(1, batchSize)
        val result = ArrayList<R>(values.size)
        var start = 0
        while (start < values.size) {
            val end = minOf(start + size, values.size)
            val batch = ArrayList<R>(end - start)
            for (index in start until end) {
                val mapped = map(values[index], index) ?: continue
                batch.add(mapped)
                result.add(mapped)
            }
            val keepGoing = onBatch?.invoke(batch, BatchProgress(end, values.size)) ?: true
            if (!keepGoing) break
            if (end < values.size) yieldControl()
            start = end
        }
        return result
    }

    fun parseXtreamUrl(url: String): XtreamCreds? {
        return try {
            val uri = URI(url)
            val path = uri.path ?: return null
            if (!XTREAM_PATH_RE.containsMatchIn(path)) return null
            val params = M3u.parseQueryParams(uri.rawQuery)
            val username = params["username"]?.takeIf { it.isNotEmpty() } ?: return null
            val password = params["password"]?.takeIf { it.isNotEmpty() } ?: return null
            val host = uri.host ?: return null
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            XtreamCreds("${uri.scheme}://$host$portPart", username, password)
        } catch (_: Throwable) {
            null
        }
    }

    fun credsFromServer(server: String, username: String, password: String): XtreamCreds? {
        val trimmed = server.trim().replace(TRAILING_SLASHES_RE, "")
        if (!HTTP_SCHEME_RE.containsMatchIn(trimmed)) return null
        val u = username.trim()
        val p = password.trim()
        if (u.isEmpty() || p.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            val host = uri.host ?: return null
            val portPart = if (uri.port != -1) ":${uri.port}" else ""
            XtreamCreds("${uri.scheme}://$host$portPart", u, p)
        } catch (_: Throwable) {
            null
        }
    }

    fun credsFromSource(src: PlaylistSource): XtreamCreds? {
        src.xtream?.let { xt ->
            credsFromServer(xt.server, xt.username, xt.password)?.let { return it }
        }
        return parseXtreamUrl(src.url)
    }

    fun buildXtreamUrls(server: String, username: String, password: String): Pair<String, String> {
        val base = server.trim().replace(TRAILING_SLASHES_RE, "")
        val u = URLEncoder.encode(username, "UTF-8")
        val p = URLEncoder.encode(password, "UTF-8")
        return "$base/get.php?username=$u&password=$p&type=m3u_plus&output=ts" to
            "$base/xmltv.php?username=$u&password=$p"
    }

    fun materializePlaylistEntry(id: String, form: PlaylistForm): PlaylistSource = when (form.kind) {
        PlaylistKind.Xtream -> {
            val (m3u, epg) = buildXtreamUrls(form.server, form.username, form.password)
            PlaylistSource(
                id = id,
                name = form.name,
                url = m3u,
                epgUrl = epg,
                kind = PlaylistKind.Xtream,
                xtream = XtreamLogin(
                    server = form.server.trim().replace(TRAILING_SLASHES_RE, ""),
                    username = form.username,
                    password = form.password,
                ),
            )
        }
        PlaylistKind.Epg -> PlaylistSource(
            id = id,
            name = form.name,
            url = "",
            epgUrl = form.epgUrl,
            kind = PlaylistKind.Epg,
        )
        PlaylistKind.M3u -> PlaylistSource(
            id = id,
            name = form.name,
            url = form.url,
            epgUrl = form.epgUrl.takeIf { it.isNotBlank() },
            kind = PlaylistKind.M3u,
        )
    }

    fun newPlaylistId(): String = "pl-${System.currentTimeMillis()}-${(0..999).random()}"

    fun apiUrl(creds: XtreamCreds, action: String, extra: Map<String, String> = emptyMap()): String {
        val params = LinkedHashMap<String, String>()
        params["username"] = creds.username
        params["password"] = creds.password
        params["action"] = action
        params.putAll(extra)
        val qs = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "${creds.base}/player_api.php?$qs"
    }

    private fun userInfoUrl(creds: XtreamCreds): String {
        val u = URLEncoder.encode(creds.username, "UTF-8")
        val p = URLEncoder.encode(creds.password, "UTF-8")
        return "${creds.base}/player_api.php?username=$u&password=$p"
    }

    fun buildLiveStreamUrl(
        creds: XtreamCreds,
        streamId: Long,
        container: String = "ts",
        streamBase: String? = null,
    ): String {
        val base = streamBase ?: creds.base
        val u = URLEncoder.encode(creds.username, "UTF-8")
        val p = URLEncoder.encode(creds.password, "UTF-8")
        return "$base/live/$u/$p/$streamId.$container"
    }

    internal fun parseJsonStrict(text: String): JsonElement {
        val head = text.take(64).trimStart().lowercase(Locale.ROOT)
        if (head.startsWith("<!doctype") || head.startsWith("<html") || head.startsWith("<?xml")) {
            throw XtreamAuthError(
                "Provider returned a webpage instead of data. The account may be expired, or this is not an Xtream server.",
            )
        }
        return try {
            Net.json.parseToJsonElement(text)
        } catch (_: Throwable) {
            throw XtreamAuthError(
                "Provider returned a non-JSON response. The account may be expired, or this is not an Xtream server.",
            )
        }
    }

    private suspend fun fetchJson(url: String): JsonElement {
        val text = BoundedResponse.fetchStream(
            url = url,
            userAgent = XTREAM_UA,
            accept = "application/json, */*",
        ) { stream, checkCancelled ->
            checkCancelled()
            stream.bufferedReader(Charsets.UTF_8).readText()
        }
        currentCoroutineContext().ensureActive()
        return withContext(Dispatchers.Default) { parseJsonStrict(text) }
    }

    private fun deriveStreamBase(creds: XtreamCreds, serverInfo: JsonObject?): String {
        val proto = (serverInfo?.get("server_protocol") as? JsonPrimitive)?.contentOrNull?.lowercase(Locale.ROOT)
        if (proto == "https") {
            return try {
                val host = URI(creds.base).host ?: return creds.base
                val port = ((serverInfo["https_port"] as? JsonPrimitive)?.contentOrNull
                    ?: (serverInfo["port"] as? JsonPrimitive)?.contentOrNull
                    ?: "").trim()
                if (port.isNotEmpty()) "https://$host:$port" else "https://$host"
            } catch (_: Throwable) {
                creds.base
            }
        }
        return creds.base
    }

    private fun pickContainer(pref: String, allowed: List<String>): String {
        if (allowed.isEmpty()) return pref
        if (pref in allowed) return pref
        if ("ts" in allowed) return "ts"
        if ("m3u8" in allowed) return "m3u8"
        return pref
    }

    suspend fun fetchUserInfo(creds: XtreamCreds): XtreamServerCaps {
        val raw = fetchJson(userInfoUrl(creds)) as? JsonObject
        val info = raw?.get("user_info") as? JsonObject
            ?: throw XtreamAuthError("Xtream login did not return account info. Check the server URL.")
        val auth = (info["auth"] as? JsonPrimitive)?.intOrNull
        if (auth == 0) {
            throw XtreamAuthError(
                "Xtream rejected these credentials (auth failed). Check the server URL, username, and password.",
            )
        }
        val status = (info["status"] as? JsonPrimitive)?.contentOrNull?.lowercase(Locale.ROOT).orEmpty()
        when (status) {
            "expired" -> throw XtreamAuthError("This Xtream account is expired.")
            "banned" -> throw XtreamAuthError("This Xtream account is banned by the provider.")
            "disabled" -> throw XtreamAuthError("This Xtream account is disabled by the provider.")
        }
        val allowedFormats = (info["allowed_output_formats"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.lowercase(Locale.ROOT) }
            .orEmpty()
        val serverInfo = raw["server_info"] as? JsonObject
        return XtreamServerCaps(allowedFormats, deriveStreamBase(creds, serverInfo))
    }

    internal fun parseLiveChannelsFromJson(
        creds: XtreamCreds,
        baseId: String,
        categoriesRaw: JsonElement,
        streamsRaw: JsonElement,
        container: String = "ts",
        caps: XtreamServerCaps? = null,
    ): List<IptvChannel> {
        val resolvedContainer = pickContainer(container, caps?.allowedFormats.orEmpty())
        val streamBase = caps?.streamBase ?: creds.base
        val categoryName = HashMap<String, String>()
        if (categoriesRaw is JsonArray) {
            for (el in categoriesRaw) {
                val obj = el as? JsonObject ?: continue
                val id = (obj["category_id"] as? JsonPrimitive)?.contentOrNull ?: continue
                val name = (obj["category_name"] as? JsonPrimitive)?.contentOrNull ?: ""
                categoryName[id] = name
            }
        }
        val streams = streamsRaw as? JsonArray ?: return emptyList()
        val out = ArrayList<IptvChannel>(streams.size)
        for (el in streams) {
            val s = el as? JsonObject ?: continue
            liveChannel(creds, baseId, s, categoryName, resolvedContainer, streamBase)?.let(out::add)
        }
        return out
    }

    suspend fun fetchLiveChannels(
        creds: XtreamCreds,
        baseId: String,
        container: String = "ts",
        caps: XtreamServerCaps? = null,
        onProgress: (List<IptvChannel>) -> Unit = {},
    ): List<IptvChannel> = coroutineScope {
        val catDeferred = async { fetchJson(apiUrl(creds, "get_live_categories")) }
        val categoriesRaw = catDeferred.await()

        withContext(Dispatchers.Default) {
            val resolvedContainer = pickContainer(container, caps?.allowedFormats.orEmpty())
            val streamBase = caps?.streamBase ?: creds.base
            val categoryName = HashMap<String, String>()
            if (categoriesRaw is JsonArray) {
                for (el in categoriesRaw) {
                    val obj = el as? JsonObject ?: continue
                    val id = (obj["category_id"] as? JsonPrimitive)?.contentOrNull ?: continue
                    categoryName[id] = (obj["category_name"] as? JsonPrimitive)?.contentOrNull ?: ""
                }
            }
            // Read one channel at a time: a provider's whole list as one JSON tree is far more than a TV box has room for.
            val out = ArrayList<IptvChannel>()
            var publishedAt = 0L
            BoundedResponse.fetchStream(url = apiUrl(creds, "get_live_streams"), userAgent = XTREAM_UA, accept = "application/json, */*") { stream, checkCancelled ->
                eachObject(stream) { row ->
                    liveChannel(creds, baseId, row, categoryName, resolvedContainer, streamBase)?.let(out::add)
                    if (out.size > 0 && out.size % 512 == 0) {
                        checkCancelled()
                        val now = System.currentTimeMillis()
                        if (now - publishedAt >= 750L) {
                            publishedAt = now
                            onProgress(ArrayList(out))
                        }
                    }
                }
            }
            out
        }
    }

    /** Each object of a JSON array, as it arrives. Anything but an array gets PC's explanation of what came back. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    internal fun eachObject(stream: java.io.InputStream, row: (JsonObject) -> Unit) {
        val input = java.io.BufferedInputStream(stream, 64 * 1024)
        input.mark(4096)
        var first = input.read()
        var skipped = 1
        while (first != -1 && skipped < 4096 && (first.toChar().isWhitespace() || first == 0xEF || first == 0xBB || first == 0xBF)) { first = input.read(); skipped++ }
        if (first != '['.code) {
            input.reset()
            // Throws for a web page; an object (some servers answer {} for "none") is simply no channels.
            parseJsonStrict(input.bufferedReader(Charsets.UTF_8).readText())
            return
        }
        input.reset()
        repeat(skipped - 1) { input.read() }
        try {
            Net.json.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).forEach { (it as? JsonObject)?.let(row) }
        } catch (e: kotlinx.serialization.SerializationException) {
            throw IOException("The provider's channel list was cut short or damaged. Try again.", e)
        }
    }

    private fun liveChannel(
        creds: XtreamCreds, baseId: String, s: JsonObject, categoryName: Map<String, String>, container: String, streamBase: String,
    ): IptvChannel? {
        val streamId = (s["stream_id"] as? JsonPrimitive)?.longOrNull ?: return null
        val attrs = LinkedHashMap<String, String>()
        if (((s["tv_archive"] as? JsonPrimitive)?.intOrNull ?: 0) > 0) {
            attrs["catchup"] = "xtream"
            val days = (s["tv_archive_duration"] as? JsonPrimitive)?.doubleOrNull
            if (days != null && days.isFinite() && days > 0) attrs["catchup-days"] = if (days % 1.0 == 0.0) days.toLong().toString() else days.toString()
        }
        return IptvChannel(
            id = "$baseId::xt::$streamId",
            tvgId = (s["epg_channel_id"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null },
            name = decodeBase64((s["name"] as? JsonPrimitive)?.contentOrNull?.trim()).ifEmpty { "Stream $streamId" },
            logo = (s["stream_icon"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null },
            group = (s["category_id"] as? JsonPrimitive)?.contentOrNull?.let { categoryName[it] },
            url = buildLiveStreamUrl(creds, streamId, container, streamBase),
            attrs = if (attrs.isEmpty()) emptyMap() else attrs,
        )
    }

    suspend fun fetchShortEpg(creds: XtreamCreds, streamId: String): List<EpgProgram> {
        val raw = try {
            fetchJson(apiUrl(creds, "get_short_epg", mapOf("stream_id" to streamId, "limit" to "8")))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return emptyList()
        }
        val listings = (raw as? JsonObject)?.get("epg_listings") as? JsonArray ?: return emptyList()
        val out = ArrayList<EpgProgram>(listings.size)
        for (el in listings) {
            val row = el as? JsonObject ?: continue
            val startSec = (row["start_timestamp"] as? JsonPrimitive)?.doubleOrNull ?: continue
            val endSec = (row["stop_timestamp"] as? JsonPrimitive)?.doubleOrNull ?: continue
            val startMs = (startSec * 1000.0).toLong()
            val endMs = (endSec * 1000.0).toLong()
            if (endMs <= startMs) continue
            val title = decodeBase64((row["title"] as? JsonPrimitive)?.contentOrNull).ifEmpty { "Untitled" }
            val desc = decodeBase64((row["description"] as? JsonPrimitive)?.contentOrNull).ifEmpty { null }
            out.add(
                EpgProgram(
                    channelTvgId = streamId,
                    title = title,
                    description = desc,
                    startMs = startMs,
                    endMs = endMs,
                    category = null,
                    iconUrl = null,
                ),
            )
        }
        return out
    }

    suspend fun hydrateShortEpg(
        source: PlaylistSource,
        channels: List<IptvChannel>,
        base: EpgIndex?,
    ): EpgIndex? {
        val creds = if (source.kind == PlaylistKind.Xtream) credsFromSource(source) else null
        if (creds == null) return base
        val subset = channels.take(SHORT_EPG_MAX_CHANNELS)
        if (subset.isEmpty()) return base
        val byChannel = LinkedHashMap<String, List<EpgProgram>>(base?.byChannel.orEmpty())
        var added = false
        for (ch in subset) {
            currentCoroutineContext().ensureActive()
            val key = ch.tvgId?.takeIf { it.isNotEmpty() } ?: ch.id
            if (!byChannel[key].isNullOrEmpty()) continue
            val streamId = STREAM_ID_RE.find(ch.id)?.groupValues?.get(1) ?: continue
            val rows = fetchShortEpg(creds, streamId)
            if (rows.isEmpty()) continue
            byChannel[key] = rows.map { it.copy(channelTvgId = key) }.sortedBy { it.startMs }
            added = true
        }
        if (!added) return base
        return EpgIndex(
            byChannel = byChannel,
            channelMeta = base?.channelMeta.orEmpty(),
            fetchedAt = System.currentTimeMillis(),
        )
    }

    // ---- ingest/detect.ts & ingest/load.ts ----

    fun detectProviderShape(src: PlaylistSource): ProviderShape {
        if (src.kind == PlaylistKind.Epg) {
            val url = (src.epgUrl ?: src.url).trim()
            if (url.isEmpty()) return ProviderShape.Invalid("EPG source has no URL.")
            return ProviderShape.Epg(url)
        }
        val creds = credsFromSource(src)
        if (creds != null || src.kind == PlaylistKind.Xtream) {
            if (creds != null) return ProviderShape.Xtream(creds)
            return ProviderShape.Invalid(
                "Xtream credentials are incomplete. Check the server URL, username, and password.",
            )
        }
        val url = src.url.trim()
        if (url.isEmpty()) return ProviderShape.Invalid("Playlist source has no URL.")
        if (!HTTP_SCHEME_RE.containsMatchIn(url)) {
            return ProviderShape.Invalid(
                "That does not look like a playlist URL. Use an http(s) M3U link or Xtream server.",
            )
        }
        return ProviderShape.M3uShape(url, isMiddlewareUrl(url))
    }

    private fun isMiddlewareUrl(url: String): Boolean {
        return try {
            val uri = URI(url)
            val path = uri.path ?: ""
            if (RAW_M3U_RE.containsMatchIn(path)) return false
            if (MIDDLEWARE_PATH_RE.containsMatchIn(path)) return true
            val isBareHost = path == "/" || path.isEmpty()
            isBareHost && uri.rawQuery.isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun shapePlaylist(src: PlaylistSource, channels: List<IptvChannel>): IptvPlaylist {
        val cleaned = M3u.filterChannelsForDisplay(channels)
        val groups = cleaned.mapNotNull { it.group?.takeIf { g -> g.isNotEmpty() } }
            .distinct()
            .sorted()
        return IptvPlaylist(
            id = src.id,
            name = src.name,
            url = src.url,
            epgUrl = src.epgUrl,
            channels = cleaned,
            fetchedAt = System.currentTimeMillis(),
            groups = groups,
        )
    }

    fun httpErrorMessage(status: Int, statusText: String): String = when (status) {
        401 -> "HTTP 401: bad username or password. Check the URL credentials with your provider."
        403 -> "HTTP 403: your IP or device is blocked from this playlist. Some providers geo-restrict or device-limit accounts."
        404 -> "HTTP 404: playlist URL not found on this server. Check the URL for typos."
        429 -> "HTTP 429: provider is rate-limiting your account. Wait a minute and try again."
        503 -> "HTTP 503: provider is refusing service right now. Most common cause: account is at its max-connections limit (other devices/players still logged in). Close other sessions, or contact your provider if the credentials are valid."
        else -> "HTTP $status $statusText"
    }

    fun networkErrorMessage(e: Throwable): String {
        val raw = IptvLogic.redact(e.message ?: e.toString())
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.contains("cancel") || lower.contains("abort") ->
                "Server did not respond (gave up after ${CONNECT_TIMEOUT_S}s). The provider may be rate-limiting your IP or down."
            lower.contains("dns") || lower.contains("resolve") || lower.contains("unknownhost") ->
                "Could not resolve playlist hostname. Check the URL for typos."
            lower.contains("connection refused") || lower.contains("refused") ->
                "Playlist server refused the connection."
            lower.contains("reset") ->
                "Playlist server reset the connection. Some providers reject generic clients; try with their official app to confirm credentials work."
            else -> "Network error: $raw"
        }
    }

    private suspend fun fetchAndParseM3u(
        url: String,
        baseId: String,
        onProgress: (List<IptvChannel>) -> Unit,
    ): M3uStreamResult {
        return try {
            BoundedResponse.fetchStream(
                url = url,
                userAgent = M3U_UA,
                accept = M3U_ACCEPT,
                httpError = ::httpErrorMessage,
            ) { stream, checkCancelled ->
                val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32 * 1024)
                M3u.parseM3uStream(reader, baseId, baseUrl = url, onProgress = onProgress, checkCancelled = checkCancelled)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BoundedTimeoutException) {
            throw e
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            if (msg.startsWith("HTTP ") || msg.contains("MB limit") || msg.contains("empty body")) throw e
            throw IOException(networkErrorMessage(e), e)
        }
    }

    suspend fun loadFromShape(
        src: PlaylistSource,
        shape: ProviderShape,
        onProgress: (List<IptvChannel>) -> Unit = {},
    ): IptvPlaylist {
        currentCoroutineContext().ensureActive()
        return when (shape) {
            is ProviderShape.Invalid -> throw IOException(shape.reason)
            is ProviderShape.Epg -> shapePlaylist(src.copy(url = shape.url), emptyList())
            is ProviderShape.Xtream -> {
                val caps = fetchUserInfo(shape.creds)
                val live = fetchLiveChannels(shape.creds, src.id, "ts", caps, onProgress)
                if (live.isEmpty()) {
                    throw XtreamEmptyError(
                        "Logged in to the Xtream server, but it returned no live channels. The account may have no active package.",
                    )
                }
                shapePlaylist(src, live)
            }
            is ProviderShape.M3uShape -> {
                val primary = fetchAndParseM3u(shape.url, src.id, onProgress)
                if (primary.isM3u) {
                    if (primary.channels.isEmpty()) throw IOException("Playlist parsed but contained no channels.")
                    val adopted = if (src.epgUrl.isNullOrBlank() && primary.headerEpgUrls.isNotEmpty()) {
                        src.copy(epgUrl = primary.headerEpgUrls.first())
                    } else src
                    return shapePlaylist(adopted, primary.channels).copy(guides = primary.headerEpgUrls)
                }
                if (shape.middleware) {
                    val origin = try {
                        val u = URI(shape.url)
                        val portPart = if (u.port != -1) ":${u.port}" else ""
                        "${u.scheme}://${u.host}$portPart"
                    } catch (_: Throwable) {
                        null
                    }
                    if (origin != null) {
                        for (path in MIDDLEWARE_CANDIDATES) {
                            currentCoroutineContext().ensureActive()
                            val candidate = origin + path
                            if (candidate == shape.url) continue
                            val probed = try {
                                fetchAndParseM3u(candidate, src.id, onProgress)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                continue
                            }
                            if (probed.isM3u) {
                                if (probed.channels.isEmpty()) throw IOException("Playlist parsed but contained no channels.")
                                val adopted = src.copy(
                                    url = candidate,
                                    epgUrl = src.epgUrl?.takeIf { it.isNotBlank() } ?: probed.headerEpgUrls.firstOrNull(),
                                )
                                return shapePlaylist(adopted, probed.channels).copy(guides = probed.headerEpgUrls)
                            }
                        }
                    }
                }
                val preview = IptvLogic.redact(primary.headPreview.ifEmpty { "(empty)" })
                throw IOException("Server response was not an M3U playlist. Got: $preview")
            }
        }
    }
}
