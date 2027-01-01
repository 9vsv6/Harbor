package app.harbor.android.data.manga.suwayomi

import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaPage
import app.harbor.android.data.manga.MangaProgressEntry
import app.harbor.android.data.manga.MangaProvider
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTag
import app.harbor.android.data.manga.chapterLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** The server's own folder, which Suwayomi lists as a source in a language of its own. */
val SuwayomiSource.isLocalShelf get() = isLocal || id == "0" || lang.equals("localsourcelang", ignoreCase = true)

class SuwayomiProvider(
    val server: SuwayomiServer,
    val client: SuwayomiClient,
    private val langs: () -> Set<String>,
    private val hideAdult: () -> Boolean,
) : MangaProvider {
    override val id: String = server.id
    override val name: String get() = SuwayomiServers.label(server.id) ?: server.name
    override val lang: String = "all"
    override val baseUrl: String = server.baseUrl
    override val hasLatest: Boolean = true

    private data class Cursor(val count: Int, val page: Int, val hasNext: Boolean)
    private data class FeedCache(val key: String, val at: Long, val items: List<MangaSummary>)

    private val cursors = ConcurrentHashMap<String, Cursor>()
    @Volatile private var lastSourcesGeneration: Long = client.sourcesGeneration
    @Volatile private var popularCache: FeedCache? = null
    @Volatile private var latestCache: FeedCache? = null

    private fun checkSourcesGeneration() {
        val current = client.sourcesGeneration
        if (current != lastSourcesGeneration) {
            lastSourcesGeneration = current
            cursors.clear()
            popularCache = null
            latestCache = null
        }
    }

    private fun langMatches(selected: Set<String>, sourceLang: String): Boolean {
        if (selected.isEmpty()) return true
        val lowerSelected = selected.map { it.lowercase(Locale.ROOT) }.toSet()
        if ("all" in lowerSelected) return true
        val l = sourceLang.lowercase(Locale.ROOT)
        return l in lowerSelected || l == "localsourcelang" || l == "all" || l == "multi"
    }

    private fun visibleSources(all: List<SuwayomiSource>): List<SuwayomiSource> {
        val hidden = hideAdult()
        val selected = langs()
        return all.filter { source ->
            (!hidden || !source.isNsfw) && langMatches(selected, source.lang)
        }
    }

    private suspend fun sourceAllowed(sourceId: String): Boolean {
        if (!hideAdult()) return true
        // Empty source IDs come from legacy saved items; 0 is Suwayomi's local source.
        if (sourceId.isEmpty() || sourceId == "0") return true
        val sources = try {
            client.sources()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        val source = sources.firstOrNull { it.id == sourceId }
        return source != null && !source.isNsfw
    }

    private fun mapManga(sourceId: String, raw: JsonObject): MangaSummary? {
        val mangaId = jsonString(raw["id"]) ?: return null
        val title = jsonString(raw["title"])?.ifBlank { null } ?: "Untitled"
        val cover = "${client.base}/api/v1/manga/$mangaId/thumbnail"
        val author = jsonString(raw["author"])?.ifBlank { null }
            ?: jsonString(raw["artist"])?.ifBlank { null }
        val status = jsonString(raw["status"])?.lowercase(Locale.ROOT)?.ifBlank { null }
        val description = jsonString(raw["description"])?.trim()?.ifBlank { null }
        return MangaSummary(
            id = SuwayomiIds.encodeMangaId(sourceId, mangaId),
            title = title,
            cover = cover,
            status = status,
            description = description,
            author = author,
            sourceId = id,
            headers = client.authHeadersFor(cover),
        )
    }

    private fun cursorKey(sourceId: String, kind: BrowseKind, query: String): String =
        "$sourceId|${kind.name}|$query"

    private fun nextPage(key: String, offset: Int): Int {
        if (offset == 0) {
            cursors.remove(key)
            return 1
        }
        val c = cursors[key] ?: return 1 + offset / 24
        return if (c.hasNext) c.page + 1 else -1
    }

    private fun recordPage(key: String, itemCount: Int, hasNext: Boolean, page: Int) {
        cursors.compute(key) { _, prev ->
            Cursor(count = (prev?.count ?: 0) + itemCount, page = page, hasNext = hasNext)
        }
    }

    private suspend fun browseSource(
        sourceId: String,
        kind: BrowseKind,
        offset: Int,
        query: String,
    ): List<MangaSummary> {
        checkSourcesGeneration()
        if (!sourceAllowed(sourceId)) return emptyList()
        val key = cursorKey(sourceId, kind, query)
        val page = nextPage(key, offset)
        if (page < 0) return emptyList()
        val res = client.browse(sourceId, kind, page, if (kind == BrowseKind.Search) query else null)
        if (!sourceAllowed(sourceId)) return emptyList()
        recordPage(key, res.items.size, res.hasNextPage, page)
        return res.items.mapNotNull { mapManga(sourceId, it) }
    }

    private suspend fun mapSavedManga(list: List<JsonObject>): List<MangaSummary> {
        val sourceIds = list.map { m ->
            jsonString(m["sourceId"])
                ?: jsonString((m["source"] as? JsonObject)?.get("id"))
                ?: ""
        }
        val hidden = hideAdult()
        val byId: Map<String, SuwayomiSource>? = if (hidden) {
            val loaded = try {
                client.sources()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            loaded?.associateBy { it.id }
        } else {
            null
        }
        return list.mapIndexedNotNull { index, raw ->
            val sid = sourceIds[index]
            if (hidden && sid.isNotEmpty() && sid != "0") {
                val src = byId?.get(sid)
                if (src == null || src.isNsfw) return@mapIndexedNotNull null
            }
            mapManga(sid, raw)
        }
    }

    private suspend fun library(): List<MangaSummary> = mapSavedManga(client.library())

    private suspend fun categoryManga(tagId: String, offset: Int, query: String): List<MangaSummary> {
        if (offset > 0) return emptyList()
        val catId = tagId.removePrefix(CATEGORY_TAG)
        if (!SuwayomiIds.isDigits(catId)) return emptyList()
        val list = mapSavedManga(client.categoryManga(catId))
        val seen = HashSet<String>()
        return list.filter { m ->
            (query.isEmpty() || m.title.contains(query, ignoreCase = true)) && seen.add(m.id)
        }
    }

    private suspend fun mergedFeed(kind: BrowseKind): List<MangaSummary> {
        checkSourcesGeneration()
        val selected = langs()
        val hidden = hideAdult()
        val cacheKey = "${kind.name}|${selected.map { it.lowercase(Locale.ROOT) }.sorted().joinToString("+")}|$hidden|$lastSourcesGeneration"
        val now = System.currentTimeMillis()
        val existing = if (kind == BrowseKind.Latest) latestCache else popularCache
        if (existing != null && existing.key == cacheKey && now - existing.at < FEED_CACHE_TTL_MS) {
            return existing.items
        }
        val allSources = client.sources()
        val sources = visibleSources(allSources)
            .let { list -> if (kind == BrowseKind.Latest) list.filter { it.supportsLatest } else list }
            .take(MERGED_SOURCE_CAP)
        if (sources.isEmpty()) {
            val empty = FeedCache(cacheKey, now, emptyList())
            if (kind == BrowseKind.Latest) latestCache = empty else popularCache = empty
            return emptyList()
        }

        val perSourceCap = (MERGED_MAX_TOTAL + sources.size - 1) / sources.size
        val semaphore = Semaphore(FEED_CONCURRENCY)
        val outcomes = coroutineScope {
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        fetchSourceFeed(source, kind, perSourceCap)
                    }
                }
            }.awaitAll()
        }

        var firstError: Throwable? = null
        var succeeded = 0
        val perSourceLists = ArrayList<List<MangaSummary>>(outcomes.size)
        for (outcome in outcomes) {
            if (outcome.error != null) {
                if (firstError == null) firstError = outcome.error
            } else {
                succeeded++
                perSourceLists.add(outcome.items)
            }
        }
        if (succeeded == 0 && firstError != null) throw firstError

        val merged = interleaveDistinct(perSourceLists, MERGED_MAX_TOTAL)
        val entry = FeedCache(cacheKey, System.currentTimeMillis(), merged)
        if (kind == BrowseKind.Latest) latestCache = entry else popularCache = entry
        return merged
    }

    private data class SourceOutcome(val items: List<MangaSummary>, val error: Throwable?)

    private suspend fun fetchSourceFeed(
        source: SuwayomiSource,
        kind: BrowseKind,
        perSourceCap: Int,
    ): SourceOutcome {
        val collected = ArrayList<MangaSummary>()
        val seen = HashSet<String>()
        var offset = 0
        for (pageIndex in 0 until MERGED_PAGES) {
            val items = try {
                browseSource(source.id, kind, offset, "")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return if (pageIndex == 0) SourceOutcome(emptyList(), e) else SourceOutcome(collected, null)
            }
            if (items.isEmpty()) break
            for (m in items) {
                if (seen.add(m.id)) {
                    collected.add(m)
                    if (collected.size >= perSourceCap) return SourceOutcome(collected, null)
                }
            }
            offset += items.size
        }
        return SourceOutcome(collected, null)
    }

    private fun interleaveDistinct(lists: List<List<MangaSummary>>, limit: Int): List<MangaSummary> {
        val seen = HashSet<String>()
        val out = ArrayList<MangaSummary>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i >= list.size) continue
                val item = list[i]
                if (seen.add(item.id)) {
                    out.add(item)
                    if (out.size >= limit) return out
                }
            }
        }
        return out
    }

    override suspend fun popular(offset: Int, tagId: String?): List<MangaSummary> {
        if (tagId == null) return if (offset > 0) emptyList() else mergedFeed(BrowseKind.Popular)
        if (tagId.startsWith(CATEGORY_TAG)) return categoryManga(tagId, offset, "")
        return browseSource(tagId, BrowseKind.Popular, offset, "")
    }

    override suspend fun latest(offset: Int): List<MangaSummary> =
        if (offset > 0) emptyList() else mergedFeed(BrowseKind.Latest)

    override suspend fun search(query: String, offset: Int, tagId: String?): List<MangaSummary> {
        val q = query.trim()
        if (q.isEmpty()) return popular(offset, tagId)
        if (tagId != null) {
            return if (tagId.startsWith(CATEGORY_TAG)) {
                categoryManga(tagId, offset, q)
            } else {
                browseSource(tagId, BrowseKind.Search, offset, q)
            }
        }
        if (offset > 0) return emptyList()

        val libraryOutcome = try {
            SourceOutcome(library().filter { it.title.contains(q, ignoreCase = true) }, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SourceOutcome(emptyList(), e)
        }

        val sources = visibleSources(client.sources())
        if (sources.isEmpty()) {
            if (libraryOutcome.error != null) throw libraryOutcome.error
            return libraryOutcome.items.distinctBy { it.id }
        }

        val semaphore = Semaphore(SEARCH_CONCURRENCY)
        val sourceOutcomes = coroutineScope {
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        try {
                            SourceOutcome(browseSource(source.id, BrowseKind.Search, 0, q), null)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            SourceOutcome(emptyList(), e)
                        }
                    }
                }
            }.awaitAll()
        }

        var firstSourceError: Throwable? = null
        var succeededSources = 0
        for (outcome in sourceOutcomes) {
            if (outcome.error != null) {
                if (firstSourceError == null) firstSourceError = outcome.error
            } else {
                succeededSources++
            }
        }
        if (succeededSources == 0 && libraryOutcome.items.isEmpty() && firstSourceError != null) {
            throw firstSourceError
        }

        val seen = HashSet<String>()
        val combined = ArrayList<MangaSummary>()
        for (item in libraryOutcome.items) {
            if (seen.add(item.id)) combined.add(item)
        }
        for (outcome in sourceOutcomes) {
            for (item in outcome.items) {
                if (seen.add(item.id)) combined.add(item)
            }
        }
        return combined
    }

    override suspend fun detail(id: String): MangaSummary? {
        val parsed = SuwayomiIds.decodeMangaId(id) ?: return null
        if (!sourceAllowed(parsed.sourceId)) return null
        val raw = client.manga(parsed.mangaId) ?: return null
        return mapManga(parsed.sourceId, raw)
    }

    override suspend fun chapters(id: String, refresh: Boolean): List<MangaChapter> {
        val parsed = SuwayomiIds.decodeMangaId(id) ?: return emptyList()
        if (!sourceAllowed(parsed.sourceId)) return emptyList()
        val raw = client.chapters(parsed.mangaId, refresh)
        val sourceLang = resolveSourceLang(parsed.sourceId)
        val mapped = raw.map { c ->
            MangaChapter(
                id = SuwayomiIds.encodeChapterId(parsed.sourceId, parsed.mangaId, c.key),
                chapter = c.chapterNumber?.let(::formatChapterNumber),
                title = c.name,
                pages = c.pageCount,
                language = sourceLang,
                group = c.scanlator,
                publishAt = c.uploadDate?.take(10),
                downloaded = c.downloaded,
                serverRead = c.isRead,
                serverPage = c.lastPageRead,
            )
        }
        // Newest first, as Harbor's other sources list them; the key is the server's own order, the oldest lowest.
        val order = raw.indices.sortedWith(
            if (raw.all { it.chapterNumber != null }) compareByDescending<Int> { raw[it].chapterNumber }.thenByDescending { raw[it].key.toIntOrNull() ?: 0 }
            else compareByDescending { raw[it].key.toIntOrNull() ?: 0 },
        )
        return order.map { mapped[it] }
    }

    private suspend fun resolveSourceLang(sourceId: String): String {
        val sources = try {
            client.sources()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return "en"
        }
        return sources.firstOrNull { it.id == sourceId }?.lang?.ifBlank { null }?.let { if (it.equals("localsourcelang", ignoreCase = true)) "all" else it } ?: "en"
    }

    private fun formatChapterNumber(n: Double): String =
        if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()

    override suspend fun chapterUrl(chapterId: String): String? =
        SuwayomiIds.decodeChapterId(chapterId)?.takeIf { sourceAllowed(it.sourceId) }?.let { client.chapterUrl(it.mangaId, it.key) }

    override suspend fun pageUrls(chapterId: String): List<MangaPage> {
        val parsed = SuwayomiIds.decodeChapterId(chapterId) ?: return emptyList()
        if (!sourceAllowed(parsed.sourceId)) return emptyList()
        return client.pageUrls(parsed.mangaId, parsed.key).map { url ->
            MangaPage(url = url, headers = client.authHeadersFor(url))
        }
    }

    override suspend fun tags(): List<MangaTag> = coroutineScope {
        val categoriesDeferred = async {
            try {
                client.categories()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
        val sourcesDeferred = async { client.sources() }

        // Fail if source discovery fails so we never present a category-only list as healthy.
        val allSources = sourcesDeferred.await()
        val rawCategories = categoriesDeferred.await()

        val categoryTags = rawCategories
            .mapNotNull { c ->
                val catId = jsonString(c["id"])?.takeIf { SuwayomiIds.isDigits(it) } ?: return@mapNotNull null
                val catName = jsonStrictString(c["name"]) ?: return@mapNotNull null
                val order = jsonInt(c["order"]) ?: 0
                Triple(order, catId, catName)
            }
            .sortedBy { it.first }
            .map { (_, catId, catName) ->
                MangaTag(id = "$CATEGORY_TAG$catId", name = catName, group = "Categories")
            }

        val sourceTags = visibleSources(allSources).map { s ->
            val label = when {
                s.lang.equals("localsourcelang", ignoreCase = true) -> "Local Source"
                s.lang.isNotEmpty() && !s.lang.equals("en", ignoreCase = true) ->
                    "${s.name} (${s.lang.uppercase(Locale.ROOT)})"
                else -> s.name
            }
            MangaTag(id = s.id, name = label, group = "Sources")
        }

        categoryTags + sourceTags
    }

    /** What was read last on the server, one place per manga, with the ids Harbor knows them by. */
    suspend fun history(): List<MangaProgressEntry> {
        val reads = client.history().distinctBy { jsonString(it.manga["id"]) }
        val shown = mapSavedManga(reads.map { it.manga }).associateBy { it.id }
        return reads.mapNotNull { read ->
            val sourceId = jsonString(read.manga["sourceId"]).orEmpty()
            val mangaId = jsonString(read.manga["id"]) ?: return@mapNotNull null
            val manga = shown[SuwayomiIds.encodeMangaId(sourceId, mangaId)] ?: return@mapNotNull null
            val c = read.chapter
            val number = c.chapterNumber?.let(::formatChapterNumber)
            val page = (c.lastPageRead ?: 0).coerceAtLeast(0) + 1
            MangaProgressEntry(
                id = "$id::${manga.id}",
                title = manga.title,
                cover = manga.cover,
                sourceId = id,
                chapterId = "$id::${SuwayomiIds.encodeChapterId(sourceId, mangaId, c.key)}",
                chapterNumber = number,
                chapterLabel = chapterLabel(MangaChapter("", chapter = number, title = c.name)),
                page = if (c.isRead && c.pageCount > 0) c.pageCount else page,
                totalPages = c.pageCount,
                fraction = if (c.isRead) 1f else if (c.pageCount > 0) (page.toFloat() / c.pageCount).coerceAtMost(1f) else 0f,
                updatedAt = read.readAt,
                completed = c.isRead,
            )
        }
    }

    /** What the server has to list: its library and the sources of its extensions. */
    class Shelves(val library: List<MangaSummary>, val sources: List<SuwayomiSource>)

    suspend fun shelves(): Shelves = coroutineScope {
        val saved = async { try { library() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }
        val sources = visibleSources(client.sources()).sortedWith(compareBy({ it.isLocalShelf }, { it.name.lowercase(Locale.ROOT) }, { it.lang }))
        Shelves(saved.await(), sources)
    }

    /** One source's list, or a category's; the server's sources together when [tagId] is null. */
    suspend fun latest(offset: Int, tagId: String?): List<MangaSummary> =
        if (tagId == null) latest(offset) else if (tagId.startsWith(CATEGORY_TAG)) categoryManga(tagId, offset, "") else browseSource(tagId, BrowseKind.Latest, offset, "")

    private companion object {
        const val CATEGORY_TAG = "category:"
        const val FEED_CACHE_TTL_MS = 5 * 60_000L
        const val MERGED_PAGES = 1
        const val MERGED_SOURCE_CAP = 20
        const val MERGED_MAX_TOTAL = 150
        const val FEED_CONCURRENCY = 4
        const val SEARCH_CONCURRENCY = 4
    }
}
