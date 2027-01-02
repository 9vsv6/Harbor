package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.glass
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Repository
import app.harbor.android.data.iptv.EpgProgram
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.CategorySidebar
import app.harbor.android.ui.live.ChannelGrid
import app.harbor.android.ui.live.ChannelLogo
import app.harbor.android.ui.live.EmptyNote
import app.harbor.android.ui.live.FAVORITES
import app.harbor.android.ui.live.GuidePage
import app.harbor.android.ui.live.LiveBadge
import app.harbor.android.ui.live.LiveMode
import app.harbor.android.ui.live.LiveProgress
import app.harbor.android.ui.live.LiveSkeleton
import app.harbor.android.ui.live.ModeToggle
import app.harbor.android.ui.live.OpenActiveSource
import app.harbor.android.ui.live.SearchBox
import app.harbor.android.ui.live.SourceButton
import app.harbor.android.ui.live.SourcesMenu
import app.harbor.android.ui.live.clockTime
import app.harbor.android.ui.live.count
import app.harbor.android.ui.live.rememberLiveNow
import app.harbor.android.ui.live.rememberShown
import app.harbor.android.ui.live.timeLeft
import app.harbor.android.ui.live.trf
import app.harbor.android.ui.tv.TvInsets
import app.harbor.android.ui.tv.TvLivePage
import app.harbor.android.ui.tv.withUnit
import kotlinx.coroutines.delay
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.solid

interface LivePlayerActions {
    fun tune(channel: IptvChannel, replay: EpgProgram? = null)
    fun previous()
    fun togglePlay()
    fun goLive()
    fun retry()
    fun browse()
    fun favorite()
    fun nextFit()
    fun selectAudio(key: String)
    fun selectText(key: String?)
    fun pip()
    fun wake()
    fun close()
}

private const val HIDE_AFTER_MS = 4_000L

/** Harbor PC's live player: the channel and what's on, TV Guide, and no seek bar, for phones, tablets and TV. */
@Composable
internal fun LivePlayerUi(state: LivePlayerState, repository: Repository, actions: LivePlayerActions) {
    val prefs by repository.playerPrefs.collectAsState()
    LaunchedEffect(state.controls, state.touchedAt, state.playing, state.menu) {
        if (!state.controls || !state.playing || state.menu != null) return@LaunchedEffect
        delay(HIDE_AFTER_MS)
        state.controls = false
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { if (!state.failed) actions.nextFit() }) {
                if (state.menu != null) state.menu = null else if (state.controls) state.controls = false else actions.wake()
            }
        })
        SubtitleLayer(state.subtitles, prefs)
        if (state.inPip) return@Box
        if (state.buffering && !state.failed && !state.browsing) CircularProgressIndicator(Modifier.align(Alignment.Center).size(46.dp), color = Color.White, strokeWidth = 3.dp)
        AnimatedVisibility(state.controls && !state.browsing && !state.failed, enter = fadeIn(), exit = fadeOut()) { Controls(state, actions) }
        if (state.failed && !state.browsing) Failed(state, actions)
        if (state.browsing) Browser(state, actions)
    }
}

@Composable
private fun Controls(state: LivePlayerState, actions: LivePlayerActions) {
    val context = LocalContext.current
    val channel = state.channel ?: return
    val guide by LiveTv.guide.collectAsState()
    val favorites by LiveTv.store.favorites.collectAsState()
    val now by rememberLiveNow(10_000)
    val on = state.replay ?: guide.now(channel, now).current
    val next = if (state.replay == null) guide.now(channel, now).next else null
    val edge = if (state.tv) TvInsets.Gutter else 20.dp
    val main = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(start = edge, end = edge, top = if (state.tv) TvInsets.SafeY else 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.tv) Tool(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = actions::close)
            Box(Modifier.size(64.dp, 42.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)), contentAlignment = Alignment.Center) { ChannelLogo(channel.logo, Modifier.fillMaxSize().padding(6.dp), 20.dp) }
            Column(Modifier.weight(1f)) {
                NameText(channel.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                channel.group?.let { Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (!state.tv) Tool(Icons.Rounded.PictureInPictureAlt, "Picture in picture", onClick = actions::pip)
        }
        if (!state.tv && !state.buffering) Box(
            Modifier.align(Alignment.Center).size(70.dp).glassWindow(CircleShape, Color(0x66000000)).clickable(onClick = actions::togglePlay), contentAlignment = Alignment.Center,
        ) { Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, I18n.tr(if (state.playing) "Pause" else "Play"), tint = Color.White, modifier = Modifier.size(42.dp)) }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(start = edge, end = edge, bottom = if (state.tv) TvInsets.SafeY else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.menu?.let { TrackMenu(it, state, actions, Modifier.align(Alignment.End)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.replay == null) LiveBadge() else Text(
                    "Replay", color = if (HarborGlass.on) HarborColors.OnSolid else Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.solid(RoundedCornerShape(6.dp), if (HarborGlass.on) HarborColors.Solid else Color.White).padding(horizontal = 9.dp, vertical = 3.dp),
                )
                if (on != null) Text(
                    listOfNotNull(clockTime(context, on.startMs) + " – " + clockTime(context, on.endMs), if (state.replay == null) timeLeft(on.endMs, now) else null).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1,
                )
            }
            Text(on?.title ?: channel.name, color = Color.White, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (next != null) Text(
                trf("Next {time}", "time" to clockTime(context, next.startMs)) + " · " + next.title, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (on != null && state.replay == null) LiveProgress((now - on.startMs).toFloat() / (on.endMs - on.startMs), track = Color.White.copy(alpha = 0.22f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.tv) Tool(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.playing) "Pause" else "Play", onClick = actions::togglePlay)
                Labelled(Icons.Outlined.CalendarViewDay, "TV Guide", Modifier.focusRequester(main), actions::browse)
                if (state.canGoBack) Tool(Icons.Rounded.Undo, "Previous channel", onClick = actions::previous)
                if (state.replay != null) Labelled(null, "Go live", Modifier, actions::goLive)
                Box(Modifier.weight(1f))
                val favorite = channel.id in favorites
                Tool(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favorite) "Remove from favorites" else "Add to favorites", tint = if (favorite) HarborColors.Accent else Color.White, onClick = actions::favorite)
                if (state.text.isNotEmpty()) Tool(Icons.Outlined.ClosedCaption, "Subtitles") { state.menu = if (state.menu == LiveMenu.Subtitles) null else LiveMenu.Subtitles }
                if (state.audio.size > 1) Tool(Icons.Outlined.GraphicEq, "Audio") { state.menu = if (state.menu == LiveMenu.Audio) null else LiveMenu.Audio }
                Tool(Icons.Rounded.AspectRatio, state.fit.label, onClick = actions::nextFit)
            }
        }
    }
    if (state.tv) LaunchedEffect(Unit) { runCatching { main.requestFocus() } }
}

@Composable
private fun Tool(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (focused) Color.White else Color.Transparent).clickable(source, null, onClick = onClick), contentAlignment = Alignment.Center,
    ) { Icon(icon, I18n.tr(label), tint = if (focused) Color.Black else tint.copy(alpha = 0.9f), modifier = Modifier.size(24.dp)) }
}

@Composable
private fun Labelled(icon: ImageVector?, label: String, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier.height(42.dp).clip(CircleShape).background(if (focused) Color.White else Color(0x33FFFFFF)).clickable(source, null, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.let { Icon(it, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(19.dp)) }
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun TrackMenu(menu: LiveMenu, state: LivePlayerState, actions: LivePlayerActions, modifier: Modifier) {
    val first = remember { FocusRequester() }
    val tracks = if (menu == LiveMenu.Audio) state.audio else state.text
    LazyColumn(modifier.width(280.dp).heightIn(max = 220.dp).glassWindow(RoundedCornerShape(14.dp), PlayerMenuColors.Surface.copy(alpha = 0.949f)).padding(6.dp)) {
        if (menu == LiveMenu.Subtitles) item { TrackRow("Off", tracks.none { it.selected }, Modifier.focusRequester(first)) { actions.selectText(null) } }
        items(tracks.size) { i ->
            val t = tracks[i]
            TrackRow(t.label, t.selected, if (menu == LiveMenu.Audio && i == 0) Modifier.focusRequester(first) else Modifier) { if (menu == LiveMenu.Audio) actions.selectAudio(t.key) else actions.selectText(t.key) }
        }
    }
    if (state.tv) LaunchedEffect(menu) { runCatching { first.requestFocus() } }
}

@Composable
private fun TrackRow(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier.fillMaxWidth().solid(RoundedCornerShape(9.dp), if (focused) HarborColors.Solid else Color.Transparent).clickable(source, null, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (focused) HarborColors.OnSolid else HarborColors.Tint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Rounded.Check, null, tint = if (focused) HarborColors.OnSolid else HarborColors.Accent, modifier = Modifier.size(17.dp))
    }
}

/** PC's page for a channel that won't play. */
@Composable
private fun Failed(state: LivePlayerState, actions: LivePlayerActions) {
    val first = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().background(Color(0xD9000000)).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Text(if (state.reason != null) "Can't play this channel" else "This channel isn't responding", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        NameText(state.channel?.name.orEmpty(), color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            state.reason ?: "It looks offline right now. Free playlists often include channels that have gone dark, so another one is usually a click away.",
            color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp),
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Labelled(null, "Back", Modifier, actions::close)
            Labelled(null, "Try again", Modifier, actions::retry)
            Labelled(null, "Browse channels", Modifier.focusRequester(first), actions::browse)
        }
    }
    if (state.tv) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** The channels over the picture, opening on the category this one is in. */
@Composable
private fun Browser(state: LivePlayerState, actions: LivePlayerActions) {
    val playing = state.channel
    if (state.tv) {
        Box(Modifier.fillMaxSize().background(HarborColors.Rail.copy(alpha = 0.98f))) { withUnit { TvLivePage(playing?.id, TvInsets.SafeY) { actions.tune(it) } } }
        return
    }
    OpenActiveSource()
    val store = LiveTv.store
    val lineup by LiveTv.lineup.collectAsState()
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    val now = rememberLiveNow()
    var group by remember(activeId) { mutableStateOf(playing?.group?.takeIf { it in lineup.groups } ?: if (store.favorites.value.isNotEmpty()) FAVORITES else null) }
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(LiveMode.Guide) }
    var picking by remember { mutableStateOf(false) }
    val shown by rememberShown(lineup, group, query, mode == LiveMode.Guide)
    Column(Modifier.fillMaxSize().glassWindow(androidx.compose.ui.graphics.RectangleShape, HarborColors.Canvas.copy(alpha = 0.961f)).pointerInput(Unit) { detectTapGestures {} }.windowInsetsPadding(WindowInsets.displayCutout)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.height(44.dp).glass(CircleShape, HarborColors.Raised).clickable { state.browsing = false; actions.wake() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Close, null, tint = HarborColors.Ink, modifier = Modifier.size(17.dp))
                Text("Close", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.widthIn(max = 190.dp)) {
                SourceButton(sources.firstOrNull { it.id == activeId }?.name.orEmpty(), null, Modifier) { picking = true }
                SourcesMenu(picking, lineup.channels.size.takeIf { it > 0 }) { picking = false }
            }
            SearchBox(query, trf("Search {n} channels", "n" to count(lineup.channels.size)), Modifier.weight(1f)) { query = it }
            ModeToggle(mode, labels = false, modes = listOf(LiveMode.Grid, LiveMode.Guide)) { mode = it }
        }
        Row(Modifier.fillMaxWidth().weight(1f)) {
            CategorySidebar(lineup, group) { group = it }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val channels = shown
                val key = "$activeId|$group|${query.trim()}"
                when {
                    channels == null -> LiveSkeleton(mode)
                    channels.isEmpty() -> EmptyNote("No channels match", "Try a different search or category.", "Show all channels") { group = null; query = "" }
                    mode == LiveMode.Grid -> ChannelGrid(lineup, channels, now, wide = false, showTop = false, resetKey = key) { actions.tune(it) }
                    else -> GuidePage(channels, now, wide = app.harbor.android.ui.tabletLayout(), resetKey = key, current = playing?.id, onPlay = { actions.tune(it) }) { ch, program -> actions.tune(ch, program) }
                }
            }
        }
    }
}
