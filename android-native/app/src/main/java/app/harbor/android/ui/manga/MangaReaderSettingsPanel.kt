// Mirrors PC src/views/manga/manga-reader/reader-settings.tsx and reader-settings-frame.tsx.
package app.harbor.android.ui.manga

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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    DIRECTION("Direction", "flip-direction"),
    FIT("Fit", "image-position"),
    BACKGROUND("Background", "brightness"),
    ZOOM("Zoom & sharpness", "zoom"),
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
                    .clip(panelShape)
                    .background(HarborColors.Raised.copy(alpha = 0.96f))
                    .border(1.dp, HarborColors.EdgeSoft, panelShape),
            ) {
                // Left category rail
                Column(
                    modifier = Modifier
                        .width(196.dp)
                        .fillMaxHeight()
                        .background(HarborColors.Surface.copy(alpha = 0.7f))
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
                            AsyncImage(
                                model = "$READER_ICON_BASE/${item.icon}.png",
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(22.dp)
                                    .alpha(if (active) 1f else 0.65f),
                            )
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
                        .background(HarborColors.EdgeSoft.copy(alpha = 0.7f)),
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
                            .background(HarborColors.EdgeSoft.copy(alpha = 0.55f)),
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
                        )
                    }
                }
            }
        } else {
            val maxHeight = (config.screenHeightDp * 0.84f).roundToInt().coerceAtLeast(360).dp
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 520.dp)
                    .heightIn(max = maxHeight)
                    .clip(panelShape)
                    .background(HarborColors.Raised.copy(alpha = 0.96f))
                    .border(1.dp, HarborColors.EdgeSoft, panelShape),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Reader settings",
                        color = HarborColors.Ink,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    DoneButton(onClick = onDismiss)
                }

                // Horizontal scrollable category pill row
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
                                    else HarborColors.Elevated.copy(alpha = 0.55f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) HarborColors.Accent.copy(alpha = 0.55f) else HarborColors.EdgeSoft,
                                    shape = pillShape,
                                )
                                .clickable { category = item }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AsyncImage(
                                model = "$READER_ICON_BASE/${item.icon}.png",
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(18.dp)
                                    .alpha(if (active) 1f else 0.65f),
                            )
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

                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(HarborColors.EdgeSoft.copy(alpha = 0.6f)),
                )

                // Content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CategoryContent(
                        category = category,
                        prefs = prefs,
                        onPickBackground = onPickBackground,
                    )
                }
            }
        }
    }
}

@Composable
private fun DoneButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(HarborColors.Elevated)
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
                                else HarborColors.Elevated.copy(alpha = 0.45f),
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
                            text = item.label,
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
                                else HarborColors.Elevated.copy(alpha = 0.5f),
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
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .width(102.dp)
            .clip(shape)
            .background(
                if (selected) HarborColors.Accent.copy(alpha = 0.12f)
                else HarborColors.Elevated.copy(alpha = 0.45f),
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
                    tint = HarborColors.Canvas,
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
                    checkedThumbColor = HarborColors.Canvas,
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
            .clip(RoundedCornerShape(10.dp))
            .background(HarborColors.Elevated)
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
                else HarborColors.Elevated.copy(alpha = 0.6f),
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
            .background(HarborColors.EdgeSoft.copy(alpha = 0.6f)),
    )
}
