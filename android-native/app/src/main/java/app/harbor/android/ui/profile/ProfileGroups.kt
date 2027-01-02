package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.serialization.json.*
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import app.harbor.android.ui.theme.solid

@Composable
internal fun ProfileGroupsPanel(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int, onOpenProfile: (String) -> Unit = {}, onOpenGroup: ((String) -> Unit)? = null) {
    var groups by remember(p.handle) { mutableStateOf<List<HarborProfile.Group>>(emptyList()) }
    var invites by remember(p.handle) { mutableStateOf<List<Pair<HarborProfile.Group, String>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var create by remember { mutableStateOf(false) }
    var discover by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<HarborProfile.Group?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    fun openGroup(group: HarborProfile.Group) { if (onOpenGroup != null) onOpenGroup(group.id) else selected = group }
    LaunchedEffect(p.handle, actor, reload, liveVersion) {
        loading = true; error = null
        if (p.isOwner) launch {
            profileResult { actor.read { token ->
                val result = HarborSocial.call("GET", "/social/groups/invites", token)
                val list = (result as? JsonObject)?.get("groups") ?: result
                (list as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { row ->
                    val group = Net.json.decodeFromJsonElement(HarborProfile.Group.serializer(), row)
                    val owner = row["owner"] as? JsonObject
                    val inviter = ((owner?.get("alias") ?: owner?.get("handle")) as? JsonPrimitive)?.contentOrNull ?: "?"
                    group to inviter
                }
            } }.onSuccess { invites = it }
        }
        profileResult { actor.read { HarborProfile.groups(p.handle, p.isOwner, it) } }.onSuccess { groups = it }.onFailure { error = "Could not load your groups." }
        loading = false
    }
    if (p.isOwner || (!loading && error == null && groups.isNotEmpty())) ProfileCard("Groups", action = {
        if (p.isOwner) ProfileIconAction("Create", Icons.Rounded.Add, compact = true) { create = true }
    }) {
        if (invites.isNotEmpty()) Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(6.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f)).padding(10.dp)) {
            Text("INVITES", color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp)
            invites.forEach { (group, inviter) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { openGroup(group) }.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(group.avatarUrl, group.name, 32.dp)
                    Column(Modifier.weight(1f)) {
                        Text(group.name, color = HarborColors.Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Invited by $inviter", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                }
            }
        }
        when {
            loading && groups.isEmpty() -> ProfileEmptyText("Loading groups")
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
                Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groups.forEach { group -> ProfileGroupRow(group) { openGroup(group) } }
                    if (p.isOwner) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp)).clickable { discover = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).glass(androidx.compose.foundation.shape.CircleShape, HarborColors.Elevated), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PersonSearch, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Find a group", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Browse public groups", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    if (create) ProfileCreateGroup(actor, onClose = { create = false }, onCreated = { group ->
        groups = (groups + group).distinctBy { it.id }; create = false; openGroup(group)
    })
    if (discover) ProfileDiscoverGroups(actor, onClose = { discover = false }, onOpen = { openGroup(it) })
    selected?.let { group -> ProfileGroupPreview(actor, group, onOpenProfile, onClose = { selected = null }, onChanged = { reload++ }) }
}

/** Group-card navigation fallback until the application's group-page route is connected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileGroupPreview(actor: ProfileAccount, group: HarborProfile.Group, onOpenProfile: (String) -> Unit, onClose: () -> Unit, onChanged: () -> Unit) {
    var detail by remember(group.id, actor) { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var inviting by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val path = "/social/groups/${HarborSocial.enc(group.id)}"
    LaunchedEffect(group.id, actor, retry) {
        loading = true; error = null
        profileResult { actor.read { HarborSocial.call("GET", path, it) as? JsonObject ?: error("Could not load group") } }
            .onSuccess { detail = it }.onFailure { error = it.message }
        loading = false
    }
    fun command(endpoint: String, body: JsonObject? = null, close: Boolean = false) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            profileResult { actor.write { HarborSocial.call("POST", "$path/$endpoint", it, body) as? JsonObject } }
                .onSuccess { if (close) onClose() else { detail = it; retry++ }; onChanged() }.onFailure { error = it.message }
            busy = false
        }
    }
    ProfileModal(detail?.profileText("name")?.ifBlank { group.name } ?: group.name, onClose, maxWidth = 600.dp) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileAvatar(detail?.profileText("avatarUrl") ?: group.avatarUrl, group.name, 64.dp)
            if (loading) CircularProgressIndicator(Modifier.size(20.dp))
            val data = detail
            if (data != null) {
                Text(data.profileText("description"), color = HarborColors.InkMuted, fontSize = 14.sp)
                Text("${data.profileText("memberCount")} members", color = HarborColors.InkSubtle, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { (data["tags"] as? JsonArray).orEmpty().forEach {
                    Text((it as? JsonPrimitive)?.contentOrNull.orEmpty(), color = HarborColors.InkMuted, fontSize = 12.sp,
                        modifier = Modifier.glass(RoundedCornerShape(12.dp), HarborColors.Elevated).padding(horizontal = 10.dp, vertical = 4.dp))
                } }
                val owner = (data["isOwner"] as? JsonPrimitive)?.booleanOrNull == true
                val member = (data["isMember"] as? JsonPrimitive)?.booleanOrNull == true
                val pending = (data["isPending"] as? JsonPrimitive)?.booleanOrNull == true
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pending) {
                        ProfileAction("Accept invite", !busy) { command("respond", buildJsonObject { put("accept", true) }) }
                        ProfileAction("Decline", !busy) { command("respond", buildJsonObject { put("accept", false) }, close = true) }
                    } else if (!member && !owner && data.profileText("visibility") == "public") ProfileAction("Join group", !busy) { command("join") }
                    if (member && !owner) ProfileAction("Leave group", !busy) { leaving = true }
                }
                val can = data["can"] as? JsonObject
                if (owner || (can?.get("invite") as? JsonPrimitive)?.booleanOrNull == true) ProfileIconAction("Invite member", Icons.Rounded.PersonAdd, enabled = !busy) { inviting = true }
                data.profileObjects("members").forEach { person -> Row(Modifier.fillMaxWidth().clickable { onOpenProfile(person.profileText("handle")); onClose() }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileAvatar(person.profileText("avatarUrl"), person.profileText("alias"))
                    Column(Modifier.weight(1f)) {
                        Text(person.profileText("alias").ifBlank { person.profileText("handle") }, color = HarborColors.Ink, fontSize = 14.sp)
                        Text("@${person.profileText("handle")}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    Text(person.profileText("role"), color = HarborColors.InkSubtle, fontSize = 12.sp)
                } }
            }
            ProfileError(error)
            if (error != null) ProfileAction("Try again", !busy) { retry++ }
        }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Leave group?") }, text = { Text("Leave ${group.name}?") },
        confirmButton = { TextButton(onClick = { leaving = false; command("leave", close = true) }) { Text("Leave group") } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Cancel") } })
    if (inviting) ProfileInviteMember(actor, group.id, detail?.profileObjects("members").orEmpty().map { it.profileText("handle") },
        onClose = { inviting = false }, onChanged = { retry++; onChanged() })
}

/** PC invite-member-modal.tsx: debounced people search and per-person invitation state. */
@Composable
private fun ProfileInviteMember(actor: ProfileAccount, groupId: String, existing: List<String>, onClose: () -> Unit, onChanged: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ProfilePerson>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var states by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, actor) {
        results = emptyList(); searching = query.trim().isNotEmpty()
        if (searching) {
            delay(app.harbor.android.ui.TYPING_PAUSE)
            profileResult { searchProfilePeople(actor, query.trim()) }.onSuccess { results = it }.onFailure { error = "Could not search people" }
            searching = false
        }
    }
    ProfileModal("Invite member", onClose) {
        Text("Search by handle or name to add people to this group.", color = HarborColors.InkMuted, fontSize = 12.5.sp)
        ProfileTextField(query, { query = it.take(64); error = null }, placeholder = "@handle or name", singleLine = true, modifier = Modifier.fillMaxWidth(), leading = Icons.Rounded.Search)
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            if (results.isEmpty()) ProfileEmptyText(if (query.isBlank()) "Start typing to find people." else if (searching) "Searching..." else "No one found by that name.")
            results.forEach { person ->
                val key = person.handle.lowercase(Locale.ROOT)
                val state = states[key] ?: if (existing.any { it.equals(person.handle, true) }) "member" else "idle"
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProfileAvatar(person.avatar, person.name, 40.dp)
                    Column(Modifier.weight(1f)) {
                        NameText(person.name, color = HarborColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("@${person.handle}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    if (state in listOf("member", "added")) Text(if (state == "member") "Member" else "Invited", color = ProfileGreen, fontSize = 12.5.sp)
                    else ProfileIconAction(if (state == "sending") "Inviting…" else "Invite", Icons.Rounded.PersonAdd, compact = true, enabled = state != "sending") {
                        states = states + (key to "sending")
                        scope.launch {
                            profileResult { actor.write { HarborSocial.call("POST", "/social/groups/${HarborSocial.enc(groupId)}/add", it, buildJsonObject { put("handle", person.handle) }) } }
                                .onSuccess { states = states + (key to "added"); onChanged() }.onFailure { states = states + (key to "idle"); error = it.message }
                        }
                    }
                }
            }
            ProfileError(error)
        }
    }
}

@Composable
private fun ProfileGroupRow(group: HarborProfile.Group, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileAvatar(group.avatarUrl, group.name)
        Column(Modifier.weight(1f)) {
            Text(group.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${group.memberCount} ${if (group.memberCount == 1) "member" else "members"}", color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Open group", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
    }
}

/** Mirrors create-group-modal.tsx, group-tags-input.tsx, group-visibility-toggle.tsx. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCreateGroup(actor: ProfileAccount, onClose: () -> Unit, onCreated: (HarborProfile.Group) -> Unit) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("invite") }
    var tags by remember { mutableStateOf<List<String>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            preparing = true; error = null
            profileResult { profileWebp(context, uri, banner = false) }.onSuccess { photo = it }.onFailure { error = "Could not read image." }
            preparing = false
        }
    }
    fun addTag(value: String) {
        val tag = profileGroupTags(value).firstOrNull() ?: return
        if (tags.size < 6 && tag !in tags) { tags = tags + tag; draft = "" }
    }
    ProfileModal("Create group", onClose, busy = busy || preparing) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (photo == null) ProfileAvatar(null, name, 72.dp)
                else coil.compose.AsyncImage(photo, name, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(72.dp).clip(CircleShape))
                Row(Modifier.glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft)
                    .clickable(enabled = !busy && !preparing) { picker.launch("image/*") }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.PhotoCamera, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    Text(if (preparing) "Preparing image…" else if (photo == null) "Add photo" else "Change photo", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            ProfileTextField(name, { name = it.take(48) }, modifier = Modifier.fillMaxWidth(), label = { Text("Name") },
                placeholder = "Late-night sci-fi crew", supportingText = { Text("${name.length}/48") }, singleLine = true, enabled = !busy)
            ProfileTextField(description, { description = it.take(200) }, modifier = Modifier.fillMaxWidth(), label = { Text("Description") },
                placeholder = "What this group is about (optional)", supportingText = { Text("${description.length}/200") }, minLines = 3, enabled = !busy)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Who can join", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("invite", "public").forEach { option ->
                        val on = visibility == option
                        val shape = RoundedCornerShape(14.dp)
                        Column(Modifier.weight(1f).fillMaxHeight().glass(shape, HarborColors.Elevated)
                            .border(if (on) 1.5.dp else 1.dp, if (on) HarborColors.Accent else HarborColors.EdgeSoft, shape)
                            .clickable(enabled = !busy) { visibility = option }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Icon(if (option == "invite") Icons.Rounded.Lock else Icons.Rounded.Public, null, modifier = Modifier.size(16.dp), tint = if (on) HarborColors.Accent else HarborColors.InkMuted)
                                Text(if (option == "invite") "Invite only" else "Public", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(if (option == "invite") "Only people you add can join" else "Anyone can find and join from search", color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Tags", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${tags.size}/6", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
                if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag -> TagPill(tag, Icons.Rounded.Close, "Remove", on = true, enabled = !busy) { tags = tags - tag } }
                }
                if (tags.size < 6) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProfileTextField(draft, { value ->
                            if (value.contains(',')) addTag(value.substringBefore(',')) else draft = value.take(24)
                        }, placeholder = "Add tags (anime, horror, cozy...)", singleLine = true, enabled = !busy, modifier = Modifier.weight(1f))
                        val can = !busy && draft.isNotBlank()
                        Box(Modifier.size(48.dp).solid(RoundedCornerShape(14.dp), if (can) HarborColors.Solid else HarborColors.Elevated).clickable(enabled = can) { addTag(draft) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, "Add tag", tint = if (can) HarborColors.OnSolid else HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("anime", "movies", "tv", "horror", "cozy", "chill", "chat", "gaming", "18+").filter { it !in tags }.take(6).forEach { tag ->
                            TagPill(tag, Icons.Rounded.Add, null, on = false, enabled = !busy) { addTag(tag) }
                        }
                    }
                }
            }
        }
        ProfileError(error)
        ProfileModalButton(if (busy) "Creating" else "Create", enabled = !preparing && name.trim().isNotEmpty(), busy = busy) {
            busy = true; error = null
            val finalTags = (tags + profileGroupTags(draft)).distinct().take(6)
            scope.launch {
                val result = profileResult { actor.write { HarborProfile.createGroup(name, description, visibility, finalTags, it) } }
                result.onSuccess { created ->
                    // PC keeps the created group even if its optional photo upload fails.
                    val final = if (photo == null) created else profileResult { actor.write { token ->
                        val request = Request.Builder().url("https://harborcommunity.site/themes/api/social/groups/${HarborSocial.enc(created.id)}/avatar")
                            .header("Authorization", "Bearer $token").header("Accept", "application/json")
                            .post(MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("avatar", "avatar.webp", photo!!.toRequestBody("image/webp".toMediaType())).build()).build()
                        Net.json.decodeFromJsonElement(HarborProfile.Group.serializer(), Net.parseElement(Net.call(request)))
                    } }.getOrDefault(created)
                    onCreated(final)
                }.onFailure { error = if ((it as? HarborSocial.ApiError)?.code == "duplicate_name") "You already have a group with this name." else "Could not create group." }
                busy = false
            }
        }
    }
}

@Composable
private fun TagPill(tag: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: String?, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (on) HarborColors.OnSolid else HarborColors.InkMuted
    Row(Modifier.solid(CircleShape, if (on) HarborColors.Solid else HarborColors.Elevated).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!on) Icon(icon, action, tint = ink, modifier = Modifier.size(14.dp))
        Text(tag, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (on) Icon(icon, action, tint = ink, modifier = Modifier.size(14.dp))
    }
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
        delay(if (query.isBlank()) 0 else app.harbor.android.ui.TYPING_PAUSE)
        profileResult { actor.read { HarborProfile.discoverGroups(query.trim(), it) } }.onSuccess { groups = it }.onFailure { error = "Could not load groups" }
        loading = false
    }
    ProfileModal("Find a group", onClose, maxWidth = 512.dp) {
        ProfileTextField(query, { query = it.take(100) }, label = { Text("Search public groups") }, singleLine = true, modifier = Modifier.fillMaxWidth(), leading = Icons.Rounded.Search)
        // One height throughout, so the sheet doesn't jump as results come in.
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().height(520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups, key = { it.id }) { group ->
                Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp), HarborColors.Elevated).clickable { onOpen(group) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(group.avatarUrl, group.name, 46.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(group.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${group.memberCount} ${if (group.memberCount == 1) "member" else "members"}", color = HarborColors.InkMuted, fontSize = 12.5.sp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Open group", tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
                }
            }
            item {
                if (loading && groups.isEmpty()) Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp) }
                else if (groups.isEmpty() && error == null) ProfileModalEmpty(Icons.Rounded.Groups, "No groups found", "Check the spelling or try a shorter search.")
                ProfileError(error)
                if (error != null) ProfileAction("Try again") { retry++ }
            }
        }
    }
}
