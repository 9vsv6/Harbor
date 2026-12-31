package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

/** Mirrors PC episode-span, debrid-episode-file-pick, file-identity-compare and selection-failure-precedence tests. */
class StreamSelectionTest {
    private val provider = DebridService.RealDebrid
    private val episode = StreamSelection(SelectionScope.Episode, true, EpisodeSpan(1, 2))
    private fun file(path: String, size: Long = 100, id: String = path) = SelectionFile(id, path, size)
    private fun pick(files: List<SelectionFile>, request: StreamSelection = episode, index: Int? = null, name: String? = null) =
        FileSelection.pick(files, index, name, request, provider, "hash")
    private fun fails(code: String, block: () -> Unit) {
        try { block(); fail("Expected $code") } catch (error: ResolveFailure) { assertEquals(code, error.code) }
    }

    @Test fun filesNumberedAcrossTheShow() {
        val seasons = mapOf(0 to 2, 1 to 58, 2 to 78)
        assertEquals(133, EpisodeCounts.absolute(seasons, 2, 75))
        assertEquals(4, EpisodeCounts.absolute(seasons, 1, 4))
        assertNull(EpisodeCounts.absolute(seasons, 0, 1))
        assertNull(EpisodeCounts.absolute(mapOf(2 to 10), 2, 1))
        val request = StreamSelection(SelectionScope.Episode, true, EpisodeSpan(2, 75), absolute = 133)
        val files = listOf(file("[Group] Show - 075 [1080p].mkv"), file("[Group] Show - 132 [1080p].mkv"), file("[Group] Show - 133v2 [1080p].mkv"))
        assertEquals(files[2], pick(files, request))
        // A file that names the season stays the better evidence, and the addon's own index is kept.
        val scoped = files + file("Show.S02E75.mkv")
        assertEquals(scoped[3], pick(scoped, request))
        assertEquals(files[1], pick(files, request, index = 1))
        fails("episode-unconfirmed") { pick(files.take(2), request) }
        fails("episode-unconfirmed") { pick(listOf(file("Season 1/133.mkv"), file("Show.S01E133.mkv")), request) }
    }

    @Test fun showNumbersAreNotYearsOrResolutions() {
        listOf("Show - 133.mkv", "Show/Show Ep 133 720p.mkv", "Show 133 (1080p).mkv", "[A] Show - 133 - The Name [ABCD1234].mkv", "133.mkv").forEach { assertEquals(it, 133, EpisodeSpans.showNumber(it)) }
        listOf("Show 2011.mkv", "Show.1080.mkv", "Show S02 - 133.mkv", "Show Season 2/Show - 133.mkv", "2nd Season - 133.mkv", "Show S02E133.mkv", "Extras.mkv").forEach { assertNull(it, EpisodeSpans.showNumber(it)) }
    }

    @Test fun sameSeasonRangesIncludeEveryContainedEpisode() {
        listOf("S01E01E03", "S01E01-E03", "S01E01-03", "1x01-03", "S01E01-S01E03").forEach { name ->
            assertEquals(name, EpisodeSpan(1, 1, 3), EpisodeSpans.parse(name))
            assertEquals(name, IdentityMatch.Match, EpisodeSpans.match("$name.mkv", EpisodeSpan(1, 2)))
            assertEquals(name, IdentityMatch.Mismatch, EpisodeSpans.match("$name.mkv", EpisodeSpan(1, 4)))
            assertEquals("$name.mkv", pick(listOf(file("$name.mkv"))).path)
        }
    }

    @Test fun rejectedRangesAreNeverRescuedByIndexOrSeasonFolder() {
        listOf("S01E03-E01", "S01E01-S02E03", "S01E01-S01E01", "1x02-02", "S00E03.S00E05", "S01E01-E03.S02E02", "1x02.1x04").forEach { name ->
            assertNull(name, EpisodeSpans.file("Season 01/E02 - $name.mkv"))
            fails("episode-unconfirmed") { pick(listOf(file("$name.mkv")), index = 0) }
        }
    }

    @Test fun titleAndQualityNumbersAreNotRangeEnds() {
        listOf("Show - S01E05 - 720p.mkv", "S01E05-1080p.mkv", "S01E05 - 24 Hours.mkv", "1x05 - 720p.mkv", "S01E05 - 1984 [WEBDL-1080p].mkv").forEach {
            assertEquals(it, EpisodeSpan(1, 5), EpisodeSpans.parse(it))
            assertFalse(it, EpisodeSpans.rejected(it))
        }
    }

    @Test fun folderEvidenceMustBeImmediateAndNeverOverridesBasename() {
        assertEquals(EpisodeSpan(2, 3), EpisodeSpans.file("Show/Season 2/03.mkv"))
        assertEquals(EpisodeSpan(2, 3), EpisodeSpans.file("Show\\S02\\E03.mkv"))
        assertNull(EpisodeSpans.file("Show/Season 2/Extras/03.mkv"))
        assertEquals(EpisodeSpan(2, 2), EpisodeSpans.file("Show.S02E01-E04/Show.S02E02.mkv"))
        assertEquals(IdentityMatch.Match, EpisodeSpans.match("Show.S00E03.mkv", EpisodeSpan(0, 3)))
    }

    @Test fun wrongAddonIndexIsCorrectedAndLargestDoesNotRescueMissingEpisode() {
        val files = listOf(file("S01E01.mkv", 1000), file("S01E02.mkv", 10), file("S01E03.mkv", 2000))
        assertEquals(files[1], pick(files, index = 0, name = "S01E01.mkv"))
        fails("episode-unconfirmed") { pick(files.filterIndexed { i, _ -> i != 1 }, index = 0) }
        fails("episode-unconfirmed") { pick(listOf(file("S01E02.srt"))) }
        fails("episode-unconfirmed") { pick(emptyList()) }
        fails("episode-unconfirmed") { pick(files, episode.copy(expected = null)) }
    }

    @Test fun unnumberedReleaseFallbackCannotChooseAnExtraInsideNumberedPack() {
        assertEquals("Absolute.012.mkv", pick(listOf(file("Absolute.012.mkv"))).path)
        val files = listOf(file("one.mkv"), file("two.mkv"))
        assertEquals(files[1], pick(files, index = 1))
        fails("episode-unconfirmed") { pick(files) }
        fails("episode-unconfirmed") { pick(listOf(file("S01E01.mkv"), file("extra.mkv")), index = 1) }
        fails("episode-unconfirmed") { pick(files, index = 1, name = "missing.mkv") }
    }

    @Test fun movieSelectionKeepsIndexAndLargestVideoFallback() {
        val files = listOf(file("small.mkv", 10), file("large.mp4", 100), file("archive.zip", 1000))
        assertEquals(files[1], pick(files, StreamSelection()))
        assertEquals(files[0], pick(files, StreamSelection(), index = 0))
    }

    @Test fun exactSelectionNeedsOneMatchingFileAndNeverUsesEpisodeOrIndexFallback() {
        val identity = FileIdentity("hash", provider, "chosen", "S01E02.mkv", 100)
        val exact = StreamSelection.exact(identity)
        val chosen = file("S01E02.mkv", id = "chosen")
        assertEquals(chosen, pick(listOf(file("S01E01.mkv"), chosen), exact, index = 0))
        fails("exact-file-unavailable") { pick(listOf(file("S01E01.mkv")), exact, index = 0) }
        fails("exact-file-unavailable") { pick(listOf(chosen, chosen), exact) }
        fails("exact-file-unavailable") { pick(listOf(chosen), StreamSelection.exact(FileIdentity("hash"))) }
        fails("exact-file-unavailable") { pick(emptyList(), exact) }
        fails("exact-file-unavailable") { pick(listOf(file("S01E02.srt", id = "chosen")), exact) }
    }

    @Test fun conflictingEvidenceAlwaysWinsOverMatchingProviderId() {
        val identity = FileIdentity("hash", provider, "42", "Show/S01E02.mkv", 1000)
        assertEquals(IdentityMatch.Match, FileSelection.compare(identity, identity.copy(infoHash = "HASH")))
        listOf(identity.copy(infoHash = "other"), identity.copy(providerFileId = "43"), identity.copy(torrentPath = "Other/S01E02.mkv"), identity.copy(sizeBytes = 2000)).forEach {
            assertEquals(IdentityMatch.Mismatch, FileSelection.compare(identity, it))
        }
        assertEquals(IdentityMatch.Match, FileSelection.compare(identity, identity.copy(provider = DebridService.TorBox, providerFileId = "other")))
        assertEquals(IdentityMatch.Unknown, FileSelection.compare(identity.copy(torrentPath = null), FileIdentity("hash", DebridService.TorBox, "42")))
        assertEquals(IdentityMatch.Mismatch, FileSelection.compare(identity.copy(torrentPath = " ", name = "wrong.mkv"), identity))
        assertEquals(IdentityMatch.Match, FileSelection.compare(identity, identity.copy(torrentPath = "./Show\\S01E02.mkv", sizeBytes = 1005)))
    }

    @Test fun fullPathsAndBasenamesNeedUniqueListingEvidence() {
        val wanted = FileIdentity(torrentPath = "folder/episode.mkv")
        val candidate = FileIdentity(torrentPath = "episode.mkv")
        assertEquals(IdentityMatch.Unknown, FileSelection.compare(wanted, candidate))
        assertEquals(IdentityMatch.Match, FileSelection.compare(wanted, candidate, listOf("episode.mkv")))
        assertEquals(IdentityMatch.Unknown, FileSelection.compare(wanted, candidate, listOf("episode.mkv", "other/episode.mkv")))
        assertEquals(IdentityMatch.Mismatch, FileSelection.compare(wanted, FileIdentity(torrentPath = "other/episode.mkv")))
    }

    @Test fun retryIdentityIsAtomicAndAddonHintsCannotFillMissingFields() {
        val identity = FileIdentity("hash", provider, "42", sizeBytes = 100)
        val stream = Stream(infoHash = "hash", fileIdentity = identity, behaviorHints = StreamHints(filename = "S01E02.mkv", videoSize = 999))
        val request = Playback.exactSelection(stream)
        assertSame(identity, request.file)
        assertNull(request.file?.torrentPath)
        assertNull(request.file?.name)
        assertEquals(100L, request.file?.sizeBytes)
        fails("exact-file-unavailable") { Playback.exactSelection(stream.copy(infoHash = "different")) }
        fails("exact-file-unavailable") { Playback.exactSelection(stream.copy(fileIdentity = FileIdentity("hash"))) }
        fails("exact-file-unavailable") { Playback.exactSelection(stream.copy(fileIdentity = null)) }
        fails("exact-file-unavailable") { Playback.exactSelection(stream.copy(fileIdentity = identity.copy(infoHash = null))) }
    }

    @Test fun verifiedIdentitySurvivesPlaybackAndDownloadSerialization() {
        val identity = FileIdentity("hash", provider, "42", "Show/S01E02.mkv", 1234)
        val stream = Stream(infoHash = "hash", fileIdentity = identity)
        val download = SavedDownload(-1, "tt1", "series", "tt1:1:2", "Show", file = "saved.mkv", fileIdentity = identity, sourceStream = stream)
        val restored = Net.json.decodeFromString(SavedDownload.serializer(), Net.json.encodeToString(SavedDownload.serializer(), download))
        assertEquals(identity, restored.fileIdentity)
        assertEquals(identity, restored.sourceStream?.fileIdentity)
        assertEquals(identity, Net.json.decodeFromString(Stream.serializer(), Net.json.encodeToString(Stream.serializer(), stream)).fileIdentity)
        val legacy = Net.json.parseToJsonElement(Net.json.encodeToString(SavedDownload.serializer(), download.copy(fileIdentity = null, sourceStream = null)))
        assertFalse(legacy.toString().contains("fileIdentity"))
    }

    @Test fun failureStagePrecedenceDoesNotDependOnLastProvider() {
        val selection = ResolveFailure("episode-unconfirmed", AttemptStage.Select)
        val auth = ResolveFailure("unauthorized", AttemptStage.Provider)
        val link = ResolveFailure("link-failure", AttemptStage.Link)
        val limit = ResolveFailure("link-failure", AttemptStage.Link, "rate-limited")
        val stub = ResolveFailure("stub-or-error-video", AttemptStage.Validate)
        assertEquals("episode-unconfirmed", chooseResolveFailure(listOf(selection, auth), episode).code)
        assertEquals("episode-unconfirmed", chooseResolveFailure(listOf(auth, selection), episode).code)
        assertEquals("link-failure", chooseResolveFailure(listOf(link, auth, selection), episode).code)
        assertEquals("rate-limited", chooseResolveFailure(listOf(limit, auth, selection), episode).code)
        assertEquals("link-failure", chooseResolveFailure(listOf(limit, link), episode).code)
        assertEquals("stub-or-error-video", chooseResolveFailure(listOf(stub, link), episode).code)
        assertEquals("exact-file-unavailable", chooseResolveFailure(listOf(selection, auth), StreamSelection.exact(FileIdentity())).code)
        assertEquals("unauthorized", chooseResolveFailure(listOf(auth, ResolveFailure("not-cached", AttemptStage.Provider)), episode).code)
        assertEquals("provider-failure", chooseResolveFailure(listOf(ResolveFailure("a", AttemptStage.Provider), ResolveFailure("b", AttemptStage.Provider)), episode).code)
    }

    @Test fun providerIdentityAndActionableErrorsKeepTheirMeaning() {
        verifyTorrentHash("HASH", "hash")
        verifyTorrentHash("hash", null)
        fails("exact-file-unavailable") { verifyTorrentHash("hash", "other") }
        assertEquals("rate-limited", providerFailure(Net.HttpError(429, "")).code)
        assertEquals("not-premium", providerFailure(Net.HttpError(403, "premium required")).code)
        assertEquals("traffic-limit", providerFailure(Net.HttpError(509, "")).code)
        fails("unauthorized") { providerApiFailure("AUTH_BAD_APIKEY") }
        fails("not-premium") { providerApiFailure("premium_expired") }
        fails("rate-limited") { providerApiFailure("API_RATE_LIMIT") }
        fails("provider-failure") { providerApiFailure("Could not generate link") }
    }
}
