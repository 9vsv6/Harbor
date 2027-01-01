// A comic's Comic Vine button, and the sheet with its series and issues.
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.manga.ComicIssue
import app.harbor.android.data.manga.ComicVine
import app.harbor.android.data.manga.ComicVineAuth
import app.harbor.android.data.manga.ComicVolume
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaTrackerMatches
import app.harbor.android.data.manga.Metron
import app.harbor.android.data.manga.TrackerBusy
import app.harbor.android.data.manga.TrackerSignedOut
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.FormButton
import coil.compose.AsyncImage
import java.io.IOException

/** The series a title is on Comic Vine. */
internal class ComicVineLink(val auth: ComicVineAuth) {
    var volume by mutableStateOf<ComicVolume?>(null)

    /** Comic Vine was asked, so no [volume] means none was found. */
    var known by mutableStateOf(false)
}

/** [manga] is whether the title is a manga, null until that's known. Comic Vine counts a manga's books, so one isn't matched by itself. */
@Composable
internal fun rememberComicVine(title: String?, auth: ComicVineAuth?, manga: Boolean?): ComicVineLink? {
    val link = remember(title, auth?.key) { auth?.let(::ComicVineLink) } ?: return null
    LaunchedEffect(link, manga) {
        if (title.isNullOrBlank() || manga == null || link.known) return@LaunchedEffect
        try {
            val found = ComicVine.find(link.auth, title, guess = !manga)
            if (!link.known) link.volume = found
            link.known = true
        } catch (_: IOException) {
            // The button still opens the search.
        }
    }
    return link
}

/** [finished] is how many issues are read in Harbor. */
internal fun ComicVineLink.place(finished: Int, open: () -> Unit) = TrackerPlace(
    R.drawable.logo_comicvine, "Comic Vine",
    volume?.let { if (it.issues > 0) "Comic Vine · ${finished.coerceAtMost(it.issues)}/${it.issues}" else "Comic Vine" }, known, "Find on Comic Vine", open,
)

/** [finished] are the numbers of the issues read in Harbor, [listed] those the source has, which [onRead] opens. */
@Composable
internal fun ComicVineSheet(
    link: ComicVineLink, title: String, names: List<String>, finished: Set<String>, listed: Set<String>, onRead: (String) -> Unit, onClose: () -> Unit,
) {
    var searching by remember(link) { mutableStateOf(link.volume == null) }
    TrackerSheetFrame(R.drawable.logo_comicvine, "Comic Vine", title, true, onClose) {
        val volume = link.volume
        fun choose(picked: ComicVolume?) {
            MangaState.setTrackerMatch(ComicVine.KEY, title, picked?.id ?: MangaTrackerMatches.NONE)
            link.volume = picked
            link.known = true
        }
        if (searching || volume == null) {
            TrackerSearch(
                "Comic Vine", title, names, MangaState.trackerMatch(ComicVine.KEY, title) == MangaTrackerMatches.NONE, Modifier.weight(1f),
                search = { ComicVine.search(link.auth, it) },
                key = { it.id },
                chosen = volume?.id,
                onNone = { choose(null); onClose() },
                onPick = { choose(it); searching = false },
                noneLabel = "Not on Comic Vine",
            ) { VolumeText(it, Modifier.weight(1f)) }
        } else {
            VolumePage(link, volume, finished, listed, onRead, Modifier.weight(1f)) { searching = true }
        }
    }
}

/** "Batman", then "2016 · DC Comics · 151 issues". */
@Composable
private fun VolumeText(volume: ComicVolume, modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    AsyncImage(volume.cover, null, Modifier.width(46.dp).height(68.dp).glass(RoundedCornerShape(8.dp), HarborColors.Elevated), contentScale = ContentScale.Crop)
    Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NameText(volume.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val issues = I18n.tr(if (volume.issues == 1) "1 issue" else "${volume.issues} issues")
        NameText(listOfNotNull(volume.year?.toString(), volume.publisher, issues).joinToString(" · "), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VolumePage(link: ComicVineLink, volume: ComicVolume, finished: Set<String>, listed: Set<String>, onRead: (String) -> Unit, modifier: Modifier, onChange: () -> Unit) {
    var issues by remember(volume.id) { mutableStateOf<List<ComicIssue>?>(null) }
    var failed by remember(volume.id) { mutableStateOf<IOException?>(null) }
    var again by remember(volume.id) { mutableIntStateOf(0) }
    var more by remember(volume.id) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    fun has(numbers: Set<String>, issue: ComicIssue) = numbers.any { Metron.sameNumber(it, issue.number) }
    LaunchedEffect(volume.id, again) {
        failed = null
        try { issues = ComicVine.issues(link.auth, volume.id) } catch (e: IOException) { failed = e }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "series") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    VolumeText(volume, Modifier.weight(1f))
                    FormButton("Change", false, true, onClick = onChange)
                }
                volume.about?.let {
                    NameText(
                        it, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (more) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { more = !more },
                    )
                }
                volume.page?.let { page -> FormButton("Open on Comic Vine", false, true) { uri.openUri(page) } }
            }
        }
        val rows = issues
        when {
            rows != null -> {
                item(span = { GridItemSpan(maxLineSpan) }, key = "count") {
                    Text("${rows.count { has(finished, it) }} of ${rows.size} issues read in Harbor", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
                items(rows, key = { it.id }) { issue ->
                    val here = remember(listed, issue) { has(listed, issue) }
                    IssueCard(issue, remember(finished, issue) { has(finished, issue) }, here) { if (here) onRead(issue.number) else issue.page?.let(uri::openUri) }
                }
            }
            failed != null -> item(span = { GridItemSpan(maxLineSpan) }, key = "failed") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val why = when (failed) {
                        is TrackerSignedOut -> "Comic Vine didn't accept your key. Add it again in Settings."
                        is TrackerBusy -> "Comic Vine takes 200 requests an hour. Try again later."
                        else -> "Couldn't reach Comic Vine"
                    }
                    Text(why, color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    FormButton("Try again", false, true) { again++ }
                }
            }
            else -> item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.InkMuted, strokeWidth = 2.5.dp)
                }
            }
        }
    }
}

/** Opens the issue in the reader when the source has it ([here]), else its page on Comic Vine. */
@Composable
private fun IssueCard(issue: ComicIssue, read: Boolean, here: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.66f).glass(RoundedCornerShape(10.dp), HarborColors.Elevated)) {
            AsyncImage(issue.cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = if (here || read) 1f else 0.5f)
            if (read) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, I18n.tr("Read"), tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
            }
        }
        NameText("#${issue.number}", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        issue.name?.let { NameText(it, color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        issue.date?.let { NameText(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1) }
    }
}
