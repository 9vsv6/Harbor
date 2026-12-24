@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.Meta
import app.harbor.android.data.Playback
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Ready
import app.harbor.android.data.Repository
import app.harbor.android.data.Stream
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

/*
 * The sources page, as Harbor's play picker (src/views/play-picker): Back and Refresh,
 * the year and genres over the title in Harbor's display serif, a banner for addons that
 * couldn't be reached, Both / Direct-debrid / P2P, an addon picker, facet filters, and a
 * card per source with its full text, quality badges, copy link and a round Play button.
 */

internal enum class SourceMode(val label: String) { Both("Both"), Direct("Direct/debrid"), P2P("P2P") }

/** Harbor PC's stream facets (play-picker/stream-facets.ts): one value per source each, in this order. */
private enum class Facet(val label: String, val values: List<String>) {
    Resolution("Resolution", listOf("4K", "1080p", "720p", "SD")),
    Source("Source", listOf("Remux", "BluRay", "WEB-DL", "WEBRip", "HDTV", "CAM")),
    Codec("Codec", listOf("HEVC", "AV1", "AVC")),
    Hdr("HDR", listOf("HDR", "SDR")),
    Audio("Audio", listOf("Atmos", "TrueHD", "DTS-HD", "DTS", "DD+")),
    Availability("Availability", listOf("Cached", "Debrid", "P2P")),
}

private fun facetValues(stream: Stream): Map<Facet, String?> {
    val t = Ranking.traits(stream)
    val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename).joinToString(" ")
    fun has(pattern: String) = Ranking.pattern(pattern).containsMatchIn(text)
    return mapOf(
        Facet.Resolution to when {
            t.resolution >= 2160 -> "4K"
            t.resolution >= 1080 -> "1080p"
            t.resolution >= 720 -> "720p"
            t.resolution > 0 -> "SD"
            else -> null
        },
        Facet.Source to when {
            t.remux -> "Remux"
            t.bluray -> "BluRay"
            has("""\bweb[- .]?rip\b""") -> "WEBRip"
            t.web -> "WEB-DL"
            has("""\bhdtv\b""") -> "HDTV"
            t.cam -> "CAM"
            else -> null
        },
        Facet.Codec to when {
            t.hevc -> "HEVC"
            t.av1 -> "AV1"
            has("""\b(x264|h\.?264|avc)\b""") -> "AVC"
            else -> null
        },
        Facet.Hdr to if (t.hdr || t.dolbyVision) "HDR" else "SDR",
        Facet.Audio to when {
            has("""\batmos\b""") -> "Atmos"
            has("""\btrue-?hd\b""") -> "TrueHD"
            has("""\bdts[- ]?(hd|ma|x)\b""") -> "DTS-HD"
            has("""\bdts\b""") -> "DTS"
            has("""(\bdd\+|\bddp\b|\be-?ac-?3\b)""") -> "DD+"
            else -> null
        },
        // A torrent with no link is P2P; cached debrid sources say so; the rest go through debrid as they are.
        Facet.Availability to when {
            stream.p2p && !t.cached -> "P2P"
            t.cached -> "Cached"
            else -> "Debrid"
        },
    )
}

/** A plugin title's film or episode: its links come from the plugin rather than the addons. */
data class PluginLinks(val key: String, val data: String)

@Composable
fun StreamsScreen(
    repository: Repository,
    type: String,
    metaId: String,
    videoId: String,
    title: String,
    onBack: () -> Unit,
    /** Start the best source without asking (the play queue), whatever the auto-play setting says. */
    forceAutoPlay: Boolean = false,
    /** Harbor PC: a plugin's links fill this same page, each as its server answers. */
    plugin: PluginLinks? = null,
    /** Opens Addons, from the page that says none of them has streams for this. */
    onOpenAddons: (() -> Unit)? = null,
    onPlay: (Ready) -> Unit,
) {
    // The rows' DUB/SUB pill is only for anime (PC's isAnime).
    androidx.compose.runtime.CompositionLocalProvider(LocalAnimeStreams provides app.harbor.android.data.AnimeDetect.isAnimeId(metaId)) {
        StreamsScreenBody(repository, type, metaId, videoId, title, onBack, forceAutoPlay, plugin, onOpenAddons, onPlay)
    }
}

@Composable
private fun StreamsScreenBody(
    repository: Repository,
    type: String,
    metaId: String,
    videoId: String,
    title: String,
    onBack: () -> Unit,
    forceAutoPlay: Boolean,
    plugin: PluginLinks?,
    onOpenAddons: (() -> Unit)?,
    onPlay: (Ready) -> Unit,
) {
    val addons by repository.addons.collectAsState()
    val debrid by repository.debrid.collectAsState()
    val debridKeys by repository.debridKeys.collectAsState()
    val downloadContext = androidx.compose.ui.platform.LocalContext.current
    val autoPlay by repository.autoPlay.collectAsState()
    val settings by repository.settings.collectAsState()
    val remembered = remember(metaId) { repository.preferredSource(metaId) }
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var meta by remember { mutableStateOf<Meta?>(null) }
    // The title's details have answered (or can't): Condensed's header then shows the name it has.
    var metaSettled by remember { mutableStateOf(plugin != null) }
    // Equal batches can contain new instances; keep them aligned with their identity-keyed facets.
    var ranked by remember { mutableStateOf<List<RankedStream>?>(null, androidx.compose.runtime.referentialEqualityPolicy()) }
    var valuesOf by remember {
        mutableStateOf<Map<RankedStream, Map<Facet, String?>>>(emptyMap())
    }
    suspend fun showSources(list: List<RankedStream>) {
        // Prepare facets before publishing, without blocking input on Main.
        val prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            java.util.IdentityHashMap<RankedStream, Map<Facet, String?>>().apply {
                list.forEach { put(it, facetValues(it.stream)) }
            }
        }
        valuesOf = prepared
        ranked = list
    }
    // Sources show as each addon answers; this stays on until the last one has.
    var loading by remember { mutableStateOf(true) }
    var failures by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableStateOf(SourceMode.entries.firstOrNull { it.name == settings.defaultSourceMode } ?: SourceMode.Both) }
    var addonFilter by rememberSaveable { mutableStateOf<String?>(null) }
    // Harbor PC's facets: one value per filter, none = All.
    // Kept when you come back from the player, as the source mode and addon are.
    var facets by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<Map<Facet, String>, ArrayList<String>>(
        save = { m -> ArrayList(m.map { "${it.key.name}=${it.value}" }) },
        restore = { l -> l.mapNotNull { e -> Facet.entries.firstOrNull { it.name == e.substringBefore('=') }?.let { it to e.substringAfter('=') } }.toMap() },
    )) { mutableStateOf<Map<Facet, String>>(emptyMap()) }
    // Auto-play once per visit: coming back from the player shows the list instead.
    var autoPlayed by rememberSaveable(videoId) { mutableStateOf(false) }

    // TV: the source whose link is being fetched, for Big Picture's Connecting screen.
    var connecting by remember { mutableStateOf<RankedStream?>(null) }

    fun play(item: RankedStream) {
        val stream = item.stream
        // You chose one: Instant play mustn't start another over it when the last addon answers.
        autoPlayed = true
        connecting = item
        repository.rememberRelease(metaId, videoId, stream, item.addon.manifest.id)
        job?.cancel()
        error = null
        status = when {
            stream.direct -> null
            !stream.ytId.isNullOrBlank() -> "Loading YouTube video…"
            stream.infoHash != null && debrid == null && stream.library == null -> "Starting local torrent engine…"
            else -> "Getting the link from ${stream.library?.service?.label ?: debrid?.service?.label ?: "debrid"}…"
        }
        job = scope.launch {
            val result = runCatching {
                Playback.redirected(Playback.resolve(stream, debrid, item.addon.manifest.id, repository.debridAccounts(), item.selection, settings, userPicked = true),
                    (ranked.orEmpty().map { it.addon } + item.addon).distinct())
            }
            // Cancelled (Cancel, or another source tapped meanwhile): not an error, and the newer
            // play's Connecting state is left alone.
            if (!isActive) return@launch
            result.onSuccess { onPlay(it) }.onFailure { if (it !is kotlinx.coroutines.CancellationException) error = it.message }
            // The Connecting screen stays up until the player covers it, so the list doesn't flash.
            if (result.isSuccess && !app.harbor.android.perf.Perf.isTv) kotlinx.coroutines.delay(1500)
            status = null
            connecting = null
        }
    }

    LaunchedEffect(type, metaId) {
        if (plugin != null) return@LaunchedEffect
        meta = runCatching { AddonClient.meta(repository.metaAddons(), type, metaId) }.getOrNull()
        metaSettled = true
    }

    LaunchedEffect(addons, type, videoId, debridKeys, refreshKey, settings.streamFilter, settings.streamSort, settings.safetyFilter, settings.streamLanguages, settings.torrentsDisabled, settings.directTorrentStream, settings.requireStreamLanguage, settings.animePreferImdbStreams) {
        if (!autoPlayed && settings.preferOfflineDownloads) {
            val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.harbor.android.data.Downloads.localReady(downloadContext, metaId, type, videoId) }
            if (local != null) {
                autoPlayed = true
                onPlay(local)
                // The sources are looked for once you come back from the player: the page has nothing to show until then.
                kotlinx.coroutines.delay(1500)
                lifecycle.currentStateFlow.first { it.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
            }
        }
        if (refreshKey > 0) ranked = null
        loading = true
        if (plugin != null) {
            val item = app.harbor.android.data.plugins.PluginBrowse.item(plugin.key)
            if (item == null) { error = "This title is no longer available"; loading = false; ranked = emptyList(); return@LaunchedEffect }
            // The plugin stands in the addon's place: its name and icon on each card and in the addon menu.
            val source = app.harbor.android.data.Addon(
                "plugin:${item.pluginId}",
                app.harbor.android.data.Manifest(id = "plugin:${item.apiName}", name = item.apiName, logo = app.harbor.android.data.plugins.PluginBrowse.iconOf(item)),
            )
            fun rank(streams: List<app.harbor.android.data.Stream>) = streams.map { RankedStream(source, it) }
            val partial = kotlinx.coroutines.channels.Channel<List<app.harbor.android.data.Stream>>(kotlinx.coroutines.channels.Channel.CONFLATED)
            // Auto-play starts the first link that arrives: a provider's slowest server can take 40 s.
            fun autoStart(list: List<RankedStream>) {
                if ((autoPlay || forceAutoPlay) && !autoPlayed) list.firstOrNull { it.stream.playable(false) }?.let { autoPlayed = true; play(it) }
            }
            val shower = launch { for (links in partial) rank(links).also { showSources(it); autoStart(it) } }
            val links = app.harbor.android.data.plugins.PluginBrowse.links(downloadContext, item, plugin.data) { partial.trySend(it) }
            partial.close(); shower.join()
            showSources(rank(links))
            loading = false
            autoStart(ranked.orEmpty())
            return@LaunchedEffect
        }
        val list = Playback.ranked(addons, type, videoId, debrid, settings, prefer = remembered, preferred = repository.preferredRelease(metaId, videoId), onFailures = { failures = it }, onPartial = { showSources(it) }, accounts = repository.debridAccounts())
        showSources(list)
        loading = false
        val localTorrent = app.harbor.android.data.TorrentEngine.localAllowed(settings)
        // Nothing that can play here: the empty list says so, without a "wouldn't open" error on top.
        if ((autoPlay || forceAutoPlay) && !autoPlayed && list.any { it.stream.playable(debrid != null, localTorrent) }) {
            autoPlayed = true
            status = "Playing the best source…"
            job = scope.launch {
                val best = try {
                    Playback.best(list, debrid, accounts = repository.debridAccounts(), preferred = repository.preferredRelease(metaId, videoId), videoId = videoId, settings = settings)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { error = e.message; status = null; return@launch }
                if (best != null) {
                    onPlay(best)
                    // As above: the player covers the Connecting screen before it goes.
                    kotlinx.coroutines.delay(1500)
                } else error = "None of the top sources would open. Pick one below."
                status = null
            }
        }
    }

    val all = ranked
    fun matches(item: RankedStream, except: Facet? = null) =
        facets.all { (facet, value) -> facet == except || valuesOf[item]?.get(facet) == value }
    // The source mode and addon narrow first; the facets then work within them.
    val narrowed = remember(all, valuesOf, mode, addonFilter, debrid) {
        all.orEmpty().filter { item ->
            val torrent = item.stream.p2p
            val modeOk = when (mode) {
                SourceMode.Both -> true
                SourceMode.Direct -> item.stream.library != null || item.stream.direct || !item.stream.ytId.isNullOrBlank() || (torrent && debrid != null)
                SourceMode.P2P -> torrent
            }
            val addonOk = addonFilter == null || item.addon.manifest.id == addonFilter
            modeOk && addonOk
        }
    }
    val shown = remember(narrowed, valuesOf, facets) { narrowed.filter { matches(it) } }
    // The addon menu counts what the Both / Direct / P2P choice leaves ("All 2" over an empty P2P list read as a fault).
    val inMode = remember(all, mode, debrid) {
        all.orEmpty().filter { item ->
            when (mode) {
                SourceMode.Both -> true
                SourceMode.Direct -> item.stream.library != null || item.stream.direct || !item.stream.ytId.isNullOrBlank() || (item.stream.p2p && debrid != null)
                SourceMode.P2P -> item.stream.p2p
            }
        }
    }
    // Harbor PC's facet menus: each counts what the other filters leave, and offers only values present.
    val facetRows = remember(narrowed, valuesOf, facets) {
        Facet.entries.map { facet ->
            val base = narrowed.filter { matches(it, except = facet) }
            val counts = base.mapNotNull { valuesOf[it]?.get(facet) }.groupingBy { it }.eachCount()
            FacetRow(facet, facet.values.filter { it in counts }.map { it to counts.getValue(it) }, base.size, facets[facet])
        }
    }
    // A choice nothing matches any more (another filter changed) goes back to All.
    LaunchedEffect(facetRows) {
        // Not while the list is (re)loading: an empty list would clear every choice on the way back from the player.
        if (all == null || loading) return@LaunchedEffect
        val stale = facetRows.filter { r -> r.value != null && r.options.none { it.first == r.value } }.map { it.facet }
        if (stale.isNotEmpty()) facets = facets - stale.toSet()
    }

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }

    // Condensed: the quality picked in its switch, the list's own order, and its two sheets.
    var tier by rememberSaveable(videoId) { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf<String?>(null) }
    var details by remember { mutableStateOf<RankedStream?>(null) }
    var filtersOpen by remember { mutableStateOf(false) }
    fun lastPlayed(item: RankedStream) = remembered != null && item.addon.manifest.id == remembered.first &&
        (remembered.second == null || Playback.streamKey(item.stream) == remembered.second) && item === shown.first()
    val condensed = settings.pickerLayout == "condensed"
    val tv = app.harbor.android.perf.Perf.isTv
    // Reads every source, so only for the page that shows it (the TV's does it in the background).
    val picks = remember(shown, condensed, settings.torrentsDisabled, settings.directTorrentStream, debrid) { if (!condensed || tv) null else condensedPicks(shown, shown.firstOrNull()?.takeIf { lastPlayed(it) }) { playableHere(it, settings, debrid != null) } }
    val sorted = remember(shown, sort) { sort?.takeIf { !tv }?.let { Ranking.sourceOrder(shown, it) } ?: shown }
    val activeFilters = facets.size + (if (addonFilter != null) 1 else 0) + (if (mode != SourceMode.Both) 1 else 0)
    val clearFilters = { facets = emptyMap(); addonFilter = null; mode = SourceMode.Both }

    val refresh = { app.harbor.android.data.AddonClient.forgetStreams(); refreshKey++; failures = emptyList() }
    val download: (RankedStream, () -> Unit) -> Unit = { item, onFinished ->
        val ctx = downloadContext
        scope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.harbor.android.data.Downloads.enqueue(ctx, item.stream.url!!, metaId, type, videoId, title, null,
                        item.stream.behaviorHints?.proxyHeaders?.request.orEmpty(), item.addon.manifest.id, Playback.streamKey(item.stream))
                }
                app.harbor.android.i18n.I18n.toast(ctx, app.harbor.android.i18n.I18n.tr("It's in Downloads."), android.widget.Toast.LENGTH_SHORT).show()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                app.harbor.android.i18n.I18n.toast(ctx, app.harbor.android.i18n.I18n.tr("Couldn't start download. Check storage and try again."), android.widget.Toast.LENGTH_SHORT).show()
            } finally {
                onFinished()
            }
        }
    }
    fun filterGroups() = buildList {
        add(FilterGroup("Source mode", SourceMode.entries.map { Triple(it.name, it.label, null) }, mode.name) { v -> mode = SourceMode.entries.firstOrNull { it.name == v } ?: SourceMode.Both })
        val byAddon = inMode.groupBy { it.addon.manifest.id }
        if (byAddon.size > 1 || addonFilter != null) add(FilterGroup("Addon", byAddon.map { (id, list) -> Triple(id, list.first().addon.manifest.name, list.size) } +
            // The chosen addon stays there to be unpicked when the source mode leaves it nothing.
            listOfNotNull(all?.firstOrNull { it.addon.manifest.id == addonFilter && addonFilter !in byAddon }?.addon?.manifest?.let { Triple(it.id, it.name, 0) }), addonFilter) { addonFilter = it })
        facetRows.filter { it.options.size >= 2 || it.value != null }.forEach { row ->
            add(FilterGroup(row.facet.label, row.options.map { (v, n) -> Triple(v, v, n) }, row.value) { v -> facets = if (v == null) facets - row.facet else facets + (row.facet to v) })
        }
    }

    // TV: Condensed laid out for a remote, when it's the layout picked in Settings.
    if (tv && condensed) {
        app.harbor.android.ui.tv.TvCondensedPage(
            repository, settings, meta, metaSettled, meta?.name?.takeIf { it.isNotBlank() } ?: title.substringBefore(" · "), title.substringAfter(" · ", "").takeIf { it.isNotBlank() },
            all, shown, loading, rememberOffline(), debrid != null, shown.firstOrNull()?.takeIf { lastPlayed(it) },
            tier, { tier = it }, sort, { sort = it }, filterGroups(), activeFilters, clearFilters, status, error, connecting,
            onCancel = { job?.cancel(); status = null; connecting = null }, onRefresh = refresh, onDownload = download, onBrowse = { autoPlayed = true }, onPlay = { play(it) },
        )
        return
    }
    // TV: Harbor PC's Big Picture Sources page, from the same list and filters.
    if (tv) {
        TvSourcesPage(
            title, meta, all, narrowed, shown, loading, facetRows, facets, { facets = it }, addonFilter, { addonFilter = it }, mode, { mode = it },
            remembered, debrid, status, error, connecting,
            onCancel = { job?.cancel(); status = null; connecting = null },
            onRefresh = refresh,
            onBack = onBack,
            onPlay = { play(it) },
        )
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        val wide = maxWidth >= 600.dp && tabletLayout()
        val side = if (wide) 40.dp else 18.dp
        // Nothing came back: no kinds, addons or filters to choose between.
        val nothing = all != null && all.isEmpty() && !loading
        val beside = maxWidth >= 700.dp && maxWidth > maxHeight
        val heroHeight = if (beside) (maxHeight * 0.52f).coerceIn(200.dp, 420.dp) else minOf(maxWidth * (if (wide) 0.6f else 0.82f), maxHeight * 0.46f)
        // The shared notices sit closer together in the usual layout's own spacing.
        val gap = if (condensed) Modifier.padding(top = 14.dp) else Modifier
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(if (condensed) Modifier else Modifier.statusBarsPadding()),
            contentPadding = PaddingValues(start = side, end = side, top = if (condensed) 0.dp else 12.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(if (condensed) 0.dp else 14.dp),
        ) {
            if (condensed) item(key = "hero") {
                CondensedHero(
                    repository, meta, metaSettled, meta?.name?.takeIf { it.isNotBlank() } ?: title.substringBefore(" · "), title.substringAfter(" · ", "").takeIf { it.isNotBlank() },
                    heroHeight, side, wide, loading, if (nothing) null else activeFilters, settings.pickerRefreshNextToBack,
                    onBack, onFilters = { filtersOpen = true }, onRefresh = refresh,
                )
            }
            if (!condensed) item(key = "head") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HeaderPill(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", spin = false, onClick = onBack)
                    // Harbor's "Move Refresh next to Back"; off keeps it at the far end.
                    if (!settings.pickerRefreshNextToBack) Spacer(Modifier.weight(1f))
                    HeaderPill(Icons.Rounded.Refresh, "Refresh", spin = loading, onClick = refresh)
                }
            }
            if (!condensed) item(key = "title") {
                val current = meta
                Column(Modifier.padding(top = 10.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val eyebrow = listOfNotNull(current?.year) + current?.genres.orEmpty().take(2)
                    if (eyebrow.isNotEmpty()) {
                        Text(eyebrow.joinToString("  ·  ").uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.5.sp)
                    }
                    val name = current?.name?.takeIf { it.isNotBlank() } ?: title.substringBefore(" · ")
                    val size = fitTitleSize(name, if (wide) 60f else 42f)
                    Text(
                        name,
                        color = HarborColors.Ink,
                        fontSize = size.sp,
                        lineHeight = (size * 1.05f).sp,
                        fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.5).sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    title.substringAfter(" · ", "").takeIf { it.isNotBlank() }?.let {
                        Text(it, color = HarborColors.InkMuted, fontSize = 15.sp)
                    }
                }
            }
            if (failures.isNotEmpty()) {
                item(key = "outage") {
                    Row(
                        gap.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0x332A2000))
                            .border(1.dp, Color(0x80C9A227), RoundedCornerShape(26.dp)).padding(start = 22.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                if (failures.size == 1) "A source couldn't be reached" else "${failures.size} sources couldn't be reached",
                                color = Color(0xFFF3E7C5),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            failures.take(3).forEach { (name, reason) ->
                                Text("$name — ${reason.take(60).lowercase().ifBlank { "couldn't be reached" }}", color = Color(0xFFE2D3A6), fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Elevated).clickable(onClick = refresh)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        ) { Text("Recheck", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            status?.let { message ->
                item(key = "status") {
                    Row(
                        gap.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HarborColors.Accent)
                        Text(message, fontSize = 14.sp, color = HarborColors.Ink, modifier = Modifier.weight(1f))
                        Text("Cancel", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { job?.cancel(); status = null }.padding(8.dp))
                    }
                }
            }
            error?.let { message ->
                item(key = "error") { Text(message, fontSize = 14.sp, color = Color(0xFFE57373), modifier = gap) }
            }
            if (!nothing && !condensed) item(key = "mode") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    Row(Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)).padding(4.dp)) {
                        SourceMode.entries.forEach { entry ->
                            val on = entry == mode
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(if (on) HarborColors.Accent else Color.Transparent)
                                    .clickable { mode = entry }.padding(horizontal = 14.dp, vertical = 8.dp),
                            ) { Text(entry.label, color = if (on) Color(0xFF1A1206) else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }
            if (!condensed && !nothing) item(key = "addon") { AddonPicker(inMode, addonFilter) { addonFilter = it } }
            if (!condensed) item(key = "facets") {
                // facet-menu-row.tsx: a filter shows when it has two values to choose between, or one is chosen.
                val visible = facetRows.filter { it.options.size >= 2 || it.value != null }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visible.forEach { row ->
                        androidx.compose.runtime.key(row.facet.name) {
                            FacetChip(row) { v -> facets = if (v == null) facets - row.facet else facets + (row.facet to v) }
                        }
                    }
                    if (facets.isNotEmpty()) {
                        Text(
                            "Reset", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { facets = emptyMap() }.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            when {
                all == null || (loading && shown.isEmpty()) -> item(key = "loading") { Loading() }
                shown.isEmpty() -> item(key = "empty") {
                    val offline = rememberOffline()
                    val noAddon = all.isEmpty() && !offline && plugin == null && addons.none { it.manifest.supports("stream", type, videoId) }
                    EmptyState(
                        if (offline && all.isEmpty()) OFFLINE_TITLE else "No sources found",
                        when {
                            all.isNotEmpty() && inMode.isEmpty() && mode == SourceMode.P2P -> "None of the sources here are P2P. Choose Both to see them."
                            all.isNotEmpty() && inMode.isEmpty() -> "None of the sources here are direct or debrid. Choose Both to see them."
                            all.isNotEmpty() -> "No source matches these filters."
                            offline -> OFFLINE_TEXT
                            addons.none { it.manifest.supports("stream", type, videoId) } -> "None of your addons offers streams for this. Add a stream addon to watch it."
                            else -> "Your stream addons found nothing for this title."
                        },
                        action = if (noAddon && onOpenAddons != null) ({ HButton(onClick = onOpenAddons) { Text("Open Addons") } })
                            else if (condensed && all.isNotEmpty() && activeFilters > 0) ({ HButton(onClick = clearFilters) { Text("Clear filters") } }) else null,
                    )
                }
                condensed -> {
                    picks?.let { p ->
                        item(key = "pick") {
                            CondensedPick(p, tier, settings, debrid != null, wide, beside, shown.first().takeIf { lastPlayed(it) }, { tier = it }, { details = it }, download) { play(it) }
                        }
                    }
                    item(key = "sort") { CondensedListHead(shown.size, sort) { sort = it } }
                    items(sorted, key = { Playback.rowKey(it) }) { item ->
                        CondensedRow(item, settings, debrid != null, lastPlayed(item), { details = item }, download) { play(item) }
                    }
                }
                else -> items(shown, key = { Playback.rowKey(it) }) { item ->
                    SourceCard(repository, item, wide, lastPlayed(item), settings, playableHere(item.stream, settings, debrid != null), onDownload = { done -> download(item, done) }) { play(item) }
                }
            }
        }
        // The list runs under the clock once most of the art has scrolled away: its text would meet it.
        val artPx = with(androidx.compose.ui.platform.LocalDensity.current) { heroHeight.toPx() } * 0.55f
        val pastArt by remember(artPx) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > artPx } }
        if (condensed && pastArt) Box(
            Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to HarborColors.Canvas, 0.65f to HarborColors.Canvas, 1f to Color.Transparent)).statusBarsPadding().height(18.dp),
        )
        details?.let { item -> SourceDetailsSheet(item, settings, debrid != null, { details = null }, download) { play(item) } }
        if (filtersOpen) SourceFiltersSheet(
            filterGroups(),
            shown.size, activeFilters > 0, clearFilters, onClose = { filtersOpen = false },
        )
        if (scrolled) {
            // Bottom centre: on the right it sat over the cards' Play buttons (a phone held sideways).
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = LocalRadioRoom.current).navigationBarsPadding().padding(bottom = 22.dp)
                    .clip(RoundedCornerShape(50)).background(HarborColors.Accent)
                    .clickable { scope.launch { listState.animateScrollToItem(0) } }.padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.ArrowUpward, null, tint = Color(0xFF1A1206), modifier = Modifier.size(18.dp))
                Text("Top", color = Color(0xFF1A1206), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        // PC's Connecting screen while a link is fetched, or while auto-play finds the best source.
        val autoPlaying = (autoPlay || forceAutoPlay) && !autoPlayed && loading && error == null
        if (status != null || autoPlaying) {
            val episode = remember(meta, videoId) { meta?.videos?.firstOrNull { it.id == videoId } }
            HarborConnecting(meta, episode, onCancel = {
                job?.cancel(); status = null; connecting = null
                if (autoPlaying) { autoPlayed = true }
            })
        }
    }
}

/** Harbor's header pills: a 48 dp ringed circle and a label. */
@Composable
private fun HeaderPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, spin: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.7f)).border(1.dp, HarborColors.EdgeSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (spin) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HarborColors.InkMuted)
            else Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(24.dp))
        }
        Text(label, color = HarborColors.InkMuted, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** "All" or one addon, with how many sources each brought. */
@Composable
private fun AddonPicker(all: List<RankedStream>, selected: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val byAddon = all.groupBy { it.addon.manifest.id }
    val name = selected?.let { id -> byAddon[id]?.firstOrNull()?.addon?.manifest?.name } ?: "All"
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(HarborColors.Surface).clickable { open = true }.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.GridView, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
            }
            Text(name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${(selected?.let { byAddon[it] } ?: all).size}", color = HarborColors.InkSubtle, fontSize = 13.sp)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(end = 6.dp))
        }
        // Harbor PC's source drawer: All sources, then each addon with its logo and how many it found.
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(18.dp)) {
            AddonMenuItem(null, "All sources", all.size, selected == null) { onPick(null); open = false }
            byAddon.forEach { (id, items) ->
                val addon = items.first().addon
                AddonMenuItem(addon.manifest.logo, addon.manifest.name, items.size, selected == id) { onPick(id); open = false }
            }
        }
    }
}

@Composable
private fun AddonMenuItem(logo: String?, name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        leadingIcon = {
            Box(Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Surface), contentAlignment = Alignment.Center) {
                if (logo != null) AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size(24.dp).clip(CircleShape))
                else Icon(Icons.Rounded.GridView, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
            }
        },
        text = { Text(name, color = if (selected) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium) },
        trailingIcon = { Text("$count", color = HarborColors.InkSubtle, fontSize = 12.sp, modifier = Modifier.padding(start = 24.dp)) },
        onClick = onClick,
    )
}

/** One filter's menu: its values present now with their counts, how many it covers, and the choice. */
private class FacetRow(val facet: Facet, val options: List<Pair<String, Int>>, val total: Int, val value: String?)

/**
 * facet-menu-row.tsx's FacetMenu: the filter's name, or once one is chosen its value on a white
 * pill; the menu lists All and each value with its badge and count, the choice ticked.
 */
@Composable
private fun FacetChip(row: FacetRow, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = row.value != null
    val badgeSlot = row.options.any { facetBadge(row.facet, it.first) != null }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(if (active) HarborColors.Ink else HarborColors.Elevated.copy(alpha = 0.5f))
                .then(if (active) Modifier else Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)))
                .clickable { open = true }.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(row.value ?: row.facet.label, color = if (active) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Icon(
                if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null,
                tint = if (active) HarborColors.Canvas.copy(alpha = 0.7f) else HarborColors.InkSubtle, modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(14.dp)) {
            FacetMenuItem("All", row.total, selected = !active, badge = null, badgeSlot = badgeSlot) { onPick(null); open = false }
            row.options.forEach { (value, count) ->
                FacetMenuItem(value, count, selected = row.value == value, badge = facetBadge(row.facet, value), badgeSlot = badgeSlot) { onPick(value); open = false }
            }
        }
    }
}

@Composable
private fun FacetMenuItem(label: String, count: Int, selected: Boolean, badge: Int?, badgeSlot: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        // The badge column keeps every label lined up, All's too.
        leadingIcon = if (badgeSlot) ({
            Box(Modifier.width(92.dp).heightIn(min = 24.dp), contentAlignment = Alignment.CenterStart) {
                badge?.let {
                    androidx.compose.foundation.Image(
                        androidx.compose.ui.res.painterResource(it), label,
                        modifier = Modifier.widthIn(max = 92.dp).height(20.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    )
                }
            }
        }) else null,
        text = { Text(label, color = if (selected) HarborColors.Ink else HarborColors.InkMuted, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$count", color = HarborColors.InkSubtle, fontSize = 12.sp)
                Box(Modifier.size(16.dp)) { if (selected) Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp)) }
            }
        },
        onClick = onClick,
    )
}

/** stremio-row.tsx: logo, the addon's own text, badges, copy link and the round Play button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceCard(repository: Repository, item: RankedStream, wide: Boolean, last: Boolean, settings: app.harbor.android.data.AppSettings, playable: Boolean, onDownload: ((onFinished: () -> Unit) -> Unit)? = null, onPlay: () -> Unit) {
    val stream = item.stream
    val clipboard = LocalClipboardManager.current
    // Phones and tablets open each source at a few lines, "Show more" for the rest: whole
    // descriptions made a card a screen tall. Show full descriptions applies on TV and in the player.
    var expanded by remember { mutableStateOf(false) }
    // From the laid-out text: a short description can still wrap past four lines on a narrow phone.
    var overflows by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // Addons such as AIOStreams write one short fact per line (title, source, codec, audio, size,
    // group); on a phone or tablet each took a row. Short lines flow together, so the whole text
    // still shows in a fraction of the height.
    val body = compactDescription(listOfNotNull(stream.title, stream.description).joinToString("\n").trim())
    val actions: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Harbor's download button: saves a direct source for offline play.
            if (onDownload != null && app.harbor.android.data.Downloads.canSave(stream)) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = !saving) {
                        saving = true
                        onDownload { saving = false }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (saving) Icons.Rounded.Check else Icons.Rounded.Download,
                        if (saving) "Downloading" else "Download",
                        tint = if (saving) HarborColors.Accent else HarborColors.InkSubtle,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            stream.url?.takeIf { stream.direct }?.let { url ->
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).clickable { clipboard.setText(AnnotatedString(url)) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.ContentCopy, "Copy link", tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp)) }
            }
            Box(
                Modifier.size(if (wide) 56.dp else 48.dp).clip(CircleShape).background(if (playable) HarborColors.Accent else HarborColors.Raised)
                    .clickable(enabled = playable, onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Color(0xFF121316), modifier = Modifier.size(if (wide) 30.dp else 26.dp)) }
        }
    }
    Column(
        Modifier.fillMaxWidth().alpha(if (playable) 1f else 0.5f).clip(RoundedCornerShape(20.dp))
            .background(HarborColors.Surface.copy(alpha = 0.85f))
            .then(if (last) Modifier.border(1.dp, HarborColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(20.dp)) else Modifier)
            .clickable(enabled = playable, onClick = onPlay).padding(horizontal = if (wide) 16.dp else 12.dp, vertical = if (wide) 14.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 10.dp), verticalAlignment = Alignment.Top) {
            // The addon's logo, or Harbor's bundled mark for its service (TorBox, Real-Debrid…), with the
            // debrid service the source plays through ([TB⚡] TorBox) as a small mark on its corner.
            val logoSize = if (wide) 44.dp else 38.dp
            Box(Modifier.size(logoSize + 6.dp)) {
                AddonIcon(item.addon.manifest.id, item.addon.manifest.name, item.addon.manifest.logo, logoSize, Modifier.size(logoSize), corner = 10.dp)
                val service = debridServiceIn(listOfNotNull(stream.name, stream.title, stream.description).joinToString(" "))
                val mark = service?.let { AddonLogos.bundled("", it) }
                // Not when the logo shown is that service's mark already (TorBox's own library results).
                if (mark != null && mark != AddonLogos.primary(item.addon.manifest.id, item.addon.manifest.name, item.addon.manifest.logo)) {
                    AsyncImage(
                        mark, service, contentScale = ContentScale.Fit,
                        modifier = Modifier.align(Alignment.BottomEnd).size(if (wide) 22.dp else 19.dp).clip(RoundedCornerShape(6.dp))
                            .background(HarborColors.Canvas).border(1.5.dp, HarborColors.Surface, RoundedCornerShape(6.dp)),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (last) {
                    Text("LAST PLAYED", color = HarborColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                }
                Text(isolateLatin((stream.name ?: item.addon.manifest.name).trim().replace('\n', ' ')), color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (repository.accounts.nuvioActive && settings.nuvioAddonMode == "combined") AccountOriginBadge(repository, item.addon.transportUrl)
                if (body.isNotEmpty()) {
                    Text(
                        isolateLatin(body),
                        color = HarborColors.InkMuted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                    )
                    if (overflows || expanded) {
                        Row(Modifier.clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (expanded) "Show less" else "Show more", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (settings.showFilename) stream.behaviorHints?.filename?.let { Text(it, fontSize = 12.sp, color = HarborColors.InkSubtle, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (wide) Badges(stream, settings)
                if (!playable) {
                    Text(
                        if (stream.infoHash != null) "Torrent: enable Local P2P streaming or add a debrid account in Settings" else "Not playable in Harbor yet",
                        color = Color(0xFFE57373),
                        fontSize = 13.sp,
                    )
                }
            }
            if (wide) actions()
        }
        // Phones: the format badges and the buttons share one row instead of a row each.
        if (!wide) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Badges(stream, settings, 18.dp) }
            actions()
        }
    }
}

/** stremio-row.tsx's format chips: Harbor's badge art, as set on the Stream badges page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Badges(stream: Stream, settings: app.harbor.android.data.AppSettings, height: androidx.compose.ui.unit.Dp = 24.dp) {
    val kinds = shownBadges(stream, settings)
    val dubSub = if (settings.showDubBadge) streamDubSub(stream, LocalAnimeStreams.current) else null
    val edition = streamEdition(stream)
    if (kinds.isEmpty() && dubSub == null && edition == null && settings.badgeRules.none { it.enabled } && !(settings.showQualityBadge && Ranking.libraryUnverified(stream))) return
    // stremio-row.tsx's order: the dub/sub pill, the format badges, your rule badges, then the edition.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 2.dp)) {
        dubSub?.let { DubSubPill(it, height, Modifier.align(Alignment.CenterVertically)) }
        kinds.forEach { FormatBadge(it, height, Modifier.align(Alignment.CenterVertically)) }
        LibraryVerificationBadge(stream, height)
        RuleBadges(stream, settings, height)
        EditionChip(stream, height, Modifier.align(Alignment.CenterVertically), kinds)
    }
}

/** filter-builder/badge-maps.ts: the badge picture for a facet value, where Harbor has one. */
private fun facetBadge(facet: Facet, value: String): Int? = when (facet) {
    Facet.Resolution -> mapOf("4K" to app.harbor.android.R.drawable.badge_4k_uhd, "1080p" to app.harbor.android.R.drawable.badge_1080p_fhd, "720p" to app.harbor.android.R.drawable.badge_720p_hd, "SD" to app.harbor.android.R.drawable.badge_sd)[value]
    Facet.Source -> mapOf("Remux" to app.harbor.android.R.drawable.badge_remux, "BluRay" to app.harbor.android.R.drawable.badge_bluray, "WEB-DL" to app.harbor.android.R.drawable.badge_webdl, "WEBRip" to app.harbor.android.R.drawable.badge_webrip, "HDTV" to app.harbor.android.R.drawable.badge_hdtv, "CAM" to app.harbor.android.R.drawable.badge_cam)[value]
    Facet.Codec -> mapOf("HEVC" to app.harbor.android.R.drawable.badge_hevc, "AV1" to app.harbor.android.R.drawable.badge_av1)[value]
    Facet.Hdr -> mapOf("HDR" to app.harbor.android.R.drawable.badge_hdr, "SDR" to app.harbor.android.R.drawable.badge_sdr)[value]
    Facet.Audio -> mapOf("Atmos" to app.harbor.android.R.drawable.badge_atmos, "TrueHD" to app.harbor.android.R.drawable.badge_truehd, "DTS-HD" to app.harbor.android.R.drawable.badge_dtshd, "DTS" to app.harbor.android.R.drawable.badge_dts, "DD+" to app.harbor.android.R.drawable.badge_ddplus)[value]
    Facet.Availability -> null
}

// ---------------- TV: Big Picture's Sources page (bp-streams.tsx, bp-stream-row.tsx, bp-stream-chips.tsx) ----------------

private fun resolutionLabel(value: String) = if (value == "4K") "4K UHD" else value

/** The size a source names in its text ("20.58 GB"), for the connecting screen. */
internal fun streamSize(stream: Stream): String? {
    val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" ")
    return Regex("""(\d+(?:[.,]\d+)?)\s?(GB|MB|TB)\b""", RegexOption.IGNORE_CASE).find(text)?.let { "${it.groupValues[1]} ${it.groupValues[2].uppercase()}" }
}

/**
 * Big Picture's source picker for a television: the title and count, one row of chips (Back, the
 * resolutions, Cached, the addon, the format menus, Direct/debrid only, Refresh) and a wide card per
 * source. OK on a card plays it; while its link is fetched the Connecting screen covers the page.
 */
@Composable
private fun TvSourcesPage(
    title: String,
    meta: Meta?,
    all: List<RankedStream>?,
    narrowed: List<RankedStream>,
    shown: List<RankedStream>,
    loading: Boolean,
    facetRows: List<FacetRow>,
    facets: Map<Facet, String>,
    onFacets: (Map<Facet, String>) -> Unit,
    addonFilter: String?,
    onAddon: (String?) -> Unit,
    mode: SourceMode,
    onMode: (SourceMode) -> Unit,
    remembered: Pair<String, String?>?,
    debrid: app.harbor.android.data.DebridAccount?,
    status: String?,
    error: String?,
    connecting: RankedStream?,
    onCancel: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onPlay: (RankedStream) -> Unit,
) {
    val name = meta?.name?.takeIf { it.isNotBlank() } ?: title.substringBefore(" · ")
    val unit = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    var menu by remember { mutableStateOf<Facet?>(null) }
    var addonMenu by remember { mutableStateOf(false) }
    val firstCard = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.CompositionLocalProvider(app.harbor.android.ui.tv.LocalUnit provides unit) {
        Box(Modifier.fillMaxSize().background(app.harbor.android.ui.tv.Void)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = app.harbor.android.ui.tv.TvInsets.Gutter, end = app.harbor.android.ui.tv.TvInsets.Gutter, top = app.harbor.android.ui.tv.u(24f), bottom = app.harbor.android.ui.tv.u(40f)),
                verticalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(6f)),
            ) {
                item(key = "title") {
                    Column(verticalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(3f))) {
                        Text("Sources", color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(16f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair))
                        val count = if (all == null) "Looking for sources…" else "${shown.size} of ${all.size} sources" + if (loading) " · still looking" else ""
                        Text("$name  ·  $count", color = HarborColors.InkSubtle, fontSize = app.harbor.android.ui.tv.s(9f), fontWeight = FontWeight.Medium)
                    }
                }
                item(key = "chips") {
                    val resolution = facetRows.firstOrNull { it.facet == Facet.Resolution }
                    val availability = facetRows.firstOrNull { it.facet == Facet.Availability }
                    LazyRow(
                        Modifier.padding(top = app.harbor.android.ui.tv.u(14f), bottom = app.harbor.android.ui.tv.u(14f)),
                        horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(7f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item { TvChip("Back", null, false, icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft, onClick = onBack) }
                        item { TvDivider() }
                        item { TvChip("All", narrowed.size, facets[Facet.Resolution] == null) { onFacets(facets - Facet.Resolution) } }
                        resolution?.options?.forEach { (value, count) ->
                            item(key = "res-$value") {
                                TvChip(resolutionLabel(value), count, facets[Facet.Resolution] == value) {
                                    onFacets(if (facets[Facet.Resolution] == value) facets - Facet.Resolution else facets + (Facet.Resolution to value))
                                }
                            }
                        }
                        availability?.options?.firstOrNull { it.first == "Cached" }?.let { (value, count) ->
                            item(key = "cached") {
                                TvChip("Cached", count, facets[Facet.Availability] == value) {
                                    onFacets(if (facets[Facet.Availability] == value) facets - Facet.Availability else facets + (Facet.Availability to value))
                                }
                            }
                        }
                        item { TvDivider() }
                        item {
                            val addonName = all.orEmpty().firstOrNull { it.addon.manifest.id == addonFilter }?.addon?.manifest?.name
                            TvChip(addonName ?: "Every addon", null, addonFilter != null) { addonMenu = true }
                        }
                        listOf(Facet.Source, Facet.Codec, Facet.Hdr, Facet.Audio).forEach { facet ->
                            val row = facetRows.firstOrNull { it.facet == facet } ?: return@forEach
                            if (row.options.size < 2 && row.value == null) return@forEach
                            item(key = "facet-${facet.name}") { TvChip(row.value ?: facet.label, null, row.value != null) { menu = facet } }
                        }
                        item { TvChip("Direct/debrid only", null, mode == SourceMode.Direct) { onMode(if (mode == SourceMode.Direct) SourceMode.Both else SourceMode.Direct) } }
                        item { TvDivider() }
                        item { TvChip("Refresh", null, false, icon = Icons.Rounded.Refresh, onClick = onRefresh) }
                    }
                }
                error?.let { message -> item(key = "error") { Text(message, color = Color(0xFFE57373), fontSize = app.harbor.android.ui.tv.s(9.5f), modifier = Modifier.padding(bottom = app.harbor.android.ui.tv.u(6f))) } }
                when {
                    all == null || (loading && shown.isEmpty()) -> item(key = "loading") { Loading() }
                    shown.isEmpty() -> item(key = "empty") {
                        val offline = rememberOffline()
                        Text(
                            if (all.isNotEmpty()) "No source matches these filters." else if (offline) "$OFFLINE_TITLE. $OFFLINE_TEXT" else "Your stream addons found nothing for this title.",
                            color = HarborColors.InkMuted, fontSize = app.harbor.android.ui.tv.s(11f), modifier = Modifier.padding(top = app.harbor.android.ui.tv.u(20f)),
                        )
                    }
                    else -> items(shown.size, key = { i -> Playback.rowKey(shown[i]) }) { i ->
                        val item = shown[i]
                        val last = remembered != null && item.addon.manifest.id == remembered.first &&
                            (remembered.second == null || Playback.streamKey(item.stream) == remembered.second) && i == 0
                        TvSourceCard(item, last, debrid, if (i == 0) firstCard else null) { onPlay(item) }
                    }
                }
            }
            if (connecting != null || status != null) TvConnecting(meta, connecting?.stream, status, onCancel)
        }
    }
    // The page opens on its first source, as Big Picture's.
    androidx.compose.runtime.LaunchedEffect(shown.isNotEmpty()) { if (shown.isNotEmpty()) runCatching { firstCard.requestFocus() } }
    menu?.let { facet ->
        val row = facetRows.first { it.facet == facet }
        val options = listOf(Triple("All", "${row.total}", row.value == null)) + row.options.map { (v, c) -> Triple(v, "$c", row.value == v) }
        app.harbor.android.ui.tv.TvChoiceDialog(facet.label, options, onClose = { menu = null }) { i ->
            onFacets(if (i == 0) facets - facet else (row.options.getOrNull(i - 1)?.let { facets + (facet to it.first) } ?: facets))
            menu = null
        }
    }
    if (addonMenu) {
        val counts = all.orEmpty().groupBy { it.addon.manifest.id }
        val ids = counts.keys.toList()
        val options = listOf(Triple("Every addon", "${all.orEmpty().size}", addonFilter == null)) +
            ids.map { id -> Triple(counts.getValue(id).first().addon.manifest.name, "${counts.getValue(id).size}", addonFilter == id) }
        app.harbor.android.ui.tv.TvChoiceDialog("Addons", options, onClose = { addonMenu = false }) { i ->
            onAddon(if (i == 0) null else ids.getOrNull(i - 1))
            addonMenu = false
        }
    }
}

@Composable
private fun TvDivider() {
    Box(Modifier.width(1.dp).height(app.harbor.android.ui.tv.u(16f)).background(HarborColors.Ink.copy(alpha = 0.14f)))
}

/** A Big Picture chip: ringed at rest, solid white when it's the choice or holds focus. */
@Composable
private fun TvChip(label: String, count: Int?, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val fill = when {
        focused -> HarborColors.Ink
        on -> HarborColors.Ink.copy(alpha = 0.9f)
        else -> Color.Transparent
    }
    val ink = if (focused || on) HarborColors.Canvas else HarborColors.InkMuted
    Row(
        Modifier.height(app.harbor.android.ui.tv.u(25f)).clip(RoundedCornerShape(50)).background(fill)
            .then(if (!focused && !on) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.14f), RoundedCornerShape(50)) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = app.harbor.android.ui.tv.u(12f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(5f)),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(app.harbor.android.ui.tv.u(11f))) }
        Text(label, color = ink, fontSize = app.harbor.android.ui.tv.s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        count?.let { Text("$it", color = ink.copy(alpha = 0.6f), fontSize = app.harbor.android.ui.tv.s(6.5f), fontWeight = FontWeight.SemiBold) }
    }
}

/** bp-stream-row: the addon's mark, the quality, the addon, the format badges, the name and text; cached and Play at the end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvSourceCard(item: RankedStream, last: Boolean, debrid: app.harbor.android.data.DebridAccount?, focus: androidx.compose.ui.focus.FocusRequester?, onPlay: () -> Unit) {
    val stream = item.stream
    val settings = HarborDisplay.settings
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val playable = stream.playable(debrid != null, app.harbor.android.data.TorrentEngine.localAllowed(settings))
    val values = remember(stream) { facetValues(stream) }
    val shape = RoundedCornerShape(app.harbor.android.ui.tv.u(8f))
    Row(
        Modifier.fillMaxWidth().padding(vertical = app.harbor.android.ui.tv.u(2f)).alpha(if (playable) 1f else 0.5f)
            .then(with(app.harbor.android.ui.tv.u(8f)) { Modifier.tvRing(focused, this) })
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(shape).background(app.harbor.android.ui.tv.Panel)
            .clickable(interactionSource = source, indication = null, enabled = playable, onClick = onPlay)
            .padding(app.harbor.android.ui.tv.u(12f)),
        horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(12f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.align(Alignment.Top).size(app.harbor.android.ui.tv.u(27f)).clip(RoundedCornerShape(app.harbor.android.ui.tv.u(6f))).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            item.addon.manifest.logo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                ?: Text(item.addon.manifest.name.take(1), color = HarborColors.InkMuted, fontSize = app.harbor.android.ui.tv.s(11f), fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(3f))) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(7f)), verticalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(3f))) {
                values[Facet.Resolution]?.let { res ->
                    Text(
                        resolutionLabel(res), color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(8.5f), fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.CenterVertically).clip(RoundedCornerShape(app.harbor.android.ui.tv.u(4f))).background(HarborColors.Elevated)
                            .padding(horizontal = app.harbor.android.ui.tv.u(6f), vertical = app.harbor.android.ui.tv.u(2f)),
                    )
                }
                Text(
                    item.addon.manifest.name.uppercase(), color = HarborColors.InkSubtle, fontSize = app.harbor.android.ui.tv.s(7f), fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically).widthIn(max = app.harbor.android.ui.tv.u(130f)),
                )
                // bp-stream-row.tsx: the dub/sub pill, the format badges, rule badges, then the edition.
                (if (settings.showDubBadge) streamDubSub(stream, LocalAnimeStreams.current) else null)?.let { DubSubPill(it, app.harbor.android.ui.tv.u(13f), Modifier.align(Alignment.CenterVertically)) }
                shownBadges(stream, settings).forEach { FormatBadge(it, app.harbor.android.ui.tv.u(13f), Modifier.align(Alignment.CenterVertically)) }
                LibraryVerificationBadge(stream, app.harbor.android.ui.tv.u(13f))
                RuleBadges(stream, settings, app.harbor.android.ui.tv.u(13f))
                EditionChip(stream, app.harbor.android.ui.tv.u(13f), Modifier.align(Alignment.CenterVertically), shownBadges(stream, settings))
            }
            Text((stream.name ?: stream.behaviorHints?.filename ?: item.addon.manifest.name).trim(), color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(10.5f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val body = listOfNotNull(stream.title, stream.description).joinToString("\n").trim()
            if (body.isNotEmpty()) Text(body, color = HarborColors.InkMuted, fontSize = app.harbor.android.ui.tv.s(8f), lineHeight = app.harbor.android.ui.tv.s(11.5f), maxLines = if (settings.pickerFullDescription) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
            if (!playable) Text(
                if (stream.infoHash != null) "Torrent: enable Local P2P streaming or add a debrid account in Settings" else "Not playable in Harbor yet",
                color = Color(0xFFE57373), fontSize = app.harbor.android.ui.tv.s(8.5f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(8f))) {
            if (last) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).border(1.dp, HarborColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(50))
                        .padding(horizontal = app.harbor.android.ui.tv.u(7f), vertical = app.harbor.android.ui.tv.u(3f)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(4f)),
                ) {
                    Icon(Icons.Rounded.History, null, tint = HarborColors.InkMuted, modifier = Modifier.size(app.harbor.android.ui.tv.u(9f)))
                    Text("Played last", color = HarborColors.InkMuted, fontSize = app.harbor.android.ui.tv.s(7.5f), fontWeight = FontWeight.SemiBold)
                }
            }
            val availability = values[Facet.Availability]
            if (availability == "Cached") {
                // Harbor PC's bp-stream-row: "In TorBox" for your own library, "Cached on TorBox" else. The
                // service is your debrid account's, or the one the addon names ([TB⚡], [RD+]…).
                val text = "${stream.name.orEmpty()} ${stream.title.orEmpty()} ${stream.description.orEmpty()}"
                val service = stream.library?.service?.label ?: debrid?.service?.label ?: debridServiceIn(text)
                val label = when {
                    service == null -> "Cached"
                    app.harbor.android.data.Ranking.inLibrary(stream) -> app.harbor.android.i18n.I18n.with("In {name}", service.toString())
                    else -> "Cached on $service"
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(4f))) {
                    Icon(Icons.Rounded.Check, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(app.harbor.android.ui.tv.u(10f)))
                    Text(label, color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(8f), fontWeight = FontWeight.Bold)
                }
            }
            Box(
                Modifier.size(app.harbor.android.ui.tv.u(26f)).clip(CircleShape).background(if (focused) HarborColors.Ink else HarborColors.Elevated),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = if (focused) HarborColors.Canvas else HarborColors.Ink, modifier = Modifier.size(app.harbor.android.ui.tv.u(14f))) }
        }
    }
}

/** The debrid service an addon's stream names: [TB⚡] TorBox, [RD+] Real-Debrid and the rest (Harbor PC's service tags). */
private val debridTags = listOf(
    "TB" to "TorBox", "RD" to "Real-Debrid", "AD" to "AllDebrid", "PM" to "Premiumize", "DL" to "Debrid-Link",
    "ED" to "EasyDebrid", "OC" to "Offcloud", "PKP" to "PikPak", "DR" to "Debrider",
)
private val debridTagPattern = Regex("""\[(TB|RD|AD|PM|DL|ED|OC|PKP|DR)\b""")

internal fun debridServiceIn(text: String): String? {
    debridTagPattern.find(text)?.let { m -> return debridTags.firstOrNull { it.first == m.groupValues[1] }?.second }
    return debridTags.firstOrNull { (_, name) -> text.contains(name, ignoreCase = true) }?.second
}

/** The focused card's ring: a 2 dp gap in the void and a 2 dp light ring, no lift (a wide card would cover its neighbours). */
private fun Modifier.tvRing(focused: Boolean, radius: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    if (!focused) return@drawBehind
    val gap = 2.dp.toPx()
    val r = radius.toPx()
    drawRoundRect(app.harbor.android.ui.tv.FocusStroke, androidx.compose.ui.geometry.Offset(-2 * gap, -2 * gap), androidx.compose.ui.geometry.Size(size.width + 4 * gap, size.height + 4 * gap), androidx.compose.ui.geometry.CornerRadius(r + 2 * gap))
    drawRoundRect(app.harbor.android.ui.tv.Void, androidx.compose.ui.geometry.Offset(-gap, -gap), androidx.compose.ui.geometry.Size(size.width + 2 * gap, size.height + 2 * gap), androidx.compose.ui.geometry.CornerRadius(r + gap))
}

/**
 * Big Picture's Connecting screen (player/bp-connecting.tsx): the title's backdrop, blurred and
 * dark, its logo, the source's quality and size, a running bar, CONNECTING and Cancel.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun TvConnecting(
    meta: Meta?,
    stream: Stream?,
    status: String?,
    onCancel: () -> Unit,
    extra: String? = null,
    failure: TvConnectFailure? = null,
    interactive: Boolean = true,
) {
    val cancel = remember { androidx.compose.ui.focus.FocusRequester() }
    // Focus stays on this page: the sources underneath mustn't be reachable while one connects.
    // Not while a panel is open over it (the player's source list after a failure): the lock kept
    // focus here, so the panel's rows and its Close button couldn't be reached and OK did nothing.
    // The page itself never takes focus, and Back is its own: Compose's Back moved focus from Cancel to
    // the page and kept it there, so neither Back nor OK did anything while a slow source connected.
    var backDown by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(app.harbor.android.ui.tv.Void)
        .onPreviewKeyEvent { e ->
            if (!interactive || e.key != Key.Back && e.key != Key.Escape) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) backDown = true
            else if (backDown) { backDown = false; onCancel() }
            true
        }
        .focusProperties {
            exit = { if (interactive) androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default }
        }.focusGroup()
        .pointerInput(Unit) { detectTapGestures { } }) {
        (meta?.background ?: meta?.poster)?.let { art ->
            AsyncImage(
                art, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(24.dp) else Modifier).alpha(0.35f),
            )
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.3f to Color.Transparent, 1f to app.harbor.android.ui.tv.Void)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = app.harbor.android.ui.tv.TvInsets.Gutter, bottom = app.harbor.android.ui.tv.u(30f)).widthIn(max = app.harbor.android.ui.tv.u(520f)),
            verticalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(8f)),
        ) {
            var badLogo by remember(meta?.id) { mutableStateOf(false) }
            val logo = meta?.logoUrl
            if (logo != null && !badLogo) {
                val tone = rememberToneLogo(logo)
                AsyncImage(tone.request, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { badLogo = true }, modifier = Modifier.heightIn(max = app.harbor.android.ui.tv.u(78f)).widthIn(max = app.harbor.android.ui.tv.u(330f)))
            }
            else meta?.name?.let { Text(it, color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(26f), fontWeight = FontWeight.SemiBold, maxLines = 2) }
            val facts = listOfNotNull(stream?.let { facetValues(it)[Facet.Resolution] }, stream?.let { streamSize(it) }).ifEmpty { listOfNotNull(extra) }
            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  ").uppercase(), color = HarborColors.InkSubtle, fontSize = app.harbor.android.ui.tv.s(8.5f), fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            if (failure != null) {
                Text("This source didn't play", color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(15f), fontWeight = FontWeight.SemiBold)
                Text(failure.message, color = HarborColors.InkMuted, fontSize = app.harbor.android.ui.tv.s(9.5f), maxLines = 3)
            } else {
                // A bar that runs while the link is fetched: there is no real percentage to show.
                val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "connecting")
                val x by transition.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400)), label = "bar")
                BoxWithConstraints(Modifier.padding(top = app.harbor.android.ui.tv.u(6f)).fillMaxWidth().height(app.harbor.android.ui.tv.u(2.5f)).clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.12f))) {
                    Box(Modifier.offset(x = (maxWidth * 0.8f) * x).fillMaxWidth(0.2f).fillMaxHeight().clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.85f)))
                }
                Text((status?.takeIf { it.isNotBlank() } ?: "Connecting").let { if (it.startsWith("Getting the link")) "Connecting" else it.removeSuffix("…") }.uppercase(), color = HarborColors.Ink, fontSize = app.harbor.android.ui.tv.s(8.5f), fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
            // Left out while a menu is open over this page, so focus stays in the menu.
            if (interactive) Row(Modifier.padding(top = app.harbor.android.ui.tv.u(10f)), horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(8f))) {
                if (failure != null) {
                    TvConnectButton("Other sources", Icons.Rounded.SwapHoriz, cancel, failure.onSources)
                    TvConnectButton("Try again", Icons.Rounded.Refresh, null, failure.onRetry)
                    TvConnectButton("Back", Icons.AutoMirrored.Rounded.ArrowBack, null, onCancel)
                } else {
                    TvConnectButton("Cancel", Icons.Rounded.Close, cancel, onCancel)
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(failure != null, interactive) { if (interactive) runCatching { cancel.requestFocus() } }
    androidx.activity.compose.BackHandler(enabled = interactive, onBack = onCancel)
}

/** Why the source on the TV's Connecting page failed, and what can be done about it. */
internal class TvConnectFailure(val message: String, val onRetry: () -> Unit, val onSources: () -> Unit)

@Composable
private fun TvConnectButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, focus: androidx.compose.ui.focus.FocusRequester?, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    Row(
        Modifier.height(app.harbor.android.ui.tv.u(32f)).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(RoundedCornerShape(app.harbor.android.ui.tv.u(6f))).background(if (focused) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.14f))
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = app.harbor.android.ui.tv.u(15f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(app.harbor.android.ui.tv.u(6f)),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(app.harbor.android.ui.tv.u(11f)))
        Text(label, color = ink, fontSize = app.harbor.android.ui.tv.s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * A source's text with short lines flowed together ("🎬 Title  ·  💎 REMUX | HEVC  ·  📦 20 GB"):
 * addons that write one short fact per line otherwise fill a phone screen for each source.
 * Longer lines (a sentence, a file name) keep a line of their own.
 */
internal fun compactDescription(text: String): String {
    // A formatter template the addon couldn't fill (AIOStreams' {stream.filename::exists["…"||""]})
    // is printed raw from there to the end of its line: it repeats the file name, so it goes.
    val lines = text.lines().map { it.replace(Regex("""\{stream\.[\w.]+::.*"""), "").trim() }.filter { it.isNotEmpty() }
    if (lines.size < 3) return lines.joinToString("\n")
    val out = StringBuilder()
    var inRun = false
    for (line in lines) {
        val short = line.length <= 48
        when {
            out.isEmpty() -> out.append(line)
            short && inRun -> out.append("  ·  ").append(line)
            else -> out.append('\n').append(line)
        }
        inRun = short
    }
    return out.toString()
}

private val rtlChar = Regex("[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]")
private val latinToken = Regex("[A-Za-z0-9][A-Za-z0-9.+_-]*[A-Za-z0-9]")

/**
 * Keeps Latin tokens such as "1080p" or "x265" whole beside Arabic or Hebrew text: digits after an
 * Arabic word join its right-to-left run, so "ايجي ديد 1080p" drew as "1080 ايجي ديدp".
 */
internal fun isolateLatin(text: String): String =
    if (!rtlChar.containsMatchIn(text)) text else latinToken.replace(text) { "\u2066${it.value}\u2069" }

