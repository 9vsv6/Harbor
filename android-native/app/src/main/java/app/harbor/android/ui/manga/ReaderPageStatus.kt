package app.harbor.android.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay

/** A page still loading after this long gets the buttons of one that failed. */
private const val SLOW_MS = 10_000L

/** What can be done about a page or a chapter that doesn't show. */
internal class PageHelp(val onRetry: () -> Unit, val onWeb: () -> Unit)

/**
 * In place of a page until it's there, as in Mihon: a circle that fills as it arrives, and when it failed or
 * takes long, a way to load it again and to open the chapter's own page. [progress] is null while unknown.
 */
@Composable
internal fun ReaderPageStatus(failed: String?, progress: Float?, help: PageHelp, modifier: Modifier = Modifier, onPaper: Color = HarborColors.Ink) {
    var slow by remember(failed) { mutableStateOf(false) }
    // Still arriving isn't stuck: the wait starts over with every bit that comes.
    LaunchedEffect(failed, progress) { slow = false; delay(SLOW_MS); slow = true }
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (failed != null) Text(failed, color = onPaper.copy(alpha = 0.72f), fontSize = 15.sp, textAlign = TextAlign.Center)
        else if (progress != null && progress > 0f) CircularProgressIndicator(progress = { progress }, color = HarborColors.Accent, trackColor = HarborColors.Accent.copy(alpha = 0.2f), modifier = Modifier.size(44.dp))
        else CircularProgressIndicator(color = HarborColors.Accent, modifier = Modifier.size(44.dp))
        if (failed != null || slow) {
            Spacer(Modifier.height(18.dp))
            StatusButton("Retry", Icons.Rounded.Refresh, HarborColors.Accent, HarborColors.OnAccent, help.onRetry)
            Spacer(Modifier.height(10.dp))
            StatusButton("Open in WebView", Icons.Rounded.Public, HarborColors.Elevated, HarborColors.Ink, help.onWeb)
        }
    }
}

@Composable
private fun StatusButton(label: String, icon: ImageVector, color: Color, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
