package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.HostPairing
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay

/** What Your Devices has to say on any page: the code another device must type, and what the account just paired. */
@Composable
fun DeviceNotices() {
    val network = DeviceNetwork.instance ?: return
    val context = LocalContext.current
    LaunchedEffect(network) {
        network.pairedByAccount.collect { names ->
            I18n.toast(context, "${names.joinToString()}\n${I18n.tr("Paired through your Harbor account")}", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val pending by network.pairing.pending.collectAsState()
    pending?.let { HostCode(it, network.pairing::cancel) }
}

/** components/play-on-host-pair.tsx. */
@Composable
private fun HostCode(pending: HostPairing.Pending, onCancel: () -> Unit) {
    var left by remember(pending) { mutableLongStateOf(HostPairing.TTL_MS / 1000) }
    LaunchedEffect(pending) {
        while (true) {
            left = ((pending.expiresAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            delay(500)
        }
    }
    val name = pending.peer.name.ifEmpty { I18n.tr("Another device") }
    val cancel = remember { FocusRequester() }
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.widthIn(max = 400.dp).fillMaxWidth().glassWindow(RoundedCornerShape(18.dp), HarborColors.Elevated, HarborColors.EdgeSoft).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NameText(I18n.tr("Pair {name} with this Harbor?").replace("{name}", name), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("Type this code there. It can then control Harbor here while both are on the same network. Cancel if you didn't start this.", color = HarborColors.InkMuted, fontSize = 13.sp)
            NameText(
                pending.code.take(4) + "-" + pending.code.drop(4), color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace, letterSpacing = 4.sp, textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp), HarborColors.Canvas).padding(vertical = 14.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                NameText(I18n.tr("Code expires in {left}").replace("{left}", "%d:%02d".format(java.util.Locale.ROOT, left / 60, left % 60)), color = HarborColors.InkSubtle, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                HGhostButton(onCancel, Modifier.focusRequester(cancel)) { Text("Cancel") }
            }
        }
        if (app.harbor.android.perf.Perf.isTv) LaunchedEffect(Unit) { delay(100); runCatching { cancel.requestFocus() } }
    }
}
