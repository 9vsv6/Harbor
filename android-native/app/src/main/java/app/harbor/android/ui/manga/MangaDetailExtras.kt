package app.harbor.android.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.manga.MANGA_COLLECTIONS
import app.harbor.android.data.manga.MangaAdaptation
import app.harbor.android.data.manga.MangaApi
import app.harbor.android.data.manga.MangaSources
import app.harbor.android.data.manga.MangaUpdatesInfo
import app.harbor.android.data.manga.MangaUpdatesRelated
import app.harbor.android.data.manga.SimilarManga
import app.harbor.android.data.manga.badgeAssetForCollection
import app.harbor.android.data.manga.collectionCover
import app.harbor.android.data.manga.makePortableMangaId
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val Card = RoundedCornerShape(16.dp)

@Composable
private fun SectionTitle(text: String) = Text(text, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)

/** The height of the buttons under the title. */
internal val MANGA_ACTION = 48.dp

/** The round buttons under the title; [on] colours one. */
@Composable
internal fun MangaRoundButton(icon: androidx.compose.ui.graphics.painter.Painter, label: String, on: Boolean = false, text: String? = null, onClick: () -> Unit) {
    Box(
        Modifier.size(MANGA_ACTION).clip(CircleShape).background(if (on) HarborColors.Accent.copy(alpha = 0.2f) else HarborColors.Elevated)
            .border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (text != null) NameText(text, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        else Icon(icon, label, tint = if (on) HarborColors.Accent else HarborColors.Ink, modifier = Modifier.size(20.dp))
    }
}

/** One line of the page's ⋯ menu. */
internal class MangaAction(val icon: ImageVector, val label: String, val on: Boolean = false, val enabled: Boolean = true, val run: () -> Unit)

/** What isn't needed every time: a sheet on phones, a menu at the button on tablets, as on a title's page. */
@Composable
internal fun MangaMoreButton(title: String, actions: List<MangaAction>) {
    var open by remember { mutableStateOf(false) }
    val tablet = app.harbor.android.ui.tabletLayout()
    val rows: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { height ->
        actions.forEach { a ->
            app.harbor.android.ui.HeroMenuItem(a.label, a.on, enabled = a.enabled, icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(a.icon), height = height) { open = false; a.run() }
        }
    }
    Box {
        MangaRoundButton(androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Rounded.MoreHoriz), "More actions") { open = true }
        if (tablet) app.harbor.android.ui.HeroOverflowMenu(open, { open = false }) { rows(40.dp) }
    }
    if (open && !tablet) app.harbor.android.ui.PhoneActionSheet(title, { open = false }) { rows(48.dp) }
}

/** "The anime adaptation covers …" (PC anime-coverage.tsx). */
@Composable
private fun Coverage(start: String?, end: String?) {
    val lead = if (start == null) "The anime adaptation runs through " else if (end != null) "The anime adaptation covers " else "The anime adaptation starts at "
    androidx.compose.material3.Text(
        buildAnnotatedString {
            val strong = SpanStyle(color = HarborColors.Ink, fontWeight = FontWeight.SemiBold)
            append(lead)
            withStyle(strong) { append(start ?: end.orEmpty()) }
            if (start != null && end != null) { append(" through "); withStyle(strong) { append(end) } }
            append(".")
        },
        color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp,
    )
}

private fun formatName(format: String?) = when (format) {
    null -> "Anime"; "TV" -> "TV Series"; "TV_SHORT" -> "TV Short"; "MOVIE" -> "Movie"; "SPECIAL" -> "Special"; "MUSIC" -> "Music"
    else -> format.replace('_', ' ')
}

/**
 * The anime made from this manga, and where it stops (PC manga-extras.tsx MangaAdaptationCard). [upTo] is the last
 * chapter it covers; MangaUpdates' own wording, often long, opens with a tap.
 */
@Composable
internal fun MangaAdaptationCard(
    anime: MangaAdaptation?, start: String?, end: String?, upTo: String?, nextLabel: String?,
    onWatch: (MangaAdaptation) -> Unit, onReadNext: (() -> Unit)?,
) {
    val covered = start != null || end != null
    if (anime == null && !covered) return
    var open by rememberSaveable(start, end) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Anime Adaptation")
        Column(
            Modifier.fillMaxWidth().clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                anime?.cover?.let { AsyncImage(it, null, Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    anime?.let { a ->
                        NameText(a.title, color = HarborColors.Ink, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            a.score?.let {
                                Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(13.dp))
                                Text(String.format(java.util.Locale.US, "%.1f", it), color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            val facts = listOfNotNull(app.harbor.android.i18n.I18n.tr(formatName(a.format)), a.year?.toString(), a.episodes?.let { if (it == 1) "1 episode" else "$it episodes" })
                            Text((if (a.score != null) "· " else "") + facts.joinToString(" · "), color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (covered) {
                        if (upTo == null) Coverage(start, end)
                        else Row(Modifier.clip(RoundedCornerShape(6.dp)).clickable { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Covers up to chapter $upTo", color = HarborColors.InkMuted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Icon(Icons.Rounded.ExpandMore, if (open) "Show less" else "Show more", tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f))
                        }
                    }
                }
            }
            if (open && covered && upTo != null) Coverage(start, end)
            val button = Modifier.height(42.dp).clip(CircleShape)
            if (anime != null || onReadNext != null && nextLabel != null) Row(Modifier.widthIn(max = 420.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                anime?.let { a ->
                    Row(
                        Modifier.weight(1f).then(button).background(HarborColors.Ink).clickable { onWatch(a) }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Canvas, modifier = Modifier.size(19.dp))
                        Text("Watch", color = HarborColors.Canvas, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (onReadNext != null && nextLabel != null) Box(
                    Modifier.weight(1f).then(button).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape).clickable(onClick = onReadNext).padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Read Ch. $nextLabel", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(items: List<String>, cap: Int) {
    var all by remember(items) { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (if (all) items else items.take(cap)).forEach { Chip(it) }
        if (items.size > cap) Text(
            if (all) "Show less" else "+${items.size - cap} more", color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(CircleShape).clickable { all = !all }.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun Chip(text: String) = Text(
    text, color = HarborColors.InkMuted, fontSize = 12.sp,
    modifier = Modifier.clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.EdgeSoft, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
)

@Composable
private fun Block(label: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
    Text(label.uppercase(), color = HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 5.dp))
    content()
}

/** MangaUpdates' facts: the score and genres, the rest a tap away (PC mangaupdates-info.tsx MangaUpdatesSection). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MangaAboutCard(info: MangaUpdatesInfo, title: String?, altTitle: String?, onOpenManga: (String) -> Unit) {
    var open by rememberSaveable(info.seriesId) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    val status = info.status?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
    val facts = listOfNotNull(info.type, status, info.latestChapter?.let { "Ch. $it" })
    val alts = remember(info, title, altTitle) {
        val own = listOfNotNull(title, altTitle, info.title).mapTo(HashSet()) { it.trim().lowercase() }
        info.altTitles.filter { it.isNotBlank() && own.add(it.trim().lowercase()) }
    }
    if (info.rating == null && facts.isEmpty() && info.genres.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("About this series")
        Column(Modifier.fillMaxWidth().clip(Card).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, Card)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        info.rating?.let {
                            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                                Text(String.format(java.util.Locale.US, "%.2f", it), color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                Text("/ 10", color = HarborColors.InkSubtle, fontSize = 12.sp)
                            }
                        }
                        facts.forEach { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically)) }
                    }
                    val votes = listOfNotNull(info.ratingVotes?.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%,d votes", it) }, info.rankYear?.let { "Rank #$it this year" })
                    if (votes.isNotEmpty()) Text(votes.joinToString(" · "), color = HarborColors.InkSubtle, fontSize = 12.sp)
                    if (info.genres.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { info.genres.take(10).forEach { Chip(it) } }
                }
                Icon(Icons.Rounded.ExpandMore, if (open) "Show less" else "Show more", tint = HarborColors.InkSubtle, modifier = Modifier.size(24.dp).rotate(if (open) 180f else 0f))
            }
            if (open) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val more = listOfNotNull(
                    info.year?.let { "Year" to it }, info.completed?.let { "Completed" to if (it) "Yes" else "No" }, info.licensed?.let { "Licensed" to if (it) "Yes" else "No" },
                )
                if (more.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    more.forEach { (label, value) ->
                        Column {
                            Text(label, color = HarborColors.InkSubtle, fontSize = 11.5.sp)
                            Text(value, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (info.categories.isNotEmpty()) Block("Categories") { Chips(info.categories, 8) }
                if (info.authors.isNotEmpty() || info.publishers.isNotEmpty()) Block("Creators") {
                    info.authors.forEach { a ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            NameText(a.name, color = HarborColors.Ink, fontSize = 14.sp)
                            Text(a.role, color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                        }
                    }
                    if (info.publishers.isNotEmpty()) NameText("Published by ${info.publishers.joinToString(", ")}", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (alts.isNotEmpty()) Block("Also known as") {
                    var all by remember(alts) { mutableStateOf(false) }
                    (if (all) alts else alts.take(3)).forEach { NameText(it, color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp) }
                    if (alts.size > 3) Text(if (all) "Show less" else "+${alts.size - 3} more", color = HarborColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { all = !all }.padding(vertical = 4.dp))
                }
                SeriesBlock("Related series", info.related, onOpenManga)
                SeriesBlock("Readers also recommend", info.recommendations, onOpenManga)
                if (info.url.startsWith("https://")) Row(
                    Modifier.clip(CircleShape).background(HarborColors.Elevated).clickable { runCatching { uri.openUri(info.url) } }.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NameText("MangaUpdates", color = HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.OpenInNew, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun SeriesBlock(label: String, items: List<MangaUpdatesRelated>, onOpenManga: (String) -> Unit) {
    if (items.isEmpty()) return
    Block(label) {
        Column {
            items.take(8).forEach { item ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpenManga(makePortableMangaId(item.title)) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NameText(item.title, color = HarborColors.Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    item.relation?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1) }
                }
            }
        }
    }
}

/** What this manga's readers also liked (PC MangaRecommendedRail). */
@Composable
internal fun MangaSimilarRail(items: List<SimilarManga>, onOpenManga: (String) -> Unit) {
    if (items.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle("Recommended") }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.title }) { m ->
                Column(Modifier.width(108.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpenManga(makePortableMangaId(m.title)) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MangaCoverImage(m.cover, null, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
                    NameText(m.title, color = HarborColors.Ink, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Marks the last chapter the anime adapts. */
@Composable
internal fun AnimeEndsTag() = Row(
    Modifier.clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.13f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.3f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    Icon(Icons.Rounded.Tv, null, tint = HarborColors.Accent, modifier = Modifier.size(11.dp))
    Text("Anime ends", color = HarborColors.Accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** The curated rankings behind the "#24" button (PC top-manga-modal.tsx). */
@Composable
internal fun TopMangaSheet(onOpenManga: (String) -> Unit, onClose: () -> Unit) {
    var active by rememberSaveable { mutableStateOf(MANGA_COLLECTIONS.first().id) }
    val collection = MANGA_COLLECTIONS.first { it.id == active }
    app.harbor.android.ui.profile.ProfileModal("Top Manga", onClose) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MANGA_COLLECTIONS.forEach { FilterPill(it.name, active = it.id == active) { active = it.id } }
        }
        androidx.compose.runtime.key(active) {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(collection.titles, key = { _, t -> t }) { i, title ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onOpenManga(makePortableMangaId(title)) }.padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("#${i + 1}", color = HarborColors.InkSubtle, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(34.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        MangaCoverImage(collectionCover(title), null, Modifier.size(42.dp, 62.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            NameText(title, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(collection.badge, color = HarborColors.InkSubtle, fontSize = 12.sp, maxLines = 1)
                        }
                        badgeAssetForCollection(collection.id)?.let { AsyncImage(it, null, Modifier.size(22.dp)) }
                    }
                }
            }
        }
    }
}

/** The same manga on your other sources (PC collections/manga-match-picker.tsx). */
@Composable
internal fun FindOnSourcesSheet(name: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf(name) }
    var hits by remember { mutableStateOf<List<MangaApi.SearchGroup>?>(null) }
    val hasSource = remember { MangaSources.hasAnySource() }
    LaunchedEffect(query) {
        val q = query.trim()
        if (!hasSource || q.length < 2) { hits = emptyList(); return@LaunchedEffect }
        if (hits != null) delay(700)
        hits = null
        // Some sources find nothing for "Tokyo Ghoul:re" but answer to what is before the colon.
        val short = q.substringBefore(':').trim()
        hits = MangaApi.searchGrouped(q).ifEmpty { if (short.length >= 2 && short != q) MangaApi.searchGrouped(short) else emptyList() }
    }
    app.harbor.android.ui.profile.ProfileModal("Find on your sources", onClose) {
        app.harbor.android.ui.profile.ProfileTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Search your manga sources", singleLine = true, leading = Icons.Rounded.Search)
        val found = hits
        when {
            !hasSource -> Text("Add a manga source first, then pick the matching copy here.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 20.dp))
            found == null -> Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = HarborColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Text("Searching your sources…", color = HarborColors.InkMuted, fontSize = 14.sp)
            }
            found.isEmpty() -> Text("No match on your sources. Try another spelling above.", color = HarborColors.InkMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 20.dp))
            else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                found.forEach { group ->
                    item(key = "g:${group.sourceId}") { NameText(group.name, color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)) }
                    items(group.items.take(6)) { m ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(m.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MangaCoverImage(m.cover, null, Modifier.size(42.dp, 60.dp).clip(RoundedCornerShape(8.dp)), headers = m.headers)
                            Column(Modifier.weight(1f)) {
                                NameText(m.title, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                m.author?.takeIf { it.isNotBlank() }?.let { NameText(it, color = HarborColors.InkMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
        }
    }
}
