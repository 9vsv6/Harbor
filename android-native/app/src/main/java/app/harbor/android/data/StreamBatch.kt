package app.harbor.android.data

import java.util.regex.Pattern

/**
 * Exact Kotlin port of Harbor PC's parser-batch-file.ts.
 */
internal object StreamBatch {
    private const val ICASE = Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE

    private fun rx(pattern: String, flags: Int = 0): Regex =
        Pattern.compile(pattern, flags).toRegex()

    private val cache = object : LinkedHashMap<Stream, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Stream, Boolean>?): Boolean =
            size > 1024
    }

    private val EPISODE_CODE_RX = rx(
        """(?:^|[^a-z0-9])(?:s(\d{1,3})[ ._-]*e(\d{1,4})|(\d{1,2})x(\d{1,3}))""",
        ICASE,
    )
    private val DASH_EPISODE_RX = rx(
        """[\s_][-–][\s_](?!(?:19|20)\d\d)(\d{1,4})(?:v\d)?(?=$|[\s_\[(.]|[-–~])""",
        ICASE,
    )
    private val WORD_EPISODE_RX = rx(
        """(?:^|[^a-z0-9])(?:(?:episode|ep)(?:\.\s?|[ _])?|e(?:\.\s?)?)(\d{1,4})""",
        ICASE,
    )
    private val BRACKET_EPISODE_RX = rx("""\[(?!(?:19|20)\d\d\])(\d{1,4})(?:v\d)?\]""", ICASE)
    private val OVA_RX = rx(
        """(?:^|[^a-z0-9])(?:ova|oad|oav)(?:(?:\s[-–]\s|[ ._-])?(\d{1,2}))?(?![\da-z'’]|[\s._–()-]+(?:collection|int[eé]gral|series|box[\s._-]?set|complet[ae]?|batch))""",
        ICASE,
    )
    private val SEASON_ADDED_RX = rx("""\bs\d{1,2}\s*[+\&]""", ICASE)
    private val SEASON_CODE_RX = rx("""(?:^|[^a-z0-9])s(\d{1,2})""", ICASE)

    // Used only with containsMatchIn, so matching the prefix directly avoids JVM/ICU's unbounded lookbehind restriction.
    private val ADDED_RX = rx(
        """(?:[+\&,]|\b(?:and|with|et|avec|con|com|y|und|mit|les|des|gli)|(?:\d[ªº°]?|\b(?:stagion[ei]|temporadas?|s[eé]rie|tv))\s+e)[\s\[(]*(?:\d+\s*)?$""",
        ICASE,
    )
    private val ADDED_AFTER_RX = rx(
        """^(?:[\s\])]|\[[^\]]*\]|\([^)]*\))*(?:[+\&,]|(?:and|et|und|movies|films|specials)\b|[ey]\s|incl)""",
        ICASE,
    )
    private val KIND_TAG_RX = rx("""^\[(?:ova|oad|oav)\]""", ICASE)
    private val TV_BEFORE_RX = rx("""\btv\s*$""", ICASE)
    private val NEXT_NUMBER_RX = rx("""^\s+(\d{1,2})(?![\d.a-z])""", ICASE)
    private val NUMBER_BEFORE_RX = rx(
        """(?:^|[^a-z0-9])((?:season|saison|temporada|stagione|staffel|part|partie|parte|teil|vol|cour|book|movie)[\s_.]*)?(\d{1,4})$""",
        ICASE,
    )
    private val RANGE_END_RX = rx(
        """^([\s_]*(?:[-–~+]|to|thru|through|à)[\s_]*)(ep?[ .]?\s*)?(\d{1,4})(?:v\d)?""",
        ICASE,
    )
    private val ALONE_AFTER_RX = rx("""^[\s_]*(?:$|[\[\]()\d]|\+(?=[a-z])|end\b)""", ICASE)

    private val TIME_WORDS = listOf(
        "(?:second|minute|hour|day|night|week|month|year)s?|hrs|mins?|secs?|[ap]m|o['’]clock|jikan",
        "secondes|heures|jours|nuits|semaines|mois|ans|années",
        "segundos|minutos|horas|d[ií]as|noches|noites|semanas|meses|a[ñn]os",
        "sekunden|minuten|stunden|tage|nächte|wochen|monate|jahre",
        "secondi|minuti|ore|giorni|notti|settimane|mesi|anni",
    ).joinToString("|")
    private val TIME_AFTER_RX = rx("""^\s+(?:$TIME_WORDS)\b""", ICASE)

    private val SEVERAL_RX = rx(
        """[\[(](?:batch|complete(?:\s(?:season|series))?)[\])]|\b\d+\s+(?:[eé]pisodes|epis[oó]dios|episodi|folgen)\b""",
        ICASE,
    )
    private val LATER_RANGE_RX = rx("""(?<![a-z\d.-])(\d{1,4})\s?[-–~]\s?(\d{1,4})(?![a-z\d-])""", ICASE)
    private val STARTS_LETTER_RX = rx("""^[a-z]""", ICASE)
    private val DASH_CHAR_RX = rx("""[-–]""")
    private val STARTS_SPACE_RX = rx("""^\s""")
    private val COMMA_SPACE_RX = rx("""[, ]+""")

    private const val CUT_AT = 64

    private fun alike(start: String, end: String): Boolean =
        start.length == end.length || start == "1"

    private fun rangeFollows(rest: String, written: String, afterCode: Boolean = false): Boolean {
        val m = RANGE_END_RX.find(rest) ?: return false
        val endNum = m.groupValues[3]
        if (endNum.toInt() <= written.toInt()) return false
        val after = rest.substring(m.range.first + m.value.length)
        if (STARTS_LETTER_RX.containsMatchIn(after)) return false
        if (m.groupValues[2].isNotEmpty() || !DASH_CHAR_RX.containsMatchIn(m.groupValues[1])) return true
        if (afterCode) return false
        if (ALONE_AFTER_RX.containsMatchIn(after)) return true
        return alike(written, endNum) && STARTS_SPACE_RX.containsMatchIn(after) && !TIME_AFTER_RX.containsMatchIn(after)
    }

    private class Marker(val at: Int, val end: Int, val written: String, val dash: Boolean)

    private fun markerNamesOne(release: String): Boolean {
        var first: Marker? = null
        fun take(m: MatchResult, written: String, dash: Boolean = false) {
            if (first == null || m.range.first < first!!.at) {
                first = Marker(m.range.first, m.range.first + m.value.length, written, dash)
            }
        }
        for (m in DASH_EPISODE_RX.findAll(release)) {
            val end = m.range.first + m.value.length
            val nextCh = release.getOrNull(end)
            if ((nextCh == '-' || nextCh == '–' || nextCh == '~') &&
                !rangeFollows(release.substring(end), m.groupValues[1])
            ) {
                continue
            }
            take(m, m.groupValues[1], dash = true)
        }
        for (m in WORD_EPISODE_RX.findAll(release)) take(m, m.groupValues[1])
        for (m in BRACKET_EPISODE_RX.findAll(release)) take(m, m.groupValues[1])

        var seasons: Int? = null
        for (m in OVA_RX.findAll(release)) {
            val before = release.substring(0, m.range.first + 1)
            val after = release.substring(m.range.first + m.value.length)
            if (seasons == null) {
                seasons = SEASON_CODE_RX.findAll(release).map { it.groupValues[1].toInt() }.toSet().size
            }
            if (seasons > 1 || ADDED_RX.containsMatchIn(before) || SEASON_ADDED_RX.containsMatchIn(before)) continue
            val ovaNum = m.groupValues[1].ifEmpty { null }
            if (ovaNum == null && TV_BEFORE_RX.containsMatchIn(before)) continue
            val next = if (ovaNum != null) NEXT_NUMBER_RX.find(after) else null
            if (next != null && ovaNum != null && next.groupValues[1].toInt() == ovaNum.toInt() + 1) continue
            if (ADDED_AFTER_RX.containsMatchIn(after)) continue
            if (!KIND_TAG_RX.containsMatchIn(release.substring(m.range.first))) {
                take(m, ovaNum ?: "0")
            }
        }

        val chosen = first ?: return false
        val episode = chosen.written.toInt()
        val start = if (chosen.dash) NUMBER_BEFORE_RX.find(release.substring(0, chosen.at)) else null
        val versioned = release.substring(chosen.at, chosen.end).contains('v', ignoreCase = true)
        if (start != null) {
            val startNum = start.groupValues[2].toInt()
            if (startNum > 0 && startNum < episode) {
                val hasWord = start.groupValues[1].isNotEmpty()
                if (if (hasWord) chosen.written.length == 1 && !versioned else alike(start.groupValues[2], chosen.written)) {
                    return false
                }
            }
        }
        val rest = release.substring(chosen.end)
        if (rangeFollows(rest, chosen.written)) return false
        for (m in LATER_RANGE_RX.findAll(rest)) {
            if (alike(m.groupValues[1], m.groupValues[2]) && m.groupValues[1].toInt() < m.groupValues[2].toInt()) {
                return false
            }
        }
        return true
    }

    private fun namesOneEpisode(release: String): Boolean {
        val span = EpisodeSpans.parse(release)
        if (span != null && span.episodeEnd > span.episode) return false
        val codes = HashSet<String>()
        for (m in EPISODE_CODE_RX.findAll(release)) {
            val seasonStr = m.groupValues[1].ifEmpty { m.groupValues[3] }
            val episodeStr = m.groupValues[2].ifEmpty { m.groupValues[4] }
            if (rangeFollows(release.substring(m.range.first + m.value.length), episodeStr, afterCode = true)) {
                return false
            }
            codes.add("${seasonStr.toInt()}:${episodeStr.toInt()}")
        }
        if (codes.isNotEmpty()) return codes.size == 1
        if (SEVERAL_RX.containsMatchIn(release)) return false
        return markerNamesOne(release)
    }

    private fun oneSpace(text: String): String = COMMA_SPACE_RX.replace(text, " ")

    fun fromBatch(stream: Stream): Boolean {
        synchronized(cache) { cache[stream] }?.let { return it }
        val result = parse(stream)
        synchronized(cache) { cache[stream] = result }
        return result
    }

    private fun parse(stream: Stream): Boolean {
        if (stream.infoHash.isNullOrEmpty() && Ranking.seeders(stream) == null) return false
        val raw = stream.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: stream.description?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""
        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val release = lines.getOrNull(0) ?: return false
        val line = lines.getOrNull(1)
        if (StreamSound.startsWithExtendedPictographic(release)) return false
        val hint = (stream.behaviorHints?.filename ?: stream.behaviorHints?.fileName)?.takeIf { it.isNotEmpty() }
        val mayBeCut = release.length == CUT_AT || release.length == CUT_AT - 1
        val file = if (line != null && StreamSound.isPlayableVideoPath(line)) {
            line
        } else if (hint != null && !mayBeCut && oneSpace(hint).contains(oneSpace(release)) && namesOneEpisode(hint)) {
            hint
        } else {
            null
        }
        if (file == null || StreamSound.startsWithExtendedPictographic(file)) return false
        return !namesOneEpisode(release)
    }
}
