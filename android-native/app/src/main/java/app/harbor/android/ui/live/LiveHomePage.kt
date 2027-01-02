package app.harbor.android.ui.live

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.rounded.Replay
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.iptv.ChannelRail
import app.harbor.android.data.iptv.CountryCount
import app.harbor.android.data.iptv.GroupPrefs
import app.harbor.android.data.iptv.IptvChannel
import app.harbor.android.data.iptv.IptvLogic
import app.harbor.android.data.iptv.LiveGuide
import app.harbor.android.data.iptv.LiveHome
import app.harbor.android.data.iptv.LiveHomeContent
import app.harbor.android.data.iptv.LiveLineup
import app.harbor.android.data.iptv.LiveTv
import app.harbor.android.data.iptv.NowItem
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import app.harbor.android.ui.theme.solid

/** What the start page shows, worked out off the main thread and again each minute. */
@Composable
internal fun rememberLiveHome(lineup: LiveLineup, guide: LiveGuide, now: State<Long>): State<LiveHomeContent?> {
    val store = LiveTv.store
    val favorites by store.favorites.collectAsState()
    val stats by store.stats.collectAsState()
    val prefs by store.groupPrefs.collectAsState()
    val countries by store.countryPrefs.collectAsState()
    val minute = now.value / 60_000
    val index by produceState<LiveHome.Index?>(null, lineup) { value = withContext(Dispatchers.Default) { LiveHome.index(lineup) } }
    return produceState<LiveHomeContent?>(null, index, guide, minute, favorites, stats, prefs, countries) {
        val i = index ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val id = lineup.sourceId
            LiveHome.build(i, guide, System.currentTimeMillis(), id, LiveTv.favoriteChannels(lineup, favorites), stats, prefs[id] ?: GroupPrefs(), countries[id].orEmpty())
        }
    }
}

/** live-home.tsx */
@Composable
internal fun LiveHomePage(lineup: LiveLineup, now: State<Long>, wide: Boolean, onPlay: (IptvChannel) -> Unit, onOpenCategory: (String) -> Unit) {
    val guide by LiveTv.guide.collectAsState()
    val content by rememberLiveHome(lineup, guide, now)
    val home = content ?: return LiveSkeleton(LiveMode.Home)
    val chosen by LiveTv.store.countryPrefs.collectAsState()
    val side = if (wide) 24.dp else 16.dp
    val card = if (wide) 300.dp else 248.dp
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp + LocalBarInset.current), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        if (home.spotlight.isNotEmpty()) item(key = "hero") {
            Row(Modifier.padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                val low = LocalConfiguration.current.screenHeightDp < 480
                Hero(home.spotlight, now, if (wide) 400.dp else if (low) 210.dp else 268.dp, wide, Modifier.weight(0.6f), onPlay)
                // Beside the hero where there's room, as on PC. A phone's hero already swipes through these.
                if (wide) MoreOnNow(home.spotlight, Modifier.weight(0.4f), onPlay)
            }
        }
        if (home.guide.isNotEmpty()) item(key = "guide") {
            Rail("On now", side) { items(home.guide, key = { it.channel.id }) { GuideCard(it, Modifier.width(if (wide) 300.dp else 270.dp), onPlay) } }
        }
        items(home.rails, key = { "r:" + it.key }) { ChannelRow(it, guide, now, side, card, onPlay, onOpenCategory) }
        if (home.countries.size >= 2) item(key = "countries") { CountryBar(home.countries, chosen[lineup.sourceId].orEmpty(), lineup.sourceId, side) }
        items(home.categoryRails, key = { "c:" + it.key }) { ChannelRow(it, guide, now, side, card, onPlay, onOpenCategory) }
    }
}

@Composable
private fun Rail(title: String, side: Dp, flag: String? = null, onTitle: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.padding(horizontal = side - 6.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = onTitle != null) { onTitle?.invoke() }.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            flag?.let { IptvLogic.flagUrl(it) }?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(26.dp, 17.dp).clip(RoundedCornerShape(3.dp))) }
            Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (onTitle != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun ChannelRow(rail: ChannelRail, guide: LiveGuide, now: State<Long>, side: Dp, card: Dp, onPlay: (IptvChannel) -> Unit, onOpen: (String) -> Unit) {
    Rail(rail.title, side, rail.flag, rail.group?.let { g -> { onOpen(g) } }) {
        items(rail.channels, key = { it.id }) { ch ->
            val item = remember(ch, guide, now.value / 60_000) { NowItem(ch, guide.now(ch, now.value)) }
            NowCard(item, now.value, Modifier.width(card), onPlay)
        }
    }
}

private val HeroShade get() = Brush.verticalGradient(0f to Color.Transparent, 0.45f to HarborColors.Canvas.copy(alpha = 0.35f), 1f to HarborColors.Canvas)

/** live-hero.tsx: what's on your own channels, turning every nine seconds, the one in view playing without sound. */
@Composable
private fun Hero(items: List<NowItem>, now: State<Long>, height: Dp, wide: Boolean, modifier: Modifier, onPlay: (IptvChannel) -> Unit) {
    val pager = rememberPagerState { items.size }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(pager.settledPage, playing, items.size) {
        if (playing || items.size < 2) return@LaunchedEffect
        delay(9_000)
        if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.settledPage + 1) % items.size)
    }
    Box(modifier.fillMaxWidth().height(height).glass(RoundedCornerShape(12.dp), HarborColors.Surface)) {
        HorizontalPager(pager, key = { items.getOrNull(it)?.channel?.id ?: it }) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            HeroPage(item, now.value, wide, page == pager.settledPage, { playing = it }) { onPlay(item.channel) }
        }
        if (items.size > 1) Row(Modifier.align(Alignment.TopEnd).padding(if (wide) 22.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == pager.currentPage) 22.dp else 11.dp, 5.dp).clip(CircleShape)
                        .background(if (i == pager.currentPage) HarborColors.Ink else HarborColors.InkMuted.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

@Composable
private fun HeroPage(item: NowItem, now: Long, wide: Boolean, inView: Boolean, onPlaying: (Boolean) -> Unit, onClick: () -> Unit) {
    val art = rememberLiveArt(item.channel, item.artKey)
    val current = item.now.current
    var broken by remember(item.channel.id) { mutableStateOf(setOf<String>()) }
    val picture = listOfNotNull(art?.background, current?.iconUrl).firstOrNull { it !in broken }
    Box(Modifier.fillMaxSize().clickable(onClick = onClick)) {
        if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop, onError = { broken = broken + picture }, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(bottom = 60.dp), contentAlignment = Alignment.Center) {
            ChannelLogo(item.channel.logo, Modifier.width(if (wide) 200.dp else 130.dp).height(if (wide) 130.dp else 76.dp), if (wide) 90.dp else 60.dp)
        }
        if (inView) LivePreview(item.channel, afterMs = 1_500, onPlaying = onPlaying)
        Box(Modifier.fillMaxSize().background(HeroShade))
        if (picture != null && !item.channel.logo.isNullOrBlank()) Box(
            Modifier.padding(if (wide) 20.dp else 14.dp).height(if (wide) 46.dp else 36.dp).clip(RoundedCornerShape(8.dp)).background(HarborColors.Canvas.copy(alpha = 0.85f)).padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center,
        ) { AsyncImage(item.channel.logo, null, modifier = Modifier.widthIn(max = 92.dp).height(if (wide) 27.dp else 21.dp)) }
        Column(Modifier.align(Alignment.BottomStart).padding(if (wide) 30.dp else 18.dp).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LiveBadge()
                current?.let { timeLeft(it.endMs, now) }?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.Replay, null, tint = HarborColors.Ink, modifier = Modifier.size(15.dp))
                        Text(it, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Text(
                current?.title ?: art?.name ?: item.channel.name, color = HarborColors.Ink, fontSize = if (wide) 36.sp else 24.sp, lineHeight = if (wide) 40.sp else 28.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(listOfNotNull(item.channel.name, item.channel.group).joinToString(" · "), color = HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        item.now.progress?.let { p ->
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.35f))) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(5.dp).background(LiveRed))
            }
        }
    }
}

/** The solid red LIVE of the hero and the poster picks. */
@Composable
internal fun LiveBadge(small: Boolean = false) {
    Box(Modifier.clip(RoundedCornerShape(if (small) 4.dp else 6.dp)).background(LiveRed).padding(horizontal = if (small) 6.dp else 9.dp, vertical = if (small) 2.dp else 4.dp)) {
        Text("LIVE", color = Color.White, fontSize = if (small) 9.5.sp else 11.sp, lineHeight = if (small) 12.sp else 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp, maxLines = 1)
    }
}

/** more-on-now.tsx */
@Composable
private fun MoreOnNow(items: List<NowItem>, modifier: Modifier, onPlay: (IptvChannel) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("On now", color = HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium, fontStyle = FontStyle.Italic)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.channel.id }) { item ->
                val art = rememberLiveArt(item.channel, item.artKey)
                var broken by remember(item.channel.id) { mutableStateOf(setOf<String>()) }
                val picture = listOfNotNull(art?.poster, item.now.current?.iconUrl).firstOrNull { it !in broken }
                Column(Modifier.width(164.dp).clickable { onPlay(item.channel) }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).glass(RoundedCornerShape(10.dp), HarborColors.Elevated), contentAlignment = Alignment.Center) {
                        if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop, onError = { broken = broken + picture }, modifier = Modifier.fillMaxSize())
                        else ChannelLogo(item.channel.logo, Modifier.width(112.dp).height(90.dp), 34.dp)
                        Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { LiveBadge(small = true) }
                    }
                    Text(
                        item.now.current?.title ?: art?.name ?: item.channel.name, color = HarborColors.Ink, fontSize = 12.5.sp, lineHeight = 17.sp,
                        fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** guide-card.tsx */
@Composable
private fun GuideCard(item: NowItem, modifier: Modifier, onPlay: (IptvChannel) -> Unit) {
    val context = LocalContext.current
    val ch = item.channel
    Column(
        modifier.height(132.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated, HarborColors.EdgeSoft).clickable { onPlay(ch) }.padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp, 28.dp).glass(RoundedCornerShape(4.dp), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                ChannelLogo(ch.logo, Modifier.fillMaxSize().padding(4.dp), 14.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(LiveRed))
                Text("LIVE", color = LiveRed, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            Text(
                listOfNotNull(channelNumber(ch), ch.name).joinToString("  "), color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End, modifier = Modifier.weight(1f),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(item.now.current?.title ?: ch.name, color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.now.progress?.let { LiveProgress(it) }
        }
        val next = item.now.next
        Text(
            if (next != null) trf("Next {time}", "time" to clockTime(context, next.startMs)) + " · " + next.title else ch.group ?: "Live",
            color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** now-card.tsx */
@Composable
internal fun NowCard(item: NowItem, now: Long, modifier: Modifier, onPlay: (IptvChannel) -> Unit) {
    val ch = item.channel
    val art = rememberLiveArt(ch, item.artKey)
    var broken by remember(ch.id) { mutableStateOf(setOf<String>()) }
    val picture = listOfNotNull(art?.background, item.now.current?.iconUrl).firstOrNull { it !in broken }
    Box(modifier.aspectRatio(16f / 9f).glass(RoundedCornerShape(10.dp), HarborColors.Elevated, HarborColors.EdgeSoft).clickable { onPlay(ch) }) {
        if (picture != null) AsyncImage(picture, null, contentScale = ContentScale.Crop, onError = { broken = broken + picture }, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(bottom = 34.dp), contentAlignment = Alignment.Center) { ChannelLogo(ch.logo, Modifier.width(120.dp).height(56.dp), 32.dp) }
        Box(Modifier.fillMaxSize().background(HeroShade))
        LiveTag(Modifier.padding(10.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                channelNumber(ch)?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 11.5.sp, maxLines = 1) }
                if (picture != null && !ch.logo.isNullOrBlank()) AsyncImage(ch.logo, null, modifier = Modifier.widthIn(max = 52.dp).height(16.dp))
                NameText(ch.name, color = HarborColors.InkMuted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                item.now.current?.title ?: art?.name ?: ch.group ?: "Live channel", color = HarborColors.Ink, fontSize = 14.5.sp, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            item.now.progress?.let { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiveProgress(p, Modifier.weight(1f))
                    item.now.current?.let { timeLeft(it.endMs, now) }?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
    }
}

/** country-bar.tsx */
@Composable
private fun CountryBar(countries: List<CountryCount>, selected: List<String>, sourceId: String, side: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Public, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
            Text("BROWSE BY COUNTRY", color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "all") { CountryChip("All", null, selected.isEmpty()) { LiveTv.store.clearCountries(sourceId) } }
            items(countries, key = { it.country.code }) { c -> CountryChip(app.harbor.android.i18n.I18n.country(c.country.code, c.country.name), c, c.country.code in selected) { LiveTv.store.toggleCountry(sourceId, c.country.code) } }
        }
    }
}

@Composable
private fun CountryChip(label: String, country: CountryCount?, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(40.dp).solid(CircleShape, if (on) HarborColors.Solid else HarborColors.Elevated).border(1.dp, if (on) Color.Transparent else HarborColors.EdgeSoft, CircleShape)
            .clickable(onClick = onClick).padding(start = 10.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val flag = country?.let { IptvLogic.flagUrl(it.country.code) }
        when {
            flag != null -> AsyncImage(flag, null, contentScale = ContentScale.Crop, modifier = Modifier.size(26.dp, 18.dp).clip(RoundedCornerShape(3.dp)))
            country != null -> Text(country.country.short, color = if (on) HarborColors.OnSolid else HarborColors.InkSubtle, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            else -> Icon(Icons.Outlined.Public, null, tint = if (on) HarborColors.OnSolid else HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
        }
        Text(label, color = if (on) HarborColors.OnSolid else HarborColors.InkMuted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        country?.let { Text(count(it.count), color = if (on) HarborColors.OnSolid.copy(alpha = 0.65f) else HarborColors.InkSubtle, fontSize = 11.5.sp) }
    }
}
