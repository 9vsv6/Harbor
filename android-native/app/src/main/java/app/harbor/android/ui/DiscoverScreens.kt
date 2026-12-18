@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.CalendarItem
import app.harbor.android.data.CatalogCollection
import app.harbor.android.data.Curated
import app.harbor.android.data.Discover
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.Shelf
import app.harbor.android.data.Tmdb
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** Opens Harbor's other pages ("discover", "calendar", "collections") from menus and rails. */
val LocalOpenPage = staticCompositionLocalOf<(String) -> Unit> { {} }

/** The pages Harbor's sidebar lists under the views. */
enum class ExtraPage(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val glyph: Int) {
    DiscoverPage("discover", "Discover", Icons.Rounded.Explore, app.harbor.android.R.drawable.nav_explore),
    CalendarPage("calendar", "Calendar", Icons.Outlined.CalendarMonth, app.harbor.android.R.drawable.nav_calendar),
    CollectionsPage("collections", "Collections", Icons.Outlined.CollectionsBookmark, app.harbor.android.R.drawable.nav_collections),
    DownloadsPage("downloads", "Downloads", Icons.Outlined.CollectionsBookmark, app.harbor.android.R.drawable.nav_download),
    /** Harbor's Plugins page: each installed plugin's own rows. */
    PluginsPage("plugins", "Plugins", Icons.Outlined.CollectionsBookmark, app.harbor.android.R.drawable.set_puzzle),
    LivePage("live", "Live TV", Icons.Outlined.CollectionsBookmark, app.harbor.android.R.drawable.nav_live),
    /** Harbor's community: people, friends, messages and invites (last, so the pages above keep their places). */
    CommunityPage("community", "Community", Icons.Outlined.CollectionsBookmark, app.harbor.android.R.drawable.set_users),
}

@Composable
private fun PageHeader(title: String, onBack: (() -> Unit)?, trailing: @Composable () -> Unit = {}) {
    // Phones: the buttons go on their own scrolling line under the title, so the title never wraps.
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 600 || !tabletLayout()
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
            else Spacer(Modifier.width(8.dp))
            Text(title, color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, maxLines = 1, modifier = Modifier.weight(1f))
            if (!narrow) trailing()
        }
        if (narrow) Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 8.dp)) { trailing() }
    }
}

@Composable
private fun HeaderChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(HarborColors.Elevated).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
        Text(label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------- Discover ----------------

private val discoverRows = app.harbor.android.data.SharedRequests<List<Any?>, List<Meta>>(
    max = 24, ttlMs = 15 * 60_000L,
)

/** The day's shelves and what has loaded of them: an empty list is a shelf with nothing to show, none at all is one still loading. */
@Composable
internal fun rememberDiscoverShelves(repository: Repository): Pair<List<Shelf>, Map<String, List<Meta>>> {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    val metaAddons = remember(addons, builtins) { repository.metaAddons() }
    val day = LocalDate.now()
    val languages = Tmdb.languageKey
    val shelves = remember(tmdbKey, day) { Discover.shelves(tmdbKey != null, 12) }
    val sourceKey = listOf(repository, repository.activeProfile.value?.id, tmdbKey, metaAddons, languages, day)
    fun rowKey(shelf: Shelf): List<Any?> = sourceKey + shelf
    // Paint retained shelves immediately while new requests share the row budget.
    val loaded = remember(sourceKey) {
        mutableStateMapOf<String, List<Meta>>().apply {
            shelves.forEach { shelf -> discoverRows.cached(rowKey(shelf))?.let { put(shelf.id, it) } }
        }
    }
    LaunchedEffect(sourceKey) {
        if (addons.isEmpty()) return@LaunchedEffect
        val slots = kotlinx.coroutines.sync.Semaphore(app.harbor.android.perf.Perf.rowConcurrency)
        coroutineScope {
            shelves.map { shelf -> async {
                slots.acquire()
                try {
                    loaded[shelf.id] = discoverRows.get(rowKey(shelf)) {
                        Discover.load(shelf, tmdbKey, metaAddons).takeIf { it.isNotEmpty() }
                    }.orEmpty()
                } finally { slots.release() }
            } }.awaitAll()
        }
    }
    return shelves to loaded
}

/**
 * Harbor's Discover (views/discover.tsx): the day's shelves with Harbor's special rows woven in
 * after them, as its SPECIAL_ROWS order: genres, the NYT's TV 100, languages, collections,
 * the canon and the Film Registry's newest.
 */
@Composable
fun DiscoverScreen(
    repository: Repository,
    onBack: (() -> Unit)?,
    onOpen: (Meta) -> Unit,
    onTmdbRow: (Tmdb.RowSpec, String) -> Unit,
    onGenre: (type: String, genre: String) -> Unit,
    /** A phone: the page runs under the floating Search and picture, starting this far down. */
    topInset: androidx.compose.ui.unit.Dp? = null,
) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val open = LocalOpenPage.current
    val (shelves, loaded) = rememberDiscoverShelves(repository)
    val nyt = remember { Curated.list("nyt-tv-100") }
    val registry = remember { Curated.list("national-film-registry-latest") }

    LazyColumn(
        Modifier.fillMaxSize().background(HarborColors.Canvas).let { if (topInset == null) it.statusBarsPadding() else it },
        contentPadding = PaddingValues(top = topInset ?: 0.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        item(key = "header") {
            // As PC: no page buttons here. Calendar and Collections are in the rail and the account
            // menu; awards have their own row further down.
            PageHeader("Discover", onBack)
        }
        shelves.forEachIndexed { i, shelf ->
            item(key = shelf.id) { ShelfRail(shelf, loaded[shelf.id], onOpen) }
            when (i) {
                0 -> item(key = "genres") { GenreTiles(onGenre) }
                2 -> {
                    nyt?.let { item(key = "nyt") { CuratedRow(it, onOpen) } }
                    if (tmdbKey != null) {
                        item(key = "languages") { LanguageTiles { code, label -> onTmdbRow(Discover.language(code).copy(title = label), label) } }
                        item(key = "collections") { CollectionsRail(tmdbKey!!) { open("collection/${it.id}") } }
                    }
                }
                4 -> {
                    // PC's Discover: "Browse by Award" after the fourth row (discover.tsx special:awards).
                    item(key = "awards") { AwardTiles { open(PeopleRoutes.award(it)) } }
                    item(key = "canon") { CuratedShelf(Curated.shelf()) }
                }
                5 -> registry?.let { item(key = "registry") { CuratedRow(it, onOpen) } }
            }
        }
    }
}

@Composable
private fun ShelfRail(shelf: Shelf, metas: List<Meta>?, onOpen: (Meta) -> Unit) {
    if (metas != null && metas.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            shelf.kicker?.let { Text(it.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp) }
            Text(shelf.title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        if (metas == null) Box(Modifier.fillMaxWidth().height(186.dp))
        else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(metas.distinctBy { it.id }.take(20), key = { it.type + it.id }) { meta ->
                PosterTile(meta, Modifier.width(124.dp * HarborDisplay.settings.posterScale)) { onOpen(meta) }
            }
        }
    }
}

@Composable
private fun GenreTiles(onGenre: (String, String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Browse by Genre", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(GENRE_TILES, key = { it }) { genre -> GenreTile(genre, Modifier.width(210.dp)) { onGenre("movie", genre) } }
        }
    }
}

/** PC's award tiles (components/award-tiles.tsx): each award, its name and what it honours. */
internal val AWARD_TILES = listOf(
    "oscar" to ("Academy Awards" to "Best Picture and beyond"), "golden_globe" to ("Golden Globes" to "Film and television"),
    "bafta" to ("BAFTA" to "The British Academy"), "emmy" to ("Emmys" to "Television's finest"),
    "sag" to ("SAG Awards" to "Chosen by actors"), "critics_choice" to ("Critics' Choice" to "The critics' cut"),
    "bafta_tv" to ("BAFTA Television" to "British TV's biggest night"), "annie" to ("Annie Awards" to "Animation's finest"),
    "spirit" to ("Spirit Awards" to "Independent film"), "saturn" to ("Saturn Awards" to "Sci-fi, fantasy & horror"),
    "cannes" to ("Cannes" to "Palme d'Or"), "venice" to ("Venice" to "Golden Lion"), "berlin" to ("Berlinale" to "Golden Bear"),
    "cesar" to ("César Awards" to "French cinema"), "goya" to ("Goya Awards" to "Spanish cinema"),
    "blue_dragon" to ("Blue Dragon" to "Korean cinema"), "baeksang" to ("Baeksang" to "Korean film & drama"),
    "bifa" to ("BIFA" to "British independent film"),
)

@Composable
private fun AwardTiles(onAward: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Browse by Award", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(AWARD_TILES, key = { it.first }) { (key, text) ->
                val tint = androidx.compose.ui.graphics.Color(app.harbor.android.data.AwardHistory.tint(key))
                Box(
                    Modifier.width(210.dp).aspectRatio(5f / 4f).clip(RoundedCornerShape(16.dp))
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(lerp(tint, androidx.compose.ui.graphics.Color.Black, 0.72f), lerp(tint, androidx.compose.ui.graphics.Color.Black, 0.9f))))
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
                        .clickable { onAward(key) },
                ) {
                    Text("🏆", fontSize = 40.sp, color = tint, modifier = Modifier.align(Alignment.TopCenter).padding(top = 34.dp))
                    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(text.first, color = androidx.compose.ui.graphics.Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(text.second, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("›", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f), fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

private fun lerp(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
private fun LanguageTiles(onPick: (String, String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Browse by Language", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
        // Tall enough for the code and a two-line name ("French Cinema") at any text size.
        val cardHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (28.dp + 13.sp.toDp() * 1.5f + 14.sp.toDp() * 2.8f + 8.dp).coerceAtLeast(84.dp) }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Discover.languages, key = { it.first }) { (code, label) ->
                Column(
                    Modifier.width(150.dp).height(cardHeight).clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated)
                        .clickable { onPick(code, label) }.padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(code.uppercase(), color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    // A break is allowed after a hyphen ("Spanish-" / "Language"), not inside the word.
                    Text(app.harbor.android.i18n.I18n.tr(label).replace("-", "-​"), color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------- Collections ----------------

@Composable
private fun CollectionsRail(tmdbKey: String, onOpen: (CatalogCollection) -> Unit) {
    val open = LocalOpenPage.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp).clickable { open("collections") }, verticalAlignment = Alignment.CenterVertically) {
            Text("Collections", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "See all", tint = HarborColors.InkSubtle)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(Discover.collections.filter { it.id > 0 && "Sagas" in it.cats }.take(16), key = { it.id }) { c ->
                CollectionCard(c, tmdbKey, Modifier.width(260.dp)) { onOpen(c) }
            }
        }
    }
}

/** Harbor's collection-card.tsx: the collection's backdrop with its name and film count. */
@Composable
private fun CollectionCard(c: CatalogCollection, tmdbKey: String?, modifier: Modifier, onClick: () -> Unit) {
    var data by remember(c.id) { mutableStateOf<Tmdb.Collection?>(null) }
    if (tmdbKey != null) LaunchedEffect(c.id, tmdbKey) { data = Tmdb.collection(tmdbKey, c.id) }
    Box(
        modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated).clickable(onClick = onClick),
    ) {
        data?.backdrop?.let { AsyncImage(it, c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(c.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            data?.parts?.size?.takeIf { it > 0 }?.let { Text("$it films", color = Color(0xCCFFFFFF), fontSize = 12.sp) }
        }
    }
}

/** Harbor's Collections page (views/collections.tsx): the franchise catalog by category. */
@Composable
fun CollectionsScreen(repository: Repository, onBack: () -> Unit) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val open = LocalOpenPage.current
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    // Entries without a TMDB id (0) can't open and would share a list key (a crash): left out.
    val shown = Discover.collections.filter { it.id > 0 && (category == null || category in it.cats) }
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding()) {
        PageHeader("Collections", onBack)
        if (tmdbKey == null) {
            EmptyState("Collections need a TMDB key", "Add your free TMDB key in Settings > Metadata providers to browse franchises.")
            return
        }
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CategoryChip("All", category == null) { category = null }
            Discover.collectionCategories.forEach { c -> CategoryChip(c, category == c) { category = c } }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 260.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shown, key = { it.id }) { c -> CollectionCard(c, tmdbKey, Modifier.fillMaxWidth()) { open("collection/${c.id}") } }
        }
    }
}

@Composable
private fun CategoryChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (on) HarborColors.Canvas else HarborColors.Ink,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) HarborColors.Ink else HarborColors.Elevated).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Harbor's collection page (views/collection.tsx): the backdrop, overview and every film in order. */
@Composable
fun CollectionScreen(repository: Repository, id: Int, onBack: () -> Unit, onOpen: (Meta) -> Unit) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    var data by remember(id) { mutableStateOf<Tmdb.Collection?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, tmdbKey) {
        val key = tmdbKey ?: return@LaunchedEffect
        data = Tmdb.collection(key, id)
        failed = data == null
    }
    val c = data
    Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        when {
            c != null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 0.dp).aspectRatio(16f / 8f).clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))) {
                        c.backdrop?.let { AsyncImage(it, c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to HarborColors.Canvas)))
                        Text(c.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${c.parts.size} films", color = HarborColors.InkSubtle, fontSize = 13.sp)
                        c.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 22.sp) }
                    }
                }
                items(c.parts, key = { it.id }) { meta -> PosterTile(meta) { onOpen(meta) } }
            }
            tmdbKey == null -> EmptyState("Collections need a TMDB key", "Add your free TMDB key in Settings > Metadata providers.")
            failed -> EmptyState("Couldn't load this collection", "TMDB didn't answer. Try again in a moment.")
            else -> Loading(Modifier.padding(top = 160.dp))
        }
        IconButton(onClick = onBack, modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color(0x66000000))) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
        }
    }
}
