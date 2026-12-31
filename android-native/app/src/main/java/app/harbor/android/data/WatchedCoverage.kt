package app.harbor.android.data

/** Mirrors PC src/lib/streams/episode-file.ts playbackEpisodeSpan. Missing metadata never widens coverage. */
fun verifiedWatchedVideos(meta: Meta?, videoId: String, identity: FileIdentity?): List<Video> {
    val videos = meta?.videos.orEmpty()
    val current = videos.firstOrNull { it.id == videoId } ?: return emptyList()
    val season = current.season ?: return listOf(current)
    val episode = current.episode ?: return listOf(current)
    val span = EpisodeSpans.coverage(EpisodeSpan(season, episode), identity)
    return videos.filter { it.season == season && it.episode?.let { number -> number in span.episode..span.episodeEnd } == true }
}
