package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.profile.settings.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.util.Locale

/** PC: src/views/profile/profile-settings.tsx. Immediate appearance saves are separate from the form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(repository: Repository, summary: HarborProfile.Summary, initialSection: String = "General", onBack: () -> Unit,
    onSaved: () -> Unit, onArrange: (() -> Unit)? = null, onBackRequest: ((() -> Unit) -> Unit)? = null) {
    val actor = remember(repository, repository.loadedProfileId) { ProfileAccount(repository) }
    var snapshot by remember(summary.handle) { mutableStateOf<JsonObject?>(null) }
    var initial by remember(summary.handle) { mutableStateOf<JsonObject?>(null) }
    var draft by rememberSaveable(summary.handle) { mutableStateOf<String?>(null) }
    val form = draft?.let { Net.json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
    var section by rememberSaveable(summary.handle) { mutableStateOf(initialSection) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var customizing by rememberSaveable { mutableStateOf(false) }
    var avatarDraft by remember { mutableStateOf<android.net.Uri?>(null) }
    var nuvioAvatarPending by remember { mutableStateOf(false) }
    var urlStatus by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState()
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val tablet = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 768
    val dirty = initial != null && form != initial
    fun set(key: String, value: String) { draft = form.changed(key, value).toString() }
    fun setFlag(key: String, value: Boolean) { draft = form.changed(key, value).toString() }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            profileResult { block() }.onFailure { error = it.message ?: "Could not save. Try again." }
            busy = false
        }
    }
    suspend fun refresh() { snapshot = actor.read { HarborProfileSettings.read(summary.handle, it) } }
    suspend fun syncPhoto() {
        actor.assertCurrent()
        if (app.harbor.android.perf.Perf.isTv) return
        nuvioAvatarPending = repository.accounts.shared.value.provider == "nuvio"
        repository.syncProfileAvatarToNuvio(HarborProfile.image(snapshot?.text("avatarUrl"))?.takeIf(String::isNotBlank))
        nuvioAvatarPending = false
    }
    fun close() { if (!busy) onBack() }
    SideEffect { onBackRequest?.invoke { if (picker != null) picker = null else if (customizing) customizing = false else close() } }
    BackHandler { if (picker != null) picker = null else if (customizing) customizing = false else close() }
    LaunchedEffect(summary.handle, retry) {
        error = null
        profileResult {
            val loaded = actor.read { HarborProfileSettings.read(summary.handle, it) }
            snapshot = loaded
            val base = buildJsonObject {
                HarborProfileSettings.generalKeys.forEach { key -> put(key, if (key == "alias") JsonPrimitive(loaded.text("alias").trim().ifBlank { summary.handle }) else loaded[key] ?: when (key) {
                    "alias" -> JsonPrimitive(summary.alias.ifBlank { summary.handle })
                    "private", "shareActivity" -> JsonPrimitive(false)
                    "showJoinDate" -> JsonPrimitive(true)
                    "friendsVisibility" -> JsonPrimitive("everyone")
                    "socials" -> JsonArray(emptyList())
                    else -> JsonPrimitive("")
                }) }
            }
            initial = base
            if (draft == null) draft = base.toString()
        }.onFailure { error = it.message ?: "Your profile could not be loaded. Try again." }
    }
    LaunchedEffect(section) { scroll.scrollTo(0) }
    LaunchedEffect(form.text("customUrl")) {
        val value = form.text("customUrl").trim().lowercase(Locale.ROOT)
        urlStatus = when {
            value.isEmpty() -> ""
            !Regex("[a-z0-9-]{3,24}").matches(value) -> "3-24 a-z 0-9 -"
            value.equals(summary.handle, true) || value.equals(summary.customUrl, true) -> "Yours"
            else -> "Checking"
        }
        if (urlStatus == "Checking") {
            delay(app.harbor.android.ui.TYPING_PAUSE)
            profileResult { actor.read { HarborProfileSettings.read(value, it) } }
                .onSuccess { urlStatus = if (it.flag("isOwner")) "Yours" else "Taken" }
                .onFailure { urlStatus = if ((it as? HarborSocial.ApiError)?.status == 404) "Available" else "" }
        }
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (!busy) avatarDraft = it }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) action { actor.write { HarborProfileSettings.upload(context, uri, "card", it) }; refresh() }
    }
    fun save(after: () -> Unit) {
        when {
            form.text("alias").isBlank() -> { section = "General"; error = "Add a display name first. It is the name shown on your profile." }
            urlStatus == "Taken" || urlStatus.startsWith("3-24") -> { section = "General"; error = "That custom url is not available." }
            else -> action {
                val body = form.changed("alias", form.text("alias").trim()).changed("customUrl", form.text("customUrl").trim())
                val next = actor.write { HarborProfileSettings.patch(body, it) }
                repository.profilePresence.recordOwnSharing(next.flag("shareActivity"), next.flag("private"))
                check(next.flag("showJoinDate", true) == form.flag("showJoinDate", true)) { "Join-date privacy requires the latest backend deployment." }
                actor.assertCurrent()
                repository.activeProfile.value?.takeIf { it.id == repository.accounts.shared.value.primaryProfileId && repository.accounts.shared.value.provider != "nuvio" }?.let {
                    repository.saveProfile(it.copy(name = body.text("alias")))
                }
                after()
            }
        }
    }
    val current = snapshot
    if (customizing && current != null) {
        CustomizationEditor(actor, current, onClose = { customizing = false }, onApplied = { snapshot = it }, onBackRequest = onBackRequest)
    } else Column(Modifier.fillMaxSize().harborPage().systemBarsPadding().displayCutoutPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Edit profile", Modifier.weight(1f), color = HarborColors.Ink, fontSize = 20.sp)
            TextButton(enabled = !busy, onClick = { close() }) { Text("Cancel", color = HarborColors.InkMuted, fontSize = 14.sp) }
            if (dirty || busy) SettingsButton(if (busy) "Saving" else "Save", !busy && current != null, primary = true) {
                save(onSaved)
            }
        }
        HorizontalDivider(color = HarborColors.EdgeSoft)
        if (!tablet) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("General", "Look", "Showcase", "Privacy").forEach { label ->
                ProfileSectionTab(label, section == label, !busy) { section = label }
            }
        }
        HorizontalDivider(color = HarborColors.EdgeSoft)
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (tablet) Column(Modifier.width(212.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("General", "Look", "Showcase", "Privacy").forEach { label ->
                ProfileSectionTab(label, section == label, !busy, sidebar = true) { section = label }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            key(section) {
            val entrance = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(Unit) { entrance.animateTo(1f, androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.CubicBezierEasing(.16f, 1f, .3f, 1f))) }
            Column(Modifier.widthIn(max = 768.dp).fillMaxWidth().verticalScroll(scroll).padding(horizontal = if (tablet) 40.dp else 24.dp, vertical = 28.dp)
                .graphicsLayer { alpha = entrance.value; translationY = 8.dp.toPx() * (1f - entrance.value) }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                error?.let { Text(it, color = ProfileDanger, fontSize = 13.sp) }
                if (current == null) {
                    if (error == null) CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent)
                    else SettingsButton("Retry") { retry++ }
                } else when (section) {
                    "General", "Socials" -> {
                        SettingsHead("General", "Your name and the details shown at the top of your profile.")
                        SettingsField("Alias", form.text("alias"), 32, "${form.text("alias").length}/32", "Display name", !busy) { set("alias", it) }
                        SettingsField("Status", form.text("slogan"), 100, "Shows as a bubble on your profile", "Here for the late-night sci-fi", !busy) { set("slogan", it) }
                        BoxWithConstraints {
                            if (maxWidth >= 560.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(Modifier.weight(1f)) { SettingsField("Pronouns", form.text("pronouns"), 32, "optional", "they/them", !busy) { set("pronouns", it) } }
                                Column(Modifier.weight(1f)) { ProfileLocationPicker(form.text("location"), !busy) { set("location", it) } }
                            } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                SettingsField("Pronouns", form.text("pronouns"), 32, "optional", "they/them", !busy) { set("pronouns", it) }
                                ProfileLocationPicker(form.text("location"), !busy) { set("location", it) }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SettingsField("Custom url", form.text("customUrl"), 24, "harborcommunity.site/u/", "your-handle", !busy) { set("customUrl", it.lowercase(Locale.ROOT)) }
                            if (urlStatus.isNotBlank()) Text(urlStatus, color = if (urlStatus == "Taken" || urlStatus.startsWith("3-24")) ProfileDanger else HarborColors.InkSubtle, fontSize = 12.sp)
                        }
                        SettingsField("Profile song", form.text("audioUrl"), 400, "YouTube, SoundCloud or Spotify link", "https://youtu.be/...", !busy) { set("audioUrl", it.trim()) }
                        ProfileSongTimes(form.text("audioUrl"), !busy) { set("audioUrl", it) }
                        ProfileAboutEditor(form.text("description"), !busy) { set("description", it) }
                        ProfileSocialFields(form.entries("socials"), !busy) { draft = form.changed("socials", JsonArray(it)).toString() }
                    }
                    "Look" -> {
                        SettingsHead("Look", "Your avatar, banner, and how the whole profile is styled.")
                        Text("Profile picture", color = HarborColors.Ink, fontSize = 13.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatar(avatarDraft?.toString() ?: current.text("avatarUrl"), form.text("alias"), 72.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsButton("Upload photo", !busy) { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                    if (avatarDraft != null) {
                                        SettingsButton("Save photo", !busy) { action {
                                            val bytes = prepareSettingsAvatar(context, avatarDraft!!)
                                            actor.write { HarborProfile.media("avatar", bytes, it) }; refresh()
                                            actor.assertCurrent()
                                            repository.activeProfile.value?.let { repository.saveProfile(it.copy(avatar = snapshot?.text("avatarUrl")?.takeIf(String::isNotBlank))) }
                                            avatarDraft = null
                                            syncPhoto()
                                        } }
                                        SettingsButton("Cancel", !busy) { avatarDraft = null }
                                    } else if (current.text("avatarUrl").isNotBlank()) SettingsButton("Remove", !busy) { action {
                                        actor.write { HarborProfile.media("avatar", null, it) }; refresh()
                                        actor.assertCurrent()
                                        repository.activeProfile.value?.let { repository.saveProfile(it.copy(avatar = null)) }
                                        syncPhoto()
                                    } }
                                }
                                Text("PNG, JPG, WebP, or GIF · up to 8 MB.", color = HarborColors.InkSubtle, fontSize = 12.sp)
                                if (nuvioAvatarPending) SettingsButton("Retry photo sync", !busy) { action { syncPhoto() } }
                            }
                        }
                        ProfileThemeEditor(actor, current, busy, { snapshot = it }, { error = it })
                        ProfileCardAppearanceEditor(actor, current, busy, { snapshot = it }, { error = it }) {
                            val background = current.record("profileCard").text("bgUrl").ifBlank { current.text("bannerUrl") }
                            if (background.isNotBlank()) AsyncImage(HarborProfile.image(background), "Profile background", contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(150.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsButton(if (background.isBlank()) "Upload background" else "Replace background", !busy) { backgroundPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                if (background.isNotBlank()) SettingsButton("Remove", !busy) { action { actor.write { HarborProfileSettings.removeBackground(it) }; refresh() } }
                            }
                            Text("PNG, JPEG, WebP or GIF, up to 8 MB. An animated GIF keeps moving in the app and in the card image.", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                        }
                        SettingsAction("Customize profile", "Custom font, page background, and a freeform HTML/CSS canvas", "Customize", !busy) { customizing = true }
                        if (onArrange != null) SettingsAction("Arrange cards", "Reorder or hide the cards on your profile", "Arrange", !busy) { save(onArrange) }
                        else SettingsAction("Arrange cards", "Reorder or hide the cards on your profile", "Arrange", !busy) { picker = "cards" }
                    }
                    "Showcase" -> {
                        SettingsHead("Showcase", "Pick what appears on your profile, and the order it shows in.")
                        ProfileShowcaseGrid(current, form.text("minecraftName"), !busy) { picker = it }
                    }
                    "Privacy" -> {
                        SettingsHead("Privacy", "Control who can see your friends, activity, and stats.")
                        SettingsToggle("Private profile", "Only you can see your friends, badges, activity, and comments. Your name and avatar stay visible.", form.flag("private"), !busy) { value ->
                            action {
                                val next = actor.write { HarborProfileSettings.patch(buildJsonObject { put("private", value) }, it) }
                                snapshot = next; setFlag("private", value)
                                repository.profilePresence.recordOwnSharing(next.flag("shareActivity"), next.flag("private"))
                            }
                        }
                        SettingsToggle("Show join date", "Show when you joined Harbor on your profile, cards, and other public views.", form.flag("showJoinDate", true), !busy) { setFlag("showJoinDate", it) }
                        SettingsCard("Friends list", "Choose who can see the friends on your profile") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("everyone" to "Everyone", "friends" to "Friends", "only_me" to "Only me").forEach { (id, label) ->
                                    SettingsPrivacyChoice(label, form.text("friendsVisibility") == id, !busy, Modifier.weight(1f)) { set("friendsVisibility", id) }
                                }
                            }
                        }
                        SettingsToggle("Share watch activity", "Off by default. Let visitors see what you have been watching", form.flag("shareActivity"), !busy) { setFlag("shareActivity", it) }
                        if (!app.harbor.android.perf.Perf.isTv) {
                            // PC profile-settings.tsx: immediate local switches are separate from Save.
                            // PC profile-settings.tsx: only with watch activity shared on a public profile.
                            val liveAvailable = form.flag("shareActivity") && !form.flag("private")
                            SettingsToggle(
                                "Share live watching status",
                                app.harbor.android.i18n.I18n.tr("Off by default. Show what you are watching right now on your profile. Applies instantly") +
                                    if (liveAvailable) "" else "\n" + app.harbor.android.i18n.I18n.tr("Needs Share watch activity on and a public profile."),
                                settings.shareWatchPresence && liveAvailable, !busy && liveAvailable,
                            ) {
                                repository.updateSettings { s -> s.copy(shareWatchPresence = it) }
                            }
                            SettingsToggle("Show your Simkl card", "Off by default. Shows your Simkl avatar, name and watch stats on your profile for anyone who visits. Manage the connection itself in Settings, Simkl.", settings.showSimklCard, !busy) { enabled ->
                                action {
                                    if (!enabled) actor.write { HarborProfileSettings.patch(buildJsonObject { put("simkl", JsonNull) }, it) }
                                    repository.updateSettings { it.copy(showSimklCard = enabled) }
                                }
                            }
                            SettingsToggle("Show your Letterboxd card", "Off by default. Shows your Letterboxd name on your profile, only to you. Add your username in Settings, Letterboxd.", settings.showLetterboxdCard, !busy) { enabled ->
                                action {
                                    if (!enabled) actor.write { HarborProfileSettings.patch(buildJsonObject { put("letterboxd", JsonNull) }, it) }
                                    repository.updateSettings { it.copy(showLetterboxdCard = enabled) }
                                }
                            }
                        }
                        SettingsCard("Who can message you", "Choose who can start a new conversation. Existing conversations stay open, and blocked accounts can never message you.") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("friends" to "Friends only", "everyone" to "Everyone").forEach { (id, label) ->
                                    SettingsPrivacyChoice(label, current.text("dmPolicy", "friends") == id, !busy, Modifier.weight(1f),
                                        help = if (id == "friends") "Only people you have added can start a conversation" else "Anyone with your handle can start a conversation") { action {
                                        snapshot = actor.write { HarborProfileSettings.patch(buildJsonObject { put("dmPolicy", id) }, it) }
                                    } }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            }
        }
        }
    }
    if (picker != null && current != null) {
        if (picker == "minecraft") SettingsModal("Minecraft", busy, null, { picker = null }, { picker = null }, saveLabel = "Done", showCancel = false, maxWidth = 448.dp, compact = true) {
            Text("Show a Minecraft card on your profile. Leave the username blank to hide it.", color = HarborColors.InkMuted, fontSize = 13.sp)
            SettingsField("Username", form.text("minecraftName"), 16, placeholder = "Notch", enabled = !busy) { set("minecraftName", it.trim()) }
            SettingsField("Background image", form.text("minecraftBg"), 600, "optional", "https://...", !busy) { set("minecraftBg", it.trim()) }
        } else ProfileShowcasePicker(picker!!, repository, actor, current, onClose = { picker = null }, onApplied = { snapshot = it; picker = null })
    }
}
