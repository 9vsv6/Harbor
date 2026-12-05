package app.harbor.android.data

import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Harbor's own IMDb ratings service (PC lib/providers/harbor-imdb.ts harborImdbTitle), the first
 * source PC's cards and detail pages read an IMDb score from.
 */
object HarborImdb {
    private const val BASE = "https://harborcommunity.site/api/imdb"
    private val titles = SharedRequests<String, String>(max = 1024, ttlMs = 6 * 60 * 60_000L, cancelWhenUnused = true)

    /** The title's IMDb rating as "8.4", or null when Harbor has none. */
    suspend fun title(tt: String): String? {
        if (!Regex("""^tt\d+$""").matches(tt)) return null
        return titles.get(tt) {
            cardScoreSlots.withPermit {
                runCatching {
                    Net.json.parseToJsonElement(Net.get("$BASE/title/$tt")).jsonObject["rating"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()?.toDoubleOrNull()?.takeIf { it > 0 && it <= 10 }?.let { String.format(java.util.Locale.US, "%.1f", it) }
            }
        }
    }
}
