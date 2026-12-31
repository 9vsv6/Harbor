package app.harbor.android.player

import android.view.View
import app.harbor.android.data.AppSettings
import app.harbor.android.data.PlayerPrefs

/** A track as an engine reports it; the activity turns these into menu rows. */
data class EngineTrack(
    val key: String,
    val label: String,
    val detail: String?,
    val selected: Boolean,
    val language: String?,
    val commentary: Boolean = false,
    /** Added from an addon or external audio file (mpv loads those as its own tracks). */
    val external: Boolean = false,
    val title: String? = null,
    val codec: String? = null,
    val channels: Int? = null,
    val default: Boolean = false,
    /** File path of an added external track (mpv's `external-filename`), when present. */
    val externalFilename: String? = null,
)

/** A chapter mark in the file (mpv's chapter-list). */
data class Chapter(val title: String?, val startMs: Long)

/**
 * What an engine needs from the settings when it starts: audio and subtitle languages in
 * order of preference (no subtitle languages means subtitles start off), and the rest.
 */
data class EngineSetup(val audioLanguages: List<String>, val subtitleLanguages: List<String>, val settings: AppSettings)

interface EngineListener {
    fun onPlayingChanged(playing: Boolean)
    fun onBufferingChanged(buffering: Boolean)
    fun onEnded()
    fun onError(message: String)
    fun onTracksChanged()
    fun onVideoSizeChanged()
    fun onChaptersChanged() {}
}

@kotlinx.serialization.Serializable
data class ExternalSubtitleTrack(
    val url: String,
    val language: String = "und",
    val label: String? = null,
    val codec: String? = null,
)

/**
 * What the player screen needs from a playback engine. mpv is the main engine, as in
 * Harbor's desktop player; Media3 is the fallback when mpv can't start on a device.
 */
interface Engine {
    val name: String
    val view: View
    var listener: EngineListener?

    fun load(
        url: String,
        headers: Map<String, String>,
        startMs: Long,
        filename: String? = null,
        externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    )
    fun play()
    fun pause()
    val isPlaying: Boolean
    /** The device lost its connection a moment ago and the engine is waiting for it, so the source isn't to blame. */
    val waitingForConnection: Boolean get() = false
    /** Playing or about to (buffering with play on): Play/Pause pauses it rather than "playing" again. */
    val wantsPlay: Boolean get() = isPlaying
    val ended: Boolean
    val positionMs: Long
    /** 0 while unknown. */
    val durationMs: Long
    val bufferedMs: Long
    /** Where what is still there of a stream begins; later than 0 only once a paired computer deleted what was shown. */
    val earliestMs: Long get() = 0
    /** Whether the engine is fetching video right now (so what arrives meanwhile is the connection's speed). */
    val loading: Boolean get() = false
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)

    /** Plays [speed] times [nudge], a small change to stay in step with a room: the screen's refresh rate follows [speed] alone. */
    fun setSpeed(speed: Float, nudge: Float) = setSpeed(speed * nudge)
    fun setFit(fit: Fit)
    fun setAudioDelay(delayMs: Long)
    fun setSubDelay(delayMs: Long)

    /** Subtitle timing speed (a frame-rate fix) for subtitles the engine draws itself. */
    fun setSubSpeed(speed: Double) {}
    val videoSize: Pair<Int, Int>?
    /** The picture goes to the screen as HDR (mpv turns it into ordinary colours first). */
    val hdrVideo: Boolean get() = false

    fun audioTracks(): List<EngineTrack>
    fun textTracks(): List<EngineTrack>
    fun selectAudio(key: String)
    /** null turns subtitles off. */
    fun selectText(key: String?)

    /** True when the engine draws subtitles itself (mpv, with libass); else Harbor draws them. */
    val drawsSubtitles: Boolean
    /**
     * Loads an addon subtitle as the engine's own track, in the background; `done` hears whether it
     * loaded (on any thread). Engines that can't return false.
     */
    fun addExternalSubtitle(url: String, language: String, title: String, done: (Boolean) -> Unit = {}): Boolean
    fun removeExternalSubtitles()
    /** [lift]: how far (a fraction of the height) bottom subtitles rise to clear the controls. */
    fun applySubtitleStyle(prefs: PlayerPrefs, style: AppSettings, lift: Float)

    /** Moves the subtitles only, for each step of their glide as the controls show and hide. */
    fun moveSubtitles(prefs: PlayerPrefs, lift: Float) {}
    /** Subtitle events for Harbor to draw at `positionMs` (engines that don't draw them). */
    fun cuesAt(positionMs: Long): List<UiCue>

    /**
     * The lines of the selected embedded text subtitle the engine knows, by start, in subtitle time
     * (before any delay), for the live sync list. Media3 knows everything read ahead; mpv can't look
     * ahead, so it has the lines shown so far.
     */
    fun subtitleLines(): List<SubtitleFile.Cue> = emptyList()

    /** True when [subtitleLines] only grows as the video plays (mpv). */
    val subtitleLinesAsPlayed: Boolean get() = false

    /** GLSL shaders (Anime4K); false when the engine has no shader support. */
    val supportsShaders: Boolean
    fun setShaders(paths: List<String>)

    /** Frames the video output dropped for being late (mpv's frame-drop-count); 0 where unknown. */
    val droppedFrames: Long get() = 0

    /** What the stats panel shows, read off the main thread where that can wait: a name (as PC's) and its value. "Source transfer" also says if it is HDR. */
    fun readStats(done: (List<Pair<String, String>>) -> Unit) = done(emptyList())

    /** Brightness, contrast, saturation and gamma, -100 to 100, changed while it plays. */
    val supportsPicture: Boolean get() = false
    fun setPicture(brightness: Int, contrast: Int, saturation: Int, gamma: Int) {}

    /** A second subtitle shown at the top at the same time; null hides it. Engines that can't ignore it. */
    fun selectSecondaryText(key: String?) {}
    /** Loudest the engine may go, as a multiple of full volume (mpv can boost past 100%). */
    val maxVolume: Float get() = 1f
    fun setVolume(level: Float) {}

    /** The file's chapters, in order; empty when it has none or the engine can't read them. */
    fun chapters(): List<Chapter> = emptyList()

    /** True when the engine supports attaching and removing external audio tracks (mpv). */
    val supportsExternalAudio: Boolean get() = false

    /**
     * Attaches an external audio file as a track and selects it (`audio-add ... cached ...`).
     * Mirrors `external_audio_attach` in PC's `src-tauri/src/external_audio.rs`.
     */
    fun addExternalAudio(path: String, title: String, language: String?): Boolean = false

    /**
     * Removes an added external audio track, switching back to an embedded track first if it was
     * playing so the film never goes silent. Mirrors `external_audio_remove` in PC's
     * `src-tauri/src/external_audio.rs`.
     */
    fun removeExternalAudio(key: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Only added audio can be removed"))

    fun release(onReleased: () -> Unit = {})
}
