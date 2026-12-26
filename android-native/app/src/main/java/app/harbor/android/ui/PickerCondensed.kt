package app.harbor.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AppSettings
import app.harbor.android.data.Meta
import app.harbor.android.data.RankedStream
import app.harbor.android.data.Ranking
import app.harbor.android.data.Repository
import app.harbor.android.data.Stream
import app.harbor.android.data.StreamBatch
import app.harbor.android.data.Tmdb
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The Condensed picker on phones and tablets: the title's art across the top, the best source with
 * one wide Play button, a switch between qualities, and every source listed underneath. The choice
 * is the user's own design, so it differs from Harbor PC's primary card, tier strip and drawer.
 */

/** The qualities the switch offers, best first. */
internal val TIERS = listOf("4K", "1080p", "720p", "SD")

internal fun tierOf(stream: Stream): String? {
    val r = Ranking.traits(stream).resolution
    return when {
        r >= 2160 -> "4K"
        r >= 1080 -> "1080p"
        r >= 720 -> "720p"
        r > 0 -> "SD"
        else -> null
    }
}

/** What the page opens on, and the source each quality stands for: the first that starts at once, else that can play here. */
internal class CondensedPicks(val best: RankedStream, val byTier: Map<String, RankedStream>) {
    /** The chosen quality's source; the best one while that quality isn't there (yet). */
    fun pick(tier: String?): RankedStream = tier?.let { byTier[it] } ?: best
}

/** [last] is the source you played before: it stays the choice for its quality. */
internal fun condensedPicks(items: List<RankedStream>, last: RankedStream? = null, playable: (Stream) -> Boolean): CondensedPicks? {
    if (items.isEmpty()) return null
    fun choose(list: List<RankedStream>): RankedStream = list.firstOrNull { it === last && playable(it.stream) }
        ?: list.firstOrNull { playable(it.stream) && ready(availabilityLabel(it.stream, hasDebrid = true)) }
        ?: list.firstOrNull { playable(it.stream) } ?: list.first()
    val groups = items.groupBy { tierOf(it.stream) }
    return CondensedPicks(choose(items), TIERS.mapNotNull { tier -> groups[tier]?.let { tier to choose(it) } }.toMap())
}

internal fun sizeLabel(stream: Stream): String? = Ranking.traits(stream).sizeBytes?.let {
    val gb = it / (1L shl 30).toDouble()
    if (gb >= 1) "%.1f GB".format(gb) else "${(it / (1L shl 20))} MB"
}

/** How soon a source starts: a link plays at once, a torrent when the debrid service has it. */
internal fun availabilityLabel(stream: Stream, hasDebrid: Boolean): String? {
    val t = Ranking.traits(stream)
    return when {
        stream.direct && !t.uncached -> "Instant"
        t.cached || stream.library != null -> "Cached"
        stream.direct || (stream.p2p && hasDebrid) -> "Not cached yet"
        stream.p2p -> "P2P"
        else -> null
    }
}

/**
 * [next] in the order the rows already stand in, new ones after them: a slow addon's answer must not
 * move the row someone is on. [held] is that row's key, kept even when the new list drops it.
 */
internal fun <T> steadyOrder(rows: List<T>, next: List<T>, held: String?, key: (T) -> String): List<T> {
    val fresh = LinkedHashMap<String, T>(next.size * 2)
    next.forEach { fresh[key(it)] = it }
    val kept = rows.mapNotNull { row -> val k = key(row); fresh.remove(k) ?: row.takeIf { k == held } }
    return kept + fresh.values
}

private fun ready(label: String?) = label == "Instant" || label == "Cached"

/** The release's file name, else the first line of its text. */
internal fun releaseTitle(stream: Stream, fallback: String): String =
    stream.behaviorHints?.filename?.takeIf { it.isNotBlank() }
        ?: stream.title?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
        ?: stream.name?.trim()?.replace('\n', ' ')?.takeIf { it.isNotEmpty() }
        ?: fallback

/** A badge as a short word ("4K UHD" is "4K"). */
private fun shortLabel(kind: BadgeKind) = when (kind) {
    BadgeKind.K4 -> "4K"
    BadgeKind.Qhd -> "1440p"
    BadgeKind.P1080 -> "1080p"
    BadgeKind.P720 -> "720p"
    BadgeKind.P576 -> "576p"
    BadgeKind.P360 -> "360p"
    BadgeKind.Sd -> "SD"
    BadgeKind.Remux -> "Remux"
    BadgeKind.Hevc -> "HEVC"
    BadgeKind.Ddp -> "DD+"
    BadgeKind.Dd -> "DD"
    else -> kind.label
}

/** "5.1" and "7.1", also written onto the codec ("DDP5.1"), but not a size ("5.1 GB"). */
private val Channels = Regex("""(?<!\d)(?<!\d\.)([57]\.1)(?!\d|\.\d|\s*[MGT]i?B)""", RegexOption.IGNORE_CASE)
private val TenBit = Regex("""\b10[- ]?bit\b""", RegexOption.IGNORE_CASE)
private val Avc = Regex("""\b(x264|h\.?264|avc)\b""", RegexOption.IGNORE_CASE)

private fun textOf(stream: Stream) = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename).joinToString(" ")

/** A row's first line: where the picture comes from, its codec and HDR ("WEB-DL · HEVC · HDR10"). */
internal fun pictureFacts(stream: Stream, kinds: List<BadgeKind> = streamBadgeKinds(stream)): List<String> {
    val text = textOf(stream)
    return listOfNotNull(
        kinds.firstOrNull { it.group == BadgeGroup.Source }?.let(::shortLabel),
        kinds.firstOrNull { it.group == BadgeGroup.Codec }?.let(::shortLabel) ?: "H.264".takeIf { Avc.containsMatchIn(text) },
        "10-bit".takeIf { TenBit.containsMatchIn(text) },
    ) + kinds.filter { it.group == BadgeGroup.Hdr && it != BadgeKind.Sdr }.map(::shortLabel)
}

/**
 * A row's heading and what is left for the line under it. A source that names only one fact (or none)
 * goes by its release name: a list of rows that all say "10-bit" told them apart by size alone.
 */
internal fun rowHeading(stream: Stream, fallback: String, kinds: List<BadgeKind> = streamBadgeKinds(stream)): Pair<String, List<String>> {
    val facts = pictureFacts(stream, kinds)
    return if (facts.size >= 2) factLine(facts) to emptyList() else releaseTitle(stream, fallback).substringAfterLast('/') to facts
}

/** "AAC 5.1", "Dolby Atmos 7.1": the best sound a source names, with its channels. */
internal fun soundLabel(stream: Stream, kinds: List<BadgeKind> = streamBadgeKinds(stream)): String? = listOfNotNull(
    kinds.firstOrNull { it.group == BadgeGroup.Audio }?.let(::shortLabel),
    Channels.findAll(textOf(stream)).map { it.groupValues[1] }.maxOrNull(),
).distinct().joinToString(" ").ifEmpty { null }

// By code point: Android's regex never matches the halves of a pair on their own.
private val FlagRx = Regex("""[\x{1F1E6}-\x{1F1FF}]{2}""")

/**
 * Facts on one line; where it wraps, it wraps between them ("Test One" stays together). Each keeps
 * its own direction, or a right-to-left line tore "5.3 GB" apart.
 */
private fun factLine(facts: List<String>) = facts.joinToString("\u00A0· ") { "\u2068${it.replace(' ', '\u00A0')}\u2069" }

/** What a list row says of a source. Reading a source's text is slow, so a TV does it ahead of the row. */
internal class SourceLine(val tier: String?, val heading: String, val availability: String?, val size: String?, val seeds: Long?, val rest: List<String>, val edition: String?) {
    val ready = ready(availability)
    fun lead() = factLine(listOfNotNull(availability?.let { I18n.tr(it) }, size))
    fun facts() = factLine(listOfNotNull(availability?.let { I18n.tr(it) }, size) + rest.dropLast(1) + listOfNotNull(seeds?.let { I18n.tr("$it seeds") }) + rest.takeLast(1))
}

internal fun sourceLine(item: RankedStream, hasDebrid: Boolean): SourceLine {
    val stream = item.stream
    val kinds = streamBadgeKinds(stream)
    val (heading, rest) = rowHeading(stream, item.addon.manifest.name, kinds)
    return SourceLine(
        tierOf(stream), isolateLatin(heading), availabilityLabel(stream, hasDebrid), sizeLabel(stream), Ranking.seeders(stream)?.takeIf { stream.p2p },
        rest + listOfNotNull(soundLabel(stream, kinds), item.addon.manifest.name), streamEdition(stream),
    )
}

/** The flags an addon wrote into a source's text (🇬🇧 🇫🇷…). */
internal fun flagsIn(stream: Stream): List<String> =
    FlagRx.findAll(textOf(stream)).map { it.value }.distinct().toList()

/** As wide as the page, whatever room the list keeps at its sides. */
private fun Modifier.pageWide(side: Dp) = layout { measurable, constraints ->
    val s = side.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * s, maxWidth = constraints.maxWidth + 2 * s))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-s, 0) }
}

@Composable
private fun PickerButton(
    icon: ImageVector, label: String, size: Dp = 44.dp, fill: Color = HarborColors.Surface, tint: Color = HarborColors.Ink,
    enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit,
) {
    Box(
        Modifier.size(size).clip(CircleShape).background(fill).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = HarborColors.Ink)
        else Icon(icon, I18n.tr(label), tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** Saves a direct source for offline play; nothing at all for one that can't be saved. */
@Composable
private fun DownloadButton(item: RankedStream, size: Dp, onDownload: (RankedStream, () -> Unit) -> Unit) {
    if (!app.harbor.android.data.Downloads.canSave(item.stream)) return
    var saving by remember(item) { mutableStateOf(false) }
    PickerButton(
        if (saving) Icons.Rounded.Check else Icons.Rounded.Download, if (saving) "Downloading" else "Download", size,
        tint = if (saving) HarborColors.Accent else HarborColors.Ink, enabled = !saving,
    ) { saving = true; onDownload(item) { saving = false } }
}

/** The title's art behind its logo, with Back, Filters and Refresh over it. */
@Composable
internal fun CondensedHero(
    repository: Repository,
    meta: Meta?,
    /** False until the title's details have answered: its name waits for the logo rather than showing first. */
    settled: Boolean,
    name: String,
    episode: String?,
    height: Dp,
    side: Dp,
    wide: Boolean,
    loading: Boolean,
    /** How many filters are on; null hides the button (nothing to filter). */
    filters: Int?,
    refreshNextToBack: Boolean,
    onBack: () -> Unit,
    onFilters: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(Modifier.pageWide(side).height(height)) {
        if (meta != null) {
            val art = rememberContinueWatchingArtwork(meta)
            art.image?.let {
                AsyncImage(
                    it, null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.4f),
                    onError = { state -> art.onError(state.result.request.data as? String) }, modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x80000000), 0.3f to Color.Transparent, 0.5f to Color.Transparent, 1f to HarborColors.Canvas)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to HarborColors.Canvas.copy(alpha = 0.55f))))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = side, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val glass = HarborColors.Canvas.copy(alpha = 0.6f)
            PickerButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", fill = glass, onClick = onBack)
            if (refreshNextToBack) PickerButton(Icons.Rounded.Refresh, "Refresh", fill = glass, busy = loading, onClick = onRefresh)
            Spacer(Modifier.weight(1f))
            if (filters != null) Box {
                PickerButton(Icons.Rounded.Tune, "Filters", fill = if (filters > 0) HarborColors.Ink else glass, tint = if (filters > 0) HarborColors.Canvas else HarborColors.Ink, onClick = onFilters)
                if (filters > 0) Box(Modifier.align(Alignment.TopEnd).size(17.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                    Text("$filters", color = Color(0xFF1A1206), fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (!refreshNextToBack) PickerButton(Icons.Rounded.Refresh, "Refresh", fill = glass, busy = loading, onClick = onRefresh)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 10.dp)) {
            SourceHeroName(repository, meta, settled, name, wide, height)
            val line = listOfNotNull(meta?.year, meta?.genres.orEmpty().take(2).joinToString(", ") { I18n.tr(it) }.ifEmpty { null })
            if (line.isNotEmpty()) Text(line.joinToString("  ·  "), color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            episode?.let { Text(it, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The IMDb id a title's own logos are listed under: its own, its anime entry's, or the one TMDB knows. */
private suspend fun logoImdb(key: String, meta: Meta): String? {
    meta.id.substringBefore(':').takeIf { it.startsWith("tt") }?.let { return it }
    if (app.harbor.android.data.AnimeInfo.isAnimeId(meta.id)) return app.harbor.android.data.AnimeInfo.cardIds(meta.id)?.imdb?.takeIf { it.startsWith("tt") }
    return Tmdb.imdbId(key, meta)
}

/** The logo in the chosen language, else the title's own, else its name: the movie page's order. */
@Composable
internal fun SourceHeroName(repository: Repository, meta: Meta?, settled: Boolean, name: String, wide: Boolean, height: Dp) {
    val key by repository.tmdbKey.collectAsState()
    val tall = minOf(if (wide) 104.dp else 80.dp, height * 0.3f)
    var logo by remember(meta?.id) { mutableStateOf<String?>(null) }
    var known by remember(meta?.id) { mutableStateOf(false) }
    LaunchedEffect(meta?.id, key, settled) {
        if (meta == null) { known = settled; return@LaunchedEffect }
        val k = key
        // A slow answer doesn't keep the title away: 4 s, then the one the title came with, until yours is there.
        val own = if (k == null) null else async {
            try { logoImdb(k, meta)?.let { Tmdb.details(k, it, meta.type) }?.logo }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { null }
        }
        val inTime = own?.let { withTimeoutOrNull(4_000) { it.await() } }
        logo = inTime ?: meta.logoUrl
        known = true
        if (inTime == null) own?.await()?.let { logo = it }
    }
    var failed by remember(logo) { mutableStateOf(false) }
    val url = logo
    when {
        !known -> Spacer(Modifier.height(tall))
        url != null && !failed -> {
            val tone = rememberToneLogo(url)
            AsyncImage(
                tone.request, name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, colorFilter = tone.filter,
                onSuccess = tone.onSuccess, onError = { failed = true },
                modifier = Modifier.heightIn(max = tall).widthIn(max = if (wide) 420.dp else 260.dp),
            )
        }
        else -> {
            val size = fitTitleSize(name, if (wide) 46f else 34f)
            NameText(
                name, color = HarborColors.Ink, fontSize = size.sp, lineHeight = (size * 1.08f).sp, fontWeight = FontWeight.Medium,
                fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The best source of the chosen quality, how to play or keep it, and the other qualities. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CondensedPick(
    picks: CondensedPicks,
    tier: String?,
    settings: AppSettings,
    hasDebrid: Boolean,
    wide: Boolean,
    /** Room for the quality switch beside Play (a tablet or phone held sideways). */
    beside: Boolean,
    lastPlayed: RankedStream?,
    onTier: (String) -> Unit,
    onDetails: (RankedStream) -> Unit,
    onDownload: (RankedStream, () -> Unit) -> Unit,
    onPlay: (RankedStream) -> Unit,
) {
    val item = picks.pick(tier)
    val stream = item.stream
    val playable = playableHere(stream, settings, hasDebrid)
    val current = tierOf(stream)
    val clipboard = LocalClipboardManager.current
    Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (item === lastPlayed) Text("Last played", color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        SourceTags(item, settings, hasDebrid)
        if (settings.showFilename) Text(releaseTitle(stream, item.addon.manifest.name), color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val play: @Composable (Modifier) -> Unit = { modifier ->
            Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(50)).background(if (playable) HarborColors.Ink else HarborColors.Elevated)
                        .clickable(enabled = playable, role = Role.Button) { onPlay(item) }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    if (playable) Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Canvas, modifier = Modifier.size(24.dp))
                    Text(
                        if (playable) listOfNotNull(I18n.tr("Play"), current).joinToString(" ") else "Can't play here",
                        color = if (playable) HarborColors.Canvas else HarborColors.InkSubtle, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                DownloadButton(item, 48.dp, onDownload)
                if (wide) stream.url?.takeIf { stream.direct }?.let { url -> PickerButton(Icons.Rounded.ContentCopy, "Copy link", 48.dp) { clipboard.setText(AnnotatedString(url)) } }
                PickerButton(Icons.Rounded.Info, "Source details", 48.dp) { onDetails(item) }
            }
        }
        val several = picks.byTier.size > 1
        if (beside && several) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            play(Modifier.weight(1f))
            QualitySwitch(picks.byTier, current, Modifier.weight(1f), onTier)
        } else {
            play(if (beside) Modifier.widthIn(max = 560.dp) else Modifier.fillMaxWidth())
            if (several) QualitySwitch(picks.byTier, current, Modifier.fillMaxWidth(), onTier)
        }
        if (!playable) CantPlay(stream)
    }
}

internal fun playableHere(stream: Stream, settings: AppSettings, hasDebrid: Boolean) =
    stream.playable(hasDebrid, app.harbor.android.data.TorrentEngine.localAllowed(settings))

@Composable
private fun CantPlay(stream: Stream) = Text(
    if (stream.infoHash != null) "Torrent: enable Local P2P streaming or add a debrid account in Settings" else "Not playable in Harbor yet",
    color = Color(0xFFE57373), fontSize = 13.sp,
)

/** "⚡ Instant · 5.3 GB", then the formats as set on the Stream badges page, the flags and the addon. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceTags(item: RankedStream, settings: AppSettings, hasDebrid: Boolean) {
    val stream = item.stream
    val badges = shownBadges(stream, settings)
    val label = availabilityLabel(stream, hasDebrid)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val lead = listOfNotNull(label?.let { I18n.tr(it) }, sizeLabel(stream))
        if (lead.isNotEmpty()) Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (ready(label)) Icon(Icons.Rounded.Bolt, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
            Text(factLine(lead), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        }
        val middle = Modifier.align(Alignment.CenterVertically)
        val anime = LocalAnimeStreams.current
        if (settings.showDubBadge) streamDubSub(stream, anime)?.let { DubSubPill(it, 28.dp, middle) }
        if (anime && StreamBatch.fromBatch(stream)) BatchBadge(28.dp, middle)
        badges.filter { it != BadgeKind.NoLabel }.forEach { kind ->
            // Art you picked for a badge still shows.
            if (settings.badgeArt[kind.id] != null) FormatBadge(kind, 24.dp, middle)
            else Box(middle.clip(RoundedCornerShape(7.dp)).background(HarborColors.Elevated).padding(horizontal = 9.dp, vertical = 4.dp)) {
                Text(shortLabel(kind), color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        LibraryVerificationBadge(stream, 24.dp)
        RuleBadges(stream, settings, 24.dp)
        EditionChip(stream, 28.dp, middle, badges)
        flagsIn(stream).take(6).forEach { Text(it, fontSize = 17.sp, modifier = middle) }
        Row(middle, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val addon = item.addon.manifest
            AddonIcon(addon.id, addon.name, addon.logo, 18.dp, Modifier.size(18.dp), corner = 5.dp)
            NameText(addon.name, color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
        }
    }
}

@Composable
private fun QualitySwitch(byTier: Map<String, RankedStream>, current: String?, modifier: Modifier, onTier: (String) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(16.dp)).padding(4.dp)) {
        byTier.forEach { (tier, item) ->
            val on = tier == current
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) HarborColors.Ink else Color.Transparent)
                    .semantics { selected = on; role = Role.Tab }.clickable { onTier(tier) }.padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(tier, color = if (on) HarborColors.Canvas else HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(sizeLabel(item.stream)?.let { "\u2068$it\u2069" } ?: "–", color = if (on) HarborColors.Canvas.copy(alpha = 0.65f) else HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

/** "All sources 116" and the order they're listed in; [sort] null keeps the order from Settings. */
@Composable
internal fun CondensedListHead(count: Int, sort: String?, onSort: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("All sources", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("$count", color = HarborColors.InkSubtle, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)).clickable { open = true }
                    .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(Ranking.sourceSorts[sort] ?: "Default order", color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(open, onDismissRequest = { open = false }, containerColor = HarborColors.Elevated, shape = RoundedCornerShape(14.dp)) {
                (listOf<Pair<String?, String>>(null to "Default order") + Ranking.sourceSorts.toList()).forEach { (id, label) ->
                    DropdownMenuItem(
                        text = { Text(label, color = if (id == sort) HarborColors.Ink else HarborColors.InkMuted, fontWeight = if (id == sort) FontWeight.SemiBold else FontWeight.Medium) },
                        trailingIcon = { if (id == sort) Icon(Icons.Rounded.Check, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp)) },
                        onClick = { onSort(id); open = false },
                    )
                }
            }
        }
    }
}

/** One source: its quality, picture and sound, with Download and Play. Holding it opens its details. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun CondensedRow(
    item: RankedStream, settings: AppSettings, hasDebrid: Boolean, last: Boolean,
    onDetails: () -> Unit, onDownload: (RankedStream, () -> Unit) -> Unit, onPlay: () -> Unit,
) {
    val stream = item.stream
    val addon = item.addon.manifest
    val playable = playableHere(stream, settings, hasDebrid)
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
        Row(
            Modifier.fillMaxWidth().combinedClickable(
                onLongClickLabel = I18n.tr("Source details"), onLongClick = onDetails, onClick = { if (playable) onPlay() else onDetails() },
            ).padding(vertical = 12.dp).alpha(if (playable) 1f else 0.5f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.width(54.dp)) {
                val tier = tierOf(stream)
                if (tier != null) Text(tier, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                else AddonIcon(addon.id, addon.name, addon.logo, 32.dp, Modifier.size(32.dp), corner = 8.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (last) Text("Last played", color = HarborColors.Accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                val (heading, rest) = remember(stream) { rowHeading(stream, addon.name) }
                Text(
                    remember(heading) { isolateLatin(heading) },
                    color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val label = availabilityLabel(stream, hasDebrid)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (ready(label)) Icon(Icons.Rounded.Bolt, null, tint = HarborColors.Accent, modifier = Modifier.padding(top = 2.dp).size(13.dp))
                    val facts = listOfNotNull(label?.let { I18n.tr(it) }, sizeLabel(stream)) + rest + listOfNotNull(soundLabel(stream), Ranking.seeders(stream)?.takeIf { stream.p2p }?.let { I18n.tr("$it seeds") }, addon.name)
                    Text(factLine(facts), color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (settings.showFilename) stream.behaviorHints?.filename?.let {
                    Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val anime = LocalAnimeStreams.current
                val dub = if (settings.showDubBadge) streamDubSub(stream, anime) else null
                val batch = anime && StreamBatch.fromBatch(stream)
                val edition = remember(stream) { streamEdition(stream) }
                val rules = remember(stream, settings.badgeRules) { app.harbor.android.data.BadgePacks.matching(stream, settings.badgeRules).isNotEmpty() }
                if (dub != null || batch || edition != null || rules) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    dub?.let { DubSubPill(it, 22.dp, Modifier.align(Alignment.CenterVertically)) }
                    if (batch) BatchBadge(22.dp, Modifier.align(Alignment.CenterVertically))
                    RuleBadges(stream, settings, 18.dp)
                    EditionChip(stream, 22.dp, Modifier.align(Alignment.CenterVertically))
                }
            }
            DownloadButton(item, 42.dp, onDownload)
            if (playable) PickerButton(Icons.Rounded.PlayArrow, "Play", 42.dp, onClick = onPlay)
            else PickerButton(Icons.Rounded.Info, "Source details", 42.dp, onClick = onDetails)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp), content = content,
        )
    }
}

/** Everything the addon says of a source: its file name, formats and own text, with the link to copy. */
@Composable
internal fun SourceDetailsSheet(
    item: RankedStream, settings: AppSettings, hasDebrid: Boolean, onClose: () -> Unit,
    onDownload: (RankedStream, () -> Unit) -> Unit, onPlay: () -> Unit,
) {
    val stream = item.stream
    val clipboard = LocalClipboardManager.current
    val playable = playableHere(stream, settings, hasDebrid)
    SourceSheet(onClose) {
        Text("Source details", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        SourceTags(item, settings, hasDebrid)
        val title = releaseTitle(stream, item.addon.manifest.name)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(isolateLatin(title), color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            listOfNotNull(stream.name, stream.title, stream.description).joinToString("\n").trim().takeIf { it.isNotEmpty() && it != title }?.let {
                Text(isolateLatin(it), color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
        if (!playable) CantPlay(stream)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(onClick = { onClose(); onPlay() }, Modifier.weight(1f), enabled = playable) { Text("Play") }
            DownloadButton(item, 44.dp, onDownload)
            stream.url?.takeIf { stream.direct }?.let { url -> PickerButton(Icons.Rounded.ContentCopy, "Copy link") { clipboard.setText(AnnotatedString(url)) } }
        }
    }
}

/** One question of the filter sheet: its choices with how many sources each leaves. */
internal class FilterGroup(val label: String, val options: List<Triple<String, String, Int?>>, val value: String?, val onPick: (String?) -> Unit)

/** Every filter in one place, applied as you tap: the source mode, the addon and the formats. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourceFiltersSheet(groups: List<FilterGroup>, count: Int, active: Boolean, onClear: () -> Unit, onClose: () -> Unit) {
    SourceSheet(onClose) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Filters", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(if (count == 1) "1 source" else "$count sources", color = HarborColors.InkSubtle, fontSize = 14.sp)
        }
        groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(group.label, color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.options.forEach { (id, label, n) ->
                        val on = id == group.value
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(if (on) HarborColors.Ink else HarborColors.Elevated).semantics { selected = on }
                                .clickable { group.onPick(if (on) null else id) }.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(label, color = if (on) HarborColors.Canvas else HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                            n?.let { Text("$it", color = if (on) HarborColors.Canvas.copy(alpha = 0.65f) else HarborColors.InkSubtle, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HGhostButton(onClick = onClear, Modifier.weight(1f), enabled = active) { Text("Clear filters") }
            HButton(onClick = onClose, Modifier.weight(1f)) { Text("Done") }
        }
    }
}
