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

/** Keyboard/remote focus can visit a field without activating its editor. */
@Composable
internal fun ProfileTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null, singleLine: Boolean = false, minLines: Int = 1,
    enabled: Boolean = true, isError: Boolean = false, supportingText: (@Composable () -> Unit)? = null,
) {
    var editing by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(interactions, enabled) {
        interactions.interactions.collect { if (it is PressInteraction.Release && enabled) editing = true }
    }
    LaunchedEffect(editing, enabled) { if (editing && enabled) keyboard?.show() }
    OutlinedTextField(value = value, onValueChange = onValueChange, enabled = enabled, readOnly = !editing,
        label = label, singleLine = singleLine, minLines = minLines, isError = isError, supportingText = supportingText,
        interactionSource = interactions, modifier = modifier.onFocusChanged { if (!it.isFocused) editing = false }.onPreviewKeyEvent { event ->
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
        })
}
