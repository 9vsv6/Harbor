package app.harbor.android.player

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import app.harbor.android.data.Net
import app.harbor.android.i18n.I18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * "Add audio" and "Save to Downloads" for the Android player.
 * Mirrors Harbor PC's `src/lib/player/external-audio.ts` and `src-tauri/src/external_audio.rs`.
 */

@Serializable
data class AudioStreamInfo(
    val ordinal: Int,
    val codec: String,
    val channels: Int,
    val sampleRate: Int,
    val language: String? = null,
    val title: String? = null,
    val default: Boolean = false,
)

@Serializable
data class AudioFileInfo(
    val durationSec: Double,
    val streams: List<AudioStreamInfo>,
    val guessedLanguage: String? = null,
)

@Serializable
data class SyncPiece(
    val refStart: Double,
    val refEnd: Double,
    val extStart: Double,
    val speed: Double,
)

@Serializable
data class SyncResult(
    val jobId: String,
    val verdict: String,
    val source: String,
    val outputPath: String? = null,
    val unsyncedPath: String? = null,
    val offsetSec: Double,
    val speed: Double,
    val segments: Int,
    val matched: Int,
    val windows: Int,
    val confidence: Float,
    val verifyWindows: Int,
    val verifyMedianMs: Double,
    val verifyP95Ms: Double,
    val corrected: Boolean,
    val cached: Boolean,
    val cutsUnverified: Boolean = false,
)

enum class SyncStage {
    Prepare,
    Decode,
    Analyze,
    Render,
    Verify,
    Refine,
    Done;

    companion object {
        fun fromWire(value: String): SyncStage = when (value) {
            "prepare" -> Prepare
            "decode" -> Decode
            "analyze" -> Analyze
            "render" -> Render
            "verify" -> Verify
            "refine" -> Refine
            "done" -> Done
            else -> Analyze
        }
    }
}

sealed interface ExternalAudioJob {
    data object Idle : ExternalAudioJob
    data class Probing(val displayName: String) : ExternalAudioJob
    data class Choose(val path: String, val displayName: String, val info: AudioFileInfo) : ExternalAudioJob
    data class Syncing(val jobId: String, val displayName: String, val stage: SyncStage, val progress: Float) : ExternalAudioJob
    data class Done(val displayName: String, val result: SyncResult) : ExternalAudioJob
    data class Mismatch(val path: String, val displayName: String, val result: SyncResult, val language: String?) : ExternalAudioJob
    data class Exporting(val jobId: String, val trackKey: String, val progress: Float) : ExternalAudioJob
    data class Exported(val trackKey: String, val displayName: String, val uri: Uri?) : ExternalAudioJob
    data class Error(val message: String) : ExternalAudioJob
}

val ExternalAudioJob.isBusy: Boolean
    get() = this is ExternalAudioJob.Syncing || this is ExternalAudioJob.Exporting || this is ExternalAudioJob.Probing

sealed interface ExternalAudioAction {
    data object PickFile : ExternalAudioAction
    data class ChooseStream(val ordinal: Int) : ExternalAudioAction
    data class ExportTrack(val trackKey: String) : ExternalAudioAction
    data class RemoveTrack(val trackKey: String) : ExternalAudioAction
    data object AttachAnyway : ExternalAudioAction
    data object RevealExported : ExternalAudioAction
    data object Cancel : ExternalAudioAction
    data object Dismiss : ExternalAudioAction
}

/**
 * JNI bridge to `harbor-core-jni/src/ext_audio.rs` (PC's `audio_align.rs` + headless libmpv).
 */
internal object ExternalAudioNative {
    interface ProgressCallback {
        fun onProgress(stage: String, progress: Double)
    }

    @Volatile private var loaded = false
    val available: Boolean by lazy {
        runCatching {
            System.loadLibrary("mpv")
            System.loadLibrary("harbor_core_jni")
        }.isSuccess.also { loaded = it }
    }

    @JvmStatic external fun nativeCancel(cancel: Boolean)
    @JvmStatic external fun nativeProbe(path: String, displayName: String): String
    @JvmStatic external fun nativeDecodePcm(
        url: String,
        headers: String,
        aid: String,
        startSec: Double,
        lenSec: Double,
        sampleRate: Int,
        channels: String,
        format: String,
        af: String,
        outPath: String,
        caFile: String,
        timeoutSec: Double,
    ): String?
    @JvmStatic external fun nativeAnalyze(
        jobId: String,
        refUrl: String,
        refHeaders: String,
        refAid: String,
        refDurationSec: Double,
        extPath: String,
        extAid: String,
        extDurationSec: Double,
        caFile: String,
        tempDir: String,
        progress: ProgressCallback?,
    ): String
    @JvmStatic external fun nativeVerify(
        jobId: String,
        renderedPath: String,
        piecesJson: String,
        tempDir: String,
    ): String
    @JvmStatic external fun nativeReleaseSession(jobId: String)
    @JvmStatic external fun nativeSpeedStages(speed: Double): String

    fun cancelIfLoaded(cancel: Boolean) {
        if (loaded) runCatching { nativeCancel(cancel) }
    }
}

/**
 * Owns external-audio jobs for one `PlayerActivity` instance.
 * Mirrors `src/lib/player/external-audio.ts` + `src-tauri/src/external_audio.rs`.
 */
class ExternalAudioController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: PlayerState,
    private val engineProvider: () -> Engine,
    private val sourceProvider: () -> PlayingSource,
    private val onPickFileRequested: () -> Unit,
) {
    data class PlayingSource(
        val url: String,
        val headers: Map<String, String>,
        val title: String,
        val durationSec: Double,
        val caFile: File?,
    )

    companion object {
        private const val TAG = "HarborExtAudio"
        private const val CACHE_DIR = "harbor-synced-audio"
        private const val INPUT_DIR = "harbor-ext-audio-in"
        private const val CACHE_KEEP = 6
        private const val CACHE_MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val CACHE_VERSION = 5
        private const val SAMPLE_RATE = 48_000
        private const val SEEK_GRID_MS = 500L
        /** Max duration per temp PCM decode slice (5 min stereo s16 = ~57 MB, deleted immediately). */
        private const val RENDER_CHUNK_SEC = 300.0
        private val MEDIA_EXTENSIONS = setOf(
            "mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "wmv", "flv", "mpg", "mpeg",
        )
    }

    private val workDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "harbor-ext-audio").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val generation = AtomicInteger(0)
    private val cancelled = AtomicBoolean(false)
    private var activeJob: Job? = null
    private var activeJobId: String? = null
    private val keptStreams = LinkedHashMap<String, File>()

    private fun setJob(next: ExternalAudioJob) {
        state.externalAudioJob = next
    }

    private fun setJobFor(started: Int, next: ExternalAudioJob) {
        if (generation.get() == started) state.externalAudioJob = next
    }

    private fun shownPercent(progress: Float): Int = (progress * 100f).roundToInt()

    private fun updateSyncProgress(started: Int, jobId: String, stage: SyncStage, rawProgress: Float) {
        scope.launch(Dispatchers.Main.immediate) {
            if (generation.get() != started) return@launch
            val cur = state.externalAudioJob as? ExternalAudioJob.Syncing ?: return@launch
            if (cur.jobId != jobId) return@launch
            val progress = maxOf(cur.progress, rawProgress.coerceIn(0f, 1f))
            if (stage != cur.stage || shownPercent(progress) != shownPercent(cur.progress)) {
                state.externalAudioJob = cur.copy(stage = stage, progress = progress)
            }
        }
    }

    private fun updateExportProgress(started: Int, jobId: String, rawProgress: Float) {
        scope.launch(Dispatchers.Main.immediate) {
            if (generation.get() != started) return@launch
            val cur = state.externalAudioJob as? ExternalAudioJob.Exporting ?: return@launch
            if (cur.jobId != jobId) return@launch
            val progress = maxOf(cur.progress, rawProgress.coerceIn(0f, 1f))
            if (shownPercent(progress) != shownPercent(cur.progress)) {
                state.externalAudioJob = cur.copy(progress = progress)
            }
        }
    }

    fun dispatch(action: ExternalAudioAction) {
        when (action) {
            ExternalAudioAction.PickFile -> {
                if (!state.externalAudioJob.isBusy) onPickFileRequested()
            }
            is ExternalAudioAction.ChooseStream -> {
                val cur = state.externalAudioJob as? ExternalAudioJob.Choose ?: return
                startSync(cur.path, cur.displayName, action.ordinal, cur.info)
            }
            is ExternalAudioAction.ExportTrack -> {
                if (!state.externalAudioJob.isBusy) startExport(action.trackKey)
            }
            is ExternalAudioAction.RemoveTrack -> removeTrack(action.trackKey)
            ExternalAudioAction.AttachAnyway -> attachAnyway()
            ExternalAudioAction.RevealExported -> revealExported()
            ExternalAudioAction.Cancel -> cancelActive()
            ExternalAudioAction.Dismiss -> {
                if (!state.externalAudioJob.isBusy) {
                    discardKeptStream()
                    setJob(ExternalAudioJob.Idle)
                }
            }
        }
    }

    /** Called by `PlayerActivity` when the system `OpenDocument` picker returns a file `Uri`. */
    fun onFilePicked(uri: Uri) {
        if (state.externalAudioJob.isBusy) return
        val started = generation.get()
        discardKeptStream()
        val displayName = queryDisplayName(uri) ?: "audio"
        setJob(ExternalAudioJob.Probing(displayName))
        cancelled.set(false)
        activeJob = scope.launch {
            try {
                if (!withContext(Dispatchers.IO) { ExternalAudioNative.available }) {
                    throw IllegalStateException("This file could not be read")
                }
                val localFile = withContext(Dispatchers.IO) { copyPickedFile(uri, displayName) }
                if (generation.get() != started) return@launch
                val probeJson = withContext(workDispatcher) {
                    ExternalAudioNative.nativeProbe(localFile.absolutePath, displayName)
                }
                if (generation.get() != started) return@launch
                val info = parseProbeResult(probeJson)
                if (info.streams.size > 1) {
                    setJobFor(started, ExternalAudioJob.Choose(localFile.absolutePath, displayName, info))
                } else {
                    startSync(localFile.absolutePath, displayName, info.streams.firstOrNull()?.ordinal ?: 0, info)
                }
            } catch (e: CancellationException) {
                setJobFor(started, ExternalAudioJob.Idle)
            } catch (e: Throwable) {
                setJobFor(started, ExternalAudioJob.Error(e.message ?: "This file could not be read"))
            }
        }
    }

    /**
     * Cancels any running sync/export and clears status when another film starts or the player
     * closes. Mirrors `resetExternalAudio` in PC's `src/lib/player/external-audio.ts`.
     */
    fun reset() {
        generation.incrementAndGet()
        cancelActiveInternal()
        discardAllKeptStreams()
        if (state.externalAudioJob !is ExternalAudioJob.Idle) {
            setJob(ExternalAudioJob.Idle)
        }
    }

    fun release() {
        reset()
        workDispatcher.close()
    }

    private fun cancelActive() {
        val cur = state.externalAudioJob
        if (cur is ExternalAudioJob.Syncing || cur is ExternalAudioJob.Exporting) {
            cancelActiveInternal()
        }
    }

    private fun cancelActiveInternal() {
        cancelled.set(true)
        ExternalAudioNative.cancelIfLoaded(true)
        activeJob?.cancel()
        activeJob = null
        activeJobId?.let { id ->
            runCatching { ExternalAudioNative.nativeReleaseSession(id) }
            activeJobId = null
        }
    }

    private fun discardKeptStream() {
        val cur = state.externalAudioJob as? ExternalAudioJob.Mismatch ?: return
        val file = synchronized(keptStreams) { keptStreams.remove(cur.result.jobId) }
        file?.let { scope.launch(Dispatchers.IO) { runCatching { it.delete() } } }
    }

    private fun discardAllKeptStreams() {
        val files = synchronized(keptStreams) {
            val all = keptStreams.values.toList()
            keptStreams.clear()
            all
        }
        if (files.isNotEmpty()) {
            scope.launch(Dispatchers.IO) { files.forEach { runCatching { it.delete() } } }
        }
    }

    // ---- Sync pipeline ----

    private fun startSync(path: String, displayName: String, ordinal: Int, info: AudioFileInfo) {
        val started = generation.get()
        val jobId = "sync-${System.currentTimeMillis()}-${(1000..9999).random()}"
        activeJobId = jobId
        cancelled.set(false)
        ExternalAudioNative.cancelIfLoaded(false)
        setJob(ExternalAudioJob.Syncing(jobId, displayName, SyncStage.Prepare, 0f))

        activeJob = scope.launch {
            try {
                val engine = engineProvider()
                if (!engine.supportsExternalAudio) {
                    throw IllegalStateException("Start the film before adding audio.")
                }
                val src = sourceProvider()
                if (src.url.isBlank()) throw IllegalStateException("Start the film before adding audio.")
                if (src.durationSec <= 0.0) throw IllegalStateException("Wait until the film has started, then try again.")
                val tracks = engine.audioTracks()
                val refOrdinal = referenceOrdinal(tracks)
                    ?: throw IllegalStateException("This film has no audio of its own to compare with.")
                val refTrack = tracks.filter { !it.external }.getOrNull(refOrdinal)
                val refAid = refTrack?.key?.substringAfter(':') ?: (refOrdinal + 1).toString()

                val result = withContext(workDispatcher) {
                    runSyncWork(
                        started = started,
                        jobId = jobId,
                        src = src,
                        refOrdinal = refOrdinal,
                        refAid = refAid,
                        extPath = path,
                        displayName = displayName,
                        ordinal = ordinal,
                        info = info,
                    )
                }
                if (generation.get() != started) return@launch
                val language = info.streams.firstOrNull { it.ordinal == ordinal }?.language ?: info.guessedLanguage
                if (result.verdict == "mismatch" || result.outputPath.isNullOrBlank()) {
                    setJobFor(started, ExternalAudioJob.Mismatch(path, displayName, result, language))
                    return@launch
                }
                // Refuse attach if another film started while syncing.
                if (sourceProvider().url != result.source) {
                    throw IllegalStateException("The film changed while the audio was syncing, so it was not added.")
                }
                val title = "${fileStem(displayName)} · ${I18n.tr("Synced")}"
                val ok = withContext(Dispatchers.IO) {
                    engineProvider().addExternalAudio(result.outputPath, title, language)
                }
                if (!ok) throw IllegalStateException("Could not prepare this audio track")
                setJobFor(started, ExternalAudioJob.Done(displayName, result))
            } catch (e: CancellationException) {
                setJobFor(started, ExternalAudioJob.Idle)
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                if (cancelled.get() || msg.contains("cancelled", ignoreCase = true)) {
                    setJobFor(started, ExternalAudioJob.Idle)
                } else {
                    setJobFor(started, ExternalAudioJob.Error(msg.ifBlank { "Something went wrong with this audio." }))
                }
            } finally {
                if (activeJobId == jobId) {
                    activeJobId = null
                    runCatching { ExternalAudioNative.nativeReleaseSession(jobId) }
                }
            }
        }
    }

    private suspend fun runSyncWork(
        started: Int,
        jobId: String,
        src: PlayingSource,
        refOrdinal: Int,
        refAid: String,
        extPath: String,
        displayName: String,
        ordinal: Int,
        info: AudioFileInfo,
    ): SyncResult {
        val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
        pruneCache(dir)
        val extFile = File(extPath)
        val stream = info.streams.firstOrNull { it.ordinal == ordinal }
            ?: throw IllegalStateException("That audio track is not in the file")
        val key = cacheKey(src.url, refOrdinal, displayName, extFile.length(), ordinal)
        val outFile = File(dir, "$key.m4a")
        val metaFile = File(dir, "$key.json")

        if (outFile.isFile && outFile.length() > 0 && metaFile.isFile) {
            val cached = runCatching { Net.json.decodeFromString(SyncResult.serializer(), metaFile.readText()) }.getOrNull()
            if (cached != null) {
                updateSyncProgress(started, jobId, SyncStage.Done, 1f)
                return cached.copy(
                    jobId = jobId,
                    source = src.url,
                    outputPath = outFile.absolutePath,
                    cached = true,
                )
            }
        }

        val decodeHeaders = formatMpvHeaders(src.headers)
        val refUrlForMpv = NetRelay.forMpv(src.url)
        val extAid = (ordinal + 1).toString()
        val tempDir = File(context.cacheDir, "harbor-ext-tmp").apply { mkdirs() }

        updateSyncProgress(started, jobId, SyncStage.Decode, 0.04f)
        val cb = object : ExternalAudioNative.ProgressCallback {
            override fun onProgress(stage: String, progress: Double) {
                updateSyncProgress(started, jobId, SyncStage.fromWire(stage), progress.toFloat())
            }
        }
        val analyzeJson = ExternalAudioNative.nativeAnalyze(
            jobId = jobId,
            refUrl = refUrlForMpv,
            refHeaders = decodeHeaders,
            refAid = refAid,
            refDurationSec = src.durationSec,
            extPath = extPath,
            extAid = extAid,
            extDurationSec = info.durationSec,
            caFile = src.caFile?.absolutePath.orEmpty(),
            tempDir = tempDir.absolutePath,
            progress = cb,
        )
        checkCancelled()
        val analysis = parseAnalyzeResult(analyzeJson)

        var result = SyncResult(
            jobId = jobId,
            verdict = analysis.verdict,
            source = src.url,
            outputPath = null,
            unsyncedPath = null,
            offsetSec = analysis.offsetSec,
            speed = analysis.speed,
            segments = analysis.segments,
            matched = analysis.matched,
            windows = analysis.windows,
            confidence = analysis.confidence,
            verifyWindows = 0,
            verifyMedianMs = 0.0,
            verifyP95Ms = 0.0,
            corrected = false,
            cached = false,
            cutsUnverified = analysis.cutsUnverified,
        )

        if (analysis.verdict == "mismatch") {
            // Keep the chosen stream on its own when the file has several streams, for "Add it anyway".
            if (info.streams.size > 1) {
                val unsyncedFile = File(dir, "$key.unsynced.m4a")
                val dur = if (info.durationSec > 0.0) info.durationSec else analysis.extDurationSec
                val singlePiece = listOf(SyncPiece(0.0, dur, 0.0, 1.0))
                runCatching {
                    renderPiecesToM4a(
                        extPath = extPath,
                        extAid = extAid,
                        pieces = singlePiece,
                        channels = stream.channels,
                        outFile = unsyncedFile,
                        tempDir = tempDir,
                        onProgress = {},
                    )
                    synchronized(keptStreams) { keptStreams[jobId] = unsyncedFile }
                    result = result.copy(unsyncedPath = unsyncedFile.absolutePath)
                }.onFailure { unsyncedFile.delete() }
            }
            updateSyncProgress(started, jobId, SyncStage.Done, 1f)
            return result
        }

        if (analysis.pieces.isEmpty()) {
            throw IllegalStateException("Nothing in this audio matches the film")
        }

        // Render pass 1
        updateSyncProgress(started, jobId, SyncStage.Render, 0.68f)
        renderPiecesToM4a(
            extPath = extPath,
            extAid = extAid,
            pieces = analysis.pieces,
            channels = stream.channels,
            outFile = outFile,
            tempDir = tempDir,
            onProgress = { p -> updateSyncProgress(started, jobId, SyncStage.Render, 0.68f + p * 0.10f) },
        )
        checkCancelled()

        // Verify pass 1 (coarse envelopes + fine GCC-PHAT waveform check)
        updateSyncProgress(started, jobId, SyncStage.Verify, 0.78f)
        var verified = parseVerifyResult(
            ExternalAudioNative.nativeVerify(
                jobId = jobId,
                renderedPath = outFile.absolutePath,
                piecesJson = Net.json.encodeToString(analysis.pieces),
                tempDir = tempDir.absolutePath,
            ),
        )
        checkCancelled()

        // Closed-loop correction pass (mirrors external_audio.rs)
        val correctedPieces = verified.correctedPieces
        if (!correctedPieces.isNullOrEmpty()) {
            val retryFile = File(dir, "$key.retry.m4a")
            try {
                updateSyncProgress(started, jobId, SyncStage.Refine, 0.84f)
                renderPiecesToM4a(
                    extPath = extPath,
                    extAid = extAid,
                    pieces = correctedPieces,
                    channels = stream.channels,
                    outFile = retryFile,
                    tempDir = tempDir,
                    onProgress = { p -> updateSyncProgress(started, jobId, SyncStage.Refine, 0.84f + p * 0.11f) },
                )
                checkCancelled()
                val second = parseVerifyResult(
                    ExternalAudioNative.nativeVerify(
                        jobId = jobId,
                        renderedPath = retryFile.absolutePath,
                        piecesJson = Net.json.encodeToString(correctedPieces),
                        tempDir = tempDir.absolutePath,
                    ),
                )
                val secondBeats = if (second.precise && verified.precise) {
                    second.score < verified.score
                } else {
                    second.coarseScore < verified.coarseScore
                }
                if (secondBeats && retryFile.renameTo(outFile)) {
                    verified = second
                    result = result.copy(corrected = true)
                }
            } finally {
                if (retryFile.exists()) retryFile.delete()
            }
        }

        result = result.copy(
            outputPath = outFile.absolutePath,
            verifyWindows = verified.windows,
            verifyMedianMs = verified.medianMs,
            verifyP95Ms = verified.p95Ms,
        )
        runCatching { metaFile.writeText(Net.json.encodeToString(SyncResult.serializer(), result)) }
        updateSyncProgress(started, jobId, SyncStage.Done, 1f)
        return result
    }

    private fun attachAnyway() {
        val cur = state.externalAudioJob as? ExternalAudioJob.Mismatch ?: return
        val started = generation.get()
        scope.launch {
            try {
                if (sourceProvider().url != cur.result.source) {
                    throw IllegalStateException("The film changed while the audio was syncing, so it was not added.")
                }
                val attachPath = cur.result.unsyncedPath ?: cur.path
                val ok = withContext(Dispatchers.IO) {
                    engineProvider().addExternalAudio(attachPath, fileStem(cur.displayName), cur.language)
                }
                if (!ok) throw IllegalStateException("Could not prepare this audio track")
                synchronized(keptStreams) { keptStreams.remove(cur.result.jobId) }
                setJobFor(started, ExternalAudioJob.Idle)
            } catch (e: Throwable) {
                setJobFor(started, ExternalAudioJob.Error(e.message ?: "Something went wrong with this audio."))
            }
        }
    }

    private fun removeTrack(trackKey: String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { engineProvider().removeExternalAudio(trackKey) }
            result.onFailure { err ->
                // A running sync or save keeps its card and Cancel button (PC commit 7c078f7c4).
                if (!state.externalAudioJob.isBusy) {
                    setJob(ExternalAudioJob.Error(err.message ?: "Only added audio can be removed"))
                }
            }
        }
    }

    // ---- Export track to Downloads ----

    private fun startExport(trackKey: String) {
        val started = generation.get()
        val jobId = "export-${System.currentTimeMillis()}-${(1000..9999).random()}"
        activeJobId = jobId
        cancelled.set(false)
        ExternalAudioNative.cancelIfLoaded(false)
        setJob(ExternalAudioJob.Exporting(jobId, trackKey, 0f))

        activeJob = scope.launch {
            try {
                val engine = engineProvider()
                val tracks = engine.audioTracks()
                val idx = tracks.indexOfFirst { it.key == trackKey }
                if (idx < 0) throw IllegalStateException("That audio track is no longer available")
                val track = tracks[idx]
                val src = sourceProvider()
                val film = filmName(src.title, src.url)
                val label = trackExportLabel(track, idx)
                val stem = safeFileStem("$film - $label")

                val (savedName, savedUri) = withContext(workDispatcher) {
                    exportTrackWork(started, jobId, src, track, stem)
                }
                setJobFor(started, ExternalAudioJob.Exported(trackKey, savedName, savedUri))
            } catch (e: CancellationException) {
                setJobFor(started, ExternalAudioJob.Idle)
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                if (cancelled.get() || msg.contains("cancelled", ignoreCase = true)) {
                    setJobFor(started, ExternalAudioJob.Idle)
                } else {
                    setJobFor(started, ExternalAudioJob.Error(msg.ifBlank { "Could not save this audio track" }))
                }
            } finally {
                if (activeJobId == jobId) activeJobId = null
            }
        }
    }

    private suspend fun exportTrackWork(
        started: Int,
        jobId: String,
        src: PlayingSource,
        track: EngineTrack,
        stem: String,
    ): Pair<String, Uri?> {
        // Fast lossless path: an added external track that is already a single-stream local file.
        if (track.external && !track.externalFilename.isNullOrBlank()) {
            val existing = File(track.externalFilename)
            if (existing.isFile && existing.length() > 0) {
                val ext = existing.extension.lowercase(Locale.ROOT).ifBlank { "m4a" }
                val mime = when (ext) {
                    "mka" -> "audio/x-matroska"
                    "mp3" -> "audio/mpeg"
                    "flac" -> "audio/flac"
                    "opus", "ogg" -> "audio/ogg"
                    "wav" -> "audio/wav"
                    else -> "audio/mp4"
                }
                updateExportProgress(started, jobId, 0.5f)
                val saved = writeToDownloads(existing, "$stem.$ext", mime)
                updateExportProgress(started, jobId, 1f)
                return saved
            }
        }

        if (src.url.isBlank()) throw IllegalStateException("This source cannot be saved")
        val tempDir = File(context.cacheDir, "harbor-ext-tmp").apply { mkdirs() }
        val tempOut = File(tempDir, "$jobId-export.m4a")
        try {
            val dur = src.durationSec.coerceAtLeast(1.0)
            val aid = track.key.substringAfter(':')
            val decodeHeaders = formatMpvHeaders(src.headers)
            val urlForMpv = NetRelay.forMpv(src.url)
            val channels = (track.channels ?: 2).coerceIn(1, 6)
            val piece = listOf(SyncPiece(0.0, dur, 0.0, 1.0))
            renderPiecesToM4a(
                extPath = urlForMpv,
                extAid = aid,
                pieces = piece,
                channels = channels,
                outFile = tempOut,
                tempDir = tempDir,
                headers = decodeHeaders,
                caFile = src.caFile?.absolutePath.orEmpty(),
                onProgress = { p -> updateExportProgress(started, jobId, p * 0.95f) },
            )
            checkCancelled()
            val saved = writeToDownloads(tempOut, "$stem.m4a", "audio/mp4")
            updateExportProgress(started, jobId, 1f)
            return saved
        } finally {
            tempOut.delete()
        }
    }

    private fun writeToDownloads(sourceFile: File, desiredFileName: String, mimeType: String): Pair<String, Uri?> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, desiredFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("The Downloads folder is not available")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("Could not save this audio track")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                val finalName = queryDisplayName(uri) ?: desiredFileName
                return finalName to uri
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("The Downloads folder is not available")
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("The Downloads folder is not available")
            }
            val dest = uniqueDestination(dir, desiredFileName)
                ?: throw IllegalStateException("Could not save this audio track")
            sourceFile.copyTo(dest, overwrite = false)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            return dest.name to Uri.fromFile(dest)
        }
    }

    private fun revealExported() {
        val cur = state.externalAudioJob as? ExternalAudioJob.Exported ?: return
        val intents = listOfNotNull(
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            cur.uri?.let {
                Intent(Intent.ACTION_VIEW).setDataAndType(it, "audio/*")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
        )
        for (intent in intents) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }

    // ---- Piecewise-linear AAC (.m4a) renderer ----

    private suspend fun renderPiecesToM4a(
        extPath: String,
        extAid: String,
        pieces: List<SyncPiece>,
        channels: Int,
        outFile: File,
        tempDir: File,
        headers: String = "",
        caFile: String = "",
        onProgress: (Float) -> Unit,
    ) {
        val layouts = when {
            channels <= 1 -> listOf(Triple("mono", 1, 192_000))
            channels == 2 -> listOf(Triple("stereo", 2, 320_000))
            else -> listOf(Triple("5.1", 6, 512_000), Triple("stereo", 2, 320_000))
        }
        var lastError: Throwable? = null
        for ((layoutName, chCount, bitrate) in layouts) {
            val partial = File(outFile.parentFile ?: tempDir, "${outFile.name}.partial")
            try {
                encodePiecesWithLayout(
                    extPath = extPath,
                    extAid = extAid,
                    pieces = pieces,
                    layoutName = layoutName,
                    channelCount = chCount,
                    bitrate = bitrate,
                    partialFile = partial,
                    tempDir = tempDir,
                    headers = headers,
                    caFile = caFile,
                    onProgress = onProgress,
                )
                if (outFile.exists()) outFile.delete()
                if (!partial.renameTo(outFile)) {
                    partial.copyTo(outFile, overwrite = true)
                    partial.delete()
                }
                return
            } catch (e: CancellationException) {
                partial.delete()
                throw e
            } catch (e: Throwable) {
                partial.delete()
                if (cancelled.get()) throw CancellationException("cancelled")
                lastError = e
                Log.w(TAG, "AAC encode ($layoutName) failed, trying fallback if any", e)
            }
        }
        throw IllegalStateException(
            "Could not write the synced audio" + (lastError?.message?.let { ": $it" }.orEmpty()),
        )
    }

    private suspend fun encodePiecesWithLayout(
        extPath: String,
        extAid: String,
        pieces: List<SyncPiece>,
        layoutName: String,
        channelCount: Int,
        bitrate: Int,
        partialFile: File,
        tempDir: File,
        headers: String,
        caFile: String,
        onProgress: (Float) -> Unit,
    ) {
        val totalSamples = pieces.maxOfOrNull { (it.refEnd * SAMPLE_RATE).roundToLong() }?.coerceAtLeast(1L) ?: 1L
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, channelCount).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var encodedSamples = 0L
        val bufferInfo = MediaCodec.BufferInfo()
        val bytesPerFrame = channelCount * 2

        fun drain(endOfStream: Boolean) {
            var emptyRetries = 0
            while (true) {
                if (endOfStream) checkCancelledSync()
                val outIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream || ++emptyRetries >= 500) return
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        emptyRetries = 0
                        val m = muxer ?: MediaMuxer(partialFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
                        trackIndex = m.addTrack(codec.outputFormat)
                        m.start()
                        muxerStarted = true
                    }
                    outIndex >= 0 -> {
                        emptyRetries = 0
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0 && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer?.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                    }
                }
            }
        }

        fun feedPcm(data: ByteArray, length: Int) {
            var offset = 0
            while (offset < length) {
                val inIndex = codec.dequeueInputBuffer(10_000L)
                if (inIndex >= 0) {
                    val inBuf = codec.getInputBuffer(inIndex) ?: continue
                    inBuf.clear()
                    val toWrite = minOf(inBuf.remaining(), length - offset)
                    val aligned = (toWrite / bytesPerFrame) * bytesPerFrame
                    val chunk = if (aligned > 0) aligned else toWrite
                    inBuf.put(data, offset, chunk)
                    val ptsUs = (encodedSamples * 1_000_000L) / SAMPLE_RATE
                    codec.queueInputBuffer(inIndex, 0, chunk, ptsUs, 0)
                    encodedSamples += chunk / bytesPerFrame
                    offset += chunk
                }
                drain(false)
            }
        }

        fun feedSilence(samples: Long) {
            if (samples <= 0) return
            val zeros = ByteArray(16384 * bytesPerFrame)
            var remaining = samples
            while (remaining > 0) {
                checkCancelledSync()
                val step = minOf(remaining, 16384L).toInt()
                feedPcm(zeros, step * bytesPerFrame)
                remaining -= step
            }
        }

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            var cursor = 0L
            for (piece in pieces) {
                checkCancelled()
                val pStart = maxOf((piece.refStart.coerceAtLeast(0.0) * SAMPLE_RATE).roundToLong(), cursor)
                val pEnd = (piece.refEnd * SAMPLE_RATE).roundToLong()
                if (pEnd <= pStart) continue
                if (pStart > cursor) {
                    feedSilence(pStart - cursor)
                    cursor = pStart
                }
                // Split long pieces into bounded chunks so temp PCM stays small (~57 MB max).
                val chunkSamplesMax = (RENDER_CHUNK_SEC * SAMPLE_RATE).roundToLong()
                var subStart = pStart
                while (subStart < pEnd) {
                    checkCancelled()
                    val subEnd = minOf(subStart + chunkSamplesMax, pEnd)
                    val samples = subEnd - subStart
                    val extStart = (piece.extStart + (subStart.toDouble() / SAMPLE_RATE - piece.refStart) * piece.speed).coerceAtLeast(0.0)
                    val seek = seekPoint(extStart)
                    val lead = extStart - seek
                    val readLen = lead + (samples.toDouble() / SAMPLE_RATE) * piece.speed + 0.5
                    val af = buildPieceFilter(lead, samples, piece.speed, SAMPLE_RATE)

                    val chunkPcm = File(tempDir, "chunk-${System.nanoTime()}.pcm")
                    try {
                        val err = ExternalAudioNative.nativeDecodePcm(
                            url = extPath,
                            headers = headers,
                            aid = extAid,
                            startSec = seek,
                            lenSec = readLen,
                            sampleRate = SAMPLE_RATE,
                            channels = layoutName,
                            format = "s16",
                            af = af,
                            outPath = chunkPcm.absolutePath,
                            caFile = caFile,
                            timeoutSec = (readLen * 2.0).coerceIn(60.0, 600.0),
                        )
                        if (err != null) {
                            if (err == "cancelled") throw CancellationException("cancelled")
                            throw IllegalStateException(err)
                        }
                        val targetBytes = samples * bytesPerFrame
                        var writtenBytes = 0L
                        val ioBuf = ByteArray(16384 * bytesPerFrame)
                        if (chunkPcm.isFile) {
                            FileInputStream(chunkPcm).use { input ->
                                while (writtenBytes < targetBytes) {
                                    checkCancelled()
                                    val want = minOf(ioBuf.size.toLong(), targetBytes - writtenBytes).toInt()
                                    val n = input.read(ioBuf, 0, want)
                                    if (n <= 0) break
                                    feedPcm(ioBuf, n)
                                    writtenBytes += n
                                }
                            }
                        }
                        if (writtenBytes < targetBytes) {
                            val missingSamples = (targetBytes - writtenBytes) / bytesPerFrame
                            feedSilence(missingSamples)
                        }
                    } finally {
                        chunkPcm.delete()
                    }
                    subStart = subEnd
                    cursor = subEnd
                    onProgress((cursor.toFloat() / totalSamples.toFloat()).coerceIn(0f, 1f))
                }
            }

            // Signal EOS and drain remaining AAC packets.
            var eosQueued = false
            for (attempt in 0 until 200) {
                checkCancelledSync()
                val eosIndex = codec.dequeueInputBuffer(10_000L)
                if (eosIndex >= 0) {
                    val ptsUs = (encodedSamples * 1_000_000L) / SAMPLE_RATE
                    codec.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                    break
                }
                drain(false)
            }
            if (eosQueued) drain(true) else drain(false)
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    /**
     * Builds the exact `lavfi` filter chain PC's `audio_align::render_graph` uses for one piece:
     * exact rational `aresample` + `asetrate` speed stages, `atrim`, and `apad`.
     */
    private fun buildPieceFilter(leadSec: Double, targetSamples: Long, speed: Double, sampleRate: Int): String {
        val sameSpeed = abs(speed - 1.0) <= 1e-8
        val stages = if (sameSpeed) emptyList() else parseSpeedStages(ExternalAudioNative.nativeSpeedStages(speed))
        val firstRate = stages.firstOrNull()?.first ?: sampleRate
        val skip = (leadSec * firstRate).roundToLong().coerceAtLeast(0L)
        return buildString {
            append("lavfi=[aresample=").append(firstRate)
            append(",asetpts=N/SR/TB,atrim=start_sample=").append(skip)
            stages.forEachIndexed { idx, (nativeRate, playedRate) ->
                if (idx > 0) append(",aresample=").append(nativeRate)
                append(",asetrate=").append(playedRate)
            }
            if (stages.isNotEmpty()) append(",aresample=").append(sampleRate)
            append(",asetpts=N/SR/TB,apad=whole_len=").append(targetSamples)
            append(",atrim=end_sample=").append(targetSamples)
            append("]")
        }
    }

    private fun seekPoint(extStart: Double): Double {
        val ms = floor(extStart.coerceAtLeast(0.0) * 1000.0).toLong()
        return ((ms / SEEK_GRID_MS - 1L).coerceAtLeast(0L) * SEEK_GRID_MS) / 1000.0
    }

    private suspend fun checkCancelled() {
        coroutineContext.ensureActive()
        checkCancelledSync()
    }

    private fun checkCancelledSync() {
        if (cancelled.get()) throw CancellationException("cancelled")
    }

    // ---- File, cache, and metadata helpers ----

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }

    private fun copyPickedFile(uri: Uri, displayName: String): File {
        val dir = File(context.cacheDir, INPUT_DIR).apply { mkdirs() }
        // Keep only the most recent picked input files to avoid filling cache.
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
        val safeName = safeFileStem(fileStem(displayName))
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT).take(10)
        val out = File(dir, "${System.currentTimeMillis()}_${safeName}${if (ext.isNotEmpty()) ".$ext" else ""}")
        context.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("This file could not be read")
        if (out.length() == 0L) {
            out.delete()
            throw IllegalStateException("This file could not be read")
        }
        return out
    }

    private fun pruneCache(dir: File) {
        val now = System.currentTimeMillis()
        val files = dir.listFiles { f -> f.isFile && f.extension == "m4a" && !f.name.endsWith(".unsynced.m4a") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.forEachIndexed { index, file ->
            val old = (now - file.lastModified()) > CACHE_MAX_AGE_MS
            if (index >= CACHE_KEEP || old) {
                file.delete()
                File(dir, "${file.nameWithoutExtension}.json").delete()
            }
        }
    }

    private fun cacheKey(refUrl: String, refOrdinal: Int, displayName: String, size: Long, ordinal: Int): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(refUrl.toByteArray(Charsets.UTF_8))
        md.update(refOrdinal.toString().toByteArray(Charsets.UTF_8))
        md.update(displayName.toByteArray(Charsets.UTF_8))
        md.update(size.toString().toByteArray(Charsets.UTF_8))
        md.update(ordinal.toString().toByteArray(Charsets.UTF_8))
        md.update(byteArrayOf(CACHE_VERSION.toByte()))
        return md.digest().take(12).joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private fun formatMpvHeaders(headers: Map<String, String>): String {
        val all = if (headers.keys.any { it.equals("User-Agent", true) }) headers
        else headers + ("User-Agent" to Net.USER_AGENT)
        return all.entries.joinToString(",") { (k, v) -> "$k: ${v.replace(",", "\\,")}" }
    }

    /** Mirrors `reference_ordinal` in PC's `src-tauri/src/external_audio.rs`. */
    private fun referenceOrdinal(tracks: List<EngineTrack>): Int? {
        val embedded = tracks.filter { !it.external }
        if (embedded.isEmpty()) return null
        return embedded.indexOfFirst { it.selected }.takeIf { it >= 0 }
            ?: embedded.indexOfFirst { it.default }.takeIf { it >= 0 }
            ?: 0
    }

    private fun fileStem(name: String): String = name.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')

    private fun safeFileStem(name: String): String {
        val cleaned = name.map { c -> if (c.isISOControl() || c in "<>:\"/\\|?*") ' ' else c }
            .joinToString("")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .take(120)
            .trim { it == '.' || it.isWhitespace() }
        return cleaned.ifEmpty { "Audio" }
    }

    private fun filmName(title: String, source: String): String {
        val raw = title.trim().ifEmpty {
            source.substringAfterLast('/').substringAfterLast('\\').substringBefore('?').substringBefore('#')
        }
        val dot = raw.lastIndexOf('.')
        if (dot > 0) {
            val ext = raw.substring(dot + 1).lowercase(Locale.ROOT)
            if (ext in MEDIA_EXTENSIONS) return raw.substring(0, dot)
        }
        return raw.ifEmpty { "Film" }
    }

    private fun trackExportLabel(track: EngineTrack, index: Int): String {
        val t = track.title?.trim()?.takeIf { it.isNotEmpty() }
        val l = track.language?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            t != null && l != null && !t.equals(l, ignoreCase = true) -> "$l - $t"
            t != null -> t
            l != null -> l
            else -> "Track ${index + 1}"
        }
    }

    private fun uniqueDestination(dir: File, fileName: String): File? {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "")
        val suffix = if (ext.isNotEmpty()) ".$ext" else ""
        val first = File(dir, fileName)
        if (!first.exists()) return first
        for (i in 1..999) {
            val candidate = File(dir, "$base ($i)$suffix")
            if (!candidate.exists()) return candidate
        }
        return null
    }

    // ---- JSON parsers for JNI responses ----

    private fun parseProbeResult(json: String): AudioFileInfo {
        val obj = Net.json.parseToJsonElement(json) as? JsonObject
            ?: throw IllegalStateException("This file could not be read")
        (obj["error"] as? JsonPrimitive)?.contentOrNull?.let { throw IllegalStateException(it) }
        val duration = (obj["durationSec"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val guessed = (obj["guessedLanguage"] as? JsonPrimitive)?.contentOrNull
        val streamsArr = obj["streams"] as? JsonArray ?: JsonArray(emptyList())
        val streams = streamsArr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            AudioStreamInfo(
                ordinal = (o["ordinal"] as? JsonPrimitive)?.intOrNull ?: 0,
                codec = (o["codec"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                channels = (o["channels"] as? JsonPrimitive)?.intOrNull ?: 2,
                sampleRate = (o["sampleRate"] as? JsonPrimitive)?.intOrNull ?: 48000,
                language = (o["language"] as? JsonPrimitive)?.contentOrNull,
                title = (o["title"] as? JsonPrimitive)?.contentOrNull,
                default = (o["default"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        }
        if (streams.isEmpty()) throw IllegalStateException("This file has no audio")
        return AudioFileInfo(duration, streams, guessed)
    }

    private data class AnalyzeResponse(
        val verdict: String,
        val offsetSec: Double,
        val speed: Double,
        val segments: Int,
        val matched: Int,
        val windows: Int,
        val confidence: Float,
        val cutsUnverified: Boolean,
        val extDurationSec: Double,
        val pieces: List<SyncPiece>,
    )

    private fun parseAnalyzeResult(json: String): AnalyzeResponse {
        val obj = Net.json.parseToJsonElement(json) as? JsonObject
            ?: throw IllegalStateException("Something went wrong with this audio.")
        (obj["error"] as? JsonPrimitive)?.contentOrNull?.let { throw IllegalStateException(it) }
        val pieces = parsePieces(obj["pieces"] as? JsonArray)
        return AnalyzeResponse(
            verdict = (obj["verdict"] as? JsonPrimitive)?.contentOrNull ?: "mismatch",
            offsetSec = (obj["offsetSec"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            speed = (obj["speed"] as? JsonPrimitive)?.doubleOrNull ?: 1.0,
            segments = (obj["segments"] as? JsonPrimitive)?.intOrNull ?: 0,
            matched = (obj["matched"] as? JsonPrimitive)?.intOrNull ?: 0,
            windows = (obj["windows"] as? JsonPrimitive)?.intOrNull ?: 0,
            confidence = (obj["confidence"] as? JsonPrimitive)?.floatOrNull ?: 0f,
            cutsUnverified = (obj["cutsUnverified"] as? JsonPrimitive)?.booleanOrNull == true,
            extDurationSec = (obj["extDurationSec"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            pieces = pieces,
        )
    }

    private data class VerifyResponse(
        val precise: Boolean,
        val windows: Int,
        val medianMs: Double,
        val p95Ms: Double,
        val score: Double,
        val coarseScore: Double,
        val correctedPieces: List<SyncPiece>?,
    )

    private fun parseVerifyResult(json: String): VerifyResponse {
        val obj = Net.json.parseToJsonElement(json) as? JsonObject
            ?: return VerifyResponse(false, 0, 0.0, 0.0, Double.MAX_VALUE, Double.MAX_VALUE, null)
        if (obj["error"] != null) {
            return VerifyResponse(false, 0, 0.0, 0.0, Double.MAX_VALUE, Double.MAX_VALUE, null)
        }
        val corrected = (obj["correctedPieces"] as? JsonArray)?.let(::parsePieces)
        return VerifyResponse(
            precise = (obj["precise"] as? JsonPrimitive)?.booleanOrNull == true,
            windows = (obj["windows"] as? JsonPrimitive)?.intOrNull ?: 0,
            medianMs = (obj["medianMs"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            p95Ms = (obj["p95Ms"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            score = (obj["score"] as? JsonPrimitive)?.doubleOrNull ?: Double.MAX_VALUE,
            coarseScore = (obj["coarseScore"] as? JsonPrimitive)?.doubleOrNull ?: Double.MAX_VALUE,
            correctedPieces = corrected,
        )
    }

    private fun parsePieces(arr: JsonArray?): List<SyncPiece> = arr?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        SyncPiece(
            refStart = (o["refStart"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null,
            refEnd = (o["refEnd"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null,
            extStart = (o["extStart"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null,
            speed = (o["speed"] as? JsonPrimitive)?.doubleOrNull ?: 1.0,
        )
    }.orEmpty()

    private fun parseSpeedStages(json: String): List<Pair<Int, Int>> {
        val arr = runCatching { Net.json.parseToJsonElement(json) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val pair = el as? JsonArray ?: return@mapNotNull null
            val a = (pair.getOrNull(0) as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            val b = (pair.getOrNull(1) as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            a to b
        }
    }
}

/**
 * Mirrors `externalAudioErrorText` in PC's `src/components/player/external-audio-panel.tsx`:
 * translates known Rust/controller messages while preserving trailing technical detail after a colon.
 */
internal fun externalAudioErrorText(message: String): String {
    val known = listOf(
        "Start the film before adding audio.",
        "Wait until the film has started, then try again.",
        "This film has no audio of its own to compare with.",
        "The film changed while the audio was syncing, so it was not added.",
        "Choose a file on this computer",
        "File not found",
        "This file could not be read",
        "This file has no audio",
        "That audio track is not in the file",
        "Could not read enough of this film's audio",
        "Could not read this audio track",
        "Could not prepare this audio track",
        "Nothing in this audio matches the film",
        "Could not write the synced audio",
        "Only added audio can be removed",
        "That audio track is no longer available",
        "This source cannot be saved",
        "The Downloads folder is not available",
        "Could not save this audio track",
    )
    val text = message.removePrefix("Error:").trim()
    for (english in known) {
        if (text == english) return I18n.tr(english)
        if (text.startsWith("$english:")) return I18n.tr(english) + text.removePrefix(english)
    }
    return I18n.tr("Something went wrong with this audio.")
}
