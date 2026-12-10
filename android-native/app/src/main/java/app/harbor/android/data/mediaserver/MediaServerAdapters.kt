package app.harbor.android.data.mediaserver

import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Mirrors PC `src/lib/media-server/jellyfin-emby.ts`, `plex.ts`, `plex-auth.ts`, and `sync.ts`.
 */
interface MediaServerAdapter {
    val provider: MediaServerProvider
    suspend fun libraries(connection: MediaServerConnection, token: String): List<MediaServerLibrary>
    suspend fun collections(connection: MediaServerConnection, token: String): List<MediaServerCollection>
    suspend fun collectionItemIds(connection: MediaServerConnection, token: String, collectionId: String): List<String>
    suspend fun synchronize(connection: MediaServerConnection, token: String, library: MediaServerLibrary, cursor: String? = null): SyncPage
    suspend fun playback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        versionId: String? = null,
        quality: MediaServerQuality = connection.preferredQuality,
        startPositionMs: Long = 0L,
    ): MediaServerPlayback
    suspend fun reportProgress(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        positionMs: Long,
        paused: Boolean = false,
    )
    suspend fun stopPlayback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        playbackSessionId: String,
        positionMs: Long = 0L,
    )
    suspend fun setWatched(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        watched: Boolean,
    )
}

fun mediaServerAdapter(connection: MediaServerConnection): MediaServerAdapter =
    when (connection.provider) {
        MediaServerProvider.Plex -> PlexAdapter(connection.origin)
        MediaServerProvider.Jellyfin, MediaServerProvider.Emby -> JellyfinEmbyAdapter(connection.provider, connection.origin)
    }

private val serverClient = Net.client.newBuilder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun resolveUrl(origin: String, path: String): String {
    val base = normalizeServerOrigin(origin)
    return if (path.startsWith("http://") || path.startsWith("https://")) path
    else try {
        URI("$base/").resolve(path.trimStart('/')).toString()
    } catch (_: Exception) {
        "$base/${path.trimStart('/')}"
    }
}

private suspend fun serverRequest(
    origin: String,
    path: String,
    method: String = "GET",
    headers: Map<String, String> = emptyMap(),
    body: String? = null,
): JsonElement {
    val url = resolveUrl(origin, path)
    val builder = Request.Builder().url(url).header("User-Agent", Net.USER_AGENT)
    headers.forEach { (k, v) -> builder.header(k, v) }
    when (method.uppercase()) {
        "POST" -> builder.post((body ?: "").toRequestBody(jsonMediaType))
        "DELETE" -> builder.delete()
        else -> builder.get()
    }
    val text = serverClient.newCall(builder.build()).await { response ->
        val raw = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IOException("Server returned HTTP ${response.code}: ${raw.take(160)}")
        raw
    }
    return if (text.isBlank()) JsonObject(emptyMap()) else Net.parseElement(text)
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.intVal(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
private fun JsonObject.longVal(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.arr(key: String): List<JsonObject> = (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private val resolutionRegex = Regex("(?:^|[^0-9a-z])(2160p|1440p|1080p|1080i|720p|576p|480p|360p|240p|4k|8k|uhd)(?:[^0-9a-z]|$)", RegexOption.IGNORE_CASE)

private fun resolutionLabel(name: String?, height: Int?): String? {
    val match = name?.let { resolutionRegex.find(it)?.groupValues?.getOrNull(1)?.lowercase() }
    if (match != null) {
        return when (match) {
            "4k", "uhd" -> "2160p"
            "8k" -> "4320p"
            else -> match
        }
    }
    return height?.let { "${it}p" }
}

// ---------------- Jellyfin / Emby ----------------

class JellyfinEmbyAdapter(
    override val provider: MediaServerProvider,
    origin: String,
) : MediaServerAdapter {
    private val origin = normalizeServerOrigin(origin)

    private fun headers(token: String? = null): Map<String, String> {
        val authValue = "MediaBrowser Client=\"Harbor\", Device=\"Harbor Android\", DeviceId=\"harbor\", Version=\"1\"" +
            (if (!token.isNullOrBlank()) ", Token=\"$token\"" else "")
        return if (provider == MediaServerProvider.Emby) {
            mapOf("Accept" to "application/json", "X-Emby-Authorization" to authValue)
        } else {
            mapOf("Accept" to "application/json", "Authorization" to authValue)
        }
    }

    private fun playbackHeaders(token: String?): Map<String, String> {
        if (token.isNullOrBlank()) return emptyMap()
        return if (provider == MediaServerProvider.Emby) {
            mapOf("X-Emby-Token" to token)
        } else {
            mapOf("Authorization" to "MediaBrowser Token=\"$token\"")
        }
    }

    suspend fun authenticate(username: String, password: String): AuthResult {
        val payload = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val resp = serverRequest(origin, "/Users/AuthenticateByName", method = "POST", headers = headers(), body = payload).jsonObject
        val user = resp.obj("User")
        val userId = user?.str("Id") ?: throw IOException("Authentication succeeded without a user ID.")
        val userName = user.str("Name") ?: username
        val token = resp.str("AccessToken") ?: throw IOException("Authentication succeeded without an access token.")
        return AuthResult(userId = userId, userName = userName, token = token)
    }

    override suspend fun libraries(connection: MediaServerConnection, token: String): List<MediaServerLibrary> {
        val resp = serverRequest(connection.origin, "/Users/${enc(connection.userId)}/Views", headers = headers(token)).jsonObject
        return resp.arr("Items").mapNotNull { x ->
            val id = x.str("Id") ?: return@mapNotNull null
            val name = x.str("Name") ?: return@mapNotNull null
            val colType = x.str("CollectionType")
            val kind = when (colType) {
                "movies" -> "movie"
                "tvshows" -> "series"
                else -> "mixed"
            }
            MediaServerLibrary(id = id, connectionId = connection.id, name = name, kind = kind, enabled = true)
        }
    }

    override suspend fun collections(connection: MediaServerConnection, token: String): List<MediaServerCollection> {
        val path = "/Users/${enc(connection.userId)}/Items?Recursive=true&IncludeItemTypes=BoxSet&Fields=ChildCount,ImageTags&SortBy=SortName"
        val resp = serverRequest(connection.origin, path, headers = headers(token)).jsonObject
        return resp.arr("Items").mapNotNull { x ->
            val id = x.str("Id") ?: return@mapNotNull null
            val tag = x.obj("ImageTags")?.str("Primary")
            MediaServerCollection(
                id = id,
                connectionId = connection.id,
                name = x.str("Name") ?: "Untitled",
                childCount = x.intVal("ChildCount"),
                posterPath = tag?.let { "Items/$id/Images/Primary?tag=${enc(it)}&maxHeight=600&quality=90" },
            )
        }
    }

    override suspend fun collectionItemIds(connection: MediaServerConnection, token: String, collectionId: String): List<String> {
        val ids = mutableListOf<String>()
        var start = 0
        while (true) {
            val path = "/Users/${enc(connection.userId)}/Items?ParentId=${enc(collectionId)}&Recursive=false&IncludeItemTypes=Movie,Series&CollapseBoxSetItems=false&StartIndex=$start&Limit=500"
            val resp = serverRequest(connection.origin, path, headers = headers(token)).jsonObject
            val raw = resp.arr("Items")
            ids.addAll(raw.mapNotNull { it.str("Id") })
            if (raw.size < 500) break
            start += raw.size
        }
        return ids
    }

    private fun normalize(connectionId: String, library: MediaServerLibrary, raw: JsonObject): MediaServerItem? {
        val kind = when (raw.str("Type")) {
            "Movie" -> MediaKind.Movie
            "Series" -> MediaKind.Series
            "Season" -> MediaKind.Season
            "Episode" -> MediaKind.Episode
            else -> return null
        }
        val id = raw.str("Id") ?: return null
        val ids = raw.obj("ProviderIds")
        val pathName = raw.str("Path")?.substringAfterLast('/')?.substringAfterLast('\\')
        val season = if (kind == MediaKind.Episode) raw.intVal("ParentIndexNumber") else null
        val episode = if (kind == MediaKind.Episode) raw.intVal("IndexNumber") else null
        val primaryTag = raw.obj("ImageTags")?.str("Primary")

        val versions = raw.arr("MediaSources").map { source ->
            val streams = source.arr("MediaStreams").ifEmpty { raw.arr("MediaStreams") }
            val video = streams.firstOrNull { it.str("Type") == "Video" }
            val audio = streams.firstOrNull { it.str("Type") == "Audio" }
            val videoRange = video?.str("VideoRangeType") ?: video?.str("VideoRange")
            val sourceFile = (source.str("Path") ?: pathName)?.substringAfterLast('/')?.substringAfterLast('\\')
            val subs = streams
                .filter { it.str("Type") == "Subtitle" && it["IsExternal"]?.jsonPrimitive?.contentOrNull != "false" }
                .map { s ->
                    val idx = s.intVal("Index")
                    MediaServerSubtitle(
                        id = idx?.toString() ?: UUID.randomUUID().toString(),
                        language = s.str("Language"),
                        title = s.str("DisplayTitle") ?: s.str("Title"),
                        url = s.str("DeliveryUrl"),
                        index = idx,
                        codec = s.str("Codec"),
                    )
                }
            MediaServerVersion(
                id = source.str("Id") ?: id,
                name = source.str("Name"),
                filename = sourceFile,
                container = source.str("Container"),
                videoCodec = video?.str("Codec"),
                audioCodec = audio?.str("Codec"),
                width = video?.intVal("Width"),
                height = video?.intVal("Height"),
                resolution = resolutionLabel(sourceFile, video?.intVal("Height")),
                hdr = videoRange?.takeIf { it.contains("hdr", ignoreCase = true) || it.contains("dovi", ignoreCase = true) },
                bitrateKbps = source.intVal("Bitrate")?.let { it / 1000 },
                sizeBytes = source.longVal("Size"),
                runtimeMs = source.longVal("RunTimeTicks")?.let { it / 10_000L },
                directPlayable = source["SupportsDirectPlay"]?.jsonPrimitive?.contentOrNull != "false",
                subtitles = subs,
            )
        }

        val userData = raw.obj("UserData")
        val progress = userData?.let {
            MediaServerProgress(
                positionMs = (it.longVal("PlaybackPositionTicks") ?: 0L) / 10_000L,
                durationMs = raw.longVal("RunTimeTicks")?.let { ticks -> ticks / 10_000L },
                played = it["Played"]?.jsonPrimitive?.contentOrNull == "true",
                updatedAt = it.str("LastPlayedDate")?.let { d -> runCatching { Instant.parse(d).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis(),
            )
        }

        return MediaServerItem(
            id = id,
            connectionId = connectionId,
            libraryId = library.id,
            libraryName = library.name,
            parentId = if (kind == MediaKind.Episode) raw.str("SeriesId") ?: raw.str("ParentId") else raw.str("ParentId"),
            kind = kind,
            title = raw.str("Name") ?: "Untitled",
            year = raw.intVal("ProductionYear"),
            identity = MediaIdentity(
                tmdbId = ids?.str("Tmdb")?.toIntOrNull(),
                imdbId = ids?.str("Imdb"),
                tvdbId = ids?.str("Tvdb")?.toIntOrNull(),
                season = season,
                episode = episode,
            ),
            versions = versions,
            posterPath = primaryTag?.let { "Items/$id/Images/Primary?tag=${enc(it)}&maxHeight=600&quality=90" },
            progress = progress,
            addedAt = raw.str("DateCreated")?.let { d -> runCatching { Instant.parse(d).toEpochMilli() }.getOrNull() },
            updatedAt = raw.str("DateLastSaved")?.let { d -> runCatching { Instant.parse(d).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis(),
        )
    }

    override suspend fun synchronize(
        connection: MediaServerConnection,
        token: String,
        library: MediaServerLibrary,
        cursor: String?,
    ): SyncPage {
        val start = cursor?.toIntOrNull() ?: 0
        val limit = 500
        val fields = "ProviderIds,MediaSources,RunTimeTicks,DateCreated,UserData,ParentId,SeriesId,IndexNumber,ParentIndexNumber,ProductionYear,Path,ImageTags"
        val path = "/Users/${enc(connection.userId)}/Items?ParentId=${enc(library.id)}&Recursive=true&IncludeItemTypes=Movie,Series,Season,Episode&CollapseBoxSetItems=false&Fields=${enc(fields)}&StartIndex=$start&Limit=$limit&SortBy=SortName"
        val resp = serverRequest(connection.origin, path, headers = headers(token)).jsonObject
        val raw = resp.arr("Items")
        val total = resp.intVal("TotalRecordCount") ?: (start + raw.size)
        val items = raw.mapNotNull { normalize(connection.id, library, it) }
        val nextCursor = if (raw.isNotEmpty() && start + raw.size < total) (start + raw.size).toString() else null
        return SyncPage(items = items, cursor = nextCursor, processed = minOf(total, start + raw.size), total = total)
    }

    override suspend fun playback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        versionId: String?,
        quality: MediaServerQuality,
        startPositionMs: Long,
    ): MediaServerPlayback {
        val version = item.versions.firstOrNull { it.id == versionId } ?: item.versions.firstOrNull()
            ?: throw IOException("No playable media version")
        val pbHeaders = playbackHeaders(token)
        val subtitles = version.subtitles.map { sub ->
            val rel = sub.url ?: "Videos/${enc(item.id)}/${enc(version.id)}/Subtitles/${sub.index ?: sub.id}/Stream.${enc(sub.codec ?: "srt")}"
            sub.copy(url = resolveUrl(connection.origin, rel))
        }
        val direct = version.directPlayable && connection.directPlay && versionFitsQuality(version, quality)
        if (direct) {
            return MediaServerPlayback(
                url = resolveUrl(connection.origin, "Videos/${enc(item.id)}/stream?Static=true&MediaSourceId=${enc(version.id)}"),
                protocol = "http",
                direct = true,
                versionId = version.id,
                headers = pbHeaders,
                subtitles = subtitles,
                effectiveQuality = quality,
            )
        }
        if (!connection.transcodeFallback) {
            throw IOException("Transcoding is disabled for this server. Choose Original quality.")
        }
        val sessionId = UUID.randomUUID().toString()
        val maxBitrate = ((quality.maxBitrateKbps ?: version.bitrateKbps ?: 100_000) * 1000L)
        val startTicks = startPositionMs.coerceAtLeast(0L) * 10_000L
        val body = buildJsonObject {
            put("UserId", connection.userId)
            put("MediaSourceId", version.id)
            put("MaxStreamingBitrate", maxBitrate)
            put("AutoOpenLiveStream", true)
            put("EnableDirectPlay", false)
            put("EnableDirectStream", false)
            put("EnableTranscoding", true)
            put("PlaySessionId", sessionId)
            putJsonObject("DeviceProfile") {
                put("Name", "Harbor")
                put("MaxStreamingBitrate", maxBitrate)
                put("MaxStaticBitrate", maxBitrate)
                putJsonArray("DirectPlayProfiles") {}
                putJsonArray("TranscodingProfiles") {
                    add(
                        buildJsonObject {
                            put("Container", "ts")
                            put("Type", "Video")
                            put("VideoCodec", "h264")
                            put("AudioCodec", "aac")
                            put("Protocol", "hls")
                            put("Context", "Streaming")
                            put("MaxAudioChannels", "8")
                            put("MinSegments", 1)
                            put("BreakOnNonKeyFrames", true)
                        },
                    )
                }
            }
        }.toString()

        val info = runCatching {
            serverRequest(
                connection.origin,
                "/Items/${enc(item.id)}/PlaybackInfo?UserId=${enc(connection.userId)}&StartTimeTicks=$startTicks",
                method = "POST",
                headers = headers(token),
                body = body,
            ).jsonObject
        }.getOrNull()

        val source = info?.arr("MediaSources")?.firstOrNull { it.str("Id") == version.id }
            ?: info?.arr("MediaSources")?.firstOrNull()
        val playSessionId = info?.str("PlaySessionId") ?: sessionId
        val transcodeRel = source?.str("TranscodingUrl")
        val url = if (!transcodeRel.isNullOrBlank()) {
            val resolved = resolveUrl(connection.origin, transcodeRel)
            if ("api_key=" !in resolved && token.isNotBlank()) {
                resolved + (if ('?' in resolved) "&" else "?") + "api_key=${enc(token)}"
            } else resolved
        } else {
            val videoBitrate = (maxBitrate - 192_000L).coerceAtLeast(1L)
            resolveUrl(
                connection.origin,
                "Videos/${enc(item.id)}/master.m3u8?MediaSourceId=${enc(version.id)}&VideoCodec=h264&AudioCodec=aac" +
                    "&MaxStreamingBitrate=$maxBitrate&VideoBitrate=$videoBitrate&AudioBitrate=192000" +
                    "&MaxWidth=${quality.maxWidth ?: 3840}&MaxHeight=${quality.maxHeight ?: 2160}" +
                    "&SegmentContainer=ts&MinSegments=1&BreakOnNonKeyFrames=true&PlaySessionId=${enc(playSessionId)}" +
                    "&StartTimeTicks=$startTicks&api_key=${enc(token)}",
            )
        }
        return MediaServerPlayback(
            url = url,
            protocol = "hls",
            direct = false,
            versionId = version.id,
            headers = pbHeaders,
            subtitles = subtitles,
            effectiveQuality = quality,
            playbackSessionId = playSessionId,
        )
    }

    override suspend fun reportProgress(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        positionMs: Long,
        paused: Boolean,
    ) {
        val payload = buildJsonObject {
            put("ItemId", item.id)
            put("PositionTicks", positionMs.coerceAtLeast(0L) * 10_000L)
            put("IsPaused", paused)
        }.toString()
        serverRequest(connection.origin, "/Sessions/Playing/Progress", method = "POST", headers = headers(token), body = payload)
    }

    override suspend fun stopPlayback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        playbackSessionId: String,
        positionMs: Long,
    ) {
        val payload = buildJsonObject {
            put("ItemId", item.id)
            item.versions.firstOrNull()?.id?.let { put("MediaSourceId", it) }
            put("PlaySessionId", playbackSessionId)
            put("PositionTicks", positionMs.coerceAtLeast(0L) * 10_000L)
        }.toString()
        serverRequest(connection.origin, "/Sessions/Playing/Stopped", method = "POST", headers = headers(token), body = payload)
    }

    override suspend fun setWatched(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        watched: Boolean,
    ) {
        serverRequest(
            connection.origin,
            "/Users/${enc(connection.userId)}/PlayedItems/${enc(item.id)}",
            method = if (watched) "POST" else "DELETE",
            headers = headers(token),
        )
    }
}

// ---------------- Plex ----------------

class PlexAdapter(origin: String) : MediaServerAdapter {
    override val provider = MediaServerProvider.Plex
    private val origin = normalizeServerOrigin(origin)

    private fun headers(token: String? = null, extra: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        put("Accept", "application/json")
        put("X-Plex-Product", "Harbor")
        put("X-Plex-Client-Identifier", "harbor")
        put("X-Plex-Version", "1")
        if (!token.isNullOrBlank()) put("X-Plex-Token", token)
        putAll(extra)
    }

    suspend fun authenticate(token: String): AuthResult {
        if (token.isBlank()) throw IOException("A Plex token is required.")
        val resp = serverRequest(origin, "/", headers = headers(token)).jsonObject
        val container = resp.obj("MediaContainer")
        val name = container?.str("friendlyName") ?: "Plex"
        return AuthResult(userId = "plex", userName = name, token = token)
    }

    override suspend fun libraries(connection: MediaServerConnection, token: String): List<MediaServerLibrary> {
        val resp = serverRequest(connection.origin, "/library/sections", headers = headers(token)).jsonObject
        val dirs = resp.obj("MediaContainer")?.arr("Directory").orEmpty()
        return dirs.filter { it.str("type") in setOf("movie", "show") }.mapNotNull { x ->
            val id = x.str("key") ?: return@mapNotNull null
            val name = x.str("title") ?: return@mapNotNull null
            val kind = if (x.str("type") == "show") "series" else "movie"
            MediaServerLibrary(id = id, connectionId = connection.id, name = name, kind = kind, enabled = true)
        }
    }

    override suspend fun collections(connection: MediaServerConnection, token: String): List<MediaServerCollection> {
        val libs = libraries(connection, token)
        val out = mutableListOf<MediaServerCollection>()
        for (lib in libs) {
            val resp = runCatching {
                serverRequest(connection.origin, "/library/sections/${enc(lib.id)}/collections", headers = headers(token)).jsonObject
            }.getOrNull() ?: continue
            val metas = resp.obj("MediaContainer")?.arr("Metadata").orEmpty()
            for (m in metas) {
                val id = m.str("ratingKey") ?: continue
                out += MediaServerCollection(
                    id = id,
                    connectionId = connection.id,
                    name = m.str("title") ?: "Untitled",
                    childCount = m.intVal("childCount"),
                    posterPath = m.str("thumb"),
                )
            }
        }
        return out
    }

    override suspend fun collectionItemIds(connection: MediaServerConnection, token: String, collectionId: String): List<String> {
        val resp = serverRequest(connection.origin, "/library/collections/${enc(collectionId)}/children", headers = headers(token)).jsonObject
        return resp.obj("MediaContainer")?.arr("Metadata").orEmpty().mapNotNull { it.str("ratingKey") }
    }

    private fun guidIdentity(raw: JsonObject): MediaIdentity {
        val guids = if (raw.str("type") == "episode" && raw.str("grandparentGuid") != null) {
            listOf(raw.str("grandparentGuid")!!)
        } else {
            raw.arr("Guid").mapNotNull { it.str("id") }
        }
        fun pick(scheme: String) = guids.firstOrNull { it.startsWith("$scheme://") }?.removePrefix("$scheme://")
        return MediaIdentity(
            tmdbId = pick("tmdb")?.toIntOrNull(),
            imdbId = pick("imdb"),
            tvdbId = pick("tvdb")?.toIntOrNull(),
            season = if (raw.str("type") == "episode") raw.intVal("parentIndex") else null,
            episode = if (raw.str("type") == "episode") raw.intVal("index") else null,
        )
    }

    private fun normalize(connectionId: String, library: MediaServerLibrary, raw: JsonObject): MediaServerItem? {
        val kind = when (raw.str("type")) {
            "movie" -> MediaKind.Movie
            "show" -> MediaKind.Series
            "season" -> MediaKind.Season
            "episode" -> MediaKind.Episode
            else -> return null
        }
        val id = raw.str("ratingKey") ?: return null
        val versions = raw.arr("Media").flatMap { media ->
            media.arr("Part").mapNotNull { part ->
                val partKey = part.str("key") ?: return@mapNotNull null
                val filename = part.str("file")?.substringAfterLast('/')?.substringAfterLast('\\')
                val res = media.str("videoResolution")?.let { r -> if (r == "4k") "4k" else "${r}p" }
                val subs = part.arr("Stream")
                    .filter { (it.intVal("streamType") == 3 || it.str("type") == "subtitle") && it.str("key") != null }
                    .map { s ->
                        MediaServerSubtitle(
                            id = s.str("id") ?: s.str("index") ?: UUID.randomUUID().toString(),
                            language = s.str("languageCode") ?: s.str("language"),
                            title = s.str("title") ?: s.str("displayTitle"),
                            url = s.str("key"),
                            index = s.intVal("index"),
                            codec = s.str("codec"),
                        )
                    }
                MediaServerVersion(
                    id = partKey,
                    name = media.str("title") ?: filename,
                    filename = filename,
                    container = media.str("container") ?: part.str("container"),
                    videoCodec = media.str("videoCodec"),
                    audioCodec = media.str("audioCodec"),
                    width = media.intVal("width"),
                    height = media.intVal("height"),
                    resolution = res,
                    hdr = media.str("videoDynamicRange")?.takeIf { it != "SDR" },
                    bitrateKbps = media.intVal("bitrate"),
                    sizeBytes = part.longVal("size"),
                    edition = media.str("editionTitle") ?: raw.str("editionTitle"),
                    runtimeMs = media.longVal("duration") ?: raw.longVal("duration"),
                    directPlayable = true,
                    subtitles = subs,
                )
            }
        }
        val viewOffset = raw.longVal("viewOffset")
        val viewCount = raw.intVal("viewCount") ?: 0
        val progress = if (viewOffset != null || viewCount > 0) {
            MediaServerProgress(
                positionMs = viewOffset ?: 0L,
                durationMs = raw.longVal("duration"),
                played = viewCount > 0,
                updatedAt = (raw.longVal("lastViewedAt")?.times(1000L)) ?: System.currentTimeMillis(),
            )
        } else null

        return MediaServerItem(
            id = id,
            connectionId = connectionId,
            libraryId = library.id,
            libraryName = library.name,
            parentId = if (kind == MediaKind.Episode) raw.str("grandparentRatingKey") else raw.str("parentRatingKey"),
            kind = kind,
            title = raw.str("title") ?: "Untitled",
            year = raw.intVal("year"),
            identity = guidIdentity(raw),
            versions = versions,
            posterPath = raw.str("thumb"),
            progress = progress,
            addedAt = raw.longVal("addedAt")?.times(1000L),
            updatedAt = raw.longVal("updatedAt")?.times(1000L) ?: System.currentTimeMillis(),
        )
    }

    override suspend fun synchronize(
        connection: MediaServerConnection,
        token: String,
        library: MediaServerLibrary,
        cursor: String?,
    ): SyncPage {
        val stages = if (library.kind == "series") listOf(2, 3, 4) else listOf(1)
        val (plexType, start) = if (cursor != null && ':' in cursor) {
            val parts = cursor.split(':')
            (parts[0].toIntOrNull() ?: stages.first()) to (parts[1].toIntOrNull() ?: 0)
        } else {
            stages.first() to (cursor?.toIntOrNull() ?: 0)
        }
        val size = 200
        val resp = serverRequest(
            connection.origin,
            "/library/sections/${enc(library.id)}/all?includeGuids=1&includeMedia=1&includeExternalMedia=1&type=$plexType",
            headers = headers(
                token,
                mapOf("X-Plex-Container-Start" to start.toString(), "X-Plex-Container-Size" to size.toString()),
            ),
        ).jsonObject
        val container = resp.obj("MediaContainer")
        val raw = container?.arr("Metadata").orEmpty()
        val total = container?.intVal("totalSize") ?: container?.intVal("size") ?: raw.size
        val stageIndex = stages.indexOf(plexType)
        val stageDone = raw.isEmpty() || start + raw.size >= total
        val nextCursor = when {
            !stageDone -> "$plexType:${start + raw.size}"
            stageIndex >= 0 && stageIndex + 1 < stages.size -> "${stages[stageIndex + 1]}:0"
            else -> null
        }
        return SyncPage(
            items = raw.mapNotNull { normalize(connection.id, library, it) },
            cursor = nextCursor,
            processed = minOf(total, start + raw.size),
            total = total,
        )
    }

    override suspend fun playback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        versionId: String?,
        quality: MediaServerQuality,
        startPositionMs: Long,
    ): MediaServerPlayback {
        val version = item.versions.firstOrNull { it.id == versionId } ?: item.versions.firstOrNull()
            ?: throw IOException("No playable media version")
        val subtitles = version.subtitles.mapNotNull { sub ->
            sub.url?.let { sub.copy(url = resolveUrl(connection.origin, it)) }
        }
        val direct = version.directPlayable && connection.directPlay && versionFitsQuality(version, quality)
        if (direct) {
            return MediaServerPlayback(
                url = resolveUrl(connection.origin, version.id),
                protocol = "http",
                direct = true,
                versionId = version.id,
                headers = mapOf("X-Plex-Token" to token),
                subtitles = subtitles,
                effectiveQuality = quality,
            )
        }
        if (!connection.transcodeFallback) {
            throw IOException("Transcoding is disabled for this server. Choose Original quality.")
        }
        val sessionId = UUID.randomUUID().toString()
        val offsetSec = (startPositionMs.coerceAtLeast(0L) / 1000L)
        val profile = "add-transcode-target(type=videoProfile&context=streaming&protocol=hls&container=mpegts&videoCodec=h264&audioCodec=aac&replace=true)"
        val query = listOf(
            "path" to "/library/metadata/${item.id}",
            "mediaIndex" to "0",
            "partIndex" to "0",
            "protocol" to "hls",
            "directPlay" to "0",
            "directStream" to "0",
            "hasMDE" to "1",
            "fastSeek" to "1",
            "subtitleSize" to "100",
            "subtitles" to "none",
            "audioBoost" to "100",
            "location" to "lan",
            "session" to sessionId,
            "offset" to offsetSec.toString(),
            "maxVideoBitrate" to (quality.maxBitrateKbps ?: 100_000).toString(),
            "videoResolution" to "${quality.maxWidth ?: 3840}x${quality.maxHeight ?: 2160}",
            "X-Plex-Client-Identifier" to "harbor",
            "X-Plex-Product" to "Harbor",
            "X-Plex-Platform" to "Generic",
            "X-Plex-Device" to "Harbor",
            "X-Plex-Client-Profile-Name" to "Generic",
            "X-Plex-Client-Profile-Extra" to profile,
            "X-Plex-Token" to token,
        ).joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

        serverRequest(connection.origin, "video/:/transcode/universal/decision?$query", headers = headers(token))
        return MediaServerPlayback(
            url = resolveUrl(connection.origin, "video/:/transcode/universal/start.m3u8?$query"),
            protocol = "hls",
            direct = false,
            versionId = version.id,
            headers = mapOf("X-Plex-Token" to token),
            subtitles = subtitles,
            effectiveQuality = quality,
            playbackSessionId = sessionId,
        )
    }

    override suspend fun reportProgress(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        positionMs: Long,
        paused: Boolean,
    ) {
        val state = if (paused) "paused" else "playing"
        serverRequest(
            connection.origin,
            "/:/timeline?ratingKey=${enc(item.id)}&key=${enc("/library/metadata/${item.id}")}&state=$state&time=${positionMs.coerceAtLeast(0L)}",
            headers = headers(token),
        )
    }

    override suspend fun stopPlayback(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        playbackSessionId: String,
        positionMs: Long,
    ) {
        serverRequest(
            connection.origin,
            "/video/:/transcode/universal/stop?session=${enc(playbackSessionId)}",
            headers = headers(token),
        )
    }

    override suspend fun setWatched(
        connection: MediaServerConnection,
        token: String,
        item: MediaServerItem,
        watched: Boolean,
    ) {
        val action = if (watched) "scrobble" else "unscrobble"
        serverRequest(
            connection.origin,
            "/:/$action?key=${enc(item.id)}&identifier=com.plexapp.plugins.library",
            headers = headers(token),
        )
    }
}

// ---------------- Plex OAuth PIN ----------------

data class PlexPinSession(
    val pinId: Long,
    val code: String,
    val clientId: String,
    val authUrl: String,
    val expiresAtMs: Long,
)

data class PlexServerCandidate(
    val id: String,
    val name: String,
    val owned: Boolean,
    val available: Boolean,
    val origin: String,
    val token: String,
)

object PlexAuth {
    private const val PLEX_ORIGIN = "https://plex.tv"

    private fun headers(clientId: String, token: String? = null): Map<String, String> = buildMap {
        put("Accept", "application/json")
        put("X-Plex-Product", "Harbor")
        put("X-Plex-Version", "1")
        put("X-Plex-Client-Identifier", clientId)
        if (!token.isNullOrBlank()) put("X-Plex-Token", token)
    }

    suspend fun startPin(context: Context, profileId: String): PlexPinSession {
        val clientId = MediaServerStore.plexDeviceId(context, profileId)
        val resp = serverRequest(PLEX_ORIGIN, "/api/v2/pins?strong=true", method = "POST", headers = headers(clientId)).jsonObject
        val pinId = resp.longVal("id") ?: throw IOException("Plex did not return a PIN id.")
        val code = resp.str("code") ?: throw IOException("Plex did not return a PIN code.")
        val expiresAt = resp.str("expiresAt")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: (System.currentTimeMillis() + 5 * 60_000L)
        val authUrl = "https://app.plex.tv/auth#?clientID=${enc(clientId)}&code=${enc(code)}&context%5Bdevice%5D%5Bproduct%5D=Harbor"
        return PlexPinSession(pinId = pinId, code = code, clientId = clientId, authUrl = authUrl, expiresAtMs = expiresAt)
    }

    suspend fun awaitServers(session: PlexPinSession): List<PlexServerCandidate> {
        var token = ""
        while (token.isBlank() && System.currentTimeMillis() < session.expiresAtMs) {
            delay(1500)
            val polled = serverRequest(PLEX_ORIGIN, "/api/v2/pins/${session.pinId}", headers = headers(session.clientId)).jsonObject
            token = polled.str("authToken").orEmpty()
        }
        if (token.isBlank()) throw IOException("Plex sign-in expired. Try again.")
        val resources = serverRequest(
            PLEX_ORIGIN,
            "/api/v2/resources?includeHttps=1&includeRelay=1",
            headers = headers(session.clientId, token),
        ) as? JsonArray ?: return emptyList()

        return resources.mapNotNull { el ->
            val res = el as? JsonObject ?: return@mapNotNull null
            val provides = res.str("provides").orEmpty().split(",")
            val accessToken = res.str("accessToken") ?: return@mapNotNull null
            if ("server" !in provides) return@mapNotNull null
            val conns = res.arr("connections").sortedWith(
                compareBy<JsonObject> { it["relay"]?.jsonPrimitive?.contentOrNull == "true" }
                    .thenBy { it["local"]?.jsonPrimitive?.contentOrNull != "true" },
            )
            val endpoint = conns.firstOrNull { it.str("uri") != null }
                ?: conns.firstOrNull { it.str("address") != null && it.intVal("port") != null }
            val origin = endpoint?.str("uri")
                ?: endpoint?.let { "${it.str("protocol") ?: "http"}://${it.str("address")}:${it.intVal("port")}" }
                ?: return@mapNotNull null
            PlexServerCandidate(
                id = res.str("clientIdentifier") ?: "${res.str("name")}:$origin",
                name = res.str("name") ?: "Plex",
                owned = res["owned"]?.jsonPrimitive?.contentOrNull != "false",
                available = res["presence"]?.jsonPrimitive?.contentOrNull != "false",
                origin = origin,
                token = accessToken,
            )
        }
    }
}

// ---------------- Sync Orchestrator ----------------

object MediaServerSync {
    suspend fun synchronize(
        context: Context,
        connection: MediaServerConnection,
        onProgress: (String) -> Unit = {},
    ): Int {
        val token = MediaServerStore.token(context, connection)
            ?: throw IOException("Missing credentials for ${connection.name}.")
        fun report(message: String, processed: Int? = null, total: Int? = null) {
            onProgress(message)
            MediaServerStore.emitSyncProgress(
                MediaServerSyncProgress(connection.id, active = true, message = message, processed = processed, total = total),
            )
        }
        try {
            report("Connecting to ${connection.name}")
            val adapter = mediaServerAdapter(connection)
            val libraries = adapter.libraries(connection, token)
            val enabledIds = connection.enabledLibraryIds
            val activeLibraries = libraries.filter { it.enabled && (enabledIds == null || it.id in enabledIds) }
            val collected = mutableListOf<MediaServerItem>()

            for (library in activeLibraries) {
                report("Syncing ${library.name}")
                var cursor: String? = null
                do {
                    val page = adapter.synchronize(connection, token, library, cursor)
                    collected.addAll(page.items)
                    report("Syncing ${library.name}", page.processed, page.total)
                    cursor = page.cursor
                } while (cursor != null)
            }

            // Repair episode identities from parent series items (mirrors PC sync.ts).
            val seriesById = collected.filter { it.kind == MediaKind.Series }.associateBy { it.id }
            val repaired = collected.map { item ->
                if (item.kind == MediaKind.Episode && item.parentId != null) {
                    val parent = seriesById[item.parentId]
                    if (parent != null) {
                        item.copy(
                            identity = parent.identity.copy(
                                season = item.identity.season,
                                episode = item.identity.episode,
                                episodeEnd = item.identity.episodeEnd,
                            ),
                        )
                    } else item
                } else item
            }

            MediaServerStore.replaceConnectionItems(context, connection.profileId, connection.id, repaired)
            val titles = groupMediaServerTitles(repaired)
            val movies = titles.count { it.kind == "movie" }
            val shows = titles.count { it.kind == "series" }
            val episodes = repaired.count { it.kind == MediaKind.Episode }
            val summary = "$movies movies · $shows shows · $episodes episodes"
            MediaServerStore.updateConnection(context, connection.profileId, connection.id) { current ->
                current.copy(
                    lastSyncAt = System.currentTimeMillis(),
                    lastSyncOk = true,
                    lastSyncMessage = summary,
                    enabledLibraryIds = current.enabledLibraryIds ?: libraries.map { it.id },
                )
            }
            return repaired.size
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MediaServerStore.updateConnection(context, connection.profileId, connection.id) { current ->
                current.copy(
                    lastSyncAt = System.currentTimeMillis(),
                    lastSyncOk = false,
                    lastSyncMessage = e.message ?: "Sync failed",
                )
            }
            throw e
        } finally {
            MediaServerStore.emitSyncProgress(MediaServerSyncProgress(connection.id, active = false))
        }
    }
}
