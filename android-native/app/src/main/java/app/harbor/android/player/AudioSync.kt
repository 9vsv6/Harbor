package app.harbor.android.player

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Harbor PC's auto sync by audio (src-tauri/src/subsync), on the phone: the speech in a few short
 * stretches of the film is matched against when the subtitle's lines are, which gives the offset
 * (and a frame-rate fix when the subtitle was made for another cut). The work is in
 * harbor-core-jni's subsync.rs; a second, headless mpv decodes the audio.
 */
object AudioSync {
    data class Result(val offsetMs: Long, val timeScale: Double, val confidence: Float, val method: String = "audio")

    class Failure(message: String) : Exception(message)

    @Volatile private var nativeReady = false
    private val available by lazy { runCatching {
        // On TV the main engine may still be Media3. Load mpv through Android's class-loader
        // namespace before the Rust helper opens it for its separate audio decoder.
        System.loadLibrary("mpv")
        System.loadLibrary("harbor_core_jni")
    }.isSuccess.also { nativeReady = it } }

    @JvmStatic private external fun nativeDecode(url: String, headers: String, aid: String, startSec: Float, lenSec: Float, outPath: String, timeoutSec: Float, caFile: String): String?
    @JvmStatic private external fun nativeCancel(cancel: Boolean)
    @JvmStatic private external fun nativeSpeech(pcm: FloatArray, originSec: Float): FloatArray
    @JvmStatic private external fun nativeSolve(speech: FloatArray, windows: FloatArray, cues: FloatArray, totalSec: Float): FloatArray

    private val session = kotlinx.coroutines.sync.Mutex()

    /**
     * Sync work runs below the player: on Android's background priority, which the threads it
     * starts (mpv's reader, Whisper's workers) take on too. On a TV's slower processor the video
     * then always comes first, and the sync just takes what's left.
     */
    private fun lowPriority(name: String) = java.util.concurrent.Executors.newSingleThreadExecutor { work ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            work.run()
        }, name).apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val reading by lazy { lowPriority("harbor-sync-audio") }
    private val listening by lazy { lowPriority("harbor-sync-speech") }

    val isRunning get() = session.isLocked

    /** Words identify the matching dialogue; speech boundaries can place it more precisely. */
    internal fun refineSpeechOffset(words: Result, audio: FloatArray, total: Float = 0f): Result {
        val boundary = timingResult(audio) ?: return words
        return if (agreeAcrossFilm(words, boundary, total)) words.copy(offsetMs = boundary.offsetMs) else words
    }

    private fun agreeAcrossFilm(first: Result, second: Result, total: Float): Boolean {
        val deltaOffset = (first.offsetMs - second.offsetMs) / 1000.0
        val deltaScale = 1.0 / first.timeScale - 1.0 / second.timeScale
        return kotlin.math.abs(deltaOffset) <= 1.5 && kotlin.math.abs(deltaScale) < 0.002 &&
            kotlin.math.abs(deltaOffset + total * deltaScale) <= 1.5
    }

    private const val WINDOW_SEC = 42f
    private const val RETRY_WINDOW_SEC = 30f
    private const val WINDOWS = 4
    private const val LIGHT_WINDOW_SEC = 12f
    private const val LIGHT_WINDOWS = 6

    /** Where to listen for dialogue across the video, excluding the opening and credits. */
    internal fun pickWindows(
        cues: List<SubtitleFile.Cue>, total: Float, count: Int = WINDOWS, length: Float = WINDOW_SEC,
    ): List<Pair<Float, Float>> = SyncWindows.pick(SpeechTiming.dialogue(cues), total, count, length)

    /** Requests cancellation in the audio decoder and speech recognizer. */
    fun cancel() {
        if (nativeReady) nativeCancel(true)
        WhisperNative.requestCancel()
    }

    /**
     * `cues` are the subtitle's lines as written (no offset applied). `onStep(done, of)` follows the
     * stretches heard. Throws [Failure] with what to tell you when it can't be sure.
     */
    suspend fun run(
        url: String,
        headers: Map<String, String>,
        audioTrack: String?,
        durationMs: Long,
        cues: List<SubtitleFile.Cue>,
        cacheDir: File,
        onStep: (Int, Int) -> Unit,
        useSpeech: Boolean = true,
        forceSpeech: Boolean = false,
        audioLanguage: String = "",
        /** The Moonshine model language for this audio (Moonshine.resolve), or null for Whisper. */
        moonshineLanguage: String? = null,
        onSpeech: (Int, Int) -> Unit = { _, _ -> },
        ensureSpeechResources: () -> Unit = {},
        caFile: File? = null,
        /** On a slow TV, true while Whisper listens (the player pauses so it gets the whole processor), then false. */
        onHold: (Boolean) -> Unit = {},
    ): Result {
        if (!withContext(Dispatchers.IO) { available }) throw Failure("Audio sync isn't available on this device")
        if (!session.tryLock()) throw Failure("Another subtitle sync is still stopping. Try again in a moment.")
        val detector = SpeechDetector()
        try {
            return analyze(url, headers, audioTrack, durationMs, cues, cacheDir, onStep, useSpeech,
                forceSpeech, audioLanguage, moonshineLanguage, onSpeech, ensureSpeechResources, caFile, onHold, detector)
        } finally {
            try { detector.close() } finally { session.unlock() }
        }
    }

    private suspend fun analyze(
        url: String,
        headers: Map<String, String>,
        audioTrack: String?,
        durationMs: Long,
        cues: List<SubtitleFile.Cue>,
        cacheDir: File,
        onStep: (Int, Int) -> Unit,
        useSpeech: Boolean,
        forceSpeech: Boolean,
        audioLanguage: String,
        moonshineLanguage: String?,
        onSpeech: (Int, Int) -> Unit,
        ensureSpeechResources: () -> Unit,
        caFile: File?,
        onHold: (Boolean) -> Unit,
        detector: SpeechDetector,
    ): Result {
        val total = durationMs / 1000f
        if (durationMs <= 0) throw Failure("The video is still loading. Try again in a moment.")
        if (total < 120f) throw Failure("The video is too short to sync by audio")
        if (cues.size < 8) throw Failure("This subtitle has too few lines to sync by audio")
        nativeCancel(false)
        detector.open()
        val decodeHeaders = if (headers.keys.any { it.equals("User-Agent", true) }) headers
            else headers + ("User-Agent" to app.harbor.android.data.Net.USER_AGENT)
        val headerField = decodeHeaders.entries.joinToString(",") { (k, v) -> "$k: ${v.replace(",", "\\,")}" }
        // A slow TV box listens the light way: a sentence or two (about 12 s) where the subtitle has
        // the most dialogue, Whisper sized to just that clip, the film paused meanwhile, and done as
        // soon as a few sentences agree. Recognizing whole minutes took such a box over ten.
        val slow = app.harbor.android.perf.Perf.tier == app.harbor.android.perf.DeviceTier.LOW
        // A slow 32-bit box (armeabi-v7a: no fast path for Whisper's maths) took over three minutes
        // to recognize one 12 s sentence, even with the film paused. There sync goes by when people
        // speak alone (whole minutes, read in seconds) and never by words.
        val moonshine = moonshineLanguage?.takeIf { app.harbor.android.data.Moonshine.available && app.harbor.android.data.MoonshineModels.installed(it) }
        val noWords = slow && android.os.Build.SUPPORTED_64_BIT_ABIS.isEmpty() && moonshine == null
        val light = slow && !noWords
        val speechReady = moonshine != null || app.harbor.android.data.WhisperModel.state.value.installed
        val speechFirst = !noWords && (forceSpeech || (light && useSpeech && speechReady))
        val dialogue = withContext(Dispatchers.Default) { SpeechTiming.dialogue(cues) }
        if (dialogue.size < 8) throw Failure("This subtitle has too few dialogue lines to sync by audio")
        val initial = withContext(Dispatchers.Default) {
            if (speechFirst && light) SyncWindows.pick(dialogue, total, LIGHT_WINDOWS, LIGHT_WINDOW_SEC)
            else SyncWindows.pick(dialogue, total, WINDOWS, minOf(WINDOW_SEC, total * 0.16f))
        }
        val cueArray = SpeechTiming.cueIntervals(dialogue)
        val allowWords = useSpeech && !noWords && speechReady
        var decodedAny = false
        var failures = 0
        // Speech recognition listens to the same stretches as the first pass: keep them rather
        // than fetching them again (a second fetch could fail and leave Whisper half the audio).
        val heardAudio = HashMap<Pair<Float, Float>, FloatArray>()
        suspend fun decode(start: Float, len: Float): FloatArray {

            coroutineContext.ensureActive()
            var temp: File? = null
            try {
                val file = withContext(Dispatchers.IO) { File.createTempFile("harbor-sync-", ".pcm", cacheDir).also { temp = it } }
                suspend fun fetch(): String? {
                    // Through Harbor's HTTPS bridge on old Android, as the mpv player does: there mpv's own
                    // TLS stalls after connecting and every stretch would time out with nothing read.
                    return withContext(reading) {
                        file.delete()
                        nativeDecode(NetRelay.forMpv(url), headerField, audioTrack.orEmpty(), start, len, file.path, 75f, caFile?.path.orEmpty())
                    }
                }
                var error = fetch()
                coroutineContext.ensureActive()
                // The source has answered before: one dropped request shouldn't cost a whole stretch.
                if (error != null && decodedAny && error != "cancelled" && error != "timed out") {
                    error = fetch()
                    coroutineContext.ensureActive()
                }
                if (error == "timed out") {
                    // A slow host: the reader fetches the video along with the audio, and a minute of a
                    // big file can take longer than the limit. What arrived still counts.
                    val partial = withContext(Dispatchers.IO) { readFloats(file) }
                    android.util.Log.i("HarborSync", "audio $start+$len timed out with ${partial.size / 16_000} s read")
                    if (partial.size >= 16_000 * 10) {
                        decodedAny = true
                        if (allowWords) heardAudio[start to len] = partial
                        return partial
                    }
                }
                if (error != null) {
                    android.util.Log.i("HarborSync", "audio $start+$len not read: $error")
                    // Two stretches and nothing at all: this source won't share its audio (some hosts
                    // serve a file to one connection only, and the video is playing from it).
                    if (++failures >= 2 && !decodedAny) throw Failure("This source doesn't let Harbor read its audio while it plays. Try another source, or live sync.")
                    return FloatArray(0)
                }
                return withContext(Dispatchers.IO) { readFloats(file) }.also {
                    if (it.size >= 16_000 * 8) {
                        decodedAny = true
                        if (allowWords) heardAudio[start to len] = it
                    }
                }
            } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { temp?.delete() } }
        }
        val observations = mutableMapOf<Pair<Float, Float>, SyncEvidence.Window>()
        suspend fun observe(window: Pair<Float, Float>, pcm: FloatArray) {
            if (window !in observations && pcm.size >= 16_000 * 8) {
                val (start, length) = window
                val end = start + minOf(length, pcm.size / 16_000f)
                observations[window] = SyncEvidence.Window(start, end, detector.speech(pcm, start))
            }
        }
        suspend fun listen(windows: List<Pair<Float, Float>>) {
            for ((index, window) in windows.withIndex()) {
                onStep(index, windows.size)
                observe(window, decode(window.first, window.second))
            }
            onStep(windows.size, windows.size)
        }
        suspend fun propose(fit: List<SyncEvidence.Window>): Result? {
            val useful = fit.filter { it.hasDialogue() }
            if (useful.size < 2) return null
            val heard = FloatArray(useful.size * 2) { i ->
                useful[i / 2].let { if (i % 2 == 0) it.start else it.end }
            }
            val speech = useful.fold(FloatArray(0)) { spans, window -> spans + window.speech }
            return withContext(listening) { timingResult(nativeSolve(speech, heard, cueArray, total)) }
        }
        suspend fun verified(candidate: Result?, fit: List<SyncEvidence.Window>, check: List<SyncEvidence.Window>): Result? =
            withContext(Dispatchers.Default) { candidate?.let { SyncEvidence.verify(it, cueArray, fit, check, total) } }

        var windows = initial
        val outer = listOf(initial.first(), initial.last())
        val inner = initial.drop(1).dropLast(1)
        val fit = mutableListOf<SyncEvidence.Window>()
        val validation = mutableListOf<SyncEvidence.Window>()
        if (!speechFirst) {
            listen(initial)
            fit += outer.mapNotNull(observations::get)
            validation += inner.mapNotNull(observations::get)
            val candidate = propose(fit)
            verified(candidate, fit, validation)?.let { return it.copy(method = "audio") }

            val extra = withContext(Dispatchers.Default) {
                SyncWindows.pick(dialogue, total, count = 2, length = minOf(RETRY_WINDOW_SEC, total * 0.10f),
                    exclude = initial, estimate = candidate)
            }
            if (extra.isNotEmpty()) {
                listen(extra)
                windows += extra
            }
            val fresh = extra.mapNotNull(observations::get)
            val all = (fit + validation + fresh).sortedBy { it.start }
            val originalDialogue = (fit + validation).count { it.hasDialogue() }
            // Keep newly read dialogue independent whenever the original scenes can fit it.
            val check = if (originalDialogue >= 2 && fresh.any { it.hasDialogue() }) fresh
                else listOfNotNull((validation + fresh + fit).lastOrNull { it.hasDialogue() && it !in fit }
                    ?: fit.lastOrNull { it.hasDialogue() })
            val refit = all - check.toSet()
            val retry = if (refit == fit) candidate else propose(refit)
            verified(retry, refit, check)?.let { return it.copy(method = "audio") }
        }
        coroutineContext.ensureActive()
        if (noWords) throw Failure("Couldn't match when people speak to this subtitle. Try another subtitle, or live sync. (This TV is too slow to recognize speech.)")
        if (!useSpeech) throw Failure("Couldn't find a reliable audio match. Try live sync, or enable speech recognition in Subtitle timing.")
        // A Moonshine language without its model: offer that model unless Whisper can listen instead.
        if (moonshine == null && moonshineLanguage != null && app.harbor.android.data.Moonshine.available &&
            !app.harbor.android.data.WhisperModel.state.value.installed) throw Failure(app.harbor.android.data.Moonshine.missingModelMessage(moonshineLanguage))
        if (moonshine == null && !withContext(Dispatchers.IO) { WhisperNative.available }) throw Failure("Speech recognition isn't available on this device. Try live sync.")
        ensureSpeechResources()
        val recognizer: Recognizer = if (moonshine != null) {
            MoonshineRecognizer(app.harbor.android.data.MoonshineModels.acquire(moonshine)
                ?: throw Failure("Speech recognition is still finishing the last sync. Try again in a moment."))
        } else {
            WhisperRecognizer(app.harbor.android.data.WhisperModel.acquire() ?: throw Failure(
                if (app.harbor.android.data.WhisperModel.state.value.inUse) "Speech recognition is still finishing the last sync. Try again in a moment."
                else "Couldn't find a reliable audio match. Download Whisper Tiny on this device in Settings → Subtitle timing, then try again."))
        }
        try {
            onSpeech(0, windows.size)
            recognizer.open()
            coroutineContext.ensureActive()
            val transcribed = mutableListOf<SpeechAlignment.Window>()
            val recognized = mutableMapOf<Pair<Float, Float>, SyncEvidence.Window>()
            val threads = if (light) Runtime.getRuntime().availableProcessors().coerceIn(2, 4) else WhisperNative.threads
            if (light) onHold(true)
            val ordered = SyncWindows.outsideIn(initial) + windows.drop(initial.size)
            for ((i, window) in ordered.withIndex()) {
                val (start, length) = window
                onSpeech(i, windows.size)
                val pcm = if (speechFirst) {
                    decode(start, length).also { heardAudio.remove(window) }
                } else heardAudio.remove(window) ?: continue
                if (pcm.size < 16_000 * 8) continue
                observe(window, pcm)
                val began = System.currentTimeMillis()
                val words = try {
                    recognizer.words(pcm, start, audioLanguage, threads)
                } catch (error: IllegalStateException) {
                    coroutineContext.ensureActive()
                    if (error.message == "Sync cancelled") throw kotlinx.coroutines.CancellationException(error.message)
                    android.util.Log.i("HarborSync", "${recognizer.name} could not transcribe the audio window")
                    continue
                }
                android.util.Log.i("HarborSync", "${recognizer.name} heard ${pcm.size / 16_000} s at ${start.toInt()} s in ${(System.currentTimeMillis() - began) / 1000} s: ${words.size} words")
                coroutineContext.ensureActive()
                transcribed += SpeechAlignment.Window(i, words)
                val end = observations.getValue(window).end
                recognized[window] = SyncEvidence.Window(start, end, SpeechTiming.intervals(words, start, end))
                if (light && transcribed.count { it.words.isNotEmpty() } >= 3 && i < ordered.lastIndex) {
                    withContext(Dispatchers.Default) { SpeechAlignment.solve(dialogue, transcribed) }
                        ?.takeIf { it.confidence >= 0.9f }?.let { return it }
                }
            }
            onSpeech(windows.size, windows.size)
            suspend fun timing(samples: Map<Pair<Float, Float>, SyncEvidence.Window>, method: String): Result? {
                val all = samples.values.sortedBy { it.start }
                val useful = all.filter { it.hasDialogue() }
                if (useful.size < 3) return null
                val training = listOf(useful.first(), useful.last())
                return verified(propose(training), training, all - training.toSet())?.copy(method = method)
            }
            val matched = withContext(Dispatchers.Default) { SpeechAlignment.solve(dialogue, transcribed) }
            if (matched != null) {
                val boundary = timing(recognized, "speech timing")
                return if (boundary == null) matched else refineSpeechOffset(matched,
                    floatArrayOf(boundary.offsetMs / 1000f, (1.0 / boundary.timeScale).toFloat(), boundary.confidence), total)
            }
            val recognizedTiming = timing(recognized, "speech timing")
            val audioTiming = if (speechFirst) timing(observations, "audio") else null
            if (recognizedTiming != null && audioTiming != null && !agreeAcrossFilm(recognizedTiming, audioTiming, total)) {
                throw Failure("Couldn't find consistent speech timing across the video. Try another subtitle or live sync.")
            }
            val boundary = recognizedTiming ?: audioTiming
            if (boundary != null) return boundary
            if (transcribed.size >= 4) {
                val nearLines = TranslatedAlignment.near(dialogue, windows)
                val translatedLines = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                    TranslatedAlignment.translate(nearLines.map { it.text }, audioLanguage.ifEmpty { "en" })
                }
                if (!translatedLines.isNullOrEmpty()) withContext(Dispatchers.Default) {
                    // The existing translation matcher fits an offset. Require two fits with
                    // no shared clips before trusting it without an independent timing result.
                    val groups = transcribed.sortedBy { it.words.firstOrNull()?.startMs ?: Long.MAX_VALUE }
                        .withIndex().groupBy({ it.index % 2 }, { it.value })
                    val first = TranslatedAlignment.solve(nearLines, translatedLines, groups.getValue(0), few = light)
                    val second = TranslatedAlignment.solve(nearLines, translatedLines, groups.getValue(1), few = light)
                    if (first != null && second != null && kotlin.math.abs(first.offsetMs - second.offsetMs) <= 600 &&
                        minOf(first.confidence, second.confidence) >= 0.65f) {
                        first.copy(offsetMs = (first.offsetMs + second.offsetMs) / 2,
                            confidence = minOf(first.confidence, second.confidence))
                    } else null
                }?.let { return it }
            }
            throw Failure("Couldn't find consistent speech timing across the video. Try another subtitle or live sync.")
        } finally {
            if (light) onHold(false)
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { recognizer.close() }
        }
    }

    /** Speech to timed words: Whisper Tiny (any language) or Moonshine (its languages, faster). */
    private interface Recognizer {
        val name: String
        suspend fun open()
        suspend fun words(pcm: FloatArray, startSec: Float, language: String, threads: Int): List<WhisperNative.Word>
        /** Frees the engine and returns the model lease, whatever happened. */
        fun close()
    }

    private class WhisperRecognizer(private val model: File) : Recognizer {
        override val name = "Whisper"
        private var handle = 0L
        override suspend fun open() = withContext(listening) { handle = WhisperNative.open(model.path) }
        override suspend fun words(pcm: FloatArray, startSec: Float, language: String, threads: Int): List<WhisperNative.Word> {
            val bytes = withContext(listening) { WhisperNative.transcribe(handle, pcm, language, threads) }
            return WhisperNative.words(bytes, (startSec * 1000).toLong(), pcm.size / 16L)
        }
        override fun close() {
            try { if (handle != 0L) WhisperNative.close(handle) } finally { app.harbor.android.data.WhisperModel.release() }
        }
    }

    private class MoonshineRecognizer(private val dir: File) : Recognizer {
        override val name = "Moonshine"
        private var engine: ai.moonshine.voice.Transcriber? = null
        override suspend fun open() = withContext(listening) {
            val transcriber = ai.moonshine.voice.Transcriber(listOf(ai.moonshine.voice.TranscriberOption("word_timestamps", "true")))
            engine = transcriber
            transcriber.loadFromFiles(dir.path, app.harbor.android.data.Moonshine.ARCH)
        }
        override suspend fun words(pcm: FloatArray, startSec: Float, language: String, threads: Int): List<WhisperNative.Word> = withContext(listening) {
            val transcript = engine?.transcribeWithoutStreaming(pcm, 16_000)
            MoonshineSpeech.words(MoonshineSpeech.lines(transcript), startSec, pcm.size / 16_000f)
        }
        override fun close() {
            try { engine?.close() } finally { app.harbor.android.data.MoonshineModels.release() }
        }
    }

    /** The decoder and detector stay leased until background cleanup finishes, including cancellation. */
    private class SpeechDetector {
        private var handle = 0L
        private var model: File? = null

        suspend fun open() {
            if (!app.harbor.android.data.SileroModel.state.value.installed || !withContext(Dispatchers.IO) { WhisperNative.available }) return
            model = app.harbor.android.data.SileroModel.acquire()
            model?.let { file -> withContext(listening) { handle = WhisperNative.openVad(file.path) } }
        }

        suspend fun speech(pcm: FloatArray, start: Float): FloatArray = withContext(listening) {
            if (handle == 0L) return@withContext nativeSpeech(pcm, start)
            try {
                val probabilities = WhisperNative.vad(handle, pcm)
                if (probabilities.isEmpty()) nativeSpeech(pcm, start)
                else SileroSpeech.intervals(probabilities, start, pcm.size / 16_000f)
            } catch (_: IllegalArgumentException) {
                nativeSpeech(pcm, start)
            }
        }

        suspend fun close() = withContext(kotlinx.coroutines.NonCancellable + listening) {
            try { if (handle != 0L) WhisperNative.closeVad(handle) }
            finally { if (model != null) app.harbor.android.data.SileroModel.release() }
        }
    }

    // 0.82..1.22 takes in the matcher's 25<->30 fps conversions (30/25 = 1.2) as well as 23.976/24/25.
    internal fun timingResult(out: FloatArray): Result? {
        if (out.size < 3 || out.take(3).any { !it.isFinite() } || out[1] !in 0.82f..1.22f ||
            kotlin.math.abs(out[0]) > 180f || out[2] !in 0f..1f) return null
        return Result((out[0] * 1000).toLong(), 1.0 / out[1], out[2], "speech timing")
    }

    private fun readFloats(file: File): FloatArray {
        if (!file.exists()) return FloatArray(0)
        if (file.length() > 16_000L * 65 * 4) throw Failure("The audio window was too large")
        val bytes = file.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(buf.remaining()).also { buf.get(it) }
    }
}
