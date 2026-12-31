package app.harbor.android.data.ebook

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EbookFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun epub(opf: String, extra: Map<String, String> = emptyMap()): File {
        val file = temporary.newFile("book-${System.nanoTime()}.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            val entries = mapOf(
                "META-INF/container.xml" to """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>""",
                "OEBPS/book.opf" to opf,
            ) + extra
            for ((path, body) in entries) { zip.putNextEntry(ZipEntry(path)); zip.write(body.toByteArray()); zip.closeEntry() }
        }
        return file
    }

    private val packageXml = """<package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/" version="3.0"><metadata><dc:title>A Harbour</dc:title><dc:creator>A. Writer</dc:creator><dc:language>en</dc:language></metadata><manifest><item id="one" href="chapter%201.xhtml"/><item id="two" href="chapter2.xhtml"/><item id="nav" href="nav.xhtml" properties="nav"/></manifest><spine><itemref idref="two"/><itemref idref="one"/></spine></package>"""

    @Test fun readsSpineOrderEncodedPathsAndNavigation() = runBlocking {
        val file = epub(packageXml, mapOf(
            "OEBPS/chapter 1.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>First</h1><p>A paragraph.</p></body></html>""",
            "OEBPS/chapter2.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>Second.</p></body></html>""",
            "OEBPS/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><nav><a href="chapter%201.xhtml#start">A beginning</a><a href="chapter2.xhtml">Another chapter</a></nav></body></html>""",
        ))
        val parsed = EbookFiles.inspect(file)
        assertEquals("A Harbour", parsed.book.title)
        assertEquals(listOf("A. Writer"), parsed.book.authors)
        assertEquals(listOf("OEBPS/chapter2.xhtml", "OEBPS/chapter 1.xhtml"), parsed.chapters.map { it.id })
        assertEquals(listOf("Another chapter", "A beginning"), parsed.chapters.map { it.title })
        assertTrue(EbookFiles.chapter(file, parsed.chapters.last()).text.contains("A paragraph."))
    }

    @Test fun excludesScriptsStylesAndNavigationFromReadingAndNarration() = runBlocking {
        val file = epub(packageXml, mapOf(
            "OEBPS/chapter 1.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><script>badScript()</script><style>badStyle</style><nav>Not the story</nav><p>The story.</p><p>More story.</p></body></html>""",
            "OEBPS/chapter2.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>Second</p></body></html>""",
        ))
        val parsed = EbookFiles.inspect(file)
        val text = EbookFiles.chapter(file, parsed.chapters.last()).text
        assertEquals("The story.\n\nMore story.", text)
    }

    @Test fun preservesUserMetadataWhenReopeningALocalBook() = runBlocking {
        val file = epub(packageXml)
        val edited = Ebook("local:id", "Edited title", listOf("Edited author"), localFile = file.absolutePath, providerId = "local")
        assertEquals(edited, EbookFiles.inspect(file, edited).book)
    }

    @Test fun fontObfuscationDoesNotPreventReadingUnencryptedChapters() = runBlocking {
        val file = epub(packageXml, mapOf("META-INF/encryption.xml" to """<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><EncryptedData xmlns="http://www.w3.org/2001/04/xmlenc#"><CipherData><CipherReference URI="OEBPS/fonts/book.ttf"/></CipherData></EncryptedData></encryption>"""))
        assertEquals(2, EbookFiles.inspect(file).chapters.size)
    }
    @Test fun externalEntitiesCannotReadLocalFiles() = runBlocking {
        val marker = temporary.newFile("private.txt").apply { writeText("must-not-leak") }
        val xml = """<!DOCTYPE package [<!ENTITY outside SYSTEM "${marker.toURI()}">]>""" + packageXml.replace("A Harbour", "&outside;")
        val parsed = EbookFiles.inspect(epub(xml))
        assertFalse(parsed.book.title.contains("must-not-leak"))
    }

    @Test fun rejectsPackagesWithNoReadingOrder() = runBlocking {
        val file = epub(packageXml.replace(Regex("<spine>[\\s\\S]*?</spine>"), "<spine/>"))
        try { EbookFiles.inspect(file); fail("Missing spine must fail") } catch (expected: IllegalArgumentException) { assertTrue(expected.message.orEmpty().contains("chapters")) }
    }

    @Test fun annotationsAndChapterResumeSurvivePersistenceAndOldSavesUseDefaults() {
        val json = Json { ignoreUnknownKeys = true }
        val passage = EbookPassage("note", "book", 2, .4f, "passage", start = 4, end = 11, body = "A note", tags = "study", reference = true)
        val state = EbookState(library = setOf("book"), favorites = setOf("book"), readLater = setOf("later"), positions = mapOf("book" to EbookPosition(2, .4f)), chapterPositions = mapOf("book:2" to .4f), passages = listOf(passage))
        assertEquals(state, json.decodeFromString(EbookState.serializer(), json.encodeToString(EbookState.serializer(), state)))
        assertEquals(EbookState(), json.decodeFromString(EbookState.serializer(), "{}"))
        assertEquals(19, json.decodeFromString(EbookReaderSettings.serializer(), "{}").fontSize)
    }
}
