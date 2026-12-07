package app.harbor.android.ui

import androidx.compose.runtime.Composable
import app.harbor.android.data.Repository

/** Compatibility entry point; library/torbox-tab.tsx now lives with the other service tabs. */
@Composable
internal fun TorboxTab(repository: Repository, onConnect: () -> Unit, onPlay: (String, String, String) -> Unit) {
    TrackerTorboxTab(repository, onConnect, onPlay)
}
