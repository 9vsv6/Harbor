package app.harbor.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Close
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AniList
import kotlinx.coroutines.launch
import java.util.Locale

private val AniListBlue = Color(0xFF02A9FF)

/** Harbor's AniList comments: the anime's forum threads, blurred until tapped when asked. */
@Composable
fun AniListThreadsSection(threads: List<AniList.Thread>, link: String, side: Dp) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(AniListBlue))
            Text("AniList comments", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("${threads.size}", color = HarborColors.InkMuted, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable { uri.openUri(link) }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Open on anilist", color = HarborColors.InkMuted, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
            }
        }
        val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
        (if (showAll) threads else threads.take(4)).forEach { t ->
            ReviewCard(
                name = t.user,
                avatar = t.avatar,
                badge = null,
                kind = t.title,
                text = t.body.ifBlank { t.title },
                spoiler = false,
                likes = 0,
                replies = t.replies,
                date = t.createdAt.takeIf { it > 0 }?.let { dates.format(java.util.Date(it)) },
                onOpen = t.url.takeIf { it.isNotEmpty() }?.let { url -> { uri.openUri(url) } },
                blurred = HarborDisplay.settings.anilistBlurComments,
                openLabel = "Read on AniList",
            )
        }
        if (threads.size > 4) {
            Text(
                if (showAll) "Show fewer" else "Show all ${threads.size}",
                color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { showAll = !showAll }.padding(vertical = 6.dp, horizontal = 2.dp),
            )
        }
    }
}
