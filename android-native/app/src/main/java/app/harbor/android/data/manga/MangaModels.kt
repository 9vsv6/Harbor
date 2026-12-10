// Mirrors PC src/lib/manga/model.ts, src/lib/manga/types.ts, src/lib/manga/chapter-identity.ts,
// src/lib/manga/search-relevance.ts, and src/lib/manga/title.ts.
package app.harbor.android.data.manga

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
    suspend fun search(query: String, offset: Int, tagId: String? = null): List<MangaSummary>
    suspend fun detail(id: String): MangaSummary?
    suspend fun chapters(id: String, refresh: Boolean = false): List<MangaChapter>
    suspend fun pageUrls(chapterId: String): List<MangaPage>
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

/** Mirrors PC src/lib/manga/title.ts stripColorTag */
private val COLOR_TAG_RE = Regex("\\s*[(\\[](?:digital\\s+)?colou?r(?:ed)?(?:\\s+edition)?[)\\]]", RegexOption.IGNORE_CASE)

fun stripColorTag(title: String): String = title.replace(COLOR_TAG_RE, "").trim()

/** Mirrors PC src/lib/manga/chapter-identity.ts */
fun chapterNumberKey(chapter: String?): String? {
    val raw = chapter?.trim() ?: return null
    val num = Regex("\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull() ?: return null
    return if (num % 1.0 == 0.0) num.toLong().toString() else num.toString()
}

fun chapterLabel(c: MangaChapter): String {
    val num = c.chapter?.takeIf { it.isNotBlank() }?.let { "Ch. $it" }
    val title = c.title?.takeIf { it.isNotBlank() }
    return when {
        num != null && title != null && !title.equals(num, ignoreCase = true) -> "$num · $title"
        num != null -> num
        title != null -> title
        else -> "Chapter"
    }
}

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
