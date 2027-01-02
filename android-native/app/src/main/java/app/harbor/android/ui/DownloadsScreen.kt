package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.DownloadState
import app.harbor.android.data.Downloads
import app.harbor.android.data.SavedDownload
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import app.harbor.android.ui.theme.solid

internal enum class DownloadFilter(val label: String) { All("All"), Active("Active"), Saved("Saved"), Issues("Issues") }

internal fun bytes(n: Long): String = when {
    n >= 1L shl 30 -> "%.1f GB".format(n / (1L shl 30).toDouble())
    n >= 1L shl 20 -> "%.0f MB".format(n / (1L shl 20).toDouble())
    else -> "${n / 1024} KB"
}.let { if (app.harbor.android.i18n.I18n.code == "ar") "\u2066$it\u2069" else it } // Kept in order inside Arabic text: it read "MB 3".

/** Harbor's Downloads page: every saved title with its progress, filtered as Harbor's tabs. */
@Composable
fun DownloadsScreen(onBack: (() -> Unit)?, onBrowse: () -> Unit = {}, onPlay: (SavedDownload) -> Unit) {
    val context = LocalContext.current
    var states by remember { mutableStateOf(emptyList<DownloadState>()) }
    var loading by remember { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf(DownloadFilter.All) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var retrying by remember { mutableStateOf(false) }
    var batchStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val refreshLock = remember { Mutex() }
    suspend fun refresh() = refreshLock.withLock {
        try {
            states = withContext(Dispatchers.IO) { Downloads.states(context) }
            loading = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the last known statuses and let the next poll retry.
        }
    }
    val repository = (context.applicationContext as app.harbor.android.HarborApp).repository
    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }
    LaunchedEffect(filter) { selected = emptySet() }
    fun deleteSelected() {
        val items = states.filter { it.item.downloadId in selected }.map { it.item }
        confirmDelete = false
        scope.launch {
            val removed = withContext(Dispatchers.IO) { items.filter { Downloads.remove(context, it) } }
            selected = selected - removed.map { it.downloadId }.toSet()
            if (removed.size != items.size) batchStatus = "Couldn't delete some downloads"
            refresh()
        }
    }
    if (confirmDelete && !app.harbor.android.perf.Perf.isTv) DeleteDownloadsSheet(states.filter { it.item.downloadId in selected }, { confirmDelete = false }, ::deleteSelected)
    else if (confirmDelete) app.harbor.android.ui.theme.AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete / cancel ${selected.size} downloads?") },
        text = { Text("Saved files will be deleted and active downloads will be cancelled.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = ::deleteSelected) { Text("Delete / cancel") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) { Text("Back") } },
    )
    // The system download manager has no callbacks for progress; read it every second.
    LaunchedEffect(context) { while (true) { refresh(); delay(1_000) } }
    val active = states.count { !it.finished && !it.failed }
    val saved = states.filter { it.finished }.sumOf { it.total }
    val shown = states.filter {
        when (filter) {
            DownloadFilter.All -> true
            DownloadFilter.Active -> !it.finished && !it.failed
            DownloadFilter.Saved -> it.finished
            DownloadFilter.Issues -> it.failed
        }
    }
    fun play(state: DownloadState) {
        scope.launch {
            val item = withContext(Dispatchers.IO) { runCatching { Downloads.playable(context, state.item) }.getOrNull() }
            if (item != null) onPlay(item) else refresh()
        }
    }
    fun remove(state: DownloadState) {
        scope.launch {
            if (!withContext(Dispatchers.IO) { Downloads.remove(context, state.item) }) batchStatus = "Couldn't delete the download"
            refresh()
        }
    }
    fun pause(state: DownloadState) {
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { if (state.held) Downloads.unpause(context, state.item.downloadId) else Downloads.pause(context, state.item.downloadId) } }
            refresh()
        }
    }
    fun retry(items: List<SavedDownload>) {
        retrying = true
        scope.launch {
            var done = 0
            items.forEach { item ->
                try {
                    withContext(Dispatchers.IO) { Downloads.retry(context, repository, item) }
                    done++
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The batch summary counts only completed retries.
                }
            }
            batchStatus = "$done of ${items.size} downloads restarted"
            retrying = false; selected = emptySet(); refresh()
        }
    }
    // Phones and tablets have their own page; the TV keeps this one.
    if (!app.harbor.android.perf.Perf.isTv) {
        DownloadsPage(
            states, loading, filter, { filter = it }, selecting, selected, retrying, batchStatus, onBack, onBrowse,
            onSelecting = { selecting = it; selected = emptySet() }, onSelect = { selected = it },
            onPlay = ::play, onDelete = ::remove, onRetry = ::retry, onPause = ::pause, onDeleteSelected = { confirmDelete = true },
        )
        return
    }
    // The remote starts on the page, as on the TV's other pages; it stayed in the menu.
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { first.requestFocus() } }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 110.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) } else Spacer(Modifier.width(8.dp))
                Column {
                    Text("Downloads", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(
                            app.harbor.android.i18n.I18n.tr(if (states.size == 1) "1 item" else "${states.size} items"),
                            active.takeIf { it > 0 }?.let { app.harbor.android.i18n.I18n.tr("$it downloading") },
                            saved.takeIf { it > 0 }?.let(::savedSize),
                        ).joinToString("  ·  "),
                        color = HarborColors.InkSubtle,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                items(DownloadFilter.entries) { f -> app.harbor.android.ui.tv.TvPill(f.label, f == filter, focus = if (f == DownloadFilter.All) first else null) { filter = f } }
            }
        }
        // Nothing to select until there is a download.
        if (states.isNotEmpty() || selecting) item(key = "batch-actions") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { app.harbor.android.ui.tv.TvPill(if (selecting) app.harbor.android.i18n.I18n.tr("Done") + " (${selected.size})" else "Select downloads", selecting, icon = if (selecting) Icons.Rounded.Check else null) { selecting = !selecting; selected = emptySet() } }
                if (selecting) {
                    item { app.harbor.android.ui.tv.TvPill("Select all shown", false) { selected = shown.map { it.item.downloadId }.toSet() } }
                    if (selected.isNotEmpty()) item {
                        app.harbor.android.ui.tv.TvPill("Select series", false) {
                            val shows = states.filter { it.item.downloadId in selected }.map { it.item.metaId }.toSet()
                            selected = shown.filter { it.item.metaId in shows }.map { it.item.downloadId }.toSet()
                        }
                    }
                    val failed = states.filter { it.failed && !it.item.deletePending && it.item.downloadId in selected }
                    if (retrying || failed.isNotEmpty()) item { app.harbor.android.ui.tv.TvPill(if (retrying) "Retrying…" else "Retry failed", false) { if (!retrying) retry(failed.map { it.item }) } }
                    if (selected.isNotEmpty() && !retrying) {
                        item { app.harbor.android.ui.tv.TvPill("Delete / cancel selected", false) { confirmDelete = true } }
                        item { app.harbor.android.ui.tv.TvPill("Clear selection", false) { selected = emptySet() } }
                    }
                }
            }
            batchStatus?.let { Text(it, color = HarborColors.InkMuted, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (loading) item { Text("Loading downloads…", color = HarborColors.InkMuted, modifier = Modifier.padding(16.dp)) }
        else if (shown.isEmpty()) item {
            EmptyState(
                "No downloads yet",
                "Press the download button on a source to save it for offline play. Direct and debrid links can be saved; torrents and live playlists can't.",
            )
        }
        items(shown, key = { it.item.downloadId }) { state ->
            DownloadRow(state, selecting = selecting, selected = state.item.downloadId in selected,
                onSelect = { toggle(state.item.downloadId) }, onPlay = { play(state) }, onDelete = { remove(state) }, onPause = { pause(state) })
        }
    }
}

/** "3 MB saved", in the app's language. */
internal fun savedSize(size: Long): String = app.harbor.android.i18n.I18n.tr("{size} saved").replace("{size}", bytes(size))

@Composable
private fun DownloadRow(state: DownloadState, selecting: Boolean, selected: Boolean, onSelect: () -> Unit, onPlay: () -> Unit, onDelete: () -> Unit, onPause: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = selecting || state.finished, onClick = if (selecting) onSelect else onPlay).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (selecting) androidx.compose.material3.Checkbox(checked = selected, onCheckedChange = { onSelect() })
        Box(Modifier.width(56.dp).aspectRatio(2f / 3f).glass(RoundedCornerShape(8.dp), HarborColors.Elevated)) {
            state.item.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            NameText(state.item.title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    state.finished -> app.harbor.android.i18n.I18n.tr("Saved") + "  ·  ${bytes(state.total)}"
                    state.failed -> state.issue ?: "Couldn't download"
                    state.paused -> state.issue ?: "Paused  ·  waiting for the network"
                    state.total > 0 -> "${bytes(state.done)} of ${bytes(state.total)}  ·  ${(state.progress * 100).toInt()}%"
                    state.done > 0 -> "${bytes(state.done)} downloaded"
                    else -> "Starting…"
                },
                color = if (state.failed) androidx.compose.ui.graphics.Color(0xFFF87171).onPage else HarborColors.InkMuted,
                fontSize = 13.sp,
            )
            if (!state.finished && !state.failed) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    color = HarborColors.Accent,
                    trackColor = HarborColors.Elevated,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                )
            }
        }
        if (state.finished && !selecting) {
            Box(Modifier.size(42.dp).solid(CircleShape, HarborColors.Solid).clickable(onClick = onPlay), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, "Play", tint = HarborColors.OnSolid, modifier = Modifier.size(24.dp))
            }
        }
        if (!selecting && !state.finished && !state.failed && state.item.downloadId < 0) IconButton(onClick = onPause) {
            Icon(if (state.held) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (state.held) "Resume" else "Pause", tint = HarborColors.InkSubtle)
        }
        if (!selecting) IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, if (state.finished) "Delete" else "Cancel", tint = HarborColors.InkSubtle) }
    }
}
