package app.harbor.android.ui.devices

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.RemoteNow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.math.roundToInt

private val Speeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
private val Sleeps = listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "1h")
private val GenericLocalLabels = setOf("", "this pc", "your computer", "local")
private val SheetTopShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/** Scrim plus rounded panel sliding in from the bottom inside the remote. */
@Composable
private fun RemoteBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 100.dp.toPx() }
    var dragOffset by remember(visible) { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(dragOffset, tween(180), label = "sheetDrag")

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220)),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.60f))
                    .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(260)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
            Column(
                Modifier.widthIn(max = 576.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .graphicsLayer { translationY = animatedOffset.coerceAtLeast(0f) }
                    .clip(SheetTopShape)
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), SheetTopShape)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding(),
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .height(28.dp)
                        .pointerInput(onDismiss) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffset > dismissThresholdPx) onDismiss()
                                    dragOffset = 0f
                                },
                                onDragCancel = { dragOffset = 0f },
                                onVerticalDrag = { change, amount ->
                                    change.consume()
                                    val next = dragOffset + amount
                                    dragOffset = if (next > 0f) next else next * 0.16f
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.width(40.dp).height(4.dp)
                            .clip(CircleShape)
                            .background(HarborColors.Ink.copy(alpha = 0.2f)),
                    )
                }

                Column(
                    Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                    content = content,
                )
            }
        }
    }
}

/** views/mobile/remote-extras.tsx SpeedSleepSheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeedSleepSheet(
    visible: Boolean,
    currentSpeed: Double,
    selectedSleep: Int,
    onSelectSleep: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var speed by remember(visible) {
        mutableStateOf(Speeds.minByOrNull { abs(it - currentSpeed) } ?: 1.0)
    }

    RemoteBottomSheet(visible = visible, onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Speed, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    Text("Playback speed", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Speeds.forEach { s ->
                        val label = if (s == 1.0) "1×" else "${s.toString().removeSuffix(".0")}×"
                        SheetChip(active = abs(speed - s) < 0.01, rawLabel = true, label = label) {
                            speed = s
                            RemoteSession.send("setSpeed") { put("speed", s) }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    Text("Sleep timer", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Sleeps.forEach { (minutes, label) ->
                        SheetChip(active = selectedSleep == minutes, rawLabel = false, label = label) {
                            onSelectSleep(minutes)
                            RemoteSession.send("setSleep") { put("minutes", minutes) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetChip(active: Boolean, rawLabel: Boolean, label: String, onClick: () -> Unit) {
    val ink = if (active) HarborColors.Canvas else HarborColors.InkMuted
    Row(
        Modifier.heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(if (active) HarborColors.Accent else HarborColors.Raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (active) Icon(Icons.Rounded.Check, null, tint = ink, modifier = Modifier.size(15.dp))
        if (rawLabel) NameText(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        else Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** views/mobile/renderer-sheet.tsx RendererSheet ("Play on"). */
@Composable
internal fun PlayOnSheet(
    visible: Boolean,
    now: RemoteNow,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(visible) {
        if (visible) RemoteSession.discoverCasts()
    }

    val localActive = now.castId == null
    val trimmed = if (localActive) now.target.trim() else ""
    val localName = if (trimmed.lowercase() !in GenericLocalLabels) trimmed else I18n.tr("This Harbor")
    val badge = now.version?.takeIf { it.isNotBlank() }?.let { "Harbor $it" }

    RemoteBottomSheet(visible = visible, onDismiss = onDismiss) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Play on", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (now.searchingCasts) {
                Text("Scanning…", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
        }

        SectionCaption("Harbor", raw = true)
        RendererRow(
            name = localName,
            sub = null,
            badge = badge,
            icon = Icons.Outlined.DesktopWindows,
            active = localActive,
            onSelect = {
                RemoteSession.send("setTarget") { put("target", "local") }
                onDismiss()
            },
        )

        SectionCaption("Cast to", raw = false)
        now.casts.forEach { device ->
            RendererRow(
                name = device.name,
                sub = device.model?.takeIf { it.isNotBlank() } ?: device.kind.takeIf { it.isNotBlank() },
                badge = null,
                icon = Icons.Rounded.Cast,
                active = now.castId == device.id,
                onSelect = {
                    RemoteSession.send("setTarget") {
                        putJsonObject("target") { put("castDeviceId", device.id) }
                    }
                    onDismiss()
                },
            )
        }

        if (now.casts.isEmpty() && !now.searchingCasts) {
            Text(
                "No cast devices found on your network.",
                color = HarborColors.InkMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun SectionCaption(label: String, raw: Boolean) {
    val mod = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp)
    if (raw) {
        NameText(
            label.uppercase(),
            color = HarborColors.InkSubtle,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = mod,
        )
    } else {
        Text(
            label.uppercase(),
            color = HarborColors.InkSubtle,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
            modifier = mod,
        )
    }
}

@Composable
private fun RendererRow(
    name: String,
    sub: String?,
    badge: String?,
    icon: ImageVector,
    active: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (active) HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Raised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (active) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NameText(
                    name,
                    color = if (active) HarborColors.Accent else HarborColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(HarborColors.Raised)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        NameText(badge, color = HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            if (sub != null) {
                NameText(sub, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (active) {
            Icon(Icons.Rounded.Check, I18n.tr("Selected"), tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
        }
    }
}

/** views/mobile/dpad-remote.tsx ConfirmLeave ("Leave what you're watching?"). */
@Composable
internal fun LeaveConfirmSheet(
    visible: Boolean,
    now: RemoteNow,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val remainingMin = if (now.durationSec > 0.0) {
        ((now.durationSec - now.positionSec) / 60.0).roundToInt().coerceAtLeast(0)
    } else 0
    val epPart = if (now.season != null && now.episode != null) {
        I18n.tr("S{season} E{episode}")
            .replace("{season}", now.season.toString())
            .replace("{episode}", now.episode.toString())
    } else null
    val remPart = if (remainingMin > 0) {
        I18n.tr("{count} min left").replace("{count}", remainingMin.toString())
    } else null
    val metaLine = listOfNotNull(epPart, remPart).joinToString(" · ")
    val hasCard = now.poster != null || !now.title.isNullOrBlank() || metaLine.isNotEmpty()

    RemoteBottomSheet(visible = visible, onDismiss = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(
                "Leave what you're watching?",
                color = HarborColors.Ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            if (hasCard) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(HarborColors.Raised.copy(alpha = 0.4f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (now.poster != null) {
                        AsyncImage(
                            now.poster,
                            null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(38.dp).height(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(HarborColors.Raised),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (!now.title.isNullOrBlank()) {
                            NameText(
                                now.title,
                                color = HarborColors.Ink,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (metaLine.isNotEmpty()) {
                            NameText(
                                metaLine,
                                color = HarborColors.InkMuted,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Raised)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Keep watching", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Box(
                    Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Ink)
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Leave", color = HarborColors.Canvas, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** views/mobile/remote-extras.tsx KeyboardOverlay ("Typing on your computer"). */
@Composable
internal fun RemoteKeyboardOverlay(
    visible: Boolean,
    device: String,
    initialText: String,
    placeholder: String,
    onSubmit: () -> Unit,
    onDone: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(160)),
    ) {
        // Seeded once when opened so polled updates never overwrite what is typed here.
        var value by remember { mutableStateOf(initialText) }
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val displayFont = HarborFonts.display(HarborDisplay.settings.fontPair)
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        val inputSize = if (wide) 36.sp else 28.sp
        val inputLineHeight = if (wide) 44.sp else 34.sp

        val submit: () -> Unit = {
            keyboard?.hide()
            RemoteSession.send("submitText") { with(app.harbor.android.data.devices.RemoteControl) { typed(value) } }
            onSubmit()
        }

        val finish: () -> Unit = {
            keyboard?.hide()
            onDone()
        }

        LaunchedEffect(Unit) {
            delay(40L)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }

        Column(
            Modifier.fillMaxSize()
                .background(HarborColors.Canvas)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (device.isBlank()) "Typing on your computer" else "Typing on $device",
                    color = HarborColors.InkMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Elevated)
                        .clickable(onClick = finish)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Done", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Box(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    val hint = placeholder.ifBlank { "Type to search…" }
                    Text(
                        hint,
                        color = HarborColors.InkSubtle,
                        fontSize = inputSize,
                        lineHeight = inputLineHeight,
                        fontFamily = displayFont,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { next ->
                        value = next
                        RemoteSession.send("setText") { with(app.harbor.android.data.devices.RemoteControl) { typed(next) } }
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = displayFont,
                        color = HarborColors.Ink,
                        fontSize = inputSize,
                        lineHeight = inputLineHeight,
                        textDirection = TextDirection.Content,
                    ),
                    cursorBrush = SolidColor(HarborColors.Accent),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Search,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(
                        onSearch = { submit() },
                        onDone = { submit() },
                    ),
                    modifier = Modifier.fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter)
                            ) {
                                submit()
                                true
                            } else false
                        },
                )
            }
        }
    }
}
