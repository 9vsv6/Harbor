package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.DownloadState
import app.harbor.android.data.SavedDownload
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Red get() = Color(0xFFF87171).onPage
private val EPISODE = Regex("""\s*·?\s*(S\d+\s?·?\s?E\d+.*)$""")

/** A title on its own, or a show's episodes together (views/downloads.tsx buildGroups). */
private class DownloadGroup(val key: String, val title: String, val poster: String?, val items: List<DownloadState>)

private fun groups(states: List<DownloadState>): List<DownloadGroup> =
    states.groupBy { if (it.item.type == "movie") "d${it.item.downloadId}" else "m${it.item.metaId}" }.map { (key, items) ->
        val first = items.first().item
        DownloadGroup(
            key, if (items.size > 1) first.title.replace(EPISODE, "").ifBlank { first.title } else first.title, items.firstNotNullOfOrNull { it.item.poster },
            if (items.size > 1) items.sortedWith(compareBy({ it.item.videoId.split(':').getOrNull(1)?.toIntOrNull() ?: 0 }, { it.item.videoId.substringAfterLast(':').toIntOrNull() ?: 0 })) else items,
        )
    }

/** The Downloads page on phones and tablets, in the settings pages' card style. */
@Composable
internal fun DownloadsPage(
    states: List<DownloadState>,
    loading: Boolean,
    filter: DownloadFilter,
    onFilter: (DownloadFilter) -> Unit,
    selecting: Boolean,
    selected: Set<Long>,
    retrying: Boolean,
    status: String?,
    onBack: (() -> Unit)?,
    onBrowse: () -> Unit,
    onSelecting: (Boolean) -> Unit,
    onSelect: (Set<Long>) -> Unit,
    onPlay: (DownloadState) -> Unit,
    onDelete: (DownloadState) -> Unit,
    onRetry: (List<SavedDownload>) -> Unit,
    /** Pauses it, or starts it again. */
    onPause: (DownloadState) -> Unit,
    onDeleteSelected: () -> Unit,
) {
    val counts = mapOf(
        DownloadFilter.All to states.size,
        DownloadFilter.Active to states.count { !it.finished && !it.failed },
        DownloadFilter.Saved to states.count { it.finished },
        DownloadFilter.Issues to states.count { it.failed },
    )
    // A filter whose last download has gone falls back to All, as PC's.
    val active = if (counts.getValue(filter) == 0) DownloadFilter.All else filter
    val shown = states.filter {
        when (active) {
            DownloadFilter.All -> true
            DownloadFilter.Active -> !it.finished && !it.failed
            DownloadFilter.Saved -> it.finished
            DownloadFilter.Issues -> it.failed
        }
    }
    // On tablets the app's search bar sits over the header's end, so Select goes with the filters.
    val tablet = tabletLayout()
    val savedBytes = states.filter { it.finished }.sumOf { it.total }
    LazyColumn(
        Modifier.fillMaxSize().harborPage().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                Column(Modifier.weight(1f)) {
                    Text("Downloads", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                    Text(
                        if (states.isEmpty()) "Saved movies and episodes for offline use"
                        else listOfNotNull(
                            app.harbor.android.i18n.I18n.tr(if (states.size == 1) "1 item" else "${states.size} items"),
                            counts.getValue(DownloadFilter.Active).takeIf { it > 0 }?.let { app.harbor.android.i18n.I18n.tr("$it downloading") },
                        ).joinToString("  ·  "),
                        color = HarborColors.InkSubtle, fontSize = 13.5.sp,
                    )
                }
                if (states.isNotEmpty() && !selecting && !tablet) PagePill("Select", false) { onSelecting(true) }
            }
        }
        if (states.isNotEmpty()) {
            item(key = "storage") { StorageCard(savedBytes) }
            item(key = "filters") {
                LazyRow(Modifier.bleed(16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DownloadFilter.entries.filter { it == DownloadFilter.All || counts.getValue(it) > 0 }) { f -> PagePill(f.label, f == active, counts.getValue(f)) { onFilter(f) } }
                    if (!selecting && tablet) item { PagePill("Select", false) { onSelecting(true) } }
                }
            }
        }
        if (selecting) item(key = "selection") { SelectionBar(states, shown, selected, retrying, onSelecting, onSelect, onRetry, onDeleteSelected) }
        status?.let { item(key = "status") { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp) } }
        if (loading) item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp)) }
        } else if (states.isEmpty()) item(key = "empty") {
            Box(Modifier.padding(top = 10.dp)) {
                LibraryEmpty(
                    "No downloads yet",
                    "Tap the download button on a source to save it for offline play. Direct and debrid links can be saved; torrents and live playlists can't.",
                    Icons.Rounded.Download,
                ) { HButton(onClick = onBrowse) { Text("Find something to watch") } }
            }
        }
        items(groups(shown), key = { it.key }) { group ->
            val row: @Composable (DownloadState, Boolean) -> Unit = { state, inShow ->
                val id = state.item.downloadId
                DownloadItemRow(
                    state, inShow, selecting, id in selected, retrying, onSelect = { onSelect(if (id in selected) selected - id else selected + id) },
                    onPlay = { onPlay(state) }, onDelete = { onDelete(state) }, onRetry = { onRetry(listOf(state.item)) }, onPause = { onPause(state) },
                )
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))) {
                if (group.items.size > 1) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        DownloadPoster(group.poster, group.title)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(group.title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val size = group.items.filter { it.finished }.sumOf { it.total }
                            Text(listOfNotNull(app.harbor.android.i18n.I18n.tr("${group.items.size} episodes"), size.takeIf { it > 0 }?.let(::savedSize)).joinToString("  ·  "), color = HarborColors.InkMuted, fontSize = 13.5.sp)
                        }
                    }
                    group.items.forEach { state ->
                        Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                        row(state, true)
                    }
                } else row(group.items.first(), false)
            }
        }
    }
}

/** What the downloads take up, against what's left on the device. */
@Composable
private fun StorageCard(saved: Long) {
    val context = LocalContext.current
    val free by produceState<Long?>(null, saved) { value = withContext(Dispatchers.IO) { runCatching { StatFs(context.filesDir.path).availableBytes }.getOrNull() } }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(savedSize(saved), color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            free?.let { Text("${bytes(it)} free", color = HarborColors.InkMuted, fontSize = 14.sp) }
        }
        val share = free?.let { saved.toFloat() / (saved + it).coerceAtLeast(1) } ?: 0f
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(HarborColors.Raised)) {
            if (saved > 0) Box(Modifier.fillMaxWidth(share.coerceIn(0.015f, 1f)).height(6.dp).clip(CircleShape).background(HarborColors.Accent))
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SelectionBar(
    states: List<DownloadState>, shown: List<DownloadState>, selected: Set<Long>, retrying: Boolean,
    onSelecting: (Boolean) -> Unit, onSelect: (Set<Long>) -> Unit, onRetry: (List<SavedDownload>) -> Unit, onDelete: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${selected.size} selected", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { onSelecting(false) }) { Icon(Icons.Rounded.Close, "Done", tint = HarborColors.InkMuted) }
        }
        val failed = states.filter { it.failed && !it.item.deletePending && it.item.downloadId in selected }.map { it.item }
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ids = shown.map { it.item.downloadId }.toSet()
            if (selected.containsAll(ids) && ids.isNotEmpty()) HGhostButton(onClick = { onSelect(emptySet()) }) { Text("Clear") }
            else HGhostButton(onClick = { onSelect(ids) }) { Text("Select all") }
            // Only when there's more of a chosen show to add.
            val shows = states.filter { it.item.downloadId in selected && it.item.type != "movie" }.map { it.item.metaId }.toSet()
            val rest = shown.filter { it.item.metaId in shows }.map { it.item.downloadId }.toSet() - selected
            if (rest.isNotEmpty()) HGhostButton(onClick = { onSelect(selected + rest) }) { Text("Select series") }
            if (failed.isNotEmpty()) HGhostButton(onClick = { onRetry(failed) }, enabled = !retrying) { Text(if (retrying) "Retrying…" else "Retry failed") }
            HGhostButton(onClick = onDelete, enabled = selected.isNotEmpty() && !retrying) { Text("Delete", color = Red) }
        }
    }
}

/** Asks before the chosen downloads go: what they are, and the space that comes back. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteDownloadsSheet(chosen: List<DownloadState>, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val saved = chosen.filter { it.finished }
    val running = chosen.count { !it.finished && !it.failed }
    // Nothing finished or failed among them: they are only being stopped.
    val stopping = chosen.isNotEmpty() && running == chosen.size
    val many = chosen.size != 1
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HarborColors.Surface,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Red.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(if (stopping) Icons.Rounded.Close else Icons.Rounded.Delete, null, tint = Red, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (stopping) (if (many) "Stop ${chosen.size} downloads?" else "Stop this download?") else if (many) "Delete ${chosen.size} downloads?" else "Delete this download?",
                        color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        when {
                            stopping -> "What has downloaded so far is removed."
                            saved.isEmpty() -> "You can download it again later."
                            running > 0 -> "Frees ${bytes(saved.sumOf { it.total })}. Unfinished downloads stop."
                            else -> "Frees ${bytes(saved.sumOf { it.total })} on this device."
                        },
                        color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp,
                    )
                }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(horizontal = 14.dp, vertical = 6.dp)) {
                chosen.take(4).forEach { state ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NameText(state.item.title, color = HarborColors.Ink, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            if (state.finished) bytes(state.total) else if (state.failed) "Failed" else "${(state.progress * 100).toInt()}%",
                            color = HarborColors.InkMuted, fontSize = 13.5.sp,
                        )
                    }
                }
                if (chosen.size > 4) Text("and ${chosen.size - 4} more", color = HarborColors.InkSubtle, fontSize = 13.5.sp, modifier = Modifier.padding(vertical = 8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HGhostButton(onClick = onDismiss, Modifier.weight(1f)) { Text("Keep") }
                HDangerButton(onClick = onDelete, Modifier.weight(1f)) { Text(if (stopping) "Stop" else "Delete") }
            }
        }
    }
}

@Composable
private fun DownloadPoster(poster: String?, title: String) {
    Box(Modifier.width(58.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
        Text(title.take(1).uppercase(), color = HarborColors.InkSubtle, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun DownloadItemRow(
    state: DownloadState, inShow: Boolean, selecting: Boolean, selected: Boolean, retrying: Boolean,
    onSelect: () -> Unit, onPlay: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit, onPause: () -> Unit,
) {
    val item = state.item
    Row(
        Modifier.fillMaxWidth().clickable(enabled = selecting || state.finished, onClick = if (selecting) onSelect else onPlay).padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Box(Modifier.padding(end = 14.dp)) { ChoiceMark(selected) }
        if (!inShow) Box(Modifier.padding(end = 14.dp)) { DownloadPoster(item.poster, item.title) }
        Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val name = if (inShow) EPISODE.find(item.title)?.groupValues?.get(1) ?: item.title else item.title
            NameText(name, color = HarborColors.Ink, fontSize = if (inShow) 15.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    state.finished -> app.harbor.android.i18n.I18n.tr("Saved") + "  ·  ${bytes(state.total)}"
                    state.failed -> state.issue ?: "Couldn't download"
                    state.paused -> state.issue ?: "Paused  ·  waiting for the network"
                    state.total > 0 -> "${bytes(state.done)} of ${bytes(state.total)}  ·  ${(state.progress * 100).toInt()}%"
                    state.done > 0 -> "${bytes(state.done)} downloaded"
                    else -> "Starting…"
                },
                color = if (state.failed) Red else HarborColors.InkMuted, fontSize = 13.5.sp,
            )
            if (!state.finished && !state.failed) LinearProgressIndicator(
                progress = { state.progress }, color = if (state.paused) HarborColors.InkSubtle else HarborColors.Accent, trackColor = HarborColors.Raised,
                drawStopIndicator = {}, modifier = Modifier.padding(top = 3.dp).fillMaxWidth().height(5.dp).clip(CircleShape),
            )
        }
        if (!selecting) {
            if (state.finished) Box(Modifier.size(40.dp).clip(CircleShape).background(HarborColors.Ink).clickable(onClick = onPlay), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, "Play", tint = HarborColors.Canvas, modifier = Modifier.size(23.dp))
            }
            if (state.failed && !item.deletePending) IconButton(onClick = onRetry, enabled = !retrying) { Icon(Icons.Rounded.Refresh, "Retry", tint = HarborColors.Ink) }
            if (!state.finished && !state.failed && item.downloadId < 0) IconButton(onClick = onPause) {
                Icon(if (state.held) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (state.held) "Resume" else "Pause", tint = HarborColors.Ink)
            }
            IconButton(onClick = onDelete) {
                Icon(if (state.finished || state.failed) Icons.Rounded.Delete else Icons.Rounded.Close, if (state.finished) "Delete" else "Cancel", tint = HarborColors.InkSubtle)
            }
        }
    }
}
