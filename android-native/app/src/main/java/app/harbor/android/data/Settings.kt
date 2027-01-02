package app.harbor.android.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Old saves omitted defaults. Keep those choices; new profiles use AppSettings(). */
internal fun savedSettings(value: String): AppSettings {
    val saved = nestSettingsGroups(Net.json.parseToJsonElement(value) as JsonObject)
    // PC settings/load.ts: inherit the old shared indicator only when a tracker has no saved choice.
    val legacyIndicator = saved["syncIndicator"] as? JsonPrimitive ?: JsonPrimitive(true)
    val defaults = mapOf("anilistSyncIndicator" to legacyIndicator, "malSyncIndicator" to legacyIndicator, "profileSyncIndicator" to legacyIndicator, "keepSourceNextEpisode" to JsonPrimitive(false), "animePreferImdbStreams" to JsonPrimitive(false), "engine" to JsonPrimitive("mpv"),
        // On by default once and never saved as such; whoever added a Seekr key wants the pictures.
        "seekPreviews" to JsonPrimitive(!(saved["seekrApiKey"] as? JsonPrimitive)?.content.isNullOrBlank()))
    return Net.json.decodeFromJsonElement(AppSettings.serializer(), JsonObject(defaults + saved + ("subtitleAutoSync" to JsonPrimitive(migrateSubtitleAutoSync(saved))) + ("torrentGroup" to migrateP2pChip(saved)) + ("policyGroup" to migratePolicy(saved))))
}

private val settingsGroups = mapOf(
    "torrentGroup" to listOf("directTorrentStream", "playerP2pChip", "keepStreamDownloadsInBackground", "deferTorrentEngine", "streamCacheRetentionHours", "streamCacheMaxGb", "torrentUploadLimitKbps", "torrentDisableUpload"),
    "pictureGroup" to listOf("smartPicture", "smartPictureLook", "smartPictureStrength", "smartPictureSharpen", "smartPictureLineThinner"),
    "mangaGroup" to listOf("mangaEnabled", "mangaUpscaleEnabled", "mangaUpscaleQuality", "mangaUpscaleAutoDownload", "mangaPreUpscaleDownloads", "mangaKeepUpscaledOnly", "ebooksEnabled", "navHidden", "navOrder"),
    "themeGroup" to listOf("themePreset", "themeColors", "themeBackground", "themeBackgroundDim", "themeWordmark", "themeMark", "glassBlur", "glassTint", "rowTitleScale", "playerTitleScale", "uiScale"),
    "seasonalGroup" to listOf("christmasBanner", "christmasDismissed"),
    "screenGroup" to listOf("screensaver", "screensaverDelayMin", "screensaverStyle", "screensaverPictures", "screensaverPictureSec", "screensaverShuffle"),
    "playerToolsGroup" to listOf("playerToolPlaces", "playerQualityBadge", "playerClock", "playerTimeLeft"),
    "loadingGroup" to listOf("parallelConnections", "parallelConnectionCount", "streamDiskCache", "streamDiskCacheGb", "seasonSourceLock", "tvSuggestedSource"),
    "policyGroup" to listOf("adultContent", "autoSyncOnV1", "p2pChipOffV1"),
    "homeGroup" to listOf("cwPreferEpisodeStill", "libraryBookmarkedOnly", "pageLayouts", "tvClassicHome", "homeShowAllAddonRows", "catalogsPinned", "catalogsHidden", "pinnedCatalogs"),
    "notificationGroup" to listOf("notifyEpisodes", "notifyMessages", "notifySocial", "notifyUpdates"),
)

/** Saved settings stay flat (same keys as before and as PC); grouped fields are nested only in memory. */
internal fun nestSettingsGroups(saved: JsonObject): JsonObject {
    val out = saved.toMutableMap()
    for ((group, keys) in settingsGroups) {
        val existing = (saved[group] as? JsonObject).orEmpty()
        val inner = existing + keys.mapNotNull { k -> saved[k]?.let { k to it } }
        keys.forEach { out.remove(it) }
        if (inner.isNotEmpty()) out[group] = JsonObject(inner)
    }
    return JsonObject(out)
}

internal fun flattenSettingsGroups(obj: JsonObject): JsonObject {
    val out = obj.toMutableMap()
    for (group in settingsGroups.keys) (out.remove(group) as? JsonObject)?.let { out.putAll(it) }
    return JsonObject(out)
}

internal fun encodeSettings(settings: AppSettings): String {
    val flat = flattenSettingsGroups(Net.json.encodeToJsonElement(AppSettings.serializer(), settings) as JsonObject)
    // Written even when off, so that turning it off lasts beside a Seekr key.
    return Net.json.encodeToString(JsonObject.serializer(), JsonObject(flat + ("seekPreviews" to JsonPrimitive(settings.seekPreviews))))
}

/** PC's _autoSyncOnV1: auto sync is turned on once for everyone; turning it off after that lasts. */
internal fun migrateSubtitleAutoSync(saved: JsonObject): Boolean {
    val turnedOn = ((saved["policyGroup"] as? JsonObject)?.get("autoSyncOnV1") as? JsonPrimitive)?.content == "true"
    return !turnedOn || (saved["subtitleAutoSync"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() != false
}

/** The P2P chip over the player is turned off once for everyone; turning it on after that lasts. */
private fun migrateP2pChip(saved: JsonObject): JsonObject {
    val torrent = (saved["torrentGroup"] as? JsonObject).orEmpty()
    val turnedOff = ((saved["policyGroup"] as? JsonObject)?.get("p2pChipOffV1") as? JsonPrimitive)?.content == "true"
    return JsonObject(if (turnedOff) torrent else torrent - "playerP2pChip")
}

/** Settings saved before the adult content switch keep what is installed working (AdultContent.BEFORE). */
private fun migratePolicy(saved: JsonObject): JsonObject {
    val policy = (saved["policyGroup"] as? JsonObject).orEmpty()
    return JsonObject(mapOf("adultContent" to JsonPrimitive(AdultContent.BEFORE)) + policy + ("autoSyncOnV1" to JsonPrimitive(true)) + ("p2pChipOffV1" to JsonPrimitive(true)))
}

/**
 * A stream filter, as Harbor's saved stream filters (`src/lib/streams/custom-filters.ts`):
 * every non-empty field must match. Empty sets mean "any".
 */
@Serializable
data class StreamFilter(
    /** 2160, 1080, 720, 480. */
    val resolutions: Set<Int> = emptySet(),
    /** "remux", "bluray", "web". */
    val sources: Set<String> = emptySet(),
    /** "hevc", "av1", "h264". */
    val codecs: Set<String> = emptySet(),
    val requireHdr: Boolean = false,
    val cachedOnly: Boolean = false,
    /** 0 is no limit. */
    val maxSizeGb: Int = 0,
) {
    val active: Boolean
        get() = resolutions.isNotEmpty() || sources.isNotEmpty() || codecs.isNotEmpty() || requireHdr || cachedOnly || maxSizeGb > 0
}

/**
 * A custom badge, as Harbor's (src/lib/stream-badges.ts CustomBadgeRule): streams whose text
 * matches `pattern` get it, drawn from `image` or as a text tag in its colours.
 */
@Serializable
data class BadgeRule(
    val id: String,
    val name: String,
    val pattern: String,
    val enabled: Boolean = true,
    val image: String? = null,
    val tagColor: String? = null,
    val textColor: String? = null,
    val borderColor: String? = null,
    /** filled, outlined, bordered, or "filled and bordered". */
    val tagStyle: String? = null,
)

/**
 * A saved subtitle look, as Harbor's style-bar presets (src/lib/player/sub-presets.ts).
 * Size is Harbor's font px (32 is the default); bottom is a fraction of the height.
 */
@Serializable
data class SubLook(
    val id: String,
    val name: String,
    val background: String = "shadow",
    val font: String = "inter",
    val size: Int = 32,
    val bold: Boolean = false,
    val color: Long = 0xFFFFFFFF,
    val outlineColor: Long = 0xFF000000,
    val outlineSize: Float = 2f,
    val bottom: Float = 0.08f,
    val assOverride: String = "no",
    val boxOpacity: Float = 0.6f,
    val boxColor: Long = 0xFF000000,
    val opacity: Float = 1f,
) {
    /** The same look, whatever it is called. */
    fun sameAs(other: SubLook) = copy(id = "", name = "") == other.copy(id = "", name = "")

    companion object {
        val SEED = listOf(
            SubLook("english", "English", background = "shadow", size = 28, outlineSize = 0f, bottom = 0.06f, assOverride = "scale"),
            SubLook("foreign", "Foreign", background = "outline", size = 40, outlineSize = 2f, bottom = 0.08f, assOverride = "scale"),
            SubLook("arabic", "Arabic", background = "outline", font = "arabic", size = 40, outlineSize = 2f, bottom = 0.08f, assOverride = "force"),
        )
    }
}

/**
 * The settings Harbor has that Harbor native can act on, kept per profile like Harbor's.
 * Defaults follow Harbor's (`src/lib/settings/defaults.ts`) unless a comment says why not.
 */
@Serializable
data class AppSettings(
    // Mirrors PC src/lib/ebook/reader-state.ts and settings/{defaults,types}.ts.
    val ebookReader: app.harbor.android.data.ebook.EbookReaderSettings = app.harbor.android.data.ebook.EbookReaderSettings(),

    /** Last choice in the detail page's library split button, scoped with the profile. */
    val libraryAddScope: String = "library",
    // ---- Playback: player ----
    /** "auto" (Media3, then mpv if needed), "mpv" or "media3". */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val engine: String = "auto",
    /** Move a video that fails to play to the other engine (once per video), whichever engine is chosen. */
    val switchEngineOnError: Boolean = true,
    val rememberAudioTracks: Boolean = true,
    val preferOfflineDownloads: Boolean = true,
    val autoDownloadNext: Boolean = false,
    val playerTitleArtwork: Boolean = true,
    val hideWatchedRecommendations: Boolean = false,
    val allowFutureEpisodes: Boolean = true,
    /** Harbor PC's "On still-airing series": More Like This after the latest aired episode, even with later ones listed. */
    val moreLikeThisOnAiringSeries: Boolean = false,
    /** Harbor PC's "Use TMDB for Top Match in search". */
    val searchTmdbTopMatch: Boolean = true,
    /** Thumbnails above the seek bar while you scrub (Harbor PC's seek preview). Off until asked for: reading frames takes a second decoder. */
    val seekPreviews: Boolean = false,
    /** Your own Seekr key: its preview sprites come before frames read from the video. */
    val seekrApiKey: String = "",
    val assStripStyles: Boolean = false,
    /** Start where you left off; off starts every video from the beginning. */
    val resumePlayback: Boolean = true,
    /** Show "Resumed at 12:34 · Start over" when resuming. */
    val resumeNotice: Boolean = false,
    val seekBackSec: Float = 10f,
    val seekForwardSec: Float = 10f,
    val seekBackLongSec: Float = 30f,
    val seekForwardLongSec: Float = 30f,
    val slowSpeed: Float = 0.5f,
    val speedDownStep: Float = 0.25f,
    val speedUpStep: Float = 0.25f,
    val playbackSpeeds: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f),
    val sleepMinutes: List<Int> = listOf(15, 30, 45, 60, 90),
    /** Harbor hides the lock by default on desktop; on a phone it's the screen-lock button. */
    val screenLock: Boolean = false,
    /** "Fit", "Fill" or "Stretch". */
    val defaultFit: String = "Fill",

    // ---- Playback: between episodes ----
    val autoPlayNextEpisode: Boolean = true,
    /** When Up Next shows: seconds before the end; 0 means at the credits (when known), else 45 s. */
    val nextEpisodeLeadSec: Int = 0,
    val autoSkipRecap: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val showSkipButton: Boolean = true,
    /** Hide the Skip button after this many seconds; 0 keeps it for the whole segment. */
    val skipButtonHideSec: Int = 0,
    /**
     * Harbor's "More like this" end screen: 0 off, -1 when playback finishes, else that many
     * seconds before the end (the film shrinks to a corner and keeps playing).
     */
    val endScreenLeadSec: Int = -1,
    /** Seconds before the end screen acts on its own; 0 leaves it open. */
    val endScreenCountdownSec: Int = 15,
    /** "close" closes the player when the countdown ends; "play" starts the focused title. */
    val endScreenOnZero: String = "close",
    /** The Chapters control in the player (hidden by default, as in Harbor's player layout). */
    val chapterMenu: Boolean = false,
    /** Chapter marks on the seek bar (the Chapters menu's toggle). */
    val seekBarChapters: Boolean = false,
    /** Harbor's content advisory: the IMDb parental guide, briefly, when a title starts. */
    val contentAdvisoryToast: Boolean = false,
    val contentAdvisoryKeepExpanded: Boolean = false,
    /** "colored" or "monochrome". */
    val contentAdvisoryTheme: String = "monochrome",
    val contentAdvisoryShowIgnore: Boolean = true,
    /** IMDb ids whose advisory you chose to never see again. */
    val contentAdvisoryIgnored: List<String> = emptyList(),

    // ---- Playback: sources ----
    val autoNextStreamOnStall: Boolean = false,
    val stallSec: Int = 10,
    // Legacy backup fields only. Remembered streams and source continuity are always enabled.
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val keepSourceNextEpisode: Boolean = true,
    val rememberLastStream: Boolean = true,

    // ---- mpv ----
    /** "auto" (hardware, then copy-back, then software), "on" (hardware only), "off". */
    val mpvHwdec: String = "auto",
    /** "balanced", "performance" or "quality". */
    val mpvQuality: String = "balanced",
    val downmixStereo: Boolean = false,
    val audioPassthrough: Boolean = false,
    val audioPassthroughFormats: Set<String> = setOf("ac3", "eac3", "dts", "dts-hd", "truehd"),
    /** Loudest mpv may go, as a multiple of 100%. */
    val volumeBoostMax: Int = 2,
    /** "auto", "small", "large". */
    val bufferSize: String = "auto",
    val audioNormalize: Boolean = false,
    /** "off", "bass", "voice", "bass-reduce", "night". */
    val audioProfile: String = "off",
    /** One mpv option per line, as key=value. */
    val mpvExtraOptions: String = "",
    val anime4kAnimeOnly: Boolean = true,
    val anime4kIndicator: Boolean = true,

    // ---- Languages ----
    /** Audio languages in order of preference; empty means the device language. */
    val audioLanguages: List<String> = emptyList(),
    /** More subtitle languages to try, after the main one. */
    val subtitleFallbacks: List<String> = emptyList(),
    val subtitlesOffByDefault: Boolean = false,
    /** Harbor's default is off; inside-the-video subtitles are in sync with the file, so Harbor prefers them. */
    val preferEmbeddedSubs: Boolean = false,
    /** Auto sync by audio (and its speech model) at all: experimental, so off until you turn it on. */
    @kotlinx.serialization.EncodeDefault val subtitleAutoSync: Boolean = true,
    val subtitleAutoSyncAsr: Boolean = true,
    /** Continue watching: dismissing a card also deletes its saved position on Trakt, Simkl and PublicMetaDB. */
    val cwClearProviderProgress: Boolean = false,
    /** Episode numbers on show pages, from TVDB (PC's tvdbSeasonType): "aired", "official", "dvd", "absolute" or "alternate". */
    val tvdbSeasonType: String = "aired",
    /** Settings → Home → Anime identity (experimental), as PC: the offline database and what may use it. All off. */
    val animeIdentityEnabled: Boolean = false,
    val animeIdentityRepairEnabled: Boolean = false,
    val animeIdentityLiveScrobbleEnabled: Boolean = false,
    /** "Moonshine language": "auto" follows the selected audio track; or one of Moonshine.LANGUAGES. */
    val subtitleMoonshineLanguage: String = "auto",
    /** Auto sync goes straight to the speech model (when installed), skipping the speech-timing pass. */
    val autoSyncAlwaysSpeech: Boolean = false,
    val autoSyncApplyCorrections: Boolean = false,
    val hideSdh: Boolean = false,
    /** A second subtitle shown at the same time (mpv); empty is off. */
    val secondarySubLanguage: String = "",
    /** mpv sub-ass-override: "no", "scale", "force". */
    val assOverride: String = "no",
    val subBold: Boolean = false,
    val subBoxOpacity: Float = 0.6f,
    /** "left", "center", "right". */
    val subAlignX: String = "center",
    val subtitleAddons: Boolean = true,
    /** TMDB's language for titles and descriptions; empty follows the device. */
    val metadataLanguage: String = "",
    /** Titles in their own language: empty follows the device, "original" keeps the release title. */
    val titleLanguage: String = "",

    // ---- Sources ----
    /** "harbor", "addon", "size-desc", "size-asc" or "seeders-desc" across addons. */
    val streamSort: String = "addon",
    /** TV: sources this TV can play smoothly (its screen, its connection) first, else quality order only. */
    val smoothSourcesFirst: Boolean = true,
    val streamFilter: StreamFilter = StreamFilter(),
    /** "off", "balanced" (hide CAM and fakes) or "strict" (also tiny files). */
    val safetyFilter: String = "balanced",
    /** Language names to prefer in source titles ("English", "French"…). */
    val streamLanguages: List<String> = emptyList(),
    val requireStreamLanguage: Boolean = false,
    val torrentsDisabled: Boolean = false,
    val showFilename: Boolean = false,
    val addonTimeoutSec: Int = 30,
    /** Harbor's "Prefer IMDb IDs for anime": ask addons under the episode's verified IMDb mapping. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val animePreferImdbStreams: Boolean = true,

    // ---- Library and cards ----
    val showRatingBadge: Boolean = true,
    val tvScaleScoreBadges: Boolean = true,
    val tvScoreSources: Set<String> = setOf("imdb", "rt", "mal", "simkl"),
    /** Harbor's card badges: "In cinema" and "New" at the top left. */
    val showCardBadges: Boolean = true,
    /** The top award a title won, on its card. Null (never chosen) follows [showCardBadges], as before the two were separate. */
    val awardOnCards: Boolean? = null,
    /** Harbor's DUB tab on anime cards with an English dub airing (AniSchedule). */
    val showDubBadge: Boolean = true,
    /** Harbor's Trakt comments on title pages (off by default, as Harbor). */
    val showTraktComments: Boolean = false,
    /** Letterboxd's average and popular reviews on movie pages. */
    val showLetterboxdDetail: Boolean = true,
    // ---- Trackers (Harbor's trakt/simkl/anilist/mal/letterboxd panels), with Harbor's defaults ----
    /** Comments and reviews stay blurred until tapped (Trakt and Letterboxd). */
    val blurComments: Boolean = false,
    val useTraktAvatar: Boolean = false,
    val useSimklAvatar: Boolean = false,
    val useAnilistAvatar: Boolean = false,
    val useMalAvatar: Boolean = false,
    // PC settings/defaults.ts: public profile sharing is always opt-in.
    val shareWatchPresence: Boolean = false,
    val showSimklCard: Boolean = false,
    val showLetterboxdCard: Boolean = false,
    val simklScrobble: Boolean = true,
    /** Simkl's community score on title pages. */
    val showSimklBadge: Boolean = true,
    val simklEnableUserRatings: Boolean = true,
    val simklHomeRails: Boolean = false,
    val simklUpNextRail: Boolean = false,
    val simklTrendingRail: Boolean = false,
    val simklMoviesPlan: Boolean = true,
    val simklShowsWatching: Boolean = true,
    val simklShowsPlan: Boolean = true,
    val simklAnimeWatching: Boolean = true,
    val simklAnimePlan: Boolean = true,
    val anilistAutoSync: Boolean = true,
    val showAnilistComments: Boolean = false,
    val anilistBlurComments: Boolean = false,
    val malAutoSync: Boolean = true,
    /** Watching a finished anime marks it Rewatching and counts the rewatch. */
    val anilistCountRewatches: Boolean = true,
    val malCountRewatches: Boolean = true,
    /** The badge over the player when an episode syncs to a tracker. */
    val syncIndicator: Boolean = true,
    // PC settings/types.ts and defaults.ts; the legacy shared switch remains for TV.
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val anilistSyncIndicator: Boolean = true,
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val malSyncIndicator: Boolean = true,
    /** PC profile-sync notifications on the shared sync pill host. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault
    val profileSyncIndicator: Boolean = true,
    /** "top-left", "top-right", "bottom-left", "bottom-right", "bottom-center". */
    val syncIndicatorPosition: String = "top-right",
    val letterboxd: LetterboxdSettings = LetterboxdSettings(),
    /** PublicMetaDB: save resume points and finished titles as you watch (publicmetadbScrobbleEnabled). */
    val pmdbScrobble: Boolean = true,
    /** PMDB's resume points in Continue watching (cwSources.publicmetadb, off by default as in Harbor). */
    val pmdbInContinueWatching: Boolean = false,
    /** Harbor's X-Ray in the player: who's in it, the crew and the facts. */
    val xrayEnabled: Boolean = false,
    // ---- More of Harbor's options ----
    /** Keep anime out of Home, Movies and Shows; it stays in the Anime view. */
    val animeRoomOnly: Boolean = true,
    /** Drop titles you have watched from catalog rows. */
    val hideWatched: Boolean = false,

    // ---- Continue watching, as Harbor PC (Settings > Library > Home) ----
    /** A finished episode's card moves on to the next episode. */
    val cwAdvanceNext: Boolean = true,
    /** A show with every aired episode watched leaves the row (with the Timer, kept as "Caught up" when off). */
    val cwHideCaughtUp: Boolean = true,
    /** "When the latest episode ends": "hide" until the next one airs, or a "timer" counting down to it. */
    val cwEnd: String = "hide",
    /** Play an upcoming episode from its countdown card before it airs. */
    val cwPlayUnreleased: Boolean = true,
    val libraryHiddenTabs: Set<String> = emptySet(),
    /** A check on the posters of titles you have watched. */
    val watchedBadge: Boolean = true,
    /** A bookmark on the posters of titles in your list. */
    val watchlistBookmark: Boolean = true,
    /** Home's "New Episodes" row: the last two weeks of episodes from your shows. */
    val newEpisodesRow: Boolean = false,
    /** Title pages open with the whole synopsis, not four lines. */
    val fullDescriptions: Boolean = false,
    /** Without a TMDB key, fill title pages from TVMaze and imdbapi.dev (Harbor's keyless data). */
    val keylessDetails: Boolean = true,
    /** Show pages reopen on the season you last looked at. */
    val rememberSeason: Boolean = true,
    /** Harbor's Season Explorer: a shelf of season posters, names and synopses above the episodes. */
    val tvdbSeasonExplorer: Boolean = true,
    /** The stream's quality (4K, 1080p) next to the title in the player. */
    val qualityInPlayer: Boolean = false,
    /** Delete a downloaded file once you finish watching it. */
    val deleteAfterWatching: Boolean = false,
    // ---- Harbor's Languages & subtitles ----
    /** Audio and subtitle tracks whose name has one of these words are never picked on their own. */
    val skipTrackWords: List<String> = listOf("commentary"),
    /** Home rows only show titles first made in these languages; empty shows all. */
    val homeLanguages: List<String> = emptyList(),
    /** Nudge Home's rows toward your region (TMDB's region and release dates). */
    val favourRegion: Boolean = true,
    /** Your region for TMDB (two letters); empty follows the device. */
    val region: String = "",
    /** Titles and descriptions in the metadata language (TMDB), each on its own switch. */
    val translateTitles: Boolean = true,
    val translateOverviews: Boolean = true,
    /** Logo and poster language on TMDB; empty follows the metadata language. */
    val imageLanguage: String = "",
    /** With audio already in your subtitle language, pick a forced track (signs only), else none. */
    val forcedSubsNativeAudio: Boolean = false,
    /** Open the subtitle menu when a video starts, to choose before watching. */
    val chooseSubsBeforePlayback: Boolean = false,
    /** Switch to a better match when addon subtitles arrive after one was picked. */
    val upgradeSubtitles: Boolean = false,
    /** A dot on the subtitles button while subtitles are on. */
    val subIndicatorDot: Boolean = true,
    /** Harbor's display language (PC lib/i18n): the menus, buttons and labels. */
    val appLanguage: String = "en",
    /** The second subtitle's size, against the first. */
    val secondSubScale: Float = 0.85f,
    val subOutlineColor: Long = 0xFF000000,
    /** Outline thickness, in px at 1080p (Harbor's scale: 0â10). */
    val subOutlineSize: Float = 2f,
    val subFont: String = "inter",
    /** Where subtitles sit: Harbor's nine places ("bottom", "top-left", "center"â¦). */
    val subPosition: String = "bottom",
    val subOpacity: Float = 1f,
    val subBoxColor: Long = 0xFF000000,
    /** Show the offset on screen while nudging subtitle timing. */
    val subSyncIndicator: Boolean = true,
    val subsInPip: Boolean = true,
    /** Native subtitle sources, as Harbor's (their keys live with the other provider keys). */
    val subdlEnabled: Boolean = false,
    val subsourceEnabled: Boolean = false,
    val wyzieEnabled: Boolean = true,
    val openSubtitlesEnabled: Boolean = false,
    // ---- Harbor's Playback pages ----
    /** mpv picture adjustments, -100..100 (Harbor's Picture tab). */
    val picBrightness: Int = 0,
    val picContrast: Int = 0,
    val picSaturation: Int = 0,
    val picGamma: Int = 0,
    /** HDR tone-mapping curve for mpv: auto, bt.2390, hable, mobius, reinhard, clip. */
    val toneMapping: String = "auto",
    /** The volume and brightness level on screen while swiping the edges. */
    val volumePopup: Boolean = true,
    /** The source picker: which kind of source it opens on, and whether source text starts in full. */
    val defaultSourceMode: String = "Both",
    val pickerFullDescription: Boolean = true,
    /** Harbor's Picker layout: "stremio" (a flat list, by addon) or "condensed" (a top pick, quality tiles and a drawer). */
    val pickerLayout: String = "stremio",
    /** Refresh beside Back in the picker header, instead of at the far end. */
    val pickerRefreshNextToBack: Boolean = false,
    /** Harbor's Stream badges: the format chips on stream rows, and the badge kinds you hid. */
    val showQualityBadge: Boolean = true,
    val hiddenBadges: Set<String> = emptySet(),
    /** Badge art you picked: badge kind id to an image address (https, or a file Harbor saved). */
    val badgeArt: Map<String, String> = emptyMap(),
    /** Harbor's custom badge rules: your own badges, matched against each stream's text. */
    val badgeRules: List<BadgeRule> = emptyList(),
    /** Harbor's Ad skip tab: community-marked injected ads, the report button, and auto-skip. */
    val adSkipEnabled: Boolean = false,
    val adReportAlwaysShow: Boolean = false,
    val autoSkipAd: Boolean = false,
    /** Harbor's Motion tab: mpv's frame interpolation. */
    val motionSmoothing: Boolean = false,
    /** Harbor's More shaders: the picture shaders turned on (catalog id to the variant picked, "" for the default). */
    val moreShaders: Map<String, String> = emptyMap(),
    /** Harbor's Trailers tab: trailers in the Home hero and on title pages, their sound and quality. */
    val heroTrailers: Boolean = false,
    val detailTrailerAutoplay: Boolean = false,
    val trailerAudio: Boolean = false,
    /** auto, 360p, 720p or 1080p. */
    val trailerQuality: String = "auto",
    /** Harbor's typography: a font pair id, or "file:<path>" for a font you uploaded. */
    val fontPair: String = "sentient-switzer",
    /** Fonts you uploaded (paths in the app's storage), for the app and subtitles. */
    val customFonts: List<String> = emptyList(),
    /** Streaming catalogs you turned on or off (StreamingServices); missing keys use Harbor's default. */
    val streaming: Map<String, Boolean> = emptyMap(),
    /** Harbor's saved subtitle looks, picked from the style bar in the player. */
    val subLooks: List<SubLook> = SubLook.SEED,
    /** IMDb rating on each episode (OMDb with a key, else TMDB). */
    val showEpisodeRating: Boolean = true,
    val hidePosterTitles: Boolean = false,
    val posterRadius: Int = 12,
    val posterScale: Float = 1f,
    /** Harbor's Card title size: the titles under poster cards, apart from the rest of the interface. */
    val cardTitleScale: Float = 1f,
    /** Harbor's Spooktober banner: null (Harbor's default, small), "disabled", "small" or "below-hero". */
    val spooktoberBanner: String? = null,
    /** From older versions, whose X shrank the banner; no longer read. */
    val spooktoberDismissed: Boolean = false,
    val showTop10: Boolean = false,
    val heroAutoRotate: Boolean = true,
    /** Big Picture's Edge margin on a TV: the share of the screen kept clear for overscan (0 to 0.05). */
    val tvOverscan: Float = 0.05f,
    /** Once the TV menu's place. The side bar is its only one now; kept so older backups still read. */
    val tvNavSide: String = "top",
    val hideUnreleased: Boolean = false,
    val hideAnime: Boolean = false,
    val traktInContinueWatching: Boolean = true,
    val episodesNewestFirst: Boolean = false,
    /** Harbor's episode views: "list", "strip" (one sideways row) or "grid". */
    val episodeLayout: String = "list",
    val showEpisodeDescription: Boolean = true,
    val hideSpoilers: Boolean = false,
    val spoilerThumbnails: Boolean = true,
    val spoilerTitles: Boolean = true,
    val spoilerDescriptions: Boolean = true,
    /** Episode card size on title pages: 0 default, 1 large, 2 extra large (Harbor's Card size). */
    val episodeCardSize: Int = 0,
    /** Harbor's My Groups in the library: MDBList and Trakt lists, some pinned to Home. */
    val libraryGroups: List<LibraryGroup> = emptyList(),
    val libraryGroupSections: List<LibraryGroupSection> = emptyList(),


    // ---- Appearance and profiles ----
    /** Your own accent colour; [DEFAULT_ACCENT] leaves it to the theme. */
    val accent: Long = DEFAULT_ACCENT,
    val themeGroup: ThemeSettings = ThemeSettings(),
    /** "Who's watching?" on every launch when there are several profiles. */
    val askProfileOnLaunch: Boolean = true,
    /** PC: account/nuvio-synced-addons-card.tsx. Applies to actual catalog and stream sources. */
    val nuvioAddonMode: String = "separate",
    val torrentGroup: TorrentEngineSettings = TorrentEngineSettings(),
    val pictureGroup: SmartPictureSettings = SmartPictureSettings(),
    val mangaGroup: MangaSettings = MangaSettings(),
    val seasonalGroup: SeasonalSettings = SeasonalSettings(),
    val screenGroup: ScreenSettings = ScreenSettings(),
    val loadingGroup: StreamLoadingSettings = StreamLoadingSettings(),
    val notificationGroup: NotificationSettings = NotificationSettings(),
    val homeGroup: HomeSettings = HomeSettings(),
    val playerToolsGroup: PlayerToolsSettings = PlayerToolsSettings(),
    @kotlinx.serialization.EncodeDefault
    val policyGroup: PolicySettings = PolicySettings(),
) {
    companion object { const val DEFAULT_ACCENT = 0xFFF0A35E }

    val themePreset: String get() = themeGroup.themePreset
    val themeColors: app.harbor.android.data.theme.CustomColors? get() = themeGroup.themeColors
    val themeBackground: String? get() = themeGroup.themeBackground
    val themeBackgroundDim: Float get() = themeGroup.themeBackgroundDim
    val glassBlur: Float get() = themeGroup.glassBlur
    val glassTint: Float get() = themeGroup.glassTint
    val themeWordmark: String? get() = themeGroup.themeWordmark
    val themeMark: String? get() = themeGroup.themeMark
    val rowTitleScale: Float get() = themeGroup.rowTitleScale
    val playerTitleScale: Float get() = themeGroup.playerTitleScale
    val uiScale: Float get() = themeGroup.uiScale
    fun withTheme(change: (ThemeSettings) -> ThemeSettings): AppSettings = copy(themeGroup = change(themeGroup))
    val directTorrentStream: Boolean get() = torrentGroup.directTorrentStream
    val playerP2pChip: Boolean get() = torrentGroup.playerP2pChip
    val keepStreamDownloadsInBackground: Boolean get() = torrentGroup.keepStreamDownloadsInBackground
    val deferTorrentEngine: Boolean get() = torrentGroup.deferTorrentEngine
    val streamCacheRetentionHours: Int get() = torrentGroup.streamCacheRetentionHours
    val streamCacheMaxGb: Int get() = torrentGroup.streamCacheMaxGb
    val torrentUploadLimitKbps: Int get() = torrentGroup.torrentUploadLimitKbps
    val torrentDisableUpload: Boolean get() = torrentGroup.torrentDisableUpload
    val smartPicture: Boolean get() = pictureGroup.smartPicture
    val smartPictureLook: String get() = pictureGroup.smartPictureLook
    val smartPictureStrength: String get() = pictureGroup.smartPictureStrength
    val smartPictureSharpen: Boolean get() = pictureGroup.smartPictureSharpen
    val smartPictureLineThinner: Boolean get() = pictureGroup.smartPictureLineThinner
    val mangaEnabled: Boolean get() = mangaGroup.mangaEnabled
    val mangaUpscaleEnabled: Boolean get() = mangaGroup.mangaUpscaleEnabled
    val mangaUpscaleQuality: String get() = mangaGroup.mangaUpscaleQuality
    val mangaUpscaleAutoDownload: Boolean get() = mangaGroup.mangaUpscaleAutoDownload
    val mangaPreUpscaleDownloads: Boolean get() = mangaGroup.mangaPreUpscaleDownloads
    val mangaKeepUpscaledOnly: Boolean get() = mangaGroup.mangaKeepUpscaledOnly
    val ebooksEnabled: Boolean get() = mangaGroup.ebooksEnabled
    val navHidden: List<String> get() = mangaGroup.navHidden
    val navOrder: List<String> get() = mangaGroup.navOrder
    /** A section in the bar, rail and your picture's menu (PC nav ids: plugins, live, calendar, collections, downloads). */
    fun navShown(id: String): Boolean = id !in mangaGroup.navHidden
    val christmasBanner: String? get() = seasonalGroup.christmasBanner
    val christmasDismissed: Boolean get() = seasonalGroup.christmasDismissed
    /** AdultContent.HIDE, SHOW or BEFORE. */
    val adultContent: String get() = policyGroup.adultContent
    val cwPreferEpisodeStill: Boolean get() = homeGroup.cwPreferEpisodeStill
    val libraryBookmarkedOnly: Boolean get() = homeGroup.libraryBookmarkedOnly
    fun pageLayout(page: String): PageLayout = homeGroup.pageLayouts[page] ?: PageLayout()
    fun withPageLayout(page: String, layout: PageLayout): AppSettings =
        copy(homeGroup = homeGroup.copy(pageLayouts = if (layout.changed) homeGroup.pageLayouts + (page to layout) else homeGroup.pageLayouts - page))
    val seasonSourceLock: Boolean get() = loadingGroup.seasonSourceLock
    val screensaver: Boolean get() = screenGroup.screensaver
    val screensaverDelayMin: Int get() = screenGroup.screensaverDelayMin
    val screensaverStyle: String get() = screenGroup.screensaverStyle
    val screensaverPictures: List<String> get() = screenGroup.screensaverPictures
    val screensaverPictureSec: Int get() = screenGroup.screensaverPictureSec
    val screensaverShuffle: Boolean get() = screenGroup.screensaverShuffle
    val playerToolPlaces: Map<String, String> get() = playerToolsGroup.playerToolPlaces
    val playerQualityBadge: Boolean get() = playerToolsGroup.playerQualityBadge
    val playerClock: Boolean get() = playerToolsGroup.playerClock
    val playerTimeLeft: Boolean get() = playerToolsGroup.playerTimeLeft
    fun withPlayerTools(change: (PlayerToolsSettings) -> PlayerToolsSettings): AppSettings = copy(playerToolsGroup = change(playerToolsGroup))
    val autoSyncExperimental: Boolean get() = subtitleAutoSync
}

/** The player's own layout on phones and tablets ("Edit player layout" in its More menu). */
@Serializable
data class PlayerToolsSettings(
    /** Buttons you moved: a PlayerTool id to a ToolPlace id. The rest are where they usually are. */
    val playerToolPlaces: Map<String, String> = emptyMap(),
    /** "4K HDR" beside the title, measured from the picture. */
    val playerQualityBadge: Boolean = true,
    /** The time now and when the video ends, under the title. */
    val playerClock: Boolean = false,
    /** The time left instead of the length, at the end of the seek bar. */
    val playerTimeLeft: Boolean = false,
)

/** Grouped so AppSettings stays under the JVM 255-slot constructor limit; saved flat (see flattenSettingsGroups). */
@Serializable
data class TorrentEngineSettings(
    // ---- Local P2P torrent engine (mirrors PC src/lib/settings/defaults.ts + p2p_android.rs) ----
    /** Stream torrents locally without a debrid service when P2P is allowed. */
    val directTorrentStream: Boolean = true,
    /** Show peers, download speed and progress chip on the player during local P2P playback. PC has it on. */
    val playerP2pChip: Boolean = false,
    /** When off (default), pauses/stops transfers as soon as playback ends (keep seeding off). */
    val keepStreamDownloadsInBackground: Boolean = false,
    /** When on, starts the local engine only on the first P2P stream instead of at launch. */
    val deferTorrentEngine: Boolean = false,
    /** Hours to keep cached stream files on disk; 0 deletes files when playback ends. */
    val streamCacheRetentionHours: Int = 12,
    /** Maximum stream cache size in GB; 0 is unlimited. */
    val streamCacheMaxGb: Int = 20,
    /** Upload cap in KiB/s (PC p2p_android.rs defaults to 512 KiB/s to protect Wi-Fi airtime); 0 disables upload. */
    val torrentUploadLimitKbps: Int = 512,
    /** Leech-only mode: disables uploading to peers completely. */
    val torrentDisableUpload: Boolean = false,
)

/** How a video's data arrives: several connections, and its loaded part kept on storage (PC's disk cache). */
@Serializable
data class StreamLoadingSettings(
    val parallelConnections: Boolean = false,
    /** 2 to 4. */
    val parallelConnectionCount: Int = 4,
    val streamDiskCache: Boolean = false,
    /** Most storage for one video, in GB; 0 is a tenth of the free space. */
    val streamDiskCacheGb: Int = 0,
    /** PC's "Stay on one source for a season" (SeasonSources). */
    val seasonSourceLock: Boolean = false,
    /** Android TV: the source that suits the TV and its connection best is first in the list, marked. */
    val tvSuggestedSource: Boolean = true,
)

@Serializable
data class SmartPictureSettings(
    // PC src/lib/settings/types.ts: manual shader choices rest while Smart picture is on.
    val smartPicture: Boolean = false,
    val smartPictureLook: String = "faithful",
    val smartPictureStrength: String = "light",
    val smartPictureSharpen: Boolean = true,
    val smartPictureLineThinner: Boolean = false,
)

@Serializable
data class MangaSettings(
    // ---- Manga (phones & tablets only; mirrors src/lib/settings/defaults.ts) ----
    val mangaEnabled: Boolean = true,
    val mangaUpscaleEnabled: Boolean = false,
    /** "fast" or "best". */
    val mangaUpscaleQuality: String = "fast",
    val mangaUpscaleAutoDownload: Boolean = true,
    val mangaPreUpscaleDownloads: Boolean = true,
    val mangaKeepUpscaledOnly: Boolean = true,
    // ---- Optional sections (PC install features: ebook, manga; Anime uses hideAnime) ----
    val ebooksEnabled: Boolean = true,
    /**
     * Sections turned off in Settings > Customize navigation, by PC's nav ids (PC navCustomization.hidden). Anime,
     * Manga and eBooks keep their own switches above.
     */
    val navHidden: List<String> = emptyList(),
    /**
     * Your sections in the order you put them, by PC's nav ids; empty is Harbor's own order. After "menu" come
     * the ones in your picture's menu (ui/BarOrder.kt).
     * Not PC's navCustomization.order: only the first four fit in the bar, so arranging it mustn't move PC's sidebar.
     */
    val navOrder: List<String> = emptyList(),
)

/** Choices whose default changed over time, so they are always written out. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class PolicySettings(
    @kotlinx.serialization.EncodeDefault val adultContent: String = AdultContent.HIDE,
    @kotlinx.serialization.EncodeDefault val autoSyncOnV1: Boolean = true,
    @kotlinx.serialization.EncodeDefault val p2pChipOffV1: Boolean = true,
)

/** What Home shows. */
@Serializable
data class HomeSettings(
    /** PC's "Prefer episode still artwork": a card you're partway through shows its episode's picture (CwEpisodeStill). */
    val cwPreferEpisodeStill: Boolean = false,
    /** The Library tab lists only what you saved, not what Stremio added when you pressed play. */
    val libraryBookmarkedOnly: Boolean = true,
    /** How you arranged Home, Movies, Shows and Anime, by "home", "movies", "shows" and "anime" ([PageRows]). */
    val pageLayouts: Map<String, PageLayout> = emptyMap(),
    /** PC's homeMode "classic": Continue Watching, then your addons' catalogs in install order. Named when only a TV had it. */
    val tvClassicHome: Boolean = false,
    /** Addon rows that repeat one of Harbor's own show as well. */
    val homeShowAllAddonRows: Boolean = false,
    /** The Catalogs page: what sits on top, in order, and what stays away ([AddonCatalogs.Entry.key]). */
    val catalogsPinned: List<String> = emptyList(),
    val catalogsHidden: List<String> = emptyList(),
    /** Catalogs you placed on Home, Movies, Shows or Anime. */
    val pinnedCatalogs: List<PinnedCatalog> = emptyList(),
)

/** Big Picture's screensaver (TV). */
@Serializable
data class ScreenSettings(
    val screensaver: Boolean = true,
    /** Idle minutes before it starts. */
    val screensaverDelayMin: Int = 5,
    /** "ambient" (Artwork), "dark" (Dark clock) or "custom" (My pictures). */
    val screensaverStyle: String = "ambient",
    /** Web addresses (http/https) shown when [screensaverStyle] is "custom". */
    val screensaverPictures: List<String> = emptyList(),
    /** Seconds each custom picture stays on screen (5, 10, 20, 30 or 60). */
    val screensaverPictureSec: Int = 20,
    val screensaverShuffle: Boolean = false,
)

/** Android's own notifications (phones and tablets); each is off until turned on. */
@Serializable
data class NotificationSettings(
    val notifyEpisodes: Boolean = false,
    val notifyMessages: Boolean = false,
    /** Friend requests, reviews, groups and the bell's other categories. */
    val notifySocial: Boolean = false,
    val notifyUpdates: Boolean = false,
) {
    val any: Boolean get() = notifyEpisodes || notifyMessages || notifySocial || notifyUpdates
}

/** Theme & appearance (theme.ts ThemeSettings, display-section.tsx). */
@Serializable
data class ThemeSettings(
    /** A preset's id, "custom", or a "user:" theme's from ThemeLibrary. */
    val themePreset: String = "cool-grey",
    val themeColors: app.harbor.android.data.theme.CustomColors? = null,
    /** The picture behind the app: a file of this app's. */
    val themeBackground: String? = null,
    val themeBackgroundDim: Float = 0.65f,
    /** Your own Harbor name and mark: files of this app's. */
    val themeWordmark: String? = null,
    val themeMark: String? = null,
    val rowTitleScale: Float = 1f,
    val playerTitleScale: Float = 1f,
    val uiScale: Float = 1f,
    /** The Liquid Glass theme: how far it blurs what is under it, in dp, and how much of the page colour it carries, in percent. */
    val glassBlur: Float = 8f,
    val glassTint: Float = 30f,
)

@Serializable
data class SeasonalSettings(
    /** Harbor's Midwinter / Christmas banner: null (default, small), "disabled", "small" or "below-hero". */
    val christmasBanner: String? = null,
    /** From older versions, whose X shrank the banner; no longer read. */
    val christmasDismissed: Boolean = false,
)

