package app.harbor.android.ui.profile

import androidx.compose.foundation.layout.displayCutoutPadding

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import java.util.Locale

/** A separate window keeps account settings' scrolling and navigation beneath the profile. */
@Composable
fun ProfileOverlay(repository: Repository, handle: String, onChat: ((String, String) -> Unit)? = null, onClose: () -> Unit) {
    val session by repository.accounts.harbor.collectAsState()
    val active by repository.activeProfile.collectAsState()
    var handles by rememberSaveable(handle, session?.user?.id, active?.id) { mutableStateOf(listOf(handle)) }
    val dismiss = remember { arrayOfNulls<() -> Unit>(1) }
    fun back() { if (handles.size > 1) handles = handles.dropLast(1) else onClose() }
    Dialog(onDismissRequest = { dismiss[0]?.invoke() ?: back() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        app.harbor.android.ui.FillDialogWindow(underSystemBars = true)
        key(session?.user?.id, active?.id, handles) {
            ProfileScreen(repository, handles.last(), onBack = { back() }, onBackRequest = { dismiss[0] = it }, onChat = onChat, onOpenProfile = { next ->
                if (!next.equals(handles.last(), ignoreCase = true)) handles = handles + next
            })
        }
    }
}

@Composable
fun ProfileScreen(repository: Repository, handle: String, onBack: () -> Unit, onOpenProfile: (String) -> Unit,
    onBackRequest: ((() -> Unit) -> Unit)? = null, onChat: ((String, String) -> Unit)? = null) {
    val session by repository.accounts.harbor.collectAsState()
    val actor = remember(repository, session?.user?.id, repository.loadedProfileId) { ProfileAccount(repository) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    var summary by remember(handle) { mutableStateOf<HarborProfile.Summary?>(null) }
    var loading by remember(handle) { mutableStateOf(true) }
    var failure by remember(handle) { mutableStateOf<String?>(null) }
    var notFound by remember(handle) { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var editor by rememberSaveable(handle) { mutableStateOf<String?>(null) }
    var allRatings by rememberSaveable(handle) { mutableStateOf(false) }
    var activityOpen by rememberSaveable(handle) { mutableStateOf(false) }
    var importing by rememberSaveable(handle) { mutableStateOf(false) }
    var statusEditing by remember { mutableStateOf(false) }
    var friendBusy by remember { mutableStateOf(false) }
    var removeFriend by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var liveVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(handle, actor, reload) {
        loading = true; failure = null; notFound = false
        profileResult { actor.read { HarborProfile.summary(handle, it) } }
            .onSuccess { summary = it }
            .onFailure { notFound = (it as? HarborSocial.ApiError)?.status == 404; failure = it.message ?: "Could not load this profile" }
        loading = false
    }
    LaunchedEffect(handle, actor) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(25_000)
                profileResult { actor.read { HarborProfile.summary(handle, it) } }.onSuccess { summary = it; liveVersion++ }
            }
        }
    }
    BackHandler { onBack() }
    val p = summary
    if (editor != null && p != null && p.isOwner) {
        EditProfileScreen(repository, p, initialSection = editor!!, onBack = { editor = null; reload++ }, onSaved = { editor = null; reload++ }, onBackRequest = onBackRequest)
        return
    }
    if (allRatings) {
        SideEffect { onBackRequest?.invoke { allRatings = false } }
        ProfileRatingsScreen(actor, handle, onBack = { allRatings = false })
        return
    }
    if (activityOpen) {
        SideEffect { onBackRequest?.invoke { activityOpen = false } }
        ProfileActivityScreen(actor, handle, onBack = { activityOpen = false })
        return
    }
    SideEffect { onBackRequest?.invoke(onBack) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("Profile", onBack)
        when {
            loading -> ProfileSkeleton()
            failure != null -> Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (notFound) "No such captain" else "Could not load this profile", color = HarborColors.Ink, fontSize = 22.sp)
                Text(if (notFound) "We could not find anyone at @$handle. The handle may have changed or the profile was removed."
                    else failure!!, color = HarborColors.InkMuted, modifier = Modifier.padding(vertical = 16.dp))
                if (!notFound) ProfileAction("Retry") { reload++ }
            }
            p != null -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val tablet = maxWidth >= 840.dp
                val density = LocalDensity.current
                // Choose the breakpoint in device dp before scaling the PC's dimensions.
                CompositionLocalProvider(LocalDensity provides Density(density.density * if (tablet) 1f else 0.9f, density.fontScale)) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 32.dp)) {
                    ProfileHero(p, tablet, onEdit = { editor = "General" }, onBackground = { editor = "Look" }, onActivity = {
                        activityOpen = true
                    }, onStatus = { statusEditing = true }, onMessage = if (onChat != null && session != null && !p.isOwner) ({
                        friendBusy = true; actionError = null
                        scope.launch {
                            profileResult { actor.write { token ->
                                val id = p.id ?: HarborPeople.profile(p.handle, token)?.id?.takeIf { it.isNotBlank() }
                                    ?: error("Couldn't open the conversation.")
                                HarborPeople.openConversation(id, token)
                            } }.onSuccess { onChat(it, p.alias) }.onFailure { actionError = it.message }
                            friendBusy = false
                        }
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
                        Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${p.alias} keeps this private", color = HarborColors.Ink, fontSize = 22.sp)
                            Text("This member has hidden their showcase, activity and friends from public view.", color = HarborColors.InkMuted)
                        }
                    } else {
                        val main: @Composable ColumnScope.() -> Unit = {
                            ProfileMainCards(p, actor, liveVersion, onEdit = { editor = it }, onRatings = { allRatings = true },
                                onImport = { importing = true }, onPatch = { summary = it })
                        }
                        val aside: @Composable ColumnScope.() -> Unit = {
                            ProfileAside(p, actor, liveVersion, onOpenProfile, onSocials = { editor = "Socials" })
                        }
                        if (tablet) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(24.dp), content = main)
                            Column(Modifier.width(340.dp), verticalArrangement = Arrangement.spacedBy(24.dp), content = aside)
                        } else Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) { main(); aside() }
                        // Hidden from the profile's layout (PC: Customize → Comments), as the other cards.
                        if ("comments" !in p.cardLayout.hidden) Column(Modifier.padding(24.dp)) { ProfileComments(actor, p.handle, session?.user?.handle, p.isOwner, onOpenProfile) }
                    }
                }
                }
            }
        }
    }
    if (importing && p?.isOwner == true) RatingsImportDialog(repository, session?.user?.id) { importing = false; reload++ }
    if (statusEditing && p?.isOwner == true) ProfileStatusEditor(p.slogan, actor, onClose = { statusEditing = false }, onSaved = {
        summary = it; statusEditing = false
    })
    if (removeFriend && p != null) androidx.compose.material3.AlertDialog(onDismissRequest = { removeFriend = false },
        title = { Text("Remove friend?") }, text = { Text("Remove ${p.alias} from your friends?") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = {
            removeFriend = false; friendBusy = true
            scope.launch {
                profileResult { actor.write { HarborPeople.removeFriend(p.handle, it) } }.onSuccess { reload++ }.onFailure { actionError = it.message }
                friendBusy = false
            }
        }) { Text("Remove") } }, dismissButton = { androidx.compose.material3.TextButton(onClick = { removeFriend = false }) { Text("Cancel") } })
}

@Composable
private fun ProfileSkeleton() {
    val transition = rememberInfiniteTransition(label = "Profile skeleton")
    val alpha by transition.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "Loading")
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated.copy(alpha = alpha)))
        repeat(3) { Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated.copy(alpha = alpha))) }
    }
}
