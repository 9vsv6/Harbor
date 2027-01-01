package app.harbor.android.ui.live

import app.harbor.android.ui.theme.glass
import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.harbor.android.data.Net
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveArt
import app.harbor.android.data.iptv.LiveArtwork
import app.harbor.android.data.iptv.WebChannels
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Date

/** PC's --color-danger: LIVE, the now line and progress. */
internal val LiveRed = Color(0xFFE5484D)

/** Harbor's text with its {values} filled in, as PC's t(key, vars). */
internal fun trf(key: String, vararg values: Pair<String, Any>): String =
    values.fold(I18n.tr(key)) { text, (name, value) -> text.replace("{$name}", value.toString()) }

internal fun count(n: Int): String = "%,d".format(n)

internal fun clockTime(context: Context, ms: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(Date(ms)).let { if (I18n.rtl) "\u2066$it\u2069" else it }

/** now-format.ts fmtLeft */
internal fun timeLeft(endMs: Long, nowMs: Long): String? {
    val ms = endMs - nowMs
    if (ms <= 0) return null
    val min = ((ms + 59_999) / 60_000).toInt()
    if (min < 60) return trf("{m}m left", "m" to min.coerceAtLeast(1))
    return if (min % 60 == 0) trf("{h}h left", "h" to min / 60) else trf("{h}h {m}m left", "h" to min / 60, "m" to min % 60)
}

/** guide-utils.ts formatDayLabel */
internal fun dayName(ms: Long, nowMs: Long): String {
    fun day(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    return when (Math.round((day(ms) - day(nowMs)) / 86_400_000.0)) {
        0L -> I18n.tr("Today")
        1L -> I18n.tr("Tomorrow")
        -1L -> I18n.tr("Yesterday")
        else -> java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "EEEMMMd"), I18n.locale).format(Date(ms))
    }
}

internal fun channelNumber(ch: IptvChannel): String? =
    sequenceOf("tvg-chno", "channel-number", "chno").firstNotNullOfOrNull { ch.attrs[it]?.ifBlank { null } }

/** The time, moving every 30 seconds while the page is in front (PC's useNowTick). */
@Composable
internal fun rememberLiveNow(everyMs: Long = 30_000): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, everyMs) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now.longValue = System.currentTimeMillis()
                delay(everyMs)
            }
        }
    }
    return now
}

/** The film's or series' artwork behind what's on, once it's known. */
@Composable
internal fun rememberLiveArt(channel: IptvChannel, title: String): LiveArtwork? {
    val context = LocalContext.current
    val ask = remember(channel.id) { IptvLogic.canHydrate(channel) }
    val art by produceState<LiveArtwork?>(null, title, ask) {
        value = null
        if (ask) {
            // Scrolling past a card doesn't look its programme up.
            delay(250)
            value = LiveArt.find(context, title)
        }
    }
    return art
}

/** A channel's own logo, or a television when it has none or it won't load. */
@Composable
internal fun ChannelLogo(url: String?, modifier: Modifier, icon: Dp = 22.dp, alpha: Float = 1f, fallback: ImageVector = Icons.Outlined.Tv) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url.isNullOrBlank() || failed) Box(modifier, contentAlignment = Alignment.Center) {
        Icon(fallback, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(icon))
    } else {
        // Black lettering (ABC News, CBS) would vanish on the dark cards.
        val logo = app.harbor.android.ui.rememberToneLogo(url)
        AsyncImage(logo.request, null, contentScale = ContentScale.Fit, alpha = alpha, colorFilter = logo.filter, onSuccess = logo.onSuccess, onError = { failed = true }, modifier = modifier)
    }
}

/** "LIVE" with its red dot, on a dark pill. */
@Composable
internal fun LiveTag(modifier: Modifier = Modifier) {
    Row(
        modifier.height(20.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.9f)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(LiveRed))
        Text("LIVE", color = LiveRed, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
    }
}

@Composable
internal fun LiveProgress(progress: Float, modifier: Modifier = Modifier, height: Dp = 3.dp, track: Color = HarborColors.Canvas.copy(alpha = 0.55f)) {
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).clip(CircleShape).background(LiveRed))
    }
}

@Composable
internal fun StarButton(on: Boolean, size: Dp = 32.dp, icon: Dp = 18.dp, plate: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (plate) HarborColors.Canvas.copy(alpha = 0.85f) else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder, I18n.tr(if (on) "Remove from favorites" else "Add to favorites"),
            tint = if (on) HarborColors.Accent else if (plate) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(icon),
        )
    }
}

/** PC's small square button in Live TV's header. */
@Composable
internal fun HeaderButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp), tint: Color = HarborColors.InkMuted, spin: (() -> Float)? = null, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, I18n.tr(label), tint = tint, modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = spin?.invoke() ?: 0f }) }
}

/** Channels that wouldn't start a preview: each visit to one would otherwise run the same failure again. */
private val previewFailed = java.util.Collections.synchronizedSet(HashSet<String>())

/**
 * The channel playing without sound behind its card, as PC's spotlight does. Not on mobile data, and gone
 * the moment the page isn't in front: many providers allow one connection, which the player then needs.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun LivePreview(channel: IptvChannel, modifier: Modifier = Modifier, afterMs: Long = 1_500, onPlaying: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var playing by remember(channel.id) { mutableStateOf(false) }
    LaunchedEffect(playing) { onPlaying(playing) }
    DisposableEffect(channel.id) { onDispose { onPlaying(false) } }
    LaunchedEffect(channel.id, owner) {
        if (channel.url.isBlank() || channel.id in previewFailed) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false) return@repeatOnLifecycle
            delay(afterMs)
            val url = if (!WebChannels.isPage(channel.url)) channel.url else (WebChannels.find(channel.url) as? WebChannels.Found.Stream)?.url
            if (url == null) { previewFailed += channel.id; return@repeatOnLifecycle }
            val headers = IptvLogic.headers(channel)
            val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent(headers["User-Agent"] ?: Net.USER_AGENT)
                .setDefaultRequestProperties(headers - "User-Agent")
            val made = ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))).build()
            try {
                made.volume = 0f
                made.trackSelectionParameters = made.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setMaxVideoSize(1280, 720).build()
                made.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { playing = true }
                    override fun onPlayerError(error: PlaybackException) { previewFailed += channel.id; playing = false; made.stop() }
                })
                player = made
                made.setMediaItem(MediaItem.fromUri(url))
                made.prepare()
                made.play()
                kotlinx.coroutines.awaitCancellation()
            } finally {
                playing = false
                player = null
                made.release()
            }
        }
    }
    val alpha by animateFloatAsState(if (playing) 1f else 0f, tween(420), label = "preview")
    val shown = player ?: return
    AndroidView(
        factory = {
            (android.view.LayoutInflater.from(it).inflate(app.harbor.android.R.layout.live_preview, null) as PlayerView).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            }
        },
        update = { it.player = shown },
        onRelease = { it.player = null },
        modifier = modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
    )
}
