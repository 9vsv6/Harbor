package app.harbor.android.ui

import app.harbor.android.ui.theme.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.harbor.android.data.AdultContent
import app.harbor.android.data.AppSettings
import app.harbor.android.i18n.Text

internal fun AppSettings.withAdultContent(show: Boolean) =
    copy(policyGroup = policyGroup.copy(adultContent = if (show) AdultContent.SHOW else AdultContent.HIDE))

/** PC's "Hide adult content" (library-tab.tsx): turning it off asks for your age first. */
@Composable
internal fun AdultContentRow(settings: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    ToggleRow("Hide adult content", "Hides adult content and prevents adult addons and plugins from running.", settings.adultContent == AdultContent.HIDE) { hide ->
        if (hide) set { it.withAdultContent(false) } else asking = true
    }
    if (asking) AgeDialog(onDismiss = { asking = false }) { asking = false; set { it.withAdultContent(true) } }
}

@Composable
internal fun AgeDialog(onDismiss: () -> Unit, onPass: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, containerColor = HarborColors.Raised,
    title = { Text("Show adult content?", color = HarborColors.Ink) },
    text = { Text("Only continue if you are 18 or older. Adult addons, plugins and manga sources can then be listed and used.", color = HarborColors.InkMuted) },
    confirmButton = { HButton(onClick = onPass) { Text("I am 18 or older") } },
    dismissButton = { HGhostButton(onClick = onDismiss) { Text("Cancel") } },
)
