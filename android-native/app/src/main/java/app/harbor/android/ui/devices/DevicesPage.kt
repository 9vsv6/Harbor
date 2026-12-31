package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tablet
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.DeviceCard
import app.harbor.android.data.devices.DeviceCrypto
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.DeviceOptions
import app.harbor.android.data.devices.PairFlow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import app.harbor.android.ui.PillChoice
import app.harbor.android.ui.RowText
import app.harbor.android.ui.settingsSwitchColors

internal val Connected = Color(0xFF34D399)
internal val Danger = Color(0xFFF87171)
private val CardShape = RoundedCornerShape(18.dp)

/** components/device-icon.ts. */
internal fun deviceIcon(platform: String): ImageVector = when {
    Regex("tv|webos|tizen|roku", RegexOption.IGNORE_CASE).containsMatchIn(platform) -> Icons.Outlined.Tv
    Regex("tablet|ipad", RegexOption.IGNORE_CASE).containsMatchIn(platform) -> Icons.Outlined.Tablet
    Regex("android|ios|phone", RegexOption.IGNORE_CASE).containsMatchIn(platform) -> Icons.Outlined.Smartphone
    Regex("windows|mac|linux|desktop|laptop|pc", RegexOption.IGNORE_CASE).containsMatchIn(platform) -> Icons.Outlined.DesktopWindows
    Regex("web|browser", RegexOption.IGNORE_CASE).containsMatchIn(platform) -> Icons.Outlined.Language
    else -> Icons.Outlined.Devices
}

/** An Arabic keyboard types its own digits. */
internal fun latinDigits(text: String) = text.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.joinToString("")

/** The line under a device's name. */
internal fun deviceState(card: DeviceCard, options: DeviceOptions): String = when {
    card.id.isEmpty() -> "This device"
    card.connected -> "Connected"
    !options.connect && !card.dials -> "Connections are off"
    card.unpaired -> "No longer paired. Forget it, then pair again."
    else -> "Offline"
}

internal fun pairedOn(at: Long): String = I18n.tr("Paired through your Harbor account on {date}")
    .replace("{date}", java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(at)))

/** Harbor's Your Devices page (views/devices.tsx) on phones and tablets. [top]: over the title when it has no Back. */
@Composable
fun DevicesPage(onBack: (() -> Unit)?, top: Dp = 64.dp) {
    val network = DeviceNetwork.instance ?: return
    val cards by network.cards.collectAsState(emptyList())
    val records by network.records.collectAsState()
    val options = records.options
    val portBusy by network.serverBusy.collectAsState()
    val remote by RemoteSession.state.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }
    var external by rememberSaveable { mutableStateOf<String?>(null) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var serverOpen by rememberSaveable { mutableStateOf(false) }
    // The device whose settings are open.
    var editing by remember { mutableStateOf<DeviceCard?>(null) }
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        GridCells.Adaptive(320.dp),
        Modifier.fillMaxSize().harborPage().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (remote?.visible == false) maxOf(LocalBarInset.current, 84.dp) + 74.dp else maxOf(LocalBarInset.current, 40.dp) + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        fun full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
        full("header") {
            // On tablets the app's search bar sits at the top, so the title starts under it.
            Row(Modifier.fillMaxWidth().padding(top = if (onBack == null) top else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                Text("Your Devices", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
                Pill(if (adding) "Cancel" else "Pair device", if (adding) Icons.Rounded.Close else Icons.Rounded.Add, HarborColors.Accent, HarborColors.OnAccent) { adding = !adding }
            }
        }
        if (adding) full("pair") { PageCard { PairDevice(network) { adding = false } } }
        full("engine") {
            PageCard {
                RowText("P2P playback", "Torrents can play through a computer connected here instead of this device.")
                PillChoice(listOf("" to "Prefer selected servers", "auto" to "Automatic when needed"), if (options.process) "" else options.engine) { v -> network.setOptions { it.copy(engine = v) } }
            }
        }
        full("options") {
            PageCard {
                DeviceSwitch("Connect with other devices", "Pairing, remote control and playing through another device.", options.connect) { on -> network.setOptions { it.copy(connect = on) } }
                if (portBusy) Text("Another app on this device is using Harbor's connection port.", color = Danger, fontSize = 13.5.sp)
                DeviceSwitch(
                    "Pair my devices automatically", "Devices signed in to your Harbor account pair with each other. They connect when they are on the same network.",
                    options.syncPairings,
                ) { on -> network.setOptions { it.copy(syncPairings = on) } }
            }
        }
        items(cards.filter { !it.external }, key = { "d" + it.id }) { card ->
            Device(network, card, options, confirming == card.id && card.id.isNotEmpty(), onSettings = { if (card.id.isEmpty()) setup = true else editing = card }) { confirming = if (it) card.id else null }
        }
        full("external") {
            Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("External Streaming Servers", color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(end = 12.dp))
                    Pill(if (external != null) "Cancel" else "Add", if (external != null) Icons.Rounded.Close else Icons.Rounded.Add) { external = if (external != null) null else "harbor" }
                }
                Text("Streaming only. No remote control or settings access.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        if (external != null) full("addExternal") {
            PageCard {
                if (options.serverUrl.isEmpty()) PillChoice(listOf("harbor" to "Harbor", "stremio" to "Stremio"), external!!) { external = it }
                if (external == "stremio" && options.serverUrl.isEmpty()) ServerConnection(network, options) { external = null }
                else PairDevice(network, external = true) { external = null }
            }
        }
        items(cards.filter { it.external }, key = { "d" + it.id }) { card ->
            Device(network, card, options, confirming == card.id, onSettings = {}) { confirming = if (it) card.id else null }
        }
        if (options.serverUrl.isNotEmpty()) item("stremio", span = { GridItemSpan(if (serverOpen) maxLineSpan else 1) }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(22.dp))) {
                CardPicture(Icons.Outlined.Dns, HarborColors.Accent)
                Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NameText(app.harbor.android.data.devices.StreamServer.host(options.serverUrl), color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    NameText("Stremio", color = HarborColors.InkMuted, fontSize = 14.sp)
                    DeviceSwitch("Use for P2P", if (options.serverPinned) "Prefer selected servers" else null, options.useServer && !options.serverPinned, enabled = !options.serverPinned) { on -> network.setOptions { it.copy(useServer = on) } }
                    if (serverOpen) ServerConnection(network, options)
                    Pill(if (serverOpen) "Close" else "Settings") { serverOpen = !serverOpen }
                }
            }
        }
    }
    if (setup) SetupPage(network, options) { setup = false }
    editing?.let { card -> DeviceSettingsPage(card.id, card.name) { editing = null } }
    }
}

/** What this device lets others do, and the computer that adjusts its videos (PC DevicePanel and ProcessorControls). */
@Composable
private fun SetupPage(network: DeviceNetwork, options: DeviceOptions, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().harborPage().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = maxOf(LocalBarInset.current, 40.dp) + 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.offset(x = (-8).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                Text("Devices and video processing", color = HarborColors.Ink, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            PageCard {
                DeviceSwitch("Allow paired devices to control Harbor", "Their remote works here, and they can send a title to play.", options.remote) { on -> network.setOptions { it.copy(remote = on) } }
                DeviceSwitch("Let paired devices edit settings", "Playback, subtitle and appearance settings only. Never your keys, sign-ins or addresses.", options.manage) { on -> network.setOptions { it.copy(manage = on) } }
            }
            PageCard {
                Text("Video processing", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                ProcessingControls()
            }
        }
    }
}

@Composable
private fun PageCard(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(CardShape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CardShape).padding(horizontal = 16.dp, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

@Composable
internal fun Pill(label: String, icon: ImageVector? = null, back: Color = HarborColors.Elevated, ink: Color = HarborColors.Ink, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).background(if (enabled) back else back.copy(alpha = 0.4f)).clickable(enabled = enabled, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 18.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(18.dp)) }
    Text(label, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Device(network: DeviceNetwork, card: DeviceCard, options: DeviceOptions, confirming: Boolean, onSettings: () -> Unit, onConfirm: (Boolean) -> Unit) {
    val here = card.id.isEmpty()
    val synced = card.syncedAt
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(22.dp))) {
        CardPicture(if (card.external) Icons.Outlined.Dns else deviceIcon(card.platform), if (here || card.connected) HarborColors.Accent else HarborColors.InkMuted)
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NameText(card.name, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (here) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                else Box(Modifier.size(8.dp).clip(CircleShape).background(if (card.connected) Connected else HarborColors.InkSubtle))
                Text(deviceState(card, options), color = HarborColors.InkMuted, fontSize = 14.sp)
            }
            if (synced != null) {
                if (confirming) Text("Forgetting it on all your devices also ends its pairing with your other devices.", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                else NameText(pairedOn(synced), color = HarborColors.InkSubtle, fontSize = 13.5.sp)
            }
            if (card.showProcessing) DeviceSwitch("Use for processing", null, card.processing) { network.useForProcessing(card.id, it) }
            if (card.showP2p) DeviceSwitch("Use for P2P", null, card.p2p, enabled = !card.processing) { network.useForP2p(card.id, it) }
            if (here) Box(Modifier.padding(top = 8.dp)) { Pill("Devices and video processing", Icons.Outlined.Settings, onClick = onSettings) }
            if (!here) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirming) {
                    Pill("Cancel") { onConfirm(false) }
                    Pill(if (synced == null) "Forget" else "Forget on this device", ink = Danger) { onConfirm(false); network.forget(card.id, everywhere = false) }
                    if (synced != null) Pill("Forget on all my devices", ink = Danger) { onConfirm(false); network.forget(card.id, everywhere = true) }
                } else {
                    if (card.remote && !card.external) Pill("Remote", back = HarborColors.Accent, ink = HarborColors.OnAccent) { RemoteSession.open(card.id, card.name) }
                    if (card.manage && !card.external) Pill("Settings", onClick = onSettings)
                    if (card.canConnect) Pill("Connect") { network.connect(card.id) }
                    Pill("Forget", ink = HarborColors.InkMuted) { onConfirm(true) }
                }
            }
        }
    }
}

/** A card's large icon, with the accent glowing behind it. */
@Composable
private fun CardPicture(icon: ImageVector, tint: Color) = Box(
    Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(HarborColors.Raised.copy(alpha = 0.6f), Color.Transparent)))
        .background(Brush.radialGradient(listOf(HarborColors.Accent.copy(alpha = 0.14f), Color.Transparent))),
    contentAlignment = Alignment.Center,
) { Icon(icon, null, tint = tint, modifier = Modifier.size(80.dp)) }

/** components/device-center.tsx PairDevice: pick a device or type its address, then the code it shows. */
@Composable
private fun PairDevice(network: DeviceNetwork, external: Boolean = false, onPaired: () -> Unit) {
    val scope = rememberCoroutineScope()
    val flow = remember { PairFlow(network, scope, external, onPaired) }
    DisposableEffect(flow) { onDispose { flow.close() } }
    val state by flow.state.collectAsState()
    val target = state.codeFor
    if (target != null) {
        var code by remember(target) { mutableStateOf("") }
        val field = remember { androidx.compose.ui.focus.FocusRequester() }
        androidx.compose.runtime.LaunchedEffect(target) { runCatching { field.requestFocus() } }
        NameText(
            I18n.tr("Type the code shown on {name}.").replace("{name}", target.name.ifEmpty { I18n.tr("the other device") }),
            color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium,
        )
        HTextField(
            code, { typed -> code = DeviceCrypto.normalizeCode(latinDigits(typed)).take(DeviceCrypto.CODE_LENGTH) }, Modifier.fillMaxWidth().focusRequester(field), label = { NameText("XXXX-XXXX") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
        )
        Error(state.error)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Pair", back = HarborColors.Accent, ink = HarborColors.OnAccent, enabled = !state.busy && code.length == DeviceCrypto.CODE_LENGTH) { flow.submit(code) }
            Pill("Back") { flow.back() }
            if (state.busy) Spinner()
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Devices on your network", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (state.searching || state.busy) Spinner() else IconButton(onClick = flow::search) { Icon(Icons.Rounded.Refresh, "Search again", tint = HarborColors.InkMuted) }
    }
    state.nearby.forEach { device ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).clickable(enabled = !state.busy) { flow.begin(device) }.heightIn(min = 52.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(deviceIcon(device.platform), null, tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
            NameText(device.name, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
    }
    if (state.nearby.isEmpty()) Text(
        if (state.searching) "Looking for devices…" else "No devices found. Open Harbor on the other device and turn on Connect with other devices.",
        color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp,
    )
    var address by rememberSaveable { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        HTextField(
            address, { address = latinDigits(it).take(40) }, Modifier.weight(1f), label = { Text("IP address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        )
        Pill("Continue", enabled = !state.busy && address.isNotBlank()) { flow.byAddress(address) }
    }
    Error(state.error)
}

@Composable
private fun Error(text: String?) {
    if (text != null) Text(text, color = Danger, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun Spinner() = CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
