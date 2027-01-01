package app.harbor.android.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import kotlin.math.roundToInt

/*
 * The Liquid Glass theme (ThreeLiquidGlassSurface.tsx): what floats over a page bends and blurs the page under it,
 * and a page's own panels are clear glass over the theme's colours. Under any other theme, and on TV, nothing here draws.
 */
object HarborGlass {
    val on: Boolean get() = HarborLook.theme.glass && !Perf.isTv
}

/** The page that lies under the floating parts, as it was last drawn. */
class GlassSource {
    /** State, so glass that was drawn before its page is drawn again with it. */
    internal var layer by mutableStateOf<GraphicsLayer?>(null)
    internal var at = Offset.Zero
    internal var view: View? = null
}

/** Given to what floats over the pages; null inside them, where there is nothing under a panel but the page's colour. */
val LocalGlassSource = staticCompositionLocalOf<GlassSource?> { null }

/** Keeps this page's picture in [source] while the glass theme is on. */
fun Modifier.glassSource(source: GlassSource): Modifier =
    if (HarborGlass.on && Build.VERSION.SDK_INT >= 31) this then GlassSourceElement(source) else this

/**
 * A panel in [shape], clipped to it: glass under the glass theme, or else [solid] with an [edge] as it always was.
 * What [floats] over the pages bends the one under it; the rest, in a page, is a clear veil on the page's colours.
 * A [solid] that was see-through already lies over artwork: it stays under the glass, for the writing on it.
 */
fun Modifier.glass(shape: Shape, solid: Color, edge: Color = Color.Transparent, floats: Boolean = false): Modifier = when {
    HarborGlass.on -> {
        val pane = (this then GlassElement(shape, floats)).clip(shape)
        if (floats || solid.alpha == 1f) pane else pane.background(solid.copy(alpha = solid.alpha * 0.8f))
    }
    edge == Color.Transparent -> clip(shape).background(solid)
    else -> clip(shape).background(solid).border(1.dp, edge, shape)
}

/** The tablet's side rail, in [solid]; under the glass theme a pane over the theme's own colours, with a lit edge to the page. */
internal fun Modifier.glassRail(solid: Color): Modifier = if (!HarborGlass.on) background(solid) else harborPage().drawBehind {
    drawRect(Color.White.copy(alpha = 0.055f))
    val line = 1.dp.toPx()
    val x = if (layoutDirection == LayoutDirection.Rtl) line / 2 else size.width - line / 2
    drawLine(Color.White.copy(alpha = 0.14f), Offset(x, 0f), Offset(x, size.height), line)
}

/** A player's menu: the picture under it is a surface of its own that can't be bent, so the glass only lets some of it through. */
internal fun Modifier.glassOverVideo(shape: Shape, solid: Color, edge: Color): Modifier =
    if (!HarborGlass.on) clip(shape).background(solid).border(1.dp, edge, shape)
    else clip(shape).background(solid.copy(alpha = 0.95f)).drawWithContent {
        drawContent()
        drawGlassEdge(shape.createOutline(size, layoutDirection, this))
    }

/** Behind the glass search bar: the page's own colours over what scrolls up there, thinning out downwards. */
internal fun Modifier.glassPageTop(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.96f), 0.55f to Color.Black.copy(alpha = 0.86f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }.harborPage()

/** A page's panel as clear glass: a light veil, brighter at the top, and a lit edge. For panels drawn by hand. */
internal fun DrawScope.drawGlassVeil(outline: Outline) {
    drawOutline(outline, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.115f), Color.White.copy(alpha = 0.06f)), outline.bounds.top, outline.bounds.bottom))
    drawGlassEdge(outline)
}

/** Light from the upper left: bright there, faint across, and caught again at the lower right. */
internal fun DrawScope.drawGlassEdge(outline: Outline, width: Dp = 1.dp) = drawOutline(
    outline,
    Brush.linearGradient(
        0f to Color.White.copy(alpha = 0.42f), 0.35f to Color.White.copy(alpha = 0.12f),
        0.7f to Color.White.copy(alpha = 0.08f), 1f to Color.White.copy(alpha = 0.26f),
        start = outline.bounds.topLeft, end = outline.bounds.bottomRight,
    ),
    style = Stroke(width.toPx()),
)

private data class GlassSourceElement(val source: GlassSource) : ModifierNodeElement<GlassSourceNode>() {
    override fun create() = GlassSourceNode(source)
    override fun update(node: GlassSourceNode) { node.source = source }
    override fun InspectorInfo.inspectableProperties() { name = "glassSource" }
}

private class GlassSourceNode(var source: GlassSource) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var place: LayoutCoordinates? = null

    override fun onPlaced(coordinates: LayoutCoordinates) { place = coordinates }

    override fun onAttach() {
        source.view = currentValueOf(LocalView)
        source.layer = requireGraphicsContext().createGraphicsLayer()
    }

    override fun onDetach() {
        source.layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        source.layer = null
        source.view = null
    }

    override fun ContentDrawScope.draw() {
        val layer = source.layer ?: return drawContent()
        val here = place?.takeIf { it.isAttached }
        source.at = here?.positionInRoot() ?: Offset.Zero
        layer.record { this@draw.drawContent() }
        drawLayer(layer)
    }
}

private data class GlassElement(val shape: Shape, val floats: Boolean) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(shape, floats)
    override fun update(node: GlassNode) { node.shape = shape; node.floats = floats; node.invalidateDraw() }
    override fun InspectorInfo.inspectableProperties() { name = "glass" }
}

private class GlassNode(var shape: Shape, var floats: Boolean) :
    Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, CompositionLocalConsumerModifierNode, ViewTreeObserver.OnPreDrawListener {
    private var place: LayoutCoordinates? = null
    private var drawnAt = Offset.Unspecified
    private var lens: GraphicsLayer? = null
    private var shader: Any? = null
    private var made: List<Any>? = null
    private var observer: ViewTreeObserver? = null

    override fun onPlaced(coordinates: LayoutCoordinates) { place = coordinates }

    override fun onAttach() {
        if (floats) observer = currentValueOf(LocalView).viewTreeObserver.also { it.addOnPreDrawListener(this) }
    }

    override fun onDetach() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        lens?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        lens = null
        made = null
    }

    // Sliding in on a layer of its own, it moves without being drawn again: what it shows has to stay with the page.
    override fun onPreDraw(): Boolean {
        val now = place?.takeIf { it.isAttached }?.positionInRoot() ?: return true
        if (drawnAt != Offset.Unspecified && now != drawnAt) invalidateDraw()
        return true
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        val source = if (floats) currentValueOf(LocalGlassSource) else null
        val page = source?.layer?.takeIf { source.view === currentValueOf(LocalView) }
        val here = place?.takeIf { it.isAttached }
        when {
            source == null -> drawGlassVeil(outline)
            Build.VERSION.SDK_INT >= 31 && page != null && here != null && size.minDimension >= 1f -> {
                drawnAt = here.positionInRoot()
                drawLive(page, drawnAt - source.at, here, outline)
            }
            // No blur on this Android: mostly solid, or the page under it would run into the writing.
            else -> {
                drawOutline(outline, HarborColors.Elevated.copy(alpha = 0.93f))
                drawGlassEdge(outline)
            }
        }
        drawContent()
    }

    @RequiresApi(31)
    private fun ContentDrawScope.drawLive(page: GraphicsLayer, offset: Offset, here: LayoutCoordinates, outline: Outline) {
        val layer = lens ?: requireGraphicsContext().createGraphicsLayer().also { lens = it }
        // A bar needs little; a tall panel has writing all over whatever lies under it, so it is softer and darker.
        val tall = ((size.minDimension.toDp().value - 72f) / 110f).coerceIn(0f, 1f)
        val blur = (HarborDisplay.settings.glassBlur * (1f + 1.5f * tall)).dp.toPx()
        val tint = HarborColors.Canvas.copy(alpha = (HarborDisplay.settings.glassTint / 100f + 0.25f * tall).coerceIn(0f, 1f))
        // Room round the glass, for the blur to take in what lies just past its edge.
        val pad = (blur * 2).roundToInt() + 2
        val bends = Build.VERSION.SDK_INT >= 33
        val key = listOf(size, outline, blur, tint)
        if (made != key) {
            made = key
            val soft = if (blur >= 0.5f) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP) else null
            layer.renderEffect = (if (bends) bend(outline, pad.toFloat(), tint, soft) else soft)?.asComposeRenderEffect()
        }
        val window = here.findRootCoordinates().size
        layer.clip = true
        layer.topLeft = IntOffset(-pad, -pad)
        layer.record(IntSize(size.width.roundToInt() + pad * 2, size.height.roundToInt() + pad * 2)) {
            translate(pad - drawnAt.x, pad - drawnAt.y) { drawPageColour(Size(window.width.toFloat(), window.height.toFloat())) }
            translate(pad - offset.x, pad - offset.y) { drawLayer(page) }
        }
        if (bends) drawLayer(layer) else {
            clipPath(Path().apply { addOutline(outline) }) {
                drawLayer(layer)
                drawRect(tint)
            }
            drawGlassEdge(outline)
        }
    }

    @RequiresApi(33)
    private fun ContentDrawScope.bend(outline: Outline, pad: Float, tint: Color, soft: RenderEffect?): RenderEffect {
        val glass = shader as? RuntimeShader ?: RuntimeShader(LENS).also { shader = it }
        val round = (outline as? Outline.Rounded)?.roundRect
        glass.setFloatUniform("size", size.width, size.height)
        glass.setFloatUniform("pad", pad)
        glass.setFloatUniform(
            "radii", round?.topLeftCornerRadius?.x ?: 0f, round?.topRightCornerRadius?.x ?: 0f,
            round?.bottomRightCornerRadius?.x ?: 0f, round?.bottomLeftCornerRadius?.x ?: 0f,
        )
        glass.setFloatUniform("rim", minOf(18.dp.toPx(), size.minDimension * 0.42f))
        glass.setFloatUniform("bend", minOf(26.dp.toPx(), size.minDimension * 0.5f))
        glass.setFloatUniform("dp", 1.dp.toPx())
        glass.setColorUniform("tint", tint.toArgb())
        val lens = RenderEffect.createRuntimeShaderEffect(glass, "page")
        return if (soft == null) lens else RenderEffect.createChainEffect(lens, soft)
    }
}

/**
 * A thick pane with a rounded rim: flat in the middle, and towards the edge it shows what lies further in, the
 * colours parting a little. Light falls from the upper left and is caught again at the lower right.
 */
private const val LENS = """
uniform shader page;
uniform float2 size;
uniform float pad;
uniform float4 radii;
uniform float rim;
uniform float bend;
uniform float dp;
layout(color) uniform half4 tint;

float away(float2 p) {
    float r = p.y < 0.0 ? (p.x < 0.0 ? radii.x : radii.y) : (p.x < 0.0 ? radii.w : radii.z);
    float2 q = abs(p) - size * 0.5 + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half3 coloured(half3 c) {
    half grey = dot(c, half3(0.2126, 0.7152, 0.0722));
    c = clamp(mix(half3(grey), c, 1.3), 0.0, 1.0);
    // White writing has to stay readable over a bright poster.
    return mix(c, tint.rgb, min(tint.a + 0.32 * grey * grey, 1.0));
}

half4 main(float2 at) {
    float2 p = at - pad - size * 0.5;
    float d = away(p);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    // The flat middle, most of it, shows the page as it lies.
    if (d <= -rim) return half4(half3(clamp(coloured(page.eval(at).rgb) + 0.035, 0.0, 1.0)), 1.0);
    float2 n = float2(away(p + float2(1.0, 0.0)) - away(p - float2(1.0, 0.0)), away(p + float2(0.0, 1.0)) - away(p - float2(0.0, 1.0)));
    n = n / max(length(n), 0.0001);
    float t = clamp(1.0 + d / rim, 0.0, 1.0);
    float curve = 1.0 - sqrt(1.0 - min(t * t, 0.9999));
    float2 from = at - n * curve * bend;
    float2 part = n * curve * 2.5 * dp;
    half3 c = half3(page.eval(from + part).r, page.eval(from).g, page.eval(from - part).b);
    c = coloured(c);
    float lit = dot(n, float2(-0.5, -0.866));
    float line = smoothstep(-1.5 * dp, -0.25 * dp, d);
    float shine = line * (0.10 + 0.50 * pow(max(lit, 0.0), 1.6) + 0.28 * pow(max(-lit, 0.0), 2.2));
    shine += 0.10 * t * t * t * abs(lit) + 0.035;
    c = clamp(c + shine, 0.0, 1.0);
    return half4(c * cover, cover);
}
"""
