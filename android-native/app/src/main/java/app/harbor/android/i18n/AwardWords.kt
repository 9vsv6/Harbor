package app.harbor.android.i18n

/**
 * Award names arrive in English from Wikidata and OMDb, each spelled several ways. This finds the
 * spelling the language tables know; a name they don't have stays as it came.
 */
object AwardWords {
    private val sameAs = mapOf(
        "best writing, adapted screenplay" to "best adapted screenplay",
        "best writing, original screenplay" to "best original screenplay",
        "best writing" to "best screenplay",
        "best documentary feature film" to "best documentary",
        "best documentary feature" to "best documentary",
        "best documentary (short subject)" to "best documentary short",
        "best original musical score" to "best original score",
        "best original dramatic score" to "best original score",
        "best editing" to "best film editing",
        "best direction" to "best director",
        "best actor in a supporting role" to "best supporting actor",
        "best actress in a supporting role" to "best supporting actress",
        "best newcomer" to "most promising newcomer",
        "academy honorary award" to "honorary award",
        "best makeup and hair" to "best makeup and hairstyling",
        "best makeup" to "best makeup and hairstyling",
        "best foreign language film" to "best international feature film",
        "best international feature" to "best international feature film",
        "animated feature" to "best animated feature",
        "limited series" to "outstanding limited or anthology series",
        "limited miniseries" to "outstanding limited or anthology series",
        "miniseries" to "outstanding limited or anthology series",
    )

    // The Oscars once gave some prizes twice, for colour and for black and white films.
    private val filmStock = Regex(""", (?:color|black[- ]and[- ]white)$""", RegexOption.IGNORE_CASE)

    fun category(text: String): String = category(text, I18n::tr)

    internal fun category(text: String, tr: (String) -> String): String {
        val name = text.trim().replace(filmStock, "")
        known(name, tr)?.let { return it }
        // "Best Actor – Motion Picture Drama": both halves, or neither.
        val halves = name.split(" – ")
        if (halves.size > 1) return halves.map { known(it, tr) ?: return text }.joinToString(" – ")
        return text
    }

    private fun known(name: String, tr: (String) -> String): String? {
        val key = name.lowercase()
        val short = key.removePrefix("outstanding ")
        return listOfNotNull(sameAs[key], key, sameAs[short], short).firstNotNullOfOrNull { k -> tr(k).takeIf { it != k } }
    }

    private val top = Regex("""^(Won|Nominated for) (\d+) (.+?)\.?(?:\s|$)(?=\d|$)""")
    private val wins = Regex("""(\d+) wins?\b""")
    private val nominations = Regex("""(\d+) nominations?\b""")

    /** OMDb's "Won 6 Oscars. 177 wins & 299 nominations total". */
    fun summary(text: String): String = if (I18n.code == "en") text else summary(text, I18n::tr)

    internal fun summary(text: String, tr: (String) -> String): String {
        val best = top.find(text)?.let { m ->
            val (how, count, award) = m.destructured
            val name = award.removeSuffix("s").removeSuffix(" Award").removeSuffix(" Film")
            // An award's own name may be the same in both languages ("6 Oscars").
            if (how == "Won") (if (count == "1") name else name + "s").let { said -> "$count " + (listOf(said, name).map(tr).firstOrNull { it != said && it != name } ?: said) }
            else "$count $name nomination${if (count == "1") "" else "s"}".let { line -> tr(line).takeIf { it != line } }
        }
        if (best == null && top.containsMatchIn(text)) return text
        val rest = if (best == null) text else text.replace(top, "")
        val won = wins.find(rest)?.groupValues?.get(1)?.let { tr("$it wins") }
        val named = nominations.find(rest)?.groupValues?.get(1)?.let { tr("$it nominations") }
        return listOfNotNull(best, won, named).joinToString(" · ").ifEmpty { text }
    }
}
