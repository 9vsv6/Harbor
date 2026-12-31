// Tachiyomi / Mihon NetworkHelper and HTTP/RxJava/Coroutine helpers expected by extension APKs.
package eu.kanade.tachiyomi.network

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import rx.Observable
import rx.Producer
import rx.Subscriber
import rx.Subscription
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val list = store.getOrPut(url.host) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { cookie ->
                list.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if (cookie.expiresAt > System.currentTimeMillis()) list.add(cookie)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val stored = store[url.host]?.let { list ->
            synchronized(list) {
                list.removeAll { it.expiresAt <= now }
                list.filter { it.matches(url) }
            }
        }.orEmpty()
        // OkHttp writes this jar's cookies over any Cookie header an interceptor set, so a host that
        // passed a Cloudflare check in the WebView gets the WebView's cookies (cf_clearance) from here.
        // One from before a restart counts too: without it here, the site's own cookies took its place.
        if (!app.harbor.android.data.manga.cloudflare.MangaCloudflare.hasPass(url)) return stored
        val web = runCatching { android.webkit.CookieManager.getInstance().getCookie(url.toString()) }.getOrNull()
            ?.split(';')?.mapNotNull { Cookie.parse(url, it.trim()) }.orEmpty()
        if (web.isEmpty()) return stored
        val webNames = web.mapTo(HashSet()) { it.name }
        return stored.filterNot { it.name in webNames } + web
    }
}

open class NetworkHelper(
    context: Context,
    @Suppress("UNUSED_PARAMETER") isDebug: Boolean = false,
) {
    open val cookieJar: CookieJar = MemoryCookieJar()

    private val cacheDir = File(context.cacheDir, "tachiyomi_network_cache")
    private val cacheSize = 20L * 1024 * 1024

    open val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor())
            .addInterceptor(app.harbor.android.data.extensions.ExtensionNet.Moved)
            .addInterceptor(eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor(::defaultUserAgentProvider))
            .addInterceptor(eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor())
            .cookieJar(cookieJar)
            .cache(Cache(cacheDir, cacheSize))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.MINUTES)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    open val cloudflareClient: OkHttpClient by lazy { client }

    /** The one chosen in Settings, else this device's browser. */
    open fun defaultUserAgentProvider(): String = app.harbor.android.data.extensions.ExtensionNet.browserAgent()
}


class HttpException(val code: Int) : IllegalStateException("HTTP error $code")

interface ProgressListener {
    fun update(bytesRead: Long, contentLength: Long, done: Boolean)
}
