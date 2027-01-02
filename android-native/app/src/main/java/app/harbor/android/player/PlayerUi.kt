package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.glass
import androidx.compose.ui.text.drawText
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Video
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.solid

interface PlayerActions {
    fun back()
    fun togglePlay()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    /** Kept for this title. */
    fun setSpeed(speed: Float)
    /** To the slow speed, and from it back to the one before; not kept for the title. */
    fun toggleSlowSpeed() {}
    /** This title follows the default speed again. */
    fun forgetSpeed() {}
    /** Videos without a speed of their own start at this one from now on. */
    fun makeDefaultSpeed(speed: Float) {}
    fun setFit(fit: Fit)
    fun selectAudio(key: String)
    fun cycleAudio()
    /** External audio import/sync, removal, and save-to-Downloads actions (mpv only). */
    fun externalAudio(action: ExternalAudioAction) {}
    fun stepSubtitleSize(direction: Int)
    fun selectSubtitle(choice: SubChoice)
    fun setSubDelay(delayMs: Long)
    /**
     * Big Picture's Find more: subtitles for a title you type (this one by default), from every
     * subtitle addon and Harbor's own sources. `onResults` runs as each group arrives, with how many
     * are still searching.
     */
    fun findSubtitles(query: String, season: Int?, episode: Int?, onResults: (List<app.harbor.android.data.Subtitle>, Int) -> Unit)
    /** Live sync: Harbor's panel of every subtitle line; align the one you hear to now. */
    fun startLiveSync()
    fun startAutoSync()
    fun applyAutoSync()
    fun undoAutoSync()
    fun dismissAutoSync()
    fun cancelAutoSync()
    fun liveSyncAlign(line: SubtitleFile.Cue)
    fun liveSyncReset()
    fun liveSyncPlayFrom(line: SubtitleFile.Cue)
    /** Done keeps the new timing; closing without keeping puts the old one back. */
    fun closeLiveSync(keep: Boolean)
    fun setSubTimeScale(scale: Double)
    /** Positive plays the sound later than the picture. */
    fun setAudioDelay(delayMs: Long)
    /** mpv only: null turns Anime4K off. */
    fun setAnime4K(mode: String?, hq: Boolean)
    /** Forgets the lighter Anime4K level this device settled on, to try your pick again. */
    fun retryAnime4KLevel() {}
    fun setSmartPictureAuto(auto: Boolean) {}
    fun toggleStats() {}
    fun castTogglePlay()
    fun castSeekBy(deltaMs: Long)
    fun stopCasting()
    fun updatePrefs(change: (PlayerPrefs) -> PlayerPrefs)
    /** "Turn on" of the content-ratings question: from now on, this title included. */
    fun turnOnAdvisory()
    fun updateSettings(change: (app.harbor.android.data.AppSettings) -> app.harbor.android.data.AppSettings)
    fun skipSegment()
    fun playQueued(item: app.harbor.android.data.PlayQueue.Item)
    fun playNext()
    fun playEpisode(video: Video)
    fun playRelatedEpisode(meta: app.harbor.android.data.Meta, video: Video)
    fun downloadEpisode(video: Video)
    fun loadSources()
    fun playSource(source: RankedStream)
    fun enterPip()
    /** Minutes until pause; 0 pauses at the end of this episode; null turns it off. */
    fun setSleep(minutes: Int?)
    fun keepWatching()
    fun startOver()
    /** Adds `delta` (-1..1) to the screen brightness and returns the new level. */
    fun changeBrightness(delta: Float): Float
    fun changeVolume(delta: Float): Float
    fun retry()
    /** Harbor's ad report: the ranges you marked, sent for review; `onDone` says whether it went. */
    fun reportAd(ranges: List<Pair<Long, Long>>, onDone: (Boolean) -> Unit)
    /** "More like this": play a recommendation, or open its page. Both leave the player. */
    fun endScreenPlay(meta: app.harbor.android.data.Meta)
    fun endScreenInfo(meta: app.harbor.android.data.Meta)
    /** "Keep watching": the card steps aside and the film fills the screen again. */
    fun dismissEndScreen()
    /** Scales the video into the end screen's corner (left and bottom in px); 1 puts it back. */
    fun shrinkVideo(left: Float, bottom: Float, scale: Float)
    fun toggleMute()
    fun setVolumeLevel(level: Float)

    // ---- The tools of Harbor's Android release (PlayerTools.kt) ----

    fun playPrevious() {}
    fun takeScreenshot() {}
    /** Starts a GIF, or stops and saves the one being recorded. */
    fun toggleGif() {}
    fun discardGif() {}
    /** Saves the last [seconds] of what played as a video. */
    fun saveClip(seconds: Int) {}
    /** Opens the playing source again, where it is. */
    fun reloadSource() {}
    /** The volume now, and the loudest it goes: 1 is the phone's full volume, more is the player's own boost. */
    fun playerVolume(): Float = 1f
    fun maxVolume(): Float = 1f
    fun setPlayerVolume(level: Float) {}
    fun setPicture(brightness: Int, contrast: Int, saturation: Int, gamma: Int) {}
    /** What can be done with the playing stream itself. */
    fun streamActions(): List<StreamAction> = emptyList()
    fun useStream(action: StreamAction) {}
    /** The link of a listed source, or its magnet. */
    fun copySource(stream: app.harbor.android.data.Stream) {}
    /** Looks for this video's sources again. */
    fun refreshSources() {}
    /** A subtitle file from this device, added to the list and shown. */
    fun loadSubtitleFile() {}
    /** Saves what's playing for offline. */
    fun downloadPlaying() {}
    /** mpv: one of the video's own subtitles under the first; null takes it away. */
    fun setSecondSubtitle(key: String?) {}
}

private val Scrim = Color(0xB3000000)

/** How far subtitles move up, as a fraction of the height, while the controls show. */
const val CONTROLS_LIFT = 0.16f
private val PanelColor get() = PlayerMenuColors.back(HarborColors.SurfaceSolid.copy(alpha = 0.949f))

@Composable
fun PlayerUi(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean = false) {
    // Controls fade out after a few seconds of playback without touches. The timer lives in its own
    // small scope: every key press restarts it, and it mustn't redraw the whole player each time.
    val touchedAt = remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    ControlsAutoHide(state, touchedAt)
    LaunchedEffect(state.hint) {
        val hint = state.hint
        if (hint != null) {
            // A sentence needs longer to read than "+10s".
            delay(if (hint.length > 90) 8_000 else if (hint.length > 28) 3_500 else 900)
            state.hint = null
        }
    }
    if (state.inPip) {
        SubtitleLayer(state, prefs)
        return
    }
    state.castingTo?.let { device ->
        CastingScreen(device, state, actions)
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(state.locked) {
                detectTapGestures(
                    onTap = {
                        touchedAt.longValue = System.currentTimeMillis()
                        if (state.panel != null) state.panel = null
                        else state.controlsVisible = !state.controlsVisible
                    },
                    onDoubleTap = { offset ->
                        if (state.locked) return@detectTapGestures
                        val third = size.width / 3f
                        when {
                            offset.x < third -> {
                                actions.seekBy(-(state.settings.seekBackSec * 1_000).toLong())
                                state.hint = "-${app.harbor.android.data.PlaybackSteps.label(state.settings.seekBackSec)}s"
                            }
                            offset.x > third * 2 -> {
                                actions.seekBy((state.settings.seekForwardSec * 1_000).toLong())
                                state.hint = "+${app.harbor.android.data.PlaybackSteps.label(state.settings.seekForwardSec)}s"
                            }
                            else -> actions.togglePlay()
                        }
                    },
                )
            }
            .pointerInput(state.locked) {
                if (state.locked) return@pointerInput
                // Pinch out to fill the screen (no black bars), pinch in to see the whole picture.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var start = 0f
                    do {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val distance = (pressed[0].position - pressed[1].position).getDistance()
                            if (start == 0f) start = distance
                            else if (start > 0f) {
                                val ratio = distance / start
                                if (ratio > 1.2f && state.fit != Fit.Fill) { actions.setFit(Fit.Fill); start = -1f }
                                else if (ratio < 0.83f && state.fit != Fit.Fit) { actions.setFit(Fit.Fit); start = -1f }
                            }
                            // Two fingers aren't a seek, volume or brightness drag.
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(state.locked) {
                if (state.locked) return@pointerInput
                // Harbor's phone gestures: left edge brightness, right edge volume. Seeking is only on the
                // seek bar: a sideways swipe over the picture does nothing, so a stray swipe can't jump.
                var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
                var left = false
                // A swipe cut off (the gesture restarting) mustn't leave the seek bar showing its target.
                try { detectDragGestures(
                    onDragStart = { start ->
                        axis = 0
                        left = start.x < size.width / 2f
                    },
                    onDragEnd = {
                        if (axis == 1) { state.gestureSeekMs = null; state.scrubbing = false }
                        axis = 0
                    },
                    onDragCancel = { if (axis == 1) { state.gestureSeekMs = null; state.scrubbing = false }; axis = 0 },
                ) { change, drag ->
                    // Not while a source connects (or has failed): only once it plays, as the controls do.
                    if (!state.hasPlayed || state.error != null) return@detectDragGestures
                    change.consume()
                    if (axis == 0) axis = if (abs(drag.x) > abs(drag.y)) 1 else 2
                    if (axis == 1) {
                        // Sideways: no seek (see above).
                    } else {
                        val delta = -drag.y / size.height
                        if (left) {
                            val level = actions.changeBrightness(delta)
                            if (state.settings.volumePopup) {
                                state.hint = "Brightness ${(level * 100).toInt()}%"
                                state.hintIcon = 1
                            }
                        } else {
                            val level = actions.changeVolume(delta)
                            if (state.settings.volumePopup) {
                                state.hint = "Volume ${(level * 100).toInt()}%"
                                state.hintIcon = 2
                            }
                        }
                    }
                } } finally {
                    if (state.gestureSeekMs != null) { state.gestureSeekMs = null; state.scrubbing = false }
                }
            },
    ) {
        SubtitleLayer(state, prefs)

        // While a source connects, PC's Connecting screen (TVs have their own). It goes as soon as
        // the first frame plays.
        val connecting = !state.tv && !state.hasPlayed && state.error == null
        // Nothing of the player shows over a Connecting screen (PC's auto-play-transition), on TV or not.
        val covered = connecting || state.tvCovered
        if (!connecting && state.buffering && !state.ended && state.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = Color.White, strokeWidth = 3.dp)
        }
        if (covered) Unit else if (state.locked) {
            AnimatedVisibility(state.controlsVisible, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    RoundIcon(
                        Icons.Rounded.Lock,
                        "Unlock",
                        Modifier.align(Alignment.CenterStart).padding(start = 28.dp),
                    ) { state.locked = false }
                }
            }
        } else {
            // Gone while you style the subtitles: they sit under the controls, dimmed, where the change can't be seen.
            AnimatedVisibility(state.controlsVisible && (state.subtitlesLift || state.panel != Panel.SubStyle) && state.endScreen == null && !state.stillWatching && !state.tvCovered && !(state.tv && (state.panel == Panel.Subtitles || state.panel == Panel.Audio || state.panel == Panel.Picture || state.panel == Panel.Sources || state.liveSync != null)),
                // A fade draws the whole screen twice over the video, more than a weak TV can do in a frame.
                enter = if (state.tv && !app.harbor.android.perf.Perf.motion) androidx.compose.animation.EnterTransition.None else fadeIn(),
                exit = if (state.tv && !app.harbor.android.perf.Perf.motion) androidx.compose.animation.ExitTransition.None else fadeOut()) {
                // Left to right in every language: a timeline and its buttons don't mirror.
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    if (state.tv) TvPlayerControls(state, actions) { touchedAt.longValue = System.currentTimeMillis() }
                    else HarborControls(state, prefs, actions, canCast) { touchedAt.longValue = System.currentTimeMillis() }
                }
            }
        }
        // PC's src/components/player/p2p-status-chip.tsx (phones/tablets only), but gone with the controls: nothing stays over the film.
        AnimatedVisibility(
            !state.tv && !covered && !state.locked && state.controlsVisible && state.settings.playerP2pChip && state.p2pStats != null,
            // Under the title in every language: like the controls, it does not mirror (in Arabic it covered Watch together).
            Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.displayCutout)
                .absolutePadding(left = 20.dp, top = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 540) 136.dp else 84.dp), enter = fadeIn(), exit = fadeOut(),
        ) { state.p2pStats?.let { P2pChip(it) } }
        // It fades from the picture, with the controls already under it, instead of vanishing in one frame.
        AnimatedVisibility(connecting, enter = androidx.compose.animation.EnterTransition.None, exit = fadeOut(androidx.compose.animation.core.tween(300))) {
            val episode = remember(state.meta, state.videoId) { state.meta?.videos?.firstOrNull { it.id == state.videoId } }
            val p2pDetail = state.p2pStats?.let { s ->
                val peers = s.activePeers
                val pct = s.progressPercent
                when {
                    pct == 100 -> "Ready"
                    peers == 0 && s.downloadSpeed == 0L -> if (s.peerSearchRunning) "Finding peers…" else "Connecting to peers…"
                    else -> buildList {
                        add(if (peers == 1) "1 peer" else "$peers peers")
                        add(app.harbor.android.data.TorrentEngine.formatSpeed(s.downloadSpeed))
                        pct?.let { add("$it%") }
                    }.joinToString(" · ")
                }
            }
            app.harbor.android.ui.HarborConnecting(
                state.meta,
                episode,
                caption = if (state.sourceTry > 1) app.harbor.android.i18n.I18n.tr("Trying source") + " ${state.sourceTry}" else if (state.p2pStats != null) "Buffering torrent" else "Connecting",
                p2pDetail = p2pDetail,
                onCancel = { actions.back() },
                active = connecting,
            )
        }
        // TV: Big Picture's Connecting screen until the video has started; a failure shows there too.
        if (state.tvCovered) TvPlayerConnecting(state, actions)

        if (!covered) Hint(state)
        if (state.tv && !state.tvCovered && state.seekPreview?.available == true) state.seekPreviewMs?.let { ms ->
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val gutter = app.harbor.android.ui.tv.TvInsets.Gutter
                val cardWidth = 240.dp
                val fraction = if (state.durationMs > 0) (ms.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                val x = (gutter + (maxWidth - gutter * 2) * fraction - cardWidth / 2).coerceIn(gutter, (maxWidth - gutter - cardWidth).coerceAtLeast(gutter))
                SeekPreviewCard(
                    state.seekPreview, ms,
                    Modifier.align(Alignment.BottomStart).offset(x = x, y = if (state.controlsVisible) (-200).dp else (-90).dp), cardWidth,
                )
            }
        }
        if (!covered) ContentAdvisoryLayer(state, actions)
        if (!covered && !state.tv) ContentAdvisoryPrompt(state, actions)
        // The TV's controls don't mirror, so nor do these: in Arabic the Skip button covered the title.
        val pillDirection = if (state.tv) androidx.compose.ui.unit.LayoutDirection.Ltr else androidx.compose.ui.platform.LocalLayoutDirection.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides pillDirection) {
            Box(Modifier.fillMaxSize()) {
                if (!state.stillWatching && !covered) BottomPills(state, prefs, actions, Modifier.align(Alignment.BottomEnd))
                if (!covered) ResumePill(state, actions, Modifier.align(Alignment.BottomStart))
            }
        }
        if (!covered) StreamCheckPill(state, Modifier.align(Alignment.TopCenter))

        if (!state.tv) state.error?.let { ErrorCard(it, state, actions, Modifier.align(Alignment.Center)) }

        if (state.queueOpen) {
            val items by app.harbor.android.data.PlayQueue.items.collectAsState()
            val resume by app.harbor.android.data.PlayQueue.resumeId.collectAsState()
            app.harbor.android.ui.QueueDialog(items, resume,
                onClose = { state.queueOpen = false },
                onPlay = { r -> app.harbor.android.data.PlayQueue.startItem(r)?.let(actions::playQueued) },
                onPlayItem = actions::playQueued, onOpen = actions::endScreenInfo)
        }
        if (!state.tv && !covered) PlayerToolOverlays(state, actions)
        HarborPopovers(state, prefs, actions, canCast)
        if (state.tv && state.panel == Panel.Subtitles) TvSubtitlePanel(state, prefs, actions)
        if (state.tv && state.panel == Panel.Audio) TvAudioPanel(state, actions)
        if (state.tv && state.panel == Panel.Picture) TvPicturePanel(state, actions)
        if (state.tv && state.panel == Panel.Processing) app.harbor.android.ui.tv.TvVideoProcessing { state.panel = null }
        if (state.panel == Panel.SubStyle) SubStyleBar(state, prefs, actions)
        SubSyncBar(state, actions)
        if (state.tv) {
            AutoSyncPill(state, actions)
            AutoSyncDialogs(state, actions)
        } else AutoSyncChip(state, actions)
        if (state.tv) TvLiveSync(state, actions) else LiveSyncPanel(state, actions)
        if (state.tv) TvDelayBar(state, actions)

        if (state.stillWatching) StillWatching(state, actions)
        EndScreen(state, actions)
    }
}


@Composable
private fun ControlsAutoHide(state: PlayerState, touchedAt: androidx.compose.runtime.MutableLongState) {
    LaunchedEffect(state.controlsVisible, state.playing, state.panel, touchedAt.longValue, state.keyAt) {
        if (state.controlsVisible && state.playing && state.panel == null) {
            delay(4_000)
            state.controlsVisible = false
        }
    }
}

/** Every subtitle, from the video or an addon, drawn by Harbor in the chosen style. */
@Composable
internal fun SubtitleLayer(state: PlayerState, prefs: PlayerPrefs) {
    val boost = hdrSubtitleBoost(state.hdrVideo && !state.inPip)
    val cues = state.cues
    if (cues.isEmpty()) return
    if (state.inPip) {
        if (!state.settings.subsInPip) return
        // Sized with the little window: at full size they filled it and lines were cut off.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val shrink = (maxHeight / 360.dp).coerceIn(0.2f, 1f)
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density * shrink, density.fontScale),
            ) { SubtitleCues(state, prefs, cues, boost) }
        }
    } else SubtitleCues(state, prefs, cues, boost)
}

@Composable
private fun SubtitleCues(state: PlayerState, prefs: PlayerPrefs, cues: List<UiCue>, boost: Float) {
    val (top, bottom) = cues.partition { it.top }
    if (bottom.isNotEmpty()) {
        // Harbor's nine places; bottom ones lift above the controls while they show.
        val place = state.settings.subPosition
        when {
            place.startsWith("top") -> Box(Modifier.fillMaxSize().padding(top = 32.dp, start = 48.dp, end = 48.dp), contentAlignment = Alignment.TopCenter) {
                CueColumn(bottom, prefs, state.settings, boost)
            }
            place in setOf("left", "center", "right") -> Box(Modifier.fillMaxSize().padding(horizontal = 48.dp), contentAlignment = Alignment.Center) {
                CueColumn(bottom, prefs, state.settings, boost)
            }
            // Slides up just enough to clear the controls (often not at all), instead of jumping a fixed amount.
            else -> BoxWithFraction(prefs.subBottom + androidx.compose.animation.core.animateFloatAsState(if (prefs.liftsSubtitles) state.subLift(prefs.subBottom) else 0f, label = "subLift").value) {
                CueColumn(bottom, prefs, state.settings, boost)
            }
        }
    }
    if (top.isNotEmpty()) {
        Box(Modifier.fillMaxSize().padding(top = 24.dp, start = 48.dp, end = 48.dp), contentAlignment = Alignment.TopCenter) {
            CueColumn(top, prefs, state.settings, boost)
        }
    }
}

@Composable
private fun CueColumn(cues: List<UiCue>, prefs: PlayerPrefs, style: app.harbor.android.data.AppSettings, boost: Float) {
    val align = when (subHorizontal(style)) {
        "left" -> Alignment.Start
        "right" -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        cues.forEach { cue ->
            val image = cue.image
            when {
                image != null -> androidx.compose.foundation.Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = (if (cue.width > 0f) Modifier.fillMaxWidth(cue.width.coerceIn(0.1f, 1f)) else Modifier).hdrBrightened(boost),
                )
                cue.text != null -> SubtitleText(cue.text, prefs, style, Modifier.hdrBrightened(boost))
            }
        }
    }
}

@Composable
private fun BoxWithFraction(bottom: Float, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = maxHeight * bottom, start = 48.dp, end = 48.dp),
            contentAlignment = Alignment.BottomCenter,
        ) { content() }
    }
}

@Composable
fun SubtitleText(text: String, prefs: PlayerPrefs, style: app.harbor.android.data.AppSettings = app.harbor.android.data.AppSettings(), modifier: Modifier = Modifier) {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val base = TextStyle(
        color = Color(prefs.subColor.toInt()).copy(alpha = style.subOpacity.coerceIn(0.2f, 1f)),
        fontSize = (22 * prefs.subScale).sp,
        lineHeight = (28 * prefs.subScale).sp,
        fontWeight = if (style.subBold) FontWeight.Bold else FontWeight.Medium,
        fontFamily = subFontFamily(style.subFont),
        // The line's own direction, not the app's: an Arabic one in an English app had its dash and full
        // stop at the wrong ends. The side is then the screen's, whatever the line's direction.
        textDirection = androidx.compose.ui.text.style.TextDirection.Content,
        textAlign = when (subHorizontal(style)) {
            "left" -> if (rtl) TextAlign.Right else TextAlign.Left
            "right" -> if (rtl) TextAlign.Left else TextAlign.Right
            else -> TextAlign.Center
        },
    )
    val edge = Color(style.subOutlineColor.toInt())
    when (prefs.subBackground) {
        // Plain text, not Harbor's own: that one looks each line up in the app's translations.
        "box" -> androidx.compose.material3.Text(
            text,
            style = base,
            modifier = modifier.background(Color(style.subBoxColor.toInt()).copy(alpha = style.subBoxOpacity.coerceIn(0f, 1f)), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
        )
        "shadow" -> androidx.compose.material3.Text(text, style = base.copy(shadow = Shadow(edge.copy(alpha = 0.85f), Offset(2f, 2f), 8f)), modifier = modifier)
        else -> {
            // Harbor's outline: the text in the outline colour, nudged around by the thickness. The line is laid
            // out once and drawn nine times.
            val laidOut = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
            val w = style.subOutlineSize.coerceIn(0f, 10f) * 0.75f
            androidx.compose.material3.Text(
                text, style = base, onTextLayout = { laidOut[0] = it },
                modifier = modifier.drawBehind {
                    val line = laidOut[0] ?: return@drawBehind
                    val by = w.dp.toPx()
                    if (by > 0f) OutlineNudges.forEach { drawText(line, color = edge, topLeft = Offset(it.x * by, it.y * by)) }
                },
            )
        }
    }
}

private val OutlineNudges = listOf(Offset(-1f, 0f), Offset(1f, 0f), Offset(0f, -1f), Offset(0f, 1f), Offset(-0.7f, -0.7f), Offset(0.7f, 0.7f), Offset(-0.7f, 0.7f), Offset(0.7f, -0.7f))

private val CondensedFont by lazy { androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)) }

/** Harbor's subtitle fonts, on what Android ships. */
fun subFontFamily(name: String): androidx.compose.ui.text.font.FontFamily = if (name.startsWith("file:")) app.harbor.android.ui.HarborFonts.file(name.removePrefix("file:")) else when (name) {
    "serif" -> androidx.compose.ui.text.font.FontFamily.Serif
    "mono" -> androidx.compose.ui.text.font.FontFamily.Monospace
    "condensed" -> CondensedFont
    "system" -> androidx.compose.ui.text.font.FontFamily.Default
    else -> androidx.compose.ui.text.font.FontFamily.SansSerif
}

/** Which of the nine places shows: the older alignment setting still moves "bottom" to a side. */
fun subPlace(style: app.harbor.android.data.AppSettings): String =
    if (style.subPosition == "bottom" && style.subAlignX in setOf("left", "right")) "bottom-${style.subAlignX}" else style.subPosition

/** left / center / right, from Harbor's nine places (or the older alignment setting). */
fun subHorizontal(style: app.harbor.android.data.AppSettings): String = when {
    style.subPosition.endsWith("left") -> "left"
    style.subPosition.endsWith("right") -> "right"
    style.subPosition == "bottom" -> style.subAlignX
    else -> "center"
}

@Composable
private fun Hint(state: PlayerState) {
    val text = state.hint ?: return
    // Under the stream check pill when it shows (they were drawn on top of each other), and wrapping
    // inside the screen rather than running off its sides.
    val top = when {
        state.streamCheckVisible && state.controlsVisible -> 156.dp
        state.streamCheckVisible -> 92.dp
        // Under the title and its year line, which it ran into.
        state.controlsVisible && !state.tv -> 100.dp
        else -> 70.dp
    }
    Box(Modifier.fillMaxSize().padding(top = top, start = 24.dp, end = 24.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.widthIn(max = 720.dp).glassWindow(RoundedCornerShape(24.dp), Color(0xCC000000)).padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (state.hintIcon) {
                1 -> Icon(Icons.Rounded.LightMode, null, tint = Color.White, modifier = Modifier.size(18.dp))
                2 -> Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Skip intro/recap/credits, and Up next near the end, like Harbor's skip pill. */
@Composable
private fun BottomPills(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, modifier: Modifier) {
    // On a TV they sit on the progress bar, as measured (a fixed 300dp left them in the middle of the screen). On a phone or tablet they stay put just above where the controls
    // go, as PC's skip pill does (bottom-44), so opening the controls moves nothing.
    val bottom by androidx.compose.animation.core.animateDpAsState(when {
        app.harbor.android.perf.Perf.isTv -> if (state.controlsVisible) (if (state.tvScrubTopDp > 0f) state.tvScrubTopDp.dp + 8.dp else 200.dp) else 36.dp
        else -> state.pillsAboveControlsDp.dp
    }, label = "pillsBottom")
    Column(modifier.padding(end = if (app.harbor.android.perf.Perf.isTv) app.harbor.android.ui.tv.TvInsets.Gutter else 32.dp, bottom = bottom), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val skip = state.skip
        val s = state.settings
        val autoSkips = skip != null && when (skip.kind) {
            app.harbor.android.data.SkipSegment.Kind.Intro -> prefs.autoSkipIntro
            app.harbor.android.data.SkipSegment.Kind.Recap -> s.autoSkipRecap
            app.harbor.android.data.SkipSegment.Kind.Outro -> s.autoSkipOutro
            app.harbor.android.data.SkipSegment.Kind.Ad -> s.autoSkipAd
        }
        val next = state.next
        // Harbor PC's skip pill: the credits with an episode after them count down to it in their last
        // seconds (the Up next card), so the card isn't hidden behind "Skip credits" all the way to the end.
        val outroNext = SkipPillProgress.outroLeadsToNext(skip, state.durationMs, next != null)
        val finalLeadMs = (if (s.nextEpisodeLeadSec > 0) s.nextEpisodeLeadSec else 15) * 1_000L
        val outroCountdown = outroNext && state.durationMs > 0 && state.durationMs - state.positionMs <= finalLeadMs
        val offered = skip.takeIf { s.showSkipButton && !autoSkips && !outroCountdown }
        SkipButton(offered, state, actions)
        val upNext by remember(next, skip, s, state.ended, state.creditsAtMs, state.liveSync) {
            derivedStateOf {
                val remaining = state.durationMs - state.positionMs
                val leadMs = when {
                    s.nextEpisodeLeadSec > 0 -> s.nextEpisodeLeadSec * 1_000L
                    state.creditsAtMs > 0 -> state.durationMs - state.creditsAtMs
                    else -> 45_000L
                }
                next != null && state.durationMs > 0 && (remaining <= leadMs || state.ended) &&
                    (skip == null || !s.showSkipButton || (skip.kind == app.harbor.android.data.SkipSegment.Kind.Outro && remaining <= finalLeadMs)) &&
                    state.liveSync == null
            }
        }
        if (upNext) UpNext(next!!, state, actions)
        // Harbor's ad report button: on torrent sources of new releases (or always, if asked), when nothing else sits here.
        val reportable = s.adSkipEnabled && state.adSource != null && (s.adReportAlwaysShow || state.recentRelease)
        if (reportable && state.controlsVisible && skip == null && !upNext) AdReportButton(state, actions)
    }
}

/** skip-pill.tsx (bp-skip-pill.tsx on a TV): an icon, what it skips, and a line along the bottom for the time left. */
@Composable
private fun SkipButton(skip: app.harbor.android.data.SkipSegment?, state: PlayerState, actions: PlayerActions) {
    // The last one stays on while it fades away.
    var held by remember { mutableStateOf(skip) }
    if (skip != null && held != skip) held = skip
    var timedOut by remember(skip) { mutableStateOf(false) }
    AnimatedVisibility(
        skip != null && !timedOut,
        enter = fadeIn() + androidx.compose.animation.slideInVertically { it / 3 },
        exit = fadeOut() + androidx.compose.animation.slideOutVertically { it / 3 },
    ) {
        val segment = held ?: return@AnimatedVisibility
        val ad = segment.kind == app.harbor.android.data.SkipSegment.Kind.Ad
        val outroNext = SkipPillProgress.outroLeadsToNext(segment, state.durationMs, state.next != null)
        val running = segmentProgress(segment, state, outroNext)
        LaunchedEffect(segment, running == null) { if (running == null) timedOut = true }
        val progress = running ?: { 1f }
        // As PC: credits that run to the end of an episode with one after it say "Next episode" (the button
        // plays it). Credits followed by a scene or preview say "Skip credits" and only jump past themselves.
        val label = if (outroNext) "Next episode" else segment.kind.label
        val icon = if (outroNext) Icons.Rounded.SkipNext else Icons.Rounded.FastForward
        if (app.harbor.android.perf.Perf.isTv) {
            androidx.compose.runtime.DisposableEffect(segment) { state.skipShown = true; onDispose { state.skipShown = false } }
            // PC bp-skip-pill.tsx: it never takes the ring by itself, as OK pauses while the controls are hidden.
            TvSkipButton(icon, label, progress, focusable = state.controlsVisible) { actions.skipSegment() }
            return@AnimatedVisibility
        }
        val shape = RoundedCornerShape(50)
        Row(
            Modifier.height(46.dp).glassWindow(shape, Color(0xD9121316), if (ad) Color(0x80FB7185) else Color(0x2EFFFFFF))
                .clickable { actions.skipSegment() }
                .drawBehind {
                    val line = 3.dp.toPx()
                    drawRect(Color(0x26FFFFFF), Offset(0f, size.height - line), androidx.compose.ui.geometry.Size(size.width, line))
                    drawRect(if (ad) Color(0xFFFB7185) else HarborColors.Accent, Offset(0f, size.height - line), androidx.compose.ui.geometry.Size(size.width * progress(), line))
                }
                .padding(start = 18.dp, end = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(21.dp))
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** How far along the button's time is, 0 to 1; null once it has hidden itself (skipButtonHideSec). */
@Composable
private fun segmentProgress(skip: app.harbor.android.data.SkipSegment, state: PlayerState, outroNext: Boolean): (() -> Float)? {
    // Start when visible, including when enabled midway through a segment.
    val appearedAt = remember(skip) { state.positionMs }
    val appearedClock = remember(skip) { android.os.SystemClock.elapsedRealtime() }
    var elapsed by remember(skip) { mutableStateOf(0L) }
    val window = if (skip.kind == app.harbor.android.data.SkipSegment.Kind.Ad || outroNext) 0L
    else SkipPillProgress.window(skip.startMs, skip.endMs, appearedAt, state.settings.skipButtonHideSec)
    LaunchedEffect(skip, window) {
        while (window > 0 && elapsed < window) {
            elapsed = android.os.SystemClock.elapsedRealtime() - appearedClock
            delay(100)
        }
    }
    val over by remember(skip, window) { androidx.compose.runtime.derivedStateOf { window > 0 && elapsed >= window } }
    if (over) return null
    // Read as the line is drawn: the button isn't built again ten times a second.
    return { if (window > 0) (elapsed.toFloat() / window).coerceIn(0f, 1f) else SkipPillProgress.segment(skip.startMs, skip.endMs, appearedAt, state.positionMs) }
}

private fun adClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return if (total >= 3600) "%d:%02d:%02d".format(total / 3600, total / 60 % 60, total % 60) else "%d:%02d".format(total / 60, total % 60)
}

/** ad-report-button.tsx and ad-report-modal: mark where injected ads start and end, then send them for review. */
@Composable
private fun AdReportButton(state: PlayerState, actions: PlayerActions) {
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier.size(44.dp).glassWindow(CircleShape, Color(0xCC000000), Color(0x33FFFFFF)).clickable { open = true },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Flag, "Report an injected ad", tint = Color.White, modifier = Modifier.size(20.dp)) }
    if (!open) return
    val ranges = remember { androidx.compose.runtime.mutableStateListOf<Pair<Long, Long>>() }
    var about by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    app.harbor.android.ui.theme.AlertDialog(
        onDismissRequest = { open = false },
        containerColor = PlayerMenuColors.back(HarborColors.Surface),
        title = { Text(if (about) "What is this?" else "Report an injected ad", color = HarborColors.Tint, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (about) {
                    Text(
                        "Some cam and new-release rips have ads spliced into the video itself. When the community has marked one, a Skip button appears. Reports are reviewed before they reach anyone else.",
                        color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 20.sp,
                    )
                    return@Column
                }
                Text(
                    "Play to where the ad starts and add it, then play to the end and tap Now. You can also type the times. Add more than one if there are several.",
                    color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 20.sp,
                )
                ranges.forEachIndexed { i, (start, end) ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.raised(HarborColors.Elevated)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Starts at ${adClock(start)}", color = HarborColors.Tint, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text("Now", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { ranges[i] = state.positionMs to end }.padding(6.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Ends at ${adClock(end)}", color = HarborColors.Tint, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text("Now", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { ranges[i] = start to state.positionMs }.padding(6.dp))
                            Text("Remove", color = Color(0xFFE57373), fontSize = 14.sp, modifier = Modifier.clickable { ranges.removeAt(i) }.padding(6.dp))
                        }
                        if (end <= start) Text("The end time has to be after the start.", color = Color(0xFFE57373), fontSize = 13.sp)
                    }
                }
                Text(
                    "+ Add an ad starting at the current time", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { ranges += state.positionMs to state.positionMs }.padding(vertical = 6.dp),
                )
                status?.let { Text(it, color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 14.sp) }
            }
        },
        confirmButton = {
            if (!about) androidx.compose.material3.TextButton(
                enabled = !sending && ranges.isNotEmpty() && ranges.all { it.second > it.first },
                onClick = {
                    sending = true
                    actions.reportAd(ranges.toList()) { ok ->
                        sending = false
                        status = if (ok) "Thanks. Sent for review." else "Could not send. Try again."
                        if (ok) ranges.clear()
                    }
                },
            ) { Text(if (sending) "Sending..." else "Submit report", color = HarborColors.Accent) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { about = !about }) { Text(if (about) "Back" else "What is this?", color = HarborColors.Tint.copy(alpha = 0.8f)) }
        },
    )
}

@Composable
private fun UpNext(next: Video, state: PlayerState, actions: PlayerActions) {
    Row(
        Modifier.widthIn(max = 380.dp).glassWindow(RoundedCornerShape(16.dp), Color(0xE6000000), Color(0x33FFFFFF))
            .clickable(enabled = !state.nextLoading) { actions.playNext() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(112.dp).aspectRatio(16f / 9f).glass(RoundedCornerShape(10.dp), HarborColors.Elevated)) {
            next.thumbnail?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f, fill = false)) {
            Text("UP NEXT", color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(episodeCode(next), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(next.label, color = Color(0xCCFFFFFF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (state.nextLoading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
        else Icon(Icons.Rounded.SkipNext, "Play next episode", tint = Color.White)
    }
}

@Composable
private fun ResumePill(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    val from = state.resumedFromMs
    if (from <= 0) return
    LaunchedEffect(from) {
        delay(7_000)
        state.resumedFromMs = 0
    }
    val bottom by androidx.compose.animation.core.animateDpAsState(
        if (state.tv) (if (state.controlsVisible) (if (state.tvScrubTopDp > 0f) state.tvScrubTopDp.dp + 80.dp else 280.dp) else 36.dp) else state.pillsAboveControlsDp.dp, label = "resumeBottom")
    Row(
        modifier.padding(start = 32.dp, bottom = bottom).glassWindow(RoundedCornerShape(50), Color(0xE6000000))
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Resumed at ${clock(from)}", color = Color.White, fontSize = 13.sp)
        Pill("Start over", primary = true, onDark = true) {
            actions.startOver()
            state.resumedFromMs = 0
        }
    }
}

@Composable
private fun ErrorCard(message: String, state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    Column(
        modifier.widthIn(max = 420.dp).glassWindow(RoundedCornerShape(20.dp), PlayerMenuColors.back(HarborColors.Surface).copy(alpha = 0.94f)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(state.errorTitle ?: "This source didn't play", color = HarborColors.Tint, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(message, color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 13.5.sp, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Try again", primary = false) { actions.retry() }
            Pill("Other sources", primary = true) {
                state.error = null
                state.panel = Panel.Sources
                actions.loadSources()
            }
        }
    }
}

@Composable
private fun StillWatching(state: PlayerState, actions: PlayerActions) {
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Are you still watching?", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            state.episodeLine?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 14.sp) }
            // The remote lands on Keep watching (OK on the Play button underneath replayed the episode).
            val keep = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { repeat(10) { delay(50); if (runCatching { keep.requestFocus() }.isSuccess) return@LaunchedEffect } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.focusRequester(keep)) { Pill("Keep watching", primary = true, onDark = true) { actions.keepWatching() } }
                Pill("Exit", primary = false, onDark = true) { actions.back() }
            }
        }
    }
}

// ---- Panel bodies, shown inside Harbor's popovers (HarborChrome.kt) ----

@Composable
internal fun EpisodesPanel(state: PlayerState, actions: PlayerActions) {
    val repository = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.harbor.android.HarborApp).repository
    val playingMeta = state.meta
    var entries by remember(playingMeta?.id) { mutableStateOf(listOfNotNull(playingMeta)) }
    var browseId by remember(playingMeta?.id) { mutableStateOf(playingMeta?.id) }
    var loading by remember(playingMeta?.id) { mutableStateOf(false) }
    LaunchedEffect(playingMeta?.id) {
        val meta = playingMeta ?: return@LaunchedEffect
        if (meta.id.substringBefore(':') !in setOf("kitsu", "mal", "anilist")) return@LaunchedEffect
        loading = true
        try { entries = app.harbor.android.data.AnimeCours.entries(meta, repository.metaAddons()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { state.hint = "Couldn't load related seasons" }
        finally { loading = false }
    }
    val browsing = entries.firstOrNull { it.id == browseId } ?: playingMeta
    val videos = if (browsing?.id == playingMeta?.id) state.episodes else browsing?.videos.orEmpty()
    val current = videos.firstOrNull { it.id == state.videoId }
    val seasons = remember(videos) { videos.mapNotNull { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it })) }
    var season by remember(browsing?.id, current?.season) { mutableStateOf(current?.season ?: seasons.firstOrNull()) }
    val matching = videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }
    var page by androidx.compose.runtime.saveable.rememberSaveable(browsing?.id, season) {
        mutableStateOf((matching.indexOfFirst { it.id == state.videoId }.coerceAtLeast(0)) / app.harbor.android.data.EpisodePages.SIZE)
    }
    val shown = app.harbor.android.data.EpisodePages.slice(matching, page)
    val listState = rememberLazyListState()
    LaunchedEffect(browsing?.id, season, page) {
        val index = shown.indexOfFirst { it.id == state.videoId }
        if (index > 0) listState.scrollToItem(index)
    }
    // One under another: the popover puts this in a Box, where they would sit on top of each other.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (loading) Muted("Loading seasons…")
    if (entries.size > 1) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.id }) { entry -> Pill(entry.name, primary = entry.id == browsing?.id) { browseId = entry.id } }
        }
    }
    Pill(if (state.settings.autoDownloadNext) "Auto-download next: On" else "Auto-download next: Off", primary = state.settings.autoDownloadNext) {
        actions.updateSettings { it.copy(autoDownloadNext = !it.autoDownloadNext) }
    }
    if (seasons.size > 1) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(seasons) { s -> Pill(if (s == 0) "Specials" else "Season $s", primary = s == season) { season = s } }
        }
    }
    app.harbor.android.ui.EpisodePager(page, matching.size) { page = it }
    LazyColumn(Modifier.weight(1f, fill = false), state = listState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.id }) { video ->
            val playing = video.id == state.videoId
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (playing) HarborColors.Accent.copy(alpha = 0.2f) else Color.Transparent)
                    .clickable(enabled = !playing) {
                        if (browsing != null && browsing.id != playingMeta?.id) actions.playRelatedEpisode(browsing, video)
                        else actions.playEpisode(video)
                    }.padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(110.dp).aspectRatio(16f / 9f).glass(RoundedCornerShape(8.dp), HarborColors.Elevated)) {
                    video.thumbnail?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Column(Modifier.weight(1f)) {
                    Text(episodeCode(video), color = HarborColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    NameText(video.title ?: video.name ?: app.harbor.android.i18n.I18n.tr(video.label), color = HarborColors.Tint, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    app.harbor.android.ui.EpisodeReleaseCountdown(video.released)
                    if (playing) Text("Playing", color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 12.sp)
                }
                if (browsing?.id == playingMeta?.id) Pill("Download", primary = false) { actions.downloadEpisode(video) }
            }
        }
    }
    }
}

// ---- Small pieces ----

/** A nudge control: fine and coarse steps either way, the value, and a reset. */
@Composable
private fun DelayRow(label: String, valueMs: Long, plusHint: String, minusHint: String, fine: Long, coarse: Long, onChange: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = HarborColors.Tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                if (valueMs == 0L) "In sync" else "%+.2fs".format(Locale.US, valueMs / 1000f),
                color = if (valueMs == 0L) HarborColors.Tint.copy(alpha = 0.6f) else HarborColors.Accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (valueMs != 0L) {
                Spacer(Modifier.width(8.dp))
                SmallButton("Reset") { onChange(0) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("−${coarse / 1000f}s") { onChange(valueMs - coarse) }
            SmallButton("−${fine / 1000f}s") { onChange(valueMs - fine) }
            SmallButton("+${fine / 1000f}s") { onChange(valueMs + fine) }
            SmallButton("+${coarse / 1000f}s") { onChange(valueMs + coarse) }
        }
        Text("+ $plusHint · − $minusHint", color = HarborColors.Tint.copy(alpha = 0.502f), fontSize = 11.sp)
    }
}

@Composable
private fun OptionRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = if (selected) HarborColors.Tint else HarborColors.Tint.copy(alpha = 0.867f), fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            detail?.let { Text(it, color = HarborColors.Tint.copy(alpha = 0.533f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (selected) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = HarborColors.Accent)
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(text.uppercase(), color = HarborColors.Tint.copy(alpha = 0.533f), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 8.dp))
}

@Composable
private fun Muted(text: String) {
    Text(text, color = HarborColors.Tint.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(8.dp))
}

@Composable
private fun Pill(label: String, primary: Boolean, onDark: Boolean = false, onClick: () -> Unit) {
    val bg = if (onDark) {
        if (primary) (if (HarborGlass.on) HarborColors.Solid else Color.White) else Color(0xB3121316)
    } else {
        if (primary) HarborColors.Solid else HarborColors.Canvas.copy(alpha = 0.702f)
    }
    val edge = if (onDark) Color(0x40FFFFFF) else HarborColors.Tint.copy(alpha = 0.251f)
    val ink = if (onDark) {
        if (primary) (if (HarborGlass.on) HarborColors.OnSolid else Color.Black) else Color.White
    } else {
        if (primary) HarborColors.OnSolid else HarborColors.Tint
    }
    Box(
        // A dark glass with a light edge: readable over bright scenes too (white on 15% white vanished there).
        Modifier.solid(RoundedCornerShape(50), bg)
            .then(if (primary) Modifier else Modifier.border(1.dp, edge, RoundedCornerShape(50)))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Tint.copy(alpha = 0.149f)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    ) { Text(label, color = HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun RoundIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    fill: Color = Color(0x26FFFFFF),
    onClick: () -> Unit,
) {
    Box(
        modifier.size(56.dp).glassWindow(CircleShape, fill).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(30.dp)) }
}

@Composable
private fun ToolButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = description, tint = Color.White) }
}

@Composable
private fun MenuButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%d:%02d".format(Locale.US, m, s)
}

private fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

fun episodeCode(video: Video): String =
    if (video.season != null && video.episode != null) "S${video.season} · E${video.episode}" else video.label

private fun languageCode(lang: String): String = runCatching { Locale(lang).language }.getOrDefault(lang)

fun languageName(lang: String): String {
    // Looked up once per language: Android's language names come from ICU's data tables, which
    // cost a TV box tens of milliseconds a name (Settings and the track menus ask on every move).
    val shown = app.harbor.android.i18n.I18n.locale
    return languageNames.getOrPut("${shown.toLanguageTag()}|$lang") {
        val locale = Locale.forLanguageTag(lang).takeIf { it.language.isNotEmpty() } ?: Locale(lang)
        locale.getDisplayLanguage(shown).takeIf { it.isNotBlank() && it != lang }?.replaceFirstChar { it.titlecase() }
            ?: lang.uppercase()
    }
}

private val languageNames = java.util.concurrent.ConcurrentHashMap<String, String>()

/** While casting: what's on the TV, with play/pause, ±10 s and Stop casting. */
@Composable
private fun CastingScreen(device: String, state: PlayerState, actions: PlayerActions) {
    Box(Modifier.fillMaxSize().background(lerp(HarborColors.Rail, HarborColors.Canvas, 0.5f).copy(alpha = 0.941f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("Casting to $device", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            NameText(state.title, color = HarborColors.Tint, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            state.episodeLine?.let { Text(it, color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 14.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(seekIcon(state.settings.seekBackSec, forward = false), "Back ${app.harbor.android.data.PlaybackSteps.label(state.settings.seekBackSec)} seconds", tint = HarborColors.Tint, fill = HarborColors.Tint.copy(alpha = 0.149f)) {
                    actions.castSeekBy(-(state.settings.seekBackSec * 1_000).toLong())
                }
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(HarborColors.Tint.copy(alpha = 0.2f)).clickable { actions.castTogglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (state.castPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.castPlaying) "Pause" else "Play",
                        tint = HarborColors.Tint,
                        modifier = Modifier.size(46.dp),
                    )
                }
                RoundIcon(seekIcon(state.settings.seekForwardSec, forward = true), "Forward ${app.harbor.android.data.PlaybackSteps.label(state.settings.seekForwardSec)} seconds", tint = HarborColors.Tint, fill = HarborColors.Tint.copy(alpha = 0.149f)) {
                    actions.castSeekBy((state.settings.seekForwardSec * 1_000).toLong())
                }
            }
            Pill("Stop casting", primary = true) { actions.stopCasting() }
        }
        IconButton(onClick = actions::back, modifier = Modifier.align(Alignment.TopStart).padding(20.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HarborColors.Tint)
        }
    }
}

private fun replayIcon(seconds: Int) = when (seconds) {
    5 -> Icons.Rounded.Replay5
    10 -> Icons.Rounded.Replay10
    30 -> Icons.Rounded.Replay30
    else -> Icons.Rounded.Replay
}

private fun forwardIcon(seconds: Int) = when (seconds) {
    5 -> Icons.Rounded.Forward5
    10 -> Icons.Rounded.Forward10
    30 -> Icons.Rounded.Forward30
    else -> Icons.Rounded.FastForward
}

/** "12 peers  |  4.2 MB/s  |  31%" over the picture while a local torrent plays. */
@Composable
private fun P2pChip(s: app.harbor.android.data.TorrentEngine.EngineStats) {
    val peers = s.activePeers
    val pct = s.progressPercent
    val full = pct == 100
    val searching = !full && peers == 0 && s.downloadSpeed == 0L && s.streamProgress == 0L
    val label = when {
        full -> "Fully downloaded"
        searching -> if (s.peerSearchRunning) "Finding peers" else "Connecting"
        else -> buildList {
            add(if (peers == 1) "1 peer" else "$peers peers")
            add(app.harbor.android.data.TorrentEngine.formatSpeed(s.downloadSpeed))
            pct?.let { add("$it%") }
        }.joinToString("  |  ")
    }
    Row(
        Modifier
            .glassWindow(CircleShape, Color.Black.copy(alpha = 0.78f), Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (full) {
            Icon(Icons.Rounded.Check, null, tint = Color(0xFF34D399), modifier = Modifier.size(13.dp))
        }
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
