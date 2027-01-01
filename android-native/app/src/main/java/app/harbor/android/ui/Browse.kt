package app.harbor.android.ui

import app.harbor.android.ui.theme.PageFade
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.Awards
import app.harbor.android.data.CardIds
import app.harbor.android.data.CwItem
import app.harbor.android.data.Meta
import app.harbor.android.data.SharedRequests
import app.harbor.android.data.Tmdb
import app.harbor.android.data.posterEnrichmentSlots
import app.harbor.android.data.cardScoreSlots
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import app.harbor.android.perf.Perf
import app.harbor.android.ui.tv.LocalHomeFocusRestore
import app.harbor.android.ui.tv.TvReturnFocus
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withPermit

private object CardEnrichment {
    private const val TTL_MS = 30 * 60_000L
    private val identities = SharedRequests<Triple<String, String, String?>, String>(256, TTL_MS, cancelWhenUnused = true)
    private val ratings = SharedRequests<Pair<String, String>, String>(256, TTL_MS, cancelWhenUnused = true)
    val awards = SharedRequests<String, String>(256, TTL_MS, cancelWhenUnused = true)

    suspend fun imdbFor(meta: Meta, key: String?, anime: Boolean = false): String? {
        val known = if (anime) AnimeInfo.cachedImdb(meta.id) else CardIds.knownImdb(meta)
        if (known != null) return known
        val prefix = meta.id.substringBefore(':')
        if (anime && prefix !in AnimeIdPrefixes || !anime && (prefix != "tmdb" || key.isNullOrBlank())) return null
        return identities.get(Triple(meta.id, meta.type, key.takeUnless { anime })) {
            posterEnrichmentSlots.withPermit {
                if (anime) AnimeInfo.imdbFor(meta.id) else CardIds.imdbFor(meta, key)
            }
        }
    }

    suspend fun rating(imdb: String, type: String): String? = CardIds.knownRating(imdb)
        ?: ratings.get(imdb to type) {
            cardScoreSlots.withPermit { CardIds.cinemetaRating(imdb, type) }
        }
}

/** The browse views Harbor's phone app switches between from the top-right pill. */
enum class BrowseView(val label: String, val icon: ImageVector, val glyph: Int) {
    // glyph: Harbor's own nav icons (res/drawable/nav_*).
    Home("Home", Icons.Rounded.Home, app.harbor.android.R.drawable.nav_home),
    Movies("Movies", Icons.Rounded.Movie, app.harbor.android.R.drawable.nav_movies),
    Shows("Shows", Icons.Rounded.Tv, app.harbor.android.R.drawable.nav_tv),
    Anime("Anime", Icons.Rounded.AutoAwesome, app.harbor.android.R.drawable.nav_anime),
}

@Composable
fun ViewSwitcher(current: BrowseView, onSelect: (BrowseView) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated.copy(alpha = 0.9f))
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                .clickable { open = true }.padding(start = 10.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(androidx.compose.ui.res.painterResource(current.glyph), contentDescription = null, tint = HarborColors.Ink, modifier = Modifier.size(19.dp))
            Text(current.label, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = HarborColors.Elevated,
        ) {
            BrowseView.entries.filter { it != BrowseView.Anime || !HarborDisplay.settings.hideAnime }.forEach { view ->
                val on = view == current
                DropdownMenuItem(
                    text = {
                        Text(view.label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    },
                    leadingIcon = { Icon(androidx.compose.ui.res.painterResource(view.glyph), null, tint = if (on) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(21.dp)) },
                    onClick = {
                        open = false
                        onSelect(view)
                    },
                    modifier = Modifier.width(186.dp),
                )
            }
            // Harbor's other pages, under the views.
            val openPage = LocalOpenPage.current
            androidx.compose.material3.HorizontalDivider(color = HarborColors.EdgeSoft, modifier = Modifier.padding(vertical = 4.dp))
            // PC nav-items.tsx: eBooks is a phone/tablet destination, excluded from Big Picture.
            if (!app.harbor.android.perf.Perf.isTv && HarborDisplay.settings.ebooksEnabled) DropdownMenuItem(
                text = { Text("eBooks", color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.nav_ebook), null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp)) },
                onClick = { open = false; openPage("ebooks") },
                modifier = Modifier.width(186.dp),
            )
            ExtraPage.entries.forEach { page ->
                DropdownMenuItem(
                    text = { Text(page.label, color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(androidx.compose.ui.res.painterResource(page.glyph), null, tint = HarborColors.InkMuted, modifier = Modifier.size(21.dp)) },
                    onClick = {
                        open = false
                        openPage(page.route)
                    },
                    modifier = Modifier.width(186.dp),
                )
            }
        }
    }
}

/** Harbor's mobile hero: a rounded 16:13 card that dissolves between titles every 8 seconds. */
@Composable
fun HeroCarousel(
    slides: List<Meta>,
    badge: (index: Int, meta: Meta) -> String,
    inMyList: (Meta) -> Boolean,
    onPlay: (Meta) -> Unit,
    onToggleList: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
    /** Phones: the hero runs edge to edge from the top of the screen, under the section bar. */
    fullBleed: Boolean = false,
) {
    if (slides.isEmpty()) return
    var index by remember(slides) { mutableIntStateOf(0) }
    var pausedUntil by remember { mutableLongStateOf(0L) }
    var trailerOn by remember { mutableStateOf(false) }
    // A focused hero control holds the slide still, like a playing trailer: rotating would dispose
    // the focused button and send the next D-pad press to the top-left.
    var focused by remember { mutableStateOf(false) }
    val rotate = HarborDisplay.settings.heroAutoRotate && Perf.heroAutoAdvance
    LaunchedEffect(slides, rotate) {
        while (rotate && slides.size > 1) {
            delay(8_000)
            if (System.currentTimeMillis() >= pausedUntil && !trailerOn && !focused) index = (index + 1) % slides.size
        }
    }
    // Phones get Harbor's mobile card (16:13); tablets a wide desktop-style hero.
    val wide = sideRailLayout()
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val tabletUpright = !Perf.isTv && !landscape && tabletLayout()
    val screenHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val context = androidx.compose.ui.platform.LocalContext.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val swipeSlop = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    // A sideways swipe turns the slide, as on any carousel; taps still open the title.
    val swipe = Modifier.pointerInput(slides, rtl) {
        var travel = 0f
        detectHorizontalDragGestures(
            onDragStart = { travel = 0f },
            onDragEnd = {
                if (slides.size > 1 && kotlin.math.abs(travel) > swipeSlop) {
                    val forward = if (rtl) travel > 0 else travel < 0
                    index = (index + if (forward) 1 else slides.size - 1) % slides.size
                    pausedUntil = System.currentTimeMillis() + 12_000
                }
            },
        ) { change, dx -> change.consume(); travel += dx }
    }
    Column(Modifier.onFocusChanged { focused = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 12.dp)) {
        Box(swipe.then(
            // A phone held sideways: 72% of the screen's height (Nuvio's), so the first row shows under it
            // (10:9 of a sideways phone is taller than the screen).
            if (fullBleed && landscape) Modifier.fillMaxWidth().height(screenHeight * HeroSidewaysShare).background(HarborColors.Surface)
            // A phone held upright: the title's poster, tall and edge to edge (the user's pick).
            // A tablet held upright: about half the screen (3:4 of its width filled nearly all of it).
            else if (fullBleed) Modifier.fillMaxWidth().aspectRatio(if (tabletUpright) HeroTabletAspect else 3f / 4f).then(if (tabletUpright) Modifier.harborPage() else Modifier.background(HarborColors.Surface))
            // A tablet held sideways: full width, half the screen tall (21:9 of its width filled the screen).
            // A tablet: Harbor PC's hero, a rounded stage about half the screen tall (PC's is 560 px).
            else if (wide) Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                .height((screenHeight * 0.5f).coerceIn(380.dp, 560.dp))
                .clip(WideHeroShape).harborPage()
            else Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(16f / 13f)
                .clip(HeroShape).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, HeroShape)),
        ) {
            // Two full-size slides are drawn while they fade; without motion the slide switches at once.
            val slide: @Composable (Int) -> Unit = { i ->
                val meta = slides[i.coerceIn(0, slides.lastIndex)]
                if ((wide && !fullBleed) || (fullBleed && tabletUpright)) TabletHeroSlide(i, meta, tabletUpright, badge, inMyList, onPlay, onOpen, { onToggleList(meta) }) { on -> trailerOn = on }
                else if (fullBleed && !landscape) PosterSlide(meta, onOpen) { on -> trailerOn = on } else Box(Modifier.fillMaxSize().clickable { onOpen(meta) }) {
                    val art = meta.background ?: meta.poster
                    // Sideways on a phone the art is as wide as the screen: 960 px of it was blurred. It ends just inside
                    // the shade, whose own last row is half a pixel: the art showed there as a line.
                    val sideways = fullBleed && landscape
                    AsyncImage(remember(art, sideways) { if (sideways) tabletHeroRequest(context, art) else heroRequest(context, art) }, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().padding(bottom = if (sideways) 1.dp else 0.dp))
                    // Harbor's hero trailer: the slide holds still while it plays.
                    HeroTrailer(meta, HarborDisplay.settings.heroTrailers, startDelayMs = 1_500, loop = false, muteAt = if (fullBleed) Alignment.CenterEnd else Alignment.TopEnd) { on -> trailerOn = on }
                    // Edge to edge, the art fades into the page below it.
                    Box(Modifier.fillMaxSize().let { if (!Perf.gradientScrims) it.background(HeroScrimFlat) else it.background(if (fullBleed) HeroScrimBleed else HeroScrim) })
                    // …and darkens on the side the words are on, as a tablet's does: signs and lights in the art ran through the logo.
                    if (sideways && Perf.gradientScrims) {
                        val side = listOf(0f to HarborColors.Canvas.copy(alpha = 0.88f), 0.28f to HarborColors.Canvas.copy(alpha = 0.6f), 0.6f to Color.Transparent)
                        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*(if (rtl) side.map { (1f - it.first) to it.second }.reversed() else side).toTypedArray())))
                    }
                    if (fullBleed) PageFade(Modifier.fillMaxSize())
                    // Sideways on a phone the screen is short: smaller title art and buttons.
                    val compact = sideways
                    Column(
                        Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = if (compact) 14.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                    ) {
                        Row(
                            Modifier.background(Color(0x73000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.TrendingUp, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                            Text(badge(i, meta), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TitleArt(meta, maxHeight = if (compact) 44 else 62)
                        MetaLine(meta)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.height(if (compact) 44.dp else 52.dp).clip(RoundedCornerShape(50)).background(HarborColors.Tint)
                                    .clickable { onPlay(meta) }.padding(horizontal = if (compact) 24.dp else 30.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.OnTint, modifier = Modifier.size(24.dp))
                                Text("Play", color = HarborColors.OnTint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            val listed = inMyList(meta)
                            GlassCircle(if (listed) Icons.Rounded.Check else Icons.Rounded.Add, if (listed) "In My List" else "Add to My List", if (listed) HarborColors.Accent else Color.White) {
                                onToggleList(meta)
                            }
                            GlassCircle(Icons.Rounded.Info, "More info", Color.White) { onOpen(meta) }
                        }
                    }
                }
            }
            if (Perf.motion && Perf.heroFadeMs > 0) {
                Crossfade(targetState = index, animationSpec = tween(Perf.heroFadeMs), label = "hero") { i -> slide(i) }
            } else {
                slide(index)
            }
        }
        if (slides.size > 1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                slides.indices.forEach { i ->
                    // Tablets: PC's bars (48 wide for the current slide, 24 for the rest).
                    val dotWidth by androidx.compose.animation.core.animateDpAsState(
                        if (wide && !fullBleed) (if (i == index) 48.dp else 24.dp) else if (i == index) 20.dp else 6.dp, label = "dot",
                    )
                    // The dot stays small; the area you tap is the full row height and a little wider, and
                    // says which slide it is for screen readers.
                    val label = app.harbor.android.i18n.I18n.tr("Slide {n} of {total}").replace("{n}", "${i + 1}").replace("{total}", "${slides.size}")
                    Box(
                        Modifier.height(36.dp).width(dotWidth + 10.dp)
                            .semantics { contentDescription = label; selected = i == index; role = androidx.compose.ui.semantics.Role.Tab }
                            .clickable {
                                pausedUntil = System.currentTimeMillis() + 12_000
                                index = i
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.height(6.dp).width(dotWidth).clip(RoundedCornerShape(50))
                                .background(
                                    if (wide && !fullBleed) (if (i == index) HarborColors.Ink else HarborColors.InkMuted.copy(alpha = 0.7f))
                                    else if (i == index) HarborColors.Accent else HarborColors.Ink.copy(alpha = 0.2f),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * A tablet's hero slide, Harbor PC's (hero.tsx): the art, and on it the rank badge, logo, facts with the
 * IMDb score, overview, Play and Save to library. Both ways of holding it show the same: sideways the
 * text stands at the start edge, upright it is centred under the art.
 */
@Composable
private fun TabletHeroSlide(
    i: Int,
    meta: Meta,
    upright: Boolean,
    badge: (index: Int, meta: Meta) -> String,
    inMyList: (Meta) -> Boolean,
    onPlay: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
    onToggleList: () -> Unit,
    onTrailer: (Boolean) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(Modifier.fillMaxSize().clickable { onOpen(meta) }) {
        val canvas = HarborColors.Canvas
        if (upright) {
            TabletHeroArt(meta.background, rememberTitlePoster(meta).url)
            UprightHeroTrailer(meta, HarborDisplay.settings.heroTrailers, 4f / 3f, startDelayMs = 1_500, loop = false, onPlaying = onTrailer)
        } else {
            val art = meta.background ?: meta.poster
            AsyncImage(remember(art) { tabletHeroRequest(context, art) }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            HeroTrailer(meta, HarborDisplay.settings.heroTrailers, startDelayMs = 1_500, loop = false, onPlaying = onTrailer)
            if (Perf.gradientScrims) {
                val side = listOf(0f to canvas, 0.5f to canvas.copy(alpha = 0.85f), 1f to Color.Transparent)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*(if (rtl) side.map { (1f - it.first) to it.second }.reversed() else side).toTypedArray())))
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.4f).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to canvas.copy(alpha = 0.7f), 1f to canvas)))
            } else {
                Box(Modifier.fillMaxSize().background(HeroScrimFlat))
            }
            PageFade(Modifier.fillMaxSize())
        }
        Column(
            Modifier.align(if (upright) Alignment.BottomCenter else Alignment.CenterStart)
                .padding(horizontal = if (upright) 28.dp else 44.dp).padding(bottom = if (upright) 8.dp else 0.dp).widthIn(max = 672.dp),
            horizontalAlignment = if (upright) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            // Upright the text stands on the art, where the badge landed on faces: there the rank is one of the facts.
            if (!upright) {
                Row(
                    Modifier.background(canvas.copy(alpha = 0.85f), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.TrendingUp, null, tint = HarborColors.Accent, modifier = Modifier.size(12.dp))
                    Text(badge(i, meta), color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(14.dp))
            }
            val words = rememberHeroText(meta)
            Box(Modifier.widthIn(max = if (upright) 460.dp else 620.dp), contentAlignment = if (upright) Alignment.Center else Alignment.CenterStart) { TitleArt(meta, maxHeight = if (upright) 72 else 88, center = upright, text = words) }
            Spacer(Modifier.height(14.dp))
            HeroFacts(meta, oneLine = !upright, rank = if (upright) badge(i, meta) else null)
            words.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    // Only its space while your language is looked up.
                    it, color = if (words.waiting) Color.Transparent else HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 23.sp, maxLines = if (upright) 2 else 3, overflow = TextOverflow.Ellipsis,
                    // The story's own direction: an Arabic one kept its full stop at the wrong end.
                    style = androidx.compose.material3.LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    textAlign = if (upright) androidx.compose.ui.text.style.TextAlign.Center else if (rtl) androidx.compose.ui.text.style.TextAlign.Right else androidx.compose.ui.text.style.TextAlign.Left,
                    modifier = Modifier.widthIn(max = 576.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.height(48.dp).clip(RoundedCornerShape(50)).background(HarborColors.Ink).clickable { onPlay(meta) }.padding(horizontal = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Canvas, modifier = Modifier.size(22.dp))
                    Text("Play", color = HarborColors.Canvas, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                val listed = inMyList(meta)
                Row(
                    Modifier.height(48.dp).glass(RoundedCornerShape(50), canvas.copy(alpha = 0.8f)).clickable(onClick = onToggleList).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(if (listed) Icons.Rounded.Check else Icons.Rounded.Add, null, tint = HarborColors.Ink, modifier = Modifier.size(19.dp))
                    Text(if (listed) "In library" else "Save to library", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/** Type · genre · year, then [rank] / status / IMDb / language: under each other and centred, or [oneLine] on a sideways tablet. */
@Composable
private fun HeroFacts(meta: Meta, oneLine: Boolean = false, rank: String? = null) {
    val facts: @Composable () -> Unit = {
        val type = if (meta.type == "series") "Series" else if (meta.type == "movie") "Movie" else null
        val line = listOfNotNull(type?.let { app.harbor.android.i18n.I18n.sense(it, "one") }, meta.genres?.firstOrNull()?.let { app.harbor.android.i18n.I18n.tr(it) }, meta.year).joinToString("  •  ")
        if (line.isNotEmpty()) Text(line, color = HarborColors.Tint, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val status = when (meta.status?.lowercase()) {
                null, "" -> null
                "continuing", "returning series", "in production", "ongoing" -> "ONGOING"
                "ended", "canceled", "cancelled" -> "ENDED"
                else -> meta.status.uppercase()
            }
            var first = true
            val dot: @Composable () -> Unit = { if (!first) Box(Modifier.size(4.dp).clip(CircleShape).background(HarborColors.Tint.copy(alpha = 0.6f))); first = false }
            rank?.let {
                dot()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.TrendingUp, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                    Text(it, color = HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            status?.let {
                dot()
                Box(Modifier.border(1.dp, HarborColors.Tint.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text(it, color = HarborColors.Tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                }
            }
            val anime = meta.id.substringBefore(':') in AnimeIdPrefixes
            val harbor by androidx.compose.runtime.produceState<String?>(null, meta.id) {
                if (!anime) value = app.harbor.android.data.CardIds.knownImdb(meta)?.let { app.harbor.android.data.HarborImdb.title(it) }
            }
            (harbor ?: meta.imdbRating?.takeIf { it.isNotBlank() })?.let { dot(); ImdbBadge(it) }
            meta.originalLanguage?.takeIf { it.isNotBlank() }?.let { dot(); Text(it.uppercase(), color = HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
    if (oneLine) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { facts() }
    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { facts() }
}

/**
 * An upright phone's hero slide: the poster fills the width, fading into the page, with the logo,
 * a type · genre · year line, status / IMDb / language, and View details, all centred.
 */
@Composable
private fun PosterSlide(meta: Meta, onOpen: (Meta) -> Unit, onTrailer: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.fillMaxSize().clickable { onOpen(meta) }) {
        // A poster without text when TMDB has one: the logo goes on top, so a titled poster would show it twice.
        val textless = rememberTextlessPoster(meta)
        val titled = rememberTitlePoster(meta)
        val art = if (textless.pending) null else textless.url ?: if (titled.pending) null else titled.url ?: meta.background
        AsyncImage(
            remember(art) { art?.let { ImageRequest.Builder(context).data(it).size(720, 1080).precision(Precision.INEXACT).build() } },
            null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(),
        )
        UprightHeroTrailer(meta, HarborDisplay.settings.heroTrailers, 1.1f, startDelayMs = 1_500, loop = false, onPlaying = onTrailer)
        Box(Modifier.fillMaxSize().background(PosterScrim))
        PageFade(Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleArt(meta, maxHeight = 84, center = true)
            HeroFacts(meta)
            Box(
                Modifier.padding(top = 2.dp).height(48.dp).widthIn(min = 180.dp).clip(RoundedCornerShape(50)).background(HarborColors.Tint)
                    .clickable { onOpen(meta) }.padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) { Text("View details", color = HarborColors.OnTint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private val PosterScrim get() = Brush.verticalGradient(
    0f to Color(0x59000000), 0.14f to Color.Transparent, 0.45f to Color.Transparent,
    0.72f to HarborColors.Canvas.copy(alpha = 0.82f), 0.85f to HarborColors.Canvas.copy(alpha = 0.95f), 0.98f to HarborColors.Canvas,
)

// Shapes, brushes and painters shared by every hero/tile instead of allocated per item per composition.
private val HeroShape = RoundedCornerShape(24.dp)
private val WideHeroShape = RoundedCornerShape(16.dp)

/** How much of a sideways phone's height the hero takes. */
internal const val HeroSidewaysShare = 0.72f

/** An upright tablet's hero, width to height. */
private const val HeroTabletAspect = 1.1f
private val TabletHeroScrim get() = Brush.verticalGradient(
    0f to Color(0x59000000), 0.16f to Color.Transparent, 0.45f to Color.Transparent,
    0.8f to HarborColors.Canvas.copy(alpha = 0.72f), 1f to HarborColors.Canvas,
)
private val HeroScrim = Brush.verticalGradient(0f to Color(0x0D000000), 0.5f to Color(0x73000000), 1f to Color(0xF2000000))
private val HeroScrimFlat = Color(0x8C000000)
private val HeroScrimBleed get() = Brush.verticalGradient(0f to Color(0x33000000), 0.45f to Color(0x40000000), 0.78f to HarborColors.Canvas.copy(alpha = 0.85f), 1f to HarborColors.Canvas)
private val PillShape = RoundedCornerShape(50)
private val CwShape = RoundedCornerShape(16.dp)
private val CwScrim = Brush.verticalGradient(0f to Color(0x26000000), 0.5f to Color(0x0D000000), 1f to Color(0xBF000000))
/** A title nobody has a poster for: what it is, and its name when the tile has none underneath. TV shows the name, as PC does. */
@Composable
private fun NoPoster(meta: Meta, title: String, modifier: Modifier) {
    if (Perf.isTv) {
        Box(modifier, contentAlignment = Alignment.Center) { NameText(title, color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(8.dp)) }
        return
    }
    Column(
        modifier.background(Brush.verticalGradient(listOf(HarborColors.Elevated, HarborColors.Surface))).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(if (meta.type == "movie") Icons.Outlined.Movie else Icons.Outlined.Tv, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(30.dp))
        if (HarborDisplay.settings.hidePosterTitles) {
            NameText(title, color = HarborColors.InkMuted, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LoadingPulse(modifier: Modifier) {
    val glow = androidx.compose.animation.core.rememberInfiniteTransition(label = "poster").animateFloat(
        0f, 0.07f, androidx.compose.animation.core.infiniteRepeatable(tween(850), androidx.compose.animation.core.RepeatMode.Reverse), label = "poster",
    )
    // Read while drawing: the pulse redraws the tile without composing it again.
    Box(modifier.drawBehind { drawRect(HarborColors.Tint.copy(alpha = glow.value)) })
}

private val TilePlaceholder get() = androidx.compose.ui.graphics.painter.ColorPainter(HarborColors.Elevated)
internal val AnimeIdPrefixes = setOf("kitsu", "mal", "anilist")
private val posterShapes = java.util.concurrent.ConcurrentHashMap<Int, RoundedCornerShape>()
private fun posterShape(radius: Int) = posterShapes.getOrPut(radius) { RoundedCornerShape(radius.dp) }

/** Backdrops sit under heavy scrims, so ~960x540 is enough; full-size decodes cost memory on TV boxes. */
private fun heroRequest(context: android.content.Context, url: String?): ImageRequest? =
    url?.let { ImageRequest.Builder(context).data(it).size(960, 540).precision(Precision.INEXACT).build() }

/** An upright tablet's hero art, on Home and a title's page: the wide art across the top, 4:3, fading into
 * the page. Not the poster: those are 780 px wide at most, which blurs on a screen twice that. */
@Composable
internal fun TabletHeroArt(background: String?, poster: String?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var failed by remember(background) { mutableStateOf(false) }
    val art = background?.takeIf { !failed } ?: poster
    Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f)) {
        AsyncImage(
            remember(art) { tabletHeroRequest(context, art) }, null, contentScale = ContentScale.Crop,
            onError = { failed = true }, modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(TabletHeroScrim))
        PageFade(Modifier.fillMaxSize())
    }
}

/** A tablet hero's art, nearly sharp to the pixel: TMDB's full size instead of the 1280 px the rows use. */
private fun tabletHeroRequest(context: android.content.Context, url: String?): ImageRequest? = url?.let {
    val low = Perf.tier == app.harbor.android.perf.DeviceTier.LOW
    val full = if (low) it else it.replace(Regex("(image\\.tmdb\\.org/t/p)/w\\d+/"), "$1/original/")
    ImageRequest.Builder(context).data(full).size(if (low) 1280 else 1920, if (low) 720 else 1080).precision(Precision.INEXACT).build()
}

@Composable
private fun GlassCircle(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Color(0x59000000)).border(1.dp, Color(0x40FFFFFF), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = app.harbor.android.i18n.I18n.tr(description), tint = tint, modifier = Modifier.size(22.dp)) }
}

@Composable
internal fun rememberContinueWatchingTitle(meta: Meta): String {
    val key = HarborDisplay.tmdbKey
    val languages = HarborDisplay.textLanguages
    val imdb = AnimeInfo.cachedImdb(meta.id)
    var title by remember(meta.id, meta.type, key, languages) {
        mutableStateOf(if (key != null) imdb?.let { Tmdb.cachedTitleName(it, meta.type) } else null)
    }
    if (key != null && title == null) {
        LaunchedEffect(meta.id, meta.type, key, languages) {
            val id = imdb ?: (if (Tmdb.localizes) CardEnrichment.imdbFor(meta, key, anime = true) else null)
                ?: return@LaunchedEffect
            title = Tmdb.titleName(key, id, meta.type)
        }
    }
    return title ?: meta.name
}

/** The title's logo when it has one, else its name in large type. */
@Composable
fun TitleArt(meta: Meta, maxHeight: Int, center: Boolean = false) = TitleArt(meta, maxHeight, center, rememberHeroText(meta))

@Composable
internal fun TitleArt(meta: Meta, maxHeight: Int, center: Boolean, text: HeroText) {
    // Its space until the logo in your language is known; the name shows only for a title without one.
    if (text.waiting) {
        Spacer(Modifier.height(maxHeight.dp))
        return
    }
    val name = text.name
    val logo = text.logo
    var failed by remember(meta.id, logo) { mutableStateOf(false) }
    if (logo != null && !failed) {
        val tone = rememberToneLogo(logo)
        // As tall as the logo may get, so what's around it stays put when it arrives (PC hero.tsx).
        Box(Modifier.height(maxHeight.dp), contentAlignment = if (center) Alignment.BottomCenter else Alignment.BottomStart) {
            AsyncImage(
                tone.request,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                alignment = if (center) Alignment.Center else Alignment.CenterStart,
                colorFilter = tone.filter,
                onSuccess = tone.onSuccess,
                onError = { failed = true },
                modifier = Modifier.heightIn(max = maxHeight.dp).fillMaxWidth(0.74f),
            )
        }
    } else {
        NameText(name, color = HarborColors.Tint, fontSize = 30.sp, lineHeight = 31.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null)
    }
}

@Composable
fun MetaLine(meta: Meta) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        meta.year?.let { Text(it, color = HarborColors.Tint.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        // The cards' IMDb source first (Harbor's IMDb service), so the hero and its poster agree.
        val anime = meta.id.substringBefore(':') in AnimeIdPrefixes
        val harbor by androidx.compose.runtime.produceState<String?>(null, meta.id) {
            if (!anime) value = app.harbor.android.data.CardIds.knownImdb(meta)?.let { app.harbor.android.data.HarborImdb.title(it) }
        }
        (harbor ?: meta.imdbRating?.takeIf { it.isNotBlank() })?.let { ImdbBadge(it) }
        meta.genres?.firstOrNull()?.let { Text(it, color = HarborColors.Tint.copy(alpha = 0.7f), fontSize = 13.sp) }
    }
}

@Composable
fun ImdbBadge(rating: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.background(Color(0xFFF5C518), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) {
            Text("IMDb", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
        }
        Text(rating, color = HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RailHeader(title: String, onSeeAll: (() -> Unit)?, side: androidx.compose.ui.unit.Dp = 16.dp) {
    Row(
        Modifier.padding(horizontal = side).let { if (onSeeAll != null) it.clickable(onClick = onSeeAll) else it },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp * HarborDisplay.settings.rowTitleScale, lineHeight = 24.sp * HarborDisplay.settings.rowTitleScale, fontWeight = FontWeight.SemiBold)
        if (onSeeAll != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "See all", tint = HarborColors.InkSubtle)
    }
}

@Composable
fun Rail(title: String, list: List<Meta>, onOpen: (Meta) -> Unit, onSeeAll: (() -> Unit)? = null) {
    // A title listed twice would give two rows the same key, which crashes a lazy list.
    val metas = remember(list) { list.distinctBy { it.type + it.id } }
    if (metas.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RailHeader(title, onSeeAll)
        LazyRow(state = rememberRowStart(metas.firstOrNull()?.let { it.type + it.id }), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val width = 124.dp * HarborDisplay.settings.posterScale
            items(metas, key = { it.type + it.id }, contentType = { "poster" }) { meta -> PosterTile(meta, Modifier.width(width), inRow = true) { onOpen(meta) } }
        }
    }
}

@Composable
fun PosterTile(
    meta: Meta,
    modifier: Modifier = Modifier,
    /** On a row that scrolls sideways: room for two lines of title on every card, so the row's height never changes. */
    inRow: Boolean = false,
    /** A soft pulse while the poster loads, so it doesn't look like a title without one. */
    pulse: Boolean = false,
    onClick: () -> Unit,
) {
    val display = HarborDisplay.settings
    val libraryStyle = LocalLibraryCardStyle.current
    val local = rememberLocalCard(meta)
    val ownPoster = local.poster ?: meta.poster
        ?: meta.id.substringBefore(':').takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/poster/medium/$it/img" }
    val title = local.title ?: meta.name
    // RPDB or your poster service first; otherwise the poster in your language. Nothing while either
    // is still being worked out (PC's posterPending / localizing).
    val service = rememberServiceArtworkState(meta)
    val waiting = service.pending || service.url == null && local.pending
    val rpdb = if (waiting) null else service.url ?: ownPoster
    // RPDB has no poster for some titles: fall back to the addon's.
    var rpdbFailed by remember(rpdb) { mutableStateOf(false) }
    val poster = if (rpdbFailed) ownPoster else rpdb
    // The title's own poster didn't load either (a dead link): its name on the tile instead of a blank card.
    var posterFailed by remember(poster) { mutableStateOf(false) }
    var posterLoaded by remember(poster) { mutableStateOf(!pulse) }
    // Only the tiles whose answer changes redraw when My List or Watched changes, not every poster on screen.
    val inMyList by remember(meta.id) { derivedStateOf { meta.id in HarborDisplay.myListIds } }
    val watched by remember(meta.id) { derivedStateOf { meta.id in HarborDisplay.watchedIds } }
    // TV: back on Home from Detail, the tile that was opened takes focus again.
    val restore = LocalHomeFocusRestore.current
    val focus = if (restore) remember { FocusRequester() } else null
    if (focus != null) {
        LaunchedEffect(meta.id) { if (TvReturnFocus.consume(meta.id)) runCatching { focus.requestFocus() } }
    }
    Column((if (focus != null) modifier.focusRequester(focus) else modifier).titleClickable(meta, onClick)) {
        val shape = posterShape(if (libraryStyle) 12 else display.posterRadius)
        // The Elevated fill is the image's placeholder, so a loaded poster draws no hidden layer under it.
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).let { if (poster == null) it.background(HarborColors.Elevated) else it }) {
            if (poster != null) {
                val swap = rememberPosterSwap(meta.id, poster)
                AsyncImage(
                    swap ?: poster,
                    title,
                    placeholder = if (swap == null) TilePlaceholder else null,
                    error = if (poster == ownPoster) TilePlaceholder else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = if (pulse) ({ posterLoaded = true }) else null,
                    onError = { if (poster != ownPoster) rpdbFailed = true else posterFailed = true },
                )
            }
            if (posterFailed || poster == null && !waiting) NoPoster(meta, title, Modifier.matchParentSize())
            else if (!posterLoaded) LoadingPulse(Modifier.matchParentSize())
            // Harbor's score strip at the bottom end (card-score-stack.tsx), on every poster as on PC.
            if (Perf.isTv) app.harbor.android.ui.tv.TvScoreBadges(meta, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            else CardScoreStrip(meta, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            CardBadges(meta, Modifier.align(Alignment.TopStart).fillMaxWidth(0.92f))
            // Harbor's watchlist bookmark (top right) and watched check (bottom left).
            if (display.watchlistBookmark && inMyList) {
                Icon(
                    Icons.Rounded.Bookmark,
                    "In your list",
                    tint = HarborColors.Accent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp),
                )
            }
            if (display.watchedBadge && watched) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(7.dp).size(20.dp).background(Color(0xD9000000), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, "Watched", tint = HarborColors.Accent, modifier = Modifier.size(13.dp)) }
            }
        }
        if (!display.hidePosterTitles) NameText(
            title,
            color = if (libraryStyle) HarborColors.Ink else HarborColors.InkMuted,
            fontSize = (if (libraryStyle) 13.sp else 12.5.sp) * display.cardTitleScale,
            lineHeight = 16.sp * display.cardTitleScale,
            fontWeight = FontWeight.Medium,
            minLines = if (inRow) 2 else 1,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (libraryStyle) 8.dp else 6.dp),
        )
    }
}

/** "Top 10 Today": big outlined numbers behind the posters. */
@Composable
fun RankRail(title: String, list: List<Meta>, onOpen: (Meta) -> Unit) {
    // A title listed twice would give two rows the same key, which crashes a lazy list.
    val metas = remember(list) { list.distinctBy { it.type + it.id } }
    if (metas.size < 6) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RailHeader(title, null)
        LazyRow(state = rememberRowStart(metas.firstOrNull()?.let { it.type + it.id }), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(metas.take(10), key = { _, m -> m.type + m.id }) { i, meta ->
                Box(Modifier.width(150.dp).height(176.dp).clickable { onOpen(meta) }) {
                    Text(
                        "${i + 1}",
                        style = TextStyle(
                            fontSize = if (i + 1 >= 10) 118.sp else 158.sp,
                            fontWeight = FontWeight.Medium,
                            color = HarborColors.InkMuted,
                            drawStyle = Stroke(width = 5f),
                            letterSpacing = (-6).sp,
                        ),
                        modifier = Modifier.offset(x = (-6).dp, y = (-18).dp),
                    )
                    Box(
                        Modifier.align(Alignment.TopEnd).width(93.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Elevated),
                    ) {
                        TitlePoster(meta, meta.name, Modifier.fillMaxSize())
                    }
                    NameText(
                        meta.name,
                        color = HarborColors.InkMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 57.dp),
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ContinueWatchingRow(
    items: List<CwItem>, onOpen: (CwItem) -> Unit, onDismiss: (CwItem) -> Unit, title: String = "Continue watching",
    /** Long-press the heading: "Copy CW" diagnostics (PC's right-click on the heading). */
    onCopyDiagnostics: (() -> Unit)? = null,
    side: androidx.compose.ui.unit.Dp = 16.dp,
    /** Long-press a plugin's card: its page, with its other episodes. The other cards have their menu. */
    onPluginPage: (CwItem) -> Unit = {},
) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onCopyDiagnostics == null) RailHeader(title, null, side)
        else androidx.compose.foundation.layout.Box(
            Modifier.combinedClickable(onClickLabel = null, onLongClickLabel = "Copy CW diagnostics", onClick = {}, onLongClick = onCopyDiagnostics),
        ) { RailHeader(title, null, side) }
        LazyRow(state = rememberRowStart(items.firstOrNull()?.meta?.id), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.meta.id }) { item -> CwCard(item, { onOpen(item) }, { onDismiss(item) }, { onPluginPage(item) }) }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun CwCard(item: CwItem, onOpen: () -> Unit, onDismiss: () -> Unit, onPluginPage: () -> Unit) {
    val plugin = app.harbor.android.data.plugins.PluginHistory.isPlugin(item)
    val artwork = rememberContinueWatchingArtwork(item)
    val title = rememberContinueWatchingTitle(item.meta)
    val progress = item.fraction ?: if (item.durationMs > 0) (item.positionMs.toFloat() / item.durationMs).coerceIn(0f, 1f) else 0f
    val episode = if (item.episode != null && (item.season != null || plugin)) {
        if (item.meta.id.startsWith("kitsu:") || item.season == null) "Ep ${item.episode}" else "S${item.season} · E${item.episode}"
    } else null
    val remaining = when {
        // PC's countdown on an anime episode that hasn't aired yet, else "Up next".
        item.caughtUp -> "Caught up"
        item.upNext -> item.airsAt?.let { countdown(it) } ?: "Up next"
        item.source != null -> "Paused on ${item.source}"
        // A duration over 12 hours is bad library data (a "73h left" episode); show no estimate then.
        item.durationMs in 1..43_200_000 -> remainingLabel(item.durationMs - item.positionMs)
        else -> null
    }
    Column(Modifier.width(260.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(CwShape).background(HarborColors.Surface)
                .border(1.dp, HarborColors.EdgeSoft, CwShape)
                .then(if (plugin) Modifier.combinedClickable(onLongClick = onPluginPage, onClick = onOpen) else Modifier.titleClickable(item.meta, onOpen)),
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val art = artwork.image
            AsyncImage(remember(art) { heroRequest(context, art) }, null, contentScale = ContentScale.Crop, onError = { artwork.onError(it.result.request.data as? String) }, modifier = Modifier.fillMaxSize())
            // Low tier: the pill and logo carry their own contrast, so the full-card gradient is skipped.
            if (Perf.gradientScrims) Box(Modifier.fillMaxSize().background(CwScrim))
            // Over an episode's picture the logo would hide it; the name is under the card.
            if (!artwork.still) artwork.meta.logoUrl?.let { logo ->
                var failed by remember(logo) { mutableStateOf(false) }
                if (!failed) {
                    AsyncImage(
                        logo,
                        null,
                        contentScale = ContentScale.Fit,
                        onError = { failed = true },
                        modifier = Modifier.align(Alignment.Center).padding(start = 20.dp, end = 20.dp, bottom = 28.dp).fillMaxWidth(0.76f).fillMaxHeight(0.5f),
                    )
                }
            }
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color(0x8C000000), PillShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // A card from a tracker shows its logo where Play goes (continue-card.tsx).
                val sourceLogo = when (item.source) {
                    app.harbor.android.data.PublicMetaDb.SOURCE -> app.harbor.android.R.drawable.logo_publicmetadb
                    "Trakt" -> app.harbor.android.R.drawable.logo_trakt
                    else -> null
                }
                if (sourceLogo != null) androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(sourceLogo), "Paused on ${item.source}",
                    Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)),
                ) else Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp))
                Text(
                    listOfNotNull(episode, remaining).joinToString("  ·  ").ifEmpty { "Resume" },
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color(0x40FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(HarborColors.Accent))
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp).clip(CircleShape).background(Color(0x8C000000)).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Remove from Continue watching", tint = Color(0xE6FFFFFF), modifier = Modifier.size(17.dp)) }
        }
        NameText(
            title,
            color = HarborColors.InkMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 260.dp),
        )
    }
}

internal fun remainingLabel(ms: Long): String {
    // Rounded up: the last seconds read "1m left", never "0m left".
    val minutes = ((ms + 59_999) / 60_000).coerceAtLeast(1)
    if (minutes < 60) return "${minutes}m left"
    val hours = minutes / 60
    val rest = minutes % 60
    return if (rest == 0L) "${hours}h left" else "${hours}h ${rest}m left"
}

/**
 * Harbor's card badges (pick-card.tsx), top left: DUB, then "In cinema" for a movie now playing
 * (unless it is a re-run more than nine months old) or "New" for the last half year's titles, then the top award
 * won (card-award.tsx's ClassicAwardBadge), which has its own switch, as on PC.
 */
@Composable
private fun CardBadges(meta: Meta, modifier: Modifier) {
    val display = HarborDisplay.settings
    val key = HarborDisplay.tmdbKey
    var award by remember(meta.id, meta.type, key) {
        mutableStateOf(CardIds.knownImdb(meta)?.let { CardEnrichment.awards.cached(it) })
    }
    val showAward = display.awardOnCards ?: display.showCardBadges
    if (showAward && award == null) {
        LaunchedEffect(meta.id, meta.type, key) {
            val imdb = CardEnrichment.imdbFor(meta, key) ?: return@LaunchedEffect
            award = CardEnrichment.awards.get(imdb) { cardScoreSlots.withPermit { Awards.cardLabel(imdb) } }
        }
    }
    var dub by remember(meta.id) { mutableStateOf(false) }
    if (display.showDubBadge && meta.id.substringBefore(':') in AnimeIdPrefixes) {
        val dubVersion by app.harbor.android.data.DubSchedule.version.collectAsState()
        LaunchedEffect(meta.id, dubVersion) { dub = runCatching { app.harbor.android.data.AnimeInfo.hasDub(meta.id, lookup = false) }.getOrDefault(false) }
    }
    // Parsed once per title, not on every recomposition of every tile.
    val rerun = remember(meta.releaseDate) {
        meta.releaseDate?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() }
            ?.let { java.time.temporal.ChronoUnit.DAYS.between(it, java.time.LocalDate.now()) > 274 } ?: false
    }
    val isNew = remember(meta.releaseDate, meta.released, meta.releaseInfo) { meta.isNew() }
    val label = when {
        !display.showCardBadges -> null
        meta.type == "movie" && meta.inTheaters && !rerun -> "In cinema"
        isNew -> "New"
        else -> null
    }
    Column(modifier.padding(7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (dub) Text("DUB", color = HarborColors.OnAccent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, modifier = Modifier.background(HarborColors.Accent.copy(alpha = 0.92f), BadgeShape).padding(horizontal = 6.dp, vertical = 2.dp))
        label?.let { BadgePill(it, if (it == "In cinema") "🎟" else null) }
        if (showAward) award?.let { BadgePill(awardInWords(it), "🏆", award = true) }
    }
}

private val BadgeShape = RoundedCornerShape(6.dp)

/** PC's card pill: the page colour at 95 %, a soft edge, small spaced capitals. */
/** "6 OSCARS" with the award's name in the app's language. */
private fun awardInWords(label: String): String {
    val count = label.substringBefore(' ', "").takeIf { it.toIntOrNull() != null } ?: return I18n.tr(label)
    return "$count ${I18n.tr(label.substringAfter(' '))}"
}

@Composable
private fun BadgePill(text: String, glyph: String?, award: Boolean = false) {
    // "GOLDEN GLOBE" fits a phone's poster only when it's set closer.
    val long = text.length > 9
    Row(
        Modifier.background(HarborColors.Canvas.copy(alpha = 0.95f), BadgeShape).border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), BadgeShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        glyph?.let { Text(it, fontSize = 9.sp) }
        Text(
            text.uppercase(), color = HarborColors.Ink, fontSize = if (long) 8.sp else if (award) 9.sp else 9.5.sp,
            fontWeight = if (award) FontWeight.Bold else FontWeight.SemiBold, letterSpacing = if (long) 0.2.sp else 1.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Copies the Continue watching snapshot to the clipboard and says so. */
@Composable
fun copyCwDiagnostics(repository: app.harbor.android.data.Repository): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    return {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Harbor CW snapshot", repository.cwSnapshot()))
        app.harbor.android.i18n.I18n.toast(context, app.harbor.android.i18n.I18n.tr("Copied CW diagnostics"), android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** "in 2d 4h", "in 3h 20m", "in 12m", "Airing now", as PC's Continue watching card; null once it has aired. */
internal fun countdown(airsAt: Long, now: Long = System.currentTimeMillis()): String? {
    val diff = airsAt - now
    if (diff <= 0) return null
    val days = diff / 86_400_000
    val hours = diff % 86_400_000 / 3_600_000
    val minutes = diff % 3_600_000 / 60_000
    return when {
        days > 0 -> "in ${days}d ${hours}h"
        hours > 0 -> "in ${hours}h ${minutes}m"
        else -> "in ${maxOf(1, minutes)}m"
    }
}


/**
 * A row's scroll position that starts at its first item whenever the list arrives or its first item
 * changes. A keyed lazy row otherwise keeps the old first item in view, so a fresh list in another
 * order (the saved Home rows swapping for new ones, Continue watching after you watch something)
 * opened part-way along the row.
 */
@Composable
private fun rememberRowStart(firstKey: String?): androidx.compose.foundation.lazy.LazyListState {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(firstKey) {
        if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) state.scrollToItem(0)
    }
    return state
}
