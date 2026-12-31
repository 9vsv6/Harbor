package app.harbor.android.data.mediaserver

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Mirrors PC `src/lib/media-server/progress-sync.ts`:
 * reports playback progress, watched state, and transcode stop calls back to enabled media servers.
 */
object MediaServerProgressSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + app.harbor.android.data.BackgroundFailures)

    private fun parseIdentity(metaId: String, season: Int?, episode: Int?): MediaIdentity? {
        val tmdb = Regex("^tmdb:(?:movie|tv):(\\d+)$").matchEntire(metaId)?.groupValues?.get(1)?.toIntOrNull()
        val imdb = metaId.takeIf { it.startsWith("tt") }
        if (tmdb == null && imdb == null) return null
        return MediaIdentity(tmdbId = tmdb, imdbId = imdb, season = season, episode = episode)
    }

    private fun identityMatches(a: MediaIdentity, b: MediaIdentity): Boolean =
        (a.tmdbId != null && a.tmdbId == b.tmdbId) ||
            (!a.imdbId.isNullOrBlank() && a.imdbId.equals(b.imdbId, ignoreCase = true)) ||
            (a.tvdbId != null && a.tvdbId == b.tvdbId)

    fun report(
        context: Context,
        profileId: String,
        metaId: String,
        videoId: String,
        type: String,
        positionMs: Long,
        durationMs: Long,
        paused: Boolean = false,
        watched: Boolean = false,
    ) {
        if (durationMs < 150_000L || positionMs <= 0L) return
        val appContext = context.applicationContext
        scope.launch {
            val connections = MediaServerStore.connections(appContext, profileId)
                .filter { it.enabled && it.writeProgress }
            if (connections.isEmpty()) return@launch

            val allItems = MediaServerStore.observeItems(appContext, profileId).value
                .ifEmpty { MediaServerStore.loadItems(appContext, profileId) }
            if (allItems.isEmpty()) return@launch

            val parts = videoId.split(':')
            val directConnId = if (parts.size == 3 && parts[0] == "ms") parts[1] else null
            val directItemId = if (parts.size == 3 && parts[0] == "ms") parts[2] else null
            val season = if (type != "movie" && parts.size >= 3 && parts[0] != "ms") parts[parts.size - 2].toIntOrNull() else null
            val episode = if (type != "movie" && parts.size >= 3 && parts[0] != "ms") parts.last().toIntOrNull() else null
            val identity = parseIdentity(metaId, season, episode)
            val isFinished = watched || (durationMs > 0L && positionMs.toDouble() / durationMs.toDouble() >= 0.90)

            for (conn in connections) {
                val token = MediaServerStore.token(appContext, conn) ?: continue
                val connItems = allItems.filter { it.connectionId == conn.id }
                val targets = when {
                    directConnId == conn.id && directItemId != null ->
                        connItems.filter { it.id == directItemId }
                    identity != null -> {
                        val seriesById = connItems.filter { it.kind == MediaKind.Series }.associateBy { it.id }
                        connItems.filter { item ->
                            val parentId = if (item.kind == MediaKind.Episode) item.parentId else null
                            val candidate = parentId?.let { seriesById[it]?.identity } ?: item.identity
                            if (!identityMatches(candidate, identity)) return@filter false
                            if (season != null && episode != null) {
                                item.kind == MediaKind.Episode && item.identity.season == season && item.identity.episode == episode
                            } else {
                                item.kind == MediaKind.Movie
                            }
                        }
                    }
                    else -> emptyList()
                }
                if (targets.isEmpty()) continue
                val adapter = mediaServerAdapter(conn)
                for (item in targets) {
                    runCatching {
                        if (isFinished) {
                            adapter.setWatched(conn, token, item, true)
                        } else {
                            adapter.reportProgress(conn, token, item, positionMs, paused)
                        }
                    }
                }
            }
        }
    }

    fun stopSession(
        context: Context,
        profileId: String,
        connectionId: String,
        itemId: String,
        playbackSessionId: String,
        positionMs: Long,
    ) {
        if (playbackSessionId.isBlank()) return
        val appContext = context.applicationContext
        scope.launch {
            val conn = MediaServerStore.connections(appContext, profileId).firstOrNull { it.id == connectionId } ?: return@launch
            val token = MediaServerStore.token(appContext, conn) ?: return@launch
            val item = MediaServerStore.observeItems(appContext, profileId).value
                .ifEmpty { MediaServerStore.loadItems(appContext, profileId) }
                .firstOrNull { it.connectionId == connectionId && it.id == itemId } ?: return@launch
            runCatching {
                mediaServerAdapter(conn).stopPlayback(conn, token, item, playbackSessionId, positionMs)
            }
        }
    }
}
