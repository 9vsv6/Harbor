package app.harbor.android.ui

import app.harbor.android.data.AppSettings
import app.harbor.android.data.Playback
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Stream
import app.harbor.android.data.StreamBatch
import app.harbor.android.data.StreamFit
import app.harbor.android.data.VideoPower
import app.harbor.android.player.DeadSources

/** The source suggested for this TV, and why: "1080p · Ready to play · Fits your TV". */
internal class SuggestedSource(val item: RankedStream, val why: List<String>) {
    val key = Playback.rowKey(item)
}

/** What [suggestedSource] knows of the TV, its screen and its connection. */
internal class TvPower(
    /** The tallest picture the screen shows; 0 while unknown. */
    val screenHeight: Int,
    val hdr: Boolean,
    val dolbyVision: Boolean,
    /** A box with little memory: 4K and HDR stutter on it whatever its decoder claims. */
    val weak: Boolean,
    /** What the connection was seen to carry, in bits a second; 0 until measured. */
    val networkBps: Long,
    /** Playback stalled at [networkBps], so that is the connection's limit and not only the most asked of it. */
    val networkLimited: Boolean,
    /** Whether a decoder chip takes a codec at a height; null when Android doesn't say. */
    val decodes: (VideoPower.Codec, Int) -> Boolean?,
) {
    companion object {
        fun here() = TvPower(
            StreamFit.screenHeight, StreamFit.screenHdr, StreamFit.screenDolbyVision, StreamFit.constrainedTv,
            StreamFit.networkBps, StreamFit.networkLimited, VideoPower::decodes,
        )
    }
}

/** Until a faster stretch was seen: what nearly every home connection carries. */
private const val USUAL_BPS = 25_000_000L

private fun TvPower.plays(stream: Stream): Boolean {
    val t = Ranking.traits(stream)
    if (weak && (t.resolution > 1080 || t.hdr || t.dolbyVision)) return false
    // The processor keeps up with these by itself.
    if (t.resolution in 1..720) return true
    if (t.tenBitH264) return false
    val codec = when {
        t.av1 -> VideoPower.Codec.Av1
        t.hevc || t.resolution > 1080 -> VideoPower.Codec.Hevc
        else -> VideoPower.Codec.Avc
    }
    return decodes(codec, t.resolution.takeIf { it > 0 } ?: 1080) != false
}

private fun TvPower.showsInFull(stream: Stream) = screenHeight !in 1..1100 || Ranking.traits(stream).resolution < 1440

private const val EPISODE_SECONDS = 2_700L

/** A source's bits a second; an episode without its running time counts as 45 minutes, a season pack as unknown. */
private fun bitrate(item: RankedStream): Long? = StreamFit.bitrate(item.stream, if (item.selection.series) "series" else "movie")
    ?: Ranking.traits(item.stream).sizeBytes?.takeIf { item.selection.series && !StreamBatch.fromBatch(item.stream) }?.let { it * 8 / EPISODE_SECONDS }

/** What may be asked of the connection, with some room left for its slow moments. */
private val TvPower.allowance: Long get() = when {
    networkLimited && networkBps > 0 -> networkBps * 9 / 10
    else -> maxOf(USUAL_BPS, networkBps * 9 / 10)
}

/**
 * The best source this TV plays smoothly: one its chip decodes, its screen shows in full and its connection carries,
 * and that starts at once if any does. Null when none suits it: a suggestion that stutters is worse than none.
 */
internal fun suggestedSource(
    shown: List<RankedStream>, power: TvPower, languages: List<String> = emptyList(),
    failed: (Stream) -> Boolean = { DeadSources.has(it) }, playable: (Stream) -> Boolean,
): SuggestedSource? {
    fun List<RankedStream>.prefer(test: (RankedStream) -> Boolean) = filter(test).ifEmpty { this }
    fun starts(stream: Stream) = availabilityLabel(stream, hasDebrid = true).let { it == "Instant" || it == "Cached" }
    val usable = shown.filter { playable(it.stream) && !failed(it.stream) && !Ranking.traits(it.stream).cam && power.plays(it.stream) }
    if (usable.isEmpty()) return null
    val ready = usable.prefer { starts(it.stream) }.prefer { power.showsInFull(it.stream) }
    val light = ready.filter { (bitrate(it) ?: 0) <= power.allowance }
    val pick = if (light.isEmpty()) ready.minBy { bitrate(it) ?: 0 } else light.maxBy { item ->
        val t = Ranking.traits(item.stream)
        var score = Ranking.score(item.stream, true, languages = languages)
        // Made for a screen this isn't: HDR is turned into plain colours, and Dolby Vision alone can come out green.
        if (t.hdr && !power.hdr) score -= 40
        if (t.dolbyVision && !power.dolbyVision) score -= if (t.hdr) 10 else 150
        // Among torrents, one that nobody shares doesn't start.
        if (!starts(item.stream) && item.stream.p2p) score += minOf(Ranking.seeders(item.stream) ?: 0, 100)
        score
    }
    val needs = bitrate(pick)
    val why = listOfNotNull(
        tierOf(pick.stream),
        if (starts(pick.stream)) "Ready to play" else availabilityLabel(pick.stream, hasDebrid = true),
        when {
            light.isEmpty() -> "The lightest for your connection"
            // Only bigger ones are listed (the 4K filter on a Full HD screen).
            !power.showsInFull(pick.stream) -> "Your TV can play it"
            needs != null && power.networkBps > 0 && needs <= power.networkBps * 9 / 10 -> "Fits your TV and connection"
            else -> "Fits your TV"
        },
    )
    return SuggestedSource(pick, why)
}

/** The suggestion for the list on screen, or null when it is turned off. Reads every source: not on the main thread. */
internal fun suggestionFor(shown: List<RankedStream>, settings: AppSettings, hasDebrid: Boolean): SuggestedSource? =
    if (!settings.loadingGroup.tvSuggestedSource) null
    else suggestedSource(shown, TvPower.here(), settings.streamLanguages) { playableHere(it, settings, hasDebrid) }

/** [suggested] first, the rest as they were. */
internal fun List<RankedStream>.leading(suggested: SuggestedSource?): List<RankedStream> {
    val at = suggested?.let { s -> indexOfFirst { Playback.rowKey(it) == s.key } } ?: return this
    return if (at <= 0) this else listOf(this[at]) + subList(0, at) + subList(at + 1, size)
}
