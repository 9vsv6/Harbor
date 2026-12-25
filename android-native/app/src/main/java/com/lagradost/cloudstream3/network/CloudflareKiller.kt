package com.lagradost.cloudstream3.network

import app.harbor.android.data.manga.cloudflare.MangaCloudflare
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response

/** Cloudstream's Cloudflare helper, which its extensions name: Harbor's own check does the work. */
class CloudflareKiller : Interceptor {
    companion object {
        const val TAG = "CloudflareKiller"

        fun parseCookieMap(cookie: String): Map<String, String> = cookie.split(";").associate {
            it.substringBefore('=').trim() to it.substringAfter('=', "").trim()
        }.filter { it.key.isNotBlank() && it.value.isNotBlank() }
    }

    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()
    private val check = CloudflareInterceptor()

    /** What an extension sends along for pictures and video from a site it passed. */
    fun getCookieHeaders(url: String): Headers {
        val session = MangaCloudflare.sessionFor(url) ?: return Headers.headersOf()
        return Headers.headersOf("user-agent", session.second, "cookie", session.first)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = check.intercept(chain)
        MangaCloudflare.sessionFor(chain.request().url.toString())?.let { savedCookies[chain.request().url.host] = parseCookieMap(it.first) }
        return response
    }
}
