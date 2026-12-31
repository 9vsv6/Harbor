package app.harbor.android.ui.profile.settings

import app.harbor.android.ui.onPage
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** PC: customization/customization-panel.tsx, customization-editors.tsx and customization-code.tsx. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomizationEditor(actor: ProfileAccount, snapshot: JsonObject, onClose: () -> Unit, onApplied: (JsonObject) -> Unit,
    onBackRequest: ((() -> Unit) -> Unit)? = null) {
    val initial = remember(snapshot.text("handle")) {
        HarborProfileSettings.customization(snapshot).changed("customCss", HarborProfileSettings.stripTheme(snapshot.text("customCss")))
    }
    var stored by rememberSaveable(snapshot.text("handle")) { mutableStateOf(initial.toString()) }
    val form = Net.json.parseToJsonElement(stored).jsonObject
    var preview by rememberSaveable { mutableStateOf(false) }
    var previewMounted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun set(key: String, value: String) { stored = form.changed(key, value).toString() }
    fun flag(key: String, value: Boolean) { stored = form.changed(key, value).toString() }
    fun save() {
        val invalid = validateCustomization(form)
        if (invalid != null) { error = invalid; return }
        busy = true; error = null
        scope.launch {
            profileResult {
                val fresh = actor.read { HarborProfileSettings.read(snapshot.text("handle"), it) }
                var body = form.changed("customCss", HarborProfileSettings.withTheme(form.text("customCss"), HarborProfileSettings.theme(fresh.text("customCss"))))
                listOf("profileFont", "profileFavicon", "pageBgColor", "pageBgImage").forEach { body = body.changed(it, body.text(it).trim()) }
                onApplied(actor.write { HarborProfileSettings.customize(body, it) }); onClose()
            }.onFailure { error = it.message ?: "Could not save. Try again." }
            busy = false
        }
    }
    val faviconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !busy) {
            busy = true; error = null
            scope.launch {
                profileResult {
                    val next = actor.write { HarborProfileSettings.upload(context, uri, "favicon", it) }
                    set("profileFavicon", next.text("profileFavicon")); onApplied(next)
                }.onFailure { error = it.message ?: "Could not upload favicon." }
                busy = false
            }
        }
    }
    BackHandler { if (preview) preview = false else if (!busy) onClose() }
    SideEffect { onBackRequest?.invoke { if (preview) preview = false else if (!busy) onClose() } }
    val slide by animateFloatAsState(if (preview) 1f else 0f, tween(220, easing = CubicBezierEasing(.16f, 1f, .3f, 1f)), label = "customization preview",
        finishedListener = { if (it == 0f) previewMounted = false })
    Box(Modifier.fillMaxSize().harborPage().systemBarsPadding().displayCutoutPadding().imePadding()) {
        if (previewMounted) CustomizationPreview(snapshot, form)
        Column(Modifier.fillMaxSize().graphicsLayer { translationY = size.height * slide }.background(HarborColors.Canvas)) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(enabled = !busy, onClick = onClose) { SettingsIcon("Back", "Back", 20.dp, HarborColors.InkMuted) }
                Text("Customize profile", color = HarborColors.Ink, fontSize = 20.sp, modifier = Modifier.padding(vertical = 10.dp))
                SettingsButton("Preview", !busy) { previewMounted = true; preview = true }
                SettingsButton("Cancel", !busy, onClick = onClose)
                if (form != initial || busy) SettingsButton(if (busy) "Saving" else "Save", !busy, primary = true) { save() }
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 672.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    SettingsToggle("Show customization to visitors", "Off keeps your font, background, and canvas as a private preview.", form.flag("customEnabled"), !busy) { flag("customEnabled", it) }
                    SettingsField("Profile font", form.text("profileFont"), 48, "Google Fonts family", "Space Grotesk", !busy) { set("profileFont", it) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Inter", "Fraunces", "Poppins", "Space Grotesk", "Playfair Display", "DM Serif Display", "JetBrains Mono", "Lora").forEach { font ->
                            SettingsChip(font, form.text("profileFont") == font, !busy) { set("profileFont", font) }
                        }
                    }
                    SettingsField("Page background color", form.text("pageBgColor"), 64, "hex or rgb/hsl", "#101318", !busy) { set("pageBgColor", it) }
                    SettingsField("Canvas height", form.text("canvasHeight"), 4, "200-1400px", enabled = !busy) { value ->
                        stored = form.changed("canvasHeight", JsonPrimitive(value.toIntOrNull() ?: 200)).toString()
                    }
                    SettingsField("Page background image", form.text("pageBgImage"), 2048, "https URL, optional", "https://example.com/backdrop.jpg", !busy) { set("pageBgImage", it) }
                    SettingsToggle("Hide top banner", "Let your full page background show without the top cover.", form.flag("hideTopBanner"), !busy) { flag("hideTopBanner", it) }
                    SettingsToggle("Hide card titles", "Drop the About and Custom labels so an embed fills the card cleanly.", form.flag("hideCardTitles"), !busy) { flag("hideCardTitles", it) }
                    SettingsField("Profile favicon", form.text("profileFavicon"), 2048, "Shows in the browser tab; defaults to your avatar", "https://example.com/icon.png", !busy) { set("profileFavicon", it) }
                    SettingsButton("Upload", !busy) { faviconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    SettingsField("Custom HTML", form.text("customHtml"), 16384, "${form.text("customHtml").length}/16384", "<div class=\"card\">\n  <h2>Welcome to my corner</h2>\n  <p>Late-night sci-fi and slow mornings.</p>\n</div>", !busy, multiline = true, monospace = true) { set("customHtml", it) }
                    SettingsField("Custom CSS", form.text("customCss"), 16384, "${form.text("customCss").length}/16384", ".card{padding:24px;border-radius:16px;background:#12151b;color:#e8e8ea}", !busy, multiline = true, monospace = true) { set("customCss", it) }
                    SettingsCard("How the canvas works", "Your HTML and CSS render inside a sandboxed frame, fully isolated from the rest of Harbor. Write it like a tiny self-contained page. Font and page background are separate controls above, applied to the whole profile.") {
                        Text("Allowed", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        listOf("Any HTML layout: headings, paragraphs, lists, tables, sections, divs.", "Any CSS: colors, gradients, grid, flex, animations, web fonts via @import from https.", "Images and video from https or data URLs.", "Links open in a new tab automatically.").forEach { Text("+ $it", color = HarborColors.InkMuted, fontSize = 13.sp) }
                        Text("Not allowed", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        listOf("No JavaScript. Scripts, inline handlers, and javascript: URLs are removed.", "No nested iframes, objects, or embeds.", "No forms or popups. The canvas cannot navigate the page.").forEach { Text("- $it", color = HarborColors.InkMuted, fontSize = 13.sp) }
                        Text("HTML and CSS are each capped at 16,384 characters.", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    error?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFEF6666).onPage, fontSize = 13.sp) }
                }
            }
        }
        if (preview) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) { SettingsButton("Back to editing", !busy, icon = "Up", onClick = { preview = false }) }
    }
}

private fun validateCustomization(form: JsonObject): String? {
    if (form.text("profileFont").trim().let { it.isNotEmpty() && !Regex("[A-Za-z0-9 ]{1,48}").matches(it) }) return "Font name can only use letters, numbers, and spaces."
    val color = form.text("pageBgColor").trim()
    if (color.isNotEmpty() && !Regex("#[0-9a-fA-F]{3,8}|(?:rgb|rgba|hsl|hsla)\\([0-9.,%\\s]{1,60}\\)").matches(color)) return "Background color must be a hex or rgb/hsl value."
    listOf("pageBgImage", "profileFavicon").forEach { key ->
        val value = form.text(key).trim()
        if (value.isNotEmpty() && !Regex("https://[^\\s\"'<>\\\\]{1,2048}").matches(value)) return if (key == "pageBgImage") "Background image must be an https URL." else "Favicon must be an https URL."
    }
    if (form.text("canvasHeight").toIntOrNull()?.let { it in 200..1400 } != true) return "Canvas height must be between 200 and 1400px."
    return null
}

/** PC: customization/customize-preview.tsx and build-canvas-iframe.ts. No JavaScript bridge. */
@Composable
private fun CustomizationPreview(snapshot: JsonObject, form: JsonObject) {
    ProfileSettingsPreview(snapshot, form)
}

internal fun canvasDocument(html: String, css: String): String {
    fun sanitize(value: String): String {
        var result = value.take(16384)
        do {
            val previous = result
            result = result.replace(Regex("<script|</script|javascript:|<iframe|<object|<embed", RegexOption.IGNORE_CASE), "")
                .replace(Regex("on[a-z]+\\s*=", RegexOption.IGNORE_CASE), " ")
        } while (previous != result)
        return result
    }
    return "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<meta name=\"referrer\" content=\"no-referrer\"><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; font-src https: data:; media-src https:; base-uri 'none'; form-action 'none'\">" +
        "<base target=\"_blank\"><style>html,body{margin:0;padding:0;color-scheme:dark}img,video{max-width:100%}${sanitize(css)}</style></head><body>${sanitize(html)}</body></html>"
}
