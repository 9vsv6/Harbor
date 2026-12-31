package app.harbor.android.player

import androidx.compose.ui.graphics.Color
import app.harbor.android.perf.Perf

/**
 * The player's menus on phones and tablets, in the release's usual colours (index.css @theme: canvas,
 * surface, elevated, raised, ink; worked out from its oklch values). A TV keeps Big Picture's greys, passed in as [tv].
 */
internal object PlayerMenuColors {
    fun back(tv: Color): Color = if (Perf.isTv) tv else Elevated
    fun raised(tv: Color): Color = if (Perf.isTv) tv else Raised

    /** A slider's empty part or an unpicked dot. */
    fun track(tv: Color): Color = if (Perf.isTv) tv else Raised

    val Canvas = Color(0xFF111213)
    val Surface = Color(0xFF191B1C)
    val Elevated = Color(0xFF252628)
    val Raised = Color(0xFF323335)

    /** Behind the side column, the tabs and the offset strip: canvas laid thinly over a menu. */
    val Sunk = Color(0xFF1F2022)
    /** A card on [Canvas]. */
    val Card = Color(0xFF1D1E20)
    val Line = Color(0x66505154)
    val Edge = Color(0x8C3C3D3F)
    val Ink = Color(0xFFF4F5F7)
    val InkMuted = Color(0xFFA3A5A6)
    val InkSubtle = Color(0xFF8E8F91)
}
