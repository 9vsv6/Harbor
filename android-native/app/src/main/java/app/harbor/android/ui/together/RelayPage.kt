package app.harbor.android.ui.together

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import app.harbor.android.ui.SettingsLabel
import app.harbor.android.ui.StatusDot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TOKEN_PAGE = "https://dash.cloudflare.com/profile/api-tokens"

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
            CardRow {
                RowText("Deploy a relay", "Harbor creates a Cloudflare Worker on your own free account and saves the URL.", Modifier.weight(1f).padding(end = 16.dp))
                HButton({ dialog = RelayDialog.Deploy }) { Text("Deploy") }
            }
            RowRule()
            CardRow {
                RowText("Harbor's public relay", "A relay we run. Nothing to set up, and it stays current on its own.", Modifier.weight(1f).padding(end = 16.dp))
                HGhostButton({ Together.useRelay(Relay.PUBLIC) }) { Text("Use") }
            }
            RowRule()
            CardRow {
                RowText("Use an existing relay", "Paste a wss:// URL that a friend or your community shared with you.", Modifier.weight(1f).padding(end = 16.dp))
                HGhostButton({ dialog = RelayDialog.Address }) { Text("Enter URL") }
            }
        }
    } else {
        SettingsLabel("Your relay")
        SettingsGroup {
            CardRow {
                Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (Relay.isPublic(url)) Text("Harbor's public relay", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                    else NameText(url, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                HGhostButton({ copy(context, url, "Copied") }) { Text("Copy") }
            }
            RowRule()
            CardRow {
                RowText("Status", null, Modifier.weight(1f).padding(end = 16.dp))
                when (val now = health) {
                    null -> Text("Checking", color = HarborColors.InkMuted, fontSize = 15.sp)
                    is RelayHealth.Ok -> if (Relay.outdated(now.version)) Text("Update available", color = HarborColors.Accent, fontSize = 15.sp) else StatusDot("Connected")
                    else -> Text("Unreachable", color = HarborColors.Accent, fontSize = 15.sp)
                }
            }
            RowRule()
            CardRow {
                Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RowText("Test connection", "Pings your Worker at /health to confirm it's reachable from this device.")
                    val said = when (val now = health) {
                        null -> null
                        is RelayHealth.Ok -> listOfNotNull(say("{n} ms round trip", "n" to now.tripMs), now.version?.let { say("Running version {version} of the Watch Together protocol.", "version" to it) }).joinToString("\n")
                        is RelayHealth.Http -> say("The relay returned an error (HTTP {n}). Check the relay URL in Settings.", "n" to now.code)
                        RelayHealth.Unreachable -> say("The watch together relay is unreachable. Check the relay URL in Settings or your connection.")
                    }
                    said?.let { NameText(it, color = HarborColors.InkMuted, fontSize = 14.sp, lineHeight = 20.sp) }
                }
                HGhostButton({ checks++ }, enabled = health != null) { Text(if (health == null) "Testing…" else "Run test") }
            }
            if (mine && Together.canRedeploy) {
                RowRule()
                CardRow {
                    RowText("Redeploy", "Redeploy it to get the latest Watch Together fixes. Harbor's public relay updates on its own.", Modifier.weight(1f).padding(end = 16.dp))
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
            if (!Relay.isPublic(url)) {
                CardRow {
                    RowText("Harbor's public relay", "A relay we run. Nothing to set up, and it stays current on its own.", Modifier.weight(1f).padding(end = 16.dp))
                    HGhostButton({ Together.useRelay(Relay.PUBLIC) }) { Text("Use") }
                }
                RowRule()
            }
            CardRow {
                RowText("Use a different URL", "Paste a wss:// URL that a friend or your community shared with you.", Modifier.weight(1f).padding(end = 16.dp))
                HGhostButton({ dialog = RelayDialog.Address }) { Text("Change") }
            }
            if (!mine) {
                RowRule()
                if (settings.deployedUrl.isNotEmpty()) CardRow {
                    RowText("Your relay", null, Modifier.weight(1f).padding(end = 16.dp))
                    HGhostButton({ Together.useRelay(settings.deployedUrl) }) { Text("Use") }
                } else CardRow {
                    RowText("Deploy a relay", "Harbor creates a Cloudflare Worker on your own free account and saves the URL.", Modifier.weight(1f).padding(end = 16.dp))
                    HGhostButton({ dialog = RelayDialog.Deploy }) { Text("Deploy") }
                }
            }
            RowRule()
            CardRow {
                RowText("Forget URL", "Clears the URL from Harbor. The Worker keeps running on Cloudflare.", Modifier.weight(1f).padding(end = 16.dp))
                HGhostButton({ if (mine) Together.forgetDeployed() else Together.useRelay("") }) { Text("Forget") }
            }
            if (mine && Together.canRedeploy) {
                RowRule()
                CardRow {
                    RowText("Stop relay", "Deletes the Worker from your Cloudflare account. Rooms in progress end immediately.", Modifier.weight(1f).padding(end = 16.dp))
                    HDangerButton({ dialog = RelayDialog.Stop }) { Text("Stop relay") }
                }
            }
        }
    }
    SettingsLabel("Documentation")
    SettingsGroup {
        CardRow {
            RowText("Run your own relay", "Overview, manual wrangler deploy, costs, and troubleshooting.", Modifier.weight(1f).padding(end = 16.dp))
            HGhostButton({ dialog = RelayDialog.Docs }) { Text("Open") }
        }
    }

    when (dialog) {
        RelayDialog.Deploy -> DeployDialog { dialog = null }
        RelayDialog.Address -> AddressDialog { dialog = null }
        RelayDialog.Docs -> DocsDialog { dialog = null }
        RelayDialog.Stop -> StopDialog { dialog = null }
        null -> {}
    }
}

/** In plain words why Cloudflare said no; the token never appears in it. */
private fun reason(e: Exception): String = when (e) {
    is RelayDeploy.NoSubdomain -> say(NO_ADDRESS, "code" to "workers.dev")
    is CloudflareError -> I18n.tr("Something went wrong.") + "\n" + e.message.orEmpty()
    is java.io.IOException -> I18n.tr("Couldn't reach Cloudflare. Check your connection and try again.")
    else -> I18n.tr("Something went wrong.")
}

/** [locked]: an upload is running, and a tap beside the panel mustn't drop it halfway. */
@Composable
private fun Panel(title: String, onClose: () -> Unit, locked: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = false)) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().imePadding().heightIn(max = 660.dp).clip(RoundedCornerShape(24.dp)).background(HarborColors.Surface)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = HarborColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (!locked) Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close", tint = HarborColors.InkMuted, modifier = Modifier.size(22.dp))
                }
            }
            content()
        }
    }
}

@Composable
private fun Body(text: String) = Text(text, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.5.sp)

/** A sentence whose gaps are the English names on Cloudflare's own page. */
@Composable
private fun Told(template: String, vararg gaps: Pair<String, String>) = NameText(say(template, *gaps), color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.5.sp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun AddressDialog(onClose: () -> Unit) {
    var url by remember { mutableStateOf("") }
    val typed = url.trim()
    Panel("Use an existing relay", onClose) {
        Body("Paste a wss:// URL that a friend or your community shared with you.")
        HTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { NameText("wss://") }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
        if (typed.startsWith("http")) Text("Use the wss:// scheme, not https://.", color = HarborColors.Accent, fontSize = 14.sp)
        Buttons {
            HButton({ Together.useRelay(typed); onClose() }, enabled = Relay.valid(typed)) { Text("Save") }
            HGhostButton(onClose) { Text("Cancel") }
        }
    }
}

@Composable
private fun StopDialog(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var stopping by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Panel("Stop relay", onClose, locked = stopping) {
        Body("This cannot be undone. You would need to deploy a new relay.")
        problem?.let { NameText(it, color = HarborColors.Accent, fontSize = 14.5.sp) }
        Buttons {
            HDangerButton({
                stopping = true; problem = null
                scope.launch {
                    try { Together.stopRelay(); onClose() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = reason(e); stopping = false }
                }
            }, enabled = !stopping) { Text(if (stopping) "Stopping…" else "Stop relay") }
            HGhostButton(onClose, enabled = !stopping) { Text("Cancel") }
        }
    }
}

private sealed interface Step {
    data object Guide : Step
    data object Token : Step
    data class Accounts(val list: List<CloudflareAccount>) : Step
    data object Working : Step
    data class NoAddress(val account: String) : Step
    data class Failed(val why: String, val account: String?) : Step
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
            catch (_: RelayDeploy.NoSubdomain) { Step.NoAddress(account) } catch (e: Exception) { Step.Failed(reason(e), account) }
        }
    }
    fun accounts() {
        step = Step.Working
        scope.launch {
            val list = try { Together.accounts(token) } catch (e: CancellationException) { throw e } catch (e: Exception) { step = Step.Failed(reason(e), null); return@launch }
            when (list.size) {
                0 -> step = Step.Failed(I18n.tr("Token works, but no accounts came back. Check the token's permissions."), null)
                1 -> deploy(list[0].id)
                else -> step = Step.Accounts(list)
            }
        }
    }

    Panel(if (step is Step.Done) "Relay is live" else "Deploy your relay", onClose, locked = step == Step.Working) {
        when (val at = step) {
            Step.Guide -> {
                Body("Spins up a tiny server on Cloudflare's free Workers tier. Stays online forever (or until you stop it). Friends connect by URL.")
                Told("On Cloudflare, click {b1}, then find {b2} and click {b3}.", "b1" to "Create Token", "b2" to "Create Custom Token", "b3" to "Get started")
                Told("Token name can be anything. The permission row must be exactly {b1} + {b2} + {b3}.", "b1" to "Account", "b2" to "Workers Scripts", "b3" to "Edit")
                Told("Leave everything below it alone. Scroll down, click {b1}, then {b2}. Copy the long string it shows you (you only see it once) and bring it back here.", "b1" to "Continue to summary", "b2" to "Create Token")
                Buttons {
                    HButton({ open(context, TOKEN_PAGE); step = Step.Token }) { Text("Open Cloudflare token page") }
                    HGhostButton({ step = Step.Token }) { Text("I have my token") }
                }
            }
            Step.Token -> {
                Text("API token", color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                HTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth(), label = { Text("40-character token") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                )
                Body("The token stays on this device, encrypted, and goes only to Cloudflare.")
                Buttons {
                    HButton({ accounts() }, enabled = RelayDeploy.validToken(token)) { Text("Continue") }
                    HGhostButton({ step = Step.Guide }) { Text("Back") }
                }
            }
            is Step.Accounts -> {
                Body("Which account should the relay live in?")
                at.list.forEach { account ->
                    NameText(
                        account.name.ifEmpty { account.id }, color = HarborColors.Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HarborColors.Elevated).clickable { deploy(account.id) }.padding(16.dp),
                    )
                }
            }
            Step.Working -> {
                Text("Uploading worker, wiring durable object…", color = HarborColors.Ink, fontSize = 15.5.sp)
                Body("Takes about 10 seconds.")
            }
            is Step.NoAddress -> {
                Text("One last thing on Cloudflare's side", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                Told(NO_ADDRESS, "code" to "workers.dev")
                Told("Click {b1} in the top right. Pick the {b2} template (it's the default, should already be selected).", "b1" to "Create", "b2" to "Hello World")
                Told("Cloudflare asks you to pick a name (this becomes {code}). Type any name (your first name works). Then click {b1}.", "code" to "name.workers.dev", "b1" to "Deploy")
                Told("Come back here and hit {b1}. The Hello World can stay where it is. It's free and harmless.", "b1" to I18n.tr("Try deploy again"))
                Buttons {
                    HButton({ open(context, "https://dash.cloudflare.com/${at.account}/workers-and-pages") }) { Text("Open Cloudflare Workers") }
                    HGhostButton({ deploy(at.account) }) { Text("Try deploy again") }
                }
            }
            is Step.Failed -> {
                Text("Something went wrong.", color = HarborColors.Ink, fontSize = 16.5.sp, fontWeight = FontWeight.Medium)
                NameText(at.why, color = HarborColors.InkMuted, fontSize = 15.sp, lineHeight = 21.sp)
                Buttons {
                    HButton({ if (at.account != null) deploy(at.account) else accounts() }) { Text("Try again") }
                    HGhostButton({ step = Step.Token }) { Text("Back") }
                }
            }
            is Step.Done -> {
                Body("URL is saved and ready to share.")
                Command(at.url)
                Buttons {
                    HButton(onClose) { Text("Done") }
                    HGhostButton({ copy(context, at.url, "Copied. Paste it to your friend.") }) { Text("Copy URL") }
                }
            }
        }
    }
}

/** Code and addresses read left to right in every language, and scroll sideways rather than wrap. */
@Composable
private fun Command(text: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        SelectionContainer {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HarborColors.Elevated).horizontalScroll(rememberScrollState()).padding(14.dp)) {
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

/** PC views/settings/relay-docs.tsx. */
@Composable
private fun DocsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    Panel("Run your own Harbor Relay", onClose) {
        Body("Two paths: Harbor handles the deploy for you, or you do it yourself with wrangler.")
        Heading("Overview")
        Body("The relay is a Cloudflare Worker that hosts the rooms for Watch Together. It passes play, pause, seek and chat between the people in a room. The video itself never goes through it.")
        Heading("Requirements")
        Body("A free Cloudflare account.")
        Body("For the manual path: a computer with Node 20 or newer and the wrangler CLI.")
        Heading("Auto-deploy from Harbor")
        Body("Easiest path. Harbor uploads the worker, creates the Durable Object namespace, and stores the resulting URL.")
        Heading("Manual deploy with wrangler")
        Body("Install wrangler and authenticate:")
        Command("npm install -g wrangler\nwrangler login")
        Body("Save the worker source in a new folder as worker.js:")
        CopyButton("worker.js") { runCatching { context.assets.open("together/worker.js").bufferedReader().use { it.readText() } }.getOrDefault("") }
        Told("Save this {code} next to it:", "code" to "wrangler.toml")
        Command(WRANGLER)
        CopyButton("wrangler.toml") { WRANGLER }
        Body("Deploy:")
        Command("wrangler deploy")
        Body("Note the URL Cloudflare returns. It looks like")
        Command("https://harbor-together-relay.<subdomain>.workers.dev")
        Told("In Harbor: Settings, Harbor Relay, then {kbd}. Paste the URL with {code1} as the scheme instead of {code2}.", "kbd" to I18n.tr("Enter URL"), "code1" to "wss://", "code2" to "https://")
        Heading("Verify it works")
        Body("Pings your Worker at /health to confirm it's reachable from this device.")
        Heading("Sharing your relay")
        Told("A relay URL is shareable. Anyone with the URL can join Watch Together rooms hosted on your relay. The unique {code} subdomain acts as the access token. There is no login.", "code" to "workers.dev")
        Heading("Costs")
        Body("Cloudflare Workers free tier:")
        Body("100,000 requests per day.")
        Body("A typical Watch Together session uses a few hundred messages per hour. Solo and small-group use stays well under free tier limits.")
        Heading("Troubleshooting")
        Problem("Health check returns 5xx", "Check logs in Cloudflare dashboard, then redeploy")
        Problem("Connection refused / DNS does not resolve", "Re-run deploy or paste the correct URL")
        Problem("Watch Together rooms drop after 6 hours", "Expected. Rooms recreate on next join.")
    }
}

@Composable
private fun CopyButton(file: String, text: () -> String) {
    val context = LocalContext.current
    HGhostButton({ copy(context, text(), "Copied") }) { NameText(I18n.tr("Copy") + " " + file) }
}

@Composable
private fun Problem(what: String, fix: String) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(what, color = HarborColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    Body(fix)
}

@Composable
private fun Heading(text: String) = Text(text, color = HarborColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
