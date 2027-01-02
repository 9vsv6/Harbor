package app.harbor.android.ui.manga

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.extensions.ExtensionSetting
import app.harbor.android.data.extensions.ExtensionSetting.Kind
import app.harbor.android.data.extensions.ScriptSettings
import app.harbor.android.data.manga.languageName
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/** An extension's settings, once open: its rows as they are now, asked again after each change. */
internal fun interface SettingsRows {
    fun rows(): List<ExtensionSetting>
}

/** Where an extension's settings come from, and what to do once they've been changed and closed. */
internal class SettingsSource(val open: suspend (Context) -> SettingsRows, val onChanged: () -> Unit)

/** The settings of a script extension: its [schema], what's [saved], and where each change is kept. */
internal fun scriptRows(schema: JsonArray, saved: Map<String, JsonElement>, keep: (Map<String, JsonElement>) -> Unit): SettingsRows {
    var values = ScriptSettings.withDefaults(schema, saved)
    return SettingsRows { ScriptSettings.rows(schema, values) { key, value -> values = values + (key to value); keep(values) } }
}

/** One of an extension's sources: a Mihon extension often has one for each language or site. */
internal class SourceLine(val name: String, val lang: String, val onOpen: () -> Unit, val settings: SettingsSource?, val site: String? = null)

/** What an extension's sheet shows and offers; what it doesn't have is left out. */
internal class ExtensionDetails(
    val name: String,
    val icon: Any?,
    val version: String,
    val lang: String,
    val nsfw: Boolean = false,
    val store: String? = null,
    val error: String? = null,
    val newVersion: String? = null,
    val enabled: Boolean? = null,
    val site: String? = null,
    val sources: List<SourceLine> = emptyList(),
    val settings: SettingsSource? = null,
    val onOpen: (() -> Unit)? = null,
    val onUpdate: () -> Unit = {},
    val onToggle: () -> Unit = {},
    val more: List<Pair<String, () -> Unit>> = emptyList(),
    /** The source's link was changed: what was read from the old one is out of date. */
    val onSiteChanged: () -> Unit = {},
    val onUninstall: () -> Unit,
)

private val CardShape = RoundedCornerShape(16.dp)
private val Danger = Color(0xFFEF4444)

/** An installed extension: what it is, its sources and settings, and turning it off or removing it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExtensionSheet(details: ExtensionDetails, onClose: () -> Unit) {
    val context = LocalContext.current
    // Which source's settings are open: its place in the list, or the extension's own.
    var settings by remember { mutableStateOf<Int?>(null) }
    // One site for the whole extension has its link here; an extension of many has it with each source.
    val sites = (details.sources.mapNotNull { it.site } + listOfNotNull(details.site)).distinctBy { it.substringAfter("://").removePrefix("www.").trimEnd('/') }
    val site = sites.singleOrNull()
    val single = details.settings ?: details.sources.singleOrNull()?.settings
    val siteSettings = single ?: details.sources.firstNotNullOfOrNull { it.settings }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    settings?.let { at ->
        val line = details.sources.getOrNull(at)
        ExtensionSettingsSheet(line?.name ?: details.name, line?.settings ?: single, line?.site.takeIf { site == null }, details.onSiteChanged) { settings = null }
        return
    }
    fun then(action: () -> Unit): () -> Unit = { onClose(); action() }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ExtensionIcon(details.icon, 64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    NameText(details.name, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        LanguageMark(details.lang, 19.dp)
                        Text(if (details.lang == "all") "Multi" else languageName(details.lang), color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1)
                        NameText("\u200Ev${details.version.removePrefix("v")}", color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1)
                        if (details.nsfw) NsfwTag()
                    }
                    details.store?.let { NameText(it, color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            details.error?.let {
                Column(Modifier.fillMaxWidth().clip(CardShape).background(Danger.copy(alpha = 0.10f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("It couldn't load", color = Danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }
            details.newVersion?.let {
                app.harbor.android.ui.HButton(onClick = then(details.onUpdate), modifier = Modifier.fillMaxWidth()) { Text("Update to v${it.removePrefix("v")}") }
            }
            if (site != null) SiteLinkCard(site, siteSettings, details.onSiteChanged)
            if (details.sources.size > 1) SheetCard {
                details.sources.forEachIndexed { i, source ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().clickable(onClick = then(source.onOpen)).padding(start = 16.dp, end = 8.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LanguageMark(source.lang, 24.dp)
                        Column(Modifier.weight(1f)) {
                            NameText(source.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(languageName(source.lang), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
                        }
                        if (source.settings != null || (site == null && source.site != null)) {
                            Icon(Icons.Rounded.Settings, "Settings", tint = HarborColors.InkMuted, modifier = Modifier.size(44.dp).clip(CircleShape).clickable { settings = i }.padding(11.dp))
                        }
                    }
                }
            }
            val open = details.onOpen ?: details.sources.singleOrNull()?.onOpen
            SheetCard {
                var first = true
                @Composable
                fun line(icon: ImageVector, label: String, tint: Color = HarborColors.Ink, arrow: Boolean = false, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
                    if (!first) Line()
                    first = false
                    ActionRow(icon, label, tint, arrow, end, onClick)
                }
                details.enabled?.let { on -> line(Icons.Rounded.PowerSettingsNew, "Use this extension", end = { Switch(on, { details.onToggle() }, colors = switchColors()) }) { details.onToggle() } }
                if (open != null && details.enabled != false) line(Icons.Rounded.Explore, "Open", onClick = then(open))
                if (single != null) line(Icons.Rounded.Settings, "Settings", arrow = true) { settings = -1 }
                site?.let { at ->
                    line(Icons.Rounded.VerifiedUser, "Cloudflare check") {
                        scope.launch {
                            app.harbor.android.ui.manga.cloudflare.openMangaSourceInWebView(siteNow(context, at, siteSettings))
                            onClose()
                        }
                    }
                }
                details.more.forEach { (label, action) -> line(Icons.Rounded.TaskAlt, label, onClick = then(action)) }
                site?.takeIf { it.startsWith("http") }?.let { site ->
                    line(Icons.AutoMirrored.Rounded.OpenInNew, "Open website") {
                        scope.launch { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(siteNow(context, site, siteSettings)))) } }
                    }
                }
                line(Icons.Rounded.Delete, "Uninstall", tint = Danger, onClick = then(details.onUninstall))
            }
        }
    }
}

/** A store, laid out as an extension is: what it holds, its link, and what can be done with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoreSheet(store: StoreInfo, items: String, more: List<Pair<String, () -> Unit>>, onWebsite: () -> Unit, onCopy: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    fun then(action: () -> Unit): () -> Unit = { onClose(); action() }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.Storefront, null, tint = HarborColors.Accent, modifier = Modifier.size(64.dp).clip(CardShape).background(HarborColors.Elevated).padding(17.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    NameText(store.name, color = HarborColors.Ink, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (store.nsfw) Row { NsfwTag() }
                }
            }
            store.note?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((count, label) in listOf(store.total to if (items == "plugins") "Plugins" else "Extensions", store.installed to "Installed")) Column(
                    Modifier.weight(1f).clip(CardShape).background(HarborColors.Elevated).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    NameText("%,d".format(count), color = if (label == "Installed" && count > 0) HarborColors.Accent else HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(label, color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                }
            }
            SheetCard {
                Row(Modifier.fillMaxWidth().clickable(onClick = onCopy).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Rounded.Link, null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Store link", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        NameText("\u200E" + store.url.substringAfter("://"), color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Rounded.ContentCopy, "Copy link", tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                }
            }
            SheetCard {
                more.forEach { (label, action) ->
                    ActionRow(
                        when (label) { "Refresh" -> Icons.Rounded.Refresh; "Install all" -> Icons.Rounded.Download; "Uninstall all" -> Icons.Rounded.RemoveCircleOutline; else -> Icons.Rounded.TaskAlt },
                        label, HarborColors.Ink, false, null, then(action),
                    )
                    Line()
                }
                ActionRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open website", HarborColors.Ink, false, null, onWebsite)
                Line()
                ActionRow(Icons.Rounded.Delete, "Remove store", Danger, false, null, then(onRemove))
            }
        }
    }
}

/** The extension's picture, or Harbor's puzzle piece while it loads and when there is none. */
@Composable
internal fun ExtensionIcon(model: Any?, size: androidx.compose.ui.unit.Dp) {
    var failed by remember(model) { mutableStateOf(false) }
    val shape = RoundedCornerShape(size * 0.24f)
    if (model == null || failed) Icon(
        painterResource(app.harbor.android.R.drawable.set_puzzle), null, tint = HarborColors.InkMuted,
        modifier = Modifier.size(size).clip(shape).background(HarborColors.Elevated).padding(size * 0.26f),
    ) else AsyncImage(model, null, onError = { failed = true }, modifier = Modifier.size(size).clip(shape).background(HarborColors.Elevated))
}

@Composable
internal fun NsfwTag() = Text(
    "NSFW", color = Danger, fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.border(1.dp, Color(0x66EF4444), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
)

@Composable
private fun switchColors() = androidx.compose.material3.SwitchDefaults.colors(
    checkedTrackColor = HarborColors.Accent, checkedThumbColor = Color.White, uncheckedThumbColor = HarborColors.Tint,
    uncheckedTrackColor = HarborColors.Raised, uncheckedBorderColor = Color.Transparent,
)

@Composable
private fun SheetCard(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(CardShape).background(HarborColors.Elevated)) { content() }

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(HarborColors.EdgeSoft))

@Composable
private fun ActionRow(icon: ImageVector, label: String, tint: Color, arrow: Boolean, end: (@Composable () -> Unit)?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).height(54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = if (tint == HarborColors.Ink) HarborColors.InkMuted else tint, modifier = Modifier.size(21.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        end?.invoke()
        if (arrow) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}

/** An extension's own settings, in Harbor's rows; each change is kept as it's made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExtensionSettingsSheet(name: String, source: SettingsSource?, site: String?, onSiteChanged: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf<SettingsRows?>(null) }
    var failed by remember { mutableStateOf(false) }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        try {
            open = source?.open?.invoke(context) ?: SettingsRows { emptyList() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            // An extension's own code: a class Harbor lacks is an Error, not an Exception.
            android.util.Log.w("HarborExtensions", "Settings of $name didn't open", t)
            failed = true
        }
    }
    DisposableEffect(Unit) { onDispose { if (changes > 0) source?.onChanged?.invoke() } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                NameText(name, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("The extension's own settings, kept on this device.", color = HarborColors.InkSubtle, fontSize = 13.sp)
            }
            site?.let { SiteLinkCard(it, source, onSiteChanged) }
            val rows = remember(open, changes) { open?.let { runCatching(it::rows).getOrDefault(emptyList()) } }
            when {
                failed -> Text("Its settings couldn't be opened.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 20.dp))
                rows == null -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp)) }
                rows.isEmpty() -> if (site == null) Text("This extension has no settings.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 20.dp))
                else -> {
                    var expanded by remember { mutableStateOf<String?>(null) }
                    // A heading starts a card of its own.
                    val cards = remember(rows) {
                        rows.fold(mutableListOf(mutableListOf<ExtensionSetting>())) { cards, row ->
                            if (row.kind == Kind.Header) cards += mutableListOf(row) else cards.last() += row
                            cards
                        }.filter { it.isNotEmpty() }
                    }
                    cards.forEach { card ->
                        val body = card.filter { it.kind != Kind.Header }
                        card.firstOrNull { it.kind == Kind.Header }?.let { Text(it.title, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, start = 4.dp)) }
                        if (body.isNotEmpty()) SheetCard {
                            body.forEachIndexed { i, row ->
                                if (i > 0) Line()
                                key(row.key) {
                                    SettingLine(row, expanded == row.key, { expanded = if (expanded == row.key) null else row.key }) { value -> row.change(value); changes++ }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingLine(row: ExtensionSetting, open: Boolean, onExpand: () -> Unit, onChange: (Any) -> Unit) {
    val expands = row.kind == Kind.Choice || row.kind == Kind.Choices || row.kind == Kind.Text
    val press: (() -> Unit)? = when {
        !row.enabled || row.kind == Kind.Info -> null
        expands -> onExpand
        row.kind == Kind.Toggle -> ({ onChange(!row.checked) })
        else -> ({ onChange(Unit) })
    }
    Column(Modifier.fillMaxWidth().alpha(if (row.enabled) 1f else 0.45f)) {
        Row(
            Modifier.fillMaxWidth().then(if (press != null) Modifier.clickable(onClick = press) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // The extension's own words, in its own language.
                NameText(row.title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                val now = when (row.kind) {
                    Kind.Choice -> row.options.firstOrNull { it.first == row.text }?.second
                    Kind.Choices -> row.options.filter { it.first in row.chosen }.joinToString(", ") { it.second }
                    Kind.Text -> if (row.secret && row.text.isNotEmpty()) "••••••" else row.text
                    else -> null
                }.orEmpty()
                if (now.isNotBlank()) NameText(now, color = HarborColors.Accent, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (row.summary.isNotBlank() && row.summary != now) NameText(row.summary, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
            if (row.kind == Kind.Toggle) Switch(row.checked, { onChange(it) }, enabled = row.enabled, colors = switchColors())
            if (expands) Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
        }
        if (expands) AnimatedVisibility(open) {
            if (row.kind == Kind.Text) TextSetting(row) { onChange(it); onExpand() }
            else Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                row.options.forEach { (value, label) ->
                    val on = if (row.kind == Kind.Choice) value == row.text else value in row.chosen
                    OptionRow(label, on, round = row.kind == Kind.Choice) {
                        if (row.kind == Kind.Choice) { onChange(value); onExpand() } else onChange(if (on) row.chosen - value else row.chosen + value)
                    }
                }
            }
        }
    }
}

/** One choice of a setting, with a round mark where only one can be on. */
@Composable
internal fun OptionRow(label: String, on: Boolean, round: Boolean, onPick: () -> Unit) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(20.dp).clip(shape).then(if (on) Modifier.background(HarborColors.Accent) else Modifier.border(1.5.dp, HarborColors.InkSubtle, shape)),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.OnAccent, modifier = Modifier.size(14.dp)) }
        NameText(label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TextSetting(row: ExtensionSetting, onSave: (String) -> Unit) {
    var text by remember(row.text) { mutableStateOf(row.text) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) NameText(row.hint.ifBlank { row.title }, color = HarborColors.InkSubtle, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.5.sp),
                cursorBrush = SolidColor(HarborColors.Accent),
                visualTransformation = if (row.secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onSave(text) }),
            )
        }
        Pill("Save", true, { onSave(text) })
    }
}
