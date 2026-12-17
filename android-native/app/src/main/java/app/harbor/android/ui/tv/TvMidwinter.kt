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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.ui.EmptyState
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.Loading
import app.harbor.android.ui.MidwinterTree
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val FrostGold = Color(0xFFF0C04E)
private val PineSurface = Color(0xFF152028)

/**
 * Harbor PC's Midwinter seasonal experience rendered in Big Picture style for Android TV:
 * ambient backdrop reacting to the focused film, gutter-aligned poster rails, Advent calendar,
 * interactive Movie-Night Planner, and remote hint bar.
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
            var moodIndex by remember { mutableIntStateOf(0) }
            var timeChoice by remember { mutableIntStateOf(1) } // 0 = 1 film (180m), 1 = 4h (2 films), 2 = 6h (3 films)
            var planIndex by remember { mutableIntStateOf(0) }
            val currentMood = data.moods.getOrNull(moodIndex)
            val plans = remember(currentMood, timeChoice) {
                val candidates = currentMood?.metas.orEmpty()
                val (maxMin, count) = when (timeChoice) {
                    0 -> 180 to 1
                    1 -> 240 to 2
                    else -> 360 to 3
                }
                Midwinter.nightPlans(candidates, maxMin, count)
            }
            val activePlan = plans.getOrNull(planIndex % maxOf(1, plans.size)).orEmpty()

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
                                todayDay = if (today.monthValue == 12) today.dayOfMonth else -1,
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

                    val sections = listOf(
                        "classics" to ("Christmas classics" to data.row("classics")),
                        "family" to ("Family night" to data.row("family")),
                        "shows" to ("Christmas series" to data.shows.ifEmpty { data.row("series") }),
                        "animated" to ("Animated favorites" to data.row("animated")),
                        "romance" to ("Christmas romance" to data.row("romance")),
                        "unusual" to ("Not your usual Christmas" to data.row("unusual")),
                        "dark" to ("Dark Christmas" to data.row("dark")),
                        "specials" to ("Short & sweet" to data.specials),
                    )
                    for ((key, pair) in sections) {
                        val (title, metas) = pair
                        if (metas.isEmpty()) continue
                        item(key = "midwinter-$key") {
                            TvMidwinterPosterRow(title, metas, onFocus = { focusedMeta = it }, onOpen = onOpen)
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
                Text("MIDWINTER", color = FrostGold, fontSize = s(8f), fontWeight = FontWeight.Bold, letterSpacing = s(1.6f))
                Text("Films and shows for the coziest nights of the year.", color = HarborColors.InkMuted, fontSize = s(10f))
            }
        }
        if (pick != null) {
            Text("TODAY'S PICK", color = HarborColors.InkSubtle, fontSize = s(7.5f), fontWeight = FontWeight.SemiBold, letterSpacing = s(1.4f))
            Text(pick.name, color = HarborColors.Ink, fontSize = s(24f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(pick.releaseInfo, pick.runtime, pick.imdbRating?.let { "IMDb $it" }).joinToString("  ·  ")
            if (facts.isNotEmpty()) {
                Text(facts, color = HarborColors.InkMuted, fontSize = s(10f), fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(u(10f)), verticalAlignment = Alignment.CenterVertically) {
                TvMidwinterActionButton(
                    label = "Open",
                    primary = true,
                    icon = Icons.Rounded.PlayArrow,
                    modifier = Modifier.focusRequester(heroFocus),
                    onFocused = onFocus,
                    onClick = onOpen,
                )
                TvMidwinterActionButton(
                    label = if (inList) "Saved to watchlist" else "Add to watchlist",
                    primary = false,
                    icon = if (inList) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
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
    val shape = RoundedCornerShape(u(8f))
    val bg = when {
        focused -> Color.White
        primary -> HarborColors.Ink.copy(alpha = 0.92f)
        else -> HarborColors.Surface.copy(alpha = 0.85f)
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
        Icon(icon, null, tint = fg, modifier = Modifier.size(u(13f)))
        Text(label, color = fg, fontSize = s(10f), fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvAdventRow(
    advent: List<Meta>,
    openDoors: Int,
    todayDay: Int,
    onFocus: (Meta) -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val px = with(LocalDensity.current) { TvInsets.Gutter.toPx() }
    Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
        TvSectionTitle("Advent calendar")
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
                    val shape = RoundedCornerShape(u(10f))
                    Box(
                        Modifier
                            .width(u(108f))
                            .aspectRatio(2f / 3f)
                            .clip(shape)
                            .background(PineSurface)
                            .border(
                                width = if (focused) u(2f) else 1.dp,
                                color = when {
                                    focused -> Color.White
                                    isToday -> FrostGold
                                    else -> HarborColors.EdgeSoft
                                },
                                shape = shape,
                            )
                            .onFocusChanged { if (it.isFocused && unlocked) onFocus(meta) }
                            .clickable(interactionSource = source, indication = null, enabled = unlocked) { onOpen(meta) },
                    ) {
                        if (unlocked) {
                            AsyncImage(
                                model = meta.poster,
                                contentDescription = meta.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .background(Brush.verticalGradient(0f to Color(0x88000000), 0.4f to Color.Transparent, 1f to Color(0xCC0C1118))),
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(u(6f))
                                    .clip(RoundedCornerShape(u(5f)))
                                    .background(if (isToday) FrostGold else Color(0xB3000000))
                                    .padding(horizontal = u(6f), vertical = u(2f)),
                            ) {
                                Text(
                                    if (isToday) "Today" else "Dec $day",
                                    color = if (isToday) HarborColors.Canvas else Color.White,
                                    fontSize = s(7.5f),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                meta.name,
                                color = Color.White,
                                fontSize = s(8.5f),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.BottomStart).padding(u(7f)),
                            )
                        } else {
                            Column(
                                Modifier.fillMaxSize().padding(u(10f)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(16f)))
                                Text("$day", color = HarborColors.Ink, fontSize = s(18f), fontWeight = FontWeight.Bold)
                                Text("Dec $day", color = HarborColors.InkSubtle, fontSize = s(8f))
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
                val timeLabels = listOf("One film", "Up to 4 hours", "Up to 6 hours")
                itemsIndexed(timeLabels) { idx, label ->
                    TvPlannerChip(label, active = idx == selectedTime) { onSelectTime(idx) }
                }
                if (canShuffle) {
                    item(key = "shuffle") {
                        TvMidwinterActionButton("Another plan", primary = false, icon = Icons.Rounded.Shuffle, onClick = onShuffle)
                    }
                }
            }
        }
        if (plan.isNotEmpty()) {
            val heading = when (plan.size) {
                1 -> "Your Christmas screening · $totalMinutes min total"
                2 -> "Your festive double feature · $totalMinutes min total"
                else -> "Your Christmas movie marathon · $totalMinutes min total"
            }
            Text(
                heading,
                color = HarborColors.InkMuted,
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
    val shape = RoundedCornerShape(u(50f))
    val bg = when {
        focused -> Color.White
        active -> FrostGold
        else -> HarborColors.Surface.copy(alpha = 0.85f)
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
