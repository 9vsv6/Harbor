package app.harbor.android.player

import app.harbor.android.data.Stream
import java.util.concurrent.ConcurrentHashMap

/**
 * What to do when a source fails or doesn't start, as PC does (use-auto-retry.ts, use-next-source.ts): one that
 * autoplay picked gives way to the next without a word, one you picked yourself says what went wrong and waits for you.
 */
internal object SourceRetry {
    /** PC's MAX_AUTORETRY_ATTEMPTS. */
    const val MAX_ATTEMPTS = 5
    /** PC's STUCK_AUTORETRY_MS, NEVER_STARTED_CEILING_MS and ENGINE_HARD_CEILING_MS. */
    const val STUCK_MS = 18_000L
    const val NEVER_STARTED_MS = 45_000L
    const val P2P_CEILING_MS = 75_000L
    /** Past this the source did play: a failure is a stream that broke off, never a reason to change source. */
    const val PLAYED_MS = 5_000L
    val STALL_WAITS = listOf(10, 20, 30, 45, 60)

    enum class Step { Wait, Next, Tell }

    /** For a source that has been opening for [waitedMs] and hasn't started. [moving]: a torrent that is downloading. */
    fun step(waitedMs: Long, autoPicked: Boolean, attempt: Int, skipStalled: Boolean, stallSec: Int, p2p: Boolean, moving: Boolean): Step = when {
        // The last one stays: the usual limits below go on with it and then say that nothing started.
        autoPicked && skipStalled && attempt < MAX_ATTEMPTS && waitedMs >= stallSec.coerceIn(5, 120) * 1_000L -> Step.Next
        p2p -> if (autoPicked && !moving && waitedMs >= P2P_CEILING_MS) Step.Next else Step.Wait
        autoPicked && waitedMs >= STUCK_MS -> Step.Next
        waitedMs >= NEVER_STARTED_MS -> Step.Tell
        else -> Step.Wait
    }

    class Message(val title: String, val detail: String)

    /** PC's source-error-card.tsx. [status]: the provider's own answer, 0 without one. [opened]: it answered, but there was nothing to play in it. */
    fun describe(status: Int, brokeOff: Boolean = false, exhausted: Boolean = false, opened: Boolean = false): Message = when {
        brokeOff && !gone(status) -> Message("The stream broke off", "It stopped before the end. Your place is kept, so you can go on from there.")
        exhausted -> Message("Harbor couldn't start any source", "Every source Harbor tried failed to start. Pick a different one, or try again in a moment.")
        status == 0 && !opened -> Message("This source didn't respond", "The provider's server could not be reached. It may be offline, or you have no connection.")
        gone(status) -> Message("This link no longer works", "The provider no longer has this file. Pick another source.")
        status >= 500 -> Message("This source is down", "The provider's server returned an error. Nothing on Harbor's side can fix this. Pick another source.")
        status >= 400 -> Message("This source rejected the stream", "The provider refused the request. The link is likely expired, region locked, or out of quota.")
        else -> Message("Harbor couldn't play this source", "The source responded but the stream would not open. Try a different one.")
    }

    fun gone(status: Int) = status == 404 || status == 410
}

/** Sources that failed (PC's dead-streams.ts): autoplay keeps away from them for a while. A pick of your own doesn't. */
internal object DeadSources {
    private const val REFUSED_MS = 4 * 60 * 60 * 1_000L
    /** For a failure that can pass by itself: a network that broke off, a provider that is too busy. */
    private const val PASSING_MS = 10 * 60 * 1_000L
    private val until = ConcurrentHashMap<String, Long>()

    private fun key(stream: Stream): String? =
        stream.infoHash?.takeIf { it.isNotBlank() }?.let { "h:${it.lowercase()}:${stream.fileIdx ?: ""}" }
            ?: stream.url?.takeIf { it.isNotBlank() }?.let { "u:$it" }

    /** Refused for good: a clear no from the provider. Asked too often or too slowly is none. */
    fun mark(stream: Stream, status: Int = 0, stub: Boolean = false, now: Long = System.currentTimeMillis()) {
        val id = key(stream) ?: return
        until.values.removeAll { it <= now }
        until[id] = now + if (stub || status in 400..499 && status != 408 && status != 429) REFUSED_MS else PASSING_MS
    }

    fun has(stream: Stream, now: Long = System.currentTimeMillis()): Boolean = key(stream)?.let { (until[it] ?: 0L) > now } == true

    fun clear() = until.clear()
}
