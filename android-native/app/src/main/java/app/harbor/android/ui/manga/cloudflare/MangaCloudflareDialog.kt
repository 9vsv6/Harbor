package app.harbor.android.ui.manga.cloudflare

import app.harbor.android.ui.theme.glass
import app.harbor.android.ui.theme.glassWindow
import app.harbor.android.ui.theme.harborPage
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import app.harbor.android.i18n.Icon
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
import app.harbor.android.data.extensions.ExtensionNet
import app.harbor.android.data.manga.MangaSource
import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import app.harbor.android.data.manga.cloudflare.configureSolverWebView
import app.harbor.android.data.manga.cloudflare.extractCfClearance
import app.harbor.android.data.manga.cloudflare.tapCheckbox
import app.harbor.android.i18n.Text
import app.harbor.android.ui.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Opens a manga source URL directly in the Cloudflare WebView dialog for manual verification. */
fun openMangaSourceInWebView(url: String, onPassed: () -> Unit = {}) {
    MangaCloudflare.openInWebView(url, onPassed)
}

/**
 * Beside the source: opens its site to pass its Cloudflare check by hand. It lights up when the site is
 * turning Harbor away or waiting for a check. With every source at once, it asks which one first.
 */
@Composable
internal fun CloudflareButton(
    chosen: MangaSource?,
    sources: List<MangaSource>,
    blocked: (MangaSource) -> Boolean,
    onPassed: () -> Unit = {},
    site: suspend (MangaSource) -> String,
) {
    val open = remember(sources) { sources.filter { it.baseUrl.startsWith("http") } }
    if (if (chosen == null) open.isEmpty() else open.none { it.id == chosen.id }) return
    val pending by MangaCloudflare.pending.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    fun wants(source: MangaSource): Boolean {
        val host = runCatching { java.net.URI(ExtensionNet.moved(source.baseUrl)).host }.getOrNull()
        return blocked(source) || (host != null && pending.any { !it.manual && it.host.removePrefix("www.") == host.lowercase().removePrefix("www.") })
    }
    val lit = if (chosen != null) wants(chosen) else open.any(::wants)
    val label = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 500
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.height(40.dp).widthIn(min = 48.dp).clip(shape)
            .background(if (lit) CloudflareOrange.copy(alpha = 0.18f) else HarborColors.ElevatedSolid.copy(alpha = 0.42f))
            .border(1.dp, if (lit) CloudflareOrange else HarborColors.EdgeSoft, shape)
            .clickable { if (chosen != null) scope.launch { openMangaSourceInWebView(site(chosen), onPassed) } else picking = true }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        Icon(androidx.compose.ui.res.painterResource(app.harbor.android.R.drawable.logo_cloudflare), if (label) null else "Cloudflare check", tint = Color.Unspecified, modifier = Modifier.size(24.dp))
        if (label) Text(if (lit) "Needs a check" else "Cloudflare", color = HarborColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
    if (picking) app.harbor.android.ui.manga.SourcePickerSheet("Open a source's site", null, Icons.Rounded.VerifiedUser, open.sortedByDescending(::wants), null, onClose = { picking = false }) { id ->
        open.firstOrNull { it.id == id }?.let { scope.launch { openMangaSourceInWebView(site(it), onPassed) } }
    }
}

private val CloudflareOrange = Color(0xFFF38020)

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

/** How long the hidden WebView tries alone before the banner asks you. */
private const val BANNER_AFTER_MS = 15_000L

/** How long a check with no banner to show (no Manga screen open) tries before it fails. */
private const val QUIET_LIMIT_MS = 30_000L

@Composable
fun MangaCloudflareHost() {
    val pending by MangaCloudflare.pending.collectAsState()
    // Those that have tried for a while: one banner at a time, the longest waiting first.
    val slow = remember { androidx.compose.runtime.mutableStateListOf<MangaCloudflare.Request>() }
    pending.forEach { request -> androidx.compose.runtime.key(request) { CloudflareCheck(request, slow, banner = pending.none { it.manual } && pending.firstOrNull { it in slow } === request) } }
}

@Composable
private fun CloudflareCheck(request: MangaCloudflare.Request, slow: MutableList<MangaCloudflare.Request>, banner: Boolean) {
    // A check you started yourself opens straight away; one a source hit shows a small banner instead
    // (the user's pick), while a hidden WebView tries to pass it on its own.
    var opened by remember(request) { mutableStateOf(request.manual) }
    val solver = remember(request) { CloudflareSolver(request) }

    LaunchedEffect(request) {
        var ticks = 0
        while (isActive && !solver.completed) {
            delay(700L)
            if (solver.check(solver.currentUrl)) break
            // Every few seconds, press the checkbox if Cloudflare is showing one.
            ticks++
            if (!request.manual && ticks % 4 == 0) solver.webView?.let { tapCheckbox(it) }
        }
    }

    if (opened) MangaCloudflareDialog(request, solver)
    else {
        // Laid out at a phone's size so the challenge runs as it would on screen, but clipped to nothing.
        Box(Modifier.size(1.dp).clipToBounds()) {
            SolverWebView(request, solver, Modifier.requiredSize(390.dp, 720.dp))
        }
        // Quiet first: most checks pass on their own within seconds (some sites ask every few minutes), so
        // the banner only comes up when the hidden try is taking a while.
        androidx.compose.runtime.DisposableEffect(request) { onDispose { slow.remove(request) } }
        LaunchedEffect(request) { kotlinx.coroutines.delay(BANNER_AFTER_MS); slow += request }
        // No Manga screen, so no banner to answer: give up after Mihon's 30 s rather than holding the
        // source for the full limit. With the banner up you get the whole time to press Open.
        LaunchedEffect(request) {
            kotlinx.coroutines.delay(QUIET_LIMIT_MS)
            if (!opened && CloudflareBannerGate.open == 0) solver.cancel()
        }
        if (banner && CloudflareBannerGate.open > 0) CloudflareBanner(request.host, onIgnore = { solver.ignore() }, onOpen = { opened = true })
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
                    .shadow(12.dp, RoundedCornerShape(18.dp))
                    .glassWindow(RoundedCornerShape(18.dp), lerp(HarborColors.SurfaceSolid, HarborColors.ElevatedSolid, 0.78f).copy(alpha = 0.949f), HarborColors.EdgeSoft)
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val context = androidx.compose.ui.platform.LocalContext.current
                val icon = remember(host) { sourceIconFor(context, host) }
                var iconFailed by remember(host) { mutableStateOf(false) }
                Box(Modifier.size(36.dp).glass(RoundedCornerShape(9.dp), HarborColors.Elevated), contentAlignment = Alignment.Center) {
                    if (icon != null && !iconFailed) coil.compose.AsyncImage(
                        model = icon, contentDescription = null, onError = { iconFailed = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                    else Icon(Icons.Rounded.VerifiedUser, null, tint = HarborColors.Accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text("Cloudflare check", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = HarborColors.Ink, maxLines = 1)
                    Text("$host needs a check. Still trying on its own\u2026", fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    private val initialClearance = runCatching { extractCfClearance(CookieManager.getInstance().getCookie(request.url)) }.getOrNull()

    fun finish(solved: Boolean) {
        if (completed) return
        completed = true
        runCatching { CookieManager.getInstance().flush() }
        MangaCloudflare.complete(request, solved = solved)
        // A check you opened yourself: what it held up can load now.
        if (solved && request.manual) {
            app.harbor.android.data.manga.MangaApi.clearCache()
            app.harbor.android.data.manga.MangaSources.bump()
            request.onPassed()
        }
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
                configureSolverWebView(this)
                webViewClient = object : WebViewClient() {
                    // Also for the sites that change page without loading a new one.
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        solver.canGoBack = view.canGoBack()
                        solver.canGoForward = view.canGoForward()
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (!url.isNullOrBlank()) solver.currentUrl = url
                        solver.check(url)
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

@Composable
internal fun WebBarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(icon, label, tint = if (enabled) HarborColors.Ink else HarborColors.Ink.copy(alpha = 0.28f), modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun MangaCloudflareDialog(request: MangaCloudflare.Request, solver: CloudflareSolver) {
    Dialog(
        // The system's Back goes back through the site first, then closes it.
        onDismissRequest = { if (solver.canGoBack) solver.webView?.goBack() else solver.cancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().harborPage().statusBarsPadding().navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().background(HarborColors.Surface).padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebBarButton(Icons.Rounded.Close, "Close") { solver.cancel() }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    if (request.manual) {
                        // You opened the site: it may have no check at all.
                        app.harbor.android.i18n.NameText(request.host, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = HarborColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("If it shows a check, complete it, then tap Done.", fontSize = 12.sp, lineHeight = 16.sp, color = HarborColors.InkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else {
                        Text(text = "Verify you're human", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = HarborColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(text = request.host, fontSize = 12.sp, color = HarborColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                WebBarButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", solver.canGoBack) { solver.webView?.goBack() }
                WebBarButton(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", solver.canGoForward) { solver.webView?.goForward() }
                if (request.manual) TextButton(onClick = { solver.finish(solved = true) }) { Text("Done") }
            }
            HorizontalDivider(color = HarborColors.EdgeSoft)
            SolverWebView(request, solver, Modifier.weight(1f).fillMaxWidth())
        }
    }
}
