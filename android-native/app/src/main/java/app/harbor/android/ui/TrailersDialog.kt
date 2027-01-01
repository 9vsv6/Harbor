package app.harbor.android.ui

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.I18n

@Composable
fun TrailersDialog(repository: Repository, meta: Meta, season: Int?, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tv = app.harbor.android.perf.Perf.isTv
    // PC's trailer-overlay.tsx: manual playback has its own controls, separate from hero autoplay.
    fun play(video: TrailerVideo, candidates: List<TrailerVideo>) {
        if (!tv) TrailerActivity.open(context, (listOf(video.youtubeId) + candidates.map { it.youtubeId }).distinct(), meta.name, meta.logo)
    }
    var videos by remember { mutableStateOf<List<TrailerVideo>>(emptyList()) }
    var selected by remember { mutableStateOf<TrailerVideo?>(null) }
    var filter by remember { mutableStateOf("All") }
    var selectedSeason by remember(meta.id) { mutableStateOf(season) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var playAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(meta.id, selectedSeason, refresh) {
        loading = true
        videos = runCatching { Trailers.candidates(meta, repository.tmdbKey.value, repository.metaAddons(), selectedSeason) }.getOrDefault(emptyList())
        selected = videos.firstOrNull(); filter = "All"; playbackError = null; failed = videos.isEmpty(); loading = false
        videos.firstOrNull()?.let { play(it, videos) }
        // Phones and tablets, as PC's "Watch trailer": the trailer window is all that opens, and closing it
        // returns to the title. The list below stays for TV, and for saying when no trailer was found.
        if (!tv) {
            if (videos.isEmpty()) app.harbor.android.i18n.I18n.toast(context, I18n.tr("No trailer found for this title."), android.widget.Toast.LENGTH_SHORT).show()
            onClose()
        }
    }
    if (!tv) return
    if (tv) { TvTrailer(meta, videos.map { it.youtubeId }, loading, onClose); return }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        app.harbor.android.ui.FillDialogWindow()
        Column(Modifier.fillMaxWidth(0.92f).widthIn(max = 850.dp).fillMaxHeight(0.92f).then(if (app.harbor.android.ui.theme.HarborGlass.on) Modifier.glassWindow(androidx.compose.foundation.shape.RoundedCornerShape(20.dp), HarborColors.Canvas) else Modifier.background(HarborColors.Canvas)).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                NameText(app.harbor.android.i18n.I18n.tr("Trailers") + " · ${meta.name}", color = HarborColors.Ink, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Close") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = selectedSeason == null, onClick = { selectedSeason = null }, label = { Text("Title trailers") }) }
                items(meta.videos.orEmpty().mapNotNull { it.season }.distinct().filter { it > 0 }.sorted()) { value ->
                    FilterChip(selected = selectedSeason == value, enabled = repository.tmdbKey.value != null,
                        onClick = { selectedSeason = value }, label = { Text("Season $value") })
                }
            }
            if (loading) CircularProgressIndicator()
            if (tv) selected?.let { video -> androidx.compose.runtime.key(video.youtubeId, playAttempt) {
                Box(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.36f).coerceIn(100f, 260f).dp)
                    .clipToBounds().background(androidx.compose.ui.graphics.Color.Black)) {
                    HeroTrailer(meta, true, startDelayMs = 0, youtubeId = video.youtubeId, loop = false, crop = false, onError = { playbackError = it })
                }
            } }
            playbackError?.let {
                Text(it, color = HarborColors.InkMuted)
                TextButton(onClick = { playbackError = null; playAttempt++ }) { Text("Try again") }
            }
            if (failed) {
                Text("No playable trailers found. Try again or check your connection.", color = HarborColors.InkMuted)
                TextButton(onClick = { refresh++ }) { Text("Retry") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All") + videos.map { it.type }.distinct()) { type -> FilterChip(selected = filter == type, onClick = { filter = type }, label = { Text(type) }) }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(videos.filter { filter == "All" || it.type == filter }, key = { it.youtubeId }) { video ->
                    TextButton(onClick = { selected = video; playbackError = null; playAttempt++; play(video, videos) }, modifier = Modifier.fillMaxWidth()) {
                        Text(listOfNotNull(video.season?.let { "Season $it" }, video.type, video.title).joinToString(" · "))
                    }
                }
            }
        }
    }
}

/**
 * Big Picture's trailer (views/big-picture/bp-trailer.tsx): the video full screen on black, with the
 * video's own controls as on PC. OK plays or pauses, left and right skip 10 seconds, Back closes,
 * and it closes itself at the end. The controls show on any key and fade after a few seconds of play.
 */
@Composable
private fun TvTrailer(meta: Meta, ids: List<String>, loading: Boolean, onClose: () -> Unit) {
    val youtubeId = ids.firstOrNull()
    var player by remember { mutableStateOf<androidx.media3.common.Player?>(null) }
    // Paused or playing, from the player (the trailer view's own flag means "frames are showing").
    var playing by remember { mutableStateOf(true) }
    var started by remember(youtubeId) { mutableStateOf(false) }
    var failed by remember(youtubeId) { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var keyAt by remember { mutableLongStateOf(0L) }
    var uiShown by remember { mutableStateOf(true) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    fun poke() { keyAt = android.os.SystemClock.elapsedRealtime(); uiShown = true }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        app.harbor.android.ui.FillDialogWindow()
        Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).focusRequester(focus).focusable()
                .onKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                    val k = e.key
                    if (k == androidx.compose.ui.input.key.Key.Back || k == androidx.compose.ui.input.key.Key.Escape) { onClose(); return@onKeyEvent true }
                    poke()
                    val p = player ?: return@onKeyEvent true
                    when (k) {
                        androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter,
                        androidx.compose.ui.input.key.Key.MediaPlayPause, androidx.compose.ui.input.key.Key.Spacebar -> p.playWhenReady = !p.playWhenReady
                        androidx.compose.ui.input.key.Key.MediaPlay -> p.playWhenReady = true
                        androidx.compose.ui.input.key.Key.MediaPause -> p.playWhenReady = false
                        androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.MediaRewind -> p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0))
                        androidx.compose.ui.input.key.Key.DirectionRight, androidx.compose.ui.input.key.Key.MediaFastForward ->
                            p.seekTo((p.currentPosition + 10_000).let { if (p.duration > 0) it.coerceAtMost(p.duration - 500) else it })
                        else -> Unit
                    }
                    position = p.currentPosition
                    playing = p.playWhenReady
                    true
                },
            contentAlignment = Alignment.Center,
        ) {
            if (youtubeId != null && !failed) {
                HeroTrailer(meta, true, startDelayMs = 0, showMute = false, youtubeId = youtubeId, others = ids.drop(1).take(2), ownLayer = true, sound = true, loop = false, crop = false,
                    onError = { failed = true }, onPlaying = { if (it) started = true }, onPlayer = { player = it }, onEnded = onClose)
            }
            if (!started) Text(
                if (failed || (!loading && youtubeId == null)) I18n.tr("No trailer available for {name}").replace("{name}", meta.name) else I18n.tr("Loading trailer..."),
                color = HarborColors.InkSubtle, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
            // The controls: always up while paused, faded while it plays and nothing is pressed.
            androidx.compose.animation.AnimatedVisibility(started && (uiShown || !playing), Modifier.align(Alignment.BottomCenter),
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                TvTrailerControls(meta.name, playing, position, duration)
            }
        }
        LaunchedEffect(Unit) {
            // The dialog's window takes a moment to attach; until the box has focus no key reaches it.
            repeat(20) { if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
        }
    }
    LaunchedEffect(player) {
        while (true) {
            player?.let { p -> if (uiShown) { position = p.currentPosition; duration = p.duration.coerceAtLeast(0L) }; playing = p.playWhenReady }
            kotlinx.coroutines.delay(500)
        }
    }
    LaunchedEffect(keyAt, playing) {
        if (playing) { kotlinx.coroutines.delay(3_500); uiShown = false }
    }
}

@Composable
private fun TvTrailerControls(title: String, playing: Boolean, position: Long, duration: Long) {
    fun clock(ms: Long): String { val t = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(t / 60, t % 60) }
    Column(
        Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color(0xD9000000))))
            .padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = androidx.compose.ui.graphics.Color.White, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(if (playing) androidx.compose.material.icons.Icons.Rounded.Pause else androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                if (playing) "Pause" else "Play", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(30.dp))
            Text(clock(position), color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp)
            val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            Box(Modifier.weight(1f).height(5.dp).background(androidx.compose.ui.graphics.Color(0x40FFFFFF), androidx.compose.foundation.shape.RoundedCornerShape(50))) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(HarborColors.Accent, androidx.compose.foundation.shape.RoundedCornerShape(50)))
            }
            Text(clock(duration), color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp)
        }
        Text(I18n.tr("OK play or pause  ·  ◀ ▶ 10 seconds  ·  Back close"), color = HarborColors.InkMuted, fontSize = 13.sp)
    }
}
