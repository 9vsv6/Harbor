package app.harbor.android.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.HarborLook

/**
 * The player's menus on phones and tablets, in the release's usual colours (index.css @theme: canvas,
 * surface, elevated, raised, ink; worked out from its oklch values). A TV keeps Big Picture's greys, passed in as [tv].
 */
internal object PlayerMenuColors {
    private val own get() = HarborLook.palette.own

    fun back(tv: Color): Color = if (Perf.isTv) tv else Elevated
    fun raised(tv: Color): Color = if (Perf.isTv) tv else Raised

    /** A slider's empty part or an unpicked dot. */
    fun track(tv: Color): Color = if (Perf.isTv) tv else Raised

    val Canvas: Color get() = if (own) Color(0xFF111213) else HarborColors.Canvas
    val Surface: Color get() = if (own) Color(0xFF191B1C) else HarborColors.Surface
    val Elevated: Color get() = if (own) Color(0xFF252628) else HarborColors.Elevated
    val Raised: Color get() = if (own) Color(0xFF323335) else HarborColors.Raised

    /** Behind the side column, the tabs and the offset strip: canvas laid thinly over a menu. */
    val Sunk: Color get() = if (own) Color(0xFF1F2022) else if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else lerp(HarborColors.Canvas, HarborColors.Elevated, 0.6f)
    /** A card on [Canvas]. */
    val Card: Color get() = if (own) Color(0xFF1D1E20) else HarborColors.Surface
    val Line: Color get() = if (own) Color(0x66505154) else HarborColors.Edge
    val Edge: Color get() = if (own) Color(0x8C3C3D3F) else HarborColors.Edge
    val Ink: Color get() = if (own) Color(0xFFF4F5F7) else HarborColors.Ink
    val InkMuted: Color get() = if (own) Color(0xFFA3A5A6) else HarborColors.InkMuted
    val InkSubtle: Color get() = if (own) Color(0xFF8E8F91) else HarborColors.InkSubtle
}
