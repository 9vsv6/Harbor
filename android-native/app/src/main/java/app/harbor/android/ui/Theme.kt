package app.harbor.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.data.PosterService
import app.harbor.android.data.TitlePosters

/**
 * The active profile's look-and-feel settings, read by every screen as Compose state
 * (so changing one in Settings redraws the app at once). MainActivity keeps it current.
 */
object HarborDisplay {
    var settings by mutableStateOf(AppSettings())

    /** The font pair on screen: a theme may bring its own. */
    val fontPair: String get() = app.harbor.android.ui.theme.HarborLook.fontPair

    /** Changes when any language of titles, descriptions or posters does: a key for what shows them. */
    val textLanguages: String
        get() = settings.let { "${it.metadataLanguage}|${it.titleLanguage}|${it.imageLanguage}|${it.translateTitles}|${it.translateOverviews}" }
    var rpdbKey by mutableStateOf<String?>(null)
    /** The TMDB key, for cards that need a TMDB title's IMDb id (scores, awards). */
    var tmdbKey by mutableStateOf<String?>(null)
    /** Harbor's custom poster service: a URL template, or the Better Posters / PostersPlus host. */
    var customPosters by mutableStateOf<String?>(null)
    /** Per-profile user-chosen TMDB portrait poster paths (title id -> "/path.jpg"). */
    var titlePosters by mutableStateOf<Map<String, String>>(emptyMap())
    /** Ids in your list and ids you have watched, for the cards' bookmark and check. */
    var myListIds by mutableStateOf<Set<String>>(emptySet())
    var watchedIds by mutableStateOf<Set<String>>(emptySet())

    /** The user's chosen portrait poster URL for [meta], or null when using automatic sources. */
    fun chosenPoster(meta: Meta, altId: String? = null, size: String = "w342"): String? =
        TitlePosters.resolveUrl(titlePosters, meta.id, altId, size)

    /** The poster as Harbor picks it: user choice (portrait only), else custom service, else RPDB, else the addon's. */
    fun posterFor(meta: Meta, landscape: Boolean = false, altId: String? = null): String? {
        val chosen = if (landscape) null else chosenPoster(meta, altId)
        return PosterService.poster(meta, rpdbKey, customPosters, landscape, PosterService.language(settings), altId, chosen)
            ?: if (landscape) meta.background ?: meta.poster else meta.poster
    }
}

/** The theme's colours (theme.ts tokens): Harbor's cool grey unless you pick another in Theme & appearance. */
object HarborColors {
    private val now get() = app.harbor.android.ui.theme.HarborLook.palette
    val Canvas: Color get() = now.canvas
    /** A theme's panels. Under Liquid Glass they are clear; [SurfaceSolid] and the others are its paint, for what has to cover or be mixed. */
    val Surface: Color get() = if (glass) app.harbor.android.ui.theme.HarborGlass.Surface else now.surface
    val Elevated: Color get() = if (glass) app.harbor.android.ui.theme.HarborGlass.Elevated else now.elevated
    val Raised: Color get() = if (glass) app.harbor.android.ui.theme.HarborGlass.Raised else now.raised
    val SurfaceSolid: Color get() = now.surface
    val ElevatedSolid: Color get() = now.elevated
    val RaisedSolid: Color get() = now.raised
    private val glass get() = app.harbor.android.ui.theme.HarborGlass.on
    val Ink: Color get() = now.ink
    val InkMuted: Color get() = now.inkMuted
    val InkSubtle: Color get() = now.inkSubtle
    val Edge: Color get() = now.edge
    val EdgeSoft: Color get() = now.edgeSoft

    /** An edge at [alpha], for lines. The glass theme's edges are white and thin already: they fade from there. */
    fun edge(alpha: Float): Color = Edge.copy(alpha = if (app.harbor.android.ui.theme.HarborGlass.on) Edge.alpha * alpha else alpha)
    fun edgeSoft(alpha: Float): Color = EdgeSoft.copy(alpha = if (app.harbor.android.ui.theme.HarborGlass.on) EdgeSoft.alpha * alpha else alpha)
    val Accent: Color get() = now.accent
    /** Writing and icons on [Accent]. */
    val OnAccent: Color get() = now.onAccent
    val Danger: Color get() = now.danger
    /** The side rail, and Big Picture's page. */
    val Rail: Color get() = now.rail
    /** White on a dark theme, black on a light one: for thin veils over the theme's own surfaces, and writing on them. */
    val Tint: Color get() = if (now.light) Color.Black else Color.White
    /** Writing and icons on a [Tint] or [Ink] button. */
    val OnTint: Color get() = if (now.light) Color.White else Color(0xFF121316)
    /**
     * A strong button, or the chosen one of a row (Play, Save, the open tab): [Ink], with [OnSolid] on it. Under
     * Liquid Glass a brighter pane than the others, dark enough for light writing over a bright poster too.
     */
    val Solid: Color get() = if (glass) lerp(now.canvas, lerp(now.ink, now.accent, 0.45f), 0.46f).copy(alpha = 0.68f) else now.ink
    val OnSolid: Color get() = if (glass) now.ink else now.canvas
    /** A switch that is on, and its knob. */
    val SwitchOn: Color get() = if (glass) now.accent else now.ink
    val SwitchKnob: Color get() = if (glass) now.onAccent else now.canvas
}

/** Pale red, amber or green writing picked for Harbor's dark pages: on a light theme, dark enough to read there. */
internal val Color.onPage: Color
    get() = if (!app.harbor.android.ui.theme.HarborLook.palette.light) this
    else Color(app.harbor.android.data.theme.CssColor.legible(toArgb(), HarborColors.Canvas.toArgb(), HarborColors.Ink.toArgb(), 4.5))

private fun scheme() = darkColorScheme(
    primary = HarborColors.Accent,
    onPrimary = HarborColors.OnAccent,
    secondary = HarborColors.Accent,
    onSecondary = HarborColors.OnAccent,
    // Unset, these are Material's own purples: a slider's empty track, a selected chip.
    secondaryContainer = HarborColors.Raised,
    onSecondaryContainer = HarborColors.Ink,
    background = HarborColors.Canvas,
    onBackground = HarborColors.Ink,
    surface = HarborColors.Surface,
    onSurface = HarborColors.Ink,
    surfaceVariant = HarborColors.Elevated,
    onSurfaceVariant = HarborColors.InkMuted,
    surfaceContainer = HarborColors.Surface,
    surfaceContainerHigh = HarborColors.Elevated,
    surfaceContainerHighest = HarborColors.Raised,
    surfaceContainerLow = HarborColors.Surface,
    outline = HarborColors.InkSubtle,
    outlineVariant = HarborColors.Raised,
    inverseSurface = HarborColors.Ink,
    inverseOnSurface = HarborColors.Canvas,
    error = HarborColors.Danger,
)

@Composable
fun HarborTheme(content: @Composable () -> Unit) {
    val colors = remember(app.harbor.android.ui.theme.HarborLook.palette) { scheme() }
    app.harbor.android.ui.theme.HarborBackdrop.Follow()
    // Harbor's typography: the chosen body face for all text.
    val sans = HarborFonts.sans(HarborDisplay.fontPair)
    val base = androidx.compose.material3.Typography()
    val screen = androidx.compose.ui.platform.LocalDensity.current
    val scale = HarborDisplay.settings.uiScale
    val density = remember(screen, scale) { if (scale == 1f) screen else androidx.compose.ui.unit.Density(screen.density * scale, screen.fontScale) }
    val typography = remember(sans) {
        base.copy(
            displayLarge = base.displayLarge.copy(fontFamily = sans), displayMedium = base.displayMedium.copy(fontFamily = sans), displaySmall = base.displaySmall.copy(fontFamily = sans),
            headlineLarge = base.headlineLarge.copy(fontFamily = sans), headlineMedium = base.headlineMedium.copy(fontFamily = sans), headlineSmall = base.headlineSmall.copy(fontFamily = sans),
            titleLarge = base.titleLarge.copy(fontFamily = sans), titleMedium = base.titleMedium.copy(fontFamily = sans), titleSmall = base.titleSmall.copy(fontFamily = sans),
            bodyLarge = base.bodyLarge.copy(fontFamily = sans), bodyMedium = base.bodyMedium.copy(fontFamily = sans), bodySmall = base.bodySmall.copy(fontFamily = sans),
            labelLarge = base.labelLarge.copy(fontFamily = sans), labelMedium = base.labelMedium.copy(fontFamily = sans), labelSmall = base.labelSmall.copy(fontFamily = sans),
        )
    }
    MaterialTheme(colorScheme = colors, typography = typography) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides if (app.harbor.android.i18n.I18n.rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr,
            androidx.compose.material3.LocalTextStyle provides androidx.compose.ui.text.TextStyle(fontFamily = sans),
            // Compose's own default is black: unreadable on Harbor's canvas wherever a page sets no colour.
            androidx.compose.material3.LocalContentColor provides HarborColors.Ink,
            // Every clickable shows where a TV remote's focus is (TvFocus.kt).
            androidx.compose.foundation.LocalIndication provides HarborIndication,
            // Interface scale: everything grows together, as PC's zoom.
            androidx.compose.ui.platform.LocalDensity provides density,
            content = content,
        )
    }
}
