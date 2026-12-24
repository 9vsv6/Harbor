package app.harbor.android.ui.manga

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import app.harbor.android.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.harbor.android.data.manga.tachiyomi.TachiyomiRepoManager
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** A repository link from an "Add to Mihon" button, waiting for you to say yes. */
object MangaRepoLink {
    val pending = MutableStateFlow<String?>(null)
}

/** Asks before adding a repository a web page sent: a link alone never adds one. */
@Composable
fun MangaRepoLinkPrompt() {
    val url by MangaRepoLink.pending.collectAsState()
    val link = url ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(link) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) MangaRepoLink.pending.value = null },
        containerColor = HarborColors.Surface,
        title = { Text("Add extension repository?", color = HarborColors.Ink) },
        text = {
            Text(
                app.harbor.android.i18n.I18n.tr("Harbor will list the manga extensions from this repository. Only add repositories you trust.") + "\n\n$link",
                color = HarborColors.InkMuted,
            )
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    TachiyomiRepoManager.addRepo(link)
                        .onSuccess { app.harbor.android.i18n.I18n.toast(context, "Added ${it.name}. Install its extensions in Manga › Manage sources.", Toast.LENGTH_LONG).show() }
                        .onFailure { app.harbor.android.i18n.I18n.toast(context, it.message ?: "Couldn't add the repository", Toast.LENGTH_LONG).show() }
                    MangaRepoLink.pending.value = null
                }
            }) { Text(if (busy) "Adding…" else "Add", color = HarborColors.Accent) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { MangaRepoLink.pending.value = null }) { Text("Cancel", color = HarborColors.InkMuted) }
        },
    )
}
