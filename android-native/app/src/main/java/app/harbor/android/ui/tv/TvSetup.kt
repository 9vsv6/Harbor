package app.harbor.android.ui.tv

import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.R
import app.harbor.android.data.PhoneSetup
import app.harbor.android.data.Repository
import app.harbor.android.data.SetupProgress
import app.harbor.android.data.SetupSteps
import app.harbor.android.data.TvSetupStep
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.HarborWordmark
import app.harbor.android.ui.LaunchGate
import app.harbor.android.ui.SetupBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Big Picture's first-launch setup (big-picture/onboarding), the ten questions Harbor asks on a TV.
// The frame is here; each question is in TvSetupSteps.kt.

/** One question's words (bp-onboard-steps.ts). [skip] is null where there is nothing to skip. */
private class SetupQuestion(
    val eyebrow: String,
    val headline: String,
    val body: String,
    val primary: String = "Continue",
    val skip: String? = null,
    /** What the main button says once the step has what it asked for. */
    val primaryDone: String? = null,
    val mark: Int? = null,
)

private val Questions = listOf(
    SetupQuestion("Language", "Choose your language", "Harbor speaks this everywhere. You can change it later in Settings."),
    SetupQuestion("Your phone", "Finish setup on your phone", "The next three screens need typing. Scan this and your phone does it for you.", "Set this up on the TV instead", primaryDone = "Continue"),
    SetupQuestion("Harbor account", "Your Harbor account", "Bring your profiles, sign-ins and API keys to this TV.", skip = "Later"),
    SetupQuestion("Your library", "Bring in your library", "Your Continue Watching, your watchlist and your addons.", skip = "Not now"),
    SetupQuestion("Artwork and rows", "Connect TMDB", "Free, two minutes. Unlocks Trending, In Theaters, Top Rated and every service rail.", skip = "Use Cinemeta instead", mark = R.drawable.logo_tmdb),
    SetupQuestion("Home", "How should the home screen read?", "Harbor leads with one big title. Classic leads with rows."),
    SetupQuestion("Your services", "Turn off what you do not have", "Harbor pulls the most popular titles each service has right now. Toggle off anything you don't subscribe to.", skip = "Skip"),
    SetupQuestion("Subtitles", "Which subtitle languages, in order?", "First match wins. Most people need only one.", skip = "Skip"),
    SetupQuestion("Taste", "What do you like?", "Pick up to five. It shapes what Harbor surfaces first.", skip = "Skip"),
    SetupQuestion("Ready", "You are set up", "You are aboard.", "Start watching"),
)

/** What a question's screen tells the frame around it. */
internal class SetupHost(val first: FocusRequester, val primary: FocusRequester) {
    /** The step has its answer: the ring rests on the main button. */
    var satisfied by mutableStateOf(false)
    /** Runs before the main button goes on; false keeps the step open. */
    var guard: (suspend () -> Boolean)? = null
    /** What there is to pick arrived late (posters): it takes the ring, unless the remote has moved since. */
    var ready by mutableStateOf(0)
    /** More of what the step is about, under its question at the left. */
    var aside by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null)
    /** One more button beside the main one. */
    var extra by mutableStateOf<Pair<String, () -> Unit>?>(null)

    fun goOn() { runCatching { primary.requestFocus() } }
}

@Composable
internal fun TvSetup(repository: Repository, step: Int) = withUnit {
    val scope = rememberCoroutineScope()
    val choices by repository.profileSync.setupChoices.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val current = step.coerceIn(0, TvSetupStep.DONE)
    val visible = remember(choices) { SetupSteps.visible(tv = true, choices) }

    fun go(before: suspend () -> Boolean = { true }, target: () -> Int) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try { if (before()) repository.setSetupStep(target()) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn't save setup. Try again." }
            finally { busy = false }
        }
    }
    fun forward(guard: (suspend () -> Boolean)?) = go(before = {
        val done = guard?.invoke() ?: true
        // Give a new sign-in's first pull a moment before deciding which questions it already answered.
        if (done && current in TvSetupStep.PHONE..TvSetupStep.STREMIO && repository.profileSync.restoring.value)
            withTimeoutOrNull(8_000L) { repository.profileSync.restoring.first { !it } }
        done
    }) { SetupSteps.next(current, tv = true, repository.profileSync.setupChoices.value) }
    fun back() {
        if (current == 0) leaving = true
        else go { SetupSteps.previous(current, tv = true, repository.profileSync.setupChoices.value) }
    }

    LaunchedEffect(Unit) { LaunchGate.open() }
    // The phone's code stays good through the steps after it, so Back finds the same one.
    var phone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(current) { if (current == TvSetupStep.PHONE) phone = true }
    if (phone) ReceiveFromPhone(repository)

    key(current) {
        val host = remember { SetupHost(FocusRequester(), FocusRequester()) }
        SetupFrame(
            Questions[current], (if (current in visible) visible else (visible + current).sorted()).let { it.indexOf(current) to it.size },
            host, busy, error, onPrimary = { forward(host.guard) }, onSkip = { forward(null) },
        ) { SetupStepBody(repository, current, host) }
    }
    BackHandler(enabled = !leaving) { back() }
    if (leaving) LeaveSetup(
        onStay = { leaving = false },
        onLater = { repository.leaveSetupForNow() },
        onNever = { leaving = false; go { SetupProgress.COMPLETE } },
    )
}

@Composable
private fun ReceiveFromPhone(repository: Repository) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, repository) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> PhoneSetup.startReceiving(context) { backup -> repository.importBackup(backup) }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> PhoneSetup.stopReceiving()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            PhoneSetup.stopReceiving()
        }
    }
}

/** Remote presses this long count as holding Down: on to the buttons, however many rows are left. */
private const val HOLD_REPEATS = 8

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SetupFrame(
    question: SetupQuestion,
    at: Pair<Int, Int>,
    host: SetupHost,
    busy: Boolean,
    error: String?,
    onPrimary: () -> Unit,
    onSkip: () -> Unit,
    decision: @Composable ColumnScope.() -> Unit,
) {
    var touched by remember { mutableStateOf(false) }
    var onRail by remember { mutableStateOf(false) }
    val shown = remember { Animatable(if (Perf.motion) 0f else 1f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(320)) }
    // The first thing to pick has the ring; a step that already has its answer rests on the main button.
    LaunchedEffect(Unit) {
        repeat(30) {
            delay(30)
            if (touched) return@LaunchedEffect
            if (!host.satisfied && runCatching { host.first.requestFocus() }.isSuccess) return@LaunchedEffect
            // Again while the last step is still being saved: its button cannot take the ring until then.
            if (it >= 3 && !onRail) host.goOn()
        }
    }
    LaunchedEffect(host.satisfied) { if (host.satisfied) host.goOn() }
    LaunchedEffect(host.ready) { if (host.ready > 0 && !touched && !host.satisfied) { delay(60); runCatching { host.first.requestFocus() } } }

    Box(
        Modifier.fillMaxSize().harborPage().onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) touched = true
            val held = event.key == Key.DirectionDown && event.nativeKeyEvent.repeatCount >= HOLD_REPEATS
            if (held && !onRail) host.goOn()
            held
        },
    ) {
        SetupBackdrop()
        Column(Modifier.fillMaxSize().padding(horizontal = TvInsets.Gutter)) {
            Column(Modifier.padding(top = maxOf(u(24f), TvInsets.SafeY + 6.dp)), verticalArrangement = Arrangement.spacedBy(u(8.5f))) {
                ProgressBars(at.first, at.second)
                Text(I18n.tr(question.eyebrow).uppercase(I18n.locale), color = HarborColors.InkMuted, fontSize = s(7.6f), fontWeight = FontWeight.SemiBold, letterSpacing = s(1.5f))
            }
            Row(
                Modifier.weight(1f).padding(top = u(12f)).graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 14.dp.toPx() },
                horizontalArrangement = Arrangement.spacedBy(u(34f)),
            ) {
                Column(Modifier.fillMaxWidth(0.38f).widthIn(max = u(320f)).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(u(7.5f))) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(12f))) {
                        Text(
                            question.headline, color = HarborColors.Ink, fontSize = s(24.8f), lineHeight = s(26.5f), fontWeight = FontWeight.SemiBold, letterSpacing = s(-0.5f),
                            fontFamily = HarborFonts.display(HarborDisplay.fontPair), modifier = Modifier.weight(1f, fill = false),
                        )
                        question.mark?.let {
                            Box(Modifier.width(u(22f)).height(u(22f)).clip(RoundedCornerShape(50)).background(HarborColors.Elevated).border(1.dp, Edge2, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.Image(painterResource(it), null, Modifier.width(u(12.5f)).height(u(12.5f)).alpha(0.9f))
                            }
                        }
                    }
                    Text(question.body, color = HarborColors.InkSubtle, fontSize = s(10f), lineHeight = s(16f), modifier = Modifier.widthIn(max = u(300f)))
                    error?.let { Text(it, color = HarborColors.Ink, fontSize = s(10f)) }
                    Spacer(Modifier.weight(1f))
                    host.aside?.invoke(this)
                }
                Column(Modifier.weight(1f).fillMaxHeight(), content = decision)
            }
            // Down from the choices always lands on going on, never on "Skip" because it was nearer.
            Row(
                Modifier.fillMaxWidth().padding(top = u(11f), bottom = maxOf(u(41f), TvInsets.SafeY + u(22f)))
                    .onFocusChanged { onRail = it.hasFocus }
                    .focusProperties { enter = { host.primary } }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(u(9.6f), Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) {
                HarborWordmark((19 * LocalUnit.current).toInt(), Modifier.alpha(0.4f))
                Spacer(Modifier.weight(1f))
                host.extra?.let { (label, act) -> SetupAction(label, solid = false, onClick = act) }
                question.skip?.let { SetupAction(it, solid = false) { if (!busy) onSkip() } }
                SetupAction(
                    when { busy -> "Working…"; host.satisfied && question.primaryDone != null -> question.primaryDone; else -> question.primary },
                    solid = true, Modifier.focusRequester(host.primary),
                ) { if (!busy) onPrimary() }
            }
        }
        HintBar(
            Modifier.align(Alignment.BottomEnd),
            if (onRail) listOf("OK" to "Select", "Back" to "Back") else listOf("OK" to "Select", "▼" to "Hold to continue", "Back" to "Back"),
        )
    }
}

@Composable
private fun ProgressBars(at: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(u(4.8f))) {
        repeat(total) { i ->
            val width by animateDpAsState(u(if (i == at) 28.8f else 13.4f), tween(240), label = "setup-bar")
            val ink by animateColorAsState(HarborColors.Ink.copy(alpha = if (i == at) 1f else if (i < at) 0.42f else 0.11f), tween(240), label = "setup-ink")
            Box(Modifier.width(width).height(u(2.3f)).clip(RoundedCornerShape(50)).background(ink))
        }
    }
}

/** A button of the bottom row, and of a step's own: glass with an edge, or the filled plate; white under the ring. */
@Composable
internal fun SetupAction(label: String, solid: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    // From the node itself: focus given while the page is still arriving never reaches the interaction source.
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(u(4f))
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.height(u(35.6f)).alpha(if (enabled) 1f else 0.45f).clip(shape)
            .background(if (focused) HarborColors.Ink else if (solid) SetupOn else HarborColors.Ink.copy(alpha = 0.07f))
            .border(1.dp, if (focused || solid) Color.Transparent else Edge2, shape)
            // Stays in reach while it can't be used: a disabled button would drop the ring.
            .clickable(source, null, role = Role.Button) { if (enabled) onClick() }.padding(horizontal = u(19f)),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = s(11.9f), fontWeight = FontWeight.Bold, maxLines = 1) }
}

/** --bp-on: ink at 22 % over the page. */
internal val SetupOn get() = androidx.compose.ui.graphics.lerp(HarborColors.Rail, HarborColors.Ink, 0.22f)

/** Back on the first question: leaving is a choice, and nothing is lost by it. */
@Composable
private fun LeaveSetup(onStay: () -> Unit, onLater: () -> Unit, onNever: () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onStay, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Column(Modifier.width(u(300f)).clip(RoundedCornerShape(u(12f))).background(Panel).padding(u(23f)), verticalArrangement = Arrangement.spacedBy(u(7f))) {
                Text("Leave setup?", color = HarborColors.Ink, fontSize = s(17f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.fontPair))
                Text("Nothing you have already set is lost. Harbor picks this back up where you left it.", color = HarborColors.InkMuted, fontSize = s(9.5f), lineHeight = s(14.5f), modifier = Modifier.padding(bottom = u(5f)))
                PickerRow(Modifier.focusRequester(first), "Keep setting up", null, picked = false, centered = true, onClick = onStay)
                PickerRow(Modifier, "Finish later", null, picked = false, centered = true, onClick = onLater)
                PickerRow(Modifier, "Do not show this again", null, picked = false, centered = true, onClick = onNever)
            }
        }
        LaunchedEffect(Unit) { repeat(15) { delay(40); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
    }
}
