package app.harbor.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * Tablets (and TVs) get Harbor's wide layout: the side rail, the wide hero, two-pane pages. Decided by the
 * screen's shorter side, so a phone turned sideways keeps the phone layout instead of turning into a tablet.
 */
@Composable
fun tabletLayout(): Boolean =
    app.harbor.android.perf.Perf.isTv || LocalConfiguration.current.smallestScreenWidthDp >= 600

/**
 * A phone held sideways (Nuvio's landscape phone): the tab pill moves into the top bar and the hero is
 * shorter, so the rows show under it. Tablets and TV are never this.
 */
@Composable
fun phoneSideways(): Boolean {
    val config = LocalConfiguration.current
    return !tabletLayout() && config.screenWidthDp > config.screenHeightDp
}
