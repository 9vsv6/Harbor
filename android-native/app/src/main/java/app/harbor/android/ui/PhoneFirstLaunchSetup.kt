package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.harborPage
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Repository
import app.harbor.android.data.SetupChoices
import app.harbor.android.data.SetupProgress
import app.harbor.android.data.SetupSteps
import app.harbor.android.data.StreamingServices
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.UiLanguages
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import app.harbor.android.ui.theme.solid

/*
 * Phone and tablet first-launch setup, laid out as Harbor PC's onboarding modal
 * (components/onboarding.tsx): the drifting posters first, then one rounded card. A tablet has PC's footer, the
 * dots at the left and "Skip for now", "Back" and the white pill at the right; a phone hasn't the width, so its
 * step label and "Skip for now" are across the top. TV's own is FirstLaunchSetup.
 *
 * Steps, in PC's order: language, welcome, TMDB, library, streaming, playback (Android's own), subtitles, done.
 */

private const val LANGUAGE = 0
private const val WELCOME = 1
private const val TMDB = 2
private const val LIBRARY = 3
private const val STREAMING = 4
private const val PLAYBACK = 5
private const val SUBTITLES = 6
private const val DONE = 7

@Composable
internal fun PhoneFirstLaunchSetup(repository: Repository, step: Int) {
    val scope = rememberCoroutineScope()
    val choices by repository.profileSync.setupChoices.collectAsState()
    val restoring by repository.profileSync.restoring.collectAsState()
    var pane by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val compact = LocalConfiguration.current.screenWidthDp < 600 || !tabletLayout()
    // A phone held sideways: a slim footer on one line and a wider card, or the page itself has no room left.
    val short = LocalConfiguration.current.screenHeightDp < 480
    val narrow = compact || short
    val current = step.coerceIn(0, DONE)
    val visible = remember(choices) { SetupSteps.visible(tv = false, choices) }
    fun go(next: Int) {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try { repository.setSetupStep(next) }
            catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = "Couldn't save setup. Try again."
            } finally { busy = false }
        }
    }
    fun goNext() {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                // Wait briefly for the first account pull before deciding which steps to skip.
                if (current == WELCOME && repository.profileSync.restoring.value) {
                    withTimeoutOrNull(8_000L) { repository.profileSync.restoring.first { !it } }
                }
                repository.setSetupStep(SetupSteps.next(current, tv = false, repository.profileSync.setupChoices.value))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = "Couldn't save setup. Try again."
            } finally { busy = false }
        }
    }
    fun goBack() {
        go(SetupSteps.previous(current, tv = false, repository.profileSync.setupChoices.value))
    }
    LaunchedEffect(Unit) { LaunchGate.open() }

    when (val page = pane) {
        "account", "sources" -> {
            SetupSettingsPage(repository, page) { pane = null }
            return
        }
    }
    // On the first step Back leaves Harbor, and setup is still there next time; the close button ends it.
    BackHandler(enabled = current > 0) { goBack() }
    // Only where setup begins: coming back to a later step goes straight to it.
    var opening by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(step == LANGUAGE) }
    if (opening) {
        SetupSplash(Modifier.fillMaxSize().harborPage()) { opening = false }
        return
    }

    Box(
        Modifier.fillMaxSize().harborPage().safeDrawingPadding().imePadding()
            .padding(if (short) 6.dp else if (compact) 10.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier.widthIn(max = if (short) 760.dp else 580.dp).fillMaxWidth()
                .then(if (compact || short) Modifier.fillMaxHeight() else Modifier.heightIn(min = 440.dp))
                .glass(shape, if (HarborGlass.on) HarborColors.Elevated else HarborColors.ElevatedSolid.copy(alpha = 0.95f), HarborColors.EdgeSoft),
        ) {
            // Sideways, the first two pages have only the close button up there: it sits over the page instead.
            if (narrow && (!short || current >= TMDB)) Header(current, choices, busy, short, onSkip = ::goNext, onClose = { go(SetupProgress.COMPLETE) })
            Box(Modifier.weight(1f, fill = compact || short)) {
                AnimatedContent(
                    targetState = current,
                    transitionSpec = {
                        (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { it / 14 }) togetherWith fadeOut(tween(120))
                    },
                    label = "setup-step",
                ) { s ->
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(horizontal = if (compact) 24.dp else 48.dp, vertical = if (short) 12.dp else if (compact) 22.dp else 40.dp),
                    ) {
                        if (!narrow) phoneStepHeader(s, choices).takeIf { it.isNotEmpty() }?.let {
                            Text(it.uppercase(), color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.8.sp, modifier = Modifier.padding(bottom = 12.dp))
                        }
                        when (s) {
                            LANGUAGE -> LanguageStep(repository, if (short) 3 else 2)
                            WELCOME -> WelcomeStep(repository, compact && !short, short, restoring) { pane = "harbor" }
                            TMDB -> TmdbStep(repository)
                            LIBRARY -> LibraryStep(repository) { pane = "account" }
                            STREAMING -> StreamingStep(repository, compact) { pane = "sources" }
                            PLAYBACK -> PlaybackStep(repository)
                            SUBTITLES -> SubtitlesStep(repository)
                            else -> DoneStep(repository)
                        }
                    }
                }
                if (current < DONE && (!narrow || short && current < TMDB)) Box(Modifier.align(Alignment.TopEnd).padding(top = if (narrow) 6.dp else 12.dp, end = if (narrow) 10.dp else 12.dp)) { CloseSetup(busy) { go(SetupProgress.COMPLETE) } }
            }
            error?.let { Text(it, color = HarborColors.InkMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) }
            Footer(current, visible, compact && !short, short, busy, onJump = ::go, onBack = ::goBack, onNext = ::goNext)
        }
    }
    if (pane == "harbor") SetupHarborDialog(repository) { pane = null }
}

@Composable
private fun Footer(step: Int, visible: List<Int>, compact: Boolean, short: Boolean, busy: Boolean, onJump: (Int) -> Unit, onBack: () -> Unit, onNext: () -> Unit) {
    val back: @Composable () -> Unit = {
        if (step > LANGUAGE) Row(
            Modifier.height(44.dp).clip(RoundedCornerShape(50))
                .then(if (compact || short) Modifier.border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(50)) else Modifier)
                .clickable(enabled = !busy, role = Role.Button, onClick = onBack).padding(start = 14.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = HarborColors.InkMuted, modifier = Modifier.padding(end = 8.dp).size(15.dp))
            Text("Back", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    val next: @Composable () -> Unit = {
            Row(
                Modifier.height(44.dp).solid(RoundedCornerShape(50), HarborColors.Solid)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onNext).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when { busy -> "Saving…"; step == WELCOME -> "Get Started"; step == DONE -> "Enter Harbor"; else -> "Continue" },
                    color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                )
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HarborColors.OnSolid, modifier = Modifier.padding(start = 8.dp).size(15.dp))
            }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(HarborColors.EdgeSoft))
    if (compact) {
        Column(
            Modifier.fillMaxWidth().background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas.copy(alpha = 0.4f)).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Dots(step, visible, onJump) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                back()
                Spacer(Modifier.weight(1f))
                next()
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().background(if (HarborGlass.on) Color.Black.copy(alpha = 0.16f) else HarborColors.Canvas.copy(alpha = 0.4f)).padding(horizontal = if (short) 18.dp else 32.dp, vertical = if (short) 7.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (short) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { back() }
                Dots(step, visible, onJump)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { next() }
            } else {
                Dots(step, visible, onJump)
                Spacer(Modifier.weight(1f))
                if (step in TMDB..SUBTITLES) Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(50)).clickable(enabled = !busy, role = Role.Button, onClick = onNext).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Skip for now", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
                back()
                Spacer(Modifier.width(8.dp))
                next()
            }
        }
    }
}

private fun phoneStepHeader(step: Int, choices: SetupChoices): String {
    val (defaultNumber, name) = when (step) {
        TMDB -> 1 to "Metadata"
        LIBRARY -> 2 to "Library"
        STREAMING -> 3 to "Streaming"
        PLAYBACK -> 4 to "Playback"
        SUBTITLES -> 5 to "Subtitles"
        else -> return ""
    }
    val number = (TMDB until step).count { !SetupSteps.covered(it, tv = false, choices) } + 1
    // Keep exact existing strings when the step number didn't shift, so existing translations stay intact.
    return if (number == defaultNumber) I18n.tr("Step $defaultNumber · $name")
    else "${I18n.tr("Step $number")} · ${I18n.tr(name)}"
}

/** The card's top line, always in view: which step this is, "Skip for now" and PC's close button. */
@Composable
private fun Header(step: Int, choices: SetupChoices, busy: Boolean, short: Boolean, onSkip: () -> Unit, onClose: () -> Unit) {
    if (step >= DONE) return
    val label = phoneStepHeader(step, choices)
    Row(Modifier.fillMaxWidth().height(if (short) 48.dp else 60.dp).padding(start = 24.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // At a large text size only "Step 2" fits beside "Skip for now": that, rather than "Step 2 · Lib…".
        var tight by remember(step, label) { mutableStateOf(false) }
        Text(
            label.let { if (tight) it.substringBefore(" ·") else it }.uppercase(),
            onTextLayout = { if (it.hasVisualOverflow) tight = true },
            color = HarborColors.InkSubtle, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.8.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (step in TMDB..SUBTITLES) Box(
            Modifier.height(36.dp).glass(RoundedCornerShape(50), if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.5f))
                .clickable(enabled = !busy, role = Role.Button, onClick = onSkip).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Skip for now", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
        // Leaves setup with everything chosen so far; the last page has "Enter Harbor" for that, and no top line.
        CloseSetup(busy, onClose)
    }
}

@Composable
private fun CloseSetup(busy: Boolean, onClose: () -> Unit) {
    Box(
        Modifier.padding(start = 4.dp).size(44.dp).clip(CircleShape).clickable(enabled = !busy, onClickLabel = I18n.tr("Skip setup"), onClick = onClose),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Close, I18n.tr("Skip setup"), tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp)) }
}

/**
 * Android's own question, once, right after setup ends (finished, skipped or closed), over the first page.
 * Only Android 13 and later ask. A yes turns every kind on; Settings > Notifications changes them, and can
 * ask again after a no. Kept in place from setup to Home, so it sees setup end.
 */
@Composable
internal fun AskForNotificationsAfterSetup(repository: Repository, step: Int) {
    if (android.os.Build.VERSION.SDK_INT < 33) return
    val context = androidx.compose.ui.platform.LocalContext.current
    var inSetup by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) repository.updateSettings {
            it.copy(notificationGroup = it.notificationGroup.copy(notifyEpisodes = true, notifyMessages = true, notifySocial = true, notifyUpdates = true))
        }
    }
    LaunchedEffect(step) {
        if (step < SetupProgress.COMPLETE) { inSetup = true; return@LaunchedEffect }
        if (!inSetup) return@LaunchedEffect
        // The first page comes up, then the question over it.
        delay(1200)
        inSetup = false
        if (app.harbor.android.MainActivity.firstNotificationAsk(context)) runCatching { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }
}

/** PC's dots: the current step a long white bar, the others small and dim; each one jumps there. */
@Composable
private fun Dots(step: Int, visible: List<Int>, onJump: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        visible.forEachIndexed { index, target ->
            key(target) {
                val width by animateDpAsState(if (target == step) 36.dp else 6.dp, tween(300), label = "dot")
                Box(
                    Modifier.height(28.dp).clickable(onClickLabel = I18n.tr("Step ${index + 1}")) { onJump(target) }.padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.height(6.dp).width(width).clip(RoundedCornerShape(50))
                            .background(if (target == step) HarborColors.Ink else HarborColors.InkSubtle.copy(alpha = 0.4f)),
                    )
                }
            }
        }
    }
}

// ---------------- Shared pieces ----------------

@Composable
private fun StepTitle(text: String, size: Int = 34) {
    Text(
        text, color = HarborColors.Ink, fontSize = size.sp, lineHeight = (size * 1.12f).sp, fontWeight = FontWeight.Medium,
        fontFamily = HarborFonts.display(HarborDisplay.fontPair),
    )
}

@Composable
private fun StepBody(text: String, modifier: Modifier = Modifier) {
    Text(text, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 24.sp, modifier = modifier.padding(top = 12.dp))
}

// ---------------- Steps ----------------

/** PC's language step: a greeting that cycles through every language, then a two-column choice. */
@Composable
private fun LanguageStep(repository: Repository, columns: Int) {
    val settings by repository.settings.collectAsState()
    val languages = UiLanguages.all
    var picked by remember { mutableStateOf(false) }
    var drift by remember { mutableIntStateOf(0) }
    val active = languages.indexOfFirst { it.code == settings.appLanguage }.coerceAtLeast(0)
    LaunchedEffect(picked) {
        if (picked) return@LaunchedEffect
        while (true) { delay(3000); drift = (drift + 1) % languages.size }
    }
    val greeting = languages[if (picked) active else drift]
    // One height for every language: the taller scripts moved the whole page up and down as they came by.
    val greetingHeight = with(androidx.compose.ui.platform.LocalDensity.current) { 50.sp.toDp() }
    AnimatedContent(
        greeting, Modifier.fillMaxWidth().height(greetingHeight), contentAlignment = Alignment.CenterStart,
        transitionSpec = { fadeIn(tween(900)) togetherWith fadeOut(tween(900)) using androidx.compose.animation.SizeTransform(clip = false) }, label = "greeting",
    ) { lang ->
        androidx.compose.material3.Text(
            lang.greeting, color = HarborColors.InkMuted, fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Medium,
            fontFamily = if (lang.rtl) null else HarborFonts.display(HarborDisplay.fontPair),
        )
    }
    Spacer(Modifier.height(10.dp))
    StepTitle("Pick your language", 26)
    StepBody("Harbor's own menus and labels. Subtitle languages come later, and you can change both in Settings.")
    Spacer(Modifier.height(22.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        languages.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                row.forEach { lang ->
                    val on = lang.code == settings.appLanguage
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier.weight(1f).fillMaxHeight()
                            .glass(shape, if (on) HarborColors.Elevated else if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.4f))
                            .border(1.dp, if (on) HarborColors.Ink else if (HarborGlass.on) Color.Transparent else HarborColors.EdgeSoft, shape)
                            .semantics { selected = on }
                            .clickable(role = Role.RadioButton) {
                                picked = true
                                repository.updateSettings { it.copy(appLanguage = lang.code) }
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Radio(on)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            androidx.compose.material3.Text(lang.native, color = HarborColors.Ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Text(lang.name, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Radio(on: Boolean, size: Int = 20) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).border(2.dp, if (on) HarborColors.Ink else HarborColors.InkSubtle.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (on) Box(Modifier.size((size / 2).dp).clip(CircleShape).background(HarborColors.Ink)) }
}

/** PC's welcome: the wordmark, one line about Harbor, three small cards, and Harbor account sign-in. */
@Composable
private fun WelcomeStep(repository: Repository, compact: Boolean, short: Boolean, restoring: Boolean, onHarborSignIn: () -> Unit) {
    Spacer(Modifier.height(if (short) 2.dp else 8.dp))
    HarborWordmark(if (compact || short) 38 else 44)
    StepBody(
        "A client for the Stremio protocol. Two minutes to set up; most of it optional. You stay in control of every key.",
        Modifier.padding(top = 6.dp),
    )
    Spacer(Modifier.height(if (short) 14.dp else 26.dp))
    val cards = listOf(
        "Current" to "Trending, in theaters, what's on every streamer.",
        "Yours" to "Your Stremio or Nuvio library and addons sync in untouched.",
        "Everywhere" to "Made for phones, tablets and TVs.",
    )
    @Composable
    fun Card(title: String, body: String, modifier: Modifier) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            modifier.glass(shape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(I18n.tr(title).uppercase(), color = HarborColors.Ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp)
            Text(body, color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
    if (compact) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { cards.forEach { (t, b) -> Card(t, b, Modifier.fillMaxWidth()) } }
    else Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) { cards.forEach { (t, b) -> Card(t, b, Modifier.weight(1f).fillMaxHeight()) } }

    Spacer(Modifier.height(if (short) 10.dp else 14.dp))
    val harbor by repository.accounts.harbor.collectAsState()
    val name = harbor?.user?.let { u -> u.handle?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: u.username }
    val signedIn = name != null
    val tileShape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().glass(tileShape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft)
            .then(if (!signedIn) Modifier.clickable(role = Role.Button, onClick = onHarborSignIn) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.harbor_mark), null, tint = HarborColors.Ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (name != null) I18n.with("Signed in to Harbor as {name}", name) else "Sign in to Harbor",
                color = HarborColors.Ink, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            when {
                !signedIn -> Text(
                    "Already use Harbor? Sign in and skip what your account has set up.",
                    color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
                restoring -> Text(
                    "Bringing your settings…",
                    color = HarborColors.InkMuted, fontSize = 12.5.sp, lineHeight = 17.sp,
                )
            }
        }
        when {
            !signedIn -> Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
            restoring -> CircularProgressIndicator(Modifier.size(18.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
            else -> Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
        }
    }
}

/** PC's TMDB step: "Connect TMDB", the link for a free key, and the key field with Verify. */
@Composable
private fun TmdbStep(repository: Repository) {
    val saved by repository.tmdbKey.collectAsState()
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var draft by remember { mutableStateOf(saved.orEmpty()) }
    var status by remember { mutableStateOf(if (saved != null) "ok" else "idle") }
    fun verify() {
        val key = draft.trim()
        if (key.isEmpty() || status == "checking") return
        status = "checking"
        scope.launch {
            status = try { repository.setTmdbKey(key); "ok" } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                "bad"
            }
        }
    }
    // The logo and its name move to a second line together when large text leaves no room.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        StepTitle("Connect")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo_tmdb), null, Modifier.padding(end = 8.dp).size(32.dp).clip(RoundedCornerShape(6.dp)))
            StepTitle("TMDB")
        }
    }
    StepBody("Free, two-minute signup. Unlocks translated titles, richer artwork and details, Trending, In Theaters Now and Top Rated. Your key stays on this device.")
    Row(
        Modifier.padding(top = 20.dp).clip(RoundedCornerShape(6.dp)).clickable { uri.openUri("https://www.themoviedb.org/settings/api") }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Get a free key at themoviedb.org", color = HarborColors.Ink, fontSize = 14.sp)
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.Ink, modifier = Modifier.padding(start = 6.dp).size(13.dp))
    }
    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val fieldShape = RoundedCornerShape(12.dp)
        Row(
            Modifier.weight(1f).height(48.dp).glass(fieldShape, HarborColors.Canvas)
                .border(1.dp, if (status == "ok") HarborColors.Accent.copy(alpha = 0.6f) else if (HarborGlass.on) Color.Transparent else lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.34f).copy(alpha = 0.4f), fieldShape).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Key, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(15.dp))
            Box(Modifier.weight(1f).padding(start = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) Text("v3 API key", color = HarborColors.InkSubtle.copy(alpha = 0.6f), fontSize = 14.5.sp)
                BasicTextField(
                    draft,
                    onValueChange = { draft = it.trim(); status = "idle" },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 14.5.sp),
                    cursorBrush = SolidColor(HarborColors.Ink),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { verify() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = I18n.tr("TMDB API key") },
                )
            }
            when (status) {
                "ok" -> Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(16.dp))
                "bad" -> Icon(Icons.Rounded.Close, I18n.tr("That key didn't work"), tint = Color(0xFFE57373).onPage, modifier = Modifier.size(16.dp))
            }
        }
        val enabled = draft.isNotBlank() && status != "checking" && status != "ok"
        Row(
            Modifier.height(48.dp).widthIn(min = 104.dp).solid(RoundedCornerShape(12.dp), if (status == "ok") HarborColors.Accent.copy(alpha = 0.16f) else HarborColors.Solid)
                .alpha(if (enabled || status == "ok") 1f else 0.5f)
                .clickable(enabled = enabled, role = Role.Button) { verify() }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            when (status) {
                "checking" -> {
                    CircularProgressIndicator(Modifier.size(14.dp), color = HarborColors.OnSolid, strokeWidth = 2.dp)
                    Text("Checking", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                }
                "ok" -> {
                    Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(14.dp))
                    Text("Saved", color = HarborColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                }
                else -> Text("Verify", color = HarborColors.OnSolid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (status == "bad") Text("That key didn't work. Check it and try again.", color = Color(0xFFE57373).onPage, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
    Text(
        "Skip if you'd rather use the built-in metadata. Harbor still works, you'll just see fewer rows.",
        color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 18.dp),
    )
}

/** PC's Stremio step, with Nuvio beside Stremio: sign in, or "You're in" once an account is connected. */
@Composable
private fun LibraryStep(repository: Repository, onMore: () -> Unit) {
    var signIn by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun use(provider: String) {
        if (repository.accounts.shared.value.provider != provider) repository.accounts.updateShared { it.copy(provider = provider) }
        signIn = null
    }
    when (signIn) {
        "stremio" -> StremioSignInSheet(repository, onDismiss = { signIn = null }) { use("stremio") }
        "nuvio" -> NuvioAuthDialog(repository, onDismiss = { signIn = null }) { use("nuvio") }
    }
    val account by repository.account.collectAsState()
    val nuvio by repository.accounts.nuvio.collectAsState()
    val email = account?.email ?: nuvio.session?.let { it.email ?: "Nuvio account" }
    if (email != null) {
        StepTitle("You're in")
        StepBody("Library and addons will sync in once you're past setup.")
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.padding(top = 22.dp).fillMaxWidth().glass(shape, HarborColors.Canvas, HarborColors.EdgeSoft)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(HarborColors.Accent), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Text(email.trim().firstOrNull()?.uppercase() ?: "?", color = HarborColors.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                androidx.compose.material3.Text(email.substringBefore('@'), color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                androidx.compose.material3.Text(email, color = HarborColors.InkSubtle, fontSize = 12.5.sp, maxLines = 1)
            }
            Icon(Icons.Rounded.Check, null, tint = HarborColors.Accent, modifier = Modifier.size(18.dp))
        }
        return
    }
    StepTitle("Bring in your library")
    StepBody("Sign in to mirror your Continue Watching, watchlist, and any addons you've already curated. Optional; Harbor works fully signed-out.")
    Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SignInTile({ signIn = "stremio" }) {
            Image(painterResource(R.drawable.logo_stremio), null, Modifier.size(24.dp))
            Text("Stremio", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 7.dp))
        }
        SignInTile({ signIn = "nuvio" }) {
            Image(painterResource(R.drawable.logo_nuvio), null, Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)))
            Text("Nuvio", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 7.dp))
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                "More account options", color = HarborColors.InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onMore).padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun SignInTile(onClick: () -> Unit, logo: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().height(56.dp).glass(shape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), lerp(HarborColors.RaisedSolid, HarborColors.InkSubtle, 0.34f).copy(alpha = 0.4f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text("Sign in with", color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 12.dp))
        logo()
    }
}

/** PC's streaming step: every service's logo, on or off. Addons sit below it. */
@Composable
private fun StreamingStep(repository: Repository, compact: Boolean, onSources: () -> Unit) {
    val settings by repository.settings.collectAsState()
    StepTitle("Pick what you actually use")
    StepBody("Harbor pulls the most popular titles each service has right now. Toggle off anything you don't subscribe to.")
    Spacer(Modifier.height(22.dp))
    val columns = if (compact) 3 else 4
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StreamingServices.all.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { svc ->
                    val on = StreamingServices.isOn(settings, svc)
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.weight(1f).height(64.dp)
                            .glass(shape, if (on) HarborColors.Raised else HarborColors.Canvas)
                            .border(1.dp, if (on) HarborColors.InkSubtle.copy(alpha = 0.5f) else if (HarborGlass.on) Color.Transparent else HarborColors.EdgeSoft, shape)
                            .semantics { selected = on; contentDescription = svc.name }
                            .clickable {
                                repository.updateSettings { s -> s.copy(streaming = s.streaming + (svc.key to !StreamingServices.isOn(s, svc))) }
                            }
                            .alpha(if (on) 1f else 0.55f),
                        contentAlignment = Alignment.Center,
                    ) {
                        coil.compose.AsyncImage(
                            "file:///android_asset/${svc.logo}", svc.name, contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.tint(HarborColors.Tint), modifier = Modifier.padding(horizontal = 10.dp).height(22.dp).fillMaxWidth(),
                        )
                        if (on) Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(14.dp).solid(CircleShape, HarborColors.Solid),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Check, null, tint = HarborColors.OnSolid, modifier = Modifier.size(9.dp)) }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Text(
        "Addons provide the sources Harbor can play. Connect a debrid service if your addons use one.",
        color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp),
    )
    HGhostButton(onClick = onSources) { Text("Addons and streaming services") }
}

/** What Play does and how the sources look, each beside a small picture. */
@Composable
private fun PlaybackStep(repository: Repository) {
    StepTitle("How you watch")
    StepBody("Pick one of each. You can change them any time in Settings.")
    Spacer(Modifier.height(22.dp))
    SetupPlaybackChoices(repository)
}

/** PC's subtitle step: the languages Harbor looks for, in order. */
@Composable
private fun SubtitlesStep(repository: Repository) {
    val settings by repository.settings.collectAsState()
    val prefs by repository.playerPrefs.collectAsState()
    StepTitle("Pick your subtitle languages")
    StepBody("When playback starts, Harbor finds and loads a subtitle in one of these languages automatically. The first available match wins, so put your main language first.")
    Spacer(Modifier.height(22.dp))
    val order = (listOf(prefs.subLanguage) + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinct()
    LanguageOrder(order) { v ->
        repository.updatePlayerPrefs { it.copy(subLanguage = v.firstOrNull().orEmpty()) }
        repository.updateSettings { it.copy(subtitleFallbacks = v.drop(1), subtitlesOffByDefault = v.isEmpty()) }
    }
}

/** PC's last step: the green check drawing itself, and a line about what is on. */
@Composable
private fun DoneStep(repository: Repository) {
    val settings by repository.settings.collectAsState()
    val tmdb by repository.tmdbKey.collectAsState()
    val services = StreamingServices.enabled(settings).size
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        DoneCheck()
        Spacer(Modifier.height(16.dp))
        Text(
            "You're set.", color = HarborColors.Ink, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Medium,
            fontFamily = HarborFonts.display(HarborDisplay.fontPair), textAlign = TextAlign.Center,
        )
        Text(
            if (tmdb != null) I18n.tr("TMDB connected. {n} streaming services on. Welcome aboard.").replace("{n}", services.toString())
            else "Running on the built-in metadata for now. Add a TMDB key from Settings whenever you're ready.",
            color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 24.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp).widthIn(max = 420.dp),
        )
        // PC chooses its optional sections in the installer; here they're picked before entering Harbor.
        Text("Choose your sections", color = HarborColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 22.dp).widthIn(max = 460.dp).fillMaxWidth())
        Text("Drag to reorder. Tap the eye to show or hide a page. You can change this any time in Settings, under Customize navigation.", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 19.sp,
            modifier = Modifier.padding(top = 4.dp).widthIn(max = 460.dp).fillMaxWidth())
        BarOrder(settings, Modifier.padding(top = 14.dp).widthIn(max = 460.dp), underManga = {
            app.harbor.android.ui.manga.MihonRestoreRow(
                title = "Restore from Mihon or another app",
                body = "Bring your manga from Mihon, Tachiyomi, Komikku and other apps that save .tachibk backups.",
            )
        }, onChange = repository::updateSettings)
    }
}

@Composable
private fun DoneCheck() {
    val ring = remember { Animatable(0f) }
    val tick = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        ring.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        tick.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    val ringColor = Color(0xFF4CC46A)
    val tickColor = Color(0xFF5BD678)
    Canvas(Modifier.size(84.dp)) {
        val unit = size.width / 84f
        drawArc(ringColor, -90f, 360f * ring.value, false, topLeft = Offset(6 * unit, 6 * unit), size = androidx.compose.ui.geometry.Size(72 * unit, 72 * unit), style = Stroke(3 * unit, cap = StrokeCap.Round))
        if (tick.value > 0f) {
            val full = Path().apply { moveTo(27 * unit, 43 * unit); lineTo(37.5f * unit, 53.5f * unit); lineTo(57 * unit, 33 * unit) }
            val measure = PathMeasure().apply { setPath(full, false) }
            val part = Path()
            measure.getSegment(0f, measure.length * tick.value, part, true)
            drawPath(part, tickColor, style = Stroke(4.5f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
