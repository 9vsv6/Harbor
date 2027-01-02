package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Search
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.HarborSession
import app.harbor.android.data.Repository
import app.harbor.android.ui.profile.ProfileOverlay
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Harbor's community, laid out as Harbor PC 1.0.4's: Discover people (views/user-discovery.tsx,
 * its filter panel and profile-card grid), profile cards (views/profile/profile-card-panel.tsx),
 * messages (components/dm: inbox rows and the thread's bubbles), friends and watch-party invites.
 * Discovering people and reading profiles need no account; the rest uses your Harbor sign-in.
 * Nothing is kept on the device, so switching accounts leaves nothing of the last one behind.
 */

private val Danger = Color(0xFFE5534B)

private enum class SocialTab(val label: String) { People("People"), Friends("Friends"), Messages("Messages"), Invites("Invites") }

@Composable
fun SocialScreen(
    repository: Repository,
    onBack: (() -> Unit)?,
    onOpenMeta: ((app.harbor.android.data.Meta) -> Unit)? = null,
    onOpenSharedList: ((String, String) -> Unit)? = null,
) {
    val harbor by repository.accounts.harbor.collectAsState()
    var tab by rememberSaveable { mutableStateOf(SocialTab.People) }
    var profileOf by remember { mutableStateOf<String?>(null) }
    var chat by remember(harbor?.user?.id) { mutableStateOf<Pair<String, String>?>(null) }
    val unread = rememberUnread(repository, harbor)
    // Opened from a notification.
    val jump by SocialJump.pending.collectAsState()
    LaunchedEffect(jump) {
        val page = jump ?: return@LaunchedEffect
        SocialJump.pending.value = null
        profileOf = null
        when (page) {
            is SocialJump.Chat -> { tab = SocialTab.Messages; chat = page.id to page.name }
            SocialJump.Invites -> { chat = null; tab = SocialTab.Invites }
            SocialJump.Messages -> { chat = null; tab = SocialTab.Messages }
        }
    }

    Column(Modifier.fillMaxSize().harborPage().statusBarsPadding()) {
        val open = chat
        val account = harbor
        if (open != null && account != null) {
            key(account.user.id, open.first) {
                ChatView(repository, open.first, open.second, onBack = { chat = null })
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 16.dp, end = 16.dp, top = 8.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
            Text("Community", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, maxLines = 1, modifier = Modifier.weight(1f))
            harbor?.user?.let { me ->
                Row(
                    Modifier.clip(CircleShape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable { profileOf = me.handle ?: me.username }.padding(start = 4.dp, end = 13.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Avatar(app.harbor.android.data.HarborProfile.image(me.avatar), me.username, 28.dp)
                    Text("Your profile", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SocialTab.entries) { t -> PagePill(t.label, tab == t, unread.takeIf { t == SocialTab.Messages && it > 0 }) { tab = t } }
        }
        if (tab != SocialTab.People && harbor == null) {
            EmptyCard("Sign in to your Harbor account", "Settings → Account & setup → Harbor account. Then your friends, messages and invites appear here.")
            return@Column
        }
        when (tab) {
            SocialTab.People -> app.harbor.android.ui.discovery.UserDiscoveryContent(
                repository = repository,
                showHeader = false,
                onClose = null,
                onOpenProfile = { profileOf = it },
            )
            SocialTab.Friends -> FriendsTab(repository, harbor!!) { profileOf = it }
            SocialTab.Messages -> InboxTab(repository, harbor!!) { id, name -> chat = id to name }
            SocialTab.Invites -> InvitesTab(repository, harbor!!)
        }
    }
    profileOf?.let { handle ->
        key(handle, harbor?.user?.id) {
            ProfileOverlay(
                repository,
                handle,
                onChat = { id, name -> profileOf = null; chat = id to name },
                onOpenMeta = onOpenMeta?.let { openMeta -> { meta -> profileOf = null; openMeta(meta) } },
                onOpenSharedList = onOpenSharedList?.let { openList ->
                    { listHandle, listId -> profileOf = null; openList(listHandle, listId) }
                },
                onClose = { profileOf = null },
            )
        }
    }
}

/** Unread messages, checked every half minute while the screen is open. */
@Composable
private fun rememberUnread(repository: Repository, harbor: HarborSession?): Int {
    var unread by remember(harbor?.token) { mutableIntStateOf(0) }
    LaunchedEffect(harbor?.token) {
        if (harbor == null) return@LaunchedEffect
        while (true) {
            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.inbox(s.token) } }.onSuccess { unread = it.unread; app.harbor.android.data.notifications.NotificationCenter.messagesUnread(it.unread) }
            delay(30_000)
        }
    }
    return unread
}

// ---------------- Pieces in PC's style ----------------

/** PC's small rounded action (bg-elevated, text-xs, an icon and a word). */
@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, color: Color = HarborColors.Ink, background: Color = HarborColors.Elevated, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(CircleShape).background(background).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = color, modifier = Modifier.size(14.dp)) }
        Text(label, color = color, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EmptyCard(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp)).padding(vertical = 40.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.Groups, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(30.dp))
        Text(title, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (body.isNotEmpty()) Text(body, color = HarborColors.InkMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

private fun presenceColor(p: String?): Color? = when (p) { "online" -> Success; "away" -> null; "dnd" -> Danger; else -> Color(0xFF6E7681) }
private fun presenceLabel(p: String?) = when (p) { "online" -> "Online"; "away" -> "Away"; "dnd" -> "Do not disturb"; else -> "Offline" }

@Composable
private fun Avatar(url: String?, name: String, size: Dp, presence: String? = null) {
    Box {
        Box(Modifier.size(size).clip(CircleShape).background(HarborColors.Raised), contentAlignment = Alignment.Center) {
            // No picture: Stremio's default avatar, as PC's CatAvatar.
            val cat = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.stremio_default_avatar)
            AsyncImage(url, name, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(CircleShape), error = cat, fallback = cat)
        }
        presence?.let { p ->
            Box(Modifier.align(Alignment.BottomEnd).size(size / 3.6f).clip(CircleShape).background(HarborColors.Canvas).padding(2.dp)
                .clip(CircleShape).background(presenceColor(p) ?: HarborColors.Accent))
        }
    }
}

// ---------------- Friends ----------------

@Composable
private fun FriendsTab(repository: Repository, harbor: HarborSession, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var friends by remember(harbor.token) { mutableStateOf<List<HarborPeople.Friend>?>(null) }
    var pending by remember(harbor.token) { mutableStateOf<List<HarborPeople.Pending>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    var failure by remember(harbor.token) { mutableStateOf<String?>(null) }
    LaunchedEffect(harbor.token, reload) {
        catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.pending(s.token) } }.onSuccess { pending = it }
        catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.friends(s.token) } }
            .onSuccess { friends = it; failure = null }.onFailure { failure = it.message ?: "Could not load friends."; friends = emptyList() }
    }
    fun act(block: suspend (String) -> Unit) {
        scope.launch {
            catchingSocial { repository.accounts.withHarbor { s -> block(s.token) } }.onSuccess { reload++ }
                .onFailure { app.harbor.android.i18n.I18n.toast(context, it.message ?: "Something went wrong.", Toast.LENGTH_SHORT).show() }
        }
    }
    val list = friends.orEmpty().sortedBy { it.name.lowercase() }
    val online = list.filter { it.status == "online" || it.status == "away" || it.status == "dnd" }
    val offline = list - online.toSet()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 120.dp)) {
        if (pending.isNotEmpty()) {
            item { SectionLabel("Friend requests", pending.size) }
            items(pending, key = { "p" + it.edgeId }) { r ->
                FriendRow(r.avatar, r.name, "@${r.handle}", null, onOpen = { onOpen(r.handle) }) {
                    Pill(null, "Accept", color = HarborColors.OnAccent, background = HarborColors.Accent) { act { HarborPeople.accept(r.edgeId, it); app.harbor.android.ui.discovery.DiscoveryProfileCache.publishFriendStatus(harbor.user.id, r.handle, "friends") } }
                    Pill(null, "Decline", color = HarborColors.InkMuted) { act { HarborPeople.decline(r.edgeId, it); app.harbor.android.ui.discovery.DiscoveryProfileCache.publishFriendStatus(harbor.user.id, r.handle, "none") } }
                }
            }
        }
        val f = friends
        if (f == null) item { Text("Loading...", color = HarborColors.InkSubtle, modifier = Modifier.padding(8.dp)) }
        else if (failure != null) item { EmptyCard("Could not load friends.", failure!!) { Pill(null, "Try again") { reload++ } } }
        else if (f.isEmpty()) item { EmptyCard("No friends to show yet", "Find people in Discover people and add them.") }
        else {
            if (online.isNotEmpty()) {
                item { SectionLabel("Online now", online.size) }
                items(online, key = { "o" + it.handle }) { fr -> FriendRow(fr.avatar, fr.name, presenceLabel(fr.status) + (fr.slogan?.let { "  ·  $it" } ?: ""), fr.status, onOpen = { onOpen(fr.handle) }) }
            }
            if (offline.isNotEmpty()) {
                item { SectionLabel("Offline", offline.size) }
                val shown = if (showAll) offline else offline.take(12)
                items(shown, key = { "x" + it.handle }) { fr -> FriendRow(fr.avatar, fr.name, fr.slogan ?: "Offline", "offline", onOpen = { onOpen(fr.handle) }) }
                if (offline.size > 12 && !showAll) item { Text("Show ${offline.size - 12} more", color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { showAll = true }.padding(8.dp)) }
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String, count: Int) {
    Row(Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
        Text("$count", color = HarborColors.InkSubtle, fontSize = 11.sp)
    }
}

@Composable
private fun FriendRow(avatar: String?, name: String, line: String, presence: String?, onOpen: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(avatar, name, 40.dp, presence = presence)
        Column(Modifier.weight(1f)) {
            NameText(name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { actions() }
    }
}

// ---------------- Messages ----------------

/** "now", "5m", "3h", a weekday, else a date: PC's dmWhen. */
private fun dmWhen(iso: String): String {
    val at = runCatching { java.time.Instant.parse(iso) }.getOrNull() ?: return ""
    val minutes = java.time.Duration.between(at, java.time.Instant.now()).toMinutes()
    val zone = java.time.ZoneId.systemDefault()
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 24 * 60 -> "${minutes / 60}h"
        minutes < 7 * 24 * 60 -> at.atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("EEE"))
        else -> at.atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
    }
}

private fun dmClock(iso: String?) = iso?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }
    ?.atZone(java.time.ZoneId.systemDefault())?.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")).orEmpty()

@Composable
private fun InboxTab(repository: Repository, harbor: HarborSession, onOpen: (String, String) -> Unit) {
    var inbox by remember(harbor.token) { mutableStateOf<HarborPeople.Inbox?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var failure by remember(harbor.token) { mutableStateOf<String?>(null) }
    LaunchedEffect(harbor.token) {
        while (true) {
            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.inbox(s.token) } }.onSuccess { inbox = it; failure = null }
                .onFailure { failure = it.message ?: "Could not load messages."; if (inbox == null) inbox = HarborPeople.Inbox(emptyList(), 0) }
            delay(15_000)
        }
    }
    val q = query.trim().lowercase()
    val list = inbox?.conversations?.filter { q.isEmpty() || (it.other?.name ?: "").lowercase().contains(q) || (it.other?.handle ?: "").lowercase().contains(q) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search messages", color = HarborColors.InkSubtle, fontSize = 13.sp)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.sp), cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth())
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp), contentPadding = PaddingValues(bottom = 120.dp)) {
            when {
                list == null -> items(5) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(HarborColors.Elevated))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.width(110.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Elevated))
                            Box(Modifier.width(200.dp).height(10.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Elevated))
                        }
                    }
                }
                failure != null && list.isEmpty() -> item { EmptyCard("Could not load messages.", failure!!) }
                list.isEmpty() -> item {
                    EmptyCard(if (q.isNotEmpty()) "No conversations match that search" else "No messages yet",
                        if (q.isNotEmpty()) "Try another name or handle." else "Start a private conversation with someone on Harbor: open their profile and tap Message.")
                }
                else -> items(list, key = { it.id }) { c ->
                    val name = c.other?.name ?: "Unknown user"
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(c.id, name) }.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Avatar(c.other?.avatar, name, 40.dp, presence = c.presence)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = if (c.unread > 0) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(dmWhen(c.at), color = HarborColors.InkSubtle, fontSize = 10.5.sp)
                            }
                            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text((if (c.lastMine && c.last != "Message deleted") "You: " else "") + (c.last ?: "No messages yet"),
                                    color = if (c.unread > 0) HarborColors.InkMuted else HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (c.unread > 0) Box(Modifier.padding(start = 6.dp).clip(CircleShape).background(HarborColors.Accent).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                    Text(if (c.unread > 99) "99+" else "${c.unread}", color = HarborColors.OnAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🔥")

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatView(repository: Repository, conversationId: String, name: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember(conversationId) { mutableStateOf<List<HarborPeople.Message>?>(null) }
    var older by remember(conversationId) { mutableStateOf<String?>(null) }
    var haveFirstPage by remember(conversationId) { mutableStateOf(false) }
    var loadingOlder by remember(conversationId) { mutableStateOf(false) }
    var draft by remember(conversationId) { mutableStateOf("") }
    var reacting by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    androidx.activity.compose.BackHandler(onBack = onBack)
    LaunchedEffect(conversationId) {
        while (true) {
            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.messages(conversationId, s.token) } }
                .onSuccess { page ->
                    val fresh = HarborPeople.mergeMessages(messages, page.messages)
                    if (fresh != messages) messages = fresh
                    if (!haveFirstPage) {
                        older = page.next
                        haveFirstPage = true
                    }
                    catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.markRead(conversationId, s.token) } }
                }
                .onFailure { if (messages == null) messages = emptyList() }
            delay(8_000)
        }
    }
    LaunchedEffect(messages?.lastOrNull()?.id) { messages?.size?.takeIf { it > 0 }?.let { listState.animateScrollToItem(it + if (older != null) 0 else -1) } }
    fun react(m: HarborPeople.Message, emoji: String) {
        val on = m.reactions.none { it.emoji == emoji && it.mine }
        scope.launch {
            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.react(m.id, emoji, on, s.token) } }
                .onSuccess { updated -> updated?.let { u -> messages = messages?.map { if (it.id == u.id) u else it } } }
        }
    }
    Column(Modifier.fillMaxSize()) {
        // PC's thread header: back, avatar and name.
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to conversations", tint = HarborColors.InkMuted) }
            Avatar(null, name, 32.dp)
            NameText(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            older?.let { cursor ->
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Pill(Icons.Rounded.ArrowUpward, "Load older messages", color = HarborColors.InkMuted, enabled = !loadingOlder) {
                            loadingOlder = true
                            scope.launch {
                                try {
                                    catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.messages(conversationId, s.token, cursor) } }
                                        .onSuccess { page ->
                                            messages = HarborPeople.mergeMessages(page.messages, messages.orEmpty())
                                            older = page.next
                                        }
                                } finally {
                                    loadingOlder = false
                                }
                            }
                        }
                    }
                }
            }
            val list = messages
            if (list != null && list.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No messages yet", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Say hello. Messages here are private between the two of you.", color = HarborColors.InkSubtle, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                }
            }
            items(list.orEmpty(), key = { it.id }) { m ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    Column(Modifier.fillMaxWidth(0.8f), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                        val ink = if (m.mine) HarborColors.OnAccent else HarborColors.Ink
                        Column(
                            Modifier.clip(RoundedCornerShape(16.dp))
                                .then(if (m.mine) Modifier.background(HarborColors.Accent) else Modifier.background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)))
                                .combinedClickable(onClick = {}, onLongClick = { if (!m.deleted) reacting = m.id })
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            m.share?.let { s ->
                                Row(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(ink.copy(alpha = 0.1f)).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    s.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(28.dp, 40.dp).clip(RoundedCornerShape(4.dp))) }
                                    Text(s.title ?: s.id, color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (m.deleted) Text("Message deleted", color = ink.copy(alpha = 0.7f), fontSize = 13.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                            else Text(m.body, color = ink, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                        if (m.reactions.isNotEmpty()) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            m.reactions.forEach { r ->
                                Text("${r.emoji} ${r.count}", fontSize = 12.sp, color = HarborColors.Ink,
                                    modifier = Modifier.clip(CircleShape).background(if (r.mine) HarborColors.Accent.copy(alpha = 0.2f) else HarborColors.Elevated)
                                        .border(1.dp, if (r.mine) HarborColors.Accent.copy(alpha = 0.5f) else HarborColors.EdgeSoft, CircleShape)
                                        .clickable { react(m, r.emoji) }.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        Text(dmClock(m.at) + if (m.edited && !m.deleted) " · edited" else "", color = HarborColors.InkSubtle, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                        if (reacting == m.id) Row(
                            Modifier.padding(top = 4.dp).clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape).padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QUICK_REACTIONS.forEach { e -> Text(e, fontSize = 20.sp, modifier = Modifier.clip(CircleShape).clickable { reacting = null; react(m, e) }.padding(6.dp)) }
                            Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkSubtle, modifier = Modifier.size(28.dp).clip(CircleShape).clickable { reacting = null }.padding(6.dp))
                        }
                    }
                }
            }
        }
        // PC's composer: a pill text box and the round accent send button.
        Row(Modifier.fillMaxWidth().padding(bottom = LocalRadioRoom.current).padding(12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp, max = 140.dp).clip(RoundedCornerShape(20.dp)).background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (draft.isEmpty()) Text(app.harbor.android.i18n.I18n.with("Message {name}", name), color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                BasicTextField(draft, { draft = it.take(2000) }, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.5.sp), cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth())
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(HarborColors.Accent.copy(alpha = if (draft.isBlank() || sending) 0.4f else 1f))
                    .clickable(enabled = draft.isNotBlank() && !sending) {
                        val submittedDraft = draft
                        val body = submittedDraft.trim()
                        sending = true
                        scope.launch {
                            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.send(conversationId, body, s.token) } }
                                .onSuccess { sent ->
                                    if (draft == submittedDraft) draft = ""
                                    sent?.let { messages = HarborPeople.mergeMessages(messages, listOf(it)) }
                                }
                                .onFailure { app.harbor.android.i18n.I18n.toast(context, it.message ?: "Couldn't send the message.", Toast.LENGTH_SHORT).show() }
                            sending = false
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ArrowUpward, "Send", tint = HarborColors.OnAccent, modifier = Modifier.size(18.dp)) }
        }
    }
}

// ---------------- Watch party invitations ----------------

@Composable
private fun InvitesTab(repository: Repository, harbor: HarborSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var invites by remember(harbor.token) { mutableStateOf<List<HarborPeople.Invite>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(harbor.token, reload) {
        catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.invites(s.token) } }.onSuccess { invites = it }.onFailure { invites = emptyList() }
    }
    val pending = invites?.filter { it.incoming && it.status == "pending" && !it.expired }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 120.dp)) {
        when {
            pending == null -> item { Text("Loading...", color = HarborColors.InkSubtle) }
            pending.isEmpty() -> item { EmptyCard("No pending invitations.", "Recently declined or expired invitations are not shown again.") }
            else -> items(pending, key = { it.id }) { inv ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    inv.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(46.dp, 68.dp).clip(RoundedCornerShape(8.dp))) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(inv.from?.name ?: "Someone", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(inv.title?.let { "Invited you to watch $it" } ?: "Invited you to a watch party", color = HarborColors.InkMuted, fontSize = 12.5.sp)
                        Text(app.harbor.android.i18n.I18n.with("Room {name}", inv.roomCode.toString()), color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        Text("Join the party from Harbor on PC.", color = HarborColors.InkSubtle, fontSize = 11.sp)
                    }
                    Pill(null, "Decline", color = HarborColors.InkMuted) {
                        scope.launch {
                            catchingSocial { repository.accounts.withHarbor { s -> HarborPeople.declineInvite(inv.id, s.token) } }.onSuccess { reload++ }
                                .onFailure { app.harbor.android.i18n.I18n.toast(context, app.harbor.android.i18n.I18n.tr("That invitation could not be handled."), Toast.LENGTH_SHORT).show() }
                        }
                    }
                }
            }
        }
    }
}

private inline fun <T> catchingSocial(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
