package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.HarborPeople
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.Repository
import app.harbor.android.data.notifications.BellCategories
import app.harbor.android.data.notifications.BellItem
import app.harbor.android.data.notifications.BellState
import app.harbor.android.data.notifications.HarborNotifications
import app.harbor.android.data.notifications.NotificationCenter
import app.harbor.android.data.notifications.SystemNotifications
import app.harbor.android.data.notifications.attempt
import app.harbor.android.data.notifications.harborCall
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import java.text.DateFormat
import java.util.Date

/*
 * Harbor's notification centre (PC components/notification-center): opened from your picture's menu,
 * which carries the unread count: a sheet on phones, a card beside the rail on tablets.
 */

/** Community, opened at a conversation or the invites, from a notification. */
internal object SocialJump {
    sealed interface Page
    data class Chat(val id: String, val name: String) : Page
    data object Invites : Page
    data object Messages : Page

    val pending = kotlinx.coroutines.flow.MutableStateFlow<Page?>(null)
}

/** What waits for you on Harbor, on the corner of your picture: notifications and unread messages. */
@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier.defaultMinSize(minWidth = 18.dp).height(18.dp).clip(CircleShape).background(HarborColors.Accent).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else count.toString(), color = HarborColors.OnAccent, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private sealed interface BellPage {
    data object Feed : BellPage
    data object Choices : BellPage
    data class Detail(val item: BellItem) : BellPage
}

@Composable
internal fun NotificationPanel(repository: Repository, tablet: Boolean, onOpenProfile: (String) -> Unit, onOpenCommunity: () -> Unit, onOpenShow: (app.harbor.android.data.Meta) -> Unit) {
    if (!NotificationCenter.open) return
    val state by NotificationCenter.state.collectAsState()
    if (state.account == null) return
    val context = LocalContext.current
    var page by remember { mutableStateOf<BellPage>(BellPage.Feed) }
    val session by repository.accounts.harbor.collectAsState()
    fun close() { NotificationCenter.open = false }
    fun back() { if (page == BellPage.Feed) close() else page = BellPage.Feed }
    // PC: opening looks for new ones, and closing marks what was listed as read.
    LaunchedEffect(Unit) {
        NotificationCenter.refreshNow(repository)
        SystemNotifications.clearSocial(context)
    }
    DisposableEffect(Unit) { onDispose { NotificationCenter.markAllRead(repository) } }
    fun ownProfile() { (session?.user?.handle ?: session?.user?.username)?.let { close(); onOpenProfile(it) } }
    fun community(jump: SocialJump.Page) { SocialJump.pending.value = jump; close(); onOpenCommunity() }
    fun openItem(item: BellItem) = when {
        item.kind == NotificationCenter.EPISODE -> { close(); onOpenShow(app.harbor.android.data.Meta(id = item.targetId.orEmpty(), type = "series", name = item.title.orEmpty(), poster = item.cover)) }
        item.kind == "watch_party_invite" -> community(SocialJump.Invites)
        // A group opens from your own profile here.
        item.entityType == "group" -> ownProfile()
        else -> page = BellPage.Detail(item)
    }

    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FillDialogWindow(underSystemBars = true)
        Box(
            Modifier.fillMaxSize().background(Color(0x73000000)).clickable(remember { MutableInteractionSource() }, null, onClick = ::close)
                .then(if (tablet) Modifier.systemBarsPadding() else Modifier).displayCutoutPadding(),
        ) {
            val sideways = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
            val shape = if (tablet) RoundedCornerShape(20.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            Column(
                (if (tablet) Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 66.dp, bottom = 16.dp).width(420.dp).heightIn(max = 680.dp)
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(if (sideways) 0.94f else 0.86f))
                    .glassWindow(shape, HarborColors.Surface, HarborColors.EdgeSoft)
                    // Taps on the panel stay on it.
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .then(if (tablet) Modifier else Modifier.navigationBarsPadding()),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = if (page == BellPage.Feed) 20.dp else 8.dp, end = 8.dp, top = 8.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (page != BellPage.Feed) PanelIcon(rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack), "Back", ::back)
                    Text(if (page == BellPage.Choices) "Notification settings" else "Notifications", color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (page == BellPage.Feed) PanelIcon(painterResource(R.drawable.nav_settings), "Notification settings") { page = BellPage.Choices }
                    PanelIcon(rememberVectorPainter(Icons.Rounded.Close), "Close", ::close)
                }
                when (val shown = page) {
                    BellPage.Feed -> BellFeed(repository, state, onOpenProfile = { close(); onOpenProfile(it) }, onOpen = ::openItem)
                    BellPage.Choices -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
                        Text("Choose what your notifications list. What you turn off doesn't count on your picture.", color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 18.dp))
                        SettingsFlow {
                            BellCategories.shown.groupBy { it.group }.forEach { (group, categories) ->
                                SettingsGroup {
                                    SettingsLabel(group)
                                    categories.forEach { c -> ToggleRow(c.label, null, BellCategories.on(c.id, state.preferences)) { NotificationCenter.setPreference(repository, c.id, it) } }
                                }
                            }
                        }
                        if (state.syncFailed) SyncFailed()
                    }
                    is BellPage.Detail -> BellDetail(
                        repository, shown.item,
                        onOwnProfile = ::ownProfile,
                        onOpenProfile = { close(); onOpenProfile(it) },
                        onDismissItem = { NotificationCenter.dismiss(listOf(shown.item.id)); page = BellPage.Feed },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SyncFailed() = Text(
    "Saved on this device. Could not sync your notification settings. Try again.", color = HarborColors.Accent, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp),
)

@Composable
private fun PanelIcon(icon: Painter, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, I18n.tr(label), tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PanelPill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (primary) HarborColors.Accent else HarborColors.Elevated).clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) HarborColors.OnAccent else HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun BellFeed(repository: Repository, state: BellState, onOpenProfile: (String) -> Unit, onOpen: (BellItem) -> Unit) {
    val context = LocalContext.current
    if (state.requests.isEmpty() && state.visible.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.loaded) {
                Icon(painterResource(R.drawable.set_bell), null, tint = HarborColors.InkSubtle, modifier = Modifier.size(34.dp))
                Text("You are all caught up.", color = HarborColors.InkMuted, fontSize = 14.5.sp, textAlign = TextAlign.Center)
            } else CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.visible.isNotEmpty()) item(key = "actions") {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.visible.any { !it.read }) PanelPill("Mark all read") { NotificationCenter.markAllRead(repository) }
                PanelPill("Clear all") { NotificationCenter.clearAll(repository) }
            }
        }
        if (state.requests.isNotEmpty()) {
            item(key = "requests") { PanelLabel("Friend requests") }
            items(state.requests, key = { "f:" + it.edgeId }) { request ->
                RequestRow(request, onOpen = { onOpenProfile(request.handle) }) { accept ->
                    NotificationCenter.answer(repository, request, accept) { message ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            app.harbor.android.i18n.I18n.toast(context, I18n.tr(message ?: "Something went wrong."), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            if (state.visible.isNotEmpty()) item(key = "earlier") { PanelLabel("Earlier") }
        }
        items(state.visible, key = { it.id }) { item -> BellRow(item, onOpen = { onOpen(item) }) { NotificationCenter.dismiss(listOf(item.id)) } }
    }
}

@Composable
private fun PanelLabel(text: String) =
    Text(text, color = HarborColors.InkSubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp))

@Composable
private fun RequestRow(request: HarborPeople.Pending, onOpen: () -> Unit, onAnswer: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.55f)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoundPicture(request.avatar, 40.dp)
            Column(Modifier.weight(1f)) {
                androidx.compose.material3.Text(request.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                androidx.compose.material3.Text("@${request.handle}", color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelPill("Accept", primary = true) { onAnswer(true) }
            PanelPill("Decline") { onAnswer(false) }
        }
    }
}

@Composable
private fun RoundPicture(url: String?, size: Dp) {
    val fallback = painterResource(R.drawable.stremio_default_avatar)
    AsyncImage(HarborProfile.image(url), null, contentScale = ContentScale.Crop, error = fallback, fallback = fallback, modifier = Modifier.size(size).glass(CircleShape, HarborColors.Raised))
}

/** Its poster or theme cover, else who did it, else the bell. */
@Composable
private fun BellPicture(item: BellItem, size: Dp) {
    when {
        item.cover != null -> AsyncImage(HarborProfile.image(item.cover), null, contentScale = ContentScale.Crop, modifier = Modifier.width(size).height(size * if (item.theme) 1f else 1.4f).glass(RoundedCornerShape(8.dp), HarborColors.Raised))
        item.actorAvatar != null -> RoundPicture(item.actorAvatar, size)
        else -> Box(Modifier.size(size).glass(CircleShape, HarborColors.Raised), contentAlignment = Alignment.Center) {
            Icon(painterResource(if (item.kind == "badge-received") R.drawable.set_badge_check else R.drawable.set_bell), null, tint = HarborColors.Accent, modifier = Modifier.size(size * 0.45f))
        }
    }
}

@Composable
private fun BellRow(item: BellItem, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val words = bellText(item)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (item.read) Color.Transparent else HarborColors.Accent.copy(alpha = 0.10f))
            .clickable(onClick = onOpen).padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BellPicture(item, 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (!item.read) Box(Modifier.size(7.dp).clip(CircleShape).background(HarborColors.Accent))
                androidx.compose.material3.Text(words.heading, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            words.detail?.let { androidx.compose.material3.Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            androidx.compose.material3.Text(bellTime(item.at), color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        PanelIcon(rememberVectorPainter(Icons.Rounded.Close), "Dismiss notification", onDismiss)
    }
}

@Composable
private fun BellDetail(repository: Repository, item: BellItem, onOwnProfile: () -> Unit, onOpenProfile: (String) -> Unit, onDismissItem: () -> Unit) {
    val words = bellText(item)
    val reviewId = item.text("reviewId")?.takeIf { item.kind == "review_reaction" || item.kind == "review_comment" }
    var review by remember(item.id) { mutableStateOf<HarborNotifications.ReviewText?>(null) }
    var revealed by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(reviewId) {
        if (reviewId != null) review = attempt { repository.harborCall { HarborNotifications.review(reviewId, it.token) } }.getOrNull()
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BellPicture(item, 72.dp)
        androidx.compose.material3.Text(words.heading, color = HarborColors.Ink, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        words.detail?.let { androidx.compose.material3.Text(it, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 22.sp) }
        (item.text("commentBody") ?: item.text("commentPreview"))?.let { Quote(it) }
        review?.let { r ->
            r.review?.let { text ->
                PanelLabelPlain("Your review")
                if (r.spoiler && !revealed) PanelPill("Show spoiler") { revealed = true } else Quote(text)
            }
        }
        if (item.at > 0) androidx.compose.material3.Text(DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, I18n.locale).format(Date(item.at)), color = HarborColors.InkSubtle, fontSize = 12.5.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val who = item.actorHandle
            when {
                item.kind == "badge-received" -> PanelPill("View badges", primary = true, onClick = onOwnProfile)
                who != null -> PanelPill("View profile", primary = true) { onOpenProfile(who) }
                item.kind == "comment" && !item.theme || item.kind == "friend-accepted" || item.kind == "mention" -> PanelPill("View profile", primary = true, onClick = onOwnProfile)
            }
            PanelPill("Dismiss", onClick = onDismissItem)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun PanelLabelPlain(text: String) = Text(text, color = HarborColors.InkSubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)

/** What someone wrote: shown as written, never looked up in the translations. */
@Composable
private fun Quote(text: String) = androidx.compose.material3.Text(
    text, color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 21.sp,
    modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp), HarborColors.Elevated).padding(14.dp),
)
