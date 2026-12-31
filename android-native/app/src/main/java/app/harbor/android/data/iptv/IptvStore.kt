package app.harbor.android.data.iptv

import android.content.Context
import app.harbor.android.data.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@Serializable
private data class DiskCacheEnvelope<T>(
    val schemaVersion: Int = 1,
    val sourceSignature: String,
    val savedAt: Long,
    val value: T,
)

/**
 * Everything Live TV keeps on the device, and the loading of playlists and guides. The screens only
 * use this class and [IptvLogic]. Saved in the app's private files/iptv folder.
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class IptvStore(private val context: Context, private val scope: CoroutineScope) {
    private val stateDir: File by lazy { File(context.filesDir, "iptv").apply { mkdirs() } }
    private val cacheDir: File by lazy { File(context.cacheDir, "iptv").apply { mkdirs() } }
    private val ioMutex = Mutex()
    private val inflightLock = Any()

    private val _sources = MutableStateFlow<List<PlaylistSource>>(emptyList())
    /** Every source in the user's order, guide-only ones included. */
    val sources: StateFlow<List<PlaylistSource>> get() = _sources

    private val _ready = MutableStateFlow(false)
    /** True once what's saved has been read. */
    val ready: StateFlow<Boolean> get() = _ready.asStateFlow()

    private val _activeId = MutableStateFlow<String?>(null)
    val activeId: StateFlow<String?> get() = _activeId.asStateFlow()

    private val _favorites = MutableStateFlow<Map<String, StoredFavorite>>(emptyMap())
    val favorites: StateFlow<Map<String, StoredFavorite>> get() = _favorites.asStateFlow()

    private val _pins = MutableStateFlow<List<String>>(emptyList())
    val pins: StateFlow<List<String>> get() = _pins.asStateFlow()

    private val _stats = MutableStateFlow<Map<String, ChannelStat>>(emptyMap())
    val stats: StateFlow<Map<String, ChannelStat>> get() = _stats.asStateFlow()

    private val _groupPrefs = MutableStateFlow<Map<String, GroupPrefs>>(emptyMap())
    /** By source id. */
    val groupPrefs: StateFlow<Map<String, GroupPrefs>> get() = _groupPrefs.asStateFlow()

    private val _countryPrefs = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val countryPrefs: StateFlow<Map<String, List<String>>> get() = _countryPrefs.asStateFlow()

    private val _epgOverrides = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Channel id to the guide id the user matched it with. */
    val epgOverrides: StateFlow<Map<String, String>> get() = _epgOverrides.asStateFlow()

    // Track which state slots were mutated before initial disk load completes so disk never clobbers them.
    private val mutated = ConcurrentHashMap.newKeySet<String>()

    private val playlistMem = ConcurrentHashMap<String, IptvPlaylist>()
    private val epgMem = ConcurrentHashMap<String, EpgIndex>()
    /** The guide addresses each guide in memory came from, so adding or changing one reads again. */
    private val epgMemFrom = ConcurrentHashMap<String, String>()
    private val inflightPlaylists = HashMap<String, Deferred<IptvPlaylist>>()
    private val inflightEpgFrom = HashMap<String, String>()
    private val inflightEpgs = HashMap<String, Deferred<EpgIndex?>>()

    private val sourcesSer = ListSerializer(PlaylistSource.serializer())
    private val activeSer = String.serializer().nullable
    private val favoritesSer = MapSerializer(String.serializer(), StoredFavorite.serializer())
    private val pinsSer = ListSerializer(String.serializer())
    private val statsSer = MapSerializer(String.serializer(), ChannelStat.serializer())
    private val groupPrefsSer = MapSerializer(String.serializer(), GroupPrefs.serializer())
    private val countryPrefsSer = MapSerializer(String.serializer(), ListSerializer(String.serializer()))
    private val epgOverridesSer = MapSerializer(String.serializer(), String.serializer())
    private val playlistCacheSer = DiskCacheEnvelope.serializer(IptvPlaylist.serializer())
    private val epgCacheSer = DiskCacheEnvelope.serializer(EpgIndex.serializer())

    init {
        scope.launch(Dispatchers.IO) {
            loadInitialState()
        }
    }

    private suspend fun loadInitialState() {
        ioMutex.withLock {
            val loadedSources = readJsonOrNull(File(stateDir, FILE_SOURCES), sourcesSer)
            val loadedActive = readJsonOrNull(File(stateDir, FILE_ACTIVE), activeSer)
            val loadedFavs = readJsonOrNull(File(stateDir, FILE_FAVORITES), favoritesSer)
            val loadedPins = readJsonOrNull(File(stateDir, FILE_PINS), pinsSer)
            val loadedStats = readJsonOrNull(File(stateDir, FILE_STATS), statsSer)
            val loadedGroupPrefs = readJsonOrNull(File(stateDir, FILE_GROUP_PREFS), groupPrefsSer)
            val loadedCountryPrefs = readJsonOrNull(File(stateDir, FILE_COUNTRY_PREFS), countryPrefsSer)
            val loadedOverrides = readJsonOrNull(File(stateDir, FILE_EPG_OVERRIDES), epgOverridesSer)

            if (FILE_SOURCES !in mutated && loadedSources != null) _sources.value = loadedSources
            if (FILE_ACTIVE !in mutated) {
                val validActive = loadedActive?.takeIf { id ->
                    _sources.value.any { it.id == id && it.kind != PlaylistKind.Epg }
                } ?: _sources.value.firstOrNull { it.kind != PlaylistKind.Epg }?.id
                _activeId.value = validActive
            }
            if (FILE_FAVORITES !in mutated && loadedFavs != null) _favorites.value = loadedFavs
            if (FILE_PINS !in mutated && loadedPins != null) _pins.value = loadedPins
            if (FILE_STATS !in mutated && loadedStats != null) _stats.value = loadedStats
            if (FILE_GROUP_PREFS !in mutated && loadedGroupPrefs != null) _groupPrefs.value = loadedGroupPrefs
            if (FILE_COUNTRY_PREFS !in mutated && loadedCountryPrefs != null) _countryPrefs.value = loadedCountryPrefs
            if (FILE_EPG_OVERRIDES !in mutated && loadedOverrides != null) _epgOverrides.value = loadedOverrides
            _ready.value = true
        }
    }

    private fun <T> readJsonOrNull(file: File, ser: KSerializer<T>): T? {
        if (!file.exists()) return null
        // Straight from the file: a big guide held as one String as well would double its memory.
        return runCatching { file.inputStream().buffered().use { Net.json.decodeFromStream(ser, it) } }.getOrNull()
    }

    private fun <T> writeAtomic(file: File, ser: KSerializer<T>, value: T) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.outputStream().buffered().use { Net.json.encodeToStream(ser, value, it) }
            if (!tmp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    private fun <T> persistState(fileName: String, ser: KSerializer<T>, value: T) {
        mutated.add(fileName)
        scope.launch(Dispatchers.IO) {
            ioMutex.withLock {
                writeAtomic(File(stateDir, fileName), ser, value)
            }
        }
    }

    private fun safeCacheFile(prefix: String, sourceId: String): File {
        val safe = sourceId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(cacheDir, "${prefix}_$safe.json")
    }

    private fun sourceSignature(source: PlaylistSource): String {
        val kindStr = when (source.kind) {
            PlaylistKind.M3u -> "m3u"
            PlaylistKind.Xtream -> "xtream"
            PlaylistKind.Epg -> "epg"
        }
        val input = listOf(
            kindStr,
            source.url,
            source.epgUrl ?: "",
            source.xtream?.server ?: "",
            source.xtream?.username ?: "",
            source.xtream?.password ?: "",
        ).joinToString("\u0000")
        var hash = 0x811c9dc5.toInt()
        for (ch in input) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return "v1:${hash.toUInt().toString(16).padStart(8, '0')}"
    }

    fun setActive(id: String?) {
        val resolved = id?.takeIf { target ->
            _sources.value.firstOrNull { it.id == target }?.kind != PlaylistKind.Epg
        }
        _activeId.value = resolved
        persistState(FILE_ACTIVE, activeSer, resolved)
    }

    /** Adds the source and makes it active (a guide-only source never becomes active). Returns its id. */
    fun add(form: PlaylistForm): String {
        val id = Xtream.newPlaylistId()
        val built = Xtream.materializePlaylistEntry(id, form)
        val next = _sources.value + built
        _sources.value = next
        persistState(FILE_SOURCES, sourcesSer, next)
        if (form.kind != PlaylistKind.Epg) {
            _activeId.value = id
            persistState(FILE_ACTIVE, activeSer, id)
        }
        return id
    }

    fun edit(id: String, form: PlaylistForm) {
        val next = _sources.value.map { if (it.id == id) Xtream.materializePlaylistEntry(id, form) else it }
        _sources.value = next
        persistState(FILE_SOURCES, sourcesSer, next)
        clearCachesFor(id)
    }

    /** Also forgets its cache, favourites, pins, stats and prefs (source-cleanup.ts). */
    fun remove(id: String) {
        if (id.isEmpty()) return
        val nextSources = _sources.value.filterNot { it.id == id }
        _sources.value = nextSources
        persistState(FILE_SOURCES, sourcesSer, nextSources)

        if (_activeId.value == id) {
            val nextActive = nextSources.firstOrNull { it.kind != PlaylistKind.Epg }?.id
            _activeId.value = nextActive
            persistState(FILE_ACTIVE, activeSer, nextActive)
        }

        clearCachesFor(id)

        val prefix = "$id::"
        val nextFavs = _favorites.value.filterNot { (k, v) -> v.sourceId == id || k.startsWith(prefix) }
        if (nextFavs.size != _favorites.value.size) {
            _favorites.value = nextFavs
            persistState(FILE_FAVORITES, favoritesSer, nextFavs)
        }

        val nextPins = _pins.value.filterNot { it.startsWith(prefix) }
        if (nextPins.size != _pins.value.size) {
            _pins.value = nextPins
            persistState(FILE_PINS, pinsSer, nextPins)
        }

        val nextStats = _stats.value.filterNot { (k, v) -> v.sourceId == id || k.startsWith(prefix) }
        if (nextStats.size != _stats.value.size) {
            _stats.value = nextStats
            persistState(FILE_STATS, statsSer, nextStats)
        }

        if (_groupPrefs.value.containsKey(id)) {
            val nextGroups = _groupPrefs.value - id
            _groupPrefs.value = nextGroups
            persistState(FILE_GROUP_PREFS, groupPrefsSer, nextGroups)
        }

        if (_countryPrefs.value.containsKey(id)) {
            val nextCountries = _countryPrefs.value - id
            _countryPrefs.value = nextCountries
            persistState(FILE_COUNTRY_PREFS, countryPrefsSer, nextCountries)
        }

        val nextOverrides = _epgOverrides.value.filterNot { (k, _) -> k.startsWith(prefix) }
        if (nextOverrides.size != _epgOverrides.value.size) {
            _epgOverrides.value = nextOverrides
            persistState(FILE_EPG_OVERRIDES, epgOverridesSer, nextOverrides)
        }
    }

    private fun clearCachesFor(id: String) {
        playlistMem.remove(id)
        epgMem.remove(id)
        synchronized(inflightLock) {
            inflightPlaylists.remove(id)?.cancel()
            inflightEpgs.remove(id)?.cancel()
            epgMemFrom.remove(id)
        }
        scope.launch(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching { safeCacheFile("playlist", id).delete() }
                runCatching { safeCacheFile("epg", id).delete() }
            }
        }
    }

    fun move(id: String, by: Int) {
        val cur = _sources.value
        val i = cur.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j < 0 || j >= cur.size) return
        val next = cur.toMutableList()
        next.add(j, next.removeAt(i))
        _sources.value = next
        persistState(FILE_SOURCES, sourcesSer, next)
    }

    fun toggleFavorite(sourceId: String, channel: IptvChannel) {
        val cur = _favorites.value
        val next = if (cur.containsKey(channel.id)) {
            cur - channel.id
        } else {
            cur + (
                channel.id to StoredFavorite(
                    id = channel.id,
                    sourceId = sourceId.ifEmpty { channel.id.substringBefore("::", "") },
                    name = channel.name,
                    logo = channel.logo,
                    group = channel.group,
                    url = channel.url,
                    tvgId = channel.tvgId,
                )
            )
        }
        _favorites.value = next
        persistState(FILE_FAVORITES, favoritesSer, next)
    }

    fun togglePin(channelId: String) {
        val cur = _pins.value
        val next = if (channelId in cur) cur.filterNot { it == channelId } else cur + channelId
        _pins.value = next
        persistState(FILE_PINS, pinsSer, next)
    }

    fun toggleGroupPin(sourceId: String, group: String) {
        if (sourceId.isEmpty()) return
        val cur = _groupPrefs.value[sourceId] ?: GroupPrefs()
        val updated = GroupPrefs(
            pinned = if (group in cur.pinned) cur.pinned.filterNot { it == group } else cur.pinned + group,
            hidden = cur.hidden.filterNot { it == group },
        )
        val next = _groupPrefs.value + (sourceId to updated)
        _groupPrefs.value = next
        persistState(FILE_GROUP_PREFS, groupPrefsSer, next)
    }

    fun toggleGroupHidden(sourceId: String, group: String) {
        if (sourceId.isEmpty()) return
        val cur = _groupPrefs.value[sourceId] ?: GroupPrefs()
        val updated = GroupPrefs(
            pinned = cur.pinned.filterNot { it == group },
            hidden = if (group in cur.hidden) cur.hidden.filterNot { it == group } else cur.hidden + group,
        )
        val next = _groupPrefs.value + (sourceId to updated)
        _groupPrefs.value = next
        persistState(FILE_GROUP_PREFS, groupPrefsSer, next)
    }

    fun toggleCountry(sourceId: String, code: String) {
        if (sourceId.isEmpty()) return
        val cur = _countryPrefs.value[sourceId].orEmpty()
        val updated = if (code in cur) cur.filterNot { it == code } else cur + code
        val next = _countryPrefs.value + (sourceId to updated)
        _countryPrefs.value = next
        persistState(FILE_COUNTRY_PREFS, countryPrefsSer, next)
    }

    fun clearCountries(sourceId: String) {
        if (sourceId.isEmpty()) return
        val next = _countryPrefs.value + (sourceId to emptyList())
        _countryPrefs.value = next
        persistState(FILE_COUNTRY_PREFS, countryPrefsSer, next)
    }

    fun setEpgOverride(channelId: String, tvgId: String?) {
        val next = if (!tvgId.isNullOrEmpty()) {
            _epgOverrides.value + (channelId to tvgId)
        } else {
            _epgOverrides.value - channelId
        }
        _epgOverrides.value = next
        persistState(FILE_EPG_OVERRIDES, epgOverridesSer, next)
    }

    /** What was chosen in Live TV, as the Harbor account has it now. The playlists themselves never leave the device. */
    fun replaceChoices(next: app.harbor.android.data.profilesync.LiveTvState) {
        fun <T> put(flow: MutableStateFlow<T>, file: String, ser: KSerializer<T>, value: T) {
            if (flow.value == value) return
            flow.value = value
            persistState(file, ser, value)
        }
        put(_favorites, FILE_FAVORITES, favoritesSer, next.favorites)
        put(_pins, FILE_PINS, pinsSer, next.pins)
        put(_groupPrefs, FILE_GROUP_PREFS, groupPrefsSer, next.groups)
        put(_countryPrefs, FILE_COUNTRY_PREFS, countryPrefsSer, next.countries)
        put(_epgOverrides, FILE_EPG_OVERRIDES, epgOverridesSer, next.guide)
    }

    fun recordPlay(sourceId: String, channel: IptvChannel) {
        if (channel.url.isEmpty()) return
        val prev = _stats.value[channel.id]
        val updated = ChannelStat(
            id = channel.id,
            sourceId = sourceId.ifEmpty { channel.id.substringBefore("::", "") },
            name = channel.name,
            logo = channel.logo,
            group = channel.group,
            url = channel.url,
            count = (prev?.count ?: 0) + 1,
            lastAt = System.currentTimeMillis(),
        )
        var next = _stats.value + (channel.id to updated)
        if (next.size > MAX_STAT_ENTRIES) {
            next = next.values
                .sortedByDescending { it.lastAt }
                .take(MAX_STAT_ENTRIES)
                .associateBy { it.id }
        }
        _stats.value = next
        persistState(FILE_STATS, statsSer, next)
    }

    /** Lets go of every playlist and guide in memory but [keep]'s; they're still on disk. */
    fun trimMemory(keep: String?) {
        playlistMem.keys.retainAll { it == keep }
        epgMem.keys.retainAll { it == keep }
    }

    /** What's in memory, without loading. */
    fun cached(id: String): IptvPlaylist? = playlistMem[id]

    private fun recordM3uEpgDiscovery(sourceId: String, discoveredEpgUrl: String?) {
        val cur = _sources.value
        var changed = false
        val next = cur.map { s ->
            if (s.id != sourceId || s.kind != PlaylistKind.M3u) s
            else {
                val adopt = s.epgUrl.isNullOrBlank() && !discoveredEpgUrl.isNullOrBlank()
                if (!adopt && s.epgHeaderChecked) s
                else {
                    changed = true
                    s.copy(
                        epgUrl = if (adopt) discoveredEpgUrl else s.epgUrl,
                        epgHeaderChecked = true,
                    )
                }
            }
        }
        if (changed) {
            _sources.value = next
            persistState(FILE_SOURCES, sourcesSer, next)
        }
    }

    /**
     * The playlist, from memory, then the disk cache, then the network. What's kept may be old: LiveTv
     * shows it at once and asks again with [force] when it's past [CACHE_TTL_MS]. [onProgress] gets a
     * growing channel list while a big one is parsed. Throws with a message fit to show.
     */
    suspend fun loadPlaylist(
        source: PlaylistSource,
        force: Boolean = false,
        onProgress: (List<IptvChannel>) -> Unit = {},
    ): IptvPlaylist {
        val sig = sourceSignature(source)
        if (!force) {
            val mem = playlistMem[source.id]
            if (mem != null) return mem
            val disk = withContext(Dispatchers.IO) {
                ioMutex.withLock {
                    readJsonOrNull(safeCacheFile("playlist", source.id), playlistCacheSer)
                }
            }
            if (disk != null && disk.schemaVersion == 1 && disk.sourceSignature == sig) {
                playlistMem[source.id] = disk.value
                return disk.value
            }
        }
        return fetchAndCachePlaylist(source, force, onProgress)
    }

    private suspend fun fetchAndCachePlaylist(
        source: PlaylistSource,
        force: Boolean,
        onProgress: (List<IptvChannel>) -> Unit,
    ): IptvPlaylist {
        val deferred = synchronized(inflightLock) {
            if (!force) {
                inflightPlaylists[source.id]?.takeIf { it.isActive }?.let { return@synchronized it }
            } else {
                inflightPlaylists.remove(source.id)?.cancel()
            }
            scope.async(Dispatchers.IO) {
                try {
                    val shape = Xtream.detectProviderShape(source)
                    val playlist = Xtream.loadFromShape(source, shape, onProgress)
                    playlistMem[source.id] = playlist
                    val updatedSource = source.copy(epgUrl = playlist.epgUrl ?: source.epgUrl)
                    val envelope = DiskCacheEnvelope(
                        schemaVersion = 1,
                        sourceSignature = sourceSignature(updatedSource),
                        savedAt = playlist.fetchedAt,
                        value = playlist,
                    )
                    ioMutex.withLock {
                        writeAtomic(safeCacheFile("playlist", source.id), playlistCacheSer, envelope)
                    }
                    if (source.kind == PlaylistKind.M3u) {
                        recordM3uEpgDiscovery(source.id, playlist.epgUrl)
                    }
                    playlist
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    throw IOException(IptvLogic.redact(t.message ?: "Failed to load playlist"), t)
                }
            }.also { inflightPlaylists[source.id] = it }
        }
        return try {
            deferred.await()
        } finally {
            synchronized(inflightLock) {
                if (inflightPlaylists[source.id] === deferred) inflightPlaylists.remove(source.id)
            }
        }
    }

    /** The guides to read for a playlist that lists several, or null for one that doesn't or whose guide the user typed in. */
    internal fun listedGuides(source: PlaylistSource, playlist: IptvPlaylist?, region: String): List<String>? {
        val listed = playlist?.guides.orEmpty()
        if (listed.size < 2 || !source.epgUrl.isNullOrBlank() && source.epgUrl !in listed) return null
        return GuidePicker.pick(listed, playlist!!.channels, _countryPrefs.value[source.id].orEmpty(), region, guideLimit + 4)
    }

    /** The guide for [source], merged with every guide-only source; null when none is configured. */
    suspend fun loadEpg(
        source: PlaylistSource,
        playlist: IptvPlaylist?,
        force: Boolean = false,
        region: String = "",
        onPart: (EpgIndex) -> Unit = {},
    ): EpgIndex? {
        val listed = listedGuides(source, playlist, region)
        val ownUrls = when {
            listed != null -> listed
            !source.epgUrl.isNullOrBlank() -> listOf(source.epgUrl)
            !playlist?.epgUrl.isNullOrBlank() -> listOf(playlist!!.epgUrl!!)
            else -> M3u.deriveEpgUrls(source.url)
        }
        val extraGuideUrls = _sources.value
            .filter { it.kind == PlaylistKind.Epg }
            .mapNotNull { it.epgUrl?.takeIf { u -> u.isNotBlank() } }
        val urls = (extraGuideUrls + ownUrls).filter { it.isNotBlank() }.distinct()
        if (urls.isEmpty()) return null

        val signature = urls.joinToString("|")
        val now = System.currentTimeMillis()
        if (!force) {
            val mem = epgMem[source.id]
            if (mem != null && epgMemFrom[source.id] == signature && now - mem.fetchedAt < EPG_MEM_TTL_MS) {
                return mem
            }
            val disk = withContext(Dispatchers.IO) {
                ioMutex.withLock {
                    readJsonOrNull(safeCacheFile("epg", source.id), epgCacheSer)
                }
            }
            if (disk != null && disk.schemaVersion == 1 && disk.sourceSignature == signature && now - disk.savedAt < CACHE_TTL_MS) {
                epgMem[source.id] = disk.value
                epgMemFrom[source.id] = signature
                return disk.value
            }
        }

        val deferred = synchronized(inflightLock) {
            if (!force) {
                inflightEpgs[source.id]?.takeIf { it.isActive && inflightEpgFrom[source.id] == signature }?.let { return@synchronized it }
            } else {
                inflightEpgs.remove(source.id)?.cancel()
            }
            scope.async(Dispatchers.IO) {
                try {
                    val idx = fetchAndMergeEpg(
                        urls, if (listed != null) guideLimit + extraGuideUrls.size else urls.size,
                        listed?.let { EpgResolver.wanted(playlist!!.channels, _epgOverrides.value.values) }, onPart,
                    )
                    epgMem[source.id] = idx
                    epgMemFrom[source.id] = signature
                    val envelope = DiskCacheEnvelope(
                        schemaVersion = 1,
                        sourceSignature = signature,
                        savedAt = idx.fetchedAt,
                        value = idx,
                    )
                    ioMutex.withLock {
                        writeAtomic(safeCacheFile("epg", source.id), epgCacheSer, envelope)
                    }
                    idx
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    throw IOException(IptvLogic.redact(t.message ?: "Failed to load guide"), t)
                }
            }.also { inflightEpgs[source.id] = it; inflightEpgFrom[source.id] = signature }
        }
        return try {
            deferred.await()
        } finally {
            synchronized(inflightLock) {
                if (inflightEpgs[source.id] === deferred) inflightEpgs.remove(source.id)
            }
        }
    }

    /**
     * Reads [limit] of [urls] into one guide; the rest stand in for any that don't load. [onPart] gets what there
     * is after each, since a TV takes a while over a big one.
     */
    private suspend fun fetchAndMergeEpg(
        urls: List<String>, limit: Int, wanted: ((id: String, name: String?) -> Boolean)?, onPart: (EpgIndex) -> Unit,
    ): EpgIndex = coroutineScope {
        val programs = LinkedHashMap<String, List<EpgProgram>>()
        val meta = LinkedHashMap<String, EpgChannelMeta>()
        var lastErr: Throwable? = null
        var loaded = 0
        val merging = Mutex()
        val left = ArrayDeque(urls)

        suspend fun reader() {
            while (true) {
                val url = merging.withLock { if (loaded >= limit) null else left.removeFirstOrNull() } ?: return
                try {
                    val res = Xmltv.fetchAndParse(url, wanted = wanted)
                    val part = merging.withLock {
                        for ((k, v) in res.channelMeta) meta.putIfAbsent(k, v)
                        if (res.programs.isEmpty()) {
                            lastErr = IOException("EPG endpoint returned no programs")
                            return@withLock null
                        }
                        loaded++
                        // New lists and maps each time: the pages may be reading the last ones.
                        for ((id, list) in res.programs.groupBy { it.channelTvgId }) programs[id] = (programs[id].orEmpty() + list).sortedBy { it.startMs }
                        if (left.isEmpty() || loaded >= limit) null else EpgIndex(LinkedHashMap(programs), LinkedHashMap(meta), System.currentTimeMillis())
                    }
                    part?.let(onPart)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    merging.withLock { lastErr = t }
                }
            }
        }
        List(if (lowMemory) 1 else 3) { async { reader() } }.awaitAll()

        if (loaded == 0 && meta.isEmpty()) {
            val err = lastErr ?: IOException("No EPG URL available for this playlist")
            throw IOException(IptvLogic.redact(err.message ?: err.toString()), err)
        }
        EpgIndex(byChannel = programs, channelMeta = meta, fetchedAt = System.currentTimeMillis())
    }

    /** Xtream's own short guide for these channels (xtream-short-epg.ts), merged into [base]. */
    suspend fun fillShortEpg(source: PlaylistSource, channels: List<IptvChannel>, base: EpgIndex?): EpgIndex? =
        withContext(Dispatchers.IO) {
            Xtream.hydrateShortEpg(source, channels, base)
        }

    companion object {
        internal const val CACHE_TTL_MS: Long = 6L * 60 * 60 * 1000
        /** A low-memory TV reads fewer guides, one at a time (LiveTv.init). */
        @Volatile internal var lowMemory = false
        private val guideLimit get() = if (lowMemory) 3 else 8
        private const val EPG_MEM_TTL_MS: Long = 60L * 60 * 1000
        private const val MAX_STAT_ENTRIES = 600

        private const val FILE_SOURCES = "sources.json"
        private const val FILE_ACTIVE = "active.json"
        private const val FILE_FAVORITES = "favorites.json"
        private const val FILE_PINS = "pins.json"
        private const val FILE_STATS = "stats.json"
        private const val FILE_GROUP_PREFS = "group_prefs.json"
        private const val FILE_COUNTRY_PREFS = "country_prefs.json"
        private const val FILE_EPG_OVERRIDES = "epg_overrides.json"
    }
}
