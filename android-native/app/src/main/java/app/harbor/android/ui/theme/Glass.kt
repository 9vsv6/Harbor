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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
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
import kotlin.math.ceil
import kotlin.math.roundToInt
import app.harbor.android.ui.theme.solid

/*
 * The Liquid Glass theme (ThreeLiquidGlassSurface.tsx): what floats over a page bends and blurs the page under it,
 * and a page's own panels are clear glass over the theme's colours. Under any other theme, and on TV, nothing here draws.
 */
object HarborGlass {
    val on: Boolean get() = HarborLook.theme.glass && !Perf.isTv

    /** What the theme's panels are made of while it is on (HarborColors.Surface, Elevated and Raised): light, not paint. */
    val Surface = Color.White.copy(alpha = 0.065f)
    val Elevated = Color.White.copy(alpha = 0.095f)
    val Raised = Color.White.copy(alpha = 0.15f)
    internal fun isPane(color: Color) = color.alpha == 1f || color == Surface || color == Elevated || color == Raised
}

/** The page that lies under the floating parts, as it was last drawn; or a video's picture, copied small. */
class GlassSource {
    /** A video's picture and where it stands in [view]'s window: its surface can't be drawn from here. */
    internal var frame by mutableStateOf<ImageBitmap?>(null)
    internal var frameAt = Rect.Zero
    /** How many panes look at this now; a video is copied only while there are any. */
    internal var watchers by mutableIntStateOf(0)
    /** State, so glass that was drawn before its page is drawn again with it. */
    internal var layer by mutableStateOf<GraphicsLayer?>(null)
    internal var at = Offset.Zero
    internal var view: View? = null
}

/** Given to what floats over the pages; null inside them, where there is nothing under a panel but the page's colour. */
val LocalGlassSource = staticCompositionLocalOf<GlassSource?> { null }

/** What lies under a menu, a sheet or a dialog, which are windows of their own: the whole page, or a player's video. */
val LocalWindowGlass = staticCompositionLocalOf<GlassSource?> { null }

/** What a pane of glass looks at. */
internal enum class Under { Page, Pages, Window }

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
        val pane = (this then GlassElement(shape, if (floats) Under.Pages else Under.Page)).clip(shape)
        if (floats || HarborGlass.isPane(solid)) pane else pane.background(solid.copy(alpha = solid.alpha * 0.8f))
    }
    edge == Color.Transparent -> clip(shape).background(solid)
    else -> clip(shape).background(solid).border(1.dp, edge, shape)
}

/** [HarborColors.Solid] at [strength], for a button that can't be pressed yet. */
fun HarborColors.solid(strength: Float): Color = Solid.let { it.copy(alpha = it.alpha * strength) }

/** A button in [shape], filled with [color]; a [HarborColors.Solid] one has glass's lit edge under the glass theme. */
fun Modifier.solid(shape: Shape, color: Color): Modifier {
    val filled = clip(shape).background(color)
    if (!HarborGlass.on || color != HarborColors.Solid) return filled
    return filled.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val edge = glassEdge(outline)
        val line = Stroke(1.5.dp.toPx())
        // Lit from above, as a thick drop of glass.
        val shine = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.26f), 0.5f to Color.White.copy(alpha = 0.05f), 1f to Color.White.copy(alpha = 0.1f))
        onDrawBehind {
            drawOutline(outline, shine)
            drawOutline(outline, edge, style = line)
        }
    }
}

/** The tablet's side rail, in [solid]; under the glass theme a pane over the theme's own colours, with a lit edge to the page. */
internal fun Modifier.glassRail(solid: Color): Modifier = if (!HarborGlass.on) background(solid) else harborPage().drawBehind {
    drawRect(Color.White.copy(alpha = 0.055f))
    val line = 1.dp.toPx()
    val x = if (layoutDirection == LayoutDirection.Rtl) line / 2 else size.width - line / 2
    drawLine(Color.White.copy(alpha = 0.14f), Offset(x, 0f), Offset(x, size.height), line)
}

/** A menu, sheet or dialog, in its own window or over a video: it bends and blurs what lies under it. */
fun Modifier.glassWindow(shape: Shape, solid: Color, edge: Color = Color.Transparent): Modifier = when {
    HarborGlass.on -> (this then GlassElement(shape, Under.Window)).clip(shape)
    edge == Color.Transparent -> clip(shape).background(solid)
    else -> clip(shape).background(solid).border(1.dp, edge, shape)
}

/** A button or row of them over a video: bare under every other theme, a pane under this one. */
fun Modifier.glassButton(shape: Shape): Modifier = if (HarborGlass.on) glassWindow(shape, Color.Transparent) else clip(shape)

/** Behind the glass search bar: the page's own colours over what scrolls up there, thinning out downwards. */
internal fun Modifier.glassPageTop(): Modifier = harborPage(PageTop)

private val PageTop = listOf(0f to 0.96f, 0.55f to 0.86f, 1f to 0f)

/** A page's panel as clear glass: a light veil, brighter at the top, and a lit edge. For panels drawn by hand. */
internal fun DrawScope.drawGlassVeil(outline: Outline) = GlassVeil(outline).run { draw() }

/** The veil on one [outline], its light mixed once: a page has dozens of them. */
private class GlassVeil(val outline: Outline) {
    private val light = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.115f), Color.White.copy(alpha = 0.06f)), outline.bounds.top, outline.bounds.bottom)
    private val edge = glassEdge(outline)
    // A row in the middle of a list, square where it meets the next: an edge round each would rule the list in white.
    private val row = outline is Outline.Rectangle || (outline is Outline.Rounded && outline.roundRect.run { topLeftCornerRadius.x < 1f || bottomLeftCornerRadius.x < 1f })

    fun DrawScope.draw() {
        // A dot or a slider's track: an edge would be all there is of it.
        if (outline.bounds.minDimension < 14.dp.toPx()) return drawOutline(outline, HarborGlass.Raised)
        drawOutline(outline, light)
        if (!row) drawOutline(outline, edge, style = Stroke(1.dp.toPx()))
    }
}

/** Light from the upper left: bright there, faint across, and caught again at the lower right. */
internal fun DrawScope.drawGlassEdge(outline: Outline, width: Dp = 1.dp) = drawOutline(outline, glassEdge(outline), style = Stroke(width.toPx()))

private fun glassEdge(outline: Outline) = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.42f), 0.35f to Color.White.copy(alpha = 0.12f),
    0.7f to Color.White.copy(alpha = 0.08f), 1f to Color.White.copy(alpha = 0.26f),
    start = outline.bounds.topLeft, end = outline.bounds.bottomRight,
)

/** The blur, in dots, that the small picture under a pane is drawn with. */
private const val SMALL_BLUR = 4f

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

private data class GlassElement(val shape: Shape, val under: Under) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(shape, under)
    override fun update(node: GlassNode) { node.shape = shape; node.invalidateDraw() }
    // One that looks elsewhere is made anew: what it follows is set up as it is attached.
    override fun equals(other: Any?) = other is GlassElement && other.shape == shape && other.under == under
    override fun hashCode() = shape.hashCode() * 31 + under.hashCode()
    override fun InspectorInfo.inspectableProperties() { name = "glass" }
}

private class GlassNode(var shape: Shape, val under: Under) :
    Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, CompositionLocalConsumerModifierNode, ViewTreeObserver.OnPreDrawListener {
    private var place: LayoutCoordinates? = null
    private var drawnAt = Offset.Unspecified
    private var lens: GraphicsLayer? = null
    /** The page under the pane, drawn small and blurred there: a sixteenth of the dots, and no one can tell. */
    private var small: GraphicsLayer? = null
    private var shader: Any? = null
    private var made: List<Any>? = null
    private var softness = -1f
    private var stained = Color.Unspecified
    private var veil: GlassVeil? = null
    private var source: GlassSource? = null
    private var within = false
    private var observer: ViewTreeObserver? = null
    private var pages: ViewTreeObserver? = null
    private val pageDrawn = ViewTreeObserver.OnPreDrawListener { invalidateDraw(); true }

    override fun onPlaced(coordinates: LayoutCoordinates) { place = coordinates }

    override fun onAttach() {
        val from = when (under) {
            Under.Page -> null
            Under.Pages -> currentValueOf(LocalGlassSource)
            // A page that keeps a picture of its own (a reader) is nearer than the whole one it is part of.
            Under.Window -> currentValueOf(LocalGlassSource) ?: currentValueOf(LocalWindowGlass)
        } ?: return
        source = from
        within = under == Under.Window && currentValueOf(LocalGlassSource) == null && from.view === currentValueOf(LocalView)
        from.watchers++
        val view = currentValueOf(LocalView)
        observer = view.viewTreeObserver.also { it.addOnPreDrawListener(this) }
        // In another window, a page that changes isn't drawn again here by itself.
        if (from.view !== view) pages = from.view?.viewTreeObserver?.also { it.addOnPreDrawListener(pageDrawn) }
    }

    override fun onDetach() {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        pages?.takeIf { it.isAlive }?.removeOnPreDrawListener(pageDrawn)
        pages = null
        source?.let { it.watchers-- }
        source = null
        lens?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        lens = null
        small?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        small = null
        softness = -1f
        made = null
        veil = null
    }

    // Sliding in on a layer of its own, it moves without being drawn again: what it shows has to stay with the page.
    override fun onPreDraw(): Boolean {
        val now = place?.takeIf { it.isAttached }?.positionInRoot() ?: return true
        if (drawnAt != Offset.Unspecified && now != drawnAt) invalidateDraw()
        return true
    }

    /** This window's corner as seen from the page's. */
    private fun apart(page: View): Offset {
        val view = currentValueOf(LocalView)
        if (view === page) return Offset.Zero
        val a = IntArray(2).also(view::getLocationOnScreen)
        val b = IntArray(2).also(page::getLocationOnScreen)
        return Offset((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat())
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        val from = source
        val page = from?.view?.takeIf { from.layer != null || from.frame != null }
        val here = place?.takeIf { it.isAttached }
        when {
            under == Under.Page || (under == Under.Pages && from == null) -> (veil?.takeIf { it.outline == outline } ?: GlassVeil(outline).also { veil = it }).run { draw() }
            Build.VERSION.SDK_INT >= 31 && page != null && here != null && size.minDimension >= 1f -> {
                drawnAt = here.positionInRoot()
                drawLive(from, page, drawnAt + apart(page), outline)
            }
            // No blur on this Android: mostly solid, or the page under it would run into the writing.
            else -> {
                drawOutline(outline, HarborColors.ElevatedSolid.copy(alpha = 0.93f))
                drawGlassEdge(outline)
            }
        }
        drawContent()
    }

    @RequiresApi(31)
    private fun ContentDrawScope.drawLive(from: GlassSource, page: View, at: Offset, outline: Outline) {
        val under = small ?: requireGraphicsContext().createGraphicsLayer().also { small = it }
        // A bar needs little; a tall panel has writing all over whatever lies under it, so it is softer and darker.
        val tall = ((size.minDimension.toDp().value - 72f) / 110f).coerceIn(0f, 1f)
        val blur = (HarborDisplay.settings.glassBlur * (1f + 1.5f * tall)).dp.toPx()
        val tint = HarborColors.Canvas.copy(alpha = (HarborDisplay.settings.glassTint / 100f + 0.25f * tall).coerceIn(0f, 1f))
        // Room round the glass, for the blur to take in what lies just past its edge.
        val pad = (blur * 2).roundToInt() + 2
        val bends = Build.VERSION.SDK_INT >= 33
        // Small enough to be quick, with enough blur left in it to hide that it is drawn up again.
        val scale = if (blur <= SMALL_BLUR) 1f else (SMALL_BLUR / blur).coerceAtLeast(0.25f)
        val width = size.width.roundToInt() + pad * 2
        val height = size.height.roundToInt() + pad * 2
        val key = listOf(size, outline, blur, tint)
        if (made != key) {
            made = key
            if (softness != blur * scale || stained != tint) {
                softness = blur * scale
                stained = tint
                val soft = if (blur >= 0.5f) RenderEffect.createBlurEffect(softness, softness, Shader.TileMode.CLAMP) else null
                under.renderEffect = (if (bends) stain(tint, soft) else soft)?.asComposeRenderEffect()
            }
            if (bends) (lens ?: requireGraphicsContext().createGraphicsLayer().also { lens = it }).renderEffect = bend(outline).asComposeRenderEffect()
        }
        under.clip = true
        under.record(IntSize(ceil(width * scale).toInt(), ceil(height * scale).toInt())) {
            withTransform({ scale(scale, scale, Offset.Zero); translate(pad - at.x, pad - at.y) }) {
                val frame = from.frame
                if (frame != null) {
                    drawRect(Color.Black, topLeft = Offset(at.x - pad, at.y - pad), size = Size(width.toFloat(), height.toFloat()))
                    drawImage(
                        frame, dstOffset = IntOffset(from.frameAt.left.roundToInt(), from.frameAt.top.roundToInt()),
                        dstSize = IntSize(from.frameAt.width.roundToInt(), from.frameAt.height.roundToInt()),
                    )
                } else {
                    drawPageColour(Size(page.width.toFloat(), page.height.toFloat()))
                    // Inside the page itself it has only the page's colours: the page can't be drawn in itself.
                    from.layer?.takeUnless { within }?.let { translate(from.at.x, from.at.y) { drawLayer(it) } }
                }
            }
        }
        fun DrawScope.spread() = withTransform({ translate(-pad.toFloat(), -pad.toFloat()); scale(1f / scale, 1f / scale, Offset.Zero) }) { drawLayer(under) }
        val layer = lens
        if (bends && layer != null) {
            layer.clip = true
            layer.record(IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())) { spread() }
            drawLayer(layer)
        } else {
            clipPath(Path().apply { addOutline(outline) }) {
                spread()
                drawRect(tint)
            }
            drawGlassEdge(outline)
        }
    }

    /** The glass's colour, worked out on the small picture: for each dot of a tall panel it was most of its cost. */
    @RequiresApi(33)
    private fun stain(tint: Color, soft: RenderEffect?): RenderEffect {
        val glass = RuntimeShader(STAIN).apply { setColorUniform("tint", tint.toArgb()) }
        val stain = RenderEffect.createRuntimeShaderEffect(glass, "page")
        return if (soft == null) stain else RenderEffect.createChainEffect(stain, soft)
    }

    @RequiresApi(33)
    private fun ContentDrawScope.bend(outline: Outline): RenderEffect {
        val glass = shader as? RuntimeShader ?: RuntimeShader(LENS).also { shader = it }
        val round = (outline as? Outline.Rounded)?.roundRect
        glass.setFloatUniform("size", size.width, size.height)
        glass.setFloatUniform(
            "radii", round?.topLeftCornerRadius?.x ?: 0f, round?.topRightCornerRadius?.x ?: 0f,
            round?.bottomRightCornerRadius?.x ?: 0f, round?.bottomLeftCornerRadius?.x ?: 0f,
        )
        glass.setFloatUniform("rim", minOf(18.dp.toPx(), size.minDimension * 0.42f))
        glass.setFloatUniform("bend", minOf(26.dp.toPx(), size.minDimension * 0.5f))
        glass.setFloatUniform("dp", 1.dp.toPx())
        return RenderEffect.createRuntimeShaderEffect(glass, "page")
    }
}

/** The blurred page as the glass colours it: livelier, tinted, and a little lit. */
private const val STAIN = """
uniform shader page;
layout(color) uniform half4 tint;

half4 main(float2 at) {
    half3 c = page.eval(at).rgb;
    half grey = dot(c, half3(0.2126, 0.7152, 0.0722));
    c = clamp(mix(half3(grey), c, 1.3), 0.0, 1.0);
    // White writing has to stay readable over a bright poster.
    c = mix(c, tint.rgb, min(tint.a + 0.48 * grey * grey, 1.0));
    return half4(half3(clamp(c + 0.035, 0.0, 1.0)), 1.0);
}
"""

/**
 * A thick pane with a rounded rim: flat in the middle, and towards the edge it shows what lies further in, the
 * colours parting a little. Light falls from the upper left and is caught again at the lower right.
 */
private const val LENS = """
uniform shader page;
uniform float2 size;
uniform float4 radii;
uniform float rim;
uniform float bend;
uniform float dp;

float away(float2 p) {
    float r = p.y < 0.0 ? (p.x < 0.0 ? radii.x : radii.y) : (p.x < 0.0 ? radii.w : radii.z);
    float2 q = abs(p) - size * 0.5 + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 at) {
    float2 p = at - size * 0.5;
    float d = away(p);
    float cover = clamp(0.5 - d, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    // The flat middle, most of it, shows the page as it lies.
    if (d <= -rim) return half4(page.eval(at).rgb, 1.0);
    float2 n = float2(away(p + float2(1.0, 0.0)) - away(p - float2(1.0, 0.0)), away(p + float2(0.0, 1.0)) - away(p - float2(0.0, 1.0)));
    n = n / max(length(n), 0.0001);
    float t = clamp(1.0 + d / rim, 0.0, 1.0);
    float curve = 1.0 - sqrt(1.0 - min(t * t, 0.9999));
    float2 from = at - n * curve * bend;
    float2 part = n * curve * 2.5 * dp;
    half3 c = half3(page.eval(from + part).r, page.eval(from).g, page.eval(from - part).b);
    float lit = dot(n, float2(-0.5, -0.866));
    float line = smoothstep(-1.5 * dp, -0.25 * dp, d);
    float shine = line * (0.10 + 0.50 * pow(max(lit, 0.0), 1.6) + 0.28 * pow(max(-lit, 0.0), 2.2));
    shine += 0.10 * t * t * t * abs(lit);
    c = clamp(c + shine, 0.0, 1.0);
    return half4(c * cover, cover);
}
"""
