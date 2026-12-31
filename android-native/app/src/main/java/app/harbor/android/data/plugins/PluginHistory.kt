package app.harbor.android.data.plugins

import android.content.Context
import android.content.SharedPreferences
import app.harbor.android.data.CwItem
import app.harbor.android.data.KidsFilter
import app.harbor.android.data.LibraryProgress
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * What you're watching from plugins, for Continue watching: one place per title, newest first, each
 * profile's own. Kept on this device alone: a plugin's titles mean nothing to Stremio or a tracker.
 */
object PluginHistory {
    /** A title, where you are in it, and all it takes to open it again after a restart. */
    @Serializable
    data class Entry(
        val key: String, val pluginId: String, val apiName: String, val url: String,
        val name: String, val poster: String? = null, val background: String? = null,
        val headers: Map<String, String> = emptyMap(), val series: Boolean = false,
        /** What the plugin finds the film's or episode's links by. */
        val data: String,
        val season: Int? = null, val episode: Int? = null, val episodeName: String? = null,
        val positionMs: Long = 0, val durationMs: Long = 0, val updatedAt: Long = 0,
        /** The episode after one you finished: not started yet. */
        val upNext: Boolean = false,
        /** The server it last played from ([PluginServers.of]). */
        val server: String? = null,
    )

    const val PREFIX = "plugin:"
    private const val KEPT = 30
    private const val STARTED_MS = 10_000L
    private val serializer = ListSerializer(Entry.serializer())

    private lateinit var app: Context
    private lateinit var scope: CoroutineScope
    private lateinit var prefs: SharedPreferences
    private val stored = MutableStateFlow<Map<String, List<Entry>>>(emptyMap())
    private val stateView = stored.asStateFlow()

    /** Every read goes through here, so nothing sees the history before it is read (see [ensureLoaded]). */
    private val _state: MutableStateFlow<Map<String, List<Entry>>> get() { ensureLoaded(); return stored }
    /** Every profile's titles, by profile. */
    val state: StateFlow<Map<String, List<Entry>>> get() { ensureLoaded(); return stateView }

    fun init(context: Context, scope: CoroutineScope) {
        app = context.applicationContext
        this.scope = scope
        prefs = app.getSharedPreferences("plugin-history", Context.MODE_PRIVATE)
        // Read and decoded off the main thread at launch; anything that asks sooner waits for it.
        Thread({ ensureLoaded() }, "harbor-plugin-history").apply { isDaemon = true }.start()
    }

    @Volatile private var loaded = false
    private val loading = Any()

    private fun ensureLoaded() {
        if (loaded || !::prefs.isInitialized) return
        synchronized(loading) {
            if (loaded) return
            stored.value = prefs.all.mapNotNull { (profile, saved) ->
                runCatching { profile to Net.json.decodeFromString(serializer, saved as String) }.getOrNull()
            }.toMap()
            loaded = true
        }
    }

    /** Your place in what the player has open. [checkpoint]: only written to disk, as it plays on. */
    fun played(profile: String, metaId: String, videoId: String, positionMs: Long, durationMs: Long, checkpoint: Boolean = false, server: String? = null) {
        if (!::prefs.isInitialized || !metaId.startsWith(PREFIX) || !videoId.startsWith(PREFIX)) return
        if (durationMs <= 0 || positionMs < STARTED_MS) return
        val key = metaId.removePrefix(PREFIX)
        val data = videoId.removePrefix(PREFIX)
        val list = _state.value[profile].orEmpty()
        val before = list.firstOrNull { it.key == key }
        val now = entry(key, data, positionMs, durationMs, before, PluginBrowse.item(key), PluginBrowse.opened(key), System.currentTimeMillis())
            ?.copy(server = server ?: before?.server) ?: return
        val finished = positionMs >= durationMs * LibraryProgress.FINISHED
        if (checkpoint) {
            if (!finished) write(profile, with(list, now))
            return
        }
        if (!finished) { save(profile) { with(it, now) }; return }
        val title = PluginBrowse.opened(key)
        when {
            !now.series -> remove(profile, key)
            title != null -> advance(profile, now, title.episodes)
            // Opened from its card after a restart: its episodes have to be asked for.
            else -> {
                save(profile) { with(it, now) }
                val item = PluginBrowse.item(key) ?: return
                scope.launch { PluginBrowse.title(app, item).onSuccess { advance(profile, now, it.episodes) } }
            }
        }
    }

    private fun advance(profile: String, done: Entry, episodes: List<PluginBrowse.Episode>) = save(profile) { list ->
        // Another of its episodes was started while its list was on the way: that one stays.
        if (list.any { it.key == done.key && it.updatedAt > done.updatedAt }) return@save list
        val next = next(episodes, done.data, done.season, done.episode)
        if (next == null) list.filterNot { it.key == done.key } else with(list, done.copy(
            data = next.data, season = next.season, episode = next.episode, episodeName = next.name,
            positionMs = 0, durationMs = 0, upNext = true,
        ))
    }

    fun remove(profile: String, key: String) = save(profile) { list -> list.filterNot { it.key == key } }

    /** A deleted profile's titles go with it. */
    fun forget(profile: String) {
        if (!::prefs.isInitialized) return
        _state.update { it - profile }
        prefs.edit().remove(profile).apply()
    }

    private fun save(profile: String, change: (List<Entry>) -> List<Entry>) {
        _state.update { it + (profile to change(it[profile].orEmpty())) }
        write(profile, _state.value[profile].orEmpty())
    }

    private fun write(profile: String, list: List<Entry>) = prefs.edit().putString(profile, Net.json.encodeToString(serializer, list)).apply()

    private fun with(list: List<Entry>, entry: Entry): List<Entry> = (listOf(entry) + list.filterNot { it.key == entry.key }).take(KEPT)

    /** Null when nothing is known of the title: it can't be opened again. */
    internal fun entry(
        key: String, data: String, positionMs: Long, durationMs: Long,
        before: Entry?, item: PluginBrowse.Item?, title: PluginBrowse.Title?, now: Long,
    ): Entry? {
        val known = item ?: return before?.takeIf { it.data == data }?.copy(positionMs = positionMs, durationMs = durationMs, updatedAt = now, upNext = false)
        val same = before?.takeIf { it.data == data }
        val episode = title?.episodes?.firstOrNull { it.data == data }
        return Entry(
            key, known.pluginId, known.apiName, known.url,
            title?.name ?: before?.name ?: known.name, title?.poster ?: before?.poster ?: known.poster, title?.background ?: before?.background,
            known.posterHeaders,
            if (title != null) title.episodes.isNotEmpty() else before?.series ?: known.series,
            data, episode?.season ?: same?.season, episode?.episode ?: same?.episode, episode?.name ?: same?.episodeName,
            positionMs, durationMs, now,
        )
    }

    /**
     * The episode after this one, among [episodes] in order. A plugin can list an episode more than once
     * (sub, then dub): the next one is taken from the same place among its own.
     */
    internal fun next(episodes: List<PluginBrowse.Episode>, data: String, season: Int?, episode: Int?): PluginBrowse.Episode? {
        fun number(e: PluginBrowse.Episode) = (e.season ?: 0) to e.episode
        val at = episodes.indexOfFirst { it.data == data }.takeIf { it >= 0 }
            ?: episodes.indexOfFirst { episode != null && it.season == season && it.episode == episode }.takeIf { it >= 0 } ?: return null
        val now = episodes[at]
        if (now.episode == null) return episodes.getOrNull(at + 1)
        val turn = episodes.subList(0, at).count { number(it) == number(now) }
        val following = episodes.drop(at + 1).firstOrNull { number(it) != number(now) } ?: return null
        val versions = episodes.filter { number(it) == number(following) }
        return versions.getOrNull(turn) ?: versions.first()
    }

    /** The title again, for a page opened from its card after a restart. */
    internal fun item(key: String): PluginBrowse.Item? = _state.value.values.asSequence().flatten().firstOrNull { it.key == key }?.let {
        PluginBrowse.Item(it.key, it.pluginId, it.apiName, it.url, it.name, it.poster, it.headers, it.series)
    }

    /** The server this title last played from. */
    fun server(profile: String, key: String): String? = _state.value[profile].orEmpty().firstOrNull { it.key == key }?.server

    /** The season and episode of a card's link, to find it again once that link is too old. */
    internal fun episodeOf(key: String, data: String): Entry? = _state.value.values.asSequence().flatten().firstOrNull { it.key == key && it.data == data }

    /** What a plugin's site wants with a request for its artwork (a Referer), by the picture's address. */
    fun headersFor(url: String): Map<String, String> = _state.value.values.asSequence().flatten()
        .firstOrNull { it.headers.isNotEmpty() && (it.poster == url || it.background == url) }?.headers.orEmpty()

    /** The cards to show: only of plugins that can play now, and none on a kids profile. */
    fun cards(entries: List<Entry>, plugins: PluginState): List<CwItem> {
        if (!plugins.prefs.enabled || KidsFilter.activeKid != null) return emptyList()
        val running = plugins.installed.filter { it.runs && it.format == FORMAT_ANDROID }.map { it.id }.toSet()
        return entries.filter { it.pluginId in running }.map(::card)
    }

    internal fun card(e: Entry) = CwItem(
        Meta(id = PREFIX + e.key, type = if (e.series) "series" else "movie", name = e.name, poster = e.poster, background = e.background),
        PREFIX + e.data, e.positionMs, e.durationMs, e.season, e.episode, e.updatedAt, upNext = e.upNext,
    )

    fun isPlugin(item: CwItem): Boolean = item.meta.id.startsWith(PREFIX)

    /** "S1E3", or "E3" for a plugin that names no season: the title pages' own label. */
    fun label(item: CwItem): String? = listOfNotNull(item.season?.let { "S$it" }, item.episode?.let { "E$it" }).joinToString("").ifEmpty { null }
}

/** Sends a plugin's artwork headers wherever one of its cards is drawn. */
class PluginArtHeaders : coil.intercept.Interceptor {
    override suspend fun intercept(chain: coil.intercept.Interceptor.Chain): coil.request.ImageResult {
        val headers = (chain.request.data as? String)?.let(PluginHistory::headersFor).orEmpty()
        if (headers.isEmpty()) return chain.proceed(chain.request)
        return chain.proceed(chain.request.newBuilder().apply { headers.forEach { (name, value) -> setHeader(name, value) } }.build())
    }
}
