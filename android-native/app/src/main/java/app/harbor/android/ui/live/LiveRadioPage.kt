package app.harbor.android.ui.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.iptv.LiveLineup
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.radio.Radio
import app.harbor.android.data.radio.RadioDirectory
import app.harbor.android.data.radio.RadioStation
import app.harbor.android.data.radio.RadioTopic
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.player.RadioNow
import app.harbor.android.player.RadioPlayer
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A shelf of the directory or a search in it: loading while both are null. */
internal class RadioFound(val stations: List<RadioStation>? = null, val error: String? = null)

@Composable
internal fun rememberRadioFound(topic: RadioTopic, query: String, attempt: Int): State<RadioFound> =
    produceState(RadioFound(RadioDirectory.ready(topic, query)), topic, query.trim(), attempt) {
        value = RadioFound(RadioDirectory.ready(topic, query))
        if (value.stations != null) return@produceState
        // A letter at a time: only the last one is asked for.
        if (query.isNotBlank()) delay(450)
        value = try {
            RadioFound(RadioDirectory.find(topic, query))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RadioFound(error = e.message)
        }
    }

@Composable
internal fun rememberPlaylistStations(lineup: LiveLineup): State<List<RadioStation>> =
    produceState(emptyList(), lineup) { value = withContext(Dispatchers.Default) { Radio.inPlaylist(lineup.channels) } }

/** Live TV's radio: the stations you keep, the ones in your playlist, and a directory to find more in. */
@Composable
internal fun RadioPage(lineup: LiveLineup, query: String, wide: Boolean) {
    val context = LocalContext.current
    val mine by Radio.mine.collectAsState()
    val on by RadioPlayer.now.collectAsState()
    val playlist by rememberPlaylistStations(lineup)
    val topics = remember { RadioDirectory.topics(LiveTv.region) }
    var topicKey by rememberSaveable { mutableStateOf(topics.first().key) }
    val topic = topics.firstOrNull { it.key == topicKey } ?: topics.first()
    var attempt by remember { mutableIntStateOf(0) }
    val found by rememberRadioFound(topic, query, attempt)
    var editing by remember { mutableStateOf<RadioStation?>(null) }
    var allMine by rememberSaveable { mutableStateOf(false) }
    var allTheirs by rememberSaveable { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val text = query.trim()
    fun List<RadioStation>.matching() = if (text.isEmpty()) this else filter { it.name.contains(text, ignoreCase = true) }
    val kept = remember(mine, text) { mine.matching() }
    val theirs = remember(playlist, text) { playlist.matching().take(200) }
    val saved = remember(mine) { mine.mapTo(HashSet()) { it.id } }
    val state = rememberLazyGridState()
    LaunchedEffect(text) { if (text.isNotEmpty()) state.scrollToItem(0) }

    fun LazyGridScope.stations(key: String, list: List<RadioStation>) = items(list, key = { "$key:${it.id}" }, contentType = { "station" }) { s ->
        StationCard(s, on?.takeIf { it.station.id == s.id }, s.id in saved, onEdit = if (key == "mine") ({ editing = s }) else null) { RadioPlayer.play(context, s, list) }
    }
    fun LazyGridScope.heading(key: String, title: String) = item(key = key, span = { GridItemSpan(maxLineSpan) }) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
    }

    // A list can hold hundreds: the directory below stays in reach.
    val few = if (wide) 10 else 6
    fun LazyGridScope.section(key: String, title: String, count: Int, all: Boolean, onAll: () -> Unit, onClear: (() -> Unit)? = null) = item(key = key, span = { GridItemSpan(maxLineSpan) }) {
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (onClear != null) Text("Remove all", color = LiveRed, fontSize = 13.5.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = onClear).padding(horizontal = 12.dp, vertical = 6.dp))
            if (count > few && text.isEmpty()) Text(
                if (all) I18n.tr("Show less") else I18n.tr("Show all") + " ($count)", color = HarborColors.InkMuted, fontSize = 13.5.sp,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onAll).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }

    val side = if (wide) 24.dp else 16.dp
    LazyVerticalGrid(
        GridCells.Adaptive(if (wide) 200.dp else 150.dp), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (kept.isNotEmpty()) {
            section("h:mine", "Your stations", kept.size, allMine, { allMine = !allMine }, if (allMine && text.isEmpty()) ({ clearing = true }) else null)
            stations("mine", if (allMine || text.isNotEmpty()) kept else kept.take(few))
        } else if (text.isEmpty()) item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "Press the star on a station to keep it here, or add one by its address.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(16.dp),
            )
        }
        if (theirs.isNotEmpty()) {
            section("h:list", "From your playlist", theirs.size, allTheirs, { allTheirs = !allTheirs })
            stations("list", if (allTheirs || text.isNotEmpty()) theirs else theirs.take(few))
        }
        heading("h:find", if (text.isEmpty()) "Find stations" else "More stations")
        if (text.isEmpty()) item(key = "topics", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(topics, key = { it.key }) { t -> Chip(t.label, t.key == topic.key, null) { topicKey = t.key } } }
        }
        val list = found.stations
        when {
            found.error != null -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth()) { EmptyNote(found.error.orEmpty(), "Check your connection. The stations you keep are still here.", "Try again") { attempt++ } }
            }
            list == null -> item(key = "wait", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), color = HarborColors.InkMuted, strokeWidth = 2.5.dp) }
            }
            list.isEmpty() -> item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                Text("No stations match", color = HarborColors.InkSubtle, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp))
            }
            else -> stations("find", list)
        }
    }
    editing?.let { s -> StationSheet(s) { editing = null } }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false }, containerColor = HarborColors.Elevated,
        title = { Text("Remove all your stations?", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = { Text("The ones in your playlist and the directory stay.", color = HarborColors.InkMuted, fontSize = 14.sp) },
        confirmButton = { FormButton("Remove all", true, true) { Radio.removeAll(saved); allMine = false; clearing = false } },
        dismissButton = { FormButton("Cancel", false, true) { clearing = false } },
    )
}

@Composable
internal fun StationLogo(station: RadioStation, modifier: Modifier, icon: androidx.compose.ui.unit.Dp = 26.dp) = ChannelLogo(station.logo, modifier, icon, fallback = Icons.Outlined.Radio)

/** A station as a channel's card looks, without a guide. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StationCard(s: RadioStation, on: RadioNow?, saved: Boolean, onEdit: (() -> Unit)?, onPlay: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box {
        Column(
            Modifier.fillMaxWidth().height(156.dp).clip(shape).background(HarborColors.Elevated).border(1.dp, if (on != null) HarborColors.Ink.copy(alpha = 0.7f) else HarborColors.EdgeSoft, shape)
                .combinedClickable(onLongClick = { menu = true }, onClick = onPlay),
        ) {
            Box(Modifier.fillMaxWidth().height(92.dp).background(HarborColors.Surface.copy(alpha = 0.7f))) {
                StationLogo(s, Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 14.dp))
                if (on != null) Box(Modifier.align(Alignment.Center).size(42.dp).clip(CircleShape).background(HarborColors.Canvas.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) { PlayGlyph(on, 24) }
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { StarButton(saved, plate = true, size = 30.dp, icon = 17.dp) { Radio.toggle(s) } }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.name, color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (on?.failed == true) "Isn't responding" else on?.song ?: s.about ?: "Radio", color = if (on?.failed == true) LiveRed else HarborColors.InkSubtle,
                    fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) {
            MenuRow(if (on?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (on?.playing == true) "Pause" else "Play") { menu = false; onPlay() }
            if (onEdit != null) {
                MenuRow(Icons.Rounded.Edit, "Edit") { menu = false; onEdit() }
                MenuRow(Icons.Rounded.Delete, "Remove", LiveRed) { menu = false; Radio.remove(s.id) }
            } else MenuRow(if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (saved) "Remove from your stations" else "Add to your stations") { menu = false; Radio.toggle(s) }
        }
    }
}

@Composable
private fun PlayGlyph(on: RadioNow, size: Int) {
    if (on.loading) CircularProgressIndicator(Modifier.size((size - 4).dp), color = HarborColors.Ink, strokeWidth = 2.5.dp)
    else Icon(if (on.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, I18n.tr(if (on.playing) "Pause" else "Play"), tint = HarborColors.Ink, modifier = Modifier.size(size.dp))
}

/** The station that's on, over the foot of Live TV. */
@Composable
internal fun RadioBar(now: RadioNow, modifier: Modifier) {
    val context = LocalContext.current
    val mine by Radio.mine.collectAsState()
    val s = now.station
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().height(RadioBarHeight).clip(shape).background(HarborColors.Raised).border(1.dp, HarborColors.EdgeSoft, shape).clickable(onClick = RadioPlayer::toggle).padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(HarborColors.Canvas.copy(alpha = 0.6f))) { StationLogo(s, Modifier.fillMaxSize().padding(4.dp), 20.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.name, color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (now.failed) "Isn't responding" else now.song ?: s.about ?: "Radio", color = if (now.failed) LiveRed else HarborColors.InkMuted,
                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        StarButton(mine.any { it.id == s.id }, size = 42.dp, icon = 20.dp) { Radio.toggle(s) }
        Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = RadioPlayer::toggle), contentAlignment = Alignment.Center) { PlayGlyph(now, 26) }
        Box(Modifier.size(42.dp).clip(CircleShape).clickable { RadioPlayer.stop(context) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, I18n.tr("Stop the radio"), tint = HarborColors.InkMuted, modifier = Modifier.size(20.dp))
        }
    }
}

internal val RadioBarHeight = 60.dp

/** Takes the playlist button's place while the radio is open. */
@Composable
internal fun AddStationButton(modifier: Modifier) {
    var adding by remember { mutableStateOf(false) }
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).clickable { adding = true }.padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.Add, null, tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
        Text("Add a station", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
    if (adding) StationSheet(null) { adding = false }
}

/** Adds a station, or a whole list of them, by address; or changes one you keep. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StationSheet(editing: RadioStation?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(editing?.name.orEmpty()) }
    var address by remember { mutableStateOf(editing?.url.orEmpty()) }
    var logo by remember { mutableStateOf(editing?.logo.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val uri = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(if (editing != null) "Edit station" else "Add a station", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Field("Station address", null, address, "https://example.com/stream.mp3", uri) { address = it; error = null }
            Field("Display name", "Optional", name, I18n.tr("My station")) { name = it }
            Field("Logo address", "Optional", logo, "https://example.com/logo.png", uri) { logo = it }
            Text(
                error ?: "A stream address, or an .m3u or .pls list to add every station in it.", color = if (error != null) LiveRed else HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 18.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FormButton("Cancel", false, true, onClose)
                FormButton(if (editing != null) "Save" else "Add", true, Radio.validAddress(address) && !busy) {
                    busy = true
                    scope.launch {
                        error = saveStation(editing, name, address, logo)
                        busy = false
                        if (error == null) onClose()
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = HarborColors.InkMuted, strokeWidth = 2.dp)
            }
        }
    }
}

/** Saves what the form holds; says what's wrong when it can't. */
internal suspend fun saveStation(editing: RadioStation?, name: String, address: String, logo: String): String? = try {
    if (editing != null && address.trim() == editing.url) Radio.replace(editing.id, editing.copy(name = name.trim().ifEmpty { editing.name }, logo = logo.trim().ifEmpty { null }))
    else {
        val read = Radio.read(name, address, logo)
        if (editing != null) Radio.replace(editing.id, read.first()) else Radio.addAll(read)
    }
    null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    e.message ?: "Couldn't reach this address"
}
