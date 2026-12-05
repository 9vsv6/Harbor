package app.harbor.android.ui.profile

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.*
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileHero(p: HarborProfile.Summary, tablet: Boolean, onEdit: () -> Unit, onBackground: () -> Unit, onActivity: () -> Unit,
    onStatus: () -> Unit, onMessage: (() -> Unit)?, friendBusy: Boolean, error: String?, onFriend: () -> Unit) {
    val context = LocalContext.current
    val actions: @Composable () -> Unit = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.isOwner) ProfileIconAction("Activity", Icons.Rounded.Timeline, onClick = onActivity)
            ProfileIconAction("Share", Icons.Rounded.Share) {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "https://harborcommunity.site/u/${p.customUrl.ifBlank { p.handle }}")
                }, "Share profile"))
            }
            if (p.isOwner) ProfileIconAction("Edit profile", Icons.Rounded.Tune, onClick = onEdit)
            else if (p.friendStatus != "blocked") ProfileIconAction(when (p.friendStatus) {
                "friends" -> "Friends"; "outgoing" -> "Requested"; "incoming" -> "Accept request"; else -> "Add friend"
            }, Icons.Rounded.PersonAdd, enabled = !friendBusy, onClick = onFriend)
            if (onMessage != null && p.friendStatus != "blocked") ProfileIconAction("Message", Icons.Rounded.ChatBubbleOutline, enabled = !friendBusy, onClick = onMessage)
        }
    }
    Column {
        Box(Modifier.fillMaxWidth().height(if (tablet) 240.dp else 192.dp)
            .background(Brush.linearGradient(listOf(HarborColors.Elevated, HarborColors.Surface, HarborColors.Canvas)))) {
            HarborProfile.image(p.backgroundUrl)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Canvas))))
            if (p.isOwner && p.backgroundUrl.isNullOrBlank()) Box(Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                ProfileIconAction("Add background", Icons.Rounded.AddPhotoAlternate, compact = true, onClick = onBackground)
            }
        }
        Column(Modifier.layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val overlap = 80.dp.roundToPx()
            layout(child.width, (child.height - overlap).coerceAtLeast(0)) { child.placeRelative(0, -overlap) }
        }.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            val avatar: @Composable () -> Unit = {
                Box(Modifier.size(124.dp)) {
                    ProfileAvatar(p.avatarUrl, p.alias, 124.dp, p.resolvedPresence)
                    ProfileStatusBubble(p, onStatus)
                }
            }
            if (tablet) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                avatar()
                Box(Modifier.weight(1f)) { ProfileIdentity(p) }
                Box(Modifier.widthIn(max = 370.dp)) { actions() }
            } else {
                avatar()
                ProfileIdentity(p)
                actions()
            }
            ProfileError(error)
            val stats = listOf(Triple("watchTime", "Watch time", watchTime(p.counts)), Triple("episodes", "Episodes", "${p.counts.episodesWatched}"),
                Triple("movies", "Movies", "${p.counts.moviesWatched}"), Triple("read", "Read", "${p.counts.mangaRead}"),
                Triple("friends", "Friends", "${p.counts.friends}"), Triple("badges", "Badges", "${p.counts.badges}"))
                .filter { it.first !in p.statLayout.hidden }
                .ifEmpty { listOf(Triple("watchTime", "Watch time", watchTime(p.counts))) }
            // PC's STAT_GRID: one row on wide screens; on narrow ones four stats are 2x2, five or six rows of three.
            val perRow = if (tablet) stats.size else when (stats.size) { 4 -> 2; in 5..6 -> 3; else -> stats.size }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { stats.chunked(perRow).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (tablet) 12.dp else 8.dp)) {
                line.forEach { (key, label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(HarborColors.Surface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp)).padding(horizontal = 2.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (key == "watchTime") ProfileWatchTime(value)
                        else Text(value, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, letterSpacing = 1.1.sp, maxLines = 1)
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
private fun ProfileIdentity(p: HarborProfile.Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.alias.ifBlank { p.handle }, color = HarborColors.Ink, fontSize = 30.sp,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), modifier = Modifier.weight(1f, fill = false))
            if (p.verified && !p.hideVerified) Icon(Icons.Rounded.Verified, "Verified", tint = HarborColors.Accent, modifier = Modifier.size(22.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("@${p.handle}", color = HarborColors.InkMuted, fontSize = 13.sp)
            if (p.pronouns.isNotBlank()) Text(p.pronouns, color = HarborColors.InkSubtle, fontSize = 13.sp)
            Text(when (p.resolvedPresence) { "online" -> "Online now"; "away" -> "Away"; "dnd" -> "Do not disturb"; else -> "Offline" },
                color = if (p.resolvedPresence == "online") ProfileGreen else HarborColors.InkSubtle, fontSize = 13.sp)
            if (p.location.isNotBlank()) ProfileLocation(p.location)
        }
        if (p.showJoinDate) profileJoinedDate(p.memberSince)?.let { Text("Joined $it", color = HarborColors.InkSubtle, fontSize = 11.5.sp) }
    }
}

@Composable
private fun ProfileWatchTime(value: String) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        val numberSize = minOf(17f, maxWidth.value / 8.5f)
        Text(buildAnnotatedString {
            value.split("  ").forEachIndexed { index, part ->
                if (index > 0) append(" ")
                withStyle(SpanStyle(fontSize = (numberSize * 11 / 17).sp, color = HarborColors.InkMuted)) { append(part.take(1)) }
                withStyle(SpanStyle(fontSize = numberSize.sp, color = HarborColors.Ink)) { append(" " + part.drop(2)) }
            }
        }, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BoxScope.ProfileStatusBubble(p: HarborProfile.Summary, onEdit: () -> Unit) {
    if (p.slogan.isBlank() && !p.isOwner) return
    Column(Modifier.align(Alignment.TopStart).offset(x = 124.dp, y = (-12).dp).widthIn(max = 220.dp)) {
        Text(p.slogan.ifBlank { "+ Add status" }, color = HarborColors.InkMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp))
                .clickable(enabled = p.isOwner, onClick = onEdit).padding(horizontal = 12.dp, vertical = 6.dp))
        Box(Modifier.padding(start = 8.dp).size(8.dp).clip(CircleShape).background(HarborColors.Elevated))
        Box(Modifier.padding(start = 2.dp).size(5.dp).clip(CircleShape).background(HarborColors.Elevated))
    }
}

@Composable
private fun ProfileLocation(value: String) {
    val code = value.uppercase(Locale.ROOT)
    val country = if (code in Locale.getISOCountries()) Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.getDefault()) else value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (code in ProfileFlagCountries) AsyncImage("file:///android_asset/profile-flags/${code.lowercase(Locale.ROOT)}.svg", null,
            contentScale = ContentScale.Crop, modifier = Modifier.size(18.dp, 12.dp).clip(RoundedCornerShape(2.dp)))
        else Icon(Icons.Rounded.Place, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
        Text(country, color = HarborColors.InkSubtle, fontSize = 13.sp)
    }
}

internal val ProfileFlagCountries = setOf("AE", "AR", "AU", "BH", "BR", "CA", "CL", "CN", "CO", "DE", "DK", "DZ", "EG", "ES", "FI", "FR", "GB", "HK", "ID", "IE", "IN", "IQ", "IT", "JO", "JP", "KR", "KW", "LB", "LY", "MA", "MX", "MY", "NL", "NO", "NZ", "OM", "PH", "PL", "PS", "PT", "QA", "RU", "SA", "SD", "SE", "SG", "SY", "TH", "TN", "TR", "TW", "UA", "US", "VN", "YE", "ZA")

internal fun profileJoinedDate(value: String): String? = runCatching {
    val date = if (value.length == 10) LocalDate.parse(value) else {
        val instant = Instant.parse(value)
        if (instant.toEpochMilli() <= 0) return null
        instant.atZone(ZoneId.systemDefault()).toLocalDate()
    }
    date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault()))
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
            profileResult { actor.write { HarborProfile.saveSlogan(value, it) } }.onSuccess(onSaved).onFailure { error = it.message }
            busy = false
        }
    }) { Text(if (busy) "Saving…" else "Save") } }, dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } })
}
