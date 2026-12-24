package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Close
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AniList
import app.harbor.android.data.Letterboxd
import app.harbor.android.data.LetterboxdSession
import kotlinx.coroutines.launch
import java.util.Locale

private val LetterboxdAmber = Color(0xFFFCD34D)
private val LetterboxdRose = Color(0xFFFECDD3)
private val AniListBlue = Color(0xFF02A9FF)

/** views/detail/letterboxd-panel.tsx: Full mode badges, actions and the expandable half-star rater. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LetterboxdAccountPanel(session: LetterboxdSession, imdb: String, side: Dp) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var status by remember(imdb, session.userId) { mutableStateOf<Letterboxd.FilmStatus?>(null) }
    var unavailable by remember(imdb, session.userId) { mutableStateOf(false) }
    var busy by remember(imdb, session.userId) { mutableStateOf<String?>(null) }
    var showRater by remember(imdb, session.userId) { mutableStateOf(false) }
    var pending by remember(imdb, session.userId) { mutableStateOf<Double?>(null) }
    LaunchedEffect(imdb, session.userId) {
        try {
            status = Letterboxd.status(session, imdb)
            unavailable = status == null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { unavailable = true }
    }
    fun rate(rating: Double?) {
        val current = status ?: return
        val url = current.rateUrl ?: return
        if (busy != null) return
        busy = "rate"
        status = current.copy(userRating = rating)
        showRater = false
        pending = null
        scope.launch { try { Letterboxd.rate(url, rating) } finally { busy = null } }
    }
    fun toggle(key: String, url: String?, current: Boolean, change: (Boolean) -> Letterboxd.FilmStatus) {
        if (url == null || busy != null) return
        busy = key
        status = change(!current)
        scope.launch { try { Letterboxd.toggle(url, !current) } finally { busy = null } }
    }
    Column(
        Modifier.padding(horizontal = side).widthIn(max = 900.dp).fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (unavailable) {
            Text("Letterboxd unavailable right now.", color = HarborColors.InkSubtle, fontSize = 13.sp)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = LetterboxdAmber, modifier = Modifier.size(16.dp))
                    Text("Letterboxd", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f))
                        .clickable { uri.openUri(status?.letterboxdUrl ?: "https://letterboxd.com/imdb/$imdb/") }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Open on Letterboxd", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.InkMuted, modifier = Modifier.size(11.dp))
                }
            }
            val s = status
            if (s == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkSubtle, strokeWidth = 2.dp)
                    Text("Loading Letterboxd…", color = HarborColors.InkSubtle, fontSize = 13.sp)
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.communityRating?.let { RatingBadge("Avg ★ %.1f".format(Locale.US, it), HarborColors.InkMuted) }
                    RatingBadge(s.userRating?.let { "You ★ %.1f".format(Locale.US, it) } ?: "Not rated", if (s.userRating != null) LetterboxdAmber else HarborColors.InkMuted)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip(Icons.Rounded.Star, s.userRating?.let { "%.1f — Change".format(Locale.US, it) } ?: "Rate", s.userRating != null, LetterboxdAmber, busy == null && s.rateUrl != null) {
                        showRater = !showRater
                        pending = s.userRating
                    }
                    ActionChip(Icons.Rounded.Visibility, if (s.watched) "Watched" else "Mark watched", s.watched, Success, busy == null && s.watchedUrl != null) {
                        toggle("watched", s.watchedUrl, s.watched) { s.copy(watched = it) }
                    }
                    ActionChip(if (s.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (s.liked) "Liked" else "Like", s.liked, LetterboxdRose, busy == null && s.likedUrl != null) {
                        toggle("liked", s.likedUrl, s.liked) { s.copy(liked = it) }
                    }
                    ActionChip(if (s.inWatchlist) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (s.inWatchlist) "In Watchlist" else "Watchlist", s.inWatchlist, Success, busy == null && s.watchlistUrl != null) {
                        toggle("watchlist", s.watchlistUrl, s.inWatchlist) { s.copy(inWatchlist = it) }
                    }
                }
                if (showRater) Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Canvas).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Rate this film", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        androidx.compose.material3.IconButton(onClick = { showRater = false; pending = s.userRating }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                        }
                    }
                    StarPicker(pending ?: s.userRating, busy == null) { pending = it; rate(it) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pending?.let { "%.1f".format(Locale.US, it) } ?: "—", color = LetterboxdAmber, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("out of 5", color = HarborColors.InkSubtle, fontSize = 12.sp)
                        if (s.userRating != null) HLinkButton(onClick = { rate(null) }) { Text("Remove rating") }
                        HButton(enabled = busy == null && pending != null, onClick = { pending?.let(::rate) }) { Text("Submit") }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingBadge(label: String, tint: Color) {
    Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(CircleShape).background(tint.copy(alpha = 0.1f))
            .border(1.dp, tint.copy(alpha = 0.3f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
}

/** Each 44 dp target is split into half and full ratings, as the PC Letterboxd rater. */
@Composable
private fun StarPicker(rating: Double?, enabled: Boolean, onRate: (Double?) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val targetSize = ((maxWidth - 24.dp) / 5).coerceAtMost(44.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { star ->
                val icon = when {
                    rating == null -> Icons.Rounded.StarBorder
                    rating >= star -> Icons.Rounded.Star
                    rating >= star - 0.5 -> Icons.AutoMirrored.Rounded.StarHalf
                    else -> Icons.Rounded.StarBorder
                }
                Box(Modifier.size(targetSize)) {
                    Icon(icon, null, tint = if (rating != null && rating >= star - 0.5) LetterboxdAmber else HarborColors.InkSubtle.copy(alpha = 0.5f), modifier = Modifier.size(28.dp).align(Alignment.Center))
                    Row(Modifier.matchParentSize()) {
                        Box(Modifier.weight(1f).size(targetSize).semantics { contentDescription = app.harbor.android.i18n.I18n.tr("${star - 0.5} stars") }.clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button) { onRate(star - 0.5) })
                        Box(Modifier.weight(1f).size(targetSize).semantics { contentDescription = app.harbor.android.i18n.I18n.tr("$star stars") }.clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button) { onRate(star.toDouble()) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionChip(icon: ImageVector, label: String, on: Boolean, tint: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (on) tint.copy(alpha = 0.1f) else HarborColors.Canvas.copy(alpha = 0.4f))
            .border(1.dp, if (on) tint.copy(alpha = 0.3f) else HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = if (on) tint else HarborColors.InkMuted, modifier = Modifier.size(14.dp))
        Text(label, color = if (on) tint else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
    }
}
/** Harbor's AniList comments: the anime's forum threads, blurred until tapped when asked. */
@Composable
fun AniListThreadsSection(threads: List<AniList.Thread>, link: String, side: Dp) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(AniListBlue))
            Text("AniList comments", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("${threads.size}", color = HarborColors.InkMuted, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable { uri.openUri(link) }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Open on anilist", color = HarborColors.InkMuted, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
            }
        }
        val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        (if (showAll) threads else threads.take(4)).forEach { t ->
            ReviewCard(
                name = t.user,
                avatar = t.avatar,
                badge = null,
                kind = t.title,
                text = t.body.ifBlank { t.title },
                spoiler = false,
                likes = 0,
                replies = t.replies,
                date = t.createdAt.takeIf { it > 0 }?.let { dates.format(java.util.Date(it)) },
                onOpen = t.url.takeIf { it.isNotEmpty() }?.let { url -> { uri.openUri(url) } },
                blurred = HarborDisplay.settings.anilistBlurComments,
                openLabel = "Read on AniList",
            )
        }
        if (threads.size > 4) {
            Text(
                if (showAll) "Show fewer" else "Show all ${threads.size}",
                color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { showAll = !showAll }.padding(vertical = 6.dp, horizontal = 2.dp),
            )
        }
    }
}
