package app.harbor.android.data

import kotlinx.coroutines.CancellationException

/**
 * The picture of the episode a Continue watching card is on (PC's cwPreferEpisodeStill in
 * continue-card.tsx). Only an episode you're partway through has one here: the next one's could give
 * something away, so an "Up next" card keeps the title's own.
 */
object CwEpisodeStill {
    private val found = SharedRequests<String, List<String>>(max = 128, ttlMs = 12 * 60 * 60_000L)

    /** What the card's episode is kept under, or null for a film and for an episode not started. */
    internal fun key(item: CwItem): String? =
        if (item.upNext || item.caughtUp || item.episode == null || item.meta.type == "movie") null
        else "${item.meta.id}|${item.videoId}|${item.season}|${item.episode}"

    /** Which episode of which Kitsu title it is: by its video, else by the title's own id. */
    internal fun kitsu(item: CwItem): Pair<String, Int>? = AnimeEpisodeArt.kitsuEpisode(item.videoId)
        ?: item.meta.id.split(':').takeIf { it.size == 2 && it[0] == "kitsu" && it[1].isNotEmpty() && it[1].all(Char::isDigit) }
            ?.let { parts -> item.episode?.let { parts[1] to it } }

    fun cached(item: CwItem): List<String>? = key(item)?.let(found::cached)

    /** Its pictures, best first; one that doesn't load gives way to the next. */
    suspend fun load(repo: Repository, item: CwItem): List<String> {
        val key = key(item) ?: return emptyList()
        return found.get(key) {
            val anime = kitsu(item)
            val first = if (anime != null) quietly { AnimeEpisodeArt.stills(anime.first)?.get(anime.second) } else quietly { tmdb(repo, item) }
            // The addon is only asked when that has none: it means reading the whole series.
            val second = if (first == null) quietly {
                AddonClient.meta(repo.metaAddons(), item.meta.type, item.meta.id)?.videos
                    ?.firstOrNull { it.id == item.videoId || (it.season == item.season && it.episode == item.episode) }?.thumbnail
            } else null
            listOfNotNull(first, second).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
        }.orEmpty()
    }

    private suspend fun tmdb(repo: Repository, item: CwItem): String? {
        val key = repo.tmdbKey.value ?: return null
        val season = item.season ?: return null
        val id = item.meta.id
        if (!id.startsWith("tt") && !id.startsWith("tmdb:")) return null
        val show = Tmdb.details(key, id, "series")?.tmdbId ?: return null
        // As PC: the larger one, for a card this wide.
        return Tmdb.libraryEpisodeVideo(key, show, season, item.episode ?: return null)?.thumbnail?.replace("/t/p/w500/", "/t/p/w780/")
    }

    private suspend fun quietly(read: suspend () -> String?): String? =
        try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}
