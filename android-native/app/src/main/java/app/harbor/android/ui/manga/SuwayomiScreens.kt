package app.harbor.android.ui.manga

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AdultContent
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.suwayomi.ExtensionRepo
import app.harbor.android.data.manga.suwayomi.ProbeReason
import app.harbor.android.data.manga.suwayomi.ProbeResult
import app.harbor.android.data.manga.suwayomi.SuwayomiClient
import app.harbor.android.data.manga.suwayomi.SuwayomiExtension
import app.harbor.android.data.manga.suwayomi.SuwayomiServer
import app.harbor.android.data.manga.suwayomi.SuwayomiServers
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.SourceSet
import app.harbor.android.ui.live.Field
import app.harbor.android.ui.live.FormButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private val Red = Color(0xFFEF4444)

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
internal fun ServerSheet(edit: SuwayomiServer?, onClose: () -> Unit) {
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

/** A server's own extensions and stores beside the ones on this device, and why it can't be reached when it can't. */
internal class ServerSources(val set: SourceSet, val trouble: String?)

/** [onOpen] lists its manga. */
@Composable
internal fun serverSources(server: SuwayomiServer, onOpen: (String) -> Unit): ServerSources {
    val id = server.id
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(server) { SuwayomiServers.client(id) }
    var list by remember(server) { mutableStateOf<List<SuwayomiExtension>>(emptyList()) }
    // Null on a server too old to change its stores from here.
    var repos by remember(server) { mutableStateOf<List<ExtensionRepo>?>(emptyList()) }
    var loading by remember(server) { mutableStateOf(true) }
    var trouble by remember(server) { mutableStateOf<String?>(null) }
    var busy by remember(server) { mutableStateOf(emptySet<String>()) }
    suspend fun read(fresh: Boolean) {
        if (client == null) return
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
    val added by StoreAdded.collectAsState()
    LaunchedEffect(client, added) { read(fresh = false); if (trouble == null && list.isEmpty()) read(fresh = true) }
    suspend fun change(key: String, what: suspend (SuwayomiClient) -> Unit) {
        if (client == null) return
        busy = busy + key
        try {
            what(client)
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
    suspend fun install(item: GItem) = change(item.key) {
        if (list.any { e -> e.pkgName == item.key && e.installed }) it.updateExtension(item.key) else it.installExtension(item.key)
    }
    fun uninstall(key: String) { scope.launch { change(key) { it.uninstallExtension(key) } } }
    val name = SuwayomiServers.label(id) ?: server.name
    // The source of an extension bears its name; one with others of their own opens the server.
    fun open(extension: String) = onOpen(SuwayomiServers.sources.value[id]?.firstOrNull { it.name == extension }?.let { id + SuwayomiServers.SHELF + it.id } ?: id)
    val hidden = AdultContent.hidden
    val shown = remember(list, hidden) { list.filterNot { hidden && it.isNsfw } }
    val (installed, available) = remember(shown) {
        fun item(e: SuwayomiExtension) = GItem(
            e.pkgName, e.name, normLang(e.lang), e.versionName.orEmpty(), e.isNsfw, e.iconUrl, newVersion = if (e.installed && e.hasUpdate) I18n.tr("New version") else null,
            error = if (e.obsolete) "No longer offered by its store" else null,
        )
        shown.filter { it.installed }.map(::item) to shown.filterNot { it.installed || it.obsolete }.map(::item)
    }
    val stores = remember(shown, repos, name) {
        repos?.map { repo ->
            val its = shown.filter { it.repo == repo.indexUrl }
            StoreInfo(repo.indexUrl, repo.name, its.size, false, its.count { it.installed }, removeNote = "What you installed from it stays on your server.", kind = name, key = id + repo.indexUrl)
        } ?: listOf(StoreInfo(server.baseUrl, I18n.tr("Your server's own list"), shown.size, false, shown.count { it.installed }, removeNote = "This server's stores can only be changed on the server itself.", kind = name, key = id))
    }
    return ServerSources(SourceSet(
        "suwayomi:$id", name, installed, available, busy, loading = loading, missed = if (trouble != null) listOf(server.name) else emptyList(),
        // One that can't be reached has no stores to show.
        stores = if (trouble != null && list.isEmpty()) emptyList() else stores,
        install = ::install, refresh = { read(fresh = true) }, open = { open(it.name) }, remove = { uninstall(it.key) },
        details = { e ->
            ExtensionDetails(
                name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, error = e.error, newVersion = e.newVersion, onOpen = { open(e.name) },
                onUpdate = { scope.launch { install(e) } }, onUninstall = { uninstall(e.key) },
            )
        },
        removeStore = { url -> if (repos != null) change(url) { it.removeExtensionRepo(url); repos = it.extensionRepos() } },
        kept = I18n.tr("On your server") + " \u00b7 \u2068${server.name}\u2069", keptIcon = Icons.Rounded.Dns,
    ), trouble)
}

/** Counts the stores added to a server, whose list is then read again. */
private val StoreAdded = MutableStateFlow(0)

/** Has server [id] add the store at [link]; the server reads it, not this device. */
internal suspend fun addServerStore(id: String, link: String): Result<String> {
    val client = SuwayomiServers.client(id) ?: return Result.failure(Exception("Your server couldn't add that store."))
    return try {
        client.addExtensionRepo(link)
        runCatching { client.extensions(true) }
        StoreAdded.value++
        Result.success(storeName(link))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(Exception(said(e) ?: "Your server couldn't add that store."))
    }
}
