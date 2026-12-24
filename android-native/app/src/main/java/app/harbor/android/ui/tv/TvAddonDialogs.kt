package app.harbor.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.Manifest
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AddonLogo
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.resourceLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Adding an addon on a television, in the look of Big Picture's dialogs (bp-confirm.tsx).

/** A dialog's page: the screen dimmed, and one panel near the top, clear of the on-screen keyboard; [centered] when nothing is typed. */
@Composable
private fun TvSheet(onClose: () -> Unit, centered: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val unit = (LocalConfiguration.current.screenHeightDp / 540f).coerceIn(0.8f, 2.2f)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalUnit provides unit) {
            Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)).padding(top = if (centered) 0.dp else u(56f)), contentAlignment = if (centered) Alignment.Center else Alignment.TopCenter) {
                Column(
                    Modifier.width(u(430f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)),
                    verticalArrangement = Arrangement.spacedBy(u(16f)), content = content,
                )
            }
        }
    }
}

@Composable
private fun SheetHeading(title: String, body: String?, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(14f))) {
        mark()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(3f))) {
            Text(
                title, color = HarborColors.Ink, fontSize = s(19f), lineHeight = s(22f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!body.isNullOrBlank()) Text(body, color = HarborColors.InkSubtle, fontSize = s(10.5f), lineHeight = s(15f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** bp-confirm's buttons: the same width each, tinted or outlined at rest, and white under the remote. */
@Composable
private fun SheetButton(label: String, modifier: Modifier, tinted: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(8f))
    Box(
        modifier.height(u(36f)).alpha(if (enabled) 1f else 0.42f).clip(shape)
            .background(if (focused) HarborColors.Ink else if (tinted) HarborColors.Ink.copy(alpha = 0.12f) else Color.Transparent)
            .then(if (focused || tinted) Modifier else Modifier.border(1.dp, Edge2, shape))
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = u(12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(12f), fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

/** The dialog is a window of its own that arrives a frame or two later: ask until its button is there. */
private suspend fun FocusRequester.takeWhenThere() {
    repeat(15) { delay(40); if (runCatching { requestFocus() }.isSuccess) return }
}

/** The address as typed with a remote: `https://` may be left out. */
internal fun addonAddress(typed: String): String? {
    val text = typed.trim()
    if (text.startsWith("http://") || text.startsWith("https://") || text.startsWith("stremio://")) return text.takeIf { it.substringAfter("://").isNotEmpty() }
    return if ("://" !in text && ' ' !in text && Regex("^[^/.]+(\\.[^/.]+)+(:\\d+)?/.+").containsMatchIn(text)) "https://$text" else null
}

@Composable
internal fun TvAddByUrlDialog(initialUrl: String, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    val address = addonAddress(url)
    val field = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    TvSheet(onDismiss) {
        SheetHeading("Add by URL", "Paste an addon's manifest link (…/manifest.json, or a stremio:// link).") {
            Box(Modifier.size(u(38f)).clip(RoundedCornerShape(u(10f))).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Link, null, tint = HarborColors.Accent, modifier = Modifier.size(u(19f)))
            }
        }
        // The ring rests on the box, or on Continue when a link brought the address along; OK on the box types.
        HTextField(
            url, { url = it.trim() }, Modifier.fillMaxWidth().focusRequester(field), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), label = { Text("https://…/manifest.json", maxLines = 1) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(u(9f))) {
            SheetButton("Cancel", Modifier.weight(1f), onClick = onDismiss)
            SheetButton("Continue", Modifier.weight(1f).focusRequester(next), tinted = true, enabled = address != null) { address?.let(onSubmit) }
        }
    }
    LaunchedEffect(Unit) { (if (addonAddress(initialUrl) != null) next else field).takeWhenThere() }
}

/** One line of text for a setting, typed with the remote: a [secret] key, or words. Saving checks a key first. */
@Composable
internal fun TvTextDialog(title: String, body: String, label: String, value: String, secret: Boolean, onDismiss: () -> Unit, onSave: suspend (String?) -> Unit) {
    var text by remember { mutableStateOf(value) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    fun save(next: String?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { onSave(next); onDismiss() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Couldn't save it" }
            finally { busy = false }
        }
    }
    TvSheet(onDismiss) {
        SheetHeading(title, null) {
            Box(Modifier.size(u(38f)).clip(RoundedCornerShape(u(10f))).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                Icon(if (secret) Icons.Rounded.Key else Icons.Rounded.Edit, null, tint = HarborColors.Accent, modifier = Modifier.size(u(19f)))
            }
        }
        Text(body, color = HarborColors.InkMuted, fontSize = s(11f), lineHeight = s(16.5f))
        HTextField(
            text, { text = it }, Modifier.fillMaxWidth().focusRequester(field), singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Text), label = { Text(label, maxLines = 1) },
        )
        error?.let { Text(it, color = Color(0xFFEF4444), fontSize = s(10.5f), lineHeight = s(15f)) }
        Row(horizontalArrangement = Arrangement.spacedBy(u(9f))) {
            SheetButton("Cancel", Modifier.weight(1f), onClick = onDismiss)
            if (value.isNotEmpty()) SheetButton("Remove", Modifier.weight(1f), enabled = !busy) { save(null) }
            SheetButton(if (busy) "Checking…" else "Save", Modifier.weight(1f), tinted = true, enabled = !busy && text.isNotBlank() && text != value) { save(text.trim()) }
        }
    }
    LaunchedEffect(Unit) { field.takeWhenThere() }
}

/** bp-confirm: the ring rests on Cancel, which is the tinted one; removing is never the emphasised choice. */
@Composable
internal fun TvRemoveAddonDialog(manifest: Manifest, note: String, onDismiss: () -> Unit, onRemove: () -> Unit) {
    val cancel = remember { FocusRequester() }
    TvSheet(onDismiss, centered = true) {
        SheetHeading("Remove ${manifest.name}?", null) { AddonLogo(manifest, 46) }
        Text(note, color = HarborColors.InkMuted, fontSize = s(11f), lineHeight = s(16.5f))
        Row(horizontalArrangement = Arrangement.spacedBy(u(9f))) {
            SheetButton("Cancel", Modifier.weight(1f).focusRequester(cancel), tinted = true, onClick = onDismiss)
            SheetButton("Remove", Modifier.weight(1f), onClick = onRemove)
        }
    }
    LaunchedEffect(Unit) { cancel.takeWhenThere() }
}

@Composable
internal fun TvInstallDialog(
    manifest: Manifest?,
    error: String?,
    url: String,
    installed: Boolean,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
) {
    val main = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val ready = manifest != null && error == null
    TvSheet(onDismiss) {
        val host = remember(url) { runCatching { app.harbor.android.data.parseAddonUri(url).host?.removePrefix("www.") }.getOrNull() }
        SheetHeading(manifest?.name ?: "Install addon", listOfNotNull(manifest?.version?.takeIf { it.isNotBlank() }?.let { "v$it" }, host).joinToString("  ·  ")) {
            if (manifest != null) AddonLogo(manifest, 46)
            else Box(Modifier.size(u(38f)).clip(RoundedCornerShape(u(10f))).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Extension, null, tint = HarborColors.InkMuted, modifier = Modifier.size(u(19f)))
            }
        }
        when {
            error != null -> Text(error, color = Color(0xFFEF4444), fontSize = s(11f), lineHeight = s(16f))
            manifest == null -> Box(Modifier.fillMaxWidth().height(u(60f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(u(22f)))
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(u(8f))) {
                manifest.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = HarborColors.InkMuted, fontSize = s(11f), lineHeight = s(16.5f), maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "Provides ${manifest.resourceNames.joinToString(", ") { resourceLabel(it) }} for ${manifest.types.joinToString(", ")}.",
                    color = HarborColors.InkSubtle, fontSize = s(10f), lineHeight = s(14f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (manifest.configurationRequired) Text(
                    "This addon needs setting up first. Configure it, then tap Install on its page; Harbor opens it to finish.",
                    color = HarborColors.Accent, fontSize = s(10f), lineHeight = s(14f),
                ) else if (installed) Text("Already installed. Installing again updates it.", color = HarborColors.InkSubtle, fontSize = s(10f), lineHeight = s(14f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(u(9f))) {
            SheetButton(if (error != null) "Close" else "Cancel", Modifier.weight(1f).focusRequester(cancel), onClick = onDismiss)
            if (ready) {
                if (manifest!!.configurationRequired) SheetButton("Configure", Modifier.weight(1f).focusRequester(main), tinted = true, onClick = onConfigure)
                else {
                    if (manifest.configurable) SheetButton("Configure", Modifier.weight(1f), onClick = onConfigure)
                    SheetButton(if (installed) "Update" else "Install", Modifier.weight(1f).focusRequester(main), tinted = true, onClick = onInstall)
                }
            }
        }
    }
    LaunchedEffect(ready) { (if (ready) main else cancel).takeWhenThere() }
}
