package app.harbor.android.data.devices

import app.harbor.android.data.profilesync.ProfileSyncPrefs
import app.harbor.android.data.profilesync.SyncPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.round

/**
 * The settings a paired device may see and change (PC lib/devices/preferences.ts), under PC's names.
 * Nothing else is ever sent or accepted: no keys, sign-ins, addresses or folders.
 */
object DeviceSettings {
    /** This device's own settings, for others. */
    interface Host {
        /** null while they can't be changed (a kids profile). */
        fun state(): SyncPrefs?
        fun write(change: (SyncPrefs) -> SyncPrefs)
    }

    @Volatile var host: Host? = null

    val toggles: Set<String> = """
        mpvDownmixStereo showSkipButton autoSkipOutro autoSkipRecap queueDrivesNav scrollUpTrailer adSkipEnabled adReportAlwaysShow autoSkipAd subBold
        subAssNormalizeSize subHideSdh subShowInPip subLiftAboveControls resumeDetailScroll bigPictureButton instantPlay instantPlaybackPreparation
        torrentFullDownload playerVolumeSfx blurComments blurEpisodes requirePreferredLanguage showImdbBadge showSubtitleIndicator showTmdbBadge showRtBadge
        showMalBadge showMetacriticBadge showLetterboxdBadge showMdblistBadge showTraktBadge showDetailRatings showImdbDetail showTmdbDetail showMalDetail
        showRtDetail showRtAudienceDetail showLetterboxdDetail showMetacriticDetail showTraktDetail showMdblistDetail showTraktComments showSimklBadge
        showSimklDetail showDubBadge showQualityBadge showCardBadges liquidGlass posterBackdropExpansion posterFocusedCard posterDockMagnification top10Ribbon
        playerTitleSeriesFirst playerTitleLogo harborCursor detailTrailerAutoplay heroBackdropCarousel detailTrailerAudio heroFull heroFullQuality
        heroTrailers heroTrailerAudio navIconAnimations screensaver resumePrompt resumePlayback keepFullscreenOnExit fullscreenRestorePosition
        contentAdvisoryToast contentAdvisoryShowIgnore playerVolumeHud playerSpeedWheel playerSpeedHud navbarSleepTimer showWatchedButton showPopcornBadge
        showEpisodeJumper episodeAutoScroll showEpisodeRating showEpisodeDescription episodeHiding hdEpisodeImages episodeArcGroups tvdbOrderPanel
        tvdbSeasonExplorer anilistBlurComments showAnilistComments playerHdrToSdr playerMotionInterp playerAnime4k playerAnime4kAnimeOnly
        playerAnime4kIndicator playerSmartPicture playerSmartSharpen playerSmartLineThinner playerP2pChip showQualityInfo autoNextStreamOnStall autoSkipIntro
        seasonSourceLock subAssNative bigPictureAutoStart bigPictureMosaic bigPictureBackdropZoom audioNormalize autoPlayNextEpisode stillWatching
        keyboardPauseShowsControls hideWatchedInCatalogs hideWatchedInHero hideWatchedInMoreLikeThis moreLikeThisOnAiringSeries hideUnreleased
        localEpisodeSortDesc smoothScroll showSimklCard showLetterboxdCard showPlaylistsTab hideSpoilers spoilerHideThumbnails spoilerHideTitles
        spoilerHideDescriptions spoilerSkipNext streamBackdropBlur songCardDetails musicSeekThumb musicSeekThumbHover homeShowAllAddonRows homeNewEpisodes
        libraryBookmarkedOnly addonOnlyMetadata searchTmdbTopMatch cinemetaEnabled animeOnlyInAnimeRoom cwAdvanceNext cwHideCaughtUp cwPlayUnreleased
        fullscreenClockEnabled fullscreenClockShowSeconds fullscreenClockShowEndTime mangaEnabled translateTitles translateDescriptions
    """.trim().split(Regex("\\s+")).toSet() + "inverse-tone-mapping"

    val choices: Map<String, List<String>> = mapOf(
        "subStyle" to listOf("shadow", "outline", "box"),
        "subAlignX" to listOf("left", "center", "right"),
        "subAssOverride" to listOf("no", "yes", "force", "scale", "strip", "font"),
        "playerEngine" to listOf("auto", "html5", "mpv"),
        "mpvBufferSize" to listOf("auto", "small", "medium", "large", "max"),
        "posterQuality" to listOf("balanced", "high", "max"),
        "tone-mapping" to listOf("", "bt.2390", "hable", "mobius", "reinhard", "spline"),
        "trailerQuality" to listOf("auto", "360p", "720p", "1080p", "best"),
        "autoplayTrailerQuality" to listOf("auto", "360p", "720p", "1080p", "best"),
        "cropMode" to listOf("fit", "fill", "stretch", "zoom", "16:9", "4:3", "21:9", "1.85:1", "original"),
        "audioProfile" to listOf("off", "bass", "voice", "bass-reduce", "night"),
        "endScreenOnZero" to listOf("close", "play"),
        "heroFeed" to listOf("trending", "trakt", "simkl", "classic"),
        "animeCwEnd" to listOf("hide", "timer"),
        "pipBehavior" to listOf("resize", "native"),
        "homeMode" to listOf("harbor", "classic"),
        "playerAnime4kMode" to listOf("A", "B", "C", "AA", "BB", "CA"),
        "playerAnime4kTier" to listOf("fast", "hq"),
        "playerSmartStrength" to listOf("light", "balanced", "max"),
        "playerSmartLook" to listOf("faithful", "stylized"),
        "playerDisplayPanel" to listOf("auto", "lcd", "oled"),
        "playbackSourcePreference" to listOf("ask", "online", "local", "home-server"),
        "bigPictureSound" to listOf("none", "glass", "modern", "cinematic", "retro"),
    )

    data class Range(val min: Double, val max: Double, val step: Double)

    val ranges: Map<String, Range> = mapOf(
        "volumeBoostMax" to Range(1.0, 6.0, 0.5),
        "nextEpisodeLeadSec" to Range(-1.0, 120.0, 1.0),
        "endScreenLeadSec" to Range(-1.0, 1859.0, 1.0),
        "endScreenCountdownSec" to Range(0.0, 120.0, 1.0),
        "stillWatchingAfter" to Range(2.0, 5.0, 1.0),
        "skipButtonHideSec" to Range(0.0, 30.0, 5.0),
        "sharpen" to Range(0.0, 2.0, 0.05),
        "heroShadow" to Range(0.0, 100.0, 5.0),
        "episodeCardScale" to Range(1.0, 1.45, 0.05),
        "autoNextStreamOnStallSec" to Range(1.0, 60.0, 1.0),
        "animeWatchedThreshold" to Range(50.0, 100.0, 5.0),
        "nonAnimeWatchedThreshold" to Range(50.0, 100.0, 5.0),
        "bigPictureOverscan" to Range(0.0, 0.1, 0.005),
        "subOpacity" to Range(0.2, 1.0, 0.05),
        "subBoxOpacity" to Range(0.2, 1.0, 0.05),
        "subBorderSize" to Range(0.0, 6.0, 0.5),
        "subMarginY" to Range(0.0, 100.0, 1.0),
        "subFontSize" to Range(12.0, 120.0, 1.0),
        "seekBackStepSec" to Range(1.0, 120.0, 1.0),
        "seekForwardStepSec" to Range(1.0, 120.0, 1.0),
        "brightness" to Range(-50.0, 50.0, 1.0),
        "contrast" to Range(-50.0, 50.0, 1.0),
        "gamma" to Range(-50.0, 50.0, 1.0),
        "saturation" to Range(-50.0, 50.0, 1.0),
        "hue" to Range(-50.0, 50.0, 1.0),
    )
    val colors = setOf("subFontColor", "subBorderColor", "subBoxColor")
    /** 0 stands for "automatic" on the wire. */
    private val nullable = setOf("animeWatchedThreshold", "nonAnimeWatchedThreshold", "bigPictureOverscan")
    private val COLOR = Regex("^#[a-fA-F0-9]{6}$")

    fun valid(key: String, value: JsonElement?): Boolean {
        val v = value as? JsonPrimitive ?: return false
        if (v is JsonNull) return false
        if (v.isString) {
            val text = v.contentOrNull ?: return false
            return if (key in colors) COLOR.matches(text) else choices[key]?.contains(text) == true
        }
        if (v.booleanOrNull != null) return key in toggles
        val number = v.doubleOrNull?.takeIf { it.isFinite() } ?: return false
        if (number == 0.0 && key in nullable) return true
        val range = ranges[key] ?: return false
        return number >= range.min && number <= range.max && abs(number / range.step - round(number / range.step)) < 0.000001
    }

    /** A number in the steps the other side accepts, written without a needless ".0". */
    fun stepped(key: String, value: Double): JsonPrimitive? {
        val range = ranges[key] ?: return null
        val near = round((round(value / range.step) * range.step).coerceIn(range.min, range.max) * 10_000) / 10_000
        return if (near == round(near)) JsonPrimitive(near.toLong()) else JsonPrimitive(near)
    }

    /** What may be read of [raw]. */
    fun decode(raw: JsonElement?): Map<String, JsonPrimitive> =
        (raw as? JsonObject).orEmpty().filter { valid(it.key, it.value) }.mapValues { it.value as JsonPrimitive }

    // ---- This device's settings, for a paired one ----

    private val fields by lazy { ProfileSyncPrefs.FIELDS.filter { it.name in toggles || it.name in choices || it.name in ranges || it.name in colors } }

    internal fun read(state: SyncPrefs): JsonObject = JsonObject(
        buildMap {
            for (field in fields) {
                var value = field.get(state) as? JsonPrimitive ?: continue
                if (field.name in ranges && !value.isString) value = value.doubleOrNull?.let { stepped(field.name, it) } ?: continue
                if (valid(field.name, value)) put(field.name, value)
            }
        },
    )

    /** The state with one setting changed; null when this device doesn't have it. */
    internal fun changed(state: SyncPrefs, key: String, value: JsonElement): SyncPrefs? =
        if (!valid(key, value)) null else fields.firstOrNull { it.name == key }?.set?.invoke(state, value)

    fun read(): JsonObject = read(host?.state() ?: throw DeviceError("denied"))

    fun set(body: JsonElement?): JsonObject {
        val command = body as? JsonObject ?: throw DeviceError("setting")
        val key = command.text("key") ?: throw DeviceError("setting")
        val value = command["value"] ?: throw DeviceError("setting")
        val target = host ?: throw DeviceError("denied")
        val state = target.state() ?: throw DeviceError("denied")
        changed(state, key, value) ?: throw DeviceError("setting")
        target.write { now -> changed(now, key, value) ?: now }
        return read()
    }
}

/**
 * Changing a paired device's settings from here (PC lib/devices/editor.ts). One change is sent at a time; a
 * slider's later values wait, and a slow answer never undoes them on screen.
 */
class DeviceEditor(private val id: String, private val scope: CoroutineScope, private val link: () -> DeviceLink? = { DeviceNetwork.instance?.manager(id) }) {
    data class State(
        /** null while they load. */
        val values: Map<String, JsonPrimitive>? = null,
        val saving: Boolean = false,
        /** They couldn't be read or saved. */
        val failed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val pending = LinkedHashMap<String, JsonPrimitive>()
    private var running = false

    init { load() }

    fun load() {
        pending.clear()
        _state.value = State()
        scope.launch {
            try {
                val values = DeviceSettings.decode((link() ?: throw DeviceError("offline")).request("preferences"))
                if (values.isEmpty()) throw DeviceError("preferences")
                _state.value = State(values)
            } catch (e: Exception) {
                if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _state.value = State(failed = true)
            }
        }
    }

    /** Call on the main thread. */
    fun set(key: String, value: JsonPrimitive) {
        val values = _state.value.values ?: return
        if (key !in values || !DeviceSettings.valid(key, value) || values[key] == value) return
        pending.remove(key)
        pending[key] = value
        _state.update { it.copy(values = values + (key to value)) }
        if (!running) scope.launch { flush() }
    }

    private suspend fun flush() {
        if (running) return
        running = true
        _state.update { it.copy(saving = true) }
        try {
            while (pending.isNotEmpty()) {
                val (key, value) = pending.entries.first().toPair()
                pending.remove(key)
                val next = DeviceSettings.decode((link() ?: throw DeviceError("offline")).request("set", buildJsonObject { put("key", key); put("value", value) }))
                if (!same(next[key], value)) throw DeviceError("setting")
                _state.update { it.copy(values = next + pending) }
            }
            _state.update { it.copy(saving = false) }
        } catch (e: Exception) {
            if (e is CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            pending.clear()
            _state.value = State(failed = true)
        } finally {
            running = false
        }
    }

    private fun same(a: JsonPrimitive?, b: JsonPrimitive): Boolean =
        a == b || (a != null && !a.isString && !b.isString && a.doubleOrNull != null && b.doubleOrNull != null && abs(a.doubleOrNull!! - b.doubleOrNull!!) < 0.0001)
}
