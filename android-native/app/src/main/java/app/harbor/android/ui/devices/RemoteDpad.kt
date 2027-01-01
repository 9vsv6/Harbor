package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.StreamingServices
import app.harbor.android.data.devices.RemoteNow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.ServiceMark
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

private enum class DpadDir(val key: String, val label: String) {
    Up("up", "Up"),
    Right("right", "Right"),
    Down("down", "Down"),
    Left("left", "Left"),
}

private val QuickProviderKeys = listOf("netflix", "prime", "disney", "max", "hulu", "crunchyroll")

/** views/mobile/dpad-remote.tsx: target row, segmented round pad, utility row, and three-page pager. */
@Composable
internal fun RemoteDpad(
    now: RemoteNow,
    connected: Boolean,
    onOpenPlayOn: () -> Unit,
    onOpenSpeedSleep: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onVoice: () -> Unit,
    onOpenServices: () -> Unit,
    onMore: () -> Unit,
    onConfirmLeave: (LeaveAction) -> Unit,
) {
    val quickServices = remember {
        val byKey = StreamingServices.all.associateBy { it.key }
        QuickProviderKeys.mapNotNull { byKey[it] }
    }

    BoxWithConstraints(Modifier.fillMaxSize().alpha(if (connected) 1f else 0.42f)) {
        val sideBySide = maxWidth >= 520.dp && maxHeight < 520.dp
        if (sideBySide) {
            val padSize = minOf(240.dp, (maxHeight - 60.dp).coerceAtLeast(180.dp))
            Row(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            ) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TargetRow(now, connected, onOpenPlayOn)
                    SegmentedPad(padSize, connected)
                }
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    UtilityRow(connected, onOpenSpeedSleep, onOpenKeyboard, onVoice, onOpenServices, onMore)
                    Box(Modifier.widthIn(max = 352.dp).fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.6f)))
                    ControlPager(now, connected, quickServices, onConfirmLeave)
                }
            }
        } else {
            val padSize = minOf(300.dp, (maxWidth - 40.dp).coerceAtLeast(210.dp))
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                TargetRow(now, connected, onOpenPlayOn)
                SegmentedPad(padSize, connected)
                UtilityRow(connected, onOpenSpeedSleep, onOpenKeyboard, onVoice, onOpenServices, onMore)
                Box(Modifier.widthIn(max = 352.dp).fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.6f)))
                ControlPager(now, connected, quickServices, onConfirmLeave)
            }
        }
    }
}

@Composable
private fun TargetRow(now: RemoteNow, connected: Boolean, onClick: () -> Unit) {
    val label = now.target.ifBlank { I18n.tr("Your computer") }
    Row(
        Modifier.heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(enabled = connected, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            if (now.castId != null) Icons.Rounded.Cast else Icons.Outlined.DesktopWindows,
            null,
            tint = if (connected) HarborColors.Ink else HarborColors.InkSubtle,
            modifier = Modifier.size(16.dp),
        )
        NameText(
            label,
            color = HarborColors.Ink,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SegmentedPad(size: Dp, enabled: Boolean) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf<DpadDir?>(null) }
    var holding by remember { mutableStateOf(false) }
    var releaseJob by remember { mutableStateOf<Job?>(null) }

    val upGlow by animateFloatAsState(if (pressed == DpadDir.Up) (if (holding) 1f else 0.65f) else 0f, tween(180), label = "upGlow")
    val rightGlow by animateFloatAsState(if (pressed == DpadDir.Right) (if (holding) 1f else 0.65f) else 0f, tween(180), label = "rightGlow")
    val downGlow by animateFloatAsState(if (pressed == DpadDir.Down) (if (holding) 1f else 0.65f) else 0f, tween(180), label = "downGlow")
    val leftGlow by animateFloatAsState(if (pressed == DpadDir.Left) (if (holding) 1f else 0.65f) else 0f, tween(180), label = "leftGlow")

    val accent = HarborColors.Accent
    val elevated = HarborColors.Elevated
    val canvas = HarborColors.Canvas
    val edgeSoft = HarborColors.EdgeSoft

    // Directional wedges never mirror in right-to-left languages.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier.size(size),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier.fillMaxSize()
                    .clip(CircleShape)
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            val cx = this.size.width / 2f
                            val cy = this.size.height / 2f
                            val radius = minOf(cx, cy)
                            val dx = down.position.x - cx
                            val dy = down.position.y - cy
                            val dist = hypot(dx, dy)
                            if (dist > radius || dist < radius * 0.42f) return@awaitEachGesture

                            val dir = if (abs(dx) >= abs(dy)) {
                                if (dx >= 0f) DpadDir.Right else DpadDir.Left
                            } else {
                                if (dy >= 0f) DpadDir.Down else DpadDir.Up
                            }
                            down.consume()

                            releaseJob?.cancel()
                            pressed = dir
                            holding = false
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            sendNav(dir.key)

                            val repeatJob = scope.launch {
                                delay(380L)
                                var waitMs = 340L
                                while (true) {
                                    holding = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    sendNav(dir.key)
                                    delay(waitMs)
                                    waitMs = (waitMs - 42L).coerceAtLeast(85L)
                                }
                            }
                            // Also when the connection drops mid-press: a held arrow must never keep going.
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                repeatJob.cancel()
                            }
                            releaseJob = scope.launch {
                                delay(120L)
                                pressed = null
                                holding = false
                            }
                        }
                    },
            ) {
                val r = minOf(this.size.width, this.size.height) / 2f
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val circleRect = Rect(center.x - r, center.y - r, center.x + r, center.y + r)

                drawCircle(color = elevated, radius = r, center = center)

                fun drawWedgeGlow(startAngle: Float, glow: Float, brush: Brush) {
                    if (glow <= 0.005f) return
                    val path = Path().apply {
                        moveTo(center.x, center.y)
                        arcTo(circleRect, startAngle, 90f, false)
                        close()
                    }
                    drawPath(path = path, brush = brush, alpha = glow)
                }

                drawWedgeGlow(
                    -135f,
                    upGlow,
                    Brush.verticalGradient(
                        0f to accent.copy(alpha = 0.65f),
                        0.55f to accent.copy(alpha = 0.14f),
                        startY = 0f,
                        endY = center.y,
                    ),
                )
                drawWedgeGlow(
                    -45f,
                    rightGlow,
                    Brush.horizontalGradient(
                        0.45f to accent.copy(alpha = 0.14f),
                        1f to accent.copy(alpha = 0.65f),
                        startX = center.x,
                        endX = this.size.width,
                    ),
                )
                drawWedgeGlow(
                    45f,
                    downGlow,
                    Brush.verticalGradient(
                        0.45f to accent.copy(alpha = 0.14f),
                        1f to accent.copy(alpha = 0.65f),
                        startY = center.y,
                        endY = this.size.height,
                    ),
                )
                drawWedgeGlow(
                    135f,
                    leftGlow,
                    Brush.horizontalGradient(
                        0f to accent.copy(alpha = 0.65f),
                        0.55f to accent.copy(alpha = 0.14f),
                        startX = 0f,
                        endX = center.x,
                    ),
                )

                // Diagonal segment grooves separating the four wedges.
                val groove = 4.dp.toPx()
                val diag = (r * cos(PI / 4.0)).toFloat()
                drawLine(canvas, Offset(center.x - diag, center.y - diag), Offset(center.x + diag, center.y + diag), strokeWidth = groove)
                drawLine(canvas, Offset(center.x + diag, center.y - diag), Offset(center.x - diag, center.y + diag), strokeWidth = groove)

                // Recessed moat around the raised OK button (PC radial 33% cutout).
                drawCircle(color = canvas, radius = r * 0.49f, center = center)

                // Soft outer rim.
                val rim = 1.5.dp.toPx()
                drawCircle(color = edgeSoft, radius = r - rim / 2f, center = center, style = Stroke(width = rim))
            }

            PadChevron(
                dir = DpadDir.Up,
                icon = Icons.Rounded.KeyboardArrowUp,
                active = pressed == DpadDir.Up,
                holding = holding && pressed == DpadDir.Up,
                enabled = enabled,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = size * 0.08f),
            )
            PadChevron(
                dir = DpadDir.Down,
                icon = Icons.Rounded.KeyboardArrowDown,
                active = pressed == DpadDir.Down,
                holding = holding && pressed == DpadDir.Down,
                enabled = enabled,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.08f),
            )
            PadChevron(
                dir = DpadDir.Left,
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                active = pressed == DpadDir.Left,
                holding = holding && pressed == DpadDir.Left,
                enabled = enabled,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = size * 0.08f),
            )
            PadChevron(
                dir = DpadDir.Right,
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                active = pressed == DpadDir.Right,
                holding = holding && pressed == DpadDir.Right,
                enabled = enabled,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = size * 0.08f),
            )

            // Raised center OK button (42% diameter).
            val okSource = remember { MutableInteractionSource() }
            val okDown by okSource.collectIsPressedAsState()
            val okScale by animateFloatAsState(if (okDown) 0.92f else 1f, tween(140), label = "okScale")
            val selectDesc = I18n.tr("Select")
            Box(
                Modifier.size(size * 0.42f)
                    .graphicsLayer {
                        scaleX = okScale
                        scaleY = okScale
                    }
                    .shadow(if (app.harbor.android.ui.theme.HarborGlass.on) 0.dp else 14.dp, CircleShape)
                    .glass(CircleShape, HarborColors.Raised)
                    .border(
                        1.dp,
                        Brush.verticalGradient(listOf(HarborColors.Tint.copy(alpha = 0.14f), Color.Transparent)),
                        CircleShape,
                    )
                    .semantics {
                        contentDescription = selectDesc
                        role = Role.Button
                    }
                    .clickable(interactionSource = okSource, indication = null, enabled = enabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendNav("select")
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("OK", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
            }
        }
    }
}

@Composable
private fun PadChevron(
    dir: DpadDir,
    icon: ImageVector,
    active: Boolean,
    holding: Boolean,
    enabled: Boolean,
    modifier: Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(if (active) (if (holding) 1.22f else 1.16f) else 1f, tween(180), label = "chevScale")
    val nudge by animateDpAsState(if (active) 5.dp else 0.dp, tween(180), label = "chevNudge")
    val tint by animateColorAsState(if (active) HarborColors.Accent else HarborColors.InkMuted, tween(160), label = "chevTint")
    val offsetX = when (dir) {
        DpadDir.Left -> -nudge
        DpadDir.Right -> nudge
        else -> 0.dp
    }
    val offsetY = when (dir) {
        DpadDir.Up -> -nudge
        DpadDir.Down -> nudge
        else -> 0.dp
    }
    val desc = I18n.tr(dir.label)
    Box(
        modifier.size(48.dp)
            .semantics {
                contentDescription = desc
                role = Role.Button
                onClick {
                    if (enabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sendNav(dir.key)
                    }
                    enabled
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            null,
            tint = tint,
            modifier = Modifier.size(34.dp)
                .offset(x = offsetX, y = offsetY)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}

@Composable
private fun UtilityRow(
    enabled: Boolean,
    onOpenSpeedSleep: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onVoice: () -> Unit,
    onOpenServices: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        Modifier.widthIn(max = 352.dp).fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        UtilButton(Icons.Rounded.Timer, "Speed & sleep", enabled, onOpenSpeedSleep)
        UtilButton(Icons.Rounded.Keyboard, "Keyboard", enabled, onOpenKeyboard)
        VoiceUtilButton(enabled, onVoice)
        UtilButton(Icons.Rounded.GridView, "Apps", enabled, onOpenServices)
        UtilButton(Icons.Rounded.MoreHoriz, "More", enabled, onMore)
    }
}

@Composable
private fun UtilButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, I18n.tr(label), tint = HarborColors.InkMuted, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun VoiceUtilButton(enabled: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val desc = I18n.tr("Voice")
    val ink = HarborColors.OnAccent
    Box(
        Modifier.size(56.dp)
            .shadow(if (app.harbor.android.ui.theme.HarborGlass.on) 0.dp else 10.dp, CircleShape)
            .clip(CircleShape)
            .background(HarborColors.Accent)
            .semantics {
                contentDescription = desc
                role = Role.Button
            }
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = 2.2.dp.toPx()
            val capW = w * 0.34f
            val capH = h * 0.46f
            drawRoundRect(
                color = ink,
                topLeft = Offset((w - capW) / 2f, h * 0.10f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(capW / 2f, capW / 2f),
                style = Stroke(width = stroke),
            )
            val arcW = w * 0.62f
            val arcH = h * 0.44f
            drawArc(
                color = ink,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset((w - arcW) / 2f, h * 0.28f),
                size = Size(arcW, arcH),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val stemTop = h * 0.72f
            val stemBottom = h * 0.88f
            drawLine(ink, Offset(w / 2f, stemTop), Offset(w / 2f, stemBottom), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(ink, Offset(w * 0.32f, stemBottom), Offset(w * 0.68f, stemBottom), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControlPager(
    now: RemoteNow,
    enabled: Boolean,
    quickServices: List<StreamingServices.Service>,
    onConfirmLeave: (LeaveAction) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val playing = now.playing && !now.idle
    val watching = !now.idle

    Column(
        Modifier.widthIn(max = 360.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            when (page) {
                0 -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        CircleControl(Icons.AutoMirrored.Rounded.ArrowBack, "Back", enabled) {
                            if (watching) onConfirmLeave(LeaveAction.Back) else sendNav("back")
                        }
                        CircleControl(Icons.Rounded.Home, "Home", enabled) {
                            if (watching) onConfirmLeave(LeaveAction.Home)
                            else RemoteSession.send("goView") { put("view", "home") }
                        }
                        CircleControl(Icons.Rounded.Menu, "Menu", enabled) {
                            RemoteSession.send("openSearch")
                        }
                    }
                    // Seek and playback controls stay left-to-right in every language.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircleControl(Icons.Rounded.FastRewind, "Rewind", enabled) {
                                seekBy(now, -10.0)
                            }
                            CircleControl(
                                icon = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                label = if (playing) "Pause" else "Play",
                                enabled = enabled,
                                big = true,
                            ) {
                                RemoteSession.send("togglePlayback")
                            }
                            CircleControl(Icons.Rounded.FastForward, "Forward", enabled) {
                                seekBy(now, 10.0)
                            }
                        }
                    }
                }

                1 -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            VolumeDownControl(enabled) { stepVolume(now, -0.1) }
                            CircleControl(
                                icon = if (now.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                label = "Mute",
                                enabled = enabled,
                            ) {
                                RemoteSession.send("setMuted") { put("muted", !now.muted) }
                            }
                            CircleControl(Icons.AutoMirrored.Rounded.VolumeUp, "Volume up", enabled) {
                                stepVolume(now, 0.1)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            CircleControl(
                                icon = Icons.Rounded.Subtitles,
                                label = "Subtitles",
                                enabled = enabled,
                                tint = if (now.subtitlesOn) HarborColors.Accent else HarborColors.Ink,
                            ) {
                                RemoteSession.send("toggleSubtitles")
                            }
                        }
                    }
                }

                else -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    quickServices.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { service ->
                                QuickProviderCard(service, enabled, Modifier.weight(1f)) {
                                    RemoteSession.send("openService") { put("service", service.key) }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { index ->
                val active = pagerState.currentPage == index
                val dotWidth by animateDpAsState(if (active) 16.dp else 6.dp, tween(180), label = "dotW")
                Box(
                    Modifier.width(dotWidth)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(if (active) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.25f)),
                )
            }
        }
    }
}

@Composable
private fun CircleControl(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    big: Boolean = false,
    tint: Color = if (big) HarborColors.OnAccent else HarborColors.Ink,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val dim = if (big) 64.dp else 54.dp
    val iconDim = if (big) 32.dp else 26.dp
    val mod = if (big) {
        Modifier.size(dim).shadow(10.dp, CircleShape).clip(CircleShape).background(HarborColors.Accent)
    } else {
        Modifier.size(dim)
            .glass(CircleShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.edgeSoft(0.5f))
    }
    Box(
        mod.clickable(enabled = enabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, I18n.tr(label), tint = tint, modifier = Modifier.size(iconDim))
    }
}

@Composable
private fun VolumeDownControl(enabled: Boolean, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val desc = I18n.tr("Volume down")
    val ink = HarborColors.Ink
    Box(
        Modifier.size(54.dp)
            .glass(CircleShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.edgeSoft(0.5f))
            .semantics {
                contentDescription = desc
                role = Role.Button
            }
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = 2.dp.toPx()
            val speaker = Path().apply {
                moveTo(w * 0.14f, h * 0.38f)
                lineTo(w * 0.34f, h * 0.38f)
                lineTo(w * 0.56f, h * 0.20f)
                lineTo(w * 0.56f, h * 0.80f)
                lineTo(w * 0.34f, h * 0.62f)
                lineTo(w * 0.14f, h * 0.62f)
                close()
            }
            drawPath(speaker, color = ink, style = Stroke(width = stroke, join = StrokeJoin.Round, cap = StrokeCap.Round))
            // Single quiet sound wave for volume down.
            val waveR = w * 0.18f
            val waveCx = w * 0.66f
            val waveCy = h * 0.50f
            drawArc(
                color = ink,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(waveCx - waveR, waveCy - waveR),
                size = Size(waveR * 2f, waveR * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // Subtle minus bar on the right to distinguish from mute and volume up.
            drawLine(ink, Offset(w * 0.78f, h * 0.24f), Offset(w * 0.94f, h * 0.24f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun QuickProviderCard(
    service: StreamingServices.Service,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.aspectRatio(16f / 10f)
            .heightIn(min = 44.dp)
            .glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.edgeSoft(0.5f))
            .semantics {
                contentDescription = service.name
                role = Role.Button
            }
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        ServiceMark(service, 20.dp, Modifier.padding(horizontal = 8.dp))
    }
}
