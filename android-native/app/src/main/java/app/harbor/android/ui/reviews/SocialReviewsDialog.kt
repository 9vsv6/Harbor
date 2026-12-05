package app.harbor.android.ui.reviews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborReviews
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SocialReviewsEntry(repository: Repository, target: HarborReviews.Target, onOpenProfile: (String) -> Unit) {
    val account by repository.accounts.harbor.collectAsState()
    var open by rememberSaveable(target.itemKey) { mutableStateOf(false) }
    var rating by rememberSaveable(target.itemKey) { mutableStateOf(false) }
    var resolved by remember(target) { mutableStateOf(target) }
    var friends by remember(resolved, account?.user?.id, repository.loadedProfileId) { mutableStateOf<List<HarborReviews.Rating>>(emptyList()) }
    var own by remember(resolved, account?.user?.id, repository.loadedProfileId) { mutableStateOf<HarborReviews.OwnRating?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(target) { resolved = HarborReviews.resolveTarget(repository, target) }
    LaunchedEffect(resolved, account?.user?.id, repository.loadedProfileId, refresh) {
        if (account != null) {
            launch { HarborReviews.attempt { HarborReviews.load(repository, resolved, true) }.onSuccess { friends = it.ratings } }
            launch { HarborReviews.attempt { HarborReviews.own(repository, resolved) }.onSuccess { own = it } }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(HarborColors.Elevated.copy(alpha = 0.85f))
            .border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable { open = true }.padding(horizontal = 18.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (friends.isEmpty()) Icon(Icons.Outlined.ChatBubbleOutline, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
            else Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                friends.take(3).forEach { r ->
                    Box(Modifier.size(30.dp).clip(CircleShape).background(HarborColors.Raised).border(2.dp, HarborColors.Surface, CircleShape), contentAlignment = Alignment.Center) {
                        Text(r.author.name.take(1).uppercase(), color = HarborColors.Ink, fontSize = 12.sp)
                        AsyncImage(r.author.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            Text(when (friends.size) { 0 -> "See reviews"; 1 -> "1 friend rated this"; else -> "${friends.size} friends rated this" },
                color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(onClick = { rating = true }, contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
            Text(own?.let { "★ ${scoreText(it.score)}" } ?: "☆ Rate", color = HarborColors.Ink)
        }
    }
    if (open) SocialReviewsDialog(repository, resolved, onOpenProfile, onClose = { open = false })
    if (rating) HarborRatingDialog(repository, resolved, onClose = { rating = false }, onSaved = { refresh++ })
}

@Composable
fun SocialReviewsDialog(repository: Repository, target: HarborReviews.Target, onOpenProfile: (String) -> Unit, onClose: () -> Unit) {
    val account by repository.accounts.harbor.collectAsState()
    key(target, repository.loadedProfileId, account?.user?.id) {
        ReviewsContent(repository, target, account != null, onOpenProfile, onClose)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewsContent(repository: Repository, target: HarborReviews.Target, signedIn: Boolean, onOpenProfile: (String) -> Unit, onClose: () -> Unit) {
    var friendsTab by rememberSaveable { mutableStateOf(signedIn) }
    var sort by rememberSaveable { mutableStateOf(HarborReviews.Sort.RECENT) }
    var withReview by rememberSaveable { mutableStateOf(false) }
    var friends by remember { mutableStateOf<HarborReviews.Snapshot?>(null) }
    var everyone by remember { mutableStateOf<HarborReviews.Snapshot?>(null) }
    var friendsError by remember { mutableStateOf<String?>(null) }
    var everyoneError by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(target, attempt) {
        friends = null; everyone = null; friendsError = null; everyoneError = null
        launch { HarborReviews.attempt { HarborReviews.load(repository, target, true) }.onSuccess { friends = it }.onFailure { friendsError = HarborReviews.error(it) } }
        launch { HarborReviews.attempt { HarborReviews.load(repository, target, false) }.onSuccess { everyone = it }.onFailure { everyoneError = HarborReviews.error(it) } }
    }
    fun update(handle: String, change: (HarborReviews.Rating) -> HarborReviews.Rating) {
        friends = friends?.let { it.copy(ratings = it.ratings.map { r -> if (r.author.handle == handle) change(r) else r }) }
        everyone = everyone?.let { it.copy(ratings = it.ratings.map { r -> if (r.author.handle == handle) change(r) else r }) }
    }
    val snapshot = if (friendsTab) friends else everyone
    val error = if (friendsTab) friendsError else everyoneError
    val rows = HarborReviews.sorted(snapshot?.ratings.orEmpty(), sort, withReview)
    val average = snapshot?.ratings?.takeIf { it.isNotEmpty() }?.map { it.score }?.average()
    ReviewWindow(onClose) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            target.poster?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.width(48.dp).height(72.dp).clip(RoundedCornerShape(8.dp))) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("SOCIAL REVIEWS", color = HarborColors.InkSubtle, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold)
                Text(target.title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                Text(buildString {
                    append(if (friendsTab) "${rows.size} ${if (rows.size == 1) "friend" else "friends"} rated this" else "${rows.size} ${if (rows.size == 1) "rating" else "ratings"}")
                    average?.let { append(" · ${if (friendsTab) "Friends" else "Harbor users"} average score · ${String.format(Locale.US, "%.1f", it)}/10") }
                }, color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close reviews", tint = HarborColors.InkSubtle) }
        }
        HorizontalDivider(color = HarborColors.EdgeSoft)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewChip(friendsTab, onClick = { friendsTab = true }, label = { Text("Friends${friends?.let { " ${it.ratings.size}" }.orEmpty()}") })
            ReviewChip(!friendsTab, onClick = { friendsTab = false }, label = { Text("Everyone${everyone?.let { " ${it.ratings.size}" }.orEmpty()}") })
        }
        HorizontalDivider(color = HarborColors.EdgeSoft)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SORT BY", color = HarborColors.InkSubtle, fontSize = 10.sp, letterSpacing = 1.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        HarborReviews.Sort.entries.forEach { option ->
                            ReviewChip(sort == option, onClick = { sort = option }, label = { Text(option.label, fontSize = 12.sp) })
                        }
                    }
                    ReviewChip(withReview, onClick = { withReview = !withReview }, label = { Text("With review") }, leadingIcon = {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, modifier = Modifier.size(14.dp))
                    })
                }
            }
            if (error != null) item {
                Text(error, color = HarborColors.InkMuted)
                TextButton(onClick = { attempt++ }) { Text("Try again") }
            } else if (snapshot == null) item {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                    Text("Loading reviews…", color = HarborColors.InkSubtle)
                }
            } else {
                if (!snapshot.complete) item { Text("Some reviews may be missing on this server.", color = HarborColors.InkSubtle, fontSize = 12.sp) }
                if (rows.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when { withReview -> "No written reviews yet."; friendsTab && !signedIn -> "Sign in to see what your friends think."; friendsTab -> "None of your friends have rated this yet."; else -> "No one here has rated this yet." }, color = HarborColors.InkMuted)
                        if (friendsTab) TextButton(onClick = { friendsTab = false }) { Text("Browse everyone") }
                    }
                }
                items(rows, key = { it.author.handle.lowercase(Locale.ROOT) }) { review ->
                    SocialReviewCard(repository, review, signedIn, friendsTab || friends?.ratings?.any { it.author.handle.equals(review.author.handle, true) } == true,
                        onOpenProfile = onOpenProfile, onUpdate = { change -> update(review.author.handle, change) })
                }
            }
        }
    }
}
