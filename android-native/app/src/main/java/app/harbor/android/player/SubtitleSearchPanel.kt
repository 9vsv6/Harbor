package app.harbor.android.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Subtitle
import app.harbor.android.data.SubtitleNames
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.theme.solid

private val SearchMuted get() = HarborColors.Tint.copy(alpha = 0.6f)
private val SearchSubtle get() = HarborColors.Tint.copy(alpha = 0.451f)
private val SearchRaised get() = PlayerMenuColors.raised(HarborColors.Raised)
private val SearchEdge get() = HarborColors.Tint.copy(alpha = 0.149f)
private val AddedGreen = Color(0xFF34D399)
private const val PAGE_SIZE = 30

/** PC's "Title S01E02" search label (search-query.ts subtitleSearchLabel). */
internal fun subtitleSearchLabel(title: String, season: Int?, episode: Int?): String =
    if (season == null || episode == null) title
    else "$title S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"

/** "Title S01E02" back into its title, season and episode. */
internal fun parseSubtitleQuery(query: String): Triple<String, Int?, Int?> {
    val m = Regex("""^(.*?)[\s.]*S(\d{1,2})\s*E(\d{1,3})\s*$""", RegexOption.IGNORE_CASE).find(query.trim())
        ?: return Triple(query.trim(), null, null)
    return Triple(m.groupValues[1].trim(), m.groupValues[2].toIntOrNull(), m.groupValues[3].toIntOrNull())
}

/**
 * Harbor PC's subtitle search inside the subtitle menu (subtitle-menu/search-section.tsx and
 * search-results.tsx): the title is filled in, every source is searched, and the results come in
 * language groups (yours first, 30 a page) with filters. Each row shows its source, format,
 * downloads and how well it fits the playing file; + adds it to the list, and added ones are green.
 */
@Composable
internal fun SubtitleSearchPanel(state: PlayerState, actions: PlayerActions, modifier: Modifier = Modifier) {
    val videoId = state.videoId
    val parts = videoId.split(':')
    val playingSeason = parts.getOrNull(1)?.toIntOrNull()
    val playingEpisode = parts.getOrNull(2)?.toIntOrNull()
    val title = state.meta?.name ?: state.title
    val playingQuery = subtitleSearchLabel(title, playingSeason, playingEpisode)
    var query by remember(videoId) { mutableStateOf(playingQuery) }
    var results by remember(videoId) { mutableStateOf<List<Subtitle>?>(state.allAddonSubs.takeIf { it.isNotEmpty() }) }
    var pending by remember(videoId) { mutableIntStateOf(0) }
    var revision by remember(videoId) { mutableIntStateOf(0) }
    var hideHi by remember { mutableStateOf(false) }
    var forcedOnly by remember { mutableStateOf(false) }
    var bySource by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(true) }
    var active by remember(videoId) { mutableStateOf(true) }
    DisposableEffect(videoId) { onDispose { active = false } }
    val langs = state.subLanguages
    val video = state.videoRelease

    fun run() {
        val (name, s, e) = parseSubtitleQuery(query)
        if (name.length < 2) return
        revision++
        val mine = revision
        pending = 2
        val playing = name.equals(title, true)
        actions.findSubtitles(name, s ?: playingSeason.takeIf { playing }, e ?: playingEpisode.takeIf { playing }) { found, left ->
            if (active && mine == revision) {
                results = (found + if (playing) state.allAddonSubs else emptyList()).distinctBy { it.url }
                pending = left
            }
        }
    }
    // As PC: opening the search runs it for what's playing.
    LaunchedEffect(videoId) { run() }

    val filtered = results?.filter { (!hideHi || !it.hearingImpaired) && (!forcedOnly || it.forced) }
    val groups = remember(filtered, bySource, langs, video) {
        val ordered = SubtitlePicker.order(filtered.orEmpty(), langs, video, playingSeason, playingEpisode)
        val byLang = LinkedHashMap<String, MutableList<Subtitle>>()
        ordered.forEach { byLang.getOrPut(languageKey(it.lang)) { mutableListOf() }.add(it) }
        if (bySource) byLang.values.forEach { list -> list.sortBy { SubtitleNames.provider(it).orEmpty().lowercase() } }
        val wanted = langs.map(::languageKey)
        byLang.entries.sortedBy { wanted.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }.map { it.key to it.value.toList() }
    }
    val added = state.addonSubs.orEmpty().map { it.url }.toSet()

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.raised(HarborColors.Canvas.copy(alpha = 0.6f)))
                    .border(1.dp, SearchEdge, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = SearchSubtle, modifier = Modifier.size(15.dp))
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search any show or movie", color = SearchSubtle, fontSize = 13.5.sp, maxLines = 1)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Tint, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(HarborColors.Tint),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { run() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!query.equals(playingQuery, true)) Box(
                    Modifier.size(24.dp).clip(CircleShape).clickable(onClickLabel = I18n.tr("Back to what's playing")) { query = playingQuery; run() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, I18n.tr("Back to what's playing"), tint = SearchSubtle, modifier = Modifier.size(13.dp)) }
            }
            Box(
                Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(SearchRaised).border(1.dp, SearchEdge, RoundedCornerShape(10.dp))
                    .clickable(enabled = pending == 0 && query.trim().length >= 2) { run() }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (pending > 0) CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.Tint, strokeWidth = 2.dp)
                else Text("Search", color = HarborColors.Tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!results.isNullOrEmpty()) {
                val count = listOf(hideHi, forcedOnly, bySource).count { it }
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(if (filtersOpen) SearchRaised else Color.Transparent)
                        .border(1.dp, SearchEdge, RoundedCornerShape(10.dp)).clickable(onClickLabel = I18n.tr(if (filtersOpen) "Hide filters" else "Show filters")) { filtersOpen = !filtersOpen },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Tune, I18n.tr("Toggle filters"), tint = HarborColors.Tint, modifier = Modifier.size(16.dp))
                    if (count > 0) Box(
                        Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp).clip(CircleShape).background(HarborColors.Accent),
                        contentAlignment = Alignment.Center,
                    ) { Text("$count", color = HarborColors.OnAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (filtersOpen && !results.isNullOrEmpty()) Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The chips scroll sideways when they don't fit (large system text), so the row keeps one
            // line's height and the results below stay in view.
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip("Hide HI/SDH", hideHi) { hideHi = !hideHi }
                FilterChip("Forced only", forcedOnly) { forcedOnly = !forcedOnly }
                FilterChip("Sort by source", bySource) { bySource = !bySource }
            }
            Text(I18n.tr("{shown} of {total}").replace("{shown}", "${filtered?.size ?: 0}").replace("{total}", "${results?.size ?: 0}"), color = SearchSubtle, fontSize = 11.sp, maxLines = 1, softWrap = false)
        }
        when {
            pending > 0 && results.isNullOrEmpty() -> SearchNote("Searching every source…", spinning = true)
            pending > 0 -> SearchNote(I18n.tr("Still searching {count} more…").replace("{count}", "$pending"), spinning = true)
            results?.isEmpty() == true -> SearchNote("No subtitles found. Try another title above, or the season and episode.")
        }
        var open by remember(videoId) { mutableStateOf<Set<String>?>(null) }
        val openGroups = open ?: setOfNotNull(groups.firstOrNull()?.first)
        val pages = remember(videoId) { mutableStateMapOf<String, Int>() }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            groups.forEach { (lang, items) ->
                val isOpen = lang in openGroups
                val pageCount = maxOf(1, (items.size + PAGE_SIZE - 1) / PAGE_SIZE)
                val page = (pages[lang] ?: 0).coerceIn(0, pageCount - 1)
                item(key = "g-$lang") {
                    Row(
                        Modifier.fillMaxWidth().background(HarborColors.Canvas.copy(alpha = 0.4f)).clickable {
                            open = if (isOpen) openGroups - lang else openGroups + lang
                        }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LangTag(lang)
                        Text(languageName(lang).uppercase(), color = SearchMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, maxLines = 1)
                        Text("${items.size}", color = SearchSubtle, fontSize = 11.sp)
                        if (isOpen && pageCount > 1) {
                            PageArrow(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous page", page > 0) { pages[lang] = page - 1 }
                            Text("${page + 1}/$pageCount", color = SearchSubtle, fontSize = 10.5.sp)
                            PageArrow(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next page", page < pageCount - 1) { pages[lang] = page + 1 }
                        }
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = SearchSubtle, modifier = Modifier.size(16.dp).rotate(if (isOpen) 0f else -90f))
                    }
                }
                if (isOpen) items(items.drop(page * PAGE_SIZE).take(PAGE_SIZE), key = { "r-$lang-" + it.url }) { sub ->
                    ResultRow(sub, sub.url in added, SubtitlePicker.percent(sub, video, playingSeason, playingEpisode)) {
                        state.addonSubs = (state.addonSubs.orEmpty() + sub).distinctBy { it.url }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.solid(RoundedCornerShape(50), if (on) HarborColors.Solid else SearchRaised).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
    ) { Text(label, color = if (on) HarborColors.OnSolid else SearchMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun PageArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(22.dp).clip(RoundedCornerShape(4.dp)).clickable(enabled = enabled, onClickLabel = I18n.tr(label), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, I18n.tr(label), tint = if (enabled) SearchMuted else HarborColors.Tint.copy(alpha = 0.2f), modifier = Modifier.size(14.dp)) }
}

@Composable
private fun SearchNote(text: String, spinning: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (spinning) CircularProgressIndicator(Modifier.size(12.dp), color = SearchSubtle, strokeWidth = 1.5.dp)
        Text(text, color = SearchMuted, fontSize = 12.5.sp)
    }
}

/** PC's source colours for the provider name under each result. */
private fun sourceColor(sub: Subtitle): Color {
    val name = (SubtitleNames.provider(sub) ?: sub.from ?: "").lowercase()
    return when {
        "opensubtitles" in name -> Color(0xFF34D399)
        "subdl" in name -> Color(0xFF2DD4BF)
        "subsource" in name -> Color(0xFF38BDF8)
        "wyzie" in name -> Color(0xFFC084FC)
        "podnapisi" in name -> Color(0xFFFB7185)
        "gestdown" in name -> Color(0xFFFB923C)
        else -> Color(0xFF60A5FA)
    }
}

private fun compactCount(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "%.1fk".format(n / 1_000.0).replace(".0k", "k")
    else -> "$n"
}

@Composable
private fun ResultRow(sub: Subtitle, added: Boolean, percent: Int, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (added) AddedGreen.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(enabled = !added, onClick = onAdd).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier.padding(top = 1.dp).size(20.dp).clip(CircleShape).background(if (added) AddedGreen.copy(alpha = 0.2f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            if (added) Icon(Icons.Rounded.Check, I18n.tr("Added"), tint = Color(0xFF6EE7B7), modifier = Modifier.size(13.dp))
            else Icon(Icons.Rounded.Add, I18n.tr("Add"), tint = SearchSubtle, modifier = Modifier.size(15.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(SubtitleNames.title(sub), color = HarborColors.Tint, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (added) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(AddedGreen.copy(alpha = 0.2f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(I18n.tr("Added").uppercase(), color = Color(0xFF6EE7B7), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(SubtitleNames.provider(sub) ?: sub.from ?: "", color = sourceColor(sub), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                SubtitleNames.format(sub).takeIf { it.isNotBlank() }?.let {
                    Text("·", color = SearchSubtle, fontSize = 11.5.sp); Text(it.uppercase(), color = SearchSubtle, fontSize = 11.5.sp, maxLines = 1)
                }
                if (sub.downloads > 0) { Text("·", color = SearchSubtle, fontSize = 11.5.sp); Text(I18n.tr("{count} dl").replace("{count}", compactCount(sub.downloads)), color = SearchSubtle, fontSize = 11.5.sp, maxLines = 1) }
                if (percent > 0) { Text("·", color = SearchSubtle, fontSize = 11.5.sp); Text("$percent%", color = SearchSubtle, fontSize = 11.5.sp, maxLines = 1) }
                if (sub.hearingImpaired) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0x26FBBF24)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text("HI", color = Color(0xFFFDE68A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                if (sub.forced) Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0x2638BDF8)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text(I18n.tr("Forced").uppercase(), color = Color(0xFFBAE6FD), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
