package app.harbor.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Xml
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser

/** local-tab/scan.ts + local-library/sidecars.ts. NFO parsing never expands document declarations. */
internal data class LocalNfo(val meta: Meta, val season: Int?, val episode: Int?, val tmdbEpisodeId: String?, val imdbEpisodeId: String?)

internal fun readLibraryNfo(context: Context, document: LocalDocument, type: String): LocalNfo? {
    val uri = document.nfo ?: return null
    return context.contentResolver.openInputStream(uri)?.use { input ->
        val parser = Xml.newPullParser()
        parser.setInput(input, null)
        var title: String? = null
        var year: String? = null
        var imdb: String? = null
        var tmdb: String? = null
        var showImdb: String? = null
        var showTmdb: String? = null
        var episodeDetails = false
        var season: Int? = null
        var episode: Int? = null
        var poster: String? = null
        var runtime: String? = null
        var rating: String? = null
        val genres = mutableListOf<String>()
        var event = parser.eventType
        var nodes = 0
        while (event != XmlPullParser.END_DOCUMENT) {
            check(++nodes < 20_000) { "This NFO is too large." }
            if (event == XmlPullParser.DOCDECL) error("NFO document declarations are not supported.")
            if (event == XmlPullParser.START_TAG) {
                val name = parser.name.lowercase()
                if (name == "episodedetails") episodeDetails = true
                val idType = if (name == "uniqueid") parser.getAttributeValue(null, "type") else null
                if (name in setOf("title", "showtitle", "year", "imdbid", "tmdbid", "showimdbid", "tmdbshow", "season", "episode", "uniqueid", "genre", "runtime", "rating", "thumb")) {
                    // Rating blocks in modern Kodi NFOs are containers; only read leaf text.
                    val next = parser.next()
                    if (next == XmlPullParser.TEXT) {
                        val text = parser.text.orEmpty().trim().take(4000)
                        when (name) {
                            "title" -> if (title == null) title = text
                            "showtitle" -> if (type != "movie") title = text
                            "year" -> year = text.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }
                            "imdbid" -> imdb = text.takeIf { Regex("tt\\d+").matches(it) }
                            "tmdbid" -> tmdb = text.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
                            "showimdbid" -> showImdb = text.takeIf { Regex("tt\\d+").matches(it) }
                            "tmdbshow" -> showTmdb = text.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
                            "season" -> season = text.toIntOrNull()?.takeIf { it >= 0 }
                            "episode" -> episode = text.toIntOrNull()?.takeIf { it > 0 }
                            "uniqueid" -> when (idType) {
                                "tmdbshow" -> showTmdb = text.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
                                "imdb" -> imdb = text.takeIf { Regex("tt\\d+").matches(it) }
                                "tmdb" -> tmdb = text.takeIf { it.toLongOrNull()?.let { id -> id > 0 } == true }
                            }
                            "genre" -> if (text.isNotEmpty()) genres += text
                            "runtime" -> runtime = text.toIntOrNull()?.takeIf { it > 0 }?.let { "$it min" }
                            "rating" -> rating = text.toDoubleOrNull()?.takeIf { it in 0.0..10.0 }?.toString()
                            "thumb" -> if (poster == null && text.startsWith("https://")) poster = text
                        }
                    }
                }
            }
            event = parser.nextToken()
        }
        val name = title?.takeIf { it.isNotBlank() } ?: return@use null
        val kind = if (episodeDetails) "series" else type
        val titleImdb = if (episodeDetails) showImdb else imdb
        val titleTmdb = if (episodeDetails) showTmdb else tmdb
        LocalNfo(Meta(titleImdb ?: titleTmdb?.let { "tmdb:${if (kind == "movie") "movie" else "tv"}:$it" } ?: "local:${document.uri}", kind, name,
            poster = document.poster?.toString() ?: poster, releaseInfo = year, genres = genres.ifEmpty { null }, runtime = runtime, imdbRating = rating),
            season, episode, tmdb.takeIf { episodeDetails }, imdb.takeIf { episodeDetails })
    }
}

/** local-library/export.ts: write sidecars alongside SAF documents; never move or replace video files. */
internal fun exportLibraryLocal(context: Context, files: List<LocalLibraryFile>) {
    val resolver = context.contentResolver
    fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun output(file: LocalLibraryFile, name: String, mime: String): Uri {
        check(file.parent.isNotEmpty()) { "Choose the folder again before exporting." }
        val tree = Uri.parse(file.folder)
        val parent = Uri.parse(file.parent)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        val existing = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            var result: Uri? = null
            while (cursor.moveToNext()) if (cursor.getString(1) == name) { result = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)); break }
            result
        }
        return existing ?: checkNotNull(DocumentsContract.createDocument(resolver, parent, mime, name)) { "Could not create sidecar." }
    }
    fun image(file: LocalLibraryFile, name: String, source: String?) {
        source ?: return
        val bitmap = if (source.startsWith("content://")) resolver.openInputStream(Uri.parse(source))?.use { BitmapFactory.decodeStream(it) }
        else if (source.startsWith("https://") || source.startsWith("http://")) Net.client.newCall(Request.Builder().url(source).header("User-Agent", Net.USER_AGENT).build()).execute().use { response ->
            check(response.isSuccessful) { "Artwork download failed." }
            response.body?.byteStream()?.use { BitmapFactory.decodeStream(it) }
        } else null
        bitmap ?: return
        try { resolver.openOutputStream(output(file, name, "image/jpeg"), "wt")?.use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) } ?: error("Could not write artwork.") }
        finally { bitmap.recycle() }
    }
    for (file in files) {
        val meta = file.meta
        if (meta.id.startsWith("local:")) continue
        val stem = file.filename.substringBeforeLast('.')
        val series = meta.type != "movie"
        val id = meta.id
        val unique = when {
            series -> buildString {
                if (id.startsWith("tt")) append("<showimdbid>${xml(id)}</showimdbid>\n")
                if (id.startsWith("tmdb:")) append("<uniqueid type=\"tmdbshow\" default=\"false\">${xml(id.substringAfterLast(':'))}</uniqueid>\n")
                file.tmdbEpisodeId?.let { append("<uniqueid type=\"tmdb\">${xml(it)}</uniqueid>\n") }
                file.imdbEpisodeId?.let { append("<uniqueid type=\"imdb\">${xml(it)}</uniqueid>\n") }
            }
            id.startsWith("tt") -> "<uniqueid type=\"imdb\" default=\"true\">${xml(id)}</uniqueid>"
            id.startsWith("tmdb:") -> "<uniqueid type=\"tmdb\" default=\"true\">${xml(id.substringAfterLast(':'))}</uniqueid>"
            else -> ""
        }
        val document = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append(if (series) "<episodedetails>\n" else "<movie>\n")
            append("<title>${xml(meta.name)}</title>\n")
            if (series) append("<showtitle>${xml(meta.name)}</showtitle>\n<season>${file.season ?: 1}</season>\n<episode>${file.episode ?: 1}</episode>\n")
            meta.year?.let { append("<year>${xml(it)}</year>\n") }
            meta.description?.let { append("<plot>${xml(it)}</plot>\n") }
            meta.genres.orEmpty().forEach { append("<genre>${xml(it)}</genre>\n") }
            append(unique)
            append(if (series) "\n</episodedetails>" else "\n</movie>")
        }
        resolver.openOutputStream(output(file, "$stem.nfo", "application/xml"), "wt")?.use { it.write(document.toByteArray(Charsets.UTF_8)) } ?: error("Could not write NFO.")
        image(file, "$stem-poster.jpg", meta.poster)
        image(file, "$stem-fanart.jpg", meta.background)
        image(file, "$stem-clearlogo.jpg", meta.logo)
    }
}
