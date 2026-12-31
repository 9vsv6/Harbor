package app.harbor.android.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import app.harbor.android.Tab
import app.harbor.android.perf.Perf
import app.harbor.android.ui.BrowseView

/** The pages with the side bar: its own destinations, title pages and services. Sub-pages keep their headers. */
private val barRoutes = setOf(Tab.Home.route, Tab.Search.route, Tab.MyStuff.route, "discover", "collections", "calendar", "downloads", "devices", "plugins", "live", DETAIL_ROUTE, SERVICE_ROUTE, Tab.Profile.route)

/** The title page: the bar stays beside it. */
private const val DETAIL_ROUTE = "detail/{type}/{id}"

/** A streaming service's page (bp-service.tsx): Big Picture rows with the spotlight, like Home. */
private const val SERVICE_ROUTE = "service/{key}"

/** Pages of bands (TvBandPage): their wash and rows run to the screen's edges. */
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

/** One page's margins beside the TV's side bar, by its route (see TvShell). */
@Composable
internal fun TvPage(route: String?, content: @Composable () -> Unit) {
    if (!Perf.isTv) { content(); return }
    val side = route in barRoutes
    // Midwinter draws its own backdrop edge to edge and keeps its content in the gutter, as Home does.
    val fullBleed = route == Tab.Home.route || route == DETAIL_ROUTE || route == SERVICE_ROUTE || route?.startsWith("streams/") == true ||
        route == "midwinter" || route == "queue" || route in bandRoutes || gridRoutes.any { route?.startsWith(it) == true }
    Box(
        Modifier.fillMaxSize().then(
            when {
                // These pages keep their own gutter: they reach under the bar until that gutter leaves
                // their first card just clear of it.
                side && fullBleed -> Modifier.padding(start = TvInsets.RailEdge + PageGap - TvInsets.Gutter)
                side -> Modifier.padding(start = TvInsets.RailEdge + PageGap, end = TvInsets.SafeX, bottom = TvInsets.SafeY, top = TvInsets.SafeY)
                fullBleed -> Modifier
                else -> Modifier.padding(start = TvInsets.SafeX, end = TvInsets.SafeX, bottom = TvInsets.SafeY, top = TvInsets.SafeY)
            },
        ),
    ) { content() }
}

/** Between the side bar and the page's first card. */
private val PageGap = 20.dp

/**
 * The TV chrome: the side bar beside the page. A page never moves when the bar opens over it. Left from
 * a page's first card, or Back on Home, goes to the bar's active item.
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

    // Settings' icons, read once the first page has settled: opening it then only has to draw them.
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TvGlyphs.warm(app, settingsGlyphs) }
    }
    // A removed bar sends no focus change, so forget its focus when it hides.
    androidx.compose.runtime.LaunchedEffect(showBar) { if (!showBar) { barFocused = false; state.stray = false } }
    // A page takes the ring itself once it has something to select. One that hasn't after a moment is given it.
    androidx.compose.runtime.LaunchedEffect(state.stray, route) {
        while (state.stray) {
            kotlinx.coroutines.delay(1_000)
            if (state.stray) runCatching { contentFocus.requestFocus() }
        }
    }
    // Registered before the page's own handlers, so a page's sheet or the NavHost's pop goes first.
    BackHandler(enabled = route == Tab.Home.route && (!barFocused || state.stray)) { state.focusActive() }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        val key = it.nativeKeyEvent
        if (key.action == android.view.KeyEvent.ACTION_DOWN) { if (key.keyCode in ARROWS) state.moving() else state.acting() }
        !Perf.motion && repeatGate.consume(key)
    }) {
        // Each page takes its own margins (TvPage): a page on its way out keeps its layout, rather than
        // being drawn for a frame in the next page's (Discover filling the screen on the way to Home).
        Box(
            Modifier.fillMaxSize()
                .focusRequester(contentFocus)
                .focusGroup(),
        ) {
            // Lists follow the remote at once on a slow TV (see tvScrollSpec); pages with their own rule override it.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides TvDefaultScroll, LocalTvNav provides state) {
                // Every card's score badges share one set of keys.
                ProvideTvScoreKeys { content() }
            }
        }
        if (showBar) TvSideBar(
            route, view, state,
            onSelect = onSelect, onView = onView, onPage = onPage, onProfile = onProfile,
            onExit = { runCatching { contentFocus.requestFocus() } },
            modifier = Modifier.onFocusChanged { barFocused = it.hasFocus },
        )
    }
}
