package app.harbor.android.ui.tv

import android.os.SystemClock
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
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
import app.harbor.android.i18n.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Meta
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborDisplay
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale

private const val ROTATE_MS = 13_000L
private const val FADE_MS = 1_600
private const val TICK_MS = 4_000L
private const val MAX_ITEMS = 16
/** Past this the screen is no longer held on, so the TV's own screensaver and sleep timer take over. */
private const val HOLD_SCREEN_MS = 60 * 60_000L

/** Big Picture's screensaver (bp-screensaver.tsx): when it's due, what it shows, and the press that ends it. */
object TvScreensaver {
    var active by mutableStateOf(false)
        private set
    /** Live TV is open: its guide is read without touching the remote, and it plays in the corner. */
    var live by mutableStateOf(false)
    /** Home's artwork; the saver stays off until there is some. */
    var items by mutableStateOf<List<Meta>>(emptyList())
        private set
    private var lastInput = SystemClock.uptimeMillis()
    private var swallowing = false

    fun offer(metas: List<Meta>) {
        val next = metas.asSequence().filter { !it.background.isNullOrBlank() }.distinctBy { it.background }.take(MAX_ITEMS).toList()
        if (next.isNotEmpty()) items = next
    }

    /** Another profile's artwork must not show. */
    fun clear() { items = emptyList(); active = false }

    fun preview() { if (items.isNotEmpty()) active = true }
    fun touch() { lastInput = SystemClock.uptimeMillis() }
    fun wake() { touch(); active = false }
    internal fun startIfIdle(delayMs: Long) {
        if (!active && items.isNotEmpty() && SystemClock.uptimeMillis() - lastInput >= delayMs) active = true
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

/** Over the whole app on TV. [blocked] while something else owns the screen. */
@Composable
fun TvScreensaverHost(blocked: Boolean) {
    val settings = HarborDisplay.settings
    val activity = LocalContext.current as? android.app.Activity
    val isBlocked by rememberUpdatedState(blocked)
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

    val show = TvScreensaver.active && TvScreensaver.items.isNotEmpty()
    val alpha by animateFloatAsState(if (show) 1f else 0f, tween(if (show) 900 else 420), label = "saver")
    if (!show && alpha == 0f) return
    val window = activity?.window
    DisposableEffect(window) {
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(window, show) {
        if (!show) return@LaunchedEffect
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        delay(HOLD_SCREEN_MS)
        window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    Saver(TvScreensaver.items, Modifier.graphicsLayer { this.alpha = alpha })
}

@Composable
private fun Saver(items: List<Meta>, modifier: Modifier) {
    var index by remember(items) { mutableIntStateOf(0) }
    LaunchedEffect(items) {
        while (items.size > 1) { delay(ROTATE_MS); index++ }
    }
    val current = items[index % items.size]
    Box(modifier.fillMaxSize().background(Color.Black)) {
        // The slide on its way out stays under the new one until that has faded in.
        val shown = if (index > 0) listOf(index - 1, index) else listOf(index)
        shown.forEach { i -> key(i) { Slide(items[i % items.size].background!!) } }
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
private fun Slide(url: String) {
    val context = LocalContext.current
    val fade = remember { Animatable(0f) }
    val drift = remember { Animatable(1.03f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(FADE_MS, easing = FastOutSlowInEasing)) }
    // The slow drift redraws a full screen of art every frame, which a low-end TV can't spare.
    if (Perf.motion) LaunchedEffect(Unit) { drift.animateTo(1.1f, tween(16_000, easing = LinearEasing)) }
    val request = remember(url) { ImageRequest.Builder(context).data(url).size(1280, 720).precision(Precision.INEXACT).build() }
    AsyncImage(
        request, null, contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer {
            alpha = fade.value; scaleX = drift.value; scaleY = drift.value
            transformOrigin = TransformOrigin(0.5f, 0.42f)
        },
    )
}

private val glow = TextStyle(shadow = Shadow(Color(0xB3000000), Offset(0f, 4f), 18f))

@Composable
private fun ClockFace(modifier: Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = Date() } }
    val locale = app.harbor.android.i18n.I18n.locale
    val date = remember(now, locale) { java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), locale).format(now) }
    Column(modifier) {
        androidx.compose.material3.Text(
            date.uppercase(locale), color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, fontWeight = FontWeight.Medium,
            letterSpacing = if (app.harbor.android.i18n.I18n.rtl) 0.sp else 3.3.sp, style = glow,
        )
        androidx.compose.material3.Text(
            DateFormat.getTimeFormat(context).format(now), color = Color.White, fontSize = 92.sp, lineHeight = 96.sp,
            // "1:53 PM" stays in that order inside an Arabic page.
            fontWeight = FontWeight.Light, style = glow.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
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
