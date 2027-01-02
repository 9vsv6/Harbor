// A manga's AniList and MyAnimeList buttons, and the sheet to pick its entry by hand (PC reader-match-picker.tsx).
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SyncDisabled
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.TrackerSettings
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaTracker
import app.harbor.android.data.manga.MangaTrackerHit
import app.harbor.android.data.manga.MangaTrackerMatches
import app.harbor.android.data.manga.TrackerBusy
import app.harbor.android.data.manga.TrackerSignedOut
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.TRACKER_TYPING_PAUSE
import app.harbor.android.ui.live.FormButton
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import app.harbor.android.ui.theme.solid

/** One signed-in tracker and the entry this manga has there. */
internal class TrackerLink(val tracker: MangaTracker, val auth: TrackerAuth) {
    var hit by mutableStateOf<MangaTrackerHit?>(null)

    /** The tracker answered, so no [hit] means it has none. */
    var known by mutableStateOf(false)
}

/** A link for each tracker signed in, filled in once it answers. Empty when none is. */
@Composable
internal fun rememberMangaTracking(title: String?, trackers: TrackerSettings): List<TrackerLink> {
    val links = remember(title, trackers.anilist?.accessToken, trackers.mal?.accessToken) {
        MangaTracker.entries.mapNotNull { tracker -> tracker.auth(trackers)?.let { TrackerLink(tracker, it) } }
    }
    LaunchedEffect(links) {
        if (title.isNullOrBlank()) return@LaunchedEffect
        links.forEach { link ->
            launch {
                for (attempt in 1..3) try {
                    val found = MangaTrackerMatches.find(link.tracker, link.auth, title)
                    // One picked by hand while this was looking stays.
                    if (!link.known) link.hit = found
                    link.known = true
                    break
                } catch (busy: TrackerBusy) {
                    delay(busy.waitSeconds * 1000L)
                    if (link.known) break
                } catch (_: IOException) {
                    // The button still opens the search.
                    break
                }
            }
        }
    }
    return links
}

private val MangaTracker.logo: Int get() = if (this == MangaTracker.ANILIST) R.drawable.logo_anilist else R.drawable.logo_mal

@Composable
private fun TrackerLogo(logo: Int, label: String, size: Dp) =
    Image(painterResource(logo), label, Modifier.size(size).clip(RoundedCornerShape(size / 5)))

/** A tracker on the manga page. [detail] is where you are there ("Reading · Ch. 10/112"), null when the title isn't on it, or until it has answered ([known]). */
internal class TrackerPlace(val logo: Int, val name: String, val detail: String?, val known: Boolean, val add: String, val open: () -> Unit)

internal fun TrackerLink.place(open: () -> Unit): TrackerPlace {
    val entry = hit?.item?.takeIf { it.status.isNotBlank() }
    return TrackerPlace(
        tracker.logo, tracker.label,
        entry?.let { e ->
            val status = tracker.statuses.firstOrNull { it.first == e.status }?.second ?: e.status
            I18n.tr(status) + " · " + I18n.tr("Ch.") + " ${e.progress}" + (e.totalChapters?.let { "/$it" } ?: "")
        },
        known, I18n.with("Add to {name}", tracker.label), open,
    )
}

/** Every tracker in one button: where you are on the first that has the title, or their logos. */
@Composable
internal fun TrackersButton(places: List<TrackerPlace>, modifier: Modifier = Modifier) {
    var choosing by remember { mutableStateOf(false) }
    val on = places.firstOrNull { it.detail != null }
    val only = places.singleOrNull()
    Row(
        modifier.height(MANGA_ACTION).clip(CircleShape).background(if (on != null) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Elevated)
            .border(1.dp, if (on != null) HarborColors.Accent.copy(alpha = 0.45f) else HarborColors.EdgeSoft, CircleShape)
            .clickable { if (only != null) only.open() else choosing = true }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (on?.let(::listOf) ?: places).forEach { TrackerLogo(it.logo, it.name, 19.dp) }
        }
        val ink = if (on != null) HarborColors.Accent else HarborColors.Ink
        Text(on?.detail ?: only?.let { if (it.known) it.add else it.name } ?: "Trackers", color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    }
    if (choosing) app.harbor.android.ui.profile.ProfileModal("Trackers", { choosing = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            places.forEach { place ->
                Row(
                    Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp), HarborColors.Elevated).clickable { choosing = false; place.open() }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TrackerLogo(place.logo, place.name, 30.dp)
                    Column(Modifier.weight(1f)) {
                        NameText(place.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(place.detail ?: if (place.known) "Not added" else "No answer yet", color = if (place.detail != null) HarborColors.Accent else HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    app.harbor.android.i18n.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** The entry's status and chapter, or the search to pick it. [names] are the manga's other names, to search by with a tap. */
@Composable
internal fun TrackerSheet(link: TrackerLink, title: String, names: List<String>, onClose: () -> Unit) {
    var searching by remember(link) { mutableStateOf(link.hit == null) }
    TrackerSheetFrame(link.tracker.logo, link.tracker.label, title, searching, onClose) {
        val hit = link.hit
        if (searching || hit == null) {
            TrackerSearch(
                link.tracker.label, title, names, MangaState.trackerMatch(link.tracker, title) == MangaTrackerMatches.NONE, Modifier.weight(1f),
                search = { MangaTrackerMatches.search(link.tracker, link.auth, it) },
                key = { it.item.mediaId },
                chosen = link.hit?.item?.mediaId,
                onNone = {
                    MangaState.setTrackerMatch(link.tracker, title, MangaTrackerMatches.NONE)
                    link.hit = null
                    link.known = true
                    onClose()
                },
                onPick = { picked ->
                    MangaState.setTrackerMatch(link.tracker, title, picked.item.mediaId)
                    link.hit = picked
                    link.known = true
                    searching = false
                },
            ) { HitText(it, 46.dp, 1, Modifier.weight(1f)) }
        } else {
            TrackerEntry(link, hit, onChange = { searching = true }, onClose)
        }
    }
}

/** The sheet every tracker opens: its logo and name, the title, then [content]; tall while searching. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackerSheetFrame(logo: Int, tracker: String, title: String, tall: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().then(if (tall) Modifier.fillMaxHeight(0.88f) else Modifier).imePadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrackerLogo(logo, tracker, 30.dp)
                Column(Modifier.weight(1f)) {
                    Text(tracker, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    NameText(title, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            content()
        }
    }
}

/** Finds the entry by hand. [none] is whether the title was set not to sync, [chosen] the [key] of the entry it has. */
@Composable
internal fun <T : Any> TrackerSearch(
    tracker: String, title: String, names: List<String>, none: Boolean, modifier: Modifier,
    search: suspend (String) -> List<T>, key: (T) -> Any, chosen: Any?, onNone: () -> Unit, onPick: (T) -> Unit, noneLabel: String = "Don't sync this manga", row: @Composable RowScope.(T) -> Unit,
) {
    var query by remember { mutableStateOf(title) }
    var hits by remember { mutableStateOf<List<T>?>(null) }
    var failed by remember { mutableStateOf<IOException?>(null) }
    // Seconds until a busy tracker is asked again; 0 while it isn't busy.
    var wait by remember { mutableIntStateOf(0) }
    var again by remember { mutableIntStateOf(0) }
    // What was searched last. Its results stay until typing stops, and the same words aren't searched twice.
    var asked by remember { mutableStateOf(title.trim()) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun ask(name: String) { query = name; asked = name.trim() }
    LaunchedEffect(query) {
        if (query.trim() == asked) return@LaunchedEffect
        delay(TRACKER_TYPING_PAUSE)
        asked = query.trim()
    }
    LaunchedEffect(asked, again) {
        failed = null
        wait = 0
        hits = if (asked.isEmpty()) emptyList() else null
        while (hits == null && failed == null) try {
            hits = search(asked)
        } catch (busy: TrackerBusy) {
            wait = busy.waitSeconds
            while (wait > 0) { delay(1000); wait-- }
        } catch (e: IOException) {
            failed = e
        }
    }
    val others = remember(names) { names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(12) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search by another name", color = HarborColors.InkSubtle, fontSize = 14.5.sp, maxLines = 1)
                BasicTextField(
                    query, { query = it }, singleLine = true, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.5.sp),
                    cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); ask(query) }),
                )
            }
            if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp).clickable { ask("") })
        }
        if (others.size > 1) LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(others) { name -> Choice(name, name == query) { ask(name) } }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp)) {
            val found = hits
            when {
                failed is TrackerSignedOut -> item {
                    Text("$tracker signed you out. Sign in again in Settings.", color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp))
                }
                failed != null -> item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Couldn't reach $tracker", color = HarborColors.InkMuted, fontSize = 14.sp)
                        FormButton("Try again", false, true) { again++ }
                    }
                }
                found == null -> item {
                    Column(Modifier.fillMaxWidth().height(140.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = HarborColors.InkMuted, strokeWidth = 2.5.dp)
                        if (wait > 0) Text("$tracker is busy. Trying again in ${wait}s", color = HarborColors.InkMuted, fontSize = 14.sp)
                    }
                }
                found.isEmpty() -> item {
                    Text(if (asked.isEmpty()) "Search by another name" else "No matches", color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp))
                }
                else -> items(found, key = key) { hit ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(hit) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        row(hit)
                        if (key(hit) == chosen) Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                    }
                }
            }
            item {
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).clickable(onClick = onNone).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.SyncDisabled, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                    Text(noneLabel, color = HarborColors.Ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (none) Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** Cover, name, its other name, and "Manhua · 2021 · 112 ch.". */
@Composable
private fun HitText(hit: MangaTrackerHit, width: Dp, lines: Int, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        AsyncImage(hit.item.cover, null, Modifier.width(width).height(width * 1.42f).glass(RoundedCornerShape(8.dp), HarborColors.Elevated), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(hit.item.title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = lines + 1, overflow = TextOverflow.Ellipsis)
            hit.names.firstOrNull { it != hit.item.title }?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = lines, overflow = TextOverflow.Ellipsis) }
            val facts = listOfNotNull(hit.format?.let(I18n::tr), hit.item.year?.toString(), hit.item.totalChapters?.let { I18n.tr("Ch.") + " $it" })
            Text(facts.joinToString(" · "), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun Choice(label: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.solid(CircleShape, if (on) HarborColors.Solid else HarborColors.Elevated).border(1.dp, if (on) HarborColors.Solid else HarborColors.EdgeSoft, CircleShape)
        .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 9.dp),
) { Text(label, color = if (on) HarborColors.OnSolid else HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerEntry(link: TrackerLink, hit: MangaTrackerHit, onChange: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val entry = hit.item
    val statuses = link.tracker.statuses
    var status by remember(hit) { mutableStateOf(entry.status.ifBlank { statuses.first().first }) }
    var chapter by remember(hit) { mutableStateOf("${entry.progress}") }
    var saving by remember(hit) { mutableStateOf(false) }
    var failed by remember(hit) { mutableStateOf(false) }
    val last = entry.totalChapters ?: 99_999
    fun step(by: Int) { chapter = "${((chapter.toIntOrNull() ?: 0) + by).coerceIn(0, last)}" }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HitText(hit, 62.dp, 1, Modifier.weight(1f))
            FormButton("Change", false, !saving, onClick = onChange)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            statuses.forEach { (key, label) -> Choice(label, key == status) { status = key; if (label == "Completed") entry.totalChapters?.let { chapter = "$it" } } }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chapters read", color = HarborColors.Ink, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
            StepButton(Icons.Rounded.Remove, "Less") { step(-1) }
            Row(Modifier.height(42.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    chapter, { new -> if (new.length <= 5 && new.all { it in '0'..'9' }) chapter = if ((new.toIntOrNull() ?: 0) > last) "$last" else new },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.width(46.dp),
                )
                entry.totalChapters?.let { Text("/ $it", color = HarborColors.InkSubtle, fontSize = 14.sp) }
            }
            StepButton(Icons.Rounded.Add, "More") { step(1) }
        }
        if (failed) Text("Couldn't reach ${link.tracker.label}", color = Color(0xFFEF4444), fontSize = 13.5.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            FormButton("Cancel", false, true, onClick = onClose)
            FormButton("Save", true, !saving) {
                val progress = chapter.toIntOrNull() ?: 0
                saving = true
                failed = false
                scope.launch {
                    if (link.tracker.save(link.auth, entry.mediaId, status, progress)) {
                        link.hit = hit.copy(item = entry.copy(status = status, progress = progress))
                        onClose()
                    } else {
                        failed = true
                        saving = false
                    }
                }
            }
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit) = Box(
    Modifier.size(42.dp).glass(CircleShape, HarborColors.Elevated).clickable(onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, I18n.tr(label), tint = HarborColors.Ink, modifier = Modifier.size(20.dp)) }
