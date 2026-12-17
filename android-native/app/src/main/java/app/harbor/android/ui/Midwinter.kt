package app.harbor.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.Repository
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val MidwinterHill = lerp(HarborColors.Surface, HarborColors.Raised, 0.34f)
private val MidwinterField = lerp(HarborColors.Surface, HarborColors.Raised, 0.18f)
private val MidwinterSnow = Color(0xFFEAF2FA)
private val MidwinterGold = Color(0xFFF0C04E)
private val MidwinterPine = Color(0xFF2F7D5B)
private val MidwinterPineDark = Color(0xFF256349)
private val MidwinterInvitationShape = RoundedCornerShape(14.dp)

/** Vector Christmas tree drawn natively (matches PC `christmas-art.tsx` `ChristmasTree`). */
@Composable
fun MidwinterTree(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sx = size.width / 64f
        val sy = size.height / 76f
        // Snow drift under the tree
        drawOval(
            color = MidwinterSnow.copy(alpha = 0.25f),
            topLeft = Offset(8f * sx, 65f * sy),
            size = Size(48f * sx, 10f * sy),
        )
        // Trunk
        drawRoundRect(
            color = Color(0xFF7A5136),
            topLeft = Offset(28f * sx, 60f * sy),
            size = Size(8f * sx, 10f * sy),
            cornerRadius = CornerRadius(1.5f * sx, 1.5f * sy),
        )
        // Full tree silhouette
        val full = Path().apply {
            moveTo(32f * sx, 9f * sy)
            lineTo(47f * sx, 30f * sy)
            lineTo(39f * sx, 30f * sy)
            lineTo(53f * sx, 47f * sy)
            lineTo(42f * sx, 47f * sy)
            lineTo(56f * sx, 63f * sy)
            lineTo(8f * sx, 63f * sy)
            lineTo(22f * sx, 47f * sy)
            lineTo(11f * sx, 47f * sy)
            lineTo(25f * sx, 30f * sy)
            lineTo(17f * sx, 30f * sy)
            close()
        }
        drawPath(full, MidwinterPine)
        // Right shaded half
        val shade = Path().apply {
            moveTo(32f * sx, 9f * sy)
            lineTo(47f * sx, 30f * sy)
            lineTo(39f * sx, 30f * sy)
            lineTo(53f * sx, 47f * sy)
            lineTo(42f * sx, 47f * sy)
            lineTo(56f * sx, 63f * sy)
            lineTo(32f * sx, 63f * sy)
            close()
        }
        drawPath(shade, MidwinterPineDark)
        // Star
        val star = Path().apply {
            moveTo(32f * sx, 1f * sy)
            lineTo(34.5f * sx, 6.2f * sy)
            lineTo(40.2f * sx, 7.0f * sy)
            lineTo(36.1f * sx, 11.0f * sy)
            lineTo(37.1f * sx, 16.7f * sy)
            lineTo(32f * sx, 14.0f * sy)
            lineTo(26.9f * sx, 16.7f * sy)
            lineTo(27.9f * sx, 11.0f * sy)
            lineTo(23.8f * sx, 7.0f * sy)
            lineTo(29.5f * sx, 6.2f * sy)
            close()
        }
        drawPath(star, MidwinterGold)
        // Ornaments
        val r = 2.4f * minOf(sx, sy)
        drawCircle(Color(0xFFD6453D), r, Offset(26f * sx, 30f * sy))
        drawCircle(MidwinterGold, r, Offset(38f * sx, 39f * sy))
        drawCircle(Color(0xFFF4F1EA), r, Offset(23f * sx, 48f * sy))
        drawCircle(Color(0xFFD6453D), r, Offset(41f * sx, 54f * sy))
        drawCircle(MidwinterGold, r, Offset(30f * sx, 57f * sy))
    }
}

/**
 * Harbor's Midwinter invitation (modeled on `SpooktoberInvitation` and PC `christmas-entry.tsx`):
 * snowy hills, pine silhouettes, Christmas tree, "Midwinter" title and "Step inside".
 */
@Composable
fun MidwinterInvitation(
    compact: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val narrow = maxWidth < 420.dp
        val treeSize = when {
            compact -> if (narrow) 36.dp else 44.dp
            narrow -> 62.dp
            else -> 72.dp
        }
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (compact) Modifier.shadow(18.dp, MidwinterInvitationShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
                .clip(MidwinterInvitationShape)
                .background(HarborColors.Surface)
                .clickable(onClick = onOpen)
                .then(if (compact) Modifier else Modifier.heightIn(min = 118.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                MidwinterLandscape(Modifier.matchParentSize())
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (compact) (if (narrow) 12.dp else 16.dp) else if (narrow) 22.dp else 30.dp,
                            vertical = if (compact) (if (narrow) 10.dp else 14.dp) else if (narrow) 22.dp else 24.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) (if (narrow) 10.dp else 14.dp) else if (narrow) 15.dp else 24.dp),
                ) {
                    MidwinterTree(Modifier.size(treeSize))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Midwinter",
                            color = HarborColors.Ink,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (compact) (if (narrow) 20.sp else 23.sp) else if (narrow) 32.sp else 36.sp,
                            lineHeight = if (compact) 24.sp else 38.sp,
                            maxLines = 1,
                        )
                        if (!(compact && narrow)) {
                            Text(
                                "Films & shows for cozy nights.",
                                color = HarborColors.InkMuted,
                                fontSize = if (compact) 12.sp else 13.sp,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                        if (!narrow) Text("Step inside", color = HarborColors.Ink, fontSize = if (compact) 12.sp else 13.sp, maxLines = 1)
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            if (narrow) "Step inside" else null,
                            tint = HarborColors.Ink,
                            modifier = Modifier.size(if (narrow) 20.dp else 17.dp),
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 8.dp, y = (-8).dp)
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(HarborColors.Canvas.copy(alpha = 0.85f))
                    .border(1.dp, Color(0x1FFFFFFF), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Shrink the Christmas banner", tint = HarborColors.InkMuted, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/** Snowy hills and gentle snow specks behind the invitation copy (PC `ChristmasHills`). */
@Composable
private fun MidwinterLandscape(modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.graphicsLayer { if (rtl) scaleX = -1f }) {
        val sx = size.width / 1200f
        val sy = size.height / 126f
        fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
            cubicTo(x1 * sx, y1 * sy, x2 * sx, y2 * sy, x * sx, y * sy)
        val hill = Path().apply {
            moveTo(0f, 78f * sy)
            c(170f, 52f, 330f, 84f, 500f, 74f)
            c(670f, 64f, 820f, 44f, 980f, 60f)
            c(1140f, 76f, 1130f, 72f, 1200f, 62f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        val field = Path().apply {
            moveTo(0f, 104f * sy)
            c(240f, 80f, 420f, 102f, 620f, 92f)
            c(820f, 82f, 1010f, 74f, 1200f, 90f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(hill, MidwinterHill)
        drawPath(field, MidwinterField)
        // Subtle ambient snowflakes
        val flakes = listOf(0.08f to 0.24f, 0.22f to 0.42f, 0.46f to 0.18f, 0.64f to 0.32f, 0.78f to 0.22f, 0.91f to 0.36f)
        for ((fx, fy) in flakes) {
            drawCircle(MidwinterSnow.copy(alpha = 0.22f), 2.2f.dp.toPx(), Offset(size.width * fx, size.height * fy))
        }
    }
}

/** Collapsed pill left behind after shrinking the banner (PC `.christmas-invitation-chip`). */
@Composable
fun MidwinterChip(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(lerp(HarborColors.Canvas, HarborColors.Surface, 0.82f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MidwinterTree(Modifier.size(22.dp))
        Text("Midwinter", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Midwinter on Home, as `christmas-home.tsx` decides it: December + setting + dismissal. */
object MidwinterHome {
    /** "small", "below-hero", or null when disabled or outside December. */
    fun placement(): String? {
        val banner = HarborDisplay.settings.christmasBanner ?: "small"
        return if (banner == "disabled" || !Midwinter.inSeason()) null else banner
    }

    fun enabled(): Boolean = placement() != null
}

@Composable
fun MidwinterEntry(compact: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val open = LocalOpenPage.current
    if (HarborDisplay.settings.christmasDismissed && (HarborDisplay.settings.christmasBanner ?: "small") == "small") {
        MidwinterChip(onOpen = { open("midwinter") }, modifier = modifier)
    } else {
        MidwinterInvitation(compact, onOpen = { open("midwinter") }, onDismiss = onDismiss, modifier = modifier)
    }
}

/**
 * The Midwinter seasonal page. On TV it delegates to the Big Picture layout (`TvMidwinterScreen`);
 * on phones and tablets it renders Today's Pick, the 24-day Advent calendar, the interactive
 * Movie-Night Planner, and the curated December shelves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MidwinterScreen(repository: Repository, onBack: () -> Unit, onOpen: (Meta) -> Unit) {
    if (Perf.isTv) {
        app.harbor.android.ui.tv.TvMidwinterScreen(repository, onBack, onOpen)
        return
    }
    val context = LocalContext.current
    val loaded by produceState<MidwinterData?>(null) {
        value = withContext(Dispatchers.IO) { Midwinter.load(context) }
    }
    val myList by repository.myList.collectAsState()
    val today = remember { LocalDate.now() }

    Box(Modifier.fillMaxSize().background(Color(0xFF0C1118))) {
        // Lightweight static winter snow field behind the page.
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 28) {
                val x = ((i * 37 + 3) % 101) / 100f * size.width
                val y = ((i * 53 + 11) % 97) / 100f * size.height
                val r = (1.2f + (i % 3) * 0.6f).dp.toPx()
                val alpha = 0.10f + (i % 4) * 0.05f
                drawCircle(MidwinterSnow.copy(alpha = alpha), r, Offset(x, y))
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Home", tint = HarborColors.Ink)
                }
                Text("Midwinter", color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
            val data = loaded
            if (data == null) {
                Loading()
                return@Column
            }
            if (data.isEmpty) {
                EmptyState("Midwinter couldn't load.", "Try again in a moment.")
                return@Column
            }
            val pick = remember(data, today) { Midwinter.todayPick(data, today) }
            val openDoors = remember(data.advent.size, today) { Midwinter.adventDoorsOpen(data.advent.size, today) }
            var moodIndex by remember { mutableIntStateOf(0) }
            var timeChoice by remember { mutableIntStateOf(1) }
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

            LazyColumn(contentPadding = PaddingValues(bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                item(key = "hero") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MidwinterTree(Modifier.size(64.dp))
                            Text("Midwinter", color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 42.sp, lineHeight = 46.sp)
                            Text("Films and shows for the coziest nights of the year.", color = HarborColors.InkMuted, fontSize = 14.sp)
                        }
                        if (pick != null) {
                            val inList = myList.any { it.id == pick.id }
                            MidwinterPickCard(
                                meta = pick,
                                inList = inList,
                                onOpen = { onOpen(pick) },
                                onToggleList = { repository.toggleMyList(pick) },
                            )
                        }
                    }
                }

                if (data.advent.isNotEmpty()) {
                    item(key = "advent") {
                        MidwinterAdventSection(
                            advent = data.advent,
                            openDoors = openDoors,
                            todayDay = if (today.monthValue == 12) today.dayOfMonth else -1,
                            onOpen = onOpen,
                        )
                    }
                }

                if (data.moods.isNotEmpty()) {
                    item(key = "planner") {
                        MidwinterNightPlanner(
                            moods = data.moods.map { it.label },
                            selectedMood = moodIndex,
                            onSelectMood = { moodIndex = it; planIndex = 0 },
                            selectedTime = timeChoice,
                            onSelectTime = { timeChoice = it; planIndex = 0 },
                            plan = activePlan,
                            canShuffle = plans.size > 1,
                            onShuffle = { planIndex++ },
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
                    item(key = "row-$key") {
                        MidwinterRail(title, metas, onOpen)
                    }
                }

                if (data.postcards.isNotEmpty()) {
                    item(key = "postcards") {
                        MidwinterPostcardsRow(data.postcards, onOpen)
                    }
                }

                if (data.carols.isNotEmpty()) {
                    item(key = "carols") {
                        MidwinterRail("One story, four Christmases", data.carols, onOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun MidwinterPickCard(
    meta: Meta,
    inList: Boolean,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(shape)
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .clickable(onClick = onOpen),
    ) {
        AsyncImage(
            model = meta.background ?: meta.poster,
            contentDescription = meta.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(0f to Color(0x330C1118), 0.45f to Color(0x880C1118), 1f to Color(0xEE0C1118))),
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("TODAY'S PICK", color = MidwinterGold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Text(meta.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(meta.releaseInfo, meta.runtime, meta.imdbRating?.let { "IMDb $it" }).joinToString("  ·  ")
            if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 12.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .clickable(onClick = onOpen)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                    Text("Open", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x99121316))
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                        .clickable(onClick = onToggleList)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(if (inList) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    Text(if (inList) "Saved to watchlist" else "Add to watchlist", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun MidwinterAdventSection(
    advent: List<Meta>,
    openDoors: Int,
    todayDay: Int,
    onOpen: (Meta) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Advent calendar", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("One door opens each day until Christmas Eve.", color = HarborColors.InkMuted, fontSize = 13.sp)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(advent, key = { idx, m -> "door-$idx-${m.id}" }) { idx, meta ->
                val day = idx + 1
                val unlocked = day <= openDoors
                val isToday = day == todayDay
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .width(114.dp)
                        .aspectRatio(2f / 3f)
                        .clip(shape)
                        .background(Color(0xFF152028))
                        .border(1.dp, if (isToday) MidwinterGold else HarborColors.EdgeSoft, shape)
                        .then(if (unlocked) Modifier.clickable { onOpen(meta) } else Modifier),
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
                                .background(Brush.verticalGradient(0f to Color(0x80000000), 0.45f to Color.Transparent, 1f to Color(0xCC0C1118))),
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isToday) MidwinterGold else Color(0xB3000000))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                if (isToday) "Today" else "Dec $day",
                                color = if (isToday) HarborColors.Canvas else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            meta.name,
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                        )
                    } else {
                        Column(
                            Modifier.fillMaxSize().padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.Lock, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
                            Text("$day", color = HarborColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("Dec $day", color = HarborColors.InkSubtle, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MidwinterNightPlanner(
    moods: List<String>,
    selectedMood: Int,
    onSelectMood: (Int) -> Unit,
    selectedTime: Int,
    onSelectTime: (Int) -> Unit,
    plan: List<Meta>,
    canShuffle: Boolean,
    onShuffle: () -> Unit,
    onOpen: (Meta) -> Unit,
) {
    val totalMinutes = remember(plan) { plan.sumOf { Midwinter.runtimeMinutes(it) } }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(Color(0xFF141C24))
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Plan your Christmas night", color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("Choose a mood and the time you have to put together a festive movie night.", color = HarborColors.InkMuted, fontSize = 12.5.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            moods.forEachIndexed { idx, label ->
                PlannerPill(label, active = idx == selectedMood) { onSelectMood(idx) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("One film", "Up to 4 hours", "Up to 6 hours").forEachIndexed { idx, label ->
                PlannerPill(label, active = idx == selectedTime) { onSelectTime(idx) }
            }
            if (canShuffle) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HarborColors.Elevated)
                        .clickable(onClick = onShuffle)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Shuffle, null, tint = HarborColors.Ink, modifier = Modifier.size(13.dp))
                    Text("Another plan", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (plan.isNotEmpty()) {
            val heading = when (plan.size) {
                1 -> "Your Christmas screening · $totalMinutes min total"
                2 -> "Your festive double feature · $totalMinutes min total"
                else -> "Your Christmas movie marathon · $totalMinutes min total"
            }
            Text(heading, color = MidwinterGold, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(plan, key = { "plan-${it.id}" }) { meta ->
                    PosterTile(meta, Modifier.width(118.dp * HarborDisplay.settings.posterScale)) { onOpen(meta) }
                }
            }
        }
    }
}

@Composable
private fun PlannerPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) MidwinterGold else HarborColors.Surface)
            .border(1.dp, if (active) MidwinterGold else HarborColors.EdgeSoft, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MidwinterRail(title: String, metas: List<Meta>, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(metas.distinctBy { it.id }, key = { it.id }) { meta ->
                PosterTile(meta, Modifier.width(124.dp * HarborDisplay.settings.posterScale)) { onOpen(meta) }
            }
        }
    }
}

@Composable
private fun MidwinterPostcardsRow(postcards: List<Pair<String, Meta>>, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Postcards from Christmas", color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(postcards, key = { (place, meta) -> "$place-${meta.id}" }) { (place, meta) ->
                Column(Modifier.width(124.dp * HarborDisplay.settings.posterScale), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(place.uppercase(), color = MidwinterGold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1)
                    PosterTile(meta, Modifier.fillMaxWidth()) { onOpen(meta) }
                }
            }
        }
    }
}
