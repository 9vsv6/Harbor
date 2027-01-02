package app.harbor.android.data.manga

/**
 * The page this chapter opens on by what your server and Harbor know of it; null for a source that keeps no
 * place, which opens at the start. [read] is what's read in Harbor, [progress] where you are in the title.
 */
fun MangaChapter.openAt(read: Set<String>, progress: MangaProgressEntry?): Int? {
    val server = serverPage ?: return null
    if (serverRead || id in read) return 0
    // Harbor's own is newer than the list of chapters.
    if (progress?.chapterId == id) return (progress.page - 1).coerceAtLeast(0)
    return server.coerceAtLeast(0)
}

/** Where to read on in [chapters], the first one first, by your server; null with nothing read, or everything. */
fun serverResume(chapters: List<MangaChapter>): Int? {
    val last = chapters.indexOfLast { it.serverRead || (it.serverPage ?: 0) > 0 }
    if (last < 0) return null
    return (if (chapters[last].serverRead) last + 1 else last).takeIf { it in chapters.indices }
}

/** What Harbor itself told a server comes back with the server's time, which can be a little later than its own. */
private const val ECHO_MS = 60_000L

/**
 * [here], Harbor's history, with what was read on a server ([reads], one place per title) where that is newer,
 * the newest first. [read] is what's read in Harbor by title, and [removed] when a title was taken out of the
 * history here: it's back once it's read again.
 */
fun withServerHistory(
    here: List<MangaProgressEntry>, reads: List<MangaProgressEntry>, read: Map<String, Set<String>>, removed: Map<String, Long>,
    now: Long = System.currentTimeMillis(),
): List<MangaProgressEntry> {
    val own = here.associateBy { it.id }
    val fresh = reads.mapNotNull { entry ->
        // A server whose clock is ahead doesn't keep its titles on top.
        val seen = entry.copy(updatedAt = minOf(entry.updatedAt, now))
        if (seen.updatedAt <= (removed[seen.id] ?: 0L)) return@mapNotNull null
        val previous = own[seen.id] ?: return@mapNotNull seen
        if (seen.updatedAt <= previous.updatedAt + ECHO_MS) return@mapNotNull null
        // Finished here as well: Harbor is already at the next chapter.
        if (seen.completed && seen.chapterId in read[seen.id].orEmpty()) return@mapNotNull null
        if (seen.chapterId == previous.chapterId && (previous.completed || (!seen.completed && seen.page == previous.page))) return@mapNotNull null
        mergeRecordedProgress(previous, seen.copy(cover = seen.cover ?: previous.cover, totalPages = seen.totalPages.takeIf { it > 0 } ?: previous.totalPages.takeIf { seen.chapterId == previous.chapterId } ?: 0))
    }.associateBy { it.id }
    if (fresh.isEmpty()) return here
    return (fresh.values + here.filterNot { it.id in fresh }).sortedByDescending { it.updatedAt }.take(MihonRestore.MAX_PROGRESS)
}
