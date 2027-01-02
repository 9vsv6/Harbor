package app.harbor.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import app.harbor.android.i18n.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Profile
import app.harbor.android.data.Repository
import app.harbor.android.data.Reviews
import app.harbor.android.data.TrackerAuth
import app.harbor.android.data.TraktComment
import app.harbor.android.data.TraktCommentApi
import app.harbor.android.i18n.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

internal class TraktCommentInteractions(
    private val repository: Repository,
    private val profile: Profile?,
    private val account: Pair<String, String?>?,
    private val clientId: String?,
) {
    val connected get() = account != null
    var username by mutableStateOf(account?.second)
        private set
    var initialLikes by mutableStateOf<Set<Long>?>(null)
        private set
    var likesError by mutableStateOf<String?>(null)
        private set
    private data class Vote(val liked: Boolean, val count: Int)
    private val votes = mutableStateMapOf<Long, Vote>()

    suspend fun <T> signedIn(block: suspend (TrackerAuth) -> T): T {
        check(connected && repository.activeProfile.value == profile) { "Your Trakt account changed." }
        return repository.withTrakt { auth ->
            val current = repository.trackers.value.trakt
            check(repository.activeProfile.value == profile && account == (auth.clientId to auth.user) &&
                current?.accessToken == auth.accessToken) { "Your Trakt account changed." }
            block(auth)
        }
    }

    suspend fun loadUsername() {
        if (username != null) return
        try {
            username = signedIn { TraktCommentApi.username(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without a verified username, deletion is hidden.
        }
    }

    suspend fun loadLikes() {
        likesError = null
        try {
            initialLikes = signedIn { TraktCommentApi.likedComments(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            likesError = TraktCommentApi.errorMessage(e, "Couldn't load Trakt likes.")
        }
    }

    fun liked(id: Long): Boolean = votes[id]?.liked ?: (initialLikes?.contains(id) == true)

    fun likes(comment: TraktComment): Int = votes[comment.id]?.count ?: comment.likes

    suspend fun toggleLike(comment: TraktComment) {
        val like = !liked(comment.id)
        signedIn { TraktCommentApi.setLiked(it, comment.id, like) }
        val delta = if (like) 1 else -1
        votes[comment.id] = Vote(like, (likes(comment) + delta).coerceAtLeast(0))
    }

    suspend fun replies(comment: TraktComment): List<TraktComment> =
        if (connected) signedIn { TraktCommentApi.replies(it, comment.id) }
        else TraktCommentApi.replies(Reviews.publicTrakt(clientId), comment.id)
}

@Composable
internal fun rememberTraktCommentInteractions(repository: Repository): TraktCommentInteractions {
    val trackers by repository.trackers.collectAsState()
    val profile by repository.activeProfile.collectAsState()
    val auth = trackers.trakt
    val account = auth?.takeIf { it.accessToken != null }?.let { it.clientId to it.user }
    val interactions = remember(repository, profile, account, auth?.clientId) {
        TraktCommentInteractions(repository, profile, account, auth?.clientId)
    }
    if (interactions.connected) {
        LaunchedEffect(interactions) { interactions.loadUsername() }
    }
    return interactions
}

@Composable
internal fun TraktCommentComposer(
    interactions: TraktCommentInteractions,
    reply: Boolean = false,
    onPost: suspend (String, Boolean) -> Unit,
) {
    if (!interactions.connected) {
        if (!reply) Text("Connect your Trakt account to leave comments and reviews.", color = HarborColors.InkMuted, fontSize = 13.sp)
        return
    }
    var draft by rememberSaveable { mutableStateOf("") }
    var spoiler by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val review = !reply && TraktCommentApi.isReview(draft)
    val buttonLabel = if (reply) "Reply" else if (review) "Post review" else "Post"
    // views/detail/trakt-comments.tsx: avatar, growing comment field and the ink Send action.
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!reply) Box(Modifier.size(32.dp).clip(CircleShape).background(HarborColors.InkMuted.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Text(interactions.username?.take(1)?.uppercase() ?: "?", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.weight(1f)) {
                HTextField(draft, { if (!busy) { draft = it; error = null } }, Modifier.fillMaxWidth().heightIn(max = 130.dp),
                    label = { Text(if (reply) "Write a reply..." else "Write a comment...") }, singleLine = false)
            }
            androidx.compose.material3.IconButton(enabled = !busy && draft.isNotBlank(), modifier = Modifier.size(36.dp).solid(RoundedCornerShape(12.dp), if (busy || draft.isBlank()) HarborColors.InkMuted.copy(alpha = 0.2f) else HarborColors.Solid), onClick = {
                if (TraktCommentApi.wordCount(draft) < TraktCommentApi.MIN_WORDS) {
                    error = if (reply) "Replies must be at least 5 words." else "Comments must be at least 5 words."
                } else {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        busy = true
                        error = null
                        try {
                            onPost(draft, spoiler)
                            draft = ""
                            spoiler = false
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = TraktCommentApi.errorMessage(e, if (reply) "Failed to post reply" else "Failed to post comment")
                        } finally {
                            busy = false
                        }
                    }
                }
            }) {
                if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Rounded.Send, buttonLabel, tint = if (draft.isBlank()) HarborColors.InkMuted else HarborColors.OnSolid, modifier = Modifier.size(14.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = spoiler, onCheckedChange = { spoiler = it }, enabled = !busy,
                colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = HarborColors.Solid, checkmarkColor = HarborColors.OnSolid))
            Text("Contains spoiler", color = HarborColors.InkMuted, fontSize = 12.sp)
        }
        if (!reply) Text("Comments may take a moment to appear on Trakt", color = HarborColors.InkMuted.copy(alpha = 0.4f), fontSize = 11.sp)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    }
}

@Composable
internal fun TraktLikesStatus(interactions: TraktCommentInteractions) {
    if (!interactions.connected) return
    val scope = rememberCoroutineScope()
    interactions.likesError?.let { error ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch(start = CoroutineStart.UNDISPATCHED) { interactions.loadLikes() } }) { Text("Retry") }
        }
    }
}

@Composable
internal fun TraktInteractiveReview(
    comment: TraktComment,
    interactions: TraktCommentInteractions,
    onDelete: (Long) -> Unit,
    episode: Boolean = false,
    translationTarget: String = HarborDisplay.settings.appLanguage,
    isReply: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var replies by remember { mutableStateOf<List<TraktComment>?>(null) }
    var replyDelta by remember { mutableStateOf(0) }
    var threadBusy by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    app.harbor.android.ui.reviews.KeepRow(open || busy)
    val replyCount = (comment.replies + replyDelta).coerceAtLeast(0)
    val own = interactions.username?.let { it.equals(comment.username, ignoreCase = true) } == true
    fun write(fallback: String, action: suspend () -> Unit) {
        if (busy) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            busy = true
            error = null
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = TraktCommentApi.errorMessage(e, fallback)
            } finally {
                busy = false
            }
        }
    }
    val toggleReplies: (() -> Unit)? = if (!isReply && (replyCount > 0 || interactions.connected)) {
        {
            open = !open
            if (open && replies == null && replyCount > 0 && !threadBusy) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    threadBusy = true
                    error = null
                    try {
                        replies = interactions.replies(comment)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = TraktCommentApi.errorMessage(e, "Couldn't load replies.")
                    } finally {
                        threadBusy = false
                    }
                }
            }
        }
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReviewCard(
            name = comment.user,
            avatar = if (episode) null else comment.avatar,
            badge = comment.rating?.let { if (episode) "$it/10" else "★ $it/10" },
            kind = if (episode) "Trakt" else if (comment.review) "Review" else null,
            text = comment.text,
            spoiler = comment.spoiler,
            likes = interactions.likes(comment),
            replies = if (isReply) null else replyCount,
            date = comment.date,
            blurred = !episode && HarborDisplay.settings.blurComments,
            translationTarget = translationTarget,
            liked = interactions.liked(comment.id),
            onLike = if (interactions.initialLikes != null) ({
                write("Failed to update like") { interactions.toggleLike(comment) }
            }) else null,
            onReplies = toggleReplies,
            repliesLabel = "Reply",
            onDelete = if (own) ({
                write("Failed to delete comment") {
                    interactions.signedIn { TraktCommentApi.delete(it, comment.id) }
                    onDelete(comment.id)
                }
            }) else null,
        )
        if (open) Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (threadBusy) Text("Loading replies…", color = HarborColors.InkMuted, fontSize = 13.sp)
            replies.orEmpty().forEach { reply ->
                androidx.compose.runtime.key(reply.id) {
                    TraktInteractiveReview(reply, interactions, onDelete = { id ->
                        replies = replies.orEmpty().filterNot { it.id == id }
                        replyDelta--
                    }, episode = episode, translationTarget = translationTarget, isReply = true)
                }
            }
            if (!threadBusy && (replies != null || replyCount == 0)) TraktCommentComposer(interactions, reply = true) { text, spoiler ->
                val created = interactions.signedIn { TraktCommentApi.post(it, TraktCommentApi.replyBody(text, spoiler), comment.id) }
                replies = (replies.orEmpty() + created).distinctBy { it.id }
                replyDelta++
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    }
}
