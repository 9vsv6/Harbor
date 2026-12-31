package app.harbor.android.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.data.CastMember
import app.harbor.android.data.Meta
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.ImdbBadge
import coil.compose.AsyncImage

/** A Big Picture row: its focused cell keeps to the gutter as the row moves. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GutterRow(content: @Composable () -> Unit) {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { TvInsets.Gutter.toPx() }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides remember(px) { startAligned(px) },
        content = content,
    )
}

// Harbor PC's Big Picture title page (bp-detail.tsx, detail/bp-detail-hero.tsx, detail/bp-crew-row.tsx,
// bp-cast-row.tsx), for DetailScreen on a television.

private val ContentText = TextStyle(textDirection = TextDirection.Content)

@Composable
internal fun TvHeroFocusRoot(
    listState: androidx.compose.foundation.lazy.LazyListState,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Leaving the hero cancels its scroll; LOW snaps without animation jobs.
    LaunchedEffect(focused, listState) {
        if (!focused || (listState.firstVisibleItemIndex == 0 &&
            listState.firstVisibleItemScrollOffset == 0)) return@LaunchedEffect
        if (app.harbor.android.perf.Perf.motion) listState.animateScrollToItem(0)
        else listState.scrollToItem(0)
    }
    Box(Modifier.onFocusChanged { focused = it.hasFocus }) { content() }
}

/**
 * The title page's hero: the logo (or the name), the tagline in italics, the scores and facts, the
 * action row and three lines of the story, at the gutter and anchored to the bottom of a tall band.
 * Its awards stand in the other corner.
 */
@Composable
fun TvDetailHero(
    meta: Meta,
    logo: String?,
    tagline: String?,
    scores: List<Pair<String, String>>,
    facts: List<String>,
    overview: String?,
    holdText: Boolean,
    height: Dp,
    awards: List<app.harbor.android.data.AwardEntry> = emptyList(),
    /** Without a TMDB key the page says what one would add. */
    keyNote: Boolean = false,
    actions: @Composable (TvReadMore?) -> Unit,
) {
    var open by remember(meta.id) { mutableStateOf(false) }
    var cut by remember(meta.id, overview) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().heightIn(min = height)) {
        TvAwardsCorner(awards, Modifier.align(Alignment.BottomEnd).padding(end = u(30f), bottom = u(30f)).widthIn(max = u(320f)))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = TvInsets.Gutter)) {
            var badLogo by remember(logo) { mutableStateOf(false) }
            if (holdText) Spacer(Modifier.height(u(90f)))
            else if (logo != null && !badLogo) {
                val tone = app.harbor.android.ui.rememberToneLogo(logo)
                AsyncImage(
                    tone.request, meta.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter,
                    onSuccess = tone.onSuccess, onError = { badLogo = true },
                    modifier = Modifier.heightIn(max = u(90f)).widthIn(max = u(240f)),
                )
            } else {
                NameText(
                    meta.name, color = HarborColors.Ink, fontSize = s(37f), lineHeight = s(39.5f), letterSpacing = (-0.6).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = u(557f)),
                )
            }
            tagline?.takeIf { it.isNotBlank() && !holdText }?.let {
                Text(
                    it, color = HarborColors.InkMuted, fontSize = s(10f), lineHeight = s(13.8f), fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
                    style = ContentText, maxLines = 2, modifier = Modifier.padding(top = u(9f)).widthIn(max = u(307f)),
                )
            }
            Row(
                Modifier.padding(top = u(9.7f)),
                horizontalArrangement = Arrangement.spacedBy(u(12f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                scores.forEach { (source, value) ->
                    if (source == "IMDb") ImdbBadge(value)
                    else Text("$source $value", color = HarborColors.Ink, fontSize = s(10f), fontWeight = FontWeight.Bold, maxLines = 1)
                }
                facts.forEach { Text(it, color = HarborColors.InkSubtle, fontSize = s(10f), fontWeight = FontWeight.SemiBold, style = ContentText, maxLines = 1) }
            }
            Spacer(Modifier.height(u(7.5f)))
            actions(if (cut || open) TvReadMore(open) { open = !open } else null)
            overview?.takeIf { it.isNotBlank() && !holdText }?.let {
                Text(
                    it, color = HarborColors.InkSubtle, fontSize = s(10f), lineHeight = s(16.2f), maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layout -> if (!open) cut = layout.hasVisualOverflow },
                    style = ContentText, modifier = Modifier.padding(top = u(9f)).widthIn(max = u(441f)),
                )
            }
            if (keyNote) Text("Add a TMDB key in Settings to see the cast, crew, and details.", color = HarborColors.InkSubtle, fontSize = s(8.9f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = u(8f)))
            Spacer(Modifier.height(u(12f)))
        }
    }
}

/** A section title at the gutter (BP_DETAIL_HEADING). */
@Composable
fun TvSectionTitle(text: String) {
    Text(
        text, color = HarborColors.Ink, fontSize = s(13f), fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp,
        modifier = Modifier.padding(horizontal = TvInsets.Gutter),
    )
}

/** Big Picture's crew row: one cell per person, the job in small capitals over the name. */
@Composable
fun TvCrewRow(cells: List<Pair<String, String>>) {
    val credits = remember(cells) {
        cells.flatMap { (label, names) ->
            val people = names.split(", ").filter { it.isNotBlank() }
            // One cell per person, so each one's job is singular ("Directors" read twice before).
            val one = if (people.size > 1 && label.endsWith("s") && !label.contains(' ')) label.dropLast(1) else label
            people.map { one to it }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle("Crew")
        GutterRow { LazyRow(contentPadding = PaddingValues(horizontal = TvInsets.Gutter - u(10f), vertical = u(4f))) {
            itemsIndexed(credits) { _, (label, name) ->
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                Column(
                    Modifier.width(u(122f)).clip(RoundedCornerShape(u(4f)))
                        .background(if (focused) HarborColors.Ink.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(interactionSource = source, indication = null) {}
                        .padding(horizontal = u(10f), vertical = u(6f)),
                    verticalArrangement = Arrangement.spacedBy(u(2f)),
                ) {
                    Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1)
                    NameText(name, color = HarborColors.Ink, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 2, style = ContentText)
                }
            }
        } }
    }
}

/** Big Picture's cast row: a portrait, the name, and the part they play. */
@Composable
fun TvCastRow(cast: List<CastMember>) {
    val shown = remember(cast) { cast.take(24) }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle("Cast")
        GutterRow { LazyRow(
            contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)),
            horizontalArrangement = Arrangement.spacedBy(u(10f)),
        ) {
            items(shown) { person ->
                val openPage = app.harbor.android.ui.LocalOpenPage.current
                TvTileBox(u(96f), 96f / 190f, u(4f), null, onFocused = {}, onClick = { openPage(app.harbor.android.ui.PeopleRoutes.person(person.id, person.name)) }) { _ ->
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(app.harbor.android.ui.HarborColors.Elevated), contentAlignment = Alignment.Center) {
                            if (person.photo != null) AsyncImage(person.photo, person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Icon(Icons.Rounded.Person, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(16f)))
                        }
                        Column(Modifier.padding(u(6f)), verticalArrangement = Arrangement.spacedBy(u(1f))) {
                            NameText(person.name, color = HarborColors.Ink, fontSize = s(8.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            person.character?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        } }
    }
}

/** A row of posters with Big Picture's tiles ("More Like This", "You Might Also Like"). */
@Composable
fun TvPosterRow(title: String, metas: List<Meta>, onOpen: (Meta) -> Unit) {
    val shown = remember(metas) { metas.distinctBy { it.id }.take(24) }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle(title)
        GutterRow { LazyRow(
            contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)),
            horizontalArrangement = Arrangement.spacedBy(u(14f)),
        ) {
            items(shown, key = { it.id }) { meta -> PosterTile(meta, null, {}, onClick = { onOpen(meta) }) }
        } }
    }
}

// ---- Episodes (bp-episodes.tsx, detail/bp-episode-card.tsx, bp-season-menu.tsx) ----

private fun seasonName(s: Int) = if (s == 0) "Specials" else "Season $s"

/**
 * Big Picture's episodes: the heading, a season chip that opens the Seasons picker, and the season's
 * episodes as a strip of cards (a still, the rating, EPISODE n, the name, the date and length, two
 * lines of story). OK on a card plays it.
 */
@Composable
fun TvEpisodes(
    seasons: List<Int>,
    counts: Map<Int, Int>,
    season: Int?,
    onSeason: (Int) -> Unit,
    episodes: List<app.harbor.android.data.Video>,
    backdrop: String?,
    rating: (app.harbor.android.data.Video) -> String?,
    onPlay: (app.harbor.android.data.Video) -> Unit,
    reviewMeta: Meta? = null,
    page: Int = 0,
    onPage: (Int) -> Unit = {},
    /** The episode you're up to: later ones are spoilers. */
    next: app.harbor.android.data.Video? = null,
    watched: (app.harbor.android.data.Video) -> Boolean = { false },
    progress: (app.harbor.android.data.Video) -> Float = { 0f },
    /** Minutes, from TMDB. */
    runtime: (app.harbor.android.data.Video) -> Int? = { null },
) {
    fun place(v: app.harbor.android.data.Video) = (v.season ?: 0) * 10_000 + (v.episode ?: 0)
    val upTo = next?.let(::place) ?: 0
    var picker by remember { mutableStateOf(false) }
    var reviewVideo by remember { mutableStateOf<app.harbor.android.data.Video?>(null) }
    val repository = (androidx.compose.ui.platform.LocalContext.current.applicationContext as app.harbor.android.HarborApp).repository
    reviewVideo?.let { video -> reviewMeta?.let { meta -> app.harbor.android.ui.EpisodeReviewsDialog(repository, meta, video) { reviewVideo = null } } }
    Column(verticalArrangement = Arrangement.spacedBy(u(10f))) {
        // With several seasons the season itself heads the strip.
        if (season == null || seasons.size <= 1) TvSectionTitle("Episodes")
        Box(Modifier.padding(horizontal = TvInsets.Gutter)) { app.harbor.android.ui.EpisodePager(page, episodes.size, onPage) }
        if (season != null && seasons.size > 1) {
            val source = remember { MutableInteractionSource() }
            val focused by source.collectIsFocusedAsState()
            Row(
                Modifier.padding(horizontal = TvInsets.Gutter).height(u(33f)).width(u(165f))
                    .clip(RoundedCornerShape(50)).background(if (focused) HarborColors.Ink else HarborColors.Elevated)
                    .clickable(interactionSource = source, indication = null) { picker = true }
                    .padding(horizontal = u(14f)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u(8f)),
            ) {
                Text(seasonName(season), color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(11.5f), fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "${counts[season] ?: 0} episodes", color = if (focused) HarborColors.Canvas.copy(alpha = 0.7f) else HarborColors.InkSubtle,
                    fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (focused) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(u(14f)))
            }
        }
        // The page of cards and the stand-in art, worked out once rather than on every pass.
        val shown = remember(episodes, page) { app.harbor.android.data.EpisodePages.slice(episodes, page) }
        // Only a stand-in where an episode has no still: TMDB's w780 is plenty for a card, and a slow TV decodes it far faster than w1280.
        val stand = remember(backdrop) { backdrop?.replace("/w1280/", "/w780/") }
        GutterRow {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)),
                horizontalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                items(shown, key = { it.id }, contentType = { "episode" }) { ep ->
                    Column {
                        EpisodeCard(ep, stand, rating(ep), watched(ep), progress(ep), runtime(ep), HarborDisplay.settings.hideSpoilers && (ep.season ?: 0) > 0 && place(ep) > upTo) { if (app.harbor.android.ui.HarborDisplay.settings.allowFutureEpisodes || !app.harbor.android.data.ReleaseCountdowns.upcoming(ep.released)) onPlay(ep) }
                        if (reviewMeta != null) EpisodeReviewsButton { reviewVideo = ep }
                    }
                }
            }
        }
    }
    if (picker && season != null) SeasonPicker(seasons, counts, season, onClose = { picker = false }) {
        onSeason(it)
        picker = false
    }
}

/** Under an episode's card: its reviews. */
@Composable
private fun EpisodeReviewsButton(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        Modifier.padding(top = u(6f)).height(u(24f)).clip(RoundedCornerShape(u(5f))).background(if (focused) HarborColors.Ink else Panel)
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(horizontal = u(10f)),
        contentAlignment = Alignment.Center,
    ) { Text("Episode reviews", color = if (focused) HarborColors.Canvas else HarborColors.InkMuted, fontSize = s(8.5f), fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun EpisodeCard(ep: app.harbor.android.data.Video, backdrop: String?, rating: String?, watched: Boolean, progress: Float, runtime: Int?, spoiler: Boolean, onClick: () -> Unit) {
    val display = HarborDisplay.settings
    val upcoming = app.harbor.android.data.ReleaseCountdowns.upcoming(ep.released)
    val available = !upcoming || HarborDisplay.settings.allowFutureEpisodes
    EpisodeFrame(available, onClick) { source ->
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(HarborColors.Elevated)) {
            var missing by remember(ep.thumbnail) { mutableStateOf(false) }
            val still = ep.thumbnail?.takeUnless { missing || spoiler && display.spoilerThumbnails }
            if (still != null) AsyncImage(still, null, contentScale = ContentScale.Crop, onError = { missing = true }, modifier = Modifier.fillMaxSize())
            else {
                // No still: the number, over the show's art held far back.
                backdrop?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, alpha = 0.25f, modifier = Modifier.fillMaxSize()) }
                Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                    NameText("${ep.episode ?: ""}", color = HarborColors.Ink.copy(alpha = 0.6f), fontSize = s(25f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(display.fontPair))
                }
            }
            EpisodePlayOverlay(source)
            if (watched) Box(Modifier.align(Alignment.TopEnd).padding(u(6f)).size(u(16.5f)).clip(RoundedCornerShape(50)).background(Color(0xFF4ADE80)), contentAlignment = Alignment.Center) {
                Icon(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.tv_check), "Watched", tint = Void, modifier = Modifier.size(u(10f)))
            }
            if (progress > 0.01f && progress < 0.97f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(u(2.3f)).background(Void.copy(alpha = 0.6f))) {
                Box(Modifier.fillMaxWidth(progress).height(u(2.3f)).background(HarborColors.Accent))
            }
            rating?.takeIf { display.showEpisodeRating }?.let {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(u(5f)).clip(RoundedCornerShape(50)).background(Void.copy(alpha = 0.8f))
                        .padding(horizontal = u(3f), vertical = u(1.5f)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u(3f)),
                ) {
                    val (fromTmdb, score) = app.harbor.android.ui.episodeRatingParts(it)
                    Box(Modifier.clip(RoundedCornerShape(u(2f))).background(if (fromTmdb) Color(0xFF01B4E4) else Color(0xFFF5C518)).padding(horizontal = u(2f))) {
                        Text(if (fromTmdb) "TMDB" else "IMDb", color = if (fromTmdb) Color.White else Color.Black, fontSize = s(5.5f), fontWeight = FontWeight.Black)
                    }
                    Text(score, color = HarborColors.Ink, fontSize = s(6.5f), fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.padding(u(8f)), verticalArrangement = Arrangement.spacedBy(u(2f))) {
            Text("EPISODE ${ep.episode ?: ""}", color = HarborColors.InkSubtle, fontSize = s(6f), fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1)
            if (!(spoiler && display.spoilerTitles)) Text(ep.label, color = HarborColors.Ink, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = ContentText)
            listOfNotNull(shortDate(ep.released), runtime?.let { app.harbor.android.i18n.I18n.tr("$it min") }).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), color = HarborColors.InkSubtle, fontSize = s(7f), fontWeight = FontWeight.Medium, maxLines = 1) }
            Text(
                ep.overview.orEmpty().takeIf { display.showEpisodeDescription && !(spoiler && display.spoilerDescriptions) }.orEmpty(), color = HarborColors.InkMuted, fontSize = s(7f), lineHeight = s(10f), maxLines = 2, minLines = 2,
                overflow = TextOverflow.Ellipsis, style = ContentText,
            )
            if (upcoming) {
                app.harbor.android.ui.EpisodeReleaseCountdown(ep.released, fontSize = s(7.3f))
                if (available) Text("Upcoming · Try source", color = HarborColors.InkMuted, fontSize = s(7f), maxLines = 1)
            }
        }
    }
}

/**
 * An episode card's frame: the focus ring, the lift and OK. Focus is read here and in the play
 * overlay alone, so moving along the strip redraws the frame, not the still and the text inside it.
 */
@Composable
private fun EpisodeFrame(available: Boolean, onClick: () -> Unit, content: @Composable (MutableInteractionSource) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(
        Modifier.width(u(168f)).bpFocus(focused, u(8f)).clip(RoundedCornerShape(u(8f))).background(Panel)
            .clickable(enabled = available, interactionSource = source, indication = null, onClick = onClick),
    ) { content(source) }
}

@Composable
private fun EpisodePlayOverlay(source: MutableInteractionSource) {
    val focused by source.collectIsFocusedAsState()
    if (focused) Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, "Play", tint = HarborColors.Ink, modifier = Modifier.size(u(16f)))
    }
}

private fun shortDate(iso: String?): String? = iso?.take(10)?.let {
    runCatching { java.time.LocalDate.parse(it).format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", app.harbor.android.i18n.I18n.locale)) }.getOrNull()
}

/** Big Picture's Seasons picker: one row per season with its count, a tick on the open one, and Close. */
@Composable
private fun SeasonPicker(seasons: List<Int>, counts: Map<Int, Int>, current: Int, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(u(285f)).heightIn(max = u(400f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)),
                verticalArrangement = Arrangement.spacedBy(u(12f)),
            ) {
                Text(
                    "Seasons", color = HarborColors.Ink, fontSize = s(16f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                )
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(u(5f))) {
                    items(seasons, key = { it }) { season ->
                        PickerRow(
                            if (season == current) Modifier.focusRequester(first) else Modifier,
                            seasonName(season), "${counts[season] ?: 0} episodes", picked = season == current,
                        ) { onPick(season) }
                    }
                }
                PickerRow(Modifier, "Close", null, picked = false, centered = true, onClick = onClose)
            }
        }
    }
    // The dialog composes in its own window a frame later: ask until the row is there.
    LaunchedEffect(Unit) { repeat(15) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
}

@Composable
internal fun PickerRow(
    modifier: Modifier,
    label: String,
    detail: String?,
    picked: Boolean,
    centered: Boolean = false,
    glyph: Int? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier.fillMaxWidth().height(u(32f)).clip(RoundedCornerShape(u(5f)))
            .background(if (focused) HarborColors.Ink else HarborColors.Elevated)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(13f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.Center else Arrangement.spacedBy(u(8f)),
    ) {
        val iconTint = if (focused) HarborColors.Canvas else HarborColors.InkMuted
        glyph?.let { Icon(androidx.compose.ui.res.painterResource(it), null, tint = iconTint, modifier = Modifier.size(u(14f))) }
        if (glyph == null) icon?.let { Icon(it, null, tint = iconTint, modifier = Modifier.size(u(14f))) }
        Text(
            label, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(10.5f), fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = if (centered) Modifier else Modifier.weight(1f),
        )
        detail?.let { Text(it, color = if (focused) HarborColors.Canvas.copy(alpha = 0.7f) else HarborColors.InkSubtle, fontSize = s(8.5f), fontWeight = FontWeight.SemiBold) }
        if (picked) Icon(Icons.Rounded.Check, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(u(12f)))
    }
}

// ---- Watch on (detail/bp-watch-on-row.tsx) ----

/** Where the title streams: one chip per service, its mark and name; OK opens it. */
@Composable
fun TvWatchOnRow(providers: List<app.harbor.android.data.WatchProvider>, onOpen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(u(8f))) {
        TvSectionTitle("Watch on")
        GutterRow {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(4f)),
                horizontalArrangement = Arrangement.spacedBy(u(9f)),
            ) {
                items(providers.take(10), key = { it.name }) { p ->
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val shape = RoundedCornerShape(u(5f))
                    Row(
                        Modifier.height(u(27f)).bpFocus(focused, u(5f)).clip(shape).background(Panel)
                            .then(if (!focused) Modifier.border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), shape) else Modifier)
                            .clickable(interactionSource = source, indication = null) { p.url?.let(onOpen) }
                            .padding(horizontal = u(9f)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(u(7f)),
                    ) {
                        val mark = app.harbor.android.data.ServiceLogos.logo(p.name) ?: p.logo
                        mark?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, colorFilter = if (app.harbor.android.data.ServiceLogos.darkMark(p.name)) androidx.compose.ui.graphics.ColorFilter.tint(HarborColors.Ink) else null, modifier = Modifier.size(u(14f)).clip(RoundedCornerShape(u(3f)))) }
                        NameText(p.name, color = HarborColors.Ink, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * A Big Picture choice sheet (bp-season-menu's look): a title, one row per option with its detail
 * and a tick on the current one, and Close. Used for the Sources filters.
 */
@Composable
fun TvChoiceDialog(title: String, options: List<Triple<String, String?, Boolean>>, onClose: () -> Unit, onPick: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    val start = options.indexOfFirst { it.third }.coerceAtLeast(0)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(u(285f)).heightIn(max = u(420f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)),
                verticalArrangement = Arrangement.spacedBy(u(12f)),
            ) {
                Text(
                    title, color = HarborColors.Ink, fontSize = s(16f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair),
                )
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(u(5f))) {
                    items(options.size) { i ->
                        val (label, detail, picked) = options[i]
                        PickerRow(if (i == start) Modifier.focusRequester(first) else Modifier, label, detail, picked) { onPick(i) }
                    }
                }
                PickerRow(Modifier, "Close", null, picked = false, centered = true, onClick = onClose)
            }
        }
    }
    // The dialog composes in its own window a frame later: ask until the row is there.
    LaunchedEffect(Unit) { repeat(15) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
}

// ---- More actions (the phone's library menu and ⋯ tracker rows, as a Big Picture sheet) ----

/**
 * The title page's More: the phone's library split-button menu (Save to library, Add to all
 * trackers, Remove from library, Remove from all trackers, which asks for a second OK) through
 * HeroTrackerActions.membership, then each connected tracker's status for this title
 * (HeroTrackerControls, the phone's ⋯ rows). Back or Close shuts it.
 */
@Composable
fun TvMoreActionsDialog(repository: app.harbor.android.data.Repository, meta: Meta, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    val settings by repository.settings.collectAsState()
    val trackers by repository.trackers.collectAsState()
    val pmdb by repository.accounts.pmdb.collectAsState()
    val listed = app.harbor.android.ui.rememberSaved(repository, meta)
    val scope = app.harbor.android.data.libraryScope(settings.libraryAddScope)
    val coroutine = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    fun run(adding: Boolean, actionScope: String) {
        if (busy) return
        if (!adding && actionScope == "all" && !confirmAll) { confirmAll = true; return }
        confirmAll = false
        busy = true
        message = null
        coroutine.launch {
            try {
                message = app.harbor.android.ui.heroSummary(app.harbor.android.data.HeroTrackerActions.membership(repository, meta, adding, actionScope))
                version++
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = app.harbor.android.i18n.I18n.tr("The action could not be completed.") }
            finally { busy = false }
        }
    }
    val anyTracker = listOf(trackers.trakt, trackers.simkl, trackers.anilist, trackers.mal).any { it?.accessToken != null } || pmdb != null
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(u(300f)).heightIn(max = u(440f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)),
                verticalArrangement = Arrangement.spacedBy(u(10f)),
            ) {
                NameText(
                    meta.name, color = HarborColors.Ink, fontSize = s(16f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(u(5f)),
                ) {
                    MoreLabel(if (busy) "Library · working…" else if (listed) "Library · saved" else "Library")
                    PickerRow(Modifier.focusRequester(first), "Save to library", null, picked = scope == "library") { run(true, "library") }
                    PickerRow(Modifier, "Add to all trackers", null, picked = scope == "all") { run(true, "all") }
                    PickerRow(Modifier, "Remove from library", null, picked = false) { run(false, "library") }
                    PickerRow(Modifier, if (confirmAll) "Press OK again to remove" else "Remove from all trackers", null, picked = false) { run(false, "all") }
                    if (confirmAll) Text(
                        "This removes the title from every connected tracker. Simkl completed or watching titles stay unchanged; AniList and MyAnimeList list progress may be removed.",
                        color = HarborColors.InkMuted, fontSize = s(8.5f), lineHeight = s(12f),
                    )
                    message?.let { Text(it, color = HarborColors.InkMuted, fontSize = s(8.5f), lineHeight = s(12f)) }
                    if (anyTracker) {
                        MoreLabel("Trackers")
                        app.harbor.android.ui.HeroTrackerControls(repository, meta, version, asMenu = true) { version++ }
                    }
                }
                PickerRow(Modifier, "Close", null, picked = false, centered = true, onClick = onClose)
            }
        }
    }
    // A removal asked for twice: the question goes away on its own after a few seconds.
    LaunchedEffect(confirmAll) { if (confirmAll) { kotlinx.coroutines.delay(5000); confirmAll = false } }
    // The dialog composes in its own window a frame later: ask until the row is there.
    LaunchedEffect(Unit) { repeat(15) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
}

/** One line of a title's More menu. */
internal class TvMenuItem(
    val label: String,
    val glyph: Int? = null,
    val picked: Boolean = false,
    val detail: String? = null,
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val onClick: () -> Unit,
)

/** The title page's More: every action that isn't on the page itself, by name. */
@Composable
internal fun TvTitleMenu(title: String, items: List<TvMenuItem>, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.width(u(300f)).heightIn(max = u(460f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(20f)),
                verticalArrangement = Arrangement.spacedBy(u(12f)),
            ) {
                NameText(
                    title, color = HarborColors.Ink, fontSize = s(16f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(u(5f))) {
                    items.forEachIndexed { i, item ->
                        PickerRow(if (i == 0) Modifier.focusRequester(first) else Modifier, item.label, item.detail, item.picked, glyph = item.glyph, icon = item.icon, onClick = item.onClick)
                    }
                }
            }
        }
    }
    // The dialog composes in its own window a frame later: ask until the row is there.
    LaunchedEffect(Unit) { repeat(15) { kotlinx.coroutines.delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
}

@Composable
private fun MoreLabel(text: String) {
    Text(text.uppercase(), color = HarborColors.InkSubtle, fontSize = s(6.5f), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, modifier = Modifier.padding(top = u(4f)))
}
