package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.DeviceNetwork
import app.harbor.android.data.devices.ProcessedPicture
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.PillChoice
import app.harbor.android.ui.RowText
import app.harbor.android.ui.settingsSwitchColors

/** Names and values of the picture sliders (PC device-center.tsx ProcessorControls). */
internal val PictureDials: List<Triple<String, (ProcessedPicture) -> Int, (ProcessedPicture, Int) -> ProcessedPicture>> = listOf(
    Triple("Contrast", { it.contrast }, { p, v -> p.copy(contrast = v) }),
    Triple("Saturation", { it.saturation }, { p, v -> p.copy(saturation = v) }),
    Triple("Brightness", { it.brightness }, { p, v -> p.copy(brightness = v) }),
    Triple("Gamma", { it.gamma }, { p, v -> p.copy(gamma = v) }),
    Triple("Hue", { it.hue }, { p, v -> p.copy(hue = v) }),
)
internal val ShaderModes = listOf("" to "Off", "A" to "Mode A", "B" to "Mode B", "C" to "Mode C", "AA" to "Mode A+A", "BB" to "Mode B+B", "CA" to "Mode C+A")

@Composable
internal fun DeviceSwitch(title: String, body: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).clickable(enabled = enabled) { onChange(!on) }.heightIn(min = 44.dp).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RowText(title, body, Modifier.weight(1f).padding(end = 14.dp))
    Switch(checked = on, onCheckedChange = onChange, enabled = enabled, colors = settingsSwitchColors())
}

/** Video processing by a paired computer: whether it is used, and what it does to the picture. */
@Composable
fun ProcessingControls(modifier: Modifier = Modifier) {
    val network = DeviceNetwork.instance ?: return
    val records by network.records.collectAsState()
    val cards by network.cards.collectAsState(emptyList())
    val options = records.options
    val chosen = options.processingPeers.mapNotNull { id -> cards.firstOrNull { it.id == id } }
    val ready = chosen.firstOrNull { it.connected && it.showProcessing }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (chosen.isEmpty()) {
            Text("A paired computer can adjust the picture and apply shaders before sending the video to your TV.", color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp)
            NameText(
                I18n.tr("In {devices}, turn on “{setting}” for a connected computer.").replace("{devices}", I18n.tr("Your Devices")).replace("{setting}", I18n.tr("Use for processing")),
                color = HarborColors.InkSubtle, fontSize = 13.5.sp, lineHeight = 19.sp,
            )
            return@Column
        }
        DeviceSwitch("Video processing", null, options.process) { on -> network.setOptions { it.copy(process = on) } }
        if (ready != null) NameText(ready.name, color = HarborColors.InkSubtle, fontSize = 13.5.sp)
        else Text("Processor offline", color = HarborColors.InkSubtle, fontSize = 13.5.sp)
        if (!options.process) return@Column
        fun set(change: (ProcessedPicture) -> ProcessedPicture) = network.setOptions { it.copy(picture = change(it.picture)) }
        var tab by rememberSaveable { mutableStateOf("picture") }
        PillChoice(listOf("picture" to "Picture adjustments", "shaders" to "Shaders", "hdr" to "HDR10"), tab) { tab = it }
        when (tab) {
            "picture" -> {
                PictureDials.forEach { (label, read, write) ->
                    val value = read(options.picture)
                    Column {
                        Row(Modifier.fillMaxWidth()) {
                            Text(label, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            NameText("$value", color = HarborColors.InkMuted, fontSize = 14.sp)
                        }
                        Slider(
                            value.toFloat(), { v -> set { write(it, Math.round(v)) } }, valueRange = -50f..50f,
                            colors = SliderDefaults.colors(thumbColor = HarborColors.Accent, activeTrackColor = HarborColors.Accent, inactiveTrackColor = HarborColors.Raised),
                        )
                    }
                }
                if (PictureDials.any { it.second(options.picture) != 0 }) Text(
                    "Reset", color = HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.glass(CircleShape, HarborColors.Raised).clickable { set { PictureDials.fold(it) { p, dial -> dial.third(p, 0) } } }.padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
            "shaders" -> {
                PillChoice(ShaderModes, options.picture.anime4k) { mode -> set { it.copy(anime4k = mode) } }
                if (options.picture.anime4k.isNotEmpty()) DeviceSwitch("High quality", null, options.picture.anime4kHq) { on -> set { it.copy(anime4kHq = on) } }
            }
            else -> {
                DeviceSwitch("HDR10", null, options.picture.hdr) { on -> set { it.copy(hdr = on) } }
                DeviceSwitch("Boost SDR to HDR", null, options.picture.hdr && options.picture.boost) { on -> set { it.copy(boost = on, hdr = it.hdr || on) } }
                DeviceSwitch("RTX Video HDR", null, options.picture.hdr && options.picture.rtxHdr) { on -> set { it.copy(rtxHdr = on, hdr = it.hdr || on) } }
                DeviceSwitch("RTX Video Super Resolution", null, options.picture.rtxVsr) { on -> set { it.copy(rtxVsr = on) } }
                Text("RTX needs a Windows computer with an Nvidia RTX card.", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}
