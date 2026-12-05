package app.harbor.android.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileAside(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int, onOpen: (String) -> Unit, onSocials: () -> Unit) {
    var friends by remember(p.handle) { mutableStateOf<List<HarborProfile.Friend>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var shown by remember(p.handle) { mutableIntStateOf(6) }
    var add by remember { mutableStateOf(false) }
    var handle by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(p.handle, actor, reload, liveVersion, p.friendsPublic) {
        error = null
        if (p.friendsPublic || p.isOwner) {
            profileResult { actor.read { HarborProfile.friends(p.handle, it) } }.onSuccess { friends = it }.onFailure { error = "Could not load friends" }
        } else friends = emptyList()
    }
    val visible = p.friendsPublic || p.isOwner
    val online = friends.count { (it.presence ?: it.status ?: if (it.online) "online" else "offline") != "offline" }
    ProfileCard("Friends", action = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.isOwner) ProfileIconAction("Add", Icons.Rounded.PersonAdd, compact = true) { add = true }
            Text(if (visible) "$online / ${p.counts.friends}" else "${p.counts.friends}", color = if (visible) ProfileGreen else HarborColors.InkSubtle, fontSize = 12.sp)
        }
    }) {
        if (!visible) Text("Friends list is private", color = HarborColors.InkSubtle, fontSize = 13.sp)
        else if (friends.isEmpty() && error == null) Text(if (p.isOwner) "Add friends to see them here." else "No friends to show yet",
            color = HarborColors.InkSubtle, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
        friends.sortedByDescending { (it.presence ?: it.status ?: if (it.online) "online" else "offline") != "offline" }.take(shown).forEach { friend ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { onOpen(friend.handle) }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(friend.avatarUrl, friend.alias.ifBlank { friend.handle }, presence = friend.presence ?: friend.status ?: if (friend.online) "online" else "offline")
                Column(Modifier.weight(1f)) {
                    Text(friend.alias.ifBlank { friend.handle }, color = HarborColors.Ink, fontSize = 14.sp)
                    Text(friend.slogan.ifBlank { "@${friend.handle}" }, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (shown < friends.size) ProfileAction("Show more") { shown += 12 }
        if (error != null) { ProfileError(error); ProfileAction("Retry") { reload++ } }
    }
    ProfileGroupsPanel(p, actor, liveVersion)
    if (p.isOwner || p.socials.isNotEmpty()) ProfileCard("Socials", action = {
        if (p.isOwner) ProfileIconAction("Edit", Icons.Rounded.Edit, compact = true, onClick = onSocials)
    }) {
        if (p.socials.isEmpty()) ProfileDashedBox(Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onSocials)) {
            Text("+ Add your social links", color = HarborColors.InkMuted, fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            p.socials.filter { it.service in ProfileSocialServices.keys }.take(12).forEach { social -> ProfileSocialChip(social) }
        }
    }
    p.watching?.let { WatchingCard(it) }
    if (add) AlertDialog(onDismissRequest = { if (!busy) add = false }, title = { Text("Add a friend") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileTextField(handle, { handle = it.take(64) }, label = { Text("@handle") }, singleLine = true, enabled = !busy)
            ProfileError(addError)
        }
    }, confirmButton = { TextButton(enabled = !busy && handle.trim().removePrefix("@").isNotEmpty(), onClick = {
        busy = true; addError = null
        scope.launch {
            profileResult { actor.write { HarborPeople.requestFriend(handle.trim().removePrefix("@"), it) } }
                .onSuccess { add = false; onOpen(handle.trim().removePrefix("@")) }.onFailure { addError = it.message }
            busy = false
        }
    }) { Text(if (busy) "Sending…" else "Add friend") } }, dismissButton = { TextButton(onClick = { add = false }, enabled = !busy) { Text("Cancel") } })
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
