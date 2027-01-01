package app.harbor.android.data.iptv

import android.content.Context
import app.harbor.android.data.AppSettings
import app.harbor.android.perf.DeviceTier
import app.harbor.android.perf.Perf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

/** How the open playlist is doing. */
data class LiveStatus(val loading: Boolean = false, val error: String? = null, val fetchedAt: Long = 0)

/** The open playlist's channels as the pages list them (use-channel-pipeline.ts). Compared by identity: it can hold fifty thousand. */
class LiveLineup(
    val sourceId: String,
    val channels: List<IptvChannel>,
    val groups: List<String>,
    val counts: Map<String, Int>,
    val logos: Map<String, String?>,
    val tvgCounts: Map<String, Int>,
) {
    val byId: Map<String, IptvChannel> by lazy { channels.associateBy { it.id } }

    @Volatile private var promoted: Pair<String, List<IptvChannel>>? = null

    /** [channels] with the big networks of [region] first. Kept for the next visit, for as long as the lineup is. */
    fun networksFirst(region: String): List<IptvChannel> =
        promoted?.takeIf { it.first == region }?.second
            ?: IptvLogic.promoteTopNetworks(channels, region).also { promoted = region to it }

    companion object { val Empty = LiveLineup("", emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap()) }
}

/** The guide for the open playlist, and each channel's own programmes, worked out once and kept. */
class LiveGuide(
    val epg: EpgIndex?,
    val loading: Boolean,
    val error: String?,
    val configured: Boolean,
    private val counts: Map<String, Int>,
    private val overrides: Map<String, String>,
) {
    private val kept = object : LinkedHashMap<String, List<EpgProgram>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<EpgProgram>>?) = size > 800
    }
    fun programs(channel: IptvChannel): List<EpgProgram> {
        if (epg == null) return emptyList()
        synchronized(kept) { kept[channel.id]?.let { return it } }
        val found = IptvLogic.programs(channel, epg, counts, overrides)
        synchronized(kept) { kept[channel.id] = found }
        return found
    }
    fun now(channel: IptvChannel, nowMs: Long): NowNext = IptvLogic.nowNext(programs(channel), nowMs)

    companion object { val Empty = LiveGuide(null, false, null, false, emptyMap(), emptyMap()) }
}

/** Live TV as the app shows it: the playlist that's open, its channels in order and its guide. One for the whole app. */
@OptIn(ExperimentalCoroutinesApi::class)
object LiveTv {
    lateinit var store: IptvStore
        private set
    private lateinit var scope: CoroutineScope
    private lateinit var settings: StateFlow<AppSettings>

    private class Raw(val sourceId: String, val channels: List<IptvChannel>)
    private class RawGuide(val epg: EpgIndex? = null, val loading: Boolean = false, val error: String? = null, val configured: Boolean = false)

    private val raw = MutableStateFlow(Raw("", emptyList()))
    private val rawGuide = MutableStateFlow(RawGuide())
    private val _status = MutableStateFlow(LiveStatus())
    val status: StateFlow<LiveStatus> = _status.asStateFlow()
    lateinit var lineup: StateFlow<LiveLineup>
        private set
    lateinit var guide: StateFlow<LiveGuide>
        private set

    private var job: Job? = null
    private var opened: String? = null
    private val guidesFor = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    val region: String get() = settings.value.region.ifEmpty { Locale.getDefault().country }.ifEmpty { "US" }.uppercase(Locale.ROOT)

    fun init(context: Context, scope: CoroutineScope, settings: StateFlow<AppSettings>) {
        this.scope = scope
        this.settings = settings
        if (Perf.tier == DeviceTier.LOW) {
            IptvStore.lowMemory = true
            Xmltv.pastMs = 3 * 60 * 60_000L
            Xmltv.futureMs = 18 * 60 * 60_000L
        }
        store = IptvStore(context.applicationContext, scope)
        val place: Flow<Pair<String, List<String>>> = settings.map { region to languages(it) }.distinctUntilChanged()
        val order = combine(raw, store.pins, store.stats, store.groupPrefs, place) { r, pins, stats, prefs, (region, languages) ->
            Ordering(r, pins, stats.filterValues { it.count >= IptvLogic.MOST_WATCHED_MIN }.mapValues { it.value.count }, prefs[r.sourceId] ?: GroupPrefs(), region, languages)
        }.distinctUntilChanged()
        lineup = order.mapLatest { o -> build(o) }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, LiveLineup.Empty)
        guide = combine(rawGuide, lineup, store.epgOverrides) { g, l, overrides ->
            // Alongside, so the guide doesn't wait for it.
            g.epg?.let { scope.launch(Dispatchers.Default) { it.warm() } }
            LiveGuide(g.epg, g.loading, g.error, g.configured, l.tvgCounts, overrides)
        }
            .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, LiveGuide.Empty)
        scope.launch(Dispatchers.IO) { followCountries() }
    }

    private fun languages(s: AppSettings): List<String> =
        s.audioLanguages.mapNotNull { code -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).lowercase(Locale.ROOT).takeIf { it.isNotBlank() } }
            .ifEmpty { listOf("english") }

    /** Only what changes the order: a play that doesn't make a channel "most watched" leaves the list, and the place in it, alone. */
    private data class Ordering(
        val raw: Raw, val pins: List<String>, val watched: Map<String, Int>, val prefs: GroupPrefs, val region: String, val languages: List<String>,
    )

    private fun build(o: Ordering): LiveLineup {
        if (o.raw.channels.isEmpty()) return LiveLineup(o.raw.sourceId, emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap())
        val stats = o.watched.mapValues { (id, n) -> ChannelStat(id, o.raw.sourceId, "", url = "", count = n) }
        val channels = IptvLogic.ordered(o.raw.channels, o.region, o.languages, o.pins, stats, o.prefs)
        val counts = HashMap<String, Int>()
        val logos = HashMap<String, String?>()
        for (ch in o.raw.channels) {
            if (!IptvLogic.isLive(ch)) continue
            val g = ch.group ?: continue
            counts[g] = (counts[g] ?: 0) + 1
            if (logos[g] == null) logos[g] = ch.logo
        }
        return LiveLineup(
            o.raw.sourceId, channels, IptvLogic.groups(o.raw.channels, o.region, o.languages, o.prefs), counts, logos, IptvLogic.tvgCounts(o.raw.channels),
        )
    }

    /** Opens the active playlist if it isn't already; [force] reads it and its guide again. */
    fun open(source: PlaylistSource, force: Boolean = false) {
        if (!force && opened == source.id && _status.value.error == null) return
        val same = raw.value.sourceId == source.id
        opened = source.id
        job?.cancel()
        _status.value = LiveStatus(loading = true, fetchedAt = if (same) _status.value.fetchedAt else 0)
        if (!same) {
            raw.value = Raw(source.id, emptyList())
            rawGuide.value = RawGuide()
        }
        job = scope.launch(Dispatchers.IO) {
            try {
                var playlist = store.loadPlaylist(source, force) { partial -> if (!same) raw.value = Raw(source.id, partial) }
                show(source.id, playlist)
                if (!force && System.currentTimeMillis() - playlist.fetchedAt >= IptvStore.CACHE_TTL_MS) {
                    // Old but usable: it's on screen already, and a failed refresh leaves it there.
                    runCatching { store.loadPlaylist(source, force = true) }.onSuccess { playlist = it; show(source.id, it) }
                        .onFailure { if (it is CancellationException) throw it }
                }
                loadGuide(store.sources.value.firstOrNull { it.id == source.id } ?: source, playlist, force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _status.value = LiveStatus(error = IptvLogic.redact(e.message ?: "Couldn't load this playlist"), fetchedAt = _status.value.fetchedAt)
            }
        }
    }

    private fun show(id: String, playlist: IptvPlaylist) {
        raw.value = Raw(id, playlist.channels)
        _status.value = LiveStatus(fetchedAt = playlist.fetchedAt)
    }

    private suspend fun loadGuide(source: PlaylistSource, playlist: IptvPlaylist, force: Boolean) {
        val configured = !source.epgUrl.isNullOrBlank() || !playlist.epgUrl.isNullOrBlank() || M3u.deriveEpgUrls(source.url).isNotEmpty() ||
            store.sources.value.any { it.kind == PlaylistKind.Epg }
        store.listedGuides(source, playlist, region)?.let { guidesFor[source.id] = it }
        val before = rawGuide.value.epg
        rawGuide.value = RawGuide(before, loading = configured, configured = configured)
        var error: String? = null
        val epg = try {
            store.loadEpg(source, playlist, force, region) { part -> if (before == null && opened == source.id) rawGuide.value = RawGuide(part, loading = true, configured = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = IptvLogic.redact(e.message ?: "Couldn't load the guide")
            before
        }
        rawGuide.value = RawGuide(epg, error = error, configured = configured)
        if (source.kind == PlaylistKind.Xtream && epg?.byChannel.isNullOrEmpty()) {
            // The provider has no full guide: its short one, for the channels at the top.
            val first = lineup.first { it.sourceId == source.id && it.channels.isNotEmpty() }.channels
            val filled = store.fillShortEpg(source, first, epg)
            if (filled != null && filled.byChannel.isNotEmpty()) rawGuide.value = RawGuide(filled, configured = true)
        }
    }

    /** Reads the guide again when the countries picked call for other ones than it holds. */
    private suspend fun followCountries(): Unit = store.countryPrefs.collectLatest {
        val source = opened?.let { id -> store.sources.value.firstOrNull { it.id == id } } ?: return@collectLatest
        val playlist = store.cached(source.id) ?: return@collectLatest
        val wanted = store.listedGuides(source, playlist, region) ?: return@collectLatest
        if (job?.isActive == true || wanted == guidesFor[source.id]) return@collectLatest
        delay(1_500)
        loadGuide(source, playlist, force = false)
    }

    /** Takes [tvgId]'s programmes for this channel. A guide read in part may not hold them yet, so it's read again. */
    fun match(channel: IptvChannel, tvgId: String?) {
        store.setEpgOverride(channel.id, tvgId)
        if (tvgId == null || rawGuide.value.epg?.byChannel?.containsKey(tvgId) != false) return
        val source = opened?.let { id -> store.sources.value.firstOrNull { it.id == id } } ?: return
        val playlist = store.cached(source.id) ?: return
        scope.launch(Dispatchers.IO) { loadGuide(source, playlist, force = true) }
    }

    /** The active playlist again, after its details changed or a guide was added or removed. */
    fun reopen() {
        val source = store.activeId.value?.let { id -> store.sources.value.firstOrNull { it.id == id } }
        if (source != null) open(source, force = true) else close()
    }

    fun close() {
        job?.cancel()
        opened = null
        raw.value = Raw("", emptyList())
        rawGuide.value = RawGuide()
        _status.value = LiveStatus()
    }

    fun trimMemory() { if (::store.isInitialized) store.trimMemory(opened) }

    /** The favourites and recents as channels: from the open playlist where they're in it, else as they were saved. */
    fun favoriteChannels(lineup: LiveLineup, favorites: Map<String, StoredFavorite>): List<IptvChannel> =
        favorites.values.filter { it.sourceId == lineup.sourceId || it.id in lineup.byId }.mapNotNull { f ->
            lineup.byId[f.id] ?: f.url.takeIf { it.isNotEmpty() }?.let { IptvChannel(f.id, f.tvgId, f.name, f.logo, f.group, it) }
        }
}
