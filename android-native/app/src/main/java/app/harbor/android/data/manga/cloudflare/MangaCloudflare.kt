package app.harbor.android.data.manga.cloudflare

import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates interactive WebView solving for Cloudflare challenges encountered by
 * Mihon/Tachiyomi manga sources.
 */
object MangaCloudflare {
    data class Request(
        val url: String,
        val host: String,
        internal val deferred: CompletableDeferred<Boolean>,
        val manual: Boolean = false,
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

    private val uiMutex = Mutex()
    private val activeSolvesLock = Any()
    private val activeSolves = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val clearances = ConcurrentHashMap<String, Clearance>()
    /** Sites you've told to stop asking, until when: each page they load would otherwise ask again. */
    private val ignoredUntil = ConcurrentHashMap<String, Long>()
    private const val IGNORE_MS = 10L * 60L * 1000L

    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    @Volatile
    private var webViewUserAgent: String? = null

    @Volatile
    var appContext: android.content.Context? = null

    /**
     * The agent the solving WebView uses. After a restart no WebView has run yet, but a pass from before
     * is still in the cookies, and it only counts with the same agent: the WebView's default, made to
     * look like Chrome as the solver does.
     */
    fun userAgent(): String? = webViewUserAgent ?: appContext?.let { ctx ->
        runCatching { browserUserAgent(android.webkit.WebSettings.getDefaultUserAgent(ctx)) }.getOrNull()
    }?.also { webViewUserAgent = it }

    /** Chrome's own agent string from a WebView's: without "; wv" and the "Version/4.0" WebViews add. */
    fun browserUserAgent(ua: String): String =
        ua.replace("; wv)", ")").replace(Regex("""Version/\d+(\.\d+)* """), "")

    /** A Cloudflare pass for [url] in the WebView's cookies, kept from an earlier visit (even before a restart). */
    fun hasStoredClearance(url: String): Boolean = runCatching {
        android.webkit.CookieManager.getInstance().getCookie(url)?.split(';')?.any { it.trim().startsWith("cf_clearance=") } == true
    }.getOrDefault(false)

    fun setWebViewUserAgent(userAgent: String?) {
        if (!userAgent.isNullOrBlank()) {
            webViewUserAgent = userAgent
        }
    }

    fun isChallenge(response: Response): Boolean {
        val cfMitigated = response.header("cf-mitigated")?.lowercase().orEmpty()
        if (cfMitigated.contains("challenge")) return true

        if (response.code != 403 && response.code != 503) return false
        val server = response.header("server")?.lowercase().orEmpty()
        if (!server.contains("cloudflare")) return false

        val bodyPrefix = runCatching {
            response.peekBody(PEEK_BODY_BYTES).string().lowercase()
        }.getOrDefault("")
        if (bodyPrefix.isEmpty()) return false

        return CHALLENGE_MARKERS.any { bodyPrefix.contains(it) }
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
    fun requestSolveBlocking(url: String, failedAfterMs: Long = 0L): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val host = hostOf(url) ?: return false
        if ((ignoredUntil[host] ?: 0L) > System.currentTimeMillis()) return false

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
                withTimeoutOrNull(SOLVE_TIMEOUT_MS) { uiMutex.withLock {
                    // Re-check clearance in case it became valid while waiting for another host's dialog.
                    if (failedAfterMs > 0L) {
                        val refreshed = clearances[host]
                        if (refreshed != null &&
                            refreshed.solvedAt > failedAfterMs &&
                            System.currentTimeMillis() <= refreshed.expiresAt
                        ) {
                            deferred.complete(true)
                            return@withLock true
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
                            if (solved) {
                                val now = System.currentTimeMillis()
                                clearances[host] = Clearance(solvedAt = now, expiresAt = now + CLEARANCE_TTL_MS)
                            }
                            deferred.complete(solved)
                            return@withLock solved
                        }
                    }

                    // A check the user opened by hand stays up: this one waits its turn.
                    _pending.value?.takeIf { it.manual && !it.deferred.isCompleted }?.let { open ->
                        withTimeoutOrNull(SOLVE_TIMEOUT_MS) { open.deferred.await() }
                    }
                    clearances.remove(host)
                    val request = Request(url = url, host = host, deferred = deferred, manual = false)
                    _pending.value = request
                    try {
                        val solved = withTimeoutOrNull(SOLVE_TIMEOUT_MS) { deferred.await() } ?: false
                        deferred.complete(solved)
                        solved
                    } finally {
                        if (_pending.value == request) _pending.value = null
                    }
                } } ?: false
            } finally {
                if (!deferred.isCompleted) deferred.complete(false)
                activeSolves.remove(host, deferred)
            }
        }
    }

    fun complete(request: Request, solved: Boolean, userAgent: String? = null) {
        if (!userAgent.isNullOrBlank()) {
            webViewUserAgent = userAgent
        }
        if (solved) {
            val now = System.currentTimeMillis()
            clearances[request.host] = Clearance(
                solvedAt = now,
                expiresAt = now + CLEARANCE_TTL_MS,
            )
        }
        request.deferred.complete(solved)
        if (_pending.value == request) _pending.value = null
    }

    /** "Ignore" on the banner: this check fails, and the site doesn't ask again for a while. */
    fun ignore(request: Request) {
        ignoredUntil[request.host] = System.currentTimeMillis() + IGNORE_MS
        cancel(request)
    }

    fun cancel(request: Request) {
        request.deferred.complete(false)
        if (_pending.value == request) _pending.value = null
    }

    /** Opens [url] in the Cloudflare WebView dialog so the user can solve a challenge manually. */
    fun openInWebView(url: String) {
        val host = hostOf(url) ?: return
        ignoredUntil.remove(host)
        val current = _pending.value
        if (current != null && !current.deferred.isCompleted) return
        _pending.value = Request(
            url = url,
            host = host,
            deferred = CompletableDeferred(),
            manual = true,
        )
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host?.lowercase()?.takeIf { it.isNotBlank() } }.getOrNull()
}
