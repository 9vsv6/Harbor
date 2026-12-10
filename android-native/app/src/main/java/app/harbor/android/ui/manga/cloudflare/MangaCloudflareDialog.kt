package app.harbor.android.ui.manga.cloudflare

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Opens a manga source URL directly in the Cloudflare WebView dialog for manual verification. */
fun openMangaSourceInWebView(url: String) {
    MangaCloudflare.openInWebView(url)
}

@Composable
fun MangaCloudflareHost() {
    val request by MangaCloudflare.pending.collectAsState()
    request?.let { MangaCloudflareDialog(it) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MangaCloudflareDialog(request: MangaCloudflare.Request) {
    var webView by remember(request) { mutableStateOf<WebView?>(null) }
    var currentUrl by remember(request) { mutableStateOf(request.url) }
    var completed by remember(request) { mutableStateOf(false) }

    val initialClearance = remember(request) {
        runCatching {
            extractCfClearance(CookieManager.getInstance().getCookie(request.url))
        }.getOrNull()
    }

    fun finish(solved: Boolean) {
        if (completed) return
        completed = true
        runCatching { CookieManager.getInstance().flush() }
        val ua = webView?.settings?.userAgentString
        MangaCloudflare.complete(request, solved = solved, userAgent = ua)
    }

    fun checkClearance(pageUrl: String?): Boolean {
        if (completed) return true
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val primary = extractCfClearance(cm.getCookie(request.url))
        val secondary = if (!pageUrl.isNullOrBlank() && pageUrl != request.url) {
            extractCfClearance(cm.getCookie(pageUrl))
        } else {
            null
        }
        val token = secondary ?: primary
        if (token != null && token != initialClearance) {
            finish(solved = true)
            return true
        }
        return false
    }

    LaunchedEffect(request) {
        if (request.manual) return@LaunchedEffect
        while (isActive && !completed) {
            delay(700L)
            if (checkClearance(currentUrl)) break
        }
    }

    Dialog(
        onDismissRequest = {
            if (!completed) {
                completed = true
                MangaCloudflare.cancel(request)
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(HarborColors.Canvas)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HarborColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = HarborColors.Accent,
                    modifier = Modifier.size(20.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = "Verify you're human",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = HarborColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = request.host,
                        fontSize = 12.sp,
                        color = HarborColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (request.manual) {
                    TextButton(onClick = { finish(solved = true) }) {
                        Text("Done")
                    }
                }
                TextButton(
                    onClick = {
                        if (!completed) {
                            completed = true
                            MangaCloudflare.cancel(request)
                        }
                    },
                ) {
                    Text("Cancel")
                }
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            AndroidView(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webView = this
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            loadsImagesAutomatically = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                        }
                        MangaCloudflare.setWebViewUserAgent(settings.userAgentString)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                if (!url.isNullOrBlank()) currentUrl = url
                                if (!request.manual) {
                                    checkClearance(url)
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

private fun extractCfClearance(cookieHeader: String?): String? {
    if (cookieHeader.isNullOrBlank()) return null
    return cookieHeader.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("cf_clearance=") }
        ?.substringAfter("cf_clearance=")
        ?.takeIf { it.isNotBlank() }
}
