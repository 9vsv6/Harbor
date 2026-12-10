package app.harbor.android.ui.ebook

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.ebook.EbookChallengeManager
import app.harbor.android.data.ebook.EbookExtensions
import app.harbor.android.data.ebook.EbookSource
import app.harbor.android.data.ebook.PluginSettingField
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive

/**
 * Interactive Cloudflare / browser verification WebView dialog.
 * Mirrors PC src-tauri/src/cf_solver.rs: lets the user complete the site's verification
 * in a visible WebView, then captures the cleared host cookies and User-Agent.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun EbookChallengeDialog(request: EbookChallengeManager.ChallengeRequest) {
    var webView by remember(request) { mutableStateOf<WebView?>(null) }
    var statusText by remember(request) { mutableStateOf("Complete the browser check for ${request.host}, then tap Done.") }

    fun finishWithCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie(request.url)
        val ua = webView?.settings?.userAgentString
        EbookChallengeManager.complete(request, cookie, ua)
    }

    Dialog(
        onDismissRequest = { EbookChallengeManager.cancel(request) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(HarborColors.Canvas)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(HarborColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Source verification · ${request.host}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(statusText, fontSize = 11.sp, color = HarborColors.InkMuted, maxLines = 1)
                }
                TextButton(onClick = { finishWithCookies() }) { Text("Done") }
                IconButton(onClick = { EbookChallengeManager.cancel(request) }) {
                    Icon(Icons.Rounded.Close, "Cancel verification")
                }
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            loadsImagesAutomatically = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                val cookies = CookieManager.getInstance().getCookie(url ?: request.url).orEmpty()
                                if (cookies.contains("cf_clearance=")) {
                                    statusText = "Verification cookie captured — tap Done or wait…"
                                }
                            }
                        }
                        loadUrl(request.url)
                    }
                },
                onRelease = { view ->
                    view.stopLoading()
                    view.destroy()
                },
            )
        }
    }
}

/**
 * Mirrors PC src/views/settings/plugins-panel/plugin-settings-modal.tsx:
 * Renders grouped plugin-defined settings fields (header, info, toggle, select, text/password)
 * and persists values into EbookSource.config["settings"].
 */
@Composable
internal fun PluginSettingsDialog(
    source: EbookSource,
    onClose: () -> Unit,
    onSave: (EbookSource) -> Unit,
) {
    val context = LocalContext.current
    var fields by remember(source.id) { mutableStateOf<List<PluginSettingField>?>(null) }
    var values by remember(source.id) { mutableStateOf<Map<String, JsonPrimitive>>(emptyMap()) }
    var error by remember(source.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(source.id) {
        error = null
        try {
            val schema = EbookExtensions.loadSettingsFields(context, source)
            val existing = EbookExtensions.readPluginSettings(source)
            val defaults = mutableMapOf<String, JsonPrimitive>()
            defaults.putAll(existing)
            for (f in schema) {
                if (f.type == "header" || f.type == "info" || defaults.containsKey(f.key)) continue
                defaults[f.key] = when (f.type) {
                    "toggle" -> JsonPrimitive(f.defaultBool)
                    "select" -> JsonPrimitive(f.defaultString.ifBlank { f.options.firstOrNull()?.first.orEmpty() })
                    else -> JsonPrimitive(f.defaultString)
                }
            }
            fields = schema
            values = defaults
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            fields = emptyList()
            error = failure.message ?: "This plugin's settings form failed to load."
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${source.name} settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Settings this plugin asked for. Stored on this device only.", fontSize = 12.sp, color = HarborColors.InkMuted)
                if (fields == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Loading plugin settings…")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                if (fields != null && fields!!.isEmpty() && error == null) {
                    Text("This plugin does not expose configurable settings.", color = HarborColors.InkMuted, fontSize = 13.sp)
                }
                fields.orEmpty().forEach { field ->
                    when (field.type) {
                        "header" -> Text(field.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = HarborColors.Accent, modifier = Modifier.padding(top = 6.dp))
                        "info" -> Text(field.label, fontSize = 13.sp, color = HarborColors.InkMuted)
                        "toggle" -> {
                            val checked = values[field.key]?.content == "true"
                            Column {
                                ReaderToggle(field.label, checked) { next -> values = values + (field.key to JsonPrimitive(next)) }
                                if (field.description.isNotBlank()) Text(field.description, fontSize = 11.sp, color = HarborColors.InkSubtle)
                            }
                        }
                        "select" -> {
                            val current = values[field.key]?.content.orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Choice(field.label, current, field.options.map { it.first }) { next ->
                                    values = values + (field.key to JsonPrimitive(next))
                                }
                                if (field.description.isNotBlank()) Text(field.description, fontSize = 11.sp, color = HarborColors.InkSubtle)
                            }
                        }
                        else -> {
                            val current = values[field.key]?.content.orEmpty()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedTextField(
                                    value = current,
                                    onValueChange = { next -> values = values + (field.key to JsonPrimitive(next)) },
                                    label = { Text(field.label) },
                                    placeholder = if (field.placeholder.isNotBlank()) ({ Text(field.placeholder) }) else null,
                                    singleLine = true,
                                    visualTransformation = if (field.isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (field.description.isNotBlank()) Text(field.description, fontSize = 11.sp, color = HarborColors.InkSubtle)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = fields != null && error == null,
                onClick = { onSave(EbookExtensions.writePluginSettings(source, values)); onClose() },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
