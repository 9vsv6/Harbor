package app.harbor.android.ui.manga

import android.icu.util.ULocale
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DisabledByDefault
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import androidx.compose.material3.ModalBottomSheet
import app.harbor.android.i18n.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.languageFlag
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.Field
import app.harbor.android.ui.live.FormButton
import coil.compose.AsyncImage
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/** One line of the sheet: a filter, or what's inside an open group. */
private class FilterLine(val key: String, val filter: Filter<*>, val inside: Boolean, val choice: Int = -1)

/**
 * The filters a source offers, as Mihon shows them: Reset and Filter on top, groups that open, and boxes
 * that leave a genre out on a second press. [filters] is null while they load; a source without any
 * is filtered by [status] from what it listed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceFilterSheet(filters: FilterList?, status: String, onStatus: (String) -> Unit, onReset: () -> Unit, onApply: () -> Unit, onClose: () -> Unit) {
    val open = remember(filters) { mutableStateMapOf<String, Boolean>() }
    // The extension's filters aren't states: a press on an order says so here.
    var turn by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().then(if (filters.isNullOrEmpty()) Modifier else Modifier.fillMaxHeight(0.85f)).imePadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                FormButton("Reset", false, true, onClick = onReset)
                Box(Modifier.weight(1f))
                if (!filters.isNullOrEmpty()) FormButton("Filter", true, true, onClick = onApply)
            }
            when {
                filters == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), color = HarborColors.InkMuted, strokeWidth = 2.5.dp) }
                filters.isEmpty() -> Column(Modifier.padding(bottom = 20.dp)) {
                    SheetNote("Status")
                    listOf("all" to "Any", "ongoing" to "Ongoing", "completed" to "Completed").forEach { (key, label) -> SheetRow(label, on = key == status) { onStatus(key) } }
                }
                else -> {
                    val lines = filters.flatMapIndexed { i, f ->
                        val isOpen = open["$i"] == true
                        listOf(FilterLine("$i", f, false)) + when {
                            !isOpen -> emptyList()
                            f is Filter.Group<*> -> f.state.mapIndexedNotNull { n, one -> (one as? Filter<*>)?.let { FilterLine("$i/$n", it, true) } }
                            f is Filter.Sort -> f.values.indices.map { FilterLine("$i/$it", f, true, it) }
                            else -> emptyList()
                        }
                    }
                    val turned = turn
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
                        items(lines, key = { it.key }) { line -> FilterLineRow(line, open[line.key] == true, { open[line.key] = open[line.key] != true }, turned) { turn++ } }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterLineRow(line: FilterLine, open: Boolean, onToggle: () -> Unit, turn: Int, onTurn: () -> Unit) {
    val start = if (line.inside) 14.dp else 0.dp
    when (val f = line.filter) {
        is Filter.Header -> if (f.name.isNotBlank()) SheetNote(f.name)
        is Filter.Separator -> Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
        is Filter.CheckBox -> {
            var on by remember(f) { mutableStateOf(f.state) }
            SheetRow(f.name, box = if (on) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, tint = if (on) HarborColors.Accent else HarborColors.InkSubtle, start = start) { on = !on; f.state = on }
        }
        is Filter.TriState -> {
            var at by remember(f) { mutableIntStateOf(f.state) }
            val box = when (at) { Filter.TriState.STATE_INCLUDE -> Icons.Rounded.CheckBox; Filter.TriState.STATE_EXCLUDE -> Icons.Rounded.DisabledByDefault; else -> Icons.Rounded.CheckBoxOutlineBlank }
            val tint = when (at) { Filter.TriState.STATE_INCLUDE -> HarborColors.Accent; Filter.TriState.STATE_EXCLUDE -> Color(0xFFEF4444); else -> HarborColors.InkSubtle }
            SheetRow(f.name, box = box, tint = tint, start = start) { at = (at + 1) % 3; f.state = at }
        }
        is Filter.Text -> {
            var text by remember(f) { mutableStateOf(f.state) }
            Box(Modifier.padding(start = start, top = 6.dp, bottom = 8.dp)) { Field(f.name, null, text, "") { text = it; f.state = it } }
        }
        is Filter.Select<*> -> {
            var at by remember(f) { mutableIntStateOf(f.state) }
            var menu by remember { mutableStateOf(false) }
            Box {
                SheetRow(f.name, value = f.values.getOrNull(at)?.toString().orEmpty(), end = Icons.Rounded.KeyboardArrowDown, start = start) { menu = true }
                Box(Modifier.align(Alignment.BottomEnd)) {
                    DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated, modifier = Modifier.heightIn(max = 420.dp)) {
                        f.values.forEachIndexed { i, v -> PickRow(v.toString(), i == at) { menu = false; at = i; f.state = i } }
                    }
                }
            }
        }
        is Filter.Group<*> -> SheetRow(f.name, end = if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, strong = true, onClick = onToggle)
        is Filter.Sort -> if (line.choice < 0) SheetRow(f.name, end = if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, strong = true, onClick = onToggle)
        else {
            // The chosen order has an arrow; pressing it again turns it round.
            val state = remember(f, turn) { f.state }
            val on = state?.index == line.choice
            SheetRow(f.values[line.choice], box = if (!on) null else if (state?.ascending == true) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, tint = HarborColors.Accent, start = start, room = true) {
                f.state = Filter.Sort.Selection(line.choice, if (on) state?.ascending != true else state?.ascending ?: false)
                onTurn()
            }
        }
    }
}

@Composable
private fun SheetNote(text: String) = Text(text, color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))

@Composable
private fun SheetRow(
    label: String, value: String? = null, box: ImageVector? = null, tint: Color = HarborColors.InkMuted, end: ImageVector? = null, on: Boolean = false, strong: Boolean = false,
    start: Dp = 0.dp, room: Boolean = false, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(start = 10.dp + start, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (box != null) Icon(box, null, tint = tint, modifier = Modifier.size(22.dp)) else if (room) Box(Modifier.size(22.dp))
        Text(label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = if (strong || on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        value?.let { Text(it, color = HarborColors.InkMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f)) }
        end?.let { Icon(it, null, tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp)) }
        if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PickRow(label: String, on: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label, color = HarborColors.Ink, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) },
    trailingIcon = { if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp)) },
    onClick = onClick,
)

/** Languages of a region with a flag of its own, and ones that have none. */
private val OWN_FLAGS = mapOf("eu" to null, "gl" to null, "cy" to "gb-wls", "eo" to null, "la" to null)

/** The flag picture for a language: its usual one, else the country where it's mostly spoken. */
internal fun flagCodeOf(lang: String): String? {
    val code = lang.lowercase()
    if (code in OWN_FLAGS) return OWN_FLAGS[code]
    if (code.isBlank() || code in setOf("all", "any", "multi", "other")) return null
    val letters = languageFlag(code).codePoints().toArray().filter { it in 0x1F1E6..0x1F1FF }
    if (letters.size == 2) return letters.joinToString("") { ('a' + (it - 0x1F1E6)).toString() }
    return runCatching { ULocale.addLikelySubtags(ULocale.forLanguageTag(code.replace('_', '-'))).country.lowercase() }.getOrNull()?.takeIf { it.length == 2 && it.all(Char::isLetter) }
}

/** A language's flag; a globe for Multi, letters for one without a flag. */
@Composable
internal fun LanguageMark(lang: String, width: Dp = 27.dp) {
    val flag = remember(lang) { flagCodeOf(lang) }
    var failed by remember(lang) { mutableStateOf(false) }
    val shape = RoundedCornerShape(3.dp)
    // The flag pictures have no Catalan one: four red stripes on yellow.
    if (lang.lowercase() == "ca") androidx.compose.foundation.Canvas(Modifier.size(width, width * 2 / 3).clip(shape)) {
        drawRect(Color(0xFFFCDD09))
        val stripe = size.height / 9
        for (i in 0 until 4) drawRect(Color(0xFFDA121A), androidx.compose.ui.geometry.Offset(0f, stripe * (2 * i + 1)), androidx.compose.ui.geometry.Size(size.width, stripe))
    }
    else if (flag != null && !failed) AsyncImage("https://flagcdn.com/w80/$flag.png", null, contentScale = ContentScale.Crop, onError = { failed = true }, modifier = Modifier.size(width, width * 2 / 3).clip(shape).background(HarborColors.Raised).border(1.dp, HarborColors.EdgeSoft, shape))
    else Box(Modifier.size(width, width * 2 / 3), contentAlignment = Alignment.Center) {
        Icon(if (lang == "all" || lang == "any") Icons.Rounded.Language else Icons.Rounded.Translate, null, tint = HarborColors.InkMuted, modifier = Modifier.size(width * 2 / 3))
    }
}

/** Every language with extensions, to find one by typing. [languages] are code and name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSheet(languages: List<Pair<String, String>>, chosen: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val shown = remember(languages, text) {
        val q = text.trim()
        languages.filter { (code, name) -> q.isEmpty() || name.contains(q, true) || code.equals(q, true) || app.harbor.android.data.manga.languageName(code).contains(q, true) }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding().navigationBarsPadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Language", null, text, "Search") { text = it }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(shown, key = { it.first }) { (code, name) ->
                    val on = code == chosen
                    Row(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick(code) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LanguageMark(code, 30.dp)
                        Text(name, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (on) Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                    }
                }
                if (shown.isEmpty()) item(key = "none") { Text("No matches", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp)) }
            }
        }
    }
}

@Composable
internal fun Pill(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, arrow: Boolean = false, mark: (@Composable () -> Unit)? = null) {
    val ink = if (on) HarborColors.Canvas else HarborColors.InkMuted
    Row(
        modifier.height(38.dp).clip(CircleShape).background(if (on) HarborColors.Ink else HarborColors.Elevated).border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape)
            .clickable(onClick = onClick).padding(start = 14.dp, end = if (arrow) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        mark?.invoke()
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (arrow) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = ink, modifier = Modifier.size(18.dp))
    }
}

/** Above the extensions: their language and the ones installed or not on the left, NSFW ones on the right. */
@Composable
internal fun ExtensionPills(languages: List<Pair<String, String>>, lang: String, onLang: (String) -> Unit, show: String, onShow: (String) -> Unit, nsfw: Boolean? = null, onNsfw: (Boolean) -> Unit = {}) {
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val shows = listOf("all" to "All", "installed" to "Installed", "available" to "Not installed")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(languages.firstOrNull { it.first == lang }?.second ?: "All languages", false, { picking = true }, Modifier.weight(1f, fill = false), arrow = true) { LanguageMark(lang, 21.dp) }
            Box {
                Pill(shows.first { it.first == show }.second, show != "all", { menu = true }, arrow = true)
                DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) { shows.forEach { (key, label) -> PickRow(label, key == show) { menu = false; onShow(key) } } }
            }
        }
        if (nsfw != null) Pill("NSFW", nsfw, { onNsfw(!nsfw) }, mark = if (!nsfw) null else ({ Icon(Icons.Rounded.Check, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp)) }))
    }
    if (picking) LanguageSheet(languages, lang, { picking = false }) { picking = false; onLang(it) }
}
