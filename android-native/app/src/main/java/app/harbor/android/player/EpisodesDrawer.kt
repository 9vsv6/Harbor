package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.PlayArrow
import app.harbor.android.ui.theme.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.HarborApp
import app.harbor.android.R
import app.harbor.android.data.AnimeCours
import app.harbor.android.data.DownloadState
import app.harbor.android.data.Downloads
import app.harbor.android.data.EpisodePages
import app.harbor.android.data.HarborImdb
import app.harbor.android.data.Video
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.EpisodePager
import app.harbor.android.ui.EpisodeReleaseCountdown
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.formatAirDate
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Ink get() = PlayerMenuColors.Ink
private val InkMuted get() = PlayerMenuColors.InkMuted
private val InkSubtle get() = PlayerMenuColors.InkSubtle

/** The release's play button: the accent laid over the page's black. */
private val PlayFill get() = HarborColors.Accent.copy(alpha = 0.82f).compositeOver(PlayerMenuColors.Canvas)

/** "S1 · E02", as the release labels an episode here. */
private fun place(video: Video): String = listOfNotNull(video.season?.let { "S$it" }, video.episode?.let { "E" + it.toString().padStart(2, '0') }).joinToString(" · ")

private fun nameOf(video: Video): String = video.title ?: video.name ?: I18n.tr(video.label)

/**
 * The release's Up Next panel (components/player/episode-panel): a dark sheet down the right side with
 * the episodes as cards. Its cards are taller than a phone can spare, so here the buttons stand beside
 * the picture whichever way the phone is held, and more episodes fit.
 */
@Composable
internal fun EpisodesDrawer(state: PlayerState, actions: PlayerActions, modifier: Modifier) {
    val context = LocalContext.current
    val repository = (context.applicationContext as HarborApp).repository
    val playingMeta = state.meta
    var entries by remember(playingMeta?.id) { mutableStateOf(listOfNotNull(playingMeta)) }
    var browseId by remember(playingMeta?.id) { mutableStateOf(playingMeta?.id) }
    var loading by remember(playingMeta?.id) { mutableStateOf(false) }
    LaunchedEffect(playingMeta?.id) {
        val meta = playingMeta ?: return@LaunchedEffect
        if (meta.id.substringBefore(':') !in setOf("kitsu", "mal", "anilist")) return@LaunchedEffect
        loading = true
        try { entries = AnimeCours.entries(meta, repository.metaAddons()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { state.hint = "Couldn't load related seasons" }
        finally { loading = false }
    }
    val browsing = entries.firstOrNull { it.id == browseId } ?: playingMeta
    val here = browsing?.id == playingMeta?.id
    val videos = if (here) state.episodes else browsing?.videos.orEmpty()
    val current = state.episodes.firstOrNull { it.id == state.videoId }
    val seasons = remember(videos) { videos.mapNotNull { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it })) }
    var season by remember(browsing?.id, videos.isEmpty()) { mutableStateOf(current?.season?.takeIf { it in seasons } ?: seasons.firstOrNull()) }
    val matching = remember(videos, season) { videos.filter { it.season == season }.sortedBy { it.episode ?: 0 } }
    var page by rememberSaveable(browsing?.id, season, matching.size) {
        mutableStateOf(matching.indexOfFirst { it.id == state.videoId }.coerceAtLeast(0) / EpisodePages.SIZE)
    }
    val shown = EpisodePages.slice(matching, page)
    val list = rememberLazyListState()
    LaunchedEffect(browsing?.id, season, page, matching.size) {
        val at = shown.indexOfFirst { it.id == state.videoId }
        // The switch above the cards is the first item while there is a next episode.
        list.scrollToItem(if (at > 0) at + 1 else 0)
    }
    val shelves by repository.shelves.collectAsState()
    val ratings by produceState<Map<String, Double>>(emptyMap(), browsing?.id) {
        val id = browsing?.id?.takeIf { it.startsWith("tt") } ?: return@produceState
        value = runCatching { HarborImdb.episodes(id) }.getOrDefault(emptyMap())
    }
    val saved by produceState<Map<String, DownloadState>>(emptyMap(), browsing?.id) {
        while (true) {
            value = withContext(Dispatchers.IO) { runCatching { Downloads.states(context.applicationContext) }.getOrDefault(emptyList()) }
                .filter { it.item.metaId == browsing?.id }.associateBy { it.item.videoId }
            delay(1_500)
        }
    }
    var open by remember(browsing?.id, season) { mutableStateOf<String?>(null) }

    Column(
        modifier.widthIn(max = 400.dp).fillMaxSize().glassWindow(RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp), PlayerMenuColors.Canvas)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Right + WindowInsetsSides.Vertical)),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val label = I18n.tr("Up next").uppercase()
                androidx.compose.material3.Text(label, color = InkSubtle, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = if (I18n.rtl) androidx.compose.ui.unit.TextUnit.Unspecified else 3.sp)
                NameText(browsing?.name ?: state.title, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontFamily = HarborFonts.display(HarborDisplay.fontPair))
            }
            Box(Modifier.size(38.dp).clip(CircleShape).background(HarborColors.Tint.copy(alpha = 0.102f)).clickable { state.panel = null }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.player_close), "Close", tint = InkMuted, modifier = Modifier.size(18.dp))
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(start = 18.dp, end = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NameText(
                current?.let { I18n.tr("Now playing: {label}").replace("{label}", listOf(place(it), nameOf(it)).filter(String::isNotEmpty).joinToString(" · ")) }.orEmpty(),
                color = InkSubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (entries.size > 1) Picker(browsing?.name.orEmpty(), entries.map { it.name to (it.id == browsing?.id) }) { browseId = entries[it].id }
            if (seasons.size > 1) Picker(seasonName(season), seasons.map { seasonName(it) to (it == season) }) { season = seasons[it] }
        }
        LazyColumn(
            Modifier.weight(1f), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "next") { NextDownload(state, actions, saved) }
            if (loading) item(key = "loading") { Text("Loading seasons…", color = InkSubtle, fontSize = 12.5.sp, modifier = Modifier.padding(8.dp)) }
            else if (matching.isEmpty()) item(key = "none") { Text("No episodes found for this season.", color = InkMuted, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
            items(shown, key = { "e" + it.id }) { video ->
                val playing = video.id == state.videoId
                val watched = video.id in shelves.watched
                val rating = ratings["${video.season}:${video.episode}"]?.let { "%.1f".format(java.util.Locale.US, it) }
                    ?: video.rating?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }?.let { "%.1f".format(java.util.Locale.US, it) }
                EpisodeCard(
                    video, playing, watched,
                    // Nothing is given away about an episode you haven't reached.
                    hidden = HarborDisplay.settings.hideSpoilers && !playing && !watched && video.id != state.next?.id,
                    rating = rating.takeIf { HarborDisplay.settings.showEpisodeRating },
                    expanded = open == video.id, download = saved[video.id], canDownload = here,
                    onToggle = { open = if (open == video.id) null else video.id },
                    onDownload = {
                        val active = saved[video.id]
                        if (active != null && !active.finished && !active.failed) Downloads.remove(context.applicationContext, active.item)
                        else if (active?.finished != true) actions.downloadEpisode(video)
                    },
                    onPlay = {
                        state.panel = null
                        when {
                            playing -> actions.startOver()
                            !here && browsing != null -> actions.playRelatedEpisode(browsing, video)
                            else -> actions.playEpisode(video)
                        }
                    },
                )
            }
            if (EpisodePages.count(matching.size) > 1) item(key = "pages") { EpisodePager(page, matching.size) { page = it } }
            val at = seasons.indexOf(season)
            val before = seasons.getOrNull(at - 1)?.takeIf { at > 0 }
            val after = seasons.getOrNull(at + 1)?.takeIf { at >= 0 }
            if (before != null || after != null) item(key = "seasons") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOfNotNull(before, after).forEach { to ->
                        Box(
                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(14.dp)).background(PlayerMenuColors.Elevated).clickable { season = to },
                            contentAlignment = Alignment.Center,
                        ) { Text(seasonName(to), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                    }
                }
            }
        }
    }
}

private fun seasonName(season: Int?): String = if (season == 0) I18n.tr("Specials") else I18n.tr("Season") + " ${season ?: ""}"

/** The season (or related show) in a pill, the rest in its menu. */
@Composable
private fun Picker(label: String, choices: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.height(32.dp).widthIn(max = 150.dp).clip(CircleShape).background(HarborColors.Tint.copy(alpha = 0.102f)).clickable { open = true }.padding(start = 13.dp, end = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            NameText(label, color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.player_chevron), null, tint = InkMuted, modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = PlayerMenuColors.Elevated, modifier = Modifier.heightIn(max = 260.dp)) {
            choices.forEachIndexed { index, (name, on) ->
                NameText(
                    name, color = if (on) HarborColors.OnAccent else InkMuted, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp).widthIn(min = 140.dp, max = 260.dp).clip(RoundedCornerShape(8.dp)).background(if (on) HarborColors.Accent else Color.Transparent)
                        .clickable { open = false; onPick(index) }.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** pre-download-next.tsx: whether the next episode is saved while you watch this one. */
@Composable
private fun NextDownload(state: PlayerState, actions: PlayerActions, saved: Map<String, DownloadState>) {
    val next = state.next ?: return
    val on = state.settings.autoDownloadNext
    val download = saved[next.id]
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { actions.updateSettings { it.copy(autoDownloadNext = !on) } }.padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Auto pre-download next episode", color = Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val how = when {
                    download?.finished == true -> "Saved offline"
                    download != null && !download.failed -> "Downloading"
                    else -> "Use same release as current playback"
                }
                NameText(place(next) + " · " + I18n.tr(how), color = InkSubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MenuSwitch(on)
        }
        Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(1.dp).background(PlayerMenuColors.Line))
    }
}

/** The release's switch: the accent when on, with a white knob. */
@Composable
internal fun MenuSwitch(on: Boolean) = Box(
    Modifier.size(width = 38.dp, height = 22.dp).clip(CircleShape).background(if (on) HarborColors.Accent else PlayerMenuColors.Raised).padding(3.dp),
    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
) { Box(Modifier.size(16.dp).clip(CircleShape).background(if (on) HarborColors.OnAccent else HarborColors.Tint)) }

@Composable
private fun EpisodeCard(
    video: Video, playing: Boolean, watched: Boolean, hidden: Boolean, rating: String?, expanded: Boolean, download: DownloadState?, canDownload: Boolean,
    onToggle: () -> Unit, onDownload: () -> Unit, onPlay: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val settings = HarborDisplay.settings
    Column(
        Modifier.fillMaxWidth().clip(shape).background(PlayerMenuColors.Card)
            .border(if (playing) 1.5.dp else 1.dp, if (playing) HarborColors.Accent else PlayerMenuColors.Line, shape).padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Still(video, watched && !playing, hidden && settings.spoilerThumbnails, rating)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NameText(
                            if (hidden && settings.spoilerTitles) I18n.tr("Episode") + " ${video.episode ?: ""}" else nameOf(video),
                            color = Ink, fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (playing) Text(
                            "NOW PLAYING", color = HarborColors.Accent, fontSize = 8.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1,
                            modifier = Modifier.clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.15f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.3f), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                    formatAirDate(video.released)?.let { NameText(it, color = InkSubtle, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1) }
                    EpisodeReleaseCountdown(video.released, fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.weight(1f).height(34.dp).clip(CircleShape).background(PlayFill).clickable(onClick = onPlay),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        if (playing) Icon(painterResource(R.drawable.player_restart), null, tint = HarborColors.OnAccent, modifier = Modifier.size(14.dp))
                        else Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.OnAccent, modifier = Modifier.size(19.dp))
                        Text(if (playing) "Restart" else "Play", color = HarborColors.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    if (canDownload) Round(onDownload) {
                        when {
                            download?.finished == true -> Icon(Icons.Rounded.Check, "Saved offline", tint = Color(0xFF4ADE80), modifier = Modifier.size(16.dp))
                            download != null && !download.failed -> androidx.compose.material3.Text("${(download.progress * 100).toInt()}%", color = InkMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            else -> Icon(painterResource(R.drawable.player_save), "Download for offline", tint = InkMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    Round(onToggle) { Icon(painterResource(R.drawable.player_chevron), if (expanded) "Hide details" else "Show details", tint = InkMuted, modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f)) }
                }
            }
        }
        if (expanded) {
            val story = video.overview?.takeIf { it.isNotBlank() }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PlayerMenuColors.Canvas.copy(alpha = 0.4f)).padding(10.dp)) {
                if (story == null) Text("No description available.", color = InkSubtle, fontSize = 12.sp)
                else NameText(story, color = InkMuted, fontSize = 12.5.sp, lineHeight = 18.sp, modifier = if (hidden) Modifier.blur(8.dp) else Modifier)
            }
        }
    }
}

@Composable
private fun Round(onClick: () -> Unit, content: @Composable () -> Unit) = Box(
    Modifier.size(34.dp).clip(CircleShape).background(PlayerMenuColors.Elevated).clickable(onClick = onClick), contentAlignment = Alignment.Center,
) { content() }

@Composable
private fun Still(video: Video, watched: Boolean, hidden: Boolean, rating: String?) {
    val shape: Shape = RoundedCornerShape(11.dp)
    Box(Modifier.size(width = 132.dp, height = 74.dp).clip(shape).background(PlayerMenuColors.Elevated)) {
        Icon(Icons.Rounded.HourglassEmpty, null, tint = InkSubtle.copy(alpha = 0.45f), modifier = Modifier.align(Alignment.Center).size(17.dp))
        video.thumbnail?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(18.dp) else Modifier)) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0x99000000))))
        androidx.compose.material3.Text(place(video), color = Color(0xE6FFFFFF), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 5.dp))
        rating?.let {
            Row(Modifier.align(Alignment.BottomEnd).padding(end = 7.dp, bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("★", color = Color(0xFFFACC15), fontSize = 10.sp)
                androidx.compose.material3.Text(it, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (watched) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Color(0x8C000000)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, "Watched", tint = Color(0xFF34D399), modifier = Modifier.size(12.dp))
        }
    }
}
