package app.harbor.android.data.plugins

import kotlinx.coroutines.flow.first
import android.content.Context
import app.harbor.android.data.Stream
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Harbor's Plugins page (src/lib/streams/plugins/catalogues.ts and extension/listing.ts,
 * detail.ts): each installed extension's own home rows, its title pages, and their links.
 */
object PluginBrowse {
    /** One poster on a plugin's row, and enough to open it again. */
    data class Item(
        val key: String,
        val pluginId: String,
        val apiName: String,
        val url: String,
        val name: String,
        val poster: String?,
        val posterHeaders: Map<String, String>,
        val series: Boolean,
        /** What the provider says of the file ("HD", "Cam", "BlueRay"), for the poster's badge. */
        val quality: String? = null,
        /** Dub / Sub, when the provider says (PC's poster languages). */
        val language: String? = null,
    )

    /** One row of a plugin's home page ("WitAnime · Anime"). */
    data class Row(
        val pluginId: String, val pluginName: String, val pluginIcon: String?, val apiName: String, val title: String, val items: List<Item>,
        /** The home-page section it came from, so View all can read its next pages. */
        val pageName: String = title, val pageData: String = "", val horizontal: Boolean = false,
    ) {
        /** Stable across loads: what Arrange remembers a row by. */
        val key: String get() = "$apiName|$title"
    }

    /** One plugin's answers to a search, provider by provider (extension/search.ts). */
    data class SearchGroup(val pluginId: String, val pluginName: String, val pluginIcon: String?, val providers: List<Pair<String, List<Item>>>)

    data class Episode(val season: Int?, val episode: Int?, val name: String?, val poster: String?, val description: String?, val data: String)

    data class Title(
        val item: Item,
        val name: String,
        val year: Int?,
        val plot: String?,
        val poster: String?,
        val background: String?,
        val tags: List<String>,
        /** The film's data, for a film; series have episodes instead. */
        val movieData: String?,
        val episodes: List<Episode>,
    )

    private val items = ConcurrentHashMap<String, Item>()

    fun item(key: String): Item? = items[key] ?: PluginHistory.item(key)

    /** The title pages opened lately, for their episodes. */
    private val titles = ConcurrentHashMap<String, Title>()

    /** What an opened title's page said, while the app runs. */
    fun opened(key: String): Title? = titles[key]

    private val seriesTypes = setOf(TvType.TvSeries, TvType.Anime, TvType.OVA, TvType.Cartoon, TvType.AsianDrama)

    private fun itemOf(plugin: InstalledPlugin, api: MainAPI, r: SearchResponse): Item? {
        val url = runCatching { r.url }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val key = "${plugin.id}|${api.name}|$url"
        return Item(
            key, plugin.id, api.name, url, runCatching { r.name }.getOrNull().orEmpty(),
            runCatching { r.posterUrl }.getOrNull(), runCatching { r.posterHeaders }.getOrNull().orEmpty(),
            runCatching { r.type }.getOrNull() in seriesTypes,
            runCatching { r.quality?.name }.getOrNull()?.let(::qualityLabel),
            runCatching {
                (r as? com.lagradost.cloudstream3.AnimeSearchResponse)?.dubStatus?.map { if (it.name.startsWith("Dub")) "DUB" else "SUB" }?.distinct()?.sorted()?.joinToString(" · ")
            }.getOrNull()?.ifBlank { null },
        ).also { items[key] = it }
    }

    private fun qualityLabel(name: String): String? = when (name) {
        "HD", "SD", "UHD", "FourK" -> if (name == "FourK") "4K" else name
        "Cam", "CamRip", "HdCam", "Telesync", "Telecine", "WorkPrint" -> "CAM"
        "BlueRay" -> "BluRay"
        "WebRip" -> "WEBRip"
        "DVD" -> "DVD"
        "HQ" -> "HQ"
        else -> null
    }

    private val _byPlugin = MutableStateFlow<Map<String, List<Row>>>(emptyMap())
    /** Each plugin's home rows, once it has been opened on the Plugins page. */
    val byPlugin: StateFlow<Map<String, List<Row>>> = _byPlugin.asStateFlow()
    private val _loadingIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingIds: StateFlow<Set<String>> = _loadingIds.asStateFlow()
    private val gate = Semaphore(6)

    /** Without rows that hold just what an earlier one does: some sources answer every category with the same titles. */
    fun List<Row>.withoutRepeats(): List<Row> = distinctBy { row -> row.apiName to row.items.map { it.url } }

    /** Whether Search asks plugins too. Never on a kids profile: plugins say nothing about a title's age. */
    fun inSearch(state: PluginState): Boolean =
        state.prefs.enabled && state.prefs.inSearch && app.harbor.android.data.KidsFilter.activeKid == null && state.installed.any { it.runs && it.format == FORMAT_ANDROID }

    private fun enabled() = Plugins.state.value.installed.filter { it.runs && it.format == FORMAT_ANDROID }

    /**
     * One plugin's home rows, filled in as each answers (a few at a time, each row given 20 seconds).
     * Only the plugin you pick is asked, and its rows are kept until `force` asks again.
     */
    suspend fun loadPlugin(context: Context, pluginId: String, force: Boolean = false) = withContext(Dispatchers.IO) {
        val plugin = enabled().firstOrNull { it.id == pluginId } ?: return@withContext
        if (!Plugins.prefs.enabled) return@withContext
        // A load still running (or one being cut short as you switched plugins) is waited for: a
        // cancelled one clears its rows when it ends, and then this one loads them again.
        if (!force && pluginId in _loadingIds.value) _loadingIds.first { pluginId !in it }
        if (!force && (pluginId in _byPlugin.value || pluginId in _loadingIds.value)) return@withContext
        _loadingIds.update { it + pluginId }
        _byPlugin.update { it + (pluginId to emptyList()) }
        var complete = false
        try {
            val apis = CloudstreamHost.load(context, plugin).getOrNull().orEmpty().filter { runCatching { it.hasMainPage }.getOrDefault(false) }
            coroutineScope {
                apis.flatMap { api -> runCatching { api.mainPage }.getOrNull().orEmpty().map { api to it } }.map { (api, page) ->
                    async {
                        gate.withPermit {
                            val answer = withTimeoutOrNull(20_000) {
                                runCatching { api.getMainPage(1, MainPageRequest(page.name, page.data, page.horizontalImages)) }.getOrNull()
                            }
                            answer?.items.orEmpty().forEach { list ->
                                val shown = list.list.mapNotNull { itemOf(plugin, api, it) }.distinctBy { it.url }
                                if (shown.isNotEmpty()) {
                                    val row = Row(plugin.id, plugin.name, plugin.icon, api.name, list.name.ifBlank { page.name }, shown, page.name, page.data, page.horizontalImages)
                                    _byPlugin.update { m -> m + (pluginId to (m[pluginId].orEmpty().filterNot { it.key == row.key } + row)) }
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            complete = true
        } finally {
            // Cut short (you picked another plugin first): forgotten, so coming back loads it again.
            if (!complete) _byPlugin.update { it - pluginId }
            _loadingIds.update { it - pluginId }
        }
    }

    /** A row's page `page` (1 is what the row shows), for View all. */
    suspend fun page(context: Context, row: Row, page: Int): List<Item> = withContext(Dispatchers.IO) {
        val plugin = enabled().firstOrNull { it.id == row.pluginId } ?: return@withContext emptyList()
        val api = CloudstreamHost.load(context, plugin).getOrNull().orEmpty().firstOrNull { it.name == row.apiName } ?: return@withContext emptyList()
        val answer = withTimeoutOrNull(20_000) {
            runCatching { api.getMainPage(page, MainPageRequest(row.pageName, row.pageData, row.horizontal)) }.getOrNull()
        } ?: return@withContext emptyList()
        val lists = answer.items
        (lists.firstOrNull { it.name.ifBlank { row.pageName } == row.title } ?: lists.firstOrNull())
            ?.list.orEmpty().mapNotNull { itemOf(plugin, api, it) }
    }

    /**
     * Every enabled plugin's answers for `query`, each plugin's drawn as it lands ([onPartial]) rather
     * than all at the end: the slowest provider has twenty seconds and would hold the rest back.
     */
    suspend fun search(context: Context, query: String, onPartial: (List<SearchGroup>) -> Unit): List<SearchGroup> = withContext(Dispatchers.IO) {
        val found = java.util.Collections.synchronizedList(mutableListOf<SearchGroup>())
        val order = enabled().map { it.id }
        fun snapshot() = synchronized(found) { found.sortedBy { order.indexOf(it.pluginId) } }
        coroutineScope {
            enabled().map { plugin ->
                async {
                    val apis = CloudstreamHost.load(context, plugin).getOrNull().orEmpty()
                    val providers = apis.map { api ->
                        async {
                            gate.withPermit {
                                val hits = withTimeoutOrNull(20_000) { runCatching { CloudstreamHost.find(api, query) }.getOrNull() }.orEmpty()
                                api.name to hits.mapNotNull { itemOf(plugin, api, it) }.distinctBy { it.url }
                            }
                        }
                    }.awaitAll().filter { it.second.isNotEmpty() }
                    if (providers.isNotEmpty()) {
                        found.add(SearchGroup(plugin.id, plugin.name, plugin.icon, providers))
                        onPartial(snapshot())
                    }
                }
            }.awaitAll()
        }
        snapshot()
    }

    /** More search results from one provider, for a search's View all (page 1 is the first). */
    suspend fun searchPage(context: Context, pluginId: String, apiName: String, query: String, page: Int): List<Item> = withContext(Dispatchers.IO) {
        if (page > 1) return@withContext emptyList()
        val plugin = enabled().firstOrNull { it.id == pluginId } ?: return@withContext emptyList()
        val api = CloudstreamHost.load(context, plugin).getOrNull().orEmpty().firstOrNull { it.name == apiName } ?: return@withContext emptyList()
        withTimeoutOrNull(20_000) { runCatching { CloudstreamHost.find(api, query) }.getOrNull() }.orEmpty().mapNotNull { itemOf(plugin, api, it) }.distinctBy { it.url }
    }

    private fun apiFor(context: Context, item: Item): MainAPI? {
        val plugin = Plugins.state.value.installed.firstOrNull { it.id == item.pluginId } ?: return null
        val apis = CloudstreamHost.load(context, plugin).getOrNull().orEmpty()
        return apis.firstOrNull { it.name == item.apiName } ?: apis.firstOrNull()
    }

    /** A title's page from its plugin: story, artwork and episodes (detail.ts). */
    suspend fun title(context: Context, item: Item): Result<Title> = withContext(Dispatchers.IO) {
        runCatching {
            val api = apiFor(context, item) ?: error("This plugin isn't installed any more")
            val media = withTimeoutOrNull(30_000) { api.load(item.url) } ?: error("The plugin didn't answer")
            val episodes = when (media) {
                is TvSeriesLoadResponse -> media.episodes
                is AnimeLoadResponse -> media.episodes.values.flatten()
                else -> emptyList()
            }.map { Episode(it.season, it.episode, it.name, it.posterUrl, it.description, it.data) }
                .distinctBy { it.data }
                .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: Int.MAX_VALUE }))
            Title(
                item, media.name.ifBlank { item.name }, media.year, media.plot, media.posterUrl ?: item.poster,
                media.backgroundPosterUrl, media.tags.orEmpty(),
                when (media) {
                    is MovieLoadResponse -> media.dataUrl
                    is LiveStreamLoadResponse -> media.dataUrl
                    else -> null
                },
                episodes,
            ).also { if (titles.size > 40) titles.clear(); titles[item.key] = it }
        }.recoverCatching { throw if (it is Exception) it else RuntimeException(it.toString(), it) }
    }

    private class Found(val at: Long, val streams: List<Stream>)
    private val found = ConcurrentHashMap<String, Found>()

    /** The links found lately for a film or episode, so the player needn't ask for them all again. */
    fun found(item: Item, data: String): List<Stream> =
        found["${item.key}|$data"]?.takeIf { System.currentTimeMillis() - it.at < 30 * 60_000L }?.streams.orEmpty()

    private fun keep(item: Item, data: String, streams: List<Stream>) {
        if (streams.isEmpty()) return
        if (found.size > 20) found.clear()
        found["${item.key}|$data"] = Found(System.currentTimeMillis(), streams)
    }

    /**
     * Every link the plugin has for a film's or an episode's data, as streams to play.
     * `onPartial` gets the links found so far each time one arrives: a provider runs every server's
     * extractor and one slow server held the whole list back for up to 40 s (it read as a failure).
     */
    suspend fun links(context: Context, item: Item, data: String, onPartial: (List<Stream>) -> Unit = {}): List<Stream> = withContext(Dispatchers.IO) {
        val api = apiFor(context, item)
        android.util.Log.i("HarborPlugins", "links: ${item.apiName} api=${api?.name} data=${data.take(160)}")
        if (api == null) return@withContext emptyList()
        val started = System.currentTimeMillis()
        val links = mutableListOf<ExtractorLink>()
        fun snapshot() = synchronized(links) { links.toList() }.mapNotNull { CloudstreamHost.streamOf(api, it) }.distinctBy { it.url ?: it.infoHash }
        suspend fun ask(from: String) = try {
            withTimeoutOrNull(40_000) {
                api.loadLinks(from, false, { file -> PluginSubtitles.add("plugin:$data", file, api.name) }, { link ->
                    synchronized(links) { links.add(link) }
                    runCatching { snapshot().let { keep(item, data, it); onPartial(it) } }
                })
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            android.util.Log.w("HarborPlugins", "${item.apiName} loadLinks failed", t)
        }
        ask(data)
        // A Continue watching card keeps what it was opened with, which some sites let run out: its page
        // is read again then, for the same film or episode as it is there now.
        if (links.isEmpty()) PluginHistory.episodeOf(item.key, data)?.let { card ->
            val page = title(context, item).getOrNull() ?: return@let
            val fresh = if (card.series) page.episodes.firstOrNull { card.episode != null && it.season == card.season && it.episode == card.episode }?.data else page.movieData
            if (fresh != null && fresh != data) ask(fresh)
        }
        snapshot().also { keep(item, data, it) }.also { android.util.Log.i("HarborPlugins", "links: ${item.apiName} ${links.size} links -> ${it.size} streams in ${System.currentTimeMillis() - started} ms") }
    }

    /** The installed plugin's icon, for the sources page's addon logo. */
    fun iconOf(item: Item): String? = Plugins.state.value.installed.firstOrNull { it.id == item.pluginId }?.icon
}
