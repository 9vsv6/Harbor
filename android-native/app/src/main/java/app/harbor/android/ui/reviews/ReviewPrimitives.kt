package app.harbor.android.ui.reviews

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.harborPage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.automirrored.rounded.StarHalf
import app.harbor.android.i18n.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.HarborReviews
import app.harbor.android.data.HarborSocial
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import java.time.Instant
import java.util.Locale

@Composable
internal fun ReviewWindow(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // A phone turned sideways is wider than 600dp but only ~400dp tall: full height, not a floating card.
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        app.harbor.android.ui.FillDialogWindow(underSystemBars = true)
        // A phone's page fills the screen, under the status bar too: its content keeps clear of the bars
        // itself (safeDrawingPadding). A tablet's card is already inside them.
        Box(if (tablet) Modifier.fillMaxSize().safeDrawingPadding() else Modifier.fillMaxSize().harborPage(), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(24.dp)
            Column(
                if (tablet) Modifier.widthIn(max = 620.dp).fillMaxWidth().fillMaxHeight(0.9f).glassWindow(shape, HarborColors.Canvas, HarborColors.EdgeSoft)
                else Modifier.fillMaxSize(),
                content = content,
            )
        }
    }
}

/**
 * Keeps the list row this is called in alive while it's scrolled off screen. A lazy list otherwise
 * drops the row, and what was picked, typed, opened or still being sent in it goes with it.
 */
@Composable
internal fun KeepRow(active: Boolean = true) {
    val row = androidx.compose.ui.layout.LocalPinnableContainer.current
    if (active && row != null) androidx.compose.runtime.DisposableEffect(row) {
        val pin = row.pin()
        onDispose { pin.release() }
    }
}

@Composable
internal fun ReviewAvatar(author: HarborSocial.Author, size: Dp = 38.dp, onOpenProfile: (String) -> Unit) {
    Box(Modifier.size(size).glass(CircleShape, HarborColors.Raised)
        .clickable(onClickLabel = "Open ${author.name} profile") { onOpenProfile(author.handle) }, contentAlignment = Alignment.Center) {
        // No picture: Stremio's default avatar, as PC's CatAvatar.
        val cat = androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.stremio_default_avatar)
        AsyncImage(author.avatar, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), error = cat, fallback = cat)
    }
}

@Composable
internal fun ReviewChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, leadingIcon: (@Composable () -> Unit)? = null, enabled: Boolean = true) {
    FilterChip(selected, onClick, label, enabled = enabled, leadingIcon = leadingIcon, shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = HarborColors.Elevated, labelColor = HarborColors.InkMuted,
            selectedContainerColor = HarborColors.Solid, selectedLabelColor = HarborColors.OnSolid,
            selectedLeadingIconColor = HarborColors.OnSolid,
        ))
}

@Composable
internal fun ReviewStars(value: Double, tint: Color = HarborColors.Ink, onChange: ((Double) -> Unit)? = null) {
    Row(Modifier.then(if (onChange != null) Modifier.fillMaxWidth() else Modifier)
        .semantics(mergeDescendants = onChange == null) { contentDescription = "$value out of 10" }, verticalAlignment = Alignment.CenterVertically) {
        for (n in 1..10) {
            val icon = when {
                value >= n -> Icons.Rounded.Star
                value >= n - 0.5 -> Icons.AutoMirrored.Rounded.StarHalf
                else -> Icons.Outlined.StarBorder
            }
            Box(if (onChange == null) Modifier.size(12.dp) else Modifier.weight(1f).height(48.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (value >= n - 0.5) tint else HarborColors.InkSubtle.copy(alpha = 0.3f),
                    modifier = Modifier.size(if (onChange == null) 12.dp else 26.dp))
                if (onChange != null) Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "${n - 0.5} out of 10") { onChange(n - 0.5) })
                    Box(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "$n out of 10") { onChange(n.toDouble()) })
                }
            }
        }
    }
}

internal fun scoreText(score: Double) = String.format(Locale.US, "%.1f", score).removeSuffix(".0")

internal fun reviewTime(at: String): String {
    val seconds = ((Instant.now().toEpochMilli() - HarborReviews.timestamp(at)) / 1000).coerceAtLeast(0)
    return when {
        HarborReviews.timestamp(at) == 0L -> ""
        seconds < 60 -> "Just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86400 -> "${seconds / 3600}h ago"
        seconds < 2592000 -> "${seconds / 86400}d ago"
        else -> at.take(10)
    }
}
