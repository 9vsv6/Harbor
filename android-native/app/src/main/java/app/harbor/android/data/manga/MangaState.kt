// Mirrors PC src/lib/manga-progress.ts, src/lib/manga-bookmarks.ts, src/lib/manga-favorites.tsx,
// src/lib/manga-lists.ts, src/lib/manga-downloads.ts, src/lib/manga/individual-pages.ts,
// src/lib/manga/private-reading.ts, src/views/manga/manga-reader/reader-prefs.ts,
// and src/components/reader-background/reader-background-store.ts.
package app.harbor.android.data.manga

import android.content.Context
import android.net.Uri
import app.harbor.android.data.Net
import app.harbor.android.data.Net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.Request
import java.io.File

@Serializable
data class MangaProgressEntry(
    val id: String,
    val title: String,
    val cover: String? = null,
    val sourceId: String? = null,
    val chapterId: String,
    val chapterNumber: String? = null,
    val chapterLabel: String,
    val page: Int,
    val totalPages: Int,
    val fraction: Float = 0f,
    val updatedAt: Long = System.currentTimeMillis(),
    /** This chapter is finished; not necessarily the entire title. */
    val completed: Boolean = false,
    val upNext: Boolean = false,
    val titleStatus: String? = null,
    /** Manual completion is independent of actual chapter progress. */
    val manualTitleStatus: Boolean = false,
)

@Serializable
data class MangaBookmark(
    val id: String,
    val mangaId: String,
    val title: String,
    val cover: String? = null,
    val sourceId: String? = null,
    val chapterId: String,
    val chapterNumber: String? = null,
    val chapterLabel: String,
    val page: Int,
    val totalPages: Int,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class MangaFavorite(
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val cover: String? = null,
    val sourceId: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class MangaCustomListItem(
    val id: String,
    val title: String,
    val cover: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class MangaCustomList(
    val id: String,
    val name: String,
    val items: List<MangaCustomListItem> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** When it last changed; 0 since it was made. */
    val updatedAt: Long = 0,
)

@Serializable
data class DownloadedChapter(
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val mangaCover: String? = null,
    val chapterNumber: String? = null,
    val chapterLabel: String,
    val totalPages: Int,
    val sizeBytes: Long,
    val downloadedAt: Long = System.currentTimeMillis(),
    val upscaled: Boolean = false,
)

@Serializable
data class SavedIndividualPage(
    val id: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterLabel: String,
    val pageNumber: Int,
    val filePath: String,
    val savedAt: Long = System.currentTimeMillis(),
)

enum class ReaderMode(val id: String, val label: String) {
    LONG("long", "Long strip"),
    LONG_H("long-h", "Horizontal strip"),
    PAGED("paged", "Single page"),
    DOUBLE("double", "Double page"),
    BOOK("book", "Book"),
}

enum class ReaderFit(val id: String, val label: String) {
    WIDTH("width", "Fit width"),
    HEIGHT("height", "Fit height"),
    ORIGINAL("original", "Original"),
}

enum class ReaderBg(val id: String, val label: String, val hex: Long) {
    DARK("dark", "Dark", 0xFF0B0B0DL),
    GRAY("gray", "Gray", 0xFF262626L),
    LIGHT("light", "Light", 0xFFF5F5F5L),
}

/** Where the reader has its pages to drag through. */
enum class ReaderBarPlace(val id: String, val label: String) {
    SIDE("side", "Side"),
    BOTTOM("bottom", "Bottom"),
}

@Serializable
data class ReaderPrefs(
    val mode: String = "long",
    val fit: String = "width",
    val bg: String = "dark",
    val zoom: Float = 1f,
    val rtl: Boolean = true,
    val autoNextChapter: Boolean = true,
    val doubleGap: Int = 0,
    val smartSpreads: Boolean = true,
    val singleCover: Boolean = false,
    val flipSound: Boolean = true,
    val focusMode: Boolean = false,
    val cropBorders: Boolean = false,
    val privateReading: Boolean = false,
    val hideChapterEndHint: Boolean = false,
    val enablePageDownload: Boolean = false,
    val customBgPath: String? = null,
    val night: NightReading = NightReading(),
    val bar: String = "side",
) {
    val barPlace: ReaderBarPlace get() = ReaderBarPlace.entries.firstOrNull { it.id == bar } ?: ReaderBarPlace.SIDE
    val readerMode: ReaderMode get() = ReaderMode.entries.firstOrNull { it.id == mode } ?: ReaderMode.LONG
    val readerFit: ReaderFit get() = ReaderFit.entries.firstOrNull { it.id == fit } ?: ReaderFit.WIDTH
    val readerBg: ReaderBg get() = ReaderBg.entries.firstOrNull { it.id == bg } ?: ReaderBg.DARK
}

data class DownloadTaskProgress(
    val chapterId: String,
    val mangaTitle: String,
    val chapterLabel: String,
    val done: Int,
    val total: Int,
)

object MangaState {
    private lateinit var appContext: Context
    private lateinit var dir: File
    private lateinit var downloadsDir: File
    private lateinit var savedPagesDir: File
    private lateinit var bgFile: File

    private val _progress = MutableStateFlow<List<MangaProgressEntry>>(emptyList())
    val progress: StateFlow<List<MangaProgressEntry>> = _progress.asStateFlow()

    private val _readChapters = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val readChapters: StateFlow<Map<String, Set<String>>> = _readChapters.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<MangaBookmark>>(emptyList())
    val bookmarks: StateFlow<List<MangaBookmark>> = _bookmarks.asStateFlow()

    private val _favorites = MutableStateFlow<List<MangaFavorite>>(emptyList())
    val favorites: StateFlow<List<MangaFavorite>> = _favorites.asStateFlow()

    private val _lists = MutableStateFlow<List<MangaCustomList>>(emptyList())
    val lists: StateFlow<List<MangaCustomList>> = _lists.asStateFlow()

    private val _downloads = MutableStateFlow<List<DownloadedChapter>>(emptyList())
    val downloads: StateFlow<List<DownloadedChapter>> = _downloads.asStateFlow()

    private val _activeDownloads = MutableStateFlow<Map<String, DownloadTaskProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, DownloadTaskProgress>> = _activeDownloads.asStateFlow()

    private val _savedPages = MutableStateFlow<List<SavedIndividualPage>>(emptyList())
    val savedPages: StateFlow<List<SavedIndividualPage>> = _savedPages.asStateFlow()

    private val _prefs = MutableStateFlow(ReaderPrefs())
    val prefs: StateFlow<ReaderPrefs> = _prefs.asStateFlow()

    /** The tracker entry picked by hand for a title, by [MangaTrackerMatches.key]; [MangaTrackerMatches.NONE] for one not to sync. */
    private val _trackerMatches = MutableStateFlow<Map<String, Int>>(emptyMap())

    fun trackerMatch(tracker: MangaTracker, title: String): Int? = trackerMatch(tracker.key, title)

    fun trackerMatch(tracker: String, title: String): Int? = _trackerMatches.value[MangaTrackerMatches.key(tracker, title)]

    fun setTrackerMatch(tracker: MangaTracker, title: String, id: Int) = setTrackerMatch(tracker.key, title, id)

    fun setTrackerMatch(tracker: String, title: String, id: Int) {
        val next = _trackerMatches.value + (MangaTrackerMatches.key(tracker, title) to id)
        _trackerMatches.value = next
        save("tracker_matches.json", MapSerializer(String.serializer(), Int.serializer()), next)
    }

    /** Adds a restored library in one go; see [MihonRestore.merge]. False when it couldn't be saved, and then nothing changed. */
    suspend fun addLibrary(incoming: MangaLibraryData): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + progressFile) {
        val before = library()
        val merged = MihonRestore.merge(before, incoming)
        if (writeLibrary(merged)) {
            _favorites.value = merged.favorites
            _lists.value = merged.lists
            _readChapters.value = merged.readChapters
            _progress.value = merged.progress
            _bookmarks.value = merged.bookmarks
            _trackerMatches.value = merged.trackerMatches
            true
        } else {
            writeLibrary(before)
            false
        }
    }

    private fun library() = MangaLibraryData(_favorites.value, _lists.value, _readChapters.value, _progress.value, _bookmarks.value, _trackerMatches.value)

    /** Each file is written beside the old one first, so a full disk can't leave half of one. */
    private fun writeLibrary(data: MangaLibraryData): Boolean = runCatching {
        val files = listOf(
            "favorites.json" to Net.json.encodeToString(ListSerializer(MangaFavorite.serializer()), data.favorites),
            "lists.json" to Net.json.encodeToString(ListSerializer(MangaCustomList.serializer()), data.lists),
            "read_chapters.json" to Net.json.encodeToString(MapSerializer(String.serializer(), SetSerializer(String.serializer())), data.readChapters),
            "progress.json" to Net.json.encodeToString(ListSerializer(MangaProgressEntry.serializer()), data.progress),
            "bookmarks.json" to Net.json.encodeToString(ListSerializer(MangaBookmark.serializer()), data.bookmarks),
            "tracker_matches.json" to Net.json.encodeToString(MapSerializer(String.serializer(), Int.serializer()), data.trackerMatches),
        ).map { (name, text) -> File(dir, "$name.new").apply { writeText(text) } to File(dir, name) }
        files.forEach { (fresh, file) -> check(fresh.renameTo(file)) }
    }.isSuccess

    private val _syncToast = MutableStateFlow<String?>(null)
    val syncToast: StateFlow<String?> = _syncToast.asStateFlow()

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        dir = File(appContext.filesDir, "manga_state").apply { mkdirs() }
        downloadsDir = File(appContext.filesDir, "manga_downloads").apply { mkdirs() }
        savedPagesDir = File(appContext.filesDir, "manga_saved_pages").apply { mkdirs() }
        bgFile = File(dir, "reader_background.jpg")
        MetronSync.init(dir)

        _progress.value = load("progress.json", ListSerializer(MangaProgressEntry.serializer()), emptyList())
            .map { it.copy(chapterLabel = tidyChapterLabel(it.chapterNumber, it.chapterLabel)) }
        _readChapters.value = load(
            "read_chapters.json",
            MapSerializer(String.serializer(), SetSerializer(String.serializer())),
            emptyMap(),
        )
        _bookmarks.value = load("bookmarks.json", ListSerializer(MangaBookmark.serializer()), emptyList())
        _favorites.value = load("favorites.json", ListSerializer(MangaFavorite.serializer()), emptyList())
        _lists.value = load("lists.json", ListSerializer(MangaCustomList.serializer()), emptyList())
        _downloads.value = load("downloads.json", ListSerializer(DownloadedChapter.serializer()), emptyList())
        _savedPages.value = load("saved_pages.json", ListSerializer(SavedIndividualPage.serializer()), emptyList())
        _trackerMatches.value = load("tracker_matches.json", MapSerializer(String.serializer(), Int.serializer()), emptyMap())
        _prefs.value = load("reader_prefs.json", ReaderPrefs.serializer(), ReaderPrefs())
        removedHistory = load("removed_history.json", MapSerializer(String.serializer(), Long.serializer()), emptyMap())
        loaded = !damaged
    }

    /** Everything saved was read. Until then, and when a file was damaged, an empty library says nothing to the account. */
    @Volatile var loaded = false
        private set
    private var damaged = false
    /** When each title of a Suwayomi server was taken out of the history here. */
    private var removedHistory: Map<String, Long> = emptyMap()

    // ---- What the Harbor account brings (ProfileSyncMedia) ----

    fun replaceReading(progress: List<MangaProgressEntry>, read: Map<String, Set<String>>) {
        _progress.value = progress
        _readChapters.value = read
        saveProgress()
        save("read_chapters.json", MapSerializer(String.serializer(), SetSerializer(String.serializer())), read)
    }

    fun replaceMarks(favorites: List<MangaFavorite>, bookmarks: List<MangaBookmark>) {
        _favorites.value = favorites
        _bookmarks.value = bookmarks
        save("favorites.json", ListSerializer(MangaFavorite.serializer()), favorites)
        save("bookmarks.json", ListSerializer(MangaBookmark.serializer()), bookmarks)
    }

    fun replaceLists(lists: List<MangaCustomList>) {
        _lists.value = lists
        save("lists.json", ListSerializer(MangaCustomList.serializer()), lists)
    }

    private fun <T> load(name: String, ser: kotlinx.serialization.KSerializer<T>, default: T): T = runCatching {
        val f = File(dir, name)
        if (!f.exists()) default else Net.json.decodeFromString(ser, f.readText())
    }.getOrElse { damaged = true; default }

    private fun <T> save(name: String, ser: kotlinx.serialization.KSerializer<T>, value: T) {
        runCatching { File(dir, name).writeText(Net.json.encodeToString(ser, value)) }
    }

    fun emitToast(message: String?) {
        _syncToast.value = message
    }

    // ---- Reader Prefs & Private Reading ----

    fun updatePrefs(transform: (ReaderPrefs) -> ReaderPrefs) {
        val next = transform(_prefs.value)
        _prefs.value = next
        save("reader_prefs.json", ReaderPrefs.serializer(), next)
    }

    fun setPrivateReading(enabled: Boolean) = updatePrefs { it.copy(privateReading = enabled) }

    suspend fun saveCustomBackground(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                bgFile.outputStream().use { output -> input.copyTo(output) }
            }
            val path = bgFile.absolutePath
            updatePrefs { it.copy(customBgPath = path) }
            path
        }.getOrNull()
    }

    fun clearCustomBackground() {
        runCatching { bgFile.delete() }
        updatePrefs { it.copy(customBgPath = null) }
    }

    // ---- Reading Progress & Read Chapters ----

    /** One write at a time. Off the main thread: the reader saves on every page, and a long history is a big file. */
    private val progressFile = Dispatchers.IO.limitedParallelism(1)
    private val progressScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + progressFile)

    private fun saveProgress() {
        progressScope.launch { save("progress.json", ListSerializer(MangaProgressEntry.serializer()), _progress.value) }
    }

    private fun saveProgressEntry(entry: MangaProgressEntry) {
        if (entry.id.isBlank() || entry.title.isBlank()) return
        val next = (listOf(entry) + _progress.value.filterNot { it.id == entry.id }).take(MihonRestore.MAX_PROGRESS)
        _progress.value = next
        saveProgress()
    }

    fun recordProgress(entry: MangaProgressEntry) {
        if (_prefs.value.privateReading) return
        app.harbor.android.data.manga.suwayomi.SuwayomiServers.reading(entry.chapterId, entry.page - 1, entry.completed)
        val merged = mergeRecordedProgress(
            previous = progressFor(entry.id),
            incoming = entry.copy(updatedAt = System.currentTimeMillis()),
        )
        saveProgressEntry(merged)
        if (merged.completed && merged.chapterId.isNotBlank()) {
            markChapterRead(merged.id, merged.chapterId)
        }
    }

    /** Status-only edits never manufacture chapter progress or mark chapters read. */
    fun updateTitleProgress(entry: MangaProgressEntry) {
        if (_prefs.value.privateReading) return
        saveProgressEntry(entry)
    }

    fun setTitleStatus(manga: MangaSummary, status: String) {
        if (_prefs.value.privateReading) return
        val previous = progressFor(manga.id)
        updateTitleProgress(
            applyManualTitleStatus(
                previous = previous,
                id = manga.id,
                title = manga.title,
                cover = manga.cover,
                sourceId = manga.sourceId ?: previous?.sourceId,
                status = status,
            ),
        )
    }

    /** What was read on a Suwayomi server, added to the history here; see [withServerHistory]. */
    suspend fun addServerHistory(reads: List<MangaProgressEntry>) = withContext(Dispatchers.Main) {
        if (!loaded || _prefs.value.privateReading) return@withContext
        val now = _progress.value
        val next = withServerHistory(now, reads, _readChapters.value, removedHistory)
        if (next == now) return@withContext
        _progress.value = next
        saveProgress()
    }

    fun removeProgress(mangaId: String) {
        // Its server still has it: remembered, or it would be back at the next look.
        if (app.harbor.android.data.manga.suwayomi.SuwayomiServers.client(mangaId.substringBefore("::")) != null) {
            removedHistory = removedHistory + (mangaId to maxOf(System.currentTimeMillis(), progressFor(mangaId)?.updatedAt ?: 0L))
            save("removed_history.json", MapSerializer(String.serializer(), Long.serializer()), removedHistory)
        }
        val next = _progress.value.filterNot { it.id == mangaId }
        _progress.value = next
        saveProgress()
    }

    fun markChapterRead(mangaId: String, chapterId: String) {
        if (_prefs.value.privateReading) return
        val cur = _readChapters.value.toMutableMap()
        cur[mangaId] = (cur[mangaId].orEmpty() + chapterId)
        _readChapters.value = cur
        save("read_chapters.json", MapSerializer(String.serializer(), SetSerializer(String.serializer())), cur)
    }

    /**
     * PC markMangaReadThrough: marks every chapter up to [target] read in one save. Progress moves to
     * the next chapter, unless it already points past the marked ones.
     */
    fun markReadThrough(manga: MangaSummary, chapters: List<MangaChapter>, target: MangaChapter): Boolean {
        if (_prefs.value.privateReading) return false
        val plan = readThroughPlan(chapters, target) ?: return false
        val cur = _readChapters.value.toMutableMap()
        cur[manga.id] = cur[manga.id].orEmpty() + plan.ids
        _readChapters.value = cur
        save("read_chapters.json", MapSerializer(String.serializer(), SetSerializer(String.serializer())), cur)
        val previous = progressFor(manga.id)
        if (previous != null && (previous.titleStatus == MangaTitleStatus.COMPLETED || previous.chapterId !in plan.ids)) return true
        val next = plan.next
        val at = next ?: target
        // As the reader does: the next unread chapter becomes Up Next. With none left, the details page
        // decides Completed or Caught up.
        updateTitleProgress(
            MangaProgressEntry(
                id = manga.id,
                title = manga.title,
                cover = manga.cover,
                sourceId = manga.sourceId,
                chapterId = at.id,
                chapterNumber = at.chapter,
                chapterLabel = chapterLabel(at),
                page = if (next != null) 0 else at.pages,
                totalPages = if (next != null) 0 else at.pages,
                fraction = if (next != null) 0f else 1f,
                completed = next == null,
                upNext = next != null,
            ),
        )
        return true
    }

    fun markChapterUnread(mangaId: String, chapterId: String) {
        val cur = _readChapters.value.toMutableMap()
        val updated = cur[mangaId].orEmpty() - chapterId
        if (updated.isEmpty()) cur.remove(mangaId) else cur[mangaId] = updated
        _readChapters.value = cur
        save("read_chapters.json", MapSerializer(String.serializer(), SetSerializer(String.serializer())), cur)
    }

    fun isChapterRead(mangaId: String, chapterId: String): Boolean =
        chapterId in _readChapters.value[mangaId].orEmpty()

    fun progressFor(mangaId: String): MangaProgressEntry? =
        _progress.value.firstOrNull { it.id == mangaId }

    // ---- Bookmarks ----

    fun addBookmark(
        mangaId: String,
        title: String,
        cover: String?,
        chapterId: String,
        chapterNumber: String?,
        chapterLabel: String,
        page: Int,
        totalPages: Int,
        name: String? = null,
    ): MangaBookmark {
        val bm = MangaBookmark(
            id = "bm_${System.currentTimeMillis().toString(36)}",
            mangaId = mangaId,
            title = title,
            cover = cover,
            chapterId = chapterId,
            chapterNumber = chapterNumber,
            chapterLabel = chapterLabel,
            page = page,
            totalPages = totalPages,
            name = name?.trim()?.takeIf { it.isNotEmpty() } ?: "$chapterLabel · p$page",
        )
        val next = (listOf(bm) + _bookmarks.value).take(300)
        _bookmarks.value = next
        save("bookmarks.json", ListSerializer(MangaBookmark.serializer()), next)
        return bm
    }

    fun renameBookmark(id: String, name: String) {
        val trimmed = name.trim().ifEmpty { return }
        val next = _bookmarks.value.map { if (it.id == id) it.copy(name = trimmed) else it }
        _bookmarks.value = next
        save("bookmarks.json", ListSerializer(MangaBookmark.serializer()), next)
    }

    fun removeBookmark(id: String) {
        val next = _bookmarks.value.filterNot { it.id == id }
        _bookmarks.value = next
        save("bookmarks.json", ListSerializer(MangaBookmark.serializer()), next)
    }

    // ---- Favorites & Custom Lists ----

    /** A favorite or a title being read, as it was saved. */
    fun savedSummary(id: String): MangaSummary? =
        _favorites.value.firstOrNull { it.id == id }?.let { MangaSummary(it.id, it.title, altTitle = it.altTitle, cover = it.cover, sourceId = it.sourceId) }
            ?: progressFor(id)?.let { MangaSummary(it.id, it.title, cover = it.cover, sourceId = it.sourceId) }

    fun isFavorite(mangaId: String): Boolean = _favorites.value.any { it.id == mangaId }

    fun toggleFavorite(summary: MangaSummary): Boolean {
        val exists = isFavorite(summary.id)
        val next = if (exists) {
            _favorites.value.filterNot { it.id == summary.id }
        } else {
            listOf(
                MangaFavorite(
                    id = summary.id,
                    title = summary.title,
                    altTitle = summary.altTitle,
                    cover = summary.cover,
                    sourceId = summary.sourceId,
                ),
            ) + _favorites.value
        }
        _favorites.value = next
        save("favorites.json", ListSerializer(MangaFavorite.serializer()), next)
        app.harbor.android.data.manga.suwayomi.SuwayomiServers.inLibrary(summary.id, !exists)
        return !exists
    }

    fun createList(name: String): MangaCustomList {
        val list = MangaCustomList(
            id = "ml_${System.currentTimeMillis().toString(36)}",
            name = name.trim().ifBlank { "Untitled List" },
        )
        val next = _lists.value + list
        _lists.value = next
        save("lists.json", ListSerializer(MangaCustomList.serializer()), next)
        return list
    }

    fun deleteList(listId: String) {
        val next = _lists.value.filterNot { it.id == listId }
        _lists.value = next
        save("lists.json", ListSerializer(MangaCustomList.serializer()), next)
    }

    fun toggleInList(listId: String, summary: MangaSummary) {
        val next = _lists.value.map { list ->
            if (list.id != listId) list
            else {
                val present = list.items.any { it.id == summary.id }
                val updatedItems = if (present) list.items.filterNot { it.id == summary.id }
                else list.items + MangaCustomListItem(summary.id, summary.title, summary.cover)
                list.copy(items = updatedItems, updatedAt = System.currentTimeMillis())
            }
        }
        _lists.value = next
        save("lists.json", ListSerializer(MangaCustomList.serializer()), next)
    }

    // ---- Offline Chapter Downloads ----

    private fun chapterDir(chapterId: String): File =
        File(downloadsDir, chapterId.hashCode().toUInt().toString(16))

    fun isChapterDownloaded(chapterId: String): Boolean =
        _downloads.value.any { it.chapterId == chapterId } && chapterDir(chapterId).listFiles()?.isNotEmpty() == true

    fun downloadedPages(chapterId: String): List<MangaPage> {
        val d = chapterDir(chapterId)
        if (!d.exists()) return emptyList()
        return d.listFiles()?.filter { it.isFile }?.sortedBy { it.name }
            ?.map { MangaPage(url = Uri.fromFile(it).toString()) }
            .orEmpty()
    }

    /** Downloads outlive the screen that started them (PC queues them app-wide in manga-downloads.ts). */
    private val downloadScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO + app.harbor.android.data.BackgroundFailures)

    /** Starts a chapter download that keeps running after the user leaves the detail page. */
    fun startChapterDownload(mangaId: String, mangaTitle: String, mangaCover: String?, chapter: MangaChapter) {
        if (_activeDownloads.value.containsKey(chapter.id)) return
        _activeDownloads.value = _activeDownloads.value + (
            chapter.id to DownloadTaskProgress(chapter.id, mangaTitle, chapterLabel(chapter), 0, 0)
        )
        downloadScope.launch {
            downloadChapter(mangaId, mangaTitle, mangaCover, chapter).onFailure { err ->
                android.util.Log.w("MangaDownloads", "download failed for ${chapter.id}", err)
                emitToast("Download failed: ${chapterLabel(chapter)} (${err.message ?: err.javaClass.simpleName})")
            }
        }
    }

    /** "Download all" of a manga: one chapter after another, so the source isn't flooded. */
    data class DownloadBatch(val done: Int, val total: Int)
    private val _batches = MutableStateFlow<Map<String, DownloadBatch>>(emptyMap())
    val batches: StateFlow<Map<String, DownloadBatch>> = _batches
    private val batchJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** Downloads what isn't here yet; asked again after [pauseBatch], it carries on. */
    fun downloadAll(mangaId: String, mangaTitle: String, mangaCover: String?, chapters: List<MangaChapter>) {
        if (batchJobs[mangaId]?.isActive == true) return
        val missing = chapters.filterNot { isChapterDownloaded(it.id) || it.id in _activeDownloads.value }
        if (missing.isEmpty()) return
        val job = downloadScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var failed = 0
            try {
                missing.forEachIndexed { i, chapter ->
                    _batches.update { it + (mangaId to DownloadBatch(i, missing.size)) }
                    val result = downloadChapter(mangaId, mangaTitle, mangaCover, chapter)
                    kotlinx.coroutines.yield()
                    failed = if (result.isFailure) failed + 1 else 0
                    // The source stopped answering: asking for hundreds more won't help.
                    if (failed == 3) { emitToast("Downloads stopped: the source isn't answering."); return@launch }
                }
            } finally {
                batchJobs.remove(mangaId)
                _batches.update { it - mangaId }
            }
        }
        batchJobs[mangaId] = job
        job.start()
    }

    fun pauseBatch(mangaId: String) { batchJobs[mangaId]?.cancel() }

    suspend fun downloadChapter(
        mangaId: String,
        mangaTitle: String,
        mangaCover: String?,
        chapter: MangaChapter,
    ): Result<DownloadedChapter> = withContext(Dispatchers.IO) {
        val label = chapterLabel(chapter)
        runCatching {
            val pages = MangaApi.pageUrls(chapter.id, refresh = true)
            require(pages.isNotEmpty()) { "No pages available to download." }
            val outDir = chapterDir(chapter.id).apply { mkdirs() }
            outDir.listFiles()?.forEach { it.delete() }
            var totalBytes = 0L
            pages.forEachIndexed { idx, page ->
                _activeDownloads.value = _activeDownloads.value + (
                    chapter.id to DownloadTaskProgress(chapter.id, mangaTitle, label, idx, pages.size)
                )
                val reqBuilder = Request.Builder().url(page.url).header("User-Agent", Net.USER_AGENT)
                page.headers?.forEach { (k, v) -> reqBuilder.header(k, v) }
                val bytes = Net.client.newCall(reqBuilder.build()).await { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    resp.body?.bytes() ?: ByteArray(0)
                }
                val file = File(outDir, "%04d.img".format(idx))
                file.writeBytes(bytes)
                totalBytes += bytes.size
            }
            val rec = DownloadedChapter(
                chapterId = chapter.id,
                mangaId = mangaId,
                mangaTitle = mangaTitle,
                mangaCover = mangaCover,
                chapterNumber = chapter.chapter,
                chapterLabel = label,
                totalPages = pages.size,
                sizeBytes = totalBytes,
            )
            val next = listOf(rec) + _downloads.value.filterNot { it.chapterId == chapter.id }
            _downloads.value = next
            save("downloads.json", ListSerializer(DownloadedChapter.serializer()), next)
            // Automatic chapter pre-upscaling (mirrors PC manga-downloads.ts + download-policy.ts).
            val appSettings = app.harbor.android.ui.HarborDisplay.settings
            if (appSettings.mangaUpscaleEnabled && appSettings.mangaPreUpscaleDownloads) {
                val q = if (appSettings.mangaUpscaleQuality == "best") {
                    app.harbor.android.data.manga.upscale.RequestedUpscaleQuality.BEST
                } else {
                    app.harbor.android.data.manga.upscale.RequestedUpscaleQuality.FAST
                }
                app.harbor.android.data.manga.upscale.MangaUpscaleQueue.enqueueChapter(
                    mangaId = mangaId,
                    chapterId = chapter.id,
                    title = mangaTitle,
                    chapter = chapter.chapter,
                    quality = q,
                    autoDownload = appSettings.mangaUpscaleAutoDownload,
                    offlineOnly = true,
                )
            }
            rec
        }.also {
            _activeDownloads.value = _activeDownloads.value - chapter.id
        }
    }

    fun deleteDownloadedChapter(chapterId: String) {
        runCatching { chapterDir(chapterId).deleteRecursively() }
        val next = _downloads.value.filterNot { it.chapterId == chapterId }
        _downloads.value = next
        save("downloads.json", ListSerializer(DownloadedChapter.serializer()), next)
    }

    // ---- Individual Saved Pages ----

    suspend fun saveIndividualPage(
        mangaId: String,
        mangaTitle: String,
        chapterLabel: String,
        pageNumber: Int,
        page: MangaPage,
    ): Result<SavedIndividualPage> = withContext(Dispatchers.IO) {
        runCatching {
            val id = "pg_${System.currentTimeMillis().toString(36)}"
            val outFile = File(savedPagesDir, "$id.jpg")
            if (page.url.startsWith("file://") || page.url.startsWith("content://")) {
                appContext.contentResolver.openInputStream(Uri.parse(page.url))?.use { input ->
                    outFile.outputStream().use { input.copyTo(it) }
                }
            } else {
                val reqBuilder = Request.Builder().url(page.url).header("User-Agent", Net.USER_AGENT)
                page.headers?.forEach { (k, v) -> reqBuilder.header(k, v) }
                val bytes = Net.client.newCall(reqBuilder.build()).await { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    resp.body?.bytes() ?: ByteArray(0)
                }
                outFile.writeBytes(bytes)
            }
            val saved = SavedIndividualPage(
                id = id,
                mangaId = mangaId,
                mangaTitle = mangaTitle,
                chapterLabel = chapterLabel,
                pageNumber = pageNumber,
                filePath = outFile.absolutePath,
            )
            val next = listOf(saved) + _savedPages.value
            _savedPages.value = next
            save("saved_pages.json", ListSerializer(SavedIndividualPage.serializer()), next)
            saved
        }
    }

    fun deleteSavedPage(id: String) {
        val target = _savedPages.value.firstOrNull { it.id == id }
        target?.let { runCatching { File(it.filePath).delete() } }
        val next = _savedPages.value.filterNot { it.id == id }
        _savedPages.value = next
        save("saved_pages.json", ListSerializer(SavedIndividualPage.serializer()), next)
    }

    fun replaceSavedPageFile(id: String, newFilePath: String) {
        val next = _savedPages.value.map { if (it.id == id) it.copy(filePath = newFilePath) else it }
        _savedPages.value = next
        save("saved_pages.json", ListSerializer(SavedIndividualPage.serializer()), next)
    }
}
