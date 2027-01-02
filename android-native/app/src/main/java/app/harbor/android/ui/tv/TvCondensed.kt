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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Downloads
import app.harbor.android.data.Meta
import app.harbor.android.data.Playback
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Stream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.BadgeKind
import app.harbor.android.ui.CondensedPicks
import app.harbor.android.ui.EditionChip
import app.harbor.android.ui.FilterGroup
import app.harbor.android.ui.FormatBadge
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LibraryVerificationBadge
import app.harbor.android.ui.RuleBadges
import app.harbor.android.ui.SourceHeroName
import app.harbor.android.ui.SourceLine
import app.harbor.android.ui.SuggestedSource
import app.harbor.android.ui.TvConnecting
import app.harbor.android.ui.condensedPicks
import app.harbor.android.ui.flagsIn
import app.harbor.android.ui.isolateLatin
import app.harbor.android.ui.leading
import app.harbor.android.ui.playableHere
import app.harbor.android.ui.releaseTitle
import app.harbor.android.ui.rememberContinueWatchingArtwork
import app.harbor.android.ui.shownBadges
import app.harbor.android.ui.sizeLabel
import app.harbor.android.ui.sourceLine
import app.harbor.android.ui.steadyOrder
import app.harbor.android.ui.suggestionFor
import app.harbor.android.ui.tierOf
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import java.util.Collections
import java.util.IdentityHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/*
 * The Condensed picker for a television: the phone page's parts (art, best source, quality switch,
 * every source below) laid out for a remote. Big Picture has no such page on Harbor PC, so it is a
 * choice in Settings and the list of cards stays the default.
 */

/** The list in its order and the source each quality stands for, worked out away from the main thread. */
private class CondensedList(val items: List<RankedStream>, val picks: CondensedPicks, val suggested: SuggestedSource?)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvCondensedPage(
    repository: Repository,
    settings: AppSettings,
    meta: Meta?,
    settled: Boolean,
    name: String,
    episode: String?,
    /** Null until the first addon answers. */
    all: List<RankedStream>?,
    shown: List<RankedStream>,
    loading: Boolean,
    offline: Boolean,
    hasDebrid: Boolean,
    last: RankedStream?,
    tier: String?,
    onTier: (String) -> Unit,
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
    val config = LocalConfiguration.current
    val unit = (config.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    val state = rememberLazyListState()
    val play = remember { FocusRequester() }
    val origin = remember { FocusRequester() }
    // The row a source was started from: focus goes back to it when its link fails or is cancelled.
    var started by remember { mutableStateOf<RankedStream?>(null) }
    var details by remember { mutableStateOf<RankedStream?>(null) }
    var filtersOpen by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf<String?>(null) }
    var sortOpen by remember { mutableStateOf(false) }

    // A slow TV takes milliseconds per source to read its text, and a title can have 900.
    val lines = remember { Collections.synchronizedMap(IdentityHashMap<Stream, SourceLine>()) }
    var list by remember { mutableStateOf<CondensedList?>(null) }
    // The row under the ring, while it is in the list. Its place, and its neighbours', then stay as they are.
    var held by remember { mutableStateOf<String?>(null) }
    val covered = connecting != null || status != null
    // Back from the player the connection may be known better, and a source may have failed.
    val resumed = rememberResumes()
    LaunchedEffect(shown, held == null, sort, last, hasDebrid, settings.torrentsDisabled, settings.directTorrentStream, settings.loadingGroup.tvSuggestedSource, resumed, covered) {
        if (shown.isEmpty()) { list = null; return@LaunchedEffect }
        val rows = list?.items.takeIf { held != null }
        val on = held
        val next = withContext(Dispatchers.Default) {
            condensedPicks(shown, last) { playableHere(it, settings, hasDebrid) }?.let { picks ->
                val suggested = suggestionFor(shown, settings, hasDebrid)
                val order = (sort?.let { Ranking.sourceOrder(shown, it) } ?: shown).leading(suggested)
                CondensedList(rows?.let { steadyOrder(it, order, on, Playback::rowKey) } ?: order, picks.opening(suggested?.item), suggested)
            }
        }
        list = next
        withContext(Dispatchers.Default) {
            next?.items?.forEach { ensureActive(); lines.getOrPut(it.stream) { sourceLine(it, hasDebrid) } }
        }
    }
    val ready = list?.takeIf { shown.isNotEmpty() }
    val busy = all == null || (loading && shown.isEmpty()) || (ready == null && shown.isNotEmpty())

    val start: (RankedStream, Boolean) -> Unit = { item, fromRow -> started = item.takeIf { fromRow }; onPlay(item) }

    CompositionLocalProvider(LocalUnit provides unit) {
        val px = LocalDensity.current
        val top = with(px) { u(24f).toPx() }
        val bottom = with(px) { u(34f).toPx() }
        Box(
            Modifier.fillMaxSize().background(Void).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && ready != null && e.nativeKeyEvent.repeatCount == 0 && (e.key == Key.DirectionDown || e.key == Key.DirectionUp || e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) onBrowse()
                false
            },
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(top, bottom) { tvPageScroll(top, bottom) }) {
                LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = u(40f)), verticalArrangement = Arrangement.spacedBy(u(6f))) {
                    item(key = "hero") {
                        TvHeroFocusRoot(state) {
                            Box(Modifier.onFocusChanged { if (it.hasFocus) held = null }.fillMaxWidth().height((config.screenHeightDp * 0.66f).dp)) {
                                HeroArt(meta)
                                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = TvInsets.Gutter), verticalArrangement = Arrangement.spacedBy(u(9f))) {
                                    SourceHeroName(repository, meta, settled, name, false, (config.screenHeightDp * 0.5f).dp)
                                    val facts = listOfNotNull(meta?.year, meta?.genres.orEmpty().take(3).joinToString(", ") { I18n.tr(it) }.ifEmpty { null }, episode)
                                    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = HarborColors.InkMuted, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val pick = ready?.picks?.pick(tier)
                                    ready?.suggested?.takeIf { it.item === pick }?.let { SuggestedLine(it, HarborColors.Ink) }
                                    // Kept at one height, so the buttons don't move as sources arrive.
                                    Box(Modifier.heightIn(min = u(18f)), contentAlignment = Alignment.CenterStart) {
                                        if (pick != null) PickTags(pick, pick === last, lines[pick.stream] ?: remember(pick) { sourceLine(pick, hasDebrid) }, settings)
                                    }
                                    val playable = pick != null && playableHere(pick.stream, settings, hasDebrid)
                                    Row(Modifier.padding(top = u(2f)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                                        val current = pick?.let { remember(it) { tierOf(it.stream) } }
                                        // Always there, so focus has a place from the first frame and through a refresh.
                                        TvPageButton(
                                            when {
                                                busy -> "Looking for sources…"
                                                pick != null -> if (playable) listOfNotNull(I18n.tr("Play"), current).joinToString(" ") else "Can't play here"
                                                activeFilters > 0 -> "Clear filters"
                                                else -> "Try again"
                                            },
                                            if (playable && !busy) Icons.Rounded.PlayArrow else null, Modifier.focusRequester(play).widthIn(min = u(128f)), tall = true,
                                        ) {
                                            when {
                                                busy -> {}
                                                pick != null -> if (playable) start(pick, false) else details = pick
                                                activeFilters > 0 -> onClearFilters()
                                                else -> onRefresh()
                                            }
                                        }
                                        if (pick != null) TvPageButton(null, Icons.Rounded.Info, tall = true, description = "Source details") { details = pick }
                                        if (!all.isNullOrEmpty()) TvPageButton(if (activeFilters > 0) "$activeFilters" else null, Icons.Rounded.Tune, tall = true, description = "Filters") { filtersOpen = true }
                                        // Beside the others: a remote going up from the wide rows passes over a button in the list's corner.
                                        if (pick != null) TvPageButton(null, Icons.AutoMirrored.Rounded.Sort, tall = true, description = "Sort") { sortOpen = true }
                                        if (busy || !all.isNullOrEmpty()) TvPageButton(null, Icons.Rounded.Refresh, tall = true, description = "Refresh", onClick = onRefresh)
                                        val tiers = ready?.picks?.byTier.orEmpty()
                                        if (tiers.size > 1) {
                                            Spacer(Modifier.width(u(8f)))
                                            Row(
                                                Modifier.clip(RoundedCornerShape(u(8f))).background(HarborColors.Ink.copy(alpha = 0.08f)).padding(u(3f)),
                                                horizontalArrangement = Arrangement.spacedBy(u(3f)),
                                            ) {
                                                tiers.forEach { (label, item) -> QualityTab(label, remember(item) { sizeLabel(item.stream) }, label == current) { onTier(label) } }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    error?.let { message -> item(key = "error") { Text(message, color = Color(0xFFE57373), fontSize = s(9.5f), modifier = Modifier.padding(horizontal = TvInsets.Gutter, vertical = u(4f))) } }
                    if (ready == null) {
                        if (!busy) item(key = "empty") {
                            Text(
                                if (!all.isNullOrEmpty()) "No source matches these filters." else if (offline) "${app.harbor.android.ui.OFFLINE_TITLE}. ${app.harbor.android.ui.OFFLINE_TEXT}" else "Your stream addons found nothing for this title.",
                                color = HarborColors.InkMuted, fontSize = s(11f), modifier = Modifier.padding(horizontal = TvInsets.Gutter, vertical = u(14f)),
                            )
                        }
                    } else {
                        item(key = "head") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = TvInsets.Gutter).padding(top = u(12f), bottom = u(4f)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                                Text("All sources", color = HarborColors.Ink, fontSize = s(13f), fontWeight = FontWeight.Bold)
                                Text("${ready.items.size}", color = HarborColors.InkSubtle, fontSize = s(10f), fontWeight = FontWeight.SemiBold)
                                Ranking.sourceSorts[sort]?.let { Text(it, color = HarborColors.InkSubtle, fontSize = s(9f), fontWeight = FontWeight.Medium) }
                                if (loading) Text("Still looking…", color = HarborColors.InkSubtle, fontSize = s(9f), fontWeight = FontWeight.Medium)
                                Spacer(Modifier.weight(1f))
                                Text("Hold OK for details", color = HarborColors.InkSubtle, fontSize = s(9f), fontWeight = FontWeight.Medium)
                            }
                        }
                        items(ready.items, key = { Playback.rowKey(it) }) { item ->
                            SourceRow(
                                lines[item.stream] ?: remember(item) { sourceLine(item, hasDebrid) }, item, settings, item === last, ready.suggested?.takeIf { it.key == Playback.rowKey(item) }, playableHere(item.stream, settings, hasDebrid),
                                Modifier.onFocusChanged { if (it.isFocused) held = Playback.rowKey(item) }.then(if (item === started) Modifier.focusRequester(origin) else Modifier), onDetails = { details = item },
                            ) { start(item, true) }
                        }
                    }
                }
            }
            if (connecting != null || status != null) TvConnecting(meta, connecting?.stream, status, onCancel)
        }
    }

    // Opens on Play. The list emptying under the ring (a refresh from a row) brings it back there too.
    LaunchedEffect(ready == null) { runCatching { if (ready == null || state.firstVisibleItemIndex == 0) play.requestFocus() } }
    // The Connecting screen holds focus while it is up.
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (wasCovered && !covered) {
            delay(50)
            if (started == null || runCatching { origin.requestFocus() }.isFailure) runCatching { play.requestFocus() }
        }
        wasCovered = covered
    }

    CompositionLocalProvider(LocalUnit provides unit) {
        details?.let { item -> TvSourceDetails(item, playableHere(item.stream, settings, hasDebrid), onClose = { details = null }, onDownload) { details = null; start(item, false) } }
        if (sortOpen) TvSortChoice(sort, { sortOpen = false }, onSort)
        val open = filters.firstOrNull { it.label == group }
        if (filtersOpen && open == null) {
            val clear = activeFilters > 0
            val rows = filters.map { g -> Triple(g.label, g.options.firstOrNull { it.first == g.value }?.second?.let { I18n.tr(it) } ?: I18n.tr("All"), false) } +
                if (clear) listOf(Triple("Clear filters", null, false)) else emptyList()
            TvChoiceDialog("Filters", rows, onClose = { filtersOpen = false }) { i ->
                if (i < filters.size) group = filters[i].label else { onClearFilters(); filtersOpen = false }
            }
        }
        if (filtersOpen && open != null) TvFilterChoice(open) { group = null }
    }
}

/** The title's text-free art across the top, dark where the words and buttons sit. */
@Composable
private fun HeroArt(meta: Meta?) {
    val context = LocalContext.current
    if (meta != null) {
        val art = rememberContinueWatchingArtwork(meta)
        val request = remember(art.image) { art.image?.let { ImageRequest.Builder(context).data(it).size(1280, 720).precision(Precision.INEXACT).build() } }
        if (request != null) AsyncImage(
            request, null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.5f),
            onError = { art.onError(it.result.request.data as? String) }, modifier = Modifier.fillMaxSize(),
        )
    }
    // The words sit on the right in Arabic, so the dark side does too.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Brush.horizontalGradient(0.35f to Color.Transparent, 1f to Void.copy(alpha = 0.85f))
        else Brush.horizontalGradient(0f to Void.copy(alpha = 0.85f), 0.65f to Color.Transparent)
    Box(
        Modifier.fillMaxSize().background(side)
            .background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Void)),
    )
}

/** "⚡ Instant · 5.3 GB", the format badges, the flags and the addon, on one line of the hero. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickTags(item: RankedStream, last: Boolean, line: SourceLine, settings: AppSettings) {
    val stream = item.stream
    val badges = remember(stream, settings) { shownBadges(stream, settings).filter { it != BadgeKind.NoLabel } }
    val flags = remember(stream) { flagsIn(stream).take(6) }
    val h = u(14f)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(u(8f)), verticalArrangement = Arrangement.spacedBy(u(4f)), maxLines = 2) {
        val middle = Modifier.align(Alignment.CenterVertically)
        if (last) Text("Last played", color = HarborColors.Accent, fontSize = s(9.5f), fontWeight = FontWeight.Bold, modifier = middle)
        Row(middle, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(3f))) {
            if (line.ready) Icon(Icons.Rounded.Bolt, null, tint = HarborColors.Accent, modifier = Modifier.size(u(12f)))
            Text(line.lead(), color = HarborColors.Ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1)
        }
        badges.forEach { FormatBadge(it, h, middle) }
        LibraryVerificationBadge(stream, h)
        RuleBadges(stream, settings, h)
        EditionChip(stream, h, middle, badges)
        flags.forEach { Text(it, fontSize = s(11f), modifier = middle) }
        NameText(item.addon.manifest.name, color = HarborColors.InkMuted, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = middle.widthIn(max = u(160f)))
    }
}

/** A Big Picture button: dim at rest, white with the ring on it. */
@Composable
private fun TvPageButton(
    label: String?, icon: ImageVector?, modifier: Modifier = Modifier, tall: Boolean = false, description: String? = null, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val mark = @Composable { icon?.let { Icon(it, description?.let { d -> I18n.tr(d) }, tint = ink, modifier = Modifier.size(u(if (tall) 14f else 11f))) } }
    Row(
        modifier.height(u(if (tall) 38f else 25f)).clip(RoundedCornerShape(u(if (tall) 8f else 13f))).background(if (focused) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.14f))
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = u(if (label == null) 12f else 14f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(6f), Alignment.CenterHorizontally),
    ) {
        mark()
        label?.let { Text(it, color = ink, fontSize = s(if (tall) 11.5f else 9.5f), fontWeight = FontWeight.Bold, maxLines = 1) }
    }
}

/** One quality: OK picks it. The one picked keeps an outline, so it can't be taken for the focused one. */
@Composable
private fun QualityTab(label: String, size: String?, on: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(6f))
    Column(
        Modifier.width(u(66f)).height(u(32f)).clip(shape).background(if (focused) HarborColors.Ink else if (on) HarborColors.Ink.copy(alpha = 0.2f) else Color.Transparent)
            .then(if (on && !focused) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.7f), shape) else Modifier)
            .semantics { selected = on }.clickable(interactionSource = source, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(label, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(10f), lineHeight = s(12f), fontWeight = FontWeight.Bold, maxLines = 1)
        size?.let { Text("\u2068$it\u2069", color = if (focused) HarborColors.Canvas.copy(alpha = 0.7f) else HarborColors.InkMuted, fontSize = s(7.5f), lineHeight = s(9.5f), fontWeight = FontWeight.Medium, maxLines = 1) }
    }
}

/** Holding OK on a row: [onHold] once, and letting go then doesn't press it. */
internal fun okHeld(e: KeyEvent, held: MutableIntState, onHold: () -> Unit): Boolean {
    if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return false
    return when {
        e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { held.intValue = 0; false }
        e.type == KeyEventType.KeyDown -> { if (held.intValue == 0) { held.intValue = 1; onHold() }; true }
        else -> held.intValue == 1
    }
}

@Composable
internal fun TvSortChoice(sort: String?, onClose: () -> Unit, onSort: (String?) -> Unit) {
    val orders = listOf<Pair<String?, String>>(null to "Default order") + Ranking.sourceSorts.toList()
    TvChoiceDialog("Sort", orders.map { (id, label) -> Triple(label, null, id == sort) }, onClose = onClose) { onSort(orders[it].first); onClose() }
}

/** One filter's choices. */
@Composable
internal fun TvFilterChoice(open: FilterGroup, onClose: () -> Unit) {
    // The source mode always has a value; every other filter can be off.
    val off = open.options.none { it.third == null }
    val rows = (if (off) listOf(Triple("All", null, open.value == null)) else emptyList()) + open.options.map { (id, label, n) -> Triple(label, n?.toString(), id == open.value) }
    TvChoiceDialog(open.label, rows, onClose = onClose) { i ->
        open.onPick(open.options.getOrNull(if (off) i - 1 else i)?.first)
        onClose()
    }
}

/** One source on one or two lines. OK plays it; holding OK shows everything its addon says of it. */
@Composable
private fun SourceRow(
    line: SourceLine, item: RankedStream, settings: AppSettings, last: Boolean, suggested: SuggestedSource?, playable: Boolean, modifier: Modifier, onDetails: () -> Unit, onPlay: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    val dim = if (focused) HarborColors.Canvas.copy(alpha = 0.7f) else HarborColors.InkMuted
    val held = remember { mutableIntStateOf(0) }
    Row(
        Modifier.padding(horizontal = TvInsets.Gutter).fillMaxWidth().then(modifier).heightIn(min = u(42f)).clip(RoundedCornerShape(u(8f)))
            .background(if (focused) HarborColors.Ink else Panel)
            .then(if (suggested == null || focused) Modifier else Modifier.background(HarborColors.Accent.copy(alpha = 0.2f)).border(u(1.5f), HarborColors.Accent.copy(alpha = 0.8f), RoundedCornerShape(u(8f))))
            .onPreviewKeyEvent { e -> okHeld(e, held, onDetails) }
            .clickable(interactionSource = source, indication = null) { if (playable) onPlay() else onDetails() }
            .padding(horizontal = u(14f), vertical = u(6f)).alpha(if (playable) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(12f)),
    ) {
        Text(line.tier ?: "–", color = ink, fontSize = s(11.5f), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(u(42f)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(1.5f))) {
            suggested?.let { SuggestedLine(it, ink, Modifier.padding(bottom = u(1.5f))) }
            Text(line.heading, color = ink, fontSize = s(10.5f), lineHeight = s(13.5f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(3f))) {
                if (line.ready) Icon(Icons.Rounded.Bolt, null, tint = if (focused) HarborColors.Canvas else HarborColors.Accent, modifier = Modifier.size(u(10f)))
                Text(line.facts(), color = dim, fontSize = s(9f), lineHeight = s(12f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (settings.showFilename) item.stream.behaviorHints?.filename?.let { Text(it, color = dim, fontSize = s(8f), lineHeight = s(11f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (last) Text("Last played", color = if (focused) HarborColors.Canvas else HarborColors.Accent, fontSize = s(9f), fontWeight = FontWeight.Bold)
        line.edition?.let { Text(it, color = dim, fontSize = s(8f), fontWeight = FontWeight.Bold, maxLines = 1) }
        Icon(if (playable) Icons.Rounded.PlayArrow else Icons.Rounded.Info, null, tint = ink, modifier = Modifier.size(u(15f)))
    }
}

/** Everything the addon says of a source, with Play and Download. */
@Composable
internal fun TvSourceDetails(item: RankedStream, playable: Boolean, onClose: () -> Unit, onDownload: (RankedStream, () -> Unit) -> Unit, onPlay: () -> Unit) {
    val stream = item.stream
    val first = remember { FocusRequester() }
    var saving by remember(item) { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(u(440f)).heightIn(max = u(470f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                Text("Source details", color = HarborColors.Ink, fontSize = s(16f), fontWeight = FontWeight.SemiBold)
                val title = remember(item) { releaseTitle(stream, item.addon.manifest.name) }
                val body = remember(item) { listOfNotNull(stream.name, stream.title, stream.description).joinToString("\n").trim().takeIf { it.isNotEmpty() && it != title } }
                Text(isolateLatin(title), color = HarborColors.Ink, fontSize = s(10.5f), lineHeight = s(14.5f), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                body?.let { Text(isolateLatin(it), color = HarborColors.InkMuted, fontSize = s(9.5f), lineHeight = s(13.5f), maxLines = 14, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                NameText(item.addon.manifest.name, color = HarborColors.InkSubtle, fontSize = s(9f), fontWeight = FontWeight.SemiBold)
                if (!playable) Text(
                    if (stream.infoHash != null) "Torrent: enable Local P2P streaming or add a debrid account in Settings" else "Not playable in Harbor yet",
                    color = Color(0xFFE57373), fontSize = s(9f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                    if (playable) TvPageButton("Play", Icons.Rounded.PlayArrow, Modifier.focusRequester(first)) { onPlay() }
                    if (Downloads.canSave(stream)) TvPageButton(if (saving) "Downloading" else "Download", null) { if (!saving) { saving = true; onDownload(item) { saving = false } } }
                    TvPageButton("Close", null, if (playable) Modifier else Modifier.focusRequester(first), onClick = onClose)
                }
            }
        }
    }
    // The dialog composes in its own window a frame later: ask until the button is there.
    LaunchedEffect(Unit) { repeat(15) { delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
}
