package app.harbor.android.ui.tv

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.iptv.GroupPrefs
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveHome
import app.harbor.android.data.iptv.LiveLineup
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.PlaylistForm
import app.harbor.android.data.iptv.PlaylistKind
import app.harbor.android.data.iptv.PlaylistSource
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.data.radio.Radio
import app.harbor.android.player.LivePlayerActivity
import app.harbor.android.player.RadioPlayer
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.live.LiveKind
import app.harbor.android.ui.live.LiveRed
import app.harbor.android.ui.live.OpenActiveSource
import app.harbor.android.ui.live.complete
import app.harbor.android.ui.live.count
import app.harbor.android.ui.live.rememberLiveNow
import app.harbor.android.ui.live.removeSource
import app.harbor.android.ui.live.saveSource
import app.harbor.android.ui.live.trf
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Big Picture's Live TV (bp-live.tsx): your playlist and its categories along the top, the guide under them. */
@Composable
fun TvLive() = withUnit {
    val context = LocalContext.current
    val activeId by LiveTv.store.activeId.collectAsState()
    val prefs = remember { context.getSharedPreferences("live-page", android.content.Context.MODE_PRIVATE) }
    var radio by rememberSaveable { mutableStateOf(prefs.getBoolean("radio", false)) }
    val show = { on: Boolean -> radio = on; prefs.edit().putBoolean("radio", on).apply() }
    // The guide's preview keeps the screensaver away; the radio doesn't need the screen.
    androidx.compose.runtime.DisposableEffect(radio) { TvScreensaver.live = !radio; onDispose { TvScreensaver.live = false } }
    Box(Modifier.fillMaxSize()) {
        TvWash(null)
        if (radio) TvRadioPage(tvPageTop()) { show(false) }
        else TvLivePage(current = null, top = tvPageTop(), onRadio = { show(true) }) { ch ->
            if (Radio.isRadio(ch)) RadioPlayer.play(context, Radio.station(ch), listOf(Radio.station(ch))).also { show(true) } else LivePlayerActivity.play(context, activeId ?: "", ch)
        }
    }
}

private const val ALL = "all"
private const val FAV = "fav"

/** One chip over the guide: a category, or channels of a kind. */
private class Filter(val key: String, val title: String, val flag: String?, val channels: List<IptvChannel>)

/** The page itself; the player shows it too, over the picture, with [current] the channel that's on. */
@Composable
internal fun TvLivePage(current: String?, top: Dp, onRadio: (() -> Unit)? = null, onTune: (IptvChannel) -> Unit) {
    val store = LiveTv.store
    val ready by store.ready.collectAsState()
    val sources by store.sources.collectAsState()
    val activeId by store.activeId.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    if (!ready) return
    val playable = sources.any { it.kind != PlaylistKind.Epg }
    if (!playable || adding) {
        BackHandler(playable) { adding = false }
        TvLiveSetup(top, onRadio) { adding = false }
        return
    }
    OpenActiveSource()
    val source = sources.firstOrNull { it.id == activeId }
    val lineup by LiveTv.lineup.collectAsState()
    val status by LiveTv.status.collectAsState()
    val guide by LiveTv.guide.collectAsState()
    val favorites by store.favorites.collectAsState()
    val now = rememberLiveNow()
    var filter by rememberSaveable(activeId) { mutableStateOf(ALL) }
    val filters = rememberFilters(lineup)
    val mine = if (filter == FAV) favorites else null
    val channels by produceState<List<IptvChannel>?>(null, lineup, filter, filters, mine) {
        value = withContext(Dispatchers.Default) {
            when (filter) {
                FAV -> LiveTv.favoriteChannels(lineup, store.favorites.value)
                ALL -> allChannels(lineup)
                else -> filters.firstOrNull { it.key == filter }?.channels ?: if (filters.isEmpty()) return@withContext null else allChannels(lineup)
            }
        }
    }
    val grid = remember { FocusRequester() }
    val chip = remember { FocusRequester() }
    val button = remember { FocusRequester() }
    val chips = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun toChips() {
        val at = listOf(FAV, ALL).plus(filters.map { it.key }).indexOf(filter).coerceAtLeast(0)
        scope.launch {
            if (chips.layoutInfo.visibleItemsInfo.none { it.index == at }) chips.scrollToItem(at)
            withFrame()
            if (runCatching { chip.requestFocus() }.isFailure) runCatching { button.requestFocus() }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = top)) {
        Row(Modifier.fillMaxWidth().height(u(32f)), verticalAlignment = Alignment.CenterVertically) {
            SourceChip(source?.name.orEmpty(), lineup.channels.size, button, Modifier.padding(start = TvInsets.Gutter, end = u(if (onRadio != null) 5f else 10f))) { picking = true }
            onRadio?.let { Box(Modifier.padding(end = u(10f))) { TvPill("Radio", false, icon = Icons.Outlined.Radio, onClick = it) } }
            LazyRow(
                Modifier.weight(1f).focusProperties { down = grid }, chips,
                contentPadding = PaddingValues(end = TvInsets.Gutter), horizontalArrangement = Arrangement.spacedBy(u(5f)), verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = FAV) {
                    val n = remember(favorites, lineup) { LiveTv.favoriteChannels(lineup, favorites).size }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TvPill("Favorites", filter == FAV, n.takeIf { it > 0 }, Icons.Rounded.Star, chip.takeIf { filter == FAV }) { filter = FAV }
                        Box(Modifier.padding(start = u(5f)).width(1.dp).height(u(14f)).background(Edge2))
                    }
                }
                item(key = ALL) { TvPill("All", filter == ALL, lineup.channels.size.takeIf { it > 0 }, focus = chip.takeIf { filter == ALL }) { filter = ALL } }
                items(filters, key = { it.key }) { f ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(4f))) {
                        f.flag?.let { IptvLogic.flagUrl(it) }?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(u(13f), u(9f)).clip(RoundedCornerShape(u(1.5f)))) }
                        TvPill(f.title, filter == f.key, f.channels.size, focus = chip.takeIf { filter == f.key }) { filter = f.key }
                    }
                }
            }
        }
        Spacer(Modifier.height(u(6f)))
        val shown = channels
        val error = status.error
        var landed by remember(activeId) { mutableStateOf(false) }
        when {
            lineup.channels.isEmpty() && error != null -> Note("Couldn't load this playlist", error, "Try again", true) { source?.let { LiveTv.open(it, force = true) } }
            lineup.channels.isEmpty() && (status.loading || lineup.sourceId != activeId) || shown == null ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(u(22f)), color = HarborColors.Ink, strokeWidth = u(2f)) }
            lineup.channels.isEmpty() -> Note("No channels here", "This playlist came back without any live channels.", "Add a playlist", true) { adding = true }
            shown.isEmpty() -> Note("No favorites yet", "Press the star on any channel to keep it at the top of the guide.", "Show all channels", false) { filter = ALL }
            else -> {
                TvGuide(shown, guide, now, "$activeId|$filter", current, grid, Modifier.weight(1f), ::toChips, onTune)
                LaunchedEffect(Unit) { if (!landed) { withFrame(); runCatching { grid.requestFocus() }; landed = true } }
            }
        }
    }
    if (picking) SourcesDialog(sources, activeId, onClose = { picking = false }, onAdd = { picking = false; adding = true })
}

internal suspend fun withFrame() = androidx.compose.runtime.withFrameNanos { }

/** bp-guide-order.ts: your favourites, your pins, what you watch most, the big networks, then the rest. */
private fun allChannels(lineup: LiveLineup): List<IptvChannel> {
    val store = LiveTv.store
    val watched = store.stats.value.values.filter { it.sourceId == lineup.sourceId && it.count >= IptvLogic.MOST_WATCHED_MIN }.sortedByDescending { it.count }
    val first = LiveTv.favoriteChannels(lineup, store.favorites.value) + store.pins.value.mapNotNull { lineup.byId[it] } + watched.mapNotNull { lineup.byId[it.id] }
    return (first + IptvLogic.promoteTopNetworks(lineup.channels, LiveTv.region)).distinctBy { it.id }
}

@Composable
private fun rememberFilters(lineup: LiveLineup): List<Filter> {
    val prefs by LiveTv.store.groupPrefs.collectAsState()
    val countries by LiveTv.store.countryPrefs.collectAsState()
    val filters by produceState(emptyList<Filter>(), lineup, prefs[lineup.sourceId], countries[lineup.sourceId]) {
        value = withContext(Dispatchers.Default) {
            val index = LiveHome.index(lineup)
            val chosen = countries[lineup.sourceId].orEmpty()
            val (pinned, categories) = LiveHome.rails(index, lineup.sourceId, emptyList(), emptyList(), prefs[lineup.sourceId] ?: GroupPrefs(), chosen)
            (pinned + categories).take(28).map { rail ->
                val group = rail.group
                val all = when {
                    group == null -> index.themes[rail.key.removePrefix("theme:")] ?: rail.channels
                    rail.key.startsWith("co:") -> index.byCountry[rail.key.split(':')[1]].orEmpty().filter { (it.group ?: IptvLogic.UNCATEGORIZED) == group }
                    else -> index.byGroup[group].orEmpty()
                }
                Filter(rail.key, rail.title, rail.flag, all)
            }
        }
    }
    return filters
}

private fun initials(name: String): String {
    val words = name.split(Regex("[\\s_\\-.]+")).filter { it.isNotEmpty() }
    return (if (words.size >= 2) "${words[0].first()}${words[1].first()}" else name.take(2)).uppercase()
}

@Composable
private fun Plate(name: String, size: Float) {
    Box(Modifier.size(u(size)).clip(RoundedCornerShape(u(4f))).background(androidx.compose.ui.graphics.lerp(HarborColors.Raised, HarborColors.InkSubtle, 0.16f)), contentAlignment = Alignment.Center) {
        Text(initials(name), color = HarborColors.Ink, fontSize = s(size * 0.4f), fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** bp-live-source-button.tsx */
@Composable
private fun SourceChip(name: String, channels: Int, focus: FocusRequester, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(7f))
    Row(
        modifier.height(u(30f)).focusRequester(focus).clip(shape).background(if (focused) HarborColors.Ink else Panel).border(1.dp, if (focused) Color.Transparent else Edge2, shape)
            .clickable(source, null, onClick = onClick).padding(start = u(5f), end = u(7f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(7f)),
    ) {
        Plate(name, 21f)
        Column(Modifier.widthIn(max = u(110f))) {
            NameText(name, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(9f), lineHeight = s(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (channels > 0) trf("{n} channels", "n" to count(channels)) else "Live TV source",
                color = if (focused) HarborColors.Canvas.copy(alpha = 0.65f) else HarborColors.InkSubtle, fontSize = s(7f), lineHeight = s(9f), maxLines = 1,
            )
        }
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = if (focused) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(u(11f)))
    }
}

@Composable
internal fun Note(title: String, body: String, action: String, grab: Boolean, onAction: () -> Unit) {
    val focus = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = TvInsets.Gutter).padding(bottom = u(50f)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(u(6f), Alignment.CenterVertically),
    ) {
        Text(title, color = HarborColors.Ink, fontSize = s(17f), fontWeight = FontWeight.SemiBold)
        Text(body, color = HarborColors.InkMuted, fontSize = s(10f), lineHeight = s(14f), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = u(420f)).padding(bottom = u(8f)))
        TvPill(action, true, focus = focus, onClick = onAction)
    }
    LaunchedEffect(Unit) { if (grab) runCatching { focus.requestFocus() } }
}

/** bp-live-sources.tsx: the playlists you have, and adding one. */
@Composable
private fun SourcesDialog(sources: List<PlaylistSource>, activeId: String?, onClose: () -> Unit, onAdd: () -> Unit) {
    var removing by remember { mutableStateOf<PlaylistSource?>(null) }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(u(360f)).clip(RoundedCornerShape(u(12f))).background(Panel).border(1.dp, Edge2, RoundedCornerShape(u(12f))).padding(u(16f)), verticalArrangement = Arrangement.spacedBy(u(6f))) {
            val gone = removing
            if (gone != null) {
                BackHandler { removing = null }
                Text(trf("Remove playlist \"{name}\"?", "name" to gone.name), color = HarborColors.Ink, fontSize = s(13f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = u(6f)))
                val keep = remember { FocusRequester() }
                Row(horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                    TvPill("Cancel", false, focus = keep) { removing = null }
                    TvPill("Remove", false, icon = Icons.Rounded.Delete) { removing = null; removeSource(gone); if (sources.size <= 1) onClose() }
                }
                LaunchedEffect(Unit) { runCatching { keep.requestFocus() } }
                return@Column
            }
            Text("Live TV sources", color = HarborColors.Ink, fontSize = s(14f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = u(4f)))
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(u(4f))) {
                itemsIndexed(sources, key = { _, s -> s.id }) { i, s ->
                    val on = s.id == activeId
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(5f))) {
                        val about = when (s.kind) { PlaylistKind.Xtream -> "Xtream"; PlaylistKind.Epg -> "EPG"; else -> "M3U" }
                        SheetRow(s.name, if (on && LiveTv.lineup.value.channels.isNotEmpty()) about + " · " + trf("{n} channels", "n" to count(LiveTv.lineup.value.channels.size)) else about, on,
                            Modifier.weight(1f).then(if (on || i == 0 && activeId == null) Modifier.focusRequester(first) else Modifier)) {
                            if (s.kind != PlaylistKind.Epg) { LiveTv.store.setActive(s.id); onClose() }
                        }
                        SmallButton(Icons.Rounded.Delete, "Delete") { removing = s }
                    }
                }
            }
            Row(Modifier.padding(top = u(4f)), horizontalArrangement = Arrangement.spacedBy(u(8f))) {
                TvPill("Add a source", false, icon = Icons.Rounded.Add, onClick = onAdd)
                TvPill("Refresh", false, icon = Icons.Rounded.Refresh) { LiveTv.reopen(); onClose() }
            }
            LaunchedEffect(Unit) { withFrame(); runCatching { first.requestFocus() } }
        }
    }
}

@Composable
private fun SheetRow(title: String, sub: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(u(7f))).background(if (focused) HarborColors.Ink else if (on) androidx.compose.ui.graphics.lerp(HarborColors.Elevated, HarborColors.Raised, 0.4f) else Color.Transparent)
            .clickable(source, null, onClick = onClick).padding(u(6f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(9f)),
    ) {
        Plate(title, 25f)
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(10f), lineHeight = s(13f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = if (focused) HarborColors.Canvas.copy(alpha = 0.65f) else HarborColors.InkSubtle, fontSize = s(8f), lineHeight = s(10f), maxLines = 1)
        }
        if (on) Icon(Icons.Rounded.Check, null, tint = if (focused) HarborColors.Canvas else HarborColors.Ink, modifier = Modifier.size(u(13f)))
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        Modifier.size(u(28f)).clip(RoundedCornerShape(u(7f))).background(if (focused) HarborColors.Ink else Color.Transparent).clickable(source, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, I18n.tr(label), tint = if (focused) HarborColors.Canvas else HarborColors.InkSubtle, modifier = Modifier.size(u(13f))) }
}

// ---------------- Setup ----------------

private class SetupField(val label: String, val example: String, val secret: Boolean, val get: (PlaylistForm) -> String, val set: (PlaylistForm, String) -> PlaylistForm)

private fun setupFields(kind: PlaylistKind): List<SetupField> {
    val name = SetupField("Name", "My provider", false, { it.name }, { f, v -> f.copy(name = v) })
    return when (kind) {
        PlaylistKind.M3u -> listOf(
            name,
            SetupField("Playlist address", "https://…/playlist.m3u", false, { it.url }, { f, v -> f.copy(url = v) }),
            SetupField("Guide address", "Optional", false, { it.epgUrl }, { f, v -> f.copy(epgUrl = v) }),
        )
        PlaylistKind.Xtream -> listOf(
            name,
            SetupField("Server", "http://example.com:8080", false, { it.server }, { f, v -> f.copy(server = v) }),
            SetupField("Username", "", false, { it.username }, { f, v -> f.copy(username = v) }),
            SetupField("Password", "", true, { it.password }, { f, v -> f.copy(password = v) }),
        )
        PlaylistKind.Epg -> listOf(name, SetupField("XMLTV address", "https://…/guide.xml", false, { it.epgUrl }, { f, v -> f.copy(epgUrl = v) }))
    }
}

private val setupKinds = listOf(
    Triple(LiveKind.M3u, "M3U link", "A direct .m3u or .m3u8 address from your provider"),
    Triple(LiveKind.Xtream, "Xtream Codes", "Sign in with a server, username and password"),
    Triple(LiveKind.Epg, "Guide data only", "An XMLTV address to add listings to channels you already have"),
)

/** What's been typed so far, until it's added: an address takes minutes with a remote, and a look at the radio shouldn't lose it. Never saved. */
private val setupDraft = mutableStateOf(PlaylistForm())

/** bp-live-setup.tsx, typed on Big Picture's own keyboard. */
@Composable
private fun TvLiveSetup(top: Dp, onRadio: (() -> Unit)?, onDone: () -> Unit) {
    var form by setupDraft
    var typing by remember { mutableStateOf<Int?>(null) }
    var last by remember { mutableStateOf(-1) }
    val fields = setupFields(form.kind)
    val field = typing?.let { fields.getOrNull(it) }
    if (field != null) {
        BackHandler { typing = null }
        TvTyping(field.label, field.get(form), field.example, top, address = true, done = "Done", onChange = { form = field.set(form, it) }) { typing = null }
        return
    }
    val back = remember { FocusRequester() }
    val add = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = top, bottom = u(24f)).padding(horizontal = TvInsets.Gutter), verticalArrangement = Arrangement.spacedBy(u(9f))) {
        Text("Set up Live TV", color = HarborColors.Ink, fontSize = s(20f), lineHeight = s(24f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
        Text("Harbor plays IPTV from your own provider. Add a playlist and the guide fills in.", color = HarborColors.InkSubtle, fontSize = s(10.5f), lineHeight = s(14f))
        Row(horizontalArrangement = Arrangement.spacedBy(u(9f))) {
            setupKinds.forEachIndexed { i, (kind, label, sub) ->
                val on = form.kind == kind.kind
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                val shape = RoundedCornerShape(u(8f))
                Column(
                    Modifier.weight(1f).height(u(82f)).then(if (last < 0 && i == 0) Modifier.focusRequester(back) else Modifier).clip(shape).background(if (on) androidx.compose.ui.graphics.lerp(HarborColors.Raised, HarborColors.InkSubtle, 0.16f) else Panel)
                        .border(if (focused) u(1.5f) else 1.dp, if (focused) FocusStroke else if (on) Color.Transparent else Edge2, shape)
                        .clickable(source, null) { form = form.copy(kind = kind.kind) }.padding(u(11f)),
                    verticalArrangement = Arrangement.spacedBy(u(4f)),
                ) {
                    Icon(kind.icon, null, tint = if (on) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(u(14f)))
                    Text(label, color = HarborColors.Ink, fontSize = s(11f), lineHeight = s(14f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(sub, color = HarborColors.InkSubtle, fontSize = s(8.5f), lineHeight = s(11f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        fields.forEachIndexed { i, f ->
            val value = f.get(form)
            TvFieldRow(f.label, if (f.secret) "•".repeat(value.length.coerceAtMost(24)) else value, f.example, (if (last == i) Modifier.focusRequester(back) else Modifier).focusProperties { if (i == fields.lastIndex) down = add }) { last = i; typing = i }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(10f))) {
            TvPill("Add playlist", form.complete(), focus = add) { if (form.complete()) { saveSource(form, null); form = PlaylistForm(); onDone() } }
            onRadio?.let { TvPill("Listen to the radio", false, icon = Icons.Outlined.Radio, onClick = it) }
            Text("Press OK on a field to type.", color = HarborColors.InkSubtle, fontSize = s(8.5f))
        }
    }
    LaunchedEffect(Unit) { withFrame(); runCatching { back.requestFocus() } }
}

/** One field being typed, over Big Picture's keyboard. */
@Composable
internal fun TvTyping(label: String, value: String, example: String, top: Dp, address: Boolean, done: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(top = top, start = TvInsets.Gutter, end = TvInsets.Gutter), verticalArrangement = Arrangement.spacedBy(u(8f))) {
            Text(label, color = HarborColors.InkMuted, fontSize = s(10f), fontWeight = FontWeight.SemiBold)
            val shape = RoundedCornerShape(u(7f))
            Box(Modifier.fillMaxWidth().height(u(32f)).clip(shape).background(Panel).border(1.dp, HarborColors.Ink.copy(alpha = 0.6f), shape).padding(horizontal = u(12f)), contentAlignment = Alignment.CenterStart) {
                // The end of a long address is what's being typed.
                androidx.compose.material3.Text(
                    if (value.isEmpty()) I18n.tr(example) else value.takeLast(70) + "|", color = if (value.isEmpty()) HarborColors.InkSubtle else HarborColors.Ink,
                    fontSize = s(11f), fontWeight = FontWeight.Medium, maxLines = 1,
                )
            }
        }
        val type = rememberTyped(value, onChange)
        TvKeyboard(
            Modifier.align(Alignment.BottomCenter).padding(start = TvInsets.Gutter, end = TvInsets.Gutter, bottom = u(28f)),
            onKey = { key -> type { it + key } }, onBackspace = { type { it.dropLast(1) } }, onClear = { type { "" } }, onDone = onDone, done = done, address = address,
        )
    }
}

/** A form's field on a TV: OK opens the keyboard. */
@Composable
internal fun TvFieldRow(label: String, value: String, example: String, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(7f))
    Row(
        modifier.fillMaxWidth().height(u(32f)).clip(shape).background(Panel).border(if (focused) u(1.5f) else 1.dp, if (focused) FocusStroke else Edge2, shape)
            .clickable(source, null, onClick = onClick).padding(horizontal = u(12f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HarborColors.InkMuted, fontSize = s(9.5f), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(u(110f)))
        Text(value.ifEmpty { example }, color = if (value.isEmpty()) HarborColors.InkSubtle else HarborColors.Ink, fontSize = s(10f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
