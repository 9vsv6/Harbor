package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shuffle
import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.i18n.Icon
import androidx.compose.material3.OutlinedTextField
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.PROFILE_COLORS
import app.harbor.android.data.Profile
import app.harbor.android.data.Repository
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

@Composable
fun ProfileAvatar(profile: Profile?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color((if (app.harbor.android.perf.Perf.isTv) profile?.color else profile?.avatarBackground ?: profile?.color) ?: PROFILE_COLORS.first())),
        contentAlignment = Alignment.Center,
    ) {
        // The profile's picture: one of Harbor's, a URL or an uploaded one; without one (or if it won't
        // load), Stremio's default avatar, as PC's CatAvatar.
        // The TV, as Big Picture (bp-who-is-watching-tile.tsx): the initials on the profile's colour instead.
        if (app.harbor.android.perf.Perf.isTv) {
            var broken by androidx.compose.runtime.remember(profile?.avatar) { androidx.compose.runtime.mutableStateOf(false) }
            val url = profile?.avatar?.takeIf { it.isNotBlank() }
            if (url != null && !broken) {
                coil.compose.AsyncImage(url, profile?.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize(), onError = { broken = true })
            } else {
                val initials = profile?.name.orEmpty().split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
                androidx.compose.material3.Text(initials, color = HarborColors.Canvas, fontSize = (size.value * 0.38f).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            return@Box
        }
        if (app.harbor.android.perf.Perf.isTv) {
            val cat = painterResource(R.drawable.stremio_default_avatar)
            coil.compose.AsyncImage(profile?.avatar, profile?.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize(), error = cat, fallback = cat)
        } else AccountAvatarImage(profile?.avatar, profile?.name.orEmpty(), Modifier.matchParentSize())
    }
}

/** Harbor's bundled profile pictures (public/avatars), for the profile editor. */
fun harborAvatars(context: android.content.Context): List<String> =
    listOf("avatars", "kids/avatars").flatMap { dir ->
        context.assets.list(dir).orEmpty().sorted().map { "file:///android_asset/$dir/$it" }
    }

/** Harbor's "Who's watching?" on launch when there is more than one profile. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhosWatching(repository: Repository) {
    if (!app.harbor.android.perf.Perf.isTv) {
        PhoneWhosWatching(repository)
        return
    }
    val profiles by repository.profiles.collectAsState()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    if (profiles.isEmpty()) {
        // Still loading: a single-profile app goes straight on without showing this screen.
        Box(Modifier.fillMaxSize().harborPage())
        return
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(250)
        LaunchGate.open()
    }
    // Opened from Switch profile: Back goes back to Harbor as the same profile, instead of closing the app.
    androidx.activity.compose.BackHandler(enabled = repository.canLeaveProfilePicker) { repository.leaveProfilePicker() }
    Column(
        Modifier.fillMaxSize().harborPage().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
    ) {
        Text("Who's watching?", color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 48.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            profiles.forEach { profile ->
                PickerTile(profile.name, onClick = { scope.launch { repository.switchProfile(profile.id) } }) { ProfileAvatar(profile, 88.dp) }
            }
            PickerTile("Add profile", onClick = { adding = true }) {
                Box(Modifier.size(88.dp).clip(CircleShape).border(2.dp, HarborColors.Raised, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = HarborColors.InkMuted, modifier = Modifier.size(36.dp))
                }
            }
        }
    }
    if (adding) {
        NameDialog("New profile", "") { name ->
            adding = false
            if (name != null) scope.launch { repository.newProfile(name) }
        }
    }
}

/**
 * One choice on Who's watching: the picture, with a whole white ring round it while it holds focus
 * (a clipped box cut the ring at its corners on TVs), and the name under it.
 */
@Composable
private fun PickerTile(name: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(
        Modifier.width(112.dp).clickable(interactionSource = source, indication = null, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(100.dp).border(3.dp, if (focused) HarborColors.Ink else Color.Transparent, CircleShape).padding(6.dp),
            contentAlignment = Alignment.Center,
        ) { picture() }
        NameText(
            name, color = if (focused) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** Settings → Profiles: switch, rename, recolour, add and delete. */
@Composable
fun ProfilesCard(repository: Repository, canAdd: Boolean = true) {
    if (!app.harbor.android.perf.Perf.isTv) {
        PhoneProfilesCard(repository, canAdd)
        return
    }
    val profiles by repository.profiles.collectAsState()
    val active by repository.activeProfile.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }

    // The page's own heading already says "Profiles": only the line under it here.
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Each profile has its own My List, Continue watching, player settings and tracker accounts.", color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
        Column {
            profiles.forEach { profile ->
                val current = profile.id == active?.id
                RowRule()
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (current) HarborColors.Elevated else Color.Transparent)
                        .clickable { scope.launch { repository.switchProfile(profile.id) } }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProfileAvatar(profile, 42.dp)
                    Column(Modifier.weight(1f)) {
                        NameText(profile.name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                        if (current) Text("Watching now", color = HarborColors.InkMuted, fontSize = 14.sp)
                    }
                    HLinkButton(onClick = { editing = profile }) { Text("Edit") }
                }
            }
        }
        if (canAdd) HGhostButton(onClick = { adding = true }) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text("Add profile")
        }
    }

    editing?.let { profile ->
        EditProfileDialog(
            profile,
            onDismiss = { editing = null },
            onSave = { updated ->
                editing = null
                scope.launch { repository.saveProfile(updated) }
            },
            onDelete = if (profile.id == repository.accounts.shared.value.primaryProfileId) null else {
                {
                    editing = null
                    scope.launch { repository.deleteProfile(profile.id) }
                }
            },
        )
    }
    if (adding) {
        NameDialog("New profile", "") { name ->
            adding = false
            if (name != null) scope.launch { repository.newProfile(name) }
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = HarborColors.Elevated,
        title = { Text(title) },
        text = {
            OutlinedTextField(textStyle = androidx.compose.ui.text.TextStyle(fontFamily = app.harbor.android.i18n.appFont(), textAlign = TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content), value = name, onValueChange = { name = it.take(24) }, singleLine = true, label = { Text("Name") })
        },
        confirmButton = { TextButton(onClick = { onDone(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditProfileDialog(profile: Profile, onDismiss: () -> Unit, onSave: (Profile) -> Unit, onDelete: (() -> Unit)?) {
    var name by remember { mutableStateOf(profile.name) }
    var color by remember { mutableStateOf(profile.color) }
    var avatar by remember { mutableStateOf(profile.avatar) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HarborColors.Elevated,
        title = { Text(if (confirmDelete) "Delete ${profile.name}?" else "Edit profile") },
        text = {
            if (confirmDelete) {
                Text("Its My List, Continue watching, settings and tracker sign-ins are removed from this device.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(textStyle = androidx.compose.ui.text.TextStyle(fontFamily = app.harbor.android.i18n.appFont(), textAlign = TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content), value = name, onValueChange = { name = it.take(24) }, singleLine = true, label = { Text("Name") })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PROFILE_COLORS.forEach { option ->
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(Color(option.toInt())).clickable { color = option },
                                contentAlignment = Alignment.Center,
                            ) { if (option == color) Icon(Icons.Rounded.Check, "Selected", tint = Color.White) }
                        }
                    }
                    // Harbor's profile pictures; "None" keeps the coloured initial.
                    Text("Picture", color = HarborColors.InkMuted, fontSize = 13.sp)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val pictures = remember { harborAvatars(context) }
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(52.dp),
                        modifier = Modifier.height(220.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            Box(
                                Modifier.size(52.dp).clip(CircleShape).background(Color(color.toInt()))
                                    .then(if (avatar == null) Modifier.border(2.dp, HarborColors.Accent, CircleShape) else Modifier).clickable { avatar = null },
                                contentAlignment = Alignment.Center,
                            ) { Text(name.take(1).uppercase().ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.Bold) }
                        }
                        items(pictures.size) { i ->
                            val picture = pictures[i]
                            coil.compose.AsyncImage(
                                picture,
                                null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(CircleShape)
                                    .then(if (avatar == picture) Modifier.border(2.dp, HarborColors.Accent, CircleShape) else Modifier)
                                    .clickable { avatar = picture },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (confirmDelete) TextButton(onClick = { onDelete?.invoke() }) { Text("Delete", color = Color(0xFFE57373).onPage) }
            else TextButton(onClick = { onSave(profile.copy(name = name.trim().ifEmpty { profile.name }, color = color, avatar = avatar)) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null && !confirmDelete) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Color(0xFFE57373).onPage) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** PC: lib/profiles.tsx and settings/color-picker.tsx. Does not change the TV palette. */
private val AccountProfileColors = listOf(0xFF7DD3FC, 0xFF60A5FA, 0xFFA78BFA, 0xFFF472B6, 0xFFFB7185, 0xFFFB923C, 0xFFFBBF24, 0xFFA3E635, 0xFF34D399, 0xFF22D3EE)

/** PC: settings/account/avatar-ring.tsx. Kept separate from the Big Picture avatar. */
@Composable
internal fun AccountAvatarRing(profile: Profile, size: Dp, onClick: (() -> Unit)? = null) {
    Box(
        Modifier.size(size).border(3.dp, Color(profile.color), CircleShape).padding(3.dp)
            .then(if (onClick != null) Modifier.clip(CircleShape).semantics { contentDescription = app.harbor.android.i18n.I18n.tr("Change your picture") }.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size - 6.dp).clip(CircleShape).background(Color(profile.avatarBackground ?: profile.color))) {
            AccountAvatarImage(profile.avatar, profile.name, Modifier.fillMaxSize())
        }
    }
}

/** PC: profile-picker/picker-modal.tsx and profile-tile.tsx (touch layouts only). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneWhosWatching(repository: Repository) {
    val accountState by repository.accounts.shared.collectAsState()
    if (accountState.provider == "nuvio") { PhoneNuvioWhosWatching(repository); return }
    val profiles by repository.profiles.collectAsState()
    val active by repository.activeProfile.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val syncStatus by repository.profileSync.status.collectAsState()
    val rosterWritable = app.harbor.android.data.profilesync.ProfileSyncEngine.rosterWritable(syncStatus)
    val firstPullPending = syncStatus.armed && syncStatus.phase == app.harbor.android.data.profilesync.SyncPhase.FirstPull
    val firstPullFailed = syncStatus.armed && syncStatus.phase == app.harbor.android.data.profilesync.SyncPhase.FirstPullFailed
    var editing by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf<String?>(null) }
    var exiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unlocking by remember { mutableStateOf<Profile?>(null) }
    var unlockingForEdit by remember { mutableStateOf<Profile?>(null) }
    var unlockingForAdd by remember { mutableStateOf(false) }
    var parentalLeaving by remember { mutableStateOf<Profile?>(null) }
    val activeIsKid = active?.kid != null && shared.kidParentPinHash != null
    val privileges = if (shared.provider == "nuvio") shared.nuvioPrivileges else shared.privileges
    val canManage = rosterWritable && active?.let { repository.isProfileUnlocked(it) } == true
    val canAdd = canManage && active?.kid == null && (active?.id == shared.primaryProfileId || privileges.canAddProfiles)
    val pickerEasing = androidx.compose.animation.core.CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val alpha by animateFloatAsState(if (exiting) 0f else 1f, tween(340, easing = pickerEasing), label = "picker exit")
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); LaunchGate.open() }
    LaunchedEffect(selecting) {
        val id = selecting ?: return@LaunchedEffect
        error = null
        val motionScale = coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
        if (motionScale > 0f) {
            kotlinx.coroutines.delay(340)
            exiting = true
            kotlinx.coroutines.delay(340)
        }
        try { repository.switchProfile(id) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not switch profile. Try again." }
        finally { selecting = null; exiting = false }
    }
    androidx.activity.compose.BackHandler(enabled = repository.canLeaveProfilePicker && selecting == null) { repository.leaveProfilePicker() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f))) {
        PickerWallpaper(shared.pickerBackground, shared.pickerDim)
        val compact = maxWidth < 600.dp
        Column(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Who's watching?", color = HarborColors.Ink, fontSize = if (compact) 32.sp else 40.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.8).sp)
                Text("Pick a profile to continue.", color = HarborColors.InkMuted, fontSize = 14.sp)
                // PC bp-who-is-watching-sync.ts: shown only during the FIRST pull on a new device.
                if (firstPullPending) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = HarborColors.InkMuted,
                        )
                        Text("Syncing your profiles…", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                    }
                } else if (firstPullFailed) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Couldn't reach Harbor.", color = Color(0xFFE5484D), fontSize = 13.5.sp)
                        HLinkButton(onClick = { repository.profileSync.requestSyncPull(notify = true) }) { Text("Retry") }
                    }
                }
            }
            FlowRow(
                Modifier.widthIn(max = 780.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 24.dp else 40.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                profiles.forEach { profile ->
                    val scale by animateFloatAsState(if (selecting == profile.id) 1.14f else if (selecting != null) 0.9f else 1f, tween(440, easing = pickerEasing), label = "profile selection")
                    val tileAlpha by animateFloatAsState(if (selecting != null && selecting != profile.id) 0f else 1f, tween(440, easing = pickerEasing), label = "profile fade")
                    Column(Modifier.width(104.dp).graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = tileAlpha }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box {
                            AccountAvatarRing(profile, 102.dp, onClick = {
                                if (selecting == null) {
                                    if (activeIsKid && profile.kid == null) parentalLeaving = profile
                                    else if (profile.passwordHash != null) unlocking = profile
                                    else selecting = profile.id
                                }
                            })
                            if (selecting == null && profile.passwordHash != null) {
                                Box(Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Lock, "PIN", tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                                }
                            }
                            if (canManage && selecting == null && (active?.id == shared.primaryProfileId || active?.id == profile.id)) {
                                Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable {
                                    if (profile.passwordHash != null) unlockingForEdit = profile else editing = profile
                                }, contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.set_pencil), "Edit ${profile.name}", tint = HarborColors.Ink, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        NameText(profile.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (profile.id == shared.primaryProfileId) Text("PRIMARY", color = Color(profile.color), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                        else if (profile.kid != null) Text("KIDS", color = Color(0xFF42AECB), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    }
                }
                if (canAdd && selecting == null) Column(Modifier.width(104.dp).clickable {
                    if (active?.passwordHash != null) unlockingForAdd = true else adding = true
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(102.dp).glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, "Add profile", tint = HarborColors.InkMuted, modifier = Modifier.size(28.dp))
                    }
                    Text("Add profile", color = HarborColors.InkMuted, fontSize = 14.sp)
                }
            }
            error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 14.sp) }
        }
    }
    if (adding || editing != null) LocalProfileEditor(repository, editing, onDismiss = { adding = false; editing = null })
    unlocking?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlocking = null }) { pin -> repository.unlockProfile(p.id, pin); selecting = p.id } }
    unlockingForEdit?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlockingForEdit = null }) { pin -> repository.unlockProfile(p.id, pin); editing = p } }
    if (unlockingForAdd) active?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlockingForAdd = false }) { pin -> repository.unlockProfile(p.id, pin); adding = true } }
    parentalLeaving?.let { p -> ParentalPinDialog(onDismiss = { parentalLeaving = null }) { pin ->
        repository.verifyKidParentPin(pin)
        if (p.passwordHash != null) unlocking = p else selecting = p.id
    } }
}

/** PC: profile-picker/picker-modal.tsx Nuvio cloud profile picker (touch layouts only). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneNuvioWhosWatching(repository: Repository) {
    val shared by repository.accounts.shared.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val slot by repository.accounts.nuvioSlot.collectAsState()
    var editing by remember { mutableStateOf<app.harbor.android.data.NuvioProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var unlocking by remember { mutableStateOf<app.harbor.android.data.NuvioProfile?>(null) }
    var unlockingForEdit by remember { mutableStateOf<app.harbor.android.data.NuvioProfile?>(null) }
    var parentalLeaving by remember { mutableStateOf<app.harbor.android.data.NuvioProfile?>(null) }
    val activeKidKey = "${nuvio.session?.userId}:$slot"
    val activeIsKid = shared.nuvioKids[activeKidKey] != null && shared.kidParentPinHash != null
    val primary = slot == 1
    val canManage = repository.accounts.isNuvioSlotUnlocked(slot)
    val canAdd = canManage && !activeIsKid && nuvio.profiles.size < 6 && (primary || shared.nuvioPrivileges.canAddProfiles)
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); LaunchGate.open() }
    LaunchedEffect(nuvio.session?.userId) { if (nuvio.session != null) repository.accounts.refreshNuvioProfiles() }
    androidx.activity.compose.BackHandler(enabled = repository.canLeaveProfilePicker) { repository.leaveProfilePicker() }
    if (nuvio.session == null) {
        Box(Modifier.fillMaxSize().harborPage()) {
            PickerWallpaper(shared.pickerBackground, shared.pickerDim)
            Column(Modifier.safeDrawingPadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
                CloudProfilesCard(repository, picker = true)
            }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f))) {
        PickerWallpaper(shared.pickerBackground, shared.pickerDim)
        val compact = maxWidth < 600.dp
        Column(
            Modifier.safeDrawingPadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Who's watching?", color = HarborColors.Ink, fontSize = if (compact) 32.sp else 40.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.8).sp)
                Text("Pick a profile to continue.", color = HarborColors.InkMuted, fontSize = 14.sp)
            }
            FlowRow(
                Modifier.widthIn(max = 780.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 24.dp else 40.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                nuvio.profiles.forEach { p ->
                    val color = app.harbor.android.data.Nuvio.colorOf(p, p.profileIndex)
                    val isKid = shared.nuvioKids["${nuvio.session?.userId}:${p.profileIndex}"] != null
                    val asProfile = Profile("nuvio-${p.profileIndex}", p.name, color, p.avatarUrl)
                    Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box {
                            AccountAvatarRing(asProfile, 102.dp, onClick = {
                                if (activeIsKid && !isKid) parentalLeaving = p
                                else if (p.pinEnabled) unlocking = p
                                else {
                                    repository.accounts.setNuvioSlot(p.profileIndex)
                                    repository.completeNuvioSelection()
                                }
                            })
                            if (p.pinEnabled) {
                                Box(Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Lock, "PIN", tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                                }
                            }
                            if (canManage && (primary || slot == p.profileIndex)) {
                                Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable {
                                    if (p.pinEnabled) unlockingForEdit = p else editing = p
                                }, contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.set_pencil), "Edit ${p.name}", tint = HarborColors.Ink, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                        NameText(p.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p.profileIndex == 1) Text("PRIMARY", color = Color(color), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                        else if (isKid) Text("KIDS", color = Color(0xFF42AECB), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.7.sp)
                    }
                }
                if (canAdd) Column(Modifier.width(104.dp).clickable { adding = true }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(102.dp).glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, "Add profile", tint = HarborColors.InkMuted, modifier = Modifier.size(28.dp))
                    }
                    Text("Add profile", color = HarborColors.InkMuted, fontSize = 14.sp)
                }
            }
        }
    }
    if (adding || editing != null) NuvioProfileEditor(repository, editing) { adding = false; editing = null }
    unlocking?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlocking = null }) { pin ->
        repository.accounts.verifyNuvioPin(p.profileIndex, pin)
        repository.accounts.setNuvioSlot(p.profileIndex)
        repository.completeNuvioSelection()
    } }
    unlockingForEdit?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlockingForEdit = null }) { pin ->
        repository.accounts.verifyNuvioPin(p.profileIndex, pin)
        editing = p
    } }
    parentalLeaving?.let { p -> ParentalPinDialog(onDismiss = { parentalLeaving = null }) { pin ->
        repository.verifyKidParentPin(pin)
        if (p.pinEnabled) unlocking = p else {
            repository.accounts.setNuvioSlot(p.profileIndex)
            repository.completeNuvioSelection()
        }
    } }
}

/** PC: settings/account/profiles-strip.tsx, auto-fill 160px cells with 12px gaps. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneProfilesCard(repository: Repository, canAdd: Boolean) {
    val shared by repository.accounts.shared.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val active by repository.activeProfile.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unlocking by remember { mutableStateOf<Profile?>(null) }
    var parentalLeaving by remember { mutableStateOf<Profile?>(null) }
    val activeIsKid = active?.kid != null && shared.kidParentPinHash != null
    val primary = active?.id == shared.primaryProfileId
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Create profiles for the people who use Harbor. Each can have its own appearance, settings, and PIN.", color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
        SettingsLabel("Everyone on this Harbor")
        Text(if (primary) "Choose a profile to switch. Use the pencil to edit its details and access settings." else "Choose a profile to switch. You can edit your own profile's details and settings.", color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = ((maxWidth.value + 12) / 172).toInt().coerceAtLeast(2)
            val cellWidth = (maxWidth - 12.dp * (columns - 1)) / columns
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                profiles.forEach { profile ->
                    val current = profile.id == active?.id
                    Box(Modifier.width(cellWidth).heightIn(min = 193.dp).glass(RoundedCornerShape(10.dp), HarborColors.Canvas).border(1.dp, if (current) HarborColors.Accent else if (HarborGlass.on) Color.Transparent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))) {
                        Column(Modifier.fillMaxWidth().clickable {
                            if (current) editing = profile
                            else if (activeIsKid && profile.kid == null) parentalLeaving = profile
                            else if (profile.passwordHash != null) unlocking = profile
                            else scope.launch {
                                error = null
                                try { repository.switchProfile(profile.id) }
                                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                catch (_: Exception) { error = "Could not switch profile. Try again." }
                            }
                        }.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box {
                                AccountAvatarRing(profile, 78.dp)
                                if (profile.passwordHash != null) Box(
                                    Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Lock, "PIN", tint = HarborColors.Ink, modifier = Modifier.size(12.dp)) }
                            }
                            NameText(profile.name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                                if (current || profile.id == shared.primaryProfileId) Row(Modifier.clip(RoundedCornerShape(6.dp)).background(if (current) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Elevated).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (current) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                                    Text(if (current) "ACTIVE" else "PRIMARY", color = if (current) HarborColors.Accent else HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.72.sp)
                                }
                            }
                        }
                        if (primary || current) Box(Modifier.align(Alignment.TopEnd).size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { editing = profile }, contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.set_pencil), "Edit ${profile.name}", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (canAdd) Column(Modifier.width(cellWidth).heightIn(min = 193.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)).clickable { adding = true }.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(78.dp).glass(CircleShape, HarborColors.Elevated), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, "Add profile", tint = HarborColors.InkSubtle, modifier = Modifier.size(26.dp)) }
                    Text("Add", color = HarborColors.InkSubtle, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                    Box(Modifier.height(22.dp))
                }
            }
        }
        error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 14.sp) }
    }
    if (adding || editing != null) LocalProfileEditor(repository, editing, onDismiss = { adding = false; editing = null })
    unlocking?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlocking = null }) { pin -> repository.unlockProfile(p.id, pin); repository.switchProfile(p.id) } }
    parentalLeaving?.let { p -> ParentalPinDialog(onDismiss = { parentalLeaving = null }) { pin ->
        repository.verifyKidParentPin(pin)
        if (p.passwordHash != null) unlocking = p else scope.launch { repository.switchProfile(p.id) }
    } }
}

/** PC: profile-picker/editor-view.tsx. Creation and editing share the same identity form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalProfileEditor(repository: Repository, profile: Profile?, onDismiss: () -> Unit) {
    val profiles by repository.profiles.collectAsState()
    val active by repository.activeProfile.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val primary = active?.id == shared.primaryProfileId
    val privileges = if (shared.provider == "nuvio") shared.nuvioPrivileges else shared.privileges
    val allowed = if (profile == null) primary || privileges.canAddProfiles else primary || profile.id == active?.id
    var name by remember(profile?.id) { mutableStateOf(profile?.name.orEmpty()) }
    var color by remember(profile?.id) { mutableStateOf(profile?.color ?: AccountProfileColors.firstOrNull { c -> profiles.none { it.color == c } } ?: AccountProfileColors.first()) }
    var avatar by remember(profile?.id) { mutableStateOf(profile?.avatar) }
    var avatarBackground by remember(profile?.id) { mutableStateOf(profile?.avatarBackground) }
    var draftKid by remember(profile?.id) { mutableStateOf(profile?.kid) }
    var parentPin by remember(profile?.id) { mutableStateOf("") }
    val isEditingPrimary = profile?.id == shared.primaryProfileId
    val hasParentPin = shared.kidParentPinHash != null
    var catalog by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val formScroll = rememberScrollState()
    // The question is added under the form: bring it and its buttons into view.
    LaunchedEffect(deleting) { if (deleting) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; formScroll.animateScrollTo(formScroll.maxValue) } }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var createdId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try { avatar = accountAvatarFile(context, uri) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not process image." }
            finally { busy = false }
        }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(16.dp).widthIn(max = 680.dp).fillMaxWidth().heightIn(max = 800.dp).glassWindow(RoundedCornerShape(12.dp), HarborColors.Canvas, HarborColors.EdgeSoft).verticalScroll(formScroll).padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(if (profile == null) "New profile" else app.harbor.android.i18n.I18n.with("Edit {name}", profile.name), color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.CenterHorizontally))
            if (!allowed) {
                Text("Only the primary profile can edit other profiles.", color = HarborColors.InkMuted, fontSize = 14.sp)
                HGhostButton(onClick = onDismiss) { Text("Back") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    AccountAvatarRing(Profile(profile?.id.orEmpty(), name, color, avatar), 76.dp, onClick = { if (!busy) upload.launch("image/*") })
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Display name", color = HarborColors.InkMuted, fontSize = 14.sp)
                        HTextField(name, { if (!busy) name = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Display name") })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HGhostButton(onClick = { upload.launch("image/*") }, enabled = !busy) { Text("Upload photo") }
                    TrackerAvatarButtons(repository, enabled = !busy) { avatar = it }
                    if (avatar != null) HLinkButton(onClick = { avatar = null }, enabled = !busy) { Text("Remove", color = Color(0xFFE5484D)) }
                }
                AccountAvatarFan(onOpen = { catalog = true }, onRandomize = { avatar = it }, enabled = !busy)
                RowRule()
                AccountColorPicker(color) { if (!busy) color = it }
                AvatarBackgroundControl(avatarBackground) { if (!busy) avatarBackground = it }
                if (primary && !isEditingPrimary) {
                    KidToggle(draftKid) { next ->
                        draftKid = next
                        if (next != null && avatar == null) avatar = KID_AVATARS.first()
                    }
                    draftKid?.let { kidCfg ->
                        KidsSetupPanel(
                            avatar = avatar,
                            onAvatar = { avatar = it },
                            kid = kidCfg,
                            onKid = { draftKid = it },
                            parentPin = parentPin,
                            onParentPin = { parentPin = it },
                            hasExistingPin = hasParentPin,
                        )
                    }
                }
                if (profile != null && draftKid == null) LocalProfileAccess(repository, profile)
                error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 14.sp) }
                if (deleting) {
                    Text("Delete ${profile?.name}?", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("Its My List, Continue watching, settings and tracker sign-ins are removed from this device.", color = HarborColors.InkMuted, fontSize = 14.sp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (profile != null && profile.id != shared.primaryProfileId && primary) HGhostButton(onClick = { deleting = !deleting }, enabled = !busy) { Text(if (deleting) "Keep profile" else "Delete profile", color = if (deleting) HarborColors.Ink else Color(0xFFE5484D)) }
                    if (!deleting) HGhostButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
                    HButton(onClick = {
                        scope.launch {
                            busy = true; error = null
                            try {
                                require(deleting || draftKid == null || parentPin.isEmpty() || Regex("[0-9]{4}").matches(parentPin)) { "Enter all 4 digits of the parent PIN." }
                                if (deleting && profile != null) repository.deleteProfile(profile.id)
                                else if (profile != null) {
                                    val latest = checkNotNull(repository.profiles.value.firstOrNull { it.id == profile.id })
                                    if (draftKid != null && parentPin.length == 4) repository.setKidParentPin(parentPin)
                                    val updated = latest.copy(name = name.trim(), color = color, avatar = avatar, avatarBackground = avatarBackground, kid = draftKid)
                                    if (latest.id == active?.id) repository.saveIdentity(updated) else repository.saveProfile(updated)
                                }
                                else {
                                    // A retry after a failed switch must not create a second profile.
                                    val created = createdId?.let { id -> repository.profiles.value.firstOrNull { it.id == id } }
                                        ?: repository.newProfile(name.trim()).also { createdId = it.id }
                                    if (draftKid != null && parentPin.length == 4) repository.setKidParentPin(parentPin)
                                    repository.saveProfile(created.copy(name = name.trim(), color = color, avatar = avatar, avatarBackground = avatarBackground, kid = draftKid))
                                    // PC selects a freshly created profile after saving its details.
                                    repository.switchProfile(created.id)
                                }
                                onDismiss()
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { error = "Could not save profile. Try again." }
                            finally { busy = false }
                        }
                    }, enabled = !busy && (deleting || name.isNotBlank())) { Text(if (busy) "Saving…" else if (deleting) "Delete profile" else if (profile == null) "Create profile" else "Save changes", color = if (deleting) Color(0xFFC62A2F) else Color.Unspecified) }
                }
            }
        }
    }
    if (catalog) AccountAvatarCatalog(avatar, onPick = { avatar = it; catalog = false }, onDismiss = { catalog = false })
}

/** Reuse the bounded, EXIF-aware decoder; copy into app storage so picker grants can expire. */
internal suspend fun accountAvatarFile(context: android.content.Context, uri: android.net.Uri): String {
    val original = app.harbor.android.data.avatarBytes(context, uri.toString())
    if (original.second == "image/gif") return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val directory = java.io.File(context.filesDir, "profile-avatars").apply { mkdirs() }
        val file = java.io.File(directory, "${java.util.UUID.randomUUID()}.gif")
        file.writeBytes(original.first)
        android.net.Uri.fromFile(file).toString()
    }
    val bytes = app.harbor.android.ui.profile.profileWebp(context, uri, banner = false)
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val directory = java.io.File(context.filesDir, "profile-avatars").apply { mkdirs() }
        val file = java.io.File(directory, "${java.util.UUID.randomUUID()}.webp")
        file.writeBytes(bytes)
        android.net.Uri.fromFile(file).toString()
    }
}

/** PC: avatar-picker/avatar-catalog-modal.tsx, using the existing bundled catalog. */
@Composable
internal fun AccountAvatarCatalog(current: String?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AvatarLibraryDialog(current, onPick, onDismiss)
}

/** PC: avatar-picker/avatar-fan.tsx: five overlapping previews and a separate random action. */
@Composable
internal fun AccountAvatarFan(onOpen: () -> Unit, onRandomize: (String) -> Unit, enabled: Boolean = true, label: String = "Choose an avatar") {
    val context = LocalContext.current
    val pictures = remember(context) { harborAvatars(context) }
    val previews = remember(pictures) { pictures.shuffled().take(5) }
    Row(Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = enabled, onClick = onOpen).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(84.dp).height(36.dp)) {
                previews.forEachIndexed { index, picture ->
                    coil.compose.AsyncImage(picture, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.padding(start = (index * 12).dp).size(36.dp).clip(CircleShape).border(2.dp, HarborColors.Canvas, CircleShape))
                }
            }
            Text(label, modifier = Modifier.weight(1f), color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.size(44.dp).clickable(enabled = enabled && pictures.isNotEmpty()) { onRandomize(pictures.random()) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shuffle, "Random avatar", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
        }
    }
}

/** PC: identity-tab.tsx swatches: 44px hit target, 32px colour and 18px check. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountColorPicker(selected: Long, onPick: (Long) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    var hex by remember(selected) { mutableStateOf("#%06X".format(selected and 0xFFFFFF)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AccountProfileColors.forEach { color ->
            Box(Modifier.size(44.dp).semantics { contentDescription = "#%06X".format(color and 0xFFFFFF) }.clip(RoundedCornerShape(10.dp)).clickable { onPick(color) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(Color(color)), contentAlignment = Alignment.Center) {
                    if ((selected and 0xFFFFFF) == (color and 0xFFFFFF)) Box(Modifier.size(18.dp).solid(CircleShape, HarborColors.Solid), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, "Selected", tint = HarborColors.OnSolid, modifier = Modifier.size(13.dp)) }
                }
            }
        }
        HGhostButton(onClick = { custom = true }) { Text(if (AccountProfileColors.any { (it and 0xFFFFFF) == (selected and 0xFFFFFF) }) "Custom" else hex) }
    }
    if (custom) AlertDialog(onDismissRequest = { custom = false }, containerColor = HarborColors.Canvas, title = { Text("Your color") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(Color(selected)))
            // PC: settings/color-picker.tsx CustomColorPanel. Retain full HSV control.
            val hsv = remember(selected) { FloatArray(3).also { android.graphics.Color.colorToHSV(selected.toInt(), it) } }
            listOf("Hue", "Saturation", "Brightness").forEachIndexed { index, title ->
                val range = if (index == 0) 0f..360f else 0f..1f
                Text(title, color = HarborColors.InkMuted, fontSize = 14.sp)
                androidx.compose.material3.Slider(
                    value = hsv[index],
                    onValueChange = { value ->
                        val next = hsv.copyOf().also { it[index] = value }
                        onPick(android.graphics.Color.HSVToColor(next).toLong() and 0xFFFFFFFFL)
                    },
                    valueRange = range,
                    modifier = Modifier.semantics { contentDescription = app.harbor.android.i18n.I18n.tr(title) },
                    colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = HarborColors.Ink, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.EdgeSoft),
                )
            }
            HTextField(hex, { value ->
                hex = value.take(7)
                val digits = hex.removePrefix("#")
                if (digits.length == 6) digits.toLongOrNull(16)?.let { onPick(0xFF000000L or it) }
            }, Modifier.fillMaxWidth(), label = { Text("#RRGGBB") }, singleLine = true)
        }
    }, confirmButton = { TextButton(onClick = { custom = false }) { Text("Done") } })
}
