// Mirrors PC src/lib/manga/sources/local.ts and src/lib/manga/sources/cbz.ts.
// Reads local SAF folders (DocumentFile) and CBZ/ZIP archives on Android.
package app.harbor.android.data.manga

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

@Serializable
data class LocalMangaSourceConfig(
    val id: String,
    val name: String,
    val treeUri: String,
)

private val IMG_RE = Regex("\\.(jpe?g|png|webp|gif|avif|bmp)$", RegexOption.IGNORE_CASE)
private val ARCHIVE_RE = Regex("\\.(cbz|zip)$", RegexOption.IGNORE_CASE)
private val COVER_RE = Regex("^cover\\.(jpe?g|png|webp|avif)$", RegexOption.IGNORE_CASE)

private fun naturalCompare(a: String, b: String): Int {
    val re = Regex("(\\d+|\\D+)")
    val pa = re.findAll(a).map { it.value }.toList()
    val pb = re.findAll(b).map { it.value }.toList()
    val n = minOf(pa.size, pb.size)
    for (i in 0 until n) {
        val na = pa[i].toLongOrNull()
        val nb = pb[i].toLongOrNull()
        val cmp = if (na != null && nb != null) na.compareTo(nb)
        else pa[i].compareTo(pb[i], ignoreCase = true)
        if (cmp != 0) return cmp
    }
    return pa.size.compareTo(pb.size)
}

class LocalMangaProvider(
    private val context: Context,
    val config: LocalMangaSourceConfig,
) : MangaProvider {
    override val id: String = config.id
    override val name: String = config.name
    override val lang: String = "all"
    override val baseUrl: String = config.treeUri

    private fun rootDoc(): DocumentFile? =
        runCatching { DocumentFile.fromTreeUri(context, Uri.parse(config.treeUri)) }.getOrNull()

    private fun findCover(dir: DocumentFile): String? {
        val children = dir.listFiles().sortedWith { a, b -> naturalCompare(a.name.orEmpty(), b.name.orEmpty()) }
        val images = children.filter { it.isFile && IMG_RE.containsMatchIn(it.name.orEmpty()) }
        images.firstOrNull { COVER_RE.containsMatchIn(it.name.orEmpty()) }?.let { return it.uri.toString() }
        images.firstOrNull()?.let { return it.uri.toString() }
        for (sub in children.filter { it.isDirectory }) {
            val subImgs = sub.listFiles()
                .filter { it.isFile && IMG_RE.containsMatchIn(it.name.orEmpty()) }
                .sortedWith { a, b -> naturalCompare(a.name.orEmpty(), b.name.orEmpty()) }
            subImgs.firstOrNull()?.let { return it.uri.toString() }
        }
        return null
    }

    private fun extractFirstCbzImage(archiveUri: Uri, key: String): String? {
        val cacheDir = File(context.cacheDir, "cbz_covers").apply { mkdirs() }
        val out = File(cacheDir, "${key.hashCode().toUInt().toString(16)}.img")
        if (out.exists() && out.length() > 0) return Uri.fromFile(out).toString()
        return runCatching {
            val entries = mutableListOf<Pair<String, ByteArray>>()
            context.contentResolver.openInputStream(archiveUri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && IMG_RE.containsMatchIn(entry.name)) {
                            entries += entry.name to zis.readBytes()
                            if (entries.size >= 8) break
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            val first = entries.sortedWith { a, b -> naturalCompare(a.first, b.first) }.firstOrNull() ?: return null
            out.writeBytes(first.second)
            Uri.fromFile(out).toString()
        }.getOrNull()
    }

    private fun listAllManga(): List<MangaSummary> {
        val root = rootDoc() ?: return emptyList()
        val children = root.listFiles().sortedWith { a, b -> naturalCompare(a.name.orEmpty(), b.name.orEmpty()) }
        val out = mutableListOf<MangaSummary>()
        for (child in children) {
            val title = child.name?.takeIf { it.isNotBlank() } ?: continue
            if (child.isDirectory) {
                out += MangaSummary(
                    id = "dir::${child.uri}",
                    title = title,
                    cover = findCover(child),
                    sourceId = id,
                )
            } else if (child.isFile && ARCHIVE_RE.containsMatchIn(title)) {
                val cleanTitle = title.replace(ARCHIVE_RE, "")
                out += MangaSummary(
                    id = "cbz::${child.uri}",
                    title = cleanTitle,
                    cover = extractFirstCbzImage(child.uri, child.uri.toString()),
                    sourceId = id,
                )
            }
        }
        return out
    }

    override suspend fun popular(offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        if (offset > 0) emptyList() else listAllManga()
    }

    override suspend fun search(query: String, offset: Int, tagId: String?): List<MangaSummary> = withContext(Dispatchers.IO) {
        if (offset > 0) return@withContext emptyList()
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) listAllManga()
        else listAllManga().filter { it.title.lowercase(Locale.ROOT).contains(q) }
    }

    override suspend fun detail(id: String): MangaSummary? = withContext(Dispatchers.IO) {
        listAllManga().firstOrNull { it.id == id }
    }

    override suspend fun chapters(id: String, refresh: Boolean): List<MangaChapter> = withContext(Dispatchers.IO) {
        when {
            id.startsWith("cbz::") -> {
                val uriStr = id.removePrefix("cbz::")
                val doc = DocumentFile.fromSingleUri(context, Uri.parse(uriStr))
                val name = doc?.name?.replace(ARCHIVE_RE, "") ?: "Chapter 1"
                listOf(
                    MangaChapter(
                        id = "cbz::$uriStr",
                        chapter = Regex("(\\d+(?:\\.\\d+)?)").find(name)?.value ?: "1",
                        title = name,
                        language = "all",
                        downloaded = true,
                    ),
                )
            }
            id.startsWith("dir::") -> {
                val uriStr = id.removePrefix("dir::")
                val dir = DocumentFile.fromTreeUri(context, Uri.parse(uriStr))
                    ?: DocumentFile.fromSingleUri(context, Uri.parse(uriStr))
                    ?: return@withContext emptyList()
                val children = dir.listFiles().sortedWith { a, b -> naturalCompare(a.name.orEmpty(), b.name.orEmpty()) }
                val out = mutableListOf<MangaChapter>()
                val directImages = children.filter {
                    it.isFile && IMG_RE.containsMatchIn(it.name.orEmpty()) && !COVER_RE.containsMatchIn(it.name.orEmpty())
                }
                if (directImages.isNotEmpty()) {
                    out += MangaChapter(
                        id = "dir::$uriStr",
                        chapter = "1",
                        title = dir.name ?: "Chapter 1",
                        pages = directImages.size,
                        language = "all",
                        downloaded = true,
                    )
                }
                for (child in children) {
                    val cname = child.name.orEmpty()
                    if (child.isDirectory) {
                        val imgs = child.listFiles().count { it.isFile && IMG_RE.containsMatchIn(it.name.orEmpty()) }
                        if (imgs > 0) {
                            out += MangaChapter(
                                id = "dir::${child.uri}",
                                chapter = Regex("(\\d+(?:\\.\\d+)?)").find(cname)?.value,
                                title = cname,
                                pages = imgs,
                                language = "all",
                                downloaded = true,
                            )
                        }
                    } else if (child.isFile && ARCHIVE_RE.containsMatchIn(cname)) {
                        val clean = cname.replace(ARCHIVE_RE, "")
                        out += MangaChapter(
                            id = "cbz::${child.uri}",
                            chapter = Regex("(\\d+(?:\\.\\d+)?)").find(clean)?.value,
                            title = clean,
                            language = "all",
                            downloaded = true,
                        )
                    }
                }
                out.reversed()
            }
            else -> emptyList()
        }
    }

    override suspend fun pageUrls(chapterId: String): List<MangaPage> = withContext(Dispatchers.IO) {
        when {
            chapterId.startsWith("dir::") -> {
                val uri = Uri.parse(chapterId.removePrefix("dir::"))
                val dir = DocumentFile.fromTreeUri(context, uri)
                    ?: DocumentFile.fromSingleUri(context, uri)
                    ?: return@withContext emptyList()
                dir.listFiles()
                    .filter { it.isFile && IMG_RE.containsMatchIn(it.name.orEmpty()) && !COVER_RE.containsMatchIn(it.name.orEmpty()) }
                    .sortedWith { a, b -> naturalCompare(a.name.orEmpty(), b.name.orEmpty()) }
                    .map { MangaPage(url = it.uri.toString()) }
            }
            chapterId.startsWith("cbz::") -> {
                val uri = Uri.parse(chapterId.removePrefix("cbz::"))
                extractCbzPages(uri)
            }
            else -> emptyList()
        }
    }

    private fun extractCbzPages(archiveUri: Uri): List<MangaPage> {
        val dirKey = archiveUri.toString().hashCode().toUInt().toString(16)
        val outDir = File(context.cacheDir, "cbz_pages/$dirKey").apply { mkdirs() }
        val existing = outDir.listFiles()?.filter { it.isFile && IMG_RE.containsMatchIn(it.name) }
            ?.sortedWith { a, b -> naturalCompare(a.name, b.name) }
        if (!existing.isNullOrEmpty()) {
            return existing.map { MangaPage(url = Uri.fromFile(it).toString()) }
        }
        val entries = mutableListOf<Pair<String, File>>()
        runCatching {
            context.contentResolver.openInputStream(archiveUri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && IMG_RE.containsMatchIn(entry.name)) {
                            val safeName = entry.name.replace('/', '_').replace('\\', '_').replace(Regex("[^a-zA-Z0-9._-]"), "_")
                            val file = File(outDir, safeName)
                            file.writeBytes(zis.readBytes())
                            entries += entry.name to file
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }
        return entries.sortedWith { a, b -> naturalCompare(a.first, b.first) }
            .map { MangaPage(url = Uri.fromFile(it.second).toString()) }
    }
}
