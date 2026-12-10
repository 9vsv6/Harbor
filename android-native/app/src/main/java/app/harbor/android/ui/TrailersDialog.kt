package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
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
            if (videos.isEmpty()) android.widget.Toast.makeText(context, I18n.tr("No trailer found for this title."), android.widget.Toast.LENGTH_SHORT).show()
            onClose()
        }
    }
    if (!tv) return
    if (tv) { TvTrailer(meta, videos.firstOrNull()?.youtubeId, loading, onClose); return }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        app.harbor.android.ui.FillDialogWindow()
        Column(Modifier.fillMaxWidth(0.92f).widthIn(max = 850.dp).fillMaxHeight(0.92f).background(HarborColors.Canvas).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Trailers · ${meta.name}", color = HarborColors.Ink, modifier = Modifier.weight(1f))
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
 * Big Picture's trailer (views/big-picture/bp-trailer.tsx): the video full screen on black. OK plays
 * or pauses, left and right skip 10 seconds, Back closes, and it closes itself at the end.
 */
@Composable
private fun TvTrailer(meta: Meta, youtubeId: String?, loading: Boolean, onClose: () -> Unit) {
    var player by remember { mutableStateOf<androidx.media3.common.Player?>(null) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember(youtubeId) { mutableStateOf(false) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        app.harbor.android.ui.FillDialogWindow()
        Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black).focusRequester(focus).focusable()
                .onKeyEvent { e ->
                    if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                    val p = player ?: return@onKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.MediaPlayPause, androidx.compose.ui.input.key.Key.Spacebar -> { p.playWhenReady = !p.playWhenReady; true }
                        androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.MediaRewind -> { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); true }
                        androidx.compose.ui.input.key.Key.DirectionRight, androidx.compose.ui.input.key.Key.MediaFastForward -> { p.seekTo(p.currentPosition + 10_000); true }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (youtubeId != null && !failed) {
                HeroTrailer(meta, true, startDelayMs = 0, showMute = false, youtubeId = youtubeId, loop = false, crop = false,
                    onError = { failed = true }, onPlaying = { playing = it }, onPlayer = { player = it }, onEnded = onClose)
            }
            if (!playing) Text(
                if (failed || (!loading && youtubeId == null)) I18n.tr("No trailer available for {name}").replace("{name}", meta.name) else I18n.tr("Loading trailer..."),
                color = HarborColors.InkSubtle, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
