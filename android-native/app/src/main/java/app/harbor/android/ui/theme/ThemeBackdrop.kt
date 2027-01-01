package app.harbor.android.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.harbor.android.data.Net
import app.harbor.android.data.theme.CssGradient
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** The picture or gradient behind the app (theme-backdrop.tsx). */
object HarborBackdrop {
    internal var image by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var gradients by mutableStateOf<List<CssGradient>>(emptyList())
        private set
    /** How much of the canvas lies over a picture; a theme's own gradient shows as it is. */
    internal var dim by mutableStateOf(0f)
        private set

    val shown: Boolean get() = image != null || gradients.isNotEmpty()

    /** Loads what the settings and theme ask for; once, at the top of each activity. */
    @Composable
    fun Follow() {
        val settings = HarborDisplay.settings
        val theme = HarborLook.theme
        val source = (if (HarborLook.trying == null) settings.themeBackground else null) ?: theme.background
        val wanted = if (source == null) 0f else if (source == settings.themeBackground) settings.themeBackgroundDim else theme.backgroundDim ?: 0.65f
        // Apart from the picture, which needn't be read again while you move the slider.
        LaunchedEffect(wanted) { dim = wanted }
        LaunchedEffect(source) {
            if (source == null) { image = null; gradients = emptyList(); return@LaunchedEffect }
            if (CssGradient.isGradient(source)) {
                gradients = CssGradient.parse(source)
                image = null
            } else {
                val loaded = withContext(Dispatchers.IO) { runCatching { decode(source) }.getOrNull() }
                image = loaded
                gradients = emptyList()
            }
        }
    }

    /** A file, an https address or a data: picture, no larger than a big tablet's screen needs. */
    internal fun decode(source: String, longest: Int = 2560): ImageBitmap? {
        val address = source.trim().removePrefix("url(").removeSuffix(")").trim('"', '\'')
        val bytes = when {
            address.startsWith("data:") -> Base64.decode(address.substringAfter(',').trim(), Base64.DEFAULT)
            address.startsWith("https://") -> Net.client.newCall(okhttp3.Request.Builder().url(address).build()).execute().use { r ->
                if (!r.isSuccessful) return null
                r.body.byteStream().readNBytesUpTo(16 * 1024 * 1024) ?: return null
            }
            address.startsWith("/") -> File(address).readBytes()
            else -> return null
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit((max(size.outWidth, size.outHeight) / longest).coerceAtLeast(1))
            inPreferredConfig = Bitmap.Config.RGB_565.takeIf { size.outMimeType == "image/jpeg" && app.harbor.android.perf.Perf.isTv } ?: Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
    }

    private fun java.io.InputStream.readNBytesUpTo(limit: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) return null
            out.write(buffer, 0, n)
        }
    }
}

/**
 * A page's background: the canvas, or the backdrop when there is one. Every page draws its own part of it, as
 * pages lie over each other here; the picture is placed by the window, so it stays still from page to page.
 */
fun Modifier.harborPage(): Modifier = this then HarborPageElement

/**
 * Over a hero's art, once its scrim has turned it into the canvas: with a backdrop the canvas isn't the page, and
 * the art ended in a hard line. The page itself comes through towards the bottom instead.
 */
@Composable
internal fun PageFade(modifier: Modifier) {
    if (!HarborBackdrop.shown) return
    Box(modifier.harborPage(PageFadeIn))
}

private val PageFadeIn = listOf(0.35f to 0f, 0.97f to 1f)

/** The page's background, coming and going down its height as [fade] says: how much of it there is, at each part of the way. */
internal fun Modifier.harborPage(fade: List<Pair<Float, Float>>): Modifier = this then FadedPageElement(fade)

private data class FadedPageElement(val fade: List<Pair<Float, Float>>) : ModifierNodeElement<HarborPageNode>() {
    override fun create() = HarborPageNode(fade)
    override fun update(node: HarborPageNode) { node.fade = fade; node.invalidateDraw() }
    override fun InspectorInfo.inspectableProperties() { name = "harborPage" }
}

private data object HarborPageElement : ModifierNodeElement<HarborPageNode>() {
    override fun create() = HarborPageNode()
    override fun update(node: HarborPageNode) = Unit
    override fun InspectorInfo.inspectableProperties() { name = "harborPage" }
}

private class HarborPageNode(var fade: List<Pair<Float, Float>>? = null) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, GlobalPositionAwareModifierNode {
    private var place: LayoutCoordinates? = null
    private var drawnAt = Offset.Zero

    override fun onPlaced(coordinates: LayoutCoordinates) { place = coordinates }

    // A part of a scrolling page moves without being drawn again: the picture has to stay still behind it.
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (HarborBackdrop.shown && coordinates.isAttached && coordinates.positionInRoot() != drawnAt) invalidateDraw()
    }

    private var mixed: List<Any>? = null
    private var mixedBrush: Brush? = null

    override fun ContentDrawScope.draw() {
        fade?.let { drawFaded(it); return drawContent() }
        drawPage()
        drawContent()
    }

    private fun DrawScope.drawPage() {
        drawRect(HarborColors.Canvas)
        if (HarborBackdrop.shown) {
            val here = place?.takeIf { it.isAttached }
            val window = here?.findRootCoordinates()?.size
            if (window == null) drawBackdrop(Offset.Zero, size)
            else drawBackdrop(here.positionInRoot().also { drawnAt = it }, Size(window.width.toFloat(), window.height.toFloat()))
        }
    }

    private fun DrawScope.drawFaded(fade: List<Pair<Float, Float>>) {
        val canvas = HarborColors.Canvas
        if (!HarborBackdrop.shown) return drawRect(Brush.verticalGradient(*fade.map { (at, much) -> at to canvas.copy(alpha = much) }.toTypedArray()))
        val mask = Brush.verticalGradient(*fade.map { (at, much) -> at to Color.Black.copy(alpha = much) }.toTypedArray())
        if (HarborBackdrop.image != null) {
            // A picture and what darkens it have to be put together before they can fade as one.
            drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint())
            drawPage()
            drawRect(mask, blendMode = BlendMode.DstIn)
            return drawContext.canvas.restore()
        }
        // Gradients are one small picture already: it is thinned out as it is drawn, with no layer of its own.
        val here = place?.takeIf { it.isAttached }
        val at = here?.positionInRoot() ?: Offset.Zero
        val window = here?.findRootCoordinates()?.size?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: size
        drawnAt = at
        val picture = MixedGradients.of(HarborBackdrop.gradients, canvas, window)
        val key = listOf(picture, at, window, size, fade)
        if (mixed != key) {
            mixed = key
            val page = android.graphics.BitmapShader(picture.asAndroidBitmap(), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            page.setLocalMatrix(android.graphics.Matrix().apply {
                setScale(ceil(window.width) / picture.width, ceil(window.height) / picture.height)
                postTranslate(-at.x, -at.y)
            })
            val thin = (mask as androidx.compose.ui.graphics.ShaderBrush).createShader(size)
            mixedBrush = androidx.compose.ui.graphics.ShaderBrush(android.graphics.ComposeShader(page, thin, android.graphics.PorterDuff.Mode.DST_IN))
        }
        mixedBrush?.let { drawRect(it) }
        // Where the page is whole again it is drawn plainly: thinned out, its last row went missing at some places of a
        // scrolling page, and the art's shade showed there as a line.
        val (whole, much) = fade.last()
        if (much == 1f && whole < 1f) clipRect(top = ceil(size.height * whole)) { this@drawFaded.drawPage() }
    }
}

/** A whole window of the page's colour and backdrop. */
internal fun DrawScope.drawPageColour(window: Size) {
    drawRect(HarborColors.Canvas, size = window)
    if (HarborBackdrop.shown) drawBackdrop(Offset.Zero, window, clip = false)
}

/**
 * The theme's gradients over the canvas, mixed once into a small picture: every page, rail and pane has them behind it,
 * and each gradient was worked out again for every dot of each. Sixteen bits a colour, or dark ones would show bands.
 */
private object MixedGradients {
    private class Mix(val of: List<CssGradient>, val canvas: Color, val width: Int, val height: Int, val picture: ImageBitmap)
    private val kept = ArrayDeque<Mix>()

    fun of(gradients: List<CssGradient>, canvas: Color, window: Size): ImageBitmap {
        val width = (window.width / 10).toInt().coerceAtLeast(2)
        val height = (window.height / 10).toInt().coerceAtLeast(2)
        kept.firstOrNull { it.of === gradients && it.canvas == canvas && it.width == width && it.height == height }?.let { return it.picture }
        val picture = ImageBitmap(width, height, ImageBitmapConfig.F16)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(width.toFloat(), height.toFloat())) {
            drawRect(canvas)
            gradients.asReversed().forEach { drawGradient(it, size) }
        }
        kept.addLast(Mix(gradients, canvas, width, height, picture))
        // A window and a turned one.
        while (kept.size > 3) kept.removeFirst()
        return picture
    }
}

private fun DrawScope.drawBackdrop(at: Offset, window: Size, clip: Boolean = true) {
    val picture = HarborBackdrop.image
    clipRect(right = if (clip) size.width else window.width, bottom = if (clip) size.height else window.height) {
        withTransform({ translate(-at.x, -at.y) }) {
            if (picture != null) {
                val scale = max(window.width / picture.width, window.height / picture.height)
                val w = picture.width * scale
                val h = picture.height * scale
                drawImage(
                    picture, dstOffset = IntOffset(((window.width - w) / 2).toInt(), ((window.height - h) / 2).toInt()),
                    dstSize = IntSize(w.toInt() + 1, h.toInt() + 1),
                )
                // theme-backdrop.tsx darkens every picture before the theme's own dim.
                if (!HarborLook.palette.light) drawRect(Color.Black.copy(alpha = 0.45f), size = window)
                drawRect(HarborColors.Canvas.copy(alpha = HarborBackdrop.dim), size = window)
            } else drawImage(
                MixedGradients.of(HarborBackdrop.gradients, HarborColors.Canvas, window),
                dstSize = IntSize(ceil(window.width).toInt(), ceil(window.height).toInt()),
            )
        }
    }
}

/** One CSS gradient over an area of [area], from the top left corner. */
internal fun DrawScope.drawGradient(gradient: CssGradient, area: Size) {
    val stops = gradient.stops.map { (at, c) -> at to Color(c) }.toTypedArray()
    when (gradient) {
        is CssGradient.Linear -> {
            val turn = Math.toRadians(gradient.angle.toDouble())
            val dx = sin(turn).toFloat()
            val dy = -cos(turn).toFloat()
            val half = (abs(area.width * dx) + abs(area.height * dy)) / 2
            val middle = Offset(area.width / 2, area.height / 2)
            drawRect(Brush.linearGradient(*stops, start = middle - Offset(dx * half, dy * half), end = middle + Offset(dx * half, dy * half)), size = area)
        }
        is CssGradient.Radial -> {
            val center = Offset(area.width * gradient.x, area.height * gradient.y)
            val farX = max(center.x, area.width - center.x)
            val farY = max(center.y, area.height - center.y)
            val rx = gradient.rx?.times(area.width) ?: if (gradient.circle) hypot(farX, farY) else farX * sqrt(2f)
            val ry = if (gradient.circle) rx else gradient.ry?.times(area.height) ?: (farY * sqrt(2f))
            if (rx <= 0f || ry <= 0f) return
            // Drawn as a circle, then squeezed to the ellipse.
            val squeeze = ry / rx
            withTransform({ scale(1f, squeeze, center) }) {
                val top = center.y - center.y / squeeze
                drawRect(Brush.radialGradient(*stops, center = center, radius = rx), topLeft = Offset(0f, top), size = Size(area.width, area.height / squeeze))
            }
        }
    }
}
