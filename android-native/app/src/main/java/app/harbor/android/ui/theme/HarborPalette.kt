package app.harbor.android.ui.theme

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.harbor.android.data.AppSettings
import app.harbor.android.data.theme.CssColor
import app.harbor.android.data.theme.CustomColors
import app.harbor.android.data.theme.HarborTheme
import app.harbor.android.data.theme.ThemeLibrary
import app.harbor.android.data.theme.ThemePresets
import app.harbor.android.data.theme.ThemeTokens
import app.harbor.android.ui.HarborDisplay

/** What HarborColors hands out: a theme's colours made ready for this app. */
data class HarborPalette(
    val canvas: Color, val surface: Color, val elevated: Color, val raised: Color,
    val ink: Color, val inkMuted: Color, val inkSubtle: Color,
    val edge: Color, val edgeSoft: Color,
    val accent: Color, val onAccent: Color, val danger: Color,
    /** The side rail and Big Picture's page. */
    val rail: Color,
    val light: Boolean,
    /** Harbor's first look, whose player and TV colours are their own rather than worked out from these. */
    val own: Boolean = false,
) {
    companion object {
        /** `src/index.css`, converted from OKLCH to sRGB; the quiet text a little lighter, for small screens. */
        val Default = HarborPalette(
            canvas = Color(0xFF121316), surface = Color(0xFF1A1B1E), elevated = Color(0xFF25262A), raised = Color(0xFF323337),
            ink = Color(0xFFF4F5F7), inkMuted = Color(0xFFA3A4A7), inkSubtle = Color(0xFF8E8F92),
            edge = Color(0x8C505257), edgeSoft = Color(0x40505257),
            accent = Color(AppSettings.DEFAULT_ACCENT.toInt()), onAccent = Color(0xFF1A1206), danger = Color(0xFFE5484D),
            rail = Color(0xFF0E0F11), light = false, own = true,
        )

        fun of(tokens: ThemeTokens): HarborPalette {
            val canvas = CssColor.parse(tokens.canvas)?.let { CssColor.over(it, 0xFF000000.toInt()) } ?: return Default
            // Panels lie over other things here (menus, sheets), so a glassy theme's are made solid.
            fun solid(css: String, fallback: Color) = CssColor.parse(css)?.let { Color(CssColor.over(it, canvas)) } ?: fallback
            fun clear(css: String, fallback: Color) = CssColor.parse(css)?.let(::Color) ?: fallback
            val ink = CssColor.parse(tokens.ink)?.let { CssColor.over(it, canvas) } ?: return Default
            fun text(css: String, fallback: Color, ratio: Double) =
                CssColor.parse(css)?.let { Color(CssColor.legible(CssColor.over(it, canvas), canvas, ink, ratio)) } ?: fallback
            val accent = CssColor.parse(tokens.accent)?.let { CssColor.legible(CssColor.over(it, canvas), canvas, ink, 3.0) } ?: return Default
            val light = CssColor.isLight(canvas)
            return HarborPalette(
                canvas = Color(canvas), surface = solid(tokens.surface, Default.surface), elevated = solid(tokens.elevated, Default.elevated), raised = solid(tokens.raised, Default.raised),
                ink = Color(ink), inkMuted = text(tokens.inkMuted, Default.inkMuted, 4.5), inkSubtle = text(tokens.inkSubtle, Default.inkSubtle, 4.5),
                edge = clear(tokens.edge, Default.edge), edgeSoft = clear(tokens.edgeSoft, Default.edgeSoft),
                accent = Color(accent), onAccent = onAccent(accent), danger = text(tokens.danger, Default.danger, 3.0),
                rail = if (light) solid(tokens.surface, Default.surface) else Color(CssColor.mix(canvas, 0xFF000000.toInt(), 0.25)),
                light = light,
            )
        }

        /** theme.ts applyTheme: black writing reaches 4.5:1 on an accent of this brightness. */
        fun onAccent(accent: Int): Color = if (CssColor.luminance(accent) >= 0.175) Default.onAccent else Color.White
    }
}

/** The theme in use (or being tried in an editor), worked out from the profile's settings. */
object HarborLook {
    /** Colours or a whole theme shown while you edit, before Save. */
    var trying by mutableStateOf<HarborTheme?>(null)

    val theme: HarborTheme by derivedStateOf {
        trying ?: HarborDisplay.settings.let { s ->
            if (s.themePreset == HarborTheme.CUSTOM_ID) s.themeColors?.let(::custom) ?: ThemePresets.default
            else ThemeLibrary.find(s.themePreset) ?: ThemePresets.default
        }
    }

    val palette: HarborPalette by derivedStateOf {
        val base = theme.let { if (it.id == HarborTheme.DEFAULT_ID) HarborPalette.Default else HarborPalette.of(it.tokens) }
        // Your own accent colour stands over any theme's, until you pick another theme.
        val chosen = HarborDisplay.settings.accent
        if (trying != null || chosen == AppSettings.DEFAULT_ACCENT) base
        else base.copy(accent = Color(chosen.toInt()), onAccent = HarborPalette.onAccent(chosen.toInt()))
    }

    /** The font pair on screen: your uploaded font first, then the theme's own pair, then the one you picked. */
    val fontPair: String by derivedStateOf {
        val chosen = HarborDisplay.settings.fontPair
        if (chosen.startsWith("file:")) chosen else theme.fontPair ?: chosen
    }

    fun custom(colors: CustomColors) = HarborTheme(
        HarborTheme.CUSTOM_ID, "Custom", "", listOf(colors.canvas, colors.raised, colors.ink), colors.tokens(),
    )
}
