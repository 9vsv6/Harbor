package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.ui.HarborColors
import java.util.Locale
import app.harbor.android.ui.theme.solid

/** A line aligned in live sync: its start in the subtitle, and where in the video it was heard. */
data class SyncPoint(val lineMs: Long, val heardAtMs: Long)

/**
 * An open live sync: the subtitle's lines, the points aligned so far, and the timing it started
 * with (closing without Done puts that back).
 */
class LiveSync(val baseDelayMs: Long, val baseScale: Double, val fromVideo: Boolean, val asPlayed: Boolean = false) {
    var lines by mutableStateOf<List<SubtitleFile.Cue>>(emptyList())
    var points by mutableStateOf<List<SyncPoint>>(emptyList())
    val dirty get() = points.isNotEmpty()
}

private val Sheet get() = if (app.harbor.android.perf.Perf.isTv) lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.36f).copy(alpha = 0.949f) else PlayerMenuColors.Surface.copy(alpha = 0.92f)
private val Raised get() = if (app.harbor.android.ui.theme.HarborGlass.on) HarborColors.Raised else PlayerMenuColors.back(lerp(HarborColors.ElevatedSolid, HarborColors.RaisedSolid, 0.54f))
private val Edge get() = HarborColors.Tint.copy(alpha = 0.102f)
private val Muted get() = HarborColors.Tint.copy(alpha = 0.6f)
private val Subtle get() = HarborColors.Tint.copy(alpha = 0.451f)

/**
 * Harbor's live sync (desktop TextSyncOverlay): every line of the subtitle down the right side, the
 * one showing now marked. Play until you hear a line, tap it, Align to now. A second line further on
 * also fixes drift.
 */
@Composable
internal fun LiveSyncPanel(state: PlayerState, actions: PlayerActions) {
    // Keeps the last session through the closing slide.
    var last by remember { mutableStateOf<LiveSync?>(null) }
    state.liveSync?.let { last = it }
    BackHandler(enabled = state.liveSync != null) { actions.closeLiveSync(keep = false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = if (maxWidth < 600.dp) maxWidth else minOf(460.dp, maxWidth * 0.48f)
        AnimatedVisibility(
            visible = state.liveSync != null,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            val session = last ?: return@AnimatedVisibility
            Column(
                Modifier.width(width).fillMaxHeight().glassWindow(androidx.compose.ui.graphics.RectangleShape, Sheet, Edge)
                    // Swallows taps, never the remote's focus.
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .systemBarsPadding(),
            ) {
                PanelBody(session, state, actions)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.PanelBody(session: LiveSync, state: PlayerState, actions: PlayerActions) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Long?>(null) }
    val lines = session.lines

    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Live sync", color = HarborColors.Tint, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (session.dirty) {
            Row(
                Modifier.height(40.dp).clip(RoundedCornerShape(50)).clickable { actions.liveSyncReset() }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.RestartAlt, null, tint = Subtle, modifier = Modifier.size(16.dp))
                Text("Reset", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(6.dp))
        }
        val closeSource = remember { MutableInteractionSource() }
        val closeFocused by closeSource.collectIsFocusedAsState()
        Box(
            Modifier.size(40.dp).solid(CircleShape, if (closeFocused) HarborColors.Solid else Raised)
                .clickable(interactionSource = closeSource, indication = null) { actions.closeLiveSync(keep = false) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, "Close", tint = if (closeFocused) HarborColors.OnSolid else Muted, modifier = Modifier.size(18.dp))
        }
    }
    // Search a line by its words (not on a TV: a remote has no keyboard to type with).
    if (!state.tv) Row(
        Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Raised).border(1.dp, Edge, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = Subtle, modifier = Modifier.size(17.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search a line by its words", color = Subtle, fontSize = 14.sp)
            BasicTextField(
                query, { query = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Tint, fontSize = 14.sp),
                cursorBrush = SolidColor(HarborColors.Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear search", tint = Subtle, modifier = Modifier.size(16.dp).clickable { query = "" })
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Edge))

    // The line showing now, on the subtitle's own clock.
    val subtitleNow = ((state.positionMs - state.subDelayMs) * state.subTimeScale).toLong()
    val activeStart = remember(lines, subtitleNow) {
        val i = lines.indexOfLast { it.startMs <= subtitleNow }
        lines.getOrNull(i)?.takeIf { subtitleNow < it.endMs }?.startMs
    }
    val shown = remember(lines, query) {
        val q = query.trim()
        if (q.isEmpty()) lines else lines.filter { it.text.contains(q, ignoreCase = true) }
    }
    val pointOrder = remember(session.points) { session.points.mapIndexed { i, p -> p.lineMs to i }.toMap() }

    Box(Modifier.weight(1f).fillMaxWidth()) {
        val listState = rememberLazyListState()
        var following by remember { mutableStateOf(true) }
        var programmatic by remember { mutableStateOf(false) }
        // Scrolling by hand stops the list from following playback; "Now" brings it back.
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { if (it && !programmatic) following = false }
        }
        val activeIndex = shown.indexOfFirst { it.startMs == activeStart }
        LaunchedEffect(activeIndex, following, query) {
            if (!following || query.isNotBlank() || activeIndex < 0) return@LaunchedEffect
            val visible = listState.layoutInfo.visibleItemsInfo
            val inView = visible.size > 4 && activeIndex in (visible.first().index + 1)..(visible.last().index - 2)
            if (!inView) {
                // A new line can restart this mid-scroll: the flag must still come down, or the list
                // would keep following and never let you scroll it yourself.
                programmatic = true
                try { listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0)) } finally { programmatic = false }
            }
        }
        LaunchedEffect(query) { if (query.isNotBlank()) listState.scrollToItem(0) }

        if (lines.isEmpty()) {
            Text(
                if (session.asPlayed) "Lines show here as they play. Press Play; every line that appears is added, then tap the one you hear."
                else "Reading subtitles…",
                color = Muted, fontSize = 13.5.sp, lineHeight = 20.sp, modifier = Modifier.align(Alignment.Center).padding(28.dp),
            )
        } else if (shown.isEmpty()) {
            Text("No line has those words.", color = Muted, fontSize = 13.5.sp, modifier = Modifier.align(Alignment.Center).padding(28.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(shown, key = { i, it -> "$i:${it.startMs}" }) { _, line ->
                val active = line.startMs == activeStart
                val open = selected == line.startMs
                LineRow(line, active, pointOrder[line.startMs], query) { selected = if (open) null else line.startMs }
                if (open) {
                    Row(
                        Modifier.fillMaxWidth().background(HarborColors.Tint.copy(alpha = 0.051f)).padding(horizontal = 18.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PanelButton("Align to now", Icons.Rounded.Check, accent = true, modifier = Modifier.weight(1f)) {
                            actions.liveSyncAlign(line)
                            selected = null
                            following = true
                        }
                        PanelButton("Play from here", Icons.Rounded.PlayArrow, modifier = Modifier.weight(1f)) {
                            actions.liveSyncPlayFrom(line)
                            following = true
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.Tint.copy(alpha = 0.059f)))
            }
            if (session.asPlayed && lines.isNotEmpty()) {
                item { Text("More lines appear as the video plays.", color = Subtle, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) }
            }
        }
        if (!following && activeIndex >= 0 && query.isBlank()) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).clip(RoundedCornerShape(50)).background(HarborColors.Accent)
                    .clickable { following = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.ArrowDownward, null, tint = HarborColors.OnAccent, modifier = Modifier.size(15.dp))
                Text("Now", color = HarborColors.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Box(Modifier.fillMaxWidth().height(1.dp).background(Edge))
    // On a TV the ring starts on Play: Up reaches the lines, OK on one offers Align to now.
    val start = remember { androidx.compose.ui.focus.FocusRequester() }
    if (state.tv) LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120)
        runCatching { start.requestFocus() }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelButton(if (state.playing) "Pause" else "Play", null, modifier = Modifier.weight(1f).focusRequester(start)) { actions.togglePlay() }
        PanelButton("Done", Icons.Rounded.Check, accent = true, modifier = Modifier.weight(1f)) { actions.closeLiveSync(keep = true) }
    }
}

@Composable
private fun LineRow(line: SubtitleFile.Cue, active: Boolean, point: Int?, query: String, onClick: () -> Unit) {
    val matched = query.isNotBlank()
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth()
            .background(
                when {
                    focused -> HarborColors.Tint.copy(alpha = 0.2f)
                    active -> HarborColors.Accent.copy(alpha = 0.12f)
                    matched -> HarborColors.Accent.copy(alpha = 0.06f)
                    else -> Color.Transparent
                },
            )
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            lineClock(line.startMs),
            color = if (active) HarborColors.Accent else Subtle,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(52.dp).padding(top = 3.dp),
        )
        Text(
            line.text,
            color = if (active) HarborColors.Tint else HarborColors.Tint.copy(alpha = 0.749f),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            point?.let {
                Text(
                    if (it == 0) "Aligned" else "Drift fixed",
                    color = HarborColors.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Accent.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (active) {
                Text(
                    "NOW", color = HarborColors.OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Accent).padding(horizontal = 9.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun PanelButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = when {
        focused -> HarborColors.OnSolid
        accent -> HarborColors.OnAccent
        else -> HarborColors.Tint
    }
    Row(
        modifier.height(46.dp).solid(RoundedCornerShape(14.dp), if (focused) HarborColors.Solid else if (accent) HarborColors.Accent else Raised)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(7.dp)) }
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun lineClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}
