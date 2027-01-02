package app.harbor.android.player

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import app.harbor.android.auto.CarScreen
import app.harbor.android.HarborApp
import app.harbor.android.data.AdSkip
import app.harbor.android.data.AddonClient
import app.harbor.android.data.DownloadPlayback
import app.harbor.android.data.Downloads
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.OfflineFile
import app.harbor.android.data.Playback
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Ready
import app.harbor.android.data.Recommendations
import app.harbor.android.data.Scrobble
import app.harbor.android.data.SkipSegment
import app.harbor.android.data.SkipSegments
import app.harbor.android.data.Video
import app.harbor.android.ui.HarborTheme
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.util.Locale

/**
 * Harbor's player: mpv underneath (Media3 when mpv can't start), Harbor's phone player
 * on top. Gestures for seeking, brightness and volume; menus for episodes, sources,
 * subtitles (with style and sync), audio (with delay), speed, Anime4K and a sleep
 * timer; skip intro, up next, "Still watching?", casting and picture-in-picture.
 */
class PlayerActivity : FragmentActivity(), PlayerActions, EngineListener {
    private lateinit var engine: Engine
    private lateinit var engineSetup: EngineSetup
    private val streamTypes = StreamTypeCache()
    private var mpvFiles: MpvEngine.Files? = null
    private var playbackJob: Job? = null
    private var mpvSwitchJob: Job? = null
    private var openingResume: Deferred<(() -> Long?)?>? = null
    private var preparingSource = false
    /** Seek-bar previews for the playing video (Seekr, else frames from the video). */
    private val previews by lazy { SeekPreview(lifecycleScope) }
    private var seekrAskedFor = ""
    private lateinit var playerRoot: FrameLayout
    /** A TV moved from Media3 to mpv for a video Media3 couldn't play; that happens once. */
    private var triedMpv = false
    /** This video already moved from mpv to Media3 (or came from it): no switch back. */
    private var triedMedia3 = false
    private var playbackAttempt = 0
    private var fallbackPending = false
    private var titleRequest = 0
    private var waitingForTitle = false
    private var titleJob: Job? = null
    private var loadStartMs = 0L
    private var preparingPlayback = false
    private var preparingSeekMs: Long? = null
    /** The video whose file the engine was last given; progress is only saved for it. */
    private var loadedVideoId = ""
    private val growing = GrowingDuration()

    /** The length progress is measured against: the video's own, unless it is still growing (GrowingDuration). */
    private fun progressLength(): Long = growing.of(engine.durationMs, (StubClip.runtimeMinutes(meta?.runtime) ?: 0) * 60_000L, engine.ended, System.currentTimeMillis())
    /** Pause pressed while the next file was still being prepared: it starts paused. */
    private var pauseRequestedWhilePreparing = false
    private val state = PlayerState()
    private val repository get() = (application as HarborApp).repository
    private val prefs: PlayerPrefs get() = repository.playerPrefs.value

    private var type = ""
    private var metaId = ""
    private var meta: Meta? = null
    private var headers: Map<String, String> = emptyMap()
    private var initialExternalSubs: List<ExternalSubtitleTrack> = emptyList()
    private var msConnectionId: String? = null
    private var msItemId: String? = null
    private var msSessionId: String? = null
    private var subtitleFile: SubtitleFile? = null
    private var subtitleJob: Job? = null
    private var nearEndCheckedFor = ""
    private var segments: List<SkipSegment> = emptyList()
    private var segmentsFor = ""
    private val autoSkipped = mutableSetOf<SkipSegment>()
    private var autoAdvanced = 0
    private var autoSubDone = false
    /** A subtitle you picked in the menu: late sources never replace it. */
    private var userPickedSub = false
    /** The styled subtitle (its place among them) and the audio track you were on when Automatic moved to mpv for it. */
    private var carriedStyled: Int? = null
    private var carriedAudio: Int? = null
    private var volumeLevel = -1f
    /** Trakt's paused position for this video, applied once its length is known. */
    private var pendingFraction: Float? = null
    private var animeMarked = false
    /** Refract got this video (or never will): its "Automatic watch threshold" fires once. */
    private var refractLogged = false
    /** Trakt and Simkl: this video's scrobble session (start, pause, stop), as PC's scrobble hooks. */
    private val scrobbleSession = app.harbor.android.data.ScrobbleSession()
    private var animeWatching = false
    private var audioChecked = false
    private var userPickedAudio = false
    private var audioScope = ""
    /** What the slow speed goes back to. */
    private var speedBeforeSlow: Float? = null
    private var originalAudio: String? = null
    private var predownloadFor = ""
    private var predownloadAt = 0L
    private var predownloadSatisfied = ""
    private var predownloadJob: Job? = null
    private val downloadPlayback = DownloadPlayback()
    private var currentOffline: OfflineFile? = null
    private val obsoleteOffline = mutableListOf<OfflineFile>()
    private val releasingEngines = mutableListOf<Deferred<Unit>>()
    private var onlineUrl: String? = null
    private var offlineRecovery = false
    private var castContext: CastContext? = null
    private var pendingCastSession: CastSession? = null
    private var remotePositionMs = 0L
    private var anime4kJob: Job? = null
    private var smartEnableJob: Job? = null
    /** Anime4K picked in this player: applies even to live action with "Anime only" on. */
    private var anime4kChosenHere = false
    /**
     * Anime4K levels, heaviest first (Anime4K.levels). The lightest level this device has needed is
     * kept between videos, for each size of video: a 4K file runs Anime4K's restore at 4K, a 720p
     * one is cheap, so one hard video doesn't hold the others back. Past the last level Anime4K
     * is off for this player only.
     */
    private val anime4kLadder = Anime4K.levels
    private var anime4kOffHere = false
    private val anime4kDevice by lazy { getSharedPreferences("anime4k-device", MODE_PRIVATE) }
    /** The video size the level is kept for: sd, 720, 1080 or 4k (1080 until the size is known). */
    private fun anime4kSizeKey(): String = when (val h = engine.videoSize?.second ?: 0) {
        0 -> "1080"
        in 1..576 -> "sd"
        in 577..800 -> "720"
        in 801..1200 -> "1080"
        else -> "4k"
    }
    /** The size the running chain was chosen for, to choose again once the video's size is known. */
    private var anime4kSizeApplied: String? = null
    private fun learnedLevel(): Int = anime4kDevice.getInt("anime4kLevel.${anime4kSizeKey()}", 0)
    /** The level to run: the one you picked, or lighter where this device has needed it. */
    private fun anime4kLevel(): Int = maxOf(if (prefs.anime4kHq) 0 else 1, learnedLevel())
    /** Anime4K's dropped-frame watch: the count at the last check, when, and checks in a row that dropped. */
    private var dropsAt = 0L
    private var dropsCheckedAt = 0L
    private var dropStrikes = 0
    /** Anime4K's shaders are on the video now (not just chosen). */
    private var anime4kRunning = false
    private var secondaryDone = false
    private var toldOffline = false
    /** When buffering started, for switching source on a stall; 0 when not buffering. */
    private var bufferingSince = 0L
    private var fitSavedAt = 0L
    private var slowToldFor: String? = "none"
    private var rebuffers = 0
    private var bestBandwidth = 0L
    private var rxFrom = 0L
    private var rxSince = 0L
    private var lastSeekAt = 0L
    /** The addon and source playing now, for "keep the same source" and stall switching. */
    private var currentAddonId: String? = null
    /** The play queue item this video is (PlayQueue), or null when it wasn't started from the queue. */
    private var queueItemId: String? = null
    private var currentStreamKey: String? = null
    /** How far the subtitles are raised right now, partway through a glide included. */
    private var subtitleLift = 0f

    /** The source as Harbor fingerprints it for ad skip (ih_hash_file), null for direct links. */
    private var currentSource: String? = null
    /** Autoplay chose what plays now, not you (PC's autoFired): it may give way to the next one by itself. */
    private var autoPicked = false
    /** How many sources failed for this video before this one. */
    private var sourceAttempt = 0
    /** This source was opened a second time already. */
    private var reopened = false
    /** It answered, but nothing in it could be played. */
    private var unplayable = false
    /** When this source began to open; 0 until it does. */
    private var openedAt = 0L
    private var nextSourceJob: Job? = null
    private var activeTorrentRef: app.harbor.android.data.TorrentEngine.StreamRef? = null
    private var p2pStatsJob: Job? = null
    private var p2pReopening = false
    private val slowSwarmReopen = SlowSwarmReopen()
    private val ticker = Handler(Looper.getMainLooper())

    /** Watch Together (phones and tablets): does nothing outside a room. */
    private val room by lazy {
        RoomSession(
            lifecycleScope, state, { engine },
            settled = { ::engine.isInitialized && !preparingPlayback && !preparingSource && !waitingForTitle && state.videoId.isNotEmpty() && !playingStub() },
            media = {
                app.harbor.android.data.together.Together.media(type, metaId, state.videoId, meta, episodeOnScreen(), state.title, currentStream,
                    height = engine.videoSize?.second ?: 0, durationSec = engine.durationMs.takeIf { it > 0 }?.let { it / 1000.0 })
            },
            meta = { meta },
            seek = { seekNow(it, byUser = false) },
        )
    }

    /** The host moved on to another episode of this show: it starts here, without leaving the player. */
    private fun playInvited(incoming: app.harbor.android.data.together.IncomingInvite): Boolean {
        val together = app.harbor.android.data.together.Together
        val episode = incoming.invite.episode ?: return false
        val now = together.media(type, metaId, state.videoId, meta, episodeOnScreen(), state.title, null, 0, null) ?: return false
        if (now.id != incoming.invite.mediaId || incoming.invite.guestPick || state.nextLoading) return false
        val video = app.harbor.android.data.together.invitedEpisode(meta?.videos.orEmpty(), episode) ?: return false
        together.accept()
        together.opensAs(metaId, video.id)
        playEpisode(video)
        return true
    }
    private var mediaSession: PlaybackMediaSession? = null
    private val audioFilePicker: androidx.activity.result.ActivityResultLauncher<Array<String>> = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) externalAudio.onFilePicked(uri) }
    private var resumeAfterPick = false
    private val subtitlePicker: androidx.activity.result.ActivityResultLauncher<Array<String>> = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        resumeAfterPicking()
        if (uri != null) addSubtitleFile(uri)
    }
    private val externalAudio by lazy {
        ExternalAudioController(
            context = this,
            scope = lifecycleScope,
            state = state,
            engineProvider = { engine },
            sourceProvider = {
                ExternalAudioController.PlayingSource(
                    url = state.currentUrl,
                    headers = if (currentOffline != null) emptyMap() else headers,
                    title = state.title,
                    durationSec = (engine.durationMs.takeIf { it > 0 } ?: state.durationMs) / 1000.0,
                    caFile = MpvEngine.caBundle(this),
                )
            },
            onPickFileRequested = {
                runCatching { audioFilePicker.launch(arrayOf("audio/*", "video/*", "application/octet-stream")) }
            },
        )
    }

    private val captures by lazy {
        PlayerCaptures(this, lifecycleScope, state, { if (::engine.isInitialized) engine else null }, {
            state.currentUrl.takeIf { it.isNotEmpty() }?.let { url ->
                val chosen = engine.audioTracks().filter { !it.external }.indexOfFirst { it.selected }
                PlayerCaptures.Source(url, if (currentOffline != null) emptyMap() else headers, chosen.takeIf { it >= 0 })
            }
        })
    }

    /** Tracks the active local P2P stream: polls stats for loading/chip UI and releases the previous hash. */
    private fun trackTorrentStream(url: String) {
        val next = app.harbor.android.data.TorrentEngine.parseLocalEngineUrl(url)
        val prev = activeTorrentRef
        if (prev != null && prev.infoHash != next?.infoHash) {
            val settings = state.settings
            repository.appScope.launch(Dispatchers.IO) {
                app.harbor.android.data.TorrentEngine.onPlaybackEnded(prev.infoHash, settings)
            }
        }
        activeTorrentRef = next
        p2pStatsJob?.cancel()
        p2pReopening = false
        slowSwarmReopen.reset(url, instantPlay = autoPicked)
        if (next == null) {
            state.p2pStats = null
            return
        }
        p2pStatsJob = lifecycleScope.launch {
            while (isActive && activeTorrentRef == next) {
                state.p2pStats = app.harbor.android.data.TorrentEngine.stats(next.infoHash, next.fileIdx)
                kotlinx.coroutines.delay(1_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fadeInAndOut()
        openingResume = requestResume(intent)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Newer Android (16+) sends Back here rather than as a key: it closes a menu, then (on a TV)
        // the controls, before it leaves, as dispatchKeyEvent does on older versions.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    state.panel != null -> state.panel = null
                    // Locked against stray touches, Back included: it shows the lock, which opens with a tap.
                    state.locked && !state.tv && state.hasPlayed && state.error == null && !state.ended -> state.controlsVisible = true
                    state.tv && state.controlsVisible && state.playing -> state.controlsVisible = false
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
        hideSystemBars()

        // mpv is the main engine; Media3 takes over where libmpv can't start, or when chosen.
        val settings = repository.settings.value
        state.settings = settings
        state.tv = app.harbor.android.ui.isTv(this)
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager).let { audio ->
            state.volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat().coerceAtLeast(1f)
        }
        // MpvEngine.configure reads the device profile; idempotent if the app already set it up.
        app.harbor.android.perf.Perf.init(this, app.harbor.android.perf.Perf.forcedTv)
        val device = Locale.getDefault().language
        val setup = EngineSetup(
            audioLanguages = app.harbor.android.data.AudioChoices.languages(settings.audioLanguages, null, false, device),
            subtitleLanguages = if (settings.subtitlesOffByDefault) emptyList()
            else (listOf(prefs.subLanguage) + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinct(),
            settings = settings,
        )
        engineSetup = setup
        lifecycleScope.launch {
            // TVs start on Media3 (the TV's own hardware decoders); mpv takes over only for what Media3 can't play.
            val mpv = if (PlayerEngineChoice.startsOnMpv(settings.engine, state.tv, shaders = false)) createMpv() else null
            if (isFinishing || isDestroyed) {
                mpv?.release()
                return@launch
            }
            engine = mpv ?: createMedia3()
            // A TV box plays video with whatever memory is left: posters that aren't on a page go now, and
            // come back from storage when you return.
            if (state.tv && app.harbor.android.perf.Perf.tier != app.harbor.android.perf.DeviceTier.HIGH) coil.Coil.imageLoader(this@PlayerActivity).memoryCache?.clear()
            setUpPlayer()
        }
    }

    private suspend fun createMpv(setup: EngineSetup = engineSetup): MpvEngine? {
        val files = mpvFiles ?: MpvEngine.prepareFiles(applicationContext)?.also { mpvFiles = it } ?: return null
        if (isFinishing || isDestroyed) return null
        return MpvEngine.create(this, setup, files)
    }

    private val boost by lazy { StreamBoost(this) }

    /** Opens the video, over several connections or through the storage cache when those are on. */
    private fun loadVideo(url: String, headers: Map<String, String>, startMs: Long, filename: String?, subtitles: List<ExternalSubtitleTrack> = emptyList()) {
        if (openedAt == 0L) openedAt = System.currentTimeMillis()
        if (currentOffline == null && unprocessedUrl != url && app.harbor.android.data.devices.VideoProcessing.device(url, headers) != null) {
            boost.close()
            if (engine !is ProcessedEngine) replaceEngine(ProcessedEngine(createMedia3(), screenForProcessing(), ::playUnprocessed))
            engine.setAudioDelay(state.audioDelayMs)
            engine.load(url, headers, startMs, filename)
            return
        }
        if (engine is ProcessedEngine) replaceEngine(createMedia3())
        val manifest = streamTypes[StreamProbeKey(url, headers)].let { it != null && it != StreamType.DEFAULT }
        val address = if (manifest) { boost.close(); url } else boost.open(url, headers, state.settings.loadingGroup, filename)
        engine.load(address, headers, startMs, filename, subtitles)
    }

    /** The address a paired computer couldn't process: it plays as it is. */
    private var unprocessedUrl: String? = null

    private fun playUnprocessed(reason: String?, positionMs: Long) {
        val failed = engine
        val attempt = playbackAttempt
        // Posted: this can come from inside the engine that is about to be released.
        ticker.post {
            if (isFinishing || isDestroyed || attempt != playbackAttempt || engine !== failed) return@post
            unprocessedUrl = state.currentUrl
            state.hint = app.harbor.android.data.devices.VideoProcessing.explain(reason)
            state.hintIcon = 0
            replaceEngine(createMedia3())
            begin(state.videoId, state.currentUrl, positionMs)
        }
    }

    @Suppress("DEPRECATION")
    private fun screenForProcessing(): app.harbor.android.data.devices.VideoProcessing.Screen {
        val display = windowManager.defaultDisplay
        val mode = display.mode
        val hdr = display.hdrCapabilities?.supportedHdrTypes?.contains(android.view.Display.HdrCapabilities.HDR_TYPE_HDR10) == true
        return app.harbor.android.data.devices.VideoProcessing.Screen(maxOf(mode.physicalWidth, mode.physicalHeight), minOf(mode.physicalWidth, mode.physicalHeight), hdr)
    }

    private fun createMedia3(setup: EngineSetup = engineSetup) = ExoEngine(this, setup, streamTypes)

    private fun setUpPlayer() {
        engine.listener = this
        state.engineName = engine.name
        state.pictureDials = engine.supportsPicture
        androidx.core.content.ContextCompat.registerReceiver(this, noisy, android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        state.anime4kAvailable = false // Set once the title is known to be anime (updateAnime4KButton).
        // Turning processing on or off in the player changes the video on screen.
        app.harbor.android.data.devices.DeviceNetwork.instance?.records?.let { records ->
            lifecycleScope.launch {
                records.map { it.options.process }.distinctUntilChanged().drop(1).collect { on ->
                    if (preparingSource || waitingForTitle || preparingPlayback || state.castingTo != null || state.currentUrl.isEmpty()) return@collect
                    if (on) unprocessedUrl = null
                    if (on != (engine is ProcessedEngine)) begin(state.videoId, state.currentUrl, engine.positionMs.takeIf { it > 0 } ?: loadStartMs)
                }
            }
        }
        lifecycleScope.launch { repository.settings.collect { next ->
            val old = state.settings
            state.settings = next
            if (::engine.isInitialized && listOf(old.smartPicture, old.smartPictureLook, old.smartPictureStrength, old.smartPictureSharpen, old.smartPictureLineThinner, old.mpvQuality) !=
                listOf(next.smartPicture, next.smartPictureLook, next.smartPictureStrength, next.smartPictureSharpen, next.smartPictureLineThinner, next.mpvQuality)) {
                updateAnime4KButton()
                applyAnime4K()
            }
        } }

        val overlay = ComposeView(this).apply {
            setContent {
                val prefs by repository.playerPrefs.collectAsState()
                HarborTheme {
                    VideoGlass({ engine.view }) {
                    app.harbor.android.auto.AndroidAutoContainer(this@PlayerActivity) { PlayerUi(state, prefs, this@PlayerActivity, canCast = castContext != null) }
                    if (state.tv) TrackerSyncBadge(repository.syncEvents, state.settings)
                    else {
                        TrackerSyncNotifications(repository.trackerSyncEvents, state.settings)
                        RoomOverlay(room, state) { joinInvite(this@PlayerActivity, it, ::playInvited) }
                        app.harbor.android.ui.KidsCurfewOverlay(repository, playing = state.playing, onPause = { engine.pause() }, onResume = { engine.play() }, onExit = { finish() })
                    }
                    }
                }
            }
        }
        playerRoot = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(engine.view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(playerRoot)

        if (!state.tv) room.start()
        engine.setSpeed(prefs.speed)
        state.speed = prefs.speed
        state.defaultSpeed = prefs.speed
        state.fit = Fit.entries.firstOrNull { it.name == engineSetup.settings.defaultFit } ?: Fit.Fill
        engine.setFit(state.fit)
        // mpv draws subtitles itself: keep its style in step with the settings and the controls.
        lifecycleScope.launch {
            combine(repository.playerPrefs, repository.settings) { p, s -> p to s }.collect { (p, s) -> engine.applySubtitleStyle(p, s, subtitleLift) }
        }
        // They glide above the controls and back, as PC's applySubPos: set in one go, they jumped at every pause.
        lifecycleScope.launch { repository.playerPrefs.collect { state.subtitlesLift = it.liftsSubtitles } }
        lifecycleScope.launch {
            combine(repository.playerPrefs, snapshotFlow { listOf(state.controlsVisible && !state.inPip, state.controlsHeightDp, state.tvScrubTopDp, state.playerHeightDp) }) { p, _ ->
                p to (if (p.liftsSubtitles) state.subLift(p.subBottom) else 0f)
            }.distinctUntilChanged().collectLatest { (p, target) ->
                // Harbor's own subtitles move by themselves (SubtitleLayer).
                if (!engine.drawsSubtitles) { subtitleLift = target; return@collectLatest }
                val from = subtitleLift
                val began = android.os.SystemClock.uptimeMillis()
                while (subtitleLift != target) {
                    val t = ((android.os.SystemClock.uptimeMillis() - began) / SUBTITLE_GLIDE_MS).coerceAtMost(1f)
                    subtitleLift = if (t >= 1f) target else from + (target - from) * androidx.compose.animation.core.FastOutSlowInEasing.transform(t)
                    engine.moveSubtitles(p, subtitleLift)
                    kotlinx.coroutines.delay(16)
                }
            }
        }
        mediaSession = PlaybackMediaSession(this, lifecycleScope, isTv = state.tv, callbacks = mediaSessionCallbacks)
        app.harbor.android.data.devices.RemoteControl.player = remotePlayer
        start(intent)
        syncMediaSession()
        ticker.post(tick)
        // A TV has no Cast button, and starting Cast holds the main thread while the video opens.
        if (!state.tv) setUpCast()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The media notification brings this player forward without opening a new source.
        if (intent.action == PlaybackMediaSession.ACTION_SHOW_PLAYER) return
        // Picked something else while this player was in picture-in-picture.
        if (::engine.isInitialized) saveResume()
        setIntent(intent)
        openingResume?.cancel()
        openingResume = requestResume(intent)
        if (::engine.isInitialized) start(intent)
    }

    private fun requestResume(intent: Intent): Deferred<(() -> Long?)?>? {
        if (intent.getStringExtra(EXTRA_URL) == null || !repository.settings.value.resumePlayback) return null
        val titleId = intent.getStringExtra(EXTRA_META).orEmpty()
        return requestResume(intent.getStringExtra(EXTRA_VIDEO) ?: titleId, titleId)
    }

    private fun requestResume(videoId: String, titleId: String) =
        lifecycleScope.async(start = CoroutineStart.UNDISPATCHED) { repository.stremioResumeLookup(videoId, titleId) }

    private fun start(intent: Intent) {
        if (intent.getStringExtra(EXTRA_URL) == null) return finish()
        exactRecoveryJob?.cancel()
        exactRecoveryJob = null
        nextSourceJob?.cancel()
        newSource(auto = intent.getBooleanExtra(EXTRA_AUTO, false), attempt = 0)
        mediaSession?.withdraw()
        playbackJob?.cancel()
        mpvSwitchJob?.cancel()
        playbackAttempt++
        preparingSource = false
        pendingCastSession = null
        (engine as? ExoEngine)?.cancelSourcePreparation()
        val request = ++titleRequest
        titleJob?.cancel()
        waitingForTitle = false
        engine.listener = this
        val settings = repository.settings.value
        val titleId = intent.getStringExtra(EXTRA_META).orEmpty()
        val videoId = intent.getStringExtra(EXTRA_VIDEO) ?: titleId
        val kind = intent.getStringExtra(EXTRA_TYPE).orEmpty()
        val suppliedMeta = intent.getStringExtra(EXTRA_METADATA)?.let { runCatching { Net.json.decodeFromString(Meta.serializer(), it) }.getOrNull() }
        if (suppliedMeta != null) {
            startVideo(intent, suppliedMeta, metadataLoaded = true)
            return
        }
        val lowEnd = app.harbor.android.perf.Perf.playerLowEnd
        val animeDecision = settings.engine == "auto" && !isAnime(videoId, titleId, null) &&
            !PlayerEngineChoice.needsShaders(settings, prefs.anime4kMode, false, false, lowEnd) &&
            PlayerEngineChoice.needsShaders(settings, prefs.anime4kMode, true, false, lowEnd)
        if (!animeDecision) {
            startVideo(intent)
            return
        }
        // Anime-only shaders need the title's genres before choosing the first decoder.
        stopScrobble()
        engine.listener = null
        engine.pause()
        state.playing = false
        state.buffering = true
        waitingForTitle = true
        titleJob = lifecycleScope.launch {
            val loaded = AddonClient.meta(repository.metaAddons(), kind, titleId)
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (request != titleRequest || isDestroyed || isFinishing) return@launch
            waitingForTitle = false
            engine.listener = this@PlayerActivity
            startVideo(intent, loaded, metadataLoaded = true)
            castContext?.sessionManager?.currentCastSession?.takeIf { it.isConnected }?.let { startCasting(it) }
        }
    }

    private fun startVideo(intent: Intent, knownMeta: Meta? = null, metadataLoaded: Boolean = false) {
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        type = intent.getStringExtra(EXTRA_TYPE).orEmpty()
        metaId = intent.getStringExtra(EXTRA_META).orEmpty()
        val videoId = intent.getStringExtra(EXTRA_VIDEO) ?: metaId
        headers = intent.getStringExtra(EXTRA_HEADERS)
            ?.let { runCatching { Net.json.decodeFromString(headerSerializer, it) }.getOrNull() }
            .orEmpty()
        initialExternalSubs = intent.getStringExtra(EXTRA_SUBTITLES)
            ?.let { runCatching { Net.json.decodeFromString(subtitlesSerializer, it) }.getOrNull() }
            .orEmpty()
        msConnectionId = intent.getStringExtra(EXTRA_MS_CONNECTION)
        msItemId = intent.getStringExtra(EXTRA_MS_ITEM)
        msSessionId = intent.getStringExtra(EXTRA_MS_SESSION)
        state.title = intent.getStringExtra(EXTRA_TITLE).orEmpty().substringBefore(" · ")
        state.episodeLine = null
        state.year = null
        state.next = null
        state.previous = null
        currentAddonId = intent.getStringExtra(EXTRA_ADDON)
        queueItemId = intent.getStringExtra(EXTRA_QUEUE_ITEM)
        currentStreamKey = intent.getStringExtra(EXTRA_STREAM_KEY)
        currentSource = intent.getStringExtra(EXTRA_SOURCE)
        currentStream = intent.getStringExtra(EXTRA_STREAM_DATA)?.let { runCatching { Net.json.decodeFromString(app.harbor.android.data.Stream.serializer(), it) }.getOrNull() }
            ?: app.harbor.android.data.Stream(name = currentStreamKey, title = intent.getStringExtra(EXTRA_STREAM_TITLE))
        currentStream?.let { stream -> currentAddonId?.let { repository.rememberRelease(metaId, videoId, stream, it) } }
        audioScope = app.harbor.android.data.AudioChoices.scope(repository)
        speedBeforeSlow = null
        state.savedSpeed = app.harbor.android.data.SpeedChoices.get(this, audioScope, metaId)
        if (!room.following) applySpeed(state.savedSpeed ?: state.defaultSpeed)
        originalAudio = null
        userPickedAudio = false
        showSource()
        autoAdvanced = 0
        anime4kChosenHere = false
        meta = knownMeta
        updateAnime4KButton()
        val resumeRequest = openingResume
        openingResume = null
        begin(videoId, url, resumeRequest = resumeRequest)
        val expectedMeta = metaId
        val expectedType = type
        val request = titleRequest
        lifecycleScope.launch {
            val loadedMeta = if (metadataLoaded) knownMeta else AddonClient.meta(repository.metaAddons(), expectedType, expectedMeta)
            if (request != titleRequest || metaId != expectedMeta || isDestroyed) return@launch
            meta = loadedMeta
            state.meta = meta
            if ("original" in state.settings.audioLanguages) {
                val current = meta
                val resolvedOriginal = current?.let { m ->
                    m.originalLanguage ?: runCatching {
                        val code = repository.tmdbKey.value?.let { key -> runCatching { app.harbor.android.data.Tmdb.originalAudioLanguage(key, m) }.getOrNull() }
                        code ?: app.harbor.android.data.Keyless.details(m)?.originalLanguage?.let { name -> app.harbor.android.data.Languages.all.firstOrNull { l ->
                            l.name.equals(name, true) || Locale(l.code).getDisplayLanguage(Locale.getDefault()).equals(name, true)
                        }?.code }
                    }.getOrNull()
                }
                if (request != titleRequest || metaId != expectedMeta || isDestroyed) return@launch
                originalAudio = resolvedOriginal
                if (!userPickedAudio) { audioChecked = false; avoidCommentary(engine.audioTracks()) }
            }
            describe()
            loadXray()
            updateAnime4KButton()
            // Anime-only Anime4K needs the genres.
            if (state.settings.smartPicture || state.settings.anime4kAnimeOnly || state.settings.moreShaders.isNotEmpty()) applyAnime4K()
        }
    }

    /** Starts `videoId` from `url`, resuming where this device or Stremio left off. */
    private fun begin(
        videoId: String,
        url: String,
        startAt: Long? = null,
        keepEngine: Boolean = false,
        preferLocal: Boolean = true,
        resumeRequest: Deferred<(() -> Long?)?>? = null,
    ) {
        exactRecoveryJob?.cancel()
        exactRecoveryJob = null
        mediaSession?.withdraw()
        playbackJob?.cancel()
        mpvSwitchJob?.cancel()
        (engine as? ExoEngine)?.cancelSourcePreparation()
        clearAppliedAutoSync()
        heldForSync = false
        cancelAutoSync()
        state.liveSync = null
        syncTarget = null
        selectedSyncAudio = null
        checkedAutoSync = null
        preparingPlayback = true
        preparingSeekMs = null
        pauseRequestedWhilePreparing = false
        engine.pause()
        val sameVideo = state.videoId == videoId
        playbackAttempt++
        growing.reset()
        openedAt = 0L
        val attempt = playbackAttempt
        val openingMeta = metaId
        val openingType = type
        val resumeEnabled = startAt == null && state.settings.resumePlayback
        val localResume = startAt ?: if (resumeEnabled) repository.resumeFor(videoId, openingMeta) else 0L
        val cloud = if (resumeEnabled) resumeRequest ?: requestResume(videoId, openingMeta) else null
        if (!resumeEnabled) resumeRequest?.cancel()
        fallbackPending = false
        anime4kJob?.cancel()
        smartEnableJob?.cancel()
        state.anime4kLoading = false
        state.videoId = videoId
        state.buffering = true
        state.error = null
        preparingSource = true
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            val remote = cloud?.let { request ->
                async(start = CoroutineStart.UNDISPATCHED) {
                    // Keep the existing wait budget while the engine and source are being prepared.
                    try {
                        withTimeoutOrNull(if (localResume > 0) 500L else 1_500L) { request.await() }
                    } finally {
                        request.cancel()
                    }
                }
            }
            val path = url.takeIf { it.startsWith("file:") }?.let { android.net.Uri.parse(it).path }
            val preferSaved = preferLocal && state.settings.preferOfflineDownloads
            val local = if (path != null || preferSaved) async(Dispatchers.IO) {
                try {
                    val required = path != null && Downloads.isDownloadPath(applicationContext, path)
                    required to if (required || path == null) Downloads.acquire(applicationContext, downloadPlayback,
                        openingMeta, openingType, videoId, path) else null
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (_: Exception) {
                    (path != null) to null
                }
            } else null
            if (!keepEngine) preparePlaybackEngine(videoId)
            val (required, offline) = local?.await() ?: (false to null)
            if (isFinishing || isDestroyed) return@launch
            preparingSource = false
            if (required && offline == null) {
                preparingPlayback = false
                state.buffering = false
                state.errorTitle = null
                state.error = "Saved download is no longer available"
                return@launch
            }
            currentOffline?.let { obsoleteOffline += it }
            currentOffline = offline
            val openingUrl = offline?.let { android.net.Uri.fromFile(java.io.File(it.item.file)).toString() } ?: url
            // Mirrors PC resolve.ts: the saved file owns its identity, including a legacy file's absence of one.
            offline?.item?.let { item ->
                currentStream = item.sourceStream?.copy(fileIdentity = item.fileIdentity)
                    ?: app.harbor.android.data.Stream(url = openingUrl, infoHash = item.fileIdentity?.infoHash, name = item.sourceName, fileIdentity = item.fileIdentity)
                currentAddonId = item.addonId
                headers = currentStream?.behaviorHints?.proxyHeaders?.request.orEmpty()
                currentStreamKey = currentStream?.let(Playback::streamKey)
                currentSource = currentStream?.let(AdSkip::sourceKey)
                showSource()
            }
            openSource(videoId, url, openingUrl, startAt, localResume, remote, sameVideo, attempt, openingMeta)
        }
        job.invokeOnCompletion { cloud?.cancel() }
        playbackJob = job
        job.start()
    }

    private suspend fun preparePlaybackEngine(videoId: String) {
        triedMpv = false
        triedMedia3 = false
        carriedStyled = null
        carriedAudio = null
        val settings = state.settings
        val audioChanged = engineSetup.settings.audioPassthrough != settings.audioPassthrough ||
            engineSetup.settings.audioPassthroughFormats != settings.audioPassthroughFormats
        val setup = engineSetup.copy(settings = settings)
        // A fallback belongs to one source; Automatic tries native decoding anew for each file.
        val next = if (settings.engine == "auto") {
            if (PlayerEngineChoice.startsOnMpv("auto", state.tv, needsShaders(), isAnime(videoId))) {
                triedMpv = true
                if (engine !is MpvEngine || audioChanged) createMpv(setup) ?: createMedia3(setup) else null
            } else if (engine is MpvEngine || audioChanged) createMedia3(setup) else null
        } else if (state.tv && engine is MpvEngine) createMedia3(setup)
        else if (engine is ProcessedEngine) null
        else if (audioChanged) {
            val mpv = if (engine is MpvEngine) createMpv(setup) else null
            mpv ?: createMedia3(setup)
        } else null
        engineSetup = setup
        if (next != null) replaceEngine(next)
    }

    private fun CoroutineScope.openSource(
        videoId: String,
        url: String,
        openingUrl: String,
        startAt: Long?,
        resume: Long,
        remoteResume: Deferred<(() -> Long?)?>?,
        sameVideo: Boolean,
        attempt: Int,
        openingMeta: String,
    ) {
        state.currentUrl = openingUrl
        externalAudio.reset()
        trackTorrentStream(openingUrl)
        val openingHeaders = if (currentOffline != null) emptyMap() else headers
        val filename = currentStream?.behaviorHints?.filename
        val sourceProbe = (engine as? ExoEngine)?.prepareSource(openingUrl, openingHeaders, filename)
        pendingCastSession?.let { session ->
            pendingCastSession = null
            ticker.post { if (session.isConnected && attempt == playbackAttempt && !isFinishing && !isDestroyed) startCasting(session) }
        }
        state.seekPreviewMs = null
        state.seekPreview = if (state.settings.seekPreviews) previews else null
        // Reading frames competes with playback on low-tier devices (most older TV boxes); Seekr's sprites are fine there.
        previews.load(state.currentUrl, openingHeaders, allowLocal = state.settings.seekPreviews && app.harbor.android.perf.Perf.tier != app.harbor.android.perf.DeviceTier.LOW &&
            // Reading frames opens a second hardware decoder on the same stream; TV boxes have one or two.
            !app.harbor.android.perf.Perf.isTv)
        onlineUrl = url.takeUnless { it.startsWith("file:") || it.startsWith("content:") } ?: onlineUrl.takeIf { sameVideo }
        offlineRecovery = false
        state.hasPlayed = false
        state.sources = null
        sourcesJob?.cancel()
        sourcesJob = null
        state.sourcesLoading = false
        state.ended = false
        state.skip = null
        segments = emptyList()
        segmentsFor = ""
        state.delayBar = false
        autoSkipped.clear()
        autoSubDone = false
        userPickedSub = false
        clearAddonSubtitle()
        // Harbor's "Choose subtitles before playback": the menu opens, nothing turns on by itself.
        if (state.settings.chooseSubsBeforePlayback) {
            autoSubDone = true
            state.panel = Panel.Subtitles
            state.controlsVisible = true
        }
        setSubDelay(0)
        if (state.subChoice is SubChoice.Addon) state.subChoice = SubChoice.Off

        // Switching to another video closes the last one's session; a source fallback for the same video keeps it.
        if (!sameVideo) {
            stopScrobble()
            state.smartOffHere = false
            state.loop = AbLoop()
        }
        anime4kJob?.cancel()
        smartPacksReady = false
        smartSizeApplied = null
        state.smartPlan = null
        state.smartError = null
        state.smartShaderNames = emptyList()
        (engine as? MpvEngine)?.setShaders(emptyList())
        animeMarked = false
        if (!sameVideo) animeWatching = false
        refractLogged = false
        audioChecked = false
        userPickedAudio = false
        secondaryDone = false
        state.secondSub = null
        bufferingSince = 0L
        state.creditsAtMs = 0
        state.chapters = emptyList()
        state.measuredQuality = null
        state.videoRange = null
        state.statsRows = emptyList()
        rangeTries = 0
        loadAdvisory(videoId)
        if (state.endScreen != null) dismissEndScreen()
        state.endItems = emptyList()
        endPreparing = ""
        endPreparedFor = ""
        endEarlySince = 0
        val settings = state.settings
        state.resumedFromMs = if (startAt == null && settings.resumeNotice && resume > 30_000) resume else 0
        pendingFraction = if (startAt == null && settings.resumePlayback && resume == 0L) repository.traktFraction(videoId)?.takeIf { it in 0.02f..0.95f } else null
        state.buffering = true
        // A seek still waiting from the last video doesn't carry over.
        ticker.removeCallbacks(settleSeek)
        pendingSeekMs = -1L
        pendingSeekSentAt = 0L
        loadStartMs = resume
        launch {
            val remote = remoteResume?.await()
            sourceProbe?.join()
            // Home pressed while this was preparing: the file loads (and plays) once the player is back.
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (attempt != playbackAttempt || state.videoId != videoId || metaId != openingMeta || isFinishing || isDestroyed) return@launch
            val start = preparingSeekMs ?: remote?.invoke() ?: resume
            val kid = repository.activeKidConfig()
            if (kid != null) {
                val title = meta?.takeIf { it.id == openingMeta }
                    ?: runCatching { AddonClient.meta(repository.metaAddons(), type, openingMeta) }.getOrNull()
                val rating = title?.let { m -> runCatching {
                    app.harbor.android.data.ContentAdvisory.find(m.id, m.name, m.releaseInfo, m.type == "movie").rating
                }.getOrNull() }
                if (attempt != playbackAttempt || metaId != openingMeta || isFinishing || isDestroyed) return@launch
                if (title == null || !app.harbor.android.data.KidsFilter.isAllowed(title, kid, rating) ||
                    currentStream?.let { !app.harbor.android.data.KidsFilter.isStreamAllowed(it, kid) } == true) {
                    preparingPlayback = false
                    showError("This title is unavailable for this kids profile.")
                    return@launch
                }
            }
            if (start > 0) pendingFraction = null
            loadStartMs = start
            state.resumedFromMs = if (startAt == null && settings.resumeNotice && start > 30_000) start else 0
            loadedVideoId = videoId
            loadVideo(openingUrl, openingHeaders, start, filename, initialExternalSubs)
            preparingPlayback = false
        }
        engine.setAudioDelay(state.audioDelayMs)
        describe()
        // Debug builds only: a subtitle URL from the launch, for testing subtitles without an addon.
        val testSub = intent.getStringExtra("subtitle")?.takeIf { applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 }
        if (testSub != null) {
            val sub = app.harbor.android.data.Subtitle("test-subtitle", testSub, "eng")
            state.addonSubs = listOf(sub)
            if (intent.getBooleanExtra("autosync", false)) lifecycleScope.launch {
                kotlinx.coroutines.delay(5_000)
                if (attempt != playbackAttempt) return@launch
                selectSubtitle(SubChoice.Addon(sub))
                val ready = withTimeoutOrNull(15_000) {
                    while (attempt == playbackAttempt && state.subLoading) kotlinx.coroutines.delay(250)
                    attempt == playbackAttempt && state.subChoice == SubChoice.Addon(sub)
                }
                if (ready == true) runAutoSync(automatic = false)
            }
        } else loadAddonSubtitles(videoId)
        applyAnime4K()
    }

    /** Title, episode line, the season list and what comes next, from the metadata. */
    /** X-Ray: TMDB with a key, else Harbor's keyless sources; AniList's characters for anime. */
    private fun loadXray() {
        val current = meta ?: return
        if (!state.settings.xrayEnabled || state.xray != null) return
        state.xrayOverview = current.description
        lifecycleScope.launch {
            val imdb = metaId.substringBefore(':').takeIf { it.startsWith("tt") }
            val key = repository.tmdbKey.value
            state.xray = when {
                imdb != null -> (key?.let { runCatching { app.harbor.android.data.Tmdb.details(it, imdb, type) }.getOrNull() })
                    ?: runCatching { app.harbor.android.data.Keyless.details(current) }.getOrNull()
                else -> app.harbor.android.data.AnimeInfo.ids(metaId)?.anilist?.let { app.harbor.android.data.AnimeInfo.extra(it) }?.let { extra ->
                    app.harbor.android.data.Keyless.characters(current, extra)
                }
            }
        }
    }

    private fun describe() {
        val meta = meta ?: return
        state.title = meta.name.ifBlank { state.title }
        state.recentRelease = AdSkip.recentRelease(meta)
        val videos = meta.videos.orEmpty()
        state.isSeries = type != "movie" && videos.isNotEmpty()
        state.episodes = videos
        val current = videos.firstOrNull { it.id == state.videoId }
        state.episodeLine = current?.let { listOfNotNull(episodeCode(it), it.label.takeUnless { label -> label.equals(meta.name, true) }).joinToString("  \u00B7  ") }
        state.year = meta.year
        // Playing from the queue, the next queue item comes before the next episode (PC queue-next precedence).
        val coveredEnd = app.harbor.android.data.verifiedWatchedVideos(meta, state.videoId, currentStream?.fileIdentity)
            .maxByOrNull { it.episode ?: 0 }?.id ?: state.videoId
        state.next = if (state.isSeries && app.harbor.android.data.PlayQueue.after(queueItemId) == null) nextAfter(videos, coveredEnd) else null
        state.previous = if (state.isSeries) previousBefore(videos, state.videoId) else null
        syncMediaSession()
    }

    // ---- Progress, skip segments, sleep timer ----

    private val tick = object : Runnable {
        override fun run() {
            if (waitingForTitle || preparingPlayback) {
                ticker.postDelayed(this, 250)
                return
            }
            val duration = engine.durationMs
            val position = engine.positionMs
            // A held seek shows where it's going, not where the engine still is.
            state.positionMs = shownPosition(position)
            state.durationMs = duration
            progressLength()
            // PC lib/social/watch-presence.ts; publish actual engine state on phones/tablets only.
            if (!state.tv) {
                if (playingStub() || engine.ended) repository.profilePresence.update()
                else repository.profilePresence.update(state.title, metaId, type, state.episodeLine?.takeIf { it.isNotBlank() } ?: state.year.orEmpty(), meta?.poster,
                    paused = !engine.wantsPlay, positionMs = position, durationMs = duration)
            }
            state.bufferedMs = maxOf(engine.bufferedMs, boost.loadedMs(duration))
            syncMediaSession()
            if (duration > 0 && seekrAskedFor != state.videoId && state.settings.seekPreviews && state.settings.seekrApiKey.isNotBlank()) {
                seekrAskedFor = state.videoId
                previews.startSeekr(state.settings.seekrApiKey, metaId, type, state.videoId, duration)
            }
            // A saved place at the very end (an episode played to its credits, or Stremio's spot from
            // another device): starting there ran the last seconds and jumped to the next episode.
            if (duration > 0 && nearEndCheckedFor != state.videoId + "|" + state.currentUrl) {
                nearEndCheckedFor = state.videoId + "|" + state.currentUrl
                val start = loadStartMs
                if (start > 0 && start >= duration - maxOf(30_000L, duration * 3 / 100) && !playingStub()) {
                    seekNow(0, byUser = false)
                    state.resumedFromMs = 0
                    state.hint = "You'd reached the end, so it starts from the beginning."
                    state.hintIcon = 0
                }
            }
            endScreenTick(position, duration)
            watchAnime4KDrops()
            toolTick(position)
            // The advisory shows once per video, as soon as playback is under way.
            if (position > 300 && advisoryShownFor != state.videoId && (state.advisory.isNotEmpty() || state.advisoryRating != null)) {
                advisoryShownFor = state.videoId
                state.advisoryOpen = true
            }
            if (position > 300) askAboutAdvisory()
            pendingFraction?.let { fraction ->
                if (duration > 0) {
                    pendingFraction = null
                    val target = (duration * fraction).toLong()
                    seekNow(target, byUser = false)
                    state.resumedFromMs = target
                }
            }
            // A debrid stand-in clip (StubClip), seen as soon as its length is known: pause and offer
            // the other sources, rather than letting it run 30 s and end. Nothing below counts it.
            if (duration > 0 && playingStub()) {
                if (stubNoticeFor != state.videoId + "|" + state.currentUrl) {
                    engine.pause()
                    noticeStub()
                }
                ticker.postDelayed(this, 250)
                return
            }
            // AniList and MyAnimeList: an anime episode counts as watched at 70%, as PC; after 90 s a planned title is Watching.
            if (!animeWatching && position >= app.harbor.android.data.TrackerPolicy.ANIME_WATCHING_SEC * 1000L && state.videoId.startsWith("kitsu:")) {
                animeWatching = true
                repository.markAnimeWatching(state.videoId.split(':')[1], state.title)
            }
            if (duration > 0) scrobbleSession.progress(position * 100.0 / duration)
            // Playback that began before its length was known opens the session once it is.
            if (state.playing && duration > 0 && scrobbleSession.target == null) scrobble("start")
            if (!animeMarked && duration > 0 && position >= duration * app.harbor.android.data.TrackerPolicy.ANIME_SYNC_RATIO && state.videoId.startsWith("kitsu:")) {
                animeMarked = true
                val parts = state.videoId.split(':')
                parts.lastOrNull()?.toIntOrNull()?.takeIf { parts.size >= 3 }?.let { repository.markAnimeWatched(parts[1], it, state.title) }
            }
            // Refract: its own "Automatic watch threshold", by position (seeking past it counts).
            if (!refractLogged && duration > 0 && state.videoId.isNotEmpty()) {
                val video = episodeOnScreen()
                val parts = state.videoId.split(':')
                refractLogged = repository.refractPlayback(
                    metaId, type, state.videoId,
                    video?.season ?: parts.getOrNull(1)?.toIntOrNull()?.takeIf { parts.size >= 3 },
                    video?.episode ?: parts.getOrNull(2)?.toIntOrNull()?.takeIf { parts.size >= 3 },
                    position, duration,
                )
            }
            refreshLiveSyncLines()
            // Stremio gets your progress every 30 seconds while you watch (PC TICK_MS).
            if (state.playing && System.currentTimeMillis() - stremioSyncedAt > 30_000) syncStremio()
            // Your place is kept on this device every 10 seconds too, so a crash doesn't lose the session.
            if (state.playing && System.currentTimeMillis() - resumeCheckpointAt > 10_000) checkpointResume()
            state.hdrVideo = engine.hdrVideo
            // With Media3, Harbor draws the subtitles; mpv draws its own.
            if (!engine.drawsSubtitles) {
                val subtitleTime = ((position - state.subDelayMs) * state.subTimeScale).toLong()
                val cues = when (state.subChoice) {
                    is SubChoice.Addon -> subtitleFile?.textAt(subtitleTime)?.let { listOf(UiCue(text = it)) }.orEmpty()
                    is SubChoice.Embedded -> engine.cuesAt(subtitleTime)
                    SubChoice.Off -> emptyList()
                }
                if (cues != state.cues) state.cues = cues
            }

            if (duration > 0 && segmentsFor != state.videoId) {
                segmentsFor = state.videoId
                val forVideo = state.videoId
                val forSource = currentSource
                lifecycleScope.launch {
                    val found = SkipSegments.find(forVideo, duration)
                    // Harbor's injected ad skip: ads the community marked in this exact source.
                    val ads = if (state.settings.adSkipEnabled) AdSkip.segments(AdSkip.contentKey(forVideo), forSource) else emptyList()
                    if (state.videoId == forVideo) {
                        segments = found + ads
                        state.adSegments = ads
                        state.creditsAtMs = found.firstOrNull { it.kind == SkipSegment.Kind.Outro }?.startMs ?: 0
                    }
                }
            }
            val active = segments.firstOrNull { position >= it.startMs && position < it.endMs - SkipPillProgress.END_GUARD_MS }
                ?.takeUnless { playingStub() }
            state.skip = active
            val settings = state.settings
            val autoSkip = when (active?.kind) {
                SkipSegment.Kind.Intro -> prefs.autoSkipIntro
                SkipSegment.Kind.Recap -> settings.autoSkipRecap
                SkipSegment.Kind.Outro -> settings.autoSkipOutro
                SkipSegment.Kind.Ad -> settings.autoSkipAd
                null -> false
            }
            if (active != null && autoSkip && active !in autoSkipped && !room.following) {
                autoSkipped += active
                if (settings.autoPlayNextEpisode && SkipPillProgress.outroLeadsToNext(active, duration, state.next != null)) playNext()
                else seekNow(active.endMs)
                state.hint = when (active.kind) {
                    SkipSegment.Kind.Outro -> "Skipped the credits"
                    SkipSegment.Kind.Ad -> "Skipped an injected ad"
                    else -> "Skipped ${active.kind.name.lowercase()}"
                }
                state.hintIcon = 0
            }

            // What this connection carries, measured while you watch, for the next source list (StreamFit).
            val now = System.currentTimeMillis()
            // What actually arrives while the player is fetching, over 5-second stretches; the best this session.
            // (Media3's own meter reads well under the real speed on TV boxes.)
            // Read only at the start and end of each stretch: on old Android every reading is a call into
            // the system process, too much to make four times a second on a TV box.
            // A torrent comes through Harbor itself, as fast as its peers: that says nothing of the connection.
            if (engine.loading && state.castingTo == null && !boost.active && !state.currentUrl.startsWith("http://127.0.0.1")) {
                if (rxFrom == 0L) { rxFrom = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid()); rxSince = now }
                else if (now - rxSince >= 5_000) {
                    val bytes = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
                    if (bytes > rxFrom) bestBandwidth = maxOf(bestBandwidth, (bytes - rxFrom) * 8_000 / (now - rxSince))
                    rxFrom = bytes; rxSince = now
                }
            } else rxFrom = 0L
            if (state.hasPlayed && bestBandwidth > 0 && now - fitSavedAt > 30_000) {
                fitSavedAt = now
                app.harbor.android.data.StreamFit.remember(bestBandwidth)
            }
            // The connection itself went away: say that, and don't count it against the source.
            val offline = state.buffering && engine.waitingForConnection
            if (offline && !toldOffline) { state.hint = app.harbor.android.ui.OFFLINE_TITLE; state.hintIcon = 0 }
            toldOffline = offline
            if (offline && bufferingSince > 0) bufferingSince = now
            if (offline && openedAt > 0) openedAt = now
            // A source too heavy for the connection stalls again and again: that is the connection's real limit.
            if (!offline && state.buffering && state.hasPlayed && (rebuffers >= 3 || bufferingSince in 1 until now - 6_000) && slowToldFor != currentStreamKey) {
                slowToldFor = currentStreamKey
                app.harbor.android.data.StreamFit.remember(bestBandwidth, stalled = true)
            }
            if (state.buffering && !state.ended && state.error == null && state.castingTo == null) {
                if (bufferingSince == 0L) bufferingSince = now
            } else bufferingSince = 0L
            watchStart(now)

            maybeAutomaticSubtitleSync()
            prepareNextDownload()
            val sleepAt = state.sleepAt
            if (sleepAt != null && sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                engine.pause()
                state.sleepAt = null
                state.controlsVisible = true
                state.hint = "Sleep timer: paused"
            }
            ticker.postDelayed(this, 250)
        }
    }

    // ---- EngineListener ----

    override fun onPlayingChanged(playing: Boolean) {
        if (preparingPlayback) return
        // A file that was loading when you paused, or when the player went to the background, doesn't start by itself.
        if (playing && (pauseRequestedWhilePreparing || (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !isInPictureInPictureMode && state.castingTo == null))) {
            pauseRequestedWhilePreparing = false
            engine.pause()
            return
        }
        state.playing = playing
        if (playing) holdAudioFocus()
        // Playing means whatever error was showing no longer applies.
        if (playing) {
            if (obsoleteOffline.isNotEmpty()) {
                val obsolete = obsoleteOffline.toList()
                obsoleteOffline.clear()
                val previewsReady = CompletableDeferred<Unit>()
                previews.afterLocalReads { previewsReady.complete(Unit) }
                releaseDownloads(releasingEngines.toList() + previewsReady, obsolete)
            }
            state.error = null
            state.hasPlayed = true
            // Replayed from the end: it isn't over any more, and a queued "next" mustn't take you away.
            state.ended = false
        }
        // Trackers hear the state it settles on, not every tap of a quick play/pause run.
        scrobbleHandler.removeCallbacks(scrobbleSettled)
        scrobblePending = true
        scrobbleHandler.postDelayed(scrobbleSettled, 1_000)
        updatePipParams()
        syncMediaSession()
    }

    override fun onBufferingChanged(buffering: Boolean) {
        // Stalls once playback is under way (not the first load, not a seek's), for the too-heavy notice.
        if (buffering && !state.buffering && state.hasPlayed && System.currentTimeMillis() - lastSeekAt > 3_000) rebuffers++
        state.buffering = buffering
        syncMediaSession()
    }

    override fun onEnded() {
        if (preparingPlayback) return
        // A stand-in clip ended: not watched, no next episode; pick a real source instead.
        if (playingStub()) {
            state.controlsVisible = true
            noticeStub()
            return
        }
        heldForSync = false
        cancelAutoSync()
        state.ended = true
        syncMediaSession()
        // The finish reaches Stremio as "watched".
        syncStremio()
        endScrobble()
        // Harbor's "Delete after I finish watching", for a downloaded file.
        val watched = currentOffline?.item
        if (state.settings.deleteAfterWatching && watched != null) {
            repository.appScope.launch(Dispatchers.IO) { Downloads.remove(applicationContext, watched) }
        }
        state.controlsVisible = state.endScreen == null
        // The host opens what comes next, for everyone.
        if (room.following) return
        val queuedNext = app.harbor.android.data.PlayQueue.after(queueItemId)
        queueItemId?.let { app.harbor.android.data.PlayQueue.archive(it, "completed") }
        queueItemId = null
        if (state.sleepAt == -1L) {
            state.sleepAt = null
            return
        }
        // Played from the queue: the next queue item starts (PC use-queue-advance).
        queuedNext?.let { next ->
            state.hint = "Next in queue: ${next.meta.name}"
            state.hintIcon = 0
            ticker.postDelayed({
                if (!isFinishing && state.ended) {
                    app.harbor.android.data.PlayQueue.pendingStart.value = next
                    // Harbor comes forward (from picture-in-picture too), where the next item opens.
                    startActivity(Intent(this, app.harbor.android.HarborActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                    finish()
                }
            }, 1_500)
            return
        }
        if (state.next == null || !state.settings.autoPlayNextEpisode || state.endScreen != null) return
        autoAdvanced++
        val limit = prefs.stillWatchingAfter
        if (limit > 0 && autoAdvanced >= limit) state.stillWatching = true else playNext()
    }

    override fun onError(message: String) {
        if (preparingSource || fallbackPending || nextSourceJob?.isActive == true) return
        if ((engine as? ExoEngine)?.cantPlay == true) unplayable = true
        if (recoverPaired(message)) return
        // Slow-swarm reopen (PC commits f63fb0316 / d1e258c08 / a64cdf7ea): keep reopening a
        // manually picked local P2P torrent after startup timeouts while THAT selected file keeps
        // gaining bytes, within a 120s budget; other files in the same torrent don't count.
        val torrentRef = activeTorrentRef
        if (torrentRef != null && !state.hasPlayed) {
            if (p2pReopening) return
            p2pReopening = true
            val attempt = playbackAttempt
            val reopenUrl = state.currentUrl
            val reopenHeaders = headers
            val reopenStart = loadStartMs
            val reopenFilename = currentStream?.behaviorHints?.filename
            lifecycleScope.launch {
                try {
                    val stats = app.harbor.android.data.TorrentEngine.stats(torrentRef.infoHash, torrentRef.fileIdx)
                    if (attempt != playbackAttempt || isFinishing || isDestroyed) return@launch
                    if (slowSwarmReopen.shouldReopen(fileProgressBytes = stats?.streamProgress ?: 0L, engineFailure = stats == null)) {
                        state.p2pStats = stats
                        state.error = null
                        state.buffering = true
                        loadVideo(reopenUrl, reopenHeaders, reopenStart, reopenFilename)
                    } else {
                        handleErrorAfterP2pCheck(message)
                    }
                } finally {
                    p2pReopening = false
                }
            }
            return
        }
        handleErrorAfterP2pCheck(message)
    }

    private fun handleErrorAfterP2pCheck(message: String) {
        // A file Media3 can't decode (4:4:4 or 10-bit anime, rare codecs) goes to mpv in place, on phones
        // as on TVs: before, choosing Media3 on a phone just showed "This source didn't play".
        val switchAllowed = state.settings.switchEngineOnError
        if (switchAllowed && !triedMpv && (engine as? ExoEngine)?.cantPlay == true) {
            triedMpv = true
            triedMedia3 = true
            fallbackPending = true
            val failedEngine = engine
            val attempt = playbackAttempt
            // Posted: this call comes from inside the Media3 player that's about to be released.
            ticker.post {
                // A source selection, retry or close can overtake this queued callback.
                if (!isDestroyed && !isFinishing && attempt == playbackAttempt && engine === failedEngine) {
                    switchToMpv(message)
                }
            }
            return
        }
        // mpv couldn't play it: Android's own decoders get one try, at the same place.
        if (switchAllowed && !triedMedia3 && engine is MpvEngine) {
            triedMedia3 = true
            triedMpv = true
            fallbackPending = true
            val failedEngine = engine
            val attempt = playbackAttempt
            ticker.post {
                if (!isDestroyed && !isFinishing && attempt == playbackAttempt && engine === failedEngine) {
                    fallbackPending = false
                    switchToMedia3()
                }
            }
            return
        }
        if (state.currentUrl.startsWith("file:") && currentStream?.fileIdentity != null) {
            if (!offlineRecovery) { offlineRecovery = true; recoverExactFile() } else showError(message)
            return
        }
        if (state.currentUrl.startsWith("file:") && !offlineRecovery) {
            offlineRecovery = true
            currentOffline?.item?.let { item ->
                repository.appScope.launch(Dispatchers.IO) { runCatching { Downloads.markUnplayable(applicationContext, item) } }
            }
            val attempt = playbackAttempt
            val position = engine.positionMs.takeIf { it > 0 } ?: loadStartMs
            lifecycleScope.launch {
                val ready = onlineUrl?.let { Ready(currentStream ?: app.harbor.android.data.Stream(url = it), it, currentAddonId) }
                    ?: runCatching { Playback.best(rankedHere(state.videoId), repository.debrid.value, accounts = repository.debridAccounts(), settings = state.settings) }.getOrNull()
                if (attempt != playbackAttempt || isFinishing || isDestroyed) return@launch
                if (ready == null) { showError("The saved file couldn't play and no streaming source is available."); return@launch }
                switchTo(state.videoId, ready, position)
            }
            return
        }
        sourceFailed()
    }

    private fun newSource(auto: Boolean, attempt: Int, again: Boolean = false) {
        autoPicked = auto
        sourceAttempt = attempt
        reopened = again
        unplayable = false
        state.sourceTry = if (attempt > 0) attempt + 1 else 0
    }

    /** Neither player could go on with this source. */
    private fun sourceFailed() {
        val status = (engine as? ExoEngine)?.httpStatus ?: 0
        val place = engine.positionMs.takeIf { it > 0 } ?: loadStartMs.takeIf { it > 0 }
        if (state.hasPlayed && !unplayable && (place ?: 0) > SourceRetry.PLAYED_MS) {
            if (status > 0) markDead(status)
            tellFailure(status, brokeOff = true)
            return
        }
        if (reopen(place, status)) return
        markDead(status)
        if (autoPicked) nextSource(place) else tellFailure(status)
    }

    private fun tellFailure(status: Int = 0, brokeOff: Boolean = false, exhausted: Boolean = false) {
        val message = SourceRetry.describe(status, brokeOff, exhausted, opened = unplayable)
        showError(message.detail, message.title)
    }

    /** Without a network every source fails, so that says nothing about this one. */
    private fun markDead(status: Int = 0, stub: Boolean = false) {
        if (getSystemService(android.net.ConnectivityManager::class.java).activeNetwork != null) currentStream?.let {
            DeadSources.mark(it, status, stub)
            if (metaId.startsWith("plugin:")) app.harbor.android.data.plugins.PluginServers.fail(it)
        }
    }

    /** Once per source: a fresh link for the same file from your debrid service, or the same address again. */
    private fun reopen(place: Long?, status: Int): Boolean {
        val stream = currentStream ?: return false
        if (reopened || unplayable || activeTorrentRef != null) return false
        val renew = stream.fileIdentity != null
        // Both players had this address already, or its provider no longer has the file.
        if (!renew && (triedMpv && triedMedia3 || SourceRetry.gone(status))) return false
        reopened = true
        val attempt = playbackAttempt
        val videoId = state.videoId
        state.error = null
        state.buffering = true
        nextSourceJob = lifecycleScope.launch {
            val ready = if (!renew) null else try {
                Playback.retryExact(stream, repository.debrid.value, currentAddonId, repository.debridAccounts())
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (attempt != playbackAttempt || currentStream !== stream || isFinishing || isDestroyed) return@launch
            nextSourceJob = null
            when {
                ready != null -> switchTo(videoId, ready.copy(auto = autoPicked), place, sourceAttempt, again = true)
                renew -> { markDead(status); if (autoPicked) nextSource(place) else tellFailure(status) }
                else -> {
                    // The same address: it doesn't get all of its time to start over again.
                    val since = openedAt
                    begin(videoId, state.currentUrl, place)
                    openedAt = since
                }
            }
        }
        return true
    }

    /** A source that hasn't started: autoplay's pick makes way in time, your own says so in the end. */
    private fun watchStart(now: Long) {
        if (openedAt == 0L || state.hasPlayed || state.error != null || state.ended || state.castingTo != null || preparingPlayback || preparingSource ||
            engine.durationMs > 0 || engine is ProcessedEngine || nextSourceJob?.isActive == true || exactRecoveryJob?.isActive == true || p2pReopening ||
            state.panel == Panel.Sources || (engine as? ExoEngine)?.wantsPlay == false || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
            !state.currentUrl.startsWith("http") || app.harbor.android.data.TorrentEngine.isPairedUrl(state.currentUrl)
        ) return
        val moving = state.p2pStats?.let { it.downloadSpeed > 0 || it.unchoked > 0 } == true
        when (SourceRetry.step(now - openedAt, autoPicked, sourceAttempt, state.settings.autoNextStreamOnStall, state.settings.stallSec, activeTorrentRef != null, moving)) {
            SourceRetry.Step.Wait -> Unit
            SourceRetry.Step.Next -> { markDead(); nextSource(loadStartMs.takeIf { it > 0 }) }
            // It may still come: playback that starts takes this page away.
            SourceRetry.Step.Tell -> tellFailure()
        }
    }

    /** Autoplay goes on with the source after this one, from the same place (PC's openNextSource). */
    private fun nextSource(place: Long?, cachedFirst: Boolean = false) {
        if (nextSourceJob?.isActive == true) return
        if (sourceAttempt >= SourceRetry.MAX_ATTEMPTS) { tellFailure(exhausted = true); return }
        val attempt = playbackAttempt
        val videoId = state.videoId
        engine.pause()
        state.hasPlayed = false
        state.error = null
        state.buffering = true
        state.sourceTry = sourceAttempt + 2
        nextSourceJob = lifecycleScope.launch {
            val ready = try {
                val candidates = (state.sources ?: pluginLinks(videoId) ?: rankedHere(videoId).also { if (attempt == playbackAttempt) state.sources = it })
                    .filterNot { DeadSources.has(it.stream) }
                    .let { list -> app.harbor.android.data.StreamFit.comfortableFirst(list) { it.stream } }
                    .let { list -> if (metaId.startsWith("plugin:")) app.harbor.android.data.plugins.PluginServers.inOrder(list, null) { it.stream } else list }
                    .let { list -> if (cachedFirst) list.sortedByDescending { Ranking.traits(it.stream).cached } else list }
                Playback.best(candidates, repository.debrid.value, accounts = repository.debridAccounts(), videoId = videoId, settings = state.settings)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (attempt != playbackAttempt || isFinishing || isDestroyed) return@launch
            nextSourceJob = null
            if (ready == null) { tellFailure(exhausted = true); return@launch }
            val sources = state.sources
            switchTo(videoId, ready, place, sourceAttempt + 1)
            state.sources = sources
        }
    }

    private fun showError(message: String, title: String? = null) {
        state.errorTitle = title
        state.error = message
        state.buffering = false
        syncMediaSession()
        // A source that never started isn't "the one that worked": it shouldn't auto-play next time.
        if (!state.hasPlayed) {
            val addon = currentAddonId
            val key = currentStreamKey
            if (addon != null && key != null) repository.forgetStream(metaId, addon, key)
        }
    }

    /** Hands the current video to mpv, at the same position, in place of Media3. */
    private fun switchToMpv(error: String? = null) {
        val attempt = playbackAttempt
        val previous = engine
        fallbackPending = error != null
        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            val mpv = createMpv()
            if (attempt != playbackAttempt || engine !== previous || isFinishing || isDestroyed) {
                mpv?.release()
                return@launch
            }
            fallbackPending = false
            if (mpv == null) {
                error?.let(::showError)
                return@launch
            }
            // Media3 may fail before its first seek. Keep the explicitly requested position too.
            val at = engine.positionMs.takeIf { it > 0 } ?: loadStartMs
            mpvSwitchJob = null
            replaceEngine(mpv)
            begin(state.videoId, state.currentUrl, at, keepEngine = true)
            updateAnime4KButton()
        }
        mpvSwitchJob = job
        job.start()
    }

    /** Hands the current video to Media3, at the same position, in place of mpv. */
    private fun switchToMedia3() {
        val at = engine.positionMs.takeIf { it > 0 } ?: loadStartMs
        replaceEngine(createMedia3())
        begin(state.videoId, state.currentUrl, at, keepEngine = true)
        updateAnime4KButton()
    }

    private fun replaceEngine(next: Engine) {
        anime4kJob?.cancel()
        state.anime4kLoading = false
        state.smartPlan = null
        state.smartError = null
        state.smartShaderNames = emptyList()
        smartSizeApplied = null
        val old = engine
        old.listener = null
        playerRoot.removeView(old.view)
        releasingEngines.removeAll { it.isCompleted }
        val released = CompletableDeferred<Unit>()
        releasingEngines += released
        old.release { released.complete(Unit) }
        engine = next
        next.listener = this
        state.engineName = next.name
        state.pictureDials = next.supportsPicture
        if (next.name != "mpv") dropAudioFocus()
        state.cues = emptyList()
        state.audioTracks = emptyList()
        state.embeddedSubs = emptyList()
        // Index 0: under the controls.
        playerRoot.addView(next.view, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        next.setSpeed(state.speed)
        next.setFit(state.fit)
        next.setVolume(if (state.muted) 0f else volumeLevel.coerceAtLeast(1f))
        next.applySubtitleStyle(prefs, state.settings, subtitleLift)
    }

    override fun onVideoSizeChanged() = updatePipParams()

    override fun onChaptersChanged() {
        state.chapters = engine.chapters()
        if (state.chapters.isEmpty() && state.panel == Panel.Chapters) state.panel = null
    }

    private var advisoryShownFor = ""
    private var advisoryAsked = false

    /** PC's "Show content ratings?", the first time something plays; once shown, never again. */
    private fun askAboutAdvisory() {
        if (advisoryAsked || state.tv || state.advisoryFor == null || state.inPip) return
        advisoryAsked = true
        val seen = getSharedPreferences("harbor-nudges", MODE_PRIVATE)
        if (seen.getBoolean(ADVISORY_QUESTION, false)) return
        if (repository.settings.value.contentAdvisoryToast) seen.edit().putBoolean(ADVISORY_QUESTION, true).apply()
        else state.advisoryAsk = true
    }

    /** Harbor's content advisory: the parental guide for this title, unless you ignored it. */
    private fun loadAdvisory(videoId: String) {
        state.advisory = emptyList()
        state.advisoryRating = null
        state.advisoryOpen = false
        val imdb = Regex("""tt\d+""").find(metaId)?.value ?: Regex("""tt\d+""").find(videoId)?.value
        state.advisoryFor = imdb
        val settings = repository.settings.value
        if (!settings.contentAdvisoryToast || imdb == null || imdb in settings.contentAdvisoryIgnored) return
        lifecycleScope.launch {
            val guide = app.harbor.android.data.ContentAdvisory.playing(imdb, meta?.name, meta?.year, type == "movie")
            if (state.videoId != videoId) return@launch
            state.advisory = guide.categories.map { Advisory(it.first, it.second) }
            state.advisoryRating = guide.rating
        }
    }

    override fun onTracksChanged() {
        val audio = engine.audioTracks()
        val text = engine.textTracks()
        // Automatic: styled (ASS/SSA) subtitles you're watching go to mpv in place, which draws them as made.
        // Only a selected track counts: a film that merely carries one among twenty others stays on Media3.
        // On a TV they stay here, drawn plainly: smooth playback matters more.
        if (state.settings.engine == "auto" && engine is ExoEngine && !triedMpv && !fallbackPending &&
            PlayerEngineChoice.movesForStyled(state.tv, text.filter { it.selected }.map { it.codec })
        ) {
            carriedStyled = styled(text).indexOfFirst { it.selected }
            carriedAudio = if (userPickedAudio) audio.indexOfFirst { it.selected } else null
            triedMpv = true
            triedMedia3 = true
            val from = engine
            val attempt = playbackAttempt
            ticker.post { if (!isDestroyed && !isFinishing && attempt == playbackAttempt && engine === from) switchToMpv() }
            return
        }
        // A single track is listed too, so you can see what's playing (TV shows its Audio button only for a choice).
        state.audioTracks = TrackNames.rows(audio)
        // Addon subtitles mpv loaded show under "From your addons", not "In the video".
        state.embeddedSubs = text.filterNot { it.external }.map { TrackOption(it.key, it.label, it.detail, it.selected, it.language) }
        if (engine is MpvEngine) restoreCarried(audio, text)
        avoidCommentary(audio)
        updateAutoSyncAudio(engine.audioTracks())
        pickSecondary(text)
        if (state.subChoice !is SubChoice.Addon) {
            state.subChoice = text.firstOrNull { it.selected && !it.external }?.let { SubChoice.Embedded(it.key) } ?: SubChoice.Off
        }
        maybeAutoSelectAddon(text)
    }

    private fun styled(text: List<EngineTrack>) = text.filter { !it.external && PlayerEngineChoice.styledSubtitles(listOf(it.codec)) }

    /** After the move to mpv for a styled subtitle: the same subtitle and audio, once mpv has read the file. */
    private fun restoreCarried(audio: List<EngineTrack>, text: List<EngineTrack>) {
        val sub = styled(text).getOrNull(carriedStyled ?: return) ?: return
        carriedStyled = null
        autoSubDone = true
        applySubtitle(SubChoice.Embedded(sub.key), remember = false)
        carriedAudio?.let(audio::getOrNull)?.let {
            userPickedAudio = true
            audioChecked = true
            engine.selectAudio(it.key)
        }
        carriedAudio = null
    }

    // ---- Tracks ----

    /**
     * An engine can pick a commentary track when it is the only one tagged with the
     * device language. Once per video, swap it for the main track if there is one.
     */
    private fun avoidCommentary(audio: List<EngineTrack>) {
        if (audioChecked || audio.isEmpty()) return
        if (userPickedAudio) return
        val choices = app.harbor.android.data.AudioChoices
        val remembered = if (state.settings.rememberAudioTracks) choices.match(choices.get(this, audioScope, metaId), audio) else null
        if (remembered != null) {
            audioChecked = true
            if (!remembered.selected) engine.selectAudio(remembered.key)
            return
        }
        val wantedLanguages = choices.languages(state.settings.audioLanguages, originalAudio,
            metaId.startsWith("kitsu:") || metaId.startsWith("mal:") || metaId.startsWith("anilist:") || meta?.genres?.any { it.equals("anime", true) } == true,
            Locale.getDefault().language)
        val preferred = choices.preferred(audio.filter { !it.commentary && !skipped(it.label, it.detail) }, wantedLanguages)
        if (preferred != null) {
            audioChecked = true
            if (!preferred.selected) engine.selectAudio(preferred.key)
            return
        }
        audioChecked = true
        val selected = audio.firstOrNull { it.selected } ?: return
        if (!selected.commentary && !skipped(selected.label, selected.detail)) return
        // The first allowed track in a wanted language, else any allowed one.
        val allowed = audio.filter { !it.commentary && !skipped(it.label, it.detail) }
        val wanted = state.settings.audioLanguages.ifEmpty { listOf(Locale.getDefault().language) }
        (wanted.firstNotNullOfOrNull { lang -> allowed.firstOrNull { sameLanguage(it.language, lang) } } ?: allowed.firstOrNull())
            ?.let { engine.selectAudio(it.key) }
    }

    override fun selectAudio(key: String) {
        clearAppliedAutoSync()
        cancelAutoSync()
        selectedSyncAudio = null
        checkedAutoSync = null
        userPickedAudio = true
        if (state.settings.rememberAudioTracks) engine.audioTracks().firstOrNull { it.key == key }?.let {
            app.harbor.android.data.AudioChoices.save(this, audioScope, metaId, it)
        }
        engine.selectAudio(key)
        state.panel = null
    }

    override fun cycleAudio() {
        val tracks = engine.audioTracks()
        val next = TrackControls.nextAudio(tracks) ?: return
        selectAudio(next.key)
        state.hint = app.harbor.android.i18n.I18n.tr("Audio: {name}").replace("{name}", next.title?.takeIf { it.isNotBlank() } ?: next.label)
        state.hintIcon = 0
    }

    override fun externalAudio(action: ExternalAudioAction) = externalAudio.dispatch(action)

    override fun stepSubtitleSize(direction: Int) {
        val size = TrackControls.subtitleSize(prefs.subScale * BASE_PX, direction)
        updatePrefs { it.copy(subScale = size / BASE_PX) }
        state.hint = app.harbor.android.i18n.I18n.tr("Subtitle size: {size}").replace("{size}", size.toInt().toString())
        state.hintIcon = 0
    }

    override fun selectSubtitle(choice: SubChoice) = applySubtitle(choice, remember = true)

    /** `remember`: you chose it, so this title keeps it (Harbor PC's per-show subtitle); Harbor's own picks don't. */
    private fun applySubtitle(choice: SubChoice, remember: Boolean) {
        if (choice is SubChoice.Addon && state.subChoice == choice && (state.subLoading || subtitleFile != null)) {
            if (remember) userPickedSub = true
            state.panel = null
            return
        }
        if (state.subChoice != choice) clearAppliedAutoSync()
        cancelAutoSync()
        syncTarget = null
        checkedAutoSync = null
        if (remember) userPickedSub = true
        when (choice) {
            SubChoice.Off -> {
                engine.selectText(null)
                clearAddonSubtitle()
                if (remember) app.harbor.android.data.TitleSubs.setOff(metaId)
            }
            is SubChoice.Embedded -> {
                clearAddonSubtitle()
                // One track can't be both lines.
                if (state.secondSub == choice.key) setSecondSubtitle(null)
                engine.selectText(choice.key)
                engine.textTracks().firstOrNull { it.key == choice.key }?.language
                    ?.let { lang -> if (remember) app.harbor.android.data.TitleSubs.setLang(metaId, lang) }
            }
            is SubChoice.Addon -> {
                state.subLoading = true
                if (!engine.drawsSubtitles) {
                    // Media3: Harbor loads and draws addon subtitles itself.
                    engine.selectText(null)
                    loadAddonSubtitle(choice)
                } else {
                    // mpv draws it, from a UTF-8 copy Harbor decodes first. mpv guesses a file's text
                    // encoding, and legacy files (Arabic in Windows-1256, Cyrillic, Greek…) came out as
                    // "?" diamonds or "ÇáÔÞÑ". The same text gives live sync its list of every line.
                    subtitleJob?.cancel()
                    subtitleFile = null
                    val attempt = playbackAttempt
                    subtitleJob = lifecycleScope.launch {
                        val load = coroutineContext[Job]
                        val subtitle = choice.subtitle
                        val (season, episode) = seasonEpisode()
                        val fetched = withTimeoutOrNull(25_000) {
                            try {
                                SubtitleFile.fetch(subtitle.url, subtitle.lang, subtitle.searchSeason ?: season, subtitle.searchEpisode ?: episode)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (load?.isCancelled == true || attempt != playbackAttempt || state.subChoice != choice) return@launch
                        val text = fetched?.text
                        subtitleFile = text?.let {
                            kotlinx.coroutines.withContext(Net.parseDispatcher) { runCatching { SubtitleFile.parse(it) }.getOrNull() }
                        }?.takeUnless { it.isEmpty }
                        val source = when {
                            // Text of any format: a UTF-8 copy mpv reads (rare formats converted to SRT).
                            text != null -> runCatching { utf8SubtitleCopy(SubtitleFile.forMpv(text), subtitle.url) }.getOrNull()
                            // Pictures (PGS) unpacked from a .gz or .zip: the file itself.
                            fetched?.image != null && fetched.name != null -> runCatching { imageSubtitleCopy(fetched.image, fetched.name, subtitle.url) }.getOrNull()
                            else -> null
                        } ?: subtitle.url // Couldn't fetch it here, or a plain picture file: mpv opens the address itself.
                        if (load?.isCancelled == true || attempt != playbackAttempt || state.subChoice != choice) return@launch
                        engine.addExternalSubtitle(source, subtitle.lang, languageName(subtitle.lang)) { ok ->
                            runOnUiThread {
                                if (load?.isCancelled == true || attempt != playbackAttempt || state.subChoice != choice) return@runOnUiThread
                                state.subLoading = false
                                if (!ok) {
                                    state.hint = "That subtitle didn't load"
                                    state.hintIcon = 0
                                    state.subChoice = SubChoice.Off
                                }
                            }
                        }
                    }
                }
                if (remember) app.harbor.android.data.TitleSubs.setLang(metaId, choice.subtitle.lang)
            }
        }
        state.subChoice = choice
        state.panel = null
    }

    /** This episode's season and number from the video id (tt…:1:2), for picking it from a season pack. */
    /**
     * A subtitle whose name says it's for another episode ("MobLand S01E01.srt" offered for episode 2,
     * as addons sometimes do): never picked by itself. You can still choose it from the menu.
     */
    private fun otherEpisode(sub: app.harbor.android.data.Subtitle): Boolean {
        val (season, episode) = seasonEpisode()
        if (season == null || episode == null) return false
        val name = listOfNotNull(sub.label, sub.release, sub.id).joinToString(" ")
        return SubtitleEpisode.names(name, season, episode) == false
    }

    private fun seasonEpisode(): Pair<Int?, Int?> {
        val parts = state.videoId.split(':')
        return parts.getOrNull(parts.size - 2)?.toIntOrNull()?.takeIf { parts.size >= 3 } to parts.lastOrNull()?.toIntOrNull()?.takeIf { parts.size >= 3 }
    }

    /** A picture subtitle taken out of an archive, saved under its own extension for mpv. */
    private suspend fun imageSubtitleCopy(bytes: ByteArray, name: String, url: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val dir = java.io.File(cacheDir, "subtitles-utf8").apply { mkdirs() }
        val ext = name.substringAfterLast('.', "sup").lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "sup" }
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val file = java.io.File(dir, digest.joinToString("") { "%02x".format(it) } + "." + ext)
        file.writeBytes(bytes)
        file.absolutePath
    }

    /** The decoded subtitle as a UTF-8 file for mpv, named by its address; the newest 30 are kept. */
    private suspend fun utf8SubtitleCopy(text: String, url: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val dir = java.io.File(cacheDir, "subtitles-utf8").apply { mkdirs() }
        val head = text.trimStart('\uFEFF', ' ', '\n', '\r')
        val ext = when {
            text.contains("[Script Info]", ignoreCase = true) -> "ass"
            head.startsWith("WEBVTT") -> "vtt"
            else -> "srt"
        }
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val file = java.io.File(dir, digest.joinToString("") { "%02x".format(it) } + "." + ext)
        file.writeText(text, Charsets.UTF_8)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
        file.absolutePath
    }

    private fun clearAddonSubtitle() {
        subtitleJob?.cancel()
        subtitleFile = null
        state.cues = emptyList()
        state.subLoading = false
        if (engine.drawsSubtitles) engine.removeExternalSubtitles()
    }

    private fun loadAddonSubtitle(choice: SubChoice.Addon) {
        clearAddonSubtitle()
        state.subLoading = true
        val attempt = playbackAttempt
        subtitleJob = lifecycleScope.launch {
            val (season, episode) = seasonEpisode()
            val file = withTimeoutOrNull(25_000) {
                try {
                    kotlinx.coroutines.withContext(Net.parseDispatcher) {
                        SubtitleFile.load(choice.subtitle.url, choice.subtitle.lang, choice.subtitle.searchSeason ?: season, choice.subtitle.searchEpisode ?: episode)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            // Another subtitle was chosen meanwhile (which cancels this load): leave it be.
            if (coroutineContext[Job]?.isCancelled == true || attempt != playbackAttempt || state.subChoice != choice) return@launch
            state.subLoading = false
            if (file == null || file.isEmpty) {
                state.hint = "That subtitle didn't load"
                state.hintIcon = 0
                state.subChoice = SubChoice.Off
            } else subtitleFile = file
        }
    }

    private fun subLanguages() = (listOf(prefs.subLanguage) + state.settings.subtitleFallbacks + state.settings.secondarySubLanguage).filter { it.isNotEmpty() }
    private fun playingSeason() = state.videoId.split(':').getOrNull(1)?.toIntOrNull()
    private fun playingEpisode() = state.videoId.split(':').getOrNull(2)?.toIntOrNull()

    /**
     * Keeps everything found and lists Harbor PC's pick of it (SubtitlePicker): up to 15 per language
     * shared across sources, the closest to the playing file first. The subtitle that's on and ones you
     * added by hand stay listed.
     */
    private fun showSubs(found: List<app.harbor.android.data.Subtitle>) {
        val all = found.distinctBy { it.url }
        val video = videoRelease()
        val picked = SubtitlePicker.pick(all, subLanguages(), video, playingSeason(), playingEpisode())
        val allUrls = all.map { it.url }.toSet()
        val on = (state.subChoice as? SubChoice.Addon)?.subtitle
        val keep = state.addonSubs.orEmpty().filter { it.url !in allUrls } + listOfNotNull(on?.takeIf { s -> picked.none { it.url == s.url } })
        state.allAddonSubs = all
        state.subLanguages = subLanguages()
        state.videoRelease = video
        val tags = SubtitlePicker.tags(video)
        state.matchingSubs = picked.filter { SubtitlePicker.match(it, tags, playingSeason(), playingEpisode()).confidence == SubtitlePicker.Confidence.High }
            .mapTo(HashSet()) { it.url }
        // A CloudStream stream's own subtitles first: they're timed to exactly this video.
        val own = pluginSubtitles(state.videoId).map { it.url }.toSet()
        state.addonSubs = (picked + keep).distinctBy { it.url }.sortedByDescending { it.url in own }
    }

    private fun loadAddonSubtitles(videoId: String) {
        state.addonSubs = null
        state.allAddonSubs = emptyList()
        state.subLanguages = subLanguages()
        state.videoRelease = videoRelease()
        if (!state.settings.subtitleAddons) {
            // Subtitle add-ons off: a plugin's own subtitles still come with its links.
            val pluginSubs = pluginSubtitles(videoId)
            state.subSearching = false
            if (pluginSubs.isEmpty()) { state.addonSubs = emptyList(); return }
            showSubs(pluginSubs)
            maybeAutoSelectAddon(engine.textTracks())
            return
        }
        state.subSearching = true
        lifecycleScope.launch {
            val hints = app.harbor.android.data.SubtitleHints.of(currentStream)
            val source = currentStream
            val computed = async { if (hints.hash == null) fileHash(hints.size) else null }
            val subs = withTimeoutOrNull(16_000) { AddonClient.subtitles(repository.addons.value, type, videoId, hints, subLanguages()) }.orEmpty() + pluginSubtitles(videoId)
            if (state.videoId != videoId) { computed.cancel(); return@launch }
            showSubs(subs)
            maybeAutoSelectAddon(engine.textTracks())
            // The source didn't say the file's hash: once Harbor has worked it out, the addons are asked for that file's own.
            launch {
                val file = computed.await() ?: return@launch
                val own = withTimeoutOrNull(16_000) { AddonClient.subtitles(repository.addons.value, type, videoId, file, plainToo = false) }.orEmpty()
                if (state.videoId != videoId || currentStream !== source) return@launch
                val known = state.allAddonSubs.map { it.url }.toSet()
                if (own.any { it.url !in known }) {
                    showSubs(state.allAddonSubs + own)
                    if (!userPickedSub && !showingWantedLanguage() && state.subChoice == SubChoice.Off) { autoSubDone = false; maybeAutoSelectAddon(engine.textTracks()) }
                }
            }
            // Harbor's own sources (SubDL, Subsource, Wyzie, OpenSubtitles) join in as they arrive.
            val native = withTimeoutOrNull(25_000) { nativeSubtitles(videoId) }.orEmpty()
            if (state.videoId == videoId) state.subSearching = false
            if (state.videoId != videoId || native.isEmpty()) return@launch
            showSubs(state.allAddonSubs + native)
            // What's on (nothing, or only the video's default track) isn't in your languages: these may have one.
            // Late sources may still give a first subtitle; replacing one that's on is Harbor's
            // "Upgrade subtitles when better ones load" (off keeps the current track).
            if (!userPickedSub && !showingWantedLanguage() && (state.subChoice == SubChoice.Off || state.settings.upgradeSubtitles)) autoSubDone = false
            maybeAutoSelectAddon(engine.textTracks())
        }
    }

    /** The playing file's hash from its two ends; not for playlists, torrents still downloading or Harbor's own relay. */
    private suspend fun fileHash(size: Long?): app.harbor.android.data.SubtitleHints? {
        val url = state.currentUrl
        if (!url.startsWith("http") || currentStream?.p2p == true || url.contains(".m3u8", true) || url.contains(".mpd", true) ||
            url.contains("://127.0.0.1") || url.contains("://localhost")) return null
        return app.harbor.android.data.MovieHash.of(url, headers, size)
    }

    /** The playing file's release name (filename, else the source's title), for matching subtitles to it. */
    private fun videoRelease(): String = listOfNotNull(
        currentStream?.behaviorHints?.filename, currentStream?.title, currentStream?.description, currentStream?.name,
    ).joinToString(" ")

    /** Not for another episode, release kind or cut: one that may be listed but is never chosen for you. */
    private fun fits(sub: app.harbor.android.data.Subtitle) = !SubtitlePicker.incompatible(sub, videoRelease(), playingSeason(), playingEpisode())

    private suspend fun nativeSubtitles(videoId: String): List<app.harbor.android.data.Subtitle> {
        val settings = state.settings
        if (!settings.subdlEnabled && !settings.subsourceEnabled && !settings.wyzieEnabled && !settings.openSubtitlesEnabled) return emptyList()
        val parts = videoId.split(':')
        val imdb = parts.first().takeIf { it.startsWith("tt") } ?: return emptyList()
        val query = app.harbor.android.data.SubtitleSources.Query(
            imdb = imdb,
            series = type != "movie",
            season = parts.getOrNull(1)?.toIntOrNull(),
            episode = parts.getOrNull(2)?.toIntOrNull(),
            languages = (listOf(prefs.subLanguage) + settings.subtitleFallbacks + settings.secondarySubLanguage).filter { it.isNotEmpty() },
        )
        return app.harbor.android.data.SubtitleSources.search(cacheDir, query, settings, repository.providerKeys.value)
    }

    /** Harbor's "Never auto-select tracks containing": a track whose name has one of these words. */
    private fun skipped(label: String?, detail: String?): Boolean {
        val text = "${label.orEmpty()} ${detail.orEmpty()}".lowercase()
        return state.settings.skipTrackWords.any { it.isNotBlank() && it.lowercase() in text }
    }

    /**
     * Turns on a subtitle in the remembered language, then the fallbacks, from inside the
     * video or from an addon (in the order the settings say), when none is on yet.
     */
    private fun maybeAutoSelectAddon(text: List<EngineTrack>) {
        if (autoSubDone) return
        val settings = state.settings
        val titlePick = app.harbor.android.data.TitleSubs.get(metaId)
        // Off by default, or turned off for this title (Harbor PC's per-show subsOff).
        if (settings.subtitlesOffByDefault || titlePick?.off == true) {
            autoSubDone = true
            return
        }
        // This title's own choice first, then your subtitle languages in their order.
        val wanted = (listOfNotNull(titlePick?.lang) + prefs.subLanguage + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (wanted.isEmpty()) return
        // Forced tracks only carry signs and foreign lines: never the subtitle you read (PC track-selection.ts).
        val embedded = text.filter {
            !it.external && !isForcedTrack(it) && !(settings.hideSdh && isSdh(it.label, it.detail)) && !skipped(it.label, it.detail)
        }
        // Harbor's "Forced subs with native audio": the audio is already in the subtitle
        // language, so only a forced track (signs, foreign lines) turns on, else none.
        // A language you chose for this title wins over it.
        if (settings.forcedSubsNativeAudio && titlePick?.lang == null) {
            val audioLang = engine.audioTracks().firstOrNull { it.selected }?.language
            if (audioLang != null && sameLanguage(audioLang, wanted.first())) {
                autoSubDone = true
                text.firstOrNull { !it.external && sameLanguage(it.language, wanted.first()) && isForcedTrack(it) }
                    ?.let { applySubtitle(SubChoice.Embedded(it.key), remember = false) } ?: applySubtitle(SubChoice.Off, remember = false)
                return
            }
        }
        // Harbor PC's pickDesiredSubtitleTrack: language first, in your order; within a language,
        // "Prefer embedded" puts the video's own track before an addon's. The video's own pick
        // (often its default English track) never stands in for a language you asked for.
        // "Prefer embedded" needs to know what's in the video. Addons often answer before the video has
        // opened; settling then would pick their subtitle, and the check below would never run again.
        if (settings.preferEmbeddedSubs && text.isEmpty() && engine.audioTracks().isEmpty() && engine.videoSize == null) return
        for (lang in wanted) {
            val inVideo = embedded.firstOrNull { sameLanguage(it.language, lang) }
            if (settings.preferEmbeddedSubs && inVideo != null) {
                autoSubDone = true
                if (!inVideo.selected) applySubtitle(SubChoice.Embedded(inVideo.key), remember = false)
                return
            }
            // The addons haven't answered yet: wait for them before settling on anything.
            val addon = state.addonSubs ?: return
            val own = pluginSubtitles(state.videoId).mapTo(HashSet()) { it.url }
            addon.firstOrNull {
                sameLanguage(it.lang, lang) && !(settings.hideSdh && isSdh(it.id, null)) && !otherEpisode(it) &&
                    !app.harbor.android.data.SubtitleNames.forced(it) && (it.url in own || fits(it))
            }?.let {
                autoSubDone = true
                applySubtitle(SubChoice.Addon(it), remember = false)
                return
            }
            if (inVideo != null) {
                autoSubDone = true
                if (!inVideo.selected) applySubtitle(SubChoice.Embedded(inVideo.key), remember = false)
                return
            }
        }
        // Nothing in any of your languages (yet): Harbor's own sources may still arrive (see loadAddonSubtitles).
        if (state.addonSubs != null) autoSubDone = true
    }

    /** Whether the subtitle on now is in this title's choice or one of your subtitle languages. */
    private fun showingWantedLanguage(): Boolean {
        val lang = when (val c = state.subChoice) {
            is SubChoice.Addon -> c.subtitle.lang
            is SubChoice.Embedded -> engine.textTracks().firstOrNull { it.key == c.key }?.language
            SubChoice.Off -> null
        } ?: return false
        val wanted = listOfNotNull(app.harbor.android.data.TitleSubs.get(metaId)?.lang) + prefs.subLanguage + state.settings.subtitleFallbacks
        return wanted.any { it.isNotEmpty() && sameLanguage(lang, it) }
    }

    private fun isForcedTrack(track: EngineTrack) = Regex("""\bforced\b""", RegexOption.IGNORE_CASE).containsMatchIn("${track.label} ${track.detail}")

    /** The second subtitle (mpv), once per video, in its own language. */
    private fun pickSecondary(text: List<EngineTrack>) {
        val lang = state.settings.secondarySubLanguage
        if (secondaryDone || lang.isEmpty() || text.isEmpty()) return
        val track = text.firstOrNull { !it.selected && sameLanguage(it.language, lang) } ?: return
        secondaryDone = true
        engine.selectSecondaryText(track.key)
        state.secondSub = track.key
    }

    override fun setSecondSubtitle(key: String?) {
        secondaryDone = true
        engine.selectSecondaryText(key)
        state.secondSub = key
    }

    override fun loadSubtitleFile() {
        // Paused while you're in the file picker, which would otherwise shrink the player to its little window.
        resumeAfterPick = state.playing
        if (state.playing) engine.pause()
        if (runCatching { subtitlePicker.launch(arrayOf("*/*")) }.isFailure) resumeAfterPicking()
    }

    private fun resumeAfterPicking() {
        if (resumeAfterPick) engine.play()
        resumeAfterPick = false
    }

    /** A copy of the picked file, so it still opens once Android takes the picker's permission back. */
    private fun addSubtitleFile(uri: android.net.Uri) {
        val videoId = state.videoId
        lifecycleScope.launch {
            val picked = runCatching { withContext(Dispatchers.IO) { LocalSubtitle.copy(this@PlayerActivity, uri, prefs.subLanguage) } }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            if (state.videoId != videoId) return@launch
            if (picked == null) {
                state.hint = "That subtitle didn't load"
                state.hintIcon = 0
                return@launch
            }
            state.addonSubs = (listOf(picked) + state.addonSubs.orEmpty()).distinctBy { it.url }
            selectSubtitle(SubChoice.Addon(picked))
        }
    }

    private fun isSdh(label: String?, detail: String?): Boolean {
        val text = "${label.orEmpty()} ${detail.orEmpty()}"
        return Regex("""\b(sdh|cc|hearing[- ]impaired|hi)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    // ---- Anime4K (mpv) ----

    /** Anime: a Kitsu/MAL/AniList id, or an "Anime" genre in the metadata. */
    // Anime: an anime addon's id, an IMDb title already found to be anime (AnimeDetect),
    // or metadata that says Japanese animation.
    private fun isAnime(videoId: String = state.videoId, titleId: String = metaId, title: Meta? = meta): Boolean =
        listOf("kitsu:", "mal:", "anilist:").any { videoId.startsWith(it) || titleId.startsWith(it) } ||
            titleId in app.harbor.android.data.AnimeDetect.detected.value ||
            title?.genres.orEmpty().any { it.equals("anime", ignoreCase = true) } ||
            (title?.genres.orEmpty().any { it.equals("animation", ignoreCase = true) } && title?.countryName.orEmpty().contains("japan", ignoreCase = true))

    /** The Anime4K button shows for anime only, as Harbor's. */
    private fun updateAnime4KButton() {
        state.anime4kAvailable = engine !is ProcessedEngine && (engine.supportsShaders || state.settings.engine == "auto") && (state.settings.smartPicture || isAnime() || anime4kChosenHere)
    }

    private fun needsShaders() = PlayerEngineChoice.needsShaders(state.settings, prefs.anime4kMode, isAnime(), anime4kChosenHere, app.harbor.android.perf.Perf.playerLowEnd)

    private var smartSizeApplied: Pair<Int, Int>? = null
    private val smartGuard = SmartPicture.Guard()
    private var smartSampleAt = 0L
    private var smartPacksReady = false

    private fun smartInCharge() = state.settings.smartPicture && state.settings.mpvQuality != "performance"

    // PC use-anime4k.ts: build the complete plan off the callback thread, then publish it.
    private fun applySmartPicture(mpv: MpvEngine) {
        anime4kJob?.cancel()
        anime4kRunning = false
        state.smartPlan = null
        state.smartError = null
        state.smartShaderNames = emptyList()
        val size = mpv.videoSize
        smartSizeApplied = size
        mpv.setShaders(emptyList())
        if (state.smartOffHere || size == null || app.harbor.android.perf.Perf.playerLowEnd && !anime4kChosenHere) {
            state.anime4kLoading = false
            return
        }
        val s = state.settings
        val anime = isAnime()
        val initial = SmartPicture.plan(anime, size.first, size.second, s)
        val plan = SmartPicture.plan(anime, size.first, size.second, s, SmartPicture.steps(this, initial.key),
            if (anime4kOffHere) Anime4K.levels.size else anime4kLevel())
        if (!plan.active) { state.smartPlan = plan; state.anime4kLoading = false; return }
        state.anime4kLoading = true
        anime4kJob = lifecycleScope.launch {
            try {
                if (!smartPacksReady && plan.active) {
                    try {
                        SmartPicture.ensurePacks(this@PlayerActivity)
                        smartPacksReady = true
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) {
                        // PC smartPacksChecked: an incomplete unrelated pack must not block a whole
                        // cached chain offline. paths() below still requires every file of this plan.
                    }
                }
                val mode = Anime4K.Mode.entries.firstOrNull { it.name == prefs.anime4kMode } ?: Anime4K.Mode.A
                val paths = SmartPicture.paths(this@PlayerActivity, plan, mode)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                mpv.setSmartPicture(paths, plan.anime)
                state.smartPlan = plan
                state.smartShaderNames = paths.map { java.io.File(it).nameWithoutExtension }
                smartGuard.reset(android.os.SystemClock.elapsedRealtime())
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                state.smartError = app.harbor.android.i18n.I18n.tr("Shader files are missing. Open Settings, Shaders.")
                state.hint = state.smartError
                state.hintIcon = 0
            } finally { if (kotlinx.coroutines.currentCoroutineContext().isActive) state.anime4kLoading = false }
        }
    }

    private fun watchSmartPicture(): Boolean {
        val mpv = engine as? MpvEngine ?: return false
        if (!smartInCharge()) return false
        if (smartSizeApplied != mpv.videoSize && !state.anime4kLoading) { applyAnime4K(); return true }
        val plan = state.smartPlan ?: return true
        if (!plan.active || plan.stepDown == 0) return true
        val now = android.os.SystemClock.elapsedRealtime()
        if (!state.playing || state.buffering || state.speed != 1f || state.anime4kLoading) { smartGuard.reset(now); return true }
        if (now - smartSampleAt < 2000) return true
        smartSampleAt = now
        val fps = mpv.sourceFramesPerSecond ?: run { smartGuard.reset(now); return true }
        if (mpv.displayFramesPerSecond?.let { fps > it * 1.02 } == true) { smartGuard.reset(now); return true }
        if (smartGuard.sample(SmartPicture.Guard.Sample(now, engine.positionMs, engine.droppedFrames, mpv.decoderDroppedFrames), fps)) {
            SmartPicture.rememberStep(this, plan.key, SmartPicture.steps(this, plan.key) + plan.stepDown)
            applyAnime4K()
            state.hint = app.harbor.android.i18n.I18n.tr("Running lighter")
            state.hintIcon = 0
        }
        return true
    }

    override fun setSmartPictureAuto(auto: Boolean) {
        if (auto && smartEnableJob?.isActive == true) return
        smartEnableJob?.cancel()
        state.smartOffHere = !auto
        anime4kChosenHere = true
        if (auto && !state.settings.smartPicture) {
            anime4kJob?.cancel()
            state.anime4kLoading = true
            smartEnableJob = lifecycleScope.launch {
                try {
                    SmartPicture.ensurePacks(this@PlayerActivity)
                    smartPacksReady = true
                    repository.updateSettings { it.copy(pictureGroup = it.pictureGroup.copy(smartPicture = true)) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { state.hint = e.message?.take(120); state.hintIcon = 0 }
                finally { if (kotlinx.coroutines.currentCoroutineContext().isActive) state.anime4kLoading = false }
            }
        } else applyAnime4K()
    }

    override fun toggleStats() {
        state.showStats = !state.showStats
        statsReadAt = 0L
    }

    // ---- The release's tools (PlayerTools.kt) ----

    private var statsReadAt = 0L
    /** Asked this often whether the picture is HDR; a file that never says isn't asked for good. */
    private var rangeTries = 0
    /** A jump back to the loop's start that hasn't landed yet, so the ticks before it does don't send more. */
    private var loopSentAt = 0L

    /** Each tick: goes back to the start of the loop at its end, and keeps the quality label and the stats current. */
    private fun toolTick(position: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        val loop = state.loop
        val back = loop.backFrom(position)
        if (back == null) loopSentAt = 0L
        else if (state.playing && !state.scrubbing && pendingSeekMs < 0 && state.castingTo == null && now - loopSentAt > 3_000) {
            loopSentAt = now
            seekNow(back, byUser = false)
        }
        if (state.tv || !state.hasPlayed) return
        state.measuredQuality = engine.videoSize?.let { (width, height) -> resolutionLabel(width, height) }
        val askRange = rangeTries < 5 && state.measuredQuality != null
        if ((!state.showStats && !askRange) || now - statsReadAt < 1_000) return
        statsReadAt = now
        if (askRange) rangeTries++
        val attempt = playbackAttempt
        engine.readStats { rows ->
            runOnUiThread {
                if (attempt != playbackAttempt || isDestroyed) return@runOnUiThread
                state.statsRows = rows
                val transfer = rows.firstOrNull { it.first == "Source transfer" }?.second
                if (transfer != null) rangeTries = Int.MAX_VALUE
                val stream = currentStream
                state.videoRange = hdrLabel(transfer, stream?.behaviorHints?.filename, stream?.title, stream?.name, stream?.description)
            }
        }
    }

    override fun takeScreenshot() = captures.screenshot()
    override fun toggleGif() = captures.toggleGif()
    override fun discardGif() = captures.stopGif(keep = false)
    override fun saveClip(seconds: Int) = captures.clip(seconds)
    override fun reloadSource() = retry()

    override fun setPicture(brightness: Int, contrast: Int, saturation: Int, gamma: Int) {
        engine.setPicture(brightness, contrast, saturation, gamma)
        updateSettings { it.copy(picBrightness = brightness, picContrast = contrast, picSaturation = saturation, picGamma = gamma) }
    }

    /** The stream's own address, when another app could open it: not a file here, nor the torrent engine inside Harbor. */
    private fun shareableUrl(): String? = state.currentUrl.takeIf {
        (it.startsWith("http://") || it.startsWith("https://")) && !app.harbor.android.data.TorrentEngine.isLocalEngineUrl(it)
    }

    private fun magnetLink(stream: app.harbor.android.data.Stream? = currentStream): String? = stream?.let {
        stream.infoHash?.takeIf { it.isNotBlank() }?.let { hash ->
            "magnet:?xt=urn:btih:$hash" + stream.sources.orEmpty().filter { it.startsWith("tracker:") }.take(10)
                .joinToString("") { "&tr=" + android.net.Uri.encode(it.removePrefix("tracker:")) }
        }
    }

    override fun streamActions(): List<StreamAction> = buildList {
        if (shareableUrl() != null) { add(StreamAction.CopyLink); add(StreamAction.OpenInPlayer); add(StreamAction.OpenInBrowser) }
        if (magnetLink() != null) add(StreamAction.CopyMagnet)
        if (state.subChoice is SubChoice.Addon) add(StreamAction.SaveSubtitle)
    }

    override fun useStream(action: StreamAction) {
        when (action) {
            StreamAction.CopyLink -> copyLink(shareableUrl())
            StreamAction.CopyMagnet -> copyLink(magnetLink())
            StreamAction.OpenInPlayer -> openStream { setDataAndType(it, "video/*") }
            StreamAction.OpenInBrowser -> openStream { data = it; addCategory(android.content.Intent.CATEGORY_BROWSABLE) }
            StreamAction.SaveSubtitle -> saveSubtitle()
        }
    }

    private fun copyLink(link: String?) {
        if (link == null) return
        val clip = android.content.ClipData.newPlainText("Harbor", link)
        // The address can hold your account's key: Android's clipboard preview shouldn't show it.
        if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
        getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
        state.hint = "Copied"
        state.hintIcon = 0
    }

    override fun copySource(stream: app.harbor.android.data.Stream) =
        copyLink(stream.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: magnetLink(stream))

    private fun openStream(about: android.content.Intent.(android.net.Uri) -> Unit) {
        val link = shareableUrl() ?: return
        val open = android.content.Intent(android.content.Intent.ACTION_VIEW).apply { about(android.net.Uri.parse(link)) }
        engine.pause()
        runCatching { startActivity(android.content.Intent.createChooser(open, null)) }
    }

    private fun saveSubtitle() {
        val subtitle = (state.subChoice as? SubChoice.Addon)?.subtitle ?: return
        val title = CaptureNames.title(state.title, state.episodeLine?.substringBefore("  \u00B7  "))
        lifecycleScope.launch {
            val saved = runCatching {
                val episode = state.episodes.firstOrNull { it.id == state.videoId }
                val file = SubtitleFile.fetch(subtitle.url, subtitle.lang, episode?.season, episode?.episode)
                captures.saveSubtitle(title, subtitle.lang, file)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            state.hint = if (saved != null) app.harbor.android.i18n.I18n.tr("Saved to disk") + ": \u2068$saved\u2069" else "Couldn't download this subtitle"
            state.hintIcon = 0
        }
    }

    private fun applyAnime4K() {
        if (preparingSource) return
        // Metadata may only now identify an IMDb title as anime, or the user just enabled Anime4K.
        if (state.settings.engine == "auto" && engine !is MpvEngine && engine !is ProcessedEngine && needsShaders()) {
            if (!triedMpv) {
                triedMpv = true
                switchToMpv()
            }
            return
        }
        if (!engine.supportsShaders) return
        if (smartInCharge()) { applySmartPicture(engine as MpvEngine); return }
        state.smartPlan = null
        state.smartError = null
        state.smartShaderNames = emptyList()
        smartSizeApplied = null
        // Low-end boxes can't run multi-pass shader chains at 1080p: only a pick made in this player applies.
        if (app.harbor.android.perf.Perf.playerLowEnd && !anime4kChosenHere) { anime4kJob?.cancel(); state.anime4kLoading = false; engine.setShaders(emptyList()); return }
        // The level this player runs: the one you picked, or lighter where this device needed it (past the last, off).
        val tier = if (anime4kOffHere) null else anime4kLadder.getOrNull(anime4kLevel())
        anime4kSizeApplied = anime4kSizeKey()
        val picked = if (prefs.anime4kHq) 0 else 1
        state.anime4kAdjusted = when {
            prefs.anime4kMode.isEmpty() -> null
            anime4kOffHere -> "Off"
            anime4kLevel() > picked -> tier?.let { levelName(it) }
            else -> null
        }
        val mode = Anime4K.Mode.entries.firstOrNull { it.name == prefs.anime4kMode }
            ?.takeIf { !state.settings.anime4kAnimeOnly || isAnime() }
            ?.takeIf { tier != null }
        anime4kJob?.cancel()
        anime4kRunning = false
        // Harbor's More shaders run after Anime4K, in their stage order.
        val more = state.settings.moreShaders
        if (mode == null) {
            state.anime4kLoading = false
            if (more.isEmpty()) {
                engine.setShaders(emptyList())
                return
            }
            anime4kJob = lifecycleScope.launch {
                runCatching { MoreShaders.chain(this@PlayerActivity, more, isAnime()) }
                    .onSuccess { engine.setShaders(it) }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        state.hint = "Shaders didn't download: ${it.message?.take(60)}"; state.hintIcon = 0
                    }
            }
            return
        }
        state.anime4kLoading = true
        anime4kJob = lifecycleScope.launch {
            runCatching { Anime4K.shaders(this@PlayerActivity, mode, tier!!) + MoreShaders.chain(this@PlayerActivity, more, isAnime()) }
                .onSuccess {
                    engine.setShaders(it)
                    anime4kRunning = true
                    resetDropWatch()
                    if (state.settings.anime4kIndicator && !anime4kChosenHere) {
                        state.hint = "Anime4K ${mode.label}"
                        state.hintIcon = 0
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    state.hint = "Anime4K didn't download: ${it.message?.take(60)}"
                    state.hintIcon = 0
                }
            state.anime4kLoading = false
        }
    }

    /** Until when the watch waits: mpv compiles new shaders after a change, and those frames come late anyway. */
    private var dropsGraceUntil = 0L

    private fun resetDropWatch() {
        dropsGraceUntil = android.os.SystemClock.elapsedRealtime() + 8_000
        dropsAt = engine.droppedFrames
        dropsCheckedAt = android.os.SystemClock.elapsedRealtime()
        dropStrikes = 0
    }

    /**
     * Anime4K on a GPU that can't keep up stutters. On a Xiaomi Pad 6 (2880x1800) a 1080p episode
     * dropped about 90 % of frames on HQ, 45 % on Fast and 27 % on Balanced, and played smoothly
     * (1-3 %) on Light once mpv's own passes were cheap. Checked every 5 s while it plays, after a
     * grace period following each change: two checks in a row dropping over 10 % of frames take
     * one level down, kept for this device and this size of video; past the last level Anime4K
     * turns off for this player.
     */
    private fun watchAnime4KDrops() {
        if (watchSmartPicture()) return
        // The video's size arrived after the chain was chosen: choose again with that size's level.
        if (engine is MpvEngine && prefs.anime4kMode.isNotEmpty() && anime4kSizeApplied != null && engine.videoSize != null &&
            anime4kSizeApplied != anime4kSizeKey() && !state.anime4kLoading
        ) { applyAnime4K(); return }
        if (engine !is MpvEngine || !anime4kRunning || state.anime4kLoading) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!state.playing || state.buffering) { resetDropWatch(); return }
        // Still in the grace period: the window starts when it ends, so compile stalls aren't counted.
        if (now < dropsGraceUntil) { dropsAt = engine.droppedFrames; dropsCheckedAt = now; return }
        if (now - dropsCheckedAt < 5_000) return
        val drops = engine.droppedFrames
        // Expected frames at the video's own rate (a 60 fps video drops 15 of 300, not of 120).
        val shown = ((now - dropsCheckedAt) / 1000.0 * ((engine as? MpvEngine)?.framesPerSecond ?: 24.0)).coerceAtLeast(1.0)
        val heavy = (drops - dropsAt) > shown * 0.10
        android.util.Log.d("HarborAnime4K", "dropped ${drops - dropsAt} of ~${shown.toInt()} frames at ${anime4kLadder.getOrNull(anime4kLevel())}")
        dropsAt = drops
        dropsCheckedAt = now
        dropStrikes = if (heavy) dropStrikes + 1 else 0
        if (dropStrikes < 2) return
        dropStrikes = 0
        val level = anime4kLevel() + 1
        if (level < anime4kLadder.size) anime4kDevice.edit().putInt("anime4kLevel.${anime4kSizeKey()}", level).apply() else anime4kOffHere = true
        applyAnime4K()
        state.hint = anime4kLadder.getOrNull(level)?.let { "Anime4K was dropping frames, so it's on ${levelName(it)} here" }
            ?: "Anime4K was too heavy for this device, so it's off for this video"
        state.hintIcon = 0
    }

    private fun levelName(level: String) = when (level) {
        "hq" -> "HQ"
        "fast" -> "Fast"
        "balanced" -> "Balanced"
        "light" -> "Light"
        else -> "Clean-up only"
    }

    override fun retryAnime4KLevel() {
        anime4kDevice.edit().remove("anime4kLevel.${anime4kSizeKey()}").apply()
        anime4kOffHere = false
        applyAnime4K()
        state.hint = "Trying Anime4K at your pick again"
        state.hintIcon = 0
    }

    override fun setAnime4K(mode: String?, hq: Boolean) {
        anime4kChosenHere = true
        anime4kOffHere = false
        repository.updatePlayerPrefs { it.copy(anime4kMode = mode.orEmpty(), anime4kHq = hq) }
        // updatePlayerPrefs sets the value at once, so the new choice is read back here.
        applyAnime4K()
        state.hint = if (mode == null) "Anime4K off" else "Anime4K ${Anime4K.Mode.valueOf(mode).label}"
        state.hintIcon = 0
    }

    // ---- TV remotes and keyboards ----

    /**
     * With the controls hidden, the D-pad drives playback (left/right seek, center plays or pauses,
     * up/down bring the controls); with them showing, it moves focus through them. Back closes a
     * menu, then (on a TV) the controls, before it leaves. Media keys work either way.
     */
    private var backPressHandled = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::engine.isInitialized) return super.dispatchKeyEvent(event)
        val code = event.keyCode
        if (state.inPip || state.castingTo != null) return super.dispatchKeyEvent(event)
        state.keyAt = System.currentTimeMillis()
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!state.tv && !state.locked && (state.panel == null || state.panel == Panel.Anime4K) &&
            state.liveSync == null && !state.delayBar && !state.queueOpen && state.endScreen == null) {
            if (event.keyCode == KeyEvent.KEYCODE_I) {
                if (down && event.repeatCount == 0) toggleStats()
                return true
            }
            if (smartInCharge() && event.keyCode == KeyEvent.KEYCODE_A && !event.isCtrlPressed) {
                if (down && event.repeatCount == 0) setSmartPictureAuto(when {
                    event.isShiftPressed -> false
                    event.isAltPressed -> true
                    else -> state.smartOffHere
                })
                return true
            }
        }
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (down && event.repeatCount == 0) togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down && !waitingForTitle && !roomTakes(play = true)) engine.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down && !roomTakes(play = false)) engine.pause(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                // On a TV it presses the Skip button while that shows (PC bp-skip-pill.tsx).
                if (state.tv && state.skipShown && state.skip != null) { if (down && event.repeatCount == 0) skipSegment() }
                else if (down) keySeek(forward = true)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) keySeek(forward = false); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down && event.repeatCount == 0) playNext(); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (down && event.repeatCount == 0 && state.previous != null) playPrevious(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (down && event.repeatCount == 0) finish(); return true }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                // The live sync panel handles Back itself.
                if (state.liveSync != null || state.delayBar) return super.dispatchKeyEvent(event)
                // The release goes with its press: a press that closed something never leaves the player.
                if (!down) {
                    if (!backPressHandled) return super.dispatchKeyEvent(event)
                    backPressHandled = false
                    if (state.panel != null) state.panel = null else state.controlsVisible = false
                    return true
                }
                val handled = state.panel != null || (state.tv && state.controlsVisible && state.playing && !state.tvCovered)
                if (event.repeatCount == 0) backPressHandled = handled
                return if (handled) true else super.dispatchKeyEvent(event)
            }
        }
        val hidden = !state.controlsVisible && state.panel == null && state.endScreen == null && state.liveSync == null && !state.delayBar
        // Text fields and subtitle search keep their typing keys.
        if (!state.locked && !state.tvCovered && state.panel == null && state.liveSync == null && !state.delayBar && state.endScreen == null) {
            val sizeKey = event.isShiftPressed && code in setOf(KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET)
            if (code == KeyEvent.KEYCODE_D || code == KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK || sizeKey) {
                if (down && event.repeatCount == 0) {
                    if (sizeKey) stepSubtitleSize(if (code == KeyEvent.KEYCODE_LEFT_BRACKET) -1 else 1) else cycleAudio()
                }
                return true
            }
        }
        // The Connecting page has its own buttons: the remote goes to them, not to play/pause and seeking.
        if (!hidden || state.locked || state.tvCovered) return super.dispatchKeyEvent(event)
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) keySeek(forward = code == KeyEvent.KEYCODE_DPAD_RIGHT)
                return true
            }
            KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD -> {
                if (down) keySeek(forward = code == KeyEvent.KEYCODE_PERIOD, long = true)
                return true
            }
            KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET -> {
                if (down) setSpeed(app.harbor.android.data.PlaybackSteps.step(state.speed,
                    if (code == KeyEvent.KEYCODE_LEFT_BRACKET) -state.settings.speedDownStep else state.settings.speedUpStep))
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
                if (down && event.repeatCount == 0) {
                    togglePlay()
                    state.controlsVisible = true
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) state.controlsVisible = true
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun keySeek(forward: Boolean, long: Boolean = false) {
        val sec = if (long) {
            if (forward) state.settings.seekForwardLongSec else state.settings.seekBackLongSec
        } else if (forward) state.settings.seekForwardSec else state.settings.seekBackSec
        coalescedSeekBy(((if (forward) sec else -sec) * 1_000).toLong())
    }

    // ---- Coalesced seeks (remotes, keyboards) ----

    /**
     * Where repeated or held seek presses have got to, or -1. Each precise seek flushes the decoder
     * and decodes forward from the previous keyframe, so on a TV box one seek per key repeat stalls
     * the picture; presses add up here, from the last target (the engine's position lags behind a
     * pending seek), and one seek goes out once they stop.
     */
    private var pendingSeekMs = -1L
    /** Where the current burst of presses started, for the hint. */
    private var pendingSeekFrom = 0L
    /** The seek went out at this uptime; the target stays on screen until the engine gets there. */
    private var pendingSeekSentAt = 0L
    private val settleSeek = Runnable {
        if (pendingSeekMs >= 0) {
            if (room.pressed(app.harbor.android.data.together.PlaybackAction.Seek, pendingSeekMs)) { pendingSeekMs = -1L; return@Runnable }
            engine.seekTo(pendingSeekMs)
            pendingSeekSentAt = android.os.SystemClock.uptimeMillis()
        }
    }

    private val hideSeekPreview = Runnable { state.seekPreviewMs = null }

    private fun coalescedSeekBy(deltaMs: Long) {
        pendingFraction = null
        if (preparingPlayback) { preparingSeekMs = ((preparingSeekMs ?: loadStartMs) + deltaMs).coerceAtLeast(0); return }
        val duration = engine.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        // A new burst starts unless presses are still waiting to be sent.
        if (pendingSeekMs < 0 || pendingSeekSentAt != 0L) pendingSeekFrom = if (pendingSeekMs >= 0) pendingSeekMs else engine.positionMs
        val base = if (pendingSeekMs >= 0) pendingSeekMs else engine.positionMs
        val target = (base + deltaMs).coerceIn(0, duration)
        pendingSeekMs = target
        pendingSeekSentAt = 0L
        state.positionMs = target
        // The preview stays a moment after the last press: a seek often lands before a frame is read.
        state.seekPreviewMs = target
        ticker.removeCallbacks(hideSeekPreview)
        ticker.postDelayed(hideSeekPreview, 2_000)
        ticker.removeCallbacks(settleSeek)
        ticker.postDelayed(settleSeek, SEEK_SETTLE_MS)
        val moved = target - pendingSeekFrom
        val label = (if (moved >= 0) "+" else "-") + "${kotlin.math.abs(moved) / 1000}s"
        state.hint = if (kotlin.math.abs(moved) == kotlin.math.abs(deltaMs)) label else "$label  ·  ${clock(target)}"
    }

    /**
     * An immediate seek: drops any coalesced one still waiting. `byUser` false for Harbor's own
     * (a resume point arriving late); every other seek means you moved, and stays where you put it.
     */
    private fun seekNow(positionMs: Long, byUser: Boolean = true) {
        if (byUser) {
            pendingFraction = null
            if (preparingPlayback) { preparingSeekMs = positionMs; return }
            if (room.pressed(app.harbor.android.data.together.PlaybackAction.Seek, positionMs)) return
        }
        lastSeekAt = System.currentTimeMillis()
        ticker.removeCallbacks(settleSeek)
        pendingSeekMs = -1L
        state.seekPreviewMs = null
        pendingSeekSentAt = 0L
        engine.seekTo(positionMs)
        mediaSession?.notifySeeked(positionMs)
        if (byUser && state.playing) engine.durationMs.takeIf { it > 0 }?.let { d -> scrobbleSession.seeked(positionMs * 100.0 / d)?.let(repository::scrobble) }
    }

    private fun shownPosition(actual: Long): Long {
        val target = pendingSeekMs
        if (target < 0) return actual
        val sentAt = pendingSeekSentAt
        if (sentAt != 0L && (kotlin.math.abs(actual - target) < 1_500 || android.os.SystemClock.uptimeMillis() - sentAt > 3_000)) {
            pendingSeekMs = -1L
            pendingSeekSentAt = 0L
            return actual
        }
        return target
    }

    /** In a room, Play and Pause are for everyone. */
    private fun roomTakes(play: Boolean): Boolean = !preparingPlayback &&
        room.pressed(if (play) app.harbor.android.data.together.PlaybackAction.Play else app.harbor.android.data.together.PlaybackAction.Pause)

    // ---- PlayerActions ----

    override fun back() = finish()

    override fun togglePlay() {
        if (waitingForTitle) return
        // Your own play or pause wins: auto sync won't resume a film you paused while it listened.
        heldForSync = false
        // The next file isn't loaded yet: the engine still holds the last one, so remember the choice instead.
        if (preparingPlayback) {
            pauseRequestedWhilePreparing = !pauseRequestedWhilePreparing
            state.playing = false
            return
        }
        pauseRequestedWhilePreparing = false
        if (room.toggled()) return
        when {
            engine.ended -> {
                seekNow(0)
                engine.play()
            }
            engine.isPlaying || engine.wantsPlay -> engine.pause()
            else -> engine.play()
        }
        resumeOnFocusGain = false
    }

    override fun seekTo(positionMs: Long) = seekNow(positionMs.coerceAtLeast(0))


    override fun seekBy(deltaMs: Long) {
        pendingFraction = null
        // On a TV the transport buttons are pressed with the remote, often in quick runs: coalesce them too.
        if (state.tv) return coalescedSeekBy(deltaMs)
        if (preparingPlayback) { preparingSeekMs = ((preparingSeekMs ?: loadStartMs) + deltaMs).coerceAtLeast(0); return }
        val duration = engine.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        seekNow((engine.positionMs + deltaMs).coerceIn(0, duration))
    }

    override fun setSpeed(speed: Float) {
        if (!maySetSpeed()) return
        speedBeforeSlow = null
        applySpeed(speed)
        state.panel = null
        app.harbor.android.data.SpeedChoices.save(this, audioScope, metaId, speed)
        state.savedSpeed = speed.takeIf { metaId.isNotBlank() }
    }

    private fun maySetSpeed(): Boolean {
        if (room.following) { state.hint = "The host sets the speed for the room"; state.hintIcon = 0 }
        return !room.following
    }

    private fun applySpeed(speed: Float) {
        engine.setSpeed(speed)
        state.speed = speed
        syncMediaSession()
    }

    override fun toggleSlowSpeed() {
        if (!maySetSpeed()) return
        val slow = state.settings.slowSpeed
        if (kotlin.math.abs(state.speed - slow) < 0.001f) {
            applySpeed(speedBeforeSlow ?: 1f)
            speedBeforeSlow = null
        } else {
            speedBeforeSlow = state.speed
            applySpeed(slow)
        }
        state.panel = null
    }

    override fun forgetSpeed() {
        app.harbor.android.data.SpeedChoices.clear(this, audioScope, metaId)
        state.savedSpeed = null
        speedBeforeSlow = null
        if (!room.following) applySpeed(state.defaultSpeed)
    }

    override fun makeDefaultSpeed(speed: Float) {
        repository.updatePlayerPrefs { it.copy(speed = speed) }
        state.defaultSpeed = speed
        // It follows the default now, so a later change of that reaches this title too.
        app.harbor.android.data.SpeedChoices.clear(this, audioScope, metaId)
        state.savedSpeed = null
    }

    override fun setFit(fit: Fit) {
        state.fit = fit
        engine.setFit(fit)
        state.hint = fit.label
        state.hintIcon = 0
        // Harbor keeps the crop mode for the next video too.
        repository.updateSettings { it.copy(defaultFit = fit.name) }
    }

    private var findJob: kotlinx.coroutines.Job? = null

    override fun findSubtitles(query: String, season: Int?, episode: Int?, onResults: (List<app.harbor.android.data.Subtitle>, Int) -> Unit) {
        findJob?.cancel()
        findJob = lifecycleScope.launch {
            val q = query.trim()
            val openingVideo = state.videoId
            // Freeze the manual choice for this request; playback metadata must not replace it.
            val (findType, findId) = if (q.isEmpty() || q.equals(state.title, true) || q.equals(state.meta?.name, true)) {
                type to SubtitleSearchTarget.videoId(metaId, type != "movie", season, episode)
            } else {
                val hit = runCatching { app.harbor.android.ui.searchCatalogs(repository, q) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
                    .firstOrNull { it.id.startsWith("tt") } ?: run { onResults(emptyList(), 0); return@launch }
                if (hit.type == "movie") "movie" to hit.id
                else "series" to SubtitleSearchTarget.videoId(hit.id, true, season, episode)
            }
            // A film has no episode: the TV's Find lane still sends its 1/1 default steppers.
            val searchSeason = season.takeIf { findType != "movie" }
            val searchEpisode = episode.takeIf { findType != "movie" }
            var found = emptyList<app.harbor.android.data.Subtitle>()
            suspend fun search(block: suspend () -> List<app.harbor.android.data.Subtitle>): List<app.harbor.android.data.Subtitle> = try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val addons = async {
                search {
                    // The playing file's details belong only to a search for what is playing.
                    val hints = if (findId == openingVideo) app.harbor.android.data.SubtitleHints.of(currentStream) else app.harbor.android.data.SubtitleHints()
                    withTimeoutOrNull(20_000) { AddonClient.subtitles(repository.addons.value, findType, findId, hints, subLanguages()) }.orEmpty()
                }
            }
            val native = async {
                val p = findId.split(':')
                val imdb = p.first().takeIf { it.startsWith("tt") } ?: return@async emptyList()
                val settings = state.settings
                val query2 = app.harbor.android.data.SubtitleSources.Query(
                    imdb = imdb, series = findType != "movie", season = searchSeason, episode = searchEpisode,
                    languages = (listOf(prefs.subLanguage) + settings.subtitleFallbacks + settings.secondarySubLanguage).filter { it.isNotEmpty() },
                )
                search { withTimeoutOrNull(25_000) { app.harbor.android.data.SubtitleSources.search(cacheDir, query2, settings, repository.providerKeys.value) }.orEmpty() }
            }
            found = (found + addons.await()).distinctBy { it.url }
            if (state.videoId != openingVideo) return@launch
            onResults(found.map { it.copy(searchSeason = searchSeason, searchEpisode = searchEpisode) }, 1)
            found = (found + native.await()).distinctBy { it.url }
            if (state.videoId == openingVideo) onResults(found.map { it.copy(searchSeason = searchSeason, searchEpisode = searchEpisode) }, 0)
        }
    }

    override fun setSubDelay(delayMs: Long) {
        appliedAutoSync = null // Manual timing now belongs to the user.
        cancelAutoSync()
        val clamped = applySubDelay(delayMs)
        // Harbor's subtitle sync indicator: the offset on screen while nudging.
        if (state.settings.subSyncIndicator && clamped != 0L) {
            state.hint = "Subtitle sync  |  " + (if (clamped > 0) "+" else "") + "$clamped ms"
            state.hintIcon = 0
        }
    }

    private fun applySubDelay(delayMs: Long): Long {
        val clamped = delayMs.coerceIn(-180_000, 180_000)
        state.subDelayMs = clamped
        engine.setSubDelay(clamped)
        return clamped
    }

    // ---- Live sync: Harbor's panel of every line; tap the one you hear to align it ----

    override fun startLiveSync() {
        cancelAutoSync()
        state.panel = null
        val choice = state.subChoice
        val file = subtitleFile
        val session = when {
            choice is SubChoice.Addon && file != null -> LiveSync(state.subDelayMs, state.subTimeScale, fromVideo = false).also { it.lines = file.lines }
            choice is SubChoice.Addon && subtitleJob?.isActive == true -> {
                // Still reading the file: open once it's in.
                state.hint = "Loading subtitle…"
                state.hintIcon = 0
                val job = subtitleJob
                lifecycleScope.launch {
                    job?.join()
                    if (state.subChoice == choice && state.liveSync == null) startLiveSync()
                }
                return
            }
            // mpv shows an addon subtitle Harbor couldn't read itself: its lines as they play.
            choice is SubChoice.Addon && engine.drawsSubtitles ->
                LiveSync(state.subDelayMs, state.subTimeScale, fromVideo = true, asPlayed = engine.subtitleLinesAsPlayed)
                    .also { it.lines = engine.subtitleLines() }
            choice is SubChoice.Embedded -> {
                // Picture subtitles (PGS, VobSub) have no text to list.
                val detail = state.embeddedSubs.firstOrNull { it.key == choice.key }?.detail.orEmpty()
                if (detail.contains("image", ignoreCase = true)) {
                    state.hint = "This subtitle is pictures, not text. Pick a text subtitle for live sync."
                    state.hintIcon = 0
                    return
                }
                LiveSync(state.subDelayMs, state.subTimeScale, fromVideo = true, asPlayed = engine.subtitleLinesAsPlayed)
                    .also { it.lines = engine.subtitleLines() }
            }
            else -> {
                state.hint = if (choice == SubChoice.Off) "Turn on subtitles first" else "Loading subtitle…"
                state.hintIcon = 0
                return
            }
        }
        state.liveSync = session
    }

    // ---- Auto sync by audio (Harbor PC's subsync): the film's speech against the subtitle's lines ----


    private var autoSyncJob: Job? = null
    private var autoSyncDeadline: Job? = null
    private var syncGeneration = 0
    private var readingSyncAudio = false
    /** Auto sync paused playback to listen on a slow device. */
    private var heldForSync = false
    private var syncingAutomatically = false
    private var selectedSyncAudio: IndexedValue<EngineTrack>? = null
    private var syncTarget: AutoSyncTarget? = null
    private var checkedAutoSync: Pair<String, Boolean>? = null
    private val attemptedAutoSync = mutableSetOf<String>()
    private var lastFailedSyncKey: String? = null
    private var offerSyncKey: String? = null
    private var appliedAutoSync: AutoSyncOffer? = null
    private val savedAutoSync by lazy { SavedSubtitleSync(this) }

    private data class AutoSyncTarget(val file: SubtitleFile, val audioIndex: Int, val key: String)

    private fun currentAutoSyncTarget(file: SubtitleFile, audioIndex: Int): AutoSyncTarget {
        syncTarget?.takeIf { it.file === file && it.audioIndex == audioIndex }?.let { return it }
        val stream = currentStream
        val source = SubtitleAutoSync.sourceKey(state.currentUrl, stream?.infoHash, stream?.fileIdx)
        val key = SubtitleAutoSync.key(metaId, state.videoId, source, audioIndex, file.lines)
        return AutoSyncTarget(file, audioIndex, key).also { syncTarget = it }
    }

    private fun updateAutoSyncAudio(tracks: List<EngineTrack>) {
        val index = tracks.indexOfFirst { it.selected }
        val audio = tracks.getOrNull(index)?.let { IndexedValue(index, it) }
        if (selectedSyncAudio?.index != audio?.index || selectedSyncAudio?.value?.key != audio?.value?.key) {
            clearAppliedAutoSync()
            cancelAutoSync()
            checkedAutoSync = null
        }
        selectedSyncAudio = audio
    }

    /** A correction belongs to its subtitle/source. Restore previous timing before changing either. */
    private fun clearAppliedAutoSync() {
        val applied = appliedAutoSync ?: return
        appliedAutoSync = null
        state.subTimeScale = applied.previousScale
        engine.setSubSpeed(1.0 / applied.previousScale)
        applySubDelay(applied.previousDelay)
    }

    private fun maybeAutomaticSubtitleSync() {
        val enabled = state.settings.subtitleAutoSync
        if (!enabled && syncingAutomatically) cancelAutoSync()
        if (autoSyncJob?.isCompleted == false || state.panel != null || state.liveSync != null ||
            state.autoSyncOffer != null || state.autoSyncError != null || state.subLoading ||
            state.castingTo != null || state.ended || isFinishing || state.inPip ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || !state.hasPlayed ||
            (!audioChecked && !userPickedAudio) || state.durationMs <= 0) return
        val audio = selectedSyncAudio ?: return
        val addon = state.subChoice as? SubChoice.Addon ?: return
        // A CloudStream plugin's subtitle with its own stream is already timed to that video.
        if (pluginSubtitles(state.videoId).any { it.url == addon.subtitle.url }) return
        val file = subtitleFile ?: return
        if (file.lines.size < SubtitleAutoSync.MIN_CUES) return
        val key = currentAutoSyncTarget(file, audio.index).key
        val checked = key to enabled
        if (checked == checkedAutoSync) return
        val saved = savedAutoSync.read(key)
        if (saved != null) {
            checkedAutoSync = checked
            restoreAutoSync(key, saved, showUndo = false)
        } else if (!SubtitleAutoSync.shouldAnalyze(true, enabled, key in attemptedAutoSync, hasSavedTiming = false)) {
            checkedAutoSync = checked
        } else if (!AudioSync.isRunning) {
            checkedAutoSync = checked
            runAutoSync(automatic = true)
        }
    }

    override fun startAutoSync() {
        if (state.settings.subtitleAutoSync) runAutoSync(automatic = false)
    }

    private fun restoreAutoSync(key: String, timing: SubtitleAutoSync.Timing, showUndo: Boolean) {
        if (timing !is SubtitleAutoSync.Timing.Correction) {
            if (showUndo) {
                state.hint = "Keeping current subtitle timing"
                state.hintIcon = 0
            }
            return
        }
        val offer = appliedAutoSync ?: AutoSyncOffer(
            AudioSync.Result(timing.delayMs, timing.scale, 1f, "saved correction"),
            state.subDelayMs,
            state.subTimeScale,
        )
        offerSyncKey = key
        state.autoSyncOffer = offer
        applyAutoSync(remember = false)
        if (!showUndo) dismissAutoSync()
    }

    /** How many of the video's own subtitle tracks the last [embeddedSync] matched. */
    private var embeddedMatches = 0

    /** The subtitle timed against a subtitle track inside the video itself (its Matroska index). */
    private suspend fun embeddedSync(
        target: List<SubtitleFile.Cue>, url: String, headers: Map<String, String>, language: String, onStatus: (String) -> Unit,
    ): AudioSync.Result? {
        embeddedMatches = -1
        onStatus("Reading the video's own subtitle timing…")
        val tracks = EmbeddedSubtitleIndex.tracks(url, headers)
        val ranked = EmbeddedSubtitleIndex.ranked(tracks, language, target.size).take(6)
        if (ranked.isEmpty()) return null
        val results = ranked.mapNotNull { track ->
            kotlinx.coroutines.yield()
            val result = kotlinx.coroutines.withContext(Dispatchers.Default) { ReferenceSync.solve(target, track.cues) }
            android.util.Log.i("HarborSync", "embedded track #${track.number} ${track.codec} ${track.language} (${track.cues.size} lines): " +
                (result?.let { "${it.offsetMs} ms x${it.timeScale} conf ${it.confidence}" } ?: "no match"))
            result
        }
        embeddedMatches = results.size
        val agreed = EmbeddedSubtitleIndex.consensus(results) ?: return null
        return agreed.copy(method = "the subtitles inside this video")
    }

    /**
     * Another subtitle in [current]'s language that fits the video's own subtitle tracks, with its
     * cues and timing; null when the video has no usable tracks or none fits.
     */
    private suspend fun fittingSubtitle(
        current: app.harbor.android.data.Subtitle, url: String, headers: Map<String, String>, onStatus: (String) -> Unit,
    ): Triple<app.harbor.android.data.Subtitle, List<SubtitleFile.Cue>, AudioSync.Result>? {
        val tracks = EmbeddedSubtitleIndex.tracks(url, headers)
        if (EmbeddedSubtitleIndex.ranked(tracks, current.lang, 0).isEmpty()) return null
        val video = videoRelease()
        val others = state.addonSubs.orEmpty().filter {
            it.url != current.url && fits(it) && app.harbor.android.data.AudioChoices.sameLanguage(it.lang, current.lang) &&
                !app.harbor.android.data.SubtitleNames.forced(it)
        }.distinctBy { it.url }
            .sortedByDescending { ReleaseMatch.score(listOfNotNull(it.label, it.release, it.id).joinToString(" "), video) }
            .take(8)
        if (others.isEmpty()) return null
        onStatus("Looking for a ${languageName(current.lang)} subtitle that fits this video…")
        val (season, episode) = seasonEpisode()
        for (other in others) {
            kotlinx.coroutines.yield()
            val cues = runCatching {
                kotlinx.coroutines.withContext(Net.parseDispatcher) { SubtitleFile.load(other.url, other.lang, season, episode).lines }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: continue
            if (cues.size < SubtitleAutoSync.MIN_CUES) continue
            val result = embeddedSync(cues, url, headers, other.lang) {} ?: continue
            return Triple(other, cues, result)
        }
        return null
    }

    /**
     * Auto sync without the audio: the subtitle lined up with another one in the film's language,
     * downloaded from your subtitle sources. A reference made for the playing release is trusted on
     * its own; otherwise two references have to agree. Null when there's no clear answer.
     */
    private suspend fun referenceSync(
        target: List<SubtitleFile.Cue>, targetUrl: String, audioLanguage: String, onStatus: (String) -> Unit,
    ): AudioSync.Result? {
        val language = audioLanguage.ifEmpty { "en" }
        val video = videoRelease()
        fun usable(it: app.harbor.android.data.Subtitle) =
            it.url != targetUrl && fits(it) && app.harbor.android.data.AudioChoices.sameLanguage(it.lang, language) && !app.harbor.android.data.SubtitleNames.forced(it)
        // Your subtitle sources usually fetch only your own languages: if they gave none in the film's
        // language, OpenSubtitles' public Stremio addon (every language, no account) is asked for some.
        val listed = state.addonSubs.orEmpty().filter(::usable)
        val extra = if (listed.size >= 2) emptyList() else openSubtitlesIn(language).filter(::usable)
        val candidates = (listed + extra).distinctBy { it.url }
            .sortedByDescending { ReleaseMatch.score(listOfNotNull(it.label, it.release, it.id).joinToString(" "), video) }
            .take(4)
        if (candidates.isEmpty()) return null
        onStatus("Comparing with ${languageName(language)} subtitles…")
        val (season, episode) = seasonEpisode()
        val found = mutableListOf<Pair<AudioSync.Result, Boolean>>()
        for (ref in candidates) {
            kotlinx.coroutines.yield()
            val cues = runCatching {
                kotlinx.coroutines.withContext(Net.parseDispatcher) { SubtitleFile.load(ref.url, ref.lang, season, episode).lines }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() ?: continue
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ReferenceSync.solve(target, cues) } ?: continue
            val sameRelease = ReleaseMatch.matches(listOfNotNull(ref.label, ref.release, ref.id).joinToString(" "), video)
            if (sameRelease) return result.copy(method = "the ${languageName(language)} subtitle made for this release")
            found += result to sameRelease
            // Two references that agree (same shift within 0.3 s, same frame rate) settle it.
            val agree = found.dropLast(1).firstOrNull { (o, _) ->
                kotlin.math.abs(o.offsetMs - result.offsetMs) <= 300 && kotlin.math.abs(o.timeScale - result.timeScale) < 1e-6
            }
            if (agree != null) return result.copy(
                offsetMs = (agree.first.offsetMs + result.offsetMs) / 2,
                confidence = maxOf(agree.first.confidence, result.confidence),
                method = "two ${languageName(language)} subtitles",
            )
        }
        return null
    }

    /** OpenSubtitles' subtitles for this video in [language], from its public Stremio addon. */
    private suspend fun openSubtitlesIn(language: String): List<app.harbor.android.data.Subtitle> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val kind = if (type == "movie") "movie" else "series"
                val body = app.harbor.android.data.Net.get("https://opensubtitles-v3.strem.io/subtitles/$kind/${state.videoId}.json")
                val list = (app.harbor.android.data.Net.json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject)["subtitles"]
                    as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                list.mapNotNull { e ->
                    val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
                    val url = str("url") ?: return@mapNotNull null
                    val lang = str("lang") ?: return@mapNotNull null
                    if (!app.harbor.android.data.AudioChoices.sameLanguage(lang, language)) return@mapNotNull null
                    app.harbor.android.data.Subtitle(id = str("id"), url = url, lang = lang,
                        label = str("subtitleFileName"), release = str("movieReleaseName"), from = "OpenSubtitles")
                }.take(8)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())
        }


    private fun runAutoSync(automatic: Boolean) {
        if (!automatic) state.panel = null
        if (autoSyncJob?.isCompleted == false) {
            if (!automatic && state.autoSync == null) {
                state.hint = "Subtitle sync is still stopping. Try again in a moment."
                state.hintIcon = 0
            }
            return
        }
        val choice = state.subChoice
        val file = subtitleFile
        val audio = selectedSyncAudio
        fun failure(message: String) {
            if (!automatic || app.harbor.android.data.Moonshine.missingModelLanguage(message) != null ||
                message.contains("Whisper Tiny")) {
                state.autoSyncError = message
            } else {
                state.hint = "Couldn't auto-sync subtitles. $message"
                state.hintIcon = 0
            }
        }
        when {
            choice !is SubChoice.Addon -> return failure("Select a downloaded text subtitle. Embedded tracks keep their timing.")
            state.castingTo != null -> return failure("Auto sync is unavailable while casting.")
            state.subLoading -> return failure("The subtitle is still loading. Try again when it finishes.")
            file == null -> return failure("Couldn't read this subtitle. Try live sync or choose another subtitle.")
            file.lines.size < SubtitleAutoSync.MIN_CUES -> return failure("This subtitle has too few lines to sync.")
            audio == null || state.durationMs <= 0 || preparingPlayback ->
                return failure("The video is still loading. Try again in a moment.")
        }
        val key = currentAutoSyncTarget(file, audio.index).key
        val saved = savedAutoSync.read(key)
        if (!SubtitleAutoSync.shouldAnalyze(automatic, state.settings.subtitleAutoSync, key in attemptedAutoSync, hasSavedTiming = saved != null)) {
            if (saved != null) {
                state.autoSyncError = null
                restoreAutoSync(key, saved, showUndo = !automatic)
            }
            return
        }
        if (state.autoSyncOffer != null) return
        if (AudioSync.isRunning) return failure("Another subtitle sync is still finishing. Try again in a moment.")
        attemptedAutoSync += key
        val track = audio.value
        val audioTrack = if (engine.drawsSubtitles) track.key.substringAfter(':') else (audio.index + 1).toString()
        val audioLanguage = track.language?.let { raw ->
            app.harbor.android.data.Languages.all.firstOrNull { app.harbor.android.data.AudioChoices.sameLanguage(raw, it.code) }?.code
        }.orEmpty().substringBefore('-')
        val attempt = playbackAttempt
        val generation = ++syncGeneration
        val baseDelay = state.subDelayMs
        val baseScale = state.subTimeScale
        val source = state.currentUrl
        val sourceHeaders = headers
        val duration = state.durationMs
        val useSpeech = state.settings.subtitleAutoSyncAsr
        val moonshineLanguage = app.harbor.android.data.Moonshine.resolve(
            state.settings.subtitleMoonshineLanguage, track.language, track.title ?: track.label,
        )
        val speechModelReady = app.harbor.android.data.WhisperModel.state.value.installed ||
            (moonshineLanguage != null && app.harbor.android.data.MoonshineModels.installed(moonshineLanguage))
        val forceSpeech = useSpeech && speechModelReady &&
            ((!automatic && lastFailedSyncKey == key) || state.settings.autoSyncAlwaysSpeech)
        state.autoSyncError = null
        state.autoSync = "Listening to the audio…"
        syncingAutomatically = automatic
        autoSyncDeadline = lifecycleScope.launch {
            kotlinx.coroutines.delay(90_000)
            if (generation == syncGeneration) {
                cancelAutoSync()
                failure("Sync took too long. Try another subtitle or use live sync.")
            }
        }
        autoSyncJob = lifecycleScope.launch {
            try {
                // The video's own subtitles first: when the file indexes them, their timing is this
                // exact cut's, and reading the index takes seconds without listening to anything.
                val embedded = withTimeoutOrNull(12_000) {
                    embeddedSync(file.lines, source, sourceHeaders, choice.subtitle.lang) { if (generation == syncGeneration) state.autoSync = it }
                }
                // The video has its own subtitles and this one fits none of them: it belongs to
                // another cut (or another title). A subtitle in the same language that fits is used instead, timed.
                if (embedded == null && embeddedMatches == 0) {
                    val swap = withTimeoutOrNull(25_000) {
                        fittingSubtitle(choice.subtitle, source, sourceHeaders) { if (generation == syncGeneration) state.autoSync = it }
                    }
                    if (swap != null && generation == syncGeneration && attempt == playbackAttempt && state.subChoice == choice) {
                        val (other, cues, result) = swap
                        val sourceKey = SubtitleAutoSync.sourceKey(state.currentUrl, currentStream?.infoHash, currentStream?.fileIdx)
                        savedAutoSync.write(SubtitleAutoSync.key(metaId, state.videoId, sourceKey, audio.index, cues),
                            SubtitleAutoSync.Timing.Correction(result.offsetMs, result.timeScale))
                        applySubtitle(SubChoice.Addon(other), remember = false)
                        state.hint = "That subtitle doesn't match this video. Switched to one that does."
                        state.hintIcon = 0
                        return@launch
                    }
                }
                val reference = embedded ?: withTimeoutOrNull(15_000) {
                    referenceSync(file.lines, choice.subtitle.url, audioLanguage) { if (generation == syncGeneration) state.autoSync = it }
                }
                val result = reference ?: run {
                    val certificates = kotlinx.coroutines.withContext(Dispatchers.IO) { MpvEngine.caBundle(this@PlayerActivity) }
                    readingSyncAudio = true
                    try {
                        AudioSync.run(source, sourceHeaders, audioTrack, duration, file.lines, cacheDir,
                            onStep = { done, of ->
                                if (generation == syncGeneration) state.autoSync =
                                    if (done < of) "Listening to the audio… ${done + 1} of $of" else "Matching the lines…"
                            },
                            useSpeech = useSpeech, forceSpeech = forceSpeech, audioLanguage = audioLanguage,
                            moonshineLanguage = moonshineLanguage, caFile = certificates,
                            onSpeech = { done, of ->
                                if (generation == syncGeneration) state.autoSync =
                                    if (done < of) "Recognizing speech… ${done + 1} of $of" else "Matching the words…"
                            },
                            onHold = { hold ->
                                runOnUiThread {
                                    if (generation == syncGeneration) {
                                        if (hold && engine.isPlaying) {
                                            heldForSync = true
                                            engine.pause()
                                            state.hint = "Paused while Harbor listens to a few sentences"
                                            state.hintIcon = 0
                                        } else if (!hold) resumeAfterAutoSync()
                                    }
                                }
                            },
                            ensureSpeechResources = {
                                val manager = getSystemService(android.app.ActivityManager::class.java)
                                val memory = android.app.ActivityManager.MemoryInfo()
                                manager?.getMemoryInfo(memory)
                                if (manager != null && memory.availMem < 384L * 1024 * 1024) {
                                    throw AudioSync.Failure("Not enough free memory for speech recognition. Close other apps or try live sync.")
                                }
                            },
                        )
                    } finally {
                        readingSyncAudio = false
                    }
                }
                if (generation != syncGeneration || attempt != playbackAttempt || state.subChoice != choice ||
                    state.subDelayMs != baseDelay || state.subTimeScale != baseScale) return@launch
                lastFailedSyncKey = null
                val decision = SubtitleAutoSync.decide(
                    result, reference != null, state.settings.autoSyncApplyCorrections, baseDelay, baseScale, file.lines.last().endMs,
                    ownTiming = embedded != null,
                )
                when (decision) {
                    SubtitleAutoSync.Decision.Unreliable ->
                        failure("A reliable timing correction couldn't be found. Try another subtitle or use live sync.")
                    SubtitleAutoSync.Decision.Unchanged -> {
                        savedAutoSync.write(key, SubtitleAutoSync.Timing.Keep)
                        // Said after an automatic run too: it showed "Listening to the audio…" for a
                        // minute or more, and ending silently looked like nothing had happened.
                        state.hint = "Subtitle timing is already in sync"
                        state.hintIcon = 0
                    }
                    SubtitleAutoSync.Decision.Review, SubtitleAutoSync.Decision.Apply -> {
                        offerSyncKey = key
                        state.autoSyncOffer = AutoSyncOffer(result, baseDelay, baseScale)
                        if (decision == SubtitleAutoSync.Decision.Apply) applyAutoSync()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: LinkageError) {
                if (generation == syncGeneration) failure("The audio sync engine couldn't load. Try live sync.")
            } catch (e: Exception) {
                if (generation == syncGeneration) {
                    lastFailedSyncKey = key
                    val message = (e as? AudioSync.Failure)?.message
                    // The 32-bit low-tier path tries timing only without an installed Moonshine model.
                    val missingMoonshine = useSpeech && moonshineLanguage != null &&
                        message?.contains("too slow to recognize speech") == true &&
                        app.harbor.android.data.Moonshine.available && !app.harbor.android.data.MoonshineModels.installed(moonshineLanguage)
                    failure(if (missingMoonshine && moonshineLanguage != null) app.harbor.android.data.Moonshine.missingModelMessage(moonshineLanguage)
                        else message ?: "Check the connection, try another subtitle, or use live sync.")
                }
            } finally {
                if (generation == syncGeneration) {
                    autoSyncDeadline?.cancel()
                    state.autoSync = null
                    syncingAutomatically = false
                    resumeAfterAutoSync()
                }
            }
        }
    }

    override fun applyAutoSync() = applyAutoSync(remember = true)

    private fun applyAutoSync(remember: Boolean) {
        val offer = state.autoSyncOffer ?: return
        if (offer.applied) return
        state.subTimeScale = offer.result.timeScale
        engine.setSubSpeed(1.0 / offer.result.timeScale)
        applySubDelay(offer.result.offsetMs)
        val applied = offer.copy(applied = true)
        appliedAutoSync = applied
        state.autoSyncOffer = applied
        if (remember) offerSyncKey?.let { savedAutoSync.write(it, SubtitleAutoSync.Timing.Correction(state.subDelayMs, state.subTimeScale)) }
    }

    override fun undoAutoSync() {
        if (state.autoSyncOffer?.applied != true) return
        clearAppliedAutoSync()
        offerSyncKey?.let { savedAutoSync.write(it, SubtitleAutoSync.Timing.Keep) }
        dismissAutoSync()
    }

    override fun dismissAutoSync() {
        if (state.autoSyncOffer?.applied == false) offerSyncKey?.let { savedAutoSync.write(it, SubtitleAutoSync.Timing.Keep) }
        offerSyncKey = null
        state.autoSyncOffer = null
        state.autoSyncError = null
    }

    private fun resumeAfterAutoSync() {
        if (!heldForSync) return
        heldForSync = false
        if (!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) engine.play()
    }

    override fun cancelAutoSync() {
        ++syncGeneration
        autoSyncDeadline?.cancel()
        if (readingSyncAudio) AudioSync.cancel()
        autoSyncJob?.cancel()
        state.autoSync = null
        state.autoSyncOffer = null
        state.autoSyncError = null
        offerSyncKey = null
        syncingAutomatically = false
        resumeAfterAutoSync()
    }

    /** Lines from the video grow as the engine reads (Media3) or shows (mpv) them. */
    private fun refreshLiveSyncLines() {
        val session = state.liveSync ?: return
        if (!session.fromVideo) return
        val lines = engine.subtitleLines()
        if (lines.size != session.lines.size) session.lines = lines
    }

    override fun liveSyncAlign(line: SubtitleFile.Cue) {
        val session = state.liveSync ?: return
        // The line is being heard now: one more point on the subtitle-to-video map.
        session.points = (session.points.filter { it.lineMs != line.startMs } + SyncPoint(line.startMs, engine.positionMs))
        applyLiveSync(session)
    }

    override fun liveSyncReset() {
        val session = state.liveSync ?: return
        session.points = emptyList()
        applyLiveSync(session)
    }

    override fun liveSyncPlayFrom(line: SubtitleFile.Cue) {
        seekNow(((line.startMs / state.subTimeScale) + state.subDelayMs).toLong().coerceAtLeast(0))
        if (!state.playing) engine.play()
    }

    override fun closeLiveSync(keep: Boolean) {
        val session = state.liveSync ?: return
        if (!keep) {
            if (state.subTimeScale != session.baseScale) setSubTimeScale(session.baseScale)
            applySubDelay(session.baseDelayMs)
        }
        state.liveSync = null
    }

    /**
     * Harbor's text sync: one point is an offset; two far enough apart also fix drift (a frame-rate
     * mismatch), as a subtitle speed. Points too close or too steep keep the latest as an offset.
     */
    private fun applyLiveSync(session: LiveSync) {
        val points = session.points.sortedBy { it.lineMs }
        var scale = session.baseScale
        val delay: Double = when {
            points.isEmpty() -> session.baseDelayMs.toDouble()
            points.size == 1 -> points[0].heardAtMs - points[0].lineMs / scale
            else -> {
                val a = points.first()
                val b = points.last()
                val span = (b.lineMs - a.lineMs).toDouble()
                // Video milliseconds per subtitle millisecond.
                val rate = (b.heardAtMs - a.heardAtMs) / span
                if (span < 3_000 || !rate.isFinite() || kotlin.math.abs(rate * session.baseScale - 1) > 0.05) {
                    val latest = session.points.last()
                    latest.heardAtMs - latest.lineMs / scale
                } else {
                    scale = 1 / rate
                    a.heardAtMs - a.lineMs * rate
                }
            }
        }
        if (scale != state.subTimeScale) setSubTimeScale(scale)
        applySubDelay(delay.toLong())
    }

    override fun setSubTimeScale(scale: Double) {
        appliedAutoSync = null
        cancelAutoSync()
        state.subTimeScale = scale
        engine.setSubSpeed(1.0 / scale)
    }

    override fun setAudioDelay(delayMs: Long) {
        val clamped = delayMs.coerceIn(-5_000, 5_000)
        state.audioDelayMs = clamped
        engine.setAudioDelay(clamped)
    }

    override fun updatePrefs(change: (PlayerPrefs) -> PlayerPrefs) = repository.updatePlayerPrefs(change)

    override fun turnOnAdvisory() {
        repository.updateSettings { it.copy(contentAdvisoryToast = true) }
        loadAdvisory(state.videoId)
    }

    override fun updateSettings(change: (app.harbor.android.data.AppSettings) -> app.harbor.android.data.AppSettings) = repository.updateSettings(change)

    override fun skipSegment() {
        val segment = state.skip ?: return
        // Credits that end before the file does only seek to their end, so what follows them still plays (PC).
        if (SkipPillProgress.outroLeadsToNext(segment, engine.durationMs, state.next != null)) playNext() else seekNow(segment.endMs)
    }

    private fun prepareNextDownload() {
        val next = state.next ?: return
        if (!state.settings.autoDownloadNext || !state.hasPlayed || state.currentUrl.startsWith("file:") && meta == null) return
        val key = "${state.videoId}|${next.id}"
        if (!state.settings.allowFutureEpisodes && app.harbor.android.data.ReleaseCountdowns.upcoming(next.released)) return
        val now = System.currentTimeMillis()
        if (predownloadSatisfied == key || predownloadJob?.isActive == true ||
            predownloadFor == key && now - predownloadAt < 60_000) return
        predownloadFor = key
        predownloadAt = now
        val expectedVideo = state.videoId
        val scope = app.harbor.android.data.AudioChoices.scope(repository)
        val ref = currentRef()
        val show = metaId
        val kind = type
        val title = state.title
        val poster = meta?.poster
        predownloadJob = lifecycleScope.launch {
            try {
                if (!withContext(Dispatchers.IO) { Downloads.hasDownload(applicationContext, show, kind, next.id) }) {
                    val ranked = Playback.preferSource(Playback.ranked(repository.addons.value, kind, next.id, repository.debrid.value, state.settings, accounts = repository.debridAccounts()), ref, repository.debrid.value != null)
                    val ready = Downloads.resolve(ranked, repository) ?: return@launch
                    if (!state.settings.autoDownloadNext || state.videoId != expectedVideo || metaId != show ||
                        app.harbor.android.data.AudioChoices.scope(repository) != scope) return@launch
                    withContext(Dispatchers.IO) {
                        Downloads.enqueue(applicationContext, ready.url, show, kind, next.id, "$title · ${episodeCode(next)}", poster,
                            ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty(), ready.addonId, Playback.streamKey(ready.stream), ready.stream.fileIdentity, ready.stream)
                    }
                }
                predownloadSatisfied = key
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                // The next eligible playback tick can retry source selection.
            }
        }
    }

    override fun downloadEpisode(video: Video) = download(video.id, episodeCode(video), "${state.title} · ${episodeCode(video)}")

    override fun downloadPlaying() {
        val episode = state.episodes.firstOrNull { it.id == state.videoId }
        if (episode != null) downloadEpisode(episode) else download(state.videoId, state.title, state.title)
    }

    private fun download(videoId: String, name: String, title: String) {
        lifecycleScope.launch {
            state.hint = "Finding a download for $name…"
            val show = metaId
            val kind = type
            val poster = meta?.poster
            try {
                if (!withContext(Dispatchers.IO) { Downloads.hasDownload(applicationContext, show, kind, videoId) }) {
                    val ranked = Playback.preferSource(rankedHere(videoId), currentRef(), repository.debrid.value != null)
                    val ready = Downloads.resolve(ranked, repository) ?: error("No downloadable source found")
                    withContext(Dispatchers.IO) {
                        Downloads.enqueue(applicationContext, ready.url, show, kind, videoId, title, poster,
                            ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty(), ready.addonId, Playback.streamKey(ready.stream), ready.stream.fileIdentity, ready.stream)
                    }
                }
                state.hint = if (state.episodes.any { it.id == videoId }) "Episode is in Downloads" else "Saved to Downloads"
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                state.hint = "Couldn't start download"
            }
        }
    }

    override fun playQueued(item: app.harbor.android.data.PlayQueue.Item) {
        if (item.id != queueItemId) queueItemId?.let { app.harbor.android.data.PlayQueue.archive(it, "skipped") }
        queueItemId = null
        state.queueOpen = false
        app.harbor.android.data.PlayQueue.pendingStart.value = item
        startActivity(Intent(this, app.harbor.android.HarborActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
    }

    override fun playNext() {
        app.harbor.android.data.PlayQueue.after(queueItemId)?.let { finishScrobbleForNext(); playQueued(it); return }
        if (waitingForTitle) return
        state.next?.let { next ->
            // Only when playEpisode will really switch: an upcoming episode or a switch under way keeps this one open.
            val switches = !state.nextLoading &&
                (state.settings.allowFutureEpisodes || !app.harbor.android.data.ReleaseCountdowns.upcoming(next.released))
            if (switches) finishScrobbleForNext()
            playEpisode(next)
        }
    }

    override fun playPrevious() {
        if (waitingForTitle) return
        state.previous?.let { playEpisode(it) }
    }

    override fun playEpisode(video: Video) {
        if (state.nextLoading) return
        if (!state.settings.allowFutureEpisodes && app.harbor.android.data.ReleaseCountdowns.upcoming(video.released)) {
            state.hint = "This episode is listed as upcoming. Enable Try future-dated episodes to look for a source."
            return
        }
        state.nextLoading = true
        state.panel = null
        lifecycleScope.launch {
            val debrid = repository.debrid.value
            val settings = state.settings
            // Continuity is always on; an exact choice saved for this episode is more specific.
            val keep = currentAddonId != null
            val remembered = repository.preferredRelease(metaId, video.id)
            // A failed lookup (no network, say) mustn't leave Next locked for the rest of the video.
            val ready = try {
                val local = if (settings.preferOfflineDownloads) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Downloads.localReady(this@PlayerActivity, metaId, type, video.id) } else null
                val prefer = if (keep) null else repository.preferredSource(metaId)
                if (local != null) {
                    saveResume()
                    switchTo(video.id, local, startAt = null)
                    return@launch
                }
                val addons = repository.addons.value
                val accounts = repository.debridAccounts()
                val exact = remembered?.takeIf { !keep || it.videoId == video.id }
                val localTorrent = app.harbor.android.data.TorrentEngine.canPlay(settings)
                // Harbor keeps the addon, quality, release group and dub you chose (or switched to).
                val kept = if (keep) repository.seasonSource(metaId, video.id) ?: currentRef() else null
                suspend fun search(onPartial: (suspend (List<RankedStream>) -> Unit)?) =
                    Playback.ranked(addons, type, video.id, debrid, settings, media3 = engine is ExoEngine, prefer = prefer, preferred = remembered, onPartial = onPartial, accounts = accounts)
                suspend fun finish(ranked: List<RankedStream>) = Playback.best(
                    if (kept != null) Playback.preferSource(ranked, kept, debrid != null, localTorrent) else ranked,
                    debrid, accounts = accounts, preferred = exact, videoId = video.id, settings = settings,
                )
                if (kept == null || exact != null) finish(search(null))
                else Playback.startEarly(
                    lifecycleScope, ::search,
                    settled = { Playback.settledSource(it, kept, addons, type, video.id, debrid != null, settings, localTorrent) },
                    open = { Playback.best(listOf(it), debrid, accounts = accounts, addons = addons, videoId = video.id, settings = settings) },
                    finish = ::finish,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                state.hint = e.message ?: "Couldn't load this episode"
                state.hintIcon = 0
                return@launch
            } finally {
                state.nextLoading = false
            }
            if (ready == null) {
                state.hint = "No source found for ${episodeCode(video)}"
                state.hintIcon = 0
                return@launch
            }
            saveResume()
            repository.seasonPlayed(metaId, video.id, ready.stream, ready.addonId, picked = false)
            switchTo(video.id, ready, startAt = null)
        }
    }

    override fun playRelatedEpisode(meta: Meta, video: Video) {
        if (state.nextLoading) return
        if (!state.settings.allowFutureEpisodes && app.harbor.android.data.ReleaseCountdowns.upcoming(video.released)) {
            state.hint = "This episode is listed as upcoming. Enable Try future-dated episodes to look for a source."
            return
        }
        state.nextLoading = true
        val attempt = playbackAttempt
        val owner = app.harbor.android.data.AudioChoices.scope(repository)
        lifecycleScope.launch {
            try {
                val ranked = Playback.ranked(repository.addons.value, meta.type, video.id, repository.debrid.value,
                    state.settings, accounts = repository.debridAccounts())
                val ready = Playback.best(ranked, repository.debrid.value, accounts = repository.debridAccounts(), settings = state.settings)
                if (attempt != playbackAttempt || owner != app.harbor.android.data.AudioChoices.scope(repository)) return@launch
                if (ready == null) { state.hint = "No source found for this episode"; return@launch }
                saveResume()
                // A new cour gets a fresh player context: track choices and metadata belong to its id.
                state.panel = null
                state.next = null
                state.previous = null
                state.episodes = emptyList()
                state.meta = null
                state.isSeries = false
                startActivity(intent(this@PlayerActivity, ready, meta.type, meta.id, video.id, meta.name))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { state.hint = e.message ?: "Couldn't load this episode" }
            finally { state.nextLoading = false }
        }
    }

    /** The quality badge beside the title and the source the switcher marks as playing. */
    private fun showSource() {
        state.currentStreamKey = currentStreamKey
        state.adSource = currentSource
        state.quality = currentStreamKey?.let { key ->
            Ranking.badges(app.harbor.android.data.Stream(name = key)).firstOrNull { it == "4K" || it.endsWith("p") }
        }
    }

    /** The playing source, for keep-same-source on Next. */
    private var currentStream: app.harbor.android.data.Stream? = null

    // Mirrors PC src/views/player/hooks/use-auto-retry.ts: recovery cannot select another physical file.
    private var exactRecoveryJob: Job? = null

    private var pairedRecoveredAt = 0L

    /** A torrent played through a paired computer goes on where it was after the connection dropped. */
    private fun recoverPaired(message: String? = null): Boolean {
        val stream = currentStream ?: return false
        val url = state.currentUrl
        if (!app.harbor.android.data.TorrentEngine.isPairedUrl(url)) return false
        if (exactRecoveryJob?.isActive == true) return true
        val now = android.os.SystemClock.elapsedRealtime()
        // A file it can't play fails again at once.
        if (message != null && pairedRecoveredAt > 0 && now - pairedRecoveredAt < 15_000) return false
        val attempt = playbackAttempt
        val videoId = state.videoId
        val position = engine.positionMs.takeIf { it > 0 } ?: loadStartMs.takeIf { it > 0 }
        state.error = null
        state.buffering = true
        exactRecoveryJob = lifecycleScope.launch {
            val renewed = app.harbor.android.data.TorrentEngine.renewPaired(url, stream, state.settings)
            if (attempt != playbackAttempt || currentStream !== stream || isFinishing || isDestroyed) return@launch
            exactRecoveryJob = null
            pairedRecoveredAt = android.os.SystemClock.elapsedRealtime()
            if (renewed == null) showError(message ?: "The other device can't be reached.")
            else begin(videoId, renewed, position)
        }
        return true
    }

    private fun recoverExactFile(): Boolean {
        val stream = currentStream?.takeIf { it.fileIdentity != null } ?: return false
        if (exactRecoveryJob?.isActive == true) return true
        val attempt = playbackAttempt
        val videoId = state.videoId
        val position = engine.positionMs.takeIf { it > 0 } ?: loadStartMs.takeIf { it > 0 }
        val offline = currentOffline?.item.takeIf { state.currentUrl.startsWith("file:") }
        state.error = null
        state.hint = "Refreshing the selected file…"
        state.hintIcon = 0
        exactRecoveryJob = lifecycleScope.launch {
            try {
                offline?.let { item -> withContext(Dispatchers.IO) { Downloads.markUnplayable(applicationContext, item) } }
                val ready = Playback.retryExact(stream, repository.debrid.value, currentAddonId, repository.debridAccounts())
                if (attempt == playbackAttempt && currentStream === stream && state.videoId == videoId && !isFinishing && !isDestroyed) {
                    exactRecoveryJob = null
                    switchTo(videoId, ready.copy(auto = autoPicked), position, sourceAttempt)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == playbackAttempt && currentStream === stream && state.videoId == videoId && !isFinishing && !isDestroyed) showError(e.message ?: app.harbor.android.data.ResolveFailure.messageFor("exact-file-unavailable"))
            }
        }
        return true
    }

    private fun currentRef(): Playback.SourceRef =
        Playback.sourceRef(currentStream ?: app.harbor.android.data.Stream(name = currentStreamKey), currentAddonId)

    private fun switchTo(videoId: String, ready: Ready, startAt: Long?, attempt: Int = 0, again: Boolean = false) {
        newSource(ready.auto, attempt, again)
        if (!ready.url.startsWith("file:")) ready.addonId?.let { repository.rememberRelease(metaId, videoId, ready.stream, it) }
        currentStream = ready.stream
        headers = ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty()
        currentAddonId = ready.addonId ?: currentAddonId
        currentStreamKey = Playback.streamKey(ready.stream)
        currentSource = AdSkip.sourceKey(ready.stream)
        rebuffers = 0
        showSource()
        // Another file: other subtitles are now the ones made for it.
        if (state.addonSubs != null) showSubs(state.allAddonSubs)
        if (videoId != state.videoId) {
            // "Off for this video": the next episode tries Anime4K again at its size's level.
            anime4kOffHere = false
        }
        begin(videoId, ready.url, startAt, preferLocal = videoId != state.videoId)
    }

    /** A CloudStream plugin's own subtitles for this episode, only while one of its streams plays. */
    private fun pluginSubtitles(videoId: String): List<app.harbor.android.data.Subtitle> =
        app.harbor.android.data.plugins.PluginSubtitles.get(videoId, listOf(currentStream?.url, currentStream?.infoHash, state.currentUrl))

    /** The other links the plugin gave for this just now; null once none of them is left to try. */
    private fun pluginLinks(videoId: String): List<RankedStream>? {
        if (!metaId.startsWith("plugin:") || !videoId.startsWith("plugin:")) return null
        val plugins = app.harbor.android.data.plugins.PluginBrowse
        val item = plugins.item(metaId.removePrefix("plugin:")) ?: return null
        return plugins.found(item, videoId.removePrefix("plugin:")).map { RankedStream(pluginSource(item), it) }
            .filter { it.stream.playable(false) && !DeadSources.has(it.stream) }.ifEmpty { null }
    }

    /** The plugin in an addon's place. */
    private fun pluginSource(item: app.harbor.android.data.plugins.PluginBrowse.Item) = app.harbor.android.data.Addon(
        "plugin:${item.pluginId}",
        app.harbor.android.data.Manifest(id = "plugin:${item.apiName}", name = item.apiName, logo = app.harbor.android.data.plugins.PluginBrowse.iconOf(item)),
    )

    private suspend fun rankedHere(videoId: String, onPartial: (List<RankedStream>) -> Unit = {}): List<RankedStream> {
        // A CloudStream plugin title: its links come from the plugin, not from Stremio add-ons.
        if (metaId.startsWith("plugin:") && videoId.startsWith("plugin:")) {
            val plugins = app.harbor.android.data.plugins.PluginBrowse
            val item = plugins.item(metaId.removePrefix("plugin:")) ?: return emptyList()
            val source = pluginSource(item)
            fun rank(links: List<app.harbor.android.data.Stream>) = links.map { RankedStream(source, it) }.filter { it.stream.playable(false) }
            // Links arrive one extractor at a time; the list fills in as they do.
            return rank(plugins.links(this, item, videoId.removePrefix("plugin:")) { onPartial(rank(it)) })
        }
        return Playback.ranked(
            repository.addons.value, type, videoId, repository.debrid.value, state.settings, media3 = engine is ExoEngine, preferred = repository.preferredRelease(metaId, videoId),
            accounts = repository.debridAccounts(), onPartial = { onPartial(playableHere(it)) },
        ).let(::playableHere)
    }

    private fun playableHere(list: List<RankedStream>): List<RankedStream> {
        val debrid = repository.debrid.value != null
        val localTorrent = app.harbor.android.data.TorrentEngine.canPlay(state.settings)
        return list.filter { it.stream.playable(debrid, localTorrent) }
    }

    private var sourcesJob: Job? = null

    override fun loadSources() {
        if (sourcesJob?.isActive == true || state.sources != null && metaId.startsWith("plugin:")) return
        // What the sources page found for this shows at once; a search it left half done is finished behind it.
        val known = app.harbor.android.data.SourceMemory.of(type, state.videoId, repository.addons.value, repository.debridAccounts())
        val list = known?.list?.let(::playableHere).orEmpty()
        if (state.sources == null && list.isNotEmpty()) state.sources = list
        if (state.sources.isNullOrEmpty() || known?.complete != true) findSources()
    }

    private fun findSources() {
        val videoId = state.videoId
        sourcesJob?.cancel()
        state.sourcesLoading = true
        sourcesJob = lifecycleScope.launch {
            try {
                var done = false
                val ranked = rankedHere(videoId) { partial ->
                    // A list that's already there only grows: the first addon's few don't take the place of all of them.
                    lifecycleScope.launch { if (!done && state.videoId == videoId && partial.size > state.sources.orEmpty().size) state.sources = partial }
                }
                done = true
                if (state.videoId == videoId && (ranked.isNotEmpty() || state.sources == null)) state.sources = ranked
            } finally {
                if (sourcesJob === coroutineContext[Job]) state.sourcesLoading = false
            }
        }
    }

    override fun refreshSources() {
        if (state.sourcesLoading) return
        app.harbor.android.data.AddonClient.forgetStreams()
        findSources()
    }

    override fun playSource(source: RankedStream) {
        // Null when the last source never opened: the new one then starts from your saved place, not 0:00.
        // Also null after a debrid stand-in clip (StubClip): its position isn't a place in the episode.
        val position = engine.positionMs.takeIf { it > 0 && !playingStub() }
        state.panel = null
        state.hint = "Switching source…"
        state.hintIcon = 0
        lifecycleScope.launch {
            runCatching { Playback.redirected(Playback.resolve(source.stream, repository.debrid.value, source.addon.manifest.id, repository.debridAccounts(), source.selection, state.settings, userPicked = true), sourceAddons(source)) }
                .onSuccess { ready ->
                    val sources = state.sources
                    repository.rememberRelease(metaId, state.videoId, source.stream, source.addon.manifest.id)
                    repository.seasonPlayed(metaId, state.videoId, source.stream, source.addon.manifest.id, picked = true)
                    switchTo(state.videoId, ready, startAt = position)
                    state.sources = sources
                }
                .onFailure { state.hint = it.message ?: "That source didn't open" }
        }
    }

    /** The addons behind this episode's sources, whose hosts the redirect step may follow. */
    private fun sourceAddons(source: RankedStream): List<app.harbor.android.data.Addon> =
        (state.sources.orEmpty().map { it.addon } + source.addon).distinct()

    override fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || CarScreen.shows(this)) return
        state.panel = null
        runCatching { enterPictureInPictureMode(pipParams()) }
    }

    override fun setSleep(minutes: Int?) {
        state.sleepAt = when (minutes) {
            null -> null
            0 -> -1L
            else -> System.currentTimeMillis() + minutes * 60_000L
        }
        state.panel = null
        state.hint = when (minutes) {
            null -> "Sleep timer off"
            0 -> "Pausing at the end of this episode"
            else -> "Pausing in $minutes minutes"
        }
        state.hintIcon = 0
    }

    override fun keepWatching() {
        state.stillWatching = false
        autoAdvanced = 0
        if (state.ended) playNext()
    }

    override fun startOver() = seekNow(0)

    override fun changeBrightness(delta: Float): Float {
        val attrs = window.attributes
        val current = if (attrs.screenBrightness >= 0) attrs.screenBrightness
        else runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
        val next = (current + delta).coerceIn(0.01f, 1f)
        attrs.screenBrightness = next
        window.attributes = attrs
        return next
    }

    override fun changeVolume(delta: Float): Float {
        setPlayerVolume(playerVolume() + delta)
        return volumeLevel
    }

    override fun maxVolume(): Float = engine.maxVolume

    override fun playerVolume(): Float {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        // Re-read when the phone's own buttons changed it since the last swipe (mpv's boost above full stays).
        val device = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max
        if (volumeLevel < 0 || (volumeLevel <= 1f && Math.round(volumeLevel * max) != Math.round(device * max))) volumeLevel = device
        return volumeLevel
    }

    override fun setPlayerVolume(level: Float) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        // Past full phone volume, mpv boosts its own up to the chosen maximum.
        volumeLevel = level.coerceIn(0f, engine.maxVolume)
        state.muted = false
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(volumeLevel.coerceAtMost(1f) * max), 0)
        engine.setVolume(volumeLevel.coerceAtLeast(1f))
        state.volume = volumeLevel.coerceAtMost(1f)
    }

    // ---- "More like this" (views/player/hooks/use-end-screen.ts) ----

    /** The video the recommendations are ready for, and the ones the screen already opened for. */
    private var endPreparing = ""
    private var endPreparedFor = ""
    private var endFiredEarly = ""
    private var endFiredEnd = ""
    private var endEarlySince = 0L

    /**
     * Movies; series only on their final listed episode, as Harbor PC (series-finale.ts). With
     * "On still-airing series", also the latest aired episode while later ones are listed but not out.
     */
    private fun endScreenEligible(): Boolean {
        if (type == "movie") return true
        val episodes = state.episodes
        val current = episodes.firstOrNull { it.id == state.videoId } ?: return false
        val now = System.currentTimeMillis()
        val later = episodes.filter { ep ->
            (ep.season == 0) == (current.season == 0) && ep.id != current.id &&
                compareValuesBy(ep, current, { it.season ?: 0 }, { it.episode ?: 0 }) > 0
        }
        if (later.isEmpty()) return true
        if (!state.settings.moreLikeThisOnAiringSeries) return false
        // Every later episode still to come (a future date, or none yet): this is the latest aired one.
        return later.none { ep -> ep.released?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }?.let { it <= now } == true }
    }

    private fun endScreenTick(position: Long, duration: Long) {
        val settings = state.settings
        val lead = settings.endScreenLeadSec
        val videoId = state.videoId
        // Short clips and stubs never get a recommendation screen.
        if (lead == 0 || duration < 90_000 || state.castingTo != null || state.inPip) return
        val meta = meta ?: return
        if (endPreparing != videoId && endScreenEligible()) {
            endPreparing = videoId
            lifecycleScope.launch {
                val candidates = Recommendations.moreLikeThis(meta, type, repository.tmdbKey.value)
                val watched = if (state.settings.hideWatchedRecommendations)
                    Recommendations.watched(candidates, app.harbor.android.ui.HarborDisplay.watchedIds, repository.tmdbKey.value) else emptySet()
                val list = candidates.filterNot { it.id in watched }
                Recommendations.warm(this@PlayerActivity, listOf(Recommendations.art(meta.background), Recommendations.art(meta.poster)) +
                    list.map { Recommendations.art(it.background ?: it.poster) })
                if (state.videoId != videoId) return@launch
                state.endItems = if (state.settings.hideWatchedRecommendations) list.filterNot { it.id in app.harbor.android.ui.HarborDisplay.watchedIds } else list
                state.endFocused = 0
                endPreparedFor = videoId
            }
        }
        if (endPreparedFor != videoId) return
        val open = state.endScreen
        // Back near the start: a replay or start over. Arm it again, and step aside if it's up.
        if (position in 1 until 30_000) {
            endFiredEarly = ""
            endFiredEnd = ""
            if (open != null) dismissEndScreen()
            return
        }
        val ended = state.ended || (!state.playing && position >= duration - 1_000)
        if (open == EndScreenMode.Shrink && ended) { state.endScreen = EndScreenMode.Full; return }
        if (open != null) return
        if (ended) {
            if (endFiredEnd == videoId) return
            endFiredEnd = videoId
            if (state.endItems.isEmpty()) finish() else openEndScreen(EndScreenMode.Full)
            return
        }
        if (lead <= 0 || lead * 1_000L >= duration || state.endItems.isEmpty()) return
        if (position < duration - lead * 1_000L) { endEarlySince = 0; return }
        // A replay flashes the old near-end position before seeking back; the window must hold.
        if (endEarlySince == 0L) endEarlySince = System.currentTimeMillis()
        if (System.currentTimeMillis() - endEarlySince < 1_500 || endFiredEarly == videoId) return
        endFiredEarly = videoId
        openEndScreen(EndScreenMode.Shrink)
    }

    private fun openEndScreen(mode: EndScreenMode) {
        state.panel = null
        state.controlsVisible = false
        state.endScreen = mode
    }

    override fun dismissEndScreen() {
        state.endScreen = null
        state.endCountdown = null
        shrinkVideo(0f, 0f, 1f)
    }

    override fun endScreenPlay(meta: Meta) = leaveFor(meta, play = true)
    override fun endScreenInfo(meta: Meta) = leaveFor(meta, play = false)

    private fun leaveFor(meta: Meta, play: Boolean) {
        repository.pendingOpen.value = meta to play
        startActivity(Intent(this, app.harbor.android.HarborActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        finish()
    }

    override fun shrinkVideo(left: Float, bottom: Float, scale: Float) {
        val view = engine.view
        view.pivotX = 0f
        view.pivotY = view.height.toFloat()
        view.animate().scaleX(scale).scaleY(scale).translationX(left).translationY(-bottom)
            .setDuration(340).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
    }

    override fun toggleMute() {
        state.muted = !state.muted
        // Only the player's own volume: the device's stays where you left it.
        engine.setVolume(if (state.muted) 0f else volumeLevel.coerceAtLeast(1f))
    }

    override fun setVolumeLevel(level: Float) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        state.volume = level.coerceIn(0f, 1f)
        state.muted = false
        volumeLevel = state.volume
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(state.volume * max), 0)
        engine.setVolume(1f)
    }

    override fun reportAd(ranges: List<Pair<Long, Long>>, onDone: (Boolean) -> Unit) {
        val content = AdSkip.contentKey(state.videoId)
        val source = currentSource
        lifecycleScope.launch { onDone(AdSkip.report(content, source, ranges)) }
    }

    override fun retry() {
        if (waitingForTitle || preparingSource) return
        if (recoverExactFile() || recoverPaired()) return
        playbackJob?.cancel()
        mpvSwitchJob?.cancel()
        (engine as? ExoEngine)?.cancelSourcePreparation()
        cancelAutoSync()
        offlineRecovery = false
        playbackAttempt++
        fallbackPending = false
        triedMpv = engine is MpvEngine
        val position = engine.positionMs.takeIf { it > 0 }
            ?: if (state.settings.resumePlayback) repository.resumeFor(state.videoId, metaId) else 0L
        state.error = null
        state.buffering = true
        loadStartMs = position
        val attempt = playbackAttempt
        preparingPlayback = true
        val filename = currentStream?.behaviorHints?.filename
        playbackJob = lifecycleScope.launch {
            (engine as? ExoEngine)?.prepareSource(state.currentUrl, headers, filename)?.join()
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (attempt != playbackAttempt || isFinishing || isDestroyed) return@launch
            loadedVideoId = state.videoId
            preparingPlayback = false
            loadVideo(state.currentUrl, headers, position, filename)
        }
    }

    // ---- Picture-in-picture and lifecycle ----

    private fun pipParams(): PictureInPictureParams {
        val size = engine.videoSize
        val ratio = if (size != null) {
            Rational(size.first, size.second).let {
                // Android rejects ratios outside 1:2.39 .. 2.39:1.
                when {
                    it.toFloat() > 2.39f -> Rational(239, 100)
                    it.toFloat() < 0.42f -> Rational(100, 239)
                    else -> it
                }
            }
        } else Rational(16, 9)
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(state.playing && !CarScreen.shows(this))
        return builder.build()
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters on its own (auto-enter); older versions need asking.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S && state.playing) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        state.inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) cancelAutoSync()
        if (!isInPictureInPictureMode && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            // The picture-in-picture window was closed: the player goes, nothing else opens.
            pipClosed = true
            finish()
        }
    }

    private var pipClosed = false

    /**
     * The player runs in Harbor's own task, but Android moves it to a task of its own for
     * picture-in-picture. Leaving it from there would land on the home screen, so Harbor comes back.
     */
    override fun finish() {
        room.stop()
        mediaSession?.release()
        app.harbor.android.data.devices.RemoteControl.run { if (player === remotePlayer) player = null }
        mediaSession = null
        heldForSync = false
        cancelAutoSync()
        if (isTaskRoot && !pipClosed) {
            runCatching {
                startActivity(Intent(this, app.harbor.android.HarborActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
        super.finish()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) overridePendingTransition(app.harbor.android.R.anim.player_stay, app.harbor.android.R.anim.player_out)
    }

    /** The page before shows the same Connecting screen: sliding a second one over it looked like a mistake. */
    private fun fadeInAndOut() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, app.harbor.android.R.anim.player_in, app.harbor.android.R.anim.player_stay)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, app.harbor.android.R.anim.player_stay, app.harbor.android.R.anim.player_out)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(app.harbor.android.R.anim.player_in, app.harbor.android.R.anim.player_stay)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!::engine.isInitialized) return
        if (!isInPictureInPictureMode) heldForSync = false
        cancelAutoSync()
        captures.stopGif(keep = true)
        saveResume()
        if (isFinishing) {
            val cid = msConnectionId
            val iid = msItemId
            val sid = msSessionId
            if (!cid.isNullOrBlank() && !iid.isNullOrBlank() && !sid.isNullOrBlank()) {
                val pid = repository.activeProfile.value?.id ?: app.harbor.android.data.MAIN_PROFILE
                app.harbor.android.data.mediaserver.MediaServerProgressSync.stopSession(applicationContext, pid, cid, iid, sid, nowMs())
            }
        }
        if (!isInPictureInPictureMode && state.castingTo == null) engine.pause()
    }

    // ---- Chromecast ----

    private val castListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = startCasting(session)
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = startCasting(session)
        override fun onSessionEnded(session: CastSession, error: Int) = endCasting()
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            state.hint = "Couldn't connect to the Chromecast"
            state.hintIcon = 0
        }
        override fun onSessionEnding(session: CastSession) {
            session.remoteMediaClient?.approximateStreamPosition?.takeIf { it > 0 }?.let { remotePositionMs = it }
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumeFailed(session: CastSession, error: Int) {}
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }

    private val remoteCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
            state.castPlaying = client.isPlaying || client.isBuffering
        }
    }

    private fun setUpCast() {
        castContext = runCatching { CastContext.getSharedInstance(this) }.getOrNull() ?: return
        val sessions = castContext!!.sessionManager
        sessions.addSessionManagerListener(castListener, CastSession::class.java)
        // Opened while already connected: send this video straight to the TV.
        sessions.currentCastSession?.takeIf { it.isConnected }?.let { session -> ticker.post { startCasting(session) } }
    }

    private fun startCasting(session: CastSession) {
        if (waitingForTitle) return
        if (preparingSource) {
            pendingCastSession = session
            return
        }
        val client = session.remoteMediaClient ?: return
        // A downloaded file lives on this phone: the Chromecast can only play the source it came from.
        val castUrl = state.currentUrl.takeUnless { it.startsWith("file:") || it.startsWith("content:") } ?: onlineUrl
        if (castUrl == null) {
            state.hint = "Downloaded files can't be cast"
            state.hintIcon = 0
            return
        }
        remotePositionMs = engine.positionMs
        engine.pause()
        // The Chromecast fetches the stream itself; addons that need special headers won't play there.
        CastLoader.load(client, CastItem(castUrl, state.title, state.episodeLine, meta?.poster, engine.positionMs))
        // One callback and listener per cast: the last session's come off first, and endCasting removes them.
        castListeners()
        client.registerCallback(remoteCallback)
        client.addProgressListener(castProgress, 1_000)
        castClient = client
        heldForSync = false
        cancelAutoSync()
        state.castingTo = session.castDevice?.friendlyName ?: "your TV"
        state.castPlaying = true
        state.panel = null
        mediaSession?.withdraw()
    }

    private var castClient: RemoteMediaClient? = null

    // ---- Audio focus (Media3 handles its own; mpv needs it here) ----

    /** Headphones pulled out or Bluetooth gone: pause rather than play out loud. */
    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: android.content.Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && state.castingTo == null) engine.pause()
        }
    }
    private var focusRequest: android.media.AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private val focusChange = AudioManager.OnAudioFocusChangeListener { change ->
        if (engine.name != "mpv") return@OnAudioFocusChangeListener
        when (change) {
            // Lost for good (another media app took over): give the request up too, so pressing play
            // asks for the audio again. Keeping it made holdAudioFocus() return early from then on, so
            // Harbor played on top of the other app and calls no longer paused it.
            AudioManager.AUDIOFOCUS_LOSS -> { engine.pause(); dropAudioFocus() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (engine.isPlaying || engine.wantsPlay) { resumeOnFocusGain = true; engine.pause() }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) { resumeOnFocusGain = false; if (!CarScreen.covered(this)) engine.play() }
        }
    }

    private fun holdAudioFocus() {
        if (engine.name != "mpv" || focusRequest != null) return
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val request = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build(),
            )
            .setOnAudioFocusChangeListener(focusChange, android.os.Handler(mainLooper))
            .build()
        if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focusRequest = request
    }

    private fun dropAudioFocus() {
        focusRequest?.let { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it) }
        focusRequest = null
        resumeOnFocusGain = false
    }
    private val castProgress = RemoteMediaClient.ProgressListener { progress, _ -> if (progress > 0) remotePositionMs = progress }

    private fun castListeners() {
        castClient?.let { c -> runCatching { c.unregisterCallback(remoteCallback); c.removeProgressListener(castProgress) } }
        castClient = null
    }

    private fun endCasting() {
        castListeners()
        if (state.castingTo == null) return
        state.castingTo = null
        // Carry on here from where the TV got to.
        seekNow(remotePositionMs)
        // Only resume here when the player is on screen (or in picture-in-picture), not in the background.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || isInPictureInPictureMode) engine.play()
        syncMediaSession()
    }

    /** Where playback is: the Chromecast's position while casting, else this player's. */
    private fun nowMs() = if (state.castingTo != null) remotePositionMs else engine.positionMs

    override fun castTogglePlay() {
        castContext?.sessionManager?.currentCastSession?.remoteMediaClient?.togglePlayback()
    }

    override fun castSeekBy(deltaMs: Long) {
        val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        val target = (client.approximateStreamPosition + deltaMs).coerceAtLeast(0)
        client.seek(MediaSeekOptions.Builder().setPosition(target).build())
    }

    override fun stopCasting() {
        castContext?.sessionManager?.endCurrentSession(true)
    }

    // ---- System media session (mirrors Harbor PC src/lib/media-session.ts) ----

    private val mediaSessionCallbacks = object : PlaybackMediaSession.Callbacks {
        override fun isCasting(): Boolean = state.castingTo != null
        override fun isLocked(): Boolean = state.locked

        override fun onPlay() {
            if (CarScreen.covered(this@PlayerActivity)) return
            if (!::engine.isInitialized || waitingForTitle || state.castingTo != null) return
            heldForSync = false
            if (preparingPlayback) {
                pauseRequestedWhilePreparing = false
                return
            }
            if (roomTakes(play = true)) return
            if (engine.ended) seekNow(0)
            engine.play()
            resumeOnFocusGain = false
        }

        override fun onPause() {
            if (!::engine.isInitialized || waitingForTitle || state.castingTo != null) return
            heldForSync = false
            if (preparingPlayback) {
                pauseRequestedWhilePreparing = true
                state.playing = false
                return
            }
            if (roomTakes(play = false)) return
            engine.pause()
            resumeOnFocusGain = false
        }

        override fun onTogglePlay() {
            if (!::engine.isInitialized || state.castingTo != null || CarScreen.covered(this@PlayerActivity)) return
            togglePlay()
        }

        override fun onSeekTo(positionMs: Long) {
            if (!::engine.isInitialized || waitingForTitle || state.castingTo != null) return
            val duration = engine.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
            seekTo(positionMs.coerceIn(0, duration))
        }

        override fun onSkipBy(deltaMs: Long) {
            if (!::engine.isInitialized || waitingForTitle || state.castingTo != null) return
            seekBy(deltaMs)
        }

        override fun onSkipToNext() {
            if (!::engine.isInitialized || state.castingTo != null) return
            playNext()
        }

        override fun onSkipToPrevious() {
            if (!::engine.isInitialized || state.castingTo != null) return
            playPrevious()
        }

        override fun onStop() {
            if (!::engine.isInitialized || state.castingTo != null) return
            engine.pause()
            finish()
        }
    }

    /** Your Devices: a paired device's remote. It uses the same doors as the media notification. */
    private val remotePlayer = object : app.harbor.android.data.devices.RemotePlayer {
        private val usable get() = ::engine.isInitialized && !state.locked && state.castingTo == null && !CarScreen.covered(this@PlayerActivity)
        override fun now(): app.harbor.android.data.devices.RemoteNow {
            val episode = episodeOnScreen()
            return app.harbor.android.data.devices.RemoteNow(
                title = state.title.ifEmpty { "Harbor" }, poster = meta?.poster ?: meta?.background, mediaId = metaId.ifEmpty { null },
                season = episode?.season, episode = episode?.episode, episodeName = episode?.title,
                positionSec = state.positionMs / 1000.0, durationSec = state.durationMs.coerceAtLeast(0) / 1000.0,
                playing = !state.ended && (state.playing || state.buffering && ::engine.isInitialized && engine.wantsPlay),
                volume = state.volume.toDouble(), muted = state.muted, speed = state.speed.toDouble(),
                hasNext = state.next != null, hasPrevious = state.previous != null,
                subtitlesOn = state.subChoice != SubChoice.Off,
                canToggleSubtitles = state.subChoice != SubChoice.Off || lastRemoteSub != null || state.embeddedSubs.isNotEmpty() || !state.addonSubs.isNullOrEmpty(),
            )
        }
        override fun play() = mediaSessionCallbacks.onPlay()
        override fun pause() = mediaSessionCallbacks.onPause()
        override fun toggle() = mediaSessionCallbacks.onTogglePlay()
        override fun seek(positionMs: Long) = mediaSessionCallbacks.onSeekTo(positionMs)
        override fun setVolume(volume: Float) { if (usable) setVolumeLevel(volume) }
        override fun setMuted(muted: Boolean) { if (usable && state.muted != muted) toggleMute() }
        override fun next() = mediaSessionCallbacks.onSkipToNext()
        override fun previous() = mediaSessionCallbacks.onSkipToPrevious()
        override fun setSpeed(speed: Float) { if (usable) this@PlayerActivity.setSpeed(speed) }
        override fun setSleep(minutes: Int?) = this@PlayerActivity.setSleep(minutes)
        override fun toggleSubtitles() {
            if (!usable) return
            val on = state.subChoice
            if (on != SubChoice.Off) { lastRemoteSub = on; selectSubtitle(SubChoice.Off) }
            else (lastRemoteSub ?: state.embeddedSubs.firstOrNull()?.let { SubChoice.Embedded(it.key) } ?: state.addonSubs?.firstOrNull()?.let { SubChoice.Addon(it) })?.let(::selectSubtitle)
        }
    }
    private var lastRemoteSub: SubChoice? = null

    private var episodeOf: Pair<Any?, String>? = null
    private var episodeFound: app.harbor.android.data.Video? = null

    /** The episode on screen, looked up once: it is asked for several times a second, and a show can have a thousand. */
    private fun episodeOnScreen(): app.harbor.android.data.Video? {
        val videos = meta?.videos
        if (episodeOf?.first !== videos || episodeOf?.second != state.videoId) {
            episodeOf = videos to state.videoId
            episodeFound = videos?.firstOrNull { it.id == state.videoId }
        }
        return episodeFound
    }

    private fun syncMediaSession() {
        val session = mediaSession ?: return
        if (!::engine.isInitialized) return
        if (state.castingTo != null || state.ended || engine.ended || state.error != null ||
            waitingForTitle || preparingPlayback || isFinishing || isDestroyed
        ) {
            session.withdraw()
            return
        }
        val currentEpisode = episodeOnScreen()
        val artUrl = currentEpisode?.thumbnail?.takeIf { it.isNotBlank() }
            ?: meta?.background?.takeIf { it.isNotBlank() }
            ?: meta?.poster?.takeIf { it.isNotBlank() }
        session.update(
            PlaybackMediaSessionPolicy.StateSnapshot(
                playing = engine.isPlaying,
                buffering = state.buffering && engine.wantsPlay,
                ended = state.ended,
                title = state.title,
                subtitle = state.episodeLine ?: state.year,
                artUrl = artUrl,
                durationMs = engine.durationMs,
                positionMs = shownPosition(engine.positionMs),
                bufferedMs = engine.bufferedMs,
                speed = state.speed,
                hasNext = state.next != null || app.harbor.android.data.PlayQueue.after(queueItemId) != null,
                hasPrevious = state.previous != null,
            ),
        )
    }

    override fun onDestroy() {
        room.stop()
        scrobbleHandler.removeCallbacks(scrobbleSettled)
        mediaSession?.release()
        app.harbor.android.data.devices.RemoteControl.run { if (player === remotePlayer) player = null }
        mediaSession = null
        if (!state.tv) repository.profilePresence.update()
        p2pStatsJob?.cancel()
        activeTorrentRef?.let { ref ->
            activeTorrentRef = null
            val settings = state.settings
            repository.appScope.launch(Dispatchers.IO) {
                app.harbor.android.data.TorrentEngine.onPlaybackEnded(ref.infoHash, settings)
            }
        }
        cancelAutoSync()
        externalAudio.release()
        castContext?.sessionManager?.removeSessionManagerListener(castListener, CastSession::class.java)
        castListeners()
        ticker.removeCallbacks(tick)
        ticker.removeCallbacks(settleSeek)
        ticker.removeCallbacks(hideSeekPreview)
        if (::engine.isInitialized) {
            stopScrobble()
            saveResume()
            runCatching { unregisterReceiver(noisy) }
            dropAudioFocus()
            engine.listener = null
            val engineReleased = CompletableDeferred<Unit>()
            val previewsReleased = CompletableDeferred<Unit>()
            boost.close()
            engine.release { engineReleased.complete(Unit) }
            previews.release { previewsReleased.complete(Unit) }
            releaseDownloads(releasingEngines.toList() + engineReleased + previewsReleased)
        } else {
            releaseDownloads(emptyList())
        }
        super.onDestroy()
    }

    private fun releaseDownloads(readers: List<Deferred<Unit>>, obsolete: List<OfflineFile>? = null) {
        val context = applicationContext
        val playback = downloadPlayback
        repository.appScope.launch(Dispatchers.IO) {
            readers.forEach { it.await() }
            runCatching { Downloads.release(context, playback, obsolete) }
        }
    }

    // ---- Trackers (Trakt, Simkl) ----

    private fun scrobbleTarget(): Scrobble? {
        val video = meta?.videos?.firstOrNull { it.id == state.videoId }
        return Scrobble.of(
            metaId, type, state.videoId, video?.season, video?.episode, meta?.name, meta?.year?.toIntOrNull(),
            videoImdb = video?.imdbId, imdbSeason = video?.imdbSeason, imdbEpisode = video?.imdbEpisode,
            absoluteEpisode = video?.absoluteEpisode, episodeTitle = video?.title, released = video?.released,
        )
    }

    private fun progressPercent(): Double {
        val duration = progressLength().takeIf { it > 0 } ?: return 0.0
        return (nowMs() * 100.0 / duration).coerceIn(0.0, 100.0)
    }

    private val scrobbleHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var scrobblePending = false
    private val scrobbleSettled = Runnable {
        scrobblePending = false
        if (isFinishing || isDestroyed || !::engine.isInitialized || preparingPlayback) return@Runnable
        if (state.playing) scrobble("start") else if (!engine.ended) scrobble("pause")
    }

    /** "start" when playback begins or resumes, "pause" when it stops; the session drops repeats. */
    private fun scrobble(action: String) {
        if (playingStub()) return
        val duration = engine.durationMs.takeIf { it > 0 } ?: return
        val step = if (action == "start") scrobbleTarget()?.let { scrobbleSession.play(it, progressPercent(), duration / 1000.0) }
        else scrobbleSession.pause(progressPercent())
        step?.let(repository::scrobble)
    }

    /** Played to the end: "stop" with how far it got. */
    private fun endScrobble() {
        if (playingStub()) return
        scrobbleSession.ended(progressPercent())?.let(repository::scrobble)
    }

    /** Leaving the video: "stop" at 100% once 90% was reached (watched), else "pause" so it stays resumable. */
    private fun stopScrobble() {
        // A play/pause still settling is sent first, so "stop" follows a "start".
        if (scrobblePending) {
            scrobbleHandler.removeCallbacks(scrobbleSettled)
            scrobblePending = false
            if (::engine.isInitialized && state.playing) scrobble("start")
        }
        scrobbleSession.close(progressPercent())?.let(repository::scrobble)
    }

    /**
     * Going on to the next episode (Next, Up next, skipping the credits): from 85% the episode
     * counts as finished, as PC's end prompt does, so skipping a long ending still records the watch.
     */
    private fun finishScrobbleForNext() {
        if (!::engine.isInitialized || playingStub()) return
        if (scrobblePending) {
            scrobbleHandler.removeCallbacks(scrobbleSettled)
            scrobblePending = false
            if (state.playing) scrobble("start")
        }
        scrobbleSession.close(progressPercent(), app.harbor.android.data.TrackerPolicy.NEXT_EPISODE_FINISH_PCT)?.let(repository::scrobble)
    }

    /** The debrid service's stand-in clip rather than the title (StubClip): nothing about it is kept. */
    private fun playingStub(): Boolean {
        return StubClip.isStub(engine.durationMs, meta?.runtime)
    }

    private var stubNoticeFor = ""

    /** Says so once per source and opens the sources, so another one can be picked. */
    private fun noticeStub() {
        val key = state.videoId + "|" + state.currentUrl
        if (stubNoticeFor == key) return
        stubNoticeFor = key
        // Autoplay goes straight on to a source that's ready, cached ones first, from your saved place and not the stand-in clip's.
        if (autoPicked) {
            markDead(stub = true)
            nextSource(null, cachedFirst = true)
            return
        }
        if (currentStream?.fileIdentity != null) {
            showError(app.harbor.android.data.ResolveFailure.messageFor("stub-or-error-video"))
            return
        }
        state.hint = "This source isn't ready yet: your debrid service is still downloading it. Pick another source."
        state.hintIcon = 0
        state.panel = Panel.Sources
        loadSources()
    }

    private fun saveResume() {
        if (playingStub()) return
        if (!ResumeGuard.canSave(preparingPlayback, waitingForTitle, loadedVideoId, state.videoId)) return
        val duration = progressLength().takeIf { it > 0 } ?: return
        if (state.videoId.isNotEmpty()) {
            val pos = nowMs()
            repository.saveResume(state.videoId, pos, duration, meta, meta?.videos?.firstOrNull { it.id == state.videoId }, currentStream?.fileIdentity)
            syncStremio()
            val pid = repository.activeProfile.value?.id ?: app.harbor.android.data.MAIN_PROFILE
            app.harbor.android.data.plugins.PluginHistory.played(pid, metaId, state.videoId, pos, duration, server = playedServer())
            app.harbor.android.data.mediaserver.MediaServerProgressSync.report(
                context = applicationContext,
                profileId = pid,
                metaId = metaId,
                videoId = state.videoId,
                type = type,
                positionMs = pos,
                durationMs = duration,
                paused = !engine.isPlaying,
                watched = state.ended,
            )
        }
    }

    private var stremioSyncedAt = 0L
    private var resumeCheckpointAt = 0L

    /** A disk-only save of your place while playing (PC use-resume-autosave.ts). */
    private fun checkpointResume() {
        resumeCheckpointAt = System.currentTimeMillis()
        if (playingStub()) return
        if (!ResumeGuard.canSave(preparingPlayback, waitingForTitle, loadedVideoId, state.videoId)) return
        val duration = progressLength().takeIf { it > 0 } ?: return
        repository.checkpointResume(state.videoId, nowMs(), duration, meta, meta?.videos?.firstOrNull { it.id == state.videoId })
        app.harbor.android.data.plugins.PluginHistory.played(repository.activeProfile.value?.id ?: app.harbor.android.data.MAIN_PROFILE, metaId, state.videoId, nowMs(), duration, checkpoint = true, server = playedServer())
    }

    private fun playedServer(): String? = currentStream?.takeIf { state.hasPlayed && metaId.startsWith("plugin:") }
        ?.also(app.harbor.android.data.plugins.PluginServers::worked)?.let(app.harbor.android.data.plugins.PluginServers::of)

    /** Your place in this title, written to your Stremio library too (StremioSync), as Harbor PC does. */
    private fun syncStremio() {
        if (playingStub()) return
        val account = repository.account.value ?: return
        // In Nuvio mode, progress belongs to the Nuvio account instead.
        if (repository.accounts.shared.value.provider == "nuvio") return
        if (!ResumeGuard.canSave(preparingPlayback, waitingForTitle, loadedVideoId, state.videoId)) return
        val duration = progressLength().takeIf { it > 0 } ?: return
        if (state.videoId.isEmpty()) return
        stremioSyncedAt = System.currentTimeMillis()
        val episodes = meta?.videos.orEmpty().filter { (it.season ?: 0) >= 1 }
        val last = episodes.maxWithOrNull(compareBy({ it.season }, { it.episode }))?.id == state.videoId
        app.harbor.android.data.StremioSync.record(
            account.authKey, metaId, type, meta?.name ?: state.title, meta?.poster,
            state.videoId.takeIf { it != metaId }, nowMs(), duration, last,
        )
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // The theme (Theme.Harbor.Player) already draws under the camera cutout; this keeps older paths in step.
            window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_AUTO = "auto"
        /** One real seek this long after the last press of a run. */
        private const val SEEK_SETTLE_MS = 200L
        private const val SUBTITLE_GLIDE_MS = 240f
        const val EXTRA_QUEUE_ITEM = "queueItem"
        private const val EXTRA_TYPE = "type"
        private const val EXTRA_META = "meta"
        private const val EXTRA_METADATA = "metadata"
        private const val EXTRA_VIDEO = "video"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_HEADERS = "headers"
        private const val EXTRA_ADDON = "addon"
        private const val EXTRA_STREAM_KEY = "streamKey"
        private const val EXTRA_SOURCE = "adSource"
        private const val EXTRA_STREAM_TITLE = "streamTitle"
        private const val EXTRA_STREAM_DATA = "streamData"
        private const val EXTRA_SUBTITLES = "subtitles"
        private const val EXTRA_MS_CONNECTION = "msConnection"
        private const val EXTRA_MS_ITEM = "msItem"
        private const val EXTRA_MS_SESSION = "msSession"
        private val headerSerializer = MapSerializer(String.serializer(), String.serializer())
        private val subtitlesSerializer = kotlinx.serialization.builtins.ListSerializer(ExternalSubtitleTrack.serializer())

        fun intent(
            context: Context,
            ready: Ready,
            type: String,
            metaId: String,
            videoId: String,
            title: String,
            meta: Meta? = null,
            subtitles: List<ExternalSubtitleTrack> = emptyList(),
            msConnectionId: String? = null,
            msItemId: String? = null,
            msSessionId: String? = null,
        ): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_URL, ready.url)
                .putExtra(EXTRA_AUTO, ready.auto)
                .putExtra(EXTRA_TYPE, type)
                .putExtra(EXTRA_META, metaId)
                .putExtra(EXTRA_METADATA, meta?.let { Net.json.encodeToString(Meta.serializer(), it) })
                .putExtra(EXTRA_VIDEO, videoId)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ADDON, ready.addonId)
                .putExtra(EXTRA_STREAM_KEY, Playback.streamKey(ready.stream))
                .putExtra(EXTRA_STREAM_DATA, Net.json.encodeToString(app.harbor.android.data.Stream.serializer(), ready.stream))
                .putExtra(EXTRA_SOURCE, AdSkip.sourceKey(ready.stream))
                .putExtra(EXTRA_STREAM_TITLE, ready.stream.title ?: ready.stream.description)
                .putExtra(EXTRA_HEADERS, Net.json.encodeToString(headerSerializer, ready.stream.behaviorHints?.proxyHeaders?.request.orEmpty()))
                .apply {
                    if (subtitles.isNotEmpty()) putExtra(EXTRA_SUBTITLES, Net.json.encodeToString(subtitlesSerializer, subtitles))
                    if (!msConnectionId.isNullOrBlank()) putExtra(EXTRA_MS_CONNECTION, msConnectionId)
                    if (!msItemId.isNullOrBlank()) putExtra(EXTRA_MS_ITEM, msItemId)
                    if (!msSessionId.isNullOrBlank()) putExtra(EXTRA_MS_SESSION, msSessionId)
                }
    }
}

/** The episode after `videoId` in airing order; specials only follow specials. */
internal fun nextAfter(videos: List<Video>, videoId: String): Video? {
    val current = videos.firstOrNull { it.id == videoId } ?: return null
    val ordered = videos.filter { (it.season == 0) == (current.season == 0) }
        .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
    return ordered.getOrNull(ordered.indexOf(current) + 1)
}

/** The episode before `videoId` in airing order; specials only precede specials. */
internal fun previousBefore(videos: List<Video>, videoId: String): Video? {
    val current = videos.firstOrNull { it.id == videoId } ?: return null
    val ordered = videos.filter { (it.season == 0) == (current.season == 0) }
        .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
    return ordered.getOrNull(ordered.indexOf(current) - 1)
}

private fun sameLanguage(a: String?, b: String?): Boolean {
    if (a.isNullOrBlank() || b.isNullOrBlank()) return false
    fun iso3(code: String) = runCatching { Locale.forLanguageTag(code).isO3Language }.getOrNull()?.ifEmpty { null }
        ?: runCatching { Locale(code).isO3Language }.getOrNull() ?: code.lowercase()
    // Bibliographic codes some addons use ("fre", "ger") map to the terminology ones.
    val alias = mapOf("fre" to "fra", "ger" to "deu", "dut" to "nld", "chi" to "zho", "cze" to "ces", "gre" to "ell", "per" to "fas", "rum" to "ron", "slo" to "slk", "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "geo" to "kat", "ice" to "isl", "mac" to "mkd", "may" to "msa", "wel" to "cym")
    val x = iso3(a).let { alias[it] ?: it }
    val y = iso3(b).let { alias[it] ?: it }
    return x == y
}

internal object SubtitleAutoSync {
    const val MIN_CUES = 4
    private const val MAX_DELAY_MS = 180_000L
    private const val MIN_SHIFT_MS = 250

    sealed interface Timing {
        data class Correction(val delayMs: Long, val scale: Double) : Timing
        data object Keep : Timing
    }

    enum class Decision { Unreliable, Unchanged, Review, Apply }

    fun sourceKey(url: String, infoHash: String?, fileIndex: Int?): String =
        if (infoHash.isNullOrBlank() || url.startsWith("file:") || url.startsWith("content:")) "url:$url"
        else "torrent:${infoHash.lowercase()}:${fileIndex ?: 0}"

    fun key(metaId: String, videoId: String, source: String, audioIndex: Int, cues: List<SubtitleFile.Cue>): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        val length = java.nio.ByteBuffer.allocate(Int.SIZE_BYTES)
        fun append(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            hash.update(length.putInt(0, bytes.size).array())
            hash.update(bytes)
        }
        listOf(metaId, videoId, source, audioIndex.toString()).forEach(::append)
        for (cue in cues) {
            append(cue.startMs.toString())
            append(cue.endMs.toString())
            append(cue.text)
        }
        return hash.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun validTiming(delayMs: Long, scale: Double) = delayMs in -MAX_DELAY_MS..MAX_DELAY_MS && scale in 0.5..1.5

    fun decide(
        result: AudioSync.Result, referenceOnly: Boolean, applyEstimates: Boolean,
        baseDelay: Long, baseScale: Double, lastCueMs: Long,
        /** Timed against the video's own subtitles: this cut's exact timing, so it applies like heard words. */
        ownTiming: Boolean = false,
    ): Decision {
        if (!validTiming(result.offsetMs, result.timeScale) || result.confidence !in 0f..1f) return Decision.Unreliable
        val delayChange = (result.offsetMs - baseDelay).toDouble()
        val endChange = delayChange + lastCueMs * (1.0 / result.timeScale - 1.0 / baseScale)
        if (maxOf(kotlin.math.abs(delayChange), kotlin.math.abs(endChange)) < MIN_SHIFT_MS) return Decision.Unchanged
        val verifiedWords = result.method == "speech recognition" && result.confidence >= 0.9f
        if (ownTiming) return if (result.confidence >= 0.6f) Decision.Apply else Decision.Review
        return if (!referenceOnly && (verifiedWords || (applyEstimates && result.confidence >= 0.8f))) Decision.Apply else Decision.Review
    }

    fun shouldAnalyze(automatic: Boolean, enabled: Boolean, alreadyAttempted: Boolean, hasSavedTiming: Boolean): Boolean =
        !hasSavedTiming && (!automatic || (enabled && !alreadyAttempted))
}

private class SavedSubtitleSync(context: Context) {
    private val prefs = context.getSharedPreferences("subtitle-auto-sync-v1", Context.MODE_PRIVATE)

    fun read(key: String): SubtitleAutoSync.Timing? {
        val fields = prefs.getString(key, null)?.split(':') ?: return null
        if (fields.getOrNull(1) == "keep") return SubtitleAutoSync.Timing.Keep
        val delay = fields.getOrNull(1)?.toLongOrNull() ?: return null
        val scale = fields.getOrNull(2)?.toDoubleOrNull() ?: return null
        return SubtitleAutoSync.Timing.Correction(delay, scale).takeIf { SubtitleAutoSync.validTiming(delay, scale) }
    }

    fun write(key: String, timing: SubtitleAutoSync.Timing) {
        val value = when (timing) {
            SubtitleAutoSync.Timing.Keep -> "keep"
            is SubtitleAutoSync.Timing.Correction -> "${timing.delayMs}:${timing.scale}"
        }
        val edit = prefs.edit().putString(key, "${System.currentTimeMillis()}:$value")
        prefs.all.entries.filter { it.key != key }
            .sortedByDescending { (it.value as? String)?.substringBefore(':')?.toLongOrNull() ?: 0 }
            .drop(199).forEach { edit.remove(it.key) }
        edit.apply()
    }
}
