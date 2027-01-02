package app.harbor.android.ui

import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import app.harbor.android.HarborApp
import app.harbor.android.data.Meta
import app.harbor.android.data.Trailers
import kotlinx.coroutines.delay

/**
 * The trailer of a banner held upright, whose picture is a tall poster: across the top at [ratio], fading
 * into the page where the words stand. The poster goes while it plays.
 */
@Composable
internal fun BoxScope.UprightHeroTrailer(meta: Meta, enabled: Boolean, ratio: Float, startDelayMs: Long = 2_500, youtubeId: String? = null, loop: Boolean = true, onPlaying: (Boolean) -> Unit = {}) {
    if (!enabled) return
    var shown by remember(meta.id) { mutableStateOf(false) }
    val cover by animateFloatAsState(if (shown) 1f else 0f, tween(900), label = "poster")
    Box(Modifier.matchParentSize().graphicsLayer { alpha = cover }.background(HarborColors.Canvas))
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().aspectRatio(ratio)) {
        HeroTrailer(meta, true, startDelayMs, youtubeId = youtubeId, alternatives = true, loop = loop, muteAt = Alignment.CenterEnd, onShown = { shown = it }, onPlaying = onPlaying)
        Box(Modifier.matchParentSize().graphicsLayer { alpha = cover }.background(UprightFade))
    }
}

private val UprightFade get() = androidx.compose.ui.graphics.Brush.verticalGradient(0.6f to Color.Transparent, 0.97f to HarborColors.Canvas)

/**
 * Harbor's hero trailer (components/cinema-hero.tsx, views/detail): after a moment on the
 * backdrop, the title's trailer fades in over it, muted unless "Start trailers with audio"
 * is on, cropped to fill. A speaker button toggles sound. Nothing shows if YouTube won't say.
 */
@Composable
fun BoxScope.HeroTrailer(meta: Meta, enabled: Boolean, startDelayMs: Long = 2_500, showMute: Boolean = true, youtubeId: String? = null, others: List<String> = emptyList(), ownLayer: Boolean = false, sound: Boolean = HarborDisplay.settings.trailerAudio, loop: Boolean = true, underStatusBar: Boolean = false, crop: Boolean = true, onError: (String) -> Unit = {}, onPlayer: (Player?) -> Unit = {}, onEnded: () -> Unit = {}, muteAt: Alignment = Alignment.TopEnd, /** The title's other trailers when [youtubeId] won't play: some are blocked in some countries. */ alternatives: Boolean = false, onShown: (Boolean) -> Unit = {}, onPlaying: (Boolean) -> Unit = {}) {
    // Only while this page is in front: a trailer lookup that finished after the film's player opened
    // built a second player (and hardware decoder) behind the film, which a TV box can't spare.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val phase by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    if (!enabled || !phase.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
    val context = LocalContext.current
    val repository = (context.applicationContext as HarborApp).repository
    val tmdbKey by repository.tmdbKey.collectAsState()
    var url by remember(meta.id, youtubeId) { mutableStateOf<app.harbor.android.data.TrailerStream?>(null) }
    var attempt by remember(meta.id, youtubeId) { mutableStateOf(0) }
    var resolvedId by remember(meta.id, youtubeId) { mutableStateOf<String?>(null) }
    var playing by remember(meta.id, youtubeId) { mutableStateOf(false) }
    var muted by remember(meta.id) { mutableStateOf(!sound) }
    LaunchedEffect(meta.id, tmdbKey, youtubeId, attempt, HarborDisplay.settings.trailerQuality) {
        delay(if (attempt == 0) startDelayMs else 500)
        onPlaying(true) // Hold the hero while the trailer loads.
        val named = listOfNotNull(youtubeId) + others
        val candidates = (if (youtubeId != null && (!alternatives || attempt == 0)) named
            else named + Trailers.candidates(meta, tmdbKey, repository.metaAddons()).map { it.youtubeId }).distinct()
        val yt = candidates.getOrNull(attempt.coerceAtMost(candidates.lastIndex.coerceAtLeast(0))) ?: run { onPlaying(false); onError("No trailer is available."); return@LaunchedEffect }
        val height = Trailers.height(HarborDisplay.settings.trailerQuality)
        resolvedId = yt
        url = Trailers.playable(yt, height)
        if (url == null) {
            onPlaying(false)
            if (attempt < 2) { Trailers.invalidate(yt, height); attempt++ }
            else onError("Couldn't start this trailer. Try another trailer.")
        }
    }
    val source = url ?: return
    val player = remember(source) {
        ExoPlayer.Builder(context).setLoadControl(Trailers.loadControl()).build().apply {
            val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent(app.harbor.android.data.Net.USER_AGENT)
            val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(app.harbor.android.data.YoutubeChunkedDataSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context, http)))
            fun media(uri: String, mime: String?) = factory.createMediaSource(MediaItem.Builder().setUri(uri).apply { if (mime != null) setMimeType(mime) }.build())
            val video = media(source.video, source.videoMime)
            setMediaSource(source.audio?.let { androidx.media3.exoplayer.source.MergingMediaSource(video, media(it, source.audioMime)) } ?: video)
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            volume = if (muted) 0f else 1f
            playWhenReady = true
            prepare()
        }
    }
    var videoSize by remember(source) { mutableStateOf(VideoSize.UNKNOWN) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                playing = false; onPlaying(false)
                if (attempt < 2) {
                    resolvedId?.let { Trailers.invalidate(it, Trailers.height(HarborDisplay.settings.trailerQuality)) }
                    url = null; attempt++
                } else { url = null; onError("Couldn't play this trailer. Try another trailer.") }
            }
            override fun onRenderedFirstFrame() { playing = true; onPlaying(true) }
            // Once through, the backdrop comes back and the hero can move on.
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { playing = false; onPlaying(false); onEnded() } }
            override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
        }
        player.addListener(listener)
        // Leaving the app or opening the film's player (this activity pauses first) stops the trailer
        // there and then, which frees its hardware decoder before the film asks for one. TV boxes have
        // one or two: a trailer still holding one as a 4K film starts could take the whole TV down.
        val lifecycle = lifecycleOwner.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> { player.stop(); playing = false; onPlaying(false) }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (player.playbackState == Player.STATE_IDLE) player.prepare()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onPlayer(player)
        onDispose { onPlayer(null); lifecycle.removeObserver(observer); player.removeListener(listener); player.release(); onPlaying(false); onShown(false) }
    }
    LaunchedEffect(playing) { onShown(playing) }
    LaunchedEffect(muted) {
        // Without sound the audio isn't downloaded or decoded either.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, muted).build()
        player.volume = if (muted) 0f else 1f
    }
    if (ownLayer) {
        // Full screen on a TV: the video on a layer of its own, which the TV's video chip draws without the interface's help.
        val ratio = if (videoSize.width > 0 && videoSize.height > 0) videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height else 16f / 9f
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { android.view.SurfaceView(it).also(player::setVideoSurfaceView) },
                // Clipped: Android 9's SurfaceView clears all it may draw on, which took the black beside the picture too.
                modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = maxWidth / maxHeight > ratio).clipToBounds(),
            )
        }
        return
    }
    val alpha by animateFloatAsState(if (playing) 1f else 0f, tween(900), label = "trailer")
    // Read during composition so the video-size callback schedules a new transform.
    val transformSize = videoSize
    // Cropped to fill, as the backdrop under it: scale the texture past the box on one side.
    AndroidView(
        factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
        update = { view -> view.post {
            val w = view.width.toFloat().takeIf { it > 0 } ?: return@post
            val h = view.height.toFloat().takeIf { it > 0 } ?: return@post
            if (transformSize.width > 0 && transformSize.height > 0) {
                val videoRatio = transformSize.width.toFloat() * transformSize.pixelWidthHeightRatio / transformSize.height
                val boxRatio = w / h
                val matrix = android.graphics.Matrix()
                // A little extra: trailers often carry black bars inside the picture.
                val zoom = 1.18f
                if (!crop) {
                    if (videoRatio > boxRatio) matrix.setScale(1f, boxRatio / videoRatio, w / 2, h / 2)
                    else matrix.setScale(videoRatio / boxRatio, 1f, w / 2, h / 2)
                } else if (videoRatio > boxRatio) matrix.setScale(videoRatio / boxRatio * zoom, zoom, w / 2, h / 2)
                else matrix.setScale(zoom, boxRatio / videoRatio * zoom, w / 2, h / 2)
                view.setTransform(matrix)
            }
        } },
        // Clipped: the picture is larger than its box, and showed over the page below it. It ends just
        // inside the shade, whose own last row is half a pixel.
        modifier = Modifier.matchParentSize().padding(bottom = 1.dp).clipToBounds().alpha(alpha),
    )
    if (showMute && playing) {
        Box(
            Modifier.align(muteAt).then(if (underStatusBar) Modifier.statusBarsPadding() else Modifier).padding(14.dp).size(38.dp).clip(CircleShape).background(Color(0x66000000)).clickable { muted = !muted },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, if (muted) "Sound on" else "Sound off", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

