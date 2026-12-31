package app.harbor.android.player

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.Playback
import app.harbor.android.data.Ranking
import app.harbor.android.data.Subtitle
import app.harbor.android.ui.Facet
import app.harbor.android.ui.FacetRow
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.facetRows
import app.harbor.android.ui.facetValues
import coil.compose.AsyncImage
import java.util.Locale

/*
 * Harbor's desktop player chrome (src/components/player/transport.tsx and its menus), for
 * phones and tablets, placed as Harbor's Android release places it. Menus open as Harbor's
 * popovers next to their buttons; sources open as Harbor's centred switcher.
 */

private val Pop get() = PlayerMenuColors.back(Color(0xFF25262A))
private val PopRaised get() = PlayerMenuColors.raised(Color(0xFF323337))
private val PopTrack get() = PlayerMenuColors.track(Color(0xFF323337))
/** Small buttons and fields on the source switcher, which is itself the menus' colour. */
private val SwitcherButton get() = PlayerMenuColors.raised(Color(0xFF25262A))
private val PopEdge = Color(0x33FFFFFF)
private val Muted = Color(0x99FFFFFF)
private val Subtle = Color(0x73FFFFFF)

/** Harbor's own phone breakpoints (chrome/mobile-desktop-navigation.css). */
private const val ONE_COLUMN_DP = 540f
private const val NARROW_DP = 760f

/** The menu [panel] belongs to a button on the top bar, so it opens under it. */
private fun topMenu(panel: Panel, settings: app.harbor.android.data.AppSettings): Boolean =
    panel == Panel.More || panel == Panel.Layout && ToolLayout.placeOf(PlayerTool.Edit, settings) == ToolPlace.Top ||
        panel == Panel.Clip && ToolLayout.placeOf(PlayerTool.Clip, settings) == ToolPlace.Top

/**
 * Laid out as the release's player on a phone (transport.tsx, phonePlayerLayout and its CSS): back and
 * title at the top left, More and the tools at the top right; the time, seek bar and length; volume at the
 * bottom left and the menus at the bottom right. The play buttons take the middle of the picture when the
 * screen is wide, and their own row under the seek bar when it is upright.
 */
@Composable
internal fun HarborControls(
    state: PlayerState,
    prefs: PlayerPrefs,
    actions: PlayerActions,
    canCast: Boolean,
    onTouch: () -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { state.playerHeightDp = it.height / density.density }) {
        val landscape = maxWidth > maxHeight
        val oneColumn = maxWidth <= ONE_COLUMN_DP.dp
        val narrow = !landscape && maxWidth <= NARROW_DP.dp
        // Subtitles that keep their place are dimmed under the controls, so both can be read.
        if (!state.subtitlesLift) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        // player-scrim-top and player-scrim-bottom.
        Box(
            Modifier.fillMaxWidth().height(if (oneColumn) 170.dp else 130.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(0f to Color(0xCC000000), 0.3f to Color(0x6E000000), 0.55f to Color(0x35000000), 1f to Color.Transparent)),
        )
        Box(
            Modifier.fillMaxWidth().height(if (narrow) 230.dp else 190.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0x50000000), 0.7f to Color(0x97000000), 1f to Color(0xDB000000))),
        )

        // The shade reaches every edge; the buttons keep clear of the camera, as the release's safe area does.
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        val width = maxWidth
        val title = @Composable { modifier: Modifier -> TitleBlock(state, actions, modifier) }
        val tools = @Composable {
            val top = ToolLayout.at(ToolPlace.Top, state.settings)
            val slot = Modifier.size(width = 44.dp, height = 48.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                MoreButton(state, slot, onTouch)
                ToolButtons(top.filter { it == PlayerTool.Edit }, state, prefs, actions, canCast, slot, onTouch)
                ClockLine(state)
                ToolButtons(top.filter { it != PlayerTool.Edit }, state, prefs, actions, canCast, slot, onTouch)
            }
        }
        if (oneColumn) Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title(Modifier.fillMaxWidth())
            Box(Modifier.align(Alignment.End)) { tools() }
        } else Row(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            title(Modifier.weight(1f))
            Box(Modifier.widthIn(max = width * 0.6f)) { tools() }
        }

        // Harbor's X-Ray button, faint under the title until touched.
        if (state.settings.xrayEnabled) {
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = if (oneColumn) 122.dp else 72.dp).clip(RoundedCornerShape(50))
                    .clickable { onTouch(); state.panel = Panel.XRay }.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.PersonSearch, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                Text("X-Ray", color = Color.White.copy(alpha = 0.75f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Hidden while you drag the seek bar, as on PC, so the preview above it is clear; while the video
        // loads, the ring stands where Play does.
        if (landscape && !state.scrubbing) PlayRow(state, actions, onTouch, spinning = true, Modifier.align(Alignment.Center))

        UpNextTab(state, actions, onTouch, Modifier.align(Alignment.CenterEnd))

        Column(
            // Measured with its padding: subtitles and the Skip pill sit just above it.
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).onSizeChanged { state.controlsHeightDp = it.height / density.density }.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PositionLabel(state)
                HarborSeekBar(state, actions, onTouch, Modifier.weight(1f))
                LengthLabel(state, actions)
            }
            if (narrow) PlayRow(state, actions, onTouch, spinning = false, Modifier.align(Alignment.CenterHorizontally))
            val bottom = ToolLayout.at(ToolPlace.Bottom, state.settings)
            val volume = bottom.filter { it == PlayerTool.Volume }
            val menus = bottom.filter { it != PlayerTool.Volume }
            Row(
                Modifier.fillMaxWidth().padding(start = if (landscape) 0.dp else 14.dp, end = if (landscape) 4.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.widthIn(min = 56.dp)) { ToolButtons(volume, state, prefs, actions, canCast, Modifier.size(56.dp), onTouch) }
                if (!landscape && !narrow) PlayRow(state, actions, onTouch, spinning = false, Modifier)
                BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                    // Upright, the tools share the line in even columns; more than fit scroll.
                    val shown = shownTools(menus, state, canCast)
                    val even = if (narrow && shown > 0) maxOf(maxWidth / shown, 38.dp) else null
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 0.dp else 2.dp)) {
                        ToolButtons(menus, state, prefs, actions, canCast, if (even != null) Modifier.widthIn(min = even).height(48.dp) else Modifier.height(48.dp).widthIn(min = 48.dp), onTouch)
                    }
                }
            }
        }
        }
    }
}

/** Back, then the title with its quality and the line under it. */
@Composable
private fun TitleBlock(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = actions::back), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.player_back), "Back", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerTitle(state, Modifier.weight(1f, fill = false))
                QualityBadge(state)
            }
            (state.episodeLine ?: state.year)?.let {
                Text(it, color = Color(0xD9FFFFFF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Previous episode, back, play, forward, next episode. */
@Composable
private fun PlayRow(state: PlayerState, actions: PlayerActions, onTouch: () -> Unit, spinning: Boolean, modifier: Modifier) {
    val episodes = state.previous != null || state.next != null
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (spinning) 14.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (episodes) TransportButton(painterResource(R.drawable.player_previous), "Previous episode", 22.dp, 44.dp, enabled = state.previous != null) { onTouch(); actions.playPrevious() }
        SeekButton(state, actions, onTouch, forward = false)
        if (!spinning || !state.buffering || state.ended) {
            // With a remote, the controls open on Play rather than the top corner.
            val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { if (state.keyAt > 0) runCatching { playFocus.requestFocus() } }
            TransportButton(painterResource(if (state.playing) R.drawable.player_pause else R.drawable.player_play), if (state.playing) "Pause" else "Play", 36.dp, 64.dp, Modifier.focusRequester(playFocus)) {
                onTouch()
                actions.togglePlay()
            }
        } else Spacer(Modifier.size(64.dp)) // The play button's own size, so the others stay put.
        SeekButton(state, actions, onTouch, forward = true)
        if (episodes) TransportButton(painterResource(R.drawable.player_next), "Next episode", 22.dp, 44.dp, enabled = state.next != null) { onTouch(); actions.playNext() }
    }
}

/** The round arrow with your step in it; a step the release has no picture for gets its number written in. */
@Composable
private fun SeekButton(state: PlayerState, actions: PlayerActions, onTouch: () -> Unit, forward: Boolean) {
    val settings = state.settings
    val step = if (forward) settings.seekForwardSec else settings.seekBackSec
    val long = if (forward) settings.seekForwardLongSec else settings.seekBackLongSec
    val sign = if (forward) 1 else -1
    val label = app.harbor.android.data.PlaybackSteps.label(step)
    val picture = seekPicture(step, forward)
    Box(contentAlignment = Alignment.Center) {
        TransportButton(
            painterResource(picture ?: if (forward) R.drawable.player_seek_forward else R.drawable.player_seek_back),
            "${if (forward) "Forward" else "Back"} $label seconds", if (picture != null) 30.dp else 34.dp, 56.dp,
            onLongClick = { onTouch(); actions.seekBy((sign * long * 1_000).toLong()) },
        ) { onTouch(); actions.seekBy((sign * step * 1_000).toLong()) }
        if (picture == null) androidx.compose.material3.Text(label, color = Color(0xD9FFFFFF), fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

private fun seekPicture(seconds: Float, forward: Boolean): Int? = when (seconds) {
    1f -> if (forward) R.drawable.player_seek_forward_1 else R.drawable.player_seek_back_1
    3f -> if (forward) R.drawable.player_seek_forward_3 else R.drawable.player_seek_back_3
    5f -> if (forward) R.drawable.player_seek_forward_5 else R.drawable.player_seek_back_5
    10f -> if (forward) R.drawable.player_seek_forward_10 else R.drawable.player_seek_back_10
    15f -> if (forward) R.drawable.player_seek_forward_15 else R.drawable.player_seek_back_15
    30f -> if (forward) R.drawable.player_seek_forward_30 else R.drawable.player_seek_back_30
    60f -> if (forward) R.drawable.player_seek_forward_60 else R.drawable.player_seek_back_60
    90f -> if (forward) R.drawable.player_seek_forward_90 else R.drawable.player_seek_back_90
    else -> null
}

/** The tab on the right edge that opens the episodes, or the queue for a film. */
@Composable
private fun UpNextTab(state: PlayerState, actions: PlayerActions, onTouch: () -> Unit, modifier: Modifier) {
    val queued by app.harbor.android.data.PlayQueue.items.collectAsState()
    if (!state.isSeries && queued.isEmpty() || state.panel != null || state.scrubbing) return
    val shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    Column(
        modifier.height(128.dp).clip(shape).background(Color(0xD9000000)).border(1.dp, Color(0x1FFFFFFF), shape)
            .clickable { onTouch(); if (state.isSeries) state.panel = Panel.Episodes else state.queueOpen = true }.padding(start = 10.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(R.drawable.player_up_next), null, tint = Color.White, modifier = Modifier.size(22.dp))
        val word = app.harbor.android.i18n.I18n.tr("Up next")
        // Spaced letters would pull Arabic's joined ones apart.
        androidx.compose.material3.Text(word.uppercase(), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            letterSpacing = if (app.harbor.android.i18n.I18n.rtl) androidx.compose.ui.unit.TextUnit.Unspecified else 2.6.sp, modifier = Modifier.readUpwards())
    }
}

/** Turned a quarter to the left, and measured that way round. */
private fun Modifier.readUpwards(): Modifier = layout { measurable, constraints ->
    val placed = measurable.measure(androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxHeight))
    layout(placed.height, placed.width) {
        placed.placeWithLayer((placed.height - placed.width) / 2, (placed.width - placed.height) / 2) { rotationZ = -90f }
    }
}

/**
 * The position clock. Reading the position through a derived state at whole seconds means the
 * 250 ms playback tick invalidates this one label at most once a second, instead of recomposing
 * the whole controls tree (title row, tool icons, gradients) on every tick.
 */
@Composable
private fun PositionLabel(state: PlayerState) {
    val seconds by remember { derivedStateOf { state.positionMs / 1000L } }
    Text(clock(seconds * 1_000L), color = Color(0xE6FFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

/** The video's length, or how much is left of it; a tap switches between the two. */
@Composable
private fun LengthLabel(state: PlayerState, actions: PlayerActions) {
    val left = state.settings.playerTimeLeft
    val seconds by remember(left) { derivedStateOf { if (left) (state.durationMs - state.positionMs).coerceAtLeast(0) / 1000L else state.durationMs / 1000L } }
    Text((if (left) "-" else "") + clock(seconds * 1_000L), color = Color(0xE6FFFFFF), fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { actions.updateSettings { s -> s.withPlayerTools { it.copy(playerTimeLeft = !left) } } })
}

internal fun toggle(state: PlayerState, panel: Panel) {
    state.panel = if (state.panel == panel) null else panel
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun TransportButton(icon: Painter, description: String, iconSize: androidx.compose.ui.unit.Dp, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = Color.White.copy(alpha = if (enabled) 1f else 0.25f), modifier = Modifier.size(iconSize)) }
}

/** The release's 48 dp round tool button: white/85, white/22 behind it while its menu is open or it is on. [note] stands beside the icon. */
@Composable
internal fun ToolIcon(icon: Painter, description: String, open: Boolean, modifier: Modifier = Modifier, dot: Boolean = false, note: String? = null, shaded: Boolean = false, iconSize: androidx.compose.ui.unit.Dp = 22.dp, onClick: () -> Unit) {
    val tint = if (open) Color.White else Color(0xD9FFFFFF)
    Box(modifier.clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(min = 40.dp).height(40.dp).clip(CircleShape).background(if (open) Color(0x38FFFFFF) else if (shaded) Color(0xA6000000) else Color.Transparent)
                .then(if (shaded) Modifier.border(1.dp, Color(0x26FFFFFF), CircleShape) else Modifier).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            Icon(icon, description, tint = tint, modifier = Modifier.size(iconSize))
            note?.let { androidx.compose.material3.Text(it, color = tint, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
        }
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(6.dp).clip(CircleShape).background(Color(0xFF34D399)))
    }
}

internal fun seekIcon(seconds: Float, forward: Boolean): ImageVector = if (forward) when (seconds) {
    5f -> Icons.Rounded.Forward5
    10f -> Icons.Rounded.Forward10
    30f -> Icons.Rounded.Forward30
    else -> Icons.Rounded.FastForward
} else when (seconds) {
    5f -> Icons.Rounded.Replay5
    10f -> Icons.Rounded.Replay10
    30f -> Icons.Rounded.Replay30
    else -> Icons.Rounded.Replay
}

@Composable
private fun HarborSeekBar(state: PlayerState, actions: PlayerActions, onTouch: () -> Unit, modifier: Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    // Harbor PC's seek bar: after a seek the bar holds the new spot until playback gets there
    // (or 2.5 s pass), so it doesn't flick back to the old place first.
    var pending by remember { mutableStateOf<Long?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    // The controls can hide mid-drag: the middle buttons come back with them.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { state.scrubbing = false } }
    LaunchedEffect(pending) {
        val target = pending ?: return@LaunchedEffect
        val started = System.currentTimeMillis()
        while (kotlin.math.abs(state.positionMs - target) >= 750 && System.currentTimeMillis() - started < 2_500) kotlinx.coroutines.delay(50)
        pending = null
    }
    fun seek(fraction: Float) {
        // A length that isn't known yet (or a live stream) has nowhere to seek to.
        if (state.durationMs <= 0) return
        val ms = (fraction.coerceIn(0f, 1f) * duration).toLong()
        pending = ms
        actions.seekTo(ms)
    }
    Box(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(34.dp)
                .pointerInput(duration) {
                    detectTapGestures { offset ->
                        onTouch()
                        seek(offset.x / size.width)
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            onTouch()
                            dragging = true
                            state.scrubbing = true
                            dragValue = (offset.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            seek(dragValue)
                            dragging = false
                            state.scrubbing = false
                        },
                        onDragCancel = { dragging = false; state.scrubbing = false },
                    ) { change, _ ->
                        change.consume()
                        onTouch()
                        dragValue = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                },
        ) {
            // Read in the draw phase: a position tick invalidates the draw only, not the composition.
            val gesture = state.gestureSeekMs
            val value = (if (dragging) dragValue else if (gesture != null) gesture.toFloat() / duration else (pending ?: state.positionMs).toFloat() / duration).coerceIn(0f, 1f)
            val dragging = dragging || gesture != null
            val buffered = (state.bufferedMs.toFloat() / duration).coerceIn(0f, 1f)
            val y = size.height / 2
            // As on PC (seek-bar-visual.tsx): a 6 px track, 10 px while you drag it; white at 15%,
            // the loaded part white at 35%, the played part in the accent.
            val stroke = (if (dragging) 10.dp else 6.dp).toPx()
            drawLine(Color(0x26FFFFFF), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            if (buffered > 0f) drawLine(Color(0x59FFFFFF), Offset(0f, y), Offset(size.width * buffered, y), stroke, StrokeCap.Round)
            drawLine(HarborColors.Accent, Offset(0f, y), Offset(size.width * value, y), stroke, StrokeCap.Round)
            // Chapter marks (off unless turned on in the Chapters menu): a 1 px white tick with a dark edge, 12 px tall.
            if (state.settings.seekBarChapters && state.durationMs > 0) {
                val tick = 12.dp.toPx()
                for (chapter in state.chapters) {
                    if (chapter.startMs <= 0 || chapter.startMs >= state.durationMs) continue
                    val x = size.width * chapter.startMs / state.durationMs
                    drawRect(Color(0xA6000000), Offset(x - 1.dp.toPx(), y - tick / 2), androidx.compose.ui.geometry.Size(1.dp.toPx(), tick))
                    drawRect(Color(0xE6FFFFFF), Offset(x, y - tick / 2), androidx.compose.ui.geometry.Size(1.dp.toPx(), tick))
                }
            }
            if (dragging) {
                // PC's dot while scrubbing: 16 + 6 px in the accent, a dark halo and a soft shadow.
                val center = Offset(size.width * value, y)
                val radius = 11.dp.toPx()
                drawCircle(Color(0x73000000), radius + 3.dp.toPx(), center.copy(y = center.y + 2.dp.toPx()))
                drawCircle(Color(0x80000000), radius + 2.dp.toPx(), center)
                drawCircle(HarborColors.Accent, radius, center)
            }
        }
        val gesture = state.gestureSeekMs
        if (dragging || gesture != null) {
            val dragValue = if (dragging) dragValue else (gesture!!.toFloat() / duration).coerceIn(0f, 1f)
            val timeMs = (dragValue * duration).toLong()
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.matchParentSize()) {
                val preview = state.seekPreview?.takeIf { it.available }
                if (preview != null) {
                    // PC's thumb preview (thumb-preview.tsx): a 192 x 108 card above the bar, a
                    // spinner until the frame is read, and the time in a small label under it.
                    val cardWidth = 192.dp
                    val x = (maxWidth * dragValue - cardWidth / 2).coerceIn(0.dp, (maxWidth - cardWidth).coerceAtLeast(0.dp))
                    Column(
                        Modifier.align(Alignment.BottomStart).offset(x = x, y = (-36).dp).width(cardWidth)
                            // Its own height, bottom on the bar: the box it sits in is only the bar's 34 dp.
                            .wrapContentHeight(align = Alignment.Bottom, unbounded = true),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        PhonePreviewFrame(preview, timeMs, cardWidth)
                        Text(
                            clock(timeMs),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xD9000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else {
                    // No frames for this source: as on PC, only the time, in a small label above the dot.
                    val labelWidth = 72.dp
                    val x = (maxWidth * dragValue - labelWidth / 2).coerceIn(0.dp, (maxWidth - labelWidth).coerceAtLeast(0.dp))
                    Box(Modifier.align(Alignment.BottomStart).offset(x = x, y = (-34).dp).width(labelWidth).wrapContentHeight(align = Alignment.Bottom, unbounded = true), contentAlignment = Alignment.Center) {
                        Text(
                            clock(timeMs),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xE6000000))
                                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The card's frame: the picture once it's read, a spinner on dark glass until then (PC's ThumbPreview). */
@Composable
private fun PhonePreviewFrame(preview: SeekPreview, timeMs: Long, width: androidx.compose.ui.unit.Dp) {
    var image by remember(preview) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    val key = preview.keyFor(timeMs)
    LaunchedEffect(key) {
        loading = true
        preview.frameAt(timeMs)?.let { image = it }
        loading = false
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.width(width).aspectRatio(16f / 9f).clip(shape).background(Color(0xD9000000)).border(1.dp, Color(0x1AFFFFFF), shape),
        contentAlignment = Alignment.Center,
    ) {
        image?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (loading && image == null) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = Color(0xB3FFFFFF), strokeWidth = 2.dp)
    }
}

// ---------------- Popovers ----------------

/**
 * The open menu, as Harbor's popovers: a dark card above the control row on the right,
 * or, for sources, Harbor's centred switcher over a dim backdrop. Tapping outside closes it.
 */
/** A short screen (a phone held sideways): menus take the full height and fold their extras. */
private val LocalCompactMenu = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
internal fun HarborPopovers(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean) {
    // On a TV, Subtitles is Big Picture's own panel (TvSubtitlePanel).
    val panel = state.panel.takeUnless { state.tv && (it == Panel.Subtitles || it == Panel.Audio || it == Panel.Picture || it == Panel.Processing) }
    // The menu the popover shows: the open one, or while it fades out, the one that was open.
    // (Falling back to Audio here flashed the Audio menu whenever a menu opened or closed.)
    var shown by remember { mutableStateOf(Panel.Audio) }
    if (panel != null && panel != Panel.Sources && panel != Panel.SubStyle) shown = panel
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxH = maxHeight
        val maxW = maxWidth
        // The subtitle style bar (SubStyleBar) sits at the top and leaves the video live.
        if (panel != null && panel != Panel.SubStyle) {
            Box(
                Modifier.fillMaxSize().background(if (panel == Panel.Sources) Color(0x99000000) else Color.Transparent)
                    .then(if (state.tv) Modifier.focusProperties { canFocus = false } else Modifier)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.panel = null },
            )
        }
        AnimatedVisibility(
            visible = panel != null && panel != Panel.Sources && panel != Panel.SubStyle,
            enter = fadeIn() + scaleIn(initialScale = 0.96f),
            exit = fadeOut() + scaleOut(targetScale = 0.96f),
            // Short screens: over the controls, so the list isn't squeezed to a row or two.
            // The controls don't mirror in Arabic, so neither does the side a menu opens on: next to its button.
            modifier = when {
                state.tv -> Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = if (maxH < 480.dp) 14.dp else 96.dp)
                shown == Panel.Volume && ToolLayout.placeOf(PlayerTool.Volume, state.settings) == ToolPlace.Bottom -> Modifier.align(AbsoluteAlignment.BottomLeft).windowInsetsPadding(WindowInsets.displayCutout).absolutePadding(left = 4.dp, bottom = 64.dp)
                topMenu(shown, state.settings) -> Modifier.align(AbsoluteAlignment.TopRight).windowInsetsPadding(WindowInsets.displayCutout).absolutePadding(right = 12.dp, top = if (maxW <= 540.dp) 132.dp else 64.dp)
                else -> Modifier.align(AbsoluteAlignment.BottomRight).windowInsetsPadding(WindowInsets.displayCutout).absolutePadding(right = 18.dp, bottom = if (maxH < 480.dp) 14.dp else 96.dp)
            },
        ) {
            val current = shown
            val width = when (current) {
                Panel.Subtitles, Panel.Episodes, Panel.XRay -> minOf(640.dp, maxW - 36.dp)
                Panel.Audio, Panel.SubStyle, Panel.Chapters, Panel.Cast, Panel.Processing, Panel.Dials -> minOf(360.dp, maxW - 36.dp)
                Panel.Layout -> minOf(440.dp, maxW - 36.dp)
                Panel.Volume -> 76.dp
                else -> minOf(300.dp, maxW - 36.dp)
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalCompactMenu provides (maxH < 480.dp)) {
            Column(
                Modifier.width(width).heightIn(max = if (!state.tv && topMenu(current, state.settings)) maxH - (if (maxW <= 540.dp) 220.dp else 78.dp) else if (maxH < 480.dp) maxH - 28.dp else maxH - 108.dp).clip(RoundedCornerShape(14.dp)).background(Pop)
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(14.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                when (current) {
                    Panel.Audio -> AudioPopover(state, actions)
                    Panel.Subtitles -> SubtitlesPopover(state, prefs, actions)
                    Panel.SubStyle -> {}
                    Panel.Picture -> ChoiceMenu(
                        "Aspect ratio",
                        if (state.engineName != "mpv") "Fixed shapes need the mpv engine. Pinch the video to fill or fit." else "Pinch the video to fill or fit. Harbor keeps your choice.",
                        Fit.entries.map { fit ->
                            MenuChoice(fit.label, state.fit == fit, when (fit) { Fit.Fit -> "Whole picture"; Fit.Fill -> "No black bars"; Fit.Stretch -> "Fills by stretching"; else -> null }) {
                                actions.setFit(fit)
                                state.panel = null
                            }
                        },
                    )
                    Panel.Anime4K -> Anime4KMenu(state, prefs, actions)
                    Panel.Speed -> ChoiceMenu("Speed", "How fast the video plays.", listOf(
                        MenuChoice("Speed down", false, null) { actions.setSpeed(app.harbor.android.data.PlaybackSteps.step(state.speed, -state.settings.speedDownStep)) },
                        MenuChoice("Speed up", false, null) { actions.setSpeed(app.harbor.android.data.PlaybackSteps.step(state.speed, state.settings.speedUpStep)) },
                        MenuChoice("Toggle slow speed", state.speed == state.settings.slowSpeed, null) { actions.setSpeed(app.harbor.android.data.PlaybackSteps.toggleSlow(state.speed, state.settings.slowSpeed)) },
                    ) + (state.settings.playbackSpeeds + 1f + state.speed).distinct().sorted().map { speed ->
                        MenuChoice(if (speed == 1f) "Normal" else speed.toString().removeSuffix(".0") + "×", state.speed == speed, if (speed == 1f) "Default" else null) { actions.setSpeed(speed) }
                    })
                    Panel.Sleep -> {
                        val at = state.sleepAt
                        val note = if (at != null && at > 0) "Pauses at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(at)}." else "Pauses the video for you."
                        ChoiceMenu("Sleep timer", note, listOf(
                            MenuChoice("Off", at == null, null) { actions.setSleep(null) },
                            MenuChoice("End of this episode", at == -1L, null) { actions.setSleep(0) },
                        ) + state.settings.sleepMinutes.map { minutes -> MenuChoice("$minutes minutes", false, null) { actions.setSleep(minutes) } })
                    }
                    Panel.Episodes -> PopoverFrame("Episodes", state.episodes.size, onClose = { state.panel = null }) {
                        Box(Modifier.padding(horizontal = 12.dp)) { EpisodesPanel(state, actions) }
                    }
                    Panel.XRay -> XrayPanel(state)
                    Panel.Chapters -> ChaptersPopover(state, actions)
                    Panel.Cast -> CastPanel { state.panel = null }
                    Panel.Processing -> PopoverFrame("Video processing", null, onClose = { state.panel = null }) {
                        app.harbor.android.ui.devices.ProcessingControls(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                    Panel.Volume -> VolumeMenu(state, actions)
                    Panel.AutoSkip -> AutoSkipMenu(state, prefs, actions)
                    Panel.Loop -> LoopMenu(state)
                    Panel.Jump -> JumpMenu(state, actions)
                    Panel.Clip -> ClipMenu(state, actions)
                    Panel.Dials -> PictureDials(state, actions)
                    Panel.More -> MoreMenu(state, prefs, actions, canCast)
                    Panel.Layout -> LayoutEditor(state, actions)
                    Panel.Sources -> {}
                }
            }
            }
        }
        AnimatedVisibility(
            visible = panel == Panel.Sources,
            enter = fadeIn() + scaleIn(initialScale = 0.97f),
            exit = fadeOut() + scaleOut(targetScale = 0.97f),
            modifier = Modifier.align(Alignment.Center),
        ) {
            SourcesSwitcher(state, actions, Modifier.width(minOf(980.dp, maxW - 40.dp)).heightIn(max = maxH - 32.dp))
        }
    }
}

/** Header (title, count, close) over a scrolling body, as Harbor's menu headers. */
/** A paired computer is chosen for video processing (Your Devices). */
@Composable
internal fun processorChosen(): Boolean =
    app.harbor.android.data.devices.DeviceNetwork.instance?.records?.collectAsState()?.value?.options?.processingPeers?.isNotEmpty() == true

@Composable
internal fun ColumnScope.PopoverFrame(
    title: String,
    count: Int?,
    onBack: (() -> Unit)? = null,
    onClose: () -> Unit,
    actions: @Composable () -> Unit = {},
    body: @Composable ColumnScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 6.dp else 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        onBack?.let { back ->
            Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = back), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", tint = Muted, modifier = Modifier.size(22.dp))
            }
        }
        Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        count?.let { Text("  $it", color = Subtle, fontSize = 12.sp) }
        Spacer(Modifier.weight(1f))
        actions()
        Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, "Close", tint = Muted, modifier = Modifier.size(16.dp))
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
    body()
}

/** Harbor's radio dot: accent with a check when chosen. */
@Composable
private fun Radio(selected: Boolean) {
    Box(
        Modifier.size(17.dp).clip(CircleShape).background(if (selected) HarborColors.Accent else PopTrack),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color(0xFF121316), modifier = Modifier.size(11.dp)) }
}

/** A track row: radio, a language tag, the title and an uppercase meta line. */
@Composable
private fun TrackRow(title: String, meta: String?, language: String?, selected: Boolean, trailing: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) PopRaised else Color.Transparent)
            .then(if (selected) Modifier.border(1.dp, PopEdge, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Radio(selected)
        language?.takeIf { it.isNotBlank() }?.let { LangTag(it) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            meta?.takeIf { it.isNotBlank() }?.let {
                Text(it.uppercase(), color = Subtle, fontSize = 10.5.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.let { Text(it, color = Subtle, fontSize = 11.sp) }
    }
}

/** A track's language, or null when the file doesn't say ("und"). */
private fun known(language: String?) = language?.takeUnless { it.isBlank() || it.equals("und", true) }

/** Harbor's flag for a language (components/flag.tsx); the two-letter code where there is none. */
@Composable
internal fun LangTag(language: String) {
    val code = iso2(language)
    // A three-letter code with no two-letter form keeps all three: "fil" isn't "fi" (Finnish).
    val lang = app.harbor.android.data.Languages.of(code)
    if (lang.country.length == 2 && lang.country != "un") {
        Text(lang.flag, fontSize = 15.sp, modifier = Modifier.size(width = 24.dp, height = 17.dp))
        return
    }
    Box(
        Modifier.size(width = 24.dp, height = 17.dp).clip(RoundedCornerShape(3.dp)).background(PopRaised),
        contentAlignment = Alignment.Center,
    ) { Text(code.take(3).uppercase(), color = Color(0xCCFFFFFF), fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
}

/** Harbor's "Sync Offset" row: the value, a reset, and a split −/+ strip. */
@Composable
private fun SyncOffset(label: String, valueMs: Long, steps: List<Long>, onChange: (Long) -> Unit) {
    if (LocalCompactMenu.current) {
        // One row on a short screen: label, value, reset, then the steps.
        Row(
            Modifier.fillMaxWidth().background(Color(0x4D121316)).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                "%s%.2fs".format(Locale.US, if (valueMs > 0) "+" else "", valueMs / 1000f),
                color = if (valueMs != 0L) HarborColors.Accent else Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f),
            )
            if (valueMs != 0L) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(PopRaised).clickable { onChange(0) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.RestartAlt, "Reset", tint = Muted, modifier = Modifier.size(14.dp))
                }
            }
            (steps.map { -it }.reversed() + steps).forEach { step ->
                Box(
                    Modifier.height(30.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(7.dp)).background(PopRaised).clickable { onChange(valueMs + step) }.padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (if (step > 0) "+" else "−") + if (kotlin.math.abs(step) >= 1000) "${kotlin.math.abs(step) / 1000}s" else "0.${kotlin.math.abs(step) / 100}s",
                        color = Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().background(Color(0x4D121316)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(0.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "%s%.2fs".format(Locale.US, if (valueMs > 0) "+" else "", valueMs / 1000f),
                color = if (valueMs != 0L) HarborColors.Accent else Muted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            if (valueMs != 0L) {
                Box(
                    Modifier.padding(start = 8.dp).size(26.dp).clip(RoundedCornerShape(6.dp)).background(PopRaised).clickable { onChange(0) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.RestartAlt, "Reset", tint = Muted, modifier = Modifier.size(14.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(PopRaised)) {
            val all = steps.map { -it }.reversed() + steps
            all.forEachIndexed { index, step ->
                if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x14FFFFFF)))
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable { onChange(valueMs + step) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (if (step > 0) "+" else "−") + if (kotlin.math.abs(step) >= 1000) "${kotlin.math.abs(step) / 1000}s" else "0.${kotlin.math.abs(step) / 100}s",
                        color = Muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

// ---- Audio (audio-menu.tsx & external-audio-panel.tsx) ----

private val ExtSuccess = Color(0xFF4ADE80)
private val ExtDanger = Color(0xFFF87171)

@Composable
private fun ColumnScope.AudioPopover(state: PlayerState, actions: PlayerActions) {
    var query by remember { mutableStateOf("") }
    val tracks = state.audioTracks
    val mpvEnabled = state.engineName == "mpv"
    val job = state.externalAudioJob
    val searchable = tracks.size >= 5
    val shown = if (!searchable || query.isBlank()) tracks else tracks.filter {
        "${it.label} ${it.detail.orEmpty()} ${it.language?.let(::languageName).orEmpty()}".lowercase().contains(query.trim().lowercase())
    }
    PopoverFrame("Audio", tracks.size.takeIf { it > 0 }, onClose = { state.panel = null }) {
        if (mpvEnabled) AutoSyncNote()
        if (searchable) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = if (LocalCompactMenu.current) 6.dp else 10.dp).fillMaxWidth().height(36.dp).clip(RoundedCornerShape(9.dp)).background(PopRaised).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Subtle, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search audio language", color = Subtle, fontSize = 13.sp)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = Color.White, fontSize = 13.sp), cursorBrush = SolidColor(HarborColors.Accent))
                }
            }
        }
        // Opens at the playing track: with 20 languages it can be far down the list.
        val audioList = rememberLazyListState()
        LaunchedEffect(Unit) { shown.indexOfFirst { it.selected }.takeIf { it > 0 }?.let { audioList.scrollToItem(it) } }
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 8.dp, vertical = 6.dp), state = audioList, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (tracks.isEmpty()) item { MenuNote("No audio track found yet.") }
            else if (shown.isEmpty()) item { MenuNote("No audio track in that language.") }
            items(shown, key = { it.key }) { track ->
                AudioTrackItem(
                    track = track,
                    mpvEnabled = mpvEnabled,
                    job = job,
                    onSelect = {
                        actions.selectAudio(track.key)
                        state.panel = null
                    },
                    onAction = actions::externalAudio,
                )
            }
            if (mpvEnabled) {
                item(key = "add-audio-button") {
                    AddAudioButton(job = job, onAction = actions::externalAudio)
                }
            }
        }
        if (mpvEnabled) {
            ExternalAudioStatus(job = job, onAction = actions::externalAudio)
        }
        SyncOffset("Sync Offset", state.audioDelayMs, listOf(100)) { actions.setAudioDelay(it) }
    }
}

/** Mirrors `AutoSyncNote` in PC's `src/components/player/external-audio-panel.tsx`. */
@Composable
private fun AutoSyncNote() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = HarborColors.Accent, modifier = Modifier.size(11.dp))
        Text("Auto-Sync", color = HarborColors.Accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
        Text("·", color = Subtle, fontSize = 10.5.sp)
        Text(
            "Audio you add is synced to this film automatically.",
            color = Subtle,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
}

/** Mirrors `AddedBadge` in PC's `src/components/player/external-audio-panel.tsx`. */
@Composable
private fun AddedBadge() {
    Row(
        Modifier.clip(RoundedCornerShape(5.dp)).background(HarborColors.Accent.copy(alpha = 0.14f)).padding(horizontal = 5.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(Icons.Rounded.Add, null, tint = HarborColors.Accent, modifier = Modifier.size(9.dp))
        Text("ADDED", color = HarborColors.Accent, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
    }
}

/** Mirrors `ProgressRing` in PC's `src/components/player/external-audio-panel.tsx`. */
@Composable
private fun ExportProgressRing(value: Float) {
    val accent = HarborColors.Accent
    val shown = value.coerceIn(0.04f, 1f)
    Canvas(Modifier.size(20.dp)) {
        val stroke = 2.2.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(PopTrack, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
        drawArc(accent, -90f, 360f * shown, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Mirrors one row in PC's `audio-menu.tsx` `TrackList` with `TrackActions` and `AddedBadge`. */
@Composable
private fun AudioTrackItem(
    track: TrackOption,
    mpvEnabled: Boolean,
    job: ExternalAudioJob,
    onSelect: () -> Unit,
    onAction: (ExternalAudioAction) -> Unit,
) {
    val meta = listOfNotNull(known(track.language)?.let(::languageName), track.detail).joinToString(" · ")
    val saving = (job as? ExternalAudioJob.Exporting)?.takeIf { it.trackKey == track.key }?.progress
    val saved = (job as? ExternalAudioJob.Exported)?.trackKey == track.key
    val busy = job.isBusy
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (track.selected) PopRaised else Color.Transparent)
            .then(if (track.selected) Modifier.border(1.dp, PopEdge, RoundedCornerShape(10.dp)) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(onClick = onSelect).padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Radio(track.selected)
            known(track.language)?.let { LangTag(it) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.external || meta.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (track.external) AddedBadge()
                        if (meta.isNotBlank()) {
                            Text(meta.uppercase(), color = Subtle, fontSize = 10.5.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (mpvEnabled) {
            Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                when {
                    saving != null -> Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        ExportProgressRing(saving)
                    }
                    saved -> Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.CheckCircle, "Saved to Downloads", tint = ExtSuccess, modifier = Modifier.size(16.dp))
                    }
                    else -> Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                            .alpha(if (busy) 0.35f else 1f)
                            .clickable(enabled = !busy) { onAction(ExternalAudioAction.ExportTrack(track.key)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Download, "Save to Downloads", tint = Subtle, modifier = Modifier.size(16.dp))
                    }
                }
                if (track.external) {
                    val removeDisabled = saving != null
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                            .alpha(if (removeDisabled) 0.35f else 1f)
                            .clickable(enabled = !removeDisabled) { onAction(ExternalAudioAction.RemoveTrack(track.key)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, "Remove added audio", tint = ExtDanger.copy(alpha = 0.85f), modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

/** Mirrors `AddAudioButton` and `AddAudioGlyph` in PC's `src/components/player/external-audio-panel.tsx`. */
@Composable
private fun AddAudioButton(job: ExternalAudioJob, onAction: (ExternalAudioAction) -> Unit) {
    val busy = job.isBusy
    val accent = HarborColors.Accent
    val dashColor = PopEdge
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth()
            .alpha(if (busy) 0.45f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .drawBehind {
                drawRoundRect(
                    color = dashColor,
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)),
                )
            }
            .clickable(enabled = !busy) { onAction(ExternalAudioAction.PickFile) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp)) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.GraphicEq, null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 3.dp).size(16.dp)
                    .clip(CircleShape).background(accent).border(2.dp, Pop, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, null, tint = HarborColors.Canvas, modifier = Modifier.size(10.dp))
            }
        }
        Text("Add audio from your files", color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}

private enum class ExtTone { Neutral, Success, Warning, Danger }

@Composable
private fun ExtStatusFrame(tone: ExtTone, content: @Composable ColumnScope.() -> Unit) {
    val bg = when (tone) {
        ExtTone.Neutral -> HarborColors.Canvas.copy(alpha = 0.30f)
        ExtTone.Success -> ExtSuccess.copy(alpha = 0.08f)
        ExtTone.Warning -> HarborColors.Accent.copy(alpha = 0.08f)
        ExtTone.Danger -> ExtDanger.copy(alpha = 0.12f)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
    Column(
        Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun ExtHeading(
    icon: @Composable () -> Unit,
    title: String,
    detail: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 1.dp)) { icon() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (!detail.isNullOrBlank()) {
                Text(detail, color = Subtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun ExtProgressBar(value: Float) {
    val fraction = value.coerceIn(0.03f, 1f)
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(PopTrack)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(HarborColors.Accent))
    }
}

@Composable
private fun ExtActionButton(
    label: String,
    icon: ImageVector? = null,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (primary) HarborColors.Accent else PopRaised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let {
            Icon(it, null, tint = if (primary) HarborColors.Canvas else Muted, modifier = Modifier.size(13.dp))
        }
        Text(label, color = if (primary) HarborColors.Canvas else Muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ExtFactChip(icon: ImageVector, iconTint: Color, text: String) {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(PopRaised.copy(alpha = 0.85f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(12.dp))
        Text(text, color = Muted, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtSyncFacts(result: SyncResult) {
    val sign = if (result.offsetSec >= 0) "+" else "−"
    val offset = String.format(Locale.US, "%s%.2f s", sign, kotlin.math.abs(result.offsetSec))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ExtFactChip(Icons.Rounded.Timer, Muted, app.harbor.android.i18n.I18n.tr("Shifted {offset}").replace("{offset}", offset))
        if (result.verifyWindows > 0) {
            val acc = if (result.verifyP95Ms < 1.0) {
                app.harbor.android.i18n.I18n.tr("Accurate to under 1 ms")
            } else {
                app.harbor.android.i18n.I18n.tr("Accurate to {ms} ms").replace("{ms}", Math.round(result.verifyP95Ms).toString())
            }
            ExtFactChip(Icons.Rounded.VerifiedUser, ExtSuccess, acc)
        } else {
            ExtFactChip(Icons.Rounded.WarningAmber, HarborColors.Accent, app.harbor.android.i18n.I18n.tr("Timing not verified"))
        }
        if (kotlin.math.abs(result.speed - 1.0) > 0.005) {
            ExtFactChip(Icons.Rounded.Speed, Muted, app.harbor.android.i18n.I18n.tr("Speed corrected"))
        }
        if (result.segments > 1 || result.cutsUnverified) {
            if (result.cutsUnverified) {
                ExtFactChip(Icons.Rounded.ContentCut, HarborColors.Accent, app.harbor.android.i18n.I18n.tr("Scene cuts placed approximately"))
            } else {
                ExtFactChip(Icons.Rounded.ContentCut, Muted, app.harbor.android.i18n.I18n.tr("Scene cuts matched"))
            }
        }
    }
}

private fun extStepIndex(stage: SyncStage): Int = when (stage) {
    SyncStage.Prepare, SyncStage.Decode -> 0
    SyncStage.Analyze -> 1
    SyncStage.Render -> 2
    SyncStage.Verify, SyncStage.Refine, SyncStage.Done -> 3
}

private fun extStepLabel(index: Int, stage: SyncStage): String = when (index) {
    0 -> "Reading both audio tracks"
    1 -> "Matching the audio to the film"
    2 -> "Writing the synced audio"
    else -> if (stage == SyncStage.Refine) "Fine-tuning the timing" else "Checking the sync"
}

/** Mirrors `ExternalAudioStatus` in PC's `src/components/player/external-audio-panel.tsx`. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExternalAudioStatus(job: ExternalAudioJob, onAction: (ExternalAudioAction) -> Unit) {
    when (job) {
        ExternalAudioJob.Idle -> return
        is ExternalAudioJob.Probing -> ExtStatusFrame(ExtTone.Neutral) {
            ExtHeading(
                icon = { CircularProgressIndicator(Modifier.size(15.dp), color = HarborColors.Accent, strokeWidth = 2.dp) },
                title = "Reading the file…",
                detail = job.displayName,
            )
        }
        is ExternalAudioJob.Choose -> ExtStatusFrame(ExtTone.Neutral) {
            ExtHeading(
                icon = { Icon(Icons.Rounded.AudioFile, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp)) },
                title = "Which audio track from this file?",
                detail = job.displayName,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                job.info.streams.forEach { stream ->
                    val lang = stream.language ?: job.info.guessedLanguage
                    val label = when {
                        !stream.title.isNullOrBlank() && !lang.isNullOrBlank() -> "${languageName(lang)} · ${stream.title}"
                        !lang.isNullOrBlank() -> languageName(lang)
                        !stream.title.isNullOrBlank() -> stream.title
                        else -> app.harbor.android.i18n.I18n.tr("Track {number}").replace("{number}", (stream.ordinal + 1).toString())
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(PopRaised)
                            .clickable { onAction(ExternalAudioAction.ChooseStream(stream.ordinal)) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!lang.isNullOrBlank()) LangTag(lang)
                        else Icon(Icons.Rounded.GraphicEq, null, tint = Subtle, modifier = Modifier.size(14.dp))
                        Text(label, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("${stream.codec.uppercase()} · ${stream.channels}CH", color = Subtle, fontSize = 10.sp)
                    }
                }
            }
            ExtActionButton("Cancel") { onAction(ExternalAudioAction.Dismiss) }
        }
        is ExternalAudioJob.Syncing -> {
            val current = extStepIndex(job.stage)
            val pct = (job.progress.coerceIn(0f, 1f) * 100f).toInt()
            ExtStatusFrame(ExtTone.Neutral) {
                ExtHeading(
                    icon = {
                        Box(
                            Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                        }
                    },
                    title = extStepLabel(current, job.stage),
                    detail = job.displayName,
                    trailing = { Text("$pct%", color = Subtle, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                )
                ExtProgressBar(job.progress)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (index in 0..3) {
                        val done = index < current
                        val active = index == current
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                when {
                                    done -> Icon(Icons.Rounded.CheckCircle, null, tint = ExtSuccess, modifier = Modifier.size(14.dp))
                                    active -> CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                                    else -> Box(Modifier.size(10.dp).border(1.5.dp, Subtle.copy(alpha = 0.6f), CircleShape))
                                }
                            }
                            Text(
                                extStepLabel(index, job.stage),
                                color = when {
                                    done -> Muted
                                    active -> HarborColors.Ink
                                    else -> Subtle.copy(alpha = 0.7f)
                                },
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
                ExtActionButton("Cancel", Icons.Rounded.Close) { onAction(ExternalAudioAction.Cancel) }
            }
        }
        is ExternalAudioJob.Done -> {
            val partial = job.result.verdict == "partial"
            ExtStatusFrame(if (partial) ExtTone.Warning else ExtTone.Success) {
                ExtHeading(
                    icon = {
                        Icon(
                            if (partial) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                            null,
                            tint = if (partial) HarborColors.Accent else ExtSuccess,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    title = if (partial) "Matches parts of this film. Synced where it matches." else "Same film. Audio added and synced.",
                    detail = job.displayName,
                )
                ExtSyncFacts(job.result)
                ExtActionButton("Done") { onAction(ExternalAudioAction.Dismiss) }
            }
        }
        is ExternalAudioJob.Mismatch -> ExtStatusFrame(ExtTone.Warning) {
            ExtHeading(
                icon = { Icon(Icons.Rounded.WarningAmber, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp)) },
                title = "This audio isn't from this film",
                detail = job.displayName,
            )
            Text(
                "Its sound doesn't match what's playing, so it may be another film or episode.",
                color = Muted,
                fontSize = 11.sp,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExtActionButton("Add it anyway", Icons.Rounded.Add, primary = true) { onAction(ExternalAudioAction.AttachAnyway) }
                ExtActionButton("Don't add it", Icons.Rounded.Close) { onAction(ExternalAudioAction.Dismiss) }
            }
        }
        is ExternalAudioJob.Exporting -> {
            val pct = (job.progress.coerceIn(0f, 1f) * 100f).toInt()
            ExtStatusFrame(ExtTone.Neutral) {
                ExtHeading(
                    icon = { Icon(Icons.Rounded.Download, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp)) },
                    title = "Saving to Downloads…",
                    trailing = { Text("$pct%", color = Subtle, fontSize = 11.sp, fontFamily = FontFamily.Monospace) },
                )
                ExtProgressBar(job.progress)
                ExtActionButton("Cancel", Icons.Rounded.Close) { onAction(ExternalAudioAction.Cancel) }
            }
        }
        is ExternalAudioJob.Exported -> ExtStatusFrame(ExtTone.Success) {
            ExtHeading(
                icon = { Icon(Icons.Rounded.CheckCircle, null, tint = ExtSuccess, modifier = Modifier.size(16.dp)) },
                title = "Saved to Downloads",
                detail = job.displayName,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExtActionButton("Show in folder", Icons.Rounded.FolderOpen, primary = true) { onAction(ExternalAudioAction.RevealExported) }
                ExtActionButton("Done") { onAction(ExternalAudioAction.Dismiss) }
            }
        }
        is ExternalAudioJob.Error -> ExtStatusFrame(ExtTone.Danger) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Cancel, null, tint = ExtDanger, modifier = Modifier.padding(top = 1.dp).size(16.dp))
                Text(externalAudioErrorText(job.message), color = HarborColors.Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
            }
            ExtActionButton("Dismiss") { onAction(ExternalAudioAction.Dismiss) }
        }
    }
}

// ---- Chapters (transport/chapter-menu.tsx) ----

@Composable
private fun ColumnScope.ChaptersPopover(state: PlayerState, actions: PlayerActions) {
    val chapters = state.chapters
    // The chapter playing: the last one that starts at or before the position.
    val active = chapters.indexOfLast { it.startMs <= state.positionMs + 250 }
    PopoverFrame("Chapters", chapters.size, onClose = { state.panel = null }) {
        val marks = state.settings.seekBarChapters
        Row(
            Modifier.fillMaxWidth().clickable { actions.updateSettings { it.copy(seekBarChapters = !marks) } }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Show chapter marks on seekbar", color = Muted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            // Harbor's small switch: accent track with the knob on the right when on.
            Box(
                Modifier.size(width = 32.dp, height = 18.dp).clip(RoundedCornerShape(50)).background(if (marks) HarborColors.Accent else PopTrack).padding(3.dp),
                contentAlignment = if (marks) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(12.dp).clip(CircleShape).background(HarborColors.Canvas)) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
        LazyColumn(Modifier.weight(1f, fill = false).padding(8.dp), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(chapters, key = { index, chapter -> "${chapter.startMs}-$index" }) { index, chapter ->
                val current = index == active
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (current) Pop else Color.Transparent)
                        .then(if (current) Modifier.border(1.dp, PopEdge, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable {
                            actions.seekTo(chapter.startMs)
                            state.panel = null
                        }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(16.dp).clip(CircleShape).background(if (current) HarborColors.Accent else PopTrack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${index + 1}", color = if (current) HarborColors.Canvas else Subtle, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        chapter.title ?: "Chapter ${index + 1}",
                        color = if (current) Color.White else Muted,
                        fontSize = 12.5.sp,
                        fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(clock(chapter.startMs), color = Subtle, fontSize = 10.5.sp)
                }
            }
        }
    }
}

@Composable
private fun MenuNote(text: String) {
    Text(text, color = Muted, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp))
}

// ---- Subtitles (subtitle-menu) ----

private enum class SubTab(val label: String) { All("All"), Embedded("Embedded"), External("External") }

@Composable
private fun ColumnScope.SubtitlesPopover(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions) {
    // Harbor PC's "Find more subtitles": the search opens inside the menu, in place of the list.
    var searching by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(SubTab.All) }
    var language by remember { mutableStateOf<String?>(null) }
    // Only your subtitle languages, as Harbor PC lists them (and what's on); every language when
    // none of yours has any.
    val wanted = (listOf(prefs.subLanguage) + state.settings.subtitleFallbacks + state.settings.secondarySubLanguage)
        .filter { it.isNotEmpty() }.map(::languageKey).toSet()
    val choice = state.subChoice
    val allEmbedded = state.embeddedSubs
    val allExternal = state.addonSubs.orEmpty()
    val keepEmbedded: (TrackOption) -> Boolean = { (choice as? SubChoice.Embedded)?.key == it.key || languageKey(it.language ?: "und") in wanted }
    val keepExternal: (Subtitle) -> Boolean = { (choice as? SubChoice.Addon)?.subtitle?.url == it.url || languageKey(it.lang) in wanted }
    val anyMine = wanted.isNotEmpty() && (allEmbedded.any { languageKey(it.language ?: "und") in wanted } || allExternal.any { languageKey(it.lang) in wanted })
    val embedded = if (anyMine) allEmbedded.filter(keepEmbedded) else allEmbedded
    val external = if (anyMine) allExternal.filter(keepExternal) else allExternal
    val total = embedded.size + external.size

    // Languages, the most subtitles first, with their counts.
    val languages = remember(embedded, external) {
        (embedded.map { it.language ?: "und" } + external.map { it.lang })
            .groupingBy { languageKey(it) }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
    PopoverFrame(
        "Subtitles",
        total.takeIf { it > 0 },
        onClose = { state.panel = null },
        actions = {
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { searching = !searching }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Search, if (searching) "Hide search" else "Find more subtitles", tint = if (searching) Color.White else Muted, modifier = Modifier.size(17.dp))
            }
            if (state.subChoice != SubChoice.Off) SyncMenu(state, actions)
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { state.panel = Panel.SubStyle }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.TextFields, "Subtitle style", tint = Muted, modifier = Modifier.size(17.dp))
            }
        },
    ) {
        Row(Modifier.weight(1f, fill = false)) {
            // Left: on/off and the languages.
            // Wider with large system text, so language names and the heading still fit.
            val leftWidth = 150.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
            Column(Modifier.width(leftWidth).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val on = state.subChoice != SubChoice.Off
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PopRaised)
                        .clickable { if (on) actions.selectSubtitle(SubChoice.Off) }.padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Radio(on)
                    Text(if (on) "On" else "Off", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
                if (languages.isNotEmpty()) {
                    Text("LANGUAGES", color = Subtle, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(languages, key = { it.first }) { (lang, count) ->
                            val picked = language == lang
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (picked) PopRaised else Color.Transparent)
                                    .clickable { language = if (picked) null else lang }.padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LangTag(lang)
                                Text(languageName(lang), color = if (picked) Color.White else Color(0xCCFFFFFF), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("$count", color = Subtle, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x14FFFFFF)))
            // Right: All / Embedded / External, then the list (or, as PC, the search in its place).
            if (searching) SubtitleSearchPanel(state, actions, Modifier.weight(1f))
            else Column(Modifier.weight(1f)) {
                if (state.subSearching) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), color = Subtle, strokeWidth = 1.5.dp)
                    Text("Searching every source for more subtitles…", color = Subtle, fontSize = 11.5.sp)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SubTab.entries.forEach { entry ->
                        val count = when (entry) {
                            SubTab.All -> total
                            SubTab.Embedded -> embedded.size
                            SubTab.External -> external.size
                        }
                        val picked = tab == entry
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(if (picked) PopRaised else Color.Transparent)
                                .clickable { tab = entry }.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(entry.label, color = if (picked) Color.White else Muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            Text("$count", color = Subtle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                val showEmbedded = tab != SubTab.External
                val showExternal = tab != SubTab.Embedded
                val inLanguage: (String?) -> Boolean = { lang -> language == null || languageKey(lang ?: "und") == language }
                // A new tab or language starts the list at its top (Compose would otherwise keep the
                // selected row in place, so the list looked unchanged).
                val listState = rememberLazyListState()
                LaunchedEffect(tab, language) {
                    // The first time, open at the subtitle that's on; a new tab or language starts at the top.
                    val chosenAt = if (tab == SubTab.All && language == null) {
                        val e = embedded.indexOfFirst { (state.subChoice as? SubChoice.Embedded)?.key == it.key }
                        val a = external.indexOfFirst { (state.subChoice as? SubChoice.Addon)?.subtitle?.url == it.url }
                        if (e >= 0) e else if (a >= 0 && state.addonSubs != null) embedded.size + a else 0
                    } else 0
                    listState.scrollToItem(chosenAt)
                }
                LazyColumn(Modifier.padding(horizontal = 8.dp), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    var index = 0
                    if (showEmbedded) {
                        val rows = embedded.filter { inLanguage(it.language) }
                        itemsIndexed(rows, key = { _, it -> "e" + it.key }) { i, track ->
                            TrackRow(
                                title = track.label,
                                meta = listOfNotNull(known(track.language)?.let(::languageName), "Embedded", track.detail).joinToString(" · "),
                                language = known(track.language),
                                selected = (state.subChoice as? SubChoice.Embedded)?.key == track.key,
                                trailing = "${i + 1}",
                            ) { actions.selectSubtitle(SubChoice.Embedded(track.key)) }
                        }
                        index += rows.size
                    }
                    if (showExternal) {
                        val addon = state.addonSubs?.let { external }
                        when {
                            addon == null -> item { MenuNote("Searching your subtitle addons…") }
                            addon.isEmpty() && tab == SubTab.External -> item { MenuNote("Your addons found no subtitles for this.") }
                            else -> {
                                val rows = addon.filter { inLanguage(it.lang) }
                                val start = index
                                itemsIndexed(rows, key = { _, it -> "a" + it.url }) { i, sub ->
                                    TrackRow(
                                        title = subtitleTitle(sub),
                                        meta = listOfNotNull(
                                            languageName(sub.lang), subtitleSource(sub), subtitleFormat(sub),
                                            "Matches this source".takeIf { sub.url in state.matchingSubs },
                                        ).joinToString(" · "),
                                        language = sub.lang,
                                        selected = (state.subChoice as? SubChoice.Addon)?.subtitle?.url == sub.url,
                                        trailing = "${start + i + 1}" + SubtitlePicker.percent(sub, state.videoRelease, state.videoId.split(':').getOrNull(1)?.toIntOrNull(), state.videoId.split(':').getOrNull(2)?.toIntOrNull())
                                            .takeIf { it > 0 && state.videoRelease.isNotBlank() }?.let { "  $it%" }.orEmpty(),
                                    ) { actions.selectSubtitle(SubChoice.Addon(sub)) }
                                }
                            }
                        }
                    }
                    if (state.subLoading) item { MenuNote("Loading subtitle…") }
                }
            }
        }
        // PC's footer: Find more subtitles, or Hide search while it's open.
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        Row(
            Modifier.fillMaxWidth().clickable { searching = !searching }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = Muted, modifier = Modifier.size(14.dp))
            Text(if (searching) "Hide search" else "Find more subtitles", color = Muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!searching && state.subChoice != SubChoice.Off) SyncOffset("Sync Offset", state.subDelayMs, listOf(100, 1000)) { actions.setSubDelay(it) }
    }
}

internal fun languageKey(lang: String): String = iso2(lang)

// ISO 639-2 (and the bibliographic forms addons use) to the two-letter codes.
private val ISO3_TO_2: Map<String, String> by lazy {
    Locale.getISOLanguages().associateBy { runCatching { Locale(it).isO3Language }.getOrDefault(it) } +
        mapOf("fre" to "fr", "ger" to "de", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el", "per" to "fa", "rum" to "ro", "slo" to "sk", "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "geo" to "ka", "ice" to "is", "mac" to "mk", "may" to "ms", "wel" to "cy", "pob" to "pt", "spn" to "es", "fil" to "tl")
}

private fun iso2(lang: String): String {
    val clean = lang.lowercase().substringBefore('-').substringBefore('_')
    return if (clean.length == 3) ISO3_TO_2[clean] ?: clean else clean
}

private fun subtitleTitle(sub: Subtitle): String = app.harbor.android.data.SubtitleNames.title(sub)
private fun subtitleSource(sub: Subtitle): String? = app.harbor.android.data.SubtitleNames.provider(sub)
private fun subtitleFormat(sub: Subtitle): String = app.harbor.android.data.SubtitleNames.format(sub).uppercase()

// ---- Anime4K, speed and sleep (anime4k-menu.tsx) ----

private class MenuChoice(val label: String, val selected: Boolean, val tag: String?, val onClick: () -> Unit)

@Composable
private fun ChoiceMenu(title: String, note: String?, choices: List<MenuChoice>, selectedCheck: Boolean = false, footer: @Composable () -> Unit = {}) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(title.uppercase(), color = Subtle, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, modifier = Modifier.padding(horizontal = 16.dp))
        note?.let { Text(it, color = Muted, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) }
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            items(choices) { choice ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (choice.selected) PopRaised else Color.Transparent)
                        .then(if (choice.selected) Modifier.border(1.dp, PopEdge, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable(onClick = choice.onClick).padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        choice.label,
                        color = if (choice.selected) Color.White else Color(0xCCFFFFFF),
                        fontSize = 14.sp,
                        fontWeight = if (choice.selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    choice.tag?.let { Text(it.uppercase(), color = Subtle, fontSize = 10.sp, letterSpacing = 1.2.sp) }
                    if (selectedCheck && choice.selected) Icon(Icons.Rounded.Check, null, tint = app.harbor.android.ui.HarborColors.Accent,
                        modifier = Modifier.padding(start = 8.dp).size(15.dp))
                }
            }
        }
        footer()
    }
}

@Composable
private fun Anime4KMenu(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions) {
    if (state.settings.smartPicture) { SmartPictureMenu(state, actions); return }
    val current = Anime4K.Mode.entries.firstOrNull { it.name == prefs.anime4kMode }
    ChoiceMenu(
        "Anime4K",
        if (state.anime4kLoading) "Downloading shaders…" else current?.sub ?: "Real-time upscaling and line restoration for anime.",
        listOf(MenuChoice("Off", current == null, "Default") { actions.setAnime4K(null, prefs.anime4kHq) }) +
            Anime4K.Mode.entries.map { mode -> MenuChoice(mode.label, mode == current, null) { actions.setAnime4K(mode.name, prefs.anime4kHq) } },
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(PopRaised),
        ) {
            listOf(false to "Fast", true to "HQ").forEach { (hq, label) ->
                val on = prefs.anime4kHq == hq
                Box(
                    Modifier.weight(1f).fillMaxHeight().padding(3.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (on) Color.White else Color.Transparent)
                        .clickable { actions.setAnime4K(prefs.anime4kMode.ifEmpty { null }, hq) },
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) Color(0xFF121316) else Muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        // Where this device settled on a lighter level for this kind of video, and a way to try again.
        state.anime4kAdjusted?.let { level ->
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    app.harbor.android.i18n.I18n.tr("Running at {level} so it plays smoothly here").replace("{level}", app.harbor.android.i18n.I18n.tr(level)),
                    color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                Text(
                    "Try again", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { actions.retryAnime4KLevel() }.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** PC transport/smart-picture-menu.tsx: summary comes from the applied plan, never filenames. */
@Composable
private fun SmartPictureMenu(state: PlayerState, actions: PlayerActions) {
    val summary = when {
        state.anime4kLoading -> app.harbor.android.i18n.I18n.tr("Downloading the shader files...")
        state.smartError != null -> state.smartError.orEmpty()
        state.smartOffHere -> app.harbor.android.i18n.I18n.tr("Off")
        state.settings.mpvQuality == "performance" || app.harbor.android.perf.Perf.playerLowEnd && state.smartPlan == null ->
            app.harbor.android.i18n.I18n.tr("Resting: the mpv profile is set to Smooth on weak PCs.")
        else -> state.smartPlan?.summary() ?: app.harbor.android.i18n.I18n.tr("Waiting for the video's size")
    }
    ChoiceMenu(app.harbor.android.i18n.I18n.tr("Smart picture") + " · A", summary, listOf(
        MenuChoice("Auto", !state.smartOffHere, "Alt+A") { actions.setSmartPictureAuto(true) },
        MenuChoice("Off", state.smartOffHere, "Shift+A") { actions.setSmartPictureAuto(false) },
    ), selectedCheck = true) {
        Text("Switch Smart picture off in Settings, Shaders to choose shaders yourself.", color = Muted, fontSize = 11.5.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        Text(app.harbor.android.i18n.I18n.tr("Playback stats") + " · I", color = Color.White, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().clickable { actions.toggleStats() }.padding(12.dp))
    }
}

// ---- Sources (stream-switcher.tsx) ----

@Composable
private fun SourcesSwitcher(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    val sources = state.sources
    var filtersOpen by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Map<Facet, String>>(emptyMap()) }
    // Reading every source's text is slow: off the main thread, and the button shows once it is done.
    val valuesOf by androidx.compose.runtime.produceState<Map<app.harbor.android.data.RankedStream, Map<Facet, String?>>>(emptyMap(), sources) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { java.util.IdentityHashMap<app.harbor.android.data.RankedStream, Map<Facet, String?>>().apply { sources.orEmpty().forEach { put(it, facetValues(it.stream)) } } }
    }
    val rows = remember(sources, valuesOf, chosen) { facetRows(sources.orEmpty(), valuesOf, chosen).filter { it.options.size >= 2 || it.value != null } }
    val listed = remember(sources, valuesOf, chosen) { sources.orEmpty().indices.filter { i -> chosen.all { (facet, value) -> valuesOf[sources!![i]]?.get(facet) == value } } }
    // TV: the remote starts on the first source that can be picked (Close, until the list is in).
    val closeFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    val playingNow = sources?.indexOfFirst { it.stream.url != null && it.stream.url == state.currentUrl }?.takeIf { it >= 0 }
        ?: sources?.indexOfFirst { state.currentStreamKey != null && Playback.streamKey(it.stream) == state.currentStreamKey } ?: -1
    val firstPick = sources?.indices?.firstOrNull { it != playingNow } ?: -1
    var firstFocused by remember { mutableStateOf(false) }
    var closeHasFocus by remember { mutableStateOf(false) }
    // Retried for a moment: the rows may not be laid out on the first frame, and a request then fails quietly.
    if (state.tv) LaunchedEffect(sources == null, firstPick) {
        repeat(20) {
            if (if (firstPick >= 0) firstFocused else closeHasFocus) return@LaunchedEffect
            runCatching { (if (firstPick >= 0) firstFocus else closeFocus).requestFocus() }
            kotlinx.coroutines.delay(50)
        }
    }
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp)).background(PlayerMenuColors.back(Color(0xFF1A1B1E))).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(20.dp))
            .then(if (state.tv) Modifier.focusProperties { canFocus = false } else Modifier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        val closeSource = remember { MutableInteractionSource() }
        val closeFocused by closeSource.collectIsFocusedAsState()
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(SwitcherButton), contentAlignment = Alignment.Center) {
                if (sources == null) CircularProgressIndicator(Modifier.size(18.dp), color = Muted, strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, null, tint = Muted, modifier = Modifier.size(19.dp))
            }
            Text(
                when {
                    sources == null -> "Loading sources…"
                    sources.isEmpty() -> "No other sources"
                    chosen.isNotEmpty() -> app.harbor.android.ui.heroText("{n} of {total} sources", "n" to "${listed.size}", "total" to "${sources.size}")
                    else -> "${sources.size} sources"
                },
                color = Color(0xE6FFFFFF),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).padding(start = 14.dp),
            )
            if (rows.isNotEmpty()) {
                val filterSource = remember { MutableInteractionSource() }
                val filterFocused by filterSource.collectIsFocusedAsState()
                val on = filtersOpen || chosen.isNotEmpty()
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(if (filterFocused) Color.White else if (on) Color(0x33F0A35E) else SwitcherButton)
                        .clickable(interactionSource = filterSource, indication = null) { filtersOpen = !filtersOpen },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Tune, "Filters", tint = if (filterFocused) Color(0xFF121316) else if (on) HarborColors.Accent else Muted, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(8.dp))
            }
            Box(
                Modifier.size(40.dp).focusRequester(closeFocus).onFocusChanged { closeHasFocus = it.isFocused }.clip(RoundedCornerShape(10.dp)).background(if (closeFocused) Color.White else SwitcherButton)
                    .clickable(interactionSource = closeSource, indication = null) { state.panel = null },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Close", tint = if (closeFocused) Color(0xFF121316) else Muted, modifier = Modifier.size(18.dp)) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        if (sources != null) {
            if (filtersOpen && rows.isNotEmpty()) {
                SourceFacets(rows, chosen.isNotEmpty(), onClear = { chosen = emptyMap() }) { facet, value -> chosen = if (value == null) chosen - facet else chosen + (facet to value) }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
            }
            // One row is the one playing: the same link, else the first with the same name.
            val playing = playingNow
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(listed) { index ->
                    val source = sources[index]
                    val stream = source.stream
                    val current = index == playing
                    val rowSource = remember { MutableInteractionSource() }
                    val rowFocused by rowSource.collectIsFocusedAsState()
                    Row(
                        Modifier.fillMaxWidth().then(if (index == firstPick) Modifier.focusRequester(firstFocus).onFocusChanged { firstFocused = it.isFocused } else Modifier)
                            .background(if (rowFocused) Color(0x2EFFFFFF) else if (current) Color(0x1AF0A35E) else Color.Transparent)
                            .then(if (rowFocused) Modifier.border(2.dp, Color.White) else Modifier)
                            .drawBehind { if (current) drawRect(HarborColors.Accent, size = size.copy(width = 3.dp.toPx())) }
                            .clickable(enabled = !current, interactionSource = rowSource, indication = if (state.tv) null else androidx.compose.foundation.LocalIndication.current) { actions.playSource(source) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(SwitcherButton), contentAlignment = Alignment.Center) {
                            source.addon.manifest.let { app.harbor.android.ui.AddonIcon(it.id, it.name, it.logo, 30.dp, tile = false) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                (stream.name ?: source.addon.manifest.name).replace('\n', ' '),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(stream.text.replace('\n', ' '), color = Color(0xB3FFFFFF), fontSize = 13.sp, lineHeight = 19.sp, maxLines = if (app.harbor.android.ui.HarborDisplay.settings.pickerFullDescription) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (current) {
                                Text(
                                    "NOW PLAYING",
                                    color = HarborColors.Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x33F0A35E)).padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Ranking.badges(stream).take(3).forEachIndexed { i, badge ->
                                        Text(
                                            badge,
                                            color = Color.White,
                                            fontSize = if (i == 0 && (badge == "4K" || badge.endsWith("p"))) 18.sp else 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(Color(0x0DFFFFFF)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.tv) "Press OK on a source to switch to it" else "Tap any source to swap in place", color = Subtle, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        }
    }
}

/** The source list's filters: one line per question, its choices with how many sources each leaves. */
@Composable
private fun SourceFacets(rows: List<FacetRow>, active: Boolean, onClear: () -> Unit, onPick: (Facet, String?) -> Unit) {
    @Composable
    fun Chip(label: String, count: Int?, on: Boolean, onClick: () -> Unit) {
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else SwitcherButton)
                .then(if (focused) Modifier.border(2.dp, HarborColors.Accent, RoundedCornerShape(50)) else Modifier)
                .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, color = if (on) Color(0xFF121316) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            count?.let { Text("$it", color = if (on) Color(0xA6121316) else Subtle, fontSize = 12.sp) }
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.facet.label, color = Subtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(92.dp))
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.options.forEach { (value, count) -> Chip(value, count, value == row.value) { onPick(row.facet, value.takeIf { it != row.value }) } }
                }
            }
        }
        if (active) Chip("Clear filters", null, false, onClear)
    }
}

// ---------------- X-Ray ----------------

private enum class XrayTab(val label: String) { Cast("Cast"), Crew("Crew"), About("About") }

/**
 * Harbor's X-Ray browser (components/player/xray): the cast with their photos and characters,
 * the crew, and the facts. Harbor also names who is on screen with a face model; that part
 * stays on the desktop.
 */
@Composable
private fun ColumnScope.XrayPanel(state: PlayerState) {
    val details = state.xray
    var tab by remember { mutableStateOf(XrayTab.Cast) }
    PopoverFrame("X-Ray", details?.cast?.size?.takeIf { it > 0 }, onClose = { state.panel = null }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            XrayTab.entries.forEach { t ->
                val on = t == tab
                Text(
                    t.label,
                    color = if (on) Color(0xFF121316) else Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else PopRaised)
                        .clickable { tab = t }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        if (details == null) {
            Text("Reading the cast…", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            return@PopoverFrame
        }
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp)) {
            when (tab) {
                XrayTab.Cast -> {
                    if (details.cast.isEmpty()) item { Text("No cast information for this title.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(6.dp)) }
                    items(details.cast.chunked(3)) { rowPeople ->
                        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowPeople.forEach { person ->
                                Column(Modifier.weight(1f)) {
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(10.dp)).background(PopRaised),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (person.photo != null) AsyncImage(person.photo, person.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        else Text(person.name.take(1), color = Muted, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    NameText(person.name, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                                    person.character?.let { Text(it, color = Subtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                            repeat(3 - rowPeople.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                XrayTab.Crew -> {
                    val crew = listOf(
                        "Directed by" to details.directors, "Written by" to details.writers, "Produced by" to details.producers,
                        "Cinematography" to details.cinematography, "Music" to details.music, "Editing" to details.editors,
                        "Studio" to details.studios, "Network" to details.networks,
                    ).filter { it.second.isNotEmpty() }
                    if (crew.isEmpty()) item { Text("No crew information for this title.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(6.dp)) }
                    items(crew) { (label, names) -> XrayFact(label, names.take(6).joinToString(", ")) }
                }
                XrayTab.About -> {
                    (details.overview ?: state.xrayOverview)?.let { item { Text(it, color = Color.White, fontSize = 13.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(vertical = 6.dp)) } }
                    val facts = listOfNotNull(
                        details.genres.takeIf { it.isNotEmpty() }?.let { "Genres" to it.joinToString(", ") },
                        details.firstAired?.let { "Released" to it },
                        details.runtimeMinutes?.let { "Runtime" to "$it min" },
                        details.originalLanguage?.let { "Language" to it },
                        details.countries.takeIf { it.isNotEmpty() }?.let { "Country" to it.joinToString(", ") },
                        details.originalTitle?.let { "Original title" to it },
                        details.voteAverage?.takeIf { details.voteCount > 0 }?.let { "Rating" to "%.1f".format(it) },
                    )
                    items(facts) { (label, value) -> XrayFact(label, value) }
                }
            }
        }
    }
}

@Composable
private fun XrayFact(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(label.uppercase(), color = Subtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        Text(value, color = Color.White, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------- Subtitle sync (Harbor's subtitle-menu/sync-control.tsx, sub-sync-bar.tsx) ----------------

/** The "Sync ▾" button in the subtitle menu: live sync, the manual offset bar, and a frame-rate fix. */
@Composable
private fun SyncMenu(state: PlayerState, actions: PlayerActions) {
    var open by remember { mutableStateOf(false) }
    val offset = state.subDelayMs
    Box {
        Row(
            Modifier.height(32.dp).clip(RoundedCornerShape(6.dp)).clickable { open = !open }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Sync", color = if (open) Color.White else Muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.size(15.dp))
            if (offset != 0L || state.subTimeScale != 1.0) Box(Modifier.size(6.dp).clip(CircleShape).background(HarborColors.Accent))
        }
        androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }, containerColor = PopRaised, modifier = Modifier.width(240.dp)) {
            if (state.settings.subtitleAutoSync) SyncItem("Auto sync", "Audio") { open = false; actions.startAutoSync() }
            SyncItem("Live sync", "Guided") { open = false; actions.startLiveSync() }
            SyncItem("Manual offset", if (offset != 0L) "%+.1f".format(Locale.US, offset / 1000f) else null) {
                open = false
                state.panel = null
                state.syncBarOpen = true
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
            Text("FRAME RATE", color = Subtle, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 4.dp))
            listOf(1.0 to "As made", 25.0 / 23.976 to "23.976 → 25", 23.976 / 25.0 to "25 → 23.976", 25.0 / 24.0 to "24 → 25", 24.0 / 25.0 to "25 → 24").forEach { (scale, label) ->
                SyncItem(label, if (kotlin.math.abs(state.subTimeScale - scale) < 0.0001) "✓" else null) { open = false; actions.setSubTimeScale(scale) }
            }
        }
    }
}

@Composable
private fun SyncItem(label: String, trailing: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
        trailing?.let { Text(it, color = if (it == "Guided" || it == "Audio") Subtle else HarborColors.Accent, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace) }
    }
}

/**
 * Harbor's SubSyncBar: drops from the top while you watch, so you nudge the subtitles
 * and see the result at once; closes itself after 12 idle seconds.
 */
@Composable
internal fun SubSyncBar(state: PlayerState, actions: PlayerActions) {
    if (!state.syncBarOpen) return
    var touched by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(touched) { kotlinx.coroutines.delay(12_000); state.syncBarOpen = false }
    val offset = state.subDelayMs
    fun nudge(ms: Long) { touched = System.currentTimeMillis(); actions.setSubDelay(offset + ms) }
    Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Pop).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.ClosedCaption, null, tint = Muted, modifier = Modifier.size(18.dp))
            listOf(-1000L to "−1s", -100L to "−0.1").forEach { (ms, label) -> SyncChip(label) { nudge(ms) } }
            Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("%+.2fs".format(Locale.US, offset / 1000f), color = if (offset != 0L) HarborColors.Accent else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text(if (offset > 0) "later" else if (offset < 0) "earlier" else "in sync", color = Subtle, fontSize = 10.5.sp)
            }
            listOf(100L to "+0.1", 1000L to "+1s").forEach { (ms, label) -> SyncChip(label) { nudge(ms) } }
            if (offset != 0L) SyncChip("Reset") { touched = System.currentTimeMillis(); actions.setSubDelay(0) }
            SyncChip("Done") { state.syncBarOpen = false }
        }
    }
}

/** Auto sync by audio while it listens, with a way to stop it. */
@Composable
internal fun AutoSyncPill(state: PlayerState, actions: PlayerActions) {
    val text = state.autoSync ?: return
    Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Pop).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
            Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            SyncChip("Cancel") { actions.cancelAutoSync() }
        }
    }
}

@Composable
private fun SyncChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(PopRaised).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

