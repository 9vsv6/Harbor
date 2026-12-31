package app.harbor.android.data.manga.cloudflare

import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Cloudflare checks met by extensions of every kind (Mihon, Mangayomi, LNReader, CloudStream): one check
 * per site, passed in a WebView, and its pass used for every request to that site until it runs out.
 */
object MangaCloudflare {
    class Request(
        val url: String,
        val host: String,
        internal val deferred: CompletableDeferred<Boolean>,
        val manual: Boolean = false,
        /** For a check you opened: loads again what it held up. */
        val onPassed: () -> Unit = {},
    )

    private data class Clearance(
        val solvedAt: Long,
        val expiresAt: Long,
    )

    // Under NetworkHelper's 2-minute call timeout, so a solved request still has time to retry.
    private const val SOLVE_TIMEOUT_MS = 90_000L
    private const val COLLECTOR_GRACE_MS = 1_500L
    private const val BACKGROUND_TIMEOUT_MS = 30_000L
    private const val CLEARANCE_TTL_MS = 25L * 60L * 1000L
    private const val PEEK_BODY_BYTES = 24_000L

    private val CHALLENGE_MARKERS = listOf(
        "just a moment...",
        "cf-browser-verification",
        "/cdn-cgi/challenge-platform/",
        "__cf_chl_",
        "checking your browser before accessing",
        "attention required! | cloudflare",
        "enable javascript and cookies to continue",
    )

    /** Sites are checked side by side, so a stubborn one holds up no other; each check is a page of its own, so not too many. */
    private val turns = Semaphore(3)
    private val activeSolvesLock = Any()
    private val activeSolves = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val clearances = ConcurrentHashMap<String, Clearance>()
    /** Sites you've told to stop asking, until when: each page they load would otherwise ask again. */
    private val ignoredUntil = ConcurrentHashMap<String, Long>()
    private const val IGNORE_MS = 10L * 60L * 1000L
    /** Sites whose check just failed, until when: a page of 30 pictures must not wait for 30 checks. */
    private val restUntil = ConcurrentHashMap<String, Long>()
    private const val REST_MS = 60_000L

    /** Sites with a pass in the WebView's cookies, kept across restarts: only these are looked up there. */
    @Volatile
    private var passed: Set<String> = emptySet()
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: android.content.Context) {
        appContext = context.applicationContext
        prefs = context.getSharedPreferences("cloudflare", android.content.Context.MODE_PRIVATE)
        passed = prefs?.getStringSet("passed", null)?.toSet().orEmpty()
    }

    private fun remember(host: String) {
        clearances[host] = System.currentTimeMillis().let { Clearance(solvedAt = it, expiresAt = it + CLEARANCE_TTL_MS) }
        ignoredUntil.remove(host)
        restUntil.remove(host)
        synchronized(this) {
            if (host in passed) return
            passed = passed + host
            prefs?.edit()?.putStringSet("passed", passed)?.apply()
        }
    }

    /** Is there a pass for [url], from this session or an earlier one? Quick to say no: most sites never ask. */
    fun hasPass(url: okhttp3.HttpUrl): Boolean {
        val host = url.host
        // A pass covers the site's other names too, where its pictures often are.
        if (passed.none { host == it || host.endsWith("." + it.removePrefix("www.")) }) return false
        return hasStoredClearance(url.toString())
    }

    /** The cookies and user agent that go with [url]'s pass, or null when it has none. */
    fun sessionFor(url: String): Pair<String, String>? {
        val address = url.toHttpUrlOrNull()?.takeIf(::hasPass) ?: return null
        val cookies = runCatching { android.webkit.CookieManager.getInstance().getCookie(address.toString()) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return cookies to userAgent()
    }

    private val _pending = MutableStateFlow<List<Request>>(emptyList())
    val pending: StateFlow<List<Request>> = _pending.asStateFlow()

    @Volatile
    private var webViewUserAgent: String? = null

    @Volatile
    var appContext: android.content.Context? = null

    /** The agent a check is passed with. A pass only counts with that same agent, so requests send it too. */
    fun userAgent(): String = app.harbor.android.data.extensions.ExtensionNet.browserAgent()

    /** This device's own browser: its WebView's agent, written as Chrome writes it. */
    fun deviceAgent(): String? = webViewUserAgent ?: appContext?.let { ctx ->
        runCatching { browserUserAgent(android.webkit.WebSettings.getDefaultUserAgent(ctx)) }.getOrNull()
    }?.also { webViewUserAgent = it }

    /** Chrome's own agent string from a WebView's: without "; wv" and the "Version/4.0" WebViews add. */
    fun browserUserAgent(ua: String): String =
        ua.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)* """), "")

    /** A Cloudflare pass for [url] in the WebView's cookies, kept from an earlier visit (even before a restart). */
    fun hasStoredClearance(url: String): Boolean = runCatching {
        android.webkit.CookieManager.getInstance().getCookie(url)?.split(';')?.any { it.trim().startsWith("cf_clearance=") } == true
    }.getOrDefault(false)

    fun isChallenge(response: Response): Boolean {
        val cfMitigated = response.header("cf-mitigated")?.lowercase().orEmpty()
        if (cfMitigated.contains("challenge")) return true

        if (response.code != 403 && response.code != 503) return false
        val server = response.header("server")?.lowercase().orEmpty()
        if (!server.contains("cloudflare")) return false

        return hasMarkers(runCatching { response.peekBody(PEEK_BODY_BYTES).string() }.getOrDefault(""))
    }

    /** The same, for a page already read: [headers] by lower-case name. */
    fun isChallenge(status: Int, headers: Map<String, String>, body: String): Boolean =
        headers["cf-mitigated"].orEmpty().contains("challenge", true) ||
            (status == 403 || status == 503) && headers["server"].orEmpty().contains("cloudflare", true) && hasMarkers(body)

    private fun hasMarkers(body: String): Boolean {
        val start = body.take(PEEK_BODY_BYTES.toInt()).lowercase()
        return CHALLENGE_MARKERS.any { it in start }
    }

    fun hasValidClearance(host: String): Boolean {
        val key = host.lowercase()
        val cached = clearances[key] ?: return false
        if (System.currentTimeMillis() > cached.expiresAt) {
            clearances.remove(key, cached)
            return false
        }
        return true
    }

    fun invalidate(host: String) {
        clearances.remove(host.lowercase())
    }

    /**
     * Called from OkHttp's interceptor thread (never the main thread).
     * Publishes a solve request for [MangaCloudflareHost] and blocks up to 120 s.
     * Concurrent requests for the same host share a single solve attempt.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun requestSolveBlocking(url: String, failedAfterMs: Long = 0L): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val host = hostOf(url) ?: return false
        if (maxOf(ignoredUntil[host] ?: 0L, restUntil[host] ?: 0L) > System.currentTimeMillis()) return false

        // If another request for this host already solved the challenge after ours started, reuse it.
        if (failedAfterMs > 0L) {
            val existingClearance = clearances[host]
            if (existingClearance != null &&
                existingClearance.solvedAt > failedAfterMs &&
                System.currentTimeMillis() <= existingClearance.expiresAt
            ) {
                return true
            }
        }

        val (deferred, isLeader) = synchronized(activeSolvesLock) {
            val existing = activeSolves[host]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<Boolean>()
                activeSolves[host] = created
                created to true
            }
        }

        return runBlocking {
            if (!isLeader) {
                return@runBlocking withTimeoutOrNull(SOLVE_TIMEOUT_MS) { deferred.await() } ?: false
            }

            try {
                withTimeoutOrNull(SOLVE_TIMEOUT_MS) { turns.withPermit {
                    // Re-check clearance in case it became valid while waiting for another host's dialog.
                    if (failedAfterMs > 0L) {
                        val refreshed = clearances[host]
                        if (refreshed != null &&
                            refreshed.solvedAt > failedAfterMs &&
                            System.currentTimeMillis() <= refreshed.expiresAt
                        ) {
                            deferred.complete(true)
                            return@withPermit true
                        }
                    }

                    // No screen to show a banner (background work, the app closed): pass it with a WebView
                    // that's never shown, as Mihon does, and give up after its 30 s.
                    if (_pending.subscriptionCount.value == 0) {
                        val hasCollector = withTimeoutOrNull(COLLECTOR_GRACE_MS) {
                            _pending.subscriptionCount.first { it > 0 }
                            true
                        } ?: false
                        if (!hasCollector) {
                            val ctx = appContext
                            val solved = ctx != null && runCatching { solveWithoutScreen(ctx, url, host, BACKGROUND_TIMEOUT_MS) }.getOrDefault(false)
                            if (solved) remember(host)
                            deferred.complete(solved)
                            return@withPermit solved
                        }
                    }

                    clearances.remove(host)
                    val request = Request(url = url, host = host, deferred = deferred, manual = false)
                    _pending.update { it + request }
                    try {
                        val solved = withTimeoutOrNull(SOLVE_TIMEOUT_MS) { deferred.await() } ?: false
                        deferred.complete(solved)
                        solved
                    } finally {
                        _pending.update { it - request }
                    }
                } } ?: false
            } finally {
                if (!deferred.isCompleted) deferred.complete(false)
                if (!deferred.getCompleted()) restUntil[host] = System.currentTimeMillis() + REST_MS
                activeSolves.remove(host, deferred)
            }
        }
    }

    fun complete(request: Request, solved: Boolean) {
        if (solved) remember(request.host)
        request.deferred.complete(solved)
        _pending.update { it - request }
    }

    /** "Ignore" on the banner: this check fails, and the site doesn't ask again for a while. */
    fun ignore(request: Request) {
        ignoredUntil[request.host] = System.currentTimeMillis() + IGNORE_MS
        cancel(request)
    }

    fun cancel(request: Request) {
        request.deferred.complete(false)
        _pending.update { it - request }
    }

    /** Opens [url] in the Cloudflare WebView dialog so the user can solve a challenge manually. */
    fun openInWebView(url: String, onPassed: () -> Unit = {}) {
        val host = hostOf(url) ?: return
        ignoredUntil.remove(host)
        restUntil.remove(host)
        if (_pending.value.any { it.manual }) return
        val request = Request(
            url = url,
            host = host,
            deferred = CompletableDeferred(),
            manual = true,
            onPassed = onPassed,
        )
        _pending.update { it + request }
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host?.lowercase()?.takeIf { it.isNotBlank() } }.getOrNull()
}
