// Mirrors PC src/lib/manga/sources.ts, src/lib/manga/sources/aggregate.ts,
// src/lib/manga/api.ts, src/lib/manga/lang-filter.ts, and src/lib/manga/sources/suwayomi/source-order.ts.
package app.harbor.android.data.manga

import eu.kanade.tachiyomi.source.model.FilterList
import android.content.Context
import app.harbor.android.data.Net
import app.harbor.android.data.manga.suwayomi.SuwayomiProvider
import app.harbor.android.data.manga.suwayomi.SuwayomiServers
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object MangaSources {
    const val ALL_SOURCE_ID = "all"

    private lateinit var appContext: Context
    private lateinit var dir: File

    private val _localConfigs = MutableStateFlow<List<LocalMangaSourceConfig>>(emptyList())
    val localConfigs: StateFlow<List<LocalMangaSourceConfig>> = _localConfigs.asStateFlow()

    private val _htmlConfigs = MutableStateFlow<List<HtmlSourceConfig>>(emptyList())
    val htmlConfigs: StateFlow<List<HtmlSourceConfig>> = _htmlConfigs.asStateFlow()

    private val _activeSourceId = MutableStateFlow(ALL_SOURCE_ID)
    val activeSourceId: StateFlow<String> = _activeSourceId.asStateFlow()

    private val _langFilter = MutableStateFlow<Set<String>>(setOf("en", "all", "multi"))
    val langFilter: StateFlow<Set<String>> = _langFilter.asStateFlow()

    private val _sourceOrder = MutableStateFlow<List<String>>(emptyList())
    val sourceOrder: StateFlow<List<String>> = _sourceOrder.asStateFlow()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        dir = File(appContext.filesDir, "manga_sources").apply { mkdirs() }
        MangaPluginStore.init(appContext)
        SuwayomiServers.init(appContext)
        _localConfigs.value = readList("local.json", LocalMangaSourceConfig.serializer())
        _htmlConfigs.value = readList("html.json", HtmlSourceConfig.serializer())
        _sourceOrder.value = readList("order.json", String.serializer())
        val savedLangs = readList("langs.json", String.serializer())
        if (savedLangs.isNotEmpty()) _langFilter.value = savedLangs.toSet()
        File(dir, "active.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            _activeSourceId.value = it
        }
    }

    private fun <T> readList(name: String, ser: kotlinx.serialization.KSerializer<T>): List<T> = runCatching {
        val f = File(dir, name)
        if (!f.exists()) emptyList() else Net.json.decodeFromString(ListSerializer(ser), f.readText())
    }.getOrDefault(emptyList())

    private fun <T> writeList(name: String, ser: kotlinx.serialization.KSerializer<T>, items: List<T>) {
        runCatching { File(dir, name).writeText(Net.json.encodeToString(ListSerializer(ser), items)) }
    }

    fun bump() {
        _revision.value++
    }

    fun setActiveSource(id: String) {
        _activeSourceId.value = id
        runCatching { File(dir, "active.txt").writeText(id) }
    }

    fun setLangFilter(langs: Set<String>) {
        _langFilter.value = langs
        writeList("langs.json", String.serializer(), langs.toList())
        bump()
    }

    fun setSourceOrder(order: List<String>) {
        _sourceOrder.value = order
        writeList("order.json", String.serializer(), order)
        bump()
    }

    fun addLocalSource(name: String, treeUri: String): LocalMangaSourceConfig {
        val cfg = LocalMangaSourceConfig(
            id = "local_${treeUri.hashCode().toUInt().toString(16)}",
            name = name.ifBlank { "Local Manga" },
            treeUri = treeUri,
        )
        val next = _localConfigs.value.filterNot { it.id == cfg.id } + cfg
        _localConfigs.value = next
        writeList("local.json", LocalMangaSourceConfig.serializer(), next)
        bump()
        return cfg
    }

    fun removeLocalSource(id: String) {
        val next = _localConfigs.value.filterNot { it.id == id }
        _localConfigs.value = next
        writeList("local.json", LocalMangaSourceConfig.serializer(), next)
        if (_activeSourceId.value == id) setActiveSource(ALL_SOURCE_ID)
        bump()
    }

    fun addHtmlSource(config: HtmlSourceConfig) {
        val next = _htmlConfigs.value.filterNot { it.id == config.id } + config
        _htmlConfigs.value = next
        writeList("html.json", HtmlSourceConfig.serializer(), next)
        bump()
    }

    fun removeHtmlSource(id: String) {
        val next = _htmlConfigs.value.filterNot { it.id == id }
        _htmlConfigs.value = next
        writeList("html.json", HtmlSourceConfig.serializer(), next)
        if (_activeSourceId.value == id) setActiveSource(ALL_SOURCE_ID)
        bump()
    }

    fun allProviders(): List<MangaProvider> {
        val tachi = TachiyomiLoader.providers.value
        val plugins = MangaPluginStore.plugins.value.filter { it.enabled }.map { HarborPluginProvider(it) }
        val mangayomi = MangaPluginStore.mangayomiSources.value.filter { it.enabled }.map { MangayomiJsProvider(it) }
        val locals = if (::appContext.isInitialized) _localConfigs.value.map { LocalMangaProvider(appContext, it) } else emptyList()
        val htmls = _htmlConfigs.value.map { HtmlMangaProvider(it) }
        val raw = (tachi + SuwayomiServers.providers() + plugins + mangayomi + locals + htmls).filterNot { app.harbor.android.data.AdultContent.hidden && it.nsfw }
        val order = _sourceOrder.value
        if (order.isEmpty()) return raw
        val rank = order.withIndex().associate { it.value to it.index }
        return raw.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    fun filteredProviders(): List<MangaProvider> {
        val langs = _langFilter.value
        val all = allProviders()
        if (langs.isEmpty() || "all" in langs) return all
        return all.filter { p ->
            val l = p.lang.lowercase()
            l in langs || l == "all" || l == "multi"
        }
    }

    /** The sources in the order they're asked together; only the first several are, so each extension comes before another's second language. */
    fun askedTogether(): List<MangaProvider> =
        onePerExtensionFirst(filteredProviders(), app.harbor.android.i18n.I18n.code, { it.name }, { it.lang })

    fun listSources(): List<MangaSource> {
        val out = mutableListOf<MangaSource>()
        TachiyomiLoader.providers.value.forEach { p ->
            out += MangaSource(p.id, p.name, p.baseUrl, MangaSourceKind.TACHIYOMI, p.lang, p.iconUrl, p.nsfw)
        }
        SuwayomiServers.servers.value.forEach { s ->
            out += MangaSource(s.id, SuwayomiServers.label(s.id) ?: s.name, s.baseUrl, MangaSourceKind.SUWAYOMI, "all")
        }
        MangaPluginStore.plugins.value.filter { it.enabled }.forEach { p ->
            out += MangaSource(p.id, p.name, p.baseUrl, MangaSourceKind.PLUGIN, p.lang, p.icon, p.nsfw)
        }
        MangaPluginStore.mangayomiSources.value.filter { it.enabled }.forEach { p ->
            out += MangaSource(p.id, p.name, p.baseUrl, MangaSourceKind.MANGAYOMI, p.lang, p.iconUrl, p.isNsfw)
        }
        _localConfigs.value.forEach { c ->
            out += MangaSource(c.id, c.name, c.treeUri, MangaSourceKind.LOCAL, "all")
        }
        _htmlConfigs.value.forEach { c ->
            out += MangaSource(c.id, c.name, c.baseUrl, MangaSourceKind.HTML, "en", c.iconUrl)
        }
        if (app.harbor.android.data.AdultContent.hidden) out.removeAll { it.nsfw }
        return out
    }

    /** The adult content switch changed: pages showing the sources look again. */
    fun adultContentChanged() = bump()

    fun hasAnySource(): Boolean = allProviders().isNotEmpty()

    fun providerById(id: String): MangaProvider? = allProviders().firstOrNull { it.id == id }

    /** Split a routed ID (`providerId::origId`) back into provider + raw ID. */
    fun routeById(id: String): Pair<MangaProvider, String>? {
        val idx = id.indexOf("::")
        if (idx <= 0) return null
        val pid = id.substring(0, idx)
        val orig = id.substring(idx + 2)
        val provider = providerById(pid) ?: return null
        return provider to orig
    }

    fun tagId(providerId: String, rawId: String): String =
        if (rawId.startsWith("$providerId::")) rawId else "$providerId::$rawId"
}

/** High-level cached Manga API mirroring PC src/lib/manga/api.ts. */
object MangaApi {
    private const val CALL_TIMEOUT_MS = 14_000L
    /** A server asks the site itself first. */
    private const val SHELF_TIMEOUT_MS = 40_000L
    private const val PAGES_TIMEOUT_MS = 25_000L

    private data class CacheEntry<T>(val at: Long, val value: T)

    private val detailCache = ConcurrentHashMap<String, CacheEntry<MangaSummary>>()
    private val chapterCache = ConcurrentHashMap<String, CacheEntry<List<MangaChapter>>>()
    private val pageCache = ConcurrentHashMap<String, CacheEntry<List<MangaPage>>>()
    /** Page lists being asked for: opening the chapter that is being made ready joins in rather than asking again. */
    private val pageAsks = ConcurrentHashMap<String, Deferred<List<MangaPage>>>()
    private val asking = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val summarySeeds = ConcurrentHashMap<String, MangaSummary>()

    /** Why a source's last list didn't come, by source: "nothing found" is only for one that answered. */
    private val _problems = MutableStateFlow<Map<String, String>>(emptyMap())
    val problems: StateFlow<Map<String, String>> = _problems.asStateFlow()

    /** What [p] answers to [ask] in time, tagged with its source; none, with the reason kept, when it fails. */
    private suspend fun asked(p: MangaProvider, ask: suspend (MangaProvider) -> List<MangaSummary>): List<MangaSummary> {
        var problem: String? = null
        val list = withTimeoutOrNull(CALL_TIMEOUT_MS) {
            try {
                ask(p).map { m -> m.copy(id = MangaSources.tagId(p.id, m.id), sourceId = p.id) }
            } catch (t: Throwable) {
                // An extension's own time limit is a cancellation too; only the page's own ends this.
                currentCoroutineContext().ensureActive()
                problem = whyFailed(t)
                emptyList()
            }
        }
        if (list == null) problem = "It took too long to answer."
        val why = problem
        if (_problems.value[p.id] != why) _problems.update { if (why == null) it - p.id else it + (p.id to why) }
        return list.orEmpty()
    }

    fun clearCache() {
        detailCache.clear()
        chapterCache.clear()
        pageCache.clear()
    }

    fun cacheSizeBytes(): Long =
        (detailCache.size * 512L) + (chapterCache.size * 2048L) + (pageCache.size * 1024L)

    fun rememberSeeds(items: List<MangaSummary>) {
        for (item in items) {
            summarySeeds[item.id] = item
        }
    }

    /** What is known about a title without asking its source: from a list it was just in, or saved with it. */
    fun seedFor(id: String): MangaSummary? = summarySeeds[id] ?: MangaState.savedSummary(id)

    suspend fun popular(sourceId: String, offset: Int, tagId: String? = null): List<MangaSummary> = listed(sourceId) { it.popular(offset, tagId) }

    /** What the sources updated last; with all of them, only those that tell. */
    suspend fun latest(sourceId: String, offset: Int): List<MangaSummary> = listed(sourceId, { it.hasLatest }) { it.latest(offset) }

    /** A Suwayomi server's library and sources; null for another kind of source, or while it can't be reached. */
    suspend fun shelves(sourceId: String): SuwayomiProvider.Shelves? = withContext(Dispatchers.IO) {
        val p = MangaSources.providerById(sourceId) as? SuwayomiProvider ?: return@withContext null
        quietly { p.shelves() }?.let { s -> SuwayomiProvider.Shelves(s.library.map { it.of(p) }, s.sources).also { rememberSeeds(it.library) } }
    }

    /** The first page of a server's source, beside its others; null when it didn't come. */
    suspend fun shelf(sourceId: String, tagId: String, latest: Boolean): List<MangaSummary>? = withContext(Dispatchers.IO) {
        val p = MangaSources.providerById(sourceId) as? SuwayomiProvider ?: return@withContext null
        quietly { if (latest) p.latest(0, tagId) else p.popular(0, tagId) }?.map { it.of(p) }?.distinctBy { it.id }?.also(::rememberSeeds)
    }

    private fun MangaSummary.of(p: MangaProvider) = copy(id = MangaSources.tagId(p.id, id), sourceId = p.id)

    private suspend fun <T> quietly(ask: suspend () -> T): T? = withTimeoutOrNull(SHELF_TIMEOUT_MS) {
        try {
            ask()
        } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    suspend fun latestIn(sourceId: String, offset: Int, tagId: String): List<MangaSummary> = listed(sourceId) { (it as? SuwayomiProvider)?.latest(offset, tagId).orEmpty() }

    fun hasLatest(sourceId: String): Boolean =
        if (sourceId == MangaSources.ALL_SOURCE_ID) MangaSources.filteredProviders().any { it.hasLatest } else MangaSources.providerById(sourceId)?.hasLatest == true

    /** A source's own filters, as new; none for all sources together. */
    suspend fun filters(sourceId: String): FilterList = withTimeoutOrNull(CALL_TIMEOUT_MS) {
        try {
            MangaSources.providerById(sourceId)?.filters()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    } ?: FilterList()

    suspend fun filtered(sourceId: String, query: String, filters: FilterList, offset: Int = 0): List<MangaSummary> = listed(sourceId) { it.filtered(query, filters, offset) }

    private suspend fun listed(sourceId: String, only: (MangaProvider) -> Boolean = { true }, ask: suspend (MangaProvider) -> List<MangaSummary>): List<MangaSummary> =
        withContext(Dispatchers.IO) {
            if (sourceId == MangaSources.ALL_SOURCE_ID) {
                val providers = MangaSources.askedTogether().filter(only).take(8)
                val results = coroutineScope {
                    providers.map { p ->
                        async {
                            asked(p, ask)
                        }
                    }.awaitAll()
                }
                // Two sources often carry the same series: show it once (the first source's copy), not twice in a row.
                val merged = interleave(results).distinctBy { m -> m.title.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { m.id } }
                rememberSeeds(merged)
                merged
            } else {
                val p = MangaSources.providerById(sourceId) ?: return@withContext emptyList()
                val list = asked(p, ask)
                rememberSeeds(list)
                list
            }
        }

    suspend fun search(sourceId: String, query: String, offset: Int, tagId: String? = null): List<MangaSummary> =
        withContext(Dispatchers.IO) {
            if (query.isBlank() && tagId == null) return@withContext popular(sourceId, offset)
            if (sourceId == MangaSources.ALL_SOURCE_ID) {
                val providers = MangaSources.askedTogether().take(12)
                val results = coroutineScope {
                    providers.map { p ->
                        async {
                            asked(p) { it.search(query, offset, tagId) }
                        }
                    }.awaitAll()
                }
                val merged = rankMangaSearch(results.flatten(), query)
                rememberSeeds(merged)
                merged
            } else {
                val p = MangaSources.providerById(sourceId) ?: return@withContext emptyList()
                val list = asked(p) { it.search(query, offset, tagId) }
                rememberSeeds(list)
                list
            }
        }

    data class SearchGroup(val sourceId: String, val name: String, val items: List<MangaSummary>)

    suspend fun searchGrouped(query: String): List<SearchGroup> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val providers = MangaSources.askedTogether().take(12)
        coroutineScope {
            providers.map { p ->
                async {
                    val items = asked(p) { it.search(query, 0, null) }
                    rememberSeeds(items)
                    if (items.isEmpty()) null else SearchGroup(p.id, p.name, rankMangaSearch(items, query))
                }
            }.awaitAll().filterNotNull()
        }
    }

    suspend fun resolvePortable(title: String): MangaSummary? = withContext(Dispatchers.IO) {
        val hits = search(MangaSources.ALL_SOURCE_ID, stripColorTag(title), 0)
        hits.firstOrNull { isConfidentTitleMatch(title, it.title, listOfNotNull(it.altTitle)) }
            ?: hits.firstOrNull()
    }

    suspend fun detail(id: String): MangaSummary? = withContext(Dispatchers.IO) {
        if (isPortableMangaId(id)) {
            val title = portableTitleOf(id)
            val resolved = resolvePortable(title)
            if (resolved != null) return@withContext detail(resolved.id) ?: resolved
            val mu = MangaUpdatesApi.lookup(title)
            return@withContext MangaSummary(
                id = id,
                title = mu?.title ?: title,
                cover = mu?.image,
                description = mu?.description,
                year = mu?.year?.toIntOrNull(),
                status = mu?.status,
                author = mu?.authors?.firstOrNull()?.name,
            )
        }
        val now = System.currentTimeMillis()
        detailCache[id]?.takeIf { now - it.at < 20 * 60_000L }?.let { return@withContext it.value }
        val (provider, orig) = MangaSources.routeById(id) ?: return@withContext seedFor(id)
        val loaded = withTimeoutOrNull(CALL_TIMEOUT_MS) {
            runCatching { provider.detail(orig) }.getOrNull()
        }
        val seed = seedFor(id)
        val merged = when {
            loaded != null && seed != null -> loaded.copy(
                id = id,
                title = loaded.title.ifBlank { seed.title },
                cover = loaded.cover ?: seed.cover,
                description = loaded.description ?: seed.description,
                author = loaded.author ?: seed.author,
                status = loaded.status ?: seed.status,
                sourceId = provider.id,
            )
            loaded != null -> loaded.copy(id = id, title = loaded.title.ifBlank { orig }, sourceId = provider.id)
            else -> seed
        }
        if (merged != null) detailCache[id] = CacheEntry(now, merged)
        merged
    }

    suspend fun chapters(id: String, refresh: Boolean = false): List<MangaChapter> = withContext(Dispatchers.IO) {
        if (isPortableMangaId(id)) {
            val resolved = resolvePortable(portableTitleOf(id)) ?: return@withContext emptyList()
            return@withContext chapters(resolved.id, refresh)
        }
        val now = System.currentTimeMillis()
        if (!refresh) {
            chapterCache[id]?.takeIf { now - it.at < 20 * 60_000L }?.let { return@withContext it.value }
        }
        val (provider, orig) = MangaSources.routeById(id) ?: return@withContext emptyList()
        val list = withTimeoutOrNull(CALL_TIMEOUT_MS) {
            runCatching {
                provider.chapters(orig, refresh).map { ch ->
                    val fullId = MangaSources.tagId(provider.id, ch.id)
                    ch.copy(
                        id = fullId,
                        downloaded = ch.downloaded || MangaState.isChapterDownloaded(fullId),
                    )
                }
            }.getOrDefault(emptyList())
        }.orEmpty()
        if (list.isNotEmpty()) chapterCache[id] = CacheEntry(now, list)
        list
    }

    suspend fun pageUrls(chapterId: String, refresh: Boolean = false): List<MangaPage> = withContext(Dispatchers.IO) {
        // Offline downloaded pages take priority when present.
        val localPages = MangaState.downloadedPages(chapterId)
        if (localPages.isNotEmpty()) return@withContext localPages

        val now = System.currentTimeMillis()
        if (!refresh) {
            pageCache[chapterId]?.takeIf { now - it.at < 5 * 60_000L }?.let { return@withContext it.value }
        }
        val (provider, orig) = MangaSources.routeById(chapterId) ?: return@withContext emptyList()
        val ask = synchronized(pageAsks) {
            pageAsks[chapterId]?.takeIf { it.isActive } ?: asking.async {
                withTimeoutOrNull(PAGES_TIMEOUT_MS) { runCatching { provider.pageUrls(orig) }.getOrDefault(emptyList()) }.orEmpty()
                    .also { if (it.isNotEmpty()) pageCache[chapterId] = CacheEntry(System.currentTimeMillis(), it) }
            }.also { started ->
                pageAsks[chapterId] = started
                started.invokeOnCompletion { pageAsks.remove(chapterId, started) }
            }
        }
        ask.await()
    }

    /** Where the chapter can be seen on the web: its own page, else the picture of [page], else its source's site. */
    suspend fun chapterUrl(chapterId: String, page: MangaPage?): String? = withContext(Dispatchers.IO) {
        val (provider, orig) = MangaSources.routeById(chapterId) ?: return@withContext null
        val own = withTimeoutOrNull(CALL_TIMEOUT_MS) { runCatching { provider.chapterUrl(orig) }.getOrNull() }
        // A server's address needs its password and shows nothing a browser could help with.
        listOf(own, page?.url?.takeIf { provider !is SuwayomiProvider && !app.harbor.android.data.manga.tachiyomi.ExtensionPages.standsIn(it) }, provider.baseUrl.takeIf { provider !is SuwayomiProvider })
            .firstOrNull { it?.startsWith("http") == true }
    }

    private fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = mutableListOf<T>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) {
            for (l in lists) if (i < l.size) out += l[i]
        }
        return out
    }
}

/** A source whose site turned Harbor away, most often for want of its Cloudflare check. */
internal const val SITE_BLOCKS = "Its site is blocking apps right now."

/** What went wrong with a source, in words that say what to do about it; the address it asked is left out. */
internal fun whyFailed(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(6).toList()
    val said = causes.mapNotNull { it.message }.joinToString(" ")
    val code = Regex("(?i)(?:http(?: error)?|status|code)[ :=]*(\\d{3})").find(said)?.groupValues?.get(1)?.toInt()
    return when {
        causes.any { it is java.net.UnknownHostException } -> "Its site can't be found. It may have moved: look for an update to the extension."
        causes.any { it is java.net.SocketTimeoutException } -> "It took too long to answer."
        causes.any { it is java.net.ConnectException || it is javax.net.ssl.SSLException } -> "Its site refused the connection."
        said.contains("cloudflare", true) || code == 403 || code == 503 -> SITE_BLOCKS
        code == 404 || code == 410 -> "Its page is gone. Look for an update to the extension."
        code == 429 -> "Its site got too many requests. Wait a minute."
        code != null && code >= 500 -> "Its site is having trouble right now."
        causes.any { it is LinkageError } -> "The extension needs something this version of Harbor doesn't have."
        else -> "The extension couldn't read its site. It may need an update."
    }
}

/** Every extension's best language first (yours, then English), then their second ones, and so on. */
internal fun <T> onePerExtensionFirst(sources: List<T>, language: String, name: (T) -> String, lang: (T) -> String): List<T> {
    fun rank(s: T) = when (lang(s).lowercase().substringBefore('-')) {
        language.lowercase().substringBefore('-') -> 0
        "all", "multi" -> 1
        "en" -> 2
        else -> 3
    }
    val groups = sources.groupBy(name).values.map { it.sortedBy(::rank) }
    return (0 until (groups.maxOfOrNull { it.size } ?: 0)).flatMap { i -> groups.mapNotNull { it.getOrNull(i) } }
}
