package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.ebook.Ebook
import app.harbor.android.data.ebook.EbookState
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlin.math.cos
import kotlin.math.sin

/** PC src/views/ebook/ebook-wheel-menu.tsx: six actions, 39% orbit, and a 200ms scale/fade entrance. */
@Composable
internal fun EbookWheel(book: Ebook, state: EbookState, onClose: () -> Unit, onRead: () -> Unit, onDetails: () -> Unit, onAction: (String) -> Unit) {
    val scale = remember { Animatable(.95f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, tween(200)) }
    val side = (LocalConfiguration.current.screenWidthDp - 12).coerceAtMost(360).dp
    val labels = listOf(
        if (book.id in state.positions) "Continue Reading" else "Start Reading", "Book Details", "Download",
        if (book.id in state.library) "On Shelf" else "Add to Shelf",
        if (book.id in state.readLater) "Bookmarked" else "Bookmark",
        if (state.positions[book.id]?.finished == true) "Marked as read" else "Mark as Read",
    )
    val icons = listOf(Icons.Rounded.PlayArrow, Icons.Rounded.Info, Icons.Rounded.Download, Icons.AutoMirrored.Rounded.LibraryBooks, Icons.Rounded.Bookmark, Icons.Rounded.Check)
    Dialog(onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.size(side).graphicsLayer { scaleX = scale.value; scaleY = scale.value; alpha = ((scale.value - .95f) / .05f).coerceIn(0f, 1f) }, contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().padding(34.dp).glassWindow(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(book, Modifier.width(64.dp).clickable(onClick = onDetails))
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Close eBook actions", tint = HarborColors.InkMuted) }
            }
            labels.forEachIndexed { index, label ->
                val angle = Math.toRadians(-90.0 + index * 60)
                val active = when (index) { 3 -> book.id in state.library; 4 -> book.id in state.readLater; 5 -> state.positions[book.id]?.finished == true; else -> false }
                Column(Modifier.offset(x = (cos(angle) * side.value * .39).dp, y = (sin(angle) * side.value * .39).dp).width(84.dp).glassWindow(CircleShape, HarborColors.Surface).clickable {
                    when (index) { 0 -> onRead(); 1 -> onDetails(); 2 -> onAction("download"); 3 -> onAction("library"); 4 -> onAction("later"); else -> onAction("read") }
                }.padding(vertical = 12.dp, horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(icons[index], null, tint = if (active) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(22.dp))
                    Text(label, color = if (active) HarborColors.Accent else HarborColors.Ink, fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
}
