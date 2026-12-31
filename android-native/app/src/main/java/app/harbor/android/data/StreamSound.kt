package app.harbor.android.data

import java.util.Locale
import java.util.regex.Pattern

/**
 * Exact Kotlin port of Harbor PC's parser-sound.ts, with LANG_TOKENS / FLAG_TO_LANGUAGE / FLAG_RX
 * from parser-language.ts and isPlayableVideoPath from media-file.ts.
 */
internal object StreamSound {
    data class Sound(val mark: Mark?, val languages: List<String>)
    enum class Mark { Sub, Dub, Dual }

    private const val ICASE = Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
    private const val ICASE_ML = ICASE or Pattern.MULTILINE

    private fun rx(pattern: String, flags: Int = 0): Regex =
        Pattern.compile(pattern, flags).toRegex()

    private val cache = object : LinkedHashMap<Stream, Sound>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Stream, Sound>?): Boolean =
            size > 1024
    }

    private val VIDEO_FILE_RX = rx(
        """\.(?:mkv|mp4|m4v|mov|avi|wmv|webm|ts|m2ts|mts|m2t|mpg|mpeg|mpe|m1v|m2v|m2p|flv|f4v|ogv|ogm|3gp|3g2|vob|evo|vro|iso|divx|asf|rm|rmvb|mxf|nut|nsv|wtv|dvr-ms|amv|flc|fli|roq|bik|y4m|ivf|dv|mpv|tod|m3u8|mpd)(?:[?#]|$)""",
        ICASE,
    )

    internal fun isPlayableVideoPath(path: String): Boolean = VIDEO_FILE_RX.containsMatchIn(path)

    /** Unicode Extended_Pictographic at the start of [text], avoiding \p{Extended_Pictographic} gaps on JVM/ICU. */
    internal fun startsWithExtendedPictographic(text: String): Boolean {
        if (text.isEmpty()) return false
        val cp = text.codePointAt(0)
        return when (cp) {
            0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139,
            in 0x2194..0x2199, in 0x21A9..0x21AA,
            in 0x231A..0x231B, 0x2328, 0x2388, 0x23CF, in 0x23E9..0x23F3, in 0x23F8..0x23FA,
            0x24C2,
            in 0x25AA..0x25AB, 0x25B6, 0x25C0, in 0x25FB..0x25FE,
            in 0x2600..0x2605, in 0x2607..0x2612, in 0x2614..0x2685, in 0x2690..0x2705,
            in 0x2708..0x2712, 0x2714, 0x2716, 0x271D, 0x2721, 0x2728,
            in 0x2733..0x2734, 0x2744, 0x2747, 0x274C, 0x274E, in 0x2753..0x2755,
            0x2757, in 0x2763..0x2767, in 0x2795..0x2797, 0x27A1, 0x27B0, 0x27BF,
            in 0x2934..0x2935,
            in 0x2B05..0x2B07, in 0x2B1B..0x2B1C, 0x2B50, 0x2B55,
            0x3030, 0x303D, 0x3297, 0x3299,
            in 0x1F000..0x1F0FF,
            in 0x1F10D..0x1F10F, 0x1F12F, in 0x1F16C..0x1F171, in 0x1F17E..0x1F17F,
            0x1F18E, in 0x1F191..0x1F19A, in 0x1F1AD..0x1F1E5,
            in 0x1F201..0x1F20F, 0x1F21A, 0x1F22F, in 0x1F232..0x1F23A,
            in 0x1F23C..0x1F23F, in 0x1F249..0x1F2FF,
            in 0x1F300..0x1F64F,
            in 0x1F680..0x1F6FF,
            in 0x1F774..0x1F77F, in 0x1F7D5..0x1F7FF,
            in 0x1F80C..0x1F80F, in 0x1F848..0x1F84F, in 0x1F85A..0x1F85F, in 0x1F888..0x1F88F, in 0x1F8AE..0x1F8FF,
            in 0x1F900..0x1FAFF,
            in 0x1FC00..0x1FFFD -> true
            else -> false
        }
    }

    private fun startsWithTitlePicture(text: String): Boolean {
        if (text.isEmpty()) return false
        return when (text.codePointAt(0)) {
            0x1F3AC, 0x1F39E, 0x1F3A5, 0x1F4C4, 0x1F4C2, 0x1F4C1 -> true
            else -> false
        }
    }

    private val LANG_TOKENS: Map<String, String> = mapOf(
        "ENG" to "English",
        "ENGLISH" to "English",
        "ITA" to "Italian",
        "ITALIAN" to "Italian",
        "RUS" to "Russian",
        "RUSSIAN" to "Russian",
        "HIN" to "Hindi",
        "HINDI" to "Hindi",
        "ESP" to "Spanish",
        "SPA" to "Spanish",
        "SPANISH" to "Spanish",
        "LAT" to "Spanish (Latin America)",
        "LATINO" to "Spanish (Latin America)",
        "LATAM" to "Spanish (Latin America)",
        "CASTELLANO" to "Spanish",
        "KOR" to "Korean",
        "KOREAN" to "Korean",
        "JPN" to "Japanese",
        "JAPANESE" to "Japanese",
        "JAP" to "Japanese",
        "CHN" to "Chinese",
        "CHI" to "Chinese",
        "CHINESE" to "Chinese",
        "ZHO" to "Chinese",
        "MAN" to "Chinese",
        "MANDARIN" to "Chinese",
        "CANTONESE" to "Chinese",
        "POR" to "Portuguese",
        "PORTUGUESE" to "Portuguese",
        "PTBR" to "Portuguese",
        "DUBLADO" to "Portuguese",
        "GER" to "German",
        "GERMAN" to "German",
        "DEU" to "German",
        "FRA" to "French",
        "FRENCH" to "French",
        "FRE" to "French",
        "VFF" to "French",
        "VFQ" to "French",
        "VOSTFR" to "French",
        "TUR" to "Turkish",
        "TURKISH" to "Turkish",
        "ARA" to "Arabic",
        "ARABIC" to "Arabic",
        "TAM" to "Tamil",
        "TAMIL" to "Tamil",
        "TEL" to "Telugu",
        "TELUGU" to "Telugu",
        "CES" to "Czech",
        "CZECH" to "Czech",
        "CZE" to "Czech",
        "DAN" to "Danish",
        "DANISH" to "Danish",
        "FIN" to "Finnish",
        "FINNISH" to "Finnish",
        "HEB" to "Hebrew",
        "HEBREW" to "Hebrew",
        "HUN" to "Hungarian",
        "HUNGARIAN" to "Hungarian",
        "NLD" to "Dutch",
        "DUTCH" to "Dutch",
        "DUT" to "Dutch",
        "NOR" to "Norwegian",
        "NORWEGIAN" to "Norwegian",
        "POL" to "Polish",
        "POLISH" to "Polish",
        "RON" to "Romanian",
        "ROMANIAN" to "Romanian",
        "ROM" to "Romanian",
        "SWE" to "Swedish",
        "SWEDISH" to "Swedish",
        "THA" to "Thai",
        "THAI" to "Thai",
        "UKR" to "Ukrainian",
        "UKRAINIAN" to "Ukrainian",
        "VIE" to "Vietnamese",
        "VIETNAMESE" to "Vietnamese",
    )

    private val FLAG_TO_LANGUAGE: Map<String, String> = mapOf(
        "US" to "English",
        "GB" to "English",
        "CA" to "English",
        "AU" to "English",
        "NZ" to "English",
        "IE" to "English",
        "ES" to "Spanish",
        "MX" to "Spanish",
        "AR" to "Spanish",
        "CO" to "Spanish",
        "PE" to "Spanish",
        "CL" to "Spanish",
        "IT" to "Italian",
        "DE" to "German",
        "AT" to "German",
        "CH" to "German",
        "FR" to "French",
        "BE" to "French",
        "LU" to "French",
        "JP" to "Japanese",
        "KR" to "Korean",
        "KP" to "Korean",
        "CN" to "Chinese",
        "HK" to "Chinese",
        "TW" to "Chinese",
        "SG" to "Chinese",
        "PT" to "Portuguese",
        "BR" to "Portuguese",
        "RU" to "Russian",
        "BY" to "Russian",
        "IN" to "Hindi",
        "PK" to "Hindi",
        "SA" to "Arabic",
        "AE" to "Arabic",
        "EG" to "Arabic",
        "IQ" to "Arabic",
        "JO" to "Arabic",
        "KW" to "Arabic",
        "LB" to "Arabic",
        "MA" to "Arabic",
        "QA" to "Arabic",
        "SY" to "Arabic",
        "TN" to "Arabic",
        "IL" to "Hebrew",
        "TR" to "Turkish",
        "NL" to "Dutch",
        "NO" to "Norwegian",
        "PL" to "Polish",
        "RO" to "Romanian",
        "MD" to "Romanian",
        "SE" to "Swedish",
        "DK" to "Danish",
        "FI" to "Finnish",
        "CZ" to "Czech",
        "HU" to "Hungarian",
        "TH" to "Thai",
        "UA" to "Ukrainian",
        "VN" to "Vietnamese",
        "GR" to "Greek",
        "ID" to "Indonesian",
        "MY" to "Malay",
        "PH" to "Tagalog",
        "IR" to "Persian",
    )

    private val FLAG_RX = rx("""[\x{1F1E6}-\x{1F1FF}][\x{1F1E6}-\x{1F1FF}]""")

    private val WORDS: Map<String, String> = LANG_TOKENS + mapOf("TRUEFRENCH" to "French", "VF" to "French")
    private val WORD: String = WORDS.keys
        .filter { it != "VOSTFR" }
        .sortedByDescending { it.length }
        .joinToString("|")

    private val CODES: Map<String, String> = linkedMapOf(
        "EN" to "English",
        "JA" to "Japanese",
        "JP" to "Japanese",
        "ES" to "Spanish",
        "FR" to "French",
        "DE" to "German",
        "IT" to "Italian",
        "PT" to "Portuguese",
        "RU" to "Russian",
        "KO" to "Korean",
        "ZH" to "Chinese",
        "PL" to "Polish",
        "NL" to "Dutch",
        "TR" to "Turkish",
        "HI" to "Hindi",
        "AR" to "Arabic",
    )
    private val CODE: String = CODES.keys.joinToString("|")
    private const val COUNTRY = """(?:[a-z]{2}|419)"""
    private val ITEM = """(?:(?:$WORD)(?:-(?!(?:$CODE)(?![a-z]))$COUNTRY)?|(?:$CODE)(?:-$COUNTRY)?)"""
    private val SUB_ITEM = """(?!(?:DUBLADO|VFF|VFQ)(?![a-z]))$ITEM(?![ .-]?dub)"""
    private const val SUB = """sub(?:s|bed|titles?|titled|french)?"""
    private const val OTHER_SUB_WORDS = """subtitulad[oa]s?|subt[ií]tulos|legendad[oa]s?|legendas?|napisy|vost(?:fr|a)?"""
    private const val LANGUAGES = """lang(?:uage)?s?"""
    private const val COUNT_GAP = """[ .-]?(?:$LANGUAGES[ .-])?"""
    private const val SUBTITLED = """(?:(?:multi(?:ple)?$COUNT_GAP|dual$COUNT_GAP|soft|hard|fan|[em])?$SUB|$OTHER_SUB_WORDS)(?![a-z])"""
    private const val SUBTITLED_AFTER_LANGUAGE = """(?:(?:soft|hard|fan|dual$COUNT_GAP)?$SUB|$OTHER_SUB_WORDS)(?![a-z])"""

    // Used only with containsMatchIn, so matching ITEM directly instead of (?<=ITEM) is equivalent and avoids variable-length lookbehind.
    private val SUB_WORD_RX = rx("""(?:(?<![a-z])|$ITEM)(?:$SUBTITLED)(?![a-z])""", ICASE)
    private const val SUBS_GAP = """[\s:.()\[\]-]*"""
    private val MANY_SUBS_RX = rx(
        """(?<![a-z])(?:multi(?:ple)?$COUNT_GAP|m)$SUB(?![a-z])(?!$SUBS_GAP$SUB_ITEM(?![a-z]))""",
        ICASE,
    )
    private val SUB_GROUP_RX = rx("""^\[[^\]]*sub[^\]]*\]""", ICASE_ML)
    private val NO_SUBS_RX = rx("""\bno[ .-]?subs?\b|\[raw\]""", ICASE)
    private val EXTERNAL_RX = rx("""(?<![a-z])$ITEM\s*\(ext\)""", ICASE)

    private fun listOfItems(item: String): String =
        """$item(?:[\s,.+\&/|()\[\]-]{1,4}$item(?![a-z]))*"""

    private val LIST = listOfItems(ITEM)
    private val SUBS_AFTER_RX = rx("""(?:$SUBTITLED)$SUBS_GAP${listOfItems(SUB_ITEM)}(?![a-z])""", ICASE)
    private val SUBS_BEFORE_RX = rx(
        """(?<![a-z])$SUB_ITEM[ .-]?(?:$SUBTITLED_AFTER_LANGUAGE)(?![a-z])(?!\s*(?:[-\&+/]|and)\s*dub(?:bed|s)?(?![a-z])(?!$SUBS_GAP(?:in\s+)?$ITEM(?![a-z])))""",
        ICASE,
    )
    private val DUBBED_IN_PATTERN = """(?<![a-z])($ITEM)[ .-]?dub(?:bed|s)?(?![a-z])"""
    private val DUBBED_IN_RX = rx(DUBBED_IN_PATTERN, ICASE)

    // Fixed-length lookbehind: \b before the word already rejects "nodub", so the separator after "no" is required when matching.
    private const val DUB_PATTERN = """(?<!\bno[ .-])\b(?:dub(?:bed|bing|s|lado)?|doblado|lektor|[mda]vo)\b"""
    private val DUB_RX = rx(DUB_PATTERN, ICASE)
    private val DUB_WORD_RX = rx("""(?<!\bno[ .-])\b(doblado|lektor)\b""", ICASE)
    private val DUB_WORDS: Map<String, List<String>> = mapOf(
        "doblado" to listOf("Spanish", "Spanish (Latin America)"),
        "lektor" to listOf("Polish"),
    )
    private val TRACKER_DUB_RX = rx("""\|\s*[DPAL]\d?(?:\s+[DPAL]\d?)*\s*(?=\||$)""", Pattern.MULTILINE)
    private const val SOUND = """audio|dub"""
    private const val SEVERAL_OF = """[ .-]?(?:$SOUND|$LANGUAGES)"""
    private const val NOT_OF_SUBS = """(?!$COUNT_GAP""" + """sub(?![a-z]*[ ./\&+-]+dub))"""
    private val DUAL_RX = rx("""\bdual(?:$SEVERAL_OF)?\b$NOT_OF_SUBS""", ICASE)
    private val MULTI_RX = rx("""\bmulti(?:$SEVERAL_OF)?\b$NOT_OF_SUBS""", ICASE)

    private val ALSO_WORDS = setOf(
        "MAN", "DAN", "FIN", "ROM", "RON", "HUN", "TAM", "NOR",
        "VIE", "CHI", "THA", "TEL", "ARA", "CES", "POR", "FRA",
    )
    private val ALONE_NO_LANGUAGE = setOf("FIN", "MAN", "HUN")

    private val NAMED_RX = rx("""(?<![a-z])($WORD)(?![a-z])""", ICASE)
    private val ONLY_LANGUAGES_RX = rx("""^\s*$LIST\s*$""", ICASE)
    private val LANGUAGE_BEFORE_RX = rx("""(?<![a-z])$ITEM[\s,.+\&/|()\[\]-]{1,4}$""", ICASE)
    private val LANGUAGE_AFTER_RX = rx("""^[\s,.+\&/|()\[\]-]{1,4}$ITEM(?![a-z])""", ICASE)
    private val LANGUAGE_BRACKETS_RX = rx("""\[$LIST\](?:\s?\[$LIST\])+""", ICASE)
    private val ITEM_RX = rx("""(?<![a-z])$ITEM(?![a-z])""", ICASE)
    private val BRACKET_RX = rx("""[\[(]((?:[^\[\]()]|\([^()]*\))*)[\])]""")
    private val ANCHOR_RX = rx(
        """\bS\d{1,2}(?:[ .-]?E\d{1,4})?\b|\b\d{1,2}x\d{2,3}\b|\bE\d{2,4}\b|\bep\d{1,4}\b|\b(?:seasons?|saison|temporadas?|stagione|staffel|episodes?|ep|cap)\b|(?<=\s)#?\d{1,4}(?:v\d)?(?=\s|$)|(?<=\.)\d{1,4}(?:v\d)?(?=\.)|\b(?:19|20)\d{2}\b|\b\d{3,4}p\b|\b4k\b""",
        ICASE,
    )
    private val ADDON_LINE_RX = rx(
        """^(?:(?:Dubbed|Multi Audio|Dual Audio|Multi Subs|[\x{1F1E6}-\x{1F1FF}]{2})(?: / |$))+$""",
    )
    private const val LIST_PICTURE = """\x{1F4DD}|\x{1F4AC}"""
    private val LIST_PICTURE_RX = rx(LIST_PICTURE)
    private const val LABEL = """(?:(?:multi|dual)$COUNT_GAP)?(audio|sub(?:s|titles?)?)(?:\(s\))?\s*:"""
    private val LIST_LABEL_RX = rx("""$LABEL|(?:$LIST_PICTURE)\uFE0F?""", ICASE)

    // Explicit BMP Emoji_Presentation ranges + U+1F000..U+1FAFF minus Regional Indicators (U+1F1E6..U+1F1FF) + VS16.
    private val PICTURE_RX = rx(
        """[\u231A-\u231B\u23E9-\u23EC\u23F0\u23F3\u25FD-\u25FE\u2614-\u2615\u2648-\u2653\u267F\u2693\u26A1\u26AA-\u26AB\u26BD-\u26BE\u26C4-\u26C5\u26CE\u26D4\u26EA\u26F2-\u26F3\u26F5\u26FA\u26FD\u2705\u270A-\u270B\u2728\u274C\u274E\u2753-\u2755\u2757\u2795-\u2797\u27B0\u27BF\u2B1B-\u2B1C\u2B50\u2B55\uFE0F\x{1F000}-\x{1F1E5}\x{1F200}-\x{1FAFF}]""",
    )
    private val FIELD_RX = rx(
        """\|\s*(?!(?:$ITEM|$LANGUAGES|dub(?:bed|s)?)(?![a-z]))\p{L}[\p{L}\d ()-]{0,30}:""",
        ICASE,
    )
    private val SOUND_AFTER_SUBS_RX = rx(
        """\b(?:dual|multi)$SEVERAL_OF|$DUBBED_IN_PATTERN|$DUB_PATTERN""",
        ICASE,
    )
    private val MANY_LANGUAGES_RX = rx(
        """^$SUBS_GAP(?:dual|multi)[ .-]?$LANGUAGES\b(?![ .-](?:$SOUND))""",
        ICASE,
    )
    private val LATIN_AMERICA_RX = rx("""-(?:LA|MX|AR|CO|CL|PE|419)$""")
    private val COUNTRY_SUFFIX_RX = rx("""-(?:[A-Z]{2}|419)$""")
    private val LATIN_AMERICA_FLAGS = setOf("MX", "AR", "CO", "CL", "PE", "VE")
    private val LEADING_GROUP_RX = rx("""^\s*[\[(][^\])]*[\])]""")
    private val INT_EXT_RX = rx("""\((?:int|ext)\)""", ICASE)
    private val LINE_SPLIT_RX = rx("""\r?\n""")
    private val BRACKET_GAP_RX = rx("""\]\s?\[""")
    private val ADDON_DUAL_RX = rx("""\b(?:Dual|Multi) Audio\b""")

    private fun languageOf(item: String): String? {
        val upper = item.uppercase(Locale.ROOT)
        val base = COUNTRY_SUFFIX_RX.replace(upper, "")
        val language = WORDS[base] ?: CODES[base]
        return if (language == "Spanish" && LATIN_AMERICA_RX.containsMatchIn(upper)) {
            "Spanish (Latin America)"
        } else {
            language
        }
    }

    private fun flagLanguages(text: String): List<String> {
        val out = LinkedHashSet<String>()
        for (match in FLAG_RX.findAll(text)) {
            val flag = match.value
            val a = flag.codePointAt(0)
            val b = flag.codePointAt(Character.charCount(a))
            val code = "${(a - 0x1F1E6 + 65).toChar()}${(b - 0x1F1E6 + 65).toChar()}"
            val language = if (code in LATIN_AMERICA_FLAGS) {
                "Spanish (Latin America)"
            } else {
                FLAG_TO_LANGUAGE[code]
            }
            if (language != null) out.add(language)
        }
        return out.toList()
    }

    private fun readableName(name: String): String {
        val lead = LEADING_GROUP_RX.find(name)?.value?.length ?: 0
        val anchor = ANCHOR_RX.find(name.substring(lead))
        val end = if (anchor != null) lead + anchor.range.first else name.length
        val brackets = BRACKET_RX.findAll(name)
            .filter { it.range.first < end && speaksOfSound(it.groupValues[1]) }
            .map { it.value }
            .toList()
        return (brackets + name.substring(end)).joinToString(" ")
    }

    private fun speaksOfSound(inner: String): Boolean {
        if (LIST_LABEL_RX.containsMatchIn(inner)) return true
        val words = INT_EXT_RX.replace(inner, " ")
        return ONLY_LANGUAGES_RX.containsMatchIn(words) ||
            SUB_WORD_RX.containsMatchIn(words) ||
            DUB_RX.containsMatchIn(words) ||
            DUAL_RX.containsMatchIn(words) ||
            MULTI_RX.containsMatchIn(words)
    }

    private class TakenLists(val rest: String, val audio: List<String>, val subs: Boolean)

    private fun takeLists(line: String): TakenLists {
        val audio = ArrayList<String>()
        var subs = false
        if (':' !in line && !LIST_PICTURE_RX.containsMatchIn(line)) {
            return TakenLists(line, audio, subs)
        }
        val rest = StringBuilder()
        var done = 0
        val labels = LIST_LABEL_RX.findAll(line).toList()
        fun isAudio(label: MatchResult): Boolean = label.groupValues[1].equals("audio", ignoreCase = true)
        var next = 0
        for ((index, label) in labels.withIndex()) {
            if (label.range.first < done) continue
            val from = label.range.first + label.value.length
            val close = groupEnd(line, from)
            if (isAudio(label) && close < line.length) continue
            next = maxOf(next, index + 1)
            while (next < labels.size && isAudio(labels[next]) == isAudio(label)) next++
            val other = labels.getOrNull(next)
            var list = upTo(PICTURE_RX, line.substring(from, minOf(other?.range?.first ?: line.length, close)))
            if (isAudio(label)) {
                list = upTo(FIELD_RX, list)
                audio.add(list)
            } else {
                val many = MANY_LANGUAGES_RX.find(list)?.value?.length ?: 0
                list = list.substring(0, many) + upTo(SOUND_AFTER_SUBS_RX, list.substring(many))
                if (ITEM_RX.containsMatchIn(list)) subs = true
            }
            rest.append(line, done, from)
            done = from + list.length
        }
        rest.append(line, done, line.length)
        return TakenLists(rest.toString(), audio, subs)
    }

    private fun upTo(rx: Regex, text: String): String {
        val at = rx.find(text)?.range?.first ?: return text
        return text.substring(0, at)
    }

    private fun groupEnd(line: String, from: Int): Int {
        var depth = 0
        for (at in from until line.length) {
            when (line[at]) {
                '[', '(' -> depth++
                ']', ')' -> if (depth-- == 0) return at
            }
        }
        return line.length
    }

    private fun readable(line: String): String {
        if (startsWithExtendedPictographic(line) && !startsWithTitlePicture(line)) return line
        if (isPlayableVideoPath(line)) return line.split('/').joinToString(" ") { readableName(it) }
        return readableName(line)
    }

    private fun blank(match: MatchResult): String = " ".repeat(match.value.length)

    fun read(stream: Stream): Sound {
        synchronized(cache) { cache[stream] }?.let { return it }
        val result = parse(stream)
        synchronized(cache) { cache[stream] = result }
        return result
    }

    private fun parse(stream: Stream): Sound {
        val lines = listOfNotNull(
            stream.title,
            stream.description,
            stream.name,
            stream.behaviorHints?.filename ?: stream.behaviorHints?.fileName,
        )
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .replace('_', ' ')
            .split(LINE_SPLIT_RX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val addon = lines.filter { ADDON_LINE_RX.containsMatchIn(it) }.joinToString("\n")
        val joined = lines.joinToString("\n")
        val whole = NO_SUBS_RX.replace(joined, ::blank)
        val subGroup = lines.any { SUB_GROUP_RX.containsMatchIn(it) }
        val saysNoSubs = NO_SUBS_RX.containsMatchIn(joined)
        val lists = lines.map(::takeLists)
        val subbed = SUB_WORD_RX.containsMatchIn(whole) || subGroup || lists.any { it.subs }
        val audio = lists.flatMap { it.audio }.joinToString("\n")
        var text = (listOf(audio) + lists.map { readable(it.rest) }).joinToString("\n")
        text = LANGUAGE_BRACKETS_RX.replace(text) { run ->
            BRACKET_GAP_RX.replace(run.value, ::blank)
        }
        text = NO_SUBS_RX.replace(text, ::blank)
        text = EXTERNAL_RX.replace(text, ::blank)
        text = SUBS_AFTER_RX.replace(text, ::blank)
        text = SUBS_BEFORE_RX.replace(text, ::blank)

        val found = ArrayList<Pair<Int, String>>()
        fun name(at: Int, language: String?) {
            if (language != null) found.add(at to language)
        }
        var dubbedIn = false
        text = DUBBED_IN_RX.replace(text) { match ->
            val language = languageOf(match.groupValues[1])
            name(match.range.first, language)
            if (language != "Japanese") dubbedIn = true
            blank(match)
        }
        var dual = DUAL_RX.containsMatchIn(text) || MULTI_RX.containsMatchIn(text)
        var dubbed = dubbedIn || DUB_RX.containsMatchIn(text) || TRACKER_DUB_RX.containsMatchIn(text)

        text = BRACKET_RX.replace(text) { match ->
            val inner = match.groupValues[1]
            if (!ONLY_LANGUAGES_RX.containsMatchIn(inner)) {
                match.value
            } else {
                val languages = ITEM_RX.findAll(inner).map { languageOf(it.value) }.toList()
                val subtitles = languages.size > 2 && "Japanese" !in languages && !dual && !dubbed
                if (!subtitles) languages.forEach { name(match.range.first, it) }
                blank(match)
            }
        }
        for (m in ITEM_RX.findAll(text.substring(0, audio.length))) {
            name(m.range.first, languageOf(m.value))
        }
        for (m in NAMED_RX.findAll(text)) {
            if (m.range.first < audio.length) continue
            val raw = m.groupValues[1]
            val word = raw.uppercase(Locale.ROOT)
            if (word in ALSO_WORDS && raw != word) continue
            val beside = LANGUAGE_BEFORE_RX.containsMatchIn(text.substring(0, m.range.first)) ||
                LANGUAGE_AFTER_RX.containsMatchIn(text.substring(m.range.first + raw.length))
            if (word !in ALONE_NO_LANGUAGE || beside) name(m.range.first, WORDS[word])
        }
        val listed = found.filter { it.first < audio.length }
        val said = (if (listed.isNotEmpty()) listed else found).sortedBy { it.first }
        val named = said.map { it.second }.distinct().toMutableList()
        val unnamed = named.isEmpty()
        val dubWord = if (named.all { it == "Japanese" }) DUB_WORD_RX.find(text) else null
        val kinds = dubWord?.let { DUB_WORDS[it.groupValues[1].lowercase(Locale.ROOT)] }
        if (kinds != null) named.add(kinds[0])
        if (!dual && !dubbed && named.isEmpty()) {
            dual = ADDON_DUAL_RX.containsMatchIn(addon)
            dubbed = "Dubbed" in addon
        }

        val mark = when {
            dual || named.size > 1 -> Mark.Dual
            dubbed || named.any { it != "Japanese" } -> Mark.Dub
            subbed || (named.isNotEmpty() && !saysNoSubs) -> Mark.Sub
            else -> null
        }

        val flags = flagLanguages(addon)
        fun onlyManySubs(): Boolean =
            !subGroup && !SUB_WORD_RX.containsMatchIn(MANY_SUBS_RX.replace(whole, ::blank))
        val flagsSay = unnamed &&
            (dual || dubbed) &&
            if (subbed) !dual && flags.size == 1 && onlyManySubs() else flags.size <= if (dual) 2 else 3
        val flagged = if (flagsSay) flags.filter { flag -> kinds == null || flag in kinds } else emptyList()
        return Sound(mark, if (flagged.isNotEmpty()) flagged else named)
    }
}
