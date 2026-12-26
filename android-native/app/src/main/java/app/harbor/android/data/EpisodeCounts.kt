package app.harbor.android.data

import java.util.concurrent.ConcurrentHashMap

/**
 * How many episodes each season of a show has, noted from the titles' metadata, so an episode can be
 * found in files numbered across the whole show: S2E75 of a show whose first season has 58 is 133
 * (PC src/lib/episode-absolute.ts).
 */
object EpisodeCounts {
    private val counts = ConcurrentHashMap<String, Map<Int, Int>>()

    fun note(id: String, videos: List<Video>?) {
        val seasons = videos.orEmpty().mapNotNull { it.season }.groupingBy { it }.eachCount()
        if (!id.startsWith("tt") || seasons.isEmpty()) return
        if (counts.size >= 200) counts.clear()
        counts[id] = seasons
    }

    fun knows(videoId: String): Boolean = counts.containsKey(videoId.substringBefore(':'))

    /** The episode's number counted through the seasons before it; null for specials and shows not noted. */
    fun absolute(videoId: String): Int? {
        val (id, season, episode) = parts(videoId) ?: return null
        return absolute(counts[id] ?: return null, season, episode)
    }

    /** Whether [videoId] is an IMDb episode whose number in the show depends on earlier seasons. */
    fun needed(videoId: String): Boolean = (parts(videoId)?.second ?: 0) > 1

    private fun parts(videoId: String): Triple<String, Int, Int>? {
        val parts = videoId.split(':')
        if (parts.size != 3 || !parts[0].startsWith("tt")) return null
        return Triple(parts[0], parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
    }

    internal fun absolute(seasons: Map<Int, Int>, season: Int, episode: Int): Int? {
        if (season < 1 || episode < 1 || season !in seasons) return null
        return (1 until season).sumOf { seasons[it] ?: return null } + episode
    }
}
