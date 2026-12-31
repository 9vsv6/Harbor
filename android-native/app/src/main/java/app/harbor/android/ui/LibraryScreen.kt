@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AniListLibrary
import app.harbor.android.data.CwItem
import app.harbor.android.data.LibraryTabs
import app.harbor.android.data.ListEntry
import app.harbor.android.data.MalLibrary
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.Ready
import app.harbor.android.data.Repository
import app.harbor.android.data.Simkl
import app.harbor.android.data.SimklAnimeFranchise
import app.harbor.android.data.SimklFranchises
import app.harbor.android.data.SimklLibraryCard
import app.harbor.android.data.SimklListEntry
import app.harbor.android.data.SimklListKind
import app.harbor.android.data.SimklListStatus
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.Trakt
import app.harbor.android.data.watched
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Harbor's library tabs (views/library.tsx); the tracker ones show only when you're signed in. */
private enum class LibTab(val label: String, private val tabId: String? = null) {
    Library("Library"), Watchlist("Watchlist"), History("History"), Local("Local"), MediaServers("Media Servers", "media-servers"), TorBox("TorBox"), Lists("My Lists"), Groups("My Groups"), Favorites("Favorites"),
    Trakt("Trakt"), AniList("AniList"), Simkl("Simkl"), Mal("MyAnimeList"), PublicMetaDb("PMDB"),
    ;
    val id: String get() = tabId ?: name.lowercase(java.util.Locale.ROOT)
}

private enum class Kind { All, Movies, Shows }
/**
 * Stremio's library orders. "Last watched" uses only Stremio's own date for each title (kept on your
 * Stremio account, so the same on every device); titles without one go to the end.
 */
private enum class Sort(val label: String) {
    LastWatched("Last watched"), Az("Name"), Za("Name descending"), TimesWatched("Times watched"),
    Watched("Watched"), NotWatched("Not watched"), Year("Year"),
}

/** A title in a library tab, with when it was last touched (for Recent and History's groups). */
private data class Entry(val meta: Meta, val at: Long, val times: Int = 0, val watched: Boolean = false)

/** Harbor's "My library · Your collection." page. */
@Composable
fun LibraryScreen(
    repository: Repository,
    onOpen: (Meta) -> Unit,
    @Suppress("UNUSED_PARAMETER") onResume: (CwItem) -> Unit,
    onConnectTorbox: () -> Unit = {},
    onPlayFile: (url: String, id: String, title: String) -> Unit = { _, _, _ -> },
    onPlayLocalFile: (url: String, id: String, meta: Meta) -> Unit = { url, id, meta -> onPlayFile(url, id, meta.name) },
    onPlayStream: (Ready, String, String, String, String, Meta?) -> Unit = { ready, _, id, _, title, _ -> onPlayFile(ready.url, id, title) },
    onOpenStats: () -> Unit = {},
) {
    val library by repository.library.collectAsState()
    val myList by repository.myList.collectAsState()
    val shelves by repository.shelves.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val settings by repository.settings.collectAsState()
    val pmdb by repository.accounts.pmdb.collectAsState()
    val nuvioLibrary by repository.accounts.nuvioLibrary.collectAsState()
    val activeProfile by repository.activeProfile.collectAsState()
    val traktWatchlist by repository.traktWatchlist.collectAsState()
    LaunchedEffect(trackers.trakt?.accountIdentity, activeProfile?.id) {
        try { repository.refreshTraktWatchlist() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { }
    }
    FollowStremioLibrary(repository)
    val preferences = libraryPreferences(repository)
    var tab by remember(preferences) { mutableStateOf(LibTab.entries.firstOrNull { it.id == preferences.getString("tab", "library") } ?: LibTab.Library) }
    LaunchedEffect(tab) { preferences.edit().putString("tab", tab.id).apply() }
    var showFeatured by remember(preferences) { mutableStateOf(preferences.getBoolean("featured", false)) }
    var featured by remember { mutableStateOf<List<Meta>>(emptyList()) }
    val reportFeatured = remember { { metas: List<Meta> -> featured = metas } }
    val connected = buildList {
        if (trackers.trakt?.accessToken != null) add(LibTab.Trakt)
        if (trackers.anilist?.accessToken != null) add(LibTab.AniList)
        if (trackers.simkl?.accessToken != null) add(LibTab.Simkl)
        if (trackers.mal?.accessToken != null) add(LibTab.Mal)
        if (pmdb != null) add(LibTab.PublicMetaDb)
    }
    val tabs = listOf(LibTab.Library, LibTab.Watchlist, LibTab.History, LibTab.Local, LibTab.MediaServers, LibTab.TorBox, LibTab.Lists, LibTab.Groups, LibTab.Favorites) + connected
    if (tab !in tabs) tab = LibTab.Library
    // Home's My Groups row opens a group here.
    var selectedGroup by rememberSaveable(activeProfile?.id) { mutableStateOf<String?>(null) }
    val groupRequest by app.harbor.android.data.LibraryGroups.openRequest.collectAsState()
    LaunchedEffect(groupRequest) {
        groupRequest?.let { tab = LibTab.Groups; selectedGroup = it; app.harbor.android.data.LibraryGroups.openRequest.value = null }
    }

    fun time(s: String?) = s?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
    val watchedIds = HarborDisplay.watchedIds
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    var finishedSeries by remember(library, shelves.watched, myList, nuvioLibrary) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(tab, library, shelves.watched, myList, nuvioLibrary, traktWatchlist, addons, builtins) {
        if (tab != LibTab.Watchlist) return@LaunchedEffect
        val candidates = (library.filter { !it.removed || it.temp }.map { it.toMeta() } + myList + nuvioLibrary + traktWatchlist).distinctBy { it.id }
            .filter { it.type in setOf("series", "anime") && (it.id in shelves.watched ||
                shelves.watched.any { watched -> watched.startsWith(it.id + ":") } ||
                library.firstOrNull { entry -> entry.id == it.id }?.state?.let { state -> !state.watched.isNullOrEmpty() } == true) }
        val finished = mutableSetOf<String>()
        for (meta in candidates) {
            if (meta.id in shelves.watched) { finished += meta.id; continue }
            val remote = library.firstOrNull { it.id == meta.id }?.state?.watched
            // Bitfields belong to Cinemeta's list, never an addon's alternate episode order.
            val sources = if (remote != null && meta.id.startsWith("tt")) (builtins + addons).filter { it.manifest.id == app.harbor.android.data.AddonClient.CINEMETA_ID } else repository.metaAddons()
            val full = kotlinx.coroutines.withTimeoutOrNull(10_000) { app.harbor.android.data.AddonClient.meta(sources, meta.type, meta.id) } ?: continue
            val videos = full.videos.orEmpty()
            val watched = shelves.watched + app.harbor.android.data.LibraryProgress.watched(remote, videos)
            if (app.harbor.android.data.LibraryProgress.seriesFinished(videos, watched)) finished += meta.id
        }
        finishedSeries = finished
    }
    // Library: what you saved, in Stremio, on Trakt or on this device (watchlist-tab.tsx filterLibrary).
    // What you only played is in History. In Nuvio mode the watchlist is the Nuvio profile's library.
    val all = remember(library, myList, nuvioLibrary, traktWatchlist, settings.libraryBookmarkedOnly, HarborDisplay.myListIds) {
        (library.filter { !repository.accounts.nuvioActive && app.harbor.android.data.SavedTitles.listed(it, settings.libraryBookmarkedOnly) }.map {
            Entry(it.toMeta(), time(it.mtime ?: it.state?.lastWatched), it.state?.timesWatched ?: 0, (it.state?.timesWatched ?: 0) > 0 || (it.state?.flaggedWatched ?: 0) > 0)
        } +
            (if (repository.accounts.nuvioActive) nuvioLibrary else myList).map { Entry(it, 0L) } + traktWatchlist.map { Entry(it, 0L) }).distinctBy { app.harbor.android.data.CardIds.knownImdb(it.meta) ?: it.meta.id }
    }

    // Phone and tablet: the header (title, words, tabs) slides away as the list scrolls up and comes
    // back on the way down, so the posters get the screen; it took nearly half a phone and stayed put.
    val collapse = !app.harbor.android.perf.Perf.isTv
    var headerPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var headerOffset by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(tab) { headerOffset = 0f }
    val headerScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y >= 0f || headerPx == 0) return androidx.compose.ui.geometry.Offset.Zero
                val next = (headerOffset + available.y).coerceIn(-headerPx.toFloat(), 0f)
                val used = next - headerOffset
                headerOffset = next
                return androidx.compose.ui.geometry.Offset(0f, used)
            }
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y <= 0f) return androidx.compose.ui.geometry.Offset.Zero
                val next = (headerOffset + available.y).coerceIn(-headerPx.toFloat(), 0f)
                val used = next - headerOffset
                headerOffset = next
                return androidx.compose.ui.geometry.Offset(0f, used)
            }
        }
    }
    Column(
        Modifier.fillMaxSize().harborPage().statusBarsPadding()
            .then(if (collapse) Modifier.nestedScroll(headerScroll) else Modifier),
    ) {
        Box(
            if (!collapse) Modifier else Modifier.clipToBounds().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                headerPx = placeable.height
                val shown = (placeable.height + headerOffset.toInt()).coerceAtLeast(0)
                layout(placeable.width, shown) { placeable.place(0, headerOffset.toInt()) }
            },
        ) {
            Column {
                if (showFeatured && !phoneSideways()) LibraryFeaturedHero(repository, featured, tab.id, onOpen)
                Header(tab, tabs, settings.libraryHiddenTabs, { hiddenTab ->
                    repository.updateSettings { it.copy(libraryHiddenTabs = LibraryTabs.toggle(it.libraryHiddenTabs, hiddenTab.id)) }
                    if (hiddenTab == tab && hiddenTab.id !in settings.libraryHiddenTabs) tab = LibTab.Library
                }, featured = showFeatured, onFeatured = { showFeatured = !showFeatured; preferences.edit().putBoolean("featured", showFeatured).apply() }, onOpenStats = onOpenStats) { tab = it }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalLibraryFeatured provides reportFeatured) {
        key(activeProfile?.id) {
        when (tab) {
            LibTab.Library -> LibraryCollectionTab(repository, all.map { LibraryTitle(it.meta, it.at) }, "library", onOpen)
            LibTab.Watchlist -> LibraryCollectionTab(repository, all.filter { entry ->
                val meta = entry.meta
                // Only ever what you saved, also while the Library tab lists more.
                (settings.libraryBookmarkedOnly || repository.isSaved(meta)) &&
                if (meta.type == "movie") meta.id !in watchedIds && !app.harbor.android.data.LibraryProgress.movieFinished(library.firstOrNull { it.id == meta.id })
                else meta.id !in shelves.watched && meta.id !in finishedSeries
            }.map { LibraryTitle(it.meta, it.at) }, "watchlist", onOpen)
            LibTab.History -> LibraryHistoryTab(repository, onOpen)
            LibTab.Local -> LibraryLocalTab(repository, onPlayLocalFile, onOpen)
            LibTab.MediaServers -> LibraryTrackerTab("media-servers", repository, onOpen, onPlayStream = onPlayStream)
            LibTab.TorBox -> LibraryTrackerTab("torbox", repository, onOpen, onConnectTorbox, onPlayFile)
            LibTab.Lists -> LibraryListsTab(repository, onOpen)
            LibTab.Groups -> MyGroupsTab(repository, selectedGroup, { selectedGroup = it }, onOpen)
            LibTab.Favorites -> LibraryFavoritesTab(repository, onOpen)
            LibTab.Trakt -> LibraryTrackerTab("trakt", repository, onOpen)
            LibTab.Simkl -> LibraryTrackerTab("simkl", repository, onOpen)
            LibTab.PublicMetaDb -> LibraryTrackerTab("publicmetadb", repository, onOpen)
            LibTab.AniList -> LibraryTrackerTab("anilist", repository, onOpen)
            LibTab.Mal -> LibraryTrackerTab("mal", repository, onOpen)
        }
        }
        }
    }
}

/** While the library or a title is open, what was saved or removed on another device shows up here too. */
@Composable
internal fun FollowStremioLibrary(repository: Repository) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { repository.refreshLibraryIfStale(); kotlinx.coroutines.delay(30_500L) }
        }
    }
}

@Composable
private fun Header(tab: LibTab, tabs: List<LibTab>, hidden: Set<String>, onToggle: (LibTab) -> Unit, featured: Boolean, onFeatured: () -> Unit, onOpenStats: () -> Unit, onTab: (LibTab) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val gutter = libraryGutter()
    val tablet = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720
    val compact = phoneSideways()
    @Composable
    fun Title() {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("MY LIBRARY", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
            // Beside a side rail the search bar floats over the page: the title stays under it.
            modifier = Modifier.padding(bottom = if (!app.harbor.android.perf.Perf.isTv && sideRailLayout()) 14.dp else 0.dp))
        Text(
            "Your collection.", color = HarborColors.Ink, fontSize = if (tablet) 44.sp else if (compact) 28.sp else 36.sp, lineHeight = if (tablet) 46.sp else if (compact) 30.sp else 38.sp, fontWeight = FontWeight.Medium,
            fontFamily = HarborFonts.display(HarborDisplay.fontPair),
        )
        Text(
            "Library is everything from Stremio, Trakt, and this device. Watchlist is only titles you haven't watched yet. History is what you've watched. Local is files on your device.",
            color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
        )
        }
    }
    @Composable
    fun Controls() {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(Modifier.clickable { menu = !menu }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val tint = if (menu || tabs.any { it.id in hidden }) HarborColors.Ink else HarborColors.InkMuted
                Icon(Icons.Rounded.Tune, null, tint = tint, modifier = Modifier.size(15.dp))
                Text("Tabs", color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }, modifier = Modifier.width(240.dp).heightIn(max = 400.dp), containerColor = HarborColors.Elevated) {
                Text("SHOW TABS", color = HarborColors.InkSubtle, fontSize = 10.5.sp, letterSpacing = 1.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                tabs.filter { it != LibTab.Library }.forEach { t ->
                    DropdownMenuItem(
                        text = { Text(app.harbor.android.i18n.I18n.sense(t.label, "watched"), fontSize = 13.sp) },
                        leadingIcon = {
                            Box(Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).background(if (t.id !in hidden) HarborColors.Accent else HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                                if (t.id !in hidden) Icon(Icons.Rounded.Check, null, tint = HarborColors.OnAccent, modifier = Modifier.size(12.dp))
                            }
                        },
                        onClick = { onToggle(t) },
                    )
                }
            }
        }
        Row(Modifier.clickable(onClick = onFeatured).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (featured) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, null, tint = if (featured) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(15.dp))
            Text("Featured", color = if (featured) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        Row(Modifier.clickable(onClick = onOpenStats).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.BarChart, null, tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
            Text("Stats", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        }
    }
    if (tablet) {
        Row(Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 28.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title() }
            Controls()
        }
    } else {
        Column(Modifier.padding(start = gutter, end = gutter, top = if (compact) 12.dp else 28.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Title()
            Controls()
        }
    }
    // The tab bar: icon and name, the open one underlined.
    Row(Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.filter { LibraryTabs.shown(it.id, hidden, tab.id) }.forEach { t ->
            val on = t == tab
            // The open tab scrolls into full view when it sits past the edge.
            val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            if (on) LaunchedEffect(Unit) { inView.bringIntoView() }
            Column(Modifier.width(IntrinsicSize.Max).bringIntoViewRequester(inView).clickable { onTab(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val icon = tabIcon(t)
                    if (t == LibTab.TorBox || t.ordinal >= LibTab.Trakt.ordinal) Image(icon, null, Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)))
                    else Icon(icon, null, tint = if (on) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(14.dp))
                    Text(app.harbor.android.i18n.I18n.sense(t.label, "watched"), color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.padding(horizontal = 12.dp).height(2.dp).fillMaxWidth().clip(CircleShape).background(if (on) HarborColors.Ink else Color.Transparent))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
}

@Composable
private fun tabIcon(t: LibTab): Painter = when (t) {
    LibTab.Library -> painterResource(R.drawable.nav_library)
    LibTab.Watchlist -> rememberVectorPainter(Icons.Rounded.BookmarkBorder)
    LibTab.History -> rememberVectorPainter(Icons.Rounded.Schedule)
    LibTab.Local -> rememberVectorPainter(Icons.Rounded.Storage)
    LibTab.MediaServers -> rememberVectorPainter(Icons.Rounded.Dns)
    LibTab.TorBox -> painterResource(R.drawable.logo_torbox)
    LibTab.Lists -> rememberVectorPainter(Icons.AutoMirrored.Rounded.PlaylistPlay)
    LibTab.Groups -> painterResource(R.drawable.ui_list)
    LibTab.Favorites -> rememberVectorPainter(Icons.Rounded.StarBorder)
    LibTab.Trakt -> painterResource(R.drawable.logo_trakt)
    LibTab.AniList -> painterResource(R.drawable.logo_anilist)
    LibTab.Simkl -> painterResource(R.drawable.logo_simkl)
    LibTab.Mal -> painterResource(R.drawable.logo_mal)
    LibTab.PublicMetaDb -> painterResource(R.drawable.logo_publicmetadb)
}

/** Harbor's controls: All / Movies / Shows with counts, search, Recent / A-Z / Year, Grouped / One list. */
@Composable
private fun MetaTab(entries: List<Entry>, onOpen: (Meta) -> Unit, inList: (String) -> Boolean, groupByYear: Boolean) {
    var kind by rememberSaveable { mutableStateOf(Kind.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.LastWatched) }
    val watchedIds = HarborDisplay.watchedIds
    fun Entry.isWatched() = watched || meta.id in watchedIds
    var grouped by rememberSaveable { mutableStateOf(true) }
    val movies = remember(entries) { entries.count { it.meta.type == "movie" } }
    // Filtered and sorted once per change of what it depends on, not on every recomposition (each
    // a pass and a sort over the whole library, with a new list that kept the grid from skipping).
    val shown = remember(entries, kind, query, sort, watchedIds) { entries
        .filter { when (kind) { Kind.All -> true; Kind.Movies -> it.meta.type == "movie"; Kind.Shows -> it.meta.type != "movie" } }
        .filter { query.isBlank() || it.meta.name.contains(query.trim(), ignoreCase = true) }
        .let { list ->
            when (sort) {
                Sort.LastWatched -> list.sortedByDescending { it.at }
                Sort.Az -> list.sortedBy { it.meta.name.lowercase() }
                Sort.Za -> list.sortedByDescending { it.meta.name.lowercase() }
                Sort.TimesWatched -> list.sortedByDescending { it.times }
                Sort.Watched -> list.sortedWith(compareByDescending<Entry> { it.isWatched() }.thenBy { it.meta.name.lowercase() })
                Sort.NotWatched -> list.sortedWith(compareBy<Entry> { it.isWatched() }.thenBy { it.meta.name.lowercase() })
                Sort.Year -> list.sortedByDescending { it.meta.year ?: "0" }
            }
        } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Segmented(listOf(Kind.All to "All ${entries.size}", Kind.Movies to "Movies $movies", Kind.Shows to "Shows ${entries.size - movies}"), kind) { kind = it }
                    // Only where most titles have a year: Stremio library items often come without one.
                    if (groupByYear && sort == Sort.Year && entries.count { it.meta.year != null } * 2 >= entries.size) Segmented(listOf(true to "Grouped", false to "One list"), grouped) { grouped = it }
                }
                // Stremio's orders on their own row, above the search.
                Segmented(Sort.entries.map { it to it.label }, sort) { sort = it }
                SearchBox(query) { query = it }
            }
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyState("Nothing here yet", "Titles you add, play or watch show up here.") }
        } else if (grouped && groupByYear && sort == Sort.Year && shown.count { it.meta.year != null } * 2 >= shown.size) {
            // Grouped by release year, newest first; titles without one at the end. Never by when you
            // watched: that isn't kept the same across devices.
            val groups = shown.groupBy { it.meta.year?.take(4) ?: "Year unknown" }.toList()
                .sortedWith(compareByDescending<Pair<String, List<Entry>>> { it.first.toIntOrNull() ?: -1 })
            groups.forEach { (label, list) ->
                item(span = { GridItemSpan(maxLineSpan) }) { GroupLabel(label, list.size) }
                posters(label, list, onOpen, inList)
            }
        } else posters("all", shown, onOpen, inList)
    }
}

private fun LazyGridScope.posters(group: String, list: List<Entry>, onOpen: (Meta) -> Unit, inList: (String) -> Boolean) {
    items(list, key = { group + it.meta.type + it.meta.id }, contentType = { "poster" }) { e ->
        Box {
            PosterTile(e.meta) { onOpen(e.meta) }
            // Harbor's watchlist marker at the poster's corner.
            if (inList(e.meta.id)) {
                Box(Modifier.padding(8.dp).size(24.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Bookmark, "In watchlist", tint = HarborColors.Ink, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(label: String, count: Int) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        Text("$count", color = HarborColors.InkSubtle, fontSize = 12.sp, letterSpacing = 2.sp)
    }
}

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    // Wraps onto more lines when the options don't fit, rather than scrolling sideways.
    androidx.compose.foundation.layout.FlowRow(Modifier.clip(RoundedCornerShape(22.dp)).background(HarborColors.Surface).padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Text(
                label, color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(if (on) HarborColors.Ink else Color.Transparent).clickable { onPick(value) }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().height(42.dp).clip(CircleShape).background(HarborColors.Surface).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
        if (query.isEmpty()) Text("Search title…", color = HarborColors.InkSubtle, fontSize = 14.sp)
        BasicTextField(query, onChange, singleLine = true, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp), cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth())
    }
}

private enum class SimklSort(val label: String) { Recent("Recent"), Title("A-Z"), Year("Year") }

@Composable
private fun SimklLibraryTab(repository: Repository, account: TrackerAuth?, onOpen: (Meta) -> Unit) {
    val accountKey = account?.user ?: account?.accessToken
    var entries by remember(accountKey) { mutableStateOf<List<SimklListEntry>?>(null) }
    var titleGroups by remember(accountKey) { mutableStateOf<List<SimklAnimeFranchise>>(emptyList()) }
    var enhanced by remember(accountKey) { mutableStateOf<List<SimklAnimeFranchise>?>(null) }
    var failed by remember(accountKey) { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(SimklListKind.Movies) }
    var status by rememberSaveable { mutableStateOf(SimklListStatus.Plan) }
    var sort by rememberSaveable { mutableStateOf(SimklSort.Recent) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(accountKey) {
        val loaded = try {
            if (account?.accessToken != null) repository.withSimkl { Simkl.listEntries(it) } else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            return@LaunchedEffect
        }
        titleGroups = withContext(Net.parseDispatcher) { SimklFranchises.group(loaded) }
        entries = loaded
    }
    LaunchedEffect(accountKey, titleGroups, kind) {
        if (kind == SimklListKind.Anime && enhanced == null && titleGroups.isNotEmpty()) {
            enhanced = Simkl.enhanceFranchises(titleGroups)
        }
    }

    val franchises = enhanced ?: titleGroups
    val cards = remember(entries, franchises, kind) {
        val library = entries.orEmpty()
        val groups = if (kind == SimklListKind.Anime) {
            franchises.mapNotNull { group -> group.card()?.let { card -> group.statuses to card } }
        } else library.filter { it.section == kind }.mapNotNull { entry ->
            entry.meta()?.let { setOf(entry.status) to SimklLibraryCard(entry.id ?: it.id, it, entry.at) }
        }
        kind.statuses.associateWith { state -> groups.filter { state in it.first }.map { it.second } }
    }
    val selected = cards[status].orEmpty()
    val groups = remember(selected, query, sort) {
        val visible = selected.filter { it.meta.name.contains(query.trim(), ignoreCase = true) }
        if (visible.isEmpty()) emptyMap() else when (sort) {
            SimklSort.Title -> mapOf("A to Z" to visible.sortedBy { it.meta.name.lowercase() })
            SimklSort.Year -> mapOf("By year" to visible.sortedByDescending { it.meta.year })
            SimklSort.Recent -> {
                val now = java.time.Instant.now()
                visible.sortedByDescending { it.at }.groupBy { card ->
                    val date = card.at
                    val days = date?.let { java.time.Duration.between(it, now).toDays() }
                    when {
                        date == null || days == null -> "No date"
                        days < 1 -> "Today"
                        days < 7 -> "This week"
                        days < 30 -> "This month"
                        else -> date.atZone(java.time.ZoneId.systemDefault()).year.toString()
                    }
                }
            }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segmented(SimklListKind.entries.map { it to it.label }, kind) { next ->
                    kind = next
                    if (status !in next.statuses) status = next.statuses.first()
                }
                Segmented(kind.statuses.map { it to "${I18n.tr(it.label)} (${cards[it].orEmpty().size})" }, status) { status = it }
                if (selected.isNotEmpty()) {
                    SearchBox(query) { query = it }
                    Segmented(SimklSort.entries.map { it to it.label }, sort) { sort = it }
                }
            }
        }
        when {
            failed -> item(span = { GridItemSpan(maxLineSpan) }) { Text("Couldn't reach Simkl. Try refreshing.", color = HarborColors.InkMuted) }
            entries == null -> item(span = { GridItemSpan(maxLineSpan) }) { Loading(Modifier.padding(top = 32.dp)) }
            groups.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (selected.isEmpty()) "No items found in this section." else "No matches for these filters.",
                    color = HarborColors.InkMuted,
                )
            }
            else -> groups.forEach { (label, cards) ->
                item(span = { GridItemSpan(maxLineSpan) }) { GroupLabel(label, cards.size) }
                items(cards, key = { it.key }, contentType = { "poster" }) { card ->
                    Column {
                        PosterTile(card.meta) { onOpen(card.meta) }
                        if (!HarborDisplay.settings.hidePosterTitles) {
                            card.meta.releaseInfo?.let { year ->
                                Text(year, color = HarborColors.InkSubtle, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A tracker's library as sections ("Watching 16"), loaded when its tab opens. */
private class LoadedSections(val sections: List<Pair<String, List<Meta>>>, val error: String? = null)

@Composable
private fun sectionsFor(key: LibTab, account: Any?, load: suspend () -> List<Pair<String, List<Meta>>>): LoadedSections? {
    var sections by remember(key, account) { mutableStateOf<LoadedSections?>(null) }
    LaunchedEffect(key, account) {
        sections = try { LoadedSections(load()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { LoadedSections(emptyList(), e.message ?: e.javaClass.simpleName) }
    }
    return sections
}

/** Each list on its own; an error only when every one of them failed (so one bad list doesn't hide the rest). */
internal suspend fun loadAll(lists: List<Pair<String, suspend () -> List<Meta>>>): List<Pair<String, List<Meta>>> {
    val results = lists.map { (title, load) ->
        title to try { Result.success(load()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
    }
    if (results.isNotEmpty() && results.all { it.second.isFailure }) throw results.first().second.exceptionOrNull()!!
    return results.map { (title, r) -> title to r.getOrDefault(emptyList()) }
}

@Composable
private fun SectionsGrid(loaded: LoadedSections?, onOpen: (Meta) -> Unit) {
    val sections = loaded?.sections
    when {
        sections == null -> Loading(Modifier.padding(top = 80.dp))
        loaded.error != null && sections.none { it.second.isNotEmpty() } -> EmptyState("Couldn't load this list", loaded.error.take(160))
        sections.none { it.second.isNotEmpty() } -> EmptyState("Nothing here yet", "Your list on this service is empty.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp + LocalBarInset.current),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            sections.filter { it.second.isNotEmpty() }.forEach { (title, metas) ->
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title, metas.size) }
                items(metas.distinctBy { it.id }, key = { "$title:${it.id}" }) { m -> PosterTile(m) { onOpen(m) } }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("$count", color = HarborColors.InkSubtle, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
    }
}

/**
 * anilist-tab.tsx / mal-tab.tsx: your anime list by status, each card with its status menu
 * and an episode counter (− 3 / 12 +) that saves to the service.
 */
@Composable
private fun EntriesTab(
    key: LibTab,
    load: suspend () -> List<ListEntry>,
    statuses: List<Pair<String, String>>,
    save: suspend (ListEntry, String?, Int?) -> Unit,
    onOpen: (Meta) -> Unit,
    /** AniList only: marks an entry private, offered in its status menu. */
    setPrivate: (suspend (ListEntry, Boolean) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var entries by remember(key) { mutableStateOf<List<ListEntry>?>(null) }
    var kind by rememberSaveable { mutableStateOf(Kind.All) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(key) {
        entries = try { load().distinctBy { it.mediaId } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
    }
    val list = entries ?: run { Loading(Modifier.padding(top = 80.dp)); return }
    if (list.isEmpty()) { EmptyState("Nothing here yet", "Your list on this service is empty, or it couldn't be reached."); return }
    val context = androidx.compose.ui.platform.LocalContext.current
    val saves = remember { Mutex() }
    fun update(e: ListEntry, status: String? = null, step: Int = 0, isPrivate: Boolean? = null) {
        scope.launch {
            saves.withLock {
                val current = entries?.firstOrNull { it.mediaId == e.mediaId } ?: return@withLock
                val progress = if (step == 0) null else {
                    val next = (current.progress.toLong() + step).coerceIn(0L, current.episodes?.coerceAtLeast(0)?.toLong() ?: Int.MAX_VALUE.toLong()).toInt()
                    next.takeIf { it != current.progress } ?: return@withLock
                }
                try {
                    if (isPrivate != null) checkNotNull(setPrivate)(current, isPrivate)
                    else save(current, status, progress)
                    entries = entries?.map {
                        if (it.mediaId == e.mediaId) it.copy(
                            status = status ?: it.status, progress = progress ?: it.progress, isPrivate = isPrivate ?: it.isPrivate,
                        ) else it
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    app.harbor.android.i18n.I18n.toast(context, "Could not save the list change.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val movies = list.count { it.meta.type == "movie" }
    val shown = list.filter { when (kind) { Kind.All -> true; Kind.Movies -> it.meta.type == "movie"; Kind.Shows -> it.meta.type != "movie" } }
        .filter { query.isBlank() || it.meta.name.contains(query.trim(), ignoreCase = true) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segmented(listOf(Kind.All to "All ${list.size}", Kind.Movies to "Movies $movies", Kind.Shows to "Shows ${list.size - movies}"), kind) { kind = it }
                SearchBox(query) { query = it }
            }
        }
        // The status sections, then each custom list under its own name (anilist-tab.tsx).
        val sections = statuses.map { (status, title) -> Triple(status, title, shown.filter { it.status == status }) } +
            shown.flatMap { it.customLists }.distinct().map { name -> Triple("custom:$name", name, shown.filter { name in it.customLists }) }
        sections.forEach { (section, title, inSection) ->
            if (inSection.isEmpty()) return@forEach
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(title, inSection.size) }
            items(inSection, key = { "$section:${it.mediaId}" }) { e ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box {
                        PosterTile(e.meta) { onOpen(e.meta) }
                        // Harbor's private marker at the poster's corner.
                        if (e.isPrivate) {
                            Box(Modifier.padding(8.dp).size(28.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.851f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Lock, "Private", tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                    StatusMenu(statuses, e.status, e.isPrivate.takeIf { setPrivate != null }, { update(e, isPrivate = it) }) { update(e, status = it) }
                    Row(
                        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Surface),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Remove, "One less", tint = if (e.progress > 0) HarborColors.Ink else HarborColors.InkSubtle,
                            modifier = Modifier.size(40.dp).clickable(enabled = e.progress > 0) { update(e, step = -1) }.padding(10.dp))
                        Text("${e.progress} / ${e.episodes ?: "?"}", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                            modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                        val more = e.episodes == null || e.progress < e.episodes
                        Icon(Icons.Rounded.Add, "One more", tint = if (more) HarborColors.Ink else HarborColors.InkSubtle,
                            modifier = Modifier.size(40.dp).clickable(enabled = more) { update(e, step = 1) }.padding(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusMenu(
    statuses: List<Pair<String, String>>,
    status: String,
    isPrivate: Boolean?,
    onPrivate: (Boolean) -> Unit,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Surface).clickable { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(statuses.firstOrNull { it.first == status }?.second ?: status, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = HarborColors.Elevated) {
            statuses.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label, fontWeight = if (value == status) FontWeight.Bold else FontWeight.Normal) }, onClick = { onPick(value); open = false })
            }
            // AniList's Private, under the statuses: checked when the entry is hidden from others.
            if (isPrivate != null) {
                Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                DropdownMenuItem(
                    text = { Text("Private", color = if (isPrivate) HarborColors.Ink else HarborColors.InkMuted) },
                    leadingIcon = { Icon(Icons.Rounded.Lock, null, tint = if (isPrivate) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(16.dp)) },
                    trailingIcon = if (isPrivate) ({ Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(17.dp)) }) else null,
                    onClick = { onPrivate(!isPrivate); open = false },
                )
            }
        }
    }
}
