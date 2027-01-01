package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.MoreHoriz
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage

/** local-tab/movie-card.tsx and show-group.tsx. File actions share the title row on touch. */
@Composable
internal fun LibraryLocalCard(
    files: List<LocalLibraryFile>, selectMode: Boolean, selected: Boolean, busy: Boolean,
    onActivate: () -> Unit, onDetails: () -> Unit, onFix: () -> Unit, onExport: () -> Unit, onRemove: () -> Unit,
) {
    val head = files.first()
    val movie = head.meta.type == "movie"
    var menu by remember { mutableStateOf(false) }
    val candidates = app.harbor.android.ui.rememberTitlePoster(head.meta).let { if (it.pending) emptyList() else listOfNotNull(it.url, head.meta.poster).distinct() }
    var imageIndex by remember(candidates) { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(RoundedCornerShape(12.dp), HarborColors.Elevated).then(if (selected) Modifier.border(2.dp, HarborColors.Accent, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onActivate)) {
            AsyncImage(candidates.getOrNull(imageIndex), head.meta.name, contentScale = ContentScale.Crop,
                onError = { if (imageIndex < candidates.size) imageIndex++ }, modifier = Modifier.fillMaxSize())
            Text(if (movie) head.resolution ?: "local" else "local", color = HarborColors.Ink, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(HarborColors.Canvas.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 4.dp))
            if (!movie || files.size > 1) Text("${files.size}", color = HarborColors.Ink, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(HarborColors.Canvas.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 2.dp))
            if (!selectMode && files.any { it.review }) Text("REVIEW", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFF59E0B)).padding(horizontal = 8.dp, vertical = 2.dp))
            if (selectMode) Icon(if (selected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, if (selected) "Selected" else "Select",
                tint = if (selected) HarborColors.Accent else HarborColors.InkSubtle,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(RoundedCornerShape(6.dp)).background(HarborColors.Canvas.copy(alpha = 0.8f)).padding(3.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable(onClick = onActivate), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NameText(head.meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = if (!movie) "${files.size} ${if (files.size == 1) "episode" else "episodes"}"
                    else listOfNotNull(head.meta.year, if (files.size > 1) "${files.size} versions" else null).joinToString(" · ")
                if (subtitle.isNotEmpty()) Text(subtitle, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!selectMode) Box {
                Icon(Icons.Rounded.MoreHoriz, "More actions", tint = HarborColors.InkMuted,
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { menu = true }.padding(6.dp))
                DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) {
                    DropdownMenuItem(text = { Text(if (!movie) "Choose episode" else if (files.size > 1) "Choose version" else "Play this file") }, onClick = { menu = false; onActivate() })
                    if (!head.meta.id.startsWith("local:")) DropdownMenuItem(text = { Text("View details") }, onClick = { menu = false; onDetails() })
                    DropdownMenuItem(text = { Text("Fix match") }, onClick = { menu = false; onFix() })
                    if (!head.meta.id.startsWith("local:")) DropdownMenuItem(text = { Text("Export .nfo and artwork") }, enabled = !busy, onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("Remove from library; keep file", color = Color(0xFFF87171).onPage) }, onClick = { menu = false; onRemove() })
                }
            }
        }
    }
}
