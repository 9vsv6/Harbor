package app.harbor.android.data.manga

/** The parts of Harbor's manga data a Mihon backup adds to. */
data class MangaLibraryData(
    val favorites: List<MangaFavorite> = emptyList(),
    val lists: List<MangaCustomList> = emptyList(),
    val readChapters: Map<String, Set<String>> = emptyMap(),
    val progress: List<MangaProgressEntry> = emptyList(),
    val bookmarks: List<MangaBookmark> = emptyList(),
    val trackerMatches: Map<String, Int> = emptyMap(),
)

/**
 * Puts a Mihon backup into Harbor's own shape. Harbor runs the same extensions, so a title is the same
 * source number and address in both, and nothing has to be searched for.
 */
object MihonRestore {
    /** Titles kept in the reading history, completed ones included. */
    const val MAX_PROGRESS = 1000
    const val MAX_BOOKMARKS = 300

    /** Mihon's "Local source": files on the other device. */
    private const val LOCAL_SOURCE = 0L

    /** Mihon's tab for saved titles without a category. The backup doesn't list it. */
    private const val DEFAULT_CATEGORY = "Default"

    private fun MihonManga.providerId() = "tachi_$source"
    private fun MihonManga.id() = MangaSources.tagId(providerId(), url)
    private fun MihonManga.chapterId(chapter: MihonChapter) = MangaSources.tagId(providerId(), chapter.url)

    fun restorable(backup: MihonBackup): List<MihonManga> = backup.manga.filter { it.source != LOCAL_SOURCE }

    /** Sources the backup's titles come from that aren't among [installed] (provider ids), by name; empty for one Mihon didn't know the name of. */
    fun missingSources(backup: MihonBackup, installed: Set<String>): List<String> = restorable(backup)
        .filter { it.providerId() !in installed }
        .groupingBy { it.source }.eachCount().entries.sortedByDescending { it.value }
        .map { (id, _) -> backup.sourceNames[id].orEmpty().trim() }
        .distinct().sortedBy { it.isEmpty() }

    /** [backup] as Harbor would hold it, on its own. */
    fun convert(backup: MihonBackup, now: Long): MangaLibraryData {
        val titles = restorable(backup)
        val library = titles.filter { it.inLibrary }
        fun added(m: MihonManga) = if (m.addedAt in 1..now) m.addedAt else now
        fun list(id: String, name: String, items: List<MihonManga>) = MangaCustomList(
            id = "ml_mihon_${now.toString(36)}_$id",
            name = name,
            items = items.map { MangaCustomListItem(it.id(), it.title, it.cover, added(it)) },
            createdAt = now,
        )
        val orders = backup.categories.mapTo(HashSet()) { it.order }
        // Only beside other categories: without any, the favorites already are that list.
        val uncategorized = if (orders.isEmpty()) emptyList() else library.filter { m -> m.categories.none { it in orders } }
        return MangaLibraryData(
            favorites = library.map { MangaFavorite(it.id(), it.title, cover = it.cover, sourceId = it.providerId(), addedAt = added(it)) },
            lists = listOfNotNull(uncategorized.takeIf { it.isNotEmpty() }?.let { list("default", DEFAULT_CATEGORY, it) }) +
                backup.categories.mapIndexed { i, category -> list("$i", category.name.trim(), library.filter { category.order in it.categories }) },
            readChapters = titles.mapNotNull { m ->
                m.chapters.filter { it.read }.map { m.chapterId(it) }.toSet().takeIf { it.isNotEmpty() }?.let { m.id() to it }
            }.toMap(),
            progress = titles.mapNotNull { progress(it, now) },
            bookmarks = titles.flatMap { m ->
                m.chapters.filter { it.bookmark }.map { c ->
                    val label = label(c)
                    MangaBookmark(
                        id = "bm_mihon_" + Integer.toHexString(m.chapterId(c).hashCode()), mangaId = m.id(), title = m.title, cover = m.cover, sourceId = m.providerId(),
                        chapterId = m.chapterId(c), chapterNumber = number(c), chapterLabel = label, page = 1, totalPages = 0, name = label,
                        createdAt = m.history[c.url]?.takeIf { it <= now } ?: added(m),
                    )
                }
            },
            trackerMatches = titles.flatMap { m ->
                listOfNotNull(
                    m.aniListId?.let { MangaTrackerMatches.key(MangaTracker.ANILIST, m.title) to it },
                    m.malId?.let { MangaTrackerMatches.key(MangaTracker.MAL, m.title) to it },
                )
            }.toMap(),
        )
    }

    /** Where Mihon would continue: the chapter read last, or the one after it once that's finished. */
    private fun progress(m: MihonManga, now: Long): MangaProgressEntry? {
        val (at, last) = m.chapters.mapNotNull { c -> m.history[c.url]?.let { it to c } }.maxByOrNull { it.first } ?: return null
        val next = if (last.read) next(m.chapters, last) else null
        val chapter = next ?: last
        val done = last.read && next == null
        return MangaProgressEntry(
            id = m.id(), title = m.title, cover = m.cover, sourceId = m.providerId(),
            chapterId = m.chapterId(chapter), chapterNumber = number(chapter), chapterLabel = label(chapter),
            // The backup doesn't say how long a chapter is; the reader fills that in when it's opened.
            page = if (next != null || done) 0 else chapter.lastPage + 1,
            totalPages = 0, fraction = if (done) 1f else 0f,
            updatedAt = at.coerceAtMost(now), completed = done, upNext = next != null,
        )
    }

    private fun next(chapters: List<MihonChapter>, last: MihonChapter): MihonChapter? {
        val unread = chapters.filterNot { it.read }
        // By number where Mihon knows it: the same chapter from another group isn't the next one.
        return if (last.number >= 0f && unread.any { it.number > last.number }) unread.filter { it.number > last.number }.minWith(compareBy<MihonChapter> { it.number }.thenByDescending { it.sourceOrder })
        else if (last.number >= 0f && chapters.all { it.number >= 0f }) null
        else unread.filter { it.sourceOrder < last.sourceOrder }.maxByOrNull { it.sourceOrder }
    }

    private fun number(c: MihonChapter): String? = c.number.takeIf { it >= 0f }?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }
    private fun label(c: MihonChapter): String = chapterLabel(MangaChapter(c.url, chapter = number(c), title = c.name))

    /** Adds [incoming] to [current]. Nothing is taken away, and a title that's further along here stays as it is. */
    fun merge(current: MangaLibraryData, incoming: MangaLibraryData): MangaLibraryData {
        val favoriteIds = current.favorites.mapTo(HashSet()) { it.id }
        val lists = current.lists.toMutableList()
        for (list in incoming.lists) {
            val at = lists.indexOfFirst { it.name.trim().equals(list.name, ignoreCase = true) }
            if (at < 0) lists += list
            else {
                val have = lists[at].items.mapTo(HashSet()) { it.id }
                lists[at] = lists[at].copy(items = lists[at].items + list.items.filter { have.add(it.id) })
            }
        }
        val read = current.readChapters.toMutableMap()
        for ((id, chapters) in incoming.readChapters) read[id] = read[id].orEmpty() + chapters
        val progress = current.progress.associateByTo(LinkedHashMap()) { it.id }
        for (entry in incoming.progress.sortedByDescending { it.updatedAt }) {
            val here = progress[entry.id]
            // Continue Reading holds so many titles: the backup's fill what's free and don't push any of Harbor's out.
            if (if (here == null) progress.size < MAX_PROGRESS else further(entry, here)) progress[entry.id] = entry
        }
        val marked = current.bookmarks.mapTo(HashSet()) { it.chapterId }
        return MangaLibraryData(
            favorites = (current.favorites + incoming.favorites.filter { favoriteIds.add(it.id) }).sortedByDescending { it.addedAt },
            lists = lists,
            readChapters = read,
            progress = progress.values.sortedByDescending { it.updatedAt },
            // Harbor's own come first, so a full list never loses one of them.
            bookmarks = (current.bookmarks + incoming.bookmarks.filter { marked.add(it.chapterId) }).take(maxOf(MAX_BOOKMARKS, current.bookmarks.size)),
            trackerMatches = incoming.trackerMatches + current.trackerMatches,
        )
    }

    private fun further(incoming: MangaProgressEntry, here: MangaProgressEntry): Boolean {
        if (here.titleStatus == MangaTitleStatus.COMPLETED) return false
        val a = incoming.chapterNumber?.toDoubleOrNull()
        val b = here.chapterNumber?.toDoubleOrNull()
        return when {
            a == null || b == null -> incoming.updatedAt > here.updatedAt
            a != b -> a > b
            else -> !here.completed && (incoming.completed || incoming.page > here.page)
        }
    }
}
