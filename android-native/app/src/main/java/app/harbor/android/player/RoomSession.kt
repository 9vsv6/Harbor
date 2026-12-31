package app.harbor.android.player

import android.content.Context
import android.content.Intent
import app.harbor.android.data.Meta
import app.harbor.android.data.together.IncomingInvite
import app.harbor.android.data.together.PlaybackAction
import app.harbor.android.data.together.RoomEvent
import app.harbor.android.data.together.RoomMedia
import app.harbor.android.data.together.RoomPlayer
import app.harbor.android.data.together.RoomSync
import app.harbor.android.data.together.Together
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The player's side of Watch Together: keeps [RoomSync] on what plays now, and passes the viewer's
 * presses to it. Outside a room it does nothing at all.
 */
internal class RoomSession(
    private val scope: CoroutineScope,
    private val state: PlayerState,
    private val engine: () -> Engine,
    /** The video on screen is the one asked for: no next episode or other source is on its way. */
    private val settled: () -> Boolean,
    private val media: () -> RoomMedia?,
    private val meta: () -> Meta?,
    private val seek: (Long) -> Unit,
) {
    private val _sync = MutableStateFlow<RoomSync?>(null)
    val sync: StateFlow<RoomSync?> = _sync.asStateFlow()
    /** The host closed the video: "{name} left the video". */
    val hostLeft = MutableStateFlow<String?>(null)

    /** The title and room the others were told about. */
    private var told: Pair<String, String?>? = null
    private var stopped = false
    /** The engine had this video ready once: a later rebuffer doesn't send everyone back to waiting. */
    private var wasLoaded: Triple<Engine, String, String>? = null

    private val player = object : RoomPlayer {
        override val position get() = engine().positionMs / 1000.0
        override val duration get() = engine().durationMs / 1000.0
        override val wantsPlay get() = engine().wantsPlay
        override val buffering get() = state.buffering
        override val bufferedAhead get() = (engine().bufferedMs - engine().positionMs).coerceAtLeast(0) / 1000.0
        override val ended get() = engine().ended
        override val speed get() = state.speed.toDouble()
        override val loaded: Boolean
            get() {
                val now = Triple(engine(), state.videoId, state.currentUrl)
                if (now == wasLoaded) return true
                if (engine().durationMs <= 0 || state.buffering) return false
                wasLoaded = now
                return true
            }
        override fun play() = engine().play()
        override fun pause() = engine().pause()
        override fun seek(position: Double) = seek((position * 1000).toLong().coerceAtLeast(0))
        override fun setRate(rate: Double, nudge: Double) = engine().setSpeed(rate.toFloat(), nudge.toFloat())
    }

    fun start() {
        scope.launch {
            Together.client.events.collect { event ->
                when (event) {
                    is RoomEvent.State -> _sync.value?.received(event.state)
                    is RoomEvent.Command -> _sync.value?.command(event.from, event.command)
                    is RoomEvent.HostLeaving -> if (_sync.value != null && !Together.client.isHost) hostLeft.value = event.name
                    else -> {}
                }
            }
        }
        scope.launch {
            Together.client.snapshot.map { it.joined }.distinctUntilChanged().collect { joined -> if (joined) _sync.value?.reconnected() }
        }
        scope.launch {
            while (!stopped) {
                if (!Together.inRoom) {
                    close()
                    hostLeft.value = null
                    Together.client.snapshot.first { it.inRoom }
                }
                delay(step())
            }
        }
    }

    private fun step(): Long {
        if (state.castingTo != null) {
            // A Chromecast answers too late to keep a room in step.
            if (_sync.value != null) { close(); Together.stopped() }
            return IDLE_MS
        }
        if (!settled()) return IDLE_MS
        val media = media() ?: return IDLE_MS
        val old = _sync.value
        val sync = if (old != null && old.media.key == media.key) old.also { it.media = media } else {
            old?.close()
            hostLeft.value = null
            RoomSync(Together.client, player, media, { Together.settings.value.options }).also { _sync.value = it }
        }
        val room = Together.client.snapshot.value
        if (room.joined && told != media.key to room.room) {
            told = media.key to room.room
            Together.started(media, meta())
        }
        return sync.tick()
    }

    private fun close() {
        _sync.value?.close()
        _sync.value = null
        told = null
    }

    /** The player is closing. */
    fun stop() {
        if (stopped) return
        stopped = true
        if (_sync.value == null) return
        close()
        Together.stopped()
    }

    /** Follows another device here: no skipping, speeds or next episodes of its own. */
    val following: Boolean get() = _sync.value?.active == true && !Together.client.isHost

    /** True when the room takes care of what was pressed. */
    fun pressed(action: PlaybackAction, positionMs: Long? = null): Boolean {
        val sync = _sync.value ?: return false
        return if (positionMs == null) sync.userPressed(action) else sync.userPressed(action, positionMs / 1000.0)
    }

    /** Play or Pause, whichever the button means now. */
    fun toggled(): Boolean = pressed(if (engine().isPlaying || engine().wantsPlay) PlaybackAction.Pause else PlaybackAction.Play)

    private companion object {
        const val IDLE_MS = 250L
    }
}

/**
 * Opens what the host opened. The next episode of the show on screen starts in this player ([play]
 * says whether it could); anything else opens from Harbor's own screens, as if it was tapped there.
 */
internal fun joinInvite(activity: android.app.Activity, incoming: IncomingInvite, play: (IncomingInvite) -> Boolean) {
    if (play(incoming)) return
    Together.opening.value = Together.accept() ?: return
    activity.startActivity(
        Intent(activity as Context, app.harbor.android.HarborActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
    )
    activity.finish()
}
