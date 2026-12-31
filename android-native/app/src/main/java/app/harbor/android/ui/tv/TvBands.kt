package app.harbor.android.ui.tv

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.derivedStateOf
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.DeviceTier
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// Big Picture's page of bands (bp-discover.tsx with bp-rail): one heading that names whichever band
// holds the ring, over a rail of bands that slides so the active one always sits right under it.

/** One band: what the heading says while it holds the ring, and its cells. */
internal class TvBand(
    val key: String,
    val eyebrow: String,
    val title: String,
    val blurb: String?,
    val cellKeys: List<String>,
    val spacing: Float = 10f,
    /** The cell that takes the ring the first time the band is entered. */
    val start: Int = 0,
    /** The colour a cell washes the page with while it holds the ring. */
    val tint: (Int) -> Color? = { null },
    val cell: @Composable (index: Int, focus: FocusRequester, onFocused: () -> Unit) -> Unit,
)

/** Asks for the ring, a few frames long: what's asked may still be coming into view. */
private suspend fun FocusRequester.take() {
    for (attempt in 0 until 20) {
        if (runCatching { requestFocus() }.isSuccess) return
        delay(16)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvBandPage(bands: List<TvBand>) {
    if (bands.isEmpty()) return
    val current by rememberUpdatedState(bands)
    // By key, not position, and kept across a trip to another page: Back returns to the same cell.
    var activeKey by rememberSaveable { mutableStateOf<String?>(null) }
    var focusBand by remember { mutableStateOf<String?>(null) }
    var settled by remember { mutableStateOf(false) }
    var focusedTint by remember { mutableStateOf<Color?>(null) }
    // Read by the heading and by each band for itself: moving the ring doesn't build the whole page again.
    val activeRow = remember { derivedStateOf { current.indexOfFirst { it.key == activeKey }.coerceAtLeast(0) } }

    LaunchedEffect(Unit) {
        TvReturnFocus.clearIf(TvReturnFocus.target)
        val saved = activeKey
        // The band you left may still be loading.
        if (saved != null) withTimeoutOrNull(2_500) { snapshotFlow { current.any { it.key == saved } }.first { it } }
        focusBand = saved?.takeIf { key -> current.any { it.key == key } } ?: current.first().key
        settled = true
    }
    // The band holding the ring went away (a search was cleared): the first takes it. Asked through
    // derivedStateOf, so a move to another band doesn't build the whole page again.
    val activePresent by remember { derivedStateOf { current.any { it.key == activeKey } } }
    LaunchedEffect(settled, activePresent) {
        if (settled && activeKey != null && current.none { it.key == activeKey }) {
            activeKey = null
            focusBand = current.first().key
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        TvBandWash { focusedTint }
        val top = tvPageTop()
        TvBandHeading({ current[activeRow.value.coerceAtMost(current.lastIndex)] }, Modifier.padding(top = top))
        val listState = rememberLazyListState()
        val drawn = rememberRowsIn(bands, Unit)
        LaunchedEffect(Unit) {
            snapshotFlow { activeRow.value }.collectLatest { if (Perf.motion) listState.animateScrollToItem(it) else listState.scrollToItem(it) }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoScroll) {
            LazyColumn(
                state = listState,
                userScrollEnabled = false,
                verticalArrangement = Arrangement.spacedBy(u(12f)),
                contentPadding = PaddingValues(bottom = maxHeight),
                modifier = Modifier.fillMaxSize().padding(top = top + u(75f)),
            ) {
                itemsIndexed(drawn, key = { _, b -> b.key }) { index, band ->
                    val position by remember(index) { derivedStateOf { index.compareTo(activeRow.value) } }
                    val shade = if (position < 0) 0f else if (position > 0) 0.42f else 1f
                    // Read while drawing: read here, each frame of the fade composed the band again.
                    val alpha = if (Perf.motion) animateFloatAsState(shade, tween(160), label = "bandfade") else null
                    Box(
                        Modifier.graphicsLayer { this.alpha = alpha?.value ?: shade; compositingStrategy = CompositingStrategy.ModulateAlpha }
                            .onFocusChanged { if (it.hasFocus) activeKey = band.key }
                            .onPreviewKeyEvent { e ->
                                // The band above has scrolled out of the rail, so it's asked for the ring by hand.
                                if (index > 0 && e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == KeyEvent.KEYCODE_DPAD_UP) {
                                    val above = bands[index - 1].key
                                    activeKey = above
                                    focusBand = above
                                    true
                                } else false
                            },
                    ) {
                        TvBandRow(band, focusBand == band.key, onFocusTaken = { focusBand = null }, onCell = { focusedTint = band.tint(it) })
                    }
                }
            }
        }
        TvFloor()
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
    }
}

@Composable
private fun TvBandWash(tint: () -> Color?) = TvWash(tint())

@Composable
private fun TvBandHeading(band: () -> TvBand, modifier: Modifier) = band().let { TvHeading(it.eyebrow, it.title, it.blurb, modifier) }

/**
 * A new page's rows, let in one a frame: the first is up at once, instead of the whole screen's cards
 * being built in a single long frame. A page you come back to has all of them, to find its place.
 */
@Composable
internal fun <T> rememberRowsIn(rows: List<T>, page: Any?): List<T> {
    var all by rememberSaveable(page) { mutableStateOf(false) }
    var count by remember(page) { mutableIntStateOf(1) }
    if (!all) LaunchedEffect(page) {
        repeat(4) { withFrameNanos { }; count++ }
        all = true
    }
    return if (all) rows else remember(rows, count) { rows.take(count) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvBandRow(band: TvBand, takeFocus: Boolean, onFocusTaken: () -> Unit, onCell: (Int) -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val count = band.cellKeys.size
    // Kept while the band is out of the rail, so coming back lands on the cell you left.
    var focused by rememberSaveable { mutableIntStateOf(-1) }
    val requesters = remember { mutableMapOf<Int, FocusRequester>() }
    val rowState = rememberLazyListState()
    if (takeFocus) LaunchedEffect(Unit) {
        val target = (if (focused >= 0) focused else band.start).coerceIn(0, (count - 1).coerceAtLeast(0))
        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == target }) rowState.scrollToItem(target)
        requesters.getOrPut(target) { FocusRequester() }.take()
        onFocusTaken()
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember { startAligned(0f) }) {
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(start = TvInsets.Gutter, end = TvInsets.Gutter, top = u(9f), bottom = u(12f)),
            horizontalArrangement = Arrangement.spacedBy(u(band.spacing)),
            modifier = Modifier.onPreviewKeyEvent { e ->
                // Right on the last cell stays there, rather than slipping into the band below.
                e.type == KeyEventType.KeyDown && focused == count - 1 &&
                    e.key.nativeKeyCode == (if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            },
        ) {
            items(count, key = { band.cellKeys[it] }) { i ->
                band.cell(i, remember(i) { requesters.getOrPut(i) { FocusRequester() } }) { focused = i; onCell(i) }
            }
        }
    }
}

/** Where a page's own content starts. */
@Composable
internal fun tvPageTop(): Dp = TvInsets.SafeY + u(8f)

/** A page's heading (bp-discover's hero): a small label, the title in the display font, a line under it. */
@Composable
internal fun TvHeading(eyebrow: String, title: String, blurb: String?, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = TvInsets.Gutter), verticalArrangement = Arrangement.spacedBy(u(2.5f))) {
        Text(
            I18n.tr(eyebrow).uppercase(), color = HarborColors.InkSubtle, fontSize = s(8f), fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            title, color = HarborColors.Ink, fontSize = s(25f), lineHeight = s(28f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (!blurb.isNullOrBlank()) Text(
            blurb, color = HarborColors.InkMuted, fontSize = s(10.5f), lineHeight = s(14f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = u(700f)),
        )
    }
}

/** The page's colour wash (bp-discover-wash): the canvas, tinted by the focused cell from the top corner. */
@Composable
internal fun TvWash(tint: Color?) {
    val low = Perf.tier == DeviceTier.LOW
    var settled by remember { mutableStateOf(tint) }
    LaunchedEffect(tint) {
        // Scrubbing along a band doesn't repaint the page for every cell.
        if (low) delay(200)
        settled = tint
    }
    val colour = animateColorAsState(settled ?: HarborColors.Raised, if (Perf.motion) tween(420) else snap(), label = "wash")
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val page = Brush.verticalGradient(0f to HarborColors.Canvas, 0.52f to Void, 1f to Void, endY = size.height)
            val corner = Brush.radialGradient(
                0f to HarborColors.Elevated.copy(alpha = 0.58f), 1f to Color.Transparent,
                center = Offset(size.width * 0.06f, -size.height * 0.12f), radius = size.width * 0.62f,
            )
            val glow = Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.26f), 1f to Color.Transparent,
                center = Offset(size.width * 0.12f, 0f), radius = size.width * 0.68f,
            )
            val slant = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.12f), 0.46f to Color.Transparent,
                start = Offset.Zero, end = Offset(size.width, size.height),
            )
            // Painted once: a change of colour only tints the second picture, instead of drawing four
            // full-screen gradients again on every frame of the fade.
            val still = smallPicture("page") { drawRect(page); drawRect(corner) }
            val wash = smallPicture("page wash") { drawRect(glow); drawRect(slant) }
            onDrawBehind { drawSmall(still); drawSmall(wash, colour.value) }
        },
    )
}

/** The fade the hint bar sits on, so the rows under it never fight its text. */
@Composable
internal fun BoxScope.TvFloor() {
    Box(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(u(64f))
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Void.copy(alpha = 0.78f), 1f to Void.copy(alpha = 0.92f))),
    )
}

/** The cell that closes a band with its way in (bp-lead-tile): the action over the band's name. */
@Composable
internal fun TvLeadTile(label: String, action: String, width: Dp, ratio: Float, focus: FocusRequester, tint: Color? = null, onFocused: () -> Unit, onClick: () -> Unit) {
    TvTileBox(width, ratio, u(6f), focus, onFocused, onClick) { _ ->
        if (tint != null) Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to tint.copy(alpha = 0.2f), 0.68f to Color.Transparent)))
        Column(Modifier.align(Alignment.BottomStart).padding(u(9f)), verticalArrangement = Arrangement.spacedBy(u(2f))) {
            Text(
                label, color = HarborColors.Ink, fontSize = s(12.5f), lineHeight = s(14.5f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
            )
            Text(
                I18n.tr(action).uppercase(), color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A grid page (bp-genre-grid): the heading over a wash, then six posters a row. The ring starts on
 * the first and, after Back from a title, returns to the one you opened.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvGridPage(
    eyebrow: String,
    title: String,
    blurb: String?,
    keys: List<String>,
    state: LazyGridState,
    tint: Color? = null,
    /** Shown in place of the grid while it's empty. */
    empty: @Composable () -> Unit,
    cell: @Composable (index: Int, width: Dp, focus: FocusRequester, onFocused: () -> Unit) -> Unit,
) = withUnit {
    var last by rememberSaveable { mutableIntStateOf(0) }
    val requesters = remember { mutableMapOf<Int, FocusRequester>() }
    LaunchedEffect(keys.isNotEmpty()) {
        if (keys.isEmpty()) return@LaunchedEffect
        TvReturnFocus.clearIf(TvReturnFocus.target)
        val target = last.coerceIn(0, keys.lastIndex)
        if (state.layoutInfo.visibleItemsInfo.none { it.index == target }) state.scrollToItem(target)
        requesters.getOrPut(target) { FocusRequester() }.take()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        TvWash(tint)
        val gap = u(18f)
        val width = (maxWidth - TvInsets.Gutter * 2 - gap * 5) / 6
        Column {
            TvHeading(eyebrow, title, blurb, Modifier.padding(top = tvPageTop() + u(6f)))
            Spacer(Modifier.height(u(8f)))
            if (keys.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { empty() }
            else {
                val density = LocalDensity.current
                val topPx = with(density) { u(8f).toPx() }
                val bottomPx = with(density) { u(46f).toPx() }
                CompositionLocalProvider(LocalBringIntoViewSpec provides remember(topPx, bottomPx) { tvPageScroll(topPx, bottomPx) }) {
                    LazyVerticalGrid(
                        GridCells.Fixed(6), state = state,
                        contentPadding = PaddingValues(start = TvInsets.Gutter, end = TvInsets.Gutter, top = u(10f), bottom = u(60f)),
                        horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        items(keys.size, key = { keys[it] }) { i ->
                            cell(i, width, remember(i) { requesters.getOrPut(i) { FocusRequester() } }) { last = i }
                        }
                    }
                }
            }
        }
        TvFloor()
        HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
    }
}
