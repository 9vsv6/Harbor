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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.MidwinterReadingJson
import app.harbor.android.data.MidwinterRow
import app.harbor.android.data.MidwinterSpotlight
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// PC christmas-entry.css tokens
private val MidwinterNight = lerp(HarborColors.Surface, Color(0xFF1D4466), 0.26f)
private val MidwinterHill = lerp(HarborColors.Surface, HarborColors.Ink, 0.16f)
private val MidwinterField = lerp(HarborColors.Surface, HarborColors.Ink, 0.26f)
private val MidwinterSnow = lerp(HarborColors.Surface, HarborColors.Ink, 0.30f)
private val MidwinterPine = Color(0xFF2F7D5B)
private val MidwinterPineDark = Color(0xFF256349)
private val MidwinterTreeGold = Color(0xFFF0C04E)
private val MidwinterInvitationShape = RoundedCornerShape(14.dp)

// PC christmas-festival.css tokens
internal val XfSurface = lerp(HarborColors.Surface, Color(0xFF203449), 0.28f)
internal val XfGold = lerp(HarborColors.Ink, Color(0xFFD6B47C), 0.65f)

/** Vector Christmas tree drawn natively (matches PC `christmas-art.tsx` `ChristmasTree`). */
@Composable
fun MidwinterTree(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sx = size.width / 64f
        val sy = size.height / 76f
        drawOval(
            color = MidwinterSnow,
            topLeft = Offset(8f * sx, 65f * sy),
            size = Size(48f * sx, 10f * sy),
        )
        drawRoundRect(
            color = Color(0xFF7A5136),
            topLeft = Offset(28f * sx, 60f * sy),
            size = Size(8f * sx, 10f * sy),
            cornerRadius = CornerRadius(1.5f * sx, 1.5f * sy),
        )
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
        drawPath(star, MidwinterTreeGold)
        val r = 2.4f * minOf(sx, sy)
        drawCircle(Color(0xFFD6453D), r, Offset(26f * sx, 30f * sy))
        drawCircle(MidwinterTreeGold, r, Offset(38f * sx, 39f * sy))
        drawCircle(Color(0xFFF4F1EA), r, Offset(23f * sx, 48f * sy))
        drawCircle(Color(0xFFD6453D), r, Offset(41f * sx, 54f * sy))
        drawCircle(MidwinterTreeGold, r, Offset(30f * sx, 57f * sy))
    }
}

/**
 * Harbor's Midwinter invitation (PC `christmas-entry.tsx` + `christmas-entry.css`):
 * blue winter-night surface, snowy hills, two pine silhouettes, Christmas tree, "Midwinter" and "Step inside".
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
        val titleSize = if (compact) (if (narrow) 20f else 23f) else if (narrow) 32f else 36f
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (compact) Modifier.shadow(18.dp, MidwinterInvitationShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
                .clip(MidwinterInvitationShape)
                .background(MidwinterNight)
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
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "Midwinter",
                            color = HarborColors.Ink,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Medium,
                            fontSize = titleSize.sp,
                            lineHeight = (titleSize * 1.05f).sp,
                            letterSpacing = (-0.015f * titleSize).sp,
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

/** Snowy hills and two pine silhouettes behind the invitation copy (PC `ChristmasHills` + `.christmas-invitation-pine`). */
@Composable
private fun MidwinterLandscape(modifier: Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.graphicsLayer { if (rtl) scaleX = -1f }) {
        val sx = size.width / 1200f
        val sy = size.height / 126f
        fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
            cubicTo(x1 * sx, y1 * sy, x2 * sx, y2 * sy, x * sx, y * sy)
        fun drawPine(leftFraction: Float, topFraction: Float, offsetY: Dp, w: Dp, h: Dp) {
            val pw = w.toPx()
            val ph = h.toPx()
            val px = size.width * leftFraction
            val py = size.height * topFraction - offsetY.toPx()
            val p = Path().apply {
                moveTo(px + pw * 0.50f, py)
                lineTo(px + pw * 0.78f, py + ph * 0.38f)
                lineTo(px + pw * 0.64f, py + ph * 0.38f)
                lineTo(px + pw * 0.90f, py + ph * 0.72f)
                lineTo(px + pw * 0.60f, py + ph * 0.72f)
                lineTo(px + pw * 0.60f, py + ph)
                lineTo(px + pw * 0.40f, py + ph)
                lineTo(px + pw * 0.40f, py + ph * 0.72f)
                lineTo(px + pw * 0.10f, py + ph * 0.72f)
                lineTo(px + pw * 0.36f, py + ph * 0.38f)
                lineTo(px + pw * 0.22f, py + ph * 0.38f)
                close()
            }
            drawPath(p, MidwinterHill)
        }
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
        drawPine(0.63f, 0.52f, 32.dp, 22.dp, 34.dp)
        drawPine(0.76f, 0.50f, 44.dp, 30.dp, 46.dp)
        drawPath(hill, MidwinterHill)
        drawPath(field, MidwinterField)
    }
}

/** Collapsed pill left behind after shrinking the banner (PC `.christmas-invitation-chip`). */
@Composable
fun MidwinterChip(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(lerp(HarborColors.Canvas, MidwinterNight, 0.85f))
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

// ---------------- Festival Page (PC christmas-view.tsx + christmas-festival.tsx) ----------------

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
    val myListIds = remember(myList) { myList.map { it.id }.toSet() }
    val today = remember { LocalDate.now() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val openPage = LocalOpenPage.current
    val ebooksOn = HarborDisplay.settings.ebooksEnabled
    val mangaOn = HarborDisplay.settings.mangaEnabled

    BoxWithConstraints(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        val wide = maxWidth >= 720.dp && tabletLayout()
        val side = if (wide) 40.dp else 18.dp
        // Subtle viewport snow layer (PC ChristmasPageSnow).
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 28) {
                val x = ((i * 37 + 3) % 101) / 100f * size.width
                val y = ((i * 53 + 11) % 97) / 100f * size.height
                val r = (1.0f + (i % 3) * 0.5f).dp.toPx()
                val alpha = 0.14f + (i % 4) * 0.05f
                drawCircle(Color.White.copy(alpha = alpha), r, Offset(x, y))
            }
        }
        val data = loaded
        if (data == null) {
            Loading(Modifier.align(Alignment.Center))
        } else if (data.isEmpty) {
            EmptyState("Midwinter couldn't load.", "Try again in a moment.")
        } else {
            val classics = remember(data) { data.row("classics") }
            val family = remember(data) { data.row("family") }
            val shows = remember(data) { data.shows.ifEmpty { data.row("series") } }
            val showReading = (ebooksOn && data.books.isNotEmpty()) || (mangaOn && data.manga.isNotEmpty())

            // Exact LazyColumn indices for FestivalLaunch jump chips.
            val itemOrder = remember(data, classics, family, shows, showReading, ebooksOn, mangaOn) {
                buildList {
                    add("xf-hero")
                    add("xf-launch")
                    if (data.advent.isNotEmpty()) add("xf-advent")
                    if (data.moods.isNotEmpty()) add("xf-plan")
                    if (classics.isNotEmpty()) add("xf-classics")
                    if (data.creators.isNotEmpty()) add("xf-creators")
                    if (data.collections.isNotEmpty()) add("xf-collections")
                    if (data.stars.isNotEmpty()) add("xf-stars")
                    if (data.postcards.isNotEmpty()) add("xf-postcards")
                    if (data.carols.isNotEmpty()) add("xf-carol")
                    if (family.isNotEmpty()) add("xf-family")
                    if (shows.isNotEmpty()) add("xf-shows")
                    if (data.afterDark != null) add("xf-after-dark")
                    if (data.specials.isNotEmpty()) add("xf-specials")
                    if (showReading) {
                        add("xf-reading-head")
                        if (ebooksOn && data.books.isNotEmpty()) add("xf-books")
                        if (mangaOn && data.manga.isNotEmpty()) add("xf-manga")
                    }
                }
            }
            fun scrollToSection(id: String) {
                val idx = itemOrder.indexOf(id)
                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
            }

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                item(key = "xf-hero") {
                    FestivalHero(
                        data = data,
                        today = today,
                        side = side,
                        wide = wide,
                        myListIds = myListIds,
                        onOpen = onOpen,
                        onToggleList = repository::toggleMyList,
                    )
                }
                item(key = "xf-launch") {
                    FestivalLaunch(
                        side = side,
                        ebooksOn = ebooksOn && data.books.isNotEmpty(),
                        mangaOn = mangaOn && data.manga.isNotEmpty(),
                        onJump = ::scrollToSection,
                    )
                }
                if (data.advent.isNotEmpty()) {
                    item(key = "xf-advent") {
                        FestivalAdvent(
                            advent = data.advent,
                            today = today,
                            side = side,
                            wide = wide,
                            onOpen = onOpen,
                        )
                    }
                }
                if (data.moods.isNotEmpty()) {
                    item(key = "xf-plan") {
                        FestivalNightPlanner(
                            data = data,
                            side = side,
                            wide = wide,
                            myListIds = myListIds,
                            onOpen = onOpen,
                            onSaveAll = { picks ->
                                for (m in picks) if (m.id !in myListIds) repository.toggleMyList(m)
                            },
                        )
                    }
                }
                if (classics.isNotEmpty()) {
                    item(key = "xf-classics") {
                        FestivalShelf(Icons.Rounded.Movie, "Christmas classics", classics, side, onOpen)
                    }
                }
                if (data.creators.isNotEmpty()) {
                    item(key = "xf-creators") {
                        FestivalCreators(data.creators, side, wide, onOpen)
                    }
                }
                if (data.collections.isNotEmpty()) {
                    item(key = "xf-collections") {
                        FestivalCollections(data.collections, side, onOpen)
                    }
                }
                if (data.stars.isNotEmpty()) {
                    item(key = "xf-stars") {
                        FestivalStars(data.stars, side, onOpen)
                    }
                }
                if (data.postcards.isNotEmpty()) {
                    item(key = "xf-postcards") {
                        FestivalPostcards(data.postcards, side, onOpen)
                    }
                }
                if (data.carols.isNotEmpty()) {
                    item(key = "xf-carol") {
                        FestivalCarol(data.carols, side, onOpen)
                    }
                }
                if (family.isNotEmpty()) {
                    item(key = "xf-family") {
                        FestivalShelf(Icons.Rounded.Movie, "Family night", family, side, onOpen)
                    }
                }
                if (shows.isNotEmpty()) {
                    item(key = "xf-shows") {
                        FestivalShelf(Icons.Rounded.Tv, "Christmas series", shows, side, onOpen)
                    }
                }
                data.afterDark?.let { krampus ->
                    item(key = "xf-after-dark") {
                        FestivalAfterDark(krampus, side, onOpen)
                    }
                }
                if (data.specials.isNotEmpty()) {
                    item(key = "xf-specials") {
                        FestivalSpecials(data.specials, side, onOpen)
                    }
                }
                if (showReading) {
                    item(key = "xf-reading-head") {
                        Box(Modifier.padding(horizontal = side)) {
                            FestivalHeading(Icons.Rounded.MenuBook, "By the fireplace")
                        }
                    }
                    if (ebooksOn && data.books.isNotEmpty()) {
                        item(key = "xf-books") {
                            FestivalReadingShelf(Icons.Rounded.MenuBook, "Christmas books", data.books, side) {
                                openPage("ebooks")
                            }
                        }
                    }
                    if (mangaOn && data.manga.isNotEmpty()) {
                        item(key = "xf-manga") {
                            FestivalReadingShelf(Icons.Rounded.CollectionsBookmark, "Winter manga", data.manga, side) {
                                openPage("manga")
                            }
                        }
                    }
                }
            }
        }

        // Floating Back button over the hero, matching DetailScreen.
        Row(
            Modifier
                .statusBarsPadding()
                .padding(start = 14.dp, top = 8.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x66000000))
                .clickable(onClick = onBack)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Home", tint = Color.White, modifier = Modifier.size(18.dp))
            Text("Back", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun FestivalHeading(icon: ImageVector, title: String, subtitle: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = XfGold, modifier = Modifier.size(26.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, color = HarborColors.InkMuted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FestivalHero(
    data: MidwinterData,
    today: LocalDate,
    side: Dp,
    wide: Boolean,
    myListIds: Set<String>,
    onOpen: (Meta) -> Unit,
    onToggleList: (Meta) -> Unit,
) {
    val options = remember(data, today) { Midwinter.heroOptions(data, today) }
    val todayPick = options.firstOrNull() ?: return
    var selectedId by remember(todayPick.id) { mutableStateOf(todayPick.id) }
    val active = options.firstOrNull { it.id == selectedId } ?: todayPick
    val saved = active.id in myListIds

    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (wide) 520.dp else 540.dp)
            .background(HarborColors.Canvas),
    ) {
        AsyncImage(
            model = active.background ?: active.poster,
            contentDescription = active.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to HarborColors.Canvas,
                        0.30f to HarborColors.Canvas.copy(alpha = 0.88f),
                        0.75f to HarborColors.Canvas.copy(alpha = 0.28f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(0f to Color(0x44000000), 0.55f to Color.Transparent, 1f to HarborColors.Canvas)),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = side, end = side, top = 64.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("HARBOR", color = XfGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.6.sp)
                Text(
                    "Midnight Christmas",
                    color = HarborColors.Ink,
                    fontFamily = FontFamily.Serif,
                    fontSize = if (wide) 54.sp else 38.sp,
                    lineHeight = if (wide) 56.sp else 40.sp,
                    letterSpacing = (-1.4).sp,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (active.id == todayPick.id) "TODAY'S PICK" else "MIDWINTER",
                    color = XfGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.4.sp,
                )
                Text(
                    active.name,
                    color = HarborColors.Ink,
                    fontFamily = FontFamily.Serif,
                    fontSize = if (wide) 44.sp else 30.sp,
                    lineHeight = if (wide) 46.sp else 32.sp,
                    letterSpacing = (-1.0).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val facts = buildList {
                    active.releaseInfo?.let { add(it) }
                    active.runtime?.let { add(it) }
                    active.genres?.forEach { add(it) }
                }.joinToString(" · ")
                if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 13.5.sp)
                Text("Films and shows for the coziest nights of the year.", color = HarborColors.InkMuted, fontSize = 14.sp)
                Row(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(HarborColors.Ink)
                            .clickable { onOpen(active) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("View details", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HarborColors.Canvas, modifier = Modifier.size(16.dp))
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(XfSurface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp))
                            .clickable { onToggleList(active) }
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (saved) Icons.Rounded.Check else Icons.Rounded.BookmarkBorder,
                            if (saved) "Remove from watchlist" else "Add to watchlist",
                            tint = HarborColors.Ink,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
            if (options.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    options.forEach { opt ->
                        val isSelected = opt.id == active.id
                        Column(
                            Modifier
                                .width(95.dp)
                                .clickable { selectedId = opt.id }
                                .padding(bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            AsyncImage(
                                model = opt.background ?: opt.poster,
                                contentDescription = opt.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1.7f)
                                    .clip(RoundedCornerShape(4.dp))
                                    .graphicsLayer { alpha = if (isSelected) 1f else 0.65f },
                            )
                            Text(
                                opt.name,
                                color = if (isSelected) HarborColors.Ink else HarborColors.InkMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(if (isSelected) XfGold else Color.Transparent),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FestivalLaunch(
    side: Dp,
    ebooksOn: Boolean,
    mangaOn: Boolean,
    onJump: (String) -> Unit,
) {
    val links = buildList {
        add(Triple(Icons.Rounded.Movie, "Movies", "xf-classics"))
        add(Triple(Icons.Rounded.Tv, "Shows", "xf-shows"))
        if (ebooksOn) add(Triple(Icons.Rounded.MenuBook, "Christmas books", "xf-books"))
        if (mangaOn) add(Triple(Icons.Rounded.CollectionsBookmark, "Manga", "xf-manga"))
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = side),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        links.forEach { (icon, label, target) ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(XfSurface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(5.dp))
                    .clickable { onJump(target) }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, null, tint = XfGold, modifier = Modifier.size(22.dp))
                Text(label, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FestivalAdvent(
    advent: List<Meta>,
    today: LocalDate,
    side: Dp,
    wide: Boolean,
    onOpen: (Meta) -> Unit,
) {
    val openDoors = remember(advent.size, today) { Midwinter.adventDoorsOpen(advent.size, today) }
    var selected by remember { mutableStateOf<Int?>(null) }
    val dayIndex = if (selected != null && selected!! < openDoors) selected!! else openDoors - 1
    val active = if (dayIndex in advent.indices) advent[dayIndex] else null
    val dateFmt = remember(I18n.code) { DateTimeFormatter.ofPattern("d MMMM", I18n.locale) }
    fun dateLabel(idx: Int): String = LocalDate.of(today.year, 12, idx + 1).format(dateFmt)

    Column(Modifier.fillMaxWidth().padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        FestivalHeading(
            Icons.Rounded.CalendarMonth,
            "Advent calendar",
            "One door opens each day until Christmas Eve.",
        )
        val storyCard: @Composable (Modifier) -> Unit = { mod ->
            Column(
                mod
                    .clip(RoundedCornerShape(8.dp))
                    .background(XfSurface)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (active != null) dateLabel(dayIndex) else "Midwinter",
                    color = XfGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    active?.name ?: "One door opens each day until Christmas Eve.",
                    color = HarborColors.Ink,
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    lineHeight = 26.sp,
                )
                if (active != null) {
                    val facts = listOfNotNull(active.releaseInfo, active.runtime).joinToString(" · ")
                    if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 13.sp)
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(HarborColors.Ink)
                            .clickable { onOpen(active) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text("View details", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text("$openDoors / 24", color = HarborColors.InkSubtle, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
        val doorsGrid: @Composable (Modifier) -> Unit = { mod ->
            val cols = if (wide) 6 else 4
            Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                advent.chunked(cols).forEachIndexed { rowIdx, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { colIdx, meta ->
                            val i = rowIdx * cols + colIdx
                            val unlocked = i < openDoors
                            val isSelected = unlocked && dayIndex == i
                            val isToday = today.monthValue == 12 && i == today.dayOfMonth - 1
                            val shape = RoundedCornerShape(6.dp)
                            if (unlocked) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(2f / 3f)
                                        .clip(shape)
                                        .background(XfSurface)
                                        .border(
                                            width = if (isSelected || isToday) 1.5.dp else 1.dp,
                                            color = if (isSelected || isToday) XfGold else HarborColors.EdgeSoft,
                                            shape = shape,
                                        )
                                        .clickable { selected = i }
                                        .semantics { contentDescription = "Door ${i + 1}: ${meta.name}" },
                                ) {
                                    AsyncImage(
                                        model = meta.poster,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (isToday) XfGold else Color(0xB3000000))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            "${i + 1}",
                                            color = if (isToday) HarborColors.Canvas else Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            } else {
                                val lockedDesc = "Opens on ${dateLabel(i)}"
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(2f / 3f)
                                        .clip(shape)
                                        .background(XfSurface.copy(alpha = 0.72f))
                                        .border(1.dp, HarborColors.EdgeSoft, shape)
                                        .semantics { contentDescription = lockedDesc },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${i + 1}", color = HarborColors.InkMuted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Top) {
                storyCard(Modifier.width(260.dp))
                doorsGrid(Modifier.weight(1f))
            }
        } else {
            storyCard(Modifier.fillMaxWidth())
            doorsGrid(Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FestivalNightPlanner(
    data: MidwinterData,
    side: Dp,
    wide: Boolean,
    myListIds: Set<String>,
    onOpen: (Meta) -> Unit,
    onSaveAll: (List<Meta>) -> Unit,
) {
    var moodIndex by remember { mutableIntStateOf(if (data.moods.size > 1) 1 else 0) }
    var timeChoice by remember { mutableIntStateOf(2) }
    var planIndex by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf(false) }

    val currentMood = data.moods.getOrNull(moodIndex) ?: data.moods.first()
    val plans = remember(currentMood, timeChoice) {
        val maxMin = Midwinter.NIGHT_TIME_OPTIONS.getOrElse(timeChoice) { 240 }
        Midwinter.nightPlans(currentMood.metas, maxMin, Midwinter.nightPlanCount(timeChoice))
    }
    val safePlanIdx = if (plans.isEmpty()) 0 else planIndex % plans.size
    val picks = plans.getOrNull(safePlanIdx).orEmpty()
    val total = remember(picks) { picks.sumOf { Midwinter.runtimeMinutes(it) } }
    val allAlreadySaved = picks.isNotEmpty() && picks.all { it.id in myListIds }
    val shape = RoundedCornerShape(10.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = side)
            .clip(shape)
            .background(XfSurface)
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .padding(if (wide) 24.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CardGiftcard, null, tint = XfGold, modifier = Modifier.size(18.dp))
                Text("MIDWINTER", color = XfGold, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
            }
            Text("Plan your Christmas night", color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Choose a mood and the time you have to put together a festive movie night.", color = HarborColors.InkMuted, fontSize = 13.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("What are you in the mood for?", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                data.moods.forEachIndexed { i, mood ->
                    XfOptionPill(mood.label, active = i == moodIndex) {
                        moodIndex = i
                        planIndex = 0
                        saved = false
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("How much time do you have?", color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Midwinter.NIGHT_TIME_OPTIONS.forEachIndexed { i, minutes ->
                    val label = if (i == 0) "One film" else "Up to ${minutes / 60} hours"
                    XfOptionPill(label, active = i == timeChoice) {
                        timeChoice = i
                        planIndex = 0
                        saved = false
                    }
                }
            }
        }
        if (picks.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val heading = when {
                    picks.size >= 3 -> "Your Christmas movie marathon"
                    picks.size == 2 -> "Your festive double feature"
                    else -> "Your Christmas screening"
                }
                Text(heading, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("$total min total", color = XfGold, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(picks, key = { "plan-${it.id}" }) { meta ->
                        FestivalFilmCard(meta, onOpen)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (plans.size > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(HarborColors.Canvas.copy(alpha = 0.5f))
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                                    .clickable(enabled = safePlanIdx > 0) {
                                        planIndex = (safePlanIdx - 1).coerceAtLeast(0)
                                        saved = false
                                    }
                                    .padding(6.dp),
                            ) {
                                Icon(Icons.Rounded.ChevronLeft, "Previous", tint = if (safePlanIdx > 0) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
                            }
                            Text("${safePlanIdx + 1} / ${plans.size}", color = HarborColors.InkMuted, fontSize = 12.sp)
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(HarborColors.Canvas.copy(alpha = 0.5f))
                                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                                    .clickable {
                                        planIndex = (safePlanIdx + 1) % plans.size
                                        saved = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("Next", color = HarborColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Icon(Icons.Rounded.ChevronRight, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp))
                            }
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                            .clickable {
                                onSaveAll(picks)
                                saved = true
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            if (saved || allAlreadySaved) "Saved to watchlist" else "Add to watchlist",
                            color = if (saved || allAlreadySaved) XfGold else HarborColors.Ink,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun XfOptionPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (active) XfGold else HarborColors.Canvas.copy(alpha = 0.55f))
            .border(1.dp, if (active) XfGold else HarborColors.EdgeSoft, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun FestivalFilmCard(meta: Meta, onOpen: (Meta) -> Unit) {
    val width = 128.dp * HarborDisplay.settings.posterScale
    Column(
        Modifier
            .width(width)
            .clickable { onOpen(meta) },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(XfSurface),
        ) {
            AsyncImage(
                model = meta.poster,
                contentDescription = meta.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            meta.genres?.firstOrNull()?.let { genre ->
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(genre, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
        Text(meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = listOfNotNull(meta.releaseInfo, meta.runtime).joinToString(" · ")
        if (sub.isNotEmpty()) Text(sub, color = HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        meta.imdbRating?.let { rating ->
            Text("IMDb $rating", color = XfGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FestivalShelf(icon: ImageVector, title: String, items: List<Meta>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.padding(horizontal = side)) { FestivalHeading(icon, title) }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.distinctBy { it.id }, key = { it.id }) { meta -> FestivalFilmCard(meta, onOpen) }
        }
    }
}

@Composable
private fun FestivalCreators(
    creators: List<MidwinterSpotlight>,
    side: Dp,
    wide: Boolean,
    onOpen: (Meta) -> Unit,
) {
    var index by remember { mutableIntStateOf(0) }
    var auto by remember { mutableStateOf(false) }
    LaunchedEffect(auto, creators.size) {
        if (!auto || creators.size <= 1) return@LaunchedEffect
        while (true) {
            delay(9_000)
            index = (index + 1) % creators.size
        }
    }
    val person = creators.getOrNull(index) ?: return
    val lead = person.lead

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = side),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f)) { FestivalHeading(Icons.Rounded.Person, "Behind the Christmas classics") }
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (auto) XfGold.copy(alpha = 0.18f) else XfSurface)
                    .border(1.dp, if (auto) XfGold else HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                    .clickable { auto = !auto }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(13.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (auto) XfGold else Color.Transparent)
                        .border(1.dp, if (auto) XfGold else HarborColors.InkMuted, RoundedCornerShape(3.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (auto) Icon(Icons.Rounded.Check, null, tint = HarborColors.Canvas, modifier = Modifier.size(10.dp))
                }
                Text("Auto-advance", color = HarborColors.InkMuted, fontSize = 11.5.sp)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(creators, key = { _, p -> p.name }) { i, p ->
                val selected = i == index
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) XfGold else XfSurface)
                        .border(1.dp, if (selected) XfGold else HarborColors.EdgeSoft, RoundedCornerShape(50))
                        .clickable { index = i }
                        .padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (p.portrait != null) {
                        AsyncImage(
                            model = p.portrait,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(26.dp).clip(CircleShape),
                        )
                    }
                    Text(
                        p.name,
                        color = if (selected) HarborColors.Canvas else HarborColors.Ink,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = side)
                .height(if (wide) 190.dp else 155.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(XfSurface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)),
        ) {
            lead?.background?.let { bg ->
                AsyncImage(model = bg, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Color(0xE6121316), 0.65f to Color(0x88121316), 1f to Color(0x33121316))))
            }
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("BEHIND THE CHRISTMAS CLASSICS", color = XfGold, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Text(person.name, color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = 24.sp)
                if (lead != null) {
                    Text(listOfNotNull(lead.name, lead.releaseInfo).joinToString(" · "), color = HarborColors.InkMuted, fontSize = 12.5.sp)
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(person.items.distinctBy { it.id }, key = { "${person.name}-${it.id}" }) { meta -> FestivalFilmCard(meta, onOpen) }
        }
    }
}

@Composable
private fun FestivalEditorialBlock(
    title: String,
    items: List<Meta>,
    art: String?,
    side: Dp,
    onOpen: (Meta) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = side)
                .height(112.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(XfSurface)
                .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp)),
        ) {
            if (art != null) {
                AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Color(0xE6121316), 0.7f to Color(0x99121316), 1f to Color(0x33121316))))
            }
            Column(Modifier.align(Alignment.CenterStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("${items.size} titles", color = XfGold, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Text(title, color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = 22.sp)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.distinctBy { it.id }, key = { "$title-${it.id}" }) { meta -> FestivalFilmCard(meta, onOpen) }
        }
    }
}

@Composable
private fun FestivalCollections(collections: List<MidwinterRow>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.padding(horizontal = side)) {
            FestivalHeading(Icons.Rounded.CollectionsBookmark, "Find your kind of Christmas")
        }
        collections.forEach { row ->
            FestivalEditorialBlock(row.title, row.metas, row.metas.firstOrNull()?.background, side, onOpen)
        }
    }
}

@Composable
private fun FestivalStars(stars: List<MidwinterSpotlight>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.padding(horizontal = side)) {
            FestivalHeading(Icons.Rounded.Person, "Familiar faces")
        }
        stars.forEach { star ->
            FestivalEditorialBlock(star.name, star.items, star.portrait ?: star.lead?.background, side, onOpen)
        }
    }
}

@Composable
private fun FestivalPostcards(postcards: List<Pair<String, Meta>>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.padding(horizontal = side)) {
            FestivalHeading(Icons.Rounded.Public, "Postcards from Christmas")
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(postcards, key = { (place, m) -> "$place-${m.id}" }) { (place, meta) ->
                Row(
                    Modifier
                        .width(248.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(XfSurface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                        .clickable { onOpen(meta) }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = meta.poster,
                        contentDescription = meta.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(place.uppercase(), color = XfGold, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                        Text(meta.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(meta.releaseInfo, meta.runtime).joinToString(" · ")
                        if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FestivalCarol(carols: List<Meta>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.padding(horizontal = side)) {
            FestivalHeading(Icons.Rounded.MenuBook, "One story, four Christmases")
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(carols, key = { "carol-${it.id}" }) { meta ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        meta.releaseInfo.orEmpty(),
                        color = XfGold,
                        fontFamily = FontFamily.Serif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FestivalFilmCard(meta, onOpen)
                }
            }
        }
    }
}

@Composable
private fun FestivalAfterDark(meta: Meta, side: Dp, onOpen: (Meta) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = side)
            .height(210.dp)
            .clip(shape)
            .background(XfSurface)
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .clickable { onOpen(meta) },
    ) {
        AsyncImage(
            model = meta.background ?: meta.poster,
            contentDescription = meta.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Color(0xEE121316), 0.65f to Color(0xAA121316), 1f to Color(0x44121316))))
        Column(Modifier.align(Alignment.CenterStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.NightsStay, null, tint = XfGold, modifier = Modifier.size(24.dp))
            Text("Dark Christmas", color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = 26.sp)
            Text(listOfNotNull(meta.name, meta.releaseInfo).joinToString(" · "), color = HarborColors.InkMuted, fontSize = 13.5.sp)
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(HarborColors.Ink)
                    .clickable { onOpen(meta) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("View details", color = HarborColors.Canvas, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun FestivalSpecials(specials: List<Meta>, side: Dp, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.padding(horizontal = side)) {
            FestivalHeading(Icons.Rounded.Star, "Short & sweet")
        }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(specials.distinctBy { it.id }, key = { "special-${it.id}" }) { meta ->
                Row(
                    Modifier
                        .width(236.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(XfSurface)
                        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                        .clickable { onOpen(meta) }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(
                        model = meta.poster,
                        contentDescription = meta.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        meta.runtime?.let { Text(it, color = XfGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                        Text(meta.name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(meta.releaseInfo, meta.imdbRating?.let { "IMDb $it" }).joinToString(" · ")
                        if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FestivalReadingShelf(
    icon: ImageVector,
    title: String,
    items: List<MidwinterReadingJson>,
    side: Dp,
    onOpen: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = side)) { FestivalHeading(icon, title) }
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.title }) { item ->
                Column(
                    Modifier
                        .width(124.dp * HarborDisplay.settings.posterScale)
                        .clickable(onClick = onOpen),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    AsyncImage(
                        model = item.cover,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(XfSurface),
                    )
                    Text(item.title, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOf(item.year, item.author).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, color = HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
