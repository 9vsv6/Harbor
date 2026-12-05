package app.harbor.android.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun ProfileMainCards(p: HarborProfile.Summary, actor: ProfileAccount, liveVersion: Int, onEdit: (String) -> Unit,
    onRatings: () -> Unit, onImport: () -> Unit, onPatch: (HarborProfile.Summary) -> Unit) {
    var badges by remember(p.handle) { mutableStateOf<List<HarborProfile.Badge>>(emptyList()) }
    var activity by remember(p.handle) { mutableStateOf<List<HarborProfile.Activity>>(emptyList()) }
    var error by remember(p.handle) { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(p.handle, actor, reload, liveVersion, p.cardLayout) {
        error = null
        if ("badges" !in p.cardLayout.hidden) launch {
            profileResult { actor.read { HarborProfile.badges(p.handle, it) } }.onSuccess { badges = it }.onFailure { error = "Could not load badges. Try again." }
        }
        if ("activity" !in p.cardLayout.hidden && (p.activityPublic || p.isOwner)) launch {
            profileResult { actor.read { HarborProfile.activity(p.handle, it) } }.onSuccess { activity = it }.onFailure { error = "Could not load recent activity. Try again." }
        }
    }
    val defaults = listOf("about", "ratings", "showcase", "badges", "activity")
    val order = (p.cardLayout.order + defaults).distinct().filter { it in defaults && it !in p.cardLayout.hidden }
    order.forEach { card -> when (card) {
        "about" -> ProfileCard("About") {
            if (p.description.isNotBlank()) SelectionContainer { Text(profileBbcode(p.description), color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp) }
            else if (p.isOwner) ProfileDashedBox(Modifier.clip(RoundedCornerShape(6.dp)).clickable { onEdit("General") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Edit, null, tint = HarborColors.InkMuted, modifier = Modifier.size(16.dp))
                    Text("Write something about yourself", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
            } else Text("This user hasn't written anything yet", color = HarborColors.InkSubtle, fontSize = 13.sp)
        }
        "ratings" -> if (p.isOwner || (p.ratings?.count ?: 0) > 0) ProfileCard("Ratings", action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.isOwner) TextButton(onClick = onImport, contentPadding = PaddingValues(4.dp)) {
                    Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp)); Text("Import", fontSize = 12.5.sp)
                }
                if ((p.ratings?.count ?: 0) > 0) TextButton(onClick = onRatings, contentPadding = PaddingValues(4.dp)) {
                    Text("View all", fontSize = 12.5.sp)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(14.dp))
                }
            }
        }) {
            val r = p.ratings
            if (r == null || r.count == 0) Text("Rate movies, shows, anime, and manga to build your ratings", color = HarborColors.InkSubtle, fontSize = 13.sp)
            else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Ink, modifier = Modifier.size(18.dp))
                    Text("%.1f".format(Locale.US, r.avg), color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("avg", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("${r.count} ratings", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
                val state = rememberLazyListState()
                val scope = rememberCoroutineScope()
                Box {
                    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 32.dp)) {
                        items(r.recent, key = { it.itemKey }) { RatingPoster(it) }
                    }
                    if (state.canScrollForward) FilledIconButton(onClick = {
                        scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex + 3).coerceAtMost(r.recent.lastIndex)) }
                    }, modifier = Modifier.align(Alignment.CenterEnd).size(32.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = HarborColors.Elevated)) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next ratings", tint = HarborColors.Ink)
                    }
                }
            }
        }
        "showcase" -> ProfileShowcase(p, actor, onPatch)
        "badges" -> if (badges.isNotEmpty()) ProfileCard("Badges") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) { items(badges, key = { it.id }) { badge ->
                var expanded by remember { mutableStateOf(false) }
                Column(Modifier.width(88.dp).clickable { expanded = !expanded }, horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(HarborProfile.image(badge.iconUrl), badge.name, modifier = Modifier.size(48.dp))
                    Text(badge.name, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 2)
                    Text(badge.tier, color = HarborColors.Accent, fontSize = 11.sp)
                    if (expanded) Text(badge.description, color = HarborColors.InkMuted, fontSize = 11.sp)
                }
            } }
        }
        "activity" -> if (activity.isNotEmpty() && (p.activityPublic || p.isOwner)) ProfileCard("Recent activity") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(activity, key = { it.id }) { item ->
                Column(Modifier.width(104.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    AsyncImage(HarborProfile.image(item.posterUrl), item.title, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                    Text(item.kind.replaceFirstChar { it.uppercase() } + (item.rating?.let { " · ${profileRatingScore(it)}/10" } ?: ""), color = HarborColors.InkSubtle, fontSize = 11.sp)
                    Text(item.title, color = HarborColors.Ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    item.subtitle?.let { Text(it, color = HarborColors.InkMuted, fontSize = 11.sp, maxLines = 2) }
                    Text(profileDate(item.at), color = HarborColors.InkSubtle, fontSize = 11.sp)
                }
            } }
        }
    } }
    if (error != null) { ProfileError(error); ProfileAction("Retry") { reload++ } }
}

internal fun profileRatingScore(score: Double): String = if (score % 1.0 == 0.0) score.toInt().toString() else "%.1f".format(Locale.US, score)

@Composable
private fun ProfileShowcase(p: HarborProfile.Summary, actor: ProfileAccount, onPatch: (HarborProfile.Summary) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var themes by remember { mutableStateOf<List<HarborProfile.Theme>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(picking, actor, retry) {
        if (picking) {
            themes = null; error = null
            profileResult { actor.write { HarborProfile.themes(it) } }.onSuccess { themes = it }.onFailure { themes = emptyList(); error = "Could not load your themes" }
        }
    }
    fun feature(id: String?) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            profileResult { actor.write { HarborProfile.featureTheme(id, it) } }.onSuccess { onPatch(it); picking = false }.onFailure { error = "Could not update showcase" }
            busy = false
        }
    }
    ProfileCard("Showcase", action = {
        if (p.isOwner) ProfileIconAction(if (picking) "Close" else "Feature a theme", Icons.Rounded.Edit, compact = true, enabled = !busy) { picking = !picking }
    }) {
        val item = p.showcase
        if (item == null && p.isOwner) ProfileDashedBox(Modifier.padding(vertical = 8.dp)) {
            Spacer(Modifier.height(20.dp))
            Text("Nothing on display yet", color = HarborColors.InkMuted, fontSize = 14.sp)
            Text("A favorite title or one of your themes will appear here", color = HarborColors.InkSubtle, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
        } else if (item == null) Text("This user hasn't set a showcase", color = HarborColors.InkSubtle, fontSize = 13.sp)
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(HarborProfile.image(item.posterUrl), item.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(if (item.kind == "theme") 144.dp else 96.dp)
                        .height(if (item.kind == "theme") 90.dp else 144.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Elevated))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(when (item.kind) { "theme" -> "THEME"; "favorite" -> "ALL-TIME FAVORITE"; "top-genre" -> "MOST WATCHED GENRE"; else -> "PINNED" }, color = HarborColors.Accent, fontSize = 11.sp)
                    Text(item.title, color = HarborColors.Ink, fontSize = 19.sp)
                    item.caption?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 2) }
                    if (item.kind == "theme") Text("${item.downloads} downloads" + if (item.ratingCount > 0) "  ★ ${item.ratingAvg}" else "", color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
            if (p.isOwner) ProfileAction("Remove from showcase", !busy) { feature(null) }
        }
        if (picking) {
            if (themes == null) CircularProgressIndicator(Modifier.size(20.dp))
            else if (themes!!.isEmpty() && error == null) Text("No approved themes yet", color = HarborColors.InkSubtle, fontSize = 13.sp)
            themes.orEmpty().forEach { theme ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) { feature(theme.id) }.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(HarborProfile.image(theme.cover), null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(4.dp)).background(HarborColors.Raised))
                    Column(Modifier.weight(1f)) {
                        Text(theme.name, color = HarborColors.Ink, fontSize = 13.5.sp)
                        Text("${theme.downloads} downloads", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                    }
                }
            }
        }
        ProfileError(error)
        if (error != null && picking) ProfileAction("Retry", !busy) { retry++ }
    }
}
