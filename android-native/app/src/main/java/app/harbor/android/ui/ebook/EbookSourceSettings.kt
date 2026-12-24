package app.harbor.android.ui.ebook

import android.content.Context
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.EbookExtensions
import app.harbor.android.data.ebook.EbookMetadata
import app.harbor.android.data.ebook.EbookReaderSettings
import app.harbor.android.data.ebook.EbookSource
import app.harbor.android.data.ebook.EbookState
import app.harbor.android.data.ebook.EbookTranslation
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/*
 * Harbor PC's eBook source settings page (src/views/ebook/ebook-sources-panel.tsx and its CSS):
 * the eBooks gear opens it. Back and Done, the heading with Connected / Repositories counts, a
 * contents rail (Library, Metadata & translation, Extensions) beside three sections.
 */

private val Danger = Color(0xFFE5484D)
private val GUTENBERG = EbookSource("gutenberg", "Project Gutenberg", "gutendex", "https://gutendex.com")

/** ebook-sources-panel.tsx's translation languages: the app's UI languages (lib/i18n/languages.ts). */
private val TRANSLATE_TO = listOf(
    "en" to ("English" to "English"), "ar" to ("Arabic" to "العربية"), "fr" to ("French" to "Français"),
    "de" to ("German" to "Deutsch"), "hi" to ("Hindi" to "हिन्दी"), "it" to ("Italian" to "Italiano"),
    "ja" to ("Japanese" to "日本語"), "ko" to ("Korean" to "한국어"), "pl" to ("Polish" to "Polski"),
    "ru" to ("Russian" to "Русский"), "es" to ("Spanish" to "Español"), "tr" to ("Turkish" to "Türkçe"),
    "vi" to ("Vietnamese" to "Tiếng Việt"),
)

private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun configOf(source: EbookSource): JsonObject =
    runCatching { app.harbor.android.data.Net.json.parseToJsonElement(source.config).jsonObject }.getOrDefault(JsonObject(emptyMap()))
private fun initials(name: String) = name.replace(Regex("[^A-Za-z0-9]"), "").take(2).uppercase()

@Composable
internal fun EbookSourceSettingsPage(
    repository: Repository,
    state: EbookState,
    onBack: () -> Unit,
    onAdd: (EbookSource) -> Unit,
    onRemove: (EbookSource) -> Unit,
    onSaveRepo: (String) -> Unit,
    onRemoveRepo: (String) -> Unit,
    onFolder: () -> Unit,
) {
    val installed = state.sources.filter { it.kind == "plugin" }
    val sources = state.sources.filter { it.kind != "plugin" }
    val total = sources.size + installed.size
    // Done sits in the top corner, where a tablet's floating search bar would cover it.
    androidx.compose.runtime.DisposableEffect(Unit) {
        app.harbor.android.ui.manga.MangaChrome.ownHeader++
        onDispose { app.harbor.android.ui.manga.MangaChrome.ownHeader-- }
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // Where each section starts inside the scrolling column, for the contents rail.
    val sectionTops = remember { mutableStateMapOf<String, Int>() }
    var workspaceTop by remember { mutableIntStateOf(0) }
    var viewportTop by remember { mutableIntStateOf(0) }
    fun mark(id: String) = Modifier.onGloballyPositioned { sectionTops[id] = it.positionInRoot().y.toInt() + scroll.value - viewportTop }
    var workspaceHeight by remember { mutableIntStateOf(0) }
    var railHeight by remember { mutableIntStateOf(0) }
    var jumped by remember { mutableStateOf<String?>(null) }
    val ids = listOf("library", "intelligence", "extensions")
    // ebook-sources-panel.tsx: the section whose top passed the reading line, the last one at the end.
    val active by remember {
        derivedStateOf {
            val line = scroll.value + with(density) { 100.dp.roundToPx() }
            if (scroll.maxValue > 0 && scroll.value >= scroll.maxValue - 2) "extensions"
            else ids.lastOrNull { id -> (sectionTops[id] ?: Int.MAX_VALUE) <= line } ?: "library"
        }
    }
    LaunchedEffect(scroll.isScrollInProgress) { if (scroll.isScrollInProgress) jumped = null }
    fun jumpTo(id: String) {
        jumped = id
        val top = (sectionTops[id] ?: return) - with(density) { 24.dp.roundToPx() }
        scope.launch { scroll.animateScrollTo(top.coerceAtLeast(0)) }
    }
    val contents = listOf(
        Triple("library", "Library", "$total connected"),
        Triple("intelligence", "Metadata & translation", null),
        Triple("extensions", "Extensions", "${state.repoUrls.size} repositories"),
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(HarborColors.Canvas).onGloballyPositioned { viewportTop = it.positionInRoot().y.toInt() }) {
        val side = maxWidth >= 640.dp
        val railWidth = if (maxWidth > 900.dp) 196.dp else 160.dp
        val gap = if (maxWidth > 900.dp) 36.dp else 24.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding()
                .padding(horizontal = if (side) 32.dp else 20.dp).padding(top = 12.dp, bottom = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 1080.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.height(40.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp))
                        Text("Back", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.weight(1f))
                    if (total > 0) SourceButton("Done", primary = true, modifier = Modifier.widthIn(min = 80.dp), onClick = onBack)
                }
                // Heading, description and the source overview.
                Column(
                    Modifier.fillMaxWidth().bottomRule().padding(top = 28.dp, bottom = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("eBook source settings", color = HarborColors.Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 33.sp)
                    Text(
                        "Connect books you own, reading sources, and metadata services. Harbor keeps the shelf coherent while every source stays under your control.",
                        color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.widthIn(max = 672.dp),
                    )
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Stat(total, "Connected")
                        Stat(state.repoUrls.size, "Repositories")
                    }
                }

                val rail: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            contents.forEach { (id, label, sub) ->
                                val on = (jumped ?: active) == id
                                Column(
                                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                                        .background(if (on) HarborColors.Elevated else Color.Transparent)
                                        .clickable { jumpTo(id) }.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                                    sub?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp)) }
                                }
                            }
                        }
                        Row(
                            Modifier.padding(top = 20.dp).fillMaxWidth().topRule().padding(horizontal = 12.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(top = 2.dp).size(17.dp))
                            Text("Harbor never hosts your books.", color = HarborColors.InkMuted, fontSize = 12.sp, lineHeight = 19.sp)
                        }
                    }
                }
                val sections: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(40.dp)) {
                        WorkspaceSection(
                            "Library sources", "Manage every place Harbor can read from, whether it lives on disk or across the web.",
                            Modifier.then(mark("library")),
                        ) {
                            if (installed.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SectionLabel("Installed sources")
                                Column(Modifier.fillMaxWidth().bottomRule()) {
                                    installed.forEachIndexed { i, source ->
                                        if (i > 0) Rule()
                                        InstalledSourceRow(source, onToggle = { onAdd(source.copy(enabled = !source.enabled)) }, onRemove = { onRemove(source) })
                                    }
                                }
                            }
                            if (sources.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SectionLabel("Your sources")
                                sources.forEach { source -> SourceRow(source) { onRemove(source) } }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SectionLabel("Bring your own")
                                GutenbergQuickAdd(added = sources.any { it.kind == "gutendex" }) { onAdd(GUTENBERG) }
                                LocalFolder(onFolder)
                            }
                        }
                        WorkspaceSection(
                            "Metadata & translation", "Shape the metadata and reading language Harbor uses without changing your original files.",
                            Modifier.topRule().padding(top = 32.dp).then(mark("intelligence")),
                        ) {
                            EbookMetadataAndTranslation(repository)
                        }
                        WorkspaceSection(
                            "Extensions", "Add eBook sources from a repository you trust.",
                            Modifier.topRule().padding(top = 32.dp).then(mark("extensions")),
                        ) {
                            Extensions(state, onAdd, onRemove, onSaveRepo, onRemoveRepo)
                        }
                    }
                }

                if (side) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 28.dp)
                            .onGloballyPositioned { workspaceTop = it.positionInParent().y.toInt(); workspaceHeight = it.size.height },
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        // position: sticky; top: 20px — the rail stays in view while the sections scroll.
                        val stick = with(density) { 20.dp.roundToPx() }
                        val shift = (scroll.value - workspaceTop + stick).coerceIn(0, (workspaceHeight - railHeight).coerceAtLeast(0))
                        rail(Modifier.width(railWidth).offset { IntOffset(0, shift) }.onSizeChanged { railHeight = it.height })
                        sections(Modifier.weight(1f))
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 28.dp).onGloballyPositioned { workspaceTop = it.positionInParent().y.toInt() },
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        rail(Modifier.fillMaxWidth())
                        sections(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(value: Int, label: String) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$value", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = HarborColors.InkMuted, fontSize = 13.sp)
    }
}

@Composable
private fun WorkspaceSection(title: String, description: String, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(description, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp).widthIn(max = 672.dp))
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) { content() }
    }
}

@Composable
private fun SectionLabel(text: String) = Text(text, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

private fun Modifier.bottomRule() = drawBehind {
    drawLine(HarborColors.EdgeSoft, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
}
private fun Modifier.topRule() = drawBehind { drawLine(HarborColors.EdgeSoft, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx()) }

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))

/** .ebook-source-button: 40 dp, 8 dp corners; primary is ink on canvas. */
@Composable
private fun SourceButton(
    label: String,
    primary: Boolean = false,
    icon: ImageVector? = null,
    busy: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val fg = if (primary) HarborColors.Canvas else if (danger) Danger else HarborColors.Ink
    Row(
        modifier.height(40.dp).clip(RoundedCornerShape(8.dp)).background(if (primary) HarborColors.Ink else HarborColors.Elevated)
            .clickable(enabled = enabled && !busy, onClick = onClick).padding(horizontal = 16.dp)
            .let { if (enabled) it else it.then(Modifier) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val tint = if (enabled) fg else fg.copy(alpha = 0.5f)
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp)
        else icon?.let { Icon(it, null, tint = tint, modifier = Modifier.size(17.dp)) }
        Text(label, color = tint, fontSize = 14.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun SourceIconButton(icon: ImageVector, label: String, danger: Boolean = false, spin: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (spin) CircularProgressIndicator(Modifier.size(15.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
        else Icon(icon, label, tint = (if (danger) Danger.copy(alpha = 0.9f) else HarborColors.InkMuted).copy(alpha = if (enabled) 1f else 0.5f), modifier = Modifier.size(18.dp))
    }
}

/** .ebook-source-switch: 44 × 26, ink when on, a canvas knob. */
@Composable
private fun SourceSwitch(checked: Boolean, label: String, onToggle: () -> Unit) {
    val knob by androidx.compose.animation.core.animateDpAsState(if (checked) 21.dp else 3.dp, label = "knob")
    Box(
        Modifier.size(width = 44.dp, height = 26.dp).clip(CircleShape).background(if (checked) HarborColors.Ink else HarborColors.Raised)
            .clickable(onClickLabel = label, onClick = onToggle),
    ) {
        Box(Modifier.offset(x = knob, y = 3.dp).size(20.dp).clip(CircleShape).background(HarborColors.Canvas))
    }
}

/** .ebook-source-input: 40 dp, elevated, a muted border while focused. */
@Composable
private fun SourceInput(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier.height(40.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated)
            .border(BorderStroke(1.dp, if (focused) HarborColors.InkMuted else Color.Transparent), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value, onChange, singleLine = true, interactionSource = interaction,
            textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.sp),
            cursorBrush = SolidColor(HarborColors.Accent),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** TranslationSelect: a field-styled button opening a list with the choice ticked. */
@Composable
private fun SourceSelect(label: String, value: String, options: List<Triple<String, String, String?>>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == value } ?: options.firstOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Box {
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated)
                    .border(1.dp, if (open) HarborColors.InkMuted else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { open = !open }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(selected?.second ?: "Loading models…", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (open) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(open, { open = false }, containerColor = HarborColors.Elevated, modifier = Modifier.heightIn(max = 320.dp)) {
                options.forEach { (id, name, sub) ->
                    val on = id == value
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(name, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                                sub?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.sp) }
                            }
                        },
                        trailingIcon = if (on) ({ Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp)) }) else null,
                        onClick = { onChange(id); open = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorLine(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.padding(top = 2.dp).size(15.dp))
        Text(text, color = Danger, fontSize = 12.5.sp, lineHeight = 19.sp)
    }
}

// ---------------- Library ----------------

@Composable
private fun LetterIcon(name: String, icon: String = "") {
    var loaded by remember(icon) { mutableStateOf(false) }
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        if (icon.startsWith("http")) AsyncImage(icon, null, contentScale = ContentScale.Fit, onSuccess = { loaded = true }, modifier = Modifier.fillMaxSize())
        if (!loaded) Text(initials(name), color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun InstalledSourceRow(source: EbookSource, onToggle: () -> Unit, onRemove: () -> Unit) {
    val config = remember(source.config) { configOf(source) }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LetterIcon(source.name, config.text("icon"))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(source.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(extensionLine(config), color = HarborColors.InkMuted, fontSize = 12.5.sp)
        }
        SourceSwitch(source.enabled, "Enable ${source.name}", onToggle)
        SourceIconButton(Icons.Rounded.DeleteOutline, app.harbor.android.i18n.I18n.with("Remove {name}", source.name), danger = true, onClick = onRemove)
    }
}

@Composable
private fun SourceRow(source: EbookSource, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().bottomRule().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        when (source.kind) {
            "gutendex" -> GutenbergMark()
            "openlibrary", "anilist" -> AsyncImage("file:///android_asset/ebook/${source.kind}.png", null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
            else -> Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                Icon(if (source.kind == "local") Icons.Rounded.FolderOpen else Icons.Rounded.Description, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(source.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(source.location, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(if (source.kind == "local") "Folder" else "Site", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        SourceIconButton(Icons.Rounded.DeleteOutline, app.harbor.android.i18n.I18n.with("Remove {name}", source.name), danger = true, onClick = onRemove)
    }
}

@Composable
private fun GutenbergMark() {
    AsyncImage("file:///android_asset/ebook/gutenberg.png", null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
}

@Composable
private fun AddRow(enabled: Boolean = true, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().bottomRule().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }
}

@Composable
private fun GutenbergQuickAdd(added: Boolean, onAdd: () -> Unit) {
    AddRow(enabled = !added, onClick = onAdd) {
        GutenbergMark()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Project Gutenberg", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("75,000 free public domain books, no account needed", color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (added) Icons.Rounded.Check else Icons.Rounded.Add, if (added) "Added" else "Add", tint = HarborColors.InkMuted, modifier = Modifier.size(36.dp).padding(9.dp))
    }
}

@Composable
private fun LocalFolder(onChoose: () -> Unit) {
    var tutorial by remember { mutableStateOf(false) }
    AddRow(onClick = { tutorial = true }) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.FolderOpen, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Local folder", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("Read eBook files you already have", color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.Add, "Add", tint = HarborColors.InkMuted, modifier = Modifier.size(36.dp).padding(9.dp))
    }
    if (tutorial) Dialog(onDismissRequest = { tutorial = false }) {
        Column(
            Modifier.widthIn(max = 448.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text("Add a local folder", color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).clickable { tutorial = false },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp)) }
            }
            Text(
                "Pick one library folder. Each subfolder is one eBook. Put its files inside as TXT, Markdown, HTML, EPUB, or PDF and optionally add a cover image.",
                color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp,
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TreeLine(0, Icons.Rounded.FolderOpen, "My eBooks", HarborColors.InkMuted, HarborColors.InkMuted, bold = false)
                TreeLine(1, Icons.Rounded.Folder, "Lord of Mysteries", HarborColors.Accent, HarborColors.Ink, bold = true)
                TreeLine(2, Icons.Rounded.Description, "Volume 1.epub", HarborColors.InkMuted, HarborColors.InkMuted, bold = false)
                TreeLine(2, Icons.Rounded.Description, "Chapter 2.txt", HarborColors.InkMuted, HarborColors.InkMuted, bold = false)
                TreeLine(2, Icons.Rounded.MenuBook, "cover.jpg", HarborColors.InkMuted, HarborColors.InkMuted, bold = false)
            }
            SourceButton("Choose folder", primary = true, icon = Icons.Rounded.FolderOpen, modifier = Modifier.fillMaxWidth()) {
                tutorial = false
                onChoose()
            }
        }
    }
}

@Composable
private fun TreeLine(depth: Int, icon: ImageVector, label: String, iconTint: Color, color: Color, bold: Boolean) {
    Row(Modifier.padding(start = (depth * 24).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(16.dp))
        Text(label, color = color, fontSize = 13.5.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
}

// ---------------- Metadata & translation ----------------

/** PC's "Metadata & translation" section, shared by this page and the eBook sources page. */
@Composable
internal fun EbookMetadataAndTranslation(repository: Repository) {
    MetadataProviders(repository)
    Translation(repository)
}

@Composable
private fun MetadataProviders(repository: Repository) {
    val settings by repository.settings.collectAsState()
    var key by remember { mutableStateOf(settings.ebookReader.googleBooksApiKey) }
    var phase by remember { mutableStateOf("idle") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun save() {
        if (phase == "testing") return
        phase = "testing"; error = ""
        scope.launch {
            try {
                EbookMetadata.validateGoogleBooksApiKey(key)
                repository.updateSettings { it.copy(ebookReader = it.ebookReader.copy(googleBooksApiKey = key)) }
                phase = "saved"
                kotlinx.coroutines.delay(1600)
                if (phase == "saved") phase = "idle"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = failure.message ?: "Could not validate this API key."
                phase = "error"
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("Metadata")
        Column(Modifier.fillMaxWidth().bottomRule().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text("Google Books", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Add a Google Books API key for book titles, covers, authors, and descriptions. Wikidata works automatically as the final metadata fallback.",
                    color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceInput(key, { key = it; phase = "idle"; error = "" }, "Google Books API key", Modifier.weight(1f), password = true, onDone = ::save)
                SourceButton(
                    when (phase) { "testing" -> "Testing"; "saved" -> "Saved"; else -> "Save" },
                    primary = true, icon = Icons.Rounded.Check, busy = phase == "testing", modifier = Modifier.widthIn(min = 120.dp), onClick = ::save,
                )
            }
            if (error.isNotEmpty()) ErrorLine(error)
        }
    }
}

@Composable
private fun Translation(repository: Repository) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val stored by repository.settings.collectAsState()
    // PC keeps edits in the form until Save (which turns translation on); the switch saves at once here.
    var draft by remember { mutableStateOf(stored.ebookReader) }
    var saved by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun persist(next: EbookReaderSettings) = repository.updateSettings { s ->
        s.copy(ebookReader = s.ebookReader.copy(
            translationEnabled = next.translationEnabled, translationApiKey = next.translationApiKey,
            translationModel = next.translationModel, translationLanguage = next.translationLanguage,
        ))
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("Translation")
        Column(Modifier.fillMaxWidth().bottomRule().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SourceSelect(
                "Translate to", draft.translationLanguage,
                TRANSLATE_TO.map { (code, names) -> Triple(code, names.first, names.second) },
            ) { draft = draft.copy(translationLanguage = it); persist(draft) }
            Text(
                "Translation runs when a chapter opens and keeps the original if a request fails or is truncated.",
                color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 19.sp,
            )
        }
        Column(Modifier.fillMaxWidth().bottomRule().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).border(1.dp, Color(0x1A000000), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    AsyncImage("file:///android_asset/ebook/deepseek.png", null, contentScale = ContentScale.Fit, modifier = Modifier.size(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Translate, null, tint = HarborColors.Ink, modifier = Modifier.size(17.dp))
                        Text("DeepSeek chapter translation", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Sends only the chapter you open to DeepSeek. Volumes, chapters, and metadata stay unchanged.",
                        color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp,
                    )
                }
                SourceSwitch(draft.translationEnabled, "DeepSeek chapter translation") {
                    draft = draft.copy(translationEnabled = !draft.translationEnabled); persist(draft)
                }
            }
            SourceSelect(
                "Model", draft.translationModel.ifBlank { "deepseek-v4-flash" },
                listOf(
                    Triple("deepseek-v4-flash", "DeepSeek V4 Flash", "Fast · recommended for chapters"),
                    Triple("deepseek-v4-pro", "DeepSeek V4 Pro", "Higher quality · slower"),
                ),
            ) { draft = draft.copy(translationModel = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceInput(draft.translationApiKey, { draft = draft.copy(translationApiKey = it) }, "DeepSeek API key (sk-...)", Modifier.weight(1f), password = true)
                SourceButton("Test", icon = Icons.Rounded.AutoAwesome, busy = testing) {
                    testing = true; result = ""
                    scope.launch {
                        result = try {
                            EbookTranslation.translate(context, "harbor-test", "Hello.", "Test", draft.copy(translationApiKey = draft.translationApiKey.trim()))
                            "DeepSeek model is working."
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (failure: Exception) {
                            failure.message ?: "Translation test failed"
                        } finally {
                            testing = false
                        }
                    }
                }
                SourceButton(if (saved) "Saved" else "Save", primary = true, icon = Icons.Rounded.Check) {
                    draft = draft.copy(translationEnabled = true, translationApiKey = draft.translationApiKey.trim())
                    persist(draft)
                    result = ""; saved = true
                    scope.launch { kotlinx.coroutines.delay(1200); saved = false }
                }
            }
            val note = buildAnnotatedString {
                append("Use your API key to Translate Chapters to Your Language. Get a key from the ")
                withStyle(SpanStyle(color = HarborColors.Accent, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)) { append("DeepSeek Platform") }
                append(".")
            }
            Text(note, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 19.sp, modifier = Modifier.clickable { uri.openUri("https://platform.deepseek.com/") })
        }
        if (result.isNotEmpty()) Text(result, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

// ---------------- Extensions ----------------

@Composable
private fun Extensions(
    state: EbookState,
    onAdd: (EbookSource) -> Unit,
    onRemove: (EbookSource) -> Unit,
    onSaveRepo: (String) -> Unit,
    onRemoveRepo: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun add() {
        if (busy || url.isBlank()) return
        busy = true; error = null
        scope.launch {
            try {
                val trimmed = url.trim()
                EbookExtensions.browse(trimmed)
                onSaveRepo(trimmed)
                url = ""
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = "Could not load that eBook extension repository"
            } finally {
                busy = false
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // .ebook-source-legal
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated).padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Balance, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Copyright & third-party sources", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                listOf(
                    "Use extensions only for content you may lawfully access, including public-domain books, licensed content, or uses permitted by law.",
                    "You are responsible for checking copyright status, local law, and each source’s terms.",
                    "Extensions come from repositories you add. Harbor does not verify their content rights. Harbor does not support copyright infringement.",
                ).forEach { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 21.sp) }
            }
        }
        Column(Modifier.fillMaxWidth().bottomRule().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Widgets, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp))
                Text("Add a repository", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SourceInput(url, { url = it }, "https://example.com/ebooks.json", Modifier.weight(1f), onDone = ::add)
                SourceButton("Add", primary = true, icon = Icons.Rounded.Add, busy = busy, enabled = url.isNotBlank(), onClick = ::add)
            }
            Text("Works with Harbor, Mangayomi and LNReader repositories.", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
            error?.let { Text(it, color = Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
        if (state.repoUrls.isEmpty()) {
            Text("No repositories yet. Add one above to browse eBook extensions.", color = HarborColors.InkSubtle, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = 4.dp))
        } else state.repoUrls.forEach { repo -> RepoCard(repo, state, onAdd, onRemove) { onRemoveRepo(repo) } }
    }
}

@Composable
private fun RepoCard(url: String, state: EbookState, onAdd: (EbookSource) -> Unit, onRemove: (EbookSource) -> Unit, onRemoveRepo: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plugins by remember(url) { mutableStateOf<List<JsonObject>?>(null) }
    var phase by remember(url) { mutableStateOf("loading") }
    var updating by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf(false) }
    LaunchedEffect(url) {
        phase = "loading"
        phase = try { plugins = EbookExtensions.browse(url); "ready" } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { "error" }
    }
    val host = remember(url) { repositoryName(url) }
    Column(Modifier.fillMaxWidth().bottomRule()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Inventory2, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp)) }
            Text(host, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SourceIconButton(Icons.Rounded.Refresh, "Update repository", spin = updating, enabled = !updating && phase != "loading") {
                updating = true; updateError = false
                scope.launch {
                    try {
                        val next = EbookExtensions.browse(url)
                        val mine = state.sources.filter { it.kind == "plugin" && it.location == url }.associateBy { it.id }
                        for (item in next) {
                            val current = mine["plugin:${item.text("id")}"] ?: continue
                            if (configOf(current).text("version") != item.text("version")) {
                                val kept = configOf(current)["settings"] as? JsonObject
                                onAdd(EbookExtensions.install(context, item, url, kept).copy(enabled = current.enabled))
                            }
                        }
                        plugins = next; phase = "ready"
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        updateError = true
                    } finally {
                        updating = false
                    }
                }
            }
            SourceIconButton(Icons.Rounded.DeleteOutline, "Remove repository", danger = true, onClick = onRemoveRepo)
        }
        if (updateError) {
            Rule()
            Text("Repository update failed.", color = Danger, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        }
        when (phase) {
            "loading" -> {
                Rule()
                Row(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(17.dp), color = HarborColors.InkSubtle, strokeWidth = 2.dp)
                    Text("Loading extensions…", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                }
            }
            "error" -> {
                Rule()
                Row(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.size(16.dp))
                    Text("Could not reach this repository.", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                }
            }
            else -> {
                Rule()
                val list = plugins.orEmpty()
                if (list.isEmpty()) Text("This repository lists no eBook extensions.", color = HarborColors.InkMuted, fontSize = 13.5.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                else ExtensionList(list, { item -> state.sources.any { it.id == "plugin:${item.text("id")}" } }) { i, item ->
                    if (i > 0) Rule()
                    PluginRow(item, url, state.sources.firstOrNull { it.id == "plugin:${item.text("id")}" }, context, onAdd, onRemove)
                }
            }
        }
    }
}

@Composable
private fun PluginRow(item: JsonObject, repoUrl: String, installed: EbookSource?, context: Context, onAdd: (EbookSource) -> Unit, onRemove: (EbookSource) -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val name = item.text("name")
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LetterIcon(name, item.text("icon"))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    append(extensionLine(item))
                    error?.let { withStyle(SpanStyle(color = Danger)) { append(" · $it") } }
                },
                color = HarborColors.InkMuted, fontSize = 12.5.sp,
            )
        }
        if (installed != null) SourceSwitch(installed.enabled, "Enable $name") { onAdd(installed.copy(enabled = !installed.enabled)) }
        SourceButton(
            if (installed != null) "Remove" else "Install",
            primary = installed == null,
            icon = if (installed != null) Icons.Rounded.DeleteOutline else Icons.Rounded.Download,
            busy = busy,
        ) {
            busy = true; error = null
            scope.launch {
                try {
                    if (installed == null) onAdd(EbookExtensions.install(context, item, repoUrl)) else onRemove(installed)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    error = "Install failed"
                } finally {
                    busy = false
                }
            }
        }
    }
}
