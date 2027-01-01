package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.layout.displayCutoutPadding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.serialization.json.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** PC minecraft-card.tsx and profile-audio-card.tsx provider embeds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileAsideMedia(raw: JsonObject) {
    val audio = raw.profileText("audioUrl")
    val youtube = profileYoutubeId(audio)
    val spotify = Regex("(?:spotify:|open\\.spotify\\.com/(?:intl-[^/]+/)?)(track|album|playlist|artist|episode|show)[:/]([A-Za-z0-9]+)").find(audio)
    when {
        spotify != null -> ProfileEmbed("https://open.spotify.com/embed/${spotify.groupValues[1]}/${spotify.groupValues[2]}", 152)
        youtube != null -> ProfileAudioCard(audio, youtube)
        UriHost(audio) in listOf("soundcloud.com", "www.soundcloud.com", "on.soundcloud.com") ->
            ProfileEmbed("https://w.soundcloud.com/player/?url=${HarborSocial.enc(audio)}&auto_play=false", 152)
    }
    val name = raw.profileText("minecraftName").trim()
    if (!Regex("[A-Za-z0-9_]{3,16}").matches(name)) return
    var pose by remember(name) { mutableStateOf("body") }
    var failed by remember(name, pose) { mutableStateOf(false) }
    val hideTitle = ((raw["isOwner"] as? JsonPrimitive)?.booleanOrNull == true || (raw["customEnabled"] as? JsonPrimitive)?.booleanOrNull == true) && (raw["hideCardTitles"] as? JsonPrimitive)?.booleanOrNull == true
    ProfileCard("Minecraft", hideTitle = hideTitle) {
        Box(Modifier.fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(HarborColors.Accent.copy(alpha = 0.18f), HarborColors.Surface))), contentAlignment = Alignment.Center) {
            profileLink(raw.profileText("minecraftBg"))?.takeIf { it.startsWith("https://") }?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(HarborColors.Canvas.copy(alpha = 0.25f)))
            }
            if (failed) Text("Could not load that skin.", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
            else AsyncImage("https://mc-heads.net/$pose/${HarborSocial.enc(name)}/256", "$name Minecraft skin", onError = { failed = true },
                modifier = Modifier.height(240.dp), contentScale = ContentScale.Fit, filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NameText(name, color = HarborColors.Ink, fontSize = 13.sp, modifier = Modifier.fillMaxWidth(), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            listOf("body" to "3D", "player" to "Flat", "combo" to "Combo", "head" to "Head", "avatar" to "Face").forEach { (path, label) ->
                FilterChip(selected = pose == path, onClick = { pose = path; failed = false }, label = { Text(label, fontSize = 11.5.sp) })
            }
        }
    }
}

private fun UriHost(value: String): String? = runCatching { android.net.Uri.parse(value).takeIf { it.scheme == "https" }?.host }.getOrNull()

/** PC simkl-card.tsx / letterboxd-card.tsx: public identity, statistics and published lists. */
@Composable
internal fun ProfilePublishedService(service: String, data: JsonObject, owner: Boolean, hideTitle: Boolean = false, onManage: (() -> Unit)? = null) {
    if (app.harbor.android.perf.Perf.isTv) { ProfilePublishedServiceTv(service, data, owner); return }
    val username = data.profileText("username")
    val name = data.profileText("displayName").ifBlank { username }
    if (name.isBlank()) return
    val uri = LocalUriHandler.current
    var error by remember { mutableStateOf<String?>(null) }
    val link = profileLink(data.profileText("profileUrl")) ?: if (username.isNotBlank())
        "https://${if (service == "Simkl") "simkl.com" else "letterboxd.com"}/${HarborSocial.enc(username)}/" else null
    ProfileServiceShell(service, hideTitle) {
        Row(Modifier.fillMaxWidth().heightIn(min = 86.dp).background(if (HarborGlass.on) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas.copy(alpha = 0.4f))
            .clickable(enabled = link != null) { runCatching { uri.openUri(link!!) }.onFailure { error = "Could not open link" } }.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (service == "Simkl") ProfileAvatar(data.profileText("avatar"), name, 54.dp)
            else ProfileServiceMark(service, 54.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (owner) "CONNECTED" else "ON ${service.uppercase()}", color = HarborColors.Accent, fontSize = 10.5.sp, letterSpacing = 1.4.sp)
                    val account = data.profileText("accountType")
                    if (account in listOf("vip", "vip_plus")) Text(if (account == "vip_plus") "VIP+" else "VIP", color = HarborColors.Accent, fontSize = 9.5.sp,
                        modifier = Modifier.background(HarborColors.Accent.copy(alpha = .15f), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
                NameText(name, color = HarborColors.Ink, fontFamily = app.harbor.android.ui.HarborFonts.display(app.harbor.android.ui.HarborDisplay.fontPair),
                    fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val lastWatched = if (service == "Simkl") data.record("stats").text("lastWatchedAt") else ""
                if (lastWatched.isNotBlank()) Text("Last watched ${profileTimeAgo(lastWatched)}", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                else if (username != name && username.isNotBlank()) Text("@$username", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
            }
            if (link != null) Icon(Icons.Rounded.OpenInNew, "Open $service profile", tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val stats = if (service == "Simkl") data["stats"] as? JsonObject else data
            if (stats == null) ProfileEmptyText("Nothing tracked on Simkl yet") else {
                val fields = if (service == "Simkl") listOf("moviesCompleted" to "Movies", "showsCompleted" to "Shows", "totalCompleted" to "Watched")
                    else listOf("listCount" to "Lists", "filmCount" to "Films")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { fields.forEach { (key, label) ->
                    Column(Modifier.weight(1f).glass(RoundedCornerShape(6.dp), HarborColors.Elevated, HarborColors.EdgeSoft).padding(horizontal = 8.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(heroCompactNumber(stats.profileText(key).toIntOrNull() ?: 0), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 10.5.sp, letterSpacing = 1.sp)
                    }
                } }
            }
            if (service == "Letterboxd") {
                val lists = data.profileObjects("lists").take(4)
                if (lists.isEmpty()) ProfileEmptyText("No Letterboxd lists shared yet")
                lists.forEach { list -> Row(Modifier.fillMaxWidth().padding(top = 8.dp).glass(RoundedCornerShape(6.dp), HarborColors.Canvas).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(list.profileText("name"), color = HarborColors.InkMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    list.profileText("filmCount").takeIf { it.isNotBlank() && it != "0" }?.let { Text("$it films", color = HarborColors.InkSubtle, fontSize = 11.5.sp) }
                } }
            }
            if (owner && onManage != null) OutlinedButton(onClick = onManage, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = RoundedCornerShape(6.dp), border = androidx.compose.foundation.BorderStroke(1.dp, HarborColors.EdgeSoft)) {
                Icon(Icons.Rounded.Tune, null, modifier = Modifier.size(14.dp), tint = HarborColors.InkSubtle)
                Spacer(Modifier.width(8.dp)); Text("Manage connection", color = HarborColors.InkSubtle, fontSize = 13.sp)
            }
            ProfileError(error)
        }
    }
}

@Composable
internal fun WatchingCard(w: HarborProfile.Watching, raw: JsonObject? = null, onOpenMeta: ((Meta) -> Unit)? = null) {
    if (w.kind != "party" && w.title.isNullOrBlank()) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(w) { if (!w.paused && w.positionAt > 0 && w.durationSec > 0) while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val type = raw?.profileText("metaType").orEmpty()
    val id = raw?.profileText("metaId").orEmpty()
    val label = when { w.kind == "party" -> "Watch party"; w.paused -> "Paused"; type == "manga" -> "Read now"; else -> "Watch now" }
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(8.dp), HarborColors.Surface, HarborColors.EdgeSoft).clickable(enabled = id.isNotBlank() && onOpenMeta != null) {
            onOpenMeta?.invoke(Meta(id, type.ifBlank { "movie" }, w.title.orEmpty(), w.posterUrl))
        }.padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(46.dp, 68.dp).glass(RoundedCornerShape(8.dp), HarborColors.Raised), contentAlignment = Alignment.Center) {
                Icon(if (w.kind == "party") Icons.Rounded.PeopleOutline else Icons.Rounded.PlayArrow, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                AsyncImage(HarborProfile.image(w.posterUrl), null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (w.kind == "party") Icons.Rounded.PeopleOutline else Icons.Rounded.PlayArrow, null, tint = HarborColors.Accent, modifier = Modifier.size(12.dp))
                    Text(label.uppercase(), color = HarborColors.Accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
                }
                Text(w.title ?: "something", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = if (w.kind == "party" && w.partySize != null) "${w.partySize} aboard" + if (w.sub.isNullOrBlank()) "" else " · ${w.sub}" else w.sub.orEmpty()
                if (sub.isNotBlank()) Text(sub, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (w.durationSec > 0) {
                    val elapsed = if (!w.paused && w.positionAt > 0) (now - w.positionAt).coerceAtLeast(0) / 1000.0 else 0.0
                    val position = (w.positionSec + elapsed).coerceIn(0.0, w.durationSec)
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(4.dp).glass(RoundedCornerShape(50), HarborColors.Raised)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((position / w.durationSec).toFloat()).background(HarborColors.Accent))
                    }
                    Text("${clock(position)} / ${clock(w.durationSec)}", color = HarborColors.InkMuted, fontSize = 11.5.sp)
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
internal fun RatingPoster(r: HarborProfile.Rating, onOpenMeta: ((Meta) -> Unit)? = null) {
    Column(Modifier.width(104.dp).clickable(enabled = onOpenMeta != null) { onOpenMeta?.invoke(Meta(r.itemKey, r.mediaType, r.title, r.posterUrl)) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            AsyncImage(HarborProfile.image(r.posterUrl), r.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(RoundedCornerShape(6.dp), HarborColors.Elevated))
            Row(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.75f))
                .padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Star, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(10.dp))
                Text(profileRatingScore(r.score), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        NameText(r.title, color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ProfileRatingsScreen(actor: ProfileAccount, handle: String, onBack: () -> Unit, onQuote: ((HarborProfile.Rating) -> Unit)? = null, onOpenMeta: ((Meta) -> Unit)? = null) {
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
    Column(Modifier.fillMaxSize().harborPage().systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("@$handle · Ratings", onBack)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(ratings.size, key = { ratings[it].itemKey }) { i ->
                val r = ratings[i]
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    RatingPoster(r, onOpenMeta)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.mediaType.replaceFirstChar { it.uppercase() }, color = HarborColors.InkSubtle, fontSize = 12.sp)
                        Text(profileDate(r.at), color = HarborColors.InkSubtle, fontSize = 12.sp)
                        var reveal by remember(r.itemKey) { mutableStateOf(false) }
                        if (r.spoiler && !reveal) ProfileAction("Show spoiler") { reveal = true }
                        else r.review?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp) }
                        if (onQuote != null) ProfileIconAction("Comment on profile", Icons.Rounded.ChatBubbleOutline, compact = true) { onQuote(r) }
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

/** PC lib/social/bbcode.ts: bounded text styles, explicit links, and literal unknown tags. */
internal fun profileBbcode(source: String): AnnotatedString = buildAnnotatedString {
    data class Frame(val name: String, val argument: String, val start: Int)
    val stack = mutableListOf<Frame>()
    val tags = Regex("""\[(/?)(b|i|u|s|h|quote|code|list|color|size|url)(?:=([^\]\r\n]*))?\]|\[\*\]""", RegexOption.IGNORE_CASE)
    val clean = source.take(20000)
    fun close(frame: Frame) {
        val style = when (frame.name) {
            "b" -> SpanStyle(fontWeight = FontWeight.Bold)
            "i" -> SpanStyle(fontStyle = FontStyle.Italic)
            "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
            "s" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            "h" -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 17.5.sp)
            "code" -> SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, background = HarborColors.Elevated)
            "color" -> runCatching { SpanStyle(color = androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(frame.argument))) }.getOrNull()
            "size" -> frame.argument.toIntOrNull()?.coerceIn(1, 7)?.let {
                SpanStyle(fontSize = (14f * listOf(0.85f, 0.85f, 1f, 1.15f, 1.4f, 1.7f, 2.1f, 2.6f)[it]).sp)
            }
            else -> null
        }
        if (style != null) addStyle(style, frame.start, length)
        if (frame.name == "url") {
            profileLink(frame.argument.ifBlank { toString().substring(frame.start) })?.let {
                addStringAnnotation("url", it, frame.start, length)
                addStyle(SpanStyle(color = HarborColors.Accent, textDecoration = TextDecoration.Underline), frame.start, length)
            }
        }
        if (frame.name in listOf("h", "quote", "list")) append("\n")
    }
    var previous = 0
    tags.findAll(clean).forEach { match ->
        append(clean.substring(previous, match.range.first))
        val name = match.groupValues[2].lowercase()
        when {
            match.value == "[*]" -> append("\n• ")
            match.groupValues[1].isEmpty() && stack.size < 12 -> {
                if (name in listOf("h", "quote", "list") && length > 0) append("\n")
                stack.add(Frame(name, match.groupValues[3], length))
            }
            match.groupValues[1].isNotEmpty() && stack.any { it.name == name } -> {
                do { val frame = stack.removeAt(stack.lastIndex); close(frame) } while (frame.name != name)
            }
            else -> append(match.value)
        }
        previous = match.range.last + 1
    }
    append(clean.substring(previous))
    while (stack.isNotEmpty()) close(stack.removeAt(stack.lastIndex))
    val text = toString()
    Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE).findAll(text).forEach { match ->
        val target = match.value.trimEnd('.', ',', ';', '!', '?', ')', ']')
        profileLink(target)?.let {
            if (toAnnotatedString().getStringAnnotations("url", match.range.first, match.range.first + target.length).isEmpty()) {
                addStringAnnotation("url", it, match.range.first, match.range.first + target.length)
                addStyle(SpanStyle(color = HarborColors.Accent, textDecoration = TextDecoration.Underline), match.range.first, match.range.first + target.length)
            }
        }
    }
    Regex("(?<![A-Za-z0-9_])@([A-Za-z0-9][A-Za-z0-9_.-]{1,23})").findAll(text).forEach {
        addStringAnnotation("mention", it.groupValues[1], it.range.first, it.range.last + 1)
        addStyle(SpanStyle(color = HarborColors.Accent, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
    }
}

/** PC BBCode links permit HTTP(S), excluding redirect/tracking hosts. */
internal fun profileLink(value: String): String? = runCatching {
    val uri = java.net.URI(value.trim())
    val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
    val blocked = setOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "buff.ly", "is.gd", "cutt.ly", "rebrand.ly", "shorturl.at", "rb.gy", "adf.ly", "grabify.link", "iplogger.org", "iplogger.com", "blasze.tk")
    value.trim().takeIf { uri.scheme?.lowercase() in listOf("http", "https") && host.isNotBlank() && host !in blocked }
}.getOrNull()

/** PC use-favorites.ts: use the existing social session; keep other categories when saving. */
internal suspend fun readProfileFavorites(actor: ProfileAccount, handle: String): JsonObject = actor.read { token ->
    val summary = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
        ?: error("Could not load favourites.")
    summary["favorites"] as? JsonObject ?: JsonObject(emptyMap())
}

private fun JsonObject.favoriteText(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun favoriteItems(value: JsonObject?, kind: String): List<JsonObject> = (value?.get(kind) as? JsonArray)
    ?.mapNotNull { it as? JsonObject }?.filter { it.favoriteText("id").isNotBlank() && it.favoriteText("name").isNotBlank() }
    ?.distinctBy { it.favoriteText("id") }?.take(12).orEmpty()

private fun favoriteLink(value: String): String? = value.takeIf {
    val uri = android.net.Uri.parse(it)
    uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank()
}

/** PC favorites-card.tsx / favorites-showcase.tsx: 108px posters and 88px artist portraits. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProfileFavoritesCard(p: HarborProfile.Summary, actor: ProfileAccount, favorites: JsonObject?,
    onSaved: (JsonObject) -> Unit, kind: String, ownHandle: String? = null, hideTitle: Boolean = false) {
    val entries = favoriteItems(favorites, kind)
    var picking by remember(p.handle, kind) { mutableStateOf(false) }
    var contextItem by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var ownFavorites by remember(ownHandle, actor) { mutableStateOf<JsonObject?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(contextItem, ownHandle, actor) {
        if (contextItem != null && ownHandle != null) profileResult { readProfileFavorites(actor, ownHandle) }.onSuccess { ownFavorites = it }
    }
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val title = when (kind) { "game" -> "Games"; "book" -> "Books"; else -> "Music" }
    if (!p.isOwner && entries.isEmpty()) return
    ProfileCard(title, hideTitle = hideTitle, subtitle = "Favourites" + if (entries.isNotEmpty()) " · ${entries.size}" else "", action = {
        if (p.isOwner && entries.isNotEmpty()) ProfileIconAction("Edit", Icons.Rounded.Edit, compact = true) { picking = true }
    }) {
        if (entries.isEmpty()) ProfileDashedBox(Modifier.heightIn(min = 96.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = favorites != null) { picking = true }) {
            Icon(Icons.Rounded.AddCircleOutline, null, tint = HarborColors.InkMuted, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(8.dp))
            Text(when (kind) { "game" -> "Add favourite games"; "book" -> "Add favourite books"; else -> "Add favourite artists" },
                color = HarborColors.InkMuted, fontSize = 13.sp)
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { it.favoriteText("id") }) { item ->
                Column(Modifier.width(if (kind == "music") 100.dp else 108.dp).combinedClickable(
                    onClick = { favoriteLink(item.favoriteText("url"))?.let { link ->
                        runCatching { uri.openUri(link) }.onFailure { error = "Could not open link" }
                    } }, onLongClick = { contextItem = item }),
                    horizontalAlignment = if (kind == "music") Alignment.CenterHorizontally else Alignment.Start) {
                    FavoriteCover(item, kind, large = true)
                    Text(item.favoriteText("name"), color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        ProfileError(error)
    }
    if (picking && favorites != null) ProfileFavoritesPicker(actor, p.handle, kind, favorites,
        onClose = { picking = false }, onSaved = { onSaved(it); picking = false })
    contextItem?.let { item ->
        val link = favoriteLink(item.favoriteText("url"))
        AlertDialog(onDismissRequest = { contextItem = null }, title = { Text(item.favoriteText("name")) }, text = {
            Column {
                val already = favoriteItems(ownFavorites, kind).any { it.favoriteText("id") == item.favoriteText("id") }
                TextButton(enabled = ownHandle != null && !already && !adding, onClick = {
                    adding = true; error = null
                    scope.launch {
                        profileResult { actor.write { token ->
                            val current = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(ownHandle!!)}", token) as? JsonObject
                                ?: error("Could not load your profile.")
                            check((current["isOwner"] as? JsonPrimitive)?.booleanOrNull == true) { "The active profile changed." }
                            val previous = current["favorites"] as? JsonObject ?: JsonObject(emptyMap())
                            val selected = favoriteItems(previous, kind)
                            check(selected.size < 12 || selected.any { it.favoriteText("id") == item.favoriteText("id") }) { "Your profile already has 12 items in this category." }
                            val next = JsonObject(previous.toMutableMap().apply {
                                put(kind, JsonArray((selected + item).distinctBy { it.favoriteText("id") }))
                            })
                            val response = HarborSocial.call("PATCH", "/social/me/profile", token, buildJsonObject { put("favorites", next) }) as? JsonObject
                                ?: error("Could not save favourites.")
                            val echoed = response["favorites"] as? JsonObject ?: error("Could not confirm the update.")
                            check(favoriteItems(echoed, kind).any { it.favoriteText("id") == item.favoriteText("id") }) { "Could not confirm the update." }
                            echoed
                        } }.onSuccess { ownFavorites = it; if (p.isOwner) onSaved(it); contextItem = null }.onFailure { error = it.message }
                        adding = false
                    }
                }) { Text(if (already) "Already in my profile" else if (adding) "Adding…" else "Add to my profile") }
                if (ownHandle == null) Text("Sign in to Harbor to add items to your profile.", color = HarborColors.InkSubtle, fontSize = 12.sp)
                if (link != null) {
                    TextButton(onClick = {
                        runCatching { uri.openUri(link) }.onFailure { error = "Could not open link" }; contextItem = null
                    }) { Text(if (kind == "game") "Open game page" else "Open page") }
                    TextButton(onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText(item.favoriteText("name"), link))
                        contextItem = null
                    }) { Text(if (kind == "game") "Copy game link" else "Copy link") }
                }
            }
        }, confirmButton = { TextButton(onClick = { contextItem = null }) { Text("Close") } })
    }
}

@Composable
private fun FavoriteCover(item: JsonObject, kind: String, large: Boolean) {
    if (kind == "music") ProfileAvatar(item.favoriteText("image"), item.favoriteText("name"), if (large) 88.dp else 40.dp)
    else AsyncImage(item.favoriteText("image").ifBlank { null }, item.favoriteText("name"), contentScale = ContentScale.Crop,
        modifier = Modifier.size(if (large) 108.dp else 36.dp, if (large) 162.dp else 54.dp)
            .glass(RoundedCornerShape(6.dp), HarborColors.Raised))
}

/** PC favorites-picker.tsx: draft selection, ordering, cap, cancellation and verified save. */
@Composable
private fun ProfileFavoritesPicker(actor: ProfileAccount, handle: String, kind: String, initial: JsonObject,
    onClose: () -> Unit, onSaved: (JsonObject) -> Unit) {
    var selected by remember { mutableStateOf(favoriteItems(initial, kind)) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val noun = when (kind) { "game" -> "games"; "book" -> "books"; else -> "artists" }
    LaunchedEffect(kind, query, attempt) {
        error = null; results = emptyList(); searching = query.trim().length >= 2
        if (searching) {
            delay(app.harbor.android.ui.TYPING_PAUSE)
            profileResult { searchProfileFavorites(kind, query.trim()) }.onSuccess { results = it }
                .onFailure { error = when (kind) { "game" -> "Could not reach the game database"; "book" -> "Could not reach the book database"; else -> "Could not reach the music database" } }
            searching = false
        }
    }
    val icon = when (kind) { "game" -> Icons.Rounded.SportsEsports; "book" -> Icons.AutoMirrored.Rounded.MenuBook; else -> Icons.Rounded.MusicNote }
    val typed = query.trim().length >= 2
    ProfileModal("Favourite ${if (kind == "music") "music" else noun}", onClose, maxWidth = 672.dp, busy = saving, note = "${selected.size}/12") {
        Text("Pick up to 12 $noun to show on your profile.", color = HarborColors.InkMuted, fontSize = 13.5.sp)
        ProfileTextField(query, { query = it.take(120) }, label = { Text("Search $noun") }, singleLine = true, enabled = !saving, modifier = Modifier.fillMaxWidth(), leading = Icons.Rounded.Search)
        // What you picked, in order; a search shows its results in the same place.
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!typed) {
                if (selected.isEmpty()) ProfileModalEmpty(icon, when (kind) { "game" -> "Search for a game"; "book" -> "Search for a book"; else -> "Search for an artist" },
                    if (kind == "music") "Type a name to find their photo." else "Type a title to find its cover art.")
                selected.forEachIndexed { index, item ->
                    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp), HarborColors.Elevated).padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProfileOrderBadge(index + 1)
                        FavoriteCover(item, kind, large = false)
                        Text(item.favoriteText("name"), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selected.size > 1) ProfileMoveButtons(index, selected.lastIndex, !saving) { to -> selected = selected.toMutableList().apply { add(to, removeAt(index)) } }
                            Box(Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(enabled = !saving) { selected = selected.filterNot { it.favoriteText("id") == item.favoriteText("id") } }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Close, "Remove", tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            } else {
                if (searching) Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp) }
                else if (error == null && results.isEmpty()) ProfileModalEmpty(icon, "No $noun match that search", "Check the spelling or try a shorter search.")
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = if (maxWidth < 560.dp) 3 else 4
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        results.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { item ->
                                    val index = selected.indexOfFirst { it.favoriteText("id") == item.favoriteText("id") }
                                    val shape = if (kind == "music") androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(12.dp)
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = !saving && (index >= 0 || selected.size < 12)) {
                                        selected = if (index >= 0) selected.filterIndexed { i, _ -> i != index } else selected + item
                                    }, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Box(Modifier.fillMaxWidth().aspectRatio(if (kind == "music") 1f else 2f / 3f)) {
                                            AsyncImage(item.favoriteText("image"), null, contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize().glass(shape, HarborColors.Elevated).then(if (index >= 0) Modifier.border(2.dp, HarborColors.Accent, shape) else Modifier))
                                            ProfileOrderBadge(index + 1, Modifier.align(Alignment.TopEnd).padding(6.dp))
                                        }
                                        Text(item.favoriteText("name"), color = HarborColors.Ink, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            textAlign = if (kind == "music") androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            if (selected.size == 12) Text("That's 12 $noun. Remove one to add another.", color = HarborColors.InkMuted, fontSize = 13.sp)
            ProfileError(error)
            if (error != null) ProfileAction("Try again", !saving) { attempt++ }
        }
        ProfileModalButton(if (saving) "Saving" else "Save", busy = saving) {
            saving = true; error = null
            scope.launch {
                profileResult {
                    actor.write { token ->
                        val current = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}", token) as? JsonObject
                            ?: error("Your profile items could not be read safely. No changes were made.")
                        check((current["isOwner"] as? JsonPrimitive)?.booleanOrNull == true) { "The active profile changed." }
                        val previous = current["favorites"] as? JsonObject ?: JsonObject(emptyMap())
                        val next = JsonObject(previous.toMutableMap().apply { put(kind, JsonArray(selected)) })
                        val response = HarborSocial.call("PATCH", "/social/me/profile", token, buildJsonObject {
                            put("favorites", next)
                            if (listOf("game", "book", "music").all { favoriteItems(next, it).isEmpty() }) put("clearFavorites", true)
                        }) as? JsonObject ?: error("Could not save favourites.")
                        val echoed = response["favorites"] as? JsonObject ?: JsonObject(emptyMap())
                        check(listOf("game", "book", "music").all { category ->
                            favoriteItems(echoed, category).map { it.favoriteText("id") } == favoriteItems(next, category).map { it.favoriteText("id") }
                        }) { "The server did not save the requested profile items." }
                        echoed
                    }
                }.onSuccess(onSaved).onFailure { error = it.message ?: "Could not save favourites." }
                saving = false
            }
        }
    }
}

/** PC providers/books.ts, artists.ts and the keyless Steam fallback in games.ts. */
private suspend fun searchProfileFavorites(kind: String, query: String): List<JsonObject> = withTimeout(12_000) {
    val q = HarborSocial.enc(query)
    val url = when (kind) {
        "book" -> "https://openlibrary.org/search.json?q=$q&fields=key,title,author_name,cover_i,cover_edition_key&limit=24"
        "music" -> "https://api.deezer.com/search/artist?q=$q&limit=24"
        else -> "https://store.steampowered.com/api/storesearch/?term=$q&l=english&cc=US"
    }
    val response = Net.parseObject(Net.get(url))
    check(response["error"] == null) { "Search failed." }
    val key = when (kind) { "book" -> "docs"; "music" -> "data"; else -> "items" }
    val rows = response[key] as? JsonArray ?: error("Search returned an unexpected response.")
    rows.mapNotNull { it as? JsonObject }.mapNotNull { item ->
        val id: String
        val name: String
        val image: String
        val link: String
        val source: String
        when (kind) {
            "book" -> {
                val work = item.favoriteText("key").removePrefix("/works/")
                if (work.isBlank()) return@mapNotNull null
                id = "openlibrary:$work"; name = item.favoriteText("title"); source = "openlibrary"
                val cover = item.favoriteText("cover_i")
                val edition = item.favoriteText("cover_edition_key")
                image = when { cover.isNotBlank() -> "https://covers.openlibrary.org/b/id/$cover-L.jpg?default=false"
                    edition.isNotBlank() -> "https://covers.openlibrary.org/b/olid/$edition-L.jpg?default=false"; else -> return@mapNotNull null }
                link = "https://openlibrary.org/works/$work"
            }
            "music" -> {
                val artist = item.favoriteText("id")
                if (artist.isBlank()) return@mapNotNull null
                id = "deezer:$artist"; name = item.favoriteText("name"); source = "deezer"
                image = listOf("picture_big", "picture_medium", "picture_xl").map { item.favoriteText(it) }
                    .firstOrNull { it.isNotBlank() && !it.contains("d41d8cd98f00b204e9800998ecf8427e") } ?: return@mapNotNull null
                link = item.favoriteText("link").ifBlank { "https://www.deezer.com/artist/$artist" }
            }
            else -> {
                val app = item.favoriteText("id")
                name = item.favoriteText("name")
                if (app.isBlank() || Regex("(?i)\\b(soundtrack|ost|original score|demo|art\\s?book|wallpaper|dedicated server|trailer)\\b").containsMatchIn(name)) return@mapNotNull null
                id = "steam:$app"; source = "steam"
                image = "https://cdn.cloudflare.steamstatic.com/steam/apps/$app/library_600x900_2x.jpg"
                link = "https://store.steampowered.com/app/$app"
            }
        }
        if (name.isBlank()) return@mapNotNull null
        buildJsonObject {
            put("kind", kind); put("id", id); put("name", name); put("image", image); put("url", link); put("source", source)
            if (kind == "book") (item["author_name"] as? JsonArray)?.firstOrNull()?.let { put("sub", it) }
        }
    }.distinctBy { it.favoriteText("id") }.take(24)
}

@Composable
private fun ProfilePublishedServiceTv(service: String, data: JsonObject, owner: Boolean) {
    val username = data.profileText("username")
    val name = data.profileText("displayName").ifBlank { username }
    if (name.isBlank()) return
    val uri = LocalUriHandler.current
    var error by remember { mutableStateOf<String?>(null) }
    val link = profileLink(data.profileText("profileUrl")) ?: if (username.isNotBlank())
        "https://${if (service == "Simkl") "simkl.com" else "letterboxd.com"}/${HarborSocial.enc(username)}/" else null
    ProfileCard(service) {
        Row(Modifier.fillMaxWidth().heightIn(min = 86.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas.copy(alpha = 0.4f))
            .clickable(enabled = link != null) { runCatching { uri.openUri(link!!) }.onFailure { error = "Could not open link" } }.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (service == "Simkl") ProfileAvatar(data.profileText("avatar"), name, 54.dp)
            else ProfileSocialIcons.icon("letterboxd")?.let { Icon(it, null, tint = ProfileSocialIcons.tint("letterboxd") ?: HarborColors.Ink, modifier = Modifier.size(54.dp)) }
            Column(Modifier.weight(1f)) {
                Text(if (owner) "Connected" else app.harbor.android.i18n.I18n.with("On {name}", service), color = HarborColors.Accent, fontSize = 10.5.sp, letterSpacing = 1.4.sp)
                NameText(name, color = HarborColors.Ink, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (username != name && username.isNotBlank()) Text("@$username", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                val account = data.profileText("accountType")
                if (account in listOf("vip", "vip_plus")) Text(if (account == "vip_plus") "VIP+" else "VIP", color = HarborColors.Accent, fontSize = 9.5.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        val stats = if (service == "Simkl") data["stats"] as? JsonObject else data
        if (stats == null) ProfileEmptyText("Nothing tracked on Simkl yet") else {
            val fields = if (service == "Simkl") listOf("moviesCompleted" to "Movies", "showsCompleted" to "Shows", "totalCompleted" to "Watched")
                else listOf("listCount" to "Lists", "filmCount" to "Films")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { fields.forEach { (key, label) ->
                Column(Modifier.weight(1f).glass(RoundedCornerShape(6.dp), HarborColors.Elevated).padding(horizontal = 8.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stats.profileText(key).ifBlank { "0" }, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 10.5.sp, letterSpacing = 1.sp)
                }
            } }
            stats.profileText("lastWatchedAt").takeIf { it.isNotBlank() }?.let { Text("Last watched ${profileTimeAgo(it)}", color = HarborColors.InkSubtle, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
        if (service == "Letterboxd") {
            val lists = data.profileObjects("lists").take(4)
            if (lists.isEmpty()) ProfileEmptyText("No Letterboxd lists shared yet")
            lists.forEach { list -> Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(list.profileText("name"), color = HarborColors.InkMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                list.profileText("filmCount").takeIf { it.isNotBlank() && it != "0" }?.let { Text("$it films", color = HarborColors.InkSubtle, fontSize = 11.5.sp) }
            } }
        }
        ProfileError(error)
    }
}
