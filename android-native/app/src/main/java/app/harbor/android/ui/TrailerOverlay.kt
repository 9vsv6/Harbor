package app.harbor.android.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.TextureView
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.cast.MediaSeekOptions
import app.harbor.android.player.CastItem
import app.harbor.android.player.CastLoader
import app.harbor.android.player.CastPanel
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import app.harbor.android.data.Net
import app.harbor.android.data.TrailerStream
import app.harbor.android.data.Trailers
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Mirrors views/detail/trailer-overlay.tsx. A separate translucent window keeps native PiP
 * scoped to the trailer, rather than putting the entire detail screen into the PiP window. */
class TrailerActivity : FragmentActivity() {
    private var player: ExoPlayer? = null
    private var fallback: android.webkit.WebView? = null
    private var pip by mutableStateOf(false)
    private var close: (() -> Unit)? = null
    private var keyboard: ((Int) -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 31) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = (32 * resources.displayMetrics.density).toInt() }
        }
        val ids = intent.getStringArrayListExtra("ids").orEmpty().filter { it.matches(Regex("[A-Za-z0-9_-]{11}")) }.distinct()
        if (ids.isEmpty()) { finish(); return }
        setContent {
            HarborTheme {
                TrailerOverlay(ids, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("logo"), pip,
                    attach = { player = it }, attachFallback = { fallback = it }, bindClose = { close = it }, bindKeys = { keyboard = it },
                    enterPip = {
                        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
                        }
                    },
                    pipSupported = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE),
                    finish = { finish() })
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) { close?.invoke(); return true }
            if (keyboard?.invoke(event.keyCode) == true) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip = isInPictureInPictureMode
        if (!pip && !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) close?.invoke()
    }

    override fun onResume() {
        super.onResume()
        fallback?.onResume()
    }

    override fun onStop() {
        fallback?.onPause()
        if (!isInPictureInPictureMode) player?.pause()
        super.onStop()
    }

    companion object {
        fun open(context: Context, ids: List<String>, title: String, logo: String?) {
            context.startActivity(Intent(context, TrailerActivity::class.java)
                .putStringArrayListExtra("ids", ArrayList(ids)).putExtra("title", title).putExtra("logo", logo))
        }
    }
}

@Composable
private fun TrailerOverlay(
    ids: List<String>, title: String, logo: String?, pip: Boolean,
    attach: (ExoPlayer?) -> Unit, attachFallback: (android.webkit.WebView?) -> Unit, bindClose: (() -> Unit) -> Unit, bindKeys: ((Int) -> Boolean) -> Unit,
    enterPip: () -> Unit, pipSupported: Boolean, finish: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val player = remember {
        ExoPlayer.Builder(context).setLoadControl(Trailers.loadControl()).build().apply {
            setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
        }
    }
    val cast = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    var castSession by remember { mutableStateOf<CastSession?>(null) }
    var castOpen by remember { mutableStateOf(false) }
    var remote by remember { mutableStateOf<RemoteMediaClient?>(null) }
    var open by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<TrailerStream?>(null) }
    var candidate by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0) }
    var duration by remember { mutableLongStateOf(0) }
    var volume by remember { mutableFloatStateOf(1f) }
    var muted by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var remaining by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var scrubbing by remember { mutableStateOf(false) }
    var wake by remember { mutableIntStateOf(0) }
    val quality = HarborDisplay.settings.trailerQuality
    val height = Trailers.height(quality)
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            player.pause()
            remote?.stop()
            open = false
            scope.launch { delay(280); finish() }
        }
    }
    val seek: (Long) -> Unit = { target ->
        val time = target.coerceIn(0, duration)
        if (remote != null) remote?.seek(MediaSeekOptions.Builder().setPosition(time).build()) else player.seekTo(time)
        position = time
    }
    val toggle: () -> Unit = {
        if (remote != null) {
            if (remote?.isPlaying == true) remote?.pause() else remote?.play()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.playWhenReady = !player.playWhenReady
        }
        chrome = true; wake++
    }
    val changeVolume: (Float) -> Unit = {
        volume = it.coerceIn(0f, 1f)
        if (volume > 0) muted = false
        player.volume = if (muted) 0f else volume
        remote?.setStreamVolume(volume.toDouble()); remote?.setStreamMute(muted)
        chrome = true; wake++
    }
    val toggleMute: () -> Unit = { muted = !muted; player.volume = if (muted) 0f else volume; remote?.setStreamMute(muted); wake++ }
    SideEffect {
        bindClose { if (castOpen) castOpen = false else dismiss() }
        bindKeys { key ->
            if (castOpen) return@bindKeys false
            when (key) {
                KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> toggle()
                KeyEvent.KEYCODE_DPAD_LEFT -> seek(position - 10_000)
                KeyEvent.KEYCODE_DPAD_RIGHT -> seek(position + 10_000)
                KeyEvent.KEYCODE_DPAD_UP -> changeVolume(volume + 0.05f)
                KeyEvent.KEYCODE_DPAD_DOWN -> changeVolume(volume - 0.05f)
                KeyEvent.KEYCODE_M -> toggleMute()
                KeyEvent.KEYCODE_U -> if (pipSupported) enterPip()
                else -> return@bindKeys false
            }
            chrome = true; wake++; true
        }
    }
    BackHandler { if (castOpen) castOpen = false else dismiss() }
    LaunchedEffect(castSession) { if (castSession != null) castOpen = false }
    LaunchedEffect(Unit) { open = true }
    DisposableEffect(cast) {
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(session: CastSession, id: String) { castSession = session }
            override fun onSessionResumed(session: CastSession, suspended: Boolean) { castSession = session }
            override fun onSessionEnded(session: CastSession, error: Int) {
                val resume = playing
                remote = null; castSession = null
                player.seekTo(position); player.playWhenReady = resume
            }
            override fun onSessionStarting(session: CastSession) {}
            override fun onSessionStartFailed(session: CastSession, error: Int) {}
            override fun onSessionEnding(session: CastSession) {}
            override fun onSessionResuming(session: CastSession, id: String) {}
            override fun onSessionResumeFailed(session: CastSession, error: Int) {}
            override fun onSessionSuspended(session: CastSession, reason: Int) {}
        }
        cast?.sessionManager?.addSessionManagerListener(listener, CastSession::class.java)
        castSession = cast?.sessionManager?.currentCastSession?.takeIf { it.isConnected }
        onDispose { cast?.sessionManager?.removeSessionManagerListener(listener, CastSession::class.java) }
    }
    LaunchedEffect(castSession, source) {
        val session = castSession ?: return@LaunchedEffect
        val stream = source ?: return@LaunchedEffect
        val client = session.remoteMediaClient ?: return@LaunchedEffect
        // A receiver needs a muxed URL; it cannot merge ExoPlayer's separate audio/video sources.
        val url = if (stream.audio == null) stream.video else Trailers.stream(ids[candidate], height)
        if (url != null) {
            val time = player.currentPosition
            player.pause(); remote = client
            CastLoader.load(client, CastItem(url, title, null, logo, time))
        }
    }
    LaunchedEffect(quality, candidate) {
        source = null; failed = false; buffering = true
        player.stop()
        if (candidate >= ids.size) { failed = true; buffering = false; return@LaunchedEffect }
        source = Trailers.playable(ids[candidate], height)
        if (source == null) candidate++
    }
    LaunchedEffect(source) {
        val stream = source ?: return@LaunchedEffect
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent(Net.USER_AGENT)
        val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(app.harbor.android.data.YoutubeChunkedDataSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context, http)))
        fun media(uri: String, mime: String?) = factory.createMediaSource(MediaItem.Builder().setUri(uri).apply { if (mime != null) setMimeType(mime) }.build())
        val video = media(stream.video, stream.videoMime)
        player.setMediaSource(stream.audio?.let { androidx.media3.exoplayer.source.MergingMediaSource(video, media(it, stream.audioMime)) } ?: video)
        player.prepare(); player.playWhenReady = remote == null && !closing && lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    }
    DisposableEffect(player) {
        attach(player)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; chrome = true; wake++ }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
            override fun onPlayerError(error: PlaybackException) {
                ids.getOrNull(candidate)?.let { Trailers.invalidate(it, height) }
                candidate++
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release(); attach(null) }
    }
    LaunchedEffect(player) {
        while (true) {
            val client = remote
            position = (client?.approximateStreamPosition ?: player.currentPosition).coerceAtLeast(0)
            duration = (client?.streamDuration ?: player.duration).coerceAtLeast(0)
            if (client != null) { playing = client.isPlaying; buffering = client.isBuffering }
            delay(200)
        }
    }
    LaunchedEffect(wake, playing, scrubbing) {
        chrome = true
        if (playing && !scrubbing) { delay(2400); chrome = false }
    }
    val easing = remember { CubicBezierEasing(0.32f, 0.72f, 0.24f, 1f) }
    val backdrop by animateFloatAsState(if (open) 0.82f else 0f, tween(360, easing = easing), label = "trailer backdrop")
    val opacity by animateFloatAsState(if (open) 1f else 0f, tween(320), label = "trailer opacity")
    val scale by animateFloatAsState(if (open) 1f else 0.93f, tween(420, easing = easing), label = "trailer card")
    val closeOpacity by animateFloatAsState(if (open) 1f else 0f, tween(320, delayMillis = 60), label = "trailer close")
    val closeScale by animateFloatAsState(if (open) 1f else 0.85f, tween(360, delayMillis = 60, easing = easing), label = "trailer close scale")
    val hintOpacity by animateFloatAsState(if (open) 1f else 0f, tween(320, delayMillis = 220), label = "trailer hint")
    val controlsAlpha by animateFloatAsState(if (chrome) 1f else 0f, tween(200), label = "trailer controls")
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (pip) 1f else backdrop)).clickable(enabled = !pip, onClick = dismiss).pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Move) { chrome = true; wake++ }
            }
        }
    }) {
        val phone = LocalConfiguration.current.smallestScreenWidthDp < 600
        val cardWidth = if (pip) maxWidth else minOf(1280.dp, maxWidth * (if (phone) 0.94f else 0.86f), (maxHeight - 120.dp).coerceAtLeast(100.dp) * 16 / 9)
        val compact = cardWidth < 550.dp
        Box(Modifier.align(Alignment.Center).width(cardWidth).aspectRatio(16f / 9f)
            .graphicsLayer { alpha = if (pip) 1f else opacity; scaleX = if (pip) 1f else scale; scaleY = scaleX; shadowElevation = 30.dp.toPx(); shape = RoundedCornerShape(if (pip) 0.dp else 22.dp); clip = true }
            .background(Color.Black).clickable { if (chrome) toggle() else { chrome = true; wake++ } }) {
            if (source != null) {
                AndroidView(factory = { TextureView(it).also(player::setVideoTextureView) },
                    update = { view -> view.post {
                        val w = view.width.toFloat(); val h = view.height.toFloat()
                        if (w > 0 && h > 0 && videoSize.width > 0 && videoSize.height > 0) {
                            val ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                            view.setTransform(android.graphics.Matrix().apply {
                                if (ratio > w / h) setScale(1f, w / h / ratio, w / 2, h / 2)
                                else setScale(ratio / (w / h), 1f, w / 2, h / 2)
                            })
                        }
                    } }, modifier = Modifier.fillMaxSize())
                if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White.copy(alpha = 0.85f), strokeWidth = 2.5.dp)
                if (!pip && controlsAlpha > 0f) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .graphicsLayer { alpha = controlsAlpha }.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f), Color.Black.copy(alpha = 0.95f))))
                    .padding(start = if (compact) 12.dp else 28.dp, end = if (compact) 12.dp else 28.dp, top = if (compact) 12.dp else 64.dp, bottom = if (compact) 6.dp else 24.dp)
                    .clickable(enabled = chrome) { wake++ }) {
                    TrailerTrack(if (duration > 0) position.toFloat() / duration else 0f, Color.White, false, chrome,
                        onActive = { scrubbing = it; wake++ }, onChange = { seek((duration * it).toLong()) }, previewLabel = { trailerTime((duration * it).toLong()) })
                    Row(Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        TrailerIconButton(if (playing) "Pause ? Space" else "Play ? Space", onClick = toggle, enabled = chrome, modifier = Modifier.size(if (compact) 36.dp else 48.dp)) {
                            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        TextButton(onClick = { remaining = !remaining; wake++ }, enabled = chrome, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text((if (remaining) "−${trailerTime(duration - position)}" else trailerTime(position)) + " / " + trailerTime(duration), color = Color.White.copy(alpha = 0.9f), fontFamily = FontFamily.Monospace, fontSize = if (compact) 11.sp else 15.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { val speeds = listOf(1f, 1.25f, 1.5f, 2f); speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]; player.setPlaybackSpeed(speed); remote?.setPlaybackRate(speed.toDouble()); wake++ }, enabled = chrome, modifier = Modifier.width(if (compact) 42.dp else 56.dp), contentPadding = PaddingValues(0.dp)) {
                            Text("${speed.toString().removeSuffix(".0")}×", color = Color.White, fontSize = if (compact) 12.sp else 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (pipSupported && remote == null) TrailerIconButton("Picture in Picture ? U", onClick = enterPip, enabled = chrome, modifier = Modifier.size(if (compact) 36.dp else 44.dp)) {
                            Icon(Icons.Rounded.PictureInPictureAlt, "Picture in Picture", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        TrailerIconButton(if (muted) "Unmute ? M" else "Mute ? M", onClick = toggleMute, enabled = chrome, modifier = Modifier.size(if (compact) 36.dp else 44.dp)) {
                            Icon(if (muted || volume == 0f) Icons.AutoMirrored.Rounded.VolumeOff else if (volume < 0.5f) Icons.AutoMirrored.Rounded.VolumeDown else Icons.AutoMirrored.Rounded.VolumeUp, if (muted) "Unmute" else "Mute", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Box(Modifier.width(if (compact) 48.dp else 100.dp)) {
                            TrailerTrack(if (muted) 0f else volume, HarborColors.Accent, true, chrome, onActive = { scrubbing = it; wake++ }, onChange = changeVolume)
                        }
                    }
                }
            } else if (failed) {
                // PC's YouTubeEmbed fallback, with an external link for embeds rejected by YouTube.
                AndroidView(factory = { android.webkit.WebView(it).apply {
                    attachFallback(this)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = android.webkit.WebViewClient()
                    loadDataWithBaseURL("https://www.youtube-nocookie.com", """
                        <html><meta name="viewport" content="width=device-width, initial-scale=1"><body style="margin:0;background:black">
                        <iframe style="position:absolute;inset:0;width:100%;height:100%;border:0" src="https://www.youtube-nocookie.com/embed/${ids.first()}?autoplay=1&modestbranding=1&rel=0&iv_load_policy=3&playsinline=1" allow="autoplay;encrypted-media;picture-in-picture;fullscreen" allowfullscreen></iframe></body></html>
                    """.trimIndent(), "text/html", "UTF-8", null)
                } }, onRelease = { attachFallback(null); it.stopLoading(); it.destroy() }, modifier = Modifier.fillMaxSize())
                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=${ids.first()}"))) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.9f))) {
                    Text("Watch on YouTube", color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            } else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 28.dp)) {
                val loader = rememberInfiniteTransition(label = "trailer loader")
                val pulse by loader.animateFloat(0.42f, 1f, infiniteRepeatable(tween(1200), RepeatMode.Reverse), label = "trailer pulse")
                if (logo != null) AsyncImage(logo, title, modifier = Modifier.graphicsLayer { alpha = pulse }.widthIn(max = cardWidth * 0.6f).heightIn(max = if (compact) 48.dp else 128.dp))
                else NameText(title, modifier = Modifier.graphicsLayer { alpha = pulse }, fontFamily = HarborFonts.display(HarborDisplay.fontPair), color = Color.White, fontSize = if (compact) 24.sp else 56.sp, maxLines = 2)
                Text("LOADING TRAILER", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, letterSpacing = 3.52.sp)
            }
        }
        if (!pip) {
            if (cast != null && !failed) TrailerIconButton("Play on a TV", onClick = { castOpen = true }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 82.dp, top = 40.dp).size(44.dp)
                .clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.9f))) {
                Icon(if (castSession != null) Icons.Rounded.CastConnected else Icons.Rounded.Cast, "Play on a TV", tint = if (castSession != null) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(20.dp))
            }
            TrailerIconButton("Close ? Esc", onClick = dismiss, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 28.dp, top = 40.dp).size(44.dp).graphicsLayer { alpha = closeOpacity; scaleX = closeScale; scaleY = closeScale }.clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.9f))) {
                Icon(Icons.Rounded.Close, "Close trailer", tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
            }
            Text("TAP OUTSIDE TO CLOSE", color = HarborColors.Ink.copy(alpha = 0.45f), fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.98.sp,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp).graphicsLayer { alpha = hintOpacity })
            if (castOpen) {
                Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { castOpen = false })
                Column(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(start = 18.dp, end = 28.dp, top = 94.dp, bottom = 18.dp).widthIn(max = 360.dp).clip(RoundedCornerShape(14.dp))
                    .background(HarborColors.Elevated).border(1.dp, HarborColors.Tint.copy(alpha = 0.078f), RoundedCornerShape(14.dp)).clickable(remember { MutableInteractionSource() }, null) {}) {
                    CastPanel { castOpen = false }
                }
            }
        }
    }
}


/** PC tooltip.tsx uses a 420ms hover delay; touch keeps the native button's accessible label. */
@Composable
private fun TrailerIconButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(hovered, enabled) {
        visible = false
        if (hovered && enabled) { delay(420); visible = true }
    }
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { (-42).dp.roundToPx() }
    Box(modifier.hoverable(interactions, enabled)) {
        IconButton(onClick = { visible = false; onClick() }, enabled = enabled, modifier = Modifier.fillMaxSize(), content = content)
        if (visible) androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, offset), properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
            Text(label, color = HarborColors.Ink, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Canvas.copy(alpha = 0.95f)).padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

/** Mirrors trailer-controls.tsx: white seek track, accent volume, drag preview and 150ms expansion. */
@Composable
private fun TrailerTrack(value: Float, color: Color, volume: Boolean, enabled: Boolean, onActive: (Boolean) -> Unit, onChange: (Float) -> Unit, previewLabel: ((Float) -> String)? = null) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var active by remember { mutableStateOf(false) }
    var preview by remember { mutableFloatStateOf(value) }
    val change by rememberUpdatedState(onChange)
    val activity by rememberUpdatedState(onActive)
    val trackHeight by animateFloatAsState(if (volume) { if (active || hovered) 6f else 4f } else { if (active || hovered) 14f else 9f }, tween(150), label = "trailer track")
    Box {
        if ((active || hovered) && previewLabel != null) Text(previewLabel(preview), color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = (-32).dp).background(Color.Black.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 6.dp))
        Canvas(Modifier.fillMaxWidth().hoverable(interactions).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
            if (enabled) setProgress { change(it.coerceIn(0f, 1f)); true }
        }.height(if (volume) 44.dp else 36.dp).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (!active && event.type == PointerEventType.Move) {
                        event.changes.firstOrNull()?.let { preview = (it.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) }
                    }
                }
            }
        }.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                active = true; activity(true)
                fun seek(x: Float) { preview = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f); change(preview) }
                down.consume(); seek(down.position.x)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        seek(pointer.position.x); pointer.consume()
                        if (!pointer.pressed) break
                    }
                } finally { active = false; activity(false) }
            }
        }) {
            val ratio = (if (active) preview else value).coerceIn(0f, 1f)
            val h = trackHeight.dp.toPx()
            drawRect(Color.White.copy(alpha = if (volume) 0.35f else 0.25f), Offset(0f, (size.height - h) / 2), Size(size.width, h))
            drawRect(color, Offset(0f, (size.height - h) / 2), Size(size.width * ratio, h))
            if (volume || active || hovered) drawCircle(Color.White, (if (volume) 7.dp else 12.dp).toPx(), Offset(size.width * ratio, size.height / 2))
        }
    }
}

private fun trailerTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
