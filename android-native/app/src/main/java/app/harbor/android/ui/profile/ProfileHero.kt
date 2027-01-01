package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.AlertDialog
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Mirrors PC src/views/profile/profile-hero.tsx; ProfileScreen supplies phone scaling. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileHero(p: HarborProfile.Summary, tablet: Boolean, onEdit: () -> Unit, onBackground: () -> Unit, onActivity: () -> Unit,
    onPatch: (HarborProfile.Summary) -> Unit, actor: ProfileAccount, onMessage: ((String) -> Unit)?, friendBusy: Boolean, error: String?, onFriend: () -> Unit) {
    val scope = rememberCoroutineScope()
    var badges by remember(p.handle, actor) { mutableStateOf<List<HarborProfile.Badge>>(emptyList()) }
    LaunchedEffect(p.handle, actor, p.counts.badges) {
        profileResult { actor.read { HarborProfile.badges(p.handle, it) } }.onSuccess { badges = it }
    }
    var existingThread by remember(p.handle, actor) { mutableStateOf<String?>(null) }
    var inboxReady by remember(p.handle, actor, p.dmPolicy, p.friendStatus) { mutableStateOf(false) }
    var messageBusy by remember(p.handle, actor) { mutableStateOf(false) }
    var messageError by remember(p.handle, actor) { mutableStateOf<String?>(null) }
    var blockedNow by remember(p.handle, actor) { mutableStateOf(false) }
    var friendsOnly by remember(p.handle, actor) { mutableStateOf(false) }
    LaunchedEffect(p.handle, actor, p.dmPolicy, p.friendStatus, onMessage != null) {
        if (onMessage != null) {
            profileResult { actor.read { token ->
                token?.let { HarborPeople.inbox(it).conversations.firstOrNull {
                    (p.id != null && it.otherId == p.id) || it.other?.handle?.equals(p.handle, ignoreCase = true) == true
                }?.id }
            } }.onSuccess { existingThread = it; inboxReady = true }
        }
    }
    val restriction = when {
        blockedNow || p.friendStatus == "blocked" -> "You cannot message this person."
        friendsOnly || (p.dmPolicy == "friends" && p.friendStatus != "friends" && !p.isPrivate && inboxReady && existingThread == null) ->
            "${p.alias} only accepts direct messages from friends."
        else -> null
    }
    val actions: @Composable () -> Unit = {
        ProfileHeroButtons(p, onEdit, onActivity, if (onMessage == null) null else ({
            if (!messageBusy && restriction == null) {
                messageBusy = true; messageError = null
                scope.launch {
                    profileResult { actor.write { token ->
                        existingThread ?: run {
                            val id = p.id?.takeIf { it.isNotBlank() }
                                ?: HarborPeople.profile(p.handle, token)?.id?.takeIf { it.isNotBlank() }
                                ?: error("This person could not be found.")
                            HarborPeople.openConversation(id, token)
                        }
                    } }.onSuccess { onMessage(it) }.onFailure {
                        when ((it as? HarborSocial.ApiError)?.code) {
                            "dm_friends_only" -> friendsOnly = true
                            "blocked" -> blockedNow = true
                            else -> messageError = it.message ?: "The conversation could not be opened."
                        }
                    }
                    messageBusy = false
                }
            }
        }), friendBusy, error, onFriend, restriction, messageBusy, messageError)
    }
    val hideBanner = (p.customEnabled || p.isOwner) && p.hideTopBanner
    Column {
        Box(Modifier.fillMaxWidth().height(if (tablet) 240.dp else 192.dp)
            .background(if (hideBanner) Brush.linearGradient(listOf(HarborColors.Canvas, HarborColors.Canvas)) else Brush.linearGradient(0f to HarborColors.Elevated, 0.55f to HarborColors.Surface, 1f to HarborColors.Canvas))) {
            if (!hideBanner) HarborProfile.image(p.backgroundUrl)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            if (!hideBanner) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.28f to Color.Transparent, 1f to HarborColors.Canvas)))
            if (p.isOwner && p.backgroundUrl.isNullOrBlank() && !hideBanner) Box(Modifier.align(Alignment.TopEnd).padding(top = 96.dp, end = 16.dp)) {
                HeroAction("Add background", HeroIcons.ImagePlus, compact = true, onClick = onBackground)
            }
        }
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1152.dp).fillMaxWidth().layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val overlap = 80.dp.roundToPx()
            layout(child.width, (child.height - overlap).coerceAtLeast(0)) { child.placeRelative(0, -overlap) }
        }.padding(horizontal = if (tablet) 40.dp else 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val avatar: @Composable () -> Unit = {
                Box(Modifier.size(124.dp)) {
                    HeroContextAnchor(p, actor, onFriend) { HeroAvatar(p) }
                    HeroStatusBubble(p, actor, onPatch)
                }
            }
            if (tablet) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                avatar()
                Box(Modifier.weight(1f)) { ProfileIdentity(p, badges, actor, onFriend) }
                Box(Modifier.widthIn(max = 370.dp)) { actions() }
            } else {
                avatar()
                ProfileIdentity(p, badges, actor, onFriend)
                actions()
            }
            if (error != null) ProfileError(error)
            val stats = listOf(Triple("watchTime", "Watch Time", watchTime(p.counts)), Triple("episodes", "Episodes", heroCompactNumber(p.counts.episodesWatched)),
                Triple("movies", "Movies", heroCompactNumber(p.counts.moviesWatched)), Triple("read", "Read", heroCompactNumber(p.counts.mangaRead)),
                Triple("friends", "Friends", heroCompactNumber(p.counts.friends)), Triple("badges", "Badges", heroCompactNumber(p.counts.badges)))
                .filter { it.first !in p.statLayout.hidden }
                .ifEmpty { listOf(Triple("watchTime", "Watch time", watchTime(p.counts))) }
            // PC's STAT_GRID: one row on wide screens; on narrow ones four stats are 2x2, five or six rows of three.
            val perRow = if (tablet) stats.size else when (stats.size) { 4 -> 2; in 5..6 -> 3; else -> stats.size }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { stats.chunked(perRow).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (tablet) 12.dp else 8.dp)) {
                line.forEach { (key, label, value) ->
                    Column(Modifier.weight(1f).glass(RoundedCornerShape(6.dp), HarborColors.Surface, HarborColors.EdgeSoft).padding(horizontal = 2.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (key == "watchTime") ProfileWatchTime(value)
                        else Text(value, color = HarborColors.Ink, fontSize = 17.sp, lineHeight = 25.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, lineHeight = 16.5.sp, letterSpacing = 1.1.sp, maxLines = 1)
                    }
                }
                // An unfinished last row keeps the others' cell width.
                repeat(perRow - line.size) { Spacer(Modifier.weight(1f)) }
            }
            } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileIdentity(p: HarborProfile.Summary, badges: List<HarborProfile.Badge>, actor: ProfileAccount, onFriend: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroContextAnchor(p, actor, onFriend) {
                Text(p.alias.ifBlank { p.handle }, color = HarborColors.Ink, fontSize = 30.sp,
                    fontFamily = heroNameFont(p), lineHeight = 37.5.sp)
            }
            if (p.verified) Box(Modifier.align(Alignment.CenterVertically)) { HeroBadgeImage("Verified", "$HeroBadgeBase/verified.webp") }
            val available = badges.filter { it.name.trim().lowercase(Locale.ROOT) != "verified" }
            val ordered = if (p.shownBadges.isEmpty()) available else p.shownBadges.mapNotNull { name ->
                available.firstOrNull { it.name.trim().equals(name.trim(), ignoreCase = true) }
            }.distinctBy { it.name.trim().lowercase(Locale.ROOT) }
            ordered.filter { !it.iconUrl.isNullOrBlank() }.take(6).forEach { badge ->
                Box(Modifier.align(Alignment.CenterVertically)) { HeroBadgeImage(badge.name, HarborProfile.image(badge.iconUrl)) }
            }
            if (p.featured) Row(Modifier.align(Alignment.CenterVertically).clip(RoundedCornerShape(2.dp)).background(HarborColors.Accent.copy(alpha = 0.15f))
                .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                Text("FEATURED", color = HarborColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.32.sp)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("@${p.handle}", color = HarborColors.InkMuted, fontSize = 13.sp)
            if (p.pronouns.isNotBlank()) Text(p.pronouns, color = HarborColors.InkSubtle, fontSize = 13.sp)
            Text(when (if (p.isOwner) p.resolvedPresence else if (p.online) "online" else "offline") { "online" -> "Online now"; "away" -> "Away"; "dnd" -> "Do not disturb"; else -> if (p.isOwner) "Appear offline" else "Offline" },
                color = heroPresenceColor(p), fontSize = 13.sp)
            if (p.location.isNotBlank()) ProfileLocation(p.location)
        }
        if (p.showJoinDate) profileJoinedDate(p.memberSince)?.let { Text(app.harbor.android.i18n.I18n.with("Joined {name}", it), color = HarborColors.InkSubtle, fontSize = 11.5.sp) }
        // PC watch-now-card.tsx's live state, repeated in the hero for the phone/tablet profile.
        p.watching?.takeIf { !app.harbor.android.perf.Perf.isTv && !it.title.isNullOrBlank() }?.let { watching ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (watching.paused) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                Text("${if (watching.paused) "Paused" else "Watching"} ${watching.title}", color = HarborColors.InkMuted,
                    fontSize = 12.5.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ProfileWatchTime(value: String) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val numberSize = minOf(17f, maxWidth.value / 8f)
        Text(buildAnnotatedString {
            value.split("  ").forEachIndexed { index, part ->
                if (index > 0) append(" ")
                withStyle(SpanStyle(fontSize = (numberSize * 11 / 17).sp, color = HarborColors.InkMuted)) { append(part.take(1)) }
                withStyle(SpanStyle(fontSize = numberSize.sp, color = HarborColors.Ink)) { append(" " + part.drop(2)) }
            }
        }, fontWeight = FontWeight.SemiBold, lineHeight = 25.5.sp, maxLines = 1)
    }
}

@Composable
private fun ProfileLocation(value: String) {
    val code = value.uppercase(Locale.ROOT)
    val country = if (code in Locale.getISOCountries()) app.harbor.android.i18n.I18n.country(code) else value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (code in ProfileFlagCountries) AsyncImage("file:///android_asset/profile-flags/${code.lowercase(Locale.ROOT)}.svg", null,
            contentScale = ContentScale.Crop, modifier = Modifier.size(18.dp, 12.dp).clip(RoundedCornerShape(2.dp)))
        else Icon(Icons.Rounded.Place, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
        Text(country, color = HarborColors.InkSubtle, fontSize = 13.sp)
    }
}

internal val ProfileFlagCountries = setOf("AE", "AR", "AU", "BH", "BR", "CA", "CL", "CN", "CO", "DE", "DK", "DZ", "EG", "ES", "FI", "FR", "GB", "HK", "ID", "IE", "IN", "IQ", "IT", "JO", "JP", "KR", "KW", "LB", "LY", "MA", "MX", "MY", "NL", "NO", "NZ", "OM", "PH", "PL", "PS", "PT", "QA", "RU", "SA", "SD", "SE", "SG", "SY", "TH", "TN", "TR", "TW", "UA", "US", "VN", "YE", "ZA")

internal fun profileJoinedDate(value: String): String? = runCatching {
    val instant = Instant.parse(if (value.length == 10) "${value}T00:00:00Z" else value)
    if (instant.toEpochMilli() <= 0) return null
    instant.atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(app.harbor.android.i18n.I18n.locale))
}.getOrNull()

@Composable
internal fun ProfileStatusEditor(initial: String, actor: ProfileAccount, onClose: () -> Unit, onSaved: (HarborProfile.Summary) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Edit status") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileTextField(value, { value = it.take(100) }, label = { Text("What's on your mind?") },
                supportingText = { Text("${value.length}/100") }, singleLine = true, enabled = !busy)
            ProfileError(error)
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = {
        busy = true; error = null
        scope.launch {
            profileResult { actor.write { HarborProfile.saveSlogan(value.trim(), it) } }.onSuccess(onSaved).onFailure { error = it.message }
            busy = false
        }
    }) { Text(if (busy) "Saving…" else "Save") } }, dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } })
}
