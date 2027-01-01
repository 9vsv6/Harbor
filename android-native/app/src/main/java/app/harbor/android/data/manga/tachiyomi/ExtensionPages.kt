package app.harbor.android.data.manga.tachiyomi

import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest

/**
 * Manga pages come through their extension's own HTTP client, as in Mihon: some sites send scrambled
 * or encrypted pictures that only the extension's interceptors can restore. The reader, downloads,
 * saved pages and the upscaler all load pages with Harbor's client, so this stands in front of it.
 */
internal object ExtensionPages : Interceptor {
    private const val KEPT = 3000

    /** Stands in for a page whose picture's address the site gives only page by page. */
    private const val LATER_HOST = "manga-page.invalid"

    private class Source(val client: OkHttpClient, private val find: () -> Request) {
        private var found: Request? = null

        @Synchronized
        fun request(): Request = found ?: find().also { found = it }

        /** Some sites' picture addresses run out: the next try looks this page's up again. */
        @Synchronized
        fun lookUpAgain() {
            found = null
        }
    }

    /** The extension's request behind each of Harbor's own, so that cancelling one ends the other. */
    private val behind = java.util.WeakHashMap<Call, Call>()

    val cancelling = object : EventListener() {
        override fun canceled(call: Call) {
            synchronized(behind) { behind[call] }?.cancel()
        }
    }

    private val pages = object : LinkedHashMap<String, Source>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Source>?) = size > KEPT
    }

    /** An address of [later]'s, which is no place on the web. */
    fun standsIn(url: String): Boolean = url.startsWith("https://$LATER_HOST/")

    fun remember(url: String, client: OkHttpClient, request: Request) {
        synchronized(pages) { pages[url] = Source(client) { request } }
    }

    /**
     * The address to load a page by when finding its picture takes a request of its own: asked for all
     * pages before the first one shows, a long chapter kept the reader waiting. [key] names the page
     * and stays the same between launches, for the disk cache.
     */
    fun later(key: String, client: OkHttpClient, find: () -> Request): String {
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val url = "https://$LATER_HOST/$name"
        synchronized(pages) { pages[url] = Source(client, find) }
        return url
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val source = synchronized(pages) { pages[request.url.toString()] } ?: return chain.proceed(request)
        val answer = try {
            val call = source.client.newCall(source.request())
            synchronized(behind) { behind[chain.call()] = call }
            if (chain.call().isCanceled()) call.cancel()
            call.execute()
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
        if (answer?.isSuccessful == true) return answer
        answer?.close()
        source.lookUpAgain()
        if (chain.call().isCanceled()) throw IOException("Canceled")
        if (request.url.host == LATER_HOST) throw IOException("The source gave no picture for this page")
        // Harbor's own request, with the headers the page came with.
        return chain.proceed(request)
    }
}
