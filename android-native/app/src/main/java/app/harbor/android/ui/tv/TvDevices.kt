package app.harbor.android.ui.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.SmartScreen
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.devices.DeviceCard
import app.harbor.android.data.devices.DeviceCrypto
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.DeviceOptions
import app.harbor.android.data.devices.NearbyDevice
import app.harbor.android.data.devices.PairFlow
import app.harbor.android.data.devices.RemoteNow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.data.devices.StreamServer
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.devices.deviceIcon
import app.harbor.android.ui.devices.deviceState
import app.harbor.android.ui.devices.pairedOn
import kotlinx.coroutines.delay
import kotlinx.serialization.json.put
import java.util.Locale

private enum class PairField { Ip, Code }
private enum class OpenForm { Pair, ExternalHarbor, ExternalStremio }

/** Big Picture's Your Devices page: paired devices, pairing over LAN, P2P server preference and connection toggles. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvDevices() = withUnit {
    val network = DeviceNetwork.instance ?: return@withUnit
    val scope = rememberCoroutineScope()
    val cards by network.cards.collectAsState(initial = emptyList())
    val records by network.records.collectAsState()
    val options = records.options
    val serverBusy by network.serverBusy.collectAsState()
    val remoteState by RemoteSession.state.collectAsState()

    var openForm by remember { mutableStateOf<OpenForm?>(null) }
    var externalFocusChoice by remember { mutableStateOf(false) }
    var externalReturnFromTyping by remember { mutableStateOf(false) }
    var stremioAddress by remember { mutableStateOf("") }
    var stremioTyping by remember { mutableStateOf(false) }
    var stremioShowError by remember { mutableStateOf(false) }
    var stremioFocusField by remember { mutableStateOf(false) }
    var stremioReach by remember(options.serverUrl) { mutableStateOf<Boolean?>(null) }
    var stremioDialogOpen by remember { mutableStateOf(false) }
    var processingOpen by remember { mutableStateOf(false) }
    var activeCardId by remember { mutableStateOf<String?>(null) }
    var confirmingForget by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf<String?>(null) }

    val pairButtonFocus = remember { FocusRequester() }
    val processingRowFocus = remember { FocusRequester() }
    val externalButtonFocus = remember { FocusRequester() }
    val cardFocuses = remember { mutableMapOf<String, FocusRequester>() }
    fun cardFocus(id: String): FocusRequester = cardFocuses.getOrPut(id) { FocusRequester() }

    val listState = rememberLazyListState()
    val activeCard = activeCardId?.let { id -> cards.firstOrNull { it.id == id } }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { pairButtonFocus.requestFocus() }
    }

    LaunchedEffect(options.serverUrl) {
        stremioReach = null
        if (options.serverUrl.isNotEmpty()) {
            stremioReach = StreamServer.probe(options.serverUrl)
        } else {
            stremioDialogOpen = false
        }
    }

    LaunchedEffect(activeCardId, activeCard) {
        if (activeCardId != null && activeCard == null) {
            activeCardId = null
            confirmingForget = false
            returnFocus = FOCUS_PAIR_BUTTON
        }
    }

    LaunchedEffect(returnFocus) {
        val target = returnFocus ?: return@LaunchedEffect
        returnFocus = null
        withFrameNanos { }
        withFrameNanos { }
        val requester = when (target) {
            FOCUS_PAIR_BUTTON -> pairButtonFocus
            FOCUS_PROCESSING_ROW -> processingRowFocus
            FOCUS_EXTERNAL_BUTTON -> externalButtonFocus
            else -> cardFocuses[target] ?: pairButtonFocus
        }
        if (runCatching { requester.requestFocus() }.isFailure) {
            val fallback = if (target == FOCUS_STREMIO_CARD) externalButtonFocus else pairButtonFocus
            runCatching { fallback.requestFocus() }
        }
    }

    fun closeExternalForm() {
        openForm = null
        stremioAddress = ""
        stremioShowError = false
        externalFocusChoice = false
        externalReturnFromTyping = false
        stremioFocusField = false
        returnFocus = FOCUS_EXTERNAL_BUTTON
    }

    fun saveStremioServer(): Boolean {
        if (!StreamServer.valid(stremioAddress)) {
            stremioShowError = true
            return false
        }
        val url = StreamServer.normalize(stremioAddress)
        network.setOptions { it.copy(serverUrl = url, useServer = true) }
        stremioAddress = ""
        stremioShowError = false
        stremioTyping = false
        stremioFocusField = false
        externalFocusChoice = false
        openForm = null
        returnFocus = FOCUS_STREMIO_CARD
        return true
    }

    if (stremioTyping) {
        BackHandler {
            stremioTyping = false
            stremioFocusField = true
        }
        AddressTypingOverlay(
            label = "Server address",
            value = stremioAddress,
            placeholder = "http://192.168.1.50:11470",
            doneLabel = "Add",
            onValueChange = {
                stremioAddress = it
                stremioShowError = false
            },
            onDone = {
                if (!saveStremioServer()) {
                    stremioTyping = false
                    stremioFocusField = true
                }
            },
        )
        return@withUnit
    }

    val pairingActive = openForm == OpenForm.Pair || openForm == OpenForm.ExternalHarbor
    val externalOpen = openForm == OpenForm.ExternalHarbor || openForm == OpenForm.ExternalStremio

    val onTogglePair: () -> Unit = {
        if (openForm == OpenForm.Pair) {
            openForm = null
            returnFocus = FOCUS_PAIR_BUTTON
        } else {
            openForm = OpenForm.Pair
            externalFocusChoice = false
            externalReturnFromTyping = false
            stremioAddress = ""
            stremioShowError = false
            stremioFocusField = false
        }
    }
    val onToggleExternal: () -> Unit = {
        if (externalOpen) {
            closeExternalForm()
        } else {
            openForm = OpenForm.ExternalHarbor
            externalFocusChoice = options.serverUrl.isEmpty()
            externalReturnFromTyping = false
            stremioAddress = ""
            stremioShowError = false
            stremioFocusField = false
        }
    }

    var harborPanel: (@Composable () -> Unit)? = null
    if (pairingActive) {
        val external = openForm == OpenForm.ExternalHarbor
        val flow = remember(network, external) {
            PairFlow(network, scope, external = external) {
                openForm = null
                externalFocusChoice = false
                externalReturnFromTyping = false
                returnFocus = if (external) FOCUS_EXTERNAL_BUTTON else FOCUS_PAIR_BUTTON
            }
        }
        DisposableEffect(flow) { onDispose { flow.close() } }
        var address by remember(flow) { mutableStateOf("") }
        var code by remember(flow) { mutableStateOf("") }
        var typing by remember(flow) { mutableStateOf<PairField?>(null) }
        val flowState by flow.state.collectAsState()

        if (typing != null) {
            val field = typing!!
            val targetName = flowState.codeFor?.name.orEmpty().ifEmpty { I18n.tr("the other device") }
            BackHandler { typing = null }
            PairTypingOverlay(
                label = if (field == PairField.Ip) I18n.tr("IP address") else I18n.with("Type the code shown on {name}.", targetName),
                value = if (field == PairField.Ip) address else formatPairCode(code),
                placeholder = if (field == PairField.Ip) "192.168.1.20" else "XXXX-XXXX",
                doneLabel = if (field == PairField.Ip) "Continue" else "Pair",
                monospace = field == PairField.Code,
                onKey = { key ->
                    if (field == PairField.Ip) {
                        address += key
                    } else if (key != "-") {
                        code = cleanPairCode(code + key)
                    }
                },
                onBackspace = {
                    if (field == PairField.Ip) address = address.dropLast(1) else code = code.dropLast(1)
                },
                onClear = {
                    if (field == PairField.Ip) address = "" else code = ""
                },
                onDone = {
                    typing = null
                    if (field == PairField.Ip) flow.byAddress(address) else flow.submit(code)
                },
            )
            return@withUnit
        }

        harborPanel = {
            BackHandler {
                if (flowState.codeFor != null) {
                    flow.back()
                    code = ""
                } else if (external) {
                    closeExternalForm()
                } else {
                    openForm = null
                    returnFocus = FOCUS_PAIR_BUTTON
                }
            }
            PairDevicePanel(
                state = flowState,
                address = address,
                code = code,
                autoFocus = !external || options.serverUrl.isNotEmpty() || externalReturnFromTyping,
                onSearch = { flow.search() },
                onBegin = { flow.begin(it) },
                onEditAddress = {
                    if (external) {
                        externalFocusChoice = false
                        externalReturnFromTyping = true
                    }
                    typing = PairField.Ip
                },
                onContinueAddress = { flow.byAddress(address) },
                onEditCode = {
                    if (external) {
                        externalFocusChoice = false
                        externalReturnFromTyping = true
                    }
                    typing = PairField.Code
                },
                onSubmitCode = { flow.submit(code) },
                onBackStep = {
                    flow.back()
                    code = ""
                },
            )
        }
    }

    DevicesPageContent(
        cards = cards,
        options = options,
        serverBusy = serverBusy,
        remoteMinimized = remoteState?.takeIf { !it.visible },
        stremioReach = stremioReach,
        listState = listState,
        pairingOpen = openForm == OpenForm.Pair,
        externalOpen = externalOpen,
        pairButtonFocus = pairButtonFocus,
        processingRowFocus = processingRowFocus,
        externalButtonFocus = externalButtonFocus,
        cardFocus = ::cardFocus,
        onTogglePair = onTogglePair,
        onToggleExternal = onToggleExternal,
        onReopenRemote = { RemoteSession.setVisible(true) },
        onOpenCard = { card ->
            activeCardId = card.id
            confirmingForget = false
        },
        onOpenStremio = { stremioDialogOpen = true },
        onOpenProcessing = { processingOpen = true },
        onEngine = { engine -> network.setOptions { it.copy(engine = engine) } },
        onToggleConnect = { on -> network.setOptions { it.copy(connect = on) } },
        onToggleRemote = { on -> network.setOptions { it.copy(remote = on) } },
        onToggleManage = { on -> network.setOptions { it.copy(manage = on) } },
        onToggleSyncPairings = { on -> network.setOptions { it.copy(syncPairings = on) } },
        pairingPanel = if (openForm == OpenForm.Pair) harborPanel else null,
        externalPanel = if (externalOpen) {
            {
                if (openForm == OpenForm.ExternalStremio) {
                    BackHandler { closeExternalForm() }
                }
                ExternalAddPanel(
                    showChoice = options.serverUrl.isEmpty(),
                    mode = if (openForm == OpenForm.ExternalStremio) "stremio" else "harbor",
                    focusChoiceOnOpen = externalFocusChoice,
                    focusStremioField = stremioFocusField,
                    stremioAddress = stremioAddress,
                    stremioShowError = stremioShowError,
                    onSelectMode = { picked ->
                        externalFocusChoice = false
                        stremioFocusField = false
                        openForm = if (picked == "stremio") OpenForm.ExternalStremio else OpenForm.ExternalHarbor
                    },
                    onEditStremioAddress = {
                        externalFocusChoice = false
                        stremioFocusField = false
                        stremioTyping = true
                    },
                    onSaveStremio = { saveStremioServer() },
                    harborContent = { harborPanel?.invoke() },
                )
            }
        } else {
            null
        },
    )

    if (activeCard != null) {
        DeviceActionsDialog(
            card = activeCard,
            options = options,
            confirming = confirmingForget,
            onConfirming = { confirmingForget = it },
            onRemote = {
                val id = activeCard.id
                val name = activeCard.name
                activeCardId = null
                confirmingForget = false
                RemoteSession.open(id, name)
            },
            onConnect = { network.connect(activeCard.id) },
            onToggleProcessing = { network.useForProcessing(activeCard.id, !activeCard.processing) },
            onToggleP2p = { network.useForP2p(activeCard.id, !activeCard.p2p) },
            onForget = { everywhere ->
                val wasExternal = activeCard.external
                network.forget(activeCard.id, everywhere)
                activeCardId = null
                confirmingForget = false
                returnFocus = if (wasExternal) FOCUS_EXTERNAL_BUTTON else FOCUS_PAIR_BUTTON
            },
            onClose = {
                val id = activeCard.id
                activeCardId = null
                confirmingForget = false
                returnFocus = id
            },
        )
    }

    if (processingOpen) {
        VideoProcessingDialog(
            network = network,
            cards = cards,
            options = options,
            onClose = {
                processingOpen = false
                returnFocus = FOCUS_PROCESSING_ROW
            },
        )
    }

    if (stremioDialogOpen && options.serverUrl.isNotEmpty()) {
        StremioServerDialog(
            url = options.serverUrl,
            options = options,
            reach = stremioReach,
            onReach = { stremioReach = it },
            onToggleUseServer = { network.setOptions { it.copy(useServer = !it.useServer) } },
            onToggleServerOnly = { network.setOptions { it.copy(serverOnly = !it.serverOnly) } },
            onForget = {
                network.setOptions { it.copy(serverUrl = "", serverOnly = false) }
                stremioDialogOpen = false
                returnFocus = FOCUS_EXTERNAL_BUTTON
            },
            onClose = {
                stremioDialogOpen = false
                returnFocus = FOCUS_STREMIO_CARD
            },
        )
    }
}

private const val FOCUS_PAIR_BUTTON = "__pair__"
private const val FOCUS_PROCESSING_ROW = "__processing__"
private const val FOCUS_EXTERNAL_BUTTON = "__external__"
private const val FOCUS_STREMIO_CARD = "__stremio__"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DevicesPageContent(
    cards: List<DeviceCard>,
    options: DeviceOptions,
    serverBusy: Boolean,
    remoteMinimized: RemoteSession.State?,
    stremioReach: Boolean?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    pairingOpen: Boolean,
    externalOpen: Boolean,
    pairButtonFocus: FocusRequester,
    processingRowFocus: FocusRequester,
    externalButtonFocus: FocusRequester,
    cardFocus: (String) -> FocusRequester,
    onTogglePair: () -> Unit,
    onToggleExternal: () -> Unit,
    onReopenRemote: () -> Unit,
    onOpenCard: (DeviceCard) -> Unit,
    onOpenStremio: () -> Unit,
    onOpenProcessing: () -> Unit,
    onEngine: (String) -> Unit,
    onToggleConnect: (Boolean) -> Unit,
    onToggleRemote: (Boolean) -> Unit,
    onToggleManage: (Boolean) -> Unit,
    onToggleSyncPairings: (Boolean) -> Unit,
    pairingPanel: (@Composable () -> Unit)?,
    externalPanel: (@Composable () -> Unit)?,
) {
    val density = LocalDensity.current
    val marginPx = with(density) { u(64f).toPx() }
    val autoEngine = !options.process && options.engine == "auto"
    val deviceCards = remember(cards) { cards.filter { !it.external } }
    val externalCards = remember(cards) { cards.filter { it.external } }
    val externalSlots: List<DeviceCard?> = remember(externalCards, options.serverUrl) {
        externalCards + if (options.serverUrl.isNotEmpty()) listOf(null) else emptyList()
    }
    val readyProcessor = remember(options.processingPeers, cards) {
        options.processingPeers
            .mapNotNull { id -> cards.firstOrNull { it.id == id } }
            .firstOrNull { it.connected && it.showProcessing }
    }
    val processingDetail = when {
        options.processingPeers.isEmpty() || !options.process -> "Off"
        readyProcessor != null -> readyProcessor.name
        else -> "Processor offline"
    }
    val processingDetailRaw = options.processingPeers.isNotEmpty() && options.process && readyProcessor != null

    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(marginPx) { tvPageScroll(marginPx, marginPx) }) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = u(8f)),
                contentPadding = PaddingValues(start = u(4f), end = u(4f), top = u(2f), bottom = u(56f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                item(key = "header") {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = u(2f)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(u(12f)),
                    ) {
                        Text(
                            "Your Devices",
                            color = HarborColors.Ink,
                            fontSize = s(22f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        )
                        DeviceButton(
                            label = if (pairingOpen) "Cancel" else "Pair device",
                            icon = if (pairingOpen) Icons.Rounded.Close else Icons.Rounded.Add,
                            focus = pairButtonFocus,
                            onClick = onTogglePair,
                        )
                        if (remoteMinimized != null) {
                            Spacer(Modifier.weight(1f))
                            DeviceButton(
                                label = I18n.tr("Remote") + " · " + remoteMinimized.name.ifEmpty { "Harbor" },
                                rawLabel = true,
                                icon = Icons.Outlined.SmartScreen,
                                pressed = true,
                                onClick = onReopenRemote,
                            )
                        }
                    }
                }

                if (pairingPanel != null) {
                    item(key = "pairing-panel") { pairingPanel() }
                }

                items(deviceCards.chunked(3), key = { row -> "cards:" + row.joinToString("|") { it.id } }) { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(u(10f)),
                    ) {
                        row.forEach { card ->
                            DeviceCardTile(
                                card = card,
                                options = options,
                                focus = cardFocus(card.id),
                                modifier = Modifier.weight(1f),
                                onClick = { if (card.id.isNotEmpty()) onOpenCard(card) },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }

                item(key = "p2p-playback") {
                    Column(
                        Modifier.padding(top = u(4f)),
                        verticalArrangement = Arrangement.spacedBy(u(6f)),
                    ) {
                        HeadingRow(Control.Heading("p2pHeading", "P2P playback"))
                        Row(
                            Modifier.widthIn(max = RowWidth).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(u(6f)),
                        ) {
                            DeviceChoiceCell(
                                label = "Prefer selected servers",
                                selected = !autoEngine,
                                modifier = Modifier.weight(1f),
                                onClick = { onEngine("") },
                            )
                            DeviceChoiceCell(
                                label = "Automatic when needed",
                                selected = autoEngine,
                                modifier = Modifier.weight(1f),
                                onClick = { onEngine("auto") },
                            )
                        }
                    }
                }

                item(key = "toggle-connect") {
                    Column(verticalArrangement = Arrangement.spacedBy(u(4f))) {
                        DeviceSwitchRow(
                            label = "Connect with other devices",
                            detail = "Pairing, remote control and playing through another device.",
                            checked = options.connect,
                            onToggle = { onToggleConnect(!options.connect) },
                        )
                        if (serverBusy) {
                            Text(
                                "Another app on this device is using Harbor's connection port.",
                                color = HarborColors.Accent,
                                fontSize = s(9f),
                                lineHeight = s(13f),
                                modifier = Modifier.widthIn(max = RowWidth).padding(horizontal = u(12f)),
                            )
                        }
                    }
                }

                if (options.connect) {
                    item(key = "toggle-remote") {
                        DeviceSwitchRow(
                            label = "Allow paired devices to control Harbor",
                            detail = null,
                            checked = options.remote,
                            onToggle = { onToggleRemote(!options.remote) },
                        )
                    }
                    item(key = "toggle-manage") {
                        DeviceSwitchRow(
                            label = "Let paired devices edit settings",
                            detail = "Playback, subtitle and appearance settings only. Never your keys, sign-ins or addresses.",
                            checked = options.manage,
                            onToggle = { onToggleManage(!options.manage) },
                        )
                    }
                }

                item(key = "video-processing") {
                    DevicePushRow(
                        label = "Video processing",
                        detail = processingDetail,
                        rawDetail = processingDetailRaw,
                        focus = processingRowFocus,
                        onClick = onOpenProcessing,
                    )
                }

                item(key = "toggle-sync") {
                    DeviceSwitchRow(
                        label = "Pair my devices automatically",
                        detail = "Devices signed in to your Harbor account pair with each other. They connect when they are on the same network.",
                        checked = options.syncPairings,
                        onToggle = { onToggleSyncPairings(!options.syncPairings) },
                    )
                }

                item(key = "external-header") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = u(10f)),
                        verticalArrangement = Arrangement.spacedBy(u(4f)),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(u(12f)),
                        ) {
                            Text(
                                "External Streaming Servers",
                                color = HarborColors.Ink,
                                fontSize = s(18f),
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                            )
                            DeviceButton(
                                label = if (externalOpen) "Cancel" else "Add",
                                icon = if (externalOpen) Icons.Rounded.Close else Icons.Rounded.Add,
                                focus = externalButtonFocus,
                                onClick = onToggleExternal,
                            )
                        }
                        Text(
                            "Streaming only. No remote control or settings access.",
                            color = HarborColors.InkMuted,
                            fontSize = s(9.5f),
                            lineHeight = s(13.5f),
                        )
                    }
                }

                if (externalPanel != null) {
                    item(key = "external-panel") { externalPanel() }
                }

                items(
                    externalSlots.chunked(3),
                    key = { row -> "ext:" + row.joinToString("|") { it?.id ?: FOCUS_STREMIO_CARD } },
                ) { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(u(10f)),
                    ) {
                        row.forEach { card ->
                            if (card != null) {
                                DeviceCardTile(
                                    card = card,
                                    options = options,
                                    focus = cardFocus(card.id),
                                    modifier = Modifier.weight(1f),
                                    onClick = { onOpenCard(card) },
                                )
                            } else {
                                StremioServerCardTile(
                                    url = options.serverUrl,
                                    options = options,
                                    reach = stremioReach,
                                    focus = cardFocus(FOCUS_STREMIO_CARD),
                                    modifier = Modifier.weight(1f),
                                    onClick = onOpenStremio,
                                )
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        HintBar(
            Modifier.align(Alignment.BottomEnd),
            listOf("OK" to "Select", "Back" to if (pairingOpen || externalOpen) "Cancel" else "Back"),
        )
    }
}

@Composable
private fun DeviceCardTile(
    card: DeviceCard,
    options: DeviceOptions,
    focus: FocusRequester,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val radius = u(8f)
    val shape = RoundedCornerShape(radius)
    val active = card.id.isEmpty() || card.connected
    val status = deviceState(card, options)

    Column(
        modifier
            .heightIn(min = u(86f))
            .bpFocus(focused, radius)
            .focusRequester(focus)
            .clip(shape)
            .background(HarborColors.Surface)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(u(12f)),
        verticalArrangement = Arrangement.spacedBy(u(6f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(u(10f)),
        ) {
            Icon(
                if (card.external) Icons.Outlined.Dns else deviceIcon(card.platform),
                null,
                tint = if (active) HarborColors.Accent else HarborColors.InkMuted,
                modifier = Modifier.size(u(26f)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(2f))) {
                NameText(
                    card.name,
                    color = HarborColors.Ink,
                    fontSize = s(12f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    status,
                    color = if (card.unpaired) HarborColors.Accent else HarborColors.InkMuted,
                    fontSize = s(9f),
                    lineHeight = s(12f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        card.syncedAt?.let { at ->
            NameText(
                pairedOn(at),
                color = HarborColors.InkSubtle,
                fontSize = s(7.5f),
                lineHeight = s(10.5f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (card.processing) {
            Text(
                "Use for processing",
                color = HarborColors.Accent,
                fontSize = s(7.5f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (card.p2p) {
            Text(
                "Use for P2P",
                color = HarborColors.Accent,
                fontSize = s(7.5f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PairDevicePanel(
    state: PairFlow.State,
    address: String,
    code: String,
    autoFocus: Boolean = true,
    onSearch: () -> Unit,
    onBegin: (NearbyDevice) -> Unit,
    onEditAddress: () -> Unit,
    onContinueAddress: () -> Unit,
    onEditCode: () -> Unit,
    onSubmitCode: () -> Unit,
    onBackStep: () -> Unit,
) {
    val searchFocus = remember { FocusRequester() }
    val firstNearbyFocus = remember { FocusRequester() }
    val ipFieldFocus = remember { FocusRequester() }
    val codeFieldFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(u(10f))
    val target = state.codeFor

    LaunchedEffect(target != null) {
        withFrameNanos { }
        withFrameNanos { }
        if (target != null) {
            runCatching { codeFieldFocus.requestFocus() }
        } else if (autoFocus) {
            val picked = if (state.nearby.isNotEmpty()) firstNearbyFocus else ipFieldFocus
            if (runCatching { picked.requestFocus() }.isFailure) {
                runCatching { searchFocus.requestFocus() }
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .padding(u(14f)),
        verticalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        if (target == null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                Text(
                    "Devices on your network",
                    color = HarborColors.Ink,
                    fontSize = s(12.5f),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                DeviceButton(
                    label = "Search again",
                    icon = Icons.Rounded.Refresh,
                    enabled = !state.searching && !state.busy,
                    focus = searchFocus,
                    onClick = onSearch,
                )
            }

            when {
                state.searching && state.nearby.isEmpty() -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u(8f)),
                    modifier = Modifier.padding(vertical = u(4f)),
                ) {
                    CircularProgressIndicator(Modifier.size(u(14f)), color = HarborColors.Ink, strokeWidth = u(1.8f))
                    Text("Looking for devices…", color = HarborColors.InkMuted, fontSize = s(9.5f))
                }
                state.nearby.isEmpty() -> Text(
                    "No devices found. Open Harbor on the other device and turn on Connect with other devices.",
                    color = HarborColors.InkMuted,
                    fontSize = s(9.5f),
                    lineHeight = s(13.5f),
                )
                else -> Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
                    state.nearby.forEachIndexed { i, device ->
                        NearbyDeviceRow(
                            device = device,
                            enabled = !state.busy,
                            focus = if (i == 0) firstNearbyFocus else null,
                            onClick = { onBegin(device) },
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(8f)),
            ) {
                DeviceFieldButton(
                    label = "IP address",
                    value = address,
                    placeholder = "192.168.1.20",
                    monospace = false,
                    focus = ipFieldFocus,
                    modifier = Modifier.weight(1f),
                    onClick = onEditAddress,
                )
                DeviceButton(
                    label = "Continue",
                    pressed = address.isNotBlank(),
                    enabled = !state.busy,
                    onClick = onContinueAddress,
                )
            }
        } else {
            val deviceName = target.name.ifEmpty { I18n.tr("the other device") }
            NameText(
                I18n.with("Type the code shown on {name}.", deviceName),
                color = HarborColors.Ink,
                fontSize = s(11.5f),
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(8f)),
            ) {
                DeviceFieldButton(
                    label = "Pair",
                    value = formatPairCode(code),
                    placeholder = "XXXX-XXXX",
                    monospace = true,
                    focus = codeFieldFocus,
                    modifier = Modifier.weight(1f),
                    onClick = onEditCode,
                )
                DeviceButton(
                    label = "Pair",
                    pressed = cleanPairCode(code).length == DeviceCrypto.CODE_LENGTH,
                    enabled = !state.busy && cleanPairCode(code).isNotEmpty(),
                    onClick = onSubmitCode,
                )
                DeviceButton(
                    label = "Cancel",
                    enabled = !state.busy,
                    onClick = onBackStep,
                )
            }
        }

        if (state.busy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(8f)),
            ) {
                CircularProgressIndicator(Modifier.size(u(13f)), color = HarborColors.Ink, strokeWidth = u(1.8f))
                Text("Connecting…", color = HarborColors.InkMuted, fontSize = s(9f))
            }
        }

        state.error?.let { err ->
            Text(err, color = HarborColors.Accent, fontSize = s(9.5f), lineHeight = s(13f))
        }
    }
}

@Composable
private fun NearbyDeviceRow(
    device: NearbyDevice,
    enabled: Boolean,
    focus: FocusRequester?,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(u(7f))
    Row(
        Modifier.widthIn(max = RowWidth).fillMaxWidth().heightIn(min = u(38f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Elevated)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f), vertical = u(8f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        Icon(deviceIcon(device.platform), null, tint = ink, modifier = Modifier.size(u(15f)))
        Column(Modifier.weight(1f)) {
            NameText(
                device.name.ifEmpty { "Harbor" },
                color = ink,
                fontSize = s(10.5f),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            NameText(
                device.host,
                color = ink.copy(alpha = 0.65f),
                fontSize = s(8.5f),
                maxLines = 1,
            )
        }
        Text("Pair device", color = if (focused) HarborColors.Canvas else HarborColors.Accent, fontSize = s(9f), fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(u(12f)))
    }
}

@Composable
internal fun DeviceFieldButton(
    label: String,
    value: String,
    placeholder: String,
    monospace: Boolean,
    focus: FocusRequester?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(u(7f))
    Row(
        modifier
            .height(u(34f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Elevated)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        Text(
            label,
            color = if (focused) HarborColors.Canvas.copy(alpha = 0.72f) else HarborColors.InkMuted,
            fontSize = s(9.5f),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        NameText(
            value.ifEmpty { placeholder },
            color = if (value.isEmpty()) ink.copy(alpha = 0.5f) else ink,
            fontSize = s(10.5f),
            fontWeight = if (monospace && value.isNotEmpty()) FontWeight.Bold else FontWeight.Medium,
            fontFamily = if (monospace) FontFamily.Monospace else null,
            letterSpacing = if (monospace && value.isNotEmpty()) 1.5.sp else 0.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Rounded.Keyboard, null, tint = ink.copy(alpha = 0.7f), modifier = Modifier.size(u(12f)))
    }
}

@Composable
private fun PairTypingOverlay(
    label: String,
    value: String,
    placeholder: String,
    doneLabel: String,
    monospace: Boolean,
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    onBackspace()
                    true
                }
                else -> {
                    val ch = native.unicodeChar
                    if (ch != 0 && !Character.isISOControl(ch)) {
                        onKey(ch.toChar().toString())
                        true
                    } else {
                        false
                    }
                }
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = u(14f)),
            verticalArrangement = Arrangement.spacedBy(u(8f)),
        ) {
            NameText(label, color = HarborColors.InkMuted, fontSize = s(11f), fontWeight = FontWeight.SemiBold)
            val shape = RoundedCornerShape(u(8f))
            Box(
                Modifier.fillMaxWidth().height(u(36f)).clip(shape).background(HarborColors.Surface)
                    .border(1.dp, HarborColors.Ink.copy(alpha = 0.55f), shape)
                    .padding(horizontal = u(14f)),
                contentAlignment = Alignment.CenterStart,
            ) {
                NameText(
                    if (value.isEmpty()) placeholder else "$value|",
                    color = if (value.isEmpty()) HarborColors.InkSubtle else HarborColors.Ink,
                    fontSize = s(if (monospace) 14f else 11.5f),
                    fontWeight = if (monospace) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = if (monospace) FontFamily.Monospace else null,
                    letterSpacing = if (monospace) 2.sp else 0.sp,
                    maxLines = 1,
                )
            }
        }
        TvKeyboard(
            Modifier.align(Alignment.BottomCenter).padding(bottom = u(28f)),
            onKey = onKey,
            onBackspace = onBackspace,
            onClear = onClear,
            onDone = onDone,
            done = doneLabel,
            address = false,
        )
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Type", "Back" to "Cancel"))
    }
}

@Composable
private fun DeviceActionsDialog(
    card: DeviceCard,
    options: DeviceOptions,
    confirming: Boolean,
    onConfirming: (Boolean) -> Unit,
    onRemote: () -> Unit,
    onConnect: () -> Unit,
    onToggleProcessing: () -> Unit,
    onToggleP2p: () -> Unit,
    onForget: (everywhere: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val forgetFocus = remember { FocusRequester() }
    val cancelConfirmFocus = remember { FocusRequester() }
    var focusForgetAfterCloseConfirm by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {
            if (confirming) {
                focusForgetAfterCloseConfirm = true
                onConfirming(false)
            } else {
                onClose()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler {
            if (confirming) {
                focusForgetAfterCloseConfirm = true
                onConfirming(false)
            } else {
                onClose()
            }
        }
        Box(
            Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = 0.82f)),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(u(12f))
            Column(
                Modifier.width(u(340f)).heightIn(max = u(440f))
                    .clip(shape).background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, shape)
                    .padding(u(20f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u(10f)),
                ) {
                    Icon(
                        if (card.external) Icons.Outlined.Dns else deviceIcon(card.platform),
                        null,
                        tint = if (card.connected) HarborColors.Accent else HarborColors.InkMuted,
                        modifier = Modifier.size(u(24f)),
                    )
                    Column(Modifier.weight(1f)) {
                        NameText(
                            card.name,
                            color = HarborColors.Ink,
                            fontSize = s(15f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            deviceState(card, options),
                            color = if (card.unpaired) HarborColors.Accent else HarborColors.InkMuted,
                            fontSize = s(9f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                card.syncedAt?.let { at ->
                    if (confirming) {
                        Text(
                            "Forgetting it on all your devices also ends its pairing with your other devices.",
                            color = HarborColors.InkMuted,
                            fontSize = s(9f),
                            lineHeight = s(13f),
                        )
                    } else {
                        NameText(
                            pairedOn(at),
                            color = HarborColors.InkSubtle,
                            fontSize = s(8.5f),
                            lineHeight = s(12f),
                        )
                    }
                }

                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(u(6f)),
                ) {
                    if (confirming) {
                        DeviceMenuRow(
                            label = "Cancel",
                            focus = cancelConfirmFocus,
                            onClick = {
                                focusForgetAfterCloseConfirm = true
                                onConfirming(false)
                            },
                        )
                        if (card.syncedAt == null) {
                            DeviceMenuRow(
                                label = "Forget",
                                icon = Icons.Rounded.Delete,
                                accent = true,
                                onClick = { onForget(false) },
                            )
                        } else {
                            DeviceMenuRow(
                                label = "Forget on this device",
                                icon = Icons.Rounded.Delete,
                                accent = true,
                                onClick = { onForget(false) },
                            )
                            DeviceMenuRow(
                                label = "Forget on all my devices",
                                icon = Icons.Rounded.Delete,
                                accent = true,
                                onClick = { onForget(true) },
                            )
                        }
                    } else {
                        var assignedFirst = false
                        fun takeFirst(): FocusRequester? = if (!assignedFirst) {
                            assignedFirst = true
                            firstFocus
                        } else {
                            null
                        }

                        if (card.remote && !card.external) {
                            DeviceMenuRow(
                                label = "Remote",
                                icon = Icons.Outlined.SmartScreen,
                                focus = takeFirst(),
                                onClick = onRemote,
                            )
                        }
                        if (card.canConnect) {
                            DeviceMenuRow(
                                label = "Connect",
                                icon = Icons.Rounded.Link,
                                focus = takeFirst(),
                                onClick = {
                                    onConnect()
                                    runCatching { forgetFocus.requestFocus() }
                                },
                            )
                        }
                        if (card.showProcessing) {
                            DeviceSwitchRow(
                                label = "Use for processing",
                                detail = null,
                                checked = card.processing,
                                focus = takeFirst(),
                                onToggle = onToggleProcessing,
                            )
                        }
                        if (card.showP2p) {
                            DeviceSwitchRow(
                                label = "Use for P2P",
                                detail = null,
                                checked = card.p2p,
                                enabled = !card.processing,
                                focus = if (!card.processing) takeFirst() else null,
                                onToggle = onToggleP2p,
                            )
                        }
                        DeviceMenuRow(
                            label = "Forget",
                            icon = Icons.Rounded.Delete,
                            focus = forgetFocus,
                            onClick = { onConfirming(true) },
                        )
                    }
                }
            }
        }

        LaunchedEffect(confirming) {
            val hasPrimary = (card.remote && !card.external) ||
                card.canConnect ||
                card.showProcessing ||
                (card.showP2p && !card.processing)
            val target = when {
                confirming -> cancelConfirmFocus
                focusForgetAfterCloseConfirm -> {
                    focusForgetAfterCloseConfirm = false
                    forgetFocus
                }
                hasPrimary -> firstFocus
                else -> forgetFocus
            }
            repeat(15) {
                delay(30)
                if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
}

/** Full-screen remote control overlay shown on TV while a [RemoteSession] is active and visible. */
@Composable
fun TvDeviceRemoteHost() {
    val state by RemoteSession.state.collectAsState()
    val active = state?.takeIf { it.visible } ?: return
    withUnit {
        val selectFocus = remember { FocusRequester() }
        Dialog(
            onDismissRequest = { RemoteSession.setVisible(false) },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
        ) {
            BackHandler { RemoteSession.setVisible(false) }
            // Left is left on the other screen, whatever this app's language.
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = u(36f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(u(12f)),
                ) {
                    Text(
                        "Remote",
                        color = HarborColors.InkSubtle,
                        fontSize = s(8.5f),
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp,
                    )
                    when {
                        active.failed -> Text(
                            "Connection failed",
                            color = HarborColors.Accent,
                            fontSize = s(22f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        )
                        !active.connected -> Text(
                            "Connecting…",
                            color = HarborColors.InkMuted,
                            fontSize = s(22f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                        )
                        else -> NameText(
                            active.name.ifEmpty { "Harbor" },
                            color = HarborColors.Ink,
                            fontSize = s(22f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    RemoteNowSummary(active.connected, active.now)

                    Spacer(Modifier.height(u(4f)))

                    DeviceButton(
                        label = "Up",
                        icon = Icons.Rounded.KeyboardArrowUp,
                        onClick = { RemoteSession.send("nav") { put("key", "up") } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(u(10f)), verticalAlignment = Alignment.CenterVertically) {
                        DeviceButton(
                            label = "Left",
                            icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            onClick = { RemoteSession.send("nav") { put("key", "left") } },
                        )
                        DeviceButton(
                            label = "Select",
                            pressed = true,
                            focus = selectFocus,
                            onClick = { RemoteSession.send("nav") { put("key", "select") } },
                        )
                        DeviceButton(
                            label = "Right",
                            icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            onClick = { RemoteSession.send("nav") { put("key", "right") } },
                        )
                    }
                    DeviceButton(
                        label = "Down",
                        icon = Icons.Rounded.KeyboardArrowDown,
                        onClick = { RemoteSession.send("nav") { put("key", "down") } },
                    )

                    Spacer(Modifier.height(u(4f)))

                    Row(horizontalArrangement = Arrangement.spacedBy(u(8f)), verticalAlignment = Alignment.CenterVertically) {
                        DeviceButton(
                            label = "Back",
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            onClick = { RemoteSession.send("nav") { put("key", "back") } },
                        )
                        if (active.now.hasPrevious) {
                            DeviceButton(
                                label = "Previous",
                                icon = Icons.Rounded.FastRewind,
                                onClick = { RemoteSession.send("prevEpisode") },
                            )
                        }
                        DeviceButton(
                            label = "-10s",
                            rawLabel = true,
                            icon = Icons.Rounded.Replay10,
                            onClick = {
                                val next = (active.now.positionSec - 10.0).coerceAtLeast(0.0)
                                RemoteSession.send("seek") { put("positionSec", next) }
                            },
                        )
                        DeviceButton(
                            label = if (active.now.playing) "Pause" else "Play",
                            icon = if (active.now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            pressed = active.now.playing,
                            onClick = { RemoteSession.send("togglePlayback") },
                        )
                        DeviceButton(
                            label = "+10s",
                            rawLabel = true,
                            icon = Icons.Rounded.Forward10,
                            onClick = {
                                val raw = active.now.positionSec + 10.0
                                val next = if (active.now.durationSec > 0.0) raw.coerceAtMost(active.now.durationSec) else raw
                                RemoteSession.send("seek") { put("positionSec", next) }
                            },
                        )
                        if (active.now.hasNext) {
                            DeviceButton(
                                label = "Next",
                                icon = Icons.Rounded.SkipNext,
                                onClick = { RemoteSession.send("nextEpisode") },
                            )
                        }
                        DeviceButton(
                            label = "Home",
                            icon = Icons.Rounded.Home,
                            onClick = { RemoteSession.send("goView") { put("view", "home") } },
                        )
                        if (DeviceNetwork.instance?.opensSearch(active.id) == true) DeviceButton(
                            label = "Search",
                            icon = Icons.Rounded.Search,
                            onClick = { RemoteSession.send("openSearch") },
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(u(8f)), verticalAlignment = Alignment.CenterVertically) {
                        DeviceButton(
                            label = if (active.now.muted) "Unmute" else "Mute",
                            icon = if (active.now.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            pressed = active.now.muted,
                            onClick = { RemoteSession.send("setMuted") { put("muted", !active.now.muted) } },
                        )
                        DeviceButton(
                            label = "−",
                            rawLabel = true,
                            onClick = {
                                val next = (active.now.volume - 0.1).coerceIn(0.0, 1.0)
                                RemoteSession.send("setVolume") { put("volume", next) }
                            },
                        )
                        DeviceButton(
                            label = "+",
                            rawLabel = true,
                            onClick = {
                                val next = (active.now.volume + 0.1).coerceIn(0.0, 1.0)
                                RemoteSession.send("setVolume") { put("volume", next) }
                            },
                        )
                        if (active.now.canToggleSubtitles) {
                            DeviceButton(
                                label = "Subtitles",
                                icon = Icons.Rounded.Subtitles,
                                pressed = active.now.subtitlesOn,
                                onClick = { RemoteSession.send("toggleSubtitles") },
                            )
                        }
                        DeviceButton(
                            label = "Disconnect",
                            icon = Icons.Rounded.Close,
                            accent = true,
                            onClick = { RemoteSession.close() },
                        )
                    }
                }
                HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Close"))
            } }
            LaunchedEffect(active.id) {
                repeat(15) {
                    delay(30)
                    if (runCatching { selectFocus.requestFocus() }.isSuccess) return@LaunchedEffect
                }
            }
        }
    }
}

@Composable
private fun RemoteNowSummary(connected: Boolean, now: RemoteNow) {
    if (!connected) return
    if (now.idle) {
        Text("Nothing playing", color = HarborColors.InkSubtle, fontSize = s(10f))
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(u(2f))) {
        NameText(
            now.title.orEmpty(),
            color = HarborColors.Ink,
            fontSize = s(11.5f),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val details = buildList {
            if (now.season != null && now.episode != null) {
                val ep = "S${now.season} E${now.episode}"
                add(now.episodeName?.takeIf { it.isNotBlank() }?.let { "$ep · $it" } ?: ep)
            }
            if (now.durationSec > 0.0) {
                add("${formatClockSec(now.positionSec)} / ${formatClockSec(now.durationSec)}")
            }
        }.joinToString("  ·  ")
        if (details.isNotEmpty()) {
            NameText(details, color = HarborColors.InkMuted, fontSize = s(9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DeviceButton(
    label: String,
    rawLabel: Boolean = false,
    icon: ImageVector? = null,
    pressed: Boolean = false,
    accent: Boolean = false,
    enabled: Boolean = true,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(6f))
    val fill = when {
        focused -> HarborColors.Ink
        pressed -> HarborColors.Raised
        else -> HarborColors.Surface
    }
    val ink = when {
        focused -> HarborColors.Canvas
        accent -> HarborColors.Accent
        else -> HarborColors.Ink
    }
    Row(
        Modifier.height(u(32f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(shape)
            .background(fill)
            .then(if (!focused && !pressed) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(5f)),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(u(12f))) }
        if (rawLabel) {
            NameText(label, color = ink, fontSize = s(9.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text(label, color = ink, fontSize = s(9.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DeviceChoiceCell(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(5f))
    Box(
        modifier.height(u(32f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .semantics { this.selected = selected }
            .clip(shape)
            .background(
                when {
                    focused -> HarborColors.Ink
                    selected -> HarborColors.Raised
                    else -> HarborColors.Surface
                },
            )
            .then(if (!focused && !selected) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(10f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused) HarborColors.Canvas else if (selected) HarborColors.Ink else HarborColors.InkSubtle,
            fontSize = s(9.5f),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DeviceSwitchRow(
    label: String,
    detail: String?,
    checked: Boolean,
    enabled: Boolean = true,
    focus: FocusRequester? = null,
    onToggle: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(u(7f))
    Row(
        Modifier.widthIn(max = RowWidth).fillMaxWidth().heightIn(min = u(38f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics { stateDescription = I18n.tr(if (checked) "On" else "Off") }
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Surface)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onToggle)
            .padding(horizontal = u(12f), vertical = u(8f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(14f)),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(1f))) {
            Text(label, color = ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold)
            detail?.let { Text(it, color = ink.copy(alpha = 0.65f), fontSize = s(8.5f), lineHeight = s(12f)) }
        }
        Text(
            if (checked) "On" else "Off",
            color = ink.copy(alpha = if (checked) 1f else 0.6f),
            fontSize = s(9.5f),
            fontWeight = FontWeight.SemiBold,
        )
        val track = if (checked) (if (focused) HarborColors.Canvas else HarborColors.Accent) else ink.copy(alpha = 0.25f)
        Box(
            Modifier.width(u(26f)).height(u(15f)).clip(CircleShape).background(track).padding(u(2f)),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier.size(u(11f)).clip(CircleShape).background(
                    if (focused) HarborColors.Ink else if (checked) HarborColors.Canvas else HarborColors.Ink,
                ),
            )
        }
    }
}

@Composable
internal fun DeviceMenuRow(
    label: String,
    icon: ImageVector? = null,
    accent: Boolean = false,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(6f))
    val ink = when {
        focused -> HarborColors.Canvas
        accent -> HarborColors.Accent
        else -> HarborColors.Ink
    }
    Row(
        Modifier.fillMaxWidth().height(u(34f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Elevated)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(8f)),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(u(13f))) }
        Text(label, color = ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun cleanPairCode(raw: String): String =
    DeviceCrypto.normalizeCode(raw).take(DeviceCrypto.CODE_LENGTH)

private fun formatPairCode(raw: String): String {
    val clean = cleanPairCode(raw)
    return if (clean.length > 4) "${clean.take(4)}-${clean.drop(4)}" else clean
}

private fun formatClockSec(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%d:%02d".format(Locale.US, m, s)
}
