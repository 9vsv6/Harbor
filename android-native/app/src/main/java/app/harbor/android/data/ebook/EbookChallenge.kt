package app.harbor.android.data.ebook

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Mirrors PC src-tauri/src/source_challenge.rs and cf_solver.rs.
 * Detects Cloudflare / DLE browser verification challenges and coordinates an interactive
 * Android WebView dialog so the user can complete the challenge and cache host cookies + UA.
 */
object EbookChallengeManager {
    data class Clearance(val cookie: String, val userAgent: String, val expiresAt: Long)

    data class ChallengeRequest(
        val url: String,
        val host: String,
        internal val deferred: CompletableDeferred<Clearance?>,
    )

    private const val CLEARANCE_TTL_MS = 25L * 60 * 1000
    private val solveLock = Mutex()
    private val clearances = ConcurrentHashMap<String, Clearance>()
    private val _pending = MutableStateFlow<ChallengeRequest?>(null)
    val pending = _pending.asStateFlow()

    fun isChallengeResponse(status: Int, headers: Map<String, String>, body: String): Boolean {
        val cfMitigated = headers["cf-mitigated"]?.lowercase().orEmpty()
        if (cfMitigated.contains("challenge")) return true
        val prefix = body.take(24_000).lowercase()
        if (prefix.contains("pow_nonce") && (prefix.contains("/_c") || prefix.contains("/_v"))) return true
        if (status in setOf(403, 503)) {
            val markers = listOf(
                "just a moment...",
                "cf-browser-verification",
                "/cdn-cgi/challenge-platform/",
                "__cf_chl_",
                "checking your browser before accessing",
                "attention required! | cloudflare",
            )
            if (markers.any { prefix.contains(it) }) return true
        }
        return false
    }

    fun clearanceFor(url: String): Clearance? {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return null
        val cached = clearances[host]
            ?: return app.harbor.android.data.manga.cloudflare.MangaCloudflare.sessionFor(url)?.let { (cookie, agent) -> Clearance(cookie, agent, Long.MAX_VALUE) }
        if (System.currentTimeMillis() > cached.expiresAt) {
            clearances.remove(host)
            return null
        }
        return cached
    }

    fun invalidate(url: String) {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return
        clearances.remove(host)
    }

    /** Suspends until the user solves (or cancels) the challenge in EbookChallengeDialog. */
    suspend fun requestSolve(url: String): Clearance? = solveLock.withLock {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return@withLock null
        val deferred = CompletableDeferred<Clearance?>()
        val request = ChallengeRequest(url, host, deferred)
        _pending.value = request
        try {
            withTimeoutOrNull(120_000L) { deferred.await() }
        } finally {
            if (_pending.value == request) _pending.value = null
        }
    }

    fun complete(request: ChallengeRequest, cookie: String?, userAgent: String?) {
        val clearance = if (!cookie.isNullOrBlank()) {
            Clearance(cookie, userAgent.orEmpty(), System.currentTimeMillis() + CLEARANCE_TTL_MS).also {
                clearances[request.host] = it
            }
        } else null
        request.deferred.complete(clearance)
        if (_pending.value == request) _pending.value = null
    }

    fun cancel(request: ChallengeRequest) {
        request.deferred.complete(null)
        if (_pending.value == request) _pending.value = null
    }
}
