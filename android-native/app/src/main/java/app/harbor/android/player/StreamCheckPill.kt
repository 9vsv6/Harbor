package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import kotlinx.coroutines.delay

/**
 * Harbor PC's stream check (components/player/stream-check-pill.tsx, hooks/use-stream-switcher.ts):
 * once per app session, 1.5 s into a stream, a pill at the top asks "Does this stream look right?"
 * for 5.5 s, with "Looks good" and "Pick another" (the source switcher). Not for kids, local files
 * or live channels. Phones and tablets; TV keeps Big Picture's player.
 */
private object StreamCheckSession { var shown by mutableStateOf(false) }

/** The check is up or about to be: the content ratings at the same corner wait for it. */
internal fun streamCheckBusy(state: PlayerState): Boolean {
    if (state.tv) return false
    if (state.streamCheckVisible) return true
    val url = state.currentUrl
    return !StreamCheckSession.shown && app.harbor.android.data.KidsFilter.activeKid == null && url.isNotBlank() &&
        !url.startsWith("file:") && !url.startsWith("content:") && state.meta?.id?.startsWith("iptv:") != true
}

@Composable
internal fun StreamCheckPill(state: PlayerState, modifier: Modifier = Modifier) {
    if (state.tv) return
    val url = state.currentUrl
    var open by remember(url) { mutableStateOf(false) }
    val started = state.playing && state.positionMs >= 1_500
    val live = state.meta?.id?.startsWith("iptv:") == true
    val local = url.startsWith("file:") || url.startsWith("content:")
    LaunchedEffect(started, url) {
        if (!started || StreamCheckSession.shown || live || local || url.isBlank()) return@LaunchedEffect
        if (app.harbor.android.data.KidsFilter.activeKid != null) return@LaunchedEffect
        open = true
        state.streamCheckVisible = true
        StreamCheckSession.shown = true
    }
    // Its own timer: one keyed on playback was cancelled by a stall and left the pill up for good.
    LaunchedEffect(open) { if (open) { delay(5_500); open = false } }
    val visible = open && state.panel != Panel.Sources && !state.inPip && state.endScreen == null
    androidx.compose.runtime.SideEffect { state.streamCheckVisible = visible }
    // On a wide screen at the very top, beside the title; held upright there's no room there, so below it.
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 700
    val top by androidx.compose.animation.core.animateDpAsState(when {
        // Under the phone's subtitle sync chip (AutoSyncChip), wherever that is.
        !state.tv && state.autoSync != null -> if (!wide && state.controlsVisible) (if (ToolLayout.topRow(state.settings)) 246.dp else 190.dp) else 114.dp
        wide && state.autoSync == null -> 14.dp
        state.controlsVisible -> 92.dp
        // The subtitle sync chip sits at the top: go under it.
        state.autoSync != null -> 68.dp
        else -> 28.dp
    }, label = "checkTop")
    AnimatedVisibility(visible, modifier.padding(top = top), enter = fadeIn() + slideInVertically { -it / 3 }, exit = fadeOut()) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.widthIn(max = 520.dp).glassWindow(shape, Color.Black.copy(alpha = 0.85f), Color.White.copy(alpha = 0.12f))
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text("Does this stream look right?", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Wrong episode or quality?", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Looks good", color = Color.White.copy(alpha = 0.75f), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.clip(CircleShape).clickable { open = false }.padding(horizontal = 12.dp, vertical = 7.dp))
                Text("Pick another", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                        .clickable { open = false; state.panel = Panel.Sources }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
    }
}
