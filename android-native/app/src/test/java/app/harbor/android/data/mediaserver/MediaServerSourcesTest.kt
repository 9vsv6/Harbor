package app.harbor.android.data.mediaserver

import app.harbor.android.data.Ranking
import app.harbor.android.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServerSourcesTest {
    private fun connection(
        id: String = "conn-1",
        provider: MediaServerProvider = MediaServerProvider.Jellyfin,
        name: String = "Living Room",
        enabled: Boolean = true,
        enabledLibraryIds: List<String>? = null,
    ) = MediaServerConnection(
        id = id,
        profileId = "main",
        provider = provider,
        name = name,
        origin = "http://192.168.1.10:8096",
        userId = "user-1",
        enabled = enabled,
        enabledLibraryIds = enabledLibraryIds,
    )

    private fun version(
        id: String = "ver-1",
        name: String? = null,
        filename: String? = "File.mkv",
        resolution: String? = "1080p",
        width: Int? = null,
        height: Int? = null,
        hdr: String? = null,
        videoCodec: String? = "hevc",
        audioCodec: String? = "eac3",
        sizeBytes: Long? = 2_000_000_000L,
        edition: String? = null,
        season: Int? = null,
        episode: Int? = null,
        episodeEnd: Int? = null,
    ) = MediaServerVersion(
        id = id,
        name = name,
        filename = filename,
        season = season,
        episode = episode,
        episodeEnd = episodeEnd,
        videoCodec = videoCodec,
        audioCodec = audioCodec,
        resolution = resolution,
        width = width,
        height = height,
        hdr = hdr,
        sizeBytes = sizeBytes,
        edition = edition,
    )

    private fun movie(
        id: String = "mov-1",
        connectionId: String = "conn-1",
        libraryId: String = "lib-movies",
        title: String = "The Matrix",
        imdbId: String? = null,
        tmdbId: Int? = null,
        versions: List<MediaServerVersion> = listOf(version()),
    ) = MediaServerItem(
        id = id,
        connectionId = connectionId,
        libraryId = libraryId,
        kind = MediaKind.Movie,
        title = title,
        identity = MediaIdentity(imdbId = imdbId, tmdbId = tmdbId),
        versions = versions,
    )

    private fun series(
        id: String = "ser-1",
        connectionId: String = "conn-1",
        libraryId: String = "lib-tv",
        title: String = "Breaking Bad",
        imdbId: String? = null,
        tmdbId: Int? = null,
    ) = MediaServerItem(
        id = id,
        connectionId = connectionId,
        libraryId = libraryId,
        kind = MediaKind.Series,
        title = title,
        identity = MediaIdentity(imdbId = imdbId, tmdbId = tmdbId),
    )

    private fun episode(
        id: String = "ep-1",
        connectionId: String = "conn-1",
        libraryId: String = "lib-tv",
        parentId: String? = "ser-1",
        title: String = "Cat's in the Bag...",
        imdbId: String? = null,
        tmdbId: Int? = null,
        season: Int? = 1,
        episode: Int? = 2,
        episodeEnd: Int? = null,
        versions: List<MediaServerVersion> = listOf(version(filename = "Breaking.Bad.S01E02.mkv")),
    ) = MediaServerItem(
        id = id,
        connectionId = connectionId,
        libraryId = libraryId,
        parentId = parentId,
        kind = MediaKind.Episode,
        title = title,
        identity = MediaIdentity(
            imdbId = imdbId,
            tmdbId = tmdbId,
            season = season,
            episode = episode,
            episodeEnd = episodeEnd,
        ),
        versions = versions,
    )

    @Test
    fun matchesMovieByImdbAndTmdbIdFormats() {
        val conn = connection()
        val byImdb = movie(id = "m-imdb", imdbId = "TT0133093")
        val byTmdb = movie(id = "m-tmdb", tmdbId = 603)
        val unrelated = movie(id = "m-other", title = "The Matrix", imdbId = "tt9999999")
        val tvSameTmdb = series(id = "s-same", tmdbId = 603)
        val items = listOf(byImdb, byTmdb, unrelated, tvSameTmdb)

        assertEquals(
            listOf("m-imdb"),
            MediaServerSources.match(items, listOf(conn), "movie", "tt0133093", "tt0133093").map { it.item.id },
        )
        assertEquals(
            listOf("m-tmdb"),
            MediaServerSources.match(items, listOf(conn), "movie", "tmdb:movie:603", "tmdb:movie:603").map { it.item.id },
        )
        assertEquals(
            listOf("m-tmdb"),
            MediaServerSources.match(items, listOf(conn), "movie", "tmdb:603", "tmdb:603").map { it.item.id },
        )
        assertEquals(
            setOf("m-imdb", "m-tmdb"),
            MediaServerSources.match(items, listOf(conn), "movie", "tt0133093", "tt0133093", tmdbId = 603).map { it.item.id }.toSet(),
        )
        assertTrue(MediaServerSources.match(items, listOf(conn), "movie", "tmdb:tv:603", "tmdb:tv:603").isEmpty())
    }

    @Test
    fun neverMatchesMovieOrSeriesByTitleAlone() {
        val conn = connection()
        val unmatchedMovie = movie(title = "The Matrix")
        val unmatchedSeries = series(title = "Breaking Bad")
        val unmatchedEpisode = episode(parentId = unmatchedSeries.id, title = "Pilot", season = 1, episode = 1)

        assertTrue(
            MediaServerSources.match(
                listOf(unmatchedMovie),
                listOf(conn),
                "movie",
                "The Matrix",
                "The Matrix",
            ).isEmpty(),
        )
        assertTrue(
            MediaServerSources.match(
                listOf(unmatchedSeries, unmatchedEpisode),
                listOf(conn),
                "series",
                "Breaking Bad",
                "Breaking Bad:1:1",
            ).isEmpty(),
        )
    }

    @Test
    fun matchesSeriesViaParentAndSupportsAllSeriesVideoIdFormats() {
        val conn = connection()
        val show = series(id = "ser-1", imdbId = "tt0903747", tmdbId = 1396)
        val ep12 = episode(id = "ep-1-2", parentId = "ser-1", imdbId = "tt1054724", season = 1, episode = 2)
        val ep22 = episode(id = "ep-2-2", parentId = "ser-1", season = 2, episode = 2)
        val ep13 = episode(id = "ep-1-3", parentId = "ser-1", season = 1, episode = 3)
        val items = listOf(show, ep12, ep22, ep13)

        assertEquals(
            listOf("ep-1-2"),
            MediaServerSources.match(items, listOf(conn), "series", "tt0903747", "tt0903747:1:2").map { it.item.id },
        )
        assertEquals(
            listOf("ep-1-2"),
            MediaServerSources.match(items, listOf(conn), "series", "tmdb:tv:1396", "tmdb:tv:1396:1:2").map { it.item.id },
        )
        assertEquals(
            listOf("ep-1-2"),
            MediaServerSources.match(items, listOf(conn), "series", "tmdb:1396", "tmdb:1396:1:2").map { it.item.id },
        )
        // Never returns an episode from another season when the requested season is absent.
        assertTrue(
            MediaServerSources.match(items, listOf(conn), "series", "tt0903747", "tt0903747:3:2").isEmpty(),
        )
        // Rejects malformed videoIds without explicit season and episode.
        assertTrue(MediaServerSources.match(items, listOf(conn), "series", "tt0903747", "tt0903747").isEmpty())
        assertTrue(MediaServerSources.match(items, listOf(conn), "series", "tmdb:1396", "tmdb:1396:1").isEmpty())
        assertTrue(MediaServerSources.match(items, listOf(conn), "series", "kitsu:1396", "kitsu:1396:2", imdbId = "tt0903747").isEmpty())
    }

    @Test
    fun episodeOwnImdbIdIsIgnoredWhenParentSeriesExistsAndUsedWhenAbsent() {
        val conn1 = connection(id = "conn-1")
        val conn2 = connection(id = "conn-2")
        val otherShow = series(id = "ser-1", connectionId = "conn-1", imdbId = "tt9999999")
        // Episode carries an episode-level IMDb id that happens to equal the queried show id.
        val childWithEpImdb = episode(
            id = "ep-child",
            connectionId = "conn-1",
            parentId = "ser-1",
            imdbId = "tt0903747",
            season = 1,
            episode = 2,
        )
        // Orphan episode on conn-2 has no Series item with that parentId on conn-2.
        val orphanEpisode = episode(
            id = "ep-orphan",
            connectionId = "conn-2",
            parentId = "ser-missing",
            imdbId = "tt0903747",
            season = 1,
            episode = 2,
        )
        // Episode on conn-2 sharing raw parentId "ser-1" must NOT inherit Series from conn-1.
        val crossConnEpisode = episode(
            id = "ep-cross",
            connectionId = "conn-2",
            parentId = "ser-1",
            imdbId = null,
            season = 1,
            episode = 2,
        )
        val items = listOf(otherShow, childWithEpImdb, orphanEpisode, crossConnEpisode)

        val matched = MediaServerSources.match(items, listOf(conn1, conn2), "series", "tt0903747", "tt0903747:1:2")
        assertEquals(listOf("ep-orphan"), matched.map { it.item.id })
        assertTrue(
            MediaServerSources.match(
                listOf(otherShow, crossConnEpisode),
                listOf(conn1, conn2),
                "series",
                "tt9999999",
                "tt9999999:1:2",
            ).isEmpty(),
        )
    }

    @Test
    fun doubleEpisodesCoverFullSpanWithinSameSeason() {
        val conn = connection()
        val show = series(id = "ser-1", imdbId = "tt0460681")
        val doubleEp = episode(
            id = "ep-double",
            parentId = "ser-1",
            season = 1,
            episode = 1,
            episodeEnd = 2,
            versions = listOf(version(filename = "Show.S01E01E02.mkv")),
        )
        val items = listOf(show, doubleEp)

        assertEquals(
            listOf("ep-double"),
            MediaServerSources.match(items, listOf(conn), "series", "tt0460681", "tt0460681:1:1").map { it.item.id },
        )
        assertEquals(
            listOf("ep-double"),
            MediaServerSources.match(items, listOf(conn), "series", "tt0460681", "tt0460681:1:2").map { it.item.id },
        )
        assertTrue(MediaServerSources.match(items, listOf(conn), "series", "tt0460681", "tt0460681:1:3").isEmpty())
        assertTrue(MediaServerSources.match(items, listOf(conn), "series", "tt0460681", "tt0460681:2:1").isEmpty())
    }

    @Test
    fun filtersDisabledConnectionsAndLibrariesAndDedupesPhysicalEpisodes() {
        val enabled = connection(id = "c-on", enabled = true, enabledLibraryIds = listOf("lib-allowed"))
        val allLibs = connection(id = "c-all", provider = MediaServerProvider.Plex, name = "NAS Plex", enabled = true, enabledLibraryIds = null)
        val disabled = connection(id = "c-off", enabled = false)
        val items = listOf(
            series(id = "s-on", connectionId = "c-on", libraryId = "lib-allowed", imdbId = "tt111"),
            // Duplicate episode records pointing to the same physical file on c-on.
            episode(
                id = "ep-dup-1",
                connectionId = "c-on",
                libraryId = "lib-allowed",
                parentId = "s-on",
                season = 1,
                episode = 2,
                versions = listOf(version(id = "v1", filename = "Show.S01E02.mkv")),
            ),
            episode(
                id = "ep-dup-2",
                connectionId = "c-on",
                libraryId = "lib-allowed",
                parentId = "s-on",
                season = 1,
                episode = 2,
                versions = listOf(version(id = "v2", filename = "show.s01e02.mkv", season = 1, episode = 2)),
            ),
            // Excluded library on c-on.
            series(id = "s-blocked", connectionId = "c-on", libraryId = "lib-blocked", imdbId = "tt111"),
            episode(
                id = "ep-blocked",
                connectionId = "c-on",
                libraryId = "lib-blocked",
                parentId = "s-blocked",
                season = 1,
                episode = 2,
                versions = listOf(version(id = "v3", filename = "Blocked.S01E02.mkv")),
            ),
            // Same physical filename on a second enabled server stays distinct.
            series(id = "s-all", connectionId = "c-all", libraryId = "lib-any", imdbId = "tt111"),
            episode(
                id = "ep-all",
                connectionId = "c-all",
                libraryId = "lib-any",
                parentId = "s-all",
                season = 1,
                episode = 2,
                versions = listOf(version(id = "v4", filename = "Show.S01E02.mkv")),
            ),
            // Disabled server is skipped.
            series(id = "s-off", connectionId = "c-off", libraryId = "lib-tv", imdbId = "tt111"),
            episode(
                id = "ep-off",
                connectionId = "c-off",
                libraryId = "lib-tv",
                parentId = "s-off",
                season = 1,
                episode = 2,
                versions = listOf(version(id = "v5", filename = "Disabled.S01E02.mkv")),
            ),
        )

        val matched = MediaServerSources.match(items, listOf(enabled, allLibs, disabled), "series", "tt111", "tt111:1:2")
        assertEquals(2, matched.size)
        assertEquals(setOf("c-on", "c-all"), matched.map { it.connection.id }.toSet())
        // dedupePhysicalEpisodeItems prefers the higher-scored item whose version coordinates match.
        assertEquals("ep-dup-2", matched.first { it.connection.id == "c-on" }.item.id)
    }

    @Test
    fun rowsFormatFieldsAndOrderBestResolutionThenLargestFile() {
        val jellyfin = connection(id = "jf-1", provider = MediaServerProvider.Jellyfin, name = "Home Jellyfin")
        val plex = connection(id = "px-1", provider = MediaServerProvider.Plex, name = "Office Plex")

        val small1080 = MediaServerSources.Copy(
            connection = jellyfin,
            item = movie(id = "m1", connectionId = "jf-1", title = "Dune"),
            version = version(
                id = "v-1080-small",
                name = "1080p Copy",
                filename = null,
                resolution = "1080p",
                hdr = null,
                videoCodec = "h264",
                audioCodec = "aac",
                sizeBytes = 3_000_000_000L,
                edition = null,
            ),
        )
        val big1080 = MediaServerSources.Copy(
            connection = jellyfin,
            item = movie(id = "m2", connectionId = "jf-1", title = "Dune"),
            version = version(
                id = "v-1080-big",
                filename = "Dune.2021.1080p.BluRay.mkv",
                resolution = "1080p",
                hdr = null,
                videoCodec = "hevc",
                audioCodec = "dts",
                sizeBytes = 12_000_000_000L,
            ),
        )
        val uhd = MediaServerSources.Copy(
            connection = plex,
            item = movie(id = "m3", connectionId = "px-1", title = "Dune"),
            version = version(
                id = "/library/parts/99/file.mkv",
                filename = "Dune.2021.2160p.REMUX.mkv",
                resolution = "2160p",
                hdr = "HDR10",
                videoCodec = "hevc",
                audioCodec = "truehd",
                sizeBytes = 40_000_000_000L,
                edition = "IMAX",
            ),
        )
        val unknown = MediaServerSources.Copy(
            connection = jellyfin,
            item = movie(id = "m4", connectionId = "jf-1", title = "Dune Fallback"),
            version = version(
                id = "v-unknown",
                name = null,
                filename = null,
                resolution = null,
                hdr = null,
                videoCodec = null,
                audioCodec = null,
                sizeBytes = null,
                edition = null,
            ),
        )

        val rows = MediaServerSources.rows(listOf(small1080, unknown, uhd, big1080))
        assertEquals(listOf(uhd, big1080, small1080, unknown), rows.map { MediaServerSources.copyOf(it.stream, listOf(small1080, unknown, uhd, big1080)) })

        val top = rows[0]
        assertEquals("media-server:px-1", top.addon.transportUrl)
        assertEquals("media-server:px-1", top.addon.manifest.id)
        assertEquals("Office Plex", top.addon.manifest.name)
        assertEquals("Plex\n2160p", top.stream.name)
        assertEquals("Dune.2021.2160p.REMUX.mkv", top.stream.title)
        assertEquals("2160p · HDR10 · HEVC · TRUEHD · IMAX", top.stream.description)
        assertEquals(40_000_000_000L, top.stream.size)
        assertEquals("Dune.2021.2160p.REMUX.mkv", top.stream.behaviorHints?.filename)
        assertEquals(40_000_000_000L, top.stream.behaviorHints?.videoSize)
        assertTrue(top.stream.direct)
        assertTrue(top.stream.playable(debrid = false))
        assertEquals(2160, Ranking.traits(top.stream).resolution)

        val namedFallback = rows[2]
        assertEquals("1080p Copy", namedFallback.stream.title)
        assertEquals("1080p · H264 · AAC", namedFallback.stream.description)

        val titleFallback = rows[3]
        assertEquals("Jellyfin", titleFallback.stream.name)
        assertEquals("Dune Fallback", titleFallback.stream.title)
        assertNull(titleFallback.stream.description)
        assertNull(titleFallback.stream.size)
    }

    @Test
    fun isCopyAndCopyOfHandleEncodedMarkerUrlsAndRejectNonCopies() {
        val conn = connection(id = "conn/1 + main", provider = MediaServerProvider.Plex, name = "Plex")
        val item = movie(id = "item 42?a=1", connectionId = conn.id)
        val ver = version(id = "/library/parts/1234/5678/Movie + Cut%20.mkv")
        val copy = MediaServerSources.Copy(conn, item, ver)

        val row = MediaServerSources.rows(listOf(copy)).single()
        val url = row.stream.url
        assertNotNull(url)
        assertTrue(url!!.startsWith("http://media-server.invalid/"))
        assertTrue(MediaServerSources.isCopy(row.stream))
        assertEquals(copy, MediaServerSources.copyOf(row.stream, listOf(copy)))
        assertNull(MediaServerSources.copyOf(row.stream, emptyList()))

        assertFalse(MediaServerSources.isCopy(Stream(url = "https://example.com/movie.mkv")))
        assertFalse(MediaServerSources.isCopy(Stream(url = "http://media-server.invalid.example.com/a/b/c")))
        assertFalse(MediaServerSources.isCopy(Stream(url = null, infoHash = "abc123")))
        assertFalse(MediaServerSources.isCopy(Stream(url = "http://[bad uri")))
        assertNull(MediaServerSources.copyOf(Stream(url = "https://example.com/a/b/c"), listOf(copy)))
        assertNull(MediaServerSources.copyOf(Stream(url = "http://media-server.invalid/only-two/parts"), listOf(copy)))
    }
}
