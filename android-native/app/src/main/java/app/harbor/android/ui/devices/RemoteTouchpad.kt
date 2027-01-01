package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.RemoteNow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.hypot

private val GlassFill get() = HarborColors.Tint.copy(alpha = 0.08f)
private val GlassBorder get() = HarborColors.Tint.copy(alpha = 0.08f)

/** views/remote-app.tsx RemoteSurface: big swipe surface, now playing poster surface, transport controls and wide Back bar. */
@Composable
internal fun RemoteTouchpad(
    now: RemoteNow,
    connected: Boolean,
    onOpenPlayOn: () -> Unit,
    onOpenKeyboard: () -> Unit,
    onConfirmLeave: (LeaveAction) -> Unit,
) {
    // Enter Now Playing immediately; wait 120 ms before leaving so brief idle flashes don't thrash the UI.
    var browsing by remember { mutableStateOf(now.idle) }
    var held by remember { mutableStateOf(now) }
    if (!now.idle) held = now
    LaunchedEffect(now.idle) {
        if (!now.idle) {
            browsing = false
        } else {
            delay(120L)
            browsing = true
        }
    }
    val view = if (browsing || !now.idle) now else held

    val onDisplayBack: () -> Unit = {
        if (!now.idle) onConfirmLeave(LeaveAction.Back) else sendNav("back")
    }

    BoxWithConstraints(Modifier.fillMaxSize().alpha(if (connected) 1f else 0.42f)) {
        val landscapeSplit = maxWidth >= 500.dp && maxHeight < 520.dp
        val shortPortrait = !landscapeSplit && maxHeight < 500.dp

        if (landscapeSplit) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TopChromeRow(now, browsing, connected, onOpenPlayOn, onOpenKeyboard)
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TouchpadSurface(
                        view = view,
                        browsing = browsing,
                        enabled = connected,
                        modifier = Modifier.weight(1.15f).fillMaxHeight(),
                    )
                    Box(
                        Modifier.weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (browsing) {
                            WideBackBar(connected, onDisplayBack)
                        } else {
                            NowPlayingTransport(now, view, connected, onDisplayBack)
                        }
                    }
                }
            }
        } else if (shortPortrait) {
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TopChromeRow(now, browsing, connected, onOpenPlayOn, onOpenKeyboard)
                TouchpadSurface(
                    view = view,
                    browsing = browsing,
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth().height(230.dp),
                )
                if (browsing) {
                    WideBackBar(connected, onDisplayBack)
                } else {
                    NowPlayingTransport(now, view, connected, onDisplayBack)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TopChromeRow(now, browsing, connected, onOpenPlayOn, onOpenKeyboard)
                TouchpadSurface(
                    view = view,
                    browsing = browsing,
                    enabled = connected,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (browsing) {
                    WideBackBar(connected, onDisplayBack)
                } else {
                    NowPlayingTransport(now, view, connected, onDisplayBack)
                }
            }
        }
    }
}

@Composable
private fun TopChromeRow(
    now: RemoteNow,
    browsing: Boolean,
    enabled: Boolean,
    onOpenPlayOn: () -> Unit,
    onOpenKeyboard: () -> Unit,
) {
    val targetLabel = now.target.ifBlank { I18n.tr("Your computer") }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GlassCircleButton(
            icon = Icons.Rounded.Keyboard,
            label = "Keyboard",
            size = 44.dp,
            iconSize = 20.dp,
            enabled = enabled,
            onClick = onOpenKeyboard,
        )

        Row(
            Modifier.weight(1f)
                .height(44.dp)
                .clip(CircleShape)
                .background(GlassFill)
                .border(1.dp, GlassBorder, CircleShape)
                .clickable(enabled = enabled, onClick = onOpenPlayOn)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(
                Modifier.size(28.dp).glass(CircleShape, HarborColors.Elevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (now.castId != null) Icons.Rounded.Cast else Icons.Outlined.DesktopWindows,
                    null,
                    tint = HarborColors.Ink,
                    modifier = Modifier.size(15.dp),
                )
            }
            NameText(
                targetLabel,
                color = HarborColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
        }

        if (browsing) {
            GlassCircleButton(
                icon = Icons.Rounded.Search,
                label = "Search on display",
                size = 44.dp,
                iconSize = 20.dp,
                enabled = enabled,
            ) {
                RemoteSession.send("openSearch")
            }
        } else {
            val mutedVisual = now.muted || now.volume <= 0.0
            GlassCircleButton(
                icon = if (mutedVisual) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                label = if (now.muted) "Unmute" else "Mute",
                size = 44.dp,
                iconSize = 20.dp,
                enabled = enabled,
            ) {
                RemoteSession.send("setMuted") { put("muted", !now.muted) }
            }
        }
    }
}

@Composable
private fun TouchpadSurface(
    view: RemoteNow,
    browsing: Boolean,
    enabled: Boolean,
    modifier: Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val stepPx = with(density) { 56.dp.toPx() }
    val slopPx = with(density) { 16.dp.toPx() }
    var pressed by remember { mutableStateOf(false) }

    val surfaceShape = RoundedCornerShape(if (browsing) 28.dp else 22.dp)
    val surfaceLabel = I18n.tr(
        if (browsing) "Touchpad. Swipe to move, tap to select."
        else "Now playing touchpad. Swipe to move focus on the display, tap to select.",
    )

    // Swipe directions and episode skip controls stay left-to-right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier
                .then(if (!browsing) Modifier.shadow(if (app.harbor.android.ui.theme.HarborGlass.on) 0.dp else 12.dp, surfaceShape) else Modifier)
                .clip(surfaceShape)
                .background(
                    when {
                        !browsing -> HarborColors.Elevated
                        pressed -> HarborColors.Tint.copy(alpha = 0.09f)
                        else -> HarborColors.Tint.copy(alpha = 0.06f)
                    },
                )
                .then(if (browsing) Modifier.border(1.dp, HarborColors.Tint.copy(alpha = 0.10f), surfaceShape) else Modifier)
                .semantics { contentDescription = surfaceLabel }
                .pointerInput(enabled, stepPx, slopPx) {
                    if (!enabled) return@pointerInput
                    var lastSwipeAt = 0L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val origin = down.position
                        var lastStep = origin
                        var moved = false
                        var cancelled = false
                        pressed = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    cancelled = true
                                    break
                                }
                                if (!change.pressed) {
                                    if (change.isConsumed) cancelled = true
                                    break
                                }
                                val pos = change.position
                                if (hypot(pos.x - origin.x, pos.y - origin.y) > slopPx) {
                                    moved = true
                                }
                                val dx = pos.x - lastStep.x
                                val dy = pos.y - lastStep.y
                                val dist = hypot(dx, dy)
                                if (dist >= stepPx) {
                                    val key = if (abs(dx) >= abs(dy)) {
                                        if (dx > 0f) "right" else "left"
                                    } else {
                                        if (dy > 0f) "down" else "up"
                                    }
                                    val steps = (dist / stepPx).toInt().coerceIn(1, 4)
                                    repeat(steps) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        sendNav(key)
                                    }
                                    lastSwipeAt = System.currentTimeMillis()
                                    lastStep = pos
                                }
                                change.consume()
                            }
                            if (!cancelled && !moved && System.currentTimeMillis() - lastSwipeAt > 200L) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                sendNav("select")
                            }
                        } finally {
                            pressed = false
                        }
                    }
                },
        ) {
            if (!browsing) {
                NowPlayingPosterOverlay(view, enabled)
            }
        }
    }
}

@Composable
private fun NowPlayingPosterOverlay(view: RemoteNow, enabled: Boolean) {
    val haptic = LocalHapticFeedback.current
    val title = view.title.orEmpty().ifBlank { I18n.tr("Unknown title") }
    val episodeLine = if (view.season != null && view.episode != null) {
        val code = I18n.tr("S{season} · E{episode}")
            .replace("{season}", view.season.toString())
            .replace("{episode}", view.episode.toString())
        val epName = view.episodeName?.trim().orEmpty()
        if (epName.isNotEmpty()) "$code  $epName" else code
    } else null
    val source = remember(view.resolution, view.source, view.title) { formatSourceLine(view) }
    val showEpisodes = (view.season != null && view.episode != null) || view.hasPrevious || view.hasNext

    Box(Modifier.fillMaxSize()) {
        if (view.poster != null) {
            AsyncImage(
                view.poster,
                null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.DesktopWindows, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(44.dp))
            }
        }

        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.10f),
                    0.5f to Color.Black.copy(alpha = 0.35f),
                    1f to Color.Black.copy(alpha = 0.78f),
                ),
            ),
        )

        Row(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NameText(
                    title,
                    color = Color.White,
                    fontSize = 26.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = episodeLine ?: source
                if (subtitle != null) {
                    NameText(
                        subtitle,
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showEpisodes) {
                Row(
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enabled && view.hasPrevious) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                RemoteSession.send("prevEpisode")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.SkipPrevious,
                            I18n.tr("Previous episode"),
                            tint = Color.White.copy(alpha = if (view.hasPrevious) 0.90f else 0.25f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Box(
                        Modifier.size(44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enabled && view.hasNext) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                RemoteSession.send("nextEpisode")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.SkipNext,
                            I18n.tr("Next episode"),
                            tint = Color.White.copy(alpha = if (view.hasNext) 0.90f else 0.25f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WideBackBar(enabled: Boolean, onBack: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxWidth()
            .height(64.dp)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.dp, GlassBorder, CircleShape)
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onBack()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            I18n.tr("Back on display"),
            tint = HarborColors.Ink,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun NowPlayingTransport(
    now: RemoteNow,
    view: RemoteNow,
    enabled: Boolean,
    onDisplayBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val btnSize = 72.dp
    val gap = 16.dp

    // Transport buttons and volume rocker stay left-to-right in every language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        label = "Back on display",
                        size = btnSize,
                        iconSize = 32.dp,
                        enabled = enabled,
                        onClick = onDisplayBack,
                    )
                    GlassCircleButton(
                        icon = if (view.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        label = if (view.playing) "Pause" else "Play",
                        size = btnSize,
                        iconSize = 36.dp,
                        enabled = enabled,
                    ) {
                        RemoteSession.send("togglePlayback")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    GlassCircleButton(
                        icon = Icons.Rounded.Replay10,
                        label = "Seek back 10 seconds",
                        size = btnSize,
                        iconSize = 32.dp,
                        enabled = enabled,
                    ) {
                        seekBy(now, -10.0)
                    }
                    GlassCircleButton(
                        icon = Icons.Rounded.Forward10,
                        label = "Seek forward 10 seconds",
                        size = btnSize,
                        iconSize = 32.dp,
                        enabled = enabled,
                    ) {
                        seekBy(now, 10.0)
                    }
                }
            }

            Column(
                Modifier.width(btnSize)
                    .height(btnSize * 2 + gap)
                    .clip(CircleShape)
                    .background(GlassFill)
                    .border(1.dp, GlassBorder, CircleShape),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable(enabled = enabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            stepVolume(now, 0.1)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, I18n.tr("Volume up"), tint = HarborColors.Ink, modifier = Modifier.size(24.dp))
                }
                Box(Modifier.width(32.dp).height(1.dp).background(HarborColors.Tint.copy(alpha = 0.15f)))
                Box(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clickable(enabled = enabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            stepVolume(now, -0.1)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Remove, I18n.tr("Volume down"), tint = HarborColors.Ink, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun GlassCircleButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(size)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.dp, GlassBorder, CircleShape)
            .clickable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, I18n.tr(label), tint = HarborColors.Ink, modifier = Modifier.size(iconSize))
    }
}

private fun formatSourceLine(now: RemoteNow): String? {
    val res = now.resolution?.trim()?.takeIf { it.isNotEmpty() }
    if (res != null) return res
    val label = now.source?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val title = now.title?.trim()
    if (title.isNullOrEmpty()) return label
    if (label.equals(title, ignoreCase = true)) return null
    val normTitle = title.lowercase().replace(Regex("[^a-z0-9]+"), "")
    val normLabel = label.lowercase().replace(Regex("[^a-z0-9]+"), "")
    if (normTitle.isNotEmpty() && normLabel.isNotEmpty() && (normLabel.startsWith(normTitle) || normTitle.startsWith(normLabel))) {
        return null
    }
    return label
}
