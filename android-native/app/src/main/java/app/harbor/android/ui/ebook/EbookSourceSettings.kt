package app.harbor.android.ui.ebook

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.Repository
import app.harbor.android.data.ebook.EbookMetadata
import app.harbor.android.data.ebook.EbookReaderSettings
import app.harbor.android.data.ebook.EbookSource
import app.harbor.android.data.ebook.EbookTranslation
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// Parts of Harbor PC's eBook source settings (src/views/ebook/ebook-sources-panel.tsx) that the Sources & Extensions page shows.

private val Danger = Color(0xFFE5484D)

/** ebook-sources-panel.tsx's translation languages: the app's UI languages (lib/i18n/languages.ts). */
private val TRANSLATE_TO = listOf(
    "en" to ("English" to "English"), "ar" to ("Arabic" to "العربية"), "fr" to ("French" to "Français"),
    "de" to ("German" to "Deutsch"), "hi" to ("Hindi" to "हिन्दी"), "it" to ("Italian" to "Italiano"),
    "ja" to ("Japanese" to "日本語"), "ko" to ("Korean" to "한국어"), "pl" to ("Polish" to "Polski"),
    "ru" to ("Russian" to "Русский"), "es" to ("Spanish" to "Español"), "tr" to ("Turkish" to "Türkçe"),
    "vi" to ("Vietnamese" to "Tiếng Việt"),
)

internal fun configOf(source: EbookSource): JsonObject =
    runCatching { app.harbor.android.data.Net.json.parseToJsonElement(source.config).jsonObject }.getOrDefault(JsonObject(emptyMap()))

@Composable
private fun SectionLabel(text: String) = Text(text, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

private fun Modifier.bottomRule() = drawBehind {
    drawLine(HarborColors.EdgeSoft, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
}
private fun Modifier.topRule() = drawBehind { drawLine(HarborColors.EdgeSoft, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx()) }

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

/** How a folder of books is laid out, before you pick one. */
@Composable
internal fun LocalFolderHelp(onClose: () -> Unit, onChoose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 448.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text("Add a local folder", color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).clickable(onClick = onClose),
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
                onClose()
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

/** .ebook-source-legal: what extensions may be used for. */
@Composable
internal fun EbookLegalNote() = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).padding(16.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Icon(Icons.Rounded.Balance, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(top = 2.dp).size(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Copyright & third-party sources", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        listOf(
            "Use extensions only for content you may lawfully access, including public-domain books, licensed content, or uses permitted by law.",
            "You are responsible for checking copyright status, local law, and each source’s terms.",
            "Extensions come from repositories you add. Harbor does not verify their content rights. Harbor does not support copyright infringement.",
        ).forEach { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 20.sp) }
    }
}
