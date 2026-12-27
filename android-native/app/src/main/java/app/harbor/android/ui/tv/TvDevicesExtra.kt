package app.harbor.android.ui.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.devices.DeviceCard
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.DeviceOptions
import app.harbor.android.data.devices.ProcessedPicture
import app.harbor.android.data.devices.StreamServer
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.devices.PictureDials
import app.harbor.android.ui.devices.ShaderModes
import app.harbor.android.ui.devices.latinDigits
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ComputerPlatform = Regex("windows|mac|linux|desktop|laptop|pc", RegexOption.IGNORE_CASE)

/** A TV Devices push row with a trailing chevron, matching [DeviceSwitchRow]. */
@Composable
internal fun DevicePushRow(
    label: String,
    detail: String?,
    rawLabel: Boolean = false,
    rawDetail: Boolean = false,
    focus: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val shape = RoundedCornerShape(u(7f))
    Row(
        Modifier.widthIn(max = RowWidth).fillMaxWidth().heightIn(min = u(38f))
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Surface)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f), vertical = u(8f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(14f)),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(1f))) {
            if (rawLabel) {
                NameText(label, color = ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(label, color = ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            detail?.let { text ->
                if (rawDetail) {
                    NameText(text, color = ink.copy(alpha = 0.65f), fontSize = s(8.5f), lineHeight = s(12f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(text, color = ink.copy(alpha = 0.65f), fontSize = s(8.5f), lineHeight = s(12f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(u(13f)))
    }
}

/** The same panel over the player. */
@Composable
fun TvVideoProcessing(onClose: () -> Unit) = withUnit {
    val network = DeviceNetwork.instance ?: return@withUnit
    val cards by network.cards.collectAsState(emptyList())
    val records by network.records.collectAsState()
    VideoProcessingDialog(network, cards, records.options, onClose)
}

/** Full-height side panel for video processing setup, picture dials, shaders and HDR controls. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoProcessingDialog(
    network: DeviceNetwork,
    cards: List<DeviceCard>,
    options: DeviceOptions,
    onClose: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val density = LocalDensity.current
    val marginPx = with(density) { u(48f).toPx() }
    val chosen = remember(options.processingPeers, cards) {
        options.processingPeers.mapNotNull { id -> cards.firstOrNull { it.id == id } }
    }
    val ready = chosen.firstOrNull { it.connected && it.showProcessing }
    val emptyPeers = options.processingPeers.isEmpty()

    fun setPicture(change: (ProcessedPicture) -> ProcessedPicture) {
        network.setOptions { it.copy(picture = change(it.picture)) }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(onBack = onClose)
        Box(Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = 0.82f))) {
            val shape = RoundedCornerShape(topStart = u(12f), bottomStart = u(12f))
            Column(
                Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(max = u(430f))
                    .fillMaxWidth(0.92f)
                    .clip(shape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, shape)
                    .padding(horizontal = u(20f), vertical = u(18f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                Text(
                    "Video processing",
                    color = HarborColors.Ink,
                    fontSize = s(16f),
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                )

                CompositionLocalProvider(
                    LocalBringIntoViewSpec provides remember(marginPx) { tvPageScroll(marginPx, marginPx) },
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(top = u(2f), bottom = u(24f)),
                        verticalArrangement = Arrangement.spacedBy(u(8f)),
                    ) {
                        if (emptyPeers) {
                            val computers = cards.filter {
                                it.id.isNotEmpty() && !it.external &&
                                    (it.showProcessing || ComputerPlatform.containsMatchIn(it.platform))
                            }
                            val readyComputers = computers.filter { it.connected && it.showProcessing }

                            item(key = "intro") {
                                Text(
                                    "A paired computer can adjust the picture and apply shaders before sending the video to your TV.",
                                    color = HarborColors.InkMuted,
                                    fontSize = s(9.5f),
                                    lineHeight = s(13.5f),
                                )
                            }
                            if (computers.isEmpty()) {
                                item(key = "no-computer") {
                                    NameText(
                                        I18n.tr("No computer is paired. Pair one in {devices}.")
                                            .replace("{devices}", I18n.tr("Your Devices")),
                                        color = HarborColors.Ink,
                                        fontSize = s(10f),
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = s(14f),
                                    )
                                }
                            } else {
                                computers.filterNot { it in readyComputers }.forEach { computer ->
                                    item(key = "computer-note:${computer.id}") {
                                        val name = computer.name.ifEmpty { "Harbor" }
                                        val line = if (computer.connected) {
                                            I18n.with("On {name}, turn on “{setting}” in Harbor.", name)
                                                .replace("{setting}", I18n.tr("Process video for paired devices"))
                                        } else {
                                            I18n.with(
                                                "{name} is offline. Open Harbor on that computer and check that both devices are on the same network.",
                                                name,
                                            )
                                        }
                                        NameText(
                                            line,
                                            color = HarborColors.Ink,
                                            fontSize = s(9.5f),
                                            lineHeight = s(13.5f),
                                        )
                                    }
                                }
                                readyComputers.forEachIndexed { index, computer ->
                                    item(key = "computer-pick:${computer.id}") {
                                        DevicePushRow(
                                            label = computer.name.ifEmpty { "Harbor" },
                                            detail = "Use for processing",
                                            rawLabel = true,
                                            focus = if (index == 0) firstFocus else null,
                                            onClick = { network.useForProcessing(computer.id, true) },
                                        )
                                    }
                                }
                            }
                            item(key = "close-empty") {
                                Spacer(Modifier.height(u(4f)))
                                DeviceMenuRow(
                                    label = "Close",
                                    icon = Icons.Rounded.Close,
                                    focus = if (readyComputers.isEmpty()) firstFocus else null,
                                    onClick = onClose,
                                )
                            }
                        } else {
                            item(key = "proc-switch") {
                                Column(verticalArrangement = Arrangement.spacedBy(u(4f))) {
                                    DeviceSwitchRow(
                                        label = "Video processing",
                                        detail = null,
                                        checked = options.process,
                                        focus = firstFocus,
                                        onToggle = { network.setOptions { it.copy(process = !it.process) } },
                                    )
                                    if (ready != null) {
                                        NameText(
                                            ready.name,
                                            color = HarborColors.InkSubtle,
                                            fontSize = s(8.5f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = u(12f)),
                                        )
                                    } else {
                                        Text(
                                            "Processor offline",
                                            color = HarborColors.InkSubtle,
                                            fontSize = s(8.5f),
                                            modifier = Modifier.padding(horizontal = u(12f)),
                                        )
                                    }
                                }
                            }

                            if (options.process) {
                                item(key = "picture-heading") {
                                    PanelSectionHeading("Picture adjustments")
                                }
                                PictureDials.forEach { (label, read, write) ->
                                    item(key = "dial:$label") {
                                        PictureDialRow(
                                            label = label,
                                            value = read(options.picture),
                                            onStep = { delta ->
                                                setPicture { pic ->
                                                    write(pic, (read(pic) + delta).coerceIn(-50, 50))
                                                }
                                            },
                                            onReset = {
                                                setPicture { pic -> write(pic, 0) }
                                            },
                                        )
                                    }
                                }
                                if (PictureDials.any { it.second(options.picture) != 0 }) {
                                    item(key = "picture-reset") {
                                        DeviceMenuRow(
                                            label = "Reset",
                                            onClick = {
                                                setPicture { pic ->
                                                    PictureDials.fold(pic) { acc, dial -> dial.third(acc, 0) }
                                                }
                                                runCatching { firstFocus.requestFocus() }
                                            },
                                        )
                                    }
                                }

                                item(key = "shaders-heading") {
                                    PanelSectionHeading("Shaders")
                                }
                                item(key = "shaders-modes") {
                                    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
                                        ShaderModes.chunked(4).forEach { row ->
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(u(6f)),
                                            ) {
                                                row.forEach { (mode, modeLabel) ->
                                                    DeviceChoiceCell(
                                                        label = modeLabel,
                                                        selected = options.picture.anime4k == mode,
                                                        modifier = Modifier.weight(1f),
                                                        onClick = { setPicture { it.copy(anime4k = mode) } },
                                                    )
                                                }
                                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                }
                                if (options.picture.anime4k.isNotEmpty()) {
                                    item(key = "shaders-hq") {
                                        DeviceSwitchRow(
                                            label = "High quality",
                                            detail = null,
                                            checked = options.picture.anime4kHq,
                                            onToggle = { setPicture { it.copy(anime4kHq = !it.anime4kHq) } },
                                        )
                                    }
                                }

                                item(key = "hdr-heading") {
                                    PanelSectionHeading("HDR10")
                                }
                                item(key = "hdr-output") {
                                    DeviceSwitchRow(
                                        label = "HDR10",
                                        detail = null,
                                        checked = options.picture.hdr,
                                        onToggle = { setPicture { it.copy(hdr = !it.hdr) } },
                                    )
                                }
                                item(key = "hdr-boost") {
                                    DeviceSwitchRow(
                                        label = "Boost SDR to HDR",
                                        detail = null,
                                        checked = options.picture.hdr && options.picture.boost,
                                        onToggle = {
                                            setPicture {
                                                val on = !(it.hdr && it.boost)
                                                it.copy(boost = on, hdr = it.hdr || on)
                                            }
                                        },
                                    )
                                }
                                item(key = "hdr-rtx") {
                                    DeviceSwitchRow(
                                        label = "RTX Video HDR",
                                        detail = null,
                                        checked = options.picture.hdr && options.picture.rtxHdr,
                                        onToggle = {
                                            setPicture {
                                                val on = !(it.hdr && it.rtxHdr)
                                                it.copy(rtxHdr = on, hdr = it.hdr || on)
                                            }
                                        },
                                    )
                                }
                                item(key = "hdr-vsr") {
                                    DeviceSwitchRow(
                                        label = "RTX Video Super Resolution",
                                        detail = null,
                                        checked = options.picture.rtxVsr,
                                        onToggle = { setPicture { it.copy(rtxVsr = !it.rtxVsr) } },
                                    )
                                }
                                item(key = "hdr-note") {
                                    Text(
                                        "RTX needs a Windows computer with an Nvidia RTX card.",
                                        color = HarborColors.InkSubtle,
                                        fontSize = s(8.5f),
                                        lineHeight = s(12f),
                                        modifier = Modifier.padding(horizontal = u(4f)),
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val hints = listOf("OK" to "Select", "Back" to "Close")
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(u(12f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        hints.forEach { (key, label) ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(u(5f)),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NameText(
                                    if (key == "OK") key else I18n.tr(key),
                                    color = HarborColors.Ink,
                                    fontSize = s(9f),
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clip(RoundedCornerShape(u(3f)))
                                        .background(HarborColors.Raised)
                                        .padding(horizontal = u(5f), vertical = u(1.5f)),
                                )
                                Text(label, color = HarborColors.InkMuted, fontSize = s(9f), fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        // Only runs on open or when switching between empty-setup and configured controls.
        LaunchedEffect(emptyPeers) {
            repeat(15) {
                delay(30)
                if (runCatching { firstFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
}

@Composable
private fun PanelSectionHeading(title: String) {
    Text(
        title,
        color = HarborColors.Ink,
        fontSize = s(12f),
        fontWeight = FontWeight.SemiBold,
        fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
        modifier = Modifier.padding(top = u(8f)),
    )
}

/** A TV picture dial row: Left/Right adjust by 1 (faster when held) in -50..50, OK resets to 0. */
@Composable
private fun PictureDialRow(
    label: String,
    value: Int,
    onStep: (Int) -> Unit,
    onReset: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val fillTint = if (focused) HarborColors.Canvas else HarborColors.Accent
    val trackTint = ink.copy(alpha = 0.22f)
    val shape = RoundedCornerShape(u(7f))

    Row(
        Modifier.fillMaxWidth().heightIn(min = u(38f))
            .semantics { stateDescription = "$value" }
            .clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Elevated)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onStep(-dialStep(native.repeatCount))
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onStep(dialStep(native.repeatCount))
                        true
                    }
                    else -> false
                }
            }
            .clickable(interactionSource = source, indication = null, onClick = onReset)
            .padding(horizontal = u(12f), vertical = u(7f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        Text(
            label,
            color = ink,
            fontSize = s(10.5f),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // Left decreases and Right increases in every language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(6f)),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    null,
                    tint = ink.copy(alpha = if (value > -50) 0.78f else 0.25f),
                    modifier = Modifier.size(u(13f)),
                )
                Canvas(Modifier.width(u(72f)).height(u(12f))) {
                    val trackH = size.height * 0.28f
                    val trackY = (size.height - trackH) / 2f
                    val midX = size.width / 2f
                    val fraction = (value.coerceIn(-50, 50) / 50f)
                    val knobX = midX + fraction * midX
                    drawRoundRect(
                        color = trackTint,
                        topLeft = Offset(0f, trackY),
                        size = Size(size.width, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                    if (value != 0) {
                        val left = minOf(midX, knobX)
                        val right = maxOf(midX, knobX)
                        drawRoundRect(
                            color = fillTint,
                            topLeft = Offset(left, trackY),
                            size = Size(right - left, trackH),
                            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                        )
                    }
                    drawCircle(
                        color = fillTint,
                        radius = size.height * 0.36f,
                        center = Offset(knobX.coerceIn(size.height * 0.36f, size.width - size.height * 0.36f), size.height / 2f),
                    )
                }
                NameText(
                    "$value",
                    color = ink,
                    fontSize = s(9.5f),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(u(26f)),
                )
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    null,
                    tint = ink.copy(alpha = if (value < 50) 0.78f else 0.25f),
                    modifier = Modifier.size(u(13f)),
                )
            }
        }
    }
}

private fun dialStep(repeatCount: Int): Int = when {
    repeatCount <= 4 -> 1
    repeatCount <= 12 -> 2
    else -> 5
}

/** Add panel under External Streaming Servers: Harbor / Stremio choice, then the selected form. */
@Composable
internal fun ExternalAddPanel(
    showChoice: Boolean,
    mode: String,
    focusChoiceOnOpen: Boolean,
    focusStremioField: Boolean,
    stremioAddress: String,
    stremioShowError: Boolean,
    onSelectMode: (String) -> Unit,
    onEditStremioAddress: () -> Unit,
    onSaveStremio: () -> Unit,
    harborContent: @Composable () -> Unit,
) {
    val harborChoiceFocus = remember { FocusRequester() }
    val stremioFieldFocus = remember { FocusRequester() }
    val shape = RoundedCornerShape(u(10f))

    LaunchedEffect(showChoice, focusChoiceOnOpen) {
        if (showChoice && focusChoiceOnOpen) {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { harborChoiceFocus.requestFocus() }
        }
    }

    LaunchedEffect(focusStremioField, mode) {
        if (focusStremioField && mode == "stremio") {
            withFrameNanos { }
            withFrameNanos { }
            runCatching { stremioFieldFocus.requestFocus() }
        }
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(u(8f)),
    ) {
        if (showChoice) {
            Row(
                Modifier.widthIn(max = u(260f)).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(u(6f)),
            ) {
                DeviceChoiceCell(
                    label = "Harbor",
                    selected = mode == "harbor",
                    modifier = Modifier.weight(1f),
                    focus = harborChoiceFocus,
                    onClick = { onSelectMode("harbor") },
                )
                DeviceChoiceCell(
                    label = "Stremio",
                    selected = mode == "stremio",
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode("stremio") },
                )
            }
        }

        if (mode == "stremio" && showChoice) {
            val valid = StreamServer.valid(stremioAddress)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, shape)
                    .padding(u(14f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u(8f)),
                ) {
                    DeviceFieldButton(
                        label = "Server address",
                        value = stremioAddress,
                        placeholder = "http://192.168.1.50:11470",
                        monospace = false,
                        focus = stremioFieldFocus,
                        modifier = Modifier.weight(1f),
                        onClick = onEditStremioAddress,
                    )
                    DeviceButton(
                        label = "Add",
                        pressed = valid,
                        enabled = valid,
                        onClick = onSaveStremio,
                    )
                }
                if ((stremioAddress.isNotBlank() || stremioShowError) && !valid) {
                    Text(
                        "Enter a valid server address.",
                        color = HarborColors.Accent,
                        fontSize = s(9.5f),
                        lineHeight = s(13f),
                    )
                }
            }
        } else {
            harborContent()
        }
    }
}

/** Full-screen address typing overlay using TvKeyboard with address keys (letters, digits, :, /, ., -). */
@Composable
internal fun AddressTypingOverlay(
    label: String,
    value: String,
    placeholder: String,
    doneLabel: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val edit = rememberTyped(value, onValueChange)
    val append: (String) -> Unit = { key ->
        val clean = latinDigits(key)
        if (clean.isNotEmpty()) edit { (it + clean).take(200) }
    }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (native.keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    edit { it.dropLast(1) }
                    true
                }
                else -> {
                    val ch = native.unicodeChar
                    if (ch != 0 && !Character.isISOControl(ch)) {
                        append(ch.toChar().toString())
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
            Text(label, color = HarborColors.InkMuted, fontSize = s(11f), fontWeight = FontWeight.SemiBold)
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
                    fontSize = s(11.5f),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TvKeyboard(
            Modifier.align(Alignment.BottomCenter).padding(bottom = u(28f)),
            onKey = append,
            onBackspace = { edit { it.dropLast(1) } },
            onClear = { edit { "" } },
            onDone = onDone,
            done = doneLabel,
            address = true,
        )
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Type", "Back" to "Cancel"))
    }
}

/** Card for the saved Stremio streaming server in the External Streaming Servers grid. */
@Composable
internal fun StremioServerCardTile(
    url: String,
    options: DeviceOptions,
    reach: Boolean?,
    focus: FocusRequester,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val radius = u(8f)
    val shape = RoundedCornerShape(radius)
    val stateLabel = when (reach) {
        null -> "Checking"
        true -> "Connected"
        false -> "Unreachable"
    }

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
                Icons.Outlined.Dns,
                null,
                tint = if (reach == true && !options.serverPinned) HarborColors.Accent else HarborColors.InkMuted,
                modifier = Modifier.size(u(26f)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(2f))) {
                NameText(
                    StreamServer.host(url),
                    color = HarborColors.Ink,
                    fontSize = s(12f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                NameText(
                    "Stremio",
                    color = HarborColors.InkMuted,
                    fontSize = s(9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stateLabel,
                    color = if (reach == false) HarborColors.Accent else HarborColors.InkSubtle,
                    fontSize = s(8.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (options.useServer && !options.serverPinned) {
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

/** Dialog for the saved Stremio streaming server: P2P, exclusive mode, connection test and forget. */
@Composable
internal fun StremioServerDialog(
    url: String,
    options: DeviceOptions,
    reach: Boolean?,
    onReach: (Boolean) -> Unit,
    onToggleUseServer: () -> Unit,
    onToggleServerOnly: () -> Unit,
    onForget: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    val forgetFocus = remember { FocusRequester() }
    val cancelConfirmFocus = remember { FocusRequester() }
    var confirming by remember { mutableStateOf(false) }
    var focusForgetAfterCancel by remember { mutableStateOf(false) }
    var testing by remember(url) { mutableStateOf(false) }
    var result by remember(url) { mutableStateOf<StreamServer.Result?>(null) }

    val stateLabel = when (reach) {
        null -> "Checking"
        true -> "Connected"
        false -> "Unreachable"
    }

    Dialog(
        onDismissRequest = {
            if (confirming) {
                focusForgetAfterCancel = true
                confirming = false
            } else {
                onClose()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler {
            if (confirming) {
                focusForgetAfterCancel = true
                confirming = false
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
                Modifier.width(u(360f)).heightIn(max = u(450f))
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
                        Icons.Outlined.Dns,
                        null,
                        tint = if (reach == true && !options.serverPinned) HarborColors.Accent else HarborColors.InkMuted,
                        modifier = Modifier.size(u(24f)),
                    )
                    Column(Modifier.weight(1f)) {
                        NameText(
                            StreamServer.host(url),
                            color = HarborColors.Ink,
                            fontSize = s(15f),
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(u(6f)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NameText("Stremio", color = HarborColors.InkMuted, fontSize = s(9f))
                            Text("·", color = HarborColors.InkSubtle, fontSize = s(9f))
                            Text(
                                stateLabel,
                                color = if (reach == false) HarborColors.Accent else HarborColors.InkMuted,
                                fontSize = s(9f),
                            )
                        }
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
                                focusForgetAfterCancel = true
                                confirming = false
                            },
                        )
                        DeviceMenuRow(
                            label = "Forget",
                            icon = Icons.Rounded.Delete,
                            accent = true,
                            onClick = onForget,
                        )
                    } else {
                        DeviceSwitchRow(
                            label = "Use for P2P",
                            detail = if (options.serverPinned) "Prefer selected servers" else null,
                            checked = options.useServer && !options.serverPinned,
                            enabled = !options.serverPinned,
                            focus = if (!options.serverPinned) firstFocus else null,
                            onToggle = onToggleUseServer,
                        )
                        DeviceSwitchRow(
                            label = "Use exclusively (never fall back to local)",
                            detail = "If the remote server is unavailable, stop playback instead of streaming over P2P from this device.",
                            checked = options.serverOnly,
                            focus = if (options.serverPinned) firstFocus else null,
                            onToggle = onToggleServerOnly,
                        )
                        // Keep the row focusable while testing so the ring does not jump away mid-check.
                        Box(Modifier.alpha(if (testing) 0.55f else 1f)) {
                            DeviceMenuRow(
                                label = if (testing) "Testing" else "Run test",
                                icon = Icons.Rounded.Refresh,
                                onClick = {
                                    if (!testing) {
                                        testing = true
                                        scope.launch {
                                            val res = StreamServer.test(url)
                                            result = res
                                            onReach(res.ok)
                                            testing = false
                                        }
                                    }
                                },
                            )
                        }
                        result?.let { res ->
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = u(6f), vertical = u(4f)),
                                verticalArrangement = Arrangement.spacedBy(u(2f)),
                            ) {
                                Text(
                                    if (res.ok) "Server reachable" else "Test failed",
                                    color = if (res.ok) HarborColors.Ink else HarborColors.Accent,
                                    fontSize = s(9.5f),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                NameText(
                                    res.message,
                                    color = HarborColors.InkMuted,
                                    fontSize = s(8.5f),
                                    lineHeight = s(12f),
                                )
                            }
                        }
                        DeviceMenuRow(
                            label = "Forget",
                            icon = Icons.Rounded.Delete,
                            focus = forgetFocus,
                            onClick = { confirming = true },
                        )
                    }
                }
            }
        }

        LaunchedEffect(confirming) {
            val target = when {
                confirming -> cancelConfirmFocus
                focusForgetAfterCancel -> {
                    focusForgetAfterCancel = false
                    forgetFocus
                }
                else -> firstFocus
            }
            repeat(15) {
                delay(30)
                if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
}
