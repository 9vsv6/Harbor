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
