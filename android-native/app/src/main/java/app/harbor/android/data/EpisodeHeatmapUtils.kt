package app.harbor.android.data

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure helpers behind the episode ratings heatmap (ported from PC
 * `src/views/detail/episode-heatmap-utils.ts` and `episode-runtime-registry.ts`).
 */

data class HeatmapEpisode(
    val season: Int,
    val episode: Int,
    val rating: Double,
)

enum class RatingFilter { All, High, Low }

data class RatingThresholds(
    val low: Double,
    val high: Double,
)

data class ManualWatchedKeys(
    val watched: Set<String>,
    val unwatched: Set<String> = emptySet(),
)

/** One anime episode row: where it is watched (`owner` + provider coordinate) and where IMDb files it. */
data class AnimeWatchedRow(
    val owner: String,
    val season: Int,
    val episode: Int,
    val imdbSeason: Int,
    val imdbEpisode: Int,
    /** True when the provider supplied the IMDb coordinate rather than falling back to its own. */
    val imdbMapped: Boolean = true,
)

data class HeatmapJump(
    val season: Int,
    val episode: Int,
    val nonce: Int,
)

object EpisodeHeatmapUtils {
    const val HEATMAP_JUMP_EXPIRY_MS = 2_500L

    private val hoursRegex = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE)
    private val minutesRegex = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE)
    private val leadingIntRegex = Regex("""^\s*([+-]?\d+)""")
    private val isoDateRegex = Regex("""^(\d{4})-(\d{2})-(\d{2})""")
    private val validTagRegex = Regex("""^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$""")

    // Narrow localized hour/minute units matching Intl.NumberFormat(locale, { style: "unit", unitDisplay: "narrow" }).
    private val narrowUnits = mapOf(
        "en" to ("h" to "m"),
        "ar" to (" س" to " د"),
        "de" to (" Std." to " Min."),
        "es" to ("h" to "min"),
        "fr" to ("h" to "min"),
        "hi" to ("घं" to "मि"),
        "id" to ("j" to "mnt"),
        "it" to ("h" to "min"),
        "ja" to ("時間" to "分"),
        "ko" to ("시간" to "분"),
        "pl" to ("g." to "min"),
        "pt" to ("h" to "min"),
        "ru" to ("ч" to "мин"),
        "tr" to ("sa" to "dk"),
        "vi" to ("g" to "p"),
        "zh" to ("小时" to "分钟"),
    )

    private val datePatterns = mapOf(
        "en-us" to "MM/dd/yyyy",
        "en" to "MM/dd/yyyy",
        "de" to "dd.MM.yyyy",
        "pl" to "dd.MM.yyyy",
        "ru" to "dd.MM.yyyy",
        "tr" to "dd.MM.yyyy",
        "ja" to "yyyy/MM/dd",
        "zh" to "yyyy/MM/dd",
        "ko" to "yyyy.MM.dd",
        "fr" to "dd/MM/yyyy",
        "es" to "dd/MM/yyyy",
        "it" to "dd/MM/yyyy",
        "pt" to "dd/MM/yyyy",
        "id" to "dd/MM/yyyy",
        "vi" to "dd/MM/yyyy",
        "hi" to "dd/MM/yyyy",
        "ar" to "dd/MM/yyyy",
    )

    private fun resolveLocale(locale: String): Locale {
        val clean = locale.trim().replace('_', '-')
        if (!validTagRegex.matches(clean)) return Locale.ENGLISH
        val parsed = Locale.forLanguageTag(clean)
        return if (parsed.language.isNullOrEmpty() || parsed.language == "und") Locale.ENGLISH else parsed
    }

    /** Parses `season:episode` -> rating pairs, dropping malformed entries, then sorts by season and episode. */
    fun parseRatings(ratings: Map<String, Double>): List<HeatmapEpisode> {
        val entries = ArrayList<HeatmapEpisode>(ratings.size)
        for ((coordinate, rating) in ratings) {
            val parts = coordinate.split(':')
            if (parts.size < 2) continue
            val season = parts[0].toIntOrNull() ?: continue
            val episode = parts[1].toIntOrNull() ?: continue
            if (season < 0 || episode < 1 || !rating.isFinite() || rating <= 0.0 || rating > 10.0) continue
            entries.add(HeatmapEpisode(season = season, episode = episode, rating = rating))
        }
        return entries.sortedWith(compareBy<HeatmapEpisode> { it.season }.thenBy { it.episode })
    }

    /** Whole minutes for a runtime given as minutes or as text such as "45", "1h 30m" or "1h30m". */
    fun runtimeMinutes(runtime: Any?): Int? {
        val minutes: Double = when (runtime) {
            is Number -> runtime.toDouble()
            is String -> {
                val hours = hoursRegex.find(runtime)?.groupValues?.get(1)?.toIntOrNull()
                val remainder = minutesRegex.find(runtime)?.groupValues?.get(1)?.toIntOrNull()
                if (hours != null || remainder != null) {
                    ((hours ?: 0) * 60 + (remainder ?: 0)).toDouble()
                } else {
                    leadingIntRegex.find(runtime)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN
                }
            }
            else -> Double.NaN
        }
        if (!minutes.isFinite() || minutes <= 0.0) return null
        return minutes.roundToInt()
    }

    /** "45m", "1h" or "1h 30m", with the hour and minute units written in the UI language. */
    fun formatRuntime(runtime: Any?, locale: String = "en"): String? {
        val minutes = runtimeMinutes(runtime) ?: return null
        val lang = resolveLocale(locale).language.lowercase(Locale.ROOT)
        val (hourUnit, minuteUnit) = narrowUnits[lang] ?: narrowUnits.getValue("en")
        val hours = minutes / 60
        val remainder = minutes % 60
        if (hours == 0) return "$minutes$minuteUnit"
        if (remainder == 0) return "$hours$hourUnit"
        return "$hours$hourUnit $remainder$minuteUnit"
    }

    fun firstKnownRuntime(vararg candidates: Any?): Any? =
        candidates.firstOrNull { runtimeMinutes(it) != null }

    /** The 25th and 75th percentile of the ratings; they drive the "low" and "high" filters. */
    fun ratingThresholds(ratings: List<Double>): RatingThresholds {
        if (ratings.isEmpty()) return RatingThresholds(low = 0.0, high = 10.0)
        val sorted = ratings.sorted()
        val lowIndex = floor((sorted.size - 1) * 0.25).toInt().coerceIn(0, sorted.lastIndex)
        val highIndex = ceil((sorted.size - 1) * 0.75).toInt().coerceIn(0, sorted.lastIndex)
        return RatingThresholds(low = sorted[lowIndex], high = sorted[highIndex])
    }

    fun meetsRatingFilter(rating: Double, filter: RatingFilter, thresholds: RatingThresholds): Boolean =
        when (filter) {
            RatingFilter.High -> rating >= thresholds.high
            RatingFilter.Low -> rating <= thresholds.low
            RatingFilter.All -> true
        }

    private fun keyState(keys: ManualWatchedKeys?, key: String): Boolean? {
        if (keys == null) return null
        if (key in keys.unwatched) return false
        return if (key in keys.watched) true else null
    }

    /**
     * Watched anime episodes in IMDb numbering, which is what the heatmap cells use.
     *
     * Marking a row writes its provider key, its IMDb key and a compatibility `1:<number>` key.
     * Reading every raw key would light IMDb season 1 for a watched episode of a later season, so
     * each row is checked on its own provider key (then its explicit IMDb key) and reported under
     * its IMDb key.
     */
    fun animeWatchedImdbKeys(
        rows: List<AnimeWatchedRow>,
        manualByOwner: Map<String, ManualWatchedKeys>,
    ): Set<String> {
        val watched = LinkedHashSet<String>()
        for (row in rows) {
            val keys = manualByOwner[row.owner]
            val imdbKey = "${row.imdbSeason}:${row.imdbEpisode}"
            val state = keyState(keys, "${row.season}:${row.episode}")
                ?: if (row.imdbMapped) keyState(keys, imdbKey) else null
            if (state == true) watched.add(imdbKey)
        }
        return watched
    }

    /** One decimal in the UI language's separator. Digits stay Latin like the rest of Harbor's UI. */
    fun formatRating(rating: Double, locale: String = "en"): String {
        val resolved = resolveLocale(locale)
        val symbols = DecimalFormatSymbols.getInstance(resolved).apply { zeroDigit = '0' }
        val format = DecimalFormat("0.0", symbols)
        return format.format(rating)
    }

    /** A numeric day/month/year in the UI language. ISO dates are read as calendar dates, not instants. */
    fun formatReleaseDate(released: String?, locale: String = "en"): String? {
        if (released.isNullOrEmpty()) return null
        val iso = isoDateRegex.find(released)
        val date = if (iso != null) {
            runCatching {
                LocalDate.of(
                    iso.groupValues[1].toInt(),
                    iso.groupValues[2].toInt(),
                    iso.groupValues[3].toInt(),
                )
            }.getOrNull()
        } else {
            runCatching { Instant.parse(released).atZone(ZoneOffset.UTC).toLocalDate() }.getOrNull()
        } ?: return released
        val resolved = resolveLocale(locale)
        val tag = resolved.toLanguageTag().lowercase(Locale.ROOT)
        val pattern = datePatterns[tag] ?: datePatterns[resolved.language.lowercase(Locale.ROOT)] ?: "MM/dd/yyyy"
        return date.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    /**
     * Keeps a number, date or sign together in left-to-right order inside right-to-left text, so
     * "08/08/2011" or "8.5-" is not reshuffled by the surrounding Arabic.
     */
    fun isolateLtr(text: String?): String? =
        if (text.isNullOrEmpty()) text else "\u2066$text\u2069"

    /** Addresses one IMDb coordinate (mirrors PC `episode-heatmap-jump.ts`). */
    fun heatmapTargetSelector(season: Int, episode: Int): String =
        """[data-heatmap-season="$season"][data-heatmap-episode="$episode"]"""
}

/**
 * In-memory runtime cache for the episode heatmap (mirrors PC `episode-runtime-registry.ts`),
 * keeping the most recent 24 titles keyed by `season:episode`.
 */
object EpisodeRuntimeRegistry {
    private const val MAX_SCOPES = 24
    private val runtimesByScope = LinkedHashMap<String, MutableMap<String, Int>>(MAX_SCOPES, 0.75f, true)

    @Synchronized
    fun remember(scope: String, runtimes: Map<String, Int>) {
        if (runtimes.isEmpty()) return
        val map = runtimesByScope.getOrPut(scope) { HashMap() }
        for ((key, value) in runtimes) {
            if (value > 0) map[key] = value
        }
        while (runtimesByScope.size > MAX_SCOPES) {
            val eldest = runtimesByScope.keys.firstOrNull() ?: break
            runtimesByScope.remove(eldest)
        }
    }

    @Synchronized
    fun get(scope: String, season: Int, episode: Int): Int? =
        runtimesByScope[scope]?.get("$season:$episode")

    @Synchronized
    fun hasSeason(scope: String, season: Int): Boolean {
        val map = runtimesByScope[scope] ?: return false
        val prefix = "$season:"
        return map.keys.any { it.startsWith(prefix) }
    }
}
