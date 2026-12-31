package app.harbor.android.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import app.harbor.android.R
import app.harbor.android.data.Net
import app.harbor.android.data.radio.RadioCovers
import app.harbor.android.data.radio.RadioStation
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The station that's on. [song] is what the station says it's playing, with its [cover] when there's one. */
data class RadioNow(val station: RadioStation, val song: String? = null, val cover: String? = null, val playing: Boolean = false, val loading: Boolean = true, val failed: Boolean = false)

/** The radio, for the screens: one station at a time, going on in the background. Main thread only. */
object RadioPlayer {
    private const val AROUND = 50
    private val _now = MutableStateFlow<RadioNow?>(null)
    val now: StateFlow<RadioNow?> = _now.asStateFlow()

    /** The stations handed to the service by id: addresses stay in memory, out of what's sent between them. */
    internal var stations: Map<String, RadioStation> = emptyMap()
        private set
    private var controller: ListenableFuture<MediaController>? = null

    /** Plays [station]; next and previous go through [list]. The one that's on already pauses or goes on. */
    fun play(context: Context, station: RadioStation, list: List<RadioStation>) {
        val on = _now.value
        if (on?.station?.id == station.id && !on.failed) return toggle()
        val at = list.indexOfFirst { it.id == station.id }
        val around = if (at < 0) listOf(station) else list.subList((at - AROUND).coerceAtLeast(0), (at + AROUND).coerceAtMost(list.size)).distinctBy { it.id }
        stations = around.associateBy { it.id }
        _now.value = RadioNow(station)
        val items = around.map { MediaItem.Builder().setMediaId(it.id).build() }
        ready(context.applicationContext) {
            it.setMediaItems(items, around.indexOfFirst { s -> s.id == station.id }, C.TIME_UNSET)
            it.prepare()
            it.play()
        }
    }

    fun toggle() {
        val on = _now.value ?: return
        command { c ->
            if (on.failed) { c.seekToDefaultPosition(); c.prepare(); c.play() }
            else if (c.playWhenReady && c.playbackState != Player.STATE_IDLE) c.pause()
            else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
        }
    }

    fun pause() = command { it.pause() }

    fun stop(context: Context) {
        _now.value = null
        controller?.let { future ->
            controller = null
            runCatching { if (future.isDone) future.get().run { stop(); clearMediaItems() } }
            MediaController.releaseFuture(future)
        }
        context.applicationContext.stopService(Intent(context.applicationContext, RadioService::class.java))
    }

    private fun command(action: (MediaController) -> Unit) {
        controller?.takeIf { it.isDone }?.let { runCatching { action(it.get()) } }
    }

    private fun ready(app: Context, action: (MediaController) -> Unit) {
        val held = controller?.takeIf { !it.isDone || runCatching { it.get().isConnected }.getOrDefault(false) }
        val future = held ?: MediaController.Builder(app, SessionToken(app, ComponentName(app, RadioService::class.java))).buildAsync().also { controller = it }
        future.addListener({
            // Stopped, or another station picked, while the service was starting.
            if (controller === future) runCatching { action(future.get()) }.onFailure { _now.value = _now.value?.copy(loading = false, failed = true) }
        }, ContextCompat.getMainExecutor(app))
    }

    internal fun show(now: RadioNow) { if (_now.value != null) _now.value = now }
    internal fun gone() {
        _now.value = null
        controller?.let(MediaController::releaseFuture)
        controller = null
    }
}

/** Keeps the radio playing with Harbor in the background or the screen off, with Android's own media controls. */
@OptIn(UnstableApi::class)
class RadioService : MediaSessionService() {
    private companion object {
        const val TRIES = 4
        /** Paused longer than this, a station starts again where it is now, not where it was. */
        const val STALE_MS = 15_000L
    }

    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val main = Handler(Looper.getMainLooper())
    private var current: RadioStation? = null
    private var song: String? = null
    private var cover: String? = null
    private var looking: Job? = null
    private val scope = MainScope()
    private var tries = 0
    private var waiting = false
    private var failed = false
    private var pausedAt = 0L
    @Volatile private var headers: Map<String, String> = emptyMap()

    /** A station its server refuses isn't asked for again and again. */
    private val policy = object : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if ((info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode in 400..499) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }

    private val again = Runnable { waiting = false; player.seekToDefaultPosition(); player.prepare() }
    private val steady = Runnable { tries = 0 }

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val data = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http)) { it.withAdditionalHeaders(mapOf("User-Agent" to Net.USER_AGENT) + headers) }
        player = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(data).setLoadErrorHandlingPolicy(policy))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        // A station whose connection closes carries on with itself, not with the next one in the list.
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(listener)
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.harbor_mark) })
        val open = packageManager.getLaunchIntentForPackage(packageName)
        session = MediaSession.Builder(this, player).setId("radio").setCallback(callback)
            .apply { if (open != null) setSessionActivity(PendingIntent.getActivity(this@RadioService, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    private val callback = object : MediaSession.Callback {
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.mapNotNull { asked -> RadioPlayer.stations[asked.mediaId]?.let(::item) }.toMutableList())
    }

    private fun item(s: RadioStation, playing: String? = null, cover: String? = null): MediaItem = MediaItem.Builder().setMediaId(s.id).setUri(s.url).setMediaMetadata(
        MediaMetadata.Builder().setTitle(playing ?: s.name).setArtist(if (playing != null) s.name else s.about).setStation(s.name)
            .setArtworkUri((cover ?: s.logo)?.let(Uri::parse)).setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION).setIsPlayable(true).setIsBrowsable(false).build(),
    ).build()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val next = mediaItem?.let { RadioPlayer.stations[it.mediaId] }
            if (next == null || next.id == current?.id && next.url == current?.url && !failed) return
            current = next
            headers = next.headers
            song = null
            cover = null
            looking?.cancel()
            tries = 0
            failed = false
            waiting = false
            main.removeCallbacks(again)
            sync()
        }

        override fun onMetadata(metadata: Metadata) {
            val sent = (0 until metadata.length()).firstNotNullOfOrNull { i -> (metadata[i] as? IcyInfo)?.takeIf { it.title != null } } ?: return
            val title = sent.title.orEmpty().trim().trim('-', ' ')
            val station = current ?: return
            val next = title.ifEmpty { null }?.takeIf { !it.equals(station.name, ignoreCase = true) }
            if (next == song) return
            song = next
            cover = next?.let { RadioCovers.sent(sent.url) }
            describe(station)
            looking?.cancel()
            if (next != null && cover == null) looking = scope.launch {
                // Stations that flick through messages don't ask for each one.
                delay(1_500)
                val found = RadioCovers.find(next) ?: return@launch
                if (current?.id != station.id || song != next) return@launch
                cover = found
                describe(station)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) { pausedAt = SystemClock.elapsedRealtime(); return }
            if (pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > STALE_MS && player.playbackState != Player.STATE_IDLE) {
                player.stop()
                player.seekToDefaultPosition()
                player.prepare()
            }
            pausedAt = 0
        }

        override fun onPlayerError(error: PlaybackException) {
            main.removeCallbacks(steady)
            val refused = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS || error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            val unreadable = error.errorCode in 3000..3999 || error.errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED
            if (unreadable || tries >= (if (refused) 1 else TRIES)) {
                failed = true
                tries = 0
            } else {
                tries++
                waiting = true
                main.postDelayed(again, 900L * tries)
            }
            sync()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY) failed = false
            main.removeCallbacks(steady)
            if (player.isPlaying) main.postDelayed(steady, 15_000)
            sync()
        }
    }

    /** Only its words and picture change, so the sound goes on. */
    private fun describe(station: RadioStation) {
        if (player.mediaItemCount > 0) player.replaceMediaItem(player.currentMediaItemIndex, item(station, song, cover))
        sync()
    }

    private fun sync() {
        val station = current ?: return
        if (player.mediaItemCount == 0) return
        val loading = !failed && (waiting || player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        RadioPlayer.show(RadioNow(station, song, cover, player.isPlaying, loading, failed))
    }

    /** Harbor was swiped away from the recent apps: that closes the radio too. Leaving it for another app doesn't. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        player.stop()
        player.clearMediaItems()
        RadioPlayer.stop(this)
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        session?.release()
        session = null
        player.removeListener(listener)
        player.release()
        RadioPlayer.gone()
        super.onDestroy()
    }
}
