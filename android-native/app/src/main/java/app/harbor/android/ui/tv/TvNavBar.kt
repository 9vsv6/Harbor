package app.harbor.android.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import app.harbor.android.i18n.NameText
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import app.harbor.android.i18n.Icon
import androidx.compose.material.icons.rounded.Person
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.HarborApp
import app.harbor.android.R
import app.harbor.android.Tab
import app.harbor.android.perf.Perf
import app.harbor.android.ui.BrowseView
import app.harbor.android.ui.ExtraPage
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborIndication
import kotlinx.coroutines.delay

/** Big Picture's ten-foot sizes on a 960x540 dp TV (bp-spec.md sections 1-2). */
object TvInsets {
    /** The title-safe area of a 960x540 dp screen, from Settings → Picture → Edge margin (5 % by default). */
    val SafeX get() = (HarborDisplay.settings.tvOverscan.coerceIn(0f, 0.05f) * 960).dp
    val SafeY get() = (HarborDisplay.settings.tvOverscan.coerceIn(0f, 0.05f) * 540).dp
    /** Content gutter: max(design gutter 56, SafeX + 8). */
    val Gutter get() = maxOf(56.dp, SafeX + 8.dp)
    /** Where the closed side bar ends. */
    val RailEdge get() = SafeX + RailWidth
}

/** The side bar: its icons alone while you browse, its names too while the ring is on it. */
private val RailWidth = 56.dp
private val PanelWidth = 226.dp
private val RowHeight = 40.dp
private val RowShape = RoundedCornerShape(10.dp)
private val RailColor = Color(0xFF0E0F11)
private val Danger = Color(0xFFE5484D)

/**
 * Where the side bar's focus goes when it is entered: always the active item. [focusActive] is how
 * Back on Home hands focus to the bar.
 */
class TvNavState {
    internal val requesters = HashMap<String, FocusRequester>()
    internal var activeKey: String = KEY_HOME

    internal fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }

    internal fun active(): FocusRequester = requesters[activeKey] ?: requester(KEY_HOME)

    private var movedAt = 0L

    /** An arrow was pressed, or Back on Home: the ring coming to the bar now is somebody's doing. */
    fun moving() { movedAt = android.os.SystemClock.uptimeMillis() }

    /** OK or Back: what goes to the bar after it wasn't sent there by the arrow before it. */
    fun acting() { movedAt = 0L }

    /**
     * Whether the ring was sent here. A page that goes away takes the ring with it, and the next one may still
     * be loading with nothing to select: Android then gives it to the first thing on screen, which is the bar.
     */
    internal fun sent(): Boolean = android.os.SystemClock.uptimeMillis() - movedAt < 600

    /** The ring is on the bar only because the page had nothing to hold it: the bar stays shut and shows no ring until the page takes it back. */
    var stray by mutableStateOf(false)
        internal set

    fun focusActive() {
        moving()
        stray = false
        runCatching { active().requestFocus() }
    }

    internal companion object {
        const val KEY_HOME = "home"
    }
}

/** Whether the page under the side bar has lost the ring (see [TvNavState.stray]). */
internal val LocalTvNav = androidx.compose.runtime.staticCompositionLocalOf<TvNavState?> { null }

@Composable
fun rememberTvNavState() = remember { TvNavState() }

private class NavItem(val key: String, val label: String, val glyph: Int, val on: Boolean, val onClick: () -> Unit)

/** The side bar's items: the everyday ones, those under More, and the gear at its foot. */
private class NavItems(val main: List<NavItem>, val more: List<NavItem>, val gear: NavItem)

private fun navItems(
    route: String?,
    view: BrowseView,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
): NavItems {
    val homeView = route == Tab.Home.route
    fun view(key: String, label: String, v: BrowseView) = NavItem(key, label, v.glyph, homeView && view == v) { onView(v) }
    fun tab(label: String, t: Tab) = NavItem(t.route, label, t.glyph, route == t.route) { onSelect(t) }
    fun page(p: ExtraPage) = NavItem(p.route, p.label, p.glyph, route == p.route || (p == ExtraPage.PluginsPage && route?.startsWith("plugintitle") == true)) { onPage(p.route) }
    return NavItems(
        main = buildList {
            add(view(TvNavState.KEY_HOME, "Home", BrowseView.Home))
            add(tab("Search", Tab.Search))
            add(page(ExtraPage.DiscoverPage))
            add(view("movies", "Movies", BrowseView.Movies))
            add(view("shows", "Shows", BrowseView.Shows))
            if (!HarborDisplay.settings.hideAnime) add(view("anime", "Anime", BrowseView.Anime))
            add(tab("Library", Tab.MyStuff))
        },
        more = buildList {
            if (HarborDisplay.settings.navShown("live")) add(page(ExtraPage.LivePage))
            add(page(ExtraPage.CollectionsPage))
            add(page(ExtraPage.CalendarPage))
            add(page(ExtraPage.DownloadsPage))
            if (app.harbor.android.data.KidsFilter.activeKid == null) add(page(ExtraPage.DevicesPage))
            // As the phone's bar: shown unless turned off (Settings → Home → Menu · Plugins), so a TV can
            // reach the page, and its setup, before anything is installed.
            if (HarborDisplay.settings.navShown("plugins")) add(page(ExtraPage.PluginsPage))
        },
        gear = tab("Settings", Tab.Profile),
    )
}

/**
 * The TV's menu, down the left side. While you browse it is a slim column of icons; with the ring on it,
 * it opens over the page (which never moves) and names every item. OK opens an item; Right, or OK on
 * the page you are on, goes back to the page. The pages used less wait under More.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvSideBar(
    route: String?,
    view: BrowseView,
    state: TvNavState,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
    onProfile: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = (LocalContext.current.applicationContext as HarborApp).repository
    val profile = repository.activeProfile.collectAsState().value
    // The same items until something about them changes, so their rows can be skipped.
    val select by rememberUpdatedState(onSelect)
    val pickView by rememberUpdatedState(onView)
    val pickPage by rememberUpdatedState(onPage)
    val settings = HarborDisplay.settings
    val items = remember(route, view, settings) { navItems(route, view, { select(it) }, { pickView(it) }, { pickPage(it) }) }
    var held by remember { mutableStateOf(false) }
    // Picking a page folds the bar at once. The page usually takes the ring; one with nothing to select
    // leaves it here, on the slim bar, until the next press opens it again.
    var picked by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val open = (held || more) && !picked && !state.stray
    val inMore = items.more.any { it.on }
    state.activeKey = when {
        inMore && !more -> KEY_MORE
        else -> (items.main + items.more + items.gear).firstOrNull { it.on }?.key ?: TvNavState.KEY_HOME
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val focusManager = LocalFocusManager.current
    val firstMore = items.more.firstOrNull()?.key
    // Opening More moves to its first page: on a short screen they start below the fold.
    LaunchedEffect(more) {
        if (!more || firstMore == null) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { state.requester(firstMore).requestFocus() }
    }
    BackHandler(enabled = open && more) {
        runCatching { state.requester(KEY_MORE).requestFocus() }
        more = false
    }
    val width = TvInsets.SafeX + if (open) PanelWidth else RailWidth
    // Perf.motion is fixed for the process, so this branch never changes between compositions.
    val shown = if (Perf.motion) animateDpAsState(width, tween(if (open) 200 else 160), label = "tvSide") else rememberUpdatedState(width)
    val online = rememberOnline()

    @Composable
    fun Item(item: NavItem) {
        // Read when pressed, so a row whose looks stay the same isn't drawn again with every change of page.
        val now by rememberUpdatedState(item)
        val all by rememberUpdatedState(items)
        val exit by rememberUpdatedState(onExit)
        val glyph = item.glyph
        SideRow(item.label, item.on, open, !state.stray, state.requester(item.key), { tint -> Icon(tvGlyph(glyph), null, tint = tint, modifier = Modifier.size(22.dp)) }) {
            if (now.on) exit() else {
                // The slim bar has no room for More's pages: the ring moves to More before its item goes.
                if (more && all.more.any { it.key == now.key }) runCatching { state.requester(KEY_MORE).requestFocus() }
                picked = true; more = false; now.onClick()
            }
        }
    }

    if (open) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
    Column(
        // Read while laying out: the bar slides without its rows being built or measured again each frame.
        modifier.fillMaxHeight().clipToBounds().background(RailColor).layout { measurable, constraints ->
            val inner = measurable.measure(constraints.copy(minWidth = width.roundToPx(), maxWidth = width.roundToPx()))
            layout(shown.value.roundToPx(), inner.height) { inner.placeRelative(0, 0) }
        }
            .padding(start = TvInsets.SafeX, top = TvInsets.SafeY + 4.dp, bottom = TvInsets.SafeY + 4.dp)
            .onFocusChanged {
                if (it.hasFocus && !held) state.stray = !state.sent()
                held = it.hasFocus
                if (!it.hasFocus) { more = false; picked = false; state.stray = false }
            }
            .focusProperties {
                enter = { state.active() }
                // Up from the first item and Down from the last stay here; the page is to the side.
                exit = { if (it == FocusDirection.Up || it == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) {
                    // With no ring to see, OK must not open Home.
                    if (state.stray && e.key.nativeKeyCode in OK_KEYS) return@onPreviewKeyEvent true
                    picked = false
                    if (e.key.nativeKeyCode in ARROWS) state.stray = false
                }
                if (e.type != KeyEventType.KeyDown || e.key.nativeKeyCode != (if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)) return@onPreviewKeyEvent false
                if (!focusManager.moveFocus(if (rtl) FocusDirection.Left else FocusDirection.Right)) onExit()
                true
            }
            .padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                Icon(tvGlyph(R.drawable.harbor_mark), "Harbor", tint = HarborColors.Ink, modifier = Modifier.size(26.dp))
            }
            if (open) {
                NameText(
                    "Harbor", color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp, maxLines = 1, softWrap = false,
                    fontFamily = app.harbor.android.ui.HarborFonts.display(HarborDisplay.settings.fontPair), modifier = Modifier.padding(start = 6.dp).weight(1f),
                )
                Clock()
                Spacer(Modifier.width(10.dp))
            }
        }
        // On a short screen, or with More open, this part scrolls; the profile and the gear stay put.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items.main.forEach { key(it.key) { Item(it) } }
            if (items.more.isNotEmpty()) SideRow(
                "More", inMore && !more, open, !state.stray, state.requester(KEY_MORE),
                { tint -> Icon(if (more) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.MoreHoriz, null, tint = tint, modifier = Modifier.size(22.dp)) },
            ) { more = !more }
            if (more) items.more.forEach { key(it.key) { Item(it) } }
        }
        if (!online) Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.WifiOff, "Offline", tint = Danger, modifier = Modifier.size(18.dp)) }
            if (open) Text("Offline", color = Danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
        }
        SideRow(profile?.name ?: "Profile", false, open, !state.stray, state.requester("avatar"), { TvNavAvatar(profile, 28.dp) }, named = profile != null, onClick = onProfile)
        Item(items.gear)
    }
}

private const val KEY_MORE = "more"
private val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)
internal val ARROWS = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)

/** One line of the side bar: its picture in the slim column, and its name beside it while the bar is open. */
@Composable
private fun SideRow(
    label: String,
    on: Boolean,
    open: Boolean,
    ring: Boolean,
    requester: FocusRequester,
    icon: @Composable (tint: Color) -> Unit,
    /** A person's name: never translated. */
    named: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused = source.collectIsFocusedAsState().value && ring
    val target = when {
        focused -> HarborColors.Ink
        on -> HarborColors.Ink.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    // Read while drawing: read here, each frame of the fade composed the row again.
    val fill = if (Perf.motion) animateColorAsState(target, tween(120), label = "tvSideRow") else null
    val tint = when {
        focused -> HarborColors.Canvas
        on -> HarborColors.Accent
        else -> HarborColors.Ink.copy(alpha = 0.62f)
    }
    Row(
        Modifier.fillMaxWidth().height(RowHeight).focusRequester(requester).clip(RowShape).drawBehind { drawRect(fill?.value ?: target) }
            .semantics { selected = on; contentDescription = app.harbor.android.i18n.I18n.tr(label) }
            .clickable(interactionSource = source, indication = if (ring) HarborIndication else null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { icon(tint) }
        if (open) {
            val ink = if (focused) HarborColors.Canvas else if (on) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.82f)
            val line = Modifier.padding(start = 6.dp, end = 10.dp)
            if (named) NameText(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = line)
            else Text(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = line)
        }
    }
}

/** h:mm in the system's 12/24 h setting, refreshed every 20 s. */
@Composable
private fun Clock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(time(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            now = time(context)
        }
    }
    Text(now, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1)
}

private fun time(context: Context): String =
    java.text.SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", java.util.Locale.getDefault()).format(java.util.Date())

/** Whether the TV is on the network. */
@Composable
private fun rememberOnline(): Boolean {
    val context = LocalContext.current
    val cm = remember { context.getSystemService(ConnectivityManager::class.java) }
    var online by remember {
        mutableStateOf(cm?.let { m -> m.getNetworkCapabilities(m.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } ?: true)
    }
    DisposableEffect(cm) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = false }
        }
        val registered = cm != null && runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose { if (registered) runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    return online
}

/**
 * The bar's picture, as Harbor PC's (theme-chrome-bridge.tsx, bp-profile-menu.tsx): the profile's own
 * picture, else your Harbor account's, else the profile's initials on its colour.
 */
@Composable
private fun TvNavAvatar(profile: app.harbor.android.data.Profile?, size: androidx.compose.ui.unit.Dp) {
    val repository = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.harbor.android.HarborApp).repository
    val session by repository.accounts.harbor.collectAsState()
    // The account's picture as it is now: the one saved at sign-in predates any picture set since.
    var live by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(session?.token) {
        live = session?.let { s -> runCatching { app.harbor.android.data.HarborAccount.me(s) }.getOrNull()?.avatar }
    }
    val url = profile?.avatar?.takeIf { it.isNotBlank() } ?: live ?: session?.user?.avatar
    var broken by remember(url) { mutableStateOf(false) }
    val tint = Color((profile?.color ?: app.harbor.android.data.PROFILE_COLORS.first()).toInt())
    Box(Modifier.size(size).clip(CircleShape).background(if (url != null && !broken) HarborColors.Raised else tint), contentAlignment = Alignment.Center) {
        if (url != null && !broken) {
            coil.compose.AsyncImage(url, profile?.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize(), onError = { broken = true })
        } else {
            val name = profile?.name.orEmpty()
            val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
            if (initials.isNotEmpty()) Text(initials, color = HarborColors.Canvas, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold)
            else Icon(androidx.compose.material.icons.Icons.Rounded.Person, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(size * 0.52f))
        }
    }
}
