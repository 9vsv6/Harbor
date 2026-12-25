package app.harbor.android.ui

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.LocalTextStyle
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.AddonClient
import app.harbor.android.data.Meta
import app.harbor.android.data.Midwinter
import app.harbor.android.data.MidwinterData
import app.harbor.android.data.MidwinterReadingJson
import app.harbor.android.data.MidwinterRow
import app.harbor.android.data.MidwinterSpotlight
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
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

// PC christmas-festival.css & christmas-frost.css tokens
internal val XfIce = Color(0xFFA9C6E6)
internal val XfFrostSurface = XfIce.copy(alpha = 0.06f)
internal val XfFrostEdge = XfIce.copy(alpha = 0.16f)
internal val XfFrostAccent = lerp(HarborColors.Ink, XfIce, 0.70f)
internal val XfFrostOverline = lerp(HarborColors.Ink, XfIce, 0.40f)
internal val XfTodayRing = Color(0xFFDBE9F7)
internal val XfTodayBadgeInk = Color(0xFF0F1A26)
internal val XfSurface = lerp(HarborColors.Surface, Color(0xFF203449), 0.28f)
internal val XfGold = lerp(HarborColors.Ink, Color(0xFFD6B47C), 0.65f)
internal val XfDoorInk = Color(0xFFF5EAD8)
internal val XfDoorInnerBorder = Color(0x55B7A887)
internal val XfDoorSelectedBorder = Color(0xFFE2BF7E)
internal val XfDoorGradientBottom = Color(0xF0101922)

// PC christmas-advent.css gift-wrap palette
private val GiftRed = Color(0xFF8F1F2A)
private val GiftRedDeep = Color(0xFF5E1219)
private val GiftGold = Color(0xFFE2B867)
private val GiftGoldDeep = Color(0xFFB9853A)
private val GiftGoldLight = Color(0xFFF6DC9F)

/** PC `@container christmas-festival` & `christmas-advent` responsive breakpoints. */
private data class FestivalLayout(val pageWidth: Dp) {
    val narrow: Boolean get() = pageWidth <= 650.dp
    val medium: Boolean get() = pageWidth > 650.dp && pageWidth <= 1000.dp
    val wide: Boolean get() = pageWidth > 1000.dp
    val frostSplit: Boolean get() = pageWidth > 860.dp

    val side: Dp get() = (pageWidth * 0.04f).coerceIn(20.dp, 52.dp)
    val adventCols: Int get() = when {
        pageWidth >= 1080.dp -> 12
        pageWidth >= 720.dp -> 8
        pageWidth >= 540.dp -> 6
        pageWidth >= 360.dp -> 4
        else -> 3
    }
    val postcardsCols: Int get() = when { narrow -> 1; medium -> 2; else -> 3 }
    val specialsCols: Int get() = when { narrow -> 1; medium -> 2; else -> 4 }
    val carolCols: Int get() = if (narrow) 2 else 4
    val railCols: Int get() = if (wide) 6 else 3
    val editorialCols: Int get() = when { narrow -> 2; medium -> 4; else -> 6 }
    val scrollCardWidth: Dp get() = (pageWidth * 0.14f).coerceIn(145.dp, 246.dp)
}

@Composable
internal fun rememberMidwinterAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        scale > 0f && Perf.motion
    }
}

/** Fine frost grain for shut advent doors (PC `.christmas-door:not(.is-open)`). */
internal fun DrawScope.drawShutDoorFrost() {
    drawRect(XfIce.copy(alpha = 0.04f))
    val stripeColor = XfIce.copy(alpha = 0.055f)
    val step = 9.dp.toPx()
    val stroke = 2.dp.toPx()
    val span = size.width + size.height
    var offset = -size.height
    clipRect {
        while (offset < span) {
            drawLine(
                color = stripeColor,
                start = Offset(offset, 0f),
                end = Offset(offset + size.height, size.height),
                strokeWidth = stroke,
            )
            offset += step
        }
    }
}

/** Festive gift wrap drawn in one Canvas pass per door (PC `.christmas-door-gift`). */
internal fun DrawScope.drawMidwinterGiftWrap(frame: Midwinter.GiftWrapFrame) {
    if (!frame.visible) return
    clipRect {
        val w = size.width
        val h = size.height
        val halfW = w * 0.505f
        val splitPx = frame.paperSplit * halfW
        val paperBrush = Brush.linearGradient(
            0.1f to GiftRed,
            1f to GiftRedDeep,
            start = Offset.Zero,
            end = Offset(w, h),
        )
        val sheenColor = Color.White.copy(alpha = 0.035f)
        val stripeStep = 14.dp.toPx()
        val stripeStroke = 5.dp.toPx()

        fun drawPaperHalf(left: Float) {
            if (left + halfW <= 0f || left >= w) return
            clipRect(left = left, top = 0f, right = left + halfW, bottom = h) {
                drawRect(paperBrush, topLeft = Offset(left, 0f), size = Size(halfW, h))
                var d = -h
                while (d < halfW + h) {
                    drawLine(
                        color = sheenColor,
                        start = Offset(left + d, 0f),
                        end = Offset(left + d + h, h),
                        strokeWidth = stripeStroke,
                    )
                    d += stripeStep
                }
            }
        }
        drawPaperHalf(-splitPx)
        drawPaperHalf((w - halfW) + splitPx)

        val unit = (w * 0.082f).coerceIn(10.dp.toPx(), 24.dp.toPx())
        val ribbonThick = unit * 1.2f
        val ribbonCenterY = h * 0.42f

        if (frame.horizontalRibbonAlpha > 0.01f) {
            val hBrush = Brush.verticalGradient(
                0f to GiftGoldDeep.copy(alpha = frame.horizontalRibbonAlpha),
                0.45f to GiftGold.copy(alpha = frame.horizontalRibbonAlpha),
                0.55f to GiftGoldLight.copy(alpha = frame.horizontalRibbonAlpha),
                1f to GiftGoldDeep.copy(alpha = frame.horizontalRibbonAlpha),
                startY = ribbonCenterY - ribbonThick / 2f,
                endY = ribbonCenterY + ribbonThick / 2f,
            )
            drawRect(
                brush = hBrush,
                topLeft = Offset(0f, ribbonCenterY - ribbonThick / 2f),
                size = Size(w, ribbonThick),
            )
        }

        val vOffsetPx = frame.verticalRibbonOffset * h
        if (vOffsetPx + h > 0f) {
            val leftX = w * 0.5f - ribbonThick / 2f
            val vBrush = Brush.horizontalGradient(
                0f to GiftGoldDeep,
                0.45f to GiftGold,
                0.55f to GiftGoldLight,
                1f to GiftGoldDeep,
                startX = leftX,
                endX = leftX + ribbonThick,
            )
            drawRect(
                brush = vBrush,
                topLeft = Offset(leftX, vOffsetPx),
                size = Size(ribbonThick, h),
            )
        }

        if (frame.bowAlpha > 0.01f) {
            val bowH = unit * 2.8f
            val cx = w * 0.5f
            val cy = ribbonCenterY + frame.bowOffsetY * bowH
            val loopW = unit * 2.1f
            val loopH = unit * 1.7f
            val strokeW = unit * 0.38f
            val alpha = frame.bowAlpha
            withTransform({
                translate(left = cx, top = cy)
                scale(frame.bowScale, frame.bowScale, pivot = Offset.Zero)
            }) {
                rotate(-18f, pivot = Offset(-loopW * 0.45f, 0f)) {
                    drawOval(
                        color = GiftGold.copy(alpha = alpha),
                        topLeft = Offset(-loopW * 0.95f, -loopH * 0.52f),
                        size = Size(loopW, loopH),
                        style = Stroke(width = strokeW),
                    )
                }
                rotate(18f, pivot = Offset(loopW * 0.45f, 0f)) {
                    drawOval(
                        color = GiftGold.copy(alpha = alpha),
                        topLeft = Offset(-loopW * 0.05f, -loopH * 0.52f),
                        size = Size(loopW, loopH),
                        style = Stroke(width = strokeW),
                    )
                }
                drawCircle(GiftGoldDeep.copy(alpha = alpha), radius = unit * 0.68f, center = Offset.Zero)
                drawCircle(GiftGoldLight.copy(alpha = alpha), radius = unit * 0.48f, center = Offset.Zero)
            }
        }
    }
}

/** Localized name and synopsis for today's film: TMDB overview when localized, else Cinemeta, else pick's own. */
@Composable
internal fun rememberMidwinterPickCopy(repository: Repository, pick: Meta): Pair<String, String?> {
    val heroText = rememberHeroText(pick)
    val cinemetaStory by produceState<String?>(pick.description, pick.id, pick.type) {
        value = pick.description?.takeIf { it.isNotBlank() } ?: runCatching {
            AddonClient.meta(repository.metaAddons(), pick.type, pick.id)?.description?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
    val story = heroText.description?.takeIf { !heroText.waiting && it.isNotBlank() } ?: cinemetaStory
    return heroText.name to story
}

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
 * When [phoneBar] is true (phones top-left), it matches the 44dp height of Search & Avatar.
 */
@Composable
fun MidwinterInvitation(
    compact: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    phoneBar: Boolean = false,
) {
    if (phoneBar) {
        Box(modifier) {
            Box(
                Modifier
                    .height(44.dp)
                    .shadow(14.dp, RoundedCornerShape(50), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(50))
                    .background(MidwinterNight)
                    .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
                    .clickable(onClick = onOpen),
            ) {
                MidwinterLandscape(Modifier.matchParentSize())
                Row(
                    Modifier
                        .height(44.dp)
                        .padding(start = 10.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MidwinterTree(Modifier.size(24.dp))
                    Text(
                        "Midwinter",
                        color = HarborColors.Ink,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 17.sp,
                        letterSpacing = (-0.25).sp,
                        maxLines = 1,
                    )
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        "Step inside",
                        tint = HarborColors.Ink,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 8.dp, y = (-8).dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(HarborColors.Canvas.copy(alpha = 0.88f))
                        .border(1.dp, Color(0x1FFFFFFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Shrink the Christmas banner", tint = HarborColors.InkMuted, modifier = Modifier.size(12.dp))
                }
            }
        }
        return
    }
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
fun MidwinterChip(onOpen: () -> Unit, modifier: Modifier = Modifier, phoneBar: Boolean = false) {
    Row(
        modifier
            .then(if (phoneBar) Modifier.height(44.dp) else Modifier)
            .clip(RoundedCornerShape(50))
            .background(lerp(HarborColors.Canvas, MidwinterNight, 0.85f))
            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50))
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 14.dp, top = if (phoneBar) 0.dp else 7.dp, bottom = if (phoneBar) 0.dp else 7.dp),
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

/** Tablets' Home: Midwinter at the start of the top bar, level with the search field and off the hero's art. */
@Composable
fun MidwinterTopBar(repository: Repository, onOpenPage: (String) -> Unit, modifier: Modifier = Modifier) {
    if (MidwinterHome.placement() != "small") return
    // The bar is drawn outside the pages, where LocalOpenPage isn't set.
    androidx.compose.runtime.CompositionLocalProvider(LocalOpenPage provides onOpenPage) { MidwinterEntry(
        compact = true,
        phoneBar = true,
        onDismiss = { repository.updateSettings { it.copy(seasonalGroup = it.seasonalGroup.copy(christmasDismissed = true, christmasBanner = "small")) } },
        modifier = modifier.statusBarsPadding().padding(top = 12.dp),
    ) }
}

@Composable
fun MidwinterEntry(
    compact: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    phoneBar: Boolean = false,
) {
    val open = LocalOpenPage.current
    if (HarborDisplay.settings.christmasDismissed && (HarborDisplay.settings.christmasBanner ?: "small") == "small") {
        MidwinterChip(onOpen = { open("midwinter") }, modifier = modifier, phoneBar = phoneBar)
    } else {
        MidwinterInvitation(compact, onOpen = { open("midwinter") }, onDismiss = onDismiss, modifier = modifier, phoneBar = phoneBar)
    }
}

// ---------------- Festival Page (PC christmas-view.tsx + christmas-festival.tsx + christmas-festival.css) ----------------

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
        val layout = remember(maxWidth) { FestivalLayout(maxWidth) }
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

            val itemOrder = remember(data, classics, family, shows, showReading, ebooksOn, mangaOn) {
                buildList {
                    add("xf-hero")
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
                verticalArrangement = Arrangement.spacedBy(if (layout.narrow) 36.dp else 52.dp),
            ) {
                item(key = "xf-hero") {
                    FestivalFrostHero(
                        repository = repository,
                        data = data,
                        today = today,
                        layout = layout,
                        myListIds = myListIds,
                        ebooksOn = ebooksOn && data.books.isNotEmpty(),
                        mangaOn = mangaOn && data.manga.isNotEmpty(),
                        onOpen = onOpen,
                        onToggleList = repository::toggleMyList,
                        onJump = ::scrollToSection,
                    )
                }
                if (data.advent.isNotEmpty()) {
                    item(key = "xf-advent") {
                        FestivalAdvent(
                            advent = data.advent,
                            today = today,
                            layout = layout,
                            onOpen = onOpen,
                        )
                    }
                }
                if (data.moods.isNotEmpty()) {
                    item(key = "xf-plan") {
                        FestivalNightPlanner(
                            data = data,
                            layout = layout,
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
                        FestivalShelf(Icons.Rounded.Movie, "Christmas classics", classics, layout, onOpen)
                    }
                }
                if (data.creators.isNotEmpty()) {
                    item(key = "xf-creators") {
                        FestivalCreators(data.creators, layout, onOpen)
                    }
                }
                if (data.collections.isNotEmpty()) {
                    item(key = "xf-collections") {
                        FestivalCollections(data.collections, layout, onOpen)
                    }
                }
                if (data.stars.isNotEmpty()) {
                    item(key = "xf-stars") {
                        FestivalStars(data.stars, layout, onOpen)
                    }
                }
                if (data.postcards.isNotEmpty()) {
                    item(key = "xf-postcards") {
                        FestivalPostcards(data.postcards, layout, onOpen)
                    }
                }
                if (data.carols.isNotEmpty()) {
                    item(key = "xf-carol") {
                        FestivalCarol(data.carols, layout, onOpen)
                    }
                }
                if (family.isNotEmpty()) {
                    item(key = "xf-family") {
                        FestivalShelf(Icons.Rounded.Movie, "Family night", family, layout, onOpen)
                    }
                }
                if (shows.isNotEmpty()) {
                    item(key = "xf-shows") {
                        FestivalShelf(Icons.Rounded.Tv, "Christmas series", shows, layout, onOpen)
                    }
                }
                data.afterDark?.let { krampus ->
                    item(key = "xf-after-dark") {
                        FestivalAfterDark(krampus, layout, onOpen)
                    }
                }
                if (data.specials.isNotEmpty()) {
                    item(key = "xf-specials") {
                        FestivalSpecials(data.specials, layout, onOpen)
                    }
                }
                if (showReading) {
                    item(key = "xf-reading-head") {
                        Box(Modifier.padding(horizontal = layout.side)) {
                            FestivalHeading(Icons.Rounded.MenuBook, "By the fireplace")
                        }
                    }
                    if (ebooksOn && data.books.isNotEmpty()) {
                        item(key = "xf-books") {
                            FestivalReadingShelf(Icons.Rounded.MenuBook, "Christmas books", data.books, layout) {
                                openPage("ebooks")
                            }
                        }
                    }
                    if (mangaOn && data.manga.isNotEmpty()) {
                        item(key = "xf-manga") {
                            FestivalReadingShelf(Icons.Rounded.CollectionsBookmark, "Winter manga", data.manga, layout) {
                                openPage("manga")
                            }
                        }
                    }
                }
            }
        }

        // Once the page scrolls, its words fade out before they reach Back and the clock.
        val scrolled by remember { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 60 } }
        val shade by androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, label = "top-shade")
        Box(
            Modifier.fillMaxWidth().graphicsLayer { alpha = shade }
                .background(Brush.verticalGradient(0f to HarborColors.Canvas, 0.7f to HarborColors.Canvas.copy(alpha = 0.92f), 1f to Color.Transparent))
                .statusBarsPadding().height(72.dp),
        )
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
internal fun MidwinterCountdown(
    today: LocalDate,
    numberSize: androidx.compose.ui.unit.TextUnit,
    wordsSize: androidx.compose.ui.unit.TextUnit,
    greetingSize: androidx.compose.ui.unit.TextUnit,
    modifier: Modifier = Modifier,
) {
    val displayFont = HarborFonts.display(HarborDisplay.settings.fontPair)
    val frostBrush = remember { Brush.verticalGradient(0.25f to HarborColors.Ink, 1f to XfIce) }
    val days = remember(today) { Midwinter.daysToChristmas(today) }

    if (days == null || days == 0) {
        val greeting = if (days == 0) "Merry Christmas" else "Midnight Christmas"
        Text(
            greeting,
            color = Color.Unspecified,
            style = TextStyle(
                brush = frostBrush,
                fontFamily = displayFont,
                fontWeight = FontWeight.Normal,
                fontSize = greetingSize,
                lineHeight = greetingSize * 1.02f,
                letterSpacing = (-0.03f * greetingSize.value).sp,
            ),
            modifier = modifier,
        )
        return
    }

    val text = remember(days, I18n.code) {
        val template = if (days == 1) "{n} day to Christmas" else "{n} days to Christmas"
        I18n.tr(template).replace("{n}", days.toString())
    }
    val parts = remember(text, days) { Midwinter.countdownParts(text, days) }
    val numberStyle = TextStyle(
        brush = frostBrush,
        fontFamily = displayFont,
        fontWeight = FontWeight.Normal,
        fontSize = numberSize,
        lineHeight = numberSize * 0.86f,
        letterSpacing = (-0.04f * numberSize.value).sp,
    )
    val wordsStyle = TextStyle(
        color = HarborColors.Ink,
        fontFamily = displayFont,
        fontWeight = FontWeight.Normal,
        fontSize = wordsSize,
        lineHeight = wordsSize * 1.08f,
    )

    if (parts == null) {
        NameText(text, style = wordsStyle, modifier = modifier)
        return
    }

    val (beforeRaw, afterRaw) = parts
    val before = beforeRaw.trimEnd()
    val after = afterRaw.trimStart()
    val wordGap = (wordsSize.value * 0.30f).dp
    val wordBottomPad = (wordsSize.value * 0.22f).dp

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (before.isNotEmpty() && after.isNotEmpty()) {
            NameText(before, style = wordsStyle)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            if (before.isNotEmpty() && after.isEmpty()) {
                NameText(
                    before,
                    style = wordsStyle,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = if (beforeRaw.endsWith(' ')) wordGap else 0.dp, bottom = wordBottomPad),
                )
            }
            NameText(
                days.toString(),
                color = Color.Unspecified,
                style = numberStyle,
                maxLines = 1,
                softWrap = false,
            )
            if (after.isNotEmpty()) {
                NameText(
                    after,
                    style = wordsStyle,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(start = if (afterRaw.startsWith(' ')) wordGap else 0.dp, bottom = wordBottomPad),
                )
            }
        }
    }
}

@Composable
private fun FestivalFrostHero(
    repository: Repository,
    data: MidwinterData,
    today: LocalDate,
    layout: FestivalLayout,
    myListIds: Set<String>,
    ebooksOn: Boolean,
    mangaOn: Boolean,
    onOpen: (Meta) -> Unit,
    onToggleList: (Meta) -> Unit,
    onJump: (String) -> Unit,
) {
    val pick = remember(data, today) { Midwinter.todayPick(data, today) } ?: return
    val isDoor = remember(data.advent.size, today) { Midwinter.todaysDoor(data.advent.size, today) > 0 }
    val saved = pick.id in myListIds
    val (displayName, story) = rememberMidwinterPickCopy(repository, pick)

    val numberSize = when {
        layout.narrow -> 92.sp
        layout.medium -> 124.sp
        else -> 156.sp
    }
    val wordsSize = when {
        layout.narrow -> 26.sp
        layout.medium -> 34.sp
        else -> 40.sp
    }
    val greetingSize = when {
        layout.narrow -> 46.sp
        layout.medium -> 62.sp
        else -> 78.sp
    }

    val jumpsBlock: @Composable () -> Unit = {
        FestivalLaunch(
            ebooksOn = ebooksOn,
            mangaOn = mangaOn,
            onJump = onJump,
        )
    }
    val filmCard: @Composable (Modifier) -> Unit = { mod ->
        FrostPickCard(
            meta = pick,
            displayName = displayName,
            story = story,
            isDoor = isDoor,
            saved = saved,
            narrow = layout.narrow,
            medium = layout.medium,
            onOpen = { onOpen(pick) },
            onToggleList = { onToggleList(pick) },
            modifier = mod,
        )
    }

    Box(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                // Radial frost light from above (PC `.xf-frost`) and top frost rim (`.xf-frost::before`).
                val rx = size.width * 1.2f
                val ry = (size.height * 0.78f).coerceAtLeast(220.dp.toPx())
                scale(scaleX = rx / ry, scaleY = 1f, pivot = Offset(size.width * 0.5f, -size.height * 0.18f)) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to XfIce.copy(alpha = 0.22f),
                            0.72f to Color.Transparent,
                            center = Offset(size.width * 0.5f, -size.height * 0.18f),
                            radius = ry,
                        ),
                        radius = ry,
                        center = Offset(size.width * 0.5f, -size.height * 0.18f),
                    )
                }
                val rimH = 18.dp.toPx()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color(0xFFE8F3FF).copy(alpha = 0.18f),
                        1f to Color.Transparent,
                        endY = rimH,
                    ),
                    size = Size(size.width, rimH),
                )
            }
            .statusBarsPadding()
            .padding(
                start = layout.side,
                end = layout.side,
                top = if (layout.narrow) 64.dp else 80.dp,
                bottom = 12.dp,
            ),
    ) {
        if (layout.frostSplit) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    Modifier.weight(0.9f),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    MidwinterCountdown(today, numberSize, wordsSize, greetingSize)
                    jumpsBlock()
                }
                filmCard(Modifier.weight(1.1f))
            }
        } else {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                MidwinterCountdown(today, numberSize, wordsSize, greetingSize)
                filmCard(Modifier.widthIn(max = 760.dp).fillMaxWidth())
                jumpsBlock()
            }
        }
    }
}

@Composable
private fun FrostPickCard(
    meta: Meta,
    displayName: String,
    story: String?,
    isDoor: Boolean,
    saved: Boolean,
    narrow: Boolean,
    medium: Boolean,
    onOpen: () -> Unit,
    onToggleList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val displayFont = HarborFonts.display(HarborDisplay.settings.fontPair)
    val shape = RoundedCornerShape(22.dp)
    val posterWidth = when {
        narrow -> 104.dp
        medium -> 144.dp
        else -> 168.dp
    }
    val posterUrl = rememberTitlePoster(meta).url ?: meta.poster

    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    0f to XfIce.copy(alpha = 0.12f),
                    1f to XfIce.copy(alpha = 0.03f),
                ),
            )
            .border(1.dp, XfFrostEdge, shape),
    ) {
        // Still poster glow behind the frost glass; small decode keeps it soft and cheap on every API.
        if (posterUrl != null) {
            val blurSupported = Build.VERSION.SDK_INT >= 31 && Perf.gradientScrims
            val glowW = if (blurSupported) 120 else 24
            val glowRequest = remember(posterUrl, glowW) {
                ImageRequest.Builder(context)
                    .data(posterUrl)
                    .size(glowW, (glowW * 3) / 2)
                    .precision(Precision.INEXACT)
                    .build()
            }
            AsyncImage(
                model = glowRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .then(if (blurSupported) Modifier.blur(36.dp) else Modifier)
                    .graphicsLayer {
                        alpha = if (blurSupported) 0.24f else 0.14f
                        scaleX = 1.25f
                        scaleY = 1.25f
                    },
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        0f to XfIce.copy(alpha = 0.16f),
                        1f to HarborColors.Surface.copy(alpha = 0.52f),
                    ),
                ),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(if (narrow) 18.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 16.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val posterShape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .width(posterWidth)
                    .aspectRatio(2f / 3f)
                    .shadow(16.dp, posterShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(posterShape)
                    .background(XfIce.copy(alpha = 0.10f))
                    .border(1.dp, XfFrostEdge, posterShape)
                    .clickable(onClick = onOpen),
                contentAlignment = Alignment.Center,
            ) {
                NameText(
                    displayName,
                    color = HarborColors.Ink,
                    fontFamily = displayFont,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(10.dp),
                )
                TitlePoster(meta, displayName, Modifier.fillMaxSize())
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    if (isDoor) "Behind today's door" else "Today's pick",
                    color = XfFrostOverline,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                NameText(
                    displayName,
                    color = HarborColors.Ink,
                    fontFamily = displayFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = if (narrow) 24.sp else 30.sp,
                    lineHeight = if (narrow) 27.sp else 33.sp,
                    letterSpacing = (-0.3).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val facts = remember(meta.releaseInfo, meta.runtime, meta.genres, I18n.code) {
                    buildList {
                        meta.releaseInfo?.takeIf { it.isNotBlank() }?.let { add(it) }
                        meta.runtime?.takeIf { it.isNotBlank() }?.let { add(I18n.tr(it)) }
                        meta.genres?.take(2)?.forEach { g ->
                            if (g.isNotBlank()) add(I18n.tr(g))
                        }
                    }.joinToString(" · ")
                }
                if (facts.isNotEmpty()) {
                    NameText(
                        facts,
                        color = HarborColors.Ink.copy(alpha = 0.82f),
                        fontSize = 13.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val storyStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
                if (story != null) {
                    NameText(
                        story,
                        color = HarborColors.Ink.copy(alpha = 0.82f),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        maxLines = if (narrow) 5 else 4,
                        overflow = TextOverflow.Ellipsis,
                        style = storyStyle,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    Text(
                        "Films and shows for the coziest nights of the year.",
                        color = HarborColors.Ink.copy(alpha = 0.82f),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp,
                        maxLines = if (narrow) 5 else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(
                    Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(HarborColors.Ink)
                            .clickable(onClick = onOpen)
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "View details",
                            color = HarborColors.Canvas,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(XfFrostSurface)
                            .border(1.dp, XfFrostEdge, RoundedCornerShape(50))
                            .clickable(onClick = onToggleList)
                            .padding(11.dp),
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
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FestivalLaunch(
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
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        links.forEach { (icon, label, target) ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(XfFrostSurface)
                    .border(1.dp, XfFrostEdge, RoundedCornerShape(50))
                    .clickable { onJump(target) }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, null, tint = XfFrostAccent, modifier = Modifier.size(16.dp))
                Text(label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun FestivalAdvent(
    advent: List<Meta>,
    today: LocalDate,
    layout: FestivalLayout,
    onOpen: (Meta) -> Unit,
) {
    val openDoors = remember(advent.size, today) { Midwinter.adventDoorsOpen(advent.size, today) }
    val todayDoor = remember(advent.size, today) { Midwinter.todaysDoor(advent.size, today) }
    val dateFmt = remember(I18n.code) { DateTimeFormatter.ofPattern("d MMMM", I18n.locale) }
    fun dateLabel(idx: Int): String = LocalDate.of(today.year, 12, idx + 1).format(dateFmt)
    val displayFont = HarborFonts.display(HarborDisplay.settings.fontPair)
    val animationsOn = rememberMidwinterAnimationsEnabled()

    // Remembered across detail navigation, reset when leaving Midwinter so each visit unwraps anew.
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

    val cols = layout.adventCols
    val gap = if (layout.narrow) 10.dp else 12.dp
    val doorShape = RoundedCornerShape(10.dp)
    val shutNumberColor = remember { lerp(HarborColors.InkSubtle, XfIce, 0.55f) }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = layout.side),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        FestivalHeading(
            Icons.Rounded.CalendarMonth,
            "Advent calendar",
            "One door opens each day until Christmas Eve.",
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
            advent.chunked(cols).forEachIndexed { rowIdx, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEachIndexed { colIdx, meta ->
                        val i = rowIdx * cols + colIdx
                        val day = i + 1
                        val unlocked = day <= openDoors
                        val isToday = day == todayDoor
                        if (unlocked) {
                            val delayMs = remember(i, isToday) { Midwinter.adventGiftDelayMs(i, isToday) }
                            val doorDesc = remember(day, meta.name, I18n.code) {
                                I18n.tr("Door {n}").replace("{n}", day.toString()) + ": ${meta.name}"
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(2f / 3f)
                                    .then(
                                        if (isToday) {
                                            Modifier.drawBehind {
                                                drawRoundRect(
                                                    color = XfIce.copy(alpha = 0.22f),
                                                    topLeft = Offset(-4.dp.toPx(), -4.dp.toPx()),
                                                    size = Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()),
                                                    cornerRadius = CornerRadius(14.dp.toPx()),
                                                )
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clip(doorShape)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to XfIce.copy(alpha = 0.13f),
                                            1f to XfIce.copy(alpha = 0.04f),
                                        ),
                                    )
                                    .border(
                                        width = if (isToday) 2.dp else 1.dp,
                                        color = if (isToday) XfTodayRing else XfFrostEdge,
                                        shape = doorShape,
                                    )
                                    .clickable { onOpen(meta) }
                                    .semantics { contentDescription = doorDesc },
                            ) {
                                Box(
                                    Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, top = 30.dp, bottom = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    NameText(
                                        meta.name,
                                        color = HarborColors.Ink,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TitlePoster(meta, null, Modifier.fillMaxSize())
                                if (!unwrapDone) {
                                    // Read elapsedMs only during draw so the unwrap wave never recomposes doors.
                                    Canvas(Modifier.fillMaxSize()) {
                                        drawMidwinterGiftWrap(Midwinter.giftWrapFrame(elapsedMs.value, delayMs))
                                    }
                                }
                                AdventDayBadge(
                                    day = day,
                                    isToday = isToday,
                                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                                )
                            }
                        } else {
                            val lockedDesc = remember(i, I18n.code) {
                                I18n.tr("Opens on {date}").replace("{date}", dateLabel(i))
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(2f / 3f)
                                    .clip(doorShape)
                                    .drawBehind { drawShutDoorFrost() }
                                    .border(1.dp, XfIce.copy(alpha = 0.10f), doorShape)
                                    .semantics { contentDescription = lockedDesc },
                                contentAlignment = Alignment.Center,
                            ) {
                                NameText(
                                    day.toString(),
                                    color = shutNumberColor,
                                    fontFamily = displayFont,
                                    fontSize = if (layout.narrow) 18.sp else 22.sp,
                                )
                            }
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun AdventDayBadge(
    day: Int,
    isToday: Boolean,
    modifier: Modifier = Modifier,
) {
    var todayFits by remember(day, I18n.code) { mutableStateOf(true) }
    val label = if (isToday && todayFits) "$day · ${I18n.tr("Today")}" else "$day"
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (isToday) XfTodayRing else Color(0xB8000000))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        NameText(
            label,
            color = if (isToday) XfTodayBadgeInk else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            onTextLayout = { if (isToday && it.hasVisualOverflow) todayFits = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FestivalNightPlanner(
    data: MidwinterData,
    layout: FestivalLayout,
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

    val formColumn: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
        }
    }

    val resultColumn: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val heading = when {
                picks.size >= 3 -> "Your Christmas movie marathon"
                picks.size == 2 -> "Your festive double feature"
                else -> "Your Christmas screening"
            }
            Text(heading, color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("$total min total", color = XfGold, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            // Non-scrolling .xf-rail is a grid, matching PC.
            FestivalFilmGrid(
                items = picks,
                cols = picks.size.coerceIn(1, layout.railCols),
                onOpen = onOpen,
            )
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
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous", tint = if (safePlanIdx > 0) HarborColors.Ink else HarborColors.InkSubtle, modifier = Modifier.size(16.dp))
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
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.Ink, modifier = Modifier.size(16.dp))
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

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = layout.side)
            .clip(shape)
            .background(XfSurface)
            .border(1.dp, HarborColors.EdgeSoft, shape)
            .padding(if (layout.narrow) 16.dp else 24.dp),
    ) {
        if (layout.narrow) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                formColumn(Modifier.fillMaxWidth())
                if (picks.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
                    resultColumn(Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                formColumn(Modifier.weight(1f))
                if (picks.isNotEmpty()) resultColumn(Modifier.weight(1f))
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
private fun FestivalFilmCard(meta: Meta, modifier: Modifier, onOpen: (Meta) -> Unit) {
    Column(
        modifier.clickable { onOpen(meta) },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(XfSurface),
        ) {
            TitlePoster(meta, meta.name, Modifier.fillMaxSize())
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
        NameText(meta.name, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = listOfNotNull(meta.releaseInfo, meta.runtime).joinToString(" · ")
        if (sub.isNotEmpty()) Text(sub, color = HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        meta.imdbRating?.let { rating ->
            Text("IMDb $rating", color = XfGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Non-scrolling `.xf-rail`: a multi-column grid, matching PC `christmas-festival.css`. */
@Composable
private fun FestivalFilmGrid(items: List<Meta>, cols: Int, onOpen: (Meta) -> Unit, modifier: Modifier = Modifier) {
    val distinct = remember(items) { items.distinctBy { it.id } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        distinct.chunked(cols.coerceAtLeast(1)).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { meta -> FestivalFilmCard(meta, Modifier.weight(1f), onOpen) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Scrollable `.xf-rail-scroll`: horizontal strip with item width `clamp(145dp, 14%, 246dp)`. */
@Composable
private fun FestivalShelf(icon: ImageVector, title: String, items: List<Meta>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.padding(horizontal = layout.side)) { FestivalHeading(icon, title) }
        LazyRow(contentPadding = PaddingValues(horizontal = layout.side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items.distinctBy { it.id }, key = { it.id }) { meta ->
                FestivalFilmCard(meta, Modifier.width(layout.scrollCardWidth), onOpen)
            }
        }
    }
}

@Composable
private fun FestivalCreators(
    creators: List<MidwinterSpotlight>,
    layout: FestivalLayout,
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
            Modifier.fillMaxWidth().padding(horizontal = layout.side),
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
        // PC @container (max-width:650px): .xf-maker-nav is a 2-column grid with 42dp portraits.
        if (layout.narrow) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = layout.side),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                creators.chunked(2).forEachIndexed { rowIdx, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { colIdx, p ->
                            val i = rowIdx * 2 + colIdx
                            val selected = i == index
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) XfGold else XfSurface)
                                    .border(1.dp, if (selected) XfGold else HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
                                    .clickable { index = i }
                                    .padding(7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (p.portrait != null) {
                                    AsyncImage(
                                        model = p.portrait,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(42.dp).clip(RoundedCornerShape(4.dp)),
                                    )
                                }
                                NameText(
                                    p.name,
                                    color = if (selected) HarborColors.Canvas else HarborColors.Ink,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = layout.side), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                modifier = Modifier.size(32.dp).clip(CircleShape),
                            )
                        }
                        NameText(
                            p.name,
                            color = if (selected) HarborColors.Canvas else HarborColors.Ink,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = layout.side)
                .height(if (layout.narrow) 160.dp else 190.dp)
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
                NameText(person.name, color = HarborColors.Ink, fontFamily = FontFamily.Serif, fontSize = 24.sp)
                if (lead != null) {
                    Text(listOfNotNull(lead.name, lead.releaseInfo).joinToString(" · "), color = HarborColors.InkMuted, fontSize = 12.5.sp)
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = layout.side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(person.items.distinctBy { it.id }, key = { "${person.name}-${it.id}" }) { meta ->
                FestivalFilmCard(meta, Modifier.width(layout.scrollCardWidth), onOpen)
            }
        }
    }
}

@Composable
private fun FestivalEditorialBlock(
    title: String,
    items: List<Meta>,
    art: String?,
    layout: FestivalLayout,
    onOpen: (Meta) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = layout.side), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (layout.narrow) 160.dp else 130.dp)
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
        // PC .xf-editorial .xf-rail: 2 columns (<=650dp), 4 columns (651-1000dp), 6 columns (>1000dp).
        FestivalFilmGrid(
            items = items.take(layout.editorialCols * 2),
            cols = layout.editorialCols,
            onOpen = onOpen,
        )
    }
}

@Composable
private fun FestivalCollections(collections: List<MidwinterRow>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.padding(horizontal = layout.side)) {
            FestivalHeading(Icons.Rounded.CollectionsBookmark, "Find your kind of Christmas")
        }
        collections.forEach { row ->
            FestivalEditorialBlock(row.title, row.metas, row.metas.firstOrNull()?.background, layout, onOpen)
        }
    }
}

@Composable
private fun FestivalStars(stars: List<MidwinterSpotlight>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Box(Modifier.padding(horizontal = layout.side)) {
            FestivalHeading(Icons.Rounded.Person, "Familiar faces")
        }
        stars.forEach { star ->
            FestivalEditorialBlock(star.name, star.items, star.portrait ?: star.lead?.background, layout, onOpen)
        }
    }
}

@Composable
private fun FestivalPostcards(postcards: List<Pair<String, Meta>>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    val cols = layout.postcardsCols
    Column(Modifier.fillMaxWidth().padding(horizontal = layout.side), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FestivalHeading(Icons.Rounded.Public, "Postcards from Christmas")
        postcards.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (place, meta) ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(XfSurface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                            .clickable { onOpen(meta) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TitlePoster(meta, meta.name, Modifier.width(64.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(place.uppercase(), color = XfGold, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                            NameText(meta.name, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val facts = listOfNotNull(meta.releaseInfo, meta.runtime).joinToString(" · ")
                            if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 11.5.sp)
                        }
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FestivalCarol(carols: List<Meta>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    val cols = layout.carolCols
    Column(Modifier.fillMaxWidth().padding(horizontal = layout.side), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FestivalHeading(Icons.Rounded.MenuBook, "One story, four Christmases")
        carols.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { meta ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            meta.releaseInfo.orEmpty(),
                            color = XfGold,
                            fontFamily = FontFamily.Serif,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FestivalFilmCard(meta, Modifier.fillMaxWidth(), onOpen)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FestivalAfterDark(meta: Meta, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = layout.side)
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
            NameText(listOfNotNull(meta.name, meta.releaseInfo).joinToString(" · "), color = HarborColors.InkMuted, fontSize = 13.5.sp)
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
private fun FestivalSpecials(specials: List<Meta>, layout: FestivalLayout, onOpen: (Meta) -> Unit) {
    val cols = layout.specialsCols
    val distinct = remember(specials) { specials.distinctBy { it.id } }
    Column(Modifier.fillMaxWidth().padding(horizontal = layout.side), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FestivalHeading(Icons.Rounded.Star, "Short & sweet")
        distinct.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { meta ->
                    Row(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(XfSurface)
                            .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(8.dp))
                            .clickable { onOpen(meta) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TitlePoster(meta, meta.name, Modifier.width(56.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(5.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            meta.runtime?.let { Text(it, color = XfGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                            NameText(meta.name, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val facts = listOfNotNull(meta.releaseInfo, meta.imdbRating?.let { "IMDb $it" }).joinToString(" · ")
                            if (facts.isNotEmpty()) Text(facts, color = HarborColors.InkMuted, fontSize = 11.5.sp)
                        }
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FestivalReadingShelf(
    icon: ImageVector,
    title: String,
    items: List<MidwinterReadingJson>,
    layout: FestivalLayout,
    onOpen: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(horizontal = layout.side)) { FestivalHeading(icon, title) }
        LazyRow(contentPadding = PaddingValues(horizontal = layout.side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.title }) { item ->
                Column(
                    Modifier
                        .width(layout.scrollCardWidth)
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
                    NameText(item.title, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOf(item.year, item.author).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, color = HarborColors.InkMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
