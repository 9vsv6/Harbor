package app.harbor.android.ui

import app.harbor.android.ui.theme.glassPageTop
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Tune
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.StreamingServices
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.I18n
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import app.harbor.android.ui.theme.solid

/*
 * Harbor's streaming services on phones and tablets, as PC's desktop has them:
 * "Your Streaming" on Home (streaming-rail.tsx) and each service's "Popular on" page (views/service.tsx):
 * the tinted glow, the category pills, the Filter button at the bottom corner, Top 10 rows with the
 * big outlined numbers (top-rank-card.tsx), then the rest. Data as service-catalog.ts: TMDB discover by
 * watch provider in your region, five pages a batch, up to 200 a kind.
 */

/** PC's tints (src/lib/providers/streaming.ts): the page's glow, and a logo-less service's name. */
internal fun serviceTint(key: String): Color = app.harbor.android.ui.tv.TvServiceTints[key] ?: HarborColors.Accent

/** A service's mark, white, [height] tall (Disney+ draws taller, as PC's logoHeight 46 of 32). */
@Composable
internal fun ServiceMark(service: StreamingServices.Service, height: Dp, modifier: Modifier = Modifier) {
    val h = if (service.key == "disney") height * (46f / 32f) else height
    var failed by remember(service.key) { mutableStateOf(false) }
    if (failed) {
        Text(service.name, color = serviceTint(service.key), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = modifier)
        return
    }
    AsyncImage(
        "file:///android_asset/${service.logo}", service.name,
        contentScale = ContentScale.Fit,
        colorFilter = ColorFilter.tint(HarborColors.Tint),
        onError = { failed = true },
        modifier = modifier.height(h),
    )
}

/** Home's "Your Streaming": a row of dark tiles, each a white logo, opening that service's page. */
@Composable
fun StreamingRail(services: List<StreamingServices.Service>, wide: Boolean, onOpen: (StreamingServices.Service) -> Unit) {
    if (services.isEmpty()) return
    val side = 16.dp
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(I18n.tr("Your Streaming"), color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = side))
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(services, key = { it.key }) { service ->
                Box(
                    Modifier.width(if (wide) 172.dp else 136.dp).height(if (wide) 80.dp else 68.dp)
                        .glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.4f))
                        .clickable { onOpen(service) },
                    contentAlignment = Alignment.Center,
                ) { ServiceMark(service, if (wide) 26.dp else 22.dp, Modifier.padding(horizontal = 14.dp)) }
            }
        }
    }
}

/** service-catalog.ts CATEGORIES: what each pill asks TMDB for. */
private class Category(val id: String, val label: String, val movies: Boolean, val tv: Boolean, val movieGenres: String = "", val tvGenres: String = "")

private val Categories = listOf(
    Category("all", "All", true, true),
    Category("movies", "Movies", true, false),
    Category("tv", "TV Shows", false, true),
    Category("docs", "Documentaries", true, true, "99", "99"),
    Category("anim", "Animation", true, true, "16", "16"),
    Category("kids", "Kids & Family", true, true, "10751", "10751"),
    Category("reality", "Reality", false, true, "", "10764"),
    Category("action", "Action", true, true, "28", "10759"),
    Category("comedy", "Comedy", true, true, "35", "35"),
    Category("drama", "Drama", true, true, "18", "18"),
    Category("horror", "Horror", true, true, "27", "9648"),
    Category("scifi", "Sci-Fi & Fantasy", true, true, "878", "10765"),
    Category("thriller", "Thriller", true, false, "53"),
    Category("romance", "Romance", true, false, "10749"),
)

private const val MaxPerBucket = 200
private const val PagesPerBatch = 5

/** What's been loaded for one service, category and region; kept so Back to the page is instant. */
private class Catalog {
    var movies by mutableStateOf<List<Meta>>(emptyList())
    var series by mutableStateOf<List<Meta>>(emptyList())
    var loading by mutableStateOf(true)
    var busy by mutableStateOf(false)
    var hasMore by mutableStateOf(true)
    var batch = 0
}

private val catalogs = mutableMapOf<String, Catalog>()

private suspend fun fetchBatch(key: String, providers: String, region: String, cat: Category, batch: Int): Pair<List<Meta>, List<Meta>> = coroutineScope {
    val pages = (batch * PagesPerBatch + 1)..(batch * PagesPerBatch + PagesPerBatch)
    fun spec(tv: Boolean): Tmdb.RowSpec {
        val params = buildMap {
            put("with_watch_providers", providers)
            put("watch_region", region)
            put("with_watch_monetization_types", "flatrate|free|ads")
            put("sort_by", "popularity.desc")
            put("include_adult", "false")
            val genres = if (tv) cat.tvGenres else cat.movieGenres
            if (genres.isNotEmpty()) put("with_genres", genres)
        }
        return Tmdb.RowSpec("", if (tv) "/discover/tv" else "/discover/movie", params, if (tv) "series" else "movie")
    }
    var failures = 0
    suspend fun kind(tv: Boolean) = pages.map { page ->
        async { runCatching { Tmdb.row(key, spec(tv), page) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; failures++ }.getOrDefault(emptyList()) }
    }.awaitAll().flatten().filter { it.poster != null }.distinctBy { it.id }
    val movies = async { if (cat.movies) kind(false) else emptyList() }
    val series = async { if (cat.tv) kind(true) else emptyList() }
    val result = movies.await() to series.await()
    // Nothing answered (offline): not "the end of the catalog", so the batch is asked again later.
    val asked = pages.count() * ((if (cat.movies) 1 else 0) + (if (cat.tv) 1 else 0))
    if (asked > 0 && failures == asked) throw java.io.IOException("TMDB didn't answer")
    result
}

@Composable
fun ServicePage(serviceKey: String, onBack: (() -> Unit)?, onOpen: (Meta) -> Unit) {
    val service = StreamingServices.all.firstOrNull { it.key == serviceKey } ?: return
    val settings = HarborDisplay.settings
    val tmdbKey = HarborDisplay.tmdbKey
    val region = settings.region.ifEmpty { java.util.Locale.getDefault().country.ifEmpty { "US" } }.uppercase()
    val wide = sideRailLayout()
    val side = if (wide) 48.dp else 16.dp
    var categoryId by rememberSaveable(serviceKey) { mutableStateOf("all") }
    val category = Categories.first { it.id == categoryId }
    val languages = Tmdb.languageKey
    val catalog = remember(serviceKey, categoryId, region, tmdbKey, languages) { catalogs.getOrPut("$serviceKey|$categoryId|$region|${tmdbKey != null}|$languages") { Catalog() } }
    val scope = rememberCoroutineScope()
    val providers = service.providerIds.joinToString("|")

    fun loadMore() {
        if (tmdbKey == null || catalog.busy || !catalog.hasMore) return
        if (catalog.movies.size >= MaxPerBucket && catalog.series.size >= MaxPerBucket) { catalog.hasMore = false; return }
        catalog.busy = true
        val batch = catalog.batch
        if (batch == 0) catalog.loading = true
        scope.launch {
            try {
                val (m, s) = try { fetchBatch(tmdbKey, providers, region, category, batch) } catch (_: java.io.IOException) {
                    // Offline: forgotten, so opening the page again loads it.
                    if (catalog.movies.isEmpty() && catalog.series.isEmpty()) catalogs.values.remove(catalog)
                    return@launch
                }
                if (m.isEmpty() && s.isEmpty()) catalog.hasMore = false
                catalog.movies = (catalog.movies + m).distinctBy { it.id }.take(MaxPerBucket)
                catalog.series = (catalog.series + s).distinctBy { it.id }.take(MaxPerBucket)
                catalog.batch = batch + 1
            } finally {
                catalog.loading = false
                catalog.busy = false
            }
        }
    }
    LaunchedEffect(catalog) {
        if (tmdbKey == null) catalog.loading = false
        else if (catalog.batch == 0) loadMore()
    }

    var filterOpen by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    // A category's grid loads more as you near its end (PC: within 1200px of the bottom).
    LaunchedEffect(list, catalog, categoryId) {
        if (categoryId == "all") return@LaunchedEffect
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 4) loadMore() }
    }
    val barInset = LocalBarInset.current

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = if (wide) 20.dp else 12.dp
            val minCard = (if (wide) 150.dp else 104.dp) * settings.posterScale
            val columns = ((maxWidth - side * 2 + gap) / (minCard + gap)).toInt().coerceAtLeast(2)
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 72.dp + barInset)) {
                item(key = "header") { ServiceHeader(service, region, side, wide, onBack) }
                item(key = "pills") { CategoryPills(categoryId, side) { categoryId = it } }
                item(key = "gap") { Spacer(Modifier.height(if (wide) 40.dp else 24.dp)) }
                when {
                    catalog.loading -> items((0 until 18).chunked(columns), key = { "skel${it.first()}" }) { row ->
                        GridRow(row.size, columns, side, gap) { SkeletonCard() }
                    }
                    categoryId == "all" -> {
                        val movies = catalog.movies
                        val series = catalog.series
                        if (movies.isEmpty() && series.isEmpty()) item(key = "empty") { EmptyState(tmdbKey != null, side) }
                        else {
                            val rowGap = if (wide) 48.dp else 28.dp
                            fun kindRows(list: List<Meta>, top: String, more: String, plain: String, keyBase: String) {
                                if (list.size >= 10) {
                                    item(key = "$keyBase-top") { Column(Modifier.padding(bottom = rowGap)) { RankRow(I18n.tr(top).replace("{name}", service.name), list.take(10), side, wide, onOpen) } }
                                    if (list.size > 10) item(key = "$keyBase-more") { Column(Modifier.padding(bottom = rowGap)) { MoreRow(I18n.tr(more), list.drop(10), side, wide, onOpen, ::loadMore) } }
                                } else if (list.isNotEmpty()) {
                                    item(key = "$keyBase-plain") { Column(Modifier.padding(bottom = rowGap)) { MoreRow(I18n.tr(plain).replace("{name}", service.name), list, side, wide, onOpen, null) } }
                                }
                            }
                            kindRows(movies, "Top 10 Movies on {name}", "More Movies", "Movies on {name}", "movies")
                            kindRows(series, "Top 10 Series on {name}", "More Series", "Series on {name}", "series")
                        }
                    }
                    else -> {
                        val merged = (catalog.movies + catalog.series).distinctBy { it.id }
                        if (merged.isEmpty()) item(key = "empty") { EmptyState(tmdbKey != null, side) }
                        else items(merged.chunked(columns), key = { "g" + it.first().id }) { row ->
                            GridRow(row.size, columns, side, gap) { i -> PosterTile(row[i], Modifier.fillMaxWidth()) { onOpen(row[i]) } }
                        }
                    }
                }
            }
        }
        // Rows scroll under the status bar: a strip of the page's colour keeps the clock readable.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars).then(if (app.harbor.android.ui.theme.HarborGlass.on) Modifier.glassPageTop() else Modifier.background(HarborColors.Canvas.copy(alpha = 0.92f))))
        CategoryFab(category, filterOpen, { filterOpen = it }, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp + barInset)) { categoryId = it; filterOpen = false }
    }
}

@Composable
private fun ServiceHeader(service: StreamingServices.Service, region: String, side: Dp, wide: Boolean, onBack: (() -> Unit)?) {
    val tint = serviceTint(service.key)
    Box(
        Modifier.fillMaxWidth().drawBehind {
            // radial-gradient(ellipse 90% 100% at 30% 0%, tint 22%, transparent 65%)
            val rx = size.width * 0.9f
            val ry = size.height
            scale(scaleX = rx / ry, scaleY = 1f, pivot = Offset(size.width * 0.3f, 0f)) {
                drawCircle(
                    Brush.radialGradient(0f to tint.copy(alpha = 0x38 / 255f), 0.65f to Color.Transparent, center = Offset(size.width * 0.3f, 0f), radius = ry),
                    radius = ry, center = Offset(size.width * 0.3f, 0f),
                )
            }
        },
    ) {
        Column(Modifier.statusBarsPadding().padding(start = side, end = side, top = if (wide) 40.dp else 4.dp, bottom = if (wide) 24.dp else 12.dp)) {
            if (onBack != null) {
                Box(
                    Modifier.offset(x = (-8).dp).size(40.dp).clip(CircleShape).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.tr("Back"), tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp)) }
                Spacer(Modifier.height(10.dp))
            }
            Text(
                I18n.tr("Popular on").uppercase(), color = HarborColors.InkSubtle,
                fontSize = if (wide) 12.5.sp else 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = if (wide) 0.18.em else 0.2.em,
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.height(if (wide) 64.dp else 48.dp), contentAlignment = Alignment.CenterStart) {
                ServiceMark(service, if (wide) 56.dp else 44.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                I18n.tr("The most-watched movies and series on {name} right now in {region}.").replace("{name}", service.name).replace("{region}", region),
                color = HarborColors.InkMuted, fontSize = if (wide) 14.5.sp else 13.5.sp, lineHeight = if (wide) 23.sp else 21.sp,
                modifier = Modifier.widthIn(max = 576.dp),
            )
        }
    }
}

@Composable
private fun CategoryPills(active: String, side: Dp, onPick: (String) -> Unit) {
    val state = rememberLazyListState()
    val index = Categories.indexOfFirst { it.id == active }
    LaunchedEffect(index) {
        val visible = state.layoutInfo.visibleItemsInfo
        val shown = visible.firstOrNull { it.index == index }
        val end = state.layoutInfo.viewportEndOffset
        if (shown == null || shown.offset < 0 || shown.offset + shown.size > end) state.animateScrollToItem(index.coerceAtLeast(0))
    }
    Box(Modifier.padding(top = 4.dp)) {
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Categories, key = { it.id }) { c ->
                val on = c.id == active
                Box(
                    Modifier
                        .then(if (on) Modifier.solid(CircleShape, HarborColors.Solid) else Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.4f), HarborColors.EdgeSoft))
                        .clickable { onPick(c.id) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                ) {
                    Text(I18n.tr(c.label), color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        // The edges fade where there's more to scroll.
        if (state.canScrollBackward) Box(Modifier.align(Alignment.CenterStart).width(48.dp).height(36.dp).background(Brush.horizontalGradient(listOf(HarborColors.Canvas, Color.Transparent))))
        if (state.canScrollForward) Box(Modifier.align(Alignment.CenterEnd).width(48.dp).height(36.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, HarborColors.Canvas))))
    }
}

/** PC's CategoryFab: a small "Filter" button in the corner that opens the same categories as a list. */
@Composable
private fun CategoryFab(active: Category, open: Boolean, setOpen: (Boolean) -> Unit, modifier: Modifier, onPick: (String) -> Unit) {
    if (open) {
        BackHandler { setOpen(false) }
        Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { setOpen(false) })
    }
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open) {
            val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
            Column(
                Modifier.width(176.dp).heightIn(max = maxHeight).shadow(24.dp, RoundedCornerShape(16.dp))
                    .glass(RoundedCornerShape(16.dp), HarborColors.Canvas, HarborColors.edgeSoft(0.6f), floats = true)
                    .verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
            ) {
                Categories.forEach { c ->
                    val on = c.id == active.id
                    Text(
                        I18n.tr(c.label), color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.5.sp,
                        modifier = Modifier.fillMaxWidth().background(if (on) HarborColors.Ink.copy(alpha = 0.1f) else Color.Transparent)
                            .clickable { onPick(c.id) }.padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }
        }
        Row(
            Modifier.height(32.dp).glass(RoundedCornerShape(6.dp), HarborColors.Canvas.copy(alpha = 0.9f), HarborColors.edgeSoft(0.4f), floats = true)
                .clickable { setOpen(!open) }.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Rounded.Tune, null, tint = HarborColors.InkMuted, modifier = Modifier.size(13.dp))
            Text(I18n.tr(active.label), color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun RowTitle(title: String, side: Dp) {
    Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = side))
}

@Composable
private fun MoreRow(title: String, metas: List<Meta>, side: Dp, wide: Boolean, onOpen: (Meta) -> Unit, onNearEnd: (() -> Unit)?) {
    val state = rememberLazyListState()
    if (onNearEnd != null) {
        LaunchedEffect(state, metas.size) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .distinctUntilChanged()
                .collect { if (it >= metas.size - 6) onNearEnd() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RowTitle(title, side)
        val width = (if (wide) 150.dp else 124.dp) * HarborDisplay.settings.posterScale
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 12.dp)) {
            items(metas, key = { it.id }, contentType = { "poster" }) { meta -> PosterTile(meta, Modifier.width(width), inRow = true) { onOpen(meta) } }
        }
    }
}

@Composable
private fun RankRow(title: String, metas: List<Meta>, side: Dp, wide: Boolean, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RowTitle(title, side)
        val width = (if (wide) 180.dp else 150.dp) * HarborDisplay.settings.posterScale
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 10.dp)) {
            itemsIndexed(metas, key = { _, m -> m.id }) { i, meta -> TopRankCard(meta, i + 1, width) { onOpen(meta) } }
        }
    }
}

private val RankFont = FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))

/**
 * top-rank-card.tsx: the poster on the right 60%, a big outlined numeral behind it that fades in from
 * the left and out under the poster, and the title under the poster.
 */
@Composable
private fun TopRankCard(meta: Meta, rank: Int, width: Dp, onClick: () -> Unit) {
    val density = LocalDensity.current
    val numeralSize = with(density) { (width.toPx() * 230f / 228f).toSp() }
    val stroke = with(density) { 2.6.dp.toPx() }
    val rim = Stroke(width = stroke)
    val numeral = TextStyle(fontFamily = RankFont, fontWeight = FontWeight.SemiBold, fontSize = numeralSize, lineHeight = numeralSize, letterSpacing = (-0.01).em)
    Box(Modifier.width(width).aspectRatio(228f / 246f).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxSize().padding(start = if (rank == 1) width * 0.18f else 0.dp).offset(x = if (rank == 1) 0.dp else -(width * 0.03f)),
            contentAlignment = Alignment.CenterStart,
        ) {
            // The fade runs across the numeral itself (PC masks the numeral's own box), not the card.
            val masked = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // mask: transparent 0 → black 12% → black 54% → transparent 82%
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.54f to Color.Black, 0.82f to Color.Transparent, endX = size.width),
                        blendMode = BlendMode.DstIn,
                    )
                }
            if (rank >= 10) {
                Row(masked) {
                    Text("1", style = numeral.copy(color = HarborColors.InkMuted, drawStyle = rim), maxLines = 1, softWrap = false)
                    Box(Modifier.offset(x = with(density) { -(numeralSize.toPx() * 0.2f).toDp() })) {
                        Text("0", style = numeral.copy(color = HarborColors.Canvas), maxLines = 1, softWrap = false)
                        Text("0", style = numeral.copy(color = HarborColors.InkMuted, drawStyle = rim), maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Text("$rank", style = numeral.copy(color = HarborColors.InkMuted, drawStyle = rim), maxLines = 1, softWrap = false, modifier = masked)
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).aspectRatio(2f / 3f)
                .shadow(if (app.harbor.android.ui.theme.HarborGlass.on) 0.dp else 6.dp, RoundedCornerShape(12.dp)).glass(RoundedCornerShape(12.dp), HarborColors.Elevated),
        ) {
            TitlePoster(meta, meta.name, Modifier.fillMaxSize())
        }
        NameText(
            meta.name, color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Start,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = width * 0.93f).fillMaxWidth(0.63f),
        )
    }
}

@Composable
private fun GridRow(count: Int, columns: Int, side: Dp, gap: Dp, cell: @Composable (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = side, end = side, bottom = if (side > 20.dp) 36.dp else 20.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
        repeat(columns) { i -> Box(Modifier.weight(1f)) { if (i < count) cell(i) } }
    }
}

@Composable
private fun SkeletonCard() {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(0.3f, 0.6f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Box(
        Modifier.fillMaxWidth().aspectRatio(2f / 3f).graphicsLayer { alpha = if (HarborGlass.on) pulse * 1.6f else 1f }
            .glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = pulse), HarborColors.EdgeSoft),
    )
}

@Composable
private fun EmptyState(hasKey: Boolean, side: Dp) {
    val edge = HarborColors.edgeSoft(0.9f)
    Box(
        Modifier.padding(horizontal = side).fillMaxWidth().drawBehind {
            drawRoundRect(edge, style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))), cornerRadius = CornerRadius(16.dp.toPx()))
        }.padding(horizontal = 24.dp, vertical = 64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (hasKey) I18n.tr("Nothing matched this filter. Try another category or change your region in Settings.")
            else I18n.tr("Add a TMDB key in Settings → Library to power this view."),
            color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
    }
}

/*
 * The TV's service page, as Big Picture's (bp-service.tsx, use-bp-service-rows.ts): the service's
 * tinted glow over the spotlight, then a row for each category (Popular on X, Movies, TV Shows,
 * Documentaries...), each a page of TMDB's movies and series interleaved, filled in as they arrive.
 */

/** A service's rows on the TV, kept so Back to the page is instant. */
/** One loaded category row: its posters and the feed See all opens. No callbacks, so it outlives the screen. */
private class TvServiceRow(val id: String, val title: String, val metas: List<Meta>, val spec: Tmdb.RowSpec)

private class TvServiceRows {
    var rows by mutableStateOf<List<TvServiceRow>>(emptyList())
    var done by mutableStateOf(false)
    /** Categories that answered, kept across a load cut short by leaving the page. */
    val found = java.util.concurrent.ConcurrentHashMap<String, TvServiceRow>()
}

private val tvServiceRows = mutableMapOf<String, TvServiceRows>()

private fun tvServiceSpec(providers: String, region: String, cat: Category, tv: Boolean): Tmdb.RowSpec {
    val params = buildMap {
        put("with_watch_providers", providers)
        put("watch_region", region)
        put("with_watch_monetization_types", "flatrate|free|ads")
        put("sort_by", "popularity.desc")
        put("include_adult", "false")
        val genres = if (tv) cat.tvGenres else cat.movieGenres
        if (genres.isNotEmpty()) put("with_genres", genres)
    }
    return Tmdb.RowSpec(cat.label, if (tv) "/discover/tv" else "/discover/movie", params, if (tv) "series" else "movie")
}

@Composable
fun TvServicePage(serviceKey: String, onOpen: (Meta) -> Unit, onSeeAll: (Tmdb.RowSpec, String) -> Unit) {
    val service = StreamingServices.all.firstOrNull { it.key == serviceKey } ?: return
    val settings = HarborDisplay.settings
    val tmdbKey = HarborDisplay.tmdbKey
    val region = settings.region.ifEmpty { java.util.Locale.getDefault().country.ifEmpty { "US" } }.uppercase()
    val providers = service.providerIds.joinToString("|")
    // Per language too: titles, posters and art come in your metadata languages.
    val cacheKey = "$serviceKey|$region|${tmdbKey != null}|${Tmdb.languageKey}"
    val state = remember(cacheKey) { tvServiceRows.getOrPut(cacheKey) { TvServiceRows() } }

    LaunchedEffect(state) {
        if (state.done) return@LaunchedEffect
        val key = tmdbKey ?: run { state.done = true; return@LaunchedEffect }
        val order = Categories.map { it.id }
        val slots = kotlinx.coroutines.sync.Semaphore(app.harbor.android.perf.Perf.rowConcurrency)
        val found = state.found
        var failed = false
        fun publish() { state.rows = order.mapNotNull { found[it]?.takeIf { r -> r.metas.isNotEmpty() } } }
        if (found.containsKey("all")) publish()
        coroutineScope {
            // Categories already answered (before you left the page mid-load) aren't asked again.
            Categories.filterNot { found.containsKey(it.id) }.forEach { cat ->
                launch {
                    val metas = slots.withPermit {
                        suspend fun feed(tv: Boolean) = runCatching { Tmdb.row(key, tvServiceSpec(providers, region, cat, tv), 1) }
                            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; failed = true }.getOrNull()
                        val movies = async { if (cat.movies) feed(false) else emptyList() }
                        val series = async { if (cat.tv) feed(true) else emptyList() }
                        val m = movies.await() ?: return@withPermit null
                        val s = series.await() ?: return@withPermit null
                        val mp = m.filter { it.poster != null }
                        val sp = s.filter { it.poster != null }
                        // As use-bp-service-rows' mix(): a movie, a show, a movie...
                        buildList { for (i in 0 until maxOf(mp.size, sp.size)) { mp.getOrNull(i)?.let(::add); sp.getOrNull(i)?.let(::add) } }.distinctBy { it.id }
                    } ?: return@launch // A failed request: asked again the next time the page opens.
                    val title = if (cat.id == "all") "${I18n.tr("Popular on")} ${service.name}" else I18n.tr(cat.label)
                    // See all: the row's own feed as a grid (its movies, or its shows when it has no movies).
                    val spec = tvServiceSpec(providers, region, cat, tv = !cat.movies).copy(title = title)
                    found[cat.id] = TvServiceRow(cat.id, title, metas, spec)
                    // Shown once "Popular on" is in, so a later row can't push in above where focus starts.
                    if (found.containsKey("all")) publish()
                }
            }
        }
        publish()
        state.done = true
        // A connection that dropped isn't kept as an empty catalog: the next visit loads it again.
        if (failed) tvServiceRows.remove(cacheKey)
    }
    // Rows are made here, with this screen's See all: a callback kept in the cache would belong to a
    // navigation that's gone (after switching profiles).
    val seeAll by rememberUpdatedState(onSeeAll)
    val rows = remember(state.rows) {
        state.rows.map { r ->
            app.harbor.android.ui.tv.TvRow("svc:$serviceKey:${r.id}", r.title, r.metas, action = I18n.tr("See all"), onAction = { seeAll(r.spec, r.title) })
        }
    }

    val tint = serviceTint(serviceKey)
    Box(Modifier.fillMaxSize()) {
        if (rows.isNotEmpty()) {
            app.harbor.android.ui.tv.TvBigPictureHome(rows, tmdbKey, { emptyList() }, onOpen, {}, viewKey = "service:$serviceKey")
        } else {
            Column(Modifier.align(Alignment.Center).padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(service.name, color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        !state.done -> I18n.tr("Loading…")
                        tmdbKey != null -> I18n.tr("Nothing matched this filter. Try another category or change your region in Settings.")
                        else -> I18n.tr("Add a TMDB key in Setup to power this view.")
                    },
                    color = HarborColors.InkMuted, fontSize = 15.sp,
                )
            }
        }
        // bp-service's glow: the service's tint, an ellipse from the top left.
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(listOf(tint.copy(alpha = 0.16f), Color.Transparent), center = Offset(size.width * 0.3f, 0f), radius = size.width * 0.55f))
        })
    }
}
