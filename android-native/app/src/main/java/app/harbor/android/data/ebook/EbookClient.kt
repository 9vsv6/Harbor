package app.harbor.android.data.ebook

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.harbor.android.data.HeroTrackerActions
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import app.harbor.android.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private const val PREVIEW_ON_MOBILE_DATA = 3L * 1024 * 1024

/** The book is too big to fetch on mobile data just to list its chapters. */
class EbookTooLargeToPreview : Exception()

/** PC src/lib/ebook/{providers,gutendex,api,tracking}.ts. Network/parsing work stays off the UI thread. */
class EbookClient(private val context: Context, private val repository: Repository, val owner: String) {
    private val trackingLock = Mutex()

    suspend fun change(block: (EbookState) -> EbookState) = repository.updateEbooks(owner, block)

    suspend fun remember(book: Ebook) = change { state ->
        val stored = state.books.firstOrNull { it.id == book.id }
        val merged = if (book.localFile == null && stored?.localFile != null) book.copy(localFile = stored.localFile, format = stored.format) else book
        state.copy(books = listOf(merged) + state.books.filterNot { it.id == book.id })
    }

    suspend fun toggle(book: Ebook, list: String) = change { state ->
        fun Set<String>.toggle() = if (book.id in this) this - book.id else this + book.id
        val stored = state.books.firstOrNull { it.id == book.id }
        val saved = state.copy(books = listOf(stored ?: book) + state.books.filterNot { it.id == book.id })
        when (list) {
            "favorites" -> saved.copy(favorites = state.favorites.toggle())
            "later" -> saved.copy(readLater = state.readLater.toggle())
            "read" -> saved.copy(positions = state.positions + (book.id to (state.positions[book.id] ?: EbookPosition()).copy(finished = state.positions[book.id]?.finished != true, updatedAt = System.currentTimeMillis())))
            else -> saved.copy(library = state.library.toggle())
        }
    }

    suspend fun catalog(source: EbookSource?, query: String, page: Int, genre: String = "", language: String = "", offset: Int = (page - 1) * 32, browseTag: String = ""): List<Ebook> {
        if (source?.kind == "local") return repository.ebooks.value.books.filter {
            it.providerId == source.id && it.title.contains(query, true)
        }.drop((page - 1) * 32).take(32)
        if (source?.kind == "plugin") {
            val method = if (query.isBlank()) "popular" else "search"
            if (EbookScripts.isScript(source)) {
                val args = buildJsonArray { if (query.isNotBlank()) add(JsonPrimitive(query)); add(JsonPrimitive(page)) }
                return EbookPluginWorker.call(context, source, method, args).jsonArray.mapNotNull { pluginBook(source, it) }
            }
            val tags = try {
                EbookPluginWorker.call(context, source, "tags", JsonArray(emptyList())) as? JsonArray
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { null }
            val tag = browseTag.takeIf { wanted -> tags.orEmpty().any { (it as? JsonObject)?.str("id") == wanted } }
            val args = buildJsonArray { if (query.isNotBlank()) add(JsonPrimitive(query)); add(JsonPrimitive(offset)); add(tag?.let(::JsonPrimitive) ?: JsonNull) }
            return (EbookPluginWorker.call(context, source, method, args) as? JsonArray).orEmpty().mapNotNull { pluginBook(source, it) }
        }
        if (source?.kind == "html") return EbookHtmlSource.catalog(context, source, query, page)
        if (source?.kind == "openlibrary") {
            val url = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.ifBlank { genre.ifBlank { "subject:fiction" } })
                .addQueryParameter("page", "$page").addQueryParameter("limit", "32")
                .addQueryParameter("fields", "key,title,author_name,cover_i,first_sentence,language,subject,first_publish_year,ratings_average")
                .apply { if (language.isNotBlank()) addQueryParameter("language", language) }.build()
            val body = Net.parseObject(Net.get(url.toString(), maxBytes = 8L * 1024 * 1024))
            return (body["docs"] as? JsonArray).orEmpty().map { raw ->
                val item = raw.jsonObject
                val key = item.str("key").substringAfterLast('/')
                Ebook("openlibrary:$key", item.str("title"), item.strings("author_name"),
                    cover = item.str("cover_i").takeIf { it.isNotBlank() }?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                    providerId = "openlibrary", sourceItemId = key, openLibraryId = key,
                    language = item.strings("language").firstOrNull().orEmpty(), genres = item.strings("subject"),
                    year = item.str("first_publish_year").toIntOrNull(), readerRating = item.str("ratings_average").toDoubleOrNull())
            }
        }
        if (source?.kind == "anilist") return anilist(query, page)
        val url = "https://gutendex.com/books/".toHttpUrl().newBuilder().addQueryParameter("page", "$page")
            .apply { if (query.isNotBlank()) addQueryParameter("search", query); if (genre.isNotBlank()) addQueryParameter("topic", genre); if (language.isNotBlank()) addQueryParameter("languages", language) }.build()
        val body = Net.parseObject(Net.get(url.toString(), maxBytes = 8L * 1024 * 1024))
        return (body["results"] as? JsonArray).orEmpty().map { raw ->
            val item = raw.jsonObject
            val formats = item["formats"] as? JsonObject
            val id = item.str("id")
            Ebook("gutenberg:$id", item.str("title"),
                (item["authors"] as? JsonArray).orEmpty().map { it.jsonObject.str("name") },
                cover = formats?.str("image/jpeg")?.takeIf { it.isNotBlank() },
                description = item.strings("summaries").joinToString("\n\n"), genres = item.strings("subjects"),
                sourceItemId = id, downloadUrl = formats?.str("application/epub+zip")?.takeIf { it.isNotBlank() },
                language = item.strings("languages").firstOrNull().orEmpty())
        }
    }

    private val bookList = kotlinx.serialization.builtins.ListSerializer(Ebook.serializer())
    private fun catalogFile(source: EbookSource): File {
        val hash = MessageDigest.getInstance("SHA-256").digest((owner + source.id + source.config).toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "ebooks/catalog-$hash.json")
    }

    /** The source's front page as last seen, to show while it's asked again: public catalogs are slow, and often busy. */
    suspend fun savedCatalog(source: EbookSource): List<Ebook> = withContext(Dispatchers.IO) {
        runCatching { Net.json.decodeFromString(bookList, catalogFile(source).readText()) }.getOrDefault(emptyList())
    }
    suspend fun saveCatalog(source: EbookSource, books: List<Ebook>) {
        try { writeCache(catalogFile(source), Net.json.encodeToString(bookList, books)) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { }
    }

    private suspend fun anilist(search: String, page: Int): List<Ebook> {
        val query = "query(\$page:Int,\$search:String){Page(page:\$page,perPage:32){media(type:MANGA,format:NOVEL,sort:POPULARITY_DESC,search:\$search){id title{english romaji native}coverImage{large}description(asHtml:false)genres status countryOfOrigin chapters volumes averageScore trending staff(perPage:10){edges{role node{name{full}}}}}}}"
        val auth = repository.trackers.value.anilist
        val body = buildJsonObject { put("query", query); put("variables", buildJsonObject { put("page", page); if (search.isNotBlank()) put("search", search) }) }
        val data = if (auth?.accessToken != null) HeroTrackerActions.anilist(auth, query, body["variables"]!!.jsonObject)
            else Net.parseObject(Net.postJson("https://graphql.anilist.co", body.toString()))["data"]?.jsonObject ?: error("AniList returned no data")
        return (data["Page"]?.jsonObject?.get("media") as? JsonArray).orEmpty().map { raw ->
            val item = raw.jsonObject
            val title = item["title"]!!.jsonObject
            Ebook("anilist:${item.str("id")}", title.str("english").ifBlank { title.str("romaji") },
                cover = item["coverImage"]?.jsonObject?.str("large"), description = item.str("description"),
                genres = item.strings("genres"), providerId = "anilist", anilistId = item.str("id").toIntOrNull(),
                authors = (item["staff"]?.jsonObject?.get("edges") as? JsonArray).orEmpty().filter { it.jsonObject.str("role").contains("Story", true) || it.jsonObject.str("role").contains("Original", true) }.mapNotNull { it.jsonObject["node"]?.jsonObject?.get("name")?.jsonObject?.str("full") }.distinct(),
                altTitle = listOf(title.str("romaji"), title.str("native")).filter(String::isNotBlank).joinToString("|"),
                status = item.str("status"), originalLanguage = item.str("countryOfOrigin").let { when(it) { "JP" -> "ja"; "CN" -> "zh"; "KR" -> "ko"; else -> it } },
                chaptersCount = item.str("chapters").toIntOrNull(), volumesCount = item.str("volumes").toIntOrNull(),
                score = item.str("averageScore").toIntOrNull(), trendingScore = item.str("trending").toIntOrNull())
        }
    }

    /** One fetch per book: tapping Read while its chapters are still loading waits for that file. */
    private val fetching = ConcurrentHashMap<String, Mutex>()
    private suspend fun <T> fetchingBook(book: Ebook, block: suspend () -> T): T = fetching.getOrPut(book.id) { Mutex() }.withLock { block() }

    /** The last few books' chapters, so the page and the reader don't each unpack the file. */
    private val inspected = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, List<EbookChapter>>(8, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<EbookChapter>>) = size > 6
    })
    private fun File.version() = "$path:${length()}:${lastModified()}"

    private fun fileName(book: Ebook) = MessageDigest.getInstance("SHA-256").digest(book.id.toByteArray()).joinToString("") { "%02x".format(it) } + ".${book.format}"
    private val previews get() = File(context.cacheDir, "ebook-previews")

    /** The book's file in the cache, for listing its chapters before it's read or downloaded. */
    private suspend fun preview(book: Ebook, maxBytes: Long = Long.MAX_VALUE): File = withContext(Dispatchers.IO) {
        val target = File(previews.apply { mkdirs() }, fileName(book))
        if (target.isFile) return@withContext target.apply { setLastModified(System.currentTimeMillis()) }
        val temp = File.createTempFile("download-", ".${book.format}", previews)
        try {
            Net.client.newCall(Request.Builder().url(book.downloadUrl!!).header("User-Agent", Net.USER_AGENT).build()).await { response ->
                check(response.isSuccessful) { "Download failed: HTTP ${response.code}" }
                val body = response.body ?: error("Empty download")
                if (maxBytes != Long.MAX_VALUE && body.contentLength() !in 0..maxBytes) throw EbookTooLargeToPreview()
                body.byteStream().use { EbookFiles.copyBounded(it, temp) }
            }
            check(temp.renameTo(target)) { "Could not save download" }
        } finally { temp.delete() }
        val old = previews.listFiles().orEmpty().filterNot { it.name.startsWith("download-") }.sortedByDescending { it.lastModified() }.drop(5)
        old.forEach { it.delete() }
        target
    }

    suspend fun prepare(book: Ebook): EbookPackage = fetchingBook(book) {
        withContext(Dispatchers.IO) {
            val saved = book.localFile?.let(::File)?.takeIf { it.isFile }
            if (saved != null) {
                val version = saved.version()
                return@withContext inspected[version]?.let { EbookPackage(book, it) } ?: EbookFiles.inspect(saved, book).also { inspected[version] = it.chapters }
            }
            if (book.downloadUrl == null) error("Choose a reading source for this metadata title")
            val dir = File(context.filesDir, "ebooks").apply { mkdirs() }
            val target = File(dir, fileName(book))
            val fetched = preview(book)
            val temp = File.createTempFile("download-", ".${book.format}", dir)
            try {
                if (!fetched.renameTo(temp)) { fetched.copyTo(temp, overwrite = true); fetched.delete() }
                val parsed = EbookFiles.inspect(temp, book)
                if (!target.exists()) check(temp.renameTo(target)) { "Could not save download" }
                val result = parsed.copy(book = parsed.book.copy(localFile = target.absolutePath))
                inspected[target.version()] = result.chapters
                remember(result.book)
                result
            } finally { temp.delete() }
        }
    }

    /** What the book's page lists. On mobile data a big book waits to be asked for: [EbookTooLargeToPreview]. */
    suspend fun listedChapters(book: Ebook, anySize: Boolean): List<EbookChapter> {
        val local = withContext(Dispatchers.IO) { book.localFile?.let(::File)?.isFile == true }
        if (local || book.hasReadingSource || book.downloadUrl == null) return chapters(book)
        val metered = context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false
        return fetchingBook(book) {
            val file = preview(book, if (metered && !anySize) PREVIEW_ON_MOBILE_DATA else Long.MAX_VALUE)
            val version = withContext(Dispatchers.IO) { file.path + file.length() }
            inspected[version] ?: try {
                EbookFiles.inspect(file, book.copy(localFile = file.path)).chapters.also { inspected[version] = it }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (failure: Exception) { withContext(Dispatchers.IO) { file.delete() }; throw failure }
        }
    }

    suspend fun detail(book: Ebook): Ebook {
        if (!book.hasReadingSource || book.localFile != null) return book
        val source = repository.ebooks.value.sources.firstOrNull { it.id == book.providerId && it.enabled } ?: return book
        if (source.kind == "html") return EbookHtmlSource.detail(context, source, book)
        val result = EbookPluginWorker.call(context, source, "detail", buildJsonArray { add(JsonPrimitive(book.sourceItemId)) })
        // Some novel pages leave out what the list already showed.
        val named = (result as? JsonObject)?.takeIf { it.str("title").isBlank() }?.let { JsonObject(it + ("title" to JsonPrimitive(book.title))) } ?: result
        val detail = pluginBook(source, named) ?: return book
        return detail.copy(id = book.id, anilistId = detail.anilistId ?: book.anilistId, cover = detail.cover ?: book.cover, description = detail.description.ifBlank { book.description })
    }
    suspend fun chapters(book: Ebook): List<EbookChapter> = if (book.localFile == null && book.hasReadingSource) {
        val source = repository.ebooks.value.sources.firstOrNull { it.id == book.providerId && it.enabled } ?: error("This source was removed or disabled")
        val cache = cacheFile(book, "chapters:${source.config}")
        try {
            val result = if (EbookScripts.isScript(source)) {
                val known = withContext(Dispatchers.IO) { runCatching { Net.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(EbookChapter.serializer()), cache.readText()) }.getOrDefault(emptyList()) }
                val answer = EbookPluginWorker.call(context, source, "chapters", buildJsonArray { add(JsonPrimitive(book.sourceItemId)); known.forEach { add(JsonPrimitive(it.id)) } }).jsonObject
                known.take(answer.str("keep").toIntOrNull() ?: 0) + pluginChapters(answer["chapters"] ?: JsonNull)
            } else if (source.kind == "plugin") pluginChapters(EbookPluginWorker.call(context, source, "chapters", buildJsonArray { add(JsonPrimitive(book.sourceItemId)) }))
                else EbookHtmlSource.chapters(context, source, book.sourceItemId)
            writeCache(cache, Net.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(EbookChapter.serializer()), result))
            result
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (failure: Exception) {
            withContext(Dispatchers.IO) {
                if (!cache.isFile) throw failure
                Net.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(EbookChapter.serializer()), cache.readText())
            }
        }
    } else prepare(book).chapters

    suspend fun content(book: Ebook, chapter: EbookChapter): EbookContent {
        if (book.localFile == null && book.hasReadingSource) {
            val source = repository.ebooks.value.sources.firstOrNull { it.id == book.providerId && it.enabled } ?: error("This source was removed or disabled")
            val cache = cacheFile(book, "${source.config}:${chapter.id}")
            val saved = withContext(Dispatchers.IO) { if (cache.isFile) runCatching { Net.json.decodeFromString(EbookContent.serializer(), cache.readText()) }.getOrNull() else null }
            if (saved != null) return saved
            var imageHeaders: JsonObject? = null
            val content = if (source.kind == "plugin") {
                val result = try { EbookPluginWorker.call(context, source, "content", buildJsonArray { add(JsonPrimitive(chapter.id)); if (EbookScripts.isScript(source)) add(JsonPrimitive(chapter.title)) }) }
                catch (failure: IllegalStateException) {
                    if (!failure.message.orEmpty().startsWith("no method: content")) throw failure
                    buildJsonObject { put("images", EbookPluginWorker.call(context, source, "pageUrls", buildJsonArray { add(JsonPrimitive(chapter.id)) })) }
                }
                if (result is JsonPrimitive) EbookContent(result.content) else {
                    val item = result.jsonObject
                    imageHeaders = item["imageHeaders"] as? JsonObject
                    EbookContent(item.str("text").ifBlank { item.str("content").ifBlank { item.str("body") } }, item.strings("images"))
                }
            } else EbookHtmlSource.content(context, source, chapter.id)
            val readable = content.copy(images = inlineImages(content.images, imageHeaders))
            writeCache(cache, Net.json.encodeToString(EbookContent.serializer(), readable))
            return readable
        }
        return EbookFiles.chapter(File(book.localFile ?: prepare(book).book.localFile!!), chapter)
    }

    private fun pluginBook(source: EbookSource, raw: JsonElement): Ebook? {
        val item = raw as? JsonObject ?: return null
        if (item.str("isFanMade") == "true") return null
        val id = item.str("id").takeIf { it.isNotBlank() } ?: return null
        val title = item.str("title").takeIf { it.isNotBlank() } ?: return null
        return Ebook("${source.id}:${Uri.encode(id)}", title, item.strings("authors").ifEmpty { listOfNotNull(item.str("author").takeIf(String::isNotBlank)) },
            cover = item.str("cover").takeIf(String::isNotBlank), description = item.str("description"), genres = item.strings("genres"),
            providerId = source.id, sourceItemId = id, anilistId = item.str("anilistId").toIntOrNull(), language = item.str("originalLanguage").ifBlank { item.str("language") },
            altTitle = (item.strings("altTitles") + item.str("altTitle")).filter(String::isNotBlank).joinToString("|").takeIf(String::isNotBlank),
            originalLanguage = item.str("originalLanguage").takeIf(String::isNotBlank), status = item.str("status").takeIf(String::isNotBlank),
            year = item.str("year").toIntOrNull(), chaptersCount = item.str("chapters").toIntOrNull(), volumesCount = item.str("volumes").toIntOrNull(),
            score = item.str("score").toDoubleOrNull()?.toInt(), trendingScore = item.str("trendingScore").toDoubleOrNull()?.toInt(),
            googleBooksId = item.str("googleBooksId").takeIf(String::isNotBlank), openLibraryId = item.str("openLibraryId").takeIf(String::isNotBlank),
            wikidataId = item.str("wikidataId").takeIf(String::isNotBlank), isbn = item.str("isbn").takeIf(String::isNotBlank))
    }

    private fun pluginChapters(raw: JsonElement, volume: String = ""): List<EbookChapter> = (raw as? JsonArray).orEmpty().flatMap { value ->
        val item = value as? JsonObject ?: return@flatMap emptyList()
        val label = item.str("volumeTitle").ifBlank { item.str("volume").ifBlank { volume } }
        if (item["chapters"] is JsonArray) pluginChapters(item["chapters"]!!, label.ifBlank { item.str("title") })
        else item.str("id").takeIf(String::isNotBlank)?.let { id -> listOf(EbookChapter(id, listOf(label, item.str("title").ifBlank { "Chapter ${item.str("chapter")}" }).filter(String::isNotBlank).joinToString(" · "))) } ?: emptyList()
    }

    private suspend fun inlineImages(images: List<String>, headers: JsonObject? = null): List<String> {
        var total = 0
        return images.take(200).mapNotNull { url ->
            if (url.startsWith("data:image/")) return@mapNotNull url
            val response = EbookExtensions.request(url, buildJsonObject { put("responseType", "base64"); headers?.let { put("headers", it) } }).jsonObject
            val type = response["headers"]?.jsonObject?.str("content-type")?.substringBefore(';').orEmpty()
            if (type !in setOf("image/jpeg", "image/png", "image/webp", "image/gif") || response.str("ok") != "true") return@mapNotNull null
            val data = response.str("body")
            total += data.length
            require(total <= 32 * 1024 * 1024) { "Chapter illustrations exceed 24 MB" }
            "data:$type;base64,$data"
        }
    }
    private fun cacheFile(book: Ebook, chapter: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest((owner + book.id + chapter).toByteArray()).joinToString("") { "%02x".format(it) }
        return File(context.filesDir, "ebooks/chapters/$hash.json")
    }

    private suspend fun writeCache(file: File, text: String) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val temporary = File.createTempFile("chapter-", ".tmp", file.parentFile)
        try { temporary.writeText(text); check(temporary.renameTo(file)) { "Could not cache chapter" } } finally { temporary.delete() }
    }
    suspend fun download(book: Ebook): EbookPackage {
        if (!book.hasReadingSource || book.localFile != null) return prepare(book)
        val chapters = chapters(book)
        require(chapters.isNotEmpty()) { "No chapters to download" }
        require(chapters.size <= 10_000) { "Too many chapters to download" }
        return withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, "ebooks").apply { mkdirs() }
            val temp = File.createTempFile("source-", ".epub", directory)
            try {
                java.util.zip.ZipOutputStream(temp.outputStream()).use { zip ->
                    fun entry(path: String, value: String) {
                        zip.putNextEntry(java.util.zip.ZipEntry(path))
                        zip.write(value.toByteArray(Charsets.UTF_8)); zip.closeEntry()
                    }
                    fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                    val mime = "application/epub+zip".toByteArray()
                    zip.putNextEntry(java.util.zip.ZipEntry("mimetype").apply {
                        method = java.util.zip.ZipEntry.STORED; size = mime.size.toLong(); compressedSize = mime.size.toLong()
                        crc = java.util.zip.CRC32().apply { update(mime) }.value
                    }); zip.write(mime); zip.closeEntry()
                    entry("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
                    var total = 0L
                    val imageManifest = mutableListOf<String>()
                    for ((index, chapter) in chapters.withIndex()) {
                        ensureActive()
                        val body = content(book, chapter)
                        total += body.text.toByteArray().size
                        require(total <= 128L * 1024 * 1024) { "Book text exceeds 128 MB" }
                        val illustrations = body.images.mapIndexedNotNull { imageIndex, image ->
                            val match = Regex("^data:(image/(?:png|jpeg|gif|webp));base64,([\\s\\S]+)$").find(image) ?: return@mapIndexedNotNull null
                            val type = match.groupValues[1]
                            val data = android.util.Base64.decode(match.groupValues[2], android.util.Base64.DEFAULT)
                            total += data.size
                            require(total <= 128L * 1024 * 1024) { "Book exceeds 128 MB" }
                            val extension = if (type == "image/jpeg") "jpg" else type.substringAfter('/')
                            val path = "images/c$index-$imageIndex.$extension"
                            zip.putNextEntry(java.util.zip.ZipEntry(path)); zip.write(data); zip.closeEntry()
                            imageManifest.add("""<item id="i$index-$imageIndex" href="$path" media-type="$type"/>""")
                            """<img src="$path" alt="Book illustration"/>"""
                        }.joinToString("")
                        entry("chapter$index.xhtml", """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${escape(chapter.title)}</title></head><body><h1>${escape(chapter.title)}</h1>${body.text.split("\n\n").joinToString("") { "<p>${escape(it)}</p>" }}$illustrations</body></html>""")
                    }
                    val manifest = chapters.indices.joinToString("") { """<item id="c$it" href="chapter$it.xhtml" media-type="application/xhtml+xml"/>""" }
                    val spine = chapters.indices.joinToString("") { """<itemref idref="c$it"/>""" }
                    entry("nav.xhtml", """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><h1>Contents</h1><ol>${chapters.mapIndexed { index, chapter -> "<li><a href=\"chapter$index.xhtml\">${escape(chapter.title)}</a></li>" }.joinToString("")}</ol></nav></body></html>""")
                    entry("book.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">${escape(book.id)}</dc:identifier><dc:title>${escape(book.title)}</dc:title>${book.authors.joinToString("") { "<dc:creator>${escape(it)}</dc:creator>" }}<dc:language>${escape(book.language.ifBlank { "en" })}</dc:language><meta property="dcterms:modified">${java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)}</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest${imageManifest.joinToString("")}</manifest><spine>$spine</spine></package>""")
                }
                val result = EbookFiles.inspect(temp, book)
                val target = File(directory, "${java.util.UUID.randomUUID()}.epub")
                check(temp.renameTo(target)) { "Could not save download" }
                val saved = result.copy(book = result.book.copy(localFile = target.absolutePath))
                remember(saved.book)
                saved
            } finally { temp.delete() }
        }
    }
    suspend fun position(book: Ebook, chapter: Int, progress: Float, total: Int, chapterId: String = "") = change { state ->
        state.copy(books = if (state.books.any { it.id == book.id }) state.books else state.books + book,
            chapterPositions = state.chapterPositions + ("${book.id}:${chapterId.ifBlank { chapter.toString() }}" to progress.coerceIn(0f, 1f)),
            positions = state.positions + (book.id to EbookPosition(chapter, progress.coerceIn(0f, 1f), System.currentTimeMillis(), state.positions[book.id]?.finished == true || (chapter == total - 1 && progress >= .99f), chapterId)))
    }

    suspend fun track(book: Ebook, status: String, progress: Int, volumes: Int = 0) {
        val mediaId = book.anilistId ?: return
        val entry = EbookTracking(mediaId, status, progress.coerceAtLeast(0), volumes.coerceAtLeast(0))
        change { it.copy(tracking = it.tracking + (book.id to entry)) }
        flushTracking()
    }

    /** PC tracking.ts fetchEBookListCollection: only NOVEL entries, using the existing AniList account. */
    suspend fun syncReadingList() {
        check(repository.loadedProfileId == owner) { "Profile changed" }
        flushTracking()
        val auth = repository.trackers.value.anilist?.takeIf { it.accessToken != null } ?: error("Connect AniList in Settings first")
        val viewer = HeroTrackerActions.anilist(auth, "query{Viewer{id}}", buildJsonObject { })
        val userId = viewer["Viewer"]?.jsonObject?.str("id")?.toIntOrNull() ?: error("AniList account unavailable")
        val query = "query(\$id:Int){MediaListCollection(userId:\$id,type:MANGA){lists{entries{status progress progressVolumes media{id format title{english romaji}coverImage{large}description(asHtml:false)genres staff(perPage:10){edges{role node{name{full}}}}}}}}}"
        val data = HeroTrackerActions.anilist(auth, query, buildJsonObject { put("id", userId) })
        val groups = data["MediaListCollection"]?.jsonObject?.get("lists") as? JsonArray ?: return
        val books = mutableListOf<Ebook>()
        val tracking = mutableMapOf<String, EbookTracking>()
        for (group in groups) for (raw in (group.jsonObject["entries"] as? JsonArray).orEmpty()) {
            val entry = raw.jsonObject
            val media = entry["media"] as? JsonObject ?: continue
            if (media.str("format") != "NOVEL") continue
            val id = media.str("id").toIntOrNull() ?: continue
            val title = media["title"]!!.jsonObject
            val authors = (media["staff"]?.jsonObject?.get("edges") as? JsonArray).orEmpty().filter { it.jsonObject.str("role").contains("Story", true) || it.jsonObject.str("role").contains("Original", true) }.mapNotNull { it.jsonObject["node"]?.jsonObject?.get("name")?.jsonObject?.str("full") }.distinct()
            val book = Ebook("anilist:$id", title.str("english").ifBlank { title.str("romaji") }, authors,
                cover = media["coverImage"]?.jsonObject?.str("large"), description = media.str("description"),
                genres = media.strings("genres"), providerId = "anilist", anilistId = id)
            books.add(book)
            tracking[book.id] = EbookTracking(id, entry.str("status"), entry.str("progress").toIntOrNull() ?: 0, entry.str("progressVolumes").toIntOrNull() ?: 0, pending = false)
        }
        if (repository.trackers.value.anilist != auth) return
        change { state -> state.copy(books = state.books + books.filterNot { incoming -> state.books.any { it.id == incoming.id } },
            tracking = state.tracking + tracking.filterKeys { state.tracking[it]?.pending != true }) }
    }
    suspend fun flushTracking() = trackingLock.withLock {
        if (repository.loadedProfileId != owner) return@withLock
        val auth = repository.trackers.value.anilist?.takeIf { it.accessToken != null } ?: return@withLock
        val pending = repository.ebooks.value.tracking.filterValues { it.pending }
        for ((id, entry) in pending) {
            if (repository.loadedProfileId != owner || repository.trackers.value.anilist != auth) return@withLock
            val query = "mutation(\$id:Int,\$status:MediaListStatus,\$progress:Int,\$volumes:Int){SaveMediaListEntry(mediaId:\$id,status:\$status,progress:\$progress,progressVolumes:\$volumes){id}}"
            HeroTrackerActions.anilist(auth, query, buildJsonObject {
                put("id", entry.mediaId); put("status", entry.status); put("progress", entry.progress); put("volumes", entry.progressVolumes)
            })
            if (repository.trackers.value.anilist != auth) return@withLock
            change { state -> if (state.tracking[id] != entry) state else state.copy(tracking = state.tracking + (id to entry.copy(pending = false))) }
        }
    }

    /** PC providers.ts: bounded recursive source scans; Android uses persisted document-tree grants. */
    suspend fun scanFolder(tree: Uri, name: String): EbookSource = withContext(Dispatchers.IO) {
        val id = "local:$tree"
        val source = EbookSource(id, name, "local", tree.toString())
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(DocumentsContract.getTreeDocumentId(tree) to 0)
        var directories = 0
        val found = mutableListOf<Ebook>()
        while (queue.isNotEmpty() && directories++ < 4000) {
            ensureActive()
            val (parent, depth) = queue.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(0)
                    val title = cursor.getString(1).orEmpty()
                    if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth < 6) queue.add(documentId to depth + 1)
                    } else if (title.substringAfterLast('.').lowercase() in EbookFiles.extensions) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
                        // Import validates the book and keeps it available if the folder's grant disappears.
                        val parsed = EbookFiles.import(context, uri)
                        found.add(parsed.book.copy(providerId = id))
                    }
                }
            }
        }
        change { state -> state.copy(sources = state.sources.filterNot { it.id == id } + source,
            books = state.books.filterNot { old -> found.any { it.id == old.id } } + found.map { incoming -> state.books.firstOrNull { it.id == incoming.id }?.copy(providerId = id) ?: incoming }) }
        source
    }
}

internal fun JsonObject.str(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.strings(key: String): List<String> = (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
