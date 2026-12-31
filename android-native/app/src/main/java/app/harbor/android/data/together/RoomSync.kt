package app.harbor.android.data.together

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What syncing needs of a player, whichever engine plays. Positions in seconds. */
interface RoomPlayer {
    val position: Double
    /** 0 while unknown. */
    val duration: Double
    /** Play is on: it plays, or will as soon as it has loaded enough. */
    val wantsPlay: Boolean
    val buffering: Boolean
    /** Seconds loaded past the current position. */
    val bufferedAhead: Double
    val ended: Boolean
    /** The speed the viewer (as host) picked. */
    val speed: Double
    /** The picture is there and playback could begin. */
    val loaded: Boolean
    fun play()
    fun pause()
    fun seek(position: Double)
    /** Plays at [rate] without touching the viewer's own speed setting. */
    /** Plays at [rate], times a small [nudge] while this device catches up or waits. */
    fun setRate(rate: Double, nudge: Double = 1.0)
}

/** What plays here, in the room's terms. */
data class RoomMedia(
    val id: String,
    val title: String,
    val episode: EpisodeRef? = null,
    val posterUrl: String? = null,
    val source: SourceDescriptor? = null,
) {
    val key: String get() = mediaKey(id, episode?.season, episode?.episode)
}

/** When the host waits for someone who dropped (PC's "When someone drops"). */
enum class DropPolicy(val wire: String) {
    KeepPlaying("keep-playing"), Automatic("auto"), AlwaysWait("always");
    companion object { fun of(raw: String?) = entries.firstOrNull { it.wire == raw } ?: Automatic }
}

data class RoomOptions(
    val guestsPick: Boolean = false,
    val autoStart: Boolean = false,
    val hostOnly: Boolean = false,
    val dropPolicy: DropPolicy = DropPolicy.Automatic,
)

/** What the player says about the room while it matters. */
sealed interface RoomNotice {
    /** Everyone starts at [at] (this device's clock). */
    data class Starting(val at: Long) : RoomNotice
    data class WaitingFor(val names: List<String>, val reconnecting: Boolean) : RoomNotice
    data class HostLoading(val name: String) : RoomNotice
    data class HostAway(val name: String, val holding: Boolean) : RoomNotice
    /** This device paused by itself (a call, headphones out); Play catches up. */
    data object PausedHere : RoomNotice
}

/** "Sam skipped to 12:30", shown for a moment. */
data class RoomActivity(val name: String, val action: PlaybackAction, val position: Double, val at: Long)

/**
 * Keeps one player in step with its room, as Harbor PC's use-room-host-sync.ts and use-room-sync.ts:
 * the host's player is the timeline, and everyone else follows it. [tick] is called several times a
 * second on the app's main thread and says when it next wants to be called.
 */
class RoomSync(
    private val client: RoomClient,
    private val player: RoomPlayer,
    media: RoomMedia,
    private val options: () -> RoomOptions,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Always the same title; only what's known of its file grows (or changes with the source). */
    var media: RoomMedia = media
        set(value) { if (value.key == field.key) field = value }
    private val _notice = MutableStateFlow<RoomNotice?>(null)
    val notice: StateFlow<RoomNotice?> = _notice.asStateFlow()
    private val _activity = MutableStateFlow<RoomActivity?>(null)
    val activity: StateFlow<RoomActivity?> = _activity.asStateFlow()
    /** A guest who chose to watch on their own for this title. */
    private val _alone = MutableStateFlow(false)
    val alone: StateFlow<Boolean> = _alone.asStateFlow()

    private val snap get() = client.snapshot.value
    private val me get() = client.clientId
    private val hosting get() = client.isHost

    /** This player belongs to the room: it hosts, or plays what the host plays. */
    val active: Boolean
        get() = snap.inRoom && !_alone.value && (hosting || snap.state?.mediaKey == media.key)

    /** Everyone still waits for the host to start. */
    val inLobby: Boolean get() = active && !snap.started

    // ---- Both sides ----
    private var readySent = false
    private var wasHost = false

    fun tick(): Long {
        if (!active) {
            _notice.value = null
            if (rateSet) { rateSet = false; player.setRate(player.speed) }
            return IDLE_MS
        }
        if (hosting != wasHost) { wasHost = hosting; roleChanged() }
        if (player.loaded != readySent && snap.joined) { readySent = player.loaded; client.ready(readySent) }
        if (hosting) hostTick() else guestTick()
        return scheduled?.let { max(1, min(TICK_MS, it - now())) } ?: TICK_MS
    }

    private fun roleChanged() {
        anchor = null
        scheduled = null
        guestHold = false
        followed = false
        lastPublished = null
        if (hosting && rateSet) { rateSet = false; player.setRate(player.speed) }
    }

    /** The relay forgets who is ready when the connection is new. */
    fun reconnected() { readySent = false; lastPublishedAt = 0; statusSent = null }

    fun close() {
        if (rateSet) player.setRate(player.speed)
        rateSet = false
        if (snap.inRoom) client.ready(false)
    }

    /** Play at this moment (this device's clock), so everyone begins together. */
    private var scheduled: Long? = null
    private var rateSet = false

    /**
     * The viewer pressed Play, Pause or moved the video. True when the room takes care of it (a guest's
     * press goes to the host, whose player answers for everyone); false lets the player act as usual.
     */
    fun userPressed(action: PlaybackAction, position: Double = player.position): Boolean {
        if (!active) return false
        if (hosting) return hostPressed(action)
        if (inLobby) return true
        if (guestHold && action == PlaybackAction.Play) { guestHold = false; follow(force = true); return true }
        // On their own until the room is back: then the host's timeline takes over again.
        if (!snap.joined || snap.hostAway) return false
        if (snap.state?.hostOnly == true) {
            _activity.value = RoomActivity(hostName(), PlaybackAction.Play, HOST_ONLY, now())
            return true
        }
        if (action == PlaybackAction.Seek) seekSoon(position) else {
            flushSeek()
            client.command(RoomCommand(action, position, at = now()))
        }
        return true
    }

    private fun hostName() = snap.name(snap.hostId) ?: "Host"

    // ---- The host ----
    private var lastPublished: TimelineAnchor? = null
    private var lastPublishedAt = 0L
    private var settleFrom: TimelineAnchor? = null
    private var settleAt = 0L
    private var lastCause: PlaybackCause? = null
    private var causeId = now()
    private var commandedBy: Pair<String, Long>? = null
    private val lastSeq = HashMap<String, Long>()
    private var pendingSeek: Triple<String, Double, Long>? = null

    /** How long the room has already waited for each guest on this title. */
    private val spent = HashMap<String, Long>()
    private val skipped = HashSet<String>()
    private var waitPaused = false
    private var waitPausedAt = 0L
    private var waitTickAt = 0L
    private var allReadySince = 0L

    private fun hostTick() {
        val t = now()
        if (!snap.started) return lobbyTick(t)
        scheduled?.let {
            if (t < it) return
            scheduled = null
            _notice.value = null
            player.play()
            // The room already has this timeline (it starts at playAt); the next change is a new one.
            lastPublishedAt = t
        }
        pendingSeek?.let { (by, position, at) ->
            if (t - at >= SEEK_DEBOUNCE_MS) { pendingSeek = null; commandedBy = by to t; player.seek(inVideo(position)) }
        }
        waitForGuests(t)
        publish(t)
    }

    private fun inVideo(position: Double) = if (player.duration > 1) position.coerceIn(0.0, player.duration - 1) else max(0.0, position)

    private fun lobbyTick(t: Long) {
        if (player.wantsPlay) player.pause()
        if (!player.loaded) return
        // Guests load at the host's place, and those who join late learn what's on.
        val anchor = TimelineAnchor(player.position, t, player.speed, false)
        if (Timeline.change(lastPublished, anchor, t) != Timeline.Change.None || t - lastPublishedAt > LOBBY_REPEAT_MS) send(anchor, t, lastPublished?.let { lastCause })
        val others = snap.participants.filter { it.id != me }
        if (options().autoStart && others.isNotEmpty() && snap.participants.all { it.ready }) {
            if (allReadySince == 0L) allReadySince = t
            _notice.value = RoomNotice.Starting(allReadySince + AUTO_START_MS)
            if (t - allReadySince >= AUTO_START_MS) startWatching()
        } else {
            allReadySince = 0
            _notice.value = null
        }
    }

    /** "Start watching": the room gets the moment to begin first, then the word that it began. */
    fun startWatching() {
        if (!hosting || snap.started) return
        allReadySince = 0
        playTogether(START_COUNTDOWN_MS, PlaybackAction.Play)
        client.start()
    }

    private fun playTogether(delay: Long, action: PlaybackAction?) {
        val t = now()
        val at = t + delay
        scheduled = at
        _notice.value = RoomNotice.Starting(at)
        action?.let { lastCause = PlaybackCause(me, it, ++causeId) }
        client.publish(state(TimelineAnchor(player.position, t, player.speed, true), t, lastCause).copy(playAt = at))
        lastPublished = TimelineAnchor(player.position, at, player.speed, true)
        lastPublishedAt = t
    }

    private fun publish(t: Long) {
        if (scheduled != null || player.duration <= 0) return
        val playing = player.wantsPlay && !player.ended
        val anchor = TimelineAnchor(player.position, t, player.speed, playing && !player.buffering, playing && player.buffering)
        when (Timeline.change(lastPublished, anchor, t)) {
            Timeline.Change.State -> {
                settleFrom = null
                val last = lastPublished
                // Loading pauses nobody on purpose: only play and pause have a person behind them.
                val pressed = last != null && (last.playing || last.buffering) != playing && !waitPaused
                send(anchor, t, if (pressed) cause(if (playing) PlaybackAction.Play else PlaybackAction.Pause, t) else lastCause)
            }
            Timeline.Change.Position -> {
                // Dragging along the bar passes many places: the room hears the last one.
                val from = settleFrom
                if (from == null || abs(anchor.positionSeconds - Timeline.expected(from, t)) > Timeline.ANCHOR_JUMP_S) { settleFrom = anchor; settleAt = t }
                else if (t - settleAt >= SETTLE_MS) { settleFrom = null; send(anchor, t, cause(PlaybackAction.Seek, t)) }
            }
            Timeline.Change.None -> { settleFrom = null; if (t - lastPublishedAt >= HEARTBEAT_MS) send(anchor, t, lastCause) }
        }
    }

    private fun cause(action: PlaybackAction, t: Long): PlaybackCause {
        val by = commandedBy?.takeIf { t - it.second < CAUSE_MS }?.first
        if (by != null) client.snapshot.value.name(by)?.let { _activity.value = RoomActivity(it, action, player.position, t) }
        commandedBy = null
        return PlaybackCause(by ?: me, action, ++causeId)
    }

    private fun send(anchor: TimelineAnchor, t: Long, cause: PlaybackCause?) {
        lastCause = cause
        lastPublished = anchor
        lastPublishedAt = t
        client.publish(state(anchor, t, cause))
    }

    private fun state(anchor: TimelineAnchor, t: Long, cause: PlaybackCause?): SyncState {
        val o = options()
        return SyncState(
            mediaId = media.id, mediaTitle = media.title, episode = media.episode, posterUrl = media.posterUrl,
            positionSeconds = max(0.0, anchor.positionSeconds), playing = anchor.playing || anchor.buffering, speed = anchor.rate,
            source = media.source?.copy(durationSec = player.duration.takeIf { it > 0 }), guestPick = o.guestsPick, buffering = anchor.buffering,
            sampledAt = t, waitOnDrop = waitsForDropped(), hostOnly = o.hostOnly, cause = cause, updatedAt = t, updatedBy = me,
        )
    }

    private fun waitsForDropped() = when (options().dropPolicy) {
        DropPolicy.KeepPlaying -> false
        DropPolicy.AlwaysWait -> true
        DropPolicy.Automatic -> snap.participants.size <= SMALL_ROOM
    }

    private fun waitForGuests(t: Long) {
        if ((snap.relayVersion ?: 0) < Relay.SYNC_STATUS_VERSION) return
        val elapsed = if (waitTickAt == 0L) 0 else min(1000, t - waitTickAt)
        waitTickAt = t
        val holding = snap.participants.filter { p ->
            p.id != me && p.id !in skipped && if (p.away) waitsForDropped() && (spent["away " + p.id] ?: 0) < AWAY_BUDGET_MS
            else snap.loading[p.id] == true && (spent[p.id] ?: 0) < LOADING_BUDGET_MS
        }
        if (holding.isEmpty()) {
            if (!waitPaused) return
            waitPaused = false
            _notice.value = null
            return playTogether(RESUME_COUNTDOWN_MS, null)
        }
        if (!waitPaused) {
            // A room that is paused already waits for nobody.
            if (!player.wantsPlay || player.ended) return
            waitPaused = true
            waitPausedAt = t
            player.pause()
        } else holding.forEach { p -> spent.merge(if (p.away) "away " + p.id else p.id, elapsed, Long::plus) }
        _notice.value = RoomNotice.WaitingFor(holding.map { it.name }, holding.all { it.away })
    }

    /** "Keep watching": play on without whoever the room waits for, for the rest of this title. */
    fun keepWatching() {
        if (hosting) {
            if (!waitPaused) return
            snap.participants.filter { it.id != me && (it.away || snap.loading[it.id] == true) }.forEach { skipped += it.id }
            waitPaused = false
            _notice.value = null
            playTogether(RESUME_COUNTDOWN_MS, PlaybackAction.Play)
        } else if (snap.hostAway) {
            client.claimHost(false)
            _notice.value = null
            player.play()
        }
    }

    private fun hostPressed(action: PlaybackAction): Boolean = when {
        inLobby -> when (action) {
            PlaybackAction.Play -> { startWatching(); true }
            PlaybackAction.Pause -> true
            PlaybackAction.Seek -> false
        }
        action == PlaybackAction.Play && waitPaused -> { if (now() - waitPausedAt > WAIT_GRACE_MS) keepWatching(); true }
        action == PlaybackAction.Pause && waitPaused -> { waitPaused = false; _notice.value = null; true }
        action == PlaybackAction.Pause && scheduled != null -> { scheduled = null; _notice.value = null; lastPublishedAt = 0; true }
        action == PlaybackAction.Play && scheduled != null -> true
        else -> { commandedBy = null; pendingSeek = null; false }
    }

    /** A guest asks for something. */
    fun command(from: String, command: RoomCommand) {
        if (!active || !hosting || !snap.started || options().hostOnly) return
        val t = now()
        when (command.action) {
            PlaybackAction.Seek -> {
                val seq = command.seq ?: command.at ?: t
                if (seq <= (lastSeq[from] ?: Long.MIN_VALUE)) return
                lastSeq[from] = seq
                pendingSeek = Triple(from, command.positionSeconds ?: return, t)
            }
            else -> {
                pendingSeek?.let { (by, position) -> pendingSeek = null; commandedBy = by to t; player.seek(inVideo(position)) }
                val play = command.action == PlaybackAction.Play
                if (waitPaused) { if (!play) { waitPaused = false; _notice.value = null }; return }
                if (scheduled != null) { if (play) return; scheduled = null; _notice.value = null; lastPublishedAt = 0 }
                commandedBy = from to t
                if (play) player.play() else player.pause()
            }
        }
    }

    // ---- A guest ----
    private var anchor: TimelineAnchor? = null
    private var appliedAt = 0L
    private var followed = false
    private var lastCauseId = 0L
    private var previous: SyncState? = null
    private var factor = 1.0
    private var lastSeekAt = 0L
    private var guestHold = false
    private var sawPlaying = false
    private var pausedTicks = 0
    private var loadingSince = 0L
    private var steadySince = 0L
    private var statusSent: Pair<Boolean, Double>? = null
    private var lobbySeeked = false

    /** The host's timeline arrived. */
    fun received(state: SyncState) {
        if (!active || hosting || state.updatedBy == me) return
        noteCause(state)
        if (snap.started && state.updatedAt >= appliedAt) {
            appliedAt = state.updatedAt
            // Hosts from before they said so: a "playing" position that stands still is loading.
            val before = previous
            val stalled = state.buffering == null && state.playing && before?.playing == true &&
                state.updatedAt - before.updatedAt > Timeline.STALL_MIN_MS && abs(state.positionSeconds - before.positionSeconds) < Timeline.STALL_MAX_MOVE_S
            if (before == null || state.updatedAt - before.updatedAt > Timeline.STALL_MIN_MS || before.playing != state.playing) previous = state
            anchor = Timeline.anchor(state, stalled)
            follow()
        }
    }

    private fun noteCause(state: SyncState) {
        val cause = state.cause ?: return
        val first = lastCauseId == 0L
        if (cause.id == lastCauseId) return
        lastCauseId = cause.id
        if (!first && cause.by != me && now() - state.updatedAt < 5000) snap.name(cause.by)?.let { _activity.value = RoomActivity(it, cause.action, state.positionSeconds, now()) }
    }

    private fun setFactor(value: Double) {
        val rate = (anchor?.rate ?: 1.0)
        factor = value
        rateSet = true
        player.setRate(rate, value)
    }

    private fun jump(position: Double) { lastSeekAt = now(); player.seek(position) }

    /** Brings the player to the room's timeline: play or pause as the host, then close any gap. */
    private fun follow(force: Boolean = false) {
        val a = anchor ?: return
        if (guestHold || !player.loaded) return
        val t = now()
        val expected = Timeline.expected(a, t, player.duration)
        val gap = expected - player.position
        val first = !followed || force
        followed = true
        if (first || abs(lastRate - a.rate) > 0.01) { lastRate = a.rate; setFactor(1.0) }
        if (a.playing && a.startedAt > t + 50) {
            scheduled = a.startedAt
            _notice.value = RoomNotice.Starting(a.startedAt)
            sawPlaying = false
            if (player.wantsPlay) player.pause()
            if (abs(a.positionSeconds - player.position) > 0.1) jump(a.positionSeconds)
            return
        }
        if (scheduled != null) { scheduled = null; _notice.value = null }
        if (!a.playing) {
            if (factor != 1.0) setFactor(1.0)
            sawPlaying = false
            if (player.wantsPlay) player.pause()
            if (abs(gap) > 0.1 && (first || t - lastSeekAt > SEEK_REST_MS || abs(gap) > 1)) jump(expected)
            return
        }
        if (player.ended && gap >= -1) return
        if (!player.wantsPlay) {
            if (abs(gap) > 1 || first && abs(gap) > Timeline.NUDGE_START_S) jump(Timeline.seekTarget(a, t, player.duration))
            sawPlaying = false
            player.play()
        } else correct(gap, t)
    }

    private var lastRate = 1.0

    private fun correct(gap: Double, t: Long) {
        val a = anchor ?: return
        // Mid-seek or still loading, the position says nothing yet.
        if (player.buffering || t - lastSeekAt < SEEK_REST_MS) { if (factor != 1.0) setFactor(1.0); return }
        val nearEnd = player.duration > 0 && player.duration - player.position < 5
        if (abs(gap) in Timeline.SEEK_GAP_S..10.0 && player.bufferedAhead < 2 && !nearEnd) return
        when (val c = Timeline.correction(gap, factor != 1.0, canNudge = true)) {
            Timeline.Correction.None -> if (factor != 1.0) setFactor(1.0)
            // A new speed each tick is heard as a wobble: only changes that matter.
            is Timeline.Correction.Nudge -> if (abs(c.factor - factor) > 0.005) setFactor(c.factor)
            Timeline.Correction.Seek -> { if (factor != 1.0) setFactor(1.0); jump(Timeline.seekTarget(a, t, player.duration)) }
        }
    }

    private fun guestTick() {
        val t = now()
        if (!snap.started) return guestLobby()
        if (!followed) {
            if (!player.loaded) return
            val state = snap.state ?: return
            appliedAt = state.updatedAt
            anchor = Timeline.anchor(state)
            lastCauseId = lastCauseId.takeIf { it != 0L } ?: state.cause?.id ?: 0
            follow(force = true)
        }
        scheduled?.let {
            if (t < it) return
            scheduled = null
            _notice.value = null
            sawPlaying = false
            player.play()
        }
        seekTick(t)
        val state = snap.state
        val holdForHost = snap.hostAway && state?.waitOnDrop == true
        if (holdForHost && player.wantsPlay) { sawPlaying = false; player.pause() }
        noticeOwnPause()
        val a = anchor
        if (a != null && a.playing && !guestHold && !snap.hostAway && snap.joined && player.wantsPlay) correct(Timeline.expected(a, t, player.duration) - player.position, t)
        else if (factor != 1.0) setFactor(1.0)
        _notice.value = when {
            guestHold -> RoomNotice.PausedHere
            snap.hostAway -> RoomNotice.HostAway(hostName(), holdForHost)
            a?.buffering == true -> RoomNotice.HostLoading(hostName())
            else -> null
        }
        reportStatus(t)
    }

    /**
     * A call, headphones pulled out or the app put away pause this device, not the room. It then stays
     * paused until its viewer plays again, instead of the next timeline update starting it.
     */
    private fun noticeOwnPause() {
        if (player.wantsPlay) { sawPlaying = true; pausedTicks = 0; if (guestHold) { guestHold = false; follow(force = true) }; return }
        if (!sawPlaying || player.ended || !player.loaded || anchor?.playing != true) { pausedTicks = 0; return }
        if (++pausedTicks >= 2) { guestHold = true; sawPlaying = false }
    }

    private fun guestLobby() {
        followed = false
        anchor = null
        guestHold = false
        _notice.value = null
        if (player.wantsPlay) player.pause()
        val state = snap.state ?: return
        if (!player.loaded || player.duration <= 0) return
        if (abs(state.positionSeconds - player.position) > 1.5 && now() - lastSeekAt > SEEK_REST_MS) jump(state.positionSeconds)
    }

    private fun reportStatus(t: Long) {
        if (!snap.joined || (snap.relayVersion ?: 0) < Relay.SYNC_STATUS_VERSION || guestHold) return
        val nearEnd = player.duration > 0 && player.duration - player.position < 3
        val loading = player.wantsPlay && player.buffering
        if (loading && loadingSince == 0L) loadingSince = t
        val old = statusSent
        val ready = when {
            loading && t - loadingSince >= LOADING_REPORT_MS -> false
            // Loaded a little ahead before saying so, or the room starts and stops again.
            old?.first == false -> !player.buffering && (player.bufferedAhead >= 2 || nearEnd)
            else -> true
        }
        if (!loading) loadingSince = 0
        val a = anchor
        val steady = ready && a != null && a.playing && player.wantsPlay && !player.buffering && t - lastSeekAt > SEEK_REST_MS
        if (!steady) steadySince = 0 else if (steadySince == 0L) steadySince = t
        val offset = if (steady && t - steadySince >= 1500 && (snap.relayVersion ?: 0) >= Relay.SOCIAL_VERSION)
            Timeline.reportedOffset(player.position - Timeline.expected(a!!, t, player.duration)) else old?.second ?: 0.0
        val status = ready to offset
        // Unsaid means ready: the first word is only needed when it's something else.
        if (status == old || old == null && status == (true to 0.0)) return
        statusSent = status
        client.status(ready, offset)
    }

    /** "Play without sync": this title on their own, still in the room. */
    fun playAlone() {
        _alone.value = true
        _notice.value = null
        scheduled = null
        if (rateSet) { rateSet = false; player.setRate(player.speed) }
        player.play()
    }

    /** Back in step after watching alone. */
    fun syncAgain() { _alone.value = false; followed = false; anchor = null }

    // Seeks go out at most four times a second; the last always does.
    private var seq = 0L
    private var seekWaiting: Double? = null
    private var seekSentAt = 0L

    private fun seekSoon(position: Double) {
        seekWaiting = position
        seekTick(now())
    }

    private fun seekTick(t: Long) { if (seekWaiting != null && t - seekSentAt >= SEEK_EVERY_MS) flushSeek() }

    private fun flushSeek() {
        val position = seekWaiting ?: return
        seekWaiting = null
        val t = now()
        seekSentAt = t
        seq = max(seq + 1, t)
        client.command(RoomCommand(PlaybackAction.Seek, position, seq, t))
    }

    companion object {
        /** [RoomActivity.position] of a guest's press that only the host may do. */
        const val HOST_ONLY = -1.0
        const val TICK_MS = 250L
        const val IDLE_MS = 500L
        const val START_COUNTDOWN_MS = 1500L
        const val RESUME_COUNTDOWN_MS = 600L
        const val AUTO_START_MS = 5000L
        private const val HEARTBEAT_MS = 1000L
        private const val LOBBY_REPEAT_MS = 5000L
        private const val SETTLE_MS = 300L
        private const val SEEK_DEBOUNCE_MS = 120L
        private const val SEEK_EVERY_MS = 250L
        private const val SEEK_REST_MS = 1500L
        private const val CAUSE_MS = 3000L
        private const val WAIT_GRACE_MS = 1500L
        private const val LOADING_BUDGET_MS = 15_000L
        private const val AWAY_BUDGET_MS = 150_000L
        private const val LOADING_REPORT_MS = 1000L
        private const val SMALL_ROOM = 3
    }
}
