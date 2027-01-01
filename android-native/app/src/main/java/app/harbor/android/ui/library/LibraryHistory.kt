@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.DeleteOutline
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

private data class HistoryTitle(val meta: Meta, val date: Long, val watchedAt: Long, val season: Int? = null, val episode: Int? = null,
    val position: Long = 0, val duration: Long = 0, val watched: Boolean = false, val stremio: Boolean = false)

/** history-merge.ts: Stremio wins a duplicate; Trakt contributes titles absent from Stremio. */
private fun historyTitles(library: List<LibraryItem>): List<HistoryTitle> = library.filter { !it.removed || it.temp }.mapNotNull { item ->
    val state = item.state ?: return@mapNotNull null
    val finished = state.flaggedWatched > 0 || state.timesWatched > 0 || LibraryProgress.finished(state.timeOffset, state.duration)
    if (item.type == "movie" && !finished || item.type != "movie" && !finished && state.timeOffset <= 0) return@mapNotNull null
    val parts = state.videoId?.split(':').orEmpty()
    val episode = if (item.type == "movie") null else state.episode?.takeIf { it > 0 }
        ?: if (parts.size >= 3) parts.last().toIntOrNull()?.takeIf { it > 0 } else null
    val season = if (episode == null) null else state.season?.takeIf { it > 0 }
        ?: if (parts.size == 3 && parts.first() in setOf("kitsu", "mal", "anilist", "anidb")) 1 else parts.getOrNull(parts.size - 2)?.toIntOrNull()?.takeIf { it > 0 }
    HistoryTitle(item.toMeta(), libraryTime(item.mtime), libraryTime(state.lastWatched ?: item.mtime), season, episode, state.timeOffset, state.duration, finished, true)
}

private suspend fun libraryTraktHistory(auth: TrackerAuth): List<HistoryTitle> {
    val request = Request.Builder().url("https://api.trakt.tv/sync/history?limit=200")
        .header("trakt-api-version", "2").header("trakt-api-key", auth.clientId).header("Authorization", "Bearer ${auth.accessToken}").build()
    val rows = Net.parseElement(traktCall(request)) as? JsonArray ?: return emptyList()
    return rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val movie = row.string("type") == "movie"
        val title = row[if (movie) "movie" else "show"] as? JsonObject ?: return@mapNotNull null
        val id = (title["ids"] as? JsonObject)?.string("imdb") ?: return@mapNotNull null
        val at = libraryTime(row.string("watched_at"))
        HistoryTitle(Meta(id, if (movie) "movie" else "series", title.string("title").orEmpty(),
            poster = "https://images.metahub.space/poster/medium/$id/img", releaseInfo = title["year"]?.jsonPrimitive?.intOrNull?.toString()), at, at)
    }.distinctBy { it.meta.id }
}

/** views/library/history-tab.tsx: posters/episodes, grouping, date sort, refresh and title-history clear. */
@Composable
internal fun LibraryHistoryTab(repository: Repository, onOpen: (Meta) -> Unit) {
    val library by repository.library.collectAsState()
    val deviceHistory by repository.deviceHistory.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val account by repository.account.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val prefs = libraryPreferences(repository)
    var episodes by remember(prefs) { mutableStateOf(prefs.getBoolean("history.episodes", false)) }
    var flat by remember(prefs) { mutableStateOf(prefs.getBoolean("history.flat", false)) }
    var sort by remember(prefs) { mutableStateOf(prefs.getString("sort", "recent") ?: "recent") }
    var type by rememberSaveable { mutableStateOf("all") }
    var query by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var remote by remember(trackers.trakt, profile?.id) { mutableStateOf<List<HistoryTitle>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(trackers.trakt, refresh, profile?.id) {
        loading = true
        error = ""
        try {
            if (refresh > 0) repository.refresh()
            remote = if (trackers.trakt?.accessToken != null) repository.withTrakt { libraryTraktHistory(it) } else emptyList()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Couldn't reach Trakt. Try refreshing." }
        finally { loading = false }
    }
    val merged = remember(library, remote, deviceHistory) {
        val local = deviceHistory.values.mapNotNull { resume ->
            val id = resume.metaId ?: return@mapNotNull null
            HistoryTitle(Meta(id, resume.type ?: "movie", resume.name.orEmpty(), poster = resume.poster,
                background = resume.background, releaseInfo = resume.releaseInfo), resume.updatedAt, resume.updatedAt,
                resume.season, resume.episode, resume.positionMs, resume.durationMs,
                LibraryProgress.finished(resume.positionMs, resume.durationMs))
        }
        (historyTitles(library) + local + remote).distinctBy { it.meta.type to it.meta.id }
    }
    val visible = remember(merged, type, query, sort) {
        merged.filter { (type == "all" || if (type == "movie") it.meta.type == "movie" else it.meta.type != "movie") && it.meta.name.contains(query.trim(), true) }.let { rows ->
            when (sort) {
                "title" -> rows.sortedBy { it.meta.name.lowercase() }
                "year" -> rows.sortedByDescending { it.meta.year?.toIntOrNull() ?: 0 }
                else -> rows.sortedByDescending { it.date }
            }
        }
    }
    ReportLibraryFeatured(visible.map { it.meta })
    val groups = when {
        sort == "title" -> mapOf("A to Z" to visible)
        sort == "year" -> mapOf("By year" to visible)
        flat -> mapOf("Everything" to visible)
        else -> visible.groupBy { libraryDateBucket(it.date) }
    }
    var clearTarget by remember { mutableStateOf<HistoryTitle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var clearError by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val target = clearTarget
    if (target != null) {
        // Capture account/profile when the dialog opens, not after a network round trip.
        val capturedAccount = remember(target) { account }
        val capturedProfile = remember(target) { profile?.id }
        Dialog(onDismissRequest = { if (!busy) clearTarget = null }) {
            Column(Modifier.glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Clear Stremio watch history for this title?", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("This clears playback progress and watched status for all of “${target.meta.name}” in Stremio, including every episode. Your watchlist membership and Trakt history are preserved.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 21.sp)
                if (clearError.isNotEmpty()) Text(clearError, color = Color(0xFFF87171), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GroupButton("Cancel", enabled = !busy) { clearTarget = null }
                    GroupButton(if (busy) "Clearing…" else "Clear title history", enabled = !busy && capturedAccount != null) {
                        busy = true
                        scope.launch {
                            try { repository.clearLibraryTitleHistory(target.meta.id, capturedProfile, checkNotNull(capturedAccount)); clearTarget = null }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { clearError = e.message ?: "Could not clear watch history." }
                            finally { busy = false }
                        }
                    }
                }
            }
        }
    }
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = libraryColumns(episodes), contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (merged.isNotEmpty()) {
                    LibraryFilterBar(merged.map { it.meta }, type, { type = it }, query, { query = it })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LibrarySegments(listOf(false to "Posters", true to "Episodes"), episodes) { episodes = it; prefs.edit().putBoolean("history.episodes", it).apply() }
                        LibrarySegments(listOf("recent" to "Recent", "title" to "A-Z", "year" to "Year"), sort) { sort = it; prefs.edit().putString("sort", it).apply() }
                        if (sort == "recent") LibrarySegments(listOf(false to "Grouped", true to "One list"), flat) { flat = it; prefs.edit().putBoolean("history.flat", it).apply() }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (loading && merged.isEmpty()) "Loading your history…" else
                        "${visible.size} ${if (visible.size == 1) "item" else "items"}" + if (loading && trackers.trakt != null) " · Syncing Trakt…" else "",
                        color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    LibraryRefreshButton(loading) { refresh++ }
                }
                if (error.isNotEmpty()) Text(error, color = HarborColors.InkMuted, fontSize = 13.sp)
            }
        }
        when {
            loading && merged.isEmpty() -> {
                listOf(14, 8).forEachIndexed { section, count ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "skeleton-label:$section") { LibrarySkeleton(Modifier.width(96.dp).height(12.dp)) }
                    items(count, key = { "skeleton:$section:$it" }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LibrarySkeleton(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                            LibrarySkeleton(Modifier.fillMaxWidth(0.75f).height(10.dp))
                        }
                    }
                }
            }
            merged.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                LibraryEmpty(if (account == null && trackers.trakt == null) "No history yet" else "Nothing watched yet",
                    if (account == null && trackers.trakt == null) "Sign in to Stremio or connect Trakt to see what you've been watching here." else "Press play on something. It'll show up here once you start watching.", Icons.Rounded.Schedule)
            }
            visible.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { LibraryNoMatches() }
            else -> groups.forEach { (label, titles) ->
                item(span = { GridItemSpan(maxLineSpan) }) { LibrarySectionLabel(label, titles.size) }
                items(titles, key = { "$label:${it.meta.id}" }) { row ->
                    Box {
                        if (episodes) HistoryEpisodeTile(repository, row, onOpen) else LibraryPosterTile(row.meta, repository) { onOpen(row.meta) }
                        if (row.stremio && account != null && !repository.accounts.nuvioActive && (row.meta.id.startsWith("tt") || row.meta.id.startsWith("tmdb:"))) {
                            Icon(if (episodes) Icons.Rounded.DeleteOutline else Icons.Rounded.Close, "Clear Stremio watch history for this title…", tint = HarborColors.Ink,
                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)).clickable { clearError = ""; clearTarget = row }.padding(7.dp))
                        }
                    }
                }
            }
        }
    }
}

/** history-episode-card.tsx: 16:9 stills, watched/remaining badges and an accent progress track. */
@Composable
private fun HistoryEpisodeTile(repository: Repository, entry: HistoryTitle, onOpen: (Meta) -> Unit) {
    var video by remember(entry.meta.id, entry.season, entry.episode) { mutableStateOf<Video?>(null) }
    LaunchedEffect(entry.meta.id, entry.season, entry.episode) {
        if (entry.season != null && entry.episode != null) {
            try {
                video = kotlinx.coroutines.withTimeoutOrNull(10_000) {
                    val addon = try { AddonClient.meta(repository.metaAddons(), entry.meta.type, entry.meta.id)?.videos?.firstOrNull { it.season == entry.season && it.episode == entry.episode } }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { null }
                    val key = repository.tmdbKey.value
                    val tmdb = if (key != null && (entry.meta.id.startsWith("tt") || entry.meta.id.startsWith("tmdb:"))) {
                        Tmdb.details(key, entry.meta.id, "series")?.tmdbId?.let { Tmdb.libraryEpisodeVideo(key, it, entry.season, entry.episode) }
                    } else null
                    if (addon == null) tmdb else addon.copy(thumbnail = tmdb?.thumbnail ?: addon.thumbnail, title = tmdb?.title ?: addon.title)
                }
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    val candidates = listOfNotNull(video?.thumbnail, entry.meta.background, entry.meta.poster)
        .map { it.replace(Regex("/t/p/(original|w1280|w780|w500)/"), "/t/p/w500/") }.distinct()
    var imageIndex by remember(candidates) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().clickable { onOpen(entry.meta) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).glass(RoundedCornerShape(12.dp), HarborColors.Elevated)) {
            AsyncImage(candidates.getOrNull(imageIndex), null, contentScale = ContentScale.Crop, onError = { if (imageIndex < candidates.size) imageIndex++ }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Canvas.copy(alpha = 0.8f)))))
            val minutes = Math.round((entry.duration - entry.position).coerceAtLeast(0) / 60_000.0).toInt()
            val remaining = if (minutes < 60) "${minutes}m left" else if (minutes % 60 == 0) "${minutes / 60}h left" else "${minutes / 60}h ${minutes % 60}m left"
            if (entry.watched || entry.duration > 0) Row(
                Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas.copy(alpha = 0.95f)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (entry.watched) Icons.Rounded.Replay else Icons.Rounded.PlayArrow, null,
                    tint = if (entry.watched) Color(0xFF6EE7B7) else HarborColors.Ink, modifier = Modifier.size(11.dp))
                Text(if (entry.watched) "Watched" else remaining, color = if (entry.watched) Color(0xFFA7F3D0) else HarborColors.InkMuted, fontSize = 11.sp)
            }
            if (entry.position > 0 && entry.duration > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(HarborColors.Canvas.copy(alpha = 0.4f))) {
                Box(Modifier.fillMaxWidth((entry.position.toFloat() / entry.duration).coerceIn(0f, 1f)).height(4.dp).background(HarborColors.Accent))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val episode = entry.season != null && entry.episode != null
            if (episode) Text(entry.meta.name.uppercase(), color = HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.47.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (episode) "S${entry.season} E${entry.episode}" + (EpisodeText.specificTitle(video?.title ?: video?.name, entry.episode)?.let { " - $it" } ?: "") else entry.meta.name.ifBlank { entry.meta.id }, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.watchedAt > 0) Text(java.time.Instant.ofEpochMilli(entry.watchedAt).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/yyyy")), color = HarborColors.InkSubtle, fontSize = 11.sp)
        }
    }
}
