package app.harbor.android.ui

import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.extensions.SourceKind
import app.harbor.android.data.extensions.SourceLinks
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.appFont
import app.harbor.android.ui.live.FormButton
import app.harbor.android.ui.live.addPlaylist
import app.harbor.android.ui.manga.Pill
import app.harbor.android.ui.manga.addMangaStore
import app.harbor.android.ui.manga.addServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a link is, in words. */
private val SourceKind.words get() = when (this) {
    SourceKind.Addon -> "Stremio addon"
    SourceKind.Plugins -> "CloudStream repository"
    SourceKind.Mihon -> "Mihon store"
    SourceKind.HarborManga -> "Harbor manga store"
    SourceKind.MangayomiManga -> "Mangayomi manga store"
    SourceKind.Novels -> "Novel store"
    SourceKind.LiveTv -> "M3U playlist"
}

/**
 * Adds a link to one page of sources: it works out what the link is and shows it before you add it.
 * A link that fits more than one kind of the page's, or none it knows, asks you to pick; one for another page says which.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSourceSheet(
    first: String, tab: HubTab, onClose: () -> Unit,
    /** An addon shows its own page, with what it gives, before it's installed. */
    onAddon: (String) -> Unit,
    onAdded: (SourceKind) -> Unit,
    addNovels: suspend (String) -> Result<String>,
    /** What can be added without a link. */
    more: List<SourceWay> = emptyList(),
    /** Your Suwayomi servers (id and name), which can have a Mihon store too. */
    servers: List<Pair<String, String>> = emptyList(),
) {
    // The server a store goes to; null for this device.
    var on by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(first) }
    var found by remember { mutableStateOf<SourceLinks.Found?>(null) }
    var picked by remember { mutableStateOf<SourceKind?>(null) }
    var looking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(link) {
        found = null; picked = null; error = null; looking = false
        if (!SourceLinks.complete(link)) return@LaunchedEffect
        looking = true
        if (link != first) delay(TYPING_PAUSE)
        found = try {
            SourceLinks.look(link).also { picked = choices(it, tab).singleOrNull() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = "Couldn't open that link. Check it and try again."
            null
        }
        looking = false
    }
    val ready = found != null && picked?.tab == tab && !busy
    fun add() {
        val address = found?.address ?: return
        val kind = picked ?: return
        if (!ready) return
        if (kind == SourceKind.Addon) return onAddon(address)
        busy = true
        error = null
        scope.launch {
            val answer = when (kind) {
                SourceKind.Plugins -> addPluginStores(address)
                SourceKind.Mihon -> on?.let { addServerStore(it, address) } ?: TachiyomiRepoManager.addRepo(address).map { it.name }
                SourceKind.HarborManga -> addMangaStore(address, mangayomi = false)
                SourceKind.MangayomiManga -> addMangaStore(address, mangayomi = true)
                SourceKind.LiveTv -> Result.success(addPlaylist(address))
                else -> addNovels(address)
            }
            busy = false
            answer.onSuccess { I18n.toast(context, "Added $it", Toast.LENGTH_SHORT).show(); onAdded(kind) }
                .onFailure { error = it.message?.takeIf { why -> why.isNotBlank() && !why.startsWith("HTTP") } ?: "Couldn't find a store at that link. Check it and try again." }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (tab == HubTab.Video) "Add by URL" else "Add a link", color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(tab.add.orEmpty(), color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
            Row(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated)
                    .border(1.dp, if (error != null) Red else HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Link, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f)) {
                    if (link.isEmpty()) NameText("https://…", color = HarborColors.InkSubtle, fontSize = 14.5.sp, maxLines = 1)
                    BasicTextField(
                        link, { if (!busy) link = it }, singleLine = true,
                        textStyle = TextStyle(fontFamily = appFont(), color = HarborColors.Ink, fontSize = 14.5.sp), cursorBrush = SolidColor(HarborColors.Accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (link.isEmpty()) Text(
                    "Paste", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Surface).clickable {
                        context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.let { link = it }
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                ) else Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkMuted, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy) { link = "" }.padding(8.dp).size(18.dp))
            }
            if (looking) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                Text("Looking at the link…", color = HarborColors.InkMuted, fontSize = 13.5.sp)
            }
            found?.let { it ->
                val known = it.kinds.isNotEmpty()
                val choices = choices(it, tab)
                if (choices.size > 1) Text(if (known) "This link has more than one thing. Pick what to add." else "Harbor couldn't tell what this is. Pick what it should be.", color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp)
                choices.forEach { kind ->
                    KindRow(kind, it.name ?: hostOf(it.address), on = kind == picked, choice = choices.size > 1, off = kind.tab != tab) { picked = kind; error = null; keyboard?.hide() }
                }
            }
            if (picked == SourceKind.Mihon && servers.isNotEmpty()) @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("On this device", on == null, { if (!busy) on = null })
                servers.forEach { (id, name) -> Pill(name, on == id, { if (!busy) on = id }) }
            }
            if (link.isEmpty()) more.forEach { WayRow(it.icon, it.title, { Text(it.about, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp) }, it.onOpen) }
            error?.let { Text(it, color = Red, fontSize = 13.sp, lineHeight = 18.sp) }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                FormButton("Cancel", false, !busy, onClick = onClose)
                if (busy) Box(Modifier.height(44.dp).padding(horizontal = 26.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.Accent, strokeWidth = 2.dp) }
                else FormButton(if (picked == SourceKind.Addon) "Continue" else "Add", true, ready) { add() }
            }
        }
    }
}

private val Red = Color(0xFFEF4444)

/** What to offer for [found] on [tab]: its own kinds; for a link no page knows, all of them; for another page's link, that kind. */
private fun choices(found: SourceLinks.Found, tab: HubTab): List<SourceKind> {
    val own = found.kinds.ifEmpty { SourceKind.entries }.filter { it.tab == tab }
    return own.ifEmpty { found.kinds.take(1) }
}

/** Only the site: a configured addon's full link can hold a debrid key. */
private fun hostOf(address: String) = runCatching { app.harbor.android.data.parseAddonUri(address).host?.removePrefix("www.") }.getOrNull() ?: address.substringAfter("://").substringBefore('/')

@Composable
private fun KindRow(kind: SourceKind, name: String, on: Boolean, choice: Boolean, off: Boolean, onPick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (on) HarborColors.Accent.copy(alpha = 0.1f) else HarborColors.Elevated)
            .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.6f) else HarborColors.EdgeSoft, shape)
            .then(if (choice) Modifier.clickable(enabled = !off, onClick = onPick) else Modifier).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(kind.tab.icon), null, tint = if (off) HarborColors.InkSubtle else HarborColors.Accent, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(kind.words, color = if (off) HarborColors.InkMuted else HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (!choice) NameText(name, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tab = I18n.tr(kind.tab.label)
            if (off) Text(I18n.with("Add this on the {name} page.", tab), color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
        if (choice) Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (on) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}
