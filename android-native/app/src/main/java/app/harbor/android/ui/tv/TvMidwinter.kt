package app.harbor.android.ui.tv

import app.harbor.android.ui.theme.harborPage
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.LocalTextStyle
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.AdventDayBadge
import app.harbor.android.ui.EmptyState
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.Loading
import app.harbor.android.ui.MidwinterCountdown
import app.harbor.android.ui.XfFrostEdge
import app.harbor.android.ui.XfFrostOverline
import app.harbor.android.ui.XfGold
import app.harbor.android.ui.XfIce
import app.harbor.android.ui.XfSurface
import app.harbor.android.ui.XfTodayRing
import app.harbor.android.ui.drawMidwinterGiftWrap
import app.harbor.android.ui.drawShutDoorFrost
import app.harbor.android.ui.rememberMidwinterAnimationsEnabled
import app.harbor.android.ui.rememberMidwinterPickCopy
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
    val savedIds by repository.savedIds.collectAsState()
    val data = loaded
    val pick = remember(data, today) { data?.let { Midwinter.todayPick(it, today) } }
    var focusedMeta by remember(pick?.id) { mutableStateOf(pick) }
    val listState = rememberLazyListState()
    val heroFocus = remember { FocusRequester() }

    CompositionLocalProvider(LocalUnit provides unit) {
        Box(Modifier.fillMaxSize().harborPage()) {
            // Read inside its own scope: a focus move changes the backdrop, not the whole page.
            MidwinterAmbient { focusedMeta ?: pick }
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
            val creatorMetas = remember(data) { data.creators.flatMap { it.items }.distinctBy { it.id } }
            val postcardMetas = remember(data) { data.postcards.map { it.second } }

            CompositionLocalProvider(LocalBringIntoViewSpec provides pageScroll) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = TvInsets.SafeY + 64.dp + u(10f), bottom = u(72f)),
                    verticalArrangement = Arrangement.spacedBy(u(22f)),
                ) {
                    item(key = "midwinter-hero") {
                        TvMidwinterHero(
                            repository = repository,
                            pick = pick,
                            today = today,
                            isDoor = Midwinter.todaysDoor(data.advent.size, today) > 0,
                            inList = pick != null && app.harbor.android.data.SavedTitles.has(savedIds, pick),
                            heroFocus = heroFocus,
                            onFocus = { if (pick != null) focusedMeta = pick },
                            onOpen = { pick?.let(onOpen) },
                            onToggleList = { pick?.let(repository::toggleSaved) },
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
                                postcardMetas,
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
            TvFloor()
            HintBar(Modifier.align(Alignment.BottomEnd), listOf("OK" to "Select", "Back" to "Back"))
        }
    }
}

@Composable
private fun MidwinterAmbient(meta: () -> Meta?) {
    TvAmbient(meta())
}

@Composable
private fun TvMidwinterHero(
    repository: Repository,
    pick: Meta?,
    today: LocalDate,
    isDoor: Boolean,
    inList: Boolean,
    heroFocus: FocusRequester,
    onFocus: () -> Unit,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
) {
    val displayFont = HarborFonts.display(HarborDisplay.fontPair)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = TvInsets.Gutter),
        horizontalArrangement = Arrangement.spacedBy(u(24f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MidwinterCountdown(
            today = today,
            numberSize = s(72f),
            wordsSize = s(22f),
            greetingSize = s(38f),
            modifier = Modifier.weight(0.85f),
        )
        if (pick != null) {
            val (displayName, story) = rememberMidwinterPickCopy(repository, pick)
            val cardShape = RoundedCornerShape(u(14f))
            val posterShape = RoundedCornerShape(u(6f))
            Row(
                Modifier
                    .weight(1.15f)
                    .clip(cardShape)
                    // The art behind follows the ring, bright faces included: the text needs its own dark ground.
                    .background(HarborColors.Canvas.copy(alpha = 0.78f))
                    .background(
                        Brush.linearGradient(
                            0f to XfIce.copy(alpha = 0.14f),
                            1f to HarborColors.SurfaceSolid.copy(alpha = 0.65f),
                        ),
                    )
                    .border(1.dp, XfFrostEdge, cardShape)
                    .padding(u(14f)),
                horizontalArrangement = Arrangement.spacedBy(u(14f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(u(88f))
                        .aspectRatio(2f / 3f)
                        .clip(posterShape)
                        .background(XfIce.copy(alpha = 0.10f))
                        .border(1.dp, XfFrostEdge, posterShape),
                    contentAlignment = Alignment.Center,
                ) {
                    NameText(
                        displayName,
                        color = HarborColors.Ink,
                        fontFamily = displayFont,
                        fontSize = s(9.5f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(u(6f)),
                    )
                    app.harbor.android.ui.TitlePoster(pick, displayName, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(5f))) {
                    Text(
                        if (isDoor) "Behind today's door" else "Today's pick",
                        color = XfFrostOverline,
                        fontSize = s(8.5f),
                        fontWeight = FontWeight.Medium,
                    )
                    NameText(
                        displayName,
                        color = HarborColors.Ink,
                        fontFamily = displayFont,
                        fontWeight = FontWeight.Medium,
                        fontSize = s(18f),
                        lineHeight = s(20f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val facts = remember(pick.releaseInfo, pick.runtime, pick.genres, I18n.code) {
                        buildList {
                            pick.releaseInfo?.takeIf { it.isNotBlank() }?.let { add(it) }
                            pick.runtime?.takeIf { it.isNotBlank() }?.let { add(I18n.tr(it)) }
                            pick.genres?.take(2)?.forEach { g -> if (g.isNotBlank()) add(I18n.tr(g)) }
                        }.joinToString(" · ")
                    }
                    if (facts.isNotEmpty()) {
                        NameText(
                            facts,
                            color = HarborColors.Ink.copy(alpha = 0.82f),
                            fontSize = s(9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val storyStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
                    if (story != null) {
                        NameText(
                            story,
                            color = HarborColors.Ink.copy(alpha = 0.82f),
                            fontSize = s(9f),
                            lineHeight = s(13.5f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = storyStyle,
                        )
                    } else {
                        Text(
                            "Films and shows for the coziest nights of the year.",
                            color = HarborColors.Ink.copy(alpha = 0.82f),
                            fontSize = s(9f),
                            lineHeight = s(13.5f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        Modifier.padding(top = u(4f)),
                        horizontalArrangement = Arrangement.spacedBy(u(8f)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
    val todayDoor = remember(advent.size, today) { Midwinter.todaysDoor(advent.size, today) }
    val dateFmt = remember(I18n.code) { DateTimeFormatter.ofPattern("d MMMM", I18n.locale) }
    val displayFont = HarborFonts.display(HarborDisplay.fontPair)
    val shutNumberColor = remember { lerp(HarborColors.InkSubtle, XfIce, 0.55f) }
    val animationsOn = rememberMidwinterAnimationsEnabled()

    var unwrapDone by rememberSaveable(today.toEpochDay(), openDoors) {
        mutableStateOf(!animationsOn || openDoors <= 0)
    }
    val elapsedMs = remember { Animatable(0f) }
    val totalMs = remember(openDoors, todayDoor) {
        if (openDoors <= 0) 0 else {
            val maxDelay = (0 until openDoors).maxOf { i ->
                Midwinter.adventGiftDelayMs(i, i + 1 == todayDoor)
            }
            maxDelay + Midwinter.ADVENT_UNWRAP_MS
        }
    }
    LaunchedEffect(unwrapDone, totalMs, animationsOn) {
        if (unwrapDone || !animationsOn || totalMs <= 0) {
            unwrapDone = true
            return@LaunchedEffect
        }
        elapsedMs.snapTo(0f)
        elapsedMs.animateTo(
            targetValue = totalMs.toFloat(),
            animationSpec = tween(durationMillis = totalMs, easing = LinearEasing),
        )
        unwrapDone = true
    }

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
                    val isToday = day == todayDoor
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val shape = RoundedCornerShape(u(6f))
                    val lockedLabel = remember(day, I18n.code) {
                        I18n.tr("Opens on {date}").replace("{date}", LocalDate.of(today.year, 12, day).format(dateFmt))
                    }
                    val openLabel = remember(day, meta.name, I18n.code) {
                        I18n.tr("Door {n}").replace("{n}", day.toString()) + ": ${meta.name}"
                    }
                    if (unlocked) {
                        val delayMs = remember(idx, isToday) { Midwinter.adventGiftDelayMs(idx, isToday) }
                        Box(
                            Modifier
                                .width(u(92f))
                                .aspectRatio(2f / 3f)
                                .bpFocus(focused, u(6f))
                                .clip(shape)
                                .background(
                                    Brush.verticalGradient(
                                        0f to XfIce.copy(alpha = 0.13f),
                                        1f to XfIce.copy(alpha = 0.04f),
                                    ),
                                )
                                .border(
                                    width = if (focused || isToday) u(1.5f) else 1.dp,
                                    color = when {
                                        focused -> Color.White
                                        isToday -> XfTodayRing
                                        else -> XfFrostEdge
                                    },
                                    shape = shape,
                                )
                                .onFocusChanged { if (it.isFocused) onFocus(meta) }
                                .clickable(interactionSource = source, indication = null) { onOpen(meta) }
                                .semantics { contentDescription = openLabel },
                        ) {
                            Box(
                                Modifier.fillMaxSize().padding(u(6f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                NameText(
                                    meta.name,
                                    color = HarborColors.Ink,
                                    fontSize = s(8.5f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            app.harbor.android.ui.TitlePoster(meta, null, Modifier.fillMaxSize())
                            if (!unwrapDone) {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawMidwinterGiftWrap(Midwinter.giftWrapFrame(elapsedMs.value, delayMs))
                                }
                            }
                            AdventDayBadge(
                                day = day,
                                isToday = isToday,
                                modifier = Modifier.align(Alignment.TopStart).padding(u(4f)),
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .width(u(92f))
                                .aspectRatio(2f / 3f)
                                .clip(shape)
                                .drawBehind { drawShutDoorFrost() }
                                .border(1.dp, XfIce.copy(alpha = 0.10f), shape)
                                .semantics { contentDescription = lockedLabel },
                            contentAlignment = Alignment.Center,
                        ) {
                            NameText(
                                day.toString(),
                                color = shutNumberColor,
                                fontFamily = displayFont,
                                fontSize = s(18f),
                            )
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
