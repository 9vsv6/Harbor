package app.harbor.android.player

import android.os.SystemClock
import android.view.View
import app.harbor.android.data.AppSettings
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.devices.DeviceError
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.ProcessedStream
import app.harbor.android.data.devices.VideoProcessing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Plays a title through a paired computer that adjusts the picture first (PC lib/player/html5/bridge.ts).
 * The computer sends a stream that begins where it was asked to; this keeps the title's own clock over it,
 * and asks for a new stream when you jump outside what has arrived.
 */
internal class ProcessedEngine(
    private val inner: Engine,
    private val screen: VideoProcessing.Screen,
    /** It couldn't be processed: the title should play as it is, from this place. */
    private val onGiveUp: (reason: String?, positionMs: Long) -> Unit,
) : Engine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var url = ""
    private var headers = emptyMap<String, String>()
    private var stream: ProcessedStream? = null
    private var change: Job? = null
    /** Where the title should be while a new stream is on its way. */
    private var target: Long? = null
    private var wanted = true
    private var audio: Int? = null
    private var subtitle: Int? = null
    private var subDelayMs = 0L
    /** One more try after a playing stream broke; a second break gives up. */
    private var retried = false

    override val name get() = inner.name
    override val view: View get() = inner.view
    override var listener: EngineListener? = null
    /** What the computer said about the video. */
    val info: ProcessedStream.Info? get() = stream?.info

    init {
        inner.listener = object : EngineListener {
            override fun onPlayingChanged(playing: Boolean) {
                if (playing) target = null
                if (target == null) listener?.onPlayingChanged(playing)
            }
            override fun onBufferingChanged(buffering: Boolean) { listener?.onBufferingChanged(buffering || target != null && stream == null) }
            override fun onEnded() { if (stream != null && target == null) listener?.onEnded() }
            override fun onTracksChanged() { listener?.onTracksChanged() }
            override fun onVideoSizeChanged() { listener?.onVideoSizeChanged() }
            override fun onError(message: String) {
                if (stream == null) return
                val at = positionMs
                if (retried && !inner.waitingForConnection) return giveUp(null, at)
                retried = true
                open(at)
            }
        }
        scope.launch {
            // Your picture settings, as you move them.
            val records = DeviceNetwork.instance?.records ?: return@launch
            records.map { it.options.picture }.distinctUntilChanged().drop(1).collectLatest { delay(120); edit() }
        }
        scope.launch {
            // It renders some 8 s ahead of what this screen shows, so your picture changes show soon.
            // Each time that ran dry (a busy Wi-Fi), it is asked to stay further ahead, for the next titles too.
            var played: ProcessedStream? = null
            while (true) {
                delay(500)
                val now = stream ?: continue
                val waiting = inner.wantsPlay && !inner.isPlaying
                if (inner.isPlaying) played = now
                else if (waiting && played === now) { played = null; cushion = (cushion + 10).coerceAtMost(20.0) }
                VideoProcessing.progress(now, inner.positionMs / 1000.0 + cushion, waiting)
            }
        }
    }

    override fun load(url: String, headers: Map<String, String>, startMs: Long, filename: String?, externalSubtitles: List<ExternalSubtitleTrack>) {
        this.url = url
        this.headers = headers
        audio = null
        subtitle = null
        retried = false
        wanted = true
        open(startMs.coerceAtLeast(0))
    }

    private fun giveUp(reason: String?, at: Long) {
        change?.cancel()
        close()
        onGiveUp(reason, at)
    }

    private fun close() {
        VideoProcessing.stop(stream)
        stream = null
    }

    /** Asks for the title from [atMs]. The running stream stays until the new one is ready. */
    private fun open(atMs: Long, waitMs: Long = 0) {
        target = atMs
        change?.cancel()
        listener?.onBufferingChanged(true)
        change = scope.launch {
            if (stream != null) inner.pause()
            delay(waitMs)
            val old = stream
            val until = SystemClock.elapsedRealtime() + RETURN_MS
            var next: ProcessedStream? = null
            while (next == null) {
                val device = VideoProcessing.device(url, headers)
                var reason: String? = "offline"
                if (device != null) try {
                    next = VideoProcessing.start(device, url, atMs / 1000.0, screen, audio, subtitle, subDelayMs / 1000.0, old?.converted == true)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DeviceError) {
                    reason = e.message
                } catch (_: Exception) {
                    reason = "failed"
                }
                // While it was already playing, a dropped connection gets time to come back.
                val waits = old != null && (inner.waitingForConnection || device == null && SystemClock.elapsedRealtime() < until)
                if (!waits) return@launch giveUp(reason, atMs)
                delay(500)
            }
            val opened = next ?: return@launch
            stream = opened
            inner.load(opened.url, emptyMap(), 0)
            if (!wanted) { inner.pause(); target = null }
            listener?.onTracksChanged()
            VideoProcessing.stop(old)
        }
    }

    /** The picture, sound or subtitles changed: in place when the computer can, or with a new stream. */
    private suspend fun edit() {
        val now = stream ?: return
        val done = try {
            VideoProcessing.update(now, screen, audio, subtitle, subDelayMs / 1000.0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (now !== stream) return
        if (!done) open(positionMs) else listener?.onTracksChanged()
    }

    private fun changed() {
        change?.cancel()
        if (stream == null || target != null) open(positionMs) else change = scope.launch { delay(120); edit() }
    }

    override fun play() { wanted = true; if (stream != null) inner.play() }
    override fun pause() { wanted = false; inner.pause() }
    override val isPlaying get() = target == null && inner.isPlaying
    override val waitingForConnection get() = inner.waitingForConnection
    override val wantsPlay get() = if (target != null) wanted else inner.wantsPlay
    override val ended get() = target == null && stream != null && inner.ended
    private val startMs get() = ((stream?.start ?: 0.0) * 1000).toLong()
    override val positionMs get() = target ?: (startMs + inner.positionMs)
    override val durationMs get() = stream?.info?.duration?.takeIf { it > 0 }?.let { (it * 1000).toLong() } ?: 0L
    override val bufferedMs get() = target ?: (startMs + inner.bufferedMs)
    override val loading get() = target != null || inner.loading

    override fun seekTo(positionMs: Long) {
        val end = durationMs.takeIf { it > 0 }?.minus(250) ?: Long.MAX_VALUE
        val to = positionMs.coerceIn(0, end.coerceAtLeast(0))
        val local = to - startMs
        // What has already arrived plays at once; anything else is rendered from there.
        if (stream != null && target == null && local >= 0 && local in maxOf(inner.positionMs - BEHIND_MS, inner.earliestMs + if (inner.earliestMs > 0) KEPT_MS else 0)..inner.bufferedMs) inner.seekTo(local)
        else open(to, waitMs = 180)
    }

    override fun setSpeed(speed: Float) = inner.setSpeed(speed)
    override fun setSpeed(speed: Float, nudge: Float) = inner.setSpeed(speed, nudge)
    override fun setFit(fit: Fit) = inner.setFit(fit)
    override fun setAudioDelay(delayMs: Long) = inner.setAudioDelay(delayMs)
    override fun setSubDelay(delayMs: Long) {
        if (subDelayMs == delayMs) return
        subDelayMs = delayMs
        if (subtitle != null) changed()
    }
    override val videoSize get() = inner.videoSize
    override val hdrVideo get() = inner.hdrVideo
    override fun readStats(done: (List<Pair<String, String>>) -> Unit) = inner.readStats(done)
    override val supportsPicture get() = inner.supportsPicture
    override fun setPicture(brightness: Int, contrast: Int, saturation: Int, gamma: Int) = inner.setPicture(brightness, contrast, saturation, gamma)
    override fun setVolume(level: Float) = inner.setVolume(level)
    override val maxVolume get() = inner.maxVolume

    override fun audioTracks(): List<EngineTrack> {
        val info = stream?.info ?: return emptyList()
        return info.audio.mapIndexed { i, track ->
            EngineTrack(
                key = "p${track.index}", label = trackName(track.language, track.title, i + 1),
                detail = listOfNotNull(track.codec.uppercase().ifEmpty { null }, channelLabel(track.channels.takeIf { it > 0 })).joinToString(" · ").ifEmpty { null },
                selected = track.index == (audio ?: info.audioIndex), language = track.language, title = track.title, codec = track.codec, channels = track.channels.takeIf { it > 0 },
            )
        }
    }

    /** The file's own styled and image subtitles, which the computer draws into the picture. */
    override fun textTracks(): List<EngineTrack> {
        val info = stream?.info ?: return emptyList()
        return info.subtitles.filter { it.image || info.renderer == "libmpv" && it.codec.lowercase() in setOf("ass", "ssa") }.mapIndexed { i, track ->
            EngineTrack(
                key = "p${track.index}", label = trackName(track.language, null, i + 1), detail = if (track.image) "Image" else "Styled",
                selected = track.index == subtitle, language = track.language, codec = track.codec,
            )
        }
    }

    override fun selectAudio(key: String) {
        val index = key.removePrefix("p").toIntOrNull() ?: return
        if (index == (audio ?: stream?.info?.audioIndex)) return
        audio = index
        changed()
    }

    override fun selectText(key: String?) {
        val index = key?.removePrefix("p")?.toIntOrNull()
        if (index == subtitle) return
        subtitle = index
        changed()
    }

    override val drawsSubtitles = false
    override fun addExternalSubtitle(url: String, language: String, title: String, done: (Boolean) -> Unit) = false
    override fun removeExternalSubtitles() {}
    override fun applySubtitleStyle(prefs: PlayerPrefs, style: AppSettings, lift: Float) {}
    override fun cuesAt(positionMs: Long): List<UiCue> = emptyList()
    override val supportsShaders = false
    override fun setShaders(paths: List<String>) {}

    override fun release(onReleased: () -> Unit) {
        scope.cancel()
        close()
        inner.listener = null
        inner.release(onReleased)
    }

    private companion object {
        /** How far back the stream's own segments are surely still there. */
        const val BEHIND_MS = 60_000L
        /** The oldest pieces may be deleted while they are asked for. */
        const val KEPT_MS = 5_000L
        /** How much further ahead, in seconds, a computer renders for this network. */
        var cushion = 0.0
        /** How long a computer that went away may take to come back before the title plays as it is. */
        const val RETURN_MS = 15_000L
    }
}
