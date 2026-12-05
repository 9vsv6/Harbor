package app.harbor.android.ui.profile

import androidx.compose.foundation.layout.displayCutoutPadding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun WatchingCard(w: HarborProfile.Watching) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(w) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    ProfileCard(when { w.kind == "party" -> "Watch party"; w.paused -> "Paused"; else -> "Watch now" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AsyncImage(HarborProfile.image(w.posterUrl), null, modifier = Modifier.size(46.dp, 68.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(w.title ?: "Something", color = HarborColors.Ink, fontSize = 14.sp)
                w.sub?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp) }
                w.partySize?.let { Text("$it aboard", color = HarborColors.InkSubtle, fontSize = 12.sp) }
                if (w.durationSec > 0) {
                    val elapsed = if (!w.paused && w.positionAt > 0) (now - w.positionAt).coerceAtLeast(0) / 1000.0 else 0.0
                    val position = (w.positionSec + elapsed).coerceIn(0.0, w.durationSec)
                    LinearProgressIndicator(progress = { (position / w.durationSec).toFloat() }, modifier = Modifier.fillMaxWidth())
                    Text("${clock(position)} / ${clock(w.durationSec)}", color = HarborColors.InkSubtle, fontSize = 11.sp)
                }
            }
        }
    }
}

private fun clock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
internal fun RatingPoster(r: HarborProfile.Rating) {
    Column(Modifier.width(104.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            AsyncImage(HarborProfile.image(r.posterUrl), r.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Elevated))
            Text("★${profileRatingScore(r.score)}", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas).padding(5.dp))
        }
        Text(r.title, color = HarborColors.Ink, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ProfileRatingsScreen(actor: ProfileAccount, handle: String, onBack: () -> Unit) {
    var ratings by remember { mutableStateOf<List<HarborProfile.Rating>>(emptyList()) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    suspend fun load(next: String?) {
        loading = true; error = null
        profileResult { actor.read { HarborProfile.ratings(handle, it, next) } }.onSuccess {
            ratings = (if (next == null) it.items else ratings + it.items).distinctBy { r -> r.itemKey }; cursor = it.nextCursor?.takeUnless { c -> c == next }
        }.onFailure { error = it.message }
        loading = false
    }
    LaunchedEffect(actor, handle, reload) { load(null) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(HarborColors.Canvas).systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("@$handle · Ratings", onBack)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(ratings.size, key = { ratings[it].itemKey }) { i ->
                val r = ratings[i]
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    RatingPoster(r)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.mediaType.replaceFirstChar { it.uppercase() }, color = HarborColors.InkSubtle, fontSize = 12.sp)
                        Text(profileDate(r.at), color = HarborColors.InkSubtle, fontSize = 12.sp)
                        var reveal by remember(r.itemKey) { mutableStateOf(false) }
                        if (r.spoiler && !reveal) ProfileAction("Show spoiler") { reveal = true }
                        else r.review?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp) }
                    }
                }
            }
            item {
                if (loading) CircularProgressIndicator()
                if (!loading && ratings.isEmpty() && error == null) Text("No ratings yet", color = HarborColors.InkSubtle)
                ProfileError(error)
                if (error != null) ProfileAction("Retry") { if (ratings.isEmpty()) reload++ else scope.launch { load(cursor) } }
                else if (cursor != null) ProfileAction("Load more", !loading) { scope.launch { load(cursor) } }
            }
        }
    }
}

/** Only text styles are rendered; links and embedded content never execute. */
internal fun profileBbcode(source: String): AnnotatedString = buildAnnotatedString {
    val stack = mutableListOf<Pair<String, Int>>()
    val tags = Regex("""\[(/?)([a-zA-Z]+)(?:=[^\]\r\n]*)?\]""")
    var previous = 0
    tags.findAll(source).forEach { match ->
        append(source.substring(previous, match.range.first))
        val name = match.groupValues[2].lowercase()
        if (match.groupValues[1].isEmpty()) {
            if (name == "br") append("\n") else stack.add(name to length)
        } else {
            val index = stack.indexOfLast { it.first == name }
            if (index >= 0) {
                val start = stack.removeAt(index).second
                val style = when (name) { "b" -> SpanStyle(fontWeight = FontWeight.Bold); "i" -> SpanStyle(fontStyle = FontStyle.Italic)
                    "u" -> SpanStyle(textDecoration = TextDecoration.Underline); "s" -> SpanStyle(textDecoration = TextDecoration.LineThrough); else -> null }
                if (style != null) addStyle(style, start, length)
                if (name in setOf("p", "quote", "list")) append("\n")
            }
        }
        previous = match.range.last + 1
    }
    append(source.substring(previous))
}
