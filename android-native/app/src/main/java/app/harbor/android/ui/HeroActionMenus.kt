package app.harbor.android.ui

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.glass
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkBorder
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
private fun LibraryMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, active: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ink = when { danger && pressed -> HeroActionDanger; active || pressed -> HarborColors.Ink; else -> HarborColors.InkMuted }
    Row(
        Modifier.fillMaxWidth()
            .background(if (pressed) (if (danger) HeroActionDanger.copy(alpha = 0.15f) else HarborColors.ElevatedSolid.copy(alpha = 0.6f)) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(source, null, enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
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
        Row(Modifier.height(48.dp).clip(CircleShape).background(if (listed) HarborColors.Ink.copy(alpha = 0.15f) else HarborColors.Elevated), verticalAlignment = Alignment.CenterVertically) {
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
        // PC's panel: 280 wide, raised, 16dp corners and a 1dp edge.
        DropdownMenu(
            open, { open = false }, Modifier.width(280.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), containerColor = HarborColors.Raised,
            tonalElevation = 0.dp, shadowElevation = 24.dp, border = androidx.compose.foundation.BorderStroke(1.dp, HeroMenuEdge),
        ) {
            LibraryMenuItem(Icons.Rounded.BookmarkBorder, "Save to library", scope == "library", enabled = !busy) { run(true, "library") }
            LibraryMenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to all trackers", scope == "all", enabled = !busy) { run(true, "all") }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
            LibraryMenuItem(Icons.Rounded.DeleteOutline, "Remove from library", danger = true, enabled = !busy) { run(false, "library") }
            LibraryMenuItem(Icons.Rounded.DeleteOutline, "Remove from all trackers", danger = true, enabled = !busy) { run(false, "all") }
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
    /** Trakt lives in the ⋯ menu, as on PC: null shows every tracker, true Trakt alone, false all the others. */
    trakt: Boolean? = null,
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
    val refresh = watchedVersion to resumeVersion
    val pmdb by repository.accounts.pmdb.collectAsState()
    val listId by repository.accounts.pmdbListId.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    fun guard() {
        check(repository.activeProfile.value == profile && repository.trackers.value == trackers && repository.accounts.pmdb.value == pmdb) { "The active profile changed. Open the menu again." }
    }
    val controls: @Composable () -> Unit = {
        if (trakt != true && (meta.type == "anime" || AnimeDetect.isAnime(meta))) {
            trackers.anilist?.takeIf { it.accessToken != null }?.let { auth ->
                HeroTrackerControl("AniList", asMenu, listOf(meta.id, auth, profile, version), refresh, HeroTrackerActions.anilistStatuses,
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
                    onUpdated = onUpdated)
            }
            trackers.mal?.takeIf { it.accessToken != null }?.let { auth ->
                HeroTrackerControl("MyAnimeList", asMenu, listOf(meta.id, auth, profile, version), refresh, MalLibrary.statuses,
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
                    onUpdated = onUpdated)
            }
        }
        trackers.simkl?.takeIf { trakt != true && it.accessToken != null }?.let { auth ->
            val statuses = HeroTrackerActions.simklStatuses.filter { meta.type != "movie" || it.first in setOf("plantowatch", "completed", "dropped") }
            HeroTrackerControl("Simkl", asMenu, listOf(meta.id, auth, profile, version), refresh, statuses,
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
                onUpdated = onUpdated)
        }
        pmdb?.takeIf { trakt != true }?.let { session ->
            var target by remember(meta.id, session) { mutableStateOf<PmdbTarget?>(null) }
            var listName by remember(meta.id, session, listId) { mutableStateOf("Watchlist") }
            HeroTrackerControl("PMDB", asMenu, listOf(meta.id, session, profile, listId, version), refresh, emptyList(),
                load = {
                    val t = HeroTrackerActions.pmdbTarget(session, meta) ?: throw TrackerIdentityMissing("No verified PublicMetaDB identity is available for this title.")
                    target = t
                    val list = PublicMetaDb.resolveList(session, listId)
                    listName = list?.name ?: "Watchlist"
                    val inside = list != null && PublicMetaDb.listItems(session, list.id).any { it.tmdbId == t.tmdbId && it.mediaType == t.mediaType }
                    0 to HeroTrackerState(if (inside) "listed" else null)
                }, label = { state -> if (!asMenu) I18n.tr(if (state.status == null) "Add to PMDB" else "In PMDB") else heroText(if (state.status == null) "Add to {list} on PMDB" else "Remove from {list} on PMDB", "list" to listName) },
                write = { _, state, _ -> guard(); PublicMetaDb.setInList(session, listId, target ?: error("No verified PublicMetaDB identity is available for this title."), state.status == null) }, onUpdated = onUpdated)
        }
        val traktImdb = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        if (traktImdb != null && trakt != false) trackers.trakt?.takeIf { it.accessToken != null }?.let { auth ->
            val type = if (meta.type == "movie") "movie" else "series"
            HeroTrackerControl("Trakt", asMenu, listOf(meta.id, auth, profile, version), refresh, emptyList(),
                load = { 0 to HeroTrackerState(if (repository.withTrakt { Trakt.inWatchlist(it, traktImdb, type) }) "listed" else null) },
                label = { state -> I18n.tr(if (state.status == null) "Add to Trakt watchlist" else "Remove from Trakt watchlist") },
                write = { _, state, _ -> guard(); repository.withTrakt { Trakt.setWatchlist(it, traktImdb, type, state.status == null) } }, onUpdated = onUpdated)
        }
        if (asMenu && trakt != false && meta.type == "movie" && HeroTrackerActions.ids(meta.id)?.containsKey("imdb") == true) {
            trackers.trakt?.takeIf { it.accessToken != null }?.let {
                HeroMenuItem("Mark watched on Trakt", logo = R.drawable.logo_trakt) {
                    coroutine.launch {
                        try { guard(); repository.withTrakt { Trakt.markWatched(it, meta.id, meta.type) }; onUpdated() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
                    }
                }
            }
        }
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
    if (current == null) {
        if (unknown) return
        // AniList says when it's loading and can be asked again (add-to-anilist-button.tsx).
        if (provider == "AniList" && asMenu) {
            if (error != null) HeroMenuItem("Retry AniList", logo = R.drawable.logo_anilist) { attempt++ }
        } else if (provider == "AniList") Row(
            Modifier.height(48.dp).glass(CircleShape, HarborColors.Elevated).clickable(enabled = error != null) { attempt++ }.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(painterResource(R.drawable.logo_anilist), null, Modifier.size(18.dp))
            Text(if (error != null) "Retry AniList" else "Loading AniList...", color = HarborColors.InkMuted, fontSize = 15.sp, maxLines = 1)
        } else if (asMenu && error != null) Text("$provider: ${I18n.tr(error!!)}", color = HeroActionDanger, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        return
    }
    val logo = when (provider) {
        "AniList" -> R.drawable.logo_anilist
        "MyAnimeList" -> R.drawable.logo_mal
        "Simkl" -> R.drawable.logo_simkl
        "Trakt" -> R.drawable.logo_trakt
        else -> R.drawable.logo_publicmetadb
    }
    val statusLabel = current.status?.let { status -> I18n.tr(statuses.firstOrNull { it.first == status }?.second ?: status) }
    val title = label?.invoke(current) ?: if (statusLabel == null) I18n.with("Add to {name}", if (provider == "MyAnimeList") "MAL" else provider)
        else if (asMenu) "$provider · $statusLabel" else statusLabel
    // PC's rows: under the button a menu of its own, in the ⋯ sheet set in under the tracker's name.
    val row: @Composable (String, Boolean, Boolean, androidx.compose.ui.graphics.vector.ImageVector?, () -> Unit) -> Unit = { name, active, danger, icon, onClick ->
        if (!asMenu) LibraryMenuItem(icon, name, active, danger, editable, onClick)
        else HeroMenuItem(
            name, active, danger, editable, icon = icon?.let { androidx.compose.ui.graphics.vector.rememberVectorPainter(it) }, height = 40.dp, nested = true,
            trailing = if (active) ({ tint -> Icon(Icons.Rounded.Check, null, tint = tint, modifier = Modifier.size(15.dp)) }) else null, onClick = onClick,
        )
    }
    val side = if (asMenu) PaddingValues(start = 38.dp, end = 12.dp) else PaddingValues(horizontal = 16.dp)
    val menu: @Composable () -> Unit = {
        statuses.forEach { (status, name) -> row(name, current.status == status, false, null) { setStatus(status) } }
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
    fun activate() {
        if (statuses.isEmpty()) setStatus(null)
        else if (current.status == null) setStatus(if (provider == "Simkl") "plantowatch" else if (provider == "AniList") "PLANNING" else "plan_to_watch")
        else open = !open
    }
    if (asMenu) {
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
        Row(Modifier.height(48.dp).clip(CircleShape).background(if (on) HarborColors.Ink.copy(alpha = 0.1f) else HarborColors.Elevated)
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
