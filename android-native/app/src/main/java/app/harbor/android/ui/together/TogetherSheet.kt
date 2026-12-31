package app.harbor.android.ui.together

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.together.DropPolicy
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
import app.harbor.android.ui.HDangerButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HLinkButton
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.OptionScale
import app.harbor.android.ui.Success
import app.harbor.android.ui.ToggleRow

internal fun copy(context: Context, value: String, said: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Harbor", value))
    I18n.toast(context, said, Toast.LENGTH_SHORT).show()
}

/** Watch Together's panel (PC together-modal.tsx): start or join a room, then who is in it and the chat. */
@Composable
internal fun TogetherSheet(onSettings: (() -> Unit)? = null, onClose: () -> Unit) {
    val room by Together.client.snapshot.collectAsState()
    LaunchedEffect(room.participants, Together.chat.collectAsState().value) { Together.unread.value = false }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().imePadding().heightIn(max = 640.dp).clip(RoundedCornerShape(24.dp)).background(HarborColors.Surface)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Watch together", color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
                }
            }
            val link = Together.link.collectAsState().value
            when {
                link != null -> LinkQuestion(link, room)
                room.inRoom -> InRoom(room, onClose)
                else -> Outside(onSettings)
            }
        }
    }
}

/** A link opened from outside Harbor changes the relay and joins a room: both only on a yes. */
@Composable
private fun LinkQuestion(link: RoomInvite, room: RoomSnapshot) {
    if (room.inRoom && room.room == link.room) { LaunchedEffect(link) { Together.link.value = null }; return }
    Text("Join this room?", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Code(link.room)
    NameText(
        if (Relay.isPublic(link.relayUrl)) say("Harbor's public relay") else say("Relay") + "\n\u200E" + link.relayUrl,
        color = HarborColors.InkMuted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HButton({ Together.link.value = null; Together.join(link) }) { Text("Join") }
        HGhostButton({ Together.link.value = null }) { Text("Cancel") }
    }
}

@Composable
private fun Outside(onSettings: (() -> Unit)?) {
    val context = LocalContext.current
    val settings by Together.settings.collectAsState()
    if (settings.relayUrl.isEmpty()) {
        Text("Watch Together needs a relay.", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
        Text("A relay we run. Nothing to set up, and it stays current on its own.", color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 20.sp)
        HButton({ Together.useRelay(Relay.PUBLIC) }) { Text("Use Harbor's public relay") }
        if (onSettings != null) HLinkButton(onSettings) { Text("Open relay settings") }
    } else {
        Together.rejoinable()?.let { saved ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Rejoin watch party", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                    NameText(saved.room, color = HarborColors.InkMuted, fontSize = 13.5.sp)
                }
                HButton({ Together.rejoin() }) { Text("Rejoin") }
            }
        }
        Label("Your name")
        // Its own words while typing: a cleared field mustn't fill up with the guest name again.
        var name by remember { mutableStateOf(settings.name) }
        HTextField(name, { name = it.take(RoomClient.MAX_NAME); Together.update { s -> s.copy(name = name.trim()) } }, Modifier.fillMaxWidth(), label = { NameText(Together.shownName) }, singleLine = true)
        HButton({ Together.create() }, Modifier.fillMaxWidth()) { Text("Start a new room") }
        Label("or join")
        var code by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HTextField(
                code, { code = RoomCodes.normalize(it) }, Modifier.weight(1f), label = { Text("Room code") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
            HGhostButton({ Together.join(code) }, enabled = code.length == RoomCodes.LENGTH) { Text("Join") }
        }
    }
    Label("or paste an invite link")
    HGhostButton({
        val text = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val link = RoomInvite.parse(text)
        if (link == null) I18n.toast(context, "There's no invite link on your clipboard.", Toast.LENGTH_SHORT).show() else Together.link.value = link
    }) { Text("Paste invite link") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InRoom(room: RoomSnapshot, onClose: () -> Unit) {
    val context = LocalContext.current
    val hosting = room.hostId == null || room.hostId == Together.client.clientId
    when (room.connection) {
        RoomConnection.Failed -> {
            NameText(room.failure?.words(room.failureCode).orEmpty(), color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 21.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HButton({ Together.client.retry() }) { Text("Try again") }
                HGhostButton({ Together.leave() }) { Text("Leave room") }
            }
            return
        }
        RoomConnection.Connecting -> Text("Connecting…", color = HarborColors.InkMuted, fontSize = 14.5.sp)
        RoomConnection.Reconnecting -> Text("Reconnecting…", color = HarborColors.InkMuted, fontSize = 14.5.sp)
        else -> {}
    }
    Code(room.room.orEmpty())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HButton({
            val link = Together.roomInvite()?.webLink() ?: return@HButton
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null)) }
        }) { Text("Invite via link") }
        HGhostButton({ Together.roomInvite()?.let { copy(context, it.webLink(), "Link copied") } }) { Text("Copy invite link") }
        HGhostButton({ copy(context, room.room.orEmpty(), "Copied") }) { Text("Copy room code") }
    }
    if (room.joined && Relay.needsUpdate(room.relayUrl, room.relayVersion)) Text("Relay outdated. Your self-hosted relay is running an older version.", color = HarborColors.Accent, fontSize = 14.sp, lineHeight = 19.sp)

    room.state?.takeIf { it.mediaId != null }?.let { state ->
        val latest = Together.latest.collectAsState().value
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Now watching", color = HarborColors.InkMuted, fontSize = 13.sp)
                NameText(
                    listOfNotNull(state.mediaTitle, state.episode?.let { say("S{season} · E{episode}", "season" to it.season, "episode" to it.episode) }).joinToString(" · "),
                    color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!hosting && latest?.invite?.mediaKey == state.mediaKey && Together.client.playingKey != state.mediaKey) HButton({ Together.offerAgain(); onClose() }) { Text("Join") }
        }
    }

    NameText(say("{n} watching", "n" to room.participants.size), color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
    room.participants.forEach { person ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val tint = person.color?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() } ?: HarborColors.Raised
            Box(Modifier.size(32.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                NameText(person.name.take(1).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            NameText(person.name + if (person.id == Together.client.clientId) " (" + say("you") + ")" else "", color = HarborColors.Ink, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (person.id == room.hostId) Text("Host", color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            else if (person.away) Text("Away", color = HarborColors.InkSubtle, fontSize = 13.sp)
            else if (room.loading[person.id] == true) Text("Loading…", color = HarborColors.InkSubtle, fontSize = 13.sp)
        }
    }
    Chat()
    if (hosting) Options(room)
    HDangerButton({ Together.leave() }) { Text("Leave room") }
}

@Composable
private fun Chat() {
    val lines by Together.chat.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(lines.lastIndex) }
    Label("Chat")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Canvas).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (lines.isEmpty()) Text("Say hi.", color = HarborColors.InkSubtle, fontSize = 14.5.sp)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 200.dp), list, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(lines) { line ->
                Column {
                    NameText(line.name, color = if (line.from == Together.client.clientId) HarborColors.InkMuted else HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    NameText(line.text, color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 20.sp)
                }
            }
        }
        var text by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HTextField(text, { text = it.take(RoomClient.MAX_CHAT) }, Modifier.weight(1f), label = { Text("Message") })
            HGhostButton({ Together.client.chat(text); text = "" }, enabled = text.isNotBlank()) { Text("Send") }
        }
    }
}

@Composable
private fun Options(room: RoomSnapshot) {
    val options = Together.settings.collectAsState().value.options
    fun change(next: RoomOptions) = Together.update { it.copy(options = next) }
    Column {
        ToggleRow("Guests pick their own source", "Prompts guests to choose instead of auto-matching", options.guestsPick) { change(options.copy(guestsPick = it)) }
        ToggleRow("Start when everyone is ready", "Counts down, then plays for the room", options.autoStart) { change(options.copy(autoStart = it)) }
        ToggleRow("Only I control playback", "Guests can't play, pause or skip", options.hostOnly) { change(options.copy(hostOnly = it)) }
    }
    Label("When someone drops")
    if (room.joined && (room.relayVersion ?: 0) < Relay.SYNC_STATUS_VERSION) { Text("Update your relay to use this", color = HarborColors.InkSubtle, fontSize = 14.sp); return }
    OptionScale(listOf(DropPolicy.Automatic to "Automatic", DropPolicy.AlwaysWait to "Always wait", DropPolicy.KeepPlaying to "Keep playing"), { it == options.dropPolicy }) { change(options.copy(dropPolicy = it)) }
    Text(
        when (options.dropPolicy) {
            DropPolicy.Automatic -> "Pauses and waits in rooms of up to 3 people"
            DropPolicy.AlwaysWait -> "Pauses and waits up to 2 minutes for them to rejoin"
            DropPolicy.KeepPlaying -> "Everyone else carries on"
        },
        color = HarborColors.InkMuted, fontSize = 14.sp,
    )
}

@Composable
private fun Label(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Code(code: String) {
    // Letters and digits read left to right, whatever the language around them.
    NameText(
        "\u200E$code", color = HarborColors.Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, maxLines = 1,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(vertical = 14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
