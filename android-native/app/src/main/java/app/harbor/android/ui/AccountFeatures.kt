package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Tv
import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** PC: settings/account/startup-defaults.tsx and picker-background.tsx. Touch only. */
@Composable
internal fun AccountStartupDefaults(repository: Repository) {
    val shared by repository.accounts.shared.collectAsState()
    val settings by repository.settings.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val image = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val url = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(16 * 1024 * 1024) } ?: error("Could not open image.")
                    val directory = java.io.File(context.filesDir, "picker-wallpaper").apply { mkdirs() }
                    val file = java.io.File(directory, java.util.UUID.randomUUID().toString())
                    file.writeBytes(bytes)
                    android.net.Uri.fromFile(file).toString()
                }
                repository.accounts.updateShared { it.copy(pickerBackground = url) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not process image." }
        }
    }
    SettingsSection("Startup & default") {
        RowText("Who's watching", "Choose when Harbor asks you to pick a profile. Timed prompts appear when you return to Harbor.")
        OptionScale(listOf("launch" to "Every launch", "15m" to "Every 15 min", "30m" to "Every 30 min", "never" to "Never"),
            { it == (shared.profilePromptInterval ?: if (settings.askProfileOnLaunch) "launch" else "never") }) { value ->
            repository.accounts.updateShared { it.copy(profilePromptInterval = value) }
        }
        RowText("Start as", "Open this profile at launch. Timed prompts can still appear later. Profiles with a PIN cannot be a default.")
        val cloud = shared.provider == "nuvio"
        val options = listOf("" to "No default profile") + if (cloud) nuvio.profiles.filterNot { it.pinEnabled }.map { it.profileIndex.toString() to it.name }
            else profiles.filter { it.passwordHash == null }.map { it.id to it.name }
        OptionScale(options, { it == if (cloud) shared.nuvioDefaultProfileId else shared.defaultProfileId }) { value ->
            repository.accounts.updateShared { if (cloud) it.copy(nuvioDefaultProfileId = value) else it.copy(defaultProfileId = value) }
        }
    }
    SettingsSection("Who's watching background", "Shown behind the profile picker only. It does not change the app theme or wallpaper.") {
        shared.pickerBackground?.let { coil.compose.AsyncImage(it, "Picker background", Modifier.fillMaxWidth().height(140.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HGhostButton(onClick = { image.launch("image/*") }) { Text("Choose image") }
            if (shared.pickerBackground != null) HLinkButton(onClick = { repository.accounts.updateShared { it.copy(pickerBackground = null) } }) { Text("Remove") }
        }
        RowText("Dim", "${shared.pickerDim}%")
        Slider(shared.pickerDim.toFloat(), { value -> repository.accounts.updateShared { it.copy(pickerDim = value.toInt()) } }, valueRange = 0f..100f)
        error?.let { Text(it, color = Color(0xFFE5484D)) }
    }
}

/** PC: profile-picker/pin-entry.tsx. 4-dot indicator, shake on wrong PIN, 3x4 keypad, auto-submit. */
@Composable
internal fun AccountPinPrompt(title: String, onDismiss: () -> Unit, onVerify: suspend (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun submit(code: String) {
        if (busy || code.length != 4) return
        scope.launch {
            busy = true; error = null
            try { onVerify(code); onDismiss() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) {
                error = e.message ?: "Invalid PIN. Try again."
                pin = ""
                for (offset in listOf(-12f, 12f, -8f, 8f, 0f)) shake.animateTo(offset, tween(55))
            } finally { busy = false }
        }
    }

    fun tap(digit: String) {
        if (busy || pin.length >= 4) return
        error = null
        val next = pin + digit
        pin = next
        if (next.length == 4) submit(next)
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.safeDrawingPadding().padding(20.dp).widthIn(max = 380.dp).fillMaxWidth()
                .glassWindow(RoundedCornerShape(16.dp), HarborColors.Canvas, HarborColors.EdgeSoft).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("PROFILE PIN", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.2.sp)
                Text(title, color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                Text("Enter your 4-digit PIN.", color = HarborColors.InkMuted, fontSize = 13.5.sp, textAlign = TextAlign.Center)
            }
            Column(
                Modifier.graphicsLayer { translationX = shake.value },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(4) { i ->
                        val filled = pin.length > i
                        Box(
                            Modifier.size(if (filled) 15.dp else 14.dp).clip(CircleShape)
                                .background(if (filled) HarborColors.Ink else Color.Transparent)
                                .border(1.5.dp, if (filled) HarborColors.Ink else HarborColors.EdgeSoft, CircleShape),
                        )
                    }
                }
                error?.let { Text(it, color = Color(0xFFFCA5A5).onPage, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { d -> PinKeyButton(enabled = !busy, onClick = { tap(d) }) { Text(d, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Medium) } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.size(54.dp))
                        PinKeyButton(enabled = !busy, onClick = { tap("0") }) { Text("0", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Medium) }
                        PinKeyButton(enabled = !busy && pin.isNotEmpty(), onClick = { error = null; pin = pin.dropLast(1) }) {
                            Icon(Icons.Rounded.Backspace, "Delete", tint = if (!busy && pin.isNotEmpty()) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            HGhostButton(enabled = !busy, onClick = onDismiss) { Text(if (busy) "Verifying…" else "Cancel") }
        }
    }
}

@Composable
private fun PinKeyButton(enabled: Boolean, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.size(54.dp)
            .glass(CircleShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = if (enabled) 0.7f else 0.35f), HarborColors.EdgeSoft)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun PinField(label: String, value: String, onChange: (String) -> Unit) = HTextField(value,
    { onChange(it.filter(Char::isDigit).take(4)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation())

/** PC: account/nuvio-profiles-tab.tsx and nuvio-profile-card.tsx. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CloudProfilesCard(repository: Repository, picker: Boolean = false) {
    val state by repository.accounts.nuvio.collectAsState()
    val slot by repository.accounts.nuvioSlot.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val primary = slot == 1
    var editing by remember { mutableStateOf<NuvioProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var unlocking by remember { mutableStateOf<NuvioProfile?>(null) }
    var unlockingForEdit by remember { mutableStateOf<NuvioProfile?>(null) }
    var parentalLeaving by remember { mutableStateOf<NuvioProfile?>(null) }
    val activeIsKid = shared.nuvioKids["${state.session?.userId}:$slot"] != null && shared.kidParentPinHash != null
    var auth by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun choose(p: NuvioProfile) {
        val targetIsKid = shared.nuvioKids["${state.session?.userId}:${p.profileIndex}"] != null
        if (!picker && p.profileIndex == slot) {
            editing = p
        } else if (activeIsKid && !targetIsKid) {
            parentalLeaving = p
        } else if (p.pinEnabled) {
            unlocking = p
        } else {
            repository.accounts.setNuvioSlot(p.profileIndex)
            if (picker) repository.completeNuvioSelection()
        }
    }
    LaunchedEffect(state.session?.userId) { if (state.session != null) repository.accounts.refreshNuvioProfiles() }
    SettingsSection(if (picker) "Who's watching?" else "Profiles", if (picker) "Pick a profile to continue." else "Create profiles for the people who use Harbor. Each can have its own appearance, settings, and PIN.") {
        if (state.session == null) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tv, null, tint = HarborColors.Accent, modifier = Modifier.size(32.dp))
                }
                Text("Sign in to Nuvio", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Nuvio supports up to 6 cloud profiles with isolated continue watching, synced addons, and PIN locks.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
                HButton(onClick = { auth = true }) { Text("Connect Nuvio account") }
            }
        } else {
            SettingsLabel("Everyone on this Harbor")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (primary) "Choose a profile to switch. Use the pencil to edit its details and access settings."
                    else "Choose a profile to switch. You can edit your own profile's details and settings.",
                    color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f),
                )
                HLinkButton(enabled = !busy, onClick = { scope.launch {
                    busy = true; error = null
                    try { repository.accounts.refreshNuvioProfiles() }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { error = "Could not refresh profiles." }
                    finally { busy = false }
                } }) { Text(if (busy) "Syncing…" else "Refresh") }
            }
            val canAdd = state.profiles.size < 6 && (primary || shared.nuvioPrivileges.canAddProfiles)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = ((maxWidth.value + 12) / 172).toInt().coerceAtLeast(2)
                val cellWidth = (maxWidth - 12.dp * (columns - 1)) / columns
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.profiles.forEach { p ->
                        val current = p.profileIndex == slot
                        Box(
                            Modifier.width(cellWidth).heightIn(min = 193.dp)
                                .glass(RoundedCornerShape(10.dp), HarborColors.Canvas)
                                .border(1.dp, if (current) HarborColors.Accent else if (HarborGlass.on) Color.Transparent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp)),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().clickable { choose(p) }.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box {
                                    AccountAvatarRing(Profile("nuvio-${p.profileIndex}", p.name, Nuvio.colorOf(p, p.profileIndex), p.avatarUrl), 78.dp)
                                    if (p.pinEnabled) Box(
                                        Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape)
                                            .background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Rounded.Lock, "PIN", tint = HarborColors.Ink, modifier = Modifier.size(12.dp)) }
                                }
                                NameText(p.name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                                    if (current || p.profileIndex == 1) Row(
                                        Modifier.clip(RoundedCornerShape(6.dp))
                                            .background(if (current) HarborColors.Accent.copy(alpha = 0.15f) else HarborColors.Elevated)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (current) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                                        Text(
                                            if (current) "ACTIVE" else "PRIMARY",
                                            color = if (current) HarborColors.Accent else HarborColors.InkSubtle,
                                            fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.72.sp,
                                        )
                                    }
                                }
                            }
                            if (primary || current) Box(
                                Modifier.align(Alignment.TopEnd).size(44.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (p.pinEnabled && !current) unlockingForEdit = p else editing = p
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(painterResource(R.drawable.set_pencil), "Edit ${p.name}", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (canAdd) Column(
                        Modifier.width(cellWidth).heightIn(min = 193.dp)
                            .glass(RoundedCornerShape(10.dp), HarborColors.Canvas, HarborColors.EdgeSoft)
                            .clickable { adding = true }.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        Box(Modifier.size(78.dp).glass(CircleShape, HarborColors.Elevated), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, "Add profile", tint = HarborColors.InkSubtle, modifier = Modifier.size(26.dp))
                        }
                        Text("Add", color = HarborColors.InkSubtle, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(22.dp))
                    }
                }
            }
        }
        error?.let { Text(it, color = Color(0xFFE5484D)) }
    }
    if (adding || editing != null) NuvioProfileEditor(repository, editing) { adding = false; editing = null }
    unlocking?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlocking = null }) { pin ->
        repository.accounts.verifyNuvioPin(p.profileIndex, pin)
        repository.accounts.setNuvioSlot(p.profileIndex)
        if (picker) repository.completeNuvioSelection()
    } }
    unlockingForEdit?.let { p -> AccountPinPrompt("PIN for ${p.name}", { unlockingForEdit = null }) { pin ->
        repository.accounts.verifyNuvioPin(p.profileIndex, pin)
        editing = p
    } }
    parentalLeaving?.let { p -> ParentalPinDialog(onDismiss = { parentalLeaving = null }) { pin ->
        repository.verifyKidParentPin(pin)
        if (p.pinEnabled) unlocking = p else {
            repository.accounts.setNuvioSlot(p.profileIndex)
            if (picker) repository.completeNuvioSelection()
        }
    } }
    if (auth) NuvioAuthDialog(repository, onDismiss = { auth = false }) { auth = false }
}

/** PC: profile-picker/editor-view.tsx cloud identity and server PIN operations. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NuvioProfileEditor(repository: Repository, profile: NuvioProfile?, onDismiss: () -> Unit) {
    val state by repository.accounts.nuvio.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val slot = profile?.profileIndex ?: (1..6).firstOrNull { n -> state.profiles.none { it.profileIndex == n } } ?: return
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var color by remember { mutableStateOf(Nuvio.colorOf(profile, slot)) }
    var avatar by remember { mutableStateOf(profile?.avatarUrl) }
    var primaryAddons by remember { mutableStateOf(profile?.usesPrimaryAddons ?: false) }
    var pin by remember { mutableStateOf("") }
    var currentPin by remember { mutableStateOf("") }
    var clearPin by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var tabLocks by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val shared by repository.accounts.shared.collectAsState()
    val lockKey = "${state.session?.userId}:$slot"
    var draftKid by remember(lockKey) { mutableStateOf(shared.nuvioKids[lockKey]) }
    var parentPin by remember(lockKey) { mutableStateOf("") }
    val hasParentPin = shared.kidParentPinHash != null
    var transferOpen by remember { mutableStateOf(false) }
    var transferTarget by remember { mutableStateOf<Int?>(null) }
    var transferSourcePin by remember { mutableStateOf("") }
    var transferTargetPin by remember { mutableStateOf("") }
    var transferBusy by remember { mutableStateOf(false) }
    var transferError by remember { mutableStateOf<String?>(null) }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) scope.launch {
        busy = true
        try { avatar = accountAvatarFile(context, uri) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not process image." }
        finally { busy = false }
    } }
    Dialog(onDismissRequest = { if (!busy && !transferBusy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(16.dp).widthIn(max = 680.dp).fillMaxWidth().heightIn(max = 800.dp)
            .glassWindow(RoundedCornerShape(12.dp), HarborColors.Canvas).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(if (profile == null) "New profile" else app.harbor.android.i18n.I18n.with("Edit {name}", profile.name), color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            AccountAvatarRing(Profile("nuvio-$slot", name, color, avatar), 76.dp)
            HTextField(name, { if (!busy) name = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("Display name") }, singleLine = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HGhostButton(onClick = { upload.launch("image/*") }, enabled = !busy) { Text("Upload photo") }
                TrackerAvatarButtons(repository, enabled = !busy) { avatar = it }
                if (avatar != null) HLinkButton(onClick = { avatar = null }, enabled = !busy) { Text("Remove") }
            }
            AccountAvatarFan(onOpen = { catalog = true }, onRandomize = { avatar = it }, enabled = !busy)
            AccountColorPicker(color) { if (!busy) color = it }
            if (slot != 1 && repository.accounts.isPrimary()) {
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
            if (slot != 1 && draftKid == null) ToggleRow("Use primary addons", "Use the primary profile's addon collection.", primaryAddons) { if (!busy) primaryAddons = it }
            if (draftKid == null) {
                SettingsLabel("PIN protection")
                if (profile?.pinEnabled == true) PinField("Current PIN", currentPin) { currentPin = it }
                PinField(if (profile?.pinEnabled == true) "New PIN" else "Set PIN", pin) { pin = it; clearPin = false }
                if (profile?.pinEnabled == true) ToggleRow("Remove PIN", "Enter your current PIN to remove protection.", clearPin) { clearPin = it; pin = "" }
                val locks = shared.nuvioLockedTabs[lockKey].orEmpty()
                HGhostButton(onClick = { tabLocks = !tabLocks }) { Text("Lock sidebar tabs (${locks.size})") }
                if (tabLocks) {
                    Text("Locks only activate once a PIN is set.", color = HarborColors.InkMuted)
                    AccountLockableTabs.forEach { (key, label) -> ToggleRow(label, "", key in locks) { enabled ->
                        repository.accounts.updateShared { latest -> latest.copy(nuvioLockedTabs = latest.nuvioLockedTabs + (lockKey to if (enabled) locks + key else locks - key)) }
                    } }
                }
            }
            val transferTargets = state.profiles.filter { it.profileIndex != 1 && shared.nuvioKids["${state.session?.userId}:${it.profileIndex}"] == null }
            if (profile != null && slot == 1 && repository.accounts.isPrimary() && transferTargets.isNotEmpty()) {
                SettingsLabel("Primary profile")
                Column(
                    Modifier.fillMaxWidth()
                        .glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.35f), HarborColors.EdgeSoft)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("This is the primary profile", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("It manages profiles and can't be deleted. Hand primary to another profile to transfer ownership.", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                    if (!transferOpen) {
                        HGhostButton(onClick = { transferOpen = true }) { Text("Transfer to another profile") }
                    } else {
                        OptionScale(transferTargets.map { it.profileIndex to it.name }, { it == transferTarget }) {
                            transferTarget = it; transferError = null
                        }
                        val srcPinReq = profile.pinEnabled
                        val dstPinReq = transferTargets.firstOrNull { it.profileIndex == transferTarget }?.pinEnabled == true
                        if (srcPinReq) PinField("Primary profile PIN", transferSourcePin) { transferSourcePin = it }
                        if (dstPinReq) PinField("Target profile PIN", transferTargetPin) { transferTargetPin = it }
                        transferError?.let { Text(it, color = Color(0xFFE5484D), fontSize = 13.5.sp) }
                        val pinsReady = (!srcPinReq || transferSourcePin.length == 4) && (!dstPinReq || transferTargetPin.length == 4)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            HGhostButton(enabled = !transferBusy, onClick = {
                                transferOpen = false; transferTarget = null; transferError = null; transferSourcePin = ""; transferTargetPin = ""
                            }) { Text("Cancel") }
                            HButton(enabled = !busy && !transferBusy && transferTarget != null && pinsReady, onClick = { scope.launch {
                                val target = transferTarget ?: return@launch
                                transferBusy = true; transferError = null
                                try {
                                    repository.accounts.transferPrimaryNuvioProfile(
                                        target,
                                        transferSourcePin.takeIf { srcPinReq },
                                        transferTargetPin.takeIf { dstPinReq },
                                    )
                                    onDismiss()
                                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                catch (e: Exception) { transferError = e.message ?: "Failed to transfer primary profile. Please check credentials and try again." }
                                finally { transferBusy = false }
                            } }) { Text(if (transferBusy) "Transferring…" else "Transfer primary") }
                        }
                    }
                }
            }
            if (profile != null && slot != 1 && repository.accounts.isPrimary()) ToggleRow("Delete profile", "Permanently removes this cloud profile and its data.", deleting) { deleting = it }
            error?.let { Text(it, color = Color(0xFFE5484D)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HGhostButton(onClick = onDismiss, enabled = !busy && !transferBusy) { Text("Cancel") }
                HButton(enabled = !busy && !transferBusy && name.isNotBlank() && (pin.isEmpty() || pin.length == 4), onClick = { scope.launch {
                    busy = true; error = null
                    try {
                        require(deleting || draftKid == null || parentPin.isEmpty() || Regex("[0-9]{4}").matches(parentPin)) { "Enter all 4 digits of the parent PIN." }
                        if (deleting) repository.accounts.deleteNuvioProfile(slot)
                        else {
                            var url = avatar
                            if (url != null && !url.startsWith("http")) {
                                val (rawBytes, rawMime) = avatarBytes(context, url)
                                val (bytes, mime) = if (rawMime == "image/gif") gifFrameToWebp(rawBytes) else rawBytes to rawMime
                                url = repository.accounts.uploadNuvioAvatar(slot, bytes, mime)
                            }
                            if (draftKid != null && parentPin.length == 4) repository.setKidParentPin(parentPin)
                            val original = profile ?: NuvioProfile(slot, name)
                            repository.accounts.saveNuvioProfile(original.copy(name = name.trim(), avatarUrl = url,
                                avatarColorHex = String.format("#%06X", color and 0xFFFFFF), usesPrimaryAddons = primaryAddons,
                                isKids = draftKid != null,
                                cloudFields = kotlinx.serialization.json.JsonObject(original.cloudFields + ("avatar_id" to kotlinx.serialization.json.JsonNull))))
                            repository.accounts.updateShared { latest ->
                                val nextKids = latest.nuvioKids.toMutableMap().apply {
                                    val k = draftKid
                                    if (k != null) put(lockKey, k) else remove(lockKey)
                                }
                                latest.copy(nuvioKids = nextKids)
                            }
                            if (clearPin || pin.isNotEmpty()) repository.accounts.setNuvioPin(slot, pin.takeUnless { clearPin }, currentPin)
                        }
                        onDismiss()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (e: Exception) { error = e.message ?: "Could not save profile. Try again." }
                    finally { busy = false }
                } }) { Text(if (busy) "Saving…" else if (deleting) "Delete profile" else "Save changes") }
            }
        }
    }
    if (catalog) AccountAvatarCatalog(avatar, { avatar = it; catalog = false }, { catalog = false })
}

/** PC: settings/account/identity-tab.tsx name/avatar sync status line. */
@Composable
internal fun IdentitySyncStatus(repository: Repository) {
    val profile by repository.activeProfile.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val status by repository.identitySync.status.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(profile?.id) { repository.identitySync.retry() }
    when (status) {
        "pending" -> Text("Syncing display name…", color = HarborColors.InkMuted, fontSize = 14.sp)
        "synced" -> Text(
            if (shared.provider == "nuvio") "Profile name is synced directly with your Nuvio account."
            else "Display name saved to your Harbor account.",
            color = HarborColors.InkMuted, fontSize = 14.sp,
        )
        "error" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Could not sync your display name. Check your connection and try again.", color = HarborColors.InkMuted, modifier = Modifier.weight(1f), fontSize = 14.sp)
            HLinkButton(onClick = { scope.launch { repository.identitySync.retry() } }) { Text("Try again") }
        }
        else -> if (shared.provider == "nuvio") Text("Profile name is synced directly with your Nuvio account.", color = HarborColors.InkMuted, fontSize = 14.sp)
    }
}

@Composable
internal fun NuvioSignOutDialog(repository: Repository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, containerColor = HarborColors.Canvas,
        title = { Text("Sign out of Nuvio?") }, text = { Text(error ?: "Harbor will switch back to Stremio mode on this device. Sign in to Nuvio again any time.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { scope.launch {
            busy = true
            try { repository.accounts.nuvioSignOut(); onDismiss() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) { error = e.message ?: "Could not sign out." }
            finally { busy = false }
        } }) { Text(if (busy) "Signing out…" else "Sign out") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } })
}

@Composable
internal fun RootSignOutDialog(repository: Repository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, containerColor = HarborColors.Canvas,
        title = { Text("Sign out of Harbor?") }, text = { Text(error ?: "Your profile, friends and messages stay on your account. Sign in again any time.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { scope.launch {
            busy = true
            try { repository.accounts.harborSignOut(); onDismiss() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) { error = e.message ?: "Could not sign out." }
            finally { busy = false }
        } }) { Text(if (busy) "Signing out…" else "Sign out") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } })
}

internal val AccountLockableTabs = listOf("discover" to "Discover", "movies" to "Movies", "shows" to "Shows", "sports" to "Sports", "anime" to "Anime", "liveTv" to "Live TV", "calendar" to "Calendar", "library" to "My Library", "addons" to "Addons")

/** PC: lib/lockable-tabs.ts. One gate for phone/tablet routes, including deep-link navigation. */
@Composable
internal fun AccountTabLock(repository: Repository, tab: String?, onCancel: () -> Unit) {
    val profile by repository.activeProfile.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val slot by repository.accounts.nuvioSlot.collectAsState()
    val cloud = shared.provider == "nuvio"
    val scope = "${profile?.id}:${shared.provider}:${nuvio.session?.userId}:$slot:$tab"
    var unlocked by remember(scope) { mutableStateOf(false) }
    val locked = if (cloud) nuvio.profiles.any { it.profileIndex == slot && it.pinEnabled } && tab in shared.nuvioLockedTabs["${nuvio.session?.userId}:$slot"].orEmpty()
        else profile?.passwordHash != null && tab in profile?.lockedTabs.orEmpty()
    if (tab != null && locked && !unlocked) {
        Box(Modifier.fillMaxSize().harborPage().clickable {})
        AccountPinPrompt("Unlock ${AccountLockableTabs.firstOrNull { it.first == tab }?.second ?: tab}", { if (!unlocked) onCancel() }) { pin ->
            if (cloud) repository.accounts.verifyNuvioPin(slot, pin)
            else repository.unlockProfile(checkNotNull(profile).id, pin)
            unlocked = true
        }
    }
}

/** PC: profile-picker/editor-view.tsx SecurityView, TabsView, sharing/import and primary transfer. */
@Composable
internal fun LocalProfileAccess(repository: Repository, profile: Profile) {
    val profiles by repository.profiles.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val current = profiles.firstOrNull { it.id == profile.id } ?: return
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var oldPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var tabs by remember { mutableStateOf(false) }
    var import by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var transfer by remember { mutableStateOf(false) }
    var confirmShare by remember { mutableStateOf(false) }
    fun operation(block: suspend () -> Unit) { scope.launch {
        busy = true; error = null
        try { block() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) { error = e.message ?: "Could not save changes." }
        finally { busy = false }
    } }
    SettingsLabel("PIN protection")
    if (current.passwordHash != null) PinField("Current PIN", oldPin) { oldPin = it }
    PinField(if (current.passwordHash == null) "Set PIN" else "New PIN", pin) { pin = it }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HGhostButton(enabled = !busy && pin.length == 4, onClick = { operation {
            withContext(kotlinx.coroutines.Dispatchers.IO) { repository.setProfilePin(current.id, oldPin, pin) }
            oldPin = ""; pin = ""
        } }) { Text("Save PIN") }
        if (current.passwordHash != null) HLinkButton(enabled = !busy, onClick = { operation {
            withContext(kotlinx.coroutines.Dispatchers.IO) { repository.setProfilePin(current.id, oldPin, null) }; oldPin = ""
        } }) { Text("Remove PIN") }
    }
    HGhostButton(onClick = { tabs = !tabs }) { Text("Lock sidebar tabs (${current.lockedTabs.size})") }
    if (tabs) {
        Text("Locks only activate once a PIN is set.", color = HarborColors.InkMuted)
        AccountLockableTabs.forEach { (key, label) -> ToggleRow(label, "", key in current.lockedTabs) { enabled -> operation {
            val latest = repository.profiles.value.first { it.id == current.id }
            repository.saveProfile(latest.copy(lockedTabs = if (enabled) latest.lockedTabs + key else latest.lockedTabs - key))
        } } }
    }
    if (repository.accounts.isPrimary()) {
        if (current.id == shared.primaryProfileId) {
            RowText("Primary profile", "It manages profiles and can't be deleted. Hand primary to another profile to delete this one.")
            HGhostButton(onClick = { transfer = !transfer }) { Text("Transfer to another profile") }
            if (transfer) profiles.filter { it.id != current.id && it.kid == null }.forEach { target ->
                HLinkButton(onClick = { repository.transferPrimary(target.id); transfer = false }) { NameText(target.name) }
            }
        } else {
            SettingsLabel("Stremio account")
            ToggleRow("Share Stremio account", "Use the primary profile's account, addons, library and watch progress.", current.shareStremioWith != null) { enabled ->
                if (enabled) confirmShare = true else operation { repository.setStremioSharing(current.id, false) }
            }
            if (current.shareStremioWith == null) {
                HGhostButton(onClick = { import = !import }) { Text("Import from primary profile") }
                if (import) {
                    Text("Selected data replaces this profile's local data. Tracker imports include sign-ins.", color = HarborColors.InkMuted)
                    Text("Trakt needs its own sign-in on each device and profile.", color = HarborColors.InkMuted)
                    listOf("settings" to "Settings", "trackers" to "Trackers", "library" to "My Library", "progress" to "Watch progress").forEach { (key, label) ->
                        ToggleRow(label, "", key in selected) { selected = if (it) selected + key else selected - key }
                    }
                    HButton(enabled = !busy && selected.isNotEmpty(), onClick = { operation { repository.importProfileDomains(current.id, selected); import = false } }) { Text("Import selected") }
                }
            }
        }
    }
    error?.let { Text(it, color = Color(0xFFE5484D)) }
    if (confirmShare) AlertDialog(onDismissRequest = { confirmShare = false }, containerColor = HarborColors.Canvas,
        title = { Text("Share Stremio account?") }, text = { Text("This profile will use the primary profile's account and addon collection. Its separate sign-in stays saved on this device.") },
        confirmButton = { TextButton(onClick = { confirmShare = false; operation { repository.setStremioSharing(current.id, true) } }) { Text("Share account") } },
        dismissButton = { TextButton(onClick = { confirmShare = false }) { Text("Cancel") } })
}

/** PC: profile-picker/editor-view.tsx Use Trakt / AniList / Simkl avatar buttons. */
@Composable
internal fun TrackerAvatarButtons(repository: Repository, enabled: Boolean, onPick: (String) -> Unit) {
    val trackers by repository.trackers.collectAsState()
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun fetch(service: String, notFound: String, unreachable: String, block: suspend () -> String?) {
        if (!enabled || loading != null) return
        scope.launch {
            loading = service; error = null
            try {
                val url = block()
                if (url.isNullOrBlank()) error = notFound else onPick(url)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { error = unreachable }
            finally { loading = null }
        }
    }

    val trakt = trackers.trakt?.takeIf { !it.accessToken.isNullOrBlank() }
    val anilist = trackers.anilist?.takeIf { !it.accessToken.isNullOrBlank() }
    val simkl = trackers.simkl?.takeIf { !it.accessToken.isNullOrBlank() }

    if (trakt != null) {
        HGhostButton(enabled = enabled && loading == null, onClick = {
            fetch("trakt", "Couldn't find a Trakt avatar on your account.", "Couldn't reach Trakt.") {
                repository.withTrakt { Trakt.avatar(it) }
            }
        }) { Text(if (loading == "trakt") "Loading Trakt…" else "Use Trakt avatar") }
    }
    if (anilist != null) {
        HGhostButton(enabled = enabled && loading == null, onClick = {
            fetch("anilist", "Couldn't find an AniList avatar on your account.", "Couldn't reach AniList.") {
                AniList.avatar(anilist)
            }
        }) { Text(if (loading == "anilist") "Loading AniList…" else "Use AniList avatar") }
    }
    if (simkl != null) {
        HGhostButton(enabled = enabled && loading == null, onClick = {
            fetch("simkl", "Couldn't find a Simkl avatar on your account.", "Couldn't reach Simkl.") {
                Simkl.avatar(simkl)
            }
        }) { Text(if (loading == "simkl") "Loading Simkl…" else "Use Simkl avatar") }
    }
    error?.let { Text(it, color = Color(0xFFFDE68A).onPage, fontSize = 13.5.sp) }
}
