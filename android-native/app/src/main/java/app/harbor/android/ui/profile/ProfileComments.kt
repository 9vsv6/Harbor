package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private val commentUrl = Regex("(?i)\\b((https?://|www\\.)\\S+|[a-z0-9-]+\\.(com|net|org|io|gg|xyz|link|ru|tv)\\b\\S*)")
private val commentMentions = Regex("(?<![A-Za-z0-9_@/])@([A-Za-z0-9][A-Za-z0-9-]{1,22}[A-Za-z0-9])")
private val commentProfanity = Regex("(?i)\\b(fuck|shit|bitch|cunt|asshole|bastard|dick|slut|whore|retard)\\b")
private val quotePattern = Regex("^\\[\\[rq:@([A-Za-z0-9][A-Za-z0-9-]{1,22}[A-Za-z0-9])\\|([^|\\s]{1,120})\\|(movie|series|anime|manga)\\|(\\d{1,2}(?:\\.\\d)?)\\]\\] ?")
internal data class ProfileQuote(val handle: String, val key: String, val type: String, val score: Double) {
    fun marker(): String {
        val cleanScore = if (score.isFinite()) (kotlin.math.floor(score * 2 + 0.5) / 2).coerceIn(0.5, 10.0) else 0.0
        return "[[rq:@$handle|$key|$type|${profileRatingScore(cleanScore)}]]"
    }
}

/** Mirrors text-safety.ts. Keep the quote's marker inside the same 280-character budget. */
internal fun profileCommentIssue(text: String, lastPost: Long, now: Long, budget: Int = 280): String? {
    val body = text.trim()
    if (body.isBlank()) return "Say something first"
    if (body.length > budget) return "Keep it under 280 characters"
    if (commentUrl.containsMatchIn(body)) return "Links are not allowed in comments"
    // Ignore emoji code points when applying PC's text spam checks.
    val plain = StringBuilder()
    val plainInput = body.replace(Regex("[0-9#*]\uFE0F?\u20E3"), "")
    var offset = 0
    while (offset < plainInput.length) {
        val cp = plainInput.codePointAt(offset)
        if (cp !in 0x1F000..0x1FAFF && cp !in 0x2600..0x27BF && cp != 0xFE0F && cp != 0x200D && cp != 0x20E3 && cp !in 0xE0020..0xE007F) plain.appendCodePoint(cp)
        offset += Character.charCount(cp)
    }
    val plainText = plain.toString().trim()
    if (plainText.isNotBlank()) {
        val letters = plainText.filter { it in 'a'..'z' || it in 'A'..'Z' }
        val symbols = plainText.codePoints().filter { !Character.isLetterOrDigit(it) && !Character.isWhitespace(it) }.count()
        if (body.length < 2 || Regex("(.)\\1{6,}").containsMatchIn(plainText) ||
            (letters.length > 12 && letters.all { it.isUpperCase() }) || symbols > plainText.length * 0.5) return "That looks like spam, try rephrasing"
    }
    if (lastPost > 0 && now - lastPost < 15_000) return "Slow down a moment before posting again"
    return null
}

/** PC comments-section.tsx / use-comments.ts: five roots initially, then twelve per page. */
@Composable
internal fun ProfileComments(actor: ProfileAccount, handle: String, myHandle: String?, owner: Boolean, onOpen: (String) -> Unit,
    seed: Pair<ProfileQuote, Int>? = null, onOpenMeta: ((Meta) -> Unit)? = null) {
    var comments by remember(handle, actor) { mutableStateOf<List<HarborProfile.Comment>>(emptyList()) }
    var friends by remember(actor) { mutableStateOf<List<HarborProfile.Friend>>(emptyList()) }
    var total by remember(handle, actor) { mutableIntStateOf(0) }
    var cursor by remember(handle, actor) { mutableStateOf<String?>(null) }
    var loading by remember(handle, actor) { mutableStateOf(true) }
    var sending by remember(handle, actor) { mutableStateOf(false) }
    var error by remember(handle, actor) { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<HarborProfile.Comment?>(null) }
    var pending by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastPost by remember(actor) { mutableLongStateOf(0L) }
    var reload by remember { mutableIntStateOf(0) }
    var shown by remember(handle, actor) { mutableIntStateOf(5) }
    val scope = rememberCoroutineScope()
    suspend fun load(next: String? = null) {
        loading = true; error = null
        profileResult { actor.read { HarborProfile.comments(handle, it, next) } }.onSuccess { page ->
            comments = (if (next == null) page.comments else comments + page.comments).distinctBy { it.id }
            total = page.total ?: comments.size; cursor = page.nextCursor?.takeUnless { it == next }
        }.onFailure { error = "Could not load comments" }
        loading = false
    }
    LaunchedEffect(handle, actor, reload) { load() }
    LaunchedEffect(myHandle, actor) {
        if (myHandle != null) profileResult { actor.read { HarborProfile.friends(myHandle, it) } }.onSuccess { friends = it }
    }
    val sources = (listOf(handle) + listOfNotNull(myHandle) + friends.map { it.handle }).distinctBy { it.lowercase() }
    val submit: suspend (String, String?, ProfileQuote?) -> String? = { raw, parent, quote ->
        val issue = profileCommentIssue(raw, lastPost, SystemClock.elapsedRealtime(), 280 - (quote?.marker()?.length?.plus(1) ?: 0))
        when {
            issue != null -> issue
            myHandle == null -> "Sign in to comment"
            sending -> "Slow down a moment before posting again"
            else -> {
                sending = true
                val body = (quote?.let { it.marker() + " " } ?: "") + raw.trim()
                val result = profileResult { actor.write { HarborProfile.post(handle, body, parent, it) } }
                result.onSuccess { posted ->
                    comments = (listOf(posted.copy(parentId = posted.parentId ?: parent)) + comments).distinctBy { it.id }
                    total++; lastPost = SystemClock.elapsedRealtime()
                }
                sending = false
                result.exceptionOrNull()?.let {
                    if ((it as? HarborSocial.ApiError)?.status == 429) "Slow down a moment before posting again" else "Couldn't post right now, try again"
                }
            }
        }
    }
    val like: (HarborProfile.Comment) -> Unit = { c ->
        if (myHandle != null && c.id !in pending) {
            pending = pending + c.id; error = null
            scope.launch {
                profileResult { actor.write { HarborProfile.like(handle, c.id, !c.liked, it) } }.onSuccess { result ->
                    comments = comments.map { if (it.id == c.id) it.copy(liked = result.liked, likeCount = result.likeCount) else it }
                }.onFailure { error = it.message }
                pending = pending - c.id
            }
        }
    }
    ProfileCard("Profile comments${if (total > 0) " ($total)" else ""}") {
        ProfileCommentCompose(actor, handle, sources, friends, signedIn = myHandle != null, sending = sending, seed = seed) { raw, quote -> submit(raw, null, quote) }
        Spacer(Modifier.height(16.dp))
        if (loading && comments.isEmpty()) repeat(3) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).glass(androidx.compose.foundation.shape.CircleShape, HarborColors.Elevated))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(112.dp).height(12.dp).background(HarborColors.Elevated))
                    Box(Modifier.fillMaxWidth(0.8f).height(12.dp).background(HarborColors.Elevated))
                }
            }
        }
        if (!loading && comments.isEmpty() && error == null) ProfileEmptyText("No comments yet. Be the first to say hello.")
        val ids = comments.map { it.id }.toSet()
        val roots = comments.filter { it.parentId == null || it.parentId !in ids }
        val children = comments.filter { it.parentId in ids }.groupBy { it.parentId }
        roots.take(shown).forEach { c ->
            // Paged orphans become roots. Descendants reply to their root, as on PC.
            fun descendants(id: String, visited: Set<String>): List<HarborProfile.Comment> = children[id].orEmpty()
                .filter { it.id !in visited }.sortedBy { it.at }.flatMap { listOf(it) + descendants(it.id, visited + it.id) }
            key(c.id) {
                var expanded by remember { mutableStateOf(false) }
                ProfileCommentRow(c, actor, handle, sources, friends, myHandle != null, owner, sending, c.id in pending,
                    onOpen, { deleting = c }, { like(c) }, onOpenMeta = onOpenMeta) { raw, quote -> submit(raw, c.id, quote) }
                val replies = descendants(c.id, setOf(c.id))
                if (replies.isNotEmpty()) Column(Modifier.padding(start = 48.dp)) {
                    TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(32.dp)) {
                        Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, modifier = Modifier.size(14.dp))
                        Text(if (expanded) "Hide replies" else if (replies.size == 1) "Show 1 reply" else "Show ${replies.size} replies", fontSize = 12.sp, color = HarborColors.InkSubtle)
                    }
                    AnimatedVisibility(expanded, enter = expandVertically(tween(200)), exit = shrinkVertically(tween(200))) {
                        Column(Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).padding(start = 8.dp)) {
                            replies.forEach { child -> key(child.id) {
                                ProfileCommentRow(child, actor, handle, sources, friends, myHandle != null, owner, sending, child.id in pending,
                                    onOpen, { deleting = child }, { like(child) }, onOpenMeta = onOpenMeta) { raw, quote -> submit(raw, c.id, quote) }
                            } }
                        }
                    }
                }
            }
        }
        ProfileError(error)
        if (error != null) ProfileAction("Try again", !loading) { scope.launch { load(if (comments.isEmpty()) null else cursor) } }
        if (roots.size > shown || cursor != null) {
            val nextCount = if (roots.size > shown) minOf(roots.size - shown, 12) else 12
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                ProfileAction("Show $nextCount more", !loading) { shown += 12; if (shown >= roots.size && cursor != null) scope.launch { load(cursor) } }
            }
        }
    }
    deleting?.let { c -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete comment") },
        text = { Text(app.harbor.android.i18n.I18n.tr("Delete the comment by @${c.authorHandle}? This cannot be undone.") + "\n\n${c.body.take(160)}") },
        confirmButton = { TextButton(onClick = {
            deleting = null
            if (owner && myHandle != null && c.id !in pending) {
                pending = pending + c.id
                scope.launch {
                    profileResult { actor.write { HarborProfile.delete(handle, c.id, it) } }.onSuccess {
                        comments = comments.filter { it.id != c.id }; total = (total - 1).coerceAtLeast(0); load()
                    }.onFailure { error = it.message }
                    pending = pending - c.id
                }
            }
        }) { Text("Delete comment", color = ProfileDanger) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
}

/** PC comment-compose.tsx: inline composer, character budget and explicit send. */
@Composable
private fun ProfileCommentCompose(actor: ProfileAccount, handle: String, sources: List<String>, friends: List<HarborProfile.Friend>,
    signedIn: Boolean, sending: Boolean, seed: Pair<ProfileQuote, Int>? = null, submit: suspend (String, ProfileQuote?) -> String?) {
    var field by remember { mutableStateOf(TextFieldValue()) }
    var quote by remember { mutableStateOf<ProfileQuote?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf(handle) }
    var ratings by remember(source, actor) { mutableStateOf<List<HarborProfile.Rating>>(emptyList()) }
    var ratingsLoading by remember { mutableStateOf(false) }
    var ratingError by remember { mutableStateOf(false) }
    var ratingRetry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(seed) { if (seed != null && signedIn) { quote = seed.first; focus.requestFocus() } }
    val caret = field.selection.end.coerceIn(0, field.text.length)
    val prefix = field.text.take(caret)
    val mention = Regex("(?:^|[^A-Za-z0-9_@/])@([A-Za-z0-9-]{0,24})$").find(prefix)
    val ratingToken = Regex("(?:^|[^A-Za-z0-9_@#/])#([^#]{0,80})$").find(prefix)
    val mentionQuery = mention?.groupValues?.get(1).orEmpty()
    val mentionOptions = if (mention == null) emptyList() else friends.filter {
        it.handle.contains(mentionQuery, true) || it.alias.contains(mentionQuery, true)
    }.sortedByDescending { it.handle.startsWith(mentionQuery, true) || it.alias.startsWith(mentionQuery, true) }.take(6)
    LaunchedEffect(ratingToken != null, source, actor, ratingRetry) {
        if (ratingToken != null) {
            ratingsLoading = true; ratingError = false
            profileResult {
                val collected = mutableListOf<HarborProfile.Rating>()
                val cursors = mutableSetOf<String>()
                var cursor: String? = null
                do {
                    val page = actor.read { HarborProfile.ratings(source, it, cursor) }
                    collected += page.items
                    cursor = page.nextCursor
                } while (cursor != null && cursors.add(cursor!!))
                collected.distinctBy { it.itemKey }
            }.onSuccess { ratings = it }.onFailure { ratingError = true }
            ratingsLoading = false
        }
    }
    fun send() {
        if (sending || field.text.isBlank()) return
        scope.launch {
            issue = submit(field.text, quote)
            if (issue == null) { field = TextFieldValue(); quote = null }
        }
    }
    if (!signedIn) {
        ProfileDashedBox { Text("Sign in to leave a comment", color = HarborColors.InkSubtle, fontSize = 13.sp) }
        return
    }
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(8.dp)) {
        mentionOptions.forEach { person ->
            Row(Modifier.fillMaxWidth().clickable {
                val start = caret - mentionQuery.length - 1
                val text = field.text.take(start) + "@${person.handle} " + field.text.drop(caret)
                field = TextFieldValue(text, TextRange(start + person.handle.length + 2))
            }.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(person.avatarUrl, person.alias, 28.dp)
                Text(person.alias.ifBlank { person.handle }, color = HarborColors.Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("@${person.handle}", color = HarborColors.InkSubtle, fontSize = 12.sp)
            }
        }
        if (ratingToken != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(sources) { person ->
                FilterChip(selected = source == person, onClick = { source = person }, label = { Text(if (person == handle) "This profile" else "@$person", fontSize = 12.sp) })
            } }
            val query = ratingToken.groupValues[1].trim()
            ratings.filter { it.title.contains(query, true) }.sortedByDescending { it.title.startsWith(query, true) }.take(6).forEach { rating ->
                TextButton(onClick = {
                    quote = ProfileQuote(source, rating.itemKey, rating.mediaType, rating.score)
                    val start = caret - ratingToken.groupValues[1].length - 1
                    field = TextFieldValue(field.text.take(start) + field.text.drop(caret), TextRange(start))
                }) { Text("${rating.title} · ${profileRatingScore(rating.score)}/10", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (ratingsLoading) Text("Loading ratings…", color = HarborColors.InkSubtle, fontSize = 12.sp)
            if (ratingError) TextButton(onClick = { ratingRetry++ }) { Text("The review could not be loaded. Retry", fontSize = 12.sp) }
        }
        quote?.let { q -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("@${q.handle} · ${q.key} · ${profileRatingScore(q.score)}/10", color = HarborColors.InkMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { quote = null }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, "Remove quote", modifier = Modifier.size(14.dp)) }
        } }
        BasicTextField(field, onValueChange = { field = it.copy(text = it.text.take(320)); issue = null },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp, max = 160.dp).focusRequester(focus).padding(horizontal = 8.dp, vertical = 6.dp)
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Enter && event.type == KeyEventType.KeyDown && (event.isCtrlPressed || event.isMetaPressed)) { send(); true } else false
                }, textStyle = LocalTextStyle.current.copy(color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 22.sp),
            cursorBrush = SolidColor(HarborColors.Accent), decorationBox = { inner ->
                Box { if (field.text.isEmpty()) Text("Leave a comment. No links. Type # to quote a rating.", color = HarborColors.InkSubtle, fontSize = 14.sp); inner() }
            })
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val remaining = 280 - field.text.length - (quote?.marker()?.length?.plus(1) ?: 0)
            val mentionsOverCap = commentMentions.findAll(field.text).map { it.groupValues[1].lowercase() }.distinct().count() > 5
            Text(issue ?: if (mentionsOverCap) "Only the first 5 mentions will be notified" else "$remaining left", color = if (issue != null || remaining < 0) ProfileDanger else HarborColors.InkSubtle,
                fontSize = 12.sp, modifier = Modifier.weight(1f))
            Button(onClick = { send() }, enabled = !sending && field.text.isNotBlank(), shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.heightIn(min = 44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Accent, contentColor = HarborColors.Canvas)) {
                Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp)); Text(if (sending) "Posting" else "Post", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProfileCommentRow(c: HarborProfile.Comment, actor: ProfileAccount, handle: String, sources: List<String>, friends: List<HarborProfile.Friend>,
    signedIn: Boolean, owner: Boolean, sending: Boolean, pending: Boolean, onOpen: (String) -> Unit, onDelete: () -> Unit,
    onLike: () -> Unit, onOpenMeta: ((Meta) -> Unit)? = null, submit: suspend (String, ProfileQuote?) -> String?) {
    var replying by remember(c.id) { mutableStateOf(false) }
    var contextOpen by remember { mutableStateOf(false) }
    var reveal by remember(c.body) { mutableStateOf(false) }
    val clipboard = LocalContext.current.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val match = quotePattern.find(c.body)
    val body = if (match == null) c.body else c.body.drop(match.value.length)
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = { contextOpen = true })) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clickable { onOpen(c.authorHandle) }) { ProfileAvatar(c.authorAvatarUrl, c.authorAlias, 36.dp) }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(c.authorAlias.ifBlank { c.authorHandle }, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).clickable { onOpen(c.authorHandle) })
                    if (c.authorVerified) Icon(Icons.Rounded.Verified, "Verified", tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                    Text("@${c.authorHandle}", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 100.dp))
                    Text("· ${profileTimeAgo(c.at)}", color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
                }
                if (match != null) ProfileQuotedRating(actor, ProfileQuote(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4].toDouble()), onOpen, onOpenMeta)
                if (body.isNotBlank()) {
                    if (!reveal && commentProfanity.containsMatchIn(body)) Text(commentProfanity.replace(body) { "••••" }, color = HarborColors.InkMuted,
                        fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 4.dp).clickable { reveal = true })
                    else ProfileMentionBody(body, onOpen)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = signedIn && !pending, onClick = onLike, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(if (c.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (c.liked) "Unlike comment" else "Like comment",
                            tint = if (c.liked) ProfileDanger else HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
                        if (c.likeCount > 0) Text(" ${c.likeCount}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                    if (signedIn) TextButton(onClick = { replying = !replying }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.Reply, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (replying) "Cancel" else "Reply", color = HarborColors.InkSubtle, fontSize = 12.sp)
                    }
                }
                if (replying) ProfileCommentCompose(actor, handle, sources, friends, signedIn, sending) { raw, quote ->
                    val issue = submit(raw, quote)
                    if (issue == null) replying = false
                    issue
                }
            }
            if (owner) IconButton(enabled = !pending, onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.DeleteOutline, "Delete comment", tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
            }
        }
    }
    if (contextOpen) AlertDialog(onDismissRequest = { contextOpen = false }, title = { Text("Comment") }, text = {
        Column {
            TextButton(onClick = { contextOpen = false; onOpen(c.authorHandle) }) { Text("Open profile") }
            TextButton(onClick = { clipboard.setPrimaryClip(ClipData.newPlainText("Comment", body.trim())); contextOpen = false }) { Text("Copy Text") }
            if (signedIn) {
                TextButton(enabled = !pending, onClick = { contextOpen = false; onLike() }) { Text(if (c.liked) "Unlike comment" else "Like comment") }
                TextButton(onClick = { contextOpen = false; replying = true }) { Text("Reply") }
            }
            if (owner) TextButton(enabled = !pending, onClick = { contextOpen = false; onDelete() }) { Text("Delete comment", color = ProfileDanger) }
        }
    }, confirmButton = { TextButton(onClick = { contextOpen = false }) { Text("Close") } })
}

@Composable
private fun ProfileMentionBody(body: String, onOpen: (String) -> Unit) {
    val accent = HarborColors.Accent
    val annotated = remember(body, accent) { buildAnnotatedString {
        append(body)
        val allowed = commentMentions.findAll(body).map { it.groupValues[1].lowercase() }.distinct().take(5).toSet()
        commentMentions.findAll(body).filter { it.groupValues[1].lowercase() in allowed }.forEach { mention ->
            addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium), mention.range.first, mention.range.last + 1)
            addStringAnnotation("mention", mention.groupValues[1], mention.range.first, mention.range.last + 1)
        }
    } }
    @Suppress("DEPRECATION")
    ClickableText(annotated, modifier = Modifier.padding(top = 4.dp), style = LocalTextStyle.current.copy(color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 22.sp),
        onClick = { offset -> annotated.getStringAnnotations("mention", offset, offset).firstOrNull()?.let { onOpen(it.item) } })
}

/** PC quoted-rating.tsx: resolve every page up to the matching review; never expose its marker. */
@Composable
private fun ProfileQuotedRating(actor: ProfileAccount, quote: ProfileQuote, onOpen: (String) -> Unit, onOpenMeta: ((Meta) -> Unit)?) {
    var rating by remember(quote, actor) { mutableStateOf<HarborProfile.Rating?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(quote, actor, retry) {
        loading = true; failed = false
        profileResult {
            var found: HarborProfile.Rating? = null
            var cursor: String? = null
            val visited = mutableSetOf<String>()
            do {
                val page = actor.read { HarborProfile.ratings(quote.handle, it, cursor) }
                found = page.items.firstOrNull { it.itemKey == quote.key && it.mediaType == quote.type }
                cursor = page.nextCursor
            } while (found == null && cursor != null && visited.add(cursor!!))
            found
        }.onSuccess { rating = it }.onFailure { failed = true }
        loading = false
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(12.dp), if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f)).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(HarborProfile.image(rating?.posterUrl), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.size(48.dp, 72.dp).glass(RoundedCornerShape(6.dp), HarborColors.Raised)
                .clickable(enabled = onOpenMeta != null) { onOpenMeta?.invoke(Meta(quote.key, quote.type, rating?.title.orEmpty(), rating?.posterUrl)) })
        Column(Modifier.weight(1f)) {
            Text("@${quote.handle} rated", color = HarborColors.InkSubtle, fontSize = 11.5.sp, modifier = Modifier.clickable { onOpen(quote.handle) })
            Text("${rating?.title ?: if (loading) "Loading rating…" else "Rating"}  ★ ${profileRatingScore(rating?.score ?: quote.score)}",
                color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            rating?.let { r -> if (!r.review.isNullOrBlank()) {
                if (r.spoiler && !revealed) TextButton(onClick = { revealed = true }) { Text("Show spoiler", fontSize = 12.sp) }
                else Text(r.review, color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
            } }
            if (failed) TextButton(onClick = { retry++ }) { Text("The review could not be loaded. Retry", fontSize = 11.5.sp) }
        }
    }
}
