package app.harbor.android.player

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import app.harbor.android.data.Net
import app.harbor.android.data.StreamFit
import app.harbor.android.data.StreamLoadingSettings
import app.harbor.android.data.TorrentEngine
import java.io.File

/**
 * Settings → Playback buffering: several connections for one video, and its loaded part kept on the
 * device's storage. Either player opens the address [open] gives it, on Harbor's own bridge ([NetRelay]);
 * one video at a time, until the next [open] or [close].
 */
class StreamBoost(context: Context) {
    private val app = context.applicationContext
    private var current: ParallelStream? = null

    /** Whether the player is reading through it. */
    val active: Boolean get() = current != null

    /** The address the player should open for [url]: [url] itself when there's nothing to add. */
    fun open(url: String, headers: Map<String, String>, settings: StreamLoadingSettings, filename: String?): String {
        close()
        if (!settings.parallelConnections && !settings.streamDiskCache) return url
        if (!url.startsWith("http", ignoreCase = true) || TorrentEngine.isLocalEngineUrl(url)) return url
        val name = url.substringBefore('?').substringAfterLast('/')
        if (listOf(name, filename.orEmpty()).any { MANIFEST.containsMatchIn(it) }) return url
        val small = StreamFit.constrainedTv || lowMemory()
        val connections = if (!settings.parallelConnections) 1 else settings.parallelConnectionCount.coerceIn(2, 4).let { if (small) 2 else it }
        val store = (if (settings.streamDiskCache) storage(settings.streamDiskCacheGb) else null)
            ?: memory(small)
        val all = if (headers.keys.any { it.equals("User-Agent", true) }) headers else headers + ("User-Agent" to Net.USER_AGENT)
        val stream = ParallelStream(Net.client, url, all, connections, store, report = { Log.d(TAG, it) })
        // One connection until the video's length says how much it needs (see loadedMs).
        stream.needed = 1
        val address = NetRelay.serve(stream, name)
        if (address == null) { stream.close(); return url }
        current = stream
        Log.i(TAG, "connections=$connections pieces=${store.places}x${store.pieceBytes / 1024}K storage=${store is DiskPieces}")
        return address
    }

    /** How far the video is loaded, as a time: the file's bytes stand in for its length, so it's an estimate. */
    fun loadedMs(durationMs: Long): Long {
        val stream = current ?: return 0
        if (durationMs > 0 && stream.size > 0) stream.needed = stream.size * 1000 / durationMs
        val until = stream.loadedUntil()
        return if (until <= 0 || stream.size <= 0) 0 else (durationMs * (until.toDouble() / stream.size)).toLong()
    }

    fun close() {
        val old = current ?: return
        current = null
        NetRelay.forget(old)
        Thread({ old.close() }, "harbor-stream-close").start()
    }

    private fun totalMemory(): Long = runCatching {
        ActivityManager.MemoryInfo().also(app.getSystemService(ActivityManager::class.java)::getMemoryInfo).totalMem
    }.getOrDefault(0L)
    private fun lowMemory() = totalMemory() < 2_500L * MB

    /** Outside the app's own small heap where Android allows it (8.1 on). */
    private fun memory(small: Boolean): PieceStore {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O_MR1) return MemoryPieces(12, if (small) MB else 2 * MB)
        return MemoryPieces(if (small) 12 else if (totalMemory() >= 5_500L * MB) 32 else 16, if (small) MB else 4 * MB, allocate = { bytes ->
            // The mapping keeps the memory after the handle is closed.
            android.os.SharedMemory.create("stream", bytes).use { it.mapReadWrite() }
        }, free = android.os.SharedMemory::unmap)
    }

    private fun storage(gb: Int): PieceStore? = runCatching {
        val bytes = cacheBytes(app.cacheDir.usableSpace, gb)
        if (bytes == 0L) return null
        val dir = File(app.cacheDir, "stream").apply { mkdirs() }
        DiskPieces(File.createTempFile("video", null, dir), (bytes / (4 * MB)).toInt(), 4 * MB)
    }.onFailure { Log.w(TAG, "no storage for the stream", it) }.getOrNull()

    companion object {
        private const val TAG = "HarborBoost"
        private const val MB = 1024 * 1024
        private const val GB = 1024L * MB
        private val MANIFEST = Regex("""\.(m3u8?|mpd|ism)$""", RegexOption.IGNORE_CASE)

        /** The storage one video may use: [gb], or a tenth of what's free for 0. 2 GB always stays free; 0 when too little is left. */
        internal fun cacheBytes(free: Long, gb: Int): Long {
            val wanted = if (gb > 0) gb * GB else (free / 10).coerceAtLeast(GB)
            return minOf(wanted, free - 2 * GB).takeIf { it >= 512L * MB } ?: 0L
        }
    }
}
