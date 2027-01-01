package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.glass
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.together.IncomingInvite
import app.harbor.android.data.together.PlaybackAction
import app.harbor.android.data.together.ROOM_REACTIONS
import app.harbor.android.data.together.RoomConnection
import app.harbor.android.data.together.RoomEvent
import app.harbor.android.data.together.RoomNotice
import app.harbor.android.data.together.RoomSync
import app.harbor.android.data.together.Together
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.together.InviteToast
import app.harbor.android.ui.together.TogetherSheet
import app.harbor.android.ui.together.say
import kotlinx.coroutines.delay

private val Glass = Color(0xD917181B)

/** What a room adds over the video (PC's together overlays): who is here, waiting, and what they say. */
@Composable
internal fun RoomOverlay(session: RoomSession, state: PlayerState, onJoin: (IncomingInvite) -> Unit) {
    if (state.inPip || state.castingTo != null) return
    val room by Together.client.snapshot.collectAsState()
    val sheet by Together.sheet.collectAsState()
    if (sheet) TogetherSheet { Together.sheet.value = false }
    val controls = state.controlsVisible && !state.locked && state.panel == null && state.liveSync == null && !state.scrubbing
    if (!room.inRoom) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(controls && state.hasPlayed, Modifier.roomButton(state), enter = fadeIn(), exit = fadeOut()) {
                RoomPill(null) { Together.sheet.value = true }
            }
        }
        return
    }
    val sync = session.sync.collectAsState().value
    val alone = sync?.alone?.collectAsState()?.value == true
    Box(Modifier.fillMaxSize()) {
        Reactions(Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 90.dp))
        ChatPeek(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = if (controls) state.pillsAboveControlsDp.dp else 28.dp))
        AnimatedVisibility(controls, Modifier.roomButton(state), enter = fadeIn(), exit = fadeOut()) { RoomTools(room.participants.size) }

        if (room.connection == RoomConnection.Reconnecting) Pill(Modifier.align(Alignment.TopCenter).padding(top = 18.dp)) { Text("Reconnecting…", color = Color.White, fontSize = 14.sp) }
        else if (sync != null && sync.active) {
            if (room.started) RoomPills(sync) else Lobby(sync, room.hostId == Together.client.clientId)
        } else if (alone && sync != null && room.state?.mediaKey == sync.media.key && controls) {
            Pill(Modifier.align(Alignment.TopCenter).padding(top = 18.dp).clickable { sync.syncAgain() }) { Text("Sync with the room", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
        InviteToast(Modifier.align(Alignment.TopEnd), onJoin)
        HostLeft(session)
    }
}

/** Under the title, below X-Ray's button. */
private fun Modifier.roomButton(state: PlayerState) = padding(start = 22.dp, top = if (state.settings.xrayEnabled) 118.dp else 84.dp)

@Composable
private fun RoomPill(people: Int?, onClick: () -> Unit) {
    Row(
        Modifier.glassWindow(RoundedCornerShape(50), if (people == null) Color.Transparent else Glass).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(painterResource(R.drawable.set_users), null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
        if (people == null) Text("Watch Together", color = Color.White.copy(alpha = 0.75f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        else NameText(say("{n} watching", "n" to people), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RoomTools(people: Int) {
    var reacting by remember { mutableStateOf(false) }
    val unread = Together.unread.collectAsState().value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            RoomPill(people) { Together.sheet.value = true }
            if (unread) Box(Modifier.align(Alignment.TopEnd).size(9.dp).clip(CircleShape).background(HarborColors.Accent))
        }
        Row(Modifier.widthIn(max = 420.dp).glassWindow(RoundedCornerShape(50), Glass).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (!reacting) Emoji("😂", 15) { reacting = true }
            else ROOM_REACTIONS.forEach { emoji -> Emoji(emoji, 22) { Together.react(emoji) } }
        }
    }
}

@Composable
private fun Emoji(emoji: String, size: Int, onClick: () -> Unit) {
    NameText(emoji, fontSize = size.sp, modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp))
}

@Composable
private fun Pill(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        modifier.glassWindow(RoundedCornerShape(50), Glass, HarborColors.EdgeSoft).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** Whole seconds until [at], counted down on screen. */
@Composable
private fun secondsUntil(at: Long): Int {
    var now by remember(at) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) { while (now < at) { delay(100); now = System.currentTimeMillis() } }
    return ((at - now + 999) / 1000).toInt().coerceAtLeast(1)
}

@Composable
private fun BoxScope.RoomPills(sync: RoomSync) {
    val notice = sync.notice.collectAsState().value
    val activity = sync.activity.collectAsState().value
    Column(Modifier.align(Alignment.TopCenter).padding(top = 18.dp, start = 60.dp, end = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (notice != null) Pill {
            NameText(
                when (notice) {
                    is RoomNotice.Starting -> say("Starting together in {n}…", "n" to secondsUntil(notice.at))
                    is RoomNotice.WaitingFor -> say(if (notice.reconnecting) "Waiting for {names} to reconnect…" else "Waiting for {names} to load…", "names" to notice.names.joinToString(", "))
                    is RoomNotice.HostLoading -> say("Waiting for {name} to load…", "name" to notice.name)
                    is RoomNotice.HostAway -> say("{name} lost connection. Waiting for them to come back…", "name" to notice.name)
                    RoomNotice.PausedHere -> say("Paused on this device. Press play to catch up.")
                },
                color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (notice is RoomNotice.WaitingFor) Text("Keep watching", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { sync.keepWatching() })
        }
        var shown by remember { mutableStateOf(activity) }
        LaunchedEffect(activity) { shown = activity; delay(2_500); shown = null }
        shown?.let {
            Pill {
                NameText(
                    when {
                        it.position == RoomSync.HOST_ONLY -> say("Only {name} can control playback", "name" to it.name)
                        it.action == PlaybackAction.Pause -> say("{name} paused", "name" to it.name)
                        it.action == PlaybackAction.Play -> say("{name} resumed", "name" to it.name)
                        else -> say("{name} skipped to {time}", "name" to it.name, "time" to clock((it.position * 1000).toLong()))
                    },
                    color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Everyone has the title open and waits for the host to start it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.Lobby(sync: RoomSync, hosting: Boolean) {
    val room by Together.client.snapshot.collectAsState()
    val notice = sync.notice.collectAsState().value
    val me = Together.client.clientId
    val waiting = room.participants.count { !it.ready }
    var longWait by remember(sync) { mutableStateOf(false) }
    LaunchedEffect(sync) { delay(45_000); longWait = true }
    Column(
        Modifier.align(Alignment.Center).padding(20.dp).widthIn(max = 460.dp).clip(RoundedCornerShape(24.dp)).background(lerp(HarborColors.Canvas, HarborColors.SurfaceSolid, 0.625f).copy(alpha = 0.949f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(24.dp)).clickable(enabled = false) {}.padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (hosting) "Ready when you are" else "Waiting for the host to start", color = HarborColors.Tint, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        val slow = room.participants.filter { !it.ready }.map { it.name }
        NameText(
            when {
                slow.isNotEmpty() -> say("Loading on {names}…", "names" to slow.joinToString(", "))
                hosting -> say("Everyone is loaded in. Press play to start watching.")
                else -> say("The host starts playback for the whole room.")
            },
            color = HarborColors.InkMuted, fontSize = 14.5.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        FlowRow(Modifier.heightIn(max = 96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            room.participants.forEach { person ->
                Row(
                    Modifier.glass(RoundedCornerShape(50), HarborColors.Elevated).padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (person.ready) app.harbor.android.ui.Success else HarborColors.InkSubtle))
                    NameText(person.name + if (person.id == me) " " + say("(you)") else "", color = HarborColors.Tint, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hosting) HButton({ sync.startWatching() }) {
                if (notice is RoomNotice.Starting) NameText(say("Starting together in {n}…", "n" to secondsUntil(notice.at)))
                else if (waiting > 0) NameText(say("Start anyway ({n} still loading)", "n" to waiting))
                else Text("Start watching")
            } else if (longWait) HGhostButton({ sync.playAlone() }) { Text("Play without sync") }
            HGhostButton({ Together.sheet.value = true }) { Text("Invite") }
            HGhostButton({ Together.leave() }) { Text("Leave room") }
        }
    }
}

/** The newest message, for a few seconds: the whole chat is in the sheet. */
@Composable
private fun ChatPeek(modifier: Modifier) {
    val line = Together.chat.collectAsState().value.lastOrNull()
    var until by remember { mutableLongStateOf(0L) }
    LaunchedEffect(line) {
        if (line == null || line.from == Together.client.clientId || System.currentTimeMillis() - line.at > 10_000) { until = 0; return@LaunchedEffect }
        until = line.at + 1
        delay(6_000)
        until = 0
    }
    AnimatedVisibility(until > 0 && line != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        if (line != null) Column(
            Modifier.widthIn(max = 340.dp).glassWindow(RoundedCornerShape(16.dp), Glass).clickable { Together.sheet.value = true }.padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            NameText(line.name, color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            NameText(line.text, color = Color.White, fontSize = 14.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class Floating(val id: Int, val emoji: String, val name: String, val drift: Int)

/** Emoji from everyone, floating up the side. */
@Composable
private fun Reactions(modifier: Modifier) {
    val floating = remember { mutableStateListOf<Floating>() }
    LaunchedEffect(Unit) {
        var id = 0
        Together.client.events.collect { event ->
            if (event is RoomEvent.Reaction && floating.size < 24) floating += Floating(id++, event.emoji, event.name, (0..70).random())
        }
    }
    LaunchedEffect(Unit) {
        Together.reacted.collect { emoji -> if (floating.size < 24) floating += Floating(-1 - floating.size - (0..1_000_000).random(), emoji, "", (0..70).random()) }
    }
    Box(modifier) {
        floating.forEach { one ->
            key(one.id) {
                val rise = remember { Animatable(0f) }
                LaunchedEffect(Unit) { rise.animateTo(1f, tween(2_600, easing = LinearOutSlowInEasing)); floating.remove(one) }
                Column(
                    Modifier.offset(x = (-one.drift).dp, y = (-190 * rise.value).dp).alpha((3f * (1f - rise.value)).coerceIn(0f, 1f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NameText(one.emoji, fontSize = 34.sp)
                    if (one.name.isNotEmpty()) NameText(one.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 90.dp))
                }
            }
        }
    }
}

/** The host closed the video: this one plays on by itself, or closes too. */
@Composable
private fun BoxScope.HostLeft(session: RoomSession) {
    val name = session.hostLeft.collectAsState().value ?: return
    val context = LocalContext.current
    Column(
        Modifier.align(Alignment.Center).padding(20.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(24.dp)).background(lerp(HarborColors.Canvas, HarborColors.SurfaceSolid, 0.625f).copy(alpha = 0.949f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(24.dp)).clickable(enabled = false) {}.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NameText(say("{name} left the video", "name" to name), color = HarborColors.Tint, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text("You'll stay in the room either way. Keep watching alone, or step out of the player.", color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HButton({ session.hostLeft.value = null }) { Text("Keep watching") }
            HGhostButton({ session.hostLeft.value = null; (context as? android.app.Activity)?.finish() }) { Text("Leave") }
        }
    }
}
