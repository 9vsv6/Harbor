package app.harbor.android.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import app.harbor.android.ui.theme.GlassSource
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.LocalGlassSource
import app.harbor.android.ui.theme.LocalWindowGlass
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Under the glass theme, what the player's menus and buttons bend and blur. The video has a surface of its own that a
 * view can't draw, so while there is glass over it the system copies it small, some times a second.
 */
@Composable
internal fun VideoGlass(video: () -> View?, content: @Composable () -> Unit) {
    if (!HarborGlass.on || android.os.Build.VERSION.SDK_INT < 31) return content()
    val overlay = LocalView.current
    val source = remember(overlay) { GlassSource().also { it.view = overlay } }
    LaunchedEffect(source) {
        // Two in turn: the one on screen is never written to.
        val spare = ArrayDeque<Bitmap>()
        snapshotFlow { source.watchers > 0 }.distinctUntilChanged().collectLatest { wanted ->
            while (wanted) {
                video()?.let(::surfaceIn)?.takeIf { it.width > 0 && it.height > 0 }?.let { surface ->
                    val width = WIDTH
                    val height = (width.toLong() * surface.height / surface.width).toInt().coerceIn(1, WIDTH * 3)
                    val into = spare.removeFirstOrNull()?.takeIf { it.width == width && it.height == height } ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    if (copy(surface, into)) {
                        val a = IntArray(2).also(surface::getLocationOnScreen)
                        val b = IntArray(2).also(overlay::getLocationOnScreen)
                        source.frameAt = Rect(Offset((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat()), Size(surface.width.toFloat(), surface.height.toFloat()))
                        source.frame = into.asImageBitmap()
                    }
                    spare.addLast(into)
                    while (spare.size > 2) spare.removeFirst()
                }
                delay(STEP_MS)
            }
        }
    }
    CompositionLocalProvider(LocalGlassSource provides source, LocalWindowGlass provides source, content = content)
}

private const val WIDTH = 320
private const val STEP_MS = 50L

internal fun surfaceIn(view: View): SurfaceView? = when (view) {
    is SurfaceView -> view
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { surfaceIn(view.getChildAt(it)) }
    else -> null
}

private suspend fun copy(surface: SurfaceView, into: Bitmap): Boolean = suspendCancellableCoroutine { done ->
    if (surface.holder.surface?.isValid != true) { done.resume(false); return@suspendCancellableCoroutine }
    runCatching {
        PixelCopy.request(surface, into, { result -> if (done.isActive) done.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
    }.onFailure { if (done.isActive) done.resume(false) }
}
