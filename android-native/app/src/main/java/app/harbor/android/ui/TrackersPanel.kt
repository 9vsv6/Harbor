package app.harbor.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AniList
import app.harbor.android.data.AppSettings
import app.harbor.android.data.DeviceCode
import app.harbor.android.data.Letterboxd
import app.harbor.android.data.LetterboxdSettings
import app.harbor.android.data.Mal
import app.harbor.android.data.Repository
import app.harbor.android.data.Simkl
import app.harbor.android.data.Trakt
import app.harbor.android.data.TrackerAuth
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.verticalScroll

/*
 * Settings → Account & sync → Trackers, as Harbor's (trackers-panel.tsx and each tracker's
 * panel): a tab per tracker with its logo and a dot when connected, "N of 7 connected", then
 * that tracker's page: the connect card or "Your … account", and its options.
 * Harbor connects with its own registered apps; those need Harbor's server, so here the
 * first connect asks for the user's own app id (kept per profile).
 */

enum class Tracker(val label: String, val logo: Int, val blurb: String, val site: String) {
    Trakt("Trakt", R.drawable.logo_trakt, "Scrobbles what you play, syncs your watchlist, and powers recommendations.", "https://trakt.tv"),
    Simkl("Simkl", R.drawable.logo_simkl, "Marks finished shows as watched and keeps plan-to-watch in step across apps.", "https://simkl.com"),
    AniList("AniList", R.drawable.logo_anilist, "Shows your anime lists as rails and keeps episode progress up to date.", "https://anilist.co"),
    Mal("MyAnimeList", R.drawable.logo_mal, "Syncs anime progress and lets you browse your MAL list inside Harbor.", "https://myanimelist.net"),
    Letterboxd("Letterboxd", R.drawable.logo_letterboxd, "Brings your watchlist, diary, likes and lists in through the Stremboxd bridge.", "https://letterboxd.com"),
    PublicMetaDb("PublicMetaDB", R.drawable.logo_publicmetadb, "Tracks watch history, syncs resume points and keeps a watchlist on PublicMetaDB.", "https://publicmetadb.com"),
    Refract("Refract", R.drawable.logo_refract, "Sends watched movies, episodes and watchlist changes to Refract.", "https://getrefract.app"),
}

@Composable
fun TrackersPanel(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, only: Tracker? = null) {
    val trackers by repository.trackers.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    fun authOf(t: Tracker): TrackerAuth? = when (t) {
        Tracker.Trakt -> trackers.trakt
        Tracker.Simkl -> trackers.simkl
        Tracker.AniList -> trackers.anilist
        Tracker.Mal -> trackers.mal
        Tracker.Letterboxd, Tracker.PublicMetaDb, Tracker.Refract -> null
    }
    val pmdb by repository.accounts.pmdb.collectAsState()
    fun connected(t: Tracker) = when (t) {
        Tracker.Letterboxd -> settings.letterboxd.enabled && settings.letterboxd.username.isNotBlank()
        Tracker.PublicMetaDb -> pmdb != null
        Tracker.Refract -> trackers.refract != null
        else -> authOf(t)?.accessToken != null
    }
    var picked by rememberSaveable { mutableStateOf(Tracker.Trakt) }
    // Harbor PC's sidebar gives each tracker its own page; the tab bar is for the combined page.
    val active = only ?: picked

    if (only == null) TrackerTabs(active, ::connected) { picked = it }
    val count = Tracker.entries.count(::connected)
    if (count > 0) StatusDot("$count of ${Tracker.entries.size} connected")

    androidx.compose.runtime.key(active, profile?.id) {
        // index.css harbor-cascade-in: 190 ms ease-out, rising from 6 px.
        val entrance = remember { Animatable(0f) }
        LaunchedEffect(Unit) { entrance.animateTo(1f, tween(190, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f))) }
        Column(Modifier.graphicsLayer { alpha = entrance.value; translationY = (1f - entrance.value) * 6.dp.toPx() }, verticalArrangement = Arrangement.spacedBy(36.dp)) {
            when (active) {
                Tracker.Trakt -> TraktPage(repository, settings, set, authOf(Tracker.Trakt))
                Tracker.Simkl -> SimklPage(repository, settings, set, authOf(Tracker.Simkl))
                Tracker.AniList -> AniListPage(repository, settings, set, authOf(Tracker.AniList))
                Tracker.Mal -> MalPage(repository, settings, set, authOf(Tracker.Mal))
                Tracker.Letterboxd -> LetterboxdPage(repository, settings, set)
                Tracker.PublicMetaDb -> PublicMetaDbPage(repository, settings, set)
                Tracker.Refract -> RefractPage(repository)
            }
            if (!app.harbor.android.perf.Perf.isTv && active != Tracker.PublicMetaDb && active != Tracker.Refract) {
                ImportRatingsSettings(repository)
            }
        }
    }
}

/** settings/shared.tsx ToggleRow: 76 px rows, 48 x 32 switch, and an explicit lock reason. */
@Composable
private fun TrackerToggle(title: String, body: String?, checked: Boolean, lockReason: String? = null, onChange: (Boolean) -> Unit) {
    val effective = checked && lockReason == null
    val knob by animateDpAsState(if (effective) 16.dp else 0.dp, tween(150), label = "tracker switch")
    Column(Modifier.alpha(if (lockReason == null) 1f else 0.6f)) {
        RowRule()
        Row(
            Modifier.fillMaxWidth().toggleable(effective, enabled = lockReason == null, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 76.dp).padding(vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, color = HarborColors.Ink, fontSize = 16.5.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f, fill = false))
                    if (lockReason != null) Icon(Icons.Rounded.Lock, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                }
                (lockReason ?: body)?.let { Text(it, color = if (lockReason == null) HarborColors.InkMuted else HarborColors.InkSubtle, fontSize = 15.5.sp, lineHeight = 22.sp) }
            }
            Box(Modifier.size(48.dp, 32.dp).clip(CircleShape).background(if (effective) HarborColors.Ink else HarborColors.Raised)) {
                Box(Modifier.padding(3.dp).offset(x = knob).size(26.dp).clip(CircleShape).background(HarborColors.Canvas))
            }
        }
    }
}

/** settings/kit.tsx SettingGroup, with the shared PC uppercase group label. */
@Composable
private fun TrackerGroup(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.heightIn(min = 38.dp).padding(top = 6.dp), contentAlignment = Alignment.CenterStart) {
            Text(title.uppercase(), color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.72.sp)
        }
        Column { content() }
    }
}

/** settings/kit.tsx SettingsModal, shared only by the phone/tablet tracker flows. */
@Composable
internal fun TrackerModal(title: String, onClose: () -> Unit, importStyle: Boolean = false, content: @Composable () -> Unit) {
    val entrance = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val close by androidx.compose.runtime.rememberUpdatedState(onClose)
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(if (importStyle) 200 else 180, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f))) }
    fun dismiss() {
        if (closing) return
        closing = true
        scope.launch {
            entrance.animateTo(0f, tween(130, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)))
            close()
        }
    }
    val shape = RoundedCornerShape(if (importStyle) 16.dp else 6.dp)
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(16.dp).widthIn(max = if (importStyle) 520.dp else 640.dp).fillMaxWidth()
                .heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.8f).dp)
                .graphicsLayer {
                    alpha = entrance.value
                    scaleX = 1f - (1f - entrance.value) * if (importStyle) 0.04f else 0.03f
                    scaleY = scaleX
                    translationY = (1f - entrance.value) * (if (importStyle) 6.dp else 10.dp).toPx()
                }
                .clip(shape).background(if (importStyle) HarborColors.Elevated else HarborColors.Surface)
                .then(if (importStyle) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
                .verticalScroll(rememberScrollState()).padding(if (importStyle) 20.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = if (importStyle) FontWeight.Medium else FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = ::dismiss), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                }
            }
            content()
        }
    }
}

/** Harbor's sub-tab bar: logo, name, and a green dot on the ones connected. */
@Composable
private fun TrackerTabs(active: Tracker, connected: (Tracker) -> Boolean, onPick: (Tracker) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tracker.entries.forEach { t ->
            val on = t == active
            Row(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (on) HarborColors.Elevated else Color.Transparent)
                    .border(1.dp, if (on) HarborColors.Raised else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable { onPick(t) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Image(painterResource(t.logo), null, Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)))
                Text(t.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                if (connected(t)) Box(Modifier.size(7.dp).clip(CircleShape).background(Success))
            }
        }
    }
}

/** The tracker's profile picture, fetched once it's connected. */
@Composable
private fun rememberAvatar(auth: TrackerAuth?, fetch: suspend (TrackerAuth) -> String?): String? {
    var avatar by remember(auth?.accessToken) { mutableStateOf<String?>(null) }
    LaunchedEffect(auth?.accessToken) { avatar = auth?.takeIf { it.accessToken != null }?.let { runCatching { fetch(it) }.getOrNull() } }
    return avatar
}

/** "Use my … avatar as my Harbor avatar" (trakt-panel.tsx and the others). */
@Composable
private fun AvatarToggle(repository: Repository, service: String, avatar: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    if (avatar == null) return
    val scope = rememberCoroutineScope()
    LaunchedEffect(avatar, on) { if (on) repository.useTrackerAvatar(avatar, true, avatar) }
    val title = if (service == "MyAnimeList") "Use MyAnimeList avatar" else "Use my $service avatar as my Harbor avatar"
    val body = when (service) {
        "AniList" -> "Show your AniList profile picture as your Harbor avatar."
        "MyAnimeList" -> "Set your MyAnimeList profile picture as your Harbor avatar."
        else -> "Wear your $service profile picture across Harbor instead of the default."
    }
    TrackerToggle(title, body, on) { v ->
        onChange(v)
        scope.launch { repository.useTrackerAvatar(avatar, v, avatar) }
    }
}

/** sync-indicator-setting.tsx: the badge over the player when an episode syncs. */
@Composable
private fun SyncIndicatorSection(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    SettingsSection("Sync indicator", "The badge that appears over the player when an episode syncs to your tracker.") {
        ToggleRow("Show sync indicator", "Turn off to hide the sync badge during playback.", settings.syncIndicator) { v -> set { it.copy(syncIndicator = v) } }
        if (settings.syncIndicator) {
            HarborHeading("Position")
            HarborSelect(
                listOf("top-left" to "Top left", "top-right" to "Top right", "bottom-left" to "Bottom left", "bottom-right" to "Bottom right", "bottom-center" to "Bottom center"),
                settings.syncIndicatorPosition,
            ) { v -> set { it.copy(syncIndicatorPosition = v) } }
        }
    }
}

private fun signOut(repository: Repository, t: Tracker, auth: TrackerAuth) {
    val signedOut = auth.copy(accessToken = null, refreshToken = null, user = null)
    repository.updateTrackers {
        when (t) {
            Tracker.Trakt -> it.copy(trakt = signedOut)
            Tracker.Simkl -> it.copy(simkl = signedOut)
            Tracker.AniList -> it.copy(anilist = signedOut)
            Tracker.Mal -> it.copy(mal = signedOut)
            Tracker.Letterboxd, Tracker.PublicMetaDb -> it.copy(letterboxd = null)
            Tracker.Refract -> it.copy(refract = null)
        }
    }
}

// ---------------- Trakt ----------------

@Composable
private fun TraktPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, auth: TrackerAuth?) {
    val scope = rememberCoroutineScope()
    if (auth?.accessToken != null) {
        val avatar = rememberAvatar(auth) { Trakt.avatar(it) }
        SettingsSection("Your Trakt account", "Harbor scrobbles your playback to Trakt and keeps your watchlist in sync.") {
            TrackerIdentity(Tracker.Trakt, auth.user, avatar, auth.user?.let { "https://trakt.tv/users/$it" }) {
                if (settings.useTraktAvatar) scope.launch { repository.useTrackerAvatar(null, false, avatar) }
                set { it.copy(useTraktAvatar = false) }
                signOut(repository, Tracker.Trakt, auth)
            }
            AvatarToggle(repository, "Trakt", avatar, settings.useTraktAvatar) { v -> set { it.copy(useTraktAvatar = v) } }
        }
        if (app.harbor.android.perf.Perf.isTv) WatchlistMove(repository, auth)
        else WatchlistTransferSettings(repository)
        SettingsSection("Continue watching", "What you paused on other devices, as Harbor's \"Paused on Trakt\".") {
            TrackerToggle("Show Trakt's paused titles", null, settings.traktInContinueWatching) { v -> set { it.copy(traktInContinueWatching = v) } }
        }
    } else {
        DeviceConnect(
            tracker = Tracker.Trakt,
            auth = auth,
            needsSecret = true,
            builtInClientId = Trakt.HARBOR_CLIENT,
            registerUrl = "https://trakt.tv/oauth/applications/new",
            start = { id, _ -> Trakt.deviceCode(id) },
            await = { id, secret, code -> Trakt.awaitToken(id, secret.orEmpty(), code) },
            onSave = { signed -> repository.updateTrackers { it.copy(trakt = signed) } },
            after = { repository.refreshTrackers() },
        )
    }
    SettingsSection("Comments", "Comments and reviews posted by other Trakt members.") {
        TrackerToggle("Show comments on detail pages", "Adds a comments section to movie, show, and episode pages. No Trakt account needed to read them.", settings.showTraktComments) { v -> set { it.copy(showTraktComments = v) } }
        TrackerToggle(
            "Blur comments and reviews by default",
            "Comments and reviews on detail pages stay blurred until you reveal them, even when they are not tagged as spoilers. This one switch covers Trakt and Letterboxd.",
            settings.blurComments,
        ) { v -> set { it.copy(blurComments = v) } }
    }
}

/** trakt-panel/watchlist-sync.tsx: copy My List to Trakt, or Trakt's watchlist into My List. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchlistMove(repository: Repository, auth: TrackerAuth) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    SettingsSection("Move your watchlist", "Copy your Harbor watchlist over to Trakt, or pull your Trakt watchlist into Harbor.") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(enabled = busy == null, onClick = {
                busy = "export"
                scope.launch {
                    result = runCatching { repository.withTrakt { Trakt.addToWatchlist(it, repository.myList.value) } }
                        .fold({ "Added $it ${if (it == 1) "title" else "titles"} to your Trakt watchlist." }, { "Trakt didn't take the list: ${it.message?.take(80)}" })
                    busy = null
                }
            }) { Text(if (busy == "export") "Exporting…" else "Export to Trakt") }
            HGhostButton(enabled = busy == null, onClick = {
                busy = "import"
                scope.launch {
                    result = runCatching {
                        val incoming = repository.withTrakt { Trakt.watchlist(it) }.filter { !repository.inMyList(it.id) }
                        incoming.forEach { repository.toggleMyList(it) }
                        incoming.size
                    }.fold({ if (it == 0) "Your Harbor watchlist already has everything on Trakt's." else "Added $it ${if (it == 1) "title" else "titles"} from Trakt." }, { "Couldn't read your Trakt watchlist: ${it.message?.take(80)}" })
                    busy = null
                }
            }) { Text(if (busy == "import") "Importing…" else "Import from Trakt") }
        }
        result?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.5.sp) }
    }
}

// ---------------- Simkl ----------------

@Composable
private fun SimklPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, auth: TrackerAuth?) {
    val scope = rememberCoroutineScope()
    if (auth?.accessToken == null) {
        DeviceConnect(
            tracker = Tracker.Simkl,
            auth = auth,
            needsSecret = false,
            builtInClientId = Simkl.HARBOR_CLIENT,
            registerUrl = "https://simkl.com/settings/developer/new/",
            start = { id, _ -> Simkl.pin(id) },
            await = { id, _, code -> Simkl.awaitToken(id, code) },
            onSave = { signed -> repository.updateTrackers { it.copy(simkl = signed) } },
            after = {},
        )
        return
    }
    val avatar = rememberAvatar(auth) { Simkl.avatar(it) }
    SettingsSection("Connected", "Harbor will mark what you finish as watched on Simkl and sync your plan-to-watch list.") {
        TrackerIdentity(Tracker.Simkl, auth.user, avatar, auth.user?.let { "https://simkl.com/$it" }) {
            set { it.copy(
                useSimklAvatar = false, simklScrobble = true, simklEnableUserRatings = true,
                simklHomeRails = false, simklUpNextRail = false, simklTrendingRail = false,
                showSimklBadge = true, simklMoviesPlan = true, simklShowsWatching = true,
                simklShowsPlan = true, simklAnimeWatching = true, simklAnimePlan = true,
            ) }
            if (settings.useSimklAvatar) scope.launch { repository.useTrackerAvatar(null, false, avatar) }
            signOut(repository, Tracker.Simkl, auth)
        }
        AvatarToggle(repository, "Simkl", avatar, settings.useSimklAvatar) { v -> set { it.copy(useSimklAvatar = v) } }
        TrackerToggle("Scrobble to Simkl", "Automatically track what you are playing and save watch progress in real-time.", settings.simklScrobble) { v -> set { it.copy(simklScrobble = v) } }
        TrackerToggle("Display Simkl Community Ratings", "Display SIMKL community score badge on details pages.", settings.showSimklBadge) { v -> set { it.copy(showSimklBadge = v) } }
        TrackerToggle("Enable User Ratings", "Allow rating movies, shows, and anime directly using the star picker.", settings.simklEnableUserRatings) { v -> set { it.copy(simklEnableUserRatings = v) } }
    }
    SettingsSection("Home Rail Settings", "Choose which Simkl rails appear on your home screen.") {
        TrackerToggle("Show Simkl rails on Home", "Display your Watching, Plan to Watch, Up Next, and Trending rows on the home screen.", settings.simklHomeRails) { v -> set { it.copy(simklHomeRails = v) } }
        TrackerToggle("Show Up Next on Simkl rail", "Display upcoming episodes from your watching and plan-to-watch lists.", settings.simklUpNextRail) { v -> set { it.copy(simklUpNextRail = v) } }
        TrackerToggle("Show Simkl Trending Today rail", "Display today's trending movies, TV shows, and anime from Simkl.", settings.simklTrendingRail) { v -> set { it.copy(simklTrendingRail = v) } }
        if (!settings.simklHomeRails) Text(
            "Simkl rails are turned off, so none of the rows below appear on Home yet.",
            color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated).padding(16.dp),
        )
        TrackerGroup("Movies") {
            TrackerToggle("Plan to Watch", "Show a row of the movies on your Simkl plan-to-watch list.", settings.simklMoviesPlan) { v -> set { it.copy(simklMoviesPlan = v) } }
        }
        TrackerGroup("TV Shows") {
            TrackerToggle("Watching", "Show a row of the shows you are part way through.", settings.simklShowsWatching) { v -> set { it.copy(simklShowsWatching = v) } }
            TrackerToggle("Plan to Watch", "Show a row of the shows on your Simkl plan-to-watch list.", settings.simklShowsPlan) { v -> set { it.copy(simklShowsPlan = v) } }
        }
        TrackerGroup("Anime") {
            TrackerToggle("Watching", "Show a row of the anime you are part way through.", settings.simklAnimeWatching) { v -> set { it.copy(simklAnimeWatching = v) } }
            TrackerToggle("Plan to Watch", "Show a row of the anime on your Simkl plan-to-watch list.", settings.simklAnimePlan) { v -> set { it.copy(simklAnimePlan = v) } }
        }
    }
    if (app.harbor.android.perf.Perf.isTv) SyncIndicatorSection(settings, set)
}

// ---------------- AniList ----------------

@Composable
private fun AniListPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, auth: TrackerAuth?) {
    if (auth?.accessToken == null) {
        AniListConnect(repository, auth)
    } else {
        val avatar = rememberAvatar(auth) { AniList.avatar(it) }
        SettingsSection("Your AniList account", "Harbor shows your AniList lists on the Anime page and keeps your progress in sync.") {
            TrackerIdentity(Tracker.AniList, auth.user, avatar, auth.user?.let { "https://anilist.co/user/$it" }) {
                set { it.copy(useAnilistAvatar = false) }
                signOut(repository, Tracker.AniList, auth)
            }
            TrackerGroup("Tracking what you watch") {
                TrackerToggle("Sync watch progress with AniList", "Finishing an anime episode updates your AniList progress. Forward only: it never lowers a count you already have.", settings.anilistAutoSync) { v -> set { it.copy(anilistAutoSync = v) } }
                TrackerToggle(
                    "Count AniList rewatches",
                    REWATCHES_BODY,
                    settings.anilistCountRewatches,
                    lockReason = if (settings.anilistAutoSync) null else "Turn on Sync watch progress first.",
                ) { v -> set { it.copy(anilistCountRewatches = v) } }
                AvatarToggle(repository, "AniList", avatar, settings.useAnilistAvatar) { v -> set { it.copy(useAnilistAvatar = v) } }
            }
            TrackerGroup("Comments") {
                TrackerToggle("Show AniList comments", "Show forum threads and comments from AniList on anime detail pages.", settings.showAnilistComments) { v -> set { it.copy(showAnilistComments = v) } }
                TrackerToggle(
                    "Blur comments by default",
                    "Comments on anime pages are blurred until you reveal them, even if they are not tagged as spoilers.",
                    settings.anilistBlurComments,
                    lockReason = if (settings.showAnilistComments) null else "Turn on AniList comments first.",
                ) { v -> set { it.copy(anilistBlurComments = v) } }
            }
        }
    }
    if (auth?.accessToken != null) {
        if (app.harbor.android.perf.Perf.isTv) SyncIndicatorSection(settings, set)
        else SyncIndicatorSetting(Tracker.AniList, settings, set)
    }
}

private const val REWATCHES_BODY = "Watching an anime you already finished marks it as Rewatching and counts the rewatch, instead of resetting your progress."

// ---------------- MyAnimeList ----------------

@Composable
private fun MalPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, auth: TrackerAuth?) {
    val scope = rememberCoroutineScope()
    if (auth?.accessToken == null) {
        MalConnect(repository, auth)
        return
    }
    val avatar = rememberAvatar(auth) { Mal.avatar(it) }
    SettingsSection("Connected", "Harbor keeps your MyAnimeList watch progress in sync.") {
        TrackerIdentity(Tracker.Mal, auth.user, avatar, auth.user?.let { "https://myanimelist.net/profile/${android.net.Uri.encode(it)}" }) {
            if (settings.useMalAvatar) scope.launch { repository.useTrackerAvatar(null, false, avatar) }
            set { it.copy(useMalAvatar = false) }
            signOut(repository, Tracker.Mal, auth)
        }
        TrackerToggle("Sync watch progress with MyAnimeList", "Finishing an anime episode updates your MyAnimeList progress. Forward only: it never lowers a count you already have.", settings.malAutoSync) { v -> set { it.copy(malAutoSync = v) } }
        TrackerToggle(
            "Count MyAnimeList rewatches",
            REWATCHES_BODY,
            settings.malCountRewatches,
            lockReason = if (settings.malAutoSync) null else "Turn on Sync watch progress first.",
        ) { v -> if (settings.malAutoSync) set { it.copy(malCountRewatches = v) } }
        AvatarToggle(repository, "MyAnimeList", avatar, settings.useMalAvatar) { v -> set { it.copy(useMalAvatar = v) } }
    }
    if (app.harbor.android.perf.Perf.isTv) SyncIndicatorSection(settings, set)
    else SyncIndicatorSetting(Tracker.Mal, settings, set)
}

/** mal-connect-modal.tsx: approve Harbor on MyAnimeList, and the code comes back (or is pasted). */
@Composable
private fun MalConnect(repository: Repository, auth: TrackerAuth?) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("mal-sign-in", android.content.Context.MODE_PRIVATE) }
    var clientId by remember { mutableStateOf(auth?.clientId.orEmpty()) }
    var secret by remember { mutableStateOf(auth?.clientSecret.orEmpty()) }
    var open by remember { mutableStateOf(prefs.getString("verifier", null) != null) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf<Job?>(null) }
    var success by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { attempt?.cancel() } }
    val incoming by Mal.incoming.collectAsState()

    fun authorize() {
        // The verifier outlives a trip to the browser, which can end this screen.
        val verifier = Mal.newVerifier()
        val state = Mal.newVerifier()
        prefs.edit().putString("verifier", verifier).putString("state", state).putString("client", clientId).putString("secret", secret).apply()
        uri.openUri(Mal.authorizeUrl(clientId, verifier, state))
    }
    fun finish(pasted: String) {
        if (busy) return
        val verifier = prefs.getString("verifier", null) ?: run { error = "Session expired. Start over and authorize again."; return }
        // A link back from MyAnimeList must belong to this attempt (auth.ts requireState).
        Regex("[?&]state=([^&#]+)").find(pasted)?.groupValues?.get(1)?.let { returned ->
            if (returned != prefs.getString("state", null)) { error = "This authorization belongs to another attempt. Authorize again."; return }
        }
        val id = prefs.getString("client", "").orEmpty()
        val authorizedSecret = prefs.getString("secret", null)?.ifBlank { null }
        busy = true
        error = null
        attempt = scope.launch {
            runCatching { Mal.signIn(id, authorizedSecret, pasted, verifier) }
                .onSuccess { signed ->
                    repository.updateTrackers { it.copy(mal = signed) }
                    prefs.edit().clear().apply()
                    success = true
                    kotlinx.coroutines.delay(1400)
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    error = "Couldn't connect to MyAnimeList: ${it.message?.take(120)}"
                }
            busy = false
        }
    }
    LaunchedEffect(incoming) {
        val link = incoming ?: return@LaunchedEffect
        Mal.incoming.value = null
        open = true
        finish(link)
    }

    var ownApp by remember { mutableStateOf(auth?.clientId?.let { it != Mal.HARBOR_CLIENT } == true) }
    TrackerConnectCard(Tracker.Mal) {
        open = true
        if (!ownApp) clientId = Mal.HARBOR_CLIENT
        if (clientId.isNotBlank()) authorize()
    }
    if (!open) return
    TrackerModal(if (success) "Connected" else "Authorize Harbor on MyAnimeList", { attempt?.cancel(); busy = false; success = false; open = false }) {
        if (success) Text("Connected to MyAnimeList", color = Success, fontSize = 13.sp)
        else if (!ownApp) {
            SettingsSection("Authorize Harbor on MyAnimeList", "Approve Harbor there, then tap Open Harbor. If Harbor doesn't open, copy the code and paste it below.") {
                HGhostButton(onClick = { clientId = Mal.HARBOR_CLIENT; secret = ""; authorize() }) {
                    Text("Open MyAnimeList")
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
                }
                HTextField(code, { code = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Paste the code") }, singleLine = true)
                error?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
                HButton(enabled = !busy && code.isNotBlank(), onClick = { finish(code) }) { Text(if (busy) "Checking with MyAnimeList…" else "Connect") }
                HGhostButton(onClick = { ownApp = true; clientId = "" }) { Text("Use your own MyAnimeList app instead") }
            }
        } else {
            AppSetup(
                Tracker.Mal,
                "https://myanimelist.net/apiconfig/create",
                "Choose App Type \"other\" and set the App Redirect URL to ${Mal.REDIRECT}. Only web apps have a secret; leave it empty otherwise.",
                clientId,
                { clientId = it.trim() },
                secret,
                { secret = it.trim() },
            )
            SettingsSection("Authorize Harbor on MyAnimeList", "Approve Harbor there and you'll come straight back. If you don't, copy the code or the page URL and paste it below.") {
                HGhostButton(onClick = { authorize() }, enabled = clientId.isNotBlank()) {
                    Text("Open MyAnimeList")
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
                }
                HTextField(code, { code = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Paste the code or page URL") }, singleLine = true)
                error?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
                HButton(enabled = !busy && code.isNotBlank(), onClick = { finish(code) }) { Text(if (busy) "Checking with MyAnimeList…" else "Connect") }
            }
        }
    }
}

// ---------------- Letterboxd ----------------

/** letterboxd-panel.tsx: Stremboxd's Public or Full mode, the catalogs, your lists and how they show. */
@Composable
private fun LetterboxdPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val trackers by repository.trackers.collectAsState()
    val session = trackers.letterboxd
    val lb = settings.letterboxd
    fun update(change: (LetterboxdSettings) -> LetterboxdSettings) = set { it.copy(letterboxd = change(it.letterboxd)) }
    var username by remember { mutableStateOf(lb.username) }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    var needs2fa by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf<Result<Int>?>(null) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var listUrl by remember { mutableStateOf("") }
    var listBusy by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    val full = session != null && lb.mode == "full"
    val isPublic = lb.mode == "public"

    SettingsSection("Letterboxd", "Bring your Letterboxd watchlist, diary, liked films and lists into Harbor through the Stremboxd bridge.") {
        TrackerToggle("Enable Letterboxd integration", "Turning this on adds your Letterboxd catalogs to the home page and a Letterboxd panel to every film page.", lb.enabled) { v -> update { it.copy(enabled = v) } }
    }
    if (!lb.enabled) return

    SettingsSection("Connection", null) {
        HarborHeading(
            "Mode",
            if (isPublic) "Public mode reads your account with nothing but your username. You get your watchlist, liked films, popular this week and the Top 250, and no password is needed."
            else "Full mode signs in with your Letterboxd password so your diary, friends activity and personal ratings work too. The password goes only to Stremboxd to fetch a token, and Harbor never stores it.",
        )
        PillChoice(listOf("public" to "Public", "full" to "Full"), lb.mode) { m -> update { it.copy(mode = m) } }
        HarborHeading("Letterboxd username", "The handle in your profile address, letterboxd.com/your-name.")
        HTextField(username, { username = it; verify = null }, Modifier.fillMaxWidth(), label = { Text("your-name") }, singleLine = true)
        if (!isPublic) {
            HarborHeading("Letterboxd password", "Sent once to Stremboxd to obtain a sign-in token. Harbor never keeps it.")
            HTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Your Letterboxd password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            if (needs2fa) {
                HarborHeading("Two-factor authentication code", "Letterboxd asked for a second step. Enter the six digit code, then connect again.")
                HTextField(totp, { totp = it.trim() }, Modifier.fillMaxWidth(), label = { Text("123456") }, singleLine = true)
            }
            loginError?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
        }
        HarborHeading(
            if (isPublic) "Connect / Verify" else "Connect",
            if (isPublic) "Checks the username against Stremboxd and turns on the catalogs it finds." else "Signs in to Letterboxd and unlocks your diary, friends activity and ratings.",
        )
        HButton(
            enabled = !busy && username.isNotBlank() && (isPublic || password.isNotEmpty()),
            onClick = {
                busy = true
                scope.launch {
                    if (isPublic) {
                        val next = lb.copy(username = username.trim())
                        val result = Letterboxd.verify(next)
                        verify = result
                        if (result.isSuccess) update { it.copy(enabled = true, username = username.trim()) }
                    } else {
                        when (val r = Letterboxd.login(username.trim(), password, totp.ifBlank { null })) {
                            is Letterboxd.LoginResult.Success -> {
                                password = ""; totp = ""; needs2fa = false; loginError = null
                                repository.updateTrackers { it.copy(letterboxd = r.session) }
                                update { it.copy(enabled = true, mode = "full", username = r.session.username) }
                            }
                            Letterboxd.LoginResult.TwoFactor -> needs2fa = true
                            is Letterboxd.LoginResult.Failed -> loginError = r.message
                        }
                    }
                    busy = false
                }
            },
        ) { Text(if (busy) "Connecting…" else if (!isPublic && needs2fa) "Verify & connect" else "Connect") }
        verify?.let { result ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(if (result.isSuccess) Icons.Rounded.Check else Icons.Rounded.Close, null, tint = if (result.isSuccess) Success else Color(0xFFE57373), modifier = Modifier.size(18.dp))
                Text(
                    result.fold({ "Connected. $it catalogs are available." }, { it.message ?: "Could not reach Stremboxd. Check your connection." }),
                    color = HarborColors.InkMuted, fontSize = 15.sp,
                )
            }
        }
        if (full && session != null) {
            RowText("Signed in", "${session.displayName?.let { "$it (@${session.username})" } ?: "@${session.username}"}. Full mode is active, so diary, friends activity and your ratings all work.")
            HGhostButton(onClick = {
                repository.updateTrackers { it.copy(letterboxd = null) }
                password = ""; totp = ""; needs2fa = false; loginError = null
            }) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(16.dp))
                Text("Disconnect")
            }
        }
        LinkRow("About Stremboxd", "Opens stremboxd.com, the community bridge that reads Letterboxd on Harbor's behalf.") { uri.openUri("https://stremboxd.com/configure") }
    }

    SettingsSection("Catalogs to show", null) {
        Letterboxd.catalogs.forEach { opt ->
            val locked = opt.fullOnly && !full
            TrackerToggle(
                opt.label,
                opt.sub,
                opt.id in lb.selectedCatalogs,
                lockReason = if (locked) "Sign in with Full mode to use this catalog." else null,
            ) { on -> if (!locked) update { it.copy(selectedCatalogs = if (on) it.selectedCatalogs + opt.id else it.selectedCatalogs - opt.id) } }
        }
    }

    SettingsSection("Custom lists", null) {
        HarborHeading("Add a list", "Paste the address of any public Letterboxd list to add it as its own row.")
        HTextField(listUrl, { listUrl = it }, Modifier.fillMaxWidth(), label = { Text("letterboxd.com/username/list/slug") }, singleLine = true)
        listError?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
        HButton(enabled = !listBusy && listUrl.isNotBlank(), onClick = {
            listBusy = true
            listError = null
            scope.launch {
                runCatching { Letterboxd.resolveList(listUrl) }
                    .onSuccess { ref ->
                        val catalogId = "letterboxd-list-${ref.id}"
                        update { it.copy(listRefs = it.listRefs.filter { r -> r.id != ref.id } + ref, selectedCatalogs = (it.selectedCatalogs + catalogId).distinct()) }
                        listUrl = ""
                    }
                    .onFailure { listError = "Could not resolve that Letterboxd list URL." }
                listBusy = false
            }
        }) { Text(if (listBusy) "Adding…" else "Add") }
        lb.listRefs.forEach { ref ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RowText(
                    ref.name,
                    when {
                        ref.owner != null && ref.filmCount != null -> "A list by ${ref.owner}, ${ref.filmCount} films."
                        ref.owner != null -> "A list by ${ref.owner}."
                        ref.filmCount != null -> "${ref.filmCount} films."
                        else -> "A Letterboxd list you added by address."
                    },
                    Modifier.weight(1f),
                )
                HGhostButton(onClick = {
                    update { it.copy(listRefs = it.listRefs.filter { r -> r.id != ref.id }, selectedCatalogs = it.selectedCatalogs - "letterboxd-list-${ref.id}") }
                }) { Text("Remove") }
            }
        }
    }

    SettingsSection("On screen", null) {
        TrackerToggle("Show Letterboxd reviews on movie pages", "Letterboxd's average and its popular reviews, under the film's details.", settings.showLetterboxdDetail) { v -> set { it.copy(showLetterboxdDetail = v) } }
        TrackerToggle("Show my rating on movie posters", "Puts the score you gave a film in the corner of its poster, wherever Letterboxd has one for you.", lb.showRatingsOnPosters) { v -> update { it.copy(showRatingsOnPosters = v) } }
        TrackerToggle(
            "Blur comments and reviews by default",
            "Comments and reviews on detail pages stay blurred until you reveal them, even when they are not tagged as spoilers. This one switch covers Trakt and Letterboxd.",
            settings.blurComments,
        ) { v -> set { it.copy(blurComments = v) } }
    }

    if (lb.hiddenCatalogs.isNotEmpty()) {
        SettingsSection("Hidden catalogs", "These rows are switched on but hidden from your home page. Choose Show to bring one back.") {
            lb.hiddenCatalogs.forEach { id ->
                val label = Letterboxd.catalogs.firstOrNull { it.id == id }?.label ?: lb.listRefs.firstOrNull { "letterboxd-list-${it.id}" == id }?.name ?: id
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    RowText(label, null, Modifier.weight(1f))
                    HGhostButton(onClick = { update { it.copy(hiddenCatalogs = it.hiddenCatalogs - id) } }) { Text("Show") }
                }
            }
        }
    }
}

/** tracker-connect.tsx: a 72 dp logo tile, the name, what it does, Connect and About. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerConnectCard(tracker: Tracker, onConnect: () -> Unit) {
    val uri = LocalUriHandler.current
    val description = when (tracker) {
        Tracker.Trakt -> "Track what you watch, bring in your watchlist, and see recommendations on Home. Connect with a short code at trakt.tv."
        Tracker.Simkl -> "Keep your movie, show, and anime lists in sync. Connect with a short code to update Simkl as you watch."
        Tracker.AniList -> "Browse your anime lists in Harbor and update your episode progress as you watch. Sign in to AniList to connect."
        Tracker.Mal -> "Bring your anime list into Harbor and update your episode count as you watch. Your existing progress is kept."
        else -> tracker.blurb
    }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 420
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp)) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Image(painterResource(tracker.logo), null, Modifier.size(40.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tracker.label, color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
            Text(description, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 23.sp)
            FlowRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HButton(onClick = onConnect) { Text("Connect ${tracker.label}") }
                HLinkButton(onClick = { uri.openUri(tracker.site) }) {
                    Text("About ${tracker.label}")
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
                }
            }
        }
    }
}

/** tracker-identity.tsx: the logo in a circle, @handle, "Service · Connected", Open profile, Disconnect. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerIdentity(tracker: Tracker, handle: String?, avatar: String?, profileUrl: String?, onDisconnect: () -> Unit) {
    val uri = LocalUriHandler.current
    var confirm by remember(tracker, handle) { mutableStateOf(false) }
    var broken by remember(avatar) { mutableStateOf(false) }
    var ready by remember(avatar) { mutableStateOf(false) }
    val opacity by animateFloatAsState(if (ready) 1f else 0f, tween(300), label = "tracker avatar")
    val showAvatar = avatar != null && !broken
    Column {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.widthIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 48).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.size(56.dp)) {
                    Box(Modifier.matchParentSize().clip(CircleShape).background(HarborColors.Canvas), contentAlignment = Alignment.Center) {
                        Image(painterResource(tracker.logo), null, Modifier.size(28.dp))
                        if (showAvatar) AsyncImage(avatar, null, Modifier.matchParentSize().alpha(opacity), contentScale = ContentScale.Crop, onSuccess = { ready = true }, onError = { broken = true })
                    }
                    if (showAvatar) Box(Modifier.align(Alignment.BottomEnd).offset(2.dp, 2.dp).size(24.dp).clip(CircleShape).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                        Image(painterResource(tracker.logo), null, Modifier.size(16.dp))
                    }
                }
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        handle?.let { "@$it" } ?: "Connected",
                        color = HarborColors.Ink,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Success))
                        Text(tracker.label, color = HarborColors.InkSubtle, fontSize = 15.5.sp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                profileUrl?.let { url ->
                    HGhostButton(onClick = { uri.openUri(url) }) {
                        Text("Open profile")
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                    }
                }
                HGhostButton(onClick = { confirm = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(16.dp))
                    Text("Disconnect")
                }
            }
        }
        RowRule()
    }
    if (confirm) TrackerModal("Disconnect from ${tracker.label}", { confirm = false }) {
        Text(when (tracker) {
            Tracker.Trakt -> "Disconnect Trakt? Scrobbles and syncs will stop until you reconnect."
            Tracker.Simkl -> "Disconnect Simkl? Syncing will stop until you reconnect."
            Tracker.AniList -> "Disconnect AniList? Your lists will stop showing on the Anime page until you reconnect."
            Tracker.Mal -> "Disconnect MyAnimeList? Your progress will stop syncing until you reconnect."
            else -> "Disconnect ${tracker.label}?"
        }, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HGhostButton(onClick = { confirm = false }) { Text("Cancel") }
            HGhostButton(onClick = { confirm = false; onDisconnect() }) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp), tint = Color(0xFFEF4444))
                Text("Disconnect", color = Color(0xFFEF4444))
            }
        }
    }
}

/** Where to register the app, and the fields for its id (and secret). */
@Composable
private fun AppSetup(
    tracker: Tracker,
    registerUrl: String,
    hint: String,
    clientId: String,
    onClientId: (String) -> Unit,
    secret: String?,
    onSecret: ((String) -> Unit)?,
) {
    val uri = LocalUriHandler.current
    SettingsSection(
        "Your own ${tracker.label} app",
        "Harbor signs in through an app you register with ${tracker.label} (free, about a minute). Paste its details once; they're kept for this profile.",
    ) {
        HTextField(clientId, onClientId, Modifier.fillMaxWidth(), label = { Text("${tracker.label} client ID") }, singleLine = true)
        if (onSecret != null) {
            HTextField(
                secret.orEmpty(),
                onSecret,
                Modifier.fillMaxWidth(),
                label = { Text("${tracker.label} client secret") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
        }
        HLinkButton(onClick = { uri.openUri(registerUrl) }) {
            Text("Register an app")
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
        }
        Text(hint, color = HarborColors.InkSubtle, fontSize = 13.5.sp)
    }
}

@Composable
private fun DeviceConnect(
    tracker: Tracker,
    auth: TrackerAuth?,
    needsSecret: Boolean,
    registerUrl: String,
    /** Harbor's own app (as PC): Connect needs no setup. Your own app stays available. */
    builtInClientId: String? = null,
    start: suspend (clientId: String, secret: String?) -> DeviceCode,
    await: suspend (clientId: String, secret: String?, code: DeviceCode) -> TrackerAuth,
    onSave: (TrackerAuth?) -> Unit,
    after: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var clientId by remember(tracker) { mutableStateOf(auth?.clientId.orEmpty()) }
    var secret by remember(tracker) { mutableStateOf(auth?.clientSecret.orEmpty()) }
    var setup by remember(tracker) { mutableStateOf(false) }
    var code by remember(tracker) { mutableStateOf<DeviceCode?>(null) }
    var error by remember(tracker) { mutableStateOf<String?>(null) }
    var job by remember(tracker) { mutableStateOf<Job?>(null) }
    var open by remember(tracker) { mutableStateOf(false) }
    var success by remember(tracker) { mutableStateOf<String?>(null) }
    var copied by remember(tracker) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1400); copied = false } }
    androidx.compose.runtime.DisposableEffect(tracker) { onDispose { job?.cancel() } }
    val ready = clientId.isNotBlank() && (!needsSecret || secret.isNotBlank())

    fun connect(own: Boolean = true) {
        if (job?.isCompleted == false) return
        error = null
        open = true
        success = null
        val id = if (own) clientId else builtInClientId.orEmpty()
        val key = if (own) secret.ifBlank { null } else null
        job = scope.launch {
            runCatching {
                val device = start(id, key)
                code = device
                val signedIn = await(id, key, device)
                onSave(signedIn)
                success = signedIn.user?.let { "Connected as @$it" } ?: "Connected to ${tracker.label}"
                kotlinx.coroutines.delay(1400)
                open = false
                after()
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                error = it.message ?: "Sign-in failed"
            }
            code = null
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        code = null
        open = false
        success = null
    }
    val pending = code
    if (open) {
        TrackerModal(if (success != null) "Connected" else "Authorize Harbor on ${tracker.label}", ::cancel) {
            when {
                success != null -> Text(success.orEmpty(), color = Success, fontSize = 13.sp)
                error != null -> {
                    Text(error.orEmpty(), color = Color(0xFFEF4444), fontSize = 13.5.sp)
                    HButton(onClick = { connect(own = setup || builtInClientId == null) }) { Text("Try again") }
                }
                pending == null -> {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                    Text("Requesting code from ${tracker.label}…", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
                else -> {
                    HarborHeading("Step 1 · Open ${tracker.label}")
                    HGhostButton(onClick = { uri.openUri(pending.url) }, modifier = Modifier.fillMaxWidth()) {
                        Text(pending.url, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(14.dp))
                    }
                    HarborHeading("Step 2 · Enter this code")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas).clickable {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("${tracker.label} code", pending.userCode))
                        copied = true
                    }.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(pending.userCode, color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 4.68.sp, modifier = Modifier.weight(1f))
                        Text(if (copied) "Copied" else "Copy", color = HarborColors.InkSubtle, fontSize = 11.sp)
                    }
                    Text("Waiting for you to authorize on ${if (tracker == Tracker.Trakt) "trakt.tv" else "simkl.com"}…", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                }
            }
        }
    }

    TrackerConnectCard(tracker) {
        when {
            builtInClientId != null -> connect(own = false)
            ready -> connect()
            else -> setup = true
        }
    }
    if (builtInClientId != null && !setup) HGhostButton(onClick = { setup = true }) { Text("Use your own ${tracker.label} app instead") }
    if (setup) {
        AppSetup(
            tracker,
            registerUrl,
            "Use urn:ietf:wg:oauth:2.0:oob as the redirect URI.",
            clientId,
            { clientId = it.trim() },
            secret,
            if (needsSecret) ({ value: String -> secret = value.trim() }) else null,
        )
        HButton(onClick = { setup = false; connect() }, enabled = ready) { Text("Continue") }
    }
}

@Composable
private fun AniListConnect(repository: Repository, auth: TrackerAuth?) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var clientId by remember { mutableStateOf(auth?.clientId.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf<Job?>(null) }
    var success by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { attempt?.cancel() } }

    TrackerConnectCard(Tracker.AniList) {
        open = true
        if (clientId.isNotBlank()) uri.openUri(AniList.authorizeUrl(clientId))
    }
    if (!open) return
    TrackerModal(if (success) "Connected" else "Authorize Harbor on AniList", { attempt?.cancel(); busy = false; success = false; open = false }) {
        if (success) Text("Connected to AniList", color = Success, fontSize = 13.sp)
        else {
            AppSetup(
                Tracker.AniList,
                "https://anilist.co/settings/developer",
                "Set the app's redirect URL to https://anilist.co/api/v2/oauth/pin.",
                clientId,
                { clientId = it.trim() },
                null,
                null,
            )
            SettingsSection("Paste the token", "After you approve Harbor, AniList shows a token. Paste it here.") {
                HGhostButton(onClick = { uri.openUri(AniList.authorizeUrl(clientId)) }, enabled = clientId.isNotBlank()) {
                    Text("Get a token")
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
                }
                HTextField(
                    token,
                    { token = it.trim() },
                    Modifier.fillMaxWidth(),
                    label = { Text("Token") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                error?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
                HButton(
                    enabled = !busy && clientId.isNotBlank() && token.isNotBlank(),
                    onClick = {
                        attempt = scope.launch {
                            busy = true
                            error = null
                            runCatching { AniList.signIn(clientId, token) }
                                .onSuccess { signed ->
                                    repository.updateTrackers { it.copy(anilist = signed) }
                                    success = true
                                    kotlinx.coroutines.delay(1400)
                                }
                                .onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    error = "That token didn't work: ${it.message?.take(100)}"
                                }
                            busy = false
                        }
                    },
                ) { Text(if (busy) "Checking…" else "Connect") }
            }
        }
    }
}

// ---------------- Refract ----------------

/** Refract sync, as Harbor PC 1.0.4's refract-panel.tsx: a personal API key, outbound only. */
@Composable
private fun RefractPage(repository: Repository) {
    val trackers by repository.trackers.collectAsState()
    val auth = trackers.refract
    val status by repository.refract.status.collectAsState()
    val watchlist by repository.refract.watchlistMessage.collectAsState()
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // A late verification never saves a key after leaving the page or starting again.
    var attempt by remember { mutableStateOf<Job?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { attempt?.cancel() } }

    SettingsSection("Refract sync", "Sync watched history and Harbor watchlist changes with Refract.") {
        if (auth == null) {
            Text(
                "Create a personal API key in Refract with profile:read, library:read, library:write and history:write. Never share or commit the key.",
                color = HarborColors.InkMuted, fontSize = 14.sp,
            )
            HarborHeading("Refract personal API key")
            HTextField(
                input, { input = it }, Modifier.fillMaxWidth(), label = { Text("rfk_...") }, singleLine = true,
                visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HGhostButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") }
                HButton(
                    enabled = !busy && input.isNotBlank(),
                    onClick = {
                        val key = input.trim()
                        busy = true
                        message = null
                        attempt?.cancel()
                        attempt = scope.launch {
                            try {
                                val identity = app.harbor.android.data.Refract.verify(key)
                                repository.updateTrackers { it.copy(refract = app.harbor.android.data.RefractAuth(key = key, user = identity)) }
                                input = ""
                                message = "Connected to Refract ($identity). Watched history sync is enabled."
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                message = "Could not verify the key via Refract /v1/me. Check permissions and connectivity."
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Verifying..." else "Connect Refract") }
            }
        } else {
            RowText("Your Refract account", auth.user?.let { "Connected as $it." } ?: "Connected.")
            TrackerToggle(
                "Sync watched history and watchlist",
                "Send watched history and watchlist changes from Harbor to Refract. Only this profile is synced.",
                auth.enabled,
            ) { on ->
                repository.updateTrackers { t -> t.copy(refract = t.refract?.copy(enabled = on)) }
                if (on) repository.refract.retry()
            }
            if (auth.enabled) {
                HarborHeading(
                    "Automatic watch threshold",
                    "Log a movie or episode in Refract when playback reaches the selected time or percentage. Seeking past it also qualifies. Early logging counts as watched in Refract, not partially watched. Harbor's own completion threshold is unchanged.",
                )
                HarborSelect(app.harbor.android.data.Refract.THRESHOLDS.map { it to app.harbor.android.data.Refract.thresholdLabel(it) }, auth.threshold) { v ->
                    repository.updateTrackers { t -> t.copy(refract = t.refract?.copy(threshold = v)) }
                }
            }
            RowText(
                "Harbor → Refract Plan to Watch",
                "New watchlist additions and removals are sent automatically while sync is enabled. Requires library:write; reconnect with an updated key if needed. Existing Refract history and other library statuses are preserved.",
            )
            if (watchlist.isNotEmpty()) Text(watchlist, color = HarborColors.InkMuted, fontSize = 14.sp)
            Text(
                "${status.synced} sent · ${status.pending} pending · ${status.failed} unmatched" + (if (status.message.isNotEmpty()) " · ${app.harbor.android.i18n.I18n.tr(status.message)}" else ""),
                color = HarborColors.InkMuted, fontSize = 14.sp,
            )
            if (status.failures.isNotEmpty()) {
                HarborHeading("Unmatched items")
                status.failures.forEach { f ->
                    val episode = if (f.season != null) " S${f.season}E${f.episode}" else ""
                    Text("${f.sourceId}$episode: ${app.harbor.android.i18n.I18n.tr(f.reason)}", color = HarborColors.InkSubtle, fontSize = 13.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HGhostButton(onClick = { repository.refract.retry() }) { Text("Retry pending watches") }
                HGhostButton(onClick = {
                    attempt?.cancel()
                    repository.updateTrackers { it.copy(refract = null) }
                    message = "Disconnected from Refract."
                }) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(16.dp))
                    Text("Disconnect Refract")
                }
            }
        }
        message?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp) }
    }
}
