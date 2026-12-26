package app.harbor.android.ui

import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.drawWithContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text as PlainText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.Net
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.Text
import app.harbor.android.perf.Perf
import app.harbor.android.ui.tv.TvInsets
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/* What first-launch setup takes from Harbor PC's own: the opening, the wordmark, the account window and Big Picture's page. */

/** The mark and "Harbor", its "o" tipped over as on PC. */
@Composable
internal fun HarborWordmark(size: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Medium) {
    val font = HarborFonts.display(HarborDisplay.settings.fontPair)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.clearAndSetSemantics { contentDescription = "Harbor" }, verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.harbor_mark), null, tint = HarborColors.Ink, modifier = Modifier.padding(end = (size * 0.2f).dp).size((size * 1.05f).dp))
            @Composable
            fun Letters(text: String, modifier: Modifier = Modifier) =
                PlainText(text, color = HarborColors.Ink, fontSize = size.sp, lineHeight = (size * 1.15f).sp, fontWeight = weight, fontFamily = font, maxLines = 1, softWrap = false, modifier = modifier)
            Letters("Harb")
            Letters("o", Modifier.graphicsLayer { rotationZ = 7f; transformOrigin = TransformOrigin(0.5f, 0.65f) })
            Letters("r")
        }
    }
}

@Composable
private fun rememberMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Perf.motion && runCatching {
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f) > 0f
    }
}

private const val SPLASH_MS = 2600
private val ColumnSeconds = listOf(22, 32, 26, 38, 30)

/** splash-step.tsx: posters drifting behind the wordmark for a moment before the first question. A tap goes on at once. */
@Composable
internal fun SetupSplash(modifier: Modifier = Modifier, onDone: () -> Unit) {
    var posters by remember { mutableStateOf<List<String>>(emptyList()) }
    val motion = rememberMotion()
    val shown = remember { Animatable(1f) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) { posters = splashPosters() }
    LaunchedEffect(LaunchGate.dismissed) {
        // The app's own opening is over it until then.
        if (!LaunchGate.dismissed) return@LaunchedEffect
        delay(SPLASH_MS - 380L)
        shown.animateTo(0f, tween(380))
        done()
    }
    // The whole screen: a wider one gets more columns, not posters twice the size.
    val columns = (LocalConfiguration.current.screenWidthDp / 150).coerceIn(ColumnSeconds.size, 9)
    val each = if (columns > ColumnSeconds.size) 6 else 8
    Box(
        modifier.clipToBounds().graphicsLayer { alpha = shown.value }
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = I18n.tr("Continue")) { done() },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(columns) { i ->
                val own = if (posters.isEmpty()) emptyList() else List(each) { posters[(i * each + it) % posters.size] }
                PosterColumn(own, 12.dp, 8.dp, ColumnSeconds[i % ColumnSeconds.size], up = i % 2 == 0, moving = motion, Modifier.weight(1f).alpha(0.55f))
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0f to Color.Black.copy(alpha = 0.6f), 0.55f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.9f),
                        center = center, radius = size.maxDimension * 0.6f,
                    ),
                )
            },
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            HarborWordmark(64)
            // Harbor's own line, the same in every language.
            PlainText("Built for Adventure!".uppercase(), color = HarborColors.InkMuted, fontSize = 13.sp, letterSpacing = 5.sp, fontFamily = app.harbor.android.i18n.appFont(), maxLines = 1, style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
        }
    }
}

/** Cinemeta's popular films and shows, in no order. Nothing without a connection: the wordmark stands alone. */
private suspend fun splashPosters(): List<String> = withContext(Dispatchers.IO) {
    coroutineScope {
        listOf("movie", "series").map { type ->
            async {
                try {
                    (Net.parseObject(Net.get("https://v3-cinemeta.strem.io/catalog/$type/top.json"))["metas"] as? JsonArray)
                        ?.mapNotNull { ((it as? JsonObject)?.get("poster") as? JsonPrimitive)?.contentOrNull }.orEmpty()
                } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
        }.flatMap { it.await() }.shuffled().take(54)
    }
}

/** A column of posters twice over, sliding by one whole set so the loop has no seam. */
@Composable
private fun PosterColumn(posters: List<String>, gap: Dp, corner: Dp, seconds: Int, up: Boolean, moving: Boolean, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxHeight().clipToBounds()) {
        if (posters.isEmpty()) return@BoxWithConstraints
        val set = with(LocalDensity.current) { (maxWidth * 1.5f + gap).toPx() } * posters.size
        val at: State<Float> = if (moving) rememberInfiniteTransition(label = "posters").animateFloat(
            0f, 1f, infiniteRepeatable(tween(seconds * 1000, easing = LinearEasing), RepeatMode.Restart), label = "posters",
        ) else remember { mutableFloatStateOf(0.2f) }
        Column(
            Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer { translationY = -set * (if (up) at.value else 1f - at.value) },
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            (posters + posters).forEach { url ->
                AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(corner)).background(HarborColors.Elevated))
            }
        }
    }
}

/** harbor-social-cover.tsx: the cat on its sofa, three dots typing in the speech bubble. */
@Composable
internal fun HarborSocialCover(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    // On a TV nothing moves for as long as this stays on screen.
    val moving = rememberMotion() && !Perf.isTv
    val at: State<Float> = if (moving) rememberInfiniteTransition(label = "typing").animateFloat(
        0f, 1800f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "typing",
    ) else remember { mutableFloatStateOf(0f) }
    androidx.compose.foundation.Image(
        painterResource(R.drawable.harbor_social_art), null, contentScale = ContentScale.Crop,
        modifier = modifier.fillMaxWidth().aspectRatio(1005f / 405f).clip(shape).border(1.dp, HarborColors.EdgeSoft, shape).drawWithContent {
            drawContent()
            val unit = size.width / 1005f
            repeat(3) { i ->
                // Up and back between 12 % and 44 % of the loop, each dot a little after the one before it.
                val t = ((at.value - i * 120f + 1800f) % 1800f) / 1800f
                val lift = if (t in 0.12f..0.44f) (1f - kotlin.math.cos((t - 0.12f) / 0.32f * 2f * Math.PI.toFloat())) / 2f else 0f
                val x = (i - 1) * 30f
                drawCircle(Color(0xFFFFFDF1), 9f * unit, Offset((616f + x * 0.9976f) * unit, (91f + x * 0.0698f - 5f * lift) * unit), alpha = 1f - 0.18f * lift)
            }
        },
    )
}

/** harbor-account-dialog.tsx: the account form in its own window, over the setup card. */
@Composable
internal fun SetupHarborDialog(repository: Repository, onClose: () -> Unit) {
    val harbor by repository.accounts.harbor.collectAsState()
    var reveal by rememberSaveable { mutableStateOf<String?>(null) }
    val form = rememberHarborAuth(repository, "signin") { code -> if (code.isNotBlank()) reveal = code }
    // A new or recovered account's key is shown once: the window stays until it's put away.
    LaunchedEffect(harbor, reveal) { if (harbor != null && reveal == null) onClose() }
    fun dismiss() { if (reveal == null && !form.busy) onClose() }
    BackHandler { if (form.mode == "recover" && !form.busy) form.open("signin") else dismiss() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, null) { dismiss() }
            .safeDrawingPadding().imePadding().padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(shape).background(HarborColors.Surface).border(1.dp, HarborColors.EdgeSoft, shape)
                .clickable(remember { MutableInteractionSource() }, null) {}.verticalScroll(rememberScrollState()),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.harbor_mark), null, tint = HarborColors.Ink, modifier = Modifier.size(32.dp))
                Text(
                    "Harbor account", color = HarborColors.Ink, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp,
                    fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), modifier = Modifier.padding(horizontal = 12.dp).weight(1f),
                )
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { dismiss() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(19.dp))
                }
            }
            HarborSocialCover(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp))
            if (harbor == null) HarborDialogForm(form)
        }
    }
    reveal?.let { code -> RecoveryReveal(code) { reveal = null } }
}

/** account-auth-form.tsx as it stands in that window. */
@Composable
private fun HarborDialogForm(form: HarborAuthState) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(form.heading, color = HarborColors.Ink, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Text(form.sub, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 22.sp)
        }
        if (form.mode != "recover") Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(HarborColors.Canvas).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("signin" to "Sign in", "register" to "Create account").forEach { (id, label) ->
                val on = form.mode == id
                val fill by animateColorAsState(if (on) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0f), tween(200), label = "mode")
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(5.dp)).background(fill)
                        .selectable(on, role = Role.Tab, enabled = !form.busy) { form.open(id) },
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = if (on) HarborColors.Canvas else HarborColors.InkMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            DialogField("Username", form.username, form::typeUsername, "yourname", next = true)
            if (form.mode == "register" && form.trimmed.isNotEmpty() && !form.usernameOk)
                Text("3 to 24 letters, numbers, or underscores.", color = AccountDanger, fontSize = 13.5.sp)
            if (form.mode == "recover") DialogField("Recovery key", form.recovery, form::typeRecovery, "XXXX-XXXX-XXXX-XXXX", next = true)
            DialogField(
                if (form.mode == "recover") "New password" else "Password", form.password, form::typePassword,
                if (form.mode == "signin") "Your password" else "At least 8 characters", secret = true, onDone = { focus.clearFocus(); form.submit() },
            )
            form.error?.let {
                Text(it, color = AccountDanger, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(AccountDanger.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 10.dp))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (form.mode == "recover") DialogLink("Back to sign in", !form.busy) { form.open("signin") }
                if (form.mode == "signin") DialogLink("Forgot password?", !form.busy) { form.open("recover") }
                Spacer(Modifier.weight(1f))
                HButton(onClick = { focus.clearFocus(); form.submit() }, enabled = form.ready && !form.busy) { Text(if (form.busy) "Working…" else form.action) }
            }
        }
    }
}

@Composable
private fun DialogLink(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }

/** A labelled field on the window's darker ground, outlined while it is typed in; a password has its eye inside. */
@Composable
private fun DialogField(label: String, value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean = false, next: Boolean = false, onDone: () -> Unit = {}) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var show by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val name = I18n.tr(label)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(shape).background(HarborColors.Canvas).border(1.dp, if (focused) HarborColors.Accent else HarborColors.EdgeSoft, shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value, onChange, Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = name }, singleLine = true, interactionSource = source,
                visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false, keyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii,
                    imeAction = if (next) ImeAction.Next else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 16.sp),
                cursorBrush = SolidColor(HarborColors.Accent),
                decorationBox = { field ->
                    Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = 16.sp, maxLines = 1)
                        field()
                    }
                },
            )
            if (secret) Box(Modifier.size(48.dp).clickable(role = Role.Button) { show = !show }, contentAlignment = Alignment.Center) {
                Icon(painterResource(if (show) R.drawable.set_eye_off else R.drawable.set_eye), if (show) "Hide password" else "Show password", tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
            }
        }
    }
}

// ---------------- Big Picture's page ----------------

/** bp-onboard-backdrop.tsx's posters. Still here: the slide costs a weak TV more than anyone would see at 7 %. */
private val Wall = listOf(
    "iPOn6DinuVyLY17YM9mKuPofV08", "7V0Ebks0GgpKvQ7QbLAIdX5dos4", "5rhTDKUhPYvpdQIijFIs5VoWsON", "1g0dhYtq4irTY1GPXvft6k4YLjm",
    "sfQtVlIHljToOwYjhe21KPGzZWK", "rzpHPSEgPTpRs8EHbygwsOw7jC0",
).map { "https://image.tmdb.org/t/p/w342/$it.jpg" }

@Composable
private fun SetupBackdrop() {
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Row(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.46f).alpha(0.07f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Wall.chunked(3).forEachIndexed { i, column -> PosterColumn(column, 10.dp, 8.dp, 1, up = i == 0, moving = false, Modifier.weight(1f)) }
        }
        val page = HarborColors.Canvas
        val start = LocalLayoutDirection.current == LayoutDirection.Ltr
        Box(
            Modifier.fillMaxSize().drawBehind {
                val stops = arrayOf(0.34f to page, 0.58f to page.copy(alpha = 0.88f), 1f to page.copy(alpha = 0.62f))
                drawRect(
                    Brush.linearGradient(
                        *stops, start = Offset(if (start) 0f else size.width, 0f), end = Offset(if (start) size.width else 0f, size.height * 0.18f),
                    ),
                )
            },
        )
    }
}

/**
 * bp-onboarding-frame.tsx: the progress bars, the question at the left with what it is about, the choices at the
 * right, and the actions along the bottom. [step] is null on a page that isn't one of the steps. The heading and
 * the actions make way while the keyboard is up.
 */
@Composable
internal fun SetupTvFrame(
    step: Int?,
    steps: List<Int>,
    /** Where the remote lands coming down from the choices: going on, never "Skip setup" because it was nearer. */
    railFocus: FocusRequester,
    eyebrow: String,
    headline: String,
    body: String,
    typing: Boolean = false,
    mark: Int? = null,
    aside: (@Composable ColumnScope.() -> Unit)? = null,
    rail: @Composable RowScope.() -> Unit,
    decision: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(HarborColors.Canvas)) {
        SetupBackdrop()
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = TvInsets.Gutter)) {
            if (!typing) Column(Modifier.padding(top = maxOf(28.dp, TvInsets.SafeY + 8.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step != null) SetupProgressBars(steps.indexOf(step), steps.size)
                Text(I18n.tr(eyebrow).uppercase(), color = HarborColors.InkMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.2.sp)
            }
            Row(Modifier.weight(1f).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                Column(Modifier.fillMaxWidth(0.36f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            headline, color = HarborColors.Ink, fontSize = 28.sp, lineHeight = 31.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                            fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), modifier = Modifier.weight(1f, fill = false),
                        )
                        mark?.let {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(HarborColors.Elevated).border(1.dp, HarborColors.Ink.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.Image(painterResource(it), null, Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)))
                            }
                        }
                    }
                    Text(body, color = HarborColors.InkSubtle, fontSize = 14.sp, lineHeight = 21.sp)
                    aside?.invoke(this)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = decision,
                )
            }
            if (!typing) Row(
                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = maxOf(28.dp, TvInsets.SafeY + 8.dp)),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                HarborWordmark(24, Modifier.alpha(0.4f))
                Spacer(Modifier.weight(1f))
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                Row(
                    Modifier.focusProperties { enter = { railFocus } }.focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = rail,
                )
            }
        }
    }
}

@Composable
private fun SetupProgressBars(at: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            val width by animateDpAsState(if (i == at) 32.dp else 15.dp, tween(240), label = "setup-bar")
            val ink by animateColorAsState(HarborColors.Ink.copy(alpha = if (i == at) 1f else if (i < at) 0.42f else 0.12f), tween(240), label = "setup-ink")
            Box(Modifier.width(width).height(3.dp).clip(RoundedCornerShape(50)).background(ink))
        }
    }
}

/** One of the bottom row's actions. Only the one under the remote is filled, so there is never a second pill to mistake for it. */
@Composable
internal fun SetupRailButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.height(40.dp).clip(shape)
            .background(if (focused) HarborColors.Ink else HarborColors.Ink.copy(alpha = if (primary) 0.16f else 0.06f))
            .border(1.dp, if (focused || primary) Color.Transparent else HarborColors.Ink.copy(alpha = 0.18f), shape)
            // Stays in reach while it saves: a disabled button would drop the ring.
            .clickable(source, null, role = Role.Button) { if (enabled) onClick() }.padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (focused) HarborColors.Canvas else HarborColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
}
