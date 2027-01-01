package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlin.math.roundToInt

/** On a tablet or a phone on its side: the manga reader's panel, its parts on the left and their options beside them. */
@Composable
internal fun EbookSettingsPanel(tab: EbookSettingsTab, onTab: (EbookSettingsTab) -> Unit, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(24.dp)
        val height = minOf(600, (LocalConfiguration.current.screenHeightDp * 0.85f).roundToInt()).coerceAtLeast(300).dp
        Row(Modifier.fillMaxWidth(0.92f).widthIn(max = 760.dp).height(height).glassWindow(shape, HarborColors.RaisedSolid.copy(alpha = 0.97f), HarborColors.EdgeSoft)) {
            Column(
                Modifier.width(196.dp).fillMaxHeight().background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.SurfaceSolid.copy(alpha = 0.7f)).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Reading settings", color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                EbookSettingsTab.entries.forEach { item ->
                    val on = item == tab
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) HarborColors.Accent.copy(alpha = 0.15f) else Color.Transparent)
                            .clickable { onTab(item) }.padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(item.icon, null, tint = if (on) HarborColors.Accent else HarborColors.InkMuted, modifier = Modifier.size(20.dp))
                        Text(item.label, color = if (on) HarborColors.Accent else HarborColors.InkMuted, fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(HarborColors.edgeSoft(0.7f)))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tab.label, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Row(
                        Modifier.glass(CircleShape, HarborColors.Elevated).clickable(onClick = onClose).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Done", color = HarborColors.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Rounded.Close, null, tint = HarborColors.InkMuted, modifier = Modifier.size(15.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.55f)))
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) { content() }
            }
        }
    }
}

/** What a reader, font or theme looks like, beside or above its name. */
@Composable
internal fun ChoicePicture(option: String) {
    val swatch = when (option) {
        "dark" -> Color(0xFF17181B) to Color(0xFFE9E3D8)
        "dim" -> Color(0xFF2D261E) to Color(0xFFEADBC5)
        "light" -> Color(0xFFF4EDDF) to Color(0xFF29251F)
        else -> null
    }
    when {
        swatch != null -> Box(Modifier.size(34.dp).clip(CircleShape).background(swatch.first).border(1.dp, HarborColors.InkSubtle.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            Text("Aa", color = swatch.second, fontSize = 13.sp, fontFamily = FontFamily.Serif)
        }
        option == "harbor" -> Icon(Icons.AutoMirrored.Rounded.Notes, null, tint = HarborColors.Ink, modifier = Modifier.size(26.dp))
        option == "book" -> Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = HarborColors.Ink, modifier = Modifier.size(26.dp))
        else -> Text(if (option == "arabic") "\u0623\u0628" else "Aa", color = HarborColors.Ink, fontSize = 21.sp, fontFamily = if (option == "system") FontFamily.SansSerif else FontFamily.Serif)
    }
}

/** In the panel: a few choices side by side, as cards when they have a picture. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceButtons(label: String, value: String, options: List<String>, pictures: Boolean, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val on = option == value
                val shape = RoundedCornerShape(if (pictures) 14.dp else 12.dp)
                val name: @Composable () -> Unit = {
                    Text(choiceLabel(option), color = if (on) HarborColors.Accent else if (pictures) HarborColors.Ink else HarborColors.InkMuted, fontSize = 12.5.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val box = (if (on) Modifier.clip(shape).background(HarborColors.Accent.copy(alpha = 0.14f)).border(1.dp, HarborColors.Accent.copy(alpha = 0.6f), shape)
                    else Modifier.glass(shape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.5f), HarborColors.EdgeSoft)).clickable { onSelect(option) }
                if (pictures) Column(box.width(104.dp).padding(horizontal = 6.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) { ChoicePicture(option) }
                    name()
                } else Box(box.padding(horizontal = 14.dp, vertical = 9.dp)) { name() }
            }
        }
    }
}

/** A setting you slide, its value on the right; the buttons at its ends move it by one [step]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float = if (range.endInclusive > 10f) 1f else 0.05f, percent: Boolean = false, onChange: (Float) -> Unit,
) {
    // Whole-number settings (size, width, margins) read "19", fractional ones (line height) "1.85".
    val shown = when {
        percent -> "${(if (range.endInclusive <= 1f) value * 100 else value).roundToInt()}%"
        range.endInclusive > 10f -> value.roundToInt().toString()
        else -> "%.2f".format(value).trimEnd('0').trimEnd('.', ',')
    }
    fun move(by: Int) = onChange((((value / step).roundToInt() + by) * step).coerceIn(range))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(shown, color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StepButton(Icons.Rounded.Remove, "$label \u2212", value > range.start) { move(-1) }
            Slider(
                value.coerceIn(range), { onChange(((it / step).roundToInt() * step).coerceIn(range)) }, valueRange = range, modifier = Modifier.weight(1f),
                thumb = { Box(Modifier.size(20.dp).clip(CircleShape).background(HarborColors.Accent)) },
                track = { state ->
                    val filled = (state.value - range.start) / (range.endInclusive - range.start)
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(HarborColors.Ink.copy(alpha = 0.14f))) {
                        Box(Modifier.fillMaxWidth(filled.coerceIn(0f, 1f)).fillMaxHeight().background(HarborColors.Accent))
                    }
                },
            )
            StepButton(Icons.Rounded.Add, "$label +", value < range.endInclusive) { move(1) }
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(36.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) HarborColors.InkMuted else HarborColors.InkSubtle.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun ReaderToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onChange, colors = SwitchDefaults.colors(
            checkedTrackColor = HarborColors.Accent, checkedThumbColor = HarborColors.OnAccent,
            uncheckedTrackColor = HarborColors.Elevated, uncheckedThumbColor = HarborColors.InkMuted, uncheckedBorderColor = HarborColors.EdgeSoft,
        ))
    }
}

/** A heading over settings that belong together, with a line above it. */
@Composable
internal fun SettingsPart(title: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.edgeSoft(0.6f)))
        Text(title, color = HarborColors.InkMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SettingsButton(label: String, icon: ImageVector, hint: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.glass(shape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.6f), HarborColors.EdgeSoft).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(icon, null, tint = HarborColors.InkMuted, modifier = Modifier.size(17.dp))
            Text(label, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        hint?.let { Text(it, color = HarborColors.InkSubtle, fontSize = 11.5.sp, modifier = Modifier.weight(1f, fill = false)) }
    }
}
