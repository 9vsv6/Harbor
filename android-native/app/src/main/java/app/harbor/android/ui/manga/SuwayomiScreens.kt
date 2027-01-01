package app.harbor.android.ui.manga

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AdultContent
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.suwayomi.ExtensionRepo
import app.harbor.android.data.manga.suwayomi.ProbeReason
import app.harbor.android.data.manga.suwayomi.ProbeResult
import app.harbor.android.data.manga.suwayomi.SuwayomiExtension
import app.harbor.android.data.manga.suwayomi.SuwayomiServer
import app.harbor.android.data.manga.suwayomi.SuwayomiServers
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.ExtensionsTab
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.SourceSet
import app.harbor.android.ui.SubHeader
import app.harbor.android.ui.live.Field
import app.harbor.android.ui.live.FormButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val Red = Color(0xFFEF4444)

/** Your Suwayomi servers beside your folders and sites, and the way to add one (PC servers-section.tsx). */
@Composable
internal fun SuwayomiCard(onServer: (String) -> Unit) {
    val servers by SuwayomiServers.servers.collectAsState()
    var form by remember { mutableStateOf<SuwayomiServer?>(null) }
    var adding by remember { mutableStateOf(false) }
    LocalCard(Icons.Rounded.Dns, "Suwayomi server", "Your self-hosted library: its extensions, chapters and reading progress.") {
        servers.forEach { server -> ServerRow(server, { onServer(server.id) }, { form = server }) { SuwayomiServers.remove(server.id) } }
        Pill("Connect a server", true, { adding = true })
    }
    if (adding) ServerSheet(null) { adding = false }
    form?.let { ServerSheet(it) { form = null } }
}

@Composable
private fun ServerRow(server: SuwayomiServer, onOpen: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        NameText(server.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val address = server.baseUrl.substringAfter("://")
        if (address != server.name) NameText(address, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text("Extensions and stores", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
    }
    Icon(Icons.Rounded.Edit, "Edit", tint = HarborColors.InkMuted, modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onEdit).padding(12.dp))
    Icon(Icons.Rounded.Delete, "Remove", tint = HarborColors.InkMuted, modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onRemove).padding(12.dp))
}

private fun why(reason: ProbeReason?) = when (reason) {
    ProbeReason.Auth -> "Wrong username or password"
    ProbeReason.NotFound -> "No Suwayomi server at this address"
    ProbeReason.Unsupported -> "This server responded but is not supported"
    else -> "Could not reach this server"
}

/** An address that means the device it's typed on, as a server shows on the computer it runs on. */
internal fun thisDevice(address: String): Boolean =
    Regex("^(?:https?://)?(?:[^/@]*@)?(?:127(?:\\.\\d+){3}|localhost|0\\.0\\.0\\.0|\\[::1?])(?:[:/].*)?$", RegexOption.IGNORE_CASE).matches(address.trim())

private const val THIS_DEVICE = "This address means this device. Use your computer's address on your Wi-Fi, like 192.168.1.10:4567"

/** What the server itself said; not the client's own codes. */
private fun said(e: Exception) = e.message?.takeIf { it.isNotBlank() && !it.startsWith("suwayomi_") }

/** The server's address and sign-in. Save tries it first; one that doesn't answer now can be kept all the same. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerSheet(edit: SuwayomiServer?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(edit?.name.orEmpty()) }
    var address by remember { mutableStateOf(edit?.baseUrl ?: "http://") }
    var username by remember { mutableStateOf(edit?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ProbeResult?>(null) }
    var wrong by remember { mutableStateOf(false) }
    fun changed(set: () -> Unit) { if (!busy) { set(); result = null; wrong = false } }
    fun keep() {
        SuwayomiServers.save(name, address, username, password, edit?.id)?.let {
            I18n.toast(context, if (edit == null) "Added ${it.name}" else "Saved", Toast.LENGTH_SHORT).show()
            onClose()
        }
    }
    fun test(thenSave: Boolean) {
        val client = SuwayomiServers.clientFor(address, username, password, edit?.id) ?: run { wrong = true; return }
        busy = true
        result = null
        scope.launch {
            val answer = try { client.testConnection() } catch (e: CancellationException) { throw e } catch (_: Exception) { ProbeResult(false, null, null, ProbeReason.Unreachable) }
            busy = false
            result = answer
            if (thenSave && answer.ok) keep()
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (edit == null) "Connect a Suwayomi server" else "Edit server", color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Field("Address", null, address, "http://192.168.1.10:4567", KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)) { changed { address = it } }
            Field("Name", "Optional", name, "") { changed { name = it } }
            Field("Username", "Only if your server asks for one", username, "", KeyboardOptions(autoCorrectEnabled = false)) { changed { username = it } }
            if (username.isNotBlank()) Field("Password", if (edit != null && SuwayomiServers.hasPassword(edit.id)) "Leave empty to keep the saved one" else null, password, "", KeyboardOptions(keyboardType = KeyboardType.Password), secret = true) { changed { password = it } }
            if (wrong) Text("Enter a valid http(s):// server address", color = Red, fontSize = 13.sp)
            result?.let { r ->
                if (r.ok) Text(I18n.tr("Connected to {name}").replace("{name}", listOfNotNull(r.name ?: "Suwayomi", r.version).joinToString(" · ")), color = HarborColors.Accent, fontSize = 13.sp)
                else Text(if (r.reason == ProbeReason.Auth && username.isBlank()) "This server needs a username and password" else if (r.reason != ProbeReason.Auth && thisDevice(address)) THIS_DEVICE else why(r.reason), color = Red, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                FormButton("Test connection", false, !busy) { test(thenSave = false) }
                val unreachable = result?.ok == false
                FormButton(if (unreachable) "Save anyway" else "Save", true, !busy) { if (unreachable) keep() else test(thenSave = true) }
            }
        }
    }
}

/** A server's own extensions and stores, laid out as the ones on this device. [onOpen] lists its manga. */
@Composable
internal fun SuwayomiServerPage(id: String, side: Dp, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val servers by SuwayomiServers.servers.collectAsState()
    val server = servers.firstOrNull { it.id == id }
    LaunchedEffect(server == null) { if (server == null) onBack() }
    if (server == null) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(server) { SuwayomiServers.client(id) } ?: return
    var sub by rememberSaveable { mutableStateOf("") }
    var list by remember(server) { mutableStateOf<List<SuwayomiExtension>>(emptyList()) }
    // Null on a server too old to change its stores from here.
    var repos by remember(server) { mutableStateOf<List<ExtensionRepo>?>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(emptySet<String>()) }
    var addStore by remember { mutableStateOf(false) }
    suspend fun read(fresh: Boolean) {
        loading = true
        try {
            // Shown together: what comes in above a list that's already there is scrolled out of sight.
            val extensions = client.extensions(fresh)
            repos = client.extensionRepos()
            list = extensions
            trouble = null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            trouble = why(client.testConnection().reason)
        } finally {
            loading = false
        }
    }
    LaunchedEffect(client) { read(fresh = false); if (trouble == null && list.isEmpty()) read(fresh = true) }
    suspend fun change(key: String, what: suspend () -> Unit) {
        busy = busy + key
        try {
            what()
            list = client.extensions(false)
            MangaSources.bump()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            I18n.toast(context, said(e) ?: "Your server couldn't do that.", Toast.LENGTH_LONG).show()
        } finally {
            busy = busy - key
        }
    }
    val shown = list.filterNot { AdultContent.hidden && it.isNsfw }
    fun item(e: SuwayomiExtension) = GItem(
        e.pkgName, e.name, normLang(e.lang), e.versionName.orEmpty(), e.isNsfw, e.iconUrl, newVersion = if (e.installed && e.hasUpdate) I18n.tr("New version") else null,
        error = if (e.obsolete) "No longer offered by its store" else null,
    )
    fun uninstall(key: String) { scope.launch { change(key) { client.uninstallExtension(key) } } }
    suspend fun install(item: GItem) = change(item.key) {
        if (list.any { it.pkgName == item.key && it.installed }) client.updateExtension(item.key) else client.installExtension(item.key)
    }
    val stores = repos?.map { StoreInfo(it.indexUrl, it.name, shown.count { e -> e.repo == it.indexUrl }, false, shown.count { e -> e.repo == it.indexUrl && e.installed }, removeNote = "What you installed from it stays on your server.") }
        ?: listOf(StoreInfo(server.baseUrl, I18n.tr("Your server's own list"), shown.size, false, shown.count { it.installed }, removeNote = "This server's stores can only be changed on the server itself."))
    val set = SourceSet(
        "suwayomi", "Suwayomi", shown.filter { it.installed }.map(::item), shown.filterNot { it.installed || it.obsolete }.map(::item), busy, loading = loading, stores = stores,
        install = ::install, refresh = { read(fresh = true) }, open = { onOpen(id) }, remove = { uninstall(it.key) },
        details = { e ->
            ExtensionDetails(
                name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, error = e.error, newVersion = e.newVersion, onOpen = { onOpen(id) },
                onUpdate = { scope.launch { install(e) } }, onUninstall = { uninstall(e.key) },
            )
        },
        removeStore = { url -> if (repos != null) change(url) { client.removeExtensionRepo(url); repos = client.extensionRepos() } },
        kept = "Kept on your server", keptIcon = Icons.Rounded.Dns,
    )
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        if (sub.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SubHeader(server.name, side, onBack) }
                Pill("Read its manga", true, { onOpen(id) }, Modifier.statusBarsPadding().padding(end = side))
            }
            trouble?.let { Text(it, color = Red, fontSize = 13.5.sp, modifier = Modifier.padding(start = side, end = side, bottom = 10.dp)) }
        }
        ExtensionsTab(listOf(set), side, sub, { sub = it }, { if (repos != null) addStore = true }, startLang = "any")
    }
    if (addStore) AddStoreSheet({ addStore = false }) { link ->
        client.addExtensionRepo(link)
        read(fresh = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddStoreSheet(onClose: () -> Unit, add: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = { if (!busy) onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Add store", color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Field("Store link", "Your server reads it, not this device", link, "https://…", KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)) { if (!busy) { link = it; error = null } }
            error?.let { Text(it, color = Red, fontSize = 13.sp, lineHeight = 18.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                FormButton("Cancel", false, !busy, onClick = onClose)
                FormButton("Add", true, !busy && link.isNotBlank()) {
                    busy = true
                    scope.launch {
                        try { add(link); onClose() } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = said(e) ?: "Your server couldn't add that store." }
                        busy = false
                    }
                }
            }
        }
    }
}
