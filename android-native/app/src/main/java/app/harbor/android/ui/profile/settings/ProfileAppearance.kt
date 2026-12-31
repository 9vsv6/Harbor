package app.harbor.android.ui.profile.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.profile.ProfileTextField
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** PC: profile-media.tsx / avatar-image.ts; retain the existing bounded, EXIF-aware encoder. */
internal suspend fun prepareSettingsAvatar(context: android.content.Context, uri: android.net.Uri): ByteArray {
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        require(context.contentResolver.getType(uri) in listOf("image/png", "image/jpeg", "image/webp", "image/gif")) { "Use PNG, JPEG, WebP or GIF." }
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(8192)
            var size = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                size += read
                check(size <= 8 * 1024 * 1024) { "That file is too large. Use something under 8 MB." }
            }
        } ?: error("That image could not be read.")
    }
    return app.harbor.android.ui.profile.profileWebp(context, uri, false)
}

private data class Palette(val id: String, val name: String, val description: String, val canvas: String, val surface: String, val accent: String, val ink: String = "#f6f6f8")
private val palettes = listOf(
    Palette("auto", "Automatic", "Follows each visitor's own theme.", "#121316", "#1a1b1e", "#f59e0b"),
    Palette("noir", "Noir", "Pure black, white light.", "#000000", "#060606", "#ffffff", "#f5f5f5"),
    Palette("midnight", "Midnight", "Deep navy, azure accent.", "#070b14", "#0c1220", "#4f8ef7", "#eaf0fb"),
    Palette("ember", "Ember", "Warm charcoal, amber glow.", "#0d0907", "#150f0b", "#f28c3a", "#f7ece3"),
    Palette("forest", "Forest", "Deep green, mint accent.", "#06100c", "#0a1712", "#3ddc97", "#e6f4ec"),
    Palette("ocean", "Ocean", "Deep teal, aqua accent.", "#04100f", "#071a19", "#2fd4c4", "#e2f5f3"),
    Palette("violet", "Violet", "Dark plum, lilac accent.", "#0b0714", "#110c1e", "#a78bfa", "#f0e9ff"),
    Palette("rose", "Rose", "Dark plum, pink light.", "#12070c", "#1a0a12", "#f472b6", "#fbeaf1"),
    Palette("paper", "Paper", "Warm off-white, ink and terracotta.", "#f5f2ec", "#ffffff", "#b4552d", "#1b1917"),
)

internal fun previewPalette(snapshot: JsonObject, accent: String): JsonObject {
    val theme = HarborProfileSettings.theme(snapshot.text("customCss"))
    val preset = palettes.firstOrNull { it.id == theme.text("palette") } ?: palettes.first()
    val colors = if (theme.text("palette") == "custom") theme.record("colors") else JsonObject(emptyMap())
    return buildJsonObject {
        put("canvas", normalizeHex(colors.text("canvas")) ?: preset.canvas)
        put("surface", normalizeHex(colors.text("surface")) ?: preset.surface)
        put("ink", normalizeHex(colors.text("ink")) ?: preset.ink)
        put("accent", normalizeHex(colors.text("accent")) ?: if (preset.id == "auto") accent else preset.accent)
    }
}

/** PC: profile-theme-picker.tsx and lib/profile-theme.ts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileThemeEditor(actor: ProfileAccount, snapshot: JsonObject, parentBusy: Boolean, onApplied: (JsonObject) -> Unit, onError: (String) -> Unit) {
    val theme = HarborProfileSettings.theme(snapshot.text("customCss"))
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val selected = theme.text("palette", "auto")
    val preset = palettes.firstOrNull { it.id == selected } ?: palettes.first()
    val seed = (if (selected == "custom") theme.record("colors").takeIf { it.isNotEmpty() } else null)
        ?: theme.record("savedCustomColors").takeIf { it.isNotEmpty() } ?: theme.record("colors").takeIf { it.isNotEmpty() } ?: buildJsonObject {
        put("canvas", if (preset.id == "auto") "#0b0b0f" else preset.canvas); put("surface", if (preset.id == "auto") "#17171f" else preset.surface); put("accent", preset.accent); put("ink", preset.ink)
    }
    var colors by remember(seed) { mutableStateOf(seed) }
    fun apply(next: JsonObject) {
        if (busy || parentBusy) return
        busy = true
        scope.launch {
            profileResult {
                val fresh = actor.read { HarborProfileSettings.read(snapshot.text("handle"), it) }
                val record = HarborProfileSettings.customization(fresh).changed("customCss", HarborProfileSettings.withTheme(fresh.text("customCss"), next))
                onApplied(actor.write { HarborProfileSettings.customize(record, it) })
            }.onFailure { onError(it.message ?: "Could not save your theme. Try again.") }
            busy = false
        }
    }
    SettingsCard("Profile theme", "Colours visitors see on your profile. The rest of the app keeps their own theme.") {
        BoxWithConstraints {
            val columns = if (maxWidth >= 500.dp) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (palettes + Palette("custom", "Custom", "Any colours you want, hex and all.", seed.text("canvas"), seed.text("surface"), seed.text("accent"))).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { palette ->
                            Row(Modifier.weight(1f).heightIn(min = 56.dp).border(1.dp, if (selected == palette.id) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                                .clickable(enabled = !busy && !parentBusy) {
                                    var next = theme.changed("palette", palette.id)
                                    if (palette.id == "custom") next = next.changed("colors", seed).changed("savedCustomColors", seed)
                                    apply(next)
                                }.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(56.dp, 40.dp).background(hexColor(palette.canvas), RoundedCornerShape(6.dp))) {
                                    Box(Modifier.align(Alignment.BottomCenter).padding(6.dp).fillMaxWidth().height(16.dp).background(hexColor(palette.surface), RoundedCornerShape(3.dp)))
                                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).background(hexColor(palette.accent), RoundedCornerShape(4.dp)))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(palette.name, color = HarborColors.Ink, fontSize = 12.5.sp)
                                    Text(palette.description, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                                }
                            }
                        }
                        if (row.size < columns) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (selected == "custom") {
            ProfileColorFields(listOf("canvas" to "Background", "surface" to "Cards", "accent" to "Accent", "ink" to "Text").map { (key, label) -> Triple(key, label, colors.text(key)) }, !busy && !parentBusy) { key, value -> colors = colors.changed(key, value) }
            Text("Cards, accents and text are built from these four colours.", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
            SettingsButton("Apply colours", !busy && !parentBusy && colors != seed, primary = true) {
                if (colors.values.any { normalizeHex((it as? JsonPrimitive)?.content.orEmpty()) == null }) onError("Enter a valid hex color, such as #1a2b3c.")
                else {
                    val normalized = JsonObject(colors.mapValues { JsonPrimitive(normalizeHex(it.value.jsonPrimitive.content)!!) })
                    apply(theme.changed("colors", normalized).changed("savedCustomColors", normalized))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton("Transparent cards", !busy && !parentBusy, selected = theme.flag("glass")) { apply(theme.changed("glass", !theme.flag("glass"))) }
            SettingsButton("Gradient wash", !busy && !parentBusy, selected = theme.flag("gradient")) { apply(theme.changed("gradient", !theme.flag("gradient"))) }
        }
        if (!snapshot.flag("customEnabled") && (snapshot.text("customHtml").isNotBlank() || HarborProfileSettings.stripTheme(snapshot.text("customCss")).isNotBlank()))
            Text("Your theme is published to visitors either way. Your custom HTML and CSS stay hidden until Custom Profile is on in Customize.", color = HarborColors.InkSubtle, fontSize = 12.sp)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = HarborColors.Accent)
    }
}

@Composable
internal fun ColorField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), color = HarborColors.InkMuted, fontSize = 12.sp)
        Box(Modifier.size(32.dp).background(hexColor(value), RoundedCornerShape(6.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).clickable(enabled = enabled) { open = true })
        ProfileTextField(value, { onChange(it.take(7)) }, Modifier.width(96.dp), singleLine = true, enabled = enabled, compact = true, monospace = true)
    }
    if (open) SettingsModal(label, false, null, { open = false }, { open = false }) {
        listOf("#ffffff", "#000000", "#f59e0b", "#7b5cff", "#4f8ef7", "#f97316", "#10b981", "#f43f5e", "#22d3ee", "#a78bfa").chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { color -> Box(Modifier.size(36.dp).background(hexColor(color), RoundedCornerShape(6.dp)).clickable { onChange(color) }) }
            }
        }
        SettingsField("Hex color", value, 7, onChange = onChange)
        listOf("Red", "Green", "Blue").forEachIndexed { index, channel ->
            val color = normalizeHex(value) ?: "#000000"
            val number = color.drop(1).toLong(16).toInt()
            val shift = (2 - index) * 8
            Text(channel, color = HarborColors.InkSubtle, fontSize = 12.sp)
            Slider(value = ((number shr shift) and 255).toFloat(), onValueChange = { next ->
                val result = (number and (255 shl shift).inv()) or (next.toInt() shl shift)
                onChange("#" + result.toString(16).padStart(6, '0'))
            }, valueRange = 0f..255f)
        }
    }
}

@Composable
private fun ProfileColorFields(fields: List<Triple<String, String, String>>, enabled: Boolean, onChange: (String, String) -> Unit) {
    BoxWithConstraints {
        val columns = if (maxWidth >= 500.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { (key, label, value) ->
                        Column(Modifier.weight(1f)) { ColorField(label, value, enabled) { onChange(key, it) } }
                    }
                    if (row.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private val cardPresets = listOf(
    Triple("", "#17171f", "#17171f"), Triple("harbor", "#7b5cff", "#1b1030"), Triple("aurora", "#22d3ee", "#4f46e5"),
    Triple("midnight", "#1e293b", "#020617"), Triple("ember", "#f97316", "#7f1d1d"), Triple("forest", "#10b981", "#064e3b"),
    Triple("rose", "#f43f5e", "#4c0519"), Triple("mono", "#262626", "#0a0a0a"),
)
private val textColors = listOf(Triple("nameColor", "Name", "#f7f7fa"), Triple("handleColor", "Handle", "#a5a5b4"), Triple("bioColor", "Bio", "#c6c6d0"), Triple("textColor", "Other text", "#c6c6d0"))

/** PC: profile-card-colors.tsx. Draft changes require Apply appearance, including Reset colors. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileCardAppearanceEditor(actor: ProfileAccount, snapshot: JsonObject, parentBusy: Boolean, onApplied: (JsonObject) -> Unit, onError: (String) -> Unit,
    backgroundControls: @Composable ColumnScope.() -> Unit = {}) {
    val appearance = snapshot.record("profileCard")
    var theme by remember(appearance) { mutableStateOf(appearance.text("theme")) }
    var from by remember(appearance) { mutableStateOf(appearance.text("from", "#17171f")) }
    var to by remember(appearance) { mutableStateOf(appearance.text("to", "#30283f")) }
    var gradient by remember(appearance) { mutableStateOf(appearance.text("from").isNotBlank() && appearance.text("from") != appearance.text("to")) }
    var colors by remember(appearance) { mutableStateOf(buildJsonObject { textColors.forEach { (key, _, fallback) -> put(key, appearance.text(key, fallback)) } }) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val enabled = !busy && !parentBusy
    SettingsCard("Profile card appearance", "Choose your card colors and the shared background used on your profile and cards.") {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp).fillMaxWidth().background(Brush.linearGradient(listOf(hexColor(from), hexColor(if (gradient) to else from))), RoundedCornerShape(12.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(snapshot.text("alias").ifBlank { snapshot.text("handle") }, color = hexColor(colors.text("nameColor")), fontSize = 22.sp)
            Text("@${snapshot.text("handle")}", color = hexColor(colors.text("handleColor")), fontSize = 13.sp)
            Text(snapshot.text("slogan"), color = hexColor(colors.text("bioColor")), fontSize = 13.sp)
        }
        Text("Card theme", color = HarborColors.Ink, fontSize = 12.sp)
        cardPresets.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (id, a, b) ->
                    Box(Modifier.weight(1f).height(44.dp).background(Brush.linearGradient(listOf(hexColor(a), hexColor(b))), RoundedCornerShape(8.dp))
                        .border(1.dp, if (theme == id) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled) { theme = id; from = a; to = b; gradient = a != b }, contentAlignment = Alignment.Center) {
                        Text(id.replaceFirstChar { it.uppercase() }.ifBlank { "Default" }, color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp)
                    }
                }
            }
        }
        Text("Customize theme", color = HarborColors.Ink, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton("Solid color", enabled, selected = !gradient) { theme = "custom"; gradient = false }
            SettingsButton("Gradient", enabled, selected = gradient) { theme = "custom"; gradient = true }
        }
        ProfileColorFields(listOf(Triple("from", if (gradient) "Theme color 1" else "Theme color", from)) + if (gradient) listOf(Triple("to", "Theme color 2", to)) else emptyList(), enabled) { key, value ->
            theme = "custom"; if (key == "from") from = value else to = value
        }
        Text("Changes the card background behind your profile details.", color = HarborColors.InkSubtle, fontSize = 12.sp)
        Text("Text colors", color = HarborColors.Ink, fontSize = 12.sp)
        ProfileColorFields(textColors.map { (key, label, _) -> Triple(key, label, colors.text(key)) }, enabled) { key, value -> colors = colors.changed(key, value) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(if (busy) "Saving..." else "Apply appearance", enabled) {
                if ((theme == "custom" && (normalizeHex(from) == null || normalizeHex(if (gradient) to else from) == null)) || colors.values.any { normalizeHex(it.jsonPrimitive.content) == null }) onError("Enter a valid hex color, such as #1a2b3c.")
                else {
                    busy = true
                    scope.launch {
                        profileResult {
                            val body = buildJsonObject {
                                put("cardTheme", if (theme.isBlank()) JsonNull else JsonPrimitive(theme)); put("cardAccent", JsonNull)
                                if (theme == "custom") { put("cardFrom", normalizeHex(from)!!); put("cardTo", normalizeHex(if (gradient) to else from)!!) }
                                textColors.forEach { (key, _, _) -> put("card${key.replaceFirstChar { it.uppercase() }}", normalizeHex(colors.text(key))!!) }
                            }
                            val next = actor.write { token -> HarborProfileSettings.patch(body, token) }
                            val look = next.record("profileCard")
                            val expected = body.filterKeys { it != "cardAccent" }.mapKeys { (key, _) -> key.removePrefix("card").replaceFirstChar { it.lowercase() } }
                            check(expected.all { (key, value) -> (look[key] ?: JsonNull) == value }) {
                                "Card appearance requires the latest backend deployment. Your changes have not been saved."
                            }
                            onApplied(next)
                        }.onFailure { onError(it.message ?: "Could not update the card. Try again.") }
                        busy = false
                    }
                }
            }
            SettingsButton("Reset colors", enabled) {
                theme = ""; from = "#17171f"; to = from; gradient = false
                colors = buildJsonObject { textColors.forEach { (key, _, fallback) -> put(key, fallback) } }
            }
        }
        backgroundControls()
    }
}
