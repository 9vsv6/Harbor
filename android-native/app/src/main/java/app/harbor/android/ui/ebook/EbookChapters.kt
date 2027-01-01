package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.ebook.EbookChapter
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlin.math.roundToInt

/** How a book's chapters are listed: which way round, and the words they're looked for by. */
internal class ChapterListing {
    var lastFirst by mutableStateOf(false)
    var query by mutableStateOf("")

    fun shown(chapters: List<EbookChapter>): List<IndexedValue<EbookChapter>> {
        val q = query.trim()
        val found = chapters.withIndex().filter { (i, c) -> q.isEmpty() || c.title.contains(q, true) || "${i + 1}" == q }
        return if (lastFirst) found.asReversed() else found
    }

    companion object {
        val Saver = androidx.compose.runtime.saveable.listSaver<ChapterListing, Any>({ listOf(it.lastFirst, it.query) }) { saved ->
            ChapterListing().apply { lastFirst = saved[0] as Boolean; query = saved[1] as String }
        }
    }
}

internal enum class ChaptersWait { Loading, Ask, Failed, Done }

/** Where the chapters will be, while the book is being fetched to list them. */
@Composable
internal fun ChaptersPending(wait: ChaptersWait, modifier: Modifier = Modifier, onAsk: () -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Chapters", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Column(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp), HarborColors.Surface).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (wait == ChaptersWait.Loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), color = HarborColors.Accent, strokeWidth = 2.5.dp)
            else {
                if (wait == ChaptersWait.Failed) Text("Could not load chapters", color = HarborColors.InkMuted, fontSize = 14.sp)
                Box(
                    Modifier.glass(RoundedCornerShape(14.dp), HarborColors.Elevated, HarborColors.EdgeSoft).clickable(onClick = onAsk).padding(horizontal = 18.dp, vertical = 11.dp),
                ) { Text(if (wait == ChaptersWait.Failed) "Try again" else "Show chapters", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** "Chapters", how many, the order button, and for a long book a box to find one. */
@Composable
internal fun ChapterHeader(listing: ChapterListing, count: Int, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Chapters", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("$count", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(36.dp).then(
                    if (listing.lastFirst) Modifier.clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.15f)).border(1.dp, HarborColors.EdgeSoft, CircleShape)
                    else Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.EdgeSoft),
                ).clickable { listing.lastFirst = !listing.lastFirst },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.SwapVert, "Sort", tint = if (listing.lastFirst) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(18.dp)) }
        }
        if (count > 20) Row(
            Modifier.fillMaxWidth().height(42.dp).glass(CircleShape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.5f), HarborColors.EdgeSoft).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp))
            Box(Modifier.weight(1f)) {
                if (listing.query.isEmpty()) Text("Find a chapter", color = HarborColors.InkSubtle, fontSize = 13.5.sp, maxLines = 1)
                BasicTextField(
                    listing.query, { listing.query = it }, singleLine = true, textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth(),
                )
            }
            if (listing.query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp).clickable { listing.query = "" })
        }
    }
}

/** The chapters as one card: those read are dimmed with a check, the one you're in stands out with how far you are. */
internal fun LazyListScope.chapterRows(shown: List<IndexedValue<EbookChapter>>, current: Int, progress: Float, finished: Boolean, onOpen: (Int) -> Unit) {
    if (shown.isEmpty()) item(key = "no-chapters") { Text("No matches", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp)) }
    itemsIndexed(shown, key = { _, c -> "chapter:${c.index}" }) { at, (index, chapter) ->
        val here = index == current && !finished
        val read = finished || index < current
        val top = if (at == 0) 16.dp else 0.dp
        val bottom = if (at == shown.lastIndex) 16.dp else 0.dp
        val ink = if (here) HarborColors.Accent else if (read) HarborColors.InkSubtle else HarborColors.Ink
        Column(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(top, top, bottom, bottom), HarborColors.Surface)
                .background(if (here) HarborColors.Accent.copy(alpha = 0.10f) else Color.Transparent).clickable { onOpen(index) },
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${index + 1}", color = if (here) HarborColors.Accent else HarborColors.InkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 26.dp))
                Text(
                    chapter.title.trim().removeSurrounding("\""), color = ink, fontSize = 14.5.sp, lineHeight = 20.sp,
                    fontWeight = if (here) FontWeight.SemiBold else if (read) FontWeight.Normal else FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (here) Row(
                    Modifier.clip(CircleShape).background(HarborColors.Accent).padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, "Current chapter", tint = HarborColors.Canvas, modifier = Modifier.size(15.dp))
                    Text("${(progress * 100).roundToInt().coerceIn(0, 100)}%", color = HarborColors.Canvas, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                } else if (read) Icon(Icons.Rounded.Check, "Read", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
            if (at != shown.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 54.dp).height(1.dp).background(HarborColors.edgeSoft(0.5f)))
        }
    }
}

/** The same list from inside the reader, opened at the chapter you're in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterSheet(chapters: List<EbookChapter>, current: Int, progress: Float, onClose: () -> Unit, onOpen: (Int) -> Unit) {
    val listing = remember { ChapterListing() }
    val shown = remember(chapters, listing.query, listing.lastFirst) { listing.shown(chapters) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Raised) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
            ChapterHeader(listing, chapters.size, Modifier.padding(bottom = 12.dp))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), rememberLazyListState((current - 3).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 20.dp)) {
                chapterRows(shown, current, progress, false, onOpen)
            }
        }
    }
}
