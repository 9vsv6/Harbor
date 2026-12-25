package app.harbor.android.data

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * Per-profile custom portrait posters picked from TMDB (PC lib/title-poster.ts + poster-picker.tsx).
 * Pure helpers stay free of Android/OkHttp dependencies so JVM unit tests run directly.
 */
object TitlePosters {
    const val MAX_ENTRIES = 500
    const val MAX_PICKER_POSTERS = 60
    const val TMDB_IMAGES = "https://image.tmdb.org/t/p"

    data class RawPoster(
        val filePath: String,
        val language: String?,
        val voteAverage: Double = 0.0,
        val voteCount: Int = 0,
    )

    data class PosterOption(
        val filePath: String,
        val previewUrl: String,
        val language: String?,
    )

    sealed class PosterPickerLoad {
        data object NoMatch : PosterPickerLoad()
        data object Error : PosterPickerLoad()
        data class Loaded(val posters: List<PosterOption>, val aliases: List<String>) : PosterPickerLoad()
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val imdbPattern = Regex("""^tt\d+$""")
    private val pathPattern = Regex("""^/[A-Za-z0-9._-]+\.(?:jpg|jpeg|png|webp)$""", RegexOption.IGNORE_CASE)
    private val animePrefixes = setOf("kitsu", "mal", "anilist", "anidb")

    fun isAnimeId(metaId: String): Boolean = metaId.substringBefore(':') in animePrefixes

    /** Normalizes episode-scoped and `tmdb:tv:` ids to one stable key per title. */
    fun normalizeTitleId(metaId: String): String {
        val trimmed = metaId.trim()
        if (trimmed.isEmpty()) return ""
        val parts = trimmed.split(':')
        val first = parts.first()
        return when {
            imdbPattern.matches(first) -> first
            first in animePrefixes && parts.size >= 2 && parts[1].isNotEmpty() -> "$first:${parts[1]}"
            first == "tmdb" && parts.size >= 3 && parts[1] in setOf("movie", "series", "tv") && parts[2].isNotEmpty() ->
                "tmdb:${if (parts[1] == "movie") "movie" else "series"}:${parts[2]}"
            else -> trimmed
        }
    }

    /** Only clean TMDB image paths (e.g. "/abc123.jpg") are stored and turned into URLs. */
    fun isValidPath(path: String?): Boolean =
        path != null && ".." !in path && pathPattern.matches(path)

    fun urlFor(path: String?, size: String = "w342"): String? =
        if (isValidPath(path)) "$TMDB_IMAGES/$size$path" else null

    fun resolvePath(store: Map<String, String>, metaId: String, altId: String? = null): String? {
        if (store.isEmpty()) return null
        val primary = normalizeTitleId(metaId)
        val direct = primary.takeIf { it.isNotEmpty() }?.let { store[it] }?.takeIf(::isValidPath)
        if (direct != null) return direct
        if (!isAnimeId(metaId) && !altId.isNullOrBlank()) {
            val alt = normalizeTitleId(altId)
            if (alt.isNotEmpty()) return store[alt]?.takeIf(::isValidPath)
        }
        return null
    }

    fun resolveUrl(store: Map<String, String>, metaId: String, altId: String? = null, size: String = "w342"): String? =
        urlFor(resolvePath(store, metaId, altId), size)

    /**
     * Sets or clears a title's poster path, refreshing recency and capping at [maxEntries].
     * Non-anime titles also update their 1-to-1 IMDb/TMDB alias so Home (TMDB) and Detail/Library (IMDb) stay in sync.
     */
    fun update(
        store: Map<String, String>,
        metaId: String,
        path: String?,
        aliases: Collection<String> = emptyList(),
        maxEntries: Int = MAX_ENTRIES,
    ): Map<String, String> {
        val primary = normalizeTitleId(metaId)
        if (primary.isEmpty()) return store
        val keys = buildList {
            add(primary)
            if (!isAnimeId(metaId)) {
                aliases.map(::normalizeTitleId).filter { it.isNotEmpty() && !isAnimeId(it) }.forEach { add(it) }
            }
        }.distinct()
        val keySet = keys.toSet()
        if (path == null) {
            if (keys.none { it in store }) return store
            return LinkedHashMap(store.filterKeys { it !in keySet })
        }
        if (!isValidPath(path)) return store
        val out = LinkedHashMap<String, String>(store.size + keys.size)
        for ((k, v) in store) {
            if (k !in keySet && isValidPath(v)) out[k] = v
        }
        for (k in keys) out[k] = path
        if (out.size <= maxEntries) return out
        return out.entries.toList().takeLast(maxEntries).associateTo(LinkedHashMap(maxEntries)) { it.key to it.value }
    }

    fun encode(store: Map<String, String>): String =
        json.encodeToString(mapSerializer, store)

    fun decode(raw: String?, maxEntries: Int = MAX_ENTRIES): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val parsed = runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull() ?: return emptyMap()
        val cleaned = LinkedHashMap<String, String>()
        for ((k, v) in parsed) {
            val key = normalizeTitleId(k)
            if (key.isNotEmpty() && isValidPath(v)) cleaned[key] = v
        }
        if (cleaned.size <= maxEntries) return cleaned
        return cleaned.entries.toList().takeLast(maxEntries).associateTo(LinkedHashMap(maxEntries)) { it.key to it.value }
    }

    fun normalizeLang(raw: String?): String? {
        val clean = raw?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_') ?: return null
        if (clean.isEmpty() || clean == "null" || clean == "xx" || clean == "und") return null
        return clean
    }

    /**
     * Language priority for the poster grid: the user's poster language, the title's original language,
     * English, then textless (`null`), without duplicates.
     */
    fun languagePriority(
        settings: AppSettings,
        originalLanguage: String?,
        deviceLanguage: String = Locale.getDefault().language,
    ): List<String?> {
        val orig = normalizeLang(originalLanguage)
        val out = ArrayList<String?>(4)
        fun add(lang: String?) {
            if (lang !in out) out += lang
        }
        when (settings.imageLanguage.trim().lowercase(Locale.ROOT)) {
            "null" -> {
                add(null)
                orig?.let(::add)
                add("en")
            }
            "original" -> {
                orig?.let(::add)
                add("en")
                add(null)
            }
            else -> {
                normalizeLang(PosterService.language(settings, deviceLanguage))?.let(::add)
                orig?.let(::add)
                add("en")
                add(null)
            }
        }
        return out
    }

    fun includeImageLanguageParam(order: List<String?>): String =
        order.joinToString(",") { it ?: "null" }

    /**
     * Filters posters to [order], removes duplicates by file path, sorts by language rank then TMDB score,
     * and caps at [cap]. If [currentPath] is valid and already chosen, keeps it visible in non-empty results.
     */
    fun rankPosters(
        posters: List<RawPoster>,
        order: List<String?>,
        currentPath: String? = null,
        cap: Int = MAX_PICKER_POSTERS,
    ): List<PosterOption> {
        if (cap <= 0) return emptyList()
        val rankByLang = order.withIndex().associate { (index, lang) -> lang to index }
        val bestByPath = LinkedHashMap<String, Pair<Int, RawPoster>>()
        for (raw in posters) {
            if (!isValidPath(raw.filePath)) continue
            val lang = normalizeLang(raw.language)
            val rank = rankByLang[lang] ?: continue
            val normalized = raw.copy(language = lang)
            val existing = bestByPath[raw.filePath]
            if (existing == null ||
                rank < existing.first ||
                (rank == existing.first && (normalized.voteAverage > existing.second.voteAverage ||
                    (normalized.voteAverage == existing.second.voteAverage && normalized.voteCount > existing.second.voteCount)))
            ) {
                bestByPath[raw.filePath] = rank to normalized
            }
        }
        val sorted = bestByPath.values
            .sortedWith(
                compareBy<Pair<Int, RawPoster>> { it.first }
                    .thenByDescending { it.second.voteAverage }
                    .thenByDescending { it.second.voteCount }
                    .thenBy { it.second.filePath },
            )
            .map { (_, raw) -> PosterOption(raw.filePath, urlFor(raw.filePath)!!, raw.language) }
        val capped = sorted.take(cap)
        if (capped.isEmpty() || currentPath == null || !isValidPath(currentPath) || capped.any { it.filePath == currentPath }) {
            return capped
        }
        val existingCurrent = sorted.firstOrNull { it.filePath == currentPath }
            ?: PosterOption(currentPath, urlFor(currentPath)!!, null)
        return capped.take((cap - 1).coerceAtLeast(0)) + existingCurrent
    }
}
