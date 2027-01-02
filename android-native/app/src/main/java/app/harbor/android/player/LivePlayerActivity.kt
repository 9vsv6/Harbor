package app.harbor.android.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.harbor.android.auto.CarScreen
import app.harbor.android.HarborApp
import app.harbor.android.data.AudioChoices
import app.harbor.android.data.iptv.EpgProgram
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.WebChannels
import app.harbor.android.i18n.I18n
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** What the live player's overlay draws. */
class LivePlayerState {
    var channel by mutableStateOf<IptvChannel?>(null)
    /** A programme from the past being played again, or null for the channel live. */
    var replay by mutableStateOf<EpgProgram?>(null)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var failed by mutableStateOf(false)
    /** Why it failed, when that's known. */
    var reason by mutableStateOf<String?>(null)
    var controls by mutableStateOf(true)
    /** When something was last touched or pressed: the controls leave four seconds after. */
    var touchedAt by mutableLongStateOf(0L)
    var browsing by mutableStateOf(false)
    var menu by mutableStateOf<LiveMenu?>(null)
    var canGoBack by mutableStateOf(false)
    var audio by mutableStateOf<List<EngineTrack>>(emptyList())
    var text by mutableStateOf<List<EngineTrack>>(emptyList())
    var fit by mutableStateOf(Fit.Fit)
    var inPip by mutableStateOf(false)
    var tv = false
    /** Subtitles the engine leaves to Harbor, drawn as the film player draws them. */
    val subtitles = PlayerState()
}

enum class LiveMenu { Audio, Subtitles }

/**
 * Live TV's own player. A channel has no length, no resume and no next episode, so none of the film
 * player's machinery applies: this keeps one channel going, on the other engine if it must, until you
 * pick another.
 */
class LivePlayerActivity : ComponentActivity(), EngineListener {
    private val repository get() = (application as HarborApp).repository
    private val state = LivePlayerState()
    private var engine: Engine? = null
    private lateinit var root: FrameLayout
    private lateinit var setup: EngineSetup
    private val streamTypes = StreamTypeCache()
    private var session: PlaybackMediaSession? = null
    private var sourceId = ""
    private val history = ArrayDeque<Pair<String, IptvChannel>>()
    private var tries = 0
    private var retry: Job? = null
    private var steady: Job? = null
    private var finding: Job? = null
    private var switching: Job? = null
    private var stopped = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = waiting
        // Android ended the app in the background: the channel's address isn't kept outside it, so back to the list.
        if (request == null) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        state.tv = Perf.isTv
        state.subtitles.tv = Perf.isTv
        state.subtitles.controlsVisible = false
        val settings = repository.settings.value
        state.subtitles.settings = settings
        val prefs = repository.playerPrefs.value
        setup = EngineSetup(
            audioLanguages = AudioChoices.languages(settings.audioLanguages, null, false, Locale.getDefault().language),
            subtitleLanguages = if (settings.subtitlesOffByDefault) emptyList() else (listOf(prefs.subLanguage) + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinct(),
            settings = settings,
        )
        root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(ComposeView(this@LivePlayerActivity).apply {
                setContent {
                    HarborTheme {
                        CompositionLocalProvider(LocalLayoutDirection provides if (I18n.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                            VideoGlass({ engine?.view }) { app.harbor.android.auto.AndroidAutoContainer(this@LivePlayerActivity) { LivePlayerUi(state, repository, actions) } }
                        }
                    }
                }
            }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    state.menu != null -> state.menu = null
                    state.browsing -> { state.browsing = false; wake() }
                    state.tv && state.controls && !state.failed && state.playing -> state.controls = false
                    else -> finish()
                }
            }
        })
        session = PlaybackMediaSession(this, lifecycleScope, isTv = state.tv, callbacks = sessionCallbacks, player = LivePlayerActivity::class.java)
        ContextCompat.registerReceiver(this, noisy, android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleScope.launch {
            while (isActive) {
                val cues = engine?.takeIf { !it.drawsSubtitles }?.let { it.cuesAt(it.positionMs) }.orEmpty()
                if (cues != state.subtitles.cues) state.subtitles.cues = cues
                delay(200)
            }
        }
        use(ExoEngine(this, setup, streamTypes))
        start(request)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == PlaybackMediaSession.ACTION_SHOW_PLAYER) return
        waiting?.let(::start)
    }

    private fun start(request: Request) {
        sourceId = request.sourceId
        state.browsing = false
        tune(request.channel, request.replay)
    }

    private fun use(next: Engine) {
        engine?.let { old ->
            old.listener = null
            root.removeView(old.view)
            old.release()
        }
        engine = next
        next.listener = this
        next.setFit(state.fit)
        root.addView(next.view, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        next.applySubtitleStyle(repository.playerPrefs.value, setup.settings, 0f)
        if (next.name == "mpv") holdAudioFocus() else dropAudioFocus()
    }

    /** Switches to [channel]; [replay] plays one of its past programmes from the provider's recording. */
    private fun tune(channel: IptvChannel, replay: EpgProgram? = null, remember: Boolean = true) {
        val was = state.channel
        if (remember && was != null && was.id != channel.id) {
            history.addLast(sourceId to was)
            if (history.size > 12) history.removeFirst()
        }
        state.canGoBack = history.isNotEmpty()
        state.channel = channel
        state.replay = replay
        state.audio = emptyList()
        state.text = emptyList()
        state.subtitles.cues = emptyList()
        state.menu = null
        tries = 0
        wake()
        if (replay == null) LiveTv.store.recordPlay(sourceId, channel)
        switching?.cancel()
        // Every channel starts on the phone's or TV's own decoders; a switch to mpv belongs to the channel that needed it.
        if (engine !is ExoEngine) use(ExoEngine(this, setup, streamTypes))
        load()
        syncSession()
    }

    private fun load() {
        val channel = state.channel ?: return
        retry?.cancel()
        finding?.cancel()
        state.failed = false
        state.reason = null
        state.buffering = true
        val replay = state.replay
        val url = if (replay != null) IptvLogic.catchupUrl(channel, replay.startMs, replay.endMs) ?: return fail() else channel.url
        if (url.isBlank()) return fail()
        if (!WebChannels.isPage(url)) return engine?.load(url, IptvLogic.headers(channel), if (replay != null) 0 else -1) ?: Unit
        engine?.pause()
        finding = lifecycleScope.launch {
            when (val found = WebChannels.find(url, again = tries > 0)) {
                is WebChannels.Found.Stream -> engine?.load(found.url, emptyMap(), -1)
                is WebChannels.Found.Nothing -> { state.reason = found.message; fail() }
            }
        }
    }

    /** Twice more on this engine, then the other one, then the error page. */
    private fun again() {
        steady?.cancel()
        if (retry?.isActive == true || switching?.isActive == true || finding?.isActive == true) return
        val exo = engine as? ExoEngine
        if (exo?.refused == true && tries >= 1) return fail()
        if (exo?.cantPlay == true || tries >= 2 && exo != null) return switchToMpv()
        if (tries >= 4) return fail()
        tries++
        state.buffering = true
        retry = lifecycleScope.launch {
            delay(700L * tries)
            retry = null
            load()
        }
    }

    private fun switchToMpv() {
        tries = maxOf(tries, 3)
        state.buffering = true
        switching = lifecycleScope.launch {
            val mpv = MpvEngine.prepareFiles(applicationContext)?.let { MpvEngine.create(this@LivePlayerActivity, setup, it) }
            if (isFinishing || isDestroyed || !isActive) { mpv?.release(); return@launch }
            switching = null
            if (mpv == null) return@launch fail()
            use(mpv)
            load()
        }
    }

    private fun fail() {
        state.failed = true
        state.buffering = false
        state.playing = false
        state.controls = false
        syncSession()
    }

    private fun wake() {
        state.controls = true
        state.touchedAt = System.currentTimeMillis()
    }

    /** The next or previous channel of the list this one is in. */
    private fun step(by: Int) {
        val now = state.channel ?: return
        val all = LiveTv.lineup.value.channels
        val list = all.filter { it.group == now.group }.takeIf { it.size > 1 } ?: all
        if (list.isEmpty()) return
        val at = list.indexOfFirst { it.id == now.id }
        tune(list[Math.floorMod((if (at < 0) 0 else at) + by, list.size)])
    }

    private val actions = object : LivePlayerActions {
        override fun tune(channel: IptvChannel, replay: EpgProgram?) {
            state.browsing = false
            sourceId = LiveTv.store.activeId.value ?: sourceId
            this@LivePlayerActivity.tune(channel, replay)
        }
        override fun previous() {
            val (source, channel) = history.removeLastOrNull() ?: return
            sourceId = source
            this@LivePlayerActivity.tune(channel, remember = false)
        }
        override fun togglePlay() {
            wake()
            this@LivePlayerActivity.togglePlay()
        }
        override fun goLive() { state.channel?.let { this@LivePlayerActivity.tune(it) } }
        override fun retry() { tries = 0; if (engine !is ExoEngine) use(ExoEngine(this@LivePlayerActivity, setup, streamTypes)); load() }
        override fun browse() { state.menu = null; state.controls = false; state.browsing = true }
        override fun favorite() { wake(); state.channel?.let { LiveTv.store.toggleFavorite(sourceId, it) } }
        override fun nextFit() {
            wake()
            state.fit = when (state.fit) { Fit.Fit -> Fit.Fill; Fit.Fill -> Fit.Stretch; else -> Fit.Fit }
            engine?.setFit(state.fit)
        }
        override fun selectAudio(key: String) { engine?.selectAudio(key); state.menu = null; readTracks() }
        override fun selectText(key: String?) { engine?.selectText(key); state.menu = null; state.subtitles.cues = emptyList(); readTracks() }
        override fun pip() { if (!CarScreen.shows(this@LivePlayerActivity) && packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) runCatching { enterPictureInPictureMode(pipParams()) } }
        override fun wake() = this@LivePlayerActivity.wake()
        override fun close() = finish()
    }

    private fun togglePlay() {
        val engine = engine ?: return
        if (engine.wantsPlay) engine.pause() else engine.play()
    }

    private fun readTracks() {
        val engine = engine ?: return
        state.audio = engine.audioTracks()
        state.text = engine.textTracks()
    }

    override fun onPlayingChanged(playing: Boolean) {
        state.playing = playing
        syncSession()
        steady?.cancel()
        // Playing for a while: what went wrong before is over, so a later drop gets all its tries.
        if (playing) steady = lifecycleScope.launch { delay(15_000); tries = if (engine is ExoEngine) 0 else 3 }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !state.tv) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun onBufferingChanged(buffering: Boolean) {
        if (retry?.isActive != true && switching?.isActive != true) state.buffering = buffering && !state.failed
        if (!buffering) readTracks()
        syncSession()
    }

    override fun onEnded() {
        // A recording that's over goes on with the channel; a channel that "ends" has dropped.
        if (state.replay != null) state.channel?.let { tune(it) } else again()
    }

    override fun onError(message: String) = again()
    override fun onTracksChanged() = readTracks()
    override fun onVideoSizeChanged() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !state.tv) runCatching { setPictureInPictureParams(pipParams()) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (state.inPip) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (down && event.repeatCount == 0) { wake(); togglePlay() }; return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down) engine?.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down) engine?.pause(); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (down) finish(); return true }
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV -> { if (down && event.repeatCount == 0) { if (state.browsing) state.browsing = false else actions.browse() }; return true }
            KeyEvent.KEYCODE_LAST_CHANNEL -> { if (down && event.repeatCount == 0) actions.previous(); return true }
        }
        if (state.browsing || state.menu != null || state.failed) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (down && event.repeatCount == 0) step(if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP || event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) 1 else -1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                // The first press only brings the controls up; both halves of it are used up here.
                if (!state.controls) { if (down) { wakingKey = event.keyCode; wake() }; return true }
                if (event.keyCode == wakingKey) { if (!down) wakingKey = 0; return true }
                state.touchedAt = System.currentTimeMillis()
            }
        }
        return super.dispatchKeyEvent(event)
    }
    private var wakingKey = 0

    private val sessionCallbacks = object : PlaybackMediaSession.Callbacks {
        override fun isCasting() = false
        override fun isLocked() = false
        override fun onPlay() { if (!CarScreen.covered(this@LivePlayerActivity)) engine?.play() }
        override fun onPause() { engine?.pause() }
        override fun onTogglePlay() { if (!CarScreen.covered(this@LivePlayerActivity)) togglePlay() }
        override fun onSeekTo(positionMs: Long) {}
        override fun onSkipBy(deltaMs: Long) {}
        override fun onSkipToNext() = step(1)
        override fun onSkipToPrevious() = step(-1)
        override fun onStop() = finish()
    }

    private fun syncSession() {
        val session = session ?: return
        val channel = state.channel
        if (channel == null || state.failed || isFinishing || isDestroyed) return session.withdraw()
        val on = state.replay ?: LiveTv.guide.value.now(channel, System.currentTimeMillis()).current
        session.update(
            PlaybackMediaSessionPolicy.StateSnapshot(
                playing = state.playing, buffering = state.buffering, ended = false, title = on?.title ?: channel.name, subtitle = channel.name,
                artUrl = on?.iconUrl ?: channel.logo, durationMs = 0, positionMs = 0, bufferedMs = 0, speed = 1f, hasNext = true, hasPrevious = true,
            ),
        )
    }

    // ---- The window ----

    private fun pipParams(): PictureInPictureParams {
        val size = engine?.videoSize
        val ratio = size?.let { Rational(it.first, it.second) }?.takeIf { it.toFloat() in 0.42f..2.39f } ?: Rational(16, 9)
        return PictureInPictureParams.Builder().setAspectRatio(ratio).apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(state.playing && !state.browsing && !CarScreen.shows(this@LivePlayerActivity)) }.build()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S && state.playing && !state.tv && !state.browsing) actions.pip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        state.inPip = isInPictureInPictureMode
        state.subtitles.inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) { state.controls = false; state.menu = null; state.browsing = false }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStart() {
        super.onStart()
        // Back from another app: the channel picks up where the broadcast is now.
        if (stopped && engine != null) { stopped = false; if (state.failed.not()) load() }
    }

    override fun onStop() {
        super.onStop()
        if (isInPictureInPictureMode) return
        stopped = true
        retry?.cancel()
        engine?.pause()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    // ---- Sound: Media3 holds the focus itself, mpv leaves it to us ----

    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocus = false

    private fun holdAudioFocus() {
        if (focusRequest != null) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; engine?.pause() }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (engine?.wantsPlay == true) { resumeOnFocus = true; engine?.pause() }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; if (!CarScreen.covered(this)) engine?.play() }
                }
            }, android.os.Handler(mainLooper)).build()
        if ((getSystemService(Context.AUDIO_SERVICE) as AudioManager).requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focusRequest = request
    }

    private fun dropAudioFocus() {
        focusRequest?.let { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it) }
        focusRequest = null
        resumeOnFocus = false
    }

    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { engine?.pause() }
    }

    override fun onDestroy() {
        session?.let {
            runCatching { unregisterReceiver(noisy) }
            it.release()
        }
        dropAudioFocus()
        engine?.let { it.listener = null; it.release() }
        engine = null
        super.onDestroy()
    }

    private class Request(val sourceId: String, val channel: IptvChannel, val replay: EpgProgram?)

    companion object {
        /** Handed over in memory: a channel's address often holds the sign-in, and intents are written to logs. */
        private var waiting: Request? = null

        fun play(context: Context, sourceId: String, channel: IptvChannel, replay: EpgProgram? = null) {
            waiting = Request(sourceId, channel, replay)
            context.startActivity(Intent(context, LivePlayerActivity::class.java))
        }
    }
}
