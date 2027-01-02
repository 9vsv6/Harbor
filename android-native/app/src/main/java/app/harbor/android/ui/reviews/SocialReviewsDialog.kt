package app.harbor.android.ui.reviews

import app.harbor.android.ui.theme.DropdownMenu
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.HarborReviews
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.PagePill
import app.harbor.android.ui.settingsSwitchColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.util.Locale
import app.harbor.android.ui.theme.solid

/** The rate button's window: your own rating and review on top, then your friends' and everyone's (PC's title-reviews-panel.tsx). */
@Composable
fun SocialReviewsDialog(
    repository: Repository,
    target: HarborReviews.Target,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    onLocalRate: (Int?) -> Unit,
) {
    val account by repository.accounts.harbor.collectAsState()
    key(target, repository.loadedProfileId, account?.user?.id) {
        ReviewsContent(repository, target, account != null, onOpenProfile, onClose, onLocalRate)
    }
}

@Composable
private fun ReviewsContent(
    repository: Repository,
    target: HarborReviews.Target,
    signedIn: Boolean,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    onLocalRate: (Int?) -> Unit,
) {
    var pickedFriends by rememberSaveable { mutableStateOf<Boolean?>(null) }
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
    // Your friends first, unless none of them rated it: then everyone, rather than an empty page.
    val friendsTab = pickedFriends ?: (signedIn && friends?.ratings?.isEmpty() != true)
    val snapshot = if (friendsTab) friends else everyone
    val error = if (friendsTab) friendsError else everyoneError
    val rows = HarborReviews.sorted(snapshot?.ratings.orEmpty(), sort, withReview)
    ReviewWindow(onClose) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The poster, faint behind the top of the page.
            target.poster?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, alpha = 0.22f, modifier = Modifier.fillMaxWidth().height(220.dp))
                Box(Modifier.fillMaxWidth().height(221.dp).background(Brush.verticalGradient(listOf(HarborColors.Canvas.copy(alpha = 0.3f), HarborColors.Canvas))))
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TitleBar(target, friends, everyone, onClose)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "yours") { YourRating(repository, target, signedIn, onLocalRate, onSaved = { attempt++ }) }
                    item(key = "tabs") {
                        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PagePill("Friends", friendsTab, friends?.ratings?.size) { pickedFriends = true }
                                PagePill("Everyone", !friendsTab, everyone?.ratings?.size) { pickedFriends = false }
                            }
                            // Nothing to sort or narrow down until someone has rated it.
                            if (!snapshot?.ratings.isNullOrEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SortPill(sort) { sort = it }
                                SmallPill("With review", Icons.Outlined.ChatBubbleOutline, withReview) { withReview = !withReview }
                            }
                        }
                    }
                    if (error != null) item {
                        Message(error, "Try again") { attempt++ }
                    } else if (snapshot == null) item {
                        Row(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                            Text("Loading reviews…", color = HarborColors.InkSubtle, fontSize = 14.sp)
                        }
                    } else {
                        if (!snapshot.complete) item { Text("Some reviews may be missing on this server.", color = HarborColors.InkSubtle, fontSize = 12.sp) }
                        if (rows.isEmpty()) item {
                            Message(
                                when { friendsTab && !signedIn -> "Sign in to see what your friends think."; withReview -> "No written reviews yet."; friendsTab -> "None of your friends have rated this yet."; else -> "No one here has rated this yet." },
                                if (friendsTab) "Browse everyone" else null,
                            ) { pickedFriends = false }
                        }
                        items(rows, key = { it.author.handle.lowercase(Locale.ROOT) }) { review ->
                            SocialReviewCard(repository, review, signedIn, friendsTab || friends?.ratings?.any { it.author.handle.equals(review.author.handle, true) } == true,
                                onOpenProfile = onOpenProfile, onUpdate = { change -> update(review.author.handle, change) })
                        }
                    }
                }
            }
        }
    }
}

/** The title with what Harbor's people, and your friends, gave it on average. */
@Composable
private fun TitleBar(target: HarborReviews.Target, friends: HarborReviews.Snapshot?, everyone: HarborReviews.Snapshot?, onClose: () -> Unit) {
    fun average(of: HarborReviews.Snapshot?) = of?.ratings?.takeIf { it.isNotEmpty() }?.map { it.score }?.average()?.let { String.format(Locale.US, "%.1f", it) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        target.poster?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop,
                modifier = Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(10.dp)))
        }
        Column(Modifier.weight(1f).heightIn(min = 84.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Text(AnnotatedString(target.title), color = HarborColors.Ink, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val count = everyone?.ratings?.size ?: 0
            if (count > 0) @OptIn(ExperimentalLayoutApi::class) FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Average(Icons.Rounded.Star, average(everyone).orEmpty(), if (count == 1) "1 rating" else "$count ratings")
                average(friends)?.let { Average(Icons.Rounded.Groups, it, "Friends") }
            }
        }
        Box(Modifier.size(38.dp).glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.SurfaceSolid.copy(alpha = 0.85f), HarborColors.EdgeSoft).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, "Close reviews", tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun Average(icon: ImageVector, score: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(icon, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
        Text(score, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(label, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun Message(text: String, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (action != null) PagePill(action, false, onClick = onAction)
    }
}

@Composable
private fun SmallPill(label: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    val ink = if (on) HarborColors.OnSolid else HarborColors.InkMuted
    Row(
        Modifier.solid(CircleShape, if (on) HarborColors.Solid else HarborColors.Surface)
            .border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(15.dp))
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SortPill(sort: HarborReviews.Sort, onSort: (HarborReviews.Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SmallPill(sort.label, Icons.Rounded.SwapVert, false) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(14.dp)) {
            HarborReviews.Sort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, color = if (option == sort) HarborColors.Ink else HarborColors.InkMuted, fontSize = 14.sp, fontWeight = if (option == sort) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = { if (option == sort) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(17.dp)) },
                    onClick = { open = false; onSort(option) },
                )
            }
        }
    }
}

/**
 * Your rating (PC's rating-modal.tsx): only the stars until you pick a score, then the review box and
 * Save under them; what you saved shows as it reads, with Edit. As in PC's ratings/actions.ts there is
 * one rating, kept on your Harbor account (a copy stays on this device, which also sends it to
 * Trakt/Simkl); signed out, it asks for a Harbor account like PC does.
 */
@Composable
private fun YourRating(
    repository: Repository,
    target: HarborReviews.Target,
    signedIn: Boolean,
    onLocalRate: (Int?) -> Unit,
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
    var editing by remember { mutableStateOf(false) }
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
                    draft = draft.trim(); editing = false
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
                    editing = false; existing = null; score = 0.0; draft = ""; spoiler = false
                    onLocalRate(null)
                    notice = "Rating removed"; onSaved()
                }
                .onFailure { notice = HarborReviews.error(it) }
            busy = false
        }
    }
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().glass(shape, HarborColors.Surface, HarborColors.EdgeSoft).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!signedIn) {
            Text("Ratings need a Harbor account", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Your Harbor account is separate from your Stremio sign in. Create one free or sign in from Settings.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp)
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your rating", color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (!loaded && notice == null) CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                else if (score > 0) Row(verticalAlignment = Alignment.Bottom) {
                    Text(scoreText(score), color = HarborColors.Accent, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline())
                    Text("/10", color = HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alignByBaseline())
                }
            }
            if (!loaded) { if (notice != null) PagePill("Try again", false) { attempt++ } }
            else {
                Box(Modifier.widthIn(max = 440.dp)) { ReviewStars(score, tint = HarborColors.Accent, onChange = { if (!busy) score = it }) }
                if (score == 0.0) Text("Tap a star to rate", color = HarborColors.InkSubtle, fontSize = 13.sp)
                else if (existing != null && !dirty && !editing) {
                    if (draft.isNotBlank()) Text(AnnotatedString(draft), color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 20.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PagePill(if (draft.isBlank()) "Add a review" else "Edit", false) { editing = true; notice = null }
                        PagePill("Remove rating", false) { remove() }
                    }
                } else {
                    HTextField(draft, { if (!busy) draft = it.take(HarborReviews.REVIEW_MAX) }, Modifier.fillMaxWidth(),
                        label = { Text("Share your thoughts (optional)", fontSize = 15.sp) }, minLines = 3)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp)).toggleable(spoiler, enabled = !busy, role = Role.Switch) { spoiler = it }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Switch(spoiler, onCheckedChange = null, colors = settingsSwitchColors())
                            Text("Contains spoilers", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                        }
                        Text("${draft.length}/${HarborReviews.REVIEW_MAX}", color = HarborColors.InkSubtle, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (existing != null) Box(
                            Modifier.size(46.dp).glass(RoundedCornerShape(14.dp), HarborColors.Elevated).clickable(enabled = !busy, onClick = ::remove),
                            contentAlignment = Alignment.Center,
                        ) { Icon(painterResource(R.drawable.ui_unrate), "Remove rating", tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp)) }
                        val enabled = !busy && dirty
                        Row(
                            Modifier.weight(1f).height(46.dp)
                                .solid(RoundedCornerShape(14.dp), HarborColors.solid(if (enabled) 1f else 0.4f)).clickable(enabled = enabled, onClick = ::save),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(15.dp), color = HarborColors.OnSolid, strokeWidth = 2.dp)
                            Text(if (existing != null) "Save changes" else "Save rating", color = HarborColors.OnSolid, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            notice?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.5.sp) }
        }
    }
}
