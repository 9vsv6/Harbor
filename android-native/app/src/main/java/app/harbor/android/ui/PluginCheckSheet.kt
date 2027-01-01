package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import app.harbor.android.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.harbor.android.data.plugins.InstalledPlugin
import app.harbor.android.data.plugins.PluginCheck
import app.harbor.android.data.plugins.Plugins
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.manga.ExtensionIcon

private val Works = Color(0xFF22C55E)
private val Empty = Color(0xFFF59E0B)
private val Broken = Color(0xFFEF4444)

/** Check it works: asks the plugin about a real title while you watch, then says what each of its providers found. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PluginCheckSheet(plugin: InstalledPlugin, onClose: () -> Unit) {
    if (Perf.isTv) Dialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 460.dp).glassWindow(RoundedCornerShape(24.dp), HarborColors.Surface).verticalScroll(rememberScrollState()).padding(24.dp)) { CheckBody(plugin, onClose) }
    } else ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = HarborColors.Surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 20.dp)) { CheckBody(plugin, onClose) }
    }
}

@Composable
private fun CheckBody(plugin: InstalledPlugin, onClose: () -> Unit) {
    var round by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<PluginCheck?>(null) }
    LaunchedEffect(plugin.id, round) {
        result = null
        result = Plugins.check(plugin)
    }
    val done = result
    val first = remember { FocusRequester() }
    LaunchedEffect(done != null) { if (Perf.isTv) runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ExtensionIcon(plugin.icon, 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NameText(plugin.name, color = HarborColors.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Check it works", color = HarborColors.InkSubtle, fontSize = 13.sp)
            }
        }
        val tint = when { done == null -> HarborColors.Accent; done.works -> Works; done.problem != null -> Broken; else -> Empty }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha = 0.1f)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (done == null) CircularProgressIndicator(Modifier.size(38.dp).padding(3.dp), color = tint, strokeWidth = 3.dp)
            else Icon(
                when { done.works -> Icons.Rounded.Check; done.problem != null -> Icons.Rounded.Close; else -> Icons.Rounded.PriorityHigh }, null, tint = Color.White,
                modifier = Modifier.size(38.dp).clip(CircleShape).background(tint).padding(8.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    when { done == null -> "Checking…"; done.works -> "It works"; done.problem != null -> "It couldn't load"; else -> "Nothing came back" },
                    color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                val query = done?.query ?: Plugins.checkQuery(plugin)
                Text(
                    when {
                        done?.problem != null -> done.problem
                        done == null || done.works -> I18n.with("Searched for {name}", "\u201C$query\u201D")
                        else -> "Its site may be down, or may have moved."
                    },
                    color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
        }
        if (!done?.found.isNullOrEmpty()) Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp), HarborColors.Elevated)) {
            done?.found?.forEachIndexed { i, (name, count) ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(HarborColors.EdgeSoft))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if ((count ?: 0) > 0) Works else Empty))
                    NameText(name, color = HarborColors.Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(when (count) { null -> "No answer"; 0 -> "No results"; 1 -> "1 result"; else -> "$count results" }, color = HarborColors.InkMuted, fontSize = 13.sp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HGhostButton(onClick = { round++ }, enabled = done != null, modifier = Modifier.weight(1f)) { Text("Check again") }
            HButton(onClick = onClose, modifier = Modifier.weight(1f).focusRequester(first)) { Text("Done") }
        }
    }
}
