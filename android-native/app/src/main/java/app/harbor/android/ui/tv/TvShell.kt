package app.harbor.android.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import app.harbor.android.Tab
import app.harbor.android.perf.Perf
import app.harbor.android.ui.BrowseView
import app.harbor.android.ui.HarborColors

/** The pages the TV bar sits over: its own destinations. Settings keeps its sidebar; sub-pages keep their headers. */
private val barRoutes = setOf(Tab.Home.route, Tab.Search.route, Tab.MyStuff.route, "discover", "collections", "calendar", "downloads", "plugins", "live", DETAIL_ROUTE, SERVICE_ROUTE, Tab.Profile.route)

/** The title page: Big Picture keeps its bar over it, with the backdrop running full-bleed underneath. */
private const val DETAIL_ROUTE = "detail/{type}/{id}"

/** A streaming service's page (bp-service.tsx): Big Picture rows with the spotlight, like Home. */
private const val SERVICE_ROUTE = "service/{key}"

/** Pages of bands (TvBandPage): their wash and rows run to the screen's edges, with the bar over them. */
private val bandRoutes = setOf("discover", "plugins", "live")

/** Full-screen pages without the bar that keep their own margins. */
private val gridRoutes = listOf("catalog/", "tmdbrow", "plugintitle/")

// Bound held-key work before focus search; fresh presses and activation pass through.
private class TvDpadRepeatGate {
    private var key = -1
    private var downTime = Long.MIN_VALUE
    private var acceptedAt = 0L

    fun consume(event: android.view.KeyEvent): Boolean {
        if (event.action != android.view.KeyEvent.ACTION_DOWN) return false
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT,
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> Unit
            else -> return false
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (event.repeatCount > 0) {
            if (now - event.eventTime > 120L) return true
            if (key == event.keyCode && downTime == event.downTime &&
                now - acceptedAt < 90L) return true
        }
        key = event.keyCode
        downTime = event.downTime
        acceptedAt = now
        return false
    }
}

/** One page's margins under the TV chrome, by its route (see TvShell). */
@Composable
internal fun TvPage(route: String?, content: @Composable () -> Unit) {
    if (!Perf.isTv) { content(); return }
    val showBar = route in barRoutes
    val side = showBar && app.harbor.android.ui.HarborDisplay.settings.tvNavSide == "left"
    // Midwinter draws its own backdrop edge to edge and keeps its content in the gutter, as Home does.
    val fullBleed = route == Tab.Home.route || route == DETAIL_ROUTE || route == SERVICE_ROUTE || route?.startsWith("streams/") == true ||
        route == "midwinter" || route in bandRoutes || gridRoutes.any { route?.startsWith(it) == true }
    Box(
        Modifier.fillMaxSize().then(
            when {
                // The side bar takes the left edge; pages start to its right and run to the top.
                side && fullBleed -> Modifier.padding(start = TvSideWidth + TvInsets.SafeX)
                side -> Modifier.padding(start = TvSideWidth + TvInsets.SafeX + 8.dp, end = TvInsets.SafeX, bottom = TvInsets.SafeY, top = TvInsets.SafeY)
                fullBleed -> Modifier
                else -> Modifier.padding(
                    start = TvInsets.SafeX, end = TvInsets.SafeX, bottom = TvInsets.SafeY,
                    top = if (showBar) TvInsets.BarHeight else TvInsets.SafeY,
                )
            },
        ),
    ) { content() }
}

/**
 * What scrolls up under the top bar fades out just below it, leaving the page's picture whole. Only the
 * fading strip is drawn through a layer: one for the whole list is too much for a weak TV.
 */
internal fun Modifier.fadesUnderTopBar(list: androidx.compose.foundation.lazy.LazyListState): Modifier = drawWithContent {
    if (!list.canScrollBackward || app.harbor.android.ui.HarborDisplay.settings.tvNavSide == "left") {
        drawContent()
        return@drawWithContent
    }
    val from = (TvInsets.BarHeight - 14.dp).toPx()
    val until = (TvInsets.BarHeight + 22.dp).toPx()
    clipRect(top = until) { this@drawWithContent.drawContent() }
    val strip = androidx.compose.ui.geometry.Rect(0f, from, size.width, until)
    drawContext.canvas.saveLayer(strip, androidx.compose.ui.graphics.Paint())
    clipRect(top = from, bottom = until) { this@drawWithContent.drawContent() }
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = from, endY = until),
        topLeft = strip.topLeft, size = strip.size, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
    )
    drawContext.canvas.restore()
}

/**
 * The TV chrome: Big Picture's top bar over the page. Home runs full-bleed under the bar (its hero
 * owns the 56 dp gutter); every other page sits inside the 5% title-safe area, below the bar when
 * it shows. Back on Home moves focus up to the bar's active tab.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TvShell(
    route: String?,
    view: BrowseView,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
    onProfile: () -> Unit,
    content: @Composable () -> Unit,
) {
    val repeatGate = remember(route) { TvDpadRepeatGate() }
    val state = rememberTvNavState()
    val contentFocus = remember { FocusRequester() }
    var barFocused by remember { mutableStateOf(false) }
    val showBar = route in barRoutes
    // Settings → Home → Menu position: Big Picture's top bar, or the menu down the left side.
    val side = showBar && app.harbor.android.ui.HarborDisplay.settings.tvNavSide == "left"
    val home = route == Tab.Home.route
    // Pages that draw their own ambient backdrop under the bar.
    val fullBleed = home || route == DETAIL_ROUTE || route == SERVICE_ROUTE || route?.startsWith("streams/") == true

    // A removed bar sends no focus change, so forget its focus when it hides.
    androidx.compose.runtime.LaunchedEffect(showBar) { if (!showBar) barFocused = false }
    // Registered before the page's own handlers, so a page's sheet or the NavHost's pop goes first.
    BackHandler(enabled = home && !barFocused) { state.focusActive() }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        !Perf.motion && repeatGate.consume(it.nativeKeyEvent)
    }) {
        // Each page takes its own margins (TvPage): a page on its way out keeps its layout, rather than
        // being drawn for a frame in the next page's (Discover filling the screen on the way to Home).
        Box(
            Modifier.fillMaxSize()
                .focusRequester(contentFocus)
                .focusGroup(),
        ) {
            // Lists follow the remote at once on a slow TV (see tvScrollSpec); pages with their own rule override it.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides TvDefaultScroll) { content() }
        }
        if (side) {
            TvSideBar(
                route, view, state,
                onSelect = onSelect, onView = onView, onPage = onPage, onProfile = onProfile,
                onExitRight = { runCatching { contentFocus.requestFocus() } },
                modifier = Modifier.onFocusChanged { barFocused = it.hasFocus },
            )
        } else if (showBar) {
            // Home's backdrop runs under the bar: one Canvas-to-clear fill keeps the tabs legible.
            // Always drawn (one flat gradient is cheap, and without it the hero's meta row collides
            // with the icons at 3 m even on the low-end profile).
            // Big Picture's home paints this fade inside its backdrop's layer (TvAmbient): one pass fewer.
            if (fullBleed && !home && route != SERVICE_ROUTE) {
                // Big Picture's TOP_FADE: the backdrop still shows through under the bar. The title page's
                // own text fades out before it gets here (fadesUnderTopBar), so the picture needs no solid band.
                Box(
                    Modifier.fillMaxWidth().height(TvInsets.BarHeight + 24.dp)
                        .background(Brush.verticalGradient(0f to Color(0xCC0E0F11), 1f to Color.Transparent)),
                )
            }
            TvNavBar(
                route, view, state,
                onSelect = onSelect, onView = onView, onPage = onPage, onProfile = onProfile,
                onExitDown = { runCatching { contentFocus.requestFocus() } },
                modifier = Modifier.onFocusChanged { barFocused = it.hasFocus },
            )
        }
    }
}
