package app.harbor.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import app.harbor.android.ui.theme.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import kotlinx.coroutines.delay

internal fun requiresListRemovalQuestion(provider: String): Boolean =
    provider == "AniList" || provider == "MyAnimeList"

internal fun listRemovalTitle(service: String): String =
    I18n.with("Remove from {name}?", service)

internal fun listRemovalBody(service: String): String =
    I18n.with("{name} keeps your progress, score and notes in the list entry. Removing it deletes them too.", service)

/** Ensures a double tap on "Remove" only triggers the removal once. */
internal class ListRemovalConfirmGuard {
    var confirmed: Boolean = false
        private set

    fun confirm(action: () -> Unit): Boolean {
        if (confirmed) return false
        confirmed = true
        action()
        return true
    }
}

/** Confirms before deleting an AniList or MyAnimeList entry, which also deletes progress, score and notes. */
@Composable
internal fun ListRemovalQuestion(
    service: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val guard = remember { ListRemovalConfirmGuard() }
    var confirmed by remember { mutableStateOf(false) }
    val cancelFocus = remember { FocusRequester() }
    val cancelSource = remember { MutableInteractionSource() }
    val removeSource = remember { MutableInteractionSource() }
    val cancelFocused by cancelSource.collectIsFocusedAsState()
    val removeFocused by removeSource.collectIsFocusedAsState()
    val showFocusRing = Perf.isTv || LocalInputModeManager.current.inputMode == InputMode.Keyboard

    AlertDialog(
        onDismissRequest = { if (!guard.confirmed) onDismiss() },
        containerColor = HarborColors.Surface,
        title = { Text(listRemovalTitle(service), color = HarborColors.Ink) },
        text = { Text(listRemovalBody(service), color = HarborColors.InkMuted) },
        confirmButton = {
            val focused = removeFocused && showFocusRing
            TextButton(
                onClick = { if (guard.confirm(onConfirm)) confirmed = true },
                enabled = !confirmed,
                interactionSource = removeSource,
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (focused) HarborColors.Ink.copy(alpha = 0.16f) else Color.Transparent,
                ),
                border = if (focused) BorderStroke(2.dp, HarborColors.Ink) else null,
            ) {
                Text("Remove", color = HeroActionDanger)
            }
        },
        dismissButton = {
            val focused = cancelFocused && showFocusRing
            TextButton(
                onClick = { if (!guard.confirmed) onDismiss() },
                modifier = Modifier.focusRequester(cancelFocus),
                interactionSource = cancelSource,
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (focused) HarborColors.Ink.copy(alpha = 0.16f) else Color.Transparent,
                ),
                border = if (focused) BorderStroke(2.dp, HarborColors.Ink) else null,
            ) {
                Text("Cancel", color = HarborColors.Ink)
            }
        },
    )

    // The dialog composes in its own window a frame later: ask until Cancel can take focus.
    if (showFocusRing) LaunchedEffect(Unit) {
        repeat(15) {
            delay(40)
            if (runCatching { cancelFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
}
