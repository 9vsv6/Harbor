package app.harbor.android.data.manga.cloudflare

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Sets a WebView up to pass Cloudflare: scripts and storage on, and Chrome's agent rather than a WebView's. */
@SuppressLint("SetJavaScriptEnabled")
internal fun configureSolverWebView(view: WebView) {
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(true)
    cm.setAcceptThirdPartyCookies(view, true)
    view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        loadsImagesAutomatically = true
        useWideViewPort = true
        loadWithOverviewMode = true
    }
    // Cloudflare scores "; wv" and the X-Requested-With header against you. The same agent then goes
    // with the source's requests.
    view.settings.userAgentString = MangaCloudflare.browserUserAgent(view.settings.userAgentString)
    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        runCatching { androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(view.settings, emptySet()) }
    }
    MangaCloudflare.setWebViewUserAgent(view.settings.userAgentString)
}

/** The cf_clearance value in a Cookie header, or null. */
internal fun extractCfClearance(cookieHeader: String?): String? {
    if (cookieHeader.isNullOrBlank()) return null
    return cookieHeader.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("cf_clearance=") }
        ?.substringAfter("cf_clearance=")
        ?.takeIf { it.isNotBlank() }
}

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
internal fun tapCheckbox(view: WebView) {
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

/**
 * Passes a check with no screen at all, as Mihon does for library updates: a WebView that's never
 * shown, laid out at a phone's size so the page and its checkbox are where they'd be on screen.
 * Returns true once a new pass shows up in the cookies, false after [timeoutMs].
 */
internal suspend fun solveWithoutScreen(context: Context, url: String, host: String, timeoutMs: Long): Boolean =
    withContext(Dispatchers.Main) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withContext false
        val before = extractCfClearance(cm.getCookie(url))
        // A WebView in no window never draws, and Cloudflare's check waits on frames that never come.
        // So it gets a real window on a private display of our own that draws into a buffer nobody
        // sees: no permission needed, nothing on screen.
        val metrics = context.resources.displayMetrics
        val w = (390 * metrics.density).toInt()
        val h = (720 * metrics.density).toInt()
        val reader = android.media.ImageReader.newInstance(w, h, android.graphics.PixelFormat.RGBA_8888, 2)
        // Frames have to be taken, or drawing stops after the second.
        reader.setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, android.os.Handler(android.os.Looper.getMainLooper()))
        val displays = context.getSystemService(android.hardware.display.DisplayManager::class.java)
        val display = runCatching { displays.createVirtualDisplay("harbor-cloudflare", w, h, metrics.densityDpi, reader.surface, 0) }.getOrNull()
        if (display == null) { reader.close(); return@withContext false }
        val presentation = runCatching { android.app.Presentation(context, display.display) }.getOrNull()
        val view = runCatching { WebView(presentation?.context ?: context) }.getOrNull()
        if (view == null) { display.release(); reader.close(); return@withContext false }
        try {
            configureSolverWebView(view)
            // Nothing shows it, so it would count as hidden and lose priority: keep it up while it runs.
            view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            val inWindow = presentation != null && runCatching { presentation.setContentView(view); presentation.show() }.isSuccess
            if (!inWindow) {
                // No window after all: lay it out by hand, which passes the checks that need no frames.
                view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, w, h)
            }
            view.webViewClient = WebViewClient()
            view.loadUrl(url)
            withTimeoutOrNull(timeoutMs) {
                var ticks = 0
                while (true) {
                    delay(700L)
                    val now = extractCfClearance(cm.getCookie(url)) ?: extractCfClearance(cm.getCookie("https://$host/"))
                    if (now != null && now != before) {
                        cm.flush()
                        return@withTimeoutOrNull true
                    }
                    if (++ticks % 4 == 0) tapCheckbox(view)
                }
                @Suppress("UNREACHABLE_CODE")
                false
            } ?: false
        } finally {
            view.handler?.removeCallbacksAndMessages(null)
            view.stopLoading()
            runCatching { presentation?.dismiss() }
            view.destroy()
            display.release()
            reader.close()
        }
    }
