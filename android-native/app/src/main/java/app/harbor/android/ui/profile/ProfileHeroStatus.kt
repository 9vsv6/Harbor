package app.harbor.android.ui.profile

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import app.harbor.android.i18n.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.harbor.android.data.HarborProfile
import app.harbor.android.data.ProfileAccount
import app.harbor.android.data.profileResult
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.launch

/** PC profile/status-bubble.tsx: the editor opens only after activating the bubble. */
@Composable
internal fun HeroStatusBubble(p: HarborProfile.Summary, actor: ProfileAccount, onPatch: (HarborProfile.Summary) -> Unit) {
    var editing by remember(p.handle, actor) { mutableStateOf(false) }
    var value by remember(p.handle, p.slogan) { mutableStateOf(p.slogan) }
    var busy by remember(p.handle, actor) { mutableStateOf(false) }
    var error by remember(p.handle, actor) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The phone profile uses 90% PC dimensions; keep the bubble inside its right gutter.
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val width = minOf(240f, screenWidth / (if (screenWidth >= 840) 1f else 0.9f) - 48f - 124f).coerceAtLeast(120f).dp
    val density = LocalDensity.current
    val position = remember(density) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
            with(density) { IntOffset(anchorBounds.left + 124.dp.roundToPx(), anchorBounds.top + 24.8.dp.roundToPx() - popupContentSize.height) }
    } }
    fun commit(next: String) {
        if (busy) return
        busy = true; error = false
        scope.launch {
            profileResult { actor.write { HarborProfile.saveSlogan(next.trim(), it) } }
                .onSuccess { onPatch(it); editing = false; keyboard?.hide() }
                .onFailure { error = true }
            busy = false
        }
    }
    BackHandler(enabled = editing) { editing = false; keyboard?.hide() }
    val bubble: @Composable () -> Unit = {
    Box(Modifier.widthIn(max = width)) {
        Box(Modifier.align(Alignment.BottomStart).offset(x = 8.dp, y = 4.dp).size(10.dp)
            .background(HarborColors.Elevated, CircleShape).border(1.dp, HarborColors.EdgeSoft, CircleShape))
        Box(Modifier.align(Alignment.BottomStart).offset(x = 2.dp, y = 10.dp).size(6.dp)
            .background(HarborColors.Elevated, CircleShape).border(1.dp, HarborColors.EdgeSoft, CircleShape))
        Column(Modifier.then(if (editing) Modifier.width(width).glassWindow(RoundedCornerShape(16.dp), HarborColors.Elevated, HarborColors.EdgeSoft) else Modifier.glass(RoundedCornerShape(16.dp), HarborColors.Elevated, HarborColors.EdgeSoft))
            .then(if (p.isOwner && !editing) Modifier.clickable { editing = true; error = false } else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (editing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicTextField(value, { value = it.take(100) }, enabled = !busy, singleLine = true,
                        textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 13.sp),
                        cursorBrush = SolidColor(HarborColors.Ink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commit(value) }),
                        modifier = Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent {
                            when {
                                it.key == Key.Escape && it.type == KeyEventType.KeyUp -> { editing = false; true }
                                (it.key == Key.Enter || it.key == Key.NumPadEnter) && it.type == KeyEventType.KeyUp -> { commit(value); true }
                                else -> false
                            }
                        }, decorationBox = { inner ->
                            if (value.isEmpty()) Text("What's on your mind?", color = HarborColors.InkSubtle, fontSize = 13.sp, maxLines = 1)
                            inner()
                        })
                    IconButton(onClick = { commit(value) }, enabled = !busy, modifier = Modifier.size(24.dp)) {
                        if (busy) HeroSpinner(ProfileGreen, 13.dp)
                        else Icon(Icons.Outlined.Check, "Save status", tint = ProfileGreen, modifier = Modifier.size(14.dp))
                    }
                    if (value.isNotBlank()) IconButton(onClick = { value = ""; commit("") }, enabled = !busy, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Close, "Clear status", tint = HarborColors.InkSubtle, modifier = Modifier.size(14.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (error) "Try again" else "Enter to save", color = if (error) ProfileDanger else HarborColors.InkSubtle, fontSize = 10.5.sp)
                    Text("${value.length}/100", color = HarborColors.InkSubtle, fontSize = 10.5.sp)
                }
            } else if (p.slogan.isBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (p.isOwner) Icon(Icons.Outlined.Add, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(13.dp))
                    Text(if (p.isOwner) "Add status" else "No status", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 17.875.sp)
                }
            } else {
                val text = buildAnnotatedString {
                    append(p.slogan)
                    if (!p.isOwner) Regex("https?://[^\\s]+|www\\.[^\\s]+", RegexOption.IGNORE_CASE).findAll(p.slogan).forEach { match ->
                        val raw = match.value.trimEnd('.', ',', '!', '?', ')', ']', '}', '"', '\'')
                        val url = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
                        addLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = HarborColors.Accent, textDecoration = TextDecoration.Underline))), match.range.first, match.range.last + 1)
                    }
                }
                Text(text, color = HarborColors.Ink, fontSize = 13.sp, lineHeight = 17.875.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    }
    // The bubble scrolls with the page and goes under its header; only writing in it needs a window
    // of its own, which a tap outside closes.
    if (editing) Popup(popupPositionProvider = position, onDismissRequest = { editing = false },
        properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
        bubble()
    } else Box(Modifier.layout { measurable, constraints ->
        // Beside the avatar without taking part in its size.
        val placed = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = width.roundToPx()))
        layout(0, 0) { placed.placeRelative(124.dp.roundToPx(), 24.8.dp.roundToPx() - placed.height) }
    }) { bubble() }
}
