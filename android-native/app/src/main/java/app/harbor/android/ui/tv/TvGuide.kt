package app.harbor.android.ui.tv

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.harbor.android.data.iptv.EpgProgram
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.LiveGuide
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.DeviceTier
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.ChannelLogo
import app.harbor.android.ui.live.LivePreview
import app.harbor.android.ui.live.LiveProgress
import app.harbor.android.ui.live.LiveRed
import app.harbor.android.ui.live.clockTime
import app.harbor.android.ui.live.dayName
import app.harbor.android.ui.live.rememberLiveArt
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

internal const val GUIDE_SLOT = 30 * 60_000L
private const val REACH = 26 * 60 * 60_000L

/** A stretch of a channel's lane: a programme, or a half-hour with nothing listed. */
internal data class GuideCell(val start: Long, val end: Long, val program: EpgProgram?)

/** The cell at [t]; the cells of a lane follow on from each other with no gaps (bp-guide-lane.ts). */
internal fun guideCellAt(programs: List<EpgProgram>, t: Long): GuideCell {
    var lo = 0
    var hi = programs.size - 1
    var at = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (programs[mid].startMs <= t) { at = mid; lo = mid + 1 } else hi = mid - 1
    }
    val before = programs.getOrNull(at)
    val next = programs.getOrNull(at + 1)?.startMs ?: Long.MAX_VALUE
    if (before != null && before.endMs > t) return GuideCell(before.startMs, minOf(before.endMs, next), before)
    val slot = Math.floorDiv(t, GUIDE_SLOT) * GUIDE_SLOT
    return GuideCell(maxOf(slot, before?.endMs ?: Long.MIN_VALUE), minOf(slot + GUIDE_SLOT, next), null)
}

internal class ChannelLabel(val name: String, val badge: String?)

private val COUNTRY = Regex("""^([A-Za-z]{2,5})\s*[|:\-]\s*""")
private val LEAD = Regex("""^[\s#*_~=.\-|>:,]+""")
private val TRAIL = Regex("""[\s#*_~=.\-|<:,]+$""")
private val NOISE = Regex("""\b(?:RAW|60FPS|HEVC|H264|H265|VIP|BACKUP|\d{3,4}P)\b""", RegexOption.IGNORE_CASE)
private val SPACES = Regex("""\s+""")
private val QUALITY = listOf("4K", "UHD", "FHD", "HD", "SD").map { it to Regex("""\b$it\b""", RegexOption.IGNORE_CASE) }

/** bp-guide-title.ts: "US | ESPN 4K RAW" reads "ESPN" with a 4K badge. */
internal fun channelLabel(raw: String): ChannelLabel {
    var out = raw.replace(COUNTRY, "").replace(LEAD, "").replace(TRAIL, "")
    var badge: String? = null
    for ((token, re) in QUALITY) {
        val stripped = out.replace(re, " ")
        if (stripped != out) { badge = token; out = stripped; break }
    }
    out = out.replace(NOISE, " ").replace(SPACES, " ").replace(LEAD, "").replace(TRAIL, "").trim()
    return ChannelLabel(out.ifEmpty { raw.trim() }, badge)
}

private fun plain(text: String?) = text.orEmpty().lowercase().filter { it.isLetterOrDigit() }
internal fun sameText(a: String?, b: String?): Boolean = plain(a).let { it.isNotEmpty() && it == plain(b) }

/**
 * Big Picture's guide (bp-guide.tsx). The whole grid is one thing to focus, with a cursor of its own:
 * only the rows on screen exist, and a press redraws the rows it touches.
 */
@Composable
internal fun TvGuide(
    channels: List<IptvChannel>, guide: LiveGuide, now: State<Long>, resetKey: String, current: String?, focus: FocusRequester, modifier: Modifier,
    onTop: () -> Unit, onTune: (IptvChannel) -> Unit,
) {
    val favorites by LiveTv.store.favorites.collectAsState()
    val sourceId = LiveTv.lineup.collectAsState().value.sourceId
    val low = Perf.tier == DeviceTier.LOW
    var row by rememberSaveable(resetKey) { mutableIntStateOf(channels.indexOfFirst { it.id == current }.coerceAtLeast(0)) }
    if (row >= channels.size) row = channels.size - 1
    var onStar by rememberSaveable(resetKey) { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    // The time the cursor keeps as it goes up and down; "now" until you move sideways.
    var anchor by remember(resetKey) { mutableLongStateOf(0L) }
    val at = if (anchor == 0L) now.value else anchor
    val home = Math.floorDiv(now.value, GUIDE_SLOT) * GUIDE_SLOT - GUIDE_SLOT
    var viewFrom by remember(resetKey) { mutableLongStateOf(0L) }
    val view = if (viewFrom == 0L) home else viewFrom

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier.fillMaxWidth(),
        ) {
            val colW = u(160f) + TvInsets.Gutter - 8.dp
            val rulerH = u(30f)
            val rowH = u(56f)
            val slotW = u(114f)
            val laneW = maxWidth - colW
            val msPerDp = GUIDE_SLOT / slotW.value
            val span = (laneW.value * msPerDp).toLong()
            val rows = ((maxHeight - rulerH) / rowH).toInt().coerceAtLeast(1)
            val density = LocalDensity.current
            fun programs(i: Int) = guide.programs(channels[i])
            val cell = guideCellAt(programs(row), at)
            // The cursor stays in the middle of the rows (viewTopRow).
            val top = (row - rows / 2).coerceIn(0, (channels.size - rows).coerceAtLeast(0))

            fun show(c: GuideCell) {
                val end = view + span - GUIDE_SLOT / 3
                viewFrom = when {
                    c.start < view -> Math.floorDiv(c.start, GUIDE_SLOT) * GUIDE_SLOT
                    // A long programme is pinned to its start; a short one comes just fully into view.
                    c.end > end -> if (c.end - c.start >= span - GUIDE_SLOT) Math.floorDiv(c.start, GUIDE_SLOT) * GUIDE_SLOT
                    else -Math.floorDiv(-(c.end - span + GUIDE_SLOT / 3), GUIDE_SLOT) * GUIDE_SLOT
                    else -> view
                }
            }
            fun press(code: Int, repeat: Int): Boolean {
                val limit = now.value
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                        if (row == 0) { if (repeat == 0) onTop() } else row = (row - if (repeat > 14) 4 else 1).coerceAtLeast(0)
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> row = (row + if (repeat > 14) 4 else 1).coerceAtMost(channels.size - 1)
                    KeyEvent.KEYCODE_PAGE_UP -> row = (row - rows).coerceAtLeast(0)
                    KeyEvent.KEYCODE_PAGE_DOWN -> row = (row + rows).coerceAtMost(channels.size - 1)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (onStar) {
                            onStar = false
                            return true
                        }
                        val next = if (repeat >= 4) at + (if (repeat >= 10) 4 else 1) * GUIDE_SLOT else cell.end
                        if (next < limit + REACH) { anchor = next; show(guideCellAt(programs(row), next)) }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        // Left of the star is the side bar; holding Left stops here.
                        if (onStar) return repeat > 0
                        val previous = if (repeat >= 4) at - (if (repeat >= 10) 4 else 1) * GUIDE_SLOT else cell.start - 1
                        // The star is at the left of the hour the guide opens on; holding Left goes on into what has passed.
                        if (repeat == 0 && cell.start <= home && viewFrom <= home && view == home) { onStar = true; return true }
                        if (repeat > 0 && view <= home && repeat < 4) return true
                        if (previous > limit - REACH) { anchor = previous; show(guideCellAt(programs(row), previous)) }
                    }
                    else -> return false
                }
                return true
            }

            Column(
                Modifier.fillMaxSize().focusRequester(focus).onFocusChanged { held = it.isFocused }.onKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    val code = key.keyCode
                    val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                    when {
                        ok && key.action == KeyEvent.ACTION_DOWN -> true
                        ok && key.action == KeyEvent.ACTION_UP && !key.isCanceled -> {
                            val ch = channels[row]
                            if (onStar) LiveTv.store.toggleFavorite(sourceId, ch) else onTune(ch)
                            true
                        }
                        key.action == KeyEvent.ACTION_DOWN -> press(code, key.repeatCount)
                        else -> false
                    }
                }.focusable(),
            ) {
                val viewPx = with(density) { (view / msPerDp.toDouble()).dp.toPx() }
                Ruler(view, span, now.value, msPerDp, cell.takeIf { held && !onStar }, colW, rulerH)
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    Column {
                        for (i in top until minOf(channels.size, top + rows + 1)) key(channels[i].id) {
                            val ch = channels[i]
                            val mine = held && i == row
                            Lane(
                                i, ch, guide, ch.id in favorites, ch.id == current, view, span, now.value, msPerDp, colW, rowH, low,
                                starHeld = mine && onStar, cellHeld = if (mine && !onStar) cell.start else null, viewPx = viewPx,
                            )
                        }
                    }
                    val nowX = ((now.value - view) / msPerDp).dp
                    if (nowX > 0.dp && nowX < laneW) Box(Modifier.offset(x = colW + nowX).width(u(1f)).fillMaxHeight().background(LiveRed))
                }
            }
            // What the cursor is on, in the corner, unless it would cover the cursor itself.
            if (held && row - top < rows - 2) Portal(channels[row], cell.program, guide, now.value, low, Modifier.align(Alignment.BottomEnd).padding(end = TvInsets.Gutter, bottom = u(18f)))
        }
    }
}

@Composable
private fun Ruler(view: Long, span: Long, now: Long, msPerDp: Float, cell: GuideCell?, colW: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().height(height)) {
        Column(Modifier.width(colW).fillMaxHeight().padding(start = TvInsets.Gutter - 8.dp, end = u(8f)), verticalArrangement = Arrangement.Center) {
            val p = cell?.program
            Text(p?.title ?: dayName(now, now), color = HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p != null) listOfNotNull(clockTime(context, p.startMs) + " – " + clockTime(context, p.endMs), p.category).joinToString(" · ") else clockTime(context, now),
                color = HarborColors.InkSubtle, fontSize = s(7.5f), lineHeight = s(9.5f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            var t = Math.floorDiv(view, GUIDE_SLOT) * GUIDE_SLOT
            var first = true
            while (t < view + span) {
                val hour = t / GUIDE_SLOT % 2 == 0L
                val day = java.util.Calendar.getInstance().apply { timeInMillis = t }.let { it.get(java.util.Calendar.HOUR_OF_DAY) == 0 && it.get(java.util.Calendar.MINUTE) == 0 }
                Row(Modifier.offset(x = ((t - view) / msPerDp).dp).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f))) {
                    Box(Modifier.width(1.dp).height(if (hour) u(12f) else u(7f)).background(Edge2))
                    Column {
                        Text(clockTime(context, t), color = if (hour) HarborColors.Ink else HarborColors.InkSubtle, fontSize = s(8.5f), lineHeight = s(10.5f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (first || day) Text(dayName(t, now), color = HarborColors.InkSubtle, fontSize = s(7f), lineHeight = s(8.5f), maxLines = 1)
                    }
                }
                first = false
                t += GUIDE_SLOT
            }
            val x = (now - view) / msPerDp
            if (now in view..(view + span)) Text(
                "Now", color = Color.White, fontSize = s(7f), lineHeight = s(9f), fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomStart).offset(x = (x - 10f).coerceAtLeast(0f).dp).clip(CircleShape).background(LiveRed).padding(horizontal = u(5f), vertical = u(1f)),
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Edge2))
}

@Composable
private fun Lane(
    index: Int, ch: IptvChannel, guide: LiveGuide, favorite: Boolean, playing: Boolean, view: Long, span: Long, now: Long, msPerDp: Float,
    colW: androidx.compose.ui.unit.Dp, rowH: androidx.compose.ui.unit.Dp, low: Boolean, starHeld: Boolean, cellHeld: Long?, viewPx: Float,
) {
    val label = remember(ch.name) { channelLabel(ch.name) }
    val group = remember(ch) { ch.group?.let { channelLabel(it).name }?.takeIf { it.isNotEmpty() && !sameText(it, label.name) } }
    val programs = remember(ch, guide) { guide.programs(ch) }
    // While the hours slide (not on a slow TV) the cells they slide over are there too.
    val margin = if (low || !Perf.motion) 0L else span / 2
    val cells = remember(programs, view, span, margin) {
        buildList {
            var t = view - margin
            while (t < view + span + margin) guideCellAt(programs, t).let { add(it); t = it.end }
        }
    }
    val slide = remember { Animatable(viewPx) }
    LaunchedEffect(viewPx) { if (low || !Perf.motion) slide.snapTo(viewPx) else slide.animateTo(viewPx, tween(160)) }
    Row(Modifier.height(rowH)) {
        Row(
            Modifier.width(colW).fillMaxHeight().background(if (playing) lerp(HarborColors.ElevatedSolid, HarborColors.RaisedSolid, 0.385f) else Panel.copy(alpha = 0.72f)).padding(start = TvInsets.Gutter - 8.dp, end = u(2f)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(4f)),
        ) {
            Text("${index + 1}", color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.width(u(16f)))
            Box(Modifier.size(u(29f), u(19f)).clip(RoundedCornerShape(u(3f))).background(lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.73f)), contentAlignment = Alignment.Center) { ChannelLogo(ch.logo, Modifier.fillMaxSize().padding(u(2f)), u(9f)) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(3f))) {
                    Text(label.name, color = if (playing) HarborColors.Accent else HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    label.badge?.let {
                        Text(it, color = HarborColors.InkSubtle, fontSize = s(5.5f), lineHeight = s(7f), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.border(1.dp, Edge2, RoundedCornerShape(u(2f))).padding(horizontal = u(2f)))
                    }
                }
                if (playing || group != null) Text(if (playing) "Now playing" else group!!, color = HarborColors.InkSubtle, fontSize = s(7f), lineHeight = s(9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(u(22f)).clip(RoundedCornerShape(u(4f))).background(if (starHeld) HarborColors.Ink.copy(alpha = 0.16f) else Color.Transparent).then(if (starHeld) Modifier.border(u(1f), FocusStroke, RoundedCornerShape(u(4f))) else Modifier), contentAlignment = Alignment.Center) {
                Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, tint = if (favorite) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(u(11f)))
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            Box(Modifier.fillMaxSize().offset { IntOffset((viewPx - slide.value).toInt(), 0) }) {
                cells.forEach { c -> key(c.start) { Cell(c, view, span, now, msPerDp, label.name, cellHeld == c.start) } }
            }
            if (cells.all { it.program == null }) Box(Modifier.fillMaxHeight().padding(start = u(9f)), contentAlignment = Alignment.CenterStart) {
                Text(if (guide.loading) "Loading…" else "No program info", color = HarborColors.InkSubtle, fontSize = s(8f), fontWeight = FontWeight.Medium)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(HarborColors.Ink.copy(alpha = 0.06f)))
        }
    }
}

@Composable
private fun Cell(c: GuideCell, view: Long, span: Long, now: Long, msPerDp: Float, channel: String, held: Boolean) {
    val p = c.program
    val left = ((c.start - view) / msPerDp).dp
    val width = ((c.end - c.start) / msPerDp).dp - if (p != null) u(4f) else 0.dp
    if (width < 2.dp) return
    val live = p != null && now in c.start until c.end
    val past = p != null && c.end <= now
    val shape = RoundedCornerShape(u(4f))
    val paint = when {
        held -> HarborColors.Ink.copy(alpha = 0.16f)
        p == null -> Color.Transparent
        live -> LiveRed.copy(alpha = 0.14f)
        past -> lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.73f).copy(alpha = 0.45f)
        else -> lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.73f)
    }
    Box(
        Modifier.offset(x = left).padding(vertical = u(4.5f)).wrapContentWidth(Alignment.Start, unbounded = true).width(width).fillMaxHeight().alpha(if (past && !held) 0.55f else 1f).clip(shape).background(paint)
            .then(if (held) Modifier.border(u(1.2f), FocusStroke, shape) else if (p != null) Modifier.border(1.dp, if (live) LiveRed.copy(alpha = 0.45f) else Edge2, shape) else Modifier),
    ) {
        if (p == null) return@Box
        // A programme that began before the hour in view keeps its name in view.
        val hidden = if (left < 0.dp) -left else 0.dp
        val room = width - hidden
        if (room < 20.dp) return@Box
        Column(Modifier.padding(start = hidden).fillMaxSize().padding(horizontal = u(5f)), verticalArrangement = Arrangement.spacedBy(u(2f), Alignment.CenterVertically)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.startMs < view) Icon(Icons.Rounded.ChevronLeft, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(8f)))
                if (!sameText(p.title, channel)) NameText(p.title, color = HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (c.end > view + span) Icon(Icons.Rounded.ChevronRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(8f)))
            }
            if (room > u(75f)) {
                val context = LocalContext.current
                Text(clockTime(context, p.startMs) + " – " + clockTime(context, p.endMs), color = HarborColors.InkMuted, fontSize = s(7f), lineHeight = s(9f), maxLines = 1)
                if (live) LiveProgress((now - p.startMs).toFloat() / (p.endMs - p.startMs), height = u(1.5f), track = Edge2)
            }
        }
    }
}

/** bp-guide-portal.tsx: what the cursor is on, larger, playing without sound where the TV can spare it. */
@Composable
private fun Portal(channel: IptvChannel, program: EpgProgram?, guide: LiveGuide, now: Long, low: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    // A held arrow passes many rows: the picture waits for the one it stops on.
    var ch by remember { mutableStateOf(channel) }
    LaunchedEffect(channel.id) { delay(260); ch = channel }
    val p = program ?: guide.now(channel, now).current
    val art = rememberLiveArt(ch, p?.title ?: ch.name)
    var broken by remember(ch.id) { mutableStateOf(setOf<String>()) }
    val picture = listOfNotNull(art?.background, p?.iconUrl).firstOrNull { it !in broken }
    val shape = RoundedCornerShape(u(8f))
    Box(modifier.width(u(222f)).aspectRatio(16f / 9f).clip(shape).background(lerp(HarborColors.Canvas, HarborColors.SurfaceSolid, 0.625f)).border(1.dp, Edge2, shape)) {
        if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop, onError = { broken = broken + picture }, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(bottom = u(44f)), contentAlignment = Alignment.Center) { ChannelLogo(ch.logo, Modifier.size(u(90f), u(44f)), u(26f)) }
        if (!low) LivePreview(ch, afterMs = 700)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Void.copy(alpha = 0.96f))))
        Column(Modifier.align(Alignment.BottomStart).padding(u(9f)), verticalArrangement = Arrangement.spacedBy(u(2f))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(4f))) {
                val live = p == null || now in p.startMs until p.endMs
                if (live) {
                    Box(Modifier.size(u(4f)).clip(CircleShape).background(LiveRed))
                    Text("LIVE", color = LiveRed, fontSize = s(7f), lineHeight = s(9f), fontWeight = FontWeight.Bold)
                }
                if (p != null) Text(clockTime(context, p.startMs) + " – " + clockTime(context, p.endMs), color = HarborColors.InkMuted, fontSize = s(7.5f), lineHeight = s(9f), maxLines = 1)
            }
            Text(p?.title ?: channelLabel(channel.name).name, color = HarborColors.Ink, fontSize = s(11f), lineHeight = s(13f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            p?.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = HarborColors.InkMuted, fontSize = s(7.5f), lineHeight = s(9.5f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (p != null && now in p.startMs until p.endMs) LiveProgress((now - p.startMs).toFloat() / (p.endMs - p.startMs), Modifier.padding(top = u(2f)), u(1.5f), Edge2)
        }
    }
}
