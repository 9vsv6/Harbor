package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.CatalogCollection
import app.harbor.android.data.Discover
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import app.harbor.android.ui.theme.solid

/** views/collections.tsx's feed: a search for the word every franchise's TMDB entry carries. */
private const val FEED_QUERY = "collection"
private val SUFFIX = Regex("""\s*[-:]?\s*(?:the\s+)?collection$""", RegexOption.IGNORE_CASE)

private fun stripSuffix(name: String) = name.replace(SUFFIX, "").trim().ifEmpty { name }

/** Harbor's Collections page (views/collections.tsx) on phones and tablets: search, a featured saga, the catalog, then all of TMDB's. */
@Composable
fun CollectionsScreen(repository: Repository, onBack: () -> Unit) {
    val tmdbKey by repository.tmdbKey.collectAsState()
    val open = LocalOpenPage.current
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val search = query.trim().takeIf { it.length >= 2 }
    // Entries without a TMDB id (0) can't open and would share a list key (a crash): left out.
    val catalog = remember { Discover.collections.filter { it.id > 0 }.distinctBy { it.id } }
    val shown = remember(category) { catalog.filter { category == null || category in it.cats } }
    val featured = remember { catalog.filter { "Sagas" in it.cats }.let { it[(LocalDate.now().toEpochDay() % it.size).toInt()] } }
    val remote = search ?: FEED_QUERY.takeIf { category == null }

    val grid = rememberLazyGridState()
    var hits by remember { mutableStateOf(emptyList<Tmdb.CollectionHit>()) }
    var done by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val nearEnd by remember { derivedStateOf { grid.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 8 } } }
    LaunchedEffect(remote, tmdbKey) {
        hits = emptyList(); failed = false; done = remote == null
        val key = tmdbKey ?: return@LaunchedEffect
        val wanted = remote ?: return@LaunchedEffect
        if (search != null) delay(TYPING_PAUSE)
        val known = catalog.map { it.id }.toSet()
        var page = 1
        while (!done) {
            // The next page is asked for only once the end is close.
            if (page > 1) snapshotFlow { nearEnd }.first { it }
            try {
                val (batch, pages) = Tmdb.searchCollections(key, wanted, page)
                val seen = hits.map { it.id }.toSet()
                hits = hits + batch.distinctBy { it.id }.filter { it.id !in seen && (search != null || it.id !in known) }
                if (batch.isEmpty() || page >= pages) done = true
                page++
                // Let the new cards be measured before asking whether the end is still close.
                delay(150)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true; done = true
            }
        }
    }

    val tablet = tabletLayout()
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Adaptive(minSize = if (tablet) 210.dp else 160.dp),
        modifier = Modifier.fillMaxSize().harborPage().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 110.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        full("header") {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = (-8).dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
                Text("Collections", color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, maxLines = 1)
            }
        }
        val key = tmdbKey
        if (key == null) {
            full("no-key") {
                LibraryEmpty(
                    "Collections need a TMDB key", "Every movie franchise in one place, from TMDB. The key is free.", Icons.Rounded.Key,
                ) { HButton(onClick = { SettingsJump.value = "Metadata"; open("profile") }) { Text("Add a TMDB key") } }
            }
            return@LazyVerticalGrid
        }
        full("search") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Every saga in one place. Search anything: if it exists, it's here.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp)
                CollectionSearch(query) { query = it }
            }
        }
        if (search == null) full("categories") {
            LazyRow(Modifier.bleed(16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { PagePill("All", category == null) { category = null } }
                items(Discover.collectionCategories) { c -> PagePill(c, category == c) { category = c } }
            }
        }
        if (search == null && category == null) full("featured") { FeaturedCollection(featured, key) { open("collection/${featured.id}") } }
        if (search == null) {
            full("catalog-title") { GridTitle(category ?: "Popular franchises", shown.size) }
            items(shown, key = { "c${it.id}" }) { c -> CollectionCard(c.id, c.name, key, Modifier.fillMaxWidth()) { open("collection/${c.id}") } }
        }
        if (remote != null) {
            full("remote-title") {
                if (search == null) GridTitle("Every collection", null)
                else Text(
                    if (failed && hits.isEmpty()) "TMDB didn't answer. Try again in a moment."
                    else if (done && hits.isEmpty()) "Nothing matched. Try the franchise's first film name."
                    else I18n.tr("Results for \"{query}\"").replace("{query}", search),
                    color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
            items(hits, key = { "h${it.id}" }) { h -> CollectionCard(h.id, stripSuffix(h.name), key, Modifier.fillMaxWidth(), h.backdrop) { open("collection/${h.id}") } }
            if (!done) full("loading") {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Runs a row to the screen's edges, past the page's side padding. */
internal fun Modifier.bleed(side: Dp): Modifier = layout { measurable, constraints ->
    val extra = side.roundToPx()
    val placed = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra * 2))
    layout(constraints.maxWidth, placed.height) { placed.place(-extra, 0) }
}

@Composable
private fun GridTitle(title: String, count: Int?) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (count != null) Text("$count", color = HarborColors.InkSubtle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CollectionSearch(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), HarborColors.Elevated).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        HTextField(
            query, onChange, Modifier.weight(1f), singleLine = true, bare = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            label = { Text("Search every collection on TMDB...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear search", tint = HarborColors.InkMuted, modifier = Modifier.size(19.dp)) }
    }
}

/** The pages' filter pill, with its count when it has one. */
@Composable
internal fun PagePill(label: String, on: Boolean, count: Int? = null, onClick: () -> Unit) {
    Row(
        Modifier.then(
            if (on) Modifier.solid(RoundedCornerShape(50), HarborColors.Solid)
            else Modifier.glass(RoundedCornerShape(50), HarborColors.Surface, HarborColors.EdgeSoft),
        ).clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(label, color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        if (count != null) Text("$count", color = if (on) HarborColors.OnSolid.copy(alpha = 0.6f) else HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A saga a day: its backdrop and what it's about, with its first films beside it where there's room. */
@Composable
private fun FeaturedCollection(c: CatalogCollection, tmdbKey: String, onClick: () -> Unit) {
    var data by remember(c.id) { mutableStateOf<Tmdb.Collection?>(null) }
    LaunchedEffect(c.id, tmdbKey) { data = Tmdb.collection(tmdbKey, c.id) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Box(
        Modifier.fillMaxWidth().height(if (wide) 250.dp else 230.dp).clip(RoundedCornerShape(20.dp)).background(tint(c.id))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(20.dp)).clickable(onClick = onClick),
    ) {
        data?.backdrop?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.1f to Color(0x1A000000), 1f to Color(0xF0000000))))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("FEATURED", color = Color(0xD9FFFFFF), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(c.name, color = Color.White, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                data?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 13.5.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                data?.parts?.size?.takeIf { it > 0 }?.let { Text(if (it == 1) "1 film" else "$it films", color = Color(0x99FFFFFF), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data?.parts.orEmpty().filter { it.poster != null }.take(3).forEach { film ->
                    AsyncImage(HarborDisplay.posterFor(film), null, contentScale = ContentScale.Crop, modifier = Modifier.width(76.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp)))
                }
            }
        }
    }
}

/** collection-card.tsx's own colour for a collection, shown until its picture is there. */
private fun tint(id: Int): Brush {
    val hue = (id.toLong() * 47 % 360).toFloat()
    return Brush.linearGradient(listOf(Color.hsl(hue, 0.42f, 0.30f), Color.hsl(hue, 0.40f, 0.10f)))
}

/** Harbor's collection-card.tsx: the collection's backdrop with its film count and name. */
@Composable
internal fun CollectionCard(id: Int, name: String, tmdbKey: String?, modifier: Modifier, knownBackdrop: String? = null, onClick: () -> Unit) {
    var data by remember(id) { mutableStateOf<Tmdb.Collection?>(null) }
    if (tmdbKey != null) LaunchedEffect(id, tmdbKey) { data = Tmdb.collection(tmdbKey, id) }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.aspectRatio(16f / 10f).clip(shape).background(remember(id) { tint(id) }).border(1.dp, HarborColors.EdgeSoft, shape).clickable(onClick = onClick)) {
        (knownBackdrop ?: data?.backdrop)?.let { AsyncImage(it, name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.3f to Color(0x14000000), 1f to Color(0xE6000000))))
        data?.parts?.size?.takeIf { it > 0 }?.let { n ->
            Row(
                Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape).background(Color(0x8C000000)).padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(painterResource(R.drawable.set_layers), null, tint = Color(0xD9FFFFFF), modifier = Modifier.size(12.dp))
                Text(if (n == 1) "1 film" else "$n films", color = Color(0xD9FFFFFF), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(name, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}
