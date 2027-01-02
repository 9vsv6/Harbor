package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.glass
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.ebook.Ebook
import app.harbor.android.data.ebook.EbookMetadata
import app.harbor.android.data.ebook.EbookNytBook
import app.harbor.android.data.ebook.EbookNytSnapshot
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborFonts
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val PaperCream = Color(0xFFEFE7D8)
private val PaperDim = Color(0xFFD9CFBD)
private val PaperInk = Color(0xFF3D382E)
private val BoardDark = Color(0xFF201D19)

/**
 * Mirrors PC src/views/ebook/ebook-book3d.tsx and src/views/ebook-book3d.css.
 * Renders a 3D hardcover book with spine crease, striped paper edge, and animated
 * cover-opening reveal (cream paper page with title, author, rule, and drifting excerpt).
 */
@Composable
internal fun Book3DCard(
    book: Ebook,
    modifier: Modifier = Modifier,
    titleLanguage: String = "auto",
    openPreview: Boolean = false,
    liftMode: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dir = if (rtl) -1f else 1f
    val density = LocalDensity.current.density
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val active = openPreview || pressed

    val coverAngle by animateFloatAsState(
        targetValue = if (active && !liftMode) -58f * dir else 0f,
        animationSpec = tween(durationMillis = if (active) 560 else 380, easing = FastOutSlowInEasing),
        label = "hbk-cover-open",
    )
    val blockTurn by animateFloatAsState(
        targetValue = if (active) (if (liftMode) -11f else -15f) * dir else 0f,
        animationSpec = tween(durationMillis = if (active) 460 else 380, easing = FastOutSlowInEasing),
        label = "hbk-block-turn",
    )
    val liftScale by animateFloatAsState(
        targetValue = if (active && liftMode) 1.05f else 1f,
        animationSpec = tween(durationMillis = 170),
        label = "hbk-lift-scale",
    )
    val edgeAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.72f,
        animationSpec = tween(durationMillis = 240),
        label = "hbk-edge-alpha",
    )

    // The page inside only exists while the cover is open: a shelf of closed books has nothing running behind it.
    val showsPage by remember { derivedStateOf { coverAngle != 0f } }

    val displayTitle = EbookMetadata.ebookTitleForLanguage(book, titleLanguage)
    val coverShape = RoundedCornerShape(2.dp, 8.dp, 8.dp, 2.dp)

    Box(
        modifier
            .aspectRatio(2f / 3f)
            .graphicsLayer {
                cameraDistance = 14f * density
                rotationY = blockTurn
                scaleX = liftScale
                scaleY = liftScale
            },
    ) {
        // Cream interior paper block (.hbk-paper) revealed as the cover swings open.
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 4.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
                .clip(coverShape)
                .background(PaperCream),
        ) {
            if (showsPage || active) BookPage(book, displayTitle, active)
        }

        // Right-side (or left-side in RTL) striped paper page stack (.hbk-edge).
        Canvas(
            Modifier
                .align(Alignment.CenterEnd)
                .width(7.dp)
                .fillMaxHeight()
                .padding(vertical = 3.dp)
                .graphicsLayer { alpha = edgeAlpha },
        ) {
            drawRect(PaperCream)
            var x = 0f
            while (x < size.width) {
                drawLine(PaperDim, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.2f)
                x += 3f
            }
        }

        // Front hardcover board (.hbk-cover) hinged on the spine.
        Box(
            Modifier
                .fillMaxSize()
                .padding(end = 4.dp)
                .graphicsLayer {
                    cameraDistance = 14f * density
                    transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                    rotationY = coverAngle
                }
                .shadow(if (active && liftMode) 16.dp else 10.dp, coverShape)
                .clip(coverShape)
                .background(BoardDark),
        ) {
            // A cover its site no longer has shows the title, as a book without one does.
            var coverFailed by remember(book.cover) { mutableStateOf(false) }
            if (book.cover != null && !coverFailed) {
                AsyncImage(book.cover, displayTitle, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { coverFailed = true })
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(HarborColors.Elevated, BoardDark)))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        displayTitle,
                        fontFamily = HarborFonts.family("sentient"),
                        color = HarborColors.Ink,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Spine crease highlight & shadow (.hbk-cover::before).
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(9.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            if (rtl) listOf(Color.Transparent, Color.White.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.48f))
                            else listOf(Color.Black.copy(alpha = 0.48f), Color.White.copy(alpha = 0.08f), Color.Transparent),
                        ),
                    ),
            )
            // Subtle glossy rim light.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .width(1.5.dp)
                    .fillMaxHeight()
                    .background(Color.Black.copy(alpha = 0.34f)),
            )
        }
    }
}

/** The page seen as the cover swings open: title, author, and an excerpt that drifts slowly by. */
@Composable
private fun BookPage(book: Ebook, displayTitle: String, active: Boolean) {
    val drift = rememberInfiniteTransition(label = "hbk-page-drift").animateFloat(
        initialValue = 0f,
        targetValue = if (active) -18f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "hbk-drift-y",
    )
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp),
    ) {
        Text(
            displayTitle,
            color = PaperInk,
            fontFamily = HarborFonts.family("sentient"),
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (book.authors.isNotEmpty()) {
            Text(
                book.authors.joinToString(", "),
                color = PaperInk.copy(alpha = 0.62f),
                fontSize = 8.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Box(
            Modifier
                .padding(vertical = 6.dp)
                .fillMaxWidth(0.34f)
                .height(1.dp)
                .background(PaperInk.copy(alpha = 0.34f)),
        )
        if (book.description.isNotBlank()) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(1.dp))) {
                Text(
                    book.description.take(260),
                    color = PaperInk.copy(alpha = 0.76f),
                    fontSize = 7.5.sp,
                    lineHeight = 11.5.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { translationY = drift.value },
                )
            }
        }
        Text(
            book.providerId.substringBefore(':').uppercase(),
            color = PaperInk.copy(alpha = 0.44f),
            fontSize = 6.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
    }
}

/**
 * Mirrors PC src/views/ebook-showcase.css (.ebook-details-book-cover):
 * accent rear board, 9dp repeating striped pages, 4dp spine groove, soft shadow.
 */
@Composable
internal fun DetailBook3DCover(
    book: Ebook,
    modifier: Modifier = Modifier,
    titleLanguage: String = "auto",
) {
    val accentRear = HarborColors.Accent.copy(alpha = 0.36f)
    val coverShape = RoundedCornerShape(3.dp, 10.dp, 10.dp, 3.dp)
    val displayTitle = EbookMetadata.ebookTitleForLanguage(book, titleLanguage)

    Box(modifier.aspectRatio(2f / 3f).padding(end = 8.dp, bottom = 4.dp)) {
        // Rear hardcover board (.ebook-details-book-rear)
        Box(
            Modifier
                .fillMaxSize()
                .offset(x = 7.dp, y = 4.dp)
                .clip(coverShape)
                .background(Color(0xFF252936))
                .background(accentRear),
        )
        // Striped page stack (.ebook-details-book-pages)
        Canvas(
            Modifier
                .align(Alignment.CenterEnd)
                .offset(x = 5.dp)
                .width(9.dp)
                .fillMaxHeight()
                .padding(vertical = 7.dp)
                .clip(RoundedCornerShape(0.dp, 5.dp, 5.dp, 0.dp)),
        ) {
            drawRect(Color(0xFFF5EEE3))
            var x = 0f
            while (x < size.width) {
                drawLine(Color(0xFFC8BDAB), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                drawLine(Color(0xFFD2C7B6), Offset(x + 2f, 0f), Offset(x + 2f, size.height), strokeWidth = 1f)
                x += 4f
            }
        }
        // Front poster (.ebook-details-book-poster)
        Box(
            Modifier
                .fillMaxSize()
                .shadow(14.dp, coverShape)
                .glass(coverShape, HarborColors.Elevated),
        ) {
            // A cover its site no longer has shows the title, as a book without one does.
            var coverFailed by remember(book.cover) { mutableStateOf(false) }
            if (book.cover != null && !coverFailed) {
                AsyncImage(book.cover, displayTitle, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onError = { coverFailed = true })
            } else {
                Text(
                    displayTitle,
                    Modifier.padding(16.dp).align(Alignment.Center),
                    fontFamily = HarborFonts.family("sentient"),
                    color = HarborColors.Ink,
                )
            }
            // Spine groove (.ebook-details-book-spine)
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Black.copy(alpha = 0.28f), Color.White.copy(alpha = 0.13f), Color.Black.copy(alpha = 0.14f)),
                        ),
                    ),
            )
        }
    }
}

/**
 * Mirrors PC src/views/ebook-hero.css and src/views/ebook.tsx EBookHero:
 * library photo backdrop with fade mask, curved canvas paper sweep, Sentient display face,
 * NYT rank badge, floating 3D book with ground shadow, and animated pill stepper.
 */
@Composable
internal fun EbookHeroShowcase(
    books: List<Ebook>,
    nytSnapshot: EbookNytSnapshot?,
    titleLanguage: String,
    onOpen: (Ebook) -> Unit,
    onSources: () -> Unit,
) {
    var index by remember(books) { mutableIntStateOf(0) }
    LaunchedEffect(books) {
        while (books.size > 1) {
            delay(8000)
            index = (index + 1) % books.size
        }
    }
    val density = LocalDensity.current.density

    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val swipeSlop = with(LocalDensity.current) { 48.dp.toPx() }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .pointerInput(books, rtl) {
                var travel = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travel = 0f },
                    onDragEnd = {
                        if (books.size > 1 && kotlin.math.abs(travel) > swipeSlop) {
                            val forward = if (rtl) travel > 0 else travel < 0
                            index = (index + if (forward) 1 else books.size - 1) % books.size
                        }
                    },
                ) { change, dx -> change.consume(); travel += dx }
            }
            .heightIn(min = 340.dp)
            // The photo is drawn slightly larger than the hero; unclipped, its edge showed as a strip below.
            .clipToBounds()
            .background(HarborColors.Canvas),
    ) {
        val wide = maxWidth > 620.dp
        val heroWidth = maxWidth
        val canvasColor = HarborColors.Canvas

        // Library background photo (.ebook-hero-library-photo, PC public/ebook-hero-open-books.png)
        AsyncImage(
            model = "file:///android_asset/ebook-hero-open-books.webp",
            contentDescription = null,
            modifier = Modifier
                .matchParentSize()
                // Ends just inside the shade, whose own last row is half a pixel: the photo showed there as a line.
                .padding(bottom = 1.dp)
                .graphicsLayer { alpha = 0.34f; scaleX = 1.04f; scaleY = 1.04f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) },
            contentScale = ContentScale.Crop,
        )

        // Curved paper sweep (.ebook-hero-paper-shape) + bottom fade to canvas
        // A phone has no room beside the text: there the sweep left a strip of the photo with a hard edge.
        if (!wide) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to canvasColor.copy(alpha = 0.6f), 0.3f to canvasColor.copy(alpha = 0.35f), 0.65f to canvasColor.copy(alpha = 0.7f), 0.98f to canvasColor,
        )))
        else Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val sweepX = w * 0.72f
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(sweepX, 0f)
                cubicTo(sweepX + w * 0.08f, h * 0.34f, sweepX - w * 0.06f, h * 0.68f, sweepX + w * 0.04f, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path, color = canvasColor.copy(alpha = 0.94f))
            drawRect(
                brush = Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    0.86f to canvasColor.copy(alpha = 0.88f),
                    1.0f to canvasColor,
                ),
                topLeft = Offset.Zero,
                size = Size(w, h),
            )
        }
        // With a backdrop the canvas isn't the page: the hero ended in a hard line.
        app.harbor.android.ui.theme.PageFade(Modifier.matchParentSize())

        val current = books.getOrNull(index)
        val nytMatch: EbookNytBook? = current?.let { EbookMetadata.nytBestsellerFor(nytSnapshot, it)?.first }

        Crossfade(current, animationSpec = tween(700), label = "ebook-hero-fade") { book ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (wide) 52.dp else 24.dp,
                        end = if (wide) 48.dp else 20.dp,
                        // A phone's hero runs up under the status bar and the floating Search and picture:
                        // its text starts below them (it sat under the clock).
                        // A tablet's floating Search sits at the top right, where the book stands: start below it.
                        top = if (wide) 128.dp else androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + app.harbor.android.ui.PhoneSectionBarHeight,
                        bottom = 52.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (wide) 44.dp else 18.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (nytMatch != null) "NYT BESTSELLER #${nytMatch.rank}" else if (book == null) app.harbor.android.i18n.I18n.tr("Library").uppercase() else "FEATURED BOOK",
                            fontSize = 11.sp,
                            letterSpacing = 2.2.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = HarborColors.Accent,
                        )
                        if (nytMatch != null && nytMatch.weeksOnList > 1) {
                            Text(
                                "${nytMatch.weeksOnList}w on list",
                                fontSize = 11.sp,
                                color = HarborColors.InkSubtle,
                            )
                        }
                    }
                    val title = book?.let { EbookMetadata.ebookTitleForLanguage(it, titleLanguage) } ?: "eBooks"
                    // A long word ("Frankenstein;") broke mid-word at the full size: the size comes down until
                    // the longest word fits the text column. Two lines are always kept, so the hero
                    // doesn't jump in height from one book to the next.
                    val column = heroWidth - if (wide) (52 + 48 + 44 + 210).dp else (24 + 20 + 18 + 118).dp
                    val longest = title.split(' ').maxOf { it.length }.coerceAtLeast(1)
                    val size = minOf(if (wide) 44f else 30f, column.value / (longest * 0.58f)).coerceAtLeast(18f)
                    NameText(
                        title,
                        fontSize = size.sp,
                        lineHeight = (size * 1.06f).sp,
                        fontFamily = HarborFonts.family("sentient"),
                        color = HarborColors.Ink,
                        minLines = if (book == null) 1 else 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book != null && book.authors.isNotEmpty()) {
                        Text(
                            book.authors.take(2).joinToString(", "),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = HarborColors.InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        book?.description?.takeIf(String::isNotBlank)
                            ?: "Open books from a folder, install an extension, or connect your own library.",
                        fontSize = 13.5.sp,
                        lineHeight = 21.sp,
                        color = HarborColors.InkMuted,
                        minLines = if (wide) 3 else 2,
                        maxLines = if (wide) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book != null) {
                        val metaParts = buildList {
                            book.year?.let { add(it.toString()) }
                            book.pages?.let { add("$it pages") }
                            EbookMetadata.subjectLabels(book.genres).firstOrNull()?.let { add(it) }
                        }
                        if (metaParts.isNotEmpty() || book.readerRating != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                book.readerRating?.let { rating ->
                                    Icon(Icons.Rounded.Star, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                                    Text("%.1f".format(rating), fontSize = 12.5.sp, color = HarborColors.Ink)
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(metaParts.joinToString(" · "), fontSize = 12.5.sp, color = HarborColors.InkSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { if (book != null) onOpen(book) else onSources() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = HarborColors.Solid, contentColor = HarborColors.OnSolid),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (book == null) "Set up eBooks" else "Book Details", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }

                // Floating tilted 3D book (.ebook-hero-book-object + .ebook-hero-book-shadow)
                if (book != null) {
                    Box(
                        Modifier
                            .width(if (wide) 210.dp else 118.dp)
                            .clickable { onOpen(book) },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.88f)
                                .height(16.dp)
                                .offset(y = 10.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                                    ),
                                ),
                        )
                        Box(
                            Modifier.graphicsLayer {
                                cameraDistance = 12f * density
                                rotationY = -14f
                                rotationZ = 2.5f
                            },
                        ) {
                            Book3DCard(book = book, titleLanguage = titleLanguage, openPreview = false)
                        }
                    }
                }
            }
        }

        // Left / right arrows + Pill stepper (.ebook-hero-stepper, mirrors PC EBookLibraryHero)
        if (books.size > 1) {
            // On a phone the arrows sat on the author line and the cover: there a swipe turns the book
            // instead (the arrows stay on wider screens, as on PC).
            if (wide) Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { index = (index - 1 + books.size) % books.size },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = HarborColors.Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
            }
            if (wide) Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { index = (index + 1) % books.size },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next", tint = HarborColors.Ink.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
            }
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (wide) 52.dp else 24.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                books.indices.forEach { i ->
                    val pillWidth by animateDpAsState(if (i == index) 32.dp else 16.dp, tween(200), label = "hero-pill")
                    Box(
                        Modifier
                            .width(pillWidth)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(if (i == index) HarborColors.Accent else HarborColors.InkSubtle.copy(alpha = 0.4f))
                            .clickable { index = i },
                    )
                }
            }
        }
    }
}
