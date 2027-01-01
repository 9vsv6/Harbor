package app.harbor.android.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import kotlinx.coroutines.launch

/** PC components/share-to-dm.tsx, reached through the hero's user context menu. */
@Composable
internal fun HeroSendToFriend(p: HarborProfile.Summary, actor: ProfileAccount, onClose: () -> Unit) {
    var friends by remember { mutableStateOf<List<HarborPeople.Friend>>(emptyList()) }
    var conversations by remember { mutableStateOf<List<HarborPeople.Conversation>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(actor) {
        profileResult { actor.write { HarborPeople.friends(it) } }.onSuccess { friends = it }.onFailure { error = it.message }
        profileResult { actor.write { HarborPeople.inbox(it).conversations.take(6) } }.onSuccess { conversations = it }
    }
    fun send(key: String, label: String, conversation: Boolean) {
        if (busy != null) return
        busy = key; error = null
        scope.launch {
            profileResult { actor.write { token ->
                val id = if (conversation) key else HarborPeople.openConversation(key, token)
                check(HarborPeople.send(id, "", token, HarborPeople.Share("profile", p.handle.lowercase(java.util.Locale.ROOT), null, null)) != null) {
                    "That could not be sent."
                }
            } }.onSuccess { sentTo = label }.onFailure {
                error = when ((it as? HarborSocial.ApiError)?.code) {
                    "dm_friends_only" -> "That account only accepts messages from friends."
                    "blocked" -> "You cannot message that account."
                    "slow_down" -> "You are sending messages too quickly. Wait a moment."
                    else -> it.message ?: "That could not be sent."
                }
            }
            busy = null
        }
    }
    ProfileModal("Send to a friend", onClose, maxWidth = 360.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp, 40.dp).background(HarborColors.Elevated, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    Text("@", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text(p.handle, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("profile", color = HarborColors.InkSubtle, fontSize = 10.5.sp)
                }
            }
            sentTo?.let { Text("Sent to $it", color = ProfileGreen, fontSize = 12.sp) }
            ProfileError(error)
            if (conversations.isNotEmpty()) {
                Text("RECENT CONVERSATIONS", color = HarborColors.InkSubtle, fontSize = 10.5.sp, letterSpacing = 0.5.sp)
                conversations.forEach { c ->
                    val label = c.other?.let { it.name.ifBlank { it.handle } } ?: "Conversation"
                    HeroRecipient(label, c.other?.avatar, busy == c.id, busy == null) { send(c.id, label, true) }
                }
            }
            Text("FRIENDS", color = HarborColors.InkSubtle, fontSize = 10.5.sp, letterSpacing = 0.5.sp)
            ProfileTextField(query, { query = it }, compact = true, singleLine = true, placeholder = "Search friends", modifier = Modifier.fillMaxWidth())
            val matching = friends.filter { it.name.contains(query.trim(), true) || it.handle.contains(query.trim(), true) }.take(8)
            if (matching.isEmpty()) Text("No friends match.", color = HarborColors.InkSubtle, fontSize = 12.sp)
            matching.forEach { friend ->
                val label = friend.name.ifBlank { friend.handle }
                HeroRecipient(label, friend.avatar, busy != null && busy == friend.id, busy == null && !friend.id.isNullOrBlank()) {
                    friend.id?.let { send(it, label, false) }
                }
            }
        }
    }
}

@Composable
private fun HeroRecipient(label: String, avatar: String?, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ProfileAvatar(avatar, label, 28.dp)
        Text(label, color = HarborColors.Ink, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (busy) HeroSpinner(HarborColors.InkSubtle, 13.dp)
        else Icon(HeroIcons.Send, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
    }
}
