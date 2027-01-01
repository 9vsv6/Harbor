@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.harbor.android.ui.wrapped

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Tv
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Mirrors PC `src/views/wrapped/cards.tsx`: Stats / Wrapped cards. */

@Composable
private fun WrappedCard(tint: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val bgModifier = if (tint) {
        Modifier.background(
            Brush.linearGradient(
                listOf(
                    HarborColors.Accent.copy(alpha = 0.15f),
                    HarborColors.ElevatedSolid.copy(alpha = 0.50f),
                    HarborColors.ElevatedSolid.copy(alpha = 0.30f),
                ),
            ),
        )
    } else {
        Modifier.background(HarborColors.ElevatedSolid.copy(alpha = 0.45f))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (HarborGlass.on) {
                    Modifier.glass(shape, HarborColors.Elevated)
                        .then(if (tint) Modifier.background(Brush.linearGradient(listOf(HarborColors.Accent.copy(alpha = 0.15f), Color.Transparent))) else Modifier)
                } else {
                    Modifier.clip(shape).then(bgModifier).border(1.dp, HarborColors.edgeSoft(0.6f), shape)
                },
            )
            .padding(24.dp),
        content = content,
    )
}

@Composable
private fun CardLabel(text: String) {
    Text(
        I18n.tr(text).uppercase(),
        color = HarborColors.InkSubtle,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.64.sp,
        modifier = Modifier.padding(bottom = 12.dp),
    )
}

private fun formatNum(value: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

@Composable
fun HeroCard(stats: WrappedStats) {
    val compact = LocalConfiguration.current.screenWidthDp < 480
    WrappedCard(tint = true) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 28.dp else 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeroStat(formatNum(stats.estimatedHours), "hours watched", big = true, compact = compact)
            HeroStat(formatNum(stats.totalTitles), "titles", big = false, compact = compact)
            HeroStat(formatNum(stats.totalPlays), "plays", big = false, compact = compact)
        }
        if (stats.source == WrappedSource.Local) {
            Text(
                "Estimated from your local history. Connect Trakt or Simkl for the full picture.",
                color = HarborColors.InkSubtle,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun HeroStat(value: String, unit: String, big: Boolean, compact: Boolean) {
    val size = when {
        big && compact -> 52.sp
        big -> 64.sp
        compact -> 34.sp
        else -> 40.sp
    }
    Column {
        Text(
            value,
            color = HarborColors.Ink,
            fontSize = size,
            lineHeight = size,
            fontWeight = FontWeight.Medium,
            fontFamily = HarborFonts.display(HarborDisplay.fontPair),
        )
        Text(unit, color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun HighlightsCard(stats: WrappedStats) {
    data class RowItem(val icon: ImageVector, val title: String, val body: String)
    val rows = remember(stats) {
        buildList {
            if (stats.archetype.label.isNotBlank()) {
                add(RowItem(Icons.Rounded.AutoAwesome, stats.archetype.label, stats.archetype.blurb))
            }
            if (stats.longestBinge.count > 1) {
                add(
                    RowItem(
                        Icons.Rounded.LocalFireDepartment,
                        "Longest binge",
                        "${stats.longestBinge.count} in a day · ${prettyDate(stats.longestBinge.date)}",
                    ),
                )
            }
            stats.firstPlay?.let { first ->
                add(RowItem(Icons.Rounded.CalendarMonth, "Where it started", first.title))
            }
        }
    }
    if (rows.isEmpty()) return
    WrappedCard(tint = true) {
        CardLabel("Highlights")
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(row.icon, null, tint = HarborColors.Accent, modifier = Modifier.size(17.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.title, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(row.body, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 19.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SplitCard(stats: WrappedStats) {
    val total = (stats.split.movies + stats.split.series + stats.split.anime).coerceAtLeast(1).toFloat()
    val rows = listOf(
        Triple(Icons.Rounded.Movie, "Movies", stats.split.movies to Color(0xFF38BDF8)),
        Triple(Icons.Rounded.Tv, "Series", stats.split.series to Color(0xFFA78BFA)),
        Triple(Icons.Rounded.Pets, "Anime", stats.split.anime to Color(0xFF34D399)),
    )
    WrappedCard {
        CardLabel("What you watched")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { (icon, label, pair) ->
                val (count, color) = pair
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    Text(label, color = HarborColors.InkMuted, fontSize = 13.5.sp, modifier = Modifier.width(64.dp))
                    Box(
                        Modifier
                            .weight(1f)
                            .height(10.dp)
                            .glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.7f)),
                    ) {
                        val frac = (count / total).coerceIn(0f, 1f)
                        if (frac > 0f) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).clip(CircleShape).background(color))
                        }
                    }
                    Text(
                        count.toString(),
                        color = HarborColors.Ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(40.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun TopTitlesCard(stats: WrappedStats, onOpen: (TopTitle) -> Unit) {
    if (stats.topTitles.isEmpty()) return
    val shown = stats.topTitles.take(10)
    WrappedCard {
        CardLabel("Top titles")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.forEachIndexed { index, title ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpen(title) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "${index + 1}",
                        color = HarborColors.InkSubtle,
                        fontSize = 15.sp,
                        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(22.dp),
                    )
                    Box(
                        Modifier
                            .width(36.dp)
                            .aspectRatio(2f / 3f)
                            .glass(RoundedCornerShape(6.dp), HarborColors.Elevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        val poster = stats.posters[title.id]
                        if (poster != null) {
                            AsyncImage(poster, title.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(title.title.take(1), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    NameText(
                        title.title,
                        color = HarborColors.Ink,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        title.count.toString(),
                        color = HarborColors.InkMuted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun actorInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val first = parts.firstOrNull()?.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    val last = if (parts.size > 1) parts.last().firstOrNull()?.uppercaseChar()?.toString().orEmpty() else ""
    return (first + last).ifEmpty { "?" }
}

@Composable
fun ActorsCard(stats: WrappedStats) {
    if (stats.topActors.isEmpty()) return
    val columns = if (LocalConfiguration.current.screenWidthDp >= 560) 2 else 1
    WrappedCard {
        CardLabel("Most-watched faces")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            stats.topActors.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { actor ->
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.7f), HarborColors.EdgeSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (actor.photo != null) {
                                    AsyncImage(actor.photo, actor.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Text(actorInitials(actor.name), color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                NameText(actor.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${actor.count} titles", color = HarborColors.InkMuted, fontSize = 12.sp)
                            }
                        }
                    }
                    if (row.size < columns) {
                        Box(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun GenresCard(stats: WrappedStats) {
    if (stats.topGenres.isEmpty()) return
    val max = stats.topGenres.first().count.coerceAtLeast(1).toFloat()
    WrappedCard {
        CardLabel("Top genres")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stats.topGenres.forEach { g ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        g.genre,
                        color = HarborColors.Ink,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(112.dp),
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(8.dp)
                            .glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.7f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((g.count / max).coerceIn(0f, 1f))
                                .clip(CircleShape)
                                .background(HarborColors.Accent.copy(alpha = 0.8f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HeatmapCard(stats: WrappedStats) {
    if (stats.heatmap.isEmpty()) return
    val map = remember(stats.heatmap) { stats.heatmap.associate { it.date to it.count } }
    val max = remember(stats.heatmap) { stats.heatmap.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1 }
    val weeks = remember(map) {
        val today = LocalDate.now()
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val cells = (363 downTo 0).map { offset ->
            val key = today.minusDays(offset.toLong()).format(fmt)
            key to (map[key] ?: 0)
        }
        cells.chunked(7)
    }
    WrappedCard {
        CardLabel("Your watch year")
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            weeks.forEach { week ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    week.forEach { (_, count) ->
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(heatColor(count, max)),
                        )
                    }
                }
            }
        }
    }
}

private fun heatColor(count: Int, max: Int): Color {
    if (count == 0) return HarborColors.Canvas.copy(alpha = 0.5f)
    val ratio = count.toFloat() / max.coerceAtLeast(1).toFloat()
    return when {
        ratio > 0.75f -> HarborColors.Accent
        ratio > 0.50f -> HarborColors.Accent.copy(alpha = 0.70f)
        ratio > 0.25f -> HarborColors.Accent.copy(alpha = 0.45f)
        else -> HarborColors.Accent.copy(alpha = 0.25f)
    }
}

@Composable
fun WrappedEmpty() {
    val edge = HarborColors.EdgeSoft
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.3f))
            .drawBehind {
                drawRoundRect(
                    edge,
                    cornerRadius = CornerRadius(24.dp.toPx()),
                    style = Stroke(
                        1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                    ),
                )
            }
            .padding(horizontal = 32.dp, vertical = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.BarChart, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(26.dp))
        Text(
            "Nothing to show yet",
            color = HarborColors.Ink,
            fontSize = 22.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = HarborFonts.display(HarborDisplay.fontPair),
            textAlign = TextAlign.Center,
        )
        Text(
            "Connect Trakt or Simkl, or start watching, and your stats will build themselves.",
            color = HarborColors.InkMuted,
            fontSize = 13.5.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 384.dp),
        )
    }
}

private fun prettyDate(iso: String): String = runCatching {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d", app.harbor.android.i18n.I18n.locale))
}.getOrDefault(iso)
