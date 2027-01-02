package app.harbor.android.ui.together

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.harbor.android.R
import app.harbor.android.data.together.CloudflareAccount
import app.harbor.android.data.together.CloudflareError
import app.harbor.android.data.together.Relay
import app.harbor.android.data.together.RelayDeploy
import app.harbor.android.data.together.RelayHealth
import app.harbor.android.data.together.Together
import app.harbor.android.i18n.I18n
import app.harbor.android.i18n.Icon
import app.harbor.android.i18n.NameText
import app.harbor.android.i18n.Text
import app.harbor.android.ui.CardRow
import app.harbor.android.ui.HButton
import app.harbor.android.ui.HDangerButton
import app.harbor.android.ui.HGhostButton
import app.harbor.android.ui.HTextField
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.RowRule
import app.harbor.android.ui.RowText
import app.harbor.android.ui.SettingsGroup
import app.harbor.android.ui.SettingsIconTile
import app.harbor.android.ui.SettingsLabel
import app.harbor.android.ui.StatusDot
import app.harbor.android.ui.Success
import app.harbor.android.ui.tvFieldRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TOKEN_PAGE = "https://dash.cloudflare.com/profile/api-tokens"

private const val REFUSED = "Cloudflare turned this token down. Make a new one whose permission row looks exactly like this:"

private const val NO_ADDRESS = "Your account hasn't picked its free {code} address yet. Cloudflare only asks the first time. Quick to set up."

private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private enum class RelayDialog { Deploy, Address, Docs, Stop }

/** Harbor Relay: the server Watch Together's rooms run on (PC views/settings/relay-panel.tsx). */
@Composable
internal fun RelayPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Together.settings.collectAsState()
    var dialog by remember { mutableStateOf<RelayDialog?>(null) }
    var health by remember { mutableStateOf<RelayHealth?>(null) }
    var checks by remember { mutableIntStateOf(0) }
    var redeploying by remember { mutableStateOf(false) }
    val url = settings.relayUrl
    LaunchedEffect(url, checks) {
        health = null
        if (url.isNotEmpty()) health = RelayHealth.check(Together.http, url)
    }
    val mine = settings.deployedUrl.isNotEmpty() && settings.deployedUrl == url

    if (url.isEmpty()) {
        SettingsLabel("Get a relay")
        SettingsGroup {
            RelayRow(cloudflare(), "Deploy a relay", "Runs on Cloudflare's free Workers tier. Takes about two minutes, and you can stop it from here later.", logo = true) {
                HButton({ dialog = RelayDialog.Deploy }) { Text("Deploy") }
            }
            RowRule()
            RelayRow(icon(Icons.Rounded.Sensors), "Harbor's public relay", "A relay we run. Nothing to set up, and it stays current on its own.") {
                HGhostButton({ Together.useRelay(Relay.PUBLIC) }) { Text("Use") }
            }
            RowRule()
            RelayRow(icon(Icons.Rounded.Link), "Use an existing relay", "Paste a wss:// URL that a friend or your community shared with you.") {
                HGhostButton({ dialog = RelayDialog.Address }) { Text("Enter URL") }
            }
        }
    } else {
        SettingsLabel("Connection")
        SettingsGroup {
            CardRow {
                SettingsIconTile(if (mine) cloudflare() else icon(Icons.Rounded.Sensors), logo = mine)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (mine) "Your relay is live" else if (Relay.isPublic(url)) "Harbor's public relay" else "Connected to relay", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                    NameText("\u200E$url", color = HarborColors.InkMuted, fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace)
                }
                HGhostButton({ copy(context, url, "Copied") }) { Text("Copy") }
            }
            RowRule()
            RelayRow(icon(Icons.Rounded.MonitorHeart), "Status", null) {
                when (val now = health) {
                    null -> Text("Checking", color = HarborColors.InkMuted, fontSize = 15.sp)
                    is RelayHealth.Ok -> if (Relay.needsUpdate(url, now.version)) Text("Update available", color = HarborColors.Accent, fontSize = 15.sp) else StatusDot("Connected")
                    else -> Text("Unreachable", color = HarborColors.Accent, fontSize = 15.sp)
                }
            }
            RowRule()
            CardRow {
                SettingsIconTile(icon(Icons.Rounded.Speed))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RowText("Test connection", "Pings your Worker at /health to confirm it's reachable from this device.")
                    val said = when (val now = health) {
                        null -> null
                        is RelayHealth.Ok -> listOfNotNull(say("{n} ms round trip", "n" to now.tripMs), now.version?.let { say("Running version {version} of the Watch Together protocol.", "version" to it) }).joinToString("\n")
                        is RelayHealth.Http -> say("The relay returned an error (HTTP {n}). Check the relay URL in Settings.", "n" to now.code)
                        RelayHealth.Unreachable -> say("The watch together relay is unreachable. Check the relay URL in Settings or your connection.")
                    }
                    said?.let { NameText(it, color = if (health is RelayHealth.Ok) Success else HarborColors.Accent, fontSize = 13.5.sp, lineHeight = 19.sp) }
                }
                HGhostButton({ checks++ }, enabled = health != null) { Text(if (health == null) "Testing…" else "Run test") }
            }
            if (mine && Together.canRedeploy) {
                RowRule()
                RelayRow(icon(Icons.Rounded.Refresh), "Redeploy", "Redeploy it to get the latest Watch Together fixes. Harbor's public relay updates on its own.") {
                    HGhostButton({
                        redeploying = true
                        scope.launch {
                            val said = try { Together.redeploy(); "Relay is live" } catch (e: CancellationException) { throw e } catch (e: Exception) { reason(e) }
                            redeploying = false
                            checks++
                            I18n.toast(context, said, Toast.LENGTH_LONG).show()
                        }
                    }, enabled = !redeploying) { Text(if (redeploying) "Working…" else "Redeploy") }
                }
            }
        }
        SettingsLabel("Switch relay")
        SettingsGroup {
            if (!mine) {
                if (settings.deployedUrl.isNotEmpty()) RelayRow(cloudflare(), "Your relay", null, logo = true) {
                    HGhostButton({ Together.useRelay(settings.deployedUrl) }) { Text("Use") }
                } else RelayRow(cloudflare(), "Deploy mine instead", "Set up your own Cloudflare Worker rather than borrowing this one.", logo = true) {
                    HGhostButton({ dialog = RelayDialog.Deploy }) { Text("Deploy") }
                }
                RowRule()
            }
            if (!Relay.isPublic(url)) {
                RelayRow(icon(Icons.Rounded.Sensors), "Harbor's public relay", "A relay we run. Nothing to set up, and it stays current on its own.") {
                    HGhostButton({ Together.useRelay(Relay.PUBLIC) }) { Text("Use") }
                }
                RowRule()
            }
            RelayRow(icon(Icons.Rounded.Link), "Use a different URL", "Paste a wss:// URL that a friend or your community shared with you.") {
                HGhostButton({ dialog = RelayDialog.Address }) { Text("Change") }
            }
            RowRule()
            RelayRow(icon(Icons.Rounded.LinkOff), "Forget URL", "Clears the URL from Harbor. The Worker keeps running on Cloudflare.") {
                HGhostButton({ if (mine) Together.forgetDeployed() else Together.useRelay("") }) { Text("Forget") }
            }
            if (mine && Together.canRedeploy) {
                RowRule()
                RelayRow(icon(Icons.Rounded.PowerSettingsNew), "Stop relay", "Deletes the Worker from your Cloudflare account. Rooms in progress end immediately.") {
                    HDangerButton({ dialog = RelayDialog.Stop }) { Text("Stop relay") }
                }
            }
        }
    }
    SettingsLabel("Documentation")
    SettingsGroup {
        RelayRow(icon(Icons.AutoMirrored.Rounded.MenuBook), "Run your own relay", "Overview, manual wrangler deploy, costs, and troubleshooting.") {
            HGhostButton({ dialog = RelayDialog.Docs }) { Text("Open") }
        }
    }

    when (dialog) {
        RelayDialog.Deploy -> DeployDialog { dialog = null }
        RelayDialog.Address -> AddressDialog { dialog = null }
        RelayDialog.Docs -> DocsDialog({ dialog = RelayDialog.Deploy }) { dialog = null }
        RelayDialog.Stop -> StopDialog { dialog = null }
        null -> {}
    }
}

@Composable
private fun icon(vector: ImageVector) = rememberVectorPainter(vector)

@Composable
private fun cloudflare() = painterResource(R.drawable.cloudflare_logo)

@Composable
private fun RelayRow(icon: Painter, title: String, body: String?, logo: Boolean = false, action: @Composable () -> Unit) = CardRow {
    SettingsIconTile(icon, logo)
    RowText(title, body, Modifier.weight(1f).padding(horizontal = 14.dp))
    action()
}

/** In plain words why Cloudflare said no; the token never appears in it. */
private fun reason(e: Exception): String = when (e) {
    is RelayDeploy.NoSubdomain -> say(NO_ADDRESS, "code" to "workers.dev")
    is CloudflareError -> if (e.refused) I18n.tr(REFUSED) else e.message.orEmpty()
    is java.io.IOException -> I18n.tr("Couldn't reach Cloudflare. Check your connection and try again.")
    else -> I18n.tr("Something went wrong.")
}

@Composable
private fun Body(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 14.5.sp, lineHeight = 21.sp)

/** The two ways on, side by side: the way back first, the main one last. */
@Composable
private fun Buttons(back: String, onBack: () -> Unit, main: String, enabled: Boolean = true, busy: Boolean = false, danger: Boolean = false, onMain: () -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HGhostButton(onBack, Modifier.weight(1f).fillMaxHeight(), enabled = !busy) { Text(back, textAlign = TextAlign.Center) }
        if (danger) HDangerButton(onMain, Modifier.weight(1f).fillMaxHeight(), enabled && !busy) { Text(main, textAlign = TextAlign.Center) }
        else HButton(onMain, Modifier.weight(1f).fillMaxHeight(), enabled && !busy) { Text(main, textAlign = TextAlign.Center) }
    }

@Composable
private fun CloudflareButton(label: String, url: String, solid: Boolean = false, then: () -> Unit = {}) {
    val context = LocalContext.current
    val go = { open(context, url); then() }
    val inside: @Composable RowScope.() -> Unit = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(17.dp)); Text(label) }
    if (solid) HButton(go, Modifier.fillMaxWidth(), content = inside) else HGhostButton(go, Modifier.fillMaxWidth(), content = inside)
}

@Composable
private fun AddressDialog(onClose: () -> Unit) {
    var url by remember { mutableStateOf("") }
    val typed = url.trim()
    Panel("Use an existing relay", onClose) {
        Body("Paste a wss:// URL that a friend or your community shared with you.")
        HTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { NameText("wss://") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
        if (typed.startsWith("http")) Text("Use the wss:// scheme, not https://.", color = HarborColors.Accent, fontSize = 14.sp)
        Text("Only enter URLs for relays you operate or trust. A relay only carries Watch Together sync messages (play, pause, seek). Nothing else passes through it.", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.5.sp)
        Buttons("Cancel", onClose, "Save", enabled = Relay.valid(typed)) { Together.useRelay(typed); onClose() }
    }
}

@Composable
private fun StopDialog(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var stopping by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Panel("Stop relay", onClose, locked = stopping) {
        Body("This cannot be undone. You would need to deploy a new relay.")
        problem?.let { Problem(it) }
        Buttons("Cancel", onClose, if (stopping) "Stopping…" else "Stop relay", busy = stopping, danger = true) {
            stopping = true; problem = null
            scope.launch {
                try { Together.stopRelay(); onClose() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = reason(e); stopping = false }
            }
        }
    }
}

private sealed interface Step {
    data object Guide : Step
    data object Token : Step
    data class Accounts(val list: List<CloudflareAccount>) : Step
    data object Working : Step
    data class NoAddress(val account: String) : Step
    /** [token]: Cloudflare turned the token itself down, so only another one helps. */
    data class Failed(val why: String, val account: String?, val token: Boolean = false) : Step
    data class Done(val url: String) : Step
}

/** PC together-deploy-modal.tsx: make a token on Cloudflare, paste it, pick the account, done. */
@Composable
private fun DeployDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Guide) }
    // Only in memory here: not in saved state, which the system writes to disk.
    var typed by remember { mutableStateOf("") }
    val token = RelayDeploy.cleanToken(typed)

    fun deploy(account: String) {
        step = Step.Working
        scope.launch {
            step = try { Step.Done(Together.deploy(token, account)) } catch (e: CancellationException) { throw e }
            catch (_: RelayDeploy.NoSubdomain) { Step.NoAddress(account) } catch (e: Exception) { Step.Failed(reason(e), account, e.badToken()) }
        }
    }
    fun accounts() {
        step = Step.Working
        scope.launch {
            val list = try { Together.accounts(token) } catch (e: CancellationException) { throw e } catch (e: Exception) { step = Step.Failed(reason(e), null, e.badToken()); return@launch }
            when (list.size) {
                0 -> step = Step.Failed(I18n.tr("Token works, but no accounts came back. Check the token's permissions."), null, token = true)
                1 -> deploy(list[0].id)
                else -> step = Step.Accounts(list)
            }
        }
    }

    Panel("Deploy your relay", onClose, locked = step == Step.Working, width = 560.dp) {
        when (val at = step) {
            Step.Guide -> {
                Body("Spins up a tiny server on Cloudflare's free Workers tier. Stays online forever (or until you stop it). Friends connect by URL.")
                TokenGuide()
                CloudflareButton("Open Cloudflare token page", TOKEN_PAGE)
                HButton({ step = Step.Token }, Modifier.fillMaxWidth()) { Text("I have my token"); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp)) }
            }
            Step.Token -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("API token", color = HarborColors.InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    HTextField(
                        typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("40-character token") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Lock, null, Modifier.padding(top = 2.dp).size(15.dp), tint = HarborColors.InkSubtle)
                    Text("The token stays on this device, encrypted, and goes only to Cloudflare.", color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.5.sp)
                }
                Buttons("Back", { step = Step.Guide }, "Continue", enabled = RelayDeploy.validToken(token)) { accounts() }
            }
            is Step.Accounts -> {
                Body("Which account should the relay live in?")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    at.list.forEach { account ->
                        Row(
                            Modifier.fillMaxWidth().clip(BoxShape).border(1.dp, PanelEdge, BoxShape).tvFieldRing(BoxShape).clickable { deploy(account.id) }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            NameText(account.name.ifEmpty { account.id }, color = HarborColors.Ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            NameText("\u200E" + account.id.take(8) + "…", color = HarborColors.InkSubtle, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
            Step.Working -> Column(Modifier.fillMaxWidth().padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.padding(bottom = 10.dp).size(36.dp), color = HarborColors.Accent, strokeWidth = 3.dp)
                Text("Uploading worker, wiring durable object…", color = HarborColors.Ink, fontSize = 15.sp, textAlign = TextAlign.Center)
                Text("Takes about 10 seconds.", color = HarborColors.InkSubtle, fontSize = 13.sp)
            }
            is Step.NoAddress -> {
                Card(gap = 6.dp) {
                    Text("One last thing on Cloudflare's side", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                    Told(NO_ADDRESS, "code" to "workers.dev")
                }
                GuideStep(1) { Told("Click the button below to open Cloudflare's Workers page.") }
                GuideStep(2) { Told("Click {b1} in the top right. Pick the {b2} template (it's the default, should already be selected).", "b1" to "Create", "b2" to "Hello World") }
                GuideStep(3) { Told("Cloudflare asks you to pick a name (this becomes {code}). Type any name (your first name works). Then click {b1}.", "code" to "yourname.workers.dev", "b1" to "Deploy") }
                GuideStep(4) { Told("Come back here and hit {b1}. The Hello World can stay where it is. It's free and harmless.", "b1" to I18n.tr("Try deploy again")) }
                CloudflareButton("Open Cloudflare Workers", "https://dash.cloudflare.com/${at.account}/workers-and-pages")
                HButton({ deploy(at.account) }, Modifier.fillMaxWidth()) { Text("Try deploy again") }
            }
            is Step.Failed -> {
                Problem(at.why)
                if (at.token) {
                    TokenPicture()
                    Told("Token name can be anything. The permission row must be exactly {b1} + {b2} + {b3}.", "b1" to "Account", "b2" to "Workers Scripts", "b3" to "Edit")
                    CloudflareButton("Open Cloudflare token page", TOKEN_PAGE)
                    Buttons("Back", { step = Step.Guide }, "I have my token") { typed = ""; step = Step.Token }
                } else Buttons("Back", { step = Step.Token }, "Try again") { if (at.account != null) deploy(at.account) else accounts() }
            }
            is Step.Done -> {
                Row(
                    Modifier.fillMaxWidth().clip(BoxShape).background(Success.copy(alpha = 0.12f)).border(1.dp, Success.copy(alpha = 0.35f), BoxShape).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(30.dp), tint = Success)
                    Column(Modifier.weight(1f)) {
                        Text("Relay is live", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        Text("URL is saved and ready to share.", color = HarborColors.InkMuted, fontSize = 13.5.sp)
                    }
                    androidx.compose.foundation.Image(cloudflare(), null, Modifier.size(34.dp))
                }
                Card {
                    Caption("Your relay URL")
                    NameText("\u200E${at.url}", color = HarborColors.Ink, fontSize = 13.5.sp, lineHeight = 19.sp, fontFamily = FontFamily.Monospace)
                    HButton({ copy(context, at.url, "Copied. Paste it to your friend.") }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(17.dp)); Text("Copy URL") }
                }
                Text(
                    "Send this to anyone you want to watch with. They paste it in their Settings → Harbor Relay. After that, share a 6-character room code from the people icon up top.",
                    color = HarborColors.InkSubtle, fontSize = 13.sp, lineHeight = 18.5.sp,
                )
                HGhostButton(onClose, Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}

private fun Exception.badToken() = this is CloudflareError && refused

/** Code and addresses read left to right in every language, and scroll sideways rather than wrap. */
@Composable
private fun Command(text: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        SelectionContainer {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Canvas).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(12.dp)).horizontalScroll(rememberScrollState()).padding(14.dp)) {
                NameText(text, color = HarborColors.Ink, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 20.sp, softWrap = false)
            }
        }
    }
}

private const val WRANGLER = """name = "harbor-together-relay"
main = "worker.js"
compatibility_date = "2026-05-01"

[[durable_objects.bindings]]
name = "ROOM"
class_name = "Room"

[[migrations]]
tag = "v1"
new_sqlite_classes = ["Room"]"""

/** PC views/settings/relay-docs.tsx, with its deploy window's steps and picture where it says "auto-deploy". */
@Composable
private fun DocsDialog(onDeploy: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    Panel("Run your own Harbor Relay", onClose, width = 640.dp) {
        Body("Two paths: Harbor handles the deploy for you, or you do it yourself with wrangler.")
        Section("Overview") {
            Body("The relay is a Cloudflare Worker that hosts the rooms for Watch Together. It passes play, pause, seek and chat between the people in a room. The video itself never goes through it.")
        }
        Section("Requirements") {
            Bullet("A free Cloudflare account.")
            Bullet("About two minutes for the auto-deploy path.")
            Bullet("For the manual path: a computer with Node 20 or newer and the wrangler CLI.")
        }
        Section("Auto-deploy from Harbor") {
            Body("Easiest path. Harbor uploads the worker, creates the Durable Object namespace, and stores the resulting URL.")
            TokenGuide()
            CloudflareButton("Open Cloudflare token page", TOKEN_PAGE)
            HButton(onDeploy, Modifier.fillMaxWidth()) { Text("Deploy a relay"); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp)) }
        }
        Section("Manual deploy with wrangler") {
            GuideStep(1) {
                Body("Install wrangler and authenticate:")
                Command("npm install -g wrangler\nwrangler login")
            }
            GuideStep(2) {
                Body("Save the worker source in a new folder as worker.js:")
                CopyButton("worker.js") { runCatching { context.assets.open("together/worker.js").bufferedReader().use { it.readText() } }.getOrDefault("") }
            }
            GuideStep(3) {
                Told("Save this {code} next to it:", "code" to "wrangler.toml")
                Command(WRANGLER)
                CopyButton("wrangler.toml") { WRANGLER }
            }
            GuideStep(4) {
                Body("Deploy:")
                Command("wrangler deploy")
            }
            GuideStep(5) {
                Body("Note the URL Cloudflare returns. It looks like")
                Command("https://harbor-together-relay.<subdomain>.workers.dev")
            }
            GuideStep(6) {
                Told("In Harbor: Settings, Harbor Relay, then {kbd}. Paste the URL with {code1} as the scheme instead of {code2}.", "kbd" to I18n.tr("Enter URL"), "code1" to "wss://", "code2" to "https://")
            }
        }
        Section("Verify it works") { Body("Pings your Worker at /health to confirm it's reachable from this device.") }
        Section("Sharing your relay") {
            Told("A relay URL is shareable. Anyone with the URL can join Watch Together rooms hosted on your relay. The unique {code} subdomain acts as the access token. There is no login.", "code" to "workers.dev")
        }
        Section("Costs") {
            Body("Cloudflare Workers free tier:")
            Bullet("100,000 requests per day.")
            Bullet("10ms CPU time per request.")
            Body("A typical Watch Together session uses a few hundred messages per hour. Solo and small-group use stays well under free tier limits.")
            Body("If you exceed free tier, the Workers Paid plan is $5 per month and bumps the request allowance to 10 million per day.")
        }
        Section("Troubleshooting") {
            Trouble("Health check returns 5xx", "Worker crashed or hit memory limits", "Check logs in Cloudflare dashboard, then redeploy")
            Trouble("Connection refused / DNS does not resolve", "Worker deleted or URL wrong", "Re-run deploy or paste the correct URL")
            Trouble("Watch Together rooms drop after 6 hours", "Durable Object idle eviction", "Expected. Rooms recreate on next join.")
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(title, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    content()
}

@Composable
private fun Bullet(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.padding(top = 8.dp).size(5.dp).clip(CircleShape).background(HarborColors.InkSubtle))
    Body(text)
}

@Composable
private fun CopyButton(file: String, text: () -> String) {
    val context = LocalContext.current
    HGhostButton({ copy(context, text(), "Copied") }) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp)); NameText(I18n.tr("Copy") + " " + file) }
}

@Composable
private fun Trouble(symptom: String, cause: String, fix: String) = Card(gap = 6.dp) {
    Text(symptom, color = HarborColors.Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text("Cause", color = HarborColors.InkSubtle, fontSize = 13.5.sp, lineHeight = 21.sp, modifier = Modifier.widthIn(min = 52.dp)); Body(cause) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text("Fix", color = HarborColors.InkSubtle, fontSize = 13.5.sp, lineHeight = 21.sp, modifier = Modifier.widthIn(min = 52.dp)); Body(fix) }
}
