package app.harbor.android.ui.ebook

import app.harbor.android.ui.theme.harborPage
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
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
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import app.harbor.android.ui.manga.cloudflare.WebBarButton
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
    var canGoBack by remember(request) { mutableStateOf(false) }
    var canGoForward by remember(request) { mutableStateOf(false) }
    var statusText by remember(request) { mutableStateOf("Complete the browser check for ${request.host}, then tap Done.") }

    fun finishWithCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie(request.url)
        val ua = webView?.settings?.userAgentString
        EbookChallengeManager.complete(request, cookie, ua)
    }

    Dialog(
        // The system's Back goes back through the site first, then closes it.
        onDismissRequest = { if (canGoBack) webView?.goBack() else EbookChallengeManager.cancel(request) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .harborPage()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(HarborColors.Surface)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebBarButton(Icons.Rounded.Close, "Close") { EbookChallengeManager.cancel(request) }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text("Source verification · ${request.host}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(statusText, fontSize = 11.sp, color = HarborColors.InkMuted, maxLines = 1)
                }
                WebBarButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", canGoBack) { webView?.goBack() }
                WebBarButton(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", canGoForward) { webView?.goForward() }
                TextButton(onClick = { finishWithCookies() }) { Text("Done") }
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
                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                canGoBack = view.canGoBack()
                                canGoForward = view.canGoForward()
                            }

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
