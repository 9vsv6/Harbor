package app.harbor.android.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.CardIds
import app.harbor.android.data.HarborImdb
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import androidx.compose.material3.Text as Words

/** The kinds a search's results are narrowed to. */
internal enum class SearchKind(val label: String) { All("All"), Movies("Movies"), Shows("Shows"), Anime("Anime"), People("People"), Plugins("Plugins") }

/** A result's kind; null for an addon's own types, which only All shows. */
internal fun searchKind(meta: Meta): SearchKind? = when {
    meta.type == "anime" || AnimeInfo.isAnimeId(meta.id) -> SearchKind.Anime
    meta.type == "movie" -> SearchKind.Movies
    meta.type == "series" -> SearchKind.Shows
    else -> null
}

/** The kinds a search found with how many of each, All first. */
internal fun searchKinds(found: SearchFound): List<Pair<SearchKind, Int>> {
    val counts = found.titles.groupingBy(::searchKind).eachCount()
    return SearchKind.entries.mapNotNull { kind ->
        val count = when (kind) {
            SearchKind.All -> found.titles.size + found.people.size
            SearchKind.People -> found.people.size
            // Plugins answer on their own time: the page adds them.
            SearchKind.Plugins -> 0
            else -> counts[kind] ?: 0
        }
        if (count > 0) kind to count else null
    }
}

private val CardShape = RoundedCornerShape(20.dp)

/** The search field: Harbor's pill, with a spinner while newer results come and a cross to empty it. */
@Composable
internal fun SearchField(
    query: String, onQuery: (String) -> Unit, loading: Boolean, source: MutableInteractionSource,
    onClear: () -> Unit, onSearch: () -> Unit,
    modifier: Modifier = Modifier, fieldModifier: Modifier = Modifier,
) {
    val focused by source.collectIsFocusedAsState()
    val manager = androidx.compose.ui.platform.LocalFocusManager.current
    app.harbor.android.ui.devices.RemoteTypable(focused, query, "Search", onQuery, onSearch) { manager.clearFocus() }
    // Beside the search glyph whatever is typed: an English title in an Arabic app would sit at the far side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    BasicTextField(
        query, onQuery,
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium,
            textAlign = side, textDirection = TextDirection.Content,
        ),
        cursorBrush = SolidColor(HarborColors.Accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        interactionSource = source,
        modifier = modifier.then(fieldModifier),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape).background(HarborColors.Surface)
                    .border(if (focused) 1.5.dp else 1.dp, if (focused) HarborColors.Accent else HarborColors.EdgeSoft, CircleShape)
                    .padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = if (focused) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(21.dp))
                Box(Modifier.weight(1f).padding(horizontal = 12.dp), propagateMinConstraints = true) {
                    if (query.isEmpty()) Text("Search movies, shows, people...", color = HarborColors.InkSubtle, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (loading) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                // Never focused: after a search from a keyboard the focus would land on it, with a ring around it.
                if (query.isNotEmpty()) Icon(
                    Icons.Rounded.Close, I18n.tr("Clear search"), tint = HarborColors.InkMuted,
                    modifier = Modifier.focusProperties { canFocus = false }.size(40.dp).clip(CircleShape).clickable(onClick = onClear).padding(10.dp),
                )
            }
        },
    )
}

@Composable
internal fun SearchHeading(text: String) {
    Text(text, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
internal fun SearchKinds(kinds: List<Pair<SearchKind, Int>>, picked: SearchKind, side: Dp, waiting: Boolean = false, onPick: (SearchKind) -> Unit) {
    LazyRow(Modifier.bleed(side), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(kinds, key = { it.first.name }) { (kind, count) ->
            val on = kind == picked
            Row(
                Modifier.heightIn(min = 38.dp).clip(CircleShape).background(if (on) HarborColors.Ink else HarborColors.Surface)
                    .border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape)
                    .clickable { onPick(kind) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(kind.label, color = if (on) HarborColors.Canvas else HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (kind == SearchKind.Plugins && waiting) CircularProgressIndicator(Modifier.size(13.dp), color = if (on) HarborColors.Canvas else HarborColors.InkMuted, strokeWidth = 1.8.dp)
                else Text("$count", color = if (on) HarborColors.Canvas.copy(alpha = 0.6f) else HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * The best match (Harbor PC's top-match.tsx): its poster, name, kind, year, rating and story, over a
 * faint picture from the title. What the search left out comes from the title's own page.
 */
@Composable
internal fun TopMatchCard(found: Meta, repository: Repository, wide: Boolean, onOpen: () -> Unit) {
    val page by produceState<Meta?>(null, found.id, found.type) {
        value = runCatching { AddonClient.meta(repository.metaAddons(), found.type, found.id) }.getOrNull()
    }
    val meta = page?.let {
        found.copy(
            background = found.background ?: it.background, description = it.description ?: found.description,
            releaseInfo = it.releaseInfo ?: found.releaseInfo, imdbRating = it.imdbRating ?: found.imdbRating, genres = it.genres ?: found.genres,
        )
    } ?: found
    val anime = AnimeInfo.isAnimeId(meta.id)
    val rating by produceState(meta.imdbRating, meta.id, meta.imdbRating) {
        // The posters' source first (Harbor's IMDb service), so the card and its poster agree.
        value = (if (anime) null else CardIds.knownImdb(meta)?.let { HarborImdb.title(it) }) ?: meta.imdbRating
    }
    val words = rememberHeroText(meta)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.fillMaxWidth().clip(CardShape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CardShape)
            .titleClickable(found, onOpen),
    ) {
        val art = meta.background ?: meta.id.takeIf { it.startsWith("tt") }?.let { "https://images.metahub.space/background/medium/$it/img" }
        if (art != null) Box(Modifier.matchParentSize()) {
            AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f })
            // The words stay on a quiet ground: the picture shows towards the end of the card.
            val stops = listOf(HarborColors.Surface, HarborColors.Surface.copy(alpha = 0.86f), HarborColors.Surface.copy(alpha = if (wide) 0.25f else 0.55f))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(if (rtl) stops.reversed() else stops)))
        }
        Row(Modifier.fillMaxWidth().padding(if (wide) 20.dp else 14.dp), horizontalArrangement = Arrangement.spacedBy(if (wide) 22.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (wide) 148.dp else 112.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated)) {
                TitlePoster(meta, null, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f).widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 6.dp)) {
                Text("TOP MATCH", color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, maxLines = 1)
                Words(
                    words.name, color = HarborColors.Ink, fontSize = if (wide) 30.sp else 22.sp, lineHeight = if (wide) 34.sp else 26.sp,
                    fontWeight = FontWeight.Medium, fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(kindAndYear(meta), color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    rating?.takeIf { it.isNotBlank() }?.let { ImdbBadge(it) }
                }
                if (!words.waiting) words.description?.takeIf { it.isNotBlank() }?.let {
                    Words(it, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** "Movie · 2026", leaving out what isn't known. */
@Composable
private fun kindAndYear(meta: Meta): String = listOfNotNull(
    when (searchKind(meta)) {
        SearchKind.Movies -> I18n.tr("Movie")
        SearchKind.Shows -> I18n.sense("Series", "one")
        SearchKind.Anime -> I18n.tr("Anime")
        else -> null
    },
    meta.releaseInfo?.trim()?.trimEnd('-', '–')?.takeIf { it.isNotEmpty() },
).joinToString(" · ")

/** A result's poster, with its year under the name (and what it is, where the results are mixed). */
@Composable
internal fun SearchPoster(meta: Meta, kindShown: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier) {
        PosterTile(meta, pulse = true, onClick = onClick)
        val line = if (kindShown) kindAndYear(meta) else meta.releaseInfo?.trim()?.trimEnd('-', '–').orEmpty()
        if (line.isNotEmpty()) Text(line, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The people a search found, on one row. */
@Composable
internal fun SearchPeople(people: List<Tmdb.PersonHit>, side: Dp, onOpen: (Tmdb.PersonHit) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchHeading("People")
        LazyRow(Modifier.bleed(side), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(people, key = { it.id }) { person -> PersonTile(person, Modifier.width(92.dp)) { onOpen(person) } }
        }
    }
}

@Composable
internal fun PersonTile(person: Tmdb.PersonHit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            person.photo, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp).clip(CircleShape).background(HarborColors.Elevated),
        )
        Words(person.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        // Kept as a line of its own even when empty, so every person in the row is as tall.
        Words(person.knownFor.orEmpty(), color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What you searched for before: a tap searches again, the cross forgets it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecentSearches(history: List<String>, onPick: (String) -> Unit, onForget: (String?) -> Unit) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SearchHeading("Recent searches") }
            // Its word ends where the page does; the room to tap goes past it.
            Text("Clear", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.offset(x = 10.dp).clip(CircleShape).clickable { onForget(null) }.padding(horizontal = 10.dp, vertical = 8.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { text ->
                Row(
                    Modifier.clip(CircleShape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, CircleShape)
                        .clickable { onPick(text) }.padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Words(text, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp).padding(vertical = 9.dp))
                    Icon(Icons.Rounded.Close, I18n.tr("Remove"), tint = HarborColors.InkSubtle, modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onForget(text) }.padding(9.dp))
                }
            }
        }
    }
}

/** No result at all, or no connection to ask with. */
@Composable
internal fun SearchNothing(query: String) {
    val offline = rememberOffline()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.padding(bottom = 8.dp).size(72.dp).background(HarborColors.Surface, CircleShape).border(1.dp, HarborColors.EdgeSoft, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(30.dp))
        }
        Text(if (offline) OFFLINE_TITLE else "No results", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(if (offline) OFFLINE_TEXT else "None of your addons found \"$query\".", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        if (!offline) Text("Check the spelling, or try fewer words.", color = HarborColors.InkSubtle, fontSize = 13.5.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
    }
}

/** The page's shape while the first results come: a card, then posters, gently pulsing. */
@Composable
internal fun SearchPlaceholder(columns: GridCells, padding: PaddingValues, wide: Boolean) {
    val pulse by rememberInfiniteTransition(label = "search").animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "search")
    LazyVerticalGrid(
        columns = columns, contentPadding = padding, userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxHeight().graphicsLayer { alpha = pulse },
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().height(if (wide) 262.dp else 196.dp).clip(CardShape).background(HarborColors.Elevated)) }
        items(12) { Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated)) }
    }
}
