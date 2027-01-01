package app.harbor.android.player

import app.harbor.android.ui.theme.glassWindow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.PlayerPrefs
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors

private const val COLUMNS = 4

/**
 * The release's phone tools panel (transport/phone-tools.tsx): every tool that isn't on the bar, with its name,
 * from the bottom of an upright screen or down the right side of one [lying] down. Holding a tool pins it to the
 * bar; Edit makes a tap do that.
 */
@Composable
internal fun ToolsPanel(state: PlayerState, prefs: PlayerPrefs, actions: PlayerActions, canCast: Boolean, modifier: Modifier, lying: Boolean) {
    var editing by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    val settings = state.settings
    val tools = ToolLayout.panel(settings).filter { available(it, state, canCast) }
    val pin = { tool: PlayerTool ->
        val changed = ToolLayout.togglePin(tool, settings)
        full = changed == null
        if (changed != null) actions.updateSettings { ToolLayout.togglePin(tool, it) ?: it }
    }
    Column(
        // The right side in Arabic too: the controls it covers don't mirror.
        modifier.glassWindow(if (lying) AbsoluteRoundedCornerShape(topLeft = 24.dp, bottomLeft = 24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), PlayerMenuColors.Elevated)
            .clickable(interactionSource = null, indication = null) {}
            .windowInsetsPadding(WindowInsets.displayCutout.only(if (lying) WindowInsetsSides.Right + WindowInsetsSides.Vertical else WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp).padding(top = if (lying) 16.dp else 20.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Player tools", color = PlayerMenuColors.Ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (full) "The bar is full, take one off first" else if (editing) "Tap to pin to the bar or take off" else "Hold to pin to the bar",
                    color = if (full) Color(0xFFE5484D) else PlayerMenuColors.InkMuted, fontSize = 12.sp, lineHeight = 16.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Box(
                Modifier.height(44.dp).clip(CircleShape).background(PlayerMenuColors.Raised).clickable { editing = !editing; full = false }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (editing) "Done" else "Edit", color = PlayerMenuColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // The last one is the title's own menu, which has no place on a bar.
            for (row in (tools + null).chunked(COLUMNS)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (tool in row) {
                    if (tool == null) Tile(painterResource(R.drawable.player_more), "More", lit = false, pinned = false, enabled = !editing, Modifier.weight(1f), onHold = null) { state.panel = Panel.More }
                    else Tile(
                        painter(tool, state), nameOf(tool, state), lit(tool, state, prefs), ToolLayout.pinned(tool, settings), enabled = true, Modifier.weight(1f), onHold = { pin(tool) },
                    ) { if (editing) pin(tool) else use(tool, state, actions) }
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(icon: Painter, label: String, lit: Boolean, pinned: Boolean, enabled: Boolean, modifier: Modifier, onHold: (() -> Unit)?, onClick: () -> Unit) {
    val state = if (pinned) I18n.tr("Pinned") else ""
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).combinedClickable(enabled = enabled, onLongClick = onHold, onClick = onClick)
            .semantics { if (state.isNotEmpty()) stateDescription = state }.alpha(if (enabled) 1f else 0.45f).padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(PlayerMenuColors.Raised), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (lit) HarborColors.Accent else PlayerMenuColors.Ink, modifier = Modifier.size(22.dp))
            }
            if (pinned) Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp).size(20.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.player_pin), null, tint = HarborColors.OnAccent, modifier = Modifier.size(12.dp))
            }
        }
        Text(label, color = PlayerMenuColors.InkMuted, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
