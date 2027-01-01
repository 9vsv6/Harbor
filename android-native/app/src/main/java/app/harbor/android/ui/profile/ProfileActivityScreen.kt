package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.HarborSocial
import app.harbor.android.data.Net
import app.harbor.android.data.Meta
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.profileResult
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.serialization.json.*

/** Keep meta IDs that the shared Activity model does not yet expose. */
internal suspend fun readProfileActivity(actor: ProfileAccount, handle: String): List<Pair<HarborProfile.Activity, Meta?>> = actor.read { token ->
    val rows = HarborSocial.call("GET", "/social/u/${HarborSocial.enc(handle)}/activity?limit=24", token) as? JsonArray ?: error("Could not load recent activity")
    rows.mapNotNull { it as? JsonObject }.map { row ->
        val activity = Net.json.decodeFromJsonElement(HarborProfile.Activity.serializer(), row)
        activity to row.profileText("metaId").takeIf { it.isNotBlank() && activity.kind != "imported" }?.let {
            Meta(it, row.profileText("metaType").ifBlank { "movie" }, activity.title, activity.posterUrl)
        }
    }
}

/** Mirrors recent-activity.tsx, including the imported-ratings tile. */
@Composable
internal fun ProfileActivityGlyph(kind: String, size: androidx.compose.ui.unit.Dp = 13.dp) {
    val icon = when (kind) {
        "finished" -> Icons.Rounded.EmojiEvents
        "rated" -> Icons.Rounded.StarOutline
        "favorited" -> Icons.Rounded.FavoriteBorder
        "imported" -> Icons.Rounded.VideoLibrary
        else -> Icons.Rounded.Movie
    }
    Icon(icon, null, tint = when (kind) {
        "watched" -> HarborColors.InkMuted; "favorited" -> ProfileDanger; else -> HarborColors.Accent
    }, modifier = Modifier.size(size))
}

@Composable
internal fun ProfileActivityTile(item: HarborProfile.Activity, onRatings: () -> Unit, meta: Meta? = null, onOpenMeta: ((Meta) -> Unit)? = null) {
    Column(Modifier.width(150.dp).then(if (item.kind == "imported") Modifier.clickable(onClick = onRatings)
        else Modifier.clickable(enabled = meta != null && onOpenMeta != null) { meta?.let { onOpenMeta?.invoke(it) } })) {
        if (item.kind == "imported") Column(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp))
            .background(Brush.linearGradient(listOf(HarborColors.Accent.copy(alpha = 0.18f), HarborColors.Elevated, HarborColors.Surface))).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ProfileActivityGlyph("imported", 26.dp)
            Spacer(Modifier.height(8.dp))
            Text(profileRatingScore(item.rating ?: 0.0), color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text("ratings imported", color = HarborColors.InkSubtle, fontSize = 11.5.sp)
        } else AsyncImage(HarborProfile.image(item.posterUrl), item.title, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(RoundedCornerShape(6.dp), HarborColors.Elevated))
        Spacer(Modifier.height(8.dp))
        ProfileActivityLabel(item)
        Text(if (item.kind == "imported") "from ${item.title}" else item.title, color = HarborColors.Ink, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        Text(profileTimeAgo(item.at), color = HarborColors.InkSubtle, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ProfileActivityLabel(item: HarborProfile.Activity) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileActivityGlyph(item.kind)
        Text(item.kind.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, letterSpacing = 0.8.sp)
        if (item.kind == "rated") item.rating?.let { Text("${profileRatingScore(it)}/10", color = HarborColors.Accent, fontSize = 11.sp) }
    }
}

/** PC profile-view-all.tsx: compact activity rows rather than a card per event. */
@Composable
internal fun ProfileActivityScreen(actor: ProfileAccount, handle: String, onBack: () -> Unit, onOpenMeta: ((Meta) -> Unit)? = null) {
    var activity by remember(handle) { mutableStateOf<List<HarborProfile.Activity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var media by remember(handle) { mutableStateOf<Map<String, Meta>>(emptyMap()) }
    LaunchedEffect(actor, handle, reload) {
        loading = true; error = null
        profileResult { readProfileActivity(actor, handle) }.onSuccess { rows ->
            activity = rows.map { it.first }; media = rows.mapNotNull { (event, meta) -> meta?.let { event.id to it } }.toMap()
        }.onFailure { error = it.message }
        loading = false
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().harborPage().systemBarsPadding().displayCutoutPadding()) {
        ProfileBar("Recent activity", onBack)
        LazyColumn(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 672.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(activity, key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = media[item.id] != null && onOpenMeta != null) {
                    media[item.id]?.let { onOpenMeta?.invoke(it) }
                }.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(HarborProfile.image(item.posterUrl), null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp, 72.dp).glass(RoundedCornerShape(8.dp), HarborColors.Elevated))
                    Column(Modifier.weight(1f)) {
                        ProfileActivityLabel(item)
                        Text(item.title, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.subtitle?.let { Text(it, color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    Text(profileTimeAgo(item.at), color = HarborColors.InkSubtle, fontSize = 12.sp)
                }
            }
            item {
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                else if (activity.isEmpty() && error == null) ProfileEmptyText("No recent activity")
                ProfileError(error)
                if (error != null) ProfileAction("Retry") { reload++ }
            }
        }
    }
}
