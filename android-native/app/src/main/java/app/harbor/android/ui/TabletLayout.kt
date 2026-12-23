package app.harbor.android.ui

import androidx.compose.runtime.Composable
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
