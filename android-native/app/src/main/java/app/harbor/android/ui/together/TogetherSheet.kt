package app.harbor.android.ui.together

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.together.DropPolicy
import app.harbor.android.data.together.Participant
import app.harbor.android.data.together.Relay
import app.harbor.android.data.together.RoomClient
import app.harbor.android.data.together.RoomCodes
import app.harbor.android.data.together.RoomConnection
import app.harbor.android.data.together.RoomInvite
import app.harbor.android.data.together.RoomOptions
import app.harbor.android.data.together.RoomSnapshot
import app.harbor.android.data.together.Together
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.tvFieldRing
import kotlinx.coroutines.delay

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
    val seated = link == null && room.inRoom && room.connection != RoomConnection.Failed
    var inviting by remember(seated) { mutableStateOf(false) }
    Panel(
        if (inviting) "Invite via link" else "Watch together", onClose, width = 460.dp, outside = true,
        action = if (!seated) null else ({ InvitePill(inviting) { inviting = !inviting } }),
    ) {
        when {
            link != null -> LinkQuestion(link, room)
            inviting -> Invite()
            room.inRoom -> InRoom(room, onSettings, onClose)
            else -> Outside(onSettings)
        }
    }
}

@Composable
private fun InvitePill(on: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (on) HarborColors.Ink else HarborColors.Elevated).tvFieldRing(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) {
    NameText(I18n.tr(if (on) "Back" else "Invite").uppercase(I18n.locale), color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = if (I18n.rtl) 0.sp else 1.2.sp)
}

/** A link opened from outside Harbor changes the relay and joins a room: both only on a yes. */
@Composable
private fun LinkQuestion(link: RoomInvite, room: RoomSnapshot) {
    if (room.inRoom && room.room == link.room) { LaunchedEffect(link) { Together.link.value = null }; return }
    Text("Join this room?", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    Card(gap = 6.dp) {
        Caption("Room code")
        Code(link.room)
        NameText(
            if (Relay.isPublic(link.relayUrl)) say("Harbor's public relay") else say("Relay") + "\n\u200E" + link.relayUrl,
            color = HarborColors.InkMuted, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HGhostButton({ Together.link.value = null }, Modifier.weight(1f)) { Text("Cancel") }
        HButton({ Together.link.value = null; Together.join(link) }, Modifier.weight(1f)) { Text("Join") }
    }
}

@Composable
private fun Outside(onSettings: (() -> Unit)?) {
    val settings by Together.settings.collectAsState()
    if (settings.relayUrl.isEmpty()) {
        Card(gap = 6.dp) {
            Text("Watch Together needs a relay.", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(
                "A relay is a tiny Cloudflare Worker that passes play/pause/seek messages between you and your friends. No video data ever touches it. Deploy your own in one click (free tier is plenty), or paste a friend's invite link to use theirs.",
                color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 20.sp,
            )
        }
        HButton({ Together.useRelay(Relay.PUBLIC) }, Modifier.fillMaxWidth()) { Text("Use Harbor's public relay") }
        if (onSettings != null) HGhostButton(onSettings, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(16.dp)); Text("Deploy mine instead") }
        Or("or join")
        PasteLink()
        return
    }
    Together.rejoinable()?.let { saved ->
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Rejoin watch party", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    NameText(saved.room, color = HarborColors.InkMuted, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
                }
                HButton({ Together.rejoin() }) { Text("Rejoin") }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caption("Your name")
        // Its own words while typing: a cleared field mustn't fill up with the guest name again.
        var name by remember { mutableStateOf(settings.name) }
        HTextField(name, { name = it.take(RoomClient.MAX_NAME); Together.update { s -> s.copy(name = name.trim()) } }, Modifier.fillMaxWidth(), label = { NameText(Together.shownName) }, singleLine = true)
    }
    HButton({ Together.create() }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text("Start a new room") }
    Or("or join")
    var code by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        HTextField(
            code, { code = RoomCodes.normalize(it) }, Modifier.weight(1f), label = { Text("Room code") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        HGhostButton({ Together.join(code) }, enabled = code.length == RoomCodes.LENGTH) { Text("Join") }
    }
    PasteLink()
}

/** "OR JOIN" between two lines. */
@Composable
private fun Or(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(Modifier.weight(1f).height(1.dp).background(PanelEdge))
    Caption(text)
    Box(Modifier.weight(1f).height(1.dp).background(PanelEdge))
}

@Composable
private fun PasteLink() {
    val context = LocalContext.current
    HGhostButton({
        val text = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val link = RoomInvite.parse(text)
        if (link == null) I18n.toast(context, "There's no invite link on your clipboard.", Toast.LENGTH_SHORT).show() else Together.link.value = link
    }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Link, null, Modifier.size(18.dp)); Text("Paste invite link") }
}

/** PC together-modal/invite-panel.tsx, with the system's own share sheet beside copying. */
@Composable
private fun Invite() {
    val context = LocalContext.current
    val link = Together.roomInvite()?.webLink() ?: return
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1400); copied = false } }
    Card {
        Caption("Invite link")
        NameText("\u200E$link", color = HarborColors.Ink, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        HButton({ copy(context, link, "Link copied"); copied = true }, Modifier.fillMaxWidth()) {
            Icon(if (copied) Icons.Rounded.Check else Icons.Rounded.Link, null, Modifier.size(18.dp)); Text(if (copied) "Link copied" else "Copy invite link")
        }
        HGhostButton({
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null)) }
        }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Share, null, Modifier.size(17.dp)); Text("Share") }
        Text(
            "Anyone who opens this link gets the relay URL and room code set automatically. Works in the browser too: no install required for the joiner.",
            color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.5.sp,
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HGhostButton({ Together.leave() }, Modifier.weight(1f)) { Text("Leave room") }
                HButton({ Together.client.retry() }, Modifier.weight(1f)) { Text("Try again") }
            }
            return
        }
        RoomConnection.Connecting -> Text("Connecting…", color = HarborColors.InkMuted, fontSize = 14.5.sp)
        RoomConnection.Reconnecting -> Text("Reconnecting…", color = HarborColors.InkMuted, fontSize = 14.5.sp)
        else -> {}
    }
    if (room.joined && Relay.needsUpdate(room.relayUrl, room.relayVersion)) Card(gap = 8.dp) {
        Text("Relay outdated. Your self-hosted relay is running an older version.", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
        Text("Redeploy it to get the latest Watch Together fixes. Harbor's public relay updates on its own.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.5.sp)
        if (onSettings != null) HGhostButton(onSettings) { Text("Open relay settings") }
    }

    room.state?.takeIf { it.mediaId != null }?.let { state ->
        val latest = Together.latest.collectAsState().value
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Caption("Now watching")
                    NameText(
                        listOfNotNull(state.mediaTitle, state.episode?.let { say("S{season} · E{episode}", "season" to it.season, "episode" to it.episode) }).joinToString(" · "),
                        color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!hosting && latest?.invite?.mediaKey == state.mediaKey && Together.client.playingKey != state.mediaKey) HButton({ Together.offerAgain(); onClose() }) { Text("Join") }
            }
        }
    }

    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Caption("Room code")
                Code(room.room.orEmpty())
            }
            IconAction(Icons.Rounded.ContentCopy, "Copy room code") { copy(context, room.room.orEmpty(), "Copied") }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NameText(say("{n} watching", "n" to room.participants.size).uppercase(I18n.locale), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (I18n.rtl) 0.sp else 0.7.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { room.participants.forEach { Person(it, room) } }
    }
    Chat(room)
    if (hosting) Options(room)
    HGhostButton({ Together.leave() }, Modifier.fillMaxWidth()) { Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(17.dp)); Text("Leave room") }
}

private fun tint(color: String?): Color = color?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: HarborColors.Raised

@Composable
private fun Initial(name: String, color: Color, size: Int) = Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
    NameText(name.trim().take(1).uppercase(), color = if (color.luminance() > 0.45f) HarborColors.Canvas else Color.White, fontSize = (size * 0.46f).sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Person(person: Participant, room: RoomSnapshot) = Row(
    Modifier.clip(CircleShape).background(HarborColors.Elevated).padding(start = 4.dp, end = 13.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Initial(person.name, tint(person.color), 26)
    NameText(person.name + if (person.id == Together.client.clientId) " (" + say("you") + ")" else "", color = HarborColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    when {
        person.id == room.hostId -> Text("Host", color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        person.away -> Text("Away", color = HarborColors.InkSubtle, fontSize = 12.sp)
        room.loading[person.id] == true -> Text("Loading…", color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

@Composable
private fun Chat(room: RoomSnapshot) {
    val lines by Together.chat.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.lastIndex) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caption("Chat")
        Box(Modifier.fillMaxWidth().height(if (lines.isEmpty()) 84.dp else 170.dp).clip(BoxShape).background(HarborColors.Canvas).border(1.dp, PanelEdge, BoxShape)) {
            if (lines.isEmpty()) Text("Say hi.", color = HarborColors.InkSubtle, fontSize = 13.5.sp, modifier = Modifier.align(Alignment.Center))
            else LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(lines) { line ->
                    val color = tint(room.participants.firstOrNull { it.id == line.from }?.color)
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Initial(line.name, color, 24)
                        Column(Modifier.weight(1f)) {
                            NameText(line.name, color = if (color == HarborColors.Raised) HarborColors.InkMuted else color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            NameText(line.text, color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
        var text by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HTextField(text, { text = it.take(RoomClient.MAX_CHAT) }, Modifier.weight(1f), label = { Text("Message") })
            IconAction(Icons.AutoMirrored.Rounded.Send, "Send", solid = true, enabled = text.isNotBlank()) { Together.client.chat(text); text = "" }
        }
    }
}

@Composable
private fun Options(room: RoomSnapshot) {
    val options = Together.settings.collectAsState().value.options
    fun change(next: RoomOptions) = Together.update { it.copy(options = next) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwitchCard(Icons.Rounded.Checklist, "Guests pick their own source", "Prompts guests to choose instead of auto-matching", options.guestsPick) { change(options.copy(guestsPick = it)) }
        SwitchCard(Icons.Rounded.PlayCircleOutline, "Start when everyone is ready", "Counts down, then plays for the room", options.autoStart) { change(options.copy(autoStart = it)) }
        SwitchCard(Icons.Rounded.Lock, "Only I control playback", "Guests can't play, pause or skip", options.hostOnly) { change(options.copy(hostOnly = it)) }
        // Holding a dropped guest's place needs relay v12; on older ones the room always keeps playing.
        val supported = !room.joined || (room.relayVersion ?: 0) >= Relay.SYNC_STATUS_VERSION
        val policy = if (supported) options.dropPolicy else DropPolicy.KeepPlaying
        Column(Modifier.fillMaxWidth().clip(BoxShape).border(1.dp, PanelEdge, BoxShape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.WifiOff, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("When someone drops", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (!supported) "Update your relay to use this" else when (policy) {
                            DropPolicy.Automatic -> "Pauses and waits in rooms of up to 3 people"
                            DropPolicy.AlwaysWait -> "Pauses and waits up to 2 minutes for them to rejoin"
                            DropPolicy.KeepPlaying -> "Everyone else carries on"
                        },
                        color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp,
                    )
                }
            }
            Segments(listOf(DropPolicy.KeepPlaying to "Keep playing", DropPolicy.Automatic to "Automatic", DropPolicy.AlwaysWait to "Always wait"), policy, supported) { change(options.copy(dropPolicy = it)) }
        }
    }
}

/** Letters and digits read left to right, whatever the language around them. */
@Composable
private fun Code(code: String) = NameText("\u200E$code", color = HarborColors.Ink, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 7.sp, maxLines = 1)
