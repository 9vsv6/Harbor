package app.harbor.android.data.mediaserver

import android.content.Context
import app.harbor.android.data.Addon
import app.harbor.android.data.Manifest
import app.harbor.android.data.ProxyHeaders
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ready
import app.harbor.android.data.Stream
import app.harbor.android.data.StreamHints
import app.harbor.android.player.ExternalSubtitleTrack
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** Exposes saved home-server copies (Jellyfin, Emby, Plex) as rows on the sources page. */
object MediaServerSources {
    private const val ADDON_PREFIX = "media-server:"
    private const val MARKER_HOST = "media-server.invalid"
    private val imdbPattern = Regex("^tt\\d+$", RegexOption.IGNORE_CASE)
    private val resolutionDigits = Regex("(\\d{3,4})[pi]?", RegexOption.IGNORE_CASE)

    /** A server copy of a title: what to ask the server for when it's picked. */
    data class Copy(
        val connection: MediaServerConnection,
        val item: MediaServerItem,
        val version: MediaServerVersion,
    )

    data class Opened(
        val ready: Ready,
        val subtitles: List<ExternalSubtitleTrack>,
        val connectionId: String,
        val itemId: String,
        val sessionId: String?,
    )

    /** The copies of [videoId] on this profile's enabled servers, from the saved index (no network). */
    suspend fun copies(
        context: Context,
        profileId: String,
        type: String,
        metaId: String,
        videoId: String,
        tmdbId: Int? = null,
        imdbId: String? = null,
    ): List<Copy> {
        val eligible = MediaServerStore.connections(context, profileId)
            .filter { it.enabled && !MediaServerStore.token(context, it).isNullOrBlank() }
        if (eligible.isEmpty()) return emptyList()
        val items = MediaServerStore.loadItems(context, profileId)
        return match(items, eligible, type, metaId, videoId, tmdbId, imdbId)
    }

    /** One row of the sources page per copy. */
    fun rows(copies: List<Copy>): List<RankedStream> =
        copies.sortedWith(copyComparator).map { copy ->
            val id = addonId(copy.connection)
            val addon = Addon(id, Manifest(id = id, name = copy.connection.name))
            RankedStream(addon = addon, stream = streamFor(copy))
        }

    fun isCopy(stream: Stream): Boolean {
        val url = stream.url ?: return false
        val host = runCatching { URI(url).host }.getOrNull() ?: return false
        return host.equals(MARKER_HOST, ignoreCase = true)
    }

    fun copyOf(stream: Stream, copies: List<Copy>): Copy? {
        val url = stream.url ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.host.equals(MARKER_HOST, ignoreCase = true)) return null
        // Use rawPath so encoded slashes inside Plex part keys stay within one segment.
        val segments = uri.rawPath?.removePrefix("/")?.split('/') ?: return null
        if (segments.size != 3) return null
        val connectionId = decodeSegment(segments[0]) ?: return null
        val itemId = decodeSegment(segments[1]) ?: return null
        val versionId = decodeSegment(segments[2]) ?: return null
        return copies.firstOrNull {
            it.connection.id == connectionId &&
                it.item.id == itemId &&
                it.version.id == versionId
        }
    }

    /** Asks the server for a fresh address; throws IllegalStateException with a plain sentence when it can't. */
    suspend fun open(context: Context, copy: Copy, positionMs: Long = 0, /** The file itself, for a download. */ original: Boolean = false): Opened {
        val conn = copy.connection
        if (!conn.enabled) {
            throw IllegalStateException("${conn.name} is turned off.")
        }
        val token = MediaServerStore.token(context, conn)?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("This server connection is no longer available.")
        val pb = try {
            mediaServerAdapter(conn).playback(
                connection = if (original) conn.copy(directPlay = true, transcodeFallback = false) else conn,
                token = token,
                item = copy.item,
                versionId = copy.version.id,
                quality = if (original) MediaServerQuality.Original else conn.preferredQuality,
                startPositionMs = positionMs.coerceAtLeast(0L),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(openErrorMessage(conn, e))
        }
        if (pb.url.isBlank()) {
            throw IllegalStateException("Could not get a playable address from ${conn.name}.")
        }
        val baseStream = streamFor(copy)
        val proxyHeaders = pb.headers.takeIf { it.isNotEmpty() }?.let { ProxyHeaders(request = it) }
        val hints = when {
            baseStream.behaviorHints != null -> baseStream.behaviorHints.copy(proxyHeaders = proxyHeaders)
            proxyHeaders != null -> StreamHints(proxyHeaders = proxyHeaders)
            else -> null
        }
        val ready = Ready(
            stream = baseStream.copy(url = pb.url, behaviorHints = hints),
            url = pb.url,
        )
        val subtitles = pb.subtitles.mapNotNull { sub ->
            val subUrl = sub.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ExternalSubtitleTrack(
                url = subUrl,
                language = sub.language?.takeIf { it.isNotBlank() } ?: "und",
                label = sub.title ?: sub.language,
                codec = sub.codec,
            )
        }
        return Opened(
            ready = ready,
            subtitles = subtitles,
            connectionId = conn.id,
            itemId = copy.item.id,
            sessionId = pb.playbackSessionId,
        )
    }

    internal fun match(
        items: List<MediaServerItem>,
        connections: List<MediaServerConnection>,
        type: String,
        metaId: String,
        videoId: String,
        tmdbId: Int? = null,
        imdbId: String? = null,
    ): List<Copy> {
        val isMovie = type.equals("movie", ignoreCase = true)
        val isSeries = type.equals("series", ignoreCase = true) || type.equals("anime", ignoreCase = true)
        if (!isMovie && !isSeries) return emptyList()

        val enabledById = connections.filter { it.enabled }.associateBy { it.id }
        if (enabledById.isEmpty()) return emptyList()

        val activeItems = items.filter { item ->
            val conn = enabledById[item.connectionId] ?: return@filter false
            val libs = conn.enabledLibraryIds
            libs == null || item.libraryId in libs
        }
        if (activeItems.isEmpty()) return emptyList()

        if (isMovie) {
            val targetImdb = normalizeImdb(imdbId) ?: normalizeImdb(metaId) ?: normalizeImdb(videoId)
            val targetTmdb = tmdbId?.takeIf { it > 0 }
                ?: parseTmdbId(metaId, isMovie = true)
                ?: parseTmdbId(videoId, isMovie = true)
            if (targetImdb == null && targetTmdb == null) return emptyList()

            return activeItems
                .asSequence()
                .filter { it.kind == MediaKind.Movie && it.versions.isNotEmpty() }
                .filter { matchesIdentity(it.identity, targetImdb, targetTmdb) }
                .flatMap { item ->
                    val conn = enabledById.getValue(item.connectionId)
                    item.versions.asSequence().map { version -> Copy(conn, item, version) }
                }
                .distinctBy { copyKey(it) }
                .sortedWith(copyComparator)
                .toList()
        }

        val parsed = parseSeriesVideoId(videoId) ?: return emptyList()
        val targetImdb = normalizeImdb(imdbId) ?: normalizeImdb(metaId) ?: parsed.imdbId
        val targetTmdb = tmdbId?.takeIf { it > 0 }
            ?: parseTmdbId(metaId, isMovie = false)
            ?: parsed.tmdbId
        if (targetImdb == null && targetTmdb == null) return emptyList()

        val seriesByConnAndId = activeItems
            .filter { it.kind == MediaKind.Series }
            .associateBy { "${it.connectionId}:${it.id}" }

        val matchedEpisodes = activeItems.filter { item ->
            if (item.kind != MediaKind.Episode || item.versions.isEmpty()) return@filter false
            // Episode items may carry an episode-level IMDb id; only inspect them when the parent Series is absent.
            val parent = item.parentId?.let { seriesByConnAndId["${item.connectionId}:$it"] }
            val showIdentity = parent?.identity ?: item.identity
            if (!matchesIdentity(showIdentity, targetImdb, targetTmdb)) return@filter false
            episodeMatches(item, parsed.season, parsed.episode)
        }
        if (matchedEpisodes.isEmpty()) return emptyList()

        return dedupePhysicalEpisodeItems(matchedEpisodes)
            .asSequence()
            .flatMap { item ->
                val conn = enabledById.getValue(item.connectionId)
                matchingVersions(item, parsed.season, parsed.episode)
                    .asSequence()
                    .map { version -> Copy(conn, item, version) }
            }
            .distinctBy { copyKey(it) }
            .sortedWith(copyComparator)
            .toList()
    }

    private data class SeriesVideoRef(
        val imdbId: String?,
        val tmdbId: Int?,
        val season: Int,
        val episode: Int,
    )

    private fun parseSeriesVideoId(videoId: String): SeriesVideoRef? {
        val parts = videoId.trim().split(':')
        if (parts.isEmpty()) return null
        val tmdbPrefix = parts[0].equals("tmdb", ignoreCase = true)
        val imdb: String?
        val tmdb: Int?
        val season: Int?
        val episode: Int?
        when {
            tmdbPrefix && parts.size == 5 &&
                (parts[1].equals("tv", ignoreCase = true) || parts[1].equals("series", ignoreCase = true)) -> {
                imdb = null
                tmdb = parts[2].toIntOrNull()?.takeIf { it > 0 }
                season = parts[3].toIntOrNull()
                episode = parts[4].toIntOrNull()
            }
            tmdbPrefix && parts.size == 4 -> {
                imdb = null
                tmdb = parts[1].toIntOrNull()?.takeIf { it > 0 }
                season = parts[2].toIntOrNull()
                episode = parts[3].toIntOrNull()
            }
            !tmdbPrefix && parts.size == 3 -> {
                imdb = normalizeImdb(parts[0]) ?: return null
                tmdb = null
                season = parts[1].toIntOrNull()
                episode = parts[2].toIntOrNull()
            }
            !tmdbPrefix && parts.size == 4 -> {
                imdb = null
                tmdb = null
                season = parts[2].toIntOrNull()
                episode = parts[3].toIntOrNull()
            }
            else -> return null
        }
        if (season == null || episode == null || season < 0 || episode < 0) return null
        return SeriesVideoRef(imdbId = imdb, tmdbId = tmdb, season = season, episode = episode)
    }

    private fun normalizeImdb(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return if (imdbPattern.matches(trimmed)) trimmed.lowercase(Locale.ROOT) else null
    }

    private fun parseTmdbId(raw: String?, isMovie: Boolean): Int? {
        val parts = raw?.trim().orEmpty().split(':')
        if (parts.isEmpty() || !parts[0].equals("tmdb", ignoreCase = true)) return null
        val value = when (parts.size) {
            2 -> parts[1].toIntOrNull()
            3 -> when {
                isMovie && parts[1].equals("movie", ignoreCase = true) -> parts[2].toIntOrNull()
                !isMovie && (parts[1].equals("tv", ignoreCase = true) || parts[1].equals("series", ignoreCase = true)) -> parts[2].toIntOrNull()
                else -> null
            }
            else -> null
        }
        return value?.takeIf { it > 0 }
    }

    private fun matchesIdentity(identity: MediaIdentity, targetImdb: String?, targetTmdb: Int?): Boolean {
        if (targetImdb != null && normalizeImdb(identity.imdbId) == targetImdb) return true
        if (targetTmdb != null && identity.tmdbId != null && identity.tmdbId == targetTmdb) return true
        return false
    }

    private fun spanContains(
        itemSeason: Int?,
        itemEpisode: Int?,
        itemEpisodeEnd: Int?,
        season: Int,
        episode: Int,
    ): Boolean {
        if (itemSeason == null || itemEpisode == null || itemSeason != season) return false
        val end = itemEpisodeEnd?.takeIf { it >= itemEpisode } ?: itemEpisode
        return episode in itemEpisode..end
    }

    private fun episodeMatches(item: MediaServerItem, season: Int, episode: Int): Boolean =
        spanContains(item.identity.season, item.identity.episode, item.identity.episodeEnd, season, episode) ||
            item.versions.any { spanContains(it.season, it.episode, it.episodeEnd, season, episode) }

    private fun matchingVersions(item: MediaServerItem, season: Int, episode: Int): List<MediaServerVersion> {
        val itemMatches = spanContains(item.identity.season, item.identity.episode, item.identity.episodeEnd, season, episode)
        return item.versions.filter { version ->
            if (version.season != null && version.episode != null) {
                spanContains(version.season, version.episode, version.episodeEnd, season, episode)
            } else {
                itemMatches
            }
        }
    }

    private fun addonId(connection: MediaServerConnection): String = "$ADDON_PREFIX${connection.id}"

    private fun copyKey(copy: Copy): String = "${copy.connection.id}:${copy.item.id}:${copy.version.id}"

    private fun markerUrl(copy: Copy): String =
        "http://$MARKER_HOST/${encodeSegment(copy.connection.id)}/${encodeSegment(copy.item.id)}/${encodeSegment(copy.version.id)}"

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun decodeSegment(segment: String): String? =
        runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrNull()

    private fun streamFor(copy: Copy): Stream {
        val version = copy.version
        val resolution = resolutionLabel(version)
        val name = if (resolution != null) "${copy.connection.provider.label}\n$resolution" else copy.connection.provider.label
        val title = version.filename?.takeIf { it.isNotBlank() }
            ?: version.name?.takeIf { it.isNotBlank() }
            ?: copy.item.title
        val description = listOfNotNull(
            resolution,
            version.hdr?.trim()?.takeIf { it.isNotEmpty() },
            version.videoCodec?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT),
            version.audioCodec?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT),
            version.edition?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" · ").ifEmpty { null }
        val size = version.sizeBytes?.takeIf { it > 0L }
        val filename = version.filename?.takeIf { it.isNotBlank() }
        val hints = if (filename != null || size != null) {
            StreamHints(filename = filename, videoSize = size)
        } else {
            null
        }
        return Stream(
            url = markerUrl(copy),
            name = name,
            title = title,
            description = description,
            behaviorHints = hints,
            size = size,
        )
    }

    private fun resolutionLabel(version: MediaServerVersion): String? {
        val raw = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
        if (raw != null) {
            return when (raw.lowercase(Locale.ROOT)) {
                "4k", "uhd" -> "4K"
                "8k" -> "8K"
                "sd", "sdp" -> "SD"
                else -> raw
            }
        }
        val h = version.height
        val w = version.width
        return when {
            (h != null && h >= 4320) || (w != null && w >= 7600) -> "4320p"
            (h != null && h >= 2160) || (w != null && w >= 3800) -> "2160p"
            (h != null && h >= 1440) || (w != null && w >= 2500) -> "1440p"
            (h != null && h >= 1080) || (w != null && w >= 1800) -> "1080p"
            (h != null && h >= 720) || (w != null && w >= 1200) -> "720p"
            h != null && h > 0 -> "${h}p"
            else -> null
        }
    }

    private fun resolutionRank(version: MediaServerVersion): Int {
        val raw = version.resolution?.trim()?.lowercase(Locale.ROOT)
        val fromLabel = when (raw) {
            null, "" -> 0
            "8k", "4320p" -> 4320
            "4k", "uhd", "2160p" -> 2160
            "2k", "1440p" -> 1440
            "fhd", "1080p", "1080i" -> 1080
            "hd", "720p" -> 720
            "576p", "576i" -> 576
            "sd", "sdp", "480p", "480i" -> 480
            else -> resolutionDigits.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        }
        val fromWidth = when (val w = version.width ?: 0) {
            in 7600..Int.MAX_VALUE -> 4320
            in 3800..7599 -> 2160
            in 2500..3799 -> 1440
            in 1800..2499 -> 1080
            in 1200..1799 -> 720
            else -> 0
        }
        val fromHeight = version.height?.takeIf { it > 0 } ?: 0
        return maxOf(fromLabel, fromWidth, fromHeight)
    }

    private val copyComparator = compareByDescending<Copy> { resolutionRank(it.version) }
        .thenByDescending { it.version.sizeBytes ?: -1L }

    private fun openErrorMessage(connection: MediaServerConnection, error: Exception): String {
        val msg = error.message.orEmpty()
        return when {
            "HTTP 401" in msg || "HTTP 403" in msg ->
                "${connection.name} rejected the saved sign-in. Reconnect it in Library."
            "HTTP 404" in msg ->
                "${connection.name} could not find this file. Try syncing the server."
            "Transcoding is disabled" in msg ->
                "Transcoding is turned off for ${connection.name}. Choose Original quality to play this file."
            "No playable media version" in msg ->
                "No playable media version was found on ${connection.name}."
            else ->
                "Could not reach ${connection.name} to start playback."
        }
    }
}
