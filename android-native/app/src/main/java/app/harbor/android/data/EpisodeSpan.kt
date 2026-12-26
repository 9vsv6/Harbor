package app.harbor.android.data

data class EpisodeSpan(val season: Int, val episode: Int, val episodeEnd: Int = episode) {
    fun contains(season: Int, episode: Int): Boolean = this.season == season && episode in this.episode..episodeEnd
}

/** Mirrors PC src/lib/episode-span.ts and src/lib/streams/episode-file.ts. */
object EpisodeSpans {
    private val ranges = listOf(
        Regex("""(?:^|[^a-z0-9])s(\d{1,3})[ ._-]*e(\d{1,4})\s*-\s*s(\d{1,3})[ ._-]*e(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^a-z0-9])s(\d{1,3})[ ._-]*e(\d{1,4})[ ._-]*e(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^a-z0-9])s(\d{1,3})[ ._-]*e(\d{1,4})-(\d{1,4})(?!\d|[a-z])""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^a-z0-9])(\d{1,3})x(\d{1,4})-(\d{1,4})(?!\d|[a-z])""", RegexOption.IGNORE_CASE),
    )
    private val singles = listOf(
        Regex("""(?:^|[^a-z0-9])s(\d{1,3})[ ._-]*e(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^a-z0-9])(\d{1,3})x(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^a-z0-9])season[ ._-]*(\d{1,3})[ ._-]*(?:episode|ep)[ ._-]*(\d{1,4})(?!\d)""", RegexOption.IGNORE_CASE),
    )
    private fun range(text: String): Pair<EpisodeSpan, Boolean>? {
        ranges.forEachIndexed { index, regex ->
            val m = regex.find(text) ?: return@forEachIndexed
            val s = m.groupValues[1].toInt()
            val e = m.groupValues[2].toInt()
            val end = m.groupValues[if (index == 0) 4 else 3].toInt()
            return EpisodeSpan(s, e, end) to (s > 0 && e > 0 && end > e && (index != 0 || m.groupValues[3].toInt() == s))
        }
        return null
    }

    fun parse(text: String): EpisodeSpan? {
        range(text)?.let { return it.first.takeIf { _ -> it.second } }
        return singles.firstNotNullOfOrNull { regex -> regex.find(text)?.let {
            EpisodeSpan(it.groupValues[1].toInt(), it.groupValues[2].toInt()).takeIf { span -> span.season > 0 && span.episode > 0 }
        } }
    }

    fun rejected(text: String): Boolean {
        val base = text.replace('\\', '/').substringAfterLast('/')
        range(base)?.let { span ->
            if (!span.second) return true
            val notation = ranges.firstNotNullOfOrNull { it.find(base) } ?: return true
            val remainder = base.removeRange(notation.range)
            return singles.any { it.containsMatchIn(remainder) }
        }
        return singles.sumOf { it.findAll(base).count() } > 1
    }

    fun file(text: String): EpisodeSpan? {
        val parts = text.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val base = parts.lastOrNull() ?: return null
        if (rejected(base)) return null
        parse(base)?.let { return it }
        val season = Regex("""(?:season|s)[ ._-]*0*(\d{1,3})""", RegexOption.IGNORE_CASE)
            .matchEntire(parts.dropLast(1).lastOrNull()?.trim().orEmpty())?.groupValues?.get(1)?.toInt() ?: return null
        val episode = Regex("""^(?:e|ep|episode)?[ ._-]*0*(\d{1,4})(?=$|[ ._-])""", RegexOption.IGNORE_CASE)
            .find(base.replace(Regex("""\.[a-z0-9]{2,4}$""", RegexOption.IGNORE_CASE), ""))?.groupValues?.get(1)?.toInt() ?: return null
        return EpisodeSpan(season, episode).takeIf { season > 0 && episode > 0 }
    }

    private val seasonNamed = Regex("""(?<![a-z0-9])(?:s\d{1,3}(?!\d)|season[ ._-]*\d|\d{1,2}(?:st|nd|rd|th)[ ._-]*season)""", RegexOption.IGNORE_CASE)
    private val showNumbers = listOf(
        Regex("""(?<![a-z0-9])(?:episode|ep|e)[ ._-]*0*(\d{1,4})(?:v\d)?(?![a-z0-9])""", RegexOption.IGNORE_CASE),
        Regex("""\s[-–]\s*0*(\d{1,4})(?:v\d)?(?=\s|$)""", RegexOption.IGNORE_CASE),
        // "Show 133" or "133": the last thing in the name.
        Regex("""(?:^|[ ._])0*(\d{1,4})(?:v\d)?$""", RegexOption.IGNORE_CASE),
    )

    /** The episode number of a file that names no season, in its name or its folder; years and resolutions aren't one. */
    fun showNumber(path: String): Int? {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val base = parts.lastOrNull() ?: return null
        if (rejected(base) || parse(base) != null || parts.takeLast(2).any { seasonNamed.containsMatchIn(it) }) return null
        val name = base.replace(Regex("""\.[a-z0-9]{2,4}$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[[^]]*]|\([^)]*\)"""), " ").trim(' ', '.', '_', '-')
        showNumbers.forEachIndexed { i, regex ->
            val number = regex.findAll(name).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: return@forEachIndexed
            return number.takeIf { it > 0 && (i < 2 || it !in 1900..2099 && it !in setOf(480, 576, 720, 1080, 1440, 2160)) }
        }
        return null
    }

    fun match(path: String, expected: EpisodeSpan): IdentityMatch {
        if (rejected(path)) return IdentityMatch.Mismatch
        file(path)?.let { return if (it.contains(expected.season, expected.episode)) IdentityMatch.Match else IdentityMatch.Mismatch }
        val base = path.replace('\\', '/').substringAfterLast('/')
        singles.first().find(base)?.let {
            return if (it.groupValues[1].toInt() == expected.season && it.groupValues[2].toInt() == expected.episode) IdentityMatch.Match else IdentityMatch.Mismatch
        }
        val compact = "${expected.season.toString().padStart(2, '0')}${expected.episode.toString().padStart(2, '0')}"
        if (Regex("""(?<![A-Za-z0-9])$compact(?!\d)""").containsMatchIn(base)) return IdentityMatch.Match
        return IdentityMatch.Unknown
    }

    fun coverage(expected: EpisodeSpan, identity: FileIdentity?): EpisodeSpan =
        identity?.path()?.takeIf(FileSelection::video)?.let(::file)?.takeIf { it.contains(expected.season, expected.episode) } ?: expected.copy(episodeEnd = expected.episode)
}
