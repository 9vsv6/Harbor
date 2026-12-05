package app.harbor.android.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.HarborProfile
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val ProfileGreen = Color(0xFF43C98B)
internal val ProfileDanger = Color(0xFFEF7777)

@Composable
internal fun ProfileBar(title: String, onBack: () -> Unit, action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = HarborColors.Ink) }
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
internal fun ProfileCard(title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val icon = when (title) {
        "About" -> Icons.Rounded.Article; "Ratings" -> Icons.Rounded.StarOutline; "Showcase" -> Icons.Rounded.BookmarkBorder
        "Friends" -> Icons.Rounded.PeopleOutline; "Groups" -> Icons.Rounded.Groups; "Socials" -> Icons.Rounded.AlternateEmail
        "Badges" -> Icons.Rounded.WorkspacePremium; "Recent activity" -> Icons.Rounded.Timeline; else -> null
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HarborColors.Surface)
        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)).padding(if (title in listOf("Friends", "Groups", "Socials")) 16.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (icon != null) {
                Icon(icon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(title.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        content()
    }
}

@Composable
internal fun ProfileAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    ProfileIconAction(label, enabled = enabled, onClick = onClick)
}

@Composable
internal fun ProfileIconAction(label: String, icon: ImageVector? = null, enabled: Boolean = true, compact: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, shape = if (compact) CircleShape else RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, HarborColors.EdgeSoft), contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 16.dp, vertical = 6.dp),
        modifier = Modifier.heightIn(min = if (compact) 32.dp else 44.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = HarborColors.Ink, containerColor = if (compact) HarborColors.Elevated else HarborColors.Surface)) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(if (compact) 14.dp else 18.dp))
            Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        }
        Text(label, fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun ProfileDashedBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val edge = HarborColors.EdgeSoft
    Column(modifier.fillMaxWidth().drawBehind {
        drawRoundRect(edge, cornerRadius = CornerRadius(6.dp.toPx()),
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
    }.padding(horizontal = 12.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
internal fun ProfileAvatar(url: String?, name: String, size: Dp = 40.dp, presence: String? = null) {
    Box {
        Box(Modifier.size(size).clip(CircleShape).background(HarborColors.Raised), contentAlignment = Alignment.Center) {
            // No picture (or one that won't load): Stremio's default avatar, as PC's CatAvatar.
            val cat = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.stremio_default_avatar)
            AsyncImage(HarborProfile.image(url), name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), error = cat, fallback = cat)
        }
        if (presence != null) Box(Modifier.align(Alignment.BottomEnd).size(size / 4).clip(CircleShape)
            .background(HarborColors.Canvas).padding(3.dp).clip(CircleShape).background(when (presence) {
                "online" -> ProfileGreen; "away" -> Color(0xFFE3B85E); "dnd" -> ProfileDanger; else -> HarborColors.InkSubtle
            }))
    }
}

@Composable
internal fun ProfileError(message: String?) {
    if (message != null) Text(message, color = ProfileDanger, fontSize = 13.sp, lineHeight = 19.sp)
}

internal fun profileDate(value: String): String = runCatching {
    LocalDate.parse(value.take(10)).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
}.getOrDefault(value.take(10))

internal fun watchTime(counts: HarborProfile.Counts): String {
    val tracked = maxOf(counts.minutesWatched ?: 0, counts.hoursWatched * 60).coerceAtLeast(0)
    val hours = (if (tracked > 0) tracked else counts.moviesWatched.toLong() * 120 + counts.episodesWatched.toLong() * 45) / 60
    val months = hours / 24 / 30
    return if (months < 12) "M %02d  D %02d  H %02d".format(months, hours / 24 % 30, hours % 24)
    else "Y %02d  M %02d  D %02d".format(months / 12, months % 12, hours / 24 % 30)
}
