package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalEpisodeTest {
    private fun left(at: Long, meta: String = "kitsu:12") = Resume(60_000, 240_000, at, metaId = meta)
    private fun next(id: String, at: Long) = AnimeNext("kitsu:12", "One Piece", videoId = id, episode = 2, finishedAt = at)

    @Test fun `nothing played here gives nothing`() =
        assertNull(localEpisode("kitsu:12", mapOf("kitsu:9:1" to left(5, "kitsu:9")), null))

    @Test fun `the place left last wins over older ones`() =
        assertEquals("kitsu:12:3", localEpisode("kitsu:12", mapOf("kitsu:12:7" to left(10), "kitsu:12:3" to left(20)), null)?.first)

    @Test fun `a finished episode moves on to the next`() =
        assertEquals("kitsu:12:2", localEpisode("kitsu:12", mapOf("kitsu:12:7" to left(10)), next("kitsu:12:2", 30))?.first)

    @Test fun `an episode started after that is the one to resume`() =
        assertEquals("kitsu:12:5", localEpisode("kitsu:12", mapOf("kitsu:12:5" to left(40)), next("kitsu:12:2", 30))?.first)
}
