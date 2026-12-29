package app.harbor.android.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.ui.AspectRatioFrameLayout
import app.harbor.android.data.RankedStream
import app.harbor.android.data.SkipSegment
import app.harbor.android.data.Subtitle
import app.harbor.android.data.Video

/** A subtitle event as the overlay draws it: text, or an image (PGS/VobSub). */
data class UiCue(
    val text: String? = null,
    val image: androidx.compose.ui.graphics.ImageBitmap? = null,
    val top: Boolean = false,
    /** Width as a fraction of the picture, for images; 0 when unknown. */
    val width: Float = 0f,
)

/** One audio or embedded subtitle track, as the menus show it. */
data class TrackOption(
    val key: String,
    val label: String,
    val detail: String?,
    val selected: Boolean,
    val language: String? = null,
    /** Added from the user's files (PC's `t.external` in `audio-menu.tsx`). */
    val external: Boolean = false,
)

sealed interface SubChoice {
    data object Off : SubChoice
    data class Embedded(val key: String) : SubChoice
    data class Addon(val subtitle: Subtitle) : SubChoice
}

enum class Panel { Subtitles, SubStyle, Audio, Speed, Sources, Episodes, Sleep, Anime4K, XRay, Picture, Chapters, Cast, Processing, Volume, AutoSkip, Loop, Jump, Clip, Dials, More, Layout }

/** Harbor's "More like this" end screen: "shrink" while the film still plays in a corner, "full" once it ends. */
enum class EndScreenMode { Full, Shrink }

/** One line of the IMDb parental guide: "Violence", "Severe". */
data class Advisory(val category: String, val severity: String)

/** Harbor's crop modes (use-video-fill.ts); the fixed shapes are mpv's aspect override. */
enum class Fit(val label: String, val mode: Int, val aspect: String? = null) {
    Fit("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    Fill("Fill", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    Stretch("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    Wide("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIT, "16:9"),
    Classic("4:3", AspectRatioFrameLayout.RESIZE_MODE_FIT, "4:3"),
    Ultrawide("21:9", AspectRatioFrameLayout.RESIZE_MODE_FIT, "21:9"),
    Flat("1.85:1", AspectRatioFrameLayout.RESIZE_MODE_FIT, "1.85:1"),
    Scope("2.39:1", AspectRatioFrameLayout.RESIZE_MODE_FIT, "2.39:1"),
}

data class AutoSyncOffer(val result: AudioSync.Result, val previousDelay: Long, val previousScale: Double, val applied: Boolean = false)

/** Everything the player overlay draws; the activity updates it from ExoPlayer. */
class PlayerState {
    var title by mutableStateOf("")
    var episodeLine by mutableStateOf<String?>(null)
    var isSeries by mutableStateOf(false)

    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var ended by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0)
    var durationMs by mutableLongStateOf(0)
    var bufferedMs by mutableLongStateOf(0)

    var queueOpen by mutableStateOf(false)
    var controlsVisible by mutableStateOf(true)
    /**
     * Phones and tablets: how tall the bottom controls (seek bar and tools) are, and the player's height,
     * in dp. Subtitles and the Skip pill sit just above them instead of a fixed guess, which left
     * subtitles under the seek bar on short screens and threw them far up on tall ones.
     */
    var controlsHeightDp by mutableFloatStateOf(0f)
    /** Subtitles rise above the controls while they show (PlayerPrefs.liftsSubtitles). */
    var subtitlesLift by mutableStateOf(false)
    /** The "Does this stream look right?" pill is up: hints move below it. */
    var streamCheckVisible by mutableStateOf(false)
    var playerHeightDp by mutableFloatStateOf(0f)
    /** TV: how far up the scrub bar's top edge is, in dp, once measured; the Skip and Up next buttons sit on it. */
    var tvScrubTopDp by mutableFloatStateOf(0f)

    /** How far bottom subtitles at [subBottom] must rise (a fraction of the height) to clear the controls. */
    fun subLift(subBottom: Float): Float {
        if (!controlsVisible || inPip) return 0f
        val covered = if (tv) tvScrubTopDp else controlsHeightDp
        if (covered <= 0f || playerHeightDp <= 0f) return CONTROLS_LIFT
        return ((covered + 10f) / playerHeightDp - subBottom).coerceAtLeast(0f)
    }

    /**
     * How far the middle buttons (and the loading ring in their place) move up. On a short screen (a
     * phone on its side) the exact middle is where a second subtitle line goes, so they sit in the gap
     * between the title and two lines of subtitles instead.
     */
    val middleLiftDp: Float get() {
        // Subtitles that keep their place are under the controls, not in the middle's way.
        if (!subtitlesLift) return 0f
        val h = playerHeightDp
        val bottom = controlsHeightDp
        if (tv || h <= 0f || bottom <= 0f) return 0f
        val subsTop = h - bottom - 10f - 92f
        // Always clear of "Does this stream look right?" (92dp down, about 44dp tall), shown or not: the
        // buttons moved as it came and went.
        val center = (84f + (subsTop - 84f) / 2f).coerceAtLeast(92f + 44f + 6f + 29f)
        return (h / 2f - center).coerceAtLeast(0f)
    }
    /** Where Skip and Resume sit on a phone or tablet: just above the controls, whether or not they show. */
    val pillsAboveControlsDp: Float get() = if (controlsHeightDp > 0f) controlsHeightDp + 12f else 120f
    /** Running on a TV (remote, no touch). */
    var tv = false
    /** When a key was last pressed: keeps the controls up while you move through them with a remote. */
    var keyAt by mutableLongStateOf(0)
    var locked by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    /** Harbor's subtitle sync: the manual offset bar, the live sync panel, and a frame-rate fix. */
    var syncBarOpen by mutableStateOf(false)
    /** The seek bar is being dragged (phones and tablets): the middle buttons step aside for the preview. */
    var scrubbing by mutableStateOf(false)
    /** Where a sideways swipe on the video will seek to: the seek bar shows it as a drag would. */
    var gestureSeekMs by mutableStateOf<Long?>(null)
    var liveSync by mutableStateOf<LiveSync?>(null)
    /** TV: the small subtitle delay bar is open (Stremio's way: nudge while you watch and listen). */
    var delayBar by mutableStateOf(false)
    var subTimeScale by mutableStateOf(1.0)
    /** X-Ray's cast, crew and facts for what's playing; null until loaded. */
    var xray by mutableStateOf<app.harbor.android.data.TmdbDetails?>(null)
    var xrayOverview by mutableStateOf<String?>(null)

    var speed by mutableFloatStateOf(1f)
    var fit by mutableStateOf(Fit.Fit)

    var audioTracks by mutableStateOf<List<TrackOption>>(emptyList())
    var embeddedSubs by mutableStateOf<List<TrackOption>>(emptyList())
    var addonSubs by mutableStateOf<List<Subtitle>?>(null)
    /** Everything the subtitle sources found; [addonSubs] lists Harbor PC's pick of it (SubtitlePicker). */
    var allAddonSubs by mutableStateOf<List<Subtitle>>(emptyList())
    /** While Harbor is still asking every subtitle source (PC's "Searching every source for more subtitles…"). */
    var subSearching by mutableStateOf(false)
    /** Your subtitle languages, in order, and the playing file's release name, for ranking subtitles. */
    var subLanguages by mutableStateOf<List<String>>(emptyList())
    var videoRelease by mutableStateOf("")
    var subChoice by mutableStateOf<SubChoice>(SubChoice.Off)
    var subDelayMs by mutableLongStateOf(0)
    /** Subtitle events showing now, already shifted by the sync offset. */
    var cues by mutableStateOf<List<UiCue>>(emptyList())
    var hdrVideo by mutableStateOf(false)
    var audioDelayMs by mutableLongStateOf(0)

    /** The Chromecast's name while casting, else null. */
    var castingTo by mutableStateOf<String?>(null)
    var castPlaying by mutableStateOf(false)

    /** "mpv" or "Media3" (the fallback). */
    var engineName by mutableStateOf("")
    // PC smart-picture-status.ts: publish only the chain actually handed to mpv.
    var smartPlan by mutableStateOf<SmartPicture.Plan?>(null)
    var smartOffHere by mutableStateOf(false)
    var smartError by mutableStateOf<String?>(null)
    var showStats by mutableStateOf(false)
    /** The engine's own numbers for the stats panel: a name and its value. */
    var statsRows by mutableStateOf<List<Pair<String, String>>>(emptyList())
    /** "4K", "1080p"… and "HDR", "DV"…, read from the picture; null until they are known. */
    var measuredQuality by mutableStateOf<String?>(null)
    var videoRange by mutableStateOf<String?>(null)
    /** A GIF being recorded, or a GIF or clip being saved. */
    var capture by mutableStateOf<CaptureStatus?>(null)
    /** The part of this video that repeats. */
    var loop by mutableStateOf(AbLoop())
    /** Brightness, contrast, saturation and gamma work with this engine. */
    var pictureDials by mutableStateOf(false)
    var smartShaderNames by mutableStateOf<List<String>>(emptyList())
    var anime4kAvailable by mutableStateOf(false)
    var anime4kLoading by mutableStateOf(false)
    /** The lighter level Anime4K runs at on this device for this kind of video ("Light"), or null at your pick. */
    var anime4kAdjusted by mutableStateOf<String?>(null)
    var subLoading by mutableStateOf(false)

    var skip by mutableStateOf<SkipSegment?>(null)
    /** Harbor's injected ad skip: the marked ads, this source's fingerprint, and whether the title is new. */
    var adSegments by mutableStateOf<List<SkipSegment>>(emptyList())
    var adSource by mutableStateOf<String?>(null)
    var recentRelease by mutableStateOf(false)
    /** Where the credits start, when the skip databases know; 0 when not. */
    var creditsAtMs by mutableLongStateOf(0)
    /** The active profile's settings, kept current by the activity. */
    var settings by mutableStateOf(app.harbor.android.data.AppSettings())
    var next by mutableStateOf<Video?>(null)
    var previous by mutableStateOf<Video?>(null)
    var nextLoading by mutableStateOf(false)
    var episodes by mutableStateOf<List<Video>>(emptyList())
    var videoId by mutableStateOf("")
    var sources by mutableStateOf<List<RankedStream>?>(null)
    var currentUrl by mutableStateOf("")
    /** A Skip button is on screen. */
    var skipShown = false
    /** Where a held or repeated remote seek is heading: the TV shows its preview frame there. */
    var seekPreviewMs by mutableStateOf<Long?>(null)
    /** This video's seek-bar previews, when they're on. */
    var seekPreview: SeekPreview? = null
    /** TV: the full-screen Connecting page (or its "didn't play" state) is up, instead of the player. */
    val tvCovered: Boolean get() = tv && (error != null || (durationMs == 0L && !hasPlayed && !ended))
    /** This video has started. A live stream never reports a length, so that alone can't mean "still connecting". */
    var hasPlayed by mutableStateOf(false)
    /** The playing source's name line, to mark it in the switcher. */
    var currentStreamKey by mutableStateOf<String?>(null)
    /** Downloaded subtitles named for the playing release (likely in sync as they are), by URL. */
    var matchingSubs by mutableStateOf<Set<String>>(emptySet())
    /** "4K", "1080p"… from the source, beside the title. */
    var quality by mutableStateOf<String?>(null)
    /** A movie's year, under the title when there's no episode line. */
    var year by mutableStateOf<String?>(null)

    /** The file's chapters (mpv), for the Chapters menu and the seek bar marks. */
    var chapters by mutableStateOf<List<Chapter>>(emptyList())

    /** What's playing, for the end screen's artwork and lines. */
    var meta by mutableStateOf<app.harbor.android.data.Meta?>(null)
    var muted by mutableStateOf(false)
    /** The phone's media volume, 0..1, for the end screen's mini player. */
    var volume by mutableFloatStateOf(1f)
    /** The end screen when open, its recommendations, the focused card and the countdown. */
    var endScreen by mutableStateOf<EndScreenMode?>(null)
    var endItems by mutableStateOf<List<app.harbor.android.data.Meta>>(emptyList())
    var endFocused by mutableIntStateOf(0)
    var endCountdown by mutableStateOf<Int?>(null)

    /** The content advisory card for this title while it shows, its rating, and the IMDb id it's for. */
    var advisory by mutableStateOf<List<Advisory>>(emptyList())
    var advisoryRating by mutableStateOf<String?>(null)
    var advisoryFor by mutableStateOf<String?>(null)
    var advisoryOpen by mutableStateOf(false)
    /** Asking, once ever, whether to show it when playback starts. */
    var advisoryAsk by mutableStateOf(false)

    /** Wall-clock time the sleep timer pauses at, or -1 for "end of this episode". */
    var sleepAt by mutableStateOf<Long?>(null)
    var stillWatching by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** The failure page's heading, for a source that failed. */
    var errorTitle by mutableStateOf<String?>(null)
    /** Which source autoplay is on after others failed (2, 3…); 0 for the first. */
    var sourceTry by mutableStateOf(0)
    var resumedFromMs by mutableLongStateOf(0)
    /** Short-lived feedback from gestures: "+10s", "Volume 60%". */
    var hint by mutableStateOf<String?>(null)
    var hintIcon by mutableIntStateOf(0)
    /** Auto sync by audio while it runs: what it's doing ("Listening… 2 of 3"). */
    var autoSync by mutableStateOf<String?>(null)
    var autoSyncOffer by mutableStateOf<AutoSyncOffer?>(null)
    var autoSyncError by mutableStateOf<String?>(null)
    /** External audio import/sync and track export state (mirrors `external-audio.ts`). */
    var externalAudioJob by mutableStateOf<ExternalAudioJob>(ExternalAudioJob.Idle)
    /** Live P2P torrent stats while playing from the local torrent engine (PC's P2pStatusChip). */
    var p2pStats by mutableStateOf<app.harbor.android.data.TorrentEngine.EngineStats?>(null)
}
