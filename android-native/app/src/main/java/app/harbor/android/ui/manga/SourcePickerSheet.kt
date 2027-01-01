package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glass
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.MangaSourceKind
import app.harbor.android.data.manga.languageName
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.appFont
import app.harbor.android.ui.HarborColors

/** An extension with a source for each of its languages. */
internal data class SourceGroup(val name: String, val kind: MangaSourceKind, val sources: List<MangaSource>, val via: String? = null)

/** One entry per extension, in the order the sources came, found by its name or a language, in English or as [shown]. */
internal fun sourceGroups(sources: List<MangaSource>, query: String, shown: (String) -> String = { it }): List<SourceGroup> {
    val q = query.trim()
    return sources.groupBy { Triple(it.name, it.kind, it.via) }.map { (key, list) -> SourceGroup(key.first, key.second, list, key.third) }
        .filter { g -> q.isEmpty() || g.name.contains(q, true) || g.via?.contains(q, true) == true || g.sources.any { s -> languageName(s.lang).let { it.contains(q, true) || shown(it).contains(q, true) } || s.lang.equals(q, true) } }
}

/** A row of its own in the picker, such as a library. */
internal class PickerExtra(val id: String, val label: String, val icon: ImageVector, val tint: Color? = null)

private val RowShape = RoundedCornerShape(14.dp)

/** Picks one source, or all ([all], given back as null). An extension in several languages is one row that opens. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SourcePickerSheet(
    title: String,
    /** The row for every source at once; null when it has to be one. */
    all: String?,
    allIcon: ImageVector,
    sources: List<MangaSource>,
    chosen: String?,
    onClose: () -> Unit,
    /** What else can be picked, above the sources. */
    before: List<PickerExtra> = emptyList(),
    onPick: (String?) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val groups = remember(sources, text) { sourceGroups(sources, text, I18n::tr) }
    var open by remember { mutableStateOf(groups.firstOrNull { g -> g.sources.any { it.id == chosen } }) }
    val pick = { id: String? -> onClose(); onPick(id) }
    // Opens at the chosen one, with the row before it in sight.
    val list = rememberLazyListState(groups.indexOfFirst { g -> g.sources.any { it.id == chosen } }.let { if (it < 0) 0 else it + before.size })
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            SheetSearch(text) { text = it }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (text.isBlank()) items(before, key = { "extra:${it.id}" }) { extra ->
                    PickerCard(chosen == extra.id, { pick(extra.id) }) {
                        PickerLine({ SheetIcon(extra.icon, extra.tint ?: HarborColors.InkMuted) }, { Text(extra.label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium) }) { if (chosen == extra.id) Chosen() }
                    }
                }
                if (text.isBlank() && all != null) item(key = "all") {
                    PickerCard(chosen == null, { pick(null) }) {
                        PickerLine({ SheetIcon(allIcon, HarborColors.InkMuted) }, { Text(all, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium) }) { if (chosen == null) Chosen() }
                    }
                }
                items(groups, key = { "${it.kind}:${it.via}:${it.name}" }) { group ->
                    val on = group.sources.any { it.id == chosen }
                    val single = group.sources.singleOrNull()
                    val isOpen = single == null && open?.name == group.name && open?.kind == group.kind && open?.via == group.via
                    PickerCard(on, { if (single != null) pick(single.id) else open = if (isOpen) null else group }) {
                        PickerLine(
                            { SourcePicture(group.sources.first(), 40.dp) },
                            {
                                NameText(group.name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (single != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LanguageMark(single.lang, 18.dp)
                                    Text(languageName(single.lang), color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1)
                                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    group.sources.take(FLAGS).forEach { LanguageMark(it.lang, 18.dp) }
                                    if (group.sources.size > FLAGS) NameText("\u200E+${group.sources.size - FLAGS}", color = HarborColors.InkSubtle, fontSize = 12.sp)
                                }
                            },
                        ) {
                            group.via?.let { ServerMark(it) }
                            if (on) Chosen()
                            if (single == null) Icon(if (isOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
                        }
                        AnimatedVisibility(isOpen) {
                            FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                group.sources.forEach { s -> Pill(languageName(s.lang), s.id == chosen, { pick(s.id) }) { LanguageMark(s.lang, 20.dp) } }
                            }
                        }
                    }
                }
                if (groups.isEmpty()) item(key = "none") { Text("No matches", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp, horizontal = 4.dp)) }
            }
        }
    }
}

/** Says an extension is on a server of yours, not on this device. */
@Composable
private fun ServerMark(name: String) = Row(
    Modifier.clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
) {
    Icon(Icons.Rounded.Dns, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
    NameText(name, color = HarborColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
}

/** How many flags fit beside each other before the rest are counted. */
private const val FLAGS = 6

@Composable
internal fun SheetSearch(text: String, onText: (String) -> Unit) = BasicTextField(
    text, onText, Modifier.fillMaxWidth(), singleLine = true,
    textStyle = TextStyle(fontFamily = appFont(), color = HarborColors.Ink, fontSize = 14.5.sp), cursorBrush = SolidColor(HarborColors.Accent),
) { field ->
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).glass(CircleShape, HarborColors.Elevated, HarborColors.EdgeSoft).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text("Search", color = HarborColors.InkSubtle, fontSize = 14.5.sp, maxLines = 1)
            field()
        }
        if (text.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkMuted, modifier = Modifier.size(34.dp).clip(CircleShape).clickable { onText("") }.padding(8.dp))
    }
}

@Composable
private fun PickerCard(on: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RowShape)
        .background(if (on) HarborColors.Accent.copy(alpha = 0.1f) else HarborColors.ElevatedSolid.copy(alpha = 0.55f))
        .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.55f) else HarborColors.EdgeSoft, RowShape)
        .clickable(onClick = onClick),
    content = content,
)

@Composable
private fun PickerLine(icon: @Composable () -> Unit, words: @Composable ColumnScope.() -> Unit, end: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 12.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    icon()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), content = words)
    end()
}

@Composable
private fun SheetIcon(icon: ImageVector, tint: Color) =
    Box(Modifier.size(40.dp).glass(RoundedCornerShape(10.dp), HarborColors.Raised), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp)) }

@Composable
private fun Chosen() = Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
