package app.harbor.android.ui.profile

import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.util.Locale

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ProfileMainCards(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int, repository: Repository, snapshot: JsonObject?, onEdit: (String) -> Unit,
    onRatings: () -> Unit, onImport: () -> Unit, onPatch: (HarborProfile.Summary) -> Unit,
    onActivity: () -> Unit, arranging: Boolean = false, onLayoutBusy: (Boolean) -> Unit = {}, arrangeScroll: androidx.compose.foundation.ScrollState? = null, myHandle: String?, onOpenProfile: (String) -> Unit, quoteSeed: Pair<ProfileQuote, Int>? = null, onOpenMeta: ((Meta) -> Unit)? = null,
    onOpenSharedList: ((String, String) -> Unit)? = null) {
    var favorites by remember(p.handle, actor) { mutableStateOf(snapshot?.get("favorites") as? JsonObject) }
    var lists by remember(p.handle, actor) { mutableStateOf(snapshot?.profileObjects("featuredLists").orEmpty()) }
    var custom by remember(p.handle, actor) { mutableStateOf(snapshot) }
    var badges by remember(p.handle) { mutableStateOf<List<HarborProfile.Badge>>(emptyList()) }
    var activity by remember(p.handle) { mutableStateOf<List<HarborProfile.Activity>>(emptyList()) }
    var activityMedia by remember(p.handle) { mutableStateOf<Map<String, Meta>>(emptyMap()) }
    var error by remember(p.handle) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(snapshot) {
        favorites = snapshot?.get("favorites") as? JsonObject ?: JsonObject(emptyMap())
        lists = snapshot?.profileObjects("featuredLists").orEmpty(); custom = snapshot
    }
    LaunchedEffect(p.handle, actor, reload, liveVersion, p.cardLayout, arranging) {
        error = null
        if (reload > 0) launch { profileResult { actor.read { HarborSocial.call("GET", "/social/u/${HarborSocial.enc(p.handle)}", it) as? JsonObject ?: error("Could not load profile cards.") } }
            .onSuccess { favorites = it["favorites"] as? JsonObject ?: JsonObject(emptyMap()); lists = it.profileObjects("featuredLists"); custom = it }
            .onFailure { error = "Could not load profile cards. Try again." } }
        if (arranging || "badges" !in p.cardLayout.hidden) launch {
            profileResult { actor.read { HarborProfile.badges(p.handle, it) } }.onSuccess { badges = it }.onFailure { error = "Could not load badges. Try again." }
        }
        if ((arranging || "activity" !in p.cardLayout.hidden) && (p.activityPublic || p.isOwner)) launch {
            profileResult { readProfileActivity(actor, p.handle) }.onSuccess { rows ->
                activity = rows.map { it.first }; activityMedia = rows.mapNotNull { (event, meta) -> meta?.let { event.id to it } }.toMap()
            }.onFailure { error = "Could not load recent activity. Try again." }
        }
    }
    val hideTitles = (p.isOwner || p.customEnabled) && (custom?.get("hideCardTitles") as? JsonPrimitive)?.booleanOrNull == true
    val defaults = listOf("about", "ratings", "canvas", "showcase", "lists", "favgames", "favbooks", "favmusic", "badges", "activity", "comments")
    val order = (p.cardLayout.order + defaults).distinct().filter { it in defaults && (arranging || it !in p.cardLayout.hidden) }.toMutableList()
    // PC profile-card-layout.ts pins comments below every favourite category.
    val commentsIndex = order.indexOf("comments")
    val lastFavorite = order.indexOfLast { it in listOf("favgames", "favbooks", "favmusic") }
    if (!app.harbor.android.perf.Perf.isTv && commentsIndex >= 0 && commentsIndex < lastFavorite) { order.remove("comments"); order.add(lastFavorite, "comments") }
    var layoutBusy by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { onLayoutBusy(false) } }
    val layoutScope = rememberCoroutineScope()
    val bounds = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    fun applyLayout(next: List<String>, hidden: List<String>) {
        if (layoutBusy) return
        layoutBusy = true; onLayoutBusy(true); error = null
        layoutScope.launch {
            profileResult { actor.write { token ->
                val raw = HarborProfileSettings.patch(buildJsonObject { put("cardLayout", buildJsonObject {
                    put("order", stringArray(next)); put("hidden", stringArray(hidden))
                }) }, token)
                check(raw.record("cardLayout").strings("order") == next && raw.record("cardLayout").strings("hidden").toSet() == hidden.toSet()) { "Could not confirm the card layout. Try again." }
                Net.json.decodeFromJsonElement(HarborProfile.Summary.serializer(), raw)
            } }.onSuccess(onPatch).onFailure { error = it.message }
            layoutBusy = false; onLayoutBusy(false)
        }
    }
    order.forEach { card -> key(card) {
        ProfileArrangeCard(card, order, card in p.cardLayout.hidden, arranging, layoutBusy, bounds, arrangeScroll,
            onMove = { key, target ->
                if (order.indexOf(key) != target) {
                    val next = order.toMutableList().apply { remove(key); add(target.coerceIn(0, size), key) }
                    applyLayout(next, p.cardLayout.hidden)
                }
            }, onHide = { applyLayout(order, if (card in p.cardLayout.hidden) p.cardLayout.hidden - card else p.cardLayout.hidden + card) }) {
        when (card) {
        "about" -> ProfileCard("About", hideTitle = hideTitles) {
            if (p.description.isNotBlank()) ProfileAboutContent(p.description, onOpenProfile, onOpenMeta)
            else if (p.isOwner) ProfileDashedBox(Modifier.clip(RoundedCornerShape(6.dp)).clickable { onEdit("General") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Edit, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                    Text("Write something about yourself", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
            } else ProfileEmptyText("This user hasn't written anything yet")
        }
        "ratings" -> if (p.isOwner || (p.ratings?.count ?: 0) > 0) ProfileCard("Ratings", action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.isOwner) TextButton(onClick = onImport, contentPadding = PaddingValues(4.dp)) {
                    Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp)); Text("Import", fontSize = 12.5.sp)
                }
                if ((p.ratings?.count ?: 0) > 0) TextButton(onClick = onRatings, contentPadding = PaddingValues(4.dp)) {
                    Text("View all", fontSize = 12.5.sp)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(14.dp))
                }
            }
        }) {
            val r = p.ratings
            if (r == null || r.count == 0) ProfileEmptyText("Rate movies, shows, anime, and manga to build your ratings")
            else {
                Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                    Text("%.1f".format(Locale.US, r.avg), color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("avg", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("${r.count} ${if (r.count == 1) "rating" else "ratings"}", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
                val state = rememberLazyListState()
                val scope = rememberCoroutineScope()
                Box {
                    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 32.dp)) {
                        items(r.recent, key = { it.itemKey }) { RatingPoster(it, onOpenMeta) }
                    }
                    if (state.canScrollForward) FilledIconButton(onClick = {
                        scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex + 3).coerceAtMost(r.recent.lastIndex)) }
                    }, modifier = Modifier.align(Alignment.CenterEnd).size(32.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = HarborColors.Elevated)) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next ratings", tint = HarborColors.Ink)
                    }
                }
            }
        }
        "showcase" -> ProfileShowcase(p, actor, onPatch, onOpenMeta)
        "canvas" -> custom?.takeIf { p.isOwner || p.customEnabled }?.let { raw ->
            if (raw.profileText("customHtml").isNotBlank() || raw.profileText("customCss").isNotBlank()) ProfileCanvas(raw, p.isOwner && !p.customEnabled, hideTitles)
        }
        "lists" -> ProfileFeaturedLists(p, actor, repository, lists, myHandle != null, onOpenMeta, onOpenSharedList) { lists = it }
        "badges" -> if (badges.isNotEmpty()) ProfileCard("Badges") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) { items(badges, key = { it.id }) { badge ->
                var expanded by remember { mutableStateOf(false) }
                Column(Modifier.width(88.dp).clickable { expanded = !expanded }, horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(HarborProfile.image(badge.iconUrl), badge.name, modifier = Modifier.size(48.dp))
                    Text(badge.name, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 2)
                    Text(badge.tier, color = HarborColors.Accent, fontSize = 11.sp)
                    if (expanded) Text(badge.description, color = HarborColors.InkMuted, fontSize = 11.sp)
                }
            } }
        }
        "favgames", "favbooks", "favmusic" -> ProfileFavoritesCard(p, actor, favorites, onSaved = { favorites = it }, kind =
            when (card) { "favgames" -> "game"; "favbooks" -> "book"; else -> "music" }, ownHandle = myHandle, hideTitle = hideTitles)
        "activity" -> ProfileCard("Recent activity", action = {
            if (activity.isNotEmpty() && (p.activityPublic || p.isOwner)) TextButton(onClick = onActivity, contentPadding = PaddingValues(0.dp)) {
                Text("View all", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(14.dp))
            }
        }) {
            when {
                !p.isOwner && !p.activityPublic -> ProfileEmptyText("This user has chosen to keep activity private")
                activity.isEmpty() -> ProfileEmptyText("No recent activity yet")
                else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(activity, key = { it.id }) { item -> ProfileActivityTile(item, onRatings, activityMedia[item.id], onOpenMeta) }
                }
            }
        }
        "comments" -> {
            val bringIntoView = remember { BringIntoViewRequester() }
            LaunchedEffect(quoteSeed) { if (quoteSeed != null) bringIntoView.bringIntoView() }
            Column(Modifier.bringIntoViewRequester(bringIntoView)) { ProfileComments(actor, p.handle, myHandle, p.isOwner, onOpenProfile, seed = quoteSeed, onOpenMeta = onOpenMeta) }
        }
    } } } }
    if (error != null) { ProfileError(error); ProfileAction("Retry") { reload++ } }
}

internal fun profileRatingScore(score: Double): String = if (score % 1.0 == 0.0) score.toInt().toString() else "%.1f".format(Locale.US, score)

internal fun JsonObject.profileText(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.profileObjects(key: String): List<JsonObject> = (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

/** PC my-lists-showcase.tsx, list-heart.tsx, list-share-button.tsx and my-lists-picker.tsx. */
@Composable
private fun ProfileFeaturedLists(p: HarborProfile.Summary, actor: ProfileAccount, repository: Repository,
    lists: List<JsonObject>, signedIn: Boolean, onOpenMeta: ((Meta) -> Unit)?,
    onOpenSharedList: ((String, String) -> Unit)?, onSaved: (List<JsonObject>) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var sharingList by remember { mutableStateOf<Pair<String, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val shelves by repository.shelves.collectAsState()
    val scope = rememberCoroutineScope()
    val shown = lists.filter { it.profileObjects("items").isNotEmpty() }
    @Composable fun listContent() {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            shown.forEach { list -> key(list.profileText("id"), list.profileText("name")) {
                var liked by remember(list) { mutableStateOf((list["liked"] as? JsonPrimitive)?.booleanOrNull == true) }
                var count by remember(list) { mutableIntStateOf((list["likeCount"] as? JsonPrimitive)?.intOrNull ?: 0) }
                var busy by remember { mutableStateOf(false) }
                var saved by remember { mutableStateOf(false) }
                val items = list.profileObjects("items")
                val listId = list.profileText("id")
                val listName = list.profileText("name").ifBlank { "Untitled list" }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            listName,
                            color = HarborColors.Ink,
                            fontSize = 18.sp,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (onOpenSharedList != null && listId.isNotBlank()) {
                                        Modifier.clickable { onOpenSharedList(p.handle, listId) }
                                    } else Modifier,
                                ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("${items.size}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        TextButton(enabled = signedIn && !p.isOwner && !busy, contentPadding = PaddingValues(horizontal = 8.dp), onClick = {
                            busy = true
                            scope.launch {
                                profileResult { actor.write { HarborSocial.call(if (liked) "DELETE" else "POST",
                                    "/social/lists/${HarborSocial.enc(p.handle)}/${HarborSocial.enc(listId)}/like", it) as? JsonObject ?: error("Could not like list") } }
                                    .onSuccess { liked = (it["liked"] as? JsonPrimitive)?.booleanOrNull ?: liked; count = (it["likeCount"] as? JsonPrimitive)?.intOrNull ?: count }
                                    .onFailure { error = "Could not update list like" }
                                busy = false
                            }
                        }) {
                            Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Unlike list" else "Like list",
                                tint = if (liked) ProfileDanger else HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                            Text(" $count", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                        if (listId.isNotBlank()) {
                            IconButton(onClick = { sharingList = listId to listName }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Share, "Share list", tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    list.profileText("description").takeIf { it.isNotBlank() }?.let {
                        Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 12.dp))
                    }
                    if (!p.isOwner) TextButton(enabled = !saved, onClick = {
                        runCatching {
                            actor.assertCurrent()
                            val name = list.profileText("name").ifBlank { "Saved list" }
                            if (shelves.lists.none { it.name.trim().equals(name.trim(), true) }) {
                                check(shelves.lists.size < 24 && items.size <= 100) { "List full" }
                                val id = repository.newList(name, list.profileText("description"))
                                items.asReversed().forEach { item -> repository.toggleInList(id, Meta(item.profileText("id"), item.profileText("type").ifBlank { "movie" }, item.profileText("name"), item.profileText("poster"))) }
                            }
                            saved = true
                        }.onFailure { error = it.message ?: "Could not save list" }
                    }) { Text(if (saved) "Saved" else "Save to my lists", color = if (saved) ProfileGreen else HarborColors.InkMuted, fontSize = 12.sp) }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(items, key = { it.profileText("id") }) { item -> Column(Modifier.width(104.dp).clickable(enabled = onOpenMeta != null) {
                            onOpenMeta?.invoke(Meta(item.profileText("id"), item.profileText("type").ifBlank { "movie" }, item.profileText("name"), item.profileText("poster")))
                        }) {
                            AsyncImage(HarborProfile.image(item.profileText("poster")), item.profileText("name"), contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                            Text(item.profileText("name"), color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        } }
                    }
                }
            } }
        }
    }
    ProfileCard("My lists", action = {
        if (shown.isNotEmpty()) TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) { Text("View all", color = HarborColors.InkSubtle, fontSize = 12.5.sp) }
    }) {
        if (shown.isEmpty()) {
            if (!p.isOwner) ProfileEmptyText("This user hasn't featured any lists")
            else ProfileDashedBox {
                Spacer(Modifier.height(28.dp))
                Text("No lists featured yet", color = HarborColors.InkMuted, fontSize = 14.sp)
                Text("Pick lists from your library to show them here", color = HarborColors.InkSubtle, fontSize = 12.sp)
                ProfileAction("Choose lists") { choosing = true }
                Spacer(Modifier.height(28.dp))
            }
        } else { listContent(); if (p.isOwner) ProfileAction("Choose lists") { choosing = true } }
        ProfileError(error)
    }
    if (expanded) ProfileModal("My lists", { expanded = false }, maxWidth = 1100.dp) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { listContent() }
    }
    if (choosing) ProfileChooseLists(actor, shelves.lists, lists, onClose = { choosing = false }) { onSaved(it); choosing = false }
    sharingList?.let { (listId, listName) ->
        app.harbor.android.ui.sharedlist.ListShareDialog(
            handle = p.handle,
            listId = listId,
            name = listName,
            onClose = { sharingList = null },
        )
    }
}

/** Keep server-only lists available and preserve their IDs when choosing the featured order. */
@Composable
private fun ProfileChooseLists(actor: ProfileAccount, local: List<UserList>, served: List<JsonObject>, onClose: () -> Unit, onSaved: (List<JsonObject>) -> Unit) {
    fun normalized(name: String) = name.replace(Regex("[<>]"), "").replace(Regex("\\s+"), " ").trim().take(40)
    val entries = remember(local, served) {
        (local.map { list -> buildJsonObject {
            put("id", served.firstOrNull { normalized(it.profileText("name")) == normalized(list.name) }?.profileText("id").orEmpty())
            put("name", normalized(list.name)); put("description", list.description)
            put("items", JsonArray(list.items.take(24).map { item -> buildJsonObject {
                put("id", item.id); put("type", item.type); put("name", item.name); put("poster", item.poster.orEmpty())
            } }))
        } } + served).distinctBy { normalized(it.profileText("name")) }
    }
    var selected by remember { mutableStateOf(served.map { normalized(it.profileText("name")) }.distinct().take(6)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ProfileModal("Featured lists", onClose, maxWidth = 512.dp, busy = busy, note = if (entries.isEmpty()) null else "${selected.size}/6") {
        if (entries.isEmpty()) {
            ProfileModalEmpty(Icons.Rounded.VideoLibrary, "You have no lists yet", "Create lists in your library to feature them here")
            return@ProfileModal
        }
        Text("Pick up to 6 lists to show on your public profile.", color = HarborColors.InkMuted, fontSize = 13.5.sp)
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (selected.mapNotNull { name -> entries.firstOrNull { normalized(it.profileText("name")) == name } } + entries.filter { normalized(it.profileText("name")) !in selected }).forEach { list ->
                val name = normalized(list.profileText("name"))
                val index = selected.indexOf(name)
                val shape = RoundedCornerShape(14.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Elevated).border(1.dp, if (index >= 0) HarborColors.Accent else Color.Transparent, shape)
                    .clickable(enabled = !busy && (index >= 0 || selected.size < 6)) { selected = if (index >= 0) selected - name else selected + name }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileOrderBadge(index + 1)
                    AsyncImage(HarborProfile.image(list.profileObjects("items").firstOrNull()?.profileText("poster")), null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(34.dp, 50.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Raised))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(list.profileObjects("items").size.let { if (it == 1) "1 title" else "$it titles" }, color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                    }
                    if (index >= 0 && selected.size > 1) ProfileMoveButtons(index, selected.lastIndex, !busy) { to -> selected = selected.toMutableList().apply { add(to, removeAt(index)) } }
                }
            }
        }
        ProfileError(error)
        ProfileModalButton(if (busy) "Saving" else "Save", busy = busy) {
            busy = true; error = null
            scope.launch {
                val picked = selected.mapNotNull { name -> entries.firstOrNull { normalized(it.profileText("name")) == name } }
                profileResult { actor.write { token ->
                    val response = HarborSocial.call("PATCH", "/social/me/profile", token, buildJsonObject {
                        put("featuredLists", JsonArray(picked)); put("clearFeaturedLists", true)
                    }) as? JsonObject ?: error("Could not save. Try again.")
                    val echoed = response.profileObjects("featuredLists")
                    check(echoed.map { normalized(it.profileText("name")) } == picked.map { normalized(it.profileText("name")) } &&
                        echoed.map { it.profileObjects("items").map { item -> item.profileText("id") } } == picked.map { it.profileObjects("items").map { item -> item.profileText("id") } }) { "Could not confirm the featured lists." }
                    response.profileObjects("featuredLists")
                } }.onSuccess(onSaved).onFailure { error = it.message ?: "Could not save. Try again." }
                busy = false
            }
        }
    }
}

@Composable
private fun ProfileShowcase(p: HarborProfile.Summary, actor: ProfileAccount, onPatch: (HarborProfile.Summary) -> Unit, onOpenMeta: ((Meta) -> Unit)?) {
    var picking by remember { mutableStateOf(false) }
    var themes by remember { mutableStateOf<List<HarborProfile.Theme>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(picking, actor, retry) {
        if (picking) {
            themes = null; error = null
            profileResult { actor.write { HarborProfile.themes(it) } }.onSuccess { themes = it }.onFailure { themes = emptyList(); error = "Could not load your themes" }
        }
    }
    fun feature(id: String?) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            profileResult { actor.write { HarborProfile.featureTheme(id, it) } }.onSuccess { onPatch(it); picking = false }.onFailure { error = "Could not update showcase" }
            busy = false
        }
    }
    ProfileCard("Showcase", action = {
        if (p.isOwner) ProfileIconAction(if (picking) "Close" else "Feature a theme", Icons.Rounded.Edit, compact = true, enabled = !busy) { picking = !picking }
    }) {
        val item = p.showcase
        if (item == null && p.isOwner) ProfileDashedBox(Modifier.padding(vertical = 8.dp)) {
            Spacer(Modifier.height(20.dp))
            Text("Nothing on display yet", color = HarborColors.InkMuted, fontSize = 14.sp)
            Text("A favorite title or one of your themes will appear here", color = HarborColors.InkSubtle, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
        } else if (item == null) Text("This user hasn't set a showcase", color = HarborColors.InkSubtle, fontSize = 13.sp)
        else {
            Row(Modifier.clickable(enabled = item.metaId != null && onOpenMeta != null) {
                item.metaId?.let { onOpenMeta?.invoke(Meta(it, "movie", item.title, item.posterUrl)) }
            }, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(HarborProfile.image(item.posterUrl), item.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(if (item.kind == "theme") 144.dp else 96.dp)
                        .height(if (item.kind == "theme") 90.dp else 144.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(when (item.kind) { "theme" -> "THEME"; "favorite" -> "ALL-TIME FAVORITE"; "top-genre" -> "MOST WATCHED GENRE"; else -> "PINNED" }, color = HarborColors.Accent, fontSize = 11.sp)
                    NameText(item.title, color = HarborColors.Ink, fontSize = 19.sp)
                    item.caption?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2) }
                    if (item.kind == "theme") Text("${item.downloads} downloads" + if (item.ratingCount > 0) "  ★ ${item.ratingAvg}" else "", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
            if (p.isOwner) ProfileAction("Remove from showcase", !busy) { feature(null) }
        }
        if (picking) {
            if (themes == null) CircularProgressIndicator(Modifier.size(20.dp))
            else if (themes!!.isEmpty() && error == null) Text("No approved themes yet", color = HarborColors.InkSubtle, fontSize = 13.sp)
            themes.orEmpty().forEach { theme ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) { feature(theme.id) }.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(HarborProfile.image(theme.cover), null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Raised))
                    Column(Modifier.weight(1f)) {
                        Text(theme.name, color = HarborColors.Ink, fontSize = 13.5.sp)
                        Text("${theme.downloads} downloads", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                    }
                }
            }
        }
        ProfileError(error)
        if (error != null && picking) ProfileAction("Retry", !busy) { retry++ }
    }
}
