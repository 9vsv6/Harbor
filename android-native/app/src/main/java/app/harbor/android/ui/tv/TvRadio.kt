package app.harbor.android.ui.tv

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.radio.Radio
import app.harbor.android.data.radio.RadioChoice
import app.harbor.android.data.radio.RadioDirectory
import app.harbor.android.data.radio.RadioFilter
import app.harbor.android.data.radio.RadioStation
import app.harbor.android.data.radio.RadioTopic
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.player.RadioNow
import app.harbor.android.player.RadioPlayer
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.live.LiveRed
import app.harbor.android.ui.live.NowArt
import app.harbor.android.ui.live.OpenActiveSource
import app.harbor.android.ui.live.StationLogo
import app.harbor.android.ui.live.rememberPlaylistStations
import app.harbor.android.ui.live.rememberRadioChoices
import app.harbor.android.ui.live.rememberRadioFound
import app.harbor.android.ui.live.saveStation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MINE = "mine"
private const val LIST = "list"
private const val COLUMNS = 5
/** With the station that's on beside them, the tiles keep their size. */
private const val COLUMNS_BESIDE = 4
private const val PANEL = 160f

/** Live TV's radio on a TV: shelves of stations along the top, the one that's on down the right side. */
@Composable
internal fun TvRadioPage(top: Dp, onTv: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OpenActiveSource()
    val mine by Radio.mine.collectAsState()
    val now by RadioPlayer.now.collectAsState()
    val lineup by LiveTv.lineup.collectAsState()
    val playlist by rememberPlaylistStations(lineup)
    val topics = remember { RadioDirectory.topics(LiveTv.region) }
    var shelf by rememberSaveable { mutableStateOf(if (Radio.mine.value.isEmpty()) topics.first().key else MINE) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var place by rememberSaveable { mutableStateOf<String?>(null) }
    var placeName by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var languageName by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf<RadioFilter?>(null) }
    val chip = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val bar = remember { FocusRequester() }

    if (searching) {
        BackHandler { searching = false }
        TvTyping("Search stations", query, "Name of a station", top, address = false, done = "Search", onChange = { query = it }) { searching = false }
        return
    }
    if (adding) {
        TvAddStation(top) { added -> adding = false; if (added) { query = ""; shelf = MINE } }
        return
    }
    val topic: RadioTopic = RadioDirectory.topic(shelf, topics).copy(place = place, language = language)
    picking?.let { filter ->
        TvRadioFilter(filter, when (filter) { RadioFilter.Country -> place; RadioFilter.Language -> language; RadioFilter.Genre -> topic.tag }, top, { picking = null }) { pick ->
            when (filter) {
                RadioFilter.Country -> { place = pick?.value; placeName = pick?.label.orEmpty(); if (shelf == "country") shelf = topics.first().key }
                RadioFilter.Language -> { language = pick?.value; languageName = pick?.label.orEmpty() }
                RadioFilter.Genre -> shelf = pick?.let { "tag:" + it.value } ?: topics.first().key
            }
            // The stations you keep aren't filtered: what was picked shows the directory.
            if (shelf == MINE || shelf == LIST) shelf = topics.first().key
            picking = null
        }
        return
    }
    BackHandler { if (query.isNotEmpty()) query = "" else onTv() }

    val looking = query.isNotBlank()
    var pages by remember(topic, query) { mutableIntStateOf(1) }
    val found by rememberRadioFound(topic, query, attempt, pages)
    // Where "Show more" was: the first of the new stations is next.
    var grownAt by remember(topic, query) { mutableIntStateOf(-1) }
    val grown = remember { FocusRequester() }
    // The station last highlighted, and the one to go back to when the radio is stopped. Not a state: the tiles don't need it.
    val at = remember(topic, query) { IntArray(1) }
    var backTo by remember(topic, query) { mutableIntStateOf(-1) }
    val columns = if (now != null) COLUMNS_BESIDE else COLUMNS
    val list: List<RadioStation>? = when {
        looking || shelf != MINE && shelf != LIST -> found.stations
        shelf == LIST -> playlist
        else -> mine
    }
    val error = found.error.takeIf { looking || shelf != MINE && shelf != LIST }

    Column(Modifier.fillMaxSize().padding(top = top)) {
        Row(Modifier.fillMaxWidth().height(u(32f)).padding(start = TvInsets.Gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f))) {
            TvPill("TV channels", false, icon = Icons.Outlined.Tv, onClick = onTv)
            TvPill("Add a station", false, icon = Icons.Rounded.Add) { adding = true }
            TvPill("Search", false, icon = Icons.Rounded.Search) { searching = true }
            Box(Modifier.padding(horizontal = u(3f)).width(1.dp).height(u(14f)).background(Edge2))
            LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(end = TvInsets.Gutter), horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically) {
                if (looking) item(key = "query") { TvPill("“$query”", true, icon = Icons.Rounded.Close, focus = chip) { query = "" } }
                item(key = "f:country") { TvPill(if (place != null) placeName else "Country", place != null, icon = Icons.Rounded.KeyboardArrowDown) { picking = RadioFilter.Country } }
                item(key = "f:language") { TvPill(if (language != null) languageName else "Language", language != null, icon = Icons.Rounded.KeyboardArrowDown) { picking = RadioFilter.Language } }
                if (looking) return@LazyRow
                item(key = "f:genre") { TvPill(if (topic.tag != null) topic.label else "Genre", topic.tag != null, icon = Icons.Rounded.KeyboardArrowDown) { picking = RadioFilter.Genre } }
                item(key = MINE) { TvPill("Your stations", shelf == MINE, mine.size.takeIf { it > 0 }, Icons.Rounded.Star, chip.takeIf { shelf == MINE }) { shelf = MINE } }
                if (playlist.isNotEmpty()) item(key = LIST) { TvPill("From your playlist", shelf == LIST, playlist.size, focus = chip.takeIf { shelf == LIST }) { shelf = LIST } }
                items(topics.filter { place == null || it.country == null }, key = { it.key }) { t -> TvPill(t.label, shelf == t.key, focus = chip.takeIf { shelf == t.key }) { shelf = t.key } }
            }
        }
        Spacer(Modifier.height(u(6f)))
        Row(Modifier.weight(1f).fillMaxWidth()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            when {
                error != null -> Note(error, "Check your connection. The stations you keep are still here.", "Try again", false) { attempt++ }
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(u(22f)), color = HarborColors.Ink, strokeWidth = u(2f)) }
                list.isEmpty() && looking -> Note("No stations match", "Try a different name.", "Search", false) { searching = true }
                list.isEmpty() -> Note("No stations yet", "Hold OK on a station to keep it here, or add one by its address.", "Find stations", false) { shelf = topics.first().key }
                else -> {
                    val state = rememberLazyGridState()
                    var shown by remember { mutableStateOf("$shelf|$query") }
                    LaunchedEffect(shelf, query) { if (shown != "$shelf|$query") { shown = "$shelf|$query"; state.scrollToItem(0) } }
                    LaunchedEffect(list.size) {
                        if (grownAt !in 1 until list.size) return@LaunchedEffect
                        state.scrollToItem((grownAt / columns - 1).coerceAtLeast(0) * columns)
                        repeat(10) { withFrame(); if (runCatching { grown.requestFocus() }.isSuccess) { grownAt = -1; return@LaunchedEffect } }
                    }
                    // A column more or less moves every tile: the highlighted one stays in sight.
                    var laid by remember { mutableIntStateOf(columns) }
                    LaunchedEffect(columns, backTo) {
                        if (laid == columns && backTo < 0) return@LaunchedEffect
                        laid = columns
                        withFrame()
                        val seen = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at[0] }
                        if (seen == null || seen.offset.y < 0 || seen.offset.y + seen.size.height > state.layoutInfo.viewportEndOffset) state.scrollToItem((at[0] / columns - 1).coerceAtLeast(0) * columns)
                        if (backTo < 0) return@LaunchedEffect
                        repeat(10) { withFrame(); if (runCatching { grown.requestFocus() }.isSuccess) { backTo = -1; return@LaunchedEffect } }
                        backTo = -1
                        runCatching { chip.requestFocus() }
                    }
                    LazyVerticalGrid(
                        GridCells.Fixed(columns), Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = TvInsets.Gutter, end = if (now != null) u(9f) else TvInsets.Gutter, top = u(4f), bottom = u(24f)),
                        horizontalArrangement = Arrangement.spacedBy(u(9f)), verticalArrangement = Arrangement.spacedBy(u(9f)),
                    ) {
                        itemsIndexed(list, key = { _, s -> s.id }) { i, s ->
                            StationTile(s, now?.takeIf { it.station.id == s.id },
                                // The end of a row leads to the buttons of what's on.
                                (if (i == 0) Modifier.focusRequester(first) else Modifier).then(if (i == grownAt || i == backTo) Modifier.focusRequester(grown) else Modifier)
                                    .onFocusChanged { if (it.isFocused) at[0] = i }.focusProperties { if (now != null && (i % columns == columns - 1 || i == list.lastIndex)) end = bar },
                                mine.any { it.id == s.id }) { RadioPlayer.play(context, s, list) }
                        }
                        if (found.more && (looking || shelf != MINE && shelf != LIST)) item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(top = u(4f)), contentAlignment = Alignment.Center) { TvPill("Show more", false, icon = Icons.Rounded.KeyboardArrowDown) { if (found.pages == pages) { grownAt = list.size; pages++ } } }
                        }
                    }
                }
            }
        }
        now?.let {
            NowPanel(it, mine, bar) {
                RadioPlayer.stop(context)
                if (list.isNullOrEmpty()) scope.launch { withFrame(); runCatching { chip.requestFocus() } } else backTo = at[0].coerceIn(0, list.lastIndex)
            }
        }
        }
    }
    // Clearing a search takes away what was highlighted.
    var searched by remember { mutableStateOf(looking) }
    LaunchedEffect(looking) {
        if (searched && !looking) { withFrame(); runCatching { chip.requestFocus() } }
        searched = looking
    }
    // The page opens on its stations once they're there, or on its chips.
    LaunchedEffect(Unit) {
        repeat(40) {
            withFrame()
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            if (it == 10) runCatching { chip.requestFocus() }
            delay(50)
        }
    }
}

@Composable
private fun StationTile(s: RadioStation, on: RadioNow?, modifier: Modifier, kept: Boolean, onClick: () -> Unit) {
    // Holding OK keeps the station or lets it go; that press then doesn't play it.
    val hold = remember { BooleanArray(1) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(8f))
    Column(
        modifier.fillMaxWidth().height(u(96f)).clip(shape).background(if (on != null) androidx.compose.ui.graphics.lerp(HarborColors.ElevatedSolid, HarborColors.RaisedSolid, 0.4f) else Panel).border(if (focused) u(1.5f) else 1.dp, if (focused) FocusStroke else Edge2, shape)
            .onPreviewKeyEvent { e ->
                val key = e.nativeKeyEvent
                if (key.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && key.keyCode != KeyEvent.KEYCODE_ENTER) return@onPreviewKeyEvent false
                when {
                    key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0 -> { hold[0] = false; false }
                    key.action == KeyEvent.ACTION_DOWN -> { if (!hold[0] && (key.isLongPress || key.eventTime - key.downTime >= 450)) { hold[0] = true; Radio.toggle(s) }; true }
                    else -> hold[0].also { if (it) hold[0] = false }
                }
            }
            .clickable(source, null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().height(u(58f)).background(HarborColors.Tint.copy(alpha = 0.078f)), contentAlignment = Alignment.Center) {
            StationLogo(s, Modifier.fillMaxSize().padding(horizontal = u(20f), vertical = u(8f)), u(18f))
            if (on != null) Box(Modifier.size(u(26f)).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.lerp(HarborColors.Rail, HarborColors.Canvas, 0.5f).copy(alpha = 0.851f)), contentAlignment = Alignment.Center) { Glyph(on, HarborColors.Ink, 15f) }
            if (kept) Icon(Icons.Rounded.Star, I18n.tr("In your stations"), tint = HarborColors.Accent, modifier = Modifier.align(Alignment.TopEnd).padding(u(5f)).size(u(11f)))
        }
        Column(Modifier.padding(horizontal = u(8f), vertical = u(6f)), verticalArrangement = Arrangement.spacedBy(u(1.5f))) {
            NameText(s.name, color = HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (on?.failed == true) "Isn't responding" else s.about ?: "Radio", color = if (on?.failed == true) LiveRed else HarborColors.InkSubtle,
                fontSize = s(7.5f), lineHeight = s(9.5f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Glyph(on: RadioNow, tint: Color, size: Float) {
    if (on.loading) CircularProgressIndicator(Modifier.size(u(size - 2)), color = tint, strokeWidth = u(1.5f))
    else Icon(if (on.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tint, modifier = Modifier.size(u(size)))
}

/** The station that's on, beside the stations, so its buttons are one step to the right from any of them. */
@Composable
private fun NowPanel(now: RadioNow, mine: List<RadioStation>, focus: FocusRequester, onStop: () -> Unit) {
    val st = now.station
    val kept = mine.any { it.id == st.id }
    val shape = RoundedCornerShape(u(8f))
    Column(
        Modifier.padding(end = TvInsets.Gutter, top = u(4f), bottom = TvInsets.SafeY).width(u(PANEL)).fillMaxHeight().clip(shape).background(Panel).border(1.dp, Edge2, shape).padding(u(10f)),
        verticalArrangement = Arrangement.spacedBy(u(6f)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(u(6f))).background(HarborColors.Tint.copy(alpha = 0.078f)), contentAlignment = Alignment.Center) {
            NowArt(now, u(24f), u(34f))
            if (now.loading) Box(Modifier.size(u(30f)).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.lerp(HarborColors.Rail, HarborColors.Canvas, 0.5f).copy(alpha = 0.851f)), contentAlignment = Alignment.Center) { Glyph(now, HarborColors.Ink, 17f) }
        }
        NameText(st.name, color = HarborColors.Ink, fontSize = s(11f), lineHeight = s(13.5f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = u(2f)))
        Text(
            if (now.failed) "Isn't responding" else now.song ?: st.about ?: "Radio", color = if (now.failed) LiveRed else HarborColors.InkMuted,
            fontSize = s(8.5f), lineHeight = s(11f), maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        TvPill(if (now.failed) "Try again" else if (now.playing || now.loading) "Pause" else "Play", false, icon = if (now.playing || now.loading) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, focus = focus, onClick = RadioPlayer::toggle)
        TvPill(if (kept) "In your stations" else "Add to your stations", kept, icon = if (kept) Icons.Rounded.Star else Icons.Rounded.StarBorder) { Radio.toggle(st) }
        TvPill("Stop", false, icon = Icons.Rounded.Close, onClick = onStop)
    }
}

/** Every country, language or genre with stations, the biggest first. */
@Composable
private fun TvRadioFilter(filter: RadioFilter, chosen: String?, top: Dp, onClose: () -> Unit, onPick: (RadioChoice?) -> Unit) {
    BackHandler(onBack = onClose)
    var attempt by remember { mutableIntStateOf(0) }
    val loaded by rememberRadioChoices(filter, attempt)
    val (all, error) = loaded
    val focus = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(top = top)) {
        Text(filter.label, color = HarborColors.Ink, fontSize = s(20f), lineHeight = s(24f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = TvInsets.Gutter, bottom = u(8f)))
        when {
            error != null -> Note(error, "Check your connection. The stations you keep are still here.", "Try again", true) { attempt++ }
            all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(u(22f)), color = HarborColors.Ink, strokeWidth = u(2f)) }
            else -> {
                val at = all.indexOfFirst { it.value == chosen } + 1
                LazyVerticalGrid(
                    GridCells.Fixed(4), Modifier.fillMaxSize(), rememberLazyGridState(initialFirstVisibleItemIndex = at / 4 * 4),
                    contentPadding = PaddingValues(start = TvInsets.Gutter, end = TvInsets.Gutter, top = u(4f), bottom = u(24f)),
                    horizontalArrangement = Arrangement.spacedBy(u(7f)), verticalArrangement = Arrangement.spacedBy(u(7f)),
                ) {
                    item(key = "any") { ChoiceTile("Any", null, at == 0, if (at == 0) Modifier.focusRequester(focus) else Modifier) { onPick(null) } }
                    itemsIndexed(all, key = { _, c -> c.value }) { i, c -> ChoiceTile(c.label, c.count, i + 1 == at, if (i + 1 == at) Modifier.focusRequester(focus) else Modifier, c.value.takeIf { filter == RadioFilter.Country }) { onPick(c) } }
                }
                LaunchedEffect(all) { repeat(20) { withFrame(); if (runCatching { focus.requestFocus() }.isSuccess) return@LaunchedEffect } }
            }
        }
    }
}

@Composable
private fun ChoiceTile(label: String, count: Int?, on: Boolean, modifier: Modifier, flag: String? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(7f))
    Row(
        modifier.fillMaxWidth().height(u(30f)).clip(shape).background(if (on) androidx.compose.ui.graphics.lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.16f) else Panel).border(if (focused) u(1.5f) else 1.dp, if (focused) FocusStroke else Edge2, shape)
            .clickable(source, null, onClick = onClick).padding(horizontal = u(9f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f)),
    ) {
        flag?.let { app.harbor.android.ui.live.CountryFlag(it, Modifier.size(u(16f), u(11f))) }
        Text(label, color = HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        count?.let { Text("$it", color = HarborColors.InkSubtle, fontSize = s(7.5f)) }
    }
}

/** A station's address and name, typed on Big Picture's keyboard. */
@Composable
private fun TvAddStation(top: Dp, onDone: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var typing by remember { mutableIntStateOf(-1) }
    var last by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (typing >= 0) {
        BackHandler { typing = -1 }
        if (typing == 0) TvTyping("Station address", address, "https://…/stream.mp3", top, address = true, done = "Done", onChange = { address = it; error = null }) { typing = -1 }
        else TvTyping("Name", name, "My station", top, address = true, done = "Done", onChange = { name = it }) { typing = -1 }
        return
    }
    BackHandler { onDone(false) }
    val back = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(top = top).padding(horizontal = TvInsets.Gutter), verticalArrangement = Arrangement.spacedBy(u(9f))) {
        Text("Add a station", color = HarborColors.Ink, fontSize = s(20f), lineHeight = s(24f), fontWeight = FontWeight.SemiBold)
        Text("A stream address, or an .m3u or .pls list to add every station in it.", color = HarborColors.InkSubtle, fontSize = s(10.5f), lineHeight = s(14f))
        TvFieldRow("Station address", address, "https://…/stream.mp3", if (last == 0) Modifier.focusRequester(back) else Modifier) { last = 0; typing = 0 }
        TvFieldRow("Name", name, "Optional", if (last == 1) Modifier.focusRequester(back) else Modifier) { last = 1; typing = 1 }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(10f))) {
            val ok = Radio.validAddress(address)
            TvPill("Add station", ok) {
                if (ok && !busy) {
                    busy = true
                    scope.launch {
                        error = saveStation(null, name, address, "")
                        busy = false
                        if (error == null) onDone(true)
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(u(12f)), color = HarborColors.InkMuted, strokeWidth = u(1.5f))
            Text(error ?: "Press OK on a field to type.", color = if (error != null) LiveRed else HarborColors.InkSubtle, fontSize = s(8.5f))
        }
    }
    LaunchedEffect(Unit) { withFrame(); runCatching { back.requestFocus() } }
}
