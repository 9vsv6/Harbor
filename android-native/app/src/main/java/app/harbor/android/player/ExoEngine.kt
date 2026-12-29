package app.harbor.android.player

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Net
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.Net.await
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.Locale

/**
 * Media3, the fallback engine: hardware decoding, FFmpeg for audio, and Harbor's own
 * subtitle collector (Renderers.kt) so Harbor can draw and shift every subtitle.
 */
@OptIn(UnstableApi::class)
class ExoEngine internal constructor(
    context: Context,
    setup: EngineSetup,
    private val streamTypes: StreamTypeCache,
) : Engine {
    override val name = "Media3"
    private val tv = app.harbor.android.perf.Perf.isTv
    private val cueStore = CueStore()
    private val audioDelay = AudioDelay()
    private val bitmaps = java.util.WeakHashMap<android.graphics.Bitmap, androidx.compose.ui.graphics.ImageBitmap>()
    // Streams go through OkHttp, on Harbor's shared connection pool: IPv4 addresses are
    // tried first, since a host whose IPv6 route is broken or slow (common on mobile networks and some
    // debrid CDNs) otherwise costs a stalled connect on every range request.
    // Media3's default 8 s read timeout fails a 4K stream whenever the server pauses longer; each
    // failure is a retry and a stall. 30 s, as mpv gets. Harbor's torrent engine holds a read until
    // the next piece is whole, so its own streams get 65 s.
    private val streamClient = Net.client.newBuilder()
        .dns(IPv4FirstDns)
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val remoteHttp = OkHttpDataSource.Factory(streamClient)
    private val localHttp = OkHttpDataSource.Factory(streamClient.newBuilder().readTimeout(65, java.util.concurrent.TimeUnit.SECONDS).build())
    @Volatile private var localEngineStream = false
    private val http = object : HttpDataSource.Factory {
        override fun createDataSource(): HttpDataSource = (if (localEngineStream) localHttp else remoteHttp).createDataSource()
        override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory = apply {
            remoteHttp.setDefaultRequestProperties(defaultRequestProperties)
            localHttp.setDefaultRequestProperties(defaultRequestProperties)
        }
        fun setUserAgent(userAgent: String) {
            remoteHttp.setUserAgent(userAgent)
            localHttp.setUserAgent(userAgent)
        }
    }
    private val output = AudioOutputCapabilities(context)
    private val renderers = HarborRenderersFactory(context, cueStore, audioDelay, setup.settings, output)
    private val trackSelector = DefaultTrackSelector(context).apply {
        if (setup.settings.audioPassthrough) parameters = buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true).build()
    }
    private val connectionDrop = ConnectionDrop()
    private val connectionWatch = ConnectionWatch(context, connectionDrop)
    override val waitingForConnection: Boolean get() = connectionDrop.waiting
    private val dataSources = DefaultDataSource.Factory(context, http)
    private val loadErrors = DropTolerantLoads(connectionDrop)
    private val player: ExoPlayer = ExoPlayer.Builder(context, renderers)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources).setLoadErrorHandlingPolicy(loadErrors))
        .setLoadControl(streamLoadControl(context, setup.settings.bufferSize))
        .build()
    private val playerView = PlayerView(context).apply {
        useController = false
        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        setBackgroundColor(Color.BLACK)
        // Harbor draws every subtitle itself, so Media3's subtitle view stays empty.
        subtitleView?.visibility = View.GONE
        player = this@ExoEngine.player
    }
    override val view: View get() = playerView
    override var listener: EngineListener? = null

    init {
        output.onChanged = { renderers.audioCapabilitiesChanged() }
        player.setAudioAttributes(
            AudioOutputCapabilities.attributes,
            true,
        )
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages(*setup.audioLanguages.toTypedArray())
            .setPreferredTextLanguages(*setup.subtitleLanguages.toTypedArray())
            // Subtitles off by default: don't turn on tracks just because the file flags them as default.
            .apply { if (setup.subtitleLanguages.isEmpty()) setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT) }
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                checkFirstFrame()
                listener?.onPlayingChanged(isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                checkFirstFrame()
                listener?.onBufferingChanged(playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE)
                if (playbackState == Player.STATE_ENDED) listener?.onEnded()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (tv && !cantPlay && error.errorCode in DECODER_BUSY && decoderTries < DECODER_RETRY_MS.size) {
                    main.postDelayed(askDecoderAgain, DECODER_RETRY_MS[decoderTries++])
                    return
                }
                cantPlay = error.errorCode in UNPLAYABLE
                refused = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                httpStatus = generateSequence(error.cause) { it.cause }.take(6)
                    .firstNotNullOfOrNull { (it as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode } ?: 0
                listener?.onError(
                    when (error.errorCode) {
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server refused the video (${error.cause?.message?.take(60) ?: "HTTP error"})."
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "The video server didn't answer. Check your connection."
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "This device can't decode this video."
                        else -> "Playback failed (${error.errorCodeName})."
                    },
                )
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                listener?.onVideoSizeChanged()
            }

            override fun onRenderedFirstFrame() {
                renderedFirstFrame = true
                waitingForFrame = false
                main.removeCallbacks(firstFrameTimeout)
            }

            override fun onTracksChanged(tracks: Tracks) {
                listener?.onTracksChanged()
                // With no decoder for the video track Media3 plays audio over black; say why instead.
                val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                // Once per video: track changes (a new audio track, say) fire this again.
                // "Exceeds capabilities" isn't "no decoder": Media3 still tries those, and many TVs under-report.
                if (!toldUnsupported && video.isNotEmpty() && video.none { g -> (0 until g.length).any { g.isTrackSupported(it, true) } }) {
                    toldUnsupported = true
                    cantPlay = true
                    listener?.onError("This device can't decode ${describeVideo(video.first().getTrackFormat(0))} video.")
                }
                // An unsupported audio track need not be fatal to Media3: it can silently play
                // just the picture. Try mpv when none of the file's audio tracks can be decoded.
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if ((tv || setup.settings.engine == "auto") && !toldUnsupported && audio.isNotEmpty() && audio.none { g -> (0 until g.length).any { g.isTrackSupported(it, true) } }) {
                    toldUnsupported = true
                    cantPlay = true
                    listener?.onError("This device can't decode this file's audio.")
                }
                checkFirstFrame()
            }
        })
    }

    /** Whether this video's "can't decode" message was already given. */
    private var toldUnsupported = false

    /** Media3 itself can't read or decode this video (not a network or server failure): another engine might. */
    var cantPlay = false
        private set
    /** The server answered, and said no (404, 403…): asking again with another player won't change it. */
    var refused = false
        private set
    /** What the server answered with the last error; 0 when that wasn't it. */
    var httpStatus = 0
        private set

    private val main = Handler(Looper.getMainLooper())
    private var renderedFirstFrame = false
    private var waitingForFrame = false
    // A TV with little memory free refuses its only video decoder for a moment (error -12), then gives it:
    // going to mpv at once left a weak TV with a slideshow.
    private var decoderTries = 0
    private val askDecoderAgain = Runnable { player.prepare() }
    private val firstFrameTimeout = Runnable {
        waitingForFrame = false
        if (needsFirstFrame()) {
            cantPlay = true
            listener?.onError("The video decoder didn't produce a picture.")
        }
    }

    // Some TV decoders accept a format and advance the audio clock but never render video.
    // Only time READY playback with a selected video: a slow server or a pause isn't a decoder failure.
    private fun needsFirstFrame() = tv && !renderedFirstFrame && !cantPlay && player.isPlaying && playerView.isShown &&
        player.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }

    private fun checkFirstFrame() {
        if (!needsFirstFrame()) {
            main.removeCallbacks(firstFrameTimeout)
            waitingForFrame = false
        } else if (!waitingForFrame) {
            waitingForFrame = true
            main.postDelayed(firstFrameTimeout, 12_000)
        }
    }

    private val sourceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sourceJob: Job? = null
    private var probeKey: StreamProbeKey? = null
    private var probe: Deferred<StreamType?>? = null

    internal fun cancelSourcePreparation() {
        sourceJob?.cancel()
        sourceJob = null
        probe?.cancel()
        probe = null
        probeKey = null
    }

    internal fun prepareSource(url: String, headers: Map<String, String>, filename: String?): Job? {
        val key = StreamProbeKey(url, headers)
        if (probeKey == key) return probe
        cancelSourcePreparation()
        if (knownStreamType(url, filename) != null || streamTypes[key] != null) return null
        // Until we know whether this is a manifest, Media3 would try to open it as a plain file.
        probeKey = key
        probe = sourceScope.async {
            streamType(url, headers)?.also { streamTypes[key] = it }
        }
        return probe
    }

    override fun load(
        url: String,
        headers: Map<String, String>,
        startMs: Long,
        filename: String?,
        externalSubtitles: List<ExternalSubtitleTrack>,
    ) {
        main.removeCallbacks(firstFrameTimeout)
        main.removeCallbacks(askDecoderAgain)
        decoderTries = 0
        waitingForFrame = false
        renderedFirstFrame = false
        toldUnsupported = false
        cantPlay = false
        // Data sources read the factory's properties when they open, so this covers the new item.
        http.setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: Net.USER_AGENT)
        http.setDefaultRequestProperties(headers.filterKeys { !it.equals("User-Agent", true) })
        // The local torrent engine holds a read until the next piece is whole: big pieces on a slow swarm take a while.
        localEngineStream = app.harbor.android.data.TorrentEngine.isLocalEngineUrl(url)
        sourceJob?.cancel()
        val type = knownStreamType(url, filename) ?: streamTypes[StreamProbeKey(url, headers)]
        if (type != null) {
            cancelSourcePreparation()
            start(mediaItem(url, type, externalSubtitles), startMs)
            return
        }
        prepareSource(url, headers, filename)
        val pending = probe
        player.stop()
        sourceJob = sourceScope.launch {
            val detected = pending?.await()
            probe = null
            probeKey = null
            start(mediaItem(url, detected, externalSubtitles), startMs)
        }
    }

    private fun subtitleMimeType(sub: ExternalSubtitleTrack): String {
        val hint = (sub.codec ?: sub.url.substringBefore('?').substringAfterLast('.', "")).lowercase(Locale.ROOT)
        return when (hint) {
            "vtt", "webvtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml", "dfxp" -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
    }

    private fun mediaItem(url: String, type: StreamType?, externalSubtitles: List<ExternalSubtitleTrack>): MediaItem {
        val builder = MediaItem.Builder().setUri(url)
            .setMimeType(when (type) {
                StreamType.HLS -> MimeTypes.APPLICATION_M3U8
                StreamType.DASH -> MimeTypes.APPLICATION_MPD
                else -> null
            })
        if (externalSubtitles.isNotEmpty()) {
            builder.setSubtitleConfigurations(
                externalSubtitles.map { sub ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                        .setMimeType(subtitleMimeType(sub))
                        .setLanguage(sub.language.ifBlank { "und" })
                        .setLabel(sub.label?.takeIf { it.isNotBlank() } ?: sub.language)
                        .build()
                },
            )
        }
        return builder.build()
    }

    private fun start(item: MediaItem, startMs: Long) {
        renderedFirstFrame = false
        try {
            // Below zero: a live channel, which starts where the broadcast is rather than at the oldest part kept.
            pairedStream = PairedHls.matches(item.localConfiguration?.uri)
            if (pairedStream) player.setMediaSource(PairedHls.factory(dataSources, loadErrors).createMediaSource(item), startMs.coerceAtLeast(0))
            else if (startMs < 0) player.setMediaItem(item) else player.setMediaItem(item, startMs)
            player.prepare()
            player.play()
        } catch (error: IllegalStateException) {
            // A stream type without an installed Media3 source module throws here, before
            // onPlayerError can run. Let the normal engine fallback handle it instead of crashing.
            cantPlay = true
            listener?.onError("Media3 couldn't open this stream format.")
        }
    }

    override fun play() = player.play()
    override fun pause() = player.pause()
    override val isPlaying get() = player.isPlaying
    override val wantsPlay get() = player.playWhenReady && player.playbackState != androidx.media3.common.Player.STATE_ENDED
    override val ended get() = player.playbackState == Player.STATE_ENDED
    private var pairedStream = false
    private val period = androidx.media3.common.Timeline.Period()
    /** A paired computer deletes the pieces already shown; Media3 then counts from the oldest one left. This much was dropped. */
    private val droppedMs: Long get() {
        val timeline = if (pairedStream) player.currentTimeline else return 0
        return if (timeline.isEmpty) 0 else -timeline.getPeriod(player.currentPeriodIndex, period).positionInWindowMs
    }
    override val positionMs get() = player.currentPosition + droppedMs
    override val durationMs get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    override val bufferedMs get() = player.bufferedPosition + droppedMs
    override val earliestMs get() = droppedMs
    override val loading get() = player.isLoading
    override fun seekTo(positionMs: Long) = player.seekTo((positionMs - droppedMs).coerceAtLeast(0))
    override fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)
    override fun setFit(fit: Fit) {
        playerView.resizeMode = fit.mode
    }
    override fun setAudioDelay(delayMs: Long) {
        audioDelay.us = delayMs * 1000
    }
    // Harbor applies the subtitle offset when it draws (cuesAt is called with the shifted time).
    override fun setSubDelay(delayMs: Long) {}
    override val videoSize get() = player.videoSize.takeIf { it.width > 0 && it.height > 0 }?.let { it.width to it.height }

    override fun readStats(done: (List<Pair<String, String>>) -> Unit) {
        val rows = ArrayList<Pair<String, String>>()
        videoSize?.let { (width, height) -> rows += "Resolution" to "$width × $height" }
        player.videoFormat?.let { format ->
            (format.codecs ?: format.sampleMimeType)?.let { rows += "Video codec" to it }
            val transfer = when {
                format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "pq"
                else -> when (format.colorInfo?.colorTransfer) {
                    C.COLOR_TRANSFER_ST2084 -> "pq"
                    C.COLOR_TRANSFER_HLG -> "hlg"
                    C.COLOR_TRANSFER_SDR -> "bt.1886"
                    else -> null
                }
            }
            transfer?.let { rows += "Source transfer" to it }
            if (format.frameRate > 0) rows += "Frame rate" to "%.2f".format(Locale.ROOT, format.frameRate)
            if (format.bitrate > 0) rows += "Video bitrate" to bitrateLabel(format.bitrate.toDouble())
        }
        player.audioFormat?.let { format ->
            (format.codecs ?: format.sampleMimeType)?.let { rows += "Audio codec" to it }
            if (format.bitrate > 0) rows += "Audio bitrate" to bitrateLabel(format.bitrate.toDouble())
        }
        player.videoDecoderCounters?.let { rows += "Dropped (decode / vo)" to "${it.droppedInputBufferCount} / ${it.droppedBufferCount}" }
        rows += "Cache buffering" to "${player.bufferedPercentage}%"
        done(rows)
    }

    private fun tracksOf(type: Int): List<EngineTrack> {
        val out = ArrayList<EngineTrack>()
        player.currentTracks.groups.forEachIndexed { g, group ->
            if (group.type != type) return@forEachIndexed
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i, true)) continue
                val format = group.getTrackFormat(i)
                out += EngineTrack(
                    key = "$g:$i",
                    label = trackName(format.language, format.label, out.size + 1),
                    detail = if (type == C.TRACK_TYPE_AUDIO) audioDetail(format) else textDetail(format),
                    selected = group.isTrackSelected(i),
                    language = format.language,
                    title = format.label,
                    codec = format.codecs ?: format.sampleMimeType?.substringAfter('/'),
                    channels = format.channelCount.takeIf { it > 0 },
                    commentary = format.roleFlags and C.ROLE_FLAG_COMMENTARY != 0 ||
                        format.label?.contains("commentary", ignoreCase = true) == true,
                )
            }
        }
        return out
    }

    override fun audioTracks() = tracksOf(C.TRACK_TYPE_AUDIO)
    override fun textTracks() = tracksOf(C.TRACK_TYPE_TEXT)

    private fun override(key: String): TrackSelectionOverride? {
        val (g, i) = key.split(':').map { it.toIntOrNull() ?: return null }
        val group = player.currentTracks.groups.getOrNull(g) ?: return null
        return TrackSelectionOverride(group.mediaTrackGroup, i)
    }

    override fun selectAudio(key: String) {
        val chosen = override(key) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(chosen).build()
    }

    override fun selectText(key: String?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (key == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val chosen = override(key) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(chosen)
        }
        player.trackSelectionParameters = builder.build()
    }

    override val drawsSubtitles = false
    override fun addExternalSubtitle(url: String, language: String, title: String, done: (Boolean) -> Unit) = false
    override fun removeExternalSubtitles() {}
    override fun applySubtitleStyle(prefs: PlayerPrefs, style: AppSettings, lift: Float) {}

    override val hdrVideo: Boolean get() = player.videoFormat?.let {
        it.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION || androidx.media3.common.ColorInfo.isTransferHdr(it.colorInfo)
    } ?: false

    override fun cuesAt(positionMs: Long): List<UiCue> = cueStore.at(positionMs).mapNotNull { it.toUi() }

    override fun subtitleLines(): List<SubtitleFile.Cue> = cueStore.lines()

    private fun Cue.toUi(): UiCue? {
        val image = bitmap?.let { bmp -> bitmaps.getOrPut(bmp) { bmp.asImageBitmap() } }
        val words = text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (image == null && words == null) return null
        // Events placed in the upper part of the picture (signs, top-positioned lines) stay there.
        val top = line != Cue.DIMEN_UNSET && lineType == Cue.LINE_TYPE_FRACTION && line < 0.4f
        return UiCue(text = words, image = image, top = top, width = if (size != Cue.DIMEN_UNSET) size else 0f)
    }

    override fun setVolume(level: Float) {
        player.volume = level.coerceIn(0f, 1f)
    }

    override val supportsShaders = false
    override fun setShaders(paths: List<String>) {}

    override fun release(onReleased: () -> Unit) {
        cancelSourcePreparation()
        sourceScope.cancel()
        output.release()
        connectionWatch.close()
        main.removeCallbacks(firstFrameTimeout)
        main.removeCallbacks(askDecoderAgain)
        // The view lets go first, so nothing in it touches the released player during teardown.
        playerView.player = null
        player.release()
        onReleased()
    }
}

/** The decoder exists but wasn't given, or was taken back: worth asking again after these pauses. */
private val DECODER_BUSY = setOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED)
private val DECODER_RETRY_MS = longArrayOf(800, 1_800)

/** Failures that come from the video itself: its container, its codecs, or this device's decoders for them. */
private val UNPLAYABLE = setOf(
    PlaybackException.ERROR_CODE_UNSPECIFIED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
)

private fun knownStreamType(url: String, filename: String?): StreamType? {
    val uri = Uri.parse(url)
    if (Util.inferContentType(uri) != C.CONTENT_TYPE_OTHER) return StreamType.DEFAULT
    streamTypeFromFilename(uri.lastPathSegment)?.let { return it }
    if (uri.scheme?.startsWith("http", ignoreCase = true) != true) return StreamType.DEFAULT
    return streamTypeFromFilename(filename)
}

private val sniffClient by lazy { Net.client.newBuilder().callTimeout(3, java.util.concurrent.TimeUnit.SECONDS).build() }

private suspend fun streamType(url: String, headers: Map<String, String>): StreamType? = try {
    val request = okhttp3.Request.Builder().url(url).header("User-Agent", Net.USER_AGENT).header("Range", "bytes=0-2047")
        .apply { headers.forEach { (name, value) -> header(name, value) } }.build()
    sniffClient.newCall(request).await { response ->
        if (!response.isSuccessful) return@await null
        val bytes = ByteArray(2048)
        val read = response.body?.byteStream()?.read(bytes) ?: -1
        val start = if (read > 0) String(bytes, 0, read, Charsets.ISO_8859_1) else ""
        streamTypeFromProbe(response.header("Content-Type"), start)
    }
} catch (_: IOException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private fun audioDetail(format: Format): String? {
    val codec = when (format.sampleMimeType) {
        MimeTypes.AUDIO_AC3 -> "Dolby Digital"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        else -> format.sampleMimeType?.substringAfter('/')?.uppercase()
    }
    return listOfNotNull(codec, channelLabel(format.channelCount.takeIf { it != Format.NO_VALUE })).joinToString(" · ").ifEmpty { null }
}

private fun textDetail(format: Format): String? = buildList {
    // Subtitles parsed while reading the file report their original type in codecs.
    val mime = if (format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) format.codecs else format.sampleMimeType
    if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) add("Forced")
    when (mime) {
        MimeTypes.TEXT_SSA -> add("Styled")
        MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS -> add("Image")
    }
    if (format.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0) add("SDH")
}.joinToString(" · ").ifEmpty { null }

private fun describeVideo(format: Format): String {
    val codecs = format.codecs.orEmpty()
    return when (format.sampleMimeType) {
        // avc1.6E.... is the High 10 profile: common in anime, decoded in hardware almost nowhere.
        MimeTypes.VIDEO_H264 -> if (codecs.startsWith("avc1.6E", true)) "10-bit H.264 (Hi10P)" else "H.264"
        MimeTypes.VIDEO_H265 -> if (codecs.contains(".2.")) "10-bit HEVC" else "HEVC"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP9 -> "VP9"
        else -> format.sampleMimeType?.substringAfter('/')?.uppercase() ?: "this"
    }
}

/** "English · Director's commentary", "English", or "Track 2". */
internal fun trackName(language: String?, label: String?, number: Int): String {
    val lang = language?.takeIf { it != "und" && it.isNotBlank() }?.let { languageName(it) }
    val name = label?.takeIf { it.isNotBlank() }
    return when {
        lang != null && name != null && !name.equals(lang, true) -> "$lang · $name"
        lang != null -> lang
        name != null -> name
        else -> "Track $number"
    }
}

internal fun channelLabel(channels: Int?): String? = when (channels) {
    null -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channels ch"
}

/**
 * After running dry, playback goes on once 5 s are there, not Media3's 2 s: on a stream that arrives a
 * little slower than it plays (a 4K remux), 2 s is a stop every few seconds.
 *
 * Media3 sizes its buffer from the tracks: about 140 MB for a 4K remux. On a 1–2 GB TV box that pushes
 * Android to kill other processes (the launcher, the TV's own services) and the whole TV can fall over.
 * There, the same RAM budget mpv gets (Settings → Buffer size); elsewhere Media3's default.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun streamLoadControl(context: android.content.Context, bufferSize: String): androidx.media3.exoplayer.LoadControl {
    val control = androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(
        androidx.media3.exoplayer.DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, androidx.media3.exoplayer.DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
        androidx.media3.exoplayer.DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, 5_000,
    )
    val memory = android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }
    if (memory.totalMem !in 1 until 2_500L * 1024 * 1024) return control.build()
    // A low-RAM TV (1.5 GB, say) keeps 32 MB even when "large" is chosen: the decoder and the TV's own services need the rest.
    val mb = if (app.harbor.android.data.StreamFit.constrainedTv) 32 else when (bufferSize) { "small" -> 32; "large" -> 96; else -> 48 }
    return control
        .setTargetBufferBytes(mb * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
}

/** Puts a host's IPv4 addresses ahead of its IPv6 ones; IPv6 is still tried after them. */
private object IPv4FirstDns : okhttp3.Dns {
    override fun lookup(hostname: String): List<java.net.InetAddress> =
        okhttp3.Dns.SYSTEM.lookup(hostname).sortedBy { if (it is java.net.Inet4Address) 0 else 1 }
}
