package app.harbor.android.data.extensions

import android.content.Context
import android.content.SharedPreferences
import app.harbor.android.data.Net
import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * How extensions of every kind reach their sites: the browser they say they are, and the address you gave
 * a site that moved. Kept on this device, since both depend on it and on where you are.
 */
object ExtensionNet {
    private const val AGENT = "userAgent"
    private const val LINKS = "links"
    private val linksFormat = MapSerializer(String.serializer(), String.serializer())

    /** When this device has no WebView to ask: Chrome on a recent Android phone. */
    private const val FALLBACK_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"

    /** Browsers to pick from in Settings; the empty one is this device's own. */
    val AGENTS = listOf(
        "This device's browser" to "",
        "Chrome on Windows" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36",
        "Firefox on Windows" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:146.0) Gecko/20100101 Firefox/146.0",
        "Safari on iPhone" to "Mozilla/5.0 (iPhone; CPU iPhone OS 18_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Mobile/15E148 Safari/604.1",
    )

    private var prefs: SharedPreferences? = null
    private val _userAgent = MutableStateFlow("")

    /** The user agent you chose; empty for this device's browser. */
    val userAgent: StateFlow<String> = _userAgent.asStateFlow()

    private val _links = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Sites you gave another address: the extension's own host to the new address. */
    val links: StateFlow<Map<String, String>> = _links.asStateFlow()

    fun init(context: Context) {
        val kept = context.getSharedPreferences("extension-net", Context.MODE_PRIVATE)
        prefs = kept
        _userAgent.value = kept.getString(AGENT, "").orEmpty()
        _links.value = runCatching { Net.json.decodeFromString(linksFormat, kept.getString(LINKS, null) ?: "{}") }.getOrDefault(emptyMap())
    }

    /** What extensions say they are to a site when they don't say it themselves. */
    fun browserAgent(): String = _userAgent.value.ifBlank { deviceAgent() }

    /** This device's own, whatever you chose. */
    fun deviceAgent(): String = MangaCloudflare.deviceAgent() ?: FALLBACK_AGENT

    /** A header can't hold line breaks or anything past plain ASCII. */
    fun usableAgent(text: String): Boolean = text.isBlank() || (text.length in 8..512 && text.all { it in ' '..'~' })

    fun setUserAgent(value: String) {
        if (!usableAgent(value)) return
        _userAgent.value = value.trim()
        prefs?.edit()?.putString(AGENT, _userAgent.value)?.apply()
    }

    private fun key(host: String) = host.lowercase().removePrefix("www.")

    /** What was typed as a site's address: "newsite.com" works as well as a full link. Null when it's neither. */
    fun addressOf(text: String): String? {
        val typed = text.trim().takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) } ?: return null
        val url = (if ("://" in typed) typed else "https://$typed").toHttpUrlOrNull() ?: return null
        if ('.' !in url.host && ':' !in url.host && url.host != "localhost") return null
        return url.newBuilder().encodedPath("/").query(null).fragment(null).username("").password("").build().toString().trimEnd('/')
    }

    /** The address you gave the site at [site], or null while it's the extension's own. */
    fun linkFor(site: String): String? = site.toHttpUrlOrNull()?.let { _links.value[key(it.host)] }

    /** The site at [site] is now at [address]; null goes back to the extension's own. */
    fun setLink(site: String, address: String?) {
        val host = site.toHttpUrlOrNull()?.host ?: return
        val next = address?.let(::addressOf)
        val same = next == null || next.toHttpUrlOrNull()?.let { it.host == host && it.scheme == site.toHttpUrlOrNull()?.scheme } == true
        _links.value = if (same) _links.value - key(host) else _links.value + (key(host) to next!!)
        prefs?.edit()?.putString(LINKS, Net.json.encodeToString(linksFormat, _links.value))?.apply()
    }

    private fun moved(url: HttpUrl): HttpUrl {
        val links = _links.value
        val to = (if (links.isEmpty()) null else links[key(url.host)])?.toHttpUrlOrNull() ?: return url
        return url.newBuilder().scheme(to.scheme).host(to.host).port(to.port).build()
    }

    /** For a name under a site that moved, the same name under the new one; null for any other. */
    internal fun besideMoved(url: HttpUrl): HttpUrl? {
        val (old, link) = _links.value.entries.firstOrNull { url.host.endsWith("." + it.key) } ?: return null
        val to = link.toHttpUrlOrNull()?.takeIf { it.host.any(Char::isLetter) && ':' !in it.host } ?: return null
        return url.newBuilder().scheme(to.scheme).host(url.host.removeSuffix(old) + to.host.removePrefix("www.")).port(to.port).build()
    }

    /** [url] at its site's new address, when you gave it one. */
    fun moved(url: String): String {
        if (_links.value.isEmpty()) return url
        val asked = url.toHttpUrlOrNull() ?: return url
        val now = moved(asked)
        // An address without a path stays without one: scripts add theirs to it.
        return if (now == asked) url else now.toString().let { if (asked.encodedPath == "/" && !url.endsWith("/")) it.trimEnd('/') else it }
    }

    /** Sends an extension's requests for a site that moved to its new address, whatever the extension asks. */
    object Moved : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            if (_links.value.isEmpty()) return chain.proceed(chain.request())
            val request = withMovedHeaders(chain.request())
            val url = moved(request.url)
            if (url == request.url) {
                val beside = besideMoved(url) ?: return chain.proceed(request)
                // "api.oldsite.com" may well still be there; once it's gone, it's looked for at the new site.
                return try {
                    chain.proceed(request)
                } catch (gone: java.io.IOException) {
                    if (chain.call().isCanceled()) throw gone
                    chain.proceed(request.newBuilder().url(beside).build())
                }
            }
            return chain.proceed(request.newBuilder().url(url).build())
        }

        /** A site checks these against its own address, and some extensions have the old one written in. */
        private fun withMovedHeaders(request: okhttp3.Request): okhttp3.Request {
            val next = request.newBuilder()
            for (name in listOf("Referer", "Origin")) request.header(name)?.let { next.header(name, moved(it)) }
            return next.build()
        }
    }
}
