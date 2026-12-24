package app.harbor.android.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local P2P torrent engine for Android, backed by PC's Rust engine (`librqbit` + Axum HTTP
 * streaming server) compiled into `harbor-core-jni`.
 *
 * Mirrors PC's:
 * - `src/lib/torrent/local-engine.ts`
 * - `src/lib/torrent/engine-stats.ts`
 * - `src/lib/torrent/magnet.ts`
 * - `src/lib/torrent/stremio-stream.ts`
 */
object TorrentEngine {
    private const val TAG = "TorrentEngine"
    private val configured = AtomicBoolean(false)
    /** Adds and late removals outlive the screen that asked for them. */
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundFailures)
    /** Resolves under way per torrent, so a cancelled one doesn't remove a torrent another is opening. */
    private val inFlight = ConcurrentHashMap<String, Int>()

    private val LOCAL_STREAM_URL = Regex("""^http://(?:127\.0\.0\.1|localhost):(\d+)/stream/([a-fA-F0-9]{40})/(\d+)""")
    private val HEX40 = Regex("""^[a-fA-F0-9]{40}$""")

    /** True when `libharbor_core_jni.so` loaded cleanly. */
    val available: Boolean get() = HarborCore.available

    @Serializable
    data class EngineStatus(
        val ready: Boolean = false,
        val port: Int? = null,
        @SerialName("active_torrents") val activeTorrents: Int = 0,
        @SerialName("last_error") val lastError: String? = null,
        @SerialName("dht_tier") val dhtTier: Int = 0,
        @SerialName("dht_nodes") val dhtNodes: Int = 0,
    )

    @Serializable
    data class EngineFile(
        val idx: Int,
        val name: String,
        val path: String,
        val length: Long,
    )

    @Serializable
    data class AddResult(
        @SerialName("info_hash") val infoHash: String,
        val files: List<EngineFile> = emptyList(),
        @SerialName("stream_base") val streamBase: String,
        @SerialName("already_managed") val alreadyManaged: Boolean = false,
    )

    @Serializable
    data class EngineStats(
        val peers: Int = 0,
        val unchoked: Int = 0,
        val downloaded: Long = 0L,
        val downloadSpeed: Long = 0L,
        val streamProgress: Long = 0L,
        val streamLen: Long = 0L,
        val peerSearchRunning: Boolean = false,
        val finished: Boolean = false,
        val state: String = "",
    ) {
        val activePeers: Int get() = if (unchoked > 0) unchoked else peers
        val progressPercent: Int?
            get() = if (streamLen > 0L) ((streamProgress * 100L) / streamLen).toInt().coerceIn(0, 100) else null
    }

    @Serializable
    data class TorrentListItem(
        val infoHash: String,
        val name: String,
        val downloaded: Long = 0L,
        val total: Long = 0L,
        val downloadSpeed: Long = 0L,
        val finished: Boolean = false,
        val paused: Boolean = false,
        val state: String = "",
    )

    data class StreamRef(val infoHash: String, val fileIdx: Int)

    // ---- JNI declarations (implemented in harbor-core-jni/src/torrent_engine/mod.rs) ----
    @JvmStatic private external fun nativeConfigure(
        dataDir: String,
        enabled: Boolean,
        deferStart: Boolean,
        retentionHours: Long,
        maxGb: Long,
        uploadLimitKbps: Int,
        disableUpload: Boolean,
    ): String

    @JvmStatic private external fun nativeSetEnabled(enabled: Boolean): String
    @JvmStatic private external fun nativeStatus(): String
    @JvmStatic private external fun nativeAdd(magnet: String, trackersJson: String, fileIdx: Int): String
    @JvmStatic private external fun nativeSelect(infoHash: String, fileIdx: Int): String
    @JvmStatic private external fun nativeStats(infoHash: String, fileIdx: Int): String
    @JvmStatic private external fun nativeList(): String
    @JvmStatic private external fun nativePause(infoHash: String): String
    @JvmStatic private external fun nativeResume(infoHash: String): String
    @JvmStatic private external fun nativeRemove(infoHash: String, deleteFiles: Boolean): String
    @JvmStatic private external fun nativeSetOptions(
        retentionHours: Long,
        maxGb: Long,
        uploadLimitKbps: Int,
        disableUpload: Boolean,
        restart: Boolean,
    ): String
    @JvmStatic private external fun nativeRestart(): String
    @JvmStatic private external fun nativeHardReset(): String
    @JvmStatic private external fun nativeStop(): String

    /** True when local P2P playback is permitted by settings and the native library is available. */
    fun localAllowed(settings: AppSettings): Boolean =
        available && !settings.torrentsDisabled && settings.directTorrentStream

    /** Configures the engine with Android's `filesDir` (not `cacheDir`, matching PC's `p2p_android.rs`). */
    fun configure(context: Context, settings: AppSettings) {
        if (!available) return
        val enabled = !settings.torrentsDisabled && settings.directTorrentStream
        runCatching {
            nativeConfigure(
                dataDir = context.filesDir.absolutePath,
                enabled = enabled,
                deferStart = settings.deferTorrentEngine,
                retentionHours = settings.streamCacheRetentionHours.toLong(),
                maxGb = settings.streamCacheMaxGb.toLong(),
                uploadLimitKbps = settings.torrentUploadLimitKbps,
                disableUpload = settings.torrentDisableUpload,
            )
            configured.set(true)
        }.onFailure { Log.w(TAG, "configure failed", it) }
    }

    /** Applies updated settings to the running engine without wiping cached data. */
    suspend fun syncSettings(settings: AppSettings, restart: Boolean = false): EngineStatus? = withContext(Dispatchers.IO) {
        if (!available || !configured.get()) return@withContext null
        val enabled = !settings.torrentsDisabled && settings.directTorrentStream
        runCatching {
            nativeSetEnabled(enabled)
            val raw = nativeSetOptions(
                retentionHours = settings.streamCacheRetentionHours.toLong(),
                maxGb = settings.streamCacheMaxGb.toLong(),
                uploadLimitKbps = settings.torrentUploadLimitKbps,
                disableUpload = settings.torrentDisableUpload,
                restart = restart && enabled,
            )
            decodeStatus(raw)
        }.onFailure { Log.w(TAG, "syncSettings failed", it) }.getOrNull()
    }

    suspend fun status(): EngineStatus? = withContext(Dispatchers.IO) {
        if (!available) return@withContext null
        runCatching { decodeStatus(nativeStatus()) }.getOrNull()
    }

    suspend fun stats(infoHash: String, fileIdx: Int? = null): EngineStats? = withContext(Dispatchers.IO) {
        if (!available) return@withContext null
        runCatching {
            val raw = nativeStats(infoHash.lowercase(), fileIdx ?: -1)
            val obj = Net.json.parseToJsonElement(raw).jsonObject
            if (obj["error"] != null) return@withContext null
            Net.json.decodeFromJsonElement(EngineStats.serializer(), obj)
        }.getOrNull()
    }

    suspend fun list(): List<TorrentListItem> = withContext(Dispatchers.IO) {
        if (!available) return@withContext emptyList()
        runCatching {
            val raw = nativeList()
            Net.json.decodeFromString(ListSerializer(TorrentListItem.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    suspend fun pause(infoHash: String) = withContext(Dispatchers.IO) {
        if (!available) return@withContext
        runCatching { nativePause(infoHash.lowercase()) }.onFailure { Log.w(TAG, "pause failed", it) }
    }

    suspend fun resume(infoHash: String) = withContext(Dispatchers.IO) {
        if (!available) return@withContext
        runCatching { nativeResume(infoHash.lowercase()) }.onFailure { Log.w(TAG, "resume failed", it) }
    }

    suspend fun remove(infoHash: String, deleteFiles: Boolean) = withContext(Dispatchers.IO) {
        if (!available) return@withContext
        runCatching { nativeRemove(infoHash.lowercase(), deleteFiles) }.onFailure { Log.w(TAG, "remove failed", it) }
    }

    suspend fun restart(): EngineStatus? = withContext(Dispatchers.IO) {
        if (!available) return@withContext null
        runCatching { decodeStatus(nativeRestart()) }.onFailure { Log.w(TAG, "restart failed", it) }.getOrNull()
    }

    suspend fun hardReset(): EngineStatus? = withContext(Dispatchers.IO) {
        if (!available) return@withContext null
        runCatching { decodeStatus(nativeHardReset()) }.onFailure { Log.w(TAG, "hardReset failed", it) }.getOrNull()
    }

    /**
     * Extracts tracker URLs from Stremio stream `sources` (mirrors `stremio-stream.ts:trackersFromSources`).
     */
    fun trackersFromSources(sources: List<String>?): List<String> {
        if (sources.isNullOrEmpty()) return emptyList()
        val out = ArrayList<String>()
        for (s in sources) {
            when {
                s.startsWith("tracker:") -> out += s.removePrefix("tracker:")
                s.startsWith("dht:") -> continue
                s.startsWith("udp://") || s.startsWith("http://") || s.startsWith("https://") ||
                    s.startsWith("ws://") || s.startsWith("wss://") -> out += s
            }
        }
        return out
    }

    /** True when `url` is served by Harbor's local torrent HTTP server. */
    fun isLocalEngineUrl(url: String?): Boolean = url != null && LOCAL_STREAM_URL.containsMatchIn(url)

    /** Extracts `(infoHash, fileIdx)` from a local torrent engine stream URL. */
    fun parseLocalEngineUrl(url: String?): StreamRef? {
        if (url == null) return null
        val m = LOCAL_STREAM_URL.find(url) ?: return null
        val hash = m.groupValues[2].lowercase()
        val idx = m.groupValues[3].toIntOrNull() ?: return null
        return StreamRef(hash, idx)
    }

    /**
     * Resolves a Stremio torrent stream into a playable local HTTP stream URL
     * (`http://127.0.0.1:<port>/stream/<infoHash>/<fileIdx>`).
     *
     * Mirrors PC's `resolve.ts:tryLocalEngine`: add, pick the file with the same episode rules debrid
     * uses (so a season pack plays the asked-for episode, not its biggest file), select it, and drop a
     * torrent this call added if the pick fails or the caller cancels.
     */
    suspend fun resolve(stream: Stream, settings: AppSettings, selection: StreamSelection = StreamSelection()): String = withContext(Dispatchers.IO) {
        if (!available) error("Local torrent engine is unavailable on this device.")
        if (settings.torrentsDisabled) error("P2P streaming is disabled in Settings.")
        if (!settings.directTorrentStream) error("Local P2P streaming is turned off in Settings.")
        val rawHash = stream.infoHash?.trim()?.lowercase()
            ?: error("Torrent stream has no infoHash.")
        if (!HEX40.matches(rawHash)) error("Invalid torrent infoHash.")

        // Ensure the engine is enabled in case the user toggled it on after launch.
        nativeSetEnabled(true)

        val trackers = trackersFromSources(stream.sources)
        val magnet = "magnet:?xt=urn:btih:$rawHash"
        val trackersJson = Net.json.encodeToString(ListSerializer(String.serializer()), trackers)
        val requestedIdx = stream.fileIdx?.takeIf { it >= 0 } ?: -1

        inFlight.merge(rawHash, 1) { a, b -> a + b }
        var abandoned: String? = null
        try {
            val added = add(magnet, trackersJson, requestedIdx)
            var handedOff = false
            try {
                ensureActive()
                if (added.files.isEmpty()) error("Torrent engine: the torrent lists no files.")
                val chosenIdx = pickFileIdx(added, stream, selection)
                val selectRaw = nativeSelect(added.infoHash, chosenIdx)
                val selectObj = Net.json.parseToJsonElement(selectRaw).jsonObject
                selectObj["error"]?.jsonPrimitive?.contentOrNull?.let { err ->
                    error("Torrent file selection failed: $err")
                }
                ensureActive()
                handedOff = true
                "${added.streamBase}/${added.infoHash}/$chosenIdx"
            } finally {
                if (!handedOff && !added.alreadyManaged) abandoned = added.infoHash
            }
        } finally {
            inFlight.computeIfPresent(rawHash) { _, n -> (n - 1).takeIf { it > 0 } }
            abandoned?.let(::scheduleAbandonedRemoval)
        }
    }

    /**
     * `nativeAdd` blocks (up to a minute while metadata arrives) and can't be interrupted, so it runs
     * outside the caller. A caller that gives up returns at once; the torrent it started is removed
     * as soon as the add lands, unless the engine already had it.
     */
    private suspend fun add(magnet: String, trackersJson: String, requestedIdx: Int): AddResult {
        val pending = cleanupScope.async { decodeAdd(nativeAdd(magnet, trackersJson, requestedIdx)) }
        return try {
            pending.await()
        } catch (e: CancellationException) {
            cleanupScope.launch {
                val late = runCatching { pending.await() }.getOrNull() ?: return@launch
                if (!late.alreadyManaged) scheduleAbandonedRemoval(late.infoHash)
            }
            throw e
        }
    }

    private fun decodeAdd(raw: String): AddResult {
        val addObj = Net.json.parseToJsonElement(raw).jsonObject
        addObj["error"]?.jsonPrimitive?.contentOrNull?.let { err ->
            error("Torrent engine: $err")
        }
        return Net.json.decodeFromJsonElement(AddResult.serializer(), addObj)
    }

    /** Mirrors PC `scheduleAbandonedTorrentRemoval`: no one is using it, so it shouldn't keep downloading. */
    private fun scheduleAbandonedRemoval(infoHash: String) {
        val hash = infoHash.lowercase()
        cleanupScope.launch {
            // Another resolve of the same torrent (you picked it again) keeps it.
            if ((inFlight[hash] ?: 0) > 0) return@launch
            remove(hash, deleteFiles = true)
        }
    }

    /**
     * Called when playback of a local P2P stream ends or switches away.
     * Mirrors PC's `keepStreamDownloadsInBackground` and `streamCacheRetentionHours == 0`:
     * stops seeding/downloading immediately unless background downloads are enabled.
     */
    suspend fun onPlaybackEnded(infoHash: String, settings: AppSettings) = withContext(Dispatchers.IO) {
        if (!available || settings.keepStreamDownloadsInBackground) return@withContext
        val hash = infoHash.lowercase()
        if (settings.streamCacheRetentionHours <= 0) {
            remove(hash, deleteFiles = true)
        } else {
            pause(hash)
        }
    }

    /**
     * Mirrors PC `selectEngineFileIdx`: the same rules debrid uses (`FileSelection.pick`), so an episode
     * from a season pack has to be confirmed by its name, and an exact-file retry plays only that file.
     */
    private fun pickFileIdx(added: AddResult, stream: Stream, selection: StreamSelection): Int {
        val files = added.files.map { SelectionFile(it.idx.toString(), it.path.ifBlank { it.name }, it.length) }
        val position = stream.fileIdx?.takeIf { it >= 0 }?.let { idx -> added.files.indexOfFirst { it.idx == idx } }?.takeIf { it >= 0 }
        val picked = FileSelection.pick(files, position, stream.behaviorHints?.filename, selection, provider = null, hash = added.infoHash)
        return picked.id?.toIntOrNull() ?: error("Torrent engine: no file to play.")
    }

    private fun decodeStatus(raw: String): EngineStatus? {
        val obj = Net.json.parseToJsonElement(raw).jsonObject
        if (obj["error"] != null) return null
        return Net.json.decodeFromJsonElement(EngineStatus.serializer(), obj)
    }

    /** Formats download speed identically to PC's `p2p-status-chip.tsx:fmtSpeed`. */
    fun formatSpeed(bytesPerSec: Long): String = when {
        bytesPerSec >= 1024L * 1024L -> "%.1f MB/s".format(bytesPerSec / (1024.0 * 1024.0))
        bytesPerSec >= 1024L -> "${bytesPerSec / 1024L} KB/s"
        else -> "0 KB/s"
    }
}
