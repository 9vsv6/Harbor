package app.harbor.android.ui.tv

import android.animation.ValueAnimator
import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.perf.DeviceTier
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborDisplay
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.Date
import java.util.Locale
import kotlin.random.Random

private const val ROTATE_MS = 13_000L
private const val FADE_MS = 1_600
private const val PICTURE_FADE_MS = 900
private const val PICTURE_LOAD_TIMEOUT_MS = 10_000L
private const val TICK_MS = 4_000L
private const val MAX_ITEMS = 16
/** Past this the screen is no longer held on, so the TV's own screensaver and sleep timer take over. */
private const val HOLD_SCREEN_MS = 60 * 60_000L

// Mirrors PC dark-overlay.tsx: slow orbit + corner hop + dimmer after 10 minutes for OLED panels.
private const val CLOCK_ORBIT_MS = 60_000L
private const val CLOCK_ORBIT_ANIM_MS = 28_000
private const val CLOCK_MOVE_MS = 5 * 60_000L
private const val CLOCK_MOVE_ANIM_MS = 2_000
private const val CLOCK_DIM_MS = 10 * 60_000L
private const val CLOCK_DIM_ANIM_MS = 5_000
/** Multiplies the initial 0.80 / 0.55 opacities down to ~0.54 / ~0.37 without per-frame text recomposition. */
private const val DARK_DIM_ALPHA = 0.68f
internal const val DARK_CLOCK_ANCHOR_COUNT = 4
internal val DARK_CLOCK_OFFSETS: List<Pair<Float, Float>> = listOf(
    0f to 0f,
    -8f to 5f,
    6f to -4f,
    -4f to -7f,
)

internal enum class ScreensaverStyle(val id: String) {
    Artwork("ambient"),
    DarkClock("dark"),
    MyPictures("custom"),
    ;

    companion object {
        fun fromId(id: String?): ScreensaverStyle = entries.firstOrNull { it.id == id } ?: Artwork
    }
}

/** Validates and normalizes an http/https picture web address; returns null if invalid. */
internal fun normalizePictureUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.port > 65535) return null
    return scheme + trimmed.substring(scheme.length)
}

internal fun validPictureUrls(urls: List<String>): List<String> =
    urls.mapNotNull(::normalizePictureUrl).distinct()

internal fun addPictureUrl(urls: List<String>, raw: String): List<String> {
    val normalized = normalizePictureUrl(raw) ?: return urls
    val existing = validPictureUrls(urls)
    return if (normalized in existing) existing else existing + normalized
}

internal fun removePictureUrl(urls: List<String>, url: String): List<String> =
    urls.filterNot { it == url }

internal fun canShowScreensaver(
    style: ScreensaverStyle,
    validPictures: List<String>,
    failedPictures: Set<String>,
    hasArtwork: Boolean,
): Boolean = resolveScreensaverMode(style, validPictures, failedPictures, hasArtwork) != null

internal fun resolveScreensaverMode(
    style: ScreensaverStyle,
    validPictures: List<String>,
    failedPictures: Set<String>,
    hasArtwork: Boolean,
): ScreensaverStyle? = when (style) {
    ScreensaverStyle.DarkClock -> ScreensaverStyle.DarkClock
    ScreensaverStyle.MyPictures -> when {
        validPictures.any { it !in failedPictures } -> ScreensaverStyle.MyPictures
        hasArtwork -> ScreensaverStyle.Artwork
        else -> null
    }
    ScreensaverStyle.Artwork -> if (hasArtwork) ScreensaverStyle.Artwork else null
}

internal fun initialPictureIndex(size: Int, shuffle: Boolean, randomInt: (Int) -> Int = { Random.nextInt(it) }): Int {
    if (size <= 1 || !shuffle) return 0
    return randomInt(size).coerceIn(0, size - 1)
}

internal fun nextPictureIndex(current: Int, size: Int, shuffle: Boolean, randomInt: (Int) -> Int = { Random.nextInt(it) }): Int {
    if (size <= 1) return 0
    val safe = ((current % size) + size) % size
    if (!shuffle) return (safe + 1) % size
    val offset = 1 + randomInt(size - 1).coerceIn(0, size - 2)
    return (safe + offset) % size
}

/** Physical top-left target coordinates for the 4 corners (BottomEnd, TopEnd, TopStart, BottomStart). */
internal fun darkClockAnchorPosition(
    anchorIndex: Int,
    containerWidth: Float,
    containerHeight: Float,
    clockWidth: Float,
    clockHeight: Float,
    marginPx: Float,
    rtl: Boolean,
): Pair<Float, Float> {
    val maxX = (containerWidth - clockWidth).coerceAtLeast(0f)
    val maxY = (containerHeight - clockHeight).coerceAtLeast(0f)
    val startX = (if (rtl) maxX - marginPx else marginPx).coerceIn(0f, maxX)
    val endX = (if (rtl) marginPx else maxX - marginPx).coerceIn(0f, maxX)
    val topY = marginPx.coerceIn(0f, maxY)
    val bottomY = (maxY - marginPx).coerceIn(0f, maxY)
    return when (((anchorIndex % DARK_CLOCK_ANCHOR_COUNT) + DARK_CLOCK_ANCHOR_COUNT) % DARK_CLOCK_ANCHOR_COUNT) {
        0 -> endX to bottomY
        1 -> endX to topY
        2 -> startX to topY
        else -> startX to bottomY
    }
}

internal fun darkClockOrbitOffset(orbitIndex: Int, density: Float): Pair<Float, Float> {
    val idx = ((orbitIndex % DARK_CLOCK_OFFSETS.size) + DARK_CLOCK_OFFSETS.size) % DARK_CLOCK_OFFSETS.size
    val (dx, dy) = DARK_CLOCK_OFFSETS[idx]
    return (dx * density) to (dy * density)
}

/** Big Picture's screensaver (bp-screensaver.tsx): when it's due, what it shows, and the press that ends it. */
object TvScreensaver {
    var active by mutableStateOf(false)
        private set
    /** Live TV is open: its guide is read without touching the remote, and it plays in the corner. */
    var live by mutableStateOf(false)
    /** Home's artwork; the Artwork style stays off until there is some. */
    var items by mutableStateOf<List<Meta>>(emptyList())
        private set
    private var lastInput = SystemClock.uptimeMillis()
    private var swallowing by mutableStateOf(false)
    /** The screensaver, or the press that is just closing it, still owns Back. */
    internal val holdsBack: Boolean get() = active || swallowing

    fun offer(metas: List<Meta>) {
        val next = metas.asSequence().filter { !it.background.isNullOrBlank() }.distinctBy { it.background }.take(MAX_ITEMS).toList()
        if (next.isNotEmpty()) items = next
    }

    /** Another profile's artwork must not show. */
    fun clear() { items = emptyList(); active = false }

    private fun canStart(settings: AppSettings = HarborDisplay.settings): Boolean = canShowScreensaver(
        style = ScreensaverStyle.fromId(settings.screensaverStyle),
        validPictures = validPictureUrls(settings.screensaverPictures),
        failedPictures = emptySet(),
        hasArtwork = items.isNotEmpty(),
    )

    fun preview() { if (canStart()) active = true }
    fun touch() { lastInput = SystemClock.uptimeMillis() }
    fun wake() { touch(); active = false }
    internal fun onBack() { wake(); swallowing = false }
    internal fun startIfIdle(delayMs: Long) {
        if (!active && canStart() && SystemClock.uptimeMillis() - lastInput >= delayMs) active = true
    }

    /** True when the press only woke the screen: the page under it, which nobody can see, never gets it. */
    fun onKey(event: KeyEvent): Boolean {
        touch()
        if (active && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) { active = false; swallowing = true; return true }
        if (active) return true
        if (!swallowing) return false
        if (event.action == KeyEvent.ACTION_UP || event.repeatCount == 0) swallowing = false
        return event.action == KeyEvent.ACTION_UP || event.repeatCount > 0
    }
}

private fun screensaverAnimate(): Boolean = Perf.motion && ValueAnimator.areAnimatorsEnabled()

/** Over the whole app on TV. [blocked] while something else owns the screen. */
@Composable
fun TvScreensaverHost(blocked: Boolean) {
    val settings = HarborDisplay.settings
    val activity = LocalContext.current as? android.app.Activity
    val isBlocked by rememberUpdatedState(blocked)
    // Android 13 and up hand Back's release to the page's own Back handling, past onKey: without this
    // the press that closed the screensaver also left the page under it. Added anew each time, it comes first.
    if (TvScreensaver.holdsBack) androidx.activity.compose.BackHandler { TvScreensaver.onBack() }
    val delayMs = settings.screensaverDelayMin.coerceAtLeast(1) * 60_000L
    LaunchedEffect(settings.screensaver, delayMs) {
        TvScreensaver.touch()
        if (!settings.screensaver) return@LaunchedEffect
        while (true) {
            delay(TICK_MS)
            // A dialog or the keyboard has its own window, whose presses never reach this one.
            if (isBlocked || activity?.hasWindowFocus() != true) TvScreensaver.touch() else TvScreensaver.startIfIdle(delayMs)
        }
    }
    LaunchedEffect(blocked) { if (blocked) TvScreensaver.wake() }

    val validPictures = remember(settings.screensaverPictures) { validPictureUrls(settings.screensaverPictures) }
    var failedPictures by remember(validPictures) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(TvScreensaver.active) {
        if (!TvScreensaver.active && failedPictures.isNotEmpty()) failedPictures = emptySet()
    }
    val style = ScreensaverStyle.fromId(settings.screensaverStyle)
    val mode = resolveScreensaverMode(style, validPictures, failedPictures, TvScreensaver.items.isNotEmpty())
    LaunchedEffect(TvScreensaver.active, mode) {
        if (TvScreensaver.active && mode == null) TvScreensaver.wake()
    }

    val show = TvScreensaver.active && mode != null
    val animate = screensaverAnimate()
    var mounted by remember { mutableStateOf(false) }
    val hostAlpha = remember { Animatable(0f) }
    var renderedMode by remember { mutableStateOf<ScreensaverStyle?>(null) }
    if (show && mode != null) renderedMode = mode

    LaunchedEffect(show, animate) {
        if (show) {
            mounted = true
            if (animate) hostAlpha.animateTo(1f, tween(900)) else hostAlpha.snapTo(1f)
        } else if (mounted) {
            if (animate) hostAlpha.animateTo(0f, tween(420)) else hostAlpha.snapTo(0f)
            mounted = false
            renderedMode = null
        }
    }

    if (!mounted) return
    val activeMode = (if (show) mode else renderedMode) ?: return
    val window = activity?.window
    DisposableEffect(window) {
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(window, show) {
        if (!show) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return@LaunchedEffect
        }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        delay(HOLD_SCREEN_MS)
        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    val overlayModifier = Modifier.graphicsLayer { alpha = hostAlpha.value }
    when (activeMode) {
        ScreensaverStyle.DarkClock -> DarkClockSaver(animate, overlayModifier)
        ScreensaverStyle.MyPictures -> CustomPicturesSaver(
            pictures = validPictures,
            durationSec = settings.screensaverPictureSec,
            shuffle = settings.screensaverShuffle,
            animate = animate,
            onFail = { url -> failedPictures = failedPictures + url },
            modifier = overlayModifier,
        )
        ScreensaverStyle.Artwork -> {
            val art = TvScreensaver.items
            if (art.isNotEmpty()) Saver(art, animate, overlayModifier)
        }
    }
}

@Composable
private fun Saver(items: List<Meta>, animate: Boolean, modifier: Modifier) {
    var index by remember(items) { mutableIntStateOf(0) }
    LaunchedEffect(items) {
        while (items.size > 1) { delay(ROTATE_MS); index++ }
    }
    val current = items[index % items.size]
    Box(modifier.fillMaxSize().background(Color.Black)) {
        // The slide on its way out stays under the new one until that has faded in.
        val shown = if (index > 0) listOf(index - 1, index) else listOf(index)
        shown.forEach { i -> key(i) { Slide(items[i % items.size].background!!, animate) } }
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val whole = Brush.verticalGradient(0f to Color(0x73000000), 0.5f to Color(0x40000000), 1f to Color(0xD9000000))
                val floor = Brush.verticalGradient(
                    0.22f to Color.Transparent, 0.48f to Color(0x38000000), 0.74f to Color(0x80000000), 1f to Color(0xD1000000),
                    startY = size.height / 2, endY = size.height,
                )
                onDrawBehind { drawRect(whole); drawRect(floor) }
            },
        )
        Row(
            Modifier.align(Alignment.TopStart).padding(40.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.harbor_mark), null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(28.dp))
            Text(
                "Harbor", color = Color.White.copy(alpha = 0.85f), fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = app.harbor.android.ui.HarborFonts.display(HarborDisplay.settings.fontPair),
            )
        }
        ClockFace(Modifier.align(Alignment.BottomStart).padding(48.dp))
        Mark(current, Modifier.align(Alignment.BottomEnd).padding(start = 48.dp, end = 48.dp, bottom = 56.dp))
    }
}

@Composable
private fun Slide(url: String, animate: Boolean) {
    val context = LocalContext.current
    val fade = remember { Animatable(if (animate) 0f else 1f) }
    val drift = remember { Animatable(1.03f) }
    if (animate) {
        LaunchedEffect(Unit) { fade.animateTo(1f, tween(FADE_MS, easing = FastOutSlowInEasing)) }
        // The slow drift redraws a full screen of art every frame, which a low-end TV can't spare.
        LaunchedEffect(Unit) { drift.animateTo(1.1f, tween(16_000, easing = LinearEasing)) }
    }
    val request = remember(url) { ImageRequest.Builder(context).data(url).size(1280, 720).precision(Precision.INEXACT).build() }
    AsyncImage(
        request, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer {
            alpha = fade.value; scaleX = drift.value; scaleY = drift.value
            transformOrigin = TransformOrigin(0.5f, 0.42f)
        },
    )
}

@Composable
private fun DarkClockSaver(animate: Boolean, modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current.density
    val marginPx = with(LocalDensity.current) { 48.dp.toPx() }
    val startedAt = remember { System.currentTimeMillis() }
    var orbitIndex by remember { mutableIntStateOf(((startedAt / CLOCK_ORBIT_MS) % DARK_CLOCK_OFFSETS.size).toInt()) }
    var anchorIndex by remember { mutableIntStateOf(((startedAt / CLOCK_MOVE_MS) % DARK_CLOCK_ANCHOR_COUNT).toInt()) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var clockSize by remember { mutableStateOf(IntSize.Zero) }

    val anchorX = remember { Animatable(0f) }
    val anchorY = remember { Animatable(0f) }
    val driftX = remember { Animatable(0f) }
    val driftY = remember { Animatable(0f) }
    val dimAlpha = remember { Animatable(1f) }
    var positioned by remember { mutableStateOf(false) }
    var driftPositioned by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_ORBIT_MS)
            orbitIndex = (orbitIndex + 1) % DARK_CLOCK_OFFSETS.size
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(CLOCK_MOVE_MS)
            anchorIndex = (anchorIndex + 1) % DARK_CLOCK_ANCHOR_COUNT
        }
    }
    LaunchedEffect(animate) {
        delay(CLOCK_DIM_MS)
        if (animate) dimAlpha.animateTo(DARK_DIM_ALPHA, tween(CLOCK_DIM_ANIM_MS, easing = FastOutSlowInEasing))
        else dimAlpha.snapTo(DARK_DIM_ALPHA)
    }
    LaunchedEffect(containerSize, clockSize, anchorIndex, rtl, animate) {
        if (containerSize.width <= 0 || containerSize.height <= 0 || clockSize.width <= 0 || clockSize.height <= 0) return@LaunchedEffect
        val (tx, ty) = darkClockAnchorPosition(
            anchorIndex = anchorIndex,
            containerWidth = containerSize.width.toFloat(),
            containerHeight = containerSize.height.toFloat(),
            clockWidth = clockSize.width.toFloat(),
            clockHeight = clockSize.height.toFloat(),
            marginPx = marginPx,
            rtl = rtl,
        )
        if (!positioned || !animate) {
            anchorX.snapTo(tx)
            anchorY.snapTo(ty)
            positioned = true
        } else {
            coroutineScope {
                launch { anchorX.animateTo(tx, tween(CLOCK_MOVE_ANIM_MS, easing = FastOutSlowInEasing)) }
                launch { anchorY.animateTo(ty, tween(CLOCK_MOVE_ANIM_MS, easing = FastOutSlowInEasing)) }
            }
        }
    }
    LaunchedEffect(orbitIndex, density, positioned, animate) {
        if (!positioned) return@LaunchedEffect
        val (dx, dy) = darkClockOrbitOffset(orbitIndex, density)
        if (!driftPositioned || !animate) {
            driftX.snapTo(dx)
            driftY.snapTo(dy)
            driftPositioned = true
        } else {
            coroutineScope {
                launch { driftX.animateTo(dx, tween(CLOCK_ORBIT_ANIM_MS, easing = FastOutSlowInEasing)) }
                launch { driftY.animateTo(dy, tween(CLOCK_ORBIT_ANIM_MS, easing = FastOutSlowInEasing)) }
            }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black).onSizeChanged { containerSize = it }) {
        // AbsoluteAlignment keeps the translation origin at physical (0, 0) in both LTR and RTL.
        Box(
            Modifier.align(AbsoluteAlignment.TopLeft)
                .onSizeChanged { clockSize = it }
                .graphicsLayer {
                    val maxX = (containerSize.width - clockSize.width).coerceAtLeast(0).toFloat()
                    val maxY = (containerSize.height - clockSize.height).coerceAtLeast(0).toFloat()
                    translationX = (anchorX.value + driftX.value).coerceIn(0f, maxX)
                    translationY = (anchorY.value + driftY.value).coerceIn(0f, maxY)
                    alpha = if (positioned && driftPositioned) dimAlpha.value else 0f
                },
        ) {
            ClockFace(Modifier, timeAlpha = 0.80f, dateAlpha = 0.55f, withShadow = false)
        }
    }
}

private class PictureSlide(val slot: Int, val url: String, val request: ImageRequest)

private fun buildPictureRequest(context: Context, url: String): ImageRequest {
    val low = Perf.tier == DeviceTier.LOW
    return ImageRequest.Builder(context)
        .data(url)
        .size(if (low) 1280 else 1920, if (low) 720 else 1080)
        .precision(Precision.INEXACT)
        .build()
}

@Composable
private fun CustomPicturesSaver(
    pictures: List<String>,
    durationSec: Int,
    shuffle: Boolean,
    animate: Boolean,
    onFail: (String) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val loader = remember(context) { Coil.imageLoader(context) }
    val latestDurationMs by rememberUpdatedState(durationSec.coerceIn(5, 60) * 1_000L)
    val latestShuffle by rememberUpdatedState(shuffle)
    val latestAnimate by rememberUpdatedState(animate)
    val latestOnFail by rememberUpdatedState(onFail)

    var displayed by remember(pictures) { mutableStateOf<PictureSlide?>(null) }
    var outgoing by remember(pictures) { mutableStateOf<PictureSlide?>(null) }

    LaunchedEffect(pictures) {
        if (pictures.isEmpty()) return@LaunchedEffect
        val localFailed = HashSet<String>()
        var slot = 0
        var index = initialPictureIndex(pictures.size, latestShuffle)
        while (true) {
            val pool = pictures.filterNot { it in localFailed }
            if (pool.isEmpty()) break
            val candidateIndex = index.coerceIn(0, pool.lastIndex)
            val candidateUrl = pool[candidateIndex]
            if (displayed?.url == candidateUrl && pool.size == 1) {
                delay(1_000L)
                continue
            }
            val request = buildPictureRequest(context, candidateUrl)
            val loaded = withTimeoutOrNull(PICTURE_LOAD_TIMEOUT_MS) {
                runCatching { loader.execute(request) is SuccessResult }.getOrDefault(false)
            } == true
            if (!loaded) {
                localFailed += candidateUrl
                latestOnFail(candidateUrl)
                val remaining = pictures.filterNot { it in localFailed }
                if (remaining.isEmpty()) break
                index = candidateIndex % remaining.size
                continue
            }
            val prev = displayed
            val next = PictureSlide(++slot, candidateUrl, request)
            outgoing = prev
            displayed = next
            val fadeHoldMs = if (prev != null && latestAnimate) PICTURE_FADE_MS.toLong() + 100L else 0L
            if (prev != null) {
                if (fadeHoldMs > 0L) delay(fadeHoldMs)
                outgoing = null
            }
            val remainingPool = pictures.filterNot { it in localFailed }
            if (remainingPool.size <= 1) {
                delay(1_000L)
                continue
            }
            delay((latestDurationMs - fadeHoldMs).coerceAtLeast(1_000L))
            val nextPool = pictures.filterNot { it in localFailed }
            if (nextPool.isEmpty()) break
            val currentPos = nextPool.indexOf(candidateUrl).takeIf { it >= 0 } ?: (candidateIndex % nextPool.size)
            index = nextPictureIndex(currentPos, nextPool.size, latestShuffle)
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        outgoing?.let { slide ->
            key(slide.slot) {
                AsyncImage(slide.request, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        displayed?.let { slide ->
            key(slide.slot) {
                PictureFadeSlide(slide.request, animate)
            }
        }
    }
}

@Composable
private fun PictureFadeSlide(request: ImageRequest, animate: Boolean) {
    val fade = remember { Animatable(if (animate) 0f else 1f) }
    if (animate) LaunchedEffect(Unit) { fade.animateTo(1f, tween(PICTURE_FADE_MS, easing = FastOutSlowInEasing)) }
    AsyncImage(
        request, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
    )
}

private val glow = TextStyle(shadow = Shadow(Color(0xB3000000), Offset(0f, 4f), 18f))

@Composable
private fun ClockFace(modifier: Modifier, timeAlpha: Float = 1f, dateAlpha: Float = 0.6f, withShadow: Boolean = true) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = Date() } }
    val locale = app.harbor.android.i18n.I18n.locale
    val date = remember(now, locale) { java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), locale).format(now) }
    val base = if (withShadow) glow else TextStyle.Default
    Column(modifier) {
        androidx.compose.material3.Text(
            date.uppercase(locale), color = Color.White.copy(alpha = dateAlpha), fontSize = 15.sp, fontWeight = FontWeight.Medium,
            letterSpacing = if (app.harbor.android.i18n.I18n.rtl) 0.sp else 3.3.sp, style = base,
        )
        androidx.compose.material3.Text(
            DateFormat.getTimeFormat(context).format(now), color = Color.White.copy(alpha = timeAlpha), fontSize = 92.sp, lineHeight = 96.sp,
            // "1:53 PM" stays in that order inside an Arabic page.
            fontWeight = FontWeight.Light, style = base.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun Mark(meta: Meta, modifier: Modifier) {
    var broken by remember(meta.logo) { mutableStateOf(false) }
    val logo = meta.logo?.takeIf { it.isNotBlank() && !broken }
    if (logo != null) {
        AsyncImage(
            logo, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomEnd, onError = { broken = true },
            modifier = modifier.widthIn(max = 400.dp).heightIn(max = 110.dp),
        )
    } else {
        androidx.compose.material3.Text(
            meta.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End, style = glow, modifier = modifier.widthIn(max = 430.dp),
        )
    }
}
