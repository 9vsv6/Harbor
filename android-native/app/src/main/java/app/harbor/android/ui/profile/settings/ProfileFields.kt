package app.harbor.android.ui.profile.settings

import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.profile.*
import kotlinx.serialization.json.*
import java.util.Locale

/** Lucide UserRound, Image, LayoutGrid and ShieldCheck, matching profile-settings.tsx. */
@Composable
internal fun ProfileSectionTab(label: String, selected: Boolean, enabled: Boolean, sidebar: Boolean = false, onClick: () -> Unit) {
    val paths = when (label) {
        "General" -> listOf("M20 21a8 8 0 0 0-16 0", "M16 7a4 4 0 1 1-8 0a4 4 0 0 1 8 0")
        "Look" -> listOf("M3 3h18v18H3z", "M3 16l5-5 5 5 4-4 4 4", "M10 8a2 2 0 1 1-4 0a2 2 0 0 1 4 0")
        "Showcase" -> listOf("M3 3h7v7H3z", "M14 3h7v7h-7z", "M3 14h7v7H3z", "M14 14h7v7h-7z")
        else -> listOf("M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11", "m9 12 2 2 4-4")
    }
    val icon = remember(label) {
        ImageVector.Builder(label, 18.dp, 18.dp, 24f, 24f).apply {
            paths.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
        }.build()
    }
    val shape = RoundedCornerShape(if (sidebar) 12.dp else 50.dp)
    Row((if (sidebar) Modifier.fillMaxWidth().height(56.dp) else Modifier.heightIn(min = 36.dp))
        .background(if (selected) HarborColors.Raised else Color.Transparent, shape)
        .then(if (selected) Modifier.border(1.dp, HarborColors.EdgeSoft, shape) else Modifier)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (sidebar) 10.dp else 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (sidebar) 12.dp else 6.dp)) {
        Box(if (sidebar) Modifier.size(40.dp).background(if (selected) HarborColors.Elevated else HarborColors.Canvas.copy(alpha = .6f), RoundedCornerShape(12.dp)) else Modifier, contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (sidebar) 20.dp else 15.dp), tint = if (selected) HarborColors.Ink else HarborColors.InkSubtle)
        }
        Text(label, color = if (selected) HarborColors.Ink else HarborColors.InkMuted, fontSize = if (sidebar) 14.5.sp else 13.sp)
    }
}

/** PC: location-select.tsx; anchored country picker with ISO codes preserved for the API. */
@Composable
internal fun ProfileLocationPicker(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Location", color = HarborColors.Ink, fontSize = 13.sp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val anchorWidth = maxWidth
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).background(HarborColors.Elevated, RoundedCornerShape(6.dp))
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).clickable(enabled = enabled) { open = !open }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsCountryFlag(value)
                Text(settingsCountries.firstOrNull { it.first == value }?.let { app.harbor.android.i18n.I18n.country(it.first, it.second) } ?: "No location", Modifier.weight(1f), color = HarborColors.Ink, fontSize = 14.sp)
                SettingsIcon(if (open) "Up" else "Down")
            }
            DropdownMenu(open, { open = false }, Modifier.width(anchorWidth).heightIn(max = 256.dp).background(HarborColors.Elevated)) {
                DropdownMenuItem(text = { Text("No location", color = HarborColors.InkMuted, fontSize = 13.5.sp) },
                    leadingIcon = { SettingsIcon("Globe") }, onClick = { onChange(""); open = false })
                settingsCountries.forEach { (code, name) ->
                    DropdownMenuItem(text = { Text(app.harbor.android.i18n.I18n.country(code, name), color = if (code == value) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.5.sp) },
                        leadingIcon = { SettingsCountryFlag(code) }, onClick = { onChange(code); open = false })
                }
            }
        }
    }
}

@Composable
private fun SettingsCountryFlag(code: String) {
    if (settingsCountries.any { it.first == code }) coil.compose.AsyncImage("file:///android_asset/profile-flags/${code.lowercase(Locale.ROOT)}.svg", null,
        Modifier.size(24.dp, 16.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    else SettingsIcon("Globe")
}

/** PC: profile-settings.tsx SongTimes and lib/social/profile-audio.ts. */
internal fun clockSeconds(value: String?): Int? {
    val raw = value?.trim().orEmpty()
    raw.toIntOrNull()?.let { return it.takeIf { sec -> sec >= 0 } }
    Regex("(\\d+):([0-5]?\\d)").matchEntire(raw)?.let { return it.groupValues[1].toIntOrNull()?.let { m -> m * 60 + it.groupValues[2].toInt() } }
    Regex("(?:(\\d+)m)?(?:(\\d+)s)?", RegexOption.IGNORE_CASE).matchEntire(raw)?.let {
        if (it.groupValues[1].isNotEmpty() || it.groupValues[2].isNotEmpty()) return (it.groupValues[1].toIntOrNull() ?: 0) * 60 + (it.groupValues[2].toIntOrNull() ?: 0)
    }
    return null
}

@Composable
internal fun ProfileSongTimes(url: String, enabled: Boolean, onChange: (String) -> Unit) {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
    if (youtubeId(url) == null) return
    val song = youtubeId(url)
    fun clock(v: String?): String = clockSeconds(v)?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }.orEmpty()
    var start by remember(song) { mutableStateOf(clock(uri.getQueryParameter("start") ?: uri.getQueryParameter("t"))) }
    var end by remember(song) { mutableStateOf(clock(uri.getQueryParameter("end"))) }
    fun commit(s: String, e: String) {
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it !in listOf("t", "start", "end") }.forEach { name -> uri.getQueryParameters(name).forEach { builder.appendQueryParameter(name, it) } }
        clockSeconds(s)?.takeIf { it > 0 }?.let { builder.appendQueryParameter("start", it.toString()) }
        clockSeconds(e)?.takeIf { it > 0 }?.let { builder.appendQueryParameter("end", it.toString()) }
        onChange(builder.build().toString())
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Play from", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
        ProfileTextField(start, { start = it; commit(it, end) }, Modifier.width(64.dp), singleLine = true, compact = true, enabled = enabled, placeholder = "0:00")
        Text("to", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
        ProfileTextField(end, { end = it; commit(start, it) }, Modifier.width(64.dp), singleLine = true, compact = true, enabled = enabled, placeholder = "end")
        Text("m:ss", color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

/** PC: customization/about-editor.tsx; reuse Harbor's BBCode renderer for the preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileAboutEditor(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var preview by remember { mutableStateOf(false) }
    var embed by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(TextRange(value.length)) }
    var caret by remember { mutableIntStateOf(0) }
    fun splice(start: Int, end: Int, text: String) {
        val at = start.coerceIn(0, value.length)
        val next = (value.take(at) + text + value.drop(end.coerceIn(at, value.length))).take(4000)
        selection = TextRange((at + text.length).coerceAtMost(next.length))
        onChange(next)
    }
    val tools = listOf("Bold" to "b", "Italic" to "i", "Underline" to "u", "Strikethrough" to "s", "Quote" to "quote", "Code" to "code", "List" to "list", "Link" to "url", "Image" to "img", "YouTube" to "youtube", "Spotify" to "spotify")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("About", color = HarborColors.Ink, fontSize = 13.sp)
        Column(Modifier.background(HarborColors.Elevated, RoundedCornerShape(6.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tools.forEach { (label, tag) ->
                    IconButton(enabled = enabled, modifier = Modifier.size(32.dp), onClick = {
                        val from = selection.min.coerceIn(0, value.length)
                        val to = selection.max.coerceIn(from, value.length)
                        if (tag in listOf("img", "youtube", "spotify")) { caret = from; embed = tag; link = ""; preview = false }
                        else {
                            val selected = value.substring(from, to).ifEmpty { when (tag) { "list" -> "item"; "url" -> "link text"; else -> "" } }
                            splice(from, to, when (tag) {
                                "list" -> "[list]\n[*] $selected\n[/list]"
                                "url" -> "[url=https://]$selected[/url]"
                                else -> "[$tag]$selected[/$tag]"
                            })
                        }
                    }) { SettingsIcon(label, label, 15.dp) }
                }
                TextButton(enabled = enabled, onClick = { preview = !preview }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
                    SettingsIcon(if (preview) "Edit" else "Preview", size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(if (preview) "Edit" else "Preview", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
            if (preview) Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = .4f)).padding(12.dp)) {
                if (value.isBlank()) Text("Nothing to preview yet.", color = HarborColors.InkSubtle, fontSize = 13.sp)
                else SettingsHtmlPreview(remember(value) { aboutPreviewDocument(value) }, Modifier.fillMaxWidth().height(240.dp))
            } else ProfileTextField(value, { onChange(it.take(4000)) }, Modifier.fillMaxWidth(), minLines = 8, enabled = enabled, compact = true,
                selection = selection, onSelectionChange = { selection = it },
                placeholder = "Show off. [b]bold[/b], [color=gold]color[/color], [youtube]link[/youtube], [img]https://...[/img] and more.")
            Text("${value.length}/4000", Modifier.align(Alignment.End), color = HarborColors.InkSubtle, fontSize = 11.5.sp)
        }
    }
    val embedCode = when (embed) {
        "youtube" -> youtubeId(link)?.let { "[youtube]https://youtu.be/$it[/youtube]" }
        "spotify" -> runCatching { Uri.parse(link.trim()) }.getOrNull()?.takeIf { it.scheme == "https" && it.host?.removePrefix("www.") == "open.spotify.com" }?.path?.let {
            Regex("/(track|album|playlist|episode|artist)/([A-Za-z0-9]+)").find(it)?.value
        }?.let { "[spotify]https://open.spotify.com$it[/spotify]" }
        "img" -> link.trim().takeIf { Regex("https://\\S+", RegexOption.IGNORE_CASE).matches(it) }?.let { "[img]$it[/img]" }
        else -> null
    }
    if (embed != null) SettingsModal(when (embed) { "youtube" -> "Embed a YouTube video"; "spotify" -> "Embed from Spotify"; else -> "Add an image" }, false, null, { embed = null }, {
        if (embedCode != null) {
            val at = caret.coerceIn(0, value.length)
            splice(at, at, (if (at > 0 && value[at - 1] != '\n') "\n" else "") + embedCode + "\n"); embed = null
        }
    }, saveLabel = "Insert", maxWidth = 448.dp, compact = true) {
        Text(when (embed) { "youtube" -> "Paste any YouTube link. Watch, share, shorts or embed all work."; "spotify" -> "Paste a track, album or playlist link."; else -> "Paste a direct image link." }, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
        SettingsField("URL", link, 2048, placeholder = "https://...") { link = it }
        if (link.isNotBlank() && embedCode == null) Text(when (embed) { "youtube" -> "That does not look like a YouTube link."; "spotify" -> "That does not look like a Spotify link."; else -> "Image links need to start with https." }, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
    }
}

/** PC: lib/social/profile-audio.ts ytId. */
internal fun youtubeId(raw: String): String? {
    val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
    if (uri.scheme != "https") return null
    val id = when (uri.host?.removePrefix("www.")?.removePrefix("m.")) {
        "youtu.be" -> uri.pathSegments.firstOrNull()
        "youtube.com", "music.youtube.com", "youtube-nocookie.com" -> uri.getQueryParameter("v")
            ?: Regex("/(?:embed|shorts|v)/([A-Za-z0-9_-]{11})").find(uri.path.orEmpty())?.groupValues?.get(1)
        else -> null
    }
    return id?.takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileSocialFields(entries: List<JsonObject>, enabled: Boolean, onChange: (List<JsonObject>) -> Unit) {
    var service by remember { mutableStateOf("discord") }
    var handle by remember { mutableStateOf("") }
    SettingsCard("Socials", "Add up to 12 social accounts. Use your handle, rather than a full URL.") {
        entries.forEachIndexed { index, entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${ProfileSocialServices.label(entry.text("service"))}: ${entry.text("value")}", Modifier.weight(1f), color = HarborColors.InkMuted, fontSize = 13.sp)
                TextButton(enabled = enabled, onClick = { onChange(entries.filterIndexed { i, _ -> i != index }) }) { Text("Remove", color = HarborColors.InkMuted) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ProfileSocialServices.keys.forEach { key -> SettingsButton(ProfileSocialServices.label(key), enabled && entries.none { it.text("service") == key }, selected = service == key) { service = key } }
        }
        SettingsField("${ProfileSocialServices.label(service)} handle", handle, 64, enabled = enabled) { handle = it }
        val normalized = ProfileSocialServices.normalize(service, handle)
        SettingsButton("Add social", enabled && normalized.isNotBlank() && entries.size < 12 && entries.none { it.text("service") == service }) {
            onChange(entries + buildJsonObject { put("service", service); put("value", normalized) }); handle = ""
        }
    }
}
