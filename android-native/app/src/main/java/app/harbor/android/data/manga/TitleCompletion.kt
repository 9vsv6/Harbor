// Mirrors PC src/lib/manga/title-completion.ts and title-status merge rules in src/lib/manga-progress.ts.
package app.harbor.android.data.manga

import java.util.Locale

object MangaTitleStatus {
    const val READING = "reading"
    const val CAUGHT_UP = "caught-up"
    const val COMPLETED = "completed"
}

/** A filtered/downloaded reader may end before the actual latest chapter. */
data class MangaCompletionContext(
    val latestGroup: String,
    val publicationComplete: Boolean,
)

private val PUBLICATION_COMPLETE_RE = Regex("^(completed|complete|finished|finished publishing)$")

fun mangaCompletionContext(
    chapters: List<MangaChapter>,
    language: String,
    status: String? = null,
    lastChapter: String? = null,
    metadataComplete: Boolean? = null,
): MangaCompletionContext? {
    val latest = resolveReaderChapters(chapters.filter { it.language == language }).lastOrNull()
        ?: return null
    val normStatus = status?.trim()?.lowercase(Locale.ROOT)
    val publicationComplete = if (!normStatus.isNullOrEmpty() && normStatus != "unknown") {
        PUBLICATION_COMPLETE_RE.matches(normStatus)
    } else {
        metadataComplete == true
    }
    val expected = chapterNumberKey(lastChapter)?.toDoubleOrNull()
    val actual = chapterNumberKey(latest.chapter ?: latest.title)?.toDoubleOrNull()
    return MangaCompletionContext(
        latestGroup = chapterGroupKey(latest),
        publicationComplete = publicationComplete &&
            (expected == null || (actual != null && actual >= expected)),
    )
}

fun mangaCompletionContext(
    chapters: List<MangaChapter>,
    language: String,
    metadata: MangaSummary,
    metadataComplete: Boolean? = null,
): MangaCompletionContext? = mangaCompletionContext(
    chapters = chapters,
    language = language,
    status = metadata.status,
    lastChapter = metadata.lastChapter,
    metadataComplete = metadataComplete,
)

fun finishedTitleStatus(
    chapter: MangaChapter,
    context: MangaCompletionContext?,
): String? {
    if (context == null || chapterGroupKey(chapter) != context.latestGroup) return null
    return if (context.publicationComplete) MangaTitleStatus.COMPLETED else MangaTitleStatus.CAUGHT_UP
}

/**
 * Repair legacy final-chapter entries and detect newer chapters after catching up.
 * Match the actual saved chapter, not another edition by title/number alone.
 */
fun reconcileTitleProgress(
    entry: MangaProgressEntry,
    chapters: List<MangaChapter>,
    status: String? = null,
    lastChapter: String? = null,
    metadataComplete: Boolean? = null,
    labelForChapter: (MangaChapter) -> String = ::chapterLabel,
    now: Long = System.currentTimeMillis(),
): MangaProgressEntry? {
    if (entry.manualTitleStatus || !entry.completed || entry.upNext) return null
    val current = chapters.firstOrNull { it.id == entry.chapterId } ?: return null
    val order = resolveReaderChapters(chapters.filter { it.language == current.language })
    val index = order.indexOfFirst { chapterGroupKey(it) == chapterGroupKey(current) }
    if (index < 0) return null
    val next = order.getOrNull(index + 1)
    if (next != null) {
        return entry.copy(
            chapterId = next.id,
            chapterNumber = next.chapter,
            chapterLabel = labelForChapter(next),
            page = 0,
            totalPages = 0,
            fraction = 0f,
            completed = false,
            upNext = true,
            titleStatus = null,
            updatedAt = now,
        )
    }
    val titleStatus = finishedTitleStatus(
        current,
        mangaCompletionContext(chapters, current.language, status, lastChapter, metadataComplete),
    )
    // Do not downgrade a known completed publication if metadata is temporarily missing.
    if (
        titleStatus == null ||
        entry.titleStatus == titleStatus ||
        (entry.titleStatus == MangaTitleStatus.COMPLETED &&
            titleStatus == MangaTitleStatus.CAUGHT_UP &&
            status.isNullOrBlank() &&
            metadataComplete == null)
    ) {
        return null
    }
    return entry.copy(titleStatus = titleStatus, updatedAt = now)
}

fun reconcileTitleProgress(
    entry: MangaProgressEntry,
    chapters: List<MangaChapter>,
    metadata: MangaSummary,
    metadataComplete: Boolean? = null,
    labelForChapter: (MangaChapter) -> String = ::chapterLabel,
    now: Long = System.currentTimeMillis(),
): MangaProgressEntry? = reconcileTitleProgress(
    entry = entry,
    chapters = chapters,
    status = metadata.status,
    lastChapter = metadata.lastChapter,
    metadataComplete = metadataComplete,
    labelForChapter = labelForChapter,
    now = now,
)

/** Merge incoming reader progress with any existing entry, preserving manual/finished status. */
fun mergeRecordedProgress(
    previous: MangaProgressEntry?,
    incoming: MangaProgressEntry,
): MangaProgressEntry {
    if (previous?.manualTitleStatus == true && previous.titleStatus == MangaTitleStatus.COMPLETED) {
        return incoming.copy(
            titleStatus = MangaTitleStatus.COMPLETED,
            manualTitleStatus = true,
        )
    }
    if (
        previous != null &&
        previous.chapterId == incoming.chapterId &&
        previous.completed &&
        (previous.titleStatus == MangaTitleStatus.COMPLETED || previous.titleStatus == MangaTitleStatus.CAUGHT_UP) &&
        !incoming.upNext &&
        (!incoming.completed || incoming.titleStatus == null)
    ) {
        // Returning a few pages after the finish or a delayed autosave must not
        // turn a completed chapter/title back into a partial read.
        return incoming.copy(
            page = previous.page,
            totalPages = previous.totalPages,
            completed = true,
            titleStatus = previous.titleStatus,
            manualTitleStatus = previous.manualTitleStatus,
        )
    }
    return incoming
}

/** Build the updated progress entry for a manual "Mark as completed" / "Mark as reading" toggle. */
fun applyManualTitleStatus(
    previous: MangaProgressEntry?,
    id: String,
    title: String,
    cover: String? = null,
    sourceId: String? = null,
    status: String,
    now: Long = System.currentTimeMillis(),
): MangaProgressEntry {
    val base = previous ?: MangaProgressEntry(
        id = id,
        title = title,
        cover = cover,
        sourceId = sourceId,
        chapterId = "",
        chapterNumber = null,
        chapterLabel = "",
        page = 0,
        totalPages = 0,
        fraction = 0f,
        updatedAt = now,
        completed = false,
    )
    val reopeningFinished = status == MangaTitleStatus.READING && previous?.completed == true
    return base.copy(
        id = id,
        title = title,
        cover = cover ?: base.cover,
        sourceId = sourceId ?: base.sourceId,
        completed = if (reopeningFinished) false else base.completed,
        page = if (reopeningFinished) 1 else base.page,
        fraction = if (reopeningFinished) 0f else base.fraction,
        titleStatus = status,
        manualTitleStatus = true,
        updatedAt = now,
    )
}
