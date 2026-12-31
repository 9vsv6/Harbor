package app.harbor.android.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.R
import app.harbor.android.data.*
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Opens a title's menu (PC's right-click on a card); null where cards have none: TV and kids profiles. */
val LocalTitleMenu = staticCompositionLocalOf<((Meta) -> Unit)?> { null }

private val TitleMenuTypes = setOf("movie", "series", "anime")

/** A card's tap, and its menu on a long press. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.titleClickable(meta: Meta, onClick: () -> Unit): Modifier {
    val menu = LocalTitleMenu.current?.takeIf { !Perf.isTv && meta.type in TitleMenuTypes && !meta.id.startsWith("local:") && !meta.id.startsWith("plugin:") }
    return combinedClickable(
        onLongClickLabel = if (menu != null) I18n.tr("More actions") else null,
        onLongClick = menu?.let { open -> { open(meta) } },
        onClick = onClick,
    )
}

/** Whether "Drop show" is offered: asked only while a menu is open, and hidden until a tracker confirms the show. */
@Composable
internal fun rememberCanDrop(repository: Repository, meta: Meta, ask: Boolean): Boolean {
    val version by repository.trackerStatusVersion.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    var can by remember(meta.id, version, profile) { mutableStateOf<Boolean?>(null) }
    if (ask && can == null && DropShow.droppable(meta)) LaunchedEffect(meta.id, version, profile) { can = DropShow.tracked(repository, meta) }
    return can == true
}

/** In your library here, in Stremio or on Trakt, under this id or its IMDb one. */
@Composable
internal fun rememberSaved(repository: Repository, meta: Meta): Boolean {
    val saved by repository.savedIds.collectAsState()
    val key by repository.tmdbKey.collectAsState()
    var imdb by remember(meta.id) { mutableStateOf(app.harbor.android.data.CardIds.knownImdb(meta)) }
    LaunchedEffect(meta.id, key) { if (imdb == null) imdb = app.harbor.android.data.CardIds.imdbFor(meta, key) }
    FollowStremioLibrary(repository)
    return meta.id in saved || imdb?.let { it in saved } == true
}

/** PC's card menu (context-menu.tsx), as a sheet: details, library, favourite, list, watched and Drop show. */
@Composable
fun TitleMenuSheet(repository: Repository, meta: Meta, onOpen: (Meta) -> Unit, onClose: () -> Unit) {
    val shelves by repository.shelves.collectAsState()
    val listed = rememberSaved(repository, meta)
    val favourite = shelves.favorites.any { it.id == meta.id }
    val watched = meta.id in shelves.watched
    val canDrop = rememberCanDrop(repository, meta, ask = true)
    val kids = repository.activeKidConfig() != null
    var listOpen by remember { mutableStateOf(false) }
    var dropOpen by remember { mutableStateOf(false) }
    var posterOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    // The title page's Save: the library, and the trackers that follow it.
    fun saveToLibrary() {
        if (saving) return
        saving = true
        coroutine.launch {
            try { app.harbor.android.i18n.I18n.toast(context, heroSummary(HeroTrackerActions.membership(repository, meta, !listed, "library")), Toast.LENGTH_LONG).show() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("The action could not be completed."), Toast.LENGTH_LONG).show() }
            onClose()
        }
    }
    val tall = 48.dp
    if (!listOpen && !dropOpen && !posterOpen) PhoneActionSheet(meta.name, onDismiss = onClose) {
        HeroMenuItem("View details", icon = rememberVectorPainter(Icons.Outlined.Info), height = tall) { onClose(); onOpen(meta) }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HarborColors.EdgeSoft)
        HeroMenuItem(if (listed) "Remove from library" else "Save to library", icon = rememberVectorPainter(if (listed) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkBorder), enabled = !saving, height = tall) { saveToLibrary() }
        HeroMenuItem(if (favourite) "Remove from favorites" else "Add to favorites", favourite, icon = painterResource(if (favourite) R.drawable.ui_unfavorite else R.drawable.ui_favorite), height = tall) { repository.toggleFavorite(meta); onClose() }
        HeroMenuItem("Add to list", icon = painterResource(R.drawable.ui_list), height = tall) { listOpen = true }
        if (!kids) HeroMenuItem("Change poster", icon = rememberVectorPainter(Icons.Outlined.Image), height = tall) { posterOpen = true }
        if (meta.type == "movie") HeroMenuItem(if (watched) "Marked watched" else "Mark watched", watched, icon = painterResource(if (watched) R.drawable.ui_mark_unwatched else R.drawable.ui_mark_watched), height = tall) { repository.toggleWatched(meta); onClose() }
        if (canDrop) HeroMenuItem("Drop show", danger = true, icon = rememberVectorPainter(Icons.Rounded.Block), height = tall) { dropOpen = true }
    }
    if (listOpen) AddToListDialog(repository, meta, onClose)
    if (dropOpen) DropShowDialog(repository, meta, onClose)
    if (posterOpen && !kids) PosterPickerDialog(repository, meta, onClose)
}

/** PC's confirmation (drop-show-confirm-modal.tsx). A tracker that refuses keeps it open and says which. */
@Composable
internal fun DropShowDialog(repository: Repository, meta: Meta, onClose: () -> Unit) {
    val context = LocalContext.current
    val coroutine = rememberCoroutineScope()
    val pmdb by repository.accounts.pmdb.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun confirm() {
        if (busy) return
        busy = true
        error = null
        coroutine.launch {
            try {
                val outcomes = DropShow.drop(repository, meta)
                if (outcomes.all { it.reason == null }) {
                    app.harbor.android.i18n.I18n.toast(context, heroText("Dropped {title}", "title" to meta.name), Toast.LENGTH_LONG).show()
                    onClose()
                } else error = heroSummary(outcomes).replace(" · ", "\n")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = I18n.tr("The show could not be dropped.") }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(HeroActionDanger.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Block, null, tint = HeroActionDanger, modifier = Modifier.size(19.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Drop show?", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(heroText("\"{title}\" will be removed from Continue Watching and marked Dropped on connected trackers that support it.", "title" to meta.name),
                        color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
                }
            }
            if (pmdb != null) Text("PublicMetaDB will mark this show as Dropped, remove it from your PMDB watchlist if present, and clear saved resume progress. Watched episode history is kept.",
                color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp)
            error?.let {
                Text(it, color = HeroActionDanger, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HeroActionDanger.copy(alpha = 0.1f)).padding(12.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                DialogButton("Cancel", HarborColors.Elevated, HarborColors.InkMuted, !busy, onClick = onClose)
                DialogButton("Drop show", HeroActionDanger, Color.White, !busy, busy, ::confirm)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DialogButton(label: String, fill: Color, ink: Color, enabled: Boolean, busy: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).widthIn(min = 96.dp).clip(RoundedCornerShape(12.dp)).background(fill)
            .combinedClickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = ink, strokeWidth = 2.dp)
        else Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
