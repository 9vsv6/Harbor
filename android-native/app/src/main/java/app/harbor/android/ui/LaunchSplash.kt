package app.harbor.android.ui

import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.perf.Perf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

// PC src/lib/boot-splash/timeline.ts timings and choreography.
internal const val SPLASH_ARRIVAL_MS = 1100f
internal const val SPLASH_ARRIVAL_END_MS = (76f * SPLASH_ARRIVAL_MS) / 74f
internal const val SPLASH_FOLD_MS = 150f
internal const val SPLASH_READY_FOLD_MS = 300f
internal const val SPLASH_SETTLE_MS = 180f
internal const val SPLASH_FADE_MS = 260f
internal const val SPLASH_ROCK_CYCLE_MS = 1000f
internal const val SPLASH_ROCK_MAX_MS = 60f * SPLASH_ROCK_CYCLE_MS

private data class SplashCopySpec(val tint: Color?, val startFrame: Float)

private val SPLASH_BOATS = listOf(
    SplashCopySpec(Color(0xFFFF00FF), 0f),
    SplashCopySpec(Color(0xFF8200FF), 5f),
    SplashCopySpec(Color(0xFF0065FF), 10f),
    SplashCopySpec(Color(0xFF00EFFF), 15f),
    SplashCopySpec(Color(0xFF00FF33), 20f),
    SplashCopySpec(null, 15f),
)

private val SPLASH_WORDS = listOf(
    SplashCopySpec(Color(0xFFFF00FF), 0f),
    SplashCopySpec(Color(0xFF8200FF), 2f),
    SplashCopySpec(Color(0xFF0065FF), 4f),
    SplashCopySpec(Color(0xFF00EFFF), 6f),
    SplashCopySpec(Color(0xFF00FF33), 8f),
    SplashCopySpec(Color(0xFFF3FF00), 10f),
    SplashCopySpec(Color(0xFFFF0000), 12f),
    SplashCopySpec(null, 14f),
)

internal data class SplashLayout(val markW: Float, val gap: Float, val wordW: Float)
internal data class SplashCopyPose(val x: Float, val y: Float, val scale: Float, val opacity: Float)
internal data class SplashPose(val marks: List<SplashCopyPose>, val words: List<SplashCopyPose>, val edge: Float)

private fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float): (Float) -> Float {
    val cx = 3f * x1
    val bx = 3f * (x2 - x1) - cx
    val ax = 1f - cx - bx
    val cy = 3f * y1
    val by = 3f * (y2 - y1) - cy
    val ay = 1f - cy - by
    fun sx(t: Float) = ((ax * t + bx) * t + cx) * t
    fun sy(t: Float) = ((ay * t + by) * t + cy) * t
    fun dx(t: Float) = (3f * ax * t + 2f * bx) * t + cx
    return { x ->
        when {
            x <= 0f -> 0f
            x >= 1f -> 1f
            else -> {
                var t = x
                for (i in 0 until 8) {
                    val err = sx(t) - x
                    if (abs(err) < 1e-6f) break
                    val d = dx(t)
                    if (abs(d) < 1e-6f) break
                    t -= err / d
                }
                sy(t.coerceIn(0f, 1f))
            }
        }
    }
}

private val boatEase = cubicBezier(0.333f, 0f, 0.667f, 1f)
private val wordEase = cubicBezier(0.333f, 0f, 0.348f, 1f)
private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun splashPose(tMs: Float, layout: SplashLayout): SplashPose {
    val total = layout.markW + layout.gap + layout.wordW
    val f = (tMs.coerceAtLeast(0f) * 74f) / SPLASH_ARRIVAL_MS
    val fadeOut = 1f - ((f - 66f) / 10f).coerceIn(0f, 1f)
    val marks = SPLASH_BOATS.map { b ->
        val local = f - b.startFrame
        val e = boatEase((local / 60f).coerceIn(0f, 1f))
        val opacity = if (b.tint != null) {
            (local / 10f).coerceIn(0f, 1f) * 0.1f * fadeOut
        } else {
            boatEase(((local - 10f) / 49f).coerceIn(0f, 1f))
        }
        SplashCopyPose(
            x = lerpFloat(0.4f * total, 0f, e),
            y = lerpFloat(0.036f * total, 0f, e),
            scale = lerpFloat(1.66f, 1f, e),
            opacity = opacity,
        )
    }
    val lead = marks[0]
    val edge = maxOf(0f, lead.x + (layout.markW / 2f) * (lead.scale - 1f))
    val words = SPLASH_WORDS.map { w ->
        val local = f - w.startFrame
        val e = wordEase((local / 60f).coerceIn(0f, 1f))
        val opacity = if (w.tint != null) {
            if (local >= 0f) 0.2f * fadeOut else 0f
        } else {
            ((f - 40f) / 20f).coerceIn(0f, 1f)
        }
        SplashCopyPose(
            x = lerpFloat(-0.352f * total, 0f, e),
            y = 0f,
            scale = 1f,
            opacity = opacity,
        )
    }
    return SplashPose(marks = marks, words = words, edge = edge)
}

/** Gentle resting rock at the boat's own pace: dips slightly and tilts to -3° and back. */
internal fun rockOffsetYPx(tMs: Float, markW: Float): Float {
    val swing = (1.0 - cos((2.0 * PI * tMs) / SPLASH_ROCK_CYCLE_MS)).toFloat()
    return 0.03f * markW * swing
}

internal fun rockRotationDeg(tMs: Float): Float {
    val swing = (1.0 - cos((2.0 * PI * tMs) / SPLASH_ROCK_CYCLE_MS)).toFloat()
    return -1.5f * swing
}

/**
 * Tracks arrival progress across pace changes (PC `runner.ts` `fold`):
 * Home becoming ready folds the remainder in 300 ms, a user tap or key folds it in 150 ms,
 * and a slower fold never slows down a faster one already underway.
 */
internal class SplashPace(val arrivalEndMs: Float = SPLASH_ARRIVAL_END_MS) {
    private var atMs: Float = 0f
    private var doneMs: Float = 0f
    var rate: Float = 1f
        private set

    fun progressAt(nowMs: Float): Float {
        val elapsed = (nowMs - atMs).coerceAtLeast(0f)
        return (doneMs + elapsed * rate).coerceIn(0f, arrivalEndMs)
    }

    fun isArrived(nowMs: Float): Boolean = progressAt(nowMs) >= arrivalEndMs

    fun remainingRealMs(nowMs: Float): Float {
        val left = (arrivalEndMs - progressAt(nowMs)).coerceAtLeast(0f)
        return if (rate > 0f) left / rate else 0f
    }

    fun fold(nowMs: Float, targetMs: Float) {
        val done = progressAt(nowMs)
        val left = arrivalEndMs - done
        if (left <= 0f || targetMs <= 0f) {
            atMs = nowMs
            doneMs = arrivalEndMs
            return
        }
        if (left / rate <= targetMs) return
        atMs = nowMs
        doneMs = done
        rate = left / targetMs
    }
}

/** True for real user key presses that skip the sail-in; ignores repeats, modifiers, and media/volume keys. */
internal fun isSplashSkipKey(keyCode: Int, action: Int, repeatCount: Int): Boolean {
    if (action != KeyEvent.ACTION_DOWN || repeatCount > 0) return false
    return when (keyCode) {
        KeyEvent.KEYCODE_ALT_LEFT,
        KeyEvent.KEYCODE_ALT_RIGHT,
        KeyEvent.KEYCODE_SHIFT_LEFT,
        KeyEvent.KEYCODE_SHIFT_RIGHT,
        KeyEvent.KEYCODE_CTRL_LEFT,
        KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_META_LEFT,
        KeyEvent.KEYCODE_META_RIGHT,
        KeyEvent.KEYCODE_SYM,
        KeyEvent.KEYCODE_FUNCTION,
        KeyEvent.KEYCODE_CAPS_LOCK,
        KeyEvent.KEYCODE_NUM_LOCK,
        KeyEvent.KEYCODE_SCROLL_LOCK,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_MUTE,
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_RECORD,
        KeyEvent.KEYCODE_MEDIA_EJECT,
        KeyEvent.KEYCODE_MEDIA_CLOSE,
        KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
        KeyEvent.KEYCODE_MEDIA_TOP_MENU,
        KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> false
        else -> true
    }
}

/**
 * Harbor's launch gate: the mark sails in and holds until the first real page (Home, Who's watching,
 * or setup) signals [open]. Once per launch; never longer than 10 s.
 */
object LaunchGate {
    var ready by mutableStateOf(false)
        private set

    internal var skipped by mutableStateOf(false)
        private set

    internal var dismissed by mutableStateOf(false)
        private set

    /** How much of what the TV loads behind the launch screen is there; null until that starts. */
    internal var loaded by mutableStateOf<Float?>(null)
        private set

    fun open() {
        ready = true
    }

    internal fun progress(part: Float) {
        loaded = maxOf(loaded ?: 0f, part.coerceIn(0f, 1f))
    }

    private val opened = mutableSetOf<String>()

    /** TV: a profile chosen in Who's watching gets the launch screen too, the first time its Home loads. */
    internal fun openProfile(profile: String) {
        if (!opened.add(profile) || !dismissed) return
        loaded = null
        skipped = false
        ready = false
        dismissed = false
    }

    /** Folds what is left of the sail-in into 150 ms. */
    fun skip() {
        if (!dismissed) skipped = true
    }

    private var held = 0

    /**
     * Key hook from MainActivity.dispatchKeyEvent; true when the press was the launch screen's own.
     * What lies under it already has focus, and OK played a film nobody had seen yet. Back still leaves.
     */
    fun onKeyEvent(event: KeyEvent): Boolean = onKey(event.keyCode, event.action, event.repeatCount)

    internal fun onKey(code: Int, action: Int, repeat: Int): Boolean {
        if (held != 0 && code == held && (action == KeyEvent.ACTION_UP || repeat > 0)) {
            if (action == KeyEvent.ACTION_UP) held = 0
            return true
        }
        if (dismissed || !isSplashSkipKey(code, action, repeat)) return false
        skip()
        if (code == KeyEvent.KEYCODE_BACK) return false
        held = code
        return true
    }

    internal fun markDismissed() {
        dismissed = true
    }
}

@Composable
fun LaunchSplash() {
    if (LaunchGate.dismissed) return
    val alreadyReady = remember { LaunchGate.ready }
    if (alreadyReady) {
        LaunchedEffect(Unit) { LaunchGate.markDismissed() }
        return
    }

    val context = LocalContext.current
    val animationsEnabled = remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        scale > 0f && Perf.motion
    }

    LaunchedEffect(Unit) {
        delay(10_000)
        LaunchGate.open()
    }

    val pace = remember { SplashPace() }
    val arrivalMs = remember { mutableFloatStateOf(if (animationsEnabled) 0f else SPLASH_ARRIVAL_END_MS) }
    val rockMs = remember { mutableFloatStateOf(0f) }
    val settleFactor = remember { mutableFloatStateOf(if (animationsEnabled) 1f else 0f) }
    val splashAlpha = remember { mutableFloatStateOf(1f) }
    var showTrails by remember { mutableStateOf(animationsEnabled) }

    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            snapshotFlow { LaunchGate.ready }.first { it }
            LaunchGate.markDismissed()
            return@LaunchedEffect
        }
        var startNanos = -1L
        var hurried = false
        var userSkipped = false
        var fadeStartMs = -1f
        var rockFrozenMs = 0f
        while (true) {
            val frameNanos = withFrameNanos { it }
            if (startNanos < 0L) startNanos = frameNanos
            val nowMs = (frameNanos - startNanos) / 1_000_000f

            if (!userSkipped && LaunchGate.skipped) {
                userSkipped = true
                pace.fold(nowMs, SPLASH_FOLD_MS)
            }
            if (!hurried && LaunchGate.ready) {
                hurried = true
                pace.fold(nowMs, SPLASH_READY_FOLD_MS)
            }

            val progress = pace.progressAt(nowMs)
            arrivalMs.floatValue = progress
            val arrived = progress >= SPLASH_ARRIVAL_END_MS
            if (arrived && showTrails) showTrails = false

            if (fadeStartMs < 0f) {
                rockMs.floatValue = nowMs.coerceAtMost(SPLASH_ROCK_MAX_MS)
                if (arrived && LaunchGate.ready) {
                    fadeStartMs = nowMs
                    rockFrozenMs = rockMs.floatValue
                }
            } else {
                val fadeElapsed = (nowMs - fadeStartMs).coerceAtLeast(0f)
                val settleT = (fadeElapsed / SPLASH_SETTLE_MS).coerceIn(0f, 1f)
                val settleEase = 1f - (1f - settleT) * (1f - settleT)
                rockMs.floatValue = rockFrozenMs
                settleFactor.floatValue = 1f - settleEase

                val fadeT = (fadeElapsed / SPLASH_FADE_MS).coerceIn(0f, 1f)
                val fadeEase = 1f - (1f - fadeT) * (1f - fadeT)
                splashAlpha.floatValue = 1f - fadeEase
                if (fadeT >= 1f) {
                    LaunchGate.markDismissed()
                    break
                }
            }
        }
    }

    val density = LocalDensity.current
    val markPainter = painterResource(R.drawable.harbor_mark)
    // Your own mark or name, or the theme's, sails in alone: Harbor's coloured trails are cut to its own shapes.
    var ownMark by remember { mutableStateOf(app.harbor.android.ui.theme.HarborLogo.mark) }
    var ownWord by remember { mutableStateOf(app.harbor.android.ui.theme.HarborLogo.wordmark) }
    val displayFont = HarborFonts.display(HarborDisplay.fontPair)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = splashAlpha.floatValue }
            .background(HarborColors.Canvas)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                LaunchGate.skip()
            },
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxWidth < 480.dp
        val markWidth = if (compact) 62.dp else 88.dp
        val markHeight = markWidth * (642.88f / 700f)
        val gap = markWidth * 0.08f
        val wordFontSize = if (compact) 36.sp else 50.sp

        val markWidthPx = with(density) { markWidth.toPx() }
        val gapPx = with(density) { gap.toPx() }
        val wordWidthPx = remember(markWidthPx) { mutableFloatStateOf(markWidthPx * 2.5f) }

        fun currentPose(): SplashPose = splashPose(
            tMs = arrivalMs.floatValue,
            layout = SplashLayout(markWidthPx, gapPx, wordWidthPx.floatValue),
        )

        // The brand lockup is always boat-then-word so the boat never sails across the letters in RTL.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(markWidth, markHeight)) {
                    val boatIndices = if (showTrails) SPLASH_BOATS.indices else (SPLASH_BOATS.lastIndex..SPLASH_BOATS.lastIndex)
                    for (i in boatIndices) {
                        val spec = SPLASH_BOATS[i]
                        val boat = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val m = currentPose().marks[i]
                                    val rockT = rockMs.floatValue
                                    val settle = settleFactor.floatValue
                                    transformOrigin = TransformOrigin(0.5f, 0.6f)
                                    translationX = m.x
                                    translationY = m.y + rockOffsetYPx(rockT, markWidthPx) * settle
                                    scaleX = m.scale
                                    scaleY = m.scale
                                    rotationZ = rockRotationDeg(rockT) * settle
                                    alpha = m.opacity
                                }
                        if (ownMark != null) {
                            if (i == SPLASH_BOATS.lastIndex) coil.compose.AsyncImage(ownMark, "Harbor", boat, contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { ownMark = null })
                        } else Icon(
                            painter = markPainter,
                            contentDescription = if (spec.tint == null) "Harbor" else null,
                            tint = spec.tint ?: HarborColors.Ink,
                            modifier = boat,
                        )
                    }
                }
                Spacer(Modifier.width(gap))
                Box(
                    Modifier
                        .onSizeChanged { if (it.width > 0) wordWidthPx.floatValue = it.width.toFloat() }
                        .drawWithContent {
                            val edge = currentPose().edge
                            clipRect(
                                left = edge,
                                top = -size.height * 0.35f,
                                right = size.width + size.width * 0.5f,
                                bottom = size.height * 1.35f,
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        },
                ) {
                    val wordIndices = if (showTrails) SPLASH_WORDS.indices else (SPLASH_WORDS.lastIndex..SPLASH_WORDS.lastIndex)
                    for (i in wordIndices) {
                        val spec = SPLASH_WORDS[i]
                        val word = Modifier.graphicsLayer {
                                val w = currentPose().words[i]
                                translationX = w.x
                                alpha = w.opacity
                            }
                        if (ownWord != null) {
                            if (i == SPLASH_WORDS.lastIndex) coil.compose.AsyncImage(
                                ownWord, null, word.height(markHeight).widthIn(max = markWidth * 3f), contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { ownWord = null },
                            )
                        } else NameText(
                            "Harbor",
                            color = spec.tint ?: HarborColors.Ink,
                            fontSize = wordFontSize,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = displayFont,
                            maxLines = 1,
                            softWrap = false,
                            modifier = word,
                        )
                    }
                }
            }
        }
        // A TV loads Home's pictures behind this, so it shows how far along that is.
        if (Perf.isTv && !showTrails) LaunchProgress(Modifier.padding(top = markHeight + 72.dp))
    }
}

/** A thin line under the mark, as wide as the name and mark together. */
@Composable
private fun LaunchProgress(modifier: Modifier) {
    val part by androidx.compose.animation.core.animateFloatAsState(
        0.08f + 0.92f * if (LaunchGate.ready) 1f else LaunchGate.loaded ?: 0f, androidx.compose.animation.core.tween(220), label = "launch progress",
    )
    Box(
        modifier.width(220.dp).height(3.dp).drawBehind {
            val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
            drawRoundRect(HarborColors.Ink.copy(alpha = 0.14f), cornerRadius = round)
            val filled = size.width * part
            val start = if (layoutDirection == LayoutDirection.Rtl) size.width - filled else 0f
            drawRoundRect(HarborColors.Accent, topLeft = androidx.compose.ui.geometry.Offset(start, 0f), size = androidx.compose.ui.geometry.Size(filled, size.height), cornerRadius = round)
        },
    )
}
