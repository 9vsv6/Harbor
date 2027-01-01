package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glass
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import app.harbor.android.ui.theme.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.extensions.ExtensionSetting
import app.harbor.android.data.extensions.siteSetting
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.CancellationException

/** Where [site] is now: the address picked or typed in the extension's own [settings], else the one set for it here. */
internal suspend fun siteNow(context: android.content.Context, site: String, settings: SettingsSource?): String {
    val own = try {
        settings?.open(context)?.rows()?.let(::siteSetting)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Throwable) {
        null
    }
    val name = own?.options?.firstOrNull { it.first == own.text }?.second
    return listOfNotNull(own?.text, name).map(String::trim).firstOrNull { it.startsWith("http") } ?: ExtensionNet.moved(site)
}

/** The same for a manga source: only Mangayomi's keep the address in a setting that Harbor has to ask for. */
internal suspend fun sourceSite(context: android.content.Context, source: app.harbor.android.data.manga.MangaSource): String =
    siteNow(context, source.baseUrl, if (source.kind == app.harbor.android.data.manga.MangaSourceKind.MANGAYOMI) mangayomiSettings(source.id) else null)

private fun shown(url: String) = "\u200E" + url.substringAfter("://").trimEnd('/')

/**
 * The address an extension reads, and changing it. One with its own setting for that offers what it allows:
 * its mirrors to pick from, or a field. Any other takes whatever address you type, and Harbor sends its
 * requests there.
 */
@Composable
internal fun SiteLinkCard(site: String, settings: SettingsSource?, onChanged: () -> Unit) {
    val context = LocalContext.current
    val links by ExtensionNet.links.collectAsState()
    var rows by remember(site) { mutableStateOf<SettingsRows?>(null) }
    var asked by remember(site) { mutableStateOf(settings == null) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(site) {
        if (settings != null) try {
            rows = settings.open(context)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // Its settings sheet says so; the address can still be changed here.
        }
        asked = true
    }
    val own = remember(rows, changes) { rows?.let { r -> runCatching { siteSetting(r.rows()) }.getOrNull() } }
    val choice = own?.takeIf { it.kind == ExtensionSetting.Kind.Choice }
    val typed = own?.takeIf { it.kind == ExtensionSetting.Kind.Text }
    val moved = remember(links, site) { ExtensionNet.linkFor(site) }
    val now = choice?.let { c -> c.options.firstOrNull { it.first == c.text }?.second } ?: typed?.text?.ifBlank { null } ?: moved ?: site
    var open by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp), HarborColors.Elevated)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = asked) { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Rounded.Link, null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Source link", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                NameText(shown(now), color = if (moved != null || typed?.reset != null) HarborColors.Accent else HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Change", color = HarborColors.InkMuted, fontSize = 13.sp)
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
        }
        AnimatedVisibility(open) {
            when {
                choice != null -> Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text("This source lets you pick from these.", color = HarborColors.InkSubtle, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    choice.options.forEach { (value, label) -> OptionRow(shown(label), value == choice.text, round = true) { choice.change(value); changes++; settings?.onChanged?.invoke() } }
                }
                typed != null -> LinkField(typed.text, typed.hint.ifBlank { site }, canReset = typed.reset != null, note = null, onReset = { typed.reset?.invoke(); changes++; settings?.onChanged?.invoke() }) {
                    typed.change(it); changes++; settings?.onChanged?.invoke()
                }
                else -> LinkField(moved ?: site, site, canReset = moved != null, note = "If the site moved, type its new address.", onReset = { ExtensionNet.setLink(site, null); onChanged() }) {
                    ExtensionNet.setLink(site, it); onChanged()
                }
            }
        }
    }
}

@Composable
private fun LinkField(value: String, hint: String, canReset: Boolean, note: String?, onReset: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    var wrong by remember(value) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        note?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.5.sp) }
        HTextField(
            text, { text = it; wrong = false }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            label = { NameText(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.fillMaxWidth().border(1.dp, if (wrong) androidx.compose.ui.graphics.Color(0xFFEF4444) else HarborColors.EdgeSoft, RoundedCornerShape(10.dp)),
        )
        if (wrong) Text("That isn't a site's address.", color = androidx.compose.ui.graphics.Color(0xFFEF4444), fontSize = 12.5.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Save", true, { ExtensionNet.addressOf(text)?.let(onSave) ?: run { wrong = true } })
            if (canReset) Pill("Use the original", false, onReset)
        }
    }
}

/** The same with a remote, where an extension has a menu instead of a sheet. */
@Composable
internal fun SiteLinkDialog(name: String, site: String, onClose: () -> Unit, onChanged: () -> Unit) {
    var text by remember { mutableStateOf(ExtensionNet.linkFor(site) ?: site) }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose, containerColor = HarborColors.Elevated,
        title = { NameText(name, color = HarborColors.Ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (wrong) "That isn't a site's address." else "If the site moved, type its new address.", color = HarborColors.InkMuted, fontSize = 14.sp)
                HTextField(text, { text = it; wrong = false }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (ExtensionNet.addressOf(text) == null) wrong = true
                else { ExtensionNet.setLink(site, text); onChanged(); onClose() }
            }) { Text("Save", color = HarborColors.Accent) }
        },
        dismissButton = { TextButton(onClick = { ExtensionNet.setLink(site, null); onChanged(); onClose() }) { Text("Use the original", color = HarborColors.InkMuted) } },
    )
}
