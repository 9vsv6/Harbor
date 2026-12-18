package app.harbor.android.data.manga

/**
 * "Mark read up to here" (PC src/lib/manga/read-through.ts): every chapter in the target's language
 * and source from the first one up to the target, including other groups' releases of the same
 * chapter numbers.
 */
data class ReadThroughPlan(val ids: List<String>, val next: MangaChapter?)

private fun sourceOf(id: String): String = id.substringBefore("::", "")

/** Null when the target isn't among [chapters]. */
fun readThroughPlan(chapters: List<MangaChapter>, target: MangaChapter): ReadThroughPlan? {
    val pool = chapters.filter { it.language == target.language && sourceOf(it.id) == sourceOf(target.id) }
    if (pool.none { it.id == target.id }) return null
    val order = resolveReaderChapters(pool)
    val targetKey = chapterGroupKey(target)
    val index = order.indexOfFirst { chapterGroupKey(it) == targetKey }
    if (index < 0) return null
    val groups = order.subList(0, index + 1).mapTo(HashSet(), ::chapterGroupKey)
    return ReadThroughPlan(
        ids = pool.filter { chapterGroupKey(it) in groups }.map { it.id },
        next = order.getOrNull(index + 1),
    )
}
