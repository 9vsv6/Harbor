package app.harbor.android.ui.theme

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.AppSettings
import app.harbor.android.data.theme.CssColor
import app.harbor.android.data.theme.CustomColors
import app.harbor.android.data.theme.HarborTheme
import app.harbor.android.data.theme.ThemeLibrary
import app.harbor.android.data.theme.ThemePresets
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.CardRow
import app.harbor.android.ui.ColorSwatches
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HDangerButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.HarborHeading
import app.harbor.android.ui.RowText
import app.harbor.android.ui.SettingsFlow
import app.harbor.android.ui.TickSlider
import coil.compose.AsyncImage

/** theme-panel.tsx's tabs, without Window (a computer's title bar) and Ambience (hover animations, sounds). */
private enum class ThemeTab(val label: String) {
    Theme("Theme"), Yours("Your themes"), Library("My library"), Logo("Logo & icon"), Type("Typography"), Interface("Interface")
}

private val ACCENTS = listOf(0xFFF0A35E, 0xFFE57373, 0xFFF06292, 0xFFBA68C8, 0xFF7986CB, 0xFF4FC3F7, 0xFF4DB6AC, 0xFF81C784, 0xFFDCE775, 0xFFFFD54F)

/** Uses [theme]: its colours, and its background unless you chose a picture of your own. */
internal fun AppSettings.using(id: String): AppSettings = copy(accent = AppSettings.DEFAULT_ACCENT).withTheme { it.copy(themePreset = id) }

/** Harbor's Theme & appearance. */
@Composable
internal fun ThemePage(settings: AppSettings, set: SetSettings) {
    var tab by rememberSaveable { mutableStateOf(ThemeTab.Theme) }
    var community by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) {
        CustomEditor(settings, set) { editing = false }
        return
    }
    BackHandler(enabled = tab != ThemeTab.Theme || community) { if (community) community = false else tab = ThemeTab.Theme }
    Column(Modifier.fromTheTop(tab to community), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        // A phone has it at the top already.
        if (LocalConfiguration.current.screenWidthDp >= 600) Text("Theme & appearance", color = HarborColors.Ink, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        TabRow(tab, community) { community = false; tab = it }
        when {
            community -> CommunityPage(settings, set) { community = false }
            tab == ThemeTab.Theme -> ThemeTabPage(settings, set, onCommunity = { community = true }, onEdit = { editing = true })
            tab == ThemeTab.Yours -> YourThemesTab(settings, set, onLibrary = { tab = ThemeTab.Library }, onStudio = { editing = true })
            tab == ThemeTab.Library -> MyLibraryTab(settings, set, onCommunity = { community = true }, onStudio = { editing = true })
            tab == ThemeTab.Logo -> LogoTab(settings, set)
            tab == ThemeTab.Type -> TypographyTab(settings, set)
            tab == ThemeTab.Interface -> InterfaceTab(settings, set)
        }
    }
}

/** These pages take each other's place in one scrolling settings page: a new [page] is shown from its top, not from where the last one was. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.fromTheTop(page: Any): Modifier {
    val shown = remember { BringIntoViewRequester() }
    LaunchedEffect(page) { shown.bringIntoView(Rect(0f, 0f, 1f, 1f)) }
    return this.bringIntoViewRequester(shown)
}

/** sub-tabs: the page's parts in one line, the open one on a lighter pill. */
@Composable
private fun TabRow(selected: ThemeTab, community: Boolean, onPick: (ThemeTab) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ThemeTab.entries.forEach { t ->
            val on = t == selected && !community
            Row(
                Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) HarborColors.Tint.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { onPick(t) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(t.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                val count = ThemeLibrary.themes.size
                if (t == ThemeTab.Yours && count > 0) Text("$count", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CommunityPage(settings: AppSettings, set: SetSettings, onBack: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        HGhostButton(onClick = onBack) { Text("Back to Theme") }
        CommunityThemes(settings.themePreset) { theme -> set { it.using(theme.id) } }
    }
}

// ---------------- Theme ----------------

@Composable
private fun ThemeTabPage(settings: AppSettings, set: SetSettings, onCommunity: () -> Unit, onEdit: () -> Unit) {
    CommunityCard(onCommunity)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HarborHeading("Theme", "Pick a look. Every color and surface updates instantly.")
        TileGrid(ThemePresets.own.size + 1) { index, tile ->
            ThemePresets.own.getOrNull(index)?.let { p -> PresetTile(p, settings.themePreset == p.id, tile) { set { it.using(p.id) } } }
                ?: CustomTile(settings, tile, onUse = { set { it.using(HarborTheme.CUSTOM_ID) } }, onEdit = onEdit)
        }
        val current = HarborLook.theme
        if (ThemePresets.own.none { it.id == current.id } && current.id != HarborTheme.CUSTOM_ID) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
            Text("In use:", color = HarborColors.InkMuted, fontSize = 15.sp)
            NameText(current.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    SettingsFlow {
        HarborHeading("Accent colour", "Buttons, progress and highlights. Reset goes back to the theme's own.")
        val own = HarborLook.palette.accent.value.shr(32).toLong() and 0xFFFFFFFFL
        val shown = if (settings.accent == AppSettings.DEFAULT_ACCENT) own else settings.accent
        ColorSwatches(ACCENTS, shown, if (settings.accent == AppSettings.DEFAULT_ACCENT) own else AppSettings.DEFAULT_ACCENT) { c -> set { it.copy(accent = c) } }
    }
    if (HarborGlass.on) SettingsFlow {
        // display-section.tsx, Liquid Glass.
        HarborHeading("Liquid Glass", "Frosted, refractive surfaces on Harbor's floating controls.")
        RowText("Glass blur", "How much the surface blurs what is behind it.")
        TickSlider(settings.glassBlur, (0..10).map { it * 2f }, { "${it.toInt()}px" }, 8f) { v -> set { s -> s.withTheme { it.copy(glassBlur = v) } } }
        RowText("Glass tint", "How much theme color the surface carries.")
        TickSlider(settings.glassTint, (0..10).map { it * 10f }, { "${it.toInt()}%" }, 30f) { v -> set { s -> s.withTheme { it.copy(glassTint = v) } } }
    }
    BackgroundPicker(settings, set)
}

/** market-cta.tsx: the way into the community's themes, some of them fanned out at its end. */
@Composable
private fun CommunityCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 92.dp).glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft).clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Browse community themes", color = HarborColors.Ink, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("Fresh looks shared by the Harbor community", color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 20.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy((-26).dp)) {
            (ThemePresets.featured + ThemePresets.own).take(if (LocalConfiguration.current.screenWidthDp >= 600) 4 else 2).forEach { t ->
                AsyncImage(
                    t.preview, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 62.dp, height = 42.dp).clip(RoundedCornerShape(7.dp)).border(2.dp, HarborColors.Elevated, RoundedCornerShape(7.dp)),
                )
            }
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
    }
}

/** Tiles in two to four columns, as wide as the page allows. */
@Composable
internal fun TileGrid(count: Int, narrow: androidx.compose.ui.unit.Dp = 0.dp, tile: @Composable (index: Int, Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val columns = when { maxWidth < narrow -> 1; maxWidth < 620.dp -> 2; maxWidth < 1000.dp -> 3; else -> 4 }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (0 until count).chunked(columns).forEach { row ->
            Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private fun css(color: String) = Color(CssColor.parse(color) ?: 0xFF25262A.toInt())

@Composable
private fun PresetTile(theme: HarborTheme, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (page, panel, ink) = theme.swatch.map(::css)
    // The third colour is some themes' accent, which can be too dark to read small.
    val quiet = Color(CssColor.legible(ink.copy(alpha = 0.7f).compositeOver(page).toArgb(), page.toArgb(), android.graphics.Color.WHITE, 4.5))
    LookTile(page, panel, ink, on, modifier, onClick) {
        // A preset's name is Harbor's, its line is a sentence.
        NameText(theme.name, color = ink, fontSize = 16.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(theme.blurb, color = quiet, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** color-theme-body.tsx: a tile in the theme's own colours, a dot at its corner that is ticked on the one in use. */
@Composable
private fun LookTile(
    page: Color, panel: Color, ink: Color, on: Boolean, modifier: Modifier, onClick: () -> Unit,
    corner: @Composable () -> Unit = {}, words: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.heightIn(min = 148.dp).clip(shape).background(page)
            .drawBehind { drawRect(Brush.verticalGradient(listOf(panel, page), endY = size.height * 0.4f), size = size.copy(height = size.height * 0.4f)) }
            .border(if (on) 1.5.dp else 1.dp, if (on) HarborColors.Ink else HarborColors.EdgeSoft, shape).clickable(onClick = onClick).padding(14.dp),
    ) {
        Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Rounded.Check, "Selected", tint = page, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(top = 38.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { words() }
        Box(Modifier.align(Alignment.BottomEnd)) { corner() }
    }
}

@Composable
private fun CustomTile(settings: AppSettings, modifier: Modifier, onUse: () -> Unit, onEdit: () -> Unit) {
    val colors = settings.themeColors
    if (colors != null) {
        val ink = css(colors.ink)
        LookTile(css(colors.canvas), css(colors.raised), ink, settings.themePreset == HarborTheme.CUSTOM_ID, modifier, onUse, corner = {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(css(colors.elevated)).border(1.dp, css(colors.edge).copy(alpha = 0.55f), CircleShape).clickable(onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Edit, "Edit custom theme", tint = ink, modifier = Modifier.size(18.dp)) }
        }) { Text("Custom", color = ink, fontSize = 16.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold) }
        return
    }
    val edge = HarborColors.Edge
    Column(
        modifier.heightIn(min = 148.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated)
            .drawBehind { drawRoundRect(edge, cornerRadius = CornerRadius(10.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))) }
            .clickable(onClick = onEdit).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(HarborColors.Raised), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, null, tint = HarborColors.Ink, modifier = Modifier.size(22.dp))
        }
        Text("Custom", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
        Text("Build your own palette", color = HarborColors.InkSubtle, fontSize = 14.sp, lineHeight = 19.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** background-picker.tsx: a wallpaper behind the app, and how much of the theme lies over it. */
@Composable
private fun BackgroundPicker(settings: AppSettings, set: SetSettings) = SettingsFlow {
    HarborHeading("Background image", "Drop a wallpaper behind the app. The dim slider keeps text readable.")
    val image = settings.themeBackground
    val picker = rememberPicturePicker("background", 2560, opaque = true) { path ->
        image?.let { java.io.File(it).delete() }
        set { s -> s.withTheme { it.copy(themeBackground = path) } }
    }
    Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated)) {
        if (image != null) {
            AsyncImage(java.io.File(image), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (HarborLook.palette.light) 0f else 0.45f)))
            Box(Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = settings.themeBackgroundDim)))
        } else Column(Modifier.align(Alignment.Center).padding(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Image, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(32.dp))
            Text("No background image", color = HarborColors.InkSubtle, fontSize = 15.sp)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Tonight's picks", color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
            Text("Both serif and body text should stay legible at this dim.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HButton(onClick = picker.pick, enabled = !picker.busy) { Text(if (picker.busy) "Compressing…" else if (image != null) "Replace image" else "Choose image") }
        if (image != null) HGhostButton(onClick = {
            set { s -> s.withTheme { it.copy(themeBackground = null) } }
            java.io.File(image).delete()
        }) { Text("Remove") }
    }
    if (image != null) {
        RowText("Dim overlay", "0% shows the raw image. 100% covers it with the theme color. 60-80% is the readable sweet spot.")
        TickSlider(settings.themeBackgroundDim, (0..20).map { it / 20f }, { "${kotlin.math.round(it * 100).toInt()}%" }, 0.65f) { v -> set { s -> s.withTheme { it.copy(themeBackgroundDim = v) } } }
    }
}

// ---------------- Custom ----------------

private class ColorField(val group: String, val label: String, val hint: String, val get: (CustomColors) -> String, val put: (CustomColors, String) -> CustomColors)

private val COLOR_FIELDS = listOf(
    ColorField("Surfaces", "Background", "Page base.", { it.canvas }) { c, v -> c.copy(canvas = v) },
    ColorField("Surfaces", "Surface", "Slightly lighter than background.", { it.surface }) { c, v -> c.copy(surface = v) },
    ColorField("Surfaces", "Elevated", "Cards, panels.", { it.elevated }) { c, v -> c.copy(elevated = v) },
    ColorField("Surfaces", "Raised", "Highlighted blocks.", { it.raised }) { c, v -> c.copy(raised = v) },
    ColorField("Text", "Text", "Primary copy.", { it.ink }) { c, v -> c.copy(ink = v) },
    ColorField("Text", "Muted text", "Secondary copy.", { it.inkMuted }) { c, v -> c.copy(inkMuted = v) },
    ColorField("Text", "Subtle text", "Captions, eyebrows.", { it.inkSubtle }) { c, v -> c.copy(inkSubtle = v) },
    ColorField("Lines", "Border", "Used at 55% / 25% alpha.", { it.edge }) { c, v -> c.copy(edge = v) },
    ColorField("Accents", "Accent", "Highlight, progress.", { it.accent }) { c, v -> c.copy(accent = v) },
    ColorField("Accents", "Danger", "Errors, destructive.", { it.danger }) { c, v -> c.copy(danger = v) },
)

/** custom-editor.tsx: your own palette, on the whole app while you edit it. */
@Composable
private fun CustomEditor(settings: AppSettings, set: SetSettings, onClose: () -> Unit) {
    val saved = settings.themeColors ?: CustomColors()
    var draft by remember { mutableStateOf(saved) }
    var picking by remember { mutableStateOf<ColorField?>(null) }
    var naming by remember { mutableStateOf(false) }
    SideEffect { HarborLook.trying = HarborLook.custom(draft) }
    DisposableEffect(Unit) { onDispose { HarborLook.trying = null } }
    BackHandler(onBack = onClose)
    Column(Modifier.fromTheTop(Unit), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Custom", color = HarborColors.Ink, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
        EditorButtons(
            canDelete = settings.themeColors != null, changed = draft != saved, onBack = onClose,
            onDelete = {
                set { s -> s.withTheme { it.copy(themeColors = null, themePreset = if (it.themePreset == HarborTheme.CUSTOM_ID) HarborTheme.DEFAULT_ID else it.themePreset) } }
                onClose()
            },
            onReset = { draft = saved },
            onShare = { naming = true },
            onSave = {
                set { s -> s.using(HarborTheme.CUSTOM_ID).withTheme { it.copy(themeColors = draft) } }
                onClose()
            },
        )
        COLOR_FIELDS.groupBy { it.group }.forEach { (group, fields) ->
            SettingsFlow {
                HarborHeading(group)
                fields.forEach { field ->
                    CardRow({ picking = field }) {
                        RowText(field.label, field.hint, Modifier.weight(1f).padding(end = 12.dp))
                        ColorChip(field.get(draft))
                    }
                }
            }
        }
        Text(
            "Live preview is on. Save keeps what you've picked as your Custom theme. Reset reverts the editor to the saved palette.",
            color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 21.sp,
        )
    }
    picking?.let { field -> ColorDialog(field.label, field.get(draft), { draft = field.put(draft, it) }) { picking = null } }
    if (naming) SaveAsThemeDialog(draft, settings, set) { done -> naming = false; if (done) onClose() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorButtons(canDelete: Boolean, changed: Boolean, onBack: () -> Unit, onDelete: () -> Unit, onReset: () -> Unit, onShare: () -> Unit, onSave: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HButton(onClick = onSave) { Text("Save") }
        HGhostButton(onClick = onShare) { Text("Save as a new theme") }
        HGhostButton(onClick = onReset, enabled = changed) { Text("Reset") }
        HGhostButton(onClick = onBack) { Text("Cancel") }
        if (canDelete) HDangerButton(onClick = onDelete) { Text("Delete") }
    }
}

@Composable
private fun ColorChip(hex: String) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(css(hex)).border(1.dp, HarborColors.Edge, CircleShape))
        NameText(hex.uppercase(), color = HarborColors.Ink, fontSize = 14.sp)
    }
}

/** color-picker.tsx: shade square, hue strip and the hex value; the app follows the finger. */
@Composable
internal fun ColorDialog(title: String, hex: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    // Kept apart from the hex: a grey has no hue of its own to come back to.
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(CssColor.parse(hex) ?: 0, it) } }
    var hue by remember { mutableStateOf(hsv[0]) }
    var full by remember { mutableStateOf(hsv[1]) }
    var bright by remember { mutableStateOf(hsv[2]) }
    var typed by remember { mutableStateOf(hex) }
    fun send() { CssColor.toHex(android.graphics.Color.HSVToColor(floatArrayOf(hue, full, bright))).let { typed = it; onChange(it) } }
    Dialog(onDismissRequest = onDone) {
        Column(
            Modifier.widthIn(max = 360.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            // Colour goes the same way in every language.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                BoxWithConstraints(
                    Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color.hsv(hue, 1f, 1f)).background(Brush.horizontalGradient(listOf(Color.White, Color.Transparent))).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        .semantics { contentDescription = "Shade" }
                        .dragTo { x, y -> full = x; bright = 1f - y; send() },
                ) {
                    Box(
                        Modifier.offset(maxWidth * full - 10.dp, maxHeight * (1f - bright) - 10.dp).size(20.dp).border(2.5.dp, Color.White, CircleShape).border(1.dp, Color.Black.copy(alpha = 0.4f), CircleShape),
                    )
                }
                BoxWithConstraints(
                    Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp)).background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }))
                        .semantics { contentDescription = "Hue" }.dragTo { x, _ -> hue = (x * 360f).coerceAtMost(359.9f); send() },
                ) {
                    Box(Modifier.offset((maxWidth - 28.dp) * (hue / 360f)).size(28.dp).padding(2.dp).border(3.dp, Color.White, CircleShape))
                }
            }
            HTextField(typed, { value ->
                typed = value.take(7)
                CssColor.parse(typed.let { if (it.startsWith("#")) it else "#$it" })?.takeIf { typed.removePrefix("#").length == 6 }?.let { c ->
                    val v = FloatArray(3).also { android.graphics.Color.colorToHSV(c, it) }
                    if (v[1] > 0f) hue = v[0]
                    full = v[1]; bright = v[2]
                    onChange(CssColor.toHex(c))
                }
            }, Modifier.fillMaxWidth(), label = { Text("#RRGGBB") }, singleLine = true)
            HButton(onClick = onDone, modifier = Modifier.align(Alignment.End)) { Text("Done") }
        }
    }
}

/** Where the finger is, as parts of the area's width and height. */
private fun Modifier.dragTo(onMove: (Float, Float) -> Unit): Modifier = this
    .pointerInput(Unit) { detectTapGestures { onMove((it.x / size.width).coerceIn(0f, 1f), (it.y / size.height).coerceIn(0f, 1f)) } }
    .pointerInput(Unit) {
        detectDragGestures { change, _ ->
            change.consume()
            onMove((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
        }
    }
