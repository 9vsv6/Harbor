package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.EpisodeHeatmapUtils
import app.harbor.android.data.EpisodeRuntimeRegistry
import app.harbor.android.data.HarborImdb
import app.harbor.android.data.HeatmapEpisode
import app.harbor.android.data.Meta
import app.harbor.android.data.RatingFilter
import app.harbor.android.data.Repository
import app.harbor.android.data.Video
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage

private const val PREFS_NAME = "episode-heatmap"
private const val KEY_OPEN_MODE = "openMode"
private const val KEY_SORT = "sort"
private const val KEY_SCROLL_TO_EPISODE = "scrollToEpisode"

private enum class HeatmapSort(val id: String, val label: String) {
    Episode("episode", "Episode order"),
    Highest("highest", "Highest rated"),
    Lowest("lowest", "Lowest rated");

    companion object {
        fun fromId(id: String?): HeatmapSort = entries.firstOrNull { it.id == id } ?: Episode
    }
}

private enum class OpenMode(val id: String, val label: String) {
    Closed("closed", "Keep closed"),
    Watched("watched", "Open for watched-complete titles"),
    Always("always", "Keep this section open"),
    WatchedEpisodes("watchedEpisodes", "Show watched episodes");

    companion object {
        fun fromId(id: String?): OpenMode = entries.firstOrNull { it.id == id } ?: Closed
    }
}

data class EpisodeHeatmapEpisodeInfo(
    val title: String? = null,
    val thumbnail: String? = null,
    val fallbackThumbnail: String? = null,
    val released: String? = null,
    val runtime: Any? = null,
    val video: Video? = null,
)

/** Colors matching PC `src/views/detail/episode-heatmap.tsx` `ratingClass`. */
private fun ratingCellColors(rating: Double): Pair<Color, Color> = when {
    rating >= 8.5 -> Color(0xF234D399) to Color(0xFF022C22)
    rating >= 7.5 -> Color(0xA610B981) to Color(0xFFECFDF5)
    rating >= 6.5 -> Color(0x8C84CC16) to Color(0xFFF7FEE7)
    rating >= 5.5 -> Color(0xA6FBBF24) to Color(0xFF451A03)
    rating >= 4.5 -> Color(0xA6F97316) to Color(0xFFFFF7ED)
    else -> Color(0xB3F43F5E) to Color(0xFFFFF1F2)
}

/**
 * Harbor PC's episode ratings heatmap (`src/views/detail/episode-heatmap.tsx`):
 * seasons × episodes coloured by IMDb rating, with sorting, high/low highlight filters,
 * watched-only mode, crown on the series' highest-rated episode, tap to jump to that episode,
 * and episode preview + reviews dialog.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun EpisodeHeatmapSection(
    repository: Repository,
    meta: Meta,
    ratings: Map<String, Double>,
    imdbId: String?,
    episodeInfo: Map<String, EpisodeHeatmapEpisodeInfo>,
    watchedComplete: Boolean,
    watchedEpisodes: Set<String>,
    runtimeScope: String,
    side: Dp,
    onScrollToEpisode: ((season: Int, episode: Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val language = I18n.code
    fun rate(value: Double) = EpisodeHeatmapUtils.formatRating(value, language)

    var openMode by remember { mutableStateOf(OpenMode.fromId(prefs.getString(KEY_OPEN_MODE, null))) }
    var expanded by remember(meta.id) {
        mutableStateOf(
            openMode == OpenMode.Always ||
                openMode == OpenMode.WatchedEpisodes ||
                (openMode == OpenMode.Watched && watchedComplete),
        )
    }
    var sort by remember { mutableStateOf(HeatmapSort.fromId(prefs.getString(KEY_SORT, null))) }
    var showRatingsInCells by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(RatingFilter.All) }
    var scrollToEpisode by remember { mutableStateOf(prefs.getBoolean(KEY_SCROLL_TO_EPISODE, false)) }
    var previewCell by remember(meta.id) { mutableStateOf<HeatmapEpisode?>(null) }
    var reviewTarget by remember(meta.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var imdbRuntimes by remember(imdbId) { mutableStateOf<Map<String, Int>>(emptyMap()) }

    LaunchedEffect(openMode, watchedComplete) {
        prefs.edit().putString(KEY_OPEN_MODE, openMode.id).apply()
        if (openMode == OpenMode.Always || openMode == OpenMode.WatchedEpisodes || (openMode == OpenMode.Watched && watchedComplete)) {
            expanded = true
        }
    }
    LaunchedEffect(sort) { prefs.edit().putString(KEY_SORT, sort.id).apply() }
    LaunchedEffect(scrollToEpisode) { prefs.edit().putBoolean(KEY_SCROLL_TO_EPISODE, scrollToEpisode).apply() }
    LaunchedEffect(expanded, imdbId) {
        if (!expanded || imdbId == null || imdbRuntimes.isNotEmpty()) return@LaunchedEffect
        val loaded = runCatching { HarborImdb.episodeRuntimes(imdbId) }.getOrDefault(emptyMap())
        if (loaded.isNotEmpty()) {
            imdbRuntimes = loaded
            EpisodeRuntimeRegistry.remember(runtimeScope, loaded)
        }
    }

    val parsed = remember(ratings) { EpisodeHeatmapUtils.parseRatings(ratings) }
    val seasons = remember(parsed) {
        parsed.groupBy { it.season }.entries.sortedBy { it.key }.map { it.key to it.value }
    }
    val watchedOnly = openMode == OpenMode.WatchedEpisodes
    val stats = remember(seasons, watchedEpisodes, watchedOnly) {
        fun averageOf(list: List<HeatmapEpisode>): Double? =
            if (list.isEmpty()) null else list.sumOf { it.rating } / list.size
        fun shown(season: Int, list: List<HeatmapEpisode>): List<HeatmapEpisode> =
            if (watchedOnly) list.filter { "$season:${it.episode}" in watchedEpisodes } else list
        val counted = seasons.flatMap { (season, list) -> shown(season, list) }
        HeatmapStats(
            episodeCount = seasons.sumOf { it.second.size },
            displayedCount = counted.size,
            displayedAverage = averageOf(counted),
            seasonAverages = seasons.associate { (season, list) -> season to averageOf(shown(season, list)) },
        )
    }
    val displayedSeasons = remember(seasons, sort, stats) {
        seasons.map { (season, list) ->
            val ordered = when (sort) {
                HeatmapSort.Highest -> list.sortedWith(compareByDescending<HeatmapEpisode> { it.rating }.thenBy { it.episode })
                HeatmapSort.Lowest -> list.sortedWith(compareBy<HeatmapEpisode> { it.rating }.thenBy { it.episode })
                HeatmapSort.Episode -> list.sortedBy { it.episode }
            }
            DisplayedSeason(season = season, average = stats.seasonAverages[season], episodes = ordered)
        }
    }
    val thresholds = remember(parsed) { EpisodeHeatmapUtils.ratingThresholds(parsed.map { it.rating }) }
    val seriesBest = remember(parsed) {
        parsed.sortedWith(compareByDescending<HeatmapEpisode> { it.rating }.thenBy { it.season }.thenBy { it.episode }).firstOrNull()
    }

    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = side)
            .glass(shape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.35f), HarborColors.EdgeSoft),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = if (openMode == OpenMode.Always) true else !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Episode Heatmap", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                val subtitle = if (stats.episodeCount > 0 && stats.displayedAverage != null) {
                    "${stats.displayedCount} episodes / ${rate(stats.displayedAverage)}/10"
                } else {
                    "IMDb ratings"
                }
                Text(subtitle, color = HarborColors.InkMuted, fontSize = 12.sp)
            }
            Icon(
                if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = HarborColors.InkMuted,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Row 1: sort, cell value toggle, open mode.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HeatmapDropdownChip(
                        label = sort.label,
                        options = HeatmapSort.entries.map { it to it.label },
                        selected = sort,
                        onSelect = { sort = it },
                    )
                    HeatmapPill(
                        label = if (showRatingsInCells) "Show episode numbers" else "Show ratings",
                        active = false,
                        onClick = { showRatingsInCells = !showRatingsInCells },
                    )
                    HeatmapDropdownChip(
                        label = openMode.label,
                        options = OpenMode.entries.map { it to it.label },
                        selected = openMode,
                        onSelect = { openMode = it },
                    )
                }

                // Row 2: highlight filters + jump-on-tap toggle.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Highlight", color = HarborColors.InkSubtle, fontSize = 11.5.sp, modifier = Modifier.align(Alignment.CenterVertically))
                    HeatmapPill("All", active = filter == RatingFilter.All) { filter = RatingFilter.All }
                    HeatmapPill(
                        "High ratings ${EpisodeHeatmapUtils.isolateLtr("${rate(thresholds.high)}+")}",
                        active = filter == RatingFilter.High,
                    ) { filter = RatingFilter.High }
                    HeatmapPill(
                        "Low ratings ${EpisodeHeatmapUtils.isolateLtr("${rate(thresholds.low)}-")}",
                        active = filter == RatingFilter.Low,
                    ) { filter = RatingFilter.Low }
                    if (onScrollToEpisode != null) {
                        Row(
                            Modifier
                                .then(
                                    if (scrollToEpisode) Modifier.clip(RoundedCornerShape(6.dp)).background(HarborColors.Ink.copy(alpha = 0.12f)).border(1.dp, HarborColors.InkMuted.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                    else Modifier.glass(RoundedCornerShape(6.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft),
                                )
                                .clickable { scrollToEpisode = !scrollToEpisode }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (scrollToEpisode) HarborColors.Ink else Color.Transparent)
                                    .border(1.dp, HarborColors.InkMuted, RoundedCornerShape(3.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (scrollToEpisode) Icon(Icons.Rounded.Check, null, tint = HarborColors.Canvas, modifier = Modifier.size(11.dp))
                            }
                            Text("Jump to episode on click", color = HarborColors.InkMuted, fontSize = 11.5.sp)
                        }
                    }
                }

                if (seasons.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .glass(RoundedCornerShape(8.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.4f))
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text("Episode ratings are not available yet.", color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        displayedSeasons.forEach { (season, average, episodes) ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(
                                    Modifier.width(58.dp).padding(top = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        if (season == 0) "Specials" else "Season $season",
                                        color = HarborColors.InkMuted,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 14.sp,
                                    )
                                    Text(
                                        if (average == null) "—" else rate(average),
                                        color = HarborColors.InkSubtle,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                FlowRow(
                                    Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    episodes.forEach { ep ->
                                        val cellKey = "${ep.season}:${ep.episode}"
                                        val hidden = watchedOnly && cellKey !in watchedEpisodes
                                        val isSeriesBest = !hidden && seriesBest?.season == ep.season && seriesBest.episode == ep.episode
                                        val dimmed = !EpisodeHeatmapUtils.meetsRatingFilter(ep.rating, filter, thresholds)
                                        val (bg, fg) = if (hidden) {
                                            HarborColors.InkMuted.copy(alpha = 0.20f) to HarborColors.InkSubtle
                                        } else {
                                            ratingCellColors(ep.rating)
                                        }
                                        val cellText = if (!showRatingsInCells || hidden) ep.episode.toString() else rate(ep.rating)

                                        val canClick = imdbId != null || (scrollToEpisode && onScrollToEpisode != null)
                                        Box {
                                            Box(
                                                Modifier
                                                    .height(40.dp)
                                                    .widthIn(min = 40.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(bg)
                                                    .combinedClickable(
                                                        enabled = canClick,
                                                        onClick = {
                                                            if (scrollToEpisode && onScrollToEpisode != null) {
                                                                onScrollToEpisode(ep.season, ep.episode)
                                                            } else if (imdbId != null) {
                                                                reviewTarget = ep.season to ep.episode
                                                            }
                                                        },
                                                        onLongClick = { previewCell = ep },
                                                    )
                                                    .padding(horizontal = 4.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (dimmed) {
                                                    Box(Modifier.matchParentSize().background(HarborColors.Canvas.copy(alpha = 0.65f)))
                                                }
                                                Text(
                                                    cellText,
                                                    color = fg,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                )
                                            }
                                            if (isSeriesBest) {
                                                CrownBadge(
                                                    Modifier
                                                        .align(Alignment.TopEnd)
                                                        .offset(x = 6.dp, y = (-6).dp)
                                                        .size(14.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewCell?.let { ep ->
        val cellKey = "${ep.season}:${ep.episode}"
        val info = episodeInfo[cellKey]
        val hidden = watchedOnly && cellKey !in watchedEpisodes
        val runtime = EpisodeHeatmapUtils.formatRuntime(
            EpisodeHeatmapUtils.firstKnownRuntime(
                info?.runtime,
                EpisodeRuntimeRegistry.get(runtimeScope, ep.season, ep.episode),
                imdbRuntimes[cellKey],
            ),
            language,
        )
        val releaseDate = EpisodeHeatmapUtils.isolateLtr(
            EpisodeHeatmapUtils.formatReleaseDate(info?.released, language),
        )
        HeatmapCellDialog(
            season = ep.season,
            episode = ep.episode,
            info = info,
            ratingText = if (hidden) null else rate(ep.rating),
            releaseDate = releaseDate,
            runtime = runtime,
            canShowReviews = imdbId != null,
            canJump = onScrollToEpisode != null,
            onJump = {
                previewCell = null
                onScrollToEpisode?.invoke(ep.season, ep.episode)
            },
            onShowReviews = {
                previewCell = null
                reviewTarget = ep.season to ep.episode
            },
            onDismiss = { previewCell = null },
        )
    }

    reviewTarget?.let { (s, e) ->
        val info = episodeInfo["$s:$e"]
        val video = info?.video ?: Video(
            id = "${imdbId ?: meta.id}:$s:$e",
            title = info?.title,
            season = s,
            episode = e,
            released = info?.released,
            thumbnail = info?.thumbnail,
        )
        EpisodeReviewsDialog(repository, meta, video) { reviewTarget = null }
    }
}

private data class HeatmapStats(
    val episodeCount: Int,
    val displayedCount: Int,
    val displayedAverage: Double?,
    val seasonAverages: Map<Int, Double?>,
)

private data class DisplayedSeason(
    val season: Int,
    val average: Double?,
    val episodes: List<HeatmapEpisode>,
)

@Composable
private fun HeatmapPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .then(
                if (active) Modifier.clip(RoundedCornerShape(6.dp)).background(HarborColors.Ink)
                else Modifier.glass(RoundedCornerShape(6.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f)),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun <T> HeatmapDropdownChip(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .glass(RoundedCornerShape(6.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft)
                .clickable { open = true }
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, color = HarborColors.InkMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text,
                            color = if (value == selected) HarborColors.Accent else HarborColors.Ink,
                            fontWeight = if (value == selected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 13.sp,
                        )
                    },
                    onClick = {
                        onSelect(value)
                        open = false
                    },
                )
            }
        }
    }
}

/** Small amber crown matching PC's Lucide Crown badge on the highest-rated episode. */
@Composable
private fun CrownBadge(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.10f, h * 0.80f)
            lineTo(w * 0.16f, h * 0.28f)
            lineTo(w * 0.38f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.62f, h * 0.54f)
            lineTo(w * 0.84f, h * 0.28f)
            lineTo(w * 0.90f, h * 0.80f)
            close()
        }
        drawPath(path, color = Color(0xFFFCD34D), style = Fill)
        drawPath(
            path,
            color = Color(0xFFF59E0B),
            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun HeatmapCellDialog(
    season: Int,
    episode: Int,
    info: EpisodeHeatmapEpisodeInfo?,
    ratingText: String?,
    releaseDate: String?,
    runtime: String?,
    canShowReviews: Boolean,
    canJump: Boolean,
    onJump: () -> Unit,
    onShowReviews: () -> Unit,
    onDismiss: () -> Unit,
) {
    val image = info?.thumbnail ?: info?.fallbackThumbnail
    val title = info?.title?.takeIf { it.isNotBlank() } ?: "Episode $episode"
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(min = 260.dp, max = 340.dp)
                .glassWindow(RoundedCornerShape(14.dp), HarborColors.Elevated, HarborColors.EdgeSoft),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                if (image != null) {
                    AsyncImage(
                        model = image,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("No episode image", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
                if (ratingText != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFFFCD34D))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("$ratingText/10", color = Color(0xFF451A03), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (season == 0) "Special · E$episode" else "S$season · E$episode",
                    color = HarborColors.InkSubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(title, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (releaseDate != null || runtime != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        if (releaseDate != null) Text(releaseDate, color = HarborColors.InkMuted, fontSize = 12.sp)
                        if (runtime != null) Text(runtime, color = HarborColors.InkMuted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canJump) {
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(HarborColors.Ink)
                                .clickable(onClick = onJump)
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Go to episode", color = HarborColors.Canvas, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (canShowReviews) {
                        Box(
                            Modifier
                                .weight(1f)
                                .glass(RoundedCornerShape(8.dp), HarborColors.Raised)
                                .clickable(onClick = onShowReviews)
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Show comments", color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
