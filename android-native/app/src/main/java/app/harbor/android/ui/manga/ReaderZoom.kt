package app.harbor.android.ui.manga

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize

/**
 * Mihon-style zoom for the manga reader: pinch anywhere to zoom around your fingers, drag to move
 * around a zoomed page, double-tap to zoom in or back out. Works over every reading mode. In the
 * long strip you can also pinch below 1× (Mihon's webtoon zoom-out): the strip gets narrower and
 * more of it fits on screen. One state lives for one visit to a manga, so the zoom carries over to
 * the next chapter and is back to normal the next time the manga is opened.
 */
@Stable
class ReaderZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var size = IntSize.Zero

    /** Lowest pinch scale: below 1 only in the long strip, where it narrows the strip. */
    var minScale = 1f
        set(value) {
            field = value
            if (scale < value) scale = value
        }

    val zoomed: Boolean get() = scale > 1.01f

    /** The strip's share of the screen width when zoomed out (1 at 1× and above). */
    val widthFraction: Float get() = scale.coerceAtMost(1f)

    /** The magnification drawn on top (1 when zoomed out). */
    val layerScale: Float get() = scale.coerceAtLeast(1f)

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** Double-tap: zoom to 2× on [at] (in the reader's coordinates), or back to fit. */
    fun toggle(at: Offset) {
        if (scale !in 0.99f..1.01f) return reset()
        val center = Offset(size.width / 2f, size.height / 2f)
        scale = DOUBLE_TAP_SCALE
        offset = clamp((center - at) * (DOUBLE_TAP_SCALE - 1f))
    }

    internal fun transform(zoomChange: Float, pan: Offset, centroid: Offset) {
        val newScale = (scale * zoomChange).coerceIn(minScale, MAX_SCALE)
        val z = newScale / scale
        val center = Offset(size.width / 2f, size.height / 2f)
        scale = newScale
        offset = if (newScale <= 1.001f) Offset.Zero else clamp(offset * z + (centroid - center) * (1f - z) + pan)
    }

    internal fun panBy(pan: Offset) {
        offset = clamp(offset + pan)
    }

    internal fun updateSize(s: IntSize) {
        if (s != size) {
            size = s
            offset = clamp(offset)
        }
    }

    private fun clamp(o: Offset): Offset {
        val maxX = (layerScale - 1f) * size.width / 2f
        val maxY = (layerScale - 1f) * size.height / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    companion object {
        const val MAX_SCALE = 4f
        const val STRIP_MIN_SCALE = 0.4f
        const val DOUBLE_TAP_SCALE = 2f
    }
}

/**
 * Put on the box around the reading surface. Two fingers always zoom (and never scroll the
 * strip). One finger on a zoomed page moves it; with [panVertical] false (long strip) only
 * sideways, so the strip still scrolls up and down under the same finger.
 */
fun Modifier.readerZoomGestures(state: ReaderZoomState, panVertical: Boolean): Modifier =
    pointerInput(state, panVertical) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.updateSize(size)
            var dragged = 0f
            var panning = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.count { it.pressed }
                if (pressed >= 2) {
                    state.transform(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(useCurrent = true))
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                    panning = true
                } else if (pressed == 1 && state.zoomed) {
                    val pan = event.calculatePan()
                    if (!panning) {
                        dragged += pan.getDistance()
                        panning = dragged > slop
                    }
                    if (panning) {
                        if (panVertical) {
                            state.panBy(pan)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            state.panBy(Offset(pan.x, 0f))
                        }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }

/** Put on the reading surface itself, inside the box that has [readerZoomGestures]. */
fun Modifier.readerZoomLayer(state: ReaderZoomState): Modifier = graphicsLayer {
    scaleX = state.layerScale
    scaleY = state.layerScale
    translationX = state.offset.x
    translationY = state.offset.y
}
