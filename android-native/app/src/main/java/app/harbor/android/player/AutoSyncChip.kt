package app.harbor.android.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Moonshine
import app.harbor.android.data.MoonshineModels
import app.harbor.android.data.WhisperModel
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.Success
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

private val Failed = Color(0xFFE5484D)
private val Corner = RoundedCornerShape(10.dp)

/** What auto sync did to the timing: "+1.2s", with the drift when it stretches the subtitle too. */
internal fun correctionText(offsetMs: Long, scale: Double): String {
    val shift = if (abs(offsetMs) < 50) "" else String.format(Locale.US, "%+.1fs", offsetMs / 1000.0)
    if (abs(scale - 1.0) < 0.0001) return shift
    return shift.ifEmpty { "0s" } + String.format(Locale.US, " · %+.3f%% drift", (scale - 1.0) * 100)
}

/**
 * Auto sync on phones and tablets, as the official app's autosync-popover: a small pill under the top bar while
 * it listens (a tap stops it), which then opens a panel with what it found. A TV keeps [AutoSyncDialogs].
 */
@Composable
internal fun AutoSyncChip(state: PlayerState, actions: PlayerActions) {
    val busy = state.autoSync
    val offer = state.autoSyncOffer
    val error = state.autoSyncError
    if (busy == null && offer == null && error == null) return
    // A new result opens its panel; a thumb is for that result alone.
    var open by remember(offer?.applied, error) { mutableStateOf(true) }
    var thumb by remember(offer?.applied, error) { mutableStateOf<Boolean?>(null) }
    val panel = busy == null
    // A correction that's in says so for a moment, longer when you're asked; the rest wait for you.
    LaunchedEffect(panel, offer?.applied, thumb) {
        if (!panel || offer?.applied != true || thumb == false) return@LaunchedEffect
        delay(if (thumb == true) 1_600 else 6_000)
        actions.dismissAutoSync()
    }
    BackHandler(enabled = panel && open) { actions.dismissAutoSync() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Held upright the title comes first, and tools you moved up have a row of their own under it.
        val top = if (maxWidth < 600.dp && state.controlsVisible) (if (ToolLayout.topRow(state.settings)) 200.dp else 144.dp) else 68.dp
        val room = (maxHeight - top - 60.dp).coerceAtLeast(120.dp)
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = top, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.shadow(12.dp, CircleShape).clip(CircleShape).background(PlayerMenuColors.Elevated).border(1.dp, PlayerMenuColors.Edge, CircleShape)
                    .clickable(onClickLabel = if (panel) null else I18n.tr("Cancel sync")) { if (panel) open = !open else actions.cancelAutoSync() }
                    .heightIn(min = 36.dp).padding(start = 12.dp, end = if (panel) 10.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    !panel -> CircularProgressIndicator(Modifier.size(15.dp), color = PlayerMenuColors.InkMuted, strokeWidth = 1.8.dp)
                    offer?.applied == true -> Box(Modifier.size(24.dp).clip(CircleShape).background(Success.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Check, null, tint = Success, modifier = Modifier.size(14.dp))
                    }
                    else -> Box(Modifier.size(6.dp).clip(CircleShape).background(if (offer != null) HarborColors.Accent else Failed))
                }
                Text(
                    busy ?: when {
                        offer == null -> "Couldn't auto-sync"
                        offer.applied -> "Subtitle timing corrected"
                        else -> "Timing correction found"
                    },
                    color = PlayerMenuColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (panel) Icon(painterResource(R.drawable.player_chevron), null, tint = PlayerMenuColors.InkSubtle, modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f))
            }
            if (panel && open) Box(
                Modifier.widthIn(max = 360.dp).fillMaxWidth().heightIn(max = room).shadow(16.dp, Corner).clip(Corner).background(PlayerMenuColors.Elevated)
                    .border(1.dp, PlayerMenuColors.Edge, Corner).clickable(interactionSource = null, indication = null) {},
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (offer != null) Found(offer, thumb, state, actions) { thumb = it } else if (error != null) Problem(error, state, actions)
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp).clip(RoundedCornerShape(8.dp)).clickable { actions.dismissAutoSync() },
                    contentAlignment = Alignment.Center,
                ) { Icon(painterResource(R.drawable.player_close), "Dismiss", tint = PlayerMenuColors.InkSubtle, modifier = Modifier.size(14.dp)) }
            }
        }
    }
}

@Composable
private fun Found(offer: AutoSyncOffer, thumb: Boolean?, state: PlayerState, actions: PlayerActions, onThumb: (Boolean) -> Unit) {
    val correction = correctionText(offer.result.offsetMs, offer.result.timeScale)
    when {
        offer.applied && thumb == true -> Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Check, null, tint = Success, modifier = Modifier.size(14.dp))
            Said("Thanks")
        }
        offer.applied && thumb == false -> {
            Text("Not right?", color = PlayerMenuColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Buttons {
                Button("Undo", strong = true) { actions.undoAutoSync() }
                Button("Live sync") { actions.undoAutoSync(); actions.startLiveSync() }
                // The bar moves what's there now, so the correction stays under it.
                Button("Manual offset") { actions.dismissAutoSync(); state.syncBarOpen = true }
            }
        }
        offer.applied -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) { Timing("Adjusted timing by", correction) }
            Thumb(rememberVectorPainter(Icons.Outlined.ThumbUp), "Looks right") { onThumb(true) }
            Thumb(rememberVectorPainter(Icons.Outlined.ThumbDown), "Still off") { onThumb(false) }
        }
        else -> {
            Timing("Best guess", correction)
            Buttons {
                Button("Apply correction", strong = true, icon = painterResource(R.drawable.player_auto_sync)) { actions.applyAutoSync() }
                Button("Keep current timing") { actions.dismissAutoSync() }
                Button("Manual offset") { actions.dismissAutoSync(); state.syncBarOpen = true }
            }
        }
    }
}

@Composable
private fun Problem(message: String, state: PlayerState, actions: PlayerActions) {
    val context = LocalContext.current
    val sync = { actions.dismissAutoSync(); actions.startAutoSync() }
    val language = Moonshine.missingModelLanguage(message)
    if (language != null) {
        val models by MoonshineModels.state.collectAsState()
        val name = Moonshine.name(language)
        val installed = language in models.installed
        val downloading = models.downloading == language
        val checking = language in models.checking
        SpeechModel(
            title = if (installed) "Speech model ready" else "Download the $name Moonshine model?",
            text = when {
                installed -> "The $name Moonshine model is installed. Sync now to match the subtitle to the speech."
                checking -> "Verifying the installed $name Moonshine model…"
                models.downloading != null && !downloading -> "Another language model is downloading."
                downloading -> "Downloading the $name Moonshine model…" + (if (models.files > 0) " File ${models.file} of ${models.files}." else "")
                else -> "Moonshine can match the subtitle to spoken $name. Download the model once to use it offline."
            },
            progress = when {
                checking -> -1f
                downloading -> if (models.total > 0) models.received.toFloat() / models.total else -1f
                else -> null
            },
            error = models.error?.takeIf { it.first == language && !downloading && !installed }?.second,
            action = when {
                installed -> "Sync now"
                downloading -> "Cancel download"
                checking -> "Verifying model…"
                models.error?.first == language -> "Retry download"
                else -> "Download model"
            },
            enabled = !checking && (models.downloading == null || downloading || installed),
            onAction = { if (installed) sync() else if (downloading) MoonshineModels.cancelDownload() else MoonshineModels.download(context, language) },
            state, actions,
        )
        return
    }
    // Speech recognition needs the model: download it right here instead of a trip to Settings.
    if (message.contains("Whisper Tiny")) {
        val model by WhisperModel.state.collectAsState()
        SpeechModel(
            title = if (model.installed) "Speech model ready" else "Download the speech model?",
            text = when {
                model.installed -> "Whisper Tiny is installed. Sync now to match the subtitle to the speech."
                model.downloading -> "Downloading Whisper Tiny… ${WhisperModel.size(model.received)} of ${WhisperModel.size()}"
                else -> "Whisper Tiny (${WhisperModel.size()}) recognizes speech on this device. Download it once to use it offline."
            },
            progress = if (model.downloading) model.received.toFloat() / WhisperModel.BYTES else null,
            error = model.error?.takeIf { !model.downloading && !model.installed },
            action = when {
                model.installed -> "Sync now"
                model.downloading -> "Cancel download"
                model.error != null -> "Retry download"
                else -> "Download model"
            },
            enabled = true,
            onAction = { if (model.installed) sync() else if (model.downloading) WhisperModel.cancelDownload() else WhisperModel.download(context) },
            state, actions,
        )
        return
    }
    Said(message)
    Buttons {
        Button("Try again", strong = true, icon = painterResource(R.drawable.player_auto_sync), onClick = sync)
        ByHand(state, actions)
    }
}

/** [progress] below 0: under way, how far isn't known. */
@Composable
private fun SpeechModel(
    title: String, text: String, progress: Float?, error: String?, action: String, enabled: Boolean, onAction: () -> Unit,
    state: PlayerState, actions: PlayerActions,
) {
    Text(title, color = PlayerMenuColors.Ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    Said(text)
    if (progress != null) {
        val line = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
        if (progress < 0) LinearProgressIndicator(line, color = HarborColors.Accent, trackColor = PlayerMenuColors.Raised)
        else LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, line, color = HarborColors.Accent, trackColor = PlayerMenuColors.Raised)
    }
    error?.let { Text(it, color = Failed, fontSize = 12.sp, lineHeight = 16.sp) }
    Buttons {
        Button(action, strong = true, enabled = enabled, onClick = onAction)
        ByHand(state, actions)
    }
}

@Composable
private fun ByHand(state: PlayerState, actions: PlayerActions) {
    Button("Live sync") { actions.dismissAutoSync(); actions.startLiveSync() }
    Button("Manual offset") { actions.dismissAutoSync(); state.syncBarOpen = true }
}

@Composable
private fun Said(text: String) = Text(text, color = PlayerMenuColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)

@Composable
private fun Timing(label: String, correction: String) {
    if (correction.isEmpty()) return Said("Timing looks aligned")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Said(label)
        androidx.compose.material3.Text("\u2066$correction\u2069", color = PlayerMenuColors.Ink, fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

@Composable
private fun Button(label: String, strong: Boolean = false, icon: Painter? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (strong) PlayerMenuColors.Canvas else PlayerMenuColors.InkMuted
    Row(
        Modifier.clip(Corner).background((if (strong) HarborColors.Accent else PlayerMenuColors.Raised).copy(alpha = if (enabled) 1f else 0.6f))
            .clickable(enabled = enabled, onClick = onClick).heightIn(min = 36.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(14.dp)) }
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun Thumb(icon: Painter, label: String, onClick: () -> Unit) =
    Box(Modifier.size(36.dp).clip(Corner).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = PlayerMenuColors.InkMuted, modifier = Modifier.size(16.dp))
    }
