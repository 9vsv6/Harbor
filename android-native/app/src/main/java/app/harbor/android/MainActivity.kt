package app.harbor.android

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassPageTop
import app.harbor.android.ui.theme.glassRail
import app.harbor.android.ui.theme.glassSource
import app.harbor.android.ui.theme.harborPage
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.verticalScroll
import app.harbor.android.ui.BrowseView
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import app.harbor.android.ui.PhoneSection
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.statusBarsPadding
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import app.harbor.android.ui.AddonsScreen
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Scaffold
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import app.harbor.android.data.AddonClient
import app.harbor.android.data.Net
import app.harbor.android.data.Tmdb
import kotlinx.coroutines.launch
import app.harbor.android.data.CwItem
import app.harbor.android.data.Meta
import app.harbor.android.data.Simkl
import app.harbor.android.data.Repository
import app.harbor.android.player.PlayerActivity
import app.harbor.android.ui.BrowseNav
import app.harbor.android.ui.CatalogRow
import app.harbor.android.ui.CatalogScreen
import app.harbor.android.ui.DetailScreen
import app.harbor.android.ui.HomeScreen
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborTheme
import app.harbor.android.ui.LibraryScreen
import app.harbor.android.ui.SearchScreen
import app.harbor.android.ui.SettingsScreen
import app.harbor.android.ui.StreamsScreen
import app.harbor.android.ui.ProfileAvatar
import app.harbor.android.ui.WhosWatching

open class MainActivity : ComponentActivity() {
    /** When this window last got focus, on the clock key events use. */
    private var focusedAt = 0L

    override fun onStart() {
        super.onStart()
        // Back from the player or another app: progress made elsewhere shows in Continue watching.
        val repo = runCatching { (application as HarborApp).repository }.getOrNull()
        runCatching { repo?.refreshLibraryIfStale() }
        runCatching { repo?.onAccountForeground() }
        // PC scheduler.ts visibilitychange (visible): pull if foreground stale (> 5 min).
        runCatching { repo?.profileSync?.onForeground() }
        // Probe connected media servers and sync any whose refresh schedule is due.
        runCatching {
            val pid = repo?.activeProfile?.value?.id ?: app.harbor.android.data.MAIN_PROFILE
            app.harbor.android.data.mediaserver.MediaServerHealth.onAppResume(applicationContext, pid)
        }
    }

    override fun onStop() {
        // PC scheduler.ts visibilitychange (hidden) / pagehide: flush pending sync writes.
        runCatching { (application as HarborApp).repository.profileSync.onBackground() }
        // A TV has no notification to stop the radio from, so it goes quiet when Harbor leaves the screen.
        if (app.harbor.android.perf.Perf.isTv && !isChangingConfigurations) app.harbor.android.player.RadioPlayer.pause()
        super.onStop()
    }

    override fun onDestroy() {
        // The extensions' toast host: a destroyed window (and everything it draws) isn't kept alive by it.
        if (com.lagradost.cloudstream3.CommonActivity.activity === this) com.lagradost.cloudstream3.CommonActivity.activity = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) focusedAt = android.os.SystemClock.uptimeMillis()
    }

    /**
     * The launcher starts Harbor on OK's press, and its release then lands here, on the first
     * focused card or profile, as a click: Who's watching chose a profile by itself. An OK release
     * whose press began before this window had focus belongs to the other app, and is dropped.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && event.action == android.view.KeyEvent.ACTION_UP && event.downTime < focusedAt) return true
        if (app.harbor.android.ui.LaunchGate.onKeyEvent(event)) return true
        if (app.harbor.android.perf.Perf.isTv && app.harbor.android.ui.tv.TvScreensaver.onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Harbor is always dark: light status and navigation icons, whatever the phone's own theme.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Opened anew (not only rebuilt): the seasonal banner closed with its X comes back, even if Android kept Harbor in memory.
        if (savedInstanceState == null) {
            app.harbor.android.ui.MidwinterHome.closed = false
            app.harbor.android.ui.SpooktoberHome.closed = false
        }
        val repository = (application as HarborApp).repository
        // Cloudstream extensions show their toasts through the foreground activity.
        com.lagradost.cloudstream3.CommonActivity.activity = this
        setContent {
            HarborTheme {
                // The clock and battery in dark on a light theme. The player has its own window: white over video.
                val light = app.harbor.android.ui.theme.HarborLook.palette.light
                androidx.compose.runtime.LaunchedEffect(light) {
                    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                // Arabic reads right to left, as Harbor PC lays it out.
                val direction = if (app.harbor.android.i18n.I18n.rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides direction) {
                    val chosen by repository.profileChosen.collectAsState()
                    val loaded by repository.ready.collectAsState()
                    val setupStep by repository.setupStep.collectAsState()
                    if (app.harbor.android.perf.Perf.isTv) {
                        // Behind every TV page: the window's own color was gone on an Android 9 TV once the screensaver
                        // had shown, which left Settings and Search pure black. In its place, so the screen is filled once.
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().harborPage())
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            androidx.compose.runtime.withFrameNanos { }
                            window.setBackgroundDrawable(null)
                        }
                    }
                    if (loaded && !app.harbor.android.perf.Perf.isTv) app.harbor.android.ui.AskForNotificationsAfterSetup(repository, setupStep)
                    if (loaded && setupStep < app.harbor.android.data.SetupProgress.COMPLETE) androidx.compose.runtime.LaunchedEffect(Unit) {
                        app.harbor.android.ui.SettingsNews.markAllSeen(this@MainActivity)
                    }
                    // Nothing until the profiles have loaded: on a slow TV, Who's watching flashed up and then
                    // gave way to Home (one profile goes straight in), as if it had chosen by itself.
                    if (!loaded) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().harborPage())
                    else if (setupStep < app.harbor.android.data.SetupProgress.COMPLETE) app.harbor.android.ui.FirstLaunchSetup(repository, setupStep)
                    else {
                        // Each profile's screens (the back stack included) are kept while "Who's watching?"
                        // is up, so Back from Manage profiles returns to where it was opened.
                        val profileId = repository.activeProfile.collectAsState().value?.id
                        val provider = repository.accounts.shared.collectAsState().value.provider
                        val nuvioUser = repository.accounts.nuvio.collectAsState().value.session?.userId
                        val nuvioSlot = repository.accounts.nuvioSlot.collectAsState().value
                        val screenScope = if (!app.harbor.android.perf.Perf.isTv && provider == "nuvio") "$profileId:nuvio:$nuvioUser:$nuvioSlot" else profileId ?: "none"
                        val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                        // Cloudflare checks from manga sources open here, over whatever page asked for them.
                        if (!app.harbor.android.perf.Perf.isTv) app.harbor.android.ui.manga.cloudflare.MangaCloudflareHost()
                        app.harbor.android.ui.manga.MangaRepoLinkPrompt()
                        if (chosen) androidx.compose.runtime.key(screenScope) {
                            if (app.harbor.android.perf.Perf.isTv) androidx.compose.runtime.remember { app.harbor.android.ui.LaunchGate.openProfile(screenScope) }
                            saved.SaveableStateProvider(screenScope) { HarborRoot(repository) }
                        } else WhosWatching(repository)
                    }
                    // A newer Harbor on GitHub, offered once per launch.
                    if (loaded && setupStep == app.harbor.android.data.SetupProgress.COMPLETE) app.harbor.android.ui.UpdatePrompt()
                    if (app.harbor.android.perf.Perf.isTv && loaded && chosen && setupStep == app.harbor.android.data.SetupProgress.COMPLETE) {
                        val saverProfile = repository.activeProfile.collectAsState().value?.id
                        androidx.compose.runtime.DisposableEffect(saverProfile) { onDispose { app.harbor.android.ui.tv.TvScreensaver.clear() } }
                        app.harbor.android.ui.tv.TvScreensaverHost(blocked = app.harbor.android.ui.tv.TvScreensaver.live)
                    }
                    // The last crash's report, to copy or share.
                    app.harbor.android.ui.CrashPrompt()
                    // Harbor's mark until the first page has loaded.
                    app.harbor.android.ui.LaunchSplash()
                }
            }
        }
        handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private val notificationPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }

    /**
     * Android 13 and later show no notifications until the app asks. Harbor declared the permission
     * but never asked, so download progress, "Download complete" and failures never showed. Asked once,
     * when setup ends or, for people who had Harbor before that, when the first download
     * starts; a no is kept (Settings > Notifications can ask again).
     */
    internal fun askForNotificationsOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33 || app.harbor.android.perf.Perf.isTv) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (!firstNotificationAsk(this)) return
        runCatching { notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    companion object {
        /** True once, while Harbor may still ask for notifications by itself; asking is then used up. */
        internal fun firstNotificationAsk(context: android.content.Context): Boolean {
            if (android.os.Build.VERSION.SDK_INT < 33) return false
            if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return false
            val prefs = context.getSharedPreferences("notification-permission", android.content.Context.MODE_PRIVATE)
            if (prefs.getBoolean("asked", false)) return false
            prefs.edit().putBoolean("asked", true).apply()
            return true
        }
    }

    /** stremio://…/manifest.json from an addon's configure page: open the Addons page to install it. */
    private fun handleLink(intent: Intent?) {
        if (app.harbor.android.data.notifications.SystemNotifications.receive(intent)) return
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        val url = link.toString()
        if (url.length > 8192) return
        if (link.scheme == "harbor" && link.host == "mal") {
            app.harbor.android.data.Mal.incoming.value = url
            return
        }
        if (link.scheme == "harbor" && link.host == "send-to-tv") {
            val host = link.getQueryParameter("h")?.takeIf(app.harbor.android.data.PhoneSetupProtocol::isPrivateAddress) ?: return
            val port = link.getQueryParameter("p")
            if (port != null && port != app.harbor.android.data.PhoneSetup.PORT.toString()) return
            app.harbor.android.ui.IncomingTvLink.value = app.harbor.android.ui.TvLink(host)
            return
        }
        // A Watch Together invite: its panel asks before it changes the relay or joins.
        if (link.scheme == "harbor" && link.host == "together") {
            val invite = app.harbor.android.data.together.RoomInvite.parse(url) ?: return
            if (app.harbor.android.perf.Perf.isTv) return
            app.harbor.android.data.together.Together.link.value = invite
            app.harbor.android.data.together.Together.sheet.value = true
            return
        }
        // A repository's "Add to Mihon" link: ask, then add it (manga is phone and tablet only).
        if ((link.scheme == "tachiyomi" || link.scheme == "mihon") && link.host == "add-repo") {
            val repo = link.getQueryParameter("url")?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return
            if (!app.harbor.android.perf.Perf.isTv) app.harbor.android.ui.manga.MangaRepoLink.pending.value = repo
            return
        }
        if (link.scheme == "cloudstreamrepo") {
            app.harbor.android.ui.manga.MangaRepoLink.plugins.value = link.toString()
            return
        }
        app.harbor.android.ui.sharedlist.SharedListsApi.parseDeepLink(link)?.let { pair ->
            app.harbor.android.ui.sharedlist.IncomingSharedList.pending.value = pair
            return
        }
        if (link.scheme == "stremio" && link.isHierarchical && !link.host.isNullOrBlank() && link.userInfo == null) {
            (application as HarborApp).repository.pendingInstall.value = url
        }
    }
}

/** Settings and the pages it opens: full width on a tablet, without the side rail or the floating search bar. */
private val SettingsPages = setOf("profile", "pluginsettings", "addons")

private val SideRailWidth = 80.dp

/** The room a page leaves at its start for the side rail; 0 where there is none. */
private val LocalRailWidth = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** Harbor's phone tabs, in its order. Profile opens Settings, as in the Tauri phone app. */
internal enum class Tab(val route: String, val label: String, val icon: ImageVector, val glyph: Int) {
    Search("search", "Search", Icons.Rounded.Search, R.drawable.nav_search),
    Home("home", "Home", Icons.Rounded.Home, R.drawable.nav_home),
    MyStuff("mystuff", "My Stuff", Icons.Rounded.Bookmark, R.drawable.nav_library),
    Profile("profile", "Profile", Icons.Rounded.Person, R.drawable.nav_settings),
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HarborRoot(repository: Repository) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    // Android closed Harbor in the background and brings back the page it was on: only Home took the launch
    // mark away, so any other page stayed behind it for the full ten seconds.
    val elsewhere = entry?.destination?.route?.let { it != Tab.Home.route } == true
    LaunchedEffect(elsewhere) { if (elsewhere) { kotlinx.coroutines.delay(250); app.harbor.android.ui.LaunchGate.open() } }
    val route = entry?.destination?.route
    val showBar = Tab.entries.any { it.route == route }
    // Home's view (Home, Movies, Shows, Anime), shared by its switcher and the tablet rail.
    var browseView by rememberSaveable { mutableStateOf(BrowseView.Home) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    // Phones: the menu that rises from your picture in the tab bar.
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var readerFullscreen by remember { mutableStateOf(false) }
    LaunchedEffect(route) { if (route != "manga" && route != "ebooks") readerFullscreen = false }
    var rootSignOut by rememberSaveable { mutableStateOf(false) }
    var nuvioSignOut by rememberSaveable { mutableStateOf(false) }
    // Your Harbor profile, opened from the phone's account menu (PC's "View my profile").
    var myProfile by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Fixed for the process (Perf.init in HarborApp): TV gets Big Picture's top bar instead of the tab bar and rail.
    val tv = androidx.compose.runtime.remember { app.harbor.android.perf.Perf.isTv }

    /** TMDB titles open under their IMDb id, which Cinemeta and stream addons use. */
    fun resolve(meta: Meta, then: (Meta) -> Unit) {
        if (!meta.id.startsWith("tmdb:")) return then(meta)
        scope.launch {
            val key = repository.tmdbKey.value
            val imdb = key?.let { runCatching { Tmdb.imdbId(it, meta) }.getOrNull() }
            if (imdb != null) then(meta.copy(id = imdb))
            else app.harbor.android.i18n.I18n.toast(context, "Couldn't find ${meta.name} in the stream addons' catalogue.", Toast.LENGTH_SHORT).show()
        }
    }

    fun open(meta: Meta) {
        if (meta.id.startsWith("plugin:")) nav.navigate("plugintitle/${enc(meta.id.removePrefix("plugin:"))}")
        else if (meta.id.startsWith("simkl:")) {
            val from = nav.currentBackStackEntry
            scope.launch {
                val target = Simkl.resolveCard(meta)
                if (nav.currentBackStackEntry == from) resolve(target) { nav.openDetail(it) }
            }
        } else resolve(meta) { nav.openDetail(it) }
    }

    /** Plays a queue item: a movie, the episode you queued, or a series' next unwatched episode. */
    fun startQueueItem(item: app.harbor.android.data.PlayQueue.Item) {
        scope.launch {
            val meta = item.meta
            if (meta.type == "movie") {
                app.harbor.android.data.PlayQueue.markPlaying(item)
                nav.playHere(meta.type, meta.id, meta.id, meta.name, item.id)
                return@launch
            }
            val videos = if (item.videoId != null) emptyList()
            else runCatching { AddonClient.meta(repository.metaAddons(), meta.type, meta.id)?.videos }.getOrNull().orEmpty()
            val progress = repository.continueWatching.value.firstOrNull { it.meta.id == meta.id }?.videoId
            val video = app.harbor.android.data.PlayQueue.episodeFor(item, videos, progress, repository.shelves.value.watched)
            if (video == null) {
                app.harbor.android.i18n.I18n.toast(context, "Nothing left to watch in ${meta.name}", Toast.LENGTH_SHORT).show()
                // Skip it and carry on with the rest of the queue.
                val next = app.harbor.android.data.PlayQueue.after(item.id)
                app.harbor.android.data.PlayQueue.archive(item.id, "skipped")
                next?.let { app.harbor.android.data.PlayQueue.pendingStart.value = it }
                return@launch
            }
            app.harbor.android.data.PlayQueue.markPlaying(item)
            val code = if (video.season != null && video.episode != null) " · S${video.season} · E${video.episode}" else ""
            nav.playHere(meta.type, meta.id, video.id, meta.name + code, item.id)
        }
    }

    // The player finished a queued video: the next item starts.
    val queueNext by app.harbor.android.data.PlayQueue.pendingStart.collectAsState()
    LaunchedEffect(queueNext) {
        val item = queueNext ?: return@LaunchedEffect
        app.harbor.android.data.PlayQueue.pendingStart.value = null
        startQueueItem(item)
    }

    // A stremio:// install link opens the Addons page, which shows the install sheet.
    val pendingInstall by repository.pendingInstall.collectAsState()
    LaunchedEffect(pendingInstall) {
        if (pendingInstall != null && entry?.destination?.route != "addons") nav.navigate("addons")
    }

    // A harbor://list/{handle}/{listId} or https://harborcommunity.site/list/{handle}/{listId} link opens SharedListScreen.
    val pendingSharedList by app.harbor.android.ui.sharedlist.IncomingSharedList.pending.collectAsState()
    LaunchedEffect(pendingSharedList) {
        val (listHandle, listId) = pendingSharedList ?: return@LaunchedEffect
        app.harbor.android.ui.sharedlist.IncomingSharedList.pending.value = null
        myProfile = null
        nav.navigate("sharedlist/${enc(listHandle)}/${enc(listId)}")
    }

    // A title picked on the player's "More like this" screen.
    // A TV's setup QR code opened this app: offer to send the setup there.
    val tvLink by app.harbor.android.ui.IncomingTvLink.collectAsState()
    tvLink?.let { link -> app.harbor.android.ui.SendToTvDialog(repository, link) { app.harbor.android.ui.IncomingTvLink.value = null } }

    val pendingOpen by repository.pendingOpen.collectAsState()
    LaunchedEffect(pendingOpen) {
        val (meta, play) = pendingOpen ?: return@LaunchedEffect
        repository.pendingOpen.value = null
        if (play && meta.type == "movie") resolve(meta) { nav.playHere(it.type, it.id, it.id, it.name) } else open(meta)
    }

    // Your Devices: a title or page a paired device asked for. A kids profile's pages stay its own.
    val remoteOpen by app.harbor.android.data.devices.RemoteControl.open.collectAsState()
    LaunchedEffect(remoteOpen) {
        val target = remoteOpen ?: return@LaunchedEffect
        nav.currentBackStackEntryFlow.first()
        app.harbor.android.data.devices.RemoteControl.open.value = null
        if (app.harbor.android.data.KidsFilter.activeKid != null || !repository.profileChosen.value) return@LaunchedEffect
        when (target) {
            is app.harbor.android.data.devices.RemoteOpen.Search -> if (tv) nav.selectTab(Tab.Search) else searchOpen = true
            is app.harbor.android.data.devices.RemoteOpen.Service -> nav.navigate("service/${enc(target.key)}") { launchSingleTop = true }
            is app.harbor.android.data.devices.RemoteOpen.Section -> when (target.name) {
                "home" -> { browseView = BrowseView.Home; nav.selectTab(Tab.Home) }
                "movies" -> { browseView = BrowseView.Movies; nav.selectTab(Tab.Home) }
                "shows" -> { browseView = BrowseView.Shows; nav.selectTab(Tab.Home) }
                "anime" -> { browseView = BrowseView.Anime; nav.selectTab(Tab.Home) }
                "library" -> nav.selectTab(Tab.MyStuff)
                "discover", "calendar", "collections", "downloads", "live" -> nav.navigate(target.name) { popUpTo(Tab.Home.route); launchSingleTop = true }
            }
            is app.harbor.android.data.devices.RemoteOpen.Title -> {
                val meta = target.meta
                val season = target.season
                val episode = target.episode
                when {
                    !target.play -> open(meta)
                    meta.type == "movie" -> resolve(meta) { nav.openStreams(it.type, it.id, it.id, it.name) }
                    season == null || episode == null -> open(meta)
                    else -> resolve(meta) { found ->
                        scope.launch {
                            val videos = kotlinx.coroutines.withTimeoutOrNull(10_000) { runCatching { AddonClient.meta(repository.metaAddons(), found.type, found.id)?.videos }.getOrNull() }
                            val video = videos?.firstOrNull { it.season == season && it.episode == episode }
                            // An IMDb title's episodes are named the same everywhere; any other needs its own list.
                            val id = video?.id ?: "${found.id}:$season:$episode".takeIf { found.id.startsWith("tt") }
                            if (id == null) open(found) else nav.openStreams(found.type, found.id, id, found.name)
                        }
                    }
                }
            }
        }
    }

    // Harbor's bell: kept fresh while the app is on screen. Not on TV, nor on a kids profile.
    val bellAccount = repository.accounts.harbor.collectAsState().value?.user?.id
        ?.takeIf { !tv && app.harbor.android.data.KidsFilter.activeKid == null }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(bellAccount, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            app.harbor.android.data.notifications.NotificationCenter.follow(repository, context, bellAccount)
        }
    }
    val tapped by app.harbor.android.data.notifications.SystemNotifications.pending.collectAsState()
    LaunchedEffect(tapped) {
        val target = tapped ?: return@LaunchedEffect
        // A cold start: the pages are not there to navigate until the first one shows.
        nav.currentBackStackEntryFlow.first()
        app.harbor.android.data.notifications.SystemNotifications.pending.value = null
        // Another profile was chosen: its titles and messages are not this one's.
        if (target.profile != repository.loadedProfileId) return@LaunchedEffect
        when (target.page) {
            app.harbor.android.data.notifications.NotificationTarget.TITLE ->
                open(Meta(id = target.id.orEmpty(), type = target.type.orEmpty(), name = target.name.orEmpty(), poster = target.poster))
            app.harbor.android.data.notifications.NotificationTarget.CHAT -> {
                app.harbor.android.ui.SocialJump.pending.value = app.harbor.android.ui.SocialJump.Chat(target.id.orEmpty(), target.name.orEmpty())
                nav.navigate("community") { launchSingleTop = true }
            }
            app.harbor.android.data.notifications.NotificationTarget.BELL -> app.harbor.android.data.notifications.NotificationCenter.open = true
            app.harbor.android.data.notifications.NotificationTarget.UPDATE -> {
                app.harbor.android.data.AppUpdate.dismissed = null
                scope.launch { app.harbor.android.data.AppUpdate.check(context) }
            }
        }
    }

    // Remembered so every recomposition hands HomeScreen the same instance. Everything it captures
    // (nav, scope, context, repository) is stable for this composition.
    val browse = androidx.compose.runtime.remember { object : BrowseNav {
        override fun openMeta(meta: Meta) = open(meta)

        override fun playMeta(meta: Meta) {
            if (meta.type == "movie") resolve(meta) { nav.playHere(it.type, it.id, it.id, it.name) }
            else open(meta)
        }

        override fun resume(item: CwItem) {
            // PC: a caught-up show opens its page; an upcoming episode plays only with "Allow playing
            // unreleased episodes" (on by default), else it says when it airs.
            if (item.caughtUp) { open(item.meta); return }
            if (app.harbor.android.data.plugins.PluginHistory.isPlugin(item)) {
                val label = listOfNotNull(item.meta.name, app.harbor.android.data.plugins.PluginHistory.label(item)).joinToString(" · ")
                nav.navigate("pluginstreams/${enc(item.meta.id.removePrefix("plugin:"))}?data=${enc(item.videoId.removePrefix("plugin:"))}&title=${enc(label)}")
                return
            }
            val airsAt = item.airsAt
            if (airsAt != null && airsAt > System.currentTimeMillis() && !repository.settings.value.cwPlayUnreleased) {
                app.harbor.android.i18n.I18n.toast(context, app.harbor.android.ui.countdown(airsAt) ?: app.harbor.android.i18n.I18n.tr("Not out yet"), android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val episode = if (item.season != null && item.episode != null) " · S${item.season} · E${item.episode}" else ""
            nav.playHere(item.meta.type, item.meta.id, item.videoId, item.meta.name + episode)
        }

        override fun openCatalog(row: CatalogRow) {
            val tmdb = row.tmdb
            when {
                tmdb != null -> nav.navigate("tmdbrow?spec=${enc(Net.json.encodeToString(Tmdb.RowSpec.serializer(), tmdb))}&title=${enc(row.title)}")
                row.addon != null && row.catalog != null ->
                    nav.openCatalog(row.addon.manifest.id, row.catalog.type, row.catalog.id, row.genre, row.title)
                // Rows with no catalog behind them (AniList, MyAnimeList, Top Picks…): their own titles, as a grid.
                else -> nav.navigate("rowgrid/${enc(app.harbor.android.ui.RowGrid.put(row))}")
            }
        }
    } }

    // Tablets held sideways get Harbor's desktop layout: a rail down the left instead of the floating tab bar.
    // No background here: the window background (themes.xml) is already the Canvas colour.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    // From the screen's configuration: maxWidth is measured with the density the window started
    // with, so after Display size changed in Android's settings a tablet kept the phone layout.
    val wide = app.harbor.android.ui.sideRailLayout()
    // Phones: Discover and Manga are top-level sections, so the tab bar stays with them.
    // PC: App.tsx sends a kids profile back to its own page from anywhere else.
    val kids = !tv && app.harbor.android.data.KidsFilter.activeKid != null
    var titleMenu by remember { mutableStateOf<app.harbor.android.data.Meta?>(null) }
    LaunchedEffect(kids, route, searchOpen, myProfile) {
        if (!kids) return@LaunchedEffect
        searchOpen = false
        myProfile = null
        if (route != null && !app.harbor.android.data.KidsFilter.isOpenRoute(route)) nav.popBackStack(Tab.Home.route, inclusive = false)
    }
    val phoneBar = showBar || (!wide && (route == "discover" || route == "manga" || route == "ebooks" || route == "plugins" || route == "live" ||
        // These have the bar while they sit in it; from your picture's menu they are pages of their own.
        app.harbor.android.ui.BarSections.shown(app.harbor.android.ui.HarborDisplay.settings).any { it.id == route }))
    // The radio goes on while you look around: its bar stays at the foot of every page, except over a book or the keyboard.
    val radioOn by remember { app.harbor.android.player.RadioPlayer.now.map { it != null }.distinctUntilChanged() }.collectAsState(app.harbor.android.player.RadioPlayer.now.value != null)
    val radioBar = !tv && radioOn && !readerFullscreen && !accountOpen && !androidx.compose.foundation.layout.WindowInsets.isImeVisible
    // A phone held sideways: the sections go into the top bar, nothing floats over the bottom.
    val sideways = !tv && app.harbor.android.ui.phoneSideways()
    val onSection: (app.harbor.android.ui.PhoneSection) -> Unit = { section ->
        accountOpen = false
        val view = when (section) {
            app.harbor.android.ui.PhoneSection.Home -> BrowseView.Home
            app.harbor.android.ui.PhoneSection.Movies -> BrowseView.Movies
            app.harbor.android.ui.PhoneSection.Shows -> BrowseView.Shows
            app.harbor.android.ui.PhoneSection.Anime -> BrowseView.Anime
            app.harbor.android.ui.PhoneSection.Discover -> null
            app.harbor.android.ui.PhoneSection.Manga, app.harbor.android.ui.PhoneSection.Ebooks, app.harbor.android.ui.PhoneSection.Plugins, app.harbor.android.ui.PhoneSection.Live, app.harbor.android.ui.PhoneSection.Library,
            app.harbor.android.ui.PhoneSection.Calendar, app.harbor.android.ui.PhoneSection.Collections, app.harbor.android.ui.PhoneSection.Downloads, app.harbor.android.ui.PhoneSection.Devices, app.harbor.android.ui.PhoneSection.Catalogs -> null
        }
        when {
            section == app.harbor.android.ui.PhoneSection.Manga && !tv ->
                nav.navigate("manga") { popUpTo(Tab.Home.route); launchSingleTop = true }
            section == app.harbor.android.ui.PhoneSection.Ebooks && !tv ->
                nav.navigate("ebooks") { popUpTo(Tab.Home.route); launchSingleTop = true }
            section == app.harbor.android.ui.PhoneSection.Live ->
                nav.navigate("live") { popUpTo(Tab.Home.route); launchSingleTop = true }
            section == app.harbor.android.ui.PhoneSection.Library -> nav.selectTab(Tab.MyStuff)
            section == app.harbor.android.ui.PhoneSection.Calendar || section == app.harbor.android.ui.PhoneSection.Collections || section == app.harbor.android.ui.PhoneSection.Downloads ||
                section == app.harbor.android.ui.PhoneSection.Devices || section == app.harbor.android.ui.PhoneSection.Catalogs ->
                nav.navigate(section.id) { popUpTo(Tab.Home.route); launchSingleTop = true }
            section == app.harbor.android.ui.PhoneSection.Plugins ->
                nav.navigate("plugins") { popUpTo(Tab.Home.route); launchSingleTop = true }
            view == null -> nav.navigate("discover") { popUpTo(Tab.Home.route); launchSingleTop = true }
            // The open section again: back to its top.
            route == Tab.Home.route && view == browseView -> app.harbor.android.ui.PhoneTopTap.taps.value++
            else -> { browseView = view; nav.selectTab(Tab.Home) }
        }
    }
    // The app rail stays on every page except full-screen readers (PC setChromeHidden).
    val railWidth = if (!tv && wide && !readerFullscreen) SideRailWidth else 0.dp
    // What the rail's "More" lists, whether it is out, and where the rail's icons stand.
    var railRows by remember { mutableStateOf(RailRows()) }
    var railMore by remember { mutableStateOf(emptyList<RailItem>()) }
    var railMoreOpen by remember { mutableStateOf(false) }
    LaunchedEffect(railWidth > 0.dp, route) { railMoreOpen = false }
    // A paired device's remote covers everything, the bars too.
    val remote by remember { app.harbor.android.data.devices.RemoteSession.state.map { it?.visible == true }.distinctUntilChanged() }.collectAsState(false)
    val glass = remember { app.harbor.android.ui.theme.GlassSource() }
    androidx.compose.runtime.CompositionLocalProvider(app.harbor.android.ui.theme.LocalGlassSource provides glass) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        bottomBar = {
            // Hidden while the account menu or a full-screen reader is open, and in a tablet's Settings,
            // which has its own sidebar and Back (as the rail is there).
            val tabletSettings = route == Tab.Profile.route && app.harbor.android.ui.tabletLayout()
            if (phoneBar && !wide && !sideways && !accountOpen && !readerFullscreen && !tabletSettings && !remote) TabBar(route, browseView, onSelect = onSection)
        },
    ) { padding ->
        // The phone's floating bar sits over the page: pages run underneath it and leave this much
        // room at the end of their lists (LocalBarInset), so nothing stays hidden behind it.
        Box(Modifier.fillMaxSize()) {
            // The rail lies under the pages, which leave its width free (tvPage). Settings has its own sidebar
            // in the rail's place, as on PC, so it and the pages it opens are full width and fade in over the
            // rail: no page changes its width while another fades in.
            val shownPages by nav.visibleEntries.collectAsState()
            if (railWidth > 0.dp && !remote && (route !in SettingsPages || shownPages.any { it.destination.route !in SettingsPages })) SideRail(route, browseView, railMoreOpen, onMore = { rest ->
                rest?.let { railMore = it }
                railMoreOpen = rest != null
            }, onRows = { railRows = it }, onSelect = { nav.selectTab(it) }, onView = { v ->
                browseView = v
                if (route != Tab.Home.route) nav.selectTab(Tab.Home)
            }, onPage = { nav.navigate(it) { popUpTo(Tab.Home.route); launchSingleTop = true } }, onOpenProfile = { myProfile = it })
            // One instance for good: a new one here builds the whole page on screen again at every change of section.
            val phoneActions = remember {
                app.harbor.android.ui.PhoneActions(
                    // The same search panel as tablets (PC's), without its Jump to.
                    onSearch = { accountOpen = false; searchOpen = true },
                    onAccount = { accountOpen = !accountOpen },
                )
            }
            androidx.compose.runtime.CompositionLocalProvider(
                LocalRailWidth provides railWidth,
                app.harbor.android.ui.LocalBarInset provides padding.calculateBottomPadding() + if (radioBar) app.harbor.android.ui.live.RadioBarRoom else 0.dp,
                app.harbor.android.ui.LocalRadioRoom provides if (radioBar) padding.calculateBottomPadding() + app.harbor.android.ui.live.RadioBarRoom else 0.dp,
                app.harbor.android.ui.LocalOpenList provides { id: String -> nav.navigate("list/${enc(id)}") },
                app.harbor.android.ui.LocalPhoneTabs provides if (sideways && phoneBar && !wide) ({ TabBar(route, browseView, inTopBar = true, onSelect = onSection) }) else null,
                app.harbor.android.ui.LocalTitleMenu provides if (tv || kids) null else ({ meta -> titleMenu = meta }),
                app.harbor.android.ui.LocalOpenPage provides { route: String -> nav.navigate(route) { launchSingleTop = true } },
                // Phones: the top bar's Search and your picture.
                app.harbor.android.ui.LocalPhoneActions provides phoneActions,
                // A page is what the glass lies over: nothing in it can look through to it.
                app.harbor.android.ui.theme.LocalGlassSource provides null,
            ) {
            TvChrome(
                tv, route, browseView,
                onSelect = { nav.selectTab(it) },
                onView = { v ->
                    browseView = v
                    if (route != Tab.Home.route) nav.selectTab(Tab.Home)
                },
                onPage = { nav.navigate(it) { popUpTo(Tab.Home.route); launchSingleTop = true } },
                // The picture opens Who's watching (bp-profile-menu.tsx openBpWho), even with one profile.
                onProfile = { repository.showProfilePicker() },
            ) {
            NavHost(
                nav, startDestination = Tab.Home.route, modifier = Modifier.glassSource(glass),
                // TV: page changes are instant; a crossfade of two full pages costs frames on a TV box.
                enterTransition = if (tv) ({ EnterTransition.None }) else ({ fadeIn(animationSpec = tween(700)) }),
                exitTransition = if (tv) ({ ExitTransition.None }) else ({ fadeOut(animationSpec = tween(700)) }),
                popEnterTransition = if (tv) ({ EnterTransition.None }) else ({ fadeIn(animationSpec = tween(700)) }),
                popExitTransition = if (tv) ({ ExitTransition.None }) else ({ fadeOut(animationSpec = tween(700)) }),
            ) {
                tvPage("discover") {
                    // Phones: the top bar, as on Home (the page's own Back steps aside).
                    // The page runs under the floating Search and picture, as on Home (no bar behind them).
                    if (tv) app.harbor.android.ui.tv.TvDiscover(
                        repository,
                        onOpen = { open(it) },
                        onTmdbRow = { spec, title -> nav.navigate("tmdbrow?spec=${enc(Net.json.encodeToString(Tmdb.RowSpec.serializer(), spec))}&title=${enc(title)}") },
                        onGenre = { type, genre -> nav.openCatalog(AddonClient.CINEMETA_ID, type, "top", genre, "${genre ?: "Top"} ${if (type == "movie") "Movies" else "Shows"}") },
                    ) else if (!wide) Box(Modifier.fillMaxSize().harborPage()) {
                        val statusTop = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        app.harbor.android.ui.DiscoverScreen(
                            repository,
                            onBack = null,
                            onOpen = { open(it) },
                            onTmdbRow = { spec, title -> nav.navigate("tmdbrow?spec=${enc(Net.json.encodeToString(Tmdb.RowSpec.serializer(), spec))}&title=${enc(title)}") },
                            onGenre = { type, genre -> nav.openCatalog(AddonClient.CINEMETA_ID, type, "top", genre, "$genre Movies") },
                            topInset = statusTop + app.harbor.android.ui.PhoneSectionBarHeight,
                        )
                        app.harbor.android.ui.PhoneTopBar(solid = false)
                    } else app.harbor.android.ui.DiscoverScreen(
                        repository,
                        onBack = null,
                        onOpen = { open(it) },
                        onTmdbRow = { spec, title -> nav.navigate("tmdbrow?spec=${enc(Net.json.encodeToString(Tmdb.RowSpec.serializer(), spec))}&title=${enc(title)}") },
                        onGenre = { type, genre -> nav.openCatalog(AddonClient.CINEMETA_ID, type, "top", genre, "$genre Movies") },
                    )
                }
                if (tv) tvPage("queue") {
                    app.harbor.android.ui.tv.TvQueue(repository, onOpen = { open(it) }, onSettings = { nav.selectTab(Tab.Profile) }, onBack = { nav.popBackStack() })
                }
                if (!tv) tvPage("manga") {
                    app.harbor.android.ui.manga.MangaRootScreen(repository, wide, onFullscreenChange = { readerFullscreen = it }, onOpenTitle = { open(it) })
                }
                // PC nav-items.tsx / view.tsx: ebooks is registered only for phones/tablets.
                if (!tv) composable("ebooks") {
                    Box(Modifier.fillMaxSize().padding(start = LocalRailWidth.current)) {
                        app.harbor.android.ui.ebook.EbookScreen(repository, onBack = { nav.popBackStack() }, onFullscreenChange = { readerFullscreen = it })
                        // Phones: Search and your picture float over the page, as on Home; not over an open book,
                        // nor over the source pages, which have their own buttons in that corner.
                        if (!wide && !readerFullscreen && app.harbor.android.ui.manga.MangaChrome.ownHeader == 0) app.harbor.android.ui.PhoneTopBar(solid = false)
                    }
                }
                tvPage("community") {
                    app.harbor.android.ui.SocialScreen(
                        repository,
                        onBack = { nav.popBackStack() },
                        onOpenMeta = { open(it) },
                        onOpenSharedList = { h, id -> nav.navigate("sharedlist/${enc(h)}/${enc(id)}") },
                    )
                }
                tvPage("user-discovery") {
                    app.harbor.android.ui.discovery.UserDiscoveryScreen(
                        repository = repository,
                        onBack = { nav.popBackStack() },
                        onOpenProfile = { myProfile = it },
                    )
                }
                tvPage(
                    "sharedlist/{handle}/{listId}",
                    arguments = listOf(
                        navArgument("handle") { type = NavType.StringType },
                        navArgument("listId") { type = NavType.StringType },
                    ),
                ) { back ->
                    val listHandle = back.arguments?.getString("handle").orEmpty()
                    val sharedListId = back.arguments?.getString("listId").orEmpty()
                    app.harbor.android.ui.sharedlist.SharedListScreen(
                        repository = repository,
                        handle = listHandle,
                        listId = sharedListId,
                        onBack = { nav.popBackStack() },
                        onOpenProfile = { myProfile = it },
                        onOpenMeta = { open(it) },
                    )
                }
                tvPage("calendar") { app.harbor.android.ui.CalendarScreen(repository, onBack = if (wide) null else ({ nav.popBackStack() }), onOpen = { open(it) }, onSettings = { nav.selectTab(Tab.Profile) }) }
                tvPage("downloads") {
                    app.harbor.android.ui.DownloadsScreen(onBack = if (wide) null else ({ nav.popBackStack() }), onBrowse = { nav.navigate("discover") { launchSingleTop = true } }) { d ->
                        val uri = android.net.Uri.fromFile(java.io.File(d.file)).toString()
                        context.startActivity(PlayerActivity.intent(context, app.harbor.android.data.Ready(d.sourceStream?.copy(url = uri, fileIdentity = d.fileIdentity) ?: app.harbor.android.data.Stream(url = uri, infoHash = d.fileIdentity?.infoHash, name = "Downloaded", fileIdentity = d.fileIdentity), uri), d.type, d.metaId, d.videoId, d.title))
                    }
                }
                tvPage("devices") {
                    if (tv) app.harbor.android.ui.tv.TvDevices()
                    else app.harbor.android.ui.devices.DevicesPage(onBack = if (wide) null else ({ nav.popBackStack() }))
                }
                tvPage("collections") {
                    if (tv) app.harbor.android.ui.tv.TvCollections(repository)
                    else app.harbor.android.ui.CollectionsScreen(repository, onBack = { nav.popBackStack() })
                }
                if (!tv) tvPage("catalogs") {
                    // A section of the bar, like Plugins: no Back, and a phone's Search and picture float at the top.
                    Box(Modifier.fillMaxSize()) {
                        app.harbor.android.ui.CatalogsScreen(
                            repository, browse, onBack = null,
                            onAddons = { nav.navigate("addons") { launchSingleTop = true } },
                            topInset = if (wide) 0.dp else app.harbor.android.ui.PhoneSectionBarHeight,
                        )
                        if (!wide) app.harbor.android.ui.PhoneTopBar(solid = false)
                    }
                }
                tvPage("service/{key}", arguments = listOf(navArgument("key") { type = NavType.StringType })) { back ->
                    val key = back.arguments?.getString("key").orEmpty()
                    // TV: Big Picture's service page (bp-service.tsx); phones and tablets: the desktop's.
                    if (tv) app.harbor.android.ui.TvServicePage(key, onOpen = { open(it) }) { spec, title ->
                        nav.navigate("tmdbrow?spec=${enc(Net.json.encodeToString(Tmdb.RowSpec.serializer(), spec))}&title=${enc(title)}")
                    }
                    else app.harbor.android.ui.ServicePage(key, onBack = if (wide) null else ({ nav.popBackStack() }), onOpen = { open(it) })
                }
                tvPage("rowgrid/{key}", arguments = listOf(navArgument("key") { type = NavType.StringType })) { back ->
                    app.harbor.android.ui.RowGridScreen(back.arguments?.getString("key").orEmpty(), onBack = { nav.popBackStack() }, onOpen = { open(it) })
                }
                tvPage("pluginsettings") {
                    if (!tv) app.harbor.android.ui.SourcesHub(repository, tab = app.harbor.android.ui.HubTab.Plugins, onBack = { nav.popBackStack() })
                    else app.harbor.android.ui.PluginExtensionsScreen(
                        onBack = { nav.popBackStack() },
                        onOpenPlugins = { nav.navigate("plugins") { popUpTo(Tab.Home.route); launchSingleTop = true } },
                    )
                }
                tvPage("live") {
                    if (tv) app.harbor.android.ui.tv.TvLive() else app.harbor.android.ui.live.LiveScreen(wide)
                }
                tvPage("plugins") {
                    val openPlugin = { it: app.harbor.android.data.plugins.PluginBrowse.Item -> nav.navigate("plugintitle/${enc(it.key)}") }
                    // Plugins is a section of the bar now (under More): no Back, and on phones Search and
                    // your picture float at the top as on the other sections, with the page starting below them.
                    if (tv) app.harbor.android.ui.tv.TvPlugins(repository, onOpen = openPlugin, onResume = browse::resume, onSettings = {
                        nav.navigate("pluginsettings") { launchSingleTop = true }
                    }) else Box(Modifier.fillMaxSize()) {
                        app.harbor.android.ui.PluginsScreen(
                            repository,
                            onResume = browse::resume,
                            onBack = null,
                            onOpen = openPlugin,
                            onSettings = { nav.navigate("pluginsettings") { launchSingleTop = true } },
                            topInset = if (wide) 0.dp else app.harbor.android.ui.PhoneSectionBarHeight,
                        )
                        if (!wide) app.harbor.android.ui.PhoneTopBar(solid = false)
                    }
                }
                tvPage("plugintitle/{key}", arguments = listOf(navArgument("key") { type = NavType.StringType })) { back ->
                    val key = back.arguments?.getString("key").orEmpty()
                    val links = { title: String, data: String -> nav.navigate("pluginstreams/${enc(key)}?data=${enc(data)}&title=${enc(title)}") }
                    if (tv) app.harbor.android.ui.tv.TvPluginTitle(key, links)
                    else app.harbor.android.ui.PluginTitleScreen(key, onBack = { nav.popBackStack() }, onLinks = links)
                }
                // A plugin's film or episode: Harbor's sources page, filled by the plugin (PC parity).
                tvPage(
                    "pluginstreams/{key}?data={data}&title={title}",
                    arguments = listOf(
                        navArgument("key") { type = NavType.StringType },
                        navArgument("data") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { back ->
                    val key = back.arguments?.getString("key").orEmpty()
                    val data = back.arguments?.getString("data").orEmpty()
                    val title = back.arguments?.getString("title").orEmpty()
                    StreamsScreen(
                        repository, "movie", "plugin:$key", "plugin:$data", title, onBack = { nav.popBackStack() },
                        plugin = app.harbor.android.ui.PluginLinks(key, data),
                    ) { ready ->
                        context.startActivity(PlayerActivity.intent(context, ready, "movie", "plugin:$key", "plugin:$data", title.replace(" · ", " ")))
                    }
                }
                tvPage("spooktober") { app.harbor.android.ui.SpooktoberScreen(onBack = { nav.popBackStack() }, onOpen = { open(it) }) }
                tvPage("midwinter") { app.harbor.android.ui.MidwinterScreen(repository, onBack = { nav.popBackStack() }, onOpen = { open(it) }) }
                tvPage("collection/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { back ->
                    app.harbor.android.ui.CollectionScreen(repository, back.arguments?.getInt("id") ?: 0, onBack = { nav.popBackStack() }, onOpen = { open(it) })
                }
                tvPage("list/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { back ->
                    app.harbor.android.ui.CuratedListScreen(back.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onOpen = { open(it) })
                }
                tvPage(Tab.Home.route) { HomeScreen(repository, browse, browseView, { browseView = it }, showSwitcher = !wide) }
                tvPage(Tab.Search.route) {
                    if (tv) app.harbor.android.ui.tv.TvSearch(repository) { open(it) }
                    else SidewaysTopBar(sideways && !wide) { SearchScreen(repository, onOpen = { open(it) }, onPerson = { id, name -> nav.navigate(app.harbor.android.ui.PeopleRoutes.person(id, name)) }, onPlugin = { nav.navigate("plugintitle/${enc(it.key)}") }) { type, genre ->
                        nav.openCatalog(AddonClient.CINEMETA_ID, type, "top", genre, "$genre ${if (type == "movie") "Movies" else "Shows"}")
                    } }
                }
                tvPage(Tab.MyStuff.route) {
                    if (tv) app.harbor.android.ui.tv.TvLibrary(repository) { open(it) }
                    else SidewaysTopBar(sideways && !wide) { LibraryScreen(
                        repository, onOpen = { open(it) }, onResume = browse::resume,
                        onConnectTorbox = { app.harbor.android.ui.SettingsJump.value = "Services"; nav.selectTab(Tab.Profile) },
                        onPlayLocalFile = { url, id, meta ->
                            val ready = app.harbor.android.data.Ready(app.harbor.android.data.Stream(url = url, name = "Local"), url)
                            context.startActivity(PlayerActivity.intent(context, ready, meta.type, id, id, meta.name, meta))
                        },
                        // Cloud and local files play outside Stremio's library and the trackers.
                        onPlayFile = { url, id, title ->
                            val ready = app.harbor.android.data.Ready(app.harbor.android.data.Stream(url = url, name = if (url.startsWith("content:")) "Local" else "TorBox"), url)
                            context.startActivity(PlayerActivity.intent(context, ready, "movie", id, id, title))
                        },
                        onPlayStream = { ready, type, metaId, videoId, title, meta ->
                            context.startActivity(PlayerActivity.intent(context, ready, type, metaId, videoId, title, meta))
                        },
                        onOpenStats = { nav.navigate("wrapped") { launchSingleTop = true } },
                    ) }
                }
                tvPage("wrapped") {
                    app.harbor.android.ui.wrapped.WrappedScreen(
                        repository = repository,
                        onBack = { nav.popBackStack() },
                        onOpen = { open(it) },
                    )
                }
                tvPage(Tab.Profile.route) {
                    // TV: Big Picture's settings (ui/tv/TvSettings.kt).
                    if (tv) app.harbor.android.ui.tv.TvSettings(repository, onOpenAddons = { nav.navigate("addons") }, onExit = { nav.selectTab(Tab.Home) })
                    else SidewaysTopBar(sideways && !wide) { SettingsScreen(repository, onOpenAddons = { nav.navigate("addons") }, onExit = { nav.selectTab(Tab.Home) }) }
                }
                tvPage("addons") {
                    if (tv) AddonsScreen(repository, onBack = { nav.popBackStack() })
                    else app.harbor.android.ui.SourcesHub(repository, onBack = { nav.popBackStack() }, takesLinks = true)
                }
                // Harbor's person and award pages; their links are plain pushes so one person leads to the next.
                val peopleRoute: (String) -> Unit = { r -> if (r == Tab.Profile.route) nav.selectTab(Tab.Profile) else nav.navigate(r) }
                tvPage(
                    app.harbor.android.ui.PeopleRoutes.PERSON,
                    arguments = listOf(
                        navArgument("id") { type = NavType.IntType; defaultValue = -1 },
                        navArgument("name") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { back ->
                    app.harbor.android.ui.PersonScreen(
                        repository,
                        id = back.arguments?.getInt("id")?.takeIf { it > 0 },
                        name = back.arguments?.getString("name").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpen = { open(it) },
                        onRoute = peopleRoute,
                    )
                }
                tvPage(app.harbor.android.ui.PeopleRoutes.AWARD, arguments = listOf(navArgument("key") { type = NavType.StringType })) { back ->
                    app.harbor.android.ui.AwardScreen(back.arguments?.getString("key").orEmpty(), onBack = { nav.popBackStack() }, onOpen = { open(it) }, onRoute = peopleRoute)
                }
                tvPage(app.harbor.android.ui.PeopleRoutes.AWARDS) {
                    app.harbor.android.ui.AwardsScreen(onBack = { nav.popBackStack() }, onRoute = peopleRoute)
                }
                tvPage(
                    "detail/{type}/{id}",
                    arguments = listOf(navArgument("type") { type = NavType.StringType }, navArgument("id") { type = NavType.StringType }),
                ) { back ->
                    val type = back.arguments?.getString("type").orEmpty()
                    val id = back.arguments?.getString("id").orEmpty()
                    DetailScreen(
                        repository,
                        type,
                        id,
                        onBack = { nav.popBackStack() },
                        onStreams = { videoId, title -> nav.playHere(type, id, videoId, title) },
                        onSources = { videoId, title -> nav.openStreams(type, id, videoId, title, browse = true) },
                        onOpen = { open(it) },
                    )
                }
                tvPage(
                    "catalog/{addon}/{type}/{id}?genre={genre}&title={title}",
                    arguments = listOf(
                        navArgument("addon") { type = NavType.StringType },
                        navArgument("type") { type = NavType.StringType },
                        navArgument("id") { type = NavType.StringType },
                        navArgument("genre") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { back ->
                    val args = back.arguments
                    CatalogScreen(
                        repository,
                        addonId = args?.getString("addon").orEmpty(),
                        type = args?.getString("type").orEmpty(),
                        catalogId = args?.getString("id").orEmpty(),
                        genre = args?.getString("genre")?.ifEmpty { null },
                        title = args?.getString("title").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpen = { open(it) },
                    )
                }
                tvPage(
                    "tmdbrow?spec={spec}&title={title}",
                    arguments = listOf(
                        navArgument("spec") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { back ->
                    val spec = back.arguments?.getString("spec")
                        ?.let { runCatching { Net.json.decodeFromString(Tmdb.RowSpec.serializer(), it) }.getOrNull() }
                    CatalogScreen(
                        repository, "", "", "", null,
                        title = back.arguments?.getString("title").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpen = { open(it) },
                        tmdb = spec,
                    )
                }
                tvPage(
                    "streams/{type}/{metaId}/{videoId}?title={title}&queue={queue}&browse={browse}",
                    arguments = listOf(
                        navArgument("type") { type = NavType.StringType },
                        navArgument("metaId") { type = NavType.StringType },
                        navArgument("videoId") { type = NavType.StringType },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                        navArgument("queue") { type = NavType.StringType; defaultValue = "" },
                        navArgument("browse") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { back ->
                    val args = back.arguments
                    val type = args?.getString("type").orEmpty()
                    val metaId = args?.getString("metaId").orEmpty()
                    val videoId = args?.getString("videoId").orEmpty()
                    val title = args?.getString("title").orEmpty()
                    // Played from the queue: the best source starts on its own, and the player knows which item it is.
                    val queueItem = args?.getString("queue").orEmpty().ifEmpty { null }
                    StreamsScreen(repository, type, metaId, videoId, title, onBack = { nav.popBackStack() }, forceAutoPlay = queueItem != null || app.harbor.android.data.together.Together.autoPlays(metaId, videoId), browse = args?.getBoolean("browse") == true, onOpenAddons = { nav.navigate("addons") }, onPlayCopy = { copy ->
                        context.startActivity(PlayerActivity.intent(context, copy.ready, type, metaId, videoId, title, subtitles = copy.subtitles, msConnectionId = copy.connectionId, msItemId = copy.itemId, msSessionId = copy.sessionId)
                            .apply { queueItem?.let { putExtra(PlayerActivity.EXTRA_QUEUE_ITEM, it) } })
                    }) { ready ->
                        context.startActivity(PlayerActivity.intent(context, ready, type, metaId, videoId, title).apply { queueItem?.let { putExtra(PlayerActivity.EXTRA_QUEUE_ITEM, it) } })
                    }
                }
            }
            }
            }
            // The search bar and Midwinter fade in with the page you go back to from Settings.
            val floating = androidx.compose.animation.core.animateFloatAsState(
                if (route in SettingsPages) 0f else 1f, if (route in SettingsPages) androidx.compose.animation.core.snap() else tween(700), label = "floating",
            )
            // What floats over the pages keeps clear of the rail too.
            Box(Modifier.fillMaxSize().padding(start = if (route in SettingsPages) 0.dp else railWidth)) {
            if (radioBar) app.harbor.android.ui.live.RadioBar(
                Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 8.dp),
                // Live TV isn't one of a kids profile's pages.
                onOpen = if (kids) null else ({
                    app.harbor.android.ui.live.LiveRadioJump.value = true
                    if (route != "live") nav.navigate("live") { popUpTo(Tab.Home.route); launchSingleTop = true }
                }),
            )
            // Tablets draw pages edge to edge, so scrolled headings slid under the status-bar clock
            // (e.g. "Manga" over the time). A short canvas fade keeps the system icons readable.
            if (!tv && wide && !readerFullscreen) Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
                    .then(
                        if (HarborGlass.on) Modifier.glassPageTop()
                        else Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(HarborColors.Canvas.copy(alpha = 0.92f), HarborColors.Canvas.copy(alpha = 0.55f)))),
                    ),
            )
            // Tablets: Harbor's search bar at the top of every page, opening its search panel.
            // Not over the "See all" grids, whose titles sit where the bar would. TV has Search in its top bar.
            val gridPage = listOf("catalog/", "tmdbrow", "rowgrid/", "sharedlist/", "user-discovery").any { route?.startsWith(it) == true }
            // Nor over a page with its own buttons in that corner: Manga's Extensions page (its search and store sat
            // under it) and Plugins (its refresh did; it has its own search).
            if (!tv && wide && !kids && !readerFullscreen && route !in SettingsPages && route != Tab.Search.route && route?.startsWith("streams") != true && route?.startsWith("pluginstreams") != true && !gridPage && route != "plugins" && route != "live" && app.harbor.android.ui.manga.MangaChrome.ownHeader == 0) {
                app.harbor.android.ui.TopSearchBar(
                    // In the middle of the screen, as PC's top bar has it, not of what the rail leaves.
                    Modifier.align(Alignment.TopCenter).offset(x = -railWidth / 2).graphicsLayer { alpha = floating.value },
                ) { searchOpen = true }
                app.harbor.android.ui.TopBarActions(Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = floating.value })
            }
            // The same 16dp as the hero under it.
            if (!tv && wide && !kids && route == Tab.Home.route && browseView == BrowseView.Home) app.harbor.android.ui.MidwinterTopBar(
                { route -> nav.navigate(route) { launchSingleTop = true } }, Modifier.align(Alignment.TopStart).graphicsLayer { alpha = floating.value }.padding(start = 16.dp),
            )
            // Harbor's queue button (PC queue-basket): on Home, title pages and My Stuff while something is queued.
            val queuePage = route == Tab.Home.route || route == Tab.MyStuff.route || route?.startsWith("detail") == true
            if (queuePage) app.harbor.android.ui.QueueButton(
                Modifier.align(Alignment.BottomEnd).padding(
                    end = if (tv) app.harbor.android.ui.tv.TvInsets.Gutter else 18.dp,
                    bottom = if (tv) app.harbor.android.ui.tv.TvInsets.SafeY else maxOf(if (showBar && !wide) 92.dp else 22.dp, if (radioBar) padding.calculateBottomPadding() + app.harbor.android.ui.live.RadioBarRoom + 8.dp else 0.dp),
                ),
                onPlay = { resume -> app.harbor.android.data.PlayQueue.startItem(resume)?.let(::startQueueItem) },
                onPlayItem = ::startQueueItem,
                onOpen = { open(it) },
            )
            if (railWidth > 0.dp) RailMore(railMoreOpen, railMore, railRows) { railMoreOpen = false }
            if (accountOpen && !wide) {
                val profile = repository.activeProfile.collectAsState().value
                fun page(route: String) = { nav.navigate(route) { popUpTo(Tab.Home.route); launchSingleTop = true } }
                val harbor = repository.accounts.harbor.collectAsState().value
                val accountShared = repository.accounts.shared.collectAsState().value
                val activeProfile = repository.activeProfile.collectAsState().value
                val accountSlot = repository.accounts.nuvioSlot.collectAsState().value
                val primaryAccount = if (accountShared.provider == "nuvio") accountSlot == 1 else activeProfile?.id == accountShared.primaryProfileId
                val signOutAllowed = primaryAccount || (if (accountShared.provider == "nuvio") accountShared.nuvioPrivileges else accountShared.privileges).canSignOutRoot
                val handle = harbor?.user?.handle ?: harbor?.user?.username
                val bell = app.harbor.android.data.notifications.NotificationCenter.state.collectAsState().value
                app.harbor.android.ui.AccountMenu(
                    profile,
                    // PC's kids menu: switching profiles, and Settings behind the parent PIN.
                    if (kids) listOf(app.harbor.android.ui.AccountItem("Settings", R.drawable.nav_settings) { nav.selectTab(Tab.Profile) }) else listOfNotNull(
                        // First, as PC's account menu: your Harbor profile, or the Harbor account page to sign in.
                        if (handle != null) app.harbor.android.ui.AccountItem("View my profile", R.drawable.set_user) { myProfile = handle }
                        else app.harbor.android.ui.AccountItem("Profile", R.drawable.set_user) { app.harbor.android.ui.SettingsJump.value = "HarborAccount"; nav.selectTab(Tab.Profile) },
                        if (bell.account != null) app.harbor.android.ui.AccountItem("Notifications", R.drawable.set_bell, bell.unread) { app.harbor.android.data.notifications.NotificationCenter.open = true } else null,
                        if (bell.account != null) app.harbor.android.ui.AccountItem("Messages", R.drawable.set_message, bell.messages) {
                            app.harbor.android.ui.SocialJump.pending.value = app.harbor.android.ui.SocialJump.Messages
                            nav.navigate("community") { popUpTo(Tab.Home.route); launchSingleTop = true }
                        } else null,
                        // The sections kept here rather than in the bar, in your order (Settings > Customize navigation).
                        *app.harbor.android.ui.BarSections.menu(app.harbor.android.ui.HarborDisplay.settings).map { s -> app.harbor.android.ui.AccountItem(s.label, s.glyph) { onSection(s) } }.toTypedArray(),
                        app.harbor.android.ui.AccountItem("Community", R.drawable.set_users, onClick = page("community")),
                        app.harbor.android.ui.AccountItem("Watch together", R.drawable.set_play) { app.harbor.android.data.together.Together.sheet.value = true },
                        app.harbor.android.ui.AccountItem("Settings", R.drawable.nav_settings, isNew = app.harbor.android.ui.SettingsNews.waiting()) { nav.selectTab(Tab.Profile) },
                        if (accountShared.provider == "nuvio" && signOutAllowed && repository.accounts.nuvio.collectAsState().value.session != null) app.harbor.android.ui.AccountItem("Sign out of Nuvio", R.drawable.set_account_setup) { nuvioSignOut = true }
                        else if (accountShared.provider == "nuvio" && signOutAllowed) app.harbor.android.ui.AccountItem("Sign in to Nuvio", R.drawable.set_account_setup) { app.harbor.android.ui.SettingsJump.value = "Nuvio"; nav.selectTab(Tab.Profile) }
                        else null,
                        if (handle != null && signOutAllowed) app.harbor.android.ui.AccountItem("Sign out of Harbor", R.drawable.set_account_setup) { rootSignOut = true } else null,
                    ),
                    onSwitch = { repository.showProfilePicker() },
                    onDismiss = { accountOpen = false },
                )
            }
            if (!tv && !kids) app.harbor.android.ui.NotificationPanel(
                repository, wide, onOpenProfile = { myProfile = it }, onOpenCommunity = { nav.navigate("community") { launchSingleTop = true } }, onOpenShow = { open(it) },
            )
            if (!tv && !kids) app.harbor.android.ui.together.TogetherHost(
                repository, Modifier.align(Alignment.BottomCenter), resolve = ::resolve,
                onPlay = { type, metaId, videoId, title -> myProfile = null; searchOpen = false; nav.openStreams(type, metaId, videoId, title) },
                onTitle = { myProfile = null; open(it) },
                onSettings = { myProfile = null; searchOpen = false; nav.selectTab(Tab.Profile) },
            )
            myProfile?.let { h ->
                app.harbor.android.ui.profile.ProfileOverlay(
                    repository,
                    h,
                    onOpenMeta = { myProfile = null; open(it) },
                    onOpenSharedList = { listHandle, listId ->
                        myProfile = null
                        nav.navigate("sharedlist/${enc(listHandle)}/${enc(listId)}")
                    },
                ) { myProfile = null }
            }
            if (tv) app.harbor.android.ui.tv.TvDeviceRemoteHost() else app.harbor.android.ui.devices.DeviceRemoteHost()
            app.harbor.android.ui.devices.DeviceNotices()
            if (rootSignOut) app.harbor.android.ui.RootSignOutDialog(repository) { rootSignOut = false }
            if (nuvioSignOut) app.harbor.android.ui.NuvioSignOutDialog(repository) { nuvioSignOut = false }
            // PC app-wide tracker toasts; the player owns its host while this activity is paused.
            if (!tv) app.harbor.android.player.TrackerSyncNotifications(repository.trackerSyncEvents, app.harbor.android.ui.HarborDisplay.settings)
            titleMenu?.let { meta -> app.harbor.android.ui.TitleMenuSheet(repository, meta, onOpen = browse::openMeta) { titleMenu = null } }
            if (searchOpen) {
                fun view(v: BrowseView) = { browseView = v; nav.selectTab(Tab.Home) }
                fun page(route: String) = { nav.navigate(route) { popUpTo(Tab.Home.route); launchSingleTop = true } }
                val G = app.harbor.android.ui.JumpGlyphs
                app.harbor.android.ui.SearchOverlay(
                    jumps = if (!wide) emptyList() else listOfNotNull(
                        app.harbor.android.ui.JumpTo("Home", G.home, view(BrowseView.Home)),
                        app.harbor.android.ui.JumpTo("Discover", G.discover, page("discover")),
                        app.harbor.android.ui.JumpTo("Movies", G.movies, view(BrowseView.Movies)),
                        app.harbor.android.ui.JumpTo("Shows", G.shows, view(BrowseView.Shows)),
                        app.harbor.android.ui.JumpTo("Anime", G.anime, view(BrowseView.Anime)).takeIf { !app.harbor.android.ui.HarborDisplay.settings.hideAnime },
                        app.harbor.android.ui.JumpTo("Manga", R.drawable.nav_manga, page("manga")).takeIf { !tv && app.harbor.android.ui.HarborDisplay.settings.mangaEnabled },
                        app.harbor.android.ui.JumpTo("eBooks", R.drawable.nav_ebook, page("ebooks")).takeIf { !tv && app.harbor.android.ui.HarborDisplay.settings.ebooksEnabled },
                        app.harbor.android.ui.JumpTo("Catalogs", R.drawable.nav_catalogs, page("catalogs")).takeIf { !tv && app.harbor.android.ui.HarborDisplay.settings.navShown("catalogs") },
                        app.harbor.android.ui.JumpTo("Live TV", R.drawable.nav_live, page("live")).takeIf { app.harbor.android.ui.HarborDisplay.settings.navShown("live") },
                        app.harbor.android.ui.JumpTo("Calendar", G.calendar, page("calendar")),
                        app.harbor.android.ui.JumpTo("My Library", G.library) { nav.selectTab(Tab.MyStuff) },
                        app.harbor.android.ui.JumpTo("Collections", G.collections, page("collections")),
                        app.harbor.android.ui.JumpTo("Downloads", G.downloads, page("downloads")),
                        app.harbor.android.ui.JumpTo("Your Devices", R.drawable.nav_devices, page("devices")).takeIf { app.harbor.android.ui.HarborDisplay.settings.navShown("devices") },
                    ),
                    // Results open over the page you searched from, so Back returns there (not to Home).
                    onSearch = { q -> app.harbor.android.ui.SearchBridge.pending.value = q; nav.navigate(Tab.Search.route) { launchSingleTop = true } },
                    onGenre = { g -> nav.openCatalog(AddonClient.CINEMETA_ID, "movie", "top", g, "$g Movies") },
                    onOpen = { open(it) },
                    onClose = { searchOpen = false },
                )
            }
            if (!tv) {
                val lockedTab = when {
                    route == "discover" -> "discover"
                    route == Tab.MyStuff.route -> "library"
                    route == "calendar" -> "calendar"
                    route == "addons" -> "addons"
                    route == "sports" -> "sports"
                    route == "live" || route == "livetv" -> "liveTv"
                    route == Tab.Home.route && browseView == BrowseView.Movies -> "movies"
                    route == Tab.Home.route && browseView == BrowseView.Shows -> "shows"
                    route == Tab.Home.route && browseView == BrowseView.Anime -> "anime"
                    else -> null
                }
                app.harbor.android.ui.AccountTabLock(repository, lockedTab) { browseView = BrowseView.Home; nav.selectTab(Tab.Home) }
                if (route == Tab.Profile.route && app.harbor.android.data.KidsFilter.activeKid != null && repository.accounts.shared.collectAsState().value.kidParentPinHash != null) {
                    var kidSettingsUnlocked by remember(repository.activeProfile.collectAsState().value?.id, repository.accounts.nuvioSlot.collectAsState().value) { mutableStateOf(false) }
                    if (!kidSettingsUnlocked) {
                        Box(Modifier.fillMaxSize().harborPage().clickable {})
                        app.harbor.android.ui.ParentalPinDialog(
                            subtitle = "Parental controls are on. Ask a grown-up to enter the parent PIN to access settings.",
                            onDismiss = { if (!kidSettingsUnlocked) { browseView = BrowseView.Home; nav.selectTab(Tab.Home) } },
                        ) { pin ->
                            repository.verifyKidParentPin(pin)
                            kidSettingsUnlocked = true
                        }
                    }
                }
            }
            }
        }
    }
    }
    }
}

/**
 * The phone's tab bar, a floating pill: four sections as icons, the open one a white capsule with
 * its name, then More for the others (Home, Discover, Movies and Shows come first unless you arranged them). Search and your picture live in the top bar.
 */
@Composable
private fun TabBar(route: String?, view: BrowseView, inTopBar: Boolean = false, onSelect: (app.harbor.android.ui.PhoneSection) -> Unit) {
    val settings = app.harbor.android.ui.HarborDisplay.settings
    val phoneOnly = !app.harbor.android.perf.Perf.isTv
    // The first four sections (Harbor's order, or yours from Settings > Customize navigation) sit in the bar and the
    // others that are on go behind "More", unless only one is left over: then it sits in the bar itself.
    val kids = phoneOnly && app.harbor.android.data.KidsFilter.activeKid != null
    val (sections, extras) = if (kids) listOf(PhoneSection.Home, PhoneSection.Movies, PhoneSection.Shows) to emptyList()
    else app.harbor.android.ui.BarSections.split(app.harbor.android.ui.BarSections.shown(settings).filter { phoneOnly || (it != PhoneSection.Manga && it != PhoneSection.Ebooks) })
    val folded = extras.isNotEmpty()
    val current = when {
        route == "discover" -> PhoneSection.Discover
        route == "manga" -> PhoneSection.Manga
        route == "ebooks" -> PhoneSection.Ebooks
        route == "live" -> PhoneSection.Live
        route == Tab.MyStuff.route -> PhoneSection.Library
        route == "calendar" -> PhoneSection.Calendar
        route == "collections" -> PhoneSection.Collections
        route == "downloads" -> PhoneSection.Downloads
        route == "catalogs" -> PhoneSection.Catalogs
        route == "devices" -> PhoneSection.Devices
        route == "plugins" || route?.startsWith("plugintitle") == true -> PhoneSection.Plugins
        route != Tab.Home.route -> null
        view == BrowseView.Movies -> PhoneSection.Movies
        view == BrowseView.Shows -> PhoneSection.Shows
        view == BrowseView.Anime -> PhoneSection.Anime
        else -> PhoneSection.Home
    }
    var moreOpen by remember { mutableStateOf(false) }
    // A floating pill (the user's pick): the open tab is a white capsule with its name; the others are icons.
    // It never stretches: on an upright tablet it stays a centred pill. A phone held sideways has little height, so it is shorter there.
    val sideways = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp > it.screenHeightDp }
    // An upright tablet has the room for a slightly bigger pill.
    val big = !inTopBar && !sideways && app.harbor.android.ui.tabletLayout()
    val chipHeight = if (inTopBar) 34.dp else if (sideways) 36.dp else if (big) 52.dp else 44.dp
    val barHeight = if (inTopBar) 44.dp else if (sideways) 48.dp else if (big) 68.dp else 58.dp
    val chips: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        sections.forEach { section ->
            TabChip(section.glyph, section.label, section == current, chipHeight, big = big) { moreOpen = false; onSelect(section) }
        }
        if (folded) {
            // Inside one of them, "More" turns into that section, so the bar still says where you are.
            val inside = current?.takeIf { it in extras }
            if (inside != null) TabChip(inside.glyph, inside.label, true, chipHeight, opensMenu = true, big = big) { moreOpen = !moreOpen }
            else TabChip(null, "More", false, chipHeight, opensMenu = true, big = big, menuOut = moreOpen) { moreOpen = !moreOpen }
        }
    }
    val motion = app.harbor.android.ui.rememberMoreMotion(moreOpen && folded)
    val grow: @Composable (up: Boolean) -> Unit = { up ->
        app.harbor.android.ui.GrowingBar(motion, barHeight, up, big, extras, current, onPick = { moreOpen = false; onSelect(it) }, chips = chips)
    }
    Box(Modifier.fillMaxWidth()) {
        if (moreOpen && folded && !inTopBar) app.harbor.android.ui.TapAway(Modifier.align(Alignment.BottomStart)) { moreOpen = false }
        Box(
            // In the top bar (a phone held sideways) the bar itself places it; at the bottom it clears the gesture bar.
            if (inTopBar) Modifier.fillMaxWidth()
            else Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = if (sideways) 4.dp else 6.dp, bottom = if (sideways) 6.dp else 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.widthIn(max = if (inTopBar) 420.dp else if (big) 490.dp else 440.dp).fillMaxWidth()) {
                if (!inTopBar) grow(true)
                else {
                    Row(
                        Modifier.fillMaxWidth().height(barHeight).clip(RoundedCornerShape(50)).background(HarborColors.Elevated)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, content = chips,
                    )
                    // The page lies over the top bar, so the grown one is a window of its own, right over this one.
                    if (motion.out) androidx.compose.ui.window.Popup(
                        onDismissRequest = { moreOpen = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = moreOpen),
                    ) { Box(Modifier.width(maxWidth)) { grow(false) } }
                }
            }
        }
    }
}

/** One place in the phone's section bar: the open one is a white capsule with its name, the rest icons. */
@Composable
private fun TabChip(glyph: Int?, label: String, on: Boolean, height: androidx.compose.ui.unit.Dp, opensMenu: Boolean = false, big: Boolean = false, menuOut: Boolean = false, onClick: () -> Unit) {
    val name = app.harbor.android.i18n.I18n.tr(label)
    // While the bar is grown, the dots stand up in a soft circle.
    val turn by androidx.compose.animation.core.animateFloatAsState(if (menuOut) 90f else 0f, tween(260), label = "dots")
    val held = 0.13f * turn / 90f
    Row(
        Modifier.height(height).clip(RoundedCornerShape(50))
            .background(if (on) HarborColors.Ink else HarborColors.Ink.copy(alpha = held))
            .clickable(onClickLabel = name, onClick = onClick)
            .animateContentSize()
            .padding(horizontal = if (on && glyph != null) (if (big) 19.dp else 16.dp) else (if (big) 14.dp else 12.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        val tint = if (on) HarborColors.Canvas else if (menuOut || HarborGlass.on) HarborColors.Ink else HarborColors.InkSubtle
        if (glyph != null) Icon(androidx.compose.ui.res.painterResource(glyph), if (on) null else name, tint = tint, modifier = Modifier.size(if (big) 25.dp else 21.dp))
        else Icon(androidx.compose.material.icons.Icons.Rounded.MoreHoriz, name, tint = tint, modifier = Modifier.size(if (big) 28.dp else 24.dp).graphicsLayer { rotationZ = turn })
        if (on && glyph != null) {
            app.harbor.android.i18n.Text(label, color = HarborColors.Canvas, fontSize = if (big) 15.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (opensMenu) Icon(androidx.compose.material.icons.Icons.Rounded.UnfoldMore, null, tint = HarborColors.Canvas.copy(alpha = 0.6f), modifier = Modifier.size(15.dp))
        }
    }
}

/** TV: the side bar beside the pages (ui/tv/TvShell.kt). Phone and tablet: the pages as they are. */
@Composable
private fun TvChrome(
    tv: Boolean,
    route: String?,
    view: BrowseView,
    onSelect: (Tab) -> Unit,
    onView: (BrowseView) -> Unit,
    onPage: (String) -> Unit,
    onProfile: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (tv) app.harbor.android.ui.tv.TvShell(route, view, onSelect, onView, onPage, onProfile, content) else content()
}

private fun enc(value: String): String = Uri.encode(value)

// A section always opens at its top page, as Harbor's sidebar does: restoring a tab's saved
// pages brought back the title page you were leaving, so the tap seemed to do nothing.
private fun NavHostController.selectTab(tab: Tab) = navigate(tab.route) {
    popUpTo(Tab.Home.route)
    launchSingleTop = true
}

private fun NavHostController.openDetail(meta: Meta) = app.harbor.android.ui.MetaPreview.put(meta).let { navigate("detail/${enc(meta.type)}/${enc(meta.id)}") }

/** Plays a title: on the device a remote is open for, as PC's phone app does, or else here. */
private fun NavHostController.playHere(type: String, metaId: String, videoId: String, title: String, queueItem: String? = null) {
    if (app.harbor.android.data.devices.RemoteSession.play(type, metaId, videoId, title)) {
        app.harbor.android.i18n.I18n.toast(context, "Sent to remote device", android.widget.Toast.LENGTH_SHORT).show()
    } else openStreams(type, metaId, videoId, title, queueItem)
}

private fun NavHostController.openStreams(type: String, metaId: String, videoId: String, title: String, queueItem: String? = null, browse: Boolean = false) =
    navigate("streams/${enc(type)}/${enc(metaId)}/${enc(videoId)}?title=${enc(title)}&queue=${enc(queueItem.orEmpty())}&browse=$browse")

private fun NavHostController.openCatalog(addonId: String, type: String, catalogId: String, genre: String?, title: String) =
    navigate("catalog/${enc(addonId)}/${enc(type)}/${enc(catalogId)}?genre=${enc(genre.orEmpty())}&title=${enc(title)}")

/** A section in the tablet's side rail, or in what its "More" opens. */
private class RailItem(val id: String, val glyph: Int, val label: String, val on: Boolean, val open: () -> Unit)

/** Harbor's desktop sidebar, for tablets: the mark, the first sections and "More" for the rest, and the profile at the foot. */
@Composable
private fun SideRail(route: String?, view: BrowseView, moreOpen: Boolean, onMore: (List<RailItem>?) -> Unit, onRows: (RailRows) -> Unit, onSelect: (Tab) -> Unit, onView: (BrowseView) -> Unit, onPage: (String) -> Unit, onOpenProfile: (String) -> Unit) {
    val repository = (LocalContext.current.applicationContext as HarborApp).repository
    val profile = repository.activeProfile.collectAsState().value
    var menu by androidx.compose.runtime.remember { mutableStateOf(false) }
    val settingsNew = app.harbor.android.ui.SettingsNews.waiting()
    androidx.compose.foundation.layout.Column(
        Modifier.width(SideRailWidth).fillMaxHeight().glassRail(RailColor).statusBarsPadding().navigationBarsPadding().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The first sections, and "More" for the rest: on a short screen the icons share the height (at most
        // 56 dp each) instead of scrolling; the profile always stays at the foot.
        androidx.compose.foundation.layout.Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
        // Harbor's mark at the top of the rail, as the desktop sidebar has it.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            app.harbor.android.ui.theme.HarborMark(Modifier.size(width = 39.dp, height = 35.dp))
        }
        Box(Modifier.height(10.dp))
        // Harbor's sidebar in PC's order (nav-items.tsx; search lives in the top bar): Home, Discover, Plugins,
        // Movies, Shows, Anime, Calendar, Library, Collections, Downloads, then Settings. On a tablet, the order of Settings > Customize navigation.
        val homeView = route == Tab.Home.route
        val kids = !app.harbor.android.perf.Perf.isTv && app.harbor.android.data.KidsFilter.activeKid != null
        val shown = app.harbor.android.ui.HarborDisplay.settings
        val phoneOnly = !app.harbor.android.perf.Perf.isTv
        val plugins = app.harbor.android.data.plugins.Plugins.state.collectAsState().value.installed.isNotEmpty()
        fun page(p: app.harbor.android.ui.ExtraPage, on: Boolean = route == p.route) = RailItem(p.route, p.glyph, p.label, on) { onPage(p.route) }
        fun view(id: String, v: BrowseView, label: String = v.label) = RailItem(id, v.glyph, label, homeView && view == v) { onView(v) }
        val items = if (kids) listOf(view("home", BrowseView.Home, "Home"), view("movies", BrowseView.Movies), view("shows", BrowseView.Shows)) else listOfNotNull(
            view("home", BrowseView.Home, "Home"),
            page(app.harbor.android.ui.ExtraPage.DiscoverPage),
            // Plugins sits under Discover, as on PC, once a plugin is installed.
            page(app.harbor.android.ui.ExtraPage.PluginsPage, route == "plugins" || route?.startsWith("plugintitle") == true).takeIf { plugins && shown.navShown("plugins") },
            view("movies", BrowseView.Movies),
            view("shows", BrowseView.Shows),
            view("anime", BrowseView.Anime).takeIf { !shown.hideAnime },
            // Manga sits right after Anime on tablets (mirrors PC nav-items.tsx; never shown on TV).
            RailItem("manga", R.drawable.nav_manga, "Manga", route == "manga") { onPage("manga") }.takeIf { phoneOnly && shown.mangaEnabled },
            RailItem("ebook", R.drawable.nav_ebook, "eBooks", route == "ebooks") { onPage("ebooks") }.takeIf { phoneOnly && shown.ebooksEnabled },
            RailItem("catalogs", R.drawable.nav_catalogs, "Catalogs", route == "catalogs") { onPage("catalogs") }.takeIf { phoneOnly && shown.navShown("catalogs") },
            page(app.harbor.android.ui.ExtraPage.LivePage).takeIf { shown.navShown("live") },
            page(app.harbor.android.ui.ExtraPage.CalendarPage).takeIf { shown.navShown("calendar") },
            RailItem("library", Tab.MyStuff.glyph, "Library", route == Tab.MyStuff.route) { onSelect(Tab.MyStuff) },
            page(app.harbor.android.ui.ExtraPage.CollectionsPage).takeIf { shown.navShown("collections") },
            page(app.harbor.android.ui.ExtraPage.DownloadsPage).takeIf { shown.navShown("downloads") },
            page(app.harbor.android.ui.ExtraPage.DevicesPage).takeIf { shown.navShown("devices") },
        )
        app.harbor.android.ui.BarSections.rail(items, shown) { it.id }.takeIf { phoneOnly && !kids }.orEmpty().ifEmpty { items }.let { all ->
            val (first, rest) = app.harbor.android.ui.BarSections.split(all, app.harbor.android.ui.BarSections.railPlaces(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp))
            var top by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            first.forEachIndexed { i, it -> RailIcon(it.glyph, it.label, it.on, modifier = if (i == 0) Modifier.onGloballyPositioned { at -> top = at.positionInRoot().y + at.size.height / 2f } else Modifier) { onMore(null); it.open() } }
            if (rest.isNotEmpty()) RailIcon(null, "More", moreOpen || rest.any { it.on }, turned = moreOpen, modifier = Modifier.onGloballyPositioned { onRows(RailRows(top, (it.positionInRoot().y + it.size.height / 2f - top) / first.size, first.size)) }) { onMore(rest.takeIf { !moreOpen }) }
        }
        // Settings closes the list, where Community was (Community moved into the picture's menu).
        RailIcon(R.drawable.nav_settings, "Settings", route == Tab.Profile.route, isNew = settingsNew) { onMore(null); onSelect(Tab.Profile) }
        }
        Box(Modifier.height(8.dp))
        // PC shows this only in Big Picture's status bar (bp-status.tsx), so only the TV rail has it.
        if (app.harbor.android.perf.Perf.isTv && app.harbor.android.ui.rememberSyncQueueStale(repository)) {
            Box(Modifier.padding(bottom = 8.dp).size(32.dp), contentAlignment = Alignment.Center) {
                app.harbor.android.ui.StaleSyncIndicator()
            }
        }
        Box {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(50)).then(
                    if (route == Tab.Profile.route) Modifier.border(2.dp, HarborColors.Accent, RoundedCornerShape(50)) else Modifier,
                ).clickable { onMore(null); menu = true },
                contentAlignment = Alignment.Center,
            ) {
                ProfileAvatar(profile, 48.dp)
                RailAccountMenu(repository, menu, onDismiss = { menu = false }, onOpenProfile = onOpenProfile,
                    onCommunity = { onPage(app.harbor.android.ui.ExtraPage.CommunityPage.route) }, onSettings = { onSelect(Tab.Profile) }, settingsNew = settingsNew)
            }
            val waiting = app.harbor.android.data.notifications.NotificationCenter.state.collectAsState().value.waiting
            app.harbor.android.ui.UnreadBadge(waiting, Modifier.align(Alignment.TopEnd))
        }
    }
}

/**
 * PC's account menu (chrome/sidebar.tsx) over the rail's picture: View my profile, Messages, Manage
 * profiles, Community, Settings and Sign out of Harbor. Signed out of Harbor, the first row opens the Harbor account page.
 */
@Composable
private fun RailAccountMenu(
    repository: app.harbor.android.data.Repository, open: Boolean, onDismiss: () -> Unit,
    onOpenProfile: (String) -> Unit, onCommunity: () -> Unit, onSettings: () -> Unit, settingsNew: Boolean,
) {
    val harbor by repository.accounts.harbor.collectAsState()
    val bell by app.harbor.android.data.notifications.NotificationCenter.state.collectAsState()
    val handle = harbor?.user?.handle ?: harbor?.user?.username
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var confirmSignOut by androidx.compose.runtime.remember { mutableStateOf(false) }
    var confirmNuvioSignOut by androidx.compose.runtime.remember { mutableStateOf(false) }
    val nuvio by repository.accounts.nuvio.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val active by repository.activeProfile.collectAsState()
    val slot by repository.accounts.nuvioSlot.collectAsState()
    val primary = if (shared.provider == "nuvio") slot == 1 else active?.id == shared.primaryProfileId
    val canSignOut = primary || (if (shared.provider == "nuvio") shared.nuvioPrivileges else shared.privileges).canSignOutRoot
    androidx.compose.material3.MaterialTheme(shapes = androidx.compose.material3.MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(12.dp))) {
        androidx.compose.material3.DropdownMenu(
            expanded = open, onDismissRequest = onDismiss,
            offset = androidx.compose.ui.unit.DpOffset(62.dp, 0.dp),
            containerColor = HarborColors.Elevated,
            border = androidx.compose.foundation.BorderStroke(1.dp, HarborColors.EdgeSoft),
            modifier = Modifier.width(236.dp),
        ) {
            @Composable fun item(glyph: Int, label: String, count: Int = 0, isNew: Boolean = false, onClick: () -> Unit) = androidx.compose.material3.DropdownMenuItem(
                text = { app.harbor.android.i18n.Text(label, color = HarborColors.Ink, fontSize = 14.sp) },
                leadingIcon = { app.harbor.android.i18n.Icon(androidx.compose.ui.res.painterResource(glyph), null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp)) },
                trailingIcon = if (isNew) ({ app.harbor.android.ui.NewTag() }) else if (count > 0) ({ app.harbor.android.ui.UnreadBadge(count) }) else null,
                onClick = { onDismiss(); onClick() },
            )
            if (!app.harbor.android.perf.Perf.isTv && app.harbor.android.data.KidsFilter.activeKid != null) {
                item(R.drawable.set_users, "Manage profiles") { repository.showProfilePicker() }
                return@DropdownMenu
            }
            if (handle != null) item(R.drawable.set_user, "View my profile") { onOpenProfile(handle) }
            // Straight to Settings → Harbor account (sign in), not whichever settings page was open last.
            else item(R.drawable.set_user, "Harbor account") { app.harbor.android.ui.SettingsJump.value = "HarborAccount"; onSettings() }
            if (bell.account != null) item(R.drawable.set_bell, "Notifications", bell.unread) { app.harbor.android.data.notifications.NotificationCenter.open = true }
            if (handle != null) item(R.drawable.set_message, "Messages", bell.messages) { app.harbor.android.ui.SocialJump.pending.value = app.harbor.android.ui.SocialJump.Messages; onCommunity() }
            item(R.drawable.set_users, "Manage profiles") { repository.showProfilePicker() }
            item(R.drawable.set_users, "Community", onClick = onCommunity)
            if (!app.harbor.android.perf.Perf.isTv) item(R.drawable.set_play, "Watch together") { app.harbor.android.data.together.Together.sheet.value = true }
            item(R.drawable.nav_settings, "Settings", isNew = settingsNew, onClick = onSettings)
            if (shared.provider == "nuvio" && canSignOut && nuvio.session != null) {
                androidx.compose.material3.HorizontalDivider(color = HarborColors.EdgeSoft)
                item(R.drawable.set_account_setup, "Sign out of Nuvio") { confirmNuvioSignOut = true }
            } else if (shared.provider == "nuvio" && canSignOut) {
                androidx.compose.material3.HorizontalDivider(color = HarborColors.EdgeSoft)
                item(R.drawable.set_account_setup, "Sign in to Nuvio") { app.harbor.android.ui.SettingsJump.value = "Nuvio"; onSettings() }
            }
            if (handle != null && canSignOut) {
                androidx.compose.material3.HorizontalDivider(color = HarborColors.EdgeSoft)
                item(R.drawable.set_account_setup, "Sign out of Harbor") { confirmSignOut = true }
            }
        }
    }
    if (confirmNuvioSignOut && canSignOut) app.harbor.android.ui.NuvioSignOutDialog(repository) { confirmNuvioSignOut = false }
    if (confirmSignOut && canSignOut) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { app.harbor.android.i18n.Text("Sign out of Harbor?") },
        text = { app.harbor.android.i18n.Text("Your profile, friends and messages stay on your account. Sign in again any time.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { confirmSignOut = false; scope.launch { if (repository.accounts.canSignOutRoot()) repository.accounts.harborSignOut() } }) { app.harbor.android.i18n.Text("Sign out") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmSignOut = false }) { app.harbor.android.i18n.Text("Cancel") } },
    )
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RailIcon(glyph: Int?, label: String, on: Boolean, isNew: Boolean = false, turned: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // Harbor's rail: the glyph alone, accent when active, no pill or label.
    Box(
        modifier.weight(1f, fill = false).sizeIn(maxWidth = 56.dp, maxHeight = 56.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
            // Touch only: a key press (Enter in search) mustn't park focus here and draw a box round it.
            .focusProperties { canFocus = app.harbor.android.perf.Perf.isTv }
            .clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // No glyph: the three dots of "More".
        val icon = glyph?.let { androidx.compose.ui.res.painterResource(it) } ?: androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.MoreHoriz)
        // The dots stand up while the rest are out.
        val turn by androidx.compose.animation.core.animateFloatAsState(if (turned) 90f else 0f, tween(260), label = "dots")
        Icon(icon, app.harbor.android.i18n.I18n.tr(label), tint = if (on) HarborColors.Accent else HarborColors.Ink.copy(alpha = 0.82f), modifier = Modifier.size(26.dp).graphicsLayer { rotationZ = turn })
        if (isNew) app.harbor.android.ui.NewDot(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp))
    }
}

/**
 * The rest of the sections: the side rail slides wider, and they stand beside its icons, in line with them ([rows]).
 * The page beside it dims; a tap there closes it.
 */
@Composable
private fun RailMore(open: Boolean, items: List<RailItem>, rows: RailRows, onClose: () -> Unit) {
    val motion = app.harbor.android.ui.rememberMoreMotion(open)
    if (open) androidx.activity.compose.BackHandler(onBack = onClose)
    if (!motion.out || items.isEmpty()) return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = motion.grown.coerceIn(0f, 1f) }.background(Color(0xFF08090B).copy(alpha = 0.62f))
                .then(if (open) Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onClose) else Modifier),
        )
        // It reaches a little under the rail, so the spring never opens a gap between them.
        val shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        Box(
            Modifier.offset(x = -RailMoreSlack).width(RailMoreWidth + RailMoreSlack).fillMaxHeight()
                .graphicsLayer { translationX = (motion.grown - 1f) * RailMoreWidth.toPx() * if (rtl) -1 else 1 }
                .then(if (HarborGlass.on) Modifier else Modifier.shadow(24.dp, shape)).glass(shape, RailColor, floats = true)
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
                .padding(start = RailMoreSlack),
        ) {
            val pitch = with(density) { rows.pitch.toDp() }
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = with(density) { (rows.first - rows.pitch / 2).coerceAtLeast(0f).toDp() }, bottom = 24.dp)) {
                val nearest = items.indices.minOf { kotlin.math.abs(it - rows.dots) }
                val furthest = items.indices.maxOf { kotlin.math.abs(it - rows.dots) }
                items.forEachIndexed { i, item ->
                    val tint = if (item.on) HarborColors.Accent else HarborColors.Ink.copy(alpha = 0.86f)
                    Row(
                        Modifier.fillMaxWidth().height(pitch).padding(start = 4.dp, end = 10.dp, top = 2.dp, bottom = 2.dp)
                            // The ones nearest the dots come first.
                            .graphicsLayer {
                                val p = motion.item(kotlin.math.abs(i - rows.dots) - nearest, furthest - nearest + 1)
                                alpha = p
                                translationX = (1f - p) * 18.dp.toPx() * if (rtl) 1 else -1
                            }.clip(RoundedCornerShape(14.dp)).clickable { onClose(); item.open() }.padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(androidx.compose.ui.res.painterResource(item.glyph), null, tint = tint, modifier = Modifier.size(24.dp))
                        app.harbor.android.i18n.Text(
                            item.label, color = tint, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
                            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Where the rail's icons stand, in px: the middle of the first, the way from one to the next, and which place the dots have. */
private data class RailRows(val first: Float = 0f, val pitch: Float = 1f, val dots: Int = 0)

private val RailColor get() = HarborColors.Rail
private val RailMoreWidth = 190.dp
private val RailMoreSlack = 30.dp

/** A NavHost page, inside the TV chrome's margins for its route (see TvPage). Phones: as composable. */
private fun androidx.navigation.NavGraphBuilder.tvPage(
    route: String,
    arguments: List<androidx.navigation.NamedNavArgument> = emptyList(),
    content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit,
) = composable(route, arguments = arguments) { entry ->
    if (app.harbor.android.perf.Perf.isTv) app.harbor.android.ui.tv.TvPage(route) { content(entry) }
    // The canvas behind a Settings page hides the rail lying under it.
    else Box(if (route in SettingsPages) Modifier.fillMaxSize().harborPage() else Modifier.fillMaxSize().padding(start = LocalRailWidth.current)) { content(entry) }
}

/**
 * A phone held sideways has no tab bar at the bottom: the sections sit in the top bar (PhoneTopBar),
 * which Home and Discover draw themselves. Library, Search and Settings get it here, or they had no
 * way to another section but the system Back.
 */
@Composable
private fun SidewaysTopBar(on: Boolean, content: @Composable () -> Unit) {
    // The content keeps one place either way up: in two, turning the phone started the page over.
    androidx.compose.foundation.layout.Column(if (on) Modifier.fillMaxSize().harborPage() else Modifier.fillMaxSize()) {
        if (on) app.harbor.android.ui.PhoneTopBar(solid = true)
        Box(Modifier.weight(1f).then(if (on) Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.statusBars) else Modifier)) { content() }
    }
}
