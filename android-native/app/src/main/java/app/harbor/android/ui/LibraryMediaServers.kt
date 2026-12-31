@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.Downloads
import app.harbor.android.data.MAIN_PROFILE
import app.harbor.android.data.Meta
import app.harbor.android.data.ProxyHeaders
import app.harbor.android.data.Ready
import app.harbor.android.data.Repository
import app.harbor.android.data.Stream
import app.harbor.android.data.StreamHints
import app.harbor.android.data.Tmdb
import app.harbor.android.data.mediaserver.DiscoveredServer
import app.harbor.android.data.mediaserver.MediaKind
import app.harbor.android.data.mediaserver.MediaServerCollection
import app.harbor.android.data.mediaserver.MediaServerConnection
import app.harbor.android.data.mediaserver.MediaServerDiscovery
import app.harbor.android.data.mediaserver.MediaServerHealth
import app.harbor.android.data.mediaserver.MediaServerItem
import app.harbor.android.data.mediaserver.MediaServerProvider
import app.harbor.android.data.mediaserver.MediaServerQuality
import app.harbor.android.data.mediaserver.MediaServerStore
import app.harbor.android.data.mediaserver.MediaServerSync
import app.harbor.android.data.mediaserver.MediaServerTitle
import app.harbor.android.data.mediaserver.MediaServerVersion
import app.harbor.android.data.mediaserver.PlexAuth
import app.harbor.android.data.mediaserver.PlexServerCandidate
import app.harbor.android.data.mediaserver.dedupePhysicalEpisodeItems
import app.harbor.android.data.mediaserver.groupMediaServerTitles
import app.harbor.android.data.mediaserver.mediaServerAdapter
import app.harbor.android.data.mediaserver.metaIdForTitle
import app.harbor.android.data.mediaserver.normalizeServerOrigin
import app.harbor.android.data.mediaserver.serverPosterUrl
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.player.ExternalSubtitleTrack
import app.harbor.android.player.PlayerActivity
import coil.compose.AsyncImage
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Mirrors PC `src/views/library/media-servers-tab.tsx`:
 * Plex, Jellyfin, and Emby media servers — connect, LAN discover, manage, browse, filter,
 * collections, fix match (IdentifyModal), download, and play with external subtitles.
 */
@Composable
internal fun MediaServersTabContent(
    repository: Repository,
    onOpen: (Meta) -> Unit,
    @Suppress("UNUSED_PARAMETER") onPlayStream: (Ready, String, String, String, String, Meta?) -> Unit = { _, _, _, _, _, _ -> },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profile by repository.activeProfile.collectAsState()
    val profileId = profile?.id ?: MAIN_PROFILE
    val connections by remember(context, profileId) { MediaServerStore.observeConnections(context, profileId) }.collectAsState()
    val items by remember(context, profileId) { MediaServerStore.observeItems(context, profileId) }.collectAsState()
    val syncProgress by MediaServerStore.syncProgress.collectAsState()

    var loading by remember(profileId) { mutableStateOf(true) }
    var manageOpen by remember { mutableStateOf(false) }
    var type by rememberSaveable(profileId) { mutableStateOf("all") }
    var query by rememberSaveable(profileId) { mutableStateOf("") }
    var serverFilter by rememberSaveable(profileId) { mutableStateOf("all") }
    var libraryFilter by rememberSaveable(profileId) { mutableStateOf("all") }
    var sortKey by rememberSaveable(profileId) { mutableStateOf("added") }
    var sortAsc by rememberSaveable(profileId) { mutableStateOf(false) }

    var collections by remember(profileId) { mutableStateOf<List<MediaServerCollection>>(emptyList()) }
    var activeCollection by remember(profileId) { mutableStateOf<MediaServerCollection?>(null) }
    var collectionItemKeys by remember(profileId) { mutableStateOf<Set<String>?>(null) }

    var episodePickerTitle by remember { mutableStateOf<MediaServerTitle?>(null) }
    var versionPickerTarget by remember { mutableStateOf<Pair<MediaServerTitle, List<MediaServerItem>>?>(null) }
    var versionPickerDownloadMode by remember { mutableStateOf(false) }
    var identifyTarget by remember { mutableStateOf<MediaServerTitle?>(null) }
    var reviewDismissedCount by remember(profileId) { mutableIntStateOf(0) }
    var playingKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(profileId) {
        loading = true
        try {
            MediaServerStore.loadItems(context, profileId)
            MediaServerHealth.probeAll(context, profileId)
        } finally {
            loading = false
        }
    }

    val enabledConnections = remember(connections) { connections.filter { it.enabled } }
    val connectionById = remember(connections) { connections.associateBy { it.id } }

    LaunchedEffect(enabledConnections.map { it.id }) {
        val loaded = mutableListOf<MediaServerCollection>()
        for (conn in enabledConnections) {
            val token = MediaServerStore.token(context, conn) ?: continue
            val cols = runCatching { mediaServerAdapter(conn).collections(conn, token) }.getOrDefault(emptyList())
            loaded.addAll(cols)
        }
        collections = loaded
    }

    LaunchedEffect(activeCollection) {
        val col = activeCollection
        if (col == null) {
            collectionItemKeys = null
            return@LaunchedEffect
        }
        val conn = connectionById[col.connectionId]
        val token = conn?.let { MediaServerStore.token(context, it) }
        if (conn == null || token == null) {
            collectionItemKeys = emptySet()
            return@LaunchedEffect
        }
        collectionItemKeys = null
        val ids = runCatching { mediaServerAdapter(conn).collectionItemIds(conn, token, col.id) }.getOrDefault(emptyList())
        collectionItemKeys = ids.map { "${conn.id}:$it" }.toSet()
    }

    BackHandler(enabled = activeCollection != null) { activeCollection = null }

    if (serverFilter != "all" && connections.none { it.id == serverFilter }) serverFilter = "all"

    val enabledItems = remember(items, enabledConnections) {
        val enabledIds = enabledConnections.map { it.id }.toSet()
        items.filter { it.connectionId in enabledIds }
    }
    val itemByKey = remember(enabledItems) { enabledItems.associateBy { "${it.connectionId}:${it.id}" } }
    val titles = remember(enabledItems) { groupMediaServerTitles(enabledItems) }

    fun posterFor(title: MediaServerTitle): String? {
        val conn = title.posterConnectionId?.let { connectionById[it] } ?: return null
        val token = MediaServerStore.token(context, conn)
        return serverPosterUrl(conn, token, title.posterPath)
    }

    fun metaFor(title: MediaServerTitle): Meta = Meta(
        id = metaIdForTitle(title),
        type = title.kind,
        name = title.fallbackTitle,
        poster = posterFor(title),
        releaseInfo = title.year?.toString(),
    )

    val libraryOptions = remember(enabledItems, serverFilter) {
        enabledItems
            .filter { serverFilter == "all" || it.connectionId == serverFilter }
            .map { it.libraryId to (it.libraryName ?: it.libraryId) }
            .distinctBy { it.first }
    }
    if (libraryFilter != "all" && libraryOptions.none { it.first == libraryFilter }) libraryFilter = "all"

    val visibleTitles = remember(titles, type, query, serverFilter, libraryFilter, sortKey, sortAsc, activeCollection, collectionItemKeys) {
        val needle = query.trim().lowercase(Locale.ROOT)
        val filtered = if (type == "collections" && activeCollection != null) {
            val keys = collectionItemKeys.orEmpty()
            titles.filter { t -> t.itemKeys.any { it in keys } }
        } else {
            titles.filter { t ->
                (type == "all" || type == "collections" || t.kind == type) &&
                    (serverFilter == "all" || serverFilter in t.connectionIds) &&
                    (libraryFilter == "all" || libraryFilter in t.libraryIds) &&
                    (needle.isEmpty() || t.fallbackTitle.lowercase(Locale.ROOT).contains(needle))
            }
        }
        val comparator: Comparator<MediaServerTitle> = when (sortKey) {
            "title" -> compareBy { it.fallbackTitle.lowercase(Locale.ROOT) }
            "year" -> compareBy { it.year ?: 0 }
            else -> compareBy { it.addedAt ?: 0L }
        }
        if (sortAsc) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
    }

    val visibleCollections = remember(collections, serverFilter, query, connectionById) {
        val needle = query.trim().lowercase(Locale.ROOT)
        collections.filter { col ->
            connectionById[col.connectionId]?.enabled == true &&
                (serverFilter == "all" || col.connectionId == serverFilter) &&
                (needle.isEmpty() || col.name.lowercase(Locale.ROOT).contains(needle))
        }
    }

    val unmatched = remember(titles) {
        titles.filter { it.identity.tmdbId == null && it.identity.imdbId.isNullOrBlank() && it.identity.tvdbId == null }
    }

    ReportLibraryFeatured(remember(visibleTitles) { visibleTitles.take(12).map { metaFor(it) } })

    fun buildDisplayAndVideoId(title: MediaServerTitle, conn: MediaServerConnection, item: MediaServerItem, meta: Meta): Pair<String, String> {
        val episodeSuffix = if (item.kind == MediaKind.Episode && item.identity.season != null && item.identity.episode != null) {
            " · S${item.identity.season} · E${item.identity.episode}"
        } else ""
        val displayTitle = title.fallbackTitle + episodeSuffix
        val videoId = if (item.kind == MediaKind.Episode && item.identity.season != null && item.identity.episode != null) {
            "${meta.id}:${item.identity.season}:${item.identity.episode}"
        } else {
            "ms:${conn.id}:${item.id}"
        }
        return displayTitle to videoId
    }

    fun playItem(title: MediaServerTitle, item: MediaServerItem, versionId: String? = null) {
        val conn = connectionById[item.connectionId]
        val token = conn?.let { MediaServerStore.token(context, it) }
        if (conn == null || token == null) {
            app.harbor.android.i18n.I18n.toast(context, "This server connection is no longer available.", Toast.LENGTH_SHORT).show()
            return
        }
        val key = "${item.connectionId}:${item.id}:${versionId ?: item.versions.firstOrNull()?.id.orEmpty()}"
        if (playingKey == key) return
        playingKey = key
        scope.launch {
            try {
                val pb = mediaServerAdapter(conn).playback(
                    connection = conn,
                    token = token,
                    item = item,
                    versionId = versionId,
                    quality = conn.preferredQuality,
                    startPositionMs = item.progress?.positionMs ?: 0L,
                )
                val meta = metaFor(title)
                val (displayTitle, videoId) = buildDisplayAndVideoId(title, conn, item, meta)
                val stream = Stream(
                    url = pb.url,
                    name = conn.name,
                    title = displayTitle,
                    behaviorHints = StreamHints(
                        proxyHeaders = pb.headers.takeIf { it.isNotEmpty() }?.let { ProxyHeaders(request = it) },
                    ),
                )
                val externalSubs = pb.subtitles.mapNotNull { sub ->
                    val subUrl = sub.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ExternalSubtitleTrack(
                        url = subUrl,
                        language = sub.language?.takeIf { it.isNotBlank() } ?: "und",
                        label = sub.title ?: sub.language,
                        codec = sub.codec,
                    )
                }
                context.startActivity(
                    PlayerActivity.intent(
                        context = context,
                        ready = Ready(stream, pb.url),
                        type = title.kind,
                        metaId = meta.id,
                        videoId = videoId,
                        title = displayTitle,
                        meta = meta,
                        subtitles = externalSubs,
                        msConnectionId = conn.id,
                        msItemId = item.id,
                        msSessionId = pb.playbackSessionId,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.harbor.android.i18n.I18n.toast(context, e.message ?: "Could not start playback.", Toast.LENGTH_SHORT).show()
            } finally {
                if (playingKey == key) playingKey = null
            }
        }
    }

    fun downloadItem(title: MediaServerTitle, item: MediaServerItem, versionId: String? = null) {
        val conn = connectionById[item.connectionId]
        val token = conn?.let { MediaServerStore.token(context, it) }
        if (conn == null || token == null) {
            app.harbor.android.i18n.I18n.toast(context, "This server connection is no longer available.", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            try {
                // Downloads always request Original direct-play so we get the raw media file (not an HLS playlist).
                val pb = mediaServerAdapter(conn).playback(
                    connection = conn.copy(directPlay = true, transcodeFallback = false),
                    token = token,
                    item = item,
                    versionId = versionId,
                    quality = MediaServerQuality.Original,
                    startPositionMs = 0L,
                )
                val meta = metaFor(title)
                val (displayTitle, videoId) = buildDisplayAndVideoId(title, conn, item, meta)
                withContext(Dispatchers.IO) {
                    Downloads.enqueue(
                        context = context,
                        url = pb.url,
                        metaId = meta.id,
                        type = title.kind,
                        videoId = videoId,
                        title = displayTitle,
                        poster = meta.poster,
                        headers = pb.headers,
                        addonId = null,
                        sourceName = conn.name,
                    )
                }
                app.harbor.android.i18n.I18n.toast(context, "Downloading $displayTitle", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.harbor.android.i18n.I18n.toast(context, e.message ?: "Could not start download.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun activateTitle(title: MediaServerTitle, forDownload: Boolean = false) {
        val physical = title.itemKeys.mapNotNull { itemByKey[it] }
        if (title.kind == "series") {
            val episodes = dedupePhysicalEpisodeItems(physical.filter { it.kind == MediaKind.Episode })
            if (episodes.isEmpty()) {
                app.harbor.android.i18n.I18n.toast(context, "No playable episodes indexed for ${title.fallbackTitle}.", Toast.LENGTH_SHORT).show()
                return
            }
            episodePickerTitle = title
            return
        }
        val movies = physical.filter { it.kind == MediaKind.Movie && it.versions.isNotEmpty() }
        val allCopies = movies.flatMap { item -> item.versions.map { item to it } }
        when {
            allCopies.isEmpty() -> app.harbor.android.i18n.I18n.toast(context, "No playable media versions found.", Toast.LENGTH_SHORT).show()
            allCopies.size == 1 -> {
                if (forDownload) downloadItem(title, allCopies.first().first, allCopies.first().second.id)
                else playItem(title, allCopies.first().first, allCopies.first().second.id)
            }
            else -> {
                versionPickerDownloadMode = forDownload
                versionPickerTarget = title to movies
            }
        }
    }

    fun syncAll() {
        scope.launch {
            var hadError: String? = null
            for (conn in enabledConnections) {
                try {
                    MediaServerSync.synchronize(context, conn)
                    MediaServerHealth.probe(context, conn)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    MediaServerHealth.markInactive(conn.id)
                    hadError = e.message ?: "Could not sync ${conn.name}."
                }
            }
            if (hadError != null) {
                app.harbor.android.i18n.I18n.toast(context, hadError, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (manageOpen) {
        ManageMediaServersDialog(
            profileId = profileId,
            connections = connections,
            onDismiss = { manageOpen = false },
            onSyncConnection = { conn ->
                scope.launch {
                    try {
                        MediaServerSync.synchronize(context, conn)
                        MediaServerHealth.probe(context, conn)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        MediaServerHealth.markInactive(conn.id)
                        app.harbor.android.i18n.I18n.toast(context, e.message ?: "Sync failed.", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    identifyTarget?.let { target ->
        ServerIdentifyDialog(
            repository = repository,
            title = target,
            onDismiss = { identifyTarget = null },
            onResolved = { tmdbId, imdbId ->
                scope.launch {
                    val byConn = target.itemKeys
                        .mapNotNull { itemByKey[it] }
                        .groupBy { it.connectionId }
                    for ((connId, connItems) in byConn) {
                        MediaServerStore.setManualMapping(
                            context = context,
                            profileId = profileId,
                            connectionId = connId,
                            itemIds = connItems.map { it.id }.toSet(),
                            tmdbId = tmdbId,
                            imdbId = imdbId,
                        )
                    }
                    identifyTarget = null
                    app.harbor.android.i18n.I18n.toast(context, "Updated match for ${target.fallbackTitle}", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    episodePickerTitle?.let { title ->
        val episodes = remember(title, enabledItems) {
            dedupePhysicalEpisodeItems(
                title.itemKeys.mapNotNull { itemByKey[it] }.filter { it.kind == MediaKind.Episode },
            ).sortedWith(compareBy({ it.identity.season ?: 0 }, { it.identity.episode ?: 0 }, { it.title }))
        }
        ServerEpisodePickerDialog(
            title = title,
            episodes = episodes,
            onDismiss = { episodePickerTitle = null },
            onPlay = { ep ->
                episodePickerTitle = null
                playItem(title, ep, ep.versions.firstOrNull()?.id)
            },
            onDownload = { ep ->
                downloadItem(title, ep, ep.versions.firstOrNull()?.id)
            },
        )
    }

    versionPickerTarget?.let { (title, movieItems) ->
        ServerVersionPickerDialog(
            title = title,
            items = movieItems,
            connectionById = connectionById,
            downloadMode = versionPickerDownloadMode,
            onDismiss = { versionPickerTarget = null },
            onPlay = { item, version ->
                versionPickerTarget = null
                if (versionPickerDownloadMode) downloadItem(title, item, version.id)
                else playItem(title, item, version.id)
            },
            onDownload = { item, version ->
                versionPickerTarget = null
                downloadItem(title, item, version.id)
            },
        )
    }

    val gutter = libraryGutter()
    if (connections.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(horizontal = gutter, vertical = 28.dp)) {
            MediaServerEmptyConnectCard { manageOpen = true }
        }
        return
    }

    val syncing = syncProgress?.active == true
    val movieCount = remember(titles) { titles.count { it.kind == "movie" } }
    val seriesCount = remember(titles) { titles.count { it.kind == "series" } }

    LazyVerticalGrid(
        columns = libraryColumns(),
        contentPadding = PaddingValues(start = gutter, end = gutter, top = 20.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "toolbar", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val typeOptions = buildList {
                    add("all" to "All ${titles.size}")
                    add("movie" to "Movies $movieCount")
                    add("series" to "Shows $seriesCount")
                    if (collections.isNotEmpty()) add("collections" to "Collections ${collections.size}")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LibrarySegments(typeOptions, type) { next ->
                        type = next
                        if (next != "collections") activeCollection = null
                    }
                    LibrarySearch(query, { query = it }, Modifier.widthIn(min = 200.dp, max = 448.dp).weight(1f))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (connections.size > 1) {
                        ServerFilterDropdown(
                            value = serverFilter,
                            options = listOf("all" to "All servers") + connections.map { it.id to it.name },
                            onSelect = { serverFilter = it },
                        )
                    }
                    if (libraryOptions.size > 1) {
                        ServerFilterDropdown(
                            value = libraryFilter,
                            options = listOf("all" to "All libraries") + libraryOptions,
                            onSelect = { libraryFilter = it },
                        )
                    }
                    ServerFilterDropdown(
                        value = "$sortKey:${if (sortAsc) "asc" else "desc"}",
                        options = listOf(
                            "added:desc" to "Recently added",
                            "title:asc" to "Title A-Z",
                            "title:desc" to "Title Z-A",
                            "year:desc" to "Newest year",
                            "year:asc" to "Oldest year",
                        ),
                        onSelect = { encoded ->
                            val parts = encoded.split(':')
                            sortKey = parts.getOrElse(0) { "added" }
                            sortAsc = parts.getOrNull(1) == "asc"
                        },
                    )
                    if (syncing) {
                        Row(
                            Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Raised)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.InkMuted, strokeWidth = 1.8.dp)
                            val label = if (syncProgress?.processed != null && syncProgress?.total != null) {
                                "${syncProgress?.processed} / ${syncProgress?.total}"
                            } else {
                                syncProgress?.message?.ifBlank { "Syncing…" } ?: "Syncing…"
                            }
                            Text(label, color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    } else {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Raised)
                                .clickable { syncAll() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Refresh, I18n.tr("Refresh"), tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Row(
                        Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Raised)
                            .clickable { manageOpen = true }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.Settings, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
                        Text("Servers (${connections.size})", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (unmatched.isNotEmpty() && unmatched.size > reviewDismissedCount) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x1FF59E0B))
                            .border(1.dp, Color(0x4DF59E0B), RoundedCornerShape(12.dp))
                            .clickable { identifyTarget = unmatched.first() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFF59E0B).onPage, modifier = Modifier.size(16.dp))
                        Text(
                            "${unmatched.size} ${if (unmatched.size == 1) "title needs" else "titles need"} review — help us identify them.",
                            color = HarborColors.Ink,
                            fontSize = 12.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "Review",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFF59E0B))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Icon(
                            Icons.Rounded.Close,
                            I18n.tr("Dismiss"),
                            tint = Color(0xCCF59E0B),
                            modifier = Modifier.size(24.dp).clip(CircleShape).clickable { reviewDismissedCount = unmatched.size }.padding(4.dp),
                        )
                    }
                }
            }
        }

        if (type == "collections" && activeCollection == null) {
            if (visibleCollections.isEmpty()) {
                item(key = "empty-collections", span = { GridItemSpan(maxLineSpan) }) {
                    LibraryNoMatches(if (query.isBlank()) "No collections on these servers." else null)
                }
            } else {
                items(visibleCollections, key = { "col:${it.connectionId}:${it.id}" }) { col ->
                    val conn = connectionById[col.connectionId]
                    val poster = serverPosterUrl(conn, conn?.let { MediaServerStore.token(context, it) }, col.posterPath)
                    Column(
                        Modifier.fillMaxWidth().clickable { activeCollection = col },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(HarborColors.Raised)
                                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (poster != null) {
                                AsyncImage(poster, col.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Rounded.Layers, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(24.dp))
                            }
                        }
                        Text(col.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(conn?.name, col.childCount?.toString()).joinToString(" · ")
                        if (sub.isNotBlank()) Text(sub, color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            activeCollection?.let { col ->
                item(key = "col-back", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { activeCollection = null }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, I18n.tr("Back"), tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                        Text(col.name, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            when {
                loading || (activeCollection != null && collectionItemKeys == null) -> {
                    items(12, key = { "skel:$it" }) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LibrarySkeleton(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                            LibrarySkeleton(Modifier.fillMaxWidth(0.75f).height(10.dp))
                        }
                    }
                }
                visibleTitles.isEmpty() -> {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        if (titles.isEmpty() && !syncing) {
                            LibraryEmpty(
                                "No titles synced yet",
                                "Tap Refresh to index your connected Jellyfin, Emby, or Plex libraries.",
                                Icons.Rounded.Storage,
                            ) {
                                Text(
                                    "Sync now",
                                    color = HarborColors.Canvas,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(CircleShape).background(HarborColors.Ink).clickable { syncAll() }.padding(horizontal = 20.dp, vertical = 10.dp),
                                )
                            }
                        } else {
                            LibraryNoMatches()
                        }
                    }
                }
                else -> {
                    items(visibleTitles, key = { it.key }) { title ->
                        val meta = remember(title, connectionById) { metaFor(title) }
                        val primaryConn = title.connectionIds.firstOrNull()?.let { connectionById[it] }
                        val badgeLabel = primaryConn?.let {
                            if (title.connectionIds.size > 1) "${it.name} +${title.connectionIds.size - 1}" else it.name
                        }
                        val matched = title.identity.tmdbId != null || !title.identity.imdbId.isNullOrBlank()
                        ServerTitleCard(
                            title = title,
                            meta = meta,
                            provider = primaryConn?.provider,
                            badgeLabel = badgeLabel,
                            matched = matched,
                            onActivate = { activateTitle(title, forDownload = false) },
                            onOpenDetails = { onOpen(meta) },
                            onFixMatch = { identifyTarget = title },
                            onDownload = { activateTitle(title, forDownload = true) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaServerEmptyConnectCard(onConnect: () -> Unit) {
    val edge = HarborColors.EdgeSoft
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Canvas.copy(alpha = 0.3f))
            .drawBehind {
                drawRoundRect(
                    edge,
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.Storage, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(32.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("You haven’t connected a media server", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text("Connect Jellyfin, Emby, or Plex in Streaming sources or right here.", color = HarborColors.InkMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        Text(
            "Connect now",
            color = HarborColors.Canvas,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(HarborColors.Ink)
                .clickable(onClick = onConnect)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private fun providerAccent(provider: MediaServerProvider?): Color = when (provider) {
    MediaServerProvider.Jellyfin -> Color(0xFFAA5CC3)
    MediaServerProvider.Emby -> Color(0xFF52B54B)
    MediaServerProvider.Plex -> Color(0xFFE5A00D)
    null -> HarborColors.InkMuted
}

@Composable
private fun ServerTitleCard(
    title: MediaServerTitle,
    meta: Meta,
    provider: MediaServerProvider?,
    badgeLabel: String?,
    matched: Boolean,
    onActivate: () -> Unit,
    onOpenDetails: () -> Unit,
    onFixMatch: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(HarborColors.Elevated)
                .clickable(onClick = onActivate),
        ) {
            if (meta.poster != null) {
                AsyncImage(meta.poster, meta.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                NameText(
                    meta.name,
                    color = HarborColors.InkMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
            if (!badgeLabel.isNullOrBlank()) {
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(HarborColors.Canvas.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(providerAccent(provider)))
                    Text(badgeLabel, color = HarborColors.Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(
                Modifier.align(Alignment.TopEnd).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (matched) {
                    CardActionCircle(Icons.Rounded.Info, "Open details", onOpenDetails)
                }
                CardActionCircle(Icons.Rounded.AutoFixHigh, "Fix match", onFixMatch)
                CardActionCircle(Icons.Rounded.Download, "Download", onDownload)
            }
            val count = if (title.kind == "series") title.episodeCount else title.versionCount
            if (count > 0) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(HarborColors.Canvas.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        if (title.kind == "series") Icons.AutoMirrored.Rounded.PlaylistPlay else Icons.Rounded.Layers,
                        null,
                        tint = HarborColors.Ink,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(count.toString(), color = HarborColors.Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Column(Modifier.clickable(onClick = onActivate), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                meta.releaseInfo?.let { append(it) }
                val extra = when {
                    title.kind == "series" -> "${title.episodeCount} episodes"
                    title.versionCount > 1 -> "${title.versionCount} versions"
                    else -> null
                }
                if (extra != null) {
                    if (isNotEmpty()) append(" · ")
                    append(extra)
                }
            }
            if (sub.isNotBlank()) Text(sub, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CardActionCircle(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(HarborColors.Canvas.copy(alpha = 0.85f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, I18n.tr(label), tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
    }
}

@Composable
internal fun ServerFilterDropdown(value: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == value }?.second ?: options.firstOrNull()?.second.orEmpty()
    Box {
        Row(
            Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(HarborColors.Raised)
                .clickable { open = !open }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(selected, color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = HarborColors.Elevated,
            modifier = Modifier.widthIn(min = 176.dp).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
            shape = RoundedCornerShape(12.dp),
        ) {
            options.forEach { (id, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (id == value) HarborColors.Raised else Color.Transparent)
                        .clickable { onSelect(id); open = false }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, color = if (id == value) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (id == value) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

/** Mirrors PC `src/views/library/local-tab/identify-modal.tsx`: fix a wrong or missing TMDB match. */
@Composable
private fun ServerIdentifyDialog(
    repository: Repository,
    title: MediaServerTitle,
    onDismiss: () -> Unit,
    onResolved: (tmdbId: Int, imdbId: String?) -> Unit,
) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val scope = rememberCoroutineScope()
    var kind by remember(title.key) { mutableStateOf(if (title.kind == "movie") "movie" else "series") }
    var query by remember(title.key) { mutableStateOf(title.fallbackTitle) }
    var results by remember(title.key) { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember(title.key) { mutableStateOf(false) }
    var pickingId by remember(title.key) { mutableStateOf<String?>(null) }

    LaunchedEffect(tmdbKey, kind, query) {
        val key = tmdbKey?.trim().orEmpty()
        val q = query.trim()
        if (key.isEmpty() || q.isEmpty()) {
            results = emptyList()
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(TYPING_PAUSE)
        results = try {
            Tmdb.searchLibraryTitles(key, q, kind).take(20)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(24.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("What is this title?", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Text(title.fallbackTitle, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.45f)).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, I18n.tr("Cancel"), tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("movie" to "Movie", "series" to app.harbor.android.i18n.I18n.sense("Series", "one")).forEach { (id, label) ->
                    val active = kind == id
                    Text(
                        label,
                        color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) HarborColors.Ink else HarborColors.Canvas.copy(alpha = 0.5f))
                            .border(1.dp, if (active) Color.Transparent else HarborColors.EdgeSoft, CircleShape)
                            .clickable { kind = id }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Canvas.copy(alpha = 0.5f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search TMDB…", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(HarborColors.Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (loading) CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkSubtle, strokeWidth = 1.8.dp)
            }

            val key = tmdbKey?.trim().orEmpty()
            if (key.isEmpty()) {
                Text(
                    "Add a TMDB key in Settings → Library to search.",
                    color = Color(0xFFFCA5A5).onPage,
                    fontSize = 12.5.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x1AEF4444)).padding(12.dp),
                )
            } else {
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (results.isEmpty() && !loading && query.isNotBlank()) {
                        item(key = "no-matches") {
                            Text(
                                "No matches. Try a different search.",
                                color = HarborColors.InkMuted,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            )
                        }
                    }
                    items(results, key = { it.id }) { candidate ->
                        val tmdbId = candidate.id.substringAfterLast(':').toIntOrNull()
                        val busy = pickingId != null
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy && tmdbId != null) {
                                    if (tmdbId == null) return@clickable
                                    pickingId = candidate.id
                                    scope.launch {
                                        val imdb = runCatching { Tmdb.imdbId(key, candidate) }.getOrNull()
                                        pickingId = null
                                        onResolved(tmdbId, imdb)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .width(46.dp)
                                    .height(69.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(HarborColors.Canvas)
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)),
                            ) {
                                candidate.poster?.let { p ->
                                    AsyncImage(p, candidate.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    NameText(candidate.name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    candidate.year?.let { y -> Text(y, color = HarborColors.InkSubtle, fontSize = 12.sp) }
                                    if (pickingId == candidate.id) CircularProgressIndicator(Modifier.size(12.dp), color = HarborColors.Accent, strokeWidth = 1.6.dp)
                                }
                                candidate.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(desc, color = HarborColors.InkMuted, fontSize = 11.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerEpisodePickerDialog(
    title: MediaServerTitle,
    episodes: List<MediaServerItem>,
    onDismiss: () -> Unit,
    onPlay: (MediaServerItem) -> Unit,
    onDownload: (MediaServerItem) -> Unit,
) {
    val seasons = remember(episodes) { episodes.map { it.identity.season ?: 1 }.distinct().sorted() }
    var season by remember(seasons) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
    val seasonEpisodes = remember(episodes, season) { episodes.filter { (it.identity.season ?: 1) == season } }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title.fallbackTitle, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${episodes.size} episodes", color = HarborColors.InkMuted, fontSize = 12.5.sp)
                }
                Icon(Icons.Rounded.Close, I18n.tr("Close"), tint = HarborColors.InkMuted, modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onDismiss).padding(4.dp))
            }
            if (seasons.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    seasons.forEach { s ->
                        val active = s == season
                        Text(
                            "Season $s",
                            color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) HarborColors.Ink else HarborColors.Raised)
                                .clickable { season = s }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasonEpisodes, key = { "${it.connectionId}:${it.id}" }) { ep ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Surface)
                            .clickable { onPlay(ep) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            val code = if (ep.identity.season != null && ep.identity.episode != null) "S${ep.identity.season}E${ep.identity.episode} · " else ""
                            Text("$code${ep.title}", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val ver = ep.versions.firstOrNull()
                            val info = listOfNotNull(ver?.resolution, ver?.videoCodec?.uppercase(), ver?.hdr).joinToString(" · ")
                            if (info.isNotBlank()) Text(info, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        }
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(HarborColors.Raised)
                                .clickable { onDownload(ep) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Download, I18n.tr("Download"), tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerVersionPickerDialog(
    title: MediaServerTitle,
    items: List<MediaServerItem>,
    connectionById: Map<String, MediaServerConnection>,
    downloadMode: Boolean,
    onDismiss: () -> Unit,
    onPlay: (MediaServerItem, MediaServerVersion) -> Unit,
    onDownload: (MediaServerItem, MediaServerVersion) -> Unit,
) {
    val copies = remember(items) { items.flatMap { item -> item.versions.map { item to it } } }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title.fallbackTitle, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (downloadMode) "Choose a version to download" else "Choose a version to play", color = HarborColors.InkMuted, fontSize = 12.5.sp)
                }
                Icon(Icons.Rounded.Close, I18n.tr("Close"), tint = HarborColors.InkMuted, modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onDismiss).padding(4.dp))
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(copies, key = { "${it.first.connectionId}:${it.first.id}:${it.second.id}" }) { (item, version) ->
                    val connName = connectionById[item.connectionId]?.name.orEmpty()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Surface)
                            .clickable { onPlay(item, version) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            if (downloadMode) Icons.Rounded.Download else Icons.Rounded.PlayArrow,
                            null,
                            tint = HarborColors.Accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(version.name ?: version.filename ?: item.title, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val size = version.sizeBytes?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.2f GB", it / 1024.0 / 1024.0 / 1024.0) }
                            val info = listOfNotNull(connName.takeIf { it.isNotBlank() }, version.resolution, version.videoCodec?.uppercase(), version.hdr, size).joinToString(" · ")
                            if (info.isNotBlank()) Text(info, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        }
                        if (!downloadMode) {
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(HarborColors.Raised)
                                    .clickable { onDownload(item, version) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Download, I18n.tr("Download"), tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ManageMediaServersDialog(
    profileId: String,
    connections: List<MediaServerConnection>,
    startAdding: Boolean = false,
    initialDiscovered: DiscoveredServer? = null,
    onDismiss: () -> Unit,
    onSyncConnection: (MediaServerConnection) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(startAdding || connections.isEmpty() || initialDiscovered != null) }
    var provider by remember(initialDiscovered) { mutableStateOf(initialDiscovered?.provider ?: MediaServerProvider.Jellyfin) }
    var name by remember(initialDiscovered) { mutableStateOf(initialDiscovered?.name.orEmpty()) }
    var url by remember(initialDiscovered) { mutableStateOf(initialDiscovered?.origin.orEmpty()) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var plexToken by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var plexCandidates by remember { mutableStateOf<List<PlexServerCandidate>>(emptyList()) }
    var plexWaiting by remember { mutableStateOf(false) }
    var scanningLan by remember { mutableStateOf(false) }
    var lanServers by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (adding) "Connect Media Server" else "Media Servers",
                    color = HarborColors.Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.Close, I18n.tr("Close"), tint = HarborColors.InkMuted, modifier = Modifier.size(28.dp).clip(CircleShape).clickable(enabled = !busy, onClick = onDismiss).padding(4.dp))
            }

            if (!adding && connections.isNotEmpty()) {
                connections.forEach { conn ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Surface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(providerAccent(conn.provider)))
                            Column(Modifier.weight(1f)) {
                                NameText(conn.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${conn.provider.label} · ${conn.origin}", color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Switch(
                                checked = conn.enabled,
                                onCheckedChange = { enabled ->
                                    MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(enabled = enabled) }
                                },
                            )
                        }
                        conn.lastSyncMessage?.let { msg ->
                            Text(
                                msg,
                                color = if (conn.lastSyncOk) HarborColors.InkMuted else Color(0xFFFCA5A5).onPage,
                                fontSize = 11.5.sp,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ServerFilterDropdown(
                                value = conn.preferredQuality.id,
                                options = MediaServerQuality.entries.map { it.id to it.label },
                                onSelect = { qid ->
                                    val q = MediaServerQuality.entries.firstOrNull { it.id == qid } ?: MediaServerQuality.Original
                                    MediaServerStore.updateConnection(context, profileId, conn.id) { it.copy(preferredQuality = q) }
                                },
                            )
                            Row(
                                Modifier
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(HarborColors.Raised)
                                    .clickable { onSyncConnection(conn) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
                                Text("Sync", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Row(
                                Modifier
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x26EF4444))
                                    .clickable { MediaServerStore.removeConnection(context, profileId, conn.id) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFCA5A5).onPage, modifier = Modifier.size(14.dp))
                                Text("Remove", color = Color(0xFFFCA5A5).onPage, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(HarborColors.Ink)
                        .clickable { adding = true; error = "" }
                        .padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                    Text("Add server", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
            } else {
                // LAN auto-discovery bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                        .clickable(enabled = !busy && !scanningLan) {
                            scanningLan = true
                            error = ""
                            scope.launch {
                                try {
                                    val found = MediaServerDiscovery.discoverLanServers(context)
                                    lanServers = found
                                    if (found.isEmpty()) error = "No servers found on the local network."
                                } catch (e: CancellationException) {
                                    throw e
                                } finally {
                                    scanningLan = false
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (scanningLan) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.Accent, strokeWidth = 1.8.dp)
                    } else {
                        Icon(Icons.Rounded.WifiFind, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        if (scanningLan) "Scanning local network…" else "Scan local network (mDNS + UDP)",
                        color = HarborColors.Ink,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                if (lanServers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        lanServers.forEach { srv ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(HarborColors.Surface)
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                                    .clickable {
                                        provider = srv.provider
                                        url = srv.origin
                                        name = srv.name
                                        error = ""
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(providerAccent(srv.provider)))
                                Column(Modifier.weight(1f)) {
                                    NameText(srv.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${srv.provider.label} · ${srv.origin}", color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("Use", color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaServerProvider.entries.forEach { p ->
                        val active = provider == p
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(if (active) HarborColors.Ink else HarborColors.Surface)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(enabled = !busy) { provider = p; error = ""; plexCandidates = emptyList() }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(providerAccent(p)))
                            Text(p.label, color = if (active) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (provider == MediaServerProvider.Plex) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFE5A00D))
                                .alpha(if (busy) 0.6f else 1f)
                                .clickable(enabled = !busy) {
                                    busy = true
                                    plexWaiting = true
                                    error = ""
                                    plexCandidates = emptyList()
                                    scope.launch {
                                        try {
                                            val session = PlexAuth.startPin(context, profileId)
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.authUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                            }
                                            val found = PlexAuth.awaitServers(session)
                                            if (found.isEmpty()) error = "No Plex servers found on this account."
                                            else plexCandidates = found
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            error = e.message ?: "Plex sign-in failed."
                                        } finally {
                                            busy = false
                                            plexWaiting = false
                                        }
                                    }
                                }
                                .padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (plexWaiting) {
                                CircularProgressIndicator(Modifier.size(15.dp), color = Color.Black, strokeWidth = 2.dp)
                                Text("Waiting for Plex sign-in…", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                            } else {
                                Text("Sign in with Plex", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (plexCandidates.isNotEmpty()) {
                            Text("Choose a Plex server:", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            plexCandidates.forEach { candidate ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(HarborColors.Surface)
                                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                                        .clickable {
                                            val conn = MediaServerConnection(
                                                id = UUID.randomUUID().toString(),
                                                profileId = profileId,
                                                provider = MediaServerProvider.Plex,
                                                name = candidate.name,
                                                origin = normalizeServerOrigin(candidate.origin),
                                                userId = "plex",
                                            )
                                            MediaServerStore.saveConnection(context, conn, candidate.token)
                                            onSyncConnection(conn)
                                            adding = false
                                            onDismiss()
                                        }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        NameText(candidate.name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text(candidate.origin, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("Connect", color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Text("Or connect manually with a server URL and X-Plex-Token:", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        ServerInputField("Server URL (e.g. 192.168.1.10:32400)", url) { url = it }
                        ServerInputField("X-Plex-Token", plexToken, secret = true) { plexToken = it }
                        ServerInputField("Display name (optional)", name) { name = it }
                    }
                } else {
                    ServerInputField("Server URL (e.g. 192.168.1.10:8096)", url) { url = it }
                    ServerInputField("Username", username) { username = it }
                    ServerInputField("Password", password, secret = true) { password = it }
                    ServerInputField("Display name (optional)", name) { name = it }
                }

                if (error.isNotBlank()) {
                    Text(
                        error,
                        color = Color(0xFFFCA5A5).onPage,
                        fontSize = 12.5.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0x1AEF4444)).padding(10.dp),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (connections.isNotEmpty() && !startAdding) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(HarborColors.Raised)
                                .clickable(enabled = !busy) { adding = false; error = "" }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Back", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(HarborColors.Ink)
                            .alpha(if (busy) 0.6f else 1f)
                            .clickable(enabled = !busy) {
                                if (url.isBlank()) {
                                    error = "Enter your server URL."
                                    return@clickable
                                }
                                if (provider != MediaServerProvider.Plex && username.isBlank()) {
                                    error = "Enter your username."
                                    return@clickable
                                }
                                busy = true
                                error = ""
                                scope.launch {
                                    try {
                                        val (resolvedOrigin, auth) = MediaServerDiscovery.discoverAndAuthenticate(
                                            provider = provider,
                                            address = url,
                                            username = username.trim(),
                                            password = password,
                                            plexToken = plexToken.trim(),
                                        )
                                        val conn = MediaServerConnection(
                                            id = UUID.randomUUID().toString(),
                                            profileId = profileId,
                                            provider = provider,
                                            name = name.trim().ifBlank { if (provider == MediaServerProvider.Plex) auth.userName else provider.label },
                                            origin = resolvedOrigin,
                                            userId = auth.userId,
                                        )
                                        MediaServerStore.saveConnection(context, conn, auth.token)
                                        onSyncConnection(conn)
                                        adding = false
                                        onDismiss()
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        error = e.message ?: "Could not connect to server."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (busy) "Connecting…" else "Connect", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerInputField(placeholder: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    val typing = rememberTvTyping()
    Box(
        Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
            .tvFieldRing(RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            readOnly = !typing.active,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.sp),
            cursorBrush = SolidColor(HarborColors.Accent),
            modifier = Modifier.fillMaxWidth().then(typing.modifier),
        )
    }
}
