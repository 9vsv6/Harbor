@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AddonClient
import app.harbor.android.data.AniListLibrary
import app.harbor.android.data.DebridService
import app.harbor.android.data.HeroTrackerActions
import app.harbor.android.data.Letterboxd
import app.harbor.android.data.ListEntry
import app.harbor.android.data.MalLibrary
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.PmdbList
import app.harbor.android.data.PmdbListItem
import app.harbor.android.data.PmdbTarget
import app.harbor.android.data.PublicMetaDb
import app.harbor.android.data.Ready
import app.harbor.android.data.Repository
import app.harbor.android.data.Simkl
import app.harbor.android.data.SimklAnimeFranchise
import app.harbor.android.data.SimklFranchises
import app.harbor.android.data.SimklLibraryCard
import app.harbor.android.data.SimklListEntry
import app.harbor.android.data.SimklListKind
import app.harbor.android.data.SimklListStatus
import app.harbor.android.data.Tmdb
import app.harbor.android.data.TorboxCloud
import app.harbor.android.data.TrackerLibraryEntry
import app.harbor.android.data.Trakt
import app.harbor.android.data.libraryEntries
import app.harbor.android.data.manga.AniListMangaLists
import app.harbor.android.data.manga.MalMangaLists
import app.harbor.android.data.manga.MangaTrackerListItem
import app.harbor.android.data.manga.MangaTrackerListRail
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Phone/tablet entry point for PC's library tracker tabs. TV owns its independent screens. */
@Composable
internal fun LibraryTrackerTab(
    tab: String,
    repository: Repository,
    onOpen: (Meta) -> Unit,
    onConnect: () -> Unit = {},
    onPlay: (String, String, String) -> Unit = { _, _, _ -> },
    onPlayStream: (Ready, String, String, String, String, Meta?) -> Unit = { ready, _, id, _, title, _ -> onPlay(ready.url, id, title) },
) {
    val profile by repository.activeProfile.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val settings by repository.settings.collectAsState()
    val pmdb by repository.accounts.pmdb.collectAsState()
    val owner = when (tab) {
        "trakt" -> trackers.trakt?.accountIdentity
        "simkl" -> trackers.simkl?.accountIdentity
        "anilist" -> trackers.anilist?.accountIdentity
        "mal" -> trackers.mal?.accountIdentity
        "letterboxd" -> settings.letterboxd to trackers.letterboxd
        "publicmetadb" -> pmdb
        else -> null
    }
    key(tab, profile?.id, owner) {
        when (tab) {
            "trakt" -> TrackerTraktTab(repository, onOpen)
            "simkl" -> TrackerSimklTab(repository, onOpen)
            "anilist", "mal" -> TrackerAnimeTab(tab == "anilist", repository, onOpen)
            "letterboxd" -> TrackerLetterboxdTab(repository, onOpen)
            "publicmetadb" -> TrackerPmdbTab(repository, onOpen)
            "torbox" -> TrackerTorboxTab(repository, onConnect, onPlay)
            "media-servers" -> LibraryMediaServersTab(repository, onOpen, onPlayStream)
        }
    }
}

private val TrackerDanger = Color(0xFFE5484D)
private enum class TrackerType(val label: String) { All("All"), Movie("Movies"), Series("Shows") }
private enum class TrackerSort(val label: String) { Recent("Recent"), Title("A-Z"), Year("Year") }

private fun Modifier.trackerDashedPanel() = drawBehind {
    drawRoundRect(HarborColors.EdgeSoft, cornerRadius = CornerRadius(16.dp.toPx()),
        style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
}

/** shared.tsx SortControl uses one preference across service tabs, scoped to the active profile. */
@Composable
private fun rememberTrackerSort(repository: Repository): MutableState<TrackerSort> {
    val context = LocalContext.current
    val profile = repository.profileKey("librarySort")
    val preferences = remember(context) { context.getSharedPreferences("library-tracker-filters", android.content.Context.MODE_PRIVATE) }
    val state = remember(profile) {
        mutableStateOf(TrackerSort.entries.firstOrNull { it.name == preferences.getString(profile, null) } ?: TrackerSort.Recent)
    }
    LaunchedEffect(profile, state.value) { preferences.edit().putString(profile, state.value.name).apply() }
    return state
}

/** shared.tsx: 150px posters, 16px gutters, and wrapping controls rather than clipped phone rows. */
@Composable
private fun TrackerGrid(content: LazyGridScope.() -> Unit) {
    val phone = LocalConfiguration.current.screenWidthDp < 600
    LazyVerticalGrid(
        columns = GridCells.Adaptive((if (phone) 140.dp else 150.dp) * HarborDisplay.settings.posterScale),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
private fun TrackerPill(label: String, active: Boolean, outlined: Boolean = false, onClick: () -> Unit) {
    val fill by animateColorAsState(if (active) HarborColors.Ink else if (outlined) HarborColors.Canvas.copy(alpha = 0.5f) else Color.Transparent, tween(150), label = "filter fill")
    val ink by animateColorAsState(if (active) HarborColors.Canvas else HarborColors.InkMuted, tween(150), label = "filter ink")
    Text(label, color = ink, fontSize = if (outlined) 13.sp else 12.5.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(fill)
            .then(if (outlined && !active) Modifier.border(1.dp, HarborColors.EdgeSoft, CircleShape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = if (outlined) 16.dp else 14.dp, vertical = 6.dp))
}

@Composable
private fun TrackerSearch(query: String, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().widthIn(max = 448.dp).height(36.dp).clip(CircleShape)
        .background(HarborColors.Elevated.copy(alpha = 0.4f)).border(1.dp, HarborColors.EdgeSoft.copy(alpha = HarborColors.EdgeSoft.alpha * 0.6f), CircleShape)
        .padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        if (query.isEmpty()) Text("Search title…", color = HarborColors.InkSubtle, fontSize = 13.sp)
        BasicTextField(query, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
            textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.sp), cursorBrush = SolidColor(HarborColors.Accent))
    }
}

@Composable
private fun TrackerFilters(
    metas: List<Meta>, type: TrackerType, onType: (TrackerType) -> Unit,
    query: String, onQuery: (String) -> Unit, sort: TrackerSort? = null, onSort: (TrackerSort) -> Unit = {}, hideTypes: Boolean = false,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hideTypes) Row(Modifier.clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.4f))
            .border(1.dp, HarborColors.EdgeSoft, CircleShape).padding(2.dp)) {
            TrackerType.entries.forEach { value ->
                val count = metas.count { matchesType(it, value) }
                TrackerPill("${I18n.tr(value.label)} $count", type == value) { onType(value) }
            }
        }
        // The input takes its PC width on tablets, and wraps below the pills on phones.
        Box(Modifier.widthIn(max = 448.dp).width(if (LocalConfiguration.current.screenWidthDp < 600) 300.dp else 260.dp)) {
            TrackerSearch(query, onQuery)
        }
        if (sort != null) Row(Modifier.clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.4f))
            .border(1.dp, HarborColors.EdgeSoft, CircleShape).padding(2.dp)) {
            TrackerSort.entries.forEach { value -> TrackerPill(value.label, sort == value) { onSort(value) } }
        }
    }
}

private fun matchesType(meta: Meta, type: TrackerType) = when (type) {
    TrackerType.All -> true
    TrackerType.Movie -> meta.type == "movie"
    TrackerType.Series -> meta.type == "series"
}

private fun List<TrackerLibraryEntry>.filtered(type: TrackerType, query: String) = filter {
    matchesType(it.meta, type) && it.meta.name.contains(query.trim(), ignoreCase = true)
}

/** shared.tsx sortedGroups / bucketFor: elapsed days, then calendar year, undated last. */
private fun trackerGroups(entries: List<TrackerLibraryEntry>, sort: TrackerSort): List<Pair<String, List<TrackerLibraryEntry>>> {
    if (sort == TrackerSort.Title) return listOf("A to Z" to entries.sortedBy { it.meta.name.lowercase() })
    if (sort == TrackerSort.Year) return listOf("By year" to entries.sortedByDescending { it.meta.year?.toIntOrNull() ?: 0 })
    val now = Instant.now()
    return entries.sortedByDescending { it.at ?: Instant.MIN }.groupBy { entry ->
        val at = entry.at
        val days = at?.let { Duration.between(it, now).toMillis() / 86400000.0 }
        when {
            days == null -> "No date"
            days < 1 -> "Today"
            days < 7 -> "This week"
            days < 30 -> "This month"
            else -> checkNotNull(at).atZone(ZoneId.systemDefault()).year.toString()
        }
    }.toList()
}

@Composable
private fun TrackerHeading(title: String, count: String, top: Int = 24) {
    Row(Modifier.padding(top = top.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(count, color = HarborColors.InkMuted, fontSize = 12.sp)
    }
}

@Composable
private fun TrackerMessage(message: String, error: Boolean = false) {
    Text(message, color = if (error) TrackerDanger else HarborColors.InkMuted, fontSize = if (error) 12.sp else 13.sp,
        modifier = if (error) Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(TrackerDanger.copy(alpha = 0.15f))
            .border(1.dp, TrackerDanger.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp) else Modifier)
}

private fun LazyGridScope.trackerPosters(
    prefix: String, entries: List<TrackerLibraryEntry>, sort: TrackerSort, repository: Repository, onOpen: (Meta) -> Unit,
    onRemove: ((TrackerLibraryEntry) -> Unit)? = null, removeLabel: String = "Remove from library",
) {
    trackerGroups(entries, sort).forEach { (label, group) ->
        if (group.isEmpty()) return@forEach
        item(key = "$prefix:group:$label", span = { GridItemSpan(maxLineSpan) }) {
            Text("${I18n.tr(label).uppercase()}  ${group.size}", color = HarborColors.InkSubtle, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 2.64.sp, modifier = Modifier.padding(top = 12.dp))
        }
        items(group, key = { "$prefix:${it.meta.id}" }) { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TrackerPoster(entry.meta, repository, onOpen, onRemove = onRemove?.let { { it(entry) } }, removeLabel = removeLabel, confirmRemove = true)
                NameText(entry.meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { onOpen(entry.meta) })
                entry.meta.releaseInfo?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1) }
            }
        }
    }
}

/** watchlist-card.tsx / *-entry-card.tsx: poster service fallback, 2:3 crop, 200ms pointer hover. */
@Composable
private fun TrackerPoster(
    meta: Meta, repository: Repository, onOpen: (Meta) -> Unit, isPrivate: Boolean = false,
    busy: Boolean = false, onRemove: (() -> Unit)? = null, removeLabel: String = "Remove from library", confirmRemove: Boolean = false,
) {
    var hydrated by remember(meta.id) { mutableStateOf<Meta?>(null) }
    var failed by remember(meta.id) { mutableStateOf(false) }
    LaunchedEffect(meta.id, meta.poster, failed, HarborDisplay.textLanguages) {
        if (meta.poster != null && !failed) return@LaunchedEffect
        try {
            hydrated = AddonClient.meta(repository.metaAddons(), meta.type, meta.id)
            if (hydrated?.poster == null && HarborDisplay.tmdbKey != null) {
                val local = Tmdb.localized(HarborDisplay.tmdbKey!!, meta.id, meta.type)
                hydrated = meta.copy(name = local.first ?: meta.name, poster = local.second ?: hydrated?.poster)
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Keep the supplied title. */ }
    }
    val display = hydrated?.let { meta.copy(poster = it.poster ?: meta.poster) } ?: meta
    val service = rememberTitlePoster(display)
    var serviceFailed by remember(service.url) { mutableStateOf(false) }
    val poster = if (serviceFailed) display.poster else service.url
    var imageFailed by remember(poster) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.02f else 1f, tween(200), label = "poster hover")
    var confirm by remember(meta.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).scale(scale).shadow(2.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
        .background(HarborColors.Elevated).hoverable(interaction).clickable { onOpen(display) }) {
        if (poster != null) AsyncImage(poster, meta.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onError = { if (poster == service.url && poster != display.poster) serviceFailed = true else { failed = true; imageFailed = true } })
        if (poster == null && !service.pending || imageFailed) NameText(meta.name, color = HarborColors.InkMuted, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.Center).padding(8.dp), textAlign = TextAlign.Center)
        if (isPrivate) TrackerIcon(Icons.Rounded.Lock, "Private", Modifier.align(Alignment.TopStart).padding(8.dp), 28, 12)
        if (onRemove != null) Row(
            Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape)
                .background(if (confirm) TrackerDanger else HarborColors.Canvas.copy(alpha = 0.85f))
                .border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(enabled = !busy) {
                    if (!confirmRemove || confirm) { confirm = false; onRemove() } else confirm = true
                }.padding(horizontal = if (confirm) 10.dp else 0.dp).height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DeleteOutline, I18n.tr(removeLabel), tint = HarborColors.InkMuted, modifier = Modifier.size(32.dp).padding(9.dp))
            if (confirm) Text("Remove", color = HarborColors.Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TrackerIcon(icon: ImageVector, description: String, modifier: Modifier = Modifier, size: Int = 32, glyph: Int = 15, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
    Box(modifier.size(size.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)).border(1.dp, HarborColors.EdgeSoft, CircleShape)
        .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier).alpha(if (enabled) 1f else 0.4f), contentAlignment = Alignment.Center) {
        Icon(icon, I18n.tr(description), tint = HarborColors.InkMuted, modifier = Modifier.size(glyph.dp))
    }
}

/** library/trakt-tab.tsx: independent watchlist/history counts, shared search and sort. */
@Composable
private fun TrackerTraktTab(repository: Repository, onOpen: (Meta) -> Unit) {
    var watchlist by remember { mutableStateOf<List<TrackerLibraryEntry>>(emptyList()) }
    var history by remember { mutableStateOf<List<TrackerLibraryEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var type by rememberSaveable { mutableStateOf(TrackerType.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberTrackerSort(repository)
    LaunchedEffect(Unit) {
        try {
            val loaded = repository.withTrakt { auth -> coroutineScope {
                val w = async { Trakt.libraryEntries(auth, false) }
                val h = async { Trakt.libraryEntries(auth, true) }
                w.await() to h.await()
            } }
            watchlist = loaded.first; history = loaded.second
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
        loading = false
    }
    val visibleW = watchlist.filtered(type, query)
    val visibleH = history.filtered(type, query)
    ReportLibraryFeatured((visibleW + visibleH).map { it.meta }.distinctBy { it.type to it.id })
    TrackerGrid {
        if (watchlist.isNotEmpty() || history.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            TrackerFilters((watchlist + history).map { it.meta }, type, { type = it }, query, { query = it }, sort, { sort = it })
        }
        listOf(Triple("Trakt watchlist", watchlist, visibleW), Triple("Trakt history", history, visibleH)).forEachIndexed { index, (title, all, shown) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                TrackerHeading(title, "${shown.size} of ${all.size}", if (index == 0 && watchlist.isEmpty() && history.isEmpty()) 0 else 24)
            }
            if (loading || shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                TrackerMessage(when {
                    loading -> "Loading…"
                    all.isNotEmpty() -> "No matches for these filters."
                    index == 0 -> "Nothing saved on Trakt yet."
                    else -> "No history yet."
                })
            } else trackerPosters(title, shown, sort, repository, onOpen)
        }
        if (failed) item(span = { GridItemSpan(maxLineSpan) }) { TrackerMessage("Couldn't reach Trakt. Try refreshing.", true) }
    }
}

/** library/simkl-tab.tsx, using the existing relation-enhanced franchise and identity helpers. */
@Composable
private fun TrackerSimklTab(repository: Repository, onOpen: (Meta) -> Unit) {
    var entries by remember { mutableStateOf<List<SimklListEntry>?>(null) }
    var franchises by remember { mutableStateOf<List<SimklAnimeFranchise>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(SimklListKind.Movies) }
    var status by rememberSaveable { mutableStateOf(SimklListStatus.Plan) }
    var sort by rememberTrackerSort(repository)
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try {
            val loaded = repository.withSimkl { Simkl.listEntries(it) }
            franchises = withContext(Net.parseDispatcher) { SimklFranchises.group(loaded) }
            entries = loaded
            franchises = Simkl.enhanceFranchises(franchises)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { if (entries == null) failed = true }
    }
    val cards = remember(entries, franchises, kind) {
        val groups = if (kind == SimklListKind.Anime) franchises.mapNotNull { group -> group.card()?.let { group.statuses to it } }
        else entries.orEmpty().filter { it.section == kind }.mapNotNull { entry ->
            entry.meta()?.let { setOf(entry.status) to SimklLibraryCard(entry.id ?: it.id, it, entry.at) }
        }
        kind.statuses.associateWith { state -> groups.filter { state in it.first }.map { TrackerLibraryEntry(it.second.meta, it.second.at) } }
    }
    val selected = cards[status].orEmpty()
    val visible = selected.filtered(TrackerType.All, query)
    ReportLibraryFeatured(visible.map { it.meta })
    TrackerGrid {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimklListKind.entries.forEach { value ->
                        val active = kind == value
                        Text(value.label, color = if (active) HarborColors.Accent else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (active) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                                .border(1.dp, if (active) HarborColors.Accent.copy(alpha = 0.3f) else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { kind = value; if (status !in value.statuses) status = value.statuses.first() }.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    kind.statuses.forEach { value -> TrackerPill("${I18n.tr(value.label)} (${cards[value].orEmpty().size})", status == value, outlined = true) { status = value } }
                }
                if (selected.isNotEmpty()) TrackerFilters(selected.map { it.meta }, TrackerType.All, {}, query, { query = it }, sort, { sort = it }, hideTypes = true)
                when {
                    failed -> TrackerMessage("Couldn't reach Simkl. Try refreshing.", true)
                    entries == null -> TrackerMessage("Loading…")
                    visible.isEmpty() -> TrackerMessage(if (selected.isEmpty()) "No items found in this section." else "No matches for these filters.")
                }
            }
        }
        trackerPosters("simkl", visible, sort, repository, onOpen)
    }
}

/** library/letterboxd-tab.tsx: both full-account and username modes use Letterboxd.watchlist. */
@Composable
private fun TrackerLetterboxdTab(repository: Repository, onOpen: (Meta) -> Unit) {
    var entries by remember { mutableStateOf<List<TrackerLibraryEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var type by rememberSaveable { mutableStateOf(TrackerType.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberTrackerSort(repository)
    LaunchedEffect(Unit) {
        try { entries = Letterboxd.watchlist(repository.settings.value.letterboxd, repository.trackers.value.letterboxd).map { TrackerLibraryEntry(it, null) } }
        catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
    }
    val all = entries.orEmpty()
    val visible = all.filtered(type, query)
    TrackerGrid {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                if (all.isNotEmpty()) TrackerFilters(all.map { it.meta }, type, { type = it }, query, { query = it }, sort, { sort = it })
                when {
                    failed -> TrackerMessage("Couldn't reach Letterboxd. Try refreshing.", true)
                    entries == null -> TrackerMessage("Loading…")
                    visible.isEmpty() -> TrackerMessage(if (all.isEmpty()) "Your Letterboxd watchlist is empty." else "No matches for these filters.")
                }
            }
        }
        trackerPosters("letterboxd", visible, sort, repository, onOpen)
    }
}

/** library/anilist-tab.tsx and mal-tab.tsx: deduplicated counts; custom lists follow status rails. */
@Composable
private fun TrackerAnimeTab(anilist: Boolean, repository: Repository, onOpen: (Meta) -> Unit) {
    val service = if (anilist) "AniList" else "MyAnimeList"
    val scope = rememberCoroutineScope()
    val showMangaSwitch = !app.harbor.android.perf.Perf.isTv && HarborDisplay.settings.mangaEnabled
    var mediaKind by rememberSaveable(anilist) { mutableStateOf("anime") }
    if (showMangaSwitch && mediaKind == "manga") {
        TrackerMangaTab(
            anilist = anilist,
            repository = repository,
            onSwitchToAnime = { mediaKind = "anime" },
        )
        return
    }
    var entries by remember { mutableStateOf<List<ListEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var type by rememberSaveable { mutableStateOf(TrackerType.All) }
    var query by rememberSaveable { mutableStateOf("") }
    val statuses = if (anilist) listOf("CURRENT" to "Watching", "PLANNING" to "Plan to Watch", "COMPLETED" to "Completed", "REPEATING" to "Rewatching", "PAUSED" to "On Hold", "DROPPED" to "Dropped")
        else listOf("watching" to "Watching", "completed" to "Completed", "on_hold" to "On Hold", "dropped" to "Dropped", "plan_to_watch" to "Plan to Watch")
    val profile = repository.profileKey("libraryTrackers")
    val initialIdentity = remember { (if (anilist) repository.trackers.value.anilist else repository.trackers.value.mal)?.accountIdentity }
    fun guard() {
        check(repository.profileKey("libraryTrackers") == profile) { "The active profile changed. Try again." }
        val current = if (anilist) repository.trackers.value.anilist else repository.trackers.value.mal
        check(current != null && current.accountIdentity == initialIdentity) { "The account changed. Try again." }
    }
    LaunchedEffect(Unit) {
        try {
            entries = if (anilist) AniListLibrary.entries(checkNotNull(repository.trackers.value.anilist), strict = true)
                else repository.withMal { MalLibrary.entries(it) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = "Couldn't reach $service. Try refreshing." }
    }
    fun update(entry: ListEntry, status: String? = null, progress: Int? = null, isPrivate: Boolean? = null, remove: Boolean = false) {
        if (entry.mediaId in busy) return
        busy = busy + entry.mediaId
        val completing = status == if (anilist) "COMPLETED" else "completed"
        val nextProgress = if (completing && entry.episodes != null) entry.episodes else progress
        entries = entries?.mapNotNull { if (it.mediaId != entry.mediaId) it else if (remove) null else it.copy(
            status = status ?: it.status, progress = nextProgress ?: it.progress, isPrivate = isPrivate ?: it.isPrivate) }
        scope.launch {
            try {
                guard()
                fun applySaved(savedStatus: String, savedProgress: Int) {
                    guard()
                    entries = entries?.map { if (it.mediaId == entry.mediaId) it.copy(status = savedStatus, progress = savedProgress) else it }
                }
                if (anilist) {
                    val auth = checkNotNull(repository.trackers.value.anilist)
                    if (remove) {
                        val id = HeroTrackerActions.anilistState(auth, entry.mediaId).entryId ?: error("AniList entry is unavailable.")
                        HeroTrackerActions.removeAnilist(auth, id, ::guard)
                    } else check(AniListLibrary.save(auth, entry.mediaId, status, nextProgress, isPrivate, ::applySaved))
                } else repository.withMal { auth ->
                    guard()
                    if (remove) HeroTrackerActions.removeMal(auth, entry.mediaId, ::guard)
                    else MalLibrary.save(auth, entry.mediaId, status, nextProgress, ::applySaved)
                }
                guard()
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                // Restore only this entry so another card's successful edit is never rolled back.
                entries = entries?.let { current -> if (current.any { it.mediaId == entry.mediaId }) current.map { if (it.mediaId == entry.mediaId) entry else it } else current + entry }
                error = "Could not save the list change."
            } finally { busy = busy - entry.mediaId }
        }
    }
    val list = entries.orEmpty()
    val matching = list.filter { it.meta.name.contains(query.trim(), true) }
    val visible = matching.filter { matchesType(it.meta, type) }
    val rails = if (anilist) listOf("Watching" to setOf("CURRENT", "REPEATING"), "Plan to Watch" to setOf("PLANNING"), "Completed" to setOf("COMPLETED"), "On Hold" to setOf("PAUSED"), "Dropped" to setOf("DROPPED"))
        else listOf("Watching" to setOf("watching"), "Plan to Watch" to setOf("plan_to_watch"), "Completed" to setOf("completed"), "On Hold" to setOf("on_hold"), "Dropped" to setOf("dropped"))
    val sections = rails.map { (label, states) -> label to visible.filter { it.status in states } } +
        list.flatMap { it.customLists }.distinct().map { name -> name to visible.filter { name in it.customLists } }
    TrackerGrid {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (showMangaSwitch) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(HarborColors.Elevated.copy(alpha = 0.4f))
                            .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                            .padding(2.dp),
                    ) {
                        TrackerPill("Anime", mediaKind == "anime") { mediaKind = "anime" }
                        TrackerPill("Manga", mediaKind == "manga") { mediaKind = "manga" }
                    }
                }
                if (list.isNotEmpty()) TrackerFilters(matching.map { it.meta }, type, { type = it }, query, { query = it })
                error?.let { TrackerMessage(it, true) }
                if (entries == null && error == null) TrackerMessage("Loading your $service…")
                if (entries != null && list.isEmpty()) TrackerEmpty("Your $service is empty", "Add anime to your $service and they show up here, grouped by status and ready to edit.")
            }
        }
        sections.forEachIndexed { index, (label, items) ->
            if (items.isEmpty()) return@forEachIndexed
            item(key = "section:$index", span = { GridItemSpan(maxLineSpan) }) { TrackerHeading(label, "${items.size}") }
            items(items, key = { "$index:${it.mediaId}" }) { entry ->
                TrackerAnimeCard(entry, repository, statuses, entry.mediaId in busy, anilist, onOpen,
                    onStatus = { update(entry, status = it) }, onProgress = { update(entry, progress = it) },
                    onPrivate = { update(entry, isPrivate = it) }, onRemove = { update(entry, remove = true) })
            }
        }
    }
}

/**
 * Mirrors PC src/views/manga/anilist-manga-rows.tsx & src/lib/anilist/manga-lists.ts:
 * AniList / MyAnimeList manga lists inside Library with orange-active status chips + counts,
 * search filter, status picker, and chapter progress stepper.
 */
@Composable
private fun TrackerMangaTab(
    anilist: Boolean,
    repository: Repository,
    onSwitchToAnime: () -> Unit,
) {
    val service = if (anilist) "AniList" else "MyAnimeList"
    val scope = rememberCoroutineScope()
    val trackers by repository.trackers.collectAsState()
    val auth = if (anilist) trackers.anilist else trackers.mal
    var rails by remember(anilist, auth?.accountIdentity) {
        mutableStateOf<List<MangaTrackerListRail>?>(
            if (anilist) AniListMangaLists.cached(auth) else MalMangaLists.cached(auth),
        )
    }
    var activeStatusIdx by rememberSaveable(anilist) { mutableIntStateOf(0) }
    var query by rememberSaveable(anilist) { mutableStateOf("") }
    var busy by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }

    val statusOptions = if (anilist) AniListMangaLists.STATUS_OPTIONS else MalMangaLists.STATUS_OPTIONS

    LaunchedEffect(anilist, auth?.accountIdentity) {
        if (auth?.accessToken == null) {
            rails = emptyList()
            return@LaunchedEffect
        }
        try {
            rails = if (anilist) AniListMangaLists.fetchRails(auth) else MalMangaLists.fetchRails(auth)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Couldn't reach $service. Try refreshing."
        }
    }

    fun updateManga(item: MangaTrackerListItem, status: String? = null, progress: Int? = null, isPrivate: Boolean? = null) {
        if (auth == null || item.mediaId in busy) return
        busy = busy + item.mediaId
        val nextStatus = status ?: item.status
        val nextProg = progress ?: item.progress
        val nextPriv = isPrivate ?: item.isPrivate
        rails = rails?.map { r ->
            r.copy(items = r.items.map { if (it.mediaId == item.mediaId) it.copy(status = nextStatus, progress = nextProg, isPrivate = nextPriv) else it })
        }
        scope.launch {
            try {
                val ok = if (anilist) {
                    AniListMangaLists.saveEntry(auth, item.mediaId, status = status, progress = progress, isPrivate = isPrivate)
                } else {
                    MalMangaLists.saveEntry(auth, item.mediaId, status = status, progress = progress)
                }
                if (ok) {
                    rails = if (anilist) AniListMangaLists.fetchRails(auth, forceRefresh = true)
                    else MalMangaLists.fetchRails(auth, forceRefresh = true)
                } else {
                    error = "Could not save the list change."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not save the list change."
            } finally {
                busy = busy - item.mediaId
            }
        }
    }

    val listRails = rails.orEmpty()
    val idx = activeStatusIdx.coerceIn(0, maxOf(0, listRails.lastIndex))
    val currentRail = listRails.getOrNull(idx)
    val q = query.trim()
    val visibleItems = remember(currentRail, q) {
        val base = currentRail?.items.orEmpty()
        if (q.isEmpty()) base else base.filter { it.title.contains(q, ignoreCase = true) || it.altTitle?.contains(q, ignoreCase = true) == true }
    }

    TrackerGrid {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(HarborColors.Elevated.copy(alpha = 0.4f))
                        .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                        .padding(2.dp),
                ) {
                    TrackerPill("Anime", false) { onSwitchToAnime() }
                    TrackerPill("Manga", true) {}
                }
                if (listRails.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listRails.forEachIndexed { i, rail ->
                            val selected = i == idx
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) HarborColors.Accent else HarborColors.Elevated.copy(alpha = 0.42f))
                                    .then(if (!selected) Modifier.border(1.dp, HarborColors.EdgeSoft, CircleShape) else Modifier)
                                    .clickable { activeStatusIdx = i }
                                    .padding(horizontal = 13.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(rail.title, color = if (selected) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(rail.items.size.toString(), color = if (selected) HarborColors.Canvas.copy(alpha = 0.78f) else HarborColors.InkSubtle, fontSize = 11.5.sp)
                            }
                        }
                    }
                    TrackerSearch(query) { query = it }
                }
                error?.let { TrackerMessage(it, true) }
                if (rails == null && error == null) TrackerMessage("Loading your $service manga…")
                if (rails != null && listRails.isEmpty()) {
                    TrackerEmpty("Your $service manga list is empty", "Add manga to your $service and they show up here, grouped by status and ready to edit.")
                }
            }
        }
        items(visibleItems, key = { "manga:${currentRail?.key}:${it.mediaId}" }) { item ->
            val isBusy = item.mediaId in busy
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Elevated)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                ) {
                    if (!item.cover.isNullOrBlank()) {
                        AsyncImage(item.cover, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    if (item.isPrivate) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Canvas.copy(alpha = 0.78f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Lock, "Private", tint = HarborColors.InkMuted, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                NameText(item.title, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TrackerMenu(
                    options = statusOptions,
                    value = item.status,
                    disabled = isBusy,
                    onPick = { updateManga(item, status = it) },
                    isPrivate = if (anilist) item.isPrivate else null,
                    onPrivate = { updateManga(item, isPrivate = it) },
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(HarborColors.Elevated.copy(alpha = 0.5f))
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val less = !isBusy && item.progress > 0
                    val more = !isBusy && (item.totalChapters == null || item.progress < item.totalChapters)
                    Icon(
                        Icons.Rounded.Remove,
                        I18n.tr("Decrease progress"),
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(44.dp).alpha(if (less) 1f else 0.4f).clickable(enabled = less) { updateManga(item, progress = item.progress - 1) }.padding(14.dp),
                    )
                    Text(
                        "${item.progress}${item.totalChapters?.let { " / $it" }.orEmpty()}",
                        color = HarborColors.Ink,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                    Icon(
                        Icons.Rounded.Add,
                        I18n.tr("Increase progress"),
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(44.dp).alpha(if (more) 1f else 0.4f).clickable(enabled = more) { updateManga(item, progress = item.progress + 1) }.padding(14.dp),
                    )
                }
            }
        }
    }
}

/** anilist-entry-card.tsx / mal-entry-card.tsx: 36dp status, 44dp progress, bounded writes. */
@Composable
private fun TrackerAnimeCard(
    entry: ListEntry, repository: Repository, statuses: List<Pair<String, String>>, busy: Boolean, anilist: Boolean,
    onOpen: (Meta) -> Unit, onStatus: (String) -> Unit, onProgress: (Int) -> Unit, onPrivate: (Boolean) -> Unit, onRemove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TrackerPoster(entry.meta, repository, onOpen, entry.isPrivate, busy, onRemove, "Remove from ${if (anilist) "AniList" else "MyAnimeList"}")
        NameText(entry.meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { onOpen(entry.meta) })
        TrackerMenu(statuses, entry.status, busy, onStatus, if (anilist) entry.isPrivate else null, onPrivate)
        Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated.copy(alpha = 0.5f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)), verticalAlignment = Alignment.CenterVertically) {
            val less = !busy && entry.progress > 0
            val more = !busy && (entry.episodes == null || entry.progress < entry.episodes)
            Icon(Icons.Rounded.Remove, I18n.tr("Decrease progress"), tint = HarborColors.InkMuted,
                modifier = Modifier.size(44.dp).alpha(if (less) 1f else 0.4f).clickable(enabled = less) { onProgress(entry.progress - 1) }.padding(14.dp))
            Text("${entry.progress}${entry.episodes?.let { " / $it" }.orEmpty()}", color = HarborColors.Ink, fontSize = 12.5.sp,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1)
            Icon(Icons.Rounded.Add, I18n.tr("Increase progress"), tint = HarborColors.InkMuted,
                modifier = Modifier.size(44.dp).alpha(if (more) 1f else 0.4f).clickable(enabled = more) { onProgress(entry.progress + 1) }.padding(14.dp))
        }
    }
}

@Composable
private fun TrackerMenu(
    options: List<Pair<String, String>>, value: String, disabled: Boolean = false, onPick: (String) -> Unit,
    isPrivate: Boolean? = null, onPrivate: (Boolean) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    val angle by animateFloatAsState(if (open) 180f else 0f, tween(150), label = "status chevron")
    Box {
        Row(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated.copy(alpha = 0.5f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).alpha(if (disabled) 0.6f else 1f)
            .clickable(enabled = !disabled) { open = !open }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(options.firstOrNull { it.first == value }?.second ?: value, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp).rotate(angle))
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.widthIn(min = 168.dp).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
            shape = RoundedCornerShape(12.dp), containerColor = HarborColors.Raised) {
            options.forEach { (id, label) ->
                Row(Modifier.fillMaxWidth().background(if (id == value) HarborColors.Elevated.copy(alpha = 0.6f) else Color.Transparent)
                    .clickable(enabled = !disabled) { onPick(id); open = false }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = if (id == value) HarborColors.Ink else HarborColors.InkMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    if (id == value) Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                }
            }
            if (isPrivate != null) {
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(HarborColors.EdgeSoft))
                Row(Modifier.fillMaxWidth().clickable(enabled = !disabled) { onPrivate(!isPrivate) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Lock, null, tint = HarborColors.InkMuted, modifier = Modifier.size(13.dp))
                    Text("Private", color = HarborColors.InkMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    if (isPrivate) Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

@Composable
private fun TrackerEmpty(title: String, description: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).trackerDashedPanel()
        .background(HarborColors.Canvas.copy(alpha = 0.3f)).padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(description, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 448.dp))
    }
}

/** library/publicmetadb-tab.tsx: browsing is separate from the profile's default add destination. */
@Composable
private fun TrackerPmdbTab(repository: Repository, onOpen: (Meta) -> Unit) {
    val session by repository.accounts.pmdb.collectAsState()
    val defaultId by repository.accounts.pmdbListId.collectAsState()
    val owner = session ?: return
    val profile = repository.profileKey("libraryTrackers")
    val scope = rememberCoroutineScope()
    var selectedId by rememberSaveable { mutableStateOf(defaultId) }
    var lists by remember { mutableStateOf<List<PmdbList>>(emptyList()) }
    var entries by remember { mutableStateOf<List<PmdbListItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var ready by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }
    var type by rememberSaveable { mutableStateOf(TrackerType.All) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberTrackerSort(repository)
    fun guard() { check(repository.accounts.pmdb.value == owner && repository.profileKey("libraryTrackers") == profile) { "PublicMetaDB account changed. Try again." } }
    val selected = if (selectedId == null) lists.firstOrNull { it.type == "watchlist" } else lists.firstOrNull { it.id == selectedId }
    val isDefault = selectedId == defaultId || (defaultId == null && selected?.type == "watchlist")
    LaunchedEffect(selectedId, revision) {
        loading = true; entries = emptyList(); error = null; ready = false
        try {
            guard()
            val next = PublicMetaDb.lists(owner)
            guard(); lists = next; ready = true
            val list = if (selectedId == null) next.firstOrNull { it.type == "watchlist" } else next.firstOrNull { it.id == selectedId }
            check(selectedId == null || list != null) { "This PublicMetaDB list is unavailable. Choose another list in Library." }
            val loaded = list?.let { PublicMetaDb.listItems(owner, it.id) }.orEmpty()
            guard(); entries = loaded
        } catch (e: CancellationException) { throw e } catch (_: Exception) { error = "Couldn't load PublicMetaDB lists. Try refreshing." }
        loading = false
    }
    val all = entries.map { TrackerLibraryEntry(PublicMetaDb.toMeta(it), it.created?.let { date -> runCatching { Instant.parse(date) }.getOrNull() }) }
    val visible = all.filtered(type, query)
    val options = buildList {
        if (lists.none { it.type == "watchlist" }) add("" to "Watchlist${if (defaultId == null) " · Default" else ""}")
        lists.forEach { list -> add((if (list.type == "watchlist") "" else list.id) to "${list.name}${if (defaultId == list.id || defaultId == null && list.type == "watchlist") " · Default" else ""}") }
        if (selectedId != null && selected == null) add(selectedId.orEmpty() to "Unavailable list")
    }
    TrackerGrid {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PublicMetaDB", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Box(Modifier.widthIn(max = 260.dp).width(220.dp)) {
                        TrackerMenu(options, if (selected?.type == "watchlist") "" else selectedId.orEmpty(), onPick = { selectedId = it.takeIf(String::isNotBlank); query = "" })
                    }
                    Text(if (isDefault) "Default list" else "Set as default", color = HarborColors.Ink, fontSize = 13.sp,
                        modifier = Modifier.alpha(if (isDefault || loading || selected == null) 0.5f else 1f).clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isDefault && !loading && selected != null) {
                                try { guard(); repository.accounts.setPmdbList(if (selected?.type == "watchlist") null else selectedId) }
                                catch (_: Exception) { error = "Couldn't save your default PublicMetaDB list." }
                            }.padding(horizontal = 12.dp, vertical = 12.dp))
                    TrackerIcon(Icons.Rounded.Refresh, "Refresh PublicMetaDB lists", size = 44, glyph = 16, enabled = !loading) { revision++ }
                    Text("${visible.size} of ${all.size}", color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
                }
                if (ready && !loading && defaultId != null && lists.none { it.id == defaultId }) Text(
                    "Your default PublicMetaDB list is unavailable. Select a list and set it as default.", color = TrackerDanger, fontSize = 13.sp)
                Text("\"Add to PMDB\" saves to your default list. Browsing another list does not change it.", color = HarborColors.InkMuted, fontSize = 12.sp)
                if (all.isNotEmpty()) TrackerFilters(all.map { it.meta }, type, { type = it }, query, { query = it }, sort, { sort = it })
                error?.let { TrackerMessage(it, true) }
                if (loading) TrackerMessage("Loading…")
                else if (error == null && visible.isEmpty()) TrackerMessage(when {
                    all.isNotEmpty() -> "No matches for these filters."
                    selected == null -> "Your first \"Add to PMDB\" will create a private watchlist."
                    else -> "This PublicMetaDB list is empty."
                })
            }
        }
        trackerPosters("pmdb", visible, sort, repository, onOpen, onRemove = { entry ->
            val item = entries.firstOrNull { PublicMetaDb.toMeta(it).id == entry.meta.id }
            val listId = selected?.id
            val requestedSelection = selectedId
            if (item != null && listId != null) scope.launch {
                try {
                    guard()
                    PublicMetaDb.setInList(owner, listId, PmdbTarget(item.tmdbId, item.mediaType), false)
                    guard()
                    if (selectedId == requestedSelection) entries = entries.filter { it.id != item.id }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    if (selectedId == requestedSelection) error = "Couldn't update the PublicMetaDB list. Try again."
                }
            }
        }, removeLabel = "Remove from ${selected?.name ?: "Watchlist"} on PMDB")
    }
}

/** Mirrors PC `src/views/library/media-servers-tab.tsx`: Plex/Jellyfin/Emby media servers. */
@Composable
internal fun LibraryMediaServersTab(
    repository: Repository,
    onOpen: (Meta) -> Unit,
    onPlayStream: (Ready, String, String, String, String, Meta?) -> Unit,
) {
    MediaServersTabContent(repository = repository, onOpen = onOpen, onPlayStream = onPlayStream)
}

private fun trackerCloudSize(bytes: Long) = if (bytes > 0) String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0) else ""

/**
 * The library's TorBox tab (views/library/torbox-tab.tsx): finished downloads in your TorBox
 * account, their video files, and playing one straight from the cloud.
 */
@Composable
internal fun TrackerTorboxTab(repository: Repository, onConnect: () -> Unit, onPlay: (url: String, id: String, title: String) -> Unit) {
    val keys by repository.debridKeys.collectAsState()
    val key = keys[DebridService.TorBox]?.trim().orEmpty()
    var items by remember(key) { mutableStateOf<List<TorboxCloud.Item>>(emptyList()) }
    var selectedId by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(key) { mutableStateOf("") }
    var loading by remember(key) { mutableStateOf(false) }
    var playing by remember(key) { mutableStateOf<String?>(null) }
    var error by remember(key) { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var playJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(key, revision) {
        error = ""
        items = emptyList()
        selectedId = null
        query = ""
        playJob?.cancel()
        playing = null
        if (key.isEmpty()) { loading = false; return@LaunchedEffect }
        loading = true
        try {
            items = TorboxCloud.list(key, refresh = revision > 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load TorBox cloud"
        }
        loading = false
    }

    if (key.isEmpty()) {
        Column(
            Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated.copy(alpha = 0.4f)).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Add your TorBox API key in Streaming Sources to browse and play your cloud files here.", color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 22.sp)
            Text(
                "Connect TorBox", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(CircleShape).background(HarborColors.Ink).clickable(onClick = onConnect).padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        return
    }

    val selected = items.firstOrNull { "${it.kind}:${it.id}" == selectedId }
    BackHandler(enabled = selected != null) { selectedId = null; query = "" }
    val files = remember(selected) { selected?.files?.filter { TorboxCloud.isPlayable(it.name) }.orEmpty() }
    val needle = query.trim().lowercase()

    fun play(item: TorboxCloud.Item, file: TorboxCloud.File) {
        val id = "${item.kind.path}:${item.id}:${file.id}"
        playJob?.cancel()
        playing = id
        error = ""
        playJob = scope.launch {
            try {
                val url = TorboxCloud.link(key, item, file)
                onPlay(url, "torbox:$id", file.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not play this file"
            } finally {
                if (playing == id) playing = null
            }
        }
    }

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp + LocalBarInset.current), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "header") {
            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selected != null) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", tint = HarborColors.Ink,
                            modifier = Modifier.clip(CircleShape).background(HarborColors.Elevated).clickable { selectedId = null; query = "" }
                                .padding(horizontal = 10.dp, vertical = 8.dp).size(22.dp),
                        )
                    }
                    Image(painterResource(R.drawable.logo_torbox), null, Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(selected?.name ?: "TorBox cloud", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (selected != null) "${files.size} playable files" else "${items.size} completed downloads", color = HarborColors.InkMuted, fontSize = 14.sp)
                    }
                    val spin = rememberInfiniteTransition(label = "refresh")
                    val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart), label = "angle")
                    Icon(
                        Icons.Rounded.Refresh, "Refresh TorBox cloud", tint = HarborColors.Ink,
                        modifier = Modifier.alpha(if (loading) 0.6f else 1f).clip(CircleShape).background(HarborColors.Elevated)
                            .clickable(enabled = !loading) { revision++ }.padding(10.dp).size(18.dp).rotate(if (loading) angle else 0f),
                    )
                }
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.6f)).padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) Text(if (selected != null) "Search files" else "Search cloud downloads", color = HarborColors.InkSubtle, fontSize = 15.sp)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 15.sp),
                        cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error.isNotEmpty()) {
                    Text(
                        error, color = Color(0xFFFCA5A5), fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x1AEF4444)).padding(16.dp),
                    )
                }
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                        Text("Loading TorBox cloud…", color = HarborColors.InkMuted, fontSize = 15.sp)
                    }
                }
            }
        }
        if (selected != null) {
            val shown = files.filter { needle.isEmpty() || it.name.lowercase().contains(needle) }
            if (!loading && shown.isEmpty()) item(key = "empty") { TrackerCloudEmptyLine("No playable video files in this download.") }
            items(shown, key = { "file:${it.id}" }) { file ->
                TrackerCloudRow(
                    file.name, trackerCloudSize(file.size),
                    playing = playing == "${selected.kind.path}:${selected.id}:${file.id}", playable = true,
                ) { play(selected, file) }
            }
        } else {
            val shown = items.filter { needle.isEmpty() || it.name.lowercase().contains(needle) }
            if (!loading && shown.isEmpty()) item(key = "empty") { TrackerCloudEmptyLine("No completed downloads found.") }
            items(shown, key = { "${it.kind}:${it.id}" }) { item ->
                val playable = item.files.filter { TorboxCloud.isPlayable(it.name) }
                // A download with one video plays straight away; the rest open as a folder.
                val target = playable.singleOrNull()
                TrackerCloudRow(
                    item.name, "${item.kind.path} · ${playable.size} videos",
                    playing = target != null && playing == "${item.kind.path}:${item.id}:${target.id}", playable = target != null,
                ) {
                    if (target != null) play(item, target) else { selectedId = "${item.kind}:${item.id}"; query = "" }
                }
            }
        }
    }
}

@Composable
private fun TrackerCloudEmptyLine(text: String) {
    Text(text, color = HarborColors.InkMuted, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp))
}

@Composable
private fun TrackerCloudRow(name: String, detail: String, playing: Boolean, playable: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated.copy(alpha = 0.4f))
            .clickable(enabled = !playing, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            playing -> CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.Ink, strokeWidth = 2.dp)
            playable -> Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
            else -> Icon(Icons.Rounded.Folder, null, tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
        }
        Text(name, color = HarborColors.Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(detail, color = HarborColors.InkMuted, fontSize = 12.sp)
    }
}
