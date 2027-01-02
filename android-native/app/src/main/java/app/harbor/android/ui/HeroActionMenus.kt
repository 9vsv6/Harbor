package app.harbor.android.ui

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.glass
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.harbor.android.data.*
import app.harbor.android.R
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

internal val HeroActionDanger = androidx.compose.ui.graphics.Color(0xFFEF4444)

internal fun heroText(template: String, vararg values: Pair<String, String>): String =
    values.fold(I18n.tr(template)) { text, (key, value) -> text.replace("{$key}", value) }

internal fun heroSummary(outcomes: List<HeroActionOutcome>): String {
    val updated = outcomes.filter { it.reason == null }.joinToString(", ") { I18n.tr(it.provider) }
    return buildList {
        if (updated.isNotEmpty()) add(heroText("Updated: {providers}.", "providers" to updated))
        outcomes.filter { it.reason != null }.forEach { add("${I18n.tr(it.provider)}: ${I18n.tr(it.reason!!)}") }
        if (isEmpty()) add(I18n.tr("No changes were made."))
    }.joinToString(" · ")
}

/** PC's border-edge: the soft edge colour at 55%. */
internal val HeroMenuEdge get() = androidx.compose.ui.graphics.lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.34f).copy(alpha = 0.549f)

/**
 * PC's hero "⋯" menu (hero-action-overflow.tsx): 224 wide, elevated, 12dp corners, a 1dp edge,
 * rows of 36dp with a 14dp icon; the active row in the accent colour.
 */
@Composable
internal fun HeroOverflowMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded, onDismiss, Modifier.width(272.dp).padding(horizontal = 4.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), containerColor = HarborColors.Elevated,
        tonalElevation = 0.dp, shadowElevation = 18.dp, border = androidx.compose.foundation.BorderStroke(1.dp, HeroMenuEdge),
        content = content,
    )
}

internal class HeroQuickAction(val label: String, val description: String, val icon: androidx.compose.ui.graphics.painter.Painter, val on: Boolean = false, val onClick: () -> Unit)

/** The title page's ⋯ menu, in the shape of Save's: a line of round buttons over rows with their icon in a tile. */
@Composable
internal fun HeroMoreMenu(expanded: Boolean, onDismiss: () -> Unit, quick: List<HeroQuickAction>, rows: List<HeroQuickAction>) {
    DropdownMenu(
        expanded, onDismiss, Modifier.width(280.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), containerColor = HarborColors.Raised,
        tonalElevation = 0.dp, shadowElevation = 24.dp, border = androidx.compose.foundation.BorderStroke(1.dp, HeroMenuEdge),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            quick.forEach { action ->
                Column(
                    Modifier.weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .semantics(mergeDescendants = true) { contentDescription = I18n.tr(action.description); selected = action.on }
                        .clickable(onClick = action.onClick).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val tint = if (action.on) HarborColors.Accent else HarborColors.Ink
                    Box(Modifier.size(46.dp).clip(CircleShape).background(tint.copy(alpha = if (action.on) 0.2f else 0.1f)), contentAlignment = Alignment.Center) {
                        Icon(action.icon, null, tint = tint, modifier = Modifier.size(21.dp))
                    }
                    Text(action.label, color = if (action.on) HarborColors.Accent else HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        if (rows.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
        rows.forEach { action ->
            Row(
                Modifier.fillMaxWidth().clickable(onClick = action.onClick).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(32.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(HarborColors.Ink.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                    Icon(action.icon, null, tint = HarborColors.Ink, modifier = Modifier.size(15.dp))
                }
                Text(action.label, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun HeroMenuItem(
    label: String, active: Boolean = false, danger: Boolean = false, enabled: Boolean = true, logo: Int? = null,
    icon: androidx.compose.ui.graphics.painter.Painter? = null, height: androidx.compose.ui.unit.Dp = 36.dp,
    /** A row inside an opened tracker (PC's StatusRow): set in under its name, muted until it is the chosen one. */
    nested: Boolean = false,
    /** At the row's end: a check on the chosen status, or the arrow of a tracker that opens. */
    trailing: (@Composable (androidx.compose.ui.graphics.Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // A TV remote moves focus through the rows (the TV title page's More): the focused one turns white.
    val focused by source.collectIsFocusedAsState()
    val ink = when {
        focused -> HarborColors.OnSolid
        nested -> if (danger && pressed) HeroActionDanger else if (active || pressed) HarborColors.Ink else HarborColors.InkMuted
        danger -> HeroActionDanger; active -> HarborColors.Accent; else -> HarborColors.Ink
    }
    val iconTint = when { focused -> HarborColors.OnSolid; nested -> ink; danger -> HeroActionDanger; active -> HarborColors.Accent; else -> HarborColors.InkMuted }
    Row(
        Modifier.fillMaxWidth().height(height).solid(androidx.compose.foundation.shape.RoundedCornerShape(8.dp), if (focused) HarborColors.Solid else if (pressed) (if (danger) HeroActionDanger.copy(alpha = 0.10f) else HarborColors.Raised) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(source, null, enabled = enabled, onClick = onClick).padding(start = if (nested) 38.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        logo?.let { Image(painterResource(it), null, Modifier.size(16.dp)) }
        icon?.let { Icon(it, null, tint = iconTint, modifier = Modifier.size(14.dp)) }
        Text(label, color = if (enabled) ink else ink.copy(alpha = 0.5f), fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.invoke(iconTint)
    }
}

/**
 * PC's library menu (library-action-button.tsx MenuItem): muted text that lights up when active,
 * a check on the chosen way to save, removals that turn red when pressed.
 */
@Composable
private fun LibraryMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, active: Boolean = false, danger: Boolean = false, enabled: Boolean = true, inset: androidx.compose.ui.unit.Dp = 16.dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ink = when { danger && pressed -> HeroActionDanger; active || pressed -> HarborColors.Ink; else -> HarborColors.InkMuted }
    Row(
        Modifier.fillMaxWidth()
            .background(if (pressed) (if (danger) HeroActionDanger.copy(alpha = 0.15f) else HarborColors.ElevatedSolid.copy(alpha = 0.6f)) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(source, null, enabled = enabled, onClick = onClick).padding(start = inset, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(label, color = if (enabled) ink else ink.copy(alpha = 0.5f), fontSize = 13.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (active) Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(15.dp))
    }
}

/** Under a card's logo, in line with its name. */
private val CardInset = 58.dp

/** A status in its colour: watching blue, done green, planned amber, dropped red; on hold stays quiet. */
internal fun trackerTone(status: String): androidx.compose.ui.graphics.Color = when (status.lowercase()) {
    "watching", "current", "repeating" -> androidx.compose.ui.graphics.Color(0xFF60A5FA)
    "completed", "saved" -> androidx.compose.ui.graphics.Color(0xFF34D399)
    "plantowatch", "planning", "plan_to_watch", "listed" -> androidx.compose.ui.graphics.Color(0xFFFBBF24)
    "dropped" -> androidx.compose.ui.graphics.Color(0xFFF87171)
    else -> androidx.compose.ui.graphics.Color(0xFF9CA3AF)
}

/** A row of Save's menu: the logo, the name over its status, and + to add it at once or an arrow to its choices. */
@Composable
private fun TrackerCard(
    name: String, logo: Int, status: String, tone: androidx.compose.ui.graphics.Color?, busy: Boolean = false, open: Boolean = false,
    error: String? = null, failed: Boolean = false, onAdd: (() -> Unit)? = null, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, end = 6.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
        if (logo == R.drawable.harbor_mark) Box(Modifier.size(32.dp).clip(shape).background(HarborColors.Ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(logo), null, tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
        } else Image(painterResource(logo), null, Modifier.size(32.dp).clip(shape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tone != null) Box(Modifier.size(6.dp).clip(CircleShape).background(tone))
                Text(error ?: status, color = if (error != null) HeroActionDanger else HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).then(if (onAdd != null && !busy) Modifier.clickable(onClick = onAdd) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
            else if (onAdd != null) Icon(Icons.Rounded.Add, I18n.with("Add to {name}", name), tint = HarborColors.Ink, modifier = Modifier.size(19.dp))
            else if (failed) Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
            else Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f))
        }
    }
}

@Composable
private fun LibraryCard(listed: Boolean, enabled: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    TrackerCard("Harbor library", R.drawable.harbor_mark, if (listed) "Saved" else "Not added", if (listed) trackerTone("saved") else null,
        busy = !enabled, open = open, onAdd = if (listed) null else onAdd) { if (listed) open = !open else if (enabled) onAdd() }
    AnimatedVisibility(open && listed) {
        LibraryMenuItem(Icons.Rounded.DeleteOutline, "Remove from library", danger = true, enabled = enabled, inset = CardInset, onClick = onRemove)
    }
}

@Composable
private fun RowScope.AllTrackersAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, description: String, tint: androidx.compose.ui.graphics.Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = I18n.tr(description) }.clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
        Text(label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun LibrarySplitButton(repository: Repository, meta: Meta, listed: Boolean, compact: Boolean = false, onUpdated: () -> Unit) {
    val settings by repository.settings.collectAsState()
    val scope = libraryScope(settings.libraryAddScope)
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    var open by remember(meta.id) { mutableStateOf(false) }
    var busy by remember(meta.id) { mutableStateOf(false) }
    var confirm by remember(meta.id) { mutableStateOf(false) }
    var dropOpen by remember(meta.id) { mutableStateOf(false) }
    val canDrop = rememberCanDrop(repository, meta, ask = open)
    var version by remember(meta.id) { mutableIntStateOf(0) }
    val trackers by repository.trackers.collectAsState()
    val pmdb by repository.accounts.pmdb.collectAsState()
    val anyTracker = pmdb != null || listOf(trackers.trakt, trackers.simkl, trackers.anilist, trackers.mal).any { it?.accessToken != null }
    fun run(adding: Boolean, actionScope: String) {
        if (busy) return
        open = false
        if (!adding && actionScope == "all" && !confirm) { confirm = true; return }
        confirm = false
        busy = true
        coroutine.launch {
            try {
                val result = HeroTrackerActions.membership(repository, meta, adding, actionScope)
                app.harbor.android.i18n.I18n.toast(context, heroSummary(result), Toast.LENGTH_LONG).show()
                onUpdated()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
            finally { busy = false }
        }
    }
    Box {
        Row(Modifier.height(48.dp).heroButton(on = listed), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).fillMaxHeight().clickable(enabled = !busy) { if (listed) open = !open else run(true, scope) }.padding(horizontal = if (compact) 16.dp else 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.Ink, strokeWidth = 2.dp)
                else Icon(if (listed) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = HarborColors.Ink, modifier = Modifier.size(if (listed) 18.dp else 17.dp))
                // Phones: the icon alone, so Play, Save, the star and ⋯ share one line.
                if (!compact) Text(if (listed) "In library" else if (scope == "all") "Add to all trackers" else "Save to library", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Box(Modifier.width(1.dp).height(24.dp).background(HarborColors.EdgeSoft))
            Box(Modifier.width(40.dp).fillMaxHeight().clickable(enabled = !busy) { open = !open }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.KeyboardArrowDown, I18n.tr("More actions"), tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
            }
        }
        // The title's lists (the user's pick): the library and every connected tracker, each with its logo and status.
        DropdownMenu(
            open, { open = false }, Modifier.width(280.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), containerColor = HarborColors.Raised,
            tonalElevation = 0.dp, shadowElevation = 24.dp, border = androidx.compose.foundation.BorderStroke(1.dp, HeroMenuEdge),
        ) {
            LibraryCard(listed, enabled = !busy, onAdd = { run(true, "library") }, onRemove = { run(false, "library") })
            HeroTrackerControls(repository, meta, version, asMenu = true, allowRatings = true, cards = true) { version++; onUpdated() }
            if (anyTracker) {
                HorizontalDivider(Modifier.padding(top = 4.dp), color = HarborColors.EdgeSoft)
                Row(Modifier.fillMaxWidth().height(46.dp)) {
                    // The way Save saves now is the brighter one.
                    AllTrackersAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to all", "Add to all trackers", if (scope == "all") HarborColors.Ink else HarborColors.InkMuted, !busy) { run(true, "all") }
                    AllTrackersAction(Icons.Rounded.DeleteOutline, "Remove all", "Remove from all trackers", HarborColors.InkMuted, !busy) { run(false, "all") }
                }
            }
            if (canDrop) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
                LibraryMenuItem(Icons.Rounded.Block, "Drop show", danger = true, enabled = !busy) { open = false; dropOpen = true }
            }
        }
    }
    if (dropOpen) DropShowDialog(repository, meta) { dropOpen = false; onUpdated() }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = HarborColors.Surface,
        title = { Text("Remove from all trackers?", color = HarborColors.Ink) },
        text = { Text("This removes the title from every connected tracker. Simkl completed or watching titles stay unchanged; AniList and MyAnimeList list progress may be removed.", color = HarborColors.InkMuted) },
        confirmButton = { TextButton(onClick = { run(false, "all") }) { Text("Remove from all trackers", color = HeroActionDanger) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = HarborColors.Ink) } },
    )
}

/** The same status controls occupy either the row or its overflow; no second tracker state store. */
@Composable
internal fun HeroTrackerControls(
    repository: Repository, meta: Meta, version: Int, asMenu: Boolean, allowRatings: Boolean = false,
    /** Trakt has no button of its own beside the others: it is in Save's menu. */
    withTrakt: Boolean = true,
    /** Save's menu: each tracker as its logo, name and status, opening its choices. */
    cards: Boolean = false,
    onUpdated: () -> Unit,
) {
    val settings by repository.settings.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val watchedVersion by repository.trackerStatusVersion.collectAsState()
    var resumeVersion by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { paused = true }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (paused) {
            paused = false
            resumeVersion++
        }
    }
    // The cards stay open while they read again, so there a change is a refresh and not a new control.
    val refresh = watchedVersion to (resumeVersion + version)
    val keyVersion = if (cards) 0 else version
    val pmdb by repository.accounts.pmdb.collectAsState()
    val listId by repository.accounts.pmdbListId.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    fun guard() {
        check(repository.activeProfile.value == profile && repository.trackers.value == trackers && repository.accounts.pmdb.value == pmdb) { "The active profile changed. Open the menu again." }
    }
    val canMarkOnTrakt = withTrakt && trackers.trakt?.accessToken != null && meta.type == "movie" && HeroTrackerActions.ids(meta.id)?.containsKey("imdb") == true
    fun markOnTrakt() {
        coroutine.launch {
            try { guard(); repository.withTrakt { Trakt.markWatched(it, meta.id, meta.type) }; onUpdated() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
        }
    }
    val controls: @Composable () -> Unit = {
        if (meta.type == "anime" || AnimeDetect.isAnime(meta)) {
            trackers.anilist?.takeIf { it.accessToken != null }?.let { auth ->
                HeroTrackerControl("AniList", asMenu, listOf(meta.id, auth, profile, keyVersion), refresh, HeroTrackerActions.anilistStatuses,
                    load = { val id = HeroTrackerActions.anilistId(meta.id) ?: throw TrackerIdentityMissing("AniList identity unavailable."); id to HeroTrackerActions.anilistState(auth, id, withOptions = allowRatings) },
                    write = { id, state, status ->
                        if (status == null) HeroTrackerActions.removeAnilist(auth, state.entryId ?: error("AniList did not confirm removal."), ::guard)
                        else { guard(); check(AniListLibrary.save(auth, id, status = status)) }
                    },
                    rate = if (allowRatings) ({ id, score -> guard(); TrackerRatings.writeAniList(auth, id, score) }) else null,
                    updateOptions = if (allowRatings) ({ id, privacy, lists ->
                        guard()
                        HeroTrackerActions.setAnilistOptions(auth, id, privacy, lists)
                    }) else null,
                    cards = cards, onUpdated = onUpdated)
            }
            trackers.mal?.takeIf { it.accessToken != null }?.let { auth ->
                HeroTrackerControl("MyAnimeList", asMenu, listOf(meta.id, auth, profile, keyVersion), refresh, MalLibrary.statuses,
                    load = { val id = Mal.malId(meta.id) ?: throw TrackerIdentityMissing("MyAnimeList identity unavailable."); id to repository.withMal { HeroTrackerActions.malState(it, id) } },
                    write = { id, _, status ->
                        if (status == null) repository.withMal { HeroTrackerActions.removeMal(it, id, ::guard) }
                        else { guard(); repository.withMal { MalLibrary.save(it, id, status = status) } }
                    },
                    rate = if (allowRatings) ({ id, score ->
                        repository.withMal { currentAuth ->
                            check(repository.activeProfile.value == profile && repository.trackers.value.mal?.accessToken == currentAuth.accessToken)
                            TrackerRatings.writeMal(currentAuth, id, score)
                        }
                    }) else null,
                    cards = cards, onUpdated = onUpdated)
            }
        }
        trackers.simkl?.takeIf { it.accessToken != null }?.let { auth ->
            val statuses = HeroTrackerActions.simklStatuses.filter { meta.type != "movie" || it.first in setOf("plantowatch", "completed", "dropped") }
            HeroTrackerControl("Simkl", asMenu, listOf(meta.id, auth, profile, keyVersion), refresh, statuses,
                load = { 0 to repository.withSimkl { HeroTrackerActions.simklState(it, meta) } },
                write = { _, state, status ->
                    if (status == null) check(!state.watched) { "Unchanged: Simkl removal also deletes watched history. Manage this title in Simkl." }
                    repository.withSimkl { HeroTrackerActions.setSimkl(it, meta, status, ::guard) }
                },
                readRating = if (allowRatings && settings.simklEnableUserRatings) ({
                    val ids = HeroTrackerActions.simklIds(meta) ?: error("Simkl identity unavailable.")
                    repository.withSimkl { TrackerRatings.readSimkl(it, if (meta.type == "movie") "movies" else "shows", ids) }
                }) else null,
                rate = if (allowRatings && settings.simklEnableUserRatings) ({ _, score ->
                    val ids = HeroTrackerActions.simklIds(meta) ?: error("Simkl identity unavailable.")
                    guard()
                    repository.withSimkl { TrackerRatings.writeSimkl(it, if (meta.type == "movie") "movies" else "shows", ids, score) }
                }) else null,
                cards = cards, onUpdated = onUpdated)
        }
        pmdb?.let { session ->
            var target by remember(meta.id, session) { mutableStateOf<PmdbTarget?>(null) }
            var listName by remember(meta.id, session, listId) { mutableStateOf("Watchlist") }
            HeroTrackerControl("PMDB", asMenu, listOf(meta.id, session, profile, listId, keyVersion), refresh, emptyList(),
                load = {
                    val t = HeroTrackerActions.pmdbTarget(session, meta) ?: throw TrackerIdentityMissing("No verified PublicMetaDB identity is available for this title.")
                    target = t
                    val list = PublicMetaDb.resolveList(session, listId)
                    listName = list?.name ?: "Watchlist"
                    val inside = list != null && PublicMetaDb.listItems(session, list.id).any { it.tmdbId == t.tmdbId && it.mediaType == t.mediaType }
                    0 to HeroTrackerState(if (inside) "listed" else null)
                }, label = { state -> if (!asMenu) I18n.tr(if (state.status == null) "Add to PMDB" else "In PMDB") else heroText(if (state.status == null) "Add to {list} on PMDB" else "Remove from {list} on PMDB", "list" to listName) },
                write = { _, state, _ -> guard(); PublicMetaDb.setInList(session, listId, target ?: error("No verified PublicMetaDB identity is available for this title."), state.status == null) }, cards = cards, place = listName, onUpdated = onUpdated)
        }
        val traktImdb = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        if (traktImdb != null && withTrakt) trackers.trakt?.takeIf { it.accessToken != null }?.let { auth ->
            val type = if (meta.type == "movie") "movie" else "series"
            HeroTrackerControl("Trakt", asMenu, listOf(meta.id, auth, profile, keyVersion), refresh, emptyList(),
                load = { 0 to HeroTrackerState(if (repository.withTrakt { Trakt.inWatchlist(it, traktImdb, type) }) "listed" else null) },
                label = { state -> I18n.tr(if (state.status == null) "Add to Trakt watchlist" else "Remove from Trakt watchlist") },
                write = { _, state, _ -> guard(); repository.withTrakt { Trakt.setWatchlist(it, traktImdb, type, state.status == null) } }, cards = cards, place = "Watchlist", markWatched = if (canMarkOnTrakt) ::markOnTrakt else null, onUpdated = onUpdated)
        }
        if (asMenu && !cards && canMarkOnTrakt) HeroMenuItem("Mark watched on Trakt", logo = R.drawable.logo_trakt) { markOnTrakt() }
    }
    if (asMenu) Column { controls() }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { controls() }
}

@Composable
private fun HeroTrackerControl(
    provider: String, asMenu: Boolean, keys: List<Any?>, refresh: Pair<Int, Int>, statuses: List<Pair<String, String>>,
    load: suspend () -> Pair<Int, HeroTrackerState>,
    label: ((HeroTrackerState) -> String)? = null,
    write: suspend (Int, HeroTrackerState, String?) -> Unit,
    readRating: (suspend () -> Double?)? = null,
    rate: (suspend (Int, Int?) -> Unit)? = null,
    updateOptions: (suspend (Int, Boolean?, List<String>?) -> Unit)? = null,
    cards: Boolean = false,
    /** A tracker without statuses (Trakt, PublicMetaDB): the list the title is or isn't on. */
    place: String? = null,
    markWatched: (() -> Unit)? = null,
    onUpdated: () -> Unit,
) {
    var state by remember(keys) { mutableStateOf<Pair<Int, HeroTrackerState>?>(null) }
    var loadedRefresh by remember(keys) { mutableStateOf<Pair<Int, Int>?>(null) }
    var error by remember(keys) { mutableStateOf<String?>(null) }
    var open by remember(keys) { mutableStateOf(false) }
    var confirmRemove by remember(keys) { mutableStateOf(false) }
    var busy by remember(keys) { mutableStateOf(false) }
    var ratingBusy by remember(keys) { mutableStateOf(false) }
    val coroutine = rememberCoroutineScope()
    val context = LocalContext.current
    var unknown by remember(keys) { mutableStateOf(false) }
    var attempt by remember(keys) { mutableIntStateOf(0) }
    LaunchedEffect(keys, refresh, attempt) {
        error = null
        try {
            state = load()
            loadedRefresh = refresh
            unknown = false
        } catch (e: CancellationException) { throw e }
        // The tracker doesn't have this title: no control at all, rather than an error about it.
        catch (_: TrackerIdentityMissing) { unknown = true }
        catch (_: Exception) { error = "The action could not be completed." }
    }
    fun run(action: suspend (Int, HeroTrackerState) -> Unit) {
        val current = state ?: return
        if (busy || ratingBusy || loadedRefresh != refresh) return
        busy = true
        coroutine.launch {
            try { action(current.first, current.second) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
            finally { busy = false }
        }
    }
    fun setStatus(status: String?) = run { id, current ->
        write(id, current, status)
        open = false
        onUpdated()
    }
    fun setOptions(privacy: Boolean? = null, lists: List<String>? = null) = run { id, current ->
        updateOptions?.invoke(id, privacy, lists)
        state = id to current.copy(isPrivate = privacy ?: current.isPrivate, lists = lists ?: current.lists)
    }
    val editable = !busy && !ratingBusy && loadedRefresh == refresh
    val current = state?.second
    val logo = when (provider) {
        "AniList" -> R.drawable.logo_anilist
        "MyAnimeList" -> R.drawable.logo_mal
        "Simkl" -> R.drawable.logo_simkl
        "Trakt" -> R.drawable.logo_trakt
        else -> R.drawable.logo_publicmetadb
    }
    val name = if (provider == "PMDB") "PublicMetaDB" else provider
    if (current == null) {
        if (unknown) return
        if (cards) {
            TrackerCard(name, logo, if (error != null) "Couldn't load. Tap to try again" else "Loading…", null, busy = error == null, failed = true, onClick = { if (error != null) attempt++ })
            return
        }
        // AniList says when it's loading and can be asked again (add-to-anilist-button.tsx).
        if (provider == "AniList" && asMenu) {
            if (error != null) HeroMenuItem("Retry AniList", logo = R.drawable.logo_anilist) { attempt++ }
        } else if (provider == "AniList") Row(
            Modifier.height(48.dp).heroButton().clickable(enabled = error != null) { attempt++ }.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(painterResource(R.drawable.logo_anilist), null, Modifier.size(18.dp))
            Text(if (error != null) "Retry AniList" else "Loading AniList...", color = HarborColors.InkMuted, fontSize = 15.sp, maxLines = 1)
        } else if (asMenu && error != null) Text("$provider: ${I18n.tr(error!!)}", color = HeroActionDanger, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        return
    }
    val statusLabel = current.status?.let { status -> I18n.tr((statuses + HeroTrackerActions.simklStatuses).firstOrNull { it.first == status }?.second ?: status) }
    val title = label?.invoke(current) ?: if (statusLabel == null) I18n.with("Add to {name}", if (provider == "MyAnimeList") "MAL" else provider)
        else if (asMenu) "$provider · $statusLabel" else statusLabel
    // PC's rows: under the button a menu of its own, in the ⋯ sheet set in under the tracker's name.
    val row: @Composable (String, Boolean, Boolean, androidx.compose.ui.graphics.vector.ImageVector?, () -> Unit) -> Unit = { name, active, danger, icon, onClick ->
        if (cards) LibraryMenuItem(icon, name, active, danger, editable, inset = CardInset, onClick)
        else if (!asMenu) LibraryMenuItem(icon, name, active, danger, editable, onClick = onClick)
        else HeroMenuItem(
            name, active, danger, editable, icon = icon?.let { androidx.compose.ui.graphics.vector.rememberVectorPainter(it) }, height = 40.dp, nested = true,
            trailing = if (active) ({ tint -> Icon(Icons.Rounded.Check, null, tint = tint, modifier = Modifier.size(15.dp)) }) else null, onClick = onClick,
        )
    }
    val side = if (cards) PaddingValues(start = CardInset, end = 14.dp) else if (asMenu) PaddingValues(start = 38.dp, end = 12.dp) else PaddingValues(horizontal = 16.dp)
    val menu: @Composable () -> Unit = menu@{
        statuses.forEach { (status, name) -> row(name, current.status == status, false, null) { setStatus(status) } }
        place?.let { row(it, current.status != null, false, null) { setStatus(null) } }
        markWatched?.let { row("Mark watched", false, false, null) { open = false; it() } }
        // A title that isn't on the list has nothing else to change.
        if (current.status == null || place != null) return@menu
        if (updateOptions != null) {
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
            row("Private", current.isPrivate, false, Icons.Rounded.Lock) { setOptions(privacy = !current.isPrivate) }
            if (current.availableLists.isNotEmpty()) {
                Text("Custom lists", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(side).padding(top = 8.dp, bottom = 4.dp))
                current.availableLists.forEach { name ->
                    val included = name in current.lists
                    row(name, included, false, null) {
                        setOptions(lists = if (included) current.lists - name else current.lists + name)
                    }
                }
            }
        }
        if (rate != null) {
            val id = state?.first
            if (id != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
                Column(Modifier.padding(side).padding(vertical = 6.dp)) {
                    Text("YOUR RATING", color = HarborColors.InkSubtle, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    TrackerRatingPicker(
                        keys + refresh, if (provider == "Simkl") "Rate on SIMKL" else "Rate on $provider",
                        read = { readRating?.invoke() }, write = { rate(id, it) },
                        initialScore = current.rating, ready = readRating == null,
                        enabled = !busy && loadedRefresh == refresh, onBusyChange = { ratingBusy = it },
                    )
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
        row("Remove from list", false, true, Icons.Rounded.DeleteOutline) {
            if (requiresListRemovalQuestion(provider)) {
                open = false
                confirmRemove = true
            } else setStatus(null)
        }
    }
    fun add() = setStatus(if (statuses.isEmpty()) null else if (provider == "Simkl") "plantowatch" else if (provider == "AniList") "PLANNING" else "plan_to_watch")
    fun activate() = if (statuses.isEmpty() || current.status == null) add() else open = !open
    if (cards) {
        TrackerCard(
            name, logo, place?.takeIf { current.status != null }?.let { if (it == "Watchlist") "In watchlist" else I18n.with("In {name}", it) } ?: statusLabel ?: "Not added",
            current.status?.let { trackerTone(it) }, busy = !editable, open = open, error = error,
            onAdd = if (current.status == null) ({ add() }) else null, onClick = { open = !open },
        )
        AnimatedVisibility(open) { Column(Modifier.padding(bottom = 6.dp)) { menu() } }
    } else if (asMenu) {
        HeroMenuItem(title, enabled = !busy, logo = logo, trailing = when {
            current.status == null -> null
            // A plain list membership has nothing to open.
            statuses.isEmpty() -> ({ tint -> Icon(Icons.Rounded.Check, null, tint = tint, modifier = Modifier.size(15.dp)) })
            else -> ({ tint -> Icon(Icons.Rounded.KeyboardArrowDown, null, tint = tint, modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f)) })
        }) { activate() }
        if (open) menu()
        error?.let { Text(it, color = HeroActionDanger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp)) }
    } else Box {
        val on = current.status != null
        Row(Modifier.height(48.dp).heroButton(on)
            .then(if (on) Modifier.border(1.dp, HarborColors.Ink, CircleShape) else Modifier)
            .semantics { contentDescription = "$provider · $title" }
            .clickable(enabled = !busy) { activate() }.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(logo), null, Modifier.size(18.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
            if (!on || statuses.isEmpty()) Icon(if (on) Icons.Rounded.Check else Icons.Rounded.Add, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp))
            Text(title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.Ink, strokeWidth = 2.dp)
            else if (on && statuses.isNotEmpty()) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f))
        }
        DropdownMenu(
            open, { open = false }, Modifier.width(256.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), containerColor = HarborColors.Raised,
            tonalElevation = 0.dp, shadowElevation = 24.dp, border = androidx.compose.foundation.BorderStroke(1.dp, HeroMenuEdge),
        ) { menu() }
    }
    if (confirmRemove && current.status != null) {
        ListRemovalQuestion(
            service = provider,
            onConfirm = {
                confirmRemove = false
                setStatus(null)
            },
            onDismiss = { confirmRemove = false },
        )
    }
}
