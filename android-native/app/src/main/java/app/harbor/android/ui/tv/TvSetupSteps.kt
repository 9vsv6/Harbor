package app.harbor.android.ui.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.harbor.android.R
import app.harbor.android.data.Languages
import app.harbor.android.data.Meta
import app.harbor.android.data.Net
import app.harbor.android.data.PhoneSetup
import app.harbor.android.data.Repository
import app.harbor.android.data.StreamingServices
import app.harbor.android.data.TasteStore
import app.harbor.android.data.TasteTitles
import app.harbor.android.data.TvSetupStep
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.i18n.UiLanguage
import app.harbor.android.i18n.UiLanguages
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.HarborDisplay
import app.harbor.android.ui.HarborFonts
import app.harbor.android.ui.ImdbBadge
import app.harbor.android.ui.maskEmail
import app.harbor.android.ui.rememberHarborAuth
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val IMAGES = "https://image.tmdb.org/t/p"
private const val HERO = "$IMAGES/w780/eGX66zonvc4bXg3rM08RUxdYSDx.jpg"
private val Posters = listOf(
    "iPOn6DinuVyLY17YM9mKuPofV08", "7V0Ebks0GgpKvQ7QbLAIdX5dos4", "1g0dhYtq4irTY1GPXvft6k4YLjm", "rzpHPSEgPTpRs8EHbygwsOw7jC0", "sfQtVlIHljToOwYjhe21KPGzZWK",
).map { "$IMAGES/w342/$it.jpg" }

/** --bp-live: what is on, signed in or picked. */
private val Live = Color(0xFF4ADE80)

private fun fill(template: String, vararg values: Pair<String, Any>): String =
    values.fold(I18n.tr(template)) { text, (name, value) -> text.replace("{$name}", "$value") }

@Composable
internal fun ColumnScope.SetupStepBody(repository: Repository, step: Int, host: SetupHost) = when (step) {
    TvSetupStep.LANGUAGE -> LanguageStep(repository, host)
    TvSetupStep.PHONE -> PhoneStep(repository, host)
    TvSetupStep.HARBOR -> HarborStep(repository, host)
    TvSetupStep.STREMIO -> StremioStep(repository, host)
    TvSetupStep.TMDB -> TmdbStep(repository, host)
    TvSetupStep.LAYOUT -> LayoutStep(repository, host)
    TvSetupStep.STREAMING -> StreamingStep(repository, host)
    TvSetupStep.SUBTITLES -> SubtitleStep(repository, host)
    TvSetupStep.TASTE -> TasteStep(repository, host)
    else -> DoneStep(repository, host)
}

// ---- Pieces the questions share (bp-step-parts.tsx) ----

/** The choices, scrolling when there are more than fit, with room at the edges for the ring. */
@Composable
private fun ColumnScope.Choices(bottom: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(u(5f)),
    verticalArrangement = Arrangement.spacedBy(u(6.5f), if (bottom) Alignment.CenterVertically else Alignment.Top), content = content,
)

/** One thing to choose: a panel with an edge, glass once chosen, white with dark letters under the ring. */
@Composable
private fun Chip(
    modifier: Modifier, on: Boolean, padding: PaddingValues, name: String? = null, radius: Float = 8f, onClick: () -> Unit,
    content: @Composable RowScope.(ink: Color, focused: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(radius))
    Row(
        modifier.clip(shape).background(if (focused) HarborColors.Ink else if (on) HarborColors.Ink.copy(alpha = 0.12f) else Panel)
            .border(1.dp, if (focused || on) Color.Transparent else HarborColors.Ink.copy(alpha = 0.11f), shape)
            .semantics { selected = on; name?.let { contentDescription = I18n.tr(it) } }
            .clickable(source, null, onClick = onClick).padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(if (focused) HarborColors.Canvas else HarborColors.Ink, focused) }
}

@Composable
private fun Tick(on: Boolean, size: Float = 19.4f) = Box(
    Modifier.size(u(size)).clip(RoundedCornerShape(50)).background(if (on) Live.copy(alpha = 0.22f) else HarborColors.Elevated), contentAlignment = Alignment.Center,
) { if (on) Icon(Icons.Rounded.Check, null, tint = Live, modifier = Modifier.size(u(size * 0.56f))) }

/** A quiet line under the choices: counts, reasons, and what went wrong. */
@Composable
private fun Note(text: String, alert: Boolean = false) =
    Text(text, color = if (alert) HarborColors.Ink else HarborColors.InkSubtle, fontSize = s(8.9f), lineHeight = s(14f), fontWeight = FontWeight.Medium)

/** A step that has its answer says whose it is, never the secret. */
@Composable
private fun Confirmed(title: String, detail: String? = null) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(u(8f))).background(Panel).border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), RoundedCornerShape(u(8f)))
        .padding(horizontal = u(16f), vertical = u(11f)),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(14f)),
) {
    Tick(true)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u(2f))) {
        Text(title, color = HarborColors.Ink, fontSize = s(11.9f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        detail?.let { Text(it, color = HarborColors.InkSubtle, fontSize = s(9.2f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** What the frame shows under the question at the left, for as long as this step is up. */
@Composable
private fun Aside(host: SetupHost, content: @Composable ColumnScope.() -> Unit) = SideEffect { if (host.aside == null) host.aside = content }

@Composable
private fun Art(url: String, modifier: Modifier, alpha: Float = 1f) = AsyncImage(url, null, contentScale = ContentScale.Crop, alpha = alpha, modifier = modifier)

private fun flagUrl(code: String): String? = FlagFiles[code]?.let { "file:///android_asset/flags/$it.svg" }

/** Harbor's own flag drawings (components/flag.tsx), by language. */
private val FlagFiles = mapOf(
    "en" to "eng", "es" to "spa", "fr" to "fra", "de" to "deu", "it" to "ita", "ja" to "jpn", "ko" to "kor", "zh" to "zho", "ru" to "rus", "pt" to "prt", "pt-br" to "bra",
    "ar" to "ara", "hi" to "hin", "th" to "tha", "vi" to "vie", "tr" to "tur", "pl" to "pol", "nl" to "nld", "sv" to "swe", "no" to "nor", "da" to "dan", "fi" to "fin",
    "he" to "heb", "cs" to "ces", "hu" to "hun", "ro" to "ron", "uk" to "ukr",
)

/** A language's flag: Harbor's drawing, else the system's own. */
@Composable
private fun Flag(code: String, modifier: Modifier) {
    val url = flagUrl(code)
    if (url != null) Art(url, modifier)
    else Box(modifier, contentAlignment = Alignment.Center) { androidx.compose.material3.Text(Languages.of(code).flag, fontSize = s(12f)) }
}

// ---- 1. Language ----

@Composable
private fun ColumnScope.LanguageStep(repository: Repository, host: SetupHost) {
    val settings by repository.settings.collectAsState()
    val opened = remember { settings.appLanguage }
    Choices {
        UiLanguages.all.forEach { lang ->
            val on = settings.appLanguage == lang.code
            Chip(
                Modifier.fillMaxWidth().then(if (lang.code == opened) Modifier.focusRequester(host.first) else Modifier), on,
                PaddingValues(horizontal = u(14.4f), vertical = u(8.6f)), onClick = {
                    repository.updateSettings { it.copy(appLanguage = lang.code) }
                    host.goOn()
                },
            ) { ink, _ ->
                RoundFlag(lang, on)
                Column(Modifier.padding(start = u(12.5f)).weight(1f), verticalArrangement = Arrangement.spacedBy(u(1.8f))) {
                    NameText(lang.native, color = ink, fontSize = s(13f), lineHeight = s(16f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(lang.name, color = ink.copy(alpha = 0.65f), fontSize = s(8.9f), fontWeight = FontWeight.Medium, maxLines = 1)
                }
                NameText(lang.greeting, color = ink.copy(alpha = 0.6f), fontSize = s(11.9f), fontWeight = FontWeight.Medium, fontFamily = if (lang.rtl) null else HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 1)
            }
        }
    }
}

private val UpperHalf = GenericShape { size, _ -> moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); close() }

/** Portuguese is spoken under two flags, so it wears both. */
@Composable
private fun RoundFlag(lang: UiLanguage, on: Boolean) = Box(Modifier.size(u(27f)).clip(RoundedCornerShape(50)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
    if (lang.code == "pt") {
        Flag("pt", Modifier.fillMaxSize())
        Flag("pt-br", Modifier.fillMaxSize().clip(UpperHalf))
    } else Flag(lang.code, Modifier.fillMaxSize())
    if (on) Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(u(13f))) }
}

// ---- 2. Your phone ----

@Composable
private fun ColumnScope.PhoneStep(repository: Repository, host: SetupHost) {
    val context = LocalContext.current
    val offer by PhoneSetup.offer.collectAsState()
    val tmdb by repository.tmdbKey.collectAsState()
    val account by repository.account.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    val o = offer
    LaunchedEffect(o?.received) { host.satisfied = o?.received == true }
    LaunchedEffect(o != null) {
        host.extra = if (o == null) null else "Show a new code" to {
            PhoneSetup.stopReceiving()
            PhoneSetup.startReceiving(context) { backup -> repository.importBackup(backup) }
        }
    }
    Choices(bottom = true) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(17f))) {
            val live = o?.link?.takeIf { !o.expired && !o.lockedOut }
            Box(Modifier.size(u(110f)).clip(RoundedCornerShape(u(8f))).background(if (live != null) Color.White else Panel), contentAlignment = Alignment.Center) {
                val qr = remember(live) { live?.let { qrBitmap(it, 512) } }
                if (qr != null) Image(qr, I18n.tr("Setup QR code"), Modifier.fillMaxSize().padding(u(9f)))
                else Icon(Icons.Rounded.Smartphone, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(u(19f)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(u(6f))) {
                if (o != null) NameText(o.code, color = HarborColors.Ink, fontSize = s(19f), fontWeight = FontWeight.SemiBold, letterSpacing = s(1.1f), fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair))
                else Text("Getting a code ready…", color = HarborColors.InkSubtle, fontSize = s(8.1f), fontWeight = FontWeight.SemiBold)
                o?.host?.let {
                    Text("This TV: $it", color = HarborColors.Ink, fontSize = s(7.5f), fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(u(5f))).background(HarborColors.Elevated).padding(horizontal = u(9.6f), vertical = u(4.5f)))
                }
            }
        }
        Row(Modifier.padding(top = u(4f)), horizontalArrangement = Arrangement.spacedBy(u(14f)), verticalAlignment = Alignment.CenterVertically) {
            listOf(
                (tmdb != null) to if (tmdb != null) "TMDB connected" else "Artwork and rows",
                (account != null) to if (account != null) "Stremio library signed in" else "Your Stremio library",
                (harbor != null) to if (harbor != null) "Harbor account signed in" else "A Harbor account",
            ).forEach { (on, line) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(6f))) {
                    Tick(on, 16f)
                    Text(line, color = if (on) HarborColors.Ink else HarborColors.InkSubtle, fontSize = s(8.1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        Note(
            when {
                o == null -> "If nothing works, everything here can be done on the TV itself."
                o.received -> "All set. Everything below came over from your phone."
                o.lockedOut -> "Too many wrong codes. Show a new code to try again."
                o.expired -> "The code expired. Show a new one to try again."
                o.applyFailed -> "The setup could not be restored. Show a new code to try again."
                o.link == null -> "Connect the TV to your home network to set it up from a phone."
                else -> "Scan with your phone, or open Harbor on it and choose Send to a TV. Your phone's sign-ins and settings come over the home network."
            },
            alert = o != null && (o.lockedOut || o.expired || o.applyFailed || o.link == null),
        )
    }
}

// ---- 3 to 5. Harbor account, library, TMDB ----

/**
 * A field to type into with the keys under it. The ring only chooses it; OK goes down to those keys, so the TV's
 * own keyboard never opens over them. A keyboard plugged into the TV types straight in.
 */
@Composable
private fun Field(
    label: String, value: String, placeholder: String, active: Boolean, keys: FocusRequester, focus: FocusRequester? = null, secret: Boolean = false,
    onFocus: () -> Unit, onChange: (String) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val own = focus ?: remember { FocusRequester() }
    val shape = RoundedCornerShape(u(8f))
    Column(verticalArrangement = Arrangement.spacedBy(u(3.5f))) {
        Text(I18n.tr(label).uppercase(I18n.locale), color = HarborColors.InkSubtle, fontSize = s(7.8f), fontWeight = FontWeight.Bold, letterSpacing = s(1.2f))
        Box(
            Modifier.fillMaxWidth().height(u(34.5f)).focusRequester(own).onFocusChanged { if (it.isFocused) onFocus() }
                .onPreviewKeyEvent { event ->
                    val sign = event.nativeKeyEvent.unicodeChar
                    when {
                        event.type != KeyEventType.KeyDown -> false
                        event.key == Key.Backspace -> { onChange(value.dropLast(1)); true }
                        sign >= 32 -> { onChange(value + String(Character.toChars(sign))); true }
                        else -> false
                    }
                }
                .clip(shape).background(Panel).border(if (focused) 2.dp else 1.dp, if (focused || active) FocusStroke else Edge2, shape)
                .clickable(source, null) { runCatching { keys.requestFocus() } }.padding(horizontal = u(13.4f)),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text(placeholder, color = HarborColors.InkSubtle, fontSize = s(12.4f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            else NameText(if (secret) "•".repeat(value.length) else value, color = HarborColors.Ink, fontSize = s(12.4f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private val Lower = listOf("1234567890", "qwertyuiop", "asdfghjkl.", "zxcvbnm@-_")
private val Symbols = listOf("!#$%^&*()+", "=/\\|~`°£€:", ";\"?<>[]{},", "éèáàöüñçåø")

/** bp-onboard-keyboard.tsx: small and capital letters and signs, for sign-ins. Its places stay the same in every language. */
@Composable
private fun Keys(first: FocusRequester, onEdit: ((String) -> String) -> Unit) {
    var capitals by remember { mutableStateOf(false) }
    var signs by remember { mutableStateOf(false) }
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.padding(top = u(2f)), verticalArrangement = Arrangement.spacedBy(u(3.8f))) {
            (if (signs) Symbols else Lower).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(u(4.3f))) {
                    row.forEachIndexed { i, c ->
                        val text = if (capitals && !signs) c.uppercase() else c.toString()
                        KeyCap(Modifier.weight(1f).then(if (r == 1 && i == 0) Modifier.focusRequester(first) else Modifier), text) { onEdit { it + text } }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(u(4.3f))) {
                KeyCap(Modifier.weight(2f), "Shift", Icons.Rounded.KeyboardCapslock, on = capitals && !signs) { capitals = signs || !capitals; signs = false }
                KeyCap(Modifier.weight(2f), if (signs) "abc" else "?#+") { signs = !signs; capitals = false }
                KeyCap(Modifier.weight(5f), "Space", Icons.Rounded.SpaceBar) { onEdit { "$it " } }
                KeyCap(Modifier.weight(2f), "Backspace", Icons.AutoMirrored.Rounded.Backspace) { onEdit { it.dropLast(1) } }
                KeyCap(Modifier.weight(2f), "Clear", Icons.Rounded.Close) { onEdit { "" } }
            }
        }
    }
}

@Composable
private fun KeyCap(modifier: Modifier, label: String, icon: ImageVector? = null, on: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(u(5f))
    val ink = if (focused) HarborColors.Canvas else HarborColors.Ink
    Box(
        modifier.height(u(27f)).clip(shape).background(if (focused) HarborColors.Ink else if (on) SetupOn else HarborColors.Elevated)
            .border(1.dp, if (focused || on) Color.Transparent else HarborColors.Ink.copy(alpha = 0.11f), shape)
            .clickable(source, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, label, tint = ink, modifier = Modifier.size(u(11.5f)))
        else NameText(label, color = ink, fontSize = s(11.3f), fontWeight = FontWeight.SemiBold)
    }
}

/** Two key presses can land before the screen is drawn again, and neither may be lost. */
@Composable
private fun rememberEdits(value: () -> String, write: (String) -> Unit): ((String) -> String) -> Unit = { edit -> write(edit(value())) }

@Composable
private fun ColumnScope.HarborStep(repository: Repository, host: SetupHost) {
    val harbor by repository.accounts.harbor.collectAsState()
    val restoring by repository.profileSync.restoring.collectAsState()
    val form = rememberHarborAuth(repository, "signin") {}
    var secret by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    fun submit() { tried = true; form.submit() }
    SideEffect {
        host.satisfied = harbor != null
        // With something typed, the main button signs in and stays; empty fields mean going on without.
        host.guard = if (harbor != null || form.username.isEmpty() && form.password.isEmpty()) null else ({ submit(); false })
    }
    Choices {
        harbor?.let { session ->
            val name = session.user?.let { u -> u.handle?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: u.username }
            Confirmed(if (name != null) I18n.with("Signed in as {name}", name) else "Harbor account signed in", if (restoring) "Syncing…" else null)
            return@Choices
        }
        val keys = remember { FocusRequester() }
        Field("Username", form.username, "Username", !secret, keys, host.first, onFocus = { secret = false }, onChange = form::typeUsername)
        Field("Password", form.password, "Password", secret, keys, secret = true, onFocus = { secret = true }, onChange = form::typePassword)
        Row { SetupAction(if (form.busy) "Signing in…" else "Sign in", solid = true, enabled = !form.busy && form.trimmed.isNotEmpty() && form.password.isNotEmpty(), onClick = ::submit) }
        (form.error ?: "3 to 24 letters, numbers, or underscores.".takeIf { tried && form.trimmed.isNotEmpty() && !form.usernameOk })?.let { Note(it, alert = true) }
        Keys(keys, rememberEdits({ if (secret) form.password else form.username }) { if (secret) form.typePassword(it) else form.typeUsername(it) })
    }
}

@Composable
private fun ColumnScope.StremioStep(repository: Repository, host: SetupHost) {
    val account by repository.account.collectAsState()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    suspend fun signIn(): Boolean {
        if (email.isBlank() || password.isEmpty() || busy) return false
        busy = true
        error = null
        return try { repository.signIn(email.trim(), password); password = ""; true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = (e as? app.harbor.android.data.StremioException)?.message ?: "That did not work. Check your details."; false }
        finally { busy = false }
    }
    fun submit() { scope.launch { signIn() } }
    SideEffect {
        host.satisfied = account != null
        host.guard = if (account != null || email.isBlank() || password.isEmpty()) null else ({ signIn() })
    }
    Aside(host) { StremioAside() }
    Choices {
        account?.let {
            Confirmed(if (it.email.isBlank()) "Stremio library signed in" else I18n.with("Signed in as {name}", maskEmail(it.email)))
            return@Choices
        }
        val keys = remember { FocusRequester() }
        Field("Email", email, "you@example.com", !secret, keys, host.first, onFocus = { secret = false }, onChange = { email = it.take(120); error = null })
        Field("Password", password, "Your Stremio password", secret, keys, secret = true, onFocus = { secret = true }, onChange = { password = it.take(120); error = null })
        Row { SetupAction(if (busy) "Signing in…" else "Sign in", solid = true, enabled = !busy && email.isNotBlank() && password.isNotEmpty(), onClick = ::submit) }
        Note(error ?: "Skip this and Harbor still works. Your library just stays local.", alert = error != null)
        Keys(keys, rememberEdits({ if (secret) password else email }) { error = null; if (secret) password = it.take(120) else email = it.take(120) })
    }
}

@Composable
private fun StremioAside() = Column(Modifier.padding(bottom = u(12f)), verticalArrangement = Arrangement.spacedBy(u(10.8f))) {
    Image(painterResource(R.drawable.setup_stremio_wordmark), null, Modifier.height(u(21.6f)), alpha = 0.45f)
    Box {
        Row(Modifier.padding(start = u(63f), bottom = u(13.5f)), horizontalArrangement = Arrangement.spacedBy(u(7.7f))) {
            Posters.take(3).forEachIndexed { i, url ->
                Art(url, Modifier.width(u(46f)).aspectRatio(2f / 3f).graphicsLayer { rotationZ = (i - 1) * 1.5f }.clip(RoundedCornerShape(u(5f))).background(HarborColors.Elevated), alpha = 0.78f)
            }
        }
        Image(painterResource(R.drawable.setup_streemur), null, Modifier.align(Alignment.BottomStart).height(u(73f)))
    }
    Text(
        "Harbor is an independent client. It is not affiliated with or endorsed by Stremio.",
        color = HarborColors.InkSubtle, fontSize = s(6.8f), lineHeight = s(10.8f), fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = u(220f)),
    )
}

@Composable
private fun ColumnScope.TmdbStep(repository: Repository, host: SetupHost) {
    val saved by repository.tmdbKey.collectAsState()
    var draft by remember { mutableStateOf("") }
    var changing by remember { mutableStateOf(false) }
    var check by remember { mutableStateOf("idle") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val entering = saved == null || changing
    suspend fun verify(sure: Boolean = false): Boolean {
        if (draft.isBlank() || check == "checking") return false
        check = "checking"
        return try {
            repository.setTmdbKey(draft, verify = !sure)
            check = "idle"; changing = false; draft = ""
            true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { check = if ((e as? Net.HttpError)?.code in 400..499) "rejected" else "unreachable"; false }
    }
    SideEffect {
        host.satisfied = !entering
        host.guard = if (!entering || draft.isBlank()) null else ({ verify() })
    }
    Aside(host) { TmdbAside() }
    Choices {
        if (!entering) {
            Confirmed("TMDB connected")
            Row { SetupAction("Use a different key", solid = false) { check = "idle"; draft = ""; changing = true } }
            return@Choices
        }
        val keys = remember { FocusRequester() }
        Field("TMDB API key, v3 auth", draft, "32 characters", check != "rejected" && check != "unreachable", keys, host.first, onFocus = {}, onChange = { draft = it.trim().take(300); check = "idle" })
        Row(horizontalArrangement = Arrangement.spacedBy(u(8.6f))) {
            SetupAction(if (check == "checking") "Checking…" else "Verify key", solid = true, enabled = draft.isNotBlank() && check != "checking") { scope.launch { verify() } }
            // A TV on a network that blocks TMDB can still hold a good key.
            if (check == "unreachable" && draft.isNotBlank()) SetupAction("Save it anyway", solid = false) { scope.launch { verify(sure = true) } }
            if (saved != null) SetupAction("Keep the key I have", solid = false) { changing = false }
        }
        Note(
            when {
                check == "rejected" -> "TMDB did not accept that key. Check you copied the v3 key, not the read access token."
                check == "unreachable" -> "Could not reach TMDB from this TV. You can save the key without checking it."
                draft.length > 32 -> fill("{n} characters", "n" to draft.length)
                draft.isNotEmpty() -> fill("{n} of {len} characters", "n" to draft.length, "len" to 32)
                else -> "Skip this and Harbor runs on Cinemeta. You just see fewer rows."
            },
            alert = check == "rejected" || check == "unreachable",
        )
        Keys(keys, rememberEdits({ draft }) { draft = it.trim().take(300); check = "idle" })
    }
}

private val Cast = listOf(
    "yoQxpUPt3le9zY4Sab3g2ANy4CE" to "David Corenswet", "piB7t3ykZaylYTRoyK46FknyF2p" to "Rachel Brosnahan",
    "pXm8GWTm9eIA8pUGOjvmYjlxamu" to "Nicholas Hoult", "dt8yMyycDlzxkjhmuuJJ4tXDbp4" to "Edi Gathegi",
)

@Composable
private fun TmdbAside() = Column(Modifier.fillMaxWidth(0.86f).padding(bottom = u(12f)), verticalArrangement = Arrangement.spacedBy(u(8f))) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(u(8f))).background(HarborColors.Elevated).border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), RoundedCornerShape(u(8f)))) {
        Art(HERO, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.38f to Color.Transparent, 1f to Void)))
        AsyncImage("$IMAGES/w300/7gQc9y2EORn9pZhGtAEdlEbpcpz.png", null, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart, modifier = Modifier.align(Alignment.BottomStart).padding(u(14f)).width(u(130f)).height(u(44f)))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(u(6.7f))) {
        Cast.forEach { (path, name) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(u(3f))) {
                Art("$IMAGES/w185/$path.jpg", Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(u(5f))).background(HarborColors.Elevated))
                NameText(name, color = HarborColors.InkSubtle, fontSize = s(5.8f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---- 6. Home ----

@Composable
private fun ColumnScope.LayoutStep(repository: Repository, host: SetupHost) {
    val settings by repository.settings.collectAsState()
    val classic = settings.homeGroup.tvClassicHome
    val opened = remember { classic }
    Aside(host) {
        val now by repository.settings.collectAsState()
        LayoutPreview(now.homeGroup.tvClassicHome)
    }
    Choices {
        Row(horizontalArrangement = Arrangement.spacedBy(u(12.5f))) {
            listOf(
                Triple(false, "Harbor", "A hero up top, then Top 10, Trending, In Theaters and your service rows."),
                Triple(true, "Classic", "Continue Watching first, then your addon catalogs in install order."),
            ).forEach { (id, name, line) ->
                Chip(
                    Modifier.weight(1f).then(if (id == opened) Modifier.focusRequester(host.first) else Modifier), classic == id, PaddingValues(u(13.4f)),
                    onClick = {
                        repository.updateSettings { it.copy(homeGroup = it.homeGroup.copy(tvClassicHome = id)) }
                        host.goOn()
                    },
                ) { ink, _ ->
                    Column(verticalArrangement = Arrangement.spacedBy(u(7f))) {
                        Sketch(id)
                        if (id) Text(name, color = ink, fontSize = s(11.9f), fontWeight = FontWeight.SemiBold) else NameText(name, color = ink, fontSize = s(11.9f), fontWeight = FontWeight.SemiBold)
                        Text(line, color = ink.copy(alpha = 0.62f), fontSize = s(8.9f), lineHeight = s(14f), minLines = 3)
                    }
                }
            }
        }
    }
}

/** A drawing of each Home, not a picture of it. */
@Composable
private fun Sketch(classic: Boolean) = Column(
    Modifier.fillMaxWidth().height(u(75.6f)).clip(RoundedCornerShape(u(5f))).background(Void).padding(u(7f)), verticalArrangement = Arrangement.spacedBy(u(3.2f)),
) {
    @Composable fun Bar(width: Float) = Box(Modifier.fillMaxWidth(width).height(u(4.5f)).clip(RoundedCornerShape(2.dp)).background(HarborColors.Elevated))
    @Composable fun ColumnScope.Cells(count: Int, weight: Float) = Row(Modifier.weight(weight), horizontalArrangement = Arrangement.spacedBy(u(3.5f))) {
        repeat(count) { Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(HarborColors.Elevated)) }
    }
    if (classic) { Bar(0.34f); Cells(4, 1f); Bar(0.26f); Cells(7, 1f) }
    else { Box(Modifier.weight(44f).fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(SetupOn)); Cells(7, 26f); Cells(7, 26f) }
}

@Composable
private fun LayoutPreview(classic: Boolean) = Row(Modifier.padding(bottom = u(16f)), horizontalArrangement = Arrangement.spacedBy(u(10.5f))) {
    @Composable fun Strip(posters: List<String>) = Row(horizontalArrangement = Arrangement.spacedBy(u(3.8f))) {
        posters.forEach { Art(it, Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(2.dp)).background(HarborColors.Elevated)) }
    }
    @Composable fun Line(width: Float) = Box(Modifier.fillMaxWidth(width).height(u(2.7f)).clip(RoundedCornerShape(50)).background(HarborColors.Ink.copy(alpha = 0.45f)))
    listOf(false, true).forEach { id ->
        val on = id == classic
        Column(
            Modifier.weight(1f).height(u(118f)).alpha(if (on) 1f else 0.34f).clip(RoundedCornerShape(u(5f))).background(Panel)
                .border(if (on) 2.dp else 0.dp, if (on) FocusStroke else Color.Transparent, RoundedCornerShape(u(5f))).padding(u(5f)),
            verticalArrangement = Arrangement.spacedBy(u(3.5f)),
        ) {
            if (id) { Line(0.42f); Strip(Posters.take(4)); Line(0.32f); Strip(Posters.drop(1)) }
            else {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 7f).clip(RoundedCornerShape(2.dp)).background(HarborColors.Elevated)) {
                    Art(HERO, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.38f to Color.Transparent, 1f to Void)))
                    Box(Modifier.align(Alignment.BottomStart).padding(u(5f)).fillMaxWidth(0.4f).height(u(6f)).clip(RoundedCornerShape(1.dp)).background(HarborColors.Ink.copy(alpha = 0.85f)))
                }
                Strip(Posters.take(4))
            }
        }
    }
}

// ---- 7. Streaming services ----

@Composable
private fun ColumnScope.StreamingStep(repository: Repository, host: SetupHost) {
    val settings by repository.settings.collectAsState()
    val tmdb by repository.tmdbKey.collectAsState()
    Choices {
        StreamingServices.all.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(u(8.6f))) {
                row.forEachIndexed { i, svc ->
                    val on = StreamingServices.isOn(settings, svc)
                    val source = remember { MutableInteractionSource() }
                    val focused by source.collectIsFocusedAsState()
                    val shape = RoundedCornerShape(u(8f))
                    Box(
                        Modifier.weight(1f).height(u(44f)).then(if (r + i == 0) Modifier.focusRequester(host.first) else Modifier)
                            .alpha(if (on || focused) 1f else 0.45f).clip(shape).background(if (focused) HarborColors.Ink else if (on) HarborColors.Elevated else Panel)
                            .border(1.dp, if (focused) Color.Transparent else if (on) Edge2 else HarborColors.Ink.copy(alpha = 0.11f), shape)
                            .semantics { selected = on; contentDescription = svc.name }
                            .clickable(source, null) {
                                repository.updateSettings { st -> st.copy(streaming = st.streaming + (svc.key to !StreamingServices.isOn(st, svc))) }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            "file:///android_asset/${svc.logo}", null, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(if (focused) HarborColors.Canvas else Color.White),
                            modifier = Modifier.padding(horizontal = u(11f)).height(u(15f)).fillMaxWidth(),
                        )
                        if (!on) Text(
                            I18n.tr("Off").uppercase(I18n.locale), color = HarborColors.InkSubtle, fontSize = s(6.3f), fontWeight = FontWeight.Bold, letterSpacing = s(0.7f),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(end = u(4f), bottom = u(3f)).clip(RoundedCornerShape(50)).background(Void).padding(horizontal = u(5f), vertical = u(1f)),
                        )
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Note(if (tmdb != null) "${StreamingServices.enabled(settings).size} on" else "These rows need a TMDB key before they show anything.")
    }
}

// ---- 8. Subtitles ----

@Composable
private fun ColumnScope.SubtitleStep(repository: Repository, host: SetupHost) {
    val settings by repository.settings.collectAsState()
    val prefs by repository.playerPrefs.collectAsState()
    fun order(): List<String> = (listOf(repository.playerPrefs.value.subLanguage) + repository.settings.value.subtitleFallbacks).filter { it.isNotEmpty() }.distinct()
    val picked = remember(prefs.subLanguage, settings.subtitleFallbacks) { order() }
    val options = remember {
        val common = Languages.all.filter { it.code != "es-419" }.take(24)
        common + picked.filter { code -> common.none { it.code == code } }.map(Languages::of)
    }
    fun toggle(code: String) {
        val next = order().let { if (code in it) it - code else it + code }
        repository.updatePlayerPrefs { it.copy(subLanguage = next.firstOrNull().orEmpty()) }
        repository.updateSettings { it.copy(subtitleFallbacks = next.drop(1), subtitlesOffByDefault = next.isEmpty()) }
    }
    Aside(host) {
        val main by repository.playerPrefs.collectAsState()
        val more by repository.settings.collectAsState()
        SubtitlePreview((listOf(main.subLanguage) + more.subtitleFallbacks).filter { it.isNotEmpty() }.distinct())
    }
    Choices {
        options.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(u(7.7f))) {
                row.forEachIndexed { i, lang ->
                    val at = picked.indexOf(lang.code)
                    Chip(
                        Modifier.weight(1f).height(u(34.5f)).then(if (r + i == 0) Modifier.focusRequester(host.first) else Modifier), at >= 0,
                        PaddingValues(horizontal = u(9.6f)), onClick = { toggle(lang.code) },
                    ) { ink, _ ->
                        Flag(lang.code, Modifier.width(u(15f)).height(u(10f)).clip(RoundedCornerShape(1.dp)))
                        Text(lang.name, color = ink, fontSize = s(9.4f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = u(6.7f)).weight(1f))
                        if (at >= 0) Box(Modifier.size(u(14.5f)).clip(RoundedCornerShape(50)).background(Void), contentAlignment = Alignment.Center) {
                            NameText("${at + 1}", color = HarborColors.Ink, fontSize = s(8.1f), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Note(
            if (picked.isEmpty()) "Nothing selected. Harbor will not load a subtitle on its own."
            else fill("In order: {list}", "list" to picked.joinToString(", ") { I18n.tr(Languages.of(it).name) }),
        )
    }
}

@Composable
private fun SubtitlePreview(languages: List<String>) = Column(Modifier.padding(bottom = u(16f)), verticalArrangement = Arrangement.spacedBy(u(9f))) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(u(8f))).background(HarborColors.Elevated).border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), RoundedCornerShape(u(8f)))) {
        Art(HERO, Modifier.fillMaxSize(), alpha = 0.7f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.54f to Color.Transparent, 1f to Void)))
        Text("This is how a subtitle will look.", color = HarborColors.Ink, fontSize = s(8.5f), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = u(20f), vertical = u(15f)))
    }
    if (languages.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(u(5.8f))) {
        languages.take(6).forEachIndexed { i, code ->
            Box(Modifier.size(u(22f)).clip(RoundedCornerShape(50)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                Flag(code, Modifier.fillMaxSize())
                if (i == 0) Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.62f)), contentAlignment = Alignment.Center) { NameText("1", color = HarborColors.Ink, fontSize = s(6.5f), fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ---- 9. Taste ----

private const val PICKS = 5

@Composable
private fun ColumnScope.TasteStep(repository: Repository, host: SetupHost) {
    val context = LocalContext.current
    val key by repository.tmdbKey.collectAsState()
    val store = remember { TasteStore(context, repository.profileKey("taste")) }
    var book by remember { mutableStateOf(store.load()) }
    val items by produceState<List<Meta>?>(null, key) { value = TasteTitles.load(key, repository.metaAddons()) }
    var over by remember { mutableStateOf<Meta?>(null) }
    val titles = items
    LaunchedEffect(titles != null) { if (!titles.isNullOrEmpty()) host.ready++ }
    Aside(host) { (over ?: items?.firstOrNull())?.let { TasteDetail(it) } }
    if (titles.isNullOrEmpty()) return Choices {
        if (titles == null) Row(horizontalArrangement = Arrangement.spacedBy(u(5.8f))) { repeat(6) { Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(RoundedCornerShape(u(5f))).background(Panel)) } }
        Note(if (titles == null) "Finding titles…" else "No picks loaded. TMDB might be unreachable.")
    }
    val count = titles.count { it.id in book.liked }
    val full = count >= PICKS
    BoxWithConstraints(Modifier.weight(1f)) {
        val gap = u(7.7f)
        val width = (maxWidth - u(16f) - gap * 5) / 6
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = u(8f), vertical = u(14f)), verticalArrangement = Arrangement.spacedBy(gap)) {
            itemsIndexed(titles.chunked(6), key = { _, row -> row.first().id }) { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEachIndexed { i, meta ->
                        val on = meta.id in book.liked
                        Box(Modifier.alpha(if (!on && full) 0.4f else 1f).semantics { selected = on; contentDescription = meta.name }) {
                            TvTileBox(width, 2f / 3f, u(5f), if (r + i == 0) host.first else null, { over = meta }, { if (on || !full) book = store.update { it.toggleLike(meta) } }) {
                                meta.poster?.let { Art(it, Modifier.fillMaxSize()) }
                                if (on) Box(Modifier.fillMaxSize().background(Void.copy(alpha = 0.62f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.ThumbUp, null, tint = Live, modifier = Modifier.size(u(15f))) }
                            }
                        }
                    }
                }
            }
        }
    }
    Box(Modifier.padding(horizontal = u(8f), vertical = u(3f))) { Note(if (full) "That is five. Deselect one to swap it out." else fill("{n} of {max} picked", "n" to count, "max" to PICKS)) }
}

/** The title under the ring, at the left. */
@Composable
private fun TasteDetail(meta: Meta) = Column(Modifier.padding(bottom = u(14f)), verticalArrangement = Arrangement.spacedBy(u(6.5f))) {
    Box(Modifier.fillMaxWidth(0.9f).aspectRatio(16f / 9f).clip(RoundedCornerShape(u(8f))).background(HarborColors.Elevated)) {
        (meta.background ?: meta.poster)?.let { Art(it, Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Void)))
    }
    NameText(meta.name, color = HarborColors.Ink, fontSize = s(13f), lineHeight = s(16f), fontWeight = FontWeight.SemiBold, fontFamily = HarborFonts.display(HarborDisplay.settings.fontPair), maxLines = 2, overflow = TextOverflow.Ellipsis)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(8f))) {
        meta.imdbRating?.takeIf { it.isNotBlank() }?.let { ImdbBadge(it) }
        Text(listOfNotNull(meta.releaseInfo, meta.genres?.firstOrNull()).joinToString("  •  ") { I18n.tr(it) }, color = HarborColors.InkSubtle, fontSize = s(7.3f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    meta.description?.takeIf { it.isNotBlank() }?.let { NameText(it, color = HarborColors.InkSubtle, fontSize = s(7.6f), lineHeight = s(12f), maxLines = 3, overflow = TextOverflow.Ellipsis) }
}

// ---- 10. Ready ----

@Composable
private fun ColumnScope.DoneStep(repository: Repository, host: SetupHost) {
    val context = LocalContext.current
    val settings by repository.settings.collectAsState()
    val prefs by repository.playerPrefs.collectAsState()
    val tmdb by repository.tmdbKey.collectAsState()
    val account by repository.account.collectAsState()
    val harbor by repository.accounts.harbor.collectAsState()
    val liked = remember { TasteStore(context, repository.profileKey("taste")).load().liked.values.toList() }
    val subs = (listOf(prefs.subLanguage) + settings.subtitleFallbacks).filter { it.isNotEmpty() }.distinct()
    val services = StreamingServices.enabled(settings).size
    LaunchedEffect(Unit) { host.goOn() }
    Aside(host) { Fan(liked.mapNotNull { it.poster }.take(5).ifEmpty { listOf(3, 2, 0, 1, 4).map { Posters[it] } }) }
    Choices {
        buildList {
            add((tmdb != null) to if (tmdb != null) "TMDB connected" else "Running on Cinemeta. Add a TMDB key in Settings whenever you want.")
            add((services > 0) to "$services streaming services on")
            add((account != null) to if (account != null) "Stremio library signed in" else "Not signed in to Stremio. Your library stays local.")
            add((harbor != null) to if (harbor != null) "Harbor account signed in" else "No Harbor account yet")
            add(subs.isNotEmpty() to if (subs.isEmpty()) "No subtitle languages set" else fill("Subtitles: {list}", "list" to subs.joinToString(", ") { I18n.tr(Languages.of(it).name) }))
            if (liked.isNotEmpty()) add(true to "${liked.size} titles you like")
        }.forEach { (on, line) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u(10.5f))) {
                Tick(on)
                Text(line, color = if (on) HarborColors.Ink else HarborColors.InkSubtle, fontSize = s(8.9f), lineHeight = s(12f), fontWeight = FontWeight.SemiBold)
            }
        }
        Note("Everything here took effect straight away, and it is saved on this device.")
    }
}

/** A hand of posters, their own five when they picked some, and the green check at its end. */
@Composable
private fun Fan(posters: List<String>) = Box(Modifier.padding(start = u(8f), bottom = u(22f))) {
    val step = 56.4f
    posters.forEachIndexed { i, url ->
        val off = i - (posters.size - 1) / 2f
        val far = kotlin.math.abs(off)
        val shape = RoundedCornerShape(u(8f))
        Art(
            url,
            Modifier.offset(x = u(i * step * 0.84f), y = u(far * 3.5f)).zIndex(posters.size - far).width(u(63.4f)).aspectRatio(2f / 3f)
                .graphicsLayer { rotationZ = off * 5f; transformOrigin = TransformOrigin(0.5f, 1f); shadowElevation = 12.dp.toPx(); this.shape = shape; clip = true }
                .background(HarborColors.Elevated).border(1.dp, HarborColors.Ink.copy(alpha = 0.11f), shape),
        )
    }
    val ring: Dp = 2.dp
    Box(
        Modifier.align(Alignment.BottomStart).offset(x = u((posters.size - 1) * step * 0.84f + 50f), y = u(6f)).zIndex(20f).size(u(25f)).clip(RoundedCornerShape(50))
            .background(HarborColors.Canvas).padding(ring).clip(RoundedCornerShape(50)).background(Color(0xFF1C3B29)),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Check, null, tint = Live, modifier = Modifier.size(u(13f))) }
}
