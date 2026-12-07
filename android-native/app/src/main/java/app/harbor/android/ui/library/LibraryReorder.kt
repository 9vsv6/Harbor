package app.harbor.android.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex

/** my-lists-tab.tsx and list-detail.tsx pointer reordering, activated by a long press on touch. */
internal class LibraryReorderState {
    val bounds = mutableMapOf<String, Rect>()
    var dragged by mutableStateOf<String?>(null)
    var origin by mutableStateOf(Offset.Zero)
    var delta by mutableStateOf(Offset.Zero)
}

internal fun Modifier.libraryReorder(id: String, ids: List<String>, state: LibraryReorderState, onMove: (String, Int) -> Unit): Modifier = composed {
    val currentIds by rememberUpdatedState(ids)
    val move by rememberUpdatedState(onMove)
    DisposableEffect(id, state) { onDispose { state.bounds.remove(id); if (state.dragged == id) state.dragged = null } }
    this.onGloballyPositioned { state.bounds[id] = it.boundsInRoot() }
        .zIndex(if (state.dragged == id) 10f else 0f)
        .graphicsLayer {
            if (state.dragged == id) {
                val centre = state.bounds[id]?.center ?: state.origin
                translationX = state.origin.x + state.delta.x - centre.x
                translationY = state.origin.y + state.delta.y - centre.y
                scaleX = 1.05f
                scaleY = 1.05f
            }
        }.pointerInput(id, state) {
            detectDragGesturesAfterLongPress(
                onDragStart = { state.dragged = id; state.origin = state.bounds[id]?.center ?: Offset.Zero; state.delta = Offset.Zero },
                onDragCancel = { state.dragged = null; state.delta = Offset.Zero },
                onDragEnd = { state.dragged = null; state.delta = Offset.Zero },
            ) { change, amount ->
                change.consume()
                state.delta += amount
                val point = state.origin + state.delta
                val target = state.bounds.entries.firstOrNull { it.key != id && it.value.contains(point) }?.key
                val from = currentIds.indexOf(id)
                val to = target?.let { currentIds.indexOf(it) } ?: -1
                if (from >= 0 && to >= 0 && from != to) move(id, to - from)
            }
        }
}
