package app.harbor.android.ui.profile

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.ui.HarborColors

/** Keyboard/remote focus can visit a field without activating its editor. */
@Composable
internal fun ProfileTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null, singleLine: Boolean = false, minLines: Int = 1,
    enabled: Boolean = true, isError: Boolean = false, supportingText: (@Composable () -> Unit)? = null,
    compact: Boolean = false, placeholder: String = "",
    selection: TextRange? = null, onSelectionChange: ((TextRange) -> Unit)? = null, monospace: Boolean = false,
) {
    var editing by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(interactions, enabled) {
        interactions.interactions.collect { if (it is PressInteraction.Release && enabled) editing = true }
    }
    LaunchedEffect(editing, enabled) { if (editing && enabled) keyboard?.show() }
    val fieldModifier = modifier.onFocusChanged { if (!it.isFocused) editing = false }.onPreviewKeyEvent { event ->
            if (!enabled || editing) false
            else if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.DirectionCenter) {
                if (event.type == KeyEventType.KeyUp) editing = true
                true
            } else {
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionLeft -> FocusDirection.Left; Key.DirectionRight -> FocusDirection.Right; else -> null
                }
                if (direction != null) {
                    if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
                    true
                } else false
            }
        }
    var fieldValue by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = fieldValue.copy(text = value, selection = (selection ?: fieldValue.selection).let {
        TextRange(it.start.coerceIn(0, value.length), it.end.coerceIn(0, value.length))
    })
    // PC: profile-settings.tsx inputCls. Existing consumers keep their original field style.
    if (compact) BasicTextField(value = shown, onValueChange = {
        fieldValue = it
        onSelectionChange?.invoke(it.selection)
        if (it.text != value) onValueChange(it.text)
    }, enabled = enabled,
        readOnly = !editing, singleLine = singleLine, minLines = minLines, interactionSource = interactions,
        textStyle = TextStyle(color = HarborColors.Ink, fontSize = if (monospace) 13.sp else 14.sp,
            fontFamily = if (monospace) FontFamily.Monospace else androidx.compose.material3.LocalTextStyle.current.fontFamily),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(HarborColors.Accent),
        modifier = fieldModifier.heightIn(min = 44.dp).background(HarborColors.Elevated, RoundedCornerShape(6.dp))
            .border(1.dp, if (isError) androidx.compose.ui.graphics.Color(0xFFEF6666) else if (editing) HarborColors.InkSubtle else HarborColors.EdgeSoft, RoundedCornerShape(6.dp)),
        decorationBox = { inner -> Box(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            if (value.isEmpty()) androidx.compose.material3.Text(placeholder, color = HarborColors.InkSubtle, fontSize = 14.sp)
            inner()
        } })
    else OutlinedTextField(value = value, onValueChange = onValueChange, enabled = enabled, readOnly = !editing,
        label = label, singleLine = singleLine, minLines = minLines, isError = isError, supportingText = supportingText,
        interactionSource = interactions, modifier = fieldModifier)
}
