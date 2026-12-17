package app.harbor.android.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.EmptyState
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.Loading
import app.harbor.android.ui.MidwinterTree
import app.harbor.android.ui.XfDoorGradientBottom
import app.harbor.android.ui.XfDoorInk
import app.harbor.android.ui.XfDoorInnerBorder
import app.harbor.android.ui.XfDoorSelectedBorder
import app.harbor.android.ui.XfGold
import app.harbor.android.ui.XfSurface
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Harbor PC's Midwinter seasonal experience rendered in Big Picture style for Android TV:
 * ambient backdrop reacting to the focused film, gutter-aligned poster rails in PC's exact
 * section order, Advent calendar, interactive Movie-Night Planner, and remote hint bar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvMidwinterScreen(
    repository: Repository,
    onBack: () -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val context = LocalContext.current
    val loaded by produceState<MidwinterData?>(null) {
        value = withContext(Dispatchers.IO) { Midwinter.load(context) }
    }
    val screenH = LocalConfiguration.current.screenHeightDp.toFloat()
    val unit = (screenH / 540f).coerceIn(0.8f, 2.2f)
    val today = remember { LocalDate.now() }
    val myList by repository.myList.collectAsState()
    val data = loaded
    val pick = remember(data, today) { data?.let { Midwinter.todayPick(it, today) } }
    var focusedMeta by remember(pick?.id) { mutableStateOf(pick) }
    val listState = rememberLazyListState()
    val heroFocus = remember { FocusRequester() }

    CompositionLocalProvider(LocalUnit provides unit) {
        Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
            TvAmbient(focusedMeta ?: pick)
            if (data == null) {
                Loading()
                return@Box
            }
            if (data.isEmpty) {
                EmptyState("Midwinter couldn't load.", "Try again in a moment.")
                return@Box
            }

            val pageScroll = with(LocalDensity.current) {
                remember(unit) { tvPageScroll((100 * unit).dp.toPx(), (48 * unit).dp.toPx()) }
            }
            val openDoors = remember(data.advent.size, today) {
                Midwinter.adventDoorsOpen(data.advent.size, today)
            }
            var moodIndex by remember { mutableIntStateOf(if (data.moods.size > 1) 1 else 0) }
            var timeChoice by remember { mutableIntStateOf(2) }
            var planIndex by remember { mutableIntStateOf(0) }
            val currentMood = data.moods.getOrNull(moodIndex)
            val plans = remember(currentMood, timeChoice) {
                val candidates = currentMood?.metas.orEmpty()
                val maxMin = Midwinter.NIGHT_TIME_OPTIONS.getOrElse(timeChoice) { 240 }
                Midwinter.nightPlans(candidates, maxMin, Midwinter.nightPlanCount(timeChoice))
            }
            val activePlan = plans.getOrNull(planIndex % maxOf(1, plans.size)).orEmpty()
            val classics = remember(data) { data.row("classics") }
            val family = remember(data) { data.row("family") }
            val shows = remember(data) { data.shows.ifEmpty { data.row("series") } }

            CompositionLocalProvider(LocalBringIntoViewSpec provides pageScroll) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = TvInsets.BarHeight + u(10f), bottom = u(72f)),
                    verticalArrangement = Arrangement.spacedBy(u(22f)),
                ) {
                    item(key = "midwinter-hero") {
                        TvMidwinterHero(
                            pick = pick,
                            inList = pick != null && myList.any { it.id == pick.id },
                            heroFocus = heroFocus,
                            onFocus = { if (pick != null) focusedMeta = pick },
                            onOpen = { pick?.let(onOpen) },
                            onToggleList = { pick?.let(repository::toggleMyList) },
                        )
                        LaunchedEffect(Unit) { runCatching { heroFocus.requestFocus() } }
                    }

                    if (data.advent.isNotEmpty()) {
                        item(key = "midwinter-advent") {
                            TvAdventRow(
                                advent = data.advent,
                                openDoors = openDoors,
                                today = today,
                                onFocus = { focusedMeta = it },
                                onOpen = onOpen,
                            )
                        }
                    }

                    if (data.moods.isNotEmpty()) {
                        item(key = "midwinter-planner") {
                            TvNightPlannerRow(
                                moods = data.moods.map { it.label },
                                selectedMood = moodIndex,
                                onSelectMood = { moodIndex = it; planIndex = 0 },
                                selectedTime = timeChoice,
                                onSelectTime = { timeChoice = it; planIndex = 0 },
                                plan = activePlan,
                                canShuffle = plans.size > 1,
                                onShuffle = { planIndex++ },
                                onFocus = { focusedMeta = it },
                                onOpen = onOpen,
                            )
                        }
                    }

                    if (classics.isNotEmpty()) {
                        item(key = "midwinter-classics") {
                            TvMidwinterPosterRow("Christmas classics", classics, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    if (data.creators.isNotEmpty()) {
                        val creatorMetas = data.creators.flatMap { it.items }.distinctBy { it.id }
                        item(key = "midwinter-creators") {
                            TvMidwinterPosterRow("Behind the Christmas classics", creatorMetas, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    data.collections.forEach { row ->
                        item(key = "midwinter-col-${row.id}") {
                            TvMidwinterPosterRow(row.title, row.metas, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    data.stars.forEach { star ->
                        item(key = "midwinter-star-${star.name}") {
                            TvMidwinterPosterRow("Familiar faces · ${star.name}", star.items, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    if (data.postcards.isNotEmpty()) {
                        item(key = "midwinter-postcards") {
                            TvMidwinterPosterRow(
                                "Postcards from Christmas",
                                data.postcards.map { it.second },
                                onFocus = { focusedMeta = it },
                                onOpen = onOpen,
                            )
                        }
                    }

                    if (data.carols.isNotEmpty()) {
                        item(key = "midwinter-carols") {
                            TvMidwinterPosterRow(
                                "One story, four Christmases",
                                data.carols,
                                onFocus = { focusedMeta = it },
                                onOpen = onOpen,
                            )
                        }
                    }

                    if (family.isNotEmpty()) {
                        item(key = "midwinter-family") {
                            TvMidwinterPosterRow("Family night", family, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    if (shows.isNotEmpty()) {
                        item(key = "midwinter-shows") {
                            TvMidwinterPosterRow("Christmas series", shows, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }

                    if (data.specials.isNotEmpty()) {
                        item(key = "midwinter-specials") {
                            TvMidwinterPosterRow("Short & sweet", data.specials, onFocus = { focusedMeta = it }, onOpen = onOpen)
                        }
                    }
                }
            }
            HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
        }
    }
}

@Composable
private fun TvMidwinterHero(
    pick: Meta?,
    inList: Boolean,
    heroFocus: FocusRequester,
    onFocus: () -> Unit,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = TvInsets.Gutter)
            .widthIn(max = u(540f)),
        verticalArrangement = Arrangement.spacedBy(u(10f)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(10f))) {
            MidwinterTree(Modifier.size(u(34f)))
            Column {
                Text("HARBOR", color = XfGold, fontSize = s(7.5f), fontWeight = FontWeight.Bold, letterSpacing = s(1.8f))
                Text("Midnight Christmas", color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = s(16f))
            }
        }
        if (pick != null) {
            Text("TODAY'S PICK", color = XfGold, fontSize = s(7.5f), fontWeight = FontWeight.SemiBold, letterSpacing = s(1.4f))
            Text(pick.name, color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = s(24f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(pick.releaseInfo, pick.runtime, pick.imdbRating?.let { "IMDb $it" }).joinToString(" · ")
            if (facts.isNotEmpty()) {
                Text(facts, color = HarborColors.InkMuted, fontSize = s(10f), fontWeight = FontWeight.Medium)
            }
            Text("Films and shows for the coziest nights of the year.", color = HarborColors.InkMuted, fontSize = s(9.5f))
            Row(horizontalArrangement = Arrangement.spacedBy(u(10f)), verticalAlignment = Alignment.CenterVertically) {
                TvMidwinterActionButton(
                    label = "View details",
                    primary = true,
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    modifier = Modifier.focusRequester(heroFocus),
                    onFocused = onFocus,
                    onClick = onOpen,
                )
                TvMidwinterActionButton(
                    label = if (inList) "Saved to watchlist" else "Add to watchlist",
                    primary = false,
                    icon = if (inList) Icons.Rounded.Check else Icons.Rounded.BookmarkBorder,
                    onFocused = onFocus,
                    onClick = onToggleList,
                )
            }
        }
    }
}

@Composable
private fun TvMidwinterActionButton(
    label: String,
    primary: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(6f))
    val bg = when {
        focused -> Color.White
        primary -> HarborColors.Ink.copy(alpha = 0.92f)
        else -> XfSurface.copy(alpha = 0.9f)
    }
    val fg = if (focused || primary) HarborColors.Canvas else HarborColors.Ink
    Row(
        modifier
            .clip(shape)
            .background(bg)
            .border(if (focused) u(1.5f) else 1.dp, if (focused) Color.White else HarborColors.EdgeSoft, shape)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(14f), vertical = u(8f)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(u(6f)),
    ) {
        Text(label, color = fg, fontSize = s(10f), fontWeight = FontWeight.SemiBold)
        Icon(icon, null, tint = fg, modifier = Modifier.size(u(12f)))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvAdventRow(
    advent: List<Meta>,
    openDoors: Int,
    today: LocalDate,
    onFocus: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val px = with(LocalDensity.current) { TvInsets.Gutter.toPx() }
    val todayDay = if (today.monthValue == 12) today.dayOfMonth else -1
    val dateFmt = remember(I18n.code) { DateTimeFormatter.ofPattern("d MMMM", I18n.locale) }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle("Advent calendar · $openDoors / 24")
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(px) { startAligned(px) }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)),
                horizontalArrangement = Arrangement.spacedBy(u(12f)),
            ) {
                itemsIndexed(advent, key = { idx, m -> "advent-$idx-${m.id}" }) { idx, meta ->
                    val day = idx + 1
                    val unlocked = day <= openDoors
                    val isToday = day == todayDay
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val shape = RoundedCornerShape(u(3f))
                    val lockedLabel = "Opens on ${LocalDate.of(today.year, 12, day).format(dateFmt)}"
                    Box(
                        Modifier
                            .width(u(68f))
                            .height(u(79f))
                            .then(if (unlocked) Modifier else Modifier.alpha(0.55f))
                            .clip(shape)
                            .background(HarborColors.Surface)
                            .border(
                                width = if (focused) u(2f) else 1.dp,
                                color = when {
                                    focused -> Color.White
                                    isToday -> XfDoorSelectedBorder
                                    else -> HarborColors.EdgeSoft
                                },
                                shape = shape,
                            )
                            .onFocusChanged { if (it.isFocused && unlocked) onFocus(meta) }
                            .clickable(interactionSource = source, indication = null, enabled = unlocked) { onOpen(meta) }
                            .semantics {
                                contentDescription = if (unlocked) "Door $day: ${meta.name}" else lockedLabel
                            },
                    ) {
                        if (unlocked) {
                            AsyncImage(
                                model = meta.poster,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to XfDoorGradientBottom)),
                            )
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .padding(u(3f))
                                    .border(1.dp, XfDoorInnerBorder),
                            )
                            Text(
                                "$day",
                                color = XfDoorInk,
                                fontFamily = FontFamily.Serif,
                                fontSize = s(18f),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = u(6f)),
                            )
                        } else {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .padding(u(3f))
                                    .border(1.dp, XfDoorInnerBorder),
                            )
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("$day", color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = s(18f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvNightPlannerRow(
    moods: List<String>,
    selectedMood: Int,
    onSelectMood: (Int) -> Unit,
    selectedTime: Int,
    onSelectTime: (Int) -> Unit,
    plan: List<Meta>,
    canShuffle: Boolean,
    onShuffle: () -> Unit,
    onFocus: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val px = with(LocalDensity.current) { TvInsets.Gutter.toPx() }
    val totalMinutes = remember(plan) { plan.sumOf { Midwinter.runtimeMinutes(it) } }
    Column(verticalArrangement = Arrangement.spacedBy(u(8f))) {
        TvSectionTitle("Plan your Christmas night")
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(px) { startAligned(px) }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvInsets.Gutter),
                horizontalArrangement = Arrangement.spacedBy(u(8f)),
            ) {
                itemsIndexed(moods) { idx, label ->
                    TvPlannerChip(label, active = idx == selectedMood) { onSelectMood(idx) }
                }
                itemsIndexed(Midwinter.NIGHT_TIME_OPTIONS) { idx, minutes ->
                    val label = if (idx == 0) "One film" else "Up to ${minutes / 60} hours"
                    TvPlannerChip(label, active = idx == selectedTime) { onSelectTime(idx) }
                }
                if (canShuffle) {
                    item(key = "shuffle") {
                        TvMidwinterActionButton("Next", primary = false, icon = Icons.Rounded.Shuffle, onClick = onShuffle)
                    }
                }
            }
        }
        if (plan.isNotEmpty()) {
            val heading = when {
                plan.size >= 3 -> "Your Christmas movie marathon · $totalMinutes min total"
                plan.size == 2 -> "Your festive double feature · $totalMinutes min total"
                else -> "Your Christmas screening · $totalMinutes min total"
            }
            Text(
                heading,
                color = XfGold,
                fontSize = s(9f),
                modifier = Modifier.padding(horizontal = TvInsets.Gutter),
            )
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(px) { startAligned(px) }) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(6f)),
                    horizontalArrangement = Arrangement.spacedBy(u(14f)),
                ) {
                    items(plan, key = { "plan-${it.id}" }) { meta ->
                        PosterTile(meta, null, onFocused = { onFocus(meta) }, onClick = { onOpen(meta) })
                    }
                }
            }
        }
    }
}

@Composable
private fun TvPlannerChip(label: String, active: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(6f))
    val bg = when {
        focused -> Color.White
        active -> XfGold
        else -> XfSurface.copy(alpha = 0.88f)
    }
    val fg = if (focused || active) HarborColors.Canvas else HarborColors.InkMuted
    Box(
        Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (focused) Color.White else HarborColors.EdgeSoft, shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = u(12f), vertical = u(6f)),
    ) {
        Text(label, color = fg, fontSize = s(9f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvMidwinterPosterRow(
    title: String,
    metas: List<Meta>,
    onFocus: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val shown = remember(metas) { metas.distinctBy { it.id }.take(24) }
    val px = with(LocalDensity.current) { TvInsets.Gutter.toPx() }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle(title)
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(px) { startAligned(px) }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = TvInsets.Gutter, vertical = u(8f)),
                horizontalArrangement = Arrangement.spacedBy(u(14f)),
            ) {
                items(shown, key = { it.id }) { meta ->
                    PosterTile(meta, null, onFocused = { onFocus(meta) }, onClick = { onOpen(meta) })
                }
            }
        }
    }
}
