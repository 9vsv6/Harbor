package app.harbor.android.ui.ebook

import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Mirrors PC src/views/manga/manga-reader/flipbook.ts and harbor-reader.tsx Book Mode.
 * Compose Canvas page-curl engine: supports interactive finger-drag curl from page edges
 * as well as programmatic animated page-turns with realistic cylindrical paper shading,
 * cast shadows, spine crease, and optional page-turn sound.
 */
@Composable
internal fun FlipbookCurlHost(
    enabled: Boolean,
    paperColor: Color,
    isSpread: Boolean,
    soundEnabled: Boolean,
    turnTrigger: Int,
    turnDirection: Int,
    onTurnCommitted: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val commit by rememberUpdatedState(onTurnCommitted)
    val latestSound by rememberUpdatedState(soundEnabled)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curlProgress = remember { Animatable(0f) }
    var activeDir by remember { mutableIntStateOf(1) } // 1 = forward (right->left), -1 = backward (left->right)
    var dragging by remember { mutableStateOf(false) }

    val soundPool = remember {
        SoundPool.Builder()
            .setMaxStreams(1)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .build(),
            ).build()
    }
    var soundId by remember { mutableIntStateOf(0) }
    DisposableEffect(soundPool) {
        runCatching { context.assets.openFd("ebook/page-turn.mp3").use { soundId = soundPool.load(it, 1) } }
        onDispose { soundPool.release() }
    }
    fun playSound() {
        if (latestSound && soundId != 0) soundPool.play(soundId, 0.35f, 0.35f, 1, 0, 1f)
    }

    // A newly loaded chapter must not replay the previous chapter's turn request.
    var previousTrigger by remember { mutableIntStateOf(turnTrigger) }
    LaunchedEffect(turnTrigger) {
        if (turnTrigger == previousTrigger) return@LaunchedEffect
        previousTrigger = turnTrigger
        if (!enabled) return@LaunchedEffect
        activeDir = if (turnDirection >= 0) 1 else -1
        playSound()
        curlProgress.snapTo(0.05f)
        curlProgress.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
        commit(activeDir)
        curlProgress.snapTo(0f)
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        // Start interactive curl when dragging near either edge or anywhere horizontally
                        activeDir = if (start.x >= width * 0.45f) 1 else -1
                        totalDrag = 0f
                        dragging = true
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalDrag += dragAmount
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val directional = if (activeDir == 1) -totalDrag else totalDrag
                        val fraction = (directional / (width * 0.72f)).coerceIn(0f, 1f)
                        scope.launch { curlProgress.snapTo(fraction) }
                    },
                    onDragCancel = {
                        dragging = false
                        scope.launch { curlProgress.animateTo(0f, tween(220)) }
                    },
                    onDragEnd = {
                        dragging = false
                        val directional = if (activeDir == 1) -totalDrag else totalDrag
                        val committed = curlProgress.value >= 0.28f || directional > size.width * 0.22f
                        scope.launch {
                            if (committed) {
                                playSound()
                                curlProgress.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
                                commit(activeDir)
                                curlProgress.snapTo(0f)
                            } else {
                                curlProgress.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                            }
                        }
                    },
                )
            },
    ) {
        content()

        val p = curlProgress.value
        if (enabled && (p > 0.005f || isSpread)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Subtle center spine shadow in two-column / spread mode
                if (isSpread) {
                    val gutterW = 28f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.42f to Color.Black.copy(alpha = 0.14f),
                            0.5f to Color.Black.copy(alpha = 0.26f),
                            0.58f to Color.Black.copy(alpha = 0.10f),
                            1f to Color.Transparent,
                            startX = w / 2f - gutterW,
                            endX = w / 2f + gutterW,
                        ),
                        topLeft = Offset(w / 2f - gutterW, 0f),
                        size = Size(gutterW * 2f, h),
                    )
                }

                if (p > 0.005f) {
                    val foldX = if (activeDir == 1) w * (1f - p) else w * p
                    val curlRadius = (w * 0.18f * (1f - abs(p - 0.5f) * 1.4f)).coerceAtLeast(18f)
                    val curlBackEdge = if (activeDir == 1) (foldX + curlRadius).coerceAtMost(w) else (foldX - curlRadius).coerceAtLeast(0f)
                    val shadowWidth = curlRadius * 1.35f

                    // 1. Cast drop shadow on the page beneath the curl
                    val shadowStart = if (activeDir == 1) (foldX - shadowWidth).coerceAtLeast(0f) else foldX
                    val shadowEnd = if (activeDir == 1) foldX else (foldX + shadowWidth).coerceAtMost(w)
                    if (shadowEnd > shadowStart) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                if (activeDir == 1) listOf(Color.Transparent, Color.Black.copy(alpha = 0.34f * (1f - p * 0.4f)))
                                else listOf(Color.Black.copy(alpha = 0.34f * (1f - p * 0.4f)), Color.Transparent),
                                startX = shadowStart,
                                endX = shadowEnd,
                            ),
                            topLeft = Offset(shadowStart, 0f),
                            size = Size(shadowEnd - shadowStart, h),
                        )
                    }

                    // 2. Revealed page tint behind the curled flap
                    val revealedLeft = if (activeDir == 1) foldX else 0f
                    val revealedW = if (activeDir == 1) (w - foldX) else foldX
                    if (revealedW > 0f) {
                        drawRect(
                            color = paperColor.copy(alpha = 0.28f),
                            topLeft = Offset(revealedLeft, 0f),
                            size = Size(revealedW, h),
                        )
                    }

                    // 3. Curled page back cylinder with specular paper highlight & crease
                    val flapLeft = minOf(foldX, curlBackEdge)
                    val flapRight = maxOf(foldX, curlBackEdge)
                    val flapW = (flapRight - flapLeft).coerceAtLeast(1f)
                    val paperBack = Color(
                        red = (paperColor.red * 0.92f + 0.06f).coerceIn(0f, 1f),
                        green = (paperColor.green * 0.91f + 0.05f).coerceIn(0f, 1f),
                        blue = (paperColor.blue * 0.88f + 0.04f).coerceIn(0f, 1f),
                        alpha = 0.96f,
                    )
                    val curlPath = Path().apply {
                        val skew = h * 0.025f * p * (1f - p) * 4f
                        moveTo(flapLeft, 0f)
                        lineTo(flapRight, skew)
                        lineTo(flapRight, h - skew)
                        lineTo(flapLeft, h)
                        close()
                    }
                    drawPath(
                        path = curlPath,
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Black.copy(alpha = 0.24f),
                            0.18f to paperBack,
                            0.52f to Color.White.copy(alpha = 0.72f),
                            0.85f to paperBack.copy(alpha = 0.92f),
                            1.0f to Color.Black.copy(alpha = 0.22f),
                            startX = flapLeft,
                            endX = flapRight,
                        ),
                    )

                    // 4. Outer shadow cast by the curled flap onto the revealed page
                    val outerStart = if (activeDir == 1) curlBackEdge else (curlBackEdge - shadowWidth * 0.55f).coerceAtLeast(0f)
                    val outerEnd = if (activeDir == 1) (curlBackEdge + shadowWidth * 0.55f).coerceAtMost(w) else curlBackEdge
                    if (outerEnd > outerStart) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                if (activeDir == 1) listOf(Color.Black.copy(alpha = 0.22f), Color.Transparent)
                                else listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f)),
                                startX = outerStart,
                                endX = outerEnd,
                            ),
                            topLeft = Offset(outerStart, 0f),
                            size = Size(outerEnd - outerStart, h),
                        )
                    }
                }
            }
        }
    }
}
