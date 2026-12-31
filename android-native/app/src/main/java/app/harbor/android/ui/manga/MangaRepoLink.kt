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
    /** The same from a CloudStream repository's link. */
    val plugins = MutableStateFlow<String?>(null)
}

/** Asks before adding a repository a web page sent: a link alone never adds one. */
@Composable
fun MangaRepoLinkPrompt() {
    val manga by MangaRepoLink.pending.collectAsState()
    val plugins by MangaRepoLink.plugins.collectAsState()
    val link = manga ?: plugins ?: return
    val forManga = manga != null
    val close = { if (forManga) MangaRepoLink.pending.value = null else MangaRepoLink.plugins.value = null }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(link) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        containerColor = HarborColors.Surface,
        title = { Text("Add extension repository?", color = HarborColors.Ink) },
        text = {
            Text(
                app.harbor.android.i18n.I18n.tr(
                    if (forManga) "Harbor will list the manga extensions from this repository. Only add repositories you trust."
                    else "Harbor will list the plugins from this repository. Only add repositories you trust.",
                ) + "\n\n$link",
                color = HarborColors.InkMuted,
            )
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    if (!forManga) {
                        val failed = app.harbor.android.data.plugins.Plugins.addRepos(link)
                        app.harbor.android.i18n.I18n.toast(context, if (failed.isEmpty()) "Repository added. Install its plugins in Settings › Addons & sources." else "Couldn't add the repository", Toast.LENGTH_LONG).show()
                    } else TachiyomiRepoManager.addRepo(link)
                        .onSuccess { app.harbor.android.i18n.I18n.toast(context, app.harbor.android.i18n.I18n.with("Added {name}. Install its extensions in Settings › Addons & sources.", it.name), Toast.LENGTH_LONG).show() }
                        .onFailure { app.harbor.android.i18n.I18n.toast(context, it.message ?: "Couldn't add the repository", Toast.LENGTH_LONG).show() }
                    close()
                }
            }) { Text(if (busy) "Adding…" else "Add", color = HarborColors.Accent) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = close) { Text("Cancel", color = HarborColors.InkMuted) }
        },
    )
}
