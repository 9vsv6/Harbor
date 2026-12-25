// Mihon's eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor: detects Cloudflare
// browser challenges, hands them to Harbor's interactive WebView dialog until cf_clearance is
// obtained, and retries once with the WebView's User-Agent and cookies.
package eu.kanade.tachiyomi.network.interceptor

import android.webkit.CookieManager
import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** With [ask] off, only passes that are already there are used; a site that wants a new one answers as it does. */
class CloudflareInterceptor(private val ask: Boolean = true) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val host = originalRequest.url.host.lowercase()
        val url = originalRequest.url.toString()

        // Reuse an already-solved WebView session for this host so subsequent requests don't re-challenge.
        // A pass kept in the WebView's cookies counts too: after a restart the source asked again every time.
        val outgoingRequest = if (MangaCloudflare.hasPass(originalRequest.url)) {
            applyWebViewSession(originalRequest)
        } else {
            originalRequest
        }

        val startedAt = System.currentTimeMillis()
        val response = chain.proceed(outgoingRequest)
        if (!ask || !MangaCloudflare.isChallenge(response)) {
            return response
        }

        response.close()
        val solved = MangaCloudflare.requestSolveBlocking(url, failedAfterMs = startedAt)
        if (solved) {
            return chain.proceed(applyWebViewSession(originalRequest))
        }

        throw java.io.IOException("$host needs a Cloudflare check: open it from the banner or the source's WebView")
    }

    private fun applyWebViewSession(request: Request): Request {
        val builder = request.newBuilder()
        builder.header("User-Agent", MangaCloudflare.userAgent())

        val webCookies = runCatching {
            CookieManager.getInstance().getCookie(request.url.toString())
        }.getOrNull()

        if (!webCookies.isNullOrBlank()) {
            val merged = mergeCookies(request.headers("Cookie"), webCookies)
            if (merged.isNotBlank()) {
                builder.header("Cookie", merged)
            }
        }

        return builder.build()
    }

    private fun mergeCookies(existingHeaders: List<String>, webCookies: String): String {
        val byName = LinkedHashMap<String, String>()

        fun putAll(header: String) {
            header.split(';').forEach { part ->
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    val name = trimmed.substring(0, eq).trim()
                    if (name.isNotEmpty()) {
                        byName[name] = trimmed
                    }
                }
            }
        }

        existingHeaders.forEach(::putAll)
        // WebView cookies override any stale cookies (notably cf_clearance) from the original request.
        putAll(webCookies)
        return byName.values.joinToString("; ")
    }
}
