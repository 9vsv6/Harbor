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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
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
        // Rating lives behind the star in the buttons' row now (it opens this sheet with your stars on top).
    }
    if (open) SocialReviewsDialog(repository, resolved, onOpenProfile, onClose = { open = false })
    if (rating) HarborRatingDialog(repository, resolved, onClose = { rating = false }, onSaved = { refresh++ })
}

@Composable
fun SocialReviewsDialog(
    repository: Repository,
    target: HarborReviews.Target,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    localRating: Int? = null,
    onLocalRate: ((Int?) -> Unit)? = null,
) {
    val account by repository.accounts.harbor.collectAsState()
    key(target, repository.loadedProfileId, account?.user?.id) {
        ReviewsContent(repository, target, account != null, onOpenProfile, onClose, localRating, onLocalRate)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewsContent(
    repository: Repository,
    target: HarborReviews.Target,
    signedIn: Boolean,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    localRating: Int?,
    onLocalRate: ((Int?) -> Unit)?,
) {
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
        if (onLocalRate == null) Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
        if (onLocalRate == null) {
        HorizontalDivider(color = HarborColors.EdgeSoft)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewChip(friendsTab, onClick = { friendsTab = true }, label = { Text("Friends${friends?.let { " ${it.ratings.size}" }.orEmpty()}") })
            ReviewChip(!friendsTab, onClick = { friendsTab = false }, label = { Text("Everyone${everyone?.let { " ${it.ratings.size}" }.orEmpty()}") })
        }
        HorizontalDivider(color = HarborColors.EdgeSoft)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // From the rate button: your rating and review on top, scrolling with everyone's reviews.
            if (onLocalRate != null) item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RateHeader(
                        repository, target, signedIn, localRating, onLocalRate, onClose,
                        stats = buildString {
                            append(if (friendsTab) "${rows.size} ${if (rows.size == 1) "friend" else "friends"} rated this" else "${rows.size} ${if (rows.size == 1) "rating" else "ratings"}")
                            average?.let { append(" · ${if (friendsTab) "Friends" else "Harbor users"} average · ${String.format(Locale.US, "%.1f", it)}/10") }
                        },
                        onSaved = { attempt++ },
                    )
                    HorizontalDivider(color = HarborColors.EdgeSoft)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReviewChip(friendsTab, onClick = { friendsTab = true }, label = { Text("Friends${friends?.let { " ${it.ratings.size}" }.orEmpty()}") })
                        ReviewChip(!friendsTab, onClick = { friendsTab = false }, label = { Text("Everyone${everyone?.let { " ${it.ratings.size}" }.orEmpty()}") })
                    }
                }
            }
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

/**
 * The rate button's sheet header: PC's rating-modal.tsx folded into the reviews sheet. A large poster,
 * the title, your stars under it and the review box under those, then Save. As in PC's
 * ratings/actions.ts there is one rating, kept on your Harbor account (a copy stays on this device,
 * which also sends it to Trakt/Simkl); signed out, it asks for a Harbor account like PC does.
 */
@Composable
private fun RateHeader(
    repository: Repository,
    target: HarborReviews.Target,
    signedIn: Boolean,
    localRating: Int?,
    onLocalRate: (Int?) -> Unit,
    onClose: () -> Unit,
    stats: String,
    onSaved: () -> Unit,
) {
    // Scrolling down to the reviews and back mustn't load your rating again or drop unsaved stars.
    KeepRow()
    val scope = rememberCoroutineScope()
    var existing by remember { mutableStateOf<HarborReviews.OwnRating?>(null) }
    var loaded by remember { mutableStateOf(!signedIn) }
    var score by remember { mutableDoubleStateOf(0.0) }
    var draft by remember { mutableStateOf("") }
    var spoiler by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(signedIn, attempt) {
        if (!signedIn) return@LaunchedEffect
        notice = null
        HarborReviews.attempt { HarborReviews.own(repository, target) }
            .onSuccess { mine ->
                existing = mine
                score = mine?.score ?: 0.0; draft = mine?.review.orEmpty(); spoiler = mine?.spoiler ?: false
                loaded = true
            }
            .onFailure { notice = HarborReviews.error(it) }
    }
    val dirty = score != (existing?.score ?: 0.0) || draft != existing?.review.orEmpty() || spoiler != (existing?.spoiler ?: false)
    fun save() {
        if (busy || score <= 0) return
        busy = true; notice = null
        scope.launch {
            HarborReviews.attempt { HarborReviews.save(repository, target, existing?.itemKey ?: target.itemKey, score, draft.trim(), spoiler) }
                .onSuccess {
                    existing = HarborReviews.OwnRating(existing?.itemKey ?: target.itemKey, score, draft.trim(), spoiler)
                    draft = draft.trim()
                    onLocalRate(kotlin.math.ceil(score).toInt().coerceIn(1, 10))
                    notice = "Rating saved"; onSaved()
                }
                .onFailure { notice = HarborReviews.error(it) }
            busy = false
        }
    }
    fun remove() {
        val mine = existing ?: return
        if (busy) return
        busy = true; notice = null
        scope.launch {
            HarborReviews.attempt { HarborReviews.remove(repository, mine.itemKey) }
                .onSuccess {
                    existing = null; score = 0.0; draft = ""; spoiler = false
                    onLocalRate(null)
                    notice = "Rating removed"; onSaved()
                }
                .onFailure { notice = HarborReviews.error(it) }
            busy = false
        }
    }
    Box(Modifier.fillMaxWidth()) {
        // PC title-reviews-panel.tsx: the poster faded in behind the header's end.
        target.poster?.let {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                AsyncImage(it, null, contentScale = ContentScale.Crop, alpha = 0.16f,
                    modifier = Modifier.fillMaxHeight().width(220.dp)
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.Black)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        })
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            target.poster?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(92.dp).height(138.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("SOCIAL REVIEWS", color = HarborColors.InkSubtle, fontSize = 10.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.SemiBold)
                        Text(target.title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 23.sp)
                        Text(stats, color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "Close reviews", tint = HarborColors.InkSubtle) }
                }
                if (!signedIn) {
                    // rating-modal.tsx, signed out.
                    Text("Ratings need a Harbor account", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    Text("Your Harbor account is separate from your Stremio sign in. Create one free or sign in from Settings.", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 19.sp)
                } else if (!loaded) {
                    if (notice == null) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(20.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                    else TextButton(onClick = { attempt++ }) { Text("Try again") }
                } else {
                    // Your rating: the score and stars right under the name (rating-stars.tsx, half points).
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (score == 0.0) "–" else scoreText(score), color = HarborColors.Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
                        Text("/10", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 3.dp))
                    }
                    Box(Modifier.widthIn(max = 380.dp)) { ReviewStars(score, onChange = { if (!busy) score = it }) }
                    Text(if (score > 0) "Tap a star to change, then save" else "Tap a star to rate", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    // The review, right under the stars (no button to open it).
                    app.harbor.android.ui.HTextField(draft, { if (!busy) draft = it.take(HarborReviews.REVIEW_MAX) }, Modifier.fillMaxWidth().padding(top = 4.dp),
                        label = { Text("Share your thoughts (optional)") }, minLines = 3)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ReviewChip(spoiler, onClick = { if (!busy) spoiler = !spoiler }, label = { Text("Contains spoilers") }, enabled = !busy)
                        Spacer(Modifier.weight(1f))
                        Text("${draft.length}/${HarborReviews.REVIEW_MAX}", color = HarborColors.InkSubtle, fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (existing != null) Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp))
                                .clickable(enabled = !busy, onClick = ::remove),
                            contentAlignment = Alignment.Center,
                        ) { Icon(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.ui_unrate), "Remove rating", tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp)) }
                        val enabled = !busy && score > 0 && dirty
                        Row(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(HarborColors.Ink.copy(alpha = if (enabled) 1f else 0.4f)).clickable(enabled = enabled, onClick = ::save),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(15.dp), color = HarborColors.Canvas, strokeWidth = 2.dp)
                            Text(if (existing != null) "Save changes" else "Save rating", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                notice?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.sp) }
            }
        }
    }
}
