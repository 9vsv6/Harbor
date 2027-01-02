package app.harbor.android.ui.tv

import app.harbor.android.data.AppSettings
import app.harbor.android.data.Languages
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.ProviderKey
import app.harbor.android.data.Repository
import app.harbor.android.data.Spooktober
import app.harbor.android.data.TorrentEngine
import app.harbor.android.player.Fit
import app.harbor.android.ui.withAdultContent
import app.harbor.android.ui.HarborFonts

// The settings Big Picture leaves to the desktop's own pages, as rows of its kind, so a TV never needs
// the tablet's. Only what a TV uses is here: its cards, menus and player buttons are its own.

private fun options(vararg pairs: Pair<String, String>) = pairs.map { Opt(it.first, it.second) }
private fun switch(id: String, label: String, on: Boolean, detail: String? = null) = Control.Options(id, label, onOff(on), OnOff, detail = detail)
private fun numbers(values: List<Int>, current: Int, label: (Int) -> String) = (values + current).distinct().sorted().map { Opt(it.toString(), label(it)) }

private val Accents = listOf(
    0xFFF0A35E to "Orange", 0xFFE57373 to "Red", 0xFFF06292 to "Pink", 0xFFBA68C8 to "Purple", 0xFF7986CB to "Blue",
    0xFF4FC3F7 to "Cyan", 0xFF4DB6AC to "Teal", 0xFF81C784 to "Green", 0xFFDCE775 to "Lime", 0xFFFFD54F to "Yellow",
)

internal fun lookControls(s: AppSettings): List<Control> = listOf(
    Control.Heading("lookHeading", "Look"),
    Control.Options(
        "accent", "Accent colour", s.accent.toString(),
        Accents.map { Opt(it.first.toString(), it.second) } + if (Accents.none { it.first == s.accent }) listOf(Opt(s.accent.toString(), "Custom")) else emptyList(),
    ),
    Control.Options(
        "fontPair", "Typography", if (s.fontPair.startsWith("file:")) s.fontPair else HarborFonts.pair(s.fontPair).id,
        HarborFonts.pairs.map { Opt(it.id, it.name) } + s.customFonts.map { Opt("file:$it", java.io.File(it).nameWithoutExtension) },
        detail = "The typeface Harbor is drawn in.",
    ),
)

internal fun discoveryLanguageControls(s: AppSettings): List<Control> {
    val streams = s.streamLanguages.mapNotNull { Languages.byName(it)?.code }
    return listOf(
        Control.Options(
            "region", "Region", s.region,
            listOf(Opt("", "Device")) + regions.map { (code, name) -> Opt(code, name) },
            detail = "Your country, for what's in cinemas, release dates and where to watch.",
        ),
        Control.Heading("discoveryHeading", "Discovery languages"),
        Control.Multi(
            "homeLanguages", "Home catalogs", Languages.home.map { Triple(it, langName(it), if (it in s.homeLanguages) 1 else 0) }, ranked = false,
            detail = "Only show titles in these original languages on the Home rows. Leave all off to show everything.",
        ),
        switch("favourRegion", "Favour titles from where you are", s.favourRegion),
        Control.Multi(
            "streamLanguages", "Stream ranking", Languages.all.map { Triple(it.code, it.name, streams.indexOf(it.code) + 1) },
            detail = "Sources in these languages sort to the top of the picker.",
        ),
        switch("requireStreamLanguage", "Only show streams in my languages", s.requireStreamLanguage, "Hide sources that name a language and none of yours. Sources that name no language stay."),
        Control.Push("text:skipWords", "Never auto-select tracks containing", s.skipTrackWords.joinToString(", ").ifEmpty { "None" }),
    )
}

private var regionsRead: Pair<String, List<Pair<String, String>>>? = null
private val regions: List<Pair<String, String>> get() {
    val code = app.harbor.android.i18n.I18n.code
    return regionsRead?.takeIf { it.first == code }?.second ?: app.harbor.android.i18n.I18n.countries().also { regionsRead = code to it }
}

internal fun subtitleSourceControls(s: AppSettings): List<Control> = listOf(
    Control.Heading("subtitleSourcesHeading", "Subtitle sources"),
    Control.Multi(
        "subtitleSources", "Subtitle sources",
        listOf(
            Triple("addons", "Subtitle addons", s.subtitleAddons), Triple("opensubtitles", "OpenSubtitles", s.openSubtitlesEnabled), Triple("wyzie", "Wyzie", s.wyzieEnabled),
            Triple("subdl", "SUBDL", s.subdlEnabled), Triple("subsource", "Subsource", s.subsourceEnabled),
        ).map { (id, name, on) -> Triple(id, name, if (on) 1 else 0) },
        ranked = false, detail = "Choose where Harbor searches for subtitles. Results from enabled sources appear together, with duplicates removed.",
    ),
    Control.Push("cat:Keys", "API keys", "OpenSubtitles, Wyzie, SUBDL and Subsource need a key of your own."),
)

internal fun pictureControls(s: AppSettings, p: PlayerPrefs): List<Control> = listOf(
    Control.Options(
        "defaultFit", "Aspect ratio", s.defaultFit, Fit.entries.filter { it.aspect == null || s.engine != "media3" }.map { Opt(it.name, it.label) },
        detail = "Fit shows the whole picture, Fill trims the edges, Stretch pulls it to the screen. Other shapes need mpv.",
    ),
    Control.Options(
        "speed", "Playback speed", p.speed.toString(), (listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f) + p.speed).distinct().sorted().map { Opt(it.toString(), "${app.harbor.android.data.PlaybackSteps.label(it)}×") },
        detail = "The speed a video starts at.",
    ),
)

internal fun onScreenControls(s: AppSettings): List<Control> = buildList {
    add(Control.Heading("advisoryHeading", "While you watch"))
    add(switch("advisoryToast", "Content advisory on start", s.contentAdvisoryToast, "When a movie or episode starts, briefly show its IMDb parental guide with severity. Fades on its own."))
    if (s.contentAdvisoryToast) {
        add(Control.Options("advisoryTheme", "Content advisory theme", s.contentAdvisoryTheme, options("colored" to "Colored", "monochrome" to "Monochrome")))
        if (s.contentAdvisoryIgnored.isNotEmpty()) add(Control.Action("advisoryRestore", "Restore ignored titles"))
    }
}

internal fun connectionControls(s: AppSettings): List<Control> = buildList {
    add(Control.Heading("connectionHeading", "Slow or unstable connection"))
    add(Control.Options("bufferSize", "Buffer", s.bufferSize, options("small" to "Small buffer", "auto" to "Normal", "large" to "Build a bigger buffer")))
    val loading = s.loadingGroup
    add(switch("parallelConnections", "Load over several connections", loading.parallelConnections,
        // The phone asks first; here the same warning stands beside the switch.
        if (loading.parallelConnections) "Loads a video over several connections at once, for sources that limit the speed of each one. Some services allow only a few."
        else "Some debrid services limit how many connections you can open at once. Too many can slow down or block your streams, and a service may restrict or suspend an account it thinks is used too heavily. Check your service's rules first. You can turn this off at any time."))
    if (loading.parallelConnections) add(Control.Options("parallelCount", "Connections", loading.parallelConnectionCount.toString(), numbers(listOf(2, 3, 4), loading.parallelConnectionCount) { "$it" }))
    add(switch("diskCache", "Cache streams on disk", loading.streamDiskCache, "Keeps loading far ahead of where you are, even while paused, and frees the space when you leave the player. Uses more mobile data."))
    if (loading.streamDiskCache) add(Control.Options("diskCacheGb", "Cache size limit", loading.streamDiskCacheGb.toString(), numbers(listOf(0, 2, 5, 10, 20, 50), loading.streamDiskCacheGb) { if (it == 0) "Automatic" else "$it GB" }))
}

/** mpv's picture, where mpv can play the video. */
internal fun mpvPictureControls(s: AppSettings): List<Control> {
    if (s.engine == "media3") return emptyList()
    fun step(id: String, label: String, value: Int) = Control.Options(id, label, value.toString(), numbers((-30..30 step 5).toList(), value) { "$it" })
    return listOf(
        Control.Heading("mpvHeading", "Picture adjustments", "Brightness, contrast and colour on every video (mpv)."),
        Control.Options("mpvQuality", "Picture quality", s.mpvQuality, options("performance" to "Smooth", "balanced" to "Balanced", "quality" to "Maximum quality")),
        Control.Options("hwdec", "Hardware acceleration", s.mpvHwdec, options("auto" to "Auto", "on" to "Hardware only", "off" to "Software")),
        step("picBrightness", "Brightness", s.picBrightness), step("picContrast", "Contrast", s.picContrast),
        step("picSaturation", "Saturation", s.picSaturation), step("picGamma", "Gamma (midtones)", s.picGamma),
        Control.Options("toneMapping", "Color & HDR", s.toneMapping, options("auto" to "Auto", "bt.2390" to "BT.2390 (balanced)", "hable" to "Hable (filmic)", "mobius" to "Mobius (keeps highlights)", "reinhard" to "Reinhard (soft)", "clip" to "Clip (none)")),
        Control.Action("resetPicture", "Reset picture"),
    )
}

internal fun mpvAudioControls(s: AppSettings): List<Control> = if (s.engine == "media3") emptyList() else listOf(
    Control.Heading("mpvAudioHeading", "Player audio", "How the sound is mixed (mpv)."),
    switch("downmix", "Mix surround sound down to stereo", s.downmixStereo),
    switch("normalize", "Normalize loudness", s.audioNormalize, "Evens out quiet dialogue and loud scenes."),
    Control.Options("audioProfile", "Sound profile", s.audioProfile, options("off" to "Flat", "bass" to "Bass boost", "voice" to "Vocal clarity", "bass-reduce" to "Less bass", "night" to "Night mode")),
)

internal fun nextControls(s: AppSettings, p: PlayerPrefs): List<Control> = buildList {
    add(switch("showSkip", "Show the Skip button", s.showSkipButton))
    if (s.showSkipButton) add(Control.Options("skipHide", "Auto-hide the Skip button after", s.skipButtonHideSec.toString(), secondsOptions(listOf(0, 5, 10, 15), s.skipButtonHideSec, "Never")))
    add(switch("skipIntro", "Auto-skip intros", p.autoSkipIntro))
    add(switch("skipRecap", "Auto-skip recaps", s.autoSkipRecap))
    add(switch("skipOutro", "Auto-skip credit outros", s.autoSkipOutro, "Goes straight to the next episode, or to the end of a movie."))
    add(Control.Heading("nextHeading", "Next episode"))
    add(switch("autoNext", "Auto-play next episode", s.autoPlayNextEpisode))
    add(Control.Options("nextLead", "Show next episode before the end", s.nextEpisodeLeadSec.toString(), secondsOptions(listOf(0, 15, 30, 45, 60), s.nextEpisodeLeadSec, "Auto / at credits")))
    add(Control.Options("stillWatching", "Ask if you are still watching", p.stillWatchingAfter.toString(), numbers(listOf(0, 2, 3, 5, 10), p.stillWatchingAfter) { if (it == 0) "Off" else "$it episodes" }))
    add(Control.Heading("moreHeading", "More like this at the end"))
    add(Control.Options("endLead", "Show it", s.endScreenLeadSec.toString(), numbers(listOf(-1, 0, 30, 60, 120, 180, 300), s.endScreenLeadSec) {
        when { it < 0 -> "At the end"; it == 0 -> "Off"; it < 60 -> "${it}s"; it % 60 == 0 -> "${it / 60} min"; else -> "${it}s" }
    }))
    add(switch("hideWatchedEnd", "Hide watched recommendations", s.hideWatchedRecommendations))
    if (s.endScreenLeadSec != 0) {
        add(switch("airingEnd", "On still-airing series", s.moreLikeThisOnAiringSeries, "Show More Like This after the latest aired episode, even when future episodes are listed. It still won't appear before the latest aired episode."))
        add(Control.Options("endCountdown", "Countdown", s.endScreenCountdownSec.toString(), secondsOptions(listOf(0, 5, 10, 15, 20, 30), s.endScreenCountdownSec)))
        if (s.endScreenCountdownSec > 0) add(Control.Options("endOnZero", "When the countdown ends", s.endScreenOnZero, options("close" to "Close player", "play" to "Play focused")))
    }
}

internal fun sourceListControls(s: AppSettings): List<Control> = listOf(
    Control.Heading("sourceListHeading", "Source picker"),
    Control.Options("pickerLayout", "Picker layout", s.pickerLayout, options("stremio" to "List", "condensed" to "Condensed"), detail = "Condensed opens on the best source, with the other qualities and every source below it."),
    switch("suggestedSource", "Suggest the best source for this TV", s.loadingGroup.tvSuggestedSource, "The source that suits this TV's video chip, screen and connection best is first in the list, in its own color."),
    Control.Options("sourceMode", "Prefer these sources", s.defaultSourceMode, options("Both" to "Both", "Direct" to "Direct/debrid", "P2P" to "P2P")),
    Control.Options("addonTimeout", "Addon wait time", s.addonTimeoutSec.toString(), secondsOptions(listOf(10, 20, 30, 60), s.addonTimeoutSec), detail = "How long to wait for a slow addon before showing the rest."),
    switch("showFilename", "Show release name", s.showFilename),
    switch("fullDescription", "Show full source descriptions", s.pickerFullDescription),
    switch("formatChips", "Show format chips on stream rows", s.showQualityBadge, "The picker tags each stream with resolution, HDR flavor, codec, and audio format. Off hides them all."),
    switch("dubTags", "Dub and sub tags on anime sources", s.showDubBadge),
)

internal fun torrentControls(s: AppSettings): List<Control> = buildList {
    add(switch("p2pLocal", "Local P2P streaming", s.directTorrentStream && !s.torrentsDisabled, "Stream torrents locally on this device when no debrid service is connected."))
    add(switch("p2pOff", "Disable P2P completely", s.torrentsDisabled, "Hide and block all peer-to-peer torrent sources. Only debrid and direct links will play."))
    if (s.torrentsDisabled) return@buildList
    add(switch("p2pChip", "Show P2P status chip", s.playerP2pChip, "Show peers, download speed and progress on the player while a local torrent plays."))
    add(switch("p2pKeep", "Keep downloading after you leave", s.keepStreamDownloadsInBackground, "When off, a torrent pauses immediately when playback ends so seeding and background traffic stay off."))
    add(switch("p2pDefer", "Only start the P2P engine when needed", s.deferTorrentEngine))
    add(switch("p2pNoUpload", "Disable uploading (leech-only)", s.torrentDisableUpload, "Prevents uploading pieces to peers while streaming. Takes effect after restarting the engine."))
    if (!s.torrentDisableUpload) add(Control.Options("p2pUpload", "Upload speed cap", s.torrentUploadLimitKbps.toString(), numbers(listOf(128, 256, 512, 1024, 2048), s.torrentUploadLimitKbps) { if (it >= 1024 && it % 1024 == 0) "${it / 1024} MB/s" else "$it KB/s" }))
    add(Control.Heading("p2pCacheHeading", "Stream cache"))
    add(Control.Options("p2pRetention", "Keep cached files for", s.streamCacheRetentionHours.toString(), numbers(listOf(0, 12, 24, 72, 168, 876000), s.streamCacheRetentionHours) {
        when (it) { 0 -> "Off"; 12 -> "12 hours"; 24 -> "1 day"; 72 -> "3 days"; 168 -> "1 week"; 876000 -> "Forever"; else -> "$it h" }
    }, detail = "Reopening a title within this window resumes from cache. Off deletes files as soon as you leave the player."))
    // "Unlimited" is 0, and belongs after the largest.
    add(Control.Options("p2pCache", "Cache size limit", s.streamCacheMaxGb.toString(), numbers(listOf(2, 5, 10, 20, 50), s.streamCacheMaxGb.takeIf { it > 0 } ?: 50) { "$it GB" } + Opt("0", "Unlimited")))
    add(Control.Action("p2pRestart", "Restart engine"))
    add(Control.Action("p2pClear", "Clear & restart", confirm = true))
}

internal fun titlePageControls(s: AppSettings): List<Control> = buildList {
    add(switch("rememberSeason", "Remember your place on show pages", s.rememberSeason, "Reopens a show on the season you last looked at."))
    add(Control.Options("episodeOrder", "Episode order", onOff(s.episodesNewestFirst), listOf(Opt("off", "Oldest first"), Opt("on", "Newest first"))))
    add(switch("episodeRating", "Show IMDb rating on episodes", s.showEpisodeRating))
    add(switch("episodeDescription", "Show episode description", s.showEpisodeDescription))
    add(Control.Options(
        "tvdbSeasonType", "Episode numbering", s.tvdbSeasonType,
        options("aired" to "Aired", "official" to "Official", "dvd" to "DVD", "absolute" to "Absolute", "alternate" to "Alternate"),
        detail = "How episodes are numbered on show pages, from TVDB (needs your TVDB key). Playback, watched marks and trackers keep the aired episodes.",
    ))
    add(Control.Heading("spoilerHeading", "Spoilers", "Keep unwatched episode details hidden."))
    add(switch("hideSpoilers", "Hide spoilers", s.hideSpoilers))
    if (s.hideSpoilers) {
        add(switch("spoilerThumbnails", "Hide pictures", s.spoilerThumbnails))
        add(switch("spoilerTitles", "Hide titles", s.spoilerTitles))
        add(switch("spoilerDescriptions", "Hide descriptions", s.spoilerDescriptions))
    }
    add(Control.Heading("trailerHeading", "Trailers"))
    add(Control.Options("trailerQuality", "Trailer quality", s.trailerQuality, options("auto" to "Auto", "360p" to "360p", "720p" to "720p", "1080p" to "1080p"), detail = "Auto is 720p."))
    add(switch("trailerAudio", "Start trailers with audio", s.trailerAudio))
    add(Control.Heading("extraHeading", "Extra details"))
    add(switch("letterboxdReviews", "Show Letterboxd reviews on movie pages", s.showLetterboxdDetail))
    add(switch("keylessDetails", "Use free IMDb data without a TMDB key", s.keylessDetails, "Cast photos, networks and air dates from TVMaze and imdbapi.dev when there is no TMDB key."))
}

internal fun homeRowControls(s: AppSettings): List<Control> = buildList {
    add(Control.Options("homeMode", "Home layout", if (s.homeGroup.tvClassicHome) "classic" else "harbor", options("harbor" to "Harbor", "classic" to "Classic")))
    add(Control.Push("pageBlocks", "Customize pages", "Move or hide the rows on Home, Movies, Shows and Anime."))
    add(switch("heroRotate", "Rotate the featured title", s.heroAutoRotate))
    add(switch("top10", "Top 10 row", s.showTop10))
    add(switch("newEpisodesRow", "New Episodes row", s.newEpisodesRow, "The last two weeks of episodes from the shows you follow."))
    add(switch("hideWatched", "Hide watched in catalogs", s.hideWatched))
    add(switch("hideUnreleased", "Hide unreleased titles", s.hideUnreleased))
    // As PC's Big Picture: on or off. The banner's two places are the phone's; here it's the Home row.
    if (app.harbor.android.data.Midwinter.inSeason()) add(switch("christmasBanner", "Christmas Picks", s.christmasBanner != "disabled"))
    if (Spooktober.inSeason()) add(Control.Options("spooktoberBanner", "Spooktober banner", s.spooktoberBanner ?: "small", options("disabled" to "Disabled", "small" to "Small - Top Right", "below-hero" to "Below hero")))
}

internal fun continueControls(s: AppSettings, plugins: app.harbor.android.data.plugins.PluginState): List<Control> = listOfNotNull(
    Control.Heading("cwHeading", "Continue watching"),
    switch("cwAdvanceNext", "Move to the next episode", s.cwAdvanceNext),
    switch("cwHideCaughtUp", "Remove shows once you're caught up", s.cwHideCaughtUp),
    Control.Options("cwEnd", "When the latest episode ends", s.cwEnd, options("hide" to "Hide", "timer" to "Timer")),
    switch("cwPlayUnreleased", "Allow playing unreleased episodes", s.cwPlayUnreleased),
    switch("libraryBookmarkedOnly", "Library shows only saved titles", s.libraryBookmarkedOnly, "Turn this off to also see what Stremio added by itself when you pressed play. The Watchlist tab always shows only what you saved."),
    switch("cwEpisodeStill", "Episode pictures on cards", s.cwPreferEpisodeStill, "The picture of the episode you're on, instead of the show's. Up next cards keep the show's picture, so nothing is spoiled."),
    switch("cwTrakt", "Trakt in Continue Watching", s.traktInContinueWatching, "Adds what you're watching elsewhere, from Trakt."),
    if (plugins.installed.isEmpty()) null else switch("cwPlugins", "Plugins in Continue Watching", plugins.prefs.continueOnHome, "Home's Continue Watching row shows what you're watching from plugins too. They are always on the Plugins page."),
    switch("cwClear", "Also clear provider playback progress", s.cwClearProviderProgress, "When you dismiss a Continue Watching card, also delete its saved playback position from every connected provider. Watch history, ratings, and watchlist statuses are unchanged."),
)

internal fun searchControls(s: AppSettings): List<Control> = listOf(
    Control.Heading("searchHeading", "Search"),
    switch("topMatch", "Use TMDB for Top Match in search", s.searchTmdbTopMatch),
)

/** The accounts whose sign-in is a form of its own, opened one at a time. */
internal fun accountPages(provider: String): List<Control> = listOf(
    Control.Heading("accountsHeading", "Accounts"),
    Control.Push("page:Services", "Debrid services", "Connect the service that plays your cached sources, and Usenet"),
    Control.Push("page:HomeServers", "Home servers", "Your Plex, Jellyfin and Emby libraries."),
    if (provider == "nuvio") Control.Push("page:Nuvio", "Nuvio", "Your Nuvio account, profile slot and synced addons.")
    else Control.Push("page:Stremio", "Stremio", "Your Stremio sign-in: addons and library come from it."),
    Control.Push("page:HarborAccount", "Harbor account", "Your handle across Harbor."),
    Control.Push("page:Provider", "Account provider", "Stremio or Nuvio behind your profiles, progress and addons."),
    Control.Push("page:Profiles", "Profiles", "The profiles on this device, and who's watching."),
)

internal val moreTrackerPages: List<Control> = listOf(
    Control.Push("page:TrackLetterboxd", "Letterboxd", "Shows Letterboxd reviews on film pages, and your friends' reviews once you add your username."),
    Control.Push("page:TrackPmdb", "PublicMetaDB", "Watch history, resume points and a watchlist on PublicMetaDB."),
    Control.Push("page:TrackRefract", "Refract", "Watched movies, episodes and watchlist changes, sent to Refract."),
)

internal fun storageControls(): List<Control> = listOf(
    Control.Heading("storageHeading", "Storage"),
    Control.Action("clearImages", "Clear the image cache"),
    Control.Action("clearPositions", "Clear saved watch positions", confirm = true),
    Control.Action("resetSettings", "Reset settings", confirm = true, detail = "Puts this profile's settings back to how Harbor starts. Sign-ins, lists and progress stay."),
    Control.Heading("systemHeading", "Harbor"),
    Control.Action("setupAgain", "Run setup again"),
    Control.Push("page:Licences", "Licences", "Harbor's licence, acknowledgements and what it's built on."),
)

/** An API key a TV can hold: what it adds, where to get one, and how it is kept. */
internal class TvKey(val id: String, val name: String, val body: String, val label: String, val site: String, val value: String?, val save: suspend (String?) -> Unit)

internal fun tvKeys(repository: Repository, s: AppSettings, keys: Map<String, String>, tmdb: String?, omdb: String?, rpdb: String?): List<TvKey> {
    fun key(id: String, name: String, body: String, label: String, site: String) = TvKey(id, name, body, label, site, keys[id]) { repository.setProviderKey(id, it) }
    return listOf(
        TvKey("tmdb", "TMDB", "Trending, Popular, In Theaters, the per service rails, cast, artwork and details.", "TMDB API key or read token", "themoviedb.org/settings/api", tmdb) { repository.setTmdbKey(it) },
        TvKey("omdb", "OMDb", "Real IMDb, Rotten Tomatoes and Metacritic scores on title pages.", "OMDb API key", "omdbapi.com/apikey.aspx", omdb) { repository.setOmdbKey(it) },
        key(ProviderKey.TVDB, "TheTVDB", "Episode titles, stills and descriptions in your language, and network info.", "TheTVDB API key", "thetvdb.com/api-information"),
        key(ProviderKey.MDBLIST, "MDBList", "Letterboxd, Trakt, Metacritic and audience scores.", "MDBList API key", "mdblist.com/preferences"),
        key(ProviderKey.FANART, "Fanart.tv", "Logos and backdrops where TMDB comes up empty.", "Fanart.tv API key", "fanart.tv/get-an-api-key"),
        TvKey("rpdb", "RPDB", "Paid. Bakes scores into the poster image itself.", "RPDB API key", "ratingposterdb.com", rpdb) { repository.setRpdbKey(it) },
        key(ProviderKey.POSTERS, "Custom poster service", "Posters from a service of your choice.", "Poster URL or template", "btttr.cc"),
        key(ProviderKey.OPENSUBTITLES, "OpenSubtitles", "Harbor's built-in OpenSubtitles.com search, with your own key (downloads count against its daily limit).", "OpenSubtitles API key", "opensubtitles.com/en/consumers"),
        key(ProviderKey.WYZIE, "Wyzie", "A fast community subtitle index for extra coverage on newer or niche releases. Needs a free key.", "Wyzie API key", "store.wyzie.io/redeem"),
        key(ProviderKey.SUBDL, "SUBDL", "Search SUBDL for subtitles in multiple languages. Requires an API key.", "SUBDL API key", "subdl.com/panel/api"),
        key(ProviderKey.SUBSOURCE, "Subsource", "Search the Subsource community database. Requires an API key.", "Subsource API key", "subsource.net/api-docs"),
        key(ProviderKey.THEINTRODB, "TheIntroDB", "Community intro and credit times. A key raises your request limit.", "TheIntroDB API key", "theintrodb.org"),
        TvKey("seekr", "Seekr", "Preview thumbnails above the seek bar.", "Seekr API key", "seekr.tv/join", s.seekrApiKey.takeIf { it.isNotBlank() }) { v -> repository.updateSettings { it.copy(seekrApiKey = v.orEmpty()) } },
    )
}

/** Changes to the torrent engine reach it at once; these also restart it, as on the phone's page. */
internal suspend fun tellTorrentEngine(id: String, value: String, s: AppSettings) {
    val restart = when (id) {
        "p2pLocal" -> value == "on" && !s.deferTorrentEngine
        "p2pOff" -> value == "off" && s.directTorrentStream && !s.deferTorrentEngine
        "p2pNoUpload", "p2pUpload" -> true
        else -> false
    }
    TorrentEngine.syncSettings(s, restart = restart)
}

/** Saves one of this file's rows; false when [id] isn't one of them. */
internal fun commitMore(repository: Repository, id: String, value: String): Boolean {
    val on = value == "on"
    fun set(change: (AppSettings) -> AppSettings) = repository.updateSettings(change)
    fun <T> List<T>.flip(item: T) = if (item in this) this - item else this + item
    when (id) {
        "accent" -> set { it.copy(accent = value.toLong()) }
        "fontPair" -> set { it.copy(fontPair = value) }
        "region" -> set { it.copy(region = value) }
        "homeLanguages" -> set { it.copy(homeLanguages = it.homeLanguages.flip(value)) }
        "favourRegion" -> set { it.copy(favourRegion = on) }
        "streamLanguages" -> set { it.copy(streamLanguages = it.streamLanguages.flip(Languages.of(value).name)) }
        "requireStreamLanguage" -> set { it.copy(requireStreamLanguage = on) }
        "subtitleSources" -> set {
            when (value) {
                "addons" -> it.copy(subtitleAddons = !it.subtitleAddons)
                "opensubtitles" -> it.copy(openSubtitlesEnabled = !it.openSubtitlesEnabled)
                "wyzie" -> it.copy(wyzieEnabled = !it.wyzieEnabled)
                "subdl" -> it.copy(subdlEnabled = !it.subdlEnabled)
                else -> it.copy(subsourceEnabled = !it.subsourceEnabled)
            }
        }
        "defaultFit" -> set { it.copy(defaultFit = value) }
        "speed" -> repository.updatePlayerPrefs { it.copy(speed = value.toFloat()) }
        "advisoryToast" -> set { it.copy(contentAdvisoryToast = on) }
        "advisoryTheme" -> set { it.copy(contentAdvisoryTheme = value) }
        "advisoryRestore" -> set { it.copy(contentAdvisoryIgnored = emptyList()) }
        "bufferSize" -> set { it.copy(bufferSize = value) }
        "parallelConnections" -> set { it.copy(loadingGroup = it.loadingGroup.copy(parallelConnections = on)) }
        "parallelCount" -> set { it.copy(loadingGroup = it.loadingGroup.copy(parallelConnectionCount = value.toInt())) }
        "diskCache" -> set { it.copy(loadingGroup = it.loadingGroup.copy(streamDiskCache = on)) }
        "diskCacheGb" -> set { it.copy(loadingGroup = it.loadingGroup.copy(streamDiskCacheGb = value.toInt())) }
        "mpvQuality" -> set { it.copy(mpvQuality = value) }
        "picBrightness" -> set { it.copy(picBrightness = value.toInt()) }
        "picContrast" -> set { it.copy(picContrast = value.toInt()) }
        "picSaturation" -> set { it.copy(picSaturation = value.toInt()) }
        "picGamma" -> set { it.copy(picGamma = value.toInt()) }
        "toneMapping" -> set { it.copy(toneMapping = value) }
        "resetPicture" -> set { it.copy(picBrightness = 0, picContrast = 0, picSaturation = 0, picGamma = 0) }
        "downmix" -> set { it.copy(downmixStereo = on) }
        "normalize" -> set { it.copy(audioNormalize = on) }
        "audioProfile" -> set { it.copy(audioProfile = value) }
        "showSkip" -> set { it.copy(showSkipButton = on) }
        "skipHide" -> set { it.copy(skipButtonHideSec = value.toInt()) }
        "endLead" -> set { it.copy(endScreenLeadSec = value.toInt()) }
        "endCountdown" -> set { it.copy(endScreenCountdownSec = value.toInt()) }
        "endOnZero" -> set { it.copy(endScreenOnZero = value) }
        "pickerLayout" -> set { it.copy(pickerLayout = value) }
        "suggestedSource" -> set { it.copy(loadingGroup = it.loadingGroup.copy(tvSuggestedSource = on)) }
        "sourceMode" -> set { it.copy(defaultSourceMode = value) }
        "addonTimeout" -> set { it.copy(addonTimeoutSec = value.toInt()) }
        "fullDescription" -> set { it.copy(pickerFullDescription = on) }
        "formatChips" -> set { it.copy(showQualityBadge = on) }
        "dubTags" -> set { it.copy(showDubBadge = on) }
        "p2pLocal" -> set { it.copy(torrentGroup = it.torrentGroup.copy(directTorrentStream = on), torrentsDisabled = if (on) false else it.torrentsDisabled) }
        "p2pOff" -> set { it.copy(torrentsDisabled = on) }
        "p2pChip" -> set { it.copy(torrentGroup = it.torrentGroup.copy(playerP2pChip = on)) }
        "p2pKeep" -> set { it.copy(torrentGroup = it.torrentGroup.copy(keepStreamDownloadsInBackground = on)) }
        "p2pDefer" -> set { it.copy(torrentGroup = it.torrentGroup.copy(deferTorrentEngine = on)) }
        "p2pNoUpload" -> set { it.copy(torrentGroup = it.torrentGroup.copy(torrentDisableUpload = on)) }
        "p2pUpload" -> set { it.copy(torrentGroup = it.torrentGroup.copy(torrentUploadLimitKbps = value.toInt())) }
        "p2pRetention" -> set { it.copy(torrentGroup = it.torrentGroup.copy(streamCacheRetentionHours = value.toInt())) }
        "p2pCache" -> set { it.copy(torrentGroup = it.torrentGroup.copy(streamCacheMaxGb = value.toInt())) }
        "deleteWatched" -> set { it.copy(deleteAfterWatching = on) }
        "rememberSeason" -> set { it.copy(rememberSeason = on) }
        "episodeOrder" -> set { it.copy(episodesNewestFirst = on) }
        "episodeRating" -> set { it.copy(showEpisodeRating = on) }
        "episodeDescription" -> set { it.copy(showEpisodeDescription = on) }
        "hideSpoilers" -> set { it.copy(hideSpoilers = on) }
        "spoilerThumbnails" -> set { it.copy(spoilerThumbnails = on) }
        "spoilerTitles" -> set { it.copy(spoilerTitles = on) }
        "spoilerDescriptions" -> set { it.copy(spoilerDescriptions = on) }
        "trailerQuality" -> set { it.copy(trailerQuality = value) }
        "trailerAudio" -> set { it.copy(trailerAudio = on) }
        "letterboxdReviews" -> set { it.copy(showLetterboxdDetail = on) }
        "keylessDetails" -> set { it.copy(keylessDetails = on) }
        "newEpisodesRow" -> set { it.copy(newEpisodesRow = on) }
        "hideUnreleased" -> set { it.copy(hideUnreleased = on) }
        "spooktoberBanner" -> set { it.copy(spooktoberBanner = value) }
        "cwPlugins" -> app.harbor.android.data.plugins.Plugins.setPrefs { it.copy(continueOnHome = on) }
        "cwTrakt" -> set { it.copy(traktInContinueWatching = on) }
        "homeMode" -> set { it.copy(homeGroup = it.homeGroup.copy(tvClassicHome = value == "classic")) }
        "libraryBookmarkedOnly" -> set { it.copy(homeGroup = it.homeGroup.copy(libraryBookmarkedOnly = on)) }
        "cwEpisodeStill" -> set { it.copy(homeGroup = it.homeGroup.copy(cwPreferEpisodeStill = on)) }
        "cwClear" -> set { it.copy(cwClearProviderProgress = on) }
        "hideAdult" -> set { it.withAdultContent(!on) }
        "hideAnime" -> set { it.copy(hideAnime = on) }
        "animeRoomOnly" -> set { it.copy(animeRoomOnly = on) }
        "clearPositions" -> repository.clearResumeHistory()
        "resetSettings" -> set { AppSettings() }
        else -> return false
    }
    return true
}
