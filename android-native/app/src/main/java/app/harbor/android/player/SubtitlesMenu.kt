package app.harbor.android.player

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.data.Subtitle
import app.harbor.android.data.SubtitleNames
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import java.util.Locale

private val Ink get() = PlayerMenuColors.Ink
private val InkMuted get() = PlayerMenuColors.InkMuted
private val InkSubtle get() = PlayerMenuColors.InkSubtle
private val Line get() = PlayerMenuColors.Line
private val Item = RoundedCornerShape(10.dp)

private enum class SubTab(val label: String) { All("All"), Embedded("Embedded"), External("External") }

/** One subtitle of the list, from the video or an addon. */
internal class MenuSub(
    val key: String, val title: String, val language: String?, val source: String, val format: String?,
    val embedded: Boolean, val sdh: Boolean, val forced: Boolean, val percent: Int?, val choice: SubChoice,
)

private val SdhWords = Regex("""\b(sdh|cc|hearing[- ]impaired|hi)\b""", RegexOption.IGNORE_CASE)
private val ForcedWord = Regex("""\bforced\b""", RegexOption.IGNORE_CASE)

/** What the tab, the language and the three switches leave; "HI" off hides subtitles for the hard of hearing. */
internal fun shownSubs(rows: List<MenuSub>, embedded: Boolean?, language: String?, hi: Boolean, forcedOnly: Boolean): List<MenuSub> = rows.filter { row ->
    (embedded == null || row.embedded == embedded) && (language == null || languageKey(row.language ?: "und") == language) &&
        (hi || !row.sdh) && (!forcedOnly || row.forced)
}

/** Rows under the place they came from, in the order the places first appear. */
internal fun subsBySource(rows: List<MenuSub>): List<Pair<String, List<MenuSub>>> = rows.groupBy { it.source }.toList()

/**
 * The release's subtitle menu (components/player/subtitle-menu): on/off and your languages at the side,
 * the tabs and switches over the list, and search and Load file under it. Upright ([wide] false) the side
 * column lies down as a row, as the release does it. Each subtitle keeps to two lines here: the release
 * gives the number and match a line of their own on a phone, which left room for three.
 */
@Composable
internal fun ColumnScope.SubtitlesMenu(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, wide: Boolean) {
    var searching by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(SubTab.All) }
    var language by remember { mutableStateOf<String?>(null) }
    var hi by remember { mutableStateOf(!state.settings.hideSdh) }
    var forcedOnly by remember { mutableStateOf(false) }
    var bySource by rememberSaveable { mutableStateOf(false) }
    var closed by remember { mutableStateOf(emptySet<String>()) }

    // Only your subtitle languages, as Harbor PC lists them (and what's on); every language when
    // none of yours has any.
    val wanted = (listOf(prefs.subLanguage) + state.settings.subtitleFallbacks + state.settings.secondarySubLanguage)
        .filter { it.isNotEmpty() }.map(::languageKey).toSet()
    val choice = state.subChoice
    val place = state.videoId.split(':')
    val every = remember(state.embeddedSubs, state.addonSubs, state.videoRelease, state.matchingSubs) {
        state.embeddedSubs.map { track ->
            val words = "${track.label} ${track.detail.orEmpty()}"
            MenuSub("e" + track.key, track.label, known(track.language), "Embedded", track.detail, true, SdhWords.containsMatchIn(words), ForcedWord.containsMatchIn(words), null, SubChoice.Embedded(track.key))
        } + state.addonSubs.orEmpty().map { sub ->
            val title = SubtitleNames.title(sub)
            MenuSub(
                "a" + sub.url, title, sub.lang, SubtitleNames.provider(sub) ?: "External", SubtitleNames.format(sub), false,
                sub.hearingImpaired || SdhWords.containsMatchIn(sub.label.orEmpty()), sub.forced || ForcedWord.containsMatchIn(title),
                if (sub.url in state.matchingSubs) 100
                else SubtitlePicker.percent(sub, state.videoRelease, place.getOrNull(1)?.toIntOrNull(), place.getOrNull(2)?.toIntOrNull()).takeIf { it > 0 && state.videoRelease.isNotBlank() },
                SubChoice.Addon(sub),
            )
        }
    }
    fun on(row: MenuSub) = when (val now = choice) {
        SubChoice.Off -> false
        is SubChoice.Embedded -> (row.choice as? SubChoice.Embedded)?.key == now.key
        is SubChoice.Addon -> (row.choice as? SubChoice.Addon)?.subtitle?.url == now.subtitle.url
    }
    val mine = every.filter { languageKey(it.language ?: "und") in wanted }
    val rows = if (mine.isEmpty()) every else every.filter { it in mine || on(it) }
    val inLanguage = shownSubs(rows, null, language, hi = true, forcedOnly = false)
    // What's on is always listed, whatever the switches say.
    val left = shownSubs(rows, when (tab) { SubTab.All -> null; SubTab.Embedded -> true; SubTab.External -> false }, language, hi, forcedOnly).mapTo(HashSet()) { it.key }
    val listed = rows.filter { it.key in left || tab == SubTab.All && language == null && on(it) }
    val languages = remember(rows) { rows.groupingBy { languageKey(it.language ?: "und") }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value } }
    val currentLanguage = rows.firstOrNull(::on)?.let { languageKey(it.language ?: "und") }
    // Off, the switch brings back the subtitle that was on.
    LaunchedEffect(choice) { if (choice != SubChoice.Off) state.lastSubChoice = choice }
    val resume = state.lastSubChoice?.takeIf { last -> every.any { it.choice == last } } ?: listed.firstOrNull()?.choice

    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Subtitles", color = Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (listed.isNotEmpty()) Text("${listed.size}", color = InkSubtle, fontSize = 11.5.sp, modifier = Modifier.padding(start = 9.dp))
        Box(Modifier.weight(1f))
        if (choice != SubChoice.Off) SyncMenu(state, actions)
        HeaderButton(R.drawable.player_sub_style, "Subtitle appearance", 17) { state.panel = Panel.SubStyle }
        HeaderButton(R.drawable.player_close, "Close", 16) { state.panel = null }
    }
    Rule()
    val switch = @Composable { modifier: Modifier ->
        val off = choice == SubChoice.Off
        Row(
            modifier.clip(Item).then(if (off && resume == null) Modifier else Modifier.background(PlayerMenuColors.Elevated).border(1.dp, PlayerMenuColors.Edge, Item))
                .clickable(enabled = !off || resume != null) { actions.selectSubtitle(if (off) resume!! else SubChoice.Off) }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Radio(!off)
            Text(if (off) "Off" else "On", color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    val second = @Composable { modifier: Modifier ->
        val track = state.secondSub?.let { key -> state.embeddedSubs.firstOrNull { it.key == key } }
        if (track != null) Row(
            modifier.clip(Item).background(HarborColors.Accent.copy(alpha = 0.10f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.25f), Item)
                .clickable { actions.setSecondSubtitle(null) }.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("2ND", color = HarborColors.Accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Text(known(track.language)?.let(::languageName) ?: track.label, color = Ink, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.player_close), "Stop showing as second subtitle", tint = InkSubtle, modifier = Modifier.size(12.dp))
        }
    }
    val languageItems = @Composable { modifier: Modifier ->
        if (languages.size > 1) LanguageItem(null, "All languages", rows.size, language == null, false, modifier) { language = null; searching = false }
        languages.forEach { (lang, count) ->
            LanguageItem(lang, languageName(lang), count, language == lang || languages.size == 1, lang == currentLanguage, modifier) { language = lang.takeIf { languages.size > 1 }; searching = false }
        }
    }
    val body = @Composable { modifier: Modifier ->
        Column(modifier) {
            if (searching) SubtitleSearchPanel(state, actions, Modifier.weight(1f, fill = false))
            else {
                if (rows.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().background(PlayerMenuColors.Canvas.copy(alpha = 0.15f)).horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SubTab.entries.forEach { entry ->
                            val count = when (entry) { SubTab.All -> inLanguage.size; SubTab.Embedded -> inLanguage.count { it.embedded }; SubTab.External -> inLanguage.count { !it.embedded } }
                            TabPill(entry.label, count, tab == entry, enabled = entry == SubTab.All || count > 0) { tab = entry }
                        }
                        Box(Modifier.width(4.dp))
                        SwitchChip("Sort by source", bySource) { bySource = !bySource }
                        SwitchChip("HI", hi) { hi = !hi }
                        SwitchChip("Forced", forcedOnly) { forcedOnly = !forcedOnly }
                    }
                    Rule()
                }
                if (state.subSearching) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(11.dp), color = InkSubtle, strokeWidth = 1.5.dp)
                    Text("Searching every source for more subtitles…", color = InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val groups = if (bySource) subsBySource(listed) else null
                val list = rememberLazyListState()
                // It opens at the subtitle that's on; a new tab, language or switch starts at the top.
                LaunchedEffect(tab, language, hi, forcedOnly, bySource) { list.scrollToItem(if (tab == SubTab.All && language == null && !bySource) listed.indexOfFirst(::on).coerceAtLeast(0) else 0) }
                val numbers = remember(listed) { listed.withIndex().associate { (i, row) -> row.key to i + 1 } }
                val line = @Composable { row: MenuSub ->
                    SubtitleLine(
                        row, on(row), numbers[row.key] ?: 0, second = (row.choice as? SubChoice.Embedded)?.key == state.secondSub && state.secondSub != null,
                        onSecond = (row.choice as? SubChoice.Embedded)?.takeIf { state.engineName == "mpv" }?.let { { actions.setSecondSubtitle(it.key.takeIf { key -> key != state.secondSub }) } },
                    ) { actions.selectSubtitle(row.choice) }
                }
                LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 7.dp), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (listed.isEmpty()) item {
                        MenuNote(
                            when {
                                rows.isNotEmpty() -> "No tracks match these filters. Try toggling HI/SDH or Forced."
                                state.addonSubs == null -> "Looking for subtitles…"
                                else -> "No subtitles found yet. Try the search at the bottom."
                            },
                        )
                    }
                    if (groups != null) groups.forEach { (source, found) ->
                        item(key = "s$source") {
                            SourceHead(source, found.size, source !in closed, found.any(::on)) { closed = if (source in closed) closed - source else closed + source }
                        }
                        if (source !in closed) items(found, key = { it.key }) { line(it) }
                    } else items(listed, key = { it.key }) { line(it) }
                    if (state.addonSubs == null && listed.isNotEmpty()) item { MenuNote("Searching your subtitle addons…") }
                    if (state.subLoading) item { MenuNote("Loading subtitle…") }
                }
            }
        }
    }
    if (wide) Row(Modifier.weight(1f, fill = false)) {
        // Wider with large system text, so language names and the heading still fit.
        val side = 146.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        Column(Modifier.width(side).fillMaxHeight().background(PlayerMenuColors.Sunk).verticalScroll(rememberScrollState()).padding(7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            switch(Modifier.fillMaxWidth())
            second(Modifier.padding(top = 3.dp).fillMaxWidth())
            if (languages.isNotEmpty()) SideLabel(Modifier.padding(start = 9.dp, top = 7.dp, bottom = 3.dp))
            languageItems(Modifier.fillMaxWidth())
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Line))
        body(Modifier.weight(1f))
    } else {
        Row(
            Modifier.fillMaxWidth().background(PlayerMenuColors.Sunk).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            switch(Modifier)
            second(Modifier.widthIn(max = 150.dp))
            if (languages.isNotEmpty()) SideLabel(Modifier.padding(horizontal = 6.dp))
            languageItems(Modifier)
        }
        Rule()
        body(Modifier.weight(1f, fill = false))
    }
    Rule()
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        FootButton(R.drawable.player_search, if (searching) "Hide search" else "Find more subtitles", Modifier.weight(1f)) { searching = !searching }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Line))
        FootButton(R.drawable.player_folder, "Load file", Modifier) { actions.loadSubtitleFile() }
    }
}

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

@Composable
private fun HeaderButton(icon: Int, label: String, size: Int, onClick: () -> Unit) =
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), label, tint = InkMuted, modifier = Modifier.size(size.dp))
    }

@Composable
private fun FootButton(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) =
    Row(modifier.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), null, tint = InkMuted, modifier = Modifier.size(13.dp))
        Text(label, color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

@Composable
private fun SideLabel(modifier: Modifier) = androidx.compose.material3.Text(
    I18n.tr("Languages").uppercase(), color = InkSubtle, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
    letterSpacing = if (I18n.rtl) androidx.compose.ui.unit.TextUnit.Unspecified else 1.4.sp, modifier = modifier,
)

@Composable
private fun LanguageItem(code: String?, name: String, count: Int, picked: Boolean, playing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(Item).then(if (picked) Modifier.background(PlayerMenuColors.Elevated).border(1.dp, PlayerMenuColors.Edge, Item) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (code != null) LangTag(code) else Icon(painterResource(R.drawable.player_second), null, tint = InkMuted, modifier = Modifier.size(14.dp))
        Text(name, color = if (picked) Ink else InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (modifier != Modifier) Modifier.weight(1f) else Modifier)
        if (playing) Box(Modifier.size(6.dp).clip(CircleShape).background(HarborColors.Accent))
        Text("$count", color = InkSubtle, fontSize = 10.5.sp)
    }
}

@Composable
private fun TabPill(label: String, count: Int, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(28.dp).clip(CircleShape).then(if (on) Modifier.background(PlayerMenuColors.Elevated).border(1.dp, PlayerMenuColors.Edge, CircleShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val fade = if (enabled) 1f else 0.4f
        Text(label, color = (if (on) Ink else InkMuted).copy(alpha = fade), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        Text("$count", color = InkSubtle.copy(alpha = fade), fontSize = 11.5.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SwitchChip(label: String, on: Boolean, onClick: () -> Unit) =
    Box(Modifier.height(25.dp).clip(CircleShape).background(if (on) HarborColors.Accent else PlayerMenuColors.Raised).clickable(onClick = onClick).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) HarborColors.OnAccent else InkMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }

@Composable
private fun SourceHead(source: String, count: Int, open: Boolean, playing: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(Item).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(R.drawable.player_chevron), null, tint = InkMuted, modifier = Modifier.size(13.dp).rotate(if (open) 0f else if (I18n.rtl) 90f else -90f))
        Text(source, color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (playing) Box(Modifier.size(6.dp).clip(CircleShape).background(HarborColors.Accent))
        Text("$count", color = InkSubtle, fontSize = 10.5.sp)
    }
}

/** variant-row.tsx: the tick, the name over its language, source and format, then its number and match. */
@Composable
private fun SubtitleLine(row: MenuSub, on: Boolean, number: Int, second: Boolean, onSecond: (() -> Unit)?, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Item).then(if (on || second) Modifier.background(PlayerMenuColors.Raised).border(1.dp, PlayerMenuColors.Edge, Item) else Modifier)
            .clickable(onClick = onPick).padding(start = 10.dp, end = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Radio(on)
        Column(Modifier.weight(1f).padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // The one that's on tells its whole name, moving; the rest are cut.
            Text(row.title, color = Ink, fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (on) Modifier.basicMarquee() else Modifier)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val facts = listOfNotNull(I18n.tr(languageName(row.language ?: "und")).uppercase(), I18n.tr(row.source), row.format?.uppercase()?.removeSuffix(" SUBTITLE")?.takeIf { it.isNotBlank() }).joinToString("  •  ")
                androidx.compose.material3.Text(facts, color = InkSubtle, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (row.sdh) Badge("HI", Color(0xFFFDE68A), Color(0x26FBBF24))
                if (row.forced) Badge(I18n.tr("Forced").uppercase(), Color(0xFFBAE6FD), Color(0x2638BDF8))
            }
        }
        if (onSecond != null && !on) Row(
            Modifier.clip(RoundedCornerShape(8.dp)).then(if (second) Modifier.background(PlayerMenuColors.Elevated).border(1.dp, PlayerMenuColors.Edge, RoundedCornerShape(8.dp)) else Modifier)
                .clickable(onClickLabel = I18n.tr(if (second) "Stop showing as second subtitle" else "Show as second subtitle"), onClick = onSecond).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(painterResource(R.drawable.player_second), null, tint = if (second) Ink else InkSubtle, modifier = Modifier.size(12.dp))
            Text("2ND", color = if (second) Ink else InkSubtle, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        androidx.compose.material3.Text("$number", color = if (on) HarborColors.Accent else InkMuted, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        androidx.compose.material3.Text(
            row.percent?.let { "$it%" } ?: "—", fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(min = 28.dp),
            color = when { (row.percent ?: 0) >= 90 -> HarborColors.Accent; (row.percent ?: 0) >= 70 -> Ink; else -> InkSubtle },
        )
    }
}

@Composable
private fun Badge(label: String, ink: Color, back: Color) = androidx.compose.material3.Text(
    label, color = ink, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(back).padding(horizontal = 4.dp, vertical = 1.dp),
)

// ---- sync-control.tsx ----

/** The "Auto sync ▾" button: live sync, by the sound, the manual offset bar, and a frame-rate fix. */
@Composable
private fun SyncMenu(state: PlayerState, actions: PlayerActions) {
    var open by remember { mutableStateOf(false) }
    val offset = state.subDelayMs
    val auto = state.settings.subtitleAutoSync
    Box {
        Row(
            Modifier.height(36.dp).clip(Item).background(if (open) PlayerMenuColors.Raised else Color.Transparent).clickable { open = !open }.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (auto) "Auto sync" else "Sync", color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Icon(painterResource(R.drawable.player_chevron), null, tint = Ink, modifier = Modifier.size(13.dp).rotate(if (open) 180f else 0f))
            if (offset != 0L || state.subTimeScale != 1.0) Box(Modifier.size(6.dp).clip(CircleShape).background(HarborColors.Accent))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = PlayerMenuColors.Elevated, modifier = Modifier.width(210.dp)) {
            SyncItem(R.drawable.player_live, "Live sync", "Guided") { open = false; actions.startLiveSync() }
            if (auto) SyncItem(R.drawable.player_auto_sync, "Auto sync", null) { open = false; actions.startAutoSync() }
            SyncItem(R.drawable.player_manual_offset, "Manual offset", if (offset != 0L) "%+.1f".format(Locale.US, offset / 1000f) else null) {
                open = false
                state.panel = null
                state.syncBarOpen = true
            }
            Rule()
            Text("FRAME RATE", color = InkSubtle, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 3.dp))
            listOf(1.0 to "As made", 25.0 / 23.976 to "\u206623.976 → 25\u2069", 23.976 / 25.0 to "\u206625 → 23.976\u2069", 25.0 / 24.0 to "\u206624 → 25\u2069", 24.0 / 25.0 to "\u206625 → 24\u2069").forEach { (scale, label) ->
                SyncItem(null, label, if (kotlin.math.abs(state.subTimeScale - scale) < 0.0001) "✓" else null) { open = false; actions.setSubTimeScale(scale) }
            }
        }
    }
}

@Composable
private fun SyncItem(icon: Int?, label: String, trailing: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        icon?.let { Icon(painterResource(it), null, tint = Ink, modifier = Modifier.size(14.dp)) }
        Text(label, color = Ink, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
        trailing?.let { Text(it, color = if (it == "Guided") InkSubtle else HarborColors.Accent, fontSize = 11.sp, fontFamily = if (it == "Guided") null else FontFamily.Monospace) }
    }
}
