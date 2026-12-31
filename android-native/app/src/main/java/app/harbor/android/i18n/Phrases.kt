package app.harbor.android.i18n

/**
 * One language's table, and its phrases: keys with a gap in them, for text that carries a number or a name.
 *
 * `{1}`..`{9}`, `{n}`, `{h}`, `{m}`, `{s}` and `{e}` stand for a number, `{a}`..`{d}` for a name kept as it is
 * ("remove {a}?"), and `{=a}`..`{=d}` for a word that is translated itself ("unlock {=a}"). Longer placeholders
 * ({title}, {total}…) belong to code that fills them in by hand, and are looked up as they stand.
 */
internal class Phrases(val words: Map<String, String>, private val isolate: Boolean = false) {
    private class Phrase(key: String, val shown: String) {
        /** "{=a} movies", "search {=a}": held to words Harbor knows, so that a film called "Scary Movies" keeps its name. */
        val knownOnly = "{=" in key && key.count { it == ' ' } == 1
        val gaps = gap.findAll(key).map { it.value }.toList()
        /** How much of it is fixed text: the most particular phrase is tried first. */
        val fixed = key.length - gaps.sumOf { it.length }
        val pattern by lazy {
            val out = StringBuilder()
            var at = 0
            gap.findAll(key).forEach { m ->
                out.append(Regex.escape(key.substring(at, m.range.first)))
                out.append(if (m.value[1] in NUMBERS) NUMBER else "(.+?)")
                at = m.range.last + 1
            }
            Regex(out.append(Regex.escape(key.substring(at))).toString(), RegexOption.IGNORE_CASE)
        }
    }

    // Found by their first word, or their last when the first has a gap, so a film's title is only held
    // against the few phrases that could be meant.
    private val byFirst = HashMap<String, MutableList<Phrase>>()
    private val byLast = HashMap<String, MutableList<Phrase>>()
    private val rest = ArrayList<Phrase>()

    init {
        words.forEach { (key, shown) ->
            if ('{' !in key || !gap.containsMatchIn(key)) return@forEach
            val first = key.substringBefore(' ')
            val last = key.substringAfterLast(' ')
            val phrase = Phrase(key, shown)
            when {
                '{' !in first -> byFirst.getOrPut(first) { ArrayList(2) }.add(phrase)
                '{' !in last -> byLast.getOrPut(last) { ArrayList(2) }.add(phrase)
                else -> rest.add(phrase)
            }
        }
        (byFirst.values + byLast.values + listOf(rest)).forEach { list -> list.sortByDescending { it.fixed } }
    }

    /** [text] (its spaces already single) through the phrase it fits, or null. */
    fun find(text: String, word: (String) -> String): String? {
        if (text.length > 400) return null
        val key = text.lowercase()
        return fit(byFirst[key.substringBefore(' ')], text, word)
            ?: fit(byLast[key.substringAfterLast(' ')], text, word)
            ?: fit(rest, text, word)
    }

    private fun fit(list: List<Phrase>?, text: String, word: (String) -> String): String? {
        list?.forEach { phrase ->
            val found = phrase.pattern.matchEntire(text) ?: return@forEach
            if (phrase.knownOnly && found.groupValues[1].lowercase() !in words) return@forEach
            val values = phrase.gaps.mapIndexed { i, g -> g to found.groupValues[i + 1] }.toMap()
            return gap.replace(phrase.shown) { m ->
                val value = values[m.value] ?: return@replace m.value
                when {
                    m.value[1] == '=' -> word(value)
                    // Right to left: an English name keeps its own order inside the sentence.
                    isolate && m.value[1] !in NUMBERS -> "\u2068$value\u2069"
                    else -> value
                }
            }
        }
        return null
    }

    private companion object {
        val gap = Regex("""\{(?:[1-9nhmse]|=?[a-d])\}""")
        const val NUMBERS = "123456789nhmse"
        const val NUMBER = """(\d[\d.,:]*)"""
    }
}
