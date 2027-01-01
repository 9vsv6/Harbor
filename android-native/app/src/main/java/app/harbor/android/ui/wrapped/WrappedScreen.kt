package app.harbor.android.ui.wrapped

import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.LibrarySkeleton
import app.harbor.android.ui.LocalBarInset
import java.time.LocalDate
import kotlinx.coroutines.CancellationException

/** Mirrors PC `src/views/wrapped.tsx`: Stats / Wrapped screen opened from the Library header. */
@Composable
fun WrappedScreen(
    repository: Repository,
    onBack: () -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val trackers by repository.trackers.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    var stats by remember(profile?.id, trackers.trakt?.accountIdentity) { mutableStateOf<WrappedStats?>(null) }
    var loading by remember(profile?.id, trackers.trakt?.accountIdentity) { mutableStateOf(true) }

    LaunchedEffect(profile?.id, trackers.trakt?.accountIdentity) {
        loading = true
        try {
            val (events, source) = WrappedEngine.collectWatchEvents(repository)
            val year = LocalDate.now().year
            val yearStats = WrappedEngine.aggregate(events, source, year)
            val resolved = if (yearStats.totalPlays == 0 && events.isNotEmpty()) {
                WrappedEngine.aggregate(events, source, null)
            } else {
                yearStats
            }
            stats = resolved
            loading = false
            if (resolved.source != WrappedSource.Empty && resolved.topTitles.isNotEmpty()) {
                val enriched = WrappedEngine.enrichTopTitles(repository, resolved.topTitles)
                stats = stats?.let { prev ->
                    prev.copy(
                        topGenres = if (enriched.genres.isNotEmpty()) enriched.genres else prev.topGenres,
                        topActors = enriched.actors,
                        posters = enriched.posters,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            stats = null
            loading = false
        }
    }

    val tablet = LocalConfiguration.current.screenWidthDp >= 720
    val side = if (tablet) 48.dp else 20.dp

    Box(
        Modifier
            .fillMaxSize()
            .harborPage()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .widthIn(max = 768.dp),
            contentPadding = PaddingValues(
                start = side,
                end = side,
                top = if (tablet) 40.dp else 24.dp,
                bottom = 56.dp + LocalBarInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onBack)
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            I18n.tr("My library"),
                            tint = HarborColors.InkSubtle,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            I18n.tr("My library").uppercase(),
                            color = HarborColors.InkSubtle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 3.sp,
                        )
                    }
                    Text(
                        "Stats",
                        color = HarborColors.Ink,
                        fontSize = if (tablet) 40.sp else 34.sp,
                        lineHeight = if (tablet) 42.sp else 36.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
                    )
                }
            }
            when {
                loading -> {
                    items(4, key = { "skel:$it" }) {
                        LibrarySkeleton(
                            Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(24.dp)),
                        )
                    }
                }
                stats == null || stats?.source == WrappedSource.Empty -> {
                    item(key = "empty") { WrappedEmpty() }
                }
                else -> {
                    val s = stats!!
                    item(key = "hero") { HeroCard(s) }
                    item(key = "highlights") { HighlightsCard(s) }
                    item(key = "split") { SplitCard(s) }
                    if (s.topTitles.isNotEmpty()) {
                        item(key = "titles") {
                            TopTitlesCard(s) { tt ->
                                onOpen(
                                    Meta(
                                        id = tt.id,
                                        type = tt.type.metaType,
                                        name = tt.title,
                                        poster = s.posters[tt.id],
                                    ),
                                )
                            }
                        }
                    }
                    if (s.topActors.isNotEmpty()) {
                        item(key = "actors") { ActorsCard(s) }
                    }
                    if (s.topGenres.isNotEmpty()) {
                        item(key = "genres") { GenresCard(s) }
                    }
                    if (s.heatmap.isNotEmpty()) {
                        item(key = "heatmap") { HeatmapCard(s) }
                    }
                }
            }
        }
    }
}
