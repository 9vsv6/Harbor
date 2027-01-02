@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.Meta
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.Repository
import app.harbor.android.data.UserList
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.sharedlist.ListShareDialog
import app.harbor.android.ui.sharedlist.SharedListsApi
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

private const val MaxLists = 24
private const val MaxListItems = 100

/** my-lists-tab.tsx and components/lists/list-card.tsx. */
@Composable
internal fun LibraryListsTab(repository: Repository, onOpen: (Meta) -> Unit) {
    val shelves by repository.shelves.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable(profile?.id) { mutableStateOf<String?>(null) }
    var creating by rememberSaveable(profile?.id) { mutableStateOf(false) }
    var initialAction by remember { mutableStateOf<String?>(null) }
    var sharingBusyId by remember { mutableStateOf<String?>(null) }
    var shareTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    val reorder = remember { LibraryReorderState() }
    val current = shelves.lists.firstOrNull { it.id == selected }
    ReportLibraryFeatured(emptyList())

    fun shareLocalList(list: UserList) {
        if (sharingBusyId != null) return
        val handle = harbor?.user?.handle ?: harbor?.user?.username
        if (handle.isNullOrBlank()) {
            app.harbor.android.i18n.I18n.toast(context, "Sign in to your Harbor account to share lists.", Toast.LENGTH_SHORT).show()
            return
        }
        if (list.items.isEmpty()) {
            app.harbor.android.i18n.I18n.toast(context, "Add at least one title to share this list.", Toast.LENGTH_SHORT).show()
            return
        }
        sharingBusyId = list.id
        val actor = ProfileAccount(repository)
        scope.launch {
            try {
                val (ownerHandle, serverListId) = SharedListsApi.ensureLibraryListPublished(actor, handle, list)
                shareTarget = Triple(ownerHandle, serverListId, list.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.harbor.android.i18n.I18n.toast(context, e.message ?: "Could not share this list.", Toast.LENGTH_SHORT).show()
            } finally {
                sharingBusyId = null
            }
        }
    }

    shareTarget?.let { (ownerHandle, serverListId, listName) ->
        ListShareDialog(
            handle = ownerHandle,
            listId = serverListId,
            name = listName,
            onClose = { shareTarget = null },
        )
    }

    if (creating) LibraryListEditor(onClose = { creating = false }) { name, description ->
        if (shelves.lists.size < MaxLists) selected = repository.newList(name, description)
        creating = false
    }
    if (current != null) {
        LibraryListDetail(
            repository = repository,
            list = current,
            onBack = { selected = null; initialAction = null },
            onOpen = onOpen,
            onShare = { shareLocalList(current) },
            sharing = sharingBusyId == current.id,
            initialAction = initialAction,
        )
        return
    }
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = GridCells.Adaptive(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 720) 220.dp else 160.dp),
        contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (shelves.lists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            LibraryEmpty("Create your first list", "Group the movies and shows you love. Rewatch shelf, weekend picks, whatever keeps them close.", Icons.Rounded.Layers, listStyle = true) {
                Row(Modifier.height(44.dp).solid(CircleShape, HarborColors.Solid).clickable { creating = true }.padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Add, null, tint = HarborColors.OnSolid, modifier = Modifier.size(17.dp))
                    Text("New list", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${shelves.lists.size} / $MaxLists lists", color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                    GroupButton("Create new list", enabled = shelves.lists.size < MaxLists, icon = Icons.Rounded.Add) { creating = true }
                }
            }
            items(shelves.lists, key = { it.id }) { list ->
                var cardMenu by remember { mutableStateOf(false) }
                Box(Modifier.libraryReorder(list.id, shelves.lists.map { it.id }, reorder, repository::moveList)
                    .animateItem(placementSpec = androidx.compose.animation.core.tween(190, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f))).clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).background(HarborColors.Surface)) {
                    Column(Modifier.clickable { selected = list.id }) {
                        Box(Modifier.fillMaxWidth().height(136.dp).background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas), contentAlignment = Alignment.Center) {
                            val covers = list.items.take(3)
                            if (covers.isEmpty()) Icon(Icons.Rounded.Layers, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
                            covers.forEachIndexed { i, meta ->
                                val offset = i - (covers.size - 1) / 2f
                                app.harbor.android.ui.TitlePoster(meta, null, Modifier.offset(x = (offset * 30).dp).graphicsLayer { rotationZ = offset * 7 }.width(70.dp).aspectRatio(2f / 3f).glass(RoundedCornerShape(8.dp), HarborColors.Elevated))
                            }
                            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp).background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Surface))))
                        }
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(list.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.fontPair), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (list.description.isNotEmpty()) Text(list.description, color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${list.items.size} ${if (list.items.size == 1) "item" else "items"}" + listUpdated(list), color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                        val index = shelves.lists.indexOf(list)
                        Icon(Icons.Rounded.MoreHoriz, "List settings", tint = HarborColors.Ink, modifier = Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)).clickable { cardMenu = true }.padding(7.dp))
                        DropdownMenu(cardMenu, { cardMenu = false }, containerColor = HarborColors.Elevated) {
                            DropdownMenuItem(text = { Text("Share list") }, onClick = { cardMenu = false; shareLocalList(list) })
                            DropdownMenuItem(text = { Text("Rename list") }, onClick = { cardMenu = false; initialAction = "rename"; selected = list.id })
                            DropdownMenuItem(text = { Text("Delete list") }, onClick = { cardMenu = false; initialAction = "delete"; selected = list.id })
                            DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { repository.moveList(list.id, -1); cardMenu = false })
                            DropdownMenuItem(text = { Text("Move down") }, enabled = index < shelves.lists.lastIndex, onClick = { repository.moveList(list.id, 1); cardMenu = false })
                        }
                    }
                }
            }
        }
    }
}

private fun listUpdated(list: UserList): String {
    if (list.updatedAt <= 0) return ""
    // lib/dates.ts relativeTime, including weeks/months/years for older lists.
    val seconds = Math.round((System.currentTimeMillis() - list.updatedAt) / 1000.0).coerceAtLeast(0)
    val minutes = Math.round(seconds / 60.0)
    val hours = Math.round(minutes / 60.0)
    val days = Math.round(hours / 24.0)
    val weeks = Math.round(days / 7.0)
    val months = Math.round(days / 30.0)
    val whenText = when {
        seconds < 45 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        weeks < 5 -> "${weeks}w ago"
        months < 12 -> "${months}mo ago"
        else -> "${Math.round(days / 365.0)}y ago"
    }
    return " · Updated $whenText"
}

/** list-detail.tsx, list-settings-menu.tsx, list-share-button.tsx and add-title-search.tsx. */
@Composable
private fun LibraryListDetail(
    repository: Repository,
    list: UserList,
    onBack: () -> Unit,
    onOpen: (Meta) -> Unit,
    onShare: () -> Unit,
    sharing: Boolean,
    initialAction: String? = null,
) {
    BackHandler(onBack = onBack)
    var menu by remember { mutableStateOf(false) }
    var renaming by remember(list.id) { mutableStateOf(initialAction == "rename") }
    var deleting by remember(list.id) { mutableStateOf(initialAction == "delete") }
    val reorder = remember(list.id) { LibraryReorderState() }
    var query by rememberSaveable(list.id) { mutableStateOf("") }
    var results by remember(list.id) { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(query, list.id) {
        results = emptyList()
        error = ""
        if (query.isBlank()) { loading = false; return@LaunchedEffect }
        loading = true
        delay(app.harbor.android.ui.TYPING_PAUSE)
        try {
            // add-title-search.tsx: include TMDB even when no installed addon supports search.
            results = coroutineScope {
                val addons = async { searchCatalogs(repository, query.trim()) }
                val tmdb = repository.tmdbKey.value?.let { key -> async {
                    try { app.harbor.android.data.Tmdb.searchLibraryTitles(key, query.trim()) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                } }
                (tmdb?.await().orEmpty() + addons.await()).distinctBy { "${it.type}:${it.id}" }.take(24)
            }
        }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Could not search. Try again." }
        finally { loading = false }
    }
    if (renaming) LibraryListEditor(list, { renaming = false }) { name, description -> repository.renameList(list.id, name, description); renaming = false }
    if (deleting) Dialog(onDismissRequest = { deleting = false }) {
        Column(Modifier.glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Delete this list?", color = HarborColors.Ink, fontSize = 22.sp, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
            Text("\"${list.name}\" and everything in it will be removed. This cannot be undone.", color = HarborColors.InkMuted, fontSize = 13.sp)
            Text("Shared copies on your profile are preserved.", color = HarborColors.InkMuted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GroupButton("Keep it") { deleting = false }
                GroupButton("Delete") { repository.deleteList(list.id); deleting = false; onBack() }
            }
        }
    }
    val gutter = libraryGutter()
    LazyVerticalGrid(columns = libraryColumns(), contentPadding = PaddingValues(start = gutter, end = gutter, top = 28.dp, bottom = 56.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(Modifier.clickable(onClick = onBack).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                    Text("Back to lists", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(list.name, color = HarborColors.Ink, fontSize = 34.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
                        if (list.description.isNotEmpty()) Text(list.description, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp)
                        Text("${list.items.size} / $MaxListItems items" + listUpdated(list), color = HarborColors.InkMuted, fontSize = 12.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                                .clickable(enabled = !sharing, onClick = onShare),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sharing) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = HarborColors.Ink,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Icon(Icons.Rounded.Share, "Share list", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                            }
                        }
                        Box {
                            Icon(Icons.Rounded.MoreHoriz, "List settings", tint = HarborColors.Ink, modifier = Modifier.size(40.dp).clip(CircleShape).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable { menu = true }.padding(10.dp))
                            DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) {
                                DropdownMenuItem(text = { Text("Share list") }, onClick = { menu = false; onShare() })
                                DropdownMenuItem(text = { Text("Rename list") }, onClick = { menu = false; renaming = true })
                                DropdownMenuItem(text = { Text("Delete list", color = Color(0xFFF87171).onPage) }, onClick = { menu = false; deleting = true })
                            }
                        }
                    }
                }
                LibrarySearch(query, { query = it }, placeholder = "Add a movie or show to this list...", large = true)
                if (query.isNotBlank()) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).background(HarborColors.Surface)) {
                        when {
                            error.isNotEmpty() -> Text(error, color = Color(0xFFF87171).onPage, modifier = Modifier.padding(16.dp))
                            loading && results.isEmpty() -> Text("Searching...", color = HarborColors.InkMuted, modifier = Modifier.padding(16.dp))
                            results.isEmpty() -> Text("No matches. Try another title.", color = HarborColors.InkMuted, modifier = Modifier.padding(16.dp))
                            else -> LazyColumn(Modifier.heightIn(max = 360.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                                items(results, key = { "${it.type}:${it.id}" }) { meta ->
                                    val member = list.items.any { it.id == meta.id }
                                    Row(Modifier.fillMaxWidth().clickable(enabled = !member && list.items.size < MaxListItems) { repository.toggleInList(list.id, meta) }.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        app.harbor.android.ui.TitlePoster(meta, null, Modifier.width(36.dp).aspectRatio(2f / 3f).glass(RoundedCornerShape(6.dp), HarborColors.Elevated))
                                        Column(Modifier.weight(1f)) {
                                            NameText(meta.name, color = HarborColors.Ink, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(app.harbor.android.i18n.I18n.sense(if (meta.type == "movie") "Movie" else "Series", "one") + (meta.year?.let { " · $it" } ?: ""), color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                                        }
                                        Icon(if (member) Icons.Rounded.Check else Icons.Rounded.Add, if (member) "In list" else "Add to list", tint = if (member) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(32.dp).padding(8.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (list.items.size >= MaxListItems) Text("This list is full ($MaxListItems items)", color = HarborColors.InkMuted, fontSize = 12.sp)
                }
            }
        }
        if (list.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            LibraryEmpty("Nothing here yet", "Add titles with the search above, or hit \"Add to list\" on any movie or show's page.", Icons.Rounded.Layers)
        }
        items(list.items, key = { it.id }) { meta ->
            Column(Modifier.libraryReorder(meta.id, list.items.map { it.id }, reorder) { id, delta -> repository.moveListItem(list.id, id, delta) }
                .animateItem(placementSpec = androidx.compose.animation.core.tween(190, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f))), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    LibraryPosterTile(meta, repository) { onOpen(meta) }
                    Icon(Icons.Rounded.Close, "Remove from list", tint = HarborColors.Ink, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)).clickable { repository.toggleInList(list.id, meta) }.padding(7.dp))
                }
            }
        }
    }
}

@Composable
private fun LibraryListEditor(list: UserList? = null, onClose: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(list?.name.orEmpty()) }
    var description by remember { mutableStateOf(list?.description.orEmpty()) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FillDialogWindow()
        Column(Modifier.padding(16.dp).widthIn(max = 380.dp).fillMaxWidth().glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated, HarborColors.EdgeSoft).verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(if (list == null) "New list" else "Rename list", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
            if (list == null) Text("Group the movies and shows you want to keep close.", color = HarborColors.InkMuted, fontSize = 13.sp)
            ListEditorField("List name", name, { name = it.take(60) }, "Weekend watchlist")
            ListEditorField("Description", description, { description = it.take(240) }, "A short note about this list", multiline = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                GroupButton("Cancel", onClick = onClose)
                GroupButton(if (list == null) "Create" else "Save", enabled = name.isNotBlank()) { onSave(name.trim(), description) }
            }
        }
    }
}

@Composable
private fun ListEditorField(label: String, value: String, onChange: (String) -> Unit, placeholder: String, multiline: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, letterSpacing = 1.32.sp)
        Box(Modifier.fillMaxWidth().height(if (multiline) 88.dp else 44.dp).glass(RoundedCornerShape(12.dp), HarborColors.Canvas, HarborColors.EdgeSoft).padding(14.dp), contentAlignment = if (multiline) Alignment.TopStart else Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = 14.sp)
            LibraryTextInput(value, onChange, singleLine = !multiline)
        }
    }
}
