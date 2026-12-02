package app.harbor.android.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingImportTest {
    @Test fun imdbCsvSkipsEpisodesAndUnratedRows() {
        val file = "\uFEFFConst,Your Rating,Title,Original Title,Title Type,Year\r\n" +
            "tt123,8,\"A \"\"quoted\"\", title\",,Movie,1999\r\n" +
            "tt456,6,,Original,TV Mini-Series,2020\r\n" +
            "tt789,5,An episode,,TV Episode,2020\r\n" +
            "tt012,,Unrated,,,2021\r\n"
        val result = parseImdbRatings(file)
        assertEquals(4, result.scanned)
        assertEquals(listOf("A \"quoted\", title", "Original"), result.ratings.map { it.title })
        assertEquals(listOf("movie", "series"), result.ratings.map { it.type })
        assertEquals(listOf(8, 6), result.ratings.map { it.score })
        assertEquals(listOf("tt123", "tt456"), result.ratings.map { it.ids.imdb })
    }

    @Test fun letterboxdZipUsesLatestScoreAndFindsMultilineReview() {
        val ratings = "Date,Name,Year,Letterboxd URI,Rating\r\n" +
            "2025-01-02,The Film,2020,https://boxd.it/aBc,4.5\r\n" +
            "2024-01-02,The Film,2020,https://boxd.it/aBc,3\r\n" +
            "2025-01-02,Invalid,1999,,7\r\n"
        val reviews = "Name,Year,Review\r\nThe Film,2020,\"First line\r\nSecond line\"\r\n"
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, text) in mapOf("export/ratings.csv" to ratings, "export/reviews.csv" to reviews)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        val result = readRatingFile(RatingImportSource.Letterboxd, ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(3, result.scanned)
        assertEquals(9, result.ratings.single().score)
        assertEquals("First line\nSecond line", result.ratings.single().review)
        assertEquals(2020, result.ratings.single().year)
    }

    @Test fun sessionParsersUseProviderScoreAndTitleFields() {
        val trakt = row("""{"rating":8,"show":{"title":"Series","genres":["anime"],"ids":{"imdb":"tt101","tmdb":9}}}""")
        val simkl = row("""{"user_rating":"7","show":{"title":"Anime","ids":{"mal":41,"kitsu":51},"poster":"abc_def"}}""")
        val aniList = row("""{"score":2,"media":{"id":25,"idMal":26,"title":{"english":"","romaji":"Romaji"},"startDate":{"year":2005}}}""")
        val mal = row("""{"node":{"id":32,"title":"Manga"},"list_status":{"score":9}}""")
        assertEquals("anime", parseTrackerRating(RatingImportSource.Trakt, trakt, "show")?.type)
        assertEquals(51, parseTrackerRating(RatingImportSource.Simkl, simkl, "anime")?.ids?.kitsu)
        val aniRating = parseTrackerRating(RatingImportSource.AniList, aniList, "anime", aniListImportScale("POINT_3").second)
        assertEquals("Romaji", aniRating?.title)
        assertEquals(7, aniRating?.score)
        assertEquals(2005, aniRating?.year)
        assertEquals(9, parseTrackerRating(RatingImportSource.Mal, mal, "manga")?.score)
        assertNull(parseTrackerRating(RatingImportSource.Mal, row("""{"node":{"id":32,"title":"Manga"},"list_status":{"score":0}}"""), "manga"))
    }

    @Test fun keySourcesParseWrappedAndFlatRows() {
        val mdb = parseTrackerRating(RatingImportSource.MdbList,
            row("""{"rating":"8","movie":{"title":"A Film","ids":{"imdb":"tt102","tmdb":"91"}}}"""), "movie")
        val tmdb = parseTrackerRating(RatingImportSource.Tmdb,
            row("""{"id":55,"account_rating":8.5,"original_name":"A Show","first_air_date":"2023-01-01"}"""), "show")
        assertEquals("tt102", mdb?.ids?.imdb)
        assertEquals(91, mdb?.ids?.tmdb)
        assertEquals("A Show", tmdb?.title)
        assertEquals(9, tmdb?.score)
        assertEquals("tmdb:tv:55", tmdb?.let { matchRating(it)?.key })
    }

    @Test fun titleMatchingPrefersKitsuAndImdbThenUsesNativeFallbacks() {
        val source = ImportRating("Anime", "anime", 7, RatingIds(imdb = "tt123", tmdb = 99, mal = 5, anilist = 6))
        assertEquals("kitsu:42", matchRating(source, kitsu = 42)?.key)
        assertEquals("mal:5", matchRating(source)?.key)
        assertEquals("tt123", matchRating(source.copy(type = "movie"))?.key)
        assertEquals("tmdb:movie:99", matchRating(source.copy(type = "movie", ids = RatingIds(imdb = "invalid", tmdb = 99)))?.key)
        assertNull(matchRating(source.copy(type = "manga")))
        assertNull(matchRating(source.copy(ids = RatingIds())))
    }

    @Test fun aSameScoreIsNeitherAConflictNorWrittenAgain() {
        val same = ImportRating("Same", "movie", 8, RatingIds(imdb = "tt5"))
        val changed = ImportRating("Changed", "movie", 9, RatingIds(imdb = "tt6"))
        val rows = RatingRows(listOf(same, changed), 2)
        val result = ratingPreview(rows, rows.ratings.map { matchRating(it) }, mapOf("tt5" to 8, "tt6" to 4))
        assertEquals(setOf("tt5"), result.unchanged)
        assertEquals(mapOf("tt6" to 4), result.conflicts)
        assertEquals(0, result.additions)
        assertEquals(listOf("tt6"), result.selected(replace = true).map { it.key })
        assertEquals(emptyList<String>(), result.selected(replace = false).map { it.key })
    }

    @Test fun ratingPreviewKeepsRemoteAliasAndCountsSkippedAndConflicts() {
        val first = ImportRating("Duplicate", "series", 3, RatingIds(imdb = "tt1", tmdb = 9))
        val newer = first.copy(score = 7)
        val new = ImportRating("New", "movie", 8, RatingIds(imdb = "tt2"))
        val manga = ImportRating("Manga", "manga", 10, RatingIds(mal = 9))
        val rows = RatingRows(listOf(first, newer, new, manga), 6)
        val result = ratingPreview(rows, rows.ratings.map { matchRating(it) }, mapOf("tt1" to 6), mapOf("tmdb:tv:9" to 4))
        assertEquals(1, result.additions)
        assertEquals(3, result.skipped)
        assertEquals(1, result.unmatched)
        assertEquals(1, result.manga)
        assertEquals(listOf("Manga"), result.unmatchedTitles)
        assertEquals(mapOf("tmdb:tv:9" to 4), result.conflicts)
        assertEquals(listOf("tt2"), result.selected(replace = false).map { it.key })
        val replace = result.selected(replace = true).first()
        assertEquals("tt1", replace.localKey)
        assertEquals("tmdb:tv:9", replace.key)
        assertEquals(7, replace.rating.score)
    }

    @Test fun aPartialBulkReplyPreservesCountsAndRejectedTitles() {
        val items = (1..3).map { MatchedRating("tt$it", ImportRating("Title $it", "movie", 5)) }
        val result = ratingChunkResult(items, row("""{"written":1,"failed":[{"itemKey":"tt2"},{"itemKey":"tt3"}]}"""))
        assertEquals(1, result.written)
        assertEquals(listOf("Title 2", "Title 3"), result.failedTitles)
        val input = items.first().copy(rating = items.first().rating.copy(poster = "http://example.test/p.jpg", review = " A review "))
        assertFalse("poster" in input.wire())
        assertTrue("review" in input.wire())
    }

    private fun row(json: String) = Json.parseToJsonElement(json).jsonObject
}
