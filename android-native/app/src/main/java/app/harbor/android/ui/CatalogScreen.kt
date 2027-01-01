package app.harbor.android.ui

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.canPage
import app.harbor.android.data.startExtras
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb

/** "See all" for a row: the whole catalog as a grid, loading more pages as it scrolls. */
@Composable
fun CatalogScreen(
    repository: Repository,
    addonId: String,
    type: String,
    catalogId: String,
    genre: String?,
    title: String,
    onBack: () -> Unit,
    onOpen: (Meta) -> Unit,
    tmdb: Tmdb.RowSpec? = null,
) {
    if (tmdb != null) {
        TmdbCatalog(repository, tmdb, title, onBack, onOpen)
        return
    }
    val addons by repository.addons.collectAsState()
    val builtins by repository.builtins.collectAsState()
    val addon = remember(addons, builtins) { repository.metaAddons().firstOrNull { it.manifest.id == addonId } }
    val catalog = addon?.manifest?.catalogs?.firstOrNull { it.type == type && it.id == catalogId }
    var metas by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= metas.size - 12 } }
    val canPage = catalog?.canPage == true
    var fetchedCount by remember(addon, catalog) { mutableStateOf(0) }
    var fetchedIds by remember(addon, catalog) { mutableStateOf(emptySet<String>()) }

    // metas.size too: a first page that fits on a wide screen leaves nearEnd true, and the next page must still load.
    LaunchedEffect(addon, catalog, nearEnd, metas.size, fetchedCount) {
        if (addon == null || catalog == null || loading || done) return@LaunchedEffect
        if (metas.isNotEmpty() && (!nearEnd || !canPage)) return@LaunchedEffect
        loading = true
        val extra = buildMap {
            // A catalog that needs a choice (a genre, a year) starts with its first one.
            putAll(catalog.startExtras.orEmpty())
            genre?.let { g -> put(catalog.extra.firstOrNull { it.name.equals("genre", true) }?.name ?: "genre", g) }
            if (fetchedCount > 0) put("skip", fetchedCount.toString())
        }
        // Scrolled back up mid-load: that cancels this; it mustn't count as "no more pages".
        val page = try { AddonClient.catalog(addon, catalog, extra, filterKids = false) }
            catch (e: kotlinx.coroutines.CancellationException) { loading = false; throw e }
            catch (_: Exception) { emptyList() }
        val known = metas.map { it.id }.toSet()
        // distinctBy: a title repeated within one page would crash the grid (each cell's key must be unique).
        val fresh = app.harbor.android.data.KidsFilter.filterMetas(page).filter { it.id !in known }.distinctBy { it.id }
        if (page.isEmpty() || !canPage || page.all { it.id in fetchedIds }) done = true
        fetchedIds = fetchedIds + page.map { it.id }
        fetchedCount += page.size
        metas = metas + fresh
        loading = false
    }

    if (app.harbor.android.perf.Perf.isTv) {
        TvCatalog(if (genre != null) "Genre" else "Catalog", title, metas, grid, loading, genre?.let { GENRE_PALETTE[it] }?.let { Color(it.from) }, onOpen) {
            when {
                addon == null || catalog == null -> if (builtins.isEmpty()) Loading() else EmptyState("Catalog not found", "The addon for this row isn't installed any more.")
                loading || !done -> Loading()
                else -> EmptyState("Nothing here", "This catalog came back empty.")
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().harborPage().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            addon == null || catalog == null -> if (builtins.isEmpty()) Loading() else EmptyState("Catalog not found", "The addon for this row isn't installed any more.")
            metas.isEmpty() && loading -> Loading()
            metas.isEmpty() -> EmptyState("Nothing here", "This catalog came back empty.")
            else -> LazyVerticalGrid(
                state = grid,
                columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalRadioRoom.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(metas, key = { it.type + it.id }) { meta -> PosterTile(meta) { onOpen(meta) } }
                if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
            }
        }
    }
}

/** "See all" for a TMDB row: TMDB pages of 20, loaded as the grid scrolls. */
@Composable
private fun TmdbCatalog(repository: Repository, spec: Tmdb.RowSpec, title: String, onBack: () -> Unit, onOpen: (Meta) -> Unit) {
    val key by repository.tmdbKey.collectAsState()
    var metas by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var page by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= metas.size - 12 } }

    LaunchedEffect(key, nearEnd, metas.size, page) {
        val k = key ?: return@LaunchedEffect
        if (loading || done || (metas.isNotEmpty() && !nearEnd) || page >= 20) return@LaunchedEffect
        loading = true
        val next = try { Tmdb.row(k, spec, page + 1) }
            catch (e: kotlinx.coroutines.CancellationException) { loading = false; throw e }
            catch (_: Exception) { emptyList() }
        val known = metas.map { it.id }.toSet()
        val safe = if (app.harbor.android.data.KidsFilter.isKidsRow(spec)) next else app.harbor.android.data.KidsFilter.filterMetas(next)
        val fresh = safe.filter { it.id !in known }.distinctBy { it.id }
        if (next.isEmpty()) done = true
        metas = metas + fresh
        page++
        loading = false
    }

    if (app.harbor.android.perf.Perf.isTv) {
        TvCatalog("Discover", title, metas, grid, loading, null, onOpen) {
            if (loading || key != null && !done) Loading() else EmptyState("Nothing here", "TMDB returned nothing for this row.")
        }
        return
    }
    Column(Modifier.fillMaxSize().harborPage().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            metas.isEmpty() && (loading || key != null && !done) -> Loading()
            metas.isEmpty() -> EmptyState("Nothing here", "TMDB returned nothing for this row.")
            else -> LazyVerticalGrid(
                state = grid,
                columns = GridCells.Adaptive(minSize = 112.dp * HarborDisplay.settings.posterScale),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalRadioRoom.current),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(metas, key = { it.type + it.id }) { meta -> PosterTile(meta) { onOpen(meta) } }
                if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
            }
        }
    }
}

/** The same grid as Big Picture draws it, for a television. */
@Composable
private fun TvCatalog(
    eyebrow: String, title: String, metas: List<Meta>, grid: androidx.compose.foundation.lazy.grid.LazyGridState, loading: Boolean, tint: Color?,
    onOpen: (Meta) -> Unit, empty: @Composable () -> Unit,
) {
    app.harbor.android.ui.tv.TvGridPage(
        eyebrow, title, if (metas.isEmpty()) null else if (loading) "Loading more..." else "${metas.size} titles",
        metas.map { it.type + it.id }, grid, tint, empty = empty,
    ) { i, width, focus, onFocused ->
        app.harbor.android.ui.tv.PosterTile(metas[i], focus, onFocused, width) { onOpen(metas[i]) }
    }
}
