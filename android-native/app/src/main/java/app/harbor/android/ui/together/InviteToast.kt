package app.harbor.android.ui.together

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.together.IncomingInvite
import app.harbor.android.data.together.Together
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private const val AUTO_JOIN_MS = 4_000L

/**
 * "Sam started watching", with what (PC invite-toast.tsx). It joins by itself after a moment, unless
 * the host has everyone pick their own source, or the invite was there long before this screen.
 */
@Composable
internal fun InviteToast(modifier: Modifier = Modifier, onJoin: (IncomingInvite) -> Unit) {
    val incoming = Together.incoming.collectAsState().value ?: return
    val pick = incoming.invite.guestPick
    var left by remember(incoming) { mutableFloatStateOf(1f) }
    val resumed = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(incoming) {
        if (pick || System.currentTimeMillis() - incoming.at > 60_000) { left = 0f; return@LaunchedEffect }
        val from = System.currentTimeMillis()
        while (left > 0f) {
            delay(50)
            left = 1f - (System.currentTimeMillis() - from).toFloat() / AUTO_JOIN_MS
        }
        // Not from behind another screen: the player answers for itself.
        if (resumed.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && Together.incoming.value === incoming) onJoin(incoming)
    }
    Column(
        modifier.padding(12.dp).widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp)),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            incoming.invite.posterUrl?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(54.dp, 80.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NameText(say("{name} started watching", "name" to incoming.name), color = HarborColors.InkMuted, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                NameText(incoming.invite.line(), color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HButton({ onJoin(incoming) }) { Text(if (pick) "Pick your source" else "Join") }
                    HGhostButton({ Together.dismissInvite() }) { Text("Dismiss") }
                }
            }
        }
        if (left > 0f && !pick) Box(Modifier.fillMaxWidth(left.coerceIn(0f, 1f)).height(3.dp).background(HarborColors.Accent))
    }
}
