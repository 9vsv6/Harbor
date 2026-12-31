package app.harbor.android.data

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException

private const val CSV_LIMIT = 12_000_000L
private const val CSV_ROWS_LIMIT = 150_000
private val ZIP_FILES = setOf("ratings.csv", "reviews.csv")
private val FILM_PATH = Regex("""letterboxd\.com/(?:[^/?#\s]+/)?film/([^/?#\s]+)""", RegexOption.IGNORE_CASE)
private val BOXD_SHORT = Regex("""boxd\.it/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
private val IMDbSeries = setOf("tvseries", "tvminiseries", "miniseries")
private val IMDbSkipped = setOf("tvepisode", "episode", "tvpilot", "videogame", "podcastseries", "podcastepisode")
internal const val IMDB_IMPORT_HINT = "On IMDb open Your Ratings, use Export, then choose the ratings.csv file."
internal const val LETTERBOXD_IMPORT_HINT =
    "Export from letterboxd.com/settings/data, which needs Letterboxd Pro. Choose the ZIP or the ratings.csv inside it."

internal class RatingImportProblem(message: String) : IOException(message)

internal fun readRatingFile(source: RatingImportSource, input: InputStream, checkActive: () -> Unit = {}): RatingRows {
    val stream = BufferedInputStream(input)
    stream.mark(4)
    val signature = IntArray(4) { stream.read() }
    stream.reset()
    if (source == RatingImportSource.Letterboxd && signature.contentEquals(intArrayOf(0x50, 0x4b, 3, 4))) {
        val entries = try {
            ZipInputStream(stream).use { readRatingZip(it, checkActive) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (problem: RatingImportProblem) {
            throw problem
        } catch (_: IOException) {
            throw RatingImportProblem("Could not read that ZIP. Unzip it yourself and choose ratings.csv instead.")
        }
        val ratings = entries["ratings.csv"]
            ?: throw RatingImportProblem("No ratings.csv inside that ZIP. Use the full data export from letterboxd.com/settings/data.")
        return parseLetterboxdRatings(ratings, entries["reviews.csv"], checkActive)
    }
    val text = readRatingCsv(stream, checkActive)
    return if (source == RatingImportSource.Imdb) parseImdbRatings(text, checkActive)
    else parseLetterboxdRatings(text, checkActive = checkActive)
}

private fun readRatingZip(zip: ZipInputStream, checkActive: () -> Unit): Map<String, String> = buildMap {
    var remaining = CSV_LIMIT * 2
    val discard = ByteArray(8192)
    while (true) {
        checkActive()
        val entry = zip.nextEntry ?: break
        val name = entry.name.substringAfterLast('/').lowercase()
        if (!entry.isDirectory && name in ZIP_FILES && name !in this) {
            val text = readRatingCsv(zip, checkActive, minOf(remaining, CSV_LIMIT))
            remaining -= text.toByteArray(Charsets.UTF_8).size
            put(name, text)
            if (keys.containsAll(ZIP_FILES)) break
        } else {
            while (true) {
                checkActive()
                val count = zip.read(discard)
                if (count < 0) break
                remaining -= count
                if (remaining < 0) throw RatingImportProblem("That export is too large.")
            }
        }
        zip.closeEntry()
    }
}

private fun readRatingCsv(input: InputStream, checkActive: () -> Unit, limit: Long = CSV_LIMIT): String {
    val bytes = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        checkActive()
        val count = input.read(buffer)
        if (count < 0) break
        if (bytes.size() + count > limit) throw RatingImportProblem("That export is too large.")
        bytes.write(buffer, 0, count)
    }
    return bytes.toString("UTF-8")
}

internal fun parseRatingCsv(text: String, checkActive: () -> Unit = {}): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var index = if (text.startsWith('\uFEFF')) 1 else 0
    while (index < text.length) {
        if (index % 8192 == 0) checkActive()
        val ch = text[index++]
        when {
            ch == '"' && quoted && text.getOrNull(index) == '"' -> { field.append('"'); index++ }
            ch == '"' -> quoted = !quoted
            quoted -> field.append(ch)
            ch == ',' -> { row.add(field.toString()); field.clear() }
            ch == '\n' || ch == '\r' -> {
                if (ch == '\r' && text.getOrNull(index) == '\n') index++
                if (row.isNotEmpty() || field.isNotEmpty()) {
                    row.add(field.toString())
                    rows.add(row)
                    if (rows.size > CSV_ROWS_LIMIT) throw RatingImportProblem("That export has too many rows.")
                    row = mutableListOf()
                    field.clear()
                }
            }
            else -> field.append(ch)
        }
    }
    if (quoted) throw RatingImportProblem("That CSV contains an unfinished quoted field.")
    if (row.isNotEmpty() || field.isNotEmpty()) rows.add(row + field.toString())
    return rows
}

private fun List<String>.headers() = map { it.trim().lowercase().replace(Regex("\\s+"), " ") }
private fun List<String>.cell(index: Int) = getOrNull(index)?.trim().orEmpty()
private fun year(value: String) = value.take(4).toIntOrNull()?.takeIf { it in 1801..2199 }

internal fun parseImdbRatings(text: String, checkActive: () -> Unit = {}): RatingRows {
    val rows = parseRatingCsv(text, checkActive)
    if (rows.size < 2) throw RatingImportProblem("That CSV has no rows. $IMDB_IMPORT_HINT")
    val header = rows.first().headers()
    val id = header.indexOf("const")
    val rating = header.indexOf("your rating").takeIf { it >= 0 } ?: header.indexOf("you rated")
    val title = header.indexOf("title")
    val original = header.indexOf("original title")
    val type = header.indexOf("title type").takeIf { it >= 0 } ?: header.indexOf("title_type")
    val year = header.indexOf("year")
    if (id < 0 || rating < 0 || title < 0) {
        throw RatingImportProblem("That file does not look like an IMDb export. It needs a header row with Const, Your Rating and Title columns.")
    }
    val out = rows.subList(1, rows.size).mapNotNull { row ->
        checkActive()
        val imdb = imdbTitleId(row.cell(id)) ?: return@mapNotNull null
        val score = importScore(row.cell(rating).toDoubleOrNull()) ?: return@mapNotNull null
        val kind = row.cell(type).lowercase().filter { it in 'a'..'z' }
        if (kind in IMDbSkipped) return@mapNotNull null
        val name = row.cell(title).ifBlank { row.cell(original) }.take(300)
        if (name.isBlank()) return@mapNotNull null
        ImportRating(name, if (kind in IMDbSeries) "series" else "movie", score, RatingIds(imdb = imdb), year(row.cell(year)))
    }
    if (out.isEmpty()) throw RatingImportProblem("That export has no rated titles. Export from Your Ratings instead.")
    return RatingRows(out, rows.size - 1)
}

private fun letterboxdKey(uri: String): String? =
    FILM_PATH.find(uri)?.groupValues?.get(1)?.lowercase() ?: BOXD_SHORT.find(uri)?.groupValues?.get(1)

internal fun parseLetterboxdRatings(text: String, reviewCsv: String? = null, checkActive: () -> Unit = {}): RatingRows {
    val rows = parseRatingCsv(text, checkActive)
    val header = rows.firstOrNull().orEmpty().headers()
    if ("name" !in header || "rating" !in header) {
        throw RatingImportProblem("That file does not look like a Letterboxd export. Expected a CSV with Name and Rating columns.")
    }
    val reviews = mutableMapOf<String, String>()
    fun filmYear(raw: String) = raw.toIntOrNull()?.takeIf { it in 1870..2200 }
    fun titleKey(title: String, year: Int?) = "${title.lowercase()}|${year ?: ""}"
    fun review(raw: String) = raw.replace("\r\n", "\n").replace('\r', '\n').trim().take(4000).takeIf(String::isNotEmpty)
    if (reviewCsv != null) {
        val reviewRows = parseRatingCsv(reviewCsv, checkActive)
        val columns = reviewRows.firstOrNull().orEmpty().headers()
        for (row in reviewRows.drop(1)) {
            checkActive()
            val title = row.cell(columns.indexOf("name")).take(300).takeIf(String::isNotEmpty) ?: continue
            val body = review(row.cell(columns.indexOf("review"))) ?: continue
            reviews[titleKey(title, filmYear(row.cell(columns.indexOf("year"))))] = body
            letterboxdKey(row.cell(columns.indexOf("letterboxd uri")))?.let { reviews[it] = body }
        }
    }
    val out = linkedMapOf<String, Pair<String, ImportRating>>()
    for (row in rows.subList(1, rows.size)) {
        checkActive()
        val title = row.cell(header.indexOf("name")).take(300).takeIf(String::isNotEmpty) ?: continue
        val raw = row.cell(header.indexOf("rating")).toDoubleOrNull()?.takeIf { it > 0 && it <= 5 } ?: continue
        val score = importScore(raw, 2.0) ?: continue
        val year = filmYear(row.cell(header.indexOf("year")))
        val titleKey = titleKey(title, year)
        val key = letterboxdKey(row.cell(header.indexOf("letterboxd uri"))) ?: titleKey
        val date = row.cell(header.indexOf("date")).takeIf { it.matches(ISO_RATING_DATE) }.orEmpty()
        if (date < out[key]?.first.orEmpty()) continue
        val review = review(row.cell(header.indexOf("review"))) ?: reviews[key] ?: reviews[titleKey]
        out[key] = date to ImportRating(title, "movie", score, year = year, review = review)
    }
    if (out.isEmpty()) throw RatingImportProblem("No rated films in that file. Letterboxd ratings run 0.5 to 5 stars. Choose ratings.csv from your Letterboxd export.")
    return RatingRows(out.values.map { it.second }, rows.size - 1)
}

private val ISO_RATING_DATE = Regex("""\d{4}-\d{2}-\d{2}""")
