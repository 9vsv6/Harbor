package app.harbor.android.player

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media.app.NotificationCompat.MediaStyle
import app.harbor.android.R
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Pure gating and deduplication policy for [PlaybackMediaSession].
 * Mirrors Harbor PC's `src/lib/media-session.ts` (`mediaKeyGate`, `updateMediaControls`,
 * `notifyMediaSeeked`, `withdrawSession`) so only the owning player responds to system
 * media commands and periodic ticks do not spam OS session updates.
 */
internal object PlaybackMediaSessionPolicy {
    const val COMMAND_DEBOUNCE_MS = 350L
    const val PLAYING_DRIFT_MS = 1_200L
    const val PLAYING_SYNC_INTERVAL_MS = 5_000L
    const val PAUSED_DRIFT_MS = 500L
    const val SKIP_STEP_MS = 10_000L

    data class StateSnapshot(
        val playing: Boolean,
        val buffering: Boolean,
        val ended: Boolean,
        val title: String,
        val subtitle: String?,
        val artUrl: String?,
        val durationMs: Long,
        val positionMs: Long,
        val bufferedMs: Long,
        val speed: Float,
        val hasNext: Boolean,
        val hasPrevious: Boolean,
    ) {
        fun metadataKey(): String =
            "$title|${subtitle.orEmpty()}|${artUrl.orEmpty()}|${durationMs.coerceAtLeast(0L)}"

        fun playbackKey(): String =
            "${if (playing) 1 else 0}|${if (buffering) 1 else 0}|${if (ended) 1 else 0}|" +
                "${durationMs.coerceAtLeast(0L)}|$speed|${if (hasNext) 1 else 0}|${if (hasPrevious) 1 else 0}"
    }

    data class PublishDecision(
        val updateMetadata: Boolean,
        val updatePlaybackState: Boolean,
        val updateNotification: Boolean,
    ) {
        val any: Boolean get() = updateMetadata || updatePlaybackState || updateNotification
    }

    /** Mirrors PC `mediaKeyGate` in `src/lib/media-session.ts`. */
    fun shouldAcceptCommand(
        isOwner: Boolean,
        isCasting: Boolean,
        nowMs: Long,
        lastActionAtMs: Long,
        debounce: Boolean = true,
        isLocked: Boolean = false,
    ): Boolean {
        if (!isOwner || isCasting || isLocked) return false
        if (debounce && lastActionAtMs > 0L && nowMs - lastActionAtMs < COMMAND_DEBOUNCE_MS) return false
        return true
    }

    /** Mirrors PC `updateMediaControls` drift and state-change checks in `src/lib/media-session.ts`. */
    fun decidePublish(
        snapshot: StateSnapshot,
        nowMs: Long,
        lastMetadataKey: String?,
        lastPlaybackKey: String?,
        lastPositionMs: Long?,
        lastPositionAtMs: Long,
        lastPlaying: Boolean,
    ): PublishDecision {
        val metadataChanged = snapshot.metadataKey() != lastMetadataKey
        val playbackChanged = snapshot.playbackKey() != lastPlaybackKey
        val pos = snapshot.positionMs.coerceAtLeast(0L)

        val positionDrift = when {
            lastPositionMs == null || snapshot.playing != lastPlaying -> true
            snapshot.playing && !snapshot.buffering -> {
                val elapsed = (nowMs - lastPositionAtMs).coerceAtLeast(0L)
                val expected = lastPositionMs + (elapsed * snapshot.speed.coerceAtLeast(0.25f)).toLong()
                abs(pos - expected) > PLAYING_DRIFT_MS || elapsed >= PLAYING_SYNC_INTERVAL_MS
            }
            else -> abs(pos - lastPositionMs) > PAUSED_DRIFT_MS
        }

        return PublishDecision(
            updateMetadata = metadataChanged,
            updatePlaybackState = playbackChanged || positionDrift,
            updateNotification = metadataChanged || playbackChanged,
        )
    }
}

/**
 * Android system media controls for [PlayerActivity]: publishes metadata, artwork, duration,
 * position, and playback state through [MediaSessionCompat] and a [MediaStyle] notification so
 * headset buttons, Bluetooth controls, lock screen, notification shade, and picture-in-picture
 * controls all drive the active player engine (`MpvEngine` or `ExoEngine`).
 *
 * Mirrors Harbor PC's `src/lib/media-session.ts` (and commit `eeba9d5dd`): a paused session
 * remains published while the player is open, only the owning session handles commands, and
 * closing the player or handing off to Cast withdraws and releases ownership.
 */
internal class PlaybackMediaSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val isTv: Boolean,
    private val callbacks: Callbacks,
    /** The player the notification goes back to. */
    private val player: Class<*> = PlayerActivity::class.java,
) {
    interface Callbacks {
        fun isCasting(): Boolean
        fun isLocked(): Boolean
        fun onPlay()
        fun onPause()
        fun onTogglePlay()
        fun onSeekTo(positionMs: Long)
        fun onSkipBy(deltaMs: Long)
        fun onSkipToNext()
        fun onSkipToPrevious()
        fun onStop()
    }

    private val ownerId = nextOwnerId.incrementAndGet()
    private var released = false
    private var active = false
    private var lastActionAtMs = 0L
    private var lastMetadataKey: String? = null
    private var lastPlaybackKey: String? = null
    private var lastPositionMs: Long? = null
    private var lastPositionAtMs = 0L
    private var lastPlaying = false
    private var lastSnapshot: PlaybackMediaSessionPolicy.StateSnapshot? = null

    private var artUrlLoaded: String? = null
    private var artBitmap: Bitmap? = null
    private var artJob: Job? = null

    private val mediaSession = MediaSessionCompat(context, SESSION_TAG).apply {
        setSessionActivity(contentPendingIntent())
        setCallback(sessionCallback())
    }

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_TOGGLE_PLAY -> if (acceptCommand(debounce = true)) callbacks.onTogglePlay()
                ACTION_REWIND -> if (acceptCommand(debounce = true)) callbacks.onSkipBy(-PlaybackMediaSessionPolicy.SKIP_STEP_MS)
                ACTION_FORWARD -> if (acceptCommand(debounce = true)) callbacks.onSkipBy(PlaybackMediaSessionPolicy.SKIP_STEP_MS)
                ACTION_NEXT -> if (acceptCommand(debounce = true) && lastSnapshot?.hasNext == true) callbacks.onSkipToNext()
                ACTION_PREVIOUS -> if (acceptCommand(debounce = true) && lastSnapshot?.hasPrevious == true) callbacks.onSkipToPrevious()
                ACTION_STOP -> if (acceptCommand(debounce = true)) callbacks.onStop()
            }
        }
    }

    init {
        ensureNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(ACTION_TOGGLE_PLAY)
            addAction(ACTION_REWIND)
            addAction(ACTION_FORWARD)
            addAction(ACTION_NEXT)
            addAction(ACTION_PREVIOUS)
            addAction(ACTION_STOP)
        }
        ContextCompat.registerReceiver(context, actionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun isOwner(): Boolean = !released && active && activeOwnerId.get() == ownerId

    private fun acceptCommand(debounce: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        val accepted = PlaybackMediaSessionPolicy.shouldAcceptCommand(
            isOwner = isOwner(),
            isCasting = callbacks.isCasting(),
            nowMs = now,
            lastActionAtMs = lastActionAtMs,
            debounce = debounce,
            isLocked = callbacks.isLocked(),
        )
        if (accepted && debounce) lastActionAtMs = now
        return accepted
    }

    private fun sessionCallback() = object : MediaSessionCompat.Callback() {
        override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
            val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (event != null && (event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || event.keyCode == KeyEvent.KEYCODE_HEADSETHOOK)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && acceptCommand(debounce = true)) {
                    callbacks.onTogglePlay()
                }
                return true
            }
            return super.onMediaButtonEvent(mediaButtonEvent)
        }

        override fun onPlay() {
            if (acceptCommand(debounce = true)) callbacks.onPlay()
        }

        override fun onPause() {
            if (acceptCommand(debounce = true)) callbacks.onPause()
        }

        override fun onStop() {
            if (acceptCommand(debounce = true)) callbacks.onStop()
        }

        override fun onSeekTo(pos: Long) {
            if (acceptCommand(debounce = false)) callbacks.onSeekTo(pos.coerceAtLeast(0L))
        }

        override fun onFastForward() {
            if (acceptCommand(debounce = true)) callbacks.onSkipBy(PlaybackMediaSessionPolicy.SKIP_STEP_MS)
        }

        override fun onRewind() {
            if (acceptCommand(debounce = true)) callbacks.onSkipBy(-PlaybackMediaSessionPolicy.SKIP_STEP_MS)
        }

        override fun onSkipToNext() {
            if (acceptCommand(debounce = true) && lastSnapshot?.hasNext == true) callbacks.onSkipToNext()
        }

        override fun onSkipToPrevious() {
            if (acceptCommand(debounce = true) && lastSnapshot?.hasPrevious == true) callbacks.onSkipToPrevious()
        }

        override fun onCustomAction(action: String?, extras: Bundle?) {
            when (action) {
                CUSTOM_ACTION_REWIND_10 -> if (acceptCommand(debounce = true)) callbacks.onSkipBy(-PlaybackMediaSessionPolicy.SKIP_STEP_MS)
                CUSTOM_ACTION_FORWARD_10 -> if (acceptCommand(debounce = true)) callbacks.onSkipBy(PlaybackMediaSessionPolicy.SKIP_STEP_MS)
            }
        }
    }

    /**
     * Publishes updated metadata and playback state when changed or drifted.
     * Mirrors PC `updateMediaControls` in `src/lib/media-session.ts`.
     */
    fun update(snapshot: PlaybackMediaSessionPolicy.StateSnapshot) {
        if (released) return
        if (active && !isOwner()) return
        if (callbacks.isCasting()) {
            withdraw()
            return
        }
        val wasActive = active
        if (!active) {
            active = true
            activeOwnerId.set(ownerId)
            mediaSession.isActive = true
        }
        val now = SystemClock.elapsedRealtime()
        val decision = PlaybackMediaSessionPolicy.decidePublish(
            snapshot = snapshot,
            nowMs = now,
            lastMetadataKey = if (wasActive) lastMetadataKey else null,
            lastPlaybackKey = if (wasActive) lastPlaybackKey else null,
            lastPositionMs = if (wasActive) lastPositionMs else null,
            lastPositionAtMs = lastPositionAtMs,
            lastPlaying = lastPlaying,
        )
        lastSnapshot = snapshot
        if (!decision.any) return

        if (decision.updateMetadata) {
            lastMetadataKey = snapshot.metadataKey()
            publishMetadata(snapshot)
            maybeLoadArtwork(snapshot.artUrl)
        }
        if (decision.updatePlaybackState) {
            lastPlaybackKey = snapshot.playbackKey()
            lastPlaying = snapshot.playing
            lastPositionMs = snapshot.positionMs.coerceAtLeast(0L)
            lastPositionAtMs = now
            publishStateSoon(now)
        }
        if (decision.updateNotification) {
            postNotificationSoon()
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var stateAtMs = 0L
    private val stateLatest = Runnable {
        if (released || !active) return@Runnable
        stateAtMs = SystemClock.elapsedRealtime()
        lastSnapshot?.let(::publishPlaybackState)
    }

    /** Same for the session's playback state, which the system's media panel also redraws on. */
    private fun publishStateSoon(now: Long) {
        main.removeCallbacks(stateLatest)
        val wait = stateAtMs + STATE_GAP_MS - now
        if (wait <= 0L) stateLatest.run() else main.postDelayed(stateLatest, wait)
    }
    private var notifiedAtMs = 0L
    private val notifyLatest = Runnable {
        if (released || !active) return@Runnable
        notifiedAtMs = SystemClock.elapsedRealtime()
        lastSnapshot?.let(::publishNotification)
    }

    /**
     * At most one notification post per [NOTIFY_GAP_MS], carrying the latest state. Each post makes
     * the system rebuild its media panel and copy the artwork (on HyperOS, three services do), so
     * tapping play/pause quickly made the whole device stutter.
     */
    private fun postNotificationSoon() {
        main.removeCallbacks(notifyLatest)
        val wait = notifiedAtMs + NOTIFY_GAP_MS - SystemClock.elapsedRealtime()
        if (wait <= 0L) notifyLatest.run() else main.postDelayed(notifyLatest, wait)
    }

    /** Mirrors PC `notifyMediaSeeked` in `src/lib/media-session.ts`. */
    fun notifySeeked(positionMs: Long) {
        if (!isOwner()) return
        val current = lastSnapshot ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        val updated = current.copy(positionMs = clamped)
        lastSnapshot = updated
        lastPositionMs = clamped
        lastPositionAtMs = SystemClock.elapsedRealtime()
        publishPlaybackState(updated)
    }

    /**
     * Withdraws the active session without releasing it (for example while Chromecast owns
     * playback). Mirrors PC `withdrawSession` in `src/lib/media-session.ts`.
     */
    fun withdraw() {
        if (!active && lastMetadataKey == null) return
        active = false
        val ownedNotification = activeOwnerId.compareAndSet(ownerId, 0L)
        artJob?.cancel()
        artJob = null
        // A cancelled request must be loadable again after a Cast handoff.
        if (artBitmap == null) artUrlLoaded = null
        lastActionAtMs = 0L
        lastMetadataKey = null
        lastPlaybackKey = null
        lastPositionMs = null
        lastPositionAtMs = 0L
        lastPlaying = false
        mediaSession.isActive = false
        main.removeCallbacks(notifyLatest)
        main.removeCallbacks(stateLatest)
        if (ownedNotification) cancelNotification()
    }

    /** Releases the session and unregisters receivers when [PlayerActivity] closes. */
    fun release() {
        if (released) return
        withdraw()
        released = true
        artBitmap = null
        artUrlLoaded = null
        lastSnapshot = null
        runCatching { context.unregisterReceiver(actionReceiver) }
        mediaSession.setCallback(null)
        mediaSession.release()
    }

    private fun publishMetadata(snapshot: PlaybackMediaSessionPolicy.StateSnapshot) {
        val title = snapshot.title.ifBlank { context.getString(R.string.app_name) }
        val subtitle = snapshot.subtitle?.takeIf { it.isNotBlank() }
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (snapshot.durationMs > 0L) snapshot.durationMs else -1L)
        if (subtitle != null) {
            builder.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
            builder.putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
        }
        snapshot.artUrl?.takeIf { it.isNotBlank() }?.let { url ->
            builder.putString(MediaMetadataCompat.METADATA_KEY_ART_URI, url)
            builder.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, url)
        }
        if (artUrlLoaded == snapshot.artUrl && artBitmap != null) {
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artBitmap)
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, artBitmap)
        }
        mediaSession.setMetadata(builder.build())
    }

    private fun publishPlaybackState(snapshot: PlaybackMediaSessionPolicy.StateSnapshot) {
        val playbackState = when {
            snapshot.buffering && !snapshot.ended -> PlaybackStateCompat.STATE_BUFFERING
            snapshot.playing -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        var actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_REWIND or
            PlaybackStateCompat.ACTION_FAST_FORWARD
        if (snapshot.durationMs > 0L) actions = actions or PlaybackStateCompat.ACTION_SEEK_TO
        if (snapshot.hasNext) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
        if (snapshot.hasPrevious) actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS

        val speed = if (snapshot.playing && !snapshot.buffering) snapshot.speed.coerceAtLeast(0.25f) else 0f
        val builder = PlaybackStateCompat.Builder()
            .setState(playbackState, snapshot.positionMs.coerceAtLeast(0L), speed, SystemClock.elapsedRealtime())
            .setBufferedPosition(snapshot.bufferedMs.coerceAtLeast(0L))
            .setActions(actions)
            .addCustomAction(
                PlaybackStateCompat.CustomAction.Builder(
                    CUSTOM_ACTION_REWIND_10,
                    app.harbor.android.i18n.I18n.tr("Back 10s"),
                    android.R.drawable.ic_media_rew,
                ).build(),
            )
            .addCustomAction(
                PlaybackStateCompat.CustomAction.Builder(
                    CUSTOM_ACTION_FORWARD_10,
                    app.harbor.android.i18n.I18n.tr("Forward 10s"),
                    android.R.drawable.ic_media_ff,
                ).build(),
            )
        mediaSession.setPlaybackState(builder.build())
    }

    private fun maybeLoadArtwork(artUrl: String?) {
        val url = artUrl?.takeIf { it.isNotBlank() }
        if (url == artUrlLoaded) return
        artJob?.cancel()
        artBitmap = null
        artUrlLoaded = url
        if (url == null) return
        artJob = scope.launch {
            val loaded = runCatching {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(512)
                    .allowHardware(false)
                    .build()
                (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
            }.getOrNull() ?: return@launch
            if (!isOwner() || artUrlLoaded != url) return@launch
            artBitmap = loaded
            lastSnapshot?.let { current ->
                publishMetadata(current)
                postNotificationSoon()
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (isTv) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            app.harbor.android.i18n.I18n.tr("Playback controls"),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = app.harbor.android.i18n.I18n.tr("Media controls while playing video")
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    private fun publishNotification(snapshot: PlaybackMediaSessionPolicy.StateSnapshot) {
        if (isTv || !isOwner()) return
        val manager = NotificationManagerCompat.from(context)
        // MediaStyle notifications with a session token are exempt from POST_NOTIFICATIONS.
        // Let Android apply channel settings rather than suppressing exempt controls here.
        val title = snapshot.title.ifBlank { context.getString(R.string.app_name) }
        val subtitle = snapshot.subtitle?.takeIf { it.isNotBlank() }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.harbor_mark)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPendingIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(snapshot.playing)
            .setShowWhen(false)

        if (artUrlLoaded == snapshot.artUrl && artBitmap != null) {
            builder.setLargeIcon(artBitmap)
        }

        val compactIndices = mutableListOf<Int>()
        var index = 0
        if (snapshot.hasPrevious) {
            builder.addAction(android.R.drawable.ic_media_previous, app.harbor.android.i18n.I18n.tr("Previous"), actionPendingIntent(ACTION_PREVIOUS, 1))
            index++
        }
        builder.addAction(android.R.drawable.ic_media_rew, app.harbor.android.i18n.I18n.tr("Back 10s"), actionPendingIntent(ACTION_REWIND, 2))
        compactIndices += index++
        builder.addAction(
            if (snapshot.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            app.harbor.android.i18n.I18n.tr(if (snapshot.playing) "Pause" else "Play"),
            actionPendingIntent(ACTION_TOGGLE_PLAY, 3),
        )
        compactIndices += index++
        builder.addAction(android.R.drawable.ic_media_ff, app.harbor.android.i18n.I18n.tr("Forward 10s"), actionPendingIntent(ACTION_FORWARD, 4))
        compactIndices += index++
        if (snapshot.hasNext) {
            builder.addAction(android.R.drawable.ic_media_next, app.harbor.android.i18n.I18n.tr("Next"), actionPendingIntent(ACTION_NEXT, 5))
        }

        builder.setStyle(
            MediaStyle()
                .setMediaSession(mediaSession.sessionToken)
                .setShowActionsInCompactView(*compactIndices.toIntArray()),
        )

        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    private fun cancelNotification() {
        if (isTv) return
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    private fun contentPendingIntent(): PendingIntent {
        val intent = Intent(context, player)
            .setAction(ACTION_SHOW_PLAYER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(context.packageName)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_SHOW_PLAYER = "app.harbor.android.player.action.SHOW_PLAYER"
        private const val SESSION_TAG = "HarborPlaybackSession"
        private const val CHANNEL_ID = "harbor_playback_controls"
        private const val NOTIFICATION_ID = 0x48415250 // "HARP"
        private const val NOTIFY_GAP_MS = 700L
        private const val STATE_GAP_MS = 300L
        private const val CUSTOM_ACTION_REWIND_10 = "app.harbor.android.player.action.REWIND_10"
        private const val CUSTOM_ACTION_FORWARD_10 = "app.harbor.android.player.action.FORWARD_10"
        private const val ACTION_TOGGLE_PLAY = "app.harbor.android.player.action.TOGGLE_PLAY"
        private const val ACTION_REWIND = "app.harbor.android.player.action.REWIND"
        private const val ACTION_FORWARD = "app.harbor.android.player.action.FORWARD"
        private const val ACTION_NEXT = "app.harbor.android.player.action.NEXT"
        private const val ACTION_PREVIOUS = "app.harbor.android.player.action.PREVIOUS"
        private const val ACTION_STOP = "app.harbor.android.player.action.STOP"

        private val nextOwnerId = AtomicLong(0L)
        private val activeOwnerId = AtomicLong(0L)
    }
}
