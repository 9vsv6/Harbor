package app.harbor.android.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import java.util.function.Consumer
import kotlin.math.pow

/**
 * While an HDR video shows, Android brightens the screen and dims everything else on it to match, so
 * white subtitles turned grey beside the picture. This lifts them back up.
 */
internal object HdrSubtitles {
    /** Bright enough to read as white in an HDR picture, without going to the screen's peak. */
    private const val MAX_BOOST = 2.5f

    /** What the subtitles' light is multiplied by, for how far HDR goes above ordinary white. */
    fun boost(ratio: Float): Float = if (ratio.isFinite()) ratio.coerceIn(1f, MAX_BOOST) else 1f

    /** The same as a factor for gamma-encoded colours, which is what the shader gets. */
    fun encoded(boost: Float): Float = boost.pow(1f / 2.2f)
}

/** How much to brighten subtitles right now; 1 when the video isn't HDR or the device doesn't dim. */
@Composable
internal fun hdrSubtitleBoost(hdrVideo: Boolean): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return 1f
    val window = (LocalContext.current as? Activity)?.window
    val display = LocalView.current.display
    var ratio by remember { mutableFloatStateOf(1f) }
    DisposableEffect(hdrVideo, window, display) {
        if (!hdrVideo || window == null || display == null || !display.isHdrSdrRatioAvailable) {
            ratio = 1f
            return@DisposableEffect onDispose { }
        }
        // Without this the window can't hold anything brighter than ordinary white.
        window.colorMode = ActivityInfo.COLOR_MODE_HDR
        ratio = display.hdrSdrRatio
        val listener = Consumer<Display> { ratio = it.hdrSdrRatio }
        display.registerHdrSdrRatioChangedListener(window.context.mainExecutor, listener)
        onDispose {
            display.unregisterHdrSdrRatioChangedListener(listener)
            window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
        }
    }
    return HdrSubtitles.boost(ratio)
}

internal fun Modifier.hdrBrightened(boost: Float): Modifier =
    if (boost <= 1.01f || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) this
    else graphicsLayer { renderEffect = brighten(HdrSubtitles.encoded(boost)) }

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun brighten(factor: Float) = RenderEffect.createRuntimeShaderEffect(
    RuntimeShader("uniform shader content; uniform float factor; half4 main(float2 at) { half4 c = content.eval(at); return half4(c.rgb * factor, c.a); }")
        .apply { setFloatUniform("factor", factor) },
    "content",
).asComposeRenderEffect()
