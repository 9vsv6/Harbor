package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.plugins.InstalledPlugin
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.manga.LanguageMark
import app.harbor.android.ui.manga.Pill
import app.harbor.android.ui.manga.SheetSearch
import app.harbor.android.ui.manga.normLang

/** The last used of [ids] beside the open one, as many as there is [room] for; in your own order, so none jumps about as you switch. */
internal fun pluginShortcuts(ids: List<String>, recent: List<String>, current: String?, room: Int): List<String> {
    val others = ids.filter { it != current }
    val kept = others.sortedBy { recent.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }.take(room.coerceAtLeast(0)).toSet()
    return others.filter { it in kept }
}

private val Tall = 56.dp
private val Tile = RoundedCornerShape(14.dp)
/** Below this many, a list of the last used only repeats what is in sight. */
private const val MANY = 9

private val InstalledPlugin.language get() = normLang(lang.singleOrNull())

/** The open plugin, which opens the list of them all, and the ones you used last a tap away. */
@Composable
internal fun PluginSwitcher(
    plugins: List<InstalledPlugin>, current: InstalledPlugin, recent: List<String>, loading: Set<String>,
    /** False while the page shows a search through every plugin. */
    showing: Boolean,
    modifier: Modifier, onPick: (String) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 8.dp
        val narrow = maxWidth < 480.dp
        val room = ((maxWidth - 212.dp) / (Tall + gap)).toInt().coerceIn(0, 8)
        // One with no picture that you never opened would be a bare letter.
        val near = pluginShortcuts(plugins.filter { it.icon != null || it.id in recent }.map { it.id }, recent, current.id, room).mapNotNull { id -> plugins.firstOrNull { it.id == id } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            Row(
                Modifier.weight(1f, fill = false).widthIn(max = 380.dp).fillMaxWidth().height(Tall).clip(Tile).background(if (showing) HarborColors.Raised else HarborColors.Surface)
                    .border(if (showing) 1.5.dp else 1.dp, if (showing) HarborColors.Accent else HarborColors.EdgeSoft, Tile)
                    .clickable { if (plugins.size > 1) choosing = true else onPick(current.id) }.padding(start = 9.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Picture(current, 38.dp, current.id in loading)
                Words(current, true, Modifier.weight(1f))
                if (plugins.size > 1) Row(
                    Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.08f)).padding(start = 11.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // A phone keeps the width for the name.
                    NameText(if (narrow) "${plugins.size}" else "${I18n.tr("All")} \u00b7 ${plugins.size}", color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                }
            }
            near.forEach { p ->
                Box(
                    Modifier.size(Tall).glass(Tile, HarborColors.Surface, HarborColors.EdgeSoft)
                        .semantics { contentDescription = p.name }.clickable { onPick(p.id) },
                    contentAlignment = Alignment.Center,
                ) { Picture(p, 38.dp, p.id in loading) }
            }
        }
    }
    if (choosing) PluginChooser(plugins, current.id, recent, { choosing = false }) { choosing = false; onPick(it) }
}

/** Every plugin at once: found by name or language, the last used first when there are many. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginChooser(plugins: List<InstalledPlugin>, current: String, recent: List<String>, onClose: () -> Unit, onPick: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf<String?>(null) }
    val langs = remember(plugins) { plugins.groupingBy { it.language }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val q = text.trim()
    val found = plugins.filter { p -> (lang == null || p.language == lang) && (q.isEmpty() || p.name.contains(q, true) || langLabel(p.language).let { it.contains(q, true) || I18n.tr(it).contains(q, true) }) }
    val last = if (plugins.size < MANY || q.isNotEmpty() || lang != null) emptyList() else recent.mapNotNull { id -> plugins.firstOrNull { it.id == id && id != current } }.take(4)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        // Only a long list takes the height: a short one stays within reach of the thumb.
        Column(
            Modifier.fillMaxWidth().then(if (plugins.size < MANY) Modifier else Modifier.fillMaxHeight(0.85f)).imePadding().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Plugins", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                NameText("${plugins.size}", color = HarborColors.InkSubtle, fontSize = 15.sp)
            }
            SheetSearch(text) { text = it }
            if (langs.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("All", lang == null, { lang = null }, Modifier.width(IntrinsicSize.Max))
                langs.forEach { code -> Pill(langLabel(code), lang == code, { lang = if (lang == code) null else code }, Modifier.width(IntrinsicSize.Max)) { LanguageMark(code, 20.dp) } }
            }
            LazyVerticalGrid(
                GridCells.Adaptive(158.dp), Modifier.weight(1f, fill = plugins.size >= MANY).fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (last.isNotEmpty()) {
                    header("last", "Recently used")
                    items(last, key = { "last:${it.id}" }) { p -> Choice(p, false) { onPick(p.id) } }
                    header("all", "All")
                }
                items(found, key = { it.id }) { p -> Choice(p, p.id == current) { onPick(p.id) } }
                if (found.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) { Text("No plugins match your search.", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp, horizontal = 4.dp)) }
            }
        }
    }
}

private fun LazyGridScope.header(key: String, text: String) = item(key = "h:$key", span = { GridItemSpan(maxLineSpan) }) {
    Text(text, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
private fun Choice(p: InstalledPlugin, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(62.dp).clip(Tile).background(if (on) HarborColors.Accent.copy(alpha = 0.1f) else HarborColors.ElevatedSolid.copy(alpha = 0.55f))
        .border(1.dp, if (on) HarborColors.Accent.copy(alpha = 0.7f) else HarborColors.EdgeSoft, Tile)
        .semantics { selected = on }.clickable(onClick = onClick).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
) {
    Picture(p, 40.dp, false)
    Words(p, on, Modifier.weight(1f))
}

@Composable
private fun Words(p: InstalledPlugin, strong: Boolean, modifier: Modifier) = Column(modifier) {
    NameText(p.name, color = if (strong) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.86f), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(langLabel(p.language), color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Picture(p: InstalledPlugin, size: Dp, loading: Boolean) = Box(contentAlignment = Alignment.Center) {
    PluginIcon(p.icon, p.name, size)
    if (loading) Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
    }
}
