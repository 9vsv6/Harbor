package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.layout.displayCutoutPadding

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Refresh
import app.harbor.android.i18n.Icon
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.RatingsImportDialog
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.util.Locale

/** A separate window keeps account settings' scrolling and navigation beneath the profile. */
@Composable
fun ProfileOverlay(repository: Repository, handle: String, onChat: ((String, String) -> Unit)? = null,
    onOpenMeta: ((Meta) -> Unit)? = null, onOpenGroup: ((String) -> Unit)? = null,
    onOpenSharedList: ((String, String) -> Unit)? = null, onClose: () -> Unit) {
    val session by repository.accounts.harbor.collectAsState()
    val active by repository.activeProfile.collectAsState()
    var handles by rememberSaveable(handle, session?.user?.id, active?.id) { mutableStateOf(listOf(handle)) }
    val dismiss = remember { arrayOfNulls<() -> Unit>(1) }
    fun back() { if (handles.size > 1) handles = handles.dropLast(1) else onClose() }
    Dialog(onDismissRequest = { dismiss[0]?.invoke() ?: back() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        app.harbor.android.ui.FillDialogWindow(underSystemBars = true)
        key(session?.user?.id, active?.id, handles) {
            ProfileScreen(repository, handles.last(), onBack = { back() }, onBackRequest = { dismiss[0] = it }, onChat = onChat, onOpenMeta = onOpenMeta, onOpenGroup = onOpenGroup, onOpenSharedList = onOpenSharedList, onOpenProfile = { next ->
                if (!next.equals(handles.last(), ignoreCase = true)) handles = handles + next
            })
        }
    }
}

@Composable
fun ProfileScreen(repository: Repository, handle: String, onBack: () -> Unit, onOpenProfile: (String) -> Unit,
    onBackRequest: ((() -> Unit) -> Unit)? = null, onChat: ((String, String) -> Unit)? = null, onOpenMeta: ((Meta) -> Unit)? = null, onOpenGroup: ((String) -> Unit)? = null,
    onOpenSharedList: ((String, String) -> Unit)? = null) {
    val session by repository.accounts.harbor.collectAsState()
    val actor = remember(repository, session?.user?.id, repository.loadedProfileId) { ProfileAccount(repository) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    var summary by remember(handle) { mutableStateOf<HarborProfile.Summary?>(null) }
    var rawProfile by remember(handle) { mutableStateOf<JsonObject?>(null) }
    var loading by remember(handle) { mutableStateOf(true) }
    var failure by remember(handle) { mutableStateOf<String?>(null) }
    var notFound by remember(handle) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var arranging by rememberSaveable(handle) { mutableStateOf(false) }
    var layoutBusy by remember { mutableStateOf(false) }
    var editor by rememberSaveable(handle) { mutableStateOf<String?>(null) }
    var allRatings by rememberSaveable(handle) { mutableStateOf(false) }
    var quoteSeed by remember(handle) { mutableStateOf<Pair<ProfileQuote, Int>?>(null) }
    var activityOpen by rememberSaveable(handle) { mutableStateOf(false) }
    var discoverOpen by rememberSaveable(handle) { mutableStateOf(false) }
    var importing by rememberSaveable(handle) { mutableStateOf(false) }
    var statusEditing by remember { mutableStateOf(false) }
    var friendBusy by remember { mutableStateOf(false) }
    var removeFriend by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var liveVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(handle, actor, reload) {
        loading = true; failure = null; notFound = false
        profileResult { readProfileSnapshot(actor, handle) }
            .onSuccess { summary = it.first; rawProfile = it.second }
            .onFailure { notFound = (it as? HarborSocial.ApiError)?.status == 404; failure = it.message ?: "Could not load this profile" }
        loading = false
    }
    LaunchedEffect(handle, actor, arranging) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(25_000)
                if (!arranging) profileResult { readProfileSnapshot(actor, handle) }.onSuccess { summary = it.first; rawProfile = it.second; liveVersion++ }
            }
        }
    }
    BackHandler { if (arranging) arranging = false else onBack() }
    val p = summary
    if (editor != null && p != null && p.isOwner) {
        EditProfileScreen(repository, p, initialSection = editor!!, onBack = { editor = null; reload++ }, onSaved = { editor = null; reload++ }, onArrange = if (app.harbor.android.perf.Perf.isTv) null else ({ editor = null; arranging = true; reload++ }), onBackRequest = onBackRequest)
        return
    }
    if (allRatings) {
        SideEffect { onBackRequest?.invoke { allRatings = false } }
        ProfileRatingsScreen(actor, handle, onBack = { allRatings = false }, onOpenMeta = onOpenMeta, onQuote = if (session != null && p != null && "comments" !in p.cardLayout.hidden) ({ rating ->
            quoteSeed = ProfileQuote(p.handle, rating.itemKey, rating.mediaType, rating.score) to ((quoteSeed?.second ?: 0) + 1)
            allRatings = false
        }) else null)
        return
    }
    if (activityOpen) {
        SideEffect { onBackRequest?.invoke { activityOpen = false } }
        ProfileActivityScreen(actor, handle, onBack = { activityOpen = false }, onOpenMeta = onOpenMeta)
        return
    }
    SideEffect { onBackRequest?.invoke { if (arranging) arranging = false else onBack() } }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().harborPage().systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("Profile", onBack = { if (arranging) arranging = false else onBack() })
        when {
            loading -> ProfileSkeleton()
            failure != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ProfileState(if (notFound) Icons.Rounded.PersonOff else Icons.Rounded.Refresh,
                    if (notFound) "No such captain" else "Could not load this profile",
                    if (notFound) "We could not find anyone at @$handle. The handle may have changed or the profile was removed." else "Something went wrong reaching Harbor. Check your connection and try again.") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAction("Back", onClick = onBack)
                        if (!notFound) ProfileAction("Retry") { reload++ }
                    }
                }
            }
            p != null -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val tablet = maxWidth >= 840.dp
                val density = LocalDensity.current
                // Choose the breakpoint in device dp before scaling the PC's dimensions.
                CompositionLocalProvider(LocalDensity provides Density(density.density * if (tablet) 1f else 0.9f, density.fontScale)) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 104.dp)) {
                    ProfileHero(p, tablet, actor = actor, onEdit = { editor = "General" }, onBackground = { editor = "Look" }, onActivity = {
                        activityOpen = true
                    }, onPatch = { summary = it }, onMessage = if (onChat != null && session != null && !p.isOwner) ({ conversation ->
                        onChat(conversation, p.alias)
                    }) else null, friendBusy = friendBusy, error = actionError, onFriend = {
                        if (p.friendStatus == "friends") removeFriend = true else {
                            friendBusy = true; actionError = null
                            scope.launch {
                                profileResult { actor.write { token -> when (p.friendStatus) {
                                    "incoming" -> HarborPeople.accept(p.friendEdgeId ?: error("Could not find this friend request."), token)
                                    "outgoing" -> HarborPeople.removeFriend(p.handle, token)
                                    else -> HarborPeople.requestFriend(p.handle, token)
                                } } }.onSuccess { reload++ }.onFailure { actionError = it.message }
                                friendBusy = false
                            }
                        }
                    })
                    if (p.isPrivate && !p.isOwner) {
                        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1152.dp).fillMaxWidth().padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            ProfileState(Icons.Rounded.Lock, "${p.alias} keeps this private",
                                "This member has hidden their showcase, activity and friends from public view.")
                            // PC profile.tsx keeps comments available on private profiles.
                            ProfileComments(actor, p.handle, session?.user?.handle, p.isOwner, onOpenProfile, seed = quoteSeed, onOpenMeta = onOpenMeta)
                        }
                    } else {
                        val main: @Composable ColumnScope.() -> Unit = {
                            ProfileMainCards(p, actor, liveVersion, repository, rawProfile, onEdit = { editor = it }, onRatings = { allRatings = true },
                                onImport = { importing = true }, onPatch = { summary = it },
                                onActivity = { activityOpen = true }, arranging = arranging && p.isOwner, onLayoutBusy = { layoutBusy = it }, arrangeScroll = scroll, myHandle = session?.user?.handle, onOpenProfile = onOpenProfile, quoteSeed = quoteSeed, onOpenMeta = onOpenMeta)
                        }
                        val aside: @Composable ColumnScope.() -> Unit = {
                            ProfileAside(p, actor, liveVersion, onOpenProfile, onSocials = { editor = "Socials" }, onOpenMeta = onOpenMeta, myHandle = session?.user?.handle, snapshot = rawProfile, onOpenGroup = onOpenGroup, repository = repository, onDiscoverPeople = { discoverOpen = true })
                        }
                        // PC profile/profile.tsx: max-w-6xl, 24px gutters (40px on desktop), 340px aside.
                        if (tablet) Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1152.dp).fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp), content = main)
                            Column(Modifier.width(340.dp), verticalArrangement = Arrangement.spacedBy(24.dp), content = aside)
                        } else Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) { main(); aside() }
                    }
                }
                }
                if (arranging && p.isOwner) Row(Modifier.align(Alignment.BottomCenter).padding(24.dp)
                    .glass(RoundedCornerShape(50), HarborColors.Elevated).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Move or hide your cards", color = HarborColors.InkMuted, fontSize = 13.sp)
                    ProfileAction(if (layoutBusy) "Saving" else "Save", !layoutBusy) { arranging = false; editor = "Look" }
                }
                // Mirrors scroll-to-top.tsx: 640px threshold and 200ms visibility transition.
                val threshold = with(density) { 640.dp.roundToPx() }
                val showTop by remember(threshold, arranging) { derivedStateOf { !arranging && scroll.value > threshold } }
                androidx.compose.animation.AnimatedVisibility(showTop, modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
                    enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 4 },
                    exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 4 }) {
                    OutlinedIconButton(onClick = { scope.launch { scroll.animateScrollTo(0) } }, modifier = Modifier.size(44.dp), shape = CircleShape,
                        border = BorderStroke(1.dp, HarborColors.EdgeSoft), colors = IconButtonDefaults.outlinedIconButtonColors(containerColor = HarborColors.Elevated)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Scroll to top", tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    if (importing && p?.isOwner == true) RatingsImportDialog(repository, session?.user?.id) { importing = false; reload++ }
    if (discoverOpen) app.harbor.android.ui.discovery.UserDiscoveryOverlay(
        repository = repository,
        onOpenProfile = { next -> discoverOpen = false; onOpenProfile(next) },
        onClose = { discoverOpen = false },
    )
    if (statusEditing && p?.isOwner == true) ProfileStatusEditor(p.slogan, actor, onClose = { statusEditing = false }, onSaved = {
        summary = it; statusEditing = false
    })
    if (removeFriend && p != null) app.harbor.android.ui.theme.AlertDialog(onDismissRequest = { removeFriend = false },
        title = { Text("Remove friend?") }, text = { Text("Remove ${p.alias} from your friends?") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = {
            removeFriend = false; friendBusy = true
            scope.launch {
                profileResult { actor.write { HarborPeople.removeFriend(p.handle, it) } }.onSuccess { reload++ }.onFailure { actionError = it.message }
                friendBusy = false
            }
        }) { Text("Remove") } }, dismissButton = { androidx.compose.material3.TextButton(onClick = { removeFriend = false }) { Text("Cancel") } })
}

/** Retain the PC's optional card fields without changing the shared/TV profile data contract. */
private suspend fun readProfileSnapshot(actor: ProfileAccount, handle: String): Pair<HarborProfile.Summary, JsonObject> = actor.read { token ->
    val raw = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject ?: error("Could not load this profile")
    Net.json.decodeFromJsonElement(HarborProfile.Summary.serializer(), raw) to raw
}

@Composable
private fun ProfileSkeleton() {
    val transition = rememberInfiniteTransition(label = "Profile skeleton")
    val sweep by transition.animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing)), label = "Loading")
    // PC profile-skeleton.tsx: 1.4s sweeping highlight and the final page's columns.
    @Composable fun placeholder(modifier: Modifier, circular: Boolean = false) {
        Box(modifier.clip(if (circular) CircleShape else RoundedCornerShape(16.dp)).drawWithCache {
            val brush = Brush.linearGradient(listOf(HarborColors.Elevated, HarborColors.Raised, HarborColors.Elevated),
                start = Offset(size.width * (sweep - 1), 0f), end = Offset(size.width * (sweep + 1), 0f))
            onDrawBehind { drawRect(brush) }
        })
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tablet = maxWidth >= 840.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            placeholder(Modifier.fillMaxWidth().height(if (tablet) 240.dp else 192.dp))
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1152.dp).fillMaxWidth().padding(horizontal = if (tablet) 40.dp else 24.dp)
                .offset(y = (-80).dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    placeholder(Modifier.size(124.dp), circular = true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        placeholder(Modifier.fillMaxWidth().height(32.dp))
                        placeholder(Modifier.fillMaxWidth(0.7f).height(16.dp))
                        placeholder(Modifier.fillMaxWidth().height(16.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { repeat(if (tablet) 4 else 2) { placeholder(Modifier.weight(1f).height(68.dp)) } }
                if (tablet) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        listOf(240, 176, 112, 192).forEach { placeholder(Modifier.fillMaxWidth().height(it.dp)) }
                    }
                    Column(Modifier.width(340.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        placeholder(Modifier.fillMaxWidth().height(288.dp)); placeholder(Modifier.fillMaxWidth().height(224.dp))
                    }
                } else listOf(240, 176, 112, 192).forEach { placeholder(Modifier.fillMaxWidth().height(it.dp)) }
            }
        }
    }
}
