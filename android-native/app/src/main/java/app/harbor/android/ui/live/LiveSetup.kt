package app.harbor.android.ui.live

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.width
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LiveTv
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.VerticalAlignTop
import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.PlaylistForm
import app.harbor.android.data.iptv.PlaylistKind
import app.harbor.android.data.iptv.PlaylistSource
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.harbor.android.ui.theme.solid

/** A way to sign in, as playlist-empty.tsx lists them. */
internal enum class LiveKind(val kind: PlaylistKind, val label: String, val intro: String, val blurb: String, val icon: ImageVector, val defaultName: String) {
    M3u(PlaylistKind.M3u, "M3U playlist", "Add a playlist using its M3U URL.", "Direct .m3u or get.php URL with credentials baked in.", Icons.Outlined.Tv, "My playlist"),
    Xtream(PlaylistKind.Xtream, "Xtream codes", "Server URL plus username and password.", "Server URL plus username and password.", Icons.Outlined.Public, "Xtream provider"),
    Epg(PlaylistKind.Epg, "EPG / XMLTV only", "Add programme listings for your channels.", "Standalone guide source to attach to existing playlists.", Icons.Outlined.CalendarMonth, "EPG source"),
}

private val HTTP = Regex("^https?://\\S+", RegexOption.IGNORE_CASE)

/** Whether there's enough in the form to save (playlist-empty.tsx canSave). */
internal fun PlaylistForm.complete(): Boolean = when (kind) {
    PlaylistKind.M3u -> HTTP.containsMatchIn(url.trim())
    PlaylistKind.Xtream -> HTTP.containsMatchIn(server.trim()) && username.isNotBlank() && password.isNotBlank()
    PlaylistKind.Epg -> HTTP.containsMatchIn(epgUrl.trim())
}

internal fun PlaylistForm.named(): PlaylistForm =
    copy(name = name.trim().ifEmpty { I18n.tr(LiveKind.entries.first { it.kind == kind }.defaultName) })

/** Saves a new or changed playlist and opens it; a guide on its own joins the playlist that's open. */
internal fun saveSource(form: PlaylistForm, editing: PlaylistSource?) {
    val store = LiveTv.store
    if (editing != null) {
        store.edit(editing.id, form.named())
        // Guide data has no channels to open: the first playlist takes over.
        if (form.kind == PlaylistKind.Epg && editing.id == store.activeId.value) store.setActive(store.sources.value.firstOrNull { it.kind != PlaylistKind.Epg }?.id)
        if (editing.kind == PlaylistKind.Epg || editing.id == store.activeId.value) LiveTv.reopen()
    } else {
        val id = store.add(form.named())
        if (form.kind == PlaylistKind.Epg) LiveTv.reopen() else store.setActive(id)
    }
}

/** A playlist's link from the Add sheet; the name it was given. */
internal fun addPlaylist(url: String): String = PlaylistForm(kind = PlaylistKind.M3u, url = url).named().also { saveSource(it, null) }.name

internal fun removeSource(source: PlaylistSource) {
    val store = LiveTv.store
    val wasOpen = source.id == store.activeId.value
    store.remove(source.id)
    if (wasOpen || source.kind == PlaylistKind.Epg) LiveTv.reopen()
}

/** Live TV before there's a playlist: media-start-page.tsx, then playlist-empty.tsx's form. */
@Composable
internal fun LiveStart(topInset: Dp, onRadio: () -> Unit) {
    var form by rememberSaveable { mutableStateOf(false) }
    BackHandler(form) { form = false }
    Column(
        Modifier.fillMaxSize().harborPage().statusBarsPadding().padding(top = topInset).imePadding().verticalScroll(rememberScrollState())
            .padding(top = 24.dp, bottom = 40.dp + LocalBarInset.current, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            if (form) PlaylistFormPage { form = false } else Intro(onRadio) { form = true }
        }
    }
}

@Composable
private fun Intro(onRadio: () -> Unit, onSetup: () -> Unit) {
    Icon(painterResource(R.drawable.nav_live), null, tint = HarborColors.Ink, modifier = Modifier.size(34.dp))
    Text("Live TV", color = HarborColors.Ink, fontSize = 29.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, modifier = Modifier.padding(top = 18.dp))
    Text(
        "Connect your playlist or IPTV provider to watch channels and browse the programme guide.",
        color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp),
    )
    Row(
        Modifier.solid(RoundedCornerShape(10.dp), HarborColors.Solid).clickable(onClick = onSetup).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Connect a provider", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HarborColors.OnSolid, modifier = Modifier.size(18.dp))
    }
    Row(
        Modifier.padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)).clickable(onClick = onRadio).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.Radio, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        Text("Listen to the radio", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    Box(Modifier.padding(top = 38.dp, bottom = 26.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
    Text("Ways to get started", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        LiveKind.entries.forEach { k ->
            Row(horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { Icon(k.icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(k.label, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(k.intro, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 20.sp)
                }
            }
        }
    }
}

@Composable
private fun PlaylistFormPage(onBack: () -> Unit) {
    Row(
        Modifier.glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.EdgeSoft)
            .clickable(onClick = onBack).padding(start = 14.dp, end = 20.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
        Text("Back", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    Text("Connect your provider.", color = HarborColors.Ink, fontSize = 29.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, modifier = Modifier.padding(top = 28.dp))
    Text("Pick how you authenticate. Everything is stored locally.", color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp))
    PlaylistFields(null, "Save and continue", onBack) { saveSource(it, null) }
    Text(
        "Stored locally on this device. Credentials never leave your machine.",
        color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 18.dp),
    )
}

/** The three ways to sign in and the fields for the one picked; used to add and to edit. */
@Composable
private fun PlaylistFields(source: PlaylistSource?, submit: String, onCancel: () -> Unit, onSave: (PlaylistForm) -> Unit) {
    var kind by rememberSaveable(source?.id) { mutableStateOf(source?.kind ?: PlaylistKind.M3u) }
    // Not saved with the page's state, which Android may write to disk: sign-in details stay in memory until they're added.
    var form by remember(source?.id) {
        mutableStateOf(
            source?.let {
                PlaylistForm(
                    it.name, it.kind, if (it.kind == PlaylistKind.M3u) it.url else "", it.epgUrl ?: if (it.kind == PlaylistKind.Epg) it.url else "",
                    it.xtream?.server.orEmpty(), it.xtream?.username.orEmpty(), it.xtream?.password.orEmpty(),
                )
            } ?: PlaylistForm(),
        )
    }
    val now = form.copy(kind = kind)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LiveKind.entries.forEach { k ->
            val on = k.kind == kind
            Row(
                Modifier.fillMaxWidth().glass(RoundedCornerShape(10.dp), if (HarborGlass.on) (if (on) HarborColors.Raised else HarborColors.Elevated) else HarborColors.ElevatedSolid.copy(alpha = if (on) 1f else 0.3f))
                    .border(1.dp, if (on) HarborColors.Ink.copy(alpha = 0.4f) else if (HarborGlass.on) Color.Transparent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable { kind = k.kind }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(36.dp).then(
                    if (on) Modifier.solid(RoundedCornerShape(8.dp), HarborColors.Solid)
                    else Modifier.glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f)),
                ), contentAlignment = Alignment.Center) {
                    Icon(k.icon, null, tint = if (on) HarborColors.OnSolid else HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(k.label, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(k.blurb, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
                }
                Box(Modifier.size(16.dp).clip(CircleShape).border(if (on) 5.dp else 1.dp, if (on) HarborColors.Ink else HarborColors.InkSubtle, CircleShape))
            }
        }
    }
    Box(Modifier.padding(top = 24.dp, bottom = 20.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val uri = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
        val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false)
        Field("Display name", "Optional", form.name, I18n.tr(LiveKind.entries.first { it.kind == kind }.defaultName)) { form = form.copy(name = it) }
        when (kind) {
            PlaylistKind.M3u -> {
                Field("Playlist URL", null, form.url, "https://provider.com/playlist.m3u", uri) { form = form.copy(url = it) }
                Field("EPG URL", "Optional", form.epgUrl, "https://provider.com/epg.xml", uri) { form = form.copy(epgUrl = it) }
            }
            PlaylistKind.Xtream -> {
                Field("Server URL", null, form.server, "http://provider.com:8080", uri) { form = form.copy(server = it) }
                Field("Username", null, form.username, "", plain) { form = form.copy(username = it) }
                Field("Password", null, form.password, "", plain.copy(keyboardType = KeyboardType.Password), secret = true) { form = form.copy(password = it) }
            }
            PlaylistKind.Epg -> Field("EPG / XMLTV URL", null, form.epgUrl, "https://provider.com/epg.xml", uri) { form = form.copy(epgUrl = it) }
        }
    }
    Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val ok = now.complete()
        FormButton("Cancel", false, true, onCancel)
        FormButton(submit, true, ok) { onSave(now) }
    }
}

@Composable
internal fun FormButton(label: String, main: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).solid(RoundedCornerShape(10.dp), if (main) HarborColors.solid(if (enabled) 1f else 0.35f) else Color.Transparent)
            .border(1.dp, if (main) Color.Transparent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (main) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
internal fun Field(label: String, hint: String?, value: String, example: String, keys: KeyboardOptions = KeyboardOptions.Default, secret: Boolean = false, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            hint?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp) }
        }
        HTextField(
            value, onChange, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = keys,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            label = if (example.isEmpty()) null else ({ Text(example, color = HarborColors.InkSubtle.copy(alpha = 0.7f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }),
        )
    }
}

/** source-picker.tsx's menu, dropping from the playlist's own button. Adding one and changing one open in the middle of the screen. */
@Composable
internal fun SourcesMenu(open: Boolean, channels: Int?, onClose: () -> Unit) {
    val store = LiveTv.store
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlaylistSource?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSource?>(null) }
    // Nothing to choose from yet: straight to adding one.
    LaunchedEffect(open, sources.isEmpty()) { if (open && sources.isEmpty()) { adding = true; onClose() } }
    val width = minOf(360.dp, LocalConfiguration.current.screenWidthDp.dp - 32.dp)
    DropdownMenu(
        open && sources.isNotEmpty(), onClose, Modifier.width(width).padding(horizontal = 8.dp), offset = DpOffset(0.dp, 8.dp),
        shape = RoundedCornerShape(20.dp), containerColor = HarborColors.Elevated, border = BorderStroke(1.dp, HarborColors.EdgeSoft),
    ) {
        Text("Your playlists", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            sources.forEachIndexed { i, s ->
                val active = s.id == activeId
                MenuSourceRow(s, active, i, sources.size, channels.takeIf { active }, { if (s.kind != PlaylistKind.Epg) { store.setActive(s.id); onClose() } }, { onClose(); editing = s }, { onClose(); deleting = s })
            }
        }
        Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).clickable { onClose(); adding = true }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
            }
            Text("Add another playlist", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
    if (adding || editing != null) {
        val done = { adding = false; editing = null }
        Dialog(done, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier.padding(16.dp).imePadding().widthIn(max = 520.dp).fillMaxWidth().glassWindow(shape, HarborColors.Surface, HarborColors.EdgeSoft)
                    .verticalScroll(rememberScrollState()).padding(20.dp),
            ) {
                SheetTitle(if (editing != null) "Edit playlist" else if (sources.isEmpty()) "Add a playlist" else "Add another playlist")
                PlaylistFields(editing, if (editing != null) "Save" else "Add", done) { saveSource(it, editing); done() }
            }
        }
    }
    deleting?.let { RemoveQuestion(it, { deleting = null }) { removeSource(it) } }
}

@Composable
private fun MenuSourceRow(source: PlaylistSource, active: Boolean, index: Int, total: Int, channels: Int?, onPick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (active) HarborColors.Raised else Color.Transparent).clickable(onClick = onPick).padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (active) LiveRed.copy(alpha = 0.18f) else HarborColors.Ink.copy(alpha = 0.07f)), contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.LiveTv, null, tint = if (active) LiveRed else HarborColors.InkMuted, modifier = Modifier.size(18.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            NameText(source.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val kind = I18n.tr(LiveKind.entries.first { it.kind == source.kind }.label)
            NameText(if (channels != null) kind + " · " + trf("{n} channels", "n" to count(channels)) else kind, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (active) Icon(Icons.Rounded.Check, I18n.tr("Selected"), tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
        SourceMore(source, active, index, total, moves = true, onEdit, onDelete)
    }
}

/** Your playlists in Settings: the same playlists as in Live TV's own menu, on a page. */
@Composable
internal fun LivePlaylists(side: Dp, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = side, end = side, top = 16.dp, bottom = LocalBarInset.current + 28.dp),
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) { Playlists(onPicked = onOpen, onAdded = {}, onEmptied = {}) }
    }
}

/** Your playlists, with adding one and changing one in the same place. */
@Composable
private fun ColumnScope.Playlists(onPicked: () -> Unit, onAdded: () -> Unit, onEmptied: () -> Unit) {
    val store = LiveTv.store
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PlaylistSource?>(null) }
    var deleting by remember { mutableStateOf<PlaylistSource?>(null) }
    BackHandler(adding || editing != null) { adding = false; editing = null }
    if (adding || editing != null) {
        SheetTitle(if (editing != null) "Edit playlist" else if (sources.isEmpty()) "Add a playlist" else "Add another playlist")
        PlaylistFields(editing, if (editing != null) "Save" else "Add", { adding = false; editing = null }) {
            val was = editing
            saveSource(it, was)
            adding = false
            editing = null
            if (was == null) onAdded()
        }
        return
    }
    if (sources.isEmpty()) {
        app.harbor.android.ui.PluginsEmpty("No playlist yet", "Add a playlist to see its channels here.", "Add a playlist") { adding = true }
        return
    }
    SheetTitle("Your playlists")
    sources.forEachIndexed { i, s ->
        SourceRow(
            s, s.id == activeId, i, sources.size,
            onPick = { if (s.kind != PlaylistKind.Epg) { store.setActive(s.id); onPicked() } },
            onEdit = { editing = s }, onDelete = { deleting = s },
        )
    }
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { adding = true }.padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Add, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        Text("Add another playlist", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
    deleting?.let { s ->
        RemoveQuestion(s, { deleting = null }) { removeSource(s); if (sources.size <= 1) onEmptied() }
    }
}

@Composable
private fun RemoveQuestion(source: PlaylistSource, onClose: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose, containerColor = HarborColors.Elevated,
        title = { Text(trf("Remove playlist \"{name}\"?", "name" to source.name), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        confirmButton = { TextButton(onClick = { onClose(); onRemove() }) { Text("Remove", color = LiveRed) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = HarborColors.InkMuted) } },
    )
}

@Composable
internal fun ColumnScope.SheetTitle(title: String) {
    Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
}

@Composable
private fun SourceRow(source: PlaylistSource, active: Boolean, index: Int, total: Int, onPick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (active) HarborColors.Raised else Color.Transparent).clickable(onClick = onPick).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (active) LiveRed else HarborColors.InkSubtle.copy(alpha = 0.45f)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp)) {
            NameText(source.name, color = if (active) HarborColors.Ink else HarborColors.InkMuted, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(LiveKind.entries.first { it.kind == source.kind }.label, color = HarborColors.InkSubtle, fontSize = 12.sp)
        }
        if (total > 1) {
            IconButton(onClick = { LiveTv.store.move(source.id, -1) }, enabled = index > 0, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.KeyboardArrowUp, I18n.tr("Move up"), tint = if (index > 0) HarborColors.InkMuted else HarborColors.EdgeSoft)
            }
            IconButton(onClick = { LiveTv.store.move(source.id, 1) }, enabled = index < total - 1, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.KeyboardArrowDown, I18n.tr("Move down"), tint = if (index < total - 1) HarborColors.InkMuted else HarborColors.EdgeSoft)
            }
        }
        SourceMore(source, active, index, total, moves = false, onEdit, onDelete)
    }
}

/** What a playlist's three dots open. It [moves] up and down from here where its row has no arrows. */
@Composable
private fun SourceMore(source: PlaylistSource, active: Boolean, index: Int, total: Int, moves: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { writeM3u(it, LiveTv.lineup.value.channels) } }
                .onFailure { withContext(Dispatchers.Main) { app.harbor.android.i18n.I18n.toast(context, I18n.tr("Couldn't save the playlist"), android.widget.Toast.LENGTH_SHORT).show() } }
        }
    }
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreHoriz, trf("More for {name}", "name" to source.name), tint = HarborColors.InkMuted) }
        DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) {
            if (moves && index > 0) MenuRow(Icons.Rounded.KeyboardArrowUp, "Move up") { LiveTv.store.move(source.id, -1) }
            if (moves && index < total - 1) MenuRow(Icons.Rounded.KeyboardArrowDown, "Move down") { LiveTv.store.move(source.id, 1) }
            if (index > 0) MenuRow(Icons.Rounded.VerticalAlignTop, "Move to top") { menu = false; LiveTv.store.move(source.id, -index) }
            MenuRow(Icons.Rounded.Edit, "Edit") { menu = false; onEdit() }
            MenuRow(Icons.Rounded.ContentCopy, "Copy URL") {
                menu = false
                // The address can hold the sign-in: Android is told not to show it in its clipboard preview.
                val clip = ClipData.newPlainText("playlist", source.url)
                clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
            }
            if (active) MenuRow(Icons.Rounded.Download, "Export as .m3u") {
                menu = false
                runCatching { save.launch(source.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "playlist" } + ".m3u") }
            }
            MenuRow(Icons.Rounded.Delete, "Delete", LiveRed) { menu = false; onDelete() }
        }
    }
}

@Composable
internal fun MenuRow(icon: ImageVector, label: String, tint: Color = HarborColors.Ink, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = tint, fontSize = 14.sp) }, onClick = onClick,
        leadingIcon = { Icon(icon, null, tint = if (tint == HarborColors.Ink) HarborColors.InkMuted else tint, modifier = Modifier.size(18.dp)) },
    )
}

/** PC's m3u-export: each channel's #EXTINF line and its address. */
private fun writeM3u(out: java.io.Writer, channels: List<IptvChannel>) {
    fun attr(v: String) = v.replace('"', '\'').replace('\n', ' ')
    out.write("#EXTM3U\n")
    for (ch in channels) {
        if (ch.url.isBlank()) continue
        out.write("#EXTINF:-1")
        ch.tvgId?.let { out.write(" tvg-id=\"${attr(it)}\"") }
        ch.logo?.let { out.write(" tvg-logo=\"${attr(it)}\"") }
        ch.group?.let { out.write(" group-title=\"${attr(it)}\"") }
        out.write(",${ch.name.replace('\n', ' ')}\n${ch.url}\n")
    }
}
