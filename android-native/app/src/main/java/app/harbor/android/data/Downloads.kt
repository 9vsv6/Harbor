package app.harbor.android.data

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Environment
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import kotlin.random.Random

@Serializable
data class SavedDownload(
    val downloadId: Long,
    val metaId: String,
    val type: String,
    val videoId: String,
    val title: String,
    val poster: String? = null,
    val file: String,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) @kotlinx.serialization.EncodeDefault val addedAt: Long = System.currentTimeMillis(),
    val addonId: String? = null,
    val sourceName: String? = null,
    val playbackFailed: Boolean = false,
    val deletePending: Boolean = false,
    val fileIdentity: FileIdentity? = null,
    val sourceStream: Stream? = null,
)

data class DownloadState(val item: SavedDownload, val status: Int, val done: Long, val total: Long, val issue: String? = null, /** Paused by you, not waiting for the network. */ val held: Boolean = false) {
    val finished get() = status == DownloadManager.STATUS_SUCCESSFUL
    val failed get() = status == DownloadManager.STATUS_FAILED
    val paused get() = status == DownloadManager.STATUS_PAUSED
    val progress get() = if (total > 0) (done.coerceIn(0, total).toDouble() / total).toFloat() else 0f
}

@Serializable
private data class TransferRecord(
    val item: SavedDownload,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val checkpoint: DownloadCheckpoint? = null,
    val size: Long? = null,
    val failure: String? = null,
    val attempts: Int = 0,
    val refreshed: Boolean = false,
    /** Stopped by you, until you start it again. */
    val paused: Boolean = false,
)

internal class OfflineFile(val item: SavedDownload, val size: Long)

internal class DownloadPlayback {
    internal val held = mutableMapOf<Long, OfflineFile>()
    internal var closed = false
}

/** Disk operations are called on IO. Positive IDs are existing Android DownloadManager entries. */
object Downloads {
    private val legacySerializer = ListSerializer(SavedDownload.serializer())
    private val transferSerializer = ListSerializer(TransferRecord.serializer())
    private var loadedRecords: Map<Long, TransferRecord>? = null
    private val playback = mutableSetOf<DownloadPlayback>()
    private var active: Pair<Long, DownloadTransfer>? = null

    private fun manager(context: Context) = context.getSystemService(DownloadManager::class.java)
    private fun prefs(context: Context) = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private fun legacy(context: Context): List<SavedDownload> =
        Net.json.decodeFromString(legacySerializer, prefs(context).getString("items", "[]") ?: "[]")

    private fun storeLegacy(context: Context, items: List<SavedDownload>) {
        check(prefs(context).edit().putString("items", Net.json.encodeToString(legacySerializer, items)).commit()) {
            "Couldn't update downloads"
        }
    }

    private fun directory(context: Context) = context.noBackupFilesDir.resolve("videos")
    private fun journal(context: Context) = AtomicFile(context.noBackupFilesDir.resolve("video-downloads.json"))

    private fun records(context: Context): Map<Long, TransferRecord> = loadedRecords ?: (try {
        journal(context).openRead().bufferedReader().use {
            Net.json.decodeFromString(transferSerializer, it.readText()).associateBy { record -> record.item.downloadId }
        }
    } catch (_: FileNotFoundException) {
        emptyMap()
    }).also { loadedRecords = it }

    private fun store(context: Context, id: Long, record: TransferRecord?) {
        val updated = records(context).toMutableMap()
        if (record == null) updated.remove(id) else updated[id] = record
        val journal = journal(context)
        val output = journal.startWrite()
        try {
            output.write(Net.json.encodeToString(transferSerializer, updated.values.toList()).toByteArray())
            output.fd.sync()
            journal.finishWrite(output)
        } catch (error: Exception) {
            journal.failWrite(output)
            throw error
        }
        loadedRecords = updated
    }

    private fun folder(context: Context, item: SavedDownload): List<File> = if (item.downloadId < 0) {
        listOf(directory(context))
    } else {
        listOfNotNull(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), context.filesDir)
    }

    private fun file(context: Context, item: SavedDownload): File? =
        folder(context, item).firstNotNullOfOrNull { DownloadPolicy.child(it, item.file) }

    private fun part(context: Context, item: SavedDownload): File? =
        DownloadPolicy.child(directory(context), item.file + ".part")

    fun canSave(stream: Stream): Boolean = stream.url?.let { DownloadPolicy.url(it) } != null || app.harbor.android.data.mediaserver.MediaServerSources.isCopy(stream)

    /** Use the playback ranking, skipping sources that cannot yield a downloadable file. */
    internal suspend fun resolve(ranked: List<RankedStream>, repository: Repository): Ready? {
        val primary = repository.debrid.value
        val accounts = repository.debridAccounts()
        val candidates = ranked.asSequence().filter {
            canSave(it.stream) || it.stream.library != null || primary != null && it.stream.p2p
        }.take(3)
        val failures = mutableListOf<ResolveFailure>()
        for (candidate in candidates) {
            currentCoroutineContext().ensureActive()
            try {
                val ready = Playback.resolve(candidate.stream, primary, candidate.addon.manifest.id, accounts, candidate.selection)
                if (DownloadPolicy.url(ready.url) != null) return ready
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += providerFailure(error)
            }
        }
        if (failures.isNotEmpty()) throw chooseResolveFailure(failures, ranked.firstOrNull()?.selection ?: StreamSelection())
        return null
    }

    @Synchronized
    internal fun hasDownload(context: Context, metaId: String, type: String, videoId: String): Boolean =
        forVideo(context, metaId, type, videoId).any { !it.failed }

    @Synchronized
    fun enqueue(
        context: Context, url: String, metaId: String, type: String, videoId: String, title: String, poster: String?,
        headers: Map<String, String> = emptyMap(), addonId: String? = null, sourceName: String? = null, fileIdentity: FileIdentity? = null, sourceStream: Stream? = null,
    ): Long {
        val source = requireNotNull(DownloadPolicy.url(url)) { "This source cannot be downloaded securely" }
        val related = forVideo(context, metaId, type, videoId)
        related.firstOrNull { !it.failed }?.let { if (it.held) unpause(context, it.item.downloadId); return it.item.downloadId }
        related.forEach { check(remove(context, it.item)) { "Couldn't replace the previous download" } }
        val dir = directory(context)
        check(dir.isDirectory || dir.mkdirs()) { "Couldn't create the download folder" }
        var id: Long
        var destination: File
        do {
            id = Random.nextLong(Long.MIN_VALUE, 0)
            destination = dir.resolve(DownloadPolicy.filename(title, source, id))
        } while (id in records(context) || destination.exists() || File(destination.path + ".part").exists())
        val item = SavedDownload(id, metaId, type, videoId, title, poster, destination.path, addonId = addonId, sourceName = sourceName, fileIdentity = fileIdentity, sourceStream = sourceStream)
        store(context, id, TransferRecord(item, source.toString(), DownloadPolicy.headers(source, source, headers)))
        if (!DownloadJobService.schedule(context)) {
            store(context, id, TransferRecord(item, failure = "Couldn't schedule the download"))
            error("Couldn't schedule the download")
        }
        DownloadNotifications.askPermission(context)
        return id
    }

    @Synchronized
    fun states(context: Context): List<DownloadState> =
        states(context, records(context).values.map { it.item } + legacy(context))

    private fun forVideo(context: Context, metaId: String, type: String, videoId: String): List<DownloadState> =
        states(context, (records(context).values.map { it.item } + legacy(context)).filter {
            it.metaId == metaId && it.type == type && it.videoId == videoId
        })

    @Synchronized
    internal fun playable(context: Context, item: SavedDownload): SavedDownload? =
        forVideo(context, item.metaId, item.type, item.videoId).firstOrNull {
            it.finished && it.item.downloadId == item.downloadId
        }?.item

    private fun states(context: Context, items: List<SavedDownload>): List<DownloadState> {
        val visible = items.filterNot { it.deletePending && inUse(it.downloadId) }
        val oldIds = visible.filter { it.downloadId >= 0 }.map { it.downloadId }.toLongArray()
        val oldStates = mutableMapOf<Long, DownloadState>()
        if (oldIds.isNotEmpty()) {
            val byId = visible.associateBy { it.downloadId }
            manager(context).query(DownloadManager.Query().setFilterById(*oldIds))?.use { c ->
                val idCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val statusCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                val doneCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val reasonCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val item = byId[id] ?: continue
                    val status = c.getInt(statusCol)
                    val done = c.getLong(doneCol)
                    val total = c.getLong(totalCol).takeIf { it > 0 } ?: done.takeIf { status == DownloadManager.STATUS_SUCCESSFUL } ?: -1
                    val issue = when {
                        item.deletePending -> "Couldn't delete this download"
                        item.playbackFailed -> "Saved file couldn't be played"
                        status == DownloadManager.STATUS_SUCCESSFUL &&
                            file(context, item)?.let { completedFile(status, it, total) } == null -> "Saved file is missing or incomplete"
                        status == DownloadManager.STATUS_FAILED && c.getInt(reasonCol) == DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage"
                        else -> null
                    }
                    oldStates[id] = DownloadState(item, if (issue != null) DownloadManager.STATUS_FAILED else status, done, total, issue)
                }
            }
        }
        val offline = visible.any { it.downloadId < 0 && records(context)[it.downloadId]?.url != null } &&
            context.getSystemService(ConnectivityManager::class.java).activeNetwork == null
        return visible.map { item ->
            if (item.downloadId >= 0) oldStates[item.downloadId] ?: failed(item, if (item.deletePending) "Couldn't delete this download" else "Download no longer available")
            else state(context, records(context).getValue(item.downloadId), offline)
        }.sortedByDescending { it.item.addedAt }
    }

    private fun failed(item: SavedDownload, issue: String) = DownloadState(item, DownloadManager.STATUS_FAILED, 0, 0, issue)

    private fun state(context: Context, record: TransferRecord, offline: Boolean): DownloadState {
        val item = record.item
        val size = record.size
        return when {
            item.deletePending -> failed(item, "Couldn't delete this download")
            item.playbackFailed -> failed(item, "Saved file couldn't be played")
            record.failure != null -> failed(item, record.failure)
            size != null && file(context, item)?.let { completedFile(DownloadManager.STATUS_SUCCESSFUL, it, size) } != null ->
                DownloadState(item, DownloadManager.STATUS_SUCCESSFUL, size, size)
            else -> {
                val done = part(context, item)?.length() ?: 0L
                if (size != null && done != size) return failed(item, "Saved file is missing or incomplete")
                if (record.paused) return DownloadState(item, DownloadManager.STATUS_PAUSED, done, size ?: record.checkpoint?.total ?: -1, "Paused", held = true)
                val status = when {
                    active?.first == item.downloadId -> DownloadManager.STATUS_RUNNING
                    offline || record.attempts > 0 || record.refreshed -> DownloadManager.STATUS_PAUSED
                    else -> DownloadManager.STATUS_PENDING
                }
                DownloadState(item, status, done, size ?: record.checkpoint?.total ?: -1,
                    issue = if (status == DownloadManager.STATUS_PAUSED && !offline) "Waiting to retry" else null)
            }
        }
    }

    internal fun completedFile(status: Int, file: File, expected: Long = file.length()): File? = file.takeIf {
        status == DownloadManager.STATUS_SUCCESSFUL && expected > 0 && it.isFile && it.length() == expected
    }

    private fun inUse(id: Long) = playback.any { id in it.held }

    /** Mark the exact row first. An open file is removed when the player releases it. */
    @Synchronized
    fun remove(context: Context, item: SavedDownload): Boolean {
        return try {
            val id = item.downloadId
            val record = records(context)[id]
            val old = if (id >= 0) legacy(context).firstOrNull { it.downloadId == id } else null
            val current = record?.item ?: old ?: return true
            val pending = current.copy(deletePending = true)
            if (record != null) store(context, id, record.copy(item = pending))
            else storeLegacy(context, legacy(context).map { if (it.downloadId == id) pending else it })
            if (active?.first == id) active?.second?.cancel()
            DownloadNotifications.dismiss(context, id, both = true)
            inUse(id) || delete(context, pending)
        } catch (_: Exception) {
            false
        }
    }

    /** Keeps what has arrived; the queue goes on with the next one. */
    @Synchronized
    fun pause(context: Context, id: Long) {
        val record = records(context)[id]?.takeIf { !it.item.deletePending && it.failure == null && it.size == null && !it.paused } ?: return
        store(context, id, record.copy(paused = true))
        if (active?.first == id) active?.second?.cancel()
        DownloadNotifications.paused(context, record.item, part(context, record.item)?.length() ?: 0L, record.checkpoint?.total ?: -1)
    }

    @Synchronized
    fun unpause(context: Context, id: Long) {
        val record = records(context)[id]?.takeIf { it.paused } ?: return
        // Hours may have passed: its link may be renewed once more, and its tries start over.
        store(context, id, record.copy(paused = false, attempts = 0, refreshed = false))
        DownloadNotifications.dismiss(context, id, both = true)
        DownloadJobService.schedule(context)
    }

    @Synchronized
    internal fun cancel(context: Context, id: Long) {
        records(context)[id]?.takeIf { it.size == null }?.let { remove(context, it.item) }
    }

    private fun delete(context: Context, item: SavedDownload): Boolean {
        val id = item.downloadId
        if (id >= 0) manager(context).remove(id)
        if (!removeFile(file(context, item)) || id < 0 && !removeFile(part(context, item))) return false
        if (id < 0) store(context, id, null)
        else storeLegacy(context, legacy(context).filterNot { it.downloadId == id })
        return true
    }

    private fun removeFile(file: File?): Boolean = file == null || file.delete() || !file.exists()

    internal fun isDownloadPath(context: Context, path: String): Boolean {
        val parent = File(path).parentFile ?: return false
        return parent == directory(context) || parent == context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) || parent == context.filesDir
    }

    @Synchronized
    internal fun acquire(
        context: Context, owner: DownloadPlayback, metaId: String, type: String, videoId: String, path: String?,
    ): OfflineFile? {
        if (owner.closed) return null
        val held = owner.held.values.firstOrNull {
            val item = it.item
            item.file == path && item.metaId == metaId && item.type == type && item.videoId == videoId
        }
        if (held != null) {
            val file = file(context, held.item) ?: return null
            if (completedFile(DownloadManager.STATUS_SUCCESSFUL, file, held.size) == null) return null
            return OfflineFile(held.item, held.size).also { owner.held[held.item.downloadId] = it }
        }
        val state = forVideo(context, metaId, type, videoId).firstOrNull { it.finished && (path == null || it.item.file == path) }
            ?: return null
        return OfflineFile(state.item, state.total).also {
            owner.held[state.item.downloadId] = it
            playback += owner
        }
    }

    @Synchronized
    internal fun release(context: Context, owner: DownloadPlayback, obsolete: List<OfflineFile>? = null) {
        if (obsolete == null) owner.closed = true
        for (lease in obsolete ?: owner.held.values.toList()) {
            val id = lease.item.downloadId
            if (owner.held[id] !== lease) continue
            owner.held.remove(id)
            val item = (records(context)[id]?.item ?: legacy(context).firstOrNull { it.downloadId == id }) ?: continue
            if (item.deletePending && !inUse(id)) remove(context, item)
        }
        if (owner.held.isEmpty()) playback.remove(owner)
    }

    @Synchronized
    internal fun markUnplayable(context: Context, item: SavedDownload) {
        val id = item.downloadId
        val record = records(context)[id]
        if (record != null) store(context, id, record.copy(item = record.item.copy(playbackFailed = true)))
        else if (id >= 0) storeLegacy(context, legacy(context).map { if (it.downloadId == id) it.copy(playbackFailed = true) else it })
    }

    @Synchronized
    fun localReady(context: Context, metaId: String, type: String, videoId: String): Ready? {
        val item = forVideo(context, metaId, type, videoId).firstOrNull { it.finished }?.item ?: return null
        val url = Uri.fromFile(File(item.file)).toString()
        return Ready(item.sourceStream?.copy(url = url, fileIdentity = item.fileIdentity)
            ?: Stream(url = url, infoHash = item.fileIdentity?.infoHash, name = item.sourceName ?: "Saved download", fileIdentity = item.fileIdentity), url, item.addonId)
    }

    private suspend fun freshSource(repository: Repository, item: SavedDownload): Ready? = withTimeoutOrNull(60_000) {
        repository.ready.first { it }
        item.fileIdentity?.let { identity ->
            val source = item.sourceStream ?: Stream(infoHash = identity.infoHash, fileIdentity = identity)
            return@withTimeoutOrNull Playback.retryExact(source.copy(fileIdentity = identity), repository.debrid.value, item.addonId, repository.debridAccounts())
        }
        AddonClient.forgetStreams()
        val ranked = Playback.ranked(repository.addons.value, item.type, item.videoId, repository.debrid.value, repository.settings.value,
            prefer = item.addonId?.let { it to item.sourceName }, accounts = repository.debridAccounts())
        resolve(ranked, repository)
    }

    /** Resolve outside the state lock, then verify the original row is still eligible. */
    suspend fun retry(context: Context, repository: Repository, item: SavedDownload): Long {
        val ready = freshSource(repository, item) ?: error("No downloadable source is available")
        return synchronized(this) {
            val previous = forVideo(context, item.metaId, item.type, item.videoId).firstOrNull { it.item.downloadId == item.downloadId }
            check(previous != null && previous.failed && !previous.item.deletePending) { "This download is no longer eligible for retry" }
            enqueue(context, ready.url, item.metaId, item.type, item.videoId, item.title, item.poster,
                ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty(), ready.addonId, Playback.streamKey(ready.stream), ready.stream.fileIdentity, ready.stream)
        }
    }

    @Synchronized
    internal fun resume(context: Context) {
        (records(context).values.map { it.item } + legacy(context)).filter { it.deletePending && !inUse(it.downloadId) }
            .forEach { remove(context, it) }
        if (hasWork(context)) DownloadJobService.schedule(context, keepPending = true)
    }

    @Synchronized
    internal fun hasWork(context: Context): Boolean = records(context).values.any { record ->
        !record.item.deletePending && record.failure == null && !record.paused &&
            (record.url != null || record.size != null && part(context, record.item)?.isFile == true)
    }

    @Synchronized
    private fun next(context: Context, visited: Set<Long>): TransferRecord? = records(context).values.firstOrNull {
        !it.item.deletePending && it.failure == null && !it.paused && it.item.downloadId !in visited &&
            (it.url != null || it.size != null && part(context, it.item)?.isFile == true)
    }

    internal suspend fun runQueue(context: Context, repository: Repository, session: DownloadJobService.Session) {
        val visited = mutableSetOf<Long>()
        while (true) {
            currentCoroutineContext().ensureActive()
            val run = DownloadTransfer()
            val (record, startingBytes) = synchronized(this) {
                val next = next(context, visited) ?: return
                val startingBytes = part(context, next.item)?.length() ?: 0L
                session.attach(run)
                active = next.item.downloadId to run
                next to startingBytes
            }
            val id = record.item.downloadId
            visited += id
            try {
                runInterruptible {
                    record.size?.let { size ->
                        synchronized(this) {
                            val item = current(context, id, run).item
                            settle(context, item, size)
                            DownloadNotifications.completed(context, item)
                        }
                    } ?: run.fetch(
                        checkNotNull(record.url), record.headers,
                        checkpoint = { synchronized(this) {
                            val entry = current(context, id, run)
                            entry.checkpoint to (part(context, entry.item)?.length() ?: 0L)
                        } },
                        open = { checkpoint, append -> synchronized(this) {
                            val entry = current(context, id, run)
                            val partial = part(context, entry.item) ?: throw IOException()
                            if (!append) {
                                if (!removeFile(partial)) throw IOException()
                                store(context, id, entry.copy(checkpoint = checkpoint))
                            }
                            FileOutputStream(partial, append)
                        } },
                        available = { restarting ->
                            synchronized(this) {
                                val entry = current(context, id, run)
                                directory(context).usableSpace + if (restarting) (part(context, entry.item)?.length() ?: 0L) else 0L
                            }
                        },
                        progress = { done, total -> synchronized(this) {
                            val item = current(context, id, run).item
                            DownloadNotifications.progress(context, item, done, total)
                        } },
                        publish = { size -> synchronized(this) {
                            val entry = current(context, id, run)
                            store(context, id, TransferRecord(entry.item, size = size))
                            settle(context, entry.item, size)
                            DownloadNotifications.completed(context, entry.item)
                        } },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!run.cancelled) {
                    val failure = when (error) {
                        is DownloadFailure -> error
                        is IOException -> DownloadFailure("Connection interrupted", retry = true)
                        else -> DownloadFailure("Couldn't start the download")
                    }
                    var refreshFailure: ResolveFailure? = null
                    val ready = if (failure.refresh && !record.refreshed) {
                        try {
                            run.refresh { freshSource(repository, record.item) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (refreshError: Exception) {
                            refreshFailure = providerFailure(refreshError)
                            null
                        }
                    } else null
                    synchronized(this) {
                        if (!run.cancelled) {
                            val entry = current(context, id, run)
                            val source = ready?.url?.let { DownloadPolicy.url(it) }
                            when {
                                source != null -> store(context, id, entry.copy(item = entry.item.copy(fileIdentity = ready.stream.fileIdentity, sourceStream = ready.stream), url = source.toString(), refreshed = true,
                                    headers = DownloadPolicy.headers(source, source, ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty())))
                                failure.retry && entry.attempts < 4 -> store(context, id, entry.copy(attempts = entry.attempts + 1))
                                else -> fail(context, entry, refreshFailure?.message ?: failure.reason)
                            }
                        }
                    }
                }
            } finally {
                synchronized(this) {
                    if (active?.second === run) {
                        active = null
                        if (session.timedOut) runCatching { recordTimeout(context, id, startingBytes) }
                        DownloadNotifications.dismiss(context, id)
                    }
                }
                session.detach(run)
            }
        }
    }

    private fun recordTimeout(context: Context, id: Long, startingBytes: Long) {
        val record = records(context)[id]?.takeIf { !it.item.deletePending && it.url != null } ?: return
        val bytes = part(context, record.item)?.length() ?: 0L
        if (bytes > startingBytes && record.checkpoint?.validator != null) {
            if (record.attempts > 0) store(context, id, record.copy(attempts = 0))
        } else if (record.attempts < 4) {
            store(context, id, record.copy(attempts = record.attempts + 1))
        } else {
            fail(context, record, "Source didn't make progress across background retries")
        }
    }

    private fun fail(context: Context, record: TransferRecord, reason: String) {
        val cleaned = removeFile(part(context, record.item))
        store(context, record.item.downloadId, TransferRecord(record.item,
            failure = if (cleaned) reason else "Couldn't clean up the incomplete file"))
        // Before, a failure only took the progress notification away, so it ended silently.
        DownloadNotifications.failed(context, record.item)
    }

    private fun current(context: Context, id: Long, run: DownloadTransfer): TransferRecord =
        records(context)[id]?.takeIf { !it.item.deletePending && !run.cancelled && active?.second === run }
            ?: throw IOException("Download cancelled")

    private fun settle(context: Context, item: SavedDownload, size: Long) {
        val final = file(context, item) ?: throw DownloadFailure("Invalid download location")
        val partial = part(context, item) ?: throw DownloadFailure("Invalid download location")
        if (partial.length() != size || !partial.isFile || final.exists() || !partial.renameTo(final)) {
            throw DownloadFailure("Couldn't finalize the download. Check available storage")
        }
    }
}
