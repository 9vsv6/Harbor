package app.harbor.android.player

import kotlin.math.abs

/** Align the target against an independently timed text subtitle. */
internal object ReferenceSync {
    private const val MAX_SHIFT_MS = 180_000L
    private const val BIN_MS = 100L
    private const val AGREE_MS = 400L
    private val scales = listOf(1.0, 25.0 / 23.976, 23.976 / 25.0, 25.0 / 24.0, 24.0 / 25.0,
        24.0 / 23.976, 23.976 / 24.0)

    private data class Match(val scale: Double, val offset: Long, val share: Double, val error: Long)

    fun solve(target: List<SubtitleFile.Cue>, reference: List<SubtitleFile.Cue>): AudioSync.Result? {
        val targetDialogue = SpeechTiming.dialogue(target)
        val referenceDialogue = SpeechTiming.dialogue(reference)
        val a = starts(targetDialogue)
        val b = starts(referenceDialogue)
        if (a.size < 20 || b.size < 20 || a.last() - a.first() < 30_000) return null
        val candidates = scales.flatMap { scale ->
            val scaled = LongArray(a.size) { (a[it] * scale).toLong() }
            vote(scaled, b).mapNotNull { offset -> score(scaled, b, scale, offset) }
        }.sortedWith(compareByDescending<Match> { it.share }.thenBy { it.error })
        val best = candidates.firstOrNull()
        val chance = b.size.toDouble() * 2 * AGREE_MS / (b.last() - b.first()).coerceAtLeast(1L)
        if (best == null || best.share < maxOf(0.45, chance + 0.27)) return lexical(targetDialogue, referenceDialogue)
        fun delta(other: Match, time: Long) = abs(best.offset - other.offset + time * (best.scale - other.scale))
        val rival = candidates.firstOrNull { delta(it, a.first()) > 800 || delta(it, a.last()) > 800 }
        if (rival != null && best.share - rival.share < 0.10) return lexical(targetDialogue, referenceDialogue)
        return AudioSync.Result(best.offset, 1.0 / best.scale, best.share.toFloat().coerceAtMost(0.95f),
            "the reference subtitle")
    }

    private fun starts(cues: List<SubtitleFile.Cue>): LongArray =
        cues.map { it.startMs }.distinct().toLongArray()

    /** Exact, distinctive dialogue can resolve two equally plausible timing patterns. */
    private fun lexical(target: List<SubtitleFile.Cue>, reference: List<SubtitleFile.Cue>): AudioSync.Result? {
        fun key(cue: SubtitleFile.Cue) = cue.text.lowercase().filter(Char::isLetterOrDigit)
        val keys = target.groupingBy(::key).eachCount()
        val matched = reference.groupBy(::key).mapNotNull { (text, cues) ->
            cues.singleOrNull()?.takeIf { text.length >= 12 && keys[text] == 1 }
        }.sortedBy { it.startMs }
        if (matched.size < maxOf(8, minOf(target.size, reference.size) / 5)) return null
        val start = matched.first().startMs
        val regionSize = (matched.last().startMs - start) / 3 + 1
        val windows = matched.groupBy { ((it.startMs - start) / regionSize).toInt() }.map { (id, cues) ->
            SpeechAlignment.Window(id, cues.map { WhisperNative.Word(it.startMs, it.endMs, 1.0, it.text) })
        }
        return SpeechAlignment.solve(target, windows)?.copy(method = "the reference subtitle")
    }

    /** Rank several peaks so a regular subtitle cadence cannot masquerade as a clear shift. */
    private fun vote(a: LongArray, b: LongArray): List<Long> {
        val counts = IntArray((2 * MAX_SHIFT_MS / BIN_MS + 1).toInt())
        var lo = 0
        for (t in a) {
            while (lo < b.size && b[lo] < t - MAX_SHIFT_MS) lo++
            var j = lo
            while (j < b.size && b[j] <= t + MAX_SHIFT_MS) {
                counts[((b[j] - t + MAX_SHIFT_MS) / BIN_MS).toInt()]++
                j++
            }
        }
        val peaks = IntArray(counts.size) { i -> counts[i] + counts.getOrElse(i - 1) { 0 } +
            counts.getOrElse(i + 1) { 0 } }
        val result = mutableListOf<Long>()
        repeat(3) {
            val peak = peaks.indices.maxBy { peaks[it] }
            if (peaks[peak] < 6) return result
            result += peak * BIN_MS - MAX_SHIFT_MS + BIN_MS / 2
            peaks.fill(0, maxOf(0, peak - 10), minOf(peaks.size, peak + 11))
        }
        return result
    }

    private data class Pairing(val target: Long, val error: Long)

    /** Each reference onset can support just one target cue, in playback order. */
    private fun pair(a: LongArray, b: LongArray, offset: Long): List<Pairing> {
        var index = 0
        val result = mutableListOf<Pairing>()
        for (cue in a) {
            val expected = cue + offset
            while (index < b.size && b[index] < expected - AGREE_MS) index++
            if (index == b.size) break
            if (b[index] > expected + AGREE_MS) continue
            while (index + 1 < b.size && abs(b[index + 1] - expected) < abs(b[index] - expected)) index++
            result += Pairing(cue, b[index] - expected)
            index++
        }
        return result
    }

    private fun score(a: LongArray, b: LongArray, scale: Double, offset: Long): Match? {
        val rough = pair(a, b, offset)
        if (rough.size < 15) return null
        val fine = offset + rough.map { it.error }.sorted()[rough.size / 2]
        if (abs(fine) > MAX_SHIFT_MS) return null
        val matches = pair(a, b, fine)
        if (matches.size < 15 || matches.last().target - matches.first().target < (a.last() - a.first()) * 0.35) return null
        val regionLength = (a.last() - a.first()) / 3 + 1
        fun region(time: Long) = ((time - a.first()) / regionLength).toInt()
        val available = IntArray(3)
        val matched = IntArray(3)
        for (time in a) available[region(time)]++
        for (match in matches) matched[region(match.target)]++
        if (matched.indices.count { matched[it] >= maxOf(5.0, available[it] * 0.40) } < 2) return null
        // An entire dialogue-rich region disagreeing is evidence of a cut change.
        if (matched.indices.any { available[it] >= a.size * 0.15 && matched[it] < available[it] * 0.25 }) return null
        return Match(scale, fine, matches.size.toDouble() / a.size,
            matches.map { abs(it.error) }.sorted()[matches.size / 2])
    }
}

/**
 * How well a subtitle's name fits the video's release: the release group, source (WEB-DL, BluRay),
 * service (AMZN, NF) and resolution in common. A subtitle made for the same release is usually in
 * sync as it is.
 */
internal object ReleaseMatch {
    private val sources = mapOf(
        "webdl" to "web", "web" to "web", "webrip" to "webrip", "bluray" to "bluray", "bdrip" to "bluray", "brrip" to "bluray",
        "remux" to "remux", "hdtv" to "hdtv", "dvdrip" to "dvd", "hdrip" to "hdrip",
    )
    private val services = setOf("amzn", "nf", "dsnp", "hmax", "max", "atvp", "hulu", "pcok", "pmtp", "skst", "itunes", "it", "stan", "crav")
    private val resolutions = setOf("2160p", "1080p", "720p", "480p")
    private val noise = setOf("mkv", "mp4", "srt", "avi", "x264", "x265", "h264", "h265", "hevc", "avc", "ddp5", "dd5", "aac", "atmos", "10bit", "hdr", "dv", "ar", "en", "ara", "eng")
    private val groupRegex = Regex(
        """-([A-Za-z0-9]{2,20})(?:\.[a-z]{2,3})?(?:\.(?:srt|ass|ssa|vtt|sub|mkv|mp4|avi))?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    class Prepared internal constructor(
        internal val blank: Boolean,
        internal val group: String?,
        internal val sources: Set<String>,
        internal val services: Set<String>,
        internal val resolutions: Set<String>,
    )

    private inline fun forEachWord(name: String, block: (String) -> Unit) {
        val norm = name.lowercase()
            .replace("web-dl", "webdl").replace("web dl", "webdl").replace("blu-ray", "bluray")
        var i = 0
        val n = norm.length
        while (i < n) {
            val c = norm[i]
            if (c in 'a'..'z' || c in '0'..'9') {
                val start = i
                i++
                while (i < n) {
                    val ch = norm[i]
                    if (ch in 'a'..'z' || ch in '0'..'9') i++ else break
                }
                block(norm.substring(start, i))
            } else {
                i++
            }
        }
    }

    /** The release group: the last word after a dash ("…-SUGOI.ar.srt" → "sugoi"). */
    private fun group(name: String): String? {
        if ('-' !in name) return null
        return groupRegex.find(name.trim())?.groupValues?.get(1)?.lowercase()?.takeIf { it !in noise }
    }

    fun prepare(video: String): Prepared {
        if (video.isBlank()) return Prepared(true, null, emptySet(), emptySet(), emptySet())
        val vSources = HashSet<String>()
        val vServices = HashSet<String>()
        val vResolutions = HashSet<String>()
        forEachWord(video) { w ->
            sources[w]?.let { vSources.add(it) }
            if (w in services) vServices.add(w)
            if (w in resolutions) vResolutions.add(w)
        }
        return Prepared(false, group(video), vSources, vServices, vResolutions)
    }

    /** 0 when nothing in common; higher is closer. The group alone is a strong hint (3), the rest 1 each. */
    fun score(subtitle: String, video: Prepared): Int {
        if (video.blank || subtitle.isBlank()) return 0
        val wantGroup = video.group
        val wantSources = video.sources
        val wantServices = video.services
        val wantRes = video.resolutions
        if (wantGroup == null && wantSources.isEmpty() && wantServices.isEmpty() && wantRes.isEmpty()) return 0
        var matchedGroup = false
        var matchedSource = false
        var matchedService = false
        var matchedRes = false
        forEachWord(subtitle) { w ->
            if (!matchedGroup && wantGroup != null && w == wantGroup) matchedGroup = true
            if (!matchedSource && wantSources.isNotEmpty() && sources[w]?.let { it in wantSources } == true) matchedSource = true
            if (!matchedService && wantServices.isNotEmpty() && w in wantServices) matchedService = true
            if (!matchedRes && wantRes.isNotEmpty() && w in wantRes) matchedRes = true
        }
        if (!matchedGroup && wantGroup != null && group(subtitle) == wantGroup) matchedGroup = true
        var score = 0
        if (matchedGroup) score += 3
        if (matchedSource) score += 1
        if (matchedService) score += 1
        if (matchedRes) score += 1
        return score
    }

    /** 0 when nothing in common; higher is closer. The group alone is a strong hint (3), the rest 1 each. */
    fun score(subtitle: String, video: String): Int {
        if (subtitle.isBlank() || video.isBlank()) return 0
        return score(subtitle, prepare(video))
    }

    /** Close enough to call it made for this release: the same group, or the same source and service. */
    fun matches(subtitle: String, video: String) = score(subtitle, video) >= 3

    fun matches(subtitle: String, video: Prepared) = score(subtitle, video) >= 3
}
