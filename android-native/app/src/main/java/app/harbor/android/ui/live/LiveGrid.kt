package app.harbor.android.ui.live

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.iptv.GroupPrefs
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveGuide
import app.harbor.android.data.iptv.LiveLineup
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.NetworkRail
import app.harbor.android.data.iptv.NowItem
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.harbor.android.ui.theme.solid

/** channel-grid.tsx, with top-networks-rows.tsx above it when nothing is picked. */
@Composable
internal fun ChannelGrid(
    lineup: LiveLineup, channels: List<IptvChannel>, now: State<Long>, wide: Boolean, showTop: Boolean, resetKey: String, onPlay: (IptvChannel) -> Unit,
) {
    val guide by LiveTv.guide.collectAsState()
    val favorites by LiveTv.store.favorites.collectAsState()
    val pins by LiveTv.store.pins.collectAsState()
    val pinned = remember(pins) { pins.toHashSet() }
    val networks by produceState(emptyList<NetworkRail>(), lineup, showTop) {
        value = if (showTop) withContext(Dispatchers.Default) { IptvLogic.topNetworks(lineup.channels, LiveTv.region) } else emptyList()
    }
    var matching by remember { mutableStateOf<IptvChannel?>(null) }
    val state = rememberLazyGridState()
    // Another category or search starts at its top; coming back from the player doesn't move the list.
    var shownKey by rememberSaveable { mutableStateOf(resetKey) }
    LaunchedEffect(resetKey) { if (shownKey != resetKey) { shownKey = resetKey; state.scrollToItem(0) } }
    val side = if (wide) 24.dp else 16.dp
    LazyVerticalGrid(
        GridCells.Adaptive(if (wide) 200.dp else 150.dp), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = side, end = side, top = 10.dp, bottom = 32.dp + LocalBarInset.current),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(networks, key = { "net:" + it.key }, span = { GridItemSpan(maxLineSpan) }) { row ->
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(row.title.uppercase(), color = HarborColors.InkSubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.2.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(row.networks, key = { it.name }) { n ->
                        Column(
                            Modifier.size(150.dp, 126.dp).glass(RoundedCornerShape(14.dp), HarborColors.Elevated, HarborColors.EdgeSoft).clickable { onPlay(n.channel) },
                        ) {
                            Box(Modifier.fillMaxWidth().height(84.dp).background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.SurfaceSolid.copy(alpha = 0.7f)).padding(12.dp), contentAlignment = Alignment.Center) { ChannelLogo(n.logo, Modifier.fillMaxSize(), 26.dp) }
                            Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                NameText(n.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        items(channels, key = { it.id }, contentType = { "channel" }) { ch ->
            ChannelCard(ch, guide, now.value, ch.id in favorites, ch.id in pinned, lineup.sourceId, { onPlay(ch) }) { matching = ch }
        }
    }
    matching?.let { MatchEpgDialog(it, guide) { matching = null } }
}

/** channel-card.tsx. What PC shows on hover (pin, matching a guide) is under a long press here. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelCard(
    ch: IptvChannel, guide: LiveGuide, now: Long, favorite: Boolean, pinned: Boolean, sourceId: String, onPlay: () -> Unit, onMatch: () -> Unit,
) {
    val item = remember(ch, guide, now / 60_000) { NowItem(ch, guide.now(ch, now)) }
    val art = rememberLiveArt(ch, ch.name)
    var broken by remember(ch.id) { mutableStateOf(false) }
    val poster = art?.poster?.takeIf { !broken }
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.fillMaxWidth().height(176.dp).glass(RoundedCornerShape(14.dp), HarborColors.Elevated, HarborColors.EdgeSoft).combinedClickable(onLongClick = { menu = true }, onClick = onPlay),
        ) {
            Box(Modifier.fillMaxWidth().height(90.dp).background(if (poster != null) HarborColors.Canvas else if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.SurfaceSolid.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                if (poster != null) {
                    AsyncImage(poster, null, contentScale = ContentScale.Crop, onError = { broken = true }, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, HarborColors.Canvas.copy(alpha = 0.85f)))))
                } else ChannelLogo(ch.logo, Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 14.dp))
                LiveTag(Modifier.align(Alignment.TopStart).padding(8.dp))
                Row(Modifier.align(Alignment.TopEnd).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (pinned) Box(Modifier.padding(end = 4.dp).size(26.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PushPin, null, tint = HarborColors.Canvas, modifier = Modifier.size(14.dp))
                    }
                    StarButton(favorite, plate = true, size = 30.dp, icon = 17.dp) { LiveTv.store.toggleFavorite(sourceId, ch) }
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(art?.name ?: ch.name, color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val current = item.now.current
                if (current != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        NameText(current.title, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        timeLeft(current.endMs, now)?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                    }
                    item.now.progress?.let { LiveProgress(it, Modifier.padding(top = 2.dp)) }
                    item.now.next?.let {
                        Text(I18n.tr("Next:") + " " + it.title, color = HarborColors.InkSubtle, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else Text(ch.group ?: "No program info", color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ChannelMenu(menu, ch, favorite, pinned, sourceId, guide, { menu = false }, onPlay, onMatch)
    }
}

@Composable
internal fun ChannelMenu(
    open: Boolean, ch: IptvChannel, favorite: Boolean, pinned: Boolean, sourceId: String, guide: LiveGuide, onClose: () -> Unit, onPlay: () -> Unit, onMatch: () -> Unit,
) {
    DropdownMenu(open, onClose, containerColor = HarborColors.Elevated) {
        MenuRow(Icons.Rounded.PlayArrow, "Play channel") { onClose(); onPlay() }
        MenuRow(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (favorite) "Remove from favorites" else "Add to favorites") { onClose(); LiveTv.store.toggleFavorite(sourceId, ch) }
        MenuRow(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, if (pinned) "Unpin channel" else "Pin to top") { onClose(); LiveTv.store.togglePin(ch.id) }
        if (guide.epg != null) MenuRow(Icons.Rounded.Link, "Match EPG channel") { onClose(); onMatch() }
    }
}

/** category-sidebar.tsx */
@Composable
internal fun CategorySidebar(lineup: LiveLineup, active: String?, onSelect: (String?) -> Unit) {
    Row(Modifier.fillMaxHeight()) {
        CategoryList(lineup, active, Modifier.width(240.dp).fillMaxHeight().background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.SurfaceSolid.copy(alpha = 0.45f)), onSelect)
        Box(Modifier.width(1.dp).fillMaxHeight().background(HarborColors.EdgeSoft))
    }
}

@Composable
internal fun CategoryList(lineup: LiveLineup, active: String?, modifier: Modifier, onSelect: (String?) -> Unit) {
    val store = LiveTv.store
    val allPrefs by store.groupPrefs.collectAsState()
    val prefs = allPrefs[lineup.sourceId] ?: GroupPrefs()
    val favorites by store.favorites.collectAsState()
    val mine = remember(favorites, lineup) { LiveTv.favoriteChannels(lineup, favorites).size }
    var filter by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    val groups = remember(lineup, filter) { if (filter.isBlank()) lineup.groups else lineup.groups.filter { it.contains(filter.trim(), ignoreCase = true) } }
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { active?.takeIf { it != FAVORITES }?.let { g -> lineup.groups.indexOf(g).takeIf { it > 4 }?.let { state.scrollToItem(it - 2) } } }
    Column(modifier) {
        SearchBox(filter, I18n.tr("Filter categories"), Modifier.padding(12.dp).fillMaxWidth()) { filter = it }
        LazyColumn(Modifier.weight(1f), state, contentPadding = PaddingValues(bottom = 16.dp + LocalBarInset.current)) {
            if (filter.isBlank()) {
                if (mine > 0) item(key = "fav") { CategoryRow("Favorites", mine, active == FAVORITES, icon = Icons.Rounded.Star, iconTint = HarborColors.Accent) { onSelect(FAVORITES) } }
                item(key = "all") { CategoryRow("All channels", lineup.channels.size, active == null, icon = Icons.Outlined.Layers) { onSelect(null) } }
            }
            items(groups, key = { "g:$it" }) { g ->
                CategoryRow(g, lineup.counts[g] ?: 0, active == g, logo = lineup.logos[g], group = g, pinned = g in prefs.pinned, sourceId = lineup.sourceId, onHide = {
                    if (active == g) onSelect(null)
                    store.toggleGroupHidden(lineup.sourceId, g)
                }) { onSelect(g) }
            }
            if (groups.isEmpty()) item(key = "none") { Text("No categories match", color = HarborColors.InkSubtle, fontSize = 12.5.sp, modifier = Modifier.padding(24.dp)) }
            if (prefs.hidden.isNotEmpty() && filter.isBlank()) {
                item(key = "hidden") {
                    Row(Modifier.fillMaxWidth().clickable { showHidden = !showHidden }.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(trf("{n} hidden", "n" to prefs.hidden.size), color = HarborColors.InkSubtle, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        Text(if (showHidden) "Done" else "Manage", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (showHidden) items(prefs.hidden, key = { "h:$it" }) { g ->
                    Row(Modifier.fillMaxWidth().clickable { store.toggleGroupHidden(lineup.sourceId, g) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Icon(Icons.Rounded.Visibility, trf("Unhide {name}", "name" to g), tint = HarborColors.InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(
    label: String, n: Int, on: Boolean, logo: String? = null, icon: ImageVector? = null, iconTint: Color = HarborColors.InkMuted,
    group: String? = null, pinned: Boolean = false, sourceId: String = "", onHide: () -> Unit = {}, onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(if (on) HarborColors.Elevated else Color.Transparent).clickable(onClick = onClick).padding(start = 12.dp, end = if (group != null) 2.dp else 12.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(36.dp).glass(RoundedCornerShape(7.dp), if (HarborGlass.on) HarborColors.Surface else if (on) HarborColors.Canvas else HarborColors.ElevatedSolid.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, tint = iconTint, modifier = Modifier.size(17.dp)) else ChannelLogo(logo, Modifier.fillMaxSize().padding(3.dp), 16.dp)
        }
        if (pinned) Icon(Icons.Rounded.PushPin, null, tint = HarborColors.Accent, modifier = Modifier.size(12.dp))
        Text(label, color = if (on) HarborColors.Ink else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            count(n), color = if (on) HarborColors.InkMuted else HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.glass(CircleShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = if (on) 1f else 0.55f)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (group != null) Box {
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreVert, trf("More for {name}", "name" to group), tint = HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(menu, { menu = false }, containerColor = HarborColors.Elevated) {
                MenuRow(Icons.Rounded.PushPin, if (pinned) "Unpin category" else "Pin category to top") { menu = false; LiveTv.store.toggleGroupPin(sourceId, group) }
                MenuRow(Icons.Rounded.VisibilityOff, "Hide category") { menu = false; onHide() }
            }
        }
    }
}

/** The same categories on a phone: the sidebar laid along the top, and the whole list in a sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryChips(lineup: LiveLineup, active: String?, onSelect: (String?) -> Unit) {
    val favorites by LiveTv.store.favorites.collectAsState()
    val hasFavorites = remember(favorites, lineup) { LiveTv.favoriteChannels(lineup, favorites).isNotEmpty() }
    var all by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    val before = if (hasFavorites) 2 else 1
    LaunchedEffect(active, lineup.sourceId) {
        val at = when (active) { null, FAVORITES -> 0; else -> lineup.groups.indexOf(active) + before }
        if (at >= 0) state.animateScrollToItem((at - 1).coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state, contentPadding = PaddingValues(start = 16.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasFavorites) item(key = "fav") { Chip("Favorites", active == FAVORITES, Icons.Rounded.Star) { onSelect(FAVORITES) } }
            item(key = "all") { Chip("All channels", active == null, null) { onSelect(null) } }
            items(lineup.groups, key = { "g:$it" }) { g -> Chip(g, active == g, null) { onSelect(g) } }
        }
        Box(Modifier.padding(end = 16.dp).size(36.dp).glass(CircleShape, HarborColors.Elevated).clickable { all = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Tune, I18n.tr("Channel categories"), tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp))
        }
    }
    if (all) ModalBottomSheet(onDismissRequest = { all = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        CategoryList(lineup, active, Modifier.fillMaxWidth().fillMaxHeight(0.85f)) { onSelect(it); all = false }
    }
}

@Composable
internal fun Chip(label: String, on: Boolean, icon: ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).solid(CircleShape, if (on) HarborColors.Solid else HarborColors.Elevated).border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = if (on) HarborColors.OnSolid else HarborColors.Accent, modifier = Modifier.size(15.dp)) }
        Text(label, color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
