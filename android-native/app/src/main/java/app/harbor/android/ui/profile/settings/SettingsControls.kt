package app.harbor.android.ui.profile.settings

import app.harbor.android.ui.onPage
import app.harbor.android.ui.theme.glassWindow
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.profile.ProfileTextField

/** PC: profile-settings.tsx Field, SectionHead, ActionRow and modal shells. */
@Composable
internal fun SettingsField(label: String, value: String, max: Int = 400, hint: String = "", placeholder: String = "",
    enabled: Boolean = true, multiline: Boolean = false, monospace: Boolean = false, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (hint.isNotEmpty()) Text(hint, color = HarborColors.InkSubtle, fontSize = 12.sp, modifier = Modifier.widthIn(max = 230.dp))
        }
        ProfileTextField(value, { onChange(it.take(max)) }, Modifier.fillMaxWidth(), enabled = enabled,
            singleLine = !multiline, minLines = if (multiline) 8 else 1, compact = true, placeholder = placeholder, monospace = monospace)
    }
}

@Composable
internal fun SettingsHead(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 19.sp, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
        Text(description, color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = HarborColors.EdgeSoft)
    }
}

@Composable
internal fun SettingsCard(title: String, description: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(HarborColors.Elevated, RoundedCornerShape(12.dp))
        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title.isNotEmpty() || description.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            if (description.isNotBlank()) Text(description, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 19.sp)
        }
        content()
    }
}

/** PC: profile-settings.tsx ActionRow. Stack only where a phone cannot fit the action. */
@Composable
internal fun SettingsAction(title: String, description: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(HarborColors.Elevated, RoundedCornerShape(12.dp))
        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 14.dp)) {
        if (maxWidth < 320.dp) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsActionText(title, description)
            SettingsButton(label, enabled, onClick = onClick)
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) { SettingsActionText(title, description) }
            SettingsButton(label, enabled, onClick = onClick)
        }
    }
}

@Composable
private fun SettingsActionText(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Text(description, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 19.sp)
    }
}

@Composable
internal fun SettingsPrivacyChoice(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier,
    help: String = "", onClick: () -> Unit) {
    Column(modifier.background(if (selected) HarborColors.Surface else HarborColors.SurfaceSolid.copy(alpha = .4f), RoundedCornerShape(6.dp))
        .border(1.dp, if (selected) HarborColors.Ink else HarborColors.EdgeSoft, RoundedCornerShape(6.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(10.dp), horizontalAlignment = if (help.isEmpty()) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SettingsIcon(label, size = 16.dp, tint = if (selected) HarborColors.Ink else HarborColors.InkSubtle)
        Text(label, color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        if (help.isNotEmpty()) Text(help, color = HarborColors.InkSubtle, fontSize = 11.5.sp, lineHeight = 16.sp)
    }
}

@Composable
internal fun SettingsButton(label: String, enabled: Boolean = true, selected: Boolean = false, primary: Boolean = false,
    icon: String? = if (primary) "Check" else when (label) { "Preview", "Customize", "Arrange", "Upload", "Upload photo" -> label; else -> null },
    onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(Modifier.heightIn(min = if (primary) 44.dp else 40.dp).background(if (primary) HarborColors.Accent else if (selected) HarborColors.Surface else HarborColors.Canvas.copy(alpha = .7f), shape)
        .border(1.dp, if (selected) HarborColors.Ink else HarborColors.EdgeSoft, shape)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (primary) 20.dp else 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) SettingsIcon(icon, size = if (primary) 18.dp else 16.dp, tint = (if (primary) HarborColors.OnAccent else HarborColors.Ink).copy(alpha = if (enabled) 1f else .4f))
        Text(label, color = (if (primary) HarborColors.OnAccent else HarborColors.Ink).copy(alpha = if (enabled) 1f else .4f), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SettingsChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Box(Modifier.background(if (selected) HarborColors.Accent else Color.Transparent, shape)
        .border(1.dp, if (selected) Color.Transparent else HarborColors.EdgeSoft, shape)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(label, color = if (selected) HarborColors.OnAccent else HarborColors.InkMuted, fontSize = 12.sp)
    }
}

@Composable
internal fun SettingsToggle(title: String, description: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(HarborColors.Elevated, RoundedCornerShape(12.dp))
        .border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(description, color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 19.sp)
        }
        val offset by animateDpAsState(if (value) 20.dp else 0.dp, tween(200), label = "profile switch")
        // PC: disabled:opacity-50 on the switch.
        Box(Modifier.size(44.dp, 24.dp).alpha(if (enabled) 1f else 0.5f).background(if (value) HarborColors.Accent else HarborColors.Raised, CircleShape)
            .semantics { contentDescription = app.harbor.android.i18n.I18n.tr(title) }
            .toggleable(value = value, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(2.dp)) {
            Box(Modifier.offset(x = offset).size(20.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
internal fun SettingsModal(title: String, busy: Boolean, error: String?, onClose: () -> Unit, onSave: (() -> Unit)?,
    footer: String = "", saveLabel: String = "Save", showCancel: Boolean = true, maxWidth: Dp = 672.dp, compact: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(16.dp).widthIn(max = maxWidth).fillMaxWidth()
            .then(if (compact) Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .88f).dp) else Modifier.fillMaxHeight(.88f))
            .glassWindow(RoundedCornerShape(12.dp), HarborColors.Surface, HarborColors.EdgeSoft)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), color = HarborColors.Ink, fontSize = 20.sp)
                IconButton(enabled = !busy, onClick = onClose) { SettingsIcon("Close", "Close", 20.dp, HarborColors.InkMuted) }
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            Column(Modifier.weight(1f, fill = !compact).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                content()
                if (error != null) Text(error, color = Color(0xFFEF6666).onPage, fontSize = 13.sp)
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(footer, Modifier.weight(1f), color = HarborColors.InkSubtle, fontSize = 12.sp)
                if (showCancel) TextButton(enabled = !busy, onClick = onClose) { Text("Cancel", color = HarborColors.InkMuted) }
                if (onSave != null) SettingsButton(if (busy) "Saving" else saveLabel, !busy, primary = true, onClick = onSave)
            }
        }
    }
}

internal fun hexColor(value: String, fallback: Color = HarborColors.Surface): Color =
    runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(fallback)

internal fun normalizeHex(value: String): String? {
    val v = value.trim().lowercase(java.util.Locale.ROOT)
    if (Regex("#[0-9a-f]{6}").matches(v)) return v
    return if (Regex("#[0-9a-f]{3}").matches(v)) "#" + v.drop(1).map { "$it$it" }.joinToString("") else null
}
