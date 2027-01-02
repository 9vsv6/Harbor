package app.harbor.android.ui.devices

import app.harbor.android.ui.onPage
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.DeviceEditor
import app.harbor.android.data.devices.DeviceSettingLabels
import app.harbor.android.data.devices.DeviceSettings
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.SettingsSearchField
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

private val CardShape = RoundedCornerShape(18.dp)
private val RowDivider get() = HarborColors.Tint.copy(alpha = 0.06f)
private val DangerInk get() = Color(0xFFF87171).onPage

private val NULLABLE_RANGES = setOf(
    "animeWatchedThreshold",
    "nonAnimeWatchedThreshold",
    "bigPictureOverscan",
)

private val PRESET_SWATCHES = listOf(
    "#FFFFFF",
    "#FFCC00",
    "#F0A35E",
    "#5AC8FA",
    "#34C759",
    "#FF3B30",
    "#000000",
)

/** While another device's settings are on screen. */
internal var deviceSettingsOpen by mutableStateOf(false)

/** Full-screen editor for another paired device's settings (PC views/settings.tsx PairedSettings). */
@Composable
fun DeviceSettingsPage(id: String, name: String, onClose: () -> Unit) {
    androidx.compose.runtime.DisposableEffect(Unit) {
        deviceSettingsOpen = true
        onDispose { deviceSettingsOpen = false }
    }
    val scope = rememberCoroutineScope()
    val editor = remember(id) { DeviceEditor(id, scope) }
    val state by editor.state.collectAsState()
    var query by rememberSaveable(id) { mutableStateOf("") }
    var expanded by remember(id) { mutableStateOf<Set<String>?>(null) }

    BackHandler(onBack = onClose)

    val values = state.values
    val needle = query.trim()
    val visibleGroups = remember(values, needle, I18n.code) {
        if (values == null) emptyList()
        else DeviceSettingLabels.groups.mapNotNull { group ->
            val rows = group.rows.filter { row ->
                row.key in values && (needle.isEmpty() || I18n.tr(row.label).contains(needle, ignoreCase = true))
            }
            if (rows.isEmpty()) null else DeviceSettingLabels.Group(group.title, rows)
        }
    }

    // Open only the first visible group once values arrive.
    LaunchedEffect(values != null, id) {
        if (values != null && expanded == null) {
            val first = DeviceSettingLabels.groups.firstOrNull { g -> g.rows.any { it.key in values } }?.title
            expanded = setOfNotNull(first)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .harborPage()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") {
                Column(
                    Modifier.widthIn(max = 860.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TopBar(name = name, saving = state.saving, onClose = onClose)
                    if (values != null && !state.failed) {
                        SettingsSearchField(query) { query = it }
                    }
                }
            }

            when {
                state.failed -> item(key = "failed") {
                    ErrorCard(name = name, onRetry = editor::load)
                }

                values == null -> item(key = "loading") {
                    LoadingCard()
                }

                visibleGroups.isEmpty() -> item(key = "empty") {
                    Box(
                        Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("No settings match that.", color = HarborColors.InkMuted, fontSize = 15.sp)
                    }
                }

                else -> items(visibleGroups, key = { it.title }) { group ->
                    val open = needle.isNotEmpty() || group.title in expanded.orEmpty()
                    GroupCard(
                        group = group,
                        values = values,
                        open = open,
                        onToggleOpen = {
                            if (needle.isEmpty()) {
                                val now = expanded.orEmpty()
                                expanded = if (group.title in now) now - group.title else now + group.title
                            }
                        },
                        onSet = editor::set,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopBar(name: String, saving: Boolean, onClose: () -> Unit) {
    val heading = remember(name, I18n.code) {
        I18n.tr("Changing settings on {device}").replace("{device}", name)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(HarborColors.Surface)
                    .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = I18n.tr("Back"),
                    tint = HarborColors.Ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            NameText(
                text = heading,
                color = HarborColors.Ink,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionPill(label = "Return to this device", onClick = onClose)
            if (saving) {
                Row(
                    Modifier.heightIn(min = 44.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = HarborColors.Accent,
                        strokeWidth = 2.dp,
                    )
                    Text("Saving…", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                }
            }
        }
    }
}

@Composable
private fun ActionPill(
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (accent) HarborColors.Accent else HarborColors.Elevated
    val ink = if (accent) HarborColors.OnAccent else HarborColors.Ink
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .then(if (accent) Modifier else Modifier.border(1.dp, HarborColors.EdgeSoft, CircleShape))
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = ink, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LoadingCard() {
    Row(
        Modifier
            .widthIn(max = 860.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            color = HarborColors.Accent,
            strokeWidth = 2.5.dp,
        )
        Text("Loading settings…", color = HarborColors.InkMuted, fontSize = 15.5.sp)
    }
}

@Composable
private fun ErrorCard(name: String, onRetry: () -> Unit) {
    val message = remember(name, I18n.code) {
        I18n.tr("Couldn't reach {device}. Its settings weren't changed.").replace("{device}", name)
    }
    Column(
        Modifier
            .widthIn(max = 860.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        NameText(
            text = message,
            color = DangerInk,
            fontSize = 15.5.sp,
            lineHeight = 22.sp,
        )
        ActionPill(label = "Try again", accent = true, onClick = onRetry)
    }
}

@Composable
private fun GroupCard(
    group: DeviceSettingLabels.Group,
    values: Map<String, JsonPrimitive>,
    open: Boolean,
    onToggleOpen: () -> Unit,
    onSet: (String, JsonPrimitive) -> Unit,
) {
    Column(
        Modifier
            .widthIn(max = 860.dp)
            .fillMaxWidth()
            .clip(CardShape)
            .background(HarborColors.Surface)
            .border(1.dp, HarborColors.EdgeSoft, CardShape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleOpen)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = group.title,
                color = HarborColors.Ink,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
                modifier = Modifier.weight(1f),
            )
            NameText(
                text = group.rows.size.toString(),
                color = HarborColors.InkSubtle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                imageVector = if (open) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = I18n.tr(if (open) "Collapse" else "Expand"),
                tint = HarborColors.InkMuted,
                modifier = Modifier.size(22.dp),
            )
        }
        if (open) {
            group.rows.forEach { row ->
                val value = values[row.key] ?: return@forEach
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(RowDivider))
                SettingItemRow(row = row, value = value, onSet = { onSet(row.key, it) })
            }
        }
    }
}

@Composable
private fun SettingItemRow(
    row: DeviceSettingLabels.Row,
    value: JsonPrimitive,
    onSet: (JsonPrimitive) -> Unit,
) {
    when {
        row.key in DeviceSettings.toggles -> ToggleSettingRow(
            row = row,
            checked = value.booleanOrNull == true,
            onChange = { onSet(JsonPrimitive(it)) },
        )

        row.key in DeviceSettings.choices -> ChoiceSettingRow(
            row = row,
            selected = value.contentOrNull.orEmpty(),
            options = DeviceSettings.choices[row.key].orEmpty(),
            onPick = { onSet(JsonPrimitive(it)) },
        )

        row.key in DeviceSettings.ranges -> {
            val range = DeviceSettings.ranges[row.key] ?: return
            RangeSettingRow(
                row = row,
                range = range,
                current = value.doubleOrNull ?: range.min,
                onCommit = onSet,
            )
        }

        row.key in DeviceSettings.colors -> ColorSettingRow(
            row = row,
            current = value.contentOrNull.orEmpty().uppercase(Locale.ROOT),
            onPick = { onSet(JsonPrimitive(it)) },
        )
    }
}

@Composable
private fun RowHeader(label: String, sub: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            color = HarborColors.Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 22.sp,
        )
        if (!sub.isNullOrBlank()) {
            Text(
                text = sub,
                color = HarborColors.InkMuted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun ToggleSettingRow(
    row: DeviceSettingLabels.Row,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RowHeader(row.label, row.sub, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = HarborColors.Accent,
                checkedThumbColor = Color.White,
                checkedBorderColor = HarborColors.Accent,
                uncheckedTrackColor = HarborColors.Raised,
                uncheckedThumbColor = HarborColors.InkMuted,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceSettingRow(
    row: DeviceSettingLabels.Row,
    selected: String,
    options: List<String>,
    onPick: (String) -> Unit,
) {
    val chosenName = row.options[selected] ?: selected
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowHeader(row.label, row.sub, Modifier.weight(1f))
            if (chosenName.isNotEmpty()) {
                Text(
                    text = chosenName,
                    color = HarborColors.Accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp),
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val active = option == selected
                val label = row.options[option] ?: option
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) HarborColors.Ink else HarborColors.Elevated)
                        .then(
                            if (active) Modifier
                            else Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                        )
                        .clickable { onPick(option) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (active) HarborColors.Canvas else HarborColors.InkMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun RangeSettingRow(
    row: DeviceSettingLabels.Row,
    range: DeviceSettings.Range,
    current: Double,
    onCommit: (JsonPrimitive) -> Unit,
) {
    val nullable = row.key in NULLABLE_RANGES
    val min = range.min.toFloat()
    val max = range.max.toFloat()
    val isAuto = nullable && abs(current) < 0.0001
    var draft by remember(row.key, current) {
        mutableFloatStateOf((if (isAuto) range.min else current).toFloat().coerceIn(min, max))
    }
    var dragging by remember(row.key) { mutableStateOf(false) }

    val shownValue = if (dragging) steppedNumber(range, draft.toDouble()) else current
    val readout = formatRangeValue(row, range, shownValue)

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowHeader(row.label, row.sub, Modifier.weight(1f))
            NameText(
                text = readout,
                color = HarborColors.Accent,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Slider(
                value = draft.coerceIn(min, max),
                onValueChange = {
                    dragging = true
                    draft = it
                },
                onValueChangeFinished = {
                    dragging = false
                    DeviceSettings.stepped(row.key, draft.toDouble())?.let(onCommit)
                },
                valueRange = min..max,
                colors = SliderDefaults.colors(
                    thumbColor = HarborColors.Accent,
                    activeTrackColor = HarborColors.Accent,
                    inactiveTrackColor = HarborColors.Raised,
                ),
                modifier = Modifier.weight(1f),
            )
            // Nullable ranges whose slider starts above 0 need an explicit chip to return to 0 (Automatic).
            if (nullable && range.min > 0.0) {
                val autoSelected = isAuto && !dragging
                Box(
                    Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (autoSelected) HarborColors.Ink else HarborColors.Elevated)
                        .then(
                            if (autoSelected) Modifier
                            else Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)),
                        )
                        .clickable {
                            dragging = false
                            onCommit(JsonPrimitive(0))
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Automatic",
                        color = if (autoSelected) HarborColors.Canvas else HarborColors.InkMuted,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSettingRow(
    row: DeviceSettingLabels.Row,
    current: String,
    onPick: (String) -> Unit,
) {
    val swatches = remember(current) {
        if (current.matches(Regex("^#[0-9A-F]{6}$")) && current !in PRESET_SWATCHES) {
            PRESET_SWATCHES + current
        } else {
            PRESET_SWATCHES
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowHeader(row.label, row.sub, Modifier.weight(1f))
            if (current.isNotEmpty()) {
                NameText(
                    text = current,
                    color = HarborColors.InkMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            swatches.forEach { hex ->
                val color = parseHexColor(hex) ?: return@forEach
                val selected = hex.equals(current, ignoreCase = true)
                val checkTint = if (isLightColor(color)) Color(0xFF121316) else Color.White
                val swatchLabel = if (selected) "$hex, ${I18n.tr("Selected")}" else hex
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) HarborColors.Accent else HarborColors.EdgeSoft,
                            shape = CircleShape,
                        )
                        .semantics { contentDescription = swatchLabel }
                        .clickable { onPick(hex) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = checkTint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun steppedNumber(range: DeviceSettings.Range, value: Double): Double =
    round((round(value / range.step) * range.step).coerceIn(range.min, range.max) * 10_000) / 10_000

private fun formatRangeValue(
    row: DeviceSettingLabels.Row,
    range: DeviceSettings.Range,
    value: Double,
): String {
    if (row.key in NULLABLE_RANGES && abs(value) < 0.0001) return I18n.tr("Automatic")
    when (row.key) {
        "nextEpisodeLeadSec" -> {
            if (value < 0.0) return I18n.tr("Auto")
            if (abs(value) < 0.0001) return I18n.tr("Off")
        }
        "endScreenLeadSec" -> {
            if (value < 0.0) return I18n.tr("At the end")
            if (abs(value) < 0.0001) return I18n.tr("Off")
        }
        "endScreenCountdownSec", "skipButtonHideSec" -> {
            if (abs(value) < 0.0001) return I18n.tr("Off")
        }
    }
    if (row.unit == "%") {
        // Ratios (0..1, 0..0.1, 1..6) display as percentages while 0..100 ranges are already percentages.
        val pct = if (range.max <= 10.0) value * 100.0 else value
        return "${formatCleanNumber(pct)}%"
    }
    if (row.key == "sharpen") return String.format(Locale.ROOT, "%.2f", value)
    return "${formatCleanNumber(value)}${row.unit}"
}

private fun formatCleanNumber(value: Double): String {
    val rounded = round(value * 100.0) / 100.0
    return if (abs(rounded - round(rounded)) < 0.001) {
        round(rounded).toLong().toString()
    } else {
        rounded.toString()
    }
}

private fun parseHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

private fun isLightColor(color: Color): Boolean =
    0.299f * color.red + 0.587f * color.green + 0.114f * color.blue > 0.6f
