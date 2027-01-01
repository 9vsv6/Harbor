package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Playback
import app.harbor.android.ui.Facet
import app.harbor.android.ui.facetRows
import app.harbor.android.ui.facetValues
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AddonIcon
import app.harbor.android.ui.EditionChip
import app.harbor.android.ui.FormatBadge
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.LibraryVerificationBadge
import app.harbor.android.ui.RuleBadges
import app.harbor.android.ui.flagsIn
import app.harbor.android.ui.heroText
import app.harbor.android.ui.shownBadges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Shape = RoundedCornerShape(12.dp)

/** stream-switcher.tsx on a phone or tablet: every source for what's playing, the one that's on marked at its side. */
@Composable
internal fun SourcesMenu(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    val sources = state.sources
    var filtersOpen by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Map<Facet, String>>(emptyMap()) }
    // Reading every source's text is slow: off the main thread, and the button shows once it is done.
    val valuesOf by produceState<Map<RankedStream, Map<Facet, String?>>>(emptyMap(), sources) {
        value = withContext(Dispatchers.Default) { java.util.IdentityHashMap<RankedStream, Map<Facet, String?>>().apply { sources.orEmpty().forEach { put(it, facetValues(it.stream)) } } }
    }
    val rows = remember(sources, valuesOf, chosen) { facetRows(sources.orEmpty(), valuesOf, chosen).filter { it.options.size >= 2 || it.value != null } }
    // One row is the one playing: the same link, else the first with the same name. It stands first, as in the release.
    val playing = sources?.firstOrNull { it.stream.url != null && it.stream.url == state.currentUrl }
        ?: sources?.firstOrNull { state.currentStreamKey != null && Playback.streamKey(it.stream) == state.currentStreamKey }
    val listed = remember(sources, valuesOf, chosen, playing) {
        listOfNotNull(playing) + sources.orEmpty().filter { it !== playing && chosen.all { (facet, value) -> valuesOf[it]?.get(facet) == value } }
    }
    Column(
        modifier.glassWindow(Shape, PlayerMenuColors.Elevated, PlayerMenuColors.Edge)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeadButton(onClick = { if (sources != null) actions.refreshSources() }) {
                if (sources == null || state.sourcesLoading) CircularProgressIndicator(Modifier.size(15.dp), color = PlayerMenuColors.InkMuted, strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.player_refresh), "Refresh", tint = PlayerMenuColors.InkMuted, modifier = Modifier.size(15.dp))
            }
            Text(
                when {
                    sources == null -> "Loading sources…"
                    sources.isEmpty() -> "No other sources"
                    chosen.isNotEmpty() -> heroText("{n} of {total} sources", "n" to "${listed.size}", "total" to "${sources.size}")
                    else -> "${sources.size} sources"
                },
                color = PlayerMenuColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 3.dp),
            )
            if (rows.isNotEmpty()) {
                val on = filtersOpen || chosen.isNotEmpty()
                val ink = if (on) PlayerMenuColors.Ink else PlayerMenuColors.InkMuted
                Row(
                    Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.Raised).then(if (on) Modifier.border(1.dp, HarborColors.Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { filtersOpen = !filtersOpen }.padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(painterResource(R.drawable.player_dials), null, tint = ink, modifier = Modifier.size(14.dp))
                    Text("Filters", color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (chosen.isNotEmpty()) androidx.compose.material3.Text("${chosen.size}", color = HarborColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    Icon(painterResource(R.drawable.player_chevron), null, tint = ink, modifier = Modifier.size(13.dp).rotate(if (filtersOpen) 180f else 0f))
                }
            }
            HeadButton(onClick = { state.panel = null }) { Icon(painterResource(R.drawable.player_close), "Close", tint = PlayerMenuColors.InkMuted, modifier = Modifier.size(16.dp)) }
        }
        Line()
        if (sources == null) return@Column
        if (filtersOpen && rows.isNotEmpty()) {
            SourceFacets(rows, chosen.isNotEmpty(), onClear = { chosen = emptyMap() }) { facet, value -> chosen = if (value == null) chosen - facet else chosen + (facet to value) }
            Line()
        }
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            // Too narrow for the badges beside the text: they go under it.
            val narrow = maxWidth < 560.dp
            LazyColumn {
                items(listed) { source ->
                    SourceLine(source, source === playing, narrow, onCopy = { actions.copySource(source.stream) }) { actions.playSource(source) }
                    Line()
                }
            }
        }
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(PlayerMenuColors.Line))

@Composable
private fun HeadButton(onClick: () -> Unit, content: @Composable () -> Unit) =
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.Raised).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }

/** switcher-row.tsx */
@Composable
private fun SourceLine(source: RankedStream, current: Boolean, narrow: Boolean, onCopy: () -> Unit, onPick: () -> Unit) {
    val stream = source.stream
    val full = HarborDisplay.settings.pickerFullDescription
    var expanded by remember(source) { mutableStateOf(full) }
    var overflows by remember(source) { mutableStateOf(false) }
    val facts = @Composable { modifier: Modifier -> SourceFacts(source, current, modifier, onCopy) }
    Row(
        Modifier.fillMaxWidth().background(if (current) HarborColors.Accent.copy(alpha = 0.09f) else Color.Transparent)
            .drawBehind {
                if (!current) return@drawBehind
                val w = 3.dp.toPx(); val inset = 8.dp.toPx()
                drawRoundRect(HarborColors.Accent, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f, inset), size.copy(width = w, height = size.height - inset * 2), CornerRadius(w))
            }
            .clickable(enabled = !current, onClick = onPick).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(PlayerMenuColors.Raised), contentAlignment = Alignment.Center) {
            source.addon.manifest.let { AddonIcon(it.id, it.name, it.logo, 26.dp, tile = false) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameText((stream.name ?: source.addon.manifest.name).replace('\n', ' '), color = PlayerMenuColors.Ink, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stream.text.isNotBlank()) androidx.compose.material3.Text(
                stream.text.trim(), color = PlayerMenuColors.InkMuted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                // File names and sizes read left to right ("1.2 GB") on an Arabic screen too.
                style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content), textAlign = if (app.harbor.android.i18n.I18n.rtl) androidx.compose.ui.text.style.TextAlign.Right else androidx.compose.ui.text.style.TextAlign.Left, modifier = Modifier.fillMaxWidth(),
                onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow else if (it.lineCount > 2) overflows = true },
            )
            if (overflows) Row(
                Modifier.clip(RoundedCornerShape(6.dp)).clickable { expanded = !expanded }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(if (expanded) "Show less" else "Show more", color = PlayerMenuColors.InkSubtle, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Icon(painterResource(R.drawable.player_chevron), null, tint = PlayerMenuColors.InkSubtle, modifier = Modifier.size(12.dp).rotate(if (expanded) 180f else 0f))
            }
            if (narrow) facts(Modifier.fillMaxWidth().padding(top = 3.dp))
        }
        if (!narrow) facts(Modifier.widthIn(max = 250.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceFacts(source: RankedStream, current: Boolean, modifier: Modifier, onCopy: () -> Unit) {
    val stream = source.stream
    val settings = HarborDisplay.settings
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val middle = Modifier.align(Alignment.CenterVertically)
        if (current) Text(
            "NOW PLAYING", color = HarborColors.Accent, fontSize = 9.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1,
            modifier = middle.clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 5.dp),
        ) else {
            val badges = shownBadges(stream, settings)
            flagsIn(stream).take(3).forEach { androidx.compose.material3.Text(it, fontSize = 14.sp, modifier = middle) }
            badges.forEachIndexed { i, kind -> FormatBadge(kind, if (i == 0) 19.dp else 15.dp, middle) }
            LibraryVerificationBadge(stream, 18.dp)
            RuleBadges(stream, settings, 18.dp)
            EditionChip(stream, 20.dp, middle, badges)
        }
        if (stream.url != null || stream.infoHash != null) Box(middle.size(30.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onCopy), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.player_copy), "Copy stream link", tint = PlayerMenuColors.InkSubtle, modifier = Modifier.size(14.dp))
        }
    }
}
