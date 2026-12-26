package app.harbor.android.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the list at a row while the rows above it are still loading, until a finger takes over.
 * [at] gives the row's index and its offset, and is read again whenever they change.
 */
internal suspend fun LazyListState.follow(at: () -> Pair<Int, Int>) {
    withTimeoutOrNull(12_000) {
        coroutineScope {
            val following = launch { snapshotFlow(at).collect { (index, offset) -> scrollToItem(index, offset) } }
            interactionSource.interactions.first { it is DragInteraction.Start }
            following.cancel()
        }
    }
}
