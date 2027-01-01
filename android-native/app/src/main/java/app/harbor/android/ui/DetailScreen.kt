package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.PageFade
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassPageTop
import app.harbor.android.ui.theme.harborPage
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.AnimeExtra
import app.harbor.android.data.AwardEntry
import app.harbor.android.data.AwardType
import app.harbor.android.data.Awards
import app.harbor.android.data.CastMember
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import app.harbor.android.data.Omdb
import app.harbor.android.data.Fanart
import app.harbor.android.data.Keyless
import app.harbor.android.data.Mdblist
import app.harbor.android.data.ProviderKey
import app.harbor.android.data.Tvdb
import app.harbor.android.data.Repository
import app.harbor.android.data.Score
import app.harbor.android.data.Tmdb
import app.harbor.android.data.TmdbDetails
import app.harbor.android.data.Video
import coil.compose.AsyncImage
import java.util.Locale

/*
 * The title page, as Harbor's (src/views/detail): a full-bleed backdrop with the logo, a
 * facts line with the IMDb badge, Play and Watchlist; then the synopsis, where to watch,
 * the crew, episodes, the cast as portrait cards, More Like This and You Might Also Like,
 * the media gallery, and Information. TMDB fills most of it when a key is set; without
 * one, Cinemeta's cast, director and writers are shown.
 */

@Composable
fun DetailScreen(
    repository: Repository,
    type: String,
    id: String,
    onBack: () -> Unit,
    onStreams: (videoId: String, title: String) -> Unit,
    onOpen: (Meta) -> Unit = {},
    onOpenProfile: ((String) -> Unit)? = null,
    /** TV: the list of sources, even when the best one would start by itself. */
    onSources: (videoId: String, title: String) -> Unit = onStreams,
) {
    // A reviewer's Harbor profile opens over the page, as the reviews section's own links do.
    var profileOf by remember(id) { mutableStateOf<String?>(null) }
    val openProfile: (String) -> Unit = onOpenProfile ?: { profileOf = it }
    profileOf?.let { handle -> app.harbor.android.ui.profile.ProfileOverlay(repository, handle) { profileOf = null } }
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    // What the poster already knew shows at once, as Harbor's detail page does; the addon's
    // full entry (episodes, cast, links) replaces it when it arrives.
    // Back from Sources (or the player) the page is built again: what it had already loaded shows at
    // once, rather than an empty page under the top bar while the addons answer a second time.
    var meta by remember { mutableStateOf(MetaPreview.full(id) ?: MetaPreview.get(id)) }
    var full by remember { mutableStateOf(MetaPreview.full(id) != null) }
    // "Play now" from the Discovery Queue: this page starts the title once it knows what to play.
    var playAsked by remember(id) { mutableStateOf(app.harbor.android.ui.tv.TvPlayRequest.take(id)) }
    // Asked the addons this time: a page shown from memory still refreshes (a new episode, say).
    var fetched by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var details by remember {
        mutableStateOf(AnimeInfo.cachedImdb(id)?.let { Tmdb.cachedDetails(it, type) }?.let { if (id.startsWith("tt")) it else it.forAnime() })
    }
    // In another language than English, the title, logo, genres and story wait for TMDB's (at most a
    // few seconds) instead of showing the addon's English ones and swapping them a moment later.
    var detailsSettled by remember { mutableStateOf(details != null) }
    LaunchedEffect(id) {
        kotlinx.coroutines.delay(4_000)
        detailsSettled = true
    }
    var awards by remember { mutableStateOf<List<AwardEntry>>(emptyList()) }
    var scores by remember { mutableStateOf<List<Score>>(emptyList()) }
    val omdbKey by repository.omdbKey.collectAsState()
    val providerKeys by repository.providerKeys.collectAsState()
    var mdblist by remember { mutableStateOf<Mdblist.Scores?>(null) }
    var network by remember { mutableStateOf<String?>(null) }
    // The episode ordering chosen in Settings (DVD, Absolute, Alternate): aired (season, number) → shown.
    var episodeOrder by remember(id) { mutableStateOf<Map<Pair<Int, Int>, Pair<Int, Int>>?>(null) }
    var art by remember { mutableStateOf<Fanart.Art?>(null) }
    val tmdbKey by repository.tmdbKey.collectAsState()
    var anime by remember { mutableStateOf<AnimeExtra?>(null) }
    var relatedKitsu by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }

    // Opened without a connection, the page asks again when it comes back (it stayed without its story and episodes).
    val offline = rememberOffline()
    var wasOffline by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var detailsRetry by remember { mutableStateOf(0) }
    LaunchedEffect(offline) { if (offline) wasOffline = true else if (wasOffline) { wasOffline = false; retry++; if (details == null) detailsRetry++ } }

    // Simkl's community score, as Harbor's details badge ("Display Simkl Community Ratings").
    var simklScore by remember { mutableStateOf<Score?>(null) }
    LaunchedEffect(meta?.id, HarborDisplay.settings.showSimklBadge, retry) {
        val imdb = meta?.id?.substringBefore(':')?.takeIf { it.startsWith("tt") }
        simklScore = if (imdb != null && HarborDisplay.settings.showSimklBadge) {
            app.harbor.android.data.Simkl.communityRating(imdb)?.let { (rating, _) -> Score("Simkl", "%.1f".format(Locale.US, rating)) }
        } else null
    }

    // Plugins search by name: note what this page shows for when its sources are asked for.
    LaunchedEffect(meta?.id, meta?.name) {
        meta?.let { app.harbor.android.data.plugins.Plugins.remember(it.id, it.name, it.year) }
    }

    // Harbor's anime extras from AniList: characters, related anime, other titles, stats, next episode.
    // Again once the full metadata arrives, so its episode list gets AniList's dates too.
    LaunchedEffect(meta?.id, full) {
        val current = meta ?: return@LaunchedEffect
        if (current.id.substringBefore(':') !in setOf("kitsu", "mal", "anilist")) return@LaunchedEffect
        // AniList's airing times for this entry's episodes (PC 1.0.4): the Kitsu addon's dates are often off.
        // Specials keep their own dates; a page that moved on meanwhile is left alone.
        // Beside the AniList extras below, not before them.
        launch {
            val aired = app.harbor.android.data.AniListSchedule.times(current.id)
            if (aired.isNotEmpty()) meta?.takeIf { it.id == current.id }?.let { now ->
                meta = now.copy(videos = now.videos?.map { v ->
                    val at = v.episode?.takeIf { (v.season ?: 1) >= 1 }?.let { aired[it] } ?: return@map v
                    v.copy(released = java.time.Instant.ofEpochSecond(at).toString())
                })
            }
        }
        val ids = AnimeInfo.ids(current.id) ?: return@LaunchedEffect
        // The IMDb id behind the anime gives it Wikidata's awards too (asked alongside the extras).
        ids.imdb?.takeIf { awards.isEmpty() }?.let { imdb -> launch { awards = runCatching { Awards.forTitle(imdb) }.getOrDefault(emptyList()) } }
        val extra = ids.anilist?.let { AnimeInfo.extra(it) } ?: return@LaunchedEffect
        anime = extra
        relatedKitsu = AnimeInfo.kitsuFor(extra.related.map { it.anilistId })
    }

    // Awards from Wikidata, as Harbor's hero badge and Awards list; no key needed.
    LaunchedEffect(meta?.id) {
        val imdb = meta?.id?.substringBefore(':')?.takeIf { it.startsWith("tt") } ?: return@LaunchedEffect
        awards = runCatching { Awards.forTitle(imdb) }.getOrDefault(emptyList())
    }

    // With an OMDb key: the real IMDb, Rotten Tomatoes and Metacritic scores, as Harbor's hero.
    LaunchedEffect(meta?.id, omdbKey) {
        val key = omdbKey ?: return@LaunchedEffect
        val imdb = meta?.id?.substringBefore(':')?.takeIf { it.startsWith("tt") } ?: return@LaunchedEffect
        scores = runCatching { Omdb.scores(key, imdb) }.getOrDefault(emptyList())
    }
    // Harbor's detail IMDb rating (detail-imdb-rating.ts): Harbor's IMDb service, OMDb, Cinemeta, then the addon's own.
    var harborImdb by remember { mutableStateOf<String?>(null) }
    var cinemetaImdb by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(meta?.id, full) {
        val current = meta?.takeIf { full } ?: return@LaunchedEffect
        val imdb = current.id.substringBefore(':').takeIf { Regex("""^tt\d+$""").matches(it) } ?: return@LaunchedEffect
        harborImdb = runCatching {
            Net.parseObject(Net.get("https://harborcommunity.site/api/imdb/title/$imdb"))["rating"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.let(::validImdbRating)
        val isCinemeta = repository.metaAddons().firstOrNull()?.manifest?.id == AddonClient.CINEMETA_ID
        if (harborImdb == null && (current.imdbRating?.let(::validImdbRating) == null || !isCinemeta)) {
            val cinemeta = repository.metaAddons().filter { it.manifest.id == AddonClient.CINEMETA_ID }
            if (cinemeta.isNotEmpty()) cinemetaImdb = runCatching { AddonClient.meta(cinemeta, current.type, imdb) }.getOrNull()?.imdbRating?.let(::validImdbRating)
        }
    }
    // Harbor's other providers, each with the user's own key.
    // Independent answers are asked for at once (MDBList beside TheTVDB, and TheTVDB's ordering,
    // network and episodes side by side) rather than one after another.
    LaunchedEffect(meta?.id, providerKeys, full) {
        val current = meta?.takeIf { full } ?: return@LaunchedEffect
        val imdb = current.id.substringBefore(':').takeIf { it.startsWith("tt") } ?: return@LaunchedEffect
        val series = current.type != "movie"
        providerKeys[ProviderKey.MDBLIST]?.let { key -> launch { mdblist = runCatching { Mdblist.scores(key, imdb, current.type) }.getOrNull() } }
        val tvdbKey = providerKeys[ProviderKey.TVDB]
        val tvdbId = if (series && tvdbKey != null) runCatching { Tvdb.seriesId(tvdbKey, imdb) }.getOrNull() else null
        // TheTVDB: the network, and episode titles, descriptions and stills in your language.
        if (tvdbKey != null && tvdbId != null) {
            launch { episodeOrder = runCatching { Tvdb.ordering(tvdbKey, tvdbId, HarborDisplay.settings.tvdbSeasonType) }.getOrNull() }
            launch { network = runCatching { Tvdb.network(tvdbKey, tvdbId) }.getOrNull() }
            val lang = HarborDisplay.settings.metadataLanguage.ifEmpty { java.util.Locale.getDefault().language }
            val episodes = runCatching { Tvdb.episodes(tvdbKey, tvdbId, Tvdb.language(lang)) }.getOrDefault(emptyList())
                .associateBy { it.season to it.number }
            if (episodes.isNotEmpty()) {
                meta = current.copy(videos = current.videos?.map { v ->
                    val e = episodes[(v.season ?: -1) to (v.episode ?: -1)] ?: return@map v
                    // Harbor's episode text rules: no "TBA" placeholders, nothing in another language's script.
                    val device = java.util.Locale.getDefault().language
                    val tvdbName = app.harbor.android.data.EpisodeText.accept(e.name, device)
                    val addonName = app.harbor.android.data.EpisodeText.specificTitle(v.title ?: v.name, v.episode)
                    v.copy(
                        // The description language is for stories: episode names stay as the addon has them,
                        // unless the addon only has a placeholder.
                        title = (if (HarborDisplay.settings.metadataLanguage.isEmpty() || addonName == null) tvdbName else null) ?: v.title,
                        overview = app.harbor.android.data.EpisodeText.accept(e.overview, lang)
                            ?: v.overview?.takeIf { !app.harbor.android.data.EpisodeText.isPlaceholder(it) },
                        thumbnail = v.thumbnail ?: e.image,
                    )
                })
            }
        }
    }
    // Fanart.tv: a logo and backdrop where TMDB has none. Its own effect, started with the one above
    // rather than after it; TMDB's TheTVDB id arriving later asks Fanart again without asking
    // TheTVDB and MDBList a second time.
    LaunchedEffect(meta?.id, details?.tvdbId, providerKeys, full) {
        val current = meta?.takeIf { full } ?: return@LaunchedEffect
        val imdb = current.id.substringBefore(':').takeIf { it.startsWith("tt") } ?: return@LaunchedEffect
        val key = providerKeys[ProviderKey.FANART] ?: return@LaunchedEffect
        val series = current.type != "movie"
        art = runCatching {
            if (series) {
                // The same lookup as above (Tvdb caches it and shares one request between the two).
                val tvdbId = details?.tvdbId ?: providerKeys[ProviderKey.TVDB]?.let { tvdbKey -> runCatching { Tvdb.seriesId(tvdbKey, imdb) }.getOrNull() }
                tvdbId?.let { Fanart.tv(key, it) }
            } else Fanart.movie(key, imdb)
        }.getOrNull()
    }
    val listState = rememberLazyListState()
    // The header (backdrop, title, buttons, overview) is one tall item: the bar comes in once a good
    // part of it has scrolled away, not only after all of it, or the page ran under Back and the clock.
    val barAfterPx = with(androidx.compose.ui.platform.LocalDensity.current) { (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.38f).roundToPx() }
    val scrolled by remember(barAfterPx) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > barAfterPx } }

    LaunchedEffect(addons, builtins, type, id, retry) {
        if (addons.isEmpty() || fetched) return@LaunchedEffect
        val loaded = AddonClient.meta(repository.metaAddons(), type, id)
        if (loaded != null) {
            // Keep the preview's art where the addon has none.
            val preview = meta
            meta = loaded.copy(poster = loaded.poster ?: preview?.poster, background = loaded.background ?: preview?.background)
            full = true
            fetched = true
            meta?.let(MetaPreview::putFull)
        }
        // Built-ins load in the background; only give up once they have had their turn.
        failed = loaded == null && meta == null && builtins.isNotEmpty()
    }

    // TMDB with a key; without one (or when TMDB misses), Harbor's keyless sources.
    LaunchedEffect(meta?.id, tmdbKey, detailsRetry) {
        val current = meta ?: return@LaunchedEffect
        val key = tmdbKey
        val own = current.id.substringBefore(':').takeIf { it.startsWith("tt") }
        // Anime in another language: TMDB's text and art through the anime id map's IMDb id.
        val imdb = own ?: (if (key != null && Tmdb.localizes) AnimeInfo.imdbFor(current.id) else null)
        if (imdb == null) { detailsSettled = true; return@LaunchedEffect }
        details = (if (key != null) runCatching { Tmdb.details(key, imdb, current.type) }.getOrNull()?.let { if (own != null) it else it.forAnime() } else null)
            ?: if (own != null && HarborDisplay.settings.keylessDetails) runCatching { Keyless.details(current) }.getOrNull() else null
        detailsSettled = true
    }
    val waitForTmdb = !detailsSettled && tmdbKey != null &&
        (id.substringBefore(':').startsWith("tt") || (Tmdb.localizes && id.substringBefore(':') in setOf("kitsu", "mal", "anilist")))
    // Only TMDB (with your key) translates; the keyless sources are English, so nothing would swap.
    val holdText = !detailsSettled && tmdbKey != null && Tmdb.localizes &&
        (id.substringBefore(':').startsWith("tt") || id.substringBefore(':') in setOf("kitsu", "mal", "anilist"))

    // A TV paints the page colour inside its backdrop's layer (TvAmbient); the window's is the same colour.
    val activeKid = if (app.harbor.android.perf.Perf.isTv) null else app.harbor.android.data.KidsFilter.activeKid
    var kidRating by remember(id) { mutableStateOf<String?>(null) }
    var kidRatingLoaded by remember(id, activeKid) { mutableStateOf(false) }
    LaunchedEffect(meta?.id, activeKid) {
        val m = meta ?: return@LaunchedEffect
        if (activeKid != null) {
            kidRating = runCatching { app.harbor.android.data.ContentAdvisory.find(m.id, m.name, m.releaseInfo, m.type == "movie").rating }.getOrNull()
            app.harbor.android.data.KidsFilter.rememberAge(m.id, kidRating)
            kidRatingLoaded = true
        }
    }
    Box(Modifier.fillMaxSize().then(if (app.harbor.android.perf.Perf.isTv) Modifier else Modifier.harborPage())) {
        val current = meta
        if (activeKid != null && current != null && !kidRatingLoaded) {
            Box(Modifier.fillMaxSize().harborPage(), contentAlignment = Alignment.Center) { Loading() }
            return@Box
        }
        if (activeKid != null && current != null && !app.harbor.android.data.KidsFilter.isAllowed(current, activeKid, kidRating)) {
            KidsDetailGate(activeKid.age, onBack)
            return@Box
        }
        // Built once per change of what they're made from: new copies on every recomposition of this
        // screen (the bar below appearing as the page scrolls, say) made the whole page recompose.
        val shownMeta = remember(current, details?.title, art, harborImdb, scores, cinemetaImdb) {
            current?.let { c ->
                c.copy(
                    name = details?.title?.takeIf { it.isNotBlank() } ?: c.name,
                    logo = c.logo ?: art?.logo,
                    background = c.background ?: art?.backdrop,
                    imdbRating = harborImdb ?: scores.firstOrNull { it.source == "IMDb" }?.value?.let(::validImdbRating) ?: cinemetaImdb
                        ?: c.imdbRating?.takeIf { c.id.startsWith("tt") }?.let(::validImdbRating),
                )
            }
        }
        val shownDetails = remember(details, art, network) {
            details?.let { d -> d.copy(logo = d.logo ?: art?.logo, backdrop = d.backdrop ?: art?.backdrop, networks = d.networks.ifEmpty { listOfNotNull(network) }) }
        }
        val shownScores = remember(scores, mdblist, simklScore) { scores + mdblistScores(mdblist) + listOfNotNull(simklScore) }
        when {
            // With a TMDB key, TMDB's page (its backdrop, logo, credits and cast) is the one shown: the
            // addon's own version first and swapped a moment later looked like a second page loading.
            // Waits at most 2.5 s (detailsSettled), and not at all when the details are cached.
            current != null && waitForTmdb -> Loading(Modifier.padding(top = 160.dp))
            shownMeta != null -> DetailBody(
                repository,
                shownMeta,
                shownDetails,
                awards,
                shownScores,
                listState,
                onStreams,
                onSources,
                onOpen,
                playNow = playAsked && full, onPlayed = { playAsked = false }, network = network,
                anime = anime,
                relatedKitsu = relatedKitsu,
                holdText = holdText,
                episodeOrder = episodeOrder,
                onOpenProfile = openProfile,
            )
            failed -> EmptyState("Couldn't load this title", "None of your addons has details for it.")
            else -> Loading(Modifier.padding(top = 160.dp))
        }
        // TV: Big Picture's top bar sits over the page and the remote's Back key goes back.
        if (!app.harbor.android.perf.Perf.isTv) {
        // Past the hero, a solid bar keeps the page out from under the status bar and Back.
        // Tall enough on a tablet to sit behind its search box too, which is lower and taller than Back.
        // It fades out below, rather than cutting pictures off at a hard line.
        if (scrolled && HarborGlass.on) Box(Modifier.fillMaxWidth().glassPageTop().statusBarsPadding().height(if (tabletLayout()) 108.dp else 80.dp))
        else if (scrolled) Column {
            val bar = HarborColors.Canvas.copy(alpha = 0.97f)
            Box(Modifier.fillMaxWidth().background(bar).statusBarsPadding().height(if (tabletLayout()) 80.dp else 52.dp))
            Box(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(bar, bar.copy(alpha = 0f)))))
        }
        // Harbor's "← Back".
        Row(
            Modifier.statusBarsPadding().padding(start = 14.dp, top = 8.dp).glass(RoundedCornerShape(50), Color(0x66000000))
                .clickable(onClick = onBack).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(18.dp))
            Text("Back", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DetailBody(
    repository: Repository,
    meta: Meta,
    details: TmdbDetails?,
    awards: List<AwardEntry>,
    scores: List<Score>,
    listState: LazyListState,
    onStreams: (String, String) -> Unit,
    onSources: (String, String) -> Unit,
    onOpen: (Meta) -> Unit,
    playNow: Boolean = false,
    onPlayed: () -> Unit = {},
    network: String? = null,
    anime: AnimeExtra? = null,
    relatedKitsu: Map<Int, Int> = emptyMap(),
    /** The title, logo, genres and story are waiting for your language (see holdText). */
    holdText: Boolean = false,
    /** A TVDB ordering to show the episodes in; their ids (playback, watched, trackers) stay as aired. */
    episodeOrder: Map<Pair<Int, Int>, Pair<Int, Int>>? = null,
    onOpenProfile: (String) -> Unit,
) {
    var trailersOpen by remember(meta.id) { mutableStateOf(false) }
    val airedVideos = meta.videos.orEmpty()
    // The list shows the chosen ordering's numbers; Play/next and every id keep the aired ones.
    val videos = remember(airedVideos, episodeOrder) {
        if (episodeOrder.isNullOrEmpty()) airedVideos else airedVideos.map { v ->
            val shown = episodeOrder[(v.season ?: -1) to (v.episode ?: -1)] ?: return@map v
            v.copy(season = shown.first, episode = shown.second)
        }
    }
    // TMDB/OMDb text, ratings and air dates are per aired episode: look them up by the aired numbers, never the ordering's.
    val airedNumbers = remember(airedVideos) { airedVideos.associate { it.id to ((it.season ?: -1) to (it.episode ?: -1)) } }
    fun aired(v: Video): Pair<Int, Int> = airedNumbers[v.id] ?: ((v.season ?: -1) to (v.episode ?: -1))
    val isSeries = meta.type != "movie" && videos.isNotEmpty()
    // Season 0 holds specials; start on the first real season.
    val seasons = remember(videos) { videos.mapNotNull { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it })) }
    // Harbor's "Remember your place on show pages": the season you last looked at.
    val seasonPrefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("show-seasons", android.content.Context.MODE_PRIVATE)
    var season by rememberSaveable(meta.id) {
        val saved = if (HarborDisplay.settings.rememberSeason) seasonPrefs.getInt(meta.id, -1).takeIf { it in seasons } else null
        mutableStateOf(saved ?: seasons.firstOrNull())
    }
    var episodePage by rememberSaveable(meta.id, season) {
        mutableStateOf(seasonPrefs.getInt("page:${meta.id}:$season", 0))
    }
    val selectPage: (Int) -> Unit = { page ->
        episodePage = page
        seasonPrefs.edit().putInt("page:${meta.id}:$season", page).apply()
    }
    // The page can open on the poster's preview, before the episodes arrive: pick a season once they do.
    LaunchedEffect(seasons) {
        if (season !in seasons) season = (if (HarborDisplay.settings.rememberSeason) seasonPrefs.getInt(meta.id, -1).takeIf { it in seasons } else null) ?: seasons.firstOrNull()
    }
    val episodes = remember(videos, season, HarborDisplay.settings.episodesNewestFirst) {
        videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }
            .let { if (HarborDisplay.settings.episodesNewestFirst) it.reversed() else it }
    }
    // Coming back from the player moves this on.
    val watching by repository.continueWatching.collectAsState()
    val next = remember(meta.id, airedVideos, watching) { if (isSeries) nextEpisode(repository, meta, airedVideos) else null }
    val episodeQuery = rememberEpisodeQuery(meta.id)
    // Harbor's episode ratings: OMDb's real IMDb scores with a key, else TMDB's; one call per season.
    val omdbKey by repository.omdbKey.collectAsState()
    val tmdbKey by repository.tmdbKey.collectAsState()
    var hiddenRecommendations by remember(meta.id) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(details?.recommendations, details?.similar, HarborDisplay.settings.hideWatchedRecommendations, HarborDisplay.watchedIds, tmdbKey) {
        hiddenRecommendations = if (HarborDisplay.settings.hideWatchedRecommendations)
            app.harbor.android.data.Recommendations.watched(details?.let { it.recommendations + it.similar }.orEmpty(), HarborDisplay.watchedIds, tmdbKey)
        else emptySet()
    }
    val ratings = remember(meta.id) { androidx.compose.runtime.mutableStateMapOf<Int, Map<Int, String>>() }
    LaunchedEffect(meta.id, season, omdbKey, tmdbKey, details?.tmdbId) {
        val s = season ?: return@LaunchedEffect
        if (!isSeries || !HarborDisplay.settings.showEpisodeRating || ratings.containsKey(s)) return@LaunchedEffect
        val imdb = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        val fromOmdb = if (omdbKey != null && imdb != null) runCatching { Omdb.seasonRatings(omdbKey!!, imdb, s) }.getOrDefault(emptyMap()) else emptyMap()
        val found = fromOmdb.ifEmpty {
            val key = tmdbKey
            val tv = details?.tmdbId
            if (key != null && tv != null) runCatching { Tmdb.seasonRatings(key, tv, s) }.getOrDefault(emptyMap()).mapValues { TmdbRatingPrefix + it.value } else emptyMap()
        }
        if (found.isNotEmpty()) ratings[s] = found
    }
    // Harbor PC's episode stories in the description language (Settings → Details language), from TMDB.
    val episodeText = remember(meta.id) { androidx.compose.runtime.mutableStateMapOf<String, Map<Int, Pair<String?, String?>>>() }
    val textLanguage = Tmdb.descriptionLanguage
    LaunchedEffect(meta.id, season, tmdbKey, details?.tmdbId, textLanguage) {
        val s = season ?: return@LaunchedEffect
        val key = tmdbKey ?: return@LaunchedEffect
        val tv = details?.tmdbId?.takeIf { it > 0 } ?: return@LaunchedEffect
        if (!isSeries || !HarborDisplay.settings.showEpisodeDescription || episodeText.containsKey("$textLanguage|$s")) return@LaunchedEffect
        episodeText["$textLanguage|$s"] = runCatching { Tmdb.seasonEpisodeText(key, tv, s) }.getOrDefault(emptyMap())
    }
    // Some addons date a whole season with one placeholder (Cinemeta gives every episode of The
    // Office's first season 31 Jan 2001). Only then are TMDB's air dates used for that season.
    val airDates = remember(meta.id) { androidx.compose.runtime.mutableStateMapOf<Int, Map<Int, String>>() }
    LaunchedEffect(meta.id, season, tmdbKey, details?.tmdbId, episodeOrder) {
        val s = season ?: return@LaunchedEffect
        if (!isSeries || !episodeOrder.isNullOrEmpty() || airDates.containsKey(s)) return@LaunchedEffect
        val inSeason = videos.filter { it.season == s }
        if (inSeason.size < 2 || inSeason.mapNotNull { it.released?.take(10) }.let { d -> d.size < inSeason.size || d.distinct().size > 1 }) return@LaunchedEffect
        val key = tmdbKey ?: return@LaunchedEffect
        val tv = details?.tmdbId?.takeIf { it > 0 } ?: return@LaunchedEffect
        airDates[s] = runCatching { Tmdb.seasonAirDates(key, tv, s) }.getOrDefault(emptyMap())
    }
    // With an ordering, the season shown can hold episodes of other aired seasons: read those seasons too.
    LaunchedEffect(meta.id, season, episodeOrder, omdbKey, tmdbKey, details?.tmdbId, textLanguage) {
        if (!isSeries || episodeOrder.isNullOrEmpty()) return@LaunchedEffect
        val imdb = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
        val tv = details?.tmdbId?.takeIf { it > 0 }
        for (s in videos.filter { it.season == season }.map { aired(it).first }.filter { it >= 0 }.distinct()) {
            if (HarborDisplay.settings.showEpisodeRating && !ratings.containsKey(s)) {
                val fromOmdb = omdbKey?.takeIf { imdb != null }?.let { k -> runCatching { Omdb.seasonRatings(k, imdb!!, s) }.getOrDefault(emptyMap()) }.orEmpty()
                val found = fromOmdb.ifEmpty { tmdbKey?.takeIf { tv != null }?.let { k -> runCatching { Tmdb.seasonRatings(k, tv!!, s) }.getOrDefault(emptyMap()).mapValues { TmdbRatingPrefix + it.value } }.orEmpty() }
                if (found.isNotEmpty()) ratings[s] = found
            }
            val key = tmdbKey
            if (key != null && tv != null && HarborDisplay.settings.showEpisodeDescription && !episodeText.containsKey("$textLanguage|$s"))
                episodeText["$textLanguage|$s"] = runCatching { Tmdb.seasonEpisodeText(key, tv, s) }.getOrDefault(emptyMap())
        }
    }
    val englishText = textLanguage.substringBefore('-').equals("en", ignoreCase = true)
    val datedVideos = remember(videos, airDates.toMap()) {
        if (airDates.isEmpty()) videos else videos.map { v ->
            val date = aired(v).let { (s, e) -> airDates[s]?.get(e) } ?: return@map v
            v.copy(released = "${date}T00:00:00.000Z")
        }
    }
    val shownVideos = remember(datedVideos, episodeText.toMap(), textLanguage) {
        if (episodeText.isEmpty()) datedVideos else datedVideos.map { v ->
            val (name, story) = aired(v).let { (s, e) -> episodeText["$textLanguage|$s"]?.get(e) } ?: return@map v
            v.copy(
                // In another language TMDB's story wins; in English the addon's stays when it has one.
                overview = (if (englishText) v.overview?.takeIf { it.isNotBlank() && !app.harbor.android.data.EpisodeText.isPlaceholder(it) } else null) ?: story ?: v.overview,
                // The name only replaces a placeholder ("Episode 4"), or when you chose a language.
                title = if (app.harbor.android.data.EpisodeText.specificTitle(v.title ?: v.name, v.episode) == null || (!englishText && HarborDisplay.settings.metadataLanguage.isNotEmpty())) name ?: v.title else v.title,
            )
        }
    }
    // Harbor's community sections: Trakt comments (opt-in) and Letterboxd for films.
    val trackers by repository.trackers.collectAsState()
    // Where an anime streams, from Kitsu (Harbor's streamers); TMDB's providers cover the rest.
    var animeStreamers by remember(meta.id) { mutableStateOf<List<app.harbor.android.data.WatchProvider>>(emptyList()) }
    LaunchedEffect(meta.id) {
        meta.id.takeIf { it.startsWith("kitsu:") }?.split(':')?.getOrNull(1)?.let { animeStreamers = app.harbor.android.data.AnimeStreamers.forKitsu(it) }
    }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val letterboxdOn = HarborDisplay.settings.letterboxd.enabled && HarborDisplay.settings.showLetterboxdDetail
    if (trailersOpen) TrailersDialog(repository, meta, season) { trailersOpen = false }
    var comments by remember(meta.id) { mutableStateOf<List<app.harbor.android.data.TraktComment>>(emptyList()) }
    var letterboxdTried by remember(meta.id) { mutableStateOf(false) }
    var letterboxd by remember(meta.id) { mutableStateOf<app.harbor.android.data.LetterboxdFilm?>(null) }
    val imdbId = meta.id.substringBefore(':').takeIf { it.startsWith("tt") }
    // Episode ratings heatmap: Harbor's all-season IMDb scores merged with per-season OMDb/TMDB and addon ratings.
    var resolvedHeatmapImdb by remember(meta.id, imdbId) { mutableStateOf(imdbId ?: AnimeInfo.cachedImdb(meta.id)) }
    LaunchedEffect(meta.id, imdbId, tmdbKey) {
        if (resolvedHeatmapImdb != null || !isSeries) return@LaunchedEffect
        resolvedHeatmapImdb = when {
            meta.id.substringBefore(':') in setOf("kitsu", "mal", "anilist") -> AnimeInfo.ids(meta.id)?.imdb
            tmdbKey != null -> runCatching { Tmdb.imdbId(tmdbKey!!, meta) }.getOrNull()
            else -> null
        }
    }
    var harborEpisodeRatings by remember(meta.id, resolvedHeatmapImdb) { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(resolvedHeatmapImdb, isSeries) {
        val tt = resolvedHeatmapImdb ?: return@LaunchedEffect
        if (!isSeries) return@LaunchedEffect
        val loaded = runCatching { app.harbor.android.data.HarborImdb.episodes(tt) }.getOrDefault(emptyMap())
        if (loaded.isNotEmpty()) harborEpisodeRatings = loaded
    }
    val shelves by repository.shelves.collectAsState()
    val heatmapRatings = remember(airedVideos, ratings.toMap(), harborEpisodeRatings) {
        buildMap<String, Double> {
            for (v in airedVideos) {
                val s = v.season ?: continue
                val e = v.episode ?: continue
                val r = v.rating?.removePrefix(TmdbRatingPrefix)?.toDoubleOrNull()
                if (r != null && r.isFinite() && r > 0.0 && r <= 10.0) put("$s:$e", r)
            }
            for ((s, map) in ratings) {
                for ((e, raw) in map) {
                    val r = raw.removePrefix(TmdbRatingPrefix).toDoubleOrNull()
                    if (r != null && r.isFinite() && r > 0.0 && r <= 10.0) put("$s:$e", r)
                }
            }
            putAll(harborEpisodeRatings)
        }
    }
    val heatmapEpisodeInfo = remember(shownVideos, airedNumbers, details?.backdrop, meta.background) {
        val fallback = details?.backdrop ?: meta.background
        buildMap<String, EpisodeHeatmapEpisodeInfo> {
            for (v in shownVideos) {
                val (s, e) = aired(v)
                if (s < 0 || e < 1) continue
                put(
                    "$s:$e",
                    EpisodeHeatmapEpisodeInfo(
                        title = v.title ?: v.name,
                        thumbnail = v.thumbnail,
                        fallbackThumbnail = fallback,
                        released = v.released,
                        video = v,
                    ),
                )
            }
        }
    }
    val isAnimeEntry = meta.id.substringBefore(':') in setOf("kitsu", "mal", "anilist")
    val heatmapWatchedEpisodes = remember(airedVideos, shelves.watched, isAnimeEntry, meta.id) {
        if (isAnimeEntry) {
            val watchedKeys = buildSet {
                for (v in airedVideos) {
                    if (v.id in shelves.watched) {
                        val s = v.season ?: 1
                        val e = v.episode ?: continue
                        add("$s:$e")
                    }
                }
            }
            val rows = airedVideos.mapNotNull { v ->
                val e = v.episode ?: return@mapNotNull null
                val s = v.season ?: 1
                app.harbor.android.data.AnimeWatchedRow(
                    owner = meta.id,
                    season = s,
                    episode = e,
                    imdbSeason = s,
                    imdbEpisode = e,
                    imdbMapped = false,
                )
            }
            app.harbor.android.data.EpisodeHeatmapUtils.animeWatchedImdbKeys(
                rows,
                mapOf(meta.id to app.harbor.android.data.ManualWatchedKeys(watched = watchedKeys)),
            )
        } else {
            buildSet {
                for (v in airedVideos) {
                    if (v.id in shelves.watched) {
                        val s = v.season ?: continue
                        val e = v.episode ?: continue
                        add("$s:$e")
                    }
                }
            }
        }
    }
    val heatmapWatchedComplete = remember(heatmapRatings, heatmapWatchedEpisodes) {
        heatmapRatings.isNotEmpty() && heatmapRatings.keys.all { it in heatmapWatchedEpisodes }
    }
    var pendingHeatmapJump by remember(meta.id) { mutableStateOf<app.harbor.android.data.HeatmapJump?>(null) }
    val episodeStripState = rememberLazyListState()
    val jumpToHeatmapEpisode: (Int, Int) -> Unit = { targetSeason, targetEpisode ->
        val target = shownVideos.firstOrNull { aired(it) == (targetSeason to targetEpisode) }
            ?: shownVideos.firstOrNull { it.season == targetSeason && it.episode == targetEpisode }
        if (target != null) {
            episodeQuery.value = null
            val destSeason = target.season
            if (destSeason != null && destSeason != season) {
                season = destSeason
                seasonPrefs.edit().putInt(meta.id, destSeason).apply()
            }
            val inTargetSeason = shownVideos.filter { it.season == destSeason }.sortedBy { it.episode ?: 0 }
                .let { if (HarborDisplay.settings.episodesNewestFirst) it.reversed() else it }
            val idx = inTargetSeason.indexOfFirst { it.id == target.id }
            if (idx >= 0) {
                val destPage = idx / app.harbor.android.data.EpisodePages.SIZE
                if (destPage != episodePage) selectPage(destPage)
            }
            pendingHeatmapJump = app.harbor.android.data.HeatmapJump(
                season = targetSeason,
                episode = targetEpisode,
                nonce = (pendingHeatmapJump?.nonce ?: 0) + 1,
            )
        }
    }
    val showTraktComments = HarborDisplay.settings.showTraktComments
    val tvComments = app.harbor.android.perf.Perf.isTv
    val commentTarget = if (showTraktComments && !tvComments && anime == null && !app.harbor.android.data.AnimeDetect.isAnime(meta))
        app.harbor.android.data.TraktCommentApi.title(meta, imdbId, details?.tmdbId) else null
    val commentActions = if (commentTarget != null) rememberTraktCommentInteractions(repository) else null
    val commentProfile by repository.activeProfile.collectAsState()
    val commentContext = androidx.compose.ui.platform.LocalContext.current
    val commentCache = remember(commentContext) { DetailTraktCommentCache(commentContext) }
    val commentCacheKey = if (commentTarget != null && trackers.trakt?.user != null) {
        listOf(commentProfile?.id, trackers.trakt?.user, commentTarget.kind, commentTarget.imdb, commentTarget.tmdb).joinToString("|")
    } else null
    var postedComments by remember(commentTarget, commentActions, commentCacheKey) { mutableStateOf(commentCache.load(commentCacheKey)) }
    var deletedComments by remember(commentTarget, commentActions) { mutableStateOf(emptySet<Long>()) }
    var commentError by remember(commentTarget, commentActions) { mutableStateOf<String?>(null) }
    var commentsLoading by remember(commentTarget, commentActions) { mutableStateOf(false) }
    var commentsRetry by remember(commentTarget, commentActions) { mutableStateOf(0) }
    var commentSort by remember(commentTarget, commentActions) { mutableStateOf("likes") }
    var commentPage by remember(commentTarget, commentActions) { mutableStateOf(1) }
    var commentsHasMore by remember(commentTarget, commentActions) { mutableStateOf(false) }
    var commentsLoadingMore by remember(commentTarget, commentActions) { mutableStateOf(false) }
    var connectComments by remember(meta.id) { mutableStateOf(false) }
    if (connectComments && !tvComments) TrackerModal("Connect Trakt", { connectComments = false }) {
        val settings by repository.settings.collectAsState()
        TrackersPanel(repository, settings, repository::updateSettings, Tracker.Trakt)
    }
    // PC views/detail/trakt-comments.tsx: sort resets the page; subsequent pages append by id.
    LaunchedEffect(meta.id, showTraktComments, commentTarget, commentActions, commentsRetry, commentSort, commentPage) {
        if (commentPage == 1) comments = emptyList()
        if (!showTraktComments) return@LaunchedEffect
        if (tvComments) {
            val imdb = imdbId ?: return@LaunchedEffect
            comments = app.harbor.android.data.Reviews.trakt(imdb, meta.type == "movie", trackers.trakt?.clientId)
        } else if (commentTarget != null && commentActions != null) {
            commentsLoading = commentPage == 1
            commentsLoadingMore = commentPage > 1
            commentError = null
            try {
                val loaded = if (commentActions.connected) commentActions.signedIn {
                    app.harbor.android.data.Reviews.traktTitle(it, commentTarget, commentSort, commentPage)
                } else app.harbor.android.data.Reviews.traktTitle(app.harbor.android.data.Reviews.publicTrakt(trackers.trakt?.clientId), commentTarget, commentSort, commentPage)
                comments = (if (commentPage == 1) loaded else comments + loaded).distinctBy { it.id }
                commentsHasMore = loaded.size >= 20
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                commentError = app.harbor.android.data.TraktCommentApi.errorMessage(e, "Couldn't load comments.")
            } finally {
                commentsLoading = false
                commentsLoadingMore = false
            }
        }
    }
    val hasTraktComments = comments.isNotEmpty() || postedComments.isNotEmpty()
    if (commentActions?.connected == true && hasTraktComments) LaunchedEffect(commentActions) {
        if (commentActions.initialLikes == null) commentActions.loadLikes()
    }
    LaunchedEffect(meta.id, letterboxdOn) {
        val imdb = imdbId ?: return@LaunchedEffect
        if (letterboxdOn && meta.type == "movie") { letterboxd = app.harbor.android.data.Reviews.letterboxd(imdb); letterboxdTried = true }
    }
    // AniList's forum threads on anime pages, when "Show AniList comments" is on.
    var anilistThreads by remember(meta.id) { mutableStateOf<List<app.harbor.android.data.AniList.Thread>>(emptyList()) }
    LaunchedEffect(meta.id, anime?.anilistId, HarborDisplay.settings.showAnilistComments) {
        val id = anime?.anilistId ?: return@LaunchedEffect
        if (HarborDisplay.settings.showAnilistComments) anilistThreads = runCatching { app.harbor.android.data.AniList.threads(id) }.getOrDefault(emptyList())
    }
    val play: () -> Unit = {
        if (isSeries) next?.let { onStreams(it.id, "${meta.name} · ${episodeLabel(it)}") } else onStreams(meta.id, meta.name)
    }
    LaunchedEffect(playNow, next?.id) { if (playNow && (!isSeries || next != null)) { onPlayed(); play() } }

    // Harbor's Season Explorer: with a TVDB or TMDB key, or Harbor's TVDB service for anime.
    val providerKeys by repository.providerKeys.collectAsState()
    val tvdbKey = providerKeys[ProviderKey.TVDB]
    val animeId = meta.id.substringBefore(':') in setOf("kitsu", "mal", "anilist")
    // An anime entry's own seasons only line up with TheTVDB's when the addon numbers them that way.
    val allowProxy = animeId && seasons.count { it >= 1 } >= 2
    val showExplorer = isSeries && HarborDisplay.settings.tvdbSeasonExplorer && seasons.any { it >= 1 } &&
        (tvdbKey != null || (tmdbKey != null && details?.tmdbId?.let { it > 0 } == true) || allowProxy)
    val explorer = rememberSeasonExplorer(meta, details, seasons, season, showExplorer, tvdbKey, tmdbKey, allowProxy)
    // Only the phone's season explorer and episode list use it; a TV doesn't pay for it on every update.
    val seasonList = if (app.harbor.android.perf.Perf.isTv) emptyList() else seasonItems(seasons, videos, details, if (showExplorer) explorer else null)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // TV: Harbor PC's Big Picture title page (ui/tv/TvDetail.kt) over the title's ambient backdrop.
        val tv = app.harbor.android.perf.Perf.isTv
        val wide = maxWidth >= 720.dp && sideRailLayout()
        val side = if (tv) app.harbor.android.ui.tv.TvInsets.Gutter else if (wide) 48.dp else 20.dp
        val heroHeight = if (wide) (maxHeight * 0.78f).coerceAtMost(680.dp) else (maxHeight * 0.68f).coerceIn(420.dp, 620.dp)
        // A phone held upright: the poster page (the user's pick); the sections below stay one page.
        val phonePage = !tv && !wide && maxWidth < maxHeight
        // An upright tablet: the wide art (4:3) and room under it for the buttons.
        val tabletPage = phonePage && tabletLayout()
        // Remembered, not rebuilt: a new list on every update (a score, a rating, Continue watching)
        // made each row below compose again, which a TV feels as a stutter while you move.
        val cast = remember(details?.cast, meta) { details?.cast?.takeIf { it.isNotEmpty() } ?: meta.castNames.map { CastMember(it, null, null) } }
        val crew = remember(meta, details) { crewOf(meta, details) }
        val hideWatched = HarborDisplay.settings.hideWatchedRecommendations
        // Read only when it matters, so marking something watched doesn't redraw a page that shows it all.
        val watchedIds = if (hideWatched) HarborDisplay.watchedIds else emptySet()
        val recommendations = remember(details?.recommendations, hideWatched, watchedIds, hiddenRecommendations) {
            details?.recommendations?.filterNot { hideWatched && (it.id in watchedIds || it.id in hiddenRecommendations) }.orEmpty()
        }
        val similar = remember(details?.similar, hideWatched, watchedIds, hiddenRecommendations) {
            details?.similar?.filterNot { hideWatched && (it.id in watchedIds || it.id in hiddenRecommendations) }.orEmpty()
        }
        val providers = remember(details?.watchOn, animeStreamers) { details?.watchOn.orEmpty().ifEmpty { animeStreamers } }
        val canon = remember(imdbId, meta.type) { app.harbor.android.data.Curated.canon(imdbId, meta.type != "movie") }
        val titles = remember(anime, meta.name) { anime?.let { animeTitles(it, meta.name) }.orEmpty() }
        val info = remember(meta, details, anime, app.harbor.android.i18n.I18n.code) { infoOf(meta, details) + animeInfo(anime, details) }
        // The screen, not this box: the page can be measured shorter while it settles in.
        val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat()
        val unit = (screenH / 540f).coerceIn(0.8f, 2.2f)
        val tvPlay = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(pendingHeatmapJump) {
            val jump = pendingHeatmapJump ?: return@LaunchedEffect
            kotlinx.coroutines.yield()
            val target = shownVideos.firstOrNull { aired(it) == (jump.season to jump.episode) }
                ?: shownVideos.firstOrNull { it.season == jump.season && it.episode == jump.episode }
            if (target != null) {
                if (tv) {
                    runCatching { listState.animateScrollToItem(1) }
                } else {
                    var before = 1 // hero
                    if ((details?.overview ?: meta.description)?.takeIf { !holdText } != null) before++
                    if (anime?.nextAiring != null) before++
                    if (providers.isNotEmpty()) before++
                    if (crew.isNotEmpty()) before++
                    if (showExplorer) before++
                    val inTargetSeason = shownVideos.filter { it.season == target.season }.sortedBy { it.episode ?: 0 }
                        .let { if (HarborDisplay.settings.episodesNewestFirst) it.reversed() else it }
                    val idxInPage = app.harbor.android.data.EpisodePages.slice(inTargetSeason, episodePage).indexOfFirst { it.id == target.id }
                    if (idxInPage >= 0) {
                        when (HarborDisplay.settings.episodeLayout) {
                            "strip" -> {
                                runCatching { listState.animateScrollToItem(before + 1) }
                                runCatching { episodeStripState.animateScrollToItem(idxInPage) }
                            }
                            "grid" -> {
                                val cols = if (wide) 3 else 2
                                runCatching { listState.animateScrollToItem(before + 1 + idxInPage / cols) }
                            }
                            else -> runCatching { listState.animateScrollToItem(before + 1 + idxInPage) }
                        }
                    } else {
                        runCatching { listState.animateScrollToItem(before) }
                    }
                }
            }
            pendingHeatmapJump = null
        }
        androidx.compose.runtime.CompositionLocalProvider(app.harbor.android.ui.tv.LocalUnit provides unit) {
        if (tv) {
            // One Meta per backdrop, so the page's other updates (ratings, cast, episodes) don't redraw it.
            val art = details?.backdrop ?: meta.background ?: meta.poster
            val ambient = remember(meta.id, art) { meta.copy(background = art) }
            app.harbor.android.ui.tv.TvAmbient(ambient)
        }
        val pageScroll = with(androidx.compose.ui.platform.LocalDensity.current) {
            remember(unit) { app.harbor.android.ui.tv.tvPageScroll((110 * unit).dp.toPx(), (48 * unit).dp.toPx()) }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (if (tv) pageScroll else androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current),
        ) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 26.dp else 30.dp)) {
            item(key = "hero") {
                if (tv) app.harbor.android.ui.tv.TvHeroFocusRoot(listState) {
                    val uri = LocalUriHandler.current
                    val playLabel = when {
                        isSeries && next != null && repository.resumeFor(next.id, meta.id) > 0 -> "Resume S${next.season}:E${next.episode}"
                        isSeries && next != null -> "Play S${next.season}:E${next.episode}"
                        repository.resumeFor(meta.id, meta.id) > 0 -> "Resume"
                        else -> "Play"
                    }
                    val tvScores = remember(meta.imdbRating, scores) {
                        buildList {
                            meta.imdbRating?.takeIf { it.isNotBlank() }?.let { add("IMDb" to it) }
                            scores.filter { it.source != "IMDb" }.forEach { add(it.source to it.value) }
                        }
                    }
                    val facts = remember(meta, details, isSeries, holdText) {
                        listOfNotNull(
                            meta.year,
                            if (isSeries) meta.videos.orEmpty().mapNotNull { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" }
                            else (details?.runtimeMinutes?.let { "$it min" } ?: meta.runtime),
                            (details?.genres?.takeIf { it.isNotEmpty() } ?: meta.genres.orEmpty()).take(3).takeIf { it.isNotEmpty() && !holdText }?.joinToString(", "),
                        )
                    }
                    app.harbor.android.ui.tv.TvDetailHero(
                        meta, details?.logo ?: meta.logoUrl, details?.tagline, tvScores, facts, details?.overview ?: meta.description, holdText,
                        height = (screenH * 0.72f).dp, awards = awards, keyNote = tmdbKey == null,
                    ) { readMore ->
                        app.harbor.android.ui.tv.TvHeroActions(
                            repository, meta, details, isSeries, playLabel, repository.progressFor(if (isSeries) next?.id ?: meta.id else meta.id, meta.id), play,
                            sources = { onSources(meta.id, meta.name) },
                            trailer = { trailersOpen = true },
                            trailerOpen = trailersOpen,
                            prepareTrailer = { app.harbor.android.data.Trailers.prepare(meta, repository.tmdbKey.value, repository.metaAddons(), season, app.harbor.android.data.Trailers.height(HarborDisplay.settings.trailerQuality)) },
                            playFocus = tvPlay, readMore = readMore,
                        )
                    }
                    LaunchedEffect(Unit) { runCatching { tvPlay.requestFocus() } }
                } else if (phonePage) PhoneHero(repository, meta, details, awards, scores, if (tabletPage) maxWidth * 0.94f else (maxWidth * 1.5f).coerceIn(460.dp, maxHeight * 0.84f), tabletPage, side, isSeries, next, play, holdText,
                    download = { onStreams(meta.id, meta.name) },
                    reviewTarget = app.harbor.android.data.HarborReviews.target(meta, meta.id.takeIf { it.matches(Regex("tt\\d+")) }, details?.tmdbId),
                    onOpenProfile = onOpenProfile,
                ) else Hero(repository, meta, details, awards, scores, heroHeight, side, wide, isSeries, next, play, holdText, short = wide && maxHeight < 560.dp,
                    download = { onStreams(meta.id, meta.name) },
                    reviewTarget = app.harbor.android.data.HarborReviews.target(meta, meta.id.takeIf { it.matches(Regex("tt\\d+")) }, details?.tmdbId),
                    onOpenProfile = onOpenProfile,
                )
            }
            // TV: Big Picture's episode strip comes straight after the hero (bp-detail's row order).
            if (tv && isSeries && seasons.isNotEmpty()) item(key = "tv-episodes") {
                val counts = remember(videos) { videos.groupingBy { it.season ?: -1 }.eachCount() }
                app.harbor.android.ui.tv.TvEpisodes(
                    seasons, counts, season,
                    onSeason = { season = it; seasonPrefs.edit().putInt(meta.id, it).apply() },
                    // The phone's list (TMDB air dates over placeholder ones), not the addon's raw dates.
                    episodes = remember(shownVideos, season, HarborDisplay.settings.episodesNewestFirst) {
                        shownVideos.filter { it.season == season }.sortedBy { it.episode ?: 0 }.let { if (HarborDisplay.settings.episodesNewestFirst) it.reversed() else it }
                    },
                    backdrop = details?.backdrop ?: meta.background,
                    rating = { video ->
                        aired(video).let { (s, e) ->
                            ratings[s]?.get(e) ?: harborEpisodeRatings["$s:$e"]?.let { "%.1f".format(Locale.US, it) }
                        } ?: video.rating?.takeIf { it.isNotBlank() && it != "0" }
                    },
                    onPlay = { video -> onStreams(video.id, "${meta.name} · ${episodeLabel(video)}") },
                    reviewMeta = meta,
                    page = episodePage, onPage = selectPage, next = next,
                    watched = { it.id in shelves.watched }, progress = { repository.progressFor(it.id, meta.id) },
                )
            }
            if (tv && isSeries && seasons.isNotEmpty()) item(key = "tv-episode-heatmap") {
                EpisodeHeatmapSection(
                    repository = repository,
                    meta = meta,
                    ratings = heatmapRatings,
                    imdbId = resolvedHeatmapImdb,
                    episodeInfo = heatmapEpisodeInfo,
                    watchedComplete = heatmapWatchedComplete,
                    watchedEpisodes = heatmapWatchedEpisodes,
                    runtimeScope = meta.id,
                    side = side,
                    onScrollToEpisode = jumpToHeatmapEpisode,
                )
            }
            if (!tv) (details?.overview ?: meta.description)?.takeIf { !holdText }?.let { synopsis ->
                item(key = "synopsis") { Synopsis(synopsis, details?.tagline, side) }
            }
            anime?.nextAiring?.let { (at, ep) -> item(key = "airing") { AnimeAiringBanner(at, ep, side) } }
            // Watch on: TMDB's providers for your region; for anime, Kitsu's streaming links.
            if (providers.isNotEmpty()) {
                if (tv) item(key = "watch") { app.harbor.android.ui.tv.TvWatchOnRow(providers) { uri.openUri(it) } }
                else item(key = "watch") {
                    Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Eyebrow("Watch on")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            providers.take(8).forEach { provider ->
                                val mark = app.harbor.android.data.ServiceLogos.logo(provider.name)
                                if (mark != null || provider.logo == null) {
                                    // Harbor's streaming-links chip: the service's own mark, else its name in brand colour.
                                    val brand = Color(app.harbor.android.data.ServiceLogos.brand(provider.name))
                                    Box(
                                        Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Tint.copy(alpha = 0.059f))
                                            .border(1.dp, brand.copy(alpha = 0.13f), RoundedCornerShape(12.dp))
                                            .then(if (provider.url != null) Modifier.clickable { uri.openUri(provider.url) } else Modifier)
                                            .padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (mark != null) AsyncImage(mark, provider.name, contentScale = ContentScale.Fit, colorFilter = if (app.harbor.android.data.ServiceLogos.darkMark(provider.name)) androidx.compose.ui.graphics.ColorFilter.tint(HarborColors.Ink) else null, modifier = Modifier.height(18.dp).widthIn(max = 110.dp))
                                        else Text(provider.name, color = brand, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    return@forEach
                                }
                                Row(
                                    Modifier.glass(RoundedCornerShape(50), HarborColors.Surface)
                                        .then(if (provider.url != null) Modifier.clickable { uri.openUri(provider.url) } else Modifier)
                                        .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(Modifier.size(34.dp).clip(CircleShape).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                                        provider.logo?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                                            ?: Text(provider.name.take(1), color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Text(provider.name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
            if (crew.isNotEmpty()) item(key = "crew") { if (tv) app.harbor.android.ui.tv.TvCrewRow(crew) else CrewGrid(crew, if (wide) 3 else 2, side) }
            if (showExplorer && !tv) {
                item(key = "season-explorer") {
                    SeasonExplorer(seasonList, explorer, season, meta.background, side, wide) { season = it; seasonPrefs.edit().putInt(meta.id, it).apply() }
                }
            }
            if (isSeries && seasons.isNotEmpty() && !tv) {
                // Harbor's episode section: the season's tools, then each episode as a row of this list.
                episodesSection(
                    episodeQuery, repository, meta, shownVideos, seasons, season,
                    onSeason = { season = it; seasonPrefs.edit().putInt(meta.id, it).apply() },
                    side = side,
                    wide = wide,
                    next = next,
                    rating = { video ->
                        aired(video).let { (s, e) ->
                            ratings[s]?.get(e) ?: harborEpisodeRatings["$s:$e"]?.let { "%.1f".format(Locale.US, it) }
                        } ?: video.rating?.takeIf { it.isNotBlank() && it != "0" }
                    },
                    onPlay = { video -> onStreams(video.id, "${meta.name} · ${episodeLabel(video)}") },
                    set = repository::updateSettings,
                    listGap = 30.dp,
                    seasonItems = seasonList,
                    page = episodePage, onPage = selectPage,
                    stripState = episodeStripState,
                )
                item(key = "episode-heatmap") {
                    EpisodeHeatmapSection(
                        repository = repository,
                        meta = meta,
                        ratings = heatmapRatings,
                        imdbId = resolvedHeatmapImdb,
                        episodeInfo = heatmapEpisodeInfo,
                        watchedComplete = heatmapWatchedComplete,
                        watchedEpisodes = heatmapWatchedEpisodes,
                        runtimeScope = meta.id,
                        side = side,
                        onScrollToEpisode = jumpToHeatmapEpisode,
                    )
                }
            }
            if (cast.isNotEmpty()) item(key = "cast") { if (tv) app.harbor.android.ui.tv.TvCastRow(cast) else CastRail(cast, details?.castCount?.takeIf { it > 0 } ?: cast.size, side, wide) }
            anime?.characters?.takeIf { it.isNotEmpty() }?.let { item(key = "characters") { AnimeCharactersRail(it, side, wide, repository) } }
            // PC's place for it. Big Picture has none, so a TV doesn't either.
            if (!tv && (meta.type == "movie" || meta.type == "series")) item(key = "advisory") {
                ContentAdvisorySection(repository, meta, Modifier.padding(horizontal = side))
            }
            recommendations.takeIf { it.isNotEmpty() }?.let { item(key = "more") { if (tv) app.harbor.android.ui.tv.TvPosterRow("More Like This", it, onOpen) else Rail("More Like This", it, onOpen) } }
            similar.takeIf { it.isNotEmpty() }?.let { item(key = "also") { if (tv) app.harbor.android.ui.tv.TvPosterRow("You Might Also Like", it, onOpen) else Rail("You Might Also Like", it, onOpen) } }
            anime?.related?.takeIf { it.isNotEmpty() }?.let { nodes ->
                item(key = "related") {
                    AnimeRelatedRail(nodes, relatedKitsu, side) { node, kitsu ->
                        onOpen(Meta(id = "kitsu:$kitsu", type = if (node.format == "Movie") "movie" else "series", name = node.title, poster = node.poster))
                    }
                }
            }
            if (details != null && (details.backdrops.isNotEmpty() || details.posters.isNotEmpty())) {
                item(key = "media") { MediaGallery(details, side, wide) }
            }
            if (awards.isNotEmpty()) item(key = "awards") { if (tv) app.harbor.android.ui.tv.TvAwardsRow(awards) else AwardsSection(awards, side) }
            if (canon.isNotEmpty()) item(key = "canon") { CanonSection(canon, side) }
            if (titles.isNotEmpty()) item(key = "titles") { Titled("Titles", titles, if (wide) 3 else 2, side) }
            if (info.isNotEmpty()) item(key = "info") { Information(info, if (wide) 3 else 2, side) }
            anime?.statusDistribution?.takeIf { it.isNotEmpty() }?.let { item(key = "stats") { AnimeStats(it, side) } }
            // Harbor members' reviews and ratings (PC 1.0.4), above the other sites' comments.
            if (tv && (meta.type == "movie" || meta.type == "series")) item(key = "harbor-reviews") {
                HarborReviewsSection(repository, meta, imdbId, side)
            }
            val canRateOnTrakt = !tv && anime == null && !app.harbor.android.data.AnimeDetect.isAnime(meta) &&
                (imdbId != null || (details?.tmdbId ?: 0) > 0 || meta.id.startsWith("tmdb:")) && trackers.trakt?.accessToken != null
            if (showTraktComments && (commentTarget != null || (tvComments && comments.isNotEmpty()) ||
                    (!tvComments && anime == null && !app.harbor.android.data.AnimeDetect.isAnime(meta)))) {
                item(key = "trakt") {
                    val rating: (@Composable () -> Unit)? = if (canRateOnTrakt) {
                        { TraktPersonalRating(repository, meta, imdbId, details?.tmdbId, compact = true) }
                    } else null
                    val kind = if (meta.type == "movie") "movies" else "shows"
                    val link = if (imdbId != null) {
                        if (tvComments) "https://trakt.tv/$kind/$imdbId" else "https://app.trakt.tv/$kind/$imdbId?mode=media"
                    }
                        else "https://trakt.tv/search/tmdb/${commentTarget?.tmdb ?: details?.tmdbId?.takeIf { it > 0 } ?: meta.id.substringAfterLast(':')}?id_type=${if (kind == "movies") "movie" else "show"}"
                    val visibleComments = (postedComments + comments).distinctBy { it.id }.filterNot { it.id in deletedComments }
                    TraktCommentsSection(
                        visibleComments, link, side, rating, commentActions, commentTarget,
                        error = commentError, loading = commentsLoading, onRetry = { commentsRetry++ },
                        onPost = { postedComments = (listOf(it) + postedComments).distinctBy { c -> c.id }; commentCache.save(commentCacheKey, postedComments) },
                        onDelete = { id ->
                            deletedComments = deletedComments + id
                            postedComments = postedComments.filterNot { it.id == id }
                            commentCache.save(commentCacheKey, postedComments)
                        },
                        sort = commentSort,
                        onSort = {
                            if (commentSort != it) {
                                commentSort = it
                                commentPage = 1
                                comments = emptyList()
                                commentsLoading = true
                                commentsHasMore = false
                                commentError = null
                            }
                        },
                        hasMore = commentsHasMore, loadingMore = commentsLoadingMore,
                        onLoadMore = { if (!commentsLoadingMore) { commentsLoadingMore = true; commentPage++ } },
                        onConnect = { connectComments = true },
                        unavailableReason = if (!tvComments && commentTarget == null) "Could not identify this title on Trakt." else null,
                    )
                }
            }
            // A TV has no use for a section that only says it couldn't load.
            if (letterboxdOn && letterboxdTried && imdbId != null && (letterboxd != null || !app.harbor.android.perf.Perf.isTv)) {
                item(key = "letterboxd") { LetterboxdSection(letterboxd, imdbId, side) }
            }
            if (HarborDisplay.settings.showAnilistComments && anilistThreads.isNotEmpty()) {
                item(key = "anilist-comments") { AniListThreadsSection(anilistThreads, "https://anilist.co/anime/${anime?.anilistId}/discussions", side) }
            }
        }
        }
        if (tv) app.harbor.android.ui.tv.HintBar(Modifier.align(Alignment.BottomEnd), TvDetailHints)
        }
    }
}

private val TvDetailHints = listOf("OK" to "Select", "Back" to "Back")

// ---------------- Hero ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(
    repository: Repository,
    meta: Meta,
    details: TmdbDetails?,
    awards: List<AwardEntry>,
    scores: List<Score>,
    height: Dp,
    side: Dp,
    wide: Boolean,
    isSeries: Boolean,
    next: Video?,
    play: () -> Unit,
    holdText: Boolean,
    /**
     * A wide but short screen (a phone held sideways): the hero grows to fit under the top bar, and the
     * awards sit in the column, where a fixed height pushed the title under the search bar and the
     * awards badge over the facts.
     */
    short: Boolean = false,
    /** Opens the sources, whose cards download (Harbor's download button on films). */
    download: () -> Unit,
    /** See reviews, on the buttons' line on a wide screen. */
    reviews: @Composable () -> Unit = {},
    /** The rate button opens this title's reviews sheet with your stars on top. */
    reviewTarget: app.harbor.android.data.HarborReviews.Target? = null,
    onOpenProfile: (String) -> Unit = {},
) {
    val uri = LocalUriHandler.current
    var trailersOpen by remember(meta.id) { mutableStateOf(false) }
    if (trailersOpen) TrailersDialog(repository, meta, next?.season) { trailersOpen = false }
    Box(Modifier.fillMaxWidth().then(if (short) Modifier.heightIn(min = height) else Modifier.height(height))) {
        AsyncImage(
            model = details?.backdrop ?: meta.background ?: meta.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Harbor's detail trailer: plays over the backdrop after a moment.
        HeroTrailer(meta, HarborDisplay.settings.detailTrailerAutoplay, youtubeId = meta.trailerYouTube ?: details?.trailerYouTube, underStatusBar = true, alternatives = true)
        // Harbor's scrims: down into the page, and from the left behind the text.
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.45f to Color.Transparent, 1f to HarborColors.Canvas)))
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to HarborColors.Canvas.copy(alpha = 0.8f), if (wide) 0.55f to Color.Transparent else 0.9f to HarborColors.Canvas.copy(alpha = 0.2f))))
        PageFade(Modifier.matchParentSize())
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = side, end = side, bottom = 8.dp, top = if (short) 96.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val logo = details?.logo ?: meta.logoUrl
            // Waiting for your language: the title's space, empty, rather than the English one for a moment.
            if (holdText) Box(Modifier.height(if (wide) 120.dp else 92.dp))
            else if (logo != null) {
                var failed by remember(logo) { mutableStateOf(false) }
                if (!failed) {
                    val tone = rememberToneLogo(logo)
                    AsyncImage(
                        tone.request,
                        meta.name,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        colorFilter = tone.filter,
                        onSuccess = tone.onSuccess,
                        onError = { failed = true },
                        modifier = Modifier.heightIn(max = if (wide) 120.dp else 92.dp).widthIn(max = if (wide) 520.dp else 300.dp),
                    )
                } else HeroTitle(meta.name, wide)
            } else HeroTitle(meta.name, wide)

            FlowRow(Modifier.widthIn(max = 760.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                meta.year?.let { Fact(it) }
                meta.imdbRating?.takeIf { it.isNotBlank() }?.let { rating ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.align(Alignment.CenterVertically).glass(RoundedCornerShape(50), HarborColors.Canvas.copy(alpha = 0.851f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Box(Modifier.clip(RoundedCornerShape(3.dp)).background(Color(0xFFF5C518)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                            Text("IMDb", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                        Text(rating, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
                scores.filter { it.source != "IMDb" }.forEach { score -> Fact(
                    when (score.source) {
                        "Rotten Tomatoes" -> "🍅 ${score.value}"
                        "Audience" -> "🍿 ${score.value}"
                        else -> "${score.source} ${score.value}"
                    },
                ) }
                if (isSeries) meta.videos.orEmpty().mapNotNull { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 }?.let { Fact(if (it == 1) "1 season" else "$it seasons") }
                else (details?.runtimeMinutes?.let { "$it min" } ?: meta.runtime)?.let { Fact(it) }
                contentRating(meta, details)?.let { Fact(it) }
                if (!holdText) (details?.genres?.takeIf { it.isNotEmpty() } ?: meta.genres.orEmpty()).take(3).forEach { Fact(it) }
            }

            AccoladePills(meta.id.substringBefore(':').takeIf { it.startsWith("tt") })
            if (!isSeries) details?.movieReleases?.let { MovieReleaseCountdowns(it) }
            HeroAwards(awards, Modifier.widthIn(max = 760.dp))
            // The buttons have the page's whole width, as on PC: the trackers show beside Save while there's room.
            HeroActions(
                repository, meta, details, isSeries, wide,
                playLabel = when {
                    isSeries && next != null && repository.resumeFor(next.id, meta.id) > 0 -> "Resume S${next.season}:E${next.episode}"
                    isSeries && next != null -> "Play S${next.season}:E${next.episode}"
                    repository.resumeFor(meta.id, meta.id) > 0 -> "Resume"
                    else -> "Play"
                },
                play = play,
                trailer = { trailersOpen = true },
                prepareTrailer = { app.harbor.android.data.Trailers.prepare(meta, repository.tmdbKey.value, repository.metaAddons(), next?.season, app.harbor.android.data.Trailers.height(HarborDisplay.settings.trailerQuality)) },
                download = download,
                extra = reviews,
                reviews = reviewTarget,
                onOpenProfile = onOpenProfile,
            )
        }
    }
}

/**
 * A phone's title page header (the user's pick): the poster, tall and edge to edge, fading into the
 * page; the logo, one line of facts (year · IMDb · scores · runtime), the genres as outlined pills,
 * and the buttons (Resume with the time left, +, rate, ⋯).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneHero(
    repository: Repository,
    meta: Meta,
    details: TmdbDetails?,
    awards: List<AwardEntry>,
    scores: List<Score>,
    height: Dp,
    tablet: Boolean,
    side: Dp,
    isSeries: Boolean,
    next: Video?,
    play: () -> Unit,
    holdText: Boolean,
    download: () -> Unit,
    reviewTarget: app.harbor.android.data.HarborReviews.Target,
    onOpenProfile: (String) -> Unit,
) {
    var trailersOpen by remember(meta.id) { mutableStateOf(false) }
    if (trailersOpen) TrailersDialog(repository, meta, next?.season) { trailersOpen = false }
    // A poster without text when TMDB has one: the logo sits on it, so a titled poster would show the name twice.
    val textless = if (tablet) ServiceArt(null, false) else rememberTextlessPoster(meta)
    val titled = rememberTitlePoster(meta)
    Box(Modifier.fillMaxWidth().height(height)) {
        if (tablet) TabletHeroArt(details?.backdrop ?: meta.background, titled.url) else AsyncImage(
            model = if (textless.pending) null else textless.url ?: if (titled.pending) null else titled.url ?: details?.backdrop ?: meta.background,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            // Ends just inside the shade, whose own last row is half a pixel: the poster showed there as a line.
            modifier = Modifier.fillMaxSize().padding(bottom = 1.dp),
        )
        UprightHeroTrailer(meta, HarborDisplay.settings.detailTrailerAutoplay, if (tablet) 4f / 3f else 1.1f, youtubeId = meta.trailerYouTube ?: details?.trailerYouTube)
        if (!tablet) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color(0x66000000), 0.16f to Color.Transparent, 0.42f to Color.Transparent,
            0.66f to HarborColors.Canvas.copy(alpha = 0.86f), 0.8f to HarborColors.Canvas.copy(alpha = 0.96f), 0.98f to HarborColors.Canvas,
        )))
        if (!tablet) PageFade(Modifier.matchParentSize())
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = side, end = side, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val logo = details?.logo ?: meta.logoUrl
            if (holdText) Box(Modifier.height(84.dp))
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var failed by remember(logo) { mutableStateOf(false) }
                if (logo != null && !failed) {
                    val tone = rememberToneLogo(logo)
                    AsyncImage(
                        tone.request, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                        colorFilter = tone.filter, onSuccess = tone.onSuccess, onError = { failed = true },
                        modifier = Modifier.heightIn(max = 96.dp).widthIn(max = 290.dp),
                    )
                } else HeroTitle(details?.title?.takeIf { it.isNotBlank() } ?: meta.name, false)
                // The original title under a translated one ("THE ODYSSEY" under its Arabic logo).
                details?.originalTitle?.takeIf { o -> o.isNotBlank() && !o.equals(details.title ?: meta.name, ignoreCase = true) && o.any { it.isLetter() && it.code < 0x250 } }
                    ?.let { Text(it.uppercase(), color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, maxLines = 1) }
            }
            // One line of facts, wrapping on a narrow phone.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                var first = true
                // Each in a box of one height, so the dots, the IMDb badge and the words line up.
                @Composable fun dot() { if (!first) Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(3.5.dp).clip(CircleShape).background(HarborColors.InkSubtle)) }; first = false }
                @Composable fun fact(text: String) { dot(); Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { Text(text, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1) } }
                meta.year?.let { fact(it) }
                meta.imdbRating?.takeIf { it.isNotBlank() }?.let { dot(); Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) { ImdbBadge(it) } }
                scores.filter { it.source != "IMDb" }.take(2).forEach { score ->
                    fact(when (score.source) { "Rotten Tomatoes" -> "🍅 ${score.value}"; "Audience" -> "🍿 ${score.value}"; else -> "${score.source} ${score.value}" })
                }
                if (isSeries) meta.videos.orEmpty().mapNotNull { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 }?.let { fact(if (it == 1) "1 season" else "$it seasons") }
                else (details?.runtimeMinutes?.let { "$it min" } ?: meta.runtime)?.let { fact(it) }
                contentRating(meta, details)?.let { rating ->
                    dot()
                    Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                        Text(rating, color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            modifier = Modifier.border(1.dp, HarborColors.Tint.copy(alpha = 0.349f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                }
            }
            if (!holdText) (details?.genres?.takeIf { it.isNotEmpty() } ?: meta.genres.orEmpty()).take(3).takeIf { it.isNotEmpty() }?.let { genres ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    genres.forEach { g ->
                        Text(g, color = HarborColors.Ink, fontSize = 13.sp, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, HarborColors.Tint.copy(alpha = 0.251f), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp))
                    }
                }
            }
            AccoladePills(meta.id.substringBefore(':').takeIf { it.startsWith("tt") })
            if (!isSeries) details?.movieReleases?.let { MovieReleaseCountdowns(it) }
            HeroAwards(awards, Modifier)
            val target = if (isSeries) next?.id else meta.id
            val resuming = target != null && repository.resumeFor(target, meta.id) > 0
            HeroActions(
                repository, meta, details, isSeries, false,
                playLabel = when {
                    isSeries && next != null && resuming -> "Resume S${next.season}:E${next.episode}"
                    isSeries && next != null -> "Play S${next.season}:E${next.episode}"
                    resuming -> "Resume"
                    else -> "Play"
                },
                play = play,
                trailer = { trailersOpen = true },
                prepareTrailer = { app.harbor.android.data.Trailers.prepare(meta, repository.tmdbKey.value, repository.metaAddons(), next?.season, app.harbor.android.data.Trailers.height(HarborDisplay.settings.trailerQuality)) },
                download = download,
                reviews = reviewTarget,
                onOpenProfile = onOpenProfile,
                playDetail = target?.takeIf { resuming }?.let { repository.remainingFor(it, meta.id) }?.let { remainingText(it) },
                playDetailShort = target?.takeIf { resuming }?.let { repository.remainingFor(it, meta.id) }?.let { remainingLabel(it) },
            )
        }
    }
}

private fun remainingText(ms: Long): String {
    val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1)
    val hours = minutes / 60
    val rest = minutes % 60
    val time = if (hours == 0L) "${minutes}m" else if (rest == 0L) "${hours}h" else "${hours}h ${rest}m"
    return app.harbor.android.i18n.I18n.tr("{time} remaining").replace("{time}", time)
}

@Composable
private fun HeroTitle(name: String, wide: Boolean) {
    val size = fitTitleSize(name, if (wide) 64f else 40f)
    val long = name.length > 30
    Text(
        name.uppercase(),
        color = HarborColors.Tint,
        fontSize = size.sp,
        lineHeight = (size * 1.08f).sp,
        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
        fontWeight = FontWeight.Medium,
        // Wide letter spacing suits a short title; a long one would run on for lines.
        letterSpacing = if (long) 1.sp else if (wide) 10.sp else 5.sp,
        maxLines = 3,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

/** The title's age rating: TMDB's for your region, else IMDb's, asked once TMDB has had its turn. */
@Composable
private fun contentRating(meta: Meta, details: TmdbDetails?): String? {
    val known = details?.certification
    val asked by androidx.compose.runtime.produceState<String?>(null, meta.id, known) {
        value = null
        if (known != null || !meta.id.startsWith("tt")) return@produceState
        kotlinx.coroutines.delay(1_500)
        value = app.harbor.android.data.ContentAdvisory.rating(meta.id)
    }
    return known ?: asked
}

@Composable
private fun Fact(text: String) {
    Text(
        text,
        color = HarborColors.Ink,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        // Harbor's Pill: bg-canvas/85, px-3 py-1.
        modifier = Modifier.glass(RoundedCornerShape(50), HarborColors.Canvas.copy(alpha = 0.851f)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ---------------- Sections ----------------

@Composable
private fun Eyebrow(text: String) {
    Text(text.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
}

@Composable
private fun Synopsis(text: String, tagline: String?, side: Dp) {
    var expanded by remember { mutableStateOf(HarborDisplay.settings.fullDescriptions) }
    Column(Modifier.padding(horizontal = side).widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Arabic or Hebrew text runs right to left and keeps to the body font: the display fonts have
        // no letters for it, which measured the tagline wrong.
        val byContent = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content)
        tagline?.let {
            val rtl = it.any { c -> Character.getDirectionality(c).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
            Text(
                it, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, style = byContent,
                fontFamily = if (rtl) null else HarborFonts.display(HarborDisplay.fontPair),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text,
            color = HarborColors.InkMuted,
            fontSize = 16.sp,
            lineHeight = 25.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            style = byContent,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.length > 240) {
            Text(if (expanded) "Less" else "More", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { expanded = !expanded })
        }
    }
}

private fun crewOf(meta: Meta, details: TmdbDetails?): List<Pair<String, String>> {
    fun row(label: String, names: List<String>) = names.takeIf { it.isNotEmpty() }?.let { label to it.take(4).joinToString(", ") }
    return if (details != null) listOfNotNull(
        row(if (details.directors.size > 1) "Directors" else if (meta.type == "movie") "Director" else "Created by", details.directors),
        row("Writers", details.writers),
        row("Producers", details.producers),
        row("Cinematography", details.cinematography),
        row("Music", details.music),
        row("Editor", details.editors),
    ) else listOfNotNull(
        row(if (meta.directors.size > 1) "Directors" else "Director", meta.directors),
        row("Writers", meta.writers),
    )
}

/** A label-over-value grid, as Harbor's crew block and Information. */
@Composable
private fun LabelGrid(cells: List<Pair<String, String>>, columns: Int, side: Dp) {
    Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        cells.chunked(columns).forEach { rowCells ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                rowCells.forEach { (label, value) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Eyebrow(label)
                        Text(value, color = HarborColors.Ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
                    }
                }
                repeat(columns - rowCells.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** The crew block: each name opens that person's page. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CrewGrid(cells: List<Pair<String, String>>, columns: Int, side: Dp) {
    val openPage = LocalOpenPage.current
    Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        cells.chunked(columns).forEach { rowCells ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                rowCells.forEach { (label, value) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Eyebrow(label)
                        val names = value.split(", ")
                        androidx.compose.foundation.layout.FlowRow {
                            names.forEachIndexed { i, name ->
                                Text(
                                    name + if (i < names.lastIndex) ", " else "",
                                    color = HarborColors.Ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                                        openPage(PeopleRoutes.person(app.harbor.android.data.Tmdb.knownPersonId(name), name))
                                    },
                                )
                            }
                        }
                    }
                }
                repeat(columns - rowCells.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CastRail(cast: List<CastMember>, total: Int, side: Dp, wide: Boolean) {
    val width = if (wide) 150.dp else 118.dp
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
            Text("Cast", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("  ·  ${cast.size}", color = HarborColors.InkMuted, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        }
        // A line for the role on every card once anyone has one, so the row's height never changes.
        val roles = remember(cast) { cast.any { it.character != null } }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cast) { person ->
                val openPage = LocalOpenPage.current
                // No clip on the whole card: its rounded corners cut the first letter off the name below the photo.
                Column(
                    Modifier.width(width)
                        .clickable { openPage(PeopleRoutes.person(person.id, person.name)) },
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(18.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF2B2140), Color(0xFF3A2A12)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (person.photo != null) AsyncImage(person.photo, person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(person.name.take(1), color = HarborColors.InkMuted, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                    }
                    NameText(person.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    if (roles) Text(person.character.orEmpty(), color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private enum class MediaTab(val label: String) { Backdrops("Backdrops"), Posters("Posters"), Logos("Logos") }

@Composable
private fun MediaGallery(details: TmdbDetails, side: Dp, wide: Boolean) {
    var tab by rememberSaveable { mutableStateOf(MediaTab.Backdrops) }
    val images = when (tab) {
        MediaTab.Backdrops -> details.backdrops
        MediaTab.Posters -> details.posters
        MediaTab.Logos -> details.logos
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Scrolls sideways when the tabs don't fit a phone (the last count broke onto two lines).
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Media", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
            MediaTab.entries.forEach { entry ->
                val count = when (entry) {
                    MediaTab.Backdrops -> details.backdrops.size
                    MediaTab.Posters -> details.posters.size
                    MediaTab.Logos -> details.logos.size
                }
                if (count == 0) return@forEach
                val on = entry == tab
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(if (on) HarborColors.Elevated else Color.Transparent).clickable { tab = entry }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(entry.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    Text("$count", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(images) { url ->
                val (w, ratio) = when (tab) {
                    MediaTab.Backdrops -> (if (wide) 380.dp else 280.dp) to 16f / 9f
                    MediaTab.Posters -> (if (wide) 170.dp else 130.dp) to 2f / 3f
                    MediaTab.Logos -> (if (wide) 260.dp else 200.dp) to 16f / 9f
                }
                Box(Modifier.width(w).aspectRatio(ratio).clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        url,
                        null,
                        contentScale = if (tab == MediaTab.Logos) ContentScale.Fit else ContentScale.Crop,
                        modifier = if (tab == MediaTab.Logos) Modifier.fillMaxSize().padding(18.dp) else Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/** Harbor's Information block (info-block.tsx), in its order. */
private fun infoOf(meta: Meta, details: TmdbDetails?): List<Pair<String, String>> = listOfNotNull(
    details?.status?.let { "Status" to it },
    details?.seasons?.takeIf { meta.type != "movie" }?.let { "Seasons" to listOfNotNull("$it", details.episodes?.let { e -> "$e episodes" }).joinToString("  ·  ") },
    details?.firstAired?.let { (if (meta.type == "movie") "Released" else "First aired") to it },
    details?.lastAired?.takeIf { meta.type != "movie" }?.let { "Last aired" to it },
    details?.schedule?.takeIf { details.lastAired == null }?.let { "Airs" to it },
    details?.networks?.takeIf { it.isNotEmpty() }?.let { "Networks" to it.joinToString("  ·  ") },
    details?.studios?.takeIf { it.isNotEmpty() }?.let { "Studio" to it.joinToString("  ·  ") },
    (details?.countries?.takeIf { it.isNotEmpty() } ?: listOfNotNull(meta.countryName)).takeIf { it.isNotEmpty() }?.let { all -> "Country" to all.joinToString(", ") { app.harbor.android.i18n.I18n.countryNamed(it) } },
    details?.originalLanguage?.let { "Original language" to it.replaceFirstChar { c -> c.titlecase(Locale.getDefault()) } },
    details?.originalTitle?.let { "Original title" to it },
    details?.budget?.let { "Budget" to money(it) },
    details?.revenue?.let { "Revenue" to money(it) },
    details?.voteAverage?.takeIf { details.voteCount > 0 }?.let { "Rating" to "%.1f  ·  %,d votes".format(Locale.getDefault(), it, details.voteCount) },
    meta.releaseInfo?.takeIf { details == null }?.let { "Released" to it },
    meta.awards?.takeIf { it.isNotBlank() }?.let { "Awards" to app.harbor.android.i18n.AwardWords.summary(it) },
    details?.officialSite?.takeIf { it.isNotBlank() }?.let { "Official site" to it.substringAfter("://").removePrefix("www.").substringBefore('/') },
)

private fun money(amount: Long): String = java.text.NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 0 }.format(amount)

/** AniList's facts for anime, where TMDB gave none. */
private fun animeInfo(anime: AnimeExtra?, details: TmdbDetails?): List<Pair<String, String>> {
    anime ?: return emptyList()
    return listOfNotNull(
        anime.studios.takeIf { it.isNotEmpty() && details?.studios.isNullOrEmpty() }?.let { "Studio" to it.take(3).joinToString(", ") },
        anime.source?.let { "Source" to it },
        anime.tags.takeIf { it.isNotEmpty() }?.let { "Tags" to it.take(6).joinToString(", ") },
        anime.favourites?.let { "Favourites" to "%,d on AniList".format(Locale.getDefault(), it) },
    )
}

@Composable
private fun Information(cells: List<Pair<String, String>>, columns: Int, side: Dp) = Titled("Information", cells, columns, side)

@Composable
private fun Titled(title: String, cells: List<Pair<String, String>>, columns: Int, side: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(title,color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = side))
        LabelGrid(cells, columns, side)
    }
}

/** "2008-01-20" as "20 Jan 2008", in the device's language. */
private fun formatDate(iso: String): String = runCatching {
    val date = java.time.LocalDate.parse(iso)
    date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", app.harbor.android.i18n.I18n.locale))
}.getOrDefault(iso)

private fun episodeLabel(video: Video): String =
    if (video.season != null && video.episode != null) "S${video.season} · E${video.episode}" else video.label

/** The episode to go on with: what this device played last, or the one after the Stremio library's last, else the first. */
private fun nextEpisode(repository: Repository, meta: Meta, videos: List<Video>): Video? {
    val ordered = videos.filter { (it.season ?: 0) > 0 }.sortedWith(compareBy({ it.season }, { it.episode }))
        .ifEmpty { videos }
    // Without an account, or for an episode played here since, the device's own progress knows best.
    repository.localEpisode(meta.id)?.takeIf { it.second > repository.libraryPlayedAt(meta.id) }
        ?.let { (id, _) ->
            // Caught up: the next one hasn't aired, so the latest stays.
            ordered.firstOrNull { it.id == id } ?: ordered.lastOrNull()?.takeIf { it.id.substringBeforeLast(':') == id.substringBeforeLast(':') }
        }?.let { return it }
    val lastId = repository.library.value.firstOrNull { it.id == meta.id }?.state?.videoId
    val index = ordered.indexOfFirst { it.id == lastId }
    return when {
        index < 0 -> ordered.firstOrNull()
        repository.resumeFor(ordered[index].id, meta.id) > 0 -> ordered[index]
        else -> ordered.getOrNull(index + 1) ?: ordered[index]
    }
}

// ---------------- Awards (hero-awards.tsx and the Awards section) ----------------

private val AWARD_PRIORITY = listOf(
    AwardType.Oscar, AwardType.Emmy, AwardType.GoldenGlobe, AwardType.Bafta, AwardType.BaftaTv, AwardType.Cannes,
    AwardType.Venice, AwardType.Berlin, AwardType.Sag, AwardType.CriticsChoice, AwardType.Spirit, AwardType.Annie,
    AwardType.Cesar, AwardType.Goya, AwardType.BlueDragon, AwardType.Baeksang, AwardType.Bifa, AwardType.Saturn,
)

/** Harbor's hero laurel: "PRIMETIME EMMY WINNER", then "15 Emmys · 25 nominations" per big award. */
@Composable
private fun HeroAwards(awards: List<AwardEntry>, modifier: Modifier) {
    val byType = awards.groupBy { it.type }
    val ranked = AWARD_PRIORITY.filter { byType.containsKey(it) }
    if (ranked.isEmpty()) return
    val top = ranked.firstOrNull { t -> byType[t].orEmpty().any { it.won } } ?: ranked.first()
    val topWon = byType[top].orEmpty().any { it.won }
    val openPage = LocalOpenPage.current
    val topKey = app.harbor.android.data.AwardHistory.keyOf(top)
    Row(
        modifier.let { if (topKey != null) it.clip(RoundedCornerShape(12.dp)).clickable { openPage(PeopleRoutes.award(topKey)) } else it },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("🏆", fontSize = 30.sp)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                app.harbor.android.i18n.I18n.with(if (topWon) "{name} winner" else "{name} nominee", app.harbor.android.i18n.I18n.tr(top.title)).uppercase(),
                color = HarborColors.Tint.copy(alpha = 0.851f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            ranked.take(2).forEach { type ->
                val list = byType[type].orEmpty()
                val wins = list.count { it.won }
                val total = list.size
                // Each part on its own: the award's name is known in most languages.
                val line = if (wins > 0) {
                    val tr = app.harbor.android.i18n.I18n::tr
                    "$wins ${tr(if (wins == 1) type.single else type.plural)}  ·  ${tr("$total ${if (total == 1) "nomination" else "nominations"}")}"
                } else "$total ${type.single} ${if (total == 1) "nomination" else "nominations"}"
                Text(line, color = HarborColors.Tint, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Every award, newest first: the year (accent when won), the category, the award and who. */
@Composable
private fun AwardsSection(awards: List<AwardEntry>, side: Dp) {
    var all by rememberSaveable { mutableStateOf(false) }
    val wins = awards.count { it.won }
    Column(Modifier.padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Awards", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            // A film that only had nominations says so, rather than "0 wins".
            val counts = listOfNotNull(
                wins.takeIf { it > 0 }?.let { app.harbor.android.i18n.I18n.tr(if (it == 1) "1 win" else "$it wins") },
                (awards.size - wins).takeIf { it > 0 }?.let { app.harbor.android.i18n.I18n.tr(if (it == 1) "1 nomination" else "$it nominations") },
            )
            Text(counts.joinToString("  ·  "), color = HarborColors.InkMuted, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
        }
        val openPage = LocalOpenPage.current
        (if (all) awards else awards.take(10)).forEach { award ->
            Column {
                RowRule()
                val key = app.harbor.android.data.AwardHistory.keyOf(award.type)
                Row(
                    Modifier.fillMaxWidth().let { if (key != null) it.clip(RoundedCornerShape(8.dp)).clickable { openPage(PeopleRoutes.award(key)) } else it }
                        .padding(vertical = 12.dp, horizontal = if (app.harbor.android.perf.Perf.isTv) 10.dp else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Text(
                        award.year?.toString() ?: "—",
                        color = if (award.won) HarborColors.Accent else HarborColors.InkSubtle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(44.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        NameText(app.harbor.android.i18n.AwardWords.category(award.category ?: award.awardName), color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(if (award.type != AwardType.Other) app.harbor.android.i18n.I18n.tr(award.type.title) else award.awardName.takeIf { it != award.category }, award.recipient, app.harbor.android.i18n.I18n.tr(if (award.won) "Won" else "Nominated")).joinToString("  ·  "),
                            color = HarborColors.InkMuted,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (awards.size > 10) {
            Text(
                if (all) "Show fewer" else "Show all ${awards.size}",
                color = HarborColors.Accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { all = !all }.padding(vertical = 8.dp),
            )
        }
    }
}

/** MDBList's scores as hero facts, after OMDb's: Letterboxd, Trakt, RT audience, MDBList's own. */
private fun mdblistScores(m: Mdblist.Scores?): List<Score> {
    m ?: return emptyList()
    fun f(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(Locale.US, v)
    return listOfNotNull(
        m.letterboxd?.let { Score("Letterboxd", f(it)) },
        m.trakt?.let { Score("Trakt", "${f(it)}%") },
        m.rtAudience?.let { Score("Audience", "${f(it)}%") },
        m.score?.let { Score("MDBList", f(it)) },
    )
}

/** What a poster knew about a title, so its page can open on that before the addon answers. */
object MetaPreview {
    private val recent = object : LinkedHashMap<String, Meta>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Meta>?) = size > 48
    }

    fun put(meta: Meta) = synchronized(recent) { recent[meta.id] = meta }

    fun get(id: String): Meta? = synchronized(recent) { recent[id] }

    // Whole entries (episodes, cast) as the addons gave them, for coming back to a page.
    private val whole = object : LinkedHashMap<String, Meta>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Meta>?) = size > 12
    }

    fun putFull(meta: Meta) = synchronized(whole) { whole[meta.id] = meta }

    fun full(id: String): Meta? = synchronized(whole) { whole[id] }
}

/** An IMDb score as Harbor shows it: 0 < score ≤ 10, one decimal ("7.0"). */
private fun validImdbRating(value: String): String? =
    value.trim().toDoubleOrNull()?.takeIf { it > 0 && it <= 10 }?.let { "%.1f".format(Locale.US, it) }

/**
 * TMDB's details for an anime entry found through its IMDb id: the text, art, cast and suggestions only.
 * Kitsu and MAL give each season its own entry, so TMDB's whole-show numbering (seasons, episode names
 * by number, its TVDB id) would label this entry's episodes wrongly.
 */
private fun app.harbor.android.data.TmdbDetails.forAnime() = copy(tmdbId = 0, tvdbId = null, seasons = null, episodes = null)
