// Mirrors PC src/lib/iptv/rtl.ts, src/lib/iptv/epg-resolver.ts, and findCurrent in xmltv.ts.
package app.harbor.android.data.iptv

import java.text.Normalizer
import java.util.Locale
import java.util.WeakHashMap

internal object Rtl {
    private val RTL_RANGE = Regex("[\u0590-\u05FF\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]")
    private val ARABIC_RANGE = Regex("[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\uFB50-\uFDFF\uFE70-\uFEFF]")
    private val HARAKAT = Regex("[\u064B-\u0652\u0670\u0640]")
    private val INVISIBLE = Regex("[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]")
    private val ARABIC_DIGITS = Regex("[\u0660-\u0669\u06F0-\u06F9]")
    private val ALEF = Regex("[\u0623\u0625\u0622\u0671]")
    private val WS = Regex("\\s+")

    fun isRtl(s: String): Boolean = RTL_RANGE.containsMatchIn(s)

    fun hasArabic(s: String): Boolean = ARABIC_RANGE.containsMatchIn(s)

    fun normalizeArabic(s: String): String {
        val nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC)
        return nfkc
            .replace(INVISIBLE, "")
            .replace(HARAKAT, "")
            .replace(ALEF, "\u0627")
            .replace('\u0629', '\u0647')
            .replace('\u0649', '\u064A')
            .replace('\u0624', '\u0648')
            .replace('\u0626', '\u064A')
            .replace(ARABIC_DIGITS) { (it.value[0].code and 0xf).toString() }
            .replace(WS, " ")
            .lowercase(Locale.ROOT)
            .trim()
    }

    fun arabicAwareMatch(haystack: String, needleLower: String): Boolean {
        if (haystack.lowercase(Locale.ROOT).contains(needleLower)) return true
        if (!hasArabic(haystack) && !hasArabic(needleLower)) return false
        return normalizeArabic(haystack).contains(normalizeArabic(needleLower))
    }
}

internal object EpgResolver {
    private val NOISE_WORDS = setOf(
        "hd", "fhd", "uhd", "4k", "sd", "raw", "alt", "backup",
        "channel", "channels", "network", "tv", "the", "and", "of", "for",
        "us", "usa", "uk", "ca", "mx", "br", "am", "fm",
    )

    private val NON_ALNUM_SPACE = Regex("[^a-z0-9\\s]")
    private val NON_ALNUM = Regex("[^a-z0-9]")
    private val DIGITS_ONLY = Regex("^\\d+$")
    private val TVG_DELIM = Regex("[._\\-:]+")
    private val CAMEL_1 = Regex("([a-z])([A-Z])")
    private val CAMEL_2 = Regex("([A-Z]+)([A-Z][a-z])")
    private val WS = Regex("\\s+")

    private val QUALITY = Regex("(?<=[A-Za-z0-9._ -])[FU]?HD(?=[._ -]|$)")
    private val idIndexCache = WeakHashMap<EpgIndex, Map<String, String>>()
    private val nameIndexCache = WeakHashMap<EpgIndex, Map<String, String>>()

    private fun tokenize(name: String): List<String> =
        name.lowercase(Locale.ROOT)
            .replace(NON_ALNUM_SPACE, " ")
            .split(WS)
            .filter { (it.length >= 2 || DIGITS_ONLY.matches(it)) && it !in NOISE_WORDS }

    private fun normalizeTvgId(tvgId: String): String =
        tvgId
            .replace(TVG_DELIM, " ")
            .replace(CAMEL_1, "$1 $2")
            .replace(CAMEL_2, "$1 $2")

    private fun alnum(s: String): String = s.lowercase(Locale.ROOT).replace(NON_ALNUM, "")

    /** An id without its punctuation and quality, since playlists and guides write one channel both "SkyNews.uk" and "Sky.News.HD.uk". Null for one that isn't plain letters. */
    fun idKey(id: String): String? =
        if (id.any { it.code > 127 }) null else alnum(id.replace(QUALITY, "")).takeIf { it.length >= 4 && !DIGITS_ONLY.matches(it) }

    private fun idIndexFor(epg: EpgIndex): Map<String, String> {
        synchronized(idIndexCache) { idIndexCache[epg]?.let { return it } }
        val map = HashMap<String, String>()
        for (id in epg.byChannel.keys) idKey(id)?.let { map.putIfAbsent(it, id) }
        synchronized(idIndexCache) { idIndexCache[epg] = map }
        return map
    }

    /** Which of a guide's channels could be one of [channels] or was matched by hand, for guides too big to keep whole. */
    fun wanted(channels: List<IptvChannel>, matched: Collection<String>): (id: String, name: String?) -> Boolean {
        val exact = HashSet<String>(matched)
        val ids = HashSet<String>()
        val names = HashSet<String>()
        for (c in channels) {
            c.tvgId?.takeIf { it.isNotEmpty() }?.let { exact.add(it); idKey(it)?.let(ids::add) }
            nameKey(c.name).takeIf { it.length >= 3 }?.let(names::add)
        }
        return { id, name -> id in exact || idKey(id) in ids || nameKey(id) in names || name != null && nameKey(name) in names }
    }

    private fun nameKey(s: String): String =
        if (Rtl.hasArabic(s)) Rtl.normalizeArabic(s).replace(WS, "")
        else s.lowercase(Locale.ROOT).replace(NON_ALNUM, "")

    private fun nameIndexFor(epg: EpgIndex): Map<String, String> {
        synchronized(nameIndexCache) {
            nameIndexCache[epg]?.let { return it }
        }
        val map = HashMap<String, String>()
        for ((tvgId, meta) in epg.channelMeta) {
            val name = meta.displayName ?: continue
            val key = nameKey(name)
            if (key.isNotEmpty() && !map.containsKey(key)) map[key] = tvgId
        }
        for (tvgId in epg.byChannel.keys) {
            val key = nameKey(tvgId)
            if (key.isNotEmpty() && !map.containsKey(key)) map[key] = tvgId
        }
        synchronized(nameIndexCache) {
            nameIndexCache[epg] = map
        }
        return map
    }

    private fun shiftHours(channel: IptvChannel, global: Double = 0.0): Double {
        val raw = channel.attrs["tvg-shift"]
        if (raw.isNullOrEmpty()) return global
        val n = raw.toDoubleOrNull()
        return (if (n != null && n.isFinite()) n else 0.0) + global
    }

    private fun sanitize(programs: List<EpgProgram>): List<EpgProgram> {
        val sorted = programs
            .filter { it.endMs > it.startMs }
            .sortedWith(compareBy<EpgProgram> { it.startMs }.thenByDescending { it.endMs })
        val out = ArrayList<EpgProgram>(sorted.size)
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last == null || p.startMs >= last.endMs) {
                out.add(p)
            } else if (p.endMs - p.startMs > last.endMs - last.startMs) {
                out[out.lastIndex] = p
            }
        }
        return out
    }

    private fun applyShift(programs: List<EpgProgram>, hours: Double): List<EpgProgram> {
        if (hours == 0.0) return sanitize(programs)
        val ms = (hours * 3_600_000.0).toLong()
        return sanitize(programs.map { it.copy(startMs = it.startMs + ms, endMs = it.endMs + ms) })
    }

    fun tvgCounts(channels: List<IptvChannel>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (ch in channels) {
            val id = ch.tvgId ?: continue
            counts[id] = (counts[id] ?: 0) + 1
        }
        return counts
    }

    fun programs(
        channel: IptvChannel,
        epg: EpgIndex?,
        counts: Map<String, Int>,
        overrides: Map<String, String>,
        offsetHours: Double = 0.0,
    ): List<EpgProgram> {
        if (epg == null) return emptyList()
        val shift = shiftHours(channel, offsetHours)
        val override = overrides[channel.id]
        if (!override.isNullOrEmpty()) {
            val ov = epg.byChannel[override]
            return if (ov != null) applyShift(ov, shift) else emptyList()
        }
        val tvgId = channel.tvgId
        if (tvgId.isNullOrEmpty()) return nameFallback(channel, epg, shift)
        val programs = epg.byChannel[tvgId]?.takeIf { it.isNotEmpty() } ?: idKey(tvgId)?.let { idIndexFor(epg)[it] }?.let { epg.byChannel[it] }
        if (programs.isNullOrEmpty()) return nameFallback(channel, epg, shift)
        val count = counts[tvgId] ?: 0
        if (count <= 1) return applyShift(programs, shift)

        val idTokens = tokenize(normalizeTvgId(tvgId))
        if (idTokens.isEmpty()) return emptyList()
        val chTokens = tokenize(channel.name).toHashSet()
        val chAlnum = alnum(channel.name)

        for (t in idTokens) {
            if (t in chTokens) continue
            if (t.length >= 4 && chAlnum.contains(t)) continue
            return emptyList()
        }
        return applyShift(programs, shift)
    }

    private fun nameFallback(
        channel: IptvChannel,
        epg: EpgIndex,
        shift: Double,
    ): List<EpgProgram> {
        val key = nameKey(channel.name)
        if (key.length < 3) return emptyList()
        val tvgId = nameIndexFor(epg)[key] ?: return emptyList()
        val programs = epg.byChannel[tvgId]
        if (programs.isNullOrEmpty()) return emptyList()
        return applyShift(programs, shift)
    }

    fun nowNext(programs: List<EpgProgram>, nowMs: Long): NowNext {
        if (programs.isEmpty()) return NowNext(null, null, null)
        var lo = 0
        var hi = programs.lastIndex
        var foundIdx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val p = programs[mid]
            when {
                nowMs < p.startMs -> hi = mid - 1
                nowMs >= p.endMs -> lo = mid + 1
                else -> {
                    foundIdx = mid
                    break
                }
            }
        }
        if (foundIdx < 0) {
            return NowNext(null, programs.getOrNull(lo), null)
        }
        val current = programs[foundIdx]
        val next = programs.getOrNull(foundIdx + 1)
        val progress = if (current.endMs > current.startMs) {
            ((nowMs - current.startMs).toDouble() / (current.endMs - current.startMs).toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        } else null
        return NowNext(current, next, progress)
    }
}
