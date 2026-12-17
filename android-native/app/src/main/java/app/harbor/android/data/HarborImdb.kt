package app.harbor.android.data

import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * Harbor's own IMDb ratings service (PC lib/providers/harbor-imdb.ts), the first source PC's cards,
 * detail pages, and episode heatmaps read IMDb scores from.
 */
object HarborImdb {
    private const val BASE = "https://harborcommunity.site/api/imdb"
    private const val IMDBAPI_BASE = "https://api.imdbapi.dev/titles"
    private val ttRegex = Regex("""^tt\d+$""")
    private val titles = SharedRequests<String, String>(max = 1024, ttlMs = 6 * 60 * 60_000L, cancelWhenUnused = true)
    private val episodeRatings = SharedRequests<String, Map<String, Double>>(max = 200, ttlMs = 60 * 60_000L, cancelWhenUnused = true)
    private val episodeRuntimesCache = SharedRequests<String, Map<String, Int>>(max = 24, ttlMs = 60 * 60_000L, cancelWhenUnused = true)

    /** The title's IMDb rating as "8.4", or null when Harbor has none. */
    suspend fun title(tt: String): String? {
        if (!ttRegex.matches(tt)) return null
        return titles.get(tt) {
            cardScoreSlots.withPermit {
                runCatching {
                    Net.json.parseToJsonElement(Net.get("$BASE/title/$tt")).jsonObject["rating"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()?.toDoubleOrNull()?.takeIf { it > 0 && it <= 10 }?.let { String.format(java.util.Locale.US, "%.1f", it) }
            }
        }
    }

    /** Per-episode IMDb ratings keyed by `season:episode` (PC `harborImdbEpisodes`). */
    suspend fun episodes(seriesTt: String): Map<String, Double> {
        if (!ttRegex.matches(seriesTt)) return emptyMap()
        return episodeRatings.get(seriesTt) {
            runCatching {
                val obj = Net.json.parseToJsonElement(Net.get("$BASE/episodes/$seriesTt")).jsonObject["ratings"]?.jsonObject
                    ?: return@runCatching null
                buildMap {
                    for ((key, value) in obj) {
                        val rating = value.jsonPrimitive.doubleOrNull ?: value.jsonPrimitive.contentOrNull?.toDoubleOrNull()
                        if (rating != null && rating.isFinite() && rating > 0.0 && rating <= 10.0) put(key, rating)
                    }
                }.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }.orEmpty()
    }

    /** Episode runtimes in whole minutes from imdbapi.dev, keyed by `season:episode` (PC `imdbapiEpisodeRuntimes`). */
    suspend fun episodeRuntimes(imdbId: String): Map<String, Int> {
        if (!ttRegex.matches(imdbId)) return emptyMap()
        return episodeRuntimesCache.get(imdbId) {
            runCatching {
                val list = Net.json.parseToJsonElement(Net.get("$IMDBAPI_BASE/$imdbId/episodes")).jsonObject["episodes"]?.jsonArray
                    ?: return@runCatching null
                buildMap {
                    for (entry in list) {
                        val ep = entry.jsonObject
                        val season = ep["season"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            ?: ep["season"]?.jsonPrimitive?.intOrNull ?: continue
                        val number = ep["episodeNumber"]?.jsonPrimitive?.intOrNull ?: continue
                        val seconds = ep["runtimeSeconds"]?.jsonPrimitive?.intOrNull ?: continue
                        val minutes = (seconds / 60.0).roundToInt()
                        if (season >= 0 && number > 0 && minutes > 0) put("$season:$number", minutes)
                    }
                }.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }.orEmpty()
    }
}
