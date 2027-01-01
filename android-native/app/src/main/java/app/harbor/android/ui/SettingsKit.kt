package app.harbor.android.ui

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import app.harbor.android.i18n.Icon
import androidx.compose.material3.Switch
import app.harbor.android.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Harbor's settings kit (src/views/settings/kit.tsx, shared.tsx and the .hset-* styles in
 * index.css), in Compose: flat rows with hairlines between them, uppercase section labels,
 * segmented option scales, and Harbor's three button styles. No cards.
 */

private val Hairline get() = HarborColors.Tint.copy(alpha = 0.05f)
private val Edge get() = lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.34f).copy(alpha = 0.251f)

/** "‹ Back", the page title, and the search field, as Harbor's phone settings header. */
@Composable
fun SettingsHeader(title: String, onBack: (() -> Unit)?, query: String, icon: (@Composable () -> Unit)? = null, onQuery: (String) -> Unit) {
    // A phone held sideways: Back, the title and the search on one row, so the list keeps the height.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    if (config.screenWidthDp > config.screenHeightDp && config.screenHeightDp < 480) {
        Row(
            Modifier.fillMaxWidth().harborPage().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onBack != null) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", tint = HarborColors.InkMuted, modifier = Modifier.size(26.dp))
                }
            }
            Text(
                title, color = HarborColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 320.dp),
            )
            Box(Modifier.weight(1f)) { SettingsSearchField(query, onQuery) }
        }
        return
    }
    // Phones: Back, the page's icon and its title on one line.
    if (!app.harbor.android.perf.Perf.isTv) {
        Column(Modifier.fillMaxWidth().harborPage().padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp).heightIn(min = 46.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (onBack != null) Box(
                    Modifier.size(44.dp).glass(CircleShape, HarborColors.Surface, HarborColors.EdgeSoft).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", tint = HarborColors.Ink, modifier = Modifier.size(26.dp)) }
                icon?.invoke()
                Text(
                    title, color = HarborColors.Ink, fontSize = if (onBack == null) 32.sp else 24.sp, lineHeight = if (onBack == null) 38.sp else 28.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            SettingsSearchField(query, onQuery)
            Spacer(Modifier.height(10.dp))
        }
        return
    }
    Column(Modifier.fillMaxWidth().harborPage().padding(horizontal = 16.dp)) {
        if (onBack != null) {
            Row(
                Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack)
                    .heightIn(min = 44.dp).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = HarborColors.InkMuted, modifier = Modifier.size(26.dp))
                Text("Back", color = HarborColors.InkMuted, fontSize = 16.5.sp)
            }
        } else Spacer(Modifier.height(16.dp))
        Text(
            title,
            color = HarborColors.Ink,
            fontSize = 32.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.6).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 14.dp),
        )
        SettingsSearchField(query, onQuery)
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun SettingsSearchField(query: String, onQuery: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).glass(RoundedCornerShape(10.dp), HarborColors.Elevated).padding(start = 12.dp, end = if (query.isEmpty()) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Search settings", color = HarborColors.InkSubtle, fontSize = 16.5.sp)
            val typing = rememberTvTyping()
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                readOnly = !typing.active,
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 16.5.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                cursorBrush = SolidColor(HarborColors.Accent),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { typing.done() }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                modifier = Modifier.fillMaxWidth().then(typing.modifier),
            )
        }
        if (query.isNotEmpty()) {
            Box(Modifier.size(44.dp).clickable { onQuery("") }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Clear", tint = HarborColors.InkSubtle, modifier = Modifier.size(17.dp))
            }
        }
    }
}

/** A rail row on the settings home: outline icon, label, and a chevron for groups. */
@Composable
fun NavRow(
    icon: ImageVector,
    label: String,
    chevron: Boolean,
    selected: Boolean = false,
    expanded: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) = NavRow(androidx.compose.ui.graphics.vector.rememberVectorPainter(icon), label, chevron, selected, expanded, compact, onClick)

/** The same row with one of Harbor's settings icons (res/drawable/set_*). */
@Composable
fun NavRow(
    icon: androidx.compose.ui.graphics.painter.Painter,
    label: String,
    chevron: Boolean,
    selected: Boolean = false,
    expanded: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val ink = if (selected) HarborColors.Ink else HarborColors.InkMuted
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) HarborColors.Elevated else Color.Transparent).clickable(onClick = onClick)
            .heightIn(min = if (compact) 42.dp else 54.dp).padding(start = 14.dp, end = 10.dp, top = if (compact) 4.dp else 7.dp, bottom = if (compact) 4.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, color = ink, fontSize = 17.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.weight(1f))
        if (chevron) Icon(
            if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = HarborColors.InkSubtle,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A section under the open group in the tablet rail; tapping scrolls to it. */
@Composable
fun NavChildRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .heightIn(min = 44.dp).padding(start = 50.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HarborColors.InkSubtle, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
    }
}

/** Harbor's uppercase group label ("SETUP", "SUBTITLES"). */
@Composable
fun SettingsLabel(text: String, modifier: Modifier = Modifier) {
    if (LocalSettingsCards.current) {
        Text(
            text.uppercase(), color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.72.sp,
            modifier = Modifier.flowHeading(),
        )
        return
    }
    Text(
        text.uppercase(),
        color = HarborColors.InkSubtle,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.72.sp,
        modifier = modifier.padding(top = 6.dp, bottom = 4.dp),
    )
}

/** A Harbor panel section: a 20 sp title and a muted line under it ("Your Trakt account"). */
@Composable
fun SettingsSection(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    if (LocalSettingsCards.current) {
        SettingsFlow(Modifier.then(rememberFlowSlot(FlowKind.Block))) {
            HarborHeading(title, subtitle)
            content()
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.35).sp)
            subtitle?.let { Text(it, color = HarborColors.InkMuted, fontSize = 15.5.sp, lineHeight = 22.sp) }
        }
        content()
    }
}

/** Harbor's flat group of rows under a label; the space between groups is the only frame. */
@Composable
fun SettingsGroup(content: @Composable () -> Unit) {
    if (LocalSettingsCards.current) {
        SettingsFlow(Modifier.then(rememberFlowSlot(FlowKind.Block)), content)
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

/** The 1 px rule Harbor draws between rows. */
@Composable
fun RowRule() {
    val slot = rememberFlowSlot(FlowKind.Rule)
    Box(Modifier.then(slot).fillMaxWidth().height(1.dp).background(Hairline))
}

/** Title and description, as Harbor's row text (16.5 / 15.5 sp). */
@Composable
fun RowText(title: String, body: String?, modifier: Modifier = Modifier) {
    // Innermost, so a row's own weight wins over it.
    Column(modifier.then(rememberFlowSlot(FlowKind.Start)), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        NewTitle(title) { Text(title, color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp) }
        body?.let { Text(it, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp) }
    }
}

/** A tappable row with a chevron: Harbor's group landing rows. */
@Composable
fun LinkRow(title: String, body: String?, onClick: () -> Unit) {
    if (LocalSettingsCards.current) {
        CardRow(onClick) {
            RowText(title, body, Modifier.weight(1f).padding(end = 12.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
        return
    }
    Column {
        RowRule()
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).heightIn(min = 68.dp).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RowText(title, body, Modifier.weight(1f).padding(end = 12.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ToggleRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (LocalSettingsCards.current) {
        CardRow({ onChange(!checked) }) {
            RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
            Switch(checked = checked, onCheckedChange = onChange, colors = settingsSwitchColors())
        }
        return
    }
    Column {
        RowRule()
        Row(
            Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 64.dp).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RowText(title, body, Modifier.weight(1f).padding(end = 16.dp))
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = settingsSwitchColors(),
            )
        }
    }
}

/** Harbor's OptionScale: a segmented strip, the chosen option in ink. Wraps on narrow screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> OptionScale(options: List<Pair<T, String>>, isSelected: (T) -> Boolean, onPick: (T) -> Unit) {
    if (LocalSettingsCards.current) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                val on = isSelected(value)
                Box(
                    Modifier.heightIn(min = 40.dp).widthIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) HarborColors.Ink else HarborColors.Elevated).clickable { onPick(value) }.padding(horizontal = 15.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        return
    }
    FlowRow(
        Modifier.glass(RoundedCornerShape(10.dp), HarborColors.Elevated).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (value, label) ->
            val on = isSelected(value)
            Box(
                Modifier.heightIn(min = 40.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (on) HarborColors.Ink else Color.Transparent)
                    .clickable { onPick(value) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) HarborColors.Canvas else HarborColors.InkSubtle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private val ButtonShape = RoundedCornerShape(8.dp)

/** Harbor's ROW_ACTION_PRIMARY: ink on canvas. */
@Composable
fun HButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    HarborButton(onClick, modifier, enabled, HarborColors.Ink, HarborColors.Canvas, null, content)
}

/** Harbor's ROW_ACTION: elevated, soft edge, muted text. */
@Composable
fun HGhostButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    HarborButton(onClick, modifier, enabled, HarborColors.Elevated, HarborColors.InkMuted, Edge, content)
}

/** For what can't be undone. */
@Composable
fun HDangerButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    HarborButton(onClick, modifier, enabled, Color(0xFFDC2626), Color.White, null, content)
}

/** A quiet text action, as Harbor's "About Trakt ↗" links. */
@Composable
fun HLinkButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    HarborButton(onClick, modifier, enabled, Color.Transparent, HarborColors.InkMuted, null, content, padding = 4.dp)
}

@Composable
private fun HarborButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    background: Color,
    ink: Color,
    border: Color?,
    content: @Composable RowScope.() -> Unit,
    padding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    // Big Picture's focus: the button under the remote turns white with dark words, inside its own ring.
    val tv = app.harbor.android.perf.Perf.isTv
    val focused = tv && source.collectIsFocusedAsState().value
    val words = if (focused) HarborColors.Canvas else ink
    Row(
        modifier.alpha(if (enabled) 1f else 0.42f)
            .then(if (focused) Modifier.drawBehind {
                val gap = 2.dp.toPx()
                drawRoundRect(
                    HarborColors.Accent, androidx.compose.ui.geometry.Offset(-1.5f * gap, -1.5f * gap),
                    androidx.compose.ui.geometry.Size(size.width + 3 * gap, size.height + 3 * gap),
                    androidx.compose.ui.geometry.CornerRadius(8.dp.toPx() + 1.5f * gap), style = androidx.compose.ui.graphics.drawscope.Stroke(gap),
                )
            } else Modifier)
            .then(
                if (!focused && background == HarborColors.Elevated) Modifier.glass(ButtonShape, background, border ?: Color.Transparent)
                else Modifier.clip(ButtonShape).background(if (focused) HarborColors.Ink else background)
                    .then(if (border != null && !focused) Modifier.border(1.dp, border, ButtonShape) else Modifier),
            )
            .clickable(source, if (tv) null else androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClick = onClick)
            // Taller when a label needs two lines (large text, a long translation): a fixed height cut it.
            .heightIn(min = 44.dp).padding(horizontal = padding, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides words,
            androidx.compose.material3.LocalTextStyle provides TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = words, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        ) { content() }
    }
}

/** Harbor's text input: a filled 44 dp field, the label as a placeholder. */
@Composable
fun HTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    /** It sits in a field of the caller's own: under the glass theme a second pane showed inside it. */
    bare: Boolean = false,
) {
    val typing = rememberTvTyping()
    Box(
        modifier.heightIn(min = 46.dp).then(if (bare && app.harbor.android.ui.theme.HarborGlass.on) Modifier else Modifier.glass(RoundedCornerShape(10.dp), HarborColors.Elevated)).tvFieldRing(RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = if (minLines > 1) Alignment.TopStart else Alignment.CenterStart,
    ) {
        if (value.isEmpty() && label != null) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalTextStyle provides TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.InkSubtle, fontSize = 16.sp),
                androidx.compose.material3.LocalContentColor provides HarborColors.InkSubtle,
            ) { label() }
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            readOnly = !typing.active,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Start, textDirection = androidx.compose.ui.text.style.TextDirection.Content),
            cursorBrush = SolidColor(HarborColors.Accent),
            modifier = Modifier.fillMaxWidth().then(typing.modifier),
        )
    }
}

/** On TV, a ring around a text field while the remote is on it: until OK is pressed it has no cursor to show that. */
@Composable
internal fun Modifier.tvFieldRing(shape: androidx.compose.ui.graphics.Shape): Modifier {
    if (!app.harbor.android.perf.Perf.isTv) return this
    var on by remember { mutableStateOf(false) }
    return onFocusChanged { on = it.hasFocus }.border(2.dp, if (on) HarborColors.Ink else Color.Transparent, shape)
}

/** "3 of 3 connected", with Harbor's green dot. */
@Composable
fun StatusDot(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Success))
        Text(text, color = HarborColors.InkMuted, fontSize = 15.5.sp)
    }
}

val Success = Color(0xFF3FB950)


/**
 * A text field on TV: reaching it with the remote doesn't open the keyboard (it took every D-pad press
 * after that); Center starts typing, and Up/Down move on to the rows around it. Phones type at once,
 * and so does a field the viewer just asked for ([atOnce]).
 */
class TvTyping(val active: Boolean, val modifier: Modifier, val done: () -> Unit)

@Composable
fun rememberTvTyping(atOnce: Boolean = false): TvTyping {
    val tv = app.harbor.android.perf.Perf.isTv
    var typing by remember { mutableStateOf(!tv || atOnce) }
    var reached by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    if (!tv) return TvTyping(true, Modifier) {}
    val modifier = Modifier
        .onFocusChanged { if (it.isFocused) reached = true else if (reached) typing = false }
        .onPreviewKeyEvent { e ->
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter ->
                    if (!typing) { typing = true; keyboard?.show(); true } else false
                androidx.compose.ui.input.key.Key.DirectionDown -> { typing = false; keyboard?.hide(); focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                androidx.compose.ui.input.key.Key.DirectionUp -> { typing = false; keyboard?.hide(); focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Up) }
                else -> false
            }
        }
    return TvTyping(typing, modifier) { typing = false; keyboard?.hide() }
}
