package app.harbor.android.player

import androidx.compose.ui.focus.focusProperties
import android.view.KeyEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.tv.HintBar
import app.harbor.android.ui.tv.LocalUnit
import app.harbor.android.ui.tv.TvInsets
import app.harbor.android.ui.tv.Void
import app.harbor.android.ui.tv.s
import app.harbor.android.ui.tv.u
import coil.compose.AsyncImage

// Harbor PC's Big Picture player chrome (player/bp-player-controls.tsx, bp-player-identity.tsx,
// bp-player-scrub.tsx, bp-player-rail.tsx), for the player on a television.

/**
 * Big Picture's controls: the title's logo and the stream's quality, a thin scrub bar, the time and
 * when it ends, then every button in one row (Back at the left, back / play / forward in the
 * middle, Subtitles, Audio, Sources, Aspect ratio and Sound at the right), so Left and Right reach all of them.
 * Play takes focus when they appear.
 */
@Composable
internal fun TvPlayerControls(state: PlayerState, actions: PlayerActions, onTouch: () -> Unit) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    val playFocus = remember { FocusRequester() }
    CompositionLocalProvider(LocalUnit provides unit) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { onTouch(); false }) {
            // Only where it shades: its top quarter was clear, and blending that over the video costs the same.
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.75f).background(ControlsShade))
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = TvInsets.Gutter, end = TvInsets.Gutter, bottom = u(36f)),
                verticalArrangement = Arrangement.spacedBy(u(6f)),
            ) {
                Identity(state)
                val density = androidx.compose.ui.platform.LocalDensity.current
                Box(Modifier.onGloballyPositioned { at ->
                    val root = at.findRootCoordinates()
                    state.playerHeightDp = with(density) { root.size.height.toDp().value }
                    state.tvScrubTopDp = with(density) { (root.size.height - root.localPositionOf(at, androidx.compose.ui.geometry.Offset.Zero).y).toDp().value }
                }) { Scrub(state, actions, playFocus) }
                Times(state)
                // Only Episodes up here: subtitle size lives in Subtitles › Look, audio tracks in Audio;
                // no speed or queue on TV.
                if (state.isSeries) Row(horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                    Pill(Icons.Rounded.PlayArrow, "Episodes") { state.panel = Panel.Episodes }
                }
                Row(
                    Modifier.padding(top = u(6f)).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The two sides share what's left equally, which keeps Play in the middle of the screen.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(u(8f)), verticalAlignment = Alignment.CenterVertically) {
                        Pill(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = actions::back)
                        // There is no room left at the right.
                        if (processorChosen()) RoundButton(Icons.Outlined.Devices, "Video processing", u(32f)) { state.panel = Panel.Processing }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(u(12f)), verticalAlignment = Alignment.CenterVertically) {
                        RoundButton(Icons.Rounded.FastRewind, "Back ${app.harbor.android.data.PlaybackSteps.label(state.settings.seekBackSec)} seconds", u(32f),
                            onLongClick = { actions.seekBy(-(state.settings.seekBackLongSec * 1_000).toLong()) }) { actions.seekBy(-(state.settings.seekBackSec * 1_000).toLong()) }
                        RoundButton(
                            if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.playing) "Pause" else "Play", u(40f),
                            requester = playFocus, onClick = actions::togglePlay,
                        )
                        RoundButton(Icons.Rounded.FastForward, "Forward ${app.harbor.android.data.PlaybackSteps.label(state.settings.seekForwardSec)} seconds", u(32f),
                            onLongClick = { actions.seekBy((state.settings.seekForwardLongSec * 1_000).toLong()) }) { actions.seekBy((state.settings.seekForwardSec * 1_000).toLong()) }
                    }
                    // Audio comes first, so the others stay put whether or not this video has a choice of audio.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(u(8f), Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (state.audioTracks.size > 1) Pill(Icons.Outlined.Translate, "Audio") { state.panel = Panel.Audio }
                        Pill(Icons.Outlined.ClosedCaption, "Subtitles") { state.panel = Panel.Subtitles }
                        Pill(Icons.Rounded.SwapHoriz, "Sources") {
                            state.panel = Panel.Sources
                            actions.loadSources()
                        }
                        RoundButton(Icons.Outlined.AspectRatio, "Aspect ratio", u(32f)) { state.panel = Panel.Picture }
                        RoundButton(if (state.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (state.muted) "Sound off" else "Sound on", u(32f), onClick = actions::toggleMute)
                    }
                }
            }
            HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
        }
    }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
}

private val ControlsShade get() = Brush.verticalGradient(0f to Color.Transparent, 0.4667f to Void.copy(alpha = 0.55f), 1f to Void.copy(alpha = 0.92f))

@Composable
private fun Identity(state: PlayerState) {
    val meta = state.meta
    var badLogo by remember(meta?.id) { mutableStateOf(false) }
    val logo = meta?.logoUrl?.takeIf { state.settings.playerTitleArtwork }
    if (logo != null && !badLogo) {
        val tone = app.harbor.android.ui.rememberToneLogo(logo)
        AsyncImage(tone.request, state.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { badLogo = true }, modifier = Modifier.heightIn(max = u(36f)).widthIn(max = u(170f)))
    } else {
        NameText(state.title, color = HarborColors.Ink, fontSize = s(17f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    val line = listOfNotNull((state.episodeLine ?: state.year)?.takeIf { it.isNotBlank() }, state.quality?.takeIf { it.isNotBlank() }).joinToString("  ·  ")
    if (line.isNotEmpty()) Text(line, color = HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.Medium, maxLines = 1)
}

/** The scrub bar: thin, focusable, and Left / Right on it seek. */
@Composable
private fun Scrub(state: PlayerState, actions: PlayerActions, below: FocusRequester) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        Modifier.padding(top = u(10f)).fillMaxWidth().height(u(12f))
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key.nativeKeyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { actions.seekBy(-(state.settings.seekBackSec * 1_000).toLong()); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { actions.seekBy((state.settings.seekForwardSec * 1_000).toLong()); true }
                    else -> false
                }
            }
            // Down from the bar always lands on Play, wherever the bar's nearest button would be.
            .focusProperties { down = below }
            .focusable(interactionSource = source),
        contentAlignment = Alignment.CenterStart,
    ) {
        val track = if (focused) u(5f) else u(3f)
        Box(Modifier.fillMaxWidth().height(track).clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.14f)))
        // The loaded and played parts are drawn as they tick: no recomposition of the bar each tick.
        val loadedFill = HarborColors.Ink.copy(alpha = 0.32f)
        val fill = HarborColors.Accent
        Box(
            Modifier.fillMaxWidth().height(track).drawBehind {
                val duration = state.durationMs
                if (duration <= 0) return@drawBehind
                val corner = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                val loaded = (state.bufferedMs.toFloat() / duration).coerceIn(0f, 1f)
                val played = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
                drawRoundRect(loadedFill, size = size.copy(width = size.width * loaded), cornerRadius = corner)
                drawRoundRect(fill, size = size.copy(width = size.width * played), cornerRadius = corner)
            },
        )
    }
}

@Composable
private fun Times(state: PlayerState) {
    val seconds by remember { derivedStateOf { state.positionMs / 1000L } }
    val duration = state.durationMs
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(seconds * 1000L), color = HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        if (duration > 0) {
            val left = (duration - seconds * 1000L).coerceAtLeast(0)
            Text("${clock(left)} left", color = HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(u(8f)))
            val ends = remember(seconds / 30) {
                java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(System.currentTimeMillis() + left))
            }
            Text(app.harbor.android.i18n.I18n.with("Ends {name}", ends.toString()), color = HarborColors.Ink, fontSize = s(8.5f), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun RoundButton(
    icon: ImageVector,
    label: String,
    size: androidx.compose.ui.unit.Dp,
    requester: FocusRequester? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Only the focused button is white, so there's one place to look.
    val fill = if (focused) HarborColors.Ink else Color.Transparent
    Box(
        Modifier.size(size).graphicsLayer { val k = if (focused) 1.06f else 1f; scaleX = k; scaleY = k }
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .clip(CircleShape).background(fill)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.22f), CircleShape) else Modifier)
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick, onLongClick = onLongClick)
            // TalkBack names the button ("Forward 10 seconds"), not an empty view.
            .semantics(mergeDescendants = true) { contentDescription = app.harbor.android.i18n.I18n.tr(label) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (focused) HarborColors.Canvas else HarborColors.Ink, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // At least one width in every language, but the whole label always shows ("Cycle audio tracks").
    Row(
        Modifier.widthIn(min = u(84f)).height(u(32f)).clip(RoundedCornerShape(50)).background(if (focused) HarborColors.Ink else Color.Transparent)
            .then(if (!focused) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.22f), RoundedCornerShape(50)) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(8f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(6f), Alignment.CenterHorizontally),
    ) {
        val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
        Icon(icon, null, tint = ink, modifier = Modifier.size(u(12f)))
        Text(label, color = ink, fontSize = s(11f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** bp-skip-pill.tsx: outlined in the accent colour, filled with it under the remote, the time left along its bottom edge. */
@Composable
internal fun TvSkipButton(icon: ImageVector, label: String, progress: () -> Float, focusable: Boolean, onClick: () -> Unit) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    CompositionLocalProvider(LocalUnit provides unit) {
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        val shape = RoundedCornerShape(u(8f))
        val ink = if (focused) HarborColors.OnAccent else HarborColors.Ink
        Row(
            Modifier.height(u(34f)).clip(shape).background(if (focused) HarborColors.Accent else lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.7f)).border(u(1.2f), HarborColors.Accent, shape)
                .focusProperties { canFocus = focusable }
                .clickable(interactionSource = source, indication = null, onClick = onClick)
                .drawBehind {
                    val line = size.height * 0.07f
                    val top = androidx.compose.ui.geometry.Offset(0f, size.height - line)
                    drawRect(ink.copy(alpha = 0.18f), top, size.copy(height = line))
                    drawRect(if (focused) ink else HarborColors.Accent, top, size.copy(width = size.width * progress(), height = line))
                }
                .padding(horizontal = u(14f)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(u(8f)),
        ) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(u(14f)))
            Text(label, color = ink, fontSize = s(12f), fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** Big Picture's Connecting screen over the player until the first picture arrives. */
@Composable
internal fun TvPlayerConnecting(state: PlayerState, actions: PlayerActions) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    CompositionLocalProvider(LocalUnit provides unit) {
        app.harbor.android.ui.TvConnecting(
            state.meta, null, state.sourceTry.takeIf { it > 1 }?.let { app.harbor.android.i18n.I18n.tr("Trying source") + " $it" }, onCancel = actions::back, extra = state.quality,
            failure = state.error?.let { message ->
                app.harbor.android.ui.TvConnectFailure(message, title = state.errorTitle, onRetry = actions::retry) {
                    state.panel = Panel.Sources
                    actions.loadSources()
                }
            },
            interactive = state.panel == null,
        )
    }
}
