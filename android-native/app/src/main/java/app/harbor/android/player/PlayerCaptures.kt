package app.harbor.android.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import app.harbor.android.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/** What the capture pill shows: a GIF being recorded, or a GIF or clip being saved. */
sealed interface CaptureStatus {
    data class Recording(val seconds: Int) : CaptureStatus
    data object SavingGif : CaptureStatus
    data object SavingClip : CaptureStatus
}

/**
 * Screenshots, GIFs and clips of what's playing, as Harbor's Android release makes them
 * (PhoneCaptures.kt there): pictures are copied from the video surface, so the controls are never
 * in them, and a clip is cut from the stream itself without encoding it again. Media3's subtitles
 * are drawn over the surface, so they stay out too; mpv draws its own into the picture.
 */
internal class PlayerCaptures(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: PlayerState,
    private val engine: () -> Engine?,
    private val source: () -> Source?,
) {
    /** What a clip is cut from. [audioTrack] is your audio's place among the file's own tracks. */
    class Source(val url: String, val headers: Map<String, String>, val audioTrack: Int?)

    private var gifJob: Job? = null
    @Volatile private var gifStopped = false
    private var clipJob: Job? = null

    fun screenshot() {
        val name = name("png", withPosition = true)
        scope.launch {
            val saved = runCatching {
                val frame = grab() ?: return@runCatching null
                withContext(Dispatchers.IO) { save(name, "image/png", movies = false) { frame.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }.getOrNull()
            tell(if (saved != null) savedTo("Screenshot saved to {path}", saved) else "Frame grab failed")
        }
    }

    /** Starts a GIF, or stops and keeps the one being recorded. */
    fun toggleGif() {
        if (gifJob?.isActive == true) { gifStopped = true; return }
        gifStopped = false
        val name = name("gif", withPosition = false)
        state.capture = CaptureStatus.Recording(0)
        gifJob = scope.launch {
            val file = File(context.cacheDir, "player-recording.gif")
            try {
                record(file)
                state.capture = CaptureStatus.SavingGif
                val saved = withContext(Dispatchers.IO) { save(name, "image/gif", movies = false) { out -> file.inputStream().use { it.copyTo(out) } } }
                tell(savedTo("GIF saved to {path}", saved))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "GIF failed", e)
                tell("GIF export failed")
            } finally {
                file.delete()
                if (state.capture !is CaptureStatus.SavingClip) state.capture = null
            }
        }
    }

    /** Ends a recording: kept when [keep], else thrown away. */
    fun stopGif(keep: Boolean) {
        if (keep) gifStopped = true else gifJob?.cancel()
    }

    private suspend fun record(file: File) {
        val first = grab(GIF_SIDE) ?: error("no picture to record")
        withContext(Dispatchers.Default) {
            file.outputStream().buffered().use { out ->
                val gif = GifEncoder(out, first.width, first.height)
                val pixels = IntArray(first.width * first.height)
                val started = SystemClock.elapsedRealtime()
                var shownAt = started
                first.getPixels(pixels, 0, first.width, 0, 0, first.width, first.height)
                while (true) {
                    coroutineContext.ensureActive()
                    delay((shownAt + GIF_FRAME_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    // The video changed shape, or went away (picture in picture, another app): keep what there is.
                    val next = if (gifStopped || SystemClock.elapsedRealtime() - started >= GIF_MAX_MS) null else grab(GIF_SIDE, into = first)
                    val now = SystemClock.elapsedRealtime()
                    gif.frame(pixels, now - shownAt)
                    if (next == null) break
                    next.getPixels(pixels, 0, next.width, 0, 0, next.width, next.height)
                    shownAt = now
                    state.capture = CaptureStatus.Recording(((now - started) / 1000).toInt())
                }
                gif.finish()
            }
        }
    }

    /** Saves the last [seconds] of what played, from the stream as it is. */
    fun clip(seconds: Int) {
        if (clipJob?.isActive == true) return
        val from = source()
        val end = state.positionMs
        val length = minOf(seconds * 1000L, end)
        if (from == null || length < 500) { tell("Clip save failed"); return }
        val name = name("mp4", withPosition = true)
        state.capture = CaptureStatus.SavingClip
        clipJob = scope.launch {
            val file = File(context.cacheDir, "player-clip.mp4")
            try {
                val sound = withContext(Dispatchers.IO) { cut(from, (end - length) * 1000, end * 1000, file) }
                val saved = withContext(Dispatchers.IO) { save(name, "video/mp4", movies = true) { out -> file.inputStream().use { it.copyTo(out) } } }
                tell(savedTo(if (sound) "Clip saved to {path}" else "Clip saved without sound to {path}", saved))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "clip failed", e)
                tell("Clip save failed")
            } finally {
                file.delete()
                state.capture = null
            }
        }
    }

    /** Copies the video and one audio track between two times into an MP4; false when the sound couldn't come along. */
    private suspend fun cut(from: Source, startUs: Long, endUs: Long, file: File): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, Uri.parse(from.url), from.headers)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            fun tracks(kind: String) = formats.indices.filter { formats[it].getString(MediaFormat.KEY_MIME).orEmpty().startsWith(kind) }
            val video = tracks("video/").firstOrNull() ?: error("no video track")
            val sounds = tracks("audio/")
            val audio = from.audioTrack?.let(sounds::getOrNull) ?: sounds.firstOrNull()
            file.delete()
            val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var started = false
            try {
                val outputs = HashMap<Int, Int>()
                outputs[video] = muxer.addTrack(formats[video])
                formats[video].let { if (it.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(it.getInteger(MediaFormat.KEY_ROTATION)) }
                // Android can't put every sound in an MP4 (Dolby and DTS on most phones): the picture is still worth keeping.
                if (audio != null) runCatching { outputs[audio] = muxer.addTrack(formats[audio]) }
                muxer.start()
                started = true
                outputs.keys.forEach(extractor::selectTrack)
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val buffer = ByteBuffer.allocate(maxOf(BUFFER_BYTES, formats[video].takeIf { it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) }?.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0))
                val info = MediaCodec.BufferInfo()
                var origin = -1L
                var frames = 0
                var videoDone = false
                while (true) {
                    coroutineContext.ensureActive()
                    val track = extractor.sampleTrackIndex
                    val time = extractor.sampleTime
                    if (track < 0 || time < 0) break
                    if (time > endUs + 1_000_000) break
                    val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    if (origin < 0 && track == video && key) origin = time
                    val target = outputs[track]
                    // Nothing before the first whole picture: sound alone, or frames that lean on a missing one.
                    if (target != null && origin >= 0 && time >= origin && (time <= endUs || track == video && !videoDone)) {
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        info.set(0, size, time - origin, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(target, buffer, info)
                        if (track == video) {
                            frames++
                            // Frames are stored out of order: the last ones before the end may lean on this one after it.
                            if (time > endUs) videoDone = true
                        }
                    }
                    if (!extractor.advance()) break
                }
                check(frames > 0) { "no frames between the two times" }
                muxer.stop()
                started = false
                return audio == null || audio in outputs
            } finally {
                if (started) runCatching { muxer.stop() }
                muxer.release()
            }
        } finally {
            extractor.release()
        }
    }

    // ---- The picture ----

    /** What the video surface shows now, no longer than [longest] on its long side; null when there is nothing to copy. */
    private suspend fun grab(longest: Int = Int.MAX_VALUE, into: Bitmap? = null): Bitmap? = withContext(Dispatchers.Main) {
        val engine = engine() ?: return@withContext null
        val surface = videoSurface(engine.view)?.takeIf { it.holder.surface?.isValid == true } ?: return@withContext null
        val video = engine.videoSize
        val frame = surface.holder.surfaceFrame
        // mpv's surface is the whole screen with its own black bars; Media3's holds the picture alone.
        val crop = if (engine.name != "mpv") null else pictureIn(frame.width(), frame.height(), state.fit.pictureAspect(video)).let { Rect(it[0], it[1], it[2], it[3]) }
        val width = crop?.width() ?: video?.first ?: frame.width()
        val height = crop?.height() ?: video?.second ?: frame.height()
        if (width <= 0 || height <= 0) return@withContext null
        val scale = minOf(1.0, longest.toDouble() / maxOf(width, height))
        val bitmap = into ?: Bitmap.createBitmap(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()), Bitmap.Config.ARGB_8888)
        val copied = suspendCancellableCoroutine { done ->
            runCatching {
                PixelCopy.request(surface, crop, bitmap, { result -> if (done.isActive) done.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            }.onFailure { if (done.isActive) done.resume(false) }
        }
        bitmap.takeIf { copied }
    }

    private fun videoSurface(view: View): SurfaceView? = when (view) {
        is SurfaceView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { videoSurface(view.getChildAt(it)) }
        else -> null
    }

    // ---- Files ----

    private fun name(extension: String, withPosition: Boolean): String = CaptureNames.file(
        CaptureNames.title(state.title, state.episodeLine?.substringBefore("  \u00B7  ")),
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()),
        state.positionMs.takeIf { withPosition },
        extension,
    )

    /** Pictures/Harbor or Movies/Harbor in the gallery; before Android 10, Harbor's own folder, which needs no permission. */
    private fun save(name: String, mime: String, movies: Boolean, write: (OutputStream) -> Unit): String {
        val folder = if (movies) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val file = File(File(context.getExternalFilesDir(folder), "Harbor").apply { mkdirs() }, name)
            try { file.outputStream().use(write) } catch (e: Exception) { file.delete(); throw e }
            return file.path
        }
        val resolver = context.contentResolver
        val collection = if (movies) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Harbor")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("the gallery refused the file")
        try {
            (resolver.openOutputStream(uri) ?: error("the gallery refused the file")).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return "$folder/Harbor/$name"
    }

    /** Writes a subtitle Harbor loaded to Downloads, with the ending its content calls for; the file's name back. */
    suspend fun saveSubtitle(title: String, language: String, file: SubtitleFile.Companion.Fetched): String = withContext(Dispatchers.IO) {
        val text = file.text
        val ending = when {
            text == null -> file.name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf { it.length in 2..4 } ?: "sup"
            text.contains("[Script Info]", ignoreCase = true) -> "ass"
            text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("WEBVTT") -> "vtt"
            else -> "srt"
        }
        val name = listOf(title, language.filter { it.isLetterOrDigit() || it == '-' }).filter { it.isNotEmpty() }.joinToString(".") + ".$ending"
        val bytes = text?.toByteArray() ?: file.image ?: error("an empty subtitle")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val saved = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name)
            saved.writeBytes(bytes)
            return@withContext saved.path
        }
        val resolver = context.contentResolver
        // A plain type: Android adds an ending of its own to one it knows, as ".srt.txt".
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }) ?: error("Downloads refused the file")
        try { (resolver.openOutputStream(uri) ?: error("Downloads refused the file")).use { it.write(bytes) } } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        "Download/$name"
    }

    private fun savedTo(template: String, path: String) = I18n.tr(template).replace("{path}", "\u2068$path\u2069")

    private fun tell(text: String) { state.hint = text; state.hintIcon = 0 }

    private companion object {
        const val TAG = "HarborCaptures"
        const val GIF_SIDE = 480
        const val GIF_FRAME_MS = 125L
        const val GIF_MAX_MS = 30_000L
        const val BUFFER_BYTES = 8 * 1024 * 1024
    }
}

/** The shape mpv draws in this crop mode; 0 when the picture fills the screen. */
internal fun Fit.pictureAspect(video: Pair<Int, Int>?): Float = when {
    aspect != null -> aspect.split(':').let { (w, h) -> w.toFloat() / h.toFloat() }
    this == Fit.Fit && video != null && video.second > 0 -> video.first.toFloat() / video.second
    else -> 0f
}
