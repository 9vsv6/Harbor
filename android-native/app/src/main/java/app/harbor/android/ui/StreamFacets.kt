package app.harbor.android.ui

import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Stream

/** Harbor PC's stream facets (play-picker/stream-facets.ts): one value per source each, in this order. */
internal enum class Facet(val label: String, val values: List<String>) {
    Resolution("Resolution", listOf("4K", "1080p", "720p", "SD")),
    Source("Source", listOf("Remux", "BluRay", "WEB-DL", "WEBRip", "HDTV", "CAM")),
    Codec("Codec", listOf("HEVC", "AV1", "AVC")),
    Hdr("HDR", listOf("HDR", "SDR")),
    Audio("Audio", listOf("Atmos", "TrueHD", "DTS-HD", "DTS", "DD+")),
    Availability("Availability", listOf("Cached", "Debrid", "P2P")),
}

internal fun facetValues(stream: Stream): Map<Facet, String?> {
    val t = Ranking.traits(stream)
    val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename).joinToString(" ")
    fun has(pattern: String) = Ranking.pattern(pattern).containsMatchIn(text)
    return mapOf(
        Facet.Resolution to when {
            t.resolution >= 2160 -> "4K"
            t.resolution >= 1080 -> "1080p"
            t.resolution >= 720 -> "720p"
            t.resolution > 0 -> "SD"
            else -> null
        },
        Facet.Source to when {
            t.remux -> "Remux"
            t.bluray -> "BluRay"
            has("""\bweb[- .]?rip\b""") -> "WEBRip"
            t.web -> "WEB-DL"
            has("""\bhdtv\b""") -> "HDTV"
            t.cam -> "CAM"
            else -> null
        },
        Facet.Codec to when {
            t.hevc -> "HEVC"
            t.av1 -> "AV1"
            has("""\b(x264|h\.?264|avc)\b""") -> "AVC"
            else -> null
        },
        Facet.Hdr to if (t.hdr || t.dolbyVision) "HDR" else "SDR",
        Facet.Audio to when {
            has("""\batmos\b""") -> "Atmos"
            has("""\btrue-?hd\b""") -> "TrueHD"
            has("""\bdts[- ]?(hd|ma|x)\b""") -> "DTS-HD"
            has("""\bdts\b""") -> "DTS"
            has("""(\bdd\+|\bddp\b|\be-?ac-?3\b)""") -> "DD+"
            else -> null
        },
        // A torrent with no link is P2P; cached debrid sources say so; the rest go through debrid as they are.
        Facet.Availability to when {
            stream.p2p && !t.cached -> "P2P"
            t.cached -> "Cached"
            else -> "Debrid"
        },
    )
}

/** One filter's menu: its values present now with their counts, how many it covers, and the choice. */
internal class FacetRow(val facet: Facet, val options: List<Pair<String, Int>>, val total: Int, val value: String?)

/** Each facet's choices with how many of [items] the other choices leave; only values that are there. */
internal fun facetRows(items: List<RankedStream>, valuesOf: Map<RankedStream, Map<Facet, String?>>, chosen: Map<Facet, String>): List<FacetRow> = Facet.entries.map { facet ->
    val base = items.filter { item -> chosen.all { (f, value) -> f == facet || valuesOf[item]?.get(f) == value } }
    val counts = base.mapNotNull { valuesOf[it]?.get(facet) }.groupingBy { it }.eachCount()
    FacetRow(facet, facet.values.filter { it in counts }.map { it to counts.getValue(it) }, base.size, chosen[facet])
}
