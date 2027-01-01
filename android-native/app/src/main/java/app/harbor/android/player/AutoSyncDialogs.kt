package app.harbor.android.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import app.harbor.android.ui.theme.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.harbor.android.data.Moonshine
import app.harbor.android.data.MoonshineModels
import app.harbor.android.data.WhisperModel
import app.harbor.android.i18n.Text
import java.util.Locale

@Composable
internal fun AutoSyncDialogs(state: PlayerState, actions: PlayerActions) {
    state.autoSyncOffer?.let { offer ->
        AlertDialog(onDismissRequest = actions::dismissAutoSync,
            title = { Text(if (offer.applied) "Subtitle timing corrected" else "Timing correction found") },
            text = { Scrolls { Text("Suggested from ${offer.result.method}. " + (if (kotlin.math.abs(offer.result.offsetMs) < 10) "" else "Offset: ${String.format(Locale.US, "%+.2f s", offer.result.offsetMs / 1000.0)}. ") +
                if (kotlin.math.abs(offer.result.timeScale - 1.0) > 0.0001) "A frame-rate correction is included." else "") } },
            confirmButton = { TextButton(onClick = { if (offer.applied) actions.dismissAutoSync() else actions.applyAutoSync() }) { Text(if (offer.applied) "Done" else "Apply correction") } },
            dismissButton = { TextButton(onClick = { if (offer.applied) actions.undoAutoSync() else actions.dismissAutoSync() }) { Text(if (offer.applied) "Undo" else "Keep current timing") } })
    }
    state.autoSyncError?.let error@{ message ->
        // A Moonshine language without its model (PC's prompt): download just that language here.
        Moonshine.missingModelLanguage(message)?.let { language ->
            val context = LocalContext.current
            val models by MoonshineModels.state.collectAsState()
            val installed = language in models.installed
            val downloading = models.downloading == language
            val checking = language in models.checking
            val name = Moonshine.name(language)
            AlertDialog(onDismissRequest = actions::dismissAutoSync,
                title = { Text(if (installed) "Speech model ready" else "Download the $name Moonshine model?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(when {
                            installed -> "The $name Moonshine model is installed. Sync now to match the subtitle to the speech."
                            checking -> "Verifying the installed $name Moonshine model…"
                            models.downloading != null && !downloading -> "Another language model is downloading."
                            downloading -> "Downloading the $name Moonshine model…" + (if (models.files > 0) " File ${models.file} of ${models.files}." else "")
                            else -> "Moonshine can match the subtitle to spoken $name. Download the model once to use it offline."
                        })
                        if (downloading || checking) {
                            val total = models.total.takeIf { downloading && it > 0 }
                            if (total == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            else LinearProgressIndicator(progress = { (models.received.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        }
                        models.error?.takeIf { it.first == language && !downloading && !installed }?.let { Text(it.second) }
                    }
                },
                confirmButton = {
                    TextButton(enabled = !checking && (models.downloading == null || downloading || installed), onClick = {
                        when {
                            installed -> { actions.dismissAutoSync(); actions.startAutoSync() }
                            downloading -> MoonshineModels.cancelDownload()
                            else -> MoonshineModels.download(context, language)
                        }
                    }) { Text(when {
                        installed -> "Sync now"
                        downloading -> "Cancel download"
                        checking -> "Verifying model…"
                        models.error?.first == language -> "Retry download"
                        else -> "Download model"
                    }) }
                },
                dismissButton = { TextButton(onClick = actions::dismissAutoSync) { Text("Close") } })
            // Out of the whole error branch: the generic dialog mustn't open over this one.
            return@error
        }
        val model by WhisperModel.state.collectAsState()
        // Speech recognition needs the model: download it right here instead of a trip to Settings.
        val offerModel = message.contains("Whisper Tiny")
        if (offerModel) {
            val context = LocalContext.current
            AlertDialog(onDismissRequest = actions::dismissAutoSync,
                title = { Text(if (model.installed) "Speech model ready" else "Download the speech model?") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(when {
                            model.installed -> "Whisper Tiny is installed. Sync now to match the subtitle to the speech."
                            model.downloading -> "Downloading Whisper Tiny… ${WhisperModel.size(model.received)} of ${WhisperModel.size()}"
                            else -> "Whisper Tiny (${WhisperModel.size()}) recognizes speech on this device. Download it once to use it offline."
                        })
                        if (model.downloading) LinearProgressIndicator(progress = { (model.received.toFloat() / WhisperModel.BYTES).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        model.error?.takeIf { !model.downloading && !model.installed }?.let { Text(it) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        when {
                            model.installed -> { actions.dismissAutoSync(); actions.startAutoSync() }
                            model.downloading -> WhisperModel.cancelDownload()
                            else -> WhisperModel.download(context)
                        }
                    }) { Text(when {
                        model.installed -> "Sync now"
                        model.downloading -> "Cancel download"
                        model.error != null -> "Retry download"
                        else -> "Download model"
                    }) }
                },
                dismissButton = { TextButton(onClick = actions::dismissAutoSync) { Text("Close") } })
            return@error
        }
        AlertDialog(onDismissRequest = actions::dismissAutoSync, title = { Text("Couldn't auto-sync") },
            text = { Scrolls { Text(message) } },
            confirmButton = { TextButton(onClick = { actions.dismissAutoSync(); actions.startAutoSync() }) { Text("Try again") } },
            dismissButton = { TextButton(onClick = actions::dismissAutoSync) { Text("Close") } })
    }
}

/** A dialog's message, scrolling when it doesn't fit (large system text, a phone in landscape). */
@Composable
private fun Scrolls(content: @Composable () -> Unit) = Column(Modifier.verticalScroll(rememberScrollState())) { content() }
