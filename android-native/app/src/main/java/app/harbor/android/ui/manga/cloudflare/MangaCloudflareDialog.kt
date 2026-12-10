package app.harbor.android.ui.manga.cloudflare

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
import androidx.compose.runtime.mutableIntStateOf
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

/** How many Manga screens are showing: the banner waits until there's one (the user's pick). */
object CloudflareBannerGate {
    var open by mutableIntStateOf(0)
}

/** The icon of the source that hit the check: its extension's own, else the site's. */
private fun sourceIconFor(context: android.content.Context, host: String): Any? {
    fun same(url: String?): Boolean {
        val h = runCatching { java.net.URI(url ?: return false).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: return false
        val want = host.removePrefix("www.")
        return h == want || h.endsWith(".$want") || want.endsWith(".$h")
    }
    app.harbor.android.data.manga.tachiyomi.TachiyomiLoader.installed.value.firstOrNull { ext ->
        ext.sources.any { same((it as? eu.kanade.tachiyomi.source.online.HttpSource)?.baseUrl) }
    }?.let { ext -> runCatching { context.packageManager.getApplicationIcon(ext.pkgName) }.getOrNull()?.let { return it } }
    app.harbor.android.data.manga.MangaPluginStore.mangayomiSources.value.firstOrNull { same(it.baseUrl) }?.iconUrl?.let { return it }
    app.harbor.android.data.manga.MangaPluginStore.plugins.value.firstOrNull { same(it.baseUrl) }?.icon?.let { return it }
    return "https://$host/favicon.ico"
}

@Composable
fun MangaCloudflareHost() {
    val pending by MangaCloudflare.pending.collectAsState()
    val request = pending ?: return
    // A check you started yourself opens straight away; one a source hit shows a small banner instead
    // (the user's pick), while a hidden WebView tries to pass it on its own.
    var opened by remember(request) { mutableStateOf(request.manual) }
    val solver = remember(request) { CloudflareSolver(request) }

    LaunchedEffect(request) {
        if (request.manual) return@LaunchedEffect
        var ticks = 0
        while (isActive && !solver.completed) {
            delay(700L)
            if (solver.check(solver.currentUrl)) break
            // Every few seconds, press the checkbox if Cloudflare is showing one.
            ticks++
            if (ticks % 4 == 0) solver.webView?.let { tapCheckbox(it) }
        }
    }

    if (opened) MangaCloudflareDialog(request, solver)
    else {
        // Laid out at a phone's size so the challenge runs as it would on screen, but clipped to nothing.
        Box(Modifier.size(1.dp).clipToBounds()) {
            SolverWebView(request, solver, Modifier.requiredSize(390.dp, 720.dp))
        }
        if (CloudflareBannerGate.open > 0) CloudflareBanner(request.host, onIgnore = { solver.ignore() }, onOpen = { opened = true })
    }
}

/** The banner across the top: which site wants a check, Ignore and Open. */
@Composable
private fun CloudflareBanner(host: String, onIgnore: () -> Unit, onOpen: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    Popup(alignment = Alignment.TopCenter, properties = PopupProperties(focusable = false)) {
        AnimatedVisibility(shown, enter = slideInVertically { -it } + fadeIn()) {
            Row(
                // A tablet's search box sits at the top right: the banner goes just under it.
                Modifier.statusBarsPadding().padding(top = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) 56.dp else 0.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 520.dp).fillMaxWidth()
                    .shadow(12.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                    .background(Color(0xF2232427)).border(1.dp, HarborColors.EdgeSoft, RoundedCornerShape(18.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val icon = remember(host) { sourceIconFor(context, host) }
                var iconFailed by remember(host) { mutableStateOf(false) }
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(HarborColors.Elevated), contentAlignment = Alignment.Center) {
                    if (icon != null && !iconFailed) coil.compose.AsyncImage(
                        model = icon, contentDescription = null, onError = { iconFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                    else Icon(Icons.Rounded.VerifiedUser, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Cloudflare check", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = HarborColors.Ink, maxLines = 1)
                    Text("$host wants a quick check. Trying on its own\u2026", fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onIgnore) { Text("Ignore", color = HarborColors.InkMuted) }
                TextButton(onClick = onOpen) { Text("Open", color = HarborColors.Accent, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** One check's state, shared by the hidden WebView and the one you open. */
private class CloudflareSolver(val request: MangaCloudflare.Request) {
    var webView: WebView? = null
    var completed = false
    var currentUrl: String = request.url
    private val initialClearance = runCatching { extractCfClearance(CookieManager.getInstance().getCookie(request.url)) }.getOrNull()

    fun finish(solved: Boolean) {
        if (completed) return
        completed = true
        runCatching { CookieManager.getInstance().flush() }
        MangaCloudflare.complete(request, solved = solved, userAgent = webView?.settings?.userAgentString)
    }

    fun cancel() {
        if (completed) return
        completed = true
        MangaCloudflare.cancel(request)
    }

    fun ignore() {
        if (completed) return
        completed = true
        MangaCloudflare.ignore(request)
    }

    fun check(pageUrl: String?): Boolean {
        if (completed) return true
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val primary = extractCfClearance(cm.getCookie(request.url))
        val sameHost = runCatching { java.net.URI(pageUrl).host.equals(request.host, ignoreCase = true) }.getOrDefault(false)
        val secondary = if (!pageUrl.isNullOrBlank() && pageUrl != request.url && sameHost) extractCfClearance(cm.getCookie(pageUrl)) else null
        val token = secondary ?: primary
        if (token != null && token != initialClearance) {
            finish(solved = true)
            return true
        }
        return false
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SolverWebView(request: MangaCloudflare.Request, solver: CloudflareSolver, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                solver.webView = this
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
                // Look like Chrome rather than an app's WebView: Cloudflare scores "; wv" and the
                // X-Requested-With header against you. The same agent then goes with the source's requests.
                settings.userAgentString = browserUserAgent(settings.userAgentString)
                if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    runCatching { androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet()) }
                }
                MangaCloudflare.setWebViewUserAgent(settings.userAgentString)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        if (!url.isNullOrBlank()) solver.currentUrl = url
                        if (!request.manual) solver.check(url)
                    }
                }
                loadUrl(request.url)
            }
        },
        onRelease = { view ->
            if (solver.webView === view) solver.webView = null
            // A pending tap would land on a destroyed WebView.
            view.handler?.removeCallbacksAndMessages(null)
            view.stopLoading()
            view.destroy()
        },
    )
}

private fun browserUserAgent(ua: String): String = MangaCloudflare.browserUserAgent(ua)

/** Finds Cloudflare's "Verify you are human" box on the page: its place and the page's width, or "". */
private const val FIND_CHECKBOX_JS = """(function(){
  var el = document.querySelector('iframe[src*="challenges.cloudflare.com"]');
  if (!el) { var i = document.querySelector('input[name="cf-turnstile-response"]'); if (i) el = i.parentElement; }
  if (!el) el = document.querySelector('.cf-turnstile, #turnstile-wrapper, [id^="cf-chl-widget"]');
  if (!el) return '';
  var r = el.getBoundingClientRect();
  if (r.width < 20 || r.height < 20) return '';
  if (r.top < 0 || r.bottom > window.innerHeight) { el.scrollIntoView({block: 'center'}); r = el.getBoundingClientRect(); }
  return [r.left, r.top, r.width, r.height, window.innerWidth].join(',');
})()"""

/**
 * Taps Cloudflare's checkbox when it shows one, as a real touch on the WebView (a script's click
 * doesn't count with Cloudflare): the box sits near the left of its frame, halfway down.
 */
private fun tapCheckbox(view: WebView) {
    view.evaluateJavascript(FIND_CHECKBOX_JS) { raw ->
        val parts = raw?.trim('"')?.split(',')?.mapNotNull { it.toFloatOrNull() } ?: return@evaluateJavascript
        if (parts.size != 5 || parts[4] <= 0f || view.width == 0) return@evaluateJavascript
        val scale = view.width / parts[4]
        val x = (parts[0] + minOf(30f, parts[2] / 2f)) * scale
        val y = (parts[1] + parts[3] / 2f) * scale
        val down = android.os.SystemClock.uptimeMillis()
        val press = android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        view.dispatchTouchEvent(press)
        press.recycle()
        view.postDelayed({
            val up = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
            view.dispatchTouchEvent(up)
            up.recycle()
        }, 90L)
    }
}

@Composable
private fun MangaCloudflareDialog(request: MangaCloudflare.Request, solver: CloudflareSolver) {
    Dialog(
        onDismissRequest = { solver.cancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(HarborColors.Canvas).statusBarsPadding().navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().background(HarborColors.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = Icons.Rounded.VerifiedUser, contentDescription = null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(text = "Verify you're human", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = HarborColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text = request.host, fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (request.manual) TextButton(onClick = { solver.finish(solved = true) }) { Text("Done") }
                TextButton(onClick = { solver.cancel() }) { Text("Cancel") }
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            SolverWebView(request, solver, Modifier.weight(1f).fillMaxWidth())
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
