// Mirrors PC src/lib/manga/model.ts, src/lib/manga/types.ts, src/lib/manga/chapter-identity.ts,
// src/lib/manga/search-relevance.ts, and src/lib/manga/title.ts.
package app.harbor.android.data.manga

import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.Serializable
import java.util.Locale

const val MANGA_PAGE = 48

@Serializable
data class MangaSummary(
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val cover: String? = null,
    val year: Int? = null,
    val status: String? = null,
    val description: String? = null,
    val contentRating: String? = null,
    val lastChapter: String? = null,
    val author: String? = null,
    val sourceId: String? = null,
    val headers: Map<String, String>? = null,
)

@Serializable
data class MangaChapter(
    val id: String,
    val chapter: String? = null,
    val title: String? = null,
    val volume: String? = null,
    val pages: Int = 0,
    val language: String = "en",
    val group: String? = null,
    val publishAt: String? = null,
    val downloaded: Boolean = false,
    val serverRead: Boolean = false,
    val serverPage: Int? = null,
)

@Serializable
data class MangaTag(
    val id: String,
    val name: String,
    val group: String = "",
)

@Serializable
data class MangaPage(
    val url: String,
    val headers: Map<String, String>? = null,
)

enum class MangaSourceKind {
    TACHIYOMI,
    PLUGIN,
    MANGAYOMI,
    LOCAL,
    HTML,
    SUWAYOMI,
}

@Serializable
data class MangaSource(
    val id: String,
    val name: String,
    val baseUrl: String = "",
    val kind: MangaSourceKind,
    val lang: String = "en",
    val iconUrl: String? = null,
    val nsfw: Boolean = false,
    val pkgName: String? = null,
    val enabled: Boolean = true,
    /** The server it is read through. */
    val via: String? = null,
)

interface MangaProvider {
    val id: String
    val name: String
    val lang: String get() = "en"
    val nsfw: Boolean get() = false
    val baseUrl: String get() = ""
    val iconUrl: String? get() = null

    suspend fun popular(offset: Int, tagId: String? = null): List<MangaSummary>
    suspend fun latest(offset: Int): List<MangaSummary> = popular(offset, null)
    /** Whether [latest] is a list of its own. */
    val hasLatest: Boolean get() = false
    /** The source's own filters; what's picked is kept in them. */
    suspend fun filters(): FilterList = FilterList()
    suspend fun filtered(query: String, filters: FilterList, offset: Int): List<MangaSummary> = search(query, offset)
    suspend fun search(query: String, offset: Int, tagId: String? = null): List<MangaSummary>
    suspend fun detail(id: String): MangaSummary?
    suspend fun chapters(id: String, refresh: Boolean = false): List<MangaChapter>
    suspend fun pageUrls(chapterId: String): List<MangaPage>
    /** The chapter's own page on its site. */
    suspend fun chapterUrl(chapterId: String): String? = null
    suspend fun tags(): List<MangaTag> = emptyList()
}

val LANGUAGE_NAMES: Map<String, String> = mapOf(
    "all" to "All",
    "multi" to "Multi",
    "en" to "English",
    "ja" to "Japanese",
    "es-la" to "Spanish (LATAM)",
    "es" to "Spanish",
    "pt-br" to "Portuguese (BR)",
    "pt" to "Portuguese",
    "fr" to "French",
    "de" to "German",
    "ru" to "Russian",
    "id" to "Indonesian",
    "it" to "Italian",
    "pl" to "Polish",
    "vi" to "Vietnamese",
    "tr" to "Turkish",
    "ar" to "Arabic",
    "zh" to "Chinese (Simp)",
    "zh-hk" to "Chinese (Trad)",
    "ko" to "Korean",
    "th" to "Thai",
    "uk" to "Ukrainian",
    "hu" to "Hungarian",
    "nl" to "Dutch",
    "fil" to "Filipino",
)

private val LANGUAGE_FLAGS: Map<String, String> = mapOf(
    "en" to "\uD83C\uDDEC\uD83C\uDDE7",
    "ja" to "\uD83C\uDDEF\uD83C\uDDF5",
    "es-la" to "\uD83C\uDDF2\uD83C\uDDFD",
    "es" to "\uD83C\uDDEA\uD83C\uDDF8",
    "pt-br" to "\uD83C\uDDE7\uD83C\uDDF7",
    "pt" to "\uD83C\uDDF5\uD83C\uDDF9",
    "fr" to "\uD83C\uDDEB\uD83C\uDDF7",
    "de" to "\uD83C\uDDE9\uD83C\uDDEA",
    "ru" to "\uD83C\uDDF7\uD83C\uDDFA",
    "id" to "\uD83C\uDDEE\uD83C\uDDE9",
    "it" to "\uD83C\uDDEE\uD83C\uDDF9",
    "pl" to "\uD83C\uDDF5\uD83C\uDDF1",
    "vi" to "\uD83C\uDDFB\uD83C\uDDF3",
    "tr" to "\uD83C\uDDF9\uD83C\uDDF7",
    "ar" to "\uD83C\uDDF8\uD83C\uDDE6",
    "zh" to "\uD83C\uDDE8\uD83C\uDDF3",
    "zh-hk" to "\uD83C\uDDED\uD83C\uDDF0",
    "ko" to "\uD83C\uDDF0\uD83C\uDDF7",
    "th" to "\uD83C\uDDF9\uD83C\uDDED",
    "uk" to "\uD83C\uDDFA\uD83C\uDDE6",
    "hu" to "\uD83C\uDDED\uD83C\uDDFA",
    "nl" to "\uD83C\uDDF3\uD83C\uDDF1",
    "fil" to "\uD83C\uDDF5\uD83C\uDDED",
)

fun languageName(code: String): String {
    val key = code.lowercase(Locale.ROOT)
    LANGUAGE_NAMES[key]?.let { return it }
    val display = runCatching { Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH) }.getOrNull()
    return if (!display.isNullOrBlank() && !display.equals(code, ignoreCase = true)) display else code.uppercase(Locale.ROOT)
}

fun languageFlag(code: String): String =
    LANGUAGE_FLAGS[code.lowercase(Locale.ROOT)] ?: "\uD83C\uDFF3\uFE0F"

data class ChapterLanguageCount(val code: String, val count: Int)

fun chapterLanguages(chapters: List<MangaChapter>): List<ChapterLanguageCount> {
    val counts = LinkedHashMap<String, Int>()
    for (c in chapters) counts[c.language] = (counts[c.language] ?: 0) + 1
    return counts.entries
        .map { ChapterLanguageCount(it.key, it.value) }
        .sortedWith { a, b ->
            when {
                a.code == "en" && b.code != "en" -> -1
                b.code == "en" && a.code != "en" -> 1
                else -> b.count.compareTo(a.count)
            }
        }
}

/*
 * Mirrors PC src/lib/manga/title.ts stripColorTag: a bracket holding only color words plus edition
 * words or numbers goes ("(Color)", "[Full Color]", "（Color）", "(Colored Edition)"), as does an
 * explicit release label after a dash or colon (" - Digital Colored Comics"). The bare word "Color"
 * in a real title stays.
 */
private val COLOR_BRACKETED = Regex("[(\\[{｛【（]\\s*([^)\\]}｝】）]*?)\\s*[)\\]}｝】）]")
private val COLOR_WORDS = setOf("color", "colour", "colored", "coloured", "colorized", "colorised")
private val COLOR_EDITION_WORDS = setOf(
    "official", "full", "complete", "digital", "comics", "fan", "long", "strip", "webtoon",
    "version", "ver", "volume", "vol", "edition",
)
private val COLOR_SUFFIX = Regex(
    "\\s*(?:\\s[-\u2013\u2014]\\s*|:\\s+)(?:digital colou?red comics|official colou?r(?:ed)?|fan colou?red|colou?red edition|long strip official colou?red)\\s*$",
    RegexOption.IGNORE_CASE,
)

private fun isColorQualifier(inner: String): Boolean {
    val tokens = inner.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return false
    var hasColor = false
    for (token in tokens) {
        when {
            token in COLOR_WORDS -> hasColor = true
            token in COLOR_EDITION_WORDS || token.all(Char::isDigit) -> Unit
            else -> return false
        }
    }
    return hasColor
}

fun stripColorTag(title: String): String {
    if (title.isEmpty()) return title
    val stripped = title
        .replace(COLOR_BRACKETED) { if (isColorQualifier(it.groupValues[1])) "" else it.value }
        .replace(COLOR_SUFFIX, "")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([,;:.!?])"), "$1")
        .replace(Regex("[\\s\\-–—]+$"), "")
        .trim()
    return stripped.ifEmpty { title }
}

/** The name as trackers search best: no colour tag, plain apostrophes, no commas (PC manga-match.ts mangaSearchTitle). */
fun mangaSearchTitle(title: String): String = stripColorTag(title)
    .replace(Regex("[\u2018\u2019\u02bc\u2032]"), "'")
    .replace(Regex("[,;]+"), " ")
    .replace(Regex("\\s+"), " ")
    .trim()

/** Mirrors PC src/lib/manga/chapter-identity.ts */
fun chapterNumberKey(chapter: String?): String? {
    val raw = chapter?.lowercase(Locale.ROOT)?.replace(',', '.') ?: return null
    val last = Regex("\\d+(?:\\.\\d+)?").findAll(raw).lastOrNull()?.value ?: return null
    val num = last.toDoubleOrNull() ?: return null
    if (!num.isFinite()) return null
    return if (num % 1.0 == 0.0) num.toLong().toString() else num.toString()
}

fun chapterGroupKey(c: MangaChapter): String {
    val numberKey = chapterNumberKey(c.chapter)
    if (numberKey != null) return "${c.language}|$numberKey"
    val slug = (c.chapter ?: c.title ?: "oneshot").trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    return "${c.language}|$slug"
}

private fun chapterSourceIdFromId(id: String): String {
    val i = id.indexOf("::")
    return if (i == -1) "" else id.substring(0, i)
}

fun resolveReaderChapters(
    chapters: List<MangaChapter>,
    sourceId: String? = null,
    group: String? = null,
): List<MangaChapter> {
    val groups = LinkedHashMap<String, MutableList<MangaChapter>>()
    for (c in chapters) {
        groups.getOrPut(chapterGroupKey(c)) { mutableListOf() }.add(c)
    }
    val picked = ArrayList<MangaChapter>(groups.size)
    for (list in groups.values) {
        var winner = list[0]
        for (c in list) {
            if ((c.publishAt ?: "") > (winner.publishAt ?: "")) {
                winner = c
            }
        }
        val preferred = if (sourceId != null || group != null) {
            list.firstOrNull { c ->
                (sourceId == null || chapterSourceIdFromId(c.id) == sourceId) &&
                    (group == null || c.group == group)
            }
        } else null
        picked.add(preferred ?: winner)
    }
    return picked.sortedWith { a, b ->
        val an = chapterNumberKey(a.chapter ?: a.title)?.toDoubleOrNull()
        val bn = chapterNumberKey(b.chapter ?: b.title)?.toDoubleOrNull()
        when {
            an != null && bn != null -> an.compareTo(bn)
            else -> (a.chapter ?: a.title ?: "").compareTo(b.chapter ?: b.title ?: "")
        }
    }
}

/** A title that opens with its own chapter number: the word for chapter, if any, then the number on its own. */
private val SAID_NUMBER = Regex("""^(?:(chapter|chap|ch|episode|ep|الفصل|فصل|الحلقة|cap[ií]tulo|cap|chapitre|kapitel|capitolo|глава|bölüm|rozdział|chương|第)[\s.:#-]*)?(\d+(?:\.\d+)?)(?![\p{L}\p{N}.%]| *[話话章화])""", RegexOption.IGNORE_CASE)

/** "Vol.01" or "Volume 2 -" ahead of the chapter's own name. */
private val VOLUME_LABEL = Regex("""^(?:volume|vol|tome|المجلد|مجلد)[\s.:#-]*\d+(?:\.\d+)?(?![\p{L}\p{N}.%])[\s,.:|·–—-]*""", RegexOption.IGNORE_CASE)

/** A chapter's name without a volume label that only leads to its number: "Vol.01 Ch.011" is "Ch.011", "Vol. 2" is nothing. */
private fun withoutVolume(title: String, number: Double): String? {
    val rest = title.trim().let { full -> VOLUME_LABEL.find(full)?.let { full.substring(it.range.last + 1) } ?: return title }
    if (rest.isEmpty()) return null
    return if (SAID_NUMBER.find(rest)?.let { it.groupValues[1].isNotEmpty() && it.groupValues[2].toDoubleOrNull() == number } == true) rest else title
}

fun chapterLabel(c: MangaChapter): String {
    val num = c.chapter?.takeIf { it.isNotBlank() }?.let { "Ch. $it" }
    // "Chapter 29", "الفصل 29" or "29" after "Ch. 29" says the number twice: keep only what follows it.
    val number = c.chapter?.trim()?.toDoubleOrNull()
    val title = c.title?.takeIf { it.isNotBlank() }?.let { if (number == null) it else withoutVolume(it, number) }?.let { full ->
        val said = number?.let { n -> SAID_NUMBER.find(full.trim())?.takeIf { it.groupValues[2].toDoubleOrNull() == n } }
            // "3 Years Later" is a title; "3 - Years Later" isn't.
            ?.takeIf { it.groupValues[1].isNotEmpty() || full.trim().substring(it.range.last + 1).trimStart().let { rest -> rest.isEmpty() || rest[0] in "-–—:|·" } }
        if (said == null) full else full.trim().substring(said.range.last + 1).trimStart(' ', '-', '–', '—', ':', '.', '·', '|').takeIf { rest -> rest.any { it.isLetterOrDigit() } }
    }
    return when {
        num != null && title != null && !title.equals(num, ignoreCase = true) -> "$num · $title"
        num != null -> num
        title != null -> title
        else -> "Chapter"
    }
}

/** A label saved before [chapterLabel] stopped repeating the number: "Ch. 55 · 55" is "Ch. 55". */
fun tidyChapterLabel(number: String?, label: String): String {
    val head = "Ch. ${number?.takeIf { it.isNotBlank() } ?: return label} · "
    return if (label.startsWith(head)) chapterLabel(MangaChapter("", chapter = number, title = label.removePrefix(head))) else label
}

/** "Page 7/20", or "Page 7" while the chapter's length isn't known, as after restoring a backup. */
fun mangaPageLabel(page: Int, total: Int): String = if (total > 0) "Page $page/$total" else "Page ${maxOf(1, page)}"

/** Mirrors PC src/lib/manga/search-relevance.ts */
fun mangaSearchScore(item: MangaSummary, query: String): Int {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) return 0
    val title = item.title.lowercase(Locale.ROOT)
    val alt = item.altTitle?.lowercase(Locale.ROOT).orEmpty()
    return when {
        title == q -> 100
        alt == q -> 95
        title.startsWith(q) -> 85
        alt.startsWith(q) -> 75
        title.contains(q) -> 60
        alt.contains(q) -> 50
        else -> {
            val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val matched = tokens.count { title.contains(it) || alt.contains(it) }
            if (tokens.isEmpty()) 0 else (matched * 40) / tokens.size
        }
    }
}

fun rankMangaSearch(items: List<MangaSummary>, query: String): List<MangaSummary> {
    if (query.isBlank()) return items
    return items.sortedByDescending { mangaSearchScore(it, query) }
}

/** Portable title IDs (AniList / MangaUpdates / curated collections) resolved on demand against sources. */
const val PORTABLE_PREFIX = "portable::"

fun isPortableMangaId(id: String): Boolean = id.startsWith(PORTABLE_PREFIX)

fun makePortableMangaId(title: String): String = PORTABLE_PREFIX + title.trim()

fun portableTitleOf(id: String): String = id.removePrefix(PORTABLE_PREFIX)

private val NON_ALNUM_RE = Regex("[^a-z0-9]+")

/** The key [isConfidentTitleMatch] compares: lowercase letters and digits only. */
fun titleMatchKey(s: String): String = stripColorTag(s).lowercase(Locale.ROOT).replace(NON_ALNUM_RE, "")

fun isConfidentTitleMatch(a: String, b: String, alts: List<String> = emptyList()): Boolean {
    val na = titleMatchKey(a)
    if (na.isEmpty()) return false
    if (titleMatchKey(b) == na) return true
    return alts.any { titleMatchKey(it) == na }
}
