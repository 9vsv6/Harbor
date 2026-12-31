package app.harbor.android.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration

/**
 * Tablets and TVs: two-pane pages and roomier controls. Decided by the screen's shorter side, so a phone
 * turned sideways keeps the phone layout instead of turning into a tablet. See [sideRailLayout] for the rail.
 */
@Composable
fun tabletLayout(): Boolean =
    app.harbor.android.perf.Perf.isTv || LocalConfiguration.current.smallestScreenWidthDp >= 600

/**
 * Harbor's desktop layout: the side rail and the wide hero. A tablet has it only while held sideways;
 * held upright, every tablet has the bottom bar and the tall hero, whatever its width.
 */
@Composable
fun sideRailLayout(): Boolean {
    val config = LocalConfiguration.current
    return app.harbor.android.perf.Perf.isTv ||
        (tabletLayout() && config.screenWidthDp >= 720 && config.screenWidthDp > config.screenHeightDp)
}

/**
 * A phone held sideways (Nuvio's landscape phone): the tab pill moves into the top bar and the hero is
 * shorter, so the rows show under it. Tablets and TV are never this.
 */
@Composable
fun phoneSideways(): Boolean {
    val config = LocalConfiguration.current
    return !tabletLayout() && config.screenWidthDp > config.screenHeightDp
}

/**
 * A title of one or two lines with a line right under it, always as tall as with two, so a row keeps its
 * height. [title] is asked for with how many lines to keep room for.
 */
@Composable
internal fun TitleAndLine(gap: Dp, title: @Composable (minLines: Int) -> Unit, line: @Composable () -> Unit) =
    Layout(contents = listOf({ title(2) }, { title(1) }, line)) { (room, name, under), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        // Measured for its height only, never shown.
        val two = room.maxOfOrNull { it.measure(loose).height } ?: 0
        val shown = name.map { it.measure(loose) }
        val below = under.map { it.measure(loose) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (shown + below).maxOfOrNull { it.width } ?: 0
        layout(width, two + gap.roundToPx() + below.sumOf { it.height }) {
            var y = 0
            shown.forEach { it.placeRelative(0, y); y += it.height }
            y += gap.roundToPx()
            below.forEach { it.placeRelative(0, y); y += it.height }
        }
    }

/**
 * For a row that scrolls sideways over cards of different heights: it stays as tall as its tallest card
 * so far, so what is under it doesn't move as cards come and go.
 */
@Composable
internal fun Modifier.keepTallest(): Modifier {
    val config = LocalConfiguration.current
    val tallest = remember(config) { intArrayOf(0) }
    return layout { measurable, constraints ->
        val placed = measurable.measure(constraints)
        tallest[0] = maxOf(tallest[0], placed.height)
        layout(placed.width, tallest[0]) { placed.place(0, 0) }
    }
}
