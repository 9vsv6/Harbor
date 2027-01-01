package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors

/** Right under what was tapped, moved only as far as it takes to stay on the screen. */
private class UnderAnchor(private val gap: Int, private val margin: Int, private val top: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val lastX = (windowSize.width - margin - popupContentSize.width).coerceAtLeast(margin)
        val lastY = (windowSize.height - margin - popupContentSize.height).coerceAtLeast(top)
        return IntOffset(x.coerceIn(margin, lastX), (anchorBounds.bottom + gap).coerceIn(top, lastY))
    }
}

private val PanelShape = RoundedCornerShape(20.dp)
private val CellShape = RoundedCornerShape(12.dp)
private val CELL = 46.dp
private val GAP = 8.dp

/**
 * Languages side by side, opened under the button that asked, so your hand stays where it was. [languages] are
 * code and name, the one for all of them first; [chosen] can be several, and then it stays open for more.
 */
@Composable
internal fun LanguagePanel(languages: List<Pair<String, String>>, chosen: Set<String>, onClose: () -> Unit, search: Boolean = languages.size > 13, mark: @Composable (String) -> Unit = { LanguageMark(it, 24.dp) }, onPick: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val shown = remember(languages, text) {
        val q = text.trim()
        languages.filter { (code, name) -> q.isEmpty() || name.contains(q, true) || code.equals(q, true) || app.harbor.android.data.manga.languageName(code).contains(q, true) }
    }
    val screen = LocalConfiguration.current
    val width = (screen.screenWidthDp.dp - 32.dp).coerceAtMost(560.dp)
    val columns = if (width >= 480.dp) 3 else 2
    val searches = search
    // As tall as every language needs, so typing doesn't move it; a long list scrolls inside.
    val lines = 1 + (languages.size - 1 + columns - 1) / columns
    val tall = (24.dp + (if (searches) 58.dp else 0.dp) + CELL * lines + GAP * (lines - 1)).coerceAtMost((screen.screenHeightDp.dp * 0.62f).coerceAtMost(520.dp))
    val density = LocalDensity.current
    val place = remember(density) { with(density) { UnderAnchor(8.dp.roundToPx(), 16.dp.roundToPx(), 40.dp.roundToPx()) } }
    val grid = rememberLazyGridState(languages.indexOfFirst { it.first in chosen }.let { if (it < columns * 4) 0 else it - columns })
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(160)) }
    Popup(place, onClose, PopupProperties(focusable = true)) {
        Column(
            Modifier.graphicsLayer {
                alpha = grown.value
                scaleX = 0.96f + 0.04f * grown.value
                scaleY = scaleX
                transformOrigin = TransformOrigin(0.5f, 0f)
            }.shadow(18.dp, PanelShape).width(width).height(tall).glassWindow(PanelShape, HarborColors.Surface, HarborColors.EdgeSoft).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (searches) SheetSearch(text) { text = it }
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.weight(1f).fillMaxWidth(), grid,
                horizontalArrangement = Arrangement.spacedBy(GAP), verticalArrangement = Arrangement.spacedBy(GAP),
            ) {
                items(shown, key = { it.first }, span = { GridItemSpan(if (it == languages.first()) maxLineSpan else 1) }) { (code, name) ->
                    val on = code in chosen
                    Row(
                        Modifier.fillMaxWidth().height(CELL).then(
                            if (on) Modifier.clip(CellShape).background(HarborColors.Accent.copy(alpha = 0.14f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.7f), CellShape)
                            else Modifier.glass(CellShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.EdgeSoft),
                        ).clickable { onPick(code) }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        mark(code)
                        Text(name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                    }
                }
                if (shown.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { Text("No matches", color = HarborColors.InkSubtle, fontSize = 14.sp) }
                }
            }
        }
    }
}
