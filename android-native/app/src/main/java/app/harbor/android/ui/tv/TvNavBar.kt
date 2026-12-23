package app.harbor.android.ui.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Person
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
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
import app.harbor.android.ui.ProfileAvatar
import kotlinx.coroutines.delay

/** Big Picture's ten-foot sizes on a 960x540 dp TV (bp-spec.md sections 1-2). */
object TvInsets {
    /** The title-safe area of a 960x540 dp screen, from Settings → Picture → Edge margin (5 % by default). */
    val SafeX get() = (HarborDisplay.settings.tvOverscan.coerceIn(0f, 0.05f) * 960).dp
    val SafeY get() = (HarborDisplay.settings.tvOverscan.coerceIn(0f, 0.05f) * 540).dp
    /** Content gutter: max(design gutter 56, SafeX + 8). */
    val Gutter get() = maxOf(56.dp, SafeX + 8.dp)
    /** The nav bar's 64 dp row under the top safe inset. Home's hero copy starts below this. */
    val BarHeight get() = 64.dp + SafeY
}

private val TabSize = 40.dp
private val TabShape = RoundedCornerShape(7.dp)
private val Danger = Color(0xFFE5484D)

/**
 * Where the bar's focus goes when it is entered: always the active item. [focusActive] is how
 * Back on Home hands focus to the bar.
 */
class TvNavState {
    internal val requesters = HashMap<String, FocusRequester>()
    internal var activeKey: String = KEY_HOME

    internal fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }

    internal fun active(): FocusRequester = requesters[activeKey] ?: requester(KEY_HOME)

    fun focusActive() {
        runCatching { active().requestFocus() }
    }

    internal companion object {
        const val KEY_HOME = "home"
    }
}

@Composable
fun rememberTvNavState() = remember { TvNavState() }

private class NavItem(val key: String, val label: String, val glyph: Int, val on: Boolean, val onClick: () -> Unit)

/**
 * Big Picture's top bar: Harbor's mark, one focus row of icon tabs (with the profile and the gear at
 * its end) and the non-focusable status. The focused tab is a solid Ink chip with its label under it.
 * Activation reuses SideRail's calls in MainActivity: [onSelect], [onView] and [onPage].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvNavBar(
    route: String?,
    view: BrowseView,
    state: TvNavState,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
    onProfile: () -> Unit,
    onExitDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = (LocalContext.current.applicationContext as HarborApp).repository
    val profile = repository.activeProfile.collectAsState().value
    val (items, gear) = navItems(route, view, onSelect, onView, onPage)
    state.activeKey = (items + gear).firstOrNull { it.on }?.key ?: TvNavState.KEY_HOME

    var rowFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    Row(
        modifier.fillMaxWidth().padding(start = TvInsets.Gutter, end = TvInsets.Gutter, top = TvInsets.SafeY).height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(R.drawable.harbor_mark), "Harbor", tint = HarborColors.Ink, modifier = Modifier.size(26.dp))
        // Big Picture's wordmark beside the mark, in the display face.
        Text(
            "Harbor", color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp, maxLines = 1,
            fontFamily = app.harbor.android.ui.HarborFonts.display(HarborDisplay.settings.fontPair),
        )
        Spacer(Modifier.width(8.dp))
        // The single focus row: entering it from content always lands on the active item; Down leaves for content.
        Row(
            Modifier.weight(1f)
                .onFocusChanged { rowFocused = it.hasFocus }
                .focusProperties { enter = { state.active() } }
                .focusGroup()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || e.key.nativeKeyCode != KeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                    if (!focusManager.moveFocus(FocusDirection.Down)) onExitDown()
                    true
                },
            verticalAlignment = Alignment.CenterVertically,
            // Tight enough that the last tab's name still fits with every section on.
            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        ) {
            items.forEach { TvTab(it, rowFocused, state.requester(it.key)) }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(24.dp).background(HarborColors.Ink.copy(alpha = 0.18f)))
            // The avatar: the profile chooser (Who's watching) when there is more than one profile.
            ProfileTab(profile, state.requester("avatar"), onProfile)
            TvTab(gear, rowFocused, state.requester(gear.key))
        }
        Spacer(Modifier.width(8.dp))
        NetworkGlyph()
        Clock()
    }
}

/** The menu's items, shared by the top bar and the left side bar, and the gear that ends them. */
@Composable
private fun navItems(
    route: String?,
    view: BrowseView,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
): Pair<List<NavItem>, NavItem> {
    val homeView = route == Tab.Home.route
    val pages = ExtraPage.entries
    val items = buildList {
        add(NavItem(TvNavState.KEY_HOME, "Home", BrowseView.Home.glyph, homeView && view == BrowseView.Home) { onView(BrowseView.Home) })
        add(NavItem(ExtraPage.DiscoverPage.route, "Discover", ExtraPage.DiscoverPage.glyph, route == ExtraPage.DiscoverPage.route) { onPage(ExtraPage.DiscoverPage.route) })
        if (!HarborDisplay.settings.hideAnime) add(NavItem("anime", "Anime", BrowseView.Anime.glyph, homeView && view == BrowseView.Anime) { onView(BrowseView.Anime) })
        add(NavItem("shows", "Shows", BrowseView.Shows.glyph, homeView && view == BrowseView.Shows) { onView(BrowseView.Shows) })
        add(NavItem("movies", "Movies", BrowseView.Movies.glyph, homeView && view == BrowseView.Movies) { onView(BrowseView.Movies) })
        if (HarborDisplay.settings.navShown("live")) add(NavItem(ExtraPage.LivePage.route, "Live TV", ExtraPage.LivePage.glyph, route == ExtraPage.LivePage.route) { onPage(ExtraPage.LivePage.route) })
        add(NavItem(Tab.Search.route, "Search", Tab.Search.glyph, route == Tab.Search.route) { onSelect(Tab.Search) })
        add(NavItem(Tab.MyStuff.route, "Library", Tab.MyStuff.glyph, route == Tab.MyStuff.route) { onSelect(Tab.MyStuff) })
        add(NavItem(ExtraPage.CollectionsPage.route, "Collections", ExtraPage.CollectionsPage.glyph, route == ExtraPage.CollectionsPage.route) { onPage(ExtraPage.CollectionsPage.route) })
        // Android-only: with the tablet search panel gone on TV, the bar is Downloads' only way in.
        // (Calendar stays on Discover's header.)
        add(NavItem(ExtraPage.DownloadsPage.route, "Downloads", ExtraPage.DownloadsPage.glyph, route == ExtraPage.DownloadsPage.route) { onPage(ExtraPage.DownloadsPage.route) })
        // As the phone's bar: shown unless turned off (Settings → Home → Menu · Plugins), so a TV can
        // reach the page, and its setup, before anything is installed.
        if (HarborDisplay.settings.navShown("plugins")) {
            val p = pages[4]
            add(NavItem(p.route, p.label, p.glyph, route == p.route || route?.startsWith("plugintitle") == true) { onPage(p.route) })
        }
    }
    val gear = NavItem(Tab.Profile.route, "Settings", Tab.Profile.glyph, route == Tab.Profile.route) { onSelect(Tab.Profile) }
    return items to gear
}

/** The left side bar's width (Settings → Home → Menu position → Left side). */
val TvSideWidth = 76.dp

/**
 * The menu down the left side, for those who prefer it to Big Picture's top bar: Harbor's mark, the
 * same items as icons, then the profile and the gear at the foot. Right leaves for the page; the
 * focused item shows its name beside it.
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
    onExitRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val repository = (LocalContext.current.applicationContext as HarborApp).repository
    val profile = repository.activeProfile.collectAsState().value
    val (items, gear) = navItems(route, view, onSelect, onView, onPage)
    state.activeKey = (items + gear).firstOrNull { it.on }?.key ?: TvNavState.KEY_HOME
    var focused by remember { mutableStateOf(false) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val focusManager = LocalFocusManager.current
    androidx.compose.foundation.layout.Column(
        modifier.width(TvSideWidth + TvInsets.SafeX).fillMaxHeight().background(Color(0xFF0E0F11))
            .padding(start = TvInsets.SafeX, top = TvInsets.SafeY + 14.dp, bottom = TvInsets.SafeY + 10.dp)
            .onFocusChanged { focused = it.hasFocus }
            .focusProperties { enter = { state.active() } }
            .focusGroup()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key.nativeKeyCode != (if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)) return@onPreviewKeyEvent false
                if (!focusManager.moveFocus(if (rtl) FocusDirection.Left else FocusDirection.Right)) onExitRight()
                true
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(R.drawable.harbor_mark), "Harbor", tint = HarborColors.Ink, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        // Every item shows at once: on a short screen they share the height (44 dp at most), as the tablet rail.
        items.forEach { SideTab(it, focused, state.requester(it.key)) }
        Box(Modifier.padding(vertical = 2.dp).width(24.dp).height(1.dp).background(HarborColors.Ink.copy(alpha = 0.18f)))
        ProfileSideTab(profile, state.requester("avatar"), onProfile)
        SideTab(gear, focused, state.requester(gear.key))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SideTab(item: NavItem, barFocused: Boolean, requester: FocusRequester) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val fill = when {
        focused -> HarborColors.Ink
        item.on && barFocused -> HarborColors.Ink.copy(alpha = 0.22f).compositeOver(HarborColors.Canvas)
        item.on -> HarborColors.Ink.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val tint = when {
        focused -> HarborColors.Canvas
        item.on -> HarborColors.Accent
        else -> HarborColors.Ink.copy(alpha = 0.55f)
    }
    Box(Modifier.weight(1f, fill = false)) {
        Box(
            Modifier.sizeIn(maxWidth = 44.dp, maxHeight = 44.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
                .focusRequester(requester).clip(RoundedCornerShape(10.dp)).background(fill)
                .clickable(interactionSource = source, indication = HarborIndication, onClick = item.onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(item.glyph), item.label, tint = tint, modifier = Modifier.size(24.dp)) }
        if (focused) SideHint(item.label, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ProfileSideTab(profile: app.harbor.android.data.Profile?, requester: FocusRequester, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(Modifier.weight(1f, fill = false)) {
        Box(
            Modifier.sizeIn(maxWidth = 44.dp, maxHeight = 44.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
                .focusRequester(requester).clip(CircleShape)
                .background(if (focused) HarborColors.Ink else Color.Transparent)
                .clickable(interactionSource = source, indication = HarborIndication, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { TvNavAvatar(profile, 34.dp) }
        if (focused) SideHint(profile?.name ?: "Profile", Modifier.align(Alignment.CenterEnd))
    }
}

/** The focused item's name, on the page's side of it (left in Arabic), as a zero-size overlay so the bar never re-lays out. */
@Composable
private fun SideHint(label: String, modifier: Modifier) {
    Box(
        modifier.layout { measurable, _ ->
            val p = measurable.measure(Constraints())
            // Mirrored by hand: placeRelative leaves a zero-width layout as it is.
            val gap = 10.dp.roundToPx()
            layout(0, 0) { p.place(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) -p.width - gap else gap, -p.height / 2) }
        },
    ) {
        Text(
            label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Elevated)
                .border(1.dp, HarborColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun TvTab(item: NavItem, rowFocused: Boolean, requester: FocusRequester) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val target = when {
        focused -> HarborColors.Ink
        item.on && rowFocused -> HarborColors.Ink.copy(alpha = 0.22f).compositeOver(HarborColors.Canvas)
        item.on -> HarborColors.Ink.copy(alpha = 0.08f)
        else -> Color.Transparent
    }
    // Perf.motion is fixed for the process, so this branch never changes between compositions.
    val fill = if (Perf.motion) animateColorAsState(target, tween(120), label = "tvTab").value else target
    val tint = when {
        focused -> HarborColors.Canvas
        item.on -> HarborColors.Ink
        else -> HarborColors.Ink.copy(alpha = 0.46f)
    }
    Box {
        // The active tab carries its name inside the pill, as Big Picture's bar does at full width.
        Row(
            Modifier.height(TabSize).then(if (item.on) Modifier.widthIn(min = TabSize) else Modifier.width(TabSize))
                .focusRequester(requester).clip(TabShape).background(fill)
                .clickable(interactionSource = source, indication = HarborIndication, onClick = item.onClick)
                .padding(horizontal = if (item.on) 10.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(painterResource(item.glyph), item.label, tint = tint, modifier = Modifier.size(24.dp))
            if (item.on) Text(item.label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (focused && !item.on) FocusHint(item.label, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ProfileTab(profile: app.harbor.android.data.Profile?, requester: FocusRequester, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box {
        Box(
            Modifier.size(TabSize).focusRequester(requester).clip(CircleShape)
                .background(if (focused) HarborColors.Ink else Color.Transparent)
                .clickable(interactionSource = source, indication = HarborIndication, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { TvNavAvatar(profile, 32.dp) }
        if (focused) FocusHint(profile?.name ?: "Profile", Modifier.align(Alignment.BottomCenter))
    }
}

/** The focused tab's label, under it, as a zero-size overlay so the row never re-lays out. */
@Composable
private fun FocusHint(label: String, modifier: Modifier) {
    Box(
        modifier.layout { measurable, _ ->
            val p = measurable.measure(Constraints())
            layout(0, 0) { p.place(-p.width / 2, 6.dp.roundToPx()) }
        },
    ) {
        Text(
            label,
            color = HarborColors.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Elevated)
                .border(1.dp, HarborColors.Ink.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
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

@Composable
private fun NetworkGlyph() {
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
    if (online) Icon(painterResource(R.drawable.set_wifi), "Online", tint = HarborColors.Ink.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
    else Icon(Icons.Rounded.WifiOff, "Offline", tint = Danger, modifier = Modifier.size(18.dp))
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
