package app.harbor.android.ui

import app.harbor.android.ui.theme.HarborGlass
import app.harbor.android.ui.theme.glass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material3.CircularProgressIndicator
import app.harbor.android.i18n.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.NuvioLink
import app.harbor.android.data.Repository
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Text
import app.harbor.android.ui.profile.ProfileModal
import app.harbor.android.ui.profile.ProfileModalButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import app.harbor.android.ui.theme.solid

/* Signing in to Stremio or Nuvio on phones and tablets: a sheet, or a card on tablets. TV keeps its dialogs. */

@Composable
internal fun StremioSignInSheet(repository: Repository, initialEmail: String = "", onDismiss: () -> Unit, onSuccess: () -> Unit = onDismiss) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var email by remember { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = email.isNotBlank() && password.isNotEmpty()
    fun signIn() {
        if (busy || !ready) return
        scope.launch {
            busy = true
            error = null
            try {
                repository.signIn(email.trim(), password)
                busy = false
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Sign-in failed. Check your email and password, then try again."
            } finally { busy = false }
        }
    }
    ProfileModal("Sign in", onDismiss, maxWidth = 440.dp, busy = busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SignInHeader(R.drawable.logo_stremio, "Stremio", "Brings in your library, watch progress and addons.")
            SignInFields(email, { email = it; error = null }, password, { password = it; error = null }, ::signIn)
            SignInError(error)
            ProfileModalButton(if (busy) "Signing in…" else "Sign in", enabled = ready, busy = busy, onClick = ::signIn)
            SignInFooter { uri.openUri("https://www.stremio.com/register") }
        }
    }
}

/** What [NuvioAuthDialog] shows on phones and tablets; it keeps the state and does the work. */
@Composable
internal fun NuvioSignInSheet(
    link: NuvioLink?, webError: String?, onBrowser: () -> Unit, onOpenLink: () -> Unit,
    email: String, onEmail: (String) -> Unit, password: String, onPassword: (String) -> Unit,
    busy: Boolean, error: String?, onSignIn: () -> Unit, onCreate: () -> Unit, onDismiss: () -> Unit,
) {
    ProfileModal("Sign in", onDismiss, maxWidth = 440.dp, busy = busy) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SignInHeader(R.drawable.logo_nuvio, "Nuvio", "Brings in your library, watchlist, and installed addons.")
            if (link == null) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp).solid(RoundedCornerShape(14.dp), HarborColors.Solid)
                        .clickable(enabled = !busy, role = Role.Button, onClick = onBrowser),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Sign in with Nuvio", color = HarborColors.OnSolid, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = HarborColors.OnSolid, modifier = Modifier.size(15.dp))
                }
                Text("Opens nuvio.tv/link in your browser. Enter code or approve online.", color = HarborColors.InkSubtle, fontSize = 12.5.sp, lineHeight = 17.sp)
            } else {
                val shape = RoundedCornerShape(16.dp)
                Column(
                    Modifier.fillMaxWidth().glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Enter this code at nuvio.tv/link", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                    androidx.compose.material3.Text(link.userCode, color = HarborColors.Ink, fontSize = 28.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(13.dp), color = HarborColors.Accent, strokeWidth = 2.dp)
                        Text("Waiting for your approval…", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                    }
                    Text(
                        "Open nuvio.tv/link again", color = HarborColors.Accent, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onOpenLink).padding(8.dp),
                    )
                }
            }
            SignInError(webError)
            if (link == null) {
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f).height(1.dp).background(HarborColors.EdgeSoft))
                    Text("or use email", color = HarborColors.InkSubtle, fontSize = 12.5.sp)
                    Box(Modifier.weight(1f).height(1.dp).background(HarborColors.EdgeSoft))
                }
                SignInFields(email, onEmail, password, onPassword, onSignIn)
                SignInError(error)
                val ready = !busy && email.isNotBlank() && password.isNotEmpty()
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier.fillMaxWidth().height(48.dp).glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft)
                        .clickable(enabled = ready, role = Role.Button, onClick = onSignIn),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = HarborColors.Ink, strokeWidth = 2.dp)
                    Text(if (busy) "Signing in…" else "Sign in with email", color = if (ready || busy) HarborColors.Ink else HarborColors.InkSubtle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                SignInFooter(onCreate)
            }
        }
    }
}

@Composable
private fun SignInHeader(logo: Int, name: String, body: String) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().glass(shape, if (HarborGlass.on) HarborColors.Surface else HarborColors.Canvas.copy(alpha = 0.6f), HarborColors.EdgeSoft).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(46.dp).glass(RoundedCornerShape(13.dp), HarborColors.Elevated), contentAlignment = Alignment.Center) {
            Image(painterResource(logo), null, Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            androidx.compose.material3.Text(name, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(body, color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun SignInFields(email: String, onEmail: (String) -> Unit, password: String, onPassword: (String) -> Unit, onDone: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    SignInField(Icons.Rounded.MailOutline, "Email", email, onEmail, KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
    SignInField(
        Icons.Rounded.LockOpen, "Password", password, onPassword, KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        KeyboardActions(onDone = { onDone() }), if (show) VisualTransformation.None else PasswordVisualTransformation(),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { show = !show }, contentAlignment = Alignment.Center) {
            Icon(painterResource(if (show) R.drawable.set_eye_off else R.drawable.set_eye), I18n.tr(if (show) "Hide password" else "Show password"), tint = HarborColors.InkSubtle, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun SignInField(
    icon: ImageVector, label: String, value: String, onChange: (String) -> Unit, options: KeyboardOptions,
    actions: KeyboardActions = KeyboardActions.Default, transformation: VisualTransformation = VisualTransformation.None, trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(14.dp)
    val typing = rememberTvTyping()
    Row(
        Modifier.fillMaxWidth().height(52.dp).glass(shape, HarborColors.Elevated, HarborColors.EdgeSoft).tvFieldRing(shape)
            .padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = HarborColors.InkSubtle, modifier = Modifier.size(18.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(label, color = HarborColors.InkSubtle, fontSize = 15.sp)
            BasicTextField(
                value, onChange, singleLine = true, readOnly = !typing.active, visualTransformation = transformation, keyboardOptions = options, keyboardActions = actions,
                textStyle = TextStyle(fontFamily = app.harbor.android.i18n.appFont(), color = HarborColors.Ink, fontSize = 15.sp, textDirection = TextDirection.Content),
                cursorBrush = SolidColor(HarborColors.Accent), modifier = Modifier.fillMaxWidth().then(typing.modifier).semantics { contentDescription = I18n.tr(label) },
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun SignInError(message: String?) {
    if (message == null) return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x1FE57373)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFE57373).onPage, modifier = Modifier.size(18.dp))
        Text(message, color = Color(0xFFF0A0A0).onPage, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignInFooter(onCreate: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.Center) {
        Text("Don't have an account?", color = HarborColors.InkSubtle, fontSize = 13.5.sp, modifier = Modifier.padding(vertical = 10.dp))
        Text(
            "Create account", color = HarborColors.Accent, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onCreate).padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
}
