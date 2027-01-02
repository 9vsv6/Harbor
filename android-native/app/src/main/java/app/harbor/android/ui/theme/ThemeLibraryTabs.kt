package app.harbor.android.ui.theme

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.AppSettings
import app.harbor.android.data.theme.CssColor
import app.harbor.android.data.theme.CustomColors
import app.harbor.android.data.theme.HarborTheme
import app.harbor.android.data.theme.ThemeFileException
import app.harbor.android.data.theme.ThemeFiles
import app.harbor.android.data.theme.ThemeLibrary
import app.harbor.android.data.theme.ThemePresets
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborHeading
import app.harbor.android.ui.PillChoice
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Your themes (hero-cards.tsx): build one, import one, or go through the ones you have. */
@Composable
internal fun YourThemesTab(settings: AppSettings, set: SetSettings, onLibrary: () -> Unit, onStudio: () -> Unit) {
    val import = rememberThemeImport { theme -> set { it.using(theme.id) } }
    HarborHeading("Your themes", "Make your own palette, or import a theme a friend shared.")
    val count = ThemePresets.own.size + ThemePresets.featured.size + ThemeLibrary.themes.size
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ActionCard(Icons.Rounded.Storefront, "Theme Library", "Browse all $count themes. Apply in one tap.", "Open library", onLibrary)
        ActionCard(Icons.Rounded.Palette, "Build a theme", "Your own colours for the whole app. No code.", "Open editor", onStudio)
        ActionCard(Icons.Rounded.UploadFile, "Import a theme", "A .harborstyle or .json file from Harbor on any device.", "Choose file", import)
    }
    if (ThemeLibrary.themes.isNotEmpty()) ThemeCards(ThemeLibrary.themes, settings, set)
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, body: String, action: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(HarborColors.Elevated).clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Raised), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = HarborColors.Accent, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 16.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 20.sp)
        }
        Text(action, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** My library (library-browser.tsx): every theme on this device, to search and sort by kind. */
@Composable
internal fun MyLibraryTab(settings: AppSettings, set: SetSettings, onCommunity: () -> Unit, onStudio: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("all") }
    val import = rememberThemeImport { theme -> set { it.using(theme.id) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HTextField(query, { query = it }, Modifier.fillMaxWidth().widthIn(max = 520.dp), label = { Text("Search your themes") }, singleLine = true)
        PillChoice(listOf("all" to "All", "featured" to "Featured", "own" to "Built-in", "yours" to "Yours"), kind) { kind = it }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HGhostButton(onClick = onCommunity) { Text("Community") }
            HGhostButton(onClick = onStudio) { Text("Build a theme") }
            HGhostButton(onClick = import) { Text("Import") }
        }
    }
    val groups = listOf(
        Triple("featured", "Featured" to "Hand-picked reskins from the Harbor crew.", ThemePresets.featured),
        Triple("own", "Built-in" to "Ships with Harbor. Always available.", ThemePresets.own),
        Triple("yours", "Your themes" to "Themes you imported, downloaded or built.", ThemeLibrary.themes),
    ).filter { kind == "all" || kind == it.first }.map { (id, words, themes) ->
        Triple(id, words, themes.filter { query.isBlank() || "${it.name} ${it.blurb}".contains(query.trim(), ignoreCase = true) })
    }.filter { it.third.isNotEmpty() }
    if (groups.isEmpty()) Text(
        if (kind == "yours" && query.isBlank()) "Nothing here yet. Get one from the community, or build your own." else "No themes match your filter.",
        color = HarborColors.InkMuted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 40.dp),
    )
    groups.forEach { (_, words, themes) ->
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            HarborHeading(words.first, words.second)
            ThemeCards(themes, settings, set)
        }
    }
}

@Composable
private fun ThemeCards(themes: List<HarborTheme>, settings: AppSettings, set: SetSettings) =
    TileGrid(themes.size, narrow = 420.dp) { i, tile -> ThemeCard(themes[i], settings.themePreset == themes[i].id, tile, set) }

/** library-grid.tsx LibraryCard. */
@Composable
private fun ThemeCard(theme: HarborTheme, on: Boolean, modifier: Modifier, set: SetSettings) {
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(12.dp)
    val swatch = theme.swatch.map { Color(CssColor.parse(it) ?: 0) }
    Column(modifier.clip(shape).background(HarborColors.Surface).border(if (on) 1.5.dp else 1.dp, if (on) HarborColors.Accent else HarborColors.EdgeSoft, shape)) {
        Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.linearGradient(swatch.take(2)))) {
            theme.preview?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(6.dp)) { swatch.forEach { Box(Modifier.weight(1f).fillMaxSize().background(it)) } }
        }
        Column(Modifier.weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            NameText(theme.name, color = HarborColors.Ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (theme.blurb.isNotBlank()) {
                if (theme.isUser) NameText(theme.blurb, color = HarborColors.InkSubtle, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                else Text(theme.blurb, color = HarborColors.InkSubtle, fontSize = 14.sp, lineHeight = 19.sp)
            }
            if (theme.hasCode) Text("Colours, font and background only: its page layout is for a computer.", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp)).background(if (on) HarborColors.Elevated else HarborColors.Ink).clickable(enabled = !on) { set { it.using(theme.id) } },
                contentAlignment = Alignment.Center,
            ) { Text(if (on) "Active" else "Apply", color = if (on) HarborColors.Ink else HarborColors.Canvas, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            SmallAction(Icons.Rounded.SaveAlt, "Save as a file", rememberThemeExport(theme))
            if (theme.isUser) SmallAction(Icons.Rounded.DeleteOutline, "Remove") {
                scope.launch {
                    // First off the screen, then out of the library: nothing is left pointing at it.
                    set { if (it.themePreset == theme.id) it.using(HarborTheme.DEFAULT_ID) else it }
                    ThemeLibrary.remove(theme.id)
                }
            }
        }
    }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
    }
}

/** Opens the file picker for a theme file, adds it to the library and hands it over. */
@Composable
private fun rememberThemeImport(onDone: (HarborTheme) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val said = try {
                val theme = ThemeLibrary.save(ThemeFiles.parse(withContext(Dispatchers.IO) { read(context, uri) }))
                onDone(theme)
                "${theme.name} ✓"
            } catch (e: CancellationException) {
                throw e
            } catch (e: ThemeFileException) {
                I18n.tr(e.message.orEmpty())
            } catch (e: Exception) {
                I18n.tr("This file isn't a readable theme.")
            }
            I18n.toast(context, said, Toast.LENGTH_LONG).show()
        }
    }
    return { runCatching { launcher.launch("*/*") } }
}

private fun read(context: Context, uri: Uri): String {
    val out = java.io.ByteArrayOutputStream()
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > ThemeFiles.MAX_BYTES) throw ThemeFileException("That theme file is too large.")
        }
    } ?: throw ThemeFileException("This file isn't a readable theme.")
    return out.toString("UTF-8")
}

/** Saves the theme as a file Harbor on a computer opens too. */
@Composable
private fun rememberThemeExport(theme: HarborTheme): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { (context.contentResolver.openOutputStream(uri) ?: error("closed")).use { it.write(ThemeFiles.export(theme).toByteArray()) } }.isSuccess
            }
            I18n.toast(context, I18n.tr(if (saved) "Theme saved" else "Couldn't save the theme"), Toast.LENGTH_SHORT).show()
        }
    }
    val name = theme.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "theme" }
    return { runCatching { launcher.launch("$name.harbortheme.json") } }
}

/** Keeps the palette in the editor as a theme of its own, to share or go back to. */
@Composable
internal fun SaveAsThemeDialog(colors: CustomColors, settings: AppSettings, set: SetSettings, onClose: (done: Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var blurb by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Dialog(onDismissRequest = { onClose(false) }) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Save as a new theme", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            HTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            HTextField(blurb, { blurb = it.take(160) }, Modifier.fillMaxWidth(), label = { Text("A short line about it") }, singleLine = true)
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HGhostButton(onClick = { onClose(false) }) { Text("Cancel") }
                HButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch {
                        try {
                            val theme = ThemeLibrary.save(
                                HarborLook.custom(colors).copy(
                                    id = "${HarborTheme.USER_PREFIX}made-${System.currentTimeMillis().toString(36)}", name = name.trim(), blurb = blurb.trim(),
                                    fontPair = settings.fontPair.takeUnless { it.startsWith("file:") },
                                ),
                            )
                            set { it.using(theme.id) }
                            onClose(true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            I18n.toast(context, I18n.tr("Couldn't save the theme"), Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Save") }
            }
        }
    }
}
