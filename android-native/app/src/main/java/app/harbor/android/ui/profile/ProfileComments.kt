package app.harbor.android.ui.profile

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.launch

@Composable
internal fun ProfileComments(actor: ProfileAccount, handle: String, myHandle: String?, owner: Boolean, onOpen: (String) -> Unit) {
    var comments by remember(handle, actor) { mutableStateOf<List<HarborProfile.Comment>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(handle) { mutableStateOf("") }
    var reply by remember { mutableStateOf<HarborProfile.Comment?>(null) }
    var deleting by remember { mutableStateOf<HarborProfile.Comment?>(null) }
    var pending by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastPost by remember { mutableLongStateOf(0L) }
    var reload by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(5) }
    val scope = rememberCoroutineScope()
    suspend fun load(next: String? = null) {
        loading = true; error = null
        profileResult { actor.read { HarborProfile.comments(handle, it, next) } }.onSuccess { page ->
            comments = (if (next == null) page.comments else comments + page.comments).distinctBy { it.id }
            total = page.total ?: comments.size; cursor = page.nextCursor?.takeUnless { it == next }
        }.onFailure { error = it.message ?: "Could not load comments" }
        loading = false
    }
    LaunchedEffect(handle, actor, reload) { load() }
    ProfileCard("Comments${if (total > 0) " ($total)" else ""}") {
        if (myHandle == null) Text("Sign in to leave a comment", color = HarborColors.InkSubtle, fontSize = 13.sp)
        else {
            reply?.let { r -> TextButton(onClick = { reply = null }) { Text("Replying to ${r.authorAlias.ifBlank { r.authorHandle }} · Cancel", fontSize = 12.sp) } }
            ProfileTextField(value = draft, onValueChange = { draft = it.take(280) }, enabled = !sending,
                label = { Text(if (reply == null) "Leave a comment" else "Write a reply") }, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${draft.length}/280", fontSize = 11.sp) })
            ProfileAction(if (sending) "Posting…" else "Post", !sending && draft.isNotBlank()) {
                val body = draft.trim()
                val issue = when {
                    body.length < 2 -> "Say something first"
                    Regex("(?i)\\b((https?://|www\\.)\\S+|[a-z0-9-]+\\.(com|net|org|io|gg|xyz|link|ru|tv)\\b\\S*)").containsMatchIn(body) -> "Links are not allowed in comments"
                    Regex("(.)\\1{6,}").containsMatchIn(body) -> "That looks like spam, try rephrasing"
                    lastPost > 0 && SystemClock.elapsedRealtime() - lastPost < 15000 -> "Slow down a moment before posting again"
                    else -> null
                }
                if (issue != null) error = issue else {
                    sending = true; error = null
                    scope.launch {
                        profileResult { actor.write { HarborProfile.post(handle, body, reply?.id, it) } }.onSuccess { posted ->
                            comments = (listOf(posted) + comments).distinctBy { it.id }; total++; draft = ""; reply = null; lastPost = SystemClock.elapsedRealtime()
                        }.onFailure { error = it.message ?: "Couldn't post right now, try again" }
                        sending = false
                    }
                }
            }
        }
        if (loading && comments.isEmpty()) CircularProgressIndicator(Modifier.size(24.dp))
        if (!loading && comments.isEmpty() && error == null) Text("No comments yet. Be the first to say hello.", color = HarborColors.InkSubtle, fontSize = 13.sp)
        val ids = comments.map { it.id }.toSet()
        val roots = comments.filter { it.parentId == null || it.parentId !in ids }
        val children = comments.filter { it.parentId in ids }.groupBy { it.parentId }
        val visible = roots.take(shown)
        val row: @Composable (HarborProfile.Comment, Boolean) -> Unit = { c, indent ->
            Column(Modifier.fillMaxWidth().padding(start = if (indent) 22.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onOpen(c.authorHandle) }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileAvatar(c.authorAvatarUrl, c.authorAlias.ifBlank { c.authorHandle }, 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(c.authorAlias.ifBlank { c.authorHandle } + if (c.authorVerified) " ✓" else "", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(profileDate(c.at) + if (c.edited) " · edited" else "", color = HarborColors.InkSubtle, fontSize = 11.sp)
                    }
                }
                Text(c.body, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 21.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = myHandle != null && c.id !in pending, onClick = {
                        pending = pending + c.id; error = null
                        scope.launch {
                            profileResult { actor.write { HarborProfile.like(handle, c.id, !c.liked, it) } }.onSuccess { result ->
                                comments = comments.map { if (it.id == c.id) it.copy(liked = result.liked, likeCount = result.likeCount) else it }
                            }.onFailure { error = it.message }
                            pending = pending - c.id
                        }
                    }) { Text("${if (c.liked) "♥" else "♡"} ${c.likeCount}", fontSize = 12.sp, color = if (c.liked) HarborColors.Accent else HarborColors.InkSubtle) }
                    if (myHandle != null) TextButton(onClick = { reply = c }) { Text("Reply", fontSize = 12.sp) }
                    if (myHandle != null && (owner || c.authorHandle.equals(myHandle, true))) TextButton(
                        enabled = c.id !in pending, onClick = { deleting = c }) { Text("Delete", color = HarborColors.InkSubtle, fontSize = 12.sp) }
                }
            }
        }
        visible.forEach { c ->
            key(c.id) { row(c, false) }
            // Flatten descendants under their root so paged replies never disappear.
            fun descendants(id: String, visited: Set<String>): List<HarborProfile.Comment> = children[id].orEmpty()
                .filter { it.id !in visited }.sortedBy { it.at }.flatMap { listOf(it) + descendants(it.id, visited + it.id) }
            descendants(c.id, setOf(c.id)).forEach { child -> key(child.id) { row(child, true) } }
        }
        ProfileError(error)
        if (error != null && comments.isEmpty()) ProfileAction("Retry", !loading) { reload++ }
        if (roots.size > shown || cursor != null) ProfileAction("Show more", !loading) {
            shown += 12
            if (shown >= roots.size && cursor != null) scope.launch { load(cursor) }
        }
    }
    deleting?.let { c -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete comment?") },
        text = { Text("This comment will be removed from the profile.") },
        confirmButton = { TextButton(onClick = {
            deleting = null; pending = pending + c.id
            scope.launch {
                profileResult { actor.write { HarborProfile.delete(handle, c.id, it) } }.onSuccess {
                    comments = comments.filter { it.id != c.id }; total = (total - 1).coerceAtLeast(0); load()
                }.onFailure { error = it.message }
                pending = pending - c.id
            }
        }) { Text("Delete", color = ProfileDanger) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }) }
}
