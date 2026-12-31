package app.harbor.android.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.ui.res.painterResource
import app.harbor.android.R
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.SmartScreen
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.AccountBox
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Support
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Layers
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import app.harbor.android.i18n.I18n
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.ProviderKey
import app.harbor.android.data.MAX_BACKUP_BYTES
import app.harbor.android.data.readBoundedText
import app.harbor.android.data.Languages
import app.harbor.android.data.Lang
import app.harbor.android.data.AppSettings
import app.harbor.android.data.DebridAccount
import app.harbor.android.data.DebridService
import app.harbor.android.data.Repository
import app.harbor.android.data.StreamFilter
import app.harbor.android.player.Anime4K
import app.harbor.android.player.SubtitleText
import app.harbor.android.player.languageName
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/*
 * Settings, laid out as Harbor's phone settings (src/views/settings/groups.ts and nav.tsx):
 * a home rail of groups, a landing per group listing its sections, and flat section pages
 * with Harbor's header (Back, title, search). Groups and sections Harbor native has nothing
 * for yet (Plugins, Controls & devices, webhooks…) are left out.
 */

/**
 * Harbor's settings sub-pages (src/views/settings/tab-registry.ts), the ones Harbor native
 * has: each shows one section of the app's settings, or some of its parts.
 */
private enum class Section(
    val label: String,
    val sub: String,
    @androidx.annotation.DrawableRes val icon: Int,
    val keywords: String,
    val parts: Set<String>? = null,
    /** A service's own logo (trackers), drawn in its colours rather than tinted. */
    val logo: Boolean = false,
) {
    Essentials("Get started", "Four things worth checking once.", R.drawable.set_rocket, "get started essentials basics stremio account metadata engine languages play instant theme"),
    YourProfile("Your profile", "Your name, colour and the accounts you're signed in with.", R.drawable.set_user_round, "your profile identity name colour color avatar"),
    Profiles("Profiles", "The profiles on this device, and who's watching.", R.drawable.set_users, "profile who's watching privileges secondary nuvio cloud profiles", setOf("Profiles")),
    HarborAccount("Harbor account", "Your handle across Harbor.", R.drawable.harbor_mark, "harbor account handle sign in register recovery key discord"),
    Provider("Account provider", "Stremio or Nuvio behind your profiles, progress and addons.", R.drawable.set_refresh_cw, "account provider stremio nuvio cloud switch"),
    Stremio("Stremio", "Your Stremio sign-in: addons and library come from it.", R.drawable.logo_stremio, "stremio sign in email password", setOf("Stremio"), logo = true),
    Nuvio("Nuvio", "Your Nuvio account, profile slot and synced addons.", R.drawable.set_play, "nuvio cloud account profile slot mapping synced addons"),
    // Harbor PC's trackers, one page each (tab-registry.ts "trackers").
    TrackTrakt("Trakt", "Scrobbles what you play, syncs your watchlist, and powers recommendations.", R.drawable.logo_trakt, "trakt scrobble watched watchlist history comments", logo = true),
    TrackSimkl("Simkl", "Keep your movie, show, and anime lists in sync.", R.drawable.logo_simkl, "simkl watched plan to watch sync", logo = true),
    TrackAniList("AniList", "Your anime lists as rails, and episode progress kept up to date.", R.drawable.logo_anilist, "anilist anime lists progress", logo = true),
    TrackMal("MyAnimeList", "Anime progress, and your MAL list inside Harbor.", R.drawable.logo_mal, "myanimelist mal anime list progress", logo = true),
    TrackLetterboxd("Letterboxd", "Shows Letterboxd reviews on film pages, and your friends' reviews once you add your username.", R.drawable.logo_letterboxd, "letterboxd stremboxd watchlist diary likes lists reviews", logo = true),
    TrackPmdb("PublicMetaDB", "Watch history, resume points and a watchlist on PublicMetaDB.", R.drawable.logo_publicmetadb, "publicmetadb pmdb history resume watchlist", logo = true),
    TrackRefract("Refract", "Watched movies, episodes and watchlist changes, sent to Refract.", R.drawable.logo_refract, "refract history watchlist plan to watch api key", logo = true),
    TrackMetron("Metron", "Marks the comic issues you finish as read on Metron.", R.drawable.logo_metron, "metron comics comic issues manga read tracker token", logo = true),
    TrackComicVine("Comic Vine", "Covers, names and release dates for the issues of your comics.", R.drawable.logo_comicvine, "comic vine comicvine comics issues covers metadata api key", logo = true),
    Play("When you press Play", "What Play does, resuming, and which source plays.", R.drawable.set_play_start, "play button instant manual picker resume start over remember source stalled", setOf("Play")),
    Engine("Player engine", "Automatic, mpv or Android's player.", R.drawable.set_cpu, "engine automatic auto mpv media3 player", setOf("Engine")),
    Aspect("Aspect ratio", "How the picture fills the screen.", R.drawable.set_rectangle_horizontal, "aspect ratio fit fill stretch zoom", setOf("Aspect")),
    Audio("Audio", "Passthrough, downmix, loudness, sound profiles and volume boost.", R.drawable.set_volume2, "passthrough surround dolby atmos ac3 eac3 dts truehd downmix stereo volume boost loudness sound profile bass night vocal", setOf("Player audio")),
    OnScreen("On-screen controls", "Buttons, seek bar, overlays, speeds and sleep timer.", R.drawable.set_onscreen_controls, "player controls on-screen seek speed sleep lock quality badge volume pop-up content advisory title artwork", setOf("On screen")),
    XRay("X-Ray", "Who's in what you're watching, from a button in the player.", R.drawable.set_scan_eye, "xray x-ray cast crew", setOf("X-Ray")),
    AdSkip("Ad skipping", "Skip ads spliced into the video itself.", R.drawable.set_skip_forward, "ad skip injected ads report cam new release experimental"),
    Intros("Intros", "Skip intros, recaps and credits.", R.drawable.set_fast_forward, "skip intro recap credits theintrodb", setOf("Intros")),
    UpNext("Up next", "What happens between episodes.", R.drawable.set_list_video, "up next autoplay still watching next episode", setOf("Up next")),
    Trailers("Trailers", "Trailers in the Home hero and on title pages.", R.drawable.set_clapperboard, "trailers hero autoplay audio quality youtube", setOf("Trailers")),
    Quality("Video quality", "How hard mpv works on the picture, and hardware decoding.", R.drawable.set_gauge, "quality performance balanced hwdec hardware acceleration decoding", setOf("Quality")),
    Picture("Picture adjustments", "Brightness, contrast, colour and HDR.", R.drawable.set_image, "picture brightness contrast saturation gamma hdr tone mapping", setOf("Picture")),
    Network("Playback buffering", "Buffering for slow connections (mpv).", R.drawable.set_wifi, "buffer network slow connection cache parallel connections disk storage", setOf("Network")),
    MpvOptions("Engine & Scripts", "Your own mpv options (mpv.conf).", R.drawable.set_file_code, "options advanced conf mpv.conf scripts", setOf("mpv.conf")),
    SmartPicture("Smart picture", "Picks the shaders for each video by itself.", R.drawable.set_contrast, "smart picture faithful stylized strength shaders upscale", setOf("Smart picture")),
    Shaders("Anime Shaders", "Anime4K upscaling.", R.drawable.set_sparkles, "anime4k anime shaders upscale", setOf("Anime Shaders")),
    MoreShaders("More shaders", "FSRCNNX, FSR, NIS, RAVU and other picture shaders (mpv).", R.drawable.set_layers, "shaders fsrcnnx fsr nis sgsr ravu nnedi3 ssimsuperres krigbilateral sharpen cas upscale"),
    Motion("Motion smoothing", "Frame interpolation for smoother camera movement (mpv).", R.drawable.set_waves, "motion smoothing interpolation smooth frames refresh svp"),
    AppLanguage("App language", "Metadata language, region and translation.", R.drawable.set_app_language, "display language metadata region translate titles overviews description descriptions synopsis episode image languages logos", setOf("App language")),
    AudioLanguage("Audio languages", "Which audio track plays, and the tracks never to pick.", R.drawable.set_audio_lines, "audio language dub commentary skip tracks", setOf("Audio languages")),
    WhatYouSee("Discovery languages", "Home rows by language, your region, and stream languages.", R.drawable.set_eye, "home catalogs languages region favour stream ranking only show streams", setOf("Discovery languages")),
    SubtitleLanguages("Subtitle languages", "Which subtitles turn on, dual subtitles and choosing a track.", R.drawable.set_subtitle_languages, "subtitles languages dual second forced embedded sdh start off choose upgrade indicator", setOf("Subtitle languages")),
    SubtitleSources("Subtitle sources", "SubDL, Subsource, Wyzie, OpenSubtitles and your addons.", R.drawable.set_download, "subdl subsource wyzie opensubtitles api key addons sources", setOf("Subtitle sources")),
    SubtitleTiming("Subtitle timing", "Automatic sync, speech model and manual timing.", R.drawable.set_timer, "sync timing delay offset indicator auto sync whisper speech model", setOf("Subtitle timing")),
    SubtitleLook("Subtitle style", "Background, outline, colours, font, position and size.", R.drawable.set_subtitle_style, "subtitle style size colour color bold position ass font outline background opacity pip move lift above player controls overlap", setOf("Subtitle style")),
    Services("Streaming services", "Your addons, debrid service and streaming catalogs.", R.drawable.set_tv, "addons debrid real-debrid torbox services usenet catalogs", setOf("Services")),
    HomeServers("Home servers", "Your Plex, Jellyfin and Emby libraries.", R.drawable.set_server, "plex jellyfin emby home servers media server", setOf("Home servers")),
    TorrentEngine("P2P engine", "Built-in P2P streaming, cache limit, retention and upload cap.", R.drawable.set_hard_drive, "torrent p2p engine dht cache limit retention seeding upload magnet local"),
    SourcePreferences("Source preferences", "What to hide, what to keep, and how long to wait for addons.", R.drawable.set_source_preferences, "source filters preferences safety cam timeout wait", setOf("Filters")),
    StreamFilters("Stream filters", "Only show sources that match.", R.drawable.set_filter, "stream filters resolution 4k 1080p remux bluray web hevc av1 hdr cached size"),
    Sorting("Stream sorting", "The order sources come in.", R.drawable.set_arrow_down_up, "order sort ranking addon order", setOf("Sorting")),
    Picker("Source picker", "The picker's layout, source mode and what each source shows.", R.drawable.set_mouse_pointer_click, "picker layout condensed stremio source mode direct p2p descriptions release name file names refresh back", setOf("Picker")),
    HomeRows("Home", "The hero and rows on Home.", R.drawable.set_house, "home top 10 hero unreleased watched hide catalogs new episodes row", setOf("Home")),
    ContinueWatching("Continue watching", "What happens to a show's card when you finish an episode.", R.drawable.set_clock, "continue watching next episode advance caught up timer countdown latest episode ends trakt provider progress clear episode pictures on cards still image thumbnail", setOf("Continue watching")),
    PosterCards("Cards", "What a poster card shows.", R.drawable.set_layout_grid, "poster card badge rating award dub watched check watchlist bookmark titles", setOf("Cards")),
    DetailPages("Detail pages", "Show pages, spoilers, episode cards and community.", R.drawable.set_file_text, "episodes spoilers order tvdb aired official dvd absolute alternate numbering description card size trakt comments letterboxd reviews community show pages full descriptions remember season imdb keyless free data season explorer tvdb posters synopses", setOf("Detail pages")),
    Metadata("Metadata providers", "Where titles, artwork and scores come from.", R.drawable.set_database, "tmdb omdb tvdb thetvdb mdblist fanart rpdb custom posters ratings keys metadata providers search top match"),
    LibraryContent("Library", "Which tabs your Library shows.", R.drawable.set_saved_library, "library tabs show hide", setOf("Library")),
    Downloads("Downloads", "Saving episodes ahead, playing saved files and cleaning up.", R.drawable.set_download, "downloads offline next episode delete after watching prefer saved", setOf("Downloads")),
    AnimeContent("Anime", "Where anime shows, how streams are found, and matching between anime sites.", R.drawable.nav_anime, "anime room hide imdb ids kitsu mal anilist anidb identity offline database repair validate scrobble targets mapping", setOf("Anime")),
    Manga("Manga", "Private reading, Mihon restore and page upscaling.", R.drawable.nav_manga, "manga reader tachiyomi mihon mangayomi plugins cbz upscale private restore backup"),
    NavSections("Customize navigation", "Choose which pages show in the navigation, and their order.", R.drawable.set_layout_grid, "customize navigation sections order reorder arrange move bottom bar more library tabs navigation sidebar rail menu hide show anime manga ebooks plugins calendar collections downloads"),
    PageRows("Customize pages", "Move or hide the rows and the banner on Home, Movies, Shows and Anime.", R.drawable.set_layout_grid, "customize pages rows blocks banner hero order reorder arrange move hide show home movies shows anime catalogs"),
    Theme("Theme", "Accent colour, poster size and corners.", R.drawable.set_theme_swatches, "accent colour color theme poster size corner radius card title size font size text under posters spooktober christmas midwinter banner seasonal", null),
    StreamBadges("Stream badges", "The format chips on stream rows, and which badges show.", R.drawable.set_badge_check, "badges format chips 4k hdr dolby vision codec audio atmos hide badge art"),
    BadgeRules("Badge rules", "Your own badges, matched against each stream.", R.drawable.set_badge_rules, "custom rules badge pattern regex release group remaps"),
    BadgePacks("Badge packs", "Badge packs, import from a link or a file, and export.", R.drawable.set_package, "badge packs import export nuvio json betterformatter gist"),
    Storage("Storage overview", "Caches, watch positions on this device, and resetting settings.", R.drawable.set_hard_drive, "cache images shaders manga watch positions reset"),
    Backup("Updates & backup", "Updates, and a copy of your setup.", R.drawable.set_arrow_up_circle, "backup restore export import file updates"),
    Notifications("Notifications", "New episodes, messages, community and app updates.", R.drawable.set_bell, "notifications bell alerts new episodes messages friend requests updates push"),
    SyncBadges("Sync status badges", "The small badge that appears when your progress or profile syncs.", R.drawable.set_refresh_cw, "sync indicator badge position anilist myanimelist harbor profile"),
    About("About", "This build and reporting a problem.", R.drawable.set_info, "version report bug github discord community server"),
    Support("Support Harbor", "Who keeps Harbor running, and where to give instead.", R.drawable.set_heart, "support donate elfhosted stremio charity"),
    Addons("Stremio addons", "Discover, install, reorder and switch off your addons.", R.drawable.set_package, "addons add-ons sources stremio install manifest url"),
    InstalledPlugins("Installed plugins", "Your CloudStream plugins, and more to install.", R.drawable.set_puzzle, "plugins extensions cloudstream install update"),
    LiveSources("Live TV playlists", "The M3U playlists behind Live TV.", R.drawable.nav_live, "live tv m3u playlist iptv channels sources"),
    MangaExtensions("Manga sources", "Mihon, Harbor and Mangayomi extensions, your folders and sites.", R.drawable.nav_manga, "manga extensions mihon tachiyomi mangayomi stores sources"),
    BookExtensions("eBook sources", "Novel extensions, your files and sites.", R.drawable.nav_ebook, "ebook novel extensions stores sources epub pdf"),
    PluginRepos("Plugin repositories", "Add plugin repositories and install their plugins.", R.drawable.set_package, "plugins repositories repo add install cloudstream extensions cs3 manifest"),
    UserAgent("Default user agent", "The browser manga, eBook and plugin extensions say they are.", R.drawable.set_globe, "user agent browser string cloudflare extensions mihon mangayomi lnreader cloudstream chrome firefox"),
    Devices("Your Devices", "Pair your phones, tablets, TVs and computers, and control them from here.", R.drawable.nav_devices, "your devices remote control phone tablet tv pair pairing cast streaming server p2p"),
    Relay("Harbor Relay", "A Cloudflare Worker on your own account that hosts your Watch Together rooms.", R.drawable.set_server, "harbor relay watch together party room invite cloudflare worker deploy token wss url public self-host documentation"),
    Licences("Licenses", "Harbor's licence, acknowledgements and what it's built on.", R.drawable.set_scale, "licences licenses open source acknowledgements credits mit gpl"),
}

/** Harbor PC's bands, in its order (groups.ts, settings-sidebar.tsx). Pages only Android has sit beside their nearest PC page. */
private enum class Group(val label: String, val section: String, @androidx.annotation.DrawableRes val icon: Int, pages: List<Section>) {
    Account(
        "Account & setup", "Setup", R.drawable.set_account_setup,
        listOf(
            Section.Essentials, Section.YourProfile, Section.Profiles, Section.HarborAccount, Section.Provider, Section.Stremio, Section.Nuvio,
            Section.TrackTrakt, Section.TrackSimkl, Section.TrackAniList, Section.TrackMal, Section.TrackLetterboxd, Section.TrackPmdb, Section.TrackRefract, Section.TrackMetron, Section.TrackComicVine,
            Section.Relay,
        ),
    ),
    Playback(
        "Playback", "Watching", R.drawable.set_play,
        listOf(
            Section.Play, Section.Engine, Section.Aspect, Section.Audio, Section.OnScreen, Section.XRay, Section.AdSkip, Section.Intros, Section.UpNext, Section.Trailers,
            Section.Quality, Section.Picture, Section.Network, Section.MpvOptions, Section.SmartPicture, Section.Shaders, Section.MoreShaders, Section.Motion,
        ),
    ),
    Languages(
        "Languages", "Language", R.drawable.set_languages,
        listOf(Section.AppLanguage, Section.AudioLanguage, Section.WhatYouSee, Section.SubtitleLanguages, Section.SubtitleSources, Section.SubtitleTiming, Section.SubtitleLook),
    ),
    Sources(
        "Sources & library", "Content", R.drawable.set_library,
        listOf(
            Section.Services, Section.HomeServers, Section.SourcePreferences, Section.Sorting, Section.Picker, Section.StreamFilters, Section.TorrentEngine,
            Section.HomeRows, Section.ContinueWatching, Section.PosterCards, Section.DetailPages, Section.Metadata, Section.LibraryContent, Section.Downloads, Section.AnimeContent, Section.Manga,
        ),
    ),
    Plugins("Plugins", "Plugins", R.drawable.set_puzzle, listOf(Section.InstalledPlugins, Section.PluginRepos, Section.LiveSources, Section.MangaExtensions, Section.BookExtensions, Section.UserAgent)),
    Appearance("Appearance", "Look & feel", R.drawable.set_palette, listOf(Section.Theme, Section.NavSections, Section.PageRows, Section.StreamBadges, Section.BadgeRules, Section.BadgePacks)),
    Controls("Controls & devices", "Devices", R.drawable.set_input_devices, listOf(Section.Devices)),
    Notifications("Notifications", "Notifications", R.drawable.set_bell, listOf(Section.Notifications, Section.SyncBadges)),
    System("System", "System", R.drawable.set_sliders_horizontal, listOf(Section.Storage)),
    Help("Help & about", "Help", R.drawable.set_help_about, listOf(Section.About, Section.Support, Section.Licences)),
    Updates("Updates & backup", "Updates", R.drawable.set_arrow_up_circle, listOf(Section.Backup)),
    /** Not one of the bands: its row sits under Switch profile. */
    Addons("Stremio addons", "Addons", R.drawable.set_package, listOf(Section.Addons));

    val children: List<Section> = if (app.harbor.android.perf.Perf.isTv) pages - NOT_ON_TV else pages
}

/** TVs always play through Media3 (mpv's pages don't apply), and their pages and navigation are Big Picture's own. */
private val NOT_ON_TV = setOf(
    Section.Engine, Section.Quality, Section.Picture, Section.Network, Section.MpvOptions, Section.SmartPicture, Section.Shaders, Section.MoreShaders, Section.Motion,
    Section.Relay, Section.Manga, Section.NavSections, Section.PageRows, Section.Devices, Section.Notifications, Section.SyncBadges,
)

/** Pages with lists and a title of their own: they scroll themselves. */
private val HUB_PAGES = mapOf(
    Section.Addons to HubTab.Video, Section.InstalledPlugins to HubTab.Plugins, Section.PluginRepos to HubTab.Plugins,
    Section.LiveSources to HubTab.Live, Section.MangaExtensions to HubTab.Manga, Section.BookExtensions to HubTab.Books,
)
private val OWN_PAGE = HUB_PAGES.keys + Section.Devices

/** The groups with pages on this device (TV has no Notifications). */
private val shownGroups get() = Group.entries.filter { it != Group.Addons && it.children.isNotEmpty() }

/** Has something new in it that wasn't opened yet; TV keeps Big Picture's plain lists. */
private val Section.isNew get() = !app.harbor.android.perf.Perf.isTv && SettingsNews.unseen(name).isNotEmpty()
private val Group.isNew get() = shown.any { it.isNew }

/** A page by its saved name; pages come and go between versions. */
private fun sectionOf(name: String) = Section.entries.firstOrNull { it.name == name } ?: Section.Profiles

/** The group a page sits in; null for a page this device doesn't show (TV hides mpv's pages). */
private fun groupOrNull(section: Section) = Group.entries.firstOrNull { section in it.children }
private fun groupOf(section: Section) = groupOrNull(section) ?: Group.entries.first()

/** The account provider, as Settings last saw it: Account & sync shows Stremio's tab or Nuvio's. */
private var shownProvider by mutableStateOf("stremio")

/** A group's sub-pages as shown: only the active provider's account tab (account.tsx). */
private val Group.shown: List<Section>
    get() = children.filterNot { HUB_PAGES[it]?.let { tab -> tab !in HubTab.shown() } == true || it == (if (shownProvider == "nuvio") Section.Stremio else Section.Nuvio) }

private val LANGUAGE_CODES = listOf("en", "es", "fr", "de", "it", "pt", "ar", "ja", "ko", "zh", "ru", "tr", "hi", "nl", "pl", "sv", "he", "id", "vi", "th")

/** A settings page (Section name) for Settings to open next, set by other screens. */
val SettingsJump = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

/** A page sharing an upright tablet with the sidebar: about as wide as a phone's. */
private val LocalNarrowPage = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun narrowPage() = LocalNarrowPage.current || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600

@Composable
fun SettingsScreen(repository: Repository, onOpenAddons: () -> Unit, onExit: () -> Unit = {}) {
    val addonsRoute = onOpenAddons
    // Phones: "" is the home rail, else an open group. Tablets: the open sub-page.
    var groupName by rememberSaveable { mutableStateOf("") }
    // Phones: the page open inside a group ("" lists the group's pages, as the tablet's sidebar does).
    var phoneSection by rememberSaveable { mutableStateOf("") }
    var sectionName by rememberSaveable { mutableStateOf(Section.Profiles.name) }
    var query by rememberSaveable { mutableStateOf("") }
    var wasWide by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // Opened by a page's own "Customize this page": Back returns to that page.
    var fromPage by rememberSaveable { mutableStateOf(false) }
    var target by remember { mutableStateOf<Section?>(null) }
    // Tablets: the sidebar bands that are open (Harbor PC: each opens and closes on its own).
    var openBands by rememberSaveable { mutableStateOf(setOf(Group.Account.name)) }
    val accountsShared by repository.accounts.shared.collectAsState()
    shownProvider = accountsShared.provider
    SettingsNews.follow()

    BoxWithConstraints(Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding()) {
        // Tablets get Harbor's desktop layout either way up: the sidebar on the left, the open page beside it.
        val wide = maxWidth >= 600.dp && tabletLayout()
        // Held upright there's less to share: a slimmer sidebar and margins, so the page keeps a phone's width.
        val snug = maxWidth < 1000.dp
        val sidebar = if (snug) (maxWidth * 0.36f).coerceIn(240.dp, 300.dp) else 340.dp
        // Turning a tablet swaps the two-pane layout and the phone's lists: the open page carries over.
        if (wasWide != null && wasWide != wide) {
            if (!wide) { groupName = groupOf(sectionOf(sectionName)).name; phoneSection = sectionName }
            else (phoneSection.ifEmpty { null } ?: groupName.ifEmpty { null }?.let { n -> Group.entries.firstOrNull { it.name == n }?.shown?.firstOrNull()?.name })?.let { name ->
                sectionName = name
                openBands = openBands + groupOf(sectionOf(name)).name
            }
        }
        if (wasWide != wide) wasWide = wide
        val section = sectionOf(sectionName)
        val group = if (wide) groupOf(section) else groupName.takeIf { it.isNotEmpty() }?.let { n -> Group.entries.firstOrNull { it.name == n } }
        fun open(g: Group, s: Section? = null) {
            query = ""
            fromPage = false
            groupName = g.name
            phoneSection = s?.name ?: g.shown.singleOrNull()?.name.orEmpty()
            openBands = openBands + g.name
            if (wide) sectionName = (s ?: g.shown.first()).name
            target = s
        }
        // Phones and tablets have the addons right here; TV opens its own page.
        val onOpenAddons: () -> Unit = if (app.harbor.android.perf.Perf.isTv) addonsRoute else ({ open(Group.Addons, Section.Addons) })
        // Another screen asked for a page, e.g. the library's "Connect TorBox".
        val jump by SettingsJump.collectAsState()
        LaunchedEffect(jump) {
            jump?.let { name -> Section.entries.firstOrNull { it.name == name }?.let { open(groupOf(it), it); fromPage = it == Section.PageRows } }
            SettingsJump.value = null
        }
        // Kept out here so Back from a page returns to the same place in the list it was opened from.
        val listScroll = rememberScrollState()
        val groupScroll = androidx.compose.runtime.saveable.rememberSaveable(groupName, saver = ScrollState.Saver) { ScrollState(0) }
        val backToPage = fromPage && !wide && query.isEmpty() && phoneSection == Section.PageRows.name
        val ownPage = OWN_PAGE.firstOrNull { it.name == phoneSection }
        val leave = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        BackHandler(enabled = query.isNotEmpty() || (!wide && group != null && !backToPage)) {
            when {
                query.isNotEmpty() -> query = ""
                // Back from a page goes to its group's list, then out to Settings.
                phoneSection.isNotEmpty() && group != null && group.shown.size > 1 -> phoneSection = ""
                else -> { groupName = ""; phoneSection = "" }
            }
        }

        androidx.compose.runtime.CompositionLocalProvider(LocalOpenSection provides { s: Section -> open(groupOf(s), s) }) {
        if (wide && group != null) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(sidebar).fillMaxHeight().background(HarborColors.Surface).verticalScroll(rememberScrollState())
                        .padding(start = if (snug) 8.dp else 12.dp, end = if (snug) 8.dp else 12.dp, top = 12.dp, bottom = 16.dp + LocalBarInset.current),
                ) {
                    // Harbor's "← Back" out of Settings; the app's own rail is hidden here.
                    Row(
                        Modifier.padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onExit).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                        Text("Back", color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    SettingsSearchField(query) { query = it }
                    if (query.isNotBlank()) SearchResults(query, slim = snug) { open(groupOf(it), it) }
                    else TabletRail(
                        repository,
                        onOpenAddons = onOpenAddons,
                        current = section,
                        open = openBands.mapNotNull { n -> Group.entries.firstOrNull { it.name == n } }.toSet(),
                        onToggle = { g -> openBands = if (g.name in openBands) openBands - g.name else openBands + g.name },
                        onOpen = { s -> open(groupOf(s), s) },
                    )
                }
                if (section in OWN_PAGE) Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (section == Section.Devices) app.harbor.android.ui.devices.DevicesPage(null, top = if (snug) 18.dp else 28.dp)
                    else SourcesPage(repository, section, if (snug) 20.dp else 40.dp) {}
                }
                // Harbor's page: the group's title, then the open sub-page, in a readable column.
                else Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState(), enabled = true)
                        .padding(start = if (snug) 20.dp else 56.dp, end = if (snug) 20.dp else 40.dp, top = if (snug) 18.dp else 28.dp, bottom = 48.dp + LocalBarInset.current),
                ) {
                    Column(Modifier.widthIn(max = 980.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        Text(
                            group.label, color = HarborColors.Ink, fontSize = if (snug) 28.sp else 36.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.7).sp, lineHeight = if (snug) 34.sp else 42.sp,
                        )
                        androidx.compose.runtime.CompositionLocalProvider(LocalNarrowPage provides snug) { SectionPage(section, repository, onOpenAddons) }
                    }
                }
            }
        } else if (group != null && ownPage != null) {
            val back = { if (group.shown.size == 1) groupName = ""; phoneSection = "" }
            if (ownPage == Section.Devices) app.harbor.android.ui.devices.DevicesPage(back) else SourcesPage(repository, ownPage, null, back)
        } else if (group == null) {
            Column(Modifier.fillMaxSize()) {
                // The rail is hidden here on tablets, so the way out is this Back.
                SettingsHeader("Settings", onExit.takeIf { tabletLayout() && !app.harbor.android.perf.Perf.isTv }, query) { query = it }
                val resultScroll = rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(if (query.isNotBlank()) resultScroll else listScroll).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 40.dp + LocalBarInset.current)) {
                    if (query.isNotBlank()) SearchResults(query) { open(groupOf(it), it) }
                    else SettingsRail(repository, onOpenAddons, selected = null, selectedSection = null, onOpen = { g, s -> open(g, s) })
                }
            }
        } else {
            val page = phoneSection.takeIf { it.isNotEmpty() }?.let { n -> Section.entries.firstOrNull { it.name == n } }?.takeIf { it in group.shown }
            Column(Modifier.fillMaxSize()) {
                SettingsHeader(page?.label ?: group.label, {
                    query = ""
                    if (backToPage) leave?.onBackPressed()
                    else if (page != null && group.shown.size > 1) phoneSection = "" else { groupName = ""; phoneSection = "" }
                }, query, page?.let { p -> { SettingsIconTile(painterResource(p.icon), p.logo) } }) { query = it }
                when {
                    query.isNotBlank() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        SearchResults(query) { open(groupOf(it), it) }
                    }
                    // A group of several pages: its pages with their icons (trackers with their logos), as the tablet's sidebar.
                    page == null && group.shown.size > 1 -> PhoneGroupList(repository, group, groupScroll) { phoneSection = it.name }
                    page != null -> PhoneSectionPage(page, repository, onOpenAddons)
                    else -> GroupContent(group, repository, onOpenAddons, target, horizontal = 16.dp) { target = null }
                }
            }
        }
        }
    }
}

/** A page of addons or sources (SourcesHub.kt): its own lists, so it scrolls itself. */
@Composable
private fun SourcesPage(repository: Repository, section: Section, pane: androidx.compose.ui.unit.Dp?, onBack: () -> Unit) {
    androidx.compose.runtime.key(section) { SourcesHub(repository, HUB_PAGES[section] ?: HubTab.Video, onBack, pane, startOnStores = section == Section.PluginRepos) }
}

/**
 * Harbor PC's settings sidebar (settings-sidebar.tsx) on tablets: who you are, then each band
 * ("Account & setup", "Playback"…) that opens and closes on its own, listing its pages with their
 * icons (trackers with their logos). A band of one page is a single row.
 */
@Composable
private fun TabletRail(repository: Repository, onOpenAddons: () -> Unit, current: Section, open: Set<Group>, onToggle: (Group) -> Unit, onOpen: (Section) -> Unit) {
    val profile by repository.activeProfile.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProfileAvatar(profile, 50.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile?.name ?: "Me", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (harbor != null) "Signed in to Harbor" else "Signed out of Harbor", color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1)
            }
        }
        RailAction(Icons.Outlined.Group, "Switch profile") { repository.showProfilePicker() }
        BandHeader(Group.Addons, on = current == Section.Addons, caret = null, onClick = onOpenAddons)
        shownGroups.forEach { g ->
            val single = g.children.singleOrNull()
            if (single != null) {
                // A band of one page: the page itself.
                BandHeader(g, on = current == single, caret = null) { onOpen(single) }
                return@forEach
            }
            val isOpen = g in open
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (isOpen) HarborColors.Elevated.copy(alpha = 0.55f) else Color.Transparent),
            ) {
                BandHeader(g, on = false, caret = isOpen) { onToggle(g) }
                if (isOpen) Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
                    g.shown.forEach { s ->
                        val on = s == current
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) HarborColors.Raised else Color.Transparent)
                                .clickable { onOpen(s) }.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (s.logo) androidx.compose.foundation.Image(painterResource(s.icon), null, Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)))
                            else Icon(painterResource(s.icon), null, tint = if (on) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                            WithNewTag(s.isNew) {
                                Text(s.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Phones: a group's pages, each with its icon (a tracker with its logo), its line, and a chevron. */
@Composable
private fun PhoneGroupList(repository: Repository, group: Group, scroll: ScrollState, onOpen: (Section) -> Unit) {
    val profile by repository.activeProfile.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 40.dp + LocalBarInset.current), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (group == Group.Account) Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProfileAvatar(profile, 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile?.name ?: "Me", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (harbor != null) "Signed in to Harbor" else "Signed out of Harbor", color = HarborColors.InkMuted, fontSize = 13.5.sp, maxLines = 1)
            }
        }
        if (!app.harbor.android.perf.Perf.isTv) SettingsFlow {
            val (services, rest) = group.shown.partition { it.logo && it != Section.Stremio }
            // PC's order: the trackers, then the relay.
            val (relay, pages) = rest.partition { it == Section.Relay }
            pages.forEach { s -> PageRow(painterResource(s.icon), s.label, s.sub, s.logo, isNew = s.isNew) { onOpen(s) } }
            if (services.isNotEmpty()) SettingsLabel("Trackers")
            services.forEach { s -> PageRow(painterResource(s.icon), s.label, s.sub, s.logo, isNew = s.isNew) { onOpen(s) } }
            if (relay.isNotEmpty()) SettingsLabel("Watch Together")
            relay.forEach { s -> PageRow(painterResource(s.icon), s.label, s.sub, isNew = s.isNew) { onOpen(s) } }
        } else group.shown.forEach { s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onOpen(s) }.padding(horizontal = 12.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (s.logo) androidx.compose.foundation.Image(painterResource(s.icon), null, Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)))
                else Icon(painterResource(s.icon), null, tint = HarborColors.InkMuted, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(s.label, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    if (s.sub.isNotBlank()) Text(s.sub, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Phones: one page of a group on its own, as the tablet shows it beside the sidebar. */
@Composable
private fun PhoneSectionPage(section: Section, repository: Repository, onOpenAddons: () -> Unit) {
    val settings by repository.settings.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 48.dp + LocalBarInset.current),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        SectionCards(section) { SectionBody(section, repository, settings, repository::updateSettings, onOpenAddons) }
    }
}

/** A band's row: its icon and name, and a caret when it opens (null: a single page). */
@Composable
private fun RailAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
        Text(label, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BandHeader(g: Group, on: Boolean, caret: Boolean?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) HarborColors.Raised else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(g.icon), null, tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
        Text(g.label, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (g.isNew) NewTag()
        if (caret != null) Icon(
            if (caret) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Harbor's rail: who you are, Switch profile and Stremio addons, then every group. On tablets the
 * open group lists its sub-pages with their icons, as Harbor's desktop sidebar does.
 */
@Composable
private fun SettingsRail(repository: Repository, onOpenAddons: () -> Unit, selected: Group?, selectedSection: Section?, folded: Boolean = false, compact: Boolean = false, onOpen: (Group, Section?) -> Unit) {
    val profile by repository.activeProfile.collectAsState()
    val account by repository.account.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    // As PC's avatar: your Harbor profile, or Harbor account to sign in.
    var ownProfile by remember { mutableStateOf<String?>(null) }
    ownProfile?.let { handle -> app.harbor.android.ui.profile.ProfileOverlay(repository, handle) { ownProfile = null } }
    if (!app.harbor.android.perf.Perf.isTv) {
        SettingsFlow {
            CardRow({
                val handle = harbor?.user?.handle ?: harbor?.user?.username
                if (handle != null) ownProfile = handle else onOpen(Group.Account, Section.HarborAccount)
            }, arrangement = Arrangement.spacedBy(14.dp)) {
                ProfileAvatar(profile, 54.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(profile?.name ?: "Me", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account != null) Text("Signed in to Stremio", color = HarborColors.InkMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else Row {
                        Text("Sign in to ", color = HarborColors.InkMuted, fontSize = 14.sp)
                        Text("Stremio", color = HarborColors.Ink, fontSize = 14.sp, modifier = Modifier.clickable { onOpen(Group.Account, Section.Stremio) })
                    }
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            }
            PageRow(androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Outlined.Group), "Switch profile", null) { repository.showProfilePicker() }
            PageRow(painterResource(Group.Addons.icon), Group.Addons.label, null, onClick = onOpenAddons)
            SettingsLabel("Settings")
            shownGroups.forEach { g ->
                val pages = g.shown
                PageRow(painterResource(g.icon), g.label, if (pages.size > 1) pages.joinToString(", ") { I18n.tr(it.label) } else pages.firstOrNull()?.sub, isNew = g.isNew) { onOpen(g, null) }
            }
        }
        return
    }
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                val handle = harbor?.user?.handle ?: harbor?.user?.username
                if (handle != null) ownProfile = handle else onOpen(Group.Account, Section.HarborAccount)
            }.padding(start = 2.dp, top = if (compact) 8.dp else 14.dp, bottom = if (compact) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ProfileAvatar(profile, if (compact) 44.dp else 58.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(profile?.name ?: "Me", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                if (account != null) {
                    Text("Signed in to Stremio", color = HarborColors.InkMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Row {
                    Text("Sign in to ", color = HarborColors.InkMuted, fontSize = 15.sp)
                    Text("Stremio", color = HarborColors.Ink, fontSize = 15.sp, modifier = Modifier.clickable { onOpen(Group.Account, Section.Stremio) })
                }
            }
        }
        NavRow(Icons.Outlined.Group, "Switch profile", chevron = false, compact = compact) { repository.showProfilePicker() }
        NavRow(Icons.Outlined.Inventory2, "Addons", chevron = false, compact = compact, onClick = onOpenAddons)
        shownGroups.forEach { entry ->
            val on = entry == selected
            NavRow(painterResource(entry.icon), entry.label, chevron = true, selected = on && (selectedSection == null || folded), expanded = on && !folded, compact = compact) { onOpen(entry, null) }
            // Harbor's sub-page list: icon and label, the open one highlighted.
            if (on && selectedSection != null && !folded) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated.copy(alpha = 0.5f)).padding(6.dp),
                ) {
                    entry.shown.forEach { child ->
                        val open = child == selectedSection
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (open) HarborColors.Raised else Color.Transparent)
                                .clickable { onOpen(entry, child) }.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(painterResource(child.icon), null, tint = if (open) HarborColors.Ink else HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                            Text(child.label, color = if (open) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.5.sp, fontWeight = if (open) FontWeight.SemiBold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

/** [slim]: in an upright tablet's sidebar, where there is room for a page's name and its group only. */
@Composable
private fun SearchResults(query: String, slim: Boolean = false, onOpen: (Section) -> Unit) {
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    // Only pages this device shows: on TV, searching "sub" found mpv's hidden pages and closed Harbor.
    val matches = Section.entries.filter { s ->
        val group = groupOrNull(s) ?: return@filter false
        val text = "${s.label} ${s.sub} ${s.keywords} ${group.label}".lowercase()
        words.all { it in text }
    }
    if (!app.harbor.android.perf.Perf.isTv) {
        SettingsFlow(Modifier.padding(top = 10.dp)) {
            SettingsLabel(if (matches.isEmpty()) "No matches" else "Results")
            matches.forEach { s -> PageRow(painterResource(s.icon), s.label, I18n.tr(groupOf(s).label) + if (slim) "" else " · ${I18n.tr(s.sub)}", s.logo, slim, s.isNew) { onOpen(s) } }
        }
        return
    }
    Column(Modifier.padding(top = 10.dp)) {
        SettingsLabel(if (matches.isEmpty()) "No matches" else "Results")
        matches.forEach { s -> LinkRow(s.label, "${groupOf(s).label} · ${s.sub}") { onOpen(s) } }
    }
}

/** A page in a list: its icon on a tile, its name, a line about it, and a chevron. */
@Composable
private fun PageRow(icon: androidx.compose.ui.graphics.painter.Painter, label: String, sub: String?, logo: Boolean = false, slim: Boolean = false, isNew: Boolean = false, onClick: () -> Unit) {
    CardRow(onClick, arrangement = Arrangement.spacedBy(if (slim) 10.dp else 14.dp)) {
        SettingsIconTile(icon, logo)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            WithNewTag(isNew) {
                Text(label, color = HarborColors.Ink, fontSize = if (slim) 15.sp else 16.5.sp, fontWeight = FontWeight.Medium, maxLines = if (slim) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (!sub.isNullOrBlank()) Text(sub, color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!slim) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
    }
}

/** Tablets: pages ported whole from Harbor: they open with their own headings, as Harbor's do. */
private val SELF_TITLED = setOf(
    Section.YourProfile, Section.HarborAccount, Section.Provider, Section.Nuvio,
    Section.Services, Section.HomeServers, Section.TorrentEngine, Section.SourcePreferences, Section.Sorting, Section.Picker,
    Section.HomeRows, Section.ContinueWatching, Section.PosterCards, Section.DetailPages, Section.LibraryContent, Section.Downloads, Section.AnimeContent, Section.Theme, Section.StreamBadges, Section.BadgeRules, Section.BadgePacks,
    Section.Profiles, Section.Manga, Section.NavSections, Section.PageRows,
    Section.TrackTrakt, Section.TrackSimkl, Section.TrackAniList, Section.TrackMal, Section.TrackLetterboxd, Section.TrackPmdb, Section.TrackRefract, Section.TrackMetron, Section.TrackComicVine,
    Section.Essentials, Section.MoreShaders, Section.Motion, Section.Support, Section.Licences,
    Section.Play, Section.Engine, Section.Audio, Section.OnScreen, Section.Intros, Section.UpNext, Section.Trailers,
    Section.Aspect, Section.XRay, Section.AdSkip, Section.Quality, Section.Picture, Section.Network, Section.MpvOptions, Section.SmartPicture, Section.Shaders, Section.StreamFilters,
    Section.AppLanguage, Section.AudioLanguage, Section.WhatYouSee, Section.SubtitleLanguages,
    Section.SubtitleSources, Section.SubtitleTiming, Section.SubtitleLook,
)

@Composable
private fun SectionPage(section: Section, repository: Repository, onOpenAddons: () -> Unit) {
    val settings by repository.settings.collectAsState()
    val set: ((AppSettings) -> AppSettings) -> Unit = repository::updateSettings
    if (section !in SELF_TITLED) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(section.label, color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        Text(section.sub, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
    }
    SectionCards(section) { SectionBody(section, repository, settings, set, onOpenAddons) }
}

/** Pages already made of cards. */
private val OWN_DESIGN = setOf(Section.Provider)

/** Phones and tablets: a page's settings in cards. */
@Composable
private fun SectionCards(section: Section, content: @Composable () -> Unit) {
    if (app.harbor.android.perf.Perf.isTv) return content()
    // Opening the page is seeing it: the lists drop their tag, the setting keeps its own until you leave.
    val context = LocalContext.current
    val fresh = remember(section) { SettingsNews.unseen(section.name).mapTo(HashSet()) { it.title } }
    LaunchedEffect(section) { SettingsNews.markSeen(context, section.name) }
    androidx.compose.runtime.CompositionLocalProvider(LocalNewTitles provides fresh) {
        if (section in OWN_DESIGN) content() else SettingsFlow(content = content)
    }
}

/**
 * Phones: every sub-page of a group on one page, each under its own heading, so nothing
 * needs opening. `target` scrolls to one (from search).
 */
@Composable
private fun GroupContent(
    group: Group,
    repository: Repository,
    onOpenAddons: () -> Unit,
    target: Section?,
    horizontal: androidx.compose.ui.unit.Dp,
    onTargetShown: () -> Unit,
) {
    val scroll = remember(group) { ScrollState(0) }
    val offsets = remember(group) { mutableStateMapOf<Section, Int>() }
    val settings by repository.settings.collectAsState()
    val set: ((AppSettings) -> AppSettings) -> Unit = repository::updateSettings
    LaunchedEffect(group, target, offsets[target]) {
        val y = target?.let { offsets[it] } ?: return@LaunchedEffect
        scroll.animateScrollTo(y)
        onTargetShown()
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = horizontal, end = horizontal, top = 6.dp, bottom = 48.dp + LocalBarInset.current),
    ) {
        group.shown.forEachIndexed { index, section ->
            Column(
                Modifier.fillMaxWidth().onGloballyPositioned { offsets[section] = it.positionInParent().y.toInt() },
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (index > 0) Box(Modifier.padding(top = 30.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                if (section !in SELF_TITLED) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(section.label, color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
                    Text(section.sub, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
                }
                SectionCards(section) { SectionBody(section, repository, settings, set, onOpenAddons) }
            }
        }
    }
}

/** A page's title, for the TV's own settings; null when there is no such page. */
internal fun settingsPageTitle(name: String): String? = Section.entries.firstOrNull { it.name == name }?.label

/** One page's settings alone: the TV opens its sign-in forms this way, in Big Picture's frame. */
@Composable
internal fun SettingsPage(repository: Repository, name: String, onOpenAddons: () -> Unit, onOpen: (String) -> Unit) {
    val settings by repository.settings.collectAsState()
    val section = Section.entries.firstOrNull { it.name == name } ?: return
    androidx.compose.runtime.CompositionLocalProvider(LocalOpenSection provides { onOpen(it.name) }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SectionBody(section, repository, settings, repository::updateSettings, onOpenAddons) }
    }
}

/** Posters and artwork, in memory and on disk. */
internal suspend fun clearImageCache(context: android.content.Context) {
    context.imageLoader.memoryCache?.clear()
    // Deleting hundreds of MB of posters takes a while: not on the screen's thread.
    withContext(Dispatchers.IO) { context.imageLoader.diskCache?.clear() }
}

@Composable
private fun SectionBody(
    section: Section,
    repository: Repository,
    settings: AppSettings,
    set: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAddons: () -> Unit,
) {
    val openSection = LocalOpenSection.current
    androidx.compose.runtime.CompositionLocalProvider(LocalParts provides section.parts) {
        when (section) {
            Section.YourProfile -> YourProfilePage(repository)
            Section.Profiles -> if (app.harbor.android.perf.Perf.isTv) AccountSection(repository, settings, set) else PhoneProfilesPage(repository)
            Section.HarborAccount -> AccountGate(repository, AccountTab.Harbor) { HarborAccountPage(repository) { openSection(Section.Stremio) } }
            Section.Provider -> AccountGate(repository, AccountTab.Provider) { AccountProviderPage(repository) { openSection(Section.Stremio) } }
            Section.Stremio -> AccountGate(repository, AccountTab.ProviderAccount) { if (app.harbor.android.perf.Perf.isTv) AccountSection(repository, settings, set, onOpenAddons) else PhoneStremioPage(repository, onOpenAddons) }
            Section.Nuvio -> AccountGate(repository, AccountTab.ProviderAccount) { NuvioPage(repository, onOpenAddons) }
            Section.TrackTrakt -> TrackersPanel(repository, settings, set, Tracker.Trakt)
            Section.TrackSimkl -> TrackersPanel(repository, settings, set, Tracker.Simkl)
            Section.TrackAniList -> TrackersPanel(repository, settings, set, Tracker.AniList)
            Section.TrackMal -> TrackersPanel(repository, settings, set, Tracker.Mal)
            Section.TrackLetterboxd -> TrackersPanel(repository, settings, set, Tracker.Letterboxd, onOpenAddons)
            Section.TrackPmdb -> TrackersPanel(repository, settings, set, Tracker.PublicMetaDb)
            Section.TrackRefract -> TrackersPanel(repository, settings, set, Tracker.Refract)
            Section.TrackMetron -> TrackersPanel(repository, settings, set, Tracker.Metron)
            Section.TrackComicVine -> TrackersPanel(repository, settings, set, Tracker.ComicVine)
            Section.Play, Section.Engine, Section.Audio, Section.OnScreen, Section.UpNext, Section.Trailers,
            Section.Aspect, Section.XRay, Section.Intros, Section.Quality, Section.Picture, Section.Network, Section.MpvOptions,
            Section.SmartPicture, Section.Shaders -> PlayerSection(repository, settings, set)
            Section.AdSkip -> AdSkipPage(settings, set)
            Section.AppLanguage, Section.AudioLanguage, Section.WhatYouSee -> LanguageSection(repository, settings, set)
            Section.SubtitleLanguages, Section.SubtitleSources, Section.SubtitleTiming, Section.SubtitleLook -> SubtitlesSection(repository, settings, set)
            Section.Services, Section.HomeServers, Section.SourcePreferences, Section.Sorting, Section.Picker -> StreamingSection(repository, settings, set, onOpenAddons)
            Section.StreamFilters -> StreamFiltersSection(settings, set)
            Section.TorrentEngine -> TorrentEnginePage(settings, set)
            Section.HomeRows, Section.ContinueWatching, Section.DetailPages, Section.PosterCards, Section.LibraryContent,
            Section.Downloads, Section.AnimeContent -> LibrarySection(repository, settings, set)
            Section.Theme -> AppearanceSection(settings, set)
            Section.StreamBadges -> StreamBadgesPage(settings, set)
            Section.BadgeRules -> BadgeRulesPage(settings, set)
            Section.BadgePacks -> BadgePacksPage(settings, set)
            Section.Essentials -> EssentialsPage(repository, settings, set)
            Section.MoreShaders -> MoreShadersPage(settings, set)
            Section.Motion -> MotionPage(settings, set)
            Section.Support -> SupportPage()
            Section.Licences -> LicencesPage()
            Section.Addons, Section.InstalledPlugins, Section.PluginRepos, Section.LiveSources, Section.MangaExtensions, Section.BookExtensions, Section.Devices -> Unit
            Section.UserAgent -> UserAgentSettings()
            Section.Relay -> app.harbor.android.ui.together.RelayPage()
            Section.Metadata -> ProvidersSection(repository, settings, set)
            Section.Storage -> StorageSection(repository, set)
            Section.Manga -> MangaSettingsPage(settings, set)
            Section.NavSections -> NavSectionsPage(settings, set)
            Section.PageRows -> PageRowsPage(repository, settings, set)
            Section.Backup -> BackupSection(repository)
            Section.Notifications -> NotificationSettingsPage(repository)
            Section.SyncBadges -> SyncBadgesPage(settings, set)
            Section.About -> {
                AboutSection()
                val scope = rememberCoroutineScope()
                if (LocalSettingsCards.current) LinkRow("Run setup again", null) { scope.launch { repository.setSetupStep(0) } }
                else HGhostButton(onClick = { scope.launch { repository.setSetupStep(0) } }) { Text("Run setup again") }
            }
        }
    }
}

// ---------------- Building blocks ----------------

/** Which parts of a section a sub-page shows; null shows them all (the phone's stacked page). */
private val LocalParts = androidx.compose.runtime.compositionLocalOf<Set<String>?> { null }

/** A part of a section, shown when the open sub-page includes it. */
@Composable
private fun Part(id: String, content: @Composable () -> Unit) {
    val parts = LocalParts.current
    if (parts == null || id in parts) content()
}

/** A labelled group of rows: Harbor's SettingGroup, one part of a section. */
@Composable
private fun Card(id: String = "", content: @Composable () -> Unit) = Part(id) { SettingsGroup(content) }

@Composable
private fun SwitchRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) = ToggleRow(title, body, checked, onChange)

/** A row whose control sits under its text (Harbor's wide rows). */
@Composable
private fun Label(title: String, body: String? = null) {
    if (LocalSettingsCards.current) { RowText(title, body); return }
    Column {
        RowRule()
        RowText(title, body, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) =
    OptionScale(options, { it == selected }, onPick)

/** Several can be on at once; `selected` keeps the order they were picked in. */
@Composable
private fun <T> MultiChipRow(options: List<Pair<T, String>>, selected: Collection<T>, onChange: (List<T>) -> Unit) {
    val ordered = selected is List<*> && selected.size > 1
    OptionScale(
        options.map { (value, label) ->
            val position = selected.indexOf(value)
            value to if (ordered && position >= 0) "${position + 1}. $label" else label
        },
        { it in selected },
    ) { value -> onChange(if (value in selected) selected.filter { it != value } else selected.toList() + value) }
}

@Composable
private fun Muted(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp)

@Composable
private fun HSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(thumbColor = HarborColors.Ink, activeTrackColor = HarborColors.Ink, inactiveTrackColor = HarborColors.Raised),
    )
}

private fun languageOptions(extra: List<String> = emptyList()): List<Pair<String, String>> {
    val device = Locale.getDefault().language
    return (listOf(device) + LANGUAGE_CODES + extra).distinct().map { it to languageName(it) }
}

// ---------------- Account & setup ----------------

@Composable
private fun AccountSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, onOpenAddons: () -> Unit = {}) {
    val profile by repository.activeProfile.collectAsState()
    val shared by repository.accounts.shared.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val primary = profile?.id == shared.primaryProfileId
    val privileges = if (shared.provider == "nuvio") shared.nuvioPrivileges else shared.privileges
    Part("Stremio") { StremioCard(repository, onOpenAddons) }
    // Nuvio mode: the account's cloud profiles, and which one this profile watches as.
    if (shared.provider == "nuvio" && nuvio.session != null) Part("Profiles") { NuvioProfilesSection(repository) }
    Part("Profiles") { ProfilesCard(repository, canAdd = primary || privileges.canAddProfiles) }
    if (primary || privileges.canManageStartup) Card("Profiles") {
        SwitchRow(
            "Ask \"Who's watching?\" when Harbor opens",
            "Shown when there is more than one profile. Off opens the last profile used.",
            settings.askProfileOnLaunch,
        ) { v -> set { it.copy(askProfileOnLaunch = v) } }
    }
    if (primary) Card("Profiles") { SecondaryPrivilegesCard(repository) }
}

/** Harbor's Stremio page (account/stremio-card.tsx and synced-addons-card.tsx). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StremioCard(repository: Repository, onOpenAddons: () -> Unit = {}) {
    val account by repository.account.collectAsState()
    val addons by repository.addons.collectAsState()
    val syncedAt by repository.addonsSyncedAt.collectAsState()
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reveal by remember { mutableStateOf(false) }
    var reauth by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    val current = account
    var userId by remember(current?.authKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(current?.authKey) { userId = current?.let { runCatching { app.harbor.android.data.StremioApi.userId(it.authKey) }.getOrNull() } }

    val signInForm: @Composable () -> Unit = {
        HTextField(
            value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
        )
        HTextField(
            value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
        HButton(
            onClick = {
                scope.launch {
                    busy = true
                    error = runCatching { repository.signIn(email.trim(), password) }.exceptionOrNull()?.message
                    if (error == null) {
                        password = ""
                        reauth = false
                    }
                    busy = false
                }
            },
            enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
        ) { Text(if (busy) "Signing in…" else "Sign in") }
    }

    if (current == null) {
        SettingsSection("Stremio account", "Sign in to sync your library, watch progress, and addons.") { signInForm() }
        return
    }
    SettingsSection("Stremio account", "Library, watch progress, and addon collection sync from this account.") {
        // "w***************@gmail.com", as Harbor shows it until you ask.
        val masked = current.email.split('@').let { p -> if (p.size < 2) "*****" else p[0].take(1) + "*".repeat(maxOf(p[0].length - 1, 4)) + "@" + p[1] }
        AccountInfoRow(Icons.Outlined.Person, "Signed in", if (reveal) current.email else masked, mono = true) {
            HGhostButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide" else "Reveal") }
            HGhostButton(onClick = { reauth = !reauth }) { Text("Re-authenticate") }
        }
        if (reauth) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { signInForm() }
        AccountInfoRow(Icons.Outlined.Fingerprint, "Stremio ID", "The account identifier Stremio uses for your library and addon collection.") {
            Text(userId ?: "…", color = HarborColors.InkMuted, fontSize = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        AccountInfoRow(Icons.AutoMirrored.Outlined.Logout, "Sign out of Stremio", "Stops syncing on this device. Your library stays safe in your Stremio account.") {
            HGhostButton(onClick = { scope.launch { busy = true; repository.signOut(); busy = false } }, enabled = !busy) { Text("Sign out", color = Color(0xFFE57373)) }
        }
    }
    SettingsSection("Synced addons", "Harbor pulls your addon collection from Stremio. Manage individual addons in Streaming services.") {
        val ago = if (syncedAt == 0L) "Not synced yet." else "Last synced ${agoText(System.currentTimeMillis() - syncedAt)}."
        AccountInfoRow(Icons.Outlined.Extension, "Your collection", ago) {}
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.align(Alignment.CenterVertically)) {
                Text("${addons.size}", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                Text("ADDONS SYNCED", color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                // Their logos, overlapping, as Harbor's stack.
                Box(Modifier.padding(start = 6.dp)) {
                    addons.filter { it.manifest.logo != null }.take(6).forEachIndexed { i, a ->
                        coil.compose.AsyncImage(
                            a.manifest.logo, a.manifest.name,
                            modifier = Modifier.padding(start = (i * 22).dp).size(34.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Elevated)
                                .border(1.5.dp, HarborColors.Surface, RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
            Box(Modifier.weight(1f))
            HButton(onClick = { scope.launch { syncing = true; runCatching { repository.refresh() }; syncing = false } }, enabled = !syncing) {
                Text(if (syncing) "Syncing…" else "Sync now")
            }
            HGhostButton(onClick = onOpenAddons) { Text("Manage") }
        }
    }
}

private fun agoText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60}m ago"
        s < 86_400 -> "${s / 3600}h ago"
        else -> "${s / 86_400}d ago"
    }
}

/** A Harbor setting row: icon, label and what it is, the actions at the end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountInfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, desc: String, mono: Boolean = false, actions: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.widthIn(min = 240.dp).weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(top = 2.dp).size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    desc,
                    color = if (mono) HarborColors.Ink else HarborColors.InkMuted,
                    fontSize = if (mono) 14.sp else 13.5.sp,
                    fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                )
            }
        }
        Row(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { actions() }
    }
}

// ---------------- Playback ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val autoPlay by repository.autoPlay.collectAsState()
    val prefs by repository.playerPrefs.collectAsState()
    val keys by repository.providerKeys.collectAsState()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    // ---- Play ----
    Part("Play") {
        HarborHeading("Play button behavior", "What happens when you press Play on a title.")
        CheckList(
            listOf(
                Triple(true, "Instant", "Plays the best source straight away. Long-press Play to choose one yourself."),
                Triple(false, "Manual picker", "Opens the list of sources so you pick one."),
            ),
            autoPlay,
        ) { repository.setAutoPlay(it) }
        HarborHeading("Resume", "Where a video starts when you've watched part of it.")
        ToggleRow("Resume where you left off", "Off starts every video from the beginning.", settings.resumePlayback) { v -> set { it.copy(resumePlayback = v) } }
        ToggleRow("Ask to resume or start over", "Shows \"Resumed at\" with a Start over button when a video picks up where you left it.", settings.resumeNotice) { v -> set { it.copy(resumeNotice = v) } }
        HarborHeading("Unreleased episodes", "Playing an episode before its listed release date.")
        ToggleRow("Allow playing unreleased episodes", "On by default: Continue Watching lets you play the next episode even when its release date is still in the future. Turn this off to block Play until it airs.", settings.cwPlayUnreleased) { v -> set { it.copy(cwPlayUnreleased = v) } }
        ToggleRow("Look for sources before the release date", "Look for a source even when the listed release date is in the future. The countdown remains visible.", settings.allowFutureEpisodes) { on -> set { it.copy(allowFutureEpisodes = on) } }
        ToggleRow("Stay on one source for a season", "For series and anime, keep playing the rest of the season from the release you first picked. Applies whether Play is instant or manual.", settings.seasonSourceLock) { on -> set { it.copy(loadingGroup = it.loadingGroup.copy(seasonSourceLock = on)) } }
        HarborHeading("Sources", "Which source plays, and what happens when it struggles.")
        ToggleRow("Auto-skip stalled streams", "If a stream hasn't started playing in time (a dead source or an addon that's down), automatically try the next available stream. Off by default.", settings.autoNextStreamOnStall) { v -> set { it.copy(autoNextStreamOnStall = v) } }
        if (settings.autoNextStreamOnStall) {
            RowText("How long to wait first", "Slow addons and P2P sources often need more than 10 seconds to start. Raise this if streams are being skipped before they get a fair chance.")
            PillChoice((app.harbor.android.player.SourceRetry.STALL_WAITS + settings.stallSec).distinct().sorted().map { it to "$it s" }, settings.stallSec) { v -> set { it.copy(stallSec = v) } }
        }
    }
    // ---- Engine ----
    Part("Engine") {
        HarborHeading("Player engine", "What plays the video.")
        CheckList(
            listOf(
                Triple("auto", "Automatic", app.harbor.android.player.PlayerEngineChoice.AUTOMATIC_DESCRIPTION),
                Triple("mpv", "mpv", "Harbor's player: styled subtitles, every format, Anime4K and shaders. If mpv can't play a video, Harbor moves it to Media3."),
                Triple("media3", "Android (Media3)", "Android's own player: lightest on battery. No Anime4K; Harbor draws the subtitles."),
            ),
            settings.engine,
        ) { v -> set { it.copy(engine = v) } }
        ToggleRow("Try the other player if a video fails", app.harbor.android.player.PlayerEngineChoice.SWITCH_ON_ERROR, settings.switchEngineOnError) { on -> set { it.copy(switchEngineOnError = on) } }
    }
    // ---- Aspect ----
    Part("Aspect") {
        HarborHeading("Aspect ratio", "How the picture fills the screen. Change it while watching from Picture, or with a pinch.")
        CheckList(
            listOf(
                Triple("Fit", "Fit", "The whole picture, with bars where the shapes differ."),
                Triple("Fill", "Fill", "Fills the screen with no black bars, trimming the edges."),
                Triple("Stretch", "Stretch", "Fills the screen by stretching the picture."),
            ) + app.harbor.android.player.Fit.entries.filter { it.aspect != null }.map { Triple(it.name, it.label, "Shows the picture as ${it.label} (mpv).") },
            settings.defaultFit,
        ) { v -> set { it.copy(defaultFit = v) } }
    }
    // ---- Audio ----
    Part("Player audio") {
        ToggleRow("Audio passthrough", app.harbor.android.player.AudioPassthrough.DESCRIPTION, settings.audioPassthrough) { v -> set { it.copy(audioPassthrough = v) } }
        if (settings.audioPassthrough) {
            HarborHeading("Passthrough formats", "Only enabled formats supported by the current audio output are sent through.")
            app.harbor.android.player.AudioPassthrough.formats.forEach { (format, label) ->
                ToggleRow(label, null, format in settings.audioPassthroughFormats) { on ->
                    set { it.copy(audioPassthroughFormats = if (on) it.audioPassthroughFormats + format else it.audioPassthroughFormats - format) }
                }
            }
            Muted(app.harbor.android.player.AudioPassthrough.PROCESSING_NOTE)
        }
        HarborHeading("Player audio", "How the sound is mixed (mpv).")
        ToggleRow("Mix surround sound down to stereo", "Clearer dialogue on phone speakers and headphones.", settings.downmixStereo) { v -> set { it.copy(downmixStereo = v) } }
        ToggleRow("Normalize loudness", "Evens out quiet dialogue and loud scenes.", settings.audioNormalize) { v -> set { it.copy(audioNormalize = v) } }
        HarborHeading("Sound profile", null)
        CheckList(
            listOf(
                Triple("off", "Flat", "The mix as it was made."),
                Triple("bass", "Bass boost", "More low end."),
                Triple("voice", "Vocal clarity", "Lifts voices over music and effects."),
                Triple("bass-reduce", "Less bass", "Softer low end, for thin speakers or late hours."),
                Triple("night", "Night mode", "Quiet parts louder, loud parts quieter."),
            ),
            settings.audioProfile,
        ) { v -> set { it.copy(audioProfile = v) } }
        HarborHeading("Maximum volume boost", "Swipe up past full volume on the right edge to go louder.")
        PillChoice(listOf(1 to "Off", 2 to "200%", 3 to "300%"), settings.volumeBoostMax) { v -> set { it.copy(volumeBoostMax = v) } }
    }
    // ---- On screen ----
    Part("On screen") {
        HarborHeading("Player buttons and info", null)
        if (!app.harbor.android.perf.Perf.isTv) ToggleRow("Use title artwork in the player", "Show the movie or show logo when available.", settings.playerTitleArtwork) { on -> set { it.copy(playerTitleArtwork = on) } }
        ToggleRow("Show stream quality under the title", "The source's quality, such as 4K or 1080p, next to the title.", settings.qualityInPlayer) { v -> set { it.copy(qualityInPlayer = v) } }
        ToggleRow("Volume pop-up while watching", "Shows the volume and brightness level while you swipe the edges.", settings.volumePopup) { v -> set { it.copy(volumePopup = v) } }
        ToggleRow("Screen lock button", "Locks the controls so a pocket or a child can't tap them.", settings.screenLock) { v -> set { app.harbor.android.player.ToolLayout.unmoved(app.harbor.android.player.PlayerTool.Lock, it.copy(screenLock = v)) } }
        ToggleRow("Chapters button", "Adds the Chapters menu to the controls when a video has chapters.", settings.chapterMenu) { v -> set { app.harbor.android.player.ToolLayout.unmoved(app.harbor.android.player.PlayerTool.Chapters, it.copy(chapterMenu = v)) } }
        HarborHeading("Seek bar", null)
        ToggleRow(
            "Show thumbnail preview while seeking",
            "Shows a frame above the seek bar as you drag it (or hold left and right on a TV). Works on direct streams, debrid links and downloads.",
            settings.seekPreviews,
        ) { v -> set { it.copy(seekPreviews = v) } }
        if (settings.seekPreviews) KeyCard(
            "Seekr · preview thumbnails",
            "Optional. Paste your own free Seekr API key to show Seekr's preview thumbnails first, and read frames from the video when Seekr has no match. Leave it blank to use frames from the video only.",
            "Seekr API key", settings.seekrApiKey.takeIf { it.isNotBlank() }, "Get a key at seekr.tv", "https://seekr.tv/join",
        ) { key -> set { it.copy(seekrApiKey = key.orEmpty()) } }
        HarborHeading("While you watch", "Optional overlays that appear over the video.")
        ToggleRow("Content advisory on start", "When a movie or episode starts, briefly show its IMDb parental guide (violence, profanity, substances, frightening scenes and more) with severity. Fades on its own.", settings.contentAdvisoryToast) { v -> set { it.copy(contentAdvisoryToast = v) } }
        // Always here, as on PC: the title page's Content Advisory uses it too.
        RowText("Content advisory theme", "Choose whether the content advisory appears in full color or a restrained monochrome tone. Also affects the Content Advisory section on detail pages.")
        PillChoice(listOf("colored" to "Colored", "monochrome" to "Monochrome"), settings.contentAdvisoryTheme) { v -> set { it.copy(contentAdvisoryTheme = v) } }
        if (settings.contentAdvisoryToast) {
            ToggleRow("Show ignore title button", "Display a button on the content advisory card to permanently ignore the title.", settings.contentAdvisoryShowIgnore) { v -> set { it.copy(contentAdvisoryShowIgnore = v) } }
            if (settings.contentAdvisoryShowIgnore && settings.contentAdvisoryIgnored.isNotEmpty()) {
                ToggleRow("Ignored titles", "${settings.contentAdvisoryIgnored.size} titles will never show the content advisory again. Turn off to restore them.", true) { _ -> set { it.copy(contentAdvisoryIgnored = emptyList()) } }
            }
            // Harbor's live preview of the card.
            androidx.compose.foundation.layout.Box(
                Modifier.padding(vertical = 8.dp).fillMaxWidth().height(192.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2A2C33), Color(0xFF121316)))),
                contentAlignment = Alignment.Center,
            ) {
                app.harbor.android.player.ContentAdvisoryCard(
                    listOf(app.harbor.android.player.Advisory("Violence", "Severe"), app.harbor.android.player.Advisory("Profanity", "Moderate"), app.harbor.android.player.Advisory("Frightening", "Mild")),
                    "15+", settings, preview = true,
                )
            }
        }
        PlaybackBehaviour(settings, set)
        HarborHeading("Playback speed", "The speed a video starts at, and the speeds in the player's menu.")
        HarborSelect(settings.playbackSpeeds.sorted().map { it to speedLabel(it) }, prefs.speed) { v -> repository.updatePlayerPrefs { it.copy(speed = v) } }
        MultiChipRow(listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).map { it to speedLabel(it) }, settings.playbackSpeeds.toSet()) { v ->
            set { it.copy(playbackSpeeds = (v + 1f).distinct().sorted()) }
        }
        HarborHeading("Sleep timer", "The choices in the player's sleep timer.")
        MultiChipRow(listOf(10, 15, 20, 30, 45, 60, 90, 120).map { it to "$it min" }, settings.sleepMinutes.toSet()) { v -> set { it.copy(sleepMinutes = v.sorted()) } }
    }
    // ---- X-Ray ----
    Part("X-Ray") {
        HarborHeading("X-Ray", "Who's in what you're watching, the crew and the facts, from a button in the player.")
        ToggleRow("Enable X-Ray", "Adds the X-Ray button under the title in the player.", settings.xrayEnabled) { v -> set { it.copy(xrayEnabled = v) } }
        Muted("Harbor's on-screen face matching runs on the desktop only.")
    }
    // ---- Intros ----
    Part("Intros") {
        HarborHeading("Skip intros", "From IntroDB, TheIntroDB, SkipDB and AniSkip, when they know the episode.")
        ToggleRow("Show the Skip button", null, settings.showSkipButton) { v -> set { it.copy(showSkipButton = v) } }
        if (settings.showSkipButton) {
            RowText("Auto-hide the Skip button after", null)
            PillChoice(listOf(0 to "Never", 5 to "5 s", 10 to "10 s", 15 to "15 s"), settings.skipButtonHideSec) { v -> set { it.copy(skipButtonHideSec = v) } }
        }
        ToggleRow("Auto-skip intros", null, prefs.autoSkipIntro) { v -> repository.updatePlayerPrefs { it.copy(autoSkipIntro = v) } }
        ToggleRow("Auto-skip recaps", null, settings.autoSkipRecap) { v -> set { it.copy(autoSkipRecap = v) } }
        ToggleRow("Auto-skip credit outros", "Goes straight to the next episode, or to the end of a movie.", settings.autoSkipOutro) { v -> set { it.copy(autoSkipOutro = v) } }
        ProviderKeyBlock(
            "T", Color(0xFFF0A35E), "TheIntroDB", "Community intro and credit times. A key raises your request limit.",
            true, null,
            "TheIntroDB API key", keys[ProviderKey.THEINTRODB], { v -> scope.launch { repository.setProviderKey(ProviderKey.THEINTRODB, v) } },
            "Works without a key at a lower limit.", "Get a key at theintrodb.org",
        ) { uri.openUri("https://theintrodb.org") }
    }
    // ---- Up next ----
    Part("Up next") {
        HarborHeading("Next episode prompt & auto-play", "What happens when an episode ends.")
        ToggleRow("Auto-play next episode", null, settings.autoPlayNextEpisode) { v -> set { it.copy(autoPlayNextEpisode = v) } }
        RowText("Next episode prompt", "When Up next appears. \"At the credits\" uses the intro databases' credit times.")
        PillChoice(listOf(0 to "At the credits", 30 to "30 s", 45 to "45 s", 60 to "1 min", 90 to "90 s"), settings.nextEpisodeLeadSec) { v -> set { it.copy(nextEpisodeLeadSec = v) } }
        RowText("Ask if you're still watching", "After this many episodes in a row.")
        PillChoice(listOf(0 to "Never", 2 to "2", 3 to "3", 5 to "5"), prefs.stillWatchingAfter) { n -> repository.updatePlayerPrefs { it.copy(stillWatchingAfter = n) } }
        HarborHeading("More like this at the end", "Show recommendations when a movie, series finale or anime film finishes. At the end the card fills the screen; before the end the film shrinks to a corner and keeps playing behind it.")
        PillChoice(listOf(-1 to "At the end", 0 to "Off", 30 to "30s", 60 to "1 min", 120 to "2 min", 180 to "3 min", 300 to "5 min"), settings.endScreenLeadSec) { v -> set { it.copy(endScreenLeadSec = v) } }
        ToggleRow("Hide watched recommendations", "Exclude watched movies and shows from More Like This.", settings.hideWatchedRecommendations) { on -> set { it.copy(hideWatchedRecommendations = on) } }
        if (settings.endScreenLeadSec != 0) ToggleRow(
            "On still-airing series",
            "Show More Like This after the latest aired episode, even when future episodes are listed. It still won't appear before the latest aired episode.",
            settings.moreLikeThisOnAiringSeries,
        ) { on -> set { it.copy(moreLikeThisOnAiringSeries = on) } }
        if (settings.endScreenLeadSec != 0) {
            ToggleRow("Countdown", "Act automatically if nothing is chosen before time runs out.", settings.endScreenCountdownSec > 0) { v -> set { it.copy(endScreenCountdownSec = if (v) 15 else 0) } }
            if (settings.endScreenCountdownSec > 0) {
                RowText("Countdown length", "How long Harbor waits before acting on the countdown.")
                PillChoice(listOf(5, 10, 15, 20, 30).map { it to "${it}s" }, settings.endScreenCountdownSec) { v -> set { it.copy(endScreenCountdownSec = v) } }
                RowText("When the countdown ends", "Close the player, or start whichever recommendation is focused.")
                PillChoice(listOf("close" to "Close player", "play" to "Play focused"), settings.endScreenOnZero) { v -> set { it.copy(endScreenOnZero = v) } }
            }
        }
    }
    // ---- Trailers ----
    Part("Trailers") {
        HarborHeading("Trailers", "How sharp trailers play, and when they start on their own.")
        ToggleRow("Play trailers in the hero", "The featured title's trailer plays in the Home banner, then the banner moves on.", settings.heroTrailers) { v -> set { it.copy(heroTrailers = v) } }
        ToggleRow("Auto-play trailer on detail pages", "The trailer plays over the backdrop on a title page.", settings.detailTrailerAutoplay) { v -> set { it.copy(detailTrailerAutoplay = v) } }
        ToggleRow("Start trailers with audio", "Off starts them muted; tap the speaker to hear them.", settings.trailerAudio) { v -> set { it.copy(trailerAudio = v) } }
        RowText("Trailer quality", "Auto is 720p.")
        PillChoice(listOf("auto" to "Auto", "360p" to "360p", "720p" to "720p", "1080p" to "1080p"), settings.trailerQuality) { v -> set { it.copy(trailerQuality = v) } }
    }
    // ---- Quality (mpv) ----
    Part("Quality") {
        if (settings.engine != "mpv") { if (LocalSettingsCards.current) FlowNote("These apply when mpv is in use, including under Automatic.") else Muted("These apply when mpv is in use, including under Automatic.") }
        HarborHeading("Picture quality", "How hard mpv works on the picture.")
        CheckList(
            listOf(
                Triple("performance", "Smooth on weak phones", "Simple scaling, no debanding. Saves battery."),
                Triple("balanced", "Balanced", "Good scaling at a modest cost."),
                Triple("quality", "Maximum quality", "Sharper scaling and debanding. Uses more power."),
            ),
            settings.mpvQuality,
        ) { v -> set { it.copy(mpvQuality = v) } }
        HarborHeading("Hardware acceleration", "Decoding on the phone's video chip, or in software.")
        CheckList(
            listOf(
                Triple("auto", "Auto", "The video chip when it can, software when it can't."),
                Triple("on", "Hardware only", "Always the video chip. Fastest; some files may fail."),
                Triple("off", "Software", "Always software. Most compatible; uses more battery."),
            ),
            settings.mpvHwdec,
        ) { v -> set { it.copy(mpvHwdec = v) } }
    }
    // ---- Picture (mpv) ----
    Part("Picture") {
        HarborHeading("Picture adjustments", "Brightness, contrast and colour on every video (mpv).")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "Brighten dark movies" to listOf(8, 6, 0, 10),
                "Punchier color" to listOf(0, 8, 20, 0),
                "Easy on the eyes" to listOf(-6, -6, -10, 0),
                "Crisp (anime)" to listOf(0, 10, 10, -4),
            ).forEach { (label, v) ->
                HGhostButton(onClick = { set { it.copy(picBrightness = v[0], picContrast = v[1], picSaturation = v[2], picGamma = v[3]) } }) { Text(label, fontSize = 13.sp) }
            }
        }
        val steps = (-30..30 step 5).map { it.toFloat() }
        RowText("Brightness", null)
        TickSlider(settings.picBrightness.toFloat(), steps, { "${it.toInt()}" }, 0f) { v -> set { it.copy(picBrightness = v.toInt()) } }
        RowText("Contrast", null)
        TickSlider(settings.picContrast.toFloat(), steps, { "${it.toInt()}" }, 0f) { v -> set { it.copy(picContrast = v.toInt()) } }
        RowText("Saturation", null)
        TickSlider(settings.picSaturation.toFloat(), steps, { "${it.toInt()}" }, 0f) { v -> set { it.copy(picSaturation = v.toInt()) } }
        RowText("Gamma (midtones)", null)
        TickSlider(settings.picGamma.toFloat(), steps, { "${it.toInt()}" }, 0f) { v -> set { it.copy(picGamma = v.toInt()) } }
        HGhostButton(onClick = { set { it.copy(picBrightness = 0, picContrast = 0, picSaturation = 0, picGamma = 0) } }) { Text("Reset picture") }
        HarborHeading("Color & HDR", "How HDR video is fitted to a screen that can't show it all.")
        HarborSelect(
            listOf("auto" to "Auto", "bt.2390" to "BT.2390 (balanced)", "hable" to "Hable (filmic)", "mobius" to "Mobius (keeps highlights)", "reinhard" to "Reinhard (soft)", "clip" to "Clip (none)"),
            settings.toneMapping,
        ) { v -> set { it.copy(toneMapping = v) } }
    }
    // ---- Network (mpv) ----
    Part("Network") {
        HarborHeading("Slow or unstable connection", "How much video mpv keeps ready ahead of where you are.")
        CheckList(
            listOf(
                Triple("small", "Small buffer", "Starts fastest; uses the least memory."),
                Triple("auto", "Normal", "Right for most connections."),
                Triple("large", "Build a bigger buffer", "Rides out a slow or unstable connection; uses more memory."),
            ),
            settings.bufferSize,
        ) { v -> set { it.copy(bufferSize = v) } }
        val loading = settings.loadingGroup
        var confirmParallel by remember { mutableStateOf(false) }
        ToggleRow("Load over several connections", "Loads a video over several connections at once, for sources that limit the speed of each one. Some services allow only a few.", loading.parallelConnections) { on ->
            if (on) confirmParallel = true else set { it.copy(loadingGroup = it.loadingGroup.copy(parallelConnections = false)) }
        }
        if (confirmParallel) androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmParallel = false },
            containerColor = HarborColors.Canvas,
            title = { Text("Turn on parallel connections?") },
            text = { Text("Some debrid services limit how many connections you can open at once. Too many can slow down or block your streams, and a service may restrict or suspend an account it thinks is used too heavily. Check your service's rules first. You can turn this off at any time.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                confirmParallel = false
                set { it.copy(loadingGroup = it.loadingGroup.copy(parallelConnections = true)) }
            }) { Text("Turn on") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmParallel = false }) { Text("Cancel") } },
        )
        if (loading.parallelConnections) {
            RowText("Connections", null)
            PillChoice(listOf(2 to "2", 3 to "3", 4 to "4"), loading.parallelConnectionCount) { n -> set { it.copy(loadingGroup = it.loadingGroup.copy(parallelConnectionCount = n)) } }
        }
        ToggleRow("Cache streams on disk", "Keeps loading far ahead of where you are, even while paused, and frees the space when you leave the player. Uses more mobile data.", loading.streamDiskCache) { on ->
            set { it.copy(loadingGroup = it.loadingGroup.copy(streamDiskCache = on)) }
        }
        if (loading.streamDiskCache) {
            RowText("Cache size limit", "Maximum disk space used for one video's cache, ahead and behind.")
            HarborSelect(listOf(0 to "Automatic", 2 to "2 GB", 5 to "5 GB", 10 to "10 GB", 20 to "20 GB", 50 to "50 GB"), loading.streamDiskCacheGb) { v ->
                set { it.copy(loadingGroup = it.loadingGroup.copy(streamDiskCacheGb = v)) }
            }
        }
    }
    // ---- mpv.conf ----
    Part("mpv.conf") {
        HarborHeading("Advanced mpv options (mpv.conf)", "One per line, as key=value. Applied when a video starts, after Harbor's own.")
        MpvOptionsField(settings.mpvExtraOptions) { v -> set { it.copy(mpvExtraOptions = v) } }
    }
    // ---- Shaders ----
    Part("Smart picture") { SmartPictureSettings(settings, set) }
    Part("Anime Shaders") {
        if (settings.smartPicture) Muted("Smart picture is on and picks the shaders. The choices here rest until you switch it off.")
        if (settings.engine == "media3") Muted("Anime4K needs the mpv engine.")
        if (settings.engine == "auto") Muted("Automatic uses mpv for titles with Anime4K or picture shaders applied.")
        HarborHeading("Anime4K upscaling", "Sharper lines and cleaner upscaling for anime. You can also switch it from the player's Anime4K button.")
        CheckList(listOf(Triple("", "Off", null)) + Anime4K.Mode.entries.map { Triple(it.name, it.label, null) }, prefs.anime4kMode) { mode ->
            repository.updatePlayerPrefs { it.copy(anime4kMode = mode) }
        }
        RowText("Quality", "HQ uses the heavier networks; Fast suits most phones.")
        PillChoice(listOf(false to "Fast", true to "HQ"), prefs.anime4kHq) { hq -> repository.updatePlayerPrefs { it.copy(anime4kHq = hq) } }
        ToggleRow("Run Anime4K on everything, not just anime", null, !settings.anime4kAnimeOnly) { v -> set { it.copy(anime4kAnimeOnly = !v) } }
        ToggleRow("Show Anime4K indicator", "A badge while it's on.", settings.anime4kIndicator) { v -> set { it.copy(anime4kIndicator = v) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartPictureChoices(options: List<Triple<String, String, String>>, selected: String, recommended: String, onPick: (String) -> Unit) {
    options.forEach { (id, title, description) ->
        CardRow({ onPick(id) }, vertical = 16.dp) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp)
                    if (id == recommended) Text("Recommended", color = HarborColors.Accent, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 0.72.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(HarborColors.Accent.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Text(description, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp)
            }
            val alpha by androidx.compose.animation.core.animateFloatAsState(if (id == selected) 1f else 0f,
                androidx.compose.animation.core.tween(150), label = "Smart picture selection")
            if (LocalSettingsCards.current) ChoiceMark(id == selected)
            else Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent.copy(alpha = alpha), modifier = Modifier.size(20.dp))
        }
    }
}

/** Mirrors PC shaders-panel/smart-picture-section.tsx. */
@Composable
private fun SmartPictureSettings(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var stepped by remember { mutableStateOf(app.harbor.android.player.SmartPicture.hasSteps(context)) }
    HarborHeading("Smart picture", "Harbor picks the shaders for each video by itself: one set for anime, one for films and series, matched to the video's resolution.")
    ToggleRow("Enable Smart picture", "Downloads the shader files it needs once. Your own Anime4K and shader choices rest while this is on.", settings.smartPicture) { on ->
        if (!busy) {
            error = null
            if (!on) set { it.copy(pictureGroup = it.pictureGroup.copy(smartPicture = false)) }
            else {
                busy = true
                scope.launch {
                    try {
                        app.harbor.android.player.SmartPicture.ensurePacks(context)
                        set { it.copy(pictureGroup = it.pictureGroup.copy(smartPicture = true)) }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "Download failed. Check your connection and try again." }
                    finally { busy = false }
                }
            }
        }
    }
    if (busy) Muted("Downloading the shader files...")
    error?.let { Text(it, color = HarborColors.Accent, fontSize = 14.sp) }
    if (settings.engine == "media3") Muted("Picture shaders need the mpv engine.")
    if (settings.smartPicture && (settings.mpvQuality == "performance" || app.harbor.android.perf.Perf.playerLowEnd))
        Muted("Resting: the mpv profile is set to Smooth on weak PCs.")
    if (settings.smartPicture) {
        SettingsLabel("Anime look")
        SmartPictureChoices(listOf(
            Triple("faithful", "Faithful", "Keeps the drawing as it is: a neural upscaler, a gentle restore and thinner lines."),
            Triple("stylized", "Stylized", "Hands anime to Anime4K, with the preset chosen under Anime Shaders. Sharper and more processed."),
        ), settings.smartPictureLook, "faithful") { v -> set { it.copy(pictureGroup = it.pictureGroup.copy(smartPictureLook = v)) } }
        SettingsLabel("Strength")
        SmartPictureChoices(listOf(
            Triple("light", "Light", "No neural upscaler. For laptops and older graphics cards."),
            Triple("balanced", "Balanced", "A lighter neural upscaler. Runs on most graphics cards."),
            Triple("max", "Maximum", "The full chain. Needs a strong graphics card."),
        ), settings.smartPictureStrength, "balanced") { v -> set { it.copy(pictureGroup = it.pictureGroup.copy(smartPictureStrength = v)) } }
        RowText("Automatic step-down", if (stepped) "Playback stuttered before, so Smart picture now runs lighter for that kind of video on this computer."
            else "If a video stutters, Smart picture runs lighter for that kind of video and remembers it.")
        HGhostButton(onClick = { app.harbor.android.player.SmartPicture.resetSteps(context); stepped = false }, enabled = stepped) { Text("Reset") }
        SettingsLabel("Finishing")
        ToggleRow("Sharpen", "Adaptive sharpening, tuned for each resolution.", settings.smartPictureSharpen) { v -> set { it.copy(pictureGroup = it.pictureGroup.copy(smartPictureSharpen = v)) } }
        ToggleRow("Thinner anime lines", "Makes line art finer after upscaling. Anime only, with the faithful look.", settings.smartPictureLineThinner) { v -> set { it.copy(pictureGroup = it.pictureGroup.copy(smartPictureLineThinner = v)) } }
    }
    Muted("The choices follow mpv-anime-build by Chinna95P, and its tuned shader files are used.")
    HGhostButton(onClick = { uri.openUri("https://github.com/Chinna95P/mpv-anime-build") }) { Text("Chinna95P/mpv-anime-build") }
}

private fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

@Composable
private fun MpvOptionsField(saved: String, onSave: (String) -> Unit) {
    var text by remember(saved) { mutableStateOf(saved) }
    HTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 4, label = { Text("deband=yes") })
    if (text != saved) HButton(onClick = { onSave(text.trim()) }) { Text("Save options") }
}

// ---------------- Languages ----------------

/** Harbor PC's display-language cards: the flag, the language in itself and in English, a greeting, a check. */
@Composable
private fun DisplayLanguageGrid(current: String, onPick: (String) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val columns = when { maxWidth >= 760.dp -> 3; maxWidth >= 480.dp -> 2; else -> 1 }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            app.harbor.android.i18n.UiLanguages.all.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { lang ->
                        val on = lang.code == current
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(if (on) HarborColors.Elevated else HarborColors.Surface)
                                .border(1.dp, if (on) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                                .clickable { onPick(lang.code) }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(lang.flag, fontSize = 20.sp)
                            Column(Modifier.weight(1f)) {
                                Text(lang.native, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(lang.name + if (lang.rtl) " · Right to left" else "", color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1)
                            }
                            Text(
                                lang.greeting, color = HarborColors.Ink, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated).padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                            if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun LanguageSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    // ---- App language ----
    Part("App language") {
        HarborHeading("Display language", "The language of Harbor's menus, buttons, and labels. Audio, subtitles, and title information have their own language settings.")
        DisplayLanguageGrid(settings.appLanguage) { v -> set { it.copy(appLanguage = v) } }
        // Each of these is its own choice: changing one leaves the others as they are.
        val languages = Languages.all.map { it.code to it.label }
        HarborHeading("Description language", "Story descriptions and episode synopses from TMDB, in this language. Titles and posters keep their own settings below (needs a TMDB key).")
        HarborSelect(
            listOf("" to if (settings.translateOverviews) "Same as the device" else "English (untranslated)") + languages,
            // An imported PC setting can carry a region ("en-US"), which the list does not.
            settings.metadataLanguage.let { chosen -> if (chosen.isEmpty()) chosen else Languages.of(chosen).code },
        ) { v -> set { it.copy(metadataLanguage = v, translateOverviews = true) } }
        HarborHeading("Title language", "The name shown for each title. Original title keeps the name it was first released under.")
        HarborSelect(
            listOf("" to "Same as the device", "original" to "Original title") + languages,
            if (settings.titleLanguage.isEmpty() && !settings.translateTitles) "original" else settings.titleLanguage,
        ) { v -> set { it.copy(titleLanguage = v, translateTitles = true) } }
        HarborHeading("Poster & logo language", "Which language the text on posters, backdrops and title logos is in.")
        HarborSelect(listOf("" to "Same as the device", "null" to "No text (textless)") + languages, settings.imageLanguage) { v -> set { it.copy(imageLanguage = v) } }
        HarborHeading("Region & language", "Your country, for what's in cinemas, release dates and where to watch.")
        HarborSelect(
            listOf("" to "Same as the device") + app.harbor.android.i18n.I18n.countries().map { (c, name) -> c to "${Lang("", "", "", c).flag}  $name" },
            settings.region,
        ) { v -> set { it.copy(region = v) } }
    }
    // ---- Audio languages ----
    Part("Audio languages") {
        HarborHeading("Audio languages", "When a release ships multiple audio tracks, Harbor selects the first match from this list.")
        ToggleRow("Prefer original audio first", "Follow the title's original language; anime falls back to Japanese when metadata is missing.", settings.audioLanguages.firstOrNull() == "original") { on ->
            set { it.copy(audioLanguages = if (on) listOf("original") + it.audioLanguages.filterNot { code -> code == "original" } else it.audioLanguages.filterNot { code -> code == "original" }) }
        }
        ToggleRow("Remember audio track for each title", "Your manual choice takes priority when you return, within this account and profile.", settings.rememberAudioTracks) { on -> set { it.copy(rememberAudioTracks = on) } }
        LanguageOrder(settings.audioLanguages) { v -> set { it.copy(audioLanguages = v) } }
        HarborHeading("Skip these tracks", "Applies to both audio and subtitle tracks. You can still pick a skipped track by hand in the player.")
        IconHeading(Icons.Outlined.Block, "Never auto-select tracks containing", "Tracks whose name contains one of these words are skipped.")
        WordList(settings.skipTrackWords, "Type a word and press Enter") { v -> set { it.copy(skipTrackWords = v) } }
    }
    // ---- Discovery languages ----
    Part("Discovery languages") {
        HarborHeading("Home catalogs", "Only show titles in these original languages on the Home rows. Leave all off to show everything.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Icon(Icons.Outlined.Language, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            Text(
                if (settings.homeLanguages.isEmpty()) "No filter. Home shows every language."
                else "Home shows ${settings.homeLanguages.joinToString(", ") { Languages.of(it).name }}.",
                color = HarborColors.InkMuted,
                fontSize = 15.5.sp,
            )
        }
        LanguageTiles(Languages.home, settings.homeLanguages.toSet()) { code ->
            set { s -> s.copy(homeLanguages = if (code in s.homeLanguages) s.homeLanguages - code else s.homeLanguages + code) }
        }
        ToggleRow(
            "Favour titles from where you are",
            "Nudge the Home rows toward your region and languages so local releases surface instead of the same worldwide list. Turn it off to see the unweighted picks.",
            settings.favourRegion,
        ) { v -> set { it.copy(favourRegion = v) } }
        HarborHeading("Stream ranking", "Sources in these languages sort to the top of the picker.")
        LanguageOrder(settings.streamLanguages.mapNotNull { Languages.byName(it)?.code }) { codes -> set { it.copy(streamLanguages = codes.map { c -> Languages.of(c).name }) } }
        ToggleRow("Only show streams in my languages", "Hide sources that name a language and none of yours. Sources that name no language stay.", settings.requireStreamLanguage) { v -> set { it.copy(requireStreamLanguage = v) } }
    }
}

@Composable
private fun SubtitlesSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val prefs by repository.playerPrefs.collectAsState()
    val keys by repository.providerKeys.collectAsState()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    // ---- Subtitle languages ----
    Part("Subtitle languages") {
        HarborHeading("Subtitle languages", "Harbor looks for subtitles in this order. Put your preferred language first.")
        val order = (listOf(prefs.subLanguage) + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinct()
        LanguageOrder(order) { v ->
            repository.updatePlayerPrefs { it.copy(subLanguage = v.firstOrNull().orEmpty()) }
            set { it.copy(subtitleFallbacks = v.drop(1)) }
        }
        HarborHeading("Dual subtitles", "Show two subtitle languages at once. Useful for learning a language or watching together.")
        IconHeading(Icons.Outlined.Translate, "Second subtitle language", "Shown at the same time as your main subtitle (mpv).")
        HarborSelect(listOf("" to "Off") + Languages.all.map { it.code to it.label }, settings.secondarySubLanguage) { v -> set { it.copy(secondarySubLanguage = v) } }
        if (settings.secondarySubLanguage.isNotEmpty()) {
            IconHeading(Icons.Outlined.FormatSize, "Second line size", "How big the second subtitle is next to the first.")
            TickSlider(settings.secondSubScale, listOf(0.6f, 0.7f, 0.8f, 0.85f, 0.9f, 1f), { "${(it * 100).toInt()}%" }, 0.85f) { v -> set { it.copy(secondSubScale = v) } }
        }
        HarborHeading("Choosing a track", "Which subtitle Harbor lands on when more than one is available.")
        ToggleRow("Prefer embedded subtitles", "Keep the subtitle track included in the video file instead of switching to a downloaded one.", settings.preferEmbeddedSubs) { v -> set { it.copy(preferEmbeddedSubs = v) } }
        ToggleRow(
            "Forced subs with native audio",
            "When the audio already matches your subtitle language, pick a forced track (foreign dialogue and signs only) instead of full subtitles. If the file has no forced track, subtitles stay off.",
            settings.forcedSubsNativeAudio,
        ) { v -> set { it.copy(forcedSubsNativeAudio = v) } }
        ToggleRow("Start with subtitles off", "Whether subtitles are showing the moment a video starts. Turn them on yourself in the player.", settings.subtitlesOffByDefault) { v -> set { it.copy(subtitlesOffByDefault = v) } }
        ToggleRow("Choose subtitles before playback", "Opens the subtitle menu when a video starts, so you pick before watching.", settings.chooseSubsBeforePlayback) { v -> set { it.copy(chooseSubsBeforePlayback = v) } }
        ToggleRow("Upgrade subtitles when better ones load", "If no subtitle matched at first, switch to one in your language when the sources answer.", settings.upgradeSubtitles) { v -> set { it.copy(upgradeSubtitles = v) } }
        ToggleRow("Hide sound effects and speaker names", "Skip hearing-impaired (SDH) tracks when picking automatically.", settings.hideSdh) { v -> set { it.copy(hideSdh = v) } }
        ToggleRow("Subtitle indicator dot", "A dot on the subtitles button while subtitles are on.", settings.subIndicatorDot) { v -> set { it.copy(subIndicatorDot = v) } }
    }
    // ---- Subtitle sources ----
    Part("Subtitle sources") {
        // Laid out as Harbor PC's Subtitle sources (sub-sources-panel.tsx): three groups, real logos,
        // each key nested under its switch, then the shared language order.
        HarborHeading("Subtitle sources", "Choose where Harbor searches for subtitles. Results from enabled sources appear together, with duplicates removed.")
        fun saveKey(name: String, value: String?) { scope.launch { repository.setProviderKey(name, value) } }
        val open = LocalOpenSection.current
        SettingsLabel("Built into Harbor", Modifier.padding(top = 8.dp))
        ProviderKeyBlock(
            "O", Color(0xFF7CC0F0), "OpenSubtitles", "Harbor's built-in OpenSubtitles.com search, with your own key (downloads count against its daily limit).",
            settings.openSubtitlesEnabled, { v -> set { it.copy(openSubtitlesEnabled = v) } },
            "OpenSubtitles API key", keys[ProviderKey.OPENSUBTITLES], { saveKey(ProviderKey.OPENSUBTITLES, it) },
            "Create a consumer on OpenSubtitles.com to get one.", "Get a free key at opensubtitles.com", logoAsset = "opensubtitles.png",
        ) { uri.openUri("https://www.opensubtitles.com/en/consumers") }
        ProviderKeyBlock(
            "W", Color(0xFFB794F4), "Wyzie", "A fast community subtitle index for extra coverage on newer or niche releases. Needs a free key.",
            settings.wyzieEnabled, { v -> set { it.copy(wyzieEnabled = v) } },
            "Wyzie API key", keys[ProviderKey.WYZIE], { saveKey(ProviderKey.WYZIE, it) },
            "Wyzie answers only with a key.", "Claim a free key at wyzie.io", logoAsset = "wyzie.png",
        ) { uri.openUri("https://store.wyzie.io/redeem") }

        SettingsLabel("From your addons", Modifier.padding(top = 12.dp))
        val addons by repository.addons.collectAsState()
        val subAddons = addons.filter { a -> listOf("movie", "series").any { a.manifest.supports("subtitles", it) } }
        LeadingToggle(
            { Icon(painterResource(R.drawable.set_puzzle), null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) },
            "Subtitle addons",
            if (subAddons.isEmpty()) "No subtitle addons installed yet." else I18n.tr("{count} installed. Their results are merged in with everything else.").replace("{count}", subAddons.size.toString()),
            settings.subtitleAddons,
        ) { v -> set { it.copy(subtitleAddons = v) } }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp).clip(RoundedCornerShape(10.dp)).clickable { open(Section.Services) }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.set_package), null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
            RowText(
                "Installed addons",
                subAddons.joinToString(" · ") { it.manifest.name.trim().ifEmpty { it.transportUrl } }
                    .ifEmpty { "None yet. This opens Streaming services, where subtitle addons are installed." },
                Modifier.weight(1f).padding(horizontal = 14.dp),
            )
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }

        SettingsLabel("Needs an API key", Modifier.padding(top = 12.dp))
        ProviderKeyBlock(
            "S", Color(0xFFF5C518), "SUBDL", "Search SUBDL for subtitles in multiple languages. Requires an API key.",
            settings.subdlEnabled, { v -> set { it.copy(subdlEnabled = v) } },
            "SUBDL API key", keys[ProviderKey.SUBDL], { saveKey(ProviderKey.SUBDL, it) },
            "SUBDL returns nothing until a key is saved here.", "Get a free key at subdl.com", logoAsset = "subdl.png",
        ) { uri.openUri("https://subdl.com/panel/api") }
        ProviderKeyBlock(
            "≡", Color(0xFF8BD5D0), "Subsource", "Search the Subsource community database. Requires an API key.",
            settings.subsourceEnabled, { v -> set { it.copy(subsourceEnabled = v) } },
            "Subsource API key", keys[ProviderKey.SUBSOURCE], { saveKey(ProviderKey.SUBSOURCE, it) },
            "Subsource returns nothing until a key is saved here.", "Get your key at subsource.net", logoAsset = "subsource.png",
        ) { uri.openUri("https://subsource.net/api-docs") }

        HarborHeading("Preferred languages", "All subtitle sources use the same preferred language order.")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { open(Section.SubtitleLanguages) }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(androidx.compose.material.icons.Icons.Outlined.Translate, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
            RowText("Subtitle language order", "Pick which languages Harbor looks for first, and which ones it falls back to.", Modifier.weight(1f).padding(horizontal = 14.dp))
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
    }
    // ---- Subtitle timing ----
    Part("Subtitle timing") {
        HarborHeading("Subtitle timing", "Nudge a subtitle earlier or later from the player's subtitle menu (Sync Offset).")
        ToggleRow("Show subtitle sync indicator", "Puts the current offset on screen while you nudge subtitle timing, so you can see how far you have shifted them.", settings.subSyncIndicator) { v -> set { it.copy(subSyncIndicator = v) } }
        SubtitleAutoSyncSettings(repository)
    }
    // ---- Subtitle style ----
    Part("Subtitle style") {
        HarborHeading("Subtitle style", "Adjust the text and background. The preview shows your changes as you make them.")
        SubtitlePreview(prefs, settings)
        SettingsLabel("Background")
        CheckList(
            listOf(
                Triple("shadow", "Drop shadow", "Soft halo around the text. Cleanest on most content."),
                Triple("outline", "Outline", "Hard stroke around each letter. High contrast."),
                Triple("box", "Black bar", "Rounded background panel behind the text. Most readable."),
            ),
            prefs.subBackground,
        ) { v -> repository.updatePlayerPrefs { it.copy(subBackground = v) } }
        when (prefs.subBackground) {
            "outline" -> {
                RowText("Outline thickness", "How heavy the stroke around each letter is.")
                TickSlider(settings.subOutlineSize, (0..10).map { it.toFloat() }, { "${it.toInt()}px" }, 2f) { v -> set { it.copy(subOutlineSize = v) } }
            }
            "box" -> {
                RowText("Box color", "The panel behind the text.")
                ColorSwatches(SWATCHES, settings.subBoxColor, 0xFF000000) { c -> set { it.copy(subBoxColor = c) } }
                RowText("Background opacity", "How solid the panel is.")
                TickSlider(settings.subBoxOpacity, listOf(0.2f, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1f), { "${(it * 100).toInt()}%" }, 0.6f) { v -> set { it.copy(subBoxOpacity = v) } }
            }
        }
        SettingsLabel("Text")
        RowText("Size", "How large subtitles are drawn on the video, at any screen size.")
        // Harbor's size is the font's px (32 is the default), the same number the player's style bar shows.
        TickSlider(
            prefs.subScale,
            listOf(16, 20, 24, 28, 32, 36, 40, 44, 48, 56, 64, 72, 80, 96, 120).map { it / 32f },
            { "${kotlin.math.round(it * 32).toInt()}px" },
            1f,
        ) { v -> repository.updatePlayerPrefs { it.copy(subScale = v) } }
        ToggleRow("Bold text", "Renders subtitles in a heavier weight. Turn off to use your font's normal weight.", settings.subBold) { v -> set { it.copy(subBold = v) } }
        RowText("Text color", "The colour of the letters.")
        ColorSwatches(SWATCHES, prefs.subColor, 0xFFFFFFFF) { c -> repository.updatePlayerPrefs { it.copy(subColor = c) } }
        RowText("Opacity", "How see-through the letters are.")
        TickSlider(settings.subOpacity, listOf(0.4f, 0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1f), { "${(it * 100).toInt()}%" }, 1f) { v -> set { it.copy(subOpacity = v) } }
        RowText("Outline color", "The stroke or halo drawn behind the letters.")
        ColorSwatches(SWATCHES, settings.subOutlineColor, 0xFF000000) { c -> set { it.copy(subOutlineColor = c) } }
        SettingsLabel("Font")
        Text("The typeface subtitles are drawn in.", color = HarborColors.InkMuted, fontSize = 15.sp)
        TileChoices(
            listOf("inter" to "Inter", "system" to "System", "condensed" to "Condensed", "serif" to "Serif", "mono" to "Mono", "arabic" to "Arabic") +
                settings.customFonts.map { "file:$it" to java.io.File(it).nameWithoutExtension },
            settings.subFont,
            fontFor = { app.harbor.android.player.subFontFamily(it) },
        ) { v -> set { it.copy(subFont = v) } }
        FontUploadButton { path -> set { it.copy(customFonts = (it.customFonts + path).distinct(), subFont = "file:$path") } }
        SettingsLabel("Styled (ASS) subtitles")
        CheckList(listOf(
            Triple("keep", "Keep the file's look", "Preserve styled subtitles as authored."),
            Triple("force", "Use my style", "Apply your subtitle appearance (mpv).")),
            if (settings.assOverride == "force") "force" else "keep",
        ) { v -> set { it.copy(assOverride = if (v == "force") "force" else "no") } }
        if (settings.assOverride != "force") ToggleRow("Match my size", "Keep the file's style at your preferred size.", settings.assOverride == "scale") { on -> set { it.copy(assOverride = if (on) "scale" else "no") } }
        var advancedAss by remember { mutableStateOf(settings.assOverride == "font" || settings.assStripStyles) }
        HGhostButton(onClick = { advancedAss = !advancedAss }) { Text(if (advancedAss) "Hide advanced subtitle options" else "Advanced subtitle options") }
        if (advancedAss) {
            if (settings.assOverride != "force") ToggleRow("Change font only", "Keep the original colours, size and placement (mpv).", settings.assOverride == "font") { on -> set { it.copy(assOverride = if (on) "font" else "no") } }
            if (settings.assOverride == "force") ToggleRow("Remove hardcoded styling", "Also strips inline formatting. Can change signs and karaoke (mpv).", settings.assStripStyles) { on -> set { it.copy(assStripStyles = on) } }
        }
        SettingsLabel("Position")
        PositionGrid(app.harbor.android.player.subPlace(settings)) { v -> set { it.copy(subPosition = v, subAlignX = "center") } }
        if (settings.subPosition.startsWith("bottom")) {
            RowText("Distance from bottom", "How far above the bottom edge subtitles sit.")
            TickSlider(prefs.subBottom, listOf(0.02f, 0.04f, 0.06f, 0.08f, 0.1f, 0.12f, 0.15f, 0.2f, 0.25f, 0.3f), { "${(it * 100).toInt()}%" }, 0.08f) { v ->
                repository.updatePlayerPrefs { it.copy(subBottom = v) }
            }
        }
        ToggleRow("Show subtitles in Picture-in-Picture", "Keep subtitles on while the video plays in a small window.", settings.subsInPip) { v -> set { it.copy(subsInPip = v) } }
        ToggleRow(
            "Move subtitles above player controls",
            "Lifts subtitles while the player controls are showing so the controls never cover them. Subtitles you have already placed higher stay where they are.",
            prefs.liftsSubtitles,
        ) { v -> repository.updatePlayerPrefs { it.copy(subRise = v) } }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HGhostButton(onClick = {
                repository.updatePlayerPrefs { it.copy(subScale = 1f, subColor = 0xFFFFFFFF, subBackground = "shadow", subBottom = 0.08f) }
                set {
                    it.copy(
                        subBold = false, subBoxOpacity = 0.6f, subAlignX = "center", assOverride = "no", subOutlineColor = 0xFF000000,
                        subOutlineSize = 2f, subFont = "inter", subPosition = "bottom", subOpacity = 1f, subBoxColor = 0xFF000000,
                    )
                }
            }) { Text("Reset subtitle style") }
            Text("Puts every subtitle option back to the Harbor default.", color = HarborColors.InkSubtle, fontSize = 14.sp)
        }
    }
}

private val SWATCHES = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF5AC8FA, 0xFF007AFF, 0xFFAF52DE, 0xFFFF2D92)

/** Harbor's subtitle preview: a film still with the sample line in your style. */
@Composable
private fun SubtitlePreview(prefs: app.harbor.android.data.PlayerPrefs, settings: AppSettings) {
    Box(
        Modifier.fillMaxWidth().widthIn(max = 640.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3B2F2A), Color(0xFF1B1A1E), Color(0xFF4A3426)))),
    ) {
        coil.compose.AsyncImage(
            "https://images.metahub.space/background/medium/tt0068646/img",
            null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        val align = when {
            settings.subPosition.startsWith("top") -> Alignment.TopCenter
            settings.subPosition in setOf("left", "center", "right") -> Alignment.Center
            else -> Alignment.BottomCenter
        }
        Box(Modifier.align(align).fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            app.harbor.android.player.SubtitleText(I18n.tr("This is how your\nsubtitles will look."), prefs, settings, Modifier.align(
                when (app.harbor.android.player.subHorizontal(settings)) { "left" -> androidx.compose.ui.AbsoluteAlignment.CenterLeft; "right" -> androidx.compose.ui.AbsoluteAlignment.CenterRight; else -> Alignment.Center },
            ))
        }
    }
}

// ---------------- Sources & library ----------------

@Composable
private fun StreamingSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, onOpenAddons: () -> Unit) {
    val addons by repository.addons.collectAsState()
    // ---- Services ----
    Part("Services") {
        // Harbor's Streaming services page: debrid keys, Usenet, then the streaming catalogs.
        DebridServices(repository)
        UsenetBlock(repository)
        val tmdb by repository.tmdbKey.collectAsState()
        StreamingCatalogs(settings, tmdb != null, set)
        HarborHeading("Addons", "${addons.size} installed: ${addons.joinToString(", ") { it.manifest.name }}")
        HButton(onClick = onOpenAddons) { Text("Manage addons") }
    }
    // ---- Home servers ----
    Part("Home servers") {
        if (LocalSettingsCards.current) HarborHeading(
            "Home servers",
            "Connect Jellyfin, Emby, and Plex libraries on this device. Each server keeps its own refresh schedule, and cached titles stay available while a server is offline.",
        )
        HomeServersSettingsSection(repository)
    }
    // ---- Filters ----
    Part("Filters") {
        HarborHeading("Stream safety filter", "Hides fake and low-quality sources before you see them.")
        CheckList(
            listOf(
                Triple("off", "Off", "Every source your addons return."),
                Triple("balanced", "Balanced", "Hides CAM and telesync rips."),
                Triple("strict", "Strict", "Also hides tiny files, which are usually fakes."),
            ),
            settings.safetyFilter,
        ) { v -> set { it.copy(safetyFilter = v) } }
        val open = LocalOpenSection.current
        LinkRow("Torrent (P2P) sources", "Turn torrents on or off in P2P engine.") { open(Section.TorrentEngine) }
        HarborHeading("Addon wait time", "How long to wait for a slow addon before showing the rest.")
        PillChoice(listOf(10 to "10 s", 20 to "20 s", 30 to "30 s", 60 to "60 s"), settings.addonTimeoutSec) { v -> set { it.copy(addonTimeoutSec = v) } }
    }
    // ---- Sorting ----
    Part("Sorting") {
        HarborHeading(
            "Result order",
            "Harbor ranking puts the best-scoring sources first. Addon order keeps each addon's results in the order it returned them, like the Stremio and Vidi apps. File size and seeder orders compare sources across addons; unknown values stay last.",
        )
        CheckList(
            listOf(
                Triple("harbor", "Harbor ranking", "Harbor parses and scores every source and surfaces the best quality first."),
                Triple("addon", "Addon order", "Default. Show each addon's results in the order it returned them, grouped by your addon list. Matches the Stremio and Vidi apps."),
                Triple("size-desc", "Largest first", "Order sources across addons by file size, largest first. Unknown sizes stay last."),
                Triple("size-asc", "Smallest first", "Order sources across addons by file size, smallest first. Unknown sizes stay last."),
                Triple("seeders-desc", "Most seeders", "Order sources across addons by torrent seeders. Unknown counts stay last."),
            ),
            settings.streamSort,
        ) { v -> set { it.copy(streamSort = v) } }
        StreamPriority(repository, settings.streamSort)
        HarborHeading(
            "Aggregator addons",
            "Using AIOStreams or another aggregator addon? Its own sorting and filtering happen inside the addon before Harbor ever sees the results, then Harbor applies the stream filter and result order above on top. If results look thinner than expected, keep one side permissive: either relax the addon's internal filters or set Harbor's stream filter to Balanced or Off.",
        )
        Muted("Stream languages that rank higher are set under Languages › Discovery languages.")
    }
    // ---- Picker ----
    Part("Picker") {
        HarborHeading("Picker layout", "Condensed opens on the best source, with the other qualities and every source below it. Stremio is a flat list grouped by addon, no scoring.")
        PickerLayoutSetting(settings.pickerLayout) { v -> set { it.copy(pickerLayout = v) } }
        HarborHeading("Source mode", null)
        RowText(
            "Prefer these sources",
            "Both shows direct, debrid, and peer-to-peer results together. Direct/debrid keeps P2P results out of the way unless nothing else is available. P2P puts them first.",
        )
        PillChoice(listOf("Both" to "Both", "Direct" to "Direct/debrid", "P2P" to "P2P"), settings.defaultSourceMode) { v -> set { it.copy(defaultSourceMode = v) } }
        HarborHeading("Picker details", null)
        ToggleRow(
            "Move Refresh next to Back",
            "Groups Refresh beside Back at the start of the picker header. Off keeps it at the far end, across from Back.",
            settings.pickerRefreshNextToBack,
        ) { v -> set { it.copy(pickerRefreshNextToBack = v) } }
        ToggleRow("Show release name", "Show release filenames in the picker.", settings.showFilename) { v -> set { it.copy(showFilename = v) } }
        ToggleRow("Show full source descriptions", "Show complete addon descriptions on TV and in the player's source list. Phones and tablets show a few lines, with Show more.", settings.pickerFullDescription) { v -> set { it.copy(pickerFullDescription = v) } }
    }
}

@Composable
private fun StreamFiltersSection(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val filter = settings.streamFilter
    fun update(change: (StreamFilter) -> StreamFilter) = set { it.copy(streamFilter = change(it.streamFilter)) }
    HarborHeading("Stream filter", "Only sources that match show up. Nothing picked in a row means any.")
    RowText("Resolution filter", null)
    MultiChipRow(listOf(2160 to "4K", 1080 to "1080p", 720 to "720p", 480 to "SD"), filter.resolutions) { v -> update { it.copy(resolutions = v.toSet()) } }
    RowText("Source filter", null)
    MultiChipRow(listOf("remux" to "Remux", "bluray" to "Blu-ray", "web" to "WEB"), filter.sources) { v -> update { it.copy(sources = v.toSet()) } }
    RowText("Codec filter", null)
    MultiChipRow(listOf("hevc" to "HEVC", "av1" to "AV1", "h264" to "H.264"), filter.codecs) { v -> update { it.copy(codecs = v.toSet()) } }
    ToggleRow("HDR only", null, filter.requireHdr) { v -> update { it.copy(requireHdr = v) } }
    ToggleRow("Cached only", "Hides torrents your debrid service doesn't already have.", filter.cachedOnly) { v -> update { it.copy(cachedOnly = v) } }
    RowText("Max size (GB)", null)
    PillChoice(listOf(0 to "Any", 2 to "2", 5 to "5", 10 to "10", 20 to "20", 40 to "40"), filter.maxSizeGb) { v -> update { it.copy(maxSizeGb = v) } }
    if (filter.active) HGhostButton(onClick = { update { StreamFilter() } }) { Text("Use no stream filter") }
}

@Composable
private fun LibrarySection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    // ---- Home ----
    Part("Home") {
        HarborHeading("Home hero", "The featured banner at the top of Home.")
        ToggleRow("Rotate the featured title", "Moves to the next featured title every few seconds.", settings.heroAutoRotate) { v -> set { it.copy(heroAutoRotate = v) } }
        HarborHeading("Rows", "What Home's rows show.")
        ToggleRow("Top 10 ribbon", "The Top 10 Today row with big numbers.", settings.showTop10) { v -> set { it.copy(showTop10 = v) } }
        ToggleRow("New Episodes row", "The last two weeks of episodes from the shows you follow.", settings.newEpisodesRow) { v -> set { it.copy(newEpisodesRow = v) } }
        ToggleRow("Hide unreleased titles", null, settings.hideUnreleased) { v -> set { it.copy(hideUnreleased = v) } }
        ToggleRow("Hide watched titles in catalogs", "Films you have finished drop out of the rows.", settings.hideWatched) { v -> set { it.copy(hideWatched = v) } }
        if (!app.harbor.android.perf.Perf.isTv) {
            val open = LocalOpenSection.current
            LinkRow("Customize pages", "Move or hide the rows and the banner on Home, Movies, Shows and Anime.") { open(Section.PageRows) }
        }
        HarborHeading("Content filters", "What Harbor keeps out of its pages.")
        AdultContentRow(settings, set)
    }
    // ---- Continue watching ----
    Part("Continue watching") {
        // Harbor PC's Continue Watching settings (library-panel/home-tab.tsx).
        HarborHeading("Continue watching", "What happens to a show's card when you finish an episode.")
        ToggleRow("Move to the next episode", "When you finish an episode, the Continue Watching card moves on to the next episode instead of sitting at 0 minutes left.", settings.cwAdvanceNext) { v -> set { it.copy(cwAdvanceNext = v) } }
        ToggleRow("Remove shows once you're caught up", "On by default: once you've watched every episode that has aired, the show leaves Continue Watching and returns when a new episode drops. Turn it off to keep caught-up shows on the row.", settings.cwHideCaughtUp) { v -> set { it.copy(cwHideCaughtUp = v) } }
        RowText("When the latest episode ends", "Hide until the next episode airs, or keep showing a countdown to when it drops.")
        CheckList(
            listOf(Triple("hide", "Hide", "The card comes back when the next episode is out."), Triple("timer", "Timer", "A countdown to the next episode's release.")),
            settings.cwEnd,
        ) { v -> set { it.copy(cwEnd = v) } }
        ToggleRow("Episode pictures on cards", "The picture of the episode you're on, instead of the show's. Up next cards keep the show's picture, so nothing is spoiled.", settings.cwPreferEpisodeStill) { v -> set { it.copy(homeGroup = it.homeGroup.copy(cwPreferEpisodeStill = v)) } }
        ToggleRow("Trakt in Continue Watching", "Adds what you're watching elsewhere, from Trakt.", settings.traktInContinueWatching) { v -> set { it.copy(traktInContinueWatching = v) } }
        val plugins by app.harbor.android.data.plugins.Plugins.state.collectAsState()
        if (plugins.installed.isNotEmpty()) ToggleRow("Plugins in Continue Watching", "Home's Continue Watching row shows what you're watching from plugins too. They are always on the Plugins page.", plugins.prefs.continueOnHome) { v -> app.harbor.android.data.plugins.Plugins.setPrefs { it.copy(continueOnHome = v) } }
        ToggleRow(
            "Also clear provider playback progress",
            "When you dismiss a Continue Watching card, also delete its saved playback position from every connected provider. Watch history, ratings, and watchlist statuses are unchanged.",
            settings.cwClearProviderProgress,
        ) { v -> set { it.copy(cwClearProviderProgress = v) } }
    }
    // ---- Cards ----
    Part("Cards") {
        HarborHeading("On the poster", "What a poster card shows.")
        ToggleRow("Ratings on posters", "The scores in the corner of each poster.", settings.showRatingBadge) { v -> set { it.copy(showRatingBadge = v) } }
        ToggleRow("“In cinemas” and “New” labels", "Marks movies now in theaters, and titles from this year.", settings.showCardBadges) { v -> set { it.copy(showCardBadges = v, awardOnCards = it.awardOnCards ?: it.showCardBadges) } }
        ToggleRow("Award label on posters", "The top award a title won, such as OSCAR or 4 EMMYS (from Wikidata).", settings.awardOnCards ?: settings.showCardBadges) { v -> set { it.copy(awardOnCards = v) } }
        ToggleRow("Show DUB badge on anime cards", "Anime with an English dub airing now (from AniSchedule).", settings.showDubBadge) { v -> set { it.copy(showDubBadge = v) } }
        ToggleRow("Watched badge", "A check on the posters of titles you have watched.", settings.watchedBadge) { v -> set { it.copy(watchedBadge = v) } }
        ToggleRow("Watchlist bookmark", "A bookmark on the posters of titles in your list.", settings.watchlistBookmark) { v -> set { it.copy(watchlistBookmark = v) } }
        ToggleRow("Hide titles under posters", "Cleaner grid when your poster service already prints the title on the artwork.", settings.hidePosterTitles) { v -> set { it.copy(hidePosterTitles = v) } }
        HarborHeading("Scores", "Which scores a poster shows (at most three on phones and tablets, as on PC).")
        ToggleRow("Shrink ratings when there are several", "Shrink the score strip when several ratings are enabled.", settings.tvScaleScoreBadges) { v -> set { it.copy(tvScaleScoreBadges = v) } }
        MultiChipRow(app.harbor.android.data.TvScores.sources, settings.tvScoreSources) { v -> set { it.copy(tvScoreSources = v.toSet()) } }
    }
    // ---- Detail pages ----
    Part("Detail pages") {
        HarborHeading("Show pages", "How a show or movie page behaves when you open it.")
        ToggleRow("Show full descriptions", "Opens with the whole synopsis instead of the first lines.", settings.fullDescriptions) { v -> set { it.copy(fullDescriptions = v) } }
        ToggleRow("Remember your place on show pages", "Reopens a show on the season you last looked at.", settings.rememberSeason) { v -> set { it.copy(rememberSeason = v) } }
        ToggleRow("Show Letterboxd reviews on movie pages", "Letterboxd's average and its popular reviews, under the film's details.", settings.showLetterboxdDetail) { v -> set { it.copy(showLetterboxdDetail = v) } }
        HarborHeading("Episode numbering", "How episodes are numbered on show pages, from TVDB (needs your TVDB key). Playback, watched marks and trackers keep the aired episodes.")
        HarborSelect(listOf("aired" to "Aired", "official" to "Official", "dvd" to "DVD", "absolute" to "Absolute", "alternate" to "Alternate"), settings.tvdbSeasonType) { v -> set { it.copy(tvdbSeasonType = v) } }
        ToggleRow(
            "Season explorer",
            "Shows a season shelf with posters, names, and synopses above the episode list. Anime uses Harbor's TVDB service without a key. Regular shows use your TVDB key when set, otherwise their TMDB metadata. Turn this off to hide the shelf and stop its metadata requests.",
            settings.tvdbSeasonExplorer,
        ) { v -> set { it.copy(tvdbSeasonExplorer = v) } }
        ToggleRow("Use free IMDb data without a TMDB key", "Cast photos, networks and air dates from TVMaze and imdbapi.dev when there is no TMDB key.", settings.keylessDetails) { v -> set { it.copy(keylessDetails = v) } }
        HarborHeading("Spoilers (blur)", "Keep unwatched episode details hidden.")
        ToggleRow("Blur spoilers", "Hides spoiler-prone episode details until you have watched them.", settings.hideSpoilers) { v -> set { it.copy(hideSpoilers = v) } }
        if (settings.hideSpoilers) {
            ToggleRow("Blur thumbnails", null, settings.spoilerThumbnails) { v -> set { it.copy(spoilerThumbnails = v) } }
            ToggleRow("Blur titles", null, settings.spoilerTitles) { v -> set { it.copy(spoilerTitles = v) } }
            ToggleRow("Blur descriptions", null, settings.spoilerDescriptions) { v -> set { it.copy(spoilerDescriptions = v) } }
        }
        HarborHeading("Episode cards", "What an episode shows on a title page.")
        ToggleRow("Show IMDb rating on episodes", "Add your free OMDb key for real IMDb scores; without it, ratings come from TMDB or Cinemeta.", settings.showEpisodeRating) { v -> set { it.copy(showEpisodeRating = v) } }
        ToggleRow("Show episode description", null, settings.showEpisodeDescription) { v -> set { it.copy(showEpisodeDescription = v) } }
        RowText("Episode order", null)
        PillChoice(listOf(false to "Oldest first", true to "Newest first"), settings.episodesNewestFirst) { v -> set { it.copy(episodesNewestFirst = v) } }
        RowText("Episode card size", "Bigger cards show larger artwork.")
        PillChoice(listOf(0 to "Default", 1 to "Large", 2 to "Extra large"), settings.episodeCardSize) { v -> set { it.copy(episodeCardSize = v) } }
    }
    // ---- Library ----
    Part("Library") {
        val trackers by repository.trackers.collectAsState()
        val pmdb by repository.accounts.pmdb.collectAsState()
        ToggleRow("Library shows only saved titles", "Turn this off to also see what Stremio added by itself when you pressed play. The Watchlist tab always shows only what you saved.", settings.libraryBookmarkedOnly) { v -> set { it.copy(homeGroup = it.homeGroup.copy(libraryBookmarkedOnly = v)) } }
        HarborHeading("Show tabs", null)
        app.harbor.android.data.LibraryTabs.available(trackers, settings, pmdb != null).forEach { (id, label) ->
            ToggleRow(app.harbor.android.i18n.I18n.sense(label, "watched"), null, id !in settings.libraryHiddenTabs) { shown ->
                set { it.copy(libraryHiddenTabs = if (shown) it.libraryHiddenTabs - id else it.libraryHiddenTabs + id) }
            }
        }
    }
    // ---- Downloads ----
    Part("Downloads") {
        HarborHeading("Downloads", "Files you saved for offline play.")
        ToggleRow("Play the downloaded file when there is one", "Use a saved file before looking for online sources, including queue and next-episode playback.", settings.preferOfflineDownloads) { on -> set { it.copy(preferOfflineDownloads = on) } }
        ToggleRow("Automatically download the next episode", "While watching, prepare the next episode using your current source preferences. Uses storage and your connection.", settings.autoDownloadNext) { on -> set { it.copy(autoDownloadNext = on) } }
        ToggleRow("Delete after I finish watching", "Frees the space once a downloaded movie or episode is watched.", settings.deleteAfterWatching) { v -> set { it.copy(deleteAfterWatching = v) } }
    }
    // ---- Anime ----
    Part("Anime") {
        HarborHeading("Anime", "Where anime shows, and how its streams are found.")
        // Phones and tablets turn the whole section off under Appearance, Customize navigation.
        if (app.harbor.android.perf.Perf.isTv) ToggleRow("Hide anime", "Removes the Anime view and anime rows.", settings.hideAnime) { v -> set { it.copy(hideAnime = v) } }
        ToggleRow("Keep anime in the Anime room only", "Anime stays in the Anime view, out of Home, Movies and Shows.", settings.animeRoomOnly) { v -> set { it.copy(animeRoomOnly = v) } }
        ToggleRow(
            "Prefer IMDb IDs for anime",
            "Use IMDb IDs for anime stream searches when a verified mapping is available. Otherwise, use the usual anime IDs.",
            settings.animePreferImdbStreams,
        ) { v -> set { it.copy(animePreferImdbStreams = v) } }
        AnimeIdentityRows(settings, set)
    }
}

/** A metadata source, as a row in Harbor's Metadata providers list. */
private class Provider(
    val name: String,
    val badge: String?,
    val body: String,
    val current: String?,
    val label: String,
    val link: String,
    /** Its picture in assets/metadata-logos, or null for the poster service's own mark. */
    val logo: String?,
    val save: suspend (String?) -> Unit,
)

@Composable
private fun ProviderLogo(logo: String?) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
        if (logo == null) Icon(painterResource(R.drawable.set_poster_service), null, tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
        else coil.compose.AsyncImage("file:///android_asset/metadata-logos/$logo", null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)))
    }
}

/**
 * Harbor's Metadata providers (library-panel/providers-tab.tsx): each provider with what it
 * adds, Saved or Not set, and Manage or Add key, which opens the key field under it.
 */
@Composable
private fun ProvidersSection(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val keys by repository.providerKeys.collectAsState()
    val providers = listOf(
        Provider(
            "TMDB", "Recommended", "Trending, Popular, In Theaters, the per service rails, cast, artwork and details.",
            repository.tmdbKey.collectAsState().value, "TMDB API key or read token", "https://www.themoviedb.org/settings/api", "tmdb.png",
        ) { repository.setTmdbKey(it) },
        Provider(
            "OMDb", null, "Real IMDb, Rotten Tomatoes and Metacritic scores on title pages.",
            repository.omdbKey.collectAsState().value, "OMDb API key", "https://www.omdbapi.com/apikey.aspx", "omdb.png",
        ) { repository.setOmdbKey(it) },
        Provider(
            "TheTVDB", null, "Episode titles, stills and descriptions in your language, and network info.",
            keys[ProviderKey.TVDB], "TheTVDB API key", "https://thetvdb.com/api-information", "tvdb.svg",
        ) { repository.setProviderKey(ProviderKey.TVDB, it) },
        Provider(
            "MDBList", null, "Letterboxd, Trakt, Metacritic and audience scores.",
            keys[ProviderKey.MDBLIST], "MDBList API key", "https://mdblist.com/preferences/", "mdblist.png",
        ) { repository.setProviderKey(ProviderKey.MDBLIST, it) },
        Provider(
            "Fanart.tv", null, "Logos and backdrops where TMDB comes up empty.",
            keys[ProviderKey.FANART], "Fanart.tv API key", "https://fanart.tv/get-an-api-key/", "fanarttv.svg",
        ) { repository.setProviderKey(ProviderKey.FANART, it) },
        Provider(
            "RPDB", null, "Paid. Bakes scores into the poster image itself.",
            repository.rpdbKey.collectAsState().value, "RPDB API key", "https://ratingposterdb.com", "rpdb.png",
        ) { repository.setRpdbKey(it) },
        Provider(
            "Custom poster service", null, "Swap in Better Posters, PostersPlus, or your own URL template with {imdbId}, {tmdbId}, {type}, {shape} or {lang}. TV cards use 16:9 art when the service supports it. Language follows Poster language in Languages & subtitles.",
            keys[ProviderKey.POSTERS], "Poster URL or template", "https://btttr.cc", null,
        ) { repository.setProviderKey(ProviderKey.POSTERS, it) },
    )
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // A phone: the status goes under the text, so the text keeps the width.
    val narrow = LocalSettingsCards.current && narrowPage()
    Text("Add TMDB for more catalogs and artwork. Other providers add the features listed below. You can use Harbor with Cinemeta without adding a key.", color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp)
    run {
        Column {
            providers.forEachIndexed { index, provider ->
                if (index > 0) RowRule()
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProviderLogo(provider.logo)
                    Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(provider.name, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            provider.badge?.let {
                                Text(
                                    it.uppercase(),
                                    color = HarborColors.Accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(HarborColors.Accent.copy(alpha = 0.15f)).padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Text(provider.body, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp)
                        if (narrow) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (provider.current != null) Success else HarborColors.InkSubtle))
                            Text(if (provider.current != null) "Saved" else "Not set", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!narrow) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (provider.current != null) Success else HarborColors.Raised))
                            Text(if (provider.current != null) "Saved" else "Not set", color = HarborColors.InkMuted, fontSize = 14.sp)
                        }
                        HGhostButton(onClick = { open = if (open == provider.name) null else provider.name }) {
                            Text(if (provider.current != null) "Manage" else "Add key")
                        }
                    }
                }
                if (open == provider.name) {
                    Box(Modifier.padding(bottom = 14.dp)) {
                        KeyCard(provider.name, "Paste your ${provider.name} key; it stays on this device.", provider.label, provider.current, "Get a key", provider.link, provider.save)
                    }
                }
            }
        }
    }
    HarborHeading("Top Match", "The first result in Search.")
    ToggleRow(
        "Use TMDB for Top Match in search",
        "Use your saved TMDB key to pick the Top Match. If there's no key, or this is off, Harbor uses your metadata addons' search results.",
        settings.searchTmdbTopMatch,
    ) { v -> set { it.copy(searchTmdbTopMatch = v) } }
}

// ---------------- Appearance ----------------

private val ACCENTS = listOf(0xFFF0A35E, 0xFFE57373, 0xFFF06292, 0xFFBA68C8, 0xFF7986CB, 0xFF4FC3F7, 0xFF4DB6AC, 0xFF81C784, 0xFFDCE775, 0xFFFFD54F)

/** Harbor's Theme & appearance: the accent, then poster size and corners, as its Theme tab. */
@Composable
private fun AppearanceSection(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val spooktoberSeason = app.harbor.android.data.Spooktober.inSeason()
    val midwinterSeason = app.harbor.android.data.Midwinter.inSeason()
    if (spooktoberSeason || midwinterSeason) {
        HarborHeading("Seasonal events", "Temporary settings for the current season.")
        if (spooktoberSeason) {
            RowText("Spooktober banner", "Hide the banner, keep it small in the top-right corner of the hero, or show the full banner below the hero.")
            HarborSelect(
                listOf("disabled" to "Disabled", "small" to "Small - Top Right", "below-hero" to "Below hero"),
                settings.spooktoberBanner ?: "small",
            ) { v ->
                SpooktoberHome.closed = false
                set { it.copy(spooktoberBanner = v) }
            }
        }
        if (midwinterSeason) {
            RowText(
                "Christmas banner",
                "Hide the banner, keep it small at the top of Home, or show the full banner below the hero. Hiding the banner also hides the Christmas Picks row on Home.",
            )
            HarborSelect(
                listOf("disabled" to "Disabled", "small" to "Small", "below-hero" to "Below hero"),
                settings.christmasBanner ?: "small",
            ) { v ->
                MidwinterHome.closed = false
                set { it.copy(seasonalGroup = it.seasonalGroup.copy(christmasBanner = v)) }
            }
        }
    }
    if (LocalSettingsCards.current) HarborHeading("Accent colour")
    ColorSwatches(ACCENTS, settings.accent, 0xFFF0A35E) { c -> set { it.copy(accent = c) } }
    HarborHeading("Typography", "The typeface Harbor is drawn in. Upload your own TTF or OTF if none of these suit.")
    FontPairGrid(settings.fontPair, settings.customFonts) { v -> set { it.copy(fontPair = v) } }
    FontUploadButton { path -> set { it.copy(customFonts = (it.customFonts + path).distinct(), fontPair = "file:$path") } }
    HarborHeading("Poster size", "How big poster cards are in rows and grids.")
    TickSlider(settings.posterScale, listOf(0.8f, 0.85f, 0.9f, 1f, 1.1f, 1.15f, 1.25f), { "${(it * 100).toInt()}%" }, 1f) { v -> set { it.copy(posterScale = v) } }
    HarborHeading("Corner radius", "How round poster cards are.")
    TickSlider(settings.posterRadius.toFloat(), listOf(0f, 2f, 4f, 6f, 8f, 10f, 12f, 14f, 18f), { "${it.toInt()}px" }, 8f) { v -> set { it.copy(posterRadius = v.toInt()) } }
    HarborHeading("Title text", "Resize the titles under poster cards without scaling the rest of the interface.")
    RowText("Card title size", "Movie and TV show titles beneath poster cards.")
    TickSlider(settings.cardTitleScale, (0..16).map { 0.8f + it * 0.05f }, { "${kotlin.math.round(it * 100).toInt()}%" }, 1f) { v -> set { it.copy(cardTitleScale = v) } }
    // Harbor's preview card: a long title at the chosen size.
    Box(Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).background(HarborColors.Canvas).padding(12.dp)) {
        Text(
            "The Lord of the Rings: The Fellowship of the Ring",
            color = HarborColors.Ink,
            fontSize = 13.sp * settings.cardTitleScale,
            lineHeight = 17.sp * settings.cardTitleScale,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Muted("Harbor's custom themes, wallpapers, liquid glass and window options are desktop-only.")
}

// ---------------- System ----------------

@Composable
private fun StorageSection(repository: Repository, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    fun say(text: String) = app.harbor.android.i18n.I18n.toast(context, text, Toast.LENGTH_SHORT).show()
    HarborHeading("Caches", "What Harbor keeps on this device. Clearing frees space; it all comes back as needed.")
    val cacheScope = rememberCoroutineScope()
    run {
        ActionRow("Image cache", "Posters and artwork. They download again as needed.", "Clear") {
            cacheScope.launch { clearImageCache(context); say("Image cache cleared") }
        }
        ActionRow("Anime4K shaders", "They download again the next time Anime4K is on.", "Remove") {
            cacheScope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { File(context.filesDir, "anime4k").deleteRecursively() }; say("Anime4K shaders removed") }
        }
        if (!app.harbor.android.perf.Perf.isTv) {
            ActionRow("Manga browse cache", "Lists and covers from your manga sources.", "Clear") {
                app.harbor.android.data.manga.MangaApi.clearCache()
                say("Cleared manga browse cache")
            }
            val upscale by app.harbor.android.data.manga.upscale.MangaUpscaleEngine.status.collectAsState()
            ActionRow("Upscaled manga pages", String.format("%.1f MB", upscale.pageCacheBytes / (1024.0 * 1024.0)), "Clear") {
                app.harbor.android.data.manga.upscale.MangaUpscaleEngine.clearPageCache()
                say("Cleared upscaled page cache")
            }
        }
        ActionRow("Saved watch positions", "For this profile. Stremio's and Trakt's stay.", "Clear") {
            repository.clearResumeHistory()
            say("Watch positions cleared")
        }
    }
    HarborHeading("Repair", "When something looks wrong.")
    run {
        ActionRow("Reset settings", "Puts this profile's settings back to how Harbor starts. Sign-ins, lists and progress stay.", "Reset") {
            set { AppSettings() }
            say("Settings reset")
        }
    }
}

/** A row with a ghost button on the right, as Harbor's storage rows. */
@Composable
private fun ActionRow(title: String, body: String, action: String, onClick: () -> Unit) {
    CardRow(vertical = 12.dp) {
        RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
        HGhostButton(onClick = onClick) { Text(action) }
    }
}

// ---------------- Updates & backup ----------------

@Composable
private fun BackupSection(repository: Repository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    fun say(text: String) = app.harbor.android.i18n.I18n.toast(context, text, Toast.LENGTH_SHORT).show()
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
        if (target == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val json = repository.exportBackup()
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(target) ?: error("Couldn't open the file")
                    output.use { it.write(json.toByteArray()) }
                }
                say("Backup saved")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Backup failed: ${e.message}")
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        if (source == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(source)?.use { it.readBoundedText(MAX_BACKUP_BYTES, "That backup is too large") }
                } ?: error("Couldn't read the file")
                repository.importBackup(json)
            }.onSuccess { say(it) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                say(it.message ?: "Restore failed")
            }
        }
    }

    SettingsSection("Updates", "Harbor native ${version ?: "?"}. Harbor looks for a new version each time it opens, and installs it over this one when you say so.") {
        val update = app.harbor.android.data.AppUpdate.status
        val note = when (update) {
            app.harbor.android.data.AppUpdate.Status.Checking -> "Checking…"
            app.harbor.android.data.AppUpdate.Status.UpToDate -> "You have the newest version."
            is app.harbor.android.data.AppUpdate.Status.Available -> "Harbor ${update.release.version} is available."
            is app.harbor.android.data.AppUpdate.Status.Downloading -> "Downloading Harbor ${update.release.version}… ${(update.fraction * 100).toInt()}%"
            is app.harbor.android.data.AppUpdate.Status.Failed -> update.message
            app.harbor.android.data.AppUpdate.Status.Idle -> null
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            note?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.5.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (update is app.harbor.android.data.AppUpdate.Status.Available) {
                    // Brings the update pop-up back, even after Later.
                    HButton(onClick = { app.harbor.android.data.AppUpdate.dismissed = null }) { Text("Update") }
                } else {
                    HButton(
                        onClick = { scope.launch { app.harbor.android.data.AppUpdate.check(context, manual = true) } },
                        enabled = update !is app.harbor.android.data.AppUpdate.Status.Checking && update !is app.harbor.android.data.AppUpdate.Status.Downloading,
                    ) { Text("Check for updates") }
                }
                HGhostButton(onClick = { uri.openUri("https://github.com/9vsv6/Harbor/releases") }) { Text("See releases") }
            }
        }
    }
    SettingsSection("Backup & restore", "Saves your profiles, lists, progress, settings and sign-ins to a file. It holds your account keys, so keep it private. Restore also takes a backup from Harbor or Harbor on the desktop: every profile with its picture, settings, keys, addons, watchlist, watch positions and tracker sign-ins come over.") {
        // Android TV has no file picker (only a stub that says files aren't supported), so on a TV
        // these buttons led nowhere: it points to the phone instead.
        if (app.harbor.android.perf.Perf.isTv) Text(
            "A TV can't open or save files. To bring a setup or backup over, open Harbor on your phone, restore it there, then use Send to a TV (or Settings, Setup, Set up from a phone here).",
            color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp,
        )
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(onClick = { exporter.launch("harbor-backup.json") }) { Text("Back up") }
            HGhostButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }) { Text("Restore") }
        }
    }
    // Harbor to Harbor on the home network: this phone's setup straight onto a TV.
    var sendToTv by remember { mutableStateOf(false) }
    SettingsSection("Send to a TV", "Sets up Harbor on a TV from this device: your sign-ins, settings, lists and progress go straight over your home network, sealed with the code the TV shows. Nothing goes through the internet.") {
        HButton(onClick = { sendToTv = true }) { Text("Send to a TV") }
    }
    if (sendToTv) SendToTvDialog(repository, null) { sendToTv = false }
}

// ---------------- Help & about ----------------

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    val core = remember { app.harbor.android.data.HarborCore.version }
    SettingsSection(
        "Harbor for Android",
        "Version ${version ?: "?"}. Harbor's Android app, built natively, with the PC app's own core (${core ?: "not loaded"}) ranking your sources.",
    ) {
        HGhostButton(onClick = { uriHandler.openUri("https://github.com/9vsv6/Harbor/tree/android") }) { Text("Source code") }
    }
    SettingsSection("Harbor for Android on Discord", "Release notes, help from other people using Harbor, and somewhere to send bugs.") {
        HGhostButton(onClick = { uriHandler.openUri("https://discord.gg/sWYxWXfNnB") }) { Text("Join") }
    }
    SettingsSection("Report a bug", "Something broken? Open an issue on GitHub with what you did and what happened.") {
        HButton(onClick = { uriHandler.openUri("https://github.com/9vsv6/Harbor/issues/new") }) { Text("Report a problem") }
    }
}

/** Lets a page open another settings page (Essentials' rows). */
private val LocalOpenSection = androidx.compose.runtime.staticCompositionLocalOf<(Section) -> Unit> { {} }

/** basics-panel.tsx: four things worth checking once, what Play does, and the theme. */
@Composable
private fun EssentialsPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val open = LocalOpenSection.current
    val account by repository.account.collectAsState()
    val autoPlay by repository.autoPlay.collectAsState()
    val tmdb by repository.tmdbKey.collectAsState()
    val omdb by repository.omdbKey.collectAsState()
    val rpdb by repository.rpdbKey.collectAsState()
    val keys by repository.providerKeys.collectAsState()
    var reveal by remember { mutableStateOf(false) }
    @Composable
    fun Line(title: String, body: String, value: String?, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
        CardRow(onClick) {
            RowText(title, body, Modifier.weight(1f).padding(end = 12.dp))
            trailing()
            value?.let { Text(it, color = HarborColors.InkMuted, fontSize = 15.5.sp, modifier = Modifier.padding(horizontal = 8.dp)) }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
    }
    HarborHeading("Essentials", "Four things worth checking once.")
    val email = account?.email
    // As PC: the address hidden behind an eye, and Open beside it, rather than a whole-row link.
    CardRow {
        RowText(
            "Stremio account",
            if (email != null) I18n.tr("Signed in as {email}. Your library, add-ons and watch history sync with Stremio.").replace("{email}", if (reveal) email else maskEmail(email))
            else "Sign in to sync your library, add-ons and watch history with Stremio.",
            Modifier.weight(1f).padding(end = 12.dp),
        )
        if (email != null) Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = I18n.tr(if (reveal) "Hide email address" else "Show email address")) { reveal = !reveal },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (reveal) androidx.compose.material.icons.Icons.Rounded.VisibilityOff else androidx.compose.material.icons.Icons.Rounded.Visibility,
                I18n.tr(if (reveal) "Hide email address" else "Show email address"), tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp),
            )
        }
        Box(
            Modifier.padding(start = 6.dp).height(44.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Raised)
                .clickable { open(Section.Stremio) }.padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Open", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
    val metaKeys = listOf(
        "tmdb.png" to (tmdb != null), "fanarttv.svg" to (keys[ProviderKey.FANART] != null), "tvdb.svg" to (keys[ProviderKey.TVDB] != null),
        "omdb.png" to (omdb != null), "rpdb.png" to (rpdb != null),
    )
    val metaCount = I18n.tr("{n} of {total}").replace("{n}", metaKeys.count { it.second }.toString()).replace("{total}", metaKeys.size.toString())
    // Each provider's logo, bright when its key is set and dimmed grey when not.
    val metaLogos: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            metaKeys.forEach { (logo, on) ->
                coil.compose.AsyncImage(
                    "file:///android_asset/provider-logos/$logo", null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    colorFilter = if (on) null else androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) }),
                    alpha = if (on) 1f else 0.3f,
                    modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)),
                )
            }
        }
    }
    val metaTitle = "Metadata providers"
    val metaBody = "TMDB, Fanart, TVDB, OMDb and RPDB supply posters, artwork and ratings. Adding your own free keys makes artwork load faster and more completely."
    if (!narrowPage()) Line(metaTitle, metaBody, metaCount, { open(Section.Metadata) }) { metaLogos() }
    else {
        // A phone has no room beside the text: the logos and count go on their own line under it.
        CardRow({ open(Section.Metadata) }) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RowText(metaTitle, metaBody)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    metaLogos()
                    Text(metaCount, color = HarborColors.InkMuted, fontSize = 15.5.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
    }
    Line(
        "Player engine",
        "Automatic starts with Android's own player (Media3) and uses mpv when needed. Pick one yourself if playback misbehaves.",
        app.harbor.android.player.PlayerEngineChoice.label(settings.engine), { open(Section.Engine) },
    )
    val langs = settings.streamLanguages
    Line(
        "Preferred languages",
        "Harbor puts streams, audio tracks and subtitles in these languages first. Leave it empty to accept anything.",
        when (langs.size) { 0 -> "Any"; 1 -> langs.first(); else -> I18n.tr("{n} languages").replace("{n}", langs.size.toString()) }, { open(Section.WhatYouSee) },
    ) {
        langs.firstOrNull()?.let { Languages.byName(it)?.flag }?.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 18.sp) }
    }

    HarborHeading("When you press Play", "Pick one. You can change it any time.")
    CardRow({ repository.setAutoPlay(true) }) {
        RowText("Instant", "Harbor picks the best stream it can find and starts playing straight away.", Modifier.weight(1f).padding(end = 12.dp))
        PickedMark(autoPlay)
    }
    CardRow({ repository.setAutoPlay(false) }) {
        RowText("Pick a source", "Harbor shows the full list of streams every time so you choose one yourself.", Modifier.weight(1f).padding(end = 12.dp))
        PickedMark(!autoPlay)
    }

    HarborHeading("Make it yours", "Colors, posters, fonts and wallpaper.")
    Line("Theme and appearance", "Your accent colour, poster size and typeface.", null, { open(Section.Theme) }) {
        Row(Modifier.size(width = 56.dp, height = 32.dp).clip(RoundedCornerShape(6.dp))) {
            listOf(HarborColors.Surface, HarborColors.Raised, HarborColors.Accent).forEach { Box(Modifier.weight(1f).fillMaxHeight().background(it)) }
        }
    }
}

internal fun maskEmail(email: String): String {
    val local = email.substringBefore('@')
    val domain = email.substringAfter('@', "")
    if (domain.isEmpty()) return email
    return local.take(1) + "*".repeat(maxOf(local.length - 1, 4)) + "@" + domain
}

// ---------------- Debrid and API keys ----------------

/** One pasted API key: checks it on save, and shows Remove once set. */
@Composable
fun KeyCard(
    title: String,
    body: String?,
    label: String,
    current: String?,
    linkLabel: String,
    link: String,
    onSave: suspend (String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SettingsSection(title, body) {
        if (current != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Key saved (ends …${current.takeLast(4)})", color = HarborColors.InkMuted, fontSize = 15.sp, modifier = Modifier.weight(1f))
                HGhostButton(onClick = { scope.launch { onSave(null) } }) { Text("Remove") }
            }
        } else {
            HTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = { Text(label) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = Color(0xFFE57373), fontSize = 14.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                HButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            error = runCatching { onSave(key) }.exceptionOrNull()?.let { "That key didn't work: ${it.message?.take(120)}" }
                            if (error == null) key = ""
                            busy = false
                        }
                    },
                    enabled = !busy && key.isNotBlank(),
                ) { Text(if (busy) "Checking…" else "Save") }
                HLinkButton(onClick = { uriHandler.openUri(link) }) { Text(linkLabel) }
            }
        }
    }
}

/** Harbor's font grid: each pair's name, a heading sample in its display face and a line in its body face. */
@Composable
private fun FontPairGrid(selected: String, custom: List<String>, onPick: (String) -> Unit) {
    val options = HarborFonts.pairs.map { Triple(it.id, it.name, it.id) } + custom.map { Triple("file:$it", java.io.File(it).nameWithoutExtension, "file:$it") }
    // A pair id the grid no longer has (Android's old "inter") shows as the default it falls back to.
    val selected = if (selected.startsWith("file:")) selected else HarborFonts.pair(selected).id
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 760.dp) 3 else if (maxWidth >= 480.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            options.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (id, name, faceId) ->
                        val on = id == selected
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated)
                                .border(1.dp, if (on) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                                .clickable { onPick(id) }.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                                if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
                            }
                            Text("The Godfather", color = HarborColors.Ink, fontSize = 26.sp, fontFamily = HarborFonts.display(faceId), fontWeight = FontWeight.SemiBold)
                            Text("A chronicle of the fictional Corleone family.", color = HarborColors.InkMuted, fontSize = 15.5.sp, fontFamily = HarborFonts.sans(faceId))
                        }
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** "Upload a font": picks a TTF or OTF and copies it into the app. */
@Composable
private fun FontUploadButton(onAdded: (String) -> Unit) {
    val pick = rememberFontPicker { path -> path?.let(onAdded) }
    HGhostButton(onClick = pick) {
        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
        Text("Upload a font")
    }
}

/** The existing account/source forms, shared with the first-launch walkthrough. */
@Composable
internal fun SetupSettingsPage(repository: Repository, page: String, onBack: () -> Unit) {
    var current by rememberSaveable(page) { mutableStateOf(if (page == "account") "Provider" else "Services") }
    var addons by rememberSaveable { mutableStateOf(false) }
    val backFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(addons) { if (!addons) runCatching { backFocus.requestFocus() } }
    androidx.activity.compose.BackHandler { if (addons) addons = false else onBack() }
    if (addons) {
        if (app.harbor.android.perf.Perf.isTv) AddonsScreen(repository, onBack = { addons = false }) else SourcesHub(repository, onBack = { addons = false })
        return
    }
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding().navigationBarsPadding()) {
        if (app.harbor.android.perf.Perf.isTv) HGhostButton(onClick = onBack, modifier = Modifier.padding(16.dp).focusRequester(backFocus)) { Text("Back to setup") }
        else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(HarborColors.Elevated).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack, app.harbor.android.i18n.I18n.tr("Back to setup"), tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
            }
            Text(if (page == "account") "Your accounts" else "Addons and streaming services", color = HarborColors.Ink, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }
        val section = Section.entries.firstOrNull { it.name == current } ?: Section.Provider
        androidx.compose.runtime.CompositionLocalProvider(LocalOpenSection provides { next: Section -> current = next.name }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = if (app.harbor.android.perf.Perf.isTv) 24.dp else 16.dp, vertical = if (app.harbor.android.perf.Perf.isTv) 16.dp else 4.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                SectionPage(section, repository) { addons = true }
                if (page == "account" && section == Section.Provider) {
                    if (app.harbor.android.perf.Perf.isTv) HGhostButton(onClick = { current = if (repository.accounts.nuvioActive) "Nuvio" else "Stremio" }) { Text("Sign in") }
                    HGhostButton(onClick = { current = "HarborAccount" }) { Text("Harbor account") }
                }
            }
        }
    }
}

/**
 * Settings → Home → Anime identity (experimental), as PC: the offline database (download, status,
 * check for an update, delete) and the two things that may use it.
 */
@Composable
private fun AnimeIdentityRows(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by app.harbor.android.data.AnimeIdentity.state.collectAsState()
    HarborHeading("Anime matching (experimental)", "An offline map of which Kitsu, MyAnimeList, AniList, AniDB and Simkl entries are the same anime, from the anime-offline-database (ODbL). About 6 MB to download, checked before use, refreshed weekly while on.")
    ToggleRow("Match anime between sites offline", "Off by default. Turning it on downloads the dataset.", settings.animeIdentityEnabled) { on ->
        set { it.copy(animeIdentityEnabled = on) }
        if (on) app.harbor.android.data.AnimeIdentity.refreshIfStale(context)
    }
    if (!settings.animeIdentityEnabled) return
    Text(
        when {
            state.busy -> state.progress ?: "Working…"
            state.installed -> "Installed · ${state.entries} titles · built ${java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(state.builtAt))}"
            else -> "Not installed"
        },
        color = HarborColors.InkMuted, fontSize = 14.sp,
    )
    state.error?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp) }
    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.busy) HGhostButton(onClick = { app.harbor.android.data.AnimeIdentity.cancel() }) { Text("Cancel") }
        else {
            HButton(onClick = { app.harbor.android.data.AnimeIdentity.download(context) }) { Text(if (state.installed) "Check for update" else "Download") }
            if (state.installed) HGhostButton(onClick = { app.harbor.android.data.AnimeIdentity.remove(context) }) { Text("Delete") }
        }
    }
    ToggleRow("Merge duplicate anime in Continue Watching", "Joins cards that name the same anime through different sites, using only verified matches.", settings.animeIdentityRepairEnabled) { v -> set { it.copy(animeIdentityRepairEnabled = v) } }
    ToggleRow("Check the anime before updating trackers", "Before AniList or MyAnimeList records an episode, checks the title against the offline database and skips it when they disagree.", settings.animeIdentityLiveScrobbleEnabled) { v -> set { it.copy(animeIdentityLiveScrobbleEnabled = v) } }
}


/** A switch row with something in front of it, as PC's ToggleRow with `leading`. */
@Composable
private fun LeadingToggle(leading: @Composable () -> Unit, title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val row: @Composable (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit) -> Unit = { content ->
        if (LocalSettingsCards.current) CardRow({ onChange(!checked) }, content = content)
        else Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
    row {
        leading()
        RowText(title, body, Modifier.weight(1f).padding(horizontal = 14.dp))
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = settingsSwitchColors(),
        )
    }
}

/**
 * Harbor PC hides and moves sidebar tabs in its sidebar's edit mode (chrome/nav-edit.tsx); on phones and
 * tablets that is this list. The hidden ones are saved as PC's ids, so profile sync carries them both ways.
 */
@Composable
private fun NavSectionsPage(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    HarborHeading("Customize navigation", if (sideRailLayout()) "Drag to reorder. Tap the eye to show or hide a page. Your side bar follows this order." else "Drag to reorder. Tap the eye to show or hide a page.")
    BarOrder(settings, onChange = set)
}

@Composable
private fun PageRowsPage(repository: Repository, settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    val profile by repository.activeProfile.collectAsState()
    val profileId = profile?.id ?: "default"
    LaunchedEffect(profileId) { app.harbor.android.data.PageBlocks.open(context, profileId) }
    val known by app.harbor.android.data.PageBlocks.known.collectAsState()
    HarborHeading("Customize pages", "Drag to reorder. Tap the eye to show or hide a row or the banner.")
    PageBlocksEditor(settings, known, startPage = app.harbor.android.data.PageBlocks.asked ?: "home", onChange = set)
}

/** Mirrors PC src/views/settings/shaders-panel/manga-upscale-card.tsx and storage-panel.tsx manga controls. */
@Composable
private fun MangaSettingsPage(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readerPrefs by app.harbor.android.data.manga.MangaState.prefs.collectAsState()
    val upscaleStatus by app.harbor.android.data.manga.upscale.MangaUpscaleEngine.status.collectAsState()
    val modelDownloads by app.harbor.android.data.manga.upscale.MangaUpscaleEngine.downloads.collectAsState()
    val preferredHeight = remember(upscaleStatus) {
        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.preferredBestHeight()
    }

    HarborHeading("Manga", "Reading privacy, bringing a library over, and page upscaling.")
    val open = LocalOpenSection.current
    LinkRow("Show or hide the Manga and eBooks tabs", "Under Appearance, Customize navigation.") { open(Section.NavSections) }
    ToggleRow("Private reading", "Pause reading history, chapter read marks, and AniList/MyAnimeList chapter sync.", readerPrefs.privateReading) { v ->
        app.harbor.android.data.manga.MangaState.setPrivateReading(v)
    }
    app.harbor.android.ui.manga.MihonRestoreRow()

    HarborHeading(
        "Manga page upscaling",
        "Runs locally via ONNX Runtime (${upscaleStatus.providerLabel}); models are downloaded on demand and never bundled in the APK.",
    )
    // Fast 2x model row
    val fastDl = modelDownloads["fast"]
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Fast 2x (Waifu2x UpConv7)", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    fastDl != null -> "Downloading… ${(fastDl * 100).toInt()}%"
                    upscaleStatus.fastInstalled -> "Installed · 2.1 MB · MIT"
                    else -> "Not installed · 2.1 MB · MIT"
                },
                color = HarborColors.InkMuted,
                fontSize = 12.5.sp,
            )
        }
        if (upscaleStatus.fastInstalled) {
            HGhostButton(onClick = { app.harbor.android.data.manga.upscale.MangaUpscaleEngine.removeFastModel() }) { Text("Remove") }
        } else if (fastDl == null) {
            HButton(onClick = {
                scope.launch {
                    app.harbor.android.data.manga.upscale.MangaUpscaleEngine.downloadFastModel().onFailure {
                        app.harbor.android.i18n.I18n.toast(context, it.message ?: "Download failed", Toast.LENGTH_LONG).show()
                    }
                }
            }) { Text("Download") }
        }
    }

    ToggleRow("Upscale manga pages", "Enhance lower-resolution manga pages while reading.", settings.mangaUpscaleEnabled) { v ->
        set { it.copy(mangaGroup = it.mangaGroup.copy(mangaUpscaleEnabled = v)) }
    }
    if (settings.mangaUpscaleEnabled) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Quality:", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            listOf("fast" to "Fast 2x", "best" to "MangaJaNai 2x").forEach { (id, label) ->
                val active = settings.mangaUpscaleQuality == id
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (active) HarborColors.Accent else HarborColors.Elevated)
                        .clickable { set { it.copy(mangaGroup = it.mangaGroup.copy(mangaUpscaleQuality = id)) } }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(label, color = if (active) Color(0xFF1A1206) else HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    ToggleRow("Upscale chapters after downloading", "Automatically queue newly downloaded chapters for background upscaling.", settings.mangaPreUpscaleDownloads) { v ->
        set { it.copy(mangaGroup = it.mangaGroup.copy(mangaPreUpscaleDownloads = v)) }
    }
    ToggleRow("Delete the original pages after upscaling", "After verifying an enhanced individual page, remove the original file to save storage.", settings.mangaKeepUpscaledOnly) { v ->
        set { it.copy(mangaGroup = it.mangaGroup.copy(mangaKeepUpscaledOnly = v)) }
    }
    ToggleRow("Download upscaling models automatically", "When a page needs a height model you have not downloaded (64 MB), fetch it automatically.", settings.mangaUpscaleAutoDownload) { v ->
        set { it.copy(mangaGroup = it.mangaGroup.copy(mangaUpscaleAutoDownload = v)) }
    }

    // MangaJaNai height models (mirrors PC manga-upscale-card.tsx)
    HarborHeading(
        "MangaJaNai 2x models (CC BY-NC 4.0)",
        "One 64 MB model per page height for crisp monochrome lines & screentone. Suggested for your recent pages: ${preferredHeight}p.",
    )
    app.harbor.android.data.manga.upscale.MangaUpscaleModels.BEST_HEIGHTS.forEach { h ->
        val installed = h in upscaleStatus.bestHeights
        val dl = modelDownloads["best:$h"]
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${h}p" + (if (h == preferredHeight) " · Suggested" else ""),
                    color = if (h == preferredHeight) HarborColors.Accent else HarborColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    when {
                        dl != null -> "Downloading… ${(dl * 100).toInt()}%"
                        installed -> "Installed · 64 MB"
                        else -> "Not installed · 64 MB"
                    },
                    color = HarborColors.InkMuted,
                    fontSize = 12.sp,
                )
            }
            if (installed) {
                HGhostButton(onClick = { app.harbor.android.data.manga.upscale.MangaUpscaleEngine.removeBestModel(h) }) { Text("Remove") }
            } else if (dl == null) {
                HGhostButton(onClick = {
                    scope.launch {
                        app.harbor.android.data.manga.upscale.MangaUpscaleEngine.downloadBestModel(h).onFailure {
                            app.harbor.android.i18n.I18n.toast(context, it.message ?: "Download failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Download") }
            }
        }
    }
}

/** Every "something synced" badge in one place: PC repeats these on each tracker's page. */
@Composable
private fun SyncBadgesPage(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    HarborHeading("Show a badge when these sync", "Small badges that appear when your progress or profile syncs.")
    ToggleRow("Harbor account", "When your profiles or settings sync to your Harbor account.", settings.profileSyncIndicator) { v -> set { it.copy(profileSyncIndicator = v) } }
    ToggleRow("AniList", "Over the player, when an episode syncs.", settings.anilistSyncIndicator) { v -> set { it.copy(anilistSyncIndicator = v) } }
    ToggleRow("MyAnimeList", "Over the player, when an episode syncs.", settings.malSyncIndicator) { v -> set { it.copy(malSyncIndicator = v) } }
    if (settings.profileSyncIndicator || settings.anilistSyncIndicator || settings.malSyncIndicator) {
        RowText("Sync badge position", "Corners keep it clear of subtitles along the bottom.")
        SyncPositionChoices(settings.syncIndicatorPosition) { v -> set { it.copy(syncIndicatorPosition = v) } }
    }
}

/** On a tracker's page: the way to its badge's switch. */
@Composable
internal fun SyncBadgesLink() = SettingsGroup {
    LinkRow("Sync status badges", "Choose which syncs show a badge, and where.") { SettingsJump.value = Section.SyncBadges.name }
}
