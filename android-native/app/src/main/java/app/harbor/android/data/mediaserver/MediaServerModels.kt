package app.harbor.android.data.mediaserver

import java.net.URI
import java.net.URLEncoder
import kotlinx.serialization.Serializable

/** Mirrors PC `src/lib/media-server/types.ts`, `quality.ts`, `selectors.ts`. */

@Serializable
enum class MediaServerProvider(val label: String) {
    Jellyfin("Jellyfin"),
    Emby("Emby"),
    Plex("Plex"),
}

@Serializable
enum class MediaServerQuality(
    val id: String,
    val label: String,
    val maxWidth: Int? = null,
    val maxHeight: Int? = null,
    val maxBitrateKbps: Int? = null,
) {
    Original("original", "Original"),
    Uhd40("4k-40", "4K · 40 Mbps", 3840, 2160, 40_000),
    Fhd20("1080p-20", "1080p · 20 Mbps", 1920, 1080, 20_000),
    Fhd12("1080p-12", "1080p · 12 Mbps", 1920, 1080, 12_000),
    Hd4("720p-4", "720p · 4 Mbps", 1280, 720, 4_000),
    Sd2("480p-2", "480p · 2 Mbps", 854, 480, 2_000),
    Low07("360p-0.7", "360p · 0.7 Mbps", 640, 360, 700),
}

@Serializable
enum class MediaKind {
    Movie,
    Series,
    Season,
    Episode,
}

@Serializable
data class MediaIdentity(
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val tvdbId: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeEnd: Int? = null,
)

@Serializable
enum class MediaServerRefreshInterval(val label: String, val intervalMs: Long?) {
    Launch("On app launch", 0L),
    Daily("Daily", 86_400_000L),
    ThreeDays("Every 3 days", 259_200_000L),
    Weekly("Weekly", 604_800_000L),
    Manual("Manual only", null),
}

@Serializable
data class MediaServerConnection(
    val id: String,
    val profileId: String,
    val provider: MediaServerProvider,
    val name: String,
    val origin: String,
    val userId: String,
    val enabled: Boolean = true,
    val readProgress: Boolean = true,
    val writeProgress: Boolean = true,
    val directPlay: Boolean = true,
    val transcodeFallback: Boolean = true,
    val preferredQuality: MediaServerQuality = MediaServerQuality.Original,
    val refreshInterval: MediaServerRefreshInterval = MediaServerRefreshInterval.Daily,
    val createdAt: Long = System.currentTimeMillis(),
    val lastSyncAt: Long? = null,
    val lastSyncMessage: String? = null,
    val lastSyncOk: Boolean = true,
    val enabledLibraryIds: List<String>? = null,
)

@Serializable
data class MediaServerLibrary(
    val id: String,
    val connectionId: String,
    val name: String,
    val kind: String,
    val enabled: Boolean = true,
)

@Serializable
data class MediaServerCollection(
    val id: String,
    val connectionId: String,
    val name: String,
    val childCount: Int? = null,
    val posterPath: String? = null,
)

@Serializable
data class MediaServerSubtitle(
    val id: String,
    val language: String? = null,
    val title: String? = null,
    val url: String? = null,
    val index: Int? = null,
    val codec: String? = null,
)

@Serializable
data class MediaServerVersion(
    val id: String,
    val name: String? = null,
    val filename: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeEnd: Int? = null,
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val resolution: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val hdr: String? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val edition: String? = null,
    val runtimeMs: Long? = null,
    val directPlayable: Boolean = true,
    val subtitles: List<MediaServerSubtitle> = emptyList(),
)

@Serializable
data class MediaServerProgress(
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val played: Boolean = false,
    val updatedAt: Long = 0L,
)

@Serializable
data class MediaServerItem(
    val id: String,
    val connectionId: String,
    val libraryId: String,
    val libraryName: String? = null,
    val parentId: String? = null,
    val kind: MediaKind,
    val title: String,
    val year: Int? = null,
    val identity: MediaIdentity = MediaIdentity(),
    val versions: List<MediaServerVersion> = emptyList(),
    val posterPath: String? = null,
    val progress: MediaServerProgress? = null,
    val addedAt: Long? = null,
    val updatedAt: Long = 0L,
)

data class MediaServerTitle(
    val key: String,
    val kind: String, // "movie" or "series"
    val identity: MediaIdentity,
    val fallbackTitle: String,
    val year: Int? = null,
    val itemKeys: List<String>,
    val connectionIds: List<String>,
    val libraryIds: List<String>,
    val episodeCount: Int,
    val versionCount: Int,
    val posterPath: String? = null,
    val posterConnectionId: String? = null,
    val addedAt: Long? = null,
    val progress: MediaServerProgress? = null,
)

data class MediaServerPlayback(
    val url: String,
    val protocol: String,
    val direct: Boolean,
    val versionId: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<MediaServerSubtitle> = emptyList(),
    val effectiveQuality: MediaServerQuality,
    val playbackSessionId: String? = null,
)

data class SyncPage(
    val items: List<MediaServerItem>,
    val cursor: String? = null,
    val processed: Int = 0,
    val total: Int = 0,
)

data class AuthResult(
    val userId: String,
    val userName: String,
    val token: String,
)

data class MediaServerSyncProgress(
    val connectionId: String,
    val active: Boolean,
    val message: String = "",
    val processed: Int? = null,
    val total: Int? = null,
)

fun normalizeServerOrigin(raw: String): String {
    val trimmed = raw.trim().removeSuffix("/")
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
    } else {
        "http://$trimmed"
    }
}

fun versionFitsQuality(version: MediaServerVersion, quality: MediaServerQuality): Boolean {
    if (quality == MediaServerQuality.Original) return true
    val maxBitrate = quality.maxBitrateKbps
    if (maxBitrate != null && version.bitrateKbps != null && version.bitrateKbps > maxBitrate) return false
    val maxHeight = quality.maxHeight
    if (maxHeight != null && version.height != null && version.height > maxHeight) return false
    val maxWidth = quality.maxWidth
    if (maxWidth != null && version.width != null && version.width > maxWidth) return false
    return true
}

fun identityKey(identity: MediaIdentity, kind: String): String? {
    if (identity.tmdbId != null) return "tmdb:${if (kind == "movie") "movie" else "tv"}:${identity.tmdbId}"
    if (!identity.imdbId.isNullOrBlank()) return "imdb:$kind:${identity.imdbId.lowercase()}"
    if (identity.tvdbId != null) return "tvdb:$kind:${identity.tvdbId}"
    return null
}

fun metaIdForTitle(title: MediaServerTitle): String = when {
    !title.identity.imdbId.isNullOrBlank() -> title.identity.imdbId
    title.identity.tmdbId != null -> "tmdb:${if (title.kind == "movie") "movie" else "tv"}:${title.identity.tmdbId}"
    else -> title.key
}

fun groupMediaServerTitles(items: List<MediaServerItem>): List<MediaServerTitle> {
    data class Acc(
        val key: String,
        val kind: String,
        val identity: MediaIdentity,
        val fallbackTitle: String,
        val year: Int?,
        val itemKeys: MutableList<String> = mutableListOf(),
        val connectionIds: MutableList<String> = mutableListOf(),
        val libraryIds: MutableList<String> = mutableListOf(),
        var episodeCount: Int = 0,
        val physical: MutableSet<String> = mutableSetOf(),
        var posterPath: String? = null,
        var posterConnectionId: String? = null,
        var addedAt: Long? = null,
        var progress: MediaServerProgress? = null,
    )

    val groups = LinkedHashMap<String, Acc>()
    val seriesByConnAndId = items
        .filter { it.kind == MediaKind.Series }
        .associateBy { "${it.connectionId}:${it.id}" }

    for (item in items) {
        val kind = when (item.kind) {
            MediaKind.Movie -> "movie"
            MediaKind.Series, MediaKind.Episode -> "series"
            MediaKind.Season -> continue
        }
        val parent = if (item.kind == MediaKind.Episode && item.parentId != null) {
            seriesByConnAndId["${item.connectionId}:${item.parentId}"]
        } else {
            null
        }
        if (item.kind == MediaKind.Episode && parent == null && identityKey(item.identity, kind) == null) continue
        val groupIdentity = parent?.identity ?: item.identity
        val groupTitle = parent?.title ?: item.title
        val groupYear = parent?.year ?: item.year
        val key = identityKey(groupIdentity, kind)
            ?: "$kind:unmatched:${groupTitle.trim().lowercase()}:${groupYear ?: ""}"

        val acc = groups.getOrPut(key) {
            Acc(
                key = key,
                kind = kind,
                identity = groupIdentity.copy(season = null, episode = null),
                fallbackTitle = groupTitle,
                year = groupYear,
            )
        }
        if (acc.posterPath == null && item.posterPath != null && (item.kind == MediaKind.Movie || item.kind == MediaKind.Series)) {
            acc.posterPath = item.posterPath
            acc.posterConnectionId = item.connectionId
        }
        val itemKey = "${item.connectionId}:${item.id}"
        acc.itemKeys += itemKey
        if (item.connectionId !in acc.connectionIds) acc.connectionIds += item.connectionId
        if (item.libraryId !in acc.libraryIds) acc.libraryIds += item.libraryId
        if (item.kind == MediaKind.Episode) acc.episodeCount += 1
        for (version in item.versions) acc.physical += "$itemKey:${version.id}"
        val candidateAdded = item.addedAt ?: 0L
        if (candidateAdded > (acc.addedAt ?: 0L)) acc.addedAt = candidateAdded
        val itemProgAt = item.progress?.updatedAt ?: 0L
        if (itemProgAt > (acc.progress?.updatedAt ?: 0L)) acc.progress = item.progress
    }

    return groups.values.map { acc ->
        MediaServerTitle(
            key = acc.key,
            kind = acc.kind,
            identity = acc.identity,
            fallbackTitle = acc.fallbackTitle,
            year = acc.year,
            itemKeys = acc.itemKeys,
            connectionIds = acc.connectionIds,
            libraryIds = acc.libraryIds,
            episodeCount = acc.episodeCount,
            versionCount = acc.physical.size,
            posterPath = acc.posterPath,
            posterConnectionId = acc.posterConnectionId,
            addedAt = acc.addedAt,
            progress = acc.progress,
        )
    }
}

fun dedupePhysicalEpisodeItems(items: List<MediaServerItem>): List<MediaServerItem> {
    val selected = LinkedHashMap<String, Pair<MediaServerItem, Int>>()
    for (item in items) {
        val version = item.versions.firstOrNull()
        val physical = (version?.filename ?: version?.id ?: item.id).lowercase()
        val key = "${item.connectionId}:$physical"
        val score = if (
            version?.season != null && version.episode != null &&
            item.identity.season == version.season && item.identity.episode == version.episode
        ) 1 else 0
        val current = selected[key]
        if (current == null || score > current.second) selected[key] = item to score
    }
    return selected.values.map { it.first }
}

fun serverPosterUrl(connection: MediaServerConnection?, token: String?, posterPath: String?): String? {
    if (connection == null || posterPath.isNullOrBlank()) return null
    val base = normalizeServerOrigin(connection.origin)
    if (base.isBlank()) return null
    val joined = try {
        URI("$base/").resolve(posterPath.trimStart('/')).toString()
    } catch (_: Exception) {
        "$base/${posterPath.trimStart('/')}"
    }
    if (token.isNullOrBlank()) return joined
    val param = if (connection.provider == MediaServerProvider.Plex) "X-Plex-Token" else "api_key"
    val sep = if ('?' in joined) '&' else '?'
    return "$joined$sep$param=${URLEncoder.encode(token, "UTF-8")}"
}
