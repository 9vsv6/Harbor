package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

/** Mirrors PC tests/episode-span.test.ts verified coverage cases. */
class WatchedCoverageTest {
    private val videos = (1..5).map { Video("tt1:1:$it", season = 1, episode = it) }
    private val meta = Meta("tt1", "series", "Show", videos = videos)

    @Test fun onlyVerifiedPhysicalRangeWidensCoverage() {
        assertEquals(listOf(videos[1]), verifiedWatchedVideos(meta, videos[1].id, null))
        assertEquals(listOf(videos[1]), verifiedWatchedVideos(meta, videos[1].id, FileIdentity(torrentPath = "S01E02.mkv")))
        assertEquals(videos.take(4), verifiedWatchedVideos(meta, videos[1].id, FileIdentity(torrentPath = "S01E01-E04.mkv")))
        assertEquals(listOf(videos[4]), verifiedWatchedVideos(meta, videos[4].id, FileIdentity(torrentPath = "S01E01-E04.mkv")))
    }

    @Test fun invalidRangesMissingEntriesAndContainerNamesCannotWidenCoverage() {
        listOf("S01E04-E01.mkv", "S01E01-S02E04.mkv", "S01E01-E04/S01E02.mkv", "Season 01", "Show.S01E01-E04", "unlabelled.mkv").forEach {
            assertEquals(it, listOf(videos[1]), verifiedWatchedVideos(meta, videos[1].id, FileIdentity(torrentPath = it)))
        }
        assertTrue(verifiedWatchedVideos(meta, "missing", FileIdentity(torrentPath = "S01E01-E04.mkv")).isEmpty())
        assertTrue(verifiedWatchedVideos(null, videos[1].id, FileIdentity(torrentPath = "S01E01-E04.mkv")).isEmpty())
    }

    @Test fun directYoutubeAndLegacyDownloadLabelsHaveNoVerifiedIdentity() {
        listOf(Stream(url = "https://example.invalid/video", behaviorHints = StreamHints(filename = "S01E01-E04.mkv")),
            Stream(ytId = "video", title = "S01E01-E04"), Stream(url = "file:///S01E01-E04.mkv")).forEach {
            assertEquals(listOf(videos[1]), verifiedWatchedVideos(meta, videos[1].id, it.fileIdentity))
        }
    }
}
