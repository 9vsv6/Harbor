package app.harbor.android.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.painterResource
import app.harbor.android.R
import app.harbor.android.data.ReviewTranslation
import app.harbor.android.i18n.UiLanguages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.builtins.ListSerializer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Star
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.LetterboxdFilm
import app.harbor.android.data.TraktComment
import app.harbor.android.data.TraktCommentApi
import coil.compose.AsyncImage
import java.util.Locale
import kotlin.math.roundToInt

private val TraktRed = Color(0xFFED1C24)
private val LetterboxdGreen = Color(0xFF00E054)

/** PC TraktComments' local posted-comment cache, scoped to the Android profile and account. */
internal class DetailTraktCommentCache(context: android.content.Context) {
    private val prefs = context.applicationContext.getSharedPreferences("trakt-detail-comments", android.content.Context.MODE_PRIVATE)
    private val serializer = ListSerializer(TraktComment.serializer())
    fun load(key: String?): List<TraktComment> = if (key == null) emptyList() else runCatching {
        app.harbor.android.data.Net.json.decodeFromString(serializer, prefs.getString(key, null) ?: "[]")
    }.getOrDefault(emptyList())
    fun save(key: String?, comments: List<TraktComment>) {
        if (key != null) prefs.edit().putString(key, app.harbor.android.data.Net.json.encodeToString(serializer, comments)).apply()
    }
}

/** Harbor's Trakt comments (trakt-comments.tsx): the most-liked first, spoilers hidden until tapped. */
@Composable
internal fun TraktCommentsSection(
    comments: List<TraktComment>, link: String, side: Dp, rating: (@Composable () -> Unit)? = null,
    interactions: TraktCommentInteractions? = null, target: TraktCommentApi.Title? = null,
    error: String? = null, loading: Boolean = false, onRetry: () -> Unit = {},
    onPost: (TraktComment) -> Unit = {}, onDelete: (Long) -> Unit = {},
    sort: String = "likes", onSort: (String) -> Unit = {},
    hasMore: Boolean = false, loadingMore: Boolean = false, onLoadMore: () -> Unit = {},
    onConnect: () -> Unit = {},
    unavailableReason: String? = null,
) {
    if (unavailableReason != null) {
        var collapsed by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.padding(horizontal = side).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Trakt Comments", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Icon(Icons.Rounded.ExpandMore, if (collapsed) "Show comments" else "Hide comments", tint = HarborColors.InkSubtle,
                    modifier = Modifier.size(28.dp).clickable { collapsed = !collapsed }.padding(6.dp).rotate(if (collapsed) -90f else 0f))
            }
            AnimatedVisibility(!collapsed, enter = expandVertically(tween(280)), exit = shrinkVertically(tween(280))) {
                Text(unavailableReason, color = HarborColors.InkMuted, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(16.dp))
            }
        }
        return
    }
    if (interactions != null && target != null) {
        key(target, interactions) {
            DetailTraktComments(comments, link, side, rating, interactions, target, error, loading,
                onRetry, onPost, onDelete, sort, onSort, hasMore, loadingMore, onLoadMore, onConnect)
        }
        return
    }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionTitle(if (rating == null && interactions == null) "Comments" else "Trakt Comments", "${comments.size}", TraktRed, "trakt") { uri.openUri(link) }
        rating?.invoke()
        if (interactions != null && target != null) key(interactions) {
            TraktCommentComposer(interactions) { text, spoiler ->
                onPost(interactions.signedIn { TraktCommentApi.post(it, TraktCommentApi.postBody(target.kind, target.ids, text, spoiler)) })
            }
            if (comments.isNotEmpty()) TraktLikesStatus(interactions)
        }
        if (error != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = onRetry) { Text("Retry") }
            }
        } else if (loading) Text("Loading comments…", color = HarborColors.InkMuted, fontSize = 13.sp)
        else if (comments.isEmpty() && interactions != null) Text("No comments yet", color = HarborColors.InkMuted, fontSize = 13.sp)
        (if (showAll) comments else comments.take(4)).forEach { c ->
            if (interactions != null) key(interactions, c.id) {
                TraktInteractiveReview(c, interactions, onDelete)
            } else ReviewCard(
                name = c.user,
                avatar = c.avatar,
                badge = c.rating?.let { "★ $it/10" },
                kind = if (c.review) "Review" else null,
                text = c.text,
                spoiler = c.spoiler,
                likes = c.likes,
                replies = c.replies,
                date = c.date,
                blurred = HarborDisplay.settings.blurComments,
            )
        }
        MoreToggle(comments.size, 4, showAll) { showAll = !showAll }
    }
}

/** PC views/detail/trakt-comments.tsx and trakt-comments.css; scoped to phone/tablet titles. */
@Composable
private fun DetailTraktComments(
    comments: List<TraktComment>, link: String, side: Dp, rating: (@Composable () -> Unit)?,
    actions: TraktCommentInteractions, target: TraktCommentApi.Title, error: String?, loading: Boolean,
    onRetry: () -> Unit, onPost: (TraktComment) -> Unit, onDelete: (Long) -> Unit,
    sort: String, onSort: (String) -> Unit, hasMore: Boolean, loadingMore: Boolean,
    onLoadMore: () -> Unit, onConnect: () -> Unit,
) {
    var collapsed by rememberSaveable { mutableStateOf(false) }
    var mine by rememberSaveable { mutableStateOf(false) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val translator = remember(context) { CommentTranslator(context.getSharedPreferences("review-translation", android.content.Context.MODE_PRIVATE)) }
    val visible = if (mine) comments.filter { it.username == actions.username && actions.username != null } else comments
    val angle by animateFloatAsState(if (collapsed) -90f else 0f, tween(200, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f)), label = "Comments chevron")
    Column(Modifier.padding(horizontal = side).fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 540.dp
            val controls: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CommentControl("My", selected = mine) { mine = !mine }
                    Box {
                        Row(Modifier.clip(RoundedCornerShape(8.dp)).background(HarborColors.Tint.copy(alpha = 0.06f))
                            .clickable { sortOpen = true }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(sort.replaceFirstChar { it.uppercase() }, color = HarborColors.InkMuted, fontSize = 12.sp)
                            Icon(Icons.Rounded.ExpandMore, null, tint = HarborColors.InkMuted, modifier = Modifier.size(12.dp))
                        }
                        DropdownMenu(sortOpen, { sortOpen = false }, containerColor = HarborColors.Elevated) {
                            listOf("likes" to "Likes", "newest" to "Newest", "oldest" to "Oldest").forEach { (value, label) ->
                                DropdownMenuItem(text = { Text(label, color = if (value == sort) HarborColors.Ink else HarborColors.InkMuted, fontSize = 12.sp) },
                                    onClick = { onSort(value); sortOpen = false })
                            }
                        }
                    }
                    CommentControl("Open on Trakt") { uri.openUri(link) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Trakt Comments", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.Rounded.ExpandMore, if (collapsed) "Show comments" else "Hide comments", tint = HarborColors.InkSubtle,
                        modifier = Modifier.size(28.dp).clip(CircleShape).clickable { collapsed = !collapsed }.padding(6.dp).rotate(angle))
                    if (!compact) { Spacer(Modifier.weight(1f)); controls() }
                }
                if (compact) controls()
            }
        }
        Spacer(Modifier.height(20.dp))
        val easing = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)
        val expanded by animateFloatAsState(if (collapsed) 0f else 1f, tween(280, easing = easing), label = "Comments height")
        // PC collapses a CSS grid without unmounting: preserve drafts, revealed spoilers and threads.
        Box(Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height * expanded).roundToInt()) { placeable.placeRelative(0, 0) }
        }.then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier)) {
            val hidden = HarborDisplay.settings.blurComments && !revealed
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))) {
                Column(Modifier.fillMaxWidth().then(if (hidden) Modifier.blur(4.dp).clearAndSetSemantics {} else Modifier),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (actions.connected) {
                        rating?.invoke()
                        DetailCommentComposer(actions) { text, spoiler ->
                            onPost(actions.signedIn { TraktCommentApi.post(it, TraktCommentApi.postBody(target.kind, target.ids, text, spoiler)) })
                        }
                        TraktLikesStatus(actions)
                    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.clickable(onClick = onConnect), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Connect Trakt", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                            Icon(painterResource(R.drawable.logo_trakt), null, tint = Color.Unspecified, modifier = Modifier.size(22.dp))
                        }
                        Text("Connect your Trakt account to leave comments and reviews.", color = HarborColors.InkMuted, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (error != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error, color = Color(0xFFF87171).onPage, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        CommentControl("Retry", onClick = onRetry)
                    }
                    if (loading) repeat(3) { CommentSkeleton() }
                    else {
                        if (visible.isEmpty()) Text(if (mine) "You haven't commented yet" else "No comments yet", color = HarborColors.InkMuted, fontSize = 14.sp)
                        if (visible.any { !it.spoiler }) CommentTranslationBar(translator, visible.filterNot { it.spoiler }.map { it.text })
                        visible.forEach { comment -> key(comment.id) { DetailCommentCard(comment, actions, translator, onDelete) } }
                        if (hasMore && !mine) Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Tint.copy(alpha = 0.06f)).clickable(enabled = !loadingMore && error == null, onClick = onLoadMore), contentAlignment = Alignment.Center) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (loadingMore) CircularProgressIndicator(Modifier.size(15.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                                Text(if (loadingMore) "Loading more" else "Load more comments", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (hidden) Spacer(Modifier.height(120.dp))
                }
                if (hidden) Column(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(HarborColors.Canvas.copy(alpha = 0.05f), HarborColors.Canvas.copy(alpha = 0.78f), HarborColors.Canvas.copy(alpha = 0.95f))))
                    .clickable(onClickLabel = "Reveal comments") { revealed = true }.padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Reveal comments", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(HarborColors.Ink).padding(horizontal = 20.dp, vertical = 10.dp))
                    Text("Comments are hidden", color = HarborColors.InkMuted.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun CommentControl(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(label, color = if (selected) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) HarborColors.Ink else HarborColors.Tint.copy(alpha = 0.06f))
            .then(if (label == "My") Modifier.semantics { this.selected = selected; contentDescription = app.harbor.android.i18n.I18n.tr("My comments") } else Modifier)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun CommentAvatar(name: String, avatar: String?, size: Dp) {
    var failed by remember(avatar) { mutableStateOf(false) }
    Box(Modifier.size(size).clip(CircleShape).background(HarborColors.InkMuted.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase().ifEmpty { "?" }, color = HarborColors.InkMuted, fontSize = (size.value * 0.39f).sp, fontWeight = FontWeight.SemiBold)
        if (avatar != null && !failed) AsyncImage(avatar, null, onError = { failed = true }, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun DetailCommentComposer(actions: TraktCommentInteractions, onPost: suspend (String, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var spoiler by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            CommentAvatar(actions.username.orEmpty(), actions.username?.let { "https://walter.trakt.tv/users/$it/avatars/medium" }, 32.dp)
            BasicTextField(text, { text = it; error = null }, enabled = !busy,
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.sp, textDirection = TextDirection.Content), cursorBrush = SolidColor(HarborColors.Ink),
                modifier = Modifier.weight(1f).heightIn(min = 36.dp, max = 128.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                decorationBox = { field -> Box { if (text.isEmpty()) Text("Write a comment...", color = HarborColors.InkMuted.copy(alpha = 0.5f), fontSize = 13.sp); field() } })
            Box(Modifier.size(42.dp, 36.dp).clip(RoundedCornerShape(12.dp)).background(if (busy || text.isBlank()) HarborColors.InkMuted.copy(alpha = 0.2f) else HarborColors.Ink)
                .clickable(enabled = !busy && text.isNotBlank(), onClickLabel = "Post comment") {
                    busy = true
                    scope.launch {
                        try { onPost(text.trim(), spoiler); text = ""; spoiler = false; error = null }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = if (TraktCommentApi.wordCount(text) < TraktCommentApi.MIN_WORDS) "Comments must be at least 5 words." else TraktCommentApi.errorMessage(e, "Failed to post comment") }
                        finally { busy = false }
                    }
                }, contentAlignment = Alignment.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Rounded.Send, "Post comment", tint = if (text.isBlank()) HarborColors.InkMuted.copy(alpha = 0.5f) else HarborColors.Canvas, modifier = Modifier.size(14.dp))
            }
        }
        Row(Modifier.toggleable(value = spoiler, enabled = !busy, role = Role.Checkbox) { spoiler = it }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(if (spoiler) HarborColors.Ink else HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                if (spoiler) Text("✓", color = HarborColors.Canvas, fontSize = 11.sp)
            }
            Text("Contains spoiler", color = HarborColors.InkMuted, fontSize = 12.sp)
        }
        Text("Comments may take a moment to appear on Trakt", color = HarborColors.InkMuted.copy(alpha = 0.4f), fontSize = 11.sp)
        error?.let { Text(it, color = Color(0xFFF87171).onPage, fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Red.copy(alpha = 0.1f)).padding(8.dp)) }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DetailCommentCard(comment: TraktComment, actions: TraktCommentInteractions, translator: CommentTranslator, onDelete: (Long) -> Unit, reply: Boolean = false) {
    var revealed by remember { mutableStateOf(!comment.spoiler) }
    var open by remember { mutableStateOf(false) }
    var replies by remember { mutableStateOf<List<TraktComment>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loadingReplies by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(if (reply) 8.dp else 12.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(if (reply) HarborColors.Raised.copy(alpha = 0.5f) else HarborColors.Elevated)
        .then(if (reply) Modifier else Modifier.border(1.dp, HarborColors.EdgeSoft, shape)).padding(if (reply) 12.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (reply) 8.dp else 12.dp)) {
        CommentAvatar(comment.user, comment.avatar ?: comment.username?.let { "https://walter.trakt.tv/users/$it/avatars/medium" }, if (reply) 24.dp else 36.dp)
        Column(Modifier.weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 350.dp
                val translate: @Composable () -> Unit = {
                    Text(translator.label(comment.text), color = Color(0xFFFCD34D).onPage, fontSize = 11.sp,
                        modifier = Modifier.clickable(enabled = !translator.isBusy(comment.text)) { scope.launch { translator.toggle(comment.text) } })
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(comment.user, color = HarborColors.Ink, fontSize = if (reply) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        (comment.createdAt ?: comment.date)?.let { Text(commentAge(it), color = HarborColors.InkMuted, fontSize = if (reply) 10.sp else 11.sp) }
                        if (!compact && !reply) {
                            if (revealed) translate()
                            Spacer(Modifier.weight(1f))
                            comment.rating?.let { CommentStars(it) }
                        }
                    }
                    if (compact && !reply) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (revealed) translate()
                        Spacer(Modifier.weight(1f))
                        comment.rating?.let { CommentStars(it) }
                    }
                }
            }
            if (revealed) {
                Text(translator.display(comment.text), color = HarborColors.Ink, fontSize = if (reply) 12.sp else 13.sp, lineHeight = if (reply) 19.5.sp else 21.sp,
                    modifier = Modifier.padding(top = if (reply) 2.dp else 6.dp), style = TextStyle(textDirection = TextDirection.Content))
            } else Row(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEAB308).copy(alpha = 0.1f)).clickable { revealed = true }.padding(horizontal = if (reply) 8.dp else 12.dp, vertical = if (reply) 2.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Visibility, null, tint = Color(0xFFFACC15).onPage, modifier = Modifier.size(14.dp))
                Text(if (reply) "Spoiler — Click" else "Spoiler — Click to reveal", color = Color(0xFFFACC15).onPage, fontSize = if (reply) 10.sp else 12.sp)
            }
            if (!reply) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val liked = actions.liked(comment.id)
                val tint = if (liked) Color(0xFFF87171).onPage else HarborColors.InkMuted
                Row(Modifier.clickable(enabled = !busy && actions.connected && actions.initialLikes != null, onClickLabel = if (liked) "Unlike" else "Like") {
                    busy = true
                    scope.launch {
                        try { actions.toggleLike(comment); error = null }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = TraktCommentApi.errorMessage(e, "Failed to update like") }
                        finally { busy = false }
                    }
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (busy) CircularProgressIndicator(Modifier.size(12.dp), color = HarborColors.InkMuted, strokeWidth = 1.dp)
                    else Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null, tint = tint.copy(alpha = if (actions.connected) 1f else 0.5f), modifier = Modifier.size(12.dp))
                    Text("${actions.likes(comment)}", color = tint, fontSize = 12.sp)
                }
                if (comment.replies > 0) Row(Modifier.clickable(enabled = !loadingReplies, onClickLabel = "Replies") {
                    open = !open
                    if (open && replies == null) {
                        loadingReplies = true
                        scope.launch {
                            try { replies = actions.replies(comment); error = null }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = TraktCommentApi.errorMessage(e, "Couldn't load replies."); open = false }
                            finally { loadingReplies = false }
                        }
                    }
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (loadingReplies) CircularProgressIndicator(Modifier.size(12.dp), color = HarborColors.InkMuted, strokeWidth = 1.dp)
                    else Icon(Icons.Rounded.ChatBubbleOutline, null, tint = HarborColors.InkMuted, modifier = Modifier.size(12.dp))
                    Text("${comment.replies}", color = HarborColors.InkMuted, fontSize = 12.sp)
                }
                if (actions.connected && actions.username != null && actions.username.equals(comment.username, ignoreCase = true)) Icon(Icons.Rounded.DeleteOutline, "Delete comment", tint = HarborColors.InkMuted,
                    modifier = Modifier.size(20.dp).clickable(enabled = !busy) {
                        busy = true
                        scope.launch {
                            try { actions.signedIn { TraktCommentApi.delete(it, comment.id) }; onDelete(comment.id) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = TraktCommentApi.errorMessage(e, "Failed to delete comment") }
                            finally { busy = false }
                        }
                    }.padding(4.dp))
            }
            if (open && replies != null) Box(Modifier.padding(top = 12.dp)) {
                Column(Modifier.fillMaxWidth().drawBehind { drawLine(HarborColors.EdgeSoft, Offset.Zero, Offset(0f, size.height), 2.dp.toPx()) }.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    replies.orEmpty().forEach { r -> key(r.id) { DetailCommentCard(r, actions, translator, {}, reply = true) } }
                }
            }
            error?.let { Text(it, color = Color(0xFFF87171).onPage, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun CommentStars(value: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (star in 1..5) Icon(when { value >= star * 2 -> Icons.Rounded.Star; value == star * 2 - 1 -> Icons.AutoMirrored.Rounded.StarHalf; else -> Icons.Rounded.Star }, null,
            tint = if (value >= star * 2 - 1) Color(0xFFFACC15) else Color(0xFF4B5563).copy(alpha = 0.3f), modifier = Modifier.size(14.dp))
        Text((value / 2.0).toString().removeSuffix(".0"), color = HarborColors.InkMuted, fontSize = 12.sp)
    }
}

/** PC TraktComments StarRow: five half-step stars, preserving the shared rating data flow. */
@Composable
internal fun DetailCommentRatingRow(value: Int?, enabled: Boolean, onRate: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Rating:", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (star in 1..5) {
                val full = star * 2
                Box(Modifier.size(22.dp, 30.dp), contentAlignment = Alignment.Center) {
                    Icon(when { (value ?: 0) >= full -> Icons.Rounded.Star; value == full - 1 -> Icons.AutoMirrored.Rounded.StarHalf; else -> Icons.Rounded.Star }, null,
                        tint = if ((value ?: 0) >= full - 1) Color(0xFFFACC15) else Color(0xFF4B5563).copy(alpha = 0.3f), modifier = Modifier.size(18.dp))
                    Row(Modifier.fillMaxSize()) {
                        for (score in full - 1..full) Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = enabled, onClickLabel = "${score / 2.0} out of 5") { onRate(if (value == score) null else score) })
                    }
                }
            }
        }
        if (value != null) {
            Text((value / 2.0).toString().removeSuffix(".0"), color = HarborColors.InkMuted, fontSize = 12.sp)
            Text("Remove", color = HarborColors.InkMuted.copy(alpha = 0.5f), fontSize = 11.sp,
                style = TextStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                modifier = Modifier.clickable(enabled = enabled) { onRate(null) })
        }
    }
}

private fun commentAge(date: String): String {
    val instant = runCatching { java.time.Instant.parse(date) }.getOrNull()
        ?: runCatching { java.time.LocalDate.parse(date).atStartOfDay(java.time.ZoneOffset.UTC).toInstant() }.getOrNull() ?: return date
    val minutes = ((System.currentTimeMillis() - instant.toEpochMilli()) / 60000).coerceAtLeast(0)
    return when { minutes < 1 -> "just now"; minutes < 60 -> "${minutes}m ago"; minutes < 1440 -> "${minutes / 60}h ago"; minutes < 43200 -> "${minutes / 1440}d ago"; else -> "${minutes / 43200}mo ago" }
}

/** PC detail/review-translation.tsx; use Android's existing translation transport/cache. */
private class CommentTranslator(private val preferences: android.content.SharedPreferences) {
    var target by mutableStateOf(UiLanguages.of(preferences.getString("target", null) ?: HarborDisplay.settings.appLanguage).code)
        private set
    private val translated = mutableStateMapOf<String, String>()
    private val shown = mutableStateMapOf<String, Boolean>()
    private val busy = mutableStateMapOf<String, Boolean>()
    private val failed = mutableStateMapOf<String, Boolean>()
    private fun slot(text: String) = "$target\u0000$text"
    fun setLanguage(language: String) {
        target = language
        preferences.edit().putString("target", language).apply()
    }
    fun failedCount(texts: List<String>) = texts.count { failed[slot(it)] == true }
    fun display(text: String) = if (shown[slot(text)] == true) translated[slot(text)] ?: text else text
    fun isBusy(text: String) = busy[slot(text)] == true
    fun label(text: String) = when { isBusy(text) -> "Translating…"; shown[slot(text)] == true -> "Show original"; failed[slot(text)] == true -> "Couldn't translate. Try again"; else -> "Translate" }
    suspend fun toggle(text: String, forceShow: Boolean = false, language: String = target) {
        val key = "$language\u0000$text"
        if (busy[key] == true) return
        if (!forceShow && shown[key] == true) { shown[key] = false; return }
        busy[key] = true
        try { if (translated[key] == null) translated[key] = ReviewTranslation.translate(text, language); shown[key] = true; failed[key] = false }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed[key] = true }
        finally { busy[key] = false }
    }
}

@Composable
private fun CommentTranslationBar(translator: CommentTranslator, texts: List<String>) {
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val failures = translator.failedCount(texts)
        if (failures > 0 && !busy) Text("$failures reviews couldn't be translated. Try again.", color = Color(0xFFF87171).onPage, fontSize = 11.5.sp)
        Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Box {
                CommentControl(UiLanguages.of(translator.target).native) { open = true }
                DropdownMenu(open, { open = false }, containerColor = HarborColors.Elevated) {
                    UiLanguages.all.forEach { language -> DropdownMenuItem(text = { Text(language.native, fontSize = 12.sp) }, onClick = { translator.setLanguage(language.code); open = false }) }
                }
            }
            Text(if (busy) "Translating…" else "Translate all", color = Color(0xFFFCD34D).onPage, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 6.dp).clip(CircleShape).background(Color(0xFFFCD34D).copy(alpha = 0.15f)).clickable(enabled = !busy) {
                    busy = true
                    val language = translator.target
                    scope.launch {
                        try { coroutineScope { texts.distinct().map { text -> async { translator.toggle(text, forceShow = true, language = language) } }.awaitAll() } }
                        finally { busy = false }
                    }
                }.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

@Composable
private fun CommentSkeleton() {
    val pulse by rememberInfiniteTransition(label = "Comment loading").animateFloat(1f, 0.5f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "Comment loading opacity")
    val color = HarborColors.InkMuted.copy(alpha = 0.2f * pulse)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(96.dp, 12.dp).background(color))
            Box(Modifier.fillMaxWidth().height(12.dp).background(color))
            Box(Modifier.fillMaxWidth(0.75f).height(12.dp).background(color))
        }
    }
}

/** letterboxd-reviews.tsx: the film's average and popular reviews, and those of the people you follow. */
@Composable
fun LetterboxdSection(film: LetterboxdFilm?, imdb: String, side: Dp) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    var friendsOnly by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    val username = HarborDisplay.settings.letterboxd.username.trim()
    var friends by remember(film?.url, username) { mutableStateOf<List<app.harbor.android.data.LetterboxdReview>?>(null) }
    var friendsFailed by remember(film?.url, username) { mutableStateOf(false) }
    val showFriends = friendsOnly && username.isNotEmpty() && film != null
    LaunchedEffect(film?.url, username, showFriends) {
        if (!showFriends || friends != null) return@LaunchedEffect
        friendsFailed = false
        friends = app.harbor.android.data.Reviews.letterboxdFriends(username, film!!.url)
        friendsFailed = friends == null
    }
    val reviews = if (showFriends) friends.orEmpty() else film?.reviews.orEmpty()
    Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionTitle("Letterboxd", film?.average?.let { "★ ${"%.1f".format(Locale.US, it.toDouble())}" }, LetterboxdGreen, "letterboxd") { uri.openUri(film?.url ?: "https://letterboxd.com/imdb/$imdb/") }
        if (film != null && username.isNotEmpty()) PillChoice(listOf("all" to "All", "friends" to "Friends"), if (friendsOnly) "friends" else "all") { friendsOnly = it == "friends"; showAll = false }
        if (reviews.isEmpty()) Text(
            when {
                showFriends && friends == null && !friendsFailed -> "Loading friends' reviews…"
                showFriends && !friendsFailed -> "No reviews from your friends for this film."
                film != null && !showFriends -> "No reviews yet."
                else -> "Reviews couldn't be loaded right now."
            },
            color = HarborColors.InkMuted, fontSize = 14.5.sp,
        )
        (if (showAll) reviews else reviews.take(4)).forEach { r ->
            ReviewCard(
                name = r.author,
                avatar = r.avatar,
                badge = r.rating,
                kind = null,
                text = r.text,
                spoiler = r.spoiler,
                likes = r.likes,
                replies = null,
                date = r.date,
                onOpen = { uri.openUri(r.url) },
                blurred = HarborDisplay.settings.blurComments,
            )
        }
        MoreToggle(reviews.size, 4, showAll) { showAll = !showAll }
    }
}

@Composable
private fun SectionTitle(title: String, extra: String?, dot: Color, site: String, onOpen: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Text(title, color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        extra?.let { Text(it, color = HarborColors.InkMuted, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
        Box(Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onOpen).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Open on $site", color = HarborColors.InkMuted, fontSize = 13.sp)
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
internal fun ReviewCard(
    name: String,
    avatar: String?,
    badge: String?,
    kind: String?,
    text: String,
    spoiler: Boolean,
    likes: Int,
    replies: Int?,
    date: String?,
    onOpen: (() -> Unit)? = null,
    /** "Blur comments and reviews by default": every card waits for a tap, spoiler or not. */
    blurred: Boolean = false,
    openLabel: String = "Read on Letterboxd",
    translationTarget: String = HarborDisplay.settings.appLanguage,
    /** Harbor member reviews: your like, and what tapping the heart and the comments do. */
    liked: Boolean = false,
    onLike: (() -> Unit)? = null,
    onReplies: (() -> Unit)? = null,
    repliesLabel: String = "Comments",
    onDelete: (() -> Unit)? = null,
    onAuthor: (() -> Unit)? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val hidden = (spoiler || blurred) && !revealed
    var translated by remember(text, translationTarget) { mutableStateOf<String?>(null) }
    var showTranslation by remember(text, translationTarget) { mutableStateOf(false) }
    var translating by remember(text, translationTarget) { mutableStateOf(false) }
    var translationError by remember(text, translationTarget) { mutableStateOf(false) }
    val translationScope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HarborColors.Surface).animateContentSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(HarborColors.Elevated).clickable(enabled = onAuthor != null) { onAuthor?.invoke() }, contentAlignment = Alignment.Center) {
                if (avatar != null) AsyncImage(avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.size(34.dp))
                else Text(name.take(1).uppercase(), color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f)) {
                Text(name, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = onAuthor != null) { onAuthor?.invoke() })
                val line = listOfNotNull(kind, date).joinToString("  ·  ")
                if (line.isNotEmpty()) Text(line, color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
            badge?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!it.startsWith("★")) Icon(Icons.Rounded.Star, null, tint = LetterboxdGreen, modifier = Modifier.size(13.dp))
                    Text(it, color = if (it.startsWith("★") && it.contains("/")) HarborColors.Ink else LetterboxdGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(Modifier.clickable { if (hidden) revealed = true else expanded = !expanded }) {
            Text(
                if (showTranslation) translated ?: text else text,
                color = HarborColors.InkMuted,
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis,
                modifier = if (hidden) Modifier.blur(10.dp) else Modifier,
            )
            if (hidden) {
                Text(
                    if (spoiler) "Spoiler — tap to show" else "Tap to show",
                    color = HarborColors.Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(50)).background(HarborColors.Elevated).padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
        if (!hidden) androidx.compose.material3.TextButton(onClick = translate@{
            if (translating) return@translate
            if (translated != null) showTranslation = !showTranslation
            else translationScope.launch {
                translating = true; translationError = false
                try {
                    translated = app.harbor.android.data.ReviewTranslation.translate(text, translationTarget)
                    showTranslation = true
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { translationError = true }
                finally { translating = false }
            }
        }) { Text(if (translating) "Translating…" else if (showTranslation) "Show original" else if (translationError) "Translation unavailable · Retry" else "Translate") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).then(if (onLike != null) Modifier.clickable(onClick = onLike).padding(horizontal = 6.dp, vertical = 4.dp) else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(if (onLike == null || liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (onLike != null) (if (liked) "Unlike" else "Like") else null,
                    tint = Color(0xFFFB7185).onPage, modifier = Modifier.size(if (onLike != null) 16.dp else 13.dp))
                Text("%,d".format(Locale.getDefault(), likes), color = HarborColors.InkSubtle, fontSize = 12.5.sp)
            }
            (replies?.takeIf { it > 0 || onReplies != null })?.let {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).then(if (onReplies != null) Modifier.clickable(onClick = onReplies).padding(horizontal = 6.dp, vertical = 4.dp) else Modifier),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.ChatBubbleOutline, if (onReplies != null) repliesLabel else null, tint = HarborColors.InkSubtle, modifier = Modifier.size(if (onReplies != null) 16.dp else 13.dp))
                    Text(if (onReplies != null && it == 0) (if (repliesLabel == "Comments") "Comment" else repliesLabel) else "$it", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                }
            }
            onDelete?.let { delete ->
                Icon(Icons.Rounded.DeleteOutline, "Delete comment", tint = HarborColors.InkSubtle,
                    modifier = Modifier.size(32.dp).clickable(onClick = delete).padding(6.dp))
            }
            onOpen?.let { Text(openLabel, color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = it)) }
        }
    }
}

@Composable
private fun MoreToggle(total: Int, shown: Int, all: Boolean, onToggle: () -> Unit) {
    if (total <= shown) return
    Text(
        if (all) "Show fewer" else "Show all $total",
        color = HarborColors.Accent,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onToggle).padding(vertical = 6.dp, horizontal = 2.dp),
    )
}
