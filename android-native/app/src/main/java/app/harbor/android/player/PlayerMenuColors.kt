package app.harbor.android.player

import androidx.compose.ui.graphics.Color
import app.harbor.android.perf.Perf

/**
 * The player's menus on phones and tablets: the release's "Black player menus" (index.css,
 * data-player-black). A TV keeps Big Picture's greys, passed in as [tv].
 */
internal object PlayerMenuColors {
    fun back(tv: Color): Color = if (Perf.isTv) tv else Color.Black
    fun raised(tv: Color): Color = if (Perf.isTv) tv else Color(0xFF161616)

    /** A slider's empty part or an unpicked dot, which [raised] would lose on black. */
    fun track(tv: Color): Color = if (Perf.isTv) tv else Color(0x33FFFFFF)
}
