// Mirrors PC src/views/manga/manga-hero.tsx, manga-continue.tsx, manga-browse.tsx,
// manga-browse/filters.tsx, manga-browse/manga-card.tsx, anilist-manga-rows.tsx,
// collapsible-section.tsx, manga-rail.tsx, manga-universes.tsx (UniversesCta),
// manga.tsx (Collections/Library CTAs), collection-badge.tsx, and private-reading-toggle.tsx.
package app.harbor.android.ui.manga

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.manga.AniListMangaLists
import app.harbor.android.data.manga.MANGA_UNIVERSES
import app.harbor.android.data.manga.MalMangaLists
import app.harbor.android.data.manga.MangaProgressEntry
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.MangaTitleStatus
import app.harbor.android.data.manga.MangaTrackerListItem
import app.harbor.android.data.manga.MangaTrackerListRail
import app.harbor.android.data.manga.badgeAssetForCollection
import app.harbor.android.data.manga.collectionsForTitle
import app.harbor.android.data.manga.languageFlag
import app.harbor.android.data.manga.languageName
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay

private val StarAmber = Color(0xFFFBBF24)

@Composable
fun MangaCoverImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    headers: Map<String, String>? = null,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    // A source's covers can be megabytes each, or gone: the book stands in until one is there.
    var shown by remember(url) { mutableStateOf(false) }
    Box(modifier.background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
        if (!shown) Icon(
            Icons.AutoMirrored.Rounded.MenuBook,
            contentDescription = null,
            tint = HarborColors.InkSubtle,
            modifier = Modifier.widthIn(max = 70.dp).fillMaxWidth(0.4f).aspectRatio(1f),
        )
        if (url.isNullOrBlank()) return@Box
        val request = remember(url, headers) {
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
                .apply { headers?.forEach { (k, v) -> addHeader(k, v) } }
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onSuccess = { shown = true },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Mirrors PC src/views/manga/collection-badge.tsx */
@Composable
fun MangaCollectionBadges(
    title: String,
    size: Dp = 28.dp,
    awardsOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val badges = remember(title, awardsOnly) {
        collectionsForTitle(title)
            .let { list -> if (awardsOnly) list.filter { it.award } else list }
            .mapNotNull { col -> badgeAssetForCollection(col.id)?.let { col to it } }
            .take(3)
    }
    if (badges.isEmpty()) return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        badges.forEach { (col, asset) ->
            AsyncImage(
                model = asset,
                contentDescription = col.badge,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size),
            )
        }
    }
}

/** Mirrors PC src/views/manga/manga-browse/manga-card.tsx */
@Composable
fun MangaPosterCard(
    manga: MangaSummary,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    showStar: Boolean = true,
    /** On a row that scrolls sideways: every card is as tall, so the row's height never changes. */
    inRow: Boolean = false,
) {
    val favorites by MangaState.favorites.collectAsState()
    val isFav = favorites.any { it.id == manga.id }

    Column(
        modifier = modifier
            // Square at the bottom: a round corner cut the first letter of the title's last line.
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            .clickable { onOpen(manga.id) },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
        ) {
            MangaCoverImage(
                url = manga.cover,
                contentDescription = manga.title,
                headers = manga.headers,
                modifier = Modifier.fillMaxSize(),
            )
            // Top-left star favorite toggle (mirrors PC manga-card.tsx)
            if (showStar) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Canvas.copy(alpha = 0.72f))
                        .clickable { MangaState.toggleFavorite(manga) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isFav) "Remove from favorites" else "Add to favorites",
                        tint = if (isFav) StarAmber else HarborColors.Ink,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            // Bottom-left award badges (mirrors PC manga-card.tsx awardsOnly)
            MangaCollectionBadges(
                title = manga.title,
                size = 26.dp,
                awardsOnly = true,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
            // Bottom-right chapter count badge (mirrors PC manga-card.tsx)
            manga.lastChapter?.takeIf { it.isNotBlank() }?.let { ch ->
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(HarborColors.Canvas.copy(alpha = 0.88f))
                        .border(1.dp, HarborColors.EdgeSoft.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("Ch $ch", color = HarborColors.Ink, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        val name: @Composable (Int) -> Unit = { lines ->
            NameText(
                text = manga.title, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                minLines = lines, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp,
            )
        }
        val year: @Composable () -> Unit = { Text(manga.year?.toString().orEmpty(), color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1) }
        if (inRow) app.harbor.android.ui.TitleAndLine(gap = 0.dp, title = name, line = year)
        else {
            name(1)
            if (manga.year != null) year()
        }
    }
}

/**
 * Mirrors PC src/views/manga/manga-hero.tsx and pc-manga-hero.webp:
 * FEATURED MANGA accent label with book icon, big title, white "Read Now" pill + Star button,
 * centered/right cover art with award badge, monochrome /mangahero.png collage backdrop on right,
 * left/right navigation arrows, and bottom-left pill pagination dots.
 */
@Composable
fun MangaHeroBanner(
    featured: List<MangaSummary>,
    onOpen: (String) -> Unit,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val heroRoomy = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 1000
    if (featured.isEmpty()) return
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(featured.size) {
        if (index >= featured.size) index = 0
        while (featured.size > 1) {
            delay(9000)
            index = (index + 1) % featured.size
        }
    }
    val item = featured[index.coerceIn(0, featured.lastIndex)]
    val favorites by MangaState.favorites.collectAsState()
    val isFav = favorites.any { it.id == item.id }

    val metaLine = remember(item) {
        listOfNotNull(
            item.year?.toString(),
            item.status?.replaceFirstChar { it.uppercase() },
            item.lastChapter?.takeIf { it.isNotBlank() }?.let { "$it chapters" },
        ).joinToString(" · ")
    }

    Box(
        modifier
            .fillMaxWidth()
            // An upright tablet has the search bar over the top right: the cover starts below it.
            .height(if (!wide) 290.dp else if (heroRoomy) 380.dp else 440.dp)
            .clip(RoundedCornerShape(if (wide) 0.dp else 20.dp))
            .background(HarborColors.Canvas),
    ) {
        // PC public/mangahero.png greyscale manga collage backdrop
        AsyncImage(
            model = "file:///android_asset/mangahero.webp",
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = 0.42f)))
        // Left-to-right fade so text sits on Canvas and collage shines on the right
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to HarborColors.Canvas,
                        0.08f to HarborColors.Canvas.copy(alpha = 0.96f),
                        0.55f to HarborColors.Canvas.copy(alpha = 0.50f),
                        1.0f to HarborColors.Canvas.copy(alpha = 0.14f),
                    ),
                ),
        )
        // Bottom fade into Canvas
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.55f to HarborColors.Canvas.copy(alpha = 0.35f),
                        1.0f to HarborColors.Canvas,
                    ),
                ),
        )

        // Foreground content
        Row(
            Modifier
                .fillMaxSize()
                .padding(
                    start = if (wide) 52.dp else 18.dp,
                    end = if (wide) 52.dp else 18.dp,
                    top = if (!wide) 18.dp else if (heroRoomy) 54.dp else 114.dp,
                    bottom = if (wide) 40.dp else 32.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 36.dp else 16.dp),
        ) {
            // Left info column
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = HarborColors.Accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "FEATURED MANGA",
                        color = HarborColors.Accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp,
                    )
                }
                NameText(
                    item.title,
                    color = HarborColors.Ink,
                    // 38sp only fits when the text column is landscape-wide; in tablet portrait it split
                    // words mid-way ("Otherworld / ly"), so step down there.
                    fontSize = if (wide && heroRoomy) 38.sp else if (wide) 30.sp else 23.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = if (wide && heroRoomy) 42.sp else if (wide) 34.sp else 27.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                item.author?.takeIf { it.isNotBlank() }?.let { author ->
                    Text(author, color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                if (metaLine.isNotEmpty()) {
                    Text(metaLine, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1)
                }
                item.description?.takeIf { it.isNotBlank() && wide }?.let { desc ->
                    Text(
                        desc,
                        color = HarborColors.InkMuted,
                        fontSize = 13.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 19.sp,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(50))
                            .background(HarborColors.Ink)
                            .clickable { onOpen(item.id) }
                            .padding(horizontal = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                        Text("Read Now", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (isFav) HarborColors.Ink.copy(alpha = 0.15f) else HarborColors.Canvas.copy(alpha = 0.78f))
                            .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                            .clickable { MangaState.toggleFavorite(item) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isFav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = if (isFav) "Remove from favorites" else "Add to favorites",
                            tint = if (isFav) HarborColors.Accent else HarborColors.Ink,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Center/right cover art with bottom-right award badge
            Box(
                Modifier
                    .clickable { onOpen(item.id) }
                    .padding(end = if (wide) 80.dp else 0.dp),
            ) {
                MangaCoverImage(
                    url = item.cover,
                    contentDescription = item.title,
                    headers = item.headers,
                    modifier = Modifier
                        .width(if (wide) 190.dp else 112.dp)
                        .aspectRatio(2f / 3f)
                        .shadow(20.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)),
                )
                MangaCollectionBadges(
                    title = item.title,
                    size = if (wide) 58.dp else 36.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 10.dp, y = 10.dp),
                )
            }
        }

        // Left / right arrows + pagination pill dots
        if (featured.size > 1) {
            // On a phone the side arrows sat on the title's text ("<ngoing"): there they go together
            // at the bottom right, by the dots. A tablet keeps them at the sides, clear of its wider margin.
            val prev: @Composable (Modifier) -> Unit = { m ->
                Box(m.size(40.dp).clip(CircleShape).clickable { index = (index - 1 + featured.size) % featured.size }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = HarborColors.Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                }
            }
            val next: @Composable (Modifier) -> Unit = { m ->
                Box(m.size(40.dp).clip(CircleShape).clickable { index = (index + 1) % featured.size }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", tint = HarborColors.Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                }
            }
            if (wide) {
                prev(Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
                next(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
            } else Row(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 2.dp)) {
                prev(Modifier)
                next(Modifier)
            }
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (wide) 52.dp else 18.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                featured.indices.forEach { i ->
                    val active = i == index
                    Box(
                        Modifier
                            .width(if (active) 30.dp else 14.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (active) HarborColors.Accent else HarborColors.InkSubtle.copy(alpha = 0.4f))
                            .clickable { index = i },
                    )
                }
            }
        }
    }
}

/**
 * Mirrors PC src/views/manga.tsx (Collections, UniversesCta, LibraryCta) and pc-manga-hero.webp:
 * Three cards in a row (Collections -> Universes -> Library) with fanned cover art / universe art / chevron.
 */
@Composable
fun MangaQuickCtas(
    featured: List<MangaSummary>,
    wide: Boolean,
    onOpenCollections: () -> Unit,
    onOpenUniverses: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val favorites by MangaState.favorites.collectAsState()
    val lists by MangaState.lists.collectAsState()
    val libraryCovers = remember(favorites, lists) {
        val fav = favorites.sortedByDescending { it.addedAt }.mapNotNull { it.cover }
        val listed = lists.flatMap { it.items }.mapNotNull { it.cover }
        (fav + listed).distinct().take(3)
    }
    val collectionCovers = remember(featured) {
        featured.mapNotNull { it.cover }.take(3)
    }

    // PC lays the three CTAs out in one row only when each card has room for its subtitle; at
    // tablet-portrait widths the row truncated to "Coll / Univ / Libra", so stack them there.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    if (wide && maxWidth >= 820.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CollectionsCtaCard(collectionCovers, Modifier.weight(1f), onOpenCollections)
            UniversesCtaCard(Modifier.weight(1f), onOpenUniverses)
            LibraryCtaCard(libraryCovers, Modifier.weight(1f), onOpenLibrary)
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CollectionsCtaCard(collectionCovers, Modifier.fillMaxWidth(), onOpenCollections)
            UniversesCtaCard(Modifier.fillMaxWidth(), onOpenUniverses)
            LibraryCtaCard(libraryCovers, Modifier.fillMaxWidth(), onOpenLibrary)
        }
    }
    }
}

@Composable
private fun FannedMiniCovers(covers: List<String>) {
    Box(Modifier.width(56.dp).height(44.dp), contentAlignment = Alignment.Center) {
        val c1 = covers.getOrNull(1)
        val c2 = covers.getOrNull(2)
        val c0 = covers.getOrNull(0)
        Box(
            Modifier
                .width(26.dp)
                .height(38.dp)
                .offset(x = (-10).dp)
                .graphicsLayer { rotationZ = -18f }
                .clip(RoundedCornerShape(5.dp))
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp)),
        ) {
            if (c1 != null) AsyncImage(c1, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .width(26.dp)
                .height(38.dp)
                .offset(x = 10.dp)
                .graphicsLayer { rotationZ = 18f }
                .clip(RoundedCornerShape(5.dp))
                .background(HarborColors.Raised)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp)),
        ) {
            if (c2 != null) AsyncImage(c2, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .width(26.dp)
                .height(38.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Brush.linearGradient(listOf(HarborColors.Accent, HarborColors.Accent.copy(alpha = 0.6f))))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(5.dp)),
        ) {
            if (c0 != null) AsyncImage(c0, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun CollectionsCtaCard(covers: List<String>, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 80.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FannedMiniCovers(covers)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Collections", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                "Most popular, critically acclaimed, award winners and more",
                color = HarborColors.InkMuted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun UniversesCtaCard(modifier: Modifier, onClick: () -> Unit) {
    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(7000)
            idx = (idx + 1) % MANGA_UNIVERSES.size
        }
    }
    val universe = MANGA_UNIVERSES[idx]
    Box(
        modifier
            .heightIn(min = 80.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        // Right-side universe banner fading smoothly into card background (mirrors PC UniversesCta)
        Box(Modifier.matchParentSize()) {
            AsyncImage(
                model = universe.backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.58f)
                    .fillMaxHeight(),
            )
        }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        // Solid up to where the picture starts (42 %), so its edge never shows.
        val fade = listOf(
            0.0f to HarborColors.Surface,
            0.43f to HarborColors.Surface,
            0.72f to HarborColors.Surface.copy(alpha = 0.62f),
            1.0f to HarborColors.Surface.copy(alpha = 0.2f),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.horizontalGradient(*(if (rtl) fade.map { (1f - it.first) to it.second }.reversed() else fade).toTypedArray())),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = universe.backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Universes", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    "One Piece, Naruto and more worlds",
                    color = HarborColors.InkMuted,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.Ink, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun LibraryCtaCard(covers: List<String>, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 80.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (covers.isNotEmpty()) {
            FannedMiniCovers(covers)
        } else {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Layers, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Library", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                "Your favorites and manga lists",
                color = HarborColors.InkMuted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(22.dp))
    }
}

/** Mirrors PC src/views/manga/collapsible-section.tsx */
@Composable
fun MangaCollapsibleSection(
    title: String,
    leading: (@Composable () -> Unit)? = null,
    trailing: String? = null,
    initiallyOpen: Boolean = true,
    content: @Composable () -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    val chevronRot by animateFloatAsState(if (open) 0f else -90f, tween(220), label = "section-chevron")

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { open = !open }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (open) "Collapse" else "Expand",
                tint = HarborColors.InkSubtle,
                modifier = Modifier.size(18.dp).rotate(chevronRot),
            )
            if (leading != null) leading()
            Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (!trailing.isNullOrBlank()) {
                Text(trailing, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1)
            }
        }
        if (open) {
            content()
        }
    }
}

/**
 * Mirrors PC src/views/manga/anilist-manga-rows.tsx & pc-manga-anilist-popular.webp:
 * Collapsible "Your AniList" (and optionally "Your MyAnimeList") row with logo,
 * active status · count, orange-active status chips with counts, and horizontal poster row.
 */
@Composable
fun TrackerMangaListsSection(
    anilistAuth: TrackerAuth?,
    malAuth: TrackerAuth?,
    onOpenByTitle: (MangaSummary) -> Unit,
) {
    if (anilistAuth?.accessToken != null) {
        var rails by remember(anilistAuth.accountIdentity) {
            mutableStateOf(AniListMangaLists.cached(anilistAuth).orEmpty())
        }
        LaunchedEffect(anilistAuth.accountIdentity) {
            rails = AniListMangaLists.fetchRails(anilistAuth)
        }
        if (rails.isNotEmpty()) {
            TrackerMangaRailBlock(
                sectionTitle = "Your AniList",
                leading = {
                    AsyncImage(
                        model = "file:///android_asset/anilist.png",
                        contentDescription = "AniList",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)),
                    )
                },
                rails = rails,
                prefix = "anilist",
                onOpenByTitle = onOpenByTitle,
            )
        }
    }

    if (malAuth?.accessToken != null) {
        var malRails by remember(malAuth.accountIdentity) {
            mutableStateOf(MalMangaLists.cached(malAuth).orEmpty())
        }
        LaunchedEffect(malAuth.accountIdentity) {
            malRails = MalMangaLists.fetchRails(malAuth)
        }
        if (malRails.isNotEmpty()) {
            TrackerMangaRailBlock(
                sectionTitle = "Your MyAnimeList",
                leading = {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.score_mal),
                        contentDescription = "MyAnimeList",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(20.dp),
                    )
                },
                rails = malRails,
                prefix = "mal",
                onOpenByTitle = onOpenByTitle,
            )
        }
    }
}

@Composable
private fun TrackerMangaRailBlock(
    sectionTitle: String,
    leading: @Composable () -> Unit,
    rails: List<MangaTrackerListRail>,
    prefix: String,
    onOpenByTitle: (MangaSummary) -> Unit,
) {
    var activeIdx by rememberSaveable(sectionTitle) { mutableIntStateOf(0) }
    val idx = activeIdx.coerceIn(0, rails.lastIndex)
    val current = rails[idx]

    MangaCollapsibleSection(
        title = sectionTitle,
        leading = leading,
        trailing = "${current.title} · ${current.items.size}",
    ) {
        if (rails.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rails.forEachIndexed { i, rail ->
                    val selected = i == idx
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) HarborColors.Accent else HarborColors.Elevated.copy(alpha = 0.42f))
                            .then(
                                if (!selected) Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                                else Modifier,
                            )
                            .clickable { activeIdx = i }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            rail.title,
                            color = if (selected) HarborColors.Canvas else HarborColors.InkMuted,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            rail.items.size.toString(),
                            color = if (selected) HarborColors.Canvas.copy(alpha = 0.78f) else HarborColors.InkSubtle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(current.items, key = { "$prefix:${it.mediaId}" }) { item: MangaTrackerListItem ->
                val summary = remember(item) { item.toSummary(prefix) }
                MangaPosterCard(
                    manga = summary,
                    onOpen = { onOpenByTitle(summary) },
                    modifier = Modifier.width(134.dp),
                    showStar = false,
                    inRow = true,
                )
            }
        }
    }
}

/** Mirrors PC src/views/manga.tsx Popular Manga MangaRail & pc-manga-anilist-popular.webp */
@Composable
fun PopularMangaSection(
    items: List<MangaSummary>,
    onOpen: (String) -> Unit,
) {
    if (items.isEmpty()) return
    MangaCollapsibleSection(
        title = "Popular Manga",
        trailing = "Most read right now",
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.take(20), key = { "pop:${it.id}" }) { manga ->
                MangaPosterCard(
                    manga = manga,
                    onOpen = onOpen,
                    modifier = Modifier.width(134.dp),
                    showStar = false,
                    inRow = true,
                )
            }
        }
    }
}

@Composable
fun MangaContinueRail(
    entries: List<MangaProgressEntry>,
    onResume: (MangaProgressEntry) -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val visible = remember(entries) {
        entries.filter { it.titleStatus != MangaTitleStatus.COMPLETED && it.chapterId.isNotBlank() }.take(20)
    }
    if (visible.isEmpty()) return
    MangaCollapsibleSection(title = "Continue Reading") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(visible, key = { it.id }) { entry ->
                val isCaughtUp = entry.titleStatus == MangaTitleStatus.CAUGHT_UP
                val showProgressBar = !entry.upNext && !entry.completed && !isCaughtUp
                Column(
                    Modifier
                        .width(142.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                        .clickable { onResume(entry) },
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                        MangaCoverImage(entry.cover, entry.title, Modifier.fillMaxSize())
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                                .padding(8.dp),
                        ) {
                            Text(
                                entry.chapterLabel,
                                color = HarborColors.Ink,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showProgressBar) {
                            val pct = if (entry.totalPages > 0) (entry.page.toFloat() / entry.totalPages).coerceIn(0f, 1f) else 0f
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(Color(0x55FFFFFF)),
                            ) {
                                Box(Modifier.fillMaxWidth(pct).height(3.dp).background(HarborColors.Accent))
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDetail(entry.id) }
                            .padding(8.dp),
                    ) {
                        NameText(entry.title, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        when {
                            isCaughtUp || entry.completed -> Text(
                                if (isCaughtUp) "Caught up" else "Chapter read",
                                color = HarborColors.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            entry.upNext -> Text(
                                "${entry.chapterLabel} · Up Next",
                                color = HarborColors.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            else -> Text(
                                app.harbor.android.data.manga.mangaPageLabel(entry.page, entry.totalPages),
                                color = HarborColors.InkSubtle,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Mirrors PC src/views/manga/manga-browse.tsx, manga-browse/filters.tsx, and pc-manga-browse.webp:
 * - Header: "Browse manga" + right-aligned "Downloads" pill button
 * - Controls row: rounded search field, "All Sources" dropdown, "All Extensions" dropdown,
 *   optional language dropdown, private reading toggle, far-right gear (Settings) button
 * - Popular and Latest on the left, Filter on the right, as Mihon
 */
@Composable
fun MangaBrowseHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    activeSourceId: String,
    onSelectSource: (String) -> Unit,
    extensionFilterId: String,
    onSelectExtension: (String) -> Unit,
    /** "popular" or "latest"; while [filtering], neither. */
    listing: String,
    onListing: (String) -> Unit,
    hasLatest: Boolean,
    filtering: Boolean,
    onFilter: () -> Unit,
    onManageSources: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val sourcesRevision by MangaSources.revision.collectAsState()
    val sources = remember(sourcesRevision) { MangaSources.listSources() }
    val langFilter by MangaSources.langFilter.collectAsState()
    val prefs by MangaState.prefs.collectAsState()
    val downloads by MangaState.downloads.collectAsState()

    var sourceMenu by remember { mutableStateOf(false) }
    var extMenu by remember { mutableStateOf(false) }
    var langMenu by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Section header: "Browse manga" + "Downloads" button on right (pc-manga-browse.webp)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Browse manga",
                color = HarborColors.Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            // A phone's controls row has no room for the gear at its end (it fell off the screen):
            // Extensions sits here, beside Downloads (a tablet has room for the gear, so not there).
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 500) Row(
                Modifier
                    .padding(end = 8.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Elevated.copy(alpha = 0.42f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable(onClick = onManageSources)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Extension, "Extensions", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
            }
            Row(
                Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Elevated.copy(alpha = 0.42f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenDownloads)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Download, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                Text(
                    if (downloads.isNotEmpty()) "Downloads (${downloads.size})" else "Downloads",
                    color = HarborColors.InkMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Search input (pc-manga-browse.webp). On narrow layouts (tablet portrait, phones) PC's
        // flex row wraps, so the search gets a full-width row of its own instead of being crushed.
        val searchBox: @Composable (Modifier) -> Unit = { boxModifier ->
            Row(
                boxModifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(HarborColors.Elevated.copy(alpha = 0.42f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text("Search manga...", color = HarborColors.InkSubtle, fontSize = 13.5.sp, maxLines = 1)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(HarborColors.Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Clear",
                        tint = HarborColors.InkMuted,
                        modifier = Modifier.size(16.dp).clickable { onQueryChange("") },
                    )
                }
            }
        }
        val tools: @Composable () -> Unit = {
            // Language dropdown (compact)
            Box {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if ("all" !in langFilter) HarborColors.Accent.copy(alpha = 0.18f) else HarborColors.Elevated.copy(alpha = 0.42f))
                        .border(1.dp, if ("all" !in langFilter) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                        .clickable { langMenu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Language,
                        contentDescription = "Language filter",
                        tint = if ("all" !in langFilter) HarborColors.Accent else HarborColors.InkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(
                    expanded = langMenu,
                    onDismissRequest = { langMenu = false },
                    containerColor = HarborColors.Raised,
                ) {
                    listOf("all", "en", "ja", "es", "fr", "de", "pt-br", "id", "ar", "ru", "ko", "zh").forEach { code ->
                        val selected = code in langFilter
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${if (selected) "✓ " else ""}${languageFlag(code)} ${languageName(code)}",
                                    color = if (selected) HarborColors.Accent else HarborColors.Ink,
                                )
                            },
                            onClick = {
                                if (code == "all") MangaSources.setLangFilter(setOf("all"))
                                else {
                                    val next = (langFilter - "all").toMutableSet()
                                    if (!next.add(code)) next.remove(code)
                                    MangaSources.setLangFilter(next.ifEmpty { setOf("all") })
                                }
                            },
                        )
                    }
                }
            }

            // Private reading toggle
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (prefs.privateReading) HarborColors.Accent.copy(alpha = 0.22f) else HarborColors.Elevated.copy(alpha = 0.42f))
                    .border(1.dp, if (prefs.privateReading) HarborColors.Accent else HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable { MangaState.setPrivateReading(!prefs.privateReading) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.VisibilityOff,
                    contentDescription = "Private reading",
                    tint = if (prefs.privateReading) HarborColors.Accent else HarborColors.InkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }

            // Gear / Manage Sources button on the far right (mirrors PC ManageServersButton); a phone has Extensions above.
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 500) Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(HarborColors.Elevated.copy(alpha = 0.42f))
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
                    .clickable(onClick = onManageSources),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = "Manage sources", tint = HarborColors.Ink, modifier = Modifier.size(19.dp))
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrowControls = maxWidth < 760.dp
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Narrow: the small buttons stand beside the search and the two menus halve the row below, so a
        // long source name can't squash anything.
        if (narrowControls) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            searchBox(Modifier.weight(1f))
            tools()
        }
        // Controls row: Search + All Sources + All Extensions + Lang + Private + Gear (pc-manga-browse.webp)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!narrowControls) searchBox(Modifier.weight(1f).widthIn(min = 140.dp, max = 320.dp))

            // All Sources dropdown
            Box(if (narrowControls) Modifier.weight(1f) else Modifier.widthIn(max = 220.dp)) {
                val activeName = if (activeSourceId == MangaSources.ALL_SOURCE_ID) "All Sources"
                else sources.firstOrNull { it.id == activeSourceId }?.name ?: "All Sources"
                BrowseDropdownTrigger(
                    fill = narrowControls,
                    icon = Icons.Rounded.Public,
                    label = activeName,
                    source = sources.firstOrNull { it.id == activeSourceId },
                    onClick = { sourceMenu = true },
                )
                DropdownMenu(
                    expanded = sourceMenu,
                    onDismissRequest = { sourceMenu = false },
                    containerColor = HarborColors.Raised,
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("All Sources", color = HarborColors.Ink, modifier = Modifier.weight(1f))
                                if (activeSourceId == MangaSources.ALL_SOURCE_ID) {
                                    Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                }
                            }
                        },
                        onClick = { onSelectSource(MangaSources.ALL_SOURCE_ID); sourceMenu = false },
                    )
                    sources.forEach { s ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SourcePicture(s, 26.dp)
                                    NameText(s.name, color = HarborColors.Ink, modifier = Modifier.weight(1f, fill = false))
                                    LanguageMark(s.lang, 21.dp)
                                    if (s.id == activeSourceId) {
                                        Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                    }
                                }
                            },
                            onClick = { onSelectSource(s.id); sourceMenu = false },
                        )
                    }
                }
            }

            // All Extensions dropdown (mirrors PC TagDropdown)
            Box(if (narrowControls) Modifier.weight(1f) else Modifier.widthIn(max = 220.dp)) {
                val extLabel = if (extensionFilterId.isEmpty()) "All Extensions"
                else sources.firstOrNull { it.id == extensionFilterId }?.name ?: "All Extensions"
                BrowseDropdownTrigger(
                    fill = narrowControls,
                    icon = Icons.Rounded.Layers,
                    label = extLabel,
                    source = sources.firstOrNull { it.id == extensionFilterId },
                    onClick = { extMenu = true },
                )
                DropdownMenu(
                    expanded = extMenu,
                    onDismissRequest = { extMenu = false },
                    containerColor = HarborColors.Raised,
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Star, null, tint = StarAmber, modifier = Modifier.size(15.dp))
                                Text("Library", color = HarborColors.Ink)
                            }
                        },
                        onClick = { extMenu = false; onOpenLibrary() },
                    )
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("All Extensions", color = HarborColors.Ink, modifier = Modifier.weight(1f))
                                if (extensionFilterId.isEmpty()) {
                                    Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                }
                            }
                        },
                        onClick = { onSelectExtension(""); extMenu = false },
                    )
                    sources.forEach { s ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SourcePicture(s, 26.dp)
                                    NameText(s.name, color = HarborColors.Ink, modifier = Modifier.weight(1f))
                                    if (s.id == extensionFilterId) {
                                        Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                                    }
                                }
                            },
                            onClick = { onSelectExtension(s.id); extMenu = false },
                        )
                    }
                }
            }
            if (!narrowControls) tools()
        }
        }
        }

        // As Mihon has it (the user's pick): what the source lists on the left, its filters on the right.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterPill("Popular", active = listing == "popular" && !filtering, icon = Icons.Rounded.Favorite) { onListing("popular") }
            if (hasLatest) FilterPill("Latest", active = listing == "latest" && !filtering, icon = Icons.Rounded.NewReleases) { onListing("latest") }
            Spacer(Modifier.weight(1f))
            FilterPill("Filter", active = filtering, icon = Icons.Rounded.FilterList, onClick = onFilter)
        }
    }
}

/** A source's own picture: its installed extension's icon, else the one its store or site gives. */
@Composable
private fun SourcePicture(source: app.harbor.android.data.manga.MangaSource, size: androidx.compose.ui.unit.Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val picture: Any? = remember(source.id) {
        app.harbor.android.data.manga.tachiyomi.TachiyomiLoader.providers.value.filterIsInstance<app.harbor.android.data.manga.tachiyomi.TachiyomiMangaProvider>().firstOrNull { it.id == source.id }
            ?.let { p -> runCatching { context.packageManager.getApplicationIcon(p.extension.pkgName) }.getOrNull() }
            ?: source.iconUrl?.takeIf { it.isNotBlank() }
    }
    var failed by remember(source.id) { mutableStateOf(false) }
    if (picture != null && !failed) AsyncImage(picture, null, contentScale = ContentScale.Crop, onError = { failed = true }, modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4)))
    else Box(Modifier.size(size), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Extension, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(size * 0.7f)) }
}

@Composable
private fun BrowseDropdownTrigger(
    icon: ImageVector,
    label: String,
    source: app.harbor.android.data.manga.MangaSource? = null,
    fill: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        (if (fill) Modifier.fillMaxWidth() else Modifier)
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (source != null) SourcePicture(source, 22.dp) else Icon(icon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
        Text(label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = fill))
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
    }
}

/**
 * One bar of equal tabs with the chosen one filled in, for the Sources & Extensions pages (the user's
 * pick): each tab has its name and, if given, a short line under it as PC's contents rail does.
 * On TV the tab the remote is on turns white, as Big Picture's rows do, so it can't be taken for the
 * open one, and coming to the bar lands on the open one.
 */
@Composable
fun SegmentedTabs(tabs: List<Pair<String, String?>>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val outer = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val inner = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    val tv = app.harbor.android.perf.Perf.isTv
    val open = remember { androidx.compose.ui.focus.FocusRequester() }
    var inside by remember { mutableStateOf(false) }
    // After the move, not during it: focus asked for mid-change left the last tab looking focused.
    androidx.compose.runtime.LaunchedEffect(inside) { if (inside) runCatching { open.requestFocus() } }
    Row(
        modifier.then(if (tv) Modifier.onFocusChanged { inside = it.hasFocus } else Modifier)
            .fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).clip(outer)
            .background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, outer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEachIndexed { i, (label, sub) ->
            val on = i == selected
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val focused = source.collectIsFocusedAsState().value && tv
            Column(
                Modifier.weight(1f).fillMaxHeight().defaultMinSize(minHeight = 44.dp)
                    .then(if (tv && on) Modifier.focusRequester(open) else Modifier).clip(inner)
                    .background(if (focused) HarborColors.Ink else if (on) HarborColors.Elevated else androidx.compose.ui.graphics.Color.Transparent)
                    .then(if (on && !focused) Modifier.border(1.dp, HarborColors.EdgeSoft, inner) else Modifier)
                    .then(
                        if (tv) Modifier.selectable(on, source, null, role = androidx.compose.ui.semantics.Role.Tab, onClick = { onSelect(i) })
                        else Modifier.tabSelectable(on) { onSelect(i) },
                    )
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    label, color = if (focused) HarborColors.Canvas else if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 16.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                sub?.let {
                    Text(
                        it, color = if (focused) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

private fun Modifier.tabSelectable(on: Boolean, onClick: () -> Unit) =
    selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)

@Composable
fun FilterPill(
    label: String,
    active: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(50))
            .background(if (active) HarborColors.Ink else HarborColors.Elevated.copy(alpha = 0.42f))
            .border(1.dp, if (active) HarborColors.Ink else HarborColors.EdgeSoft.copy(alpha = 0.65f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (active) HarborColors.Canvas else HarborColors.InkMuted, modifier = Modifier.size(14.dp))
        }
        Text(
            label,
            color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun PrivateReadingBanner() {
    val prefs by MangaState.prefs.collectAsState()
    AnimatedVisibility(visible = prefs.privateReading) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(HarborColors.Accent.copy(alpha = 0.14f))
                .border(1.dp, HarborColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.VisibilityOff, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
            Text("Private reading is on — history and tracker sync are paused.", color = HarborColors.Ink, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            Text(
                "Turn off",
                color = HarborColors.Accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { MangaState.setPrivateReading(false) },
            )
        }
    }
}

@Composable
fun MangaEmptySourcesCard(onManageSources: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Extension, null, tint = HarborColors.Accent, modifier = Modifier.size(36.dp))
        Text("Add a manga source to start reading", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Install Tachiyomi/Mihon extensions, Harbor plugins, Mangayomi JS sources, custom HTML scrapers, or local CBZ folders.",
            color = HarborColors.InkMuted,
            fontSize = 13.5.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(HarborColors.Accent)
                .clickable(onClick = onManageSources)
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Manage Sources & Extensions", color = Color(0xFF1A1206), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = Color(0xFF1A1206), modifier = Modifier.size(16.dp))
        }
    }
}
