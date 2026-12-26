// A comic's Metron button, and the sheet to pick its series, see what's read there and rate it.
package app.harbor.android.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaTrackerMatches
import app.harbor.android.data.manga.Metron
import app.harbor.android.data.manga.MetronAuth
import app.harbor.android.data.manga.MetronProgress
import app.harbor.android.data.manga.MetronSeries
import app.harbor.android.data.manga.MetronSync
import app.harbor.android.data.manga.TrackerBusy
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.FormButton
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** The series a title is on Metron. */
internal class MetronLink(val auth: MetronAuth) {
    var series by mutableStateOf<MetronSeries?>(null)
    var read by mutableStateOf<Int?>(null)

    /** Metron answered, so no [series] means none was found. */
    var known by mutableStateOf(false)
}

@Composable
internal fun rememberMetron(title: String?, auth: MetronAuth?): MetronLink? {
    val link = remember(title, auth?.token) { auth?.let(::MetronLink) } ?: return null
    LaunchedEffect(link) {
        if (title.isNullOrBlank()) return@LaunchedEffect
        for (attempt in 1..3) try {
            if (!link.known) {
                val found = Metron.find(link.auth, title)
                if (!link.known) link.series = found
                link.known = true
            }
            link.series?.let { link.read = Metron.readCount(link.auth, it.id) }
            break
        } catch (busy: TrackerBusy) {
            if (busy.waitSeconds > 120) break
            delay(busy.waitSeconds * 1000L)
        } catch (_: IOException) {
            // The button still opens the search.
            break
        }
    }
    return link
}

/** "Metron · 12/50", or "Add to Metron". */
@Composable
internal fun MetronPill(link: MetronLink, onClick: () -> Unit) {
    val series = link.series
    val label = when {
        series != null -> link.read?.let { "Metron · $it/${series.issues}" } ?: "Metron"
        link.known -> I18n.with("Add to {name}", "Metron")
        else -> "Metron"
    }
    TrackerPill(R.drawable.logo_metron, "Metron", label, series != null, onClick)
}

/** [finished] are the numbers of the issues read in Harbor. */
@Composable
internal fun MetronSheet(link: MetronLink, title: String, names: List<String>, finished: Set<String>, onClose: () -> Unit) {
    var searching by remember(link) { mutableStateOf(link.series == null) }
    TrackerSheetFrame(R.drawable.logo_metron, "Metron", title, searching, onClose) {
        val series = link.series
        val scope = rememberCoroutineScope()
        var pictures by remember { mutableStateOf<Job?>(null) }
        fun choose(picked: MetronSeries?) {
            // Issues still waiting were meant for the series it had.
            if (picked?.id != link.series?.id) MetronSync.forget(link.auth, title)
            MangaState.setTrackerMatch(Metron.KEY, title, picked?.id ?: MangaTrackerMatches.NONE)
            if (picked?.id != link.series?.id) link.read = null
            link.series = picked
            link.known = true
        }
        if (searching || series == null) {
            TrackerSearch(
                "Metron", title, names, MangaState.trackerMatch(Metron.KEY, title) == MangaTrackerMatches.NONE, Modifier.weight(1f),
                search = { typed ->
                    pictures?.cancel()
                    Metron.search(link.auth, typed).also { hits ->
                        // The names show at once; a list without its pictures is still a list.
                        pictures = scope.launch { try { Metron.findCovers(link.auth, typed, hits) } catch (_: IOException) { } }
                    }
                },
                key = { it.id },
                chosen = series?.id,
                onNone = { choose(null); onClose() },
                onPick = { choose(it); searching = false },
            ) { SeriesText(it, Modifier.weight(1f)) }
        } else {
            MetronSeriesPage(link, series, title, finished) { searching = true }
        }
    }
}

/** "Batman", then "2016 · DC Comics · 151 issues · Ongoing Series". */
@Composable
private fun SeriesText(series: MetronSeries, modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    val covers by Metron.covers.collectAsState()
    AsyncImage(covers[series.id], null, Modifier.width(46.dp).height(65.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated), contentScale = ContentScale.Crop)
    SeriesWords(series, Modifier.weight(1f))
}

@Composable
private fun SeriesWords(series: MetronSeries, modifier: Modifier) = Column(modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    NameText(series.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    val issues = I18n.tr(if (series.issues == 1) "1 issue" else "${series.issues} issues")
    Text(listOfNotNull(series.year?.toString(), series.publisher, issues, series.type).joinToString(" · "), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun MetronSeriesPage(link: MetronLink, series: MetronSeries, title: String, finished: Set<String>, onChange: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pending by MetronSync.pending.collectAsState()
    val waiting = pending.count { it.account == link.auth.account && it.title.equals(title, ignoreCase = true) }
    var progress by remember(series.id) { mutableStateOf<MetronProgress?>(null) }
    var failed by remember(series.id) { mutableStateOf(false) }
    var again by remember(series.id) { mutableIntStateOf(0) }
    var confirming by remember(series.id) { mutableStateOf(false) }
    // Once everything waiting has gone, what Metron says is asked anew.
    LaunchedEffect(series.id, again, waiting == 0) {
        failed = false
        while (true) try {
            val now = Metron.progress(link.auth, series.id)
            progress = now
            link.read = now.read.size
            break
        } catch (busy: TrackerBusy) {
            if (busy.waitSeconds > 120) { failed = true; break }
            delay(busy.waitSeconds * 1000L)
        } catch (_: IOException) {
            failed = true
            break
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SeriesText(series, Modifier.weight(1f))
            FormButton("Change", false, true, onClick = onChange)
        }
        val now = progress
        when {
            now != null -> {
                val total = maxOf(now.issues.size, now.read.size)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${now.read.size} of $total issues read", color = HarborColors.Ink, fontSize = 14.5.sp)
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(HarborColors.Elevated)) {
                        if (total > 0) Box(Modifier.fillMaxWidth(now.read.size.toFloat() / total).fillMaxHeight().clip(CircleShape).background(HarborColors.Accent))
                    }
                }
                now.read.maxByOrNull { it.number.toDoubleOrNull() ?: -1.0 }?.let { last ->
                    var stars by remember(last.itemId, last.rating) { mutableIntStateOf(last.rating ?: 0) }
                    var refused by remember(last.itemId) { mutableStateOf(false) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Rate issue #${last.number}", color = HarborColors.Ink, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
                            for (n in 1..5) Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable {
                                    val before = stars
                                    stars = n
                                    refused = false
                                    scope.launch {
                                        try {
                                            Metron.rate(link.auth, last.itemId, n)
                                        } catch (_: IOException) {
                                            stars = before
                                            refused = true
                                        }
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(if (n <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, "$n/5", tint = if (n <= stars) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(26.dp)) }
                        }
                        if (refused) Text("Couldn't reach Metron", color = Color(0xFFEF4444), fontSize = 13.5.sp)
                    }
                }
                val missing = remember(now, finished) {
                    now.issues.filter { issue -> now.read.none { it.issueId == issue.id } && finished.any { Metron.sameNumber(it, issue.number) } }
                }
                when {
                    waiting > 0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                        Column {
                            Text("Sending to Metron. $waiting left", color = HarborColors.Ink, fontSize = 14.sp)
                            Text("Metron takes 20 a minute. You can close this.", color = HarborColors.InkMuted, fontSize = 13.sp)
                        }
                    }
                    missing.isEmpty() -> Unit
                    !confirming -> FormButton(if (missing.size == 1) "Mark 1 earlier issue read" else "Mark ${missing.size} earlier issues read", false, true) { confirming = true }
                    else -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("You read these in Harbor. Marking them read also adds them to your Metron collection.", color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 20.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                            FormButton("Cancel", false, true) { confirming = false }
                            FormButton("Mark as read", true, true) {
                                confirming = false
                                MetronSync.markAll(link.auth, title, missing)
                            }
                        }
                    }
                }
            }
            failed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Couldn't reach Metron", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                FormButton("Try again", false, true) { again++ }
            }
            else -> CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.InkMuted, strokeWidth = 2.5.dp)
        }
    }
}
