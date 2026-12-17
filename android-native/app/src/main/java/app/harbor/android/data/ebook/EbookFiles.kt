package app.harbor.android.data.ebook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Html
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Mirrors PC src/lib/ebook/{epub,pdf,local-details,offline-export}.ts. No extracted ZIP paths are trusted. */
object EbookFiles {
    val importMimeTypes = arrayOf("application/epub+zip", "application/pdf", "text/plain", "text/markdown", "text/html", "application/xhtml+xml", "application/octet-stream")
    val extensions = setOf("epub", "pdf", "txt", "md", "markdown", "html", "htm", "xhtml")
    private const val MAX_FILE = 256L * 1024 * 1024
    private const val MAX_ENTRY = 24L * 1024 * 1024

    private fun xml(bytes: ByteArray) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        // Android's KXML DOM factory rejects SAX/Xerces flags and never resolves external entities.
        // JVM providers use the flags; unknown providers must support them to parse untrusted books.
        for (feature in listOf("http://xml.org/sax/features/external-general-entities", "http://xml.org/sax/features/external-parameter-entities", "http://apache.org/xml/features/nonvalidating/load-external-dtd")) {
            try { setFeature(feature, false) }
            catch (unsupported: javax.xml.parsers.ParserConfigurationException) {
                if (javaClass.name != "org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl") throw unsupported
            }
        }
        isExpandEntityReferences = false
    }.newDocumentBuilder().apply {
        setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
    }.parse(ByteArrayInputStream(bytes))

    private fun Element.children(tag: String): List<Element> = getElementsByTagNameNS("*", tag).let { nodes ->
        (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun ZipFile.bytes(path: String): ByteArray {
        val entry = getEntry(path) ?: error("Missing EPUB resource: $path")
        require(entry.size <= MAX_ENTRY) { "EPUB resource is too large" }
        return getInputStream(entry).use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size().toLong() + count <= MAX_ENTRY) { "EPUB resource is too large" }
                output.write(buffer, 0, count)
            }
            val data = output.toByteArray()
            require(data.size <= MAX_ENTRY) { "EPUB resource is too large" }
            data
        }
    }

    private fun resolve(base: String, href: String): String {
        val decoded = java.net.URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8")
        if (decoded.isEmpty()) return base
        val path = java.net.URI(null, null, "/$base", null).resolve(java.net.URI(null, null, decoded, null)).normalize().path.removePrefix("/")
        require(!path.startsWith("../") && !decoded.contains('\\')) { "Invalid EPUB path" }
        return path
    }

    private fun opf(zip: ZipFile): Pair<String, Element> {
        if (zip.getEntry("META-INF/encryption.xml") != null) {
            val encrypted = xml(zip.bytes("META-INF/encryption.xml")).documentElement.children("CipherReference")
            // EPUB font obfuscation does not encrypt the story. The reader supplies its own font.
            require(encrypted.isNotEmpty() && encrypted.all { reference ->
                reference.getAttribute("URI").substringBefore('?').substringAfterLast('.').lowercase() in setOf("ttf", "otf", "woff", "woff2")
            }) { "DRM-encrypted EPUB content is not supported" }
        }
        val container = xml(zip.bytes("META-INF/container.xml")).documentElement
        val path = container.children("rootfile").firstOrNull()?.getAttribute("full-path")
            ?.takeIf { it.isNotBlank() } ?: error("EPUB has no package document")
        return path to xml(zip.bytes(path)).documentElement
    }

    private data class TocTarget(val path: String, val fragment: String, val title: String)

    /** Table-of-contents links in reading order (EPUB 3 nav, else EPUB 2 NCX), as PC epub.ts navigationLinks. */
    private fun tocTargets(zip: ZipFile, opfPath: String, root: Element): List<TocTarget> {
        val manifest = root.children("item")
        fun fragmentOf(href: String) = runCatching { java.net.URLDecoder.decode(href.substringAfter('#', ""), "UTF-8") }.getOrDefault("")
        manifest.firstOrNull { it.getAttribute("properties").split(' ').contains("nav") }?.let { nav ->
            val navPath = resolve(opfPath, nav.getAttribute("href"))
            val doc = runCatching { xml(zip.bytes(navPath)).documentElement }.getOrNull()
            val tocNav = doc?.children("nav")?.firstOrNull { el ->
                el.getAttribute("epub:type").split(' ').contains("toc") || el.getAttributeNS("http://www.idpf.org/2007/ops", "type").split(' ').contains("toc") ||
                    el.getAttribute("role").split(' ').contains("doc-toc")
            } ?: doc?.children("nav")?.firstOrNull()
            val links = tocNav?.children("a").orEmpty().mapNotNull { a ->
                val href = a.getAttribute("href").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                runCatching { TocTarget(resolve(navPath, href), fragmentOf(href), a.textContent.trim()) }.getOrNull()
            }
            if (links.isNotEmpty()) return links
        }
        manifest.firstOrNull { it.getAttribute("media-type") == "application/x-dtbncx+xml" }?.let { ncx ->
            val navPath = resolve(opfPath, ncx.getAttribute("href"))
            val points = runCatching { xml(zip.bytes(navPath)).documentElement.children("navPoint") }.getOrNull().orEmpty()
            return points.mapNotNull { point ->
                val src = point.children("content").firstOrNull()?.getAttribute("src")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = point.children("text").firstOrNull()?.textContent?.trim().orEmpty()
                runCatching { TocTarget(resolve(navPath, src), fragmentOf(src), label) }.getOrNull()
            }
        }
        return emptyList()
    }

    private fun image(zip: ZipFile, path: String): String? = runCatching {
        val extension = path.substringAfterLast('.').lowercase()
        val type = when (extension) { "png" -> "image/png"; "gif" -> "image/gif"; "webp" -> "image/webp"; "jpg", "jpeg" -> "image/jpeg"; else -> return null }
        "data:$type;base64," + Base64.encodeToString(zip.bytes(path), Base64.NO_WRAP)
    }.getOrNull()

    suspend fun inspect(file: File, original: Ebook? = null): EbookPackage = withContext(Dispatchers.IO) {
        require(file.length() in 1..MAX_FILE) { "Empty or oversized book" }
        if (file.extension.equals("pdf", true)) {
            val count = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { it.pageCount }
            }
            require(count > 0) { "PDF contains no pages" }
            val book = original?.copy(localFile = file.absolutePath, format = "pdf")
                ?: Ebook("local:${file.nameWithoutExtension}", file.nameWithoutExtension, providerId = "local", localFile = file.absolutePath, format = "pdf")
            return@withContext EbookPackage(book, List(count) { EbookChapter(it.toString(), "Page ${it + 1}") })
        }
        if (file.extension.lowercase() in extensions - setOf("epub", "pdf")) {
            require(file.length() <= MAX_ENTRY) { "Text book exceeds 24 MB" }
            val book = (original ?: Ebook("local:${file.nameWithoutExtension}", file.nameWithoutExtension, providerId = "local")).copy(localFile = file.absolutePath, format = file.extension.lowercase())
            return@withContext EbookPackage(book, listOf(EbookChapter("text", book.title)))
        }
        ZipFile(file).use { zip ->
            require(zip.size() <= 20_000) { "EPUB contains too many resources" }
            require(zip.entries().asSequence().sumOf { it.size.coerceAtLeast(0) } <= 512L * 1024 * 1024) { "EPUB expands beyond 512 MB" }
            val (path, root) = opf(zip)
            val manifest = root.children("item").associateBy { it.getAttribute("id") }
            val titles = mutableMapOf<String, String>()
            manifest.values.firstOrNull { it.getAttribute("properties").split(' ').contains("nav") }?.let { nav ->
                val navPath = resolve(path, nav.getAttribute("href"))
                runCatching { xml(zip.bytes(navPath)).documentElement.children("a") }.getOrNull()?.forEach { a ->
                    titles.putIfAbsent(resolve(navPath, a.getAttribute("href")), a.textContent.trim())
                }
            }
            manifest.values.firstOrNull { it.getAttribute("media-type") == "application/x-dtbncx+xml" }?.let { ncx ->
                val navPath = resolve(path, ncx.getAttribute("href"))
                runCatching { xml(zip.bytes(navPath)).documentElement.children("navPoint") }.getOrNull()?.forEach { point ->
                    val target = point.children("content").firstOrNull()?.getAttribute("src")
                    val label = point.children("text").firstOrNull()?.textContent
                    if (!target.isNullOrBlank() && !label.isNullOrBlank()) titles.putIfAbsent(resolve(navPath, target), label)
                }
            }
            val spineChapters = root.children("itemref").filter { it.getAttribute("linear") != "no" }.mapNotNull { ref ->
                manifest[ref.getAttribute("idref")]?.let { item ->
                    val chapterPath = resolve(path, item.getAttribute("href"))
                    val heading = titles[chapterPath] ?: runCatching {
                        val page = xml(zip.bytes(chapterPath)).documentElement
                        (page.children("h1").firstOrNull() ?: page.children("h2").firstOrNull() ?: page.children("title").firstOrNull())?.textContent?.trim()
                    }.getOrNull()
                    EbookChapter(chapterPath, heading?.takeIf { it.isNotBlank() } ?: "Chapter ${ref.getAttribute("idref")}")
                }
            }
            // Gutenberg and many other EPUBs put several chapters in one spine file and point the table of
            // contents at anchors inside it. PC (epub.ts) cuts chapters at those targets; mirror that so
            // e.g. The Great Gatsby reads as its nine chapters instead of four files.
            val targets = runCatching { tocTargets(zip, path, root) }.getOrDefault(emptyList())
                .distinctBy { it.path to it.fragment }
            val chapters = spineChapters.flatMap { chapter ->
                val inFile = targets.filter { it.path == chapter.id }
                if (inFile.size < 2 || inFile.none { it.fragment.isNotEmpty() }) listOf(chapter)
                else inFile.map { target ->
                    EbookChapter("${chapter.id}#${target.fragment}", target.title.ifBlank { chapter.title })
                }
            }
            require(chapters.isNotEmpty()) { "EPUB contains no readable chapters" }
            val coverId = root.children("meta").firstOrNull { it.getAttribute("name") == "cover" }?.getAttribute("content")
            val cover = manifest.values.firstOrNull { it.getAttribute("properties").split(' ').contains("cover-image") }
                ?: manifest[coverId]
            val coverData = if (original?.localFile != null) original.cover else cover?.let { item ->
                runCatching {
                    val resource = resolve(path, item.getAttribute("href"))
                    val data = zip.bytes(resource)
                    val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
                    val directory = File(file.parentFile, "covers").apply { mkdirs() }
                    val extension = resource.substringAfterLast('.').lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: return@runCatching null
                    val saved = File(directory, "$hash.$extension")
                    if (!saved.exists()) saved.writeBytes(data)
                    Uri.fromFile(saved).toString()
                }.getOrNull()
            }
            val book = (original ?: Ebook("local:${file.nameWithoutExtension}", file.nameWithoutExtension, providerId = "local")).copy(
                title = root.children("title").firstOrNull()?.textContent?.trim()?.takeIf { it.isNotBlank() } ?: original?.title ?: file.nameWithoutExtension,
                authors = root.children("creator").map { it.textContent.trim() }.ifEmpty { original?.authors.orEmpty() },
                description = root.children("description").firstOrNull()?.textContent ?: original?.description.orEmpty(),
                language = root.children("language").firstOrNull()?.textContent ?: original?.language.orEmpty(),
                cover = coverData ?: original?.cover,
                localFile = file.absolutePath,
            )
            EbookPackage(if (original?.localFile != null) original else book, chapters)
        }
    }

    suspend fun chapter(file: File, chapter: EbookChapter): EbookContent = withContext(Dispatchers.IO) {
        if (!file.extension.equals("epub", true)) {
            require(file.length() <= MAX_ENTRY) { "Text book exceeds 24 MB" }
            val text = file.readText().removePrefix("\uFEFF")
            return@withContext EbookContent(when (file.extension.lowercase()) {
                "html", "htm", "xhtml" -> plainHtml(text.replace(Regex("<(script|style)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), ""))
                "md", "markdown" -> text.replace(Regex("(?m)^#{1,6}\\s+"), "").replace(Regex("!\\[([^]]*)]\\([^)]*\\)"), "$1").replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
                else -> text
            })
        }
        ZipFile(file).use { zip ->
            // "path#fragment" chapters are TOC sections inside one file: read from this anchor up to the
            // next TOC anchor in the same file (the first section also takes any text before it).
            val chapterPath = chapter.id.substringBefore('#')
            val fragment = if ('#' in chapter.id) chapter.id.substringAfter('#') else null
            var collecting = true
            var stopAt: String? = null
            if (fragment != null) {
                val (opfPath, opfRoot) = opf(zip)
                val frags = runCatching { tocTargets(zip, opfPath, opfRoot) }.getOrDefault(emptyList())
                    .filter { it.path == chapterPath }.map { it.fragment }.distinct()
                val at = frags.indexOf(fragment)
                collecting = at <= 0
                stopAt = frags.getOrNull(at + 1)
            }
            val root = xml(zip.bytes(chapterPath)).documentElement
            val body = root.children("body").firstOrNull() ?: root
            val text = StringBuilder()
            val images = mutableListOf<String>()
            var finished = false
            fun visit(node: Node) {
                if (finished) return
                if (node is Element && fragment != null) {
                    val id = node.getAttribute("id").ifEmpty { if (node.localName.equals("a", true)) node.getAttribute("name") else "" }
                    if (id.isNotEmpty()) {
                        if (stopAt != null && id == stopAt) { finished = true; return }
                        if (id == fragment) collecting = true
                    }
                }
                if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) { if (collecting) text.append(node.nodeValue); return }
                val tag = node.localName?.lowercase()
                if (tag in setOf("script", "style", "nav", "noscript")) return
                if (node is Element && tag == "img" && collecting) {
                    image(zip, resolve(chapterPath, node.getAttribute("src")))?.let { images.add(it) }
                }
                // Cover pages (Project Gutenberg's among them) draw the picture as an SVG <image>.
                if (node is Element && tag == "image" && collecting) {
                    val href = node.getAttributeNS("http://www.w3.org/1999/xlink", "href")
                        .ifEmpty { node.getAttribute("xlink:href") }.ifEmpty { node.getAttribute("href") }
                    if (href.isNotEmpty()) image(zip, resolve(chapterPath, href))?.let { images.add(it) }
                }
                val block = tag in setOf("p", "div", "br", "h1", "h2", "h3", "li", "blockquote", "section", "tr")
                if (block) text.append('\n')
                for (i in 0 until node.childNodes.length) visit(node.childNodes.item(i))
                if (block) text.append('\n')
            }
            visit(body)
            EbookContent(text.toString().replace(Regex("[\\t ]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n\n").trim(), images)
        }
    }

    suspend fun import(context: Context, uri: Uri): EbookPackage = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }.orEmpty()
        val type = context.contentResolver.getType(uri)
        val extension = when {
            name.endsWith(".pdf", true) || type == "application/pdf" -> "pdf"
            name.endsWith(".epub", true) || type == "application/epub+zip" -> "epub"
            name.substringAfterLast('.').lowercase() in extensions -> name.substringAfterLast('.').lowercase()
            type == "text/plain" -> "txt"
            type == "text/html" -> "html"
            else -> error("Choose an EPUB, PDF, text, Markdown, or HTML file")
        }
        val dir = File(context.filesDir, "ebooks").apply { mkdirs() }
        val temp = File.createTempFile("import-", ".$extension", dir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> copyBounded(input, temp) } ?: error("Cannot read this file")
            val digest = MessageDigest.getInstance("SHA-256")
            temp.inputStream().use { input -> val buffer = ByteArray(8192); while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val target = File(dir, "$hash.$extension")
            val parsed = inspect(temp, Ebook("local:$hash", name.substringBeforeLast('.').ifBlank { "Untitled eBook" }, providerId = "local", format = extension))
            if (!target.exists()) check(temp.renameTo(target)) { "Could not save imported book" }
            parsed.copy(book = parsed.book.copy(localFile = target.absolutePath))
        } finally { temp.delete() }
    }

    fun copyBounded(input: InputStream, target: File) {
        target.outputStream().use { output ->
            val buffer = ByteArray(8192)
            var size = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                require(size <= MAX_FILE) { "Book exceeds 256 MB" }
                output.write(buffer, 0, count)
            }
        }
    }

    /** Android exposes the PDF text layer starting at API 35; older devices still render every page. */
    suspend fun pdfText(file: File, index: Int): EbookContent = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT < 35) return@withContext EbookContent("")
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(index.coerceIn(0, renderer.pageCount - 1)).use { page ->
                    EbookContent(page.textContents.joinToString("\n\n") { it.text })
                }
            }
        }
    }
    suspend fun renderPdf(file: File, page: Int, width: Int): Bitmap = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(page.coerceIn(0, renderer.pageCount - 1)).use { source ->
                    val w = width.coerceIn(320, 1800)
                    val h = (w.toFloat() / source.width * source.height).toInt().coerceIn(1, 3600)
                    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                        eraseColor(Color.WHITE)
                        source.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }

    fun plainHtml(html: String): String = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().trim()
}
