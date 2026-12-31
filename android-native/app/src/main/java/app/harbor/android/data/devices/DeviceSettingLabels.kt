package app.harbor.android.data.devices

/**
 * English labels, descriptions, choice names and range units for every setting a paired device may
 * expose ([DeviceSettings]), grouped in the order of Harbor PC's settings pages.
 */
object DeviceSettingLabels {
    data class Row(
        val key: String,
        val label: String,
        val sub: String? = null,
        val options: Map<String, String> = emptyMap(),
        val unit: String = "",
    )

    data class Group(val title: String, val rows: List<Row>)

    private val TRAILER_QUALITIES = linkedMapOf(
        "auto" to "Auto",
        "360p" to "360p",
        "720p" to "720p",
        "1080p" to "1080p",
        "best" to "Best",
    )

    val groups: List<Group> = listOf(
        Group(
            "Player & quality",
            listOf(
                Row(
                    key = "playbackSourcePreference",
                    label = "Where Play looks first",
                    sub = "Choose whether Play asks you, prefers this device, prefers online sources, or goes straight to one of your home servers.",
                    options = linkedMapOf(
                        "ask" to "Ask every time",
                        "online" to "Prefer online streams",
                        "local" to "Prefer this device",
                        "home-server" to "Prefer a home server",
                    ),
                ),
                Row(
                    key = "instantPlay",
                    label = "Instant play",
                    sub = "Instant starts the best-ranked stream straight away. Pick a source opens the stream list every time, so you choose the release, quality and provider yourself.",
                ),
                Row(
                    key = "seasonSourceLock",
                    label = "Stay on one source for a season",
                    sub = "For series and anime, keep playing the rest of the season from the release you first picked. Applies whether Play is instant or manual.",
                ),
                Row(
                    key = "instantPlaybackPreparation",
                    label = "Instant playback preparation",
                    sub = "Prepares cached debrid sources while you browse the picker so Play can start sooner. May create or update transfers on your debrid account before you press Play. P2P sources are excluded.",
                ),
                Row(
                    key = "pipBehavior",
                    label = "Picture in picture style",
                    sub = "Resize shrinks the Harbor window itself, so the app goes with it. Detached moves the video into its own floating window and hands Harbor back to you, so you can keep browsing while it plays.",
                    options = linkedMapOf(
                        "resize" to "Resize",
                        "native" to "Detached",
                    ),
                ),
                Row(
                    key = "resumePlayback",
                    label = "Resume where you left off",
                    sub = "Pick up partly-watched episodes and movies at your saved spot. Anything watched past 80% always restarts. Turn this off to always start from the beginning, handy if you rewatch shows.",
                ),
                Row(
                    key = "resumePrompt",
                    label = "Ask to resume or start over",
                    sub = "When you hit Play on something you've partly watched, show a prompt to resume from where you left off or start over. Also covers items synced from Stremio or Trakt.",
                ),
                Row(
                    key = "animeWatchedThreshold",
                    label = "Anime watched threshold",
                    sub = "Mark anime episodes watched and sync tracker progress after this much playback.",
                    unit = "%",
                ),
                Row(
                    key = "nonAnimeWatchedThreshold",
                    label = "Movies and series watched threshold",
                    sub = "Mark movies and series episodes watched and sync tracker progress after this much playback.",
                    unit = "%",
                ),
                Row(
                    key = "autoNextStreamOnStall",
                    label = "Auto-skip stalled streams",
                    sub = "If a stream hasn't started playing in time (a dead source or an addon that's down), automatically try the next available stream. Off by default.",
                ),
                Row(
                    key = "autoNextStreamOnStallSec",
                    label = "How long to wait first",
                    sub = "Slow addons and P2P sources often need more than 10 seconds to start. Raise this if streams are being skipped before they get a fair chance.",
                    unit = "s",
                ),
                Row(
                    key = "torrentFullDownload",
                    label = "Download the whole file while streaming",
                    sub = "Downloads the whole torrent into Harbor's stream cache in the background as you watch, even while paused, so big remuxes pre-load. P2P only: debrid and other HTTPS streams stay in memory and are never written to disk. Uses more disk and bandwidth; cleared when you switch or close.",
                ),
                Row(
                    key = "playerEngine",
                    label = "Player engine",
                    sub = "HTML5 plays everything WebView2 supports. mpv handles TrueHD, DTS-HD, AV1, weird containers, and HDR. Auto picks based on the source.",
                    options = linkedMapOf(
                        "auto" to "Auto",
                        "html5" to "HTML5",
                        "mpv" to "mpv",
                    ),
                ),
                Row(
                    key = "cropMode",
                    label = "Aspect ratio",
                    sub = "Default picture shape on the mpv engine. Fit keeps the source as-is with any black bars; the rest stretch or crop to fill, handy for old 4:3 shows on a widescreen TV.",
                    options = linkedMapOf(
                        "fit" to "Fit",
                        "fill" to "Fill",
                        "stretch" to "Stretch",
                        "zoom" to "Zoom",
                        "16:9" to "16:9",
                        "4:3" to "4:3",
                        "21:9" to "21:9",
                        "1.85:1" to "1.85:1",
                        "original" to "2.39:1",
                    ),
                ),
                Row(
                    key = "audioNormalize",
                    label = "Normalize loudness",
                    sub = "Evens out quiet dialogue and loud action scenes with a dynamic normalizer.",
                ),
                Row(
                    key = "mpvDownmixStereo",
                    label = "Mix surround sound down to stereo",
                    sub = "Turn on if you watch on a laptop or headphones and dialogue feels too quiet next to the effects. Leave off if you have a real surround setup or a soundbar.",
                ),
                Row(
                    key = "audioProfile",
                    label = "Sound profile",
                    sub = "Night mode gently compresses loud moments for late-night watching. Profiles take effect when the next track loads and stack with the normalizer.",
                    options = linkedMapOf(
                        "off" to "Flat",
                        "bass" to "Bass boost",
                        "voice" to "Vocal clarity",
                        "bass-reduce" to "Less bass",
                        "night" to "Night mode",
                    ),
                ),
                Row(
                    key = "volumeBoostMax",
                    label = "Maximum volume boost",
                    sub = "How far you can boost past 100 percent on the volume bar. Higher settings can get very loud.",
                    unit = "%",
                ),
                Row(
                    key = "showQualityInfo",
                    label = "Show stream quality under the title",
                    sub = "See the resolution, HDR format and audio while you watch.",
                ),
                Row(
                    key = "keyboardPauseShowsControls",
                    label = "Show controls when pausing with keyboard",
                    sub = "Turn off to keep the controls hidden when you pause or resume with the keyboard.",
                ),
                Row(
                    key = "navbarSleepTimer",
                    label = "Sleep timer in the top bar",
                    sub = "Add a timer beside Downloads. Pause playback after a set time or number of episodes.",
                ),
                Row(
                    key = "keepFullscreenOnExit",
                    label = "Stay in fullscreen after closing the player",
                    sub = "Keep Harbor fullscreen when you close the player.",
                ),
                Row(
                    key = "fullscreenRestorePosition",
                    label = "Restore window position after fullscreen",
                    sub = "Return the window to its previous position. Turn off to center it instead.",
                ),
                Row(
                    key = "playerVolumeHud",
                    label = "Volume pop-up while watching",
                    sub = "Show the volume level when you adjust it with the player controls hidden.",
                ),
                Row(
                    key = "playerSpeedHud",
                    label = "Speed pop-up while watching",
                    sub = "Show the playback speed when you change it with a shortcut or the speed menu.",
                ),
                Row(
                    key = "adSkipEnabled",
                    label = "Enable injected ad skip",
                    sub = "Show a Skip button when a known injected ad plays, and a small report button on new releases so you can mark ads for review.",
                ),
                Row(
                    key = "adReportAlwaysShow",
                    label = "Always show the report button",
                    sub = "Show the report button on every P2P stream, not just likely new releases.",
                ),
                Row(
                    key = "autoSkipAd",
                    label = "Skip injected ads automatically",
                    sub = "Jump past a known injected ad on its own instead of showing the Skip button.",
                ),
                Row(
                    key = "showSkipButton",
                    label = "Show the Skip button",
                    sub = "Show a Skip Intro / Skip Credits button when Harbor detects one. Turn this off to never show it. The button hides itself when the intro or credits end, or after the delay below.",
                ),
                Row(
                    key = "autoSkipIntro",
                    label = "Auto-skip intros",
                    sub = "Jump past openings automatically the moment one starts. Seeking back into an intro replays it without skipping again. The Skip button follows the setting above.",
                ),
                Row(
                    key = "autoSkipRecap",
                    label = "Auto-skip recaps",
                    sub = "Automatically jump past recap segments.",
                ),
                Row(
                    key = "autoSkipOutro",
                    label = "Auto-skip credit outros",
                    sub = "Automatically skip ending credits and trigger the next episode countdown immediately.",
                ),
                Row(
                    key = "skipButtonHideSec",
                    label = "Auto-hide the Skip button after",
                    sub = "Hides the button on its own after a few seconds so a wrong one doesn't sit there the whole episode.",
                    unit = "s",
                ),
                Row(
                    key = "nextEpisodeLeadSec",
                    label = "Next episode prompt",
                    sub = "When the Up Next pill appears before an episode ends. Auto scales to the episode length, so short episodes stop prompting so early. Off hides it.",
                    unit = "s",
                ),
                Row(
                    key = "autoPlayNextEpisode",
                    label = "Auto-play next episode",
                    sub = "When an episode ends, automatically start the next one. Off lets the episode finish and stop.",
                ),
                Row(
                    key = "stillWatching",
                    label = "Ask if you're still watching",
                    sub = "After several episodes auto-play in a row with no input, pause and check you're still there before continuing. Off by default.",
                ),
                Row(
                    key = "stillWatchingAfter",
                    label = "Still watching check-in",
                    sub = "How many episodes auto-play back to back before Harbor pauses to ask.",
                ),
                Row(
                    key = "queueDrivesNav",
                    label = "Queue drives Next/Previous",
                    sub = "After the current show's episodes, Next flows into your queue. Off keeps Next/Previous within the current show only.",
                ),
                Row(
                    key = "endScreenLeadSec",
                    label = "More like this at the end",
                    sub = "Show recommendations when a movie, series finale or anime film finishes. At the end the card fills the screen; before the end the film shrinks to a corner and keeps playing behind it.",
                    unit = "s",
                ),
                Row(
                    key = "hideWatchedInMoreLikeThis",
                    label = "Hide watched titles in More like this",
                    sub = "Skip recommendations you've already watched. Uses the same watch history as Hide watched titles in the featured hero.",
                ),
                Row(
                    key = "moreLikeThisOnAiringSeries",
                    label = "On still-airing series",
                    sub = "Show More Like This after the latest aired episode, even when future episodes are listed. It still won't appear before the latest aired episode.",
                ),
                Row(
                    key = "endScreenCountdownSec",
                    label = "Countdown length",
                    sub = "How long Harbor waits before acting on the countdown.",
                    unit = "s",
                ),
                Row(
                    key = "endScreenOnZero",
                    label = "When the countdown ends",
                    sub = "Close the player, or start whichever recommendation is focused.",
                    options = linkedMapOf(
                        "close" to "Close player",
                        "play" to "Play focused",
                    ),
                ),
                Row(
                    key = "trailerQuality",
                    label = "Playback quality",
                    sub = "Auto follows your connection speed.",
                    options = TRAILER_QUALITIES,
                ),
                Row(
                    key = "autoplayTrailerQuality",
                    label = "Autoplay trailer resolution",
                    sub = "Resolution for trailers that play automatically on Home and detail pages. Higher resolutions may take longer to start.",
                    options = TRAILER_QUALITIES,
                ),
                Row(
                    key = "detailTrailerAutoplay",
                    label = "Auto-play trailer on detail pages",
                    sub = "Plays a muted trailer in the backdrop when you open a title. Click the speaker to unmute. Falls back to the image when no trailer is available.",
                ),
                Row(
                    key = "detailTrailerAudio",
                    label = "Start trailers with audio",
                    sub = "Detail page trailers begin unmuted. Falls back to muted if the browser blocks sound until you interact.",
                ),
                Row(
                    key = "scrollUpTrailer",
                    label = "Scroll up for the trailer",
                    sub = "From the very top of a detail page, keep scrolling up to open the trailer. Off by default.",
                ),
            ),
        ),
        Group(
            "Video tuning",
            listOf(
                Row(
                    key = "brightness",
                    label = "Brightness",
                    sub = "Lightens or darkens the whole picture.",
                ),
                Row(
                    key = "contrast",
                    label = "Contrast",
                    sub = "Adjusts the difference between dark and light areas.",
                ),
                Row(
                    key = "saturation",
                    label = "Saturation",
                    sub = "Makes colors more vivid or more muted.",
                ),
                Row(
                    key = "gamma",
                    label = "Gamma (midtones)",
                    sub = "Adjusts middle tones to make dark scenes easier to see.",
                ),
                Row(
                    key = "hue",
                    label = "Hue",
                    sub = "Shifts the overall color tint of the picture.",
                ),
                Row(
                    key = "sharpen",
                    label = "Sharpen",
                    sub = "Adds definition to edges. High values can create visible halos.",
                ),
                Row(
                    key = "playerHdrToSdr",
                    label = "HDR-to-SDR tonemapping",
                    sub = "Maps HDR sources to SDR using bt.2446a. Recommended on SDR displays.",
                ),
                Row(
                    key = "playerDisplayPanel",
                    label = "Display panel",
                    sub = "Pick OLED for perfect-black panels to unlock shadow detail in tonemapped HDR.",
                    options = linkedMapOf(
                        "auto" to "Auto",
                        "oled" to "OLED",
                        "lcd" to "LCD",
                    ),
                ),
                Row(
                    key = "tone-mapping",
                    label = "Tone-mapping curve",
                    sub = "Controls how bright highlights are reduced to fit your display.",
                    options = linkedMapOf(
                        "" to "Auto (recommended)",
                        "bt.2390" to "Reference (bt.2390)",
                        "hable" to "Filmic (Hable)",
                        "mobius" to "Balanced (Mobius)",
                        "reinhard" to "Soft (Reinhard)",
                        "spline" to "Modern (Spline)",
                    ),
                ),
                Row(
                    key = "inverse-tone-mapping",
                    label = "Boost SDR video toward HDR",
                    sub = "Expands the brightness range of standard video. Use only with an HDR display.",
                ),
                Row(
                    key = "mpvBufferSize",
                    label = "Buffer size",
                    sub = "Download more of a video ahead of playback to help prevent pauses on an unstable connection.",
                    options = linkedMapOf(
                        "auto" to "Auto",
                        "small" to "Small",
                        "medium" to "Medium",
                        "large" to "Large",
                        "max" to "Maximum",
                    ),
                ),
            ),
        ),
        Group(
            "Shaders",
            listOf(
                Row(
                    key = "playerSmartPicture",
                    label = "Enable Smart picture",
                    sub = "Downloads the shader files it needs once. Your own Anime4K and shader choices rest while this is on.",
                ),
                Row(
                    key = "playerSmartLook",
                    label = "Anime look",
                    sub = "Choose whether Smart picture keeps anime drawings faithful or hands them to Anime4K.",
                    options = linkedMapOf(
                        "faithful" to "Faithful",
                        "stylized" to "Stylized",
                    ),
                ),
                Row(
                    key = "playerSmartStrength",
                    label = "Strength",
                    sub = "How heavy a shader chain Smart picture runs.",
                    options = linkedMapOf(
                        "light" to "Light",
                        "balanced" to "Balanced",
                        "max" to "Maximum",
                    ),
                ),
                Row(
                    key = "playerSmartSharpen",
                    label = "Sharpen",
                    sub = "Adaptive sharpening, tuned for each resolution.",
                ),
                Row(
                    key = "playerSmartLineThinner",
                    label = "Thinner anime lines",
                    sub = "Makes line art finer after upscaling. Anime only, with the faithful look.",
                ),
                Row(
                    key = "playerAnime4k",
                    label = "Enable Anime4K",
                    sub = "Processes video while it plays. Uses extra graphics power.",
                ),
                Row(
                    key = "playerAnime4kAnimeOnly",
                    label = "Only on anime",
                    sub = "Skip live-action video. Turn this off to apply Anime4K to all videos.",
                ),
                Row(
                    key = "playerAnime4kIndicator",
                    label = "Show Anime4K indicator",
                    sub = "Show a badge and frame rate while Anime4K is running.",
                ),
                Row(
                    key = "playerAnime4kTier",
                    label = "Anime4K quality",
                    sub = "Choose between higher-quality or faster Anime4K shaders.",
                    options = linkedMapOf(
                        "hq" to "Quality",
                        "fast" to "Performance",
                    ),
                ),
                Row(
                    key = "playerAnime4kMode",
                    label = "Anime4K presets",
                    sub = "GPU shaders that sharpen lines and clean up gradients on anime as it plays.",
                    options = linkedMapOf(
                        "A" to "Mode A",
                        "B" to "Mode B",
                        "C" to "Mode C",
                        "AA" to "Mode A+A",
                        "BB" to "Mode B+B",
                        "CA" to "Mode C+A",
                    ),
                ),
            ),
        ),
        Group(
            "Anime tweaks",
            listOf(
                Row(
                    key = "playerMotionInterp",
                    label = "Motion smoothing",
                    sub = "Smooths camera movement using Harbor's player. Works best when your screen refreshes faster than the video's frame rate.",
                ),
            ),
        ),
        Group(
            "Languages",
            listOf(
                Row(
                    key = "translateTitles",
                    label = "Translate titles",
                    sub = "Show translated names in the language selected above. Turn off to keep original titles.",
                ),
                Row(
                    key = "translateDescriptions",
                    label = "Translate overviews",
                    sub = "Translate plot descriptions and taglines into the language above. Turn off to keep English overviews.",
                ),
                Row(
                    key = "requirePreferredLanguage",
                    label = "Only show streams in my languages",
                    sub = "Hides streams with no detected preferred language. Multi-audio releases count as a match.",
                ),
            ),
        ),
        Group(
            "Subtitles",
            listOf(
                Row(
                    key = "showSubtitleIndicator",
                    label = "Subtitle indicator dot",
                    sub = "Show a green dot on the player's subtitle button when subtitles are active.",
                ),
                Row(
                    key = "subStyle",
                    label = "Background",
                    sub = "Choose drop shadow, outline, or a rounded panel behind subtitle text.",
                    options = linkedMapOf(
                        "shadow" to "Drop shadow",
                        "outline" to "Outline",
                        "box" to "Black bar",
                    ),
                ),
                Row(
                    key = "subBoxOpacity",
                    label = "Background opacity",
                    sub = "How solid the panel behind the text looks over the video.",
                    unit = "%",
                ),
                Row(
                    key = "subBorderSize",
                    label = "Outline thickness",
                    sub = "How heavy the stroke around each letter is.",
                    unit = "px",
                ),
                Row(
                    key = "subBoxColor",
                    label = "Box color",
                    sub = "The color of the panel behind the text.",
                ),
                Row(
                    key = "subFontSize",
                    label = "Subtitle font size",
                    sub = "How large subtitles are drawn on the video, at any window size.",
                    unit = "px",
                ),
                Row(
                    key = "subBold",
                    label = "Bold text",
                    sub = "Renders subtitles in a heavier weight. Turn off to use your font's normal weight.",
                ),
                Row(
                    key = "subOpacity",
                    label = "Opacity",
                    sub = "Fade the text back if it sits too hard over bright scenes.",
                    unit = "%",
                ),
                Row(
                    key = "subMarginY",
                    label = "Distance from bottom",
                    sub = "Lift subtitles clear of a letterbox bar or a burned-in logo.",
                    unit = "%",
                ),
                Row(
                    key = "subAlignX",
                    label = "Alignment",
                    sub = "Where a subtitle line sits across the width of the video.",
                    options = linkedMapOf(
                        "left" to "Left",
                        "center" to "Center",
                        "right" to "Right",
                    ),
                ),
                Row(
                    key = "subFontColor",
                    label = "Text color",
                    sub = "The fill color of the subtitle letters themselves.",
                ),
                Row(
                    key = "subBorderColor",
                    label = "Outline color",
                    sub = "The stroke or halo drawn behind the letters.",
                ),
                Row(
                    key = "subAssOverride",
                    label = "Styled (ASS) subtitles",
                    sub = "Choose whether styled subtitles keep their own look or use your subtitle style.",
                    options = linkedMapOf(
                        "no" to "Keep the file's look",
                        "scale" to "Match my size",
                        "font" to "Change font only",
                        "force" to "Use my style",
                        "strip" to "Remove hardcoded styling",
                        "yes" to "Override styles",
                    ),
                ),
                Row(
                    key = "subAssNormalizeSize",
                    label = "Match my size",
                    sub = "Auto-adjusts styled (ASS) subtitles so dialogue stays the same size across files, while keeping their colors, fonts, and sign placement.",
                ),
                Row(
                    key = "subAssNative",
                    label = "Native ASS subtitles",
                    sub = "Let the player render styled (ASS) subtitles directly.",
                ),
                Row(
                    key = "subHideSdh",
                    label = "Hide sound effects and speaker names",
                    sub = "Removes bracketed descriptions like [door creaks] and speaker labels like JOHN: while subtitles play, so a release that only ships an SDH track still reads as plain dialogue.",
                ),
                Row(
                    key = "subShowInPip",
                    label = "Show subtitles in Picture-in-Picture",
                    sub = "Keeps subtitles visible when the player shrinks into the small floating window. Turn off to hide them there.",
                ),
                Row(
                    key = "subLiftAboveControls",
                    label = "Move subtitles above player controls",
                    sub = "Lifts subtitles while the player controls are showing so the controls never cover them. Subtitles you have already placed higher stay where they are.",
                ),
            ),
        ),
        Group(
            "Home",
            listOf(
                Row(
                    key = "heroFeed",
                    label = "Featured source",
                    sub = "What fills the hero. Trending is a fresh top list from Harbor, refreshed through the day. Classic uses your own Home rows.",
                    options = linkedMapOf(
                        "trending" to "Trending",
                        "trakt" to "Trakt",
                        "simkl" to "Simkl",
                        "classic" to "Classic",
                    ),
                ),
                Row(
                    key = "heroFull",
                    label = "Full hero banner",
                    sub = "Stretch the featured hero edge to edge and taller, across every layout.",
                ),
                Row(
                    key = "heroFullQuality",
                    label = "Full quality hero image",
                    sub = "Load the highest-resolution artwork for the featured hero, the detail page hero, and unblurred stream picker backgrounds. Uses more bandwidth and video memory.",
                ),
                Row(
                    key = "hideWatchedInHero",
                    label = "Hide watched titles in the featured hero",
                    sub = "Watched movies and shows you've made progress on are skipped in the featured hero and replaced with the next unwatched pick from the same row. Uses your local watch history, Trakt, and Simkl.",
                ),
                Row(
                    key = "heroTrailers",
                    label = "Play trailers in the hero",
                    sub = "After a moment on a slide, the featured title's trailer plays muted in the background. Uses more bandwidth.",
                ),
                Row(
                    key = "heroTrailerAudio",
                    label = "Home hero audio",
                    sub = "The home hero trailer plays with sound and a mute button in the corner, then shows a replay button when it ends. Auto-rotation pauses so it stays on the featured title.",
                ),
                Row(
                    key = "heroShadow",
                    label = "Shadow strength",
                    sub = "Lower it to let more of the artwork show through.",
                    unit = "%",
                ),
                Row(
                    key = "homeMode",
                    label = "Home style",
                    sub = "The shape of the whole Home page. Everything below tunes the rows inside it.",
                    options = linkedMapOf(
                        "harbor" to "Harbor curated",
                        "classic" to "Classic Stremio",
                    ),
                ),
                Row(
                    key = "homeNewEpisodes",
                    label = "New Episodes row",
                    sub = "Adds a row under Continue Watching listing episodes that aired recently for shows you were already watching. Dismiss them one at a time or clear the whole row. Off by default.",
                ),
                Row(
                    key = "homeShowAllAddonRows",
                    label = "Show every addon row",
                    sub = "By default, addon rails that duplicate the built-in ones (Trending, Popular, Top Rated, etc.) are merged so you don't see the same row twice. Turn this on to show every one, duplicates and all.",
                ),
                Row(
                    key = "hideWatchedInCatalogs",
                    label = "Hide watched titles in catalogs",
                    sub = "Movies you've watched and shows you've made progress on stop appearing in the built-in catalog rows, using your local watch history (and Trakt if connected). Continue Watching is never touched.",
                ),
                Row(
                    key = "hideUnreleased",
                    label = "Hide unreleased titles",
                    sub = "Movies and shows with a future release date stop appearing in the built-in home catalog rows, so Home only shows what you can watch right now.",
                ),
                Row(
                    key = "libraryBookmarkedOnly",
                    label = "Watchlist shows only saved titles",
                    sub = "Keep the Library Watchlist tab limited to titles you added in Stremio. Turn this off to also include anything Stremio auto-added when you pressed play.",
                ),
                Row(
                    key = "cwAdvanceNext",
                    label = "Advance Continue Watching to the next episode",
                    sub = "When you finish an episode, the Home Continue Watching card moves on to the next episode instead of sitting at 0 minutes left.",
                ),
                Row(
                    key = "cwHideCaughtUp",
                    label = "Remove shows once you're caught up",
                    sub = "On by default: once you've watched every episode that has aired, the show leaves Continue Watching and returns when a new episode drops. Turn it off to keep caught-up shows on the row.",
                ),
                Row(
                    key = "animeCwEnd",
                    label = "When the latest episode ends",
                    sub = "Hide until the next episode airs, or keep showing a countdown to when it drops.",
                    options = linkedMapOf(
                        "hide" to "Hide",
                        "timer" to "Timer",
                    ),
                ),
                Row(
                    key = "cwPlayUnreleased",
                    label = "Allow playing unreleased episodes",
                    sub = "On by default: Continue Watching lets you play the next episode even when its release date is still in the future. Turn this off to block Play until it airs. The countdown and Upcoming label stay visible either way.",
                ),
                Row(
                    key = "animeOnlyInAnimeRoom",
                    label = "Keep anime in the Anime room only",
                    sub = "Hides anime from the Home Continue Watching row. It still appears in the Anime tab's own Continue Watching.",
                ),
                Row(
                    key = "showPlaylistsTab",
                    label = "Show Playlists tab",
                    sub = "Adds a Playlists item to the navigation for browsing movies and shows from your M3U or Xtream playlists (the same ones you add for Live TV). Off by default to keep the nav tidy.",
                ),
                Row(
                    key = "smoothScroll",
                    label = "Smooth scrolling",
                    sub = "Eases mouse-wheel scrolling instead of jumping line by line. Turn off if you prefer an instant response or notice any lag.",
                ),
            ),
        ),
        Group(
            "Cards",
            listOf(
                Row(
                    key = "showCardBadges",
                    label = "Show tags on cards",
                    sub = "The New, In Cinema, Rerun. Turn off for a cleaner grid. Score chips are separate, below.",
                ),
                Row(
                    key = "top10Ribbon",
                    label = "Top 10 ribbon",
                    sub = "Mark Top 10 titles with a corner ribbon. Bookmarks move down when they share its corner.",
                ),
                Row(
                    key = "showDubBadge",
                    label = "Show DUB badge on anime cards",
                    sub = "Flags anime with an English dub. Also tags dub / sub / dual on stream sources.",
                ),
                Row(
                    key = "showDetailRatings",
                    label = "Show ratings on detail pages",
                    sub = "The ratings row on a title's detail page, next to runtime and genre.",
                ),
                Row("showImdbBadge", "IMDb Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showImdbDetail", "IMDb Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showTmdbBadge", "TMDB Cards", "The TMDB community score."),
                Row("showTmdbDetail", "TMDB Details", "The TMDB community score."),
                Row("showRtBadge", "Rotten Tomatoes Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showRtDetail", "Rotten Tomatoes Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showPopcornBadge", "Audience Cards", "Rotten Tomatoes Popcornmeter, the audience score (%)."),
                Row("showRtAudienceDetail", "Audience Details", "Rotten Tomatoes Popcornmeter, the audience score (%)."),
                Row("showMetacriticBadge", "Metacritic Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showMetacriticDetail", "Metacritic Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showLetterboxdBadge", "Letterboxd Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showLetterboxdDetail", "Letterboxd Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showMdblistBadge", "MDBList Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showMdblistDetail", "MDBList Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showTraktBadge", "Trakt Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showTraktDetail", "Trakt Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showSimklBadge", "SIMKL Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showSimklDetail", "SIMKL Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row("showMalBadge", "MAL Cards", "The little score chip printed on poster cards across your rows and grids."),
                Row("showMalDetail", "MAL Details", "The ratings row on a title's detail page, next to runtime and genre."),
                Row(
                    key = "songCardDetails",
                    label = "Show track details",
                    sub = "Display the artist and album under the title on the card.",
                ),
            ),
        ),
        Group(
            "Detail pages",
            listOf(
                Row(
                    key = "showWatchedButton",
                    label = "Mark watched button",
                    sub = "Show a button on the detail page to mark a title or episode as watched. Syncs to Trakt and Simkl if connected.",
                ),
                Row(
                    key = "resumeDetailScroll",
                    label = "Remember your place on show pages",
                    sub = "Reopen a show at the position where you left it, including its episode list.",
                ),
                Row(
                    key = "heroBackdropCarousel",
                    label = "Cycle the backdrop",
                    sub = "Fade between available backdrops. A pinned backdrop or reduced-motion preference keeps the image still.",
                ),
                Row(
                    key = "streamBackdropBlur",
                    label = "Blur stream backdrop",
                    sub = "Soften the artwork behind the stream picker.",
                ),
                Row(
                    key = "hideSpoilers",
                    label = "Blur spoilers",
                    sub = "Hides spoiler-prone episode details in episode lists until you have watched them.",
                ),
                Row(
                    key = "spoilerHideThumbnails",
                    label = "Blur thumbnails",
                    sub = "Frosts the still image on each unwatched episode in the list.",
                ),
                Row(
                    key = "spoilerHideTitles",
                    label = "Blur titles",
                    sub = "Hides the episode name, which often gives the twist away on its own.",
                ),
                Row(
                    key = "spoilerHideDescriptions",
                    label = "Blur descriptions",
                    sub = "Hides the synopsis text under each unwatched episode.",
                ),
                Row(
                    key = "blurEpisodes",
                    label = "Blur episode images on detail page",
                    sub = "Blurs the hero image and stills on the episode detail page until you click reveal.",
                ),
                Row(
                    key = "spoilerSkipNext",
                    label = "Keep the next episode visible",
                    sub = "Leave the episode you are up to clear and only blur the ones after it.",
                ),
                Row(
                    key = "showEpisodeRating",
                    label = "Show IMDb rating on episodes",
                    sub = "Shows each episode's rating. Add your free OMDb API key for real IMDb scores; without it, ratings fall back to TMDB.",
                ),
                Row(
                    key = "showEpisodeDescription",
                    label = "Show episode description",
                    sub = "Shows the episode synopsis on the cards. Turn it off to hide it.",
                ),
                Row(
                    key = "episodeCardScale",
                    label = "Card size",
                    sub = "How big episode cards are in the strip and grid layouts. Bigger cards show larger artwork.",
                    unit = "%",
                ),
                Row(
                    key = "hdEpisodeImages",
                    label = "High-quality episode images",
                    sub = "Use sharper artwork for large cards. Uses more data and may load more slowly.",
                ),
                Row(
                    key = "episodeAutoScroll",
                    label = "Jump to the next unwatched episode",
                    sub = "Scroll the episode list to the first episode you have not watched when you open a show or change season.",
                ),
                Row(
                    key = "showEpisodeJumper",
                    label = "Show episode Jump button",
                    sub = "Show a floating shortcut to jump to an episode in long lists. Automatically hides during playback.",
                ),
                Row(
                    key = "episodeHiding",
                    label = "Hide and skip episodes",
                    sub = "Adds a Hide option when you right-click an episode. Hidden episodes disappear from the list and are skipped by Up Next. A Show hidden toggle on each show lets you bring them back.",
                ),
                Row(
                    key = "episodeArcGroups",
                    label = "Group episodes by story arc",
                    sub = "Browse by story arc on supported shows, such as One Piece. Requires a TMDB key.",
                ),
            ),
        ),
        Group(
            "Library & metadata",
            listOf(
                Row(
                    key = "addonOnlyMetadata",
                    label = "Disable built-in metadata",
                    sub = "Use installed addons and providers you configured. Disable Harbor's keyless built-in metadata and fallbacks. Restart Harbor after changing this option.",
                ),
                Row(
                    key = "searchTmdbTopMatch",
                    label = "Use TMDB for Top Match in search",
                    sub = "Use your saved TMDB key for Top Match, even in addon-only mode. If unavailable or turned off, use your highest-priority metadata addon's search results.",
                ),
                Row(
                    key = "cinemetaEnabled",
                    label = "Use Cinemeta for title metadata",
                    sub = "Cinemeta supplies titles and descriptions. Turn it off when an installed metadata addon supplies them instead.",
                ),
                Row(
                    key = "tvdbSeasonExplorer",
                    label = "Season explorer",
                    sub = "Shows a season shelf with posters, names, and synopses above the episode list. Anime uses Harbor's TVDB service without a key. Regular shows use your TVDB key when set, otherwise their TMDB metadata. Turn this off to hide the shelf and stop its metadata requests.",
                ),
                Row(
                    key = "tvdbOrderPanel",
                    label = "Rich season and order panel",
                    sub = "Turns the season button into a full panel: order tabs (Aired, DVD, Absolute, and any the show has) plus a season table with air-date ranges and episode counts. On by default for anime through Harbor's TVDB service, no key needed. Add your own TVDB key to use it for regular shows too.",
                ),
                Row(
                    key = "localEpisodeSortDesc",
                    label = "Newest local episodes first",
                    sub = "Sort local library episodes in descending order.",
                ),
                Row(
                    key = "mangaEnabled",
                    label = "Enable Manga",
                    sub = "Show the Manga section in Harbor.",
                ),
            ),
        ),
        Group(
            "Trackers",
            listOf(
                Row(
                    key = "showTraktComments",
                    label = "Show comments on detail pages",
                    sub = "Adds a comments section to movie, show, and episode pages. No Trakt account needed to read them.",
                ),
                Row(
                    key = "blurComments",
                    label = "Blur comments and reviews by default",
                    sub = "Comments and reviews on detail pages stay blurred until you reveal them, even when they are not tagged as spoilers. This one switch covers Trakt and Letterboxd.",
                ),
                Row(
                    key = "showAnilistComments",
                    label = "Show AniList comments",
                    sub = "Show forum threads and comments from AniList on anime detail pages.",
                ),
                Row(
                    key = "anilistBlurComments",
                    label = "Blur comments by default",
                    sub = "Comments on anime pages are blurred until you reveal them, even if they are not tagged as spoilers.",
                ),
                Row(
                    key = "showSimklCard",
                    label = "Show your Simkl card",
                    sub = "Show a Simkl card on your profile.",
                ),
                Row(
                    key = "showLetterboxdCard",
                    label = "Show your Letterboxd card",
                    sub = "Show a Letterboxd card on your profile.",
                ),
            ),
        ),
        Group(
            "Theme & appearance",
            listOf(
                Row(
                    key = "posterQuality",
                    label = "Quality",
                    sub = "High is sized to your screen and looks identical to full res on far less memory. Balanced saves the most. Maximum keeps original resolution.",
                    options = linkedMapOf(
                        "balanced" to "Balanced",
                        "high" to "High",
                        "max" to "Maximum",
                    ),
                ),
                Row(
                    key = "posterFocusedCard",
                    label = "Focused Card",
                    sub = "Emphasize the selected card across the page while gently darkening and blurring the other cards.",
                ),
                Row(
                    key = "posterBackdropExpansion",
                    label = "Expanding Cards",
                    sub = "Expand poster cards during keyboard or remote navigation across poster rows, using preloaded wide artwork.",
                ),
                Row(
                    key = "posterDockMagnification",
                    label = "Poster dock magnification",
                    sub = "Gently magnify nearby posters as you move across a poster row.",
                ),
                Row(
                    key = "playerTitleLogo",
                    label = "Use title artwork in the player",
                    sub = "Show the movie or show logo instead of its name at the top of the player when artwork is available.",
                ),
                Row(
                    key = "playerTitleSeriesFirst",
                    label = "Show series name first in the player",
                    sub = "Lead with the show name instead of the episode title at the top of the player.",
                ),
                Row(
                    key = "harborCursor",
                    label = "Harbor cursor",
                    sub = "Use Harbor's anchor as your mouse pointer.",
                ),
                Row(
                    key = "liquidGlass",
                    label = "Use liquid glass",
                    sub = "Use liquid glass for the search pill and row scroll arrows. The appearance settings below are shared by glass surfaces across Harbor.",
                ),
                Row(
                    key = "navIconAnimations",
                    label = "Animated sidebar icons",
                    sub = "Sidebar icons play a short animation when you hover them. Turn this off to keep them as plain static icons.",
                ),
                Row(
                    key = "screensaver",
                    label = "Ambient screensaver",
                    sub = "Drift through cinematic backdrops while Harbor sits idle.",
                ),
                Row(
                    key = "playerVolumeSfx",
                    label = "Player volume sounds",
                    sub = "Play a short sound when changing the player volume. Off by default.",
                ),
                Row(
                    key = "musicSeekThumb",
                    label = "Show music seek handle",
                    sub = "Show the draggable handle on the music seek bar.",
                ),
                Row(
                    key = "musicSeekThumbHover",
                    label = "Reveal music seek handle on hover",
                    sub = "Keep the music seek handle hidden until you point at the bar.",
                ),
            ),
        ),
        Group(
            "Player layout",
            listOf(
                Row(
                    key = "playerP2pChip",
                    label = "Show P2P status chip",
                    sub = "Peers, speed and progress on the player while a P2P stream plays. Sits top left, clear of the exit button.",
                ),
                Row(
                    key = "contentAdvisoryToast",
                    label = "Content advisory on start",
                    sub = "When a movie or episode starts, briefly show its IMDb parental guide (violence, profanity, substances, frightening scenes and more) with severity. Fades on its own.",
                ),
                Row(
                    key = "contentAdvisoryShowIgnore",
                    label = "Show ignore title button",
                    sub = "Display a button on the content advisory card to permanently ignore the title.",
                ),
                Row(
                    key = "fullscreenClockEnabled",
                    label = "Show fullscreen clock",
                    sub = "The clock appears with the player controls.",
                ),
                Row(
                    key = "fullscreenClockShowSeconds",
                    label = "Show seconds",
                    sub = "Update the clock every second.",
                ),
                Row(
                    key = "fullscreenClockShowEndTime",
                    label = "Show estimated finish time",
                    sub = "Display the local time when the current video is expected to end.",
                ),
            ),
        ),
        Group(
            "Stream badges",
            listOf(
                Row(
                    key = "showQualityBadge",
                    label = "Show format chips on stream rows",
                    sub = "The picker tags each stream with resolution, HDR flavor, codec, and audio format. Off hides them all.",
                ),
            ),
        ),
        Group(
            "Hotkeys",
            listOf(
                Row(
                    key = "seekBackStepSec",
                    label = "Seek step (Back)",
                    sub = "Choose how far the keyboard arrows and player seek buttons jump.",
                    unit = "s",
                ),
                Row(
                    key = "seekForwardStepSec",
                    label = "Seek step (Forward)",
                    sub = "Choose how far the keyboard arrows and player seek buttons jump.",
                    unit = "s",
                ),
                Row(
                    key = "playerSpeedWheel",
                    label = "Scroll over the speed button to change speed",
                    sub = "Wheel up speeds playback up and wheel down slows it down, by the speed step above.",
                ),
            ),
        ),
        Group(
            "Big Picture",
            listOf(
                Row(
                    key = "bigPictureAutoStart",
                    label = "Open in Big Picture",
                    sub = "Start Harbor in the couch-friendly Big Picture layout whenever the app opens.",
                ),
                Row(
                    key = "bigPictureButton",
                    label = "Show the Big Picture button",
                    sub = "Puts a Big Picture button in the top bar so you can switch to the ten-foot layout in one click. The keyboard shortcut keeps working either way.",
                ),
                Row(
                    key = "bigPictureSound",
                    label = "Interface sounds",
                    sub = "Subtle audio feedback as you navigate Big Picture.",
                    options = linkedMapOf(
                        "none" to "Off",
                        "glass" to "Glass",
                        "modern" to "Modern",
                        "cinematic" to "Cinematic",
                        "retro" to "Retro",
                    ),
                ),
                Row(
                    key = "bigPictureMosaic",
                    label = "Animated backdrop",
                    sub = "Animate backdrop art on Big Picture screens.",
                ),
                Row(
                    key = "bigPictureBackdropZoom",
                    label = "Backdrop zoom",
                    sub = "Slowly zoom backdrop artwork on Big Picture screens.",
                ),
                Row(
                    key = "bigPictureOverscan",
                    label = "Edge margin",
                    sub = "If your TV cuts off the edges, add a margin to keep everything visible.",
                    unit = "%",
                ),
            ),
        ),
    )
}
