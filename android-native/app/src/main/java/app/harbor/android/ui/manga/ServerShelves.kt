package app.harbor.android.ui.manga

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.MangaSourceKind
import app.harbor.android.data.manga.MangaSummary
import app.harbor.android.data.manga.languageName
import app.harbor.android.data.manga.suwayomi.SuwayomiProvider
import app.harbor.android.data.manga.suwayomi.SuwayomiSource
import app.harbor.android.data.manga.suwayomi.isLocalShelf
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors

/** What's picked of a server when it is its library. */
internal const val LIBRARY_SHELF = "library"

private val Gold = Color(0xFFFBBF24)

/** A server's source as the pickers show one. */
internal fun SuwayomiSource.asSource() =
    MangaSource(id, if (isLocalShelf) "Local source" else name, kind = MangaSourceKind.SUWAYOMI, lang = if (isLocalShelf) "all" else normLang(lang), iconUrl = iconUrl, nsfw = isNsfw)

/** Picks one of a Suwayomi server's extensions, its library or a category (PC's "All Extensions" menu). */
@Composable
internal fun ShelfDropdown(shelves: SuwayomiProvider.Shelves, chosen: String?, fill: Boolean, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val sources = remember(shelves) { shelves.sources.map { it.asSource() } }
    val source = sources.firstOrNull { it.id == chosen }
    val category = shelves.categories.firstOrNull { it.id == chosen }
    BrowseDropdownTrigger(
        icon = if (chosen == LIBRARY_SHELF) Icons.Rounded.Star else if (category != null) Icons.Rounded.Folder else Icons.Rounded.Layers,
        label = when {
            source != null -> if (sources.count { it.name == source.name } > 1) "${source.name} (${source.lang.uppercase()})" else source.name
            category != null -> category.name
            chosen == LIBRARY_SHELF -> "Library"
            else -> "All Extensions"
        },
        source = source, fill = fill, onClick = { open = true },
    )
    if (open) SourcePickerSheet(
        "Extensions", "All Extensions", Icons.Rounded.Layers, sources, chosen, onClose = { open = false },
        before = listOf(PickerExtra(LIBRARY_SHELF, "Library", Icons.Rounded.Star, Gold)) + shelves.categories.map { PickerExtra(it.id, it.name, Icons.Rounded.Folder) },
        onPick = onPick,
    )
}

/** One of a server's sources on a row of its own, read when it comes into view and kept in [read] (null when it didn't come). */
@Composable
internal fun ShelfRow(server: String, source: SuwayomiSource, latest: Boolean, read: SnapshotStateMap<String, List<MangaSummary>?>, side: Dp, onAll: () -> Unit, onOpen: (String) -> Unit) {
    val its = remember(source) { source.asSource() }
    LaunchedEffect(read, source.id, source.id in read) { if (source.id !in read) read[source.id] = MangaApi.shelf(server, source.id, latest) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onAll).padding(horizontal = side, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SourcePicture(its, 26.dp)
            NameText(its.name, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (!source.isLocalShelf) Text(languageName(its.lang), color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
        val list = read[source.id]
        when {
            source.id !in read -> Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp)) }
            list == null -> Row(Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Your server couldn't read this one.", color = HarborColors.InkMuted, fontSize = 13.5.sp, modifier = Modifier.weight(1f, fill = false))
                Pill("Try again", false, { read.remove(source.id) })
            }
            list.isEmpty() -> Text("Nothing here yet.", color = HarborColors.InkMuted, fontSize = 13.5.sp, modifier = Modifier.padding(horizontal = side))
            else -> PosterRow(list, side, onOpen)
        }
    }
}

/** A server's library on a row, as PC has it above the extensions. */
@Composable
internal fun LibraryShelfRow(list: List<MangaSummary>, side: Dp, onAll: () -> Unit, onOpen: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onAll).padding(horizontal = side, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.Star, null, tint = Gold, modifier = Modifier.size(22.dp))
        Text("Library", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
    }
    PosterRow(list, side, onOpen)
}

@Composable
private fun PosterRow(list: List<MangaSummary>, side: Dp, onOpen: (String) -> Unit) = LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    items(list, key = { it.id }) { MangaPosterCard(it, onOpen, Modifier.width(128.dp), showStar = true, inRow = true) }
}
