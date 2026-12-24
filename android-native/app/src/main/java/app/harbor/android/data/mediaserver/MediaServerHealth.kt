package app.harbor.android.data.mediaserver

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Mirrors PC `src/lib/media-server/health.ts` and periodic refresh schedule (`connections.ts` `mediaServerSyncDue`).
 */
enum class MediaServerHealthStatus { Checking, Active, Inactive }

object MediaServerHealth {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + app.harbor.android.data.BackgroundFailures)
    private val _health = MutableStateFlow<Map<String, MediaServerHealthStatus>>(emptyMap())
    val health: StateFlow<Map<String, MediaServerHealthStatus>> = _health.asStateFlow()
    private val inflight = ConcurrentHashMap<String, Boolean>()
    private val launchedProfiles = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var lastResumeProbeAt = 0L

    private fun update(id: String, status: MediaServerHealthStatus) {
        if (_health.value[id] == status) return
        _health.value = _health.value + (id to status)
    }

    fun markInactive(connectionId: String) = update(connectionId, MediaServerHealthStatus.Inactive)

    suspend fun probe(context: Context, connection: MediaServerConnection): MediaServerHealthStatus {
        if (!connection.enabled) {
            update(connection.id, MediaServerHealthStatus.Inactive)
            return MediaServerHealthStatus.Inactive
        }
        val token = MediaServerStore.token(context, connection)
        if (token.isNullOrBlank()) {
            update(connection.id, MediaServerHealthStatus.Inactive)
            return MediaServerHealthStatus.Inactive
        }
        if (inflight.putIfAbsent(connection.id, true) != null) {
            return _health.value[connection.id] ?: MediaServerHealthStatus.Checking
        }
        if (connection.id !in _health.value) update(connection.id, MediaServerHealthStatus.Checking)
        return try {
            mediaServerAdapter(connection).libraries(connection, token)
            update(connection.id, MediaServerHealthStatus.Active)
            MediaServerHealthStatus.Active
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            update(connection.id, MediaServerHealthStatus.Inactive)
            MediaServerHealthStatus.Inactive
        } finally {
            inflight.remove(connection.id)
        }
    }

    suspend fun probeAll(context: Context, profileId: String) = coroutineScope {
        val connections = MediaServerStore.connections(context, profileId)
        connections.map { conn -> async { probe(context, conn) } }.awaitAll()
    }

    fun isSyncDue(connection: MediaServerConnection, isLaunch: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        if (!connection.enabled) return false
        return when (connection.refreshInterval) {
            MediaServerRefreshInterval.Manual -> false
            MediaServerRefreshInterval.Launch -> isLaunch
            else -> {
                val interval = connection.refreshInterval.intervalMs ?: return false
                val last = connection.lastSyncAt ?: return true
                now - last >= interval
            }
        }
    }

    /** Called on app foreground/resume (MainActivity.onStart) to probe health and sync due servers. */
    fun onAppResume(context: Context, profileId: String) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lastResumeProbeAt < 30_000L) return
        lastResumeProbeAt = now
        val isLaunch = launchedProfiles.add(profileId)
        scope.launch {
            val connections = MediaServerStore.connections(appContext, profileId)
            if (connections.isEmpty()) return@launch
            probeAll(appContext, profileId)
            for (conn in connections) {
                if (!isSyncDue(conn, isLaunch)) continue
                if (_health.value[conn.id] == MediaServerHealthStatus.Inactive) continue
                runCatching { MediaServerSync.synchronize(appContext, conn) }
            }
        }
    }
}
