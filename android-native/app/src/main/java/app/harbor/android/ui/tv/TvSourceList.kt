package app.harbor.android.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.harbor.android.data.AppSettings
import app.harbor.android.data.DebridAccount
import app.harbor.android.data.Meta
import app.harbor.android.data.Playback
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Stream
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AddonIcon
import app.harbor.android.ui.BadgeGroup
import app.harbor.android.ui.BadgeKind
import app.harbor.android.ui.BatchBadge
import app.harbor.android.ui.DubSubPill
import app.harbor.android.ui.EditionChip
import app.harbor.android.ui.Facet
import app.harbor.android.ui.FilterGroup
import app.harbor.android.ui.FormatBadge
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.LibraryVerificationBadge
import app.harbor.android.ui.LocalAnimeStreams
import app.harbor.android.ui.RuleBadges
import app.harbor.android.ui.SourceLine
import app.harbor.android.ui.SuggestedSource
import app.harbor.android.ui.TvConnecting
import app.harbor.android.ui.debridServiceIn
import app.harbor.android.ui.facetValues
import app.harbor.android.ui.isolateLatin
import app.harbor.android.ui.leading
import app.harbor.android.ui.playableHere
import app.harbor.android.ui.releaseTitle
import app.harbor.android.ui.shownBadges
import app.harbor.android.ui.sourceLine
import app.harbor.android.ui.steadyOrder
import app.harbor.android.ui.streamDubSub
import app.harbor.android.ui.suggestionFor
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * The List picker for a television. A title can have 700 sources, so the qualities and filters stay beside the
 * list, one press away from any row, instead of in a line of chips at its top as Harbor PC's Big Picture has
 * them. Rows are short, and what the addon says of the one under the ring is written out below them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvSourceList(
    settings: AppSettings,
    meta: Meta?,
    name: String,
    episode: String?,
    /** Null until the first addon answers. */
    all: List<RankedStream>?,
    shown: List<RankedStream>,
    loading: Boolean,
    offline: Boolean,
    debrid: DebridAccount?,
    last: RankedStream?,
    sort: String?,
    onSort: (String?) -> Unit,
    filters: List<FilterGroup>,
    activeFilters: Int,
    onClearFilters: () -> Unit,
    status: String?,
    error: String?,
    connecting: RankedStream?,
    onCancel: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: (RankedStream, () -> Unit) -> Unit,
    /** The ring was moved: you are choosing for yourself, so Instant play stands down. */
    onBrowse: () -> Unit,
    onPlay: (RankedStream) -> Unit,
) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    val hasDebrid = debrid != null
    val state = rememberLazyListState()
    val row = remember { FocusRequester() }
    val panel = remember { FocusRequester() }
    var details by remember { mutableStateOf<RankedStream?>(null) }
    var group by remember { mutableStateOf<String?>(null) }
    var sortOpen by remember { mutableStateOf(false) }

    // A slow TV takes milliseconds per source to read its text, and a title can have 900.
    val lines = remember { Collections.synchronizedMap(IdentityHashMap<Stream, SourceLine>()) }
    var rows by remember { mutableStateOf<SourceRows?>(null) }
    // The row under the ring, and the one it was on last. While it's on one, that and its neighbours stay where they are.
    var held by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf<String?>(null) }
    var moved by remember { mutableStateOf(false) }
    // Read only where they're needed: each press of a held Down changes them, and a slow TV can't draw the page again for it.
    val resting by remember { derivedStateOf { held == null } }
    val covered = connecting != null || status != null
    // Back from the player the connection may be known better, and a source may have failed.
    val resumed = rememberResumes()
    LaunchedEffect(shown, resting, sort, resumed, covered, settings.loadingGroup.tvSuggestedSource, hasDebrid) {
        if (shown.isEmpty()) { rows = null; return@LaunchedEffect }
        // Until the ring is moved it stays on the first source, whichever that is as addons answer.
        val before = rows.takeIf { held != null && moved }
        val on = held
        val next = withContext(Dispatchers.Default) {
            val suggested = suggestionFor(shown, settings, hasDebrid)
            val order = (sort?.let { Ranking.sourceOrder(shown, it) } ?: shown).leading(suggested)
            SourceRows(before?.let { steadyOrder(it.items, order, on, Playback::rowKey) } ?: order, suggested)
        }
        rows = next
        withContext(Dispatchers.Default) { next.items.forEach { ensureActive(); lines.getOrPut(it.stream) { sourceLine(it, hasDebrid) } } }
    }
    val list = rows?.takeIf { shown.isNotEmpty() }
    val busy = all == null || (loading && shown.isEmpty()) || (list == null && shown.isNotEmpty())
    // Another choice or order is another list: it starts at its top.
    val choice = filters.map { it.value } + sort
    var chosen by remember { mutableStateOf(choice) }
    LaunchedEffect(choice) { if (choice != chosen) { chosen = choice; origin = null; state.scrollToItem(0) } }
    // An addon's second answer can equal its first and leave the older copies in the list: told by key, not by instance.
    val lastKey = remember(last) { last?.let(Playback::rowKey) }
    val target = remember(list) { derivedStateOf { list?.let { l -> origin?.takeIf { it in l.at } ?: l.keys.firstOrNull() } } }

    CompositionLocalProvider(LocalUnit provides unit) {
        val px = LocalDensity.current
        val room = with(px) { u(58f).toPx() }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val toPanel = if (rtl) Key.DirectionRight else Key.DirectionLeft
        val toList = if (rtl) Key.DirectionLeft else Key.DirectionRight
        Box(
            Modifier.fillMaxSize().background(Void).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && list != null && e.nativeKeyEvent.repeatCount == 0 && (e.key == Key.DirectionDown || e.key == Key.DirectionUp || e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                    moved = true
                    onBrowse()
                }
                false
            },
        ) {
            Row(Modifier.fillMaxSize().padding(start = TvInsets.Gutter), horizontalArrangement = Arrangement.spacedBy(u(14f))) {
                Panel(
                    name, episode, all?.size, shown.size, loading, filters, activeFilters, sort, panel,
                    Modifier.onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            toList -> { if (list != null) runCatching { row.requestFocus() }; true }
                            toPanel -> true
                            else -> false
                        }
                    },
                    onGroup = { group = it }, onSort = { sortOpen = true }, onClearFilters, onRefresh = { moved = false; onRefresh() },
                )
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    error?.let { Text(it, color = Red, fontSize = s(9.5f), modifier = Modifier.padding(top = u(24f), end = TvInsets.Gutter)) }
                    if (list == null) Box(Modifier.fillMaxSize().padding(end = TvInsets.Gutter), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                busy -> "Looking for sources…"
                                !all.isNullOrEmpty() -> "No source matches these filters."
                                offline -> "${app.harbor.android.ui.OFFLINE_TITLE}. ${app.harbor.android.ui.OFFLINE_TEXT}"
                                else -> "Your stream addons found nothing for this title."
                            },
                            color = HarborColors.InkMuted, fontSize = s(12f),
                        )
                    } else {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(room) { tvPageScroll(room, room) }) {
                            LazyColumn(
                                Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        toPanel -> { runCatching { panel.requestFocus() }; true }
                                        toList -> true
                                        // Nothing above or below the ends: the ring would jump to the panel.
                                        Key.DirectionUp -> held != null && held == list.keys.firstOrNull()
                                        Key.DirectionDown -> held != null && held == list.keys.lastOrNull()
                                        else -> false
                                    }
                                }.onFocusChanged { if (!it.hasFocus) held = null },
                                state, PaddingValues(start = u(6f), end = TvInsets.Gutter, top = u(24f), bottom = u(12f)), verticalArrangement = Arrangement.spacedBy(u(5f)),
                            ) {
                                items(list.items.size, key = { list.keys[it] }, contentType = { 0 }) { i ->
                                    val item = list.items[i]
                                    val key = list.keys[i]
                                    val here by remember(target, key) { derivedStateOf { target.value == key } }
                                    ListRow(
                                        lines[item.stream] ?: remember(item) { sourceLine(item, hasDebrid) }, item, settings, key == lastKey, list.suggested?.takeIf { it.key == key }, here, playableHere(item.stream, settings, hasDebrid),
                                        Modifier.onFocusChanged { if (it.isFocused) { held = key; origin = key } }.then(if (here) Modifier.focusRequester(row) else Modifier),
                                        onDetails = { details = item },
                                    ) { onPlay(item) }
                                }
                            }
                        }
                        Under({ target.value?.let { list.at[it] }?.let { list.items[it] } }, settings, debrid)
                    }
                }
            }
            if (connecting != null || status != null) TvConnecting(meta, connecting?.stream, status, onCancel)
        }
    }

    // Opens on the first source; until there is one, and while a refresh empties the list, the panel has the ring.
    LaunchedEffect(list) {
        if (list == null) runCatching { panel.requestFocus() }
        else if (!moved && details == null) {
            origin = null
            state.scrollToItem(0)
            delay(30)
            if (!moved) runCatching { row.requestFocus() }
        }
    }
    // The Connecting screen holds focus while it is up.
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (wasCovered && !covered) {
            delay(50)
            if (runCatching { row.requestFocus() }.isFailure) runCatching { panel.requestFocus() }
        }
        wasCovered = covered
    }

    CompositionLocalProvider(LocalUnit provides unit) {
        details?.let { item -> TvSourceDetails(item, playableHere(item.stream, settings, hasDebrid), onClose = { details = null }, onDownload) { details = null; onPlay(item) } }
        if (sortOpen) TvSortChoice(sort, { sortOpen = false }, onSort)
        filters.firstOrNull { it.label == group }?.let { TvFilterChoice(it) { group = null } }
    }
}

private const val ALL = "all"

/** The list in its order with each row's key, worked out away from the main thread. */
internal class SourceRows(val items: List<RankedStream>, val suggested: SuggestedSource? = null) {
    val keys = items.map(Playback::rowKey)
    val at = keys.withIndex().associate { (i, key) -> key to i }
}
private val Red = Color(0xFFE57373)
private val Green = Color(0xFF4ADE80)

/** The title, its qualities and every filter; [focus] is on the entry the ring was on last. */
@Composable
private fun Panel(
    name: String, episode: String?, all: Int?, shown: Int, loading: Boolean, filters: List<FilterGroup>, activeFilters: Int, sort: String?, focus: FocusRequester, modifier: Modifier,
    onGroup: (String) -> Unit, onSort: () -> Unit, onClearFilters: () -> Unit, onRefresh: () -> Unit,
) {
    var entry by remember { mutableStateOf(ALL) }
    Column(
        modifier.width(u(178f)).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = u(26f), bottom = u(24f)),
        verticalArrangement = Arrangement.spacedBy(u(2f)),
    ) {
        NameText(name, color = HarborColors.Ink, fontSize = s(14f), lineHeight = s(17f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = u(10f)))
        episode?.let { Text(it, color = HarborColors.InkMuted, fontSize = s(9f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = u(10f))) }
        Text(
            if (all == null) "Looking for sources…" else "$shown of $all sources" + if (loading) " · still looking" else "",
            color = HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = u(10f), end = u(10f), bottom = u(8f)),
        )
        @Composable
        fun entry(key: String, label: String, value: String?, on: Boolean = false, picked: Boolean = false, onClick: () -> Unit) =
            PanelEntry(label, value, on, picked, Modifier.onFocusChanged { if (it.isFocused) entry = key }.then(if (key == entry) Modifier.focusRequester(focus) else Modifier), onClick)
        val quality = filters.firstOrNull { it.label == Facet.Resolution.label }
        entry(ALL, "All", "$shown".takeIf { (all ?: 0) > 0 && quality?.value == null }, on = quality?.value == null) { quality?.onPick?.invoke(null) }
        quality?.options?.forEach { (id, label, count) ->
            val on = id == quality.value
            entry("q:$id", if (label == "4K") "4K UHD" else label, count?.toString(), on = on) { quality.onPick(if (on) null else id) }
        }
        Box(Modifier.padding(horizontal = u(10f), vertical = u(6f)).fillMaxWidth().height(1.dp).background(HarborColors.Ink.copy(alpha = 0.12f)))
        filters.filter { it !== quality }.forEach { g ->
            val mode = g.options.none { it.third != null }
            val value = g.options.firstOrNull { it.first == g.value }?.second
            entry("f:${g.label}", g.label, value ?: "All", picked = value != null && (!mode || g.value != g.options.first().first)) { onGroup(g.label) }
        }
        entry("sort", "Sort", Ranking.sourceSorts[sort] ?: "Default order", picked = sort != null) { onSort() }
        // Always there, so the ring has a place after clearing them.
        entry("clear", "Clear filters", if (activeFilters > 0) "$activeFilters" else null) { onClearFilters() }
        entry("refresh", "Refresh", null) { onRefresh() }
    }
}

/** One line of the panel. [on] is the quality in use; [picked] a filter that isn't at its usual. */
@Composable
private fun PanelEntry(label: String, value: String?, on: Boolean, picked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(7f))
    val ink = if (focused) HarborColors.Canvas else if (on || picked) HarborColors.Ink else HarborColors.InkMuted
    Row(
        modifier.fillMaxWidth().height(u(27f)).clip(shape)
            .background(if (focused) HarborColors.Ink else if (on) HarborColors.Ink.copy(alpha = 0.16f) else Color.Transparent)
            .semantics { selected = on }.clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = u(10f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(8f)),
    ) {
        Text(label, color = ink, fontSize = s(10f), fontWeight = if (on || picked) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.weight(1f))
        value?.let {
            Text(
                it, color = if (focused) HarborColors.Canvas.copy(alpha = 0.7f) else if (picked) HarborColors.Accent else HarborColors.InkSubtle,
                fontSize = s(8.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = u(92f)),
            )
        }
    }
}

/**
 * A source on two short lines, its format badges at the end. OK plays it; holding OK shows everything its addon says.
 * [here] is the row the remote is on, or comes back to from the panel: it keeps a bar at its start.
 */
@Composable
private fun ListRow(line: SourceLine, item: RankedStream, settings: AppSettings, last: Boolean, suggested: SuggestedSource?, here: Boolean, playable: Boolean, modifier: Modifier, onDetails: () -> Unit, onPlay: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(8f))
    val held = remember { mutableIntStateOf(0) }
    val bar = u(4f)
    val accent = HarborColors.Accent
    // The badges are light, so the row under the ring is lit but never white.
    Row(
        modifier.fillMaxWidth().height(u(if (suggested == null) 42f else 58f)).clip(shape).background(Panel)
            .then(if (suggested == null) Modifier else Modifier.background(accent.copy(alpha = if (focused) 0.12f else 0.2f)).then(if (focused) Modifier else Modifier.border(u(1.5f), accent.copy(alpha = 0.8f), shape)))
            .then(if (focused) Modifier.background(HarborColors.Ink.copy(alpha = 0.2f)).border(u(2f), HarborColors.Ink, shape) else Modifier)
            .drawWithContent {
                drawContent()
                if (focused || here) {
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - bar.toPx() else 0f
                    drawRect(accent, Offset(x, 0f), Size(bar.toPx(), size.height), alpha = if (focused) 1f else 0.55f)
                }
            }
            .onPreviewKeyEvent { e -> okHeld(e, held, onDetails) }
            .clickable(interactionSource = source, indication = null) { if (playable) onPlay() else onDetails() }
            .padding(horizontal = u(12f)).alpha(if (playable) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        item.addon.manifest.let { AddonIcon(it.id, it.name, it.logo, u(27f)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(1.5f))) {
            suggested?.let { SuggestedLine(it, HarborColors.Ink, Modifier.padding(bottom = u(1.5f))) }
            // The release's own name: the badges already say its formats.
            NameText(remember(item.stream) { isolateLatin(releaseTitle(item.stream, line.heading)) }, color = HarborColors.Ink, fontSize = s(10.5f), lineHeight = s(13.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(3f))) {
                if (last) Text("Last played", color = HarborColors.Accent, fontSize = s(9f), lineHeight = s(12f), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(end = u(4f)))
                if (line.ready) Icon(Icons.Rounded.Bolt, null, tint = HarborColors.Accent, modifier = Modifier.size(u(10f)))
                Text(line.facts(), color = HarborColors.InkMuted, fontSize = s(9f), lineHeight = s(12f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val badges = remember(item.stream, settings) { shownBadges(item.stream, settings).filter { it != BadgeKind.NoLabel }.take(5) }
        // Said in words when its badge is turned off.
        if (badges.none { it.group == BadgeGroup.Resolution }) line.tier?.let { Text(it, color = HarborColors.Ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1) }
        badges.forEach { FormatBadge(it, u(12f), Modifier) }
        Box(Modifier.size(u(22f)).then(if (focused) Modifier.background(HarborColors.Ink, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
            Icon(if (playable) Icons.Rounded.PlayArrow else Icons.Rounded.Info, null, tint = if (focused) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(u(14f)))
        }
    }
}

/** "Suggested" in its own color, and why. */
@Composable
internal fun SuggestedLine(suggested: SuggestedSource, ink: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(6f))) {
        Text(
            "Suggested", color = HarborColors.OnAccent, fontSize = s(8f), lineHeight = s(10f), fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(u(4f))).background(HarborColors.Accent).padding(horizontal = u(6f), vertical = u(1.5f)),
        )
        Text(suggested.why.joinToString(" · ") { "\u2068${I18n.tr(it)}\u2069" }, color = ink, fontSize = s(8.5f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Counts the times this page came back to the front. */
@Composable
internal fun rememberResumes(): Int {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var count by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        var away = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) away = true
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_START && away) { away = false; count++ }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return count
}

/** What the addon says of the source under the ring, always in the same place and at the same height. */
@Composable
private fun Under(at: () -> RankedStream?, settings: AppSettings, debrid: DebridAccount?) {
    // Holding Down runs through the rows: the text follows once the ring rests.
    var resting by remember { mutableStateOf<RankedStream?>(null) }
    val now = at()
    LaunchedEffect(now) { if (resting != null) delay(150); resting = now }
    val body = if (settings.pickerFullDescription) 7 else 4
    Column(Modifier.padding(start = u(6f), end = TvInsets.Gutter).fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.Ink.copy(alpha = 0.12f)))
        Row(Modifier.fillMaxWidth().height(u(54f + 11.5f * body)).padding(top = u(10f), bottom = u(14f)), horizontalArrangement = Arrangement.spacedBy(u(12f))) {
            resting?.let { UnderText(it, settings, debrid, body) }
        }
    }
}

@Composable
private fun RowScope.UnderText(on: RankedStream, settings: AppSettings, debrid: DebridAccount?, body: Int) {
    val stream = on.stream
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(3f))) {
        val title = remember(on) { (stream.name ?: stream.behaviorHints?.filename ?: on.addon.manifest.name).trim().replace(Regex("\\s*\n\\s*"), "  ") }
        val text = remember(on) { listOfNotNull(stream.title, stream.description).joinToString("\n").trim() }
        NameText(isolateLatin(title), color = HarborColors.Ink, fontSize = s(10f), lineHeight = s(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        NameText(isolateLatin(text), color = HarborColors.InkMuted, fontSize = s(8.5f), lineHeight = s(11.5f), maxLines = body, overflow = TextOverflow.Ellipsis)
    }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(u(6f))) {
        val anime = LocalAnimeStreams.current
        val service = remember(on, debrid) { cachedOn(stream, debrid) }
        service?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(4f))) {
                Icon(Icons.Rounded.Check, null, tint = Green, modifier = Modifier.size(u(10f)))
                Text(it, color = HarborColors.Ink, fontSize = s(8.5f), fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(6f))) {
            val h = u(13f)
            (if (settings.showDubBadge) streamDubSub(stream, anime) else null)?.let { DubSubPill(it, h, Modifier) }
            if (anime && app.harbor.android.data.StreamBatch.fromBatch(stream)) BatchBadge(h, Modifier)
            LibraryVerificationBadge(stream, h)
            RuleBadges(stream, settings, h)
            EditionChip(stream, h, Modifier, shownBadges(stream, settings))
        }
        Spacer(Modifier.weight(1f))
        Text("Hold OK for details", color = HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Harbor PC's bp-stream-row: "In TorBox" for your own library, "Cached on TorBox" else. The service is your debrid account's, or the one the addon names. */
private fun cachedOn(stream: Stream, debrid: DebridAccount?): String? {
    if (facetValues(stream)[Facet.Availability] != "Cached") return null
    val service = stream.library?.service?.label ?: debrid?.service?.label ?: debridServiceIn("${stream.name.orEmpty()} ${stream.title.orEmpty()} ${stream.description.orEmpty()}")
    return when {
        service == null -> "Cached"
        Ranking.inLibrary(stream) -> I18n.with("In {name}", service.toString())
        else -> "Cached on $service"
    }
}
