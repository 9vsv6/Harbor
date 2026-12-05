package app.harbor.android.data

import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Episode stills for Kitsu anime from AniZip (TVDB screencaps), as PC's anime episode list merges
 * them. The Kitsu addon points a new season's stills at metahub, which often has none yet (404), so
 * an episode whose own image fails falls back to these.
 */
object AnimeEpisodeArt {
    private val stills = SharedRequests<String, Map<Int, String>>(max = 64, ttlMs = 12 * 60 * 60_000L)

    /** The series' Kitsu id and the episode number in it, from a Kitsu video id ("kitsu:48293:15"). */
    fun kitsuEpisode(videoId: String): Pair<String, Int>? {
        val parts = videoId.split(':')
        if (parts.size < 3 || parts[0] != "kitsu") return null
        val episode = parts.last().toIntOrNull() ?: return null
        return parts[1].takeIf { it.all(Char::isDigit) }?.let { it to episode }
    }

    fun cached(kitsuId: String): Map<Int, String>? = stills.cached(kitsuId)

    /** Episode number → still, or null when AniZip has nothing for the title. */
    suspend fun stills(kitsuId: String): Map<Int, String>? = stills.get(kitsuId) {
        val episodes = Net.parseObject(Net.get("https://api.ani.zip/mappings?kitsu_id=$kitsuId", maxBytes = 3_000_000))["episodes"]
            ?.let { runCatching { it.jsonObject }.getOrNull() } ?: return@get null
        episodes.mapNotNull { (key, value) ->
            val number = key.toIntOrNull() ?: return@mapNotNull null
            val image = runCatching { value.jsonObject["image"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            number to image
        }.toMap().takeIf { it.isNotEmpty() }
    }
}
