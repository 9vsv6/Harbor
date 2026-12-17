package app.harbor.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors PC `tests/episode-heatmap-utils.test.ts`. */
class EpisodeHeatmapUtilsTest {
    @Test
    fun parseRatingsDropsMalformedCoordinatesAndOutOfRangeRatingsThenSorts() {
        val parsed = EpisodeHeatmapUtils.parseRatings(
            mapOf(
                "2:1" to 8.0,
                "1:2" to 7.5,
                "1:1" to 0.0,
                "1:0" to 9.0,
                "x:1" to 5.0,
                "-1:1" to 5.0,
                "1:1.5" to 5.0,
                "1:3" to 11.0,
                "0:1" to 6.5,
            ),
        )
        assertEquals(
            listOf(
                HeatmapEpisode(season = 0, episode = 1, rating = 6.5),
                HeatmapEpisode(season = 1, episode = 2, rating = 7.5),
                HeatmapEpisode(season = 2, episode = 1, rating = 8.0),
            ),
            parsed,
        )
    }

    @Test
    fun formatRuntimeReadsMinutesAndHmText() {
        assertEquals("45m", EpisodeHeatmapUtils.formatRuntime(45))
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime(90))
        assertEquals("1h", EpisodeHeatmapUtils.formatRuntime(60))
        assertEquals("45m", EpisodeHeatmapUtils.formatRuntime(44.6))
        assertEquals("24m", EpisodeHeatmapUtils.formatRuntime("24"))
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime("90 min"))
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime("1h 30m"))
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime("1h30m"))
        assertEquals("2h", EpisodeHeatmapUtils.formatRuntime("2h"))
        assertEquals("1h 5m", EpisodeHeatmapUtils.formatRuntime("1 h 5 min"))
    }

    @Test
    fun formatRuntimeWritesTheUnitsInTheUiLanguage() {
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime(90, "en"))
        assertEquals("1 س 30 د", EpisodeHeatmapUtils.formatRuntime(90, "ar"))
        assertEquals("1h 30m", EpisodeHeatmapUtils.formatRuntime(90, "not a locale"))
        assertEquals(
            EpisodeHeatmapUtils.formatRuntime(90, "ar"),
            EpisodeHeatmapUtils.formatRuntime("1h30m", "ar"),
        )
    }

    @Test
    fun formatRuntimeRejectsMissingOrNonPositiveRuntimes() {
        val invalid = listOf<Any?>(0, -5, Double.NaN, "abc", "", null)
        for (value in invalid) {
            assertNull(EpisodeHeatmapUtils.formatRuntime(value))
        }
    }

    @Test
    fun firstKnownRuntimeSkipsUnusableCandidates() {
        assertEquals(42, EpisodeHeatmapUtils.firstKnownRuntime(null, 0, "abc", 42, 50))
        assertNull(EpisodeHeatmapUtils.firstKnownRuntime(null, null))
    }

    @Test
    fun ratingThresholdsUses25thAnd75thPercentileWithSafeDefaults() {
        assertEquals(RatingThresholds(0.0, 10.0), EpisodeHeatmapUtils.ratingThresholds(emptyList()))
        assertEquals(RatingThresholds(7.0, 7.0), EpisodeHeatmapUtils.ratingThresholds(listOf(7.0)))
        assertEquals(RatingThresholds(6.0, 8.0), EpisodeHeatmapUtils.ratingThresholds(listOf(5.0, 6.0, 7.0, 8.0, 9.0)))
        assertEquals(RatingThresholds(6.0, 8.0), EpisodeHeatmapUtils.ratingThresholds(listOf(9.0, 5.0, 8.0, 6.0, 7.0)))
    }

    @Test
    fun meetsRatingFilterTreatsThresholdsAsInclusive() {
        val thresholds = RatingThresholds(low = 6.0, high = 8.0)
        assertEquals(true, EpisodeHeatmapUtils.meetsRatingFilter(1.0, RatingFilter.All, thresholds))
        assertEquals(true, EpisodeHeatmapUtils.meetsRatingFilter(8.0, RatingFilter.High, thresholds))
        assertEquals(false, EpisodeHeatmapUtils.meetsRatingFilter(7.9, RatingFilter.High, thresholds))
        assertEquals(true, EpisodeHeatmapUtils.meetsRatingFilter(6.0, RatingFilter.Low, thresholds))
        assertEquals(false, EpisodeHeatmapUtils.meetsRatingFilter(6.1, RatingFilter.Low, thresholds))
    }

    private fun keys(watched: List<String>, unwatched: List<String> = emptyList()) =
        ManualWatchedKeys(watched = watched.toSet(), unwatched = unwatched.toSet())

    private fun row(
        owner: String = "kitsu:3",
        season: Int = 1,
        episode: Int = 1,
        imdbSeason: Int = 3,
        imdbEpisode: Int = 1,
        imdbMapped: Boolean = true,
    ) = AnimeWatchedRow(
        owner = owner,
        season = season,
        episode = episode,
        imdbSeason = imdbSeason,
        imdbEpisode = imdbEpisode,
        imdbMapped = imdbMapped,
    )

    @Test
    fun watchedLaterSeasonEpisodeLightsItsImdbCellNotImdbSeason1() {
        val manual = mapOf("kitsu:3" to keys(listOf("1:1", "3:1", "1:1")))
        val watched = EpisodeHeatmapUtils.animeWatchedImdbKeys(
            listOf(row(season = 3, episode = 1, imdbSeason = 3, imdbEpisode = 1)),
            manual,
        )
        assertEquals(listOf("3:1"), watched.toList())
    }

    @Test
    fun compatibilityKeyOfAnotherSeasonNeverMarksAnUnwatchedEpisode() {
        val manual = mapOf("kitsu:1" to keys(listOf("1:1")))
        val watched = EpisodeHeatmapUtils.animeWatchedImdbKeys(
            listOf(
                row(owner = "kitsu:1", season = 1, episode = 1, imdbSeason = 1, imdbEpisode = 1),
                row(owner = "kitsu:3", season = 3, episode = 1, imdbSeason = 3, imdbEpisode = 1),
            ),
            manual,
        )
        assertEquals(listOf("1:1"), watched.toList())
    }

    @Test
    fun providerNumberingThatDiffersFromImdbIsTranslated() {
        val manual = mapOf("kitsu:9" to keys(listOf("1:14")))
        val watched = EpisodeHeatmapUtils.animeWatchedImdbKeys(
            listOf(row(owner = "kitsu:9", season = 1, episode = 14, imdbSeason = 2, imdbEpisode = 2)),
            manual,
        )
        assertEquals(listOf("2:2"), watched.toList())
    }

    @Test
    fun unwatchedMarkWinsOverWatchedKey() {
        val manual = mapOf("kitsu:3" to keys(listOf("3:1"), listOf("3:1")))
        val watched = EpisodeHeatmapUtils.animeWatchedImdbKeys(listOf(row(season = 3, episode = 1)), manual)
        assertTrue(watched.isEmpty())
    }

    @Test
    fun explicitImdbKeyIsUsedWhenProviderKeyHasNoState() {
        val manual = mapOf("kitsu:3" to keys(listOf("3:1")))
        val mapped = EpisodeHeatmapUtils.animeWatchedImdbKeys(listOf(row(season = 1, episode = 1)), manual)
        assertEquals(listOf("3:1"), mapped.toList())
        val unmapped = EpisodeHeatmapUtils.animeWatchedImdbKeys(
            listOf(row(season = 1, episode = 1, imdbMapped = false)),
            manual,
        )
        assertTrue(unmapped.isEmpty())
    }

    @Test
    fun rowsWhoseOwnerHasNoManualKeysStayUnwatched() {
        assertTrue(EpisodeHeatmapUtils.animeWatchedImdbKeys(listOf(row()), emptyMap()).isEmpty())
    }

    @Test
    fun formatRatingAndFormatReleaseDateFollowUiLanguage() {
        assertEquals("8.5", EpisodeHeatmapUtils.formatRating(8.5, "en"))
        assertEquals("8,5", EpisodeHeatmapUtils.formatRating(8.5, "de"))
        assertEquals("8,5", EpisodeHeatmapUtils.formatRating(8.5, "fr"))
        assertEquals("10.0", EpisodeHeatmapUtils.formatRating(10.0, "en"))
        assertEquals("8.5", EpisodeHeatmapUtils.formatRating(8.5, "not a locale"))
        assertEquals("01/05/2024", EpisodeHeatmapUtils.formatReleaseDate("2024-01-05", "en-US"))
        assertEquals("05.01.2024", EpisodeHeatmapUtils.formatReleaseDate("2024-01-05T23:30:00Z", "de"))
        assertEquals("soon", EpisodeHeatmapUtils.formatReleaseDate("soon", "en"))
        assertNull(EpisodeHeatmapUtils.formatReleaseDate(null, "en"))
    }

    @Test
    fun isolateLtrWrapsValuesInLtrIsolateAndLeavesEmptyOnesAlone() {
        assertEquals("\u206608/08/2011\u2069", EpisodeHeatmapUtils.isolateLtr("08/08/2011"))
        assertEquals("\u20668.5-\u2069", EpisodeHeatmapUtils.isolateLtr("8.5-"))
        assertNull(EpisodeHeatmapUtils.isolateLtr(null))
        assertEquals("", EpisodeHeatmapUtils.isolateLtr(""))
    }

    @Test
    fun heatmapTargetSelectorAddressesOneImdbCoordinate() {
        assertEquals(
            """[data-heatmap-season="3"][data-heatmap-episode="12"]""",
            EpisodeHeatmapUtils.heatmapTargetSelector(3, 12),
        )
    }
}
