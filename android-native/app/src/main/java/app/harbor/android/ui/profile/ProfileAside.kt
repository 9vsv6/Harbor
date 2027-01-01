package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ProfileAside(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int, onOpen: (String) -> Unit, onSocials: () -> Unit, onOpenMeta: ((Meta) -> Unit)? = null, myHandle: String? = null, snapshot: JsonObject? = null, onOpenGroup: ((String) -> Unit)? = null, repository: Repository, onDiscoverPeople: (() -> Unit)? = null) {
    var friends by remember(p.handle) { mutableStateOf<List<HarborProfile.Friend>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var shown by remember(p.handle) { mutableIntStateOf(6) }
    var add by remember { mutableStateOf(false) }
    var userMenu by remember { mutableStateOf<HarborProfile.Friend?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val extras = snapshot
    var mutual by remember(p.handle, actor) { mutableStateOf<List<HarborProfile.Friend>>(emptyList()) }
    var lockedHeight by remember(p.handle) { mutableStateOf<androidx.compose.ui.unit.Dp?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(p.handle, actor, reload, liveVersion, p.friendsPublic) {
        error = null
        if (p.friendsPublic || p.isOwner) {
            profileResult { actor.read { token ->
                val rows = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(p.handle)}/friends", token) as? JsonArray ?: error("Could not load friends")
                rows.mapNotNull { it as? JsonObject }.map { row -> Net.json.decodeFromJsonElement(HarborProfile.Friend.serializer(), row) to ((row["mutual"] as? JsonPrimitive)?.booleanOrNull == true) }
            } }.onSuccess { rows -> friends = rows.map { it.first }; mutual = rows.filter { it.second }.map { it.first } }.onFailure { error = "Could not load friends" }
        } else friends = emptyList()
    }
    val visible = p.friendsPublic || p.isOwner
    val online = friends.count { profileFriendPresence(it) != "offline" }
    extras?.let { ProfileAsideMedia(it) }
    p.watching?.let { watching -> WatchingCard(watching, extras?.get("watching") as? JsonObject, onOpenMeta) }
    if (app.harbor.android.perf.Perf.isTv) extras?.let { raw ->
        (raw["simkl"] as? JsonObject)?.let { ProfilePublishedService("Simkl", it, p.isOwner) }
        val display = app.harbor.android.ui.HarborDisplay.settings
        if (p.isOwner && display.showLetterboxdCard && display.letterboxd.username.isNotBlank()) LetterboxdCard(display.letterboxd.username.trim(), false, null)
    } else ProfileServiceCards(repository, actor, p.isOwner, extras)
    ProfileCard("Friends", action = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.isOwner) ProfileIconAction("Add", Icons.Rounded.PersonAdd, compact = true) {
                if (onDiscoverPeople != null) onDiscoverPeople() else add = true
            }
            if (visible) Text("$online", color = ProfileGreen, fontSize = 12.sp)
            Text(if (visible) "/ ${p.counts.friends}" else "${p.counts.friends}", color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
    }) {
        if (!p.isOwner && visible && mutual.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) { mutual.take(5).forEach { ProfileAvatar(it.avatarUrl, it.alias, 24.dp) } }
            Text(if (mutual.size == 1) "1 friend in common" else "${mutual.size} friends in common", color = HarborColors.InkMuted, fontSize = 12.5.sp)
        }
        if (!visible) ProfileEmptyText("This user keeps their friends private")
        else if (friends.isEmpty() && error == null) ProfileEmptyText(if (p.isOwner) "Add friends to see them here." else "No friends to show yet")
        val ordered = friends.sortedByDescending { profileFriendPresence(it) != "offline" }.take(shown)
        if (visible && ordered.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)
            .then(lockedHeight?.let { Modifier.height(it) } ?: Modifier)
            .then(if (friends.size > 6 && lockedHeight == null) Modifier.onSizeChanged { size -> if (size.height > 0) lockedHeight = with(density) { size.height.toDp() } } else Modifier)
            .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(true, false).forEach { onlineSection ->
                val section = ordered.filter { (profileFriendPresence(it) != "offline") == onlineSection }
                if (section.isNotEmpty()) {
                    Text(if (onlineSection) "Online now" else "Offline", color = if (onlineSection) ProfileGreen else HarborColors.InkSubtle,
                        fontSize = 11.sp, letterSpacing = 1.1.sp, modifier = Modifier.padding(start = 8.dp, top = if (onlineSection) 2.dp else 12.dp, bottom = 4.dp))
                    section.forEach { friend ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .combinedClickable(onClick = { onOpen(friend.handle) }, onLongClick = { userMenu = friend }).padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatar(friend.avatarUrl, friend.alias.ifBlank { friend.handle }, presence = profileFriendPresence(friend))
                            Column(Modifier.weight(1f)) {
                                Text(friend.alias.ifBlank { friend.handle }, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(friend.slogan.ifBlank { "@${friend.handle}" }, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (visible && shown < friends.size) TextButton(onClick = { shown += 12 }, modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)) {
            Text("Show ${minOf(12, friends.size - shown)} more", color = HarborColors.InkMuted, fontSize = 12.5.sp)
        }
        if (error != null) { ProfileError(error); ProfileAction("Retry") { reload++ } }
    }
    ProfileGroupsPanel(p, actor, liveVersion, onOpenProfile = onOpen, onOpenGroup = onOpenGroup)
    if (p.isOwner || p.socials.isNotEmpty()) ProfileCard("Socials", action = {
        if (p.isOwner && p.socials.isNotEmpty()) ProfileIconAction("Edit", Icons.Rounded.Edit, compact = true, onClick = onSocials)
    }) {
        if (p.socials.isEmpty()) ProfileDashedBox(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onSocials)) {
            Text("+ Add your social links", color = HarborColors.InkMuted, fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            p.socials.filter { it.service in ProfileSocialServices.keys }.take(12).forEach { social -> ProfileSocialChip(social) }
        }
    }
    if (add) ProfileAddFriends(actor, p.handle, friends.map { it.handle }, onOpen, onClose = { add = false }, onChanged = { reload++ })
    userMenu?.let { friend -> ProfileUserActions(friend.handle, onOpen, onClose = { userMenu = null }, actor = actor, signedIn = myHandle != null, onChanged = { reload++ }) }
}

@Composable
private fun ProfileSocialChip(social: HarborProfile.Social) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var copied by remember(social) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val link = ProfileSocialServices.url(social.service, social.value)
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    Column {
        OutlinedButton(onClick = {
            error = null
            if (link == null) {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Social handle", social.value))
                copied = true
            } else runCatching { uri.openUri(link) }.onFailure { error = "Could not open link" }
        }, shape = androidx.compose.foundation.shape.CircleShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp), modifier = Modifier.height(36.dp), border = androidx.compose.foundation.BorderStroke(1.dp, HarborColors.EdgeSoft),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = HarborColors.Elevated, contentColor = HarborColors.Ink)) {
            // PC's LinkChip: the service's mark in its brand colour, then the handle.
            ProfileSocialIcons.icon(social.service)?.let { mark ->
                Icon(mark, ProfileSocialServices.label(social.service), tint = ProfileSocialIcons.tint(social.service) ?: HarborColors.Ink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(social.value, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 168.dp))
            if (link == null) {
                Spacer(Modifier.width(8.dp))
                Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy, if (copied) "Handle copied" else "Copy handle",
                    tint = if (copied) ProfileGreen else HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
            }
        }
        ProfileError(error)
    }
}

private fun profileFriendPresence(friend: HarborProfile.Friend): String =
    (friend.presence ?: friend.status)?.takeIf { it in listOf("online", "away", "dnd", "offline") } ?: if (friend.online) "online" else "offline"

/** PC add-friends-modal.tsx: debounced handle/name search, per-person request state. */
@Composable
private fun ProfileAddFriends(actor: ProfileAccount, myHandle: String, existing: List<String>, onOpen: (String) -> Unit,
    onClose: () -> Unit, onChanged: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ProfilePerson>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var states by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, actor) {
        results = emptyList(); searching = query.trim().isNotEmpty()
        if (searching) {
            delay(app.harbor.android.ui.TYPING_PAUSE)
            profileResult { searchProfilePeople(actor, query.trim()) }.onSuccess { results = it }
                .onFailure { error = "Could not search people. Try again." }
            searching = false
        }
    }
    ProfileModal("Add friend", onClose) {
        Text("Search by handle or name to send a request.", color = HarborColors.InkMuted, fontSize = 12.5.sp)
        ProfileTextField(query, { query = it.take(64); error = null }, label = { Text("@handle or name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), leading = Icons.Rounded.Search)
        ProfileError(error)
        Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            if (query.isBlank()) ProfileEmptyText("Start typing to find people.")
            else if (results.isEmpty()) ProfileEmptyText(if (searching) "Searching..." else "No one found by that name.")
            results.forEach { person ->
                val key = person.handle.lowercase()
                val state = states[key] ?: when {
                    person.handle.equals(myHandle, true) -> "self"
                    existing.any { it.equals(person.handle, true) } || person.friendStatus == "friends" -> "friends"
                    person.friendStatus == "outgoing" -> "requested"
                    else -> "idle"
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.weight(1f).clickable { onOpen(person.handle); onClose() }, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProfileAvatar(person.avatar, person.name, 40.dp)
                        Column(Modifier.weight(1f)) {
                            NameText(person.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("@${person.handle}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                    }
                    if (state in listOf("self", "friends", "requested")) Text(when (state) { "self" -> "You"; "friends" -> "Friends"; else -> "Requested" },
                        color = if (state == "friends") ProfileGreen else HarborColors.InkSubtle, fontSize = 12.5.sp)
                    else ProfileIconAction(if (state == "sending") "Sending…" else "Add", Icons.Rounded.PersonAdd, compact = true, enabled = state != "sending") {
                        states = states + (key to "sending"); error = null
                        scope.launch {
                            profileResult { actor.write { token -> HarborPeople.requestFriend(person.handle, token); HarborProfile.summary(person.handle, token).friendStatus } }.onSuccess {
                                states = states + (key to if (it == "friends") "friends" else "requested"); onChanged()
                            }.onFailure {
                                if (Regex("already|friend|pending|exists|request", RegexOption.IGNORE_CASE).containsMatchIn(it.message.orEmpty())) states = states + (key to "requested")
                                else { error = "Could not send request."; states = states + (key to "idle") }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class ProfilePerson(val handle: String, val name: String, val avatar: String?, val verified: Boolean = false,
    val online: Boolean = false, val friendStatus: String = "none")

/** PC social/user-search.ts: alias/handle search, falling back to an exact profile on older servers. */
internal suspend fun searchProfilePeople(actor: ProfileAccount, query: String): List<ProfilePerson> = actor.read { token ->
    val response = profileResult { HarborSocial.call("GET", "/social/users/search?q=${HarborSocial.enc(query)}", token) }
    if (response.isSuccess) {
        val data = response.getOrNull()
        val rows = (data as? JsonObject)?.get("users") ?: data
        return@read (rows as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { row ->
            val handle = row.profileText("handle").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ProfilePerson(handle, row.profileText("alias").ifBlank { handle }, row.profileText("avatarUrl"),
                (row["verified"] as? JsonPrimitive)?.booleanOrNull == true, (row["online"] as? JsonPrimitive)?.booleanOrNull == true,
                row.profileText("friendStatus").ifBlank { "none" })
        }
    }
    val fallback = profileResult { HarborProfile.summary(query.trim().removePrefix("@"), token) }
    fallback.getOrNull()?.let { return@read listOf(ProfilePerson(it.handle, it.alias.ifBlank { it.handle }, it.avatarUrl, it.verified, it.online, it.friendStatus)) }
    val failure = fallback.exceptionOrNull()
    if ((failure as? HarborSocial.ApiError)?.status == 404) emptyList() else throw (failure ?: error("Could not search people"))
}

/** PC context-targets.tsx: touch equivalent of the user context menu. */
@Composable
internal fun ProfileUserActions(handle: String, onOpen: (String) -> Unit, onClose: () -> Unit,
    actor: ProfileAccount? = null, signedIn: Boolean = false, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val link = "https://harborcommunity.site/u/${HarborSocial.enc(handle)}"
    var summary by remember(handle, actor) { mutableStateOf<HarborProfile.Summary?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(handle, actor) { if (actor != null && signedIn) profileResult { actor.read { HarborProfile.summary(handle, it) } }.onSuccess { summary = it } }
    fun relationship() {
        val account = actor ?: return
        val expected = summary ?: return
        if (busy) return
        busy = true; error = null
        scope.launch {
            profileResult { account.write { token ->
                val current = HarborProfile.summary(handle, token)
                check(current.friendStatus == expected.friendStatus) { "The relationship changed. Open the menu again." }
                when (current.friendStatus) {
                    "friends", "outgoing" -> HarborPeople.removeFriend(handle, token)
                    "incoming" -> HarborPeople.accept(current.friendEdgeId ?: error("The friend request is no longer available."), token)
                    "none" -> HarborPeople.requestFriend(handle, token)
                    else -> error("This relationship cannot be changed here.")
                }
            } }.onSuccess { onChanged(); onClose() }.onFailure { error = it.message }
            busy = false
        }
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("@$handle") }, text = {
        Column {
            TextButton(onClick = { onClose(); onOpen(handle) }) { Text("Open profile") }
            summary?.takeIf { !it.isOwner && it.friendStatus in listOf("none", "incoming", "outgoing", "friends") }?.let { current ->
                TextButton(enabled = !busy, onClick = { if (current.friendStatus == "friends") confirming = true else relationship() }) {
                    Text(when (current.friendStatus) { "friends" -> "Remove friend…"; "incoming" -> "Accept request"; "outgoing" -> "Cancel request"; else -> "Add friend" },
                        color = if (current.friendStatus == "friends") ProfileDanger else HarborColors.Ink)
                }
            }
            TextButton(onClick = { clipboard.setPrimaryClip(ClipData.newPlainText("Username", handle)); onClose() }) { Text("Copy username") }
            TextButton(onClick = { clipboard.setPrimaryClip(ClipData.newPlainText("Profile link", link)); onClose() }) { Text("Copy profile link") }
            TextButton(onClick = {
                runCatching { context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link), "Send to a friend")) }
                onClose()
            }) { Text("Send to a friend") }
            ProfileError(error)
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("Remove friend?") },
        text = { Text("@$handle will be removed from your friends. You can add them again later.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { confirming = false; relationship() }) { Text("Remove friend", color = ProfileDanger) } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } })
}
