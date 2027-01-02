package app.harbor.android.ui.live

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.iptv.EpgProgram
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveGuide
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import app.harbor.android.ui.theme.solid

private const val MIN = 60_000L
private const val SLOT = 30 * MIN
private const val PAST = 12 * 60 * MIN
private const val WINDOW = 48 * 60 * MIN

/** The guide's measures: PC's on a tablet (guide-view.tsx), tighter on a phone so three channels' evenings still fit. */
private class GuideSize(val perMin: Dp, val row: Dp, val column: Dp, val ruler: Dp, val wide: Boolean)

/**
 * guide-view.tsx. One sideways position is shared by the ruler and every row, and read only while
 * placing things, so dragging through the hours lays out nothing but the programmes coming into view.
 */
@Composable
internal fun GuidePage(
    channels: List<IptvChannel>, now: State<Long>, wide: Boolean, resetKey: String, current: String?,
    onPlay: (IptvChannel) -> Unit, onReplay: (IptvChannel, EpgProgram) -> Unit,
) {
    val guide by LiveTv.guide.collectAsState()
    val favorites by LiveTv.store.favorites.collectAsState()
    val pins by LiveTv.store.pins.collectAsState()
    val sourceId = LiveTv.lineup.collectAsState().value.sourceId
    var matching by remember { mutableStateOf<IptvChannel?>(null) }
    val size = if (wide) GuideSize(8.dp, 104.dp, 200.dp, 48.dp, true) else GuideSize(4.4.dp, 74.dp, 116.dp, 40.dp, false)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = remember { channels.indexOfFirst { it.id == current }.coerceAtLeast(0) })
    var shownKey by rememberSaveable { mutableStateOf(resetKey) }
    LaunchedEffect(resetKey) { if (shownKey != resetKey) { shownKey = resetKey; list.scrollToItem(0) } }

    Column(Modifier.fillMaxSize()) {
        GuideStatus(guide)
        // Time runs left to right whatever the language, as PC's guide does.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                val density = LocalDensity.current
                val minPx = with(density) { size.perMin.toPx() }
                val laneWidth = with(density) { (maxWidth - size.column).toPx() }
                val start = remember(resetKey) { (System.currentTimeMillis() - PAST) / SLOT * SLOT }
                val end = start + WINDOW
                val maxScroll = (WINDOW / MIN * minPx - laneWidth).coerceAtLeast(0f)
                fun xOf(ms: Long) = (ms - start) / MIN.toFloat() * minPx
                // A little of what has passed stays in view to the left of now.
                fun nowScroll() = (xOf(now.value) - laneWidth * 0.18f).coerceIn(0f, maxScroll)
                var scroll by remember(start) { mutableFloatStateOf(nowScroll()) }
                val drag = rememberScrollableState { delta ->
                    val next = (scroll - delta).coerceIn(0f, maxScroll)
                    val used = scroll - next
                    scroll = next
                    used
                }
                // Which half-screen of time is in view: rows recompose when this moves, not on every pixel.
                val page by remember(start, laneWidth) { derivedStateOf { (scroll / (laneWidth / 2).coerceAtLeast(1f)).toInt() } }
                val fromMs = start + ((page - 1) * laneWidth / 2 / minPx * MIN).toLong()
                val toMs = start + ((page + 4) * laneWidth / 2 / minPx * MIN).toLong()

                Column(Modifier.fillMaxSize().scrollable(drag, Orientation.Horizontal)) {
                    Row(Modifier.fillMaxWidth().height(size.ruler).background(HarborColors.Surface)) {
                        Box(Modifier.width(size.column).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                            Text(trf("{n} channels", "n" to count(channels.size)), color = HarborColors.InkSubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 14.dp))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) { Ruler(start, end, fromMs, toMs, now.value, ::xOf) { scroll } }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp + LocalBarInset.current)) {
                        itemsIndexed(channels, key = { _, ch -> ch.id }, contentType = { _, _ -> 0 }) { i, ch ->
                            GuideRow(
                                i, ch, guide, size, sourceId, ch.id in favorites, ch.id in pins, ch.id == current, now.value, start, end, fromMs, toMs, ::xOf, { scroll },
                                { onPlay(ch) }, { onReplay(ch, it) }, { matching = ch },
                            )
                        }
                    }
                }
                // Now, down through every row.
                if (now.value in start..end) Box(
                    Modifier.padding(start = size.column, top = size.ruler).fillMaxSize().clipToBounds(),
                ) { Box(Modifier.offset { IntOffset((xOf(now.value) - scroll).toInt(), 0) }.width(2.dp).fillMaxHeight().background(LiveRed.copy(alpha = 0.8f))) }
                // Back to now, once it's out of view.
                val away by remember(start, laneWidth) { derivedStateOf { abs(scroll - nowScroll()) > laneWidth * 0.6f } }
                if (away) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp + LocalBarInset.current)) {
                    Text(
                        "Back to now", color = HarborColors.OnSolid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.solid(CircleShape, HarborColors.Solid).clickable {
                            scope.launch { Animatable(scroll).animateTo(nowScroll()) { scroll = value } }
                        }.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
    matching?.let { MatchEpgDialog(it, guide) { matching = null } }
}

@Composable
private fun GuideStatus(guide: LiveGuide) {
    val text = when {
        guide.loading && guide.epg == null -> "Loading program listings… channels are ready to play in the meantime."
        guide.error != null && guide.epg == null -> "Guide unavailable. Check the EPG source or refresh the playlist."
        !guide.configured && guide.epg == null -> "No guide source for this playlist. Add an EPG URL to see program listings."
        else -> return
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (guide.loading) CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.InkMuted, strokeWidth = 1.5.dp)
        Text(text, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun Ruler(start: Long, end: Long, fromMs: Long, toMs: Long, now: Long, xOf: (Long) -> Float, scroll: () -> Float) {
    val context = LocalContext.current
    var slot = start + ((fromMs - start).coerceAtLeast(0) / SLOT) * SLOT
    while (slot < minOf(end, toMs)) {
        val at = slot
        val hour = at / SLOT % 2 == 0L
        Row(Modifier.offset { IntOffset((xOf(at) - scroll()).toInt(), 0) }.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(1.dp).height(if (hour) 16.dp else 9.dp).background(HarborColors.EdgeSoft))
            Column(Modifier.padding(start = 8.dp)) {
                Text(clockTime(context, at), color = if (hour) HarborColors.Ink else HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = if (hour) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                if (hour) Text(dayName(at, now), color = HarborColors.InkSubtle, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
            }
        }
        slot += SLOT
    }
    if (now in start..end) Text(
        "Now", color = Color.White, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.offset { IntOffset((xOf(now) - scroll()).toInt() - 14.dp.roundToPx(), 2.dp.roundToPx()) }.clip(CircleShape).background(LiveRed).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GuideRow(
    index: Int, ch: IptvChannel, guide: LiveGuide, size: GuideSize, sourceId: String, favorite: Boolean, pinned: Boolean, playing: Boolean, now: Long,
    start: Long, end: Long, fromMs: Long, toMs: Long, xOf: (Long) -> Float, scroll: () -> Float, onPlay: () -> Unit, onReplay: (EpgProgram) -> Unit, onMatch: () -> Unit,
) {
    val programs = remember(ch, guide) { guide.programs(ch) }
    val shown = remember(programs, fromMs, toMs) {
        // Sorted by start: skip straight to what's in view.
        val first = programs.binarySearchBy(fromMs) { it.endMs }.let { if (it < 0) -it - 1 else it }
        programs.subList(first.coerceAtMost(programs.size), programs.size).takeWhile { it.startMs < toMs }.filter { it.endMs > start && it.startMs < end }
    }
    var menu by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().height(size.row)) {
            Box {
                Row(
                    Modifier.width(size.column).fillMaxHeight().background(if (playing) HarborColors.Raised else HarborColors.Surface).combinedClickable(onLongClick = { menu = true }, onClick = onPlay)
                        .padding(start = if (size.wide) 12.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (size.wide) {
                        Text(channelNumber(ch) ?: "%03d".format(index + 1), color = HarborColors.InkSubtle, fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.width(30.dp))
                        Box(Modifier.size(44.dp).glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { ChannelLogo(ch.logo, Modifier.fillMaxSize().padding(5.dp), 18.dp) }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { ChannelNames(ch, playing, 13.5f) }
                    } else Column(Modifier.weight(1f).padding(end = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!ch.logo.isNullOrBlank()) ChannelLogo(ch.logo, Modifier.size(52.dp, 24.dp), 18.dp)
                        NameText(
                            ch.name, color = if (playing) HarborColors.Accent else HarborColors.Ink, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = if (ch.logo.isNullOrBlank()) 3 else 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StarButton(favorite, size = if (size.wide) 34.dp else 30.dp, icon = 16.dp) { LiveTv.store.toggleFavorite(sourceId, ch) }
                }
                ChannelMenu(menu, ch, favorite, pinned, sourceId, guide, { menu = false }, onPlay, onMatch)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(HarborColors.EdgeSoft))
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().clickable(onClick = onPlay)) {
                if (programs.isEmpty()) Row(Modifier.fillMaxHeight().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (guide.loading) "Loading…" else "No program info", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                    if (guide.epg != null && !guide.loading) Row(
                        Modifier.glass(CircleShape, HarborColors.Elevated).clickable(onClick = onMatch).padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = HarborColors.InkMuted, modifier = Modifier.size(13.dp))
                        Text("Match EPG", color = HarborColors.InkMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                val replay = remember(ch) { IptvLogic.hasCatchup(ch) }
                shown.forEach { p -> Block(p, size, now, replay, maxOf(p.startMs, start), minOf(p.endMs, end), xOf, scroll) { if (p.endMs <= now && replay) onReplay(p) else onPlay() } }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.18f)))
    }
}

@Composable
private fun ChannelNames(ch: IptvChannel, playing: Boolean, size: Float) {
    NameText(ch.name, color = HarborColors.Ink, fontSize = size.sp, lineHeight = (size + 3).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (playing) Text("Now playing", color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    else ch.group?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun Block(p: EpgProgram, size: GuideSize, now: Long, replay: Boolean, from: Long, to: Long, xOf: (Long) -> Float, scroll: () -> Float, onClick: () -> Unit) {
    val context = LocalContext.current
    val width = with(LocalDensity.current) { (xOf(to) - xOf(from)).toDp() } - 4.dp
    if (width < 6.dp) return
    val live = now in p.startMs until p.endMs
    val past = p.endMs <= now
    val shape = RoundedCornerShape(if (size.wide) 10.dp else 8.dp)
    // Unbounded: a long film is wider than the screen, and would otherwise be cut to its width.
    Box(
        Modifier.offset { IntOffset((xOf(from) - scroll()).toInt() + 2.dp.roundToPx(), 0) }.padding(vertical = if (size.wide) 5.dp else 4.dp).wrapContentWidth(Alignment.Start, unbounded = true).width(width).fillMaxHeight().alpha(if (past) 0.6f else 1f)
            .clip(shape).background(if (live) HarborColors.Raised else if (past) HarborColors.Canvas.copy(alpha = 0.55f) else HarborColors.Elevated)
            .border(1.dp, if (live) HarborColors.InkSubtle.copy(alpha = 0.4f) else HarborColors.EdgeSoft, shape).clickable(onClick = onClick),
    ) {
        if (width > 34.dp) Column(
            // The words stay in view while their block slides off the left edge.
            Modifier.offset { IntOffset((scroll() - xOf(from)).coerceIn(0f, ((width - 80.dp).toPx()).coerceAtLeast(0f)).toInt(), 0) }
                .fillMaxSize().padding(horizontal = if (size.wide) 12.dp else 9.dp, vertical = if (size.wide) 9.dp else 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            NameText(p.title, color = HarborColors.Ink, fontSize = if (size.wide) 13.5.sp else 12.5.sp, lineHeight = if (size.wide) 17.sp else 15.sp, fontWeight = FontWeight.SemiBold, maxLines = if (size.wide || width < 90.dp) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (size.wide && width > 130.dp && !p.description.isNullOrBlank()) Text(p.description, color = HarborColors.InkMuted, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (width > 76.dp) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    if (width > 150.dp) clockTime(context, p.startMs) + " – " + clockTime(context, p.endMs) else clockTime(context, p.startMs),
                    color = HarborColors.InkSubtle, fontSize = 10.5.sp, lineHeight = 13.sp, maxLines = 1,
                )
                if (live && width > 210.dp) timeLeft(p.endMs, now)?.let { Text(it, color = HarborColors.InkMuted, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                if (past && width > 130.dp) Text(if (replay) "Replay" else "Ended", color = if (replay) HarborColors.Accent else HarborColors.InkSubtle, fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        if (live) Box(Modifier.align(Alignment.BottomStart).height(3.dp).fillMaxWidth(((now - p.startMs).toFloat() / (p.endMs - p.startMs)).coerceIn(0f, 1f)).background(LiveRed))
    }
}

/** PC's Match EPG channel dialog: which of the guide's channels this one is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MatchEpgDialog(ch: IptvChannel, guide: LiveGuide, onClose: () -> Unit) {
    val epg = guide.epg ?: return
    val overrides by LiveTv.store.epgOverrides.collectAsState()
    var query by remember { mutableStateOf("") }
    val found by produceState(emptyList<Pair<String, String>>(), guide, query) {
        value = withContext(Dispatchers.Default) {
            val q = query.trim().lowercase()
            (epg.byChannel.keys.asSequence() + epg.channelMeta.keys.asSequence()).distinct().map { it to (epg.channelMeta[it]?.displayName ?: it) }
                .filter { (id, name) -> q.isEmpty() || q in name.lowercase() || q in id.lowercase() }.take(120).toList()
        }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.8f).padding(horizontal = 16.dp)) {
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Match EPG channel", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    NameText(ch.name, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ch.id in overrides) Text(
                    "Clear match", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(CircleShape).clickable { LiveTv.match(ch, null); onClose() }.padding(10.dp),
                )
            }
            SearchBox(query, trf("Search {n} EPG channels", "n" to count(epg.byChannel.size)), Modifier.fillMaxWidth()) { query = it }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (found.isEmpty()) item {
                    Text(I18n.tr("No EPG channels match. This playlist's EPG source may be empty."), color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 28.dp, horizontal = 8.dp))
                }
                items(found, key = { it.first }) { (id, name) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { LiveTv.match(ch, id); onClose() }.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(id, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (overrides[ch.id] == id) {
                            Text("Matched", color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                        }
                    }
                }
            }
        }
    }
}
