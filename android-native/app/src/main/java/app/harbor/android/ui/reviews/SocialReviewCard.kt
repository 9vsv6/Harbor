package app.harbor.android.ui.reviews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborReviews
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HTextField
import kotlinx.coroutines.launch

@Composable
internal fun SocialReviewCard(
    repository: Repository, review: HarborReviews.Rating, signedIn: Boolean, isFriend: Boolean,
    onOpenProfile: (String) -> Unit, onUpdate: ((HarborReviews.Rating) -> HarborReviews.Rating) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var overflow by remember(review.text) { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    var thread by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    KeepRow(thread || expanded || revealed || busy)
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape)) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReviewAvatar(review.author, 42.dp, onOpenProfile)
                Column(Modifier.weight(1f).clickable { onOpenProfile(review.author.handle) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(AnnotatedString(review.author.name), color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (review.author.verified) Icon(Icons.Rounded.Verified, "Verified", tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                        if (isFriend) Text("Friend", color = HarborColors.InkMuted, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Elevated).padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                    Text(AnnotatedString(listOf("@${review.author.handle}", reviewTime(review.at)).filter { it.isNotEmpty() }.joinToString(" · ")), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    review.match?.let { Text("${scoreText(it)}% match", color = HarborColors.Accent, fontSize = 12.sp) }
                }
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated).padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(15.dp))
                    Text(scoreText(review.score), color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            review.text?.let { text ->
                val hidden = !revealed && (review.spoiler || HarborDisplay.settings.blurComments)
                Box(Modifier.fillMaxWidth().heightIn(min = if (hidden) 44.dp else 0.dp).clip(RoundedCornerShape(8.dp))) {
                    // Blur is unavailable before Android 12, so hidden content uses a neutral placeholder.
                    Text(if (hidden) "•••• ••••••• ••••• ••••••••  ".repeat(5) else text, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 21.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!hidden && !expanded) overflow = it.hasVisualOverflow },
                        modifier = if (hidden) Modifier.blur(8.dp).clearAndSetSemantics {} else Modifier)
                    if (hidden) Box(Modifier.matchParentSize().heightIn(min = 44.dp).background(HarborColors.Canvas.copy(alpha = 0.8f))
                        .clickable { revealed = true }.padding(8.dp), contentAlignment = Alignment.Center) {
                        Text(if (review.spoiler) "Contains spoilers — show review" else "Show review", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if ((text.length > 320 || overflow || expanded) && !hidden) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "Show less" else "Read more", fontSize = 12.sp, color = HarborColors.InkSubtle)
                }
            }
        }
        Row(Modifier.padding(start = 2.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !busy, onClick = {
                if (!signedIn) { error = "Sign in to like reviews."; return@TextButton }
                val id = review.id ?: run { error = "Likes are unavailable on this server."; return@TextButton }
                busy = true; error = null
                scope.launch {
                    HarborReviews.attempt {
                        HarborReviews.session(repository) { token -> HarborSocial.like(id, !review.liked, checkNotNull(token)) }
                    }.onSuccess { (liked, count) -> onUpdate { it.copy(liked = liked, likes = count) } }
                        .onFailure { error = HarborReviews.error(it) }
                    busy = false
                }
            }) {
                Icon(if (review.liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                    if (review.liked) "Remove like" else "Like this review", tint = if (review.liked) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                Text(" ${review.likes}", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            TextButton(onClick = { thread = !thread }) {
                Icon(Icons.Outlined.ChatBubbleOutline, if (thread) "Hide comments" else "Show comments", tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                Text(" ${review.comments}", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = HarborColors.InkSubtle)
        }
        error?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) }
        if (thread) {
            HorizontalDivider(color = HarborColors.EdgeSoft)
            if (review.id == null) Text("Review comments are unavailable on this server.", color = HarborColors.InkSubtle, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
            else ReviewDiscussion(repository, review.id, signedIn, onOpenProfile, onCount = { count -> onUpdate { it.copy(comments = count) } })
        }
    }
}

@Composable
private fun ReviewDiscussion(repository: Repository, reviewId: String, signedIn: Boolean, onOpenProfile: (String) -> Unit, onCount: (Int) -> Unit) {
    var comments by remember { mutableStateOf<List<HarborSocial.Comment>>(emptyList()) }
    var next by remember { mutableStateOf<String?>(null) }
    var total by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<HarborSocial.Comment?>(null) }
    val currentCount by rememberUpdatedState(onCount)
    val scope = rememberCoroutineScope()
    suspend fun load(more: Boolean) {
        if (loading) return
        loading = true; error = null
        HarborReviews.attempt { HarborReviews.session(repository) { token -> HarborSocial.comments(reviewId, if (more) next else null, token) } }
            .onSuccess { page ->
                comments = ((if (more) comments else emptyList()) + page.comments).distinctBy { it.id }
                if (more && next != null && page.next == next) {
                    next = null; error = "Harbor repeated a comments page. Reopen the thread to retry."
                } else next = page.next
                total = page.total; loaded = true; currentCount(total)
            }.onFailure { error = HarborReviews.error(it) }
        loading = false
    }
    LaunchedEffect(reviewId) { load(false) }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HarborColors.InkSubtle)
        if (loaded && comments.isEmpty()) Text("No comments yet on this review.", color = HarborColors.InkSubtle, fontSize = 12.sp)
        HarborReviewThreads.rows(comments).forEach { (comment, depth) ->
            Column(Modifier.padding(start = (depth.coerceAtMost(4) * 12).dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    comment.author?.let { ReviewAvatar(it, 24.dp, onOpenProfile) }
                    Text(comment.author?.name ?: "Member", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).clickable(enabled = comment.author != null) { comment.author?.let { onOpenProfile(it.handle) } })
                    Text(reviewTime(comment.at) + if (comment.edited) " · edited" else "", color = HarborColors.InkSubtle, fontSize = 10.sp)
                }
                Text(comment.body, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp)
                if (signedIn) TextButton(onClick = { replyTo = if (replyTo?.id == comment.id) null else comment }, enabled = !sending, contentPadding = PaddingValues(0.dp)) {
                    Text(if (replyTo?.id == comment.id) "Cancel reply" else "Reply", fontSize = 11.sp, color = HarborColors.InkSubtle)
                }
            }
        }
        error?.let {
            Text(it, color = HarborColors.InkMuted, fontSize = 12.sp)
            if (!loaded) TextButton(onClick = { scope.launch { load(false) } }, enabled = !loading) { Text("Try again") }
        }
        if (next != null) TextButton(enabled = !loading, onClick = { scope.launch { load(true) } }) { Text("Show more comments") }
        if (signedIn) {
            replyTo?.let { parent -> TextButton(enabled = !sending, onClick = { replyTo = null }) { Text("Replying to ${parent.author?.name ?: "comment"} · Cancel", fontSize = 12.sp) } }
            HTextField(draft, { draft = it.take(HarborReviews.COMMENT_MAX) }, Modifier.fillMaxWidth(),
                label = { Text(if (replyTo != null) "Write a reply" else "Leave a comment on this review") })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${draft.length}/${HarborReviews.COMMENT_MAX}", color = HarborColors.InkSubtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
                TextButton(enabled = loaded && !loading && !sending && draft.isNotBlank(), onClick = {
                    HarborReviewThreads.commentIssue(draft)?.let { error = it; return@TextButton }
                    sending = true; error = null
                    // What was posted: typing on while it sends neither changes the post nor is wiped by it.
                    val text = draft.trim()
                    val parent = replyTo?.id
                    scope.launch {
                        HarborReviews.attempt {
                            HarborReviews.session(repository) { token ->
                                HarborSocial.postComment(reviewId, text, parent, checkNotNull(token)) ?: error("Unreadable comment")
                            }
                        }.onSuccess { created ->
                            comments = (listOf(created) + comments).distinctBy { it.id }; total++; currentCount(total)
                            if (draft.trim() == text) draft = ""
                            if (replyTo?.id == parent) replyTo = null
                            loaded = true
                        }.onFailure { error = HarborReviews.error(it) }
                        sending = false
                    }
                }) { Text(if (sending) "Posting…" else "Post") }
            }
        } else Text("Sign in to your Harbor account to comment.", color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
}

internal object HarborReviewThreads {
    /** Orphan replies stay visible; a corrupt parent cycle cannot recurse forever. */
    fun rows(comments: List<HarborSocial.Comment>): List<Pair<HarborSocial.Comment, Int>> {
        val unique = comments.distinctBy { it.id }
        val ids = unique.map { it.id }.toSet()
        val children = unique.groupBy { it.parentId }
        val visited = mutableSetOf<String>()
        val result = mutableListOf<Pair<HarborSocial.Comment, Int>>()
        fun visit(root: HarborSocial.Comment) {
            val pending = ArrayDeque<Pair<HarborSocial.Comment, Int>>()
            pending.add(root to 0)
            while (pending.isNotEmpty()) {
                val (comment, depth) = pending.removeLast()
                if (!visited.add(comment.id)) continue
                result += comment to depth
                children[comment.id].orEmpty().asReversed().forEach { pending.add(it to depth + 1) }
            }
        }
        unique.filter { it.parentId !in ids || it.parentId == it.id }.forEach(::visit)
        unique.filterNot { it.id in visited }.forEach(::visit)
        return result
    }

    fun commentIssue(text: String): String? {
        val value = text.trim()
        return when {
            value.length < 2 -> "Write a longer comment."
            value.length > HarborReviews.COMMENT_MAX -> "Comments can be up to ${HarborReviews.COMMENT_MAX} characters."
            Regex("""\b((https?://|www\.)[^\s]+|[a-z0-9-]+\.(com|net|org|io|gg|xyz|link|ru|tv)\b[^\s]*)""", RegexOption.IGNORE_CASE).containsMatchIn(value) -> "Links are not allowed in comments."
            Regex("(.)\\1{6,}").containsMatchIn(value) -> "Please avoid repeated characters."
            else -> null
        }
    }
}
