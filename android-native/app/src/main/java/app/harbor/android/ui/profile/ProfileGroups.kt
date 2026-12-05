package app.harbor.android.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun ProfileGroupsPanel(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int) {
    var groups by remember(p.handle) { mutableStateOf<List<HarborProfile.Group>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var create by remember { mutableStateOf(false) }
    var discover by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<HarborProfile.Group?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(p.handle, actor, reload, liveVersion) {
        loading = true; error = null
        profileResult { actor.read { HarborProfile.groups(p.handle, p.isOwner, it) } }.onSuccess { groups = it }.onFailure { error = "Could not load your groups." }
        loading = false
    }
    if (p.isOwner || groups.isNotEmpty()) ProfileCard("Groups", action = {
        if (p.isOwner) ProfileIconAction("Create", Icons.Rounded.Add, compact = true) { create = true }
    }) {
        when {
            loading && groups.isEmpty() -> Text("Loading groups", color = HarborColors.InkSubtle, fontSize = 13.sp)
            error != null -> { ProfileError(error); ProfileAction("Try again") { reload++ } }
            groups.isEmpty() -> Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Create a group to watch and share together.", color = HarborColors.InkSubtle, fontSize = 13.sp, textAlign = TextAlign.Center)
                TextButton(onClick = { discover = true }) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp)); Text("or find a group", color = HarborColors.Accent, fontSize = 13.sp)
                }
            }
            else -> {
                groups.forEach { group -> ProfileGroupRow(group) { selected = group } }
                if (p.isOwner) TextButton(onClick = { discover = true }) { Text("Find a group", color = HarborColors.Accent, fontSize = 13.sp) }
            }
        }
    }
    if (create) ProfileCreateGroup(actor, onClose = { create = false }, onCreated = { group ->
        groups = (groups + group).distinctBy { it.id }; create = false; selected = group
    })
    if (discover) ProfileDiscoverGroups(actor, onClose = { discover = false }, onOpen = { selected = it })
    selected?.let { group -> AlertDialog(onDismissRequest = { selected = null }, title = { Text(group.name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileAvatar(group.avatarUrl, group.name, 64.dp)
            Text("${group.memberCount} members", color = HarborColors.InkSubtle, fontSize = 13.sp)
            if (group.description.isNotBlank()) Text(group.description, color = HarborColors.InkMuted, fontSize = 14.sp)
        }
    }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } }) }
}

@Composable
private fun ProfileGroupRow(group: HarborProfile.Group, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileAvatar(group.avatarUrl, group.name)
        Column(Modifier.weight(1f)) {
            Text(group.name, color = HarborColors.Ink, fontSize = 14.sp)
            Text("${group.memberCount} members", color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Open group", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCreateGroup(actor: ProfileAccount, onClose: () -> Unit, onCreated: (HarborProfile.Group) -> Unit) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("invite") }
    var tags by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Create group") }, text = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ProfileTextField(name, { name = it.take(48) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") },
                supportingText = { Text("${name.length}/48") }, singleLine = true, enabled = !busy) }
            item { ProfileTextField(description, { description = it.take(200) }, modifier = Modifier.fillMaxWidth(), label = { Text("Description (optional)") },
                supportingText = { Text("${description.length}/200") }, minLines = 2, enabled = !busy) }
            item {
                Text("Who can join", color = HarborColors.Ink, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("invite" to "Invite only", "public" to "Public").forEach { (value, label) ->
                        FilterChip(selected = visibility == value, onClick = { visibility = value }, enabled = !busy, label = { Text(label) })
                    }
                }
            }
            item { ProfileTextField(tags, { tags = it.take(160) }, modifier = Modifier.fillMaxWidth(), label = { Text("Tags (optional)") },
                supportingText = { Text("Up to 6 tags, separated by commas") }, enabled = !busy) }
            item { ProfileError(error) }
        }
    }, confirmButton = { TextButton(enabled = !busy && name.trim().isNotEmpty(), onClick = {
        busy = true; error = null
        scope.launch {
            profileResult { actor.write { HarborProfile.createGroup(name, description, visibility, profileGroupTags(tags), it) } }
                .onSuccess(onCreated).onFailure { error = if ((it as? HarborSocial.ApiError)?.code == "duplicate_name") "You already have a group with this name." else "Could not create group. Try again." }
            busy = false
        }
    }) { Text(if (busy) "Creating…" else "Create") } }, dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } })
}

internal fun profileGroupTags(value: String): List<String> = value.split(',').map {
    it.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 &+\\-]"), "").replace(Regex("\\s+"), " ").trim().take(24)
}.filter { it.isNotEmpty() }.distinct().take(6)

@Composable
private fun ProfileDiscoverGroups(actor: ProfileAccount, onClose: () -> Unit, onOpen: (HarborProfile.Group) -> Unit) {
    var query by remember { mutableStateOf("") }
    var groups by remember { mutableStateOf<List<HarborProfile.Group>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(actor, query, retry) {
        loading = true; error = null
        delay(300)
        profileResult { actor.read { HarborProfile.discoverGroups(query.trim(), it) } }.onSuccess { groups = it }.onFailure { error = "Could not load groups" }
        loading = false
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("Find a group") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileTextField(query, { query = it.take(100) }, label = { Text("Search public groups") }, singleLine = true)
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groups, key = { it.id }) { group -> ProfileGroupRow(group) { onOpen(group) } }
                item {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp))
                    else if (groups.isEmpty() && error == null) Text("No groups found", color = HarborColors.InkSubtle, fontSize = 13.sp)
                    ProfileError(error)
                    if (error != null) TextButton(onClick = { retry++ }) { Text("Try again") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}
