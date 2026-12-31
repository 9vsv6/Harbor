package app.harbor.android.ui.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.DeviceOptions
import app.harbor.android.data.devices.StreamServer
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.launch

/** A Stremio streaming server's address, and whether it answers (PC remote-server-section.tsx). */
@Composable
internal fun ServerConnection(network: DeviceNetwork, options: DeviceOptions, onAdded: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val saved = options.serverUrl
    var draft by rememberSaveable(saved) { mutableStateOf(saved) }
    var wrong by remember(draft) { mutableStateOf(false) }
    var reach by remember(saved) { mutableStateOf<Boolean?>(null) }
    var testing by remember(saved) { mutableStateOf(false) }
    var result by remember(saved) { mutableStateOf<StreamServer.Result?>(null) }
    LaunchedEffect(saved) { if (saved.isNotEmpty()) reach = StreamServer.probe(saved) }
    fun save() {
        if (!StreamServer.valid(draft)) { wrong = true; return }
        val url = StreamServer.normalize(draft)
        network.setOptions { it.copy(serverUrl = url, useServer = if (onAdded != null) true else it.useServer) }
        onAdded?.invoke()
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Point Harbor at a streaming server on another machine, like the Stremio service on a home server. P2P streams download and play from that machine instead of this one.",
            color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Server address", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(
                when { saved.isEmpty() -> "Not set"; reach == null -> "Checking"; reach == true -> "Connected"; else -> "Unreachable" },
                color = when { saved.isEmpty() || reach == null -> HarborColors.InkSubtle; reach == true -> Connected; else -> Danger }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        HTextField(
            draft, { draft = latinDigits(it).take(200) }, Modifier.fillMaxWidth(), label = { NameText("http://192.168.1.50:11470") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        if (wrong) Text("That isn't a server address.", color = Danger, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (saved.isEmpty() || StreamServer.normalize(draft) != saved) Pill(if (saved.isEmpty()) "Add" else "Save", back = HarborColors.Accent, ink = HarborColors.Canvas, enabled = draft.isNotBlank()) { save() }
            else Pill(if (testing) "Testing" else "Run test", enabled = !testing) {
                testing = true
                scope.launch { result = StreamServer.test(saved).also { reach = it.ok }; testing = false }
            }
            if (saved.isNotEmpty()) Pill("Forget", ink = HarborColors.InkMuted) { network.setOptions { it.copy(serverUrl = "", serverOnly = false) } }
        }
        result?.let {
            Text(if (it.ok) "Server reachable" else "Test failed", color = if (it.ok) HarborColors.Ink else Danger, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            NameText(it.message, color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
        }
        if (saved.isNotEmpty()) DeviceSwitch(
            "Use exclusively (never fall back to local)", "If the remote server is unavailable, stop playback instead of streaming over P2P from this device.", options.serverOnly,
        ) { on -> network.setOptions { it.copy(serverOnly = on) } }
    }
}
