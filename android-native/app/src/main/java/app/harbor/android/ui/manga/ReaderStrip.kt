package app.harbor.android.ui.manga

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.MangaChapter
import app.harbor.android.data.manga.MangaPage
import app.harbor.android.data.manga.chapterLabel
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text

/** A chapter open in the reader, with all that is known of its pages. */
internal class ReaderChapter(val chapter: MangaChapter?, page: Int = 0, pages: List<MangaPage> = emptyList()) {
    var pages by mutableStateOf(pages)
    var loading by mutableStateOf(pages.isEmpty())
    var error by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(page.coerceAtLeast(0))

    /** Pages loaded again by hand, and how often the chapter itself was. */
    val attempts = mutableStateMapOf<Int, Int>()
    var tries by mutableIntStateOf(0)

    /** Wide pages, for Smart Spreads. */
    val widePages = mutableStateMapOf<Int, Boolean>()

    /** Width / height of the strip pages seen so far, so one scrolled back to keeps its place while it loads again. */
    val pageRatios = mutableStateMapOf<Int, Float>()
}

/** What a strip shows, one under the other: chapters run into each other, as in Mihon. */
internal sealed interface StripItem {
    val key: String

    class Page(val of: ReaderChapter, val index: Int) : StripItem {
        override val key = "page:${of.chapter?.id}:$index"
    }

    /** Between two chapters; one of them may still have to come. Named after the later one, so it stays itself when that happens. */
    class Gap(val before: MangaChapter, val after: MangaChapter, val above: ReaderChapter?, val below: ReaderChapter?) : StripItem {
        override val key = "gap:${after.id}"
    }

    data object End : StripItem {
        override val key = "end"
    }
}

/** [previous] and [next] are the chapters around the open ones, null where nothing should run on. */
internal fun stripItems(open: List<ReaderChapter>, previous: MangaChapter?, next: MangaChapter?, footer: Boolean): List<StripItem> = buildList {
    open.forEachIndexed { at, one ->
        val chapter = one.chapter
        val above = open.getOrNull(at - 1)
        val before = if (at == 0) previous else above?.chapter
        if (before != null && chapter != null) add(StripItem.Gap(before, chapter, above, one))
        one.pages.indices.forEach { add(StripItem.Page(one, it)) }
    }
    val last = open.lastOrNull()?.chapter
    if (next != null && last != null) add(StripItem.Gap(last, next, open.last(), null))
    else if (footer) add(StripItem.End)
}

/**
 * The page being read, going by the items in view. A last page shorter than the screen never becomes the first
 * one showing, so once it's all in view it's the page you're on. A gap belongs to the chapter read until then.
 */
internal fun stripPlace(list: LazyListState, items: List<StripItem>, reading: ReaderChapter): Pair<ReaderChapter, Int>? {
    val info = list.layoutInfo
    val shown = info.visibleItemsInfo
    // By key: the indices are those of the last layout, which may not have the newest chapter yet.
    val first = shown.firstOrNull { it.offset + it.size > info.viewportStartOffset }?.key ?: return null
    return when (val item = items.firstOrNull { it.key == first }) {
        is StripItem.Page -> {
            val of = item.of
            val last = of.pages.lastIndex
            val end = shown.firstOrNull { it.key == "page:${of.chapter?.id}:$last" }
            val finished = end != null && of.pageRatios[last] != null && end.offset + end.size <= info.viewportEndOffset + 1
            of to if (finished) last else item.index
        }
        is StripItem.Gap -> when {
            item.below != null && (item.below === reading || item.above == null) -> item.below to 0
            item.above != null -> item.above to item.above.pages.lastIndex
            else -> null
        }
        StripItem.End -> items.filterIsInstance<StripItem.Page>().lastOrNull()?.let { it.of to it.index }
        null -> null
    }
}

/** "Finished" and "Next" between two chapters, and how the one still to come is doing. */
@Composable
internal fun ChapterGap(gap: StripItem.Gap, failed: Boolean, hint: Boolean, help: PageHelp, onPaper: Color, modifier: Modifier = Modifier) {
    val waiting = gap.above == null || gap.below == null
    if (!hint && !waiting) return
    Column(modifier.padding(vertical = 56.dp, horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (hint) {
            GapLine(if (gap.above == null) "Previous:" else "Finished:", chapterLabel(gap.before), onPaper)
            GapLine(if (gap.above == null) "Current:" else "Next:", chapterLabel(gap.after), onPaper)
        }
        if (waiting) {
            ReaderPageStatus(failed = if (failed) "Couldn't load this chapter." else null, progress = null, help = help, onPaper = onPaper)
        }
    }
}

@Composable
private fun GapLine(title: String, chapter: String, onPaper: Color) {
    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = onPaper.copy(alpha = 0.62f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        NameText(chapter, color = onPaper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
