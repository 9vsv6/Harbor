package app.harbor.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.HarborApp
import app.harbor.android.R
import app.harbor.android.data.AnimeInfo
import app.harbor.android.data.CardIds
import app.harbor.android.data.HarborImdb
import app.harbor.android.data.Mdblist
import app.harbor.android.data.Meta
import app.harbor.android.data.Omdb
import app.harbor.android.data.ProviderKey
import app.harbor.android.data.SimklCards
import app.harbor.android.data.Tmdb
import app.harbor.android.data.TvScores
import app.harbor.android.i18n.Text
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * PC's score strip (card-score-stack.tsx) on phone and tablet posters: one plate at the bottom end,
 * scores joined by faint dots, each with its service's mark, in PC's order, at most three, shrunk
 * like PC when more are on. The sources are the Scores chips in Settings › Cards.
 */
@Composable
internal fun CardScoreStrip(meta: Meta, modifier: Modifier = Modifier) {
    val display = HarborDisplay.settings
    if (!display.showRatingBadge) return
    val repository = (LocalContext.current.applicationContext as HarborApp).repository
    val keys by repository.providerKeys.collectAsState()
    val omdb by repository.omdbKey.collectAsState()
    val tmdb = HarborDisplay.tmdbKey
    val enabled = display.tvScoreSources.let { if (display.showSimklBadge) it else it - "simkl" }
    val anime = meta.id.substringBefore(':') in AnimeIdPrefixes
    val known = remember(meta.id, meta.type) { if (anime) AnimeInfo.cachedImdb(meta.id) else CardIds.knownImdb(meta) }
    // Seeded from what is cached, so a card scrolled back into view draws its scores at once.
    val scores = remember(meta.id, meta.type) {
        mutableStateMapOf<String, String>().apply {
            val own = meta.imdbRating?.takeIf { it.toDoubleOrNull()?.let { n -> n > 0 && n <= 10 } == true }
            if (anime) own?.let { put("mal", it) } else (own ?: known?.let { CardIds.knownRating(it) })?.let { put("imdb", it) }
            known?.let { SimklCards.cached(it) }?.let { put("simkl", Math.round(it).toString()) }
        }
    }
    LaunchedEffect(meta.id, meta.type, enabled, keys, omdb, tmdb) {
        if (enabled.isEmpty()) return@LaunchedEffect
        val imdb = known ?: runCatching {
            if (anime) AnimeInfo.imdbFor(meta.id) else CardIds.imdbFor(meta, tmdb)
        }.getOrNull() ?: return@LaunchedEffect
        coroutineScope {
            // IMDb: Harbor's IMDb service first, then Cinemeta (PC's order). An anime's IMDb id is its
            // whole show, so its card keeps MyAnimeList's score instead.
            if (!anime && "imdb" in enabled) launch {
                (HarborImdb.title(imdb) ?: scores["imdb"] ?: CardIds.cinemetaRating(imdb, meta.type))?.let { scores["imdb"] = it }
            }
            if (!anime && "tmdb" in enabled && tmdb != null) launch {
                Tmdb.cardVote(tmdb, imdb, meta.type)?.let { scores["tmdb"] = it }
            }
            if ("simkl" in enabled && scores["simkl"] == null) launch {
                SimklCards.score(imdb)?.let { scores["simkl"] = Math.round(it).toString() }
            }
            val key = omdb
            if (!anime && key != null && enabled.any { it == "rt" || it == "metacritic" }) launch {
                Omdb.scores(key, imdb).forEach { s ->
                    when (s.source) {
                        "Rotten Tomatoes" -> scores["rt"] = s.value.removeSuffix("%")
                        "Metacritic" -> if (scores["metacritic"] == null) scores["metacritic"] = s.value
                    }
                }
            }
            val mdb = keys[ProviderKey.MDBLIST]
            if (!anime && mdb != null && enabled.any { it in setOf("audience", "metacritic", "letterboxd", "mdblist", "trakt") }) launch {
                Mdblist.scores(mdb, imdb, meta.type)?.let { m ->
                    m.rtAudience?.let { scores["audience"] = String.format(Locale.US, "%.0f", it) }
                    m.metacritic?.let { scores["metacritic"] = String.format(Locale.US, "%.0f", it) }
                    m.letterboxd?.let { scores["letterboxd"] = String.format(Locale.US, "%.1f", it / 2) }
                    m.score?.let { scores["mdblist"] = String.format(Locale.US, "%.0f", it) }
                    m.trakt?.let { scores["trakt"] = String.format(Locale.US, "%.0f", it) }
                }
            }
        }
    }
    // PC's order: the title's main score (MAL for anime, else IMDb), TMDB, Simkl, then the critics.
    val order = listOf("mal", "imdb", "tmdb", "simkl", "rt", "audience", "metacritic", "letterboxd", "mdblist", "trakt")
    val shown = order.filter { it in enabled && scores[it] != null }.take(CardBadgeLimit)
    if (shown.isEmpty()) return
    val scale = TvScores.scale(shown.size, display.tvScaleScoreBadges)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 1f) }
            .background(HarborColors.Canvas.copy(alpha = 0.95f), StripShape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        shown.forEachIndexed { i, source ->
            if (i > 0) Text("·", color = HarborColors.Ink.copy(alpha = 0.3f), fontSize = 10.sp)
            ScoreItem(source, scores.getValue(source))
        }
    }
}

/** PC shows at most three scores on a card (cardBadgeLimit). */
private const val CardBadgeLimit = 3
private val StripShape = RoundedCornerShape(6.dp)
private val MarkShape = RoundedCornerShape(2.dp)

@Composable
private fun ScoreItem(source: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val number = value.toDoubleOrNull()
        when (source) {
            "imdb" -> Box(Modifier.background(Color(0xFFF5C518), MarkShape).padding(horizontal = 2.5.dp)) {
                Text("IMDb", color = Color.Black, fontSize = 7.sp, fontWeight = FontWeight.Black)
            }
            "mal" -> Image(painterResource(R.drawable.score_mal), "MyAnimeList", Modifier.height(9.dp),
                colorFilter = ColorFilter.tint(HarborColors.InkMuted))
            "tmdb" -> Text("TMDB", color = Color(0xFF01B4E4), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
            "rt" -> Image(painterResource(if ((number ?: 0.0) >= 60) R.drawable.score_rt_fresh else R.drawable.score_rt_rotten), "Rotten Tomatoes", Modifier.size(11.dp))
            "audience" -> Image(painterResource(R.drawable.score_popcorn), "Audience score", Modifier.size(11.dp),
                colorFilter = ColorFilter.tint(if ((number ?: 0.0) >= 60) HarborColors.Accent else HarborColors.InkMuted))
            "metacritic" -> Box(
                Modifier.background(
                    when { (number ?: 0.0) >= 61 -> Color(0xFF10B981); (number ?: 0.0) >= 40 -> Color(0xFFF59E0B); else -> Color(0xFFEF4444) },
                    MarkShape,
                ).padding(horizontal = 2.dp),
            ) { Text(value, color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold) }
            "letterboxd" -> Image(painterResource(R.drawable.logo_letterboxd_card), "Letterboxd", Modifier.size(11.dp).clip(MarkShape))
            "mdblist" -> Image(painterResource(R.drawable.logo_mdblist_card), "MDBList", Modifier.size(11.dp).clip(MarkShape))
            "trakt" -> Image(painterResource(R.drawable.logo_trakt), "Trakt", Modifier.size(11.dp).clip(MarkShape))
            "simkl" -> Image(painterResource(R.drawable.logo_simkl), "Simkl", Modifier.size(11.dp).clip(MarkShape))
        }
        // Metacritic's number sits in its box; the rest follow their mark.
        if (source != "metacritic") Text(
            when (source) { "rt", "audience", "trakt" -> "$value%"; else -> value },
            color = HarborColors.Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}
