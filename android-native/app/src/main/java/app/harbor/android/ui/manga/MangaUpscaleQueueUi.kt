// Mirrors PC src/views/manga/manga-upscale-queue.tsx and src/views/manga/download-upscale-actions.tsx.
package app.harbor.android.ui.manga

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.material3.LinearProgressIndicator
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.upscale.MangaUpscaleQueue
import app.harbor.android.data.manga.upscale.RequestedUpscaleQuality
import app.harbor.android.ui.HarborColors

@Composable
fun MangaUpscaleQueuePanel(modifier: Modifier = Modifier) {
    val state by MangaUpscaleQueue.state.collectAsState()
    if (state.jobs.isEmpty()) return

    val unfinished = state.jobs.filter { it.status != "done" }
    val completed = state.jobs.filter { it.status == "done" }.reversed()

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)),
    ) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Upscaling queue", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${unfinished.size} remaining · ${completed.size} completed",
                    color = HarborColors.InkMuted,
                    fontSize = 12.sp,
                )
            }
            if (unfinished.isNotEmpty()) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HarborColors.Elevated)
                        .clickable { MangaUpscaleQueue.pauseAll(!state.paused) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        null,
                        tint = HarborColors.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(if (state.paused) "Resume" else "Pause", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            if (completed.isNotEmpty()) {
                Text(
                    "Clear",
                    color = HarborColors.InkSubtle,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { MangaUpscaleQueue.clearCompleted() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
        Text(
            "Reading takes priority. Background jobs run via WorkManager and survive closing the app.",
            color = HarborColors.InkSubtle,
            fontSize = 11.5.sp,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
        )

        (unfinished + completed).forEach { job ->
            val paused = job.status == "paused" || (state.paused && job.status != "done" && job.status != "failed")
            val statusLabel = when {
                paused -> "Paused"
                job.status == "running" -> "Upscaling"
                job.status == "failed" -> "Failed"
                job.status == "done" -> "Completed"
                else -> "Queued"
            }
            val modelLabel = when {
                job.status == "running" && job.currentModel != null ->
                    if (job.currentModel == "best") "MangaJaNai" else "Fast"
                job.modelCounts.fast > 0 && job.modelCounts.best > 0 -> "Mixed models"
                job.modelCounts.best > 0 -> "MangaJaNai"
                job.modelCounts.fast > 0 -> "Fast"
                else -> "Pending"
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft.copy(alpha = 0.45f)))
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            job.title ?: job.mangaId,
                            color = HarborColors.Ink,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val chText = job.chapter?.let { "Ch. $it" } ?: "Chapter"
                        val pageText = job.individualPage?.let { " · p${it.pageNumber}" }.orEmpty()
                        val progressText = if (job.total > 0) " · ${job.done}/${job.total}" else ""
                        Text(
                            "$chText$pageText · $modelLabel · $statusLabel$progressText",
                            color = HarborColors.InkMuted,
                            fontSize = 11.5.sp,
                        )
                        Text(
                            "Requested: ${job.requestedQuality.label}" +
                                if (job.modelCounts.fast + job.modelCounts.best > 0)
                                    " · Fast: ${job.modelCounts.fast} · MangaJaNai: ${job.modelCounts.best}"
                                else "",
                            color = HarborColors.InkSubtle,
                            fontSize = 11.sp,
                        )
                        job.error?.let { err ->
                            Text(err, color = Color(0xFFEF4444), fontSize = 11.5.sp)
                        }
                    }
                    when (job.status) {
                        "paused", "failed" -> {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).clickable { MangaUpscaleQueue.resumeJob(job.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (job.status == "failed") Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                                    "Resume",
                                    tint = HarborColors.Ink,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        "queued", "running" -> {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).clickable { MangaUpscaleQueue.pauseJob(job.id) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Pause, "Pause", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).clickable { MangaUpscaleQueue.removeJob(job.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Remove", tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp))
                    }
                }
                if (job.total > 0) {
                    LinearProgressIndicator(
                        progress = { (job.done.toFloat() / job.total.toFloat()).coerceIn(0f, 1f) },
                        color = HarborColors.Accent,
                        trackColor = HarborColors.Elevated,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                    )
                }
            }
        }
    }
}

@Composable
fun UpscaleQualityPickerButton(
    label: String,
    onPick: (RequestedUpscaleQuality) -> Unit,
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(HarborColors.Accent.copy(alpha = 0.16f))
                .border(1.dp, HarborColors.Accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
            Text(label, color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = HarborColors.Elevated,
        ) {
            RequestedUpscaleQuality.entries.forEach { q ->
                DropdownMenuItem(
                    text = {
                        val hint = when (q) {
                            RequestedUpscaleQuality.ADAPTIVE -> "Adaptive (MangaJaNai if ready, else Fast)"
                            RequestedUpscaleQuality.FAST -> "Fast 2x"
                            RequestedUpscaleQuality.BEST -> "MangaJaNai 2x (Best)"
                        }
                        Text(hint, color = HarborColors.Ink, fontSize = 13.sp)
                    },
                    onClick = {
                        expanded = false
                        onPick(q)
                        app.harbor.android.i18n.I18n.toast(context, "Added to upscaling queue", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}
