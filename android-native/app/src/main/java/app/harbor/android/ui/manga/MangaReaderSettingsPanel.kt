// Mirrors PC src/views/manga/manga-reader/reader-settings.tsx and reader-settings-frame.tsx.
package app.harbor.android.ui.manga

import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.glass
import app.harbor.android.data.manga.ReaderBarPlace
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.manga.MangaState
import app.harbor.android.data.manga.NightReading
import app.harbor.android.data.manga.ReaderBg
import app.harbor.android.data.manga.ReaderFit
import app.harbor.android.data.manga.ReaderMode
import app.harbor.android.data.manga.ReaderPrefs
import app.harbor.android.ui.HarborColors
import coil.compose.AsyncImage
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val READER_ICON_BASE = "file:///android_asset/reader-icons"

private enum class ReaderSettingsCategory(val label: String, val icon: String) {
    MODE("Reading mode", "reading-mode"),
    BAR("Page bar", ""),
    DIRECTION("Direction", "flip-direction"),
    FIT("Fit", "image-position"),
    BACKGROUND("Background", "brightness"),
    ZOOM("Zoom & sharpness", "zoom"),
    // PC reader-settings.tsx: its own tab, drawn with a moon rather than a reader icon.
    NIGHT("Night reading", ""),
}

@Composable
private fun CategoryGlyph(item: ReaderSettingsCategory, active: Boolean, size: androidx.compose.ui.unit.Dp) {
    if (item == ReaderSettingsCategory.NIGHT) {
        Icon(Icons.Rounded.DarkMode, null, tint = if (active) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(size))
    } else if (item == ReaderSettingsCategory.BAR) {
        BarGlyph(ReaderBarPlace.SIDE, Modifier.size(size).alpha(if (active) 1f else 0.65f))
    } else {
        AsyncImage(
            model = "$READER_ICON_BASE/${item.icon}.png",
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size).alpha(if (active) 1f else 0.65f),
        )
    }
}

/** A page with its bar, drawn like the reader icons: ink lines and a touch of accent. */
@Composable
private fun BarGlyph(place: ReaderBarPlace, modifier: Modifier) {
    val ink = HarborColors.Ink
    val accent = HarborColors.Accent
    Canvas(modifier) {
        val line = size.minDimension / 15f
        val w = size.width * 0.68f
        val h = size.height * 0.88f
        val left = (size.width - w) / 2
        val top = (size.height - h) / 2
        drawRoundRect(ink, Offset(left, top), Size(w, h), CornerRadius(line * 1.6f), style = Stroke(line))
        val (from, to) = when (place) {
            ReaderBarPlace.SIDE -> Offset(left + w - line * 2.8f, top + h * 0.24f) to Offset(left + w - line * 2.8f, top + h * 0.76f)
            ReaderBarPlace.BOTTOM -> Offset(left + w * 0.24f, top + h - line * 2.8f) to Offset(left + w * 0.76f, top + h - line * 2.8f)
        }
        drawLine(accent, from, to, line * 1.7f, StrokeCap.Round)
    }
}

private data class ModeCardSpec(
    val mode: ReaderMode,
    val label: String,
    val icon: String,
    val rotate90: Boolean = false,
)

private val MODE_CARDS = listOf(
    ModeCardSpec(ReaderMode.LONG, "Long strip", "layout-long"),
    ModeCardSpec(ReaderMode.LONG_H, "Horizontal", "layout-long", rotate90 = true),
    ModeCardSpec(ReaderMode.PAGED, "Single", "layout-single"),
    ModeCardSpec(ReaderMode.DOUBLE, "Double", "layout-double"),
    ModeCardSpec(ReaderMode.BOOK, "Book", "layout-book"),
)

private data class BgSwatchSpec(
    val bg: ReaderBg,
    val label: String,
    val swatch: Color,
    val checkTint: Color,
)

private val BG_SWATCHES = listOf(
    BgSwatchSpec(ReaderBg.DARK, "Dark", Color(0xFF0B0B0D), Color.White),
    BgSwatchSpec(ReaderBg.GRAY, "Dim", Color(0xFF404040), Color.White),
    BgSwatchSpec(ReaderBg.LIGHT, "Light", Color(0xFFF5F5F5), Color(0xFF0B0B0D)),
)

private val ZOOM_PRESETS = listOf(0.5f, 1f, 1.5f, 2f, 3f)

@Composable
fun MangaReaderSettingsDialog(
    prefs: ReaderPrefs,
    onPickBackground: () -> Unit,
    onDismiss: () -> Unit,
) {
    var category by remember { mutableStateOf(ReaderSettingsCategory.MODE) }
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 600 || config.orientation == Configuration.ORIENTATION_LANDSCAPE

    if (!wide) {
        PhoneReaderSheet(category, { category = it }, prefs, onPickBackground, onDismiss)
        return
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val panelShape = RoundedCornerShape(24.dp)
        if (wide) {
            val panelHeight = minOf(480, (config.screenHeightDp * 0.85f).roundToInt()).coerceAtLeast(300).dp
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 760.dp)
                    .height(panelHeight)
                    .glassWindow(panelShape, HarborColors.RaisedSolid.copy(alpha = 0.96f), HarborColors.EdgeSoft),
            ) {
                // Left category rail
                Column(
                    modifier = Modifier
                        .width(196.dp)
                        .fillMaxHeight()
                        .background(if (app.harbor.android.ui.theme.HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.SurfaceSolid.copy(alpha = 0.7f))
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Reader settings",
                        color = HarborColors.InkMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    ReaderSettingsCategory.entries.forEach { item ->
                        val active = category == item
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                                .clickable { category = item }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CategoryGlyph(item, active, 22.dp)
                            Text(
                                text = item.label,
                                color = if (active) HarborColors.Accent else HarborColors.InkMuted,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Vertical divider
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(HarborColors.edgeSoft(0.7f)),
                )

                // Right content pane
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = category.label,
                            color = HarborColors.Ink,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        DoneButton(onClick = onDismiss)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(HarborColors.edgeSoft(0.55f)),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CategoryContent(
                            category = category,
                            prefs = prefs,
                            onPickBackground = onPickBackground,
                            titled = true,
                        )
                    }
                }
            }
        }
    }
}

/**
 * On a phone held upright the settings slide up from the bottom (the user's pick): the page stays
 * in sight above, the tabs stay put while the options scroll, and a swipe down closes it.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PhoneReaderSheet(
    category: ReaderSettingsCategory,
    onPick: (ReaderSettingsCategory) -> Unit,
    prefs: ReaderPrefs,
    onPickBackground: () -> Unit,
    onDismiss: () -> Unit,
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).roundToInt().coerceAtLeast(320).dp
    app.harbor.android.ui.theme.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = HarborColors.Raised,
        scrimColor = Color.Black.copy(alpha = 0.2f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(HarborColors.EdgeSoft))
        },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).navigationBarsPadding()) {
            CategoryTabs(category, onPick)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.6f)))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CompositionLocalProvider(LocalOptionList provides true) {
                    CategoryContent(category = category, prefs = prefs, onPickBackground = onPickBackground)
                }
            }
        }
    }
}

/** In the phone sheet the option cards read as a list, one row each, with a check on the chosen one. */
private val LocalOptionList = compositionLocalOf { false }

@Composable
private fun CategoryTabs(category: ReaderSettingsCategory, onPick: (ReaderSettingsCategory) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ReaderSettingsCategory.entries.forEach { item ->
            val active = category == item
            val pillShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(
                        if (active) HarborColors.Accent.copy(alpha = 0.15f)
                        else HarborColors.ElevatedSolid.copy(alpha = 0.55f),
                    )
                    .border(
                        width = 1.dp,
                        color = if (active) HarborColors.Accent.copy(alpha = 0.55f) else HarborColors.EdgeSoft,
                        shape = pillShape,
                    )
                    .clickable { onPick(item) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CategoryGlyph(item, active, 18.dp)
                Text(
                    text = item.label,
                    color = if (active) HarborColors.Accent else HarborColors.InkMuted,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }

}

@Composable
private fun DoneButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .glass(RoundedCornerShape(50), HarborColors.Elevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "Done",
            color = HarborColors.Accent,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Close",
            tint = HarborColors.InkMuted,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun CategoryContent(
    category: ReaderSettingsCategory,
    prefs: ReaderPrefs,
    onPickBackground: () -> Unit,
    /** The wide panel already heads the content with the category's name. */
    titled: Boolean = false,
) {
    when (category) {
        ReaderSettingsCategory.MODE -> {
            CardRow {
                MODE_CARDS.forEach { card ->
                    IconCard(
                        icon = card.icon,
                        rotate90 = card.rotate90,
                        label = card.label,
                        selected = prefs.readerMode == card.mode,
                        onClick = { MangaState.updatePrefs { it.copy(mode = card.mode.id) } },
                    )
                }
            }
            if (prefs.readerMode == ReaderMode.DOUBLE || prefs.readerMode == ReaderMode.BOOK) {
                if (prefs.readerMode == ReaderMode.DOUBLE) {
                    SectionDivider()
                    PageGapRow(
                        value = prefs.doubleGap,
                        onChange = { gap -> MangaState.updatePrefs { it.copy(doubleGap = gap) } },
                    )
                }
                SettingsToggleRow(
                    label = "Intelligent double-page detection",
                    checked = prefs.smartSpreads,
                    onToggle = { v -> MangaState.updatePrefs { it.copy(smartSpreads = v) } },
                )
                SettingsToggleRow(
                    label = "Show first page alone",
                    checked = prefs.singleCover,
                    onToggle = { v -> MangaState.updatePrefs { it.copy(singleCover = v) } },
                )
            }
        }

        ReaderSettingsCategory.BAR -> {
            CardRow {
                ReaderBarPlace.entries.forEach { place ->
                    IconCard(
                        label = place.label,
                        selected = prefs.barPlace == place,
                        onClick = { MangaState.updatePrefs { it.copy(bar = place.id) } },
                        glyph = { BarGlyph(place, Modifier.size(36.dp)) },
                    )
                }
            }
        }

        ReaderSettingsCategory.DIRECTION -> {
            CardRow {
                IconCard(
                    icon = "book-ltr",
                    label = "Left to right",
                    selected = !prefs.rtl,
                    onClick = { MangaState.updatePrefs { it.copy(rtl = false) } },
                )
                IconCard(
                    icon = "book-rtl",
                    label = "Right to left",
                    selected = prefs.rtl,
                    onClick = { MangaState.updatePrefs { it.copy(rtl = true) } },
                )
            }
            SettingsToggleRow(
                label = "Auto next chapter",
                checked = prefs.autoNextChapter,
                onToggle = { v -> MangaState.updatePrefs { it.copy(autoNextChapter = v) } },
            )
            SettingsToggleRow(
                label = "Chapter-finished hint",
                checked = !prefs.hideChapterEndHint,
                onToggle = { v -> MangaState.updatePrefs { it.copy(hideChapterEndHint = !v) } },
            )
            SectionDivider()
            SettingsToggleRow(
                label = "Private reading",
                subtitle = "Reading history and trackers are paused. Existing history and cached images are not removed.",
                checked = prefs.privateReading,
                onToggle = { v -> MangaState.setPrivateReading(v) },
            )
            SettingsToggleRow(
                label = "Enable individual page save",
                subtitle = "Show a Save button in the bottom bar to save the current page.",
                checked = prefs.enablePageDownload,
                onToggle = { v -> MangaState.updatePrefs { it.copy(enablePageDownload = v) } },
            )
        }

        ReaderSettingsCategory.FIT -> {
            CardRow {
                IconCard(
                    icon = "fit-width",
                    label = "Fit width",
                    selected = prefs.readerFit == ReaderFit.WIDTH,
                    onClick = { MangaState.updatePrefs { it.copy(fit = ReaderFit.WIDTH.id) } },
                )
                IconCard(
                    icon = "fit-height",
                    label = "Fit height",
                    selected = prefs.readerFit == ReaderFit.HEIGHT,
                    onClick = { MangaState.updatePrefs { it.copy(fit = ReaderFit.HEIGHT.id) } },
                )
                IconCard(
                    label = "Original",
                    selected = prefs.readerFit == ReaderFit.ORIGINAL,
                    onClick = { MangaState.updatePrefs { it.copy(fit = ReaderFit.ORIGINAL.id) } },
                    glyph = {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = null,
                            tint = HarborColors.Ink,
                            modifier = Modifier.size(30.dp),
                        )
                    },
                )
            }
            SettingsToggleRow(
                label = "Crop blank borders",
                checked = prefs.cropBorders,
                onToggle = { v -> MangaState.updatePrefs { it.copy(cropBorders = v) } },
            )
        }

        ReaderSettingsCategory.BACKGROUND -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Background image",
                    color = HarborColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val customPath = prefs.customBgPath
                    if (customPath != null) {
                        val bgFile = File(customPath)
                        if (bgFile.exists()) {
                            AsyncImage(
                                model = bgFile,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, HarborColors.Accent, RoundedCornerShape(10.dp)),
                            )
                        }
                        ActionPill(
                            label = "Change image",
                            icon = Icons.Rounded.Image,
                            active = true,
                            onClick = onPickBackground,
                        )
                        ActionPill(
                            label = "Remove",
                            icon = Icons.Rounded.Delete,
                            active = false,
                            onClick = { MangaState.clearCustomBackground() },
                        )
                    } else {
                        ActionPill(
                            label = "Choose image",
                            icon = Icons.Rounded.Image,
                            active = false,
                            onClick = onPickBackground,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BG_SWATCHES.forEach { item ->
                    val selected = prefs.readerBg == item.bg
                    val cardShape = RoundedCornerShape(16.dp)
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .clip(cardShape)
                            .background(
                                if (selected) HarborColors.Accent.copy(alpha = 0.12f)
                                else HarborColors.ElevatedSolid.copy(alpha = 0.45f),
                            )
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) HarborColors.Accent else HarborColors.EdgeSoft,
                                shape = cardShape,
                            )
                            .clickable { MangaState.updatePrefs { it.copy(bg = item.bg.id) } }
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(item.swatch)
                                .border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = item.checkTint,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Text(
                            text = app.harbor.android.i18n.I18n.sense(item.label, "colour"),
                            color = HarborColors.Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }

            SectionDivider()
            SettingsToggleRow(
                label = "Focus mode",
                subtitle = "Hide the top bar while reading.",
                checked = prefs.focusMode,
                onToggle = { v -> MangaState.updatePrefs { it.copy(focusMode = v) } },
            )
        }

        ReaderSettingsCategory.NIGHT -> NightReadingSettings(prefs.night, showTitle = !titled)

        ReaderSettingsCategory.ZOOM -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Zoom",
                    color = HarborColors.Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${(prefs.zoom * 100f).roundToInt()}%",
                        color = HarborColors.Ink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (abs(prefs.zoom - 1f) > 0.001f) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { MangaState.updatePrefs { it.copy(zoom = 1f) } }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reset zoom",
                                tint = HarborColors.InkSubtle,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Reset",
                                color = HarborColors.InkSubtle,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ZoomStepButton(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Zoom out",
                    onClick = {
                        val next = ((prefs.zoom - 0.1f) * 10f).roundToInt() / 10f
                        MangaState.updatePrefs { it.copy(zoom = next.coerceIn(0.5f, 3f)) }
                    },
                )
                Slider(
                    value = prefs.zoom.coerceIn(0.5f, 3f),
                    onValueChange = { v ->
                        val snapped = (v * 10f).roundToInt() / 10f
                        MangaState.updatePrefs { it.copy(zoom = snapped.coerceIn(0.5f, 3f)) }
                    },
                    valueRange = 0.5f..3f,
                    steps = 24,
                    colors = SliderDefaults.colors(
                        thumbColor = HarborColors.Accent,
                        activeTrackColor = HarborColors.Accent,
                        inactiveTrackColor = HarborColors.Elevated,
                    ),
                    modifier = Modifier.weight(1f),
                )
                ZoomStepButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Zoom in",
                    onClick = {
                        val next = ((prefs.zoom + 0.1f) * 10f).roundToInt() / 10f
                        MangaState.updatePrefs { it.copy(zoom = next.coerceIn(0.5f, 3f)) }
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ZOOM_PRESETS.forEach { preset ->
                    val selected = abs(prefs.zoom - preset) < 0.01f
                    val presetShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(presetShape)
                            .background(
                                if (selected) HarborColors.Accent.copy(alpha = 0.15f)
                                else HarborColors.ElevatedSolid.copy(alpha = 0.5f),
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) HarborColors.Accent.copy(alpha = 0.45f) else HarborColors.EdgeSoft,
                                shape = presetShape,
                            )
                            .clickable { MangaState.updatePrefs { it.copy(zoom = preset) } }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${(preset * 100f).roundToInt()}%",
                            color = if (selected) HarborColors.Accent else HarborColors.InkMuted,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardRow(content: @Composable () -> Unit) {
    if (LocalOptionList.current) {
        val shape = RoundedCornerShape(14.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(HarborColors.ElevatedSolid.copy(alpha = 0.45f)).border(1.dp, HarborColors.EdgeSoft, shape)) { content() }
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
private fun IconCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: String? = null,
    rotate90: Boolean = false,
    glyph: (@Composable () -> Unit)? = null,
) {
    if (LocalOptionList.current) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(if (selected) HarborColors.Accent.copy(alpha = 0.10f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                if (glyph != null) glyph()
                else if (icon != null) AsyncImage(
                    model = "$READER_ICON_BASE/$icon.png",
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(28.dp).then(if (rotate90) Modifier.rotate(90f) else Modifier),
                )
            }
            Text(
                text = label,
                color = if (selected) HarborColors.Accent else HarborColors.Ink,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
        }
        return
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .width(102.dp)
            .clip(shape)
            .background(
                if (selected) HarborColors.Accent.copy(alpha = 0.12f)
                else HarborColors.ElevatedSolid.copy(alpha = 0.45f),
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) HarborColors.Accent else HarborColors.EdgeSoft,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        // Corner selection check badge (matches PC IconCard)
        val badgeShape = RoundedCornerShape(6.dp)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(18.dp)
                .clip(badgeShape)
                .background(if (selected) HarborColors.Accent else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (selected) HarborColors.Accent else HarborColors.EdgeSoft,
                    shape = badgeShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = HarborColors.OnAccent,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (glyph != null) {
                    glyph()
                } else if (icon != null) {
                    AsyncImage(
                        model = "$READER_ICON_BASE/$icon.png",
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(42.dp)
                            .then(if (rotate90) Modifier.rotate(90f) else Modifier),
                    )
                }
            }
            Text(
                text = label,
                color = HarborColors.Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = HarborColors.Ink,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            )
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = HarborColors.Accent,
                    checkedThumbColor = HarborColors.OnAccent,
                    uncheckedTrackColor = HarborColors.Elevated,
                    uncheckedThumbColor = HarborColors.InkMuted,
                    uncheckedBorderColor = HarborColors.EdgeSoft,
                ),
            )
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = HarborColors.InkSubtle,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun PageGapRow(
    value: Int,
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Page gap",
                color = HarborColors.Ink,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${value}px",
                color = HarborColors.InkMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(0, 48).toFloat(),
            onValueChange = { v ->
                val snapped = ((v / 2f).roundToInt() * 2).coerceIn(0, 48)
                onChange(snapped)
            },
            valueRange = 0f..48f,
            steps = 23,
            colors = SliderDefaults.colors(
                thumbColor = HarborColors.Accent,
                activeTrackColor = HarborColors.Accent,
                inactiveTrackColor = HarborColors.Elevated,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ZoomStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .glass(RoundedCornerShape(10.dp), HarborColors.Elevated)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = HarborColors.InkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(
                if (active) HarborColors.Accent.copy(alpha = 0.15f)
                else HarborColors.ElevatedSolid.copy(alpha = 0.6f),
            )
            .border(
                width = 1.dp,
                color = if (active) HarborColors.Accent.copy(alpha = 0.5f) else HarborColors.EdgeSoft,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) HarborColors.Accent else HarborColors.InkMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            color = if (active) HarborColors.Accent else HarborColors.Ink,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(HarborColors.edgeSoft(0.6f)),
    )
}

/** PC night-reading-settings.tsx. Changes apply at once; only the reader's display changes. */
@Composable
private fun NightReadingSettings(saved: NightReading, showTitle: Boolean) {
    val night = remember(saved) { saved.normalized() }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun update(transform: (NightReading) -> NightReading) =
        MangaState.updatePrefs { it.copy(night = transform(it.night).normalized()) }
    // PC's moon + title row; the wide panel's own heading already names the tab, so there only Reset shows.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (showTitle) Arrangement.SpaceBetween else Arrangement.End) {
        if (showTitle) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.DarkMode, null, tint = HarborColors.Ink, modifier = Modifier.size(17.dp))
                Text("Night reading", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { update { NightReading.DEFAULT } }.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Rounded.Refresh, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
            Text("Reset", color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.ElevatedSolid.copy(alpha = 0.6f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf("off" to "Off", "on" to "On", "scheduled" to "Scheduled").forEach { (mode, label) ->
            val on = night.mode == mode
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                    .clickable { update { it.copy(mode = mode) } }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) HarborColors.Accent else HarborColors.InkMuted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    NightSlider("Page brightness", night.brightness, 20, 100) { v -> update { it.copy(brightness = v) } }
    NightSlider("Color warmth", night.warmth, 0, 100) { v -> update { it.copy(warmth = v) } }
    SettingsToggleRow(label = "Invert colors", checked = night.inverted, onToggle = { v -> update { it.copy(inverted = v) } })
    if (night.mode == "scheduled") {
        SectionDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(Triple("Start time", night.start, true), Triple("End time", night.end, false)).forEach { (label, value, isStart) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, color = HarborColors.InkMuted, fontSize = 12.sp)
                    Box(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(8.dp), HarborColors.Elevated, HarborColors.EdgeSoft)
                            .clickable {
                                val h = value.substringBefore(':').toIntOrNull()?.coerceIn(0, 23) ?: 0
                                val m = value.substringAfter(':', "").toIntOrNull()?.coerceIn(0, 59) ?: 0
                                android.app.TimePickerDialog(context, { _, hour, minute ->
                                    val picked = "%02d:%02d".format(java.util.Locale.ROOT, hour, minute)
                                    update { if (isStart) it.copy(start = picked) else it.copy(end = picked) }
                                }, h, m, android.text.format.DateFormat.is24HourFormat(context)).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                    ) { Text(value, color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
        val active = rememberNightActive(night)
        Text(if (active) "Active" else "Inactive", color = HarborColors.InkSubtle, fontSize = 12.sp)
    }
    Text("Only the displayed pages change. Downloads and cached images stay original.", color = HarborColors.InkSubtle, fontSize = 11.5.sp, lineHeight = 15.sp)
}

@Composable
private fun NightSlider(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("$value%", color = HarborColors.InkMuted, fontSize = 13.sp)
        }
        Slider(
            value = value.coerceIn(min, max).toFloat(),
            onValueChange = { v -> onChange(((v / 5f).roundToInt() * 5).coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = (max - min) / 5 - 1,
            colors = SliderDefaults.colors(thumbColor = HarborColors.Accent, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.Elevated),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

