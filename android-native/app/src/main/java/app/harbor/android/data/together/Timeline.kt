package app.harbor.android.data.together

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The room's shared timeline: at [startedAt] (this device's clock) the video was at [positionSeconds],
 * moving at [rate] while [playing]. Every viewer works out the expected position from the same anchor
 * instead of chasing positions (PC src/lib/together/timeline.ts, whose numbers these are).
 */
data class TimelineAnchor(val positionSeconds: Double, val startedAt: Long, val rate: Double, val playing: Boolean, val buffering: Boolean = false)

object Timeline {
    const val MAX_AGE_S = 30.0
    const val NUDGE_START_S = 0.15
    const val NUDGE_STOP_S = 0.04
    const val NUDGE_MAX = 0.05
    const val SEEK_GAP_S = 3.0
    const val SEEK_GAP_NO_NUDGE_S = 0.5
    const val STALL_MIN_MS = 900
    const val STALL_MAX_MOVE_S = 0.25
    const val ANCHOR_JUMP_S = 0.5
    /** A seek takes a moment: aim this far ahead of a playing host. */
    const val LOOKAHEAD_S = 0.4

    fun safeRate(rate: Double?): Double = rate?.takeIf { it.isFinite() && it > 0 } ?: 1.0

    fun anchor(state: SyncState, stalled: Boolean = false) = TimelineAnchor(
        state.positionSeconds, max(state.sampledAt ?: state.updatedAt, state.playAt ?: 0), safeRate(state.speed),
        state.playing && state.buffering != true && !stalled, state.buffering == true,
    )

    fun expected(anchor: TimelineAnchor, now: Long, durationSec: Double = 0.0): Double {
        val age = min(MAX_AGE_S, max(0.0, (now - anchor.startedAt) / 1000.0))
        return inVideo(anchor.positionSeconds + if (anchor.playing) age * anchor.rate else 0.0, durationSec)
    }

    /** Where to seek so playback is on the timeline once the seek has taken effect. */
    fun seekTarget(anchor: TimelineAnchor, now: Long, durationSec: Double): Double =
        inVideo(expected(anchor, now) + if (anchor.playing) LOOKAHEAD_S * anchor.rate else 0.0, durationSec)

    private fun inVideo(position: Double, durationSec: Double) = if (durationSec > 0) min(position, max(0.0, durationSec - 0.25)) else position

    sealed interface Correction {
        data object None : Correction
        data object Seek : Correction
        data class Nudge(val factor: Double) : Correction
    }

    /** How a viewer closes [gapS] (positive: behind): a small one by playing slightly faster or slower, a large one by a jump. */
    fun correction(gapS: Double, nudging: Boolean, canNudge: Boolean): Correction {
        val gap = abs(gapS)
        if (!canNudge) return if (gap > SEEK_GAP_NO_NUDGE_S) Correction.Seek else Correction.None
        if (gap >= SEEK_GAP_S) return Correction.Seek
        if (gap < if (nudging) NUDGE_STOP_S else NUDGE_START_S) return Correction.None
        return Correction.Nudge(1 + (gapS * 0.5).coerceIn(-NUDGE_MAX, NUDGE_MAX))
    }

    enum class Change { None, State, Position }

    /** What the host has to announce: play, pause, loading and speed at once, a seek once it settles. */
    fun change(last: TimelineAnchor?, current: TimelineAnchor, now: Long): Change = when {
        last == null || last.playing != current.playing || last.buffering != current.buffering || abs(last.rate - current.rate) > 0.001 -> Change.State
        abs(current.positionSeconds - expected(last, now)) > ANCHOR_JUMP_S -> Change.Position
        else -> Change.None
    }

    /** What the room is told about a guest's distance from the host: nothing under a second, then half seconds. */
    fun reportedOffset(gapS: Double): Double = if (abs(gapS) < 1) 0.0 else Math.round(gapS * 2) / 2.0
}
