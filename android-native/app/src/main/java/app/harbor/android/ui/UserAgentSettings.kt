package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.manga.ringClickable

private val AgentShape = RoundedCornerShape(16.dp)

/** The browser every kind of extension says it is: this device's, another from the list, or one you write. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UserAgentSettings() {
    val chosen by ExtensionNet.userAgent.collectAsState()
    val listed = ExtensionNet.AGENTS.any { it.second == chosen }
    var writing by remember { mutableStateOf(!listed) }
    val own = remember { ExtensionNet.deviceAgent() }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Sites are told this is the browser asking. Change it only when a site refuses this one: Cloudflare checks pass most often with this device's own.",
            color = HarborColors.InkMuted, fontSize = 13.5.sp, lineHeight = 19.sp,
        )
        // Manga and eBooks are the phone's and tablet's.
        if (!Perf.isTv) FlowRow(
            Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Used by", color = HarborColors.InkSubtle, fontSize = 12.5.sp, modifier = Modifier.align(Alignment.CenterVertically))
            for (kind in listOf("Manga", "eBooks", "Plugins")) Text(
                kind, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.glass(CircleShape, HarborColors.Elevated).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        ExtensionNet.AGENTS.forEach { (label, agent) ->
            val icon = when {
                agent.isEmpty() -> if (Perf.isTv) Icons.Rounded.Tv else Icons.Rounded.PhoneAndroid
                "iPhone" in agent -> Icons.Rounded.PhoneIphone
                else -> Icons.Rounded.DesktopWindows
            }
            AgentCard(icon, label, agent.ifEmpty { own }, on = !writing && chosen == agent, tag = "Recommended".takeIf { agent.isEmpty() }) {
                writing = false
                ExtensionNet.setUserAgent(agent)
            }
        }
        var text by remember { mutableStateOf(chosen.ifBlank { own }) }
        AgentCard(Icons.Rounded.Edit, "Custom", if (listed) "Write your own" else chosen, on = writing, tag = null) {
            if (!writing) { text = chosen.ifBlank { own }; writing = true }
        }
        AnimatedVisibility(writing) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3)
                val usable = ExtensionNet.usableAgent(text)
                if (!usable) Text("Use plain letters, numbers and signs, at least 8 of them.", color = HarborColors.InkMuted, fontSize = 13.sp)
                val saved = text.trim() == chosen
                HButton(onClick = { ExtensionNet.setUserAgent(text) }, enabled = usable && !saved, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Saved" else "Save") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentCard(icon: ImageVector, label: String, agent: String, on: Boolean, tag: String?, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(AgentShape).background(if (on) HarborColors.Elevated else HarborColors.Surface)
            .border(1.dp, if (on) HarborColors.Accent else HarborColors.EdgeSoft, AgentShape)
            .ringClickable(AgentShape, onPick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            icon, null, tint = if (on) HarborColors.Accent else HarborColors.InkMuted,
            modifier = Modifier.size(42.dp).glass(RoundedCornerShape(12.dp), HarborColors.Raised).padding(10.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (tag != null) Text(
                    tag, color = HarborColors.Accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterVertically).clip(CircleShape).background(HarborColors.Accent.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (agent == "Write your own") Text(agent, color = HarborColors.InkSubtle, fontSize = 12.sp)
            else NameText("\u200E" + agent, color = HarborColors.InkSubtle, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = if (on) 4 else 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (on) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked, null,
            tint = if (on) HarborColors.Accent else HarborColors.InkSubtle, modifier = Modifier.size(22.dp),
        )
    }
}
