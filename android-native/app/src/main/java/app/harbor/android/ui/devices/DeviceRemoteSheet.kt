package app.harbor.android.ui.devices

import app.harbor.android.ui.theme.harborPage
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.data.devices.RemoteNow
import app.harbor.android.data.devices.RemoteSession
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.LocalBarInset
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

internal val RemoteDanger = Color(0xFFF87171)

internal enum class LeaveAction { Back, Home }

internal sealed interface RemoteSheet {
    data object SpeedSleep : RemoteSheet
    data object PlayOn : RemoteSheet
    data class Leave(val action: LeaveAction) : RemoteSheet
}

internal fun sendNav(key: String) {
    RemoteSession.send("nav") { put("key", key) }
}

internal fun seekBy(now: RemoteNow, deltaSec: Double) {
    val raw = (now.positionSec + deltaSec).coerceAtLeast(0.0)
    val next = if (now.durationSec > 0.0) raw.coerceAtMost(now.durationSec) else raw
    RemoteSession.send("seek") { put("positionSec", next) }
}

internal fun stepVolume(now: RemoteNow, delta: Double) {
    val base = if (now.muted && delta > 0.0) 0.0 else now.volume
    val next = (base + delta).coerceIn(0.0, 1.0)
    RemoteSession.send("setVolume") { put("volume", next) }
    if (next > 0.0 && now.muted) {
        RemoteSession.send("setMuted") { put("muted", false) }
    }
}

/** A paired device's remote over the whole app, or its small pill while it's minimised (views/mobile/paired-remote.tsx). */
@Composable
fun DeviceRemoteHost() {
    val state = RemoteSession.state.collectAsState().value ?: return
    val pillStatus = if (state.failed) "Connection failed" else if (!state.connected) "Connecting…" else null
    if (!state.visible) {
        // Its settings fill the screen: the pill would cover their switches.
        if (deviceSettingsOpen) return
        MinimisedRemotePill(state.name, pillStatus)
        return
    }

    val touchpad by RemoteSession.touchpad.collectAsState()
    var sheet by remember { mutableStateOf<RemoteSheet?>(null) }
    var servicesOpen by remember { mutableStateOf(false) }
    var keyboardOpen by remember { mutableStateOf(false) }
    var seenTypingWhileOpen by remember { mutableStateOf(false) }
    var dismissedTyping by remember { mutableStateOf(false) }
    var sleepMinutes by remember(state.id) { mutableIntStateOf(0) }

    val typingActive = state.now.typing != null
    LaunchedEffect(touchpad, typingActive, state.connected) {
        if (!state.connected) return@LaunchedEffect
        if (typingActive) {
            if (keyboardOpen) {
                seenTypingWhileOpen = true
            } else if (touchpad && !dismissedTyping) {
                keyboardOpen = true
                seenTypingWhileOpen = true
            }
        } else {
            dismissedTyping = false
            if (keyboardOpen && seenTypingWhileOpen) {
                keyboardOpen = false
                seenTypingWhileOpen = false
            }
        }
    }

    val openKeyboard: () -> Unit = {
        if (state.connected) {
            if (state.now.typing == null) {
                RemoteSession.send("openSearch")
                seenTypingWhileOpen = false
            } else {
                seenTypingWhileOpen = true
            }
            dismissedTyping = false
            keyboardOpen = true
        }
    }

    val closeKeyboard: (Boolean) -> Unit = { sendBlur ->
        if (sendBlur) RemoteSession.send("blurText")
        keyboardOpen = false
        seenTypingWhileOpen = false
        dismissedTyping = typingActive
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var voiceJob by remember { mutableStateOf<Job?>(null) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return@rememberLauncherForActivityResult
        voiceJob?.cancel()
        voiceJob = scope.launch {
            RemoteSession.send("openSearch")
            delay(700L)
            RemoteSession.send("setText") { with(app.harbor.android.data.devices.RemoteControl) { typed(spoken) } }
            delay(200L)
            RemoteSession.send("submitText")
        }
    }

    val launchVoice: () -> Unit = {
        if (state.connected) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, I18n.tr("Say a title, actor, or genre"))
            }
            try {
                voiceLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                I18n.toast(context, "Voice search isn't available on this device.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler {
        when {
            keyboardOpen -> closeKeyboard(true)
            servicesOpen -> servicesOpen = false
            sheet != null -> sheet = null
            else -> RemoteSession.setVisible(false)
        }
    }

    val config = LocalConfiguration.current
    val landscapeCompact = config.screenWidthDp > config.screenHeightDp && config.screenHeightDp < 520

    Box(Modifier.fillMaxSize().harborPage()) {
        // Consume every unconsumed pointer event so no touch or swipe falls through to the page behind.
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
        )

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RemoteHeader(
                name = state.name.ifBlank { "Harbor" },
                touchpad = touchpad,
                styles = state.now.reading == null,
                onMinimise = { RemoteSession.setVisible(false) },
                onToggleStyle = { RemoteSession.showTouchpad(!touchpad) },
                onDisconnect = { RemoteSession.close() },
            )

            if (!state.connected) {
                Text(
                    "Reconnecting…",
                    color = HarborColors.InkMuted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            if (state.failed) {
                Text(
                    "That didn't reach the device.",
                    color = RemoteDanger,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            Box(
                Modifier.weight(1f)
                    .widthIn(max = if (landscapeCompact) 760.dp else 576.dp)
                    .fillMaxWidth(),
            ) {
                val reading = state.now.reading
                if (reading != null) {
                    RemoteReadingPanel(reading, Modifier.align(Alignment.Center))
                } else if (touchpad) {
                    RemoteTouchpad(
                        now = state.now,
                        connected = state.connected,
                        onOpenPlayOn = { sheet = RemoteSheet.PlayOn },
                        onOpenKeyboard = openKeyboard,
                        onConfirmLeave = { action -> sheet = RemoteSheet.Leave(action) },
                    )
                } else {
                    RemoteDpad(
                        now = state.now,
                        connected = state.connected,
                        onOpenPlayOn = { sheet = RemoteSheet.PlayOn },
                        onOpenSpeedSleep = { sheet = RemoteSheet.SpeedSleep },
                        onOpenKeyboard = openKeyboard,
                        onVoice = launchVoice,
                        onOpenServices = { servicesOpen = true },
                        onMore = { RemoteSession.showTouchpad(true) },
                        onConfirmLeave = { action -> sheet = RemoteSheet.Leave(action) },
                    )
                }
            }
            state.now.music?.let { RemoteMusicBar(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }

        SpeedSleepSheet(
            visible = sheet == RemoteSheet.SpeedSleep,
            currentSpeed = state.now.speed,
            selectedSleep = sleepMinutes,
            onSelectSleep = { sleepMinutes = it },
            onDismiss = { sheet = null },
        )

        PlayOnSheet(
            visible = sheet == RemoteSheet.PlayOn,
            now = state.now,
            onDismiss = { sheet = null },
        )

        val leaveSheet = sheet as? RemoteSheet.Leave
        LeaveConfirmSheet(
            visible = leaveSheet != null,
            now = state.now,
            onCancel = { sheet = null },
            onConfirm = {
                when (leaveSheet?.action) {
                    LeaveAction.Back -> sendNav("back")
                    LeaveAction.Home -> RemoteSession.send("goView") { put("view", "home") }
                    null -> Unit
                }
                sheet = null
            },
        )

        RemoteServicesOverlay(
            visible = servicesOpen,
            onBack = { servicesOpen = false },
        )

        RemoteKeyboardOverlay(
            visible = keyboardOpen,
            device = state.name,
            initialText = state.now.typing.orEmpty(),
            placeholder = state.now.placeholder,
            onSubmit = { closeKeyboard(false) },
            onDone = { closeKeyboard(true) },
        )
    }
}

@Composable
private fun MinimisedRemotePill(name: String, status: String?) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxSize().navigationBarsPadding()
            .padding(end = 14.dp, bottom = maxOf(LocalBarInset.current, 84.dp) + 10.dp),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Row(
            Modifier.clip(CircleShape)
                .background(HarborColors.Elevated)
                .border(1.dp, HarborColors.EdgeSoft, CircleShape)
                .clickable { RemoteSession.setVisible(true) }
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (status == null) {
                NameText(
                    name,
                    color = HarborColors.Ink,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            } else {
                Text(status, color = HarborColors.Ink, fontSize = 14.sp, maxLines = 1)
            }
            Box(
                Modifier.size(46.dp).clip(CircleShape).clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    RemoteSession.close()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, I18n.tr("Disconnect"), tint = HarborColors.Ink, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun RemoteHeader(
    name: String,
    touchpad: Boolean,
    /** A manga's remote has one look. */
    styles: Boolean,
    onMinimise: () -> Unit,
    onToggleStyle: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Row(
        Modifier.widthIn(max = 576.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(HarborColors.Surface).clickable(onClick = onMinimise),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.tr("Back"), tint = HarborColors.Ink, modifier = Modifier.size(20.dp))
        }
        NameText(
            name,
            color = HarborColors.Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (styles) HeaderPill(if (touchpad) "D-pad" else "Touchpad", onToggleStyle)
        HeaderPill("Disconnect", onDisconnect)
    }
}

@Composable
private fun HeaderPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(HarborColors.Raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = HarborColors.Ink, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}
