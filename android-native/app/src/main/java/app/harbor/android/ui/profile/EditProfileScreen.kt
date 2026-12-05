package app.harbor.android.ui.profile

import androidx.compose.foundation.layout.displayCutoutPadding

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(repository: Repository, summary: HarborProfile.Summary, initialSection: String = "General", onBack: () -> Unit, onSaved: () -> Unit,
    onBackRequest: ((() -> Unit) -> Unit)? = null) {
    val actor = remember(repository, repository.loadedProfileId) { ProfileAccount(repository) }
    val initial = remember(summary.handle) { summary.settings() }
    val formSaver = remember { Saver<HarborProfile.Settings, String>(
        save = { Net.json.encodeToString(HarborProfile.Settings.serializer(), it) },
        restore = { Net.json.decodeFromString(HarborProfile.Settings.serializer(), it) },
    ) }
    var form by rememberSaveable(summary.handle, stateSaver = formSaver) { mutableStateOf(initial) }
    var section by rememberSaveable(summary.handle) { mutableStateOf(initialSection) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedMedia by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf(summary.avatarUrl) }
    var banner by remember { mutableStateOf(summary.bannerUrl) }
    val dirty = form != initial
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun back() { if (!busy) { if (dirty) discard = true else onBack() } }
    SideEffect { onBackRequest?.invoke { back() } }
    suspend fun media(kind: String, bytes: ByteArray?) {
        actor.write { HarborProfile.media(kind, bytes, it) }
        val fresh = actor.read { HarborProfile.summary(summary.handle, it) }
        avatar = fresh.avatarUrl; banner = fresh.bannerUrl; savedMedia = true
    }
    fun pick(kind: String, uri: android.net.Uri?) {
        if (uri == null || busy) return
        busy = true; error = null
        scope.launch {
            profileResult { media(kind, profileWebp(context, uri, kind == "banner")) }.onFailure { error = it.message ?: "Could not update image." }
            busy = false
        }
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { pick("avatar", it) }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { pick("banner", it) }
    fun remove(kind: String) {
        busy = true; error = null
        scope.launch {
            profileResult { media(kind, null) }.onFailure { error = it.message ?: "Could not remove image." }
            busy = false
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).systemBarsPadding().displayCutoutPadding().imePadding()) {
        ProfileBar("Edit profile", { back() }) {
            if (dirty) ProfileAction(if (busy) "Saving…" else "Save", !busy) {
                if (form.alias.isBlank()) { error = "Alias cannot be empty"; section = "General" }
                else if (form.customUrl.isNotBlank() && !Regex("[a-z0-9-]{3,24}").matches(form.customUrl)) {
                    error = "Custom URL must contain 3–24 letters, numbers or hyphens"; section = "General"
                }
                else {
                    busy = true; error = null
                    scope.launch {
                        profileResult { actor.write { HarborProfile.save(form.copy(alias = form.alias.trim(), customUrl = form.customUrl.trim()), it) } }
                            .onSuccess { onSaved() }.onFailure { error = it.message ?: "Couldn't save your profile." }
                        busy = false
                    }
                }
            }
        }
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("General", "Look", "Privacy", "Socials").forEach { label ->
                FilterChip(selected = section == label, onClick = { section = label }, label = { Text(label) }, enabled = !busy)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            ProfileError(error)
            if (savedMedia) Text("Image saved", color = ProfileGreen, fontSize = 13.sp)
            when (section) {
                "General" -> ProfileCard("General") {
                    Text("Your name and the details shown at the top of your profile.", color = HarborColors.InkMuted, fontSize = 13.sp)
                    EditField("Alias", form.alias, 32, !busy, error = form.alias.isBlank()) { form = form.copy(alias = it) }
                    EditField("Status", form.slogan, 100, !busy) { form = form.copy(slogan = it) }
                    EditField("Pronouns", form.pronouns, 32, !busy) { form = form.copy(pronouns = it) }
                    LocationField(form.location, !busy) { form = form.copy(location = it) }
                    EditField("Custom URL · harborcommunity.site/u/", form.customUrl, 24, !busy) { form = form.copy(customUrl = it.lowercase(Locale.ROOT)) }
                    EditField("About (BBCode supported)", form.description, 4000, !busy, multiline = true) { form = form.copy(description = it) }
                }
                "Look" -> ProfileCard("Look") {
                    ProfileAvatar(avatar, form.alias, 84.dp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAction("Change photo", !busy) { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        if (!avatar.isNullOrBlank()) ProfileAction("Remove photo", !busy) { remove("avatar") }
                    }
                    AsyncImage(HarborProfile.image(banner), "Profile banner", contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(150.dp).background(HarborColors.Elevated))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProfileAction("Change background", !busy) { bannerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        if (!banner.isNullOrBlank()) ProfileAction("Remove background", !busy) { remove("banner") }
                    }
                    Text("Photos are cropped to the center and saved immediately.", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                "Privacy" -> ProfileCard("Privacy") {
                    PrivacySwitch("Private profile", "Hide your showcase, activity and friends from public view.", form.isPrivate, !busy) { form = form.copy(isPrivate = it) }
                    Text("Friends visibility", color = HarborColors.Ink, fontSize = 14.sp)
                    listOf("everyone" to "Everyone", "friends" to "Friends only", "only_me" to "Only me").forEach { (value, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = form.friendsVisibility == value, onClick = { form = form.copy(friendsVisibility = value) }, enabled = !busy)
                            Text(label, color = HarborColors.InkMuted, fontSize = 14.sp)
                        }
                    }
                    PrivacySwitch("Share activity", "Show your recent watches and ratings on your profile.", form.shareActivity, !busy) { form = form.copy(shareActivity = it) }
                    PrivacySwitch("Show join date", "Show when you joined Harbor on your profile.", form.showJoinDate, !busy) { form = form.copy(showJoinDate = it) }
                }
                "Socials" -> SocialsFields(form.socials, !busy) { form = form.copy(socials = it) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard changes?") },
        text = { Text("Your unsaved profile changes will be lost.") }, confirmButton = {
            TextButton(onClick = onBack) { Text("Discard", color = ProfileDanger) }
        }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } })
}

@Composable
private fun EditField(label: String, value: String, max: Int, enabled: Boolean, multiline: Boolean = false, error: Boolean = false, onChange: (String) -> Unit) {
    ProfileTextField(value, { onChange(it.take(max)) }, modifier = Modifier.fillMaxWidth(), label = { Text(label, fontSize = 13.sp) },
        enabled = enabled, singleLine = !multiline, minLines = if (multiline) 5 else 1, isError = error,
        supportingText = { Text(if (error) "Alias cannot be empty" else "${value.length}/$max", fontSize = 11.sp) })
}

@Composable
private fun PrivacySwitch(label: String, hint: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, color = HarborColors.Ink, fontSize = 14.sp)
            Text(hint, color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 18.sp)
        }
        Switch(value, onChange, enabled = enabled)
    }
}

@Composable
private fun LocationField(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val countries = remember { Locale.getISOCountries().map { it to Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.getDefault()) }.sortedBy { it.second } }
    Column {
        Text("Location", color = HarborColors.Ink, fontSize = 13.sp)
        ProfileAction(countries.firstOrNull { it.first == value.uppercase(Locale.ROOT) }?.second ?: value.ifBlank { "Choose a country" }, enabled) { show = true }
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text("Location") }, text = {
        Column {
            ProfileTextField(query, { query = it }, label = { Text("Search countries") }, singleLine = true)
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(320.dp)) {
                item { TextButton(onClick = { onChange(""); show = false }) { Text("No location") } }
                val matches = countries.filter { it.second.contains(query, true) || it.first.equals(query, true) }
                items(matches.size, key = { matches[it].first }) { i ->
                    TextButton(onClick = { onChange(matches[i].first); show = false }) { Text(matches[i].second) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { show = false }) { Text("Close") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SocialsFields(entries: List<HarborProfile.Social>, enabled: Boolean, onChange: (List<HarborProfile.Social>) -> Unit) {
    var service by remember { mutableStateOf("discord") }
    var handle by remember { mutableStateOf("") }
    ProfileCard("Socials") {
        Text("Add up to 12 social accounts. Use your handle, rather than a full URL.", color = HarborColors.InkMuted, fontSize = 13.sp)
        entries.forEachIndexed { index, entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ProfileSocialServices.label(entry.service), color = HarborColors.Ink, fontSize = 14.sp)
                    Text(entry.value, color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
                TextButton(enabled = enabled, onClick = { onChange(entries.filterIndexed { i, _ -> i != index }) }) { Text("Remove", fontSize = 12.sp) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ProfileSocialServices.keys.forEach { key -> FilterChip(selected = service == key, onClick = { service = key },
                enabled = enabled && entries.none { it.service == key }, label = { Text(ProfileSocialServices.label(key), fontSize = 12.sp) }) }
        }
        EditField("${ProfileSocialServices.label(service)} handle", handle, 64, enabled) { handle = it }
        val normalized = ProfileSocialServices.normalize(service, handle)
        ProfileAction("Add social", enabled && normalized.isNotBlank() && entries.size < 12 && entries.none { it.service == service }) {
            onChange(entries + HarborProfile.Social(service, normalized)); handle = ""
        }
    }
}
