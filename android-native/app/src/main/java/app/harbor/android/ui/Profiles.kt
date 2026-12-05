package app.harbor.android.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import app.harbor.android.data.MAIN_PROFILE
import app.harbor.android.data.PROFILE_COLORS
import app.harbor.android.data.Profile
import app.harbor.android.data.Repository
import kotlinx.coroutines.launch

@Composable
fun ProfileAvatar(profile: Profile?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color((profile?.color ?: PROFILE_COLORS.first()).toInt())),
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
        val cat = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.stremio_default_avatar)
        coil.compose.AsyncImage(profile?.avatar, profile?.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize(),
            error = cat, fallback = cat)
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
    val profiles by repository.profiles.collectAsState()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    if (profiles.isEmpty()) {
        // Still loading: a single-profile app goes straight on without showing this screen.
        Box(Modifier.fillMaxSize().background(HarborColors.Canvas))
        return
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(250)
        LaunchGate.open()
    }
    // Opened from Switch profile: Back goes back to Harbor as the same profile, instead of closing the app.
    androidx.activity.compose.BackHandler(enabled = repository.canLeaveProfilePicker) { repository.leaveProfilePicker() }
    Column(
        Modifier.fillMaxSize().background(HarborColors.Canvas).verticalScroll(rememberScrollState()).padding(24.dp),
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
        Text(
            name, color = if (focused) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** Settings → Profiles: switch, rename, recolour, add and delete. */
@Composable
fun ProfilesCard(repository: Repository, canAdd: Boolean = true) {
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
                        Text(profile.name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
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
            onDelete = if (profile.id == MAIN_PROFILE) null else {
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
            OutlinedTextField(textStyle = androidx.compose.ui.text.TextStyle(textAlign = TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content), value = name, onValueChange = { name = it.take(24) }, singleLine = true, label = { Text("Name") })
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
                    OutlinedTextField(textStyle = androidx.compose.ui.text.TextStyle(textAlign = TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content), value = name, onValueChange = { name = it.take(24) }, singleLine = true, label = { Text("Name") })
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
            if (confirmDelete) TextButton(onClick = { onDelete?.invoke() }) { Text("Delete", color = Color(0xFFE57373)) }
            else TextButton(onClick = { onSave(profile.copy(name = name.trim().ifEmpty { profile.name }, color = color, avatar = avatar)) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null && !confirmDelete) TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Color(0xFFE57373)) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
