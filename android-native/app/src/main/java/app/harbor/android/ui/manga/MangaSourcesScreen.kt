// Mirrors PC src/views/manga/manga-sources-panel.tsx, suwayomi/extensions-manager.tsx,
// suwayomi/extension-repos.tsx, extensions-section.tsx, extensions/mangayomi-import.tsx,
// custom-source.tsx, and local-tutorial.tsx.
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.rounded.Link
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import app.harbor.android.data.manga.MangaCatalogs
import app.harbor.android.data.manga.MangaPluginStore
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.isNewerVersion
import app.harbor.android.data.manga.newestById
import app.harbor.android.data.manga.parseHtmlSourceConfig
import app.harbor.android.data.manga.tachiyomi.TachiyomiInstaller
import app.harbor.android.data.manga.tachiyomi.TachiyomiLoader
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.withAdultContent
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Clickable, with a remote's ring in the control's own [shape]. The app's usual ring is a rectangle: cut
 * to a circle only slivers of it were left, and it lost its corners on rounded rows. Touch is unchanged.
 */
@Composable
internal fun Modifier.ringClickable(shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit): Modifier {
    if (!app.harbor.android.perf.Perf.isTv) return clickable(onClick = onClick)
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.background(HarborColors.Tint.copy(alpha = 0.16f), shape).border(2.dp, HarborColors.Ink, shape) else Modifier)
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** A round icon button; on TV it turns white with a dark icon while the remote is on it. */
@Composable
internal fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
    RoundIcon(icon, label, 38.dp, 19.dp, plain = false, onClick)

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: androidx.compose.ui.unit.Dp, iconSize: androidx.compose.ui.unit.Dp, plain: Boolean, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tv = app.harbor.android.perf.Perf.isTv
    val focused = source.collectIsFocusedAsState().value && tv
    Box(
        Modifier.size(size).clip(CircleShape)
            .then(if (focused) Modifier.background(HarborColors.Ink) else if (plain) Modifier else Modifier.background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CircleShape))
            .clickable(source, if (tv) null else androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (focused) HarborColors.Canvas else HarborColors.Ink, modifier = Modifier.size(iconSize)) }
}

/** The search across the top, as Harbor's own search bar looks: filters the list as you type. */
@Composable
internal fun ExtensionSearchBar(query: String, onQuery: (String) -> Unit, hint: String = "Search extensions...", onClose: () -> Unit) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(28.dp)).background(lerp(HarborColors.Surface, HarborColors.Elevated, 0.78f).copy(alpha = 0.949f)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(28.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(hint, color = HarborColors.InkSubtle, fontSize = 17.sp, maxLines = 1)
            val typing = app.harbor.android.ui.rememberTvTyping(atOnce = true)
            androidx.compose.foundation.text.BasicTextField(
                query, onQuery, singleLine = true, readOnly = !typing.active,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 17.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(HarborColors.Accent),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { typing.done() }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).then(typing.modifier),
            )
        }
        Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted,
            modifier = Modifier.size(32.dp).clip(CircleShape).background(HarborColors.Elevated).ringClickable(CircleShape, onClose).padding(7.dp))
    }
}

@Composable
private fun StoreTag(text: String, color: Color) = Text(
    text, color = color, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.13f)).padding(horizontal = 7.dp, vertical = 2.dp),
)

@Composable
private fun StoreAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
    RoundIcon(icon, label, 40.dp, 20.dp, plain = true, onClick)

/** A store's web page: its GitHub project for a raw.githubusercontent address, else the address itself. */
private fun storeWebsite(base: String): String {
    val m = Regex("^https?://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)").find(base)
    return if (m != null) "https://github.com/${m.groupValues[1]}/${m.groupValues[2]}" else base
}

/** A language's own name ("العربية", "Español"), as Mihon heads its groups; "all" is Multi. */
private fun languageName(code: String): String {
    if (code == "all" || code.isBlank()) return "Multi"
    val locale = java.util.Locale.forLanguageTag(code.replace('_', '-'))
    return locale.getDisplayName(locale).takeIf { it.isNotBlank() && !it.equals(code, true) }
        ?.replaceFirstChar { it.titlecase(locale) } ?: code.uppercase()
}

@Composable
private fun ExtensionHeader(title: String, action: String? = null, lang: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        lang?.let { LanguageMark(it) }
        Text(title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        action?.let {
            Text(it, color = HarborColors.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Accent).ringClickable(RoundedCornerShape(50), onAction).padding(horizontal = 14.dp, vertical = 7.dp))
        }
    }
}

/** One extension, as Mihon lists it: its icon, name, version and language, and its button. */
@Composable
private fun ExtensionRow(
    name: String,
    pkg: String,
    iconUrl: String?,
    detail: String,
    nsfw: Boolean,
    error: String?,
    busy: Boolean,
    button: String?,
    onButton: () -> Unit,
    menu: List<Pair<String, () -> Unit>>?,
    onClick: (() -> Unit)? = null,
    /** How far its download is, when that's known. */
    progress: Float? = null,
    /** Opens its sheet, on a phone or tablet; a remote keeps the menu. */
    onDetails: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    // An installed extension's own icon; else the repository's.
    val appIcon = remember(pkg) { runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull() }
    var menuOpen by remember { mutableStateOf(false) }
    // With a remote the row is one stop: OK installs it, or opens its menu with Update at the top.
    val tv = app.harbor.android.perf.Perf.isTv
    val act = button?.takeIf { !busy }
    val press: (() -> Unit)? = if (!tv) onClick else if (menu != null) ({ menuOpen = true }) else if (act != null) onButton else null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface)
            .then(if (press != null) Modifier.ringClickable(RoundedCornerShape(12.dp), press) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExtensionIcon(appIcon ?: iconUrl, 42.dp)
        Column(Modifier.weight(1f)) {
            NameText(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(detail, color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (nsfw) NsfwTag()
            }
            error?.let { Text(it, color = Color(0xFFEF4444), fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (menu != null) Box {
            Icon(Icons.Rounded.Settings, "Extension settings", tint = HarborColors.InkMuted,
                modifier = Modifier.size(36.dp).clip(CircleShape).then(if (tv) Modifier else Modifier.clickable { if (onDetails != null) onDetails() else menuOpen = true }).padding(8.dp))
            androidx.compose.material3.DropdownMenu(menuOpen, { menuOpen = false }, containerColor = HarborColors.Elevated) {
                (if (tv && act != null) listOf(act to onButton) + menu else menu).forEach { (label, action) ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(label, color = if (label == "Uninstall") Color(0xFFEF4444) else HarborColors.Ink) },
                        onClick = { menuOpen = false; action() },
                    )
                }
            }
        }
        when {
            busy && progress != null && progress > 0f -> CircularProgressIndicator({ progress }, color = HarborColors.Accent, trackColor = HarborColors.Raised, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
            busy -> CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            button != null -> Text(button, color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, HarborColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .then(if (tv) Modifier else Modifier.clickable(onClick = onButton)).padding(horizontal = 14.dp, vertical = 7.dp))
        }
    }
}

/** What was read from a source's old address, or with its old settings, is asked for again. */
internal fun siteChanged() {
    app.harbor.android.data.manga.MangaApi.clearCache()
    MangaSources.bump()
}

/** Reads the stores again; a wheel in its place while it does. */
@Composable
internal fun RefreshIcon(loading: Boolean, onRefresh: () -> Unit) {
    if (loading) Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp)) }
    else HeaderIcon(Icons.Rounded.Refresh, "Refresh", onRefresh)
}

/** Above the list when a store couldn't be read: what it had last time is still listed. */
@Composable
internal fun StoreTrouble(names: String) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).padding(horizontal = 14.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(Icons.Rounded.CloudOff, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
    Text(app.harbor.android.i18n.I18n.with("Couldn't reach {name}. Showing what it had last time.", names), color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
}

/** Pages in Manga with their own buttons in the top corner, where a tablet's search bar would cover them. */
object MangaChrome {
    var ownHeader by mutableIntStateOf(0)
}

/** One store on the Stores page. */
internal class StoreInfo(
    val url: String, val name: String, val total: Int, val nsfw: Boolean, val installed: Int, val note: String? = null,
    /** What removing it does to what came from it. */
    val removeNote: String? = null,
    /** What kind of store it is, where several are listed together. */
    val kind: String? = null,
)

/** A store with no name of its own: its site and folder ("keiyoushi/extensions"). */
internal fun storeName(url: String): String = runCatching {
    val u = java.net.URI(url.trim())
    val parts = u.path.trim('/').split('/').filter { it.isNotBlank() }
    if (u.host?.contains("githubusercontent") == true && parts.size >= 2) "${parts[0]}/${parts[1]}"
    else (u.host ?: url).removePrefix("www.")
}.getOrDefault(url)

/** Mihon's "Extension stores": each store with its counts, website, copy and remove; Add at the bottom. */
@Composable
internal fun ExtensionStoresScreen(
    barInset: androidx.compose.ui.unit.Dp,
    stores: List<StoreInfo>,
    onRemove: suspend (StoreInfo) -> Unit,
    /** Adds the link typed on a TV; phones and tablets have the Add sheet of SourcesHub.kt ([onAddPressed]). */
    onAdd: suspend (String) -> Result<String> = { Result.failure(IllegalStateException()) },
    onAddPressed: () -> Unit = {},
    /** More a store's own menu offers, beside its website, link and remove. */
    more: ((StoreInfo) -> List<Pair<String, () -> Unit>>)? = null,
    title: String = "Extension stores",
    side: androidx.compose.ui.unit.Dp = 16.dp,
    /** What its stores hold, as counted under each. */
    items: String = "extensions",
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<StoreInfo?>(null) }
    val tv = app.harbor.android.perf.Perf.isTv
    val addFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // A remote starts on Add, and lands there again when the store it was on is gone.
    LaunchedEffect(stores.size) { if (tv) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; runCatching { addFocus.requestFocus() } } }
    Box(Modifier.fillMaxSize().harborPage()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = side, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HeaderIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                Column(Modifier.weight(1f)) {
                    Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (stores.isNotEmpty()) Text(if (stores.size == 1) "1 store" else "${stores.size} stores", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                }
                // A TV keeps the big Add button in the corner, where a remote starts.
                if (!tv) Row(
                    Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(HarborColors.Ink).ringClickable(RoundedCornerShape(50), onAddPressed).padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, tint = HarborColors.Canvas, modifier = Modifier.size(18.dp))
                    Text("Add store", color = HarborColors.Canvas, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = barInset + 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (stores.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(56.dp).clip(CircleShape).background(HarborColors.Surface), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Storefront, null, tint = HarborColors.InkMuted, modifier = Modifier.size(26.dp))
                        }
                        Text("No stores yet", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Add a store's link to see the $items it offers.", color = HarborColors.InkMuted, fontSize = 13.5.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                items(stores, key = { "${it.kind}${it.url}" }) { store ->
                    StoreRow(store, items, more?.invoke(store).orEmpty()) { removing = store }
                }
            }
        }
        if (tv) Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = barInset + 20.dp)
                .focusRequester(addFocus).clip(RoundedCornerShape(50)).background(HarborColors.Accent).ringClickable(RoundedCornerShape(50)) { adding = true }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Add, null, tint = HarborColors.OnAccent, modifier = Modifier.size(20.dp))
            Text("Add", color = HarborColors.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    if (adding && tv) {
        var link by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!busy) adding = false },
            containerColor = HarborColors.Elevated,
            title = { Text("Add store", color = HarborColors.Ink) },
            text = {
                val typing = app.harbor.android.ui.rememberTvTyping()
                OutlinedTextField(link, { link = it }, singleLine = true, readOnly = !typing.active, placeholder = { Text("Store link", fontSize = 13.sp) },
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { typing.done() }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().then(typing.modifier))
            },
            confirmButton = {
                StoreDialogButton(enabled = !busy && link.isNotBlank(), onClick = {
                    busy = true
                    scope.launch {
                        onAdd(link)
                            .onSuccess { app.harbor.android.i18n.I18n.toast(context, "Added $it", Toast.LENGTH_SHORT).show(); adding = false }
                            .onFailure { app.harbor.android.i18n.I18n.toast(context, it.message ?: "Couldn't add that store", Toast.LENGTH_LONG).show() }
                        busy = false
                    }
                }) { if (busy) CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp)) else Text("Add", color = HarborColors.Accent) }
            },
            dismissButton = { StoreDialogButton(onClick = { adding = false }, enabled = !busy) { Text("Cancel", color = HarborColors.InkMuted) } },
        )
    }
    removing?.let { store ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = HarborColors.Elevated,
            title = { Text("Remove ${store.name}?", color = HarborColors.Ink) },
            text = { Text(store.removeNote.orEmpty(), color = HarborColors.InkMuted) },
            confirmButton = {
                StoreDialogButton(onClick = { scope.launch { onRemove(store) }; removing = null }) { Text("Remove", color = Color(0xFFEF4444)) }
            },
            dismissButton = { StoreDialogButton(onClick = { removing = null }) { Text("Cancel", color = HarborColors.InkMuted) } },
        )
    }
}

/** One store: its name in full, what it holds, and a menu with the rest. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StoreRow(store: StoreInfo, items: String, more: List<Pair<String, () -> Unit>>, onRemove: () -> Unit) {
    val context = LocalContext.current
    val tv = app.harbor.android.perf.Perf.isTv
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .then(if (tv) Modifier else Modifier.clickable { open = true })
            .padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Storefront, null, tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            NameText(store.name, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (store.total > 0) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                store.kind?.let { StoreTag(it, HarborColors.InkMuted) }
                StoreTag("\u2068${app.harbor.android.i18n.I18n.tr("${"%,d".format(store.total)} $items")}\u2069", HarborColors.InkMuted)
                if (store.installed > 0) StoreTag("\u2068${app.harbor.android.i18n.I18n.tr("${store.installed} installed")}\u2069", HarborColors.Accent)
                if (store.nsfw) StoreTag("NSFW", Color(0xFFEF4444))
            }
            store.note?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.sp) }
        }
        // A TV has no browser to open it in, and nowhere to paste a link.
        if (tv) StoreAction(Icons.Rounded.Delete, "Remove store", onRemove)
        if (!tv) StoreAction(Icons.Rounded.MoreVert, "More") { open = true }
        else if (more.isNotEmpty()) Box {
            StoreAction(Icons.Rounded.MoreVert, "More") { open = true }
            androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = HarborColors.Elevated) {
                more.forEach { (label, action) ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(label, color = HarborColors.Ink) }, onClick = { open = false; action() })
                }
            }
        }
    }
    if (open && !tv) StoreSheet(
        store, items, more,
        onWebsite = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(storeWebsite(store.url.substringBeforeLast('/'))))) } },
        onCopy = {
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText(store.name, store.url))
            app.harbor.android.i18n.I18n.toast(context, "Link copied", Toast.LENGTH_SHORT).show()
        },
        onRemove = onRemove,
    ) { open = false }
}

/** A dialog's button, ringed while a remote is on it: Material's own tint is too faint across a room. */
@Composable
private fun StoreDialogButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    androidx.compose.material3.TextButton(
        onClick, enabled = enabled,
        border = if (focused && app.harbor.android.perf.Perf.isTv) androidx.compose.foundation.BorderStroke(2.dp, HarborColors.Ink) else null,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
    ) { content() }
}

/** An extension in the Harbor-plugin and Mangayomi lists. [newVersion] is set when its store has a newer one. */
internal class GItem(
    val key: String, val name: String, val lang: String, val version: String, val nsfw: Boolean, val iconUrl: String?,
    val newVersion: String? = null, val enabled: Boolean = true, val error: String? = null,
    /** False for one its store has turned off: listed, but without Install. */
    val installable: Boolean = true,
    /** The store it came from, and the site it reads. */
    val store: String? = null, val site: String? = null,
    /** The sites of one with several sources: each one's name, language and address. */
    val sites: List<Triple<String, String, String>> = emptyList(),
    /** What its store says it is. */
    val about: String? = null,
    /** Its Android package, for one that is an app. */
    val pkg: String? = null,
    /** What it is, when that isn't its kind's own name ("Local folder"), and an icon for one without a picture. */
    val kind: String? = null, val glyph: androidx.compose.ui.graphics.vector.ImageVector? = null,
)

/** Plugins count their versions 1, 2, 3…: a bare "52" beside a name says nothing. */
private fun versionLabel(version: String) = if (version.isNotEmpty() && version.all { it.isDigit() }) "v$version" else version

/** "3 → 4", kept left to right: in Arabic the line turned it into "4 → 3". */
private fun versionChange(from: String, to: String) = "\u2066$from \u2192 $to\u2069"

/** One code per language: "EN" is "en", and "multi" or none is Multi ("all"). */
internal fun normLang(code: String?): String = code.orEmpty().trim().lowercase().let { if (it.isEmpty() || it == "multi") "all" else it }

internal fun languageChoices(langs: List<String>) = listOf("any" to "All languages") + langs.map { it to languageName(it) }

internal class NsfwFilter(val value: Boolean, val turn: (Boolean) -> Unit)

/**
 * Whether NSFW extensions are listed, kept for every tab: off until you turn it on. While "Hide adult
 * content" is on in Settings it stays off, and turning it on asks for your age and turns that off too.
 */
@Composable
internal fun rememberNsfw(): NsfwFilter {
    val context = LocalContext.current
    val repository = (context.applicationContext as app.harbor.android.HarborApp).repository
    val hidden = repository.settings.collectAsState().value.adultContent == app.harbor.android.data.AdultContent.HIDE
    var asking by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("manga-extensions", android.content.Context.MODE_PRIVATE) }
    val state = remember { mutableStateOf(prefs.getBoolean("nsfw", false)) }
    LaunchedEffect(state.value) { if (prefs.getBoolean("nsfw", false) != state.value) prefs.edit().putBoolean("nsfw", state.value).apply() }
    if (asking) app.harbor.android.ui.AgeDialog(onDismiss = { asking = false }) {
        asking = false
        repository.updateSettings { it.withAdultContent(true) }
        state.value = true
    }
    return NsfwFilter(state.value && !hidden) { on -> if (on && hidden) asking = true else state.value = on }
}

/** The Mihon-style list for Harbor plugins and Mangayomi sources: Installed (updates first), then the rest by language. */
@Composable
internal fun GenericExtensionsList(
    barInset: androidx.compose.ui.unit.Dp,
    search: String,
    hasStores: Boolean,
    loading: Boolean,
    installed: List<GItem>,
    available: List<GItem>,
    busyKeys: Set<String>,
    onInstall: (GItem) -> Unit,
    onUpdateAll: (List<GItem>) -> Unit,
    onOpen: (GItem) -> Unit,
    onToggle: (GItem) -> Unit,
    onUninstall: (GItem) -> Unit,
    /** Without its filters, the list shows everything in every language. */
    filters: Boolean = true,
    /** The language shown at first. */
    startLang: String = if (filters) "all" else "any",
    /** More rows in an installed one's menu. */
    moreMenu: (GItem) -> List<Pair<String, () -> Unit>> = { emptyList() },
    /** An installed one's own settings, when it can have any. */
    settings: (GItem) -> SettingsSource? = { null },
    onSiteChanged: () -> Unit = {},
    /** Above the filters: notices about the whole list. */
    top: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {},
) {
    var langFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(startLang) }
    val nsfw = rememberNsfw()
    val hideNsfw = filters && !nsfw.value
    var show by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("all") }
    val myLangs = remember { setOf(java.util.Locale.getDefault().language, "en", "all", "multi") }
    val q = search.trim().lowercase()
    val installedKeys = remember(installed) { installed.map { it.key }.toSet() }
    val langs = remember(available, installed) { (available + installed).map { it.lang }.distinct().sortedWith(compareBy({ it != "all" }, { languageName(it) })) }
    val inst = if (show == "available") emptyList() else installed
        .filter { !(hideNsfw && it.nsfw) && (q.isEmpty() || it.name.lowercase().contains(q)) }
        .sortedWith(compareBy({ it.newVersion == null }, { it.name.lowercase() }))
    val updates = inst.filter { it.newVersion != null }
    val groups = if (show == "installed") emptyList() else available
        .filter { a ->
            a.key !in installedKeys && !(hideNsfw && a.nsfw) && (
                if (q.isNotEmpty()) a.name.lowercase().contains(q) || a.lang.lowercase() == q
                else when (if (langFilter == "all" && "all" !in langs) "any" else langFilter) { "any" -> true; else -> a.lang == langFilter }
            )
        }
        .groupBy { it.lang }.toList()
        .sortedWith(compareBy({ it.first !in myLangs }, { it.first != "all" }, { languageName(it.first) }))
    var detailsOf by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    installed.firstOrNull { it.key == detailsOf }?.let { e ->
        ExtensionSheet(
            ExtensionDetails(
                name = e.name, icon = e.iconUrl, version = e.version, lang = e.lang, nsfw = e.nsfw, store = e.store, error = e.error, newVersion = e.newVersion,
                enabled = e.enabled, site = e.site, settings = settings(e), onOpen = { onOpen(e) }, onUpdate = { onInstall(e) }, onToggle = { onToggle(e) },
                more = moreMenu(e), onUninstall = { onUninstall(e) }, onSiteChanged = onSiteChanged,
                sources = e.sites.map { (name, lang, site) -> SourceLine(name, lang, { onOpen(e) }, null, site) },
            ),
        ) { detailsOf = null }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        top()
        if (!hasStores) item(key = "nostore") {
            Text("No store yet: add one with the store button at the top.", color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }
        if (filters && (available.isNotEmpty() || installed.isNotEmpty())) item(key = "filters") {
            ExtensionPills(languageChoices(langs), langFilter, { langFilter = it }, show, { show = it }, nsfw.value.takeIf { (available + installed).any(GItem::nsfw) }, nsfw.turn)
        }
        if (inst.isNotEmpty()) {
            item(key = "h_installed") {
                ExtensionHeader("Installed", action = if (updates.size > 1) "Update all" else null) { onUpdateAll(updates) }
            }
            items(inst, key = { "gi_${it.key}" }) { e ->
                val detail = (if (e.newVersion != null) versionChange(e.version, e.newVersion) else versionLabel(e.version)) + " \u2014 ${languageName(e.lang)}" + if (e.enabled) "" else " \u00b7 Off"
                ExtensionRow(
                    name = e.name, pkg = "", iconUrl = e.iconUrl, detail = detail, nsfw = e.nsfw, error = e.error,
                    busy = e.key in busyKeys, button = if (e.newVersion != null) "Update" else null, onButton = { onInstall(e) },
                    onDetails = { detailsOf = e.key },
                    menu = listOf("Open" to { onOpen(e) }, (if (e.enabled) "Turn off" else "Turn on") to { onToggle(e) }) + moreMenu(e) + listOf("Uninstall" to { onUninstall(e) }),
                    onClick = { onOpen(e) },
                )
            }
        }
        groups.forEach { (lang, list) ->
            item(key = "gh_$lang") { ExtensionHeader(languageName(lang), lang = lang) }
            items(list, key = { "ga_${it.key}" }) { e ->
                ExtensionRow(
                    name = e.name, pkg = "", iconUrl = e.iconUrl, detail = versionLabel(e.version) + if (e.installable) "" else " \u00b7 Turned off by its store", nsfw = e.nsfw, error = e.error,
                    busy = e.key in busyKeys, button = if (e.installable) "Install" else null, onButton = { onInstall(e) }, menu = null,
                )
            }
        }
        if (hasStores && loading && available.isEmpty()) item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent) }
        }
    }
}

/** A Mangayomi extension's own settings. */
internal fun mangayomiSettings(id: String) = SettingsSource({
    val source = MangaPluginStore.mangayomiSources.value.first { it.id == id }
    val schema = app.harbor.android.data.manga.MangayomiRuntime.call(source, "settings", "[]") as? kotlinx.serialization.json.JsonArray
    scriptRows(schema ?: kotlinx.serialization.json.JsonArray(emptyList()), source.settings) { MangaPluginStore.setMangayomiSettings(id, kotlinx.serialization.json.JsonObject(it)) }
}) {
    app.harbor.android.data.manga.MangaApi.clearCache()
    MangaSources.bump()
}

@Composable
internal fun LocalAndHtmlTab(
    side: androidx.compose.ui.unit.Dp,
    barInset: androidx.compose.ui.unit.Dp,
    onBrowseSource: (String) -> Unit,
    /** Opens a Suwayomi server's page. */
    onServer: (String) -> Unit,
) {
    val context = LocalContext.current
    val locals by MangaSources.localConfigs.collectAsState()
    val htmls by MangaSources.htmlConfigs.collectAsState()
    var htmlJson by remember { mutableStateOf("") }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val name = DocumentFile.fromTreeUri(context, uri)?.name ?: "Local Manga"
            MangaSources.addLocalSource(name, uri.toString())
            app.harbor.android.i18n.I18n.toast(context, "Added local folder: $name", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = side, end = side, top = 10.dp, bottom = barInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { SuwayomiCard(onServer) }
        item {
            LocalCard(Icons.Rounded.FolderOpen, "On this device", "A folder with a subfolder for each manga, or .cbz and .zip files.") {
                locals.forEach { cfg -> LocalRow(cfg.name, null, { onBrowseSource(cfg.id) }) { MangaSources.removeLocalSource(cfg.id) } }
                Pill("Add a folder", true, { folderPicker.launch(null) })
            }
        }
        item {
            var writing by remember { mutableStateOf(false) }
            LocalCard(Icons.Rounded.Code, "Your own site", "For a site with no extension: describe where its lists, chapters and pages are.") {
                htmls.forEach { cfg -> LocalRow(cfg.name, cfg.baseUrl, { onBrowseSource(cfg.id) }) { MangaSources.removeHtmlSource(cfg.id) } }
                if (writing) app.harbor.android.ui.HTextField(
                    htmlJson, { htmlJson = it }, Modifier.fillMaxWidth(), minLines = 5,
                    label = { NameText("""{"name":"My Site","baseUrl":"https://...","popularPath":"/page/{page}","list":{"item":".card","link":"a"},"chapters":{"item":".ch","link":"a"},"pages":{"image":".page img"}}""", color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 18.sp) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!writing) Pill("Add a site", true, { writing = true })
                    else {
                        Pill("Add", htmlJson.isNotBlank(), {
                            val parsed = parseHtmlSourceConfig(htmlJson)
                            if (parsed != null) {
                                MangaSources.addHtmlSource(parsed)
                                htmlJson = ""
                                writing = false
                                app.harbor.android.i18n.I18n.toast(context, "Added HTML source: ${parsed.name}", Toast.LENGTH_SHORT).show()
                            } else app.harbor.android.i18n.I18n.toast(context, "Invalid HTML source JSON config.", Toast.LENGTH_LONG).show()
                        })
                        Pill("Cancel", false, { writing = false })
                    }
                }
            }
        }
    }
}

@Composable
internal fun LocalCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, about: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp)).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = HarborColors.Accent, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).padding(11.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(about, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
    content()
}

@Composable
internal fun LocalRow(name: String, about: String?, onOpen: () -> Unit, onRemove: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).clickable(onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        NameText(name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        about?.let { NameText(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    Icon(Icons.Rounded.Delete, "Remove", tint = HarborColors.InkMuted, modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onRemove).padding(10.dp))
}
