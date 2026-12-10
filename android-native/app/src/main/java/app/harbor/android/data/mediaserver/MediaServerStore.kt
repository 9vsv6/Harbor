package app.harbor.android.data.mediaserver

import android.content.Context
import app.harbor.android.data.MAIN_PROFILE
import app.harbor.android.data.Net
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/** Mirrors PC `src/lib/media-server/connections.ts` and `index-store.ts`. */
object MediaServerStore {
    private const val PREFS = "harbor_media_servers"
    private const val CONNECTIONS_KEY = "harbor.media-server.connections.v1"
    private const val TOKEN_PREFIX = "harbor.media-server.token.v1."
    private val connListSerializer = ListSerializer(MediaServerConnection.serializer())
    private val itemListSerializer = ListSerializer(MediaServerItem.serializer())

    private val connectionFlows = ConcurrentHashMap<String, MutableStateFlow<List<MediaServerConnection>>>()
    private val itemFlows = ConcurrentHashMap<String, MutableStateFlow<List<MediaServerItem>>>()
    private val _syncProgress = MutableStateFlow<MediaServerSyncProgress?>(null)
    val syncProgress: StateFlow<MediaServerSyncProgress?> = _syncProgress.asStateFlow()

    internal fun emitSyncProgress(progress: MediaServerSyncProgress) {
        _syncProgress.value = if (progress.active) progress else null
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun allConnections(context: Context): List<MediaServerConnection> {
        val raw = prefs(context).getString(CONNECTIONS_KEY, null) ?: return emptyList()
        return runCatching { Net.json.decodeFromString(connListSerializer, raw) }.getOrDefault(emptyList())
    }

    private fun writeAllConnections(context: Context, list: List<MediaServerConnection>) {
        val encoded = runCatching { Net.json.encodeToString(connListSerializer, list) }.getOrNull() ?: return
        prefs(context).edit().putString(CONNECTIONS_KEY, encoded).apply()
        val byProfile = list.groupBy { it.profileId.ifBlank { MAIN_PROFILE } }
        connectionFlows.forEach { (pid, flow) -> flow.value = byProfile[pid].orEmpty() }
    }

    fun observeConnections(context: Context, profileId: String): StateFlow<List<MediaServerConnection>> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        return connectionFlows.computeIfAbsent(pid) {
            MutableStateFlow(allConnections(context).filter { it.profileId.ifBlank { MAIN_PROFILE } == pid })
        }.asStateFlow()
    }

    fun connections(context: Context, profileId: String): List<MediaServerConnection> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        return observeConnections(context, pid).value
    }

    fun token(context: Context, connection: MediaServerConnection): String? {
        val pid = connection.profileId.ifBlank { MAIN_PROFILE }
        return prefs(context).getString("$TOKEN_PREFIX$pid.${connection.id}", null)
    }

    fun saveConnection(context: Context, connection: MediaServerConnection, token: String? = null) {
        val pid = connection.profileId.ifBlank { MAIN_PROFILE }
        val clean = connection.copy(
            profileId = pid,
            origin = normalizeServerOrigin(connection.origin),
        )
        val next = allConnections(context).filterNot { it.id == clean.id && it.profileId.ifBlank { MAIN_PROFILE } == pid } + clean
        writeAllConnections(context, next)
        if (token != null) {
            prefs(context).edit().putString("$TOKEN_PREFIX$pid.${clean.id}", token).apply()
        }
    }

    fun updateConnection(
        context: Context,
        profileId: String,
        connectionId: String,
        transform: (MediaServerConnection) -> MediaServerConnection,
    ) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val all = allConnections(context)
        val current = all.firstOrNull { it.id == connectionId && it.profileId.ifBlank { MAIN_PROFILE } == pid } ?: return
        val updated = transform(current).copy(profileId = pid)
        saveConnection(context, updated)
    }

    fun removeConnection(context: Context, profileId: String, connectionId: String) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val next = allConnections(context).filterNot { it.id == connectionId && it.profileId.ifBlank { MAIN_PROFILE } == pid }
        writeAllConnections(context, next)
        prefs(context).edit().remove("$TOKEN_PREFIX$pid.$connectionId").apply()
        indexFile(context, pid, connectionId).delete()
        itemFlows[pid]?.let { flow ->
            flow.value = flow.value.filterNot { it.connectionId == connectionId }
        }
    }

    private fun indexDir(context: Context, profileId: String): File {
        val safeProfile = profileId.ifBlank { MAIN_PROFILE }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(context.applicationContext.filesDir, "media_servers/$safeProfile").apply { mkdirs() }
    }

    private fun indexFile(context: Context, profileId: String, connectionId: String): File {
        val safeId = connectionId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(indexDir(context, profileId), "$safeId.json")
    }

    private fun readProfileItemsSync(context: Context, profileId: String): List<MediaServerItem> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val validIds = allConnections(context).filter { it.profileId.ifBlank { MAIN_PROFILE } == pid }.map { it.id }.toSet()
        val dir = indexDir(context, pid)
        val files = dir.listFiles { file -> file.extension == "json" }.orEmpty()
        return files.flatMap { file ->
            runCatching {
                Net.json.decodeFromString(itemListSerializer, file.readText())
                    .filter { it.connectionId in validIds }
            }.getOrDefault(emptyList())
        }
    }

    fun observeItems(context: Context, profileId: String): StateFlow<List<MediaServerItem>> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        return itemFlows.computeIfAbsent(pid) { MutableStateFlow(emptyList()) }.asStateFlow()
    }

    suspend fun loadItems(context: Context, profileId: String): List<MediaServerItem> {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val loaded = withContext(Dispatchers.IO) { readProfileItemsSync(context, pid) }
        itemFlows.computeIfAbsent(pid) { MutableStateFlow(emptyList()) }.value = loaded
        return loaded
    }

    suspend fun replaceConnectionItems(
        context: Context,
        profileId: String,
        connectionId: String,
        items: List<MediaServerItem>,
    ) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        withContext(Dispatchers.IO) {
            val encoded = Net.json.encodeToString(itemListSerializer, items)
            indexFile(context, pid, connectionId).writeText(encoded)
        }
        val flow = itemFlows.computeIfAbsent(pid) { MutableStateFlow(emptyList()) }
        flow.value = flow.value.filterNot { it.connectionId == connectionId } + items
    }

    suspend fun putConnectionItems(
        context: Context,
        profileId: String,
        connectionId: String,
        incoming: List<MediaServerItem>,
        deletedIds: Set<String> = emptySet(),
    ) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val flow = itemFlows.computeIfAbsent(pid) { MutableStateFlow(emptyList()) }
        val existingForConn = flow.value.filter { it.connectionId == connectionId }.associateBy { it.id }.toMutableMap()
        for (id in deletedIds) existingForConn.remove(id)
        for (item in incoming) existingForConn[item.id] = item
        replaceConnectionItems(context, pid, connectionId, existingForConn.values.toList())
    }

    /** Mirrors PC `index-store.ts` `setManualMapping`: overrides the matched TMDB/IMDb identity for an item. */
    suspend fun setManualMapping(
        context: Context,
        profileId: String,
        connectionId: String,
        itemIds: Set<String>,
        tmdbId: Int?,
        imdbId: String?,
    ) {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val flow = itemFlows.computeIfAbsent(pid) { MutableStateFlow(emptyList()) }
        val forConn = flow.value.filter { it.connectionId == connectionId }
        if (forConn.isEmpty()) return
        val updated = forConn.map { item ->
            if (item.id !in itemIds) item
            else item.copy(
                identity = item.identity.copy(
                    tmdbId = tmdbId ?: item.identity.tmdbId,
                    imdbId = imdbId?.takeIf { it.isNotBlank() } ?: item.identity.imdbId,
                ),
            )
        }
        replaceConnectionItems(context, pid, connectionId, updated)
    }

    fun plexDeviceId(context: Context, profileId: String): String {
        val pid = profileId.ifBlank { MAIN_PROFILE }
        val key = "harbor.plex-auth.device.v1.$pid"
        val p = prefs(context)
        val existing = p.getString(key, null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        p.edit().putString(key, created).apply()
        return created
    }
}
