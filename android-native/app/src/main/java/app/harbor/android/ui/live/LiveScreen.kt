package app.harbor.android.ui.live

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarViewDay
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveLineup
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.PlaylistKind
import app.harbor.android.data.radio.Radio
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.player.LivePlayerActivity
import app.harbor.android.player.RadioPlayer
import app.harbor.android.ui.LocalBarInset
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.PhoneSectionBarHeight
import app.harbor.android.ui.PhoneTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The star's place in the category list (PC's FAVORITES_GROUP_KEY). */
internal const val FAVORITES = "\u0000favorites"

internal enum class LiveMode(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Outlined.Home), Grid("Grid", Icons.Outlined.GridView), Guide("Guide", Icons.Outlined.CalendarViewDay), Radio("Radio", Icons.Outlined.Radio)
}

/** The channels of one category, or the ones a search finds (use-channel-pipeline.ts). */
@Composable
internal fun rememberShown(lineup: LiveLineup, group: String?, query: String, guide: Boolean): State<List<IptvChannel>?> {
    val favorites by LiveTv.store.favorites.collectAsState()
    val mine = if (group == FAVORITES) favorites else null
    return produceState<List<IptvChannel>?>(null, lineup, group, query.trim(), guide, mine) {
        // A letter at a time over fifty thousand channels: only the last one is searched.
        if (query.isNotBlank() && value != null) delay(180)
        value = withContext(Dispatchers.Default) {
            val base = when (group) {
                null -> if (guide && query.isBlank()) IptvLogic.promoteTopNetworks(lineup.channels, LiveTv.region) else lineup.channels
                FAVORITES -> LiveTv.favoriteChannels(lineup, favorites)
                else -> lineup.channels.filter { it.group == group }
            }
            if (query.isBlank()) base else IptvLogic.search(base, query.trim())
        }
    }
}

/** Harbor PC's Live TV page (views/live.tsx) for phones and tablets. */
@Composable
fun LiveScreen(wide: Boolean) {
    val context = LocalContext.current
    val store = LiveTv.store
    val ready by store.ready.collectAsState()
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    val top = if (wide) 0.dp else PhoneSectionBarHeight
    val radio by RadioPlayer.now.collectAsState()
    val prefs = remember { context.getSharedPreferences("live-page", android.content.Context.MODE_PRIVATE) }
    var mode by rememberSaveable { mutableStateOf(LiveMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: LiveMode.Home) }
    val setMode = { m: LiveMode -> mode = m; prefs.edit().putString("mode", m.name).apply() }
    val inset = LocalBarInset.current

    Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        // The pages end above the radio's bar while a station is on.
        CompositionLocalProvider(LocalBarInset provides if (radio != null) inset + RadioBarHeight + 12.dp else inset) {
            when {
                !ready -> {}
                sources.isEmpty() && mode != LiveMode.Radio -> LiveStart(top) { setMode(LiveMode.Radio) }
                else -> {
                    OpenActiveSource()
                    Content(wide, mode, setMode) { ch ->
                        if (Radio.isRadio(ch)) RadioPlayer.play(context, Radio.station(ch), listOf(Radio.station(ch))) else LivePlayerActivity.play(context, activeId ?: "", ch)
                    }
                }
            }
        }
        radio?.let { RadioBar(it, Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).padding(horizontal = 16.dp).padding(bottom = inset + 8.dp)) }
        if (!wide) PhoneTopBar(solid = false)
    }
}

/** Opens the playlist that's picked, or the first one when none is. */
@Composable
internal fun OpenActiveSource() {
    val store = LiveTv.store
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    LaunchedEffect(activeId, sources) {
        val source = sources.firstOrNull { it.id == activeId && it.kind != PlaylistKind.Epg }
        if (source != null) LiveTv.open(source)
        else sources.firstOrNull { it.kind != PlaylistKind.Epg }?.let { store.setActive(it.id) }
    }
}

@Composable
private fun Content(wide: Boolean, mode: LiveMode, setMode: (LiveMode) -> Unit, onPlay: (IptvChannel) -> Unit) {
    val context = LocalContext.current
    val store = LiveTv.store
    val lineup by LiveTv.lineup.collectAsState()
    val status by LiveTv.status.collectAsState()
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    val favorites by store.favorites.collectAsState()
    var station by rememberSaveable { mutableStateOf("") }
    val firstGroup = { if (favorites.values.any { it.sourceId == activeId }) FAVORITES else null }
    var group by rememberSaveable(activeId) { mutableStateOf(firstGroup()) }
    var query by rememberSaveable(activeId) { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val now = rememberLiveNow()
    // Back leads to this page's own Home first, as on PC.
    BackHandler(mode != LiveMode.Home || query.isNotEmpty()) {
        setMode(LiveMode.Home)
        query = ""
        station = ""
        group = firstGroup()
    }

    val source = sources.firstOrNull { it.id == activeId }
    val sourceButton = @Composable { modifier: Modifier ->
        if (mode == LiveMode.Radio) AddStationButton(modifier) else SourceButton(source?.name ?: I18n.tr("No playlist"), lineup.channels.size.takeIf { it > 0 }, modifier) { picking = true }
    }
    val search = @Composable { modifier: Modifier ->
        if (mode == LiveMode.Radio) SearchBox(station, I18n.tr("Search stations"), modifier) { station = it }
        else SearchBox(query, if (!wide || lineup.channels.isEmpty()) I18n.tr("Search channels") else trf("Search {n} channels", "n" to count(lineup.channels.size)), modifier) {
            query = it
            if (it.isNotEmpty() && mode == LiveMode.Home) setMode(LiveMode.Grid)
        }
    }
    val refresh = @Composable { if (mode != LiveMode.Radio) RefreshButton(status.loading) { source?.let { LiveTv.open(it, force = true) } } }
    val sideways = app.harbor.android.ui.phoneSideways()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // A tablet held upright: four named tabs leave no room for the search beside them, so they go under it.
        val narrow = wide && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 1000
        if (narrow) Column(
            Modifier.padding(top = 8.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                sourceButton(Modifier.widthIn(max = 260.dp))
                search(Modifier.weight(1f))
                refresh()
            }
            ModeToggle(mode, labels = true, fill = true, onPick = setMode)
        } else if (wide || sideways) Row(
            Modifier.padding(top = if (sideways) PhoneSectionBarHeight else 8.dp).fillMaxWidth().padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            sourceButton(Modifier.widthIn(max = 260.dp))
            search(Modifier.weight(1f))
            refresh()
            ModeToggle(mode, labels = wide, onPick = setMode)
        } else {
            // The playlist sits at the left of the bar, clear of Search and your picture on the right.
            Box(Modifier.fillMaxWidth().height(PhoneSectionBarHeight).padding(start = 16.dp, end = 120.dp), contentAlignment = Alignment.CenterStart) { sourceButton(Modifier) }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                search(Modifier.weight(1f))
                refresh()
                ModeToggle(mode, labels = false, onPick = setMode)
            }
        }
        val shown by rememberShown(lineup, group, query, mode == LiveMode.Guide)
        val error = status.error
        when {
            mode == LiveMode.Radio -> RadioPage(lineup, station, wide)
            source == null || source.kind == PlaylistKind.Epg -> EmptyNote("No playlist yet", "Add a playlist to see its channels here.", "Add a playlist") { picking = true }
            lineup.channels.isEmpty() && error != null -> ErrorBlock(error) { LiveTv.open(source, force = true) }
            lineup.channels.isEmpty() && (status.loading || lineup.sourceId != source.id) -> LiveSkeleton(mode)
            lineup.channels.isEmpty() -> EmptyNote("No channels here", "This playlist came back without any live channels.", "Try again") { LiveTv.open(source, force = true) }
            mode == LiveMode.Home -> LiveHomePage(lineup, now, wide, onPlay) { group = it; setMode(LiveMode.Grid) }
            else -> Row(Modifier.fillMaxSize()) {
                if (wide) CategorySidebar(lineup, group) { group = it }
                Column(Modifier.weight(1f)) {
                    if (!wide) CategoryChips(lineup, group) { group = it }
                    val channels = shown
                    val key = "$activeId|$group|${query.trim()}"
                    when {
                        channels == null -> LiveSkeleton(mode)
                        channels.isEmpty() -> EmptyNote(
                            if (group == FAVORITES && query.isBlank()) "No favorites yet" else "No channels match",
                            if (group == FAVORITES && query.isBlank()) "Press the star on any channel to keep it here." else "Try a different search or category.",
                            "Show all channels",
                        ) { query = ""; group = null }
                        mode == LiveMode.Grid -> ChannelGrid(lineup, channels, now, wide, showTop = group == null && query.isBlank(), resetKey = key, onPlay = onPlay)
                        else -> GuidePage(channels, now, wide, resetKey = key, current = null, onPlay = onPlay) { ch, program ->
                            LivePlayerActivity.play(context, activeId ?: "", ch, program)
                        }
                    }
                }
            }
        }
    }
    if (picking) SourcesSheet { picking = false }
}

@Composable
internal fun SourceButton(name: String, channels: Int?, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(LiveRed))
        Text(name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        channels?.let {
            Text(
                count(it), color = HarborColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun SearchBox(query: String, hint: String, modifier: Modifier, onChange: (String) -> Unit) {
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp))
        HTextField(
            query, onChange, Modifier.weight(1f), singleLine = true,
            label = { Text(hint, color = HarborColors.InkSubtle, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        if (query.isNotEmpty()) Box(Modifier.size(40.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, I18n.tr("Clear"), tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun RefreshButton(loading: Boolean, onClick: () -> Unit) {
    if (!loading) return HeaderButton(Icons.Rounded.Refresh, "Refresh playlist", onClick = onClick)
    val turn = rememberInfiniteTransition(label = "refresh").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "turn")
    HeaderButton(Icons.Rounded.Refresh, "Refresh playlist", tint = HarborColors.InkSubtle, spin = { turn.value }) {}
}

/** view-mode-toggle.tsx: Home, Grid, Guide. */
@Composable
internal fun ModeToggle(mode: LiveMode, labels: Boolean, modes: List<LiveMode> = LiveMode.entries, fill: Boolean = false, onPick: (LiveMode) -> Unit) {
    Row(
        (if (fill) Modifier.fillMaxWidth() else Modifier).height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        modes.forEach { m ->
            val on = m == mode
            Row(
                (if (fill) Modifier.weight(1f) else Modifier).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (on) HarborColors.Ink else Color.Transparent).clickable { onPick(m) }
                    .padding(horizontal = if (labels) 12.dp else 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Icon(m.icon, I18n.tr(m.label), tint = if (on) HarborColors.Canvas else HarborColors.InkMuted, modifier = Modifier.size(17.dp))
                if (labels) Text(m.label, color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun EmptyNote(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 72.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(body, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Text(
            action, color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Ink).clickable(onClick = onAction).padding(horizontal = 20.dp, vertical = 11.dp),
        )
    }
}

/** channel-grid.tsx ErrorBlock; [message] has had the sign-in taken out. */
@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated)
                .border(1.dp, LiveRed.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(LiveRed.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = LiveRed, modifier = Modifier.size(20.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Couldn't load this playlist", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(message, color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
                }
            }
            Text(
                "Try again", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(HarborColors.Ink).clickable(onClick = onRetry).padding(horizontal = 16.dp, vertical = 11.dp),
            )
        }
    }
}

@Composable
internal fun LiveSkeleton(mode: LiveMode) {
    val pulse = rememberInfiniteTransition(label = "skeleton").animateFloat(0.3f, 0.65f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "pulse")
    @Composable fun block(modifier: Modifier) = Box(modifier.graphicsLayer { alpha = pulse.value }.clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated))
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (mode) {
            LiveMode.Home -> {
                block(Modifier.fillMaxWidth().height(230.dp))
                repeat(3) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { repeat(3) { block(Modifier.weight(1f).height(110.dp)) } } }
            }
            LiveMode.Grid, LiveMode.Radio -> repeat(5) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { repeat(2) { block(Modifier.weight(1f).height(150.dp)) } } }
            LiveMode.Guide -> repeat(9) { block(Modifier.fillMaxWidth().height(64.dp)) }
        }
    }
}
