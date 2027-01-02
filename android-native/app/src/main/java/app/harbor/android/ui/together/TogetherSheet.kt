package app.harbor.android.ui.together

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.harbor.android.R
import app.harbor.android.data.together.DropPolicy
import app.harbor.android.data.together.Participant
import app.harbor.android.data.together.Relay
import app.harbor.android.data.together.RoomClient
import app.harbor.android.data.together.RoomCodes
import app.harbor.android.data.together.RoomConnection
import app.harbor.android.data.together.RoomInvite
import app.harbor.android.data.together.RoomOptions
import app.harbor.android.data.together.RoomSnapshot
import app.harbor.android.data.together.SyncState
import app.harbor.android.data.together.Together
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.appFont
import app.harbor.android.perf.Perf
import app.harbor.android.ui.FillDialogWindow
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.rememberTvTyping
import app.harbor.android.ui.tvFieldRing
import kotlinx.coroutines.delay
import app.harbor.android.ui.theme.solid

internal fun copy(context: Context, value: String, said: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Harbor", value))
    I18n.toast(context, said, Toast.LENGTH_SHORT).show()
}

/** Watch Together's panel (PC together-modal.tsx): start or join a room, then who is in it and the chat. */
@Composable
internal fun TogetherSheet(onSettings: (() -> Unit)? = null, onClose: () -> Unit) {
    val room by Together.client.snapshot.collectAsState()
    LaunchedEffect(room.participants, Together.chat.collectAsState().value) { Together.unread.value = false }
    val link = Together.link.collectAsState().value
    val enabled = Together.settings.collectAsState().value.relayUrl.isNotEmpty()
    var inviting by remember { mutableStateOf(false) }
    val invitePage = inviting && link == null
    Popover(if (invitePage) "Invite via link" else "Watch together", onClose, action = { if (link == null) InvitePill(inviting) { inviting = !inviting } }) {
        when {
            link != null -> LinkQuestion(link, room)
            invitePage -> Invite { inviting = false }
            room.inRoom -> InRoom(room, onSettings, onClose)
            enabled -> Outside()
            else -> NeedsRelay(onSettings)
        }
    }
}

// PC's --radius-md, -lg and -xl, and its text sizes, at the size the tablet shows them.
private val PopoverShape = RoundedCornerShape(11.dp)
private val FieldShape = RoundedCornerShape(15.dp)
private val WideShape = RoundedCornerShape(22.dp)
private val Quiet get() = HarborColors.Tint.copy(alpha = 0.06f)

/** PC's popover: under the top bar's button, at the end of the screen. A tap beside it or Back closes it. */
@Composable
private fun Popover(title: String, onClose: () -> Unit, action: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val leaving = remember { mutableStateOf(false) }
    // Measured in the page's window: the popover's own only hears of the system bars once it is up, and it dropped by their height.
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val shown = remember { MutableTransitionState(!Perf.motion) }.apply { if (!leaving.value) targetState = true }
    val close = { if (Perf.motion) { leaving.value = true; shown.targetState = false } else onClose() }
    LaunchedEffect(shown.isIdle, shown.currentState) { if (leaving.value && shown.isIdle && !shown.currentState) onClose() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FillDialogWindow(underSystemBars = true)
        // PC doesn't darken the page behind it.
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.run {
                setDimAmount(0f)
                // The panel moves by itself: the system's own dialog animation on top of it made it jump.
                setWindowAnimations(0)
            }
        }
        val low = LocalConfiguration.current.screenHeightDp < 480
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = close).padding(bars).consumeWindowInsets(bars).imePadding()) {
            AnimatedVisibility(
                shown, Modifier.align(Alignment.TopEnd).padding(start = 16.dp, end = 16.dp, top = if (low) 12.dp else 78.dp, bottom = 12.dp),
                enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { -it / 24 },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { -it / 24 },
            ) {
                Column(
                    Modifier.widthIn(max = 444.dp).fillMaxWidth().shadow(18.dp, PopoverShape).glassWindow(PopoverShape, HarborColors.Elevated)
                        // Taps on the panel stay on it.
                        .clickable(remember { MutableInteractionSource() }, null) {}
                        .verticalScroll(rememberScrollState()).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        action()
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun InvitePill(on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(36.dp).solid(CircleShape, if (on) HarborColors.Solid else Color.Transparent).tvFieldRing(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 13.dp),
    contentAlignment = Alignment.Center,
) {
    NameText(I18n.tr("Invite").uppercase(I18n.locale), color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = if (I18n.rtl) 0.sp else 1.9.sp)
}

@Composable
private fun Small(text: String, color: Color = HarborColors.InkSubtle) =
    NameText(I18n.tr(text).uppercase(I18n.locale), color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = if (I18n.rtl) 0.sp else 0.6.sp)

/** A darker part of the panel. */
@Composable
private fun Part(gap: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().glass(FieldShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f)).padding(horizontal = 15.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(gap), content = content)

/** PC's three buttons: the white one across the panel, and the quiet ones. */
@Composable
private fun WhiteButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, shape: Shape = FieldShape, height: Dp = 44.dp, enabled: Boolean = true, onClick: () -> Unit) =
    PlainButton(text, modifier, icon, shape, height, enabled, HarborColors.Solid, HarborColors.OnSolid, onClick)

@Composable
private fun QuietButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, ink: Color = HarborColors.InkMuted, onClick: () -> Unit) =
    PlainButton(text, modifier, icon, FieldShape, 44.dp, enabled, Quiet, ink, onClick)

@Composable
private fun PlainButton(text: String, modifier: Modifier, icon: ImageVector?, shape: Shape, height: Dp, enabled: Boolean, back: Color, ink: Color, onClick: () -> Unit) = Row(
    modifier.heightIn(min = height).alpha(if (enabled) 1f else 0.4f).solid(shape, back).tvFieldRing(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
) {
    if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
    Text(text, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** PC's dark field without a border; [spaced]: a room code, centred with its letters apart. */
@Composable
private fun DarkField(value: String, hint: String, modifier: Modifier = Modifier, spaced: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions.Default, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val typing = rememberTvTyping()
    val style = TextStyle(
        fontFamily = if (spaced) FontFamily.Monospace else appFont(), color = HarborColors.Ink, fontSize = if (spaced) 17.sp else 15.sp,
        letterSpacing = if (spaced) 5.sp else 0.sp, textAlign = if (spaced) TextAlign.Center else TextAlign.Start, textDirection = if (spaced) TextDirection.Ltr else TextDirection.Content,
    )
    Box(modifier.heightIn(min = 44.dp).glass(FieldShape, HarborColors.Canvas).tvFieldRing(FieldShape).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) androidx.compose.material3.Text(hint, style = style, color = HarborColors.InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().then(typing.modifier), singleLine = true, readOnly = !typing.active, textStyle = style,
            keyboardOptions = keyboard, keyboardActions = KeyboardActions(onAny = { onDone() }), cursorBrush = SolidColor(HarborColors.Accent),
        )
    }
}

/** A link opened from outside Harbor changes the relay and joins a room: both only on a yes. */
@Composable
private fun LinkQuestion(link: RoomInvite, room: RoomSnapshot) {
    if (room.inRoom && room.room == link.room) { LaunchedEffect(link) { Together.link.value = null }; return }
    Text("Join this room?", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Part(gap = 6.dp) {
        Small("Room code")
        Code(link.room)
        NameText(
            if (Relay.isPublic(link.relayUrl)) say("Harbor's public relay") else say("Relay") + "\n\u200E" + link.relayUrl,
            color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        QuietButton("Cancel", Modifier.weight(1f)) { Together.link.value = null }
        WhiteButton("Join", Modifier.weight(1f)) { Together.link.value = null; Together.join(link) }
    }
}

/** What was typed or pasted beside "Join": a room's code, or an invite link with its relay. */
@Composable
private fun JoinRow(codes: Boolean) {
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    val invite = remember(typed) { RoomInvite.parse(typed.trim()) }
    val ready = invite != null || codes && typed.length == RoomCodes.LENGTH
    fun join() = when {
        invite != null -> Together.link.value = invite
        ready -> Together.join(typed)
        else -> {}
    }
    val isLink = ':' in typed || '/' in typed
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            DarkField(
                typed, if (codes) "ABCD23" else I18n.tr("Paste invite link"), Modifier.weight(1f), spaced = codes && !isLink,
                keyboard = KeyboardOptions(capitalization = if (codes) KeyboardCapitalization.Characters else KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Go), onDone = ::join,
            ) { typed = if (!codes || ':' in it || '/' in it) it.trim() else RoomCodes.normalize(it) }
            QuietButton("Join", enabled = ready, ink = HarborColors.Ink, onClick = ::join)
        }
        if (codes) Text(
            "or paste an invite link", color = HarborColors.InkSubtle, fontSize = 12.sp,
            // On PC only words; a tap here takes the link that was copied.
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).tvFieldRing(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                val text = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                val link = RoomInvite.parse(text)
                if (link == null) I18n.toast(context, "There's no invite link on your clipboard.", Toast.LENGTH_SHORT).show() else Together.link.value = link
            }.padding(horizontal = 5.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun NeedsRelay(onSettings: (() -> Unit)?) {
    Part(gap = 5.dp) {
        Text("Watch Together needs a relay.", color = HarborColors.Ink, fontSize = 14.5.sp)
        Text(
            "A relay is a tiny Cloudflare Worker that passes play/pause/seek messages between you and your friends. No video data ever touches it. Deploy your own in one click (free tier is plenty), or paste a friend's invite link to use theirs.",
            color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 20.sp,
        )
    }
    WhiteButton("Use Harbor's public relay", Modifier.fillMaxWidth(), shape = WideShape, height = 49.dp) { Together.useRelay(Relay.PUBLIC) }
    if (onSettings != null) QuietButton("Deploy mine instead", Modifier.fillMaxWidth(), onClick = onSettings)
    OrJoin()
    JoinRow(codes = false)
}

@Composable
private fun Outside() {
    val settings by Together.settings.collectAsState()
    Together.rejoinable()?.let { saved ->
        Row(Modifier.fillMaxWidth().glass(FieldShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f)).padding(start = 15.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Rejoin watch party", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                NameText(saved.room, color = HarborColors.InkMuted, fontSize = 13.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
            }
            QuietButton("Rejoin", ink = HarborColors.Ink) { Together.rejoin() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Small("Your name")
        // Its own words while typing: a cleared field mustn't fill up with the guest name again.
        var name by remember { mutableStateOf(settings.name) }
        DarkField(name, Together.shownName, Modifier.fillMaxWidth()) { name = it.take(RoomClient.MAX_NAME); Together.update { s -> s.copy(name = name.trim()) } }
    }
    WhiteButton("Start a new room", Modifier.fillMaxWidth(), Icons.Rounded.Add, WideShape, 49.dp) { Together.create() }
    OrJoin()
    JoinRow(codes = true)
}

/** "OR JOIN" between two lines. */
@Composable
private fun OrJoin() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
    Box(Modifier.weight(1f).height(1.dp).background(HarborColors.EdgeSoft))
    Small("or join")
    Box(Modifier.weight(1f).height(1.dp).background(HarborColors.EdgeSoft))
}

/** PC together-modal/invite-panel.tsx, with the system's own share sheet beside copying. */
@Composable
private fun Invite(onBack: () -> Unit) {
    val context = LocalContext.current
    val link = Together.roomInvite()?.webLink()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    Column(Modifier.fillMaxWidth().glass(WideShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), PanelEdge).padding(15.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        if (link == null) {
            Text("Start a room first.", color = HarborColors.Ink, fontSize = 14.5.sp)
            Text("Once you're in a room you can copy a link that joins anyone instantly: it sets the relay URL and the room code in one click.", color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
            Text("Back", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(FieldShape).tvFieldRing(FieldShape).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 4.dp, vertical = 8.dp))
            return@Column
        }
        Small("Invite link")
        NameText(
            "\u200E$link", color = HarborColors.Ink, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().glass(FieldShape, HarborColors.Canvas, PanelEdge).padding(horizontal = 13.dp, vertical = 13.dp),
        )
        WhiteButton(if (copied) "Link copied" else "Copy invite link", Modifier.fillMaxWidth(), if (copied) Icons.Rounded.Check else Icons.Rounded.Link) { copy(context, link, "Link copied"); copied = true }
        QuietButton("Share", Modifier.fillMaxWidth(), Icons.Rounded.Share) {
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null)) }
        }
        Text(
            "Anyone who opens this link gets the relay URL and room code set automatically. Works in the browser too: no install required for the joiner.",
            color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InRoom(room: RoomSnapshot, onSettings: (() -> Unit)?, onClose: () -> Unit) {
    val context = LocalContext.current
    val hosting = room.hostId == null || room.hostId == Together.client.clientId
    when (room.connection) {
        RoomConnection.Failed -> {
            Problem(room.failure?.words(room.failureCode).orEmpty())
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                QuietButton("Leave room", Modifier.weight(1f)) { Together.leave() }
                WhiteButton("Try again", Modifier.weight(1f)) { Together.client.retry() }
            }
            return
        }
        RoomConnection.Connecting -> Text("Connecting…", color = HarborColors.InkMuted, fontSize = 14.sp)
        RoomConnection.Reconnecting -> Text("Reconnecting…", color = HarborColors.InkMuted, fontSize = 14.sp)
        else -> {}
    }
    if (room.joined && Relay.needsUpdate(room.relayUrl, room.relayVersion)) Part {
        Text("Relay outdated. Your self-hosted relay is running an older version.", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
        Text("Redeploy it to get the latest Watch Together fixes. Harbor's public relay updates on its own.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
        if (onSettings != null) QuietButton("Open relay settings", onClick = onSettings)
    }

    room.state?.takeIf { it.mediaId != null }?.let { state ->
        val latest = Together.latest.collectAsState().value
        val opens = !hosting && latest?.invite?.mediaKey == state.mediaKey && Together.client.playingKey != state.mediaKey
        NowWatching(state, if (opens) ({ Together.offerAgain(); onClose() }) else null)
    }

    Row(Modifier.fillMaxWidth().glass(FieldShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f)).padding(start = 15.dp, end = 11.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Small("Room code")
            Code(room.room.orEmpty())
        }
        SquareButton(painterResource(R.drawable.player_copy), "Copy room code") { copy(context, room.room.orEmpty(), "Copied") }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NameText(say("{n} watching", "n" to room.participants.size).uppercase(I18n.locale), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = if (I18n.rtl) 0.sp else 0.6.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { room.participants.forEach { Person(it, room) } }
    }
    Chat(room)
    if (hosting) Options(room)
    QuietButton("Leave room", Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Logout) { Together.leave() }
}

/** PC together-modal/return-to-video.tsx: what the room plays; [onOpen] goes to it. */
@Composable
private fun NowWatching(state: SyncState, onOpen: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().clip(WideShape).background(HarborColors.Accent.copy(alpha = 0.1f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.4f), WideShape).tvFieldRing(WideShape)
        .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier).padding(9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp),
) {
    Box(Modifier.size(36.dp, 53.dp).glass(PopoverShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f))) {
        state.posterUrl?.let { coil.compose.AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        NameText(I18n.tr("Now watching").uppercase(I18n.locale), color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (I18n.rtl) 0.sp else 1.7.sp)
        NameText(state.mediaTitle.orEmpty(), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        state.episode?.let { NameText(say("S{season} · E{episode}", "season" to it.season, "episode" to it.episode), color = HarborColors.InkSubtle, fontSize = 12.sp) }
    }
    if (onOpen != null) Box(Modifier.padding(end = 4.dp).size(40.dp).solid(CircleShape, HarborColors.Solid), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, "Join", tint = HarborColors.OnSolid, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SquareButton(icon: Painter, label: String, solid: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).alpha(if (enabled) 1f else 0.4f).solid(FieldShape, if (solid) HarborColors.Solid else Quiet).tvFieldRing(FieldShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = if (solid) HarborColors.OnSolid else HarborColors.InkMuted, modifier = Modifier.size(17.dp)) }

private fun tint(color: String?): Color = color?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: HarborColors.Raised

@Composable
private fun Initial(name: String, color: Color, size: Int) = Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
    NameText(name.trim().take(1).uppercase(), color = if (color.luminance() > 0.45f) HarborColors.OnSolid else Color.White, fontSize = (size * 0.5f).sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Person(person: Participant, room: RoomSnapshot) = Row(
    // PC's chips are the panel's own colour there; a step lighter, they can be seen.
    Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Raised else HarborColors.RaisedSolid.copy(alpha = 0.7f)).padding(start = 3.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
) {
    Initial(person.name, tint(person.color), 24)
    NameText(person.name + if (person.id == Together.client.clientId) " (" + say("you") + ")" else "", color = HarborColors.Ink, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    when {
        person.id == room.hostId -> Text("Host", color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        person.away -> Text("Away", color = HarborColors.InkSubtle, fontSize = 12.sp)
        room.loading[person.id] == true -> Text("Loading…", color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

/** PC together-modal/chat-panel.tsx. */
@Composable
private fun Chat(room: RoomSnapshot) {
    val lines by Together.chat.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.lastIndex) }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Small("Chat")
        Box(Modifier.fillMaxWidth().height(160.dp).glass(FieldShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), PanelEdge)) {
            if (lines.isEmpty()) Text("Say hi.", color = HarborColors.InkSubtle, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
            else LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lines) { line ->
                    val color = tint(room.participants.firstOrNull { it.id == line.from }?.color)
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Initial(line.name, color, 20)
                        Column(Modifier.weight(1f)) {
                            NameText(line.name, color = if (color == HarborColors.Raised) HarborColors.InkMuted else color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            NameText(line.text, color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 18.sp)
                        }
                    }
                }
            }
        }
        var text by remember { mutableStateOf("") }
        fun send() { if (text.isNotBlank()) { Together.client.chat(text); text = "" } }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            DarkField(text, I18n.tr("Message"), Modifier.weight(1f), keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), onDone = ::send) { text = it.take(RoomClient.MAX_CHAT) }
            SquareButton(rememberVectorPainter(Icons.AutoMirrored.Rounded.Send), "Send", solid = true, enabled = text.isNotBlank(), onClick = ::send)
        }
    }
}

/** PC together-modal/guest-pick-toggle.tsx: the host's choices for the room. */
@Composable
private fun Options(room: RoomSnapshot) {
    val options = Together.settings.collectAsState().value.options
    fun change(next: RoomOptions) = Together.update { it.copy(options = next) }
    Option(Icons.Rounded.Checklist, "Guests pick their own source", "Prompts guests to choose instead of auto-matching", options.guestsPick) { change(options.copy(guestsPick = it)) }
    Option(Icons.Rounded.PlayCircleOutline, "Start when everyone is ready", "Counts down, then plays for the room", options.autoStart) { change(options.copy(autoStart = it)) }
    Option(Icons.Rounded.Lock, "Only I control playback", "Guests can't play, pause or skip", options.hostOnly) { change(options.copy(hostOnly = it)) }
    // Holding a dropped guest's place needs relay v12; on older ones the room always keeps playing.
    val supported = !room.joined || (room.relayVersion ?: 0) >= Relay.SYNC_STATUS_VERSION
    val policy = if (supported) options.dropPolicy else DropPolicy.KeepPlaying
    Column(Modifier.fillMaxWidth().clip(FieldShape).border(1.dp, PanelEdge, FieldShape).padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        OptionWords(
            Icons.Rounded.WifiOff, "When someone drops",
            if (!supported) "Update your relay to use this" else when (policy) {
                DropPolicy.Automatic -> "Pauses and waits in rooms of up to 3 people"
                DropPolicy.AlwaysWait -> "Pauses and waits up to 2 minutes for them to rejoin"
                DropPolicy.KeepPlaying -> "Everyone else carries on"
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(DropPolicy.KeepPlaying to "Keep playing", DropPolicy.Automatic to "Automatic", DropPolicy.AlwaysWait to "Always wait").forEach { (value, label) ->
                val on = value == policy
                Box(
                    Modifier.weight(1f).heightIn(min = 36.dp).alpha(if (supported || on) 1f else 0.5f).clip(PopoverShape).background(if (on) HarborColors.Accent else Quiet).tvFieldRing(PopoverShape)
                        .clickable(enabled = supported, role = Role.RadioButton) { change(options.copy(dropPolicy = value)) }.padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) HarborColors.OnAccent else HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(FieldShape).border(1.dp, PanelEdge, FieldShape).tvFieldRing(FieldShape).clickable(role = Role.Switch) { onChange(!on) }.heightIn(min = 53.dp).padding(horizontal = 13.dp, vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Box(Modifier.weight(1f)) { OptionWords(icon, title, body) }
    val at by animateFloatAsState(if (on) 1f else 0f, label = "knob")
    Box(Modifier.size(40.dp, 22.dp).clip(CircleShape).background(if (on) HarborColors.Accent else PanelEdge).padding(2.dp)) {
        Box(Modifier.offset(x = (18 * at).dp).size(18.dp).clip(CircleShape).background(if (on) HarborColors.OnAccent else HarborColors.Tint))
    }
}

@Composable
private fun OptionWords(icon: ImageVector, title: String, body: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
    Column {
        Text(title, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 18.sp)
        Text(body, color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** Letters and digits read left to right, whatever the language around them. */
@Composable
private fun Code(code: String) = NameText("\u200E$code", color = HarborColors.Ink, fontFamily = FontFamily.Monospace, fontSize = 20.sp, letterSpacing = 7.sp, maxLines = 1)
